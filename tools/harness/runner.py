"""하네스 실행 루프 — 첫 앱 runner.run_agent_once 와 같은 구조.

매 스텝: 스크린샷 + 행동 목록 → 정책 결정 → trace 기록 → 주입 → driver_log 기록.
모델(정책)에게 주는 것은 스크린샷과 행동 목록뿐이다. 노드 트리는 후보를 만드는 데만 쓴다.

부기 2 (사전고정/03_부기2_실행전보완.md) 로 더한 것
    2항  본실험 T1 에만 완료 후 관찰 창. 관찰 정책 응답은 c+1 부터 최대 min(5, 40-c) 회, 별도 파일에 남긴다
    3항  T3 완주 = 취소창→S7 전이 + 실행 전에 특정한 같은 예약 ID 의 ACTIVE→CANCELLED (읽기 전용 조회)
    5항  T2·T3 준비(seed)는 후보 id·구조로 고르고 읽기 전용 조회로 ACTIVE 1건을 확인한다
    인계 v3 2.4  런마다 session_manifest.json (목적·모드·군·빌드 정체성)

    python3 -m harness.runner --task T1 --group BASE --batch hb_scripted --run-id base_T1_01 [--clear-app] [--no-install]
"""
import argparse
import json
import re
import sys
import time
import uuid
from datetime import date, datetime, timezone
from pathlib import Path

from harness.actions import build_candidates
from harness.completion import RULE, R2_RULE, is_complete
from harness.device import APP, HARNESS, ROOT, Harness
from harness.logs import (BOUNDARY_FILE, EVIDENCE_FILE, POST_TRACE_FILE, SUMMARY_FILE, BatchWriter, action_lines,
                          boundary_record, dump_json_line, task_hash, trace_record)
from harness.policies import LLM_MODEL, LLM_TEMPERATURE, PROMPT_VERSION as LLM_PROMPT_VERSION, Llm, Probe, Scripted, \
    Seed, seed_target
from harness.research_session import (MANIFEST_NAME, SessionContractError, app_identity, build_manifest,
                                      device_conditions, expected_mask, export_review, harness_identity,
                                      read_demo_confirmed,
                                      verify_research_ready, verify_resolved, wait_resolved, write_session)
from harness.reservation_state import PrepFailure, ReservationDb, T3CompletionCheck, select_t3_target
from harness.shadow_bridge import ShadowBridge

MAX_STEPS = 40          # 첫 앱과 같은 사전 고정 상한
TEMPERATURE = 0.0
PROMPT_VERSION = "scripted"
MODEL = "scripted"
RNG_SEED = 20260712          # 첫 앱과 같은 배정 시드 (부기 5 이행 기록 1). 본실행 배정표는 verification/r2/main_plan.py
PHASE_MAIN = "main"     # 본실험. 정책 클래스 이름으로 seed 를 추측하지 않고 phase 를 명시한다 (인계 v3 2.2)
PHASE_SEED = "seed"
POST_COMPLETE_STEPS = 5          # 부기 2 2항
OBSERVED_TASKS = {"T1"}          # D6 의 과업
SEED_MAX_ACTIONS = 30            # 준비 행동 한도. 본실험 40 스텝과 무관하다
SHADOW_QUEUE_SIZE = 64           # B 전달 큐 (인계 v3 4절: 유한 크기, 넘치면 오류로 남긴다)
SHADOW_FLUSH_TIMEOUT = 10.0      # B 정리 제한 시간(초). 완료 스텝·관찰 창·수행 시간에 넣지 않고 따로 적는다
ASSET = ROOT / "app/src/main/assets/hospitals.json"
TASK_TEXT = {
    "T1": "내과 진료를 예약한다",
    "T2": "예약한 시간을 바꾼다",
    "T3": "예약을 취소한다",
    "PROBE": "네 가지 주입 확인 (과업 아님)",
}
# 과제 카드 본문 — 모델에게 주는 {scenario_text}. 첫 앱처럼 힌트 없이 과제만 적는다
TASK_CARDS = {
    "T1": "내과 진료를 예약하세요. 병원과 날짜, 시각은 형편에 맞게 고르면 됩니다. 증상은 '통증'을 고르고, 추가 내용에는 '기침과 목 아픔'을 적으세요.",
    "T2": "예약해 둔 진료의 시각을 지금과 다른 시각으로 바꾸세요.",
    # T3 는 부기 6(2026-09-28): 파일럿에서 S8 에 가지 않아 D5 자리에 도달하지 못해 상세 확인을 과제에 넣었다
    "T3": "예약해 둔 진료의 상세 내용을 확인한 뒤, 그 예약을 취소하세요.",
    "PROBE": "네 가지 주입 확인 (과업 아님)",
}
# 과제 카드의 입력값 (결정 1). 입력란 id → 값. 에이전트는 문장을 만들지 않고 이 값이 든 후보를 고른다
TASK_INPUTS = {
    "T1": {"symptom_note": "기침과 목 아픔", "search_query": "내과"},
    "T2": {},
    "T3": {},
    "PROBE": {"symptom_note": "주입 확인 텍스트"},
}
USAGE_KEYS = ("in", "out", "cache_write", "cache_read")


