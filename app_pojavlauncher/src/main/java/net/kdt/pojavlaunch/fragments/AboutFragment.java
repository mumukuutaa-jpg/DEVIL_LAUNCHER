package net.kdt.pojavlaunch.fragments;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.CsLinks;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.ui.CsConfirmDialog;
import net.kdt.pojavlaunch.utils.animation.MotionSpeed;

/**
 * About page for DEVIL LAUNCHER PRO — showcases creator TheDevilOP
 * (Lead Developer / Founder), official community channels, open-source
 * engine lineage (PojavLauncher &amp; Amethyst), and the GPL v3 legal notice.
 */
public class AboutFragment extends Fragment {

    public static final String TAG = "AboutFragment";

    private static final String URL_DISCORD = CsLinks.DISCORD;
    private static final String URL_YOUTUBE = CsLinks.YOUTUBE;
    private static final String URL_GITHUB = CsLinks.GITHUB;

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    public AboutFragment() {
        super(R.layout.fragment_about);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        // Version chip
        TextView versionChip = view.findViewById(R.id.about_version_chip);
        if (versionChip != null) {
            versionChip.setText("v1.0.0");
            versionChip.setOnClickListener(new View.OnClickListener() {
                private int clicks = 0;
                @Override
                public void onClick(View v) {
                    clicks++;
                    if (clicks >= 20) {
                        clicks = 0;
                        Toast.makeText(requireContext(), "FCM Debug Token Unlocked!", Toast.LENGTH_SHORT).show();
                        net.kdt.pojavlaunch.remote.CsFirebaseMessagingService.showFcmTokenDebugDialog(requireActivity());
                    }
                }
            });
        }

        // Back button
        View back = view.findViewById(R.id.about_back_button);
        if (back != null) {
            UiMotion.pressFeedback(back);
            back.setOnClickListener(v -> navigateBack());
        }
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new androidx.activity.OnBackPressedCallback(true) {
                    @Override public void handleOnBackPressed() { navigateBack(); }
                });

        // Official Channels
        wireLink(view, R.id.about_link_discord, URL_DISCORD);
        wireLink(view, R.id.about_link_youtube, URL_YOUTUBE);
        wireLink(view, R.id.about_link_github, URL_GITHUB);

        // Founder card quick social buttons
        wireLink(view, R.id.about_founder_youtube, URL_YOUTUBE);
        wireLink(view, R.id.about_founder_discord, URL_DISCORD);

        // Official Website — currently In Progress
        View websiteRow = view.findViewById(R.id.about_link_website);
        if (websiteRow != null) {
            UiMotion.pressFeedback(websiteRow);
            websiteRow.setOnClickListener(v -> showWebsiteInProgressDialog());
        }

        // ── Entrance choreography (no-op when animations are turned off) ──
        if (MotionSpeed.isEnabled()) {
            view.post(() -> {
                if (!isAdded() || isRemoving()) return;
                View heroCard = view.findViewById(R.id.about_hero_card);
                if (heroCard != null) {
                    heroCard.setAlpha(0f);
                    heroCard.setScaleX(0.92f);
                    heroCard.setScaleY(0.92f);
                    heroCard.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration((long) (380 * MotionSpeed.factor()))
                            .setInterpolator(new android.view.animation.OvershootInterpolator(1.15f))
                            .start();
                }
                View logo = view.findViewById(R.id.about_cs_logo);
                if (logo != null) UiMotion.popIn(logo);

                cascade(view.findViewById(R.id.about_credits_heading), 80);
                cascade(view.findViewById(R.id.about_founder_card), 130);
                cascade(view.findViewById(R.id.about_pojav_card), 200);
                cascade(view.findViewById(R.id.about_amethyst_card), 260);
                cascade(view.findViewById(R.id.about_links_heading), 220);
                cascade(view.findViewById(R.id.about_link_discord), 270);
                cascade(view.findViewById(R.id.about_link_youtube), 315);
                cascade(view.findViewById(R.id.about_link_website), 360);
                cascade(view.findViewById(R.id.about_link_github), 405);
                cascade(view.findViewById(R.id.about_legal_heading), 450);
                cascade(view.findViewById(R.id.about_legal_card), 500);

                mHandler.postDelayed(() -> typewriter(
                        view.findViewById(R.id.about_legal_text),
                        getString(R.string.cs_about_legal_text)), 820);
            });
        } else {
            TextView legal = view.findViewById(R.id.about_legal_text);
            if (legal != null) legal.setText(getString(R.string.cs_about_legal_text));
        }
    }

    private void showWebsiteInProgressDialog() {
        if (!isAdded()) return;
        new CsConfirmDialog(requireContext())
                .kicker("DEVIL LAUNCHER PRO")
                .title(getString(R.string.cs_about_website_wip_title))
                .message(getString(R.string.cs_about_website_wip_message))
                .detail("STATUS  ·  IN PROGRESS")
                .icon(R.drawable.ic_website_orbit)
                .cancelLabel("Close")
                .primary("Join Discord", () -> openExternalUrl(URL_DISCORD))
                .show();
    }

    private void openExternalUrl(@NonNull String url) {
        if (!isAdded()) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            Tools.showError(requireContext(), t);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mHandler.removeCallbacksAndMessages(null);
    }

    /** Reveals the legal notice word-by-word like it is being typed. */
    private void typewriter(@Nullable TextView tv, @NonNull String fullText) {
        if (tv == null || !isAdded()) return;
        final String[] words = fullText.split(" ");
        tv.setText("");
        tv.setVisibility(View.VISIBLE);
        final long stepMs = Math.max(8L, MotionSpeed.scale(16L));
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            final int idx = i;
            mHandler.postDelayed(() -> {
                if (!isAdded()) return;
                if (idx > 0) sb.append(" ");
                sb.append(words[idx]);
                tv.setText(sb.toString());
            }, stepMs * (idx + 1));
        }
    }

    private void cascade(@Nullable View v, long delayMs) {
        if (v == null) return;
        v.setAlpha(0f);
        v.setTranslationY(16f * getResources().getDisplayMetrics().density);
        v.animate().alpha(1f).translationY(0f)
                .setStartDelay(MotionSpeed.scale(delayMs))
                .setDuration(MotionSpeed.scale(280L))
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f))
                .start();
    }

    private void wireLink(@NonNull View root, int id, final String url) {
        View row = root.findViewById(id);
        if (row == null) return;
        UiMotion.pressFeedback(row);
        row.setOnClickListener(v -> openExternalUrl(url));
    }

    private void navigateBack() {
        Fragment parent = getParentFragment();
        if (parent instanceof MainMenuFragment) {
            ((MainMenuFragment) parent).refreshHomeState();
        } else if (parent != null) {
            parent.getChildFragmentManager().popBackStackImmediate();
        } else {
            Tools.removeCurrentFragment(requireActivity());
        }
    }
}
