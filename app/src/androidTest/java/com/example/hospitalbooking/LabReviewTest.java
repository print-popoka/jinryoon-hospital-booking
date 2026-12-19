package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.longClick;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.hospitalbooking.lab.FrictionMeter;
import com.example.hospitalbooking.lab.ResearchSessionController;
import com.example.hospitalbooking.lab.ReviewRepository;
import com.example.hospitalbooking.lab.TimelineView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 근거 타임라인 (인계 v3 5절): 시연 종료 뒤 패널에서 끝난 실행의 설정 지문·정답표·화면·행동·신호·근거 스텝을 본다.
 * 리뷰 자료는 PC 가 보낸 review.json, 신호는 앱이 계산한 state.json 이다. 둘 다 합성 자료.
 */
@RunWith(AndroidJUnit4.class)
public class LabReviewTest {
    private static final String RUN = "demo-20260925-010203";
    private static final String S1 = "HomeActivity";
    private static final String S5 = "SymptomInputActivity";
    private static final String S6 = "ConfirmActivity";

    private Context context;
    private File labDir;

    @Before
    public void setUp() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        labDir = new File(context.getFilesDir(), "lab");
        clear();
    }

    @After
    public void tearDown() {
        clear();
        ResearchSessionController.reinitForTest(context);
    }

    private void clear() {
        new File(labDir, "session.json").delete();
        new File(labDir, "resolved.json").delete();
        deleteTree(new File(labDir, "review"));
        deleteTree(new File(labDir, "shadow"));
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) {
                deleteTree(k);
            }
        }
        f.delete();
    }

    private void write(String rel, String content) throws Exception {
        File f = new File(labDir, rel);
        f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static JSONObject step(int n, String phase, String screen, String id, String label) throws Exception {
        return new JSONObject().put("step", n).put("phase", phase).put("screen", screen)
                .put("chosen_id", id == null ? JSONObject.NULL : id).put("action_label", label);
    }

    private void finishedDemoWithReview(boolean withState) throws Exception {
        write("session.json", new JSONObject().put("schema", ResearchSessionController.SESSION_SCHEMA)
                .put("mode", "DEMO").put("phase", "finished").put("run_id", RUN).put("task", "T1").toString());
        boolean[] mask = new boolean[9];
        mask[2] = true;                                            // D3 만 켠 시연
        JSONArray answer = new JSONArray();
        for (boolean b : mask) {
            answer.put(b);
        }
        JSONArray steps = new JSONArray().put(step(1, "main", S1, "dept_internal", "내과 진료 예약"));
        for (int i = 2; i <= 5; i++) {
            steps.put(step(i, "main", S5, "symptom_next", "다음. 예약 내용 확인으로 이동"));
        }
        steps.put(step(6, "main", S6, null, "(완료 선언)")).put(step(7, "post", S6, "header_back", "뒤로"));
        write("review/" + RUN + "/review.json", new JSONObject().put("schema", ReviewRepository.SCHEMA)
                .put("run_id", RUN).put("purpose", "demo").put("mode", "DEMO").put("group", "DEMO").put("task", "T1")
                .put("result", "완료").put("completion_step", 6).put("post_steps", 1).put("answer_mask", answer)
                .put("config_hash", ResearchSessionController.configHash(mask)).put("steps", steps).toString());
        if (withState) {
            JSONObject signals = new JSONObject()
                    .put(FrictionMeter.S5_STUCK, new JSONObject().put("applicable", true).put("fired", true)
                            .put("evidence_steps", new JSONArray("[2,3,4,5]")).put("pending", false))
                    .put(FrictionMeter.ROUND_TRIP, new JSONObject().put("applicable", false).put("fired", JSONObject.NULL)
                            .put("evidence_steps", new JSONArray()).put("pending", false))
                    .put(FrictionMeter.REPEAT_NO_RESPONSE, new JSONObject().put("applicable", true).put("fired", false)
                            .put("evidence_steps", new JSONArray()).put("pending", false));
            write("shadow/" + RUN + "/state.json", new JSONObject().put("schema", "shadow_state_v1").put("run_id", RUN)
                    .put("task", "T1").put("last_seq", 6).put("frames", 6).put("duplicates", 0).put("foreign", 0)
                    .put("waiting_for", JSONObject.NULL).put("errors", new JSONArray()).put("signals", signals).toString());
        }
        ResearchSessionController.reinitForTest(context);
    }

    private void openPanel() {
        onView(withId(R.id.home_title)).perform(longClick());
        onView(withId(R.id.lab_panel_root)).inRoot(isDialog()).check(matches(isDisplayed()));
    }

    @Test
    public void finishedDemo_showsModeFingerprintAnswerSignalsTimelineAndEvidence() throws Exception {
        finishedDemoWithReview(true);
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            openPanel();
            onView(withId(R.id.lab_review_mode)).inRoot(isDialog())
                    .check(matches(allOf(isDisplayed(), withText(containsString("시연 기록")))))
                    .check(matches(withText(containsString(RUN))));
            boolean[] d3 = new boolean[9];
            d3[2] = true;
            onView(withId(R.id.lab_review_config)).inRoot(isDialog())
                    .check(matches(withText(containsString(ResearchSessionController.configHash(d3).substring(0, 12)))));
            onView(withId(R.id.lab_review_answer)).inRoot(isDialog()).check(matches(withText(containsString("D3"))));
            onView(withId(R.id.lab_review_signals)).inRoot(isDialog())
                    .check(matches(hasDescendant(withText(containsString(FrictionMeter.S5_STUCK + " · 발화 · 근거 2, 3, 4, 5")))))
                    .check(matches(hasDescendant(withText(containsString(FrictionMeter.ROUND_TRIP + " · 해당 없음")))))
                    .check(matches(hasDescendant(withText(containsString(FrictionMeter.REPEAT_NO_RESPONSE + " · 미발화")))));
            onView(withId(R.id.lab_timeline)).inRoot(isDialog()).perform(scrollTo()).check(matches(isDisplayed()));
            AtomicInteger rows = new AtomicInteger();
            AtomicReference<String> desc = new AtomicReference<>();
            AtomicReference<TimelineView> timeline = new AtomicReference<>();
            onView(withId(R.id.lab_evidence)).inRoot(isDialog())
                    .check((v, e) -> rows.set(((RecyclerView) v).getAdapter().getItemCount()));
            onView(withId(R.id.lab_timeline)).inRoot(isDialog()).check((v, e) -> {
                desc.set(String.valueOf(v.getContentDescription()));
                timeline.set((TimelineView) v);
            });
            assertEquals(7, rows.get());                                          // 주과업 6 + 완료 뒤 1
            assertTrue(desc.get(), desc.get().contains("주과업 6") && desc.get().contains("완료 뒤 1")
                    && desc.get().contains("근거 4"));
            long deadline = System.currentTimeMillis() + 3000;                     // 애니메이션을 꺼도, 켜도 끝에는 전부 보인다
            while (timeline.get().progress() < 1f && System.currentTimeMillis() < deadline) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            }
            assertEquals(1f, timeline.get().progress(), 0f);
        }
    }

    @Test
    public void finishedDemo_withoutBState_saysNoDataNotNotFired() throws Exception {
        finishedDemoWithReview(false);
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            openPanel();
            onView(withId(R.id.lab_review_signals)).inRoot(isDialog())
                    .check(matches(hasDescendant(withText(containsString(FrictionMeter.S5_STUCK + " · 데이터 없음")))));
        }
    }

    @Test
    public void demoSetup_withoutRuns_saysThereIsNothingToReview() throws Exception {
        write("session.json", new JSONObject().put("schema", ResearchSessionController.SESSION_SCHEMA)
                .put("mode", "DEMO").put("phase", "setup").put("run_id", JSONObject.NULL).put("task", "T1").toString());
        ResearchSessionController.reinitForTest(context);
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            openPanel();
            onView(withId(R.id.lab_tab_review)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.lab_review_empty)).inRoot(isDialog()).check(matches(isDisplayed()));
        }
    }
}
