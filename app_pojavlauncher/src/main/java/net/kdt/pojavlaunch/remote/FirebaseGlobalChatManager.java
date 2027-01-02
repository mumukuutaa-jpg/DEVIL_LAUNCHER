package net.kdt.pojavlaunch.remote;

import android.text.TextUtils;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.Query;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * DEVIL LAUNCHER PRO — Global chat backed by Firebase Realtime Database.
 *
 * <p>Schema:</p>
 * <pre>
 * global_chat/messages/{pushId}
 *   senderUid, senderName, text, timestamp, timestampLocal, nameColor
 * </pre>
 *
 * <p>Reads also accept the legacy {@code uid} key for messages written before
 * v1.0.4; new writes always use {@code senderUid}.</p>
 *
 * <p>Name color is sourced from {@code users/{uid}/profile/active_name_color}
 * so Coin Shop purchases are reflected in chat.</p>
 */
public final class FirebaseGlobalChatManager {

    private static final String NODE_GLOBAL_CHAT = "global_chat";
    private static final String NODE_MESSAGES = "messages";
    private static final String NODE_USERS = "users";
    private static final String TAG = "DevilGlobalChat";
    public static final int MAX_MESSAGE_LENGTH = 250;
    public static final long SEND_COOLDOWN_MS = 2000L;
    private static final int MAX_LIVE_MESSAGES = 80;
    public static final String DEFAULT_NAME_COLOR = "#FFFFFF";

    private FirebaseGlobalChatManager() { }

    private static FirebaseDatabase db() {
        return FirebaseSocialManager.db();
    }

    public static final class GlobalMessage {
        public String id = "";
        public String uid = "";
        public String senderName = "";
        public String text = "";
        public String nameColor = DEFAULT_NAME_COLOR;
        public long timestamp = 0L;

        public boolean isMine(@Nullable String selfUid) {
            return selfUid != null && selfUid.equals(uid);
        }
    }

    public interface MessageListListener {
        void onMessages(@NonNull List<GlobalMessage> messages);
        void onError(@NonNull String message);
    }

    public interface SimpleCallback {
        void onSuccess();
        void onError(@NonNull String message);
    }

    public interface ColorCallback {
        void onColor(@NonNull String colorHex);
    }

