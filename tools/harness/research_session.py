"""세션 목적·모드·빌드 정체성 계약 — 인계 v3 2.4, 부기 2 4항·11항.

새 런마다 traces/<run_id>/session_manifest.json 에 purpose(research/demo/validation), mode, 군, 실제 설정 지문,
앱·하네스·프롬프트·규칙 식별자를 남긴다. 정식 집계(detect)는 research·RESEARCH·군별 0/9·9/9 검증을 통과한 런만 받는다.

R0 에는 앱 안 설정 기능이 없으므로 결함 마스크의 출처는 빌드 자체(BuildConfig.DEFECTS_ON)다. 설치된 APK 해시가
넘겨준 APK 와 같고, 그 APK 의 DEFECTS_ON 이 군의 기대값과 같을 때만 mask_verified 다.
"""
import hashlib
import json
import os
import re
import subprocess
import tempfile
import zipfile
from datetime import datetime, timezone
from pathlib import Path

from harness.device import APP

MANIFEST_NAME = "session_manifest.json"
SCHEMA = "session_manifest_v1"
PURPOSES = ("research", "demo", "validation")
MODES = ("RESEARCH", "DEMO")
GROUP_DEFECTS_ON = {"BASE": False, "BEFORE": True}
DEFECTS = ["D1", "D2", "D3", "D4", "D5", "D6", "D7", "D8", "D9"]
DEXDUMP = Path(os.path.expanduser("~/Library/Android/sdk/build-tools/36.0.0/dexdump"))
HARNESS_DIR = Path(__file__).resolve().parent


class SessionContractError(Exception):
    """연구 실행 준비에서 빌드·군·마스크가 맞지 않는다. 첫 정책 호출 전에 중지한다."""


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


def expected_mask(group):
    if group not in GROUP_DEFECTS_ON:
        raise SessionContractError(f"미지 군 {group!r}")
    return [GROUP_DEFECTS_ON[group]] * len(DEFECTS)


def config_hash(mask):
    text = ",".join(f"{d}={int(bool(v))}" for d, v in zip(DEFECTS, mask))
    return hashlib.sha256(text.encode()).hexdigest()


def apk_build_config(apk_path):
    """APK 의 dex 에서 BuildConfig 의 정적 상수(FLAVOR, DEFECTS_ON 등)를 읽는다. 앱을 실행하지 않는다."""
    fields = {}
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(apk_path) as z:
        for name in z.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            z.extract(name, tmp)
            # dex 문자열 상수에 UTF-8 이 아닌 바이트가 있다(2026-09-24 실기기 확인 중 발견). BuildConfig 줄은 ASCII 다
            out = subprocess.run([str(DEXDUMP), "-l", "plain", str(Path(tmp) / name)],
                                 capture_output=True).stdout.decode("utf-8", "replace")
            fields.update(parse_build_config(out))
    return fields


def parse_build_config(dexdump_text):
    """dexdump 출력에서 Lcom/example/hospitalbooking/BuildConfig; 의 name/value 쌍."""
    out = {}
    in_class = False
    pending = None
    for line in dexdump_text.splitlines():
        s = line.strip()
        if s.startswith("Class descriptor"):
            in_class = s.endswith("'Lcom/example/hospitalbooking/BuildConfig;'")
            continue
        if not in_class:
            continue
        m = re.match(r"name\s+:\s+'(\w+)'", s)
        if m:
            pending = m.group(1)
            continue
        m = re.match(r"value\s+:\s+(.*)$", s)
        if m and pending:
            v = m.group(1).strip()
            out[pending] = {"true": True, "false": False}.get(v, v.strip('"'))
            pending = None
    return out


def installed_apk_sha256(dev):
    path = dev.shell(f"pm path {APP}").strip().split(":", 1)[-1].strip()
    if not path:
        return None
    parts = dev.shell(f"sha256sum {path}").split()
    return parts[0] if parts else None


def app_identity(dev, apk_path):
    bc = apk_build_config(apk_path)
    return {"apk_path": str(apk_path), "apk_sha256": sha256_file(apk_path), "installed_sha256": installed_apk_sha256(dev),
            "flavor": bc.get("FLAVOR"), "defects_on": bc.get("DEFECTS_ON"), "build_type": bc.get("BUILD_TYPE")}


def _num(text, cast):
    m = re.search(r"-?\d+(\.\d+)?", text or "")
    return cast(m.group(0)) if m else None


