package com.example.hospitalbooking;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import com.example.hospitalbooking.data.model.Department;
import com.example.hospitalbooking.lab.LabPanelDialog;
import com.example.hospitalbooking.lab.ResearchSessionController;
import com.example.hospitalbooking.ui.BookingDraft;

/** S1 진료과 선택. 격자 버튼 여섯 개와 내 예약 진입. */
public class HomeActivity extends BaseActivity {
    private static final int[] DEPARTMENT_BUTTONS = {
            R.id.dept_internal, R.id.dept_ortho, R.id.dept_ent, R.id.dept_eye, R.id.dept_derma, R.id.dept_dental,
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentViewWithHeader(R.layout.activity_home, 0);

        findViewById(R.id.home_search).setOnClickListener(v -> startActivity(new Intent(this,SearchActivity.class)));
        findViewById(R.id.home_history).setOnClickListener(v -> startActivity(new Intent(this,VisitHistoryActivity.class)));
        findViewById(R.id.home_doctors).setOnClickListener(v -> startActivity(new Intent(this,HospitalListActivity.class).putExtra("doctors",true)));
        View.OnClickListener openDepartment = v -> {
            String departmentId = (String) v.getTag();
            Department department = data().findDepartment(departmentId);
            if (department == null) {
                throw new IllegalStateException("데이터에 없는 진료과: " + departmentId);
            }
            Intent intent = new Intent(this, HospitalListActivity.class)
                    .putExtra(EXTRA_DRAFT, BookingDraft.forDepartment(department));
            startActivity(intent);
        };
        for (int id : DEPARTMENT_BUTTONS) {
            findViewById(id).setOnClickListener(openDepartment);
        }
        findViewById(R.id.home_my_reservations).setOnClickListener(
                v -> startActivity(new Intent(this, MyReservationsActivity.class)));
        // 인계 v3 1절 6·7: 연구자 입구는 시연 설정·종료 후 상태에서만 기존 제목에 붙인다.
        // 연구 모드와 시연 실행 중에는 리스너를 달지 않아 longClickable·접근성 액션이 기준 빌드와 같다
        if (ResearchSessionController.get().resolution().entranceAllowed()) {
            findViewById(R.id.home_title).setOnLongClickListener(v -> {
                new LabPanelDialog(this).show();
                return true;
            });
        }
    }

    /** S6 확정이 CLEAR_TOP|SINGLE_TOP으로 이 인스턴스를 재사용한다. 인텐트를 읽는 코드가 생기면 최신 것을 보게 한다. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }
}
