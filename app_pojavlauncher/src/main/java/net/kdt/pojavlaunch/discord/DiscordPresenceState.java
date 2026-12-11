package net.kdt.pojavlaunch.discord;

import android.content.Context;
import android.content.SharedPreferences;

import net.kdt.pojavlaunch.prefs.LauncherPreferences;

/**
 * Cross-process handoff of the presence that should be shown once the game
 * process is up. The launcher writes it before starting {@code MainActivity},
 * the game process reads it in {@code onCreate}.
 *
 * <p>Only the same two strings the launcher would otherwise send are stored -
 * no account name, no server address.
 */
public final class DiscordPresenceState {

    private static final String KEY_DETAILS = "discord_rpc_pending_details";
    private static final String KEY_STATE = "discord_rpc_pending_state";
    private static final String KEY_START = "discord_rpc_pending_start";

    private DiscordPresenceState() {}

    public static void writePending(String details, String state, long startEpochSeconds) {
        SharedPreferences prefs = LauncherPreferences.DEFAULT_PREF;
        if (prefs == null) return;
        prefs.edit()
                .putString(KEY_DETAILS, details)
                .putString(KEY_STATE, state)
                .putLong(KEY_START, startEpochSeconds)
                .commit();
    }

    public static Pending readPending() {
        SharedPreferences prefs = LauncherPreferences.DEFAULT_PREF;
        if (prefs == null) return null;
        String details = prefs.getString(KEY_DETAILS, null);
        if (details == null) return null;
        return new Pending(details, prefs.getString(KEY_STATE, null),
                prefs.getLong(KEY_START, 0L));
    }

    public static void clearPending() {
        SharedPreferences prefs = LauncherPreferences.DEFAULT_PREF;
        if (prefs == null) return;
        prefs.edit()
                .remove(KEY_DETAILS)
                .remove(KEY_STATE)
                .remove(KEY_START)
                .commit();
    }

    public static final class Pending {
        public final String details;
        public final String state;
        public final long startEpochSeconds;

        Pending(String details, String state, long startEpochSeconds) {
            this.details = details;
            this.state = state;
            this.startEpochSeconds = startEpochSeconds;
        }
    }
}