    /** Reads the user's active Coin Shop name color, falling back to white. */
    public static void resolveNameColor(@NonNull String uid, @NonNull ColorCallback callback) {
        Handler main = new Handler(Looper.getMainLooper());
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(() -> resolveNameColor(uid, callback));
            return;
        }
        if (TextUtils.isEmpty(uid)) { callback.onColor(DEFAULT_NAME_COLOR); return; }
        try {
            DatabaseReference ref = db().getReference(NODE_USERS).child(uid).child("profile").child("active_name_color");
            final boolean[] finished = {false};
            final ValueEventListener[] listener = new ValueEventListener[1];
            Runnable timeout = () -> {
                if (finished[0]) return;
                finished[0] = true;
                try { ref.removeEventListener(listener[0]); }
                catch (RuntimeException e) { Log.w(TAG, "Could not detach name-color listener", e); }
                callback.onColor(DEFAULT_NAME_COLOR);
            };
            listener[0] = new ValueEventListener() {
                @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                    if (finished[0]) return;
                    finished[0] = true;
                    main.removeCallbacks(timeout);
                    callback.onColor(sanitizeColor(valueOf(snapshot)));
                }
                @Override public void onCancelled(@NonNull DatabaseError error) {
                    if (finished[0]) return;
                    finished[0] = true;
                    main.removeCallbacks(timeout);
                    callback.onColor(DEFAULT_NAME_COLOR);
                }
            };
            main.postDelayed(timeout, 5000L);
            try { ref.addListenerForSingleValueEvent(listener[0]); }
            catch (RuntimeException e) {
                finished[0] = true;
                main.removeCallbacks(timeout);
                throw e;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Name color unavailable", e);
            callback.onColor(DEFAULT_NAME_COLOR);
        }
    }

    public static void sendMessage(@NonNull FirebaseSocialManager.Identity self,
                                   @Nullable String rawText,
                                   @NonNull SimpleCallback callback) {
        final String text = trimMessage(rawText);
        if (TextUtils.isEmpty(text)) {
            callback.onError("Type a message first.");
            return;
        }
        if (text.length() > MAX_MESSAGE_LENGTH) {
            callback.onError("Message is too long (max " + MAX_MESSAGE_LENGTH + " characters).");
            return;
        }

        resolveNameColor(self.uid, colorHex -> {
            try {
            DatabaseReference ref = db().getReference(NODE_GLOBAL_CHAT).child(NODE_MESSAGES);
            String key = ref.push().getKey();
            if (TextUtils.isEmpty(key)) {
                callback.onError("Could not send message right now.");
                return;
            }

            Map<String, Object> message = new HashMap<>();
            message.put("senderUid", self.uid);
            message.put("senderName", self.displayName());
            message.put("text", text);
            message.put("timestamp", ServerValue.TIMESTAMP);
            message.put("timestampLocal", System.currentTimeMillis());
            message.put("nameColor", sanitizeColor(colorHex));

            ref.child(key).setValue(message, (error, ignored) -> {
                if (error == null) {
                    callback.onSuccess();
                } else {
                    Log.e(TAG, "sendMessage failed: " + error.getMessage());
                    callback.onError(readable(error));
                }
            });
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not send global chat message", e);
                callback.onError("Could not send message. Check your connection.");
            }
        });
    }

    /** Live subscription to the latest global messages. */
    public static final class Session {
        private final MessageListListener listener;
        private Query query;
        private ValueEventListener valueListener;
        private boolean started = false;

        public Session(@NonNull MessageListListener listener) {
            this.listener = listener;
        }

        public void start() {
            if (started) return;
            started = true;
            try {
            query = db().getReference(NODE_GLOBAL_CHAT).child(NODE_MESSAGES)
                    .limitToLast(MAX_LIVE_MESSAGES);
            valueListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    if (!started) return;
                    List<GlobalMessage> messages = new ArrayList<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        GlobalMessage msg = fromSnapshot(child);
                        if (msg != null) messages.add(msg);
                    }
                    Collections.sort(messages, (a, b) -> {
                        int c = Long.compare(a.timestamp, b.timestamp);
                        return c != 0 ? c : a.id.compareTo(b.id);
                    });
                    listener.onMessages(messages);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    if (!started) return;
                    Log.e(TAG, "global chat read failed: " + error.getMessage());
                    listener.onError(readable(error));
                }
            };
            query.addValueEventListener(valueListener);
            } catch (RuntimeException e) {
                started = false;
                query = null;
                valueListener = null;
                Log.w(TAG, "Global chat unavailable", e);
                listener.onError("Global chat is unavailable. Check your connection.");
            }
        }

        public void stop() {
            if (!started) return;
            started = false;
            if (query != null && valueListener != null) {
                try { query.removeEventListener(valueListener); }
                catch (RuntimeException e) { Log.w(TAG, "Could not detach chat listener", e); }
            }
            query = null;
            valueListener = null;
        }
    }

    @Nullable
    private static GlobalMessage fromSnapshot(@NonNull DataSnapshot snapshot) {
        if (!snapshot.exists()) return null;
        String text = str(snapshot, "text");
        if (TextUtils.isEmpty(text)) return null;
        GlobalMessage msg = new GlobalMessage();
        msg.id = snapshot.getKey() == null ? "" : snapshot.getKey();
        msg.uid = str(snapshot, "senderUid");
        if (TextUtils.isEmpty(msg.uid)) msg.uid = str(snapshot, "uid"); // legacy v1.0.4 messages
        msg.senderName = str(snapshot, "senderName");
        msg.text = text;
        msg.nameColor = sanitizeColor(str(snapshot, "nameColor"));
        msg.timestamp = num(snapshot, "timestamp");
        if (msg.timestamp <= 0L) msg.timestamp = num(snapshot, "timestampLocal");
        if (TextUtils.isEmpty(msg.senderName)) msg.senderName = "Player";
        return msg;
    }

    private static String trimMessage(@Nullable String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        if (t.length() > MAX_MESSAGE_LENGTH) t = t.substring(0, MAX_MESSAGE_LENGTH);
        return t;
    }

    @NonNull
    private static String sanitizeColor(@Nullable String raw) {
        if (raw == null) return DEFAULT_NAME_COLOR;
        String c = raw.trim();
        if (c.matches("(?i)^#[0-9a-f]{6}$")) return c.toUpperCase(Locale.ROOT);
        if (c.matches("(?i)^#[0-9a-f]{8}$")) return "#" + c.substring(3).toUpperCase(Locale.ROOT);
        return DEFAULT_NAME_COLOR;
    }

    private static String str(@NonNull DataSnapshot snapshot, @NonNull String key) {
        Object v = snapshot.child(key).getValue();
        return v == null ? "" : String.valueOf(v);
    }

    private static String valueOf(@NonNull DataSnapshot snapshot) {
        Object v = snapshot.getValue();
        return v == null ? "" : String.valueOf(v);
    }

    private static long num(@NonNull DataSnapshot snapshot, @NonNull String key) {
        Object v = snapshot.child(key).getValue();
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return v == null ? 0L : Long.parseLong(String.valueOf(v));
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    @NonNull
    private static String readable(@NonNull DatabaseError error) {
        String msg = error.getMessage();
        if (TextUtils.isEmpty(msg)) return "Firebase request failed.";
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("permission")) return "Firebase permission denied. Check Realtime Database rules.";
        if (lower.contains("network") || lower.contains("disconnected") || lower.contains("unavailable")) {
            return "You're offline. Check your connection and try again.";
        }
        return msg;
    }
}
