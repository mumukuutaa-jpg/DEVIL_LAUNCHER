package net.kdt.pojavlaunch.discord;

import android.app.Activity;
import android.content.Context;
import android.util.Log;

/**
 * Discord Rich Presence bridge for DEVIL Launcher.
 *
 * <p>The Social SDK is initialized with the current Android activity before
 * the native client starts. Presence changes are queued by the JNI bridge
 * until Discord reports the client ready, so early launcher/game updates are
 * not lost during the asynchronous connection handshake.</p>
 *
 * <p>All entry points are non-throwing: Rich Presence is cosmetic and must
 * never take the launcher down, even if a native library or Discord is absent.</p>
 */
public final class DiscordRPC {
    private static final String TAG = "DiscordRPC";

    /** DEVIL Launcher's Discord application id, already registered for the SDK. */
    public static final long APPLICATION_ID = 1580471845159964715L;

    private static final boolean sLibsLoaded;
    private static boolean sInitialized;

    static {
        boolean partnerSdkLoaded = false;
        boolean bridgeLoaded = false;
        try {
            System.loadLibrary("discord_partner_sdk");
            partnerSdkLoaded = true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to load discord_partner_sdk", t);
        }
        try {
            System.loadLibrary("discord_jni");
            bridgeLoaded = true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to load discord_jni", t);
        }
        sLibsLoaded = partnerSdkLoaded && bridgeLoaded;
    }

    private DiscordRPC() { }

    /** Initialize Rich Presence for this Android process. Safe to call again on recreation. */
    public static synchronized void init(Context context, long appId) {
        if (!sLibsLoaded) return;
        if (!(context instanceof Activity)) {
            Log.w(TAG, "init() requires an Activity so the Discord Social SDK can bind its context");
            return;
        }

        try {
            // The SDK's initializer also loads its Android context and JNI
            // glue. It must run before our C client is created/connected.
            com.discord.socialsdk.DiscordSocialSdkInit.setEngineActivity((Activity) context);
            if (sInitialized) return;
            sInitialized = nativeInit(appId);
            if (!sInitialized) Log.e(TAG, "Discord native client could not start");
        } catch (Throwable t) {
            Log.e(TAG, "Discord RPC init failed", t);
        }
    }

    /**
     * Publish (or replace) the current Rich Presence activity. The native
     * side retains only the latest request and sends it when Discord is ready.
     *
     * @param details first line of the activity
     * @param state second line of the activity
     * @param largeImageKey Discord application asset key (may be empty)
     * @param largeImageText hover text for the large image (may be empty)
     * @param startTimestamp epoch seconds shown as the elapsed timer; zero omits it
     */
    public static synchronized void updatePresence(String details, String state,
                                                   String largeImageKey, String largeImageText,
                                                   long startTimestamp) {
        if (!sLibsLoaded || !sInitialized) return;
        try {
            nativeUpdatePresence(details, state, largeImageKey, largeImageText, startTimestamp);
        } catch (Throwable t) {
            Log.e(TAG, "updatePresence failed", t);
        }
    }

    public static synchronized void clearPresence() {
        if (!sLibsLoaded || !sInitialized) return;
        try {
            nativeClearPresence();
        } catch (Throwable t) {
            Log.e(TAG, "clearPresence failed", t);
        }
    }

    /** Stop the callback loop and destroy this process's native client. Idempotent. */
    public static synchronized void shutdown() {
        if (!sLibsLoaded || !sInitialized) return;
        try {
            nativeShutdown();
        } catch (Throwable t) {
            Log.e(TAG, "shutdown failed", t);
        } finally {
            sInitialized = false;
        }
    }

    private static native boolean nativeInit(long appId);

    private static native void nativeUpdatePresence(String details, String state,
                                                    String largeImageKey, String largeImageText,
                                                    long startTimestamp);

    private static native void nativeClearPresence();

    private static native void nativeShutdown();
}
