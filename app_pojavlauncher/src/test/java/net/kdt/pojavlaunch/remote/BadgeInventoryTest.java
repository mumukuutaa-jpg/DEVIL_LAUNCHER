package net.kdt.pojavlaunch.remote;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BadgeInventoryTest {
    @Test public void memberAndChristmasRemainOwnedTogether() {
        assertEquals(Arrays.asList("MEMBER", "xmas_2026"),
                BadgeInventory.owned("MEMBER", Collections.singletonList("xmas_2026")));
    }

    @Test public void multipleUnlocksAreOrderedAndDeduplicated() {
        assertEquals(Arrays.asList("VIP", "xmas_2026", "other"),
                BadgeInventory.owned("VIP", Arrays.asList("VIP", "xmas_2026", "other", "xmas_2026")));
    }

    @Test public void noUnlocksKeepsTheRole() {
        assertEquals(Collections.singletonList("MEMBER"),
                BadgeInventory.owned("MEMBER", Collections.emptyList()));
    }

    @Test public void roleAloneDoesNotOwnOrBlockChristmas() {
        for (String role : Arrays.asList("MEMBER", "TESTER")) {
            boolean owned = BadgeInventory.hasBadge(role, Collections.emptyList(), "xmas_2026");
            assertFalse(owned);
            assertFalse(BadgeInventory.isVisibleInCatalog(true, owned));
            assertTrue(BadgeInventory.hasBadge(role, Collections.emptyList(), role));
        }
    }

    @Test public void christmasVisibilityRequiresOwnership() {
        assertTrue(BadgeInventory.hasBadge("TESTER", Collections.singletonList("xmas_2026"), "xmas_2026"));
        assertTrue(BadgeInventory.isVisibleInCatalog(true, true));
        assertFalse(BadgeInventory.isVisibleInCatalog(true, false));
    }
    @Test public void disablingDoesNotRevokeOwnership() {
        java.util.List<String> unlocked = Collections.singletonList("xmas_2026");
        assertEquals(Collections.singletonList("MEMBER"), BadgeInventory.displayed("MEMBER", unlocked, "xmas_2026", false));
        assertTrue(BadgeInventory.hasBadge("MEMBER", unlocked, "xmas_2026"));
        assertEquals(Arrays.asList("MEMBER", "xmas_2026"), BadgeInventory.displayed("MEMBER", unlocked, "xmas_2026", true));
    }
    @Test public void malformedMissingUnlocksFailClosed() {
        assertFalse(BadgeInventory.hasBadge("MEMBER", null, "xmas_2026"));
        assertEquals(Collections.singletonList("MEMBER"), BadgeInventory.owned("MEMBER", null));
        assertTrue(BadgeInventory.isVisibleInCatalog(false, false));
    }
    @Test public void falseOrMalformedLegacyUnlockValuesDoNotGrantOwnership() {
        assertFalse(BadgeInventory.hasUnlockValue(null));
        assertFalse(BadgeInventory.hasUnlockValue(false));
        assertFalse(BadgeInventory.hasUnlockValue(0));
        assertFalse(BadgeInventory.hasUnlockValue("false"));
        assertFalse(BadgeInventory.hasUnlockValue(""));
        assertTrue(BadgeInventory.hasUnlockValue(true));
        assertTrue(BadgeInventory.hasUnlockValue(Collections.singletonMap("id", "xmas_2026")));
    }
}
