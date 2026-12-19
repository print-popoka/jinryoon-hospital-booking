"""부기 2 6항 확인 시험 (코드 변경 없이 확인만). 인계 v3 2.6 (Cowork 정정본).

실제 S4 관측(verification/v3/selected_contract_capture.py 가 두 플레이버에서 채취) → runner 와 같은 변환
(build_candidates → trace_record) → Python D8/D9 소비. HarnessService 의 selected 코드와 detection 의 D8 은 고치지 않는다.

확인 항목
    (a) D9 ON 에서 서로 다른 두 슬롯을 고르면 selected 가 다르다          (Base 도 같다)
    (b) 스크롤 전후에 같은 슬롯을 고르면 selected 가 같다                    (Base 도 같다)
    (c) D9 ON 에서 LLM 이 보는 행동 목록의 슬롯 라벨은 모두 같다 (결함 보존)
    (d) Base 에서도 (a)(b) 가 같다
    (e) 가변 후보 순번으로 판정하면 실패다 — 같은 슬롯을 다른 후보 순번에서 다시 고른 D8 경로가 '다른 슬롯' 으로 세지면 실패
하나라도 실패하면 연구를 시작하지 않고 Cowork 에 보고한다 (부기 2 6항, 13항).
"""
import json
import re
import unittest
from pathlib import Path

from harness.actions import build_candidates
from harness.detection import SLOT_ID, _slot_ordinal, d8, d9
from harness.logs import trace_record

FIXTURES = Path(__file__).resolve().parents[3] / "verification/v3/fixtures/selected_contract"
STATE_SUFFIX = re.compile(r"( \[선택됨\]| \[선택 안 됨\]| \(비활성\))+$")
D8_TAGS = ["s4_pick_first", "s4_next", "s5_pain", "s5_next", "s6_back", "s5_back", "s4_return"]


def load(flavor):
    path = FIXTURES / f"{flavor}.json"
    if not path.exists():
        raise AssertionError(f"실제 채취 자료 없음: {path} — selected_contract_capture.py 를 먼저 돌린다")
    return json.loads(path.read_text(encoding="utf-8"))


def frame(data, tag):
    return next(f for f in data["frames"] if f["tag"] == tag)


def slots_in(raw_state):
    return [s for s in raw_state["selected"] if s.startswith(SLOT_ID + "=")]


def to_step(f, i, keep_action=True):
    """runner 와 같은 변환. action 은 모델용 후보 번호 (기기 번호 → device_index 대응)."""
    obs = f["obs"]
    cands = build_candidates(obs["candidates"], {})
    action = None
    if keep_action and "chosen" in f:
        action = next((k for k, c in enumerate(cands) if c["device_index"] == f["chosen"]), None)
    return trace_record("contract", i, obs, cands, "", action, "", "capture",
                        {"in": 0, "out": 0, "cache_write": 0, "cache_read": 0}, "")


def path_steps(data, prefix, tags, last_tag, keep_last_action):
    frames = [frame(data, f"{prefix}:{t}") for t in tags] + [frame(data, f"{prefix}:{last_tag}")]
    return [to_step(f, i, keep_action=(i < len(frames) - 1 or keep_last_action)) for i, f in enumerate(frames)]


def slot_labels(f):
    return [c["label"] for c in build_candidates(f["obs"]["candidates"], {}) if c["id"] == SLOT_ID]


