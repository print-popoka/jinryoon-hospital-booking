"""로그 형식이 첫 앱과 같은지 (조건 4). 첫 앱 trace.jsonl 실제 키와 actions 줄 형식을 기준으로 한다."""
import json
import unittest

from harness.logs import FIRST_APP_TRACE_KEYS, INDEX_COLS, action_line, trace_record

FIRST_APP_LINE_KEYS = ['action', 'actions', 'cache_read', 'cache_write', 'finish_reason', 'in', 'modal',
                       'model', 'out', 'raw', 'run_id', 'screen', 'step', 'thought', 'thoughts', 'ts']


class ActionLineTest(unittest.TestCase):
    def test_button_line_matches_first_app_format(self):
        c = {"type": "button", "label": "내과 진료 예약", "source": "app"}
        self.assertEqual("0. [button] 내과 진료 예약", action_line(0, c))

    def test_os_back_is_a_dongjak_line(self):
        c = {"type": "동작", "label": "기기 뒤로가기", "source": "os"}
        self.assertEqual("7. [동작] 기기 뒤로가기", action_line(7, c))


class TraceRecordTest(unittest.TestCase):
    def sample(self):
        obs = {"screen": "HomeActivity", "modal": False,
               "candidates": [{"type": "button", "label": "내과 진료 예약", "source": "app", "id": "dept_internal",
                               "bounds": [0, 0, 1, 1], "enabled": True, "op": "click"},
                              {"type": "동작", "label": "기기 뒤로가기", "source": "os", "id": "os:back",
                               "bounds": None, "enabled": True, "op": "back"}],
               "raw_state": {"activity": "HomeActivity", "dialog": None, "node_count": 16}}
        return trace_record(run_id="r1", step=3, obs=obs, candidates=obs["candidates"], thought="내과로", action=0,
                            raw='{"행동": 0}', model="scripted",
                            usage={"in": 0, "out": 0, "cache_write": 0, "cache_read": 0},
                            ts="2026-09-10T00:00:00+00:00")

    def test_has_every_first_app_key_with_same_names(self):
        rec = self.sample()
        for k in FIRST_APP_LINE_KEYS:
            self.assertIn(k, rec, k)
        self.assertEqual(sorted(FIRST_APP_TRACE_KEYS), FIRST_APP_LINE_KEYS)

    def test_adds_source_and_raw_state(self):
        rec = self.sample()
        self.assertEqual("app", rec["source"])
        self.assertEqual("HomeActivity", rec["raw_state"]["activity"])
        self.assertEqual(2, len(rec["raw_state"]["candidates"]))
        self.assertEqual(2, len(rec["raw_state"]["tree_candidates"]))

    def test_actions_are_numbered_lines_and_json_serialisable(self):
        rec = self.sample()
        self.assertEqual(["0. [button] 내과 진료 예약", "1. [동작] 기기 뒤로가기"], rec["actions"])
        json.dumps(rec, ensure_ascii=False)

    def test_source_is_os_when_the_chosen_action_is_the_system_back(self):
        obs = {"screen": "HomeActivity", "modal": False, "raw_state": {},
               "candidates": [{"type": "동작", "label": "기기 뒤로가기", "source": "os", "id": "os:back",
                               "bounds": None, "enabled": True, "op": "back"}]}
        rec = trace_record("r1", 1, obs, obs["candidates"], "", 0, "{}", "scripted",
                           {"in": 0, "out": 0, "cache_write": 0, "cache_read": 0}, "t")
        self.assertEqual("os", rec["source"])

    def test_source_is_none_when_no_action_was_chosen(self):
        obs = {"screen": "HomeActivity", "modal": False, "raw_state": {}, "candidates": []}
        rec = trace_record("r1", 1, obs, obs["candidates"], "", None, "", "scripted",
                           {"in": 0, "out": 0, "cache_write": 0, "cache_read": 0}, "t")
        self.assertIsNone(rec["source"])

    def test_policy_done_is_logged_but_defaults_to_false(self):
        obs = {"screen": "MyReservationsActivity", "modal": False, "raw_state": {}, "candidates": []}
        rec = trace_record("r1", 9, obs, [], "끝", None, "", "scripted",
                           {"in": 0, "out": 0, "cache_write": 0, "cache_read": 0}, "t")
        self.assertFalse(rec["policy_done"])
        rec = trace_record("r1", 9, obs, [], "끝", None, "", "scripted",
                           {"in": 0, "out": 0, "cache_write": 0, "cache_read": 0}, "t", policy_done=True)
        self.assertTrue(rec["policy_done"])
        self.assertIsNone(rec["action"])

    def test_actions_column_uses_the_model_facing_candidates_not_the_raw_tree(self):
        obs = {"screen": "SymptomInputActivity", "modal": False, "raw_state": {},
               "candidates": [{"type": "input", "label": "추가 내용 입력란. 비워 두어도 됩니다", "source": "app",
                               "id": "symptom_note", "bounds": [0, 0, 1, 1], "enabled": True, "op": "click"}]}
        shown = [{"type": "입력", "label": "추가 내용 입력란에 '기침' 입력", "source": "app", "id": "symptom_note",
                  "bounds": [0, 0, 1, 1], "enabled": True, "op": "input", "value": "기침", "device_index": 0}]
        rec = trace_record("r1", 1, obs, shown, "", 0, "", "scripted",
                           {"in": 0, "out": 0, "cache_write": 0, "cache_read": 0}, "t")
        self.assertEqual(["0. [입력] 추가 내용 입력란에 '기침' 입력"], rec["actions"])
        self.assertEqual("입력", rec["raw_state"]["candidates"][0]["type"])        # actions[] 와 같은 번호
        self.assertEqual("input", rec["raw_state"]["tree_candidates"][0]["type"])  # 기기 노드 원자료

    def test_index_columns_match_first_app_runner(self):
        self.assertEqual(["run_id", "group", "scenario", "result", "steps", "model", "temperature",
                          "prompt_version", "usage_in", "usage_out", "usage_cache_write", "usage_cache_read"],
                         INDEX_COLS)


if __name__ == "__main__":
    unittest.main()
