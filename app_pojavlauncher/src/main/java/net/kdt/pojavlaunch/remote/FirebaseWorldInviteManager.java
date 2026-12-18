package net.kdt.pojavlaunch.remote;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * DEVIL LAUNCHER PRO — Friend world invites + multiplayer join status (Firebase RTDB).
 *
 * <p>Schema:</p>
 * <pre>
 * users/{uid}/world_status
 *   allowFriendsJoin, serverIp, mcVersion, worldName, updatedAt
 *
 * world_invites/{targetUid}/{inviteId}
 *   hostUid, hostName, worldName, connectionInfo, status, timestamp, timestampLocal
 * </pre>
 */
public final class FirebaseWorldInviteManager {

    private static final String NODE_USERS = "users";
    private static final String NODE_WORLD_STATUS = "world_status";
    private static final String NODE_WORLD_INVITES = "world_invites";

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_ACCEPTED = "accepted";
    public static final String STATUS_DECLINED = "declined";

    private FirebaseWorldInviteManager() { }

    private static DatabaseReference root() {
        return FirebaseSocialManager.db().getReference();
    }

    public static final class WorldStatus {
        public boolean allowFriendsJoin = false;
        public String serverIp = "";
        public String mcVersion = "";
        public String worldName = "";
        public long updatedAt = 0L;

        public boolean isJoinable() {
            return allowFriendsJoin && !TextUtils.isEmpty(serverIp);
        }
    }

    public static final class WorldInvite {
        public String id = "";
        public String targetUid = "";
        public String hostUid = "";
        public String hostName = "";
        public String worldName = "";
        public String connectionInfo = "";
        public String status = STATUS_PENDING;
        public long timestamp = 0L;

        public boolean isPending() {
            return STATUS_PENDING.equalsIgnoreCase(status);
        }
    }

    public interface SimpleCallback {
        void onSuccess();
        void onError(@NonNull String message);
    }

    public interface StatusListener {
        void onStatus(@NonNull WorldStatus status);
        void onError(@NonNull String message);
    }

    public interface InvitesListener {
        void onInvites(@NonNull List<WorldInvite> invites);
        void onError(@NonNull String message);
    }

    public static void publishMyWorldStatus(@NonNull FirebaseSocialManager.Identity self,
                                            boolean allowFriendsJoin,
                                            @Nullable String connectionInfo,
                                            @Nullable String mcVersion,
                                            @Nullable String worldName,
                                            @NonNull SimpleCallback callback) {
        String ip = safe(connectionInfo);
        String ver = safe(mcVersion);
        String world = safe(worldName);
        if (allowFriendsJoin && TextUtils.isEmpty(ip)) {
            callback.onError("Enter your LAN/tunnel address first (from Minecraft: Open to LAN).");
            return;
        }
        Map<String, Object> status = new HashMap<>();
        status.put("allowFriendsJoin", allowFriendsJoin);
        status.put("serverIp", allowFriendsJoin ? ip : "");
        status.put("connectionInfo", allowFriendsJoin ? ip : "");
        status.put("mcVersion", allowFriendsJoin ? ver : "");
        status.put("worldName", allowFriendsJoin ? world : "");
        status.put("updatedAt", ServerValue.TIMESTAMP);
        status.put("updatedAtLocal", System.currentTimeMillis());

        root().child(NODE_USERS).child(self.uid).child(NODE_WORLD_STATUS)
                .setValue(status, (error, ref) -> {
                    if (error == null) callback.onSuccess();
                    else callback.onError(readable(error));
                });
    }

