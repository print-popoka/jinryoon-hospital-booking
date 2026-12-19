package com.example.hospitalbooking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * 조건 9 (2026-09-10 개정): DefectFlags 는 아홉 개이고 전부 BuildConfig.DEFECTS_ON 으로 시작한다.
 * base 플레이버에서는 전부 false, before 플레이버에서는 전부 true. 같은 테스트가 두 플레이버에서 돈다.
 */
public class DefectFlagsTest {

    @Test
    public void nineFlagsAllStartAtTheFlavourDefault() throws Exception {
        int count = 0;
        for (Field f : DefectFlags.class.getDeclaredFields()) {
            if (!f.getName().startsWith("D")) {
                continue;
            }
            assertTrue(f.getName() + " must be public static", Modifier.isPublic(f.getModifiers())
                    && Modifier.isStatic(f.getModifiers()));
            assertTrue(f.getName() + " must be boolean", f.getType() == boolean.class);
            assertEquals(f.getName() + " must start at BuildConfig.DEFECTS_ON", BuildConfig.DEFECTS_ON, f.getBoolean(null));
            count++;
        }
        assertEquals("사전고정 02 의 아홉 개", 9, count);
    }
}
