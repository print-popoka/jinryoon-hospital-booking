package com.example.hospitalbooking.lab;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatDialog;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.DefectFlags;
import com.example.hospitalbooking.HomeActivity;
import com.example.hospitalbooking.R;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 연구자 패널 (인계 v3 1절 7): 기존 HomeActivity 에 붙는 앱 내부 Dialog. 새 Activity 를 과업 앞·중간에 넣지 않는다.
 * CancelConfirmDialog 와 루트 id 가 달라(lab_panel_root) 하네스의 대화상자 식별에 걸리지 않는다.
 * 시연 설정·종료 후 상태에서만 만들어진다. 연구 모드와 시연 실행 중에는 HomeActivity 가 입구를 달지 않아 객체도 생기지 않는다.
 */
public final class LabPanelDialog extends AppCompatDialog {
    private static final AtomicInteger CREATED = new AtomicInteger();
    private static final int[] FLAG_IDS = {R.id.lab_flag_1, R.id.lab_flag_2, R.id.lab_flag_3, R.id.lab_flag_4,
            R.id.lab_flag_5, R.id.lab_flag_6, R.id.lab_flag_7, R.id.lab_flag_8, R.id.lab_flag_9};

    private final Activity host;
    private final ResearchSessionController lab;

    public LabPanelDialog(Activity host) {
        super(host);
        this.host = host;
        this.lab = ResearchSessionController.get();
        if (!lab.resolution().entranceAllowed()) {
            throw new IllegalStateException("연구자 패널은 시연 설정·종료 후 상태에서만 연다");
        }
        CREATED.incrementAndGet();
    }

    /** 시험용: 이 프로세스에서 만든 패널 수 (연구 모드에서 늘지 않아야 한다). */
    public static int createdCount() {
        return CREATED.get();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.lab_panel);
        if (getWindow() != null) {
            getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        renderHeader();
        setChecks(DefectFlags.snapshot());
        findViewById(R.id.lab_preset_all_off).setOnClickListener(v -> setChecks(ResearchSessionController.filled(false)));
        findViewById(R.id.lab_preset_all_on).setOnClickListener(v -> setChecks(ResearchSessionController.filled(true)));
        findViewById(R.id.lab_preset_save).setOnClickListener(v -> savePreset());
        findViewById(R.id.lab_apply).setOnClickListener(v -> apply());
        findViewById(R.id.lab_close).setOnClickListener(v -> dismiss());
        findViewById(R.id.lab_tab_setup).setOnClickListener(v -> showSetup(true));
        findViewById(R.id.lab_tab_review).setOnClickListener(v -> showSetup(false));
        renderPresets();
        showSetup(!"finished".equals(lab.resolution().phase));
    }

    private void renderHeader() {
        ResearchSessionController.Resolution r = lab.resolution();
        ((TextView) findViewById(R.id.lab_mode)).setText(getContext().getString(R.string.lab_mode_fmt,
                r.mode.name(), r.phase, r.runId == null ? "-" : r.runId));
        ((TextView) findViewById(R.id.lab_config)).setText(getContext().getString(R.string.lab_config_fmt,
                r.configHash.substring(0, 12)));
    }

    private void showSetup(boolean setup) {
        markTab(findViewById(R.id.lab_tab_setup), setup);
        markTab(findViewById(R.id.lab_tab_review), !setup);
        findViewById(R.id.lab_setup).setVisibility(setup ? View.VISIBLE : View.GONE);
        View review = findViewById(R.id.lab_review);
        if (review != null) {
            review.setVisibility(setup ? View.GONE : View.VISIBLE);
            if (!setup) {
                bindReview(review);
            }
        }
    }

