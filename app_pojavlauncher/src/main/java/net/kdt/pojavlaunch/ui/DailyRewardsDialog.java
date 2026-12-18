package net.kdt.pojavlaunch.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import com.google.firebase.database.ValueEventListener;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.marketplace.FirebaseMarketplaceRepository;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;

import java.util.Locale;

/**
 * DEVIL LAUNCHER PRO — v1.0.4 Daily Rewards dialog.
 *
 * <p>Live view of {@code users/{uid}/daily_rewards} and the canonical
 * {@code users/{uid}/profile/coins} wallet. 7-day repeating curve,
 * once per 24 hours, streak resets to Day 1 after 48 hours. Both the streak
 * coins and the Coin Shop wallet are written in one transaction by the
 * repository, so the balance shown here is the real spendable balance.</p>
 */
public final class DailyRewardsDialog {

    private DailyRewardsDialog() { }

    public static void show(@NonNull FragmentActivity activity,
                            @Nullable Runnable onOpenShop) {
        View root = LayoutInflater.from(activity).inflate(R.layout.dialog_daily_rewards, null);
        AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        }

        TextView balance = root.findViewById(R.id.dr_balance);
        TextView streak = root.findViewById(R.id.dr_streak);
        TextView next = root.findViewById(R.id.dr_next);
        TextView status = root.findViewById(R.id.dr_status);
        TextView claim = root.findViewById(R.id.dr_claim);
        View shop = root.findViewById(R.id.dr_shop);
        View close = root.findViewById(R.id.dr_close);

        UiMotion.pressFeedback(claim, shop, close);

        final FirebaseSocialManager.Identity id;
        try {
            id = FirebaseMarketplaceRepository.identity(activity);
        } catch (Throwable t) {
            Toast.makeText(activity, "Offline: rewards unavailable", Toast.LENGTH_SHORT).show();
            return;
        }

        final ValueEventListener[] listener = new ValueEventListener[1];
        listener[0] = FirebaseMarketplaceRepository.observeDaily(id.uid,
                new FirebaseMarketplaceRepository.DailyListener() {
                    @Override public void onState(@NonNull FirebaseMarketplaceRepository.DailyState state) {
                        balance.setText(String.format(Locale.US, "%,d", state.coins) + " COINS");
                        streak.setText("DAY " + state.nextStreak + "  ·  STREAK " + state.streakCount);
                        next.setText("Next reward: +" + state.nextReward + " coins"
                                + (state.streakResets ? "  (streak restarts)" : ""));
                        claim.setEnabled(state.canClaim);
                        claim.setAlpha(state.canClaim ? 1f : 0.5f);
                        if (state.canClaim) {
                            status.setText("Ready to claim");
                            claim.setText("CLAIM +" + state.nextReward);
                        } else {
                            status.setText(cooldownLabel(state));
                            claim.setText("CLAIMED TODAY");
                        }
                    }

                    @Override public void onError(@NonNull String message) {
                        status.setText("Offline: " + message);
                        claim.setEnabled(false);
                    }
                });

        claim.setOnClickListener(v -> FirebaseMarketplaceRepository.claimDaily(id.uid,
                new FirebaseMarketplaceRepository.ClaimCallback() {
                    @Override public void onClaimed(int day, int reward, long newBalance) {
                        Toast.makeText(activity, "Day " + day + " claimed: +" + reward
                                + " coins", Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                    }

                    @Override public void onError(@NonNull String message) {
                        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
                    }
                }));

        shop.setOnClickListener(v -> {
            dialog.dismiss();
            if (onOpenShop != null) onOpenShop.run();
        });
        close.setOnClickListener(v -> dialog.dismiss());

        dialog.setOnDismissListener(d -> {
            if (listener[0] != null) {
                FirebaseMarketplaceRepository.removeDailyListener(id.uid, listener[0]);
                listener[0] = null;
            }
        });
        dialog.show();
    }

    /** Avoids "~0h": shows "Ready soon" or minutes when under one hour. */
    @NonNull
    private static String cooldownLabel(@NonNull FirebaseMarketplaceRepository.DailyState state) {
        long ms = state.millisUntilClaim > 0L
                ? state.millisUntilClaim
                : Math.max(0L, state.hoursUntilClaim) * 60L * 60L * 1000L;
        if (ms <= 0L) return "Ready soon";
        if (ms < 60L * 1000L) return "Ready soon";
        if (ms < 60L * 60L * 1000L) {
            return "Come back in ~" + ((ms + 59999L) / 60000L) + "m";
        }
        return "Come back in ~" + ((ms + 3599999L) / 3600000L) + "h";
    }
}