    public static void sendInvite(@NonNull FirebaseSocialManager.Identity self,
                                  @NonNull String targetUid,
                                  @NonNull String targetName,
                                  @Nullable String worldName,
                                  @Nullable String connectionInfo,
                                  @NonNull SimpleCallback callback) {
        if (TextUtils.isEmpty(targetUid)) {
            callback.onError("That friend is missing a Firebase id.");
            return;
        }
        if (self.uid.equals(targetUid)) {
            callback.onError("You cannot invite yourself.");
            return;
        }
        final String world = safe(worldName);
        final String conn = safe(connectionInfo);
        if (TextUtils.isEmpty(conn)) {
            callback.onError("Enter the host LAN/tunnel address (example: 192.168.1.5:45678).");
            return;
        }
        DatabaseReference ref = root().child(NODE_WORLD_INVITES).child(targetUid).push();
        String id = ref.getKey();
        if (TextUtils.isEmpty(id)) {
            callback.onError("Could not send invite right now.");
            return;
        }

        Map<String, Object> invite = new HashMap<>();
        invite.put("id", id);
        invite.put("hostUid", self.uid);
        invite.put("hostName", self.displayName());
        invite.put("targetUid", targetUid);
        invite.put("targetName", safe(targetName));
        invite.put("worldName", TextUtils.isEmpty(world) ? "Minecraft World" : world);
        invite.put("connectionInfo", conn);
        invite.put("status", STATUS_PENDING);
        invite.put("timestamp", ServerValue.TIMESTAMP);
        invite.put("timestampLocal", System.currentTimeMillis());

        ref.setValue(invite, (error, ignored) -> {
            if (error == null) callback.onSuccess();
            else callback.onError(readable(error));
        });
    }

    public static void respondToInvite(@NonNull String selfUid,
                                       @NonNull String inviteId,
                                       boolean accept,
                                       @NonNull SimpleCallback callback) {
        if (TextUtils.isEmpty(selfUid) || TextUtils.isEmpty(inviteId)) {
            callback.onError("Invite is missing.");
            return;
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("status", accept ? STATUS_ACCEPTED : STATUS_DECLINED);
        updates.put("respondedAt", ServerValue.TIMESTAMP);
        root().child(NODE_WORLD_INVITES).child(selfUid).child(inviteId)
                .updateChildren(updates, (error, ref) -> {
                    if (error == null) callback.onSuccess();
                    else callback.onError(readable(error));
                });
    }

    public static final class IncomingInvitesSession {
        private final String uid;
        private final InvitesListener listener;
        private DatabaseReference ref;
        private ValueEventListener valueListener;
        private boolean started;

        public IncomingInvitesSession(@NonNull String uid, @NonNull InvitesListener listener) {
            this.uid = uid;
            this.listener = listener;
        }

        public void start() {
            if (started) return;
            started = true;
            ref = root().child(NODE_WORLD_INVITES).child(uid);
            valueListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    List<WorldInvite> invites = new ArrayList<>();
                    for (DataSnapshot child : snapshot.getChildren()) {
                        WorldInvite invite = inviteFrom(child, uid);
                        if (invite != null) invites.add(invite);
                    }
                    Collections.sort(invites, (a, b) -> Long.compare(b.timestamp, a.timestamp));
                    listener.onInvites(invites);
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    listener.onError(readable(error));
                }
            };
            ref.addValueEventListener(valueListener);
        }

