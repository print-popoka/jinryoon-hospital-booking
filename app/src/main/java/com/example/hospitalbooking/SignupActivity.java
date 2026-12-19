package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class SignupActivity extends AccountActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);if(!accountPage(R.id.signup_root,"회원가입"))return;
 heading("나의 체험 계정을 만들어요");text("예: 이름 민하진, 계정 hajin_demo. 이 기기에 체험 계정 하나를 만들 수 있어요.",14,false);
 EditText name=input(R.id.signup_name,"가상 이름",InputType.TYPE_CLASS_TEXT);
 EditText user=input(R.id.signup_account,"가상 계정",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
 EditText password=input(R.id.signup_password,"체험 비밀번호",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
 EditText confirm=input(R.id.signup_password_confirm,"비밀번호 확인",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
 button(R.id.signup_next,"연락처 확인",()->{String n=name.getText().toString().trim(),u=user.getText().toString().trim(),pw=password.getText().toString();
 if(n.isEmpty()||!u.matches("[A-Za-z0-9_]{3,24}")||pw.length()<8){error("이름, 영문·숫자 3~24자 계정, 8자 이상 비밀번호를 입력해 주세요.");return;}
 if(!pw.equals(confirm.getText().toString())){error("비밀번호가 서로 달라요.");return;}
 if(account.exists()){error("기존 체험 계정이 있어요. 로그인 화면에서 계속해 주세요.");return;}
 startActivity(new Intent(this,PhoneVerificationActivity.class).putExtra("name",n).putExtra("account",u).putExtra("password",pw));},true);
 }
}
