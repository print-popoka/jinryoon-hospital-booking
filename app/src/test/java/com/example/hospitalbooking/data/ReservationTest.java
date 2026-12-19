package com.example.hospitalbooking.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.data.model.ReservationStatus;
import com.example.hospitalbooking.data.model.VisitType;

import org.junit.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;

public class ReservationTest {

    private static Reservation.Builder base() {
        return new Reservation.Builder()
                .hospitalId("internal-01").hospitalName("별밭내과의원").doctorName("김하늘")
                .departmentId("internal").departmentName("내과")
                .date(LocalDate.of(2026, 9, 14)).time("09:30")
                .visitType(VisitType.FIRST).symptoms(Arrays.asList("통증", "발열")).note("")
                .createdAt(1_000L);
    }

    @Test
    public void build_defaultsToActiveWithNoId() {
        Reservation r = base().build();
        assertEquals(0L, r.id());
        assertEquals(ReservationStatus.ACTIVE, r.status());
        assertEquals("09:30", r.time());
        assertEquals(Arrays.asList("통증", "발열"), r.symptoms());
    }

    @Test(expected = IllegalStateException.class)
    public void build_rejectsMissingDate() {
        new Reservation.Builder().hospitalId("x").time("09:00").build();
    }

    @Test(expected = IllegalStateException.class)
    public void build_rejectsTimeThatIsNotHHmm() {
        base().time("9:30 ").build();
    }

    @Test
    public void withDateTime_returnsACopyAndLeavesTheOriginalUntouched() {
        Reservation original = base().build();
        Reservation moved = original.withDateTime(LocalDate.of(2026, 9, 16), "14:00");

        assertNotSame(original, moved);
        assertEquals(LocalDate.of(2026, 9, 14), original.date());
        assertEquals("09:30", original.time());
        assertEquals(LocalDate.of(2026, 9, 16), moved.date());
        assertEquals("14:00", moved.time());
        assertEquals(original.hospitalId(), moved.hospitalId());
    }

    @Test
    public void withStatus_returnsACopyWithNewStatus() {
        Reservation r = base().build();
        Reservation cancelled = r.withStatus(ReservationStatus.CANCELLED);
        assertEquals(ReservationStatus.ACTIVE, r.status());
        assertEquals(ReservationStatus.CANCELLED, cancelled.status());
    }

    @Test
    public void dateTime_combinesDateAndSlotTime() {
        assertEquals(LocalDateTime.of(2026, 9, 14, 9, 30), base().build().dateTime());
    }

    @Test
    public void isUpcoming_trueOnlyForActiveReservationsAtOrAfterNow() {
        Reservation r = base().build(); // 2026-09-14 09:30
        assertTrue(r.isUpcoming(LocalDateTime.of(2026, 9, 14, 9, 0)));
        assertTrue(r.isUpcoming(LocalDateTime.of(2026, 9, 14, 9, 30)));
        assertFalse(r.isUpcoming(LocalDateTime.of(2026, 9, 14, 9, 31)));
        assertFalse(r.withStatus(ReservationStatus.CANCELLED).isUpcoming(LocalDateTime.of(2026, 9, 1, 0, 0)));
    }

    @Test
    public void symptoms_areNotModifiableFromOutside() {
        Reservation r = base().build();
        try {
            r.symptoms().add("추가");
        } catch (UnsupportedOperationException expected) {
            return;
        }
        throw new AssertionError("symptoms() must be unmodifiable");
    }
}
