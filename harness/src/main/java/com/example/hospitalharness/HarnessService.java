package com.example.hospitalharness;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 접근성 서비스 하네스 (기획서 3절). 앱 밖에서 접근성 노드 트리를 읽어 행동 후보를 만들고 행동을 주입한다.
 *
 * 노드 트리는 행동 후보를 만드는 데만 쓴다. 모델에게 주는 것은 호스트가 찍는 스크린샷과 행동 목록이다.
 *
 * 명령은 브로드캐스트 하나로 받는다.
 *   am broadcast -p com.example.hospitalharness -a com.example.hospitalharness.CMD
 *      --ei seq N --es op DUMP|CLICK|SCROLL|SWIPE|TEXT|BACK [--ei index I] [--es dir down|up|left|right] [--es text T]
 * 응답은 files/result.json (seq 로 대조), 창 이벤트는 files/events.log 에 남는다.
 *
 * 화면 식별은 액티비티 클래스명(사전고정 01 1.1). 대화상자는 "액티비티명/대화상자식별자".
 * 시스템 뒤로가기는 행동 후보에 넣되 source=os (사전고정 01 2.1).
 */
public class HarnessService extends AccessibilityService {
    private static final String TAG = "Harness";
    static final String ACTION_CMD = "com.example.hospitalharness.CMD";
    static final String TARGET_PACKAGE = "com.example.hospitalbooking";
    static final String OS_BACK_ID = "os:back";

    /** 트리가 잠잠해졌다고 볼 무이벤트 구간과 최대 대기 (위험 목록 1: 타이밍). */
    private static final long QUIET_MS = 300;
    private static final long SETTLE_MAX_MS = 2500;

    /** 대화상자 루트 id → 대화상자 식별자. 앱 레이아웃과 함께 관리한다. */
    private static final Map<String, String> DIALOG_ROOTS = new HashMap<>();
    /** 액티비티 루트 id → 액티비티명. 이벤트를 놓쳤을 때의 보조 식별. */
    private static final Map<String, String> ACTIVITY_ROOTS = new HashMap<>();

    static {
        DIALOG_ROOTS.put("cancel_dialog_root", "CancelConfirmDialog");
        ACTIVITY_ROOTS.put("home_root", "HomeActivity");
        ACTIVITY_ROOTS.put("hospital_root", "HospitalListActivity");
        ACTIVITY_ROOTS.put("date_root", "DateSelectActivity");
        ACTIVITY_ROOTS.put("time_root", "TimeSelectActivity");
        ACTIVITY_ROOTS.put("symptom_root", "SymptomInputActivity");
        ACTIVITY_ROOTS.put("confirm_root", "ConfirmActivity");
        ACTIVITY_ROOTS.put("my_root", "MyReservationsActivity");
        ACTIVITY_ROOTS.put("detail_root", "ReservationDetailActivity");
        // R2: root fallback mapping only. Candidate extraction and selected identity are unchanged.
        ACTIVITY_ROOTS.put("hospital_detail_root", "HospitalDetailActivity");
        ACTIVITY_ROOTS.put("doctor_profile_root", "DoctorProfileActivity");
        ACTIVITY_ROOTS.put("visit_item_root", "VisitItemActivity");
        ACTIVITY_ROOTS.put("patient_root", "PatientSelectActivity");
        ACTIVITY_ROOTS.put("booking_complete_root", "BookingCompleteActivity");
        ACTIVITY_ROOTS.put("search_root", "SearchActivity");
        ACTIVITY_ROOTS.put("visit_history_root", "VisitHistoryActivity");
        ACTIVITY_ROOTS.put("mypage_root", "MyPageActivity");
        ACTIVITY_ROOTS.put("login_root", "LoginActivity");
        ACTIVITY_ROOTS.put("terms_root", "TermsActivity");
        ACTIVITY_ROOTS.put("signup_root", "SignupActivity");
        ACTIVITY_ROOTS.put("phone_verify_root", "PhoneVerificationActivity");
        ACTIVITY_ROOTS.put("signup_complete_root", "SignupCompleteActivity");
        ACTIVITY_ROOTS.put("recovery_root", "PasswordRecoveryActivity");
        ACTIVITY_ROOTS.put("profile_root", "ProfileActivity");
        ACTIVITY_ROOTS.put("account_settings_root", "AccountSettingsActivity");
    }

