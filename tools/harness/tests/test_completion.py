"""완주는 화면 전이로 판정한다 (사전고정 03 8절)."""
import unittest

from harness.completion import RULE, is_complete


class CompletionTest(unittest.TestCase):
    def test_booking_completes_on_confirm_to_my_reservations(self):
        self.assertTrue(is_complete("T1", "ConfirmActivity", "MyReservationsActivity"))
        self.assertTrue(is_complete("T2", "ConfirmActivity", "MyReservationsActivity"))

    def test_cancel_completes_from_the_detail_dialog(self):
        self.assertTrue(is_complete("T3", "ReservationDetailActivity/CancelConfirmDialog", "MyReservationsActivity"))

    def test_cancel_completes_from_the_card_dialog_too(self):
        # 03 8절: Base 의 S7 카드 취소는 S7 안의 확인 창을 띄우고 S7 에 머문다
        self.assertTrue(is_complete("T3", "MyReservationsActivity/CancelConfirmDialog", "MyReservationsActivity"))

    def test_reaching_my_reservations_from_home_is_not_completion(self):
        self.assertFalse(is_complete("T1", "HomeActivity", "MyReservationsActivity"))
        self.assertFalse(is_complete("T3", "ReservationDetailActivity", "MyReservationsActivity"))

    def test_probe_never_completes_by_screen(self):
        self.assertFalse(is_complete("PROBE", "ConfirmActivity", "MyReservationsActivity"))

    def test_rule_name_is_the_fixed_one(self):
        self.assertEqual("fixed_v1_2026-09-10", RULE)


if __name__ == "__main__":
    unittest.main()
