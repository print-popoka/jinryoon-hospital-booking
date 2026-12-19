"""행동 정책. 지금은 과업 T1·T2·T3 를 완주하는 스크립트 정책뿐이다 (LLM 정책은 9/23 이후).

정책이 보는 것은 모델이 볼 것과 같다: 화면 ID와 "n. [type] 레이블" 줄 목록. id·좌표는 보지 않는다.
결정은 (행동 번호 | "포기" | "done", 생각) 다. 텍스트 값은 정책이 아니라 과제 카드가 준다 (결정 1).
"done" 은 스크립트 정책의 편의일 뿐 완주 판정에 쓰이지 않는다 (결정 2, policy_done 으로 기록).
"""
import base64
import json
import os
import re
from datetime import date, timedelta
from pathlib import Path
from typing import NamedTuple


class Decision:
    """정책의 한 스텝 결정. raw 는 모델 응답 원문(스크립트 정책은 JSON 문자열), usage 는 토큰 계정."""

    def __init__(self, action, thought, raw=None, usage=None, model=None, finish_reason=None):
        self.action = action
        self.thought = thought
        self.raw = raw if raw is not None else json.dumps({"생각": thought, "행동": action}, ensure_ascii=False)
        self.usage = usage or {"in": 0, "out": 0, "cache_write": 0, "cache_read": 0}
        self.model = model
        self.finish_reason = finish_reason


def _find(lines, pattern, exclude=None):
    for i, line in enumerate(lines):
        label = line.split("] ", 1)[1] if "] " in line else line
        if re.search(pattern, label) and not (exclude and re.search(exclude, label)):
            return i
    return None


DATE = r"^\d+월 \d+일 .요일$"


class Scripted:
    """과업 하나를 스크립트로 완주한다. 화면과 목록만 보고 고른다."""

    def __init__(self, task):
        self.task = task
        self.scrolled = False
        self.typed = False
        self.pending_done = False
        self.picked_dates = 0

    def decide(self, screen, lines, png_path=None, history=None):
        t = self.task
        if screen == "HomeActivity":
            if t == "T1":
                return self._pick(lines, r"^내과 진료 예약$", "내과 진료를 예약한다")
            return self._pick(lines, r"^내 예약( 보기)?$", "내 예약 목록으로 간다")

        if screen == "HospitalListActivity":
            if not self.scrolled:
                self.scrolled = True
                i = _find(lines, r"아래로 스크롤")
                if i is not None:
                    return Decision(i, "목록을 한 번 내려 본다")
            return self._pick(lines, r"^\d+번째, .*의사", "보이는 첫 병원을 고른다")

        if screen == "HospitalDetailActivity":
            return self._pick(lines, r"^이 병원 예약하기$", "진료 예약을 시작한다")
        if screen == "DoctorProfileActivity":
            return self._pick(lines, r"예약", "의료진의 진료를 예약한다")
        if screen == "VisitItemActivity":
            if _find(lines, r"초진.*선택됨") is None:
                return self._pick(lines, r"처음 방문해요", "초진을 선택한다")
            return self._pick(lines, r"^날짜 선택으로$", "일정을 선택한다")
        if screen == "PatientSelectActivity":
            return self._pick(lines, r"^증상 입력으로$", "본인 방문 사유를 입력한다")
        if screen == "BookingCompleteActivity":
            return Decision("done", "예약 안내를 확인했다")

        if screen == "DateSelectActivity":
            if _find(lines, r"선택됨") is not None:
                return self._pick(lines, r"^다음\. 시간 선택", "날짜를 골랐으니 다음으로")
            skip = 1 if t == "T2" else 0
            hits = [i for i, l in enumerate(lines) if re.search(DATE, l.split("] ", 1)[-1]) and "비활성" not in l]
            if len(hits) > skip:
                return Decision(hits[skip], "예약 가능한 날짜를 고른다")
            return self._pick(lines, r"^다음달로 이동", "이 달에 자리가 없어 다음 달로")

        if screen == "TimeSelectActivity":
            if _find(lines, r"선택됨") is not None:
                return self._pick(lines, r"^다음\. ", "시각을 골랐으니 다음으로")
            return self._pick(lines, r"진료 시작$", "빈 슬롯을 고른다", exclude=r"선택할 수 없음|비활성")

        if screen == "SymptomInputActivity":
            i = _find(lines, r"^증상 통증 \[선택 안 됨\]")
            if i is not None:
                return Decision(i, "증상으로 통증을 고른다")
            if not self.typed:
                self.typed = True
                i = _find(lines, r"^추가 내용 입력란에 '.*' 입력$")    # 결정 1: 값이 든 [입력] 후보를 고른다
                if i is not None:
                    return Decision(i, "카드에 적힌 내용을 메모란에 넣는다")
            return self._pick(lines, r"^다음\. 예약 내용 확인", "확인 화면으로")

        if screen == "ConfirmActivity":
            self.pending_done = True
            return self._pick(lines, r"^(예약|변경) 확정", "내용을 확인했으니 확정한다")

        if screen == "MyReservationsActivity":
            if self.pending_done:
                return Decision("done", "내 예약에 반영된 것을 확인했다")   # 보통은 화면 규칙이 먼저 끝낸다
            return self._pick(lines, r"^1번째, ", "첫 예약을 연다")

        if screen == "ReservationDetailActivity":
            if t == "T3":
                return self._pick(lines, r"^예약 취소\. 확인", "예약을 취소한다")
            return self._pick(lines, r"^예약 변경\. 날짜부터", "시간을 바꾸려면 날짜부터 다시 고른다")

        if screen.endswith("/CancelConfirmDialog"):
            self.pending_done = True
            return self._pick(lines, r"^예약 취소 확정$", "정말 취소한다")

        return Decision("포기", f"모르는 화면 {screen}")

    def _pick(self, lines, pattern, thought, exclude=None):
        i = _find(lines, pattern, exclude)
        if i is None:
            return Decision("포기", f"찾는 행동이 없다: {pattern}")
        return Decision(i, thought)


