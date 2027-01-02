package net.kdt.pojavlaunch.fragments;

import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.remote.FirebaseGlobalChatManager;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import net.kdt.pojavlaunch.ui.RoleBadgeUi;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * DEVIL LAUNCHER PRO — Global realtime chat (Firebase RTDB).
 * Shows Coin Shop name colors and role badges. Includes anti-spam cooldown.
 */
public class GlobalChatFragment extends Fragment {

    public static final String TAG = "GlobalChatFragment";

    private final List<FirebaseGlobalChatManager.GlobalMessage> mMessages = new ArrayList<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private FirebaseSocialManager.Identity mIdentity;
    private FirebaseGlobalChatManager.Session mSession;
    private MessageAdapter mAdapter;
    private RecyclerView mRecycler;
    private View mEmptyState;
    private TextView mStatus;
    private EditText mComposer;
    private TextView mSendButton;
    private TextView mCooldownText;

    private boolean mSending = false;
    private String mConnectionStatus = "Connecting to global chat…";
    private Object mPendingSendToken;
    private long mLastSendAtMs = 0L;
    private int mLastCount = 0;

    private final Runnable mCooldownTicker = new Runnable() {
        @Override
        public void run() {
            updateCooldownUi();
            long remaining = remainingCooldownMs();
            if (remaining > 0 && isAdded()) {
                mHandler.postDelayed(this, 200);
            }
        }
    };

    public GlobalChatFragment() {
        super(R.layout.fragment_global_chat);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mIdentity = FirebaseSocialManager.resolveIdentity(requireContext());
        FirebaseSocialManager.registerSelf(requireContext(), mIdentity, null);

        View back = view.findViewById(R.id.global_chat_back);
        mStatus = view.findViewById(R.id.global_chat_status);
        mRecycler = view.findViewById(R.id.global_chat_messages);
        mEmptyState = view.findViewById(R.id.global_chat_empty);
        mComposer = view.findViewById(R.id.global_chat_composer);
        mSendButton = view.findViewById(R.id.global_chat_send);
        mCooldownText = view.findViewById(R.id.global_chat_cooldown);

        UiMotion.pressFeedback(back, mSendButton);
        back.setOnClickListener(v -> navigateBack());
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new OnBackPressedCallback(true) {
                    @Override public void handleOnBackPressed() { navigateBack(); }
                });

        LinearLayoutManager lm = new LinearLayoutManager(requireContext());
        lm.setStackFromEnd(true);
        mRecycler.setLayoutManager(lm);
        mRecycler.setHasFixedSize(true);
        mRecycler.setItemViewCacheSize(14);
        mRecycler.setItemAnimator(null);
        mAdapter = new MessageAdapter();
        mRecycler.setAdapter(mAdapter);

        mSendButton.setOnClickListener(v -> sendCurrentMessage());
        mComposer.setOnEditorActionListener((v, actionId, event) -> {
            sendCurrentMessage();
            return true;
        });

        mConnectionStatus = "Connecting to global chat…";
        setStatus(mSending ? "Waiting for connection…" : mConnectionStatus);
        mSendButton.setEnabled(!mSending);
        mSendButton.setAlpha(mSending ? 0.55f : 1f);
        updateCooldownUi();
        if (remainingCooldownMs() > 0) mHandler.post(mCooldownTicker);

