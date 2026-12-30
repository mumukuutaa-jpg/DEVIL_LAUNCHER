package net.kdt.pojavlaunch.performance;
import org.junit.Test;
import static org.junit.Assert.*;
public class PresetProfileTest {
    @Test public void retainsExistingPresetValues() {
        assertEquals("low",PresetProfile.forIndex(0).key);
        assertEquals(1536,PresetProfile.LOW.requestedRam(4000,4000));
        assertEquals(85,PresetProfile.MEDIUM.resolution);
        assertEquals(PerformanceMode.MAXIMUM,PresetProfile.HIGH.mode);
        assertEquals(4096,PresetProfile.HIGH.requestedRam(3072,4096));
    }
}
