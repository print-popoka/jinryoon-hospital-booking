package com.example.hospitalbooking;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Hospital;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.ui.DateCellAdapter;
import com.example.hospitalbooking.ui.Formats;

import java.time.LocalDate;
import java.time.YearMonth;

/** S3 날짜 선택. 월 격자, 이전달·다음달. 오늘 이전·일요일·휴진일은 선택되지 않는다. */
public class DateSelectActivity extends BaseActivity {
    private static final String STATE_MONTH = "month";
    private static final String STATE_SELECTED = "selected";
    /** 오늘부터 몇 달 뒤까지 넘겨볼 수 있는가. */
    private static final int MONTHS_AHEAD = 3;

    private BookingDraft draft;
    private Schedule schedule;
    private Hospital hospital;
    private YearMonth shownMonth;
    private LocalDate selected;
    private DateCellAdapter adapter;
    /** S4 로 넘어갔다가 돌아오는 길인지. D2 가 켜져 있으면 그때 선택과 표시 월을 초기화한다. */
    private boolean leftForTimeSelect;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentViewWithHeader(R.layout.activity_date_select, R.string.s3_title);
        draft = draftFromIntent();
        showBookingStep(findViewById(R.id.date_progress), 1);
        schedule = schedule();
        hospital = data().findHospital(draft.hospitalId());
        if (hospital == null) {
            throw new IllegalStateException("데이터에 없는 병원: " + draft.hospitalId());
        }

        YearMonth thisMonth = YearMonth.from(schedule.today());
        shownMonth = thisMonth;
        if (savedInstanceState != null) {
            shownMonth = YearMonth.parse(savedInstanceState.getString(STATE_MONTH, thisMonth.toString()));
            String saved = savedInstanceState.getString(STATE_SELECTED);
            selected = saved == null ? null : LocalDate.parse(saved);
        }

        ((TextView) findViewById(R.id.date_hospital)).setText(
                getString(R.string.date_hospital_fmt, hospital.name(), hospital.doctorName()));

        RecyclerView grid = findViewById(R.id.date_grid);
        grid.setLayoutManager(new GridLayoutManager(this, 7));
        adapter = new DateCellAdapter(schedule, hospital, date -> {
            selected = date;
            setErrorVisible(findViewById(R.id.date_error), false);
            adapter.setSelected(date);
            renderSelectedLabel();
        });
        grid.setAdapter(adapter);

        findViewById(R.id.date_prev_month).setOnClickListener(v -> {
            shownMonth = shownMonth.minusMonths(1);
            render();
        });
        findViewById(R.id.date_next_month).setOnClickListener(v -> {
            shownMonth = shownMonth.plusMonths(1);
            render();
        });
        findViewById(R.id.date_next).setOnClickListener(v -> {
            if (selected == null) {
                setErrorVisible(findViewById(R.id.date_error), true);
                return;
            }
            Intent intent = new Intent(this, TimeSelectActivity.class)
                    .putExtra(EXTRA_DRAFT, draft.withDate(selected));
            leftForTimeSelect = true;
            startActivity(intent);
        });
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (leftForTimeSelect && DefectFlags.D2_BACK_RESETS_DATE) {
            // D2: 시간 선택에서 뒤로 오면 고른 날짜가 지워지고 표시 월이 이번 달로 돌아간다
            selected = null;
            shownMonth = YearMonth.from(schedule.today());
            render();
        }
        leftForTimeSelect = false;
    }

    private void render() {
        YearMonth thisMonth = YearMonth.from(schedule.today());
        ((TextView) findViewById(R.id.date_month_label)).setText(
                getString(R.string.month_label_fmt, shownMonth.getYear(), shownMonth.getMonthValue()));
        View prev = findViewById(R.id.date_prev_month);
        View next = findViewById(R.id.date_next_month);
        prev.setEnabled(shownMonth.isAfter(thisMonth));
        next.setEnabled(shownMonth.isBefore(thisMonth.plusMonths(MONTHS_AHEAD)));
        adapter.show(shownMonth, selected);
        renderSelectedLabel();
    }

    private void renderSelectedLabel() {
        TextView label = findViewById(R.id.date_selected_label);
        label.setText(selected == null
                ? getString(R.string.date_none_selected)
                : getString(R.string.date_selected_fmt, Formats.dateSpoken(selected)));
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_MONTH, shownMonth.toString());
        outState.putString(STATE_SELECTED, selected == null ? null : selected.toString());
    }
}
