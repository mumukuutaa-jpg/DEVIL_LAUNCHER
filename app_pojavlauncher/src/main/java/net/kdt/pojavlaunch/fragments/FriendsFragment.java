package net.kdt.pojavlaunch.fragments;

import android.Manifest;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.CsLinks;
import net.kdt.pojavlaunch.MainActivity;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.remote.FirebaseChatManager;
import net.kdt.pojavlaunch.remote.FirebaseRoleManager;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import net.kdt.pojavlaunch.remote.FirebaseWorldInviteManager;
import net.kdt.pojavlaunch.servers.ServerEntry;
import net.kdt.pojavlaunch.servers.ServerHubActivity;
import net.kdt.pojavlaunch.servers.ServerListSync;
import net.kdt.pojavlaunch.servers.ServerPinger;
import net.kdt.pojavlaunch.servers.ServerStore;
import net.kdt.pojavlaunch.theme.ThemeManager;
import net.kdt.pojavlaunch.ui.AvatarThumbLoader;
import net.kdt.pojavlaunch.ui.AvatarView;
import net.kdt.pojavlaunch.ui.BadgeShowcaseDialog;
import net.kdt.pojavlaunch.ui.CsConfirmDialog;
import net.kdt.pojavlaunch.ui.RoleBadgeUi;
import net.kdt.pojavlaunch.utils.animation.MotionSpeed;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * DEVIL LAUNCHER PRO — Friends, Multiplayer &amp; Inbox Hub.
 *
 * <p>Friends, incoming requests and inbox items now live in Firebase Realtime
 * Database through {@link FirebaseSocialManager}. The old device-local roster
 * (SharedPreferences JSON) is no longer read or written.</p>
 *
 * <ul>
 *   <li>Accounts are verified against {@code /users}; unknown friend codes show
 *       a clear “User does not exist” error.</li>
 *   <li>Incoming requests are delivered to the INBOX tab, which carries a small
 *       red dot until the tab is opened.</li>
 *   <li>Requests can be accepted or declined directly in the inbox.</li>
 *   <li>Favourite, note and server IP are stored on the Firebase friend entry.</li>
 * </ul>
 */
public class FriendsFragment extends Fragment {

    public static final String TAG = "FriendsFragment";

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final List<FirebaseSocialManager.FriendEntry> mAllFriends = new ArrayList<>();
    private final List<FirebaseSocialManager.FriendEntry> mFiltered = new ArrayList<>();
    private final List<FirebaseSocialManager.InboxItem> mInboxItems = new ArrayList<>();

    private FriendAdapter mAdapter;
    private InboxAdapter mInboxAdapter;
    private boolean mFavsOnly = false;
    private String mQuery = "";
    private String mSelfUsername = "Player";
    private String mSelfFriendCode = "Player#0000";
    private FirebaseSocialManager.UserProfileV2 mSelfProfileV2;
    private FirebaseRoleManager.BadgeCollection mSelfBadges;
    private long mBadgeRequestGeneration;
    private String mActiveProfileKey = "default";
    private int mPingRequestId;
    private int mCurrentTab = 0;

    private FirebaseSocialManager.Identity mIdentity;
    private FirebaseSocialManager.Session mSocialSession;
    private FirebaseWorldInviteManager.IncomingInvitesSession mInvitesSession;
    private FirebaseWorldInviteManager.WorldStatusSession mMyWorldStatusSession;
    private FirebaseWorldInviteManager.FriendStatusMapSession mFriendWorldStatusSession;
    private final List<FirebaseWorldInviteManager.WorldInvite> mWorldInvites = new ArrayList<>();
    private final java.util.Map<String, FirebaseWorldInviteManager.WorldStatus> mFriendWorldStatuses = new java.util.concurrent.ConcurrentHashMap<>();
    private LinearLayout mWorldInvitesContainer;
    private View mWorldInvitesEmpty;
    private TextView mWorldShareToggle, mWorldShareStatus, mWorldShareSave;
    private EditText mWorldNameInput, mWorldConnInput;
    private boolean mAllowFriendsJoin = false;

    private View mPaneFriends, mPaneMultiplayer, mPaneVoice, mPaneInbox;
    private TextView mTabFriends, mTabMultiplayer, mTabVoice;
    private View mTabInbox, mInboxDot;
    private TextView mStatTotal, mStatFavs;
    private View mEmptyState;
    private TextView mEmptyTitle, mEmptySubtitle;
    private RecyclerView mRecycler;
    private LinearLayout mBadgeStrip;
    private TextView mBadgeCount, mBadgeViewAll;

    private View mInboxEmptyState;
    private TextView mInboxEmptyTitle, mInboxEmptySubtitle;
    private RecyclerView mInboxRecycler;

    private TextView mMicStatusBadge, mBtnMicPerm;

