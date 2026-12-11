package net.kdt.pojavlaunch.discord;

import android.app.Activity;
import android.content.Context;
import android.util.Log;

import net.kdt.pojavlaunch.BuildConfig;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Single owner of the Discord Rich Presence connection.
 *
 * <p>Only one process at a time publishes presence: the launcher clears before
 * handing over to the game, and the game clears on exit. Within a process all
 * SDK calls happen on one daemon thread so ordering is guaranteed.
 *
 * <p>Every failure path is silent: no Discord app installed, missing SDK,
 * disabled setting or a refused connection all simply result in no presence.
 */
public final class DiscordPresenceManager {

    private static final String TAG = "DiscordPresence";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DiscordPresence");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile Context sAppContext;
    private static volatile boolean sSdkOk;
    private static volatile boolean sSdkFailed;
    private static volatile String sLastDetails;
    private static volatile String sLastState;
    private static volatile long sLastStart;

    private DiscordPresenceManager() {}

    /** Called once per process, from Application.onCreate. Does not connect. */
    public static void init(Context context) {
        sAppContext = context.getApplicationContext();
        if (!LauncherPreferences.PREF_DISCORD_RPC) return;
        final Context app = sAppContext;
        EXECUTOR.execute(() -> ensureSdk(app));
    }

    /** Allows the SDK to attach dialogs and services to a live activity. */
    public static void attachActivity(Activity activity) {
        DiscordSdkBootstrap.attachActivity(activity);
    }

    public static void inLauncher() {
        push(DiscordPresenceText.LAUNCHER_DETAILS, DiscordPresenceText.LAUNCHER_STATE, 0L);
    }

    public static void launching(String versionId) {
        push(DiscordPresenceText.launchingDetails(versionId),
                DiscordPresenceText.stateFor(versionId), 0L);
    }

    /** Runs in the game process: publishes the handoff written by the launcher. */
    public static void enterGame(Context context) {
        if (sAppContext == null) sAppContext = context.getApplicationContext();
        if (!LauncherPreferences.PREF_DISCORD_RPC) return;

        DiscordPresenceState.Pending pending = DiscordPresenceState.readPending();
        long start = pending != null && pending.startEpochSeconds > 0
                ? pending.startEpochSeconds
                : System.currentTimeMillis() / 1000L;
        if (pending != null) {
            push(pending.details, pending.state, start);
        } else {
            push("Playing Minecraft", DiscordPresenceText.LAUNCHER_STATE, start);
        }
        DiscordPresenceState.clearPending();
    }

    public static void clear() {
        final Context app = sAppContext;
        sLastDetails = null;
        sLastState = null;
        sLastStart = 0L;
        if (app == null) return;
        EXECUTOR.execute(() -> {
            if (!sSdkOk) return;
            DiscordPresenceBridge.nativeClear();
        });
    }

    public static void shutdown() {
        EXECUTOR.execute(() -> {
            if (!sSdkOk) return;
            DiscordPresenceBridge.nativeShutdown();
            sSdkOk = false;
            sSdkFailed = false;
            sLastDetails = null;
            sLastState = null;
            sLastStart = 0L;
        });
    }

    /** Forces a fresh connection, used by the settings screen. */
    public static void reconnect() {
        final Context app = sAppContext;
        if (app == null) return;
        EXECUTOR.execute(() -> {
            if (sSdkOk) DiscordPresenceBridge.nativeShutdown();
            sSdkOk = false;
            sSdkFailed = false;
            sLastDetails = null;
            sLastState = null;
            sLastStart = 0L;
            if (ensureSdk(app)) inLauncherInternal();
        });
    }

    public static boolean isConnected() {
        return sSdkOk && DiscordPresenceBridge.load() && DiscordPresenceBridge.nativeIsReady();
    }

    // ── internals ──

    private static void push(String details, String state, long startEpochSeconds) {
        if (!LauncherPreferences.PREF_DISCORD_RPC) return;
        final Context app = sAppContext;
        if (app == null) return;

        final String safeDetails = DiscordPresenceText.sanitize(details);
        final String safeState = DiscordPresenceText.sanitize(state);
        final long start = startEpochSeconds;

        if (equals(safeDetails, sLastDetails) && equals(safeState, sLastState)
                && start == sLastStart) {
            return;
        }
        sLastDetails = safeDetails;
        sLastState = safeState;
        sLastStart = start;

        EXECUTOR.execute(() -> {
            if (!ensureSdk(app)) return;
            DiscordPresenceBridge.nativeSetPresence(safeDetails, safeState,
                    DiscordPresenceText.LARGE_IMAGE_KEY, DiscordPresenceText.LARGE_IMAGE_TEXT,
                    start);
        });
    }

    private static void inLauncherInternal() {
        String details = DiscordPresenceText.LAUNCHER_DETAILS;
        String state = DiscordPresenceText.LAUNCHER_STATE;
        sLastDetails = details;
        sLastState = state;
        sLastStart = 0L;
        DiscordPresenceBridge.nativeSetPresence(details, state,
                DiscordPresenceText.LARGE_IMAGE_KEY, DiscordPresenceText.LARGE_IMAGE_TEXT, 0L);
    }

    private static synchronized boolean ensureSdk(Context app) {
        if (sSdkOk) return true;
        if (sSdkFailed) return false;
        if (app == null) return false;

        String applicationId = BuildConfig.DISCORD_APP_ID;
        if (applicationId == null || applicationId.isEmpty() || "0".equals(applicationId)) {
            Log.i(TAG, "no Discord application id configured");
            sSdkFailed = true;
            return false;
        }

        if (!DiscordSdkBootstrap.initialize(app) || !DiscordPresenceBridge.load()) {
            sSdkFailed = true;
            return false;
        }
        if (!DiscordPresenceBridge.nativeInit(applicationId, BuildConfig.VERSION_NAME)) {
            sSdkFailed = true;
            return false;
        }
        sSdkOk = true;
        Log.i(TAG, "Discord Rich Presence ready");
        return true;
    }

    private static boolean equals(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
