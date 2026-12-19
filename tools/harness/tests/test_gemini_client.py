"""Gemini 어댑터 배관 시험 (API 없이). 첫 앱 결정 32·35의 설정이 그대로 가는지, 응답이 Llm 이 읽는 모양으로 오는지."""
import io
import json
import sys
import tempfile
import types
import unittest
import urllib.error
from pathlib import Path

if "anthropic" not in sys.modules:                      # 시험 환경에 SDK 가 없을 때만 자리 채움
    try:
        import anthropic  # noqa: F401
    except ImportError:
        stub = types.ModuleType("anthropic")
        stub.BadRequestError = type("BadRequestError", (Exception,), {})
        sys.modules["anthropic"] = stub

from harness import policies                                          # noqa: E402
from harness.gemini_client import GeminiClient, _key_from_env_file   # noqa: E402

PNG = bytes.fromhex("89504e470d0a1a0a0000000d4948445200000001000000010806000000"
                    "1f15c4890000000d49444154789c6360000002000154a24f5d0000000049454e44ae426082")
OK = {"candidates": [{"content": {"parts": [{"text": '{"생각": "내과", "행동": 2}'}]}, "finishReason": "STOP"}],
      "usageMetadata": {"promptTokenCount": 1500, "candidatesTokenCount": 20, "cachedContentTokenCount": 300,
                        "thoughtsTokenCount": 0},
      "modelVersion": "gemini-3.5-flash"}


class Resp(io.BytesIO):
    def __enter__(self):
        return self

    def __exit__(self, *a):
        return False


DAILY_429 = json.dumps({"error": {"code": 429, "message": "You exceeded your current quota", "details": [
    {"@type": "type.googleapis.com/google.rpc.QuotaFailure", "violations": [
        {"quotaMetric": "generativelanguage.googleapis.com/generate_content_free_tier_requests",
         "quotaId": "GenerateRequestsPerDayPerProjectPerModel-FreeTier", "quotaValue": "20"}]},
    {"@type": "type.googleapis.com/google.rpc.RetryInfo", "retryDelay": "34s"}]}}).encode("utf-8")
MINUTE_429 = json.dumps({"error": {"code": 429, "details": [
    {"@type": "type.googleapis.com/google.rpc.QuotaFailure", "violations": [
        {"quotaId": "GenerateRequestsPerMinutePerProjectPerModel-FreeTier", "quotaValue": "10"}]},
    {"@type": "type.googleapis.com/google.rpc.RetryInfo", "retryDelay": "12s"}]}}).encode("utf-8")


class Opener:
    def __init__(self, outcomes):
        self.outcomes = list(outcomes)
        self.requests = []

    def __call__(self, req, timeout=None):
        self.requests.append(req)
        o = self.outcomes.pop(0)
        if isinstance(o, int):
            raise urllib.error.HTTPError(req.full_url, o, "err", {}, io.BytesIO(b"detail"))
        if isinstance(o, tuple):                                  # (코드, 본문)
            raise urllib.error.HTTPError(req.full_url, o[0], "err", {}, io.BytesIO(o[1]))
        return Resp(json.dumps(o).encode("utf-8"))


def llm(opener):
    return policies.Llm("시나리오", model="gemini-3.5-flash", client=GeminiClient("k", opener=opener, sleep=lambda s: None))