    private HandlerThread worker;
    private Handler handler;
    private volatile long lastEventAt;
    /** 마지막 주입 시각. 주입 직후에는 아직 이벤트가 오지 않았을 수 있어 "잠잠함"으로 오해하면 이전 화면을 읽는다. */
    private volatile long lastInjectAt;
    private static final long MIN_AFTER_INJECT_MS = 350;
    private volatile String activity = "?";
    private boolean receiverRegistered;
    /** 마지막 DUMP 의 후보 목록. CLICK 이 index 로 가리킨다. */
    private final List<Candidate> lastCandidates = new ArrayList<>();

    private static final class Candidate {
        String id;
        String source;   // app | os
        String type;     // button radio checkbox input tab item spinner scroll os
        String label;
        String text;
        String desc;
        Rect bounds;
        boolean enabled;
        String op;       // click | scroll_forward | scroll_backward | back

        JSONObject toJson() throws JSONException {
            return new JSONObject()
                    .put("id", id).put("source", source).put("type", type).put("label", label)
                    .put("text", text).put("desc", desc).put("enabled", enabled).put("op", op)
                    .put("bounds", bounds == null ? JSONObject.NULL
                            : new JSONArray().put(bounds.left).put(bounds.top).put(bounds.right).put(bounds.bottom));
        }
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!ACTION_CMD.equals(intent.getAction())) {
                return;
            }
            final int seq = intent.getIntExtra("seq", -1);
            final String op = String.valueOf(intent.getStringExtra("op"));
            final int index = intent.getIntExtra("index", -1);
            final String dir = intent.getStringExtra("dir");
            final String text = intent.getStringExtra("text");
            handler.post(() -> handle(seq, op, index, dir, text));
        }
    };

    // ---------------- 수명 ----------------

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        worker = new HandlerThread("harness-cmd");
        worker.start();
        handler = new Handler(worker.getLooper());
        IntentFilter filter = new IntentFilter(ACTION_CMD);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
        receiverRegistered = true;
        appendEvent("service", "connected");
    }

    @Override
    public void onDestroy() {
        if (receiverRegistered) {
            unregisterReceiver(receiver);
        }
        if (worker != null) {
            worker.quitSafely();
        }
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        lastEventAt = SystemClock.uptimeMillis();
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        if (!TARGET_PACKAGE.contentEquals(String.valueOf(event.getPackageName()))) {
            return;
        }
        CharSequence className = event.getClassName();
        if (className == null) {
            return;
        }
        String name = className.toString();
        if (name.startsWith(TARGET_PACKAGE + ".") && name.endsWith("Activity")) {
            activity = name.substring(name.lastIndexOf('.') + 1);
            appendEvent("window", "activity=" + activity);
        } else {
            appendEvent("window", "class=" + name.substring(name.lastIndexOf('.') + 1) + " on=" + activity);
        }
    }

    @Override
    public void onInterrupt() {
    }

    // ---------------- 명령 처리 (워커 스레드) ----------------

    private void handle(int seq, String op, int index, String dir, String text) {
        JSONObject result = new JSONObject();
        try {
            result.put("seq", seq).put("op", op);
            switch (op) {
                case "DUMP":
                    dump(result);
                    break;
                case "CLICK":
                    click(result, index);
                    break;
                case "SCROLL":
                    scroll(result, index, dir);
                    break;
                case "SWIPE":
                    swipe(result, index, dir);
                    break;
                case "TEXT":
                    setText(result, index, text);
                    break;
                case "BACK":
                    result.put("ok", performGlobalAction(GLOBAL_ACTION_BACK));
                    lastInjectAt = SystemClock.uptimeMillis();
        appendEvent("inject", "os:back");
                    break;
                default:
                    result.put("ok", false).put("error", "unknown op " + op);
            }
        } catch (JSONException | RuntimeException e) {
            try {
                result.put("ok", false).put("error", e.toString());
            } catch (JSONException ignored) {
                // 결과 객체 자체가 깨졌다면 더 할 수 있는 것이 없다
            }
            Log.w(TAG, "command failed", e);
        }
        writeFile("result.json", result.toString());
    }

    /** 이벤트가 QUIET_MS 동안 없을 때까지, 최대 SETTLE_MAX_MS 기다린다. */
    private long settle() {
        long start = SystemClock.uptimeMillis();
        while (true) {
            long now = SystemClock.uptimeMillis();
            boolean injectAged = now - lastInjectAt >= MIN_AFTER_INJECT_MS;
            if ((injectAged && now - lastEventAt >= QUIET_MS) || now - start >= SETTLE_MAX_MS) {
                return now - start;
            }
            SystemClock.sleep(40);
        }
    }

    // ---------------- 1. 행동 후보 ----------------

    private void dump(JSONObject result) throws JSONException {
        long waited = settle();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        lastCandidates.clear();
        int nodeCount = 0;
        String dialog = null;
        String activityFromTree = null;
        JSONArray scrollables = new JSONArray();
        JSONArray selected = new JSONArray();
        String monthLabel = null;

        if (root != null && TARGET_PACKAGE.contentEquals(String.valueOf(root.getPackageName()))) {
            Walk walk = new Walk();
            walk.run(root);
            nodeCount = walk.count;
            dialog = walk.dialog;
            activityFromTree = walk.activityFromTree;
            scrollables = walk.scrollables;
            selected = walk.selected;
            monthLabel = walk.monthLabel;
        }
        if ("?".equals(activity) && activityFromTree != null) {
            activity = activityFromTree;
        }
        String screen = dialog == null ? activity : activity + "/" + dialog;

        Candidate back = new Candidate();
        back.id = OS_BACK_ID;
        back.source = "os";
        back.type = "동작";
        back.label = "기기 뒤로가기";
        back.text = "";
        back.desc = "기기 뒤로가기";
        back.enabled = true;
        back.op = "back";
        lastCandidates.add(back);

        JSONArray candidates = new JSONArray();
        for (Candidate c : lastCandidates) {
            candidates.put(c.toJson());
        }
        JSONObject rawState = new JSONObject()
                .put("activity", activity)
                .put("activity_from_tree", activityFromTree == null ? JSONObject.NULL : activityFromTree)
                .put("dialog", dialog == null ? JSONObject.NULL : dialog)
                .put("scrollables", scrollables)
                .put("month_label", monthLabel == null ? JSONObject.NULL : monthLabel)
                .put("selected", selected)
                .put("node_count", nodeCount)
                .put("settle_ms", waited)
                .put("root_package", root == null ? JSONObject.NULL : String.valueOf(root.getPackageName()));
        result.put("ok", root != null)
                .put("screen", screen)
                .put("modal", dialog != null)
                .put("candidates", candidates)
                .put("raw_state", rawState);
        appendEvent("dump", "screen=" + screen + " nodes=" + nodeCount + " candidates=" + candidates.length()
                + " settle=" + waited + "ms");
    }

    /** 트리 순회 상태. 후보·스크롤 컨테이너·선택 상태·대화상자 판정을 한 번에 모은다. */
    private final class Walk {
        int count;
        String dialog;
        String activityFromTree;
        final JSONArray scrollables = new JSONArray();
        final JSONArray selected = new JSONArray();
        String monthLabel;

        void run(AccessibilityNodeInfo node) {
            count++;
            String id = stripId(node.getViewIdResourceName());
            if (DIALOG_ROOTS.containsKey(id)) {
                dialog = DIALOG_ROOTS.get(id);
            }
            if (ACTIVITY_ROOTS.containsKey(id)) {
                activityFromTree = ACTIVITY_ROOTS.get(id);
            }
            if ("date_month_label".equals(id) && node.getText() != null) {
                monthLabel = node.getText().toString();
            }
            if (node.isVisibleToUser() && (node.isSelected() || (node.isCheckable() && node.isChecked()))) {
                // 선택 상태는 "어느 항목인가" 를 적는다: 보이는 텍스트 우선(레이블이 전부 같아도 항목이 구분된다), 없으면 접근성 이름
                selected.put(id + "=" + identity(node));
            }
            if (node.isScrollable() && node.isVisibleToUser()) {
                addScrollCandidates(node, id);
            }
            if (node.isClickable() && node.isVisibleToUser()) {
                addClickCandidate(node, id);
            }
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) {
                    run(child);
                }
            }
        }

        private void addClickCandidate(AccessibilityNodeInfo node, String id) {
            Candidate c = new Candidate();
            c.id = id;
            c.source = "app";
            c.type = typeOf(node);
            c.text = node.getText() == null ? "" : node.getText().toString();
            c.desc = node.getContentDescription() == null ? "" : node.getContentDescription().toString();
            c.label = name(node);
            c.bounds = new Rect();
            node.getBoundsInScreen(c.bounds);
            c.enabled = node.isEnabled();
            c.op = "click";
            if (node.isCheckable()) {
                c.label += node.isChecked() ? " [선택됨]" : " [선택 안 됨]";
            } else if (node.isSelected()) {
                c.label += " [선택됨]";
            }
            if (!c.enabled) {
                c.label += " (비활성)";
            }
            lastCandidates.add(c);
        }

        private void addScrollCandidates(AccessibilityNodeInfo node, String id) {
            boolean forward = false;
            boolean backward = false;
            for (AccessibilityNodeInfo.AccessibilityAction a : node.getActionList()) {
                if (a.getId() == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                    forward = true;
                } else if (a.getId() == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                    backward = true;
                }
            }
            int firstVisible = -1;
            for (int i = 0; i < node.getChildCount(); i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null && child.isVisibleToUser()) {
                    AccessibilityNodeInfo.CollectionItemInfo item = child.getCollectionItemInfo();
                    firstVisible = item == null ? i : item.getRowIndex();
                    break;
                }
            }
            try {
                scrollables.put(new JSONObject().put("id", id).put("can_forward", forward)
                        .put("can_backward", backward).put("first_visible_index", firstVisible)
                        .put("child_count", node.getChildCount()));
            } catch (JSONException ignored) {
                // 원자료 기록 실패는 후보 생성에 영향을 주지 않는다
            }
            String base = name(node);
            if (base.isEmpty()) {
                base = id;
            }
            int period = base.indexOf(". ");            // "병원 목록. 위아래로 스크롤" → "병원 목록"
            if (period > 0) {
                base = base.substring(0, period);
            }
            if (forward) {
                lastCandidates.add(scrollCandidate(node, id, base + " 아래로 스크롤", "scroll_forward"));
            }
            if (backward) {
                lastCandidates.add(scrollCandidate(node, id, base + " 위로 스크롤", "scroll_backward"));
            }
        }

        private Candidate scrollCandidate(AccessibilityNodeInfo node, String id, String label, String op) {
            Candidate c = new Candidate();
            c.id = id;
            c.source = "app";
            c.type = "동작";
            c.label = label;
            c.text = node.getText() == null ? "" : node.getText().toString();
            c.desc = node.getContentDescription() == null ? "" : node.getContentDescription().toString();
            c.bounds = new Rect();
            node.getBoundsInScreen(c.bounds);
            c.enabled = true;
            c.op = op;
            return c;
        }
    }

    /** 항목의 정체: 보이는 텍스트가 있으면 그것, 없으면 접근성 이름. raw_state.selected 에 쓴다. */
    private static String identity(AccessibilityNodeInfo node) {
        if (node.getText() != null && node.getText().length() > 0) {
            return node.getText().toString();
        }
        return name(node);
    }

    /** 접근성 이름: contentDescription 이 있으면 그것, 없으면 text. TalkBack 이 읽는 순서와 같다. */
    private static String name(AccessibilityNodeInfo node) {
        if (node.getContentDescription() != null && node.getContentDescription().length() > 0) {
            return node.getContentDescription().toString();
        }
        return node.getText() == null ? "" : node.getText().toString();
    }

    private static String typeOf(AccessibilityNodeInfo node) {
        String cls = String.valueOf(node.getClassName());
        String simple = cls.substring(cls.lastIndexOf('.') + 1);
        if (simple.contains("RadioButton")) {
            return "radio";
        }
        if (simple.contains("CheckBox")) {
            return "checkbox";
        }
        if (simple.contains("EditText")) {
            return "input";
        }
        if (simple.contains("Spinner")) {
            return "spinner";
        }
        if (simple.contains("TabView") || simple.contains("Tab")) {
            return "tab";
        }
        if (simple.contains("Button") || simple.equals("TextView")) {
            return "button";
        }
        return "item";
    }

    private static String stripId(String resourceName) {
        if (resourceName == null) {
            return "";
        }
        int slash = resourceName.indexOf('/');
        return slash < 0 ? resourceName : resourceName.substring(slash + 1);
    }

    // ---------------- 2. 주입 ----------------

    private Candidate candidateAt(JSONObject result, int index) throws JSONException {
        if (index < 0 || index >= lastCandidates.size()) {
            result.put("ok", false).put("error", "index out of range: " + index + " of " + lastCandidates.size());
            return null;
        }
        return lastCandidates.get(index);
    }

    /** 마지막 DUMP 때의 id 와 경계로 노드를 다시 찾는다. 같은 id 가 여럿(날짜 칸)이라 경계로 고른다. */
    private AccessibilityNodeInfo resolve(Candidate c) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return null;
        }
        List<AccessibilityNodeInfo> found = root.findAccessibilityNodeInfosByViewId(TARGET_PACKAGE + ":id/" + c.id);
        if (found == null || found.isEmpty()) {
            return null;
        }
        AccessibilityNodeInfo best = found.get(0);
        int bestDist = Integer.MAX_VALUE;
        Rect r = new Rect();
        for (AccessibilityNodeInfo n : found) {
            n.getBoundsInScreen(r);
            int d = Math.abs(r.centerX() - c.bounds.centerX()) + Math.abs(r.centerY() - c.bounds.centerY());
            if (d < bestDist) {
                bestDist = d;
                best = n;
            }
        }
        return best;
    }

    private void click(JSONObject result, int index) throws JSONException {
        Candidate c = candidateAt(result, index);
        if (c == null) {
            return;
        }
        if ("back".equals(c.op)) {
            result.put("ok", performGlobalAction(GLOBAL_ACTION_BACK)).put("method", "global_back")
                    .put("label", c.label).put("source", c.source);
            lastInjectAt = SystemClock.uptimeMillis();
        appendEvent("inject", "os:back");
            return;
        }
        if (c.op.startsWith("scroll_")) {
            scroll(result, index, "scroll_forward".equals(c.op) ? "down" : "up");
            return;
        }
        AccessibilityNodeInfo node = resolve(c);
        if (node == null) {
            result.put("ok", false).put("error", "node not found: " + c.id);
            return;
        }
        boolean ok = node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        String method = "action";
        if (!ok) {
            ok = tap(c.bounds.centerX(), c.bounds.centerY());
            method = "gesture";
        }
        result.put("ok", ok).put("method", method).put("id", c.id).put("label", c.label).put("source", c.source);
        lastInjectAt = SystemClock.uptimeMillis();
        appendEvent("inject", "click id=" + c.id + " method=" + method + " ok=" + ok);
    }

    private void scroll(JSONObject result, int index, String dir) throws JSONException {
        Candidate c = candidateAt(result, index);
        if (c == null) {
            return;
        }
        AccessibilityNodeInfo node = resolve(c);
        Rect b = new Rect();
        if (node != null) {
            node.getBoundsInScreen(b);
        } else {
            b.set(c.bounds);
        }
        // 위험 목록 2(좌표): 컨테이너 경계 안쪽 20%~80% 사이에서만 긋는다. 고정 버튼 위에서 시작하면 스크롤이 안 된다
        int cx = b.centerX();
        int top = b.top + (int) (b.height() * 0.2);
        int bottom = b.top + (int) (b.height() * 0.8);
        boolean down = !"up".equals(dir);
        boolean ok = gesture(cx, down ? bottom : top, cx, down ? top : bottom, 350);
        result.put("ok", ok).put("method", "gesture").put("id", c.id).put("dir", down ? "down" : "up")
                .put("label", c.label).put("source", c.source);
        lastInjectAt = SystemClock.uptimeMillis();
        appendEvent("inject", "scroll id=" + c.id + " dir=" + (down ? "down" : "up") + " ok=" + ok);
    }

    private void swipe(JSONObject result, int index, String dir) throws JSONException {
        Rect b = new Rect();
        Candidate c = index >= 0 && index < lastCandidates.size() ? lastCandidates.get(index) : null;
        if (c != null && c.bounds != null) {
            b.set(c.bounds);
        } else {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) {
                result.put("ok", false).put("error", "no root");
                return;
            }
            root.getBoundsInScreen(b);
        }
        int cy = b.centerY();
        int left = b.left + (int) (b.width() * 0.2);
        int right = b.left + (int) (b.width() * 0.8);
        boolean toLeft = !"right".equals(dir);
        boolean ok = gesture(toLeft ? right : left, cy, toLeft ? left : right, cy, 300);
        result.put("ok", ok).put("method", "gesture").put("dir", toLeft ? "left" : "right");
        lastInjectAt = SystemClock.uptimeMillis();
        appendEvent("inject", "swipe dir=" + (toLeft ? "left" : "right") + " ok=" + ok);
    }

    private void setText(JSONObject result, int index, String text) throws JSONException {
        Candidate c = candidateAt(result, index);
        if (c == null) {
            return;
        }
        AccessibilityNodeInfo node = resolve(c);
        if (node == null) {
            result.put("ok", false).put("error", "node not found: " + c.id);
            return;
        }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text == null ? "" : text);
        boolean ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        result.put("ok", ok).put("method", "set_text").put("id", c.id).put("label", c.label).put("source", c.source);
        lastInjectAt = SystemClock.uptimeMillis();
        appendEvent("inject", "text id=" + c.id + " ok=" + ok);
    }

    private boolean tap(int x, int y) {
        return gesture(x, y, x, y, 60);
    }

    /** 제스처를 보내고 끝날 때까지 기다린다. 완료 콜백이 오면 true. */
    private boolean gesture(int x1, int y1, int x2, int y2, int durationMs) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, durationMs)).build();
        CountDownLatch latch = new CountDownLatch(1);
        final boolean[] completed = {false};
        boolean dispatched = dispatchGesture(gesture, new GestureResultCallback() {
            @Override
            public void onCompleted(GestureDescription g) {
                completed[0] = true;
                latch.countDown();
            }

            @Override
            public void onCancelled(GestureDescription g) {
                latch.countDown();
            }
        }, null);
        if (!dispatched) {
            return false;
        }
        try {
            latch.await(durationMs + 1500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return completed[0];
    }

    // ---------------- 기록 ----------------

    private void appendEvent(String kind, String detail) {
        String line = System.currentTimeMillis() + "\t" + kind + "\t" + detail + "\n";
        try (OutputStreamWriter w = new OutputStreamWriter(
                new FileOutputStream(new File(getFilesDir(), "events.log"), true), StandardCharsets.UTF_8)) {
            w.write(line);
        } catch (IOException e) {
            Log.w(TAG, "event log write failed", e);
        }
    }

    private void writeFile(String name, String content) {
        File tmp = new File(getFilesDir(), name + ".tmp");
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(tmp, false), StandardCharsets.UTF_8)) {
            w.write(content);
        } catch (IOException e) {
            Log.w(TAG, "write failed: " + name, e);
            return;
        }
        if (!tmp.renameTo(new File(getFilesDir(), name))) {
            Log.w(TAG, "rename failed: " + name);
        }
    }
}
