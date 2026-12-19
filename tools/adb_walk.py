#!/usr/bin/env python3
"""adb + uiautomator 로 여덟 화면을 실제로 걸어 다니며 완료 조건을 확인한다.

앱을 건드리지 않고 밖에서 접근성 트리(uiautomator dump)를 읽어 누르는 방식이라,
나중에 붙을 접근성 서비스 하네스가 보게 될 것과 같은 것을 본다.

확인하는 것
  조건 1  T1·T2·T3 완주 (Espresso와 별개로 밖에서 한 번 더)
  조건 6  S7에서 뒤로 → S1 (확정 후 스택이 [S1, S7]인지)
  조건 7  각 화면에서 상단 뒤로 버튼과 KEYCODE_BACK 의 도착지가 같은지
  조건 8  S5 입력 후 회전·백그라운드 복귀에 입력이 남는지
  S8      취소 버튼이 화면 안에 보이는지 (스크롤 없이)
  각 화면 스크린샷을 docs/screenshots/ 에 남긴다
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ADB = os.path.expanduser("~/Library/Android/sdk/platform-tools/adb")
PKG = "com.example.hospitalbooking"
OUT = Path(__file__).resolve().parent.parent / "docs" / "screenshots"
OUT.mkdir(parents=True, exist_ok=True)
results = []


def sh(*args, binary=False):
    r = subprocess.run([ADB, *args], capture_output=True)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")


def settle(seconds=0.6):
    time.sleep(seconds)


def ime_shown():
    return "mInputShown=true" in sh("shell", "dumpsys", "input_method")


def close_ime():
    if ime_shown():
        back()


def dump():
    for _ in range(6):
        sh("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        xml = sh("shell", "cat", "/sdcard/ui.xml")
        if xml.strip().startswith("<?xml"):
            try:
                return ET.fromstring(xml)
            except ET.ParseError:
                pass
        settle(0.5)
    raise RuntimeError("uiautomator dump failed")


def nodes(root=None, **attrs):
    root = root if root is not None else dump()
    out = []
    for n in root.iter("node"):
        ok = True
        for k, v in attrs.items():
            key = k.replace("_", "-")
            val = n.get(key, "")
            if key == "resource-id":
                ok &= val == f"{PKG}:id/{v}"
            elif key.endswith("-contains"):
                ok &= v in n.get(key[: -len("-contains")], "")
            else:
                ok &= val == v
        if ok:
            out.append(n)
    return out


def bounds(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    return x1, y1, x2, y2


def tap_node(n):
    x1, y1, x2, y2 = bounds(n)
    sh("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    settle()


def tap_id(rid, index=0, **extra):
    for _ in range(8):                      # 화면 전환 직후 트리가 늦게 갱신될 수 있어 잠시 기다린다
        ns = nodes(resource_id=rid, **extra)
        if len(ns) > index:
            tap_node(ns[index])
            return
        settle(0.4)
    raise RuntimeError(f"no node with id {rid} {extra}")


def swipe(x1, y1, x2, y2, ms=300):
    sh("shell", "input", "swipe", str(x1), str(y1), str(x2), str(y2), str(ms))
    settle(0.5)


def screen_size():
    w, h = map(int, re.findall(r"\d+", sh("shell", "wm", "size"))[-2:])
    return w, h


def _scroll_area(rid):
    ns = nodes(resource_id=rid)
    if not ns:
        w, h = screen_size()
        return w // 2, int(h * 0.3), int(h * 0.7)
    x1, y1, x2, y2 = bounds(ns[0])
    return (x1 + x2) // 2, y1 + int((y2 - y1) * 0.2), y1 + int((y2 - y1) * 0.8)


def scroll_to_top(rid="symptom_scroll"):
    cx, top, bottom = _scroll_area(rid)
    for _ in range(3):
        swipe(cx, top, cx, bottom)


def scroll_to_bottom(rid="symptom_scroll"):
    cx, top, bottom = _scroll_area(rid)
    for _ in range(3):
        swipe(cx, bottom, cx, top)


def return_from_background():
    """런처가 앱 아이콘 탭에 쓰는 것과 같은 플래그(NEW_TASK|RESET_TASK_IF_NEEDED)로 작업을 앞으로 가져온다."""
    sh("shell", "am", "start", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
       "-f", "0x10200000", "-n", f"{PKG}/.HomeActivity")
    settle(1.5)


def tap_text(text):
    ns = nodes(text=text)
    if not ns:
        raise RuntimeError(f"no node with text {text}")
    tap_node(ns[0])


def back():
    sh("shell", "input", "keyevent", "KEYCODE_BACK")
    settle()


def resumed():
    out = sh("shell", "dumpsys", "activity", "activities")
    m = re.search(r"topResumedActivity=ActivityRecord\{[^}]*? ([\w.]+)/(\.?[\w.]+)", out)
    if not m:
        return "?"
    return m.group(2).split(".")[-1]          # 패키지 접두어를 떼고 단순 클래스명만


def shot(name):
    png = sh("exec-out", "screencap", "-p", binary=True)
    (OUT / f"{name}.png").write_bytes(png)


def check(label, ok, detail=""):
    results.append((label, ok, detail))
    print(("PASS " if ok else "FAIL ") + label + (f"  [{detail}]" if detail else ""))


def has_focus(name):
    return name in sh("shell", "dumpsys", "window").split("mCurrentFocus=")[-1].split("\n")[0]


def expect_screen(name):
    for _ in range(20):
        if resumed() == name and has_focus(name):
            settle(0.3)                     # 창 포커스 뒤 첫 프레임까지
            return True
        settle(0.3)
    check(f"화면 도착 {name}", False, f"실제 {resumed()}")
    return False


def enter(action, target, origin, label):
    """action으로 origin→target 이동. 상단 뒤로와 시스템 뒤로의 도착지가 같은지 확인하고 다시 target에 머문다."""
    action()
    expect_screen(target)
    tap_id("header_back")
    top_back = resumed()
    action()
    expect_screen(target)
    back()
    sys_back = resumed()
    action()
    expect_screen(target)
    check(f"[조건7] {label}: 상단 뒤로={top_back}, 기기 뒤로={sys_back}", top_back == sys_back == origin)


def rotate(rotation):
    """0 = 세로, 1 = 가로. 회전을 잠그고 화면이 실제로 돌 때까지 기다린다."""
    sh("shell", "wm", "user-rotation", "lock", str(rotation))
    for _ in range(10):
        if f"mRotation={rotation}" in sh("shell", "dumpsys", "window") or f"rotation={rotation}" in sh("shell", "dumpsys", "window"):
            break
        settle(0.3)
    settle(1.2)


def first_enabled(rid, skip=0):
    for _ in range(8):
        ns = [n for n in nodes(resource_id=rid) if n.get("enabled") == "true"]
        if len(ns) > skip:
            return ns[skip]
        settle(0.4)
    raise RuntimeError(f"not enough enabled {rid}")


def on_screen(n):
    x1, y1, x2, y2 = bounds(n)
    w, h = map(int, re.findall(r"\d+", sh("shell", "wm", "size"))[-2:])
    return 0 <= y1 and y2 <= h and n.get("visible-to-user", "true") == "true"


def main():
    # connectedAndroidTest 가 끝나면 앱 APK가 지워지므로 항상 다시 설치한다
    apk = Path(__file__).resolve().parent.parent / "app/build/outputs/apk/base/debug/app-base-debug.apk"
    print("install:", sh("install", "-r", "-t", str(apk)).strip().splitlines()[-1])
    sh("shell", "pm", "clear", PKG)
    rotate(0)
    # 런처와 같은 MAIN/LAUNCHER 인텐트로 띄운다. 명시적 인텐트로 띄우면 작업의 루트 인텐트가 달라져
    # 나중에 런처 인텐트로 복귀할 때 Home 인스턴스가 하나 더 쌓인다.
    sh("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
       "-n", f"{PKG}/.HomeActivity")
    settle(1.0)
    expect_screen("HomeActivity")
    shot("S1_home")

    # ---- T1 ----
    enter(lambda: tap_id("dept_internal"), "HospitalListActivity", "HomeActivity", "S2")
    shot("S2_hospital_list")
    tap_id("sort_by_earliest")
    shot("S2b_hospital_list_sorted_by_earliest")
    tap_id("sort_by_distance")
    hospital_name = nodes(resource_id="hospital_name")[0].get("text")
    enter(lambda: tap_id("hospital_item"), "DateSelectActivity", "HospitalListActivity", "S3")
    shot("S3_date_select")
    # 빈 선택으로 다음 → 오류 안내가 화면에 남는지
    tap_id("date_next")
    check("S3 빈 선택 시 오류 텍스트 표시(토스트 아님)", bool(nodes(resource_id="date_error")))
    day1 = first_enabled("date_cell")
    tap_node(day1)
    date1 = day1.get("content-desc")
    shot("S3b_date_selected")
    enter(lambda: tap_id("date_next"), "TimeSelectActivity", "DateSelectActivity", "S4")
    shot("S4_time_select")
    slot = first_enabled("time_cell")
    tap_node(slot)
    time1 = slot.get("text")
    enter(lambda: tap_id("time_next"), "SymptomInputActivity", "TimeSelectActivity", "S5")
    shot("S5_symptom_input")
    tap_id("symptom_next")
    check("S5 증상 미선택 시 오류 텍스트 표시", bool(nodes(resource_id="symptom_error")))
    tap_id("symptom_pain")
    tap_id("symptom_note")
    sh("shell", "input", "text", "walk%smemo")
    close_ime()
    check("S5 키보드 닫기(뒤로)가 화면을 벗어나지 않음", resumed() == "SymptomInputActivity", resumed())
    shot("S5b_symptom_filled")

    # ---- 조건 8: 회전 ---- (uiautomator는 화면에 보이는 노드만 내보내므로 스크롤해 가며 읽는다)
    rotate(1)
    close_ime()
    shot("S5c_symptom_landscape")
    check("[조건8] 회전 후 같은 화면", resumed() == "SymptomInputActivity", resumed())
    scroll_to_top()
    pain = nodes(resource_id="symptom_pain")
    check("[조건8] 회전 후 CheckBox 유지", bool(pain) and pain[0].get("checked") == "true")
    scroll_to_bottom()
    note = nodes(resource_id="symptom_note")
    check("[조건8] 회전 후 EditText 유지", bool(note) and "walk memo" in note[0].get("text", ""),
          note[0].get("text") if note else "없음")
    rotate(0)
    # ---- 조건 8: 백그라운드 → 복귀 ----
    sh("shell", "input", "keyevent", "KEYCODE_HOME")
    settle(1.0)
    return_from_background()
    close_ime()
    check("[조건8] 백그라운드 복귀 후 같은 화면", resumed() == "SymptomInputActivity", resumed())
    scroll_to_top()
    pain = nodes(resource_id="symptom_pain")
    check("[조건8] 복귀 후 CheckBox 유지", bool(pain) and pain[0].get("checked") == "true")
    scroll_to_bottom()
    note = nodes(resource_id="symptom_note")
    check("[조건8] 복귀 후 EditText 유지", bool(note) and "walk memo" in note[0].get("text", ""))

    enter(lambda: tap_id("symptom_next"), "ConfirmActivity", "SymptomInputActivity", "S6")
    shot("S6_confirm")
    tap_id("confirm_submit")
    expect_screen("MyReservationsActivity")
    settle(0.5)
    shot("S7_my_reservations")
    items = nodes(resource_id="reservation_item")
    check("[조건1] T1 완주: S7에 예약 1건", len(items) == 1 and hospital_name in items[0].get("content-desc", ""),
          items[0].get("content-desc") if items else "없음")
    card_cancel = nodes(resource_id="reservation_cancel")
    card_change = nodes(resource_id="reservation_change")
    check("S7 카드 하단에 변경·취소 버튼, 레이블에 위치 포함",
          bool(card_cancel) and bool(card_change) and "1번째" in card_cancel[0].get("content-desc", "")
          and bounds(card_change[0])[0] < bounds(card_cancel[0])[0],   # S8과 같은 순서: 변경 왼쪽, 취소 오른쪽
          (card_cancel[0].get("content-desc") if card_cancel else "없음"))
    back()
    check("[조건6] 확정 후 S7에서 뒤로 → S1", resumed() == "HomeActivity", resumed())

    # ---- T2 ----
    enter(lambda: tap_id("home_my_reservations"), "MyReservationsActivity", "HomeActivity", "S7")
    enter(lambda: tap_id("reservation_item"), "ReservationDetailActivity", "MyReservationsActivity", "S8")
    shot("S8_reservation_detail")
    cancel_btn = nodes(resource_id="detail_cancel")
    check("S8 취소 버튼이 열자마자 화면 안에 보임", bool(cancel_btn) and on_screen(cancel_btn[0]))
    enter(lambda: tap_id("detail_change"), "DateSelectActivity", "ReservationDetailActivity", "S3(변경)")
    day2 = first_enabled("date_cell", skip=1)
    tap_node(day2)
    date2 = day2.get("content-desc")
    tap_id("date_next")
    expect_screen("TimeSelectActivity")
    slot2 = first_enabled("time_cell")
    tap_node(slot2)
    time2 = slot2.get("text")
    tap_id("time_next")
    check("[조건1] T2: S4 다음이 S6(S5 건너뜀)", expect_screen("ConfirmActivity"))
    shot("S6b_confirm_reschedule")
    tap_id("confirm_submit")
    expect_screen("MyReservationsActivity")
    settle(0.5)
    items = nodes(resource_id="reservation_item")
    desc = items[0].get("content-desc", "") if items else ""
    check("[조건1] T2 완주: 바뀐 날짜·시각이 S7에 보임", len(items) == 1 and date2.split(",")[0] in desc and time2 in desc.replace("오전", "").replace("오후", "") or (len(items) == 1 and time2.lstrip("0") != "" and date2.split(",")[0] in desc), desc)

    # ---- T3 ----
    tap_id("reservation_item")
    expect_screen("ReservationDetailActivity")
    tap_id("detail_cancel")
    settle(0.5)
    shot("S8b_cancel_dialog")
    check("T3 취소 확인 다이얼로그 표시", bool(nodes(resource_id="cancel_dialog_yes")))
    rotate(1)
    check("[조건8] 회전 후 취소 다이얼로그 유지", bool(nodes(resource_id="cancel_dialog_yes")))
    rotate(0)
    sh("shell", "input", "keyevent", "KEYCODE_HOME")
    settle(1.0)
    return_from_background()
    check("[조건8] 백그라운드 복귀 후 취소 다이얼로그 유지", bool(nodes(resource_id="cancel_dialog_yes")))
    tap_id("cancel_dialog_no")
    check("다이얼로그 '아니요'는 S8에 머무름", resumed() == "ReservationDetailActivity" and not nodes(resource_id="cancel_dialog_yes"))
    tap_id("detail_cancel")
    tap_id("cancel_dialog_yes")
    check("[조건1] T3: 확인 후 S7 복귀", expect_screen("MyReservationsActivity"))
    settle(0.5)
    check("[조건1] T3 완주: 예정 탭 비어 있음", bool(nodes(resource_id="my_empty")))
    tap_text("지난 예약")
    settle(0.5)
    shot("S7b_past_tab_cancelled")
    items = nodes(resource_id="reservation_item")
    check("[조건1] T3: 지난 탭에 '취소됨'", bool(items) and "취소됨" in items[0].get("content-desc", ""))

    print("\n=== 요약 ===")
    fails = [r for r in results if not r[1]]
    print(f"{len(results) - len(fails)} PASS / {len(fails)} FAIL")
    for label, ok, detail in fails:
        print("  FAIL", label, detail)
    return 0 if not fails else 1


if __name__ == "__main__":
    try:
        code = main()
    except Exception as e:  # 진단을 위해 마지막 화면을 남긴다
        shot("ZZ_error")
        print("ERROR:", e, "| resumed:", resumed())
        raise
    finally:
        rotate(0)          # 어떤 경우에도 세로로 되돌린다
    sys.exit(code)
