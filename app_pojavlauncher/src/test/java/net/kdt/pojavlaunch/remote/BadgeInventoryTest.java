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
            assertTrue(BadgeInventory.canClaimEvent(owned, 999L, 1000L));
            assertTrue(BadgeInventory.hasBadge(role, Collections.emptyList(), role));
        }
    }

    @Test public void christmasOwnershipAndCutoffControlClaimability() {
        assertTrue(BadgeInventory.hasBadge("TESTER", Collections.singletonList("xmas_2026"), "xmas_2026"));
        assertFalse(BadgeInventory.canClaimEvent(true, 999L, 1000L));
        assertFalse(BadgeInventory.canClaimEvent(false, 1000L, 1000L));
    }
}