    private final ActivityResultLauncher<String> mMicPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                updateMicStatus();
                if (isAdded()) {
                    Toast.makeText(requireContext(),
                            granted ? "Microphone enabled for in-game voice chat!"
                                    : "Microphone permission denied.",
                            Toast.LENGTH_SHORT).show();
                }
            });

    private final FirebaseSocialManager.SessionListener mSocialListener =
            new FirebaseSocialManager.SessionListener() {
                @Override
                public void onFriends(@NonNull List<FirebaseSocialManager.FriendEntry> friends) {
                    mAllFriends.clear();
                    mAllFriends.addAll(friends);
                    sortFriends();
                    applyFilter();
                    syncFriendWorldStatusWatchers();
                }

                @Override
                public void onInbox(@NonNull List<FirebaseSocialManager.InboxItem> items,
                                    int unreadCount) {
                    mInboxItems.clear();
                    mInboxItems.addAll(items);
                    if (mInboxAdapter != null) mInboxAdapter.submit(mInboxItems);
                    updateInboxEmpty();
                    setInboxDot(unreadCount > 0);
                    if (mCurrentTab == 3 && unreadCount > 0) markInboxViewed();
                }

                @Override
                public void onSyncError(@NonNull String message) {
                    if (!isAdded()) return;
                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                }
            };

    public FriendsFragment() {
        super(R.layout.fragment_friends);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        net.kdt.pojavlaunch.notifications.SocialNotifications.refresh(requireContext());
        net.kdt.pojavlaunch.notifications.SocialNotifications.requestPermission(requireActivity());

        mActiveProfileKey = resolveActiveProfileKey();
        mIdentity = FirebaseSocialManager.resolveIdentity(requireContext());
        loadSelfIdentity(view);

        // Back button
        View back = view.findViewById(R.id.fr_back_button);
        if (back != null) {
            UiMotion.pressFeedback(back);
            back.setOnClickListener(v -> navigateBack());
        }
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new androidx.activity.OnBackPressedCallback(true) {
                    @Override public void handleOnBackPressed() { navigateBack(); }
                });

        // Tabs
        mPaneFriends = view.findViewById(R.id.fr_pane_friends);
        mPaneMultiplayer = view.findViewById(R.id.fr_pane_multiplayer);
        mPaneVoice = view.findViewById(R.id.fr_pane_voice);
        mPaneInbox = view.findViewById(R.id.fr_pane_inbox);
        mTabFriends = view.findViewById(R.id.fr_tab_btn_friends);
        mTabMultiplayer = view.findViewById(R.id.fr_tab_btn_multiplayer);
        mTabVoice = view.findViewById(R.id.fr_tab_btn_voice);
        mTabInbox = view.findViewById(R.id.fr_tab_inbox);
        mInboxDot = view.findViewById(R.id.fr_inbox_dot);

        UiMotion.pressFeedback(mTabFriends, mTabMultiplayer, mTabVoice, mTabInbox);
        mTabFriends.setOnClickListener(v -> selectTab(0));
        mTabMultiplayer.setOnClickListener(v -> selectTab(1));
        mTabVoice.setOnClickListener(v -> selectTab(2));
        mTabInbox.setOnClickListener(v -> selectTab(3));

        // Left sidebar buttons
        mStatTotal = view.findViewById(R.id.fr_stat_total);
        mStatFavs = view.findViewById(R.id.fr_stat_favs);

        View btnCopy = view.findViewById(R.id.fr_btn_copy_code);
        View btnShare = view.findViewById(R.id.fr_btn_share_code);
        View btnAdd = view.findViewById(R.id.fr_btn_add_friend);
        View btnHubSide = view.findViewById(R.id.fr_btn_open_hub_side);
        View btnChatsSide = view.findViewById(R.id.fr_btn_open_chats_side);
        UiMotion.pressFeedback(btnCopy, btnShare, btnAdd, btnHubSide, btnChatsSide);

        btnCopy.setOnClickListener(v -> copyFriendCode());
        btnShare.setOnClickListener(v -> shareText(
                "Add me on DEVIL LAUNCHER PRO! My Friend Code is " + mSelfFriendCode
                        + " (Minecraft: " + mSelfUsername + "). Join our Discord: " + CsLinks.DISCORD));
        btnAdd.setOnClickListener(v -> showFriendDialog(null));
        btnHubSide.setOnClickListener(v -> openServerHub());
        if (btnChatsSide != null) btnChatsSide.setOnClickListener(v -> openChatsHub());

        // Tab 1: Friends list
        mEmptyState = view.findViewById(R.id.fr_empty_state);
        mEmptyTitle = view.findViewById(R.id.fr_empty_title);
        mEmptySubtitle = view.findViewById(R.id.fr_empty_subtitle);
        View emptyAdd = view.findViewById(R.id.fr_empty_btn_add);
        View emptyShare = view.findViewById(R.id.fr_empty_btn_share);
        UiMotion.pressFeedback(emptyAdd, emptyShare);
        emptyAdd.setOnClickListener(v -> showFriendDialog(null));
        emptyShare.setOnClickListener(v -> shareText(
                "Add me on DEVIL LAUNCHER PRO! Friend Code: " + mSelfFriendCode
                        + " · Discord: " + CsLinks.DISCORD));

        mRecycler = view.findViewById(R.id.fr_recycler);
        mRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mRecycler.setHasFixedSize(true);
        mRecycler.setItemViewCacheSize(12);
        mRecycler.setItemAnimator(null);
        mAdapter = new FriendAdapter();
        mRecycler.setAdapter(mAdapter);

        EditText searchInput = view.findViewById(R.id.fr_search_input);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                mQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        TextView btnFavFilter = view.findViewById(R.id.fr_btn_filter_fav);
        UiMotion.pressFeedback(btnFavFilter);
        btnFavFilter.setOnClickListener(v -> {
            mFavsOnly = !mFavsOnly;
            btnFavFilter.setSelected(mFavsOnly);
            btnFavFilter.setTextColor(mFavsOnly ? 0xFFF4F4F5 : 0xFF9CA3AF);
            applyFilter();
        });

        // Tab 4: Inbox
        mInboxEmptyState = view.findViewById(R.id.fr_inbox_empty);
        mInboxEmptyTitle = view.findViewById(R.id.fr_inbox_empty_title);
        mInboxEmptySubtitle = view.findViewById(R.id.fr_inbox_empty_subtitle);
        mInboxRecycler = view.findViewById(R.id.fr_inbox_recycler);
        mInboxRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mInboxRecycler.setHasFixedSize(true);
        mInboxRecycler.setItemViewCacheSize(12);
        mInboxRecycler.setItemAnimator(null);
        mInboxAdapter = new InboxAdapter();
        mInboxRecycler.setAdapter(mInboxAdapter);

        // Tab 2: Multiplayer & Servers
        wireMultiplayerTab(view);
        wireWorldInvitesUi(view);

        // Tab 3: Voice & Community
        wireVoiceTab(view);

        applyFilter();
        updateInboxEmpty();
        setInboxDot(false);
        selectTab(getArguments() != null && getArguments().getBoolean("open_social_inbox", false) ? 3 : 0);

        mSocialSession = new FirebaseSocialManager.Session(requireContext(), mSocialListener);
        mSocialSession.start();
        startWorldInviteSessions();
    }

    private void loadSelfIdentity(@NonNull View root) {
        mSelfUsername = mIdentity.username;
        mSelfFriendCode = mIdentity.friendCode;

        TextView nameTv = root.findViewById(R.id.fr_self_name);
        TextView badgeTv = root.findViewById(R.id.fr_self_account_badge);
        TextView profTv = root.findViewById(R.id.fr_self_profile_label);
        TextView codeTv = root.findViewById(R.id.fr_self_code);
        AvatarView selfAvatar = root.findViewById(R.id.fr_self_avatar);
        ImageView selfBadge = root.findViewById(R.id.fr_self_role_badge);
        if (selfBadge != null && mIdentity != null) {
            RoleBadgeUi.bind(selfBadge, mIdentity.uid, null);
        }

        mBadgeStrip = root.findViewById(R.id.fr_badge_strip);
        mBadgeCount = root.findViewById(R.id.fr_badge_count);
        mBadgeViewAll = root.findViewById(R.id.fr_badge_view_all);
        if (mBadgeViewAll != null) {
            UiMotion.pressFeedback(mBadgeViewAll);
            mBadgeViewAll.setOnClickListener(v -> {
                if (mIdentity == null || !isAdded()) return;
                BadgeShowcaseDialog.show(requireActivity(), mIdentity.uid, mIdentity.uid,
                        this::refreshSelfBadges);
            });
        }

        if (nameTv != null) nameTv.setText(mSelfUsername);
        if (badgeTv != null) badgeTv.setText(mIdentity.microsoft ? "MICROSOFT" : "LOCAL");
        if (profTv != null) profTv.setText(mActiveProfileKey);
        if (codeTv != null) codeTv.setText(mSelfFriendCode);
        if (selfAvatar != null) {
            loadMinecraftHead(mSelfUsername, selfAvatar);
        }
        refreshSelfBadges();
        wireSelfProfileV2(root);
        refreshSelfProfileV2();
    }

    // ── Profiles v2: bio, favourite PvP mode, equipped theme, pinned badges ──

    private void wireSelfProfileV2(@NonNull View root) {
        View edit = root.findViewById(R.id.fr_self_edit_profile);
        if (edit != null) {
            UiMotion.pressFeedback(edit);
            edit.setOnClickListener(v -> showEditProfileV2Dialog());
        }
        TextView status = root.findViewById(R.id.fr_self_online_status);
        if (status != null) {
            status.setText("● ONLINE");
            status.setTextColor(0xFF22C55E);
        }
    }

    private void refreshSelfProfileV2() {
        if (mIdentity == null) return;
        FirebaseSocialManager.readUserProfile(mIdentity.uid,
                new FirebaseSocialManager.ProfileV2Callback() {
                    @Override public void onProfile(@NonNull FirebaseSocialManager.UserProfileV2 profile) {
                        mSelfProfileV2 = profile;
                        if (!isAdded()) return;
                        renderSelfProfileV2();
                    }

                    @Override public void onError(@NonNull String message) {
                        if (!isAdded()) return;
                        renderSelfProfileV2();
                    }
                });
    }

    private void renderSelfProfileV2() {
        View root = getView();
        if (root == null) return;
        FirebaseSocialManager.UserProfileV2 p = mSelfProfileV2;
        TextView bio = root.findViewById(R.id.fr_self_bio);
        TextView pvp = root.findViewById(R.id.fr_self_pvp);
        TextView theme = root.findViewById(R.id.fr_self_theme);
        LinearLayout pinned = root.findViewById(R.id.fr_self_pinned_badges);
        if (bio != null) {
            bio.setText(p == null || TextUtils.isEmpty(p.bio)
                    ? "No bio yet — tap Edit Profile." : p.bio);
        }
        if (pvp != null) {
            pvp.setText("PVP MODE · " + (p == null || TextUtils.isEmpty(p.favoritePvpMode)
                    ? "Not set" : p.favoritePvpMode));
        }
        if (theme != null) {
            String name = p == null || TextUtils.isEmpty(p.equippedTheme)
                    ? ThemeManager.getSelectedThemeName() : p.equippedTheme;
            theme.setText("THEME · " + name);
        }
        if (pinned != null) {
            List<String> ids = p == null ? new ArrayList<>() : p.pinnedList();
            renderPinnedBadges(pinned, ids, 20f, mIdentity == null ? "" : mIdentity.uid);
        }
    }

    private void renderPinnedBadges(@NonNull LinearLayout strip, @NonNull List<String> ids,
                                    float sizeDp, @NonNull String uid) {
        strip.setTag(R.id.devil_badge_uid, uid);
        final Object requestTag = new Object();
        final View ownerView = getView();
        strip.setTag(R.id.devil_badge_role, requestTag);
        List<String> safeIds = new ArrayList<>(ids);
        boolean hasLegacy = safeIds.remove(FirebaseRoleManager.BADGE_XMAS_2026);
        renderVerifiedPinnedBadges(strip, safeIds, sizeDp);
        if (!hasLegacy || uid.isEmpty()) return;
        FirebaseRoleManager.loadBadgeCollection(uid, collection -> {
            if (!isAdded() || getView() != ownerView || !uid.equals(strip.getTag(R.id.devil_badge_uid))
                    || strip.getTag(R.id.devil_badge_role) != requestTag) return;
            if (collection.hasBadge(FirebaseRoleManager.BADGE_XMAS_2026) && collection.xmasEnabled) {
                List<String> verified = new ArrayList<>(ids);
                renderVerifiedPinnedBadges(strip, verified, sizeDp);
            }
        });
    }

    private void renderVerifiedPinnedBadges(@NonNull LinearLayout strip, @NonNull List<String> ids, float sizeDp) {
        strip.removeAllViews();
        if (ids.isEmpty()) {
            TextView none = new TextView(requireContext());
            none.setText("No badges pinned (top 3)");
            none.setTextColor(0xFF6B7280);
            none.setTextSize(8f);
            strip.addView(none);
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        int px = Math.max(14, Math.round(sizeDp * density));
        int gap = Math.max(3, Math.round(5f * density));
        int shown = 0;
        for (String id : ids) {
            if (RoleBadgeUi.badgeDef(id) == null) continue;
            ImageView icon = new ImageView(requireContext());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px, px);
            lp.setMarginEnd(gap);
            icon.setLayoutParams(lp);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            RoleBadgeUi.applyBadge(icon, id);
            strip.addView(icon);
            if (++shown >= 3) break;
        }
        if (shown == 0) {
            TextView none = new TextView(requireContext());
            none.setText("No badges pinned (top 3)");
            none.setTextColor(0xFF6B7280);
            none.setTextSize(8f);
            strip.addView(none);
        }
    }

    private void showEditProfileV2Dialog() {
        if (!isAdded() || mIdentity == null) return;
        FirebaseSocialManager.UserProfileV2 current = mSelfProfileV2;
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);

        ScrollView scroll = new ScrollView(requireContext());
        LinearLayout box = new LinearLayout(requireContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        scroll.addView(box);
        scroll.setFillViewport(true);
        scroll.setBackgroundResource(R.drawable.bg_profile_edit_panel);
        box.setElevation(4f * getResources().getDisplayMetrics().density);

        TextView title = new TextView(requireContext());
        title.setText("EDIT PROFILE");
        title.setTextColor(0xFFF9F6F7);
        title.setTextSize(20f);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        box.addView(title);
        TextView subtitle = new TextView(requireContext());
        subtitle.setText("Make your player card yours");
        subtitle.setTextColor(0xFFB6A7AC);
        subtitle.setTextSize(12f);
        subtitle.setPadding(0, 0, 0, pad);
        box.addView(subtitle);

        TextView bioLabel = new TextView(requireContext());
        bioLabel.setText("BIO (140 characters)");
        bioLabel.setTextColor(0xFFE50914);
        bioLabel.setTextSize(9.5f);
        bioLabel.setTypeface(bioLabel.getTypeface(), android.graphics.Typeface.BOLD);
        box.addView(bioLabel);

        EditText bioEt = new EditText(requireContext());
        bioEt.setHint("Tell players about your playstyle…");
        bioEt.setSingleLine(false);
        bioEt.setMinLines(2);
        bioEt.setMaxLines(3);
        bioEt.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(140)});
        bioEt.setBackgroundResource(R.drawable.bg_lh_input);
        bioEt.setTextColor(0xFFF4F4F5);
        bioEt.setHintTextColor(0xFF9D9296);
        bioEt.setTextSize(14f);
        bioEt.setPadding(pad, pad / 2, pad, pad / 2);
        bioEt.setText(current == null ? "" : current.bio);
        box.addView(bioEt);

        TextView pvpLabel = new TextView(requireContext());
        pvpLabel.setText("FAVOURITE PVP MODE");
        pvpLabel.setTextColor(0xFFE50914);
        pvpLabel.setTextSize(9.5f);
        pvpLabel.setTypeface(pvpLabel.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = pad;
        box.addView(pvpLabel, labelLp);

        final String[] pvpOptions = {"Sword", "NethPot", "Mace", "UHC", "Crystal", "None"};
        RadioGroup group = new RadioGroup(requireContext());
        group.setOrientation(RadioGroup.HORIZONTAL);
        String currentPvp = current == null || TextUtils.isEmpty(current.favoritePvpMode)
                ? "None" : current.favoritePvpMode;
        int checkedIndex = 5;
        for (int i = 0; i < pvpOptions.length; i++) {
            if (pvpOptions[i].equalsIgnoreCase(currentPvp)) checkedIndex = i;
        }
        for (int i = 0; i < pvpOptions.length; i++) {
            RadioButton rb = new RadioButton(requireContext());
            rb.setId(View.generateViewId());
            rb.setText(pvpOptions[i]);
            rb.setTextColor(0xFFF4F4F5);
            rb.setTextSize(12f);
            rb.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
            rb.setPadding(pad / 2, 0, pad, 0);
            rb.setBackgroundResource(R.drawable.bg_profile_edit_option);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFFE76369));
            rb.setTag(pvpOptions[i]);
            RadioGroup.LayoutParams optionLp = new RadioGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            optionLp.setMarginEnd(pad / 2);
            group.addView(rb, optionLp);
            UiMotion.pressFeedback(rb);
            if (i == checkedIndex) group.check(rb.getId());
        }
        HorizontalScrollView modes = new HorizontalScrollView(requireContext());
        modes.setHorizontalScrollBarEnabled(false);
        modes.addView(group);
        box.addView(modes);

        TextView badgeLabel = new TextView(requireContext());
        badgeLabel.setText("PINNED BADGES — TOP 3");
        badgeLabel.setTextColor(0xFFE50914);
        badgeLabel.setTextSize(9.5f);
        badgeLabel.setTypeface(badgeLabel.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.topMargin = pad;
        box.addView(badgeLabel, badgeLp);

        List<String> pinnedNow = current == null ? new ArrayList<>() : current.pinnedList();
        List<RoleBadgeUi.BadgeDef> catalog = RoleBadgeUi.catalog();
        List<CheckBox> boxes = new ArrayList<>();
        for (RoleBadgeUi.BadgeDef def : catalog) {
            if (FirebaseRoleManager.BADGE_XMAS_2026.equals(def.id)
                    && (mSelfBadges == null || !mSelfBadges.hasBadge(def.id))) continue;
            CheckBox cb = new CheckBox(requireContext());
            cb.setText(def.label);
            cb.setTextColor(0xFFF4F4F5);
            cb.setTextSize(13f);
            cb.setMinHeight(Math.round(48 * getResources().getDisplayMetrics().density));
            cb.setPadding(pad / 2, 0, pad / 2, 0);
            cb.setButtonTintList(android.content.res.ColorStateList.valueOf(0xFFE76369));
            cb.setBackgroundResource(R.drawable.bg_profile_edit_option);
            cb.setTag(def.id);
            cb.setChecked(pinnedNow.contains(def.id));
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (!isChecked) return;
                int count = 0;
                for (CheckBox other : boxes) if (other.isChecked()) count++;
                if (count > 3) {
                    buttonView.setChecked(false);
                    Toast.makeText(requireContext(), "Pin up to 3 badges only", Toast.LENGTH_SHORT).show();
                }
            });
            boxes.add(cb);
            LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            checkLp.topMargin = pad / 3;
            box.addView(cb, checkLp);
            UiMotion.pressFeedback(cb);
        }

        androidx.appcompat.app.AlertDialog editDialog = new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setView(scroll)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("SAVE", (d, which) -> {
                    String bio = bioEt.getText().toString().trim();
                    int checkedId = group.getCheckedRadioButtonId();
                    String pvp = "None";
                    View checked = group.findViewById(checkedId);
                    if (checked != null && checked.getTag() != null) {
                        pvp = String.valueOf(checked.getTag());
                    }
                    final String selectedPvp = pvp;
                    List<String> pinned = new ArrayList<>();
                    for (CheckBox cb : boxes) {
                        if (cb.isChecked()) {
                            pinned.add(String.valueOf(cb.getTag()));
                            if (pinned.size() >= 3) break;
                        }
                    }
                    final String themeName = ThemeManager.getSelectedThemeName();
                    FirebaseSocialManager.updateUserProfile(mIdentity, bio, selectedPvp, themeName, pinned,
                            new FirebaseSocialManager.SimpleCallback() {
                                @Override public void onSuccess() {
                                    if (!isAdded()) return;
                                    FirebaseSocialManager.UserProfileV2 updated =
                                            new FirebaseSocialManager.UserProfileV2();
                                    updated.uid = mIdentity.uid;
                                    updated.bio = bio;
                                    updated.favoritePvpMode = selectedPvp;
                                    updated.equippedTheme = themeName;
                                    StringBuilder sb = new StringBuilder();
                                    for (int i = 0; i < pinned.size(); i++) {
                                        if (i > 0) sb.append(',');
                                        sb.append(pinned.get(i));
                                    }
                                    updated.pinnedBadges = sb.toString();
                                    mSelfProfileV2 = updated;
                                    renderSelfProfileV2();
                                    Toast.makeText(requireContext(), "Profile updated", Toast.LENGTH_SHORT).show();
                                }

                                @Override public void onError(@NonNull String message) {
                                    if (isAdded()) Toast.makeText(requireContext(),
                                            "Profile save failed: " + message, Toast.LENGTH_LONG).show();
                                }
                            });
                })
                .create();
        editDialog.setOnShowListener(d -> {
            Window window = editDialog.getWindow();
            if (window != null) window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            editDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setTextColor(0xFFFF7379);
            editDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setTextColor(0xFFC4B6BB);
            if (net.kdt.pojavlaunch.utils.animation.MotionSpec.enabled()) {
                scroll.setAlpha(0f);
                scroll.setTranslationY(8f * getResources().getDisplayMetrics().density);
                scroll.animate().alpha(1f).translationY(0f)
                        .setDuration(net.kdt.pojavlaunch.utils.animation.MotionSpec.shortMs()).start();
            }
        });
        editDialog.show();
    }

    private void showUserProfileDialog(@NonNull FirebaseSocialManager.FriendEntry f) {
        if (!isAdded()) return;
        StringBuilder msg = new StringBuilder();
        String status = TextUtils.isEmpty(f.status) ? "offline" : f.status.replace('_', ' ');
        msg.append("● ").append(status.toUpperCase(Locale.ROOT)).append("\n\n");
        msg.append("BIO\n").append(TextUtils.isEmpty(f.bio) ? "No bio set." : f.bio).append("\n\n");
        msg.append("FAVOURITE PVP MODE\n")
                .append(TextUtils.isEmpty(f.favoritePvpMode) ? "Not set" : f.favoritePvpMode)
                .append("\n\n");
        msg.append("EQUIPPED THEME\n")
                .append(TextUtils.isEmpty(f.equippedTheme) ? "Default Crimson & Black" : f.equippedTheme)
                .append("\n\n");
        List<String> pinned = FirebaseSocialManager.parsePinnedBadges(f.pinnedBadges);
        final String prefix = msg.append("PINNED BADGES\n").toString();
        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(FirebaseSocialManager.displayNameWithoutTag(f.displayName()))
                .setMessage(prefix + pinnedBadgeLabels(pinned, false))
                .setNegativeButton("Close", null)
                .setPositiveButton("EDIT NOTE", (d, w) -> showFriendDialog(f))
                .show();
        if (pinned.contains(FirebaseRoleManager.BADGE_XMAS_2026) && !TextUtils.isEmpty(f.uid)) {
            java.lang.ref.WeakReference<androidx.appcompat.app.AlertDialog> dialogRef =
                    new java.lang.ref.WeakReference<>(dialog);
            FirebaseRoleManager.loadBadgeCollection(f.uid, collection -> {
                androidx.appcompat.app.AlertDialog active = dialogRef.get();
                if (active != null && active.isShowing()) {
                    boolean verified = collection.hasBadge(FirebaseRoleManager.BADGE_XMAS_2026)
                            && collection.xmasEnabled;
                    active.setMessage(prefix + pinnedBadgeLabels(pinned, verified));
                }
            });
        }
    }

    private static String pinnedBadgeLabels(List<String> pinned, boolean verifiedXmas) {
        StringBuilder badges = new StringBuilder();
        for (String id : pinned) {
            if (FirebaseRoleManager.BADGE_XMAS_2026.equals(id) && !verifiedXmas) continue;
            if (RoleBadgeUi.badgeDef(id) == null) continue;
            if (badges.length() > 0) badges.append(" · ");
            badges.append(RoleBadgeUi.labelForBadge(id));
        }
        return badges.length() == 0 ? "No pinned badges." : badges.toString();
    }

    private void refreshSelfBadges() {
        if (mIdentity == null || mBadgeStrip == null) return;
        final long generation = ++mBadgeRequestGeneration;
        final String uid = mIdentity.uid;
        final View targetView = getView();
        FirebaseRoleManager.loadBadgeCollection(uid, collection -> {
            if (!isAdded() || getView() != targetView || mBadgeStrip == null
                    || mIdentity == null || !uid.equals(mIdentity.uid)
                    || generation != mBadgeRequestGeneration) return;
            mSelfBadges = collection;
            renderBadgeStrip(collection);
        });
    }

    private void renderBadgeStrip(@NonNull FirebaseRoleManager.BadgeCollection collection) {
        if (mBadgeStrip == null) return;
        mBadgeStrip.removeAllViews();
        List<RoleBadgeUi.BadgeDef> catalog = RoleBadgeUi.catalog();
        int owned = 0, visible = 0;
        for (RoleBadgeUi.BadgeDef def : catalog) {
            boolean has = collection.hasBadge(def.id);
            if (!net.kdt.pojavlaunch.remote.BadgeInventory.isVisibleInCatalog(
                    FirebaseRoleManager.BADGE_XMAS_2026.equals(def.id), has)) continue;
            visible++;
            if (has) owned++;
        }
        if (mBadgeCount != null) {
            mBadgeCount.setText(owned + "/" + visible);
        }

        List<String> ids = collection.featuredOrEffective();
        float density = getResources().getDisplayMetrics().density;
        int iconPx = Math.max(14, Math.round(19f * density));
        int gapPx = Math.max(3, Math.round(5f * density));
        int shown = 0;
        for (String id : ids) {
            if (shown >= 4) break;
            RoleBadgeUi.BadgeDef def = RoleBadgeUi.badgeDef(id);
            if (def == null) continue;
            ImageView icon = new ImageView(requireContext());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(iconPx, iconPx);
            lp.setMarginEnd(gapPx);
            icon.setLayoutParams(lp);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            RoleBadgeUi.applyBadge(icon, def.id);
            mBadgeStrip.addView(icon);
            shown++;
        }
        if (ids.size() > shown) {
            TextView more = new TextView(requireContext());
            more.setText("+" + (ids.size() - shown));
            more.setTextColor(0xFFDC2626);
            more.setTextSize(8.5f);
            more.setGravity(android.view.Gravity.CENTER_VERTICAL);
            mBadgeStrip.addView(more);
        }
    }

    private void selectTab(int idx) {
        mCurrentTab = idx;
        mTabFriends.setSelected(idx == 0);
        mTabMultiplayer.setSelected(idx == 1);
        mTabVoice.setSelected(idx == 2);
        if (mTabInbox != null) mTabInbox.setSelected(idx == 3);
        mTabFriends.setTextColor(idx == 0 ? 0xFFF4F4F5 : 0xFF9CA3AF);
        mTabMultiplayer.setTextColor(idx == 1 ? 0xFFF4F4F5 : 0xFF9CA3AF);
        mTabVoice.setTextColor(idx == 2 ? 0xFFF4F4F5 : 0xFF9CA3AF);

        mPaneFriends.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        mPaneMultiplayer.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        mPaneVoice.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        mPaneInbox.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);

        View active = idx == 0 ? mPaneFriends
                : (idx == 1 ? mPaneMultiplayer : (idx == 2 ? mPaneVoice : mPaneInbox));
        if (MotionSpeed.isEnabled() && active != null) {
            active.setAlpha(0f);
            active.animate().alpha(1f).setDuration(MotionSpeed.scale(180L)).start();
        }
        if (idx == 2) updateMicStatus();
        if (idx == 3) markInboxViewed();
    }

    private void setInboxDot(boolean visible) {
        if (mInboxDot != null) {
            mInboxDot.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void markInboxViewed() {
        if (mIdentity == null) return;
        List<FirebaseSocialManager.InboxItem> unread = new ArrayList<>();
        for (FirebaseSocialManager.InboxItem item : mInboxItems) {
            if (!item.read) unread.add(item);
        }
        if (unread.isEmpty()) return;
        setInboxDot(false);
        FirebaseSocialManager.markInboxRead(mIdentity, unread, null);
    }

    private void updateInboxEmpty() {
        boolean empty = mInboxItems.isEmpty();
        if (mInboxEmptyState != null) {
            mInboxEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (empty && mInboxEmptyTitle != null) {
                mInboxEmptyTitle.setText("Inbox Zero");
                if (mInboxEmptySubtitle != null) {
                    mInboxEmptySubtitle.setText(
                            "Friend requests and launcher notifications land here. "
                                    + "The red dot clears as soon as you open this tab.");
                }
            }
        }
        if (mInboxRecycler != null) {
            mInboxRecycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        }
    }

    private void wireWorldInvitesUi(@NonNull View root) {
        mWorldInvitesContainer = root.findViewById(R.id.fr_world_invites_container);
        mWorldInvitesEmpty = root.findViewById(R.id.fr_world_invites_empty);
        mWorldShareToggle = root.findViewById(R.id.fr_world_share_toggle);
        mWorldShareStatus = root.findViewById(R.id.fr_world_share_status);
        mWorldShareSave = root.findViewById(R.id.fr_world_share_save);
        mWorldNameInput = root.findViewById(R.id.fr_world_name_input);
        mWorldConnInput = root.findViewById(R.id.fr_world_conn_input);
        if (mWorldShareToggle != null) {
            UiMotion.pressFeedback(mWorldShareToggle, mWorldShareSave);
            mWorldShareToggle.setOnClickListener(v -> {
                mAllowFriendsJoin = !mAllowFriendsJoin;
                renderWorldShareState();
            });
        }
        if (mWorldShareSave != null) {
            mWorldShareSave.setOnClickListener(v -> saveWorldStatus());
        }
        renderWorldShareState();
        renderWorldInvites();
    }

    private void startWorldInviteSessions() {
        if (mIdentity == null || !isAdded()) return;
        mInvitesSession = new FirebaseWorldInviteManager.IncomingInvitesSession(mIdentity.uid,
                new FirebaseWorldInviteManager.InvitesListener() {
                    @Override public void onInvites(@NonNull List<FirebaseWorldInviteManager.WorldInvite> invites) {
                        mWorldInvites.clear();
                        mWorldInvites.addAll(invites);
                        renderWorldInvites();
                    }
                    @Override public void onError(@NonNull String message) {
                        if (isAdded()) Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
                    }
                });
        mInvitesSession.start();

        mMyWorldStatusSession = new FirebaseWorldInviteManager.WorldStatusSession(mIdentity.uid,
                new FirebaseWorldInviteManager.StatusListener() {
                    @Override public void onStatus(@NonNull FirebaseWorldInviteManager.WorldStatus status) {
                        mAllowFriendsJoin = status.allowFriendsJoin;
                        if (mWorldNameInput != null && TextUtils.isEmpty(mWorldNameInput.getText()) && !TextUtils.isEmpty(status.worldName)) {
                            mWorldNameInput.setText(status.worldName);
                        }
                        if (mWorldConnInput != null && TextUtils.isEmpty(mWorldConnInput.getText()) && !TextUtils.isEmpty(status.serverIp)) {
                            mWorldConnInput.setText(status.serverIp);
                        }
                        renderWorldShareState();
                    }
                    @Override public void onError(@NonNull String message) { }
                });
        mMyWorldStatusSession.start();

        mFriendWorldStatusSession = new FirebaseWorldInviteManager.FriendStatusMapSession(statuses -> {
            mFriendWorldStatuses.clear();
            mFriendWorldStatuses.putAll(statuses);
            if (mAdapter != null) {
                mAdapter.notifyItemRangeChanged(0, mAdapter.getItemCount());
            }
        });
        mFriendWorldStatusSession.start();
        syncFriendWorldStatusWatchers();
    }

    private void syncFriendWorldStatusWatchers() {
        if (mFriendWorldStatusSession == null) return;
        List<String> ids = new ArrayList<>();
        for (FirebaseSocialManager.FriendEntry f : mAllFriends) {
            if (f != null && !TextUtils.isEmpty(f.uid)) ids.add(f.uid);
        }
        mFriendWorldStatusSession.syncFriends(ids);
    }

    private void renderWorldShareState() {
        if (mWorldShareToggle != null) {
            mWorldShareToggle.setText(mAllowFriendsJoin ? "ON" : "OFF");
            mWorldShareToggle.setTextColor(mAllowFriendsJoin ? 0xFF22C55E : 0xFF9CA3AF);
        }
        if (mWorldShareStatus != null) {
            mWorldShareStatus.setText(mAllowFriendsJoin
                    ? "ON · friends can see your join address"
                    : "OFF · friends cannot see a Join button");
            mWorldShareStatus.setTextColor(mAllowFriendsJoin ? 0xFF22C55E : 0xFF9CA3AF);
        }
    }

    private void saveWorldStatus() {
        if (mIdentity == null || !isAdded()) return;
        String worldName = mWorldNameInput == null ? "" : mWorldNameInput.getText().toString().trim();
        String conn = mWorldConnInput == null ? "" : mWorldConnInput.getText().toString().trim();
        // also mirror to quick-connect field for convenience
        if (!TextUtils.isEmpty(conn)) {
            EditText addrInput = getView() == null ? null : getView().findViewById(R.id.fr_mp_address_input);
            if (addrInput != null && TextUtils.isEmpty(addrInput.getText().toString().trim())) {
                addrInput.setText(conn);
            }
        }
        if (mWorldShareSave != null) { mWorldShareSave.setEnabled(false); mWorldShareSave.setAlpha(0.6f); }
        FirebaseWorldInviteManager.publishMyWorldStatus(mIdentity, mAllowFriendsJoin, conn,
                resolveCurrentVersionName(), worldName, new FirebaseWorldInviteManager.SimpleCallback() {
                    @Override public void onSuccess() {
                        if (!isAdded()) return;
                        if (mWorldShareSave != null) { mWorldShareSave.setEnabled(true); mWorldShareSave.setAlpha(1f); }
                        Toast.makeText(requireContext(), mAllowFriendsJoin ? "World status shared with friends." : "World sharing turned off.", Toast.LENGTH_SHORT).show();
                    }
                    @Override public void onError(@NonNull String message) {
                        if (!isAdded()) return;
                        if (mWorldShareSave != null) { mWorldShareSave.setEnabled(true); mWorldShareSave.setAlpha(1f); }
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private String resolveCurrentVersionName() {
        try {
            net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile p = net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles.getCurrentProfile();
            if (p != null && !TextUtils.isEmpty(p.lastVersionId)) return p.lastVersionId;
        } catch (Throwable ignored) {}
        return "";
    }

    private void renderWorldInvites() {
        if (mWorldInvitesContainer == null || !isAdded()) return;
        mWorldInvitesContainer.removeAllViews();
        List<FirebaseWorldInviteManager.WorldInvite> pendingFirst = new ArrayList<>(mWorldInvites);
        boolean hasAny = !pendingFirst.isEmpty();
        if (mWorldInvitesEmpty != null) mWorldInvitesEmpty.setVisibility(hasAny ? View.GONE : View.VISIBLE);
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        int shown = 0;
        for (final FirebaseWorldInviteManager.WorldInvite invite : pendingFirst) {
            if (invite == null) continue;
            // show pending + latest few resolved; keep list compact
            if (!invite.isPending() && shown >= 8) continue;
            View row = inflater.inflate(R.layout.item_world_invite, mWorldInvitesContainer, false);
            TextView title = row.findViewById(R.id.item_world_invite_title);
            TextView meta = row.findViewById(R.id.item_world_invite_meta);
            TextView status = row.findViewById(R.id.item_world_invite_status);
            View actions = row.findViewById(R.id.item_world_invite_actions);
            View accept = row.findViewById(R.id.item_world_invite_accept);
            View decline = row.findViewById(R.id.item_world_invite_decline);
            String host = TextUtils.isEmpty(invite.hostName) ? "A friend" : invite.hostName;
            String world = TextUtils.isEmpty(invite.worldName) ? "Minecraft World" : invite.worldName;
            title.setText(host + " invited you");
            meta.setText(world + " · " + (TextUtils.isEmpty(invite.connectionInfo) ? "No address" : invite.connectionInfo));
            String st = invite.status == null ? "pending" : invite.status.toUpperCase(Locale.ROOT);
            status.setText(st);
            if (invite.isPending()) {
                status.setTextColor(0xFFF59E0B);
                actions.setVisibility(View.VISIBLE);
                accept.setOnClickListener(v -> respondToWorldInvite(invite, true));
                decline.setOnClickListener(v -> respondToWorldInvite(invite, false));
            } else {
                actions.setVisibility(View.GONE);
                status.setTextColor(FirebaseWorldInviteManager.STATUS_ACCEPTED.equalsIgnoreCase(invite.status) ? 0xFF22C55E : 0xFFDC2626);
            }
            mWorldInvitesContainer.addView(row);
            shown++;
            if (shown >= 10) break;
        }
    }

    private void respondToWorldInvite(@NonNull FirebaseWorldInviteManager.WorldInvite invite, boolean accept) {
        if (mIdentity == null || !isAdded()) return;
        FirebaseWorldInviteManager.respondToInvite(mIdentity.uid, invite.id, accept,
                new FirebaseWorldInviteManager.SimpleCallback() {
                    @Override public void onSuccess() {
                        if (!isAdded()) return;
                        if (accept) {
                            Toast.makeText(requireContext(), "Invite accepted. Launching Minecraft...", Toast.LENGTH_SHORT).show();
                            // Clarified flow: accept => launch game and join by provided LAN/tunnel address.
                            joinServerAddress(invite.connectionInfo, null);
                        } else {
                            Toast.makeText(requireContext(), "Invite declined.", Toast.LENGTH_SHORT).show();
                        }
                    }
                    @Override public void onError(@NonNull String message) {
                        if (isAdded()) Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void showSendWorldInviteDialog(@NonNull FirebaseSocialManager.FriendEntry friend) {
        if (!isAdded() || mIdentity == null) return;
        final Dialog dialog = new Dialog(requireContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_send_world_invite);
        dialog.setCanceledOnTouchOutside(true);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.min(Math.round(420 * getResources().getDisplayMetrics().density), Math.round(getResources().getDisplayMetrics().widthPixels * 0.92f));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        TextView title = dialog.findViewById(R.id.dlg_world_invite_title);
        TextView subtitle = dialog.findViewById(R.id.dlg_world_invite_subtitle);
        final EditText worldNameEt = dialog.findViewById(R.id.dlg_world_invite_world_name);
        final EditText connEt = dialog.findViewById(R.id.dlg_world_invite_connection);
        final TextView err = dialog.findViewById(R.id.dlg_world_invite_error);
        View cancel = dialog.findViewById(R.id.dlg_world_invite_cancel);
        final TextView send = dialog.findViewById(R.id.dlg_world_invite_send);

        title.setText("INVITE " + friend.username.toUpperCase(Locale.ROOT));
        subtitle.setText("Send a singleplayer invite to " + FirebaseSocialManager.displayNameWithoutTag(friend.displayName()) + ". When they accept, the game launches and joins your LAN/tunnel address.");
        // Prefill from current world status inputs
        if (mWorldNameInput != null && !TextUtils.isEmpty(mWorldNameInput.getText())) worldNameEt.setText(mWorldNameInput.getText());
        if (mWorldConnInput != null && !TextUtils.isEmpty(mWorldConnInput.getText())) connEt.setText(mWorldConnInput.getText());
        else {
            EditText addrInput = getView() == null ? null : getView().findViewById(R.id.fr_mp_address_input);
            if (addrInput != null && !TextUtils.isEmpty(addrInput.getText())) connEt.setText(addrInput.getText());
        }

        cancel.setOnClickListener(v -> dialog.dismiss());
        send.setOnClickListener(v -> {
            String worldName = worldNameEt.getText().toString().trim();
            String conn = connEt.getText().toString().trim();
            if (TextUtils.isEmpty(conn)) {
                err.setText("Enter the LAN/tunnel address from Minecraft (Open to LAN).");
                err.setVisibility(View.VISIBLE);
                return;
            }
            err.setVisibility(View.GONE);
            send.setEnabled(false); send.setAlpha(0.6f); send.setText("SENDING...");
            FirebaseWorldInviteManager.sendInvite(mIdentity, friend.uid, friend.displayName(), worldName, conn,
                    new FirebaseWorldInviteManager.SimpleCallback() {
                        @Override public void onSuccess() {
                            if (!isAdded()) return;
                            dialog.dismiss();
                            Toast.makeText(requireContext(), "World invite sent to " + FirebaseSocialManager.displayNameWithoutTag(friend.displayName()), Toast.LENGTH_SHORT).show();
                        }
                        @Override public void onError(@NonNull String message) {
                            if (!isAdded()) return;
                            send.setEnabled(true); send.setAlpha(1f); send.setText("SEND INVITE");
                            err.setText(message); err.setVisibility(View.VISIBLE);
                        }
                    });
        });
        dialog.show();
    }

    private void wireMultiplayerTab(@NonNull View root) {
        EditText addrInput = root.findViewById(R.id.fr_mp_address_input);
        View btnPing = root.findViewById(R.id.fr_mp_btn_ping);
        View resultBox = root.findViewById(R.id.fr_mp_ping_result_box);
        View pingDot = root.findViewById(R.id.fr_mp_ping_dot);
        TextView pingTitle = root.findViewById(R.id.fr_mp_ping_title);
        TextView pingMotd = root.findViewById(R.id.fr_mp_ping_motd);
        View btnJoin = root.findViewById(R.id.fr_mp_btn_join);
        View btnSave = root.findViewById(R.id.fr_mp_btn_save);
        View hubCard = root.findViewById(R.id.fr_mp_card_hub);
        UiMotion.pressFeedback(btnPing, btnJoin, btnSave, hubCard);

        btnPing.setOnClickListener(v -> {
            String raw = addrInput.getText().toString().trim();
            if (raw.isEmpty()) {
                Toast.makeText(requireContext(), "Enter a server address first", Toast.LENGTH_SHORT).show();
                return;
            }
            resultBox.setVisibility(View.VISIBLE);
            pingDot.setBackgroundResource(R.drawable.bg_devil_live_dot);
            pingTitle.setText("Pinging " + raw + "…");
            pingMotd.setText("Checking SRV record and status handshake");

            final int requestId = ++mPingRequestId;
            ServerEntry entry = new ServerEntry(raw);
            ServerPinger.pingAsync(entry, new ServerPinger.Callback() {
                @Override
                public void onResult(ServerEntry res) {
                    mMain.post(() -> {
                        if (!isAdded() || getView() != root || requestId != mPingRequestId
                                || !raw.equals(addrInput.getText().toString().trim())) return;
                        pingDot.setBackgroundResource(R.drawable.bg_devil_online_dot);
                        String players = (res.playersOnline >= 0 && res.playersMax >= 0)
                                ? (res.playersOnline + "/" + res.playersMax + " players")
                                : "Online";
                        String ms = res.pingMs >= 0 ? (res.pingMs + " ms") : "";
                        String ver = !TextUtils.isEmpty(res.versionName) ? (" · " + res.versionName) : "";
                        pingTitle.setText("ONLINE · " + players + (ms.isEmpty() ? "" : " · " + ms) + ver);
                        pingMotd.setText(!TextUtils.isEmpty(res.motd) ? res.motd : raw);
                    });
                }

                @Override
                public void onError(ServerEntry res, Exception e) {
                    mMain.post(() -> {
                        if (!isAdded() || getView() != root || requestId != mPingRequestId
                                || !raw.equals(addrInput.getText().toString().trim())) return;
                        pingDot.setBackgroundResource(R.drawable.bg_devil_live_dot);
                        pingTitle.setText("OFFLINE / UNREACHABLE");
                        String msg = e != null && !TextUtils.isEmpty(e.getMessage())
                                ? e.getMessage() : "Could not connect to " + raw;
                        pingMotd.setText(msg);
                    });
                }
            });
        });

        btnJoin.setOnClickListener(v -> {
            String raw = addrInput.getText().toString().trim();
            if (raw.isEmpty()) {
                Toast.makeText(requireContext(), "Enter a server address to join", Toast.LENGTH_SHORT).show();
                return;
            }
            joinServerAddress(raw);
        });

        btnSave.setOnClickListener(v -> {
            String raw = addrInput.getText().toString().trim();
            if (raw.isEmpty()) {
                Toast.makeText(requireContext(), "Enter a server address to save", Toast.LENGTH_SHORT).show();
                return;
            }
            Context ctx = requireContext();
            try {
                ServerEntry e = new ServerEntry(raw);
                e.name = raw;
                ServerStore.add(ctx, mActiveProfileKey, e);
                ServerListSync.syncToGameDir(ctx, mActiveProfileKey);
                Toast.makeText(ctx, "Saved " + raw + " to profile \"" + mActiveProfileKey + "\"", Toast.LENGTH_SHORT).show();
            } catch (Throwable t) {
                Toast.makeText(ctx, "Failed to save server: " + t.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });

        hubCard.setOnClickListener(v -> openServerHub());
    }

    private void wireVoiceTab(@NonNull View root) {
        mMicStatusBadge = root.findViewById(R.id.fr_mic_status_badge);
        mBtnMicPerm = root.findViewById(R.id.fr_btn_mic_perm);
        View discordCard = root.findViewById(R.id.fr_voice_discord);
        View ytCard = root.findViewById(R.id.fr_voice_youtube);
        View instaCard = root.findViewById(R.id.fr_voice_instagram);
        UiMotion.pressFeedback(mBtnMicPerm, discordCard, ytCard, instaCard);

        mBtnMicPerm.setOnClickListener(v -> {
            if (hasMicPermission()) {
                Toast.makeText(requireContext(), "Microphone permission is already granted ✓", Toast.LENGTH_SHORT).show();
            } else {
                mMicPermLauncher.launch(Manifest.permission.RECORD_AUDIO);
            }
        });
        discordCard.setOnClickListener(v -> openUrl(CsLinks.DISCORD));
        ytCard.setOnClickListener(v -> openUrl(CsLinks.YOUTUBE));
        instaCard.setOnClickListener(v -> openUrl(CsLinks.INSTAGRAM));
        updateMicStatus();
    }

    private boolean hasMicPermission() {
        return isAdded() && ContextCompat.checkSelfPermission(
                requireContext(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void updateMicStatus() {
        if (mMicStatusBadge == null || !isAdded()) return;
        boolean ok = hasMicPermission();
        mMicStatusBadge.setText(ok ? "GRANTED" : "NOT GRANTED");
        mMicStatusBadge.setTextColor(ok ? 0xFF22C55E : 0xFFF59E0B);
        if (mBtnMicPerm != null) {
            mBtnMicPerm.setText(ok ? "MICROPHONE READY  ✓" : "ENABLE MICROPHONE ACCESS");
        }
    }

    // ── Friends persistence & dialogs (Firebase) ───────────────────────────

    private void sortFriends() {
        Collections.sort(mAllFriends, (a, b) -> {
            if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
            return a.displayName().compareToIgnoreCase(b.displayName());
        });
    }

    private void applyFilter() {
        mFiltered.clear();
        int favCount = 0;
        for (FirebaseSocialManager.FriendEntry f : mAllFriends) {
            if (f.favorite) favCount++;
            if (mFavsOnly && !f.favorite) continue;
            if (!mQuery.isEmpty()) {
                String hay = (f.username + " " + f.tag + " " + f.server + " " + f.note)
                        .toLowerCase(Locale.ROOT);
                if (!hay.contains(mQuery)) continue;
            }
            mFiltered.add(f);
        }
        if (mStatTotal != null) mStatTotal.setText(String.valueOf(mAllFriends.size()));
        if (mStatFavs != null) mStatFavs.setText(String.valueOf(favCount));

        boolean empty = mFiltered.isEmpty();
        if (mEmptyState != null) {
            mEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (empty) {
                if (mAllFriends.isEmpty()) {
                    mEmptyTitle.setText("Build Your Squad");
                    mEmptySubtitle.setText("Add a verified Devil Friend Code. Requests arrive in your Inbox.");
                } else {
                    mEmptyTitle.setText("No Matching Friends");
                    mEmptySubtitle.setText("Try clearing your search filter or disabling the Favorites toggle.");
                }
            }
        }
        if (mRecycler != null) mRecycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (mAdapter != null) mAdapter.submit(mFiltered);
    }

    /** Applies live presence colours and status text to a friend row. */
    private void bindPresence(@NonNull FriendVH h, @NonNull FirebaseSocialManager.FriendEntry f) {
        String status = TextUtils.isEmpty(f.status) ? "offline" : f.status.toLowerCase(Locale.ROOT);
        int dot;
        if ("in_game".equals(status)) {
            dot = R.drawable.bg_status_ingame_dot;
            if (!TextUtils.isEmpty(f.serverIp)) {
                h.meta.setText("Playing on " + f.serverIp);
            } else if (!TextUtils.isEmpty(f.mcVersion)) {
                h.meta.setText("Playing " + f.mcVersion);
            } else {
                h.meta.setText("Playing Minecraft");
            }
        } else if ("online".equals(status)) {
            dot = R.drawable.bg_status_online_dot;
            if (!f.server.isEmpty() && !f.note.isEmpty()) {
                h.meta.setText(f.server + "  ·  " + f.note + "  ·  Online");
            } else if (!f.server.isEmpty()) {
                h.meta.setText("SERVER · " + f.server + "  ·  Online");
            } else if (!f.note.isEmpty()) {
                h.meta.setText(f.note + "  ·  Online");
            } else {
                h.meta.setText("Online in launcher");
            }
        } else {
            dot = R.drawable.bg_status_offline_dot;
            if (!f.server.isEmpty() && !f.note.isEmpty()) {
                h.meta.setText(f.server + "  ·  " + f.note + "  ·  Offline");
            } else if (!f.server.isEmpty()) {
                h.meta.setText("SERVER · " + f.server + "  ·  Offline");
            } else if (!f.note.isEmpty()) {
                h.meta.setText(f.note + "  ·  Offline");
            } else {
                h.meta.setText("Offline");
            }
        }
        h.presence.setBackgroundResource(dot);
    }

    private void showFriendDialog(@Nullable final FirebaseSocialManager.FriendEntry editing) {
        if (!isAdded() || mIdentity == null) return;
        final Dialog dialog = new Dialog(requireContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_add_friend);
        dialog.setCanceledOnTouchOutside(true);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.min(
                    Math.round(420 * getResources().getDisplayMetrics().density),
                    Math.round(getResources().getDisplayMetrics().widthPixels * 0.88f));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        TextView titleTv = dialog.findViewById(R.id.dlg_fr_title);
        EditText userEt = dialog.findViewById(R.id.dlg_fr_username);
        EditText srvEt = dialog.findViewById(R.id.dlg_fr_server);
        EditText noteEt = dialog.findViewById(R.id.dlg_fr_note);
        TextView errTv = dialog.findViewById(R.id.dlg_fr_error);
        View cancelBtn = dialog.findViewById(R.id.dlg_fr_cancel);
        View pasteBtn = dialog.findViewById(R.id.dlg_fr_paste);
        TextView saveBtn = dialog.findViewById(R.id.dlg_fr_save);

        if (editing != null) {
            titleTv.setText("Edit Friend");
            saveBtn.setText("SAVE");
            userEt.setText(editing.displayName());
            userEt.setEnabled(false);
            userEt.setAlpha(0.65f);
            srvEt.setText(editing.server);
            noteEt.setText(editing.note);
        } else {
            titleTv.setText("Add a Friend");
            saveBtn.setText("SEND REQUEST");
        }

        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        pasteBtn.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = clipboard != null ? clipboard.getPrimaryClip() : null;
            if (clip == null || clip.getItemCount() == 0) {
                errTv.setText("Clipboard is empty.");
                errTv.setVisibility(View.VISIBLE);
                return;
            }
            CharSequence text = clip.getItemAt(0).coerceToText(requireContext());
            String pasted = text == null ? "" : text.toString().trim();
            java.util.regex.Matcher code = java.util.regex.Pattern
                    .compile("(?<![A-Za-z0-9_])([A-Za-z0-9_]{4,20}#[0-9]{4,6})(?![0-9])")
                    .matcher(pasted);
            if (code.find()) pasted = code.group(1);
            userEt.setText(pasted);
            userEt.setSelection(userEt.length());
            errTv.setVisibility(View.GONE);
        });

        saveBtn.setOnClickListener(v -> {
            String rawUser = userEt.getText().toString().trim();
            String normalized = FirebaseSocialManager.normalizeCode(rawUser);
            if (normalized == null) {
                showDialogError(errTv,
                        "Use Name#1234: at least 4 letters, then # and a number tag.");
                return;
            }

            String server = srvEt.getText().toString().trim();
            String note = noteEt.getText().toString().trim();

            if (editing != null) {
                saveBtn.setEnabled(false);
                saveBtn.setAlpha(0.6f);
                FirebaseSocialManager.updateFriendMeta(mIdentity, editing.uid,
                        server, note, null, new FirebaseSocialManager.SimpleCallback() {
                            @Override
                            public void onSuccess() {
                                if (!isAdded() || getView() == null) return;
                                editing.server = server;
                                editing.note = note;
                                applyFilter();
                                dialog.dismiss();
                                Toast.makeText(requireContext(),
                                        "Updated " + editing.displayName(), Toast.LENGTH_SHORT).show();
                            }

                            @Override
                            public void onError(@NonNull String message) {
                                saveBtn.setEnabled(true);
                                saveBtn.setAlpha(1f);
                                showDialogError(errTv, message);
                            }
                        });
                return;
            }

            for (FirebaseSocialManager.FriendEntry existing : mAllFriends) {
                if (existing.displayName().equalsIgnoreCase(normalized)) {
                    showDialogError(errTv, normalized + " is already in your friends list.");
                    return;
                }
            }

            errTv.setVisibility(View.GONE);
            saveBtn.setEnabled(false);
            saveBtn.setAlpha(0.6f);
            saveBtn.setText("CHECKING…");

            FirebaseSocialManager.lookupUser(normalized, new FirebaseSocialManager.UserCallback() {
                @Override
                public void onResult(@Nullable FirebaseSocialManager.User user) {
                    if (!isAdded()) return;
                    if (user == null) {
                        saveBtn.setEnabled(true);
                        saveBtn.setAlpha(1f);
                        saveBtn.setText("SEND REQUEST");
                        showDialogError(errTv, "User does not exist");
                        return;
                    }
                    FirebaseSocialManager.sendFriendRequest(mIdentity, user,
                            new FirebaseSocialManager.SimpleCallback() {
                                @Override
                                public void onSuccess() {
                                    if (!isAdded() || getView() == null) return;
                                    dialog.dismiss();
                                    Toast.makeText(requireContext(),
                                            "Friend request sent to " + user.nameWithTag(),
                                            Toast.LENGTH_LONG).show();
                                }

                                @Override
                                public void onError(@NonNull String message) {
                                    saveBtn.setEnabled(true);
                                    saveBtn.setAlpha(1f);
                                    saveBtn.setText("SEND REQUEST");
                                    showDialogError(errTv, message);
                                }
                            });
                }

                @Override
                public void onError(@NonNull String message) {
                    if (!isAdded()) return;
                    saveBtn.setEnabled(true);
                    saveBtn.setAlpha(1f);
                    saveBtn.setText("SEND REQUEST");
                    showDialogError(errTv, message);
                }
            });
        });
        dialog.show();
    }

    private void showDialogError(@NonNull TextView errorView, @NonNull String message) {
        errorView.setText(message);
        errorView.setVisibility(View.VISIBLE);
    }

    private void confirmRemove(@NonNull FirebaseSocialManager.FriendEntry f) {
        new CsConfirmDialog(requireContext())
                .kicker("FRIENDS")
                .title("Remove " + f.username + "?")
                .message("They will be removed from your Firebase friends roster and from their roster too.")
                .detail(f.tag.isEmpty() ? f.username : f.displayName())
                .cancelLabel("Cancel")
                .danger("Remove", () -> FirebaseSocialManager.removeFriend(mIdentity, f.uid,
                        new FirebaseSocialManager.SimpleCallback() {
                            @Override
                            public void onSuccess() { }

                            @Override
                            public void onError(@NonNull String message) {
                                if (isAdded()) {
                                    Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                                }
                            }
                        }))
                .show();
    }

    // ── Actions & Launch Helpers ───────────────────────────────────────────

    private void openServerHub() {
        if (!isAdded()) return;
        Intent intent = new Intent(requireContext(), ServerHubActivity.class);
        intent.putExtra(ServerHubActivity.EXTRA_PROFILE_KEY, mActiveProfileKey);
        startActivity(intent);
    }

    private void openChatsHub() {
        if (!isAdded()) return;
        Tools.swapFragment(requireActivity(), ChatsFragment.class, ChatsFragment.TAG, null);
    }

    /** Opens (or lazily creates) the Firebase DM with an accepted friend. */
    private void openDirectChat(@NonNull FirebaseSocialManager.FriendEntry friend) {
        if (!isAdded() || mIdentity == null) return;
        FirebaseChatManager.openOrCreateDirect(mIdentity, friend,
                new FirebaseChatManager.ChatReadyCallback() {
                    @Override
                    public void onReady(@NonNull String chatId, @NonNull String title) {
                        if (!isAdded()) return;
                        Bundle args = new Bundle();
                        args.putString(ChatsFragment.EXTRA_CHAT_ID, chatId);
                        args.putString(ChatsFragment.EXTRA_CHAT_TITLE, title);
                        Tools.swapFragment(requireActivity(), ChatsFragment.class,
                                ChatsFragment.TAG, args);
                    }

                    @Override
                    public void onError(@NonNull String message) {
                        if (isAdded()) {
                            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private void joinServerAddress(@NonNull String address) {
        joinServerAddress(address, null);
    }

    /** Queues a one-tap join and launches with the friend's matching MC version. */
    private void joinServerAddress(@NonNull String address, @Nullable String mcVersion) {
        if (!isAdded()) return;
        Context ctx = requireContext();
        try {
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString(LauncherPreferences.PREF_KEY_CURRENT_PROFILE, mActiveProfileKey)
                    .apply();
        } catch (Throwable ignored) {}
        ServerStore.setPending(ctx, mActiveProfileKey, address);
        try {
            ServerListSync.syncToGameDir(ctx, mActiveProfileKey);
        } catch (Throwable ignored) {}
        Intent intent = new Intent(ctx, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_PROFILE_KEY, mActiveProfileKey);
        intent.putExtra(MainActivity.INTENT_MINECRAFT_VERSION,
                TextUtils.isEmpty(mcVersion) ? null : mcVersion.trim());
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(intent);
        } catch (Throwable t) {
            Toast.makeText(ctx, "Could not launch Minecraft: " + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void copyFriendCode() {
        if (!isAdded()) return;
        ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Devil Friend Code", mSelfFriendCode));
            Toast.makeText(requireContext(), "Copied " + mSelfFriendCode, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareText(@NonNull String body) {
        if (!isAdded()) return;
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "DEVIL LAUNCHER PRO — Invite");
        send.putExtra(Intent.EXTRA_TEXT, body);
        try {
            startActivity(Intent.createChooser(send, "Share Invite"));
        } catch (Throwable t) {
            Toast.makeText(requireContext(), "No share app available", Toast.LENGTH_SHORT).show();
        }
    }

    private void openUrl(@NonNull String url) {
        if (!isAdded()) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            Tools.showError(requireContext(), t);
        }
    }

    private String resolveActiveProfileKey() {
        try {
            if (LauncherPreferences.DEFAULT_PREF != null) {
                String k = LauncherPreferences.DEFAULT_PREF.getString(
                        LauncherPreferences.PREF_KEY_CURRENT_PROFILE, "default");
                if (!TextUtils.isEmpty(k)) return k;
            }
        } catch (Throwable ignored) {}
        return "default";
    }

    private void loadMinecraftHead(@NonNull final String username, @NonNull final AvatarView target) {
        AvatarThumbLoader.loadMinecraftHead(target, username, 96,
                R.drawable.ic_profile_player);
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

    @Override
    public void onDestroyView() {
        mPingRequestId++;
        if (mSocialSession != null) {
            mSocialSession.stop();
            mSocialSession = null;
        }
        if (mInvitesSession != null) { mInvitesSession.stop(); mInvitesSession = null; }
        if (mMyWorldStatusSession != null) { mMyWorldStatusSession.stop(); mMyWorldStatusSession = null; }
        if (mFriendWorldStatusSession != null) { mFriendWorldStatusSession.stop(); mFriendWorldStatusSession = null; }
        mBadgeRequestGeneration++;
        mSelfBadges = null;
        mBadgeStrip = null;
        mBadgeCount = null;
        mBadgeViewAll = null;
        super.onDestroyView();
        mMain.removeCallbacksAndMessages(null);
    }

    // ── Adapters ────────────────────────────────────────────────────────────

    private static FirebaseSocialManager.FriendEntry copyFriend(
            FirebaseSocialManager.FriendEntry src) {
        FirebaseSocialManager.FriendEntry copy = new FirebaseSocialManager.FriendEntry();
        if (src == null) return copy;
        copy.uid = src.uid;
        copy.username = src.username;
        copy.tag = src.tag;
        copy.friendCode = src.friendCode;
        copy.server = src.server;
        copy.note = src.note;
        copy.favorite = src.favorite;
        copy.addedAt = src.addedAt;
        copy.status = src.status;
        copy.mcVersion = src.mcVersion;
        copy.serverIp = src.serverIp;
        copy.bio = src.bio;
        copy.favoritePvpMode = src.favoritePvpMode;
        copy.equippedTheme = src.equippedTheme;
        copy.pinnedBadges = src.pinnedBadges;
        return copy;
    }

    private static FirebaseSocialManager.InboxItem copyInbox(FirebaseSocialManager.InboxItem src) {
        FirebaseSocialManager.InboxItem copy = new FirebaseSocialManager.InboxItem();
        if (src == null) return copy;
        copy.id = src.id;
        copy.type = src.type;
        copy.title = src.title;
        copy.body = src.body;
        copy.fromUid = src.fromUid;
        copy.fromUsername = src.fromUsername;
        copy.fromTag = src.fromTag;
        copy.fromCode = src.fromCode;
        copy.fromDisplayName = src.fromDisplayName;
        copy.status = src.status;
        copy.read = src.read;
        copy.createdAt = src.createdAt;
        return copy;
    }

    private static boolean sameFriendContent(@NonNull FirebaseSocialManager.FriendEntry a,
                                             @NonNull FirebaseSocialManager.FriendEntry b) {
        return TextUtils.equals(a.uid, b.uid)
                && TextUtils.equals(a.username, b.username)
                && TextUtils.equals(a.tag, b.tag)
                && TextUtils.equals(a.friendCode, b.friendCode)
                && TextUtils.equals(a.server, b.server)
                && TextUtils.equals(a.note, b.note)
                && a.favorite == b.favorite
                && a.addedAt == b.addedAt
                && TextUtils.equals(a.status, b.status)
                && TextUtils.equals(a.mcVersion, b.mcVersion)
                && TextUtils.equals(a.serverIp, b.serverIp)
                && TextUtils.equals(a.bio, b.bio)
                && TextUtils.equals(a.favoritePvpMode, b.favoritePvpMode)
                && TextUtils.equals(a.equippedTheme, b.equippedTheme)
                && TextUtils.equals(a.pinnedBadges, b.pinnedBadges);
    }

    private static boolean sameInboxContent(@NonNull FirebaseSocialManager.InboxItem a,
                                            @NonNull FirebaseSocialManager.InboxItem b) {
        return TextUtils.equals(a.id, b.id)
                && TextUtils.equals(a.type, b.type)
                && TextUtils.equals(a.title, b.title)
                && TextUtils.equals(a.body, b.body)
                && TextUtils.equals(a.fromUid, b.fromUid)
                && TextUtils.equals(a.fromUsername, b.fromUsername)
                && TextUtils.equals(a.fromTag, b.fromTag)
                && TextUtils.equals(a.fromCode, b.fromCode)
                && TextUtils.equals(a.fromDisplayName, b.fromDisplayName)
                && TextUtils.equals(a.status, b.status)
                && a.read == b.read
                && a.createdAt == b.createdAt;
    }

    private final class FriendAdapter extends RecyclerView.Adapter<FriendVH> {
        private List<FirebaseSocialManager.FriendEntry> mSnapshots = new ArrayList<>();

        void submit(@NonNull List<FirebaseSocialManager.FriendEntry> source) {
            final List<FirebaseSocialManager.FriendEntry> oldList = mSnapshots;
            final List<FirebaseSocialManager.FriendEntry> newList =
                    new ArrayList<>(source.size());
            for (FirebaseSocialManager.FriendEntry entry : source) {
                newList.add(copyFriend(entry));
            }
            mSnapshots = newList;
            DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override public int getOldListSize() { return oldList.size(); }
                @Override public int getNewListSize() { return newList.size(); }

                @Override
                public boolean areItemsTheSame(int oldPos, int newPos) {
                    FirebaseSocialManager.FriendEntry a = oldList.get(oldPos);
                    FirebaseSocialManager.FriendEntry b = newList.get(newPos);
                    if (!TextUtils.isEmpty(a.uid) || !TextUtils.isEmpty(b.uid)) {
                        return TextUtils.equals(a.uid, b.uid);
                    }
                    return TextUtils.equals(a.displayName(), b.displayName());
                }

                @Override
                public boolean areContentsTheSame(int oldPos, int newPos) {
                    return sameFriendContent(oldList.get(oldPos), newList.get(newPos));
                }
            }, false).dispatchUpdatesTo(this);
        }

        @NonNull
        @Override
        public FriendVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_friend_card, parent, false);
            FriendVH h = new FriendVH(v);
            h.avatar.setCornerRadiusDp(9f);
            h.btnFav.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mFiltered.size()) return;
                FirebaseSocialManager.FriendEntry f = mFiltered.get(pos);
                f.favorite = !f.favorite;
                sortFriends();
                applyFilter();
                FirebaseSocialManager.updateFriendMeta(mIdentity, f.uid, null, null,
                        f.favorite, null);
            });
            h.btnJoin.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mFiltered.size()) return;
                FirebaseSocialManager.FriendEntry f = mFiltered.get(pos);
                if (TextUtils.isEmpty(h.joinAddress)) {
                    showFriendDialog(f);
                } else {
                    joinServerAddress(h.joinAddress, h.joinVersion);
                }
            });
            h.btnChat.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mFiltered.size()) return;
                openDirectChat(mFiltered.get(pos));
            });
            if (h.btnInvite != null) {
                h.btnInvite.setOnClickListener(view -> {
                    int pos = h.getBindingAdapterPosition();
                    if (pos == RecyclerView.NO_POSITION || pos >= mFiltered.size()) return;
                    showSendWorldInviteDialog(mFiltered.get(pos));
                });
            }
            h.btnRemove.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mFiltered.size()) return;
                confirmRemove(mFiltered.get(pos));
            });
            h.itemView.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mFiltered.size()) return;
                showUserProfileDialog(mFiltered.get(pos));
            });
            return h;
        }

        @Override
        public void onBindViewHolder(@NonNull FriendVH h, int position) {
            final FirebaseSocialManager.FriendEntry f = mFiltered.get(position);
            loadMinecraftHead(f.username, h.avatar);

            h.name.setText(FirebaseSocialManager.displayNameWithoutTag(
                    TextUtils.isEmpty(f.username) ? f.displayName() : f.username));
            // A friend code is still retained for lookup and sharing, but the
            // discriminator is not part of the ordinary roster display.
            h.tag.setVisibility(View.GONE);

            // Profiles v2: bio, favourite PvP mode, equipped theme + pinned badges.
            if (h.bio != null) {
                boolean hasBio = !TextUtils.isEmpty(f.bio);
                h.bio.setVisibility(hasBio ? View.VISIBLE : View.GONE);
                if (hasBio) h.bio.setText(f.bio);
            }
            if (h.profileMeta != null) {
                boolean hasPvp = !TextUtils.isEmpty(f.favoritePvpMode);
                boolean hasTheme = !TextUtils.isEmpty(f.equippedTheme);
                if (hasPvp || hasTheme) {
                    h.profileMeta.setVisibility(View.VISIBLE);
                    h.profileMeta.setText("PVP " + (hasPvp ? f.favoritePvpMode : "—")
                            + "  ·  THEME " + (hasTheme ? f.equippedTheme : "Default"));
                } else {
                    h.profileMeta.setVisibility(View.GONE);
                }
            }
            if (h.pinnedBadges != null && h.badgesScroll != null && h.badges != null) {
                List<String> pinned = FirebaseSocialManager.parsePinnedBadges(f.pinnedBadges);
                h.pinnedBadges.removeAllViews();
                if (!pinned.isEmpty()) {
                    h.pinnedBadges.setVisibility(View.VISIBLE);
                    h.badgesScroll.setVisibility(View.GONE);
                    renderPinnedBadges(h.pinnedBadges, pinned, 18f, f.uid);
                } else {
                    h.pinnedBadges.setTag(R.id.devil_badge_uid, null);
                    h.pinnedBadges.setTag(R.id.devil_badge_role, null);
                    h.pinnedBadges.setVisibility(View.GONE);
                    h.badgesScroll.setVisibility(View.VISIBLE);
                    RoleBadgeUi.bindCollection(h.badges, f.uid);
                }
            } else {
                RoleBadgeUi.bindCollection(h.badges, f.uid);
            }
            bindPresence(h, f);

            h.btnFav.setText(f.favorite ? "★" : "☆");
            h.btnFav.setTextColor(f.favorite ? 0xFFF59E0B : 0xFF9CA3AF);

            FirebaseWorldInviteManager.WorldStatus ws = mFriendWorldStatuses.get(f.uid);
            final boolean canJoinWorld = ws != null && ws.isJoinable();
            final String worldJoinAddress = canJoinWorld ? ws.serverIp : "";
            final String worldJoinVersion = (ws != null && !TextUtils.isEmpty(ws.mcVersion))
                    ? ws.mcVersion : f.mcVersion;
            final String fallbackAddress = TextUtils.isEmpty(f.serverIp) ? f.server : f.serverIp;
            final String joinAddress = !TextUtils.isEmpty(worldJoinAddress)
                    ? worldJoinAddress : fallbackAddress;
            final boolean blockedByWorldStatus = ws != null && !ws.allowFriendsJoin;
            if (blockedByWorldStatus) {
                h.btnJoin.setVisibility(View.GONE);
            } else {
                h.btnJoin.setVisibility(View.VISIBLE);
                h.btnJoin.setText(TextUtils.isEmpty(joinAddress) ? "SET IP" : "JOIN");
            }
            h.joinAddress = joinAddress;
            h.joinVersion = worldJoinVersion;
            if (canJoinWorld && !TextUtils.isEmpty(ws.worldName)) {
                h.meta.setText("WORLD · " + ws.worldName + " · " + ws.serverIp
                        + (ws.allowFriendsJoin ? "  ·  JOIN OPEN" : ""));
            }
        }

        @Override
        public void onViewRecycled(@NonNull FriendVH holder) {
            super.onViewRecycled(holder);
            RoleBadgeUi.clearCollection(holder.badges);
            if (holder.pinnedBadges != null) {
                holder.pinnedBadges.setTag(R.id.devil_badge_uid, null);
                holder.pinnedBadges.setTag(R.id.devil_badge_role, null);
                holder.pinnedBadges.removeAllViews();
            }
            AvatarThumbLoader.clear(holder.avatar);
        }

        @Override
        public int getItemCount() {
            return mFiltered.size();
        }
    }

    private final class InboxAdapter extends RecyclerView.Adapter<InboxVH> {
        private List<FirebaseSocialManager.InboxItem> mSnapshots = new ArrayList<>();

        void submit(@NonNull List<FirebaseSocialManager.InboxItem> source) {
            final List<FirebaseSocialManager.InboxItem> oldList = mSnapshots;
            final List<FirebaseSocialManager.InboxItem> newList =
                    new ArrayList<>(source.size());
            for (FirebaseSocialManager.InboxItem item : source) {
                newList.add(copyInbox(item));
            }
            mSnapshots = newList;
            DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override public int getOldListSize() { return oldList.size(); }
                @Override public int getNewListSize() { return newList.size(); }

                @Override
                public boolean areItemsTheSame(int oldPos, int newPos) {
                    FirebaseSocialManager.InboxItem a = oldList.get(oldPos);
                    FirebaseSocialManager.InboxItem b = newList.get(newPos);
                    if (!TextUtils.isEmpty(a.id) || !TextUtils.isEmpty(b.id)) {
                        return TextUtils.equals(a.id, b.id);
                    }
                    return TextUtils.equals(a.fromUid, b.fromUid)
                            && TextUtils.equals(a.type, b.type);
                }

                @Override
                public boolean areContentsTheSame(int oldPos, int newPos) {
                    return sameInboxContent(oldList.get(oldPos), newList.get(newPos));
                }
            }, false).dispatchUpdatesTo(this);
        }

        @NonNull
        @Override
        public InboxVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_inbox_card, parent, false);
            InboxVH h = new InboxVH(v);
            h.avatar.setCornerRadiusDp(9f);
            h.accept.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mInboxItems.size()) return;
                FirebaseSocialManager.InboxItem item = mInboxItems.get(pos);
                final String sender = item.senderName();
                FirebaseSocialManager.acceptFriendRequest(
                        mIdentity, item, new FirebaseSocialManager.SimpleCallback() {
                            @Override
                            public void onSuccess() {
                                if (isAdded()) {
                                    Toast.makeText(requireContext(),
                                            "You are now friends with " + sender,
                                            Toast.LENGTH_SHORT).show();
                                }
                            }

                            @Override
                            public void onError(@NonNull String message) {
                                if (isAdded()) {
                                    Toast.makeText(requireContext(), message,
                                            Toast.LENGTH_LONG).show();
                                }
                            }
                        });
            });
            h.decline.setOnClickListener(view -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mInboxItems.size()) return;
                FirebaseSocialManager.InboxItem item = mInboxItems.get(pos);
                final String sender = item.senderName();
                FirebaseSocialManager.declineFriendRequest(
                        mIdentity, item, new FirebaseSocialManager.SimpleCallback() {
                            @Override
                            public void onSuccess() {
                                if (isAdded()) {
                                    Toast.makeText(requireContext(),
                                            "Declined " + sender,
                                            Toast.LENGTH_SHORT).show();
                                }
                            }

                            @Override
                            public void onError(@NonNull String message) {
                                if (isAdded()) {
                                    Toast.makeText(requireContext(), message,
                                            Toast.LENGTH_LONG).show();
                                }
                            }
                        });
            });
            return h;
        }

        @Override
        public void onBindViewHolder(@NonNull InboxVH h, int position) {
            final FirebaseSocialManager.InboxItem item = mInboxItems.get(position);
            h.kind.setText(item.isFriendRequest() ? "FRIEND REQUEST" : "NOTIFICATION");
            String sender = item.senderName();
            String visibleSender = FirebaseSocialManager.displayNameWithoutTag(sender);
            h.name.setText(visibleSender);
            String body = !TextUtils.isEmpty(item.body) ? item.body : item.title;
            // Only replace the known sender prefix; never rewrite message content
            // or the stored Firebase identity.
            if (item.isFriendRequest() && !TextUtils.isEmpty(sender)
                    && !TextUtils.isEmpty(body) && body.startsWith(sender)) {
                body = visibleSender + body.substring(sender.length());
            }
            h.body.setText(body);

            if (!TextUtils.isEmpty(item.fromUsername)) {
                loadMinecraftHead(item.fromUsername, h.avatar);
            } else {
                AvatarThumbLoader.clear(h.avatar);
                h.avatar.setImageResource(R.drawable.ic_profile_player);
            }
            RoleBadgeUi.bind(h.badge, item.fromUid, null);
            h.actions.setVisibility(item.isFriendRequest() ? View.VISIBLE : View.GONE);
        }

        @Override
        public void onViewRecycled(@NonNull InboxVH holder) {
            super.onViewRecycled(holder);
            RoleBadgeUi.clear(holder.badge);
            AvatarThumbLoader.clear(holder.avatar);
        }

        @Override
        public int getItemCount() {
            return mInboxItems.size();
        }
    }

    private static final class FriendVH extends RecyclerView.ViewHolder {
        final AvatarView avatar;
        final TextView name, tag, meta, bio, profileMeta;
        final View presence;
        final LinearLayout badges, pinnedBadges;
        final View badgesScroll;
        final TextView btnFav, btnJoin, btnChat, btnInvite, btnRemove;
        String joinAddress = "";
        String joinVersion = null;

        FriendVH(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.item_fr_avatar);
            name = v.findViewById(R.id.item_fr_name);
            tag = v.findViewById(R.id.item_fr_tag);
            meta = v.findViewById(R.id.item_fr_meta);
            bio = v.findViewById(R.id.item_fr_bio);
            profileMeta = v.findViewById(R.id.item_fr_profile_meta);
            presence = v.findViewById(R.id.item_fr_presence);
            badges = v.findViewById(R.id.item_fr_badges);
            pinnedBadges = v.findViewById(R.id.item_fr_pinned_badges);
            badgesScroll = v.findViewById(R.id.item_fr_badges_scroll);
            btnFav = v.findViewById(R.id.item_fr_btn_fav);
            btnJoin = v.findViewById(R.id.item_fr_btn_join);
            btnChat = v.findViewById(R.id.item_fr_btn_chat);
            btnInvite = v.findViewById(R.id.item_fr_btn_invite);
            btnRemove = v.findViewById(R.id.item_fr_btn_remove);
        }
    }

    private static final class InboxVH extends RecyclerView.ViewHolder {
        final AvatarView avatar;
        final ImageView badge;
        final TextView kind, name, body, accept, decline;
        final View actions;

        InboxVH(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.item_inbox_avatar);
            badge = v.findViewById(R.id.item_inbox_role_badge);
            kind = v.findViewById(R.id.item_inbox_kind);
            name = v.findViewById(R.id.item_inbox_name);
            body = v.findViewById(R.id.item_inbox_body);
            actions = v.findViewById(R.id.item_inbox_actions);
            accept = v.findViewById(R.id.item_inbox_accept);
            decline = v.findViewById(R.id.item_inbox_decline);
        }
    }
}
