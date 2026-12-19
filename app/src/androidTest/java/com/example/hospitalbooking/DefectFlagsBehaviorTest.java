package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.Visibility.GONE;
import static androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withTagValue;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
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
import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.data.model.ReservationStatus;
import com.example.hospitalbooking.data.model.VisitType;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.ui.Formats;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Collections;
import java.util.Set;

/**
 * 완료 조건 7: DefectFlags 아홉이 각각 켜고 끌 때 의도한 동작 차이 (사전고정 02 3.3 의 구현 형태).
 * 켜진 쪽 테스트는 결함 형태를, 꺼진 쪽은 Base 형태를 확인한다. 테스트 끝에 전부 끈다.
 */
@RunWith(AndroidJUnit4.class)
public class DefectFlagsBehaviorTest {

    private Context context;
    private HospitalData data;
    private Schedule schedule;
    private Department department;
    private Hospital hospital;
    private LocalDate date;
    private String time;

    @Before
    public void setUp() {
        DefectFlags.setAll(false);
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        data = HospitalRepository.get(context);
        schedule = new Schedule(data, com.example.hospitalbooking.data.ScenarioClock.now());
        department = data.findDepartment("internal");
        hospital = data.hospitalsIn("internal").get(0);
        date = schedule.earliestAvailable(hospital);
        assertNotNull(date);
        // S4 는 데이터의 마감 슬롯에 로컬 예약 시각을 더해 막는다. 앞선 테스트가 남긴 예약도 피해서 고른다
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

    private BookingDraft withHospital() {
        return BookingDraft.forDepartment(department).withHospital(hospital);
    }

    private BookingDraft withDate() {
        return withHospital().withDate(date);
    }

    private BookingDraft withTime() {
        return withDate().withTime(time);
    }

    private BookingDraft full() {
        return withTime().withVisitDetails(VisitType.FIRST, Collections.singletonList("통증"), "");
    }

    private Intent intentFor(Class<?> activity, BookingDraft draft) {
        return new Intent(context, activity).putExtra(BaseActivity.EXTRA_DRAFT, draft);
    }

    private void oneUpcomingReservation() {
        ReservationStore store = ReservationStore.get(context);
        for (Reservation r : store.getAll()) {
            if (r.status() == ReservationStatus.ACTIVE) {
                store.cancel(r.id());
            }
        }
        store.insert(full().toReservation(System.currentTimeMillis()));
    }

    private LocalDate firstSundayOfShownMonth() {
        YearMonth month = YearMonth.from(schedule.today());
        LocalDate d = month.atDay(1);
        while (d.getDayOfWeek() != DayOfWeek.SUNDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    /** 마감 슬롯을 하나 확보한다: 예약을 넣으면 그 시각이 S4 에서 "예약 마감" 이 된다. 데이터에 기대지 않는다. */
    private String fullSlot() {
        oneUpcomingReservation();
        return time;
    }

    // ---------- D1 ----------

    @Test
    public void d1_on_unavailableDateLooksEnabledToAccessibilityAndIgnoresTaps() {
        DefectFlags.D1_DISABLED_DATE_LABEL_SAME = true;
        LocalDate sunday = firstSundayOfShownMonth();
        ActivityScenario.launch(intentFor(DateSelectActivity.class, withHospital()));
        onView(withTagValue(is(sunday.toString())))
                .check(matches(isEnabled()))
                .check(matches(withContentDescription(Formats.dateSpoken(sunday))))
                .perform(click());
        onView(withId(R.id.date_selected_label)).check(matches(withText(R.string.date_none_selected)));
    }

    @Test
    public void d1_off_unavailableDateIsDisabledAndExplained() {
        LocalDate sunday = firstSundayOfShownMonth();
        ActivityScenario.launch(intentFor(DateSelectActivity.class, withHospital()));
        onView(withTagValue(is(sunday.toString())))
                .check(matches(not(isEnabled())))
                .check(matches(withContentDescription(containsString(", "))));
    }

    // ---------- D2 ----------

    @Test
    public void d2_on_backFromTimeSelectClearsTheDate() {
        DefectFlags.D2_BACK_RESETS_DATE = true;
        ActivityScenario.launch(intentFor(DateSelectActivity.class, withHospital()));
        onView(withTagValue(is(date.toString()))).perform(click());
        onView(withId(R.id.date_next)).perform(click());
        onView(withId(R.id.time_root)).check(matches(isDisplayed()));
        pressBack();
        onView(withId(R.id.date_selected_label)).check(matches(withText(R.string.date_none_selected)));
    }

    @Test
    public void d2_off_backFromTimeSelectKeepsTheDate() {
        ActivityScenario.launch(intentFor(DateSelectActivity.class, withHospital()));
        onView(withTagValue(is(date.toString()))).perform(click());
        onView(withId(R.id.date_next)).perform(click());
        pressBack();
        onView(withId(R.id.date_selected_label)).check(matches(withText(containsString(Formats.dateSpoken(date)))));
    }

    // ---------- D3 ----------

    @Test
    public void d3_on_nextIsDisabledUntilASymptomIsChosenAndNothingExplainsWhy() {
        DefectFlags.D3_SILENT_DISABLED_CONFIRM = true;
        ActivityScenario.launch(intentFor(SymptomInputActivity.class, withTime()));
        onView(withId(R.id.symptom_next)).check(matches(not(isEnabled())));
        onView(withId(R.id.symptom_error)).check(matches(withEffectiveVisibility(GONE)));
        onView(withId(R.id.symptom_pain)).perform(click());
        onView(withId(R.id.symptom_next)).check(matches(isEnabled()));
        onView(withId(R.id.symptom_pain)).perform(click());
        onView(withId(R.id.symptom_next)).check(matches(not(isEnabled())));
        onView(withId(R.id.symptom_error)).check(matches(withEffectiveVisibility(GONE)));
    }

    @Test
    public void d3_off_nextStaysEnabledAndMissingSymptomIsExplainedOnScreen() {
        ActivityScenario.launch(intentFor(SymptomInputActivity.class, withTime()));
        onView(withId(R.id.symptom_next)).check(matches(isEnabled())).perform(click());
        onView(withId(R.id.symptom_error)).check(matches(isDisplayed()));
    }

    // ---------- D4 ----------

    @Test
    public void d4_on_headerBackGoesHomeButDeviceBackGoesToPreviousScreen() {
        DefectFlags.D4_SYSTEM_BACK_DIVERGES = true;
        oneUpcomingReservation();
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_item)).perform(click());
        onView(withId(R.id.detail_root)).check(matches(isDisplayed()));
        pressBack();
        onView(withId(R.id.my_root)).check(matches(isDisplayed()));
        onView(withId(R.id.reservation_item)).perform(click());
        onView(withId(R.id.header_back)).perform(click());
        onView(withId(R.id.home_root)).check(matches(isDisplayed()));
    }

    @Test
    public void d4_off_headerBackGoesToPreviousScreen() {
        oneUpcomingReservation();
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_item)).perform(click());
        onView(withId(R.id.header_back)).perform(click());
        onView(withId(R.id.my_root)).check(matches(isDisplayed()));
    }

    // ---------- D5 ----------

    @Test
    public void d5_on_cardHidesCancelBehindMoreMenuAndDetailPutsItBelowTheFold() {
        DefectFlags.D5_CANCEL_POSITION_INCONSISTENT = true;
        oneUpcomingReservation();
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_actions)).check(matches(withEffectiveVisibility(GONE)));
        onView(withId(R.id.reservation_more)).check(matches(isDisplayed())).perform(click());
        onView(withId(R.id.reservation_menu_cancel)).check(matches(isDisplayed()));
        onView(withId(R.id.reservation_item)).perform(click());
        onView(withId(R.id.detail_actions)).check(matches(withEffectiveVisibility(GONE)));
        onView(withId(R.id.detail_cancel_scrolled)).check(matches(not(isCompletelyDisplayed())));
        onView(withId(R.id.detail_cancel_scrolled)).perform(scrollTo()).check(matches(isDisplayed()));
    }

    @Test
    public void d5_off_cardShowsButtonsAndDetailKeepsTheFixedRow() {
        oneUpcomingReservation();
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_actions)).check(matches(isDisplayed()));
        onView(withId(R.id.reservation_more)).check(matches(withEffectiveVisibility(GONE)));
        onView(withId(R.id.reservation_item)).perform(click());
        onView(withId(R.id.detail_actions)).check(matches(isDisplayed()));
        onView(withId(R.id.detail_cancel)).check(matches(isCompletelyDisplayed()));
    }

    // ---------- D6 ----------

    @Test
    public void d6_on_confirmButtonIsLabelledNext() {
        DefectFlags.D6_CONFIRM_LABELED_NEXT = true;
        ActivityScenario.launch(intentFor(ConfirmActivity.class, full()));
        onView(withId(R.id.confirm_submit))
                .check(matches(withText(R.string.next)))
                .check(matches(withContentDescription(context.getString(R.string.next))));
    }

    @Test
    public void d6_off_confirmButtonSaysConfirm() {
        ActivityScenario.launch(intentFor(ConfirmActivity.class, full()));
        onView(withId(R.id.confirm_submit)).check(matches(withText(R.string.confirm_submit)));
    }

    // ---------- D7 ----------

    @Test
    public void d7_on_missingTimeLeavesNoInlineErrorAndFullSlotsAreEnabled() {
        DefectFlags.D7_TRANSIENT_ERROR_ONLY = true;
        ActivityScenario.launch(intentFor(TimeSelectActivity.class, withDate()));
        onView(withId(R.id.time_next)).perform(click());
        onView(withId(R.id.time_error)).check(matches(withEffectiveVisibility(GONE)));
        String full = fullSlot();
        ActivityScenario.launch(intentFor(TimeSelectActivity.class, withDate()));
        // Base 도 clickable 은 true (setOnClickListener 가 되돌린다). 차이는 enabled: D7 은 마감 슬롯이 눌린다
        onView(withTagValue(is(full))).check(matches(isEnabled())).perform(click());
        onView(withId(R.id.time_selected_label)).check(matches(withText(R.string.time_none_selected)));
    }

    @Test
    public void d7_on_missingSymptomLeavesNoInlineError() {
        DefectFlags.D7_TRANSIENT_ERROR_ONLY = true;
        ActivityScenario.launch(intentFor(SymptomInputActivity.class, withTime()));
        onView(withId(R.id.symptom_next)).perform(click());
        onView(withId(R.id.symptom_error)).check(matches(withEffectiveVisibility(GONE)));
    }

    @Test
    public void d7_off_missingTimeShowsInlineErrorAndFullSlotsAreDisabled() {
        ActivityScenario.launch(intentFor(TimeSelectActivity.class, withDate()));
        onView(withId(R.id.time_next)).perform(click());
        onView(withId(R.id.time_error)).check(matches(isDisplayed()));
        String full = fullSlot();
        ActivityScenario.launch(intentFor(TimeSelectActivity.class, withDate()));
        onView(withTagValue(is(full))).check(matches(not(isEnabled())));
    }

    // ---------- D8 ----------

    @Test
    public void d8_on_slotLabelOmitsStartTimeAndConfirmSaysReception() {
        DefectFlags.D8_AMBIGUOUS_TIME_LABEL = true;
        ActivityScenario.launch(intentFor(TimeSelectActivity.class, withDate()));
        onView(withTagValue(is(time))).check(matches(withContentDescription(Formats.timeSpoken(time))));
        onView(withId(R.id.time_heading)).check(matches(withText(not(containsString("진료 시작")))));
        ActivityScenario.launch(intentFor(ConfirmActivity.class, full()));
        onView(withId(R.id.confirm_datetime)).check(matches(withText(startsWith("접수 "))));
    }

    @Test
    public void d8_off_slotLabelSaysStartTime() {
        ActivityScenario.launch(intentFor(TimeSelectActivity.class, withDate()));
        onView(withTagValue(is(time))).check(matches(withContentDescription(endsWith("진료 시작"))));
        onView(withId(R.id.time_heading)).check(matches(withText(containsString("진료 시작"))));
    }

    // ---------- D9 ----------

    @Test
    public void d9_on_everySlotHasTheSameAccessibilityLabel() {
        DefectFlags.D9_SLOT_LABELS_IDENTICAL = true;
        ActivityScenario.launch(intentFor(TimeSelectActivity.class, withDate()));
        String first = schedule.slotTimes().get(0);
        onView(withTagValue(is(first))).check(matches(withContentDescription("시간 선택")));
        onView(withTagValue(is(time))).check(matches(withContentDescription("시간 선택")));
    }

    @Test
    public void d9_off_slotLabelsNameTheTime() {
        ActivityScenario.launch(intentFor(TimeSelectActivity.class, withDate()));
        onView(withTagValue(is(time))).check(matches(withContentDescription(containsString(Formats.timeSpoken(time)))));
    }
}
