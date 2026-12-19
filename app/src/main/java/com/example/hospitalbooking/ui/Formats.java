package com.example.hospitalbooking.ui;

import java.time.LocalDate;

/** 화면 표기와 contentDescription용 한국어 날짜·시각 문자열. Android 의존 없음. */
public final class Formats {
    private static final String[] WEEKDAYS = {"월", "화", "수", "목", "금", "토", "일"}; // DayOfWeek 1..7

    private Formats() {
    }

    public static String weekday(LocalDate d) {
        return WEEKDAYS[d.getDayOfWeek().getValue() - 1];
    }

    /** 9월 14일 (월) */
    public static String date(LocalDate d) {
        return d.getMonthValue() + "월 " + d.getDayOfMonth() + "일 (" + weekday(d) + ")";
    }

    /** 9월 14일 월요일 */
    public static String dateSpoken(LocalDate d) {
        return d.getMonthValue() + "월 " + d.getDayOfMonth() + "일 " + weekday(d) + "요일";
    }

    /** "09:30" → 오전 9시 30분, "13:00" → 오후 1시 */
    public static String timeSpoken(String hhmm) {
        int hour = Integer.parseInt(hhmm.substring(0, 2));
        int minute = Integer.parseInt(hhmm.substring(3, 5));
        String half = hour < 12 ? "오전" : "오후";
        int hour12 = hour % 12 == 0 ? 12 : hour % 12;
        return half + " " + hour12 + "시" + (minute == 0 ? "" : " " + minute + "분");
    }

    public static String dateTime(LocalDate d, String hhmm) {
        return date(d) + " " + hhmm;
    }

    public static String dateTimeSpoken(LocalDate d, String hhmm) {
        return dateSpoken(d) + " " + timeSpoken(hhmm);
    }
}
