package net.kdt.pojavlaunch.discord;

import android.app.Activity;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Boots the Discord Social SDK's own Java transport.
 *
 * <p>{@code discord_partner_sdk.aar} ships a small support class
 * ({@code com.discord.socialsdk.DiscordSocialSdkInit}). Its public entry point
 * is {@code setEngineActivity(Activity)}: it stores the activity, initialises
 * the WebRTC {@code ContextUtils} with the application context and calls the
 * native {@code nativeSetContext}. The class initialiser loads
 * {@code libdiscord_partner_sdk.so}.
 *
 * <p>The signatures are not part of a documented Java API, so they are invoked
 * reflectively: a mismatch must degrade to "no presence", never to a compile
 * error or a crash.
 */
final class DiscordSdkBootstrap {

    private static final String TAG = "DiscordPresence";
    private static final String SDK_INIT_CLASS = "com.discord.socialsdk.DiscordSocialSdkInit";

    private static volatile boolean sSdkClassLoaded;

    private DiscordSdkBootstrap() {}

    /**
     * Forces the SDK class initialiser to run, which is what loads
     * {@code libdiscord_partner_sdk.so}. Safe to call before an Activity exists.
     */
    static synchronized boolean load() {
        if (sSdkClassLoaded) return true;
        try {
            // Referencing the class runs <clinit> -> System.loadLibrary().
            Class.forName(SDK_INIT_CLASS);
            sSdkClassLoaded = true;
        } catch (Throwable t) {
            Log.w(TAG, "Discord SDK class could not be loaded", t);
        }
        return sSdkClassLoaded;
    }

    /**
     * Registers the host Activity and initialises the SDK's Android context.
     * Must succeed before {@code Discord_Client_UpdateRichPresence} is called: the SDK
     * binds the Discord app's RPC service through this activity.
     */
    static boolean attachActivity(Activity activity) {
        if (activity == null || !load()) return false;
        try {
            Class<?> init = Class.forName(SDK_INIT_CLASS);
            return invoke(init, new String[]{"setEngineActivity"}, activity);
        } catch (Throwable ignored) {
            // Without it Rich Presence simply stays off.
            return false;
        }
    }

    private static boolean invoke(Class<?> type, String[] names, Object argument) {
        Object instance = null;
        for (Method method : type.getDeclaredMethods()) {
            if (!matches(method.getName(), names)) continue;

            Class<?>[] params = method.getParameterTypes();
            if (params.length != 1) continue;
            if (!params[0].isInstance(argument)) continue;

            try {
                method.setAccessible(true);
                Object target = null;
                if (!Modifier.isStatic(method.getModifiers())) {
                    if (instance == null) instance = newInstance(type);
                    if (instance == null) continue;
                    target = instance;
                }
                method.invoke(target, argument);
                Log.i(TAG, "SDK bootstrap called " + method.getName());
                return true;
            } catch (Throwable t) {
                Log.w(TAG, "SDK bootstrap " + method.getName() + " failed", t);
            }
        }
        return false;
    }

    private static Object newInstance(Class<?> type) {
        try {
            java.lang.reflect.Constructor<?> ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean matches(String name, String[] names) {
        for (String candidate : names) {
            if (candidate.equals(name)) return true;
        }
        return false;
    }
}
