package net.kdt.pojavlaunch.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.remote.FirebaseRoleManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.lang.ref.WeakReference;

/**
 * Icon-only role/collectible badge with a compact dark-crimson tooltip that
 * shows ONLY the badge name and disappears after exactly 2000 ms.
 */
public final class RoleBadgeUi {

    private static final int TAG_UID = R.id.devil_badge_uid;
    private static final int TAG_ROLE = R.id.devil_badge_role;
    private static final long TOOLTIP_MS = 2000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static PopupWindow sTooltip;

    /** Immutable badge definition for the collection showcase. */
    public static final class BadgeDef {
        public final String id;
        public final String label;
        public final String description;
        public final int iconRes;
        public final boolean roleBadge;
        public final boolean limitedEvent;
        public final long availableUntilMs;

        BadgeDef(@NonNull String id, @NonNull String label, @NonNull String description,
                 int iconRes, boolean roleBadge, boolean limitedEvent, long availableUntilMs) {
            this.id = id;
            this.label = label;
            this.description = description;
            this.iconRes = iconRes;
            this.roleBadge = roleBadge;
            this.limitedEvent = limitedEvent;
            this.availableUntilMs = availableUntilMs;
        }
    }

    private static final List<BadgeDef> CATALOG = buildCatalog();

    private static final View.OnClickListener BADGE_CLICK = v -> {
        Object id = v.getTag(TAG_ROLE);
        if (id != null) showBadgeTooltip(v, String.valueOf(id));
    };

    private RoleBadgeUi() { }

    private static List<BadgeDef> buildCatalog() {
        List<BadgeDef> list = new ArrayList<>();
        list.add(new BadgeDef(FirebaseRoleManager.ROLE_FOUNDER, "FOUNDER",
                "Launcher founder role badge.", R.drawable.ic_badge_founder, true, false, 0L));
        list.add(new BadgeDef(FirebaseRoleManager.ROLE_CO_FOUNDER, "CO-FOUNDER",
                "Co-founder role badge.", R.drawable.ic_badge_co_founder, true, false, 0L));
        list.add(new BadgeDef(FirebaseRoleManager.ROLE_DEVELOPER, "DEVELOPER",
                "Launcher developer role badge.", R.drawable.ic_badge_developer, true, false, 0L));
        list.add(new BadgeDef(FirebaseRoleManager.ROLE_VIP, "VIP",
                "VIP community role badge.", R.drawable.ic_badge_vip, true, false, 0L));
        list.add(new BadgeDef(FirebaseRoleManager.ROLE_TESTER, "TESTER",
                "Launcher tester role badge.", R.drawable.ic_badge_tester, true, false, 0L));
        list.add(new BadgeDef(FirebaseRoleManager.ROLE_MEMBER, "MEMBER",
                "Devil Launcher community member badge.", R.drawable.ic_badge_member, true, false, 0L));
        list.add(new BadgeDef(FirebaseRoleManager.BADGE_XMAS_2026, "XMAS 2026",
                "Legacy Winter 2026 badge, permanently owned.",
                R.drawable.ic_badge_xmas_2026, false, true,
                FirebaseRoleManager.XMAS_2026_AVAILABLE_UNTIL_MS));
        return Collections.unmodifiableList(list);
    }

    @NonNull
    public static List<BadgeDef> catalog() {
        return CATALOG;
    }

    @Nullable
    public static BadgeDef badgeDef(@Nullable String badgeId) {
        String id = FirebaseRoleManager.normalizeBadgeId(badgeId);
        for (BadgeDef def : CATALOG) {
            if (def.id.equals(id)) return def;
        }
        return null;
    }

    @NonNull
    public static String labelForBadge(@Nullable String badgeId) {
        BadgeDef def = badgeDef(badgeId);
        if (def != null) return def.label;
        String id = FirebaseRoleManager.normalizeBadgeId(badgeId);
        if (FirebaseRoleManager.isRoleId(id)) return FirebaseRoleManager.label(id);
        return id;
    }

    public static int iconForBadge(@Nullable String badgeId) {
        BadgeDef def = badgeDef(badgeId);
        if (def != null) return def.iconRes;
        String id = FirebaseRoleManager.normalizeBadgeId(badgeId);
        if (FirebaseRoleManager.isRoleId(id)) return iconForRole(id);
        return R.drawable.ic_badge_member;
    }

