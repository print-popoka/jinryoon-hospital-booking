package com.example.hospitalbooking.lab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * B 기기 일치 (설계 12절 6항). verification/r2/b_prefix_parity.py 가 실제 기기 main 기록(runner B 켬이 보낸 프레임,
 * B 끔 trace, fixture 채취)을 B 와 같은 정규화로 모으고 Python d3/d5/d7 의 매 prefix 값을 적은 파일을 읽어,
 * Java FrictionMeter 가 모든 prefix 에서 같은 값을 내는지 본다. 합성 fixture 는 FrictionMeterParityTest 가 본다.
 */
public class FrictionMeterDeviceParityTest {

    private static JSONObject deviceCases() throws Exception {
        InputStream in = FrictionMeterDeviceParityTest.class.getClassLoader()
                .getResourceAsStream("lab/shadow_parity/device_cases.json");
        assertNotNull("기기 기록 없음: verification/r2/b_prefix_parity.py 로 만든다", in);
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) {
            buf.write(b, 0, n);
        }
        return new JSONObject(new String(buf.toByteArray(), StandardCharsets.UTF_8));
    }

    @Test
    public void everyDevicePrefixMatchesThePythonPredicates() throws Exception {
        JSONObject fx = deviceCases();
        assertEquals("shadow_parity_device_v1", fx.getString("schema"));
        JSONArray signals = fx.getJSONArray("signals");
        JSONArray cases = fx.getJSONArray("cases");
        assertTrue("기기 기록이 비었다", cases.length() > 0);
        int checked = 0;
        for (int i = 0; i < cases.length(); i++) {
            JSONObject c = cases.getJSONObject(i);
            FrictionMeter meter = new FrictionMeter(c.getString("task"));
            JSONArray frames = c.getJSONArray("frames");
            JSONArray want = c.getJSONArray("expected_prefix");
            assertEquals(c.getString("name"), frames.length(), want.length());
            for (int k = 0; k < frames.length(); k++) {
                meter.accept(StepFrame.parse(frames.getJSONObject(k).toString()));
                FrictionMeter.Result r = meter.result();
                JSONObject prefix = want.getJSONObject(k);
                for (int s = 0; s < signals.length(); s++) {
                    String sig = signals.getString(s);
                    Boolean expected = prefix.isNull(sig) ? null : prefix.getBoolean(sig);
                    assertEquals(c.getString("name") + " 접두 " + (k + 1) + " " + sig, expected, r.fired(sig));
                    checked++;
                }
            }
        }
        assertTrue(checked >= cases.length() * signals.length());
    }
}
