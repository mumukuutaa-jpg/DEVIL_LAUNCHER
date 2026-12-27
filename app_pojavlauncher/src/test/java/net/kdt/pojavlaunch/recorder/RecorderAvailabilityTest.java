package net.kdt.pojavlaunch.recorder;

import org.junit.Test;
import static org.junit.Assert.assertFalse;

public class RecorderAvailabilityTest {
    @Test public void recorderRemainsLocked() {
        assertFalse(RecorderAvailability.isAvailable());
    }
}
