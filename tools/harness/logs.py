"""로그 형식 — 첫 앱 하네스(runner.py)의 상위집합.

첫 앱 trace.jsonl 의 열여섯 키를 이름·형식 그대로 유지하고, 두 번째 앱에만 필요한
`source`(행동 출처 app/os)와 `raw_state`(사전고정 01 1.3 원자료)를 더한다.
runs_index.csv 열은 첫 앱 INDEX_COLS 그대로.
"""
import csv
import hashlib
import json
from pathlib import Path

# 첫 앱 trace.jsonl 실제 키 (출품용 논문/데이터/04_실행로그/main_v3_repl 에서 확인)
FIRST_APP_TRACE_KEYS = ["run_id", "step", "screen", "modal", "actions", "thought", "action", "raw",
                        "model", "in", "out", "cache_write", "cache_read", "finish_reason", "thoughts", "ts"]
ADDED_TRACE_KEYS = ["source", "raw_state", "policy_done"]
INDEX_COLS = ["run_id", "group", "scenario", "result", "steps", "model", "temperature",
              "prompt_version", "usage_in", "usage_out", "usage_cache_write", "usage_cache_read"]
DRIVER_COLS = ["timestamp", "session_id", "group", "screen", "action_type", "action_detail"]
ASSIGNMENT_COLS = ["arm", "run_no", "scenario", "task_variant", "task_hash", "run_id", "rng_seed"]
# 부기 2 2항: T1 완료 후 관찰 구간은 별도 파일. 기존 driver_log 열에 스텝 번호와 phase 를 더한다
POST_DRIVER_COLS = DRIVER_COLS + ["run_id", "global_step", "post_step", "phase"]
POST_TRACE_FILE = "post_complete_trace.jsonl"
BOUNDARY_FILE = "completion_boundary.json"
SUMMARY_FILE = "run_summary_v2.json"
EVIDENCE_FILE = "completion_evidence.jsonl"
POST_DRIVER_FILE = "post_complete_driver_log.csv"


def action_line(index, candidate):
    """첫 앱 build_action_list 와 같은 형식: "n. [type] 레이블"."""
    return f"{index}. [{candidate['type']}] {candidate['label']}"


def action_lines(candidates):
    return [action_line(i, c) for i, c in enumerate(candidates)]


def trace_record(run_id, step, obs, candidates, thought, action, raw, model, usage, ts,
                 finish_reason=None, thoughts=0, policy_done=False):
    """candidates 는 모델이 본 목록(actions 열의 근거), obs["candidates"] 는 기기 노드 원자료(raw_state 로 간다)."""
    source = None
    if isinstance(action, int) and 0 <= action < len(candidates):
        source = candidates[action].get("source")
    raw_state = dict(obs.get("raw_state") or {})
    # candidates 는 actions[] 와 같은 번호를 쓴다 (03 2.3: action 과 raw_state.candidates[].id/enabled 로 판정).
    # 기기 노드 원자료(입력란 노드 포함)는 tree_candidates 에 그대로 둔다
    raw_state["candidates"] = [
        {k: c.get(k) for k in ("id", "source", "type", "label", "bounds", "enabled", "op", "device_index")}
        for c in candidates
    ]
    raw_state["tree_candidates"] = [
        {k: c.get(k) for k in ("id", "source", "type", "label", "bounds", "enabled", "op")}
        for c in (obs.get("candidates") or [])
    ]
    return {
        "run_id": run_id, "step": step, "screen": obs.get("screen"), "modal": bool(obs.get("modal")),
        "actions": action_lines(candidates), "thought": thought,
        "action": None if policy_done else action, "raw": raw,
        "model": model, "in": usage.get("in", 0), "out": usage.get("out", 0),
        "cache_write": usage.get("cache_write", 0), "cache_read": usage.get("cache_read", 0),
        "finish_reason": finish_reason, "thoughts": thoughts, "ts": ts,
        "source": source, "raw_state": raw_state,
        # 결정 2: 정책의 완료 선언. 완주 판정에는 쓰지 않는다 (화면 전이 기준과의 불일치 자체가 관측 대상)
        "policy_done": bool(policy_done),
    }


