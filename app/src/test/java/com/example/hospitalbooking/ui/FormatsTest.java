package com.example.hospitalbooking.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.time.LocalDate;

/** 화면과 contentDescription에 쓰는 한국어 날짜·시각 표기. 2026-09-14는 월요일. */
public class FormatsTest {

    @Test
    public void date_isMonthDayAndShortWeekday() {
        assertEquals("9월 14일 (월)", Formats.date(LocalDate.of(2026, 9, 14)));
        assertEquals("10월 4일 (일)", Formats.date(LocalDate.of(2026, 10, 4)));
    }

    @Test
    public void dateSpoken_spellsOutTheWeekday() {
        assertEquals("9월 14일 월요일", Formats.dateSpoken(LocalDate.of(2026, 9, 14)));
    }

    @Test
    public void timeSpoken_usesAmPmAndDropsZeroMinutes() {
        assertEquals("오전 9시 30분", Formats.timeSpoken("09:30"));
        assertEquals("오후 1시", Formats.timeSpoken("13:00"));
        assertEquals("오후 12시", Formats.timeSpoken("12:00"));
        assertEquals("오후 5시 30분", Formats.timeSpoken("17:30"));
    }

    @Test
    public void dateTime_combinesDateAndSlot() {
        assertEquals("9월 14일 (월) 09:30", Formats.dateTime(LocalDate.of(2026, 9, 14), "09:30"));
        assertEquals("9월 14일 월요일 오전 9시 30분", Formats.dateTimeSpoken(LocalDate.of(2026, 9, 14), "09:30"));
    }
}
