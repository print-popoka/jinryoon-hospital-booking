package com.example.hospitalbooking;
import android.os.Bundle;
import com.example.hospitalbooking.ui.BookingDraft;
import com.example.hospitalbooking.data.ClinicProfiles;
import com.example.hospitalbooking.data.model.*;
import org.json.JSONObject;
import android.widget.RadioButton;
public class PatientSelectActivity extends ServiceActivity {
 @Override protected void onCreate(Bundle state) { super.onCreate(state); BookingDraft d=draftFromIntent();
 page(R.id.patient_root,"예약할 환자"); progress(R.id.patient_progress,2);
 heading("누가 진료를 받으시나요?");
 RadioButton self=new RadioButton(this); self.setId(R.id.patient_self);self.setText("민하진 · 본인");self.setContentDescription("예약 환자 민하진 본인"); self.setChecked(true);self.setMinHeight(dp(64));content.addView(self);
 text("이번 가상 서비스에서는 본인 진료를 예약할 수 있어요.",15,false);
 button(R.id.patient_next,"증상 입력으로",()->next(SymptomInputActivity.class,d),true);
 }
}