class Probe:
    """조건 2 확인용: 클릭·스크롤·스와이프·텍스트 네 주입과 os 뒤로가기를 한 런에 담는다. 과업이 아니다."""

    def __init__(self):
        self.stage = 0

    def decide(self, screen, lines, png_path=None, history=None):
        self.stage += 1
        if screen == "HomeActivity" and self.stage == 1:
            return Decision(_find(lines, r"^내과 진료 예약$"), "클릭 주입: 내과")
        if screen == "HospitalListActivity":
            if self.stage == 2:
                return Decision(_find(lines, r"아래로 스크롤"), "스크롤 주입: 아래로")
            if self.stage == 3:
                return Decision(_find(lines, r"위로 스크롤"), "스크롤 주입: 위로")
            if self.stage == 4:
                return Decision(_find(lines, r"^기기 뒤로가기$"), "os 뒤로가기 주입")
        if screen == "HomeActivity" and self.stage == 5:
            return Decision("done", "네 주입 중 셋과 os 뒤로가기를 확인했다. 텍스트와 스와이프는 runner 의 탐침 단계가 따로 찍는다")
        return Decision("포기", f"예상 밖 화면 {screen} (stage {self.stage})")


class SeedTarget(NamedTuple):
    """seed 가 만들 예약. 두 군에 같은 값이다 (부기 2 5항)."""
    hospital_id: str
    hospital_position: int      # S2 목록(기본 정렬 = 거리)에서 몇 번째 병원 항목인가
    date: date
    time: str                   # HH:mm
    month_label: str            # S3 월 표시 "YYYY년 M월"


