"""부기 2 3항 — T3 완주 = 취소창→S7 전이 + 실행 전에 특정한 같은 예약 ID 의 ACTIVE→CANCELLED (읽기 전용 조회).

S7/S8 전이 → 실제 runner → 읽기 전용 DB 어댑터(여기서는 가짜 DB) → 완료/index. 실제 기기 DB 확인은
verification/v3/device_checks.py 의 T3 시나리오가 따로 한다 (인계 v3 9절 둘째 줄).
"""
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from harness.logs import BatchWriter
from harness.reservation_state import DbQueryError, PrepFailure, T3CompletionCheck, select_t3_target
from harness.runner import run_once
from harness.tests.fake_device import S7_DIALOG, S8_DIALOG, FakeDevice, PlanPolicy

TARGET = 7


class FakeDb:
    """reservations 테이블의 _id → status. cancel_yes 가 눌리면 cancel_id 를 CANCELLED 로 바꾼다."""

    def __init__(self, cancel_id=TARGET, rows=None, fail=False, delete_on_yes=False):
        self.rows = dict(rows or {TARGET: "ACTIVE", 8: "ACTIVE"})
        self.cancel_id = cancel_id
        self.fail = fail
        self.delete_on_yes = delete_on_yes
        self.queries = 0

    def on_click(self, screen, cid):
        if screen in (S7_DIALOG, S8_DIALOG) and cid == "cancel_yes":
            if self.delete_on_yes:
                self.rows.pop(self.cancel_id, None)
            else:
                self.rows[self.cancel_id] = "CANCELLED"

    def status_of(self, rid):
        self.queries += 1
        if self.fail:
            raise DbQueryError("readonly 연결 실패")
        return self.rows.get(rid)

    def active_rows(self):
        return [{"id": k, "status": v} for k, v in sorted(self.rows.items()) if v == "ACTIVE"]


@mock.patch("harness.runner.time.sleep", lambda s: None)
class T3CompletionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.batch = Path(self.tmp.name) / "b"
        self.writer = BatchWriter(self.batch)

    def tearDown(self):
        self.tmp.cleanup()

    def run_t3(self, run_id, plan, db):
        dev = FakeDevice(on_click=db.on_click)
        check = T3CompletionCheck(db, TARGET)
        meta = run_once(dev, self.writer, "T3", "BASE", run_id, PlanPolicy(dev, plan), completion_check=check)
        d = self.batch / "traces" / run_id
        ev_path = d / "completion_evidence.jsonl"
        ev = [json.loads(x) for x in open(ev_path, encoding="utf-8")] if ev_path.exists() else []
        trace = [json.loads(x) for x in open(d / "trace.jsonl", encoding="utf-8")]
        return meta, ev, trace

    def test_s7_card_no_returns_to_s7_but_stays_active(self):
        meta, ev, _ = self.run_t3("s7no", ["id:home_my_reservations", "id:reservation_cancel", "id:cancel_no", "포기"],
                                  FakeDb())
        self.assertEqual("포기", meta["result"])
        self.assertEqual(1, len(ev))
        self.assertEqual(("ACTIVE", "ACTIVE", True), (ev[0]["before_status"], ev[0]["after_status"], ev[0]["query_ok"]))
        self.assertFalse(ev[0]["complete"])

    def test_s8_no_then_back_to_s7_is_not_completion(self):
        meta, ev, _ = self.run_t3("s8no", ["id:home_my_reservations", "id:reservation_item", "id:detail_cancel",
                                           "id:cancel_no", "id:header_back", "포기"], FakeDb())
        self.assertEqual("포기", meta["result"])
        self.assertEqual([], ev)                                  # 완료 후보 전이 자체가 없다

    def test_s8_yes_completes_when_the_same_id_is_cancelled(self):
        db = FakeDb()
        meta, ev, _ = self.run_t3("s8yes", ["id:home_my_reservations", "id:reservation_item", "id:detail_cancel",
                                            "id:cancel_yes"], db)
        self.assertEqual(("완료", 5), (meta["result"], meta["steps"]))
        self.assertEqual((TARGET, "CANCELLED", True), (ev[-1]["reservation_id"], ev[-1]["after_status"], ev[-1]["complete"]))

    def test_s7_card_yes_completes(self):
        meta, ev, _ = self.run_t3("s7yes", ["id:home_my_reservations", "id:reservation_cancel", "id:cancel_yes"], FakeDb())
        self.assertEqual(("완료", 4), (meta["result"], meta["steps"]))

    def test_cancelling_another_row_is_not_success(self):
        meta, ev, _ = self.run_t3("other", ["id:home_my_reservations", "id:reservation_cancel", "id:cancel_yes", "포기"],
                                  FakeDb(cancel_id=8))
        self.assertEqual("포기", meta["result"])
        self.assertEqual("ACTIVE", ev[0]["after_status"])

    def test_deleted_row_is_an_environment_error(self):
        meta, ev, _ = self.run_t3("gone", ["id:home_my_reservations", "id:reservation_cancel", "id:cancel_yes"],
                                  FakeDb(delete_on_yes=True))
        self.assertEqual("환경오류", meta["result"])
        self.assertEqual((None, True, False), (ev[0]["after_status"], ev[0]["query_ok"], ev[0]["complete"]))

    def test_query_failure_is_an_environment_error(self):
        meta, ev, _ = self.run_t3("qfail", ["id:home_my_reservations", "id:reservation_cancel", "id:cancel_yes"],
                                  FakeDb(fail=True))
        self.assertEqual("환경오류", meta["result"])
        self.assertFalse(ev[0]["query_ok"])

    def test_db_evidence_never_enters_the_trace(self):
        _, _, trace = self.run_t3("s8yes2", ["id:home_my_reservations", "id:reservation_item", "id:detail_cancel",
                                             "id:cancel_yes"], FakeDb())
        text = json.dumps(trace, ensure_ascii=False)
        for word in ("CANCELLED", "ACTIVE", "reservation_id", "after_status"):
            self.assertNotIn(word, text)

    def test_t3_without_a_db_check_is_refused(self):
        dev = FakeDevice()
        with self.assertRaises(ValueError):
            run_once(dev, self.writer, "T3", "BASE", "nocheck", PlanPolicy(dev, ["포기"]))

    def test_target_must_be_exactly_one_active_row(self):
        self.assertEqual(TARGET, select_t3_target(FakeDb(rows={TARGET: "ACTIVE", 8: "CANCELLED"})))
        with self.assertRaises(PrepFailure):
            select_t3_target(FakeDb(rows={TARGET: "ACTIVE", 8: "ACTIVE"}))
        with self.assertRaises(PrepFailure):
            select_t3_target(FakeDb(rows={TARGET: "CANCELLED"}))


if __name__ == "__main__":
    unittest.main()
