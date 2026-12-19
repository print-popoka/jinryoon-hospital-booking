package com.example.hospitalbooking;

/**
 * 결함 주입 플래그 (명세 3.3). 목록은 사전고정/02_결함목록_확정.md 3절의 아홉 개로 고정이며 추가·삭제하지 않는다.
 *
 * Base 플레이버는 BuildConfig.DEFECTS_ON = false 라 전부 꺼지고, Before 플레이버는 전부 켜진다.
 * 필드는 정적·가변이라 계측 테스트가 하나씩 켜고 끌 수 있다 (완료 조건 7).
 */
public final class DefectFlags {
    public static boolean D1_DISABLED_DATE_LABEL_SAME = BuildConfig.DEFECTS_ON;
    public static boolean D2_BACK_RESETS_DATE = BuildConfig.DEFECTS_ON;
    public static boolean D3_SILENT_DISABLED_CONFIRM = BuildConfig.DEFECTS_ON;
    public static boolean D4_SYSTEM_BACK_DIVERGES = BuildConfig.DEFECTS_ON;
    public static boolean D5_CANCEL_POSITION_INCONSISTENT = BuildConfig.DEFECTS_ON;
    public static boolean D6_CONFIRM_LABELED_NEXT = BuildConfig.DEFECTS_ON;
    public static boolean D7_TRANSIENT_ERROR_ONLY = BuildConfig.DEFECTS_ON;
    public static boolean D8_AMBIGUOUS_TIME_LABEL = BuildConfig.DEFECTS_ON;
    public static boolean D9_SLOT_LABELS_IDENTICAL = BuildConfig.DEFECTS_ON;

    private DefectFlags() {
    }

    /**
     * 세션 초기화 진입점 (인계 v3 1절, 부기 2 8항). lab.ResearchSessionController 만 부른다.
     * 연구 모드에서는 BuildConfig.DEFECTS_ON 아홉 개, 시연 모드에서는 확정된 시연 스냅숏을 D1…D9 순서로 받는다.
     * 결함 분기는 이 값을 읽기만 하고 이 메서드는 결함의 뜻을 바꾸지 않는다.
     */
    public static void applySession(boolean[] mask) {
        if (mask == null || mask.length != 9) {
            throw new IllegalArgumentException("결함 값은 아홉 개여야 한다");
        }
        D1_DISABLED_DATE_LABEL_SAME = mask[0];
        D2_BACK_RESETS_DATE = mask[1];
        D3_SILENT_DISABLED_CONFIRM = mask[2];
        D4_SYSTEM_BACK_DIVERGES = mask[3];
        D5_CANCEL_POSITION_INCONSISTENT = mask[4];
        D6_CONFIRM_LABELED_NEXT = mask[5];
        D7_TRANSIENT_ERROR_ONLY = mask[6];
        D8_AMBIGUOUS_TIME_LABEL = mask[7];
        D9_SLOT_LABELS_IDENTICAL = mask[8];
    }

    /** 지금 적용된 아홉 값 (D1…D9 순서). 세션 기록·PC 대조용. */
    public static boolean[] snapshot() {
        return new boolean[]{D1_DISABLED_DATE_LABEL_SAME, D2_BACK_RESETS_DATE, D3_SILENT_DISABLED_CONFIRM,
                D4_SYSTEM_BACK_DIVERGES, D5_CANCEL_POSITION_INCONSISTENT, D6_CONFIRM_LABELED_NEXT,
                D7_TRANSIENT_ERROR_ONLY, D8_AMBIGUOUS_TIME_LABEL, D9_SLOT_LABELS_IDENTICAL};
    }

    /** 테스트용. 아홉을 한꺼번에 켜거나 끈다. */
    public static void setAll(boolean on) {
        D1_DISABLED_DATE_LABEL_SAME = on;
        D2_BACK_RESETS_DATE = on;
        D3_SILENT_DISABLED_CONFIRM = on;
        D4_SYSTEM_BACK_DIVERGES = on;
        D5_CANCEL_POSITION_INCONSISTENT = on;
        D6_CONFIRM_LABELED_NEXT = on;
        D7_TRANSIENT_ERROR_ONLY = on;
        D8_AMBIGUOUS_TIME_LABEL = on;
        D9_SLOT_LABELS_IDENTICAL = on;
    }
}
