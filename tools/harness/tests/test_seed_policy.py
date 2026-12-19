"""부기 2 5항 — Before 포함 T2·T3 준비(seed). 화면 문구 대신 후보 id·구조로 고른다.

두 군에 같은 병원·같은 날짜·같은 시각. 대상은 앱 자산(hospitals.json)과 오늘 날짜로 결정적으로 정한다.
실제 두 플레이버에서의 DB 확인은 verification/v3/device_checks.py 의 seed 시나리오가 한다.
"""
import json
import unittest
from datetime import date
from pathlib import Path

from harness.policies import Seed, seed_target

ASSET = Path(__file__).resolve().parents[3] / "app/src/main/assets/hospitals.json"
TODAY = date(2026, 9, 24)


def c(id_, label, text="", enabled=True, op="click", source="app"):
    return {"id": id_, "label": label, "text": text, "enabled": enabled, "op": op, "source": source}


def s3(labels_for_before=False, month="2026년 9월", selected=None):
    days = [c("date_cell", "9월 %d일 목요일" % d, text=str(d), enabled=labels_for_before or d >= 24)
            for d in (23, 24, 25)]
    return ([c("header_back", "뒤로"), c("date_prev_month", "이전달로 이동"), c("date_next_month", "다음달로 이동")]
            + days + [c("date_next", "다음. 시간 선택으로 이동")]), {"month_label": month, "selected": selected or []}


def s4(before):
    label = (lambda t: "시간 선택") if before else (lambda t: f"{t} 진료 시작")
    return ([c("header_back", "뒤로")] + [c("time_cell", label(t), text=t) for t in ("09:00", "09:30", "10:00")]
            + [c("time_next", "다음. 방문 사유 입력으로 이동")]), {"selected": []}


class SeedTargetTest(unittest.TestCase):
    def setUp(self):
        self.data = json.loads(ASSET.read_text(encoding="utf-8"))

    def test_target_is_deterministic_and_bookable(self):
        t1 = seed_target(TODAY, self.data)
        t2 = seed_target(TODAY, self.data)
        self.assertEqual(t1, t2)
        internal = [h for h in self.data["hospitals"] if h["departmentId"] == "internal"]
        nearest = min(internal, key=lambda h: h["distanceKm"])          # S2 기본 정렬 = 거리
        self.assertEqual(nearest["id"], t1.hospital_id)
        offset = (t1.date - TODAY).days
        self.assertGreaterEqual(offset, 1)                              # 오늘은 지난 슬롯이 시각에 따라 달라진다
        self.assertNotEqual(6, t1.date.weekday())                       # 일요일 아님
        self.assertNotIn(offset, nearest["closedDayOffsets"])
        self.assertNotIn(t1.time, nearest["fullSlots"].get(str(offset), []))
        self.assertEqual(f"{t1.date.year}년 {t1.date.month}월", t1.month_label)


class SeedChoiceTest(unittest.TestCase):
    def setUp(self):
        self.target = seed_target(TODAY, json.loads(ASSET.read_text(encoding="utf-8")))

    def choose(self, seed, screen, cands, raw):
        kind, idx = seed.choose(screen, cands, raw)
        return kind, (cands[idx]["id"], cands[idx].get("text")) if kind == "click" else idx

    def test_same_choices_in_base_and_before_even_though_labels_differ(self):
        for before in (False, True):
            seed = Seed(self.target._replace(time="09:30"))
            cands, raw = s4(before)
            self.assertEqual(("click", ("time_cell", "09:30")), self.choose(seed, "TimeSelectActivity", cands, raw))
            raw = {"selected": ["time_cell=09:30"]}
            self.assertEqual(("click", ("time_next", "")), self.choose(seed, "TimeSelectActivity", cands, raw))

    def test_confirm_is_picked_by_id_whatever_the_label(self):
        seed = Seed(self.target)
        for label in ("예약 확정", "다음"):
            cands = [c("header_back", "뒤로"), c("confirm_submit", label)]
            self.assertEqual(("click", ("confirm_submit", "")), self.choose(seed, "ConfirmActivity", cands, {}))

    def test_date_navigates_by_month_label_then_picks_by_visible_day_text(self):
        seed = Seed(self.target._replace(date=date(2026, 10, 1), month_label="2026년 10월"))
        cands, raw = s3(month="2026년 9월")
        self.assertEqual(("click", ("date_next_month", "")), self.choose(seed, "DateSelectActivity", cands, raw))
        seed = Seed(self.target._replace(date=date(2026, 9, 25), month_label="2026년 9월"))
        for before in (False, True):
            cands, raw = s3(labels_for_before=before)
            self.assertEqual(("click", ("date_cell", "25")), self.choose(seed, "DateSelectActivity", cands, raw))
        cands, raw = s3(selected=["date_cell=25"])
        self.assertEqual(("click", ("date_next", "")), self.choose(seed, "DateSelectActivity", cands, raw))

    def test_symptom_checks_pain_then_goes_next(self):
        seed = Seed(self.target)
        cands = [c("header_back", "뒤로"), c("symptom_pain", "증상 통증"), c("symptom_next", "다음", enabled=False)]
        self.assertEqual(("click", ("symptom_pain", "")), self.choose(seed, "SymptomInputActivity", cands, {"selected": []}))
        raw = {"selected": ["symptom_pain=통증"]}
        self.assertEqual(("click", ("symptom_next", "")), self.choose(seed, "SymptomInputActivity", cands, raw))

    def test_missing_candidate_fails_instead_of_guessing(self):
        seed = Seed(self.target)
        kind, reason = seed.choose("TimeSelectActivity", [c("header_back", "뒤로")], {"selected": []})
        self.assertEqual("fail", kind)
        kind, _ = seed.choose("ReservationDetailActivity", [], {})
        self.assertEqual("fail", kind)


if __name__ == "__main__":
    unittest.main()