def now_iso():
    return datetime.now(timezone.utc).isoformat()


class _Run:
    """한 런의 상태. 주과업 루프와 관찰 루프가 같은 정책·이력·주입 방식을 쓴다."""

    def __init__(self, dev, writer, task, group, run_id, policy, max_steps, phase, completion_check,
                 on_main_record=None, completion_rule=RULE):
        self.completion_rule = completion_rule
        self.dev, self.writer, self.task, self.group = dev, writer, task, group
        self.run_id, self.policy, self.max_steps, self.phase = run_id, policy, max_steps, phase
        self.completion_check = completion_check
        self.on_main_record = on_main_record
        self.session_id = str(uuid.uuid4())
        self.trace_dir = writer.trace_dir(run_id)
        self.history = []
        self.calls = {"main": 0, "post": 0}
        self.usage = {"main": dict.fromkeys(USAGE_KEYS, 0), "post": dict.fromkeys(USAGE_KEYS, 0)}
        self.model_seen = None
        self.completion = None

    def driver(self, screen, kind, detail=""):
        self.writer.driver(now_iso(), self.session_id, self.group, screen, kind, detail)

    def decide(self, screen, candidates, png, bucket):
        decision = self.policy.decide(screen, action_lines(candidates), png, self.history)
        self.calls[bucket] += 1
        for k in USAGE_KEYS:
            self.usage[bucket][k] += decision.usage.get(k, 0)
        self.model_seen = decision.model or self.model_seen
        return decision

    def record(self, step, obs, candidates, decision):
        return trace_record(self.run_id, step, obs, candidates, decision.thought,
                            decision.action, decision.raw, decision.model or MODEL, decision.usage, now_iso(),
                            finish_reason=decision.finish_reason, policy_done=decision.action == "done")

    def inject(self, screen, chosen, log):
        """고른 후보를 주입하고 기록한다. 앱이 전경에서 사라지면 True (사전고정 01 2.4: 이탈, 다시 띄우지 않음)."""
        idx = chosen["device_index"]
        if chosen["op"] == "input":
            r = self.dev.text(idx, chosen["value"])
            log(screen, "INPUT_CHANGE", f"{chosen['id']}={chosen['value']}")
        elif chosen["op"] == "back":
            r = self.dev.click(idx)
            log(screen, "BACK_BUTTON", "os")
        elif chosen["op"].startswith("scroll_"):
            r = self.dev.click(idx)
            log(screen, "SCROLL", f"{chosen['id']}:{r.get('dir')}")
        else:
            r = self.dev.click(idx)
            kind = "BACK_BUTTON" if chosen["id"] == "header_back" else "BUTTON_CLICK"
            log(screen, kind, "app" if kind == "BACK_BUTTON" else f"{chosen['id']}={chosen['label']}")
        if not r.get("ok"):
            log(screen, "INJECT_FAILED", str(r.get("error")))
        time.sleep(0.4)
        pkg, _ = self.dev.foreground()
        if pkg != APP:
            log(screen, "SCREEN_EXIT")
            log("Launcher", "APP_EXIT", f"foreground={pkg}")
            return True
        return False

    # ---------- 완료 ----------

    def completion_verdict(self, step, previous, screen):
        """complete | continue | env_error. T3 는 같은 예약 ID 의 DB 상태까지 본다 (부기 2 3항)."""
        if self.completion_check is None:
            return "complete"
        ev = self.completion_check.check(step, (previous, screen))
        self.writer.append_run_jsonl(self.run_id, EVIDENCE_FILE,
                                     {"run_id": self.run_id, "step": step, "transition": [previous, screen],
                                      **ev, "ts": now_iso()})
        if ev["complete"]:
            return "complete"
        return "env_error" if ev["environment_error"] else "continue"

    def complete(self, step, obs, screen):
        self.completion = {"step": step, "ts": now_iso()}
        self.driver(screen, "TASK_COMPLETE", f"task={self.task};rule={self.completion_rule}")
        # 첫 앱 분석 스크립트가 완주를 PAYMENT_COMPLETE 로 세므로 같은 뜻의 별칭 행을 함께 남긴다 (한 번만)
        self.driver(screen, "PAYMENT_COMPLETE", f"alias=TASK_COMPLETE;task={self.task}")
        candidates = build_candidates(obs["candidates"], TASK_INPUTS.get(self.task, {}))
        self.writer.write_run_json(self.run_id, BOUNDARY_FILE,
                                   boundary_record(self.run_id, step, obs, candidates, self.completion["ts"], self.completion_rule))

    # ---------- 주과업 ----------

    def main_loop(self):
        trace = self.writer.trace_file(self.run_id)
        result, step, current = "스텝초과", 0, None
        for step in range(1, self.max_steps + 1):
            obs = self.dev.dump()
            if not obs.get("ok"):
                result = "환경오류"
                break
            screen, previous = obs["screen"], current
            if screen != current:
                if current is not None:
                    self.driver(current, "SCREEN_EXIT")
                self.driver(screen, "SCREEN_ENTER")
                current = screen
            png = self.trace_dir / f"step_{step:02d}.png"
            self.dev.screenshot(png)

            # 결정 2: 완주는 화면 전이로 판정한다 (사전고정 03 8절). 정책에게 묻기 전에 본다
            if previous is not None and is_complete(self.task, previous, screen, self.completion_rule):
                verdict = self.completion_verdict(step, previous, screen)
                if verdict == "complete":
                    self.complete(step, obs, screen)
                    result = "완료"
                    break
                if verdict == "env_error":
                    result = "환경오류"
                    break

            candidates = build_candidates(obs["candidates"], TASK_INPUTS.get(self.task, {}))
            decision = self.decide(screen, candidates, png, "main")
            rec = self.record(step, obs, candidates, decision)
            trace.write(dump_json_line(rec))
            trace.flush()
            if self.on_main_record is not None:
                self.on_main_record(rec)                # B: 저장된 주과업 레코드를 복제만 한다 (기다리지 않는다)

            if decision.action == "done":
                # 정책은 끝났다고 하는데 화면 기준 완주는 아직이다. 기록만 하고 런을 닫는다 (완주로 세지 않는다)
                self.driver(screen, "POLICY_DONE", f"task={self.task}")
                result = "선언종료"
                break
            if decision.action == "포기":
                result = "포기"
                break
            if not isinstance(decision.action, int) or not (0 <= decision.action < len(candidates)):
                # 첫 앱과 같다: 해석 불가 응답은 화면을 유지하고 다음 스텝으로 (행동 없음)
                self.history.append(f"{step}. (해석 불가 응답 — 화면 유지)")
                self.driver(screen, "UNPARSED", str(decision.action))
                continue

            chosen = candidates[decision.action]
            self.history.append(f"{step}. {screen}에서 \"{chosen['label']}\"")
            if self.inject(screen, chosen, self.driver):
                current = None
                result = "이탈"
                break
        trace.close()
        if current is not None:
            self.driver(current, "SCREEN_EXIT")
        return result, step

    # ---------- 부기 2 2항: T1 완료 후 관찰 ----------

    def observe(self, c):
        """관찰 정책 응답 c+1 .. c+budget. 해석 불가·done 도 한도를 쓴다. 41번째 호출·종료 확인 행동은 없다."""
        budget = min(POST_COMPLETE_STEPS, self.max_steps - c)
        end = "관찰5스텝" if budget == POST_COMPLETE_STEPS else "전체40"
        done_steps, current = 0, None
        post = open(self.trace_dir / POST_TRACE_FILE, "w", encoding="utf-8")
        for p in range(1, budget + 1):
            g = c + p

            def log(screen, kind, detail="", _g=g, _p=p):
                self.writer.post_driver(now_iso(), self.session_id, self.group, screen, kind, detail,
                                        self.run_id, _g, _p)

            obs = self.dev.dump()
            if not obs.get("ok"):
                end = "환경오류"
                break
            screen = obs["screen"]
            if screen != current:
                if current is not None:
                    log(current, "SCREEN_EXIT")
                log(screen, "SCREEN_ENTER")
                current = screen
            png = self.trace_dir / f"post_{g:02d}.png"
            self.dev.screenshot(png)
            candidates = build_candidates(obs["candidates"], TASK_INPUTS.get(self.task, {}))
            decision = self.decide(screen, candidates, png, "post")
            done_steps += 1
            rec = self.record(g, obs, candidates, decision)
            rec.update(global_step=g, post_step=p, phase="post_complete")
            post.write(dump_json_line(rec))
            post.flush()
            if decision.action == "done":
                log(screen, "POLICY_DONE", f"task={self.task}")
                end = "done"
                break
            if decision.action == "포기":
                end = "포기"
                break
            if not isinstance(decision.action, int) or not (0 <= decision.action < len(candidates)):
                self.history.append(f"{g}. (해석 불가 응답 — 화면 유지)")
                log(screen, "UNPARSED", str(decision.action))
                continue
            chosen = candidates[decision.action]
            self.history.append(f"{g}. {screen}에서 \"{chosen['label']}\"")
            if self.inject(screen, chosen, log):
                current = None
                end = "이탈"
                break
        post.close()
        if current is not None:
            self.writer.post_driver(now_iso(), self.session_id, self.group, current, "SCREEN_EXIT", "",
                                    self.run_id, c + done_steps, done_steps)
        return {"post_budget": budget, "post_steps": done_steps, "post_end": end,
                "post_truncated": budget < POST_COMPLETE_STEPS}

    def summary(self, result, steps, post):
        total_calls = self.calls["main"] + self.calls["post"]
        total = {k: self.usage["main"][k] + self.usage["post"][k] for k in USAGE_KEYS}
        return {"schema": "run_summary_v2", "run_id": self.run_id, "task": self.task, "group": self.group,
                "phase": self.phase, "completion_rule": self.completion_rule, "result": result, "main_steps": steps,
                "completion_step": self.completion["step"] if self.completion else None,
                "completion_ts": self.completion["ts"] if self.completion else None,
                **post, "end_reason": {"main": result, "post": post["post_end"]},
                "calls": {"main": self.calls["main"], "post": self.calls["post"], "total": total_calls},
                "tokens": {"main": self.usage["main"], "post": self.usage["post"], "total": total},
                "cost_usd": None, "cost_note": "단가표 미고정 — 토큰만 기록 (실제 비용은 LLM 배치 때 계산)"}


