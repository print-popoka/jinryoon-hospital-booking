package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.Visibility.GONE;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withTagValue;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.content.Intent;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.hospitalbooking.data.HospitalData;
import com.example.hospitalbooking.data.HospitalRepository;
import com.example.hospitalbooking.data.ReservationStore;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Department;
import com.example.hospitalbooking.data.model.Hospital;
import com.example.hospitalbooking.ui.BookingDraft;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * 부기 2 1항 (사전고정/03_부기2_실행전보완.md): Base S5 의 지속 오류 문구는 증상 체크 상태가 바뀌면 해제된다.
 * 입력이 여전히 비었으면 다음을 다시 누를 때 원래 오류를 다시 보인다.
 * Before 의 D3 버튼 활성 조건과 D7 토스트 경로는 그대로다 (D3-only, D7-only, 둘 다, 아홉 전부).
 * S4 는 정상 선택 시 time_error 를 이미 해제하는지 확인만 한다 (코드 수정 없음).
 */
@RunWith(AndroidJUnit4.class)
public class SymptomErrorRecoveryTest {

    private Context context;
    private Department department;
    private Hospital hospital;
    private LocalDate date;
    private String time;

    @Before
    public void setUp() {
        DefectFlags.setAll(false);
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        HospitalData data = HospitalRepository.get(context);
        Schedule schedule = new Schedule(data, com.example.hospitalbooking.data.ScenarioClock.now());
        department = data.findDepartment("internal");
        hospital = data.hospitalsIn("internal").get(0);
        date = schedule.earliestAvailable(hospital);
        assertNotNull(date);
        Set<String> taken = schedule.unavailableSlots(hospital, date,
                ReservationStore.get(context).reservedTimes(hospital.id(), date));
        for (String t : schedule.slotTimes()) {
            if (!taken.contains(t)) {
                time = t;
                break;
            }
        }
        assertNotNull(time);
    }

    @After
    public void tearDown() {
        DefectFlags.setAll(false);
    }

    private BookingDraft withDate() {
        return BookingDraft.forDepartment(department).withHospital(hospital).withDate(date);
    }

    private Intent symptomScreen() {
        return new Intent(context, SymptomInputActivity.class)
                .putExtra(BaseActivity.EXTRA_DRAFT, withDate().withTime(time));
    }

    private Intent timeScreen() {
        return new Intent(context, TimeSelectActivity.class).putExtra(BaseActivity.EXTRA_DRAFT, withDate());
    }

    private static void errorGone() {
        onView(withId(R.id.symptom_error)).check(matches(withEffectiveVisibility(GONE)));
    }

    // ---------- Base: 지속 오류 경로 (D3·D7 둘 다 꺼짐) ----------

    @Test
    public void base_checkingASymptomClearsTheShownErrorImmediately() {
        ActivityScenario.launch(symptomScreen());
        onView(withId(R.id.symptom_next)).perform(click());
        onView(withId(R.id.symptom_error)).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        errorGone();
    }

    @Test
    public void base_uncheckingAlsoClearsAndNextShowsTheErrorAgainWhileStillEmpty() {
        ActivityScenario.launch(symptomScreen());
        onView(withId(R.id.symptom_next)).perform(click());
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());   // 체크
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());   // 해제 → 다시 비었다
        errorGone();
        onView(withId(R.id.symptom_next)).perform(click());               // 재검증
        onView(withId(R.id.symptom_error)).perform(scrollTo()).check(matches(isDisplayed()));
    }

    @Test
    public void base_nextStaysEnabledThroughout() {
        ActivityScenario.launch(symptomScreen());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled())).perform(click());
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled()));
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled()));
    }

    // ---------- Before 쪽 조합: 기존 동작 보존 ----------

    @Test
    public void d3Only_buttonFollowsCheckedStateAndNoErrorIsEverShown() {
        DefectFlags.D3_SILENT_DISABLED_CONFIRM = true;
        ActivityScenario.launch(symptomScreen());
        onView(withId(R.id.symptom_next)).check(matches(not(isEnabled())));
        errorGone();
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled()));
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_next)).check(matches(not(isEnabled())));
        errorGone();
    }

    @Test
    public void d7Only_emptyNextLeavesNoInlineErrorBeforeOrAfterToggling() {
        DefectFlags.D7_TRANSIENT_ERROR_ONLY = true;
        ActivityScenario.launch(symptomScreen());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled())).perform(click());
        errorGone();
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled())).perform(click());
        errorGone();
    }

    @Test
    public void d3AndD7_buttonFollowsCheckedStateAndNoErrorIsShown() {
        DefectFlags.D3_SILENT_DISABLED_CONFIRM = true;
        DefectFlags.D7_TRANSIENT_ERROR_ONLY = true;
        ActivityScenario.launch(symptomScreen());
        onView(withId(R.id.symptom_next)).check(matches(not(isEnabled())));
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled()));
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_next)).check(matches(not(isEnabled())));
        errorGone();
    }

    @Test
    public void allNineOn_sameAsD3AndD7() {
        DefectFlags.setAll(true);
        ActivityScenario.launch(symptomScreen());
        onView(withId(R.id.symptom_next)).check(matches(not(isEnabled())));
        errorGone();
        onView(withId(R.id.symptom_pain)).perform(scrollTo(), click());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled()));
        errorGone();
    }

    // ---------- S4: 확인만 (TimeSelectActivity 는 수정하지 않는다) ----------

    @Test
    public void s4_base_pickingASlotClearsTheTimeError() {
        ActivityScenario.launch(timeScreen());
        onView(withId(R.id.time_next)).perform(click());
        onView(withId(R.id.time_error)).perform(scrollTo()).check(matches(isDisplayed()));
        onView(withTagValue(is(time))).perform(scrollTo(), click());
        onView(withId(R.id.time_error)).check(matches(withEffectiveVisibility(GONE)));
    }
}
