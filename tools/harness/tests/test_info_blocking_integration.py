from harness.completion import RULE as LEGACY_RULE
"""정보 차단 (인계 v3 9절): 실제 Llm 요청 생성 + 가짜 API 클라이언트 기록. 실제 유료 LLM 호출은 없다.

모델에게 가는 것은 스크린샷 + 과제 카드 + 지금까지의 행동 + 행동 목록뿐이어야 한다.
정답(결함 설정)·군·모드·실행 ID·B 신호·예약 DB 상태·설정 지문이 요청 어디에도 없어야 한다.
"""
import json
import re
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

from harness.logs import BatchWriter
from harness.policies import Llm, load_prompt
from harness.reservation_state import T3CompletionCheck
from harness.runner import TASK_CARDS, execute, run_once
from harness.shadow_bridge import ShadowBridge
from harness.tests.fake_device import S7_DIALOG, S8_DIALOG, FakeLabDevice

RUN_ID = "RUNID-XYZ-77"
FORBIDDEN = ["DEFECTS_ON", "DefectFlags", "BEFORE", "BASE", "RESEARCH", "DEMO", RUN_ID, "config_hash", "mask",
             "신호", "shadow", "ACTIVE", "CANCELLED", "reservation_id", "D1_", "D9_", "정답", "결함", "resolved"]


class RecordingMessages:
    def __init__(self, actions):
        self.actions = list(actions)
        self.calls = []

    def create(self, **kwargs):
        self.calls.append(kwargs)
        act = self.actions.pop(0) if self.actions else "포기"
        usage = SimpleNamespace(input_tokens=10, output_tokens=2, cache_creation_input_tokens=0, cache_read_input_tokens=0)
        return SimpleNamespace(content=[SimpleNamespace(type="text", text=json.dumps({"생각": "본다", "행동": act}))],
                               usage=usage, model="stub-model", stop_reason="end_turn")


class RecordingClient:
    def __init__(self, actions):
        self.messages = RecordingMessages(actions)


def user_text(call):
    return next(b["text"] for b in call["messages"][0]["content"] if b["type"] == "text")


@mock.patch("harness.runner.time.sleep", lambda s: None)
class InfoBlockingTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.system, self.tpl = load_prompt()

    def tearDown(self):
        self.tmp.cleanup()

    def check_requests(self, calls, trace_path, task):
        trace = [json.loads(x) for x in open(trace_path, encoding="utf-8")]
        self.assertEqual(len(trace), len(calls))
        for call, rec in zip(calls, trace):
            self.assertEqual({"model", "max_tokens", "thinking", "system", "messages", "temperature"}, set(call))
            self.assertEqual(self.system, call["system"][0]["text"])
            blocks = call["messages"][0]["content"]
            self.assertEqual(["image", "text"], [b["type"] for b in blocks])
            text = user_text(call)
            sections = dict(re.findall(r"\[(.+?)\]\n(.*?)(?=\n\n\[|\n\n행동 하나를|\Z)", text, re.S))
            self.assertEqual(TASK_CARDS[task], sections["과제 카드"])
            self.assertEqual("\n".join(rec["actions"]), sections["할 수 있는 행동"])
            for line in sections["지금까지의 행동"].splitlines():
                self.assertRegex(line, r'^(\(없음\)|\d+\. \(해석 불가 응답 — 화면 유지\)|\d+\. \S+에서 ".+")$')
            dump = json.dumps(call, ensure_ascii=False)
            for word in FORBIDDEN:
                self.assertNotIn(word, dump, f"요청에 '{word}' 가 들어갔다")

    def test_research_t1_request_carries_only_screen_task_history_and_actions(self):
        dev = FakeLabDevice(build_defects_on=True)
        client = RecordingClient([0, 1, 1, 2, 1, 3, 1, 2, 3, 1, "done"])
        args = SimpleNamespace(completion_rule=LEGACY_RULE, task="T1", group="BEFORE", run_id=RUN_ID, run_no="01", purpose="validation",
                               policy="llm", model="stub-model", max_steps=40, seed=False, no_shadow=False, batch="b",
                               app_apk="x", harness_apk="y")
        writer = BatchWriter(self.root / "b")
        ident = {"apk_sha256": "b" * 64, "installed_sha256": "b" * 64, "flavor": "before", "defects_on": True}
        execute(dev, args, writer, policy=Llm(TASK_CARDS["T1"], model="stub-model", client=client), identity=ident,
                runs_root=self.root)
        main = client.messages.calls
        trace = writer.trace_dir(RUN_ID) / "trace.jsonl"
        n_main = sum(1 for _ in open(trace, encoding="utf-8"))
        self.check_requests(main[:n_main], trace, "T1")

    def test_t3_db_evidence_never_reaches_the_model(self):
        class Db:
            rows = {5: "ACTIVE"}

            def status_of(self, rid):
                return self.rows.get(rid)

        db = Db()

        def on_click(screen, cid):
            if screen in (S7_DIALOG, S8_DIALOG) and cid == "cancel_yes":
                db.rows[5] = "CANCELLED"

        dev = FakeLabDevice(on_click=on_click)
        client = RecordingClient([2, 3, 1, 1, 0, 3, 0])            # 홈→S7→취소 아니요→다시 취소→예
        writer = BatchWriter(self.root / "t3")
        bridge = ShadowBridge(dev, RUN_ID, "T3")
        run_once(dev, writer, "T3", "BASE", RUN_ID, Llm(TASK_CARDS["T3"], client=client),
                 completion_check=T3CompletionCheck(db, 5), on_main_record=bridge.offer)
        bridge.finish(timeout=1.0)
        self.check_requests(client.messages.calls, writer.trace_dir(RUN_ID) / "trace.jsonl", "T3")


if __name__ == "__main__":
    unittest.main()
