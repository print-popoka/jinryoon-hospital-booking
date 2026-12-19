package com.example.hospitalbooking.lab;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * B 계측 입력 한 스텝 (인계 v3 4절). PC 가 주과업 trace 레코드에서 판정 허용 필드(03 2.3)와 세션 경계만 옮긴 것이다.
 * 모르는 필드(정답 마스크·selected_text·thought 등)는 읽지 않는다. 형식이 맞지 않으면 FormatException 이며
 * 받는 쪽은 이것을 정상 미발화가 아니라 계측 오류로 센다. 불변.
 */
public final class StepFrame {
    public static final String SCHEMA = "shadow_frame_v1";

    /** 형식 오류: 미발화가 아니라 계측 오류. */
    public static final class FormatException extends Exception {
        FormatException(String message) {
            super(message);
        }
    }

    /** 후보 하나 (id·enabled 만). */
    public static final class Candidate {
        public final String id;
        public final Boolean enabled;

        Candidate(String id, Boolean enabled) {
            this.id = id;
            this.enabled = enabled;
        }
    }

    public final String runId;
    public final int seq;
    public final String task;
    public final int step;
    public final String screen;
    public final Integer action;
    public final String source;
    public final boolean policyDone;
    public final List<String> selected;
    public final List<Candidate> candidates;

    private StepFrame(String runId, int seq, String task, int step, String screen, Integer action, String source,
                      boolean policyDone, List<String> selected, List<Candidate> candidates) {
        this.runId = runId;
        this.seq = seq;
        this.task = task;
        this.step = step;
        this.screen = screen;
        this.action = action;
        this.source = source;
        this.policyDone = policyDone;
        this.selected = Collections.unmodifiableList(selected);
        this.candidates = Collections.unmodifiableList(candidates);
    }

    /** 고른 후보. 행동이 없거나 범위 밖이면 null (Python detection._chosen 과 같다). */
    public Candidate chosen() {
        return action != null && action >= 0 && action < candidates.size() ? candidates.get(action) : null;
    }

    public static StepFrame parse(String json) throws FormatException {
        JSONObject o;
        try {
            Object v = json == null ? null : new JSONTokener(json).nextValue();
            if (!(v instanceof JSONObject)) {
                throw new FormatException("JSON 객체가 아니다");
            }
            o = (JSONObject) v;
        } catch (JSONException e) {
            throw new FormatException("JSON 해석 실패: " + e.getMessage());
        }
        if (!SCHEMA.equals(o.opt("schema"))) {
            throw new FormatException("schema 가 " + SCHEMA + " 가 아니다");
        }
        if (!"main".equals(o.opt("phase"))) {
            throw new FormatException("주과업(phase=main) 프레임만 받는다");
        }
        return new StepFrame(str(o, "run_id", false), num(o, "seq", false), str(o, "task", false),
                num(o, "step", false), str(o, "screen", false), optNum(o, "action"), str(o, "source", true),
                bool(o, "policy_done"), strings(o.opt("selected")), candidates(o.opt("candidates")));
    }

    private static String str(JSONObject o, String key, boolean nullable) throws FormatException {
        Object v = o.opt(key);
        if ((v == null || v == JSONObject.NULL) && nullable) {
            return null;
        }
        if (!(v instanceof String) || ((String) v).isEmpty()) {
            throw new FormatException(key + " 가 문자열이 아니다");
        }
        return (String) v;
    }

    private static int num(JSONObject o, String key, boolean allowZero) throws FormatException {
        Object v = o.opt(key);
        if (!(v instanceof Integer) || (!allowZero && (Integer) v < 0)) {
            throw new FormatException(key + " 가 정수가 아니다");
        }
        return (Integer) v;
    }

    private static Integer optNum(JSONObject o, String key) throws FormatException {
        Object v = o.opt(key);
        if (v == null || v == JSONObject.NULL) {
            return null;
        }
        if (!(v instanceof Integer)) {
            throw new FormatException(key + " 가 정수·null 이 아니다");
        }
        return (Integer) v;
    }

    private static boolean bool(JSONObject o, String key) throws FormatException {
        Object v = o.opt(key);
        if (!(v instanceof Boolean)) {
            throw new FormatException(key + " 가 boolean 이 아니다");
        }
        return (Boolean) v;
    }

    private static List<String> strings(Object v) throws FormatException {
        if (!(v instanceof JSONArray)) {
            throw new FormatException("selected 가 배열이 아니다");
        }
        JSONArray a = (JSONArray) v;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            Object x = a.opt(i);
            if (!(x instanceof String)) {
                throw new FormatException("selected 항목이 문자열이 아니다");
            }
            out.add((String) x);
        }
        return out;
    }

    private static List<Candidate> candidates(Object v) throws FormatException {
        if (!(v instanceof JSONArray)) {
            throw new FormatException("candidates 가 배열이 아니다");
        }
        JSONArray a = (JSONArray) v;
        List<Candidate> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            Object x = a.opt(i);
            if (!(x instanceof JSONObject)) {
                throw new FormatException("후보가 객체가 아니다");
            }
            JSONObject c = (JSONObject) x;
            Object id = c.opt("id");
            Object en = c.opt("enabled");
            out.add(new Candidate(id instanceof String ? (String) id : null, en instanceof Boolean ? (Boolean) en : null));
        }
        return out;
    }
}
