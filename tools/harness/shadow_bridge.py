"""B 입력 복제 (인계 v3 4절) — 주과업 trace 와 같은 정규화 프레임을 앱 전용 폴더로 보낸다.

프레임은 판정 허용 필드(03 2.3)와 세션 경계만 담는다. thought·스크린샷·selected_text·DB 상태·정답 마스크는 넣지 않는다.
seed·완료 경계·post_complete 는 보내지 않는다 (phase=main 만).

전달은 보조 경로다. 정책 루프는 offer() 로 넣기만 하고 기다리지 않는다(새 sleep·retry·관측 없음).
큐는 유한하며 넘치거나 전송이 실패하면 조용히 버리지 않고 shadow_status 에 오류로 남긴다.
마지막 프레임의 전달·처리 확인은 런이 끝난 뒤 finish() 에서만, 제한 시간 안에 한다. 그 시간은 따로 적는다.
공식 detect 는 B 출력을 읽지 않는다.
"""
import json
import queue
import threading
import time

from harness.detection import d3, d5, d7

FRAME_SCHEMA = "shadow_frame_v1"
STATE_SCHEMA = "shadow_state_v1"
SIGNALS = ["S5 진행 막힘 신호", "S7/S8 왕복 신호", "S4/S5 반복 무반응 신호"]
SIGNAL_RULES = {"S5 진행 막힘 신호": (d3, {"T1"}), "S7/S8 왕복 신호": (d5, {"T3"}),
                "S4/S5 반복 무반응 신호": (d7, {"T1", "T2"})}
INBOX = "files/lab/shadow_inbox"
OUTBOX = "files/lab/shadow"


def frame_from_record(rec, run_id, seq, task, phase="main"):
    """trace 레코드 → 프레임. 주과업만 받는다."""
    if phase != "main":
        raise ValueError(f"B 에는 주과업 프레임만 보낸다 (phase={phase})")
    raw = rec.get("raw_state") or {}
    action = rec.get("action")
    return {
        "schema": FRAME_SCHEMA, "run_id": run_id, "seq": seq, "task": task, "phase": phase,
        "step": rec.get("step"), "screen": rec.get("screen"), "modal": bool(rec.get("modal")),
        "action": action if isinstance(action, int) else None,
        "source": rec.get("source"), "policy_done": bool(rec.get("policy_done")),
        "selected": list(raw.get("selected") or []),
        "candidates": [{"id": c.get("id"), "enabled": c.get("enabled")} for c in raw.get("candidates") or []],
    }


def frame_to_step(frame):
    """어댑터 계약: 프레임 → detection 술어가 읽는 스텝 모양."""
    return {"screen": frame["screen"], "modal": frame["modal"], "action": frame["action"], "source": frame["source"],
            "policy_done": frame["policy_done"],
            "raw_state": {"selected": list(frame["selected"]), "candidates": [dict(c) for c in frame["candidates"]]}}


def signals_for(task, steps):
    """세 신호의 발화값. 과업 밖이면 None (해당 없음)."""
    return {name: (fn(steps) if task in tasks else None) for name, (fn, tasks) in SIGNAL_RULES.items()}


class ShadowBridge:
    """주과업 프레임을 백그라운드로 앱에 보낸다. dev 는 write_app_file/read_app_file 을 가진다."""

    def __init__(self, dev, run_id, task, queue_size=64):
        self.dev, self.run_id, self.task = dev, run_id, task
        self.q = queue.Queue(maxsize=queue_size)
        self.frames, self.errors = [], []
        self.sent = 0
        self.overflow = 0
        self.closed = False
        self.worker = threading.Thread(target=self._work, name="shadow-bridge", daemon=True)
        self.worker.start()

    def offer(self, rec):
        """정책 루프에서 부른다. 기다리지 않는다. 넘치면 오류로 센다."""
        if self.closed:
            self.errors.append(f"닫힌 뒤 프레임 {rec.get('step')}")
            return
        frame = frame_from_record(rec, self.run_id, len(self.frames) + 1, self.task)
        self.frames.append(frame)
        try:
            self.q.put_nowait(frame)
        except queue.Full:
            self.overflow += 1
            self.errors.append(f"큐 넘침 seq {frame['seq']}")

    def _work(self):
        while True:
            frame = self.q.get()
            if frame is None:
                self.q.task_done()
                return
            try:
                self.dev.write_app_file(f"{INBOX}/{self.run_id}/{frame['seq']:05d}.json",
                                        json.dumps(frame, ensure_ascii=False))
                self.sent += 1
            except Exception as e:                              # 전송 실패는 정상 미발화가 아니다
                self.errors.append(f"전송 실패 seq {frame['seq']}: {e}")
            finally:
                self.q.task_done()

    def _state(self):
        text = self.dev.read_app_file(f"{OUTBOX}/{self.run_id}/state.json")
        try:
            return json.loads(text) if text else None
        except json.JSONDecodeError:
            return None

    def finish(self, timeout=10.0, poll=0.3):
        """런 뒤 정리: 큐를 비우고, 앱이 마지막 seq 까지 처리했는지 제한 시간 안에 확인한다."""
        t0 = time.time()
        self.closed = True
        self.q.put(None)
        self.worker.join(timeout)
        pause = threading.Event()
        state = self._state()
        # 보낸 것이 다 처리될 때까지만 기다린다. 넘침·전송 실패가 있으면 빈 seq 때문에 끝나지 않으므로 기다리지 않는다
        while self.frames and not self.errors and not self.overflow and time.time() - t0 < timeout \
                and (state is None or state.get("last_seq") != len(self.frames)):
            pause.wait(poll)
            state = self._state()
        done = bool(state) and state.get("last_seq") == len(self.frames)
        device_errors = (state or {}).get("errors") or []
        if self.errors or device_errors or (state or {}).get("foreign"):
            status = "error"
        elif not self.frames:
            status = "no_frames"                                # 첫 정책 호출 전에 멈춘 런
        elif not done:
            status = "incomplete"
        else:
            status = "complete"
        return {"run_id": self.run_id, "task": self.task, "frames": len(self.frames), "sent": self.sent,
                "overflow": self.overflow, "errors": self.errors, "device_state": state, "status": status,
                "flush_ms": int((time.time() - t0) * 1000),
                "python_signals": signals_for(self.task, [frame_to_step(f) for f in self.frames])}
