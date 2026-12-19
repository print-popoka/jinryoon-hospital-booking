package com.example.hospitalbooking.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.DefectFlags;
import com.example.hospitalbooking.R;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** S4 시간 슬롯 칸. 찬 슬롯은 enabled=false, 레이블에 "예약 마감"을 붙인다. */
public final class TimeCellAdapter extends RecyclerView.Adapter<TimeCellAdapter.Holder> {

    public interface Listener {
        void onTimeClicked(String time);

        /** D7 가 켜졌을 때만 온다: 마감 슬롯을 눌렀다. 안내는 토스트뿐이다. */
        void onFullSlotClicked(String time);
    }

    private final List<String> times;
    private final Set<String> unavailable;
    private final Set<String> passed;
    private final Listener listener;
    private String selected;

    /** @param passed unavailable 중에서 "이미 시작 시각이 지나서" 막힌 슬롯. 레이블의 이유가 달라진다. */
    public TimeCellAdapter(List<String> times, Set<String> unavailable, Set<String> passed, Listener listener) {
        this.times = new ArrayList<>();
        String period = null;
        for (String time : times) {
            String nextPeriod = time.compareTo("12:00") < 0 ? "오전" : "오후";
            if (!nextPeriod.equals(period)) { this.times.add(nextPeriod); period = nextPeriod; }
            this.times.add(time);
        }
        this.unavailable = new HashSet<>(unavailable);
        this.passed = new HashSet<>(passed);
        this.listener = listener;
    }

    /** 선택만 바꾼다. 이전 칸과 새 칸만 갱신한다. */
    public void setSelected(String time) {
        String old = selected;
        selected = time;
        int oldIndex = old == null ? -1 : times.indexOf(old);
        int newIndex = time == null ? -1 : times.indexOf(time);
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
        View v = LayoutInflater.from(parent.getContext()).inflate(viewType == 0 ? R.layout.item_time_period : R.layout.item_time_cell, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        String time = times.get(position);
        if (isPeriod(position)) {
            h.cell.setText(time);
            h.cell.setSelected(false);
            h.cell.setClickable(false);
            return;
        }
        boolean enabled = !unavailable.contains(time);
        // D7: 마감 슬롯도 눌리게 두고(흐린 글자는 유지) 누르면 토스트만 띄운다
        boolean tappableWhenFull = !enabled && DefectFlags.D7_TRANSIENT_ERROR_ONLY;
        boolean isSelected = time.equals(selected);
        TextView cell = h.cell;
        cell.setText(time);
        cell.setTag(time);
        cell.setEnabled(enabled || tappableWhenFull);
        cell.setClickable(enabled || tappableWhenFull);
        cell.setSelected(isSelected);
        if (tappableWhenFull) {
            cell.setTextColor(ContextCompat.getColor(cell.getContext(), R.color.on_surface_muted));
        } else {
            cell.setTextColor(h.defaultTextColors);
        }
        cell.setContentDescription(describe(cell, time, enabled, isSelected));
        if (enabled) {
            cell.setOnClickListener(v -> listener.onTimeClicked(time));
        } else if (tappableWhenFull) {
            cell.setOnClickListener(v -> listener.onFullSlotClicked(time));
        } else {
            cell.setOnClickListener(null);
        }
    }

    private String describe(TextView cell, String time, boolean enabled, boolean isSelected) {
        if (DefectFlags.D9_SLOT_LABELS_IDENTICAL) {
            return cell.getContext().getString(R.string.cd_time_cell_identical);   // D9: 전부 "시간 선택"
        }
        String spoken = Formats.timeSpoken(time);
        boolean ambiguous = DefectFlags.D8_AMBIGUOUS_TIME_LABEL;                      // D8: "진료 시작" 을 뺀다
        int format;
        if (enabled) {
            format = ambiguous ? R.string.cd_time_cell_ambiguous_fmt : R.string.cd_time_cell_fmt;
        } else if (passed.contains(time)) {
            format = ambiguous ? R.string.cd_time_cell_passed_ambiguous_fmt : R.string.cd_time_cell_passed_fmt;
        } else {
            format = ambiguous ? R.string.cd_time_cell_full_ambiguous_fmt : R.string.cd_time_cell_full_fmt;
        }
        String description = cell.getContext().getString(format, spoken);
        if (enabled && isSelected) {
            description = description + ", " + cell.getContext().getString(R.string.selected_suffix);
        }
        return description;
    }

    public boolean isPeriod(int position) { return !times.get(position).contains(":"); }

    @Override public int getItemViewType(int position) { return isPeriod(position) ? 0 : 1; }

    @Override
    public int getItemCount() {
        return times.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView cell;
        final android.content.res.ColorStateList defaultTextColors;

        Holder(View itemView) {
            super(itemView);
            cell = (TextView) itemView;
            defaultTextColors = cell.getTextColors();
        }
    }
}
