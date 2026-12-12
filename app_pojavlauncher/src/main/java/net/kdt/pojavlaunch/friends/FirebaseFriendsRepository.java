package net.kdt.pojavlaunch.friends;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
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

/**
 * DEVIL LAUNCHER PRO — cloud friends, requests and launcher inbox.
 *
 * <p>Everything lives in Firebase Realtime Database so a friend code can only be
 * added when the matching account really exists. The database layout is:</p>
 *
 * <pre>
 * users/{name_1234}                    username, tag, fullCode, createdAt, lastSeenAt
 * friends/{name_1234}/{friend_1234}    username, tag, favorite, server, note, addedAt
 * friend_requests/{to_1234}/{from_1234}  fromKey, username, tag, message, server, note, createdAt
 * friend_requests_sent/{from_1234}/{to_1234}
 * inbox/{name_1234}/{itemId}           title, message, type, url, read, createdAt
 * </pre>
 *
 * <p>Firebase keys cannot contain {@code #}, so the visible code
 * {@code Name#1234} is stored under the key {@code name_1234}. The visible
 * code is always preserved in the {@code fullCode} field (and reconstructed
 * from {@code username} + {@code tag} for older records).</p>
 */
public final class FirebaseFriendsRepository {

    /** Dedicated RTDB instance for DEVIL LAUNCHER. */
    public static final String DATABASE_URL =
            "https://devil-launcher--default-rtdb.asia-southeast1.firebasedatabase.app";

    private static final String NODE_USERS = "users";
    private static final String NODE_FRIENDS = "friends";
    private static final String NODE_REQUESTS = "friend_requests";
    private static final String NODE_REQUESTS_SENT = "friend_requests_sent";
    private static final String NODE_INBOX = "inbox";

    private static final String IDENTITY_PREFS = "devil_friends_identity";
    private static final String LEGACY_PREFS = "devil_friends_store";
    private static final String KEY_TAG = "self_code_suffix";
    private static final String KEY_SEEN_REQUESTS = "inbox_seen_requests_at";
    private static final String KEY_SEEN_ITEMS = "inbox_seen_items_at";

    private static final Random RANDOM = new Random();
    private static volatile FirebaseFriendsRepository sInstance;
    private static volatile FirebaseDatabase sDatabase;

    private FirebaseFriendsRepository() { }

    public static FirebaseFriendsRepository get() {
        FirebaseFriendsRepository local = sInstance;
        if (local == null) {
            synchronized (FirebaseFriendsRepository.class) {
                local = sInstance;
                if (local == null) {
                    local = new FirebaseFriendsRepository();
                    sInstance = local;
                }
            }
        }
        return local;
    }

    // ─────────────────────────── contracts ───────────────────────────

    public interface Callback<T> {
        void onSuccess(T value);
        void onError(String message);
    }

    public interface ValueListener<T> {
        void onValue(T value);
    }

    /** Removes a realtime listener. Safe to call more than once. */
    public interface ListenerHandle {
        void remove();
    }

    private static final ListenerHandle NO_OP_HANDLE = () -> { };

    // ─────────────────────────── models ───────────────────────────

    public static final class SelfIdentity {
        public final String username;
        public final String tag;
        public final String fullCode;
        public final String userKey;
        public final boolean valid;
        @Nullable public final String validationError;

        SelfIdentity(String username, String tag, boolean valid, @Nullable String validationError) {
            this.username = username;
            this.tag = tag;
            this.fullCode = username + "#" + tag;
            this.userKey = toUserKey(this.fullCode);
            this.valid = valid;
            this.validationError = validationError;
        }
    }

    public static final class FriendProfile {
        public String key = "";
        public String username = "";
        public String tag = "";
        public String server = "";
        public String note = "";
        public boolean favorite;
        public long addedAt;
        public long lastSeenAt;

        public String fullCode() {
            if (TextUtils.isEmpty(tag)) return username;
            return username + "#" + tag;
        }
    }

