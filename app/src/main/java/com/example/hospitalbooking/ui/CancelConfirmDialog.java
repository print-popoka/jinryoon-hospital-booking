package com.example.hospitalbooking.ui;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.example.hospitalbooking.R;
import com.example.hospitalbooking.data.model.Reservation;

/** 예약 취소 확인 창. S7 카드와 S8 상세가 같은 창을 쓴다 (명세 4.2 S8: 확인을 한 번 받고 수행). */
public final class CancelConfirmDialog {
    private CancelConfirmDialog() {
    }

    /** 띄우고 돌려준다. onConfirmed는 "예, 취소합니다"를 눌렀을 때 창이 닫힌 뒤 불린다. */
    public static AlertDialog show(Activity activity, Reservation reservation, Runnable onConfirmed) {
        View content = activity.getLayoutInflater().inflate(R.layout.dialog_cancel_confirm, null);
        ((TextView) content.findViewById(R.id.cancel_dialog_message)).setText(activity.getString(
                R.string.cancel_dialog_message_fmt,
                Formats.dateTime(reservation.date(), reservation.time()), reservation.hospitalName()));
        AlertDialog dialog = new AlertDialog.Builder(activity).setView(content).create();
        content.findViewById(R.id.cancel_dialog_yes).setOnClickListener(v -> {
            dialog.dismiss();
            onConfirmed.run();
        });
        content.findViewById(R.id.cancel_dialog_no).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
        return dialog;
    }
}
