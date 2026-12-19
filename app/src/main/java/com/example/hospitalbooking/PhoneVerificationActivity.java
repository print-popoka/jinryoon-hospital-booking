package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class PhoneVerificationActivity extends AccountActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);if(!accountPage(R.id.phone_verify_root,"연락처 확인 체험"))return;
 if(!getIntent().hasExtra("account")){finish();return;}
 heading("연락처를 확인해요");section("가상 연락처","010-0000-0000");text("실제 문자를 보내지 않는 체험입니다. 아래 버튼으로 코드를 확인하세요.",15,false);
 EditText code=input(R.id.verify_code,"체험 코드",InputType.TYPE_CLASS_NUMBER);
 TextView codeHint=text("",16,true); codeHint.setVisibility(android.view.View.GONE);
 button(R.id.verify_send,"체험 코드 확인",()->{codeHint.setText("체험 코드 246810 · 문자 발송 없음");codeHint.setVisibility(android.view.View.VISIBLE);},false);
 button(R.id.verify_submit,"확인하고 가입",()->{if(!"246810".equals(code.getText().toString())){error("체험 코드 246810을 입력해 주세요.");return;}
 try{account.create(getIntent().getStringExtra("name"),getIntent().getStringExtra("account"),getIntent().getStringExtra("password"));
 getIntent().removeExtra("password");open(SignupCompleteActivity.class);finish();}catch(IllegalArgumentException|IllegalStateException e){error(e.getMessage());}},true);
 }
}
