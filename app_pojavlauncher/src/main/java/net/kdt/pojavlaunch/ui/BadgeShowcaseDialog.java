package net.kdt.pojavlaunch.ui;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.remote.FirebaseRoleManager;
import net.kdt.pojavlaunch.remote.BadgeInventory;

import java.util.List;

/**
 * DEVIL LAUNCHER PRO — badge collection showcase.
 *
 * <p>Shows every catalog badge with earned / locked / limited-time / expired
 * states. All data is fetched once when the dialog opens; no persistent
 * Firebase listeners are attached. Claiming {@code xmas_2026} uses the
 * server-time enforced transaction in {@link FirebaseRoleManager}.</p>
 */
public final class BadgeShowcaseDialog {

    private BadgeShowcaseDialog() { }

    public static void show(@NonNull FragmentActivity activity,
                            @Nullable String uid,
                            @Nullable String selfUid,
                            @Nullable Runnable onBadgesChanged) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        final String targetUid = uid == null ? "" : uid.trim();
        final boolean isSelf = !targetUid.isEmpty()
                && targetUid.equals(selfUid == null ? "" : selfUid.trim());

        View root = LayoutInflater.from(activity).inflate(R.layout.dialog_badge_showcase, null);
        AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        TextView count = root.findViewById(R.id.bsd_count);
        TextView status = root.findViewById(R.id.bsd_status);
        LinearLayout list = root.findViewById(R.id.bsd_list);
        View close = root.findViewById(R.id.bsd_close);

        UiMotion.pressFeedback(close);
        close.setOnClickListener(v -> dialog.dismiss());

        final boolean[] loaded = new boolean[2];
        final FirebaseRoleManager.BadgeCollection[] collectionRef =
                new FirebaseRoleManager.BadgeCollection[1];
        final long[] serverNowRef = new long[1];
        final Runnable[] renderer = new Runnable[1];

        renderer[0] = () -> {
            FirebaseRoleManager.BadgeCollection collection = collectionRef[0];
            if (!loaded[0] || !loaded[1] || collection == null) return;
            long serverNow = serverNowRef[0];

            List<RoleBadgeUi.BadgeDef> catalog = RoleBadgeUi.catalog();
            int ownedCount = 0;
            for (RoleBadgeUi.BadgeDef def : catalog) {
                if (collection.hasBadge(def.id)) ownedCount++;
            }
            count.setText(activity.getString(R.string.badge_showcase_count,
                    ownedCount, catalog.size()));
            status.setVisibility(View.GONE);
            list.removeAllViews();

            LayoutInflater inflater = LayoutInflater.from(activity);
            for (RoleBadgeUi.BadgeDef def : catalog) {
                View row = inflater.inflate(R.layout.item_badge_showcase, list, false);
                ImageView icon = row.findViewById(R.id.ibs_icon);
                TextView name = row.findViewById(R.id.ibs_name);
                TextView desc = row.findViewById(R.id.ibs_desc);
                TextView state = row.findViewById(R.id.ibs_status);
                TextView action = row.findViewById(R.id.ibs_action);

                icon.setImageResource(def.iconRes);
                name.setText(def.label);
                desc.setText(def.description);
                action.setVisibility(View.GONE);

                boolean owned = collection.hasBadge(def.id);
                if (def.limitedEvent) {
                    if (owned) {
                        icon.setAlpha(1f);
                        state.setText(R.string.badge_owned_permanent);
                        state.setTextColor(0xFFFFD166);
                    } else if (!BadgeInventory.canClaimEvent(owned, serverNow, def.availableUntilMs)) {
                        icon.setAlpha(0.35f);
                        state.setText(R.string.badge_expired);
                        state.setTextColor(0xFFFF9C9C);
                    } else {
                        icon.setAlpha(1f);
                        state.setText(isSelf
                                ? R.string.badge_limited_until
                                : R.string.badge_limited_available);
                        state.setTextColor(0xFF86EFAC);
                        if (isSelf) {
                            action.setVisibility(View.VISIBLE);
                            action.setEnabled(true);
                            action.setAlpha(1f);
                            action.setText(R.string.badge_claim);
                            action.setOnClickListener(v -> {
                                action.setEnabled(false);
                                action.setAlpha(0.55f);
                                action.setText(R.string.badge_claiming);
                                FirebaseRoleManager.claimXmas2026(targetUid,
                                        (success, newlyClaimed, message) -> {
                                            if (activity.isFinishing()
                                                    || activity.isDestroyed()) return;
                                            Toast.makeText(activity, message,
                                                    Toast.LENGTH_LONG).show();
                                            if (success) {
                                                RoleBadgeUi.invalidateCollection(targetUid);
                                                if (!collection.unlocked.contains(
                                                        FirebaseRoleManager.BADGE_XMAS_2026)) {
                                                    collection.unlocked.add(
                                                            FirebaseRoleManager.BADGE_XMAS_2026);
                                                }
                                                if (!collection.featured.contains(
                                                        FirebaseRoleManager.BADGE_XMAS_2026)) {
                                                    collection.featured.add(
                                                            FirebaseRoleManager.BADGE_XMAS_2026);
                                                }
                                                if (onBadgesChanged != null) {
                                                    onBadgesChanged.run();
                                                }
                                                renderer[0].run();
                                            } else {
                                                action.setEnabled(true);
                                                action.setAlpha(1f);
                                                action.setText(R.string.badge_claim);
                                                state.setText(message);
                                                state.setTextColor(0xFFFF9C9C);
                                            }
                                        });
                            });
                        }
                    }
                } else if (owned) {
                    icon.setAlpha(1f);
                    state.setText(R.string.badge_owned);
                    state.setTextColor(0xFF86EFAC);
                } else {
                    icon.setAlpha(0.35f);
                    state.setText(R.string.badge_locked);
                    state.setTextColor(0xFFAE969D);
                }
                list.addView(row);
            }
        };

        // One-shot collection read.
        FirebaseRoleManager.loadBadgeCollection(targetUid, collection -> {
            collectionRef[0] = collection;
            loaded[0] = true;
            renderer[0].run();
        });

        // One-shot server-corrected clock for the limited-time state.
        FirebaseRoleManager.getServerTimeNow(serverNowMs -> {
            serverNowRef[0] = serverNowMs;
            loaded[1] = true;
            renderer[0].run();
        });

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            float scale = activity.getResources().getDisplayMetrics().density;
            int width = Math.min(Math.round(430 * scale),
                    Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.92f));
            window.setLayout(Math.max(width, 1), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
}
