package com.example.hospitalbooking.lab;

import android.os.FileObserver;
import android.os.Handler;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * B 계측 입력 (인계 v3 4절). PC 가 앱 전용 폴더 files/lab/shadow_inbox/&lt;run_id&gt;/NNNNN.json 에 원자적으로(임시 파일 → mv)
 * 넣은 주과업 프레임을 FileObserver 로 알아채고, lab-io HandlerThread 에서 seq 순서대로 읽어 FrictionMeter 에 넣는다.
 *
 * UI 스레드에서 파일을 읽거나 규칙을 계산하지 않는다. 화면·알림·진동·포커스·접근성 안내를 바꾸지 않는다.
 * 같은 seq 를 두 번 세지 않고(중복), 빠진 seq 가 오기 전에는 뒤 프레임을 넣지 않는다(대기).
 * 다른 run_id 프레임과 형식 오류는 미발화가 아니라 계측 오류로 state.json 에 남긴다.
 * 프로세스가 다시 떠도 처리한 프레임(processed/)으로 상태를 다시 세운다.
 * 결과: files/lab/shadow/&lt;run_id&gt;/state.json (PC 의 shadow_bridge 가 런 뒤에 읽는다. 정식 판정 입력이 아니다).
 */
public final class ShadowTraceInbox {
    static final String INBOX = "shadow_inbox";
    static final String OUTBOX = "shadow";
    static final String STATE = "state.json";
    static final String STATE_SCHEMA = "shadow_state_v1";
    private static final String TAG = "lab-shadow";
    private static final int MAX_FRAME_BYTES = 256 * 1024;

    private static Watcher current;

    private ShadowTraceInbox() {
    }

    static synchronized void start(File labDir, String runId, String task, Handler io) {
        stop();
        current = new Watcher(labDir, runId, task, io);
        current.begin();
    }

    static synchronized void stop() {
        if (current != null) {
            current.end();
            current = null;
        }
    }

    /** seq 순서 관리 (순수). 이미 넣은 seq 는 중복, 빈 seq 가 있으면 그 뒤는 기다린다. */
    static final class Sequencer {
        private int last;
        private int duplicates;
        private Integer waitingFor;

        List<Integer> ready(Collection<Integer> available) {
            TreeSet<Integer> set = new TreeSet<>(available);
            for (Integer s : set) {
                if (s <= last) {
                    duplicates++;
                }
            }
            List<Integer> out = new ArrayList<>();
            int next = last + 1;
            while (set.contains(next)) {
                out.add(next);
                last = next;
                next++;
            }
            waitingFor = set.higher(last) != null ? last + 1 : null;
            return out;
        }

        int last() {
            return last;
        }

        int duplicates() {
            return duplicates;
        }

        Integer waitingFor() {
            return waitingFor;
        }

        void restore(int lastSeq) {
            last = lastSeq;
        }
    }

    private static final class Watcher {
        private final File inbox;
        private final File processed;
        private final File outDir;
        private final String runId;
        private final String task;
        private final Handler io;
        private final Sequencer sequencer = new Sequencer();
        private final FrictionMeter meter;
        private final List<String> errors = new ArrayList<>();
        private int foreign;
        private int frames;
        private FileObserver observer;

        Watcher(File labDir, String runId, String task, Handler io) {
            this.inbox = new File(new File(labDir, INBOX), runId);
            this.processed = new File(inbox, "processed");
            this.outDir = new File(new File(labDir, OUTBOX), runId);
            this.runId = runId;
            this.task = task;
            this.io = io;
            this.meter = new FrictionMeter(task);
        }

        @SuppressWarnings("deprecation")
        void begin() {
            if (!processed.isDirectory() && !processed.mkdirs()) {
                errors.add("받은편지함을 만들 수 없다");
            }
            observer = new FileObserver(inbox.getPath(), FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO) {
                @Override
                public void onEvent(int event, String path) {
                    if (path != null && path.endsWith(".json")) {
                        io.post(Watcher.this::drain);
                    }
                }
            };
            observer.startWatching();
            io.post(() -> {
                restore();
                drain();
            });
        }