    public static final class FriendRequest {
        public String fromKey = "";
        public String username = "";
        public String tag = "";
        public String message = "";
        public String server = "";
        public String note = "";
        public long createdAt;

        public String fullCode() {
            if (TextUtils.isEmpty(tag)) return username;
            return username + "#" + tag;
        }
    }

    public static final class InboxItem {
        public String id = "";
        public String title = "";
        public String message = "";
        public String type = "message";
        public String url = "";
        public boolean read;
        public long createdAt;
    }

    public static final class UnreadState {
        public final int friendRequests;
        public final int inboxItems;

        public UnreadState(int friendRequests, int inboxItems) {
            this.friendRequests = friendRequests;
            this.inboxItems = inboxItems;
        }

        public int total() {
            return friendRequests + inboxItems;
        }

        public boolean hasUnread() {
            return total() > 0;
        }
    }

    // ─────────────────────────── identity + validation ───────────────────────────

    public static SelfIdentity resolveIdentity(@NonNull Context context) {
        String username = resolveProfileUsername(context);
        String tag = ensureTag(context);
        String error = validateFriendCode(username + "#" + tag);
        return new SelfIdentity(username, tag, error == null, error);
    }

    /**
     * Validates a visible friend code. Returns {@code null} when valid, or a
     * user-facing message describing exactly what is wrong.
     */
    @Nullable
    public static String validateFriendCode(@Nullable String rawCode) {
        if (rawCode == null || rawCode.trim().isEmpty()) {
            return "Enter a friend code, for example Name#1234.";
        }
        String code = rawCode.trim();
        int hash = code.indexOf('#');
        if (hash < 0) {
            return "Friend codes must end with # and four digits, for example Name#1234.";
        }
        String name = code.substring(0, hash).trim();
        String tag = code.substring(hash + 1).trim();
        if (name.length() < 4) {
            return "Usernames must be at least 4 letters long (e.g. Name#1234).";
        }
        if (name.length() > 20) {
            return "Usernames can be at most 20 characters before #.";
        }
        if (!name.matches("[A-Za-z0-9_]+")) {
            return "Usernames can only use letters, numbers, and underscores.";
        }
        if (!tag.matches("[0-9]{4}")) {
            return "Friend codes must end with # and four digits, for example Name#1234.";
        }
        if (!code.substring(hash + 1).equals(tag)) {
            return "Friend codes must end with # and four digits, for example Name#1234.";
        }
        return null;
    }

    public static boolean isValidFriendCode(@Nullable String rawCode) {
        return validateFriendCode(rawCode) == null;
    }

    /** Firebase-safe key for a visible {@code Name#1234} code. */
    public static String toUserKey(@NonNull String rawCode) {
        String code = rawCode.trim();
        int hash = code.indexOf('#');
        if (hash < 0) {
            return code.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        }
        String name = code.substring(0, hash).trim().toLowerCase(Locale.ROOT);
        String tag = code.substring(hash + 1).trim();
        return name + "_" + tag;
    }

    private static String resolveProfileUsername(@NonNull Context context) {
        try {
            MinecraftAccount account = PojavProfile.getCurrentProfileContent(context, null);
            if (account != null && !TextUtils.isEmpty(account.username)) {
                return account.username.trim();
            }
        } catch (Throwable ignored) { }
        return "Player";
    }

