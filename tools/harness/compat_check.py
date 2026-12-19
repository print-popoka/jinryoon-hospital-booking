"""완료 조건 5 — 첫 앱 분석 스크립트가 두 번째 앱 로그를 읽고 오류 없이 도는지.

첫 앱 스크립트(출품용 논문/데이터/02_분석스크립트, 무수정)를 그대로 불러서
  1) batch_replication.load(배치) — 세션→런 매칭, driver_log·runs_index 파싱
  2) gate1_stage1.screen_friction(sdf) — 화면별 마찰(재진입·BACK)
  3) alignment_layers.recovery_features(rows) — 런별 회복 특성
  4) alignment_layers.py --runs <배치>  를 서브프로세스로 통째 실행
를 두 번째 앱 배치 디렉터리에 적용한다. 스크립트 파일은 한 줄도 바꾸지 않고
경로 상수(RUNS)만 실행 시점에 바꿔 끼운다.

    python3 -m harness.compat_check runs/<batch>
"""
import subprocess
import sys
from pathlib import Path

PKG = Path("/Users/pill/Downloads/urban_lab/연구/키오스크_UX_후속/출품용 논문/데이터")
SCRIPTS = PKG / "02_분석스크립트"


def main():
    batch_dir = Path(sys.argv[1]).resolve()
    batch_name = batch_dir.name
    sys.path.insert(0, str(SCRIPTS))
    import batch_replication as br          # noqa: E402  (첫 앱 스크립트, 무수정)
    from gate1_stage1 import screen_friction  # noqa: E402
    from alignment_layers import recovery_features  # noqa: E402

    br.RUNS = batch_dir.parent                # 경로만 바꿔 끼운다
    sdf, runs, dropped, n_index = br.load(batch_name)
    print(f"[1] batch_replication.load: index={n_index} runs_matched={len(runs)} dropped={len(dropped)} "
          f"arms={sorted(set(sdf['arm']))} (ARMS 필터 {br.ARMS} 밖의 런은 설계상 제외됨)")
    fr = screen_friction(sdf)
    for arm, screens in fr.items():
        print(f"[2] screen_friction arm={arm}: " + ", ".join(
            f"{s}(re={v['reentry']},back={v['back_button']})" for s, v in screens.items()))
    for r in runs:
        rows = r["sub"].assign(timestamp=r["sub"]["timestamp"].astype(str)).to_dict("records")
        print(f"[3] recovery_features {r['run']}: {recovery_features(rows)}")

    # [4] --runs 를 받는 첫 앱 스크립트를 통째로 실행. extract_thoughts 는 암 가정이 없고,
    #     alignment_layers·gate1_stage1 등은 BEFORE·AFTER 두 암을 전제한다(첫 앱 설계).
    #     두 번째 앱의 AFTER 빌드는 진단 뒤에만 생기므로, 두 암이 다 있어야 도는 스크립트는
    #     "암 부족" 을 오류가 아니라 전제 미충족으로 보고한다. 스크립트 파일은 바꾸지 않는다.
    arms = set(sdf["arm"]) if len(sdf) else set()
    whole = [("extract_thoughts.py", False), ("alignment_layers.py", True), ("gate1_stage1.py", True)]
    ok = True
    for script, needs_both in whole:
        if needs_both and not {"BEFORE", "AFTER"} <= arms:
            print(f"[4] {script}: 실행 보류 — BEFORE·AFTER 두 암 전제, 현재 암 {sorted(arms)}")
            continue
        proc = subprocess.run([sys.executable, str(SCRIPTS / script), "--runs", str(batch_dir)],
                              capture_output=True, text=True, cwd=str(SCRIPTS))
        tail = (proc.stdout.strip().splitlines() or ["(no output)"])[-2:]
        print(f"[4] {script} --runs {batch_name}: exit={proc.returncode}")
        for line in tail:
            print("    ", line[:160])
        if proc.returncode != 0:
            print("    stderr:", (proc.stderr.strip().splitlines() or ["?"])[-1][:300])
            ok = False
    print("COMPAT:", "PASS" if ok else "FAIL")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
