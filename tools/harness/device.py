"""adb 로 에뮬레이터와 하네스 서비스를 다루는 얇은 층. LLM 호출 없음."""
import json
import os
import re
import shlex
import subprocess
import time
from pathlib import Path

ADB = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
APP = "com.example.hospitalbooking"
HARNESS = "com.example.hospitalharness"
SERVICE = f"{HARNESS}/.HarnessService"
ROOT = Path(__file__).resolve().parents[2]
# 앱 전용 파일 경로: files/ 아래, 영문·숫자·_ . - / 만. run_id 가 경로로 셸 명령에 들어가므로 여기서 막는다 (코드 검토 HIGH, 2026-09-25)
APP_FILE_RE = re.compile(r"files/[A-Za-z0-9_./-]+")


def checked_app_path(rel):
    if not isinstance(rel, str) or not APP_FILE_RE.fullmatch(rel) or ".." in rel.split("/"):
        raise ValueError(f"허용하지 않는 앱 파일 경로: {rel!r}")
    return rel


class Device:
    def __init__(self, serial=None):
        self.base = [ADB] + (["-s", serial] if serial else [])

    def sh(self, *args, binary=False):
        r = subprocess.run(self.base + list(args), capture_output=True)
        return r.stdout if binary else r.stdout.decode("utf-8", "replace")

    def shell(self, command):
        return self.sh("shell", command)

    def install(self, apk):
        return self.sh("install", "-r", "-t", str(apk)).strip().splitlines()[-1]

    def clear_app(self):
        self.shell(f"pm clear {APP}")

    # ---- 앱 전용 파일 (run-as). 2026-09-25 A·B: 세션·확정 결과·B 프레임 전달 ----

    def write_app_file(self, rel, text):
        """앱 전용 파일을 원자적으로 쓴다: 임시 파일에 받은 뒤 크기를 확인하고 mv. rel 은 files/ 아래 고정 경로만 쓴다.

        shell -T 는 PTY 없이 stdin 을 전달하고 원격 명령의 종료까지 기다린다.
        exec-in 은 stdin EOF 때 원격 셸을 먼저 종료해 mkdir/cat 자체도 누락될 수 있다.
        받기와 크기 확인·mv 를 분리하고 둘 다 실제 종료코드를 검사한다."""
        rel = checked_app_path(rel)
        data = text.encode("utf-8")
        tmp = rel + ".tmp"
        folder = rel.rsplit("/", 1)[0]
        put = f"run-as {APP} sh -c {shlex.quote(f'mkdir -p {folder} && cat > {tmp}')}"
        r = subprocess.run(self.base + ["shell", "-T", put], input=data, capture_output=True)
        if r.returncode != 0:
            raise OSError(f"앱 파일 쓰기 실패 {rel}: {r.stderr.decode('utf-8', 'replace')[:200]}")
        move = f"run-as {APP} sh -c {shlex.quote(f'test $(wc -c < {tmp}) -eq {len(data)} && mv {tmp} {rel}')}"
        r = subprocess.run(self.base + ["shell", move], capture_output=True)
        if r.returncode != 0:
            raise OSError(f"앱 파일 옮기기 실패 {rel} (받은 크기 확인 또는 mv): "
                          f"{(r.stderr or r.stdout).decode('utf-8', 'replace')[:200]}")

    def read_app_file(self, rel):
        rel = checked_app_path(rel)
        r = subprocess.run(self.base + ["exec-out", f"run-as {APP} cat {rel}"], capture_output=True)
        text = r.stdout.decode("utf-8", "replace")
        return None if r.returncode != 0 or "No such file" in text else text

    def remove_app_file(self, rel):
        rel = checked_app_path(rel)
        self.shell(f"run-as {APP} rm -f {rel}")

    def launch_app(self):
        """런은 항상 새 프로세스의 S1 에서 시작한다. 살아 있는 태스크 위에 띄우면 이전 런의 스택을 물려받는다
        (위험 목록 5). 첫 앱 driver.reset 에 해당한다. DB 는 그대로 남는다."""
        self.shell(f"am force-stop {APP}")
        time.sleep(0.5)
        self.shell(f"am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/.HomeActivity")
        time.sleep(1.0)

    def foreground(self):
        out = self.shell("dumpsys activity activities")
        for line in out.splitlines():
            if "topResumedActivity=" in line:
                comp = line.split("topResumedActivity=ActivityRecord{")[1].split(" ")[2]
                pkg, cls = comp.split("/")
                return pkg, cls.lstrip(".").split(".")[-1]
        return "?", "?"

    def screenshot(self, path):
        Path(path).write_bytes(self.sh("exec-out", "screencap", "-p", binary=True))

    def animations(self, on):
        v = "1" if on else "0"
        for k in ("window_animation_scale", "transition_animation_scale", "animator_duration_scale"):
            self.shell(f"settings put global {k} {v}")

    def portrait(self):
        self.shell("wm user-rotation lock 0")


class Harness(Device):
    """서비스에 명령을 보내고 files/result.json 을 seq 로 대조해 받는다."""

    def __init__(self, serial=None):
        super().__init__(serial)
        self.seq = 0

    def enable(self):
        self.shell(f"pm grant {HARNESS} android.permission.POST_NOTIFICATIONS")
        self.shell(f"settings put secure enabled_accessibility_services {SERVICE}")
        self.shell("settings put secure accessibility_enabled 1")
        for _ in range(30):
            if HARNESS in self.shell("dumpsys accessibility"):
                time.sleep(1.0)
                return True
            time.sleep(0.3)
        return False

    def disable(self):
        self.shell("settings delete secure enabled_accessibility_services")
        self.shell("settings put secure accessibility_enabled 0")

    def reset_files(self):
        self.shell(f"run-as {HARNESS} rm -f files/result.json files/events.log")

    def events(self):
        return self.shell(f"run-as {HARNESS} cat files/events.log")

    def cmd(self, op, timeout=8.0, **extras):
        self.seq += 1
        parts = [f"am broadcast -p {HARNESS} -a {HARNESS}.CMD --ei seq {self.seq} --es op {op}"]
        for k, v in extras.items():
            if v is None:
                continue
            if isinstance(v, int):
                parts.append(f"--ei {k} {v}")
            else:
                parts.append(f"--es {k} {shlex.quote(str(v))}")
        self.shell(" ".join(parts))
        deadline = time.time() + timeout
        while time.time() < deadline:
            raw = self.shell(f"run-as {HARNESS} cat files/result.json")
            if raw.strip():
                try:
                    r = json.loads(raw)
                except json.JSONDecodeError:
                    r = None
                if r and r.get("seq") == self.seq:
                    return r
            time.sleep(0.1)
        raise TimeoutError(f"harness did not answer {op} seq={self.seq}")

    def dump(self, retries=3):
        """창이 아직 준비되지 않아 루트가 비어 오면 잠깐 뒤 다시 읽는다 (위험 목록 1: 타이밍)."""
        obs = self.cmd("DUMP")
        for _ in range(retries):
            if obs.get("ok") and obs.get("candidates"):
                break
            time.sleep(0.5)
            obs = self.cmd("DUMP")
        return obs

    def click(self, index):
        return self.cmd("CLICK", index=index)

    def scroll(self, index, direction):
        return self.cmd("SCROLL", index=index, dir=direction)

    def swipe(self, index, direction):
        return self.cmd("SWIPE", index=index, dir=direction)

    def text(self, index, value):
        return self.cmd("TEXT", index=index, text=value)

    def back(self):
        return self.cmd("BACK")