        void end() {
            if (observer != null) {
                observer.stopWatching();
            }
        }

        /** 프로세스가 다시 떴을 때: 이미 처리한 프레임으로 계측 상태를 다시 세운다. */
        private void restore() {
            Map<Integer, File> done = frameFiles(processed);
            int last = 0;
            for (Map.Entry<Integer, File> e : done.entrySet()) {
                if (e.getKey() != last + 1) {
                    break;
                }
                consume(e.getKey(), e.getValue(), false);
                last = e.getKey();
            }
            sequencer.restore(last);
        }

        private void drain() {
            Map<Integer, File> incoming = frameFiles(inbox);
            List<Integer> ready = sequencer.ready(incoming.keySet());
            for (Map.Entry<Integer, File> e : incoming.entrySet()) {
                if (!ready.contains(e.getKey()) && e.getKey() <= sequencer.last()) {
                    if (!e.getValue().delete()) {                 // 중복: 두 번 세지 않는다
                        errors.add("중복 파일 정리 실패 seq " + e.getKey());
                    }
                }
            }
            for (Integer s : ready) {
                consume(s, incoming.get(s), true);
            }
            writeState();
        }

        private void consume(int seq, File f, boolean move) {
            String text = read(f);
            try {
                StepFrame frame = StepFrame.parse(text);
                if (!runId.equals(frame.runId) || frame.seq != seq) {
                    foreign++;
                    errors.add("다른 실행·번호의 프레임 seq " + seq + " (" + frame.runId + "#" + frame.seq + ")");
                } else {
                    meter.accept(frame);
                    frames++;
                }
            } catch (StepFrame.FormatException e) {
                errors.add("형식 오류 seq " + seq + ": " + e.getMessage());
            }
            if (move && !f.renameTo(new File(processed, f.getName()))) {
                errors.add("처리 표시 실패 seq " + seq);
            }
        }

        private static Map<Integer, File> frameFiles(File dir) {
            Map<Integer, File> out = new TreeMap<>();
            File[] list = dir.listFiles();
            if (list == null) {
                return out;
            }
            for (File f : list) {
                String name = f.getName();
                if (f.isFile() && name.matches("\\d{1,9}\\.json")) {
                    out.put(Integer.parseInt(name.substring(0, name.length() - 5)), f);
                }
            }
            return out;
        }

        private void writeState() {
            try {
                JSONObject signals = new JSONObject();
                FrictionMeter.Result r = meter.result();
                for (String name : FrictionMeter.SIGNALS) {
                    FrictionMeter.Signal s = r.signal(name);
                    signals.put(name, new JSONObject().put("applicable", s.applicable)
                            .put("fired", s.applicable ? s.fired : JSONObject.NULL)
                            .put("evidence_steps", new JSONArray(s.evidenceSteps)).put("pending", s.pending));
                }
                JSONObject state = new JSONObject().put("schema", STATE_SCHEMA).put("run_id", runId).put("task", task)
                        .put("last_seq", sequencer.last()).put("frames", frames)
                        .put("duplicates", sequencer.duplicates()).put("foreign", foreign)
                        .put("waiting_for", sequencer.waitingFor() == null ? JSONObject.NULL : sequencer.waitingFor())
                        .put("errors", new JSONArray(errors)).put("signals", signals)
                        .put("updated_at_ms", System.currentTimeMillis());
                writeAtomic(new File(outDir, STATE), state.toString());
            } catch (JSONException | IOException e) {
                Log.w(TAG, "state.json 쓰기 실패", e);
            }
        }

        private static String read(File f) {
            if (f == null || !f.isFile() || f.length() > MAX_FRAME_BYTES) {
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

        private static void writeAtomic(File target, String content) throws IOException {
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
    }
}
