"""LLM 정책의 배관 — API 없이 스텁 클라이언트로 확인한다.
모델에게 가는 것이 스크린샷 + 행동 목록뿐인지, 응답 파싱이 첫 앱과 같은지, 사용량이 기록되는지."""
import json
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace

from harness.policies import LLM_MAX_TOKENS, LLM_TEMPERATURE, Llm, load_prompt, parse_action


class StubMessages:
    def __init__(self, text):
        self.text = text
        self.calls = []

    def create(self, **kwargs):
        self.calls.append(kwargs)
        usage = SimpleNamespace(input_tokens=1234, output_tokens=56, cache_creation_input_tokens=200,
                                cache_read_input_tokens=0)
        return SimpleNamespace(content=[SimpleNamespace(type="text", text=self.text)], usage=usage,
                               model="claude-sonnet-5", stop_reason="end_turn")


class StubClient:
    def __init__(self, text):
        self.messages = StubMessages(text)


class ParseActionTest(unittest.TestCase):
    def test_json_with_number(self):
        self.assertEqual((3, "내과가 보인다"), parse_action('{"생각": "내과가 보인다", "행동": 3}'))

    def test_json_with_numeric_string(self):
        self.assertEqual((3, "x"), parse_action('{"생각": "x", "행동": "3"}'))

    def test_giving_up(self):
        self.assertEqual(("포기", "막혔다"), parse_action('{"생각": "막혔다", "행동": "포기"}'))

    def test_regex_fallback_and_unparseable(self):
        self.assertEqual(7, parse_action('생각: 음 행동: 7')[0])
        self.assertIsNone(parse_action('아무 말')[0])


class LlmPlumbingTest(unittest.TestCase):
    def setUp(self):
        self.png = Path(tempfile.mkdtemp()) / "step_01.png"
        self.png.write_bytes(b"\x89PNG\r\n\x1a\nfake")
        self.stub = StubClient('{"생각": "내과 버튼이 보인다", "행동": 0}')
        self.policy = Llm("내과 진료를 예약하세요.", client=self.stub)

    def test_request_carries_only_screenshot_and_action_list(self):
        d = self.policy.decide("HomeActivity", ["0. [button] 내과 진료 예약", "1. [동작] 기기 뒤로가기"], self.png,
                               ["1. HomeActivity에서 \"x\""])
        call = self.stub.messages.calls[0]
        content = call["messages"][0]["content"]
        self.assertEqual(["image", "text"], [b["type"] for b in content])
        self.assertEqual("image/png", content[0]["source"]["media_type"])
        self.assertIn("0. [button] 내과 진료 예약", content[1]["text"])
        self.assertIn("내과 진료를 예약하세요.", content[1]["text"])
        self.assertNotIn("bounds", content[1]["text"])          # 노드 트리·좌표는 가지 않는다
        self.assertNotIn("raw_state", content[1]["text"])
        self.assertEqual(0, d.action)
        self.assertEqual("내과 버튼이 보인다", d.thought)

    def test_first_app_conditions(self):
        self.policy.decide("HomeActivity", ["0. [button] 내과 진료 예약"], self.png, [])
        call = self.stub.messages.calls[0]
        self.assertEqual("claude-sonnet-5", call["model"])
        self.assertEqual(LLM_TEMPERATURE, call["temperature"])
        self.assertEqual(LLM_MAX_TOKENS, call["max_tokens"])
        self.assertEqual({"type": "disabled"}, call["thinking"])
        self.assertEqual({"type": "ephemeral"}, call["system"][0]["cache_control"])

    def test_usage_and_model_are_returned(self):
        d = self.policy.decide("HomeActivity", ["0. [button] x"], self.png, [])
        self.assertEqual({"in": 1234, "out": 56, "cache_write": 200, "cache_read": 0}, d.usage)
        self.assertEqual("claude-sonnet-5", d.model)
        self.assertEqual("end_turn", d.finish_reason)

    def test_prompt_user_template_matches_first_app_placeholders(self):
        system, user_tpl = load_prompt()
        for ph in ("{scenario_text}", "{history}", "{action_list}"):
            self.assertIn(ph, user_tpl)
        self.assertIn('{"생각"', system)


if __name__ == "__main__":
    unittest.main()
