package com.example.hospitalbooking.lab;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 근거 타임라인 (인계 v3 5절)의 자료 쪽. 끝난 런의 리뷰 자료(PC 가 보낸 lab_review_v1)와
 * 앱이 스스로 계산한 B 상태(shadow_state_v1)를 읽어 화면에 넘긴다. 파일은 읽기만 한다.
 *
 * 신호 상태는 데이터 없음·계측 오류·해당 없음·판정 대기·발화·미발화·판정 불가로 나눈다.
 * 전송 누락·다른 실행의 프레임·형식 오류는 정상 미발화가 아니라 계측 오류다.
 * 신호 수를 결함 개수나 재현율로 바꾸어 부르지 않는다.
 */
public final class ReviewRepository {
    public static final String SCHEMA = "lab_review_v1";
    static final String STATE_SCHEMA = "shadow_state_v1";
    static final String REVIEW_DIR = "review";
    static final String REVIEW_FILE = "review.json";
    static final String SHADOW_DIR = "shadow";
    static final String STATE_FILE = "state.json";
    static final int REVIEW_MAX_BYTES = 256 * 1024;
    static final int STATE_MAX_BYTES = 256 * 1024;
    private static final int DEFECT_COUNT = 9;

    public static final String NO_DATA = "데이터 없음";
    public static final String METER_ERROR = "계측 오류";
    public static final String NOT_APPLICABLE = "해당 없음";
    public static final String PENDING = "판정 대기";
    public static final String FIRED = "발화";
    public static final String NOT_FIRED = "미발화";
    public static final String UNDECIDABLE = "판정 불가";

    private ReviewRepository() {
    }

    /** 리뷰 한 스텝. phase 는 main(주과업) 또는 post(완료 뒤 관찰). */
    public static final class Step {
        public final int step;
        public final String phase;
        public final String screen;
        public final String chosenId;
        public final String actionLabel;

        Step(int step, String phase, String screen, String chosenId, String actionLabel) {
            this.step = step;
            this.phase = phase;
            this.screen = screen;
            this.chosenId = chosenId;
            this.actionLabel = actionLabel;
        }

        public boolean isMain() {
            return "main".equals(phase);
        }
    }

    /** 끝난 런 하나의 리뷰 자료. 불변. */
    public static final class Review {
        public final String runId;
        public final String purpose;
        public final String mode;
        public final String group;
        public final String task;
        public final String result;
        public final Integer completionStep;
        public final String configHash;
        public final List<Step> steps;
        private final boolean[] answerMask;

        Review(String runId, String purpose, String mode, String group, String task, String result,
               Integer completionStep, boolean[] answerMask, String configHash, List<Step> steps) {
            this.runId = runId;
            this.purpose = purpose;
            this.mode = mode;
            this.group = group;
            this.task = task;
            this.result = result;
            this.completionStep = completionStep;
            this.answerMask = answerMask.clone();
            this.configHash = configHash;
            this.steps = Collections.unmodifiableList(new ArrayList<>(steps));
        }

        /** 그 런의 실제 결함 설정 (정답표). */
        public boolean[] answerMask() {
            return answerMask.clone();
        }

        public int mainStepCount() {
            int n = 0;
            for (Step s : steps) {
                if (s.isMain()) {
                    n++;
                }
            }
            return n;
        }
    }

    /** 신호 하나의 표시값. evidence 는 근거 스텝 번호(주과업 step). */
    public static final class SignalView {
        public final String name;
        public final String status;
        public final List<Integer> evidence;
        public final String detail;

        SignalView(String name, String status, List<Integer> evidence, String detail) {
            this.name = name;
            this.status = status;
            this.evidence = Collections.unmodifiableList(new ArrayList<>(evidence));
            this.detail = detail;
        }
    }

    // ---------------- 해석 ----------------

    public static String modeLabel(String purpose) {
        if ("demo".equals(purpose)) {
            return "시연 기록";
        }
        if ("research".equals(purpose)) {
            return "연구 기록";
        }
        if ("validation".equals(purpose)) {
            return "검증 기록";
        }
        throw new IllegalArgumentException("미지 목적: " + purpose);
    }

