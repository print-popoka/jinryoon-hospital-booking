package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.UiController;
import androidx.test.espresso.ViewAction;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.hospitalbooking.data.HospitalData;
import com.example.hospitalbooking.data.HospitalRepository;
import com.example.hospitalbooking.data.ReservationStore;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Hospital;
import com.example.hospitalbooking.ui.BookingDraft;

import org.hamcrest.Matcher;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * 결정 1 (2026-09-10): 텍스트 입력은 하네스가 과제 카드 값으로 접근성 ACTION_SET_TEXT 를 주입한다.
 * 그 경로가 앱 안에서 끝까지 통하는지: S5 메모란이 접근성 이름을 갖고, SET_TEXT 로 넣은 값이 S6 확인 화면에 그대로 나온다.
 */
@RunWith(AndroidJUnit4.class)
public class NoteInputViaAccessibilityTest {

    private static final String CARD_VALUE = "기침과 목 아픔";

    private Context context;
    private BookingDraft draft;

    @Before
    public void draftUpToTimeSelection() {
        DefectFlags.setAll(false);
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        HospitalData data = HospitalRepository.get(context);
        Schedule schedule = new Schedule(data, com.example.hospitalbooking.data.ScenarioClock.now());
        Hospital hospital = data.hospitalsIn("internal").get(0);
        LocalDate date = schedule.earliestAvailable(hospital);
        assertNotNull(date);
        Set<String> taken = schedule.unavailableSlots(hospital, date,
                ReservationStore.get(context).reservedTimes(hospital.id(), date));
        String time = null;
        for (String t : schedule.slotTimes()) {
            if (!taken.contains(t)) {
                time = t;
                break;
            }
        }
        assertNotNull(time);
        draft = BookingDraft.forDepartment(data.findDepartment("internal")).withHospital(hospital).withDate(date).withTime(time);
    }

    /** 하네스와 같은 통로: 접근성 노드 동작 ACTION_SET_TEXT. 키보드를 거치지 않는다. */
    private static ViewAction setTextViaAccessibility(String value) {
        return new ViewAction() {
            @Override
            public Matcher<View> getConstraints() {
                return isDisplayed();
            }

            @Override
            public String getDescription() {
                return "ACTION_SET_TEXT '" + value + "'";
            }

            @Override
            public void perform(UiController uiController, View view) {
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
                assertTrue("ACTION_SET_TEXT 가 거부됨",
                        view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args));
                uiController.loopMainThreadUntilIdle();
            }
        };
    }

    @Test
    public void noteFieldHasAnAccessibilityNameTheHarnessCanTurnIntoAnInputCandidate() {
        ActivityScenario.launch(new Intent(context, SymptomInputActivity.class).putExtra(BaseActivity.EXTRA_DRAFT, draft));
        onView(withId(R.id.symptom_note)).check(matches(withContentDescription(startsWith("추가 내용 입력란"))));
    }

    @Test
    public void cardValueSetThroughAccessibilityReachesTheConfirmScreen() {
        ActivityScenario.launch(new Intent(context, SymptomInputActivity.class).putExtra(BaseActivity.EXTRA_DRAFT, draft));
        onView(withId(R.id.symptom_note)).perform(setTextViaAccessibility(CARD_VALUE));
        onView(withId(R.id.symptom_note)).check(matches(withText(CARD_VALUE)));
        onView(withId(R.id.symptom_pain)).perform(click());
        onView(withId(R.id.symptom_next)).perform(click());
        onView(withId(R.id.confirm_note)).check(matches(withText(CARD_VALUE)));
    }
}