class SelectedContractTest(unittest.TestCase):
    flavors = ("base", "before")

    def test_a_different_slots_give_different_selected(self):
        for fl in self.flavors:
            d = load(fl)
            a = slots_in(frame(d, "portrait:after_a")["obs"]["raw_state"])
            b = slots_in(frame(d, "portrait:after_b")["obs"]["raw_state"])
            self.assertEqual((1, 1), (len(a), len(b)), fl)
            self.assertNotEqual(a, b, fl)

    def test_b_same_slot_before_and_after_scroll_gives_same_selected(self):
        for fl in self.flavors:
            d = load(fl)
            self.assertTrue(frame(d, "landscape:s4_top")["obs"]["raw_state"]["scrollables"], f"{fl}: 가로 S4 스크롤 없음")
            x = frame(d, "landscape:s4_top")["x"]
            box = [next(c["bounds"] for c in frame(d, t)["obs"]["candidates"] if c["id"] == SLOT_ID and c["text"] == x)
                   for t in ("landscape:after_x_top", "landscape:scrolled")]
            self.assertNotEqual(box[0], box[1], f"{fl}: 스크롤 뒤 {x} 의 화면 위치가 그대로다 — 스크롤이 일어나지 않았다")
            top = slots_in(frame(d, "landscape:after_x_top")["obs"]["raw_state"])
            scrolled = slots_in(frame(d, "landscape:after_x_scrolled")["obs"]["raw_state"])
            self.assertEqual([f"{SLOT_ID}={x}"], top, fl)
            self.assertEqual(top, scrolled, fl)
            self.assertEqual(slots_in(frame(d, "portrait:after_a")["obs"]["raw_state"]),
                             slots_in(frame(d, "portrait:after_a_again")["obs"]["raw_state"]), fl)

    def test_c_before_slot_labels_seen_by_the_model_are_all_the_same(self):
        d = load("before")
        initial = slot_labels(frame(d, "portrait:s4_initial"))
        self.assertGreater(len(initial), 1)
        self.assertEqual({"시간 선택"}, set(initial))                # 선택 전: 글자 그대로 모두 같다
        after = slot_labels(frame(d, "portrait:after_a"))
        self.assertEqual({"시간 선택"}, {STATE_SUFFIX.sub("", x) for x in after})   # 선택 뒤: 하네스 상태 접미사만 다르다
        base = slot_labels(frame(load("base"), "portrait:s4_initial"))
        self.assertEqual(len(base), len(set(base)))                 # 대조: Base 는 슬롯마다 이름이 다르다

    def test_d9_consumes_selected_changes_in_one_s4_stay(self):
        for fl in self.flavors:
            d = load(fl)
            stay = [to_step(frame(d, t), i) for i, t in enumerate(
                ["portrait:s4_initial", "portrait:after_a", "portrait:after_b", "portrait:after_a_again"])]
            self.assertTrue(d9(stay), fl)

    def test_e_portrait_d8_same_slot_is_not_counted_and_other_slot_is(self):
        for fl in self.flavors:
            d = load(fl)
            same = path_steps(d, "portrait_d8", D8_TAGS, "after_same", keep_last_action=False)
            other = path_steps(d, "portrait_d8", D8_TAGS, "after_same", keep_last_action=True) \
                + [to_step(frame(d, "portrait_d8:after_other"), 99, keep_action=False)]
            self.assertFalse(d8(same), f"{fl}: 같은 슬롯 재선택을 다른 슬롯으로 셌다")
            self.assertTrue(d8(other), f"{fl}: 다른 슬롯 선택을 세지 못했다")

    def test_e_real_path_ordinals_are_stable_on_this_device(self):
        """정보(실측): 이 기기의 세로 S4 는 18칸이 늘 같은 순서로 후보에 있어, 같은 슬롯은 S6 을 다녀와도 같은 순번이다."""
        for fl in self.flavors:
            d = load(fl)
            steps = path_steps(d, "portrait_d8", D8_TAGS, "after_same", keep_last_action=False)
            picks = [k for k, s in enumerate(steps) if s["screen"] == "TimeSelectActivity" and _slot_ordinal(s) is not None]
            self.assertEqual(2, len(picks), fl)
            self.assertEqual(_slot_ordinal(steps[picks[0]]), _slot_ordinal(steps[picks[1]]), fl)

    def test_e_real_landscape_d8_same_slot_at_a_shifted_ordinal(self):
        """순번 비의존 (실측). 가로 S4 에서 같은 슬롯 x 를 고르고 S6 을 다녀온 뒤, 격자가 스크롤돼 첫 줄이 가려진 상태에서
        같은 x 를 다시 고른다. selected 는 같고 후보 순번만 다르다. 6항 계약이면 D8 은 발화하지 않아야 한다."""
        for fl in self.flavors:
            d = load(fl)
            frames = [f for f in d["frames"] if f["tag"].startswith("landscape_d8:") and "obs" in f]
            self.assertTrue(frame(d, "landscape_d8:scrolled").get("shifted"), f"{fl}: 가로에서 첫 줄이 가려지지 않았다")
            steps = [to_step(f, i, keep_action=(i < len(frames) - 1)) for i, f in enumerate(frames)]
            picks = [k for k, s in enumerate(steps) if s["screen"] == "TimeSelectActivity" and _slot_ordinal(s) is not None]
            self.assertEqual(2, len(picks), fl)
            sel = [slots_in(steps[k + 1]["raw_state"]) for k in picks]
            orders = [_slot_ordinal(steps[k]) for k in picks]
            self.assertEqual(sel[0], sel[1], f"{fl}: 같은 슬롯이 아니다 {sel}")
            self.assertNotEqual(orders[0], orders[1], fl)
            self.assertFalse(d8(steps), f"{fl}: (실측) D8 이 같은 슬롯({sel[0]})을 후보 순번이 {orders[0]}→{orders[1]} 로 "
                                        f"달라졌다는 이유만으로 '다른 슬롯' 으로 셌다 (detection._slot_ordinal 비교)")

    def test_e_d8_does_not_depend_on_the_candidate_ordinal(self):
        """순번 비의존 (교란 시험 — 실제 D8 경로 자료에서 한 가지만 바꾼다).

        실제 세로 D8 경로(같은 슬롯 a 를 S6 을 다녀와 다시 고름)에서, 되돌아온 S4 스텝의 후보 목록 앞줄 슬롯 셋만 뺀다.
        목록이 스크롤·재활용되면 생기는 모습이다. 고른 슬롯(id·보이는 글자)과 selected 는 그대로이고 후보 순번만 바뀐다.
        6항 계약(D8 의 '직전과 다른 슬롯' 은 selected 값으로 비교)이면 D8 은 여전히 발화하지 않아야 한다.
        """
        for fl in self.flavors:
            d = load(fl)
            frames = [frame(d, f"portrait_d8:{t}") for t in D8_TAGS] + [frame(d, "portrait_d8:after_same")]
            ret = json.loads(json.dumps(frames[D8_TAGS.index("s4_return")]))
            cands = ret["obs"]["candidates"]
            chosen = cands[ret["chosen"]]
            first_row = [k for k, c in enumerate(cands) if c["id"] == SLOT_ID][:3]
            if ret["chosen"] in first_row:
                self.skipTest(f"{fl}: 고른 슬롯이 첫 줄이라 앞줄을 뺄 수 없다")
            ret["obs"]["candidates"] = [c for k, c in enumerate(cands) if k not in first_row]
            ret["chosen"] = ret["obs"]["candidates"].index(chosen)
            frames[D8_TAGS.index("s4_return")] = ret
            steps = [to_step(f, i, keep_action=(i < len(frames) - 1)) for i, f in enumerate(frames)]
            picks = [k for k, s in enumerate(steps) if s["screen"] == "TimeSelectActivity" and _slot_ordinal(s) is not None]
            sel = [slots_in(steps[k + 1]["raw_state"]) for k in picks]
            orders = [_slot_ordinal(steps[k]) for k in picks]
            self.assertEqual(sel[0], sel[1], f"{fl}: 같은 슬롯이 아니다 {sel}")
            self.assertNotEqual(orders[0], orders[1], fl)
            self.assertFalse(d8(steps), f"{fl}: D8 이 같은 슬롯({sel[0]})을 후보 순번이 {orders[0]}→{orders[1]} 로 "
                                        f"달라졌다는 이유만으로 '다른 슬롯' 으로 셌다 (detection._slot_ordinal 비교)")

    def test_research_condition_has_no_s4_scroll(self):
        """정보: 연구 조건(세로·글꼴 1.0)에서는 S4 격자가 한 화면에 다 들어가 스크롤 컨테이너가 없다."""
        for fl in self.flavors:
            f = frame(load(fl), "portrait:s4_initial")
            self.assertEqual([], f["obs"]["raw_state"]["scrollables"], fl)
            self.assertEqual(18, len(slot_labels(f)), fl)


if __name__ == "__main__":
    unittest.main()