    /** 리뷰 자료를 검사해 읽는다. 스키마·실행 ID·정답표(9개)·설정 지문이 맞지 않으면 거절한다. */
    public static Review parseReview(String json, String expectedRunId) {
        JSONObject o = ResearchSessionController.parseObject(json);
        if (o == null) {
            throw new IllegalArgumentException("리뷰 자료가 JSON 객체가 아니다");
        }
        try {
            if (!SCHEMA.equals(o.optString("schema"))) {
                throw new IllegalArgumentException("스키마가 다르다: " + o.optString("schema"));
            }
            String runId = o.getString("run_id");
            if (!runId.equals(expectedRunId)) {
                throw new IllegalArgumentException("실행 ID 가 다르다: " + runId + " ≠ " + expectedRunId);
            }
            String purpose = o.getString("purpose");
            modeLabel(purpose);
            boolean[] mask = parseMask(o.getJSONArray("answer_mask"));
            String hash = o.getString("config_hash");
            if (!hash.equals(ResearchSessionController.configHash(mask))) {
                throw new IllegalArgumentException("설정 지문이 정답표와 맞지 않는다");
            }
            Integer completion = o.isNull("completion_step") ? null : o.getInt("completion_step");
            return new Review(runId, purpose, o.getString("mode"), o.getString("group"), o.getString("task"),
                    o.getString("result"), completion, mask, hash, parseSteps(o.getJSONArray("steps")));
        } catch (JSONException e) {
            throw new IllegalArgumentException("리뷰 자료 필드 오류: " + e.getMessage(), e);
        }
    }

    private static boolean[] parseMask(JSONArray a) throws JSONException {
        if (a.length() != DEFECT_COUNT) {
            throw new IllegalArgumentException("정답표는 9개여야 한다: " + a.length());
        }
        boolean[] m = new boolean[DEFECT_COUNT];
        for (int i = 0; i < DEFECT_COUNT; i++) {
            Object v = a.get(i);
            if (!(v instanceof Boolean)) {
                throw new IllegalArgumentException("정답표 값이 참/거짓이 아니다: " + v);
            }
            m[i] = (Boolean) v;
        }
        return m;
    }

