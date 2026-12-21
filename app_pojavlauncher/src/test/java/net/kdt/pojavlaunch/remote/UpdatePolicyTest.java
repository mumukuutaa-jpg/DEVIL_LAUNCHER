package net.kdt.pojavlaunch.remote;

import org.junit.Test;
import static org.junit.Assert.*;

public class UpdatePolicyTest {
    @Test public void comparesNumericSegmentsNotStrings() {
        assertTrue(UpdatePolicy.compare("1.0.6", "1.0.7") < 0);
        assertTrue(UpdatePolicy.compare("1.0.9", "1.0.10") < 0);
        assertTrue(UpdatePolicy.compare("2.0.0", "1.99.99") > 0);
        assertEquals(Integer.valueOf(0), UpdatePolicy.compare("v1.0.6+build.2", "1.0.6+build.3"));
    }

    @Test public void semverPrereleaseOrderAndMalformedValues() {
        assertTrue(UpdatePolicy.compare("1.0.6-rc.2", "1.0.6-rc.10") < 0);
        assertTrue(UpdatePolicy.compare("1.0.6-rc.1", "1.0.6") < 0);
        assertNull(UpdatePolicy.compare("1.0.6-01", "1.0.7"));
        assertNull(UpdatePolicy.compare("garbage", "1.0.7"));
        assertNull(UpdatePolicy.compare("1.0.6", ""));
        assertTrue(UpdatePolicy.compare("1.0.6", "1.0.9999999999999999999999") < 0);
    }

    @Test public void optionalAndForcedWarnings() {
        UpdatePolicy.Decision optional = UpdatePolicy.evaluate("1.0.6", "1.0.7", "1.0.6", false);
        assertTrue(optional.show); assertFalse(optional.required);
        UpdatePolicy.Decision forced = UpdatePolicy.evaluate("1.0.6", "1.0.7", "1.0.6", true);
        assertTrue(forced.show); assertTrue(forced.required);
        UpdatePolicy.Decision belowMinimum = UpdatePolicy.evaluate("1.0.6", "", "1.0.7", false);
        assertTrue(belowMinimum.show); assertTrue(belowMinimum.required);
    }

    @Test public void upToDateAndInvalidRemoteNeverBlock() {
        assertFalse(UpdatePolicy.evaluate("1.0.6", "1.0.6", "1.0.6", true).show);
        assertFalse(UpdatePolicy.evaluate("1.0.6", "invalid", "", true).show);
        assertFalse(UpdatePolicy.evaluate("invalid", "1.0.7", "1.0.7", true).show);
    }
}