def boundary_record(run_id, step, obs, candidates, ts, rule):
    """최초 완료 관측 (부기 2 2항). 정책 응답·체류 스텝이 아니므로 action=null. 03 2.3 의 허용 필드만 담는다."""
    return {
        "run_id": run_id, "step": step, "phase": "completion_boundary",
        "screen": obs.get("screen"), "modal": bool(obs.get("modal")),
        "action": None, "source": None, "policy_done": False,
        "raw_state": {"selected": list((obs.get("raw_state") or {}).get("selected") or []),
                      "candidates": [{"id": c.get("id"), "enabled": c.get("enabled")} for c in candidates]},
        "ts": ts, "rule": rule,
    }


def task_hash(text):
    return hashlib.sha1(text.encode("utf-8")).hexdigest()[:12]


class BatchWriter:
    """runs/<batch>/ 아래에 첫 앱과 같은 파일 넷을 쓴다."""

    def __init__(self, batch_dir):
        self.dir = Path(batch_dir)
        self.dir.mkdir(parents=True, exist_ok=True)
        (self.dir / "traces").mkdir(exist_ok=True)
        self.index_path = self.dir / "runs_index.csv"
        self.driver_path = self.dir / "driver_log.csv"
        self.assignment_path = self.dir / "assignment.csv"
        for path, cols in ((self.index_path, INDEX_COLS), (self.driver_path, DRIVER_COLS),
                           (self.assignment_path, ASSIGNMENT_COLS)):
            if not path.exists():
                with open(path, "w", newline="", encoding="utf-8") as f:
                    csv.writer(f).writerow(cols)

    def trace_file(self, run_id):
        d = self.dir / "traces" / run_id
        d.mkdir(parents=True, exist_ok=True)
        return open(d / "trace.jsonl", "w", encoding="utf-8")

    def trace_dir(self, run_id):
        return self.dir / "traces" / run_id

    def driver(self, timestamp, session_id, group, screen, action_type, detail=""):
        with open(self.driver_path, "a", newline="", encoding="utf-8") as f:
            csv.writer(f).writerow([timestamp, session_id, group, screen, action_type, detail])

    def index(self, meta):
        with open(self.index_path, "a", newline="", encoding="utf-8") as f:
            csv.writer(f).writerow([meta[k] for k in INDEX_COLS])

    def assignment(self, row):
        with open(self.assignment_path, "a", newline="", encoding="utf-8") as f:
            csv.writer(f).writerow([row[k] for k in ASSIGNMENT_COLS])

    def completed_run_ids(self):
        with open(self.index_path, encoding="utf-8") as f:
            return {r["run_id"] for r in csv.DictReader(f)}

    # ---- 부기 2 2·3항: 관찰 구간·완료 경계·요약·DB 증거. 기존 네 파일과 섞지 않는다 ----

    def post_driver(self, timestamp, session_id, group, screen, action_type, detail, run_id, global_step, post_step):
        path = self.dir / POST_DRIVER_FILE
        new = not path.exists()
        with open(path, "a", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            if new:
                w.writerow(POST_DRIVER_COLS)
            w.writerow([timestamp, session_id, group, screen, action_type, detail, run_id, global_step, post_step,
                        "post_complete"])

    def write_run_json(self, run_id, name, obj):
        (self.trace_dir(run_id) / name).write_text(json.dumps(obj, ensure_ascii=False, indent=1), encoding="utf-8")

    def append_run_jsonl(self, run_id, name, obj):
        with open(self.trace_dir(run_id) / name, "a", encoding="utf-8") as f:
            f.write(dump_json_line(obj))


def dump_json_line(rec):
    return json.dumps(rec, ensure_ascii=False) + "\n"
