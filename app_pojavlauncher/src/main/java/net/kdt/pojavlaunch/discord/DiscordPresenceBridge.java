package net.kdt.pojavlaunch.discord;

import android.util.Log;

/**
 * Raw JNI entry points of {@code libdiscord_presence.so}.
 *
 * <p>The native side talks to the Discord Social SDK C API. It is loaded only
 * after {@link DiscordSdkBootstrap} has loaded the SDK's own library, because
 * the SDK resolves its Android transport classes through JNI.
 */
final class DiscordPresenceBridge {

    private static final String TAG = "DiscordPresence";
    private static volatile boolean sLoaded;

    private DiscordPresenceBridge() {}

    static synchronized boolean load() {
        if (sLoaded) return true;
        try {
            System.loadLibrary("discord_presence");
            sLoaded = true;
        } catch (Throwable t) {
            Log.w(TAG, "could not load libdiscord_presence", t);
        }
        return sLoaded;
    }

    static native boolean nativeInit(String applicationId, String launcherVersion);
    static native void nativeConnect();
    static native boolean nativeSetPresence(String details, String state,
                                            String largeImage, String largeText,
                                            long startEpochSeconds);
    static native void nativeClear();
    static native boolean nativeIsReady();
    static native void nativeShutdown();
}
