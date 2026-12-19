package net.kdt.pojavlaunch.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.R;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * DEVIL LAUNCHER PRO — lightweight 60Hz-friendly avatar thumbnail loader.
 *
 * <p>Replaces the old unbounded network decode in social screens with:</p>
 * <ul>
 *     <li>a bounded in-memory bitmap LRU,</li>
 *     <li>a small raw-byte disk cache under {@code cacheDir/devil_avatar_thumbs},</li>
 *     <li>downsampled decoding to the requested thumbnail size,</li>
 *     <li>in-flight request de-duplication and stale-target guards.</li>
 * </ul>
 *
 * <p>No Firebase/RPC state is touched; work happens on a small background pool
 * and is posted back to the main looper only when the target is still bound to
 * the same avatar key.</p>
 */
public final class AvatarThumbLoader {

    private static final int MAX_DISK_FILES = 220;
    private static final long MAX_DISK_BYTES = 6L * 1024L * 1024L;
    private static final int MAX_DOWNLOAD_BYTES = 512 * 1024;
    private static final int IO_BUFFER = 8 * 1024;
    private static final AtomicInteger DISK_WRITE_COUNTER = new AtomicInteger(0);
    private static final AtomicBoolean PRUNING = new AtomicBoolean(false);

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final LruCache<String, Bitmap> MEMORY_CACHE = createMemoryCache();
    private static final ExecutorService NET_POOL = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "devil-avatar-thumb");
        thread.setDaemon(true);
        thread.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
        return thread;
    });

    private static final Object PENDING_LOCK = new Object();
    private static final Map<String, List<Request>> PENDING = new HashMap<>();

    private AvatarThumbLoader() { }

    private static LruCache<String, Bitmap> createMemoryCache() {
        int maxKb = (int) Math.min(8L * 1024L,
                Math.max(1024L, Runtime.getRuntime().maxMemory() / 1024L / 16L));
        return new LruCache<String, Bitmap>(maxKb) {
            @Override
            protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
                return Math.max(1, (value.getRowBytes() * value.getHeight()) / 1024);
            }
        };
    }

    /**
     * Loads a Minecraft head thumbnail. Call from the main thread (e.g. adapter bind).
     *
     * @param target     AvatarView/ImageView to update
     * @param username   Minecraft username (sanitized internally)
     * @param sizePx     desired decoded square size in pixels (clamped 32..128)
     * @param fallbackRes drawable shown while loading or on failure
     */
    public static void loadMinecraftHead(@NonNull ImageView target,
                                         @Nullable String username,
                                         int sizePx,
                                         int fallbackRes) {
        int safeSize = Math.max(32, Math.min(128, sizePx));
        String clean = username == null ? "" : username.trim();
        if (TextUtils.isEmpty(clean)) {
            target.setTag(R.id.devil_thumb_key, null);
            target.setImageResource(fallbackRes);
            return;
        }
        String key = clean.toLowerCase(Locale.ROOT) + "@" + safeSize;
        target.setTag(R.id.devil_thumb_key, key);

        Bitmap cached = MEMORY_CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageResource(fallbackRes);
        Context appContext = target.getContext().getApplicationContext();
        enqueue(new Request(target, appContext, key, clean, safeSize));
    }

    /** Clears the bound key so a recycled target cannot receive an older callback. */
    public static void clear(@NonNull ImageView target) {
        target.setTag(R.id.devil_thumb_key, null);
    }

    private static void enqueue(@NonNull Request request) {
        boolean startDownload = false;
        synchronized (PENDING_LOCK) {
            List<Request> requests = PENDING.get(request.key);
            if (requests == null) {
                requests = new ArrayList<>(2);
                PENDING.put(request.key, requests);
                startDownload = true;
            }
            requests.add(request);
        }
        if (startDownload) {
            NET_POOL.execute(() -> process(request));
        }
    }

    private static void process(@NonNull Request first) {
        Bitmap bitmap = MEMORY_CACHE.get(first.key);
        if (bitmap != null && !bitmap.isRecycled()) {
            deliver(first.key, bitmap);
            return;
        }
        File diskFile = diskFileFor(first.appContext, first.key);
        byte[] bytes = readBytes(diskFile);
        boolean downloaded = false;
        if (bytes == null || bytes.length == 0) {
            bytes = download(first.username, first.sizePx);
            if (bytes != null && bytes.length > 0) {
                downloaded = true;
            }
        }
        if (bytes == null || bytes.length == 0) {
            finishPending(first.key);
            return;
        }
        bitmap = decodeThumbnail(bytes, first.sizePx);
        if (bitmap == null) {
            if (downloaded) {
                // Corrupt/unsupported payload: do not poison the disk cache.
                //noinspection ResultOfMethodCallIgnored
                diskFile.delete();
            }
            finishPending(first.key);
            return;
        }
        MEMORY_CACHE.put(first.key, bitmap);
        if (downloaded) {
            writeBytes(diskFile, bytes);
            maybePruneDisk(first.appContext);
        } else if (diskFile.exists()) {
            // Keep frequently-used avatars fresh for LRU pruning.
            //noinspection ResultOfMethodCallIgnored
            diskFile.setLastModified(System.currentTimeMillis());
        }
        deliver(first.key, bitmap);
    }

    private static void deliver(@NonNull String key, @NonNull Bitmap bitmap) {
        List<Request> requests;
        synchronized (PENDING_LOCK) {
            requests = PENDING.remove(key);
        }
        if (requests == null || requests.isEmpty()) return;
        MAIN.post(() -> {
            for (Request request : requests) {
                ImageView target = request.target.get();
                if (target == null) continue;
                Object boundKey = target.getTag(R.id.devil_thumb_key);
                if (key.equals(boundKey)) {
                    target.setImageBitmap(bitmap);
                }
            }
        });
    }

    private static void finishPending(@NonNull String key) {
        synchronized (PENDING_LOCK) {
            PENDING.remove(key);
        }
    }

    @Nullable
    private static byte[] download(@NonNull String username, int sizePx) {
        HttpURLConnection connection = null;
        try {
            String encoded = URLEncoder.encode(username, StandardCharsets.UTF_8.name());
            URL url = new URL("https://mc-heads.net/avatar/" + encoded + "/" + sizePx);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(4500);
            connection.setReadTimeout(6000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Devil-Launcher-Pro/1.0");
            connection.setRequestProperty("Accept", "image/png,image/*;q=0.8");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            int declared = connection.getContentLength();
            if (declared > MAX_DOWNLOAD_BYTES) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream(
                    declared > 0 ? declared : 16 * 1024);
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[IO_BUFFER];
                int total = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_DOWNLOAD_BYTES) return null;
                    out.write(buffer, 0, read);
                }
            }
            return out.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    @Nullable
    private static Bitmap decodeThumbnail(@NonNull byte[] bytes, int sizePx) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            int width = bounds.outWidth;
            int height = bounds.outHeight;
            if (width <= 0 || height <= 0) return null;

            int sample = 1;
            int maxSide = Math.max(width, height);
            while (maxSide / (sample * 2) >= sizePx) {
                sample *= 2;
            }

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
            if (decoded == null) return null;

            int decodedMax = Math.max(decoded.getWidth(), decoded.getHeight());
            if (decodedMax <= sizePx) return decoded;

            float scale = (float) sizePx / (float) decodedMax;
            int targetW = Math.max(1, Math.round(decoded.getWidth() * scale));
            int targetH = Math.max(1, Math.round(decoded.getHeight() * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true);
            if (scaled != decoded) decoded.recycle();
            return scaled;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @NonNull
    private static File diskFileFor(@NonNull Context context, @NonNull String key) {
        File dir = new File(context.getCacheDir(), "devil_avatar_thumbs");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return new File(dir, sha1(key) + ".img");
    }

    @Nullable
    private static byte[] readBytes(@NonNull File file) {
        if (!file.exists() || !file.isFile()) return null;
        long length = file.length();
        if (length <= 0L || length > MAX_DOWNLOAD_BYTES) return null;
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) length);
            byte[] buffer = new byte[IO_BUFFER];
            int read;
            int total = 0;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > MAX_DOWNLOAD_BYTES) return null;
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writeBytes(@NonNull File file, @NonNull byte[] bytes) {
        File parent = file.getParentFile();
        if (parent == null) return;
        if (!parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File tmp = new File(parent, file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
            out.flush();
        } catch (Throwable ignored) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(file);
        }
    }

    private static void maybePruneDisk(@NonNull Context context) {
        if ((DISK_WRITE_COUNTER.incrementAndGet() % 32) != 0) return;
        if (!PRUNING.compareAndSet(false, true)) return;
        File dir = new File(context.getCacheDir(), "devil_avatar_thumbs");
        NET_POOL.execute(() -> {
            try {
                pruneDir(dir);
            } finally {
                PRUNING.set(false);
            }
        });
    }

    private static void pruneDir(@NonNull File dir) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".img"));
        if (files == null || files.length == 0) return;
        long total = 0L;
        for (File f : files) total += f.length();
        if (files.length <= MAX_DISK_FILES && total <= MAX_DISK_BYTES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        int targetFiles = (int) (MAX_DISK_FILES * 0.75f);
        long targetBytes = (long) (MAX_DISK_BYTES * 0.75f);
        int count = files.length;
        for (File f : files) {
            if (count <= targetFiles && total <= targetBytes) break;
            long len = f.length();
            if (f.delete()) {
                count--;
                total -= len;
            }
        }
    }

    @NonNull
    private static String sha1(@NonNull String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Throwable ignored) {
            return Integer.toHexString(value.hashCode());
        }
    }

    private static final class Request {
        final WeakReference<ImageView> target;
        final Context appContext;
        final String key;
        final String username;
        final int sizePx;

        Request(@NonNull ImageView target, @NonNull Context appContext,
                @NonNull String key, @NonNull String username, int sizePx) {
            this.target = new WeakReference<>(target);
            this.appContext = appContext;
            this.key = key;
            this.username = username;
            this.sizePx = sizePx;
        }
    }
}
