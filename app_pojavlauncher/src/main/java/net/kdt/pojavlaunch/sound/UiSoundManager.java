package net.kdt.pojavlaunch.sound;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.util.Log;

import net.kdt.pojavlaunch.R;

/** A small process-wide pool. Sounds that are not loaded yet are dropped, never queued. */
public final class UiSoundManager {
    public static final String PREFS = "devillauncher_settings";
    public static final String PREF_MUTED = "pref_sfx_muted";
    public static final String PREF_VOLUME = "pref_sfx_volume";
    private static final String LEGACY_ENABLED = "button_click_sounds";
    private static UiSoundManager instance;
    private final SharedPreferences prefs;
    private SoundPool pool;
    private int thudId;
    private volatile boolean thudReady;

    public static synchronized UiSoundManager getInstance(Context context) {
        if (instance == null) instance = new UiSoundManager(context.getApplicationContext());
        return instance;
    }

    private UiSoundManager(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains(PREF_MUTED) && prefs.contains(LEGACY_ENABLED)) {
            prefs.edit().putBoolean(PREF_MUTED, !prefs.getBoolean(LEGACY_ENABLED, true)).apply();
        }
        try {
            pool = new SoundPool.Builder().setMaxStreams(3)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
            pool.setOnLoadCompleteListener((p, id, status) -> {
                if (id == thudId) thudReady = status == 0;
            });
            thudId = pool.load(context, R.raw.sfx_thud, 1);
        } catch (RuntimeException e) {
            if (pool != null) pool.release();
            pool = null;
            Log.w("UiSoundManager", "Sound effects unavailable", e);
        }
    }

    public static float clampVolume(float volume) {
        if (Float.isNaN(volume)) return 0f;
        return Math.max(0f, Math.min(1f, volume));
    }
    public boolean isMuted() { return prefs.getBoolean(PREF_MUTED, false); }
    public void setMuted(boolean muted) { prefs.edit().putBoolean(PREF_MUTED, muted).apply(); }
    public float getVolume() { return clampVolume(prefs.getFloat(PREF_VOLUME, 0.45f)); }
    public void setVolume(float volume) { prefs.edit().putFloat(PREF_VOLUME, clampVolume(volume)).apply(); }
    public void playThud() { play(thudId, thudReady); }
    private void play(int id, boolean ready) {
        if (pool == null || !ready || isMuted()) return;
        float volume = getVolume();
        if (volume <= 0f) return;
        try { pool.play(id, volume, volume, 1, 0, 1f); }
        catch (RuntimeException e) { Log.w("UiSoundManager", "Could not play sound", e); }
    }

}
