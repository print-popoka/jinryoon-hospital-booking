package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.hasMinimumChildCount;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withTagValue;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertNotNull;

import android.content.Context;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.contrib.RecyclerViewActions;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.hospitalbooking.data.HospitalData;
import com.example.hospitalbooking.data.HospitalRepository;
import com.example.hospitalbooking.data.ReservationStore;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Hospital;

import org.junit.BeforeClass;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * 명세 4.3 과업 세 가지를 앱 안에서 끝까지 돈다 (완료 조건 1).
 * 셋은 이어지므로 이름 순서로 고정해 실행한다: t1 예약 → t2 시간 변경 → t3 취소.
 */
@RunWith(AndroidJUnit4.class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class TaskFlowTest {

    private static Context context;
    private static HospitalData data;
    private static Schedule schedule;
    private static Hospital hospital;   // 내과 목록의 첫 항목(거리순)

    @BeforeClass
    public static void cancelEveryActiveReservationOnce() {
        DefectFlags.setAll(false);      // Base 동작을 검사한다. before 플레이버에서 돌아도 같다
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        // DB 파일을 지우면 안 된다: 같은 프로세스의 다른 테스트가 이미 연 싱글턴 저장소가 지워진 파일을 붙들고 있게 된다.
        // 대신 예정된 예약을 전부 취소해 '예정' 탭을 비운다.
        ReservationStore store = ReservationStore.get(context);
        for (com.example.hospitalbooking.data.model.Reservation r : store.getAll()) {
            if (r.status() == com.example.hospitalbooking.data.model.ReservationStatus.ACTIVE) {
                store.cancel(r.id());
            }
        }
        data = HospitalRepository.get(context);
        schedule = new Schedule(data, com.example.hospitalbooking.data.ScenarioClock.now());
        hospital = firstByDistance("internal");
    }

    private static Hospital firstByDistance(String departmentId) {
        Hospital best = null;
        for (Hospital h : data.hospitalsIn(departmentId)) {
            if (best == null || h.distanceKm() < best.distanceKm()) {
                best = h;
            }
        }
        return best;
    }

    /** 선택 가능하고 빈 슬롯이 있는, from 이후(포함)의 첫 날. */
    private static LocalDate nextBookableDate(LocalDate from) {
        for (int d = 0; d < 60; d++) {
            LocalDate date = from.plusDays(d);
            if (schedule.isSelectable(hospital, date) && firstOpenSlot(date) != null) {
                return date;
            }
        }
        throw new AssertionError("no bookable date within 60 days");
    }

    private static String firstOpenSlot(LocalDate date) {
        Set<String> taken = schedule.unavailableSlots(hospital, date,
                ReservationStore.get(context).reservedTimes(hospital.id(), date));
        for (String t : schedule.slotTimes()) {
            if (!taken.contains(t)) {
                return t;
            }
        }
        return null;
    }

    private static void pickDate(LocalDate date) {
        // S3: 격자는 오늘이 든 달부터 시작한다. 다음 달이면 '다음달'을 누른다
        LocalDate cursor = com.example.hospitalbooking.data.ScenarioClock.now().toLocalDate().withDayOfMonth(1);
        while (cursor.getMonth() != date.getMonth() || cursor.getYear() != date.getYear()) {
            onView(withId(R.id.date_next_month)).perform(click());
            cursor = cursor.plusMonths(1);
        }
        onView(allOf(withTagValue(is((Object) date.toString())), isDisplayed())).perform(click());
        onView(withId(R.id.date_next)).perform(click());
    }

    private static void pickTime(String time) {
        onView(allOf(withTagValue(is((Object) time)), isDisplayed())).perform(click());
        onView(withId(R.id.time_next)).perform(click());
    }

    @Test
    public void t1_bookAnAppointment_S1toS7() {
        LocalDate date = nextBookableDate(com.example.hospitalbooking.data.ScenarioClock.now().toLocalDate());
        String time = firstOpenSlot(date);

        ActivityScenario.launch(HomeActivity.class);
        onView(withId(R.id.dept_internal)).perform(scrollTo(), click());                              // S1 → S2
        onView(withId(R.id.hospital_list)).perform(RecyclerViewActions.actionOnItemAtPosition(0, click())); // S2 → S3
        onView(withId(R.id.hospital_book)).perform(click());
        onView(withId(R.id.visit_type_first)).perform(click());
        onView(withId(R.id.visit_next)).perform(click());
        pickDate(date);                                                                   // S3 → S4
        pickTime(time);                                                                   // S4 → S5
        onView(withId(R.id.patient_next)).perform(click());
        onView(withId(R.id.symptom_pain)).perform(click());
        onView(withId(R.id.symptom_note)).perform(scrollTo(), replaceText("테스트 메모"), closeSoftKeyboard());
        onView(withId(R.id.symptom_next)).perform(click());                               // S5 → S6
        onView(withId(R.id.confirm_hospital)).check(matches(withText(containsString(hospital.name()))));
        onView(withId(R.id.confirm_submit)).perform(click());                             // S6 → S7

        onView(withId(R.id.booking_complete_root)).check(matches(isDisplayed()));
        onView(withId(R.id.receipt_reservations)).perform(click());
        onView(withId(R.id.my_list)).check(matches(hasMinimumChildCount(1)));
        onView(withText(containsString(hospital.name()))).check(matches(isDisplayed()));
    }

    @Test
    public void t2_changeTheTime_S7toS8toS3toS4toS6toS7() {
        LocalDate first = nextBookableDate(com.example.hospitalbooking.data.ScenarioClock.now().toLocalDate());
        LocalDate date = nextBookableDate(first.plusDays(1));
        String time = firstOpenSlot(date);
        assertNotNull(time);

        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.my_list)).perform(RecyclerViewActions.actionOnItemAtPosition(0, click())); // S7 → S8
        onView(withId(R.id.detail_change)).perform(click());                              // S8 → S3
        pickDate(date);                                                                   // S3 → S4
        pickTime(time);                                                                   // S4 → S6 (S5 건너뜀)
        onView(withId(R.id.confirm_submit)).perform(click());                             // S6 → S7

        onView(withId(R.id.booking_complete_root)).check(matches(isDisplayed()));
        onView(withId(R.id.receipt_reservations)).perform(click());
        onView(withId(R.id.my_list)).check(matches(hasMinimumChildCount(1)));
        onView(withText(containsString(String.valueOf(date.getDayOfMonth()) + "일"))).check(matches(isDisplayed()));
        onView(withText(containsString(time))).check(matches(isDisplayed()));
    }

    @Test
    public void t3_cancelTheAppointment_S7toS8toDialogToS7() {
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.my_list)).perform(RecyclerViewActions.actionOnItemAtPosition(0, click())); // S7 → S8
        onView(withId(R.id.detail_cancel)).perform(click());                              // 확인 다이얼로그
        onView(withId(R.id.cancel_dialog_yes)).inRoot(isDialog()).perform(click());        // → S7

        onView(withId(R.id.my_empty)).check(matches(isDisplayed()));                      // 예정 탭 비었음
        onView(withText(R.string.tab_past)).perform(click());
        // 지난 탭에는 다른 테스트가 남긴 취소 건도 있으므로 "하나라도 취소됨이 보인다"로 확인한다
        onView(withId(R.id.my_list)).check(matches(hasDescendant(
                withText(containsString(context.getString(R.string.status_cancelled))))));
    }
}
