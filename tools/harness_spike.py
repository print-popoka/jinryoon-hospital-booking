#!/usr/bin/env python3
"""하네스 실현 가능성 스파이크 드라이버 (기획서 3.4, 판정일 2026-09-12).

앱 밖의 AccessibilityService(harness-spike APK)가 S1에서
  1) 클릭 가능한 노드 목록을 텍스트·접근성 레이블·화면 위치와 함께 뽑는가
  2) 그 노드 중 하나에 클릭을 주입해 화면이 바뀌는가
를 확인한다. LLM 호출 0회. 스크롤·목록은 보지 않는다.
증거는 docs/harness-spike/ 에 복사한다.
"""
import json
import os
import subprocess
import sys
import time
from pathlib import Path

ADB = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
ROOT = Path(__file__).resolve().parent.parent
APP = "com.example.hospitalbooking"
HARNESS = "com.example.harnessspike"
SERVICE = f"{HARNESS}/.HarnessSpikeService"
EVIDENCE = ROOT / "docs" / "harness-spike"
results = []


def sh(*args):
    return subprocess.run([ADB, *args], capture_output=True, text=True).stdout


def check(label, ok, detail=""):
    results.append((label, ok, detail))
    print(("PASS " if ok else "FAIL ") + label + (f"  [{detail}]" if detail else ""))
    return ok


def resumed():
    out = sh("shell", "dumpsys", "activity", "activities")
    for line in out.splitlines():
        if "topResumedActivity=" in line:
            return line.split("/")[-1].split(" ")[0].lstrip(".").split(".")[-1]
    return "?"


def broadcast(action, **extras):
    cmd = ["shell", "am", "broadcast", "-p", HARNESS, "-a", f"{HARNESS}.{action}"]
    for k, v in extras.items():
        cmd += ["--es", k, v]
    return sh(*cmd)


def harness_file(name):
    return sh("shell", "run-as", HARNESS, "cat", f"files/{name}")


def main():
    EVIDENCE.mkdir(parents=True, exist_ok=True)
    print("install:", sh("install", "-r", "-t", str(ROOT / "app/build/outputs/apk/base/debug/app-base-debug.apk")).strip().splitlines()[-1])
    print("install:", sh("install", "-r", "-t", str(ROOT / "harness-spike/build/outputs/apk/debug/harness-spike-debug.apk")).strip().splitlines()[-1])
    sh("shell", "run-as", HARNESS, "rm", "-f", "files/spike_events.log", "files/spike_nodes.json")

    # ---- 서비스 활성화 ----
    sh("shell", "settings", "put", "secure", "enabled_accessibility_services", SERVICE)
    sh("shell", "settings", "put", "secure", "accessibility_enabled", "1")
    time.sleep(3)
    bound = HARNESS in sh("shell", "dumpsys", "accessibility")
    check("접근성 서비스가 시스템에 바인드됨", bound)
    check("서비스가 connected 이벤트를 기록", "connected" in harness_file("spike_events.log"))

    # ---- 앱 실행 (런처 인텐트) ----
    sh("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-n", f"{APP}/.HomeActivity")
    time.sleep(1.5)
    check("S1 HomeActivity 전면", resumed() == "HomeActivity", resumed())

    # ---- 1. 노드 목록 추출 ----
    broadcast("DUMP")
    time.sleep(1.0)
    raw = harness_file("spike_nodes.json")
    (EVIDENCE / "s1_nodes.json").write_text(raw, encoding="utf-8")
    try:
        dump = json.loads(raw)
    except json.JSONDecodeError as e:
        check("노드 목록 JSON 파싱", False, str(e))
        return finish()
    app_nodes = [c for c in dump["candidates"] if c["source"] == "app"]
    os_nodes = [c for c in dump["candidates"] if c["source"] == "os"]
    check("서비스가 화면을 액티비티명으로 식별", dump.get("screen") == "HomeActivity", str(dump.get("screen")))
    check("S1 클릭 가능 노드 7개 추출 (진료과 6 + 내 예약)", len(app_nodes) == 7, f"{len(app_nodes)}개, 전체 노드 {dump.get('totalNodes')}")
    missing = [c["id"] for c in app_nodes if not (c["text"] or c["desc"]) or not c["bounds"] or not c["id"]]
    check("모든 후보에 id·(텍스트 또는 레이블)·화면 위치가 있음", not missing, str(missing))
    check("시스템 뒤로가기가 source=os 후보로 포함", len(os_nodes) == 1 and os_nodes[0]["id"] == "os:back")
    print("--- S1 후보 목록 (원문 일부) ---")
    for c in dump["candidates"]:
        print(f"  {c['source']:3s} {c['id']:22s} text={c['text']!r:14s} desc={c['desc']!r:26s} bounds={c['bounds']}")

    # ---- 2. 클릭 주입: 접근성 액션 ----
    broadcast("CLICK", id="dept_internal", method="action")
    time.sleep(1.5)
    check("[주입 A] performAction(CLICK) → S2로 전환", resumed() == "HospitalListActivity", resumed())
    events = harness_file("spike_events.log")
    check("서비스가 전환을 WINDOW_STATE_CHANGED로 관측 (screen=HospitalListActivity)", "screen\tHospitalListActivity" in events)

    # ---- os 뒤로가기 주입 ----
    broadcast("CLICK", id="os:back")
    time.sleep(1.5)
    check("[주입 B] GLOBAL_ACTION_BACK → S1로 복귀", resumed() == "HomeActivity", resumed())

    # ---- 2'. 클릭 주입: 제스처 ----
    broadcast("CLICK", id="home_my_reservations", method="gesture")
    time.sleep(1.5)
    check("[주입 C] dispatchGesture 탭 → S7로 전환", resumed() == "MyReservationsActivity", resumed())
    broadcast("CLICK", id="os:back")
    time.sleep(1.0)

    # ---- 보너스: S2에서 목록 항목이 후보로 잡히는지 (스크롤은 보지 않는다) ----
    broadcast("CLICK", id="dept_internal", method="action")
    time.sleep(1.5)
    broadcast("DUMP")
    time.sleep(1.0)
    s2 = json.loads(harness_file("spike_nodes.json"))
    (EVIDENCE / "s2_nodes.json").write_text(json.dumps(s2, ensure_ascii=False, indent=2), encoding="utf-8")
    items = [c for c in s2["candidates"] if c["id"] == "hospital_item"]
    check("S2 목록 항목이 위치 포함 레이블로 잡힘 (참고)", bool(items) and "번째" in items[0]["desc"], items[0]["desc"][:60] if items else "없음")
    broadcast("CLICK", id="os:back")
    time.sleep(1.0)

    (EVIDENCE / "events.log").write_text(harness_file("spike_events.log"), encoding="utf-8")
    return finish()


def finish():
    sh("shell", "settings", "delete", "secure", "enabled_accessibility_services")
    sh("shell", "settings", "put", "secure", "accessibility_enabled", "0")
    fails = [r for r in results if not r[1]]
    print(f"\n=== {len(results) - len(fails)} PASS / {len(fails)} FAIL ===")
    core = [r for r in results if r[0].startswith(("S1 클릭 가능", "모든 후보", "[주입 A]"))]
    verdict = all(ok for _, ok, _ in core) and len(core) == 3
    print("판정:", "통과" if verdict else "미통과")
    return 0 if verdict else 1


if __name__ == "__main__":
    sys.exit(main())
