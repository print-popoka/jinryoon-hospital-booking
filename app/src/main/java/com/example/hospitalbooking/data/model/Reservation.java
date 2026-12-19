package com.example.hospitalbooking.data.model;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 예약 한 건. 불변. 변경은 with…()로 복사본을 만든다.
 *
 * id가 0이면 아직 저장되지 않은 초안이다. S1→S6 사이를 Intent로 오가는 초안도 이 클래스를 쓴다.
 */
public final class Reservation implements Serializable {
    private static final long serialVersionUID = 1L;

    private final long id;
    private final String hospitalId;
    private final String hospitalName;
    private final String doctorName;
    private final String departmentId;
    private final String departmentName;
    private final LocalDate date;
    private final String time;
    private final VisitType visitType;
    private final List<String> symptoms;
    private final String note;
    private final ReservationStatus status;
    private final long createdAt;

    private Reservation(Builder b) {
        this.id = b.id;
        this.hospitalId = b.hospitalId;
        this.hospitalName = b.hospitalName;
        this.doctorName = b.doctorName;
        this.departmentId = b.departmentId;
        this.departmentName = b.departmentName;
        this.date = b.date;
        this.time = b.time;
        this.visitType = b.visitType;
        this.symptoms = Collections.unmodifiableList(new ArrayList<>(b.symptoms));
        this.note = b.note;
        this.status = b.status;
        this.createdAt = b.createdAt;
    }

    public long id() {
        return id;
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

    public String departmentId() {
        return departmentId;
    }

    public String departmentName() {
        return departmentName;
    }

    public LocalDate date() {
        return date;
    }

    /** 슬롯 시작 시각, HH:mm. */
    public String time() {
        return time;
    }

    public VisitType visitType() {
        return visitType;
    }

    public List<String> symptoms() {
        return symptoms;
    }

    public String note() {
        return note;
    }

    public ReservationStatus status() {
        return status;
    }

    public long createdAt() {
        return createdAt;
    }

    public LocalDateTime dateTime() {
        return LocalDateTime.of(date, LocalTime.parse(time));
    }

    /** 예정된 예약인가: 취소되지 않았고 시각이 now 이후(같은 시각 포함)다. */
    public boolean isUpcoming(LocalDateTime now) {
        return status == ReservationStatus.ACTIVE && !dateTime().isBefore(now);
    }

    public Reservation withId(long newId) {
        return toBuilder().id(newId).build();
    }

    public Reservation withDateTime(LocalDate newDate, String newTime) {
        return toBuilder().date(newDate).time(newTime).build();
    }

    public Reservation withStatus(ReservationStatus newStatus) {
        return toBuilder().status(newStatus).build();
    }

    public Builder toBuilder() {
        return new Builder()
                .id(id).hospitalId(hospitalId).hospitalName(hospitalName).doctorName(doctorName)
                .departmentId(departmentId).departmentName(departmentName)
                .date(date).time(time).visitType(visitType).symptoms(symptoms).note(note)
                .status(status).createdAt(createdAt);
    }

    public static final class Builder {
        /** 슬롯 시각 형식. 저장 전에 경계에서 거른다. */
        private static final Pattern TIME_PATTERN = Pattern.compile("([01][0-9]|2[0-3]):[0-5][0-9]");

        private long id;
        private String hospitalId;
        private String hospitalName;
        private String doctorName;
        private String departmentId;
        private String departmentName;
        private LocalDate date;
        private String time;
        private VisitType visitType;
        private List<String> symptoms = Collections.emptyList();
        private String note = "";
        private ReservationStatus status = ReservationStatus.ACTIVE;
        private long createdAt;

        public Builder id(long v) {
            id = v;
            return this;
        }

        public Builder hospitalId(String v) {
            hospitalId = v;
            return this;
        }

        public Builder hospitalName(String v) {
            hospitalName = v;
            return this;
        }

        public Builder doctorName(String v) {
            doctorName = v;
            return this;
        }

        public Builder departmentId(String v) {
            departmentId = v;
            return this;
        }

        public Builder departmentName(String v) {
            departmentName = v;
            return this;
        }

        public Builder date(LocalDate v) {
            date = v;
            return this;
        }

        public Builder time(String v) {
            time = v;
            return this;
        }

        public Builder visitType(VisitType v) {
            visitType = v;
            return this;
        }

        public Builder symptoms(List<String> v) {
            symptoms = v == null ? Collections.emptyList() : v;
            return this;
        }

        public Builder note(String v) {
            note = v == null ? "" : v;
            return this;
        }

        public Builder status(ReservationStatus v) {
            status = v;
            return this;
        }

        public Builder createdAt(long v) {
            createdAt = v;
            return this;
        }

        public Reservation build() {
            require(hospitalId, "hospitalId");
            require(hospitalName, "hospitalName");
            require(doctorName, "doctorName");
            require(departmentId, "departmentId");
            require(departmentName, "departmentName");
            require(date, "date");
            require(time, "time");
            require(visitType, "visitType");
            require(status, "status");
            if (!TIME_PATTERN.matcher(time).matches()) {
                throw new IllegalStateException("Reservation.time must be HH:mm, got '" + time + "'");
            }
            return new Reservation(this);
        }

        private static void require(Object v, String field) {
            if (v == null) {
                throw new IllegalStateException("Reservation." + field + " is required");
            }
        }
    }
}
