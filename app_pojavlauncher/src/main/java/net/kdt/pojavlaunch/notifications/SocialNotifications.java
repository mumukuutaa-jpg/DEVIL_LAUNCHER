package net.kdt.pojavlaunch.notifications;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

import net.kdt.pojavlaunch.LauncherActivity;
import net.kdt.pojavlaunch.TestStorageActivity;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;

import org.json.JSONObject;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Best-effort live social alerts plus a periodic, network-constrained fallback. */
public final class SocialNotifications {
    public static final String CHANNEL = "devil_social_alerts";
    public static final String PREF_ENABLED = "social_push_notifications";
    public static final String EXTRA_DESTINATION = "devil_social_destination";
    public static final String EXTRA_CHAT = "devil_social_chat";
    public static final String DEST_INBOX = "inbox";
    public static final String DEST_CHAT = "chat";
    private static final String TAG = "SocialNotifications";
    private static final String WORK = "devil_social_poll";
    private static final String PREFS = "devil_social_notifications";
    private static final ExecutorService EVENTS = Executors.newSingleThreadExecutor();
    private static Live live;
    private static String liveUid;

    private SocialNotifications() { }

    public static void startProcess(Context context) {
        createChannel(context);
        String name = null;
        if (Build.VERSION.SDK_INT >= 28) name = android.app.Application.getProcessName();
        else {
            android.app.ActivityManager manager = (android.app.ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (manager != null && manager.getRunningAppProcesses() != null)
                for (android.app.ActivityManager.RunningAppProcessInfo p : manager.getRunningAppProcesses())
                    if (p.pid == android.os.Process.myPid()) { name = p.processName; break; }
        }
        if ((context.getPackageName() + ":launcher").equals(name)
                || (context.getPackageName() + ":game").equals(name)) refresh(context);
    }

    public static void createChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Messages & Friend Requests", NotificationManager.IMPORTANCE_HIGH));
        }
    }

    /** The state file is locked across :launcher, :game and WorkManager processes. */
    private interface LockedOperation<T> { T run(JSONObject state) throws Exception; }
    private static synchronized <T> T withState(Context context, LockedOperation<T> operation, T fallback) {
        File file = new File(context.getFilesDir(), "devil_social_alert_state.json");
        try (RandomAccessFile raf = new RandomAccessFile(file, "rw");
             FileLock ignored = raf.getChannel().lock()) {
            byte[] bytes = new byte[(int)Math.min(raf.length(), 1024 * 1024)];
            raf.seek(0); raf.readFully(bytes);
            JSONObject state = bytes.length == 0 ? new JSONObject()
                    : new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            String before = state.toString();
            T result = operation.run(state);
            String after = state.toString();
            if (!before.equals(after)) {
                byte[] output = after.getBytes(StandardCharsets.UTF_8);
                raf.seek(0); raf.write(output); raf.setLength(output.length); raf.getFD().sync();
            }
            return result;
        } catch (Exception e) {
            Log.w(TAG, "Unable to access notification state", e);
            return fallback;
        }
    }

    public static boolean isEnabled(Context context) {
        return withState(context, state -> state.optBoolean("enabled", true), false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        Context app = context.getApplicationContext();
        withState(app, state -> {
            boolean was = state.optBoolean("enabled", true);
            state.put("enabled", enabled);
            if (enabled && !was) state.remove("users"); // no flood of old events
            return true;
        }, false);
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PREF_ENABLED, enabled).apply();
        if (enabled) { schedule(app); refresh(app); }
        else {
            try { WorkManager.getInstance(app).cancelUniqueWork(WORK); }
            catch (Exception e) { Log.w(TAG, "Could not cancel social worker", e); }
            stopLive();
            if (Build.VERSION.SDK_INT >= 23) {
                NotificationManager manager = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
                if (manager != null) for (android.service.notification.StatusBarNotification n : manager.getActiveNotifications()) {
                    if (TAG.equals(n.getTag())) manager.cancel(TAG, n.getId());
                }
            }
        }
    }

    public static void requestPermission(Activity activity) {
        if (!isEnabled(activity) || Build.VERSION.SDK_INT < 33) return;
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED && activity instanceof LauncherActivity) {
            ((LauncherActivity) activity).askForNotificationPermission(null);
        }
    }

    public static void schedule(Context context) {
        if (!isEnabled(context)) return;
        try {
            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED).build();
            PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                    SocialPollWorker.class, 15, TimeUnit.MINUTES)
                    .setConstraints(constraints).build();
            WorkManager.getInstance(context.getApplicationContext())
                    .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request);
        } catch (Exception e) { Log.w(TAG, "Could not schedule social worker", e); }
    }

    /** Start the listener in the active app process; Android may stop it in the background. */
    public static synchronized void refresh(Context context) {
        Context app = context.getApplicationContext();
        if (!isEnabled(app)) { stopLive(); return; }
        try {
            FirebaseSocialManager.Identity identity = FirebaseSocialManager.resolveIdentity(app);
            if (live != null && identity.uid.equals(liveUid)) return;
            stopLive();
            initializeAccount(app, identity.uid);
            liveUid = identity.uid;
            live = new Live(app, identity.uid);
            live.start();
        } catch (Throwable e) { Log.w(TAG, "Could not start social listener", e); }
    }

    private static synchronized void stopLive() {
        if (live != null) live.stop();
        live = null; liveUid = null;
    }

    private static JSONObject account(JSONObject state, String uid) throws Exception {
        JSONObject users = state.optJSONObject("users");
        if (users == null) { users = new JSONObject(); state.put("users", users); }
        JSONObject user = users.optJSONObject(uid);
        if (user == null) {
            user = new JSONObject();
            user.put("baseline", System.currentTimeMillis());
            user.put("sources", new JSONObject());
            users.put(uid, user);
        }
        return user;
    }

    static void initializeAccount(Context context, String uid) {
        withState(context, state -> { account(state, uid); return true; }, false);
    }

    /** Store only while the thread is visible; expiration protects against process death. */
    public static void setOpenChat(Context context, String chatId) {
        withState(context, state -> {
            state.put("openChat", chatId == null ? "" : chatId);
            state.put("openChatUntil", chatId == null ? 0 : System.currentTimeMillis() + 60_000L);
            return true;
        }, false);
    }

    private static long number(DataSnapshot snapshot, String name) {
        Object value = snapshot.child(name).getValue();
        return value instanceof Number ? ((Number)value).longValue() : 0L;
    }
    private static String text(DataSnapshot snapshot, String name) {
        Object value = snapshot.child(name).getValue();
        return value instanceof String ? (String)value : "";
    }

    static void inbox(Context context, String uid, DataSnapshot item) {
        if (!item.exists() || TextUtils.isEmpty(item.getKey())) return;
        Object read = item.child("read").getValue();
        if (Boolean.TRUE.equals(read)) return;
        String sender = text(item, "fromUid");
        if (TextUtils.isEmpty(sender) || sender.equals(uid)) return;
        long timestamp = number(item, "createdAt");
        if (timestamp <= 0) timestamp = number(item, "createdAtLocal");
        String title = text(item, "title");
        if (TextUtils.isEmpty(title)) title = "New friend activity";
        offer(context, uid, "inbox:" + item.getKey(), item.getKey(), timestamp,
                title, "Open your Friends inbox", null, false);
    }

    static void message(Context context, String uid, String chatId, DataSnapshot item) {
        if (!item.exists() || TextUtils.isEmpty(item.getKey())) return;
        String sender = text(item, "senderUid");
        if (TextUtils.isEmpty(sender)) return;
        long timestamp = number(item, "createdAt");
        if (timestamp <= 0) timestamp = number(item, "createdAtLocal");
        String senderName = text(item, "senderName");
        if (TextUtils.isEmpty(senderName)) senderName = "Friend";
        offer(context, uid, "chat:" + chatId, item.getKey(), timestamp,
                senderName, "New message", chatId, uid.equals(sender));
    }

    private static void offer(Context context, String uid, String source, String eventId,
                              long timestamp, String title, String body, String chatId,
                              boolean ownMessage) {
        if (timestamp <= 0 || TextUtils.isEmpty(eventId)) return;
        Context app = context.getApplicationContext();
        withState(app, state -> {
            if (!state.optBoolean("enabled", true)) return false;
            JSONObject user = account(state, uid);
            JSONObject sources = user.optJSONObject("sources");
            if (sources == null) { sources = new JSONObject(); user.put("sources", sources); }
            JSONObject previous = sources.optJSONObject(source);
            long last = previous == null ? user.optLong("baseline", 0) : previous.optLong("time", 0);
            String lastId = previous == null ? "" : previous.optString("id", "");
            if (!NotificationCursor.newer(timestamp, eventId, last, lastId, previous != null)) return false;
            boolean open = chatId != null && chatId.equals(state.optString("openChat", ""))
                    && state.optLong("openChatUntil", 0) > System.currentTimeMillis();
            boolean suppressed = ownMessage || open;
            if (!suppressed && !canNotify(app)) return false;
            if (!suppressed) post(app, uid, title, body, chatId);
            JSONObject entry = new JSONObject(); entry.put("time", timestamp); entry.put("id", eventId);
            sources.put(source, entry);
            // A global timestamp is stored as requested; per-source cursors prevent
            // equal timestamps or another chat advancing the global high-water mark.
            long max = Math.max(user.optLong("lastNotifiedTimestamp", 0), timestamp);
            user.put("lastNotifiedTimestamp", max);
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong("lastNotifiedTimestamp", max).apply();
            return true;
        }, false);
    }

    private static boolean canNotify(Context context) {
        return (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
                && NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    private static void post(Context context, String uid, String title, String body, String chatId) {
        createChannel(context);
        Intent intent = new Intent(context, TestStorageActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_DESTINATION, chatId == null ? DEST_INBOX : DEST_CHAT);
        if (chatId != null) intent.putExtra(EXTRA_CHAT, chatId);
        String key = uid + ":" + (chatId == null ? DEST_INBOX : chatId);
        intent.setData(Uri.parse("devil-social://open/" + Uri.encode(key)));
        PendingIntent pending = PendingIntent.getActivity(context, key.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_nav_friends).setContentTitle(title).setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(pending)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE);
        NotificationManagerCompat.from(context).notify(TAG, key.hashCode(), builder.build());
    }

    private static final class Live {
        private final Context context;
        private final String uid;
        private DatabaseReference inbox, index;
        private ChildEventListener inboxListener;
        private ValueEventListener indexListener;
        private final Map<String, Query> queries = new HashMap<>();
        private final Map<String, ChildEventListener> listeners = new HashMap<>();
        Live(Context context, String uid) { this.context = context; this.uid = uid; }
        void start() {
            DatabaseReference root = FirebaseSocialManager.db().getReference();
            inbox = root.child("inbox").child(uid);
            index = root.child("userChats").child(uid);
            inboxListener = new ChildEventListener() {
                public void onChildAdded(@NonNull DataSnapshot s, String p) { EVENTS.execute(() -> inbox(context, uid, s)); }
                public void onChildChanged(@NonNull DataSnapshot s, String p) { EVENTS.execute(() -> inbox(context, uid, s)); }
                public void onChildRemoved(@NonNull DataSnapshot s) { }
                public void onChildMoved(@NonNull DataSnapshot s, String p) { }
                public void onCancelled(@NonNull DatabaseError e) { Log.w(TAG, "Inbox listener: " + e.getMessage()); }
            };
            inbox.addChildEventListener(inboxListener);
            indexListener = new ValueEventListener() {
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    Set<String> ids = new HashSet<>();
                    for (DataSnapshot child : snapshot.getChildren()) if (child.getKey() != null && Boolean.TRUE.equals(child.getValue())) ids.add(child.getKey());
                    for (String id : new HashSet<>(queries.keySet())) if (!ids.contains(id)) remove(id);
                    for (String id : ids) if (!queries.containsKey(id)) add(root, id);
                }
                public void onCancelled(@NonNull DatabaseError e) { Log.w(TAG, "Chat listener: " + e.getMessage()); }
            };
            index.addValueEventListener(indexListener);
        }
        private void add(DatabaseReference root, String id) {
            Query query = root.child("chats").child(id).child("messages").limitToLast(50);
            ChildEventListener listener = new ChildEventListener() {
                public void onChildAdded(@NonNull DataSnapshot s, String p) { EVENTS.execute(() -> message(context, uid, id, s)); }
                public void onChildChanged(@NonNull DataSnapshot s, String p) { EVENTS.execute(() -> message(context, uid, id, s)); }
                public void onChildRemoved(@NonNull DataSnapshot s) { }
                public void onChildMoved(@NonNull DataSnapshot s, String p) { }
                public void onCancelled(@NonNull DatabaseError e) { Log.w(TAG, "Message listener: " + e.getMessage()); }
            };
            queries.put(id, query); listeners.put(id, listener); query.addChildEventListener(listener);
        }
        private void remove(String id) {
            Query query = queries.remove(id); ChildEventListener listener = listeners.remove(id);
            if (query != null && listener != null) query.removeEventListener(listener);
        }
        void stop() {
            if (inbox != null && inboxListener != null) inbox.removeEventListener(inboxListener);
            if (index != null && indexListener != null) index.removeEventListener(indexListener);
            for (String id : new HashSet<>(queries.keySet())) remove(id);
        }
    }
}
