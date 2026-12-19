"""배치 검증 — 완료 조건 1(후보 완전성), 4(스키마), 6(진입·이탈 짝).

    python3 -m harness.validate runs/<batch>
"""
import csv
import json
import sys
from collections import defaultdict
from pathlib import Path

from harness.logs import (ADDED_TRACE_KEYS, BOUNDARY_FILE, FIRST_APP_TRACE_KEYS, POST_DRIVER_FILE, POST_TRACE_FILE,
                          SUMMARY_FILE)
from harness.research_session import MANIFEST_NAME

ACTIVITIES = ["HomeActivity", "HospitalListActivity", "DateSelectActivity", "TimeSelectActivity",
              "SymptomInputActivity", "ConfirmActivity", "MyReservationsActivity", "ReservationDetailActivity"]


def check_enter_exit_pairs(rows):
    """SCREEN_ENTER/SCREEN_EXIT 가 짝을 이루는지 (사전고정 01 1.4).

    규칙 셋. 진입은 열린 화면이 없을 때만(진입 중복 금지, 첫 앱 별빛 모달의 형태),
    이탈은 열린 화면과 같아야 하며, 대화상자(A/D) 진입 직전에 이탈한 화면은 그 부모 A 여야 한다.
    대화상자에서 나온 뒤 어디로 가는지는 묻지 않는다 — 확정으로 부모까지 닫히면 다른 화면이 온다.
    """
    problems = []
    open_screen = None
    last_exited = None
    for i, r in enumerate(rows):
        kind, screen = r["action_type"], r["screen"]
        if kind == "SCREEN_ENTER":
            if open_screen is not None:
                problems.append(f"{i}: {open_screen} 이탈 없이 {screen} 진입 (진입 중복)")
            if "/" in screen and last_exited != screen.split("/")[0]:
                problems.append(f"{i}: 대화상자 {screen} 진입 직전에 이탈한 화면이 {last_exited} (부모가 아님)")
            open_screen = screen
        elif kind == "SCREEN_EXIT":
            if open_screen != screen:
                problems.append(f"{i}: 열린 화면은 {open_screen} 인데 {screen} 이탈")
            last_exited = screen
            open_screen = None
    return problems


def check_candidates_complete(candidates):
    """앱 후보는 id·레이블·화면 위치가 전부 있어야 에이전트에게 보인다 (스파이크 판정 기준과 같다)."""
    problems = []
    for c in candidates:
        if c.get("source") != "app":
            continue
        if not c.get("id") or not (c.get("label") or "").strip() or not c.get("bounds"):
            problems.append(f"{c.get('id')!r} label={c.get('label')!r} bounds={c.get('bounds')}")
    return problems


def validate_batch(batch_dir):
    batch = Path(batch_dir)
    report = {"traces": 0, "steps": 0, "schema_problems": [], "candidate_problems": [],
              "pair_problems": [], "screens": set(), "dialogs": set(), "os_actions": 0}
    for trace in sorted(batch.glob("traces/*/trace.jsonl")):
        report["traces"] += 1
        for line in open(trace, encoding="utf-8"):
            if not line.strip():
                continue
            rec = json.loads(line)
            report["steps"] += 1
            missing = [k for k in FIRST_APP_TRACE_KEYS + ADDED_TRACE_KEYS if k not in rec]
            if missing:
                report["schema_problems"].append(f"{trace.parent.name} step {rec.get('step')}: 키 없음 {missing}")
            for p in check_candidates_complete(rec.get("raw_state", {}).get("candidates", [])):
                report["candidate_problems"].append(f"{trace.parent.name} step {rec.get('step')} {rec.get('screen')}: {p}")
            screen = rec.get("screen") or "?"
            (report["dialogs"] if "/" in screen else report["screens"]).add(screen)
            if rec.get("source") == "os":
                report["os_actions"] += 1
    by_session = defaultdict(list)
    with open(batch / "driver_log.csv", encoding="utf-8") as f:
        for r in csv.DictReader(f):
            if r["action_type"] in ("SCREEN_ENTER", "SCREEN_EXIT"):
                by_session[r["session_id"]].append(r)
    for sid, rows in by_session.items():
        for p in check_enter_exit_pairs(rows):
            report["pair_problems"].append(f"{sid[:8]} {p}")
    report.update(check_observation_files(batch))
    return report


