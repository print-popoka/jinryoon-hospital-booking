package com.example.hospitalbooking;

import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Hospital;
import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.ui.Formats;
import com.example.hospitalbooking.ui.TimeCellAdapter;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/** S4 시간 슬롯 선택. 09:00~17:30 삼십 분 간격, 단일 선택. 찬 슬롯은 선택되지 않는다. */
public class TimeSelectActivity extends BaseActivity implements TimeCellAdapter.Listener {
    private static final String STATE_SELECTED = "selectedTime";
    private static final int COLUMNS = 3;

    private BookingDraft draft;
    private String selected;
    private TimeCellAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentViewWithHeader(R.layout.activity_time_select, R.string.s4_title);
        draft = draftFromIntent();
        showBookingStep(findViewById(R.id.time_progress), 1);
        Schedule schedule = schedule();
        Hospital hospital = data().findHospital(draft.hospitalId());
        if (hospital == null) {
            throw new IllegalStateException("데이터에 없는 병원: " + draft.hospitalId());
        }
        LocalDate date = draft.date();
        if (savedInstanceState != null) {
            selected = savedInstanceState.getString(STATE_SELECTED);
        }

        ((TextView) findViewById(R.id.time_heading)).setText(getString(
                DefectFlags.D8_AMBIGUOUS_TIME_LABEL ? R.string.time_heading_ambiguous_fmt : R.string.time_heading_fmt,
                Formats.dateSpoken(date)));

        RecyclerView grid = findViewById(R.id.time_grid);
        
        adapter = new TimeCellAdapter(schedule.slotTimes(), unavailableSlots(schedule, hospital, date),
                schedule.passedSlots(date), this);
        GridLayoutManager layout = new GridLayoutManager(this, COLUMNS);
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) { return adapter.isPeriod(position) ? COLUMNS : 1; }
        });
        grid.setLayoutManager(layout);
        grid.setAdapter(adapter);

        Button next = findViewById(R.id.time_next);
        next.setContentDescription(getString(draft.isReschedule()
                ? R.string.cd_time_next_reschedule : R.string.cd_time_next));
        next.setOnClickListener(v -> {
            if (selected == null) {
                if (DefectFlags.D7_TRANSIENT_ERROR_ONLY) {
                    Toast.makeText(this, R.string.time_error, Toast.LENGTH_SHORT).show();   // D7: 2초 토스트뿐
                    return;
                }
                // 같은 뜻의 상태 문장은 숨기고, 오류가 화면 밖(가로 화면)이면 보이는 곳으로 옮긴다
                TextView error = findViewById(R.id.time_error);
                setErrorVisible(error, true);
                findViewById(R.id.time_selected_label).setVisibility(View.GONE);
                error.post(() -> error.requestRectangleOnScreen(new Rect(0, 0, error.getWidth(), error.getHeight()), true));
                return;
            }
            // T2(시간 변경)는 방문 사유를 다시 묻지 않고 확인으로 간다 (명세 4.3)
            Class<?> nextScreen = draft.isReschedule() ? ConfirmActivity.class : PatientSelectActivity.class;
            startActivity(new Intent(this, nextScreen).putExtra(EXTRA_DRAFT, draft.withTime(selected)));
        });
        render();
    }

    @Override
    public void onTimeClicked(String time) {
        selected = time;
        setErrorVisible(findViewById(R.id.time_error), false);
        findViewById(R.id.time_selected_label).setVisibility(View.VISIBLE);
        render();
    }

    @Override
    public void onFullSlotClicked(String time) {
        // D7 에서만 호출된다. 항목에는 아무 표시도 남기지 않는다
        Toast.makeText(this, R.string.toast_slot_full, Toast.LENGTH_SHORT).show();
    }

    /** 데이터의 마감 슬롯 + 로컬 예약 시각. 변경 중인 예약 자신의 슬롯은 다시 고를 수 있게 뺀다. */
    private Set<String> unavailableSlots(Schedule schedule, Hospital hospital, LocalDate date) {
        Set<String> taken = new HashSet<>(schedule.unavailableSlots(
                hospital, date, store().reservedTimes(hospital.id(), date)));
        if (draft.isReschedule()) {
            Reservation own = store().findById(draft.reservationId());
            if (own != null && own.date().equals(date)) {
                taken.remove(own.time());
            }
        }
        return taken;
    }

    private void render() {
        adapter.setSelected(selected);
        TextView label = findViewById(R.id.time_selected_label);
        label.setText(selected == null
                ? getString(R.string.time_none_selected)
                : getString(R.string.time_selected_fmt, Formats.timeSpoken(selected)));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_SELECTED, selected);
    }
}