def device_conditions(dev):
    """실행 조건 기록 (이행 기록 1, 2026-09-25): 세로 방향·글꼴 배율 등. 기록일 뿐 6항 통과나 마스크 검증의 근거가 아니다."""
    q = lambda cmd: dev.shell(cmd).strip()                   # noqa: E731
    rotation = q("wm user-rotation")
    return {
        "user_rotation": rotation,
        "orientation": "portrait" if rotation.endswith(" 0") else ("landscape" if rotation.endswith((" 1", " 3")) else rotation),
        "font_scale": _num(q("settings get system font_scale"), float),
        "screen_size": q("wm size").split(":")[-1].strip(),
        "density": _num(q("wm density"), int),
        "timezone": q("getprop persist.sys.timezone"),
        "api": _num(q("getprop ro.build.version.sdk"), int),
        "model": q("getprop ro.product.model"),
        "animation_scales": [q(f"settings get global {k}") for k in
                             ("window_animation_scale", "transition_animation_scale", "animator_duration_scale")],
        "ime": q("settings get secure default_input_method"),
        # 실제 키보드가 드러나 있으면 IME 는 화면 키보드 대신 도구막대만 띄운다 (2026-09-28 검수, 9/25 채취와 다른 조건)
        **_config_facts(q("am get-config")),
        "show_ime_with_hard_keyboard": q("settings get secure show_ime_with_hard_keyboard"),
        "always_finish_activities": q("settings get global always_finish_activities"),
    }


def _config_facts(config):
    """`am get-config` 한정자에서 키보드 종류·노출과 로캘. 값이 없으면 None."""
    line = next((l for l in config.splitlines() if l.startswith("config:")), "")
    tokens = line.split(":", 1)[-1].strip().split("-")
    pick = lambda options: next((t for t in tokens if t in options), None)   # noqa: E731
    locale = next((f"{a}-{b[1:]}" for a, b in zip(tokens, tokens[1:])
                   if re.fullmatch(r"[a-z]{2,3}", a) and re.fullmatch(r"r[A-Z]{2}", b)), None)
    return {"keyboard": pick({"nokeys", "qwerty", "12key"}), "keys": pick({"keysexposed", "keyshidden", "keyssoft"}),
            "locale": locale}


def harness_identity(harness_apk=None, prompt_version=None):
    py = {p.name: sha256_file(p) for p in sorted(HARNESS_DIR.glob("*.py"))}
    ident = {"harness_py": py, "harness_py_tree": hashlib.sha256(json.dumps(py, sort_keys=True).encode()).hexdigest()}
    if harness_apk and Path(harness_apk).exists():
        ident["harness_apk_sha256"] = sha256_file(harness_apk)
    if prompt_version:
        prompt = HARNESS_DIR / "prompts" / f"prompt_{prompt_version}.md"
        ident["prompt_version"] = prompt_version
        ident["prompt_sha256"] = sha256_file(prompt) if prompt.exists() else None
    return ident


def build_manifest(purpose, mode, group, task, run_id, batch, app_identity, harness_identity, policy,
                   phase="main", extra=None, device=None, demo_mask=None, completion_rule=None):
    """연구: 마스크 = 빌드의 DEFECTS_ON 아홉 개. 설치본이 넘긴 APK 와 같고 군 기대값과 같을 때만 검증 통과.
    R1 부터는 여기에 더해 runner 가 앱이 실제로 적용한 값(app_resolved.json)을 첫 정책 호출 전에 대조한다.
    시연: 설정은 앱 패널에서 확정한 스냅숏(demo_mask)이며 연구 검증(mask_verified)의 대상이 아니다."""
    if purpose not in PURPOSES:
        raise SessionContractError(f"미지 목적 {purpose!r}")
    if mode not in MODES:
        raise SessionContractError(f"미지 모드 {mode!r}")
    defects_on = app_identity.get("defects_on")
    mask = [bool(defects_on)] * len(DEFECTS) if isinstance(defects_on, bool) else None
    same_install = bool(app_identity.get("apk_sha256")) and app_identity.get("installed_sha256") == app_identity.get("apk_sha256")
    verified = (group in GROUP_DEFECTS_ON and mask == expected_mask(group) and same_install)
    source = "BuildConfig.DEFECTS_ON (연구 모드)"
    if demo_mask is not None:
        mask, verified, source = [bool(x) for x in demo_mask], False, "시연 확정 스냅숏 (앱 패널)"
    from harness.completion import RULE
    return {
        "schema": SCHEMA, "created_at": datetime.now(timezone.utc).isoformat(),
        "run_id": run_id, "batch": batch, "purpose": purpose, "mode": mode, "group": group, "task": task,
        "phase": phase, "policy": policy,
        "config_mask": dict(zip(DEFECTS, mask)) if mask else None,
        "config_hash": config_hash(mask) if mask else None,
        "config_source": source,
        "mask_verified": verified,
        "app": app_identity, "harness": harness_identity,
        "device": device,                                    # 실행 조건 기록 (검증 조건 아님)
        "rules": {"completion": completion_rule or RULE, "detection_py_sha256": sha256_file(HARNESS_DIR / "detection.py")},
        **(extra or {}),
    }


