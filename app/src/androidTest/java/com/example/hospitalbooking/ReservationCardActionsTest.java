package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import android.content.Context;
import android.os.Bundle;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.hospitalbooking.data.HospitalData;
import com.example.hospitalbooking.data.HospitalRepository;
import com.example.hospitalbooking.data.ReservationStore;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Hospital;
import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.data.model.ReservationStatus;
import com.example.hospitalbooking.data.model.VisitType;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Set;

/**
 * S7 카드의 취소·변경 어포던스 (사전고정 02 D5 재설계본의 Base 형태: S8 하단 버튼과 같은 상대 위치).
 * 카드에서 취소하면 확인을 한 번 묻고 S7에 머문다. 카드에서 변경하면 S3으로 간다.
 */
@RunWith(AndroidJUnit4.class)
public class ReservationCardActionsTest {

    private Context context;
    private ReservationStore store;
    private Hospital hospital;

    @Before
    public void oneUpcomingReservationOnly() {
        DefectFlags.setAll(false);      // Base 동작(카드 하단 버튼)을 검사한다
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        store = ReservationStore.get(context);
        for (Reservation r : store.getAll()) {
            if (r.status() == ReservationStatus.ACTIVE) {
                store.cancel(r.id());
            }
        }
        HospitalData data = HospitalRepository.get(context);
        Schedule schedule = new Schedule(data, com.example.hospitalbooking.data.ScenarioClock.now());
        hospital = data.hospitalsIn("eye").get(0);
        LocalDate date = schedule.earliestAvailable(hospital);
        assertNotNull(date);
        Set<String> taken = schedule.unavailableSlots(hospital, date, Collections.emptyList());
        String time = null;
        for (String t : schedule.slotTimes()) {
            if (!taken.contains(t)) {
                time = t;
                break;
            }
        }
        assertNotNull(time);
        store.insert(new Reservation.Builder()
                .hospitalId(hospital.id()).hospitalName(hospital.name()).doctorName(hospital.doctorName())
                .departmentId("eye").departmentName("안과")
                .date(date).time(time).visitType(VisitType.FIRST)
                .symptoms(Collections.singletonList("통증")).note("")
                .createdAt(System.currentTimeMillis()).build());
    }

    @Test
    public void cardButtonsCarryThePositionInTheirLabels() {
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_change)).check(matches(withContentDescription(containsString("1번째"))));
        onView(withId(R.id.reservation_cancel)).check(matches(withContentDescription(containsString("1번째"))));
    }

    @Test
    public void cancelFromCard_asksOnceThenEmptiesTheUpcomingTab() {
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_cancel)).perform(click());
        onView(withId(R.id.cancel_dialog_yes)).inRoot(isDialog()).perform(click());
        onView(withId(R.id.my_empty)).check(matches(isDisplayed()));
    }

    @Test
    public void cancelFromCard_noKeepsTheReservation() {
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_cancel)).perform(click());
        onView(withId(R.id.cancel_dialog_no)).inRoot(isDialog()).perform(click());
        onView(withId(R.id.reservation_hospital)).check(matches(withText(containsString(hospital.name()))));
    }

    /** 열린 창은 저장했다가 화면을 다시 만들 때 다시 띄운다. */
    @Test
    public void openCancelDialogIsSavedForRestore() {
        ActivityScenario<MyReservationsActivity> scenario = ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_cancel)).perform(click());
        scenario.onActivity(activity -> assertNotEquals(0L, savedCancelDialog(activity)));
    }

    /** 닫은 창은 저장하지 않는다. API 26·27 은 onStop 보다 먼저 저장하므로 onStop 의 초기화에 기대면 안 된다. */
    @Test
    public void closedCancelDialogIsNotSavedForRestore() {
        ActivityScenario<MyReservationsActivity> scenario = ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_cancel)).perform(click());
        onView(withId(R.id.cancel_dialog_no)).inRoot(isDialog()).perform(click());
        scenario.onActivity(activity -> assertEquals(0L, savedCancelDialog(activity)));
    }

    private static long savedCancelDialog(MyReservationsActivity activity) {
        Bundle state = new Bundle();
        activity.onSaveInstanceState(state);            // 창을 닫은 직후, onStop 전 (API 26·27 순서)
        return state.getLong("cancelDialogFor", -1L);
    }

    @Test
    public void changeFromCard_opensDateSelectForTheSameHospital() {
        ActivityScenario.launch(MyReservationsActivity.class);
        onView(withId(R.id.reservation_change)).perform(click());
        onView(withId(R.id.date_hospital)).check(matches(withText(containsString(hospital.name()))));
    }
}
