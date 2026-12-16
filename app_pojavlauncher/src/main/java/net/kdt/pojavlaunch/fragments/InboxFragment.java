package net.kdt.pojavlaunch.fragments;

import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.UiMotion;
import net.kdt.pojavlaunch.friends.FirebaseFriendsRepository;
import net.kdt.pojavlaunch.ui.RoleBadgeUi;

import java.util.ArrayList;
import java.util.List;

/**
 * DEVIL LAUNCHER PRO — Inbox.
 *
 * <p>Collects incoming friend requests and general/unread inbox items in one
 * place. Opening the screen marks everything as viewed, which clears the red
 * dot on the launcher dock. Friend requests can be accepted or declined here.</p>
 */
public class InboxFragment extends Fragment {

    public static final String TAG = "InboxFragment";

    private LinearLayout mRequestsContainer;
    private LinearLayout mItemsContainer;
    private TextView mRequestsEmpty;
    private TextView mItemsEmpty;
    private TextView mOverallEmpty;
    private TextView mUnreadLabel;
    private TextView mRequestsHeader;
    private TextView mItemsHeader;

    private final List<FirebaseFriendsRepository.FriendRequest> mRequests = new ArrayList<>();
    private final List<FirebaseFriendsRepository.InboxItem> mItems = new ArrayList<>();
    private boolean mMarkSeenPending = true;
    private boolean mUiPosted;

    private final FirebaseFriendsRepository.Listener mListener =
            new FirebaseFriendsRepository.Listener() {
                @Override
                public void onFriendsChanged(@NonNull List<FirebaseFriendsRepository.FriendProfile> friends) {
                    // Not shown here; accepted friends appear in the Friends screen.
                }

                @Override
                public void onRequestsChanged(@NonNull List<FirebaseFriendsRepository.FriendRequest> requests) {
                    mRequests.clear();
                    mRequests.addAll(requests);
                    scheduleRender();
                }

                @Override
                public void onInboxChanged(@NonNull List<FirebaseFriendsRepository.InboxItem> items) {
                    mItems.clear();
                    mItems.addAll(items);
                    scheduleRender();
                }

                @Override
                public void onUnreadChanged(int unreadCount) {
                    if (mUnreadLabel != null) {
                        mUnreadLabel.setText(unreadCount > 0
                                ? unreadCount + " NEW"
                                : "ALL CAUGHT UP");
                        mUnreadLabel.setTextColor(unreadCount > 0 ? 0xFFFF6B76 : 0xFF86EFAC);
                    }
                }

                @Override
                public void onError(@NonNull String message) {
                    if (isAdded()) {
                        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
                    }
                }
            };

