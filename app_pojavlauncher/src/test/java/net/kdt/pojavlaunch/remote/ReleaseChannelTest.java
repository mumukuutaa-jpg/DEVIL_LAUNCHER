package net.kdt.pojavlaunch.remote;
import org.junit.Test;
import static org.junit.Assert.*;
public class ReleaseChannelTest {
    @Test public void invalidValuesRemainStable() {
        assertEquals(ReleaseChannel.BETA,ReleaseChannel.fromKey("BETA"));
        assertEquals(ReleaseChannel.STABLE,ReleaseChannel.fromKey("other"));
        assertEquals(ReleaseChannel.STABLE,ReleaseChannel.fromKey(null));
    }
}
