package net.kdt.pojavlaunch.marketplace;

/** Prices and Firebase keys for the currently offered cosmetic purchases. */
public final class CosmeticCatalog {
    public static final String CURSOR_BUNDLE = "cursor_bundle";
    public static final int PRICE = 20000;
    private CosmeticCatalog() { }

    public static String themeKey(String id) { return "theme_" + id; }

    public static boolean isPurchasable(String key) {
        return CURSOR_BUNDLE.equals(key) || "theme_midnight_gold".equals(key)
                || "theme_obsidian_ice".equals(key) || "theme_cyber_violet".equals(key)
                || "theme_emerald_dark".equals(key);
    }
}
