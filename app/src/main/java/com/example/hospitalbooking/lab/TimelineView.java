package com.example.hospitalbooking.lab;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.core.content.ContextCompat;

import com.example.hospitalbooking.R;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 근거 타임라인의 그래픽 (인계 v3 5절 최소 범위: 단순 Canvas 경로). 행은 R2 등록 화면 24개(+앱 밖), 열은 스텝 순서.
 * 주과업은 실선·채운 점, 완료 뒤 관찰은 점선·빈 점, 근거 스텝은 오류색 고리. 완료 경계에 세로 점선.
 * 리뷰에서만 쓰며, 시스템 애니메이션이 꺼져 있으면 처음부터 다 그린 정지 상태다.
 */
public final class TimelineView extends View {
    static final String[] SCREENS = {"HomeActivity", "HospitalListActivity", "DateSelectActivity",
            "TimeSelectActivity", "SymptomInputActivity", "ConfirmActivity", "MyReservationsActivity",
            "ReservationDetailActivity", "HospitalDetailActivity", "DoctorProfileActivity", "VisitItemActivity", "PatientSelectActivity", "BookingCompleteActivity", "SearchActivity", "VisitHistoryActivity", "MyPageActivity", "LoginActivity", "TermsActivity", "SignupActivity", "PhoneVerificationActivity", "SignupCompleteActivity", "PasswordRecoveryActivity", "ProfileActivity", "AccountSettingsActivity"};
    static final int OUTSIDE_ROW = SCREENS.length;
    private static final String[] ROW_NAMES = {"S1", "S2", "S3", "S4", "S5", "S6", "S7", "S8", "N1", "N2", "N3", "N4", "N5", "N6", "N7", "N8", "A1", "A2", "A3", "A4", "A5", "A6", "A7", "A8", "밖"};
    private static final int ROWS = ROW_NAMES.length;
    private static final float ROW_DP = 24f;
    private static final float LABEL_DP = 34f;
    private static final float PAD_DP = 10f;
    private static final float DOT_DP = 4f;
    private static final float RING_DP = 8f;
    private static final float MAX_GAP_DP = 28f;
    private static final long REVEAL_MS = 600L;

    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mainLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint postLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mainDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint postDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boundary = new Paint(Paint.ANTI_ALIAS_FLAG);

    private List<ReviewRepository.Step> steps = Collections.emptyList();
    private Set<Integer> evidence = Collections.emptySet();
    private float progress = 1f;
    private ValueAnimator reveal;

    public TimelineView(Context context) {
        this(context, null);
    }

