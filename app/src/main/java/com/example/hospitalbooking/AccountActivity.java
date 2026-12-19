package com.example.hospitalbooking;
import android.content.Intent;
import android.os.Bundle;
import com.example.hospitalbooking.data.LocalAccountStore;
import com.example.hospitalbooking.lab.ResearchSessionController;
/** Account experience is outside RESEARCH; never construct its controls for a research run. */
public abstract class AccountActivity extends ServiceActivity {
 protected LocalAccountStore account;
 protected static boolean experienceAllowed(){ResearchSessionController.Resolution r=ResearchSessionController.get().resolution();return r.mode==ResearchSessionController.Mode.DEMO&&!"running".equals(r.phase);}
 @Override protected void onCreate(Bundle state){super.onCreate(state);account=new LocalAccountStore(this);}
 protected boolean accountPage(int root,String title){if(!experienceAllowed()){finish();return false;}page(root,title);return true;}
 protected void home(){startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));finish();}
}