        mSession = new FirebaseGlobalChatManager.Session(new FirebaseGlobalChatManager.MessageListListener() {
            @Override
            public void onMessages(@NonNull List<FirebaseGlobalChatManager.GlobalMessage> messages) {
                if (!isAdded() || getView() != view || mAdapter == null) return;
                int prev = mLastCount;
                mMessages.clear();
                mMessages.addAll(messages);
                mLastCount = mMessages.size();
                mAdapter.submit(mMessages);
                mEmptyState.setVisibility(mMessages.isEmpty() ? View.VISIBLE : View.GONE);
                mRecycler.setVisibility(mMessages.isEmpty() ? View.GONE : View.VISIBLE);
                mConnectionStatus = "LIVE · " + mMessages.size() + " recent message" + (mMessages.size() == 1 ? "" : "s");
                setStatus(mConnectionStatus);
                if (mLastCount > prev && mLastCount > 0) {
                    mRecycler.scrollToPosition(mLastCount - 1);
                }
            }

            @Override
            public void onError(@NonNull String message) {
                if (!isAdded() || getView() != view) return;
                mConnectionStatus = "Connection issue";
                setStatus(mConnectionStatus);
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
            }
        });
        mSession.start();
    }

    private void sendCurrentMessage() {
        if (!isAdded() || getView() == null || mComposer == null || mSendButton == null || mIdentity == null || mSending) return;
        String text = mComposer.getText().toString().trim();
        if (TextUtils.isEmpty(text)) {
            Toast.makeText(requireContext(), "Type a message first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (text.length() > FirebaseGlobalChatManager.MAX_MESSAGE_LENGTH) {
            text = text.substring(0, FirebaseGlobalChatManager.MAX_MESSAGE_LENGTH);
            mComposer.setText(text);
            mComposer.setSelection(text.length());
            Toast.makeText(requireContext(), "Max " + FirebaseGlobalChatManager.MAX_MESSAGE_LENGTH + " characters.", Toast.LENGTH_SHORT).show();
            return;
        }
        long remaining = remainingCooldownMs();
        if (remaining > 0) {
            Toast.makeText(requireContext(), "Wait " + ((remaining + 999) / 1000) + "s before sending again.", Toast.LENGTH_SHORT).show();
            updateCooldownUi();
            return;
        }

        mSending = true;
        mSendButton.setEnabled(false);
        mSendButton.setAlpha(0.55f);
        final String toSend = text;
        final View requestView = getView();
        mHandler.postDelayed(() -> {
            if (getView() == requestView && mSending) setStatus("Waiting for connection…");
        }, 8000L);
        Object token = new Object();
        mPendingSendToken = token;
        FirebaseGlobalChatManager.sendMessage(mIdentity, toSend,
                new PendingSendCallback(this, token, toSend));
    }

    /** Firebase may queue a write indefinitely offline: never retain the Fragment. */
    private static final class PendingSendCallback implements FirebaseGlobalChatManager.SimpleCallback {
        private final java.lang.ref.WeakReference<GlobalChatFragment> fragment;
        private final Object token;
        private final String text;
        PendingSendCallback(GlobalChatFragment fragment, Object token, String text) {
            this.fragment = new java.lang.ref.WeakReference<>(fragment);
            this.token = token;
            this.text = text;
        }
        @Override public void onSuccess() { deliver(true, ""); }
        @Override public void onError(@NonNull String message) { deliver(false, message); }
        private void deliver(boolean success, String message) {
            new Handler(Looper.getMainLooper()).post(() -> {
                GlobalChatFragment target = fragment.get();
                if (target == null || target.mPendingSendToken != token) return;
                target.mPendingSendToken = null;
                target.mSending = false;
                if (success) target.mLastSendAtMs = System.currentTimeMillis();
                if (!target.isAdded() || target.getView() == null || target.mSendButton == null) return;
                target.mSendButton.setEnabled(true);
                target.mSendButton.setAlpha(1f);
                target.setStatus(target.mConnectionStatus);
                if (success) {
                    if (target.mComposer != null && text.equals(target.mComposer.getText().toString().trim()))
                        target.mComposer.setText("");
                    target.updateCooldownUi();
                    target.mHandler.removeCallbacks(target.mCooldownTicker);
                    target.mHandler.post(target.mCooldownTicker);
                } else {
                    Toast.makeText(target.requireContext(), message, Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private long remainingCooldownMs() {
        long elapsed = System.currentTimeMillis() - mLastSendAtMs;
        return Math.max(0L, FirebaseGlobalChatManager.SEND_COOLDOWN_MS - elapsed);
    }

    private void updateCooldownUi() {
        if (mCooldownText == null) return;
        long remaining = remainingCooldownMs();
        if (remaining > 0) {
            mCooldownText.setVisibility(View.VISIBLE);
            mCooldownText.setText("Cooldown " + ((remaining + 999) / 1000) + "s");
        } else {
            mCooldownText.setVisibility(View.GONE);
        }
    }

    private void setStatus(@NonNull String text) {
        if (mStatus != null) mStatus.setText(text);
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

    @Override
    public void onDestroyView() {
        mHandler.removeCallbacksAndMessages(null);
        if (mSession != null) {
            mSession.stop();
            mSession = null;
        }
        if (mRecycler != null) mRecycler.setAdapter(null);
        mAdapter = null; mRecycler = null; mEmptyState = null; mStatus = null;
        mComposer = null; mSendButton = null; mCooldownText = null;
        super.onDestroyView();
    }

    private static FirebaseGlobalChatManager.GlobalMessage copyMessage(
            @NonNull FirebaseGlobalChatManager.GlobalMessage src) {
        FirebaseGlobalChatManager.GlobalMessage copy =
                new FirebaseGlobalChatManager.GlobalMessage();
        copy.id = src.id;
        copy.uid = src.uid;
        copy.senderName = src.senderName;
        copy.text = src.text;
        copy.nameColor = src.nameColor;
        copy.timestamp = src.timestamp;
        return copy;
    }

    private static boolean sameMessageContent(
            @NonNull FirebaseGlobalChatManager.GlobalMessage a,
            @NonNull FirebaseGlobalChatManager.GlobalMessage b) {
        return TextUtils.equals(a.uid, b.uid)
                && TextUtils.equals(a.senderName, b.senderName)
                && TextUtils.equals(a.text, b.text)
                && TextUtils.equals(a.nameColor, b.nameColor)
                && a.timestamp == b.timestamp;
    }

    private final class MessageAdapter extends RecyclerView.Adapter<MessageVH> {
        private List<FirebaseGlobalChatManager.GlobalMessage> mSnapshots = new ArrayList<>();

        void submit(@NonNull List<FirebaseGlobalChatManager.GlobalMessage> source) {
            final List<FirebaseGlobalChatManager.GlobalMessage> oldList = mSnapshots;
            final List<FirebaseGlobalChatManager.GlobalMessage> newList =
                    new ArrayList<>(source.size());
            for (FirebaseGlobalChatManager.GlobalMessage message : source) {
                newList.add(copyMessage(message));
            }
            mSnapshots = newList;
            DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override public int getOldListSize() { return oldList.size(); }
                @Override public int getNewListSize() { return newList.size(); }

                @Override
                public boolean areItemsTheSame(int oldPos, int newPos) {
                    FirebaseGlobalChatManager.GlobalMessage a = oldList.get(oldPos);
                    FirebaseGlobalChatManager.GlobalMessage b = newList.get(newPos);
                    if (!TextUtils.isEmpty(a.id) || !TextUtils.isEmpty(b.id)) {
                        return TextUtils.equals(a.id, b.id);
                    }
                    return TextUtils.equals(a.uid, b.uid) && a.timestamp == b.timestamp;
                }

                @Override
                public boolean areContentsTheSame(int oldPos, int newPos) {
                    return sameMessageContent(oldList.get(oldPos), newList.get(newPos));
                }
            }, false).dispatchUpdatesTo(this);
        }

        @NonNull
        @Override
        public MessageVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_global_chat_message, parent, false);
            return new MessageVH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull MessageVH h, int position) {
            FirebaseGlobalChatManager.GlobalMessage msg = mSnapshots.get(position);
            boolean mine = mIdentity != null && msg.isMine(mIdentity.uid);

            h.row.setGravity(mine ? Gravity.END : Gravity.START);
            h.row.setPadding(dp(mine ? 36 : 4), 0, dp(mine ? 4 : 36), 0);
            h.bubble.setBackgroundResource(mine ? R.drawable.bg_chat_bubble_me : R.drawable.bg_chat_bubble_other);

            String senderRaw = TextUtils.isEmpty(msg.senderName) ? "Player" : msg.senderName;
            String sender = FirebaseSocialManager.displayNameWithoutTag(senderRaw);
            if (TextUtils.isEmpty(sender)) sender = "Player";
            String time = formatTime(msg.timestamp);
            h.meta.setText((mine ? "YOU" : sender) + (time.isEmpty() ? "" : " · " + time));
            h.meta.setTextColor(parseColorSafe(msg.nameColor, Color.parseColor("#9CA3AF")));
            h.text.setText(msg.text);
            RoleBadgeUi.bindCollection(h.badges, msg.uid);
        }

        @Override
        public void onViewRecycled(@NonNull MessageVH holder) {
            super.onViewRecycled(holder);
            RoleBadgeUi.clearCollection(holder.badges);
        }

        @Override
        public int getItemCount() { return mSnapshots.size(); }
    }

    private static final class MessageVH extends RecyclerView.ViewHolder {
        final LinearLayout row, bubble;
        final LinearLayout badges;
        final TextView meta, text;
        MessageVH(@NonNull View itemView) {
            super(itemView);
            row = itemView.findViewById(R.id.item_gmsg_row);
            bubble = itemView.findViewById(R.id.item_gmsg_bubble);
            badges = itemView.findViewById(R.id.item_gmsg_badges);
            meta = itemView.findViewById(R.id.item_gmsg_meta);
            text = itemView.findViewById(R.id.item_gmsg_text);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static int parseColorSafe(@Nullable String color, int fallback) {
        if (color == null) return fallback;
        try { return Color.parseColor(color.trim()); } catch (Throwable ignored) { return fallback; }
    }

    @NonNull
    private static String formatTime(long timestamp) {
        if (timestamp <= 0L) return "";
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(timestamp);
        boolean today = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
        String pattern = today ? "HH:mm" : "d MMM HH:mm";
        return new SimpleDateFormat(pattern, Locale.getDefault()).format(new Date(timestamp));
    }
}
