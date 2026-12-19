"""부기 2 2항 — T1 확정 후 D6 관찰 창. fake 기기/정책 → 실제 runner → 파일 → 실제 detect (인계 v3 9절 첫 줄).

    c = 최초 완료 전이를 관측한 반복 번호. 관찰 정책 응답은 c+1 부터 최대 min(5, 40-c) 회.
    기존 trace/driver_log/runs_index 는 완료 경계까지. 관찰은 별도 파일. D6 만 관찰을 읽는다.
"""
import csv
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from harness.detect import aggregate, judge_run, load_batch
from harness.logs import BatchWriter
from harness.runner import PHASE_MAIN, PHASE_SEED, run_once
from harness.tests.fake_device import S7, T1_PATH, FakeDevice, PlanPolicy


def noops(n):
    return ["id:dept_ortho"] * n                    # S1 에서 화면이 바뀌지 않는 후보


def read_jsonl(path):
    return [json.loads(line) for line in open(path, encoding="utf-8") if line.strip()]


def read_csv(path):
    with open(path, encoding="utf-8") as f:
        return list(csv.DictReader(f))


@mock.patch("harness.runner.time.sleep", lambda s: None)
class ObservationWindowTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.batch = Path(self.tmp.name) / "b"
        self.writer = BatchWriter(self.batch)

    def tearDown(self):
        self.tmp.cleanup()

    def run_t1(self, run_id, n_noops, post_plan, task="T1", phase=PHASE_MAIN, **dev_kw):
        dev = FakeDevice(**dev_kw)
        policy = PlanPolicy(dev, noops(n_noops) + T1_PATH + post_plan)
        meta = run_once(dev, self.writer, task, "BASE", run_id, policy, phase=phase)
        self.writer.index(meta)
        self.writer.assignment({"arm": "BASE", "run_no": "01", "scenario": task, "task_variant": f"{task}@BASE",
                                "task_hash": "x", "run_id": run_id, "rng_seed": 1})
        return meta, policy, dev

    def files(self, run_id):
        d = self.batch / "traces" / run_id
        return (read_jsonl(d / "trace.jsonl"), json.loads((d / "completion_boundary.json").read_text()),
                read_jsonl(d / "post_complete_trace.jsonl"), json.loads((d / "run_summary_v2.json").read_text()))

    # ---------- c 와 관찰 한도 ----------

    def test_c34_gives_five_observation_steps(self):
        post = ["id:reservation_item", "id:header_back", "id:reservation_item", "id:header_back", "id:reservation_item"]
        meta, policy, _ = self.run_t1("r34", 24, post)
        self.assertEqual(("완료", 34), (meta["result"], meta["steps"]))
        main, boundary, obs, summary = self.files("r34")
        self.assertEqual(list(range(1, 34)), [r["step"] for r in main])           # 주과업은 c-1 까지
        self.assertEqual((34, S7, None), (boundary["step"], boundary["screen"], boundary["action"]))
        self.assertEqual(list(range(35, 40)), [r["global_step"] for r in obs])
        self.assertEqual([1, 2, 3, 4, 5], [r["post_step"] for r in obs])
        self.assertTrue(all(r["phase"] == "post_complete" for r in obs))
        self.assertEqual(33 + 5, policy.calls)
        self.assertEqual((34, 5, "관찰5스텝", False),
                         (summary["completion_step"], summary["post_steps"], summary["post_end"], summary["post_truncated"]))
        self.assertEqual({"main": 33, "post": 5, "total": 38}, summary["calls"])
        self.assertEqual(33 * 10, summary["tokens"]["main"]["in"])
        self.assertEqual(5 * 10, summary["tokens"]["post"]["in"])
        self.assertEqual(33 * 10, meta["usage_in"])                                 # runs_index 는 주과업 비용만

    def test_c38_gives_two_and_marks_truncation(self):
        meta, policy, _ = self.run_t1("r38", 28, ["id:reservation_item", "id:header_back"] * 3)
        _, boundary, obs, summary = self.files("r38")
        self.assertEqual(38, meta["steps"])
        self.assertEqual([39, 40], [r["global_step"] for r in obs])
        self.assertEqual(37 + 2, policy.calls)
        self.assertEqual(("전체40", True), (summary["post_end"], summary["post_truncated"]))

    def test_c40_gives_zero_and_no_41st_call(self):
        meta, policy, _ = self.run_t1("r40", 30, ["id:reservation_item"] * 5)
        _, boundary, obs, summary = self.files("r40")
        self.assertEqual(("완료", 40), (meta["result"], meta["steps"]))
        self.assertEqual([], obs)
        self.assertEqual(39, policy.calls)
        self.assertEqual((0, "전체40", True), (summary["post_steps"], summary["post_end"], summary["post_truncated"]))

    # ---------- 종료 사유 ----------

    def test_done_ends_observation_and_keeps_completion(self):
        meta, policy, _ = self.run_t1("rdone", 0, ["done", "id:reservation_item"])
        _, _, obs, summary = self.files("rdone")
        self.assertEqual("완료", meta["result"])
        self.assertEqual(1, len(obs))
        self.assertEqual((True, None), (obs[0]["policy_done"], obs[0]["action"]))
        self.assertEqual("done", summary["post_end"])
        post_rows = read_csv(self.batch / "post_complete_driver_log.csv")
        self.assertIn("POLICY_DONE", [r["action_type"] for r in post_rows])

    def test_give_up_ends_observation(self):
        meta, _, _ = self.run_t1("rgive", 0, ["포기"])
        self.assertEqual("완료", meta["result"])
        self.assertEqual("포기", self.files("rgive")[3]["post_end"])

    def test_app_exit_ends_observation_without_erasing_completion(self):
        meta, _, _ = self.run_t1("rexit", 0, ["id:reservation_item", "id:header_back"], exit_after_click=10)
        _, _, obs, summary = self.files("rexit")
        self.assertEqual("완료", meta["result"])
        self.assertEqual(("이탈", 1), (summary["post_end"], summary["post_steps"]))
        post_rows = read_csv(self.batch / "post_complete_driver_log.csv")
        self.assertIn("APP_EXIT", [r["action_type"] for r in post_rows])

    def test_environment_error_ends_observation(self):
        meta, _, _ = self.run_t1("renv", 0, ["id:reservation_item"], fail_dump_at=11)
        summary = self.files("renv")[3]
        self.assertEqual("완료", meta["result"])
        self.assertEqual(("환경오류", 0), (summary["post_end"], summary["post_steps"]))

    def test_unparsed_responses_consume_the_budget(self):
        meta, policy, _ = self.run_t1("runp", 0, [None] * 6)
        summary = self.files("runp")[3]
        self.assertEqual((5, "관찰5스텝"), (summary["post_steps"], summary["post_end"]))
        self.assertEqual(9 + 5, policy.calls)

    # ---------- 적용 범위 ----------

    def test_t2_has_no_window(self):
        meta, policy, _ = self.run_t1("rt2", 0, ["id:reservation_item"] * 5, task="T2")
        d = self.batch / "traces" / "rt2"
        summary = json.loads((d / "run_summary_v2.json").read_text())
        self.assertEqual("완료", meta["result"])
        self.assertEqual(9, policy.calls)
        self.assertFalse((d / "post_complete_trace.jsonl").exists())
        self.assertEqual((0, "해당없음"), (summary["post_steps"], summary["post_end"]))

    def test_seed_phase_has_no_window(self):
        meta, policy, _ = self.run_t1("rseed", 0, ["id:reservation_item"] * 5, phase=PHASE_SEED)
        d = self.batch / "traces" / "rseed"
        self.assertEqual(9, policy.calls)
        self.assertFalse((d / "post_complete_trace.jsonl").exists())
        self.assertEqual("seed", json.loads((d / "run_summary_v2.json").read_text())["phase"])

    # ---------- 주과업 기록 불변 ----------

    def test_main_logs_do_not_depend_on_what_happens_after_completion(self):
        self.run_t1("ra", 3, ["done"])
        self.run_t1("rb", 3, ["id:reservation_item", "id:header_back", "id:reservation_item", "id:header_back", "포기"])
        rows = read_csv(self.batch / "driver_log.csv")
        sids = {}
        for r in rows:
            if r["action_type"] == "BUTTON_CLICK" and r["screen"] == "Launcher":
                sids[r["session_id"]] = r["action_detail"].split("participant=")[1]
        by_run = {"ra": [], "rb": []}
        for r in rows:
            by_run[sids[r["session_id"]]].append((r["screen"], r["action_type"], r["action_detail"].replace("ra", "X").replace("rb", "X")))
        self.assertEqual(by_run["ra"], by_run["rb"])
        self.assertEqual(1, sum(1 for r in by_run["rb"] if r[1] == "PAYMENT_COMPLETE"))
        self.assertEqual(1, sum(1 for r in by_run["rb"] if r[1] == "TASK_COMPLETE"))
        strip = lambda recs: [{k: v for k, v in r.items() if k not in ("ts", "run_id")} for r in recs]
        self.assertEqual(strip(self.files("ra")[0]), strip(self.files("rb")[0]))

    # ---------- detect: 관찰은 D6 만 ----------

    def test_d6_reads_observation_and_other_predicates_do_not(self):
        self.run_t1("rd6", 0, ["id:reservation_cancel", "id:cancel_no"])
        # D4 형태의 뒤로가기 갈림을 관찰 구간에만 만든다: 포함되면 D4 가 발화한다
        self.run_t1("rd4", 0, ["id:reservation_item", "id:header_back", "id:home_my_reservations",
                               "id:reservation_item", "id:os:back"], d4_header_home=True)
        runs = load_batch(self.batch, "BASE", official=False)
        by = {r["run_id"]: r for r in runs}
        self.assertEqual("검출", judge_run(by["rd6"])["D6"])
        self.assertEqual("미검출", judge_run(by["rd4"])["D6"])
        agg = aggregate(runs)
        self.assertEqual("판정 불가", agg["defects"]["D4"]["status"])          # 주과업에는 뒤로가기가 없다
        self.assertEqual(9, len(by["rd6"]["steps"]))                          # 주과업 스텝만

    def test_d6_with_zero_observation_steps_is_undeterminable_not_a_miss(self):
        """코드 검토 지적(2026-09-25): 관찰 정책 응답이 0스텝이면 D6 는 잰 적이 없다 → 판정 불가 (7항 원칙, 인계 v3 2.2)."""
        self.run_t1("renv0", 0, ["id:reservation_item"], fail_dump_at=11)         # 첫 관찰 덤프 실패
        self.run_t1("rc40", 30, ["id:reservation_item"] * 5)                      # c=40, 한도 0
        self.run_t1("rc38", 28, ["id:reservation_item", "id:header_back"])        # 2스텝 관찰, 취소 없음
        self.run_t1("renv1", 0, ["id:reservation_cancel", "id:cancel_no"], fail_dump_at=12)  # 1스텝 본 뒤 환경오류
        by = {r["run_id"]: r for r in load_batch(self.batch, "BASE", official=False)}
        self.assertTrue(judge_run(by["renv0"])["D6"].startswith("판정 불가"), judge_run(by["renv0"])["D6"])
        self.assertTrue(judge_run(by["rc40"])["D6"].startswith("판정 불가"), judge_run(by["rc40"])["D6"])
        self.assertEqual("미검출", judge_run(by["rc38"])["D6"])
        self.assertEqual("검출", judge_run(by["renv1"])["D6"])                    # 본 만큼으로 판정
        d6 = aggregate([by["renv0"], by["rc40"]])["defects"]["D6"]
        self.assertEqual(("판정 불가", 0), (d6["status"], d6["reached"]))

    def test_validate_checks_the_new_files(self):
        from harness.validate import validate_batch
        self.run_t1("rv", 0, ["id:reservation_item", "id:header_back", "done"])
        r = validate_batch(self.batch)
        self.assertEqual([], r["schema_problems"])
        self.assertEqual([], r["pair_problems"])
        self.assertEqual([], r["post_problems"])
        self.assertEqual(3, r["post_steps"])
        (self.batch / "traces" / "rv" / "post_complete_trace.jsonl").write_text("", encoding="utf-8")
        self.assertTrue(validate_batch(self.batch)["post_problems"])

    def test_missing_observation_is_an_error_not_a_silent_miss(self):
        self.run_t1("rmiss", 0, ["id:reservation_item", "id:reservation_item"])
        (self.batch / "traces" / "rmiss" / "post_complete_trace.jsonl").write_text("", encoding="utf-8")
        with self.assertRaises(Exception) as ctx:
            load_batch(self.batch, "BASE", official=False)
        self.assertIn("관찰", str(ctx.exception))


if __name__ == "__main__":
    unittest.main()
