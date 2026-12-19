package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class SignupCompleteActivity extends AccountActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);if(!accountPage(R.id.signup_complete_root,"가입 완료"))return;
 heading(account.name()+"님, 환영해요");text("체험 계정이 준비됐어요. 가까운 병원과 의료진을 살펴보세요.",17,false);
 button(R.id.signup_done_home,"진료온 시작하기",this::home,true);}
}
