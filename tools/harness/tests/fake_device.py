"""연결 시험용 가짜 기기와 정책 (인계 v3 9절: 환경 경계만 fake, runner·writer·loader·집계는 실제 구현).

화면 그래프는 실제 앱의 id·화면명을 따른다. 행동 후보는 HarnessService 가 내는 것과 같은 키를 갖는다.
LLM 호출 없음.
"""
import json

from harness.device import APP
from harness.policies import Decision

S1, S2, S3, S4, S5, S6, S7, S8 = ("HomeActivity", "HospitalListActivity", "DateSelectActivity",
                                  "TimeSelectActivity", "SymptomInputActivity", "ConfirmActivity",
                                  "MyReservationsActivity", "ReservationDetailActivity")
S7_DIALOG = S7 + "/CancelConfirmDialog"
S8_DIALOG = S8 + "/CancelConfirmDialog"


def cand(id_, label, type_="button", op="click", enabled=True, source="app", text=""):
    return {"id": id_, "source": source, "type": type_, "label": label, "text": text, "desc": label,
            "bounds": [0, 0, 10, 10] if source == "app" else None, "enabled": enabled, "op": op}


OS_BACK = cand("os:back", "기기 뒤로가기", type_="동작", op="back", source="os")

# 화면 → 후보. 순서는 실제 덤프와 같이 앱 후보 뒤에 기기 뒤로가기
SCREENS = {
    S1: [cand("dept_internal", "내과 진료 예약"), cand("dept_ortho", "정형외과 진료 예약"),
         cand("home_my_reservations", "내 예약 보기. 예정된 예약과 지난 예약")],
    S2: [cand("header_back", "뒤로"), cand("hospital_item", "1번째, 가상내과의원")],
    S3: [cand("header_back", "뒤로"), cand("date_cell", "10월 1일 목요일", text="1"),
         cand("date_next", "다음. 시간 선택으로 이동")],
    S4: [cand("header_back", "뒤로"), cand("time_cell", "오전 9시 진료 시작", text="09:00"),
         cand("time_cell", "오전 9시 30분 진료 시작", text="09:30"), cand("time_next", "다음. 방문 사유 입력으로 이동")],
    S5: [cand("header_back", "뒤로"), cand("symptom_pain", "증상 통증", type_="checkbox"),
         cand("symptom_note", "추가 내용 입력란. 비워 두어도 됩니다", type_="input"),
         cand("symptom_next", "다음. 예약 내용 확인으로 이동")],
    S6: [cand("header_back", "뒤로"), cand("confirm_submit", "예약 확정")],
    S7: [cand("header_back", "뒤로"), cand("reservation_item", "1번째, 가상내과의원"),
         cand("reservation_change", "1번째 예약 변경"), cand("reservation_cancel", "1번째 예약 취소")],
    S8: [cand("header_back", "뒤로"), cand("detail_change", "예약 변경. 날짜부터"),
         cand("detail_cancel", "예약 취소. 확인 창이 뜹니다")],
    S7_DIALOG: [cand("cancel_yes", "예약 취소 확정"), cand("cancel_no", "아니요")],
    S8_DIALOG: [cand("cancel_yes", "예약 취소 확정"), cand("cancel_no", "아니요")],
}

# (화면, 후보 id) → 다음 화면. 없는 짝은 화면 유지 (무반응)
EDGES = {
    (S1, "dept_internal"): S2, (S1, "home_my_reservations"): S7,
    (S2, "hospital_item"): S3, (S2, "header_back"): S1,
    (S3, "date_next"): S4, (S3, "header_back"): S2,
    (S4, "time_next"): S5, (S4, "header_back"): S3,
    (S5, "symptom_next"): S6, (S5, "header_back"): S4,
    (S6, "confirm_submit"): S7, (S6, "header_back"): S5,
    (S7, "reservation_item"): S8, (S7, "reservation_cancel"): S7_DIALOG, (S7, "header_back"): S1,
    (S8, "detail_cancel"): S8_DIALOG, (S8, "header_back"): S7,
    (S7_DIALOG, "cancel_yes"): S7, (S7_DIALOG, "cancel_no"): S7,
    (S8_DIALOG, "cancel_yes"): S7, (S8_DIALOG, "cancel_no"): S8,
}
BACK_EDGES = {S2: S1, S3: S2, S4: S3, S5: S4, S6: S5, S7: S1, S8: S7, S7_DIALOG: S7, S8_DIALOG: S8}


