package com.example.hospitalbooking;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.example.hospitalbooking.data.model.VisitType;
import com.example.hospitalbooking.ui.BookingDraft;

import java.util.ArrayList;
import java.util.List;

/**
 * S5 방문 사유 입력. Spinner(초진/재진), CheckBox(증상, 하나 이상), EditText(선택).
 * 위젯이 전부 id를 가지므로 회전 시 입력 상태는 프레임워크가 복원한다.
 */
public class SymptomInputActivity extends BaseActivity {
    private static final int[] SYMPTOM_BOXES = {
            R.id.symptom_pain, R.id.symptom_fever, R.id.symptom_cough,
            R.id.symptom_dizzy, R.id.symptom_skin, R.id.symptom_checkup,
    };

    private BookingDraft draft;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentViewWithHeader(R.layout.activity_symptom_input, R.string.s5_title);
        draft = draftFromIntent();
        showBookingStep(findViewById(R.id.symptom_progress), 2);

        Spinner visitType = findViewById(R.id.symptom_visit_type);
        ArrayAdapter<String> visitAdapter = new ArrayAdapter<>(this, R.layout.item_spinner,
                new String[]{getString(R.string.visit_first), getString(R.string.visit_revisit)});
        visitAdapter.setDropDownViewResource(R.layout.item_spinner);
        visitType.setAdapter(visitAdapter);
        visitType.setSelection(draft.visitType() == VisitType.REVISIT ? 1 : 0);
        visitType.setVisibility(android.view.View.GONE);
        findViewById(R.id.visit_type_label).setVisibility(android.view.View.GONE);

        findViewById(R.id.symptom_next).setOnClickListener(v -> onNext());
        if (DefectFlags.D3_SILENT_DISABLED_CONFIRM) {
            // D3: 방문 사유가 비어 있으면 다음 버튼을 비활성으로 두고, 왜 비활성인지는 어디에도 적지 않는다
            for (int id : SYMPTOM_BOXES) {
                ((CheckBox) findViewById(id)).setOnCheckedChangeListener((box, checked) -> refreshNextEnabled());
            }
        } else if (!DefectFlags.D7_TRANSIENT_ERROR_ONLY) {
            // 부기 2 1항: 지속 오류 경로(D3·D7 둘 다 꺼짐)에서는 체크 상태가 바뀌면 옛 오류를 걷는다.
            // 여전히 비었으면 다음을 다시 누를 때 onNext 가 원래 오류를 다시 보인다
            for (int id : SYMPTOM_BOXES) {
                ((CheckBox) findViewById(id)).setOnCheckedChangeListener(
                        (box, checked) -> setErrorVisible(findViewById(R.id.symptom_error), false));
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (DefectFlags.D3_SILENT_DISABLED_CONFIRM) {
            refreshNextEnabled();
        }
    }

    private boolean anySymptomChecked() {
        for (int id : SYMPTOM_BOXES) {
            if (((CheckBox) findViewById(id)).isChecked()) {
                return true;
            }
        }
        return false;
    }

    private void refreshNextEnabled() {
        findViewById(R.id.symptom_next).setEnabled(anySymptomChecked());
    }

    private void onNext() {
        List<String> symptoms = new ArrayList<>();
        for (int id : SYMPTOM_BOXES) {
            CheckBox box = findViewById(id);
            if (box.isChecked()) {
                symptoms.add(box.getText().toString());
            }
        }
        TextView error = findViewById(R.id.symptom_error);
        if (symptoms.isEmpty()) {
            if (DefectFlags.D3_SILENT_DISABLED_CONFIRM) {
                return;                                     // D3: 버튼이 비활성이라 여기 오지 않지만, 와도 이유를 말하지 않는다
            }
            if (DefectFlags.D7_TRANSIENT_ERROR_ONLY) {
                Toast.makeText(this, R.string.symptom_error, Toast.LENGTH_SHORT).show();   // D7: 2초 토스트뿐
                return;
            }
            setErrorVisible(error, true);
            ((ScrollView) findViewById(R.id.symptom_scroll)).post(
                    () -> ((ScrollView) findViewById(R.id.symptom_scroll)).fullScroll(ScrollView.FOCUS_DOWN));
            return;
        }
        setErrorVisible(error, false);

        Spinner visitSpinner = findViewById(R.id.symptom_visit_type);
        VisitType visitType = visitSpinner.getSelectedItemPosition() == 0 ? VisitType.FIRST : VisitType.REVISIT;
        String note = ((EditText) findViewById(R.id.symptom_note)).getText().toString().trim();

        Intent intent = new Intent(this, ConfirmActivity.class)
                .putExtra(EXTRA_DRAFT, draft.withVisitDetails(visitType, symptoms, note));
        startActivity(intent);
    }
}