    /** 지금 보고 있는 탭만 채운 색으로 표시한다. 시연 화면에서 어느 탭인지 보이게 한다. */
    private void markTab(View tab, boolean active) {
        tab.setSelected(active);
        tab.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(getContext(), active ? R.color.primary : R.color.primary_soft)));
        ((TextView) tab).setTextColor(ContextCompat.getColor(getContext(), active ? R.color.on_primary : R.color.primary));
    }

    /** 종료 후 리뷰 (인계 v3 5절): 끝난 실행을 골라 설정 지문·정답표·신호·경로·근거 목록을 본다. */
    private void bindReview(View review) {
        ViewGroup box = (ViewGroup) review;
        if (box.findViewById(R.id.lab_review_content) == null) {
            getLayoutInflater().inflate(R.layout.lab_review, box, true);
        }
        List<String> runs = ReviewRepository.runIds(lab.labDir());
        findViewById(R.id.lab_review_empty).setVisibility(runs.isEmpty() ? View.VISIBLE : View.GONE);
        LinearLayout buttons = findViewById(R.id.lab_review_runs);
        buttons.removeAllViews();
        for (int i = runs.size() - 1; i >= 0; i--) {                 // 최근 실행이 앞
            final String runId = runs.get(i);
            Button b = new Button(getContext());
            b.setText(runId);
            b.setAllCaps(false);
            b.setOnClickListener(v -> showRun(runId));
            buttons.addView(b);
        }
        if (runs.isEmpty()) {
            findViewById(R.id.lab_review_body).setVisibility(View.GONE);
            findViewById(R.id.lab_review_error).setVisibility(View.GONE);
            return;
        }
        String current = lab.resolution().runId;
        showRun(current != null && runs.contains(current) ? current : runs.get(runs.size() - 1));
    }

    private void showRun(String runId) {
        TextView error = findViewById(R.id.lab_review_error);
        View body = findViewById(R.id.lab_review_body);
        ReviewRepository.Review r;
        String state;
        try {
            r = ReviewRepository.loadReview(lab.labDir(), runId);
            state = ReviewRepository.loadState(lab.labDir(), runId);
        } catch (IOException | IllegalArgumentException e) {
            error.setText(getContext().getString(R.string.lab_review_load_failed, e.getMessage()));
            error.setVisibility(View.VISIBLE);
            body.setVisibility(View.GONE);
            return;
        }
        error.setVisibility(View.GONE);
        body.setVisibility(View.VISIBLE);
        String result = r.result + (r.completionStep == null ? ""
                : getContext().getString(R.string.lab_review_completion_fmt, r.completionStep));
        ((TextView) findViewById(R.id.lab_review_mode)).setText(getContext().getString(R.string.lab_review_mode_fmt,
                ReviewRepository.modeLabel(r.purpose), r.runId, r.task, result));
        ((TextView) findViewById(R.id.lab_review_config)).setText(getContext().getString(R.string.lab_review_config_fmt,
                r.configHash.substring(0, 12), r.group));
        ((TextView) findViewById(R.id.lab_review_answer)).setText(answerText(r.answerMask()));
        List<ReviewRepository.SignalView> signals = ReviewRepository.signals(state, r);
        renderSignals(signals);
        Map<Integer, List<String>> marks = EvidenceAdapter.marksFrom(signals);
        ((TimelineView) findViewById(R.id.lab_timeline)).setData(r.steps, marks.keySet());
        RecyclerView list = findViewById(R.id.lab_evidence);
        if (list.getLayoutManager() == null) {
            list.setLayoutManager(new LinearLayoutManager(getContext()));
        }
        list.setAdapter(new EvidenceAdapter(r.steps, marks,
                getContext().getResources().getStringArray(R.array.lab_screen_names)));
    }

    private String answerText(boolean[] mask) {
        List<String> on = new ArrayList<>();
        for (int i = 0; i < mask.length; i++) {
            if (mask[i]) {
                on.add("D" + (i + 1));
            }
        }
        return on.isEmpty() ? getContext().getString(R.string.lab_review_answer_none)
                : getContext().getString(R.string.lab_review_answer_fmt, String.join(", ", on), on.size());
    }

    private void renderSignals(List<ReviewRepository.SignalView> signals) {
        LinearLayout box = findViewById(R.id.lab_review_signals);
        box.removeAllViews();
        for (ReviewRepository.SignalView s : signals) {
            StringBuilder text = new StringBuilder(s.name).append(" · ").append(s.status);
            if (!s.evidence.isEmpty()) {
                text.append(" · 근거 ");
                for (int i = 0; i < s.evidence.size(); i++) {
                    text.append(i == 0 ? "" : ", ").append(s.evidence.get(i));
                }
            }
            if (!s.detail.isEmpty()) {
                text.append(" (").append(s.detail).append(')');
            }
            TextView t = new TextView(getContext());
            t.setText(text);
            t.setTextColor(ContextCompat.getColor(getContext(), signalColor(s.status)));
            t.setTypeface(null, ReviewRepository.FIRED.equals(s.status) ? Typeface.BOLD : Typeface.NORMAL);
            box.addView(t);
        }
    }

    private static int signalColor(String status) {
        if (ReviewRepository.FIRED.equals(status)) {
            return R.color.primary;
        }
        if (ReviewRepository.METER_ERROR.equals(status) || ReviewRepository.NO_DATA.equals(status)) {
            return R.color.error;
        }
        return R.color.on_surface_muted;
    }

    private boolean[] checks() {
        boolean[] m = new boolean[FLAG_IDS.length];
        for (int i = 0; i < FLAG_IDS.length; i++) {
            m[i] = ((CheckBox) findViewById(FLAG_IDS[i])).isChecked();
        }
        return m;
    }

    private void setChecks(boolean[] m) {
        for (int i = 0; i < FLAG_IDS.length; i++) {
            ((CheckBox) findViewById(FLAG_IDS[i])).setChecked(m[i]);
        }
    }

    private void renderPresets() {
        LinearLayout box = findViewById(R.id.lab_presets);
        box.removeAllViews();
        for (Map.Entry<String, boolean[]> e : DemoPresetStore.presets(lab.labDir()).entrySet()) {
            Button b = new Button(getContext());
            b.setText(e.getKey());
            final boolean[] mask = e.getValue();
            b.setOnClickListener(v -> setChecks(mask));
            box.addView(b);
        }
    }

    private void savePreset() {
        String name = ((EditText) findViewById(R.id.lab_preset_name)).getText().toString().trim();
        if (name.isEmpty()) {
            return;
        }
        try {
            DemoPresetStore.savePreset(lab.labDir(), name, checks());
            renderPresets();
        } catch (IOException e) {
            Toast.makeText(getContext(), getContext().getString(R.string.lab_apply_failed, e.getMessage()),
                    Toast.LENGTH_LONG).show();
        }
    }

    /** 적용: 새 실행 ID·설정 지문을 확정하고, 이전 과업 스택을 버린 채 홈에서 새로 시작한다. */
    private void apply() {
        try {
            lab.applyDemo(checks());
        } catch (IOException | IllegalStateException e) {
            Toast.makeText(getContext(), getContext().getString(R.string.lab_apply_failed, e.getMessage()),
                    Toast.LENGTH_LONG).show();
            return;
        }
        dismiss();
        host.startActivity(new Intent(host, HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }
}