class FakeDevice:
    """runner 가 쓰는 Harness 의 부분집합. 화면 그래프를 따라 움직이고 선택 상태를 흉내 낸다.

    fail_dump_at: 이 번째 DUMP 가 ok=false.  exit_after_click: 이 번째 주입 뒤 앱이 전경에서 사라진다.
    on_click: (화면, 후보 id) 를 받는 훅. 가짜 DB 가 취소를 반영하는 데 쓴다.
    """

    def __init__(self, start=S1, fail_dump_at=None, exit_after_click=None, on_click=None, d4_header_home=False):
        self.start = start
        self.d4_header_home = d4_header_home          # D4 형태: S8 의 앱 뒤로는 S1, 기기 뒤로는 S7
        self.screen = start
        self.selected = {}
        self.dumps = 0
        self.clicks = 0
        self.fail_dump_at = fail_dump_at
        self.exit_after_click = exit_after_click
        self.on_click = on_click
        self.exited = False
        self.last = []
        self.injected = []

    def reset_files(self):
        pass

    def launch_app(self):
        self.screen = self.start
        self.selected = {}
        self.exited = False

    def dump(self):
        self.dumps += 1
        if self.fail_dump_at is not None and self.dumps == self.fail_dump_at:
            return {"ok": False, "screen": "?", "candidates": []}
        self.last = [dict(c) for c in SCREENS[self.screen]] + [dict(OS_BACK)]
        sel = self.selected.get(self.screen, [])
        return {"ok": True, "screen": self.screen, "modal": "/" in self.screen, "candidates": self.last,
                "raw_state": {"activity": self.screen.split("/")[0], "selected": list(sel),
                              "dialog": "CancelConfirmDialog" if "/" in self.screen else None}}

    def screenshot(self, path):
        with open(path, "wb") as f:
            f.write(b"PNG")

    def _move(self, c):
        if c["op"] == "back":
            self.screen = BACK_EDGES.get(self.screen, self.screen)
            return
        if c["id"] in ("time_cell", "date_cell", "symptom_pain"):
            self.selected[self.screen] = [f"{c['id']}={c.get('text') or c['label']}"]
            return
        if self.d4_header_home and c["id"] == "header_back" and self.screen == S8:
            self.screen = S1
            return
        self.screen = EDGES.get((self.screen, c["id"]), self.screen)

    def click(self, index):
        c = self.last[index]
        self.clicks += 1
        self.injected.append((self.screen, c["id"]))
        if self.on_click:
            self.on_click(self.screen, c["id"])
        self._move(c)
        if self.exit_after_click is not None and self.clicks == self.exit_after_click:
            self.exited = True
        return {"ok": True, "method": "action", "id": c["id"]}

    def text(self, index, value):
        self.clicks += 1
        self.injected.append((self.screen, self.last[index]["id"]))
        return {"ok": True}

    def foreground(self):
        if self.exited:
            return "com.google.android.apps.nexuslauncher", "NexusLauncherActivity"
        return APP, self.screen.split("/")[0]