POST_KEYS = ["global_step", "post_step", "phase"]


def check_observation_files(batch):
    """부기 2 2항의 새 파일: 요약과 관찰 기록 수, 완료 경계, 관찰 레코드 키, 관찰 driver 짝. manifest 유무도 센다."""
    out = {"post_problems": [], "post_steps": 0, "manifest_missing": []}
    for d in sorted(batch.glob("traces/*")):
        if not (d / "trace.jsonl").exists():
            continue
        if not (d / MANIFEST_NAME).exists():
            out["manifest_missing"].append(d.name)
        summary_path = d / SUMMARY_FILE
        if not summary_path.exists():
            continue
        summary = json.loads(summary_path.read_text(encoding="utf-8"))
        if summary.get("completion_step") is not None and not (d / BOUNDARY_FILE).exists():
            out["post_problems"].append(f"{d.name}: 완료 경계 없음")
        post_path = d / POST_TRACE_FILE
        post = [json.loads(x) for x in open(post_path, encoding="utf-8") if x.strip()] if post_path.exists() else []
        out["post_steps"] += len(post)
        if len(post) != summary.get("post_steps", 0):
            out["post_problems"].append(f"{d.name}: 관찰 {len(post)}스텝 ≠ 요약 {summary.get('post_steps')}")
        for rec in post:
            missing = [k for k in FIRST_APP_TRACE_KEYS + ADDED_TRACE_KEYS + POST_KEYS if k not in rec]
            if missing:
                out["post_problems"].append(f"{d.name} post {rec.get('post_step')}: 키 없음 {missing}")
    post_driver = batch / POST_DRIVER_FILE
    if post_driver.exists():
        by_session = defaultdict(list)
        with open(post_driver, encoding="utf-8") as f:
            for r in csv.DictReader(f):
                if r["action_type"] in ("SCREEN_ENTER", "SCREEN_EXIT"):
                    by_session[r["session_id"]].append(r)
        for sid, rows in by_session.items():
            for p in check_enter_exit_pairs(rows):
                out["post_problems"].append(f"관찰 driver {sid[:8]} {p}")
    return out


def main():
    batch = sys.argv[1]
    r = validate_batch(batch)
    ok = True
    print(f"traces={r['traces']} steps={r['steps']} os_actions={r['os_actions']}")
    covered = [a for a in ACTIVITIES if a in r["screens"]]
    print(f"[조건1] 8화면 중 관측된 화면 {len(covered)}/8: {covered}; 대화상자 {sorted(r['dialogs'])}")
    ok &= len(covered) == 8
    print(f"[조건1] 후보 완전성 문제 {len(r['candidate_problems'])}건", r["candidate_problems"][:5])
    ok &= not r["candidate_problems"]
    print(f"[조건4] 스키마 문제 {len(r['schema_problems'])}건", r["schema_problems"][:5])
    ok &= not r["schema_problems"]
    print(f"[조건6] 진입·이탈 짝 문제 {len(r['pair_problems'])}건", r["pair_problems"][:5])
    ok &= not r["pair_problems"]
    print(f"[부기2 2항] 관찰 구간 {r['post_steps']}스텝, 문제 {len(r['post_problems'])}건", r["post_problems"][:5])
    ok &= not r["post_problems"]
    print(f"[인계 v3 2.4] session_manifest 없는 런 {len(r['manifest_missing'])}개 (옛 로그면 검증용으로만 쓴다)",
          r["manifest_missing"][:5])
    print("VALIDATE:", "PASS" if ok else "FAIL")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
