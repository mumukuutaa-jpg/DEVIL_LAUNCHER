package net.kdt.pojavlaunch.remote;

import android.text.TextUtils;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.Query;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.MutableData;
import com.google.firebase.database.Transaction;
import com.google.firebase.database.ValueEventListener;

import net.kdt.pojavlaunch.remote.FirebaseSocialManager.FriendEntry;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager.Identity;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager.SimpleCallback;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * DEVIL LAUNCHER PRO — Firebase Realtime Database chat layer.
 *
 * <p>Rides on the same RTDB instance as the friends roster, so accepted
 * friends can talk instantly without any extra backend. Schema:</p>
 *
 * <pre>
 * chats/{chatId}/meta                    title, type, lastMessage, lastAt
 * chats/{chatId}/meta/members/{uid}      roster snapshot + display names
 * chats/{chatId}/messages/{pushId}       senderUid, senderName, text, createdAt
 * userChats/{uid}/{chatId} = true        index used to list a player's chats
 * </pre>
 *
 * <p>Direct chats use a deterministic id derived from both uids, so the same
 * pair of players always lands in the same conversation. Groups use a push id
 * and carry a human readable {@code title}.</p>
 */
public final class FirebaseChatManager {

    public static final String DB_URL = FirebaseSocialManager.DB_URL;

    private static final String NODE_CHATS = "chats";
    private static final String NODE_USER_CHATS = "userChats";
    private static final String NODE_INBOX = "inbox";

    public static final String TYPE_DIRECT = "direct";
    public static final String TYPE_GROUP = "group";

    /** Newest messages kept live per conversation. */
    private static final int MAX_LIVE_MESSAGES = 120;
    private static final int MAX_MESSAGE_LENGTH = 2000;

    private static FirebaseDatabase sDatabase;

    private FirebaseChatManager() { }

    private static synchronized FirebaseDatabase db() {
        if (sDatabase == null) {
            sDatabase = FirebaseDatabase.getInstance(DB_URL);
            // This RTDB is used by both :launcher and :game. Firebase's disk
            // persistence cache is single-process; keep it disabled to avoid lock failures.

        }
        return sDatabase;
    }

    // ───────────────────────── models ─────────────────────────

    public static final class Member {
        public String uid = "";
        public String username = "";
        public String tag = "";
        public String displayName = "";

        public String label() {
            if (!TextUtils.isEmpty(displayName)) return displayName;
            if (!TextUtils.isEmpty(username)) return username + tag;
            return uid;
        }
    }

    public static final class ChatSummary {
        public String id = "";
        public String type = TYPE_DIRECT;
        public String title = "";
        public String createdBy = "";
        public String lastMessage = "";
        public String lastSenderName = "";
        public String lastSenderUid = "";
        public long createdAt = 0L;
        public long lastAt = 0L;
        public final List<Member> members = new ArrayList<>();

        public boolean isGroup() {
            return TYPE_GROUP.equals(type);
        }

        /** Direct chats show the other player; groups show their stored name. */
        public String titleFor(@Nullable String selfUid) {
            if (isGroup()) {
                return TextUtils.isEmpty(title) ? "Group chat" : title;
            }
            Member other = otherMember(selfUid);
            if (other != null) return other.label();
            return TextUtils.isEmpty(title) ? "Direct chat" : title;
        }

        public String subtitleFor(@Nullable String selfUid) {
            if (TextUtils.isEmpty(lastMessage)) {
                return isGroup()
                        ? (members.size() + (members.size() == 1 ? " member" : " members"))
                        : "No messages yet — say hi!";
            }
            if (isGroup()) {
                String sender = TextUtils.isEmpty(lastSenderName) ? "Member" : lastSenderName;
                return sender + ": " + lastMessage;
            }
            return (selfUid != null && selfUid.equals(lastSenderUid) ? "You: " : "") + lastMessage;
        }

        @Nullable
        public Member otherMember(@Nullable String selfUid) {
            if (isGroup()) return null;
            for (Member member : members) {
                if (selfUid == null || !selfUid.equals(member.uid)) return member;
            }
            return null;
        }

        public long sortKey() {
            return lastAt > 0L ? lastAt : createdAt;
        }
    }

    public static final class Message {
        public String id = "";
        public String senderUid = "";
        public String senderName = "";
        public String text = "";
        public long createdAt = 0L;

        public boolean isMine(@Nullable String selfUid) {
            return selfUid != null && selfUid.equals(senderUid);
        }
    }

    public interface ChatListListener {
        void onChats(@NonNull List<ChatSummary> chats);
        void onError(@NonNull String message);
    }

