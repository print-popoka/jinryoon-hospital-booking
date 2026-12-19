package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class TermsActivity extends AccountActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);if(!accountPage(R.id.terms_root,"이용 안내와 동의"))return;
 heading("시작하기 전에 확인해 주세요");
 section("가상 서비스 이용 안내","병원·의사·예약은 연구와 수업을 위한 가상 자료입니다. 실제 진료·문자 발송·결제가 이루어지지 않습니다.");
 section("기기 내 저장 안내","입력한 체험 이름과 계정은 이 기기에만 저장됩니다. 실제 개인정보나 다른 서비스의 비밀번호를 입력하지 마세요.");
 CheckBox service=check(R.id.terms_service,"[필수] 가상 서비스 안내 확인");
 CheckBox privacy=check(R.id.terms_privacy,"[필수] 기기 내 체험 정보 저장 동의");
 check(R.id.terms_optional,"[선택] 체험 안내 동의 (실제 발송 없음)");
 button(R.id.terms_next,"가입 정보 입력",()->{if(!service.isChecked()||!privacy.isChecked()){error("필수 안내 두 항목을 확인해 주세요.");return;}open(SignupActivity.class);},true);
 }
 private CheckBox check(int id,String label){CheckBox c=new CheckBox(this);c.setId(id);c.setText(label);c.setContentDescription(label);c.setMinHeight(dp(56));content.addView(c);return c;}
}
