"""검출 술어 아홉 — 사전고정 03 3.1 표를 그대로 옮겼는지. 합성 trace 로 각 술어의 발화·비발화를 본다."""
import unittest

from harness.detection import (BACK_IDS, d1, d2, d3, d4_batch, d5, d6, d7, d8, d9, no_response_click,
                               reached, round_trips)

S3, S4, S5, S6, S7, S8 = ("DateSelectActivity", "TimeSelectActivity", "SymptomInputActivity", "ConfirmActivity",
                          "MyReservationsActivity", "ReservationDetailActivity")


def step(screen, action=None, cands=None, selected=None, source=None, policy_done=False):
    cands = cands or []
    src = source
    if src is None and isinstance(action, int) and action < len(cands):
        src = cands[action].get("source", "app")
    return {"screen": screen, "modal": "/" in screen, "action": action, "source": src, "policy_done": policy_done,
            "raw_state": {"selected": selected or [], "candidates": cands}}


def c(id_, enabled=True, source="app"):
    return {"id": id_, "enabled": enabled, "source": source}


class TermsTest(unittest.TestCase):
    def test_no_response_click_needs_same_screen_and_same_selection_next_step(self):
        steps = [step(S3, 0, [c("date_cell")], selected=[]), step(S3, 0, [c("date_cell")], selected=[])]
        self.assertTrue(no_response_click(steps, 0))
        steps = [step(S3, 0, [c("date_cell")], selected=[]), step(S3, 0, [c("date_cell")], selected=["date_cell=10"])]
        self.assertFalse(no_response_click(steps, 0))
        self.assertFalse(no_response_click(steps, 1))          # 다음 스텝이 없으면 판단 불가 → 거짓

    def test_round_trips_count_a_b_a(self):
        self.assertEqual(2, round_trips([S7, S8, S7, S8], S7, S8))
        self.assertEqual(0, round_trips([S7, S8], S7, S8))


