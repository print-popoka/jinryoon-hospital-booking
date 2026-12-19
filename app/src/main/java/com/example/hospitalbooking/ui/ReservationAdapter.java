package com.example.hospitalbooking.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.DefectFlags;
import com.example.hospitalbooking.R;
import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.data.model.ReservationStatus;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** S7 목록 항목. 뷰 홀더에서 위치를 포함한 contentDescription을 설정한다(명세 3.2). */
public final class ReservationAdapter extends RecyclerView.Adapter<ReservationAdapter.Holder> {

    public interface Listener {
        void onReservationClicked(Reservation reservation);

        void onChangeClicked(Reservation reservation);

        void onCancelClicked(Reservation reservation);
    }

    private final Listener listener;
    private final List<Reservation> items = new ArrayList<>();
    private LocalDateTime now = com.example.hospitalbooking.data.ScenarioClock.now();

    public ReservationAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setNow(LocalDateTime value) {
        now = value;
    }

    public void submit(List<Reservation> reservations) {
        items.clear();
        items.addAll(reservations);
        notifyDataSetChanged();
    }

    public static String statusLabel(Context c, Reservation r, LocalDateTime now) {
        if (r.status() == ReservationStatus.CANCELLED) {
            return c.getString(R.string.status_cancelled);
        }
        return c.getString(r.isUpcoming(now) ? R.string.status_active : R.string.status_past);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_reservation, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        Reservation r = items.get(position);
        Context c = h.itemView.getContext();
        String hospitalLine = c.getString(R.string.reservation_hospital_fmt, r.hospitalName(), r.doctorName());
        String status = statusLabel(c, r, now);

        h.dateTime.setText(Formats.dateTime(r.date(), r.time()));
        h.hospital.setText(hospitalLine);
        h.status.setText(status);
        h.itemView.setContentDescription(c.getString(R.string.cd_reservation_item_fmt,
                position + 1, Formats.dateTimeSpoken(r.date(), r.time()), hospitalLine, status));
        h.itemView.setOnClickListener(v -> listener.onReservationClicked(r));

        // 카드 하단 버튼: 예정된 예약에만. 레이블에 몇 번째 예약인지 넣는다 (명세 3.2)
        boolean editable = r.isUpcoming(now);
        // D5: Base 는 카드 하단 버튼(S8 과 같은 상대 위치), Before 는 우측 상단 더보기 메뉴 안
        boolean hiddenInMenu = DefectFlags.D5_CANCEL_POSITION_INCONSISTENT;
        h.actions.setVisibility(editable && !hiddenInMenu ? View.VISIBLE : View.GONE);
        h.more.setVisibility(editable && hiddenInMenu ? View.VISIBLE : View.GONE);
        h.menu.setVisibility(View.GONE);
        h.change.setContentDescription(c.getString(R.string.cd_reservation_change_fmt, position + 1));
        h.cancel.setContentDescription(c.getString(R.string.cd_reservation_cancel_fmt, position + 1));
        h.menuChange.setContentDescription(c.getString(R.string.cd_reservation_change_fmt, position + 1));
        h.menuCancel.setContentDescription(c.getString(R.string.cd_reservation_cancel_fmt, position + 1));
        h.more.setContentDescription(c.getString(R.string.cd_reservation_more_fmt, position + 1));
        h.change.setOnClickListener(editable ? v -> listener.onChangeClicked(r) : null);
        h.cancel.setOnClickListener(editable ? v -> listener.onCancelClicked(r) : null);
        h.menuChange.setOnClickListener(editable ? v -> listener.onChangeClicked(r) : null);
        h.menuCancel.setOnClickListener(editable ? v -> listener.onCancelClicked(r) : null);
        h.more.setOnClickListener(v -> h.menu.setVisibility(h.menu.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView dateTime;
        final TextView hospital;
        final TextView status;
        final View actions;
        final View change;
        final View cancel;
        final View more;
        final View menu;
        final View menuChange;
        final View menuCancel;

        Holder(View itemView) {
            super(itemView);
            dateTime = itemView.findViewById(R.id.reservation_datetime);
            hospital = itemView.findViewById(R.id.reservation_hospital);
            status = itemView.findViewById(R.id.reservation_status);
            actions = itemView.findViewById(R.id.reservation_actions);
            change = itemView.findViewById(R.id.reservation_change);
            cancel = itemView.findViewById(R.id.reservation_cancel);
            more = itemView.findViewById(R.id.reservation_more);
            menu = itemView.findViewById(R.id.reservation_menu);
            menuChange = itemView.findViewById(R.id.reservation_menu_change);
            menuCancel = itemView.findViewById(R.id.reservation_menu_cancel);
        }
    }
}
