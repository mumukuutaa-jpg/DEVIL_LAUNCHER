package net.kdt.pojavlaunch.recorder;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.media.projection.MediaProjectionConfig;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import net.kdt.pojavlaunch.R;

import java.lang.ref.WeakReference;

/** The game-process entry point for the consent-based screen recorder. */
public final class RecorderManager {
    public static final int REQUEST_CAPTURE = 7392;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> host = new WeakReference<>(null);
    private static View watermark;
    private static volatile boolean active;

    private RecorderManager() { }

    public static void toggle(Activity activity) {
        if (!RecorderAvailability.isAvailable()) {
            if (active) stopRecording(activity);
            Toast.makeText(activity, "In-Game Recorder · Coming Soon 🔜", Toast.LENGTH_SHORT).show();
            return;
        }
        if (active) {
            stopRecording(activity);
            return;
        }
        try {
            MediaProjectionManager projection = (MediaProjectionManager)
                    activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (projection == null) throw new IllegalStateException("Screen capture is unavailable");
            Intent consent = Build.VERSION.SDK_INT >= 34
                    ? projection.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                    : projection.createScreenCaptureIntent();
            activity.startActivityForResult(consent, REQUEST_CAPTURE);
        } catch (RuntimeException error) {
            Toast.makeText(activity, "Could not request screen capture permission.", Toast.LENGTH_LONG).show();
        }
    }

    public static void onPermissionResult(Activity activity, String profileName, int resultCode, Intent data) {
        if (!RecorderAvailability.isAvailable()) {
            Toast.makeText(activity, "In-Game Recorder · Coming Soon 🔜", Toast.LENGTH_SHORT).show();
            return;
        }
        if (resultCode != Activity.RESULT_OK || data == null) {
            Toast.makeText(activity, "Screen recording permission was not granted.", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            // The image is part of the game window so capture includes the logo.
            // Stop recording when the game loses foreground to keep it visible.
            net.kdt.pojavlaunch.remote.FirebaseSocialManager.Identity identity =
                    net.kdt.pojavlaunch.remote.FirebaseSocialManager.existingIdentityForProfile(activity, profileName);
            if (identity == null || !isWatermarkRemoved(activity, identity.uid)) attachWatermark(activity);
            host = new WeakReference<>(activity);
            active = true;
            Intent service = new Intent(activity, RecordingService.class)
                    .setAction(RecordingService.ACTION_START)
                    .putExtra(RecordingService.EXTRA_RESULT_CODE, resultCode)
                    .putExtra(RecordingService.EXTRA_RESULT_DATA, data);
            ContextCompat.startForegroundService(activity, service);
        } catch (RuntimeException error) {
            active = false;
            removeWatermark();
            Toast.makeText(activity, "Could not start screen recording.", Toast.LENGTH_LONG).show();
        }
    }

    public static void stopRecording(Context context) {
        if (!active) return;
        try {
            context.startService(new Intent(context, RecordingService.class).setAction(RecordingService.ACTION_STOP));
        } catch (RuntimeException error) {
            context.stopService(new Intent(context, RecordingService.class));
            finished("Recording stopped unexpectedly.");
        }
    }

    public static boolean isActive() { return active; }

    static void finished(String message) {
        MAIN.post(() -> {
            active = false;
            removeWatermark();
            Activity activity = host.get();
            if (activity != null && !activity.isFinishing()) {
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
            }
            host.clear();
        });
    }

    /** Locally cached only after an acknowledged server entitlement. Missing identity means watermarked. */
    @SuppressWarnings("deprecation")
    private static boolean isWatermarkRemoved(Context context, String uid) {
        return context.getSharedPreferences("recorder_prefs", Context.MODE_MULTI_PROCESS)
                .getBoolean("watermark_removed_" + uid, false);
    }

    public static void cacheWatermarkEntitlement(Context context, String uid, boolean removed) {
        context.getSharedPreferences("recorder_prefs", Context.MODE_PRIVATE).edit()
                .putBoolean("watermark_removed_" + uid, removed).apply();
    }

    private static void attachWatermark(Activity activity) {
        removeWatermark();
        ImageView logo = new ImageView(activity);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setAlpha(.82f);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int dp = Math.round(42 * activity.getResources().getDisplayMetrics().density);
        int margin = Math.round(12 * activity.getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp, dp, Gravity.TOP | Gravity.RIGHT);
        lp.setMargins(margin, margin, margin, margin);
        FrameLayout decor = activity.findViewById(android.R.id.content);
        if (decor == null) throw new IllegalStateException("Game window is unavailable");
        decor.addView(logo, lp);
        watermark = logo;
    }

    private static void removeWatermark() {
        if (watermark != null && watermark.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) watermark.getParent()).removeView(watermark);
        }
        watermark = null;
    }
}
