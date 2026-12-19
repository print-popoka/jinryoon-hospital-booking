#!/usr/bin/env python3
"""app/src/main/assets/hospitals.json 생성기.

명세 5.1: 병원·의사 이름은 전부 가상. 진료과당 병원 12곳 이상.
날짜는 절대 날짜가 아니라 '오늘 기준 일 수(offset)'로 적는다. 실험이 언제 돌아도
데이터가 만료되지 않게 하기 위함이다. 앱이 실행 시점에 실제 날짜로 환산한다.

  closedDayOffsets  휴진일 (오늘 = 0). 해당 날짜는 S3에서 선택 불가
  fullSlots         {offset: [HH:mm, ...]} 이미 마감된 시간 슬롯. S4에서 선택 불가
                    하루 18슬롯(09:00~17:30) 전부가 마감된 날은 만들지 않는다.
                    명세 S3의 선택 불가 조건은 '오늘 이전, 일요일, 휴진'뿐이므로
                    선택 가능한데 슬롯이 하나도 없는 날이 생기면 심지 않은 결함이 된다.

시드를 고정해 재실행해도 같은 파일이 나온다.
"""
import json
import random
import re
from pathlib import Path

SEED = 20260909
PER_DEPARTMENT = 13
SLOT_TIMES = [f"{h:02d}:{m:02d}" for h in range(9, 18) for m in (0, 30)]  # 09:00 .. 17:30, 18개
assert len(SLOT_TIMES) == 18
FULL_SLOT_HORIZON_DAYS = 42  # Schedule.LOOKAHEAD_DAYS 와 같은 값으로 유지
MAX_FULL_PER_DAY = 12  # 18 미만 보장

DEPARTMENTS = [
    ("internal", "내과", "내과의원"),
    ("ortho", "정형외과", "정형외과의원"),
    ("ent", "이비인후과", "이비인후과의원"),
    ("eye", "안과", "안과의원"),
    ("derma", "피부과", "피부과의원"),
    ("dental", "치과", "치과의원"),
]

# 가상 상호 어간. 실제 기관과 겹치면 우연이다.
STEMS = [
    "하늘빛", "바른숲", "별밭", "은하수", "달빛", "새벽", "초록나무", "맑은샘", "노을", "구름결",
    "산들", "강변", "솔바람", "미리내", "햇살", "늘봄", "라온", "다솜", "아람", "가온",
    "해밀", "이든", "나래", "마루", "새론", "도담", "예솔", "한울", "들꽃", "청람",
    "소담", "윤슬", "봄내", "푸른언덕", "물결", "다온", "온빛", "그루", "너울", "샛별",
    "안개꽃", "동트는", "여울", "고운", "참빛", "슬기", "모래내", "새싹", "바람길", "꽃마을",
    "호수", "언덕", "느티", "은행나무", "자작나무", "노란지붕", "파란문", "돌담", "오솔길", "징검다리",
    "무지개", "반딧불", "잔잔", "고요", "따순", "포근", "산마루", "들녘", "물빛", "하얀숲",
    "초원", "새터", "누리", "온마음", "한결", "두레", "결", "가람", "미르",
]
SURNAMES = ["김", "이", "박", "최", "정", "강", "조", "윤", "장", "임", "한", "오", "서", "신", "권", "황", "안", "송", "전", "홍"]
GIVEN = ["하늘", "서준", "지우", "민서", "도윤", "예린", "시우", "수아", "지호", "하린", "은우", "채원",
         "준서", "다은", "현우", "소율", "태윤", "유나", "건우", "지안", "승현", "세아", "우진", "아린",
         "재원", "서윤", "민재", "가은", "연우", "수빈", "지민", "예준", "하율", "시윤", "다현", "주원"]


def main() -> None:
    rng = random.Random(SEED)
    stems = STEMS[:]
    rng.shuffle(stems)
    assert len(stems) >= PER_DEPARTMENT * len(DEPARTMENTS)

    doctor_pool = [s + g for s in SURNAMES for g in GIVEN]
    rng.shuffle(doctor_pool)

    hospitals = []
    stem_i = 0
    for dept_id, dept_name, suffix in DEPARTMENTS:
        # 거리: 0.3~9.9km, 진료과 안에서 겹치지 않게
        distances = sorted(rng.sample(range(3, 100), PER_DEPARTMENT))
        rng.shuffle(distances)
        for k in range(PER_DEPARTMENT):
            hid = f"{dept_id}-{k + 1:02d}"
            name = stems[stem_i] + suffix
            stem_i += 1

            # 휴진 패턴: 없음 / 가까운 연속 휴진(빠른 예약순 정렬에 변화를 줌) / 산발
            pattern = rng.random()
            if pattern < 0.3:
                closed = []
            elif pattern < 0.6:
                start = rng.randint(0, 2)
                closed = list(range(start, start + rng.randint(1, 4)))
            else:
                closed = sorted(rng.sample(range(0, FULL_SLOT_HORIZON_DAYS), rng.randint(1, 4)))

            full = {}
            for d in range(FULL_SLOT_HORIZON_DAYS):
                if d in closed:
                    continue
                n = rng.choice([0, 0, 2, 3, 4, 5, 6, 8, 10, MAX_FULL_PER_DAY])
                if n:
                    full[str(d)] = sorted(rng.sample(SLOT_TIMES, n))

            hospitals.append({
                "id": hid,
                "departmentId": dept_id,
                "name": name,
                "doctorName": doctor_pool.pop(),
                "distanceKm": distances[k] / 10,
                "closedDayOffsets": closed,
                "fullSlots": full,
            })

    doc = {
        "version": 1,
        "note": "모든 병원과 의사 이름은 가상이다. 날짜는 오늘 기준 offset(일). tools/gen_hospitals.py가 생성.",
        "slotTimes": SLOT_TIMES,
        "departments": [{"id": i, "name": n} for i, n, _ in DEPARTMENTS],
        "hospitals": hospitals,
    }
    out = Path(__file__).resolve().parent.parent / "app/src/main/assets/hospitals.json"
    text = json.dumps(doc, ensure_ascii=False, indent=2)
    # 숫자·문자열만 든 배열은 한 줄로 접어 파일을 읽기 쉽고 작게 만든다
    scalar = r'(?:"[^"]*"|-?\d+(?:\.\d+)?)'
    text = re.sub(r"\[\s*(" + scalar + r"(?:,\s*" + scalar + r")*)\s*\]",
                  lambda m: "[" + re.sub(r",\s*", ", ", m.group(1)) + "]", text)
    out.write_text(text + "\n", encoding="utf-8")

    # 요약
    from collections import Counter
    c = Counter(h["departmentId"] for h in hospitals)
    max_full = max((len(v) for h in hospitals for v in h["fullSlots"].values()), default=0)
    print(f"wrote {out} ({out.stat().st_size} bytes)")
    print("per department:", dict(c))
    print("max full slots on a single day:", max_full, "(must be < 18)")
    print("unique names:", len({h['name'] for h in hospitals}), "/", len(hospitals))
    print("unique doctors:", len({h['doctorName'] for h in hospitals}), "/", len(hospitals))
    print("sample:", json.dumps(hospitals[0], ensure_ascii=False)[:300])


if __name__ == "__main__":
    main()
