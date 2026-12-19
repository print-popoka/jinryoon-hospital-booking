package com.example.hospitalbooking;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import androidx.appcompat.app.AlertDialog;

import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.ui.CancelConfirmDialog;
import com.example.hospitalbooking.ui.ReservationAdapter;
import com.google.android.material.tabs.TabLayout;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * S7 내 예약 목록. 예정 / 지난 탭. 항목을 누르면 S8. 목록은 onResume마다 다시 읽는다(취소·변경 반영).
 * 카드 하단에 S8과 같은 순서의 변경·취소 버튼이 있다 (사전고정 02 D5의 Base 형태: 두 화면에서 같은 상대 위치).
 */
public class MyReservationsActivity extends BaseActivity implements ReservationAdapter.Listener {
    private static final String STATE_TAB = "tab";
    private static final String STATE_CANCEL_DIALOG_FOR = "cancelDialogFor";
    private static final int TAB_UPCOMING = 0;

    private int selectedTab = TAB_UPCOMING;
    private ReservationAdapter adapter;
    private final List<Reservation> upcoming = new ArrayList<>();
    private final List<Reservation> past = new ArrayList<>();
    private AlertDialog cancelDialog;
    /** 취소 확인 창이 떠 있던 예약 id. 0이면 없음. 회전·백그라운드 복귀 뒤 다시 띄우기 위해 둔다. */
    private long cancelDialogFor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentViewWithHeader(R.layout.activity_my_reservations, R.string.s7_title);
        if (savedInstanceState != null) {
            selectedTab = savedInstanceState.getInt(STATE_TAB, TAB_UPCOMING);
            cancelDialogFor = savedInstanceState.getLong(STATE_CANCEL_DIALOG_FOR, 0L);
        }

        TabLayout tabs = findViewById(R.id.my_tabs);
        TabLayout.Tab upcomingTab = tabs.getTabAt(0);
        TabLayout.Tab pastTab = tabs.getTabAt(1);
        // TabLayout 이 만드는 탭 뷰에는 XML 의 TabItem id 가 붙지 않는다. 하네스가 id 없는 후보를 잡아냈다(2026-09-10).
        // 접근성 트리에 안정된 id 가 나가도록 탭 뷰에 직접 붙인다 (명세 3.2).
        if (upcomingTab != null) {
            upcomingTab.setContentDescription(R.string.cd_tab_upcoming);
            upcomingTab.view.setId(R.id.my_tab_upcoming);
        }
        if (pastTab != null) {
            pastTab.setContentDescription(R.string.cd_tab_past);
            pastTab.view.setId(R.id.my_tab_past);
        }
        TabLayout.Tab initial = tabs.getTabAt(selectedTab);
        if (initial != null) {
            tabs.selectTab(initial);
        }
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                selectedTab = tab.getPosition();
                render();
                // 새로 고른 탭은 TYPE_VIEW_SELECTED 로만 알려진다. 이 이벤트를 받지 않는 접근성 서비스(PC 하네스)의 캐시가
                // 그 탭을 옛 선택 상태로 두지 않게 두 탭을 덮는 하위 변경으로 알린다 (2026-09-28 에뮬레이터 재현)
                tabs.getParent().notifySubtreeAccessibilityStateChanged(tabs, tabs,
                        AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE);
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });

        RecyclerView list = findViewById(R.id.my_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new ReservationAdapter(this);
        list.setAdapter(adapter);
    }

    @Override
    public void onReservationClicked(Reservation reservation) {
        startActivity(new Intent(this, ReservationDetailActivity.class).putExtra(EXTRA_RESERVATION_ID, reservation.id()));
    }

    @Override
    public void onChangeClicked(Reservation reservation) {
        startActivity(new Intent(this, DateSelectActivity.class)
                .putExtra(EXTRA_DRAFT, BookingDraft.fromReservation(reservation)));
    }

    @Override
    public void onCancelClicked(Reservation reservation) {
        cancelDialogFor = reservation.id();
        cancelDialog = CancelConfirmDialog.show(this, reservation, () -> {
            store().cancel(reservation.id());
            cancelDialogFor = 0L;
            reload();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
        if (cancelDialogFor != 0L) {
            Reservation pending = store().findById(cancelDialogFor);
            if (pending != null && pending.isUpcoming(com.example.hospitalbooking.data.ScenarioClock.now())) {
                onCancelClicked(pending);
            } else {
                cancelDialogFor = 0L;
            }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (cancelDialog != null && cancelDialog.isShowing()) {
            cancelDialog.dismiss();                 // 창 누수 방지. cancelDialogFor 가 남아 onResume에서 다시 띄운다
        } else {
            cancelDialogFor = 0L;
        }
    }

    private void reload() {
        LocalDateTime now = com.example.hospitalbooking.data.ScenarioClock.now();
        upcoming.clear();
        past.clear();
        for (Reservation r : store().getAll()) {          // 날짜·시각 오름차순
            if (r.isUpcoming(now)) {
                upcoming.add(r);
            } else {
                past.add(0, r);                             // 지난 것은 최근이 위로
            }
        }
        adapter.setNow(now);
        render();
    }

    private void render() {
        List<Reservation> items = selectedTab == TAB_UPCOMING ? upcoming : past;
        TextView empty = findViewById(R.id.my_empty);
        empty.setText(selectedTab == TAB_UPCOMING ? R.string.my_empty_upcoming : R.string.my_empty_past);
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.submit(items);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, selectedTab);
        // API 26·27 은 onStop 보다 먼저 저장한다. 닫힌 창은 여기서 0 으로 적어야 다시 뜨지 않는다
        outState.putLong(STATE_CANCEL_DIALOG_FOR,
                cancelDialog != null && cancelDialog.isShowing() ? cancelDialogFor : 0L);
    }
}
