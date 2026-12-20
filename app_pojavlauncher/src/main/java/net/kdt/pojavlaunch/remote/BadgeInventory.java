package net.kdt.pojavlaunch.remote;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Combines the current role with independent permanent badge unlocks. */
public final class BadgeInventory {
    private BadgeInventory() { }

    public static List<String> owned(String role, List<String> unlocked) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (role != null && !role.isEmpty()) ids.add(role);
        for (String id : unlocked) {
            if (id != null && !id.isEmpty()) ids.add(id);
        }
        return new ArrayList<>(ids);
    }
}
