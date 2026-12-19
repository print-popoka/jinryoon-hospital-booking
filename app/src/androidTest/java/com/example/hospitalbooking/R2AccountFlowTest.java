package com.example.hospitalbooking;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.hospitalbooking.lab.ResearchSessionController;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

/** Real Activity flows; preserves pre-test demo account and session contents. No SMS/network. */
@RunWith(AndroidJUnit4.class)
public class R2AccountFlowTest {
    private Context context;
    private SharedPreferences prefs;
    private Map<String, ?> previousAccount;
    private File session;
    private byte[] previousSession;

    @Before public void prepareDemo() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        prefs = context.getSharedPreferences("r2_demo_account", Context.MODE_PRIVATE);
        previousAccount = prefs.getAll();
        session = new File(context.getFilesDir(), "lab/session.json");
        previousSession = session.exists() ? Files.readAllBytes(session.toPath()) : null;
        assertTrue(prefs.edit().clear().commit());
        setMode("DEMO");
    }

    private void setMode(String mode) throws Exception {
        File parent = session.getParentFile();
        if (!parent.isDirectory()) assertTrue(parent.mkdirs());
        String value = "{\"schema\":\"lab_session_v1\",\"mode\":\"" + mode
                + "\",\"phase\":\"setup\",\"task\":\"T1\",\"run_id\":null}";
        Files.write(session.toPath(), value.getBytes(StandardCharsets.UTF_8));
        ResearchSessionController.reinitForTest(context);
    }

    @After public void restore() throws Exception {
        if (previousAccount != null) {
            SharedPreferences.Editor edit = prefs.edit().clear();
            for (Map.Entry<String, ?> e : previousAccount.entrySet()) {
                if (e.getValue() instanceof String) edit.putString(e.getKey(), (String) e.getValue());
                else if (e.getValue() instanceof Boolean) edit.putBoolean(e.getKey(), (Boolean) e.getValue());
                else throw new AssertionError("Unexpected demo-account value type");
            }
            assertTrue(edit.commit());
        }
        if (session != null) {
            if (previousSession == null) Files.deleteIfExists(session.toPath());
            else Files.write(session.toPath(), previousSession);
            ResearchSessionController.reinitForTest(context);
        }
    }

    private void enter(int id, String value) {
        onView(withId(id)).perform(scrollTo(), replaceText(value), closeSoftKeyboard());
    }

    @Test public void signupValidationAndLocalCompletion() {
        try (ActivityScenario<LoginActivity> ignored = ActivityScenario.launch(LoginActivity.class)) {
            onView(withId(R.id.login_signup)).perform(scrollTo(), click());
            onView(withId(R.id.terms_next)).perform(click());
            onView(withId(R.id.service_error)).check(matches(isDisplayed()));
            onView(withId(R.id.terms_service)).perform(scrollTo(), click());
            onView(withId(R.id.terms_privacy)).perform(scrollTo(), click());
            onView(withId(R.id.terms_next)).perform(click());
            enter(R.id.signup_name, "Test Patient");
            enter(R.id.signup_account, "test_patient");
            enter(R.id.signup_password, "demo-only-123");
            enter(R.id.signup_password_confirm, "wrong-value");
            onView(withId(R.id.signup_next)).perform(click());
            onView(withId(R.id.service_error)).check(matches(isDisplayed()));
            enter(R.id.signup_password_confirm, "demo-only-123");
            onView(withId(R.id.signup_next)).perform(click());
            enter(R.id.verify_code, "000000");
            onView(withId(R.id.verify_submit)).perform(click());
            onView(withId(R.id.service_error)).check(matches(isDisplayed()));
            enter(R.id.verify_code, "246810");
            onView(withId(R.id.verify_submit)).perform(click());
            onView(withId(R.id.signup_complete_root)).check(matches(isDisplayed()));
            assertEquals("test_patient", prefs.getString("account", ""));
            assertTrue(prefs.getBoolean("signedIn", false));
            assertFalse(prefs.getAll().containsValue("demo-only-123"));
        }
    }

    @Test public void researchMyPageDoesNotConstructAccountEntrance() throws Exception {
        setMode("RESEARCH");
        try (ActivityScenario<MyPageActivity> ignored = ActivityScenario.launch(MyPageActivity.class)) {
            onView(withId(R.id.my_login)).check(doesNotExist());
            onView(withId(R.id.my_profile)).perform(scrollTo(), click());
            onView(withId(R.id.profile_name)).check(doesNotExist());
            onView(withId(R.id.profile_save)).check(doesNotExist());
        }
    }

    @Test public void profileEditRefreshesMyPage() {
        new com.example.hospitalbooking.data.LocalAccountStore(context).create("Before Name", "test_patient", "demo-only-123");
        try (ActivityScenario<MyPageActivity> ignored = ActivityScenario.launch(MyPageActivity.class)) {
            onView(withId(R.id.my_profile)).perform(scrollTo(), click());
            enter(R.id.profile_name, "After Name");
            onView(withId(R.id.profile_save)).perform(click());
            onView(withText("After Name님")).check(matches(isDisplayed()));
        }
    }
}
