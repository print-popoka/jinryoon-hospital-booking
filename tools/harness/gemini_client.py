"""보조 모델(Gemini)용 어댑터. 첫 앱(agent_study/harness/runner.py gemini caller, 결정 32·35)을 옮겼다.

Anthropic SDK 의 client.messages.create(**kwargs) 와 같은 모양으로 받고 같은 모양으로 돌려준다.
그래서 동결된 policies.Llm 은 한 줄도 바꾸지 않고 client 만 바꿔 끼운다 (run_model.py).

첫 앱과 같게 둔 것
- REST 직접 호출 (SDK 는 thinkingConfig 를 거부한 전례, 결정 35)
- generationConfig: temperature, maxOutputTokens, thinkingConfig.thinkingBudget=0 (thinking 끔, 결정 15와 정렬)
- top_p, top_k, seed 미설정
- 영구 오류(400 401 403 404)는 즉시 중단, 그 밖은 4회까지 재시도 (429는 35초, 나머지 5초 대기)
- 추가(2026-09-28 파일럿): 429 가운데 하루 한도(quotaId 에 PerDay)는 재시도해도 풀리지 않으므로 즉시 중단하고
  어떤 한도인지(quotaId=값) 알려 준다. 서버가 retryDelay 를 주면 그만큼(최대 90초) 기다린다
사용량: input_tokens 는 캐시 적중분을 뺀 값, cache_read 는 cachedContentTokenCount, output 은 답 + 사고 토큰.
키 값은 어디에도 찍지 않는다.
"""
import json
import os
import re
import time
import urllib.error
import urllib.request
from pathlib import Path
from types import SimpleNamespace

URL = "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
PERMANENT = {400, 401, 403, 404}
ENV_FILE = Path(__file__).resolve().parents[3] / "agent_study" / "harness" / ".env"


def _key_from_env_file(path=ENV_FILE):
    if not path.exists():
        return None
    for line in path.read_text().splitlines():
        if "=" in line and not line.strip().startswith("#"):
            k, v = line.split("=", 1)
            if k.strip() == "GEMINI_API_KEY" and v.strip():
                return v.strip()
    return None


class _Messages:
    def __init__(self, api_key, opener, sleep):
        self._key = api_key
        self._open = opener
        self._sleep = sleep

    @staticmethod
    def body(system, messages, temperature, max_tokens):
        sys_text = system if isinstance(system, str) else "".join(b.get("text", "") for b in system)
        parts = []
        for block in messages[0]["content"]:
            if block["type"] == "image":
                parts.append({"inlineData": {"mimeType": block["source"].get("media_type", "image/png"),
                                             "data": block["source"]["data"]}})
            else:
                parts.append({"text": block["text"]})
        cfg = {"maxOutputTokens": max_tokens, "thinkingConfig": {"thinkingBudget": 0}}
        if temperature is not None:
            cfg["temperature"] = temperature
        return {"systemInstruction": {"parts": [{"text": sys_text}]},
                "contents": [{"parts": parts}], "generationConfig": cfg}

    def create(self, model, max_tokens, system, messages, temperature=None, thinking=None, **_ignored):
        data = json.dumps(self.body(system, messages, temperature, max_tokens)).encode("utf-8")
        last = None
        for _ in range(4):
            try:
                req = urllib.request.Request(URL.format(model=model), data=data, headers={
                    "Content-Type": "application/json", "x-goog-api-key": self._key})
                with self._open(req, timeout=120) as r:
                    d = json.loads(r.read().decode("utf-8"))
                return self.to_response(d, model)
            except urllib.error.HTTPError as e:
                body = e.read().decode("utf-8", "replace")
                last = f"HTTP {e.code}: {body[:300]}"
                if e.code in PERMANENT:
                    raise RuntimeError(f"Gemini 영구 오류, 즉시 중단: {last}") from e
                if e.code == 429:
                    quotas, delay = quota_info(body)
                    if any("PerDay" in q for q in quotas):
                        raise RuntimeError("Gemini 하루 한도 초과, 즉시 중단 (한도: " + ", ".join(quotas) +
                                           "). 무료 등급이면 AI Studio 에서 결제를 연결해야 합니다. "
                                           "하루 한도는 미국 태평양 시간 자정에 풀립니다") from e
                    if quotas:
                        last += " | 한도: " + ", ".join(quotas)
                    self._sleep(min(delay, 90) if delay else 35)
                else:
                    self._sleep(5)
            except (urllib.error.URLError, TimeoutError, OSError) as e:
                last = f"{type(e).__name__}: {e}"
                self._sleep(5)
        raise RuntimeError(f"Gemini 호출 4회 실패: {last}")

    @staticmethod
    def to_response(d, model):
        cand = (d.get("candidates") or [{}])[0]
        text = "".join(p.get("text", "") for p in (cand.get("content") or {}).get("parts", []) if not p.get("thought"))
        u = d.get("usageMetadata") or {}
        cached = u.get("cachedContentTokenCount", 0) or 0
        usage = SimpleNamespace(input_tokens=max((u.get("promptTokenCount", 0) or 0) - cached, 0),
                                output_tokens=(u.get("candidatesTokenCount", 0) or 0) + (u.get("thoughtsTokenCount", 0) or 0),
                                cache_creation_input_tokens=0, cache_read_input_tokens=cached,
                                thoughts_tokens=u.get("thoughtsTokenCount", 0) or 0)
        return SimpleNamespace(content=[SimpleNamespace(type="text", text=text)], usage=usage,
                               model=d.get("modelVersion") or model, stop_reason=cand.get("finishReason"))


def quota_info(body):
    """429 응답 본문에서 걸린 한도(quotaId=값)와 서버가 권한 대기 시간(초)을 꺼낸다. 못 읽으면 ([], None)."""
    try:
        err = json.loads(body).get("error") or {}
    except (ValueError, AttributeError):
        return [], None
    quotas, delay = [], None
    for d in err.get("details") or []:
        t = d.get("@type", "")
        if t.endswith("QuotaFailure"):
            for v in d.get("violations") or []:
                quotas.append(f"{v.get('quotaId')}={v.get('quotaValue')}")
        elif t.endswith("RetryInfo"):
            m = re.match(r"(\d+(?:\.\d+)?)s", str(d.get("retryDelay", "")))
            delay = float(m.group(1)) if m else None
    return quotas, delay


class GeminiClient:
    def __init__(self, api_key, opener=urllib.request.urlopen, sleep=time.sleep):
        if not api_key:
            raise RuntimeError("GEMINI_API_KEY 가 없습니다. agent_study/harness/.env 에 넣어 주세요")
        self.messages = _Messages(api_key, opener, sleep)

    @classmethod
    def from_env(cls):
        return cls(os.environ.get("GEMINI_API_KEY") or _key_from_env_file())
