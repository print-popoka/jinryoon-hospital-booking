"""부기 2 7항 — 판정 불가와 분모 (부기 1 2.3 · 1절 표). 군별 실제 loader → D4/도달 → aggregate/CLI.

D4 는 비교 가능한 화면이 하나도 없으면 판정 불가이며 미발화가 아니다. 재현율·오탐률 분모에서 빼고 뺀 수를 낸다.
D8 도달은 S6 과 S4 둘 다다. 분모 0 은 계산 불가이지 0% 가 아니다. /9 고정 출력으로 되돌리지 않는다.
"""
import io
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

from harness import detect
from harness.detect import aggregate, judge_run, load_batch, rate
from harness.detection import SCREENS, reached
from harness.logs import BatchWriter
from harness.runner import run_once
from harness.tests.fake_device import S4, S6, T1_PATH, FakeDevice, PlanPolicy


def st(screen):
    return {"screen": screen, "action": None, "raw_state": {"selected": [], "candidates": []}}


@mock.patch("harness.runner.time.sleep", lambda s: None)
class NaDenominatorTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.batch = Path(self.tmp.name) / "na"
        self.writer = BatchWriter(self.batch)

    def tearDown(self):
        self.tmp.cleanup()

    def add_run(self, run_id, task, plan, group="BEFORE", **dev_kw):
        dev = FakeDevice(**dev_kw)
        meta = run_once(dev, self.writer, task, group, run_id, PlanPolicy(dev, plan),
                        completion_check=_AlwaysActive() if task == "T3" else None)
        self.writer.index(meta)
        self.writer.assignment({"arm": group, "run_no": "01", "scenario": task, "task_variant": "x",
                                "task_hash": "x", "run_id": run_id, "rng_seed": 1})

    def test_d8_needs_both_s6_and_s4(self):
        self.assertEqual([S6, S4], SCREENS["D8"])
        self.assertFalse(reached("D8", [st(S6)]))
        self.assertFalse(reached("D8", [st(S4)]))
        self.assertTrue(reached("D8", [st(S4), st(S6)]))
        run = {"run_id": "r", "task": "T1", "result": "포기", "steps": [st(S6)], "d6_steps": [st(S6)]}
        self.assertTrue(judge_run(run)["D8"].startswith("판정 불가"))

    def test_d4_without_comparable_screen_is_na_and_leaves_the_denominator(self):
        self.add_run("t1", "T1", T1_PATH + ["done"])                       # 뒤로가기 없음 → D4 비교 불가
        agg = aggregate(load_batch(self.batch, "BEFORE", official=False))
        d4 = agg["defects"]["D4"]
        self.assertEqual("판정 불가", d4["status"])
        self.assertFalse(d4["batch"])
        r = agg["rate"]
        self.assertIn("D4", r["excluded"])
        self.assertEqual(9 - len(r["excluded"]), r["denominator"])
        self.assertEqual(len([d for d, v in agg["defects"].items() if v["status"] == "발화"]), r["numerator"])

    def test_d4_with_a_comparable_screen_is_measured(self):
        self.add_run("a", "T1", ["id:home_my_reservations", "id:reservation_item", "id:header_back",
                                 "id:home_my_reservations", "id:reservation_item", "id:os:back", "포기"],
                     d4_header_home=True)
        d4 = aggregate(load_batch(self.batch, "BEFORE", official=False))["defects"]["D4"]
        self.assertEqual("발화", d4["status"])

    def test_zero_denominator_is_not_computable_not_zero_percent(self):
        self.assertEqual({"numerator": 0, "denominator": 0, "excluded": list("x"), "value": None},
                         {**rate({"x": {"status": "판정 불가"}}), "excluded": list("x")})
        self.add_run("t3", "T3", ["포기"])                                 # S1 에서 바로 포기
        agg = aggregate(load_batch(self.batch, "BEFORE", official=False))
        self.assertEqual(0, agg["rate"]["denominator"])
        self.assertIsNone(agg["rate"]["value"])

    def test_cli_prints_the_excluded_count_and_never_a_fixed_nine(self):
        self.add_run("t1", "T1", T1_PATH + ["done"])
        out = io.StringIO()
        with redirect_stdout(out), mock.patch("sys.argv", ["detect", "--before", str(self.batch), "--validation"]):
            detect.main()
        text = out.getvalue()
        self.assertNotIn("/ 9", text)
        self.assertNotIn("/9", text)
        self.assertIn("판정 불가 제외", text)
        self.assertIn("검증용", text)

    def test_cli_prints_not_computable_for_zero_denominator(self):
        self.add_run("t3", "T3", ["포기"])
        out = io.StringIO()
        with redirect_stdout(out), mock.patch("sys.argv", ["detect", "--before", str(self.batch), "--validation"]):
            detect.main()
        self.assertIn("계산 불가", out.getvalue())


class _AlwaysActive:
    """T3 런을 돌리기 위한 최소 완료 확인: 대상 예약은 끝까지 ACTIVE."""

    reservation_id = 1
    before_status = "ACTIVE"

    def check(self, step, transition):
        return {"reservation_id": 1, "before_status": "ACTIVE", "after_status": "ACTIVE", "query_ok": True,
                "complete": False, "environment_error": False}


if __name__ == "__main__":
    unittest.main()
