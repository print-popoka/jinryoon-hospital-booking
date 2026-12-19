package com.example.hospitalbooking.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.data.model.ReservationStatus;
import com.example.hospitalbooking.data.model.VisitType;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/** 명세 5.2: 예약 내역은 로컬 DB(SQLite)에 저장되고 앱을 껐다 켜도 남는다. 실제 SQLite로 검증한다. */
@RunWith(AndroidJUnit4.class)
public class ReservationStoreTest {
    private static final String DB = "test_reservations.db";

    private Context context;
    private ReservationStore store;

    private static Reservation.Builder sample() {
        return new Reservation.Builder()
                .hospitalId("internal-01").hospitalName("별밭내과의원").doctorName("김하늘")
                .departmentId("internal").departmentName("내과")
                .date(LocalDate.of(2026, 9, 14)).time("09:30")
                .visitType(VisitType.FIRST).symptoms(Arrays.asList("통증", "발열")).note("무릎이 아픔")
                .createdAt(1_000L);
    }

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.deleteDatabase(DB);
        store = new ReservationStore(context, DB);
    }

    @After
    public void tearDown() {
        store.close();
        context.deleteDatabase(DB);
    }

    @Test
    public void insert_assignsAnIdAndRoundTripsEveryField() {
        Reservation saved = store.insert(sample().build());

        assertNotEquals(0L, saved.id());
        Reservation loaded = store.findById(saved.id());
        assertNotNull(loaded);
        assertEquals(saved.id(), loaded.id());
        assertEquals("internal-01", loaded.hospitalId());
        assertEquals("별밭내과의원", loaded.hospitalName());
        assertEquals("김하늘", loaded.doctorName());
        assertEquals("internal", loaded.departmentId());
        assertEquals("내과", loaded.departmentName());
        assertEquals(LocalDate.of(2026, 9, 14), loaded.date());
        assertEquals("09:30", loaded.time());
        assertEquals(VisitType.FIRST, loaded.visitType());
        assertEquals(Arrays.asList("통증", "발열"), loaded.symptoms());
        assertEquals("무릎이 아픔", loaded.note());
        assertEquals(ReservationStatus.ACTIVE, loaded.status());
        assertEquals(1_000L, loaded.createdAt());
    }

    @Test
    public void findById_returnsNullForUnknownId() {
        assertNull(store.findById(12345L));
    }

    @Test
    public void getAll_isOrderedByDateThenTime() {
        store.insert(sample().date(LocalDate.of(2026, 9, 20)).time("09:00").build());
        store.insert(sample().date(LocalDate.of(2026, 9, 14)).time("15:00").build());
        store.insert(sample().date(LocalDate.of(2026, 9, 14)).time("09:30").build());

        List<Reservation> all = store.getAll();
        assertEquals(3, all.size());
        assertEquals("09:30", all.get(0).time());
        assertEquals("15:00", all.get(1).time());
        assertEquals(LocalDate.of(2026, 9, 20), all.get(2).date());
    }

    @Test
    public void update_replacesDateAndTimeOfThatReservationOnly() {
        Reservation a = store.insert(sample().build());
        Reservation b = store.insert(sample().time("10:00").build());

        store.update(a.withDateTime(LocalDate.of(2026, 9, 16), "14:00"));

        assertEquals(LocalDate.of(2026, 9, 16), store.findById(a.id()).date());
        assertEquals("14:00", store.findById(a.id()).time());
        assertEquals("10:00", store.findById(b.id()).time());
        assertEquals(LocalDate.of(2026, 9, 14), store.findById(b.id()).date());
    }

    @Test(expected = IllegalArgumentException.class)
    public void update_rejectsAReservationThatWasNeverSaved() {
        store.update(sample().build());
    }

    @Test
    public void cancel_marksTheReservationCancelledAndKeepsIt() {
        Reservation a = store.insert(sample().build());

        store.cancel(a.id());

        Reservation loaded = store.findById(a.id());
        assertNotNull(loaded);
        assertEquals(ReservationStatus.CANCELLED, loaded.status());
        assertEquals(1, store.getAll().size());
    }

    @Test
    public void reservedTimes_returnsOnlyActiveTimesForThatHospitalAndDate() {
        LocalDate day = LocalDate.of(2026, 9, 14);
        store.insert(sample().time("09:30").build());
        store.insert(sample().time("11:00").build());
        Reservation cancelled = store.insert(sample().time("13:00").build());
        store.cancel(cancelled.id());
        store.insert(sample().hospitalId("eye-01").time("14:00").build());          // 다른 병원
        store.insert(sample().date(day.plusDays(1)).time("15:00").build());       // 다른 날

        List<String> times = store.reservedTimes("internal-01", day);
        assertEquals(Arrays.asList("09:30", "11:00"), times);
    }

    @Test
    public void data_survivesClosingAndReopeningTheStore() {
        Reservation a = store.insert(sample().build());
        store.close();

        store = new ReservationStore(context, DB);
        Reservation loaded = store.findById(a.id());
        assertNotNull(loaded);
        assertEquals("09:30", loaded.time());
    }

    @Test(expected = SlotAlreadyBookedException.class)
    public void insert_rejectsASecondActiveReservationForTheSameHospitalDateAndTime() {
        store.insert(sample().build());
        store.insert(sample().build());
    }

    @Test
    public void insert_allowsRebookingASlotWhoseReservationWasCancelled() {
        Reservation first = store.insert(sample().build());
        store.cancel(first.id());

        Reservation second = store.insert(sample().build());

        assertNotEquals(first.id(), second.id());
        assertEquals(Arrays.asList("09:30"), store.reservedTimes("internal-01", LocalDate.of(2026, 9, 14)));
    }

    @Test(expected = SlotAlreadyBookedException.class)
    public void update_rejectsMovingOntoASlotAnotherActiveReservationHolds() {
        store.insert(sample().time("09:30").build());
        Reservation other = store.insert(sample().time("10:00").build());
        store.update(other.withDateTime(LocalDate.of(2026, 9, 14), "09:30"));
    }

    @Test
    public void update_allowsSavingTheSameReservationOntoItsOwnSlot() {
        Reservation a = store.insert(sample().build());
        store.update(a.toBuilder().note("메모만 바꿈").build());
        assertEquals("메모만 바꿈", store.findById(a.id()).note());
    }

    @Test
    public void get_returnsOneSharedInstancePerProcess() {
        assertSame(ReservationStore.get(context), ReservationStore.get(context));
    }

    @Test
    public void emptyStore_hasNoReservations() {
        assertTrue(store.getAll().isEmpty());
        assertTrue(store.reservedTimes("internal-01", LocalDate.of(2026, 9, 14)).isEmpty());
    }
}
