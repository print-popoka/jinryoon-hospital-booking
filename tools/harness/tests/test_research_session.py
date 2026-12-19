"""인계 v3 2.4 — 세션 manifest 와 빌드 정체성. 실제 APK(기준 복사본)의 BuildConfig 를 dexdump 로 읽는다."""
import unittest
from pathlib import Path

from harness.research_session import (SessionContractError, apk_build_config, build_manifest, config_hash,
                                      expected_mask, parse_build_config, verify_research_ready)

S0_APKS = Path(__file__).resolve().parents[3] / "verification/v3/baseline_S0/apks"

DEXDUMP_SAMPLE = """
  Class descriptor  : 'Lcom/example/hospitalbooking/BuildConfig;'
      name          : 'DEFECTS_ON'
      type          : 'Z'
      value         : true
      name          : 'FLAVOR'
      value         : "before"
  Class descriptor  : 'Lcom/example/hospitalbooking/Other;'
      name          : 'DEFECTS_ON'
      value         : false
"""


def ident(defects_on, same=True):
    return {"apk_sha256": "a" * 64, "installed_sha256": "a" * 64 if same else "b" * 64, "defects_on": defects_on}


class BuildConfigTest(unittest.TestCase):
    def test_parse_reads_only_the_build_config_class(self):
        self.assertEqual({"DEFECTS_ON": True, "FLAVOR": "before"}, parse_build_config(DEXDUMP_SAMPLE))

    @unittest.skipUnless((S0_APKS / "app-base-debug.apk").exists(), "기준 APK 복사본 없음")
    def test_real_apks_report_their_flavor_and_defect_switch(self):
        base = apk_build_config(S0_APKS / "app-base-debug.apk")
        before = apk_build_config(S0_APKS / "app-before-debug.apk")
        self.assertEqual(("base", False), (base["FLAVOR"], base["DEFECTS_ON"]))
        self.assertEqual(("before", True), (before["FLAVOR"], before["DEFECTS_ON"]))


class _ShellDev:
    OUT = {"wm user-rotation": "lock 0", "settings get system font_scale": "1.0", "wm size": "Physical size: 1280x2856",
           "wm density": "Physical density: 480", "getprop persist.sys.timezone": "Asia/Seoul",
           "getprop ro.build.version.sdk": "36", "getprop ro.product.model": "sdk_gphone64_arm64",
           "settings get global window_animation_scale": "0", "settings get global transition_animation_scale": "0",
           "settings get global animator_duration_scale": "0",
           "settings get secure default_input_method": "com.google.android.inputmethod.latin/.LatinIME",
           "am get-config": "config: mcc310-mnc260-en-rUS-ldltr-sw427dp-w427dp-h952dp-normal-long-notround-nowidecg"
                            "-lowdr-port-notnight-xxhdpi-finger-keysexposed-qwerty-navexposed-dpad-2856x1280-v36\n"
                            "abi: arm64-v8a",
           "settings get secure show_ime_with_hard_keyboard": "0",
           "settings get global always_finish_activities": "null"}

    def shell(self, cmd):
        return self.OUT.get(cmd, "") + "\n"


class DeviceConditionTest(unittest.TestCase):
    def test_records_orientation_and_font_scale_as_facts_only(self):
        from harness.research_session import device_conditions
        d = device_conditions(_ShellDev())
        self.assertEqual(("portrait", "lock 0", 1.0), (d["orientation"], d["user_rotation"], d["font_scale"]))
        self.assertEqual(("1280x2856", 480, "Asia/Seoul", 36), (d["screen_size"], d["density"], d["timezone"], d["api"]))
        # 실제 키보드가 드러나 있으면 화면 키보드 대신 IME 도구막대가 뜬다 (2026-09-28 검수: 9/25 채취와 다른 조건)
        self.assertEqual(("qwerty", "keysexposed", "0"), (d["keyboard"], d["keys"], d["show_ime_with_hard_keyboard"]))
        self.assertEqual(("en-US", "null"), (d["locale"], d["always_finish_activities"]))
        m = build_manifest("research", "RESEARCH", "BASE", "T1", "r", "b", ident(False), {}, "llm", device=d)
        self.assertEqual(d, m["device"])
        self.assertTrue(m["mask_verified"])                     # 기록일 뿐 검증 조건에 들어가지 않는다


class ManifestTest(unittest.TestCase):
    def test_mask_is_verified_only_when_build_install_and_group_agree(self):
        m = build_manifest("research", "RESEARCH", "BEFORE", "T1", "r", "b", ident(True), {}, "llm")
        self.assertTrue(m["mask_verified"])
        self.assertEqual(config_hash(expected_mask("BEFORE")), m["config_hash"])
        verify_research_ready(m)
        for bad in (build_manifest("research", "RESEARCH", "BEFORE", "T1", "r", "b", ident(False), {}, "llm"),
                    build_manifest("research", "RESEARCH", "BEFORE", "T1", "r", "b", ident(True, same=False), {}, "llm"),
                    build_manifest("research", "DEMO", "BEFORE", "T1", "r", "b", ident(True), {}, "llm")):
            with self.assertRaises(SessionContractError):
                verify_research_ready(bad)

    def test_unknown_values_are_rejected(self):
        with self.assertRaises(SessionContractError):
            build_manifest("official", "RESEARCH", "BASE", "T1", "r", "b", ident(False), {}, "llm")
        with self.assertRaises(SessionContractError):
            expected_mask("AFTER")


if __name__ == "__main__":
    unittest.main()