    // Cache/coalesce one-shot collection reads across messages from the same sender.
    // No persistent Firebase listeners are held by recycled chat rows.
    private static final long COLLECTION_CACHE_MS = 30_000L;
    private static final LruCache<String, CachedCollection> COLLECTIONS = new LruCache<>(128);
    private static final Map<String, List<WeakReference<LinearLayout>>> PENDING = new HashMap<>();

    private static final class CachedCollection {
        final List<String> ids;
        final long loadedAt = SystemClock.elapsedRealtime();
        CachedCollection(List<String> ids) { this.ids = new ArrayList<>(ids); }
    }

    /** Show every owned catalog badge in a friend or chat row; safe when views are recycled. */
    public static void bindCollection(@NonNull LinearLayout strip, @Nullable String uid) {
        final String key = uid == null ? "" : uid.trim();
        strip.setTag(TAG_UID, key);
        renderCollection(strip, Collections.singletonList(FirebaseRoleManager.ROLE_MEMBER));
        if (key.isEmpty()) return;
        CachedCollection cached = COLLECTIONS.get(key);
        if (cached != null && SystemClock.elapsedRealtime() - cached.loadedAt < COLLECTION_CACHE_MS) {
            renderCollection(strip, cached.ids);
            return;
        }
        List<WeakReference<LinearLayout>> waiting = PENDING.get(key);
        if (waiting != null) {
            waiting.add(new WeakReference<>(strip));
            return;
        }
        waiting = new ArrayList<>();
        waiting.add(new WeakReference<>(strip));
        PENDING.put(key, waiting);
        final List<WeakReference<LinearLayout>> request = waiting;
        FirebaseRoleManager.loadBadgeCollection(key, collection -> MAIN.post(() -> {
            if (PENDING.get(key) != request) return;
            PENDING.remove(key);
            List<String> ids = collection.effectiveBadgeIds();
            COLLECTIONS.put(key, new CachedCollection(ids));
            for (WeakReference<LinearLayout> ref : request) {
                LinearLayout target = ref.get();
                if (target != null && key.equals(target.getTag(TAG_UID))) {
                    renderCollection(target, ids);
                }
            }
        }));
    }

    public static void clearCollection(@NonNull LinearLayout strip) {
        strip.setTag(TAG_UID, null);
        strip.removeAllViews();
    }

