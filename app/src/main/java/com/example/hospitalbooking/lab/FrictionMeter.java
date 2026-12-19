package com.example.hospitalbooking.lab;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * B: 세 막힘 신호의 무개입 계측 (인계 v3 4절, 부기 2 10항). 결함의 존재를 확정하는 탐지기가 아니다.
 * Base 에서도 발화할 수 있고 그것을 숨기지 않는다. 정식 D1~D9 판정이나 재현율·오탐률에 쓰지 않는다.
 *
 * 규칙은 tools/harness/detection.py 의 d3·d5·d7 을 그대로 옮겼다 (같은 fixture 의 매 접두 구간이 같아야 한다).
 *   S5 진행 막힘 신호        T1. 비활성 symptom_next 선택 1회 OR S5 연속 4스텝        (= d3)
 *   S7/S8 왕복 신호          T3. 연속 중복을 합친 화면열에서 양방향 ABA 창 2회        (= d5)
 *   S4/S5 반복 무반응 신호   T1·T2. 같은 화면·같은 후보 id 의 연속 무반응 2회        (= d7)
 * 무반응은 다음 프레임의 screen·selected 로 정해지므로 다음 프레임 전까지 확정하지 않는다(pending).
 */
public final class FrictionMeter {
    public static final String S5_STUCK = "S5 진행 막힘 신호";
    public static final String ROUND_TRIP = "S7/S8 왕복 신호";
    public static final String REPEAT_NO_RESPONSE = "S4/S5 반복 무반응 신호";
    public static final List<String> SIGNALS =
            Collections.unmodifiableList(Arrays.asList(S5_STUCK, ROUND_TRIP, REPEAT_NO_RESPONSE));

    static final String S4 = "TimeSelectActivity";
    static final String S5 = "SymptomInputActivity";
    static final String S7 = "MyReservationsActivity";
    static final String S8 = "ReservationDetailActivity";
    static final String PROGRESS_ID_S5 = "symptom_next";

    private final String task;
    private final List<StepFrame> frames = new ArrayList<>();

    public FrictionMeter(String task) {
        this.task = task;
    }

    /** 순서대로(seq 오름차순) 한 프레임씩. 순서·중복 검사는 받는 쪽(ShadowTraceInbox)이 한다. */
    public void accept(StepFrame f) {
        frames.add(f);
    }

    public int size() {
        return frames.size();
    }

    /** 신호 하나의 상태. applicable=false 면 해당 없음(fired=null). */
    public static final class Signal {
        public final boolean applicable;
        public final boolean fired;
        public final List<Integer> evidenceSteps;
        public final boolean pending;

        Signal(boolean applicable, boolean fired, List<Integer> evidenceSteps, boolean pending) {
            this.applicable = applicable;
            this.fired = fired;
            this.evidenceSteps = Collections.unmodifiableList(new ArrayList<>(new TreeSet<>(evidenceSteps)));
            this.pending = pending;
        }
    }

    /** 세 신호의 결과. 불변 스냅숏. */
    public static final class Result {
        private final Map<String, Signal> signals;

        Result(Map<String, Signal> signals) {
            this.signals = Collections.unmodifiableMap(signals);
        }

        /** 과업 밖이면 null (해당 없음). */
        public Boolean fired(String signal) {
            Signal s = signals.get(signal);
            return s == null || !s.applicable ? null : s.fired;
        }

        public List<Integer> evidence(String signal) {
            Signal s = signals.get(signal);
            return s == null ? Collections.<Integer>emptyList() : s.evidenceSteps;
        }

        public Signal signal(String name) {
            return signals.get(name);
        }
    }

    public Result result() {
        Map<String, Signal> out = new LinkedHashMap<>();
        out.put(S5_STUCK, "T1".equals(task) ? s5Stuck() : notApplicable());
        out.put(ROUND_TRIP, "T3".equals(task) ? roundTrip() : notApplicable());
        out.put(REPEAT_NO_RESPONSE, "T1".equals(task) || "T2".equals(task) ? repeatNoResponse() : notApplicable());
        return new Result(out);
    }

    private static Signal notApplicable() {
        return new Signal(false, false, Collections.<Integer>emptyList(), false);
    }

    // ---------- d3 ----------

    private Signal s5Stuck() {
        List<Integer> ev = new ArrayList<>();
        for (StepFrame f : frames) {
            StepFrame.Candidate c = f.chosen();
            if (S5.equals(f.screen) && c != null && PROGRESS_ID_S5.equals(c.id) && Boolean.FALSE.equals(c.enabled)) {
                ev.add(f.step);
            }
        }
        List<Integer> run = new ArrayList<>();
        boolean longStay = false;
        for (StepFrame f : frames) {
            if (S5.equals(f.screen)) {
                run.add(f.step);
                if (run.size() >= 4) {
                    longStay = true;
                    ev.addAll(run);
                }
            } else {
                run.clear();
            }
        }
        return new Signal(true, !ev.isEmpty() || longStay, ev, false);
    }

    // ---------- d5 ----------

    private Signal roundTrip() {
        List<String> seq = new ArrayList<>();
        List<Integer> firstStep = new ArrayList<>();
        for (StepFrame f : frames) {
            if (seq.isEmpty() || !seq.get(seq.size() - 1).equals(f.screen)) {
                seq.add(f.screen);
                firstStep.add(f.step);
            }
        }
        int n = 0;
        List<Integer> ev = new ArrayList<>();
        for (int i = 0; i + 2 < seq.size(); i++) {
            String a = seq.get(i);
            String b = seq.get(i + 1);
            String c = seq.get(i + 2);
            boolean aba = a.equals(S7) && b.equals(S8) && c.equals(S7);
            boolean bab = a.equals(S8) && b.equals(S7) && c.equals(S8);
            if (aba || bab) {
                n++;
                ev.addAll(Arrays.asList(firstStep.get(i), firstStep.get(i + 1), firstStep.get(i + 2)));
            }
        }
        return new Signal(true, n >= 2, n >= 2 ? ev : Collections.<Integer>emptyList(), false);
    }

    // ---------- d7 ----------

    private boolean noResponse(int k) {
        if (k + 1 >= frames.size() || frames.get(k).action == null) {
            return false;
        }
        StepFrame a = frames.get(k);
        StepFrame b = frames.get(k + 1);
        return b.screen.equals(a.screen) && b.selected.equals(a.selected);
    }

    private Signal repeatNoResponse() {
        List<Integer> ev = new ArrayList<>();
        int k = 0;
        int n = frames.size();
        while (k < n) {
            StepFrame.Candidate c = frames.get(k).chosen();
            String screen = frames.get(k).screen;
            if (!(S4.equals(screen) || S5.equals(screen)) || c == null) {
                k++;
                continue;
            }
            int j = k;
            while (j < n && frames.get(j).screen.equals(screen) && frames.get(j).chosen() != null
                    && same(frames.get(j).chosen().id, c.id)) {
                j++;
            }
            int streak = 0;
            for (int i = k; i < j; i++) {
                streak = noResponse(i) ? streak + 1 : 0;
                if (streak >= 2) {
                    ev.add(frames.get(i - 1).step);
                    ev.add(frames.get(i).step);
                }
            }
            k = j;
        }
        StepFrame last = n == 0 ? null : frames.get(n - 1);
        boolean pending = last != null && last.chosen() != null && (S4.equals(last.screen) || S5.equals(last.screen));
        return new Signal(true, !ev.isEmpty(), ev, ev.isEmpty() && pending);
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
