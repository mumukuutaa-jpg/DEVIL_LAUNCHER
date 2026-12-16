package net.kdt.pojavlaunch.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.remote.FirebaseRoleManager;

/**
 * Icon-only role badge with a compact dark-crimson tooltip that shows ONLY the
 * badge name and disappears after exactly 2000 ms.
 */
public final class RoleBadgeUi {

    private static final int TAG_UID = R.id.devil_badge_uid;
    private static final int TAG_ROLE = R.id.devil_badge_role;
    private static final long TOOLTIP_MS = 2000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static PopupWindow sTooltip;

    private RoleBadgeUi() { }

    /** Binds a role icon. Pass a known role to avoid a Firebase lookup. */
    public static void bind(@NonNull final ImageView badge,
                            @Nullable String uid,
                            @Nullable String knownRole) {
        final String targetUid = uid == null ? "" : uid.trim();
        badge.setTag(TAG_UID, targetUid);
        badge.setVisibility(View.VISIBLE);
        badge.setScaleType(ImageView.ScaleType.FIT_CENTER);
        badge.setAdjustViewBounds(false);

        final String initial = FirebaseRoleManager.normalizeRole(knownRole);
        apply(badge, initial);

        if (!android.text.TextUtils.isEmpty(targetUid)) {
            FirebaseRoleManager.getRole(targetUid, role -> MAIN.post(() -> {
                if (targetUid.equals(badge.getTag(TAG_UID))) apply(badge, role);
            }));
        }

        badge.setOnClickListener(v -> showTooltip(v, FirebaseRoleManager.normalizeRole(badge.getTag(TAG_ROLE))));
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
        badge.setImageResource(iconFor(normalized));
        badge.setTag(TAG_ROLE, normalized);
        badge.setContentDescription(FirebaseRoleManager.label(normalized));
    }

    private static int iconFor(@NonNull String role) {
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

    private static void showTooltip(@NonNull View anchor, @NonNull String role) {
        dismissTooltip();
        Context context = anchor.getContext();
        TextView text = new TextView(context);
        text.setText(FirebaseRoleManager.label(role));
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
        popup.setElevation(dp(context, 4));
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
        popup.showAsDropDown(anchor, 0, yOffset, Gravity.CENTER_HORIZONTAL);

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
