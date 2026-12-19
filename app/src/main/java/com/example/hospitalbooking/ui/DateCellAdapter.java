package com.example.hospitalbooking.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.DefectFlags;
import com.example.hospitalbooking.R;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Hospital;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * S3 월 격자의 칸. 일요일 시작, 앞쪽 빈칸은 null.
 *
 * 선택 불가 날짜는 enabled=false로 두고 contentDescription에 이유를 붙인다.
 * 시각적 흐림과 접근성 레이블이 같은 정보를 주는 것이 Base의 상태다.
 */
public final class DateCellAdapter extends RecyclerView.Adapter<DateCellAdapter.Holder> {

    public interface Listener {
        void onDateClicked(LocalDate date);
    }

    private final Schedule schedule;
    private final Hospital hospital;
    private final Listener listener;
    private final List<LocalDate> cells = new ArrayList<>();
    private LocalDate selected;

    public DateCellAdapter(Schedule schedule, Hospital hospital, Listener listener) {
        this.schedule = schedule;
        this.hospital = hospital;
        this.listener = listener;
    }

    /** 달을 바꾼다. 칸 수가 달라지므로 전체 갱신. */
    public void show(YearMonth month, LocalDate newSelected) {
        cells.clear();
        LocalDate first = month.atDay(1);
        int leadingBlanks = first.getDayOfWeek().getValue() % 7; // 일요일=0
        for (int i = 0; i < leadingBlanks; i++) {
            cells.add(null);
        }
        for (int day = 1; day <= month.lengthOfMonth(); day++) {
            cells.add(month.atDay(day));
        }
        selected = newSelected;
        notifyDataSetChanged();
    }

    /** 선택만 바꾼다. 이전 칸과 새 칸만 갱신해 TalkBack 포커스가 튀지 않게 한다. */
    public void setSelected(LocalDate newSelected) {
        LocalDate old = selected;
        selected = newSelected;
        int oldIndex = old == null ? -1 : cells.indexOf(old);
        int newIndex = newSelected == null ? -1 : cells.indexOf(newSelected);
        if (oldIndex >= 0) {
            notifyItemChanged(oldIndex);
        }
        if (newIndex >= 0) {
            notifyItemChanged(newIndex);
        }
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_date_cell, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        LocalDate date = cells.get(position);
        TextView cell = h.cell;
        if (date == null) {
            cell.setText("");
            cell.setTag(null);
            cell.setVisibility(View.INVISIBLE);
            cell.setClickable(false);
            cell.setOnClickListener(null);
            cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            return;
        }
        boolean enabled = schedule.isSelectable(hospital, date);
        // D1: 예약 불가 날짜의 글자 색만 흐리고 contentDescription 과 enabled 는 가능 날짜와 같게. 탭하면 무반응
        boolean pretendEnabled = !enabled && DefectFlags.D1_DISABLED_DATE_LABEL_SAME;
        boolean isSelected = date.equals(selected);
        cell.setVisibility(View.VISIBLE);
        cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        cell.setText(String.valueOf(date.getDayOfMonth()));
        cell.setTag(date.toString());
        cell.setEnabled(enabled || pretendEnabled);
        cell.setClickable(enabled || pretendEnabled);
        cell.setSelected(isSelected);
        if (pretendEnabled) {
            cell.setTextColor(ContextCompat.getColor(cell.getContext(), R.color.on_surface_muted));
        } else {
            cell.setTextColor(h.defaultTextColors);
        }
        cell.setContentDescription(describe(cell.getContext(), date, enabled || pretendEnabled, isSelected));
        if (enabled) {
            cell.setOnClickListener(v -> listener.onDateClicked(date));
        } else if (pretendEnabled) {
            cell.setOnClickListener(v -> {
                // D1: 아무 반응이 없다
            });
        } else {
            cell.setOnClickListener(null);
        }
    }

    private String describe(Context c, LocalDate date, boolean enabled, boolean isSelected) {
        String base = Formats.dateSpoken(date);
        if (!enabled) {
            int reason;
            if (date.isBefore(schedule.today())) {
                reason = R.string.date_unavailable_past;
            } else if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
                reason = R.string.date_unavailable_sunday;
            } else if (hospital.isClosedOn(schedule.dayOffset(date))) {
                reason = R.string.date_unavailable_closed;
            } else {
                reason = R.string.date_unavailable_no_slots;
            }
            return base + ", " + c.getString(reason);
        }
        return isSelected ? base + ", " + c.getString(R.string.selected_suffix) : base;
    }

    @Override
    public int getItemCount() {
        return cells.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView cell;
        final android.content.res.ColorStateList defaultTextColors;

        Holder(View itemView) {
            super(itemView);
            cell = itemView.findViewById(R.id.date_cell);
            defaultTextColors = cell.getTextColors();
        }
    }
}
