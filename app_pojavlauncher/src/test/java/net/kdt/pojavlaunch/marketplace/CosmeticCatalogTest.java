package net.kdt.pojavlaunch.marketplace;

import org.junit.Test;
import static org.junit.Assert.*;

public class CosmeticCatalogTest {
    @Test public void currentOfferingsHaveFixedPriceAndValidKeys() {
        assertEquals(20000, CosmeticCatalog.PRICE);
        assertTrue(CosmeticCatalog.isPurchasable(CosmeticCatalog.CURSOR_BUNDLE));
        for (String id : new String[]{"midnight_gold", "obsidian_ice", "cyber_violet", "emerald_dark"})
            assertTrue(CosmeticCatalog.isPurchasable(CosmeticCatalog.themeKey(id)));
    }
    @Test public void defaultAndInvalidKeysAreNotPurchasable() {
        assertFalse(CosmeticCatalog.isPurchasable(CosmeticCatalog.themeKey("default_crimson")));
        assertFalse(CosmeticCatalog.isPurchasable("theme_unknown"));
        assertFalse(CosmeticCatalog.isPurchasable(null));
        assertFalse(CosmeticCatalog.isPurchasable("../cursor_bundle"));
    }
}
