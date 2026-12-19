package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class AccountSettingsActivity extends AccountActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);page(R.id.account_settings_root,"설정과 서비스 안내");heading("진료온");
 section("서비스 안내","병원·의사·예약은 모두 가상입니다. 실제 의료기관에 접수하거나 결제하지 않습니다.");
 section("일정 기준","가상 오늘: 2026년 9월 25일 오전 9시\n대기 인원과 진료 정보는 고정된 자료입니다.");
 if(experienceAllowed()&&account.exists()){
 button(R.id.settings_logout,"로그아웃",()->{account.logout();home();},false);
 LinearLayout confirmation=new LinearLayout(this);confirmation.setOrientation(LinearLayout.VERTICAL);confirmation.setVisibility(android.view.View.GONE);
 button(R.id.settings_delete_expand,"체험 계정 삭제 안내",()->confirmation.setVisibility(android.view.View.VISIBLE),false);
 content.addView(confirmation); // 확인 영역은 안내 버튼 바로 아래에 펼친다
 TextView explanation=new TextView(this);explanation.setText("이 기기의 체험 계정만 삭제합니다. 예약 기록과 연구 자료는 삭제하지 않습니다.");explanation.setTextSize(16);confirmation.addView(explanation);
 android.view.View yes=destructive(R.id.settings_delete_confirm,"체험 계정 삭제",()->{account.delete();home();});content.removeView(yes);confirmation.addView(yes);
 android.view.View no=button(R.id.settings_delete_cancel,"계정 유지",()->confirmation.setVisibility(android.view.View.GONE),false);content.removeView(no);confirmation.addView(no);
 }
 }
}
