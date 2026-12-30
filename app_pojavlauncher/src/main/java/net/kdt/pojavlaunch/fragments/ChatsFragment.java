package net.kdt.pojavlaunch.fragments;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.remote.FirebaseChatManager;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import net.kdt.pojavlaunch.ui.RoleBadgeUi;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * DEVIL LAUNCHER PRO — Chats hub.
 *
 * <p>One screen for real-time 1-on-1 DMs and named group chats, backed by the
 * same Firebase Realtime Database instance as the friends roster. The top
 * segmented control lists both chat kinds (DIRECT / GROUPS); tapping a row
 * opens the live thread with sender name, timestamp and message bubbles.</p>
 */
public class ChatsFragment extends Fragment {

    public static final String TAG = "ChatsFragment";
    public static final String EXTRA_CHAT_ID = "extra_chat_id";
    public static final String EXTRA_CHAT_TITLE = "extra_chat_title";

    private static final int TAB_DIRECT = 0;
    private static final int TAB_GROUPS = 1;

    private FirebaseSocialManager.Identity mIdentity;
    private FirebaseChatManager.ChatListSession mListSession;
    private FirebaseChatManager.ThreadSession mThreadSession;
    private FirebaseSocialManager.Session mPickerSession;
    private Dialog mPickerDialog;

    private final List<FirebaseChatManager.ChatSummary> mAllChats = new ArrayList<>();
    private final List<FirebaseChatManager.ChatSummary> mVisibleChats = new ArrayList<>();
    private final List<FirebaseChatManager.Message> mMessages = new ArrayList<>();

    private ChatAdapter mChatAdapter;
    private MessageAdapter mMessageAdapter;

    private View mListPane, mThreadPane;
    private TextView mTabDirect, mTabGroups, mChatsSummary;
    private TextView mEmptyTitle, mEmptySubtitle;
    private View mEmptyState;
    private RecyclerView mChatRecycler;
    private RecyclerView mMessageRecycler;
    private View mThreadEmpty;
    private TextView mThreadTitle, mThreadSubtitle;
    private EditText mComposer;
    private TextView mSendButton;

    private int mTab = TAB_DIRECT;
    private int mLastMessageCount = 0;
    private boolean mSending = false;
    private String mOpenChatId;
    private String mOpenChatTitle = "";