def verify_research_ready(manifest):
    """research 목적이면 RESEARCH 모드와 마스크 검증을 요구한다. 어긋나면 첫 정책 호출 전에 중지."""
    if manifest["purpose"] != "research":
        return
    if manifest["mode"] != "RESEARCH":
        raise SessionContractError(f"연구 목적인데 모드가 {manifest['mode']}")
    if not manifest["mask_verified"]:
        raise SessionContractError(f"빌드·군·마스크 불일치: 군 {manifest['group']}, "
                                   f"DEFECTS_ON={manifest['app'].get('defects_on')}, "
                                   f"설치본 일치={manifest['app'].get('installed_sha256') == manifest['app'].get('apk_sha256')}")


def load_manifest(trace_dir):
    path = Path(trace_dir) / MANIFEST_NAME
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else None


def contract_problem(manifest, group, official):
    """집계에 넣을 수 없는 이유. 없으면 None. demo 는 어느 집계에도 넣지 않는다."""
    if manifest is None:
        return None if not official else "목적 정보(session_manifest) 없음 — 기존 검증용 자료로 격리한다"
    if manifest.get("purpose") == "demo" or manifest.get("mode") == "DEMO":
        return "demo 런은 정식·검증 집계에 넣지 않는다"
    if manifest.get("group") != group:
        return f"manifest 군 {manifest.get('group')} 와 runs_index 군 {group} 충돌"
    if not official:
        return None
    if manifest.get("purpose") != "research" or manifest.get("mode") != "RESEARCH":
        return f"목적/모드 {manifest.get('purpose')}/{manifest.get('mode')} 는 정식 배치가 아니다"
    mask = manifest.get("config_mask")
    if not mask or [mask.get(d) for d in DEFECTS] != expected_mask(group) or not manifest.get("mask_verified"):
        return f"마스크 불일치 또는 미검증 (군 {group}, mask_verified={manifest.get('mask_verified')})"
    return None


# ---------------- A: 앱 세션 파일 (인계 v3 1절, 2026-09-25) ----------------
# PC 가 run-as 로 앱 전용 파일을 쓰고 읽는다. 새 서버·exported 컴포넌트를 쓰지 않는다.
SESSION_PATH = "files/lab/session.json"
RESOLVED_PATH = "files/lab/resolved.json"
DEMO_PATH = "files/lab/demo_config.json"
APP_SESSION_SCHEMA = "lab_session_v1"


def write_session(dev, mode, phase, run_id, task, purpose):
    """앱이 다음 프로세스 시작 때 읽을 세션. 이전 확정 결과(resolved.json)는 지워 옛 값을 새 값으로 오해하지 않게 한다."""
    if mode not in MODES or phase not in ("setup", "running", "finished"):
        raise SessionContractError(f"세션 값 오류 {mode}/{phase}")
    doc = {"schema": APP_SESSION_SCHEMA, "mode": mode, "phase": phase, "run_id": run_id, "task": task,
           "purpose": purpose, "written_at": datetime.now(timezone.utc).isoformat()}
    dev.remove_app_file(RESOLVED_PATH)
    dev.write_app_file(SESSION_PATH, json.dumps(doc, ensure_ascii=False))
    return doc


def wait_resolved(dev, run_id, timeout=6.0, poll=0.2):
    """앱이 그 실행 ID 로 확정한 결과를 기다린다. 없거나 다른 실행이면 SessionContractError (첫 정책 호출 전 중지)."""
    import time
    deadline = time.time() + timeout
    last = None
    while True:
        text = dev.read_app_file(RESOLVED_PATH)
        if text:
            try:
                last = json.loads(text)
            except json.JSONDecodeError:
                last = None
            if last and last.get("run_id") == run_id:
                return last
        if time.time() >= deadline:
            raise SessionContractError(f"앱 확정 결과가 없다 (기다린 실행 {run_id}, 받은 {last and last.get('run_id')})")
        time.sleep(poll)


def verify_resolved(resolved, mode, group, run_id, expected):
    """앱이 실제로 적용한 아홉 값이 기대와 같은가. 연구는 군의 0/9·9/9, 시연은 확정 스냅숏."""
    problems = []
    if resolved.get("mode") != mode:
        problems.append(f"모드 {resolved.get('mode')} ≠ {mode}")
    if resolved.get("run_id") != run_id:
        problems.append(f"실행 ID {resolved.get('run_id')} ≠ {run_id}")
    flags = resolved.get("flags")
    if not isinstance(flags, list) or [bool(x) for x in flags] != list(expected) or len(flags) != len(DEFECTS):
        problems.append(f"적용된 결함 {flags} ≠ 기대 {list(expected)}")
    if mode == "RESEARCH" and group in GROUP_DEFECTS_ON and resolved.get("build_defects_on") != GROUP_DEFECTS_ON[group]:
        problems.append(f"빌드 DEFECTS_ON {resolved.get('build_defects_on')} 가 군 {group} 과 다르다")
    if problems:
        raise SessionContractError("앱 설정 불일치 — " + "; ".join(problems))
    return resolved


