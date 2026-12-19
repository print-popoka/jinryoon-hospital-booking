package com.example.hospitalbooking;

import android.content.Intent;
import android.os.Bundle;
import android.widget.RadioGroup;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.Hospital;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.ui.HospitalAdapter;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** S2 병원과 의사 목록. 거리순 / 빠른 예약순 정렬. */
public class HospitalListActivity extends BaseActivity {
    private static final String STATE_SORT_BY_EARLIEST = "sortByEarliest";

    private BookingDraft draft;
    private Schedule schedule;
    private HospitalAdapter adapter;
    private boolean sortByEarliest;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentViewWithHeader(R.layout.activity_hospital_list, R.string.s2_title);
        Object extra = getIntent().getSerializableExtra(EXTRA_DRAFT);
        draft = extra instanceof BookingDraft ? (BookingDraft) extra : null;
        schedule = schedule();
        String query = getIntent().getStringExtra("query");
        setHeaderTitle(query != null ? query+" 검색 결과" : getIntent().getBooleanExtra("doctors",false) ? "의료진 찾기"
                : draft != null ? draft.departmentName()+" 병원" : "주변 병원");

        sortByEarliest = savedInstanceState != null && savedInstanceState.getBoolean(STATE_SORT_BY_EARLIEST);
        RadioGroup sortGroup = findViewById(R.id.sort_group);
        sortGroup.check(sortByEarliest ? R.id.sort_by_earliest : R.id.sort_by_distance);
        sortGroup.setOnCheckedChangeListener((group, checkedId) -> {
            sortByEarliest = checkedId == R.id.sort_by_earliest;
            refresh();
        });

        RecyclerView list = findViewById(R.id.hospital_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        adapter = new HospitalAdapter(schedule, this::openDateSelect);
        list.setAdapter(adapter);
        for (int id : new int[]{R.id.filter_open, R.id.filter_night, R.id.filter_weekend}) {
            ((android.widget.CheckBox)findViewById(id)).setOnCheckedChangeListener((v, checked) -> refresh());
        }
        refresh();
    }

    private void refresh() {
        List<Hospital> hospitals = new ArrayList<>();
        if(draft != null) hospitals.addAll(data().hospitalsIn(draft.departmentId()));
        else for(com.example.hospitalbooking.data.model.Department dept : data().departments()) hospitals.addAll(data().hospitalsIn(dept.id()));
        String query = getIntent().getStringExtra("query");
        hospitals.removeIf(h -> {
            org.json.JSONObject profile = com.example.hospitalbooking.data.ClinicProfiles.get(this,h.id());
            if(query != null && !(h.name()+" "+h.doctorName()+" "+data().findDepartment(h.departmentId()).name()).contains(query)) return true;
            if(((android.widget.CheckBox)findViewById(R.id.filter_open)).isChecked() && h.isClosedOn(0)) return true;
            if(((android.widget.CheckBox)findViewById(R.id.filter_night)).isChecked() && !profile.optBoolean("night")) return true;
            return ((android.widget.CheckBox)findViewById(R.id.filter_weekend)).isChecked() && !profile.optBoolean("weekend");
        });
        Map<String, LocalDate> earliest = new HashMap<>();
        for (Hospital h : hospitals) {
            earliest.put(h.id(), schedule.earliestAvailable(h));
        }
        hospitals.sort((a, b) -> {
            if (sortByEarliest) {
                int byDate = compareNullsLast(earliest.get(a.id()), earliest.get(b.id()));
                if (byDate != 0) {
                    return byDate;
                }
            }
            return Double.compare(a.distanceKm(), b.distanceKm());
        });
        adapter.submit(hospitals);
        findViewById(R.id.list_empty).setVisibility(hospitals.isEmpty()?android.view.View.VISIBLE:android.view.View.GONE);
    }

    private static int compareNullsLast(LocalDate a, LocalDate b) {
        if (a == null && b == null) {
            return 0;
        }
        if (a == null) {
            return 1;
        }
        if (b == null) {
            return -1;
        }
        return a.compareTo(b);
    }

    private void openDateSelect(Hospital hospital) {
        Intent intent = new Intent(this, getIntent().getBooleanExtra("doctors",false)?DoctorProfileActivity.class:HospitalDetailActivity.class)
                .putExtra(EXTRA_DRAFT, BookingDraft.forDepartment(data().findDepartment(hospital.departmentId())).withHospital(hospital));
        startActivity(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_SORT_BY_EARLIEST, sortByEarliest);
    }
}
