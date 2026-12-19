"""R2 runner/detector integration with an explicit fake graph. Not device verification."""
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from harness.completion import RULE, R2_RULE, is_complete
from harness.detect import BatchContractError, ensure_single_protocol, judge_run
from harness.logs import BatchWriter, SUMMARY_FILE, POST_TRACE_FILE
from harness.runner import run_once
from harness.tests.fake_device import FakeDevice, PlanPolicy, SCREENS, EDGES, S6, S7, cand

RECEIPT = "BookingCompleteActivity"


class R2ContractTest(unittest.TestCase):
    def test_receipt_is_required_and_legacy_transition_is_not_accepted(self):
        for task in ("T1", "T2"):
            self.assertTrue(is_complete(task, S6, RECEIPT, R2_RULE))
            self.assertFalse(is_complete(task, S6, S7, R2_RULE))
            self.assertFalse(is_complete(task, S6, RECEIPT, RULE))
        with self.assertRaises(ValueError):
            is_complete("T1", S6, RECEIPT, "unknown")

    @mock.patch("harness.runner.time.sleep", lambda _: None)
    def test_both_groups_keep_main_boundary_and_five_post_steps_separate(self):
        for group in ("BASE", "BEFORE"):
            with self.subTest(group=group), tempfile.TemporaryDirectory() as tmp, \
                    mock.patch.dict(SCREENS, {RECEIPT: [cand("receipt_reservations", "내 예약 보기")]}), \
                    mock.patch.dict(EDGES, {(S6, "confirm_submit"): RECEIPT, (RECEIPT, "receipt_reservations"): S7}):
                dev = FakeDevice(start=S6)
                policy = PlanPolicy(dev, ["id:confirm_submit", "id:receipt_reservations"] + [None] * 4)
                writer = BatchWriter(Path(tmp))
                meta = run_once(dev, writer, "T1", group, "r2", policy, completion_rule=R2_RULE)
                folder = writer.trace_dir("r2")
                summary = json.loads((folder / SUMMARY_FILE).read_text())
                self.assertEqual(("완료", 2), (meta["result"], meta["steps"]))
                self.assertEqual((2, 5, R2_RULE), (summary["completion_step"], summary["post_steps"], summary["completion_rule"]))
                self.assertEqual(1, len((folder / "trace.jsonl").read_text().splitlines()))
                self.assertEqual(5, len((folder / POST_TRACE_FILE).read_text().splitlines()))

    def test_invalid_budget_is_rejected_before_device_access(self):
        for budget in (0, 41, 45, -1, True):
            with self.subTest(budget=budget), self.assertRaises(ValueError):
                run_once(None, None, "T1", "BASE", "r2", None, max_steps=budget, completion_rule=R2_RULE)

    @mock.patch("harness.runner.time.sleep", lambda _: None)
    def test_t2_has_no_post_and_t1_at_forty_has_no_extra_call(self):
        for task, leading, expected_post in (("T2", 0, 0), ("T1", 38, 0), ("T1", 37, 1)):
            with self.subTest(task=task, leading=leading), tempfile.TemporaryDirectory() as tmp, \
                    mock.patch.dict(SCREENS, {RECEIPT: [cand("receipt_reservations", "내 예약 보기")]}), \
                    mock.patch.dict(EDGES, {(S6, "confirm_submit"): RECEIPT}):
                dev = FakeDevice(start=S6)
                policy = PlanPolicy(dev, [None] * leading + ["id:confirm_submit", None])
                writer = BatchWriter(Path(tmp))
                meta = run_once(dev, writer, task, "BASE", "r2", policy, completion_rule=R2_RULE)
                summary = json.loads((writer.trace_dir("r2") / SUMMARY_FILE).read_text())
                self.assertEqual(leading + 2, meta["steps"])
                self.assertEqual(expected_post, summary["post_steps"])
                self.assertLessEqual(summary["calls"]["total"], 40)

    def test_d6_uses_receipt_transition_only_for_r2(self):
        steps = [{"screen": S6}, {"screen": RECEIPT},
                 {"screen": S7, "action": 0, "raw_state": {"candidates": [{"id": "reservation_cancel"}]}}]
        run = {"run_id": "r2", "task": "T1", "result": "완료", "steps": steps[:1],
               "d6_steps": steps, "summary": {"completion_rule": R2_RULE}}
        self.assertEqual("검출", judge_run(run)["D6"])
        run["summary"]["completion_rule"] = RULE
        self.assertNotEqual("검출", judge_run(run)["D6"])

    def test_mixed_versions_or_conflicting_evidence_fail_closed(self):
        r1 = {"summary": {"completion_rule": RULE}}
        r2 = {"summary": {"completion_rule": R2_RULE}}
        with self.assertRaises(BatchContractError):
            ensure_single_protocol([r1, r2])
        with self.assertRaises(BatchContractError):
            ensure_single_protocol([{"summary": {"completion_rule": R2_RULE},
                                     "manifest": {"rules": {"completion": RULE}}}])
