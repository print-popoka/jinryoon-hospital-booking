"""검출 집계 — 사전고정 03 4·5절, 부기 1, 부기 2 4·7항.

    python3 -m harness.detect --before runs/<batch> [--base runs/<batch>] [--json out.json] [--validation]

런마다 결함별 검출 / 미검출 / 판정 불가 / 해당 없음, 배치마다 재현율·오탐률·판정 불가 수·겹침 쌍·
policy_done 불일치 비율. D4 는 배치 단위 (03 2.2). 데모 런 결과로 술어를 고치지 않는다.

부기 2 로 바뀐 것
    4항  runs_index 의 group 을 보존하고 assignment.arm 과 대조한 뒤 군별로 거른다. 같은 혼합 경로를 --before 와
         --base 에 함께 줘도 섞이지 않는다. 누락·충돌·중복·미지 군은 오류. 폴더명·run_id 로 군을 추측하지 않는다.
         정식 집계는 session_manifest 의 research·RESEARCH·군별 마스크 검증을 통과한 런만 받는다(인계 v3 2.4).
         --validation 은 목적 정보 없는 옛 로그를 검증용으로만 읽는다. demo 는 어느 쪽에도 넣지 않는다.
    2항  D6 만 주과업 + 완료 경계 + 관찰 구간을 읽는다. 나머지 술어와 도달은 주과업만.
    7항  비교 가능한 화면이 없는 D4, 도달 런이 없는 결함은 판정 불가로 따로 세고 재현율·오탐률 분모에서 뺀다.
         분모 0 은 계산 불가다. 9 고정 분모로 출력하지 않는다.
"""
import argparse
import csv
import json
import sys
from collections import Counter
from itertools import combinations
from pathlib import Path

from harness.detection import PREDICATES, TASKS, d4_status, reached
from harness.completion import RULE, R2_RULE
from harness.logs import BOUNDARY_FILE, POST_TRACE_FILE, SUMMARY_FILE
from harness.research_session import GROUP_DEFECTS_ON, contract_problem, load_manifest

DEFECTS = ["D1", "D2", "D3", "D4", "D5", "D6", "D7", "D8", "D9"]
NA = "판정 불가"


class BatchContractError(Exception):
    """배치를 집계할 수 없다. 조용히 건너뛰지 않고 명시 오류로 중지한다."""


def _rows(path):
    if not path.exists():
        raise BatchContractError(f"{path.name} 없음: {path}")
    with open(path, encoding="utf-8") as f:
        return list(csv.DictReader(f))


def _jsonl(path):
    return [json.loads(line) for line in open(path, encoding="utf-8") if line.strip()]


def _checked_index(batch):
    """runs_index 와 assignment 를 대조한다. {run_id: runs_index 행}."""
    index = {}
    for r in _rows(batch / "runs_index.csv"):
        rid = r.get("run_id") or ""
        if not rid:
            raise BatchContractError("runs_index 에 run_id 없는 행")
        if rid in index:
            raise BatchContractError(f"runs_index run_id 중복: {rid}")
        group = (r.get("group") or "").strip()
        if not group:
            raise BatchContractError(f"{rid}: 군(group) 누락")
        if group not in GROUP_DEFECTS_ON:
            raise BatchContractError(f"{rid}: 미지 군 {group!r}")
        index[rid] = r
    arms = {}
    for a in _rows(batch / "assignment.csv"):
        rid = a.get("run_id") or ""
        if rid in arms:
            raise BatchContractError(f"assignment run_id 중복: {rid}")
        arms[rid] = (a.get("arm") or "").strip()
    for rid, r in index.items():
        if rid not in arms:
            raise BatchContractError(f"{rid}: assignment 누락")
        if arms[rid] != r["group"]:
            raise BatchContractError(f"{rid}: 군 충돌 — runs_index {r['group']} / assignment {arms[rid]}")
    return index


def _observation(trace_dir, run_id, summary, official):
    """D6 입력에 붙일 완료 경계 + 관찰 구간. 요약과 파일이 어긋나면 오류 (관찰 누락을 미발화로 숨기지 않는다)."""
    if summary is None:
        if official:
            raise BatchContractError(f"{run_id}: {SUMMARY_FILE} 없음")
        return []                                           # 옛 로그: 관찰 구간이 없던 시절
    out = []
    if summary.get("completion_step") is not None:
        boundary = trace_dir / BOUNDARY_FILE
        if not boundary.exists():
            raise BatchContractError(f"{run_id}: 완료 경계 기록 누락")
        out.append(json.loads(boundary.read_text(encoding="utf-8")))
    n = summary.get("post_steps", 0)
    path = trace_dir / POST_TRACE_FILE
    post = _jsonl(path) if path.exists() else []
    if len(post) != n:
        raise BatchContractError(f"{run_id}: 관찰 기록 누락 — 요약 {n}스텝, 파일 {len(post)}스텝")
    return out + post


