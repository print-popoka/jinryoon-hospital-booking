package com.example.hospitalbooking;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
public class SearchActivity extends ServiceActivity {
 @Override protected void onCreate(Bundle state){super.onCreate(state);page(R.id.search_root,"병원·의료진 검색");heading("어디에서 진료받을까요?");
 EditText q=input(R.id.search_query,"병원, 진료과 또는 의사 이름",InputType.TYPE_CLASS_TEXT);
 button(R.id.search_clear,"검색어 지우기",()->q.setText(""),false);
 button(R.id.search_suggestion,"내과 검색",()->results("내과"),false);
 text("실제 위치를 사용하지 않아요. 가온시의 가상 병원 정보를 검색합니다.",14,false);
 button(R.id.search_submit,"검색",()->{String term=q.getText().toString().trim();if(term.isEmpty()){error("검색어를 입력해 주세요.");return;}results(term);},true);
 }
 private void results(String query){startActivity(new Intent(this,HospitalListActivity.class).putExtra("query",query));}
}
