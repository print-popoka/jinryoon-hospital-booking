package com.example.hospitalbooking;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import com.google.android.material.button.MaterialButton;
import com.example.hospitalbooking.ui.BookingDraft;
/** Shared XML frame; each concrete Activity remains a distinct observed screen. */
public abstract class ServiceActivity extends BaseActivity {
    protected LinearLayout content, footer;
    protected void page(int rootId, String title) {
        setContentViewWithHeader(R.layout.activity_service, 0);
        findViewById(R.id.service_root).setId(rootId);
        setHeaderTitle(title);
        content=findViewById(R.id.service_content); footer=findViewById(R.id.service_footer);
        findViewById(R.id.service_scroll).setContentDescription(title+". 위아래로 스크롤");
    }
    protected int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }
    protected TextView text(String s,int size,boolean bold) {
        TextView v=new TextView(this); v.setText(s); v.setTextSize(size);
        v.setTextColor(getColor(bold?R.color.on_surface:R.color.on_surface_muted));
        if(bold) v.setTypeface(v.getTypeface(),Typeface.BOLD);
        v.setLineSpacing(dp(4),1); v.setPadding(0,dp(6),0,dp(8)); content.addView(v); return v;
    }
    protected void heading(String s) { text(s,27,true); }
    protected void section(String title,String value) { text(title,14,false); TextView v=text(value,18,true); v.setPadding(dp(18),dp(18),dp(18),dp(18)); v.setBackgroundResource(R.drawable.bg_card); }
    /** 하단 고정 버튼만 채운 주 행동이다. 본문 버튼은 테두리만 있는 보조 행동으로 둔다. */
    protected MaterialButton button(int id,String label,Runnable action,boolean fixed) {
        MaterialButton b=fixed?new MaterialButton(this):new MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setId(id); b.setText(label); b.setContentDescription(label);
        b.setTextSize(fixed?18:16); b.setAllCaps(false); b.setMinHeight(dp(56)); b.setCornerRadius(dp(14));
        if(fixed) b.setTypeface(b.getTypeface(),Typeface.BOLD); else { b.setStrokeColorResource(R.color.primary); b.setStrokeWidth(dp(1)); }
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=dp(8); b.setLayoutParams(lp);
        b.setOnClickListener(v->action.run()); (fixed?footer:content).addView(b); return b;
    }
    /** 되돌릴 수 없는 행동(체험 계정 삭제)은 오류 색으로 채운다. */
    protected MaterialButton destructive(int id,String label,Runnable action) {
        MaterialButton b=button(id,label,action,false);
        b.setStrokeWidth(0); b.setBackgroundTintList(ColorStateList.valueOf(getColor(R.color.error)));
        b.setTextColor(getColor(R.color.on_primary)); b.setTypeface(b.getTypeface(),Typeface.BOLD);
        return b;
    }
    protected TextView progress(int id,int current) { TextView v=text("",12,false); v.setId(id); showBookingStep(v,current); return v; }
    protected EditText input(int id,String label,int type) {
        text(label,14,true); EditText v=new EditText(this); v.setId(id); v.setHint(label); v.setContentDescription(label+" 입력란");
        v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        Typeface face=v.getTypeface(); v.setInputType(type); v.setTypeface(face); // 비밀번호 유형이 고정폭 글꼴로 바꾸지 않게 한다
        v.setTextSize(16); v.setMinHeight(dp(56)); v.setPadding(dp(14),dp(12),dp(14),dp(12));
        v.setBackgroundResource(R.drawable.bg_card); content.addView(v,new LinearLayout.LayoutParams(-1,-2)); return v;
    }
    protected void error(String message) { TextView e=findViewById(R.id.service_error); e.setText(message); e.setVisibility(message.isEmpty()?View.GONE:View.VISIBLE); }
    protected void open(Class<?> c) { startActivity(new Intent(this,c)); }
    protected void next(Class<?> c,BookingDraft draft) { startActivity(new Intent(this,c).putExtra(EXTRA_DRAFT,draft)); }
}
