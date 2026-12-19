"""모델에게 보일 행동 후보 목록 — 기기 노드 후보를 과제 카드와 합친다.

결정 1 (2026-09-10): 텍스트 입력은 "[입력] <입력란>에 '<값>' 입력" 한 줄의 후보다. 값은 과제 카드에서 오고
에이전트는 번호만 고른다(기획서 6.4: 자유 입력을 받지 않는다). 카드에 값이 없는 입력란은 후보에 넣지 않는다.
응답 형식 {"생각", "행동"} 은 첫 앱 그대로다.
"""


def _field_name(label):
    """접근성 이름의 첫 문장. "추가 내용 입력란. 비워 두어도 됩니다" → "추가 내용 입력란"."""
    return label.split(". ", 1)[0].strip()


def build_candidates(device_candidates, card_inputs):
    out = []
    for i, c in enumerate(device_candidates):
        if c.get("type") == "input":
            value = (card_inputs or {}).get(c.get("id"))
            if value is None:
                continue
            out.append({**c, "type": "입력", "label": f"{_field_name(c['label'])}에 '{value}' 입력",
                        "op": "input", "value": value, "device_index": i})
        else:
            out.append({**c, "device_index": i})
    return out