    public InboxFragment() {
        super(R.layout.fragment_inbox);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        mRequestsContainer = view.findViewById(R.id.inbox_requests_container);
        mItemsContainer = view.findViewById(R.id.inbox_items_container);
        mRequestsEmpty = view.findViewById(R.id.inbox_requests_empty);
        mItemsEmpty = view.findViewById(R.id.inbox_items_empty);
        mOverallEmpty = view.findViewById(R.id.inbox_overall_empty);
        mUnreadLabel = view.findViewById(R.id.inbox_unread_label);
        mRequestsHeader = view.findViewById(R.id.inbox_requests_header);
        mItemsHeader = view.findViewById(R.id.inbox_items_header);

        View back = view.findViewById(R.id.inbox_back_button);
        if (back != null) {
            UiMotion.pressFeedback(back);
            back.setOnClickListener(v -> navigateBack());
        }
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),
                new OnBackPressedCallback(true) {
                    @Override
                    public void handleOnBackPressed() {
                        navigateBack();
                    }
                });

        // Registers the active player and begins the realtime listeners.
        FirebaseFriendsRepository.start(requireContext(), null);
        FirebaseFriendsRepository.addListener(mListener);

        mRequests.clear();
        mRequests.addAll(FirebaseFriendsRepository.getRequests());
        mItems.clear();
        mItems.addAll(FirebaseFriendsRepository.getInbox());
        render();
    }

    @Override
    public void onResume() {
        super.onResume();
        mMarkSeenPending = true;
        markSeenIfNeeded();
    }

    @Override
    public void onDestroyView() {
        FirebaseFriendsRepository.removeListener(mListener);
        mUiPosted = false;
        super.onDestroyView();
    }

    private void scheduleRender() {
        if (mUiPosted || !isAdded()) return;
        mUiPosted = true;
        View root = getView();
        if (root == null) {
            mUiPosted = false;
            return;
        }
        root.post(() -> {
            mUiPosted = false;
            if (!isAdded() || getView() == null) return;
            render();
        });
    }

    private void render() {
        if (!isAdded() || getView() == null) return;
        LayoutInflater inflater = LayoutInflater.from(requireContext());

        mRequestsContainer.removeAllViews();
        for (FirebaseFriendsRepository.FriendRequest request : mRequests) {
            View row = inflater.inflate(R.layout.item_inbox_request, mRequestsContainer, false);
            TextView name = row.findViewById(R.id.item_req_name);
            TextView meta = row.findViewById(R.id.item_req_meta);
            ImageView badge = row.findViewById(R.id.item_req_badge);
            TextView accept = row.findViewById(R.id.item_req_accept);
            TextView decline = row.findViewById(R.id.item_req_decline);

            name.setText(TextUtils.isEmpty(request.fromDisplayName)
                    ? request.fromUsername + request.fromTag
                    : request.fromDisplayName);
            meta.setText("Wants to be your friend · " + relativeTime(request.createdAt));
            RoleBadgeUi.bind(badge, request.fromKey, null);

            accept.setOnClickListener(v -> acceptRequest(request));
            decline.setOnClickListener(v -> declineRequest(request));
            mRequestsContainer.addView(row);
        }

        mItemsContainer.removeAllViews();
        for (FirebaseFriendsRepository.InboxItem item : mItems) {
            View row = inflater.inflate(R.layout.item_inbox_notification, mItemsContainer, false);
            TextView title = row.findViewById(R.id.item_inbox_title);
            TextView body = row.findViewById(R.id.item_inbox_body);
            TextView time = row.findViewById(R.id.item_inbox_time);
            View dot = row.findViewById(R.id.item_inbox_dot);
            ImageView badge = row.findViewById(R.id.item_inbox_role_badge);

            title.setText(TextUtils.isEmpty(item.title) ? "Launcher update" : item.title);
            body.setText(TextUtils.isEmpty(item.body) ? "Tap to mark this item as read." : item.body);
            time.setText(relativeTime(item.createdAt));
            dot.setVisibility(item.read ? View.GONE : View.VISIBLE);
            RoleBadgeUi.bind(badge, item.fromKey, null);
            row.setOnClickListener(v -> FirebaseFriendsRepository.markInboxItemRead(item.id));
            mItemsContainer.addView(row);
        }

        boolean noRequests = mRequests.isEmpty();
        boolean noItems = mItems.isEmpty();
        mRequestsHeader.setVisibility(noRequests && noItems ? View.GONE : View.VISIBLE);
        mItemsHeader.setVisibility(noRequests && noItems ? View.GONE : View.VISIBLE);
        mRequestsEmpty.setVisibility(noRequests && !noItems ? View.VISIBLE : View.GONE);
        mItemsEmpty.setVisibility(noItems && !noRequests ? View.VISIBLE : View.GONE);
        mOverallEmpty.setVisibility(noRequests && noItems ? View.VISIBLE : View.GONE);

        int unread = FirebaseFriendsRepository.getUnreadCount();
        if (mUnreadLabel != null) {
            mUnreadLabel.setText(unread > 0 ? unread + " NEW" : "ALL CAUGHT UP");
            mUnreadLabel.setTextColor(unread > 0 ? 0xFFFF6B76 : 0xFF86EFAC);
        }

        mMarkSeenPending = true;
        markSeenIfNeeded();
    }

    private void markSeenIfNeeded() {
        if (!mMarkSeenPending || !isResumed() || !isAdded()) return;
        mMarkSeenPending = false;
        FirebaseFriendsRepository.markInboxSeen();
    }

    private void acceptRequest(FirebaseFriendsRepository.FriendRequest request) {
        FirebaseFriendsRepository.acceptRequest(request, (success, message) -> {
            if (!isAdded()) return;
            Toast.makeText(requireContext(),
                    message == null ? (success ? "Friend added." : "Could not accept request.") : message,
                    Toast.LENGTH_SHORT).show();
        });
    }

    private void declineRequest(FirebaseFriendsRepository.FriendRequest request) {
        FirebaseFriendsRepository.declineRequest(request, (success, message) -> {
            if (!isAdded()) return;
            Toast.makeText(requireContext(),
                    message == null ? (success ? "Request declined." : "Could not decline request.") : message,
                    Toast.LENGTH_SHORT).show();
        });
    }

    private String relativeTime(long timestamp) {
        if (timestamp <= 0L) return "Just now";
        return DateUtils.getRelativeTimeSpanString(timestamp, System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS).toString();
    }

    private void navigateBack() {
        if (!isAdded()) return;
        Tools.removeCurrentFragment(requireActivity());
    }
}
