package net.kdt.pojavlaunch.recorder;

import android.content.Context;
import android.util.Log;

public class RecorderManager {
    private static final String TAG = "RecorderManager";
    private static boolean isRecording = false;

    public static void startRecording(Context ctx) {
        if (isRecording) {
            stopRecording(ctx);
            return;
        }
        isRecording = true;
        Log.i(TAG, "Recording started");

        boolean watermarkRemoved = ctx.getSharedPreferences("recorder_prefs", Context.MODE_PRIVATE)
                .getBoolean("watermark_removed", false);

        if (!watermarkRemoved) {
            Log.i(TAG, "Applying launcher-logo watermark...");
            // TODO: Apply watermark to recording stream
        }
    }

    public static void stopRecording(Context ctx) {
        if (!isRecording) return;
        isRecording = false;
        Log.i(TAG, "Recording stopped. Saved to /sdcard/games/Amethyst/recordings/");
    }

    public static boolean removeWatermark(Context ctx) {
        if (net.kdt.pojavlaunch.coins.CoinsManager.spendCoins(ctx, 30000)) {
            ctx.getSharedPreferences("recorder_prefs", Context.MODE_PRIVATE)
                    .edit().putBoolean("watermark_removed", true).apply();
            return true;
        }
        return false;
    }
}
