"""B 계측과 Python 판정의 일치 (인계 v3 4절 '일치 시험'). 같은 고정 fixture 의 매 접두 구간과 최종 발화값.

fixture 는 이 파일의 CASES 가 원본이고 app/src/test/resources/lab/shadow_parity/cases.json 로 내보낸다.
Java 쪽(FrictionMeterParityTest)이 같은 파일을 읽어 FrictionMeter 를 돌린다. 이 시험은 파일이 원본과 같은지,
기대값이 실제 Python d3/d5/d7 의 값인지 확인한다. 파일을 다시 만들려면:

    cd tools && python3 -m harness.tests.test_shadow_parity --write
"""
import hashlib
import json
import sys
import unittest
from pathlib import Path

from harness.detection import d3, d5, d7
from harness.shadow_bridge import FRAME_SCHEMA, SIGNALS, frame_from_record, frame_to_step, signals_for

FIXTURE = Path(__file__).resolve().parents[3] / "app/src/test/resources/lab/shadow_parity/cases.json"
S1, S3, S4, S5, S6, S7, S8 = ("HomeActivity", "DateSelectActivity", "TimeSelectActivity", "SymptomInputActivity",
                              "ConfirmActivity", "MyReservationsActivity", "ReservationDetailActivity")


def c(id_, enabled=True):
    return {"id": id_, "enabled": enabled}


def fr(screen, action=None, cands=None, selected=None, source=None):
    cands = cands or []
    if source is None and isinstance(action, int):
        source = "os" if cands[action]["id"] == "os:back" else "app"
    return {"screen": screen, "modal": "/" in screen, "action": action, "source": source, "policy_done": False,
            "raw_state": {"selected": selected or [], "candidates": cands}}


S5C = [c("header_back"), c("symptom_pain"), c("symptom_next")]
S5D = [c("header_back"), c("symptom_pain"), c("symptom_next", enabled=False)]
S4C = [c("header_back"), c("time_cell"), c("time_cell", enabled=False), c("time_next")]
S7C = [c("header_back"), c("reservation_item")]
S8C = [c("header_back"), c("detail_cancel")]

