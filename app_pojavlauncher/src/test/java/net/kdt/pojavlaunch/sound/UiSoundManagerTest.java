package net.kdt.pojavlaunch.sound;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class UiSoundManagerTest {
    @Test public void clampVolumeHandlesOutOfRangeAndNan() {
        assertEquals(0f, UiSoundManager.clampVolume(-1f), 0f);
        assertEquals(0f, UiSoundManager.clampVolume(Float.NaN), 0f);
        assertEquals(0.45f, UiSoundManager.clampVolume(0.45f), 0f);
        assertEquals(1f, UiSoundManager.clampVolume(Float.POSITIVE_INFINITY), 0f);
    }
}
