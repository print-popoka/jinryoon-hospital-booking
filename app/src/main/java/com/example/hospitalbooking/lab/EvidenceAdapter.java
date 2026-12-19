package com.example.hospitalbooking.lab;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 근거 목록 (인계 v3 5절 최소 범위: RecyclerView). 한 줄 = 스텝 번호 · 화면 · 행동, 그 스텝을 근거로 쓴 신호가 있으면 아래 줄에 적는다.
 * 완료 뒤 관찰 스텝은 '완료 뒤' 로 표시하며 신호 근거가 되지 않는다(B 는 주과업 프레임만 받는다).
 */
public final class EvidenceAdapter extends RecyclerView.Adapter<EvidenceAdapter.Row> {
    private final List<ReviewRepository.Step> steps;
    private final Map<Integer, List<String>> marks;
    private final String[] screenNames;

    public EvidenceAdapter(List<ReviewRepository.Step> steps, Map<Integer, List<String>> marks, String[] screenNames) {
        this.steps = Collections.unmodifiableList(new ArrayList<>(steps));
        this.marks = Collections.unmodifiableMap(new TreeMap<>(marks));
        this.screenNames = screenNames.clone();
    }

    /** 발화·판정 대기 신호의 근거 스텝 → 신호 이름들. 미발화·해당 없음·오류는 표시하지 않는다. */
    public static Map<Integer, List<String>> marksFrom(List<ReviewRepository.SignalView> signals) {
        Map<Integer, List<String>> out = new TreeMap<>();
        for (ReviewRepository.SignalView s : signals) {
            if (!ReviewRepository.FIRED.equals(s.status) && !ReviewRepository.PENDING.equals(s.status)) {
                continue;
            }
            for (int step : s.evidence) {
                List<String> names = out.get(step);
                if (names == null) {
                    names = new ArrayList<>();
                    out.put(step, names);
                }
                names.add(s.name + (ReviewRepository.PENDING.equals(s.status) ? " (" + s.status + ")" : ""));
            }
        }
        return out;
    }

    static final class Row extends RecyclerView.ViewHolder {
        final TextView main;
        final TextView marks;

        Row(View v) {
            super(v);
            main = v.findViewById(R.id.lab_evidence_step);
            marks = v.findViewById(R.id.lab_evidence_marks);
        }
    }

    @NonNull
    @Override
    public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Row(LayoutInflater.from(parent.getContext()).inflate(R.layout.lab_evidence_row, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Row row, int position) {
        ReviewRepository.Step s = steps.get(position);
        String screen = (s.isMain() ? "" : row.itemView.getContext().getString(R.string.lab_evidence_post_prefix))
                + screenNames[TimelineView.rowOf(s.screen)];
        row.main.setText(row.itemView.getContext().getString(R.string.lab_evidence_row_fmt, s.step, screen, s.actionLabel));
        row.main.setTextColor(ContextCompat.getColor(row.itemView.getContext(),
                s.isMain() ? R.color.on_surface : R.color.on_surface_muted));
        List<String> names = s.isMain() ? marks.get(s.step) : null;
        if (names == null) {
            row.marks.setVisibility(View.GONE);
        } else {
            row.marks.setVisibility(View.VISIBLE);
            row.marks.setText(row.itemView.getContext().getString(R.string.lab_evidence_marks_fmt, String.join(", ", names)));
        }
    }

    @Override
    public int getItemCount() {
        return steps.size();
    }
}