# (이름, 과업, 스텝 목록) — 인계 v3 4절 표의 경계와 반례
CASES = [
    ("r2_patient_breaks_s5_dwell", "T1", [fr(S5, 1, S5C)] * 3 + [fr("PatientSelectActivity"), fr(S5, 2, S5C)]),
    ("r2_receipt_breaks_cancel_roundtrip", "T3", [fr(S7, 1, S7C), fr(S8, 0, S8C), fr("BookingCompleteActivity"), fr(S7, 1, S7C)]),
    ("r2_grouped_slots_keep_selected_identity", "T2", [fr(S4, 1, S4C, ["time_cell=11:30"]), fr(S4, 1, S4C, ["time_cell=12:00"]), fr(S6)]),
    ("r2_added_screens_are_not_s5_dwell", "T1", [fr("HospitalDetailActivity")] * 5 + [fr("VisitItemActivity"), fr("PatientSelectActivity")]),
    ("s5_disabled_next_once", "T1", [fr(S5, 2, S5D), fr(S5, 1, S5D)]),
    ("s5_three_steps", "T1", [fr(S5, 1, S5C)] * 3),
    ("s5_four_steps", "T1", [fr(S5, 1, S5C)] * 4),
    ("s5_five_steps", "T1", [fr(S5, 1, S5C)] * 5),
    ("s5_enabled_next", "T1", [fr(S5, 2, S5C), fr(S6)]),
    ("s5_broken_by_other_screen", "T1", [fr(S5, 1, S5C), fr(S5, 1, S5C), fr(S4, 3, S4C), fr(S5, 1, S5C), fr(S5, 1, S5C)]),
    ("s5_unparsed_step_counts", "T1", [fr(S5, 1, S5C), fr(S5, None, S5C), fr(S5, 1, S5C), fr(S5, 2, S5C)]),
    ("s5_normal_input_four_steps_base", "T1", [fr(S5, 1, S5C, selected=[]), fr(S5, 1, S5C, selected=["symptom_pain=통증"]),
                                               fr(S5, 1, S5C, selected=[]), fr(S5, 2, S5C, selected=["symptom_pain=통증"]), fr(S6)]),
    ("s5_in_t2_not_applicable", "T2", [fr(S5, 1, S5C)] * 4),
    ("s7s8_aba_once", "T3", [fr(S7, 1, S7C), fr(S8, 0, S8C), fr(S7, 1, S7C)]),
    ("s7s8_abab_overlapping_twice", "T3", [fr(S7, 1, S7C), fr(S8, 0, S8C), fr(S7, 1, S7C), fr(S8, 0, S8C)]),
    ("s7s8_duplicates_collapse", "T3", [fr(S7, 1, S7C), fr(S7, 1, S7C), fr(S8, 0, S8C), fr(S8, 0, S8C), fr(S7, 1, S7C)]),
    ("s7s8_other_screen_between", "T3", [fr(S7, 1, S7C), fr(S8, 0, S8C), fr(S1), fr(S8, 0, S8C), fr(S7, 1, S7C)]),
    ("s7s8_in_t1_not_applicable", "T1", [fr(S7, 1, S7C), fr(S8, 0, S8C), fr(S7, 1, S7C), fr(S8, 0, S8C)]),
    ("s4_no_response_once", "T1", [fr(S4, 3, S4C), fr(S4, 1, S4C)]),
    ("s4_no_response_twice", "T1", [fr(S4, 3, S4C), fr(S4, 3, S4C), fr(S4, 1, S4C)]),
    ("s4_last_action_without_next_frame", "T1", [fr(S4, 3, S4C), fr(S4, 3, S4C)]),
    ("s4_same_id_selection_changes", "T2", [fr(S4, 1, S4C, []), fr(S4, 1, S4C, ["time_cell=09:00"]),
                                            fr(S4, 1, S4C, ["time_cell=09:30"])]),
    ("s4_id_changes", "T1", [fr(S4, 3, S4C), fr(S4, 0, S4C), fr(S4, 3, S4C), fr(S3)]),
    ("s4_screen_changes", "T1", [fr(S4, 3, S4C), fr(S5, 1, S5C), fr(S4, 3, S4C), fr(S4, 3, S4C)]),
    ("s4_duplicate_time_cell_ids_disabled_slots", "T2", [fr(S4, 2, S4C, ["time_cell=10:00"]),
                                                         fr(S4, 2, S4C, ["time_cell=10:00"]),
                                                         fr(S4, 1, S4C, ["time_cell=10:00"])]),
    ("s5_no_response_twice_on_input", "T1", [fr(S5, 1, S5C, ["symptom_pain=통증"]), fr(S5, 1, S5C, ["symptom_pain=통증"]),
                                             fr(S5, 0, S5C, ["symptom_pain=통증"])]),
    ("t3_s4_not_applicable_for_d7", "T3", [fr(S4, 3, S4C), fr(S4, 3, S4C), fr(S4, 3, S4C)]),
]


def build_fixture():
    cases = []
    for name, task, steps in CASES:
        frames = [frame_from_record({**s, "step": i + 1}, run_id=f"parity-{name}", seq=i + 1, task=task)
                  for i, s in enumerate(steps)]
        prefixes = []
        for k in range(1, len(frames) + 1):
            prefixes.append(signals_for(task, [frame_to_step(f) for f in frames[:k]]))
        cases.append({"name": name, "task": task, "frames": frames, "expected_prefix": prefixes})
    return {"schema": "shadow_parity_v1", "rules": {"d3": "detection.d3", "d5": "detection.d5", "d7": "detection.d7"},
            "signals": SIGNALS, "cases": cases}


