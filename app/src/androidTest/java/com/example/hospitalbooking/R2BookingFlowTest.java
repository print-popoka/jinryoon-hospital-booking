package com.example.hospitalbooking;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
@RunWith(AndroidJUnit4.class)
public class R2BookingFlowTest {
    @Test public void hospitalAndDoctorOpenBeforeDateChoice() {
        try (ActivityScenario<HomeActivity> ignored = ActivityScenario.launch(HomeActivity.class)) {
            onView(withId(R.id.dept_internal)).perform(scrollTo(), click());
            onView(withId(R.id.hospital_list)).perform(androidx.test.espresso.contrib.RecyclerViewActions.actionOnItemAtPosition(0, click()));
            onView(withId(R.id.hospital_detail_root)).check(matches(isDisplayed()));
            onView(withId(R.id.hospital_doctor_item)).perform(scrollTo(), click());
            onView(withId(R.id.doctor_profile_root)).check(matches(isDisplayed()));
            onView(withId(R.id.doctor_book)).perform(click());
            onView(withId(R.id.visit_item_root)).check(matches(isDisplayed()));
            onView(withId(R.id.visit_type_first)).perform(click());
            onView(withId(R.id.visit_next)).perform(click());
            onView(withId(R.id.date_root)).check(matches(isDisplayed()));
        }
    }
    @Test public void hospitalTabResetsDoctorSearchPurpose() {
        android.content.Context context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.Intent intent = new android.content.Intent(context, HospitalListActivity.class).putExtra("doctors", true);
        try (ActivityScenario<HospitalListActivity> ignored = ActivityScenario.launch(intent)) {
            onView(withId(R.id.nav_my)).perform(click());
            onView(withId(R.id.nav_hospitals)).perform(click());
            onView(withId(R.id.hospital_list)).perform(androidx.test.espresso.contrib.RecyclerViewActions.actionOnItemAtPosition(0, click()));
            onView(withId(R.id.hospital_detail_root)).check(matches(isDisplayed()));
        }
    }
}
