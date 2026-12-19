package com.example.hospitalbooking.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.data.model.ReservationStatus;
import com.example.hospitalbooking.data.model.VisitType;

import org.json.JSONArray;
import org.json.JSONException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 예약 내역 로컬 저장소 (명세 5.2). SQLiteOpenHelper 하나, 테이블 하나.
 *
 * 저장 형식: 날짜는 ISO(yyyy-MM-dd), 시각은 HH:mm 문자열이라 문자열 정렬이 시간 순서와 같다.
 * 증상 목록은 JSON 배열 문자열로 한 칸에 넣는다.
 */
public final class ReservationStore extends SQLiteOpenHelper {
    public static final String DEFAULT_DB_NAME = "reservations.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE = "reservations";
    private static final String COL_ID = "_id";
    private static final String COL_HOSPITAL_ID = "hospital_id";
    private static final String COL_HOSPITAL_NAME = "hospital_name";
    private static final String COL_DOCTOR_NAME = "doctor_name";
    private static final String COL_DEPARTMENT_ID = "department_id";
    private static final String COL_DEPARTMENT_NAME = "department_name";
    private static final String COL_DATE = "date";
    private static final String COL_TIME = "time";
    private static final String COL_VISIT_TYPE = "visit_type";
    private static final String COL_SYMPTOMS = "symptoms";
    private static final String COL_NOTE = "note";
    private static final String COL_STATUS = "status";
    private static final String COL_CREATED_AT = "created_at";

    private static final String[] ALL_COLUMNS = {
            COL_ID, COL_HOSPITAL_ID, COL_HOSPITAL_NAME, COL_DOCTOR_NAME, COL_DEPARTMENT_ID,
            COL_DEPARTMENT_NAME, COL_DATE, COL_TIME, COL_VISIT_TYPE, COL_SYMPTOMS, COL_NOTE,
            COL_STATUS, COL_CREATED_AT,
    };

    private static volatile ReservationStore shared;

    /** 프로세스당 하나. 액티비티마다 열지 않고 이걸 쓴다 (연결·커서 누수 방지). close()하지 않는다. */
    public static ReservationStore get(Context context) {
        ReservationStore store = shared;
        if (store == null) {
            synchronized (ReservationStore.class) {
                store = shared;
                if (store == null) {
                    store = new ReservationStore(context.getApplicationContext(), DEFAULT_DB_NAME);
                    shared = store;
                }
            }
        }
        return store;
    }

    /** 테스트가 별도 DB 파일을 쓰기 위한 생성자. 앱 코드는 {@link #get(Context)}를 쓴다. */
    public ReservationStore(Context context, String dbName) {
        super(context, dbName, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + " ("
                + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, "
                + COL_HOSPITAL_ID + " TEXT NOT NULL, "
                + COL_HOSPITAL_NAME + " TEXT NOT NULL, "
                + COL_DOCTOR_NAME + " TEXT NOT NULL, "
                + COL_DEPARTMENT_ID + " TEXT NOT NULL, "
                + COL_DEPARTMENT_NAME + " TEXT NOT NULL, "
                + COL_DATE + " TEXT NOT NULL, "
                + COL_TIME + " TEXT NOT NULL, "
                + COL_VISIT_TYPE + " TEXT NOT NULL, "
                + COL_SYMPTOMS + " TEXT NOT NULL, "
                + COL_NOTE + " TEXT NOT NULL, "
                + COL_STATUS + " TEXT NOT NULL, "
                + COL_CREATED_AT + " INTEGER NOT NULL)");
        // 취소되지 않은 예약끼리는 같은 병원·날짜·시각을 가질 수 없다 (이중 예약 방어)
        db.execSQL("CREATE UNIQUE INDEX idx_active_slot ON " + TABLE
                + " (" + COL_HOSPITAL_ID + ", " + COL_DATE + ", " + COL_TIME + ")"
                + " WHERE " + COL_STATUS + " = '" + ReservationStatus.ACTIVE.name() + "'");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 버전 1뿐이다. 스키마가 바뀌면 여기서 마이그레이션한다.
        db.execSQL("DROP TABLE IF EXISTS " + TABLE);
        onCreate(db);
    }

    /** 저장하고 id가 채워진 복사본을 돌려준다. 슬롯이 이미 찼으면 SlotAlreadyBookedException. */
    public Reservation insert(Reservation reservation) {
        try {
            long id = getWritableDatabase().insertOrThrow(TABLE, null, toValues(reservation));
            return reservation.withId(id);
        } catch (SQLiteConstraintException e) {
            throw new SlotAlreadyBookedException(reservation.hospitalId(), reservation.date(), reservation.time());
        }
    }

