package com.example.hospitalbooking.data;

import com.example.hospitalbooking.data.model.Hospital;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 명세 4.2 S3·S4의 날짜와 슬롯 규칙. 데이터의 offset을 실제 날짜로 환산한다.
 *
 * 선택 불가 날짜: 오늘 이전, 일요일, 데이터에 휴진으로 적힌 날, 그리고 남은 빈 슬롯이 없는 날.
 * 선택 불가 슬롯: 데이터에 마감으로 적힌 슬롯, 로컬에 이미 잡힌 예약 시각, 이미 시작 시각이 지난 슬롯.
 *
 * "이미 지난 슬롯"은 현재 시각이 필요하므로 생성자가 LocalDateTime을 받는다.
 * 남은 슬롯이 없는 날을 선택 가능하게 두면 S4에서 고를 것이 없는 막다른 길이 생기므로 여기서 거른다.
 */
public final class Schedule {
    /**
     * 가장 빠른 예약 가능일을 찾을 때 오늘부터 며칠까지 볼 것인가.
     * tools/gen_hospitals.py 의 FULL_SLOT_HORIZON_DAYS 와 같은 값으로 유지한다.
     */
    static final int LOOKAHEAD_DAYS = 42;

    private final HospitalData data;
    private final LocalDateTime now;
    private final LocalDate today;

    public Schedule(HospitalData data, LocalDateTime now) {
        this.data = data;
        this.now = now;
        this.today = now.toLocalDate();
    }

    public HospitalData data() {
        return data;
    }

    public LocalDateTime now() {
        return now;
    }

    public LocalDate today() {
        return today;
    }

    public List<String> slotTimes() {
        return data.slotTimes();
    }

    /** 오늘 기준 며칠 뒤인가. 과거면 음수. */
    public int dayOffset(LocalDate date) {
        return (int) ChronoUnit.DAYS.between(today, date);
    }

    /** 그 슬롯의 시작 시각이 지금이거나 지났는가. */
    public boolean hasPassed(LocalDate date, String time) {
        return !LocalDateTime.of(date, LocalTime.parse(time)).isAfter(now);
    }

    private boolean isOpenDay(Hospital hospital, LocalDate date) {
        if (date.isBefore(today)) {
            return false;
        }
        if (date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            return false;
        }
        return !hospital.isClosedOn(dayOffset(date));
    }

    /** 데이터상 마감되지 않았고 아직 시작하지 않은 슬롯이 하나라도 있는가. */
    public boolean hasOpenSlot(Hospital hospital, LocalDate date) {
        Set<String> full = hospital.fullSlotsOn(dayOffset(date));
        for (String time : slotTimes()) {
            if (!full.contains(time) && !hasPassed(date, time)) {
                return true;
            }
        }
        return false;
    }

    public boolean isSelectable(Hospital hospital, LocalDate date) {
        return isOpenDay(hospital, date) && hasOpenSlot(hospital, date);
    }

    /** 선택 가능한 가장 빠른 날. LOOKAHEAD_DAYS 안에 없으면 null. */
    public LocalDate earliestAvailable(Hospital hospital) {
        for (int d = 0; d < LOOKAHEAD_DAYS; d++) {
            LocalDate date = today.plusDays(d);
            if (isSelectable(hospital, date)) {
                return date;
            }
        }
        return null;
    }

    /** 그 날 이미 시작 시각이 지난 슬롯들. */
    public Set<String> passedSlots(LocalDate date) {
        Set<String> out = new HashSet<>();
        for (String time : slotTimes()) {
            if (hasPassed(date, time)) {
                out.add(time);
            }
        }
        return Collections.unmodifiableSet(out);
    }

    /** 그 날 선택할 수 없는 슬롯 시각. 데이터의 마감 슬롯, 로컬 예약 시각, 지난 슬롯의 합집합. */
    public Set<String> unavailableSlots(Hospital hospital, LocalDate date, Collection<String> reservedTimes) {
        Set<String> out = new HashSet<>(hospital.fullSlotsOn(dayOffset(date)));
        out.addAll(reservedTimes);
        out.addAll(passedSlots(date));
        return Collections.unmodifiableSet(out);
    }
}
