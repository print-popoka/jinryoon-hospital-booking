"""부기 2 4항 + 인계 v3 2.4 — 군 분리와 목적(연구/시연) 차단. 실제 파일 혼합 배치 → 실제 detect CLI.

같은 혼합 경로를 --before 와 --base 에 함께 줘도 군이 섞이지 않는다. D4 는 군별로만 합친다.
군/assignment 누락·충돌·중복 run_id·미지 군은 오류다. 폴더명·run_id 접두사로 군을 추측하지 않는다.
정식 집계는 purpose=research, mode=RESEARCH, 군별 0/9·9/9 검증을 통과한 런만 받는다.
"""
import csv
import io
import json
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

from harness import detect
from harness.detect import BatchContractError, aggregate, load_batch
from harness.logs import BatchWriter
from harness.research_session import MANIFEST_NAME, build_manifest, expected_mask
from harness.runner import run_once
from harness.tests.fake_device import FakeDevice, PlanPolicy

APP_ID = {"BASE": {"apk_sha256": "a" * 64, "installed_sha256": "a" * 64, "flavor": "base", "defects_on": False},
          "BEFORE": {"apk_sha256": "b" * 64, "installed_sha256": "b" * 64, "flavor": "before", "defects_on": True}}


@mock.patch("harness.runner.time.sleep", lambda s: None)
class MixedGroupTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.batch = Path(self.tmp.name) / "mixed"
        self.writer = BatchWriter(self.batch)

    def tearDown(self):
        self.tmp.cleanup()

    def add_run(self, run_id, group, plan, arm=None, purpose="research", mode="RESEARCH", manifest=True,
                app_identity=None, dev_kw=None):
        dev = FakeDevice(**(dev_kw or {}))
        meta = run_once(dev, self.writer, "T1", group, run_id, PlanPolicy(dev, plan))
        self.writer.index(meta)
        self.writer.assignment({"arm": arm or group, "run_no": "01", "scenario": "T1", "task_variant": "T1@x",
                                "task_hash": "x", "run_id": run_id, "rng_seed": 1})
        if manifest:
            m = build_manifest(purpose=purpose, mode=mode, group=group, task="T1", run_id=run_id,
                               batch=self.batch.name, app_identity=app_identity or APP_ID.get(group, APP_ID["BASE"]),
                               harness_identity={"harness_apk_sha256": "h" * 64}, policy="scripted")
            (self.batch / "traces" / run_id / MANIFEST_NAME).write_text(json.dumps(m, ensure_ascii=False))

    def rewrite_csv(self, name, fn):
        path = self.batch / name
        with open(path, encoding="utf-8") as f:
            rows = list(csv.DictReader(f))
            cols = list(rows[0].keys())
        rows = fn(rows)
        with open(path, "w", newline="", encoding="utf-8") as f:
            w = csv.DictWriter(f, fieldnames=cols)
            w.writeheader()
            w.writerows(rows)

    # ---------- 분리 ----------

    def test_same_mixed_path_for_both_arms_stays_separated(self):
        self.add_run("x_1", "BEFORE", ["id:home_my_reservations", "id:reservation_item", "id:header_back", "포기"],
                     dev_kw={"d4_header_home": True})
        self.add_run("x_2", "BASE", ["id:home_my_reservations", "id:reservation_item", "id:os:back", "포기"])
        before = load_batch(self.batch, "BEFORE")
        base = load_batch(self.batch, "BASE")
        self.assertEqual(["x_1"], [r["run_id"] for r in before])
        self.assertEqual(["x_2"], [r["run_id"] for r in base])
        # 두 군을 합치면 S8 에서 앱 뒤로 {S1}, 기기 뒤로 {S7} 로 D4 가 발화한다. 군별로는 비교 불가다
        self.assertEqual("판정 불가", aggregate(before)["defects"]["D4"]["status"])
        self.assertEqual("판정 불가", aggregate(base)["defects"]["D4"]["status"])
        self.assertTrue(aggregate(before + base)["defects"]["D4"]["batch"])      # 섞으면 생기는 교차군 신호

    def test_cli_accepts_the_same_mixed_path_twice(self):
        self.add_run("x_1", "BEFORE", ["포기"])
        self.add_run("x_2", "BASE", ["포기"])
        out = io.StringIO()
        with redirect_stdout(out), mock.patch("sys.argv", ["detect", "--before", str(self.batch), "--base", str(self.batch)]):
            detect.main()
        text = out.getvalue()
        self.assertIn("BEFORE", text)
        self.assertIn("BASE", text)
        self.assertIn("1런", text)
        self.assertNotIn("/9 =", text)

    def test_group_is_never_guessed_from_names(self):
        self.add_run("before_T1_01", "BASE", ["포기"])
        self.assertEqual(["before_T1_01"], [r["run_id"] for r in load_batch(self.batch, "BASE")])
        self.assertEqual([], load_batch(self.batch, "BEFORE"))

    # ---------- 계약 위반은 오류 ----------

    def test_assignment_conflict_is_an_error(self):
        self.add_run("c_1", "BEFORE", ["포기"], arm="BASE")
        with self.assertRaisesRegex(BatchContractError, "충돌"):
            load_batch(self.batch, "BEFORE")

    def test_missing_assignment_is_an_error(self):
        self.add_run("m_1", "BASE", ["포기"])
        self.rewrite_csv("assignment.csv", lambda rows: [])
        with self.assertRaisesRegex(BatchContractError, "assignment"):
            load_batch(self.batch, "BASE")

    def test_missing_group_is_an_error(self):
        self.add_run("g_1", "BASE", ["포기"])
        self.rewrite_csv("runs_index.csv", lambda rows: [{**r, "group": ""} for r in rows])
        with self.assertRaisesRegex(BatchContractError, "군"):
            load_batch(self.batch, "BASE")

    def test_duplicate_run_id_is_an_error(self):
        self.add_run("d_1", "BASE", ["포기"])
        self.rewrite_csv("runs_index.csv", lambda rows: rows + rows)
        with self.assertRaisesRegex(BatchContractError, "중복"):
            load_batch(self.batch, "BASE")

    def test_unknown_group_is_an_error(self):
        self.add_run("u_1", "AFTER", ["포기"])
        with self.assertRaisesRegex(BatchContractError, "미지"):
            load_batch(self.batch, "BASE")

    # ---------- 목적/모드/마스크 ----------

    def test_demo_run_in_an_official_batch_stops_with_an_error(self):
        self.add_run("demo_1", "BEFORE", ["포기"], purpose="demo", mode="DEMO")
        with self.assertRaisesRegex(BatchContractError, "demo"):
            load_batch(self.batch, "BEFORE")
        with self.assertRaisesRegex(BatchContractError, "demo"):
            load_batch(self.batch, "BEFORE", official=False)             # 검증용 집계에도 시연은 넣지 않는다

    def test_legacy_run_without_purpose_is_isolated(self):
        self.add_run("old_1", "BASE", ["포기"], manifest=False)
        with self.assertRaisesRegex(BatchContractError, "목적"):
            load_batch(self.batch, "BASE")
        self.assertEqual(["old_1"], [r["run_id"] for r in load_batch(self.batch, "BASE", official=False)])

    def test_mask_that_does_not_match_the_group_is_an_error(self):
        wrong = dict(APP_ID["BASE"])                                      # BEFORE 라 하면서 결함 0/9 빌드
        self.add_run("w_1", "BEFORE", ["포기"], app_identity=wrong)
        with self.assertRaisesRegex(BatchContractError, "마스크"):
            load_batch(self.batch, "BEFORE")

    def test_expected_masks(self):
        self.assertEqual([False] * 9, expected_mask("BASE"))
        self.assertEqual([True] * 9, expected_mask("BEFORE"))


if __name__ == "__main__":
    unittest.main()
