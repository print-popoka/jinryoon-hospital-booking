package com.example.hospitalbooking.data;

import java.time.LocalDate;

/** 같은 병원·날짜·시각에 취소되지 않은 예약이 이미 있다. DB의 부분 유니크 인덱스가 근거다. */
public final class SlotAlreadyBookedException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public SlotAlreadyBookedException(String hospitalId, LocalDate date, String time) {
        super(hospitalId + " " + date + " " + time + " 슬롯은 이미 예약돼 있다");
    }
}
