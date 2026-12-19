"""R0/R1 연구 모드 등가성 (인계 v3 6절, 9절 '숨은 입구/등가성').

1) 비교기 교란 시험 — 실제 기기 채취 자료(R0 채취가 있으면 그것, 없으면 R0 고정 때의 실기기 trace)를 R1 인 척 복사하고
   id·문구·순서·x·y·활성·선택·선택 키·접근성 속성·화면·후보 추가/삭제를 하나씩 바꿔 넣는다. 모두 차이로 잡혀야 한다.
   관측 부수 메타데이터(수집 시각·정착 시간·명령 번호)만 바꾸면 차이가 0 이어야 한다.
2) 실제 비교 — verification/v3/equivalence/captures/<이름>/R0·R1 이 있으면(EQ_CAPTURE 로 이름 지정, 없으면 둘 다 있는
   가장 최근 이름) 모든 fixture·상태·동작의 차이가 0 이어야 한다. 채취가 없으면 건너뛰고 그 사실을 미실행으로 보고한다.
"""
import copy
import json
import os
import sys
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
EQ = ROOT / "verification" / "v3" / "equivalence"
sys.path.insert(0, str(EQ))

from compare import (compare_capture_sets, compare_fixture, compare_runs, compare_state, frames_equal,  # noqa: E402
                     summarize)

R0_TRACE = ROOT / "runs" / "v3_devcheck_R0" / "traces" / "base_T1_obs_done" / "trace.jsonl"


def capture_names():
    base = EQ / "captures"
    if not base.is_dir():
        return []
    return sorted(p.name for p in base.iterdir() if (p / "R0" / "meta.json").exists() and (p / "R1" / "meta.json").exists())


def real_state():
    """교란의 바탕이 될 실제 상태 하나: 선택된 슬롯이 있는 S4 (선택·활성·좌표가 다 들어 있다)."""
    names = capture_names()
    if names:
        states = json.loads((EQ / "captures" / names[-1] / "R0" / "BASE" / "T1_path.json").read_text(encoding="utf-8"))
        s4 = [s for s in states if s["obs"].get("screen") == "TimeSelectActivity" and s["obs"]["raw_state"].get("selected")]
        if s4:
            return s4[0], f"채취 {names[-1]}"
    with open(R0_TRACE, encoding="utf-8") as f:
        records = [json.loads(line) for line in f]
    for r in records:
        if r["screen"] == "TimeSelectActivity" and r["raw_state"].get("selected"):
            raw = r["raw_state"]
            obs = {"ok": True, "screen": r["screen"], "modal": r["modal"], "candidates": raw["tree_candidates"],
                   "raw_state": raw, "seq": 7}
            return {"state": "S4 선택", "obs": obs, "model_candidates": raw["candidates"], "model_lines": r["actions"],
                    "a11y": [{"depth": 1, "resource-id": "x:id/time_cell", "long-clickable": "false",
                              "clickable": "true"}],
                    "foreground": ["com.example.hospitalbooking", "TimeSelectActivity"],
                    "screen": {"crop": [156, 2784], "hashes": ["a" * 64, "a" * 64, "a" * 64]}}, "R0 실기기 trace"
    raise unittest.SkipTest("교란 바탕이 될 실기기 자료가 없다")


