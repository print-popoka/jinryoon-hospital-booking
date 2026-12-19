package com.example.hospitalbooking;
import android.os.Bundle;
import android.content.Intent;
import android.text.InputType;
import android.widget.*;
public class MyPageActivity extends AccountActivity {
 private TextView greeting;
 @Override protected void onCreate(Bundle state){super.onCreate(state);page(R.id.mypage_root,"마이");
 boolean signed=experienceAllowed()&&account.signedIn();greeting=text((signed?account.name():"민하진")+"님",27,true);text("내 진료를 한곳에서 관리하세요.",16,false);
 button(R.id.my_profile,"내 정보",()->open(ProfileActivity.class),false);
 button(R.id.my_history,"지난 진료",()->open(VisitHistoryActivity.class),false);
 button(R.id.my_settings,"설정과 서비스 안내",()->open(AccountSettingsActivity.class),false);
 if(experienceAllowed()&&!account.signedIn())button(R.id.my_login,"로그인·회원가입",()->open(LoginActivity.class),true);
 }
 @Override protected void onResume(){super.onResume();if(greeting!=null)greeting.setText((experienceAllowed()&&account.signedIn()?account.name():"민하진")+"님");}
}