        public void stop() {
            if (!started) return;
            started = false;
            if (ref != null && valueListener != null) ref.removeEventListener(valueListener);
            ref = null;
            valueListener = null;
        }
    }

    public static final class WorldStatusSession {
        private final String uid;
        private final StatusListener listener;
        private DatabaseReference ref;
        private ValueEventListener valueListener;
        private boolean started;

        public WorldStatusSession(@NonNull String uid, @NonNull StatusListener listener) {
            this.uid = uid;
            this.listener = listener;
        }

        public void start() {
            if (started) return;
            started = true;
            ref = root().child(NODE_USERS).child(uid).child(NODE_WORLD_STATUS);
            valueListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    listener.onStatus(statusFrom(snapshot));
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    listener.onError(readable(error));
                }
            };
            ref.addValueEventListener(valueListener);
        }

        public void stop() {
            if (!started) return;
            started = false;
            if (ref != null && valueListener != null) ref.removeEventListener(valueListener);
            ref = null;
            valueListener = null;
        }
    }

    /** Lightweight multi-friend status watcher (for the friends list). */
    public static final class FriendStatusMapSession {
        public interface Listener {
            void onStatusesChanged(@NonNull Map<String, WorldStatus> statuses);
        }

        private final Listener listener;
        private final Map<String, DatabaseReference> refs = new HashMap<>();
        private final Map<String, ValueEventListener> listeners = new HashMap<>();
        private final Map<String, WorldStatus> statuses = new HashMap<>();
        private boolean started;

        public FriendStatusMapSession(@NonNull Listener listener) {
            this.listener = listener;
        }

        public void start() { started = true; }

        public void syncFriends(@NonNull List<String> friendUids) {
            if (!started) started = true;
            Map<String, Boolean> wanted = new HashMap<>();
            for (String uid : friendUids) {
                if (!TextUtils.isEmpty(uid)) wanted.put(uid, Boolean.TRUE);
            }
            List<String> toRemove = new ArrayList<>();
            for (String uid : refs.keySet()) {
                if (!wanted.containsKey(uid)) toRemove.add(uid);
            }
            for (String uid : toRemove) {
                DatabaseReference r = refs.remove(uid);
                ValueEventListener l = listeners.remove(uid);
                if (r != null && l != null) r.removeEventListener(l);
                statuses.remove(uid);
            }
            for (String uid : wanted.keySet()) {
                if (refs.containsKey(uid)) continue;
                DatabaseReference r = root().child(NODE_USERS).child(uid).child(NODE_WORLD_STATUS);
                ValueEventListener l = new ValueEventListener() {
                    @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                        statuses.put(uid, statusFrom(snapshot));
                        listener.onStatusesChanged(new HashMap<>(statuses));
                    }
                    @Override public void onCancelled(@NonNull DatabaseError error) { }
                };
                refs.put(uid, r);
                listeners.put(uid, l);
                r.addValueEventListener(l);
            }
            listener.onStatusesChanged(new HashMap<>(statuses));
        }

        public void stop() {
            started = false;
            for (Map.Entry<String, ValueEventListener> e : listeners.entrySet()) {
                DatabaseReference r = refs.get(e.getKey());
                if (r != null) r.removeEventListener(e.getValue());
            }
            refs.clear();
            listeners.clear();
            statuses.clear();
        }
    }

    @NonNull
    private static WorldStatus statusFrom(@NonNull DataSnapshot snapshot) {
        WorldStatus s = new WorldStatus();
        if (snapshot == null || !snapshot.exists()) return s;
        s.allowFriendsJoin = bool(snapshot, "allowFriendsJoin");
        s.serverIp = str(snapshot, "serverIp");
        if (TextUtils.isEmpty(s.serverIp)) s.serverIp = str(snapshot, "connectionInfo");
        s.mcVersion = str(snapshot, "mcVersion");
        s.worldName = str(snapshot, "worldName");
        s.updatedAt = num(snapshot, "updatedAt");
        if (s.updatedAt <= 0L) s.updatedAt = num(snapshot, "updatedAtLocal");
        return s;
    }

    @Nullable
    private static WorldInvite inviteFrom(@NonNull DataSnapshot snapshot, @NonNull String targetUid) {
        if (!snapshot.exists()) return null;
        WorldInvite i = new WorldInvite();
        i.id = snapshot.getKey() == null ? "" : snapshot.getKey();
        i.targetUid = targetUid;
        i.hostUid = str(snapshot, "hostUid");
        i.hostName = str(snapshot, "hostName");
        i.worldName = str(snapshot, "worldName");
        i.connectionInfo = str(snapshot, "connectionInfo");
        i.status = str(snapshot, "status");
        if (TextUtils.isEmpty(i.status)) i.status = STATUS_PENDING;
        i.timestamp = num(snapshot, "timestamp");
        if (i.timestamp <= 0L) i.timestamp = num(snapshot, "timestampLocal");
        if (TextUtils.isEmpty(i.hostUid) && TextUtils.isEmpty(i.connectionInfo)) return null;
        return i;
    }

    private static String safe(@Nullable String s) { return s == null ? "" : s.trim(); }
    private static String str(@NonNull DataSnapshot s, String k) { Object v = s.child(k).getValue(); return v == null ? "" : String.valueOf(v); }
    private static boolean bool(@NonNull DataSnapshot s, String k) { Object v = s.child(k).getValue(); return v instanceof Boolean ? (Boolean) v : "true".equalsIgnoreCase(String.valueOf(v)); }
    private static long num(@NonNull DataSnapshot s, String k) {
        Object v = s.child(k).getValue();
        if (v instanceof Number) return ((Number) v).longValue();
        try { return v == null ? 0L : Long.parseLong(String.valueOf(v)); } catch (Throwable ignored) { return 0L; }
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
