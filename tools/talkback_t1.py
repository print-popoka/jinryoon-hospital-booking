#!/usr/bin/env python3
"""완료 조건 4: TalkBack을 켠 상태로 T1을 완주한다 — 자동으로 확인할 수 있는 부분.

실험 결과 adb `input tap` 은 TalkBack 의 터치 탐색(한 번 탭=초점, 두 번 탭=실행)을 거치지 않고
앱에 직접 클릭으로 들어간다. 그래서 이 스크립트가 증명하는 것은 다음 둘이다.

  1. TalkBack 서비스가 켜진 상태에서 T1이 S1→S7까지 완주된다 (앱이 TalkBack 과 충돌하지 않는다)
  2. T1의 각 화면에서 접근성 트리의 모든 조작 가능 노드(clickable/checkable)가 이름
     (content-desc 또는 text)을 가진다 — TalkBack 이 읽을 것이 있다

TalkBack 제스처(오른쪽 스와이프로 다음 요소, 두 번 탭으로 실행)로 실제 순회하는 것은 사람이
에뮬레이터에서 직접 확인해야 한다. 끝나면 TalkBack 을 끈다.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import adb_walk as w  # noqa: E402

TALKBACK = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"


def talkback(on):
    if on:
        # 첫 실행 때 뜨는 "알림 권한" 시스템 대화상자가 앱을 가리므로 미리 부여한다
        w.sh("shell", "pm", "grant", "com.google.android.marvin.talkback", "android.permission.POST_NOTIFICATIONS")
        w.sh("shell", "settings", "put", "secure", "enabled_accessibility_services", TALKBACK)
        w.sh("shell", "settings", "put", "secure", "accessibility_enabled", "1")
    else:
        # 빈 문자열 인자는 adb shell 에서 사라져 put 이 실패한다. delete 로 지운다
        w.sh("shell", "settings", "delete", "secure", "enabled_accessibility_services")
        w.sh("shell", "settings", "put", "secure", "accessibility_enabled", "0")
    w.settle(3.0)


def launch():
    w.sh("shell", "am", "start", "-W", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
         "-n", f"{w.PKG}/.HomeActivity")
    w.settle(1.5)


def arrived(name):
    ok = w.expect_screen(name)
    w.settle(1.2)
    return ok


def audit_labels(screen):
    """화면의 조작 가능 노드 중 이름이 없는 것을 센다."""
    root = w.dump()
    actionable = [n for n in root.iter("node")
                  if n.get("package") == w.PKG and (n.get("clickable") == "true" or n.get("checkable") == "true")]
    unnamed = [n.get("resource-id", "?") for n in actionable
               if not (n.get("content-desc", "").strip() or n.get("text", "").strip())]
    w.check(f"[조건4] {screen}: 조작 가능 노드 {len(actionable)}개 전부 이름 있음", not unnamed, ",".join(unnamed))


def main():
    apk = Path(__file__).resolve().parent.parent / "app/build/outputs/apk/base/debug/app-base-debug.apk"
    w.sh("install", "-r", "-t", str(apk))
    w.sh("shell", "pm", "clear", w.PKG)
    w.rotate(0)
    talkback(True)
    enabled = w.sh("shell", "settings", "get", "secure", "enabled_accessibility_services").strip()
    w.check("TalkBack 서비스 활성", "talkback" in enabled, enabled)
    launch()
    if w.resumed() != "HomeActivity":
        w.sh("shell", "input", "keyevent", "KEYCODE_BACK")
        launch()
    w.check("TalkBack 상태에서 S1 표시", w.resumed() == "HomeActivity", w.resumed())
    audit_labels("S1")
    w.shot("TB1_home_talkback")

    w.tap_id("dept_internal")
    w.check("[TalkBack] S1 → S2", arrived("HospitalListActivity"))
    audit_labels("S2")
    w.tap_id("hospital_item")
    w.check("[TalkBack] S2 → S3", arrived("DateSelectActivity"))
    audit_labels("S3")
    day = w.first_enabled("date_cell")
    w.tap_node(day)
    w.settle(0.5)
    cells = w.nodes(resource_id="date_cell")
    picked = [n for n in cells if n.get("text") == day.get("text")]
    w.check("[TalkBack] 선택한 날짜 레이블에 '선택됨'", bool(picked) and "선택됨" in picked[0].get("content-desc", ""),
            picked[0].get("content-desc") if picked else "없음")
    w.shot("TB3_date_selected_talkback")
    w.tap_id("date_next")
    w.check("[TalkBack] S3 → S4", arrived("TimeSelectActivity"))
    audit_labels("S4")
    full = [n.get("content-desc") for n in w.nodes(resource_id="time_cell") if n.get("enabled") != "true"]
    w.check("[TalkBack] 선택 불가 슬롯 레이블에 이유가 있음", all("선택할 수 없음" in d for d in full) if full else True,
            full[0] if full else "선택 불가 슬롯 없음")
    w.tap_node(w.first_enabled("time_cell"))
    w.tap_id("time_next")
    w.check("[TalkBack] S4 → S5", arrived("SymptomInputActivity"))
    audit_labels("S5")
    w.tap_id("symptom_pain")
    w.settle(0.5)
    w.check("[TalkBack] CheckBox 체크", w.nodes(resource_id="symptom_pain")[0].get("checked") == "true")
    w.tap_id("symptom_next")
    w.check("[TalkBack] S5 → S6", arrived("ConfirmActivity"))
    audit_labels("S6")
    w.shot("TB6_confirm_talkback")
    w.tap_id("confirm_submit")
    w.check("[TalkBack] S6 → S7", arrived("MyReservationsActivity"))
    audit_labels("S7")
    items = w.nodes(resource_id="reservation_item")
    w.check("[조건4] TalkBack 켠 상태로 T1 완주: S7에 예약 1건", len(items) == 1,
            items[0].get("content-desc") if items else "없음")
    w.shot("TB7_my_reservations_talkback")

    print("\n=== 요약 ===")
    fails = [r for r in w.results if not r[1]]
    print(f"{len(w.results) - len(fails)} PASS / {len(fails)} FAIL")
    for label, ok, detail in fails:
        print("  FAIL", label, detail)
    return 0 if not fails else 1


if __name__ == "__main__":
    try:
        code = main()
    except Exception as e:
        w.shot("ZZ_talkback_error")
        print("ERROR:", e, "| resumed:", w.resumed())
        code = 1
    finally:
        talkback(False)
        w.rotate(0)
    sys.exit(code)
