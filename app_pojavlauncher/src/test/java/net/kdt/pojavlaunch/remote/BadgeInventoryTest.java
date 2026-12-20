package net.kdt.pojavlaunch.remote;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.assertEquals;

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
}