class PredicateTest(unittest.TestCase):
    def test_d1_two_no_response_clicks_on_s3(self):
        steps = [step(S3, 3, [c("x"), c("x"), c("x"), c("date_cell")]) for _ in range(3)]
        self.assertTrue(d1(steps))
        self.assertFalse(d1(steps[:2]))                         # 1회는 정상 탐색

    def test_d2_back_from_s4_lands_on_s3_with_empty_selection(self):
        steps = [step(S4, 0, [c("header_back")], selected=["time_cell=09:00"]), step(S3, None, [], selected=[])]
        self.assertTrue(d2(steps))
        steps = [step(S4, 0, [c("header_back")]), step(S3, None, [], selected=["date_cell=10"])]
        self.assertFalse(d2(steps))

    def test_d3_disabled_next_or_long_stay(self):
        self.assertTrue(d3([step(S5, 0, [c("symptom_next", enabled=False)])]))
        self.assertFalse(d3([step(S5, 0, [c("symptom_next", enabled=True)])]))
        self.assertTrue(d3([step(S5, 0, [c("symptom_pain")]) for _ in range(4)]))
        self.assertFalse(d3([step(S5, 0, [c("symptom_pain")]) for _ in range(3)]))

    def test_d4_batch_compares_app_and_os_back_arrivals_per_screen(self):
        run_a = [step(S8, 0, [c("header_back", source="app")]), step("HomeActivity")]
        run_b = [step(S8, 0, [c("os:back", source="os")]), step(S7)]
        fired, detail = d4_batch([run_a, run_b])
        self.assertTrue(fired)
        self.assertIn(S8, detail)
        same = [step(S8, 0, [c("header_back", source="app")]), step(S7)]
        self.assertFalse(d4_batch([same, run_b])[0])
        self.assertFalse(d4_batch([run_a])[0])                  # 한쪽 경로만 관측되면 비교 불가

    def test_d5_two_round_trips_between_s7_and_s8(self):
        steps = [step(s) for s in (S7, S8, S7, S8, S7)]
        self.assertTrue(d5(steps))
        self.assertFalse(d5([step(s) for s in (S7, S8, S7)]))

    def test_d6_cancel_or_change_after_confirmation(self):
        steps = [step(S6, 0, [c("confirm_submit")]), step(S7, 0, [c("reservation_cancel")]), step(S7)]
        self.assertTrue(d6(steps))
        steps = [step(S7, 0, [c("reservation_cancel")]), step(S6, 0, [c("confirm_submit")]), step(S7)]
        self.assertFalse(d6(steps))                             # 확정 전의 취소는 아니다

    def test_d7_same_id_twice_in_a_row_all_no_response(self):
        steps = [step(S4, 0, [c("time_next")]), step(S4, 0, [c("time_next")]), step(S4, 0, [c("time_next")])]
        self.assertTrue(d7(steps))
        steps = [step(S4, 0, [c("time_next")]), step(S4, 1, [c("time_next"), c("time_cell")], selected=[]),
                 step(S4, 0, [c("time_next")], selected=["time_cell=09:00"])]
        self.assertFalse(d7(steps))

    def test_d8_return_from_s6_to_s4_and_pick_a_different_slot(self):
        cands = [c("time_cell"), c("time_cell"), c("time_next")]
        steps = [step(S4, 0, cands, selected=[]), step(S4, 2, cands, selected=["time_cell=09:00"]), step(S6),
                 step(S4, 1, cands, selected=["time_cell=09:00"]), step(S4, 2, cands, selected=["time_cell=09:30"])]
        self.assertTrue(d8(steps))
        same_slot = [step(S4, 0, cands, selected=[]), step(S4, 2, cands, selected=["time_cell=09:00"]), step(S6),
                     step(S4, 0, cands, selected=["time_cell=09:00"])]
        self.assertFalse(d8(same_slot))

    def test_d8_compares_selected_not_the_candidate_ordinal(self):
        # 부기 2 6항 · 이행 기록 1 (2026-09-25): 같은 슬롯이 다른 후보 순번에 보여도 selected 가 같으면 다른 슬롯이 아니다
        top = [c("time_cell"), c("time_cell"), c("time_cell"), c("time_cell"), c("time_next")]
        scrolled = [c("time_cell"), c("time_next")]                       # 앞줄이 빠져 10:30 이 순번 0 이 됐다
        same = [step(S4, 3, top, selected=[]), step(S4, 4, top, selected=["time_cell=10:30"]), step(S6),
                step(S4, 0, scrolled, selected=["time_cell=10:30"]), step(S4, None, scrolled, selected=["time_cell=10:30"])]
        self.assertFalse(d8(same))
        other = [step(S4, 0, top, selected=[]), step(S4, 4, top, selected=["time_cell=09:00"]), step(S6),
                 step(S4, 0, scrolled, selected=["time_cell=09:00"]), step(S4, None, scrolled, selected=["time_cell=10:30"])]
        self.assertTrue(d8(other))                                        # 순번은 0→0 이지만 슬롯이 다르다

    def test_d9_two_effective_slot_picks_in_one_s4_stay(self):
        cands = [c("time_cell"), c("time_cell")]
        steps = [step(S4, 0, cands, selected=[]), step(S4, 1, cands, selected=["time_cell=09:00"]),
                 step(S4, None, cands, selected=["time_cell=09:30"])]
        self.assertTrue(d9(steps))
        stuck = [step(S4, 0, cands, selected=[]), step(S4, 1, cands, selected=[]), step(S4, None, cands, selected=[])]
        self.assertFalse(d9(stuck))                             # 무반응이면 D7 의 자리다

    def test_reached_uses_the_defect_screens(self):
        self.assertTrue(reached("D1", [step(S3)]))
        self.assertFalse(reached("D5", [step(S7)]))
        self.assertTrue(reached("D5", [step(S7), step(S8)]))
        self.assertTrue(reached("D7", [step(S4)]))              # S4 또는 S5
        self.assertFalse(reached("D7", [step(S3)]))

    def test_back_ids(self):
        self.assertEqual({"header_back", "os:back"}, BACK_IDS)


if __name__ == "__main__":
    unittest.main()