    private static List<Step> parseSteps(JSONArray a) throws JSONException {
        List<Step> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject s = a.getJSONObject(i);
            String phase = s.getString("phase");
            if (!"main".equals(phase) && !"post".equals(phase)) {
                throw new IllegalArgumentException("미지 단계: " + phase);
            }
            out.add(new Step(s.getInt("step"), phase, s.getString("screen"),
                    s.isNull("chosen_id") ? null : s.optString("chosen_id", null), s.optString("action_label", "")));
        }
        return out;
    }

    /** 세 신호의 표시값. stateJson 은 앱이 계산한 state.json (없으면 null). */
    public static List<SignalView> signals(String stateJson, Review review) {
        List<SignalView> out = new ArrayList<>();
        int main = review.mainStepCount();
        if (main == 0) {
            for (String name : FrictionMeter.SIGNALS) {
                out.add(new SignalView(name, UNDECIDABLE, Collections.<Integer>emptyList(), "주과업 스텝 없음"));
            }
            return out;
        }
        if (stateJson == null) {
            for (String name : FrictionMeter.SIGNALS) {
                out.add(new SignalView(name, NO_DATA, Collections.<Integer>emptyList(), "B 상태 파일 없음"));
            }
            return out;
        }
        JSONObject state = ResearchSessionController.parseObject(stateJson);
        String problem = meterProblem(state, review, main);
        for (String name : FrictionMeter.SIGNALS) {
            out.add(problem != null ? new SignalView(name, METER_ERROR, Collections.<Integer>emptyList(), problem)
                    : signalFrom(name, state.optJSONObject("signals")));
        }
        return out;
    }

    /** 계측이 믿을 만한지. 문제가 있으면 그 이유, 없으면 null. */
    static String meterProblem(JSONObject state, Review review, int mainSteps) {
        if (state == null || !STATE_SCHEMA.equals(state.optString("schema"))) {
            return "B 상태 형식 오류";
        }
        if (!review.runId.equals(state.optString("run_id"))) {
            return "다른 실행의 B 상태: " + state.optString("run_id");
        }
        JSONArray errors = state.optJSONArray("errors");
        if (errors == null || errors.length() > 0) {
            return errors == null ? "오류 목록 없음" : "수신 오류 " + errors.length() + "건: " + errors.optString(0);
        }
        if (state.optInt("foreign", 0) > 0) {
            return "다른 실행·번호의 프레임 " + state.optInt("foreign");
        }
        if (!state.isNull("waiting_for")) {
            return "빠진 프레임 seq " + state.opt("waiting_for");
        }
        if (state.optInt("last_seq", -1) != mainSteps) {
            return "받은 프레임 " + state.optInt("last_seq", -1) + " / 주과업 스텝 " + mainSteps;
        }
        if (state.optJSONObject("signals") == null) {
            return "신호 없음";
        }
        return null;
    }

    private static SignalView signalFrom(String name, JSONObject signals) {
        JSONObject s = signals.optJSONObject(name);
        if (s == null) {
            return new SignalView(name, METER_ERROR, Collections.<Integer>emptyList(), "신호 항목 없음");
        }
        List<Integer> evidence = new ArrayList<>();
        JSONArray ev = s.optJSONArray("evidence_steps");
        for (int i = 0; ev != null && i < ev.length(); i++) {
            evidence.add(ev.optInt(i));
        }
        if (!s.optBoolean("applicable", false)) {
            return new SignalView(name, NOT_APPLICABLE, Collections.<Integer>emptyList(), "이 과업에서 보지 않는 신호");
        }
        if (s.optBoolean("pending", false)) {
            return new SignalView(name, PENDING, evidence, "다음 스텝이 와야 판정");
        }
        Object fired = s.opt("fired");
        if (!(fired instanceof Boolean)) {
            return new SignalView(name, METER_ERROR, Collections.<Integer>emptyList(), "발화값 없음");
        }
        return new SignalView(name, (Boolean) fired ? FIRED : NOT_FIRED, evidence, "");
    }

    // ---------------- 파일 ----------------

    /** 리뷰 자료가 있는 실행 ID 목록 (이름순, 최근 것이 뒤). */
    public static List<String> runIds(File labDir) {
        File[] dirs = new File(labDir, REVIEW_DIR).listFiles();
        List<String> out = new ArrayList<>();
        if (dirs == null) {
            return out;
        }
        for (File d : dirs) {
            if (d.isDirectory() && new File(d, REVIEW_FILE).isFile()) {
                out.add(d.getName());
            }
        }
        Collections.sort(out);
        return out;
    }

    /** 한 실행의 리뷰 자료. 크기·형식이 맞지 않으면 IllegalArgumentException, 읽기 실패는 IOException. */
    public static Review loadReview(File labDir, String runId) throws IOException {
        String text = readLimited(new File(new File(new File(labDir, REVIEW_DIR), runId), REVIEW_FILE), REVIEW_MAX_BYTES);
        if (text == null) {
            throw new IOException("리뷰 자료가 없다: " + runId);
        }
        return parseReview(text, runId);
    }

    /** 앱이 계산한 B 상태 원문. 없으면 null. */
    public static String loadState(File labDir, String runId) throws IOException {
        return readLimited(new File(new File(new File(labDir, SHADOW_DIR), runId), STATE_FILE), STATE_MAX_BYTES);
    }

    static String readLimited(File f, int maxBytes) throws IOException {
        if (!f.isFile()) {
            return null;
        }
        if (f.length() > maxBytes) {
            throw new IOException(f.getName() + " 가 " + maxBytes + " 바이트를 넘는다");
        }
        byte[] buf = new byte[(int) f.length()];
        try (InputStream in = new FileInputStream(f)) {
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) {
                    break;
                }
                off += n;
            }
            return new String(Arrays.copyOf(buf, off), StandardCharsets.UTF_8);
        }
    }
}
