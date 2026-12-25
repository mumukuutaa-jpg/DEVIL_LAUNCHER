package net.kdt.pojavlaunch.marketplace;

import android.content.Context;
import androidx.annotation.NonNull;

/** One purchase unlocks both Cursor Studio and all Marketplace cursor presets. */
public final class CursorEntitlement {
    private CursorEntitlement() { }
    public static boolean canEquip(@NonNull Context context) {
        return CosmeticEntitlements.owns(context, CosmeticCatalog.CURSOR_BUNDLE);
    }
}