    public static void invalidateCollection(@Nullable String uid) {
        if (uid == null) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> invalidateCollection(uid));
            return;
        }
        String key = uid.trim();
        COLLECTIONS.remove(key);
        List<WeakReference<LinearLayout>> waiting = PENDING.remove(key);
        if (waiting != null) for (WeakReference<LinearLayout> ref : waiting) {
            LinearLayout strip = ref.get();
            if (strip != null && key.equals(strip.getTag(TAG_UID))) bindCollection(strip, key);
        }
    }

    private static void renderCollection(@NonNull LinearLayout strip, @NonNull List<String> ids) {
        strip.removeAllViews();
        Context context = strip.getContext();
        for (String id : ids) {
            if (badgeDef(id) == null) continue;
            ImageView icon = new ImageView(context);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(context, 16), dp(context, 16));
            params.setMarginEnd(dp(context, 4));
            icon.setLayoutParams(params);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            applyBadge(icon, id);
            strip.addView(icon);
        }
    }

    /** Binds a role icon. Pass a known role to avoid a Firebase lookup. */
    public static void bind(@NonNull final ImageView badge,
                            @Nullable String uid,
                            @Nullable String knownRole) {
        final String targetUid = uid == null ? "" : uid.trim();
        badge.setTag(TAG_UID, targetUid);
        badge.setVisibility(View.VISIBLE);
        badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        badge.setAdjustViewBounds(false);

        final boolean hasKnownRole = !android.text.TextUtils.isEmpty(knownRole);
        final String initial = FirebaseRoleManager.normalizeRole(knownRole);
        apply(badge, initial);

        // Only hit Firebase when the caller did not already know the role;
        // this avoids a one-shot read per RecyclerView bind.
        if (!hasKnownRole && !android.text.TextUtils.isEmpty(targetUid)) {
            FirebaseRoleManager.getRole(targetUid, role -> MAIN.post(() -> {
                if (targetUid.equals(badge.getTag(TAG_UID))) apply(badge, role);
            }));
        }

        badge.setOnClickListener(BADGE_CLICK);
    }

    /** Applies any catalog badge (role or collectible) to an ImageView. */
    public static void applyBadge(@NonNull ImageView badge, @Nullable String badgeId) {
        String normalized = FirebaseRoleManager.normalizeBadgeId(badgeId);
        if (normalized.isEmpty()) normalized = FirebaseRoleManager.ROLE_MEMBER;
        try { badge.setImageResource(iconForBadge(normalized)); }
        catch (RuntimeException e) {
            android.util.Log.w("RoleBadgeUi", "Badge icon unavailable", e);
            try { badge.setImageResource(R.drawable.ic_badge_member); }
            catch (RuntimeException fallbackError) { badge.setImageDrawable(null); }
        }
        badge.setTag(TAG_ROLE, normalized);
        badge.setContentDescription(labelForBadge(normalized));
        badge.setOnClickListener(BADGE_CLICK);
    }

    /** Call from RecyclerView.onViewRecycled to avoid stale icons/listeners. */
    public static void clear(@NonNull ImageView badge) {
        badge.setTag(TAG_UID, null);
        badge.setTag(TAG_ROLE, null);
        badge.setImageDrawable(null);
        badge.setOnClickListener(null);
        dismissTooltip();
    }

    private static void apply(@NonNull ImageView badge, @NonNull String role) {
        String normalized = FirebaseRoleManager.normalizeRole(role);
        if (FirebaseRoleManager.ROLE_PARTNER.equals(normalized)) normalized = FirebaseRoleManager.ROLE_MEMBER;
        try { badge.setImageResource(iconForRole(normalized)); }
        catch (RuntimeException e) {
            android.util.Log.w("RoleBadgeUi", "Role icon unavailable", e);
            badge.setImageDrawable(null);
        }
        badge.setTag(TAG_ROLE, normalized);
        badge.setContentDescription(FirebaseRoleManager.label(normalized));
    }

    private static int iconForRole(@NonNull String role) {
        switch (role) {
            case FirebaseRoleManager.ROLE_FOUNDER:
                return R.drawable.ic_badge_founder;
            case FirebaseRoleManager.ROLE_CO_FOUNDER:
                return R.drawable.ic_badge_co_founder;
            case FirebaseRoleManager.ROLE_DEVELOPER:
                return R.drawable.ic_badge_developer;
            case FirebaseRoleManager.ROLE_PARTNER:
                return R.drawable.ic_badge_partner;
            case FirebaseRoleManager.ROLE_VIP:
                return R.drawable.ic_badge_vip;
            case FirebaseRoleManager.ROLE_TESTER:
                return R.drawable.ic_badge_tester;
            case FirebaseRoleManager.ROLE_MEMBER:
            default:
                return R.drawable.ic_badge_member;
        }
    }

    /** Shows the compact tooltip for any catalog badge id. */
    public static void showBadgeTooltip(@NonNull View anchor, @Nullable String badgeId) {
        showTooltipLabel(anchor, labelForBadge(badgeId));
    }

    private static void showTooltipLabel(@NonNull View anchor, @NonNull String label) {
        dismissTooltip();
        Context context = anchor.getContext();
        TextView text = new TextView(context);
        text.setText(label);
        text.setBackgroundResource(R.drawable.bg_badge_tooltip);
        text.setTextColor(0xFFFFE9EC);
        text.setTextSize(10f);
        text.setPadding(dp(context, 9), dp(context, 5), dp(context, 9), dp(context, 5));
        text.setSingleLine(true);

        PopupWindow popup = new PopupWindow(text,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                false);
        popup.setOutsideTouchable(true);
        popup.setElevation(dp(context, 2));
        sTooltip = popup;

        text.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int popupHeight = text.getMeasuredHeight();
        int spaceAbove = location[1];
        int spaceBelow = context.getResources().getDisplayMetrics().heightPixels
                - (location[1] + anchor.getHeight());
        int yOffset = spaceAbove >= popupHeight + dp(context, 10)
                ? -(popupHeight + anchor.getHeight() + dp(context, 6))
                : anchor.getHeight() + dp(context, 4);
        if (!anchor.isAttachedToWindow()) { sTooltip = null; return; }
        try { popup.showAsDropDown(anchor, 0, yOffset, Gravity.CENTER_HORIZONTAL); }
        catch (RuntimeException e) {
            android.util.Log.w("RoleBadgeUi", "Badge tooltip could not be shown", e);
            sTooltip = null;
            return;
        }

        MAIN.postDelayed(() -> {
            if (sTooltip == popup) dismissTooltip();
        }, TOOLTIP_MS);
    }

    private static void dismissTooltip() {
        if (sTooltip != null) {
            try { sTooltip.dismiss(); } catch (Throwable ignored) { }
            sTooltip = null;
        }
    }

    private static int dp(@NonNull Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
