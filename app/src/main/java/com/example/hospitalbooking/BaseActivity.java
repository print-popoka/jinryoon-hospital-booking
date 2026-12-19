package com.example.hospitalbooking;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.hospitalbooking.data.HospitalData;
import com.example.hospitalbooking.data.HospitalRepository;
import com.example.hospitalbooking.data.ReservationStore;
import com.example.hospitalbooking.data.Schedule;
import com.example.hospitalbooking.data.model.VisitType;
import com.example.hospitalbooking.ui.BookingDraft;

import java.time.LocalDateTime;

/**
 * R2 액티비티의 공통 바닥. 화면당 액티비티 하나(명세 3.1), Fragment 없음.
 *
 * 상단 뒤로 버튼은 기기 뒤로가기와 같은 디스패처를 호출한다 → 도착지가 항상 같다(명세 3.4).
 */
public abstract class BaseActivity extends AppCompatActivity {
    public static final String EXTRA_DRAFT = "com.example.hospitalbooking.DRAFT";
    public static final String EXTRA_RESERVATION_ID = "com.example.hospitalbooking.RESERVATION_ID";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
    }

    /** Presentation motion is limited to idle demo mode; research never creates this animator. */
    @Override
    protected void onPostCreate(Bundle state) {
        super.onPostCreate(state);
        if (!com.example.hospitalbooking.lab.ResearchSessionController.get().resolution().entranceAllowed()
                || !android.animation.ValueAnimator.areAnimatorsEnabled()) return;
        ViewGroup container = findViewById(android.R.id.content);
        if (container.getChildCount() == 0) return;
        View body = container.getChildAt(0);
        body.setAlpha(0f);
        body.setTranslationY(12 * getResources().getDisplayMetrics().density);
        body.animate().alpha(1f).translationY(0f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    /** 레이아웃을 붙이고 시스템 바 인셋을 루트 패딩에 더한다. titleRes가 0이면 헤더가 없는 화면이다. */
    protected void setContentViewWithHeader(int layoutRes, int titleRes) {
        setContentView(layoutRes);
        View root = ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
        final int left = root.getPaddingLeft();
        final int top = root.getPaddingTop();
        final int right = root.getPaddingRight();
        final int bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom);
            return insets;
        });

        if (this instanceof HomeActivity || this instanceof HospitalListActivity || this instanceof MyReservationsActivity
                || this instanceof MyPageActivity || this instanceof VisitHistoryActivity) {
            if (root instanceof android.widget.LinearLayout) {
                View nav = getLayoutInflater().inflate(R.layout.include_bottom_navigation, (android.view.ViewGroup)root, false);
                // 탭 화면마다 루트의 좌우 여백이 달라도 하단 탭은 같은 전체 폭으로 그린다
                android.widget.LinearLayout.LayoutParams navParams = (android.widget.LinearLayout.LayoutParams) nav.getLayoutParams();
                navParams.leftMargin = -left;
                navParams.rightMargin = -right;
                ((android.view.ViewGroup)root).setClipToPadding(false);
                ((android.view.ViewGroup)root).addView(nav, navParams);
                int[] ids={R.id.nav_home,R.id.nav_hospitals,R.id.nav_reservations,R.id.nav_my};
                Class<?>[] targets={HomeActivity.class,HospitalListActivity.class,MyReservationsActivity.class,MyPageActivity.class};
                for(int i=0;i<ids.length;i++){final Class<?> target=targets[i]; View tab=nav.findViewById(ids[i]);
                    boolean active=getClass()==target;tab.setSelected(active);
                    tab.setOnClickListener(v->{if(!active)startActivity(new Intent(this,target).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));});
                }
            }
        }
        TextView title = findViewById(R.id.header_title);
        if (title != null && titleRes != 0) {
            title.setText(titleRes);
        }
        View back = findViewById(R.id.header_back);
        if (back != null) {
            back.setOnClickListener(v -> {
                if (DefectFlags.D4_SYSTEM_BACK_DIVERGES) {
                    // D4: 앱 바의 뒤로는 S1 홈으로, 기기 뒤로가기는 직전 화면으로. 두 도착지가 다르다
                    startActivity(new Intent(this, HomeActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    return;
                }
                getOnBackPressedDispatcher().onBackPressed();
            });
        }
    }

    /** 예약 흐름 단계 표시(진료 내용 → 일정 → 환자·증상 → 확인). 비상호작용 문구라 selected 상태를 쓰지 않는다(D2 계약). */
    protected void showBookingStep(TextView view, int current) {
        String[] steps = getResources().getStringArray(R.array.r2_booking_steps);
        SpannableStringBuilder text = new SpannableStringBuilder();
        for (int i = 0; i < steps.length; i++) {
            if (i > 0) text.append("  ·  ");
            int start = text.length();
            text.append(steps[i]);
            if (i == current) {
                text.setSpan(new StyleSpan(Typeface.BOLD), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                text.setSpan(new ForegroundColorSpan(getColor(R.color.primary)), start, text.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        view.setText(text);
        view.setContentDescription(getString(R.string.r2_booking_step_cd, steps.length, current + 1, steps[current]));
    }

    protected void setHeaderTitle(CharSequence text) {
        TextView title = findViewById(R.id.header_title);
        if (title != null) title.setText(text);
    }

    protected BookingDraft draftFromIntent() {
        Object extra = getIntent().getSerializableExtra(EXTRA_DRAFT);
        if (!(extra instanceof BookingDraft)) {
            throw new IllegalStateException(getClass().getSimpleName() + " 에 예약 초안이 전달되지 않았다");
        }
        return (BookingDraft) extra;
    }

    protected HospitalData data() {
        return HospitalRepository.get(this);
    }

    protected ReservationStore store() {
        return ReservationStore.get(this);
    }

    protected Schedule schedule() {
        return new Schedule(data(), com.example.hospitalbooking.data.ScenarioClock.now());
    }

    protected String visitTypeLabel(VisitType v) {
        return getString(v == VisitType.FIRST ? R.string.visit_first : R.string.visit_revisit);
    }

    protected static void setErrorVisible(TextView error, boolean visible) {
        error.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    /**
     * 확정 뒤 이동: 스택을 [S1, S7]로 만든다. S7에서 뒤로 가면 S1이다.
     * 진행 중이던 S2~S6(그리고 T2의 S8)은 전부 닫혀 되돌아가기 2-순환이 생기지 않는다(명세 3.5).
     */
    protected void goToMyReservationsAfterConfirm() {
        Intent home = new Intent(this, HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Intent mine = new Intent(this, MyReservationsActivity.class);
        startActivities(new Intent[]{home, mine});
    }
}
