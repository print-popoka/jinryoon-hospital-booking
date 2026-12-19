package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.longClick;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.Visibility.GONE;
import static androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isSelected;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withTagValue;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.text.LineBreakConfig;
import android.os.Build;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.example.hospitalbooking.data.HospitalData;
import com.example.hospitalbooking.data.HospitalRepository;
import com.example.hospitalbooking.data.LocalAccountStore;
import com.example.hospitalbooking.data.ReservationStore;
import com.example.hospitalbooking.data.ScenarioClock;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Department;
import com.example.hospitalbooking.data.model.Hospital;
import com.example.hospitalbooking.data.model.VisitType;
import com.example.hospitalbooking.lab.ResearchSessionController;
import com.example.hospitalbooking.ui.BookingDraft;
import com.google.android.material.button.MaterialButton;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 2026-09-28 실화면 검수에서 확인한 R2 공통 UI 문제의 회귀 시험 (증거: verification/r2/ux_review_20260928).
 * 결함 아홉의 분기는 다루지 않는다. Base 형태가 필요한 시험은 DefectFlags 를 모두 끄고, 끝나면 세션을 되돌린다.
 */
@RunWith(AndroidJUnit4.class)
public class R2UxPolishTest {
    private static final String STEPS = "진료 내용 · 일정 · 환자·증상 · 확인";

    private Context context;
    private SharedPreferences prefs;
    private Map<String, ?> previousAccount;
    private File session;
    private byte[] previousSession;
    private Department department;
    private Hospital hospital;
    private LocalDate date;
    private String time;

