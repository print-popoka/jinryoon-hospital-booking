package com.example.hospitalbooking.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.hospitalbooking.data.model.Hospital;

import org.json.JSONException;
import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 명세 4.2 S3, S4의 날짜·슬롯 규칙. 2026-09-13은 일요일, 2026-09-14는 월요일이다. */
public class ScheduleTest {

    private static final LocalDate SAT = LocalDate.of(2026, 9, 12);
    private static final LocalDate SUN = LocalDate.of(2026, 9, 13);
    private static final LocalDate MON = LocalDate.of(2026, 9, 14);

    private static final String ALL_18 = "[\"09:00\",\"09:30\",\"10:00\",\"10:30\",\"11:00\",\"11:30\","
            + "\"12:00\",\"12:30\",\"13:00\",\"13:30\",\"14:00\",\"14:30\",\"15:00\",\"15:30\",\"16:00\","
            + "\"16:30\",\"17:00\",\"17:30\"]";

    private static HospitalData data(String closedOffsets, String fullSlots) throws JSONException {
        return HospitalData.parse("{\"slotTimes\": " + ALL_18 + ","
                + "\"departments\": [{\"id\": \"internal\", \"name\": \"내과\"}],"
                + "\"hospitals\": [{\"id\": \"h\", \"departmentId\": \"internal\", \"name\": \"n\","
                + "\"doctorName\": \"d\", \"distanceKm\": 1.0,"
                + "\"closedDayOffsets\": " + closedOffsets + ", \"fullSlots\": " + fullSlots + "}]}");
    }

    /** 자정 기준. 그날 슬롯이 전부 미래라 날짜 규칙만 검사할 수 있다. */
    private static Schedule schedule(LocalDate today, String closed, String full) throws JSONException {
        return new Schedule(data(closed, full), today.atStartOfDay());
    }

    private static Schedule scheduleAt(LocalDateTime now, String closed, String full) throws JSONException {
        return new Schedule(data(closed, full), now);
    }

    private static Hospital only(Schedule s) {
        return s.data().findHospital("h");
    }

    @Test
    public void slotTimes_comeFromTheDataset() throws JSONException {
        Schedule s = schedule(MON, "[]", "{}");
        List<String> slots = s.slotTimes();
        assertEquals(18, slots.size());
        assertEquals("09:00", slots.get(0));
        assertEquals("17:30", slots.get(17));
    }

    @Test
    public void isSelectable_rejectsDaysBeforeToday() throws JSONException {
        Schedule s = schedule(MON, "[]", "{}");
        assertFalse(s.isSelectable(only(s), MON.minusDays(1)));
        assertFalse(s.isSelectable(only(s), MON.minusDays(30)));
    }

    @Test
    public void isSelectable_acceptsTodayAndLaterWeekdays() throws JSONException {
        Schedule s = schedule(MON, "[]", "{}");
        assertTrue(s.isSelectable(only(s), MON));
        assertTrue(s.isSelectable(only(s), MON.plusDays(1)));
        assertTrue(s.isSelectable(only(s), MON.plusDays(5))); // 토요일도 진료
    }

    @Test
    public void isSelectable_rejectsSundays() throws JSONException {
        Schedule s = schedule(SAT, "[]", "{}");
        assertFalse(s.isSelectable(only(s), SUN));
        assertFalse(s.isSelectable(only(s), SUN.plusWeeks(1)));
    }

    @Test
    public void isSelectable_rejectsClosedDaysGivenAsOffsetsFromToday() throws JSONException {
        Schedule s = schedule(MON, "[0, 3]", "{}");
        assertFalse(s.isSelectable(only(s), MON));               // offset 0
        assertTrue(s.isSelectable(only(s), MON.plusDays(1)));    // offset 1
        assertFalse(s.isSelectable(only(s), MON.plusDays(3)));   // offset 3
    }

    @Test
    public void earliestAvailable_isTodayWhenNothingBlocksIt() throws JSONException {
        Schedule s = schedule(MON, "[]", "{}");
        assertEquals(MON, s.earliestAvailable(only(s)));
    }

    @Test
    public void earliestAvailable_skipsClosedDaysAndSundays() throws JSONException {
        // 토(0) 휴진, 일(1) 일요일, 월(2) 휴진 → 화(3)
        Schedule s = schedule(SAT, "[0, 2]", "{}");
        assertEquals(SAT.plusDays(3), s.earliestAvailable(only(s)));
    }

