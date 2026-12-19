package com.example.hospitalbooking.lab;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;

import androidx.annotation.VisibleForTesting;

import com.example.hospitalbooking.BuildConfig;
import com.example.hospitalbooking.DefectFlags;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.function.Supplier;

/**
 * 세션 모드와 결함 설정 (인계 v3 1절, 부기 2 8·9항). 프로세스마다 첫 화면 전에 한 번 정하고 실행 중에는 바꾸지 않는다.
 *
 * PC 준비 단계가 앱 전용 파일 files/lab/session.json 을 run-as 로 쓴다. 새 서버·exported 컴포넌트는 없다.
 * 파일이 없거나 손상되면 연구 모드다. 연구 모드의 아홉 값은 BuildConfig.DEFECTS_ON 뿐이며 저장된 시연 조합을 읽지 않는다.
 * 시연 모드는 lab 패널에서 확정한 스냅숏(DemoPresetStore)을 쓰고, 실행 중(phase=running)에는 입구를 닫는다.
 * 확정 결과(실제 아홉 값)는 files/lab/resolved.json 에 남겨 PC 가 첫 정책 호출 전에 대조한다.
 */
public final class ResearchSessionController {

    public enum Mode { RESEARCH, DEMO }

    public static final String SESSION_SCHEMA = "lab_session_v1";
    public static final String RESOLVED_SCHEMA = "lab_resolved_v1";
    static final String DIR = "lab";
    static final String SESSION_FILE = "session.json";
    static final String RESOLVED_FILE = "resolved.json";
    private static final int MAX_FILE_BYTES = 64 * 1024;
    private static final String[] PHASES = {"setup", "running", "finished"};
    private static final String[] DEFECTS = {"D1", "D2", "D3", "D4", "D5", "D6", "D7", "D8", "D9"};

    private static volatile ResearchSessionController instance;

    private final File labDir;
    private volatile Resolution resolution;
    private final Handler io;

    /** 한 프로세스의 확정 결과. 불변. */
    public static final class Resolution {
        public final Mode mode;
        public final String phase;
        public final String runId;
        public final String task;
        final boolean[] mask;
        public final String configHash;
        public final String note;

        Resolution(Mode mode, String phase, String runId, String task, boolean[] mask, String note) {
            this.mode = mode;
            this.phase = phase;
            this.runId = runId;
            this.task = task;
            this.mask = mask.clone();
            this.configHash = configHash(mask);
            this.note = note;
        }

        public boolean[] mask() {
            return mask.clone();
        }

        /** 연구자 입구: 시연 설정·종료 후 상태에서만. 연구 모드와 시연 실행 중에는 닫힌다. */
        public boolean entranceAllowed() {
            return mode == Mode.DEMO && !"running".equals(phase);
        }

        /** B 계측을 받을 실행이 있는가 (실행 ID 가 있는 running). */
        public boolean measuring() {
            return runId != null && "running".equals(phase);
        }
    }

    private ResearchSessionController(File labDir, Resolution resolution, Handler io) {
        this.labDir = labDir;
        this.resolution = resolution;
        this.io = io;
    }

    private static Handler newIoHandler() {
        HandlerThread t = new HandlerThread("lab-io", Process.THREAD_PRIORITY_BACKGROUND);
        t.start();
        return new Handler(t.getLooper());
    }

    /** Application.onCreate 에서 한 번. 첫 Activity 보다 먼저 결함 값을 정한다 (작은 파일 하나를 읽는다). */
    public static synchronized void init(Context context) {
        if (instance == null) {
            instance = create(context.getApplicationContext());
        }
    }

    /** 계측 시험 전용: 세션 파일을 바꾼 뒤 다시 정한다. 운영 경로는 init 하나다. */
    @VisibleForTesting
    public static synchronized ResearchSessionController reinitForTest(Context context) {
        ShadowTraceInbox.stop();
        instance = create(context.getApplicationContext());
        return instance;
    }

    private static ResearchSessionController create(Context app) {
        File dir = new File(app.getFilesDir(), DIR);
        Resolution r = resolveLazy(BuildConfig.DEFECTS_ON, readSmall(new File(dir, SESSION_FILE)),
                () -> readSmall(new File(dir, DemoPresetStore.FILE)));
        DefectFlags.applySession(r.mask);
        ResearchSessionController c = new ResearchSessionController(dir, r, newIoHandler());
        c.writeResolved();
        if (r.measuring()) {
            ShadowTraceInbox.start(dir, r.runId, r.task, c.io);
        }
        return c;
    }

    /** init 전(단위 시험 등)에는 연구 모드 기본값. 파일을 읽지 않는다. */
    public static ResearchSessionController get() {
        ResearchSessionController c = instance;
        return c != null ? c : new ResearchSessionController(null,
                new Resolution(Mode.RESEARCH, "setup", null, null, filled(BuildConfig.DEFECTS_ON), "초기화 전 기본값"),
                null);
    }

    public Resolution resolution() {
        return resolution;
    }

    public File labDir() {
        return labDir;
    }

    // ---------------- 확정 규칙 (순수) ----------------

    static Resolution resolve(boolean build, String sessionJson, String demoJson) {
        return resolveLazy(build, sessionJson, () -> demoJson);
    }

