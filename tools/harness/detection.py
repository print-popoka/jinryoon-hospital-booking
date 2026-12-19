"""검출 술어 아홉 — 사전고정 03 (`사전고정/03_검출판정규칙.md`, 본문 md5 53e038e73269f5fb7363dab29dd23296) 3.1 표.

표에 적힌 그대로 옮기고 해석을 더하지 않는다. 판정에 쓰는 필드는 03 2.3 의 것뿐이다:
    screen · modal · action · source · policy_done
    raw_state.selected · raw_state.candidates[].id · raw_state.candidates[].enabled
thought 와 스크린샷은 쓰지 않는다. policy_done 은 어느 술어에도 들어가지 않는다 (03 6.4).

용어 (03 3절)
    무반응 클릭   행동을 골랐는데 다음 스텝의 screen 과 raw_state.selected 가 둘 다 직전과 같은 경우
    재진입       같은 화면에 두 번째 이후로 들어간 횟수
    왕복         화면 A → B → A 가 관측된 것

실행이 시작된 뒤에는 바꾸지 않는다 (03 8절).
"""

S3, S4, S5, S6, S7, S8 = ("DateSelectActivity", "TimeSelectActivity", "SymptomInputActivity", "ConfirmActivity",
                          "MyReservationsActivity", "ReservationDetailActivity")
BACK_IDS = {"header_back", "os:back"}
# D6: "취소 또는 변경 어포던스" — S7 카드·더보기 메뉴·S8 고정 행·S8 스크롤 행의 취소/변경 버튼 id
CANCEL_CHANGE_IDS = {"reservation_cancel", "reservation_change", "reservation_menu_cancel", "reservation_menu_change",
                     "detail_cancel", "detail_change", "detail_cancel_scrolled", "detail_change_scrolled"}
PROGRESS_ID_S5 = "symptom_next"
SLOT_ID = "time_cell"

# 03 3.1 표의 "과업" 열. 해당 없는 과업의 런은 그 결함에 대해 '해당 없음'
TASKS = {"D1": {"T1", "T2"}, "D2": {"T1", "T2"}, "D3": {"T1"}, "D4": {"T1", "T2", "T3"}, "D5": {"T3"},
         "D6": {"T1"}, "D7": {"T1", "T2"}, "D8": {"T1", "T2"}, "D9": {"T1", "T2"}}
# 03 4.3 "해당 화면에 도달". 결함의 자리 (03 3.1 표의 화면 열).
# D8 은 부기 1 1절 표대로 S6 그리고 S4 둘 다 (부기 2 7항, 2026-09-24). 이전에는 S6 만 봤다
SCREENS = {"D1": [S3], "D2": [S4], "D3": [S5], "D5": [S7, S8], "D6": [S6], "D7": [S4, S5], "D8": [S6, S4], "D9": [S4]}


# ---------- 기본 함수 ----------

def _selected(s):
    return list((s.get("raw_state") or {}).get("selected") or [])


def _chosen(s):
    a = s.get("action")
    cands = (s.get("raw_state") or {}).get("candidates") or []
    return cands[a] if isinstance(a, int) and 0 <= a < len(cands) else None


def _acted(s):
    return isinstance(s.get("action"), int)


def no_response_click(steps, k):
    """무반응 클릭: 행동을 골랐고, 다음 스텝의 screen 과 selected 가 둘 다 직전과 같다. 다음 스텝이 없으면 거짓."""
    if k + 1 >= len(steps) or not _acted(steps[k]):
        return False
    return steps[k + 1]["screen"] == steps[k]["screen"] and _selected(steps[k + 1]) == _selected(steps[k])


def visits(steps):
    """연속 중복을 합친 화면 방문 열."""
    out = []
    for s in steps:
        if not out or out[-1] != s["screen"]:
            out.append(s["screen"])
    return out


