from harness.completion import RULE as LEGACY_RULE
"""C 시연 경로의 시작 (인계 v3 1절 표 'DEMO 설정', 5절): PC 가 앱을 시연 설정 상태로 열고(런 없음), 연구자가 앱 패널에서
조합을 확정하면, 기존 PC 실행 명령(--purpose demo --run-id auto)이 앱이 확정한 실행 ID·지문을 검증해 쓴다.
기기 경계만 가짜(FakeLabDevice), runner·writer·세션 계약은 실제 구현.
"""
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

from harness.logs import BatchWriter
from harness.research_session import DEMO_PATH, SESSION_PATH, SessionContractError, config_hash
from harness.runner import demo_setup, execute
from harness.tests.fake_device import T1_PATH, FakeLabDevice, PlanPolicy

RUN = "demo-20260925-000000"


def panel_confirms(dev, mask):
    """연구자가 앱 패널에서 조합을 적용한 결과 (앱이 쓰는 파일과 같은 모양)."""
    dev.app_files[DEMO_PATH] = json.dumps({"schema": "lab_demo_v1", "presets": {}, "confirmed": {
        "run_id": RUN, "mask": mask, "config_hash": config_hash(mask), "applied_at": "2026-09-25T00:00:00Z"}})


class DemoSetupTest(unittest.TestCase):
    def setUp(self):
        self.no_sleep = mock.patch("harness.runner.time.sleep", lambda s: None)
        self.no_sleep.start()
        self.tmp = tempfile.TemporaryDirectory()

    def tearDown(self):
        self.no_sleep.stop()
        self.tmp.cleanup()

    def test_demo_setup_opens_the_app_in_demo_setup_and_runs_nothing(self):
        dev = FakeLabDevice(build_defects_on=False)
        resolved = demo_setup(dev)
        session = json.loads(dev.app_files[SESSION_PATH])
        self.assertEqual(("DEMO", "setup", None, "demo"),
                         (session["mode"], session["phase"], session["run_id"], session["purpose"]))
        self.assertEqual(("DEMO", "setup"), (resolved["mode"], resolved["phase"]))
        self.assertEqual(1, dev.launches)
        self.assertEqual([], dev.injected)

    def test_app_that_stays_in_research_stops_the_demo_setup(self):
        dev = FakeLabDevice(build_defects_on=False)
        dev.launch_app = lambda: dev.app_files.__setitem__("files/lab/resolved.json", json.dumps(
            {"schema": "lab_resolved_v1", "mode": "RESEARCH", "phase": "setup", "run_id": None, "flags": [False] * 9}))
        with self.assertRaises(SessionContractError):
            demo_setup(dev)

    def test_after_panel_confirmation_the_demo_run_uses_the_confirmed_id_and_mask(self):
        dev = FakeLabDevice(build_defects_on=False)
        demo_setup(dev)
        panel_confirms(dev, [True] * 9)
        writer = BatchWriter(Path(self.tmp.name) / "hb_demo")
        args = SimpleNamespace(completion_rule=LEGACY_RULE, task="T1", group="DEMO", run_id="auto", run_no="01", purpose="demo", policy="scripted",
                               model="m", max_steps=40, seed=False, no_shadow=False, batch="hb_demo", app_apk="x",
                               harness_apk="y")
        ident = {"apk_sha256": "a" * 64, "installed_sha256": "a" * 64, "flavor": "base", "defects_on": False}
        meta = execute(dev, args, writer, policy=PlanPolicy(dev, T1_PATH + ["done"]), identity=ident,
                       runs_root=Path(self.tmp.name))
        self.assertEqual(RUN, meta["run_id"])
        manifest = json.loads((writer.trace_dir(RUN) / "session_manifest.json").read_text(encoding="utf-8"))
        self.assertEqual(("demo", "DEMO", config_hash([True] * 9)),
                         (manifest["purpose"], manifest["mode"], manifest["config_hash"]))


if __name__ == "__main__":
    unittest.main()
