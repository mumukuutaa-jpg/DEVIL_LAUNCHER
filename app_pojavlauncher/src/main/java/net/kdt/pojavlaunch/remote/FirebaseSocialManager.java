package net.kdt.pojavlaunch.remote;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Base64;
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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * DEVIL LAUNCHER PRO — Firebase Realtime Database social layer.
 *
 * <p>Replaces the old device-local friends roster. The schema is intentionally
 * small and readable from the Firebase console:</p>
 *
 * <pre>
 * users/{uid}                                  account (username + #tag)
 * friendRequests/{receiverUid}/{senderUid}     pending / accepted / declined
 * outgoingRequests/{senderUid}/{receiverUid}   mirror for the sender
 * friends/{uid}/{friendUid}                    roster + favourite / note / server
 * inbox/{uid}/{itemId}                         unread badge + notifications
 * </pre>
 *
 * <p>{@code uid} is a URL-safe Base64 encoding of the lowercase friend code
 * ({@code Name#1234}), so friend codes never appear directly in Firebase keys
 * (the {@code #} character is illegal in a Firebase path).</p>
 *
 * <p>The database URL is the project URL confirmed for this build.</p>
 */
public final class FirebaseSocialManager {

    private static final String TAG = "FirebaseSocial";

    /**
     * Live database for the devil launcher project (canonical RTDB URL).
     * Also tolerate legacy/typo host form seen in older builds:
     * https://devil-launcher--default-rtdb.asia-southeast1.firebasedatabase.app
     */
    public static final String DB_URL =
            "https://devil-launcher-default-rtdb.asia-southeast1.firebasedatabase.app";

    private static final String PREFS_NAME = "devil_friends_store";
    private static final String KEY_CODE_SUFFIX = "self_code_suffix";

    private static final Pattern CODE_PATTERN =
            Pattern.compile("^([A-Za-z0-9_]{4,20})#([0-9]{4,6})$");

    private static FirebaseDatabase sDatabase;

    private FirebaseSocialManager() { }

    // ───────────────────────── identity ─────────────────────────

    public static final class Identity {
        public final String username;
        public final String tag;
        public final String friendCode;
        public final String uid;
        public final boolean microsoft;

        Identity(String username, String tag, boolean microsoft) {
            this.username = username;
            this.tag = tag;
            this.friendCode = username + tag;
            this.uid = uidForCode(friendCode);
            this.microsoft = microsoft;
        }

        public String displayName() {
            return friendCode;
        }
    }

    /**
     * UI-only helper: hides a trailing #1234-#123456 discriminator from displayed names.
     * Never use for storage, lookups, friend codes, mentions, or unique identity logic.
     */
    @NonNull
    public static String displayNameWithoutTag(@Nullable String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.isEmpty()) return "";
        // Only strip a trailing discriminator (e.g. Player#1234). Keeps base names intact.
        String stripped = t.replaceFirst("\\s*#\\d{4,6}$", "");
        stripped = stripped.trim();
        return stripped.isEmpty() ? t : stripped;
    }

    /** Reads the active Minecraft profile and guarantees a {@code Name#1234} code. */
    @NonNull
    public static Identity resolveIdentity(@NonNull Context ctx) {
        String username = "Player";
        boolean microsoft = false;
        try {
            MinecraftAccount account = PojavProfile.getCurrentProfileContent(ctx, null);
            if (account != null && !TextUtils.isEmpty(account.username)) {
                username = sanitizeUsername(account.username);
                microsoft = account.isMicrosoft;
            }
        } catch (Throwable ignored) { }

        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String suffix = prefs.getString(KEY_CODE_SUFFIX, null);
        if (suffix == null || !suffix.matches("[0-9]{4,6}")) {
            suffix = String.valueOf(1000 + new Random().nextInt(9000));
            prefs.edit().putString(KEY_CODE_SUFFIX, suffix).apply();
        }
        return new Identity(username, "#" + suffix, microsoft);
    }

    /** Resolve the already-created identity for the launched account without creating a new tag. */
    @Nullable
    @SuppressWarnings("deprecation")
    public static Identity existingIdentityForProfile(@NonNull Context ctx, @Nullable String profileName) {
        try {
            MinecraftAccount account = PojavProfile.getCurrentProfileContent(ctx, profileName);
            if (account == null || TextUtils.isEmpty(account.username)) return null;
            SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_MULTI_PROCESS);
            String suffix = prefs.getString(KEY_CODE_SUFFIX, null);
            if (suffix == null || !suffix.matches("[0-9]{4,6}")) return null;
            return new Identity(sanitizeUsername(account.username), "#" + suffix, account.isMicrosoft);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    @NonNull
    private static String sanitizeUsername(@Nullable String raw) {
        String clean = raw == null ? "" : raw.trim().replaceAll("[^A-Za-z0-9_]", "");
        if (clean.length() < 4) clean = "Player" + clean;
        if (clean.length() > 20) clean = clean.substring(0, 20);
        return clean;
    }

    /** Returns {@code Name#1234}, or {@code null} when the code is malformed. */
    @Nullable
    public static String normalizeCode(@Nullable String raw) {
        if (raw == null) return null;
        Matcher matcher = CODE_PATTERN.matcher(raw.trim());
        if (!matcher.matches()) return null;
        return matcher.group(1) + "#" + matcher.group(2);
    }

    /** True when the name is at least four characters and ends in #digits. */
    public static boolean isValidCode(@Nullable String raw) {
        return normalizeCode(raw) != null;
    }

    @NonNull
    public static String uidForCode(@NonNull String friendCode) {
        String normalized = friendCode.trim().toLowerCase(Locale.ROOT);
        byte[] bytes = normalized.getBytes(StandardCharsets.UTF_8);
        return Base64.encodeToString(bytes,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    public static synchronized FirebaseDatabase db() {
        if (sDatabase == null) {
            sDatabase = FirebaseDatabase.getInstance(DB_URL);
            // This RTDB is used by both :launcher and :game. Firebase's disk
            // persistence cache is single-process; keep it disabled to avoid lock failures.

        }
        return sDatabase;
    }

    // ───────────────────────── models ─────────────────────────

    public static final class User {
        public String uid = "";
        public String username = "";
        public String tag = "";
        public String friendCode = "";
        public String displayName = "";
        public long createdAt = 0L;
        public long lastSeenAt = 0L;

        public String nameWithTag() {
            if (!TextUtils.isEmpty(displayName)) return displayName;
            if (!TextUtils.isEmpty(username)) return username + tag;
            return friendCode;
        }
    }

    public static final class FriendEntry {
        public String uid = "";
        public String username = "";
        public String tag = "";
        public String friendCode = "";
        public String server = "";
        public String note = "";
        public boolean favorite = false;
        public long addedAt = 0L;

        /** Live presence mirrored from {@code status/{uid}}. */
        public String status = "offline";
        public String mcVersion = "";
        public String serverIp = "";

        /** Profiles v2 public fields mirrored from users/{uid}/profile. */
        public String bio = "";
        public String favoritePvpMode = "";
        public String equippedTheme = "";
        public String pinnedBadges = "";

        public String displayName() {
            if (!TextUtils.isEmpty(friendCode)) return friendCode;
            return username + tag;
        }
    }

    public static final class InboxItem {
        public String id = "";
        public String type = "notification";
        public String title = "";
        public String body = "";
        public String fromUid = "";
        public String fromUsername = "";
        public String fromTag = "";
        public String fromCode = "";
        public String fromDisplayName = "";
        public String status = "";
        public boolean read = false;
        public long createdAt = 0L;

        public boolean isFriendRequest() {
            return "friend_request".equals(type) || "pending".equalsIgnoreCase(status);
        }

        public String senderName() {
            if (!TextUtils.isEmpty(fromDisplayName)) return fromDisplayName;
            if (!TextUtils.isEmpty(fromCode)) return fromCode;
            return fromUsername + fromTag;
        }
    }

    public interface SimpleCallback {
        void onSuccess();
        void onError(@NonNull String message);
    }

    public static final class UserProfileV2 {
        public String uid = "";
        public String bio = "";
        public String favoritePvpMode = "";
        public String equippedTheme = "";
        public String pinnedBadges = "";

        public java.util.List<String> pinnedList() {
            return parsePinnedBadges(pinnedBadges);
        }
    }

    public interface ProfileV2Callback {
        void onProfile(@NonNull UserProfileV2 profile);
        void onError(@NonNull String message);
    }

    public interface UserCallback {
        void onResult(@Nullable User user);
        void onError(@NonNull String message);
    }

    public interface UnreadCallback {
        void onUnread(int count);
    }

    // ───────────────────────── account ─────────────────────────

    /** Ensures the current player exists under {@code /users}. */
    public static void registerSelf(@Nullable Context ctx, @NonNull Identity identity,
                                    @Nullable SimpleCallback callback) {
        final DatabaseReference ref = db().getReference("users").child(identity.uid);
        ref.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Map<String, Object> values = new HashMap<>();
                values.put("uid", identity.uid);
                values.put("username", identity.username);
                values.put("tag", identity.tag);
                values.put("friendCode", identity.friendCode);
                values.put("displayName", identity.displayName());
                values.put("lastSeenAt", ServerValue.TIMESTAMP);
                if (!snapshot.exists()) {
                    values.put("createdAt", ServerValue.TIMESTAMP);
                    ref.setValue(values, (error, ref1) -> {
                        if (callback == null) return;
                        if (error == null) callback.onSuccess();
                        else callback.onError(readable(error.getMessage()));
                    });
                } else {
                    ref.updateChildren(values, (error, ref1) -> {
                        if (callback == null) return;
                        if (error == null) callback.onSuccess();
                        else callback.onError(readable(error.getMessage()));
                    });
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                if (callback != null) callback.onError(readable(error.getMessage()));
            }
        });
    }

    /** Looks up a friend code. A missing account produces {@code onResult(null)}. */
    public static void lookupUser(@Nullable String rawCode, @NonNull UserCallback callback) {
        String code = normalizeCode(rawCode);
        if (code == null) {
            callback.onResult(null);
            return;
        }
        final String expected = code.toLowerCase(Locale.ROOT);
        db().getReference("users").child(uidForCode(code))
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        User user = userFromSnapshot(snapshot);
                        if (user == null || !user.friendCode.toLowerCase(Locale.ROOT).equals(expected)) {
                            callback.onResult(null);
                        } else {
                            callback.onResult(user);
                        }
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        callback.onError(readable(error.getMessage()));
                    }
                });
    }

    @Nullable
    private static User userFromSnapshot(@NonNull DataSnapshot snapshot) {
        if (!snapshot.exists() || snapshot.getValue() == null) return null;
        User user = new User();
        user.uid = string(snapshot, "uid");
        user.username = string(snapshot, "username");
        user.tag = string(snapshot, "tag");
        user.friendCode = string(snapshot, "friendCode");
        user.displayName = string(snapshot, "displayName");
        user.createdAt = number(snapshot, "createdAt");
        user.lastSeenAt = number(snapshot, "lastSeenAt");
        if (TextUtils.isEmpty(user.uid)) user.uid = snapshot.getKey() == null ? "" : snapshot.getKey();
        if (TextUtils.isEmpty(user.friendCode)) user.friendCode = user.username + user.tag;
        if (TextUtils.isEmpty(user.friendCode)) return null;
        return user;
    }

    // ───────────────────────── requests ─────────────────────────

    public static void sendFriendRequest(@NonNull Identity self, @NonNull User target,
                                         @NonNull SimpleCallback callback) {
        if (self.uid.equals(target.uid)) {
            callback.onError("That is your own friend code.");
            return;
        }
        db().getReference("friends").child(self.uid).child(target.uid)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        if (snapshot.exists()) {
                            callback.onError(target.nameWithTag() + " is already in your friends list.");
                            return;
                        }
                        db().getReference("friendRequests").child(target.uid).child(self.uid)
                                .addListenerForSingleValueEvent(new ValueEventListener() {
                                    @Override
                                    public void onDataChange(@NonNull DataSnapshot old) {
                                        if (old.exists()
                                                && "pending".equalsIgnoreCase(string(old, "status"))) {
                                            callback.onError("A friend request to "
                                                    + target.nameWithTag() + " is already pending.");
                                            return;
                                        }
                                        writeRequest(self, target, callback);
                                    }

                                    @Override
                                    public void onCancelled(@NonNull DatabaseError error) {
                                        callback.onError(readable(error.getMessage()));
                                    }
                                });
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        callback.onError(readable(error.getMessage()));
                    }
                });
    }

    private static void writeRequest(@NonNull Identity self, @NonNull User target,
                                     @NonNull SimpleCallback callback) {
        long now = System.currentTimeMillis();
        Map<String, Object> request = new HashMap<>();
        request.put("fromUid", self.uid);
        request.put("fromUsername", self.username);
        request.put("fromTag", self.tag);
        request.put("fromCode", self.friendCode);
        request.put("fromDisplayName", self.displayName());
        request.put("toUid", target.uid);
        request.put("toUsername", target.username);
        request.put("toTag", target.tag);
        request.put("toCode", target.friendCode);
        request.put("toDisplayName", target.nameWithTag());
        request.put("status", "pending");
        request.put("createdAt", ServerValue.TIMESTAMP);
        request.put("createdAtLocal", now);

        Map<String, Object> inbox = new HashMap<>();
        inbox.put("type", "friend_request");
        inbox.put("requestId", self.uid);
        inbox.put("fromUid", self.uid);
        inbox.put("fromCode", self.friendCode);
        inbox.put("fromDisplayName", self.displayName());
        inbox.put("title", "Friend request");
        inbox.put("body", self.displayName() + " wants to be your friend.");
        inbox.put("read", false);
        inbox.put("createdAt", ServerValue.TIMESTAMP);
        inbox.put("createdAtLocal", now);

        Map<String, Object> updates = new HashMap<>();
        updates.put("friendRequests/" + target.uid + "/" + self.uid, request);
        updates.put("outgoingRequests/" + self.uid + "/" + target.uid, request);
        updates.put("inbox/" + target.uid + "/" + self.uid, inbox);
        db().getReference().updateChildren(updates, (error, ref) -> {
            if (error == null) callback.onSuccess();
            else callback.onError(readable(error.getMessage()));
        });
    }

    public static void acceptFriendRequest(@NonNull Identity self, @NonNull InboxItem item,
                                           @NonNull SimpleCallback callback) {
        if (!item.isFriendRequest() || TextUtils.isEmpty(item.fromUid)) {
            callback.onError("This inbox item is not a friend request.");
            return;
        }
        String fromUid = item.fromUid;
        long now = System.currentTimeMillis();

        Map<String, Object> selfEntry = friendEntry(fromUid, item.fromUsername, item.fromTag,
                item.fromCode, item.senderName(), now);
        Map<String, Object> otherEntry = friendEntry(self.uid, self.username, self.tag,
                self.friendCode, self.displayName(), now);

        Map<String, Object> updates = new HashMap<>();
        updates.put("friendRequests/" + self.uid + "/" + fromUid + "/status", "accepted");
        updates.put("friendRequests/" + self.uid + "/" + fromUid + "/resolvedAt", ServerValue.TIMESTAMP);
        updates.put("outgoingRequests/" + fromUid + "/" + self.uid + "/status", "accepted");
        updates.put("outgoingRequests/" + fromUid + "/" + self.uid + "/resolvedAt", ServerValue.TIMESTAMP);
        updates.put("friends/" + self.uid + "/" + fromUid, selfEntry);
        updates.put("friends/" + fromUid + "/" + self.uid, otherEntry);
        updates.put("inbox/" + self.uid + "/" + fromUid + "/read", true);

        String acceptedKey = "accepted_" + self.uid;
        Map<String, Object> note = new HashMap<>();
        note.put("type", "friend_accepted");
        note.put("fromUid", self.uid);
        note.put("fromCode", self.friendCode);
        note.put("fromDisplayName", self.displayName());
        note.put("title", "Friend request accepted");
        note.put("body", self.displayName() + " accepted your friend request.");
        note.put("read", false);
        note.put("createdAt", ServerValue.TIMESTAMP);
        note.put("createdAtLocal", now);
        updates.put("inbox/" + fromUid + "/" + acceptedKey, note);

        db().getReference().updateChildren(updates, (error, ref) -> {
            if (error == null) callback.onSuccess();
            else callback.onError(readable(error.getMessage()));
        });
    }

    public static void declineFriendRequest(@NonNull Identity self, @NonNull InboxItem item,
                                            @NonNull SimpleCallback callback) {
        if (!item.isFriendRequest() || TextUtils.isEmpty(item.fromUid)) {
            callback.onError("This inbox item is not a friend request.");
            return;
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("friendRequests/" + self.uid + "/" + item.fromUid + "/status", "declined");
        updates.put("friendRequests/" + self.uid + "/" + item.fromUid + "/resolvedAt",
                ServerValue.TIMESTAMP);
        updates.put("outgoingRequests/" + item.fromUid + "/" + self.uid + "/status", "declined");
        updates.put("outgoingRequests/" + item.fromUid + "/" + self.uid + "/resolvedAt",
                ServerValue.TIMESTAMP);
        updates.put("inbox/" + self.uid + "/" + item.fromUid + "/read", true);
        db().getReference().updateChildren(updates, (error, ref) -> {
            if (error == null) callback.onSuccess();
            else callback.onError(readable(error.getMessage()));
        });
    }

    public static void markInboxRead(@NonNull Identity self, @NonNull List<InboxItem> items,
                                     @Nullable SimpleCallback callback) {
        Map<String, Object> updates = new HashMap<>();
        for (InboxItem item : items) {
            if (item == null || item.read || TextUtils.isEmpty(item.id)) continue;
            String base = "inbox/" + self.uid + "/" + item.id;
            updates.put(base + "/read", true);
            if (item.isFriendRequest()) {
                updates.put(base + "/type", "friend_request");
                updates.put(base + "/fromUid", item.fromUid);
                updates.put(base + "/fromCode", item.fromCode);
                updates.put(base + "/fromDisplayName", item.senderName());
            }
        }
        if (updates.isEmpty()) {
            if (callback != null) callback.onSuccess();
            return;
        }
        db().getReference().updateChildren(updates, (error, ref) -> {
            if (callback == null) return;
            if (error == null) callback.onSuccess();
            else callback.onError(readable(error.getMessage()));
        });
    }

    // ───────────────────────── roster ─────────────────────────

    public static void removeFriend(@NonNull Identity self, @NonNull String friendUid,
                                    @Nullable SimpleCallback callback) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("friends/" + self.uid + "/" + friendUid, null);
        updates.put("friends/" + friendUid + "/" + self.uid, null);
        db().getReference().updateChildren(updates, (error, ref) -> {
            if (callback == null) return;
            if (error == null) callback.onSuccess();
            else callback.onError(readable(error.getMessage()));
        });
    }

    /**
     * Updates only the supplied fields. Pass {@code null} to leave a field alone.
     */
    public static void updateFriendMeta(@NonNull Identity self, @NonNull String friendUid,
                                        @Nullable String server, @Nullable String note,
                                        @Nullable Boolean favorite,
                                        @Nullable SimpleCallback callback) {
        Map<String, Object> values = new HashMap<>();
        if (server != null) values.put("server", server.trim());
        if (note != null) values.put("note", note.trim());
        if (favorite != null) values.put("favorite", favorite);
        if (values.isEmpty()) {
            if (callback != null) callback.onSuccess();
            return;
        }
        db().getReference("friends").child(self.uid).child(friendUid)
                .updateChildren(values, (error, ref) -> {
                    if (callback == null) return;
                    if (error == null) callback.onSuccess();
                    else callback.onError(readable(error.getMessage()));
                });
    }

    private static Map<String, Object> friendEntry(String uid, String username, String tag,
                                                   String friendCode, String displayName,
                                                   long addedAt) {
        Map<String, Object> entry = new HashMap<>();
        entry.put("uid", uid);
        entry.put("username", username == null ? "" : username);
        entry.put("tag", tag == null ? "" : tag);
        entry.put("friendCode", friendCode == null ? "" : friendCode);
        entry.put("displayName", displayName == null ? "" : displayName);
        entry.put("server", "");
        entry.put("note", "");
        entry.put("favorite", false);
        entry.put("addedAt", addedAt);
        return entry;
    }

    // ───────────────────────── live session ─────────────────────────

    public interface SessionListener {
        void onFriends(@NonNull List<FriendEntry> friends);
        void onInbox(@NonNull List<InboxItem> items, int unreadCount);
        void onSyncError(@NonNull String message);
    }

    /**
     * Three realtime listeners (roster, requests, inbox). Call {@link #stop()}
     * from {@code onDestroyView}.
     */
    public static final class Session {
        private final Identity identity;
        private final SessionListener listener;

        private DatabaseReference friendsRef;
        private DatabaseReference requestsRef;
        private DatabaseReference inboxRef;
        private DatabaseReference statusRef;
        private DatabaseReference usersRef;
        private ValueEventListener friendsListener;
        private ValueEventListener requestsListener;
        private ValueEventListener inboxListener;
        private ValueEventListener statusListener;
        private ValueEventListener usersListener;

        private final List<FriendEntry> friends = new ArrayList<>();
        private final Map<String, InboxItem> requests = new LinkedHashMap<>();
        private final Map<String, InboxItem> notifications = new LinkedHashMap<>();

        private DataSnapshot friendsSnapshot;
        private DataSnapshot requestsSnapshot;
        private DataSnapshot inboxSnapshot;
        private DataSnapshot statusSnapshot;
        private DataSnapshot usersSnapshot;

        private boolean started = false;
        private boolean errorReported = false;

        public Session(@NonNull Context ctx, @NonNull SessionListener listener) {
            this.identity = resolveIdentity(ctx);
            this.listener = listener;
            registerSelf(ctx, identity, null);
        }

        @NonNull
        public Identity getIdentity() {
            return identity;
        }

        public void start() {
            if (started) return;
            started = true;
            DatabaseReference root = db().getReference();
            friendsRef = root.child("friends").child(identity.uid);
            requestsRef = root.child("friendRequests").child(identity.uid);
            inboxRef = root.child("inbox").child(identity.uid);
            statusRef = root.child("status");
            usersRef = root.child("users");

            friendsListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    friendsSnapshot = snapshot;
                    publishFriends();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    report(error);
                }
            };
            requestsListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    requestsSnapshot = snapshot;
                    publishInbox();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    report(error);
                }
            };
            inboxListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    inboxSnapshot = snapshot;
                    publishInbox();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    report(error);
                }
            };
            statusListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    statusSnapshot = snapshot;
                    publishFriends();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    report(error);
                }
            };
            usersListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    usersSnapshot = snapshot;
                    publishFriends();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    report(error);
                }
            };
            friendsRef.addValueEventListener(friendsListener);
            requestsRef.addValueEventListener(requestsListener);
            inboxRef.addValueEventListener(inboxListener);
            statusRef.addValueEventListener(statusListener);
            usersRef.addValueEventListener(usersListener);
        }

        public void stop() {
            if (!started) return;
            started = false;
            if (friendsRef != null && friendsListener != null) {
                friendsRef.removeEventListener(friendsListener);
            }
            if (requestsRef != null && requestsListener != null) {
                requestsRef.removeEventListener(requestsListener);
            }
            if (inboxRef != null && inboxListener != null) {
                inboxRef.removeEventListener(inboxListener);
            }
            if (statusRef != null && statusListener != null) {
                statusRef.removeEventListener(statusListener);
            }
            if (usersRef != null && usersListener != null) {
                usersRef.removeEventListener(usersListener);
            }
            friendsListener = null;
            requestsListener = null;
            inboxListener = null;
            statusListener = null;
            usersListener = null;
        }

        private void publishFriends() {
            friends.clear();
            if (friendsSnapshot != null) {
                for (DataSnapshot child : friendsSnapshot.getChildren()) {
                    FriendEntry entry = friendFromSnapshot(child);
                    if (entry == null) continue;
                    applyPresence(entry, statusSnapshot == null
                            ? null : statusSnapshot.child(entry.uid));
                    applyPublicProfile(entry, usersSnapshot == null ? null
                            : usersSnapshot.child(entry.uid).child("profile"));
                    friends.add(entry);
                }
            }
            Collections.sort(friends, (a, b) -> {
                if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
                return a.displayName().compareToIgnoreCase(b.displayName());
            });
            listener.onFriends(new ArrayList<>(friends));
        }

        private void publishInbox() {
            requests.clear();
            notifications.clear();

            if (requestsSnapshot != null) {
                for (DataSnapshot child : requestsSnapshot.getChildren()) {
                    String status = string(child, "status");
                    if (!"pending".equalsIgnoreCase(status)) continue;
                    String fromUid = child.getKey();
                    if (TextUtils.isEmpty(fromUid)) fromUid = string(child, "fromUid");
                    if (TextUtils.isEmpty(fromUid)) continue;

                    InboxItem item = new InboxItem();
                    item.id = fromUid;
                    item.type = "friend_request";
                    item.status = status;
                    item.fromUid = fromUid;
                    item.fromUsername = string(child, "fromUsername");
                    item.fromTag = string(child, "fromTag");
                    item.fromCode = string(child, "fromCode");
                    item.fromDisplayName = string(child, "fromDisplayName");
                    if (TextUtils.isEmpty(item.fromCode)) {
                        item.fromCode = item.fromUsername + item.fromTag;
                    }
                    if (TextUtils.isEmpty(item.fromDisplayName)) {
                        item.fromDisplayName = item.fromCode;
                    }
                    item.title = "Friend request";
                    item.body = item.senderName() + " wants to be your friend.";
                    item.createdAt = number(child, "createdAt");
                    if (item.createdAt <= 0L) item.createdAt = number(child, "createdAtLocal");
                    DataSnapshot readState = inboxSnapshot == null
                            ? null : inboxSnapshot.child(fromUid);
                    item.read = readState != null && readState.exists()
                            && bool(readState, "read");
                    requests.put(item.id, item);
                }
            }

            if (inboxSnapshot != null) {
                for (DataSnapshot child : inboxSnapshot.getChildren()) {
                    String key = child.getKey();
                    if (TextUtils.isEmpty(key)) continue;
                    String type = string(child, "type");
                    if ("friend_request".equals(type) || requests.containsKey(key)) continue;

                    InboxItem item = new InboxItem();
                    item.id = key;
                    item.type = TextUtils.isEmpty(type) ? "notification" : type;
                    item.title = string(child, "title");
                    item.body = string(child, "body");
                    item.fromUid = string(child, "fromUid");
                    item.fromCode = string(child, "fromCode");
                    item.fromDisplayName = string(child, "fromDisplayName");
                    item.read = bool(child, "read");
                    item.createdAt = number(child, "createdAt");
                    if (item.createdAt <= 0L) item.createdAt = number(child, "createdAtLocal");
                    notifications.put(item.id, item);
                }
            }

            List<InboxItem> all = new ArrayList<>();
            all.addAll(requests.values());
            all.addAll(notifications.values());
            Collections.sort(all, (a, b) -> Long.compare(b.createdAt, a.createdAt));

            int unread = 0;
            for (InboxItem item : all) {
                if (!item.read) unread++;
            }
            listener.onInbox(all, unread);
        }

        private void report(@NonNull DatabaseError error) {
            if (errorReported) return;
            errorReported = true;
            listener.onSyncError(readable(error.getMessage()));
        }
    }

    // ───────────────────────── home badge ─────────────────────────

    /**
     * Lightweight unread watcher for the home screen red dot. It only listens to
     * {@code friendRequests} and {@code inbox}; no roster download is performed.
     */
    public static final class UnreadWatcher {
        private final Identity identity;
        private final UnreadCallback callback;

        private DatabaseReference requestsRef;
        private DatabaseReference inboxRef;
        private ValueEventListener requestsListener;
        private ValueEventListener inboxListener;

        private DataSnapshot requestsSnapshot;
        private DataSnapshot inboxSnapshot;
        private boolean requestsLoaded = false;
        private boolean inboxLoaded = false;
        private boolean started = false;

        private UnreadWatcher(@NonNull Identity identity, @NonNull UnreadCallback callback) {
            this.identity = identity;
            this.callback = callback;
        }

        public void start() {
            if (started) return;
            started = true;
            DatabaseReference root = db().getReference();
            requestsRef = root.child("friendRequests").child(identity.uid);
            inboxRef = root.child("inbox").child(identity.uid);

            requestsListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    requestsSnapshot = snapshot;
                    requestsLoaded = true;
                    publish();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) { }
            };
            inboxListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    inboxSnapshot = snapshot;
                    inboxLoaded = true;
                    publish();
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) { }
            };
            requestsRef.addValueEventListener(requestsListener);
            inboxRef.addValueEventListener(inboxListener);
        }

        public void stop() {
            if (!started) return;
            started = false;
            if (requestsRef != null && requestsListener != null) {
                requestsRef.removeEventListener(requestsListener);
            }
            if (inboxRef != null && inboxListener != null) {
                inboxRef.removeEventListener(inboxListener);
            }
            requestsListener = null;
            inboxListener = null;
        }

        private void publish() {
            if (!requestsLoaded || !inboxLoaded) return;
            int unread = 0;
            if (requestsSnapshot != null) {
                for (DataSnapshot child : requestsSnapshot.getChildren()) {
                    if (!"pending".equalsIgnoreCase(string(child, "status"))) continue;
                    String fromUid = child.getKey();
                    if (TextUtils.isEmpty(fromUid)) continue;
                    DataSnapshot readState = inboxSnapshot == null
                            ? null : inboxSnapshot.child(fromUid);
                    boolean read = readState != null && readState.exists()
                            && bool(readState, "read");
                    if (!read) unread++;
                }
            }
            if (inboxSnapshot != null) {
                for (DataSnapshot child : inboxSnapshot.getChildren()) {
                    String type = string(child, "type");
                    String key = child.getKey();
                    if ("friend_request".equals(type)) continue;
                    if (requestsSnapshot != null && key != null
                            && requestsSnapshot.hasChild(key)) continue;
                    if (!bool(child, "read")) unread++;
                }
            }
            callback.onUnread(unread);
        }
    }

    @NonNull
    public static UnreadWatcher watchUnread(@NonNull Context ctx,
                                            @NonNull UnreadCallback callback) {
        UnreadWatcher watcher = new UnreadWatcher(resolveIdentity(ctx), callback);
        watcher.start();
        return watcher;
    }

    // ───────────────────────── helpers ─────────────────────────

    /** Copies public Profiles v2 fields from users/{uid}/profile onto a friend row. */
    private static void applyPublicProfile(@NonNull FriendEntry entry, @Nullable DataSnapshot profile) {
        if (profile == null || !profile.exists()) {
            entry.bio = "";
            entry.favoritePvpMode = "";
            entry.equippedTheme = "";
            entry.pinnedBadges = "";
            return;
        }
        entry.bio = string(profile, "bio");
        entry.favoritePvpMode = string(profile, "favorite_pvp_mode");
        entry.equippedTheme = string(profile, "equipped_theme");
        entry.pinnedBadges = string(profile, "pinned_badges");
    }

    @NonNull
    public static List<String> parsePinnedBadges(@Nullable String raw) {
        List<String> out = new ArrayList<>();
        if (TextUtils.isEmpty(raw)) return out;
        for (String part : raw.split(",")) {
            String id = FirebaseRoleManager.normalizeBadgeId(part.trim());
            if (TextUtils.isEmpty(id) || out.contains(id)) continue;
            out.add(id);
            if (out.size() >= 3) break;
        }
        return out;
    }

    /** Reads the public Profiles v2 card for any uid. */
    public static void readUserProfile(@NonNull String uid, @NonNull ProfileV2Callback callback) {
        try {
            db().getReference().child("users").child(uid).child("profile")
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                            UserProfileV2 p = new UserProfileV2();
                            p.uid = uid;
                            p.bio = string(snapshot, "bio");
                            p.favoritePvpMode = string(snapshot, "favorite_pvp_mode");
                            p.equippedTheme = string(snapshot, "equipped_theme");
                            p.pinnedBadges = string(snapshot, "pinned_badges");
                            callback.onProfile(p);
                        }

                        @Override public void onCancelled(@NonNull DatabaseError error) {
                            String msg = error.getMessage();
                            callback.onError(TextUtils.isEmpty(msg) ? "Profile unavailable" : msg);
                        }
                    });
        } catch (Throwable t) {
            callback.onError(t.getMessage() == null ? "Profile unavailable" : t.getMessage());
        }
    }

    /** Saves Profiles v2 fields without touching the wallet/color fields in profile. */
    public static void updateUserProfile(@NonNull Identity identity,
                                         @NonNull String bio,
                                         @NonNull String favoritePvpMode,
                                         @NonNull String equippedTheme,
                                         @NonNull List<String> pinnedBadges,
                                         @Nullable SimpleCallback callback) {
        String safeBio = bio.trim();
        if (safeBio.length() > 140) safeBio = safeBio.substring(0, 140);
        StringBuilder pinned = new StringBuilder();
        int count = 0;
        for (String raw : pinnedBadges) {
            String id = FirebaseRoleManager.normalizeBadgeId(raw);
            if (TextUtils.isEmpty(id)) continue;
            if (count > 0) pinned.append(',');
            pinned.append(id);
            if (++count >= 3) break;
        }
        Map<String, Object> values = new HashMap<>();
        values.put("bio", safeBio);
        values.put("favorite_pvp_mode", favoritePvpMode.trim());
        values.put("equipped_theme", equippedTheme.trim());
        values.put("pinned_badges", pinned.toString());
        values.put("profile_v2_updated_at", ServerValue.TIMESTAMP);
        try {
            db().getReference().child("users").child(identity.uid).child("profile")
                    .updateChildren(values, (error, ref) -> {
                        if (callback == null) return;
                        if (error == null) callback.onSuccess();
                        else {
                            String msg = error.getMessage();
                            callback.onError(TextUtils.isEmpty(msg) ? "Could not save profile" : msg);
                        }
                    });
        } catch (Throwable t) {
            if (callback != null) {
                callback.onError(t.getMessage() == null ? "Could not save profile" : t.getMessage());
            }
        }
    }

    /** Copies status/{uid} fields onto a friend row; absent data means offline. */
    private static void applyPresence(@NonNull FriendEntry entry, @Nullable DataSnapshot status) {
        if (status == null || !status.exists()) {
            entry.status = "offline";
            entry.mcVersion = "";
            entry.serverIp = "";
            return;
        }
        entry.status = string(status, "status");
        if (TextUtils.isEmpty(entry.status)) entry.status = "offline";
        entry.mcVersion = string(status, "mcVersion");
        entry.serverIp = string(status, "serverIp");
    }

    @Nullable
    private static FriendEntry friendFromSnapshot(@NonNull DataSnapshot snapshot) {
        if (!snapshot.exists()) return null;
        FriendEntry entry = new FriendEntry();
        entry.uid = snapshot.getKey() == null ? "" : snapshot.getKey();
        entry.username = string(snapshot, "username");
        entry.tag = string(snapshot, "tag");
        entry.friendCode = string(snapshot, "friendCode");
        entry.server = string(snapshot, "server");
        entry.note = string(snapshot, "note");
        entry.favorite = bool(snapshot, "favorite");
        entry.addedAt = number(snapshot, "addedAt");
        if (TextUtils.isEmpty(entry.friendCode)) entry.friendCode = entry.username + entry.tag;
        if (TextUtils.isEmpty(entry.username)) {
            String code = entry.friendCode;
            int hash = code.indexOf('#');
            if (hash > 0) {
                entry.username = code.substring(0, hash);
                entry.tag = code.substring(hash);
            }
        }
        return entry;
    }

    private static String string(@NonNull DataSnapshot snapshot, @NonNull String key) {
        Object value = snapshot.child(key).getValue();
        return value == null ? "" : String.valueOf(value);
    }

    private static long number(@NonNull DataSnapshot snapshot, @NonNull String key) {
        Object value = snapshot.child(key).getValue();
        if (value instanceof Number) return ((Number) value).longValue();
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (Throwable ignored) { }
        }
        return 0L;
    }

    private static boolean bool(@NonNull DataSnapshot snapshot, @NonNull String key) {
        Object value = snapshot.child(key).getValue();
        if (value instanceof Boolean) return (Boolean) value;
        return value != null && "true".equalsIgnoreCase(String.valueOf(value));
    }

    @NonNull
    private static String readable(@Nullable String raw) {
        if (TextUtils.isEmpty(raw)) return "Firebase request failed.";
        if (raw.toLowerCase(Locale.ROOT).contains("permission denied")) {
            return "Firebase permission denied. Check the Realtime Database rules.";
        }
        Log.w(TAG, raw);
        return raw;
    }
}
