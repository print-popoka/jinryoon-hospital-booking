package com.example.hospitalbooking;
import android.os.Bundle;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.data.ClinicProfiles;
import com.example.hospitalbooking.data.model.*;
import org.json.JSONObject;
public class HospitalDetailActivity extends ServiceActivity {
 @Override protected void onCreate(Bundle state) { super.onCreate(state); BookingDraft d=draftFromIntent();
 page(R.id.hospital_detail_root,"병원 안내"); JSONObject p=ClinicProfiles.get(this,d.hospitalId());
 heading(d.hospitalName()); text(d.departmentName()+" · 가상 의료기관",15,false);
 section("진료 안내",p.optString("description"));
 section("운영 시간","평일 "+p.optString("weekdayHours")+"\n"+p.optString("weekendHours")+"\n온라인 예약 09:00–17:30 · 일요일 휴진\n임시 휴진과 마감은 날짜 선택에서 확인해 주세요.");
 section("현재 대기 안내",p.optInt("waiting")+"명 · 고정된 가상 현황\n시간 예약과 대기 순번은 달라요.");
 button(R.id.hospital_doctor_item,d.doctorName()+" 의사 프로필",()->next(DoctorProfileActivity.class,d),false);
 section("찾아오시는 길",p.optString("address")+"\n"+p.optString("parking"));
 button(R.id.hospital_book,"이 병원 예약하기",()->next(VisitItemActivity.class,d),true);
 }
}