def seed_target(today, data, department="internal", min_offset=1, lookahead=42):
    """앱 자산과 오늘 날짜만으로 정한다. 대상 병원 = S2 기본 정렬(거리, 같은 거리는 자산 순서)의 첫 병원,
    날짜 = 내일 이후 예약 가능한 첫 날(일요일·휴진 제외, 빈 슬롯 있음), 시각 = 그날 첫 빈 슬롯.
    오늘을 빼는 것은 지난 슬롯이 실행 시각에 따라 달라지기 때문이다."""
    hospitals = sorted((h for h in data["hospitals"] if h["departmentId"] == department),
                       key=lambda h: h["distanceKm"])
    h = hospitals[0]
    for offset in range(min_offset, lookahead):
        d = today + timedelta(days=offset)
        if d.weekday() == 6 or offset in h["closedDayOffsets"]:
            continue
        full = set(h["fullSlots"].get(str(offset), []))
        free = [t for t in data["slotTimes"] if t not in full]
        if free:
            return SeedTarget(h["id"], 0, d, free[0], f"{d.year}년 {d.month}월")
    raise ValueError(f"{h['id']}: {lookahead}일 안에 예약 가능한 날이 없다")


def _month_key(label):
    m = re.match(r"^(\d+)년 (\d+)월$", label or "")
    return (int(m.group(1)), int(m.group(2))) if m else None


class Seed:
    """T2·T3 앞에 예약 한 건을 만드는 준비 도구 (실험 아님, 부기 2 5항).

    화면 문구(Base 의 "진료 시작"·"예약 확정" 등)에 기대지 않고 후보 id 와 구조(보이는 날짜·시각 글자,
    raw_state 의 월 표시·선택 상태)로 고른다. 그래서 Before 에서도 결함을 끄지 않고 같은 예약을 만든다.
    choose() 는 ("click", 기기 후보 번호) 또는 ("fail", 이유) 를 돌려준다. 모르는 것은 추측하지 않는다.
    """

    def __init__(self, target):
        self.target = target

    def choose(self, screen, candidates, raw_state):
        t = self.target
        selected = list((raw_state or {}).get("selected") or [])

        def pick(pred, why):
            i = next((k for k, c in enumerate(candidates) if pred(c)), None)
            return ("click", i) if i is not None else ("fail", f"{screen}: {why} 후보 없음")

        def by_id(cid):
            return pick(lambda c: c.get("id") == cid, cid)

        if screen == "HomeActivity":
            return by_id("dept_internal")
        if screen == "HospitalListActivity":
            items = [k for k, c in enumerate(candidates) if c.get("id") == "hospital_item"]
            if len(items) <= t.hospital_position:
                return "fail", f"{screen}: {t.hospital_position}번째 병원 항목 없음"
            return "click", items[t.hospital_position]
        if screen == "HospitalDetailActivity":
            return by_id("hospital_book")
        if screen == "VisitItemActivity":
            return by_id("visit_next" if any(x.startswith("visit_type_first=") for x in selected) else "visit_type_first")
        if screen == "PatientSelectActivity":
            return by_id("patient_next")
        if screen == "DateSelectActivity":
            shown, want = _month_key((raw_state or {}).get("month_label")), _month_key(t.month_label)
            if shown is None:
                return "fail", f"{screen}: 월 표시 없음"
            if shown != want:
                return by_id("date_next_month" if shown < want else "date_prev_month")
            if f"date_cell={t.date.day}" in selected:
                return by_id("date_next")
            return pick(lambda c: c.get("id") == "date_cell" and c.get("text") == str(t.date.day), f"{t.date.day}일")
        if screen == "TimeSelectActivity":
            if f"time_cell={t.time}" in selected:
                return by_id("time_next")
            return pick(lambda c: c.get("id") == "time_cell" and c.get("text") == t.time, t.time)
        if screen == "SymptomInputActivity":
            if any(s.startswith("symptom_pain=") for s in selected):
                return by_id("symptom_next")
            return by_id("symptom_pain")
        if screen == "ConfirmActivity":
            return by_id("confirm_submit")
        return "fail", f"seed 가 모르는 화면 {screen}"


# ---------------- LLM 정책 (03 7.2 의 조건 = 첫 앱과 같음) ----------------

LLM_MODEL = "claude-sonnet-5"        # 첫 앱 로그의 model 필드 값 그대로
LLM_TEMPERATURE = 1.0
LLM_MAX_TOKENS = 400
PROMPT_VERSION = "hb_v1"