    public interface ThreadListener {
        void onMeta(@NonNull ChatSummary chat);
        void onMessages(@NonNull List<Message> messages);
        void onError(@NonNull String message);
    }

    public interface ChatReadyCallback {
        void onReady(@NonNull String chatId, @NonNull String title);
        void onError(@NonNull String message);
    }

    // ───────────────────────── ids ─────────────────────────

    /** Deterministic conversation id for a pair of players. */
    @NonNull
    public static String directChatId(@NonNull String uidA, @NonNull String uidB) {
        return uidA.compareTo(uidB) <= 0 ? uidA + "_" + uidB : uidB + "_" + uidA;
    }

    /** Existing conversations keep their original id; never silently orphan history. */
    @NonNull
    public static String legacyDirectChatId(@NonNull String uidA, @NonNull String uidB) {
        String first = uidA.compareTo(uidB) <= 0 ? uidA : uidB;
        String second = uidA.compareTo(uidB) <= 0 ? uidB : uidA;
        byte[] raw = (first + "|" + second).getBytes(StandardCharsets.UTF_8);
        String encoded = Base64.encodeToString(raw,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return "d-" + encoded;
    }

    // ───────────────────────── direct chats ─────────────────────────

    /**
     * Opens the existing DM with an accepted friend, or creates it on first use.
     * The chat is only created between players already present in the caller's
     * Firebase friend roster.
     */
    public static void openOrCreateDirect(@NonNull Identity self, @NonNull FriendEntry friend,
                                          @NonNull ChatReadyCallback callback) {
        if (TextUtils.isEmpty(friend.uid)) {
            callback.onError("That friend is missing a Firebase id.");
            return;
        }
        if (self.uid.equals(friend.uid)) {
            callback.onError("You cannot start a direct chat with yourself.");
            return;
        }
        // Probe the old id first. On failure, do not create a second thread.
        final String legacyId = legacyDirectChatId(self.uid, friend.uid);
        db().getReference(NODE_CHATS).child(legacyId).child("meta")
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                        openOrCreateDirectAt(self, friend,
                                snapshot.exists() ? legacyId : directChatId(self.uid, friend.uid), callback);
                    }
                    @Override public void onCancelled(@NonNull DatabaseError error) {
                        callback.onError(readable(error.getMessage()));
                    }
                });
    }

    private static void openOrCreateDirectAt(@NonNull Identity self, @NonNull FriendEntry friend,
                                              @NonNull String chatId, @NonNull ChatReadyCallback callback) {
        final DatabaseReference metaRef = db().getReference(NODE_CHATS).child(chatId).child("meta");
        final String title = friend.displayName();
        Map<String, Object> initial = new HashMap<>();
        initial.put("id", chatId);
        initial.put("type", TYPE_DIRECT);
        initial.put("title", "");
        initial.put("createdBy", self.uid);
        initial.put("createdAt", ServerValue.TIMESTAMP);
        initial.put("lastMessage", "");
        initial.put("lastSenderName", "");
        initial.put("lastSenderUid", "");
        initial.put("lastAt", 0L);
        Map<String, Object> members = new HashMap<>();
        members.put(self.uid, memberMap(self.uid, self.username, self.tag, self.displayName()));
        members.put(friend.uid, memberMap(friend.uid, friend.username, friend.tag, friend.displayName()));
        initial.put("members", members);

        // Both friends can open the same DM concurrently. A transaction avoids
        // clobbering its metadata (and last-message fields) after it is created.
        metaRef.runTransaction(new Transaction.Handler() {
            @NonNull @Override
            public Transaction.Result doTransaction(@NonNull MutableData data) {
                if (data.getValue() == null) data.setValue(initial);
                return Transaction.success(data);
            }

            @Override
            public void onComplete(@Nullable DatabaseError error, boolean committed,
                                   @Nullable DataSnapshot snapshot) {
                if (error != null || !committed || snapshot == null || !snapshot.exists()) {
                    callback.onError(error == null ? "Could not open the chat." : readable(error.getMessage()));
                    return;
                }
                if (!TYPE_DIRECT.equals(string(snapshot, "type", ""))
                        || !snapshot.child("members").child(self.uid).exists()
                        || !snapshot.child("members").child(friend.uid).exists()) {
                    callback.onError("This chat has invalid membership.");
                    return;
                }
                // Repair indexes on every open, even after an interrupted first attempt.
                Map<String, Object> indexes = new HashMap<>();
                indexes.put(NODE_USER_CHATS + "/" + self.uid + "/" + chatId, true);
                indexes.put(NODE_USER_CHATS + "/" + friend.uid + "/" + chatId, true);
                db().getReference().updateChildren(indexes, (indexError, ref) -> {
                    if (indexError == null) callback.onReady(chatId, title);
                    else callback.onError(readable(indexError.getMessage()));
                });
            }
        });
    }

    // ───────────────────────── group chats ─────────────────────────

    /** Creates a named group chat with the caller plus the selected friends. */
    public static void createGroup(@NonNull Identity self, @Nullable String name,
                                   @NonNull List<FriendEntry> friends,
                                   @NonNull ChatReadyCallback callback) {
        final String title = name == null ? "" : name.trim();
        if (title.length() < 2) {
            callback.onError("Give the group a name (at least 2 characters).");
            return;
        }
        if (title.length() > 60) {
            callback.onError("Group names can be at most 60 characters.");
            return;
        }
        boolean hasOtherMember = false;
        for (FriendEntry friend : friends) {
            if (friend != null && !TextUtils.isEmpty(friend.uid) && !friend.uid.equals(self.uid)) {
                hasOtherMember = true;
                break;
            }
        }
        if (!hasOtherMember) {
            callback.onError("Pick at least one friend for the group.");
            return;
        }
        String chatId = db().getReference(NODE_CHATS).push().getKey();
        if (TextUtils.isEmpty(chatId)) {
            callback.onError("Could not create the group right now.");
            return;
        }

        Map<String, Object> updates = new HashMap<>();
        Map<String, Object> meta = new HashMap<>();
        meta.put("id", chatId);
        meta.put("type", TYPE_GROUP);
        meta.put("title", title);
        meta.put("createdBy", self.uid);
        meta.put("createdAt", ServerValue.TIMESTAMP);
        meta.put("lastMessage", "");
        meta.put("lastSenderName", "");
        meta.put("lastSenderUid", "");
        meta.put("lastAt", 0L);

        Map<String, Object> members = new HashMap<>();
        members.put(self.uid, memberMap(self.uid, self.username, self.tag, self.displayName()));
        meta.put("members", members);

        updates.put(NODE_CHATS + "/" + chatId + "/meta", meta);
        updates.put(NODE_USER_CHATS + "/" + self.uid + "/" + chatId, true);

        for (FriendEntry friend : friends) {
            if (friend == null || TextUtils.isEmpty(friend.uid) || friend.uid.equals(self.uid)) {
                continue;
            }
            members.put(friend.uid, memberMap(friend.uid, friend.username, friend.tag,
                    friend.friendCode));
            updates.put(NODE_USER_CHATS + "/" + friend.uid + "/" + chatId, true);

            Map<String, Object> invite = new HashMap<>();
            invite.put("type", "group_invite");
            invite.put("fromUid", self.uid);
            invite.put("fromCode", self.displayName());
            invite.put("fromDisplayName", self.displayName());
            invite.put("title", "Added to " + title);
            invite.put("body", self.displayName() + " added you to the group chat “" + title + "”.");
            invite.put("read", false);
            invite.put("createdAt", ServerValue.TIMESTAMP);
            updates.put(NODE_INBOX + "/" + friend.uid + "/group_" + chatId, invite);
        }

        db().getReference().updateChildren(updates, (error, ref) -> {
            if (error == null) callback.onReady(chatId, title);
            else callback.onError(readable(error.getMessage()));
        });
    }

    // ───────────────────────── messages ─────────────────────────

    public static void sendMessage(@NonNull Identity self, @NonNull String chatId,
                                   @Nullable String rawText, @NonNull SimpleCallback callback) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            callback.onError("Type a message first.");
            return;
        }
        if (text.length() > MAX_MESSAGE_LENGTH) {
            text = text.substring(0, MAX_MESSAGE_LENGTH);
        }
        DatabaseReference chatRef = db().getReference(NODE_CHATS).child(chatId);
        String key = chatRef.child("messages").push().getKey();
        if (TextUtils.isEmpty(key)) {
            callback.onError("Could not send that message.");
            return;
        }

        Map<String, Object> message = new HashMap<>();
        message.put("senderUid", self.uid);
        message.put("senderName", self.displayName());
        message.put("text", text);
        message.put("createdAt", ServerValue.TIMESTAMP);
        message.put("createdAtLocal", System.currentTimeMillis());

        Map<String, Object> updates = new HashMap<>();
        updates.put(NODE_CHATS + "/" + chatId + "/messages/" + key, message);
        updates.put(NODE_CHATS + "/" + chatId + "/meta/lastMessage", text);
        updates.put(NODE_CHATS + "/" + chatId + "/meta/lastSenderName", self.displayName());
        updates.put(NODE_CHATS + "/" + chatId + "/meta/lastSenderUid", self.uid);
        updates.put(NODE_CHATS + "/" + chatId + "/meta/lastAt", ServerValue.TIMESTAMP);

        db().getReference().updateChildren(updates, (error, ref) -> {
            if (error == null) callback.onSuccess();
            else callback.onError(readable(error.getMessage()));
        });
    }

    // ───────────────────────── live list ─────────────────────────

    /**
     * Live list of every conversation this player belongs to. One listener on
     * {@code userChats/{uid}} plus one lightweight listener on each chat meta.
     */
    public static final class ChatListSession {
        private final Identity identity;
        private final ChatListListener listener;

        private DatabaseReference userChatsRef;
        private ValueEventListener userChatsListener;
        private boolean started = false;

        private final Map<String, DatabaseReference> metaRefs = new HashMap<>();
        private final Map<String, ValueEventListener> metaListeners = new HashMap<>();
        private final Map<String, DataSnapshot> metaSnapshots = new HashMap<>();

        public ChatListSession(@NonNull Identity identity, @NonNull ChatListListener listener) {
            this.identity = identity;
            this.listener = listener;
        }

        public void start() {
            if (started) return;
            started = true;
            userChatsRef = db().getReference(NODE_USER_CHATS).child(identity.uid);
            userChatsListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    syncChatIds(snapshot);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    listener.onError(readable(error.getMessage()));
                }
            };
            userChatsRef.addValueEventListener(userChatsListener);
        }

        public void stop() {
            if (!started) return;
            started = false;
            if (userChatsRef != null && userChatsListener != null) {
                userChatsRef.removeEventListener(userChatsListener);
            }
            for (Map.Entry<String, ValueEventListener> entry : metaListeners.entrySet()) {
                DatabaseReference ref = metaRefs.get(entry.getKey());
                if (ref != null) ref.removeEventListener(entry.getValue());
            }
            metaRefs.clear();
            metaListeners.clear();
            metaSnapshots.clear();
            userChatsRef = null;
            userChatsListener = null;
        }

        private void syncChatIds(@NonNull DataSnapshot snapshot) {
            Set<String> ids = new HashSet<>();
            for (DataSnapshot child : snapshot.getChildren()) {
                if (child.getKey() != null && Boolean.TRUE.equals(child.getValue(Boolean.class))) {
                    ids.add(child.getKey());
                }
            }

            List<String> toRemove = new ArrayList<>();
            for (String id : metaRefs.keySet()) {
                if (!ids.contains(id)) toRemove.add(id);
            }
            for (String id : toRemove) {
                DatabaseReference ref = metaRefs.remove(id);
                ValueEventListener old = metaListeners.remove(id);
                if (ref != null && old != null) ref.removeEventListener(old);
                metaSnapshots.remove(id);
            }

            for (final String id : ids) {
                if (metaRefs.containsKey(id)) continue;
                DatabaseReference ref = db().getReference(NODE_CHATS).child(id).child("meta");
                ValueEventListener metaListener = new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot meta) {
                        if (meta.exists()) {
                            metaSnapshots.put(id, meta);
                        } else {
                            metaSnapshots.remove(id);
                        }
                        publish();
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        listener.onError(readable(error.getMessage()));
                    }
                };
                metaRefs.put(id, ref);
                metaListeners.put(id, metaListener);
                ref.addValueEventListener(metaListener);
            }
            publish();
        }

        private void publish() {
            List<ChatSummary> chats = new ArrayList<>();
            for (Map.Entry<String, DataSnapshot> entry : metaSnapshots.entrySet()) {
                ChatSummary summary = summaryFrom(entry.getKey(), entry.getValue());
                if (summary != null) chats.add(summary);
            }
            Collections.sort(chats, (a, b) -> Long.compare(b.sortKey(), a.sortKey()));
            listener.onChats(chats);
        }
    }

    // ───────────────────────── live thread ─────────────────────────

    /** Live meta + last messages for one open conversation. */
    public static final class ThreadSession {
        private final String chatId;
        private final ThreadListener listener;

        private DatabaseReference metaRef;
        private Query messagesQuery;
        private ValueEventListener metaListener;
        private ValueEventListener messagesListener;
        private boolean started = false;

        public ThreadSession(@NonNull String chatId, @NonNull ThreadListener listener) {
            this.chatId = chatId;
            this.listener = listener;
        }

        public void start() {
            if (started) return;
            started = true;
            DatabaseReference chatRef = db().getReference(NODE_CHATS).child(chatId);
            metaRef = chatRef.child("meta");
            messagesQuery = chatRef.child("messages").limitToLast(MAX_LIVE_MESSAGES);

            metaListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    ChatSummary summary = summaryFrom(chatId, snapshot);
                    if (summary != null) listener.onMeta(summary);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    listener.onError(readable(error.getMessage()));
                }
            };
            messagesListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    List<Message> messages = new ArrayList<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        Message message = messageFrom(child);
                        if (message != null) messages.add(message);
                    }
                    Collections.sort(messages, (a, b) -> {
                        int compare = Long.compare(a.createdAt, b.createdAt);
                        return compare != 0 ? compare : a.id.compareTo(b.id);
                    });
                    listener.onMessages(messages);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    listener.onError(readable(error.getMessage()));
                }
            };
            metaRef.addValueEventListener(metaListener);
            messagesQuery.addValueEventListener(messagesListener);
        }

        public void stop() {
            if (!started) return;
            started = false;
            if (metaRef != null && metaListener != null) metaRef.removeEventListener(metaListener);
            if (messagesQuery != null && messagesListener != null) {
                messagesQuery.removeEventListener(messagesListener);
            }
            metaRef = null;
            messagesQuery = null;
            metaListener = null;
            messagesListener = null;
        }
    }

    // ───────────────────────── snapshot helpers ─────────────────────────

    @Nullable
    private static ChatSummary summaryFrom(@NonNull String chatId, @NonNull DataSnapshot meta) {
        if (!meta.exists()) return null;
        ChatSummary summary = new ChatSummary();
        summary.id = chatId;
        summary.type = string(meta, "type", TYPE_DIRECT);
        summary.title = string(meta, "title", "");
        summary.createdBy = string(meta, "createdBy", "");
        summary.lastMessage = string(meta, "lastMessage", "");
        summary.lastSenderName = string(meta, "lastSenderName", "");
        summary.lastSenderUid = string(meta, "lastSenderUid", "");
        summary.createdAt = number(meta, "createdAt");
        summary.lastAt = number(meta, "lastAt");

        for (DataSnapshot child : meta.child("members").getChildren()) {
            Member member = memberFrom(child);
            if (member != null) summary.members.add(member);
        }
        return summary;
    }

    @Nullable
    private static Member memberFrom(@NonNull DataSnapshot snapshot) {
        if (!snapshot.exists()) return null;
        Member member = new Member();
        member.uid = string(snapshot, "uid", snapshot.getKey() == null ? "" : snapshot.getKey());
        member.username = string(snapshot, "username", "");
        member.tag = string(snapshot, "tag", "");
        member.displayName = string(snapshot, "displayName", "");
        if (TextUtils.isEmpty(member.displayName)) member.displayName = member.username + member.tag;
        return member;
    }

    @Nullable
    private static Message messageFrom(@NonNull DataSnapshot snapshot) {
        if (!snapshot.exists()) return null;
        Message message = new Message();
        message.id = snapshot.getKey() == null ? "" : snapshot.getKey();
        message.senderUid = string(snapshot, "senderUid", "");
        message.senderName = string(snapshot, "senderName", "");
        message.text = string(snapshot, "text", "");
        message.createdAt = number(snapshot, "createdAt");
        if (message.createdAt <= 0L) message.createdAt = number(snapshot, "createdAtLocal");
        return message;
    }

    private static Map<String, Object> memberMap(String uid, String username, String tag,
                                                 String displayName) {
        Map<String, Object> member = new HashMap<>();
        member.put("uid", uid == null ? "" : uid);
        member.put("username", username == null ? "" : username);
        member.put("tag", tag == null ? "" : tag);
        member.put("displayName", displayName == null ? "" : displayName);
        return member;
    }

    private static String string(@NonNull DataSnapshot snapshot, @NonNull String key,
                                 @NonNull String fallback) {
        Object value = snapshot.child(key).getValue();
        if (value == null) return fallback;
        String text = String.valueOf(value);
        return text.isEmpty() ? fallback : text;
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

    @NonNull
    private static String readable(@Nullable String raw) {
        if (TextUtils.isEmpty(raw)) return "Firebase request failed.";
        if (raw.toLowerCase(Locale.ROOT).contains("permission denied")) {
            return "Firebase permission denied. Check the Realtime Database rules.";
        }
        return raw;
    }
}
