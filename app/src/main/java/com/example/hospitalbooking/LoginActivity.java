package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class LoginActivity extends AccountActivity {
 /** 비밀번호 재설정 뒤 새 로그인 화면 하나로 돌아왔음을 알린다(이전 입력·오류가 남은 화면을 스택에 두지 않는다). */
 static final String EXTRA_RESET="password_reset";
 @Override protected void onCreate(Bundle state){super.onCreate(state);if(!accountPage(R.id.login_root,"로그인"))return;
 heading("다시 만나 반가워요");text("가상 계정으로 예약 경험을 이어가세요. 실제 계정의 비밀번호는 사용하지 마세요.",15,false);
 if(getIntent().getBooleanExtra(EXTRA_RESET,false))text("비밀번호를 바꿨어요. 새 비밀번호로 로그인해 주세요.",15,true);
 EditText user=input(R.id.login_account,"가상 계정",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
 EditText password=input(R.id.login_password,"체험 비밀번호",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
 button(R.id.login_signup,"처음이라면 회원가입",()->open(TermsActivity.class),false);
 button(R.id.login_recovery,"비밀번호 재설정",()->open(PasswordRecoveryActivity.class),false);
 button(R.id.login_submit,"로그인",()->{if(account.login(user.getText().toString().trim(),password.getText().toString()))home();else error("계정과 비밀번호를 다시 확인해 주세요.");},true);
 }
}
