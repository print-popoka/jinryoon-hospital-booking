package com.example.hospitalbooking.lab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

/**
 * 근거 타임라인 (인계 v3 5절): 가져온 리뷰 자료의 검증과, 데이터 없음·계측 오류·미발화·해당 없음·판정 불가의 구분.
 * 신호 수를 결함 개수나 재현율로 바꾸어 부르지 않는다.
 */
public class ReviewRepositoryTest {

    private static boolean[] all(boolean v) {
        boolean[] m = new boolean[9];
        Arrays.fill(m, v);
        return m;
    }

    static JSONObject review(String runId, String task, int mainSteps) throws Exception {
        JSONArray steps = new JSONArray();
        for (int i = 1; i <= mainSteps; i++) {
            steps.put(new JSONObject().put("step", i).put("phase", "main").put("screen", "SymptomInputActivity")
                    .put("chosen_id", "symptom_pain").put("action_label", "증상 통증"));
        }
        return new JSONObject().put("schema", ReviewRepository.SCHEMA).put("run_id", runId).put("purpose", "demo")
                .put("mode", "DEMO").put("group", "DEMO").put("task", task).put("result", "포기")
                .put("completion_step", JSONObject.NULL).put("post_steps", 0)
                .put("answer_mask", ResearchSessionController.toJson(all(true)))
                .put("config_hash", ResearchSessionController.configHash(all(true))).put("steps", steps);
    }

    static JSONObject state(String runId, int lastSeq, boolean fired, boolean pending, JSONArray errors) throws Exception {
        JSONObject signals = new JSONObject()
                .put(FrictionMeter.S5_STUCK, new JSONObject().put("applicable", true).put("fired", fired)
                        .put("evidence_steps", new JSONArray("[1,2,3,4]")).put("pending", false))
                .put(FrictionMeter.ROUND_TRIP, new JSONObject().put("applicable", false).put("fired", JSONObject.NULL)
                        .put("evidence_steps", new JSONArray()).put("pending", false))
                .put(FrictionMeter.REPEAT_NO_RESPONSE, new JSONObject().put("applicable", true).put("fired", false)
                        .put("evidence_steps", new JSONArray()).put("pending", pending));
        return new JSONObject().put("schema", "shadow_state_v1").put("run_id", runId).put("last_seq", lastSeq)
                .put("frames", lastSeq).put("duplicates", 0).put("foreign", 0).put("waiting_for", JSONObject.NULL)
                .put("errors", errors).put("signals", signals);
    }

    private static String status(List<ReviewRepository.SignalView> v, String name) {
        for (ReviewRepository.SignalView s : v) {
            if (s.name.equals(name)) {
                return s.status;
            }
        }
        throw new AssertionError(name);
    }

    @Test
    public void validReviewParsesWithAnswerMaskAndSteps() throws Exception {
        ReviewRepository.Review r = ReviewRepository.parseReview(review("demo-1", "T1", 4).toString(), "demo-1");
        assertEquals("demo-1", r.runId);
        assertEquals(4, r.steps.size());
        assertTrue(r.answerMask()[8]);
        assertEquals("시연 기록", ReviewRepository.modeLabel(r.purpose));
    }

    @Test
    public void reviewWithWrongSchemaRunIdOrFingerprintIsRejected() throws Exception {
        JSONObject wrongHash = review("demo-1", "T1", 1).put("config_hash", ResearchSessionController.configHash(all(false)));
        String[] bad = {"{", review("demo-1", "T1", 1).put("schema", "x").toString(), wrongHash.toString(),
                review("demo-2", "T1", 1).toString(), review("demo-1", "T1", 1).put("answer_mask", new JSONArray("[1]")).toString()};
        for (String s : bad) {
            try {
                ReviewRepository.parseReview(s, "demo-1");
                fail("받아들였다: " + s);
            } catch (IllegalArgumentException expected) {
                // 다른 실행을 덮어쓰거나 잘못 보이지 않는다
            }
        }
    }

    @Test
    public void signalStatesAreKeptApart() throws Exception {
        ReviewRepository.Review r = ReviewRepository.parseReview(review("demo-1", "T1", 4).toString(), "demo-1");
        List<ReviewRepository.SignalView> none = ReviewRepository.signals(null, r);
        assertEquals("데이터 없음", status(none, FrictionMeter.S5_STUCK));
        List<ReviewRepository.SignalView> ok = ReviewRepository.signals(state("demo-1", 4, true, false, new JSONArray()).toString(), r);
        assertEquals("발화", status(ok, FrictionMeter.S5_STUCK));
        assertEquals("해당 없음", status(ok, FrictionMeter.ROUND_TRIP));
        assertEquals("미발화", status(ok, FrictionMeter.REPEAT_NO_RESPONSE));
        List<ReviewRepository.SignalView> pending = ReviewRepository.signals(state("demo-1", 4, false, true, new JSONArray()).toString(), r);
        assertEquals("판정 대기", status(pending, FrictionMeter.REPEAT_NO_RESPONSE));
        List<ReviewRepository.SignalView> error = ReviewRepository.signals(
                state("demo-1", 4, true, false, new JSONArray("[\"형식 오류 seq 2\"]")).toString(), r);
        assertEquals("계측 오류", status(error, FrictionMeter.S5_STUCK));
        List<ReviewRepository.SignalView> missing = ReviewRepository.signals(state("demo-1", 3, true, false, new JSONArray()).toString(), r);
        assertEquals("계측 오류", status(missing, FrictionMeter.S5_STUCK));        // 전송 누락은 정상 미발화가 아니다
        List<ReviewRepository.SignalView> other = ReviewRepository.signals(state("demo-9", 4, true, false, new JSONArray()).toString(), r);
        assertEquals("계측 오류", status(other, FrictionMeter.S5_STUCK));
        ReviewRepository.Review empty = ReviewRepository.parseReview(review("demo-1", "T1", 0).toString(), "demo-1");
        assertEquals("판정 불가", status(ReviewRepository.signals(null, empty), FrictionMeter.S5_STUCK));
        assertEquals(Arrays.asList(1, 2, 3, 4), ok.get(0).evidence);
    }
}