    public TimelineView(Context context, AttributeSet attrs) {
        super(context, attrs);
        int primary = ContextCompat.getColor(context, R.color.primary);
        int outline = ContextCompat.getColor(context, R.color.outline);
        grid.setColor(ContextCompat.getColor(context, R.color.card_stroke));
        grid.setStrokeWidth(dp(1));
        label.setColor(ContextCompat.getColor(context, R.color.on_surface_muted));
        label.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12, getResources().getDisplayMetrics()));
        mainLine.setColor(primary);
        mainLine.setStrokeWidth(dp(2.5f));
        mainLine.setStyle(Paint.Style.STROKE);
        postLine.set(mainLine);
        postLine.setColor(outline);
        postLine.setPathEffect(new DashPathEffect(new float[]{dp(5), dp(4)}, 0));
        mainDot.setColor(primary);
        postDot.setColor(outline);
        postDot.setStyle(Paint.Style.STROKE);
        postDot.setStrokeWidth(dp(2));
        ring.setColor(ContextCompat.getColor(context, R.color.error));
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp(2.5f));
        boundary.set(postLine);
        boundary.setStrokeWidth(dp(1.5f));
    }

    /** 화면 이름 → 행 번호. 대화상자("S7/CancelConfirmDialog")는 그 화면 행, 모르는 화면은 '앱 밖'. */
    public static int rowOf(String screen) {
        String base = screen == null ? "" : screen.split("/", 2)[0];
        for (int i = 0; i < SCREENS.length; i++) {
            if (SCREENS[i].equals(base)) {
                return i;
            }
        }
        return OUTSIDE_ROW;
    }

    /** 새 실행을 그린다. evidenceSteps 는 주과업 step 번호. */
    public void setData(List<ReviewRepository.Step> newSteps, Set<Integer> evidenceSteps) {
        steps = Collections.unmodifiableList(newSteps);
        evidence = Collections.unmodifiableSet(new HashSet<>(evidenceSteps));
        int main = 0;
        int marked = 0;
        for (ReviewRepository.Step s : steps) {
            if (s.isMain()) {
                main++;
                if (evidence.contains(s.step)) {
                    marked++;
                }
            }
        }
        setContentDescription(getContext().getString(R.string.lab_timeline_desc_fmt, main, steps.size() - main, marked));
        startReveal();
        invalidate();
    }

    /** 시험용: 0(시작)~1(전부 보임). */
    public float progress() {
        return progress;
    }

    private void startReveal() {
        if (reveal != null) {
            reveal.cancel();
        }
        if (!ValueAnimator.areAnimatorsEnabled() || steps.isEmpty()) {
            progress = 1f;
            return;
        }
        progress = 0f;
        reveal = ValueAnimator.ofFloat(0f, 1f).setDuration(REVEAL_MS);
        reveal.setInterpolator(new DecelerateInterpolator());
        reveal.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        reveal.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (reveal != null) {
            reveal.end();                                   // 끝 상태로 두고 멈춘다
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = Math.round(dp(PAD_DP) * 2 + dp(ROW_DP) * ROWS);
        setMeasuredDimension(w, resolveSize(h, heightSpec));
    }

    private float dp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private float rowY(int row) {
        return dp(PAD_DP) + dp(ROW_DP) * (row + 0.5f);
    }

    private float colX(int i) {
        float left = dp(LABEL_DP) + dp(RING_DP);
        float usable = getWidth() - left - dp(RING_DP);
        float gap = steps.size() > 1 ? Math.min(dp(MAX_GAP_DP), usable / (steps.size() - 1)) : 0f;
        return left + gap * i;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (int r = 0; r < ROWS; r++) {
            float y = rowY(r);
            canvas.drawLine(dp(LABEL_DP), y, getWidth(), y, grid);
            canvas.drawText(ROW_NAMES[r], 0, y + label.getTextSize() / 3, label);
        }
        int n = steps.size();
        if (n == 0) {
            return;
        }
        float shown = progress * n;
        drawBoundary(canvas);
        for (int i = 1; i < n && i < shown + 1; i++) {
            ReviewRepository.Step a = steps.get(i - 1);
            ReviewRepository.Step b = steps.get(i);
            float t = Math.min(1f, shown - i + 1);
            float x0 = colX(i - 1);
            float y0 = rowY(rowOf(a.screen));
            float x1 = x0 + (colX(i) - x0) * t;
            float y1 = y0 + (rowY(rowOf(b.screen)) - y0) * t;
            canvas.drawLine(x0, y0, x1, y1, b.isMain() ? mainLine : postLine);
        }
        for (int i = 0; i < n && i < shown; i++) {
            ReviewRepository.Step s = steps.get(i);
            float x = colX(i);
            float y = rowY(rowOf(s.screen));
            canvas.drawCircle(x, y, dp(DOT_DP), s.isMain() ? mainDot : postDot);
            if (s.isMain() && evidence.contains(s.step)) {
                canvas.drawCircle(x, y, dp(RING_DP), ring);
            }
        }
    }

    /** 마지막 주과업 스텝과 첫 관찰 스텝 사이의 완료 경계. */
    private void drawBoundary(Canvas canvas) {
        for (int i = 1; i < steps.size(); i++) {
            if (steps.get(i - 1).isMain() && !steps.get(i).isMain()) {
                float x = (colX(i - 1) + colX(i)) / 2;
                canvas.drawLine(x, dp(PAD_DP) / 2, x, getHeight() - dp(PAD_DP) / 2, boundary);
                return;
            }
        }
    }
}