class ComparatorMutationTest(unittest.TestCase):
    """비교기가 인위적 차이를 하나도 놓치지 않는가."""

    @classmethod
    def setUpClass(cls):
        cls.base, cls.source = real_state()

    def mutate(self, fn):
        twin = copy.deepcopy(self.base)
        fn(twin)
        return compare_state(self.base, twin)

    def test_identical_copy_has_no_difference(self):
        self.assertEqual([], compare_state(self.base, copy.deepcopy(self.base)))

    def test_every_candidate_mutation_is_caught_as_a_candidate_difference(self):
        first_app = next(i for i, c in enumerate(self.base["obs"]["candidates"]) if c.get("source") == "app")

        def at(t):
            return t["obs"]["candidates"][first_app]

        def flip_selection_key(t):
            lines = t["model_lines"]
            k = next((i for i, x in enumerate(lines) if "[선택" in x), 0)
            lines[k] = lines[k].replace("[선택됨]", "[X]").replace("[선택 안 됨]", "[선택됨]") if "[선택" in lines[k] \
                else lines[k] + " [선택됨]"

        mutations = {
            "id": lambda t: at(t).__setitem__("id", at(t)["id"] + "_x"),
            "label": lambda t: at(t).__setitem__("label", at(t)["label"] + " "),
            "order": lambda t: t["obs"]["candidates"].insert(0, t["obs"]["candidates"].pop(first_app + 1)),
            "x": lambda t: at(t)["bounds"].__setitem__(0, at(t)["bounds"][0] + 1),
            "y": lambda t: at(t)["bounds"].__setitem__(1, at(t)["bounds"][1] + 1),
            "enabled": lambda t: at(t).__setitem__("enabled", not at(t)["enabled"]),
            "selected": lambda t: t["obs"]["raw_state"]["selected"].__setitem__(0, "time_cell=99:99"),
            "selection_key": flip_selection_key,
            "model_id": lambda t: t["model_candidates"][first_app].__setitem__("id", "other"),
            "added_lab_candidate": lambda t: t["obs"]["candidates"].append(
                {"id": "lab_entry", "source": "app", "type": "button", "label": "연구자 패널", "bounds": [0, 0, 1, 1],
                 "enabled": True, "op": "click"}),
            "removed": lambda t: t["obs"]["candidates"].pop(first_app),
        }
        for name, fn in mutations.items():
            with self.subTest(mutation=name, source=self.source):
                diffs = self.mutate(fn)
                self.assertTrue(diffs, f"{name} 차이를 놓쳤다")
                self.assertTrue(any(d["candidate"] for d in diffs), f"{name} 이 후보 차이로 세지지 않았다")

    def test_accessibility_screen_and_foreground_mutations_are_caught(self):
        def a11y(t):
            node = t["a11y"][-1]
            node["long-clickable"] = "true" if node.get("long-clickable") != "true" else "false"

        for name, fn in {"a11y_long_clickable": a11y,
                         "screen": lambda t: t["screen"].__setitem__("hashes", ["b" * 64] * 3),
                         "crop": lambda t: t["screen"].__setitem__("crop", [0, 2856]),
                         "foreground": lambda t: t["foreground"].__setitem__(1, "LabActivity")}.items():
            with self.subTest(mutation=name):
                self.assertTrue(self.mutate(fn), f"{name} 차이를 놓쳤다")

    def test_only_observation_metadata_may_differ(self):
        def meta(t):
            t["obs"]["seq"] = 999
            t["obs"]["raw_state"]["settle_ms"] = 1234

        self.assertEqual([], self.mutate(meta))

    def test_cursor_blink_rule(self):
        self.assertTrue(frames_equal(["a", "b", "a"], ["b", "b", "b"]))
        self.assertFalse(frames_equal(["a"], ["c"]))
        self.assertFalse(frames_equal(["a", "b", "c"], ["a"]))

    def test_state_list_and_run_mutations_are_caught(self):
        other = copy.deepcopy(self.base)
        other["state"] = "다른 이름"
        self.assertTrue(compare_fixture([self.base], [other]))
        self.assertTrue(compare_fixture([self.base], [self.base, self.base]))
        run = {"steps": [{"step": 1, "action": 0, "ts": "t0"}], "post_steps": [], "summary": {"result": "완료"},
               "db": {"active": []}, "judge": {"D1": "미검출"}, "driver_kinds": {"main": [], "post": []}}
        moved = copy.deepcopy(run)
        moved["steps"][0]["ts"] = "t1"
        self.assertEqual([], compare_runs(run, moved))
        moved["steps"][0]["action"] = 1
        self.assertTrue(compare_runs(run, moved))


class CaretRuleTest(unittest.TestCase):
    """러너 스텝 스크린샷은 한 장이라 커서 깜빡임을 프레임 묶음으로 못 본다. 커서만 허용하는 좁은 규칙이
    커서 막대만 받아들이고 다른 차이(문구·위치·폭·입력란 밖·빈틈)는 모두 거절하는가 (2026-09-25)."""

    CROP = [0, 400]
    FIELD = [[20, 100, 300, 200]]                    # 입력란 bounds (화면 좌표)

    def image(self, bar=None, color=(80, 70, 100), box=None, box_color=(160, 160, 160)):
        from PIL import Image, ImageDraw
        img = Image.new("RGB", (320, 400), (250, 248, 243))
        draw = ImageDraw.Draw(img)
        draw.rectangle([20, 100, 300, 200], outline=(130, 140, 135), width=3)
        if bar:
            draw.rectangle(bar, fill=color)
        if box:
            draw.rectangle(box, fill=box_color)
        return img

    def test_caret_bar_inside_the_input_field_is_tolerated(self):
        from compare import caret_only
        self.assertTrue(caret_only(self.image(), self.image(bar=[40, 120, 45, 180]), self.CROP, self.FIELD))
        self.assertTrue(caret_only(self.image(bar=[40, 120, 45, 180]), self.image(), self.CROP, self.FIELD))

    def test_anything_else_is_not_a_caret(self):
        from compare import caret_only
        base = self.image()
        cases = {
            "wide bar": self.image(bar=[40, 120, 70, 180]),
            "tall bar": self.image(bar=[40, 60, 45, 330]),
            "outside field": self.image(bar=[5, 250, 10, 300]),
            "two colors": self.image(bar=[40, 120, 45, 180], box=[40, 150, 45, 160]),
            "text change": self.image(box=[60, 130, 120, 150]),
            "bar with a gap": self.image(bar=[40, 120, 45, 180], box=[40, 140, 45, 150], box_color=(250, 248, 243)),
        }
        for name, other in cases.items():
            with self.subTest(case=name):
                self.assertFalse(caret_only(base, other, self.CROP, self.FIELD), name)


class R0R1EquivalenceTest(unittest.TestCase):
    """실제 R0·R1 채취의 차이가 0 인가 (후보 차이가 하나라도 있으면 완료가 아니다)."""

    def test_research_mode_capture_sets_have_zero_differences(self):
        names = capture_names()
        name = os.environ.get("EQ_CAPTURE") or (names[-1] if names else None)
        if not name:
            self.skipTest("R0·R1 채취가 없다 — 등가성 미실행으로 보고한다")
        base = EQ / "captures" / name
        diffs = compare_capture_sets(base / "R0", base / "R1")
        summary = summarize(diffs)
        shown = "\n".join(f"{d.get('group')} {d.get('where')} {d.get('state', '')} {d['path']}: "
                          f"{str(d['r0'])[:60]} → {str(d['r1'])[:60]}" for d in diffs[:20])
        self.assertEqual(0, summary["candidate"], f"후보 차이 {summary}\n{shown}")
        self.assertEqual(0, summary["total"], f"차이 {summary}\n{shown}")


if __name__ == "__main__":
    unittest.main()
