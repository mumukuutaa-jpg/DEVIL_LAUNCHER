package net.kdt.pojavlaunch.fragments;

import android.Manifest;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.CsLinks;
import net.kdt.pojavlaunch.MainActivity;
import net.kdt.pojavlaunch.PojavProfile;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.friends.FirebaseFriendsRepository;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;
import net.kdt.pojavlaunch.servers.ServerEntry;
import net.kdt.pojavlaunch.servers.ServerHubActivity;
import net.kdt.pojavlaunch.servers.ServerListSync;
import net.kdt.pojavlaunch.servers.ServerPinger;
import net.kdt.pojavlaunch.servers.ServerStore;
import net.kdt.pojavlaunch.ui.AvatarView;
import net.kdt.pojavlaunch.ui.CsConfirmDialog;
import net.kdt.pojavlaunch.utils.animation.MotionSpeed;
import net.kdt.pojavlaunch.value.MinecraftAccount;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * DEVIL LAUNCHER PRO — Friends &amp; Multiplayer Hub.
 *
 * <p>Provides:
 * <ul>
 *   <li>A Firebase Realtime Database Friends roster with live Minecraft head avatars
 *       (mc-heads.net), Devil Friend Codes, favorites, search, shareable invites,
 *       and 1-tap server joining.</li>
 *   <li>Quick direct server ping &amp; join backed by {@link ServerPinger} + {@link ServerStore},
 *       and quick access to {@link ServerHubActivity}.</li>
 *   <li>Simple Voice Chat microphone permission check + Devil Launcher community links.</li>
 * </ul>
 */
public class FriendsFragment extends Fragment {

    public static final String TAG = "FriendsFragment";

    private static final int MAX_AVATAR_CACHE = 64;

    private static final Map<String, Bitmap> sAvatarCache = new ConcurrentHashMap<>();
    private static final ExecutorService sNetPool = Executors.newFixedThreadPool(3);

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final List<FirebaseFriendsRepository.FriendProfile> mAllFriends = new ArrayList<>();
    private final List<FirebaseFriendsRepository.FriendProfile> mFiltered = new ArrayList<>();

    private FriendAdapter mAdapter;
    private boolean mFavsOnly = false;
    private String mQuery = "";
    private String mSelfUsername = "Player";
    private String mSelfFriendCode = "Player#0000";
    private String mActiveProfileKey = "default";
    private int mPingRequestId;

    private View mPaneFriends, mPaneMultiplayer, mPaneVoice;
    private TextView mTabFriends, mTabMultiplayer, mTabVoice;
    private TextView mStatTotal, mStatFavs;
    private View mEmptyState;
    private TextView mEmptyTitle, mEmptySubtitle;
    private RecyclerView mRecycler;
    private TextView mMicStatusBadge, mBtnMicPerm;
    private View mInboxBadge;

    private final FirebaseFriendsRepository.Listener mRepositoryListener =
            new FirebaseFriendsRepository.Listener() {
                @Override
                public void onFriendsChanged(@NonNull List<FirebaseFriendsRepository.FriendProfile> friends) {
                    loadFriendsFromRepository();
                }

                @Override
                public void onUnreadChanged(int unreadCount) {
                    updateInboxBadge(unreadCount);
                }

                @Override
                public void onError(@NonNull String message) {
                    if (isAdded()) {
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                }
            };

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

    public FriendsFragment() {
        super(R.layout.fragment_friends);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        mActiveProfileKey = resolveActiveProfileKey();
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
        mTabFriends = view.findViewById(R.id.fr_tab_btn_friends);
        mTabMultiplayer = view.findViewById(R.id.fr_tab_btn_multiplayer);
        mTabVoice = view.findViewById(R.id.fr_tab_btn_voice);

        UiMotion.pressFeedback(mTabFriends, mTabMultiplayer, mTabVoice);
        mTabFriends.setOnClickListener(v -> selectTab(0));
        mTabMultiplayer.setOnClickListener(v -> selectTab(1));
        mTabVoice.setOnClickListener(v -> selectTab(2));

        // Left sidebar buttons
        mStatTotal = view.findViewById(R.id.fr_stat_total);
        mStatFavs = view.findViewById(R.id.fr_stat_favs);

        View btnCopy = view.findViewById(R.id.fr_btn_copy_code);
        View btnShare = view.findViewById(R.id.fr_btn_share_code);
        View btnAdd = view.findViewById(R.id.fr_btn_add_friend);
        View btnInbox = view.findViewById(R.id.fr_btn_inbox);
        View btnHubSide = view.findViewById(R.id.fr_btn_open_hub_side);
        mInboxBadge = view.findViewById(R.id.fr_inbox_badge);
        UiMotion.pressFeedback(btnCopy, btnShare, btnAdd, btnInbox, btnHubSide);

        btnCopy.setOnClickListener(v -> copyFriendCode());
        btnShare.setOnClickListener(v -> shareText(
                "Add me on DEVIL LAUNCHER PRO! My Friend Code is " + mSelfFriendCode
                        + " (Minecraft: " + mSelfUsername + "). Join our Discord: " + CsLinks.DISCORD));
        btnAdd.setOnClickListener(v -> showFriendDialog(null));
        if (btnInbox != null) {
            btnInbox.setOnClickListener(v -> {
                if (isAdded()) {
                    Tools.swapFragment(requireActivity(), InboxFragment.class, InboxFragment.TAG, null);
                }
            });
        }
        btnHubSide.setOnClickListener(v -> openServerHub());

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
            btnFavFilter.setTextColor(mFavsOnly ? Color.WHITE : 0xFFE5D2D7);
            applyFilter();
        });

