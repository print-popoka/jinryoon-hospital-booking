"""진입·이탈 짝 검사 (조건 6, 사전고정 01 1.4)와 후보 완전성 검사 (조건 1)."""
import unittest

from harness.validate import check_candidates_complete, check_enter_exit_pairs


def ev(screen, kind):
    return {"screen": screen, "action_type": kind}


class EnterExitPairTest(unittest.TestCase):
    def test_clean_sequence_passes(self):
        rows = [ev("HomeActivity", "SCREEN_ENTER"), ev("HomeActivity", "SCREEN_EXIT"),
                ev("HospitalListActivity", "SCREEN_ENTER")]
        self.assertEqual([], check_enter_exit_pairs(rows))

    def test_dialog_entry_must_exit_back_to_its_parent(self):
        rows = [ev("ReservationDetailActivity", "SCREEN_ENTER"),
                ev("ReservationDetailActivity", "SCREEN_EXIT"),
                ev("ReservationDetailActivity/CancelConfirmDialog", "SCREEN_ENTER"),
                ev("ReservationDetailActivity/CancelConfirmDialog", "SCREEN_EXIT"),
                ev("ReservationDetailActivity", "SCREEN_ENTER")]
        self.assertEqual([], check_enter_exit_pairs(rows))

    def test_double_enter_without_exit_is_reported(self):
        # 첫 앱 별빛 모달에서 났던 형태: 같은 화면 진입이 두 번 찍힘
        rows = [ev("HomeActivity", "SCREEN_ENTER"), ev("HomeActivity", "SCREEN_ENTER")]
        problems = check_enter_exit_pairs(rows)
        self.assertEqual(1, len(problems))
        self.assertIn("HomeActivity", problems[0])

    def test_exit_without_matching_enter_is_reported(self):
        rows = [ev("HomeActivity", "SCREEN_ENTER"), ev("DateSelectActivity", "SCREEN_EXIT")]
        self.assertEqual(1, len(check_enter_exit_pairs(rows)))

    def test_dialog_may_close_together_with_its_parent(self):
        # T3: '예, 취소합니다' 가 S8 도 닫아 S7 로 간다. 부모로 돌아오지 않아도 짝은 맞는다
        rows = [ev("ReservationDetailActivity", "SCREEN_ENTER"),
                ev("ReservationDetailActivity", "SCREEN_EXIT"),
                ev("ReservationDetailActivity/CancelConfirmDialog", "SCREEN_ENTER"),
                ev("ReservationDetailActivity/CancelConfirmDialog", "SCREEN_EXIT"),
                ev("MyReservationsActivity", "SCREEN_ENTER")]
        self.assertEqual([], check_enter_exit_pairs(rows))

    def test_dialog_entered_from_a_screen_other_than_its_parent_is_reported(self):
        rows = [ev("HomeActivity", "SCREEN_ENTER"), ev("HomeActivity", "SCREEN_EXIT"),
                ev("ReservationDetailActivity/CancelConfirmDialog", "SCREEN_ENTER")]
        self.assertEqual(1, len(check_enter_exit_pairs(rows)))

    def test_run_may_end_on_an_open_screen(self):
        rows = [ev("HomeActivity", "SCREEN_ENTER")]
        self.assertEqual([], check_enter_exit_pairs(rows))


class CandidateCompletenessTest(unittest.TestCase):
    def test_every_app_candidate_needs_id_label_and_bounds(self):
        good = {"id": "dept_internal", "label": "내과 진료 예약", "bounds": [0, 0, 1, 1], "source": "app"}
        bad_label = {"id": "x", "label": "", "bounds": [0, 0, 1, 1], "source": "app"}
        bad_bounds = {"id": "y", "label": "y", "bounds": None, "source": "app"}
        os_back = {"id": "os:back", "label": "기기 뒤로가기", "bounds": None, "source": "os"}
        self.assertEqual([], check_candidates_complete([good, os_back]))
        self.assertEqual(2, len(check_candidates_complete([bad_label, bad_bounds])))


if __name__ == "__main__":
    unittest.main()
