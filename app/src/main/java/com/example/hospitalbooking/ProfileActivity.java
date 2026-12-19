package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class ProfileActivity extends AccountActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);page(R.id.profile_root,"내 정보");
 if(experienceAllowed()&&account.signedIn()){
 heading("나의 체험 정보");EditText name=input(R.id.profile_name,"가상 이름",InputType.TYPE_CLASS_TEXT);name.setText(account.name());section("계정",account.account());
 button(R.id.profile_save,"저장",()->{try{account.rename(name.getText().toString());finish();}catch(IllegalArgumentException e){error(e.getMessage());}},true);
 }else{heading("민하진");section("예약할 환자","본인 · 가상 사용자");text("고정된 가상 사용자 정보입니다.",15,false);}
 }
}
