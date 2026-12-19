package com.example.hospitalbooking.data;

import android.content.Context;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * assets/hospitals.json을 한 번만 읽어 {@link HospitalData}로 들고 있는다.
 *
 * 네트워크 없음(명세 2절). 파일은 앱에 번들되므로 읽기 실패는 프로그래밍 오류다 → 즉시 예외.
 */
public final class HospitalRepository {
    private static final String ASSET_NAME = "hospitals.json";
    private static volatile HospitalData cached;

    private HospitalRepository() {
    }

    public static HospitalData get(Context context) {
        HospitalData data = cached;
        if (data == null) {
            synchronized (HospitalRepository.class) {
                data = cached;
                if (data == null) {
                    data = load(context.getApplicationContext());
                    cached = data;
                }
            }
        }
        return data;
    }

    private static HospitalData load(Context context) {
        try (InputStream in = context.getAssets().open(ASSET_NAME)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) != -1) {
                buf.write(chunk, 0, n);
            }
            return HospitalData.parse(new String(buf.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            throw new IllegalStateException("assets/" + ASSET_NAME + " 을(를) 읽을 수 없다", e);
        }
    }
}