    /** demo 는 시연 모드일 때만 불린다. 연구 모드에서는 저장된 시연 조합을 읽는 일 자체가 없다. */
    static Resolution resolveLazy(boolean build, String sessionJson, Supplier<String> demo) {
        boolean[] buildMask = filled(build);
        JSONObject s = parseObject(sessionJson);
        if (s == null || !SESSION_SCHEMA.equals(s.optString("schema"))) {
            return new Resolution(Mode.RESEARCH, "setup", null, null, buildMask, "세션 없음·손상 → 연구 모드");
        }
        String phase = s.optString("phase");
        String runId = s.isNull("run_id") ? null : s.optString("run_id", null);
        String task = s.isNull("task") ? null : s.optString("task", null);
        if (!Arrays.asList(PHASES).contains(phase)) {
            return new Resolution(Mode.RESEARCH, "setup", null, null, buildMask, "단계 미지 → 연구 모드");
        }
        String mode = s.optString("mode");
        if ("RESEARCH".equals(mode)) {
            return new Resolution(Mode.RESEARCH, phase, runId, task, buildMask, "연구: BuildConfig.DEFECTS_ON");
        }
        if (!"DEMO".equals(mode)) {
            return new Resolution(Mode.RESEARCH, "setup", null, null, buildMask, "모드 미지 → 연구 모드");
        }
        DemoPresetStore.Confirmed c = DemoPresetStore.parseConfirmed(demo.get());
        if ("running".equals(phase)) {
            boolean match = c != null && c.runId.equals(runId);
            return new Resolution(Mode.DEMO, phase, runId, task, match ? c.mask() : buildMask,
                    match ? "시연 실행: 확정 스냅숏" : "시연 실행 ID 와 확정 스냅숏 불일치 → 빌드 기본값 (PC 가 중지)");
        }
        return new Resolution(Mode.DEMO, phase, runId, task, c != null ? c.mask() : buildMask,
                c != null ? "시연: 확정 스냅숏 " + c.runId : "시연: 확정 스냅숏 없음 → 빌드 기본값");
    }

    /** Python harness.research_session.config_hash 와 같은 값: sha256("D1=0,D2=1,…"). */
    public static String configHash(boolean[] mask) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DEFECTS.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(DEFECTS[i]).append('=').append(mask[i] ? 1 : 0);
        }
        return sha256Hex(sb.toString());
    }

    static boolean[] filled(boolean v) {
        boolean[] m = new boolean[DEFECTS.length];
        Arrays.fill(m, v);
        return m;
    }

    // ---------------- 시연 적용 (패널에서만) ----------------

    /** 시연 설정 단계에서만. 새 실행 ID 와 설정 지문을 만들고 결함 값을 바꾼다. 과업 중에는 거절한다. */
    public synchronized DemoPresetStore.Confirmed applyDemo(boolean[] mask) throws IOException {
        Resolution r = resolution;
        if (r.mode != Mode.DEMO || !r.entranceAllowed()) {
            throw new IllegalStateException("시연 설정 단계가 아니다: " + r.mode + "/" + r.phase);
        }
        DemoPresetStore.Confirmed c = DemoPresetStore.confirm(labDir, mask);
        DefectFlags.applySession(c.mask());
        resolution = new Resolution(Mode.DEMO, "setup", c.runId, null, c.mask(), "시연: 새로 확정 " + c.runId);
        writeResolved();
        return c;
    }

    // ---------------- 기록 ----------------

    /** 실제 적용된 아홉 값을 백그라운드에서 원자적으로 쓴다 (PC 대조용). */
    private void writeResolved() {
        final Resolution r = resolution;
        final boolean[] actual = DefectFlags.snapshot();
        final long pid = Process.myPid();
        io.post(() -> {
            try {
                JSONObject o = new JSONObject().put("schema", RESOLVED_SCHEMA).put("mode", r.mode.name())
                        .put("phase", r.phase).put("run_id", r.runId == null ? JSONObject.NULL : r.runId)
                        .put("task", r.task == null ? JSONObject.NULL : r.task)
                        .put("flags", toJson(actual)).put("config_hash", configHash(actual))
                        .put("build_defects_on", BuildConfig.DEFECTS_ON).put("flavor", BuildConfig.FLAVOR)
                        .put("pid", pid).put("resolved_at_ms", System.currentTimeMillis()).put("note", r.note);
                writeAtomic(new File(labDir, RESOLVED_FILE), o.toString());
            } catch (JSONException | IOException e) {
                android.util.Log.w("lab", "resolved.json 쓰기 실패", e);
            }
        });
    }

    static JSONArray toJson(boolean[] mask) {
        JSONArray a = new JSONArray();
        for (boolean b : mask) {
            a.put(b);
        }
        return a;
    }

    static void writeAtomic(File target, String content) throws IOException {
        File dir = target.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("폴더를 만들 수 없다: " + dir);
        }
        File tmp = new File(dir, target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp, false)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(target)) {
            throw new IOException("이름 바꾸기 실패: " + target);
        }
    }

    static String readSmall(File f) {
        if (f == null || !f.isFile() || f.length() > MAX_FILE_BYTES) {
            return null;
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
            return new String(buf, 0, off, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    static JSONObject parseObject(String json) {
        if (json == null) {
            return null;
        }
        try {
            Object v = new org.json.JSONTokener(json).nextValue();
            return v instanceof JSONObject ? (JSONObject) v : null;
        } catch (JSONException e) {
            return null;
        }
    }

    static String sha256Hex(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
