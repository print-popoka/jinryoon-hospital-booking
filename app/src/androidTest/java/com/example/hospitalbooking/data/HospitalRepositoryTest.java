package com.example.hospitalbooking.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** assets/hospitals.json이 실제 기기에서 읽히는지. */
@RunWith(AndroidJUnit4.class)
public class HospitalRepositoryTest {

    @Test
    public void get_loadsTheSixDepartmentsFromAssets() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        HospitalData data = HospitalRepository.get(context);

        assertEquals(6, data.departments().size());
        assertEquals("내과", data.departments().get(0).name());
        assertTrue(data.hospitalsIn("dental").size() >= 12);
    }

    @Test
    public void get_returnsTheSameParsedInstanceOnRepeatedCalls() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertSame(HospitalRepository.get(context), HospitalRepository.get(context));
    }
}
