package net.kdt.pojavlaunch.remote;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Combines the current role with independent permanent badge unlocks. */
public final class BadgeInventory {
    private BadgeInventory() { }

    /** Role ownership never implies ownership of a different collectible badge. */
    public static boolean hasBadge(String role, List<String> unlocked, String id) {
        return id != null && !id.isEmpty() && (id.equals(role) || unlocked.contains(id));
    }

    /** Only an unowned event badge inside its availability window can be claimed. */
    public static boolean canClaimEvent(boolean owned, long now, long availableUntil) {
        return !owned && now < availableUntil;
    }

    public static List<String> owned(String role, List<String> unlocked) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (role != null && !role.isEmpty()) ids.add(role);
        for (String id : unlocked) {
            if (id != null && !id.isEmpty()) ids.add(id);
        }
        return new ArrayList<>(ids);
    }
}