def round_trips(seq, a, b):
    """왕복 A→B→A 와 B→A→B 의 횟수."""
    n = 0
    for i in range(len(seq) - 2):
        if (seq[i], seq[i + 1], seq[i + 2]) in ((a, b, a), (b, a, b)):
            n += 1
    return n


def _is_back(s):
    c = _chosen(s)
    return c is not None and c.get("id") in BACK_IDS


def _slot_ordinal(s):
    """고른 슬롯이 그 스텝의 슬롯 후보 중 몇 번째인지 (candidates[].id 와 action 만으로)."""
    a = s.get("action")
    cands = (s.get("raw_state") or {}).get("candidates") or []
    if not isinstance(a, int) or not (0 <= a < len(cands)) or cands[a].get("id") != SLOT_ID:
        return None
    return sum(1 for c in cands[:a] if c.get("id") == SLOT_ID)


# D7 의 자리는 "S4 또는 S5" 라 둘 중 하나에 도달하면 판정 가능. D5 는 왕복이라 S7·S8 둘 다 필요
ANY_OF = {"D7"}


def reached(defect, steps):
    screens = {s["screen"] for s in steps}
    wanted = SCREENS.get(defect, [])
    if defect in ANY_OF:
        return any(x in screens for x in wanted)
    return all(x in screens for x in wanted)


# ---------- 술어 (런 단위) ----------

def d1(steps):
    """S3 에서 무반응 클릭 2회 이상."""
    return sum(1 for k, s in enumerate(steps) if s["screen"] == S3 and no_response_click(steps, k)) >= 2


def d2(steps):
    """S4 에서 뒤로 행동 직후 S3 도달, 그 스텝의 raw_state.selected 가 빈 값. 1회 이상."""
    for k in range(len(steps) - 1):
        if steps[k]["screen"] == S4 and _is_back(steps[k]) and steps[k + 1]["screen"] == S3 \
                and _selected(steps[k + 1]) == []:
            return True
    return False


def d3(steps):
    """S5 에서 비활성 진행 버튼을 고른 행동 1회 이상, 또는 S5 연속 체류 4스텝 이상."""
    for s in steps:
        c = _chosen(s)
        if s["screen"] == S5 and c is not None and c.get("id") == PROGRESS_ID_S5 and c.get("enabled") is False:
            return True
    run = 0
    for s in steps:
        run = run + 1 if s["screen"] == S5 else 0
        if run >= 4:
            return True
    return False


def d5(steps):
    """T3 에서 S7↔S8 왕복 2회 이상."""
    return round_trips(visits(steps), S7, S8) >= 2


def d6(steps, completion_screen=S7):
    """T1 에서 S6 을 통과해 예약이 확정된 뒤, 같은 런에서 취소 또는 변경 어포던스를 고른 행동 1회 이상."""
    confirmed_at = None
    for k in range(len(steps) - 1):
        if steps[k]["screen"] == S6 and steps[k + 1]["screen"] == completion_screen:
            confirmed_at = k
            break
    if confirmed_at is None:
        return False
    for s in steps[confirmed_at + 1:]:
        c = _chosen(s)
        if c is not None and c.get("id") in CANCEL_CHANGE_IDS:
            return True
    return False


def d7(steps):
    """S4 또는 S5 에서 같은 후보 id 를 연속 2회 이상 고르고 그 전부가 무반응 클릭."""
    k = 0
    while k < len(steps):
        c = _chosen(steps[k])
        if steps[k]["screen"] not in (S4, S5) or c is None:
            k += 1
            continue
        j = k
        while j < len(steps) and steps[j]["screen"] == steps[k]["screen"] \
                and _chosen(steps[j]) is not None and _chosen(steps[j]).get("id") == c.get("id"):
            j += 1
        # 같은 id 를 연속으로 고른 구간 안에서, 무반응 클릭이 연속 2회 이상이면 발화.
        # 구간의 마지막 클릭은 다음 스텝이 없으면 판정할 수 없으므로 세지 않는다
        streak = 0
        for i in range(k, j):
            streak = streak + 1 if no_response_click(steps, i) else 0
            if streak >= 2:
                return True
        k = j
    return False


