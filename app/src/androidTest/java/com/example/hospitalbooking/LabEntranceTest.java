package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.longClick;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.hospitalbooking.lab.DemoPresetStore;
import com.example.hospitalbooking.lab.LabPanelDialog;
import com.example.hospitalbooking.lab.ResearchSessionController;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A 연구 잠금과 입구 차단 (인계 v3 1절·9절 'A 연구 잠금', '숨은 입구'). 실제 Application·HomeActivity 를 쓴다.
 * 세션 파일을 바꾸고 ResearchSessionController.reinitForTest 로 새 프로세스의 초기화를 흉내 낸다.
 */
@RunWith(AndroidJUnit4.class)
public class LabEntranceTest {
    private Context context;
    private File labDir;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        labDir = new File(context.getFilesDir(), "lab");
        clear();
    }

    @After
    public void tearDown() {
        clear();
        ResearchSessionController.reinitForTest(context);          // 세션 없음 → 연구 모드로 되돌린다
    }

    private void clear() {
        for (String name : new String[]{"session.json", "resolved.json", DemoPresetStore.FILE}) {
            new File(labDir, name).delete();
        }
    }

    private void write(String name, String content) throws Exception {
        labDir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(labDir, name))) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void session(String mode, String phase, String runId) throws Exception {
        write("session.json", new JSONObject().put("schema", ResearchSessionController.SESSION_SCHEMA)
                .put("mode", mode).put("phase", phase).put("run_id", runId == null ? JSONObject.NULL : runId)
                .put("task", "T1").toString());
    }

    private static boolean[] all(boolean v) {
        boolean[] m = new boolean[9];
        Arrays.fill(m, v);
        return m;
    }

    private void storeOppositeDemoCombination(String runId) throws Exception {
        write(DemoPresetStore.FILE, DemoPresetStore.confirmedJson(all(!BuildConfig.DEFECTS_ON), runId, "0").toString());
    }

    private void assertNoEntranceOnTitle() {
        AtomicReference<AccessibilityNodeInfo> info = new AtomicReference<>();
        AtomicReference<Boolean> longClickable = new AtomicReference<>();
        try (ActivityScenario<HomeActivity> s = ActivityScenario.launch(HomeActivity.class)) {
            s.onActivity(a -> {
                View title = a.findViewById(R.id.home_title);
                longClickable.set(title.isLongClickable());
                info.set(title.createAccessibilityNodeInfo());
            });
        }
        assertFalse("연구자 입구가 제목에 붙어 있다", longClickable.get());
        assertFalse(info.get().getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK));
        assertFalse(info.get().isLongClickable());
    }

    @Test
    public void research_withoutSession_usesBuildFlagsAndHasNoEntrance() throws Exception {
        ResearchSessionController.reinitForTest(context);
        assertEquals(ResearchSessionController.Mode.RESEARCH, ResearchSessionController.get().resolution().mode);
        assertArrayEquals(all(BuildConfig.DEFECTS_ON), DefectFlags.snapshot());
        int before = LabPanelDialog.createdCount();
        assertNoEntranceOnTitle();
        assertEquals("연구 모드에서 패널 객체를 만들었다", before, LabPanelDialog.createdCount());
    }

    @Test
    public void research_ignoresAStoredOppositeDemoCombination() throws Exception {
        storeOppositeDemoCombination("demo-old");
        session("RESEARCH", "running", "r-1");
        ResearchSessionController.reinitForTest(context);
        assertArrayEquals(all(BuildConfig.DEFECTS_ON), DefectFlags.snapshot());
        assertNoEntranceOnTitle();
    }

    @Test
    public void damagedSession_isResearch() throws Exception {
        storeOppositeDemoCombination("demo-old");
        write("session.json", "{\"mode\":\"DEMO\"");
        ResearchSessionController.reinitForTest(context);
        assertEquals(ResearchSessionController.Mode.RESEARCH, ResearchSessionController.get().resolution().mode);
        assertArrayEquals(all(BuildConfig.DEFECTS_ON), DefectFlags.snapshot());
    }

    @Test
    public void demoRunning_hasNoEntranceEvenWithAConfirmedSnapshot() throws Exception {
        storeOppositeDemoCombination("demo-7");
        session("DEMO", "running", "demo-7");
        ResearchSessionController.reinitForTest(context);
        assertArrayEquals(all(!BuildConfig.DEFECTS_ON), DefectFlags.snapshot());
        assertNoEntranceOnTitle();
    }

    @Test
    public void demoSetup_longPressOnTitleOpensThePanel() throws Exception {
        session("DEMO", "setup", null);
        ResearchSessionController.reinitForTest(context);
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            onView(withId(R.id.home_title)).perform(longClick());
            onView(withId(R.id.lab_panel_root)).inRoot(isDialog()).check(matches(isDisplayed()));
        }
    }

    @Test
    public void demoSetup_applyConfirmsANewRunAndRestartsAtHome() throws Exception {
        session("DEMO", "setup", null);
        ResearchSessionController.reinitForTest(context);
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            onView(withId(R.id.home_title)).perform(longClick());
            onView(withId(R.id.lab_preset_all_on)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.lab_apply)).inRoot(isDialog()).perform(scrollTo(), click());
            onView(withId(R.id.lab_panel_root)).check(doesNotExist());
            onView(withId(R.id.home_title)).check(matches(isDisplayed()));
        }
        assertArrayEquals(all(true), DefectFlags.snapshot());
        ResearchSessionController.Resolution r = ResearchSessionController.get().resolution();
        assertTrue(r.runId, r.runId.startsWith("demo-"));
        assertEquals(ResearchSessionController.configHash(all(true)), r.configHash);
    }
}