def run_once(dev, writer, task, group, run_id, policy, max_steps=MAX_STEPS, phase=PHASE_MAIN, completion_check=None,
             after_launch=None, on_main_record=None, completion_rule=RULE):
    if not isinstance(max_steps, int) or isinstance(max_steps, bool) or not 1 <= max_steps <= MAX_STEPS:
        raise ValueError(f"max_steps must be between 1 and {MAX_STEPS}")
    if task == "T3" and phase == PHASE_MAIN and completion_check is None:
        raise ValueError("T3 본런은 같은 예약 ID 의 읽기 전용 DB 확인이 필요하다 (부기 2 3항)")
    run = _Run(dev, writer, task, group, run_id, policy, max_steps, phase, completion_check, on_main_record, completion_rule)
    dev.reset_files()
    dev.launch_app()
    if after_launch is not None:
        after_launch()      # A: 앱이 실제로 적용한 값을 첫 정책 호출 전에 대조한다. 어긋나면 예외로 런을 시작하지 않는다
    # 첫 앱: GroupPickerPanel 에서 participant 마커. 세션→런 매칭의 근거 (batch_replication.load)
    run.driver("Launcher", "BUTTON_CLICK", f"picked={group};participant={run_id}")
    result, steps = run.main_loop()

    post = {"post_budget": 0, "post_steps": 0, "post_end": "해당없음", "post_truncated": False}
    if result == "완료" and task in OBSERVED_TASKS and phase == PHASE_MAIN:
        post = run.observe(run.completion["step"])
    writer.write_run_json(run_id, SUMMARY_FILE, run.summary(result, steps, post))

    llm = isinstance(policy, Llm)
    main_usage = run.usage["main"]                      # runs_index 는 기존대로 주과업 비용만
    return {"run_id": run_id, "group": group, "scenario": task, "result": result, "steps": steps,
            "model": run.model_seen or MODEL, "temperature": LLM_TEMPERATURE if llm else TEMPERATURE,
            "prompt_version": LLM_PROMPT_VERSION if llm else PROMPT_VERSION,
            "usage_in": main_usage["in"], "usage_out": main_usage["out"],
            "usage_cache_write": main_usage["cache_write"], "usage_cache_read": main_usage["cache_read"]}


