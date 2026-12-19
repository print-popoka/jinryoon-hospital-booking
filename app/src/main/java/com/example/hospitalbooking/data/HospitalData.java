package com.example.hospitalbooking.data;

import com.example.hospitalbooking.data.model.Department;
import com.example.hospitalbooking.data.model.Hospital;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * assets/hospitals.json을 파싱한 불변 데이터셋. 파싱은 {@link #parse(String)} 하나로 한다.
 *
 * 파일 형식(오늘 기준 offset 규칙 포함)은 tools/gen_hospitals.py 머리말에 있다.
 */
public final class HospitalData {
    private final List<String> slotTimes;
    private final List<Department> departments;
    private final Map<String, Department> departmentsById;
    private final Map<String, Hospital> hospitalsById;
    private final Map<String, List<Hospital>> hospitalsByDepartment;

    private HospitalData(List<String> slotTimes, List<Department> departments, List<Hospital> hospitals) {
        this.slotTimes = Collections.unmodifiableList(slotTimes);
        this.departments = Collections.unmodifiableList(departments);

        Map<String, Department> deptMap = new LinkedHashMap<>();
        for (Department d : departments) {
            deptMap.put(d.id(), d);
        }
        this.departmentsById = Collections.unmodifiableMap(deptMap);

        Map<String, Hospital> byId = new LinkedHashMap<>();
        Map<String, List<Hospital>> byDept = new HashMap<>();
        for (Hospital h : hospitals) {
            byId.put(h.id(), h);
            List<Hospital> list = byDept.get(h.departmentId());
            if (list == null) {
                list = new ArrayList<>();
                byDept.put(h.departmentId(), list);
            }
            list.add(h);
        }
        for (Map.Entry<String, List<Hospital>> e : byDept.entrySet()) {
            e.setValue(Collections.unmodifiableList(e.getValue()));
        }
        this.hospitalsById = Collections.unmodifiableMap(byId);
        this.hospitalsByDepartment = Collections.unmodifiableMap(byDept);
    }

    /** 문서 전체를 검증하며 파싱한다. 필수 키가 없거나 값이 어긋나면 JSONException. */
    public static HospitalData parse(String json) throws JSONException {
        JSONObject root = new JSONObject(json);

        List<String> slotTimes = readStrings(root.getJSONArray("slotTimes"));
        if (slotTimes.isEmpty()) {
            throw new JSONException("slotTimes must not be empty");
        }
        Set<String> slotSet = new HashSet<>(slotTimes);

        List<Department> departments = new ArrayList<>();
        JSONArray deptArr = root.getJSONArray("departments");
        for (int i = 0; i < deptArr.length(); i++) {
            JSONObject d = deptArr.getJSONObject(i);
            departments.add(new Department(d.getString("id"), d.getString("name")));
        }
        Set<String> deptIds = new HashSet<>();
        for (Department d : departments) {
            deptIds.add(d.id());
        }

        List<Hospital> hospitals = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        JSONArray hospArr = root.getJSONArray("hospitals");
        for (int i = 0; i < hospArr.length(); i++) {
            Hospital h = readHospital(hospArr.getJSONObject(i), deptIds, slotSet);
            if (!seenIds.add(h.id())) {
                throw new JSONException("duplicate hospital id " + h.id());
            }
            hospitals.add(h);
        }
        return new HospitalData(slotTimes, departments, hospitals);
    }

    private static Hospital readHospital(JSONObject h, Set<String> deptIds, Set<String> slotSet)
            throws JSONException {
        String id = h.getString("id");
        String departmentId = h.getString("departmentId");
        if (!deptIds.contains(departmentId)) {
            throw new JSONException("hospital " + id + ": unknown departmentId " + departmentId);
        }

        Set<Integer> closed = new HashSet<>();
        JSONArray closedArr = h.getJSONArray("closedDayOffsets");
        for (int i = 0; i < closedArr.length(); i++) {
            closed.add(closedArr.getInt(i));
        }

        Map<Integer, Set<String>> full = new HashMap<>();
        JSONObject fullObj = h.getJSONObject("fullSlots");
        Iterator<String> keys = fullObj.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            int offset;
            try {
                offset = Integer.parseInt(key);
            } catch (NumberFormatException e) {
                throw new JSONException("hospital " + id + ": fullSlots key is not a day offset: " + key);
            }
            Set<String> times = new HashSet<>(readStrings(fullObj.getJSONArray(key)));
            for (String t : times) {
                if (!slotSet.contains(t)) {
                    throw new JSONException("hospital " + id + ": unknown slot time " + t);
                }
            }
            full.put(offset, times);
        }

        return new Hospital(id, departmentId, h.getString("name"), h.getString("doctorName"),
                h.getDouble("distanceKm"), closed, full);
    }

    private static List<String> readStrings(JSONArray arr) throws JSONException {
        List<String> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            out.add(arr.getString(i));
        }
        return out;
    }

    /** 09:00부터 17:30까지의 슬롯 시작 시각 목록(HH:mm), 파일 순서. */
    public List<String> slotTimes() {
        return slotTimes;
    }

    public List<Department> departments() {
        return departments;
    }

    public Department findDepartment(String id) {
        return departmentsById.get(id);
    }

    public Hospital findHospital(String id) {
        return hospitalsById.get(id);
    }

    /** 해당 진료과의 병원 목록, 파일 순서. 없으면 빈 목록. */
    public List<Hospital> hospitalsIn(String departmentId) {
        List<Hospital> list = hospitalsByDepartment.get(departmentId);
        return list == null ? Collections.emptyList() : list;
    }
}
