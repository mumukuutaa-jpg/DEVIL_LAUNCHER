package net.kdt.pojavlaunch.fragments;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.friends.FirebaseFriendsRepository;
import net.kdt.pojavlaunch.friends.FirebaseFriendsRepository.FriendRequest;
import net.kdt.pojavlaunch.friends.FirebaseFriendsRepository.InboxItem;
import net.kdt.pojavlaunch.ui.AvatarView;
import net.kdt.pojavlaunch.ui.MinecraftHeadLoader;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * DEVIL LAUNCHER PRO — Inbox.
 *
 * <p>Real-time Firebase inbox that collects incoming friend requests and
 * launcher items (notifications, gifts, rewards, admin messages). Opening the
 * screen clears the red dot and marks all current items as read.</p>
 */
public class InboxFragment extends Fragment {

    public static final String TAG = "InboxFragment";

    private final List<Entry> mEntries = new ArrayList<>();
    private final List<FriendRequest> mRequests = new ArrayList<>();
    private final List<InboxItem> mItems = new ArrayList<>();
    private final List<FirebaseFriendsRepository.ListenerHandle> mHandles = new ArrayList<>();
    private final Set<String> mBusy = new HashSet<>();

    private FirebaseFriendsRepository mRepository;
    private InboxAdapter mAdapter;
    private RecyclerView mRecycler;
    private View mEmptyState;
    private TextView mSummary;

    public InboxFragment() {
        super(R.layout.fragment_inbox);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mRepository = FirebaseFriendsRepository.get();

        View back = view.findViewById(R.id.inbox_back_button);
        if (back != null) {
            UiMotion.pressFeedback(back);
            back.setOnClickListener(v -> navigateBack());
        }
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new androidx.activity.OnBackPressedCallback(true) {
                    @Override public void handleOnBackPressed() { navigateBack(); }
                });

        mSummary = view.findViewById(R.id.inbox_summary);
        mEmptyState = view.findViewById(R.id.inbox_empty_state);
        mRecycler = view.findViewById(R.id.inbox_recycler);
        mRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mAdapter = new InboxAdapter();
        mRecycler.setAdapter(mAdapter);

        View markRead = view.findViewById(R.id.inbox_mark_read);
        if (markRead != null) {
            UiMotion.pressFeedback(markRead);
            markRead.setOnClickListener(v -> {
                mRepository.markInboxViewed(requireContext());
                Toast.makeText(requireContext(), "Inbox marked as read", Toast.LENGTH_SHORT).show();
            });
        }

        // Refresh our own presence, then attach the two realtime feeds.
        mRepository.ensureCurrentUser(requireContext(),
                new FirebaseFriendsRepository.Callback<FirebaseFriendsRepository.SelfIdentity>() {
                    @Override public void onSuccess(FirebaseFriendsRepository.SelfIdentity value) { }
                    @Override public void onError(String message) { }
                });

        mHandles.add(mRepository.watchIncomingRequests(requireContext(), requests -> {
            mRequests.clear();
            mRequests.addAll(requests);
            rebuild();
            // Requests that arrive while the Inbox is open are already viewed.
            if (isAdded()) mRepository.markInboxViewed(requireContext());
        }));
        mHandles.add(mRepository.watchInbox(requireContext(), items -> {
            mItems.clear();
            mItems.addAll(items);
            rebuild();
        }));

