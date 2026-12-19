package com.example.hospitalbooking.data;
import android.content.Context;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
public final class ClinicProfiles {
    private static JSONObject profiles;
    private ClinicProfiles() {}
    public static synchronized JSONObject get(Context context,String id) {
        try {
            if(profiles==null) { try(InputStream in=context.getAssets().open("scenario_r2.json")) {
                ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] b=new byte[4096]; int n;
                while((n=in.read(b))!=-1) out.write(b,0,n);
                profiles=new JSONObject(out.toString(StandardCharsets.UTF_8.name())).getJSONObject("profiles");
            }}
            return profiles.getJSONObject(id);
        } catch(Exception e) { throw new IllegalStateException("R2 병원 자료를 읽을 수 없습니다: "+id,e); }
    }
}
