# 진료온

기초모바일프로그래밍 Term Project. 사용성 결함 9개를 켜고 끌 수 있는 병원 예약 Android 앱과, 앱 밖에서 화면을 읽고 조작하는 접근성 서비스 하네스입니다.

- `app/` 병원 예약 앱 (Java, XML 레이아웃, Activity 24개). 플레이버 `base`는 결함을 끈 빌드, `before`는 결함을 켠 빌드
- `harness/` AccessibilityService 하네스 (별도 APK)
- `tools/` LLM 에이전트 실행기와 완료 판정 (Python)

빌드: `./gradlew :app:assembleBaseDebug :app:assembleBeforeDebug :harness:assembleDebug`