def load_prompt(version=PROMPT_VERSION):
    text = (Path(__file__).resolve().parent / "prompts" / f"prompt_{version}.md").read_text(encoding="utf-8")
    system = text.split("## system", 1)[1].split("## user", 1)[0].strip()
    user_tpl = text.split("## user (틀)", 1)[1].strip()
    return system, user_tpl


def parse_action(raw):
    """첫 앱 runner.parse_action 그대로: JSON 우선, 실패 시 정규식 폴백."""
    m = re.search(r"\{.*\}", raw, re.S)
    if m:
        try:
            d = json.loads(m.group(0))
            act = d.get("행동")
            if isinstance(act, str) and act.isdigit():
                act = int(act)
            return act, str(d.get("생각", ""))
        except json.JSONDecodeError:
            pass
    m2 = re.search(r"행동[\"']?\s*[:=]\s*[\"']?(포기|\d+)", raw)
    if m2:
        v = m2.group(1)
        return (v if v == "포기" else int(v)), raw[:200]
    return None, raw[:200]


def load_env():
    """첫 앱과 같은 자리(agent_study/harness/.env)에서 키를 읽는다. 값은 어디에도 찍지 않는다."""
    if os.environ.get("ANTHROPIC_API_KEY"):
        return
    envfile = Path(__file__).resolve().parents[3] / "agent_study" / "harness" / ".env"
    if envfile.exists():
        for line in envfile.read_text().splitlines():
            if "=" in line and not line.strip().startswith("#"):
                k, v = line.split("=", 1)
                os.environ.setdefault(k.strip(), v.strip())


class Llm:
    """스크린샷 + 행동 목록만 주고 {"생각","행동"} 을 받는다. 노드 트리는 절대 주지 않는다."""

    def __init__(self, scenario_text, model=LLM_MODEL, prompt_version=PROMPT_VERSION, client=None):
        if client is None:
            load_env()
            import anthropic                               # 첫 앱과 같은 SDK
            client = anthropic.Anthropic()
        self.client = client
        self.model = model
        self.system, self.user_tpl = load_prompt(prompt_version)
        self.scenario_text = scenario_text
        self.omit_temperature = False

    def _call(self, content):
        kwargs = dict(model=self.model, max_tokens=LLM_MAX_TOKENS,
                      thinking={"type": "disabled"},                          # 첫 앱 결정 15
                      system=[{"type": "text", "text": self.system,
                               "cache_control": {"type": "ephemeral"}}],      # 첫 앱 결정 13: 내용 불변, 전달 방식만
                      messages=[{"role": "user", "content": content}])
        if not self.omit_temperature:
            kwargs["temperature"] = LLM_TEMPERATURE
        return self.client.messages.create(**kwargs)

    def decide(self, screen, lines, png_path=None, history=None):
        import anthropic
        user_text = self.user_tpl.replace("{scenario_text}", self.scenario_text) \
            .replace("{history}", "\n".join((history or [])[-12:]) or "(없음)") \
            .replace("{action_list}", "\n".join(lines))
        data = base64.standard_b64encode(Path(png_path).read_bytes()).decode()
        content = [{"type": "image", "source": {"type": "base64", "media_type": "image/png", "data": data}},
                   {"type": "text", "text": user_text}]
        try:
            resp = self._call(content)
        except anthropic.BadRequestError as e:              # noqa: F841 - 온도 인자 거부 시에만 한 번 재시도
            if not self.omit_temperature and "temperature" in str(e):
                self.omit_temperature = True                # 기본값이 1.0 이라 뜻은 같다. 보고에 적는다
                resp = self._call(content)
            else:
                raise
        raw = "".join(b.text for b in resp.content if b.type == "text")
        action, thought = parse_action(raw)
        u = resp.usage
        usage = {"in": u.input_tokens, "out": u.output_tokens,
                 "cache_write": getattr(u, "cache_creation_input_tokens", 0) or 0,
                 "cache_read": getattr(u, "cache_read_input_tokens", 0) or 0}
        return Decision(action, thought, raw=raw, usage=usage, model=resp.model, finish_reason=resp.stop_reason)
