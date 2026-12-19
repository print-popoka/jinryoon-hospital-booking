package com.example.hospitalbooking.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.hospitalbooking.data.model.Department;
import com.example.hospitalbooking.data.model.Hospital;

import org.json.JSONException;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class HospitalDataTest {

    private static final String SMALL_JSON = "{"
            + "\"slotTimes\": [\"09:00\", \"09:30\"],"
            + "\"departments\": [{\"id\": \"internal\", \"name\": \"내과\"}, {\"id\": \"eye\", \"name\": \"안과\"}],"
            + "\"hospitals\": ["
            + "  {\"id\": \"internal-01\", \"departmentId\": \"internal\", \"name\": \"별밭내과의원\","
            + "   \"doctorName\": \"김하늘\", \"distanceKm\": 1.2,"
            + "   \"closedDayOffsets\": [1, 2], \"fullSlots\": {\"0\": [\"09:00\"]}},"
            + "  {\"id\": \"eye-01\", \"departmentId\": \"eye\", \"name\": \"달빛안과의원\","
            + "   \"doctorName\": \"이서준\", \"distanceKm\": 0.4,"
            + "   \"closedDayOffsets\": [], \"fullSlots\": {}}"
            + "]}";

    @Test
    public void parse_readsDepartmentsInFileOrder() throws JSONException {
        HospitalData data = HospitalData.parse(SMALL_JSON);

        List<Department> departments = data.departments();
        assertEquals(2, departments.size());
        assertEquals("internal", departments.get(0).id());
        assertEquals("내과", departments.get(0).name());
        assertEquals("안과", departments.get(1).name());
    }

    @Test
    public void parse_readsHospitalFieldsClosedDaysAndFullSlots() throws JSONException {
        HospitalData data = HospitalData.parse(SMALL_JSON);

        Hospital h = data.findHospital("internal-01");
        assertNotNull(h);
        assertEquals("별밭내과의원", h.name());
        assertEquals("김하늘", h.doctorName());
        assertEquals("internal", h.departmentId());
        assertEquals(1.2, h.distanceKm(), 0.0001);
        assertTrue(h.isClosedOn(1));
        assertTrue(h.isClosedOn(2));
        assertFalse(h.isClosedOn(0));
        assertEquals(new HashSet<>(Arrays.asList("09:00")), h.fullSlotsOn(0));
        assertTrue(h.fullSlotsOn(3).isEmpty());
    }

    @Test
    public void hospitalsIn_returnsOnlyThatDepartment() throws JSONException {
        HospitalData data = HospitalData.parse(SMALL_JSON);

        List<Hospital> eye = data.hospitalsIn("eye");
        assertEquals(1, eye.size());
        assertEquals("eye-01", eye.get(0).id());
        assertTrue(data.hospitalsIn("dental").isEmpty());
    }

    @Test
    public void findHospital_returnsNullForUnknownId() throws JSONException {
        assertNull(HospitalData.parse(SMALL_JSON).findHospital("nope"));
    }

    @Test
    public void findDepartment_returnsDepartmentById() throws JSONException {
        Department d = HospitalData.parse(SMALL_JSON).findDepartment("eye");
        assertNotNull(d);
        assertEquals("안과", d.name());
    }

    @Test(expected = JSONException.class)
    public void parse_rejectsDocumentWithoutHospitals() throws JSONException {
        HospitalData.parse("{\"departments\": [], \"slotTimes\": []}");
    }

    @Test(expected = JSONException.class)
    public void parse_rejectsDuplicateHospitalIds() throws JSONException {
        // 리뷰 지적: 같은 id가 두 번 나오면 findHospital과 hospitalsIn이 다른 병원을 가리키게 된다
        HospitalData.parse("{\"slotTimes\": [\"09:00\"],"
                + "\"departments\": [{\"id\": \"internal\", \"name\": \"내과\"}],"
                + "\"hospitals\": ["
                + "  {\"id\": \"dup\", \"departmentId\": \"internal\", \"name\": \"a\", \"doctorName\": \"a\","
                + "   \"distanceKm\": 1.0, \"closedDayOffsets\": [], \"fullSlots\": {}},"
                + "  {\"id\": \"dup\", \"departmentId\": \"internal\", \"name\": \"b\", \"doctorName\": \"b\","
                + "   \"distanceKm\": 2.0, \"closedDayOffsets\": [], \"fullSlots\": {}}"
                + "]}");
    }

    @Test(expected = JSONException.class)
    public void parse_rejectsEmptySlotTimes() throws JSONException {
        HospitalData.parse("{\"slotTimes\": [], \"departments\": [], \"hospitals\": []}");
    }

    // ---------- 실제 assets/hospitals.json 검증 (명세 5.1, 4.2) ----------

    private static HospitalData realAsset() throws IOException, JSONException {
        Path p = Paths.get("src/main/assets/hospitals.json");
        if (!Files.exists(p)) {
            p = Paths.get("app/src/main/assets/hospitals.json");
        }
        return HospitalData.parse(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
    }

    @Test
    public void asset_hasTheSixDepartmentsFromTheSpecInOrder() throws Exception {
        List<Department> ds = realAsset().departments();
        List<String> names = Arrays.asList("내과", "정형외과", "이비인후과", "안과", "피부과", "치과");
        assertEquals(names.size(), ds.size());
        for (int i = 0; i < names.size(); i++) {
            assertEquals(names.get(i), ds.get(i).name());
        }
    }

    @Test
    public void asset_hasAtLeastTwelveHospitalsPerDepartment() throws Exception {
        HospitalData data = realAsset();
        for (Department d : data.departments()) {
            assertTrue(d.name() + " needs >= 12 hospitals", data.hospitalsIn(d.id()).size() >= 12);
        }
    }

    @Test
    public void asset_hospitalIdsAndNamesAreUnique() throws Exception {
        HospitalData data = realAsset();
        Set<String> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        for (Department d : data.departments()) {
            for (Hospital h : data.hospitalsIn(d.id())) {
                assertTrue("duplicate id " + h.id(), ids.add(h.id()));
                assertTrue("duplicate name " + h.name(), names.add(h.name()));
            }
        }
    }

    @Test
    public void asset_slotTimesAreEighteenHalfHoursFrom0900To1730() throws Exception {
        List<String> slots = realAsset().slotTimes();
        assertEquals(18, slots.size());
        assertEquals("09:00", slots.get(0));
        assertEquals("17:30", slots.get(17));
    }

    @Test
    public void asset_neverMarksEverySlotOfADayAsFull() throws Exception {
        // 선택 가능한데 슬롯이 하나도 없는 날은 심지 않은 결함이 된다 (명세 4.2 S3, S4)
        HospitalData data = realAsset();
        int total = data.slotTimes().size();
        for (Department d : data.departments()) {
            for (Hospital h : data.hospitalsIn(d.id())) {
                for (int off = 0; off < 60; off++) {
                    assertTrue(h.id() + " day " + off + " is fully booked", h.fullSlotsOn(off).size() < total);
                }
            }
        }
    }

    @Test
    public void scenario_matchesAndroidClockAndEveryHospitalSchedule() throws Exception {
        Path p = Paths.get("src/main/assets/scenario_r2.json");
        if (!Files.exists(p)) p = Paths.get("app/src/main/assets/scenario_r2.json");
        org.json.JSONObject scenario = new org.json.JSONObject(
                new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
        assertEquals(ScenarioClock.VERSION, scenario.getString("version"));
        assertEquals(ScenarioClock.now().toLocalDate().toString(), scenario.getString("today"));
        assertEquals(ScenarioClock.now().toLocalTime().toString(), scenario.getString("time"));
        assertEquals("Asia/Seoul", scenario.getString("timezone"));
        org.json.JSONObject profiles = scenario.getJSONObject("profiles");
        HospitalData data = realAsset();
        int count = 0;
        for (Department department : data.departments()) {
            for (Hospital hospital : data.hospitalsIn(department.id())) {
                assertEquals(hospital.id(), !hospital.isClosedOn(1),
                        profiles.getJSONObject(hospital.id()).getBoolean("weekend"));
                count++;
            }
        }
        assertEquals(count, profiles.length());
    }
}
