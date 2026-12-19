"""결정 1 (2026-09-10): 텍스트 입력은 행동 후보로 미리 만든다. 값은 과제 카드에서 오고 에이전트는 번호만 고른다."""
import unittest

from harness.actions import build_candidates

DEVICE = [
    {"id": "header_back", "source": "app", "type": "button", "label": "뒤로", "op": "click", "bounds": [0, 0, 1, 1], "enabled": True},
    {"id": "symptom_note", "source": "app", "type": "input", "label": "추가 내용 입력란. 비워 두어도 됩니다", "op": "click",
     "bounds": [0, 0, 1, 1], "enabled": True},
    {"id": "os:back", "source": "os", "type": "동작", "label": "기기 뒤로가기", "op": "back", "bounds": None, "enabled": True},
]


class BuildCandidatesTest(unittest.TestCase):
    def test_input_with_card_value_becomes_a_single_input_line(self):
        out = build_candidates(DEVICE, {"symptom_note": "기침과 목 아픔"})
        labels = [(c["type"], c["label"]) for c in out]
        self.assertIn(("입력", "추가 내용 입력란에 '기침과 목 아픔' 입력"), labels)
        entry = next(c for c in out if c["type"] == "입력")
        self.assertEqual("input", entry["op"])
        self.assertEqual("기침과 목 아픔", entry["value"])
        self.assertEqual(1, entry["device_index"])

    def test_input_without_card_value_is_not_offered(self):
        out = build_candidates(DEVICE, {})
        self.assertFalse(any(c["id"] == "symptom_note" for c in out))

    def test_other_candidates_pass_through_with_device_index(self):
        out = build_candidates(DEVICE, {"symptom_note": "x"})
        back = next(c for c in out if c["id"] == "header_back")
        osb = next(c for c in out if c["id"] == "os:back")
        self.assertEqual(0, back["device_index"])
        self.assertEqual(2, osb["device_index"])
        self.assertEqual("button", back["type"])

    def test_field_name_is_the_first_sentence_of_the_accessibility_name(self):
        out = build_candidates(DEVICE, {"symptom_note": "v"})
        entry = next(c for c in out if c["type"] == "입력")
        self.assertTrue(entry["label"].startswith("추가 내용 입력란에 "))


if __name__ == "__main__":
    unittest.main()