    @Test
    public void earliestAvailable_skipsDaysWhereEverySlotIsFull() throws JSONException {
        Schedule s = schedule(MON, "[]", "{\"0\": " + ALL_18 + "}");
        assertEquals(MON.plusDays(1), s.earliestAvailable(only(s)));
    }

    @Test
    public void earliestAvailable_returnsNullWhenEveryDayInTheLookaheadWindowIsClosed() throws JSONException {
        StringBuilder closed = new StringBuilder("[");
        for (int d = 0; d < Schedule.LOOKAHEAD_DAYS; d++) {
            closed.append(d == 0 ? "" : ",").append(d);
        }
        closed.append("]");
        Schedule s = schedule(MON, closed.toString(), "{}");
        assertNull(s.earliestAvailable(only(s)));
    }

    @Test
    public void unavailableSlots_returnsFullSlotsForThatDate() throws JSONException {
        Schedule s = schedule(MON, "[]", "{\"2\": [\"09:00\", \"13:30\"]}");
        Set<String> expected = new HashSet<>(Arrays.asList("09:00", "13:30"));
        assertEquals(expected, s.unavailableSlots(only(s), MON.plusDays(2), Collections.emptyList()));
        assertTrue(s.unavailableSlots(only(s), MON.plusDays(1), Collections.emptyList()).isEmpty());
    }

    @Test
    public void unavailableSlots_alsoIncludesTimesAlreadyReservedLocally() throws JSONException {
        Schedule s = schedule(MON, "[]", "{\"0\": [\"09:00\"]}");
        Set<String> result = s.unavailableSlots(only(s), MON, Arrays.asList("10:00", "09:00"));
        assertEquals(new HashSet<>(Arrays.asList("09:00", "10:00")), result);
    }

    @Test
    public void unavailableSlots_includesSlotsThatAlreadyStartedToday() throws JSONException {
        Schedule s = scheduleAt(MON.atTime(10, 10), "[]", "{}");
        Set<String> today = s.unavailableSlots(only(s), MON, Collections.emptyList());
        assertTrue(today.contains("09:00"));
        assertTrue(today.contains("09:30"));
        assertTrue(today.contains("10:00"));
        assertFalse(today.contains("10:30"));
        assertTrue(s.unavailableSlots(only(s), MON.plusDays(1), Collections.emptyList()).isEmpty());
    }

    @Test
    public void isSelectable_rejectsTodayOnceEverySlotHasStarted() throws JSONException {
        Schedule s = scheduleAt(MON.atTime(17, 30), "[]", "{}");   // 마지막 슬롯 17:30 시작 → 남은 슬롯 없음
        assertFalse(s.isSelectable(only(s), MON));
        assertTrue(s.isSelectable(only(s), MON.plusDays(1)));
    }

    @Test
    public void isSelectable_rejectsADayWhoseEverySlotIsFull() throws JSONException {
        Schedule s = schedule(MON, "[]", "{\"1\": " + ALL_18 + "}");
        assertFalse(s.isSelectable(only(s), MON.plusDays(1)));
    }

    @Test
    public void earliestAvailable_skipsTodayOnceEverySlotHasStarted() throws JSONException {
        Schedule s = scheduleAt(MON.atTime(18, 0), "[]", "{}");
        assertEquals(MON.plusDays(1), s.earliestAvailable(only(s)));
    }

    @Test
    public void hasPassed_isTrueForSlotsAtOrBeforeNow() throws JSONException {
        Schedule s = scheduleAt(MON.atTime(9, 30), "[]", "{}");
        assertTrue(s.hasPassed(MON, "09:00"));
        assertTrue(s.hasPassed(MON, "09:30"));
        assertFalse(s.hasPassed(MON, "10:00"));
        assertFalse(s.hasPassed(MON.plusDays(1), "09:00"));
    }

    @Test
    public void dayOffset_isDaysFromToday() throws JSONException {
        Schedule s = schedule(MON, "[]", "{}");
        assertEquals(0, s.dayOffset(MON));
        assertEquals(7, s.dayOffset(MON.plusWeeks(1)));
        assertEquals(-1, s.dayOffset(MON.minusDays(1)));
    }
}
