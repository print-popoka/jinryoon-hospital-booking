"""예약 DB 읽기 전용 상태 — 부기 2 3항(T3 완주의 실제 취소 확인)과 5항(seed 확인).

기기에는 sqlite3 가 없다(Play Store 이미지 = user 빌드, 2026-09-24 확인). 그래서 앱 uid(run-as)로
플랫폼 SQLite 를 OPEN_READONLY 로 여는 작은 dex(`readonly_query/ReservationQuery.java`)를 app_process 로 돌린다.
쿼리는 dex 안에 고정되어 있고(probe·active·status) 임의 SQL 을 받지 않는다. DB 파일을 복사하지 않는다.
UI 행동(탭 이동·force-stop·재실행)을 더하지 않는다.

DB 증거는 completion_evidence.jsonl 에만 남는다. 에이전트 입력·B·D1~D9 술어에는 가지 않는다.
"""
import hashlib
import json
import os
import shlex
import subprocess
import tempfile
from pathlib import Path

from harness.device import APP

SDK = Path(os.path.expanduser("~/Library/Android/sdk"))
ANDROID_JAR = SDK / "platforms/android-36/android.jar"
D8 = SDK / "build-tools/36.0.0/d8"
SOURCE = Path(__file__).resolve().parent / "readonly_query" / "ReservationQuery.java"
BUILD_DIR = Path(__file__).resolve().parent / "readonly_query" / "build"
DEVICE_DEX = "/data/local/tmp/hb_reservation_query.dex"
DB_PATH = f"/data/data/{APP}/databases/reservations.db"
REQUIRED_COLUMNS = {"_id", "hospital_id", "date", "time", "status"}


class DbQueryError(Exception):
    """조회 자체가 실패했다 (연결·권한·출력 형식). 실행에서는 환경오류다."""


class PrepFailure(Exception):
    """본런을 시작할 수 없다 (seed 실패, ACTIVE 가 1건이 아님, 읽기 전용 조회 수단 없음)."""


def sha256_file(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def build_query_dex():
    """javac(--release 11) + d8 로 dex 를 만든다. 결과는 readonly_query/build/ReservationQuery.dex."""
    BUILD_DIR.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run(["javac", "--release", "11", "-cp", str(ANDROID_JAR), "-d", tmp, str(SOURCE)],
                       check=True, capture_output=True)
        subprocess.run([str(D8), "--min-api", "26", "--lib", str(ANDROID_JAR), "--output", tmp,
                        str(Path(tmp) / "ReservationQuery.class")], check=True, capture_output=True)
        dex = BUILD_DIR / "ReservationQuery.dex"
        dex.write_bytes((Path(tmp) / "classes.dex").read_bytes())
    return dex


class ReservationDb:
    """dev 는 harness.device.Device (sh/shell 을 쓴다)."""

    def __init__(self, dev, dex_path=None):
        self.dev = dev
        self.dex_path = Path(dex_path) if dex_path else None
        self.dex_sha256 = None

    def prepare(self):
        """dex 를 올리고 기기 쪽 해시를 대조한 뒤 읽기 전용 연결과 스키마를 확인한다. 실패하면 PrepFailure."""
        dex = self.dex_path or build_query_dex()
        self.dex_sha256 = sha256_file(dex)
        self.dev.sh("push", str(dex), DEVICE_DEX)
        self.dev.shell(f"chmod 644 {DEVICE_DEX}")
        on_device = self.dev.shell(f"sha256sum {DEVICE_DEX}").split()
        if not on_device or on_device[0] != self.dex_sha256:
            raise PrepFailure(f"조회 dex 해시 불일치: {on_device[:1]} != {self.dex_sha256}")
        try:
            probe = self.probe()
        except DbQueryError as e:
            raise PrepFailure(f"읽기 전용 SQLite 연결 실패: {e}") from e
        if probe.get("readonly") is not True:
            raise PrepFailure("연결이 읽기 전용이 아니다")
        missing = REQUIRED_COLUMNS - set(probe.get("columns") or [])
        if missing:
            raise PrepFailure(f"reservations 스키마에 열이 없다: {sorted(missing)}")
        return probe

    def _run(self, *args):
        inner = f"CLASSPATH={DEVICE_DEX} app_process /system/bin ReservationQuery {DB_PATH} " + " ".join(args)
        out = self.dev.shell(f"run-as {APP} sh -c {shlex.quote(inner)}")
        return parse_output(out)

    def probe(self):
        return self._run("probe")

    def active_rows(self):
        return self._run("active")["rows"]

    def status_of(self, rid):
        """그 _id 의 status. 행이 없으면 None."""
        return self._run("status", str(int(rid)))["status"]


def parse_output(text):
    """app_process 출력의 마지막 JSON 줄. ok 가 아니면 DbQueryError."""
    lines = [line for line in (text or "").splitlines() if line.strip().startswith("{")]
    if not lines:
        raise DbQueryError(f"조회 출력 없음: {text!r:.200}")
    try:
        out = json.loads(lines[-1])
    except json.JSONDecodeError as e:
        raise DbQueryError(f"조회 출력 형식 오류: {lines[-1]!r:.200}") from e
    if not out.get("ok"):
        raise DbQueryError(str(out.get("error")))
    return out


def select_t3_target(db):
    """T3 시작 전 ACTIVE 예약을 정확히 1건 특정한다. 0건·여러 건이면 준비 실패."""
    try:
        rows = db.active_rows()
    except DbQueryError as e:
        raise PrepFailure(f"ACTIVE 조회 실패: {e}") from e
    if len(rows) != 1:
        raise PrepFailure(f"ACTIVE 예약이 1건이 아니다: {len(rows)}건")
    return rows[0]["id"]


class T3CompletionCheck:
    """완료 후보 전이를 본 뒤 같은 예약 ID 의 상태를 읽는다. runner 는 결과의 complete/environment_error 만 본다."""

    def __init__(self, db, reservation_id, before_status="ACTIVE"):
        self.db = db
        self.reservation_id = reservation_id
        self.before_status = before_status

    def check(self, step, transition):
        ev = {"reservation_id": self.reservation_id, "before_status": self.before_status,
              "after_status": None, "query_ok": True, "complete": False, "environment_error": False}
        try:
            ev["after_status"] = self.db.status_of(self.reservation_id)
        except DbQueryError as e:
            ev.update(query_ok=False, environment_error=True, error=str(e))
            return ev
        if ev["after_status"] == "CANCELLED":
            ev["complete"] = True
        elif ev["after_status"] != "ACTIVE":
            ev["environment_error"] = True          # 행 삭제·알 수 없는 상태: 성공이 아니고 계속할 수도 없다
        return ev