def load_batch(batch_dir, arm, official=True):
    """arm 군의 런만. 배치 전체의 계약을 먼저 검사하므로 다른 군의 계약 위반도 오류다."""
    batch = Path(batch_dir)
    if arm not in GROUP_DEFECTS_ON:
        raise BatchContractError(f"미지 군 {arm!r}")
    index = _checked_index(batch)
    runs = []
    for rid in sorted(index):
        row = index[rid]
        trace_dir = batch / "traces" / rid
        manifest = load_manifest(trace_dir)
        problem = contract_problem(manifest, row["group"], official)
        if problem is None and manifest is not None and manifest.get("run_id") != rid:
            problem = f"manifest run_id {manifest.get('run_id')} 불일치"
        if problem:
            raise BatchContractError(f"{rid}: {problem}")
        if row["group"] != arm:
            continue
        trace = trace_dir / "trace.jsonl"
        if not trace.exists():
            raise BatchContractError(f"{rid}: trace.jsonl 없음")
        steps = _jsonl(trace)
        summary_path = trace_dir / SUMMARY_FILE
        summary = json.loads(summary_path.read_text(encoding="utf-8")) if summary_path.exists() else None
        runs.append({"run_id": rid, "group": row["group"], "task": row["scenario"], "result": row["result"],
                     "steps": steps, "d6_steps": steps + _observation(trace_dir, rid, summary, official),
                     "summary": summary, "manifest": manifest})
    return runs


def _unobserved(run):
    """완료된 본실험 T1 인데 완료 후 관찰 정책 응답이 한 번도 없었다. 1스텝 이상 봤으면 본 만큼으로 판정한다."""
    s = run.get("summary")
    return bool(s) and s.get("completion_step") is not None and s.get("post_end") != "해당없음" \
        and s.get("post_steps", 0) == 0


def completion_rule_of(run):
    manifest_rule = ((run.get("manifest") or {}).get("rules") or {}).get("completion")
    summary_rule = (run.get("summary") or {}).get("completion_rule")
    if manifest_rule and summary_rule and manifest_rule != summary_rule:
        raise BatchContractError(f"{run.get('run_id')}: 완료 규칙 기록 충돌")
    rule = manifest_rule or summary_rule or RULE
    if rule not in (RULE, R2_RULE):
        raise BatchContractError(f"미지 완료 규칙: {rule}")
    return rule


def ensure_single_protocol(runs):
    rules = {completion_rule_of(run) for run in runs}
    if len(rules) > 1:
        raise BatchContractError("R0/R1과 R2 기록을 한 결과로 합칠 수 없습니다")
    return next(iter(rules), None)


def judge_run(run):
    """결함별 상태. 03 4.3: 검출 / 미검출(도달했으나 미발화) / 판정 불가(미도달). 과업 밖이면 해당 없음."""
    out = {}
    for d in DEFECTS:
        if d == "D4":
            out[d] = "배치"
            continue
        if run["task"] not in TASKS[d]:
            out[d] = "해당 없음"
            continue
        steps = run.get("d6_steps", run["steps"]) if d == "D6" else run["steps"]
        rule = completion_rule_of(run)
        fired = (PREDICATES[d](steps, completion_screen="BookingCompleteActivity")
                 if d == "D6" and rule == R2_RULE else PREDICATES[d](steps))
        if fired:
            out[d] = "검출"
        elif d == "D6" and _unobserved(run):
            # 완료는 했으나 관찰 정책 응답이 0스텝(c=40 한도 0, 첫 관찰 덤프 실패): 잰 적이 없다 (부기 2 7항 원칙)
            out[d] = f"{NA}(관찰 0스텝: {run['summary']['post_end']})"
        elif reached(d, run["steps"]):
            out[d] = "미검출"
        else:
            out[d] = f"{NA}({run['result']})"
    return out


def rate(per_defect):
    """발화 수 / 판정 가능한 결함 수. 판정 불가는 분모에서 빼고 목록으로 낸다. 분모 0 이면 value None (계산 불가)."""
    excluded = [d for d, v in per_defect.items() if v["status"] == NA]
    numerator = sum(1 for v in per_defect.values() if v["status"] == "발화")
    denominator = len(per_defect) - len(excluded)
    return {"numerator": numerator, "denominator": denominator, "excluded": excluded,
            "value": (numerator / denominator) if denominator else None}