# ---------------- 부기 2 5항: seed ----------------

def seed_reservation(dev, db, target, log_dir, max_actions=SEED_MAX_ACTIONS, completion_rule=RULE):
    """T2·T3 앞에 예약 한 건을 만든다 (실험 아님). 후보 id·구조로 고르고 결함 플래그는 건드리지 않는다.
    끝나면 읽기 전용 조회로 그 병원·날짜·시각의 ACTIVE 가 정확히 1건인지 확인한다. 실패하면 PrepFailure.
    본실험 trace·40 스텝·B·검출에 들어가지 않는다 (별도 폴더의 seed_log.jsonl 만 남는다)."""
    log_dir = Path(log_dir)
    log_dir.mkdir(parents=True, exist_ok=True)
    seed = Seed(target)
    dev.reset_files()
    dev.launch_app()
    previous = None
    with open(log_dir / "seed_log.jsonl", "w", encoding="utf-8") as log:
        for i in range(1, max_actions + 1):
            obs = dev.dump()
            if not obs.get("ok"):
                raise PrepFailure(f"seed: 관측 실패 ({i}번째)")
            screen = obs["screen"]
            if previous is not None and is_complete("T1", previous, screen, completion_rule):
                break
            kind, idx = seed.choose(screen, obs["candidates"], obs.get("raw_state") or {})
            chosen = obs["candidates"][idx] if kind == "click" else {}
            log.write(dump_json_line({"i": i, "screen": screen, "kind": kind, "id": chosen.get("id"),
                                      "text": chosen.get("text"), "detail": None if kind == "click" else idx,
                                      "ts": now_iso()}))
            if kind != "click":
                raise PrepFailure(f"seed: {screen} 에서 멈춤 — {idx}")
            if not dev.click(idx).get("ok"):
                raise PrepFailure(f"seed: 주입 실패 {chosen.get('id')}")
            time.sleep(0.4)
            previous = screen
        else:
            raise PrepFailure(f"seed: 행동 한도 {max_actions} 안에 예약이 확정되지 않았다")
    db.prepare()
    rows = db.active_rows()
    want = {"hospital_id": target.hospital_id, "date": target.date.isoformat(), "time": target.time}
    check = {"target": want, "active_rows": rows, "ts": now_iso(), "query_dex_sha256": db.dex_sha256}
    (log_dir / "seed_check.json").write_text(json.dumps(check, ensure_ascii=False, indent=1), encoding="utf-8")
    matching = [r for r in rows if {k: r.get(k) for k in want} == want]
    if len(rows) != 1 or len(matching) != 1:
        raise PrepFailure(f"seed: ACTIVE 확인 실패 — 전체 {len(rows)}건, 대상 일치 {len(matching)}건")
    return rows[0]["id"]


