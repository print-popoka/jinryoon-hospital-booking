from harness.completion import RULE as LEGACY_RULE
"""근거 타임라인의 PC 쪽 (인계 v3 5절): 끝난 런의 리뷰 자료를 스키마·크기·실행 ID·설정 지문을 검사해 앱 전용 폴더로 보낸다.
다른 실행을 덮어쓰지 않는다. B 신호는 넣지 않는다(앱이 스스로 계산한 state.json 을 보여 준다).
"""
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

from harness.logs import BatchWriter
from harness.research_session import SessionContractError, build_review, config_hash, export_review
from harness.runner import execute
from harness.tests.fake_device import T1_PATH, FakeLabDevice, PlanPolicy


class ReviewExportTest(unittest.TestCase):
    def setUp(self):
        self.no_sleep = mock.patch("harness.runner.time.sleep", lambda s: None)   # setUp 에서도 주입 대기를 건너뛴다
        self.no_sleep.start()
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.dev = FakeLabDevice(build_defects_on=True)
        args = SimpleNamespace(completion_rule=LEGACY_RULE, task="T1", group="BEFORE", run_id="rv1", run_no="01", purpose="validation",
                               policy="scripted", model="m", max_steps=40, seed=False, no_shadow=False, batch="b",
                               app_apk="x", harness_apk="y")
        self.writer = BatchWriter(self.root / "b")
        ident = {"apk_sha256": "b" * 64, "installed_sha256": "b" * 64, "flavor": "before", "defects_on": True}
        execute(self.dev, args, self.writer, policy=PlanPolicy(self.dev, T1_PATH + ["id:reservation_item", "done"]),
                identity=ident, runs_root=self.root)
        self.trace_dir = self.writer.trace_dir("rv1")

    def tearDown(self):
        self.no_sleep.stop()
        self.tmp.cleanup()

    def test_review_has_config_answer_steps_and_no_b_signals(self):
        r = build_review(self.trace_dir)
        self.assertEqual(("lab_review_v1", "rv1", "validation", "BEFORE", "T1", "완료"),
                         (r["schema"], r["run_id"], r["purpose"], r["group"], r["task"], r["result"]))
        self.assertEqual([True] * 9, r["answer_mask"])
        self.assertEqual(config_hash([True] * 9), r["config_hash"])
        self.assertEqual(["main"] * 9 + ["post"] * 2, [s["phase"] for s in r["steps"]])
        self.assertEqual("dept_internal", r["steps"][0]["chosen_id"])
        text = json.dumps(r, ensure_ascii=False)
        self.assertNotIn("신호", text)
        self.assertNotIn("thought", text)

    def test_export_writes_once_and_refuses_to_overwrite_another_version(self):
        path = export_review(self.dev, self.trace_dir)
        self.assertEqual("files/lab/review/rv1/review.json", path)
        self.assertEqual(json.loads(self.dev.app_files[path]), build_review(self.trace_dir))
        export_review(self.dev, self.trace_dir)                              # 같은 내용이면 그대로
        other = json.loads(self.dev.app_files[path])
        other["result"] = "포기"
        self.dev.app_files[path] = json.dumps(other)
        with self.assertRaises(SessionContractError):
            export_review(self.dev, self.trace_dir)

    def test_export_refuses_oversized_or_mismatched_runs(self):
        with mock.patch("harness.research_session.REVIEW_MAX_BYTES", 100):
            with self.assertRaises(SessionContractError):
                export_review(self.dev, self.trace_dir)
        manifest = json.loads((self.trace_dir / "session_manifest.json").read_text())
        manifest["run_id"] = "other"
        (self.trace_dir / "session_manifest.json").write_text(json.dumps(manifest))
        with self.assertRaises(SessionContractError):
            build_review(self.trace_dir)


if __name__ == "__main__":
    unittest.main()