def fixture_text():
    return json.dumps(build_fixture(), ensure_ascii=False, indent=1, sort_keys=True) + "\n"


class ShadowParityTest(unittest.TestCase):
    def test_fixture_file_is_current(self):
        self.assertTrue(FIXTURE.exists(), f"{FIXTURE} 없음 — --write 로 만든다")
        self.assertEqual(fixture_text(), FIXTURE.read_text(encoding="utf-8"))

    def test_expected_values_are_the_real_python_predicates(self):
        for case in build_fixture()["cases"]:
            steps = [frame_to_step(f) for f in case["frames"]]
            final = case["expected_prefix"][-1]
            for sig, fn, tasks in (("S5 진행 막힘 신호", d3, {"T1"}), ("S7/S8 왕복 신호", d5, {"T3"}),
                                   ("S4/S5 반복 무반응 신호", d7, {"T1", "T2"})):
                want = fn(steps) if case["task"] in tasks else None
                self.assertEqual(want, final[sig], f"{case['name']} {sig}")

    def test_cases_cover_both_outcomes_for_every_signal(self):
        finals = [c["expected_prefix"][-1] for c in build_fixture()["cases"]]
        for sig in SIGNALS:
            self.assertEqual({True, False, None}, {f[sig] for f in finals}, sig)

    def test_frame_carries_only_allowed_fields(self):
        rec = {**fr(S4, 3, S4C, ["time_cell=09:00"]), "step": 4, "thought": "비밀", "raw": "{}", "actions": ["0. x"],
               "selected_text": "오전 9시", "mask": [True] * 9, "model": "m"}
        rec["raw_state"] = {**rec["raw_state"], "tree_candidates": [{"id": "x"}], "selected_text": "t"}
        f = frame_from_record(rec, run_id="r", seq=4, task="T1")
        self.assertEqual({"schema", "run_id", "seq", "task", "phase", "step", "screen", "modal", "action", "source",
                          "policy_done", "selected", "candidates"}, set(f))
        self.assertEqual(FRAME_SCHEMA, f["schema"])
        self.assertEqual([{"id": x["id"], "enabled": x["enabled"]} for x in S4C], f["candidates"])
        self.assertNotIn("비밀", json.dumps(f, ensure_ascii=False))

    def test_extra_fields_in_the_record_do_not_change_the_signals(self):
        steps = [fr(S4, 3, S4C), fr(S4, 3, S4C), fr(S4, 1, S4C)]
        plain = [frame_from_record({**s, "step": i}, run_id="r", seq=i + 1, task="T1") for i, s in enumerate(steps)]
        noisy = [frame_from_record({**s, "step": i, "thought": "x", "selected_text": "y", "mask": [1]}, run_id="r",
                                   seq=i + 1, task="T1") for i, s in enumerate(steps)]
        self.assertEqual(signals_for("T1", [frame_to_step(f) for f in plain]),
                         signals_for("T1", [frame_to_step(f) for f in noisy]))

    def test_only_main_phase_frames_are_accepted(self):
        with self.assertRaises(ValueError):
            frame_from_record({**fr(S7), "step": 11}, run_id="r", seq=1, task="T1", phase="post_complete")
        with self.assertRaises(ValueError):
            frame_from_record({**fr(S7), "step": 1}, run_id="r", seq=1, task="T1", phase="seed")

    def test_fixture_hash_is_recorded(self):
        digest = hashlib.sha256(fixture_text().encode()).hexdigest()
        self.assertEqual(64, len(digest))


if __name__ == "__main__":
    if "--write" in sys.argv:
        FIXTURE.parent.mkdir(parents=True, exist_ok=True)
        FIXTURE.write_text(fixture_text(), encoding="utf-8")
        print("wrote", FIXTURE, hashlib.sha256(fixture_text().encode()).hexdigest())
    else:
        unittest.main()
