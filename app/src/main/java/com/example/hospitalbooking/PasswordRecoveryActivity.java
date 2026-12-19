package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class PasswordRecoveryActivity extends AccountActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);if(!accountPage(R.id.recovery_root,"비밀번호 재설정"))return;
 heading("체험 비밀번호를 바꿔요");text("실제 본인인증이 아닙니다. 이 기기의 가상 계정만 재설정합니다.",14,false);
 EditText user=input(R.id.recovery_account,"가상 계정",InputType.TYPE_CLASS_TEXT);
 EditText code=input(R.id.recovery_code,"체험 코드",InputType.TYPE_CLASS_NUMBER);
 TextView codeHint=text("",16,true); codeHint.setVisibility(android.view.View.GONE);
 button(R.id.recovery_show_code,"체험 코드 확인",()->{codeHint.setText("체험 코드 246810 · 문자 발송 없음");codeHint.setVisibility(android.view.View.VISIBLE);},false);
 EditText password=input(R.id.recovery_password,"새 체험 비밀번호",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
 EditText confirm=input(R.id.recovery_confirm,"새 비밀번호 확인",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
 button(R.id.recovery_submit,"비밀번호 재설정",()->{if(!password.getText().toString().equals(confirm.getText().toString())){error("비밀번호가 서로 달라요.");return;}
 try{account.reset(user.getText().toString().trim(),code.getText().toString(),password.getText().toString());
 startActivity(new Intent(this,LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra(LoginActivity.EXTRA_RESET,true));finish();}catch(IllegalArgumentException e){error(e.getMessage());}},true);
 }
}
