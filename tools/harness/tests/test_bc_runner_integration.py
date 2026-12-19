from harness.completion import RULE as LEGACY_RULE
"""A 잠금 + B 전달 + C 연결 (인계 v3 1·4·5절, 9절 'A 연구 잠금'·'B 일치/비간섭'·'시연 격리/추적').

가짜 기기(앱 전용 파일·세션 확정·받은편지함 처리만 흉내) → 실제 runner.execute → 실제 BatchWriter·ShadowBridge·detect.
실제 기기 확인은 verification/v3/device_checks_abc.py.
"""
import csv
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

from harness.detect import BatchContractError, load_batch
from harness.logs import BatchWriter
from harness.research_session import SessionContractError, config_hash
from harness.runner import execute
from harness.tests.fake_device import T1_PATH, FakeLabDevice, PlanPolicy

IDENT = {"BASE": {"apk_sha256": "a" * 64, "installed_sha256": "a" * 64, "flavor": "base", "defects_on": False},
         "BEFORE": {"apk_sha256": "b" * 64, "installed_sha256": "b" * 64, "flavor": "before", "defects_on": True}}


def args(**kw):
    base = dict(completion_rule=LEGACY_RULE, task="T1", group="BASE", run_id="r1", run_no="01", purpose="validation", policy="scripted",
                model="m", max_steps=40, seed=False, no_shadow=False, batch="b", app_apk="x", harness_apk="y")
    base.update(kw)
    return SimpleNamespace(**base)


def jsonl(path):
    return [json.loads(x) for x in open(path, encoding="utf-8") if x.strip()]


@mock.patch("harness.runner.time.sleep", lambda s: None)
class ExecuteTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)

    def tearDown(self):
        self.tmp.cleanup()

    def go(self, dev, plan, batch="b", **kw):
        a = args(batch=batch, **kw)
        writer = BatchWriter(self.root / batch)
        policy = PlanPolicy(dev, plan)
        meta = execute(dev, a, writer, policy=policy, identity=IDENT.get(a.group, IDENT["BASE"]), runs_root=self.root)
        return meta, policy, writer.trace_dir(meta["run_id"])

    def test_research_run_locks_the_session_and_mirrors_only_main_frames_to_b(self):
        dev = FakeLabDevice()
        meta, policy, d = self.go(dev, T1_PATH + ["id:reservation_item", "done"], purpose="validation")
        self.assertEqual("완료", meta["result"])
        session = json.loads(dev.app_files["files/lab/session.json"])
        self.assertEqual(("RESEARCH", "finished", "r1"), (session["mode"], session["phase"], session["run_id"]))
        resolved = json.loads((d / "app_resolved.json").read_text())
        self.assertEqual([False] * 9, resolved["flags"])
        frames = sorted(k for k in dev.app_files if k.startswith("files/lab/shadow_inbox/r1/"))
        self.assertEqual(len(jsonl(d / "trace.jsonl")), len(frames))         # 관찰 구간(2스텝)은 보내지 않는다
        status = json.loads((d / "shadow_status.json").read_text())
        self.assertEqual(("complete", len(frames)), (status["status"], status["frames"]))
        self.assertEqual(len(frames), len(jsonl(d / "shadow_frames.jsonl")))
        manifest = json.loads((d / "session_manifest.json").read_text())
        self.assertIn("device", manifest)

    def test_b_on_and_off_leave_the_same_main_logs(self):
        on = FakeLabDevice()
        off = FakeLabDevice()
        _, _, d_on = self.go(on, T1_PATH + ["done"], batch="on")
        _, _, d_off = self.go(off, T1_PATH + ["done"], batch="off", no_shadow=True)
        strip = lambda rs: [{k: v for k, v in r.items() if k != "ts"} for r in rs]      # noqa: E731
        self.assertEqual(strip(jsonl(d_on / "trace.jsonl")), strip(jsonl(d_off / "trace.jsonl")))

        def rows(batch):
            with open(self.root / batch / "driver_log.csv", encoding="utf-8") as f:
                return [(r["screen"], r["action_type"], r["action_detail"]) for r in csv.DictReader(f)]
        self.assertEqual(rows("on"), rows("off"))
        self.assertFalse((d_off / "shadow_status.json").exists())

    def test_group_that_does_not_match_the_app_stops_before_the_first_policy_call(self):
        dev = FakeLabDevice(build_defects_on=False)                          # 앱은 0/9 인데 BEFORE 로 돌리려 한다
        with self.assertRaises(SessionContractError):
            self.go(dev, T1_PATH, group="BEFORE")
        self.assertFalse((self.root / "b" / "traces" / "r1" / "trace.jsonl").exists())

    def test_transmission_failure_is_recorded_and_does_not_change_the_run(self):
        dev = FakeLabDevice(fail_inbox_writes=True)
        meta, _, d = self.go(dev, T1_PATH + ["done"])
        status = json.loads((d / "shadow_status.json").read_text())
        self.assertEqual("완료", meta["result"])
        self.assertEqual("error", status["status"])
        self.assertTrue(status["errors"])

    def test_queue_overflow_is_an_error_not_a_silent_drop(self):
        dev = FakeLabDevice(slow_inbox=0.05)
        with mock.patch("harness.runner.SHADOW_QUEUE_SIZE", 1):
            meta, _, d = self.go(dev, T1_PATH + ["done"])
        status = json.loads((d / "shadow_status.json").read_text())
        self.assertEqual("완료", meta["result"])
        self.assertGreater(status["overflow"], 0)
        self.assertEqual("error", status["status"])

    def test_demo_needs_the_confirmed_setup_and_uses_its_run_id(self):
        dev = FakeLabDevice()
        with self.assertRaises(SessionContractError):
            self.go(dev, T1_PATH, purpose="demo", group="DEMO", run_id="auto")
        mask = [True, False, True, False, True, False, True, False, True]
        dev.app_files["files/lab/demo_config.json"] = json.dumps(
            {"schema": "lab_demo_v1", "confirmed": {"run_id": "demo-20260925-010203", "mask": mask,
                                                    "config_hash": config_hash(mask), "applied_at": "0"}})
        with self.assertRaises(SessionContractError):                         # 다른 실행 ID 를 쓰려 하면 거절
            self.go(dev, T1_PATH, purpose="demo", group="DEMO", run_id="demo-other")
        meta, _, d = self.go(dev, T1_PATH + ["done"], purpose="demo", group="DEMO", run_id="auto", batch="demo")
        self.assertEqual("demo-20260925-010203", meta["run_id"])
        self.assertEqual(mask, json.loads((d / "app_resolved.json").read_text())["flags"])
        manifest = json.loads((d / "session_manifest.json").read_text())
        self.assertEqual(("demo", "DEMO", config_hash(mask)), (manifest["purpose"], manifest["mode"], manifest["config_hash"]))
        with self.assertRaises(BatchContractError):
            load_batch(self.root / "demo", "BASE", official=False)            # 어느 집계에도 들어가지 않는다


if __name__ == "__main__":
    unittest.main()