        // Viewing the inbox clears the badge. Items are also marked read in RTDB.
        mRepository.markInboxViewed(requireContext());
        rebuild();
    }

    private void rebuild() {
        mEntries.clear();
        for (FriendRequest request : mRequests) {
            Entry entry = new Entry();
            entry.kind = Entry.KIND_REQUEST;
            entry.request = request;
            entry.createdAt = request.createdAt;
            mEntries.add(entry);
        }
        for (InboxItem item : mItems) {
            Entry entry = new Entry();
            entry.kind = Entry.KIND_ITEM;
            entry.item = item;
            entry.createdAt = item.createdAt;
            mEntries.add(entry);
        }
        mEntries.sort((a, b) -> Long.compare(b.createdAt, a.createdAt));

        if (mSummary != null) {
            int requestCount = mRequests.size();
            int unreadItems = 0;
            for (InboxItem item : mItems) if (!item.read) unreadItems++;
            mSummary.setText(requestCount + " friend request" + (requestCount == 1 ? "" : "s")
                    + "  ·  " + unreadItems + " unread item" + (unreadItems == 1 ? "" : "s"));
        }
        boolean empty = mEntries.isEmpty();
        if (mEmptyState != null) mEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (mRecycler != null) mRecycler.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (mAdapter != null) mAdapter.notifyDataSetChanged();
    }

    private void accept(FriendRequest request) {
        if (!mBusy.add(request.fromKey)) return;
        mRepository.acceptRequest(requireContext(), request,
                new FirebaseFriendsRepository.Callback<Void>() {
                    @Override public void onSuccess(Void value) {
                        mBusy.remove(request.fromKey);
                        if (isAdded()) {
                            Toast.makeText(requireContext(),
                                    "You are now friends with " + request.username + "!",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }

                    @Override public void onError(String message) {
                        mBusy.remove(request.fromKey);
                        if (isAdded()) Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void decline(FriendRequest request) {
        if (!mBusy.add(request.fromKey)) return;
        mRepository.declineRequest(requireContext(), request,
                new FirebaseFriendsRepository.Callback<Void>() {
                    @Override public void onSuccess(Void value) {
                        mBusy.remove(request.fromKey);
                        if (isAdded()) {
                            Toast.makeText(requireContext(),
                                    "Declined " + request.username + "'s request",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }

                    @Override public void onError(String message) {
                        mBusy.remove(request.fromKey);
                        if (isAdded()) Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void openItem(InboxItem item) {
        mRepository.markInboxItemRead(requireContext(), item.id);
        if (!TextUtils.isEmpty(item.url)) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(item.url)));
            } catch (Throwable t) {
                if (isAdded()) Tools.showError(requireContext(), t);
            }
        }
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
        for (FirebaseFriendsRepository.ListenerHandle handle : mHandles) handle.remove();
        mHandles.clear();
        mBusy.clear();
        super.onDestroyView();
    }

    // ─────────────────────────── model & adapter ───────────────────────────

    private static final class Entry {
        static final int KIND_REQUEST = 0;
        static final int KIND_ITEM = 1;

        int kind;
        FriendRequest request;
        InboxItem item;
        long createdAt;
    }

    private final class InboxAdapter extends RecyclerView.Adapter<InboxVH> {
        @NonNull
        @Override
        public InboxVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_inbox_entry, parent, false);
            return new InboxVH(view);
        }

        @Override
        public void onBindViewHolder(@NonNull InboxVH holder, int position) {
            Entry entry = mEntries.get(position);
            holder.avatar.setCornerRadiusDp(9f);
            holder.accept.setVisibility(View.GONE);
            holder.decline.setVisibility(View.GONE);
            holder.open.setVisibility(View.GONE);
            holder.unreadDot.setVisibility(View.GONE);

            if (entry.kind == Entry.KIND_REQUEST) {
                FriendRequest request = entry.request;
                holder.type.setText("FRIEND REQUEST");
                holder.title.setText(request.fullCode());
                String body = !TextUtils.isEmpty(request.message)
                        ? request.message
                        : (!TextUtils.isEmpty(request.note) ? request.note : "Wants to be your friend");
                holder.body.setText(body);
                holder.time.setText(relativeTime(request.createdAt));
                holder.accept.setVisibility(View.VISIBLE);
                holder.decline.setVisibility(View.VISIBLE);
                holder.unreadDot.setVisibility(View.VISIBLE);
                MinecraftHeadLoader.load(holder.avatar, request.username);

                holder.accept.setOnClickListener(v -> accept(request));
                holder.decline.setOnClickListener(v -> decline(request));
                holder.itemView.setOnClickListener(v -> { });
            } else {
                InboxItem item = entry.item;
                holder.type.setText(TextUtils.isEmpty(item.type)
                        ? "LAUNCHER INBOX"
                        : item.type.toUpperCase(Locale.ROOT));
                holder.title.setText(TextUtils.isEmpty(item.title) ? "Launcher item" : item.title);
                holder.body.setText(item.message);
                holder.time.setText(relativeTime(item.createdAt));
                holder.avatar.setImageResource(R.drawable.ic_nav_inbox);
                holder.avatar.setTag("inbox:" + item.id);
                if (!item.read) holder.unreadDot.setVisibility(View.VISIBLE);
                if (!TextUtils.isEmpty(item.url)) holder.open.setVisibility(View.VISIBLE);

                holder.open.setOnClickListener(v -> openItem(item));
                holder.itemView.setOnClickListener(v -> openItem(item));
            }
        }

        @Override
        public int getItemCount() {
            return mEntries.size();
        }
    }

    private static final class InboxVH extends RecyclerView.ViewHolder {
        final AvatarView avatar;
        final TextView type, title, body, time, accept, decline, open;
        final View unreadDot;

        InboxVH(@NonNull View view) {
            super(view);
            avatar = view.findViewById(R.id.item_inbox_avatar);
            type = view.findViewById(R.id.item_inbox_type);
            title = view.findViewById(R.id.item_inbox_title);
            body = view.findViewById(R.id.item_inbox_body);
            time = view.findViewById(R.id.item_inbox_time);
            accept = view.findViewById(R.id.item_inbox_accept);
            decline = view.findViewById(R.id.item_inbox_decline);
            open = view.findViewById(R.id.item_inbox_open);
            unreadDot = view.findViewById(R.id.item_inbox_unread_dot);
        }
    }

    private static String relativeTime(long timestamp) {
        if (timestamp <= 0) return "Just now";
        return DateUtils.getRelativeTimeSpanString(timestamp, System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS).toString();
    }
}
