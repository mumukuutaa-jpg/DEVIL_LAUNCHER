package net.kdt.pojavlaunch.discord;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import net.kdt.pojavlaunch.BuildConfig;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Single owner of the Discord Rich Presence connection.
 *
 * <p>Only one process at a time publishes presence: the launcher process shows
 * the launcher card, and the game process takes over while a session runs.
 * Within a process all SDK calls happen on one daemon thread so ordering is
 * guaranteed, and the connection is only opened after an Activity has been
 * attached (the SDK binds the Discord app's RPC service through it).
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
    private static volatile boolean sActivityAttached;
    private static volatile String sLastDetails;
    private static volatile String sLastState;
    private static volatile long sLastStart;
    private static volatile long sStartEpoch;

    private DiscordPresenceManager() {}

    /** Called once per process, from Application.onCreate. Does not touch the SDK. */
    public static void init(Context context) {
        sAppContext = context.getApplicationContext();
    }

    /**
     * The SDK binds the Discord app's RPC service through the host Activity, so
     * a live Activity must be registered before any connection is attempted.
     */
    public static void attachActivity(Activity activity) {
        if (activity == null) return;
        if (sAppContext == null) sAppContext = activity.getApplicationContext();
        if (DiscordSdkBootstrap.attachActivity(activity)) {
            sActivityAttached = true;
            // A previous attempt may have failed before the transport was ready.
            sSdkFailed = false;
            // Let the next push re-send the same card now that the SDK is ready.
            sLastDetails = null;
        }
    }

    public static void inLauncher() {
        push(DiscordPresenceText.LAUNCHER_DETAILS, DiscordPresenceText.LAUNCHER_STATE, 0L);
    }

    /** Runs in the game process: starts the session timer and shows the fallback text. */
    public static void enterGame(Context context) {
        if (sAppContext == null) sAppContext = context.getApplicationContext();
        if (!LauncherPreferences.PREF_DISCORD_RPC) return;
        if (sStartEpoch <= 0) sStartEpoch = System.currentTimeMillis() / 1000L;
        push("Playing Minecraft", DiscordPresenceText.LAUNCHER_STATE, sStartEpoch);
    }

    /** Called once the resolved version id is known, still inside the game process. */
    public static void playing(String versionId) {
        if (sStartEpoch <= 0) sStartEpoch = System.currentTimeMillis() / 1000L;
        push(DiscordPresenceText.playingDetails(versionId),
                DiscordPresenceText.stateFor(versionId), sStartEpoch);
    }

    public static void clear() {
        final Context app = sAppContext;
        sLastDetails = null;
        sLastState = null;
        sLastStart = 0L;
        sStartEpoch = 0L;
        if (app == null) return;
        EXECUTOR.execute(() -> {
            if (!sSdkOk) return;
            DiscordPresenceBridge.nativeClear();
        });
    }

    public static void shutdown() {
        EXECUTOR.execute(DiscordPresenceManager::shutdownInternal);
    }

    /** Release the launcher's connection before starting the separate game process. */
    public static void shutdownThen(Runnable afterShutdown) {
        Handler main = new Handler(Looper.getMainLooper());
        AtomicBoolean continued = new AtomicBoolean(false);
        Runnable continueOnce = () -> {
            if (continued.compareAndSet(false, true)) afterShutdown.run();
        };
        // Discord must never prevent the game itself from starting if its SDK stalls.
        main.postDelayed(() -> {
            if (!continued.get()) Log.w(TAG, "Discord handoff timed out");
            continueOnce.run();
        }, 3000L);
        EXECUTOR.execute(() -> {
            try {
                shutdownInternal();
            } catch (Throwable t) {
                Log.w(TAG, "Discord handoff shutdown failed", t);
            } finally {
                main.post(continueOnce);
            }
        });
    }

    private static void shutdownInternal() {
        try {
            if (sSdkOk) DiscordPresenceBridge.nativeShutdown();
        } finally {
            sSdkOk = false;
            sSdkFailed = false;
            sLastDetails = null;
            sLastState = null;
            sLastStart = 0L;
            sStartEpoch = 0L;
        }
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
            if (ensureSdk()) inLauncherInternal();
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
            // The SDK's Connect() binds the Discord app's RPC service through
            // the registered host Activity, so refuse to start without one.
            if (!sActivityAttached) {
                Log.i(TAG, "no activity attached; presence deferred");
                return;
            }
            if (!ensureSdk()) return;
            DiscordPresenceBridge.nativeConnect();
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
        if (sActivityAttached) DiscordPresenceBridge.nativeConnect();
        DiscordPresenceBridge.nativeSetPresence(details, state,
                DiscordPresenceText.LARGE_IMAGE_KEY, DiscordPresenceText.LARGE_IMAGE_TEXT, 0L);
    }

    private static synchronized boolean ensureSdk() {
        if (sSdkOk) return true;
        if (sSdkFailed) return false;
        if (!sActivityAttached) return false;

        String applicationId = BuildConfig.DISCORD_APP_ID;
        if (applicationId == null || applicationId.isEmpty() || "0".equals(applicationId)) {
            Log.i(TAG, "no Discord application id configured");
            sSdkFailed = true;
            return false;
        }

        if (!DiscordSdkBootstrap.load() || !DiscordPresenceBridge.load()) {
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
