package net.kdt.pojavlaunch.remote;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.OnDisconnect;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;

import java.util.HashMap;
import java.util.Map;

/**
 * DEVIL LAUNCHER PRO — live Firebase presence.
 *
 * <p>Writes {@code status/{uid}} with {@code status}, {@code lastSeen},
 * {@code mcVersion} and {@code serverIp}. The Firebase {@code .info/connected}
 * node arms an {@link OnDisconnect} handler so a force-closed app is marked
 * offline and its shared server IP is cleared even when no clean shutdown runs.
 */
public final class FirebasePresenceManager {

    private static final String TAG = "DevilPresence";

    /** Settings key for "Share Current Server with Friends" (default ON). */
    public static final String PREF_SHARE_SERVER = "share_current_server";
    private static final String SETTINGS_PREFS = "devillauncher_settings";

    private static boolean sStarted;
    private static FirebaseSocialManager.Identity sIdentity;
    private static DatabaseReference sConnectedRef;
    private static DatabaseReference sStatusRef;
    private static ValueEventListener sConnectedListener;

    private static String sMcVersion = "";
    private static String sServerIp = "";

    private FirebasePresenceManager() { }

    /**
     * Starts the process-wide presence writer. Safe to call from Application.onCreate.
     */
    public static synchronized void start(@NonNull Context context) {
        if (sStarted) return;
        try {
            Context app = context.getApplicationContext();
            sIdentity = FirebaseSocialManager.resolveIdentity(app);
            sMcVersion = currentVersion(app);
            sStatusRef = FirebaseSocialManager.db().getReference("status").child(sIdentity.uid);
            sConnectedRef = FirebaseSocialManager.db().getReference(".info/connected");

            sConnectedListener = new ValueEventListener() {
                @Override
                public void onDataChange(@NonNull DataSnapshot snapshot) {
                    boolean connected = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                    if (!connected || sStatusRef == null) return;
                    String sharedIp = isShareEnabled(app) ? sServerIp : "";
                    sStatusRef.setValue(presenceValues("online", sMcVersion, sharedIp))
                            .addOnCompleteListener(task -> {
                                if (!task.isSuccessful() || sStatusRef == null) return;
                                try {
                                    // Server-side fallback: offline + cleared server on disconnect.
                                    sStatusRef.onDisconnect().setValue(presenceValues("offline", sMcVersion, ""));
                                } catch (Throwable t) {
                                    Log.w(TAG, "Could not arm onDisconnect", t);
                                }
                            });
                }

                @Override
                public void onCancelled(@NonNull DatabaseError error) {
                    Log.w(TAG, "Presence connection listener cancelled: " + error.getMessage());
                }
            };
            sConnectedRef.addValueEventListener(sConnectedListener);
            sStarted = true;
            FirebaseSocialManager.registerSelf(app, sIdentity, null);
        } catch (Throwable t) {
            Log.w(TAG, "Presence start failed", t);
        }
    }

    /** Publishes an active multiplayer session with the matching Minecraft version. */
    public static synchronized void setInGame(@Nullable String mcVersion, @Nullable String serverIp) {
        sMcVersion = TextUtils.isEmpty(mcVersion) ? sMcVersion : mcVersion;
        sServerIp = TextUtils.isEmpty(serverIp) ? "" : serverIp.trim();
        write("in_game");
    }

    /** Returns to the launcher-visible online state and clears the shared server. */
    public static synchronized void setOnline() {
        sServerIp = "";
        write("online");
    }

    /** True when the user allowed publishing the server they are playing on. */
    public static boolean isShareEnabled(@NonNull Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(SETTINGS_PREFS, Context.MODE_PRIVATE);
            return prefs.getBoolean(PREF_SHARE_SERVER, true);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static synchronized void write(@NonNull String status) {
        if (!sStarted || sStatusRef == null) return;
        Context ctx = PojavApplicationHolder.get();
        String sharedIp = ctx != null && !isShareEnabled(ctx) ? "" : sServerIp;
        try {
            sStatusRef.setValue(presenceValues(status, sMcVersion, sharedIp));
        } catch (Throwable t) {
            Log.w(TAG, "Presence write failed", t);
        }
    }

    @NonNull
    private static Map<String, Object> presenceValues(@NonNull String status,
                                                      @Nullable String version,
                                                      @Nullable String serverIp) {
        Map<String, Object> values = new HashMap<>();
        values.put("status", status);
        values.put("lastSeen", ServerValue.TIMESTAMP);
        values.put("mcVersion", TextUtils.isEmpty(version) ? "" : version);
        values.put("serverIp", TextUtils.isEmpty(serverIp) ? "" : serverIp);
        return values;
    }

    @NonNull
    private static String currentVersion(@NonNull Context context) {
        try {
            LauncherProfiles.load();
            String version = LauncherProfiles.getCurrentProfile().lastVersionId;
            return version == null ? "" : version;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static final class PojavApplicationHolder {
        @Nullable
        static Context get() {
            try {
                return net.kdt.pojavlaunch.PojavApplication.getInstance();
            } catch (Throwable ignored) {
                return null;
            }
        }
    }
}
