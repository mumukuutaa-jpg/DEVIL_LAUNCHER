package net.kdt.pojavlaunch.friends;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import net.kdt.pojavlaunch.PojavProfile;
import net.kdt.pojavlaunch.value.MinecraftAccount;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DEVIL LAUNCHER PRO — Firebase Realtime Database friends service.
 *
 * <p>This is the single source of truth for player identities, friend requests,
 * accepted friends and the launcher inbox. It replaces the old
 * {@code devil_friends_store} SharedPreferences roster.</p>
 *
 * <p>Schema:</p>
 * <pre>
 *   /users/{userKey}                         registered player identity
 *   /friendRequests/{toKey}/{fromKey}        pending incoming request
 *   /friends/{userKey}/{friendKey}           accepted friend + per-user metadata
 *   /inbox/{userKey}/{pushId}                unread notifications / items
 * </pre>
 *
 * <p>{@code userKey} is the lowercase base username + "-" + numeric tag
 * (for example {@code alex-4821}). Firebase keys cannot contain {@code #},
 * so the display form stays {@code Alex#4821} while the key is URL-safe.</p>
 */
public final class FirebaseFriendsRepository {

    private static final String TAG = "DevilFriends";

    /** Dedicated RTDB instance for DEVIL LAUNCHER. */
    public static final String DATABASE_URL =
            "https://devil-launcher--default-rtdb.asia-southeast1.firebasedatabase.app";

    public static final String ERROR_INVALID =
            "Enter a valid username: at least 4 letters, then # and a random 4-digit tag (e.g. Alex#4821).";
    public static final String ERROR_NOT_EXISTS = "User does not exist.";
    public static final String ERROR_SELF = "You cannot add yourself.";
    public static final String ERROR_ALREADY_FRIEND = "That player is already in your friends list.";

    private static final String NODE_USERS = "users";
    private static final String NODE_REQUESTS = "friendRequests";
    private static final String NODE_FRIENDS = "friends";
    private static final String NODE_INBOX = "inbox";

    private static final String PREF_IDENTITY = "devil_friends_identity";
    private static final String KEY_TAG_PREFIX = "self_code_suffix_";
    private static final String KEY_LEGACY_TAG = "self_code_suffix";
    private static final String PREF_LEGACY_STORE = "devil_friends_store";

    private static final Pattern DISPLAY_PATTERN =
            Pattern.compile("^([A-Za-z0-9_]{4,16})#([0-9]{4})$");

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final Set<Listener> LISTENERS = new CopyOnWriteArraySet<>();

    private static FirebaseDatabase sDb;
    private static String sSelfKey;
    private static String sSelfUsername = "";
    private static String sSelfTag = "";
    private static String sSelfDisplayName = "";
    private static String sAttachedKey;

    private static DatabaseReference sRequestsRef;
    private static DatabaseReference sFriendsRef;
    private static DatabaseReference sInboxRef;
    private static ValueEventListener sRequestsListener;
    private static ValueEventListener sFriendsListener;
    private static ValueEventListener sInboxListener;

    private static final List<FriendProfile> sFriends = new ArrayList<>();
    private static final List<FriendRequest> sRequests = new ArrayList<>();
    private static final List<InboxItem> sInbox = new ArrayList<>();

    private FirebaseFriendsRepository() {
    }

    // ─────────────────────────── public models ───────────────────────────

    public static final class NameParts {
        public final String key;
        public final String username;
        public final String tag;
        public final String displayName;

        NameParts(String key, String username, String tag, String displayName) {
            this.key = key;
            this.username = username;
            this.tag = tag;
            this.displayName = displayName;
        }
    }

    public static final class FriendProfile {
        public String key = "";
        public String username = "";
        public String tag = "";
        public String displayName = "";
        public String server = "";
        public String note = "";
        public boolean favorite = false;
        public long addedAt = 0L;

        public String fullName() {
            if (!TextUtils.isEmpty(displayName)) return displayName;
            return username + tag;
        }
    }

    public static final class FriendRequest {
        public String id = "";
        public String fromKey = "";
        public String fromUsername = "";
        public String fromTag = "";
        public String fromDisplayName = "";
        public String toDisplayName = "";
        public String status = "pending";
        public long createdAt = 0L;
        public boolean viewed = false;
    }

    public static final class InboxItem {
        public String id = "";
        public String type = "";
        public String title = "";
        public String body = "";
        public String fromKey = "";
        public long createdAt = 0L;
        public boolean read = false;
    }

    public interface Listener {
        default void onFriendsChanged(@NonNull List<FriendProfile> friends) { }

        default void onRequestsChanged(@NonNull List<FriendRequest> requests) { }

        default void onInboxChanged(@NonNull List<InboxItem> items) { }

        default void onUnreadChanged(int unreadCount) { }

        default void onError(@NonNull String message) { }
    }

    public interface LookupCallback {
        void onResult(@Nullable FriendProfile profile, @Nullable String error);
    }

    public interface ActionCallback {
        void onComplete(boolean success, @Nullable String message);
    }

    // ─────────────────────────── lifecycle ───────────────────────────

    /**
     * Registers the current player (if needed) and starts real-time listeners.
     *
     * @param rawUsername optional Minecraft username; when null the active
     *                    launcher profile is used.
     * @return the full {@code Name#1234} identity, or null when Firebase is
     * unavailable.
     */
    @Nullable
    public static synchronized String start(@NonNull Context context, @Nullable String rawUsername) {
        Identity identity = resolveIdentity(context, rawUsername);
        if (identity == null) {
            notifyError("Could not resolve your player identity.");
            return null;
        }

        sSelfKey = identity.key;
        sSelfUsername = identity.username;
        sSelfTag = identity.tag;
        sSelfDisplayName = identity.displayName;

        FirebaseDatabase db = database();
        if (db == null) return null;

        ensureUserRegistered(db, identity);

        if (!identity.key.equals(sAttachedKey)) {
            synchronized (LOCK) {
                sFriends.clear();
                sRequests.clear();
                sInbox.clear();
            }
            detachListeners();
            attachListeners(db, identity.key);
            sAttachedKey = identity.key;
            publishAll();
        }
        return identity.displayName;
    }

    public static void addListener(@NonNull Listener listener) {
        LISTENERS.add(listener);
        // Give a newly attached screen the state we already have.
        listener.onFriendsChanged(getFriends());
        listener.onRequestsChanged(getRequests());
        listener.onInboxChanged(getInbox());
        listener.onUnreadChanged(getUnreadCount());
    }

    public static void removeListener(@NonNull Listener listener) {
        LISTENERS.remove(listener);
    }

    @Nullable
    public static String getSelfDisplayName() {
        return TextUtils.isEmpty(sSelfDisplayName) ? null : sSelfDisplayName;
    }

    @Nullable
    public static String getSelfUsername() {
        return TextUtils.isEmpty(sSelfUsername) ? null : sSelfUsername;
    }

    @Nullable
    public static String getSelfKey() {
        return sSelfKey;
    }

    public static boolean isReady() {
        return sDb != null && !TextUtils.isEmpty(sSelfKey);
    }

    public static List<FriendProfile> getFriends() {
        synchronized (LOCK) {
            return new ArrayList<>(sFriends);
        }
    }

    public static List<FriendRequest> getRequests() {
        synchronized (LOCK) {
            return new ArrayList<>(sRequests);
        }
    }

    public static List<InboxItem> getInbox() {
        synchronized (LOCK) {
            return new ArrayList<>(sInbox);
        }
    }

    public static int getUnreadCount() {
        synchronized (LOCK) {
            int unread = 0;
            for (FriendRequest request : sRequests) {
                if ("pending".equals(request.status) && !request.viewed) unread++;
            }
            for (InboxItem item : sInbox) {
                if (!item.read) unread++;
            }
            return unread;
        }
    }

    // ─────────────────────────── validation & lookup ───────────────────────────

    @Nullable
    public static NameParts parseDisplayName(@Nullable String raw) {
        if (raw == null) return null;
        String value = raw.trim();
        Matcher matcher = DISPLAY_PATTERN.matcher(value);
        if (!matcher.matches()) return null;
        String username = matcher.group(1);
        String tag = "#" + matcher.group(2);
        String key = username.toLowerCase(Locale.ROOT) + "-" + matcher.group(2);
        return new NameParts(key, username, tag, username + tag);
    }

    @Nullable
    public static String validateDisplayName(@Nullable String raw) {
        return parseDisplayName(raw) == null ? ERROR_INVALID : null;
    }

    /**
     * Verifies that the full {@code Name#1234} identity exists under /users.
     * A missing record is reported as the exact "User does not exist." error.
     */
    public static void findUser(@Nullable String displayName, @NonNull LookupCallback callback) {
        NameParts parts = parseDisplayName(displayName);
        if (parts == null) {
            callback.onResult(null, ERROR_INVALID);
            return;
        }
        FirebaseDatabase db = database();
        if (db == null) {
            callback.onResult(null, "Firebase is unavailable right now.");
            return;
        }
        db.getReference(NODE_USERS).child(parts.key)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        if (!snapshot.exists()) {
                            callback.onResult(null, ERROR_NOT_EXISTS);
                            return;
                        }
                        FriendProfile profile = new FriendProfile();
                        profile.key = parts.key;
                        profile.username = stringValue(snapshot, "username", parts.username);
                        profile.tag = stringValue(snapshot, "tag", parts.tag);
                        profile.displayName = stringValue(snapshot, "displayName", parts.displayName);
                        if (TextUtils.isEmpty(profile.displayName)) {
                            profile.displayName = profile.username + profile.tag;
                        }
                        callback.onResult(profile, null);
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        callback.onResult(null, "Could not check that username: "
                                + error.getMessage());
                    }
                });
    }

    // ─────────────────────────── actions ───────────────────────────

    public static void sendFriendRequest(@Nullable String displayName,
                                         @NonNull ActionCallback callback) {
        requireReady(new ActionCallback() {
            @Override
            public void onComplete(boolean success, @Nullable String message) {
                if (!success) {
                    callback.onComplete(false, message);
                    return;
                }
                final NameParts parts = parseDisplayName(displayName);
                if (parts == null) {
                    callback.onComplete(false, ERROR_INVALID);
                    return;
                }
                if (parts.key.equals(sSelfKey)) {
                    callback.onComplete(false, ERROR_SELF);
                    return;
                }
                if (hasFriend(parts.key)) {
                    callback.onComplete(false, ERROR_ALREADY_FRIEND);
                    return;
                }
                findUser(displayName, new LookupCallback() {
                    @Override
                    public void onResult(@Nullable FriendProfile profile, @Nullable String error) {
                        if (profile == null) {
                            callback.onComplete(false, error == null ? ERROR_NOT_EXISTS : error);
                            return;
                        }
                        Map<String, Object> request = new HashMap<>();
                        request.put("fromKey", sSelfKey);
                        request.put("fromUsername", sSelfUsername);
                        request.put("fromTag", sSelfTag);
                        request.put("fromDisplayName", sSelfDisplayName);
                        request.put("toDisplayName", profile.displayName);
                        request.put("status", "pending");
                        request.put("viewed", false);
                        request.put("createdAt", ServerValue.TIMESTAMP);

                        database().getReference(NODE_REQUESTS).child(profile.key).child(sSelfKey)
                                .setValue(request)
                                .addOnCompleteListener(task -> {
                                    if (task.isSuccessful()) {
                                        callback.onComplete(true, "Friend request sent to "
                                                + profile.displayName + ".");
                                    } else {
                                        callback.onComplete(false, "Could not send request: "
                                                + taskException(task));
                                    }
                                });
                    }
                });
            }
        });
    }

    public static void acceptRequest(@Nullable FriendRequest request,
                                     @NonNull ActionCallback callback) {
        requireReady(new ActionCallback() {
            @Override
            public void onComplete(boolean success, @Nullable String message) {
                if (!success) {
                    callback.onComplete(false, message);
                    return;
                }
                if (request == null || TextUtils.isEmpty(request.fromKey)) {
                    callback.onComplete(false, "That friend request is no longer available.");
                    return;
                }
                Map<String, Object> updates = new HashMap<>();
                updates.put(NODE_FRIENDS + "/" + sSelfKey + "/" + request.fromKey,
                        friendMap(request.fromKey, request.fromUsername, request.fromTag,
                                request.fromDisplayName, false, "", "", null));
                updates.put(NODE_FRIENDS + "/" + request.fromKey + "/" + sSelfKey,
                        friendMap(sSelfKey, sSelfUsername, sSelfTag, sSelfDisplayName,
                                false, "", "", null));
                updates.put(NODE_REQUESTS + "/" + sSelfKey + "/" + request.fromKey, null);
                updates.put(NODE_REQUESTS + "/" + request.fromKey + "/" + sSelfKey, null);

                String inboxId = database().getReference(NODE_INBOX)
                        .child(request.fromKey).push().getKey();
                if (inboxId != null) {
                    Map<String, Object> item = new HashMap<>();
                    item.put("type", "friend_accepted");
                    item.put("title", sSelfDisplayName + " accepted your friend request");
                    item.put("body", "You are now friends. Open Friends to say hi.");
                    item.put("fromKey", sSelfKey);
                    item.put("createdAt", ServerValue.TIMESTAMP);
                    item.put("read", false);
                    updates.put(NODE_INBOX + "/" + request.fromKey + "/" + inboxId, item);
                }

                database().getReference().updateChildren(updates)
                        .addOnCompleteListener(task -> {
                            if (task.isSuccessful()) {
                                callback.onComplete(true, "You are now friends with "
                                        + request.fromDisplayName + ".");
                            } else {
                                callback.onComplete(false, "Could not accept request: "
                                        + taskException(task));
                            }
                        });
            }
        });
    }

    public static void declineRequest(@Nullable FriendRequest request,
                                      @NonNull ActionCallback callback) {
        requireReady(new ActionCallback() {
            @Override
            public void onComplete(boolean success, @Nullable String message) {
                if (!success) {
                    callback.onComplete(false, message);
                    return;
                }
                if (request == null || TextUtils.isEmpty(request.fromKey)) {
                    callback.onComplete(false, "That friend request is no longer available.");
                    return;
                }
                Map<String, Object> updates = new HashMap<>();
                updates.put(NODE_REQUESTS + "/" + sSelfKey + "/" + request.fromKey, null);
                updates.put(NODE_REQUESTS + "/" + request.fromKey + "/" + sSelfKey, null);
                database().getReference().updateChildren(updates)
                        .addOnCompleteListener(task -> {
                            if (task.isSuccessful()) {
                                callback.onComplete(true, "Friend request declined.");
                            } else {
                                callback.onComplete(false, "Could not decline request: "
                                        + taskException(task));
                            }
                        });
            }
        });
    }

    public static void removeFriend(@Nullable String friendKey,
                                    @Nullable ActionCallback callback) {
        if (TextUtils.isEmpty(friendKey) || !isReady()) {
            if (callback != null) callback.onComplete(false, "You are not signed in to friends.");
            return;
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put(NODE_FRIENDS + "/" + sSelfKey + "/" + friendKey, null);
        updates.put(NODE_FRIENDS + "/" + friendKey + "/" + sSelfKey, null);
        database().getReference().updateChildren(updates)
                .addOnCompleteListener(task -> {
                    if (callback == null) return;
                    if (task.isSuccessful()) {
                        callback.onComplete(true, "Friend removed.");
                    } else {
                        callback.onComplete(false, "Could not remove friend: "
                                + taskException(task));
                    }
                });
    }

    public static void setFriendMeta(@Nullable String friendKey, boolean favorite,
                                     @Nullable String server, @Nullable String note) {
        if (TextUtils.isEmpty(friendKey) || !isReady()) return;
        Map<String, Object> values = new HashMap<>();
        values.put("favorite", favorite);
        values.put("server", server == null ? "" : server);
        values.put("note", note == null ? "" : note);
        database().getReference(NODE_FRIENDS).child(sSelfKey).child(friendKey)
                .updateChildren(values);
    }

    /** Marks every incoming request/inbox item as viewed. Clears the red dot. */
    public static void markInboxSeen() {
        if (!isReady()) return;
        Map<String, Object> updates = new HashMap<>();
        synchronized (LOCK) {
            for (FriendRequest request : sRequests) {
                if ("pending".equals(request.status) && !request.viewed) {
                    updates.put(NODE_REQUESTS + "/" + sSelfKey + "/" + request.fromKey
                            + "/viewed", true);
                }
            }
            for (InboxItem item : sInbox) {
                if (!item.read) {
                    updates.put(NODE_INBOX + "/" + sSelfKey + "/" + item.id + "/read", true);
                }
            }
        }
        if (!updates.isEmpty()) {
            database().getReference().updateChildren(updates);
        }
    }

    public static void markInboxItemRead(@Nullable String itemId) {
        if (!isReady() || TextUtils.isEmpty(itemId)) return;
        database().getReference(NODE_INBOX).child(sSelfKey).child(itemId)
                .child("read").setValue(true);
    }

    /** Helper for admin/system notifications that should land in the Inbox. */
    public static void pushInboxItem(@Nullable String toDisplayName, @Nullable String type,
                                     @Nullable String title, @Nullable String body,
                                     @Nullable ActionCallback callback) {
        NameParts parts = parseDisplayName(toDisplayName);
        if (parts == null) {
            if (callback != null) callback.onComplete(false, ERROR_INVALID);
            return;
        }
        FirebaseDatabase db = database();
        if (db == null) {
            if (callback != null) callback.onComplete(false, "Firebase is unavailable right now.");
            return;
        }
        String itemId = db.getReference(NODE_INBOX).child(parts.key).push().getKey();
        if (itemId == null) {
            if (callback != null) callback.onComplete(false, "Could not create inbox item.");
            return;
        }
        Map<String, Object> item = new HashMap<>();
        item.put("type", type == null ? "system" : type);
        item.put("title", title == null ? "" : title);
        item.put("body", body == null ? "" : body);
        item.put("createdAt", ServerValue.TIMESTAMP);
        item.put("read", false);
        db.getReference(NODE_INBOX).child(parts.key).child(itemId).setValue(item)
                .addOnCompleteListener(task -> {
                    if (callback == null) return;
                    callback.onComplete(task.isSuccessful(),
                            task.isSuccessful() ? "Inbox item delivered." : taskException(task));
                });
    }

    // ─────────────────────────── identity ───────────────────────────

    private static final class Identity {
        final String key;
        final String username;
        final String tag;
        final String displayName;

        Identity(String key, String username, String tag, String displayName) {
            this.key = key;
            this.username = username;
            this.tag = tag;
            this.displayName = displayName;
        }
    }

    @Nullable
    private static Identity resolveIdentity(@NonNull Context context, @Nullable String rawUsername) {
        String raw = rawUsername;
        if (TextUtils.isEmpty(raw)) {
            try {
                MinecraftAccount account = PojavProfile.getCurrentProfileContent(context, null);
                if (account != null) raw = account.username;
            } catch (Throwable ignored) { }
        }
        String username = sanitizeUsername(raw);
        if (username.isEmpty()) username = "Player";
        while (username.length() < 4) username = username + "_";

        SharedPreferences prefs = context.getSharedPreferences(PREF_IDENTITY, Context.MODE_PRIVATE);
        String tagKey = KEY_TAG_PREFIX + username.toLowerCase(Locale.ROOT);
        String suffix = prefs.getString(tagKey, null);
        if (suffix == null) {
            // One-time migration from the old local friend store.
            try {
                SharedPreferences legacy = context.getSharedPreferences(
                        PREF_LEGACY_STORE, Context.MODE_PRIVATE);
                String old = legacy.getString(KEY_LEGACY_TAG, null);
                if (old != null && old.matches("[0-9]{4}")) suffix = old;
            } catch (Throwable ignored) { }
        }
        if (suffix == null || !suffix.matches("[0-9]{4}")) {
            suffix = String.valueOf(1000 + new Random().nextInt(9000));
        }
        prefs.edit().putString(tagKey, suffix).apply();

        String tag = "#" + suffix;
        String displayName = username + tag;
        String key = username.toLowerCase(Locale.ROOT) + "-" + suffix;
        return new Identity(key, username, tag, displayName);
    }

    @NonNull
    private static String sanitizeUsername(@Nullable String raw) {
        if (raw == null) return "";
        String cleaned = raw.trim().replaceAll("[^A-Za-z0-9_]", "");
        if (cleaned.length() > 16) cleaned = cleaned.substring(0, 16);
        return cleaned;
    }

    // ─────────────────────────── Firebase plumbing ───────────────────────────

    @Nullable
    private static FirebaseDatabase database() {
        if (sDb != null) return sDb;
        try {
            sDb = FirebaseDatabase.getInstance(DATABASE_URL);
            try {
                sDb.setPersistenceEnabled(true);
            } catch (Throwable ignored) { }
        } catch (Throwable t) {
            Log.w(TAG, "Firebase database unavailable", t);
            sDb = null;
            notifyError("Could not reach the DEVIL friends database.");
        }
        return sDb;
    }

    private static void ensureUserRegistered(@NonNull FirebaseDatabase db, @NonNull Identity identity) {
        DatabaseReference ref = db.getReference(NODE_USERS).child(identity.key);
        ref.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Map<String, Object> values = new HashMap<>();
                values.put("key", identity.key);
                values.put("username", identity.username);
                values.put("tag", identity.tag);
                values.put("displayName", identity.displayName);
                values.put("lastSeen", ServerValue.TIMESTAMP);
                if (!snapshot.exists()) {
                    values.put("createdAt", ServerValue.TIMESTAMP);
                    ref.setValue(values);
                } else {
                    ref.updateChildren(values);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Could not register user: " + error.getMessage());
            }
        });
    }

    private static void attachListeners(@NonNull FirebaseDatabase db, @NonNull String selfKey) {
        sRequestsRef = db.getReference(NODE_REQUESTS).child(selfKey);
        sRequestsListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<FriendRequest> requests = new ArrayList<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    FriendRequest request = toRequest(child);
                    if (request != null && "pending".equals(request.status)) requests.add(request);
                }
                Collections.sort(requests, (a, b) -> Long.compare(b.createdAt, a.createdAt));
                synchronized (LOCK) {
                    sRequests.clear();
                    sRequests.addAll(requests);
                }
                publishAll();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Requests listener cancelled: " + error.getMessage());
                notifyError("Friend requests could not be loaded: " + error.getMessage());
            }
        };
        sRequestsRef.addValueEventListener(sRequestsListener);

        sFriendsRef = db.getReference(NODE_FRIENDS).child(selfKey);
        sFriendsListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<FriendProfile> friends = new ArrayList<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    FriendProfile profile = toFriend(child);
                    if (profile != null) friends.add(profile);
                }
                Collections.sort(friends, (a, b) -> {
                    if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
                    return a.fullName().compareToIgnoreCase(b.fullName());
                });
                synchronized (LOCK) {
                    sFriends.clear();
                    sFriends.addAll(friends);
                }
                publishAll();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Friends listener cancelled: " + error.getMessage());
                notifyError("Friends could not be loaded: " + error.getMessage());
            }
        };
        sFriendsRef.addValueEventListener(sFriendsListener);

        sInboxRef = db.getReference(NODE_INBOX).child(selfKey);
        sInboxListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<InboxItem> items = new ArrayList<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    InboxItem item = toInboxItem(child);
                    if (item != null) items.add(item);
                }
                Collections.sort(items, (a, b) -> Long.compare(b.createdAt, a.createdAt));
                synchronized (LOCK) {
                    sInbox.clear();
                    sInbox.addAll(items);
                }
                publishAll();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Inbox listener cancelled: " + error.getMessage());
                notifyError("Inbox could not be loaded: " + error.getMessage());
            }
        };
        sInboxRef.addValueEventListener(sInboxListener);
    }

    private static void detachListeners() {
        try {
            if (sRequestsRef != null && sRequestsListener != null) {
                sRequestsRef.removeEventListener(sRequestsListener);
            }
            if (sFriendsRef != null && sFriendsListener != null) {
                sFriendsRef.removeEventListener(sFriendsListener);
            }
            if (sInboxRef != null && sInboxListener != null) {
                sInboxRef.removeEventListener(sInboxListener);
            }
        } catch (Throwable ignored) { }
        sRequestsRef = null;
        sFriendsRef = null;
        sInboxRef = null;
        sRequestsListener = null;
        sFriendsListener = null;
        sInboxListener = null;
    }

    private static void publishAll() {
        final List<FriendProfile> friends = getFriends();
        final List<FriendRequest> requests = getRequests();
        final List<InboxItem> items = getInbox();
        final int unread = getUnreadCount();
        MAIN.post(() -> {
            for (Listener listener : LISTENERS) {
                listener.onFriendsChanged(friends);
                listener.onRequestsChanged(requests);
                listener.onInboxChanged(items);
                listener.onUnreadChanged(unread);
            }
        });
    }

    private static void notifyError(@NonNull String message) {
        MAIN.post(() -> {
            for (Listener listener : LISTENERS) {
                listener.onError(message);
            }
        });
    }

    private static void requireReady(@NonNull ActionCallback callback) {
        if (!isReady()) {
            callback.onComplete(false, "Open a Minecraft account first to use friends.");
        } else {
            callback.onComplete(true, null);
        }
    }

    private static boolean hasFriend(@Nullable String friendKey) {
        if (TextUtils.isEmpty(friendKey)) return false;
        synchronized (LOCK) {
            for (FriendProfile friend : sFriends) {
                if (friend.key.equals(friendKey)) return true;
            }
        }
        return false;
    }

    private static Map<String, Object> friendMap(@NonNull String key, @Nullable String username,
                                                  @Nullable String tag, @Nullable String displayName,
                                                  boolean favorite, @Nullable String server,
                                                  @Nullable String note, @Nullable Long addedAt) {
        Map<String, Object> values = new HashMap<>();
        values.put("key", key);
        values.put("username", username == null ? "" : username);
        values.put("tag", tag == null ? "" : tag);
        values.put("displayName", displayName == null ? "" : displayName);
        values.put("favorite", favorite);
        values.put("server", server == null ? "" : server);
        values.put("note", note == null ? "" : note);
        values.put("since", addedAt == null ? ServerValue.TIMESTAMP : addedAt);
        return values;
    }

    @Nullable
    private static FriendProfile toFriend(@NonNull DataSnapshot snapshot) {
        String key = snapshot.getKey();
        if (TextUtils.isEmpty(key)) return null;
        FriendProfile profile = new FriendProfile();
        profile.key = key;
        profile.username = stringValue(snapshot, "username", "");
        profile.tag = stringValue(snapshot, "tag", "");
        profile.displayName = stringValue(snapshot, "displayName", "");
        if (TextUtils.isEmpty(profile.displayName)) {
            profile.displayName = profile.username + profile.tag;
        }
        profile.favorite = booleanValue(snapshot, "favorite", false);
        profile.server = stringValue(snapshot, "server", "");
        profile.note = stringValue(snapshot, "note", "");
        profile.addedAt = longValue(snapshot, "since", 0L);
        return profile;
    }

    @Nullable
    private static FriendRequest toRequest(@NonNull DataSnapshot snapshot) {
        String key = snapshot.getKey();
        if (TextUtils.isEmpty(key)) return null;
        FriendRequest request = new FriendRequest();
        request.id = key;
        request.fromKey = stringValue(snapshot, "fromKey", key);
        request.fromUsername = stringValue(snapshot, "fromUsername", "");
        request.fromTag = stringValue(snapshot, "fromTag", "");
        request.fromDisplayName = stringValue(snapshot, "fromDisplayName", "");
        request.toDisplayName = stringValue(snapshot, "toDisplayName", "");
        request.status = stringValue(snapshot, "status", "pending");
        request.viewed = booleanValue(snapshot, "viewed", false);
        request.createdAt = longValue(snapshot, "createdAt", 0L);
        if (TextUtils.isEmpty(request.fromDisplayName)) {
            request.fromDisplayName = request.fromUsername + request.fromTag;
        }
        return request;
    }

    @Nullable
    private static InboxItem toInboxItem(@NonNull DataSnapshot snapshot) {
        String key = snapshot.getKey();
        if (TextUtils.isEmpty(key)) return null;
        InboxItem item = new InboxItem();
        item.id = key;
        item.type = stringValue(snapshot, "type", "system");
        item.title = stringValue(snapshot, "title", "");
        item.body = stringValue(snapshot, "body", "");
        item.fromKey = stringValue(snapshot, "fromKey", "");
        item.createdAt = longValue(snapshot, "createdAt", 0L);
        item.read = booleanValue(snapshot, "read", false);
        return item;
    }

    private static String stringValue(@NonNull DataSnapshot snapshot, @NonNull String key,
                                      @NonNull String fallback) {
        Object value = snapshot.child(key).getValue();
        if (value == null) return fallback;
        String text = String.valueOf(value);
        return text.isEmpty() ? fallback : text;
    }

    private static boolean booleanValue(@NonNull DataSnapshot snapshot, @NonNull String key,
                                        boolean fallback) {
        Object value = snapshot.child(key).getValue();
        if (value instanceof Boolean) return (Boolean) value;
        if (value != null) return Boolean.parseBoolean(String.valueOf(value));
        return fallback;
    }

    private static long longValue(@NonNull DataSnapshot snapshot, @NonNull String key,
                                  long fallback) {
        Object value = snapshot.child(key).getValue();
        if (value instanceof Number) return ((Number) value).longValue();
        return fallback;
    }

    private static String taskException(@NonNull com.google.android.gms.tasks.Task<?> task) {
        if (task.getException() != null && task.getException().getMessage() != null) {
            return task.getException().getMessage();
        }
        return "Firebase request failed.";
    }
}
