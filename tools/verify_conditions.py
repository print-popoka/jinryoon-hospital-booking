#!/usr/bin/env python3
"""명세 6절 완료 조건 중 검색으로 확인되는 항목(2, 3, 5, 9, 10)을 검사한다.

    python3 tools/verify_conditions.py

조건 1·4·6·7·8은 실행으로 확인한다: TaskFlowTest(Espresso), tools/adb_walk.py, TalkBack 수동 확인.
"""
import json
import glob
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
os.chdir(ROOT)

INTERACTIVE = {"Button", "ImageButton", "RadioButton", "CheckBox", "EditText", "Spinner",
               "RecyclerView", "ScrollView", "TabLayout", "TabItem", "RadioGroup", "Switch",
               "ToggleButton", "SeekBar", "AppCompatButton", "MaterialButton"}
# 뷰 홀더가 런타임에 contentDescription을 설정하는 항목 레이아웃 (명세 3.2 "목록 항목")
RUNTIME_DESCRIBED = {"item_hospital.xml", "item_reservation.xml", "item_date_cell.xml", "item_time_cell.xml"}
CONTAINERS_WITHOUT_DESC = {"GridLayout"}  # 자식 버튼이 각각 레이블을 가진 순수 컨테이너

failures = []


def report(label, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + label + (f"  [{detail}]" if detail else ""))
    if not ok:
        failures.append(label)


def run(cmd):
    return subprocess.run(cmd, shell=True, capture_output=True, text=True).stdout.strip()


# ---- 조건 2, 3 ----
missing_id, missing_desc, total = [], [], 0
for f in sorted(glob.glob("app/src/main/res/layout/*.xml")):
    name_f = os.path.basename(f)
    text = open(f, encoding="utf-8").read()
    for m in re.finditer(r"<([A-Za-z0-9_.]+)((?:\s+[^<>]*?)?)\s*/?>", text, re.S):
        tag, attrs = m.group(1).split(".")[-1], m.group(2)
        clickable = 'android:clickable="true"' in attrs
        if tag in INTERACTIVE or clickable:
            total += 1
            if 'android:id="@+id/' not in attrs:
                missing_id.append((name_f, tag))
            if ('android:contentDescription=' not in attrs and name_f not in RUNTIME_DESCRIBED
                    and tag not in CONTAINERS_WITHOUT_DESC):
                missing_desc.append((name_f, tag))
report(f"[조건2] 레이아웃 상호작용 요소 {total}개 전부 android:id", not missing_id, str(missing_id))
report("[조건3] contentDescription (항목 레이아웃은 뷰 홀더에서 설정)", not missing_desc, str(missing_desc))
# 뷰 홀더가 실제로 setContentDescription을 호출하는지
for adapter in ["HospitalAdapter", "ReservationAdapter", "DateCellAdapter", "TimeCellAdapter"]:
    src = open(f"app/src/main/java/com/example/hospitalbooking/ui/{adapter}.java", encoding="utf-8").read()
    report(f"[조건3] {adapter}.onBindViewHolder 가 setContentDescription 호출", "setContentDescription(" in src)

# ---- 조건 5 ----
frag = run("grep -rn 'Fragment' app/src/main --include='*.java' --include='*.xml' | grep -v '^\\s*\\*' | grep -vE '//|/\\*|\\* ' || true")
report("[조건5] Fragment 사용 0 (주석 제외)", not frag, frag)

# ---- 조건 9 ----
src = open("app/src/main/java/com/example/hospitalbooking/DefectFlags.java", encoding="utf-8").read()
flags = re.findall(r"public static boolean (D\d_\w+) = (\S+);", src)
gradle = open("app/build.gradle.kts", encoding="utf-8").read()
base_off = re.search(r'create\("base"\)[^}]*"DEFECTS_ON", "false"', gradle, re.S) is not None
# 2026-09-10 Before 빌드 착수 후 조건 9 의 뜻: 결함 분기는 있되 Base 플레이버에서는 아홉 플래그가 전부 꺼진다
report(f"[조건9] DefectFlags 필드 9개가 BuildConfig.DEFECTS_ON 으로 초기화", len(flags) == 9 and all(v == "BuildConfig.DEFECTS_ON" for _, v in flags), flags)
report("[조건9] base 플레이버 DEFECTS_ON = false", base_off)

# ---- 조건 10 ----
kt = run("find app -name '*.kt' -not -path '*/build/*' | wc -l").strip()
report("[조건10] Kotlin 소스 파일 0개", kt == "0", kt)
plugin = run("grep -nE 'kotlin\\(|org.jetbrains.kotlin|kotlin-android|compose' build.gradle.kts app/build.gradle.kts gradle/libs.versions.toml settings.gradle.kts | grep -v 'exclude(group = \"androidx.compose.runtime\")' | grep -v '^\\S*:\\s*//' || true")
report("[조건10] Kotlin 플러그인·Compose 의존성 선언 없음 (제외 규칙만 존재)", not plugin, plugin)
compose_src = run("grep -rli 'compose' app/src || true")
report("[조건10] 소스·리소스에 compose 언급 없음", not compose_src, compose_src)
for flavor in ("base", "before"):
    dependency = subprocess.run(["./gradlew", ":app:dependencies", "--configuration", flavor + "DebugRuntimeClasspath",
                                 "--offline", "--console=plain"], capture_output=True, text=True)
    report(f"[조건10] {flavor} 런타임 클래스패스 조회 성공", dependency.returncode == 0)
    report(f"[조건10] {flavor} Compose 아티팩트 0", dependency.returncode == 0 and "androidx.compose" not in dependency.stdout)

# ---- 부수: 액티비티 8개 ----
acts = re.findall(r'android:name="\.(\w+Activity)"', open("app/src/main/AndroidManifest.xml", encoding="utf-8").read())
registry = json.loads(Path("docs/r2_screen_registry.json").read_text(encoding="utf-8"))
expected = {x["activity"] for x in registry}
report("[조건1] R2 등록 화면과 Activity 24개 일치", len(acts) == len(expected) == 24 and set(acts) == expected, ",".join(acts))
harness = Path("harness/src/main/java/com/example/hospitalharness/HarnessService.java").read_text()
missing_roots = [x for x in registry if f'ACTIVITY_ROOTS.put("{x["root"]}", "{x["activity"]}")' not in harness]
report("[조건1] 전체 화면 root 관측 매핑", not missing_roots, str(missing_roots))

print(f"\n{'ALL PASS' if not failures else str(len(failures)) + ' FAIL'}")
sys.exit(1 if failures else 0)
