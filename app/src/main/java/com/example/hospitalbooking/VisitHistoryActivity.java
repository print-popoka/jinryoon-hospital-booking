package com.example.hospitalbooking;
import android.os.Bundle;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.data.ClinicProfiles;
import com.example.hospitalbooking.data.model.*;
import org.json.JSONObject;
public class VisitHistoryActivity extends ServiceActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);page(R.id.visit_history_root,"지난 진료");heading("다시 찾는 진료");
 Hospital h=data().findHospital("internal-10");section("2026년 8월 20일",h.name()+"\n"+h.doctorName()+" 의사 · 내과");
 text("가상 사용자에게 미리 제공된 진료 이력입니다.",14,false);
 button(R.id.history_rebook,"이 병원 다시 예약",()->next(VisitItemActivity.class,BookingDraft.forDepartment(data().findDepartment(h.departmentId())).withHospital(h)),false);
 }
}