        // Tab 2: Multiplayer & Servers
        wireMultiplayerTab(view);

        // Tab 3: Voice & Community
        wireVoiceTab(view);

        // Load the Firebase-backed roster & open initial tab.
        FirebaseFriendsRepository.addListener(mRepositoryListener);
        loadFriendsFromRepository();
        updateInboxBadge(FirebaseFriendsRepository.getUnreadCount());
        selectTab(0);
    }

    private void loadSelfIdentity(@NonNull View root) {
        Context ctx = requireContext();
        boolean isMs = false;
        try {
            MinecraftAccount acc = PojavProfile.getCurrentProfileContent(ctx, null);
            if (acc != null && !TextUtils.isEmpty(acc.username)) {
                mSelfUsername = acc.username.trim();
                isMs = acc.isMicrosoft;
            }
        } catch (Throwable ignored) {}

        // Register / sign in the player in Firebase RTDB and use the stable
        // Name#1234 code stored for this device + username.
        String display = FirebaseFriendsRepository.start(ctx, mSelfUsername);
        String resolvedUsername = FirebaseFriendsRepository.getSelfUsername();
        if (!TextUtils.isEmpty(resolvedUsername)) mSelfUsername = resolvedUsername;
        if (!TextUtils.isEmpty(display)) mSelfFriendCode = display;

        TextView nameTv = root.findViewById(R.id.fr_self_name);
        TextView badgeTv = root.findViewById(R.id.fr_self_account_badge);
        TextView profTv = root.findViewById(R.id.fr_self_profile_label);
        TextView codeTv = root.findViewById(R.id.fr_self_code);
        AvatarView selfAvatar = root.findViewById(R.id.fr_self_avatar);

        if (nameTv != null) nameTv.setText(mSelfUsername);
        if (badgeTv != null) badgeTv.setText(isMs ? "MICROSOFT" : "LOCAL");
        if (profTv != null) profTv.setText(mActiveProfileKey);
        if (codeTv != null) codeTv.setText(mSelfFriendCode);
        if (selfAvatar != null) {
            loadMinecraftHead(mSelfUsername, selfAvatar);
        }
    }

    private void selectTab(int idx) {
        mTabFriends.setSelected(idx == 0);
        mTabMultiplayer.setSelected(idx == 1);
        mTabVoice.setSelected(idx == 2);
        mTabFriends.setTextColor(idx == 0 ? Color.WHITE : 0xFFD9C3C9);
        mTabMultiplayer.setTextColor(idx == 1 ? Color.WHITE : 0xFFD9C3C9);
        mTabVoice.setTextColor(idx == 2 ? Color.WHITE : 0xFFD9C3C9);

        mPaneFriends.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        mPaneMultiplayer.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        mPaneVoice.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);

        View active = idx == 0 ? mPaneFriends : (idx == 1 ? mPaneMultiplayer : mPaneVoice);
        if (MotionSpeed.isEnabled() && active != null) {
            active.setAlpha(0f);
            active.animate().alpha(1f).setDuration(MotionSpeed.scale(180L)).start();
        }
        if (idx == 2) updateMicStatus();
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
        mMicStatusBadge.setTextColor(ok ? 0xFF86EFAC : 0xFFFFBA75);
        if (mBtnMicPerm != null) {
            mBtnMicPerm.setText(ok ? "MICROPHONE READY  ✓" : "ENABLE MICROPHONE ACCESS");
        }
    }

    // ── Firebase Friends & Dialogs ─────────────────────────────────────────

    private void loadFriendsFromRepository() {
        if (!isAdded()) return;
        mAllFriends.clear();
        mAllFriends.addAll(FirebaseFriendsRepository.getFriends());
        sortFriends();
        applyFilter();
    }

    private void updateInboxBadge(int unreadCount) {
        if (mInboxBadge != null) {
            mInboxBadge.setVisibility(unreadCount > 0 ? View.VISIBLE : View.GONE);
        }
    }

    private void sortFriends() {
        Collections.sort(mAllFriends, (a, b) -> {
            if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
            return a.fullName().compareToIgnoreCase(b.fullName());
        });
    }

    private void applyFilter() {
        mFiltered.clear();
        int favCount = 0;
        for (FirebaseFriendsRepository.FriendProfile f : mAllFriends) {
            if (f.favorite) favCount++;
            if (mFavsOnly && !f.favorite) continue;
            if (!mQuery.isEmpty()) {
                String hay = (f.fullName() + " " + f.key + " " + f.server + " " + f.note)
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
                    mEmptySubtitle.setText("Add friends by their Devil Friend Code. Incoming requests land in your Inbox.");
                } else {
                    mEmptyTitle.setText("No Matching Friends");
                    mEmptySubtitle.setText("Try clearing your search filter or disabling the Favorites toggle.");
                }
            }
        }
        if (mRecycler != null) mRecycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (mAdapter != null) mAdapter.notifyDataSetChanged();
    }

    private void showFriendDialog(@Nullable final FirebaseFriendsRepository.FriendProfile editing) {
        if (!isAdded()) return;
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
            saveBtn.setText("UPDATE");
            userEt.setText(editing.fullName());
            userEt.setEnabled(false);
            srvEt.setText(editing.server);
            noteEt.setText(editing.note);
        } else {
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
                    .compile("(?<![A-Za-z0-9_])([A-Za-z0-9_]{4,16}#[0-9]{4})(?![0-9])")
                    .matcher(pasted);
            if (code.find()) pasted = code.group(1);
            userEt.setText(pasted);
            userEt.setSelection(userEt.length());
            errTv.setVisibility(View.GONE);
        });
        saveBtn.setOnClickListener(v -> {
            if (editing != null) {
                editing.server = srvEt.getText().toString().trim();
                editing.note = noteEt.getText().toString().trim();
                FirebaseFriendsRepository.setFriendMeta(editing.key, editing.favorite,
                        editing.server, editing.note);
                applyFilter();
                dialog.dismiss();
                Toast.makeText(requireContext(), "Updated " + editing.fullName(), Toast.LENGTH_SHORT).show();
                return;
            }

            String rawUser = userEt.getText().toString().trim();
            String validationError = FirebaseFriendsRepository.validateDisplayName(rawUser);
            if (validationError != null) {
                errTv.setText(validationError);
                errTv.setVisibility(View.VISIBLE);
                return;
            }
            FirebaseFriendsRepository.NameParts parts =
                    FirebaseFriendsRepository.parseDisplayName(rawUser);
            if (parts == null) {
                errTv.setText(FirebaseFriendsRepository.ERROR_INVALID);
                errTv.setVisibility(View.VISIBLE);
                return;
            }
            if (parts.key.equals(FirebaseFriendsRepository.getSelfKey())) {
                errTv.setText(FirebaseFriendsRepository.ERROR_SELF);
                errTv.setVisibility(View.VISIBLE);
                return;
            }
            for (FirebaseFriendsRepository.FriendProfile existing : mAllFriends) {
                if (existing.key.equals(parts.key)) {
                    errTv.setText(FirebaseFriendsRepository.ERROR_ALREADY_FRIEND);
                    errTv.setVisibility(View.VISIBLE);
                    return;
                }
            }

            errTv.setVisibility(View.GONE);
            saveBtn.setEnabled(false);
            saveBtn.setText("CHECKING…");
            FirebaseFriendsRepository.sendFriendRequest(rawUser, (success, message) -> {
                if (!isAdded()) return;
                if (!success) {
                    errTv.setText(message == null ? FirebaseFriendsRepository.ERROR_NOT_EXISTS : message);
                    errTv.setVisibility(View.VISIBLE);
                    saveBtn.setEnabled(true);
                    saveBtn.setText("SEND REQUEST");
                    return;
                }
                dialog.dismiss();
                Toast.makeText(requireContext(),
                        message == null ? "Friend request sent." : message,
                        Toast.LENGTH_SHORT).show();
            });
        });
        dialog.show();
    }

    private void confirmRemove(@NonNull FirebaseFriendsRepository.FriendProfile f) {
        new CsConfirmDialog(requireContext())
                .kicker("FRIENDS")
                .title("Remove " + f.fullName() + "?")
                .message("This removes the friendship from Firebase for both players.")
                .detail(f.fullName())
                .cancelLabel("Cancel")
                .danger("Remove", () -> {
                    mAllFriends.remove(f);
                    applyFilter();
                    FirebaseFriendsRepository.removeFriend(f.key, (success, message) -> {
                        if (isAdded() && message != null) {
                            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
                        }
                    });
                })
                .show();
    }

    // ── Actions & Launch Helpers ───────────────────────────────────────────

    private void openServerHub() {
        if (!isAdded()) return;
        Intent intent = new Intent(requireContext(), ServerHubActivity.class);
        intent.putExtra(ServerHubActivity.EXTRA_PROFILE_KEY, mActiveProfileKey);
        startActivity(intent);
    }

    private void joinServerAddress(@NonNull String address) {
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
        final String key = username.toLowerCase(Locale.ROOT);
        target.setTag(key);
        Bitmap cached = sAvatarCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageResource(R.drawable.ic_profile_player);
        sNetPool.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String encoded = URLEncoder.encode(username, "UTF-8");
                URL url = new URL("https://mc-heads.net/avatar/" + encoded + "/96");
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(4500);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent", "Devil-Launcher-Pro/1.0");
                if (conn.getResponseCode() == 200) {
                    try (InputStream is = conn.getInputStream()) {
                        Bitmap bmp = BitmapFactory.decodeStream(is);
                        if (bmp != null) {
                            if (sAvatarCache.size() >= MAX_AVATAR_CACHE) sAvatarCache.clear();
                            sAvatarCache.put(key, bmp);
                            mMain.post(() -> {
                                if (isAdded() && key.equals(target.getTag())) {
                                    target.setImageBitmap(bmp);
                                }
                            });
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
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
        FirebaseFriendsRepository.removeListener(mRepositoryListener);
        super.onDestroyView();
        mMain.removeCallbacksAndMessages(null);
    }

    // ── Adapter ────────────────────────────────────────────────────────────

    private final class FriendAdapter extends RecyclerView.Adapter<FriendVH> {
        @NonNull
        @Override
        public FriendVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_friend_card, parent, false);
            return new FriendVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull FriendVH h, int position) {
            final FirebaseFriendsRepository.FriendProfile f = mFiltered.get(position);
            h.avatar.setCornerRadiusDp(9f);
            loadMinecraftHead(f.username, h.avatar);

            h.name.setText(f.username);
            if (!f.tag.isEmpty()) {
                h.tag.setVisibility(View.VISIBLE);
                h.tag.setText(f.tag);
            } else {
                h.tag.setVisibility(View.GONE);
            }

            if (!f.server.isEmpty() && !f.note.isEmpty()) {
                h.meta.setText(f.server + "  ·  " + f.note);
            } else if (!f.server.isEmpty()) {
                h.meta.setText("SERVER · " + f.server);
            } else if (!f.note.isEmpty()) {
                h.meta.setText(f.note);
            } else {
                h.meta.setText("Tap card to add server IP or note");
            }

            h.btnFav.setText(f.favorite ? "★" : "☆");
            h.btnFav.setTextColor(f.favorite ? 0xFFFFBA52 : 0xFFC9B2B8);
            h.btnFav.setOnClickListener(v -> {
                f.favorite = !f.favorite;
                sortFriends();
                applyFilter();
                FirebaseFriendsRepository.setFriendMeta(f.key, f.favorite, f.server, f.note);
            });

            h.btnJoin.setText(f.server.isEmpty() ? "SET IP" : "JOIN");
            h.btnJoin.setOnClickListener(v -> {
                if (f.server.isEmpty()) {
                    showFriendDialog(f);
                } else {
                    joinServerAddress(f.server);
                }
            });

            h.btnRemove.setOnClickListener(v -> confirmRemove(f));
            h.itemView.setOnClickListener(v -> showFriendDialog(f));
        }

        @Override
        public int getItemCount() {
            return mFiltered.size();
        }
    }

    private static final class FriendVH extends RecyclerView.ViewHolder {
        final AvatarView avatar;
        final TextView name, tag, meta;
        final TextView btnFav, btnJoin, btnRemove;

        FriendVH(@NonNull View v) {
            super(v);
            avatar = v.findViewById(R.id.item_fr_avatar);
            name = v.findViewById(R.id.item_fr_name);
            tag = v.findViewById(R.id.item_fr_tag);
            meta = v.findViewById(R.id.item_fr_meta);
            btnFav = v.findViewById(R.id.item_fr_btn_fav);
            btnJoin = v.findViewById(R.id.item_fr_btn_join);
            btnRemove = v.findViewById(R.id.item_fr_btn_remove);
        }
    }
}
