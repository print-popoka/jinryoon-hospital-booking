package com.example.hospitalbooking.ui;

import com.example.hospitalbooking.data.model.Department;
import com.example.hospitalbooking.data.model.Hospital;
import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.data.model.ReservationStatus;
import com.example.hospitalbooking.data.model.VisitType;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * S1→S6 사이를 Intent로 오가는 예약 초안. 불변. 단계마다 with…()로 채워 나간다.
 *
 * reservationId가 0이 아니면 기존 예약의 시간 변경(T2)이다. 그때는 S5를 건너뛴다.
 */
public final class BookingDraft implements Serializable {
    private static final long serialVersionUID = 1L;

    private final long reservationId;
    private final long createdAt;
    private final String departmentId;
    private final String departmentName;
    private final String hospitalId;
    private final String hospitalName;
    private final String doctorName;
    private final LocalDate date;
    private final String time;
    private final VisitType visitType;
    private final ArrayList<String> symptoms;
    private final String note;

    private BookingDraft(long reservationId, long createdAt, String departmentId, String departmentName,
                         String hospitalId, String hospitalName, String doctorName, LocalDate date, String time,
                         VisitType visitType, List<String> symptoms, String note) {
        this.reservationId = reservationId;
        this.createdAt = createdAt;
        this.departmentId = departmentId;
        this.departmentName = departmentName;
        this.hospitalId = hospitalId;
        this.hospitalName = hospitalName;
        this.doctorName = doctorName;
        this.date = date;
        this.time = time;
        this.visitType = visitType;
        this.symptoms = new ArrayList<>(symptoms);
        this.note = note;
    }

    public static BookingDraft forDepartment(Department d) {
        return new BookingDraft(0L, 0L, d.id(), d.name(), null, null, null, null, null,
                null, Collections.emptyList(), "");
    }

    /** T2: 기존 예약에서 시작한다. 날짜와 시각은 비워 S3에서 다시 고른다. */
    public static BookingDraft fromReservation(Reservation r) {
        return new BookingDraft(r.id(), r.createdAt(), r.departmentId(), r.departmentName(),
                r.hospitalId(), r.hospitalName(), r.doctorName(), null, null,
                r.visitType(), r.symptoms(), r.note());
    }

    public BookingDraft withHospital(Hospital h) {
        return new BookingDraft(reservationId, createdAt, departmentId, departmentName,
                h.id(), h.name(), h.doctorName(), null, null, visitType, symptoms, note);
    }

    /** 날짜를 바꾸면 시각은 비운다. 시각은 날짜에 딸린 선택이다. */
    public BookingDraft withDate(LocalDate newDate) {
        return new BookingDraft(reservationId, createdAt, departmentId, departmentName,
                hospitalId, hospitalName, doctorName, newDate, null, visitType, symptoms, note);
    }

    public BookingDraft withTime(String newTime) {
        return new BookingDraft(reservationId, createdAt, departmentId, departmentName,
                hospitalId, hospitalName, doctorName, date, newTime, visitType, symptoms, note);
    }

    public BookingDraft withVisitDetails(VisitType newVisitType, List<String> newSymptoms, String newNote) {
        return new BookingDraft(reservationId, createdAt, departmentId, departmentName,
                hospitalId, hospitalName, doctorName, date, time, newVisitType, newSymptoms,
                newNote == null ? "" : newNote);
    }

    public boolean isReschedule() {
        return reservationId != 0L;
    }

    public long reservationId() {
        return reservationId;
    }

    public String departmentId() {
        return departmentId;
    }

    public String departmentName() {
        return departmentName;
    }

    public String hospitalId() {
        return hospitalId;
    }

    public String hospitalName() {
        return hospitalName;
    }

    public String doctorName() {
        return doctorName;
    }

    public LocalDate date() {
        return date;
    }

    public String time() {
        return time;
    }

    public VisitType visitType() {
        return visitType;
    }

    public List<String> symptoms() {
        return Collections.unmodifiableList(symptoms);
    }

    public String note() {
        return note;
    }

    /** 확정 시점에 저장용 예약으로 바꾼다. 새 예약이면 now가 생성 시각이 된다. */
    public Reservation toReservation(long now) {
        return new Reservation.Builder()
                .id(reservationId)
                .hospitalId(hospitalId).hospitalName(hospitalName).doctorName(doctorName)
                .departmentId(departmentId).departmentName(departmentName)
                .date(date).time(time).visitType(visitType).symptoms(symptoms).note(note)
                .status(ReservationStatus.ACTIVE)
                .createdAt(createdAt == 0L ? now : createdAt)
                .build();
    }
}
