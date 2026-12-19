package com.example.hospitalbooking;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.hospitalbooking.data.HospitalRepository;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.ScenarioClock;
import com.example.hospitalbooking.ui.BookingDraft;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertFalse;

@RunWith(AndroidJUnit4.class)
public class TimeGridScrollTest {
    @Test public void lastSlotRemainsReachableInLandscapeWithoutNestedScroll() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        com.example.hospitalbooking.data.HospitalData data = HospitalRepository.get(context);
        com.example.hospitalbooking.data.model.Hospital hospital = data.hospitalsIn("internal").get(0);
        Schedule schedule = new Schedule(data, ScenarioClock.now());
        BookingDraft draft = BookingDraft.forDepartment(data.findDepartment("internal"))
                .withHospital(hospital).withDate(schedule.earliestAvailable(hospital));
        Intent intent = new Intent(context, TimeSelectActivity.class).putExtra(BaseActivity.EXTRA_DRAFT, draft);
        try (ActivityScenario<TimeSelectActivity> scenario = ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            onView(withId(R.id.time_root)).check(matches(isDisplayed()));
            String last = schedule.slotTimes().get(schedule.slotTimes().size() - 1);
            // RecyclerView consumes Espresso scrollTo's child-rectangle request.
            // Move the actual outer container; the harness separately tests swipes.
            onView(withId(R.id.time_scroll)).perform(new androidx.test.espresso.ViewAction() {
                @Override public org.hamcrest.Matcher<android.view.View> getConstraints() {
                    return isDisplayed();
                }
                @Override public String getDescription() { return "Scroll outer time content to its end"; }
                @Override public void perform(androidx.test.espresso.UiController controller, android.view.View view) {
                    ((android.widget.ScrollView) view).fullScroll(android.view.View.FOCUS_DOWN);
                    controller.loopMainThreadUntilIdle();
                }
            });
            onView(withTagValue(is(last))).check(matches(isCompletelyDisplayed()));
            scenario.onActivity(activity -> {
                RecyclerView grid = activity.findViewById(R.id.time_grid);
                assertFalse("All slots must be in the outer scroll content", grid.canScrollVertically(1));
                assertFalse("The inner grid must not trap upward gestures", grid.canScrollVertically(-1));
            });
        }
    }
}
