package com.example.hospitalbooking.lab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * B 일치 시험 (인계 v3 4절). tools/harness/tests/test_shadow_parity.py 가 실제 Python d3/d5/d7 로 만든 고정 fixture 를
 * 읽고, 매 접두 구간마다 Java FrictionMeter 의 세 신호 발화값이 같은지 본다. 과업 밖은 null(해당 없음).
 */
public class FrictionMeterParityTest {

    private static JSONObject fixture() throws Exception {
        InputStream in = FrictionMeterParityTest.class.getClassLoader().getResourceAsStream("lab/shadow_parity/cases.json");
        assertNotNull("fixture 없음: app/src/test/resources/lab/shadow_parity/cases.json", in);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            buf.write(b, 0, n);
        }
        return new JSONObject(new String(buf.toByteArray(), StandardCharsets.UTF_8));
    }

    private static Boolean expected(JSONObject prefix, String signal) throws Exception {
        return prefix.isNull(signal) ? null : prefix.getBoolean(signal);
    }

    @Test
    public void everyPrefixMatchesThePythonPredicates() throws Exception {
        JSONObject fx = fixture();
        JSONArray signals = fx.getJSONArray("signals");
        JSONArray cases = fx.getJSONArray("cases");
        int checked = 0;
        for (int i = 0; i < cases.length(); i++) {
            JSONObject c = cases.getJSONObject(i);
            FrictionMeter meter = new FrictionMeter(c.getString("task"));
            JSONArray frames = c.getJSONArray("frames");
            JSONArray want = c.getJSONArray("expected_prefix");
            for (int k = 0; k < frames.length(); k++) {
                meter.accept(StepFrame.parse(frames.getJSONObject(k).toString()));
                FrictionMeter.Result r = meter.result();
                for (int s = 0; s < signals.length(); s++) {
                    String sig = signals.getString(s);
                    assertEquals(c.getString("name") + " 접두 " + (k + 1) + " " + sig,
                            expected(want.getJSONObject(k), sig), r.fired(sig));
                    checked++;
                }
            }
        }
        assertTrue(checked > 100);
    }

    @Test
    public void answerMaskSelectedTextAndThoughtDoNotChangeTheResult() throws Exception {
        JSONObject c = fixture().getJSONArray("cases").getJSONObject(0);
        FrictionMeter plain = new FrictionMeter(c.getString("task"));
        FrictionMeter noisy = new FrictionMeter(c.getString("task"));
        JSONArray frames = c.getJSONArray("frames");
        for (int k = 0; k < frames.length(); k++) {
            JSONObject f = frames.getJSONObject(k);
            plain.accept(StepFrame.parse(f.toString()));
            JSONObject extra = new JSONObject(f.toString()).put("mask", new JSONArray("[true,true]"))
                    .put("selected_text", "오전 9시").put("thought", "생각");
            noisy.accept(StepFrame.parse(extra.toString()));
        }
        for (String sig : FrictionMeter.SIGNALS) {
            assertEquals(sig, plain.result().fired(sig), noisy.result().fired(sig));
        }
    }

    @Test
    public void malformedFramesAreMeasurementErrorsNotFalse() {
        String[] bad = {"", "{", "{\"schema\":\"other\"}",
                "{\"schema\":\"shadow_frame_v1\",\"run_id\":\"r\",\"seq\":\"x\",\"task\":\"T1\",\"phase\":\"main\"}",
                "{\"schema\":\"shadow_frame_v1\",\"run_id\":\"r\",\"seq\":1,\"task\":\"T1\",\"phase\":\"post_complete\","
                        + "\"step\":1,\"screen\":\"S\",\"modal\":false,\"action\":null,\"source\":null,\"policy_done\":false,"
                        + "\"selected\":[],\"candidates\":[]}"};
        for (String s : bad) {
            try {
                StepFrame.parse(s);
                fail("형식 오류를 받아들였다: " + s);
            } catch (StepFrame.FormatException expected) {
                // 계측 오류로 따로 센다
            }
        }
    }

    @Test
    public void inboxSequencerNeverCountsASeqTwiceAndWaitsForGaps() {
        ShadowTraceInbox.Sequencer q = new ShadowTraceInbox.Sequencer();
        assertEquals(Arrays.asList(1, 2), q.ready(Arrays.asList(2, 1, 4)));       // 4 는 3 이 올 때까지 기다린다
        assertEquals(Integer.valueOf(3), q.waitingFor());
        assertEquals(Arrays.asList(3, 4), q.ready(Arrays.asList(4, 3, 2)));       // 2 는 이미 처리 → 중복
        assertEquals(1, q.duplicates());
        assertEquals(new ArrayList<Integer>(), q.ready(Arrays.asList(1, 2, 3, 4)));
        assertEquals(5, q.duplicates());
        assertEquals(4, q.last());
    }

    @Test
    public void bCoreHasNoAccessToAnswersDatabaseNetworkOrUserFeedback() throws Exception {
        String[] forbidden = {"DefectFlags", "ReservationStore", "BuildConfig.DEFECTS_ON", "anthropic", "HttpURLConnection",
                "java.net.", "Toast", "Vibrator", "Notification", "AccessibilityEvent", "setContentView", "announceFor",
                "ResearchSessionController", "DemoPresetStore"};
        File dir = new File("src/main/java/com/example/hospitalbooking/lab");
        for (String name : new String[]{"FrictionMeter.java", "StepFrame.java", "ShadowTraceInbox.java"}) {
            String src = new String(Files.readAllBytes(new File(dir, name).toPath()), StandardCharsets.UTF_8);
            for (String f : forbidden) {
                assertFalse(name + " 가 " + f + " 에 닿는다", src.contains(f));
            }
        }
    }

    @Test
    public void resultKeepsEvidenceStepsForTheReview() throws Exception {
        FrictionMeter m = new FrictionMeter("T3");
        String[] screens = {"MyReservationsActivity", "ReservationDetailActivity", "MyReservationsActivity",
                "ReservationDetailActivity"};
        for (int i = 0; i < screens.length; i++) {
            m.accept(StepFrame.parse(new JSONObject().put("schema", StepFrame.SCHEMA).put("run_id", "r").put("seq", i + 1)
                    .put("task", "T3").put("phase", "main").put("step", i + 1).put("screen", screens[i]).put("modal", false)
                    .put("action", JSONObject.NULL).put("source", JSONObject.NULL).put("policy_done", false)
                    .put("selected", new JSONArray()).put("candidates", new JSONArray()).toString()));
        }
        List<Integer> ev = m.result().evidence("S7/S8 왕복 신호");
        assertEquals(Arrays.asList(1, 2, 3, 4), ev);
    }
}