def read_demo_confirmed(dev):
    """앱 패널에서 확정한 시연 설정. (run_id, mask, config_hash). 없거나 지문이 맞지 않으면 SessionContractError."""
    text = dev.read_app_file(DEMO_PATH)
    try:
        c = json.loads(text)["confirmed"] if text else None
    except (json.JSONDecodeError, KeyError, TypeError):
        c = None
    if not c or not isinstance(c.get("mask"), list) or len(c["mask"]) != len(DEFECTS) \
            or not all(isinstance(x, bool) for x in c["mask"]) or config_hash(c["mask"]) != c.get("config_hash"):
        raise SessionContractError("확정된 시연 설정이 없거나 지문이 맞지 않는다")
    return c["run_id"], list(c["mask"]), c["config_hash"]


# ---------------- 근거 타임라인: 리뷰 자료 (인계 v3 5절, 2026-09-25) ----------------
REVIEW_SCHEMA = "lab_review_v1"
REVIEW_MAX_BYTES = 256 * 1024


def _label(rec):
    a = rec.get("action")
    if rec.get("policy_done"):
        return None, "(완료 선언)"
    if a == "포기":
        return None, "(포기)"
    cands = (rec.get("raw_state") or {}).get("candidates") or []
    if isinstance(a, int) and 0 <= a < len(cands):
        line = rec.get("actions", [])[a] if a < len(rec.get("actions", [])) else ""
        return cands[a].get("id"), line.split("] ", 1)[-1]
    return None, "(해석 불가 — 행동 없음)"


def build_review(trace_dir):
    """끝난 런의 리뷰 자료. 설정 지문·정답표(그 런의 실제 결함 설정)·스텝별 화면과 행동. B 신호는 넣지 않는다."""
    d = Path(trace_dir)
    run_id = d.name
    manifest = load_manifest(d)
    summary_path = d / "run_summary_v2.json"
    if manifest is None or not summary_path.exists():
        raise SessionContractError(f"{run_id}: manifest·요약이 없어 리뷰를 만들 수 없다")
    summary = json.loads(summary_path.read_text(encoding="utf-8"))
    if manifest.get("run_id") != run_id or summary.get("run_id") != run_id:
        raise SessionContractError(f"{run_id}: 폴더·manifest·요약의 실행 ID 가 다르다")
    resolved_path = d / "app_resolved.json"
    if resolved_path.exists():
        mask = [bool(x) for x in json.loads(resolved_path.read_text(encoding="utf-8"))["flags"]]
    else:
        mask = [bool((manifest.get("config_mask") or {}).get(k)) for k in DEFECTS]
    steps = []
    for name, phase in (("trace.jsonl", "main"), ("post_complete_trace.jsonl", "post")):
        path = d / name
        if not path.exists():
            continue
        with open(path, encoding="utf-8") as f:
            records = [json.loads(line) for line in f if line.strip()]
        for rec in records:
            chosen, label = _label(rec)
            steps.append({"step": rec.get("global_step", rec["step"]), "phase": phase, "screen": rec["screen"],
                          "chosen_id": chosen, "action_label": label})
    return {"schema": REVIEW_SCHEMA, "run_id": run_id, "purpose": manifest["purpose"], "mode": manifest["mode"],
            "group": manifest["group"], "task": manifest["task"], "result": summary["result"],
            "completion_step": summary.get("completion_step"), "post_steps": summary.get("post_steps", 0),
            "answer_mask": mask, "config_hash": config_hash(mask), "steps": steps}


def export_review(dev, trace_dir):
    """앱 전용 files/lab/review/<run_id>/review.json 으로 보낸다. 같은 내용이면 다시 쓰지 않고, 다른 내용이 있으면 거절한다."""
    doc = build_review(trace_dir)
    text = json.dumps(doc, ensure_ascii=False, sort_keys=True)
    if len(text.encode("utf-8")) > REVIEW_MAX_BYTES:
        raise SessionContractError(f"리뷰 자료가 {REVIEW_MAX_BYTES} 바이트를 넘는다")
    path = f"files/lab/review/{doc['run_id']}/review.json"
    existing = dev.read_app_file(path)
    if existing:
        try:
            same = json.loads(existing) == doc
        except json.JSONDecodeError:
            same = False
        if not same:
            raise SessionContractError(f"{doc['run_id']}: 다른 내용의 리뷰가 이미 있다. 덮어쓰지 않는다")
        return path
    dev.write_app_file(path, text)
    return path
