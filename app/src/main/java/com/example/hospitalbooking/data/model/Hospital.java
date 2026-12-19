package com.example.hospitalbooking.data.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 병원 한 곳과 담당 의사 한 명. 불변.
 *
 * 날짜는 절대 날짜가 아니라 '오늘 기준 일 수(offset)'로 갖는다. 실제 날짜로의 환산은
 * {@link com.example.hospitalbooking.data.Schedule}이 맡는다.
 */
public final class Hospital {
    private final String id;
    private final String departmentId;
    private final String name;
    private final String doctorName;
    private final double distanceKm;
    private final Set<Integer> closedDayOffsets;
    private final Map<Integer, Set<String>> fullSlots;

    public Hospital(String id, String departmentId, String name, String doctorName, double distanceKm,
                    Set<Integer> closedDayOffsets, Map<Integer, Set<String>> fullSlots) {
        this.id = id;
        this.departmentId = departmentId;
        this.name = name;
        this.doctorName = doctorName;
        this.distanceKm = distanceKm;
        this.closedDayOffsets = Collections.unmodifiableSet(new HashSet<>(closedDayOffsets));
        Map<Integer, Set<String>> copy = new HashMap<>();
        for (Map.Entry<Integer, Set<String>> e : fullSlots.entrySet()) {
            copy.put(e.getKey(), Collections.unmodifiableSet(new HashSet<>(e.getValue())));
        }
        this.fullSlots = Collections.unmodifiableMap(copy);
    }

    public String id() {
        return id;
    }

    public String departmentId() {
        return departmentId;
    }

    public String name() {
        return name;
    }

    public String doctorName() {
        return doctorName;
    }

    public double distanceKm() {
        return distanceKm;
    }

    /** 오늘 기준 dayOffset일째가 휴진인가. */
    public boolean isClosedOn(int dayOffset) {
        return closedDayOffsets.contains(dayOffset);
    }

    /** 오늘 기준 dayOffset일째에 이미 마감된 슬롯 시각(HH:mm). 없으면 빈 집합. */
    public Set<String> fullSlotsOn(int dayOffset) {
        Set<String> s = fullSlots.get(dayOffset);
        return s == null ? Collections.emptySet() : s;
    }
}
