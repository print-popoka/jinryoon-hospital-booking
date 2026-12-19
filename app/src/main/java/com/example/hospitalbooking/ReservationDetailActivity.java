package com.example.hospitalbooking;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.data.model.ReservationStatus;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.ui.CancelConfirmDialog;
import com.example.hospitalbooking.ui.Formats;
import com.example.hospitalbooking.ui.ReservationAdapter;

import java.time.LocalDateTime;

/**
 * S8 예약 상세. 변경은 S3으로, 취소는 확인 다이얼로그 한 번 뒤 수행하고 S7로 돌아간다.
 * 변경·취소 버튼은 스크롤 밖 고정 영역에 있어 열자마자 보인다.
 */
public class ReservationDetailActivity extends BaseActivity {
    private static final String STATE_DIALOG_SHOWING = "cancelDialogShowing";

    private long reservationId;
    private Reservation reservation;
    private AlertDialog cancelDialog;
    /** onStop에서 닫은 다이얼로그를 onResume에서 다시 띄우기 위한 표시. 회전·백그라운드 복귀 둘 다 덮는다. */
    private boolean dialogWasShowing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentViewWithHeader(R.layout.activity_reservation_detail, R.string.s8_title);
        reservationId = getIntent().getLongExtra(EXTRA_RESERVATION_ID, 0L);
        dialogWasShowing = savedInstanceState != null && savedInstanceState.getBoolean(STATE_DIALOG_SHOWING);

        android.view.View.OnClickListener onChange = v -> startActivity(
                new Intent(this, DateSelectActivity.class)
                        .putExtra(EXTRA_DRAFT, BookingDraft.fromReservation(reservation)));
        findViewById(R.id.detail_change).setOnClickListener(onChange);
        findViewById(R.id.detail_change_scrolled).setOnClickListener(onChange);   // D5: 스크롤 맨 아래 사본
        findViewById(R.id.detail_cancel).setOnClickListener(v -> showCancelDialog());
        findViewById(R.id.detail_cancel_scrolled).setOnClickListener(v -> showCancelDialog());
    }

    @Override
    protected void onResume() {
        super.onResume();
        reservation = store().findById(reservationId);
        if (reservation == null) {
            finish();
            return;
        }
        render();
        if (dialogWasShowing && reservation.isUpcoming(com.example.hospitalbooking.data.ScenarioClock.now())) {
            dialogWasShowing = false;
            showCancelDialog();
        }
    }

    private void render() {
        LocalDateTime now = com.example.hospitalbooking.data.ScenarioClock.now();
        ((TextView) findViewById(R.id.detail_status)).setText(ReservationAdapter.statusLabel(this, reservation, now));
        TextView dateTime = findViewById(R.id.detail_datetime);
        dateTime.setText(Formats.dateTime(reservation.date(), reservation.time()));
        dateTime.setContentDescription(Formats.dateTimeSpoken(reservation.date(), reservation.time()));
        ((TextView) findViewById(R.id.detail_department)).setText(reservation.departmentName());
        ((TextView) findViewById(R.id.detail_hospital)).setText(reservation.hospitalName());
        ((TextView) findViewById(R.id.detail_doctor)).setText(getString(R.string.doctor_fmt, reservation.doctorName()));
        ((TextView) findViewById(R.id.detail_visit_type)).setText(visitTypeLabel(reservation.visitType()));
        ((TextView) findViewById(R.id.detail_symptoms)).setText(String.join(", ", reservation.symptoms()));
        ((TextView) findViewById(R.id.detail_note)).setText(
                reservation.note().isEmpty() ? getString(R.string.note_empty) : reservation.note());

        boolean editable = reservation.isUpcoming(now);
        Button change = findViewById(R.id.detail_change);
        Button cancel = findViewById(R.id.detail_cancel);
        change.setEnabled(editable);
        cancel.setEnabled(editable);
        // D5: Base 는 스크롤 밖 고정 행(항상 보임), Before 는 안내 블록 아래 스크롤 최하단
        boolean belowFold = DefectFlags.D5_CANCEL_POSITION_INCONSISTENT;
        findViewById(R.id.detail_actions).setVisibility(belowFold ? android.view.View.GONE : android.view.View.VISIBLE);
        for (int id : new int[]{R.id.detail_notice_title, R.id.detail_notice_body, R.id.detail_actions_scrolled}) {
            findViewById(id).setVisibility(belowFold ? android.view.View.VISIBLE : android.view.View.GONE);
        }
        findViewById(R.id.detail_change_scrolled).setEnabled(editable);
        findViewById(R.id.detail_cancel_scrolled).setEnabled(editable);
        TextView reason = findViewById(R.id.detail_disabled_reason);
        if (editable) {
            reason.setVisibility(View.GONE);
        } else {
            reason.setText(reservation.status() == ReservationStatus.CANCELLED
                    ? R.string.detail_disabled_cancelled : R.string.detail_disabled_past);
            reason.setVisibility(View.VISIBLE);
        }
    }

    private void showCancelDialog() {
        cancelDialog = CancelConfirmDialog.show(this, reservation, () -> {
            store().cancel(reservationId);
            finish();                                   // → S7. S7은 onResume에서 목록을 다시 읽는다
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        // API 28+에서는 onStop 뒤에 불리므로 onStop이 남긴 표시를 함께 본다
        outState.putBoolean(STATE_DIALOG_SHOWING,
                dialogWasShowing || (cancelDialog != null && cancelDialog.isShowing()));
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (cancelDialog != null && cancelDialog.isShowing()) {
            dialogWasShowing = true;
            cancelDialog.dismiss();                     // 창 누수 방지. onResume에서 다시 띄운다
        }
    }
}
