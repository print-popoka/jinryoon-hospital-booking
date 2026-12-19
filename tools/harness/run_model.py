"""runner 를 모델에 맞게 띄운다. 사용: python3 -m harness.run_model <runner 인자 그대로>

--model 이 gemini 로 시작하면 policies.Llm 에 Gemini 어댑터(gemini_client.py)를 끼운다.
그 밖의 모델(claude-sonnet-5)은 아무것도 바꾸지 않고 runner.main() 그대로 돈다.
동결된 runner.py 와 policies.py 는 수정하지 않는다 (부기 5).
"""
from harness import policies
from harness.gemini_client import GeminiClient

# 두 번 불려도 원래 __init__ 을 다시 감싸지 않게 원본을 클래스에 한 번만 보관한다
if not hasattr(policies.Llm, "_frozen_init"):
    policies.Llm._frozen_init = policies.Llm.__init__
_original_init = policies.Llm._frozen_init


def _init(self, scenario_text, model=policies.LLM_MODEL, prompt_version=policies.PROMPT_VERSION, client=None):
    if client is None and str(model).startswith("gemini"):
        client = GeminiClient.from_env()
    _original_init(self, scenario_text, model=model, prompt_version=prompt_version, client=client)


policies.Llm.__init__ = _init

if __name__ == "__main__":
    from harness import runner
    runner.main()
