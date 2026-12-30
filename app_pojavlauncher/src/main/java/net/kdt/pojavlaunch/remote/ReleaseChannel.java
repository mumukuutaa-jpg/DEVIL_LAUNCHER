package net.kdt.pojavlaunch.remote;

import android.content.Context;
import org.json.JSONObject;

/** Reads optional channels within the existing /update object; never changes the endpoint. */
public enum ReleaseChannel {
    STABLE("stable"), BETA("beta");
    public static final String PREF_KEY = "pref_release_channel";
    public final String key;
    ReleaseChannel(String key) { this.key=key; }
    public static ReleaseChannel fromKey(String value) { return "beta".equalsIgnoreCase(value) ? BETA : STABLE; }
    public static ReleaseChannel fromContext(Context context) {
        if (context == null) return STABLE;
        return fromKey(context.getSharedPreferences("devillauncher_settings", Context.MODE_PRIVATE)
                .getString(PREF_KEY, "stable"));
    }
    /** Beta falls back to stable; the legacy flat update record remains supported. */
    public JSONObject select(JSONObject update) {
        if (update == null) return new JSONObject();
        JSONObject channels=update.optJSONObject("channels");
        if (channels == null) channels=update;
        JSONObject selected=channels.optJSONObject(key);
        if (selected != null) return selected;
        JSONObject stable=channels.optJSONObject("stable");
        return stable != null ? stable : update;
    }
}