    private static String ensureTag(@NonNull Context context) {
        SharedPreferences identity = context.getSharedPreferences(IDENTITY_PREFS, Context.MODE_PRIVATE);
        SharedPreferences legacy = context.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE);
        String tag = identity.getString(KEY_TAG, null);
        String legacyTag = legacy.getString(KEY_TAG, null);
        if (isValidTag(legacyTag)) {
            // Keep the code the player already shared before the cloud migration.
            tag = legacyTag;
        }
        if (!isValidTag(tag)) {
            tag = String.valueOf(1000 + RANDOM.nextInt(9000));
        }
        if (!tag.equals(identity.getString(KEY_TAG, null))) {
            identity.edit().putString(KEY_TAG, tag).apply();
        }
        if (!tag.equals(legacyTag)) {
            legacy.edit().putString(KEY_TAG, tag).apply();
        }
        return tag;
    }

    private static boolean isValidTag(@Nullable String tag) {
        return tag != null && tag.matches("[0-9]{4}");
    }

    // ─────────────────────────── database helpers ───────────────────────────

    private static DatabaseReference root() {
        FirebaseDatabase database = sDatabase;
        if (database == null) {
            synchronized (FirebaseFriendsRepository.class) {
                database = sDatabase;
                if (database == null) {
                    database = FirebaseDatabase.getInstance(DATABASE_URL);
                    sDatabase = database;
                }
            }
        }
        return database.getReference();
    }

    private static String string(DataSnapshot snapshot, String key) {
        if (snapshot == null) return "";
        Object value = snapshot.child(key).getValue();
        return value == null ? "" : String.valueOf(value);
    }

    private static long longValue(DataSnapshot snapshot, String key) {
        if (snapshot == null) return 0L;
        Object value = snapshot.child(key).getValue();
        if (value instanceof Number) return ((Number) value).longValue();
        if (value != null) {
            try { return Long.parseLong(String.valueOf(value)); } catch (Throwable ignored) { }
        }
        return 0L;
    }

    private static boolean boolValue(DataSnapshot snapshot, String key) {
        if (snapshot == null) return false;
        Object value = snapshot.child(key).getValue();
        if (value instanceof Boolean) return (Boolean) value;
        return value != null && Boolean.parseBoolean(String.valueOf(value));
    }

    private static FriendProfile friendFrom(DataSnapshot snapshot, String fallbackKey) {
        FriendProfile friend = new FriendProfile();
        friend.key = snapshot.getKey() != null ? snapshot.getKey() : fallbackKey;
        friend.username = string(snapshot, "username");
        friend.tag = string(snapshot, "tag");
        friend.server = string(snapshot, "server");
        friend.note = string(snapshot, "note");
        friend.favorite = boolValue(snapshot, "favorite");
        friend.addedAt = longValue(snapshot, "addedAt");
        friend.lastSeenAt = longValue(snapshot, "lastSeenAt");
        if (TextUtils.isEmpty(friend.username)) {
            String fullCode = string(snapshot, "fullCode");
            int hash = fullCode.indexOf('#');
            if (hash > 0) {
                friend.username = fullCode.substring(0, hash);
                if (TextUtils.isEmpty(friend.tag)) friend.tag = fullCode.substring(hash + 1);
            }
        }
        return friend;
    }

    private static FriendRequest requestFrom(DataSnapshot snapshot) {
        FriendRequest request = new FriendRequest();
        request.fromKey = snapshot.getKey() != null ? snapshot.getKey() : string(snapshot, "fromKey");
        request.username = string(snapshot, "username");
        request.tag = string(snapshot, "tag");
        request.message = string(snapshot, "message");
        request.server = string(snapshot, "server");
        request.note = string(snapshot, "note");
        request.createdAt = longValue(snapshot, "createdAt");
        if (TextUtils.isEmpty(request.username)) {
            String fullCode = string(snapshot, "fullCode");
            int hash = fullCode.indexOf('#');
            if (hash > 0) {
                request.username = fullCode.substring(0, hash);
                if (TextUtils.isEmpty(request.tag)) request.tag = fullCode.substring(hash + 1);
            }
        }
        return request;
    }

    private static InboxItem inboxItemFrom(DataSnapshot snapshot) {
        InboxItem item = new InboxItem();
        item.id = snapshot.getKey() != null ? snapshot.getKey() : "";
        item.title = string(snapshot, "title");
        item.message = string(snapshot, "message");
        item.type = string(snapshot, "type");
        item.url = string(snapshot, "url");
        item.read = boolValue(snapshot, "read");
        item.createdAt = longValue(snapshot, "createdAt");
        if (TextUtils.isEmpty(item.type)) item.type = "message";
        return item;
    }

    private static Map<String, Object> friendValues(String username, String tag, String server,
                                                   String note, long addedAt, boolean favorite) {
        Map<String, Object> values = new HashMap<>();
        values.put("username", username);
        values.put("tag", tag);
        values.put("fullCode", TextUtils.isEmpty(tag) ? username : username + "#" + tag);
        values.put("server", server == null ? "" : server);
        values.put("note", note == null ? "" : note);
        values.put("favorite", favorite);
        values.put("addedAt", addedAt);
        return values;
    }

    // ─────────────────────────── account registration ───────────────────────────

    /**
     * Registers (or refreshes) the current player under {@code /users}. This is
     * what makes a friend code discoverable by other players.
     */
    public void ensureCurrentUser(@NonNull Context context, @NonNull Callback<SelfIdentity> callback) {
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid) {
            callback.onError(self.validationError != null
                    ? self.validationError
                    : "Your username must be at least 4 letters long.");
            return;
        }
        try {
            final DatabaseReference userRef = root().child(NODE_USERS).child(self.userKey);
            userRef.addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    long now = System.currentTimeMillis();
                    Map<String, Object> values = new HashMap<>();
                    values.put("username", self.username);
                    values.put("tag", self.tag);
                    values.put("fullCode", self.fullCode);
                    values.put("lastSeenAt", now);
                    if (!snapshot.exists()) values.put("createdAt", now);
                    userRef.updateChildren(values).addOnCompleteListener(task -> {
                        if (task.isSuccessful()) {
                            callback.onSuccess(self);
                        } else {
                            callback.onError("Could not sync your account with Firebase.");
                        }
                    });
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    callback.onError("Could not reach Firebase: " + error.getMessage());
                }
            });
        } catch (Throwable t) {
            callback.onError("Cloud friends are unavailable right now.");
        }
    }

    /**
     * Looks a visible friend code up in {@code /users}. A missing record is
     * reported as the required "User does not exist" error.
     */
    public void findUser(@Nullable String rawCode, @NonNull Callback<FriendProfile> callback) {
        String validation = validateFriendCode(rawCode);
        if (validation != null) {
            callback.onError(validation);
            return;
        }
        final String code = rawCode.trim();
        final String key = toUserKey(code);
        try {
            root().child(NODE_USERS).child(key)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            if (!snapshot.exists()) {
                                callback.onError("User does not exist");
                                return;
                            }
                            FriendProfile profile = friendFrom(snapshot, key);
                            if (TextUtils.isEmpty(profile.username)) profile.username = code;
                            callback.onSuccess(profile);
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) {
                            callback.onError("Could not check that user: " + error.getMessage());
                        }
                    });
        } catch (Throwable t) {
            callback.onError("Cloud friends are unavailable right now.");
        }
    }

    // ─────────────────────────── friend requests ───────────────────────────

    public void sendFriendRequest(@NonNull Context context, @Nullable String rawCode,
                                  @Nullable String server, @Nullable String note,
                                  @NonNull Callback<FriendProfile> callback) {
        String validation = validateFriendCode(rawCode);
        if (validation != null) {
            callback.onError(validation);
            return;
        }
        final String code = rawCode.trim();
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid) {
            callback.onError(self.validationError != null
                    ? self.validationError
                    : "Your username must be at least 4 letters long.");
            return;
        }
        final String targetKey = toUserKey(code);
        if (targetKey.equals(self.userKey)) {
            callback.onError("You cannot add yourself.");
            return;
        }

        ensureCurrentUser(context, new Callback<SelfIdentity>() {
            @Override
            public void onSuccess(SelfIdentity value) {
                lookupThenSend(self, targetKey, code, server, note, callback);
            }

            @Override
            public void onError(String message) {
                callback.onError(message);
            }
        });
    }

    private void lookupThenSend(SelfIdentity self, String targetKey, String code,
                                @Nullable String server, @Nullable String note,
                                Callback<FriendProfile> callback) {
        try {
            DatabaseReference users = root().child(NODE_USERS).child(targetKey);
            users.addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot userSnapshot) {
                    if (!userSnapshot.exists()) {
                        callback.onError("User does not exist");
                        return;
                    }
                    final FriendProfile target = friendFrom(userSnapshot, targetKey);
                    if (TextUtils.isEmpty(target.username)) target.username = code;
                    if (TextUtils.isEmpty(target.tag)) {
                        int hash = code.indexOf('#');
                        if (hash > 0) target.tag = code.substring(hash + 1);
                    }
                    checkExisting(self, target, server, note, callback);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    callback.onError("Could not check that user: " + error.getMessage());
                }
            });
        } catch (Throwable t) {
            callback.onError("Cloud friends are unavailable right now.");
        }
    }

    private void checkExisting(SelfIdentity self, FriendProfile target, @Nullable String server,
                               @Nullable String note, Callback<FriendProfile> callback) {
        DatabaseReference friendsRef = root().child(NODE_FRIENDS).child(self.userKey)
                .child(target.key);
        friendsRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot friendSnapshot) {
                if (friendSnapshot.exists()) {
                    callback.onError(target.username + " is already in your friends list.");
                    return;
                }
                DatabaseReference pendingRef = root().child(NODE_REQUESTS).child(target.key)
                        .child(self.userKey);
                pendingRef.addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot requestSnapshot) {
                        if (requestSnapshot.exists()) {
                            callback.onError("Friend request already sent to " + target.username + ".");
                            return;
                        }
                        writeRequest(self, target, server, note, callback);
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        callback.onError("Could not check pending requests: " + error.getMessage());
                    }
                });
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                callback.onError("Could not check your friends list: " + error.getMessage());
            }
        });
    }

    private void writeRequest(SelfIdentity self, FriendProfile target, @Nullable String server,
                              @Nullable String note, Callback<FriendProfile> callback) {
        long now = System.currentTimeMillis();
        Map<String, Object> values = new HashMap<>();
        values.put("fromKey", self.userKey);
        values.put("username", self.username);
        values.put("tag", self.tag);
        values.put("fullCode", self.fullCode);
        values.put("message", note == null ? "" : note);
        values.put("server", server == null ? "" : server);
        values.put("note", note == null ? "" : note);
        values.put("createdAt", now);
        values.put("status", "pending");

        Map<String, Object> updates = new HashMap<>();
        updates.put("/" + NODE_REQUESTS + "/" + target.key + "/" + self.userKey, values);
        updates.put("/" + NODE_REQUESTS_SENT + "/" + self.userKey + "/" + target.key, values);
        try {
            root().updateChildren(updates).addOnCompleteListener(task -> {
                if (task.isSuccessful()) {
                    callback.onSuccess(target);
                } else {
                    callback.onError("Could not send the friend request.");
                }
            });
        } catch (Throwable t) {
            callback.onError("Cloud friends are unavailable right now.");
        }
    }

    public void acceptRequest(@NonNull Context context, @NonNull FriendRequest request,
                              @NonNull Callback<Void> callback) {
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid) {
            callback.onError(self.validationError != null
                    ? self.validationError : "Could not resolve your account.");
            return;
        }
        long now = System.currentTimeMillis();
        Map<String, Object> updates = new HashMap<>();
        updates.put("/" + NODE_FRIENDS + "/" + self.userKey + "/" + request.fromKey,
                friendValues(request.username, request.tag, request.server, request.note,
                        now, false));
        updates.put("/" + NODE_FRIENDS + "/" + request.fromKey + "/" + self.userKey,
                friendValues(self.username, self.tag, "", "", now, false));
        updates.put("/" + NODE_REQUESTS + "/" + self.userKey + "/" + request.fromKey, null);
        updates.put("/" + NODE_REQUESTS_SENT + "/" + request.fromKey + "/" + self.userKey, null);
        Map<String, Object> inboxItem = new HashMap<>();
        inboxItem.put("title", "Friend request accepted");
        inboxItem.put("message", self.username + "#" + self.tag
                + " accepted your friend request. You can now join each other's servers.");
        inboxItem.put("type", "friend");
        inboxItem.put("read", false);
        inboxItem.put("createdAt", now);
        updates.put("/" + NODE_INBOX + "/" + request.fromKey + "/accepted_" + self.userKey
                + "_" + now, inboxItem);
        try {
            root().updateChildren(updates).addOnCompleteListener(task -> {
                if (task.isSuccessful()) callback.onSuccess(null);
                else callback.onError("Could not accept that request.");
            });
        } catch (Throwable t) {
            callback.onError("Cloud friends are unavailable right now.");
        }
    }

    public void declineRequest(@NonNull Context context, @NonNull FriendRequest request,
                               @NonNull Callback<Void> callback) {
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid) {
            callback.onError(self.validationError != null
                    ? self.validationError : "Could not resolve your account.");
            return;
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("/" + NODE_REQUESTS + "/" + self.userKey + "/" + request.fromKey, null);
        updates.put("/" + NODE_REQUESTS_SENT + "/" + request.fromKey + "/" + self.userKey, null);
        try {
            root().updateChildren(updates).addOnCompleteListener(task -> {
                if (task.isSuccessful()) callback.onSuccess(null);
                else callback.onError("Could not decline that request.");
            });
        } catch (Throwable t) {
            callback.onError("Cloud friends are unavailable right now.");
        }
    }

    // ─────────────────────────── friend roster operations ───────────────────────────

    public void removeFriend(@NonNull Context context, @NonNull String friendKey,
                             @NonNull Callback<Void> callback) {
        final SelfIdentity self = resolveIdentity(context);
        if (TextUtils.isEmpty(friendKey)) {
            callback.onError("That friend no longer exists.");
            return;
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("/" + NODE_FRIENDS + "/" + self.userKey + "/" + friendKey, null);
        updates.put("/" + NODE_FRIENDS + "/" + friendKey + "/" + self.userKey, null);
        try {
            root().updateChildren(updates).addOnCompleteListener(task -> {
                if (task.isSuccessful()) callback.onSuccess(null);
                else callback.onError("Could not remove that friend.");
            });
        } catch (Throwable t) {
            callback.onError("Cloud friends are unavailable right now.");
        }
    }

    public void setFavorite(@NonNull Context context, @NonNull String friendKey,
                            boolean favorite) {
        final SelfIdentity self = resolveIdentity(context);
        if (TextUtils.isEmpty(friendKey)) return;
        try {
            root().child(NODE_FRIENDS).child(self.userKey).child(friendKey)
                    .child("favorite").setValue(favorite);
        } catch (Throwable ignored) { }
    }

    public void updateFriendDetails(@NonNull Context context, @NonNull String friendKey,
                                    @Nullable String server, @Nullable String note,
                                    @NonNull Callback<Void> callback) {
        final SelfIdentity self = resolveIdentity(context);
        if (TextUtils.isEmpty(friendKey)) {
            callback.onError("That friend no longer exists.");
            return;
        }
        Map<String, Object> values = new HashMap<>();
        values.put("server", server == null ? "" : server);
        values.put("note", note == null ? "" : note);
        try {
            root().child(NODE_FRIENDS).child(self.userKey).child(friendKey)
                    .updateChildren(values).addOnCompleteListener(task -> {
                        if (task.isSuccessful()) callback.onSuccess(null);
                        else callback.onError("Could not update that friend.");
                    });
        } catch (Throwable t) {
            callback.onError("Cloud friends are unavailable right now.");
        }
    }

    // ─────────────────────────── realtime listeners ───────────────────────────

    public ListenerHandle watchFriends(@NonNull Context context,
                                       @NonNull ValueListener<List<FriendProfile>> listener) {
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid) {
            listener.onValue(Collections.emptyList());
            return NO_OP_HANDLE;
        }
        try {
            final DatabaseReference ref = root().child(NODE_FRIENDS).child(self.userKey);
            final ValueEventListener valueListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    List<FriendProfile> friends = new ArrayList<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        FriendProfile friend = friendFrom(child, child.getKey());
                        if (!TextUtils.isEmpty(friend.username)) friends.add(friend);
                    }
                    listener.onValue(friends);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    listener.onValue(Collections.emptyList());
                }
            };
            ref.addValueEventListener(valueListener);
            return () -> ref.removeEventListener(valueListener);
        } catch (Throwable t) {
            listener.onValue(Collections.emptyList());
            return NO_OP_HANDLE;
        }
    }

    public ListenerHandle watchIncomingRequests(@NonNull Context context,
                                                @NonNull ValueListener<List<FriendRequest>> listener) {
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid) {
            listener.onValue(Collections.emptyList());
            return NO_OP_HANDLE;
        }
        try {
            final DatabaseReference ref = root().child(NODE_REQUESTS).child(self.userKey);
            final ValueEventListener valueListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    List<FriendRequest> requests = new ArrayList<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        FriendRequest request = requestFrom(child);
                        if (!TextUtils.isEmpty(request.username)) requests.add(request);
                    }
                    Collections.sort(requests, (a, b) -> Long.compare(b.createdAt, a.createdAt));
                    listener.onValue(requests);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    listener.onValue(Collections.emptyList());
                }
            };
            ref.addValueEventListener(valueListener);
            return () -> ref.removeEventListener(valueListener);
        } catch (Throwable t) {
            listener.onValue(Collections.emptyList());
            return NO_OP_HANDLE;
        }
    }

    public ListenerHandle watchInbox(@NonNull Context context,
                                     @NonNull ValueListener<List<InboxItem>> listener) {
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid) {
            listener.onValue(Collections.emptyList());
            return NO_OP_HANDLE;
        }
        try {
            final DatabaseReference ref = root().child(NODE_INBOX).child(self.userKey);
            final ValueEventListener valueListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    List<InboxItem> items = new ArrayList<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        InboxItem item = inboxItemFrom(child);
                        if (!TextUtils.isEmpty(item.title) || !TextUtils.isEmpty(item.message)) {
                            items.add(item);
                        }
                    }
                    Collections.sort(items, (a, b) -> Long.compare(b.createdAt, a.createdAt));
                    listener.onValue(items);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    listener.onValue(Collections.emptyList());
                }
            };
            ref.addValueEventListener(valueListener);
            return () -> ref.removeEventListener(valueListener);
        } catch (Throwable t) {
            listener.onValue(Collections.emptyList());
            return NO_OP_HANDLE;
        }
    }

    /**
     * Watch the two counters that drive the red dot: pending friend requests
     * plus unread inbox items. The request counter clears when the inbox is
     * opened; inbox items clear when they are marked as read.
     */
    public ListenerHandle watchUnread(@NonNull Context context,
                                      @NonNull ValueListener<UnreadState> listener) {
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid) {
            listener.onValue(new UnreadState(0, 0));
            return NO_OP_HANDLE;
        }
        final int[] counts = new int[]{0, 0};
        final boolean[] received = new boolean[]{false, false};
        final DatabaseReference requestsRef = root().child(NODE_REQUESTS).child(self.userKey);
        final DatabaseReference inboxRef = root().child(NODE_INBOX).child(self.userKey);

        final ValueEventListener requestsListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                int count = 0;
                for (DataSnapshot child : snapshot.getChildren()) {
                    // Requests stay "unread" until the Inbox is opened and the
                    // seen flag is written back to RTDB.
                    if (!boolValue(child, "seen")) count++;
                }
                counts[0] = count;
                received[0] = true;
                if (received[0] && received[1]) {
                    listener.onValue(new UnreadState(counts[0], counts[1]));
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                received[0] = true;
                if (received[0] && received[1]) {
                    listener.onValue(new UnreadState(counts[0], counts[1]));
                }
            }
        };

        final ValueEventListener inboxListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                int count = 0;
                for (DataSnapshot child : snapshot.getChildren()) {
                    if (!boolValue(child, "read")) count++;
                }
                counts[1] = count;
                received[1] = true;
                if (received[0] && received[1]) {
                    listener.onValue(new UnreadState(counts[0], counts[1]));
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                received[1] = true;
                if (received[0] && received[1]) {
                    listener.onValue(new UnreadState(counts[0], counts[1]));
                }
            }
        };

        try {
            requestsRef.addValueEventListener(requestsListener);
            inboxRef.addValueEventListener(inboxListener);
        } catch (Throwable t) {
            listener.onValue(new UnreadState(0, 0));
            return NO_OP_HANDLE;
        }
        return () -> {
            requestsRef.removeEventListener(requestsListener);
            inboxRef.removeEventListener(inboxListener);
        };
    }

    // ─────────────────────────── inbox read state ───────────────────────────

    /**
     * Called when the inbox screen is opened: clears the red dot by marking
     * every current inbox item read and remembering when requests were seen.
     */
    public void markInboxViewed(@NonNull Context context) {
        final SelfIdentity self = resolveIdentity(context);
        long now = System.currentTimeMillis();
        context.getSharedPreferences(IDENTITY_PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KEY_SEEN_REQUESTS, now)
                .putLong(KEY_SEEN_ITEMS, now)
                .apply();
        if (!self.valid) return;
        try {
            root().child(NODE_USERS).child(self.userKey).child("inboxSeenAt").setValue(now);
            final DatabaseReference inboxRef = root().child(NODE_INBOX).child(self.userKey);
            inboxRef.addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    Map<String, Object> updates = new HashMap<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        if (!boolValue(child, "read")) {
                            String id = child.getKey();
                            if (id == null) continue;
                            updates.put("/" + NODE_INBOX + "/" + self.userKey + "/" + id + "/read", true);
                            updates.put("/" + NODE_INBOX + "/" + self.userKey + "/" + id + "/readAt", now);
                        }
                    }
                    if (!updates.isEmpty()) root().updateChildren(updates);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) { }
            });

            // Friend requests use a per-request "seen" flag so the red dot
            // clears immediately, for every device, once the Inbox is opened.
            root().child(NODE_REQUESTS).child(self.userKey)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            Map<String, Object> updates = new HashMap<>();
                            for (DataSnapshot child : snapshot.getChildren()) {
                                if (!boolValue(child, "seen")) {
                                    String id = child.getKey();
                                    if (id == null) continue;
                                    updates.put("/" + NODE_REQUESTS + "/" + self.userKey
                                            + "/" + id + "/seen", true);
                                    updates.put("/" + NODE_REQUESTS + "/" + self.userKey
                                            + "/" + id + "/seenAt", now);
                                }
                            }
                            if (!updates.isEmpty()) root().updateChildren(updates);
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) { }
                    });
        } catch (Throwable ignored) { }
    }

    public void markInboxItemRead(@NonNull Context context, @NonNull String itemId) {
        final SelfIdentity self = resolveIdentity(context);
        if (!self.valid || TextUtils.isEmpty(itemId)) return;
        try {
            Map<String, Object> values = new HashMap<>();
            values.put("read", true);
            values.put("readAt", System.currentTimeMillis());
            root().child(NODE_INBOX).child(self.userKey).child(itemId)
                    .updateChildren(values);
        } catch (Throwable ignored) { }
    }
}