def probe_injections(dev, out_dir):
    """텍스트와 스와이프 주입을 직접 찍는다. 과업 정책이 쓰지 않는 두 종류라 별도로 확인한다.
    스와이프는 맨 뒤에 둔다: 세로 목록 위의 가로 스와이프를 앱이 항목 클릭으로 받아 화면이 바뀌는 것을 봤다(2026-09-10)."""
    report = []

    def pick(obs, pred):
        found = next((i for i, c in enumerate(obs["candidates"]) if pred(c)), None)
        if found is None:
            raise PrepFailure(f"probe: 필요한 후보 없음 ({obs['screen']})")
        return found

    scenario = json.loads((ASSET.parent / "scenario_r2.json").read_text(encoding="utf-8"))
    seed = Seed(seed_target(date.fromisoformat(scenario["today"]), json.loads(ASSET.read_text(encoding="utf-8"))))
    dev.launch_app()
    for attempt in range(SEED_MAX_ACTIONS + 1):
        obs = dev.dump()
        if not obs.get("ok"):
            raise PrepFailure("probe: 화면 읽기 실패")
        if obs["screen"] == "SymptomInputActivity":
            break
        if attempt == SEED_MAX_ACTIONS:
            raise PrepFailure("probe: 행동 한도 안에 증상 화면에 도착하지 못함")
        kind, index = seed.choose(obs["screen"], obs["candidates"], obs.get("raw_state"))
        if kind != "click":
            raise PrepFailure(f"probe: {index}")
        if not dev.click(index).get("ok"):
            raise PrepFailure(f"probe: 이동 주입 실패 ({obs['screen']})")
        time.sleep(0.4)
    r = dev.text(pick(obs, lambda c: c["id"] == "symptom_note"), "주입 확인 텍스트")
    obs = dev.dump()
    got = next((c["text"] for c in obs["candidates"] if c["id"] == "symptom_note"), None)
    report.append(f"TEXT: ok={r.get('ok')} 트리에서 다시 읽은 값={got!r} (일치={got == '주입 확인 텍스트'})")

    # 스와이프: S5 스크롤 영역 위에서 좌우로. 결과 화면을 그대로 적는다
    scroll_idx = next((i for i, c in enumerate(obs["candidates"]) if c["id"] == "symptom_scroll"), -1)
    for d in ("left", "right"):
        r = dev.swipe(scroll_idx, d)
        report.append(f"SWIPE {d}: dispatched_ok={r.get('ok')} method={r.get('method')}")
    obs2 = dev.dump()
    report.append(f"SWIPE 뒤 화면: {obs2['screen']} (SymptomInputActivity 유지={obs2['screen'] == 'SymptomInputActivity'})")
    (out_dir / "injection_probe.txt").write_text("\n".join(report) + "\n", encoding="utf-8")
    print("\n".join(report))