    private final FirebaseChatManager.ChatListListener mListListener =
            new FirebaseChatManager.ChatListListener() {
                @Override
                public void onChats(@NonNull List<FirebaseChatManager.ChatSummary> chats) {
                    if (!isResumed() || getView() == null) return;
                    mAllChats.clear();
                    mAllChats.addAll(chats);
                    applyFilter();
                }

                @Override
                public void onError(@NonNull String message) {
                    if (isResumed()) {
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                }
            };

    public ChatsFragment() {
        super(R.layout.fragment_chats);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        net.kdt.pojavlaunch.notifications.SocialNotifications.refresh(requireContext());
        net.kdt.pojavlaunch.notifications.SocialNotifications.requestPermission(requireActivity());
        mIdentity = FirebaseSocialManager.resolveIdentity(requireContext());
        FirebaseSocialManager.registerSelf(requireContext(), mIdentity, null);

        view.findViewById(R.id.chats_back_button).setOnClickListener(v -> navigateBack());
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new androidx.activity.OnBackPressedCallback(true) {
                    @Override
                    public void handleOnBackPressed() {
                        if (mThreadPane != null && mThreadPane.getVisibility() == View.VISIBLE) {
                            closeThread();
                        } else {
                            navigateBack();
                        }
                    }
                });

        mListPane = view.findViewById(R.id.chats_list_pane);
        mThreadPane = view.findViewById(R.id.chats_thread_pane);
        mTabDirect = view.findViewById(R.id.chats_tab_direct);
        mTabGroups = view.findViewById(R.id.chats_tab_groups);
        View globalTab = view.findViewById(R.id.chats_tab_global);
        mChatsSummary = view.findViewById(R.id.chats_summary);
        mEmptyState = view.findViewById(R.id.chats_empty);
        mEmptyTitle = view.findViewById(R.id.chats_empty_title);
        mEmptySubtitle = view.findViewById(R.id.chats_empty_subtitle);
        mThreadTitle = view.findViewById(R.id.chats_thread_title);
        mThreadSubtitle = view.findViewById(R.id.chats_thread_subtitle);
        mThreadEmpty = view.findViewById(R.id.chats_thread_empty);
        mComposer = view.findViewById(R.id.chats_composer);
        mSendButton = view.findViewById(R.id.chats_send);

        View newDirect = view.findViewById(R.id.chats_new_direct);
        View newGroup = view.findViewById(R.id.chats_new_group);
        View threadBack = view.findViewById(R.id.chats_thread_back);
        UiMotion.pressFeedback(mTabDirect, mTabGroups, globalTab, newDirect, newGroup, threadBack,
                mSendButton);
        mTabDirect.setOnClickListener(v -> selectTab(TAB_DIRECT));
        mTabGroups.setOnClickListener(v -> selectTab(TAB_GROUPS));
        if (globalTab != null) globalTab.setOnClickListener(v -> openGlobalChat());
        newDirect.setOnClickListener(v -> showPickerDialog(false));
        newGroup.setOnClickListener(v -> showPickerDialog(true));
        threadBack.setOnClickListener(v -> closeThread());
        mSendButton.setOnClickListener(v -> sendCurrentMessage());

        mChatRecycler = view.findViewById(R.id.chats_recycler);
        mChatRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mChatRecycler.setHasFixedSize(true);
        mChatRecycler.setItemViewCacheSize(12);
        mChatRecycler.setItemAnimator(null);
        mChatAdapter = new ChatAdapter();
        mChatRecycler.setAdapter(mChatAdapter);

        LinearLayoutManager messageLayout = new LinearLayoutManager(requireContext());
        messageLayout.setStackFromEnd(true);
        mMessageRecycler = view.findViewById(R.id.chats_messages);
        mMessageRecycler.setLayoutManager(messageLayout);
        mMessageRecycler.setHasFixedSize(true);
        mMessageRecycler.setItemViewCacheSize(14);
        mMessageRecycler.setItemAnimator(null);
        mMessageAdapter = new MessageAdapter();
        mMessageRecycler.setAdapter(mMessageAdapter);

        mComposer.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendCurrentMessage();
                return true;
            }
            return false;
        });

        selectTab(TAB_DIRECT);
        applyFilter();

        mListSession = new FirebaseChatManager.ChatListSession(mIdentity, mListListener);

        String chatId = null;
        String chatTitle = null;
        Bundle args = getArguments();
        if (args != null) {
            chatId = args.getString(EXTRA_CHAT_ID);
            chatTitle = args.getString(EXTRA_CHAT_TITLE);
        }
        if (!TextUtils.isEmpty(chatId)) {
            openThread(chatId, chatTitle);
        }
    }

    // ───────────────────────── navigation ─────────────────────────

    private void selectTab(int tab) {
        mTab = tab;
        mTabDirect.setSelected(tab == TAB_DIRECT);
        mTabGroups.setSelected(tab == TAB_GROUPS);
        mTabDirect.setTextColor(tab == TAB_DIRECT ? 0xFFF4F4F5 : 0xFF9CA3AF);
        mTabGroups.setTextColor(tab == TAB_GROUPS ? 0xFFF4F4F5 : 0xFF9CA3AF);
        applyFilter();
    }

    private void openGlobalChat() {
        if (!isAdded()) return;
        Tools.swapFragment(requireActivity(), GlobalChatFragment.class, GlobalChatFragment.TAG, null);
    }

    private void navigateBack() {
        if (!isAdded()) return;
        Fragment parent = getParentFragment();
        if (parent != null) {
            parent.getChildFragmentManager().popBackStackImmediate();
        } else {
            Tools.removeCurrentFragment(requireActivity());
        }
    }

    private void applyFilter() {
        mVisibleChats.clear();
        int directCount = 0;
        int groupCount = 0;
        for (FirebaseChatManager.ChatSummary chat : mAllChats) {
            if (chat.isGroup()) groupCount++;
            else directCount++;
            if (mTab == TAB_DIRECT && !chat.isGroup()) mVisibleChats.add(chat);
            if (mTab == TAB_GROUPS && chat.isGroup()) mVisibleChats.add(chat);
        }

        if (mChatsSummary != null) {
            mChatsSummary.setText(directCount + " direct · " + groupCount + " group"
                    + (groupCount == 1 ? "" : "s") + " · Firebase realtime");
        }

        boolean empty = mVisibleChats.isEmpty();
        if (mEmptyState != null) {
            mEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (empty && mEmptyTitle != null) {
                if (mTab == TAB_GROUPS) {
                    mEmptyTitle.setText("No Group Chats Yet");
                    mEmptySubtitle.setText("Tap ＋ GROUP, name your squad and invite "
                            + "accepted friends. Messages sync live for everyone.");
                } else {
                    mEmptyTitle.setText("No Direct Chats Yet");
                    mEmptySubtitle.setText("Tap ＋ DM to message an accepted friend. "
                            + "Every message syncs instantly through Firebase.");
                }
            }
        }
        if (mChatRecycler != null) {
            mChatRecycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        }
        if (mChatAdapter != null) mChatAdapter.submit(mVisibleChats);
    }

    // ───────────────────────── thread ─────────────────────────

    private void openThread(@NonNull String chatId, @Nullable String fallbackTitle) {
        mOpenChatId = chatId;
        if (isResumed()) {
            mSocialHeartbeat.removeCallbacks(mRenewOpenChat);
            mRenewOpenChat.run();
        }
        mOpenChatTitle = fallbackTitle == null ? "" : fallbackTitle;
        mListPane.setVisibility(View.GONE);
        mThreadPane.setVisibility(View.VISIBLE);
        String initialTitle = TextUtils.isEmpty(mOpenChatTitle) ? "Chat" : FirebaseSocialManager.displayNameWithoutTag(mOpenChatTitle);
        if (TextUtils.isEmpty(initialTitle)) initialTitle = "Chat";
        mThreadTitle.setText(initialTitle);
        mThreadSubtitle.setText("Connecting to Firebase…");
        mMessages.clear();
        mLastMessageCount = 0;
        mMessageAdapter.submit(mMessages);
        updateThreadEmpty();

        if (mThreadSession != null) mThreadSession.stop();
        mThreadSession = new FirebaseChatManager.ThreadSession(chatId,
                new FirebaseChatManager.ThreadListener() {
                    @Override
                    public void onMeta(@NonNull FirebaseChatManager.ChatSummary chat) {
                        if (!isResumed() || getView() == null || !chat.id.equals(mOpenChatId)) return;
                        String title = chat.titleFor(mIdentity.uid);
                        if (!TextUtils.isEmpty(title)) {
                            mOpenChatTitle = title;
                            String displayTitle = chat.isGroup() ? title : FirebaseSocialManager.displayNameWithoutTag(title);
                            if (TextUtils.isEmpty(displayTitle)) displayTitle = chat.isGroup() ? "Group chat" : "Chat";
                            mThreadTitle.setText(displayTitle);
                        }
                        if (chat.isGroup()) {
                            mThreadSubtitle.setText(chat.members.size() + " members · live via Firebase");
                        } else {
                            mThreadSubtitle.setText("Direct chat · live via Firebase");
                        }
                    }

                    @Override
                    public void onMessages(@NonNull List<FirebaseChatManager.Message> messages) {
                        if (!isResumed() || getView() == null) return;
                        int previous = mLastMessageCount;
                        mMessages.clear();
                        mMessages.addAll(messages);
                        mLastMessageCount = mMessages.size();
                        mMessageAdapter.submit(mMessages);
                        updateThreadEmpty();
                        if (mLastMessageCount > previous) scrollToLatest();
                    }

                    @Override
                    public void onError(@NonNull String message) {
                        if (!isAdded()) return;
                        mThreadSubtitle.setText("Connection issue");
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                });
        if (isResumed()) mThreadSession.start();
    }

    private void closeThread() {
        if (mThreadSession != null) {
            mThreadSession.stop();
            mThreadSession = null;
        }
        mOpenChatId = null;
        if (isAdded()) net.kdt.pojavlaunch.notifications.SocialNotifications.setOpenChat(requireContext(), null);
        mThreadPane.setVisibility(View.GONE);
        mListPane.setVisibility(View.VISIBLE);
    }

    private void updateThreadEmpty() {
        if (mThreadEmpty != null) {
            mThreadEmpty.setVisibility(mMessages.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private void scrollToLatest() {
        if (mMessageAdapter.getItemCount() == 0) return;
        mMessageRecycler.post(() ->
                mMessageRecycler.scrollToPosition(mMessageAdapter.getItemCount() - 1));
    }

    private void sendCurrentMessage() {
        if (mSending || TextUtils.isEmpty(mOpenChatId) || mIdentity == null) return;
        String text = mComposer.getText().toString().trim();
        if (text.isEmpty()) return;
        mSending = true;
        mSendButton.setEnabled(false);
        mSendButton.setAlpha(0.55f);
        final String sendingChatId = mOpenChatId;
        FirebaseChatManager.sendMessage(mIdentity, sendingChatId, text,
                new FirebaseSocialManager.SimpleCallback() {
                    @Override
                    public void onSuccess() {
                        mSending = false;
                        if (!isAdded()) return;
                        mSendButton.setEnabled(true);
                        mSendButton.setAlpha(1f);
                        if (sendingChatId.equals(mOpenChatId)
                                && text.equals(mComposer.getText().toString().trim())) {
                            mComposer.setText("");
                            scrollToLatest();
                        }
                    }

                    @Override
                    public void onError(@NonNull String message) {
                        mSending = false;
                        if (!isAdded()) return;
                        mSendButton.setEnabled(true);
                        mSendButton.setAlpha(1f);
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    // ───────────────────────── picker dialog ─────────────────────────

    private void showPickerDialog(final boolean group) {
        if (!isAdded() || mIdentity == null) return;
        final Dialog dialog = new Dialog(requireContext());
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_chat_picker);
        dialog.setCanceledOnTouchOutside(true);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = Math.min(
                    Math.round(430 * getResources().getDisplayMetrics().density),
                    Math.round(getResources().getDisplayMetrics().widthPixels * 0.9f));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        mPickerDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (mPickerSession != null) { mPickerSession.stop(); mPickerSession = null; }
            if (mPickerDialog == dialog) mPickerDialog = null;
        });

        TextView title = dialog.findViewById(R.id.dlg_chat_title);
        final EditText nameInput = dialog.findViewById(R.id.dlg_chat_name);
        TextView label = dialog.findViewById(R.id.dlg_chat_label);
        final LinearLayout memberBox = dialog.findViewById(R.id.dlg_chat_members);
        final TextView error = dialog.findViewById(R.id.dlg_chat_error);
        View cancel = dialog.findViewById(R.id.dlg_chat_cancel);
        final TextView create = dialog.findViewById(R.id.dlg_chat_create);

        title.setText(group ? "New Group Chat" : "New Direct Chat");
        nameInput.setVisibility(group ? View.VISIBLE : View.GONE);
        label.setText(group ? "INVITE FRIENDS" : "CHOOSE A FRIEND");
        create.setText(group ? "CREATE GROUP" : "OPEN CHAT");

        final TextView loading = new TextView(requireContext());
        loading.setText("Loading your friends…");
        loading.setTextColor(0xFF9CA3AF);
        loading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        loading.setPadding(0, dp(10), 0, dp(10));
        memberBox.addView(loading);

        cancel.setOnClickListener(v -> dialog.dismiss());

        final List<CheckBox> boxes = new ArrayList<>();
        loadFriendsForPicker(dialog, memberBox, loading, boxes, group);

        create.setOnClickListener(v -> {
            List<FirebaseSocialManager.FriendEntry> selected = new ArrayList<>();
            for (CheckBox box : boxes) {
                if (box.isChecked() && box.getTag() instanceof FirebaseSocialManager.FriendEntry) {
                    selected.add((FirebaseSocialManager.FriendEntry) box.getTag());
                }
            }
            if (selected.isEmpty()) {
                showPickerError(error, "Pick at least one friend first.");
                return;
            }
            create.setEnabled(false);
            create.setAlpha(0.6f);
            create.setText("CONNECTING…");
            FirebaseChatManager.ChatReadyCallback callback =
                    new FirebaseChatManager.ChatReadyCallback() {
                        @Override
                        public void onReady(@NonNull String chatId, @NonNull String chatTitle) {
                            if (!isAdded()) return;
                            dialog.dismiss();
                            openThread(chatId, chatTitle);
                        }

                        @Override
                        public void onError(@NonNull String message) {
                            if (!isAdded()) return;
                            create.setEnabled(true);
                            create.setAlpha(1f);
                            create.setText(group ? "CREATE GROUP" : "OPEN CHAT");
                            showPickerError(error, message);
                        }
                    };
            if (group) {
                FirebaseChatManager.createGroup(mIdentity, nameInput.getText().toString(),
                        selected, callback);
            } else {
                FirebaseChatManager.openOrCreateDirect(mIdentity, selected.get(0), callback);
            }
        });

        dialog.show();
    }

    private void loadFriendsForPicker(@NonNull final Dialog dialog, final LinearLayout memberBox,
                                      final TextView loading, final List<CheckBox> boxes,
                                      final boolean group) {
        if (mPickerSession != null) {
            mPickerSession.stop();
            mPickerSession = null;
        }
        mPickerSession = new FirebaseSocialManager.Session(requireContext(),
                new FirebaseSocialManager.SessionListener() {
                    @Override
                    public void onFriends(@NonNull List<FirebaseSocialManager.FriendEntry> friends) {
                        if (mPickerSession != null) {
                            mPickerSession.stop();
                            mPickerSession = null;
                        }
                        if (!isAdded() || !dialog.isShowing()) return;
                        memberBox.removeView(loading);
                        boxes.clear();
                        if (friends.isEmpty()) {
                            TextView empty = new TextView(requireContext());
                            empty.setText("No accepted friends yet. Add friends in the "
                                    + "Friends hub, then come back to chat.");
                            empty.setTextColor(0xFF9CA3AF);
                            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                            empty.setPadding(0, dp(7), 0, dp(7));
                            memberBox.addView(empty);
                            return;
                        }
                        for (FirebaseSocialManager.FriendEntry friend : friends) {
                            CheckBox box = new CheckBox(requireContext());
                            box.setText(FirebaseSocialManager.displayNameWithoutTag(friend.displayName()));
                            box.setTextColor(0xFFF4F4F5);
                            box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                            box.setPadding(0, dp(6), 0, dp(6));
                            box.setTag(friend);
                            box.setOnCheckedChangeListener((buttonView, checked) -> {
                                if (!checked || group) return;
                                for (CheckBox other : boxes) {
                                    if (other != buttonView) other.setChecked(false);
                                }
                            });
                            boxes.add(box);
                            memberBox.addView(box);
                        }
                    }

                    @Override
                    public void onInbox(@NonNull List<FirebaseSocialManager.InboxItem> items,
                                        int unreadCount) {
                        // Not needed for the picker.
                    }

                    @Override
                    public void onSyncError(@NonNull String message) {
                        if (mPickerSession != null) {
                            mPickerSession.stop();
                            mPickerSession = null;
                        }
                        if (!isAdded() || !dialog.isShowing()) return;
                        memberBox.removeView(loading);
                        TextView dialogError = dialog.findViewById(R.id.dlg_chat_error);
                        showPickerError(dialogError, message);
                    }
                });
        mPickerSession.start();
    }

    private void showPickerError(@Nullable TextView errorView, @NonNull String message) {
        if (errorView == null) return;
        errorView.setText(message);
        errorView.setVisibility(View.VISIBLE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    // ───────────────────────── lifecycle ─────────────────────────

    private final android.os.Handler mSocialHeartbeat = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable mRenewOpenChat = new Runnable() {
        @Override public void run() {
            if (!isResumed() || !isAdded()) return;
            net.kdt.pojavlaunch.notifications.SocialNotifications.setOpenChat(requireContext(), mOpenChatId);
            if (mOpenChatId != null) mSocialHeartbeat.postDelayed(this, 30_000L);
        }
    };
    @Override public void onResume() {
        super.onResume();
        if (mListSession != null) mListSession.start();
        if (mThreadSession != null) mThreadSession.start();
        mSocialHeartbeat.removeCallbacks(mRenewOpenChat);
        mRenewOpenChat.run();
    }
    @Override public void onPause() {
        if (mListSession != null) mListSession.stop();
        if (mThreadSession != null) mThreadSession.stop();
        if (mPickerDialog != null) mPickerDialog.dismiss();
        if (mPickerSession != null) { mPickerSession.stop(); mPickerSession = null; }
        mSocialHeartbeat.removeCallbacks(mRenewOpenChat);
        if (isAdded()) net.kdt.pojavlaunch.notifications.SocialNotifications.setOpenChat(requireContext(), null);
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        if (mListSession != null) {
            mListSession.stop();
            mListSession = null;
        }
        if (mThreadSession != null) {
            mThreadSession.stop();
            mThreadSession = null;
        }
        if (mPickerSession != null) {
            mPickerSession.stop();
            mPickerSession = null;
        }
        if (mPickerDialog != null) {
            mPickerDialog.dismiss();
            mPickerDialog = null;
        }
        super.onDestroyView();
    }

    // ───────────────────────── adapters ─────────────────────────

    private static FirebaseChatManager.Member copyMember(@Nullable FirebaseChatManager.Member src) {
        FirebaseChatManager.Member copy = new FirebaseChatManager.Member();
        if (src == null) return copy;
        copy.uid = src.uid;
        copy.username = src.username;
        copy.tag = src.tag;
        copy.displayName = src.displayName;
        return copy;
    }

    private static FirebaseChatManager.ChatSummary copyChat(@Nullable FirebaseChatManager.ChatSummary src) {
        FirebaseChatManager.ChatSummary copy = new FirebaseChatManager.ChatSummary();
        if (src == null) return copy;
        copy.id = src.id;
        copy.type = src.type;
        copy.title = src.title;
        copy.createdBy = src.createdBy;
        copy.lastMessage = src.lastMessage;
        copy.lastSenderName = src.lastSenderName;
        copy.lastSenderUid = src.lastSenderUid;
        copy.createdAt = src.createdAt;
        copy.lastAt = src.lastAt;
        copy.members.clear();
        for (FirebaseChatManager.Member member : src.members) {
            copy.members.add(copyMember(member));
        }
        return copy;
    }

    private static boolean sameChatContent(@NonNull FirebaseChatManager.ChatSummary a,
                                           @NonNull FirebaseChatManager.ChatSummary b) {
        if (!TextUtils.equals(a.type, b.type)
                || !TextUtils.equals(a.title, b.title)
                || !TextUtils.equals(a.createdBy, b.createdBy)
                || !TextUtils.equals(a.lastMessage, b.lastMessage)
                || !TextUtils.equals(a.lastSenderName, b.lastSenderName)
                || !TextUtils.equals(a.lastSenderUid, b.lastSenderUid)
                || a.createdAt != b.createdAt
                || a.lastAt != b.lastAt
                || a.members.size() != b.members.size()) {
            return false;
        }
        for (int i = 0; i < a.members.size(); i++) {
            FirebaseChatManager.Member ma = a.members.get(i);
            FirebaseChatManager.Member mb = b.members.get(i);
            if (ma == null || mb == null) {
                if (ma != mb) return false;
                continue;
            }
            if (!TextUtils.equals(ma.uid, mb.uid)
                    || !TextUtils.equals(ma.username, mb.username)
                    || !TextUtils.equals(ma.tag, mb.tag)
                    || !TextUtils.equals(ma.displayName, mb.displayName)) {
                return false;
            }
        }
        return true;
    }

    private static FirebaseChatManager.Message copyChatMessage(
            @NonNull FirebaseChatManager.Message src) {
        FirebaseChatManager.Message copy = new FirebaseChatManager.Message();
        copy.id = src.id;
        copy.senderUid = src.senderUid;
        copy.senderName = src.senderName;
        copy.text = src.text;
        copy.createdAt = src.createdAt;
        return copy;
    }

    private static boolean sameChatMessageContent(@NonNull FirebaseChatManager.Message a,
                                                  @NonNull FirebaseChatManager.Message b) {
        return TextUtils.equals(a.senderUid, b.senderUid)
                && TextUtils.equals(a.senderName, b.senderName)
                && TextUtils.equals(a.text, b.text)
                && a.createdAt == b.createdAt;
    }

    private final class ChatAdapter extends RecyclerView.Adapter<ChatVH> {
        private List<FirebaseChatManager.ChatSummary> mSnapshots = new ArrayList<>();

        void submit(@NonNull List<FirebaseChatManager.ChatSummary> source) {
            final List<FirebaseChatManager.ChatSummary> oldList = mSnapshots;
            final List<FirebaseChatManager.ChatSummary> newList = new ArrayList<>(source.size());
            for (FirebaseChatManager.ChatSummary chat : source) {
                newList.add(copyChat(chat));
            }
            mSnapshots = newList;
            DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override public int getOldListSize() { return oldList.size(); }
                @Override public int getNewListSize() { return newList.size(); }

                @Override
                public boolean areItemsTheSame(int oldPos, int newPos) {
                    FirebaseChatManager.ChatSummary a = oldList.get(oldPos);
                    FirebaseChatManager.ChatSummary b = newList.get(newPos);
                    if (!TextUtils.isEmpty(a.id) || !TextUtils.isEmpty(b.id)) {
                        return TextUtils.equals(a.id, b.id);
                    }
                    return sameChatContent(a, b);
                }

                @Override
                public boolean areContentsTheSame(int oldPos, int newPos) {
                    return sameChatContent(oldList.get(oldPos), newList.get(newPos));
                }
            }, false).dispatchUpdatesTo(this);
        }

        @NonNull
        @Override
        public ChatVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_chat_conversation, parent, false);
            ChatVH h = new ChatVH(view);
            h.itemView.setOnClickListener(v -> {
                int pos = h.getBindingAdapterPosition();
                if (pos == RecyclerView.NO_POSITION || pos >= mSnapshots.size()) return;
                FirebaseChatManager.ChatSummary chat = mSnapshots.get(pos);
                openThread(chat.id, chat.titleFor(mIdentity == null ? null : mIdentity.uid));
            });
            return h;
        }

        @Override
        public void onBindViewHolder(@NonNull ChatVH holder, int position) {
            final FirebaseChatManager.ChatSummary chat = mSnapshots.get(position);
            String rawTitle = chat.titleFor(mIdentity == null ? null : mIdentity.uid);
            String title = chat.isGroup() ? rawTitle : FirebaseSocialManager.displayNameWithoutTag(rawTitle);
            if (TextUtils.isEmpty(title)) title = chat.isGroup() ? "Group chat" : "Direct chat";
            holder.title.setText(title);

            String subtitle = chat.subtitleFor(mIdentity == null ? null : mIdentity.uid);
            if (!chat.isGroup()) {
                // DM subtitle may be "You: ..." or the last message; no #tag expected, but keep safe.
                subtitle = FirebaseSocialManager.displayNameWithoutTag(subtitle);
                if (TextUtils.isEmpty(subtitle)) subtitle = chat.subtitleFor(mIdentity == null ? null : mIdentity.uid);
            } else {
                // Group subtitle is "Sender: message" — mask only the sender prefix.
                int colon = subtitle.indexOf(": ");
                if (colon > 0) {
                    String senderPart = FirebaseSocialManager.displayNameWithoutTag(subtitle.substring(0, colon));
                    if (!TextUtils.isEmpty(senderPart)) {
                        subtitle = senderPart + subtitle.substring(colon);
                    }
                }
            }
            holder.subtitle.setText(subtitle);
            holder.time.setText(formatTime(chat.sortKey()));
            holder.badge.setText(chat.isGroup() ? "GROUP" : "DM");
            holder.avatar.setText(initialOf(title));
            holder.avatar.setBackgroundResource(chat.isGroup()
                    ? R.drawable.bg_chat_avatar_group : R.drawable.bg_chat_avatar);

            String selfUid = mIdentity == null ? null : mIdentity.uid;
            String roleUid = TextUtils.isEmpty(chat.lastSenderUid) ? null : chat.lastSenderUid;
            if (roleUid == null) {
                for (FirebaseChatManager.Member member : chat.members) {
                    if (member == null || TextUtils.isEmpty(member.uid)) continue;
                    if (member.uid.equals(selfUid)) continue;
                    roleUid = member.uid;
                    break;
                }
            }
            RoleBadgeUi.bind(holder.roleIcon, roleUid, null);
        }

        @Override
        public void onViewRecycled(@NonNull ChatVH holder) {
            super.onViewRecycled(holder);
            RoleBadgeUi.clear(holder.roleIcon);
        }

        @Override
        public int getItemCount() {
            return mSnapshots.size();
        }
    }

    private final class MessageAdapter extends RecyclerView.Adapter<MessageVH> {
        private List<FirebaseChatManager.Message> mSnapshots = new ArrayList<>();

        void submit(@NonNull List<FirebaseChatManager.Message> source) {
            final List<FirebaseChatManager.Message> oldList = mSnapshots;
            final List<FirebaseChatManager.Message> newList = new ArrayList<>(source.size());
            for (FirebaseChatManager.Message message : source) {
                newList.add(copyChatMessage(message));
            }
            mSnapshots = newList;
            DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override public int getOldListSize() { return oldList.size(); }
                @Override public int getNewListSize() { return newList.size(); }

                @Override
                public boolean areItemsTheSame(int oldPos, int newPos) {
                    FirebaseChatManager.Message a = oldList.get(oldPos);
                    FirebaseChatManager.Message b = newList.get(newPos);
                    if (!TextUtils.isEmpty(a.id) || !TextUtils.isEmpty(b.id)) {
                        return TextUtils.equals(a.id, b.id);
                    }
                    return TextUtils.equals(a.senderUid, b.senderUid)
                            && a.createdAt == b.createdAt;
                }

                @Override
                public boolean areContentsTheSame(int oldPos, int newPos) {
                    return sameChatMessageContent(oldList.get(oldPos), newList.get(newPos));
                }
            }, false).dispatchUpdatesTo(this);
        }

        @NonNull
        @Override
        public MessageVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_chat_message, parent, false);
            return new MessageVH(view);
        }

        @Override
        public void onBindViewHolder(@NonNull MessageVH holder, int position) {
            FirebaseChatManager.Message message = mSnapshots.get(position);
            boolean mine = mIdentity != null && message.isMine(mIdentity.uid);
            holder.row.setGravity(mine ? Gravity.END : Gravity.START);
            holder.row.setPadding(dp(4), 0, dp(36), 0);
            if (mine) {
                holder.row.setPadding(dp(36), 0, dp(4), 0);
            }
            holder.bubble.setBackgroundResource(mine
                    ? R.drawable.bg_chat_bubble_me : R.drawable.bg_chat_bubble_other);

            String senderRaw = TextUtils.isEmpty(message.senderName) ? "Player" : message.senderName;
            String sender = FirebaseSocialManager.displayNameWithoutTag(senderRaw);
            if (TextUtils.isEmpty(sender)) sender = "Player";
            String stamp = formatTime(message.createdAt);
            holder.meta.setText(mine
                    ? ("YOU" + (stamp.isEmpty() ? "" : " · " + stamp))
                    : (sender + (stamp.isEmpty() ? "" : " · " + stamp)));
            holder.text.setText(message.text);
            RoleBadgeUi.bindCollection(holder.badges, message.senderUid);
        }

        @Override
        public void onViewRecycled(@NonNull MessageVH holder) {
            super.onViewRecycled(holder);
            RoleBadgeUi.clearCollection(holder.badges);
        }

        @Override
        public int getItemCount() {
            return mSnapshots.size();
        }
    }

    private static final class ChatVH extends RecyclerView.ViewHolder {
        final TextView avatar, title, subtitle, time, badge;
        final ImageView roleIcon;

        ChatVH(@NonNull View itemView) {
            super(itemView);
            avatar = itemView.findViewById(R.id.item_chat_avatar);
            roleIcon = itemView.findViewById(R.id.item_chat_role_badge);
            title = itemView.findViewById(R.id.item_chat_title);
            subtitle = itemView.findViewById(R.id.item_chat_subtitle);
            time = itemView.findViewById(R.id.item_chat_time);
            badge = itemView.findViewById(R.id.item_chat_badge);
        }
    }

    private static final class MessageVH extends RecyclerView.ViewHolder {
        final LinearLayout row;
        final LinearLayout bubble;
        final LinearLayout badges;
        final TextView meta, text;

        MessageVH(@NonNull View itemView) {
            super(itemView);
            row = itemView.findViewById(R.id.item_msg_row);
            bubble = itemView.findViewById(R.id.item_msg_bubble);
            badges = itemView.findViewById(R.id.item_msg_badges);
            meta = itemView.findViewById(R.id.item_msg_meta);
            text = itemView.findViewById(R.id.item_msg_text);
        }
    }

    // ───────────────────────── formatting ─────────────────────────

    @NonNull
    private static String initialOf(@Nullable String name) {
        if (TextUtils.isEmpty(name)) return "?";
        String trimmed = name.trim();
        return trimmed.isEmpty() ? "?" : trimmed.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    @NonNull
    private static String formatTime(long timestamp) {
        if (timestamp <= 0L) return "";
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(timestamp);
        boolean today = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
        String pattern = today ? "HH:mm" : "d MMM";
        return new SimpleDateFormat(pattern, Locale.getDefault()).format(new Date(timestamp));
    }
}