def aggregate(runs):
    ensure_single_protocol(runs)
    per_run = {r["run_id"]: judge_run(r) for r in runs}
    d4_state, d4_detail, comparable = d4_status([r["steps"] for r in runs])
    per_defect = {}
    for d in DEFECTS:
        if d == "D4":
            per_defect[d] = {"batch": d4_state == "발화", "status": d4_state, "detail": d4_detail,
                             "comparable_screens": comparable}
            continue
        statuses = [per_run[r["run_id"]][d] for r in runs]
        reached_n = sum(1 for s in statuses if s in ("검출", "미검출"))
        detected_n = sum(1 for s in statuses if s == "검출")
        status = "발화" if detected_n else ("미발화" if reached_n else NA)
        per_defect[d] = {"reached": reached_n, "detected": detected_n,
                         "rate": (detected_n / reached_n) if reached_n else None,
                         "undeterminable": sum(1 for s in statuses if s.startswith(NA)),
                         "not_applicable": sum(1 for s in statuses if s == "해당 없음"),
                         "fired": detected_n > 0, "status": status}
    fired = [d for d in DEFECTS if per_defect[d]["status"] == "발화"]
    pairs = Counter()
    for r in runs:
        hits = [d for d in DEFECTS if d != "D4" and per_run[r["run_id"]][d] == "검출"]
        for a, b in combinations(hits, 2):
            pairs[f"{a}+{b}"] += 1
    mismatch = [r["run_id"] for r in runs
                if any(s.get("policy_done") for s in r["steps"]) and r["result"] != "완료"]
    return {"runs": per_run, "defects": per_defect, "fired": fired, "rate": rate(per_defect),
            "overlap_pairs": dict(pairs),
            "policy_done_mismatch": {"runs": mismatch, "ratio": (len(mismatch) / len(runs)) if runs else None},
            "n_runs": len(runs)}


def print_table(name, runs, agg):
    print(f"=== {name}: {agg['n_runs']}런 ===")
    print(f"{'run':22s} {'task':4s} {'result':8s} " + " ".join(f"{d:>14s}" for d in DEFECTS))
    for r in runs:
        row = agg["runs"][r["run_id"]]
        print(f"{r['run_id']:22s} {r['task']:4s} {r['result']:8s} " + " ".join(f"{row[d][:14]:>14s}" for d in DEFECTS))
    for d in DEFECTS:
        v = agg["defects"][d]
        if d == "D4":
            print(f"  D4 (배치): {v['status']}  비교 가능 화면 {v['comparable_screens']}  {v['detail']}")
        else:
            rate_d = "-" if v["rate"] is None else f"{v['rate']:.2f}"
            print(f"  {d}: {v['status']}  도달 {v['reached']} 검출 {v['detected']} 검출률 {rate_d} "
                  f"판정불가 {v['undeterminable']} 해당없음 {v['not_applicable']}")
    print(f"  발화한 술어: {agg['fired']}  겹침 쌍: {agg['overlap_pairs']}")
    print(f"  policy_done 인데 화면 기준 미완주: {agg['policy_done_mismatch']['runs']} "
          f"(비율 {agg['policy_done_mismatch']['ratio']})")


def rate_line(label, r):
    head = f"  {label} = 발화 {r['numerator']} / 판정 가능 결함 {r['denominator']}"
    value = "계산 불가 (판정 가능 결함 0)" if r["value"] is None else f"{r['value']:.2f}"
    return f"{head} = {value}  (판정 불가 제외 {len(r['excluded'])}: {r['excluded']})"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--before")
    ap.add_argument("--base")
    ap.add_argument("--json")
    ap.add_argument("--validation", action="store_true",
                    help="목적 정보 없는 옛 로그·검증 런을 검증용으로만 집계한다 (정식 재현율·오탐률이 아니다)")
    args = ap.parse_args()
    official = not args.validation
    kind = "정식" if official else "검증용(비정식 — 정식 재현율·오탐률이 아니다)"
    out = {"official": official}
    compared_runs = []
    try:
        for arm, path, label in (("BEFORE", args.before, "재현율"), ("BASE", args.base, "오탐률")):
            if not path:
                continue
            runs = load_batch(path, arm, official)
            compared_runs.extend(runs)
            ensure_single_protocol(compared_runs)
            agg = aggregate(runs)
            print_table(f"{arm} [{kind}] {path}", runs, agg)
            print(rate_line(label, agg["rate"]))
            out[arm.lower()] = agg
    except BatchContractError as e:
        print(f"집계 중지: {e}")
        sys.exit(2)
    if args.json:
        Path(args.json).write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")


if __name__ == "__main__":
    main()
