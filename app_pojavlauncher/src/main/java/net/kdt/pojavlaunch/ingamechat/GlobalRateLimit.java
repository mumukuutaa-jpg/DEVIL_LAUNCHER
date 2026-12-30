package net.kdt.pojavlaunch.ingamechat;

import android.content.Context;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;

/** Local cross-process throttle only; a trusted authenticated backend must enforce abuse limits. */
public final class GlobalRateLimit {
    public static final long INTERVAL_MS = 2500;
    private GlobalRateLimit() { }
    public static synchronized boolean tryAcquire(@NonNull Context context, @NonNull String uid) {
        if (!uid.matches("[A-Za-z0-9_-]{1,100}")) return false;
        File dir = new File(context.getFilesDir(), "chat_rate_limit");
        if (!dir.isDirectory() && !dir.mkdirs()) return false;
        try (RandomAccessFile file = new RandomAccessFile(new File(dir, uid), "rw");
             FileLock ignored = file.getChannel().lock()) {
            long now = SystemClock.elapsedRealtime();
            long last = file.length() >= 8 ? file.readLong() : -1;
            if (last >= 0 && now >= last && now - last < INTERVAL_MS) return false;
            file.seek(0); file.writeLong(now);
            return true;
        } catch (Exception error) {
            android.util.Log.w("GlobalRateLimit", "Cannot enforce local send limit", error);
            return false;
        }
    }
}
