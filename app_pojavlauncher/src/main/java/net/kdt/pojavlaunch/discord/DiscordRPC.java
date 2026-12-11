package net.kdt.pojavlaunch.discord;

import android.app.Activity;
import android.content.Context;
import android.util.Log;

/**
 * Discord Rich Presence bridge for DEVIL Launcher.
 *
 * <p>Thin static facade over the native {@code discord_jni} shared library
 * (see {@code app/src/main/cpp/discord_jni.c}), which drives the Discord
 * partner SDK's C API ({@code cdiscord.h}). The partner SDK ships in
 * {@code discord_partner_sdk.aar}: its Java classes live in
 * {@code com.discord.socialsdk}, its native library {@code libdiscord_partner_sdk.so}
 * and its Prefab package (headers + prebuilt lib) are consumed by the CMake
 * build ({@code find_package(discord_partner_sdk)}).</p>
 *
 * <p>Usage:</p>
 * <pre>
 *   // once an {@link Activity} is available (launcher + game process):
 *   DiscordRPC.init(activity, DiscordRPC.APPLICATION_ID);
 *   // home screen:
 *   DiscordRPC.updatePresence("In Launcher Menu", "Idle", ...);
 *   // game session:
 *   DiscordRPC.updatePresence("Playing Minecraft 1.21", "In Game", ...);
 * </pre>
 *
 * <p>All entry points are non-throwing: Rich Presence is cosmetic and must
 * never take the launcher down, even if a native library fails to load.</p>
 */
public final class DiscordRPC {
    private static final String TAG = "DiscordRPC";

    /** DEVIL Launcher's Discord application id. */
    public static final long APPLICATION_ID = 1580471845159964715L;

    /** True once both native libraries are loaded. */
    private static boolean sLibsLoaded = false;
    /** True once {@link #nativeInit} has been run for this process. */
    private static boolean sInitialized = false;

    static {
        // Load the partner SDK first (libdiscord_jni.so links against it),
        // then our JNI bridge. Failures are contained so class initialization
        // itself can never throw.
        try {
            System.loadLibrary("discord_partner_sdk");
            sLibsLoaded = true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to load discord_partner_sdk", t);
        }
        try {
            System.loadLibrary("discord_jni");
            sLibsLoaded = true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to load discord_jni", t);
            sLibsLoaded = false;
        }
    }

    private DiscordRPC() {
    }

    /**
     * Initialize the Discord Rich Presence client for this process.
     *
     * <p>Must be called with an {@link Activity}: the partner SDK needs the
     * current engine activity ({@code DiscordSocialSdkInit.setEngineActivity})
     * before the native client is created. Safe to call repeatedly — the
     * engine activity is refreshed on every call while the native client is
     * only created once per process.</p>
     *
     * @param context the current activity (launcher or game activity)
     * @param appId   Discord application id, {@link #APPLICATION_ID}
     */
    public static synchronized void init(Context context, long appId) {
        if (!sLibsLoaded) return;
        try {
            if (context instanceof Activity) {
                // Loads/discovers the SDK context as a side effect of the
                // class initializer — must happen before nativeInit().
                com.discord.socialsdk.DiscordSocialSdkInit.setEngineActivity((Activity) context);
            } else {
                Log.w(TAG, "init() called without an Activity — engine activity not set");
            }
            if (sInitialized) return;
            nativeInit(appId);
            sInitialized = true;
        } catch (Throwable t) {
            Log.e(TAG, "Discord RPC init failed", t);
        }
    }

    /**
     * Publish (or replace) the current Rich Presence activity.
     *
     * @param details        first line, e.g. {@code "In Launcher Menu"} / {@code "Playing Minecraft 1.21"}
     * @param state          second line, e.g. {@code "Idle"} / {@code "In Game"}
     * @param largeImageKey  Discord asset key for the large image (may be empty)
     * @param largeImageText hover text for the large image (may be empty)
     * @param startTimestamp epoch <b>seconds</b> shown as the live elapsed timer;
     *                       {@code 0} omits the timer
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

    /** Clear the current Rich Presence activity. */
    public static synchronized void clearPresence() {
        if (!sLibsLoaded || !sInitialized) return;
        try {
            nativeClearPresence();
        } catch (Throwable t) {
            Log.e(TAG, "clearPresence failed", t);
        }
    }

    /** Stop the callback loop and destroy the native client. Idempotent. */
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

    // ── Native bridge (discord_jni.c) ───────────────────────────────────────

    private static native void nativeInit(long appId);

    private static native void nativeUpdatePresence(String details, String state,
                                                    String largeImageKey, String largeImageText,
                                                    long startTimestamp);

    private static native void nativeClearPresence();

    private static native void nativeShutdown();
}