class FakeLabDevice(FakeDevice):
    """A·B·C 연결 시험용: 앱 전용 파일(run-as)과, 앱이 새 프로세스에서 세션을 확정해 resolved.json 을 쓰는 것,
    B 받은편지함의 처리(state.json 의 last_seq)만 흉내 낸다. 확정 규칙 자체의 시험은 Java 쪽(ResearchSessionControllerTest)이다."""

    def __init__(self, build_defects_on=False, fail_inbox_writes=False, slow_inbox=0.0, **kw):
        super().__init__(**kw)
        self.build = build_defects_on
        self.fail_inbox_writes = fail_inbox_writes
        self.slow_inbox = slow_inbox
        self.app_files = {}
        self.launches = 0

    def write_app_file(self, rel, text):
        if rel.startswith("files/lab/shadow_inbox/"):
            if self.fail_inbox_writes:
                raise OSError("run-as 쓰기 실패 (가짜)")
            if self.slow_inbox:
                import threading
                threading.Event().wait(self.slow_inbox)      # time.sleep 은 시험이 가로챈다
            run_id = rel.split("/")[3]
            self.app_files[rel] = text
            n = len([k for k in self.app_files if k.startswith(f"files/lab/shadow_inbox/{run_id}/")])
            self.app_files[f"files/lab/shadow/{run_id}/state.json"] = json.dumps(
                {"schema": "shadow_state_v1", "run_id": run_id, "last_seq": n, "errors": [], "foreign": 0})
            return
        self.app_files[rel] = text

    def read_app_file(self, rel):
        return self.app_files.get(rel)

    def shell(self, cmd):
        return ""                                   # 실행 조건 기록(device_conditions)은 빈 값

    def remove_app_file(self, rel):
        self.app_files.pop(rel, None)

    def launch_app(self):
        super().launch_app()
        self.launches += 1
        s = json.loads(self.app_files.get("files/lab/session.json") or "null") or {}
        mode = s.get("mode") if s.get("schema") == "lab_session_v1" else None
        flags = [self.build] * 9
        if mode == "DEMO":
            demo = json.loads(self.app_files.get("files/lab/demo_config.json") or "null") or {}
            c = demo.get("confirmed") or {}
            if s.get("phase") != "running" or c.get("run_id") == s.get("run_id"):
                flags = c.get("mask", flags)
        self.app_files["files/lab/resolved.json"] = json.dumps(
            {"schema": "lab_resolved_v1", "mode": mode or "RESEARCH", "phase": s.get("phase", "setup"),
             "run_id": s.get("run_id") if mode else None, "flags": flags, "build_defects_on": self.build})


class PlanPolicy:
    """정해 둔 결정 목록을 차례로 낸다. 결정은 후보 id(문자열 'id:<id>'), 'done', '포기', 또는 정수·None(해석 불가).

    'id:<id>' 는 그 id 의 첫 기기 후보의 레이블을 runner 가 넘긴 행동 목록(lines)에서 찾아 그 번호로 바꾼다.
    줄에는 id 가 없으므로 fake 기기의 last 로 레이블을 얻는다(정책 입력 계약과 무관한 시험 편의).
    """

    def __init__(self, device, plan, usage=None):
        self.device = device
        self.plan = list(plan)
        self.calls = 0
        self.usage = usage or {"in": 10, "out": 2, "cache_write": 0, "cache_read": 0}
        self.seen_screens = []

    def decide(self, screen, lines, png_path=None, history=None):
        self.calls += 1
        self.seen_screens.append(screen)
        item = self.plan.pop(0) if self.plan else "포기"
        if isinstance(item, str) and item.startswith("id:"):
            want = item[3:]
            label = next((c["label"] for c in self.device.last if c["id"] == want), None)
            labels = [line.split("] ", 1)[1] for line in lines]
            if label is None or label not in labels:
                return Decision("포기", f"없는 후보 {want}", usage=dict(self.usage))
            return Decision(labels.index(label), f"{want} 를 고른다", usage=dict(self.usage))
        return Decision(item, "계획", usage=dict(self.usage))


T1_PATH = ["id:dept_internal", "id:hospital_item", "id:date_cell", "id:date_next", "id:time_cell", "id:time_next",
           "id:symptom_pain", "id:symptom_next", "id:confirm_submit"]
