package net.kdt.pojavlaunch.marketplace;

/** Single fail-closed gate shared by cursor presets and Cursor Studio.
 * No purchase-backed cursor entitlement is currently issued by the backend. */
public final class CursorEntitlement {
    private CursorEntitlement() { }
    public static boolean canEquip() { return false; }
}