    @Before
    public void setUp() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        prefs = context.getSharedPreferences("r2_demo_account", Context.MODE_PRIVATE);
        previousAccount = prefs.getAll();
        session = new File(context.getFilesDir(), "lab/session.json");
        previousSession = session.exists() ? Files.readAllBytes(session.toPath()) : null;
        HospitalData data = HospitalRepository.get(context);
        Schedule schedule = new Schedule(data, ScenarioClock.now());
        department = data.findDepartment("internal");
        hospital = data.hospitalsIn("internal").get(0);
        date = schedule.earliestAvailable(hospital);
        Set<String> taken = schedule.unavailableSlots(hospital, date,
                ReservationStore.get(context).reservedTimes(hospital.id(), date));
        for (String t : schedule.slotTimes()) {
            if (!taken.contains(t)) {
                time = t;
                break;
            }
        }
        assertTrue(time != null);
    }

    @After
    public void tearDown() throws Exception {
        SharedPreferences.Editor edit = prefs.edit().clear();
        for (Map.Entry<String, ?> e : previousAccount.entrySet()) {
            if (e.getValue() instanceof String) edit.putString(e.getKey(), (String) e.getValue());
            else if (e.getValue() instanceof Boolean) edit.putBoolean(e.getKey(), (Boolean) e.getValue());
            else throw new AssertionError("Unexpected demo-account value type");
        }
        assertTrue(edit.commit());
        if (previousSession == null) Files.deleteIfExists(session.toPath());
        else Files.write(session.toPath(), previousSession);
        ResearchSessionController.reinitForTest(context);
    }

    private void mode(String mode) throws Exception {
        File parent = session.getParentFile();
        if (!parent.isDirectory()) assertTrue(parent.mkdirs());
        String value = "{\"schema\":\"lab_session_v1\",\"mode\":\"" + mode
                + "\",\"phase\":\"setup\",\"task\":\"T1\",\"run_id\":null}";
        Files.write(session.toPath(), value.getBytes(StandardCharsets.UTF_8));
        ResearchSessionController.reinitForTest(context);
    }

    private BookingDraft withHospital() {
        return BookingDraft.forDepartment(department).withHospital(hospital);
    }

    private static int enabledColor(ColorStateList tint) {
        return tint.getColorForState(new int[]{android.R.attr.state_enabled}, tint.getDefaultColor());
    }

    private Intent screen(Class<?> activity, BookingDraft draft) {
        return new Intent(context, activity).putExtra(BaseActivity.EXTRA_DRAFT, draft);
    }

    private void enter(int id, String value) {
        onView(withId(id)).perform(scrollTo(), replaceText(value), closeSoftKeyboard());
    }

    // ---------- S4 Base 오류가 상태 문장을 가리지 않는다 (검수 010) ----------

    @Test
    public void s4BaseErrorDoesNotClipTheStatusLine() {
        DefectFlags.setAll(false);
        try (ActivityScenario<Activity> ignored = ActivityScenario.launch(
                screen(TimeSelectActivity.class, withHospital().withDate(date)))) {
            onView(withId(R.id.time_next)).perform(click());
            onView(withId(R.id.time_error)).check(matches(isCompletelyDisplayed()));
            onView(withId(R.id.time_selected_label)).check((view, missing) -> {
                if (view.getVisibility() == View.VISIBLE) {
                    assertTrue("상태 문장이 잘려 보인다", isCompletelyDisplayed().matches(view));
                }
            });
            onView(withTagValue(is(time))).perform(scrollTo(), click());
            onView(withId(R.id.time_error)).check(matches(withEffectiveVisibility(GONE)));
            onView(withId(R.id.time_selected_label)).check(matches(isCompletelyDisplayed()));
        }
    }

    // ---------- 하단 탭은 모든 탭 화면에서 같은 전체 폭 (검수 000·002·032·047) ----------

    private <A extends Activity> void assertFullWidthNavigation(Class<A> activity) {
        try (ActivityScenario<A> scenario = ActivityScenario.launch(activity)) {
            scenario.onActivity(a -> {
                View nav = (View) a.findViewById(R.id.nav_home).getParent();
                assertEquals(activity.getSimpleName(), a.findViewById(android.R.id.content).getWidth(), nav.getWidth());
            });
        }
    }

    @Test
    public void tabScreensDrawTheSameFullWidthNavigation() {
        assertFullWidthNavigation(HomeActivity.class);
        assertFullWidthNavigation(HospitalListActivity.class);
        assertFullWidthNavigation(MyReservationsActivity.class);
        assertFullWidthNavigation(MyPageActivity.class);
        assertFullWidthNavigation(VisitHistoryActivity.class);
    }

    // ---------- Base 확정 버튼 설명은 R2 도착 화면을 말한다 (검수 030·037) ----------

    @Test
    public void confirmButtonDescriptionNamesTheReceiptScreen() {
        DefectFlags.setAll(false);
        assertEquals("예약 확정. 저장하고 예약 안내로 이동", context.getString(R.string.cd_confirm_submit));
        assertEquals("변경 확정. 저장하고 예약 안내로 이동", context.getString(R.string.cd_confirm_submit_reschedule));
        BookingDraft full = withHospital().withDate(date).withTime(time)
                .withVisitDetails(VisitType.FIRST, Collections.singletonList("통증"), "");
        try (ActivityScenario<Activity> ignored = ActivityScenario.launch(screen(ConfirmActivity.class, full))) {
            onView(withId(R.id.confirm_submit))
                    .check(matches(withContentDescription("예약 확정. 저장하고 예약 안내로 이동")));
        }
    }

    // ---------- 예약 단계 표시는 한 가지 단계 모델이고 현재 단계를 강조한다 (검수 005·007·012·013) ----------

    private void assertProgress(Intent intent, int viewId, String current) {
        try (ActivityScenario<Activity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(a -> {
                TextView view = a.findViewById(viewId);
                assertNotNull(current + " 단계 표시가 없다", view);
                CharSequence text = view.getText();
                assertEquals(STEPS, text.toString().replaceAll("\\s+", " ").trim());
                assertTrue(current + " 단계 강조가 없다", text instanceof Spanned);
                Spanned spanned = (Spanned) text;
                int start = text.toString().indexOf(current);
                boolean bold = false;
                for (StyleSpan span : spanned.getSpans(start, start + current.length(), StyleSpan.class)) {
                    bold |= span.getStyle() == Typeface.BOLD && spanned.getSpanStart(span) <= start
                            && spanned.getSpanEnd(span) >= start + current.length();
                }
                assertTrue(current + " 단계 강조가 없다", bold);
            });
        }
    }

    @Test
    public void bookingStepIndicatorUsesOneStepModel() {
        BookingDraft draft = withHospital();
        assertProgress(screen(VisitItemActivity.class, draft), R.id.visit_progress, "진료 내용");
        assertProgress(screen(DateSelectActivity.class, draft), R.id.date_progress, "일정");
        assertProgress(screen(TimeSelectActivity.class, draft.withDate(date)), R.id.time_progress, "일정");
        assertProgress(screen(PatientSelectActivity.class, draft.withDate(date).withTime(time)),
                R.id.patient_progress, "환자·증상");
        assertProgress(screen(SymptomInputActivity.class, draft.withDate(date).withTime(time)),
                R.id.symptom_progress, "환자·증상");
    }

    // ---------- 새 화면은 주 행동 하나만 채운 버튼으로 보인다 (검수 003·031·040·047) ----------

    @Test
    public void serviceScreensKeepOnePrimaryAction() {
        try (ActivityScenario<Activity> scenario = ActivityScenario.launch(
                screen(HospitalDetailActivity.class, withHospital()))) {
            scenario.onActivity(a -> {
                int brand = ContextCompat.getColor(a, R.color.primary);
                MaterialButton primary = a.findViewById(R.id.hospital_book);
                MaterialButton secondary = a.findViewById(R.id.hospital_doctor_item);
                assertEquals(brand, enabledColor(primary.getBackgroundTintList()));
                assertNotEquals("본문 보조 버튼이 주 행동과 같은 모양이다", brand,
                        enabledColor(secondary.getBackgroundTintList()));
                assertTrue(secondary.getStrokeWidth() > 0);
            });
        }
    }

    // ---------- 체험 계정 삭제 확인은 안내 버튼 아래에, 위험 행동 색으로 (검수 073) ----------

    @Test
    public void accountDeletionConfirmationOpensBelowItsTrigger() throws Exception {
        mode("DEMO");
        assertTrue(prefs.edit().clear().commit());
        new LocalAccountStore(context).create("Test Patient", "test_patient", "demo-only-123");
        try (ActivityScenario<AccountSettingsActivity> scenario = ActivityScenario.launch(AccountSettingsActivity.class)) {
            onView(withId(R.id.settings_delete_expand)).perform(scrollTo(), click());
            onView(withId(R.id.settings_delete_confirm)).perform(scrollTo()).check(matches(isDisplayed()));
            scenario.onActivity(a -> {
                View trigger = a.findViewById(R.id.settings_delete_expand);
                MaterialButton delete = a.findViewById(R.id.settings_delete_confirm);
                int[] triggerAt = new int[2];
                int[] deleteAt = new int[2];
                trigger.getLocationInWindow(triggerAt);
                delete.getLocationInWindow(deleteAt);
                assertTrue("삭제 확인이 안내 버튼보다 위에 펼쳐진다", deleteAt[1] >= triggerAt[1] + trigger.getHeight());
                assertEquals(ContextCompat.getColor(a, R.color.error), enabledColor(delete.getBackgroundTintList()));
            });
        }
    }

    // ---------- 비밀번호 재설정 뒤에는 새 로그인 화면 하나만 남는다 (검수 072) ----------

    private int liveLoginScreens() {
        AtomicInteger count = new AtomicInteger();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            for (Stage stage : new Stage[]{Stage.PRE_ON_CREATE, Stage.CREATED, Stage.STARTED, Stage.RESUMED,
                    Stage.PAUSED, Stage.STOPPED, Stage.RESTARTED}) {
                for (Activity a : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage)) {
                    if (a instanceof LoginActivity) count.incrementAndGet();
                }
            }
        });
        return count.get();
    }

    @Test
    public void passwordResetReturnsToOneFreshLoginScreen() throws Exception {
        mode("DEMO");
        assertTrue(prefs.edit().clear().commit());
        LocalAccountStore store = new LocalAccountStore(context);
        store.create("Test Patient", "test_patient", "demo-only-123");
        store.logout();
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            enter(R.id.login_account, "test_patient");
            enter(R.id.login_password, "wrong-value-1");
            onView(withId(R.id.login_submit)).perform(click());
            onView(withId(R.id.service_error)).check(matches(isDisplayed()));
            onView(withId(R.id.login_recovery)).perform(scrollTo(), click());
            enter(R.id.recovery_account, "test_patient");
            enter(R.id.recovery_code, "246810");
            enter(R.id.recovery_password, "demo-only-456");
            enter(R.id.recovery_confirm, "demo-only-456");
            onView(withId(R.id.recovery_submit)).perform(click());
            onView(withText(containsString("새 비밀번호로 로그인"))).check(matches(isDisplayed()));
            onView(withId(R.id.login_account)).check(matches(withText("")));
            onView(withId(R.id.service_error)).check(matches(withEffectiveVisibility(GONE)));
            long deadline = SystemClock.uptimeMillis() + 5000;
            while (liveLoginScreens() > 1 && SystemClock.uptimeMillis() < deadline) {
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                SystemClock.sleep(100);
            }
            assertEquals("이전 로그인 화면이 뒤로 스택에 남아 있다", 1, liveLoginScreens());
        }
    }

    // ---------- 체험 계정 입력란은 앱 글꼴을 쓴다 (검수 051·058) ----------

    @Test
    public void accountFieldsKeepTheAppTypeface() throws Exception {
        mode("DEMO");
        try (ActivityScenario<LoginActivity> scenario = ActivityScenario.launch(LoginActivity.class)) {
            scenario.onActivity(a -> {
                for (int id : new int[]{R.id.login_account, R.id.login_password}) {
                    assertNotSame(Typeface.MONOSPACE, ((EditText) a.findViewById(id)).getTypeface());
                }
            });
        }
    }

    // ---------- 의료진 찾기는 의료진 찾기로 보인다 (검수 044) ----------

    @Test
    public void doctorSearchIsTitledAsDoctorSearch() {
        try (ActivityScenario<Activity> ignored = ActivityScenario.launch(
                new Intent(context, HospitalListActivity.class).putExtra("doctors", true))) {
            onView(withId(R.id.header_title)).check(matches(withText("의료진 찾기")));
        }
    }

    // ---------- 병원 운영 시간의 첫 줄이 평일임을 밝힌다 (검수 003) ----------

    @Test
    public void hospitalHoursNameTheWeekdaySchedule() {
        try (ActivityScenario<Activity> ignored = ActivityScenario.launch(
                screen(HospitalDetailActivity.class, withHospital()))) {
            onView(withText(startsWith("평일 "))).check(matches(isDisplayed()));
        }
    }

    // ---------- 한국어 본문은 어절 단위로 줄을 바꾼다 (검수 031·034·040) ----------

    @Test
    public void koreanBodyTextBreaksAtPhrases() {
        assumeTrue(Build.VERSION.SDK_INT >= 33);
        try (ActivityScenario<HomeActivity> scenario = ActivityScenario.launch(HomeActivity.class)) {
            scenario.onActivity(a -> {
                TextView body = a.findViewById(R.id.home_subtitle);
                assertEquals(LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE, body.getLineBreakWordStyle());
                // 어절 단위 줄바꿈은 문자 로캘이 한국어일 때만 동작한다. 기기 로캘(en-US)을 바꾸지 않고 본문에만 지정한다
                assertEquals("ko", body.getTextLocale().getLanguage());
            });
        }
    }

    // ---------- 연구자 패널은 지금 보고 있는 탭을 표시한다 (검수 074·076) ----------

    @Test
    public void labPanelMarksTheActiveTab() throws Exception {
        mode("DEMO");
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            onView(withId(R.id.home_title)).perform(longClick());
            onView(withId(R.id.lab_tab_setup)).check(matches(isSelected()));
            onView(withId(R.id.lab_tab_review)).check(matches(not(isSelected())));
            onView(withId(R.id.lab_tab_review)).perform(click());
            onView(withId(R.id.lab_tab_review)).check(matches(isSelected()));
            onView(withId(R.id.lab_tab_setup)).check(matches(not(isSelected())));
        }
    }
}
