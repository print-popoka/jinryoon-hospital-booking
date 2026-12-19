package com.example.hospitalbooking.data;
import java.time.LocalDateTime;
/** R2 scenario time, not log/latency time. Identical across groups and wall-clock dates. */
public final class ScenarioClock {
    private ScenarioClock() {}
    public static final String VERSION="r2_20260925_v1";
    public static LocalDateTime now() { return LocalDateTime.of(2026,9,25,9,0); }
}
