package com.example.hospitalbooking;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withId;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.content.Context;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.hospitalbooking.data.ReservationStore;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * S7 탭 전환의 접근성 갱신. 두 탭의 선택 상태가 한 번에 바뀌므로 앱은 탭을 덮는 하위 전체 변경을 알린다.
 * 알리지 않으면 캐시를 쓰는 접근성 서비스(PC 하네스 등)가 공통 부모만 다시 읽고 탭을 옛 선택 상태로 둘 수 있다
 * (2026-09-28 에뮬레이터: 하네스만 쓴 탭 전환 10회 중 2회 두 탭 모두 '선택 없음', 같은 순간 스크린샷·uiautomator 는 선택됨).
 */
@RunWith(AndroidJUnit4.class)
public class ReservationTabsAccessibilityTest {

    @Before
    public void noReservations() {      // 연구 새 설치와 같은 빈 목록: 목록은 그대로이고 탭과 안내 문구만 바뀐다
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ReservationStore.get(context).getWritableDatabase().delete("reservations", null, null);
    }

    @Test
    public void tabSwitchAsksAccessibilityServicesToRereadBothTabs() throws Exception {
        ActivityScenario.launch(MyReservationsActivity.class);
        UiAutomation automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        AccessibilityServiceInfo info = automation.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(info);
        for (int tab : new int[]{R.id.my_tab_past, R.id.my_tab_upcoming, R.id.my_tab_past}) {
            automation.executeAndWaitForEvent(() -> onView(withId(tab)).perform(click()),
                    ReservationTabsAccessibilityTest::rereadsBothTabs, 3000);
        }
    }

    private static boolean rereadsBothTabs(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                || (event.getContentChangeTypes() & AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE) == 0) {
            return false;
        }
        AccessibilityNodeInfo source = event.getSource();
        String id = "com.example.hospitalbooking:id/";
        return source != null
                && !source.findAccessibilityNodeInfosByViewId(id + "my_tab_past").isEmpty()
                && !source.findAccessibilityNodeInfosByViewId(id + "my_tab_upcoming").isEmpty();
    }
}