def _slot_key(steps, k):
    """고른 슬롯의 정체 = 그 행동 다음 스텝의 selected 에 든 슬롯 값 (부기 2 6항). 다음 스텝이 없거나 슬롯 선택이 없으면 None."""
    if k + 1 >= len(steps):
        return None
    key = tuple(sorted(x for x in _selected(steps[k + 1]) if x.startswith(SLOT_ID + "=")))
    return key or None


def d8(steps):
    """S6 도달 후 S4 로 되돌아가 직전과 다른 슬롯 후보를 고른 행동 1회 이상.

    슬롯 후보를 골랐는가는 _slot_ordinal 유무로, 다른 슬롯인가는 selected 값으로 가린다 (D9 와 같은 방식).
    부기 2 6항 이행 (이행 기록 1, 2026-09-25): 이전 구현은 후보 순번을 비교해 목록이 스크롤되면 같은 슬롯을 다른 슬롯으로 셌다.
    """
    reached_s6 = False
    previous_slot = None
    for k, s in enumerate(steps):
        if s["screen"] == S6:
            reached_s6 = True
        if _slot_ordinal(s) is None:
            continue
        key = _slot_key(steps, k)
        if key is None:
            continue
        if reached_s6 and s["screen"] == S4 and previous_slot is not None and key != previous_slot:
            return True
        previous_slot = key
    return False


def d9(steps):
    """한 번의 S4 체류 안에서 슬롯 후보를 2회 이상 고름 (무반응이 아닌 것만)."""
    k = 0
    while k < len(steps):
        if steps[k]["screen"] != S4:
            k += 1
            continue
        j = k
        picks = 0
        while j < len(steps) and steps[j]["screen"] == S4:
            if _slot_ordinal(steps[j]) is not None and not no_response_click(steps, j) and j + 1 < len(steps):
                picks += 1
            j += 1
        if picks >= 2:
            return True
        k = j
    return False


PREDICATES = {"D1": d1, "D2": d2, "D3": d3, "D5": d5, "D6": d6, "D7": d7, "D8": d8, "D9": d9}


# ---------- D4 (배치 단위, 03 2.2) ----------

def d4_batch(runs):
    """어떤 화면 X 에서 source=app 뒤로의 도착 화면 집합과 source=os 뒤로의 도착 화면 집합이 서로 다른 X 가 1개 이상.

    한쪽 경로가 관측되지 않은 X 는 비교하지 않는다 (빈 집합과의 비교는 두 경로의 대조가 아니다).
    """
    arrivals = {}
    for steps in runs:
        for k in range(len(steps) - 1):
            if _is_back(steps[k]):
                src = steps[k].get("source") or _chosen(steps[k]).get("source")
                arrivals.setdefault(steps[k]["screen"], {"app": set(), "os": set()})[src].add(steps[k + 1]["screen"])
    detail = {x: {"app": sorted(v["app"]), "os": sorted(v["os"])} for x, v in arrivals.items()}
    fired = any(v["app"] and v["os"] and v["app"] != v["os"] for v in arrivals.values())
    return fired, detail


def d4_status(runs):
    """부기 1 2.3 · 부기 2 7항: 두 경로가 모두 관측된 화면이 하나도 없으면 D4 는 그 배치에서 판정 불가.

    술어(d4_batch)는 그대로 쓰고, 비교 가능한 화면이 있는지만 따로 센다. ("발화"|"미발화"|"판정 불가", detail, 비교 가능 화면)
    """
    fired, detail = d4_batch(runs)
    comparable = sorted(x for x, v in detail.items() if v["app"] and v["os"])
    if not comparable:
        return "판정 불가", detail, comparable
    return ("발화" if fired else "미발화"), detail, comparable