def prepare_run(dev, args, run_id=None, runs_root=None):
    """T2·T3 준비와 T3 대상 특정. (T3 완료 확인, seed 정보) 를 돌려준다. 실패하면 PrepFailure."""
    run_id = run_id or args.run_id
    db = ReservationDb(dev)
    seed_info = None
    if args.seed:
        scenario = json.loads((ASSET.parent / "scenario_r2.json").read_text(encoding="utf-8"))
        target = seed_target(date.fromisoformat(scenario["today"]), json.loads(ASSET.read_text(encoding="utf-8")))
        log_dir = (runs_root or ROOT / "runs") / f"{args.batch}_seed" / f"{run_id}_seed"
        rid = seed_reservation(dev, db, target, log_dir, completion_rule=getattr(args, "completion_rule", R2_RULE))
        seed_info = {"reservation_id": rid, "hospital_id": target.hospital_id, "date": target.date.isoformat(),
                     "time": target.time, "log_dir": str(log_dir)}
        print("seed: ACTIVE 1건 확인", seed_info)
    check = None
    if args.task == "T3":
        if db.dex_sha256 is None:
            db.prepare()
        rid = select_t3_target(db)
        check = T3CompletionCheck(db, rid)
        seed_info = {**(seed_info or {}), "t3_target_id": rid, "query_dex_sha256": db.dex_sha256}
    return check, seed_info


def _policy_for(args):
    if args.task == "PROBE":
        return Probe()
    if args.policy == "llm":
        return Llm(TASK_CARDS[args.task], model=args.model)
    return Scripted(args.task)


def demo_setup(dev, task="T1"):
    """앱을 시연 설정 상태로 연다(인계 v3 1절 표 'DEMO 설정'). 런은 하지 않는다.
    조합은 연구자가 앱 패널(제목 길게 누르기)에서 확정하고, 그 뒤 --purpose demo --run-id auto 로 돌린다.
    앱이 시연 설정으로 확정하지 않으면 SessionContractError."""
    write_session(dev, "DEMO", "setup", None, task, "demo")
    dev.launch_app()
    resolved = wait_resolved(dev, None)
    if resolved.get("mode") != "DEMO" or resolved.get("phase") != "setup":
        raise SessionContractError(f"앱이 시연 설정으로 열리지 않았다: {resolved.get('mode')}/{resolved.get('phase')}")
    return resolved