    /**
     * id로 찾아 전 필드를 덮어쓴다. 저장된 적 없는 예약이면 IllegalArgumentException,
     * 옮겨 가려는 슬롯을 다른 예약이 쥐고 있으면 SlotAlreadyBookedException.
     */
    public void update(Reservation reservation) {
        if (reservation.id() == 0L) {
            throw new IllegalArgumentException("저장되지 않은 예약은 갱신할 수 없다");
        }
        int rows;
        try {
            rows = getWritableDatabase().update(TABLE, toValues(reservation),
                    COL_ID + " = ?", new String[]{String.valueOf(reservation.id())});
        } catch (SQLiteConstraintException e) {
            throw new SlotAlreadyBookedException(reservation.hospitalId(), reservation.date(), reservation.time());
        }
        if (rows == 0) {
            throw new IllegalArgumentException("예약 id " + reservation.id() + " 이(가) 없다");
        }
    }

    public void cancel(long id) {
        Reservation current = findById(id);
        if (current == null) {
            throw new IllegalArgumentException("예약 id " + id + " 이(가) 없다");
        }
        update(current.withStatus(ReservationStatus.CANCELLED));
    }

    public Reservation findById(long id) {
        try (Cursor c = getReadableDatabase().query(TABLE, ALL_COLUMNS,
                COL_ID + " = ?", new String[]{String.valueOf(id)}, null, null, null)) {
            return c.moveToFirst() ? fromCursor(c) : null;
        }
    }

    /** 전체 예약, 날짜·시각 오름차순. 취소된 것도 포함한다. */
    public List<Reservation> getAll() {
        List<Reservation> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query(TABLE, ALL_COLUMNS,
                null, null, null, null, COL_DATE + ", " + COL_TIME)) {
            while (c.moveToNext()) {
                out.add(fromCursor(c));
            }
        }
        return out;
    }

    /** 그 병원, 그 날에 잡혀 있는(취소되지 않은) 예약 시각들, 시각 오름차순. */
    public List<String> reservedTimes(String hospitalId, LocalDate date) {
        List<String> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query(TABLE, new String[]{COL_TIME},
                COL_HOSPITAL_ID + " = ? AND " + COL_DATE + " = ? AND " + COL_STATUS + " = ?",
                new String[]{hospitalId, date.toString(), ReservationStatus.ACTIVE.name()},
                null, null, COL_TIME)) {
            while (c.moveToNext()) {
                out.add(c.getString(0));
            }
        }
        return out;
    }

    private static ContentValues toValues(Reservation r) {
        ContentValues v = new ContentValues();
        v.put(COL_HOSPITAL_ID, r.hospitalId());
        v.put(COL_HOSPITAL_NAME, r.hospitalName());
        v.put(COL_DOCTOR_NAME, r.doctorName());
        v.put(COL_DEPARTMENT_ID, r.departmentId());
        v.put(COL_DEPARTMENT_NAME, r.departmentName());
        v.put(COL_DATE, r.date().toString());
        v.put(COL_TIME, r.time());
        v.put(COL_VISIT_TYPE, r.visitType().name());
        v.put(COL_SYMPTOMS, new JSONArray(r.symptoms()).toString());
        v.put(COL_NOTE, r.note());
        v.put(COL_STATUS, r.status().name());
        v.put(COL_CREATED_AT, r.createdAt());
        return v;
    }

    private static Reservation fromCursor(Cursor c) {
        return new Reservation.Builder()
                .id(c.getLong(c.getColumnIndexOrThrow(COL_ID)))
                .hospitalId(c.getString(c.getColumnIndexOrThrow(COL_HOSPITAL_ID)))
                .hospitalName(c.getString(c.getColumnIndexOrThrow(COL_HOSPITAL_NAME)))
                .doctorName(c.getString(c.getColumnIndexOrThrow(COL_DOCTOR_NAME)))
                .departmentId(c.getString(c.getColumnIndexOrThrow(COL_DEPARTMENT_ID)))
                .departmentName(c.getString(c.getColumnIndexOrThrow(COL_DEPARTMENT_NAME)))
                .date(LocalDate.parse(c.getString(c.getColumnIndexOrThrow(COL_DATE))))
                .time(c.getString(c.getColumnIndexOrThrow(COL_TIME)))
                .visitType(VisitType.valueOf(c.getString(c.getColumnIndexOrThrow(COL_VISIT_TYPE))))
                .symptoms(parseSymptoms(c.getString(c.getColumnIndexOrThrow(COL_SYMPTOMS))))
                .note(c.getString(c.getColumnIndexOrThrow(COL_NOTE)))
                .status(ReservationStatus.valueOf(c.getString(c.getColumnIndexOrThrow(COL_STATUS))))
                .createdAt(c.getLong(c.getColumnIndexOrThrow(COL_CREATED_AT)))
                .build();
    }

    private static List<String> parseSymptoms(String json) {
        try {
            JSONArray arr = new JSONArray(json);
            List<String> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                out.add(arr.getString(i));
            }
            return out;
        } catch (JSONException e) {
            throw new IllegalStateException("저장된 증상 목록이 손상됐다: " + json, e);
        }
    }
}
