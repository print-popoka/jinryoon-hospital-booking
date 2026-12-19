import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 예약 DB 읽기 전용 조회 (사전고정 03 부기 2 3·5항). 앱 밖 PC 도구가 쓰며 앱 코드는 아니다.
 *
 * 기기에서 앱 uid 로 실행한다:
 *   run-as com.example.hospitalbooking sh -c 'CLASSPATH=<dex> app_process /system/bin ReservationQuery <db> <mode> [id]'
 *
 * 플랫폼 SQLite 를 OPEN_READONLY 로 연다. 쿼리는 아래 셋으로 고정이며 인자는 바인딩한다.
 * 임의 SQL·UPDATE·VACUUM·checkpoint 를 하지 않고 DB 파일을 복사하지 않는다.
 *   probe          읽기 전용 여부, reservations 열 이름, 행 수
 *   active         status='ACTIVE' 인 행의 _id·hospital_id·date·time·status
 *   status <id>    그 _id 의 status (행이 없으면 null)
 * 출력은 JSON 한 줄. 실패하면 {"ok":false,"error":...}.
 */
public final class ReservationQuery {
    private ReservationQuery() {
    }

    public static void main(String[] args) {
        JSONObject out = new JSONObject();
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(args[0], null, SQLiteDatabase.OPEN_READONLY);
            String mode = args[1];
            if ("probe".equals(mode)) {
                probe(db, out);
            } else if ("active".equals(mode)) {
                active(db, out);
            } else if ("status".equals(mode)) {
                status(db, Long.parseLong(args[2]), out);
            } else {
                throw new IllegalArgumentException("unknown mode " + mode);
            }
            out.put("ok", true).put("readonly", db.isReadOnly());
        } catch (Throwable t) {
            out = new JSONObject();
            try {
                out.put("ok", false).put("error", t.toString());
            } catch (Exception ignored) {
                System.out.println("{\"ok\":false}");
                return;
            }
        } finally {
            if (db != null) {
                db.close();
            }
        }
        System.out.println(out.toString());
    }

    private static void probe(SQLiteDatabase db, JSONObject out) throws Exception {
        JSONArray cols = new JSONArray();
        try (Cursor c = db.rawQuery("PRAGMA table_info(reservations)", null)) {
            while (c.moveToNext()) {
                cols.put(c.getString(c.getColumnIndexOrThrow("name")));
            }
        }
        long rows;
        try (Cursor c = db.rawQuery("SELECT count(*) FROM reservations", null)) {
            c.moveToFirst();
            rows = c.getLong(0);
        }
        out.put("columns", cols).put("rows", rows);
    }

    private static void active(SQLiteDatabase db, JSONObject out) throws Exception {
        JSONArray rows = new JSONArray();
        try (Cursor c = db.rawQuery("SELECT _id, hospital_id, date, time, status FROM reservations"
                + " WHERE status = ? ORDER BY _id", new String[]{"ACTIVE"})) {
            while (c.moveToNext()) {
                rows.put(new JSONObject().put("id", c.getLong(0)).put("hospital_id", c.getString(1))
                        .put("date", c.getString(2)).put("time", c.getString(3)).put("status", c.getString(4)));
            }
        }
        out.put("rows", rows);
    }

    private static void status(SQLiteDatabase db, long id, JSONObject out) throws Exception {
        try (Cursor c = db.rawQuery("SELECT status FROM reservations WHERE _id = ?",
                new String[]{String.valueOf(id)})) {
            out.put("id", id).put("status", c.moveToFirst() ? c.getString(0) : JSONObject.NULL);
        }
    }
}
