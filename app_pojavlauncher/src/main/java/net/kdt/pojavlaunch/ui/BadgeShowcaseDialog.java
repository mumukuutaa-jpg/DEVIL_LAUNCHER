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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.remote.FirebaseRoleManager;

import java.util.List;
import java.lang.ref.WeakReference;
import android.os.Handler;
import android.os.Looper;

/**
 * DEVIL LAUNCHER PRO — badge collection showcase.
 *
 * <p>Legacy event badges are shown only to owners and cannot be claimed.</p>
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

        final FirebaseRoleManager.BadgeCollection[] collectionRef =
                new FirebaseRoleManager.BadgeCollection[1];
        final Runnable[] renderer = new Runnable[1];

        renderer[0] = () -> {
            if (activity.isFinishing() || activity.isDestroyed() || !dialog.isShowing()) return;
            FirebaseRoleManager.BadgeCollection collection = collectionRef[0];
            if (collection == null) return;
            List<RoleBadgeUi.BadgeDef> catalog = RoleBadgeUi.catalog();
            int ownedCount = 0, visibleCount = 0;
            for (RoleBadgeUi.BadgeDef def : catalog) {
                boolean owned = collection.hasBadge(def.id);
                if (!net.kdt.pojavlaunch.remote.BadgeInventory.isVisibleInCatalog(
                        FirebaseRoleManager.BADGE_XMAS_2026.equals(def.id), owned)) continue;
                visibleCount++;
                if (owned) ownedCount++;
            }
            count.setText(activity.getString(R.string.badge_showcase_count, ownedCount, visibleCount));
            status.setVisibility(View.GONE);
            list.removeAllViews();
            LayoutInflater inflater = LayoutInflater.from(activity);
            for (RoleBadgeUi.BadgeDef def : catalog) {
                boolean owned = collection.hasBadge(def.id);
                boolean legacy = FirebaseRoleManager.BADGE_XMAS_2026.equals(def.id);
                if (!net.kdt.pojavlaunch.remote.BadgeInventory.isVisibleInCatalog(legacy, owned)) continue;
                View row = inflater.inflate(R.layout.item_badge_showcase, list, false);
                ImageView icon = row.findViewById(R.id.ibs_icon);
                TextView name = row.findViewById(R.id.ibs_name);
                TextView desc = row.findViewById(R.id.ibs_desc);
                TextView state = row.findViewById(R.id.ibs_status);
                TextView action = row.findViewById(R.id.ibs_action);
                RoleBadgeUi.applyBadge(icon, def.id);
                name.setText(def.label);
                desc.setText(def.description);
                icon.setAlpha(owned ? 1f : 0.35f);
                state.setText(legacy ? (collection.xmasEnabled ? "EQUIPPED" : "DISABLED")
                        : owned ? activity.getString(R.string.badge_owned) : activity.getString(R.string.badge_locked));
                state.setTextColor(owned ? 0xFFFFD166 : 0xFFAE969D);
                action.setVisibility(View.GONE);
                if (legacy && isSelf) {
                    action.setVisibility(View.VISIBLE);
                    action.setText(collection.xmasEnabled ? "DISABLE" : "EQUIP");
                    action.setOnClickListener(v -> {
                        action.setEnabled(false);
                        state.setText("SAVING…");
                        boolean next = !collection.xmasEnabled;
                        FirebaseRoleManager.setXmasBadgeEnabled(targetUid, collection, next,
                                new VisibilityCallback(activity, dialog, action, state, collection,
                                        next, targetUid, renderer[0], onBadgesChanged));
                        final WeakReference<TextView> actionRef = new WeakReference<>(action);
                        final WeakReference<TextView> stateRef = new WeakReference<>(state);
                        final WeakReference<AlertDialog> dialogRef = new WeakReference<>(dialog);
                        action.postDelayed(() -> {
                            TextView pendingAction = actionRef.get();
                            TextView pendingState = stateRef.get();
                            AlertDialog active = dialogRef.get();
                            if (pendingAction != null && pendingState != null && active != null
                                    && !pendingAction.isEnabled() && active.isShowing())
                                pendingState.setText("WAITING FOR CONNECTION");
                        }, 8000L);
                    });
                }
                list.addView(row);
            }
        };

        // The dialog owns its UI callbacks only until dismissal; queued Firebase writes
        // hold weak references and therefore cannot keep a destroyed Activity alive.
        dialog.setOnDismissListener(ignored -> {
            renderer[0] = null;
        });
        try { dialog.show(); }
        catch (android.view.WindowManager.BadTokenException e) {
            android.util.Log.w("BadgeShowcase", "Activity is no longer available", e);
            return;
        }
        FirebaseRoleManager.loadBadgeCollection(targetUid, collection -> {
            if (activity.isFinishing() || activity.isDestroyed() || !dialog.isShowing()) return;
            collectionRef[0] = collection;
            renderer[0].run();
        });

        Window window = dialog.getWindow();
        if (window != null) {
            float scale = activity.getResources().getDisplayMetrics().density;
            int width = Math.min(Math.round(430 * scale),
                    Math.round(activity.getResources().getDisplayMetrics().widthPixels * 0.92f));
            window.setLayout(Math.max(width, 1), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
    /** A queued Firebase write must not retain a destroyed Activity or its views. */
    private static final class VisibilityCallback implements FirebaseRoleManager.ActionCallback {
        private final WeakReference<FragmentActivity> activity;
        private final WeakReference<AlertDialog> dialog;
        private final WeakReference<TextView> action, state;
        private final WeakReference<Runnable> renderer, onChanged;
        private final FirebaseRoleManager.BadgeCollection collection;
        private final boolean next;
        private final String uid;
        VisibilityCallback(FragmentActivity activity, AlertDialog dialog, TextView action, TextView state,
                           FirebaseRoleManager.BadgeCollection collection, boolean next, String uid,
                           Runnable renderer, @Nullable Runnable onChanged) {
            this.activity = new WeakReference<>(activity);
            this.dialog = new WeakReference<>(dialog);
            this.action = new WeakReference<>(action);
            this.state = new WeakReference<>(state);
            this.renderer = new WeakReference<>(renderer);
            this.onChanged = new WeakReference<>(onChanged);
            this.collection = collection;
            this.next = next;
            this.uid = uid;
        }
        @Override public void onResult(boolean success, @NonNull String message) {
            new Handler(Looper.getMainLooper()).post(() -> {
                if (success) {
                    collection.xmasEnabled = next;
                    RoleBadgeUi.invalidateCollection(uid);
                }
                FragmentActivity host = activity.get();
                AlertDialog active = dialog.get();
                if (host == null || host.isFinishing() || host.isDestroyed() || active == null || !active.isShowing()) return;
                if (success) {
                    Runnable changed = onChanged.get();
                    if (changed != null) changed.run();
                    Runnable render = renderer.get();
                    if (render != null) render.run();
                } else {
                    TextView button = action.get(), label = state.get();
                    if (button != null) button.setEnabled(true);
                    if (label != null) label.setText(message);
                }
            });
        }
    }

}
