"""완주 판정 — 화면 전이로 정의한다 (결정 2, 2026-09-10).

사전고정 03 (`사전고정/03_검출판정규칙.md`, 본문 md5 53e038e73269f5fb7363dab29dd23296) 8절의 정의.
정책의 done 선언은 완주 판정에 쓰지 않고 trace 의 policy_done 으로만 남긴다.
첫 앱의 "결제 완료 도달" (PAYMENT_COMPLETE) 에 해당하는 것을 화면 전이로 적었다.

실행이 시작된 뒤에는 바꾸지 않는다 (03 8절).
"""

RULE = "fixed_v1_2026-09-10"

# (직전 화면, 지금 화면) 전이가 관측되면 완주
TRANSITIONS = {
    "T1": {("ConfirmActivity", "MyReservationsActivity")},
    "T2": {("ConfirmActivity", "MyReservationsActivity")},
    # T3: S8 의 취소 확인, 그리고 03 8절이 더한 S7 카드 취소 확인 (Base 는 S7 에 머문다)
    "T3": {("ReservationDetailActivity/CancelConfirmDialog", "MyReservationsActivity"),
           ("MyReservationsActivity/CancelConfirmDialog", "MyReservationsActivity")},
}


R2_RULE = "r2_receipt_v1_2026-09-26"
R2_TRANSITIONS = {
    **TRANSITIONS,
    "T1": {("ConfirmActivity", "BookingCompleteActivity")},
    "T2": {("ConfirmActivity", "BookingCompleteActivity")},
}


def is_complete(task, previous_screen, screen, rule=RULE):
    """Legacy fixtures stay readable; R2 execution must explicitly use R2_RULE."""
    if rule not in (RULE, R2_RULE):
        raise ValueError(f"Unknown completion rule: {rule}")
    transitions = R2_TRANSITIONS if rule == R2_RULE else TRANSITIONS
    return (previous_screen, screen) in transitions.get(task, set())
