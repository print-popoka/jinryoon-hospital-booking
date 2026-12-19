package com.example.hospitalbooking.lab;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.example.hospitalbooking.BuildConfig;
import com.example.hospitalbooking.DefectFlags;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

/**
 * 인계 v3 1절 · 부기 2 9항: 연구 모드의 아홉 값은 BuildConfig.DEFECTS_ON 만으로 정한다. 저장된 시연 조합은 읽지 않는다.
 * 세션 파일이 없거나 손상되면 연구 모드다. 시연 입구는 시연 설정·종료 후 상태에서만 열린다.
 */
public class ResearchSessionControllerTest {

    private static final String F9 = "f6f7942f73ffe1047d96abfbbdfd6de61927a0c93d66aa05906a03957f177e27";   // Python config_hash 0/9
    private static final String T9 = "508b5194b96e044488dd1b005311b45b303b93fadd28240ddd7425e44d2e84aa";   // 9/9
    private static final String ALT = "d716928044f1de8305314001f7d629335955b8894e7419271b6182d1f7d9c0d2";  // 1,0,1,0,…

    @After
    public void restoreFlags() {
        DefectFlags.setAll(BuildConfig.DEFECTS_ON);
    }

    private static boolean[] bits(int combo) {
        boolean[] m = new boolean[9];
        for (int i = 0; i < 9; i++) {
            m[i] = ((combo >> i) & 1) == 1;
        }
        return m;
    }

    private static boolean[] all(boolean v) {
        boolean[] m = new boolean[9];
        java.util.Arrays.fill(m, v);
        return m;
    }

    private static String session(String mode, String phase, String runId) throws Exception {
        return new JSONObject().put("schema", ResearchSessionController.SESSION_SCHEMA).put("mode", mode)
                .put("phase", phase).put("run_id", runId).put("task", "T1").toString();
    }

    private static String demo(boolean[] mask, String runId) throws Exception {
        return DemoPresetStore.confirmedJson(mask, runId, "2026-09-25T00:00:00Z").toString();
    }

    @Test
    public void configHashMatchesThePythonHarness() {
        assertEquals(F9, ResearchSessionController.configHash(all(false)));
        assertEquals(T9, ResearchSessionController.configHash(all(true)));
        assertEquals(ALT, ResearchSessionController.configHash(
                new boolean[]{true, false, true, false, true, false, true, false, true}));
    }

    @Test
    public void researchIgnoresAll512StoredCombinationsOnBothBuilds() throws Exception {
        for (boolean build : new boolean[]{false, true}) {
            for (int combo = 0; combo < 512; combo++) {
                String stored = demo(bits(combo), "demo-x");
                for (String s : new String[]{session("RESEARCH", "running", "r1"), null}) {
                    ResearchSessionController.Resolution r = ResearchSessionController.resolve(build, s, stored);
                    assertEquals(ResearchSessionController.Mode.RESEARCH, r.mode);
                    assertArrayEquals("build=" + build + " combo=" + combo, all(build), r.mask);
                    assertFalse(r.entranceAllowed());
                }
            }
        }
    }

    @Test
    public void damagedOrUnknownSessionFallsBackToResearch() throws Exception {
        String stored = demo(all(true), "demo-x");
        String[] bad = {"", "{", "null", "[]", "{\"mode\":\"DEMO\"}", session("demo", "setup", "d"),
                session("DEMO", "paused", "d"), new JSONObject().put("schema", "other").put("mode", "DEMO")
                .put("phase", "setup").toString()};
        for (String s : bad) {
            ResearchSessionController.Resolution r = ResearchSessionController.resolve(false, s, stored);
            assertEquals(s, ResearchSessionController.Mode.RESEARCH, r.mode);
            assertArrayEquals(s, all(false), r.mask);
        }
    }

    @Test
    public void demoSetupUsesTheConfirmedSnapshotOrTheBuildDefault() throws Exception {
        boolean[] m = bits(0b101010101);
        ResearchSessionController.Resolution r =
                ResearchSessionController.resolve(false, session("DEMO", "setup", null), demo(m, "demo-1"));
        assertEquals(ResearchSessionController.Mode.DEMO, r.mode);
        assertArrayEquals(m, r.mask);
        assertTrue(r.entranceAllowed());
        assertArrayEquals(all(true), ResearchSessionController.resolve(true, session("DEMO", "setup", null), null).mask);
    }

    @Test
    public void damagedSnapshotIsNotApplied() throws Exception {
        JSONObject wrongHash = DemoPresetStore.confirmedJson(all(true), "demo-1", "t");
        wrongHash.getJSONObject("confirmed").put("config_hash", F9);
        JSONObject shortMask = DemoPresetStore.confirmedJson(all(true), "demo-1", "t");
        shortMask.getJSONObject("confirmed").put("mask", new JSONArray("[true,true]"));
        for (String bad : new String[]{wrongHash.toString(), shortMask.toString(), "{", "{\"confirmed\":3}"}) {
            ResearchSessionController.Resolution r =
                    ResearchSessionController.resolve(false, session("DEMO", "setup", null), bad);
            assertArrayEquals(bad, all(false), r.mask);
        }
    }

    @Test
    public void demoRunLocksTheEntranceAndNeedsTheSameRunId() throws Exception {
        boolean[] m = bits(7);
        ResearchSessionController.Resolution ok =
                ResearchSessionController.resolve(false, session("DEMO", "running", "demo-7"), demo(m, "demo-7"));
        assertArrayEquals(m, ok.mask);
        assertFalse(ok.entranceAllowed());
        ResearchSessionController.Resolution other =
                ResearchSessionController.resolve(false, session("DEMO", "running", "demo-8"), demo(m, "demo-7"));
        assertArrayEquals(all(false), other.mask);                     // 실행 ID 가 다르면 적용하지 않는다 (PC 가 불일치로 중지)
        assertFalse(other.entranceAllowed());
        assertTrue(ResearchSessionController.resolve(false, session("DEMO", "finished", "demo-7"), demo(m, "demo-7"))
                .entranceAllowed());
    }

    @Test
    public void researchRunIdAndTaskAreKeptForTheResolvedRecord() throws Exception {
        ResearchSessionController.Resolution r =
                ResearchSessionController.resolve(true, session("RESEARCH", "running", "before_T1_03"), null);
        assertEquals("before_T1_03", r.runId);
        assertEquals("running", r.phase);
        ResearchSessionController.Resolution none = ResearchSessionController.resolve(true, null, null);
        assertNull(none.runId);
    }

    @Test
    public void defectFlagsEntryPointAppliesAndReportsNineValues() {
        boolean[] m = bits(0b100000001);
        DefectFlags.applySession(m);
        assertArrayEquals(m, DefectFlags.snapshot());
        assertTrue(DefectFlags.D1_DISABLED_DATE_LABEL_SAME);
        assertFalse(DefectFlags.D5_CANCEL_POSITION_INCONSISTENT);
        assertTrue(DefectFlags.D9_SLOT_LABELS_IDENTICAL);
        try {
            DefectFlags.applySession(new boolean[8]);
            fail("아홉 개가 아니면 거부해야 한다");
        } catch (IllegalArgumentException expected) {
            // 기대한 예외
        }
    }
}
