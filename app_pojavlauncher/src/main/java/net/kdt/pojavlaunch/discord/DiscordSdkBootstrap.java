package net.kdt.pojavlaunch.discord;

import android.app.Activity;
import android.content.Context;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Boots the Discord Social SDK's own Java transport.
 *
 * <p>{@code discord_partner_sdk.aar} ships a small support jar
 * ({@code com.discord.socialsdk.DiscordSocialSdkInit}) that loads the native
 * library and hands it the Android context. Its exact signatures are not part
 * of any public Java API, so this calls them reflectively: a mismatch must
 * degrade to "no presence", never to a compile error or a crash.
 */
final class DiscordSdkBootstrap {

    private static final String TAG = "DiscordPresence";
    private static final String SDK_INIT_CLASS = "com.discord.socialsdk.DiscordSocialSdkInit";

    private static volatile boolean sTried;

    private DiscordSdkBootstrap() {}

    static synchronized boolean initialize(Context context) {
        if (sTried) return true;
        try {
            System.loadLibrary("discord_partner_sdk");
        } catch (Throwable t) {
            Log.w(TAG, "System.loadLibrary(discord_partner_sdk) failed", t);
            return false;
        }

        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        try {
            Class<?> init = Class.forName(SDK_INIT_CLASS);
            boolean called = invoke(init, new String[]{"initialize"}, app);
            if (!called) {
                // Without ContextUtils.initialize()/nativeSetContext() a later
                // Connect() would talk to a half-initialised SDK. Refuse instead.
                Log.w(TAG, "no usable initialize(Context) in " + SDK_INIT_CLASS);
                return false;
            }
            sTried = true;
        } catch (Throwable t) {
            Log.w(TAG, "Discord SDK bootstrap failed", t);
        }
        return sTried;
    }

    /** Lets the SDK resolve dialogs/foreground services against a live activity. */
    static boolean attachActivity(Activity activity) {
        if (activity == null) return false;
        try {
            Class<?> init = Class.forName(SDK_INIT_CLASS);
            return invoke(init, new String[]{"setEngineActivity"}, activity);
        } catch (Throwable ignored) {
            // Optional by design: without it Rich Presence simply stays off.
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
