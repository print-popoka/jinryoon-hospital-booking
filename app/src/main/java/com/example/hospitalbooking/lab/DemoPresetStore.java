package com.example.hospitalbooking.lab;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * 시연 전용 결함 조합 저장 (인계 v3 1절: DEMO 설정은 아홉 개 자유 조합, 0/9 프리셋, 저장 가능).
 *
 * files/lab/demo_config.json 하나에 확정 스냅숏(confirmed)과 저장한 조합(presets)을 둔다.
 * 연구 모드는 이 파일을 읽지 않는다(ResearchSessionController.resolve). 확정할 때마다 새 실행 ID 와 설정 지문을 만든다.
 */
public final class DemoPresetStore {
    public static final String FILE = "demo_config.json";
    public static final String SCHEMA = "lab_demo_v1";

    private DemoPresetStore() {
    }

    /** 확정된 시연 설정. 불변. */
    public static final class Confirmed {
        public final String runId;
        public final String configHash;
        public final String appliedAt;
        private final boolean[] mask;

        Confirmed(String runId, boolean[] mask, String appliedAt) {
            this.runId = runId;
            this.mask = mask.clone();
            this.configHash = ResearchSessionController.configHash(mask);
            this.appliedAt = appliedAt;
        }

        public boolean[] mask() {
            return mask.clone();
        }
    }

    /** 확정 스냅숏만 담은 문서 (프리셋 없음). 시험과 확정 저장이 같은 형식을 쓴다. */
    public static JSONObject confirmedJson(boolean[] mask, String runId, String appliedAt) throws JSONException {
        return new JSONObject().put("schema", SCHEMA)
                .put("confirmed", new JSONObject().put("run_id", runId).put("mask", ResearchSessionController.toJson(mask))
                        .put("config_hash", ResearchSessionController.configHash(mask)).put("applied_at", appliedAt))
                .put("presets", new JSONObject());
    }

    /** 스키마·아홉 개 boolean·지문 일치를 모두 통과해야 확정으로 본다. 아니면 null (적용하지 않는다). */
    static Confirmed parseConfirmed(String json) {
        JSONObject root = ResearchSessionController.parseObject(json);
        if (root == null || !SCHEMA.equals(root.optString("schema"))) {
            return null;
        }
        JSONObject c = root.optJSONObject("confirmed");
        if (c == null) {
            return null;
        }
        boolean[] mask = parseMask(c.optJSONArray("mask"));
        String runId = c.optString("run_id", "");
        if (mask == null || runId.isEmpty()
                || !ResearchSessionController.configHash(mask).equals(c.optString("config_hash"))) {
            return null;
        }
        return new Confirmed(runId, mask, c.optString("applied_at", ""));
    }

    static boolean[] parseMask(JSONArray a) {
        if (a == null || a.length() != 9) {
            return null;
        }
        boolean[] m = new boolean[9];
        for (int i = 0; i < 9; i++) {
            Object v = a.opt(i);
            if (!(v instanceof Boolean)) {
                return null;
            }
            m[i] = (Boolean) v;
        }
        return m;
    }

    /** 새 실행 ID 로 확정한다. 저장된 프리셋은 그대로 둔다. */
    static Confirmed confirm(File labDir, boolean[] mask) throws IOException {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        Date now = new Date();
        String runId = "demo-" + f.format(now);
        String appliedAt = now.getTime() + "";
        try {
            JSONObject root = load(labDir);
            JSONObject fresh = confirmedJson(mask, runId, appliedAt);
            fresh.put("presets", root.optJSONObject("presets") != null ? root.optJSONObject("presets") : new JSONObject());
            ResearchSessionController.writeAtomic(new File(labDir, FILE), fresh.toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
        return new Confirmed(runId, mask, appliedAt);
    }

    /** 이름 붙인 조합 저장. 확정과 별개다 (적용은 confirm). */
    static void savePreset(File labDir, String name, boolean[] mask) throws IOException {
        try {
            JSONObject root = load(labDir);
            JSONObject presets = root.optJSONObject("presets");
            if (presets == null) {
                presets = new JSONObject();
                root.put("presets", presets);
            }
            presets.put(name, ResearchSessionController.toJson(mask));
            root.put("schema", SCHEMA);
            ResearchSessionController.writeAtomic(new File(labDir, FILE), root.toString());
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** 기본 프리셋(0/9, 9/9) + 저장한 조합. 형식이 맞지 않는 항목은 빼고 보여 준다. */
    static Map<String, boolean[]> presets(File labDir) {
        Map<String, boolean[]> out = new LinkedHashMap<>();
        out.put("0/9 (결함 없음)", ResearchSessionController.filled(false));
        out.put("9/9 (결함 전부)", ResearchSessionController.filled(true));
        JSONObject p = load(labDir).optJSONObject("presets");
        if (p != null) {
            List<String> names = new ArrayList<>();
            for (Iterator<String> it = p.keys(); it.hasNext(); ) {
                names.add(it.next());
            }
            for (String name : names) {
                boolean[] m = parseMask(p.optJSONArray(name));
                if (m != null) {
                    out.put(name, m);
                }
            }
        }
        return out;
    }

    static Confirmed current(File labDir) {
        return parseConfirmed(ResearchSessionController.readSmall(new File(labDir, FILE)));
    }

    private static JSONObject load(File labDir) {
        JSONObject root = ResearchSessionController.parseObject(ResearchSessionController.readSmall(new File(labDir, FILE)));
        return root != null ? root : new JSONObject();
    }
}
