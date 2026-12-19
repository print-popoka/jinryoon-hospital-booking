"""앱 전용 파일 쓰기 (A 세션·B 프레임·리뷰 자료가 모두 이 길로 간다) — 실제 Device 코드 + 가짜 adb.

2026-09-27 기기 비교: exec-in 은25회 중5회만 파일이 생성되고 shell -T 는25회 모두 생성됐다.
가짜 adb 는 EOF 조기 종료와 잘린 전달을 재현하며, 원격 종료를 기다리는 전송 경로를 검사한다.
"""
import re
import subprocess
import unittest
from unittest import mock

from harness.device import APP, Device


class FakeAdb:
    def __init__(self, truncate=0):
        self.fs = {}
        self.truncate = truncate
        self.calls = []

    def run(self, argv, input=None, capture_output=True, **kw):
        kind = argv[1]
        cmd = argv[3] if argv[2] == "-T" else argv[2]
        self.calls.append((kind, cmd))
        assert cmd.startswith(f"run-as {APP} "), cmd
        if kind == "exec-in":
            return subprocess.CompletedProcess(argv, 0, b"", b"")  # EOF may end even before cat
        if kind == "shell" and argv[2] == "-T":
            cat = re.search(r"cat > ([^\s']+)", cmd)
            if cat:                                          # read bytes without a PTY
                self.fs[cat.group(1)] = input[:len(input) - self.truncate] if self.truncate else input
            return subprocess.CompletedProcess(argv, 0, b"", b"")
        if kind == "shell":
            m = re.search(r"test \$\(wc -c < (\S+)\) -eq (\d+) && mv (\S+) ([^\s']+)", cmd)
            if m and m.group(1) in self.fs and len(self.fs[m.group(1)]) == int(m.group(2)):
                self.fs[m.group(4)] = self.fs.pop(m.group(3))
                return subprocess.CompletedProcess(argv, 0, b"", b"")
            return subprocess.CompletedProcess(argv, 1, b"", b"size mismatch")
        if kind == "exec-out":
            path = cmd.split(" cat ", 1)[1]
            if path in self.fs:
                return subprocess.CompletedProcess(argv, 0, self.fs[path], b"")
            return subprocess.CompletedProcess(argv, 1, b"cat: No such file or directory", b"")
        raise AssertionError(argv)


class AppFileWriteTest(unittest.TestCase):
    def setUp(self):
        self.adb = FakeAdb()
        self.patch = mock.patch("harness.device.subprocess.run", self.adb.run)
        self.patch.start()
        self.dev = Device()

    def tearDown(self):
        self.patch.stop()

    def test_write_lands_at_the_target_and_leaves_no_temp_file(self):
        text = '{"schema": "lab_session_v1", "mode": "RESEARCH", "run_id": "실행-1"}'
        self.dev.write_app_file("files/lab/session.json", text)
        self.assertEqual(text, self.dev.read_app_file("files/lab/session.json"))
        self.assertEqual(["files/lab/session.json"], sorted(self.adb.fs))
        self.assertEqual(["shell", "shell"], [k for k, _ in self.adb.calls[:2]])

    def test_paths_with_shell_characters_are_refused_before_any_adb_call(self):
        # 코드 검토 HIGH (2026-09-25): run_id 가 경로로 셸 명령에 들어간다. 경계에서 허용 문자만 받는다
        bad = ["files/lab/review/x;rm -rf files/review.json", "files/lab/$(reboot)/a.json", "files/lab/`id`/a",
               "files/lab/../../databases/x", "/data/data/x", "files/lab/a b.json", "cache/x.json", "files/lab/'q'"]
        for rel in bad:
            with self.subTest(rel=rel):
                for call in (lambda: self.dev.write_app_file(rel, "{}"), lambda: self.dev.read_app_file(rel),
                             lambda: self.dev.remove_app_file(rel)):
                    with self.assertRaises(ValueError):
                        call()
        self.assertEqual([], self.adb.calls)

    def test_short_temp_file_is_not_moved_and_raises(self):
        self.adb.truncate = 1
        with self.assertRaises(OSError):
            self.dev.write_app_file("files/lab/shadow_inbox/r/00001.json", '{"seq": 1}')
        self.assertNotIn("files/lab/shadow_inbox/r/00001.json", self.adb.fs)


if __name__ == "__main__":
    unittest.main()
