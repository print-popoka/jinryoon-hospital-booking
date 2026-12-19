package com.example.hospitalbooking;
import android.os.Bundle;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.data.ClinicProfiles;
import com.example.hospitalbooking.data.model.*;
import org.json.JSONObject;
public class DoctorProfileActivity extends ServiceActivity {
 @Override protected void onCreate(Bundle state) { super.onCreate(state); BookingDraft d=draftFromIntent();
 page(R.id.doctor_profile_root,"의료진 소개"); heading(d.doctorName()+" 의사"); text(d.hospitalName()+" · "+d.departmentName(),16,false);
 section("진료 분야",d.departmentName()+" 일반 진료 · 건강 상담");
 section("소개",ClinicProfiles.get(this,d.hospitalId()).optString("doctorBio"));
 section("예약 안내","진료 날짜를 선택하면 예약 가능한 시간을 확인할 수 있어요.");
 button(R.id.doctor_book,"이 의료진 예약하기",()->next(VisitItemActivity.class,d),true);
 }
}
