"""A 연구 잠금의 PC 쪽 (인계 v3 1절, 부기 2 9항): 세션 파일을 쓰고, 앱이 확정한 실제 아홉 값을 첫 정책 호출 전에 대조한다.

기기 경계만 가짜(앱 전용 파일을 담는 사전). 실제 기기 검증은 verification/v3/device_checks_a.py.
"""
import json
import unittest

from harness.research_session import (SessionContractError, expected_mask, read_demo_confirmed, verify_resolved,
                                      wait_resolved, write_session)


class FakeFiles:
    """run-as 로 읽고 쓰는 앱 전용 파일만 흉내 낸다."""

    def __init__(self, files=None):
        self.files = dict(files or {})
        self.writes = []

    def write_app_file(self, rel, text):
        self.writes.append(rel)
        self.files[rel] = text

    def read_app_file(self, rel):
        return self.files.get(rel)

    def remove_app_file(self, rel):
        self.files.pop(rel, None)


def resolved(mode="RESEARCH", run_id="r1", flags=None, build=False):
    return json.dumps({"schema": "lab_resolved_v1", "mode": mode, "run_id": run_id, "phase": "running",
                       "flags": flags if flags is not None else [build] * 9, "build_defects_on": build,
                       "config_hash": "x", "pid": 1, "resolved_at_ms": 1})


class SessionLockTest(unittest.TestCase):
    def test_write_session_uses_the_app_contract(self):
        dev = FakeFiles()
        write_session(dev, "RESEARCH", "running", "base_T1_01", "T1", "research")
        doc = json.loads(dev.files["files/lab/session.json"])
        self.assertEqual(("lab_session_v1", "RESEARCH", "running", "base_T1_01", "T1"),
                         (doc["schema"], doc["mode"], doc["phase"], doc["run_id"], doc["task"]))
        self.assertNotIn("files/lab/resolved.json", dev.files)          # 이전 확정 결과는 지운다

    def test_research_passes_only_with_the_group_mask_and_same_run(self):
        ok = json.loads(resolved(build=True))
        verify_resolved(ok, "RESEARCH", "BEFORE", "r1", expected_mask("BEFORE"))
        for bad, why in ((json.loads(resolved(build=False)), "flags"), (json.loads(resolved(run_id="old", build=True)), "run"),
                         (json.loads(resolved(mode="DEMO", build=True)), "mode"),
                         (json.loads(resolved(flags=[True] * 8 + [False], build=True)), "one flag")):
            with self.assertRaises(SessionContractError, msg=why):
                verify_resolved(bad, "RESEARCH", "BEFORE", "r1", expected_mask("BEFORE"))

    def test_wait_resolved_ignores_a_stale_run_and_times_out(self):
        dev = FakeFiles({"files/lab/resolved.json": resolved(run_id="old")})
        with self.assertRaises(SessionContractError):
            wait_resolved(dev, "r1", timeout=0.05, poll=0.01)
        dev.files["files/lab/resolved.json"] = resolved(run_id="r1")
        self.assertEqual("r1", wait_resolved(dev, "r1", timeout=0.05, poll=0.01)["run_id"])

    def test_demo_confirmed_is_validated_by_its_fingerprint(self):
        from harness.research_session import config_hash
        mask = [True, False] * 4 + [True]
        good = {"schema": "lab_demo_v1", "confirmed": {"run_id": "demo-1", "mask": mask,
                                                       "config_hash": config_hash(mask), "applied_at": "0"}}
        self.assertEqual(("demo-1", mask), read_demo_confirmed(FakeFiles({"files/lab/demo_config.json": json.dumps(good)}))[:2])
        good["confirmed"]["config_hash"] = config_hash([False] * 9)
        with self.assertRaises(SessionContractError):
            read_demo_confirmed(FakeFiles({"files/lab/demo_config.json": json.dumps(good)}))
        with self.assertRaises(SessionContractError):
            read_demo_confirmed(FakeFiles())


if __name__ == "__main__":
    unittest.main()