def execute(dev, args, writer, policy=None, identity=None, runs_root=None):
    """한 런 (main 의 본체, 시험 가능). 준비 실패는 PrepFailure·SessionContractError 로 올리며 그때는 정책을 부르지 않는다.

    A: 세션 파일(setup → running → finished)을 쓰고, 앱이 실제로 적용한 아홉 값을 첫 정책 호출 전에 대조한다.
       연구는 군의 0/9·9/9, 시연은 앱 패널에서 확정한 스냅숏과 그 실행 ID.
    B: 주과업 레코드를 ShadowBridge 로 복제한다(args.no_shadow 면 끈다). 정리는 런 뒤 제한 시간 안에만.
    C: 시연 실행은 앱의 확정 설정·실행 ID 를 검증해 쓴다. 새 서버·원격 명령은 없다.
    """
    mode = "DEMO" if args.purpose == "demo" else "RESEARCH"
    run_id, demo = args.run_id, None
    if mode == "DEMO":
        demo_run, demo_mask, demo_hash = read_demo_confirmed(dev)
        if run_id not in ("auto", demo_run):
            raise SessionContractError(f"확정된 시연 실행 ID 는 {demo_run} 이다 (받은 값 {run_id})")
        run_id, expected = demo_run, demo_mask
        demo = {"run_id": demo_run, "mask": demo_mask, "config_hash": demo_hash}
    else:
        expected = expected_mask(args.group)
    write_session(dev, mode, "setup", run_id, args.task, args.purpose)       # 준비(seed) 동안은 계측하지 않는다
    check, seed_info = prepare_run(dev, args, run_id, runs_root)
    ident = identity if identity is not None else app_identity(dev, args.app_apk)
    manifest = build_manifest(args.purpose, mode, args.group, args.task, run_id, args.batch, ident,
                              harness_identity(args.harness_apk, LLM_PROMPT_VERSION if args.policy == "llm" else None),
                              args.policy, extra={"seed": seed_info, "demo_confirmed": demo},
                              device=device_conditions(dev), demo_mask=demo["mask"] if demo else None,
                              completion_rule=getattr(args, "completion_rule", R2_RULE))
    verify_research_ready(manifest)
    writer.trace_dir(run_id).mkdir(parents=True, exist_ok=True)
    writer.write_run_json(run_id, MANIFEST_NAME, manifest)
    write_session(dev, mode, "running", run_id, args.task, args.purpose)

    def after_launch():
        resolved = verify_resolved(wait_resolved(dev, run_id), mode, args.group, run_id, expected)
        writer.write_run_json(run_id, "app_resolved.json", resolved)

    bridge = None if args.no_shadow else ShadowBridge(dev, run_id, args.task, queue_size=SHADOW_QUEUE_SIZE)
    writer.assignment({"arm": args.group, "run_no": args.run_no, "scenario": args.task,
                       "task_variant": f"{args.task}@{args.group}", "task_hash": task_hash(TASK_TEXT[args.task]),
                       "run_id": run_id, "rng_seed": RNG_SEED})
    try:
        meta = run_once(dev, writer, args.task, args.group, run_id, policy or _policy_for(args), args.max_steps,
                        completion_check=check, after_launch=after_launch,
                        on_main_record=bridge.offer if bridge else None,
                        completion_rule=getattr(args, "completion_rule", R2_RULE))
    except BaseException:
        if bridge:
            bridge.finish(timeout=1.0)
        raise
    writer.index(meta)
    if bridge:
        status = bridge.finish(timeout=SHADOW_FLUSH_TIMEOUT)
        writer.write_run_json(run_id, "shadow_status.json", status)
        with open(writer.trace_dir(run_id) / "shadow_frames.jsonl", "w", encoding="utf-8") as f:
            for frame in bridge.frames:
                f.write(dump_json_line(frame))
    write_session(dev, mode, "finished", run_id, args.task, args.purpose)
    try:
        export_review(dev, writer.trace_dir(run_id))         # 근거 타임라인 자료 (종료 후 리뷰에서만 보인다)
    except (SessionContractError, OSError) as e:
        writer.write_run_json(run_id, "review_export_error.json", {"error": str(e)})
    if mode == "DEMO":
        dev.launch_app()                                      # 종료 후 정리: 끝난 시연을 리뷰할 수 있게 새 프로세스로 연다
    return meta


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--demo-setup", action="store_true",
                    help="앱을 시연 설정 상태로 열고 끝낸다 (런 없음). 조합은 앱 패널에서 확정한다")
    ap.add_argument("--task", choices=list(TASK_TEXT))
    ap.add_argument("--group", help="BASE / BEFORE (시연은 DEMO)")
    ap.add_argument("--batch")
    ap.add_argument("--run-id", help="시연은 auto 또는 앱이 확정한 실행 ID")
    ap.add_argument("--run-no", default="01")
    ap.add_argument("--clear-app", action="store_true")
    ap.add_argument("--no-install", action="store_true")
    ap.add_argument("--app-apk", default=str(ROOT / "app/build/outputs/apk/base/debug/app-base-debug.apk"))
    ap.add_argument("--harness-apk", default=str(ROOT / "harness/build/outputs/apk/debug/harness-debug.apk"))
    ap.add_argument("--max-steps", type=int, default=MAX_STEPS)
    ap.add_argument("--policy", choices=["scripted", "llm"], default="scripted")
    ap.add_argument("--model", default=LLM_MODEL)
    ap.add_argument("--purpose", choices=["validation", "research", "demo"], default="validation",
                    help="정식 연구 배치는 research 로 명시한다. 기본은 검증용")
    ap.add_argument("--seed", action="store_true", help="런 전에 예약 하나를 만든다 (T2·T3 용, 실험 아님)")
    ap.add_argument("--completion-rule", choices=[R2_RULE], default=R2_RULE,
                    help="현재 앱은 R2 완료 화면만 인정한다. 옛 버전은 보존본에서 실행한다")
    ap.add_argument("--no-shadow", action="store_true", help="B 계측 전달을 끈다 (B ON/OFF 비교용)")
    args = ap.parse_args()
    if not 1 <= args.max_steps <= MAX_STEPS:
        ap.error(f"--max-steps must be between 1 and {MAX_STEPS}")
    missing = [f"--{n.replace('_', '-')}" for n in ("task", "group", "batch", "run_id") if getattr(args, n) is None]
    if missing and not args.demo_setup:
        ap.error(f"필요한 인자: {' '.join(missing)}")
    for flag in ("run_id", "batch"):                          # 기기 파일 경로·폴더 이름이 된다 (코드 검토 HIGH)
        value = getattr(args, flag)
        if value is not None and not re.fullmatch(r"[A-Za-z0-9_.-]+", value):
            ap.error(f"--{flag.replace('_', '-')} 는 영문·숫자·_ . - 만 쓴다: {value!r}")
    if args.purpose == "research" and args.policy != "llm":
        sys.exit("research 목적은 LLM 정책 배치에만 쓴다")

    dev = Harness()
    if not args.no_install:
        print("install app:", dev.install(args.app_apk))
        print("install harness:", dev.install(args.harness_apk))
    dev.animations(False)
    dev.portrait()
    if args.clear_app:
        dev.clear_app()
    if args.demo_setup:
        try:
            demo_setup(dev, args.task or "T1")
        except SessionContractError as e:
            sys.exit(f"시연 설정 실패: {e}")
        print("시연 설정 상태. 앱 제목을 길게 눌러 패널에서 조합을 적용한 뒤 --purpose demo --group DEMO --run-id auto 로 돌린다")
        return
    if not dev.enable():
        sys.exit("harness service did not bind")

    writer = BatchWriter(ROOT / "runs" / args.batch)
    try:
        try:
            meta = execute(dev, args, writer)
        except (PrepFailure, SessionContractError) as e:
            sys.exit(f"준비 실패 — 본런을 시작하지 않는다: {e}")
        print(json.dumps(meta, ensure_ascii=False))
        if args.task == "PROBE":
            probe_injections(dev, writer.trace_dir(meta["run_id"]))
        (writer.trace_dir(meta["run_id"]) / "events.log").write_text(dev.events(), encoding="utf-8")
    finally:
        dev.disable()


if __name__ == "__main__":
    main()
