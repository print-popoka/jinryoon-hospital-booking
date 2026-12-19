#!/bin/sh
# 시연용 AI 기록 (LLM 정책, 동결 뒤 별도 배치 hb_demo). 본실행이 아니며 정식·검증 detect 는 demo 런을 거절한다.
# 결함 조합은 사람이 앱 패널에서 확정한다 (인계 v3 1절 표 'DEMO 설정', 5절). 런마다
#   1) 앱 데이터를 지우고 시연 설정 상태로 연다 (--demo-setup --clear-app, 예약 DB 도 새로)
#   2) 연구자가 제목을 길게 눌러 패널에서 조합을 적용한다 (새 실행 ID·설정 지문이 이때 정해진다)
#   3) 앱이 확정한 실행 ID·지문으로 한 런을 돌린다 (--run-id auto; 어긋나면 첫 정책 호출 전에 멈춘다).
#      T2·T3 는 확정 뒤 seed 로 예약 하나를 심고 읽기 전용 조회로 확인한 뒤 시작한다.
# 2026-09-25: A·C 에 맞게 고침. 전에는 군(BASE/BEFORE)·고정 run-id·런마다 --clear-app 이라 앱의 확정 설정을 지워 돌 수 없었다.
# demo 결과를 9개 기준 재현율·오탐률로 표시하지 않는다 (인계 v3 2.4).
set -e
cd "$(dirname "$0")"
APK=../app/build/outputs/apk/base/debug/app-base-debug.apk
python3 -m harness.runner --demo-setup --app-apk "$APK"          # 설치 (이후 런은 --no-install)
for task in T1 T2 T3; do
  for combo in "0/9 (결함 없음)" "9/9 (결함 전부)"; do
    python3 -m harness.runner --demo-setup --clear-app --no-install --task "$task"
    printf '앱 제목을 길게 눌러 패널에서 [%s] 를 적용하고 홈이 다시 뜨면 Enter (과업 %s): ' "$combo" "$task"
    read _
    seed=""
    [ "$task" != T1 ] && seed="--seed"
    python3 -m harness.runner --purpose demo --policy llm --task "$task" --group DEMO --batch hb_demo \
      --run-id auto --no-install $seed
  done
done
python3 -m harness.validate ../runs/hb_demo
