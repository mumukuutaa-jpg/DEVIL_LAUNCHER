package net.kdt.pojavlaunch.recorder;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Foreground capture service. Only the video is recorded; microphone audio is not requested. */
public final class RecordingService extends Service {
    static final String ACTION_START = "net.kdt.pojavlaunch.recorder.START";
    static final String ACTION_STOP = "net.kdt.pojavlaunch.recorder.STOP";
    static final String EXTRA_RESULT_CODE = "capture_result_code";
    static final String EXTRA_RESULT_DATA = "capture_result_data";
    private static final String CHANNEL = "screen_recording";
    private static final int NOTIFICATION_ID = 7813;
    private HandlerThread workerThread;
    private Handler worker;
    private MediaProjection projection;
    private VirtualDisplay display;
    private MediaRecorder recorder;
    private File pendingFile, outputFile;
    private boolean started, finishing;

    @Override public void onCreate() {
        super.onCreate();
        workerThread = new HandlerThread("ScreenRecorder");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
    }

    @Override public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            worker.post(() -> finishCapture(true, null));
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(intent.getAction())) return START_NOT_STICKY;
        if (!RecorderAvailability.isAvailable()) {
            RecorderManager.finished("In-Game Recorder · Coming Soon 🔜");
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            Notification notification = notification();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else startForeground(NOTIFICATION_ID, notification);
            int result = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED);
            Intent data = intent.getParcelableExtra(EXTRA_RESULT_DATA);
            if (result != Activity.RESULT_OK || data == null) throw new IllegalStateException("Screen capture permission was not granted");
            worker.post(() -> startCapture(result, data));
        } catch (RuntimeException error) {
            Log.w("RecordingService", "Could not start recording", error);
            RecorderManager.finished("Recording could not start. Check capture permissions.");
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Screen recording", NotificationManager.IMPORTANCE_LOW));
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, RecordingService.class).setAction(ACTION_STOP), flags);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.notif_icon).setContentTitle("Screen recording")
                .setContentText("Recording game video · tap Stop to save")
                .setOngoing(true).setOnlyAlertOnce(true)
                .addAction(android.R.drawable.ic_media_pause, "Stop", stop).build();
    }

    @SuppressWarnings("deprecation")
    private void startCapture(int resultCode, Intent data) {
        if (finishing || started) return;
        try {
            File folder = new File(Tools.getPojavStorageRoot(this), "launcher/recordings");
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IllegalStateException("Cannot create recordings folder");
            String name = "recording_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date());
            pendingFile = new File(folder, name + ".pending.mp4");
            outputFile = new File(folder, name + ".mp4");
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm == null) throw new IllegalStateException("Display unavailable");
            DisplayMetrics metrics = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(metrics);
            int w = Math.max(2, metrics.widthPixels), h = Math.max(2, metrics.heightPixels);
            float scale = Math.min(1f, 1280f / Math.max(w, h));
            w = Math.max(2, ((int) (w * scale)) & ~1);
            h = Math.max(2, ((int) (h * scale)) & ~1);
            recorder = new MediaRecorder();
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setVideoSize(w, h);
            recorder.setVideoFrameRate(30);
            recorder.setVideoEncodingBitRate(6000000);
            recorder.setOutputFile(pendingFile.getAbsolutePath());
            recorder.prepare();
            MediaProjectionManager pm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            if (pm == null) throw new IllegalStateException("Screen capture unavailable");
            projection = pm.getMediaProjection(resultCode, data);
            if (projection == null) throw new IllegalStateException("Screen capture permission expired");
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { worker.post(() -> finishCapture(true, null)); }
            }, worker);
            display = projection.createVirtualDisplay("DevilRecording", w, h, metrics.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, recorder.getSurface(), null, worker);
            if (display == null) throw new IllegalStateException("Could not create capture display");
            recorder.start();
            started = true;
        } catch (Exception error) {
            Log.w("RecordingService", "Recording failed", error);
            finishCapture(false, "Recording failed to start. Check storage and screen capture permissions.");
        }
    }

    private void finishCapture(boolean save, @Nullable String error) {
        if (finishing) return;
        finishing = true;
        boolean saved = false;
        if (recorder != null) {
            if (started && save) {
                try { recorder.stop(); saved = true; }
                catch (RuntimeException failure) { Log.w("RecordingService", "Could not save recording", failure); }
            }
            try { recorder.reset(); recorder.release(); } catch (RuntimeException ignored) { }
            recorder = null;
        }
        if (display != null) { display.release(); display = null; }
        if (projection != null) { projection.stop(); projection = null; }
        boolean finalized = saved;
        if (saved && pendingFile != null && outputFile != null) {
            finalized = pendingFile.renameTo(outputFile);
        }
        if (!saved && pendingFile != null && pendingFile.exists()) pendingFile.delete();
        String message = error != null ? error : finalized ? "Saved to launcher/recordings/" + outputFile.getName()
                : saved ? "Saved with pending filename: " + pendingFile.getName()
                : "Recording could not be saved. Try recording for longer.";
        RecorderManager.finished(message);
        stopForeground(true);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (worker != null && !finishing) worker.post(() -> finishCapture(true, null));
        if (workerThread != null) workerThread.quitSafely();
        super.onDestroy();
    }

    @Nullable @Override public IBinder onBind(Intent intent) { return null; }
}
