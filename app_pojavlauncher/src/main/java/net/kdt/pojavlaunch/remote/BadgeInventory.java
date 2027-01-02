package net.kdt.pojavlaunch.remote;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** Combines the current role with independent permanent badge unlocks. */
public final class BadgeInventory {
    private BadgeInventory() { }

    /** Role ownership never implies ownership of a different collectible badge. */
    public static boolean hasBadge(String role, List<String> unlocked, String id) {
        return id != null && !id.isEmpty() && (id.equals(role) || (unlocked != null && unlocked.contains(id)));
    }

    /** Legacy collectibles are hidden from catalogs unless already owned. */
    public static boolean isVisibleInCatalog(boolean legacy, boolean owned) {
        return !legacy || owned;
    }

    /** Reject explicit false/empty unlock entries while retaining legacy metadata maps. */
    public static boolean hasUnlockValue(Object value) {
        if (value == null) return false;
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).doubleValue() > 0;
        if (value instanceof String) {
            String text = ((String) value).trim();
            return !text.isEmpty() && !"false".equalsIgnoreCase(text) && !"0".equals(text);
        }
        if (value instanceof java.util.Map) return !((java.util.Map<?, ?>) value).isEmpty();
        return false;
    }

    public static List<String> owned(String role, List<String> unlocked) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (role != null && !role.isEmpty()) ids.add(role);
        if (unlocked != null) for (String id : unlocked) {
            if (id != null && !id.isEmpty()) ids.add(id);
        }
        return new ArrayList<>(ids);
    }

    /** Visibility is independent of permanent ownership. */
    public static List<String> displayed(String role, List<String> unlocked, String legacyId, boolean enabled) {
        List<String> result = owned(role, unlocked);
        if (!enabled && legacyId != null) result.remove(legacyId);
        return result;
    }
}
