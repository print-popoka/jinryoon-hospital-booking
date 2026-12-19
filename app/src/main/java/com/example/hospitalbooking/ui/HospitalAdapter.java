package com.example.hospitalbooking.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.R;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Hospital;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** S2 목록 항목. contentDescription은 뷰 홀더에서 위치를 포함해 설정한다(명세 3.2). */
public final class HospitalAdapter extends RecyclerView.Adapter<HospitalAdapter.Holder> {

    public interface Listener {
        void onHospitalClicked(Hospital hospital);
    }

    private final Schedule schedule;
    private final Listener listener;
    private final List<Hospital> items = new ArrayList<>();

    public HospitalAdapter(Schedule schedule, Listener listener) {
        this.schedule = schedule;
        this.listener = listener;
    }

    public void submit(List<Hospital> hospitals) {
        items.clear();
        items.addAll(hospitals);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_hospital, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        Hospital hospital = items.get(position);
        LocalDate earliest = schedule.earliestAvailable(hospital);
        String distance = String.format(Locale.KOREA, "%.1f", hospital.distanceKm());
        String earliestText = earliest == null
                ? h.itemView.getContext().getString(R.string.hospital_earliest_none)
                : Formats.date(earliest);
        String earliestSpoken = earliest == null
                ? h.itemView.getContext().getString(R.string.hospital_earliest_none)
                : Formats.dateSpoken(earliest);

        h.name.setText(hospital.name());
        ((TextView)h.itemView.findViewById(R.id.hospital_status)).setText(hospital.isClosedOn(0)?"오늘 휴진":"진료 중");
        h.doctor.setText(h.itemView.getContext().getString(R.string.doctor_fmt, hospital.doctorName()));
        h.distance.setText(h.itemView.getContext().getString(R.string.hospital_distance_fmt, distance));
        h.earliest.setText(h.itemView.getContext().getString(R.string.hospital_earliest_fmt, earliestText));
        h.itemView.setContentDescription(h.itemView.getContext().getString(R.string.cd_hospital_item_fmt,
                position + 1, hospital.name(), hospital.doctorName(), distance, earliestSpoken));
        h.itemView.setOnClickListener(v -> listener.onHospitalClicked(hospital));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView doctor;
        final TextView distance;
        final TextView earliest;

        Holder(View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.hospital_name);
            doctor = itemView.findViewById(R.id.hospital_doctor);
            distance = itemView.findViewById(R.id.hospital_distance);
            earliest = itemView.findViewById(R.id.hospital_earliest);
        }
    }
}
