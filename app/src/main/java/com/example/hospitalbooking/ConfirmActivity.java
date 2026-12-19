package com.example.hospitalbooking;

import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

import com.example.hospitalbooking.data.SlotAlreadyBookedException;
import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.ui.Formats;

/** S6 예약 내용 확인. 확정하면 저장하고 S7로 간다. 버튼 레이블은 "예약 확정"이다(되돌릴 수 없음을 드러낸다). */
public class ConfirmActivity extends BaseActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BookingDraft draft = draftFromIntent();
        boolean reschedule = draft.isReschedule();
        setContentViewWithHeader(R.layout.activity_confirm,
                reschedule ? R.string.s6_title_reschedule : R.string.s6_title);

        ((TextView) findViewById(R.id.confirm_department)).setText(draft.departmentName());
        ((TextView) findViewById(R.id.confirm_hospital)).setText(draft.hospitalName());
        ((TextView) findViewById(R.id.confirm_doctor)).setText(getString(R.string.doctor_fmt, draft.doctorName()));
        TextView dateTime = findViewById(R.id.confirm_datetime);
        dateTime.setText(Formats.dateTime(draft.date(), draft.time()));
        dateTime.setContentDescription(Formats.dateTimeSpoken(draft.date(), draft.time()));
        if (DefectFlags.D8_AMBIGUOUS_TIME_LABEL) {
            // D8: S4 는 "14:30" 만 보여 주고 여기서는 "접수 14:30" 이라 적어 두 화면의 뜻이 어긋난다
            dateTime.setText(getString(R.string.confirm_datetime_reception_fmt, Formats.dateTime(draft.date(), draft.time())));
            dateTime.setContentDescription(getString(R.string.confirm_datetime_reception_fmt,
                    Formats.dateTimeSpoken(draft.date(), draft.time())));
        }
        ((TextView) findViewById(R.id.confirm_visit_type)).setText(visitTypeLabel(draft.visitType()));
        ((TextView) findViewById(R.id.confirm_symptoms)).setText(String.join(", ", draft.symptoms()));
        ((TextView) findViewById(R.id.confirm_note)).setText(
                draft.note().isEmpty() ? getString(R.string.note_empty) : draft.note());

        Button submit = findViewById(R.id.confirm_submit);
        submit.setText(reschedule ? R.string.confirm_submit_reschedule : R.string.confirm_submit);
        submit.setContentDescription(getString(reschedule
                ? R.string.cd_confirm_submit_reschedule : R.string.cd_confirm_submit));
        if (DefectFlags.D6_CONFIRM_LABELED_NEXT) {
            // D6: 최종 확정 버튼이 "다음". 되돌릴 수 없는 단계라는 것이 보이지 않는다
            submit.setText(R.string.next);
            submit.setContentDescription(getString(R.string.next));
        }
        submit.setOnClickListener(v -> submit(draft));
    }

    private void submit(BookingDraft draft) {
        Reservation reservation = draft.toReservation(System.currentTimeMillis());
        try {
            if (draft.isReschedule()) {
                store().update(reservation);
            } else {
                reservation = store().insert(reservation);
            }
        } catch (SlotAlreadyBookedException e) {
            setErrorVisible(findViewById(R.id.confirm_error), true);
            return;
        }
        android.content.Intent home = new android.content.Intent(this, HomeActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP);
        android.content.Intent receipt = new android.content.Intent(this, BookingCompleteActivity.class)
                .putExtra(EXTRA_RESERVATION_ID, reservation.id()).putExtra("changed", draft.isReschedule());
        startActivities(new android.content.Intent[]{home, receipt});
        finish();
    }
}
