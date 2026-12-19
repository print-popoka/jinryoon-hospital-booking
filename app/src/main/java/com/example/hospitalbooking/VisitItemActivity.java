package com.example.hospitalbooking;
import android.os.Bundle;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.data.ClinicProfiles;
import com.example.hospitalbooking.data.model.*;
import org.json.JSONObject;
import android.widget.RadioButton;
import android.widget.RadioGroup;
public class VisitItemActivity extends ServiceActivity {
 @Override protected void onCreate(Bundle state) { super.onCreate(state); BookingDraft d=draftFromIntent();
 page(R.id.visit_item_root,"진료 내용"); progress(R.id.visit_progress,0);
 heading("어떤 진료를 받으시나요?"); section("진료 항목",d.departmentName()+" 일반 진료");
 text(d.hospitalName()+"\n"+d.doctorName()+" 의사",16,false);
 RadioGroup group=new RadioGroup(this); group.setId(R.id.r2_visit_group); group.setContentDescription("초진 또는 재진 선택");
 for(int id:new int[]{R.id.visit_type_first,R.id.visit_type_revisit}) { RadioButton b=new RadioButton(this); b.setId(id);
 String label=id==R.id.visit_type_first?"처음 방문해요 · 초진":"방문한 적 있어요 · 재진";
 b.setText(label);b.setContentDescription(label);b.setMinHeight(dp(56));group.addView(b); } content.addView(group);
 button(R.id.visit_next,"날짜 선택으로",()->{if(group.getCheckedRadioButtonId()==-1){error("초진 또는 재진을 선택해 주세요.");return;}
 VisitType type=group.getCheckedRadioButtonId()==R.id.visit_type_first?VisitType.FIRST:VisitType.REVISIT;
 next(DateSelectActivity.class,d.withVisitDetails(type,d.symptoms(),d.note()));},true);
 }
}