class GeminiClientTest(unittest.TestCase):
    def setUp(self):
        self.png = Path(tempfile.mkdtemp()) / "s.png"
        self.png.write_bytes(PNG)

    def test_frozen_settings_go_out(self):
        op = Opener([OK])
        llm(op).decide("HomeActivity", ["0. [button] 내과"], self.png)
        body = json.loads(op.requests[0].data.decode("utf-8"))
        cfg = body["generationConfig"]
        self.assertEqual(policies.LLM_TEMPERATURE, cfg["temperature"])
        self.assertEqual(policies.LLM_MAX_TOKENS, cfg["maxOutputTokens"])
        self.assertEqual({"thinkingBudget": 0}, cfg["thinkingConfig"])
        self.assertNotIn("topP", cfg)
        self.assertNotIn("topK", cfg)
        self.assertNotIn("seed", cfg)
        self.assertIn("gemini-3.5-flash:generateContent", op.requests[0].full_url)
        parts = body["contents"][0]["parts"]
        self.assertIn("inlineData", parts[0])                       # 스크린샷이 먼저, 그다음 글
        self.assertIn("0. [button] 내과", parts[1]["text"])
        self.assertEqual(policies.load_prompt()[0], body["systemInstruction"]["parts"][0]["text"])

    def test_decision_and_usage(self):
        d = llm(Opener([OK])).decide("HomeActivity", ["0. [button] 내과"], self.png)
        self.assertEqual(2, d.action)
        self.assertEqual({"in": 1200, "out": 20, "cache_write": 0, "cache_read": 300}, d.usage)
        self.assertEqual("gemini-3.5-flash", d.model)
        self.assertEqual("STOP", d.finish_reason)

    def test_permanent_error_stops_at_once(self):
        op = Opener([401])
        with self.assertRaises(RuntimeError):
            llm(op).decide("HomeActivity", ["0. [button] 내과"], self.png)
        self.assertEqual(1, len(op.requests))

    def test_transient_error_retries(self):
        op = Opener([429, 503, OK])
        d = llm(op).decide("HomeActivity", ["0. [button] 내과"], self.png)
        self.assertEqual(2, d.action)
        self.assertEqual(3, len(op.requests))

    def test_daily_quota_stops_at_once_and_names_the_quota(self):
        op = Opener([(429, DAILY_429)])
        with self.assertRaises(RuntimeError) as cm:
            llm(op).decide("HomeActivity", ["0. [button] 내과"], self.png)
        self.assertEqual(1, len(op.requests))
        self.assertIn("GenerateRequestsPerDayPerProjectPerModel-FreeTier=20", str(cm.exception))

    def test_minute_quota_waits_server_delay_then_retries(self):
        waits = []
        op = Opener([(429, MINUTE_429), OK])
        client = GeminiClient("k", opener=op, sleep=waits.append)
        d = policies.Llm("시나리오", model="gemini-3.5-flash", client=client).decide("HomeActivity", ["0. a"], self.png)
        self.assertEqual(2, d.action)
        self.assertEqual([12.0], waits)

    def test_thought_parts_not_in_answer(self):
        r = dict(OK)
        r["candidates"] = [{"content": {"parts": [{"text": "생각중", "thought": True},
                                                  {"text": '{"생각": "x", "행동": 1}'}]}, "finishReason": "STOP"}]
        d = llm(Opener([r])).decide("HomeActivity", ["0. a", "1. b"], self.png)
        self.assertEqual(1, d.action)

    def test_key_from_env_file(self):
        f = Path(tempfile.mkdtemp()) / ".env"
        f.write_text("ANTHROPIC_API_KEY=a\n# GEMINI_API_KEY=old\nGEMINI_API_KEY=g\n")
        self.assertEqual("g", _key_from_env_file(f))

    def test_run_model_patch_only_for_gemini(self):
        import importlib
        import harness.run_model as rm
        importlib.reload(rm)
        self.assertIs(policies.Llm.__init__, rm._init)
        seen = {}
        orig = rm._original_init

        def spy(self, scenario_text, model=None, prompt_version=None, client=None):
            seen[model] = client
        rm._original_init = spy
        try:
            policies.Llm.__init__(object.__new__(policies.Llm), "s", model="claude-sonnet-5")
            self.assertIsNone(seen["claude-sonnet-5"])               # Claude 는 그대로 (동결 경로)
        finally:
            rm._original_init = orig


if __name__ == "__main__":
    unittest.main()
