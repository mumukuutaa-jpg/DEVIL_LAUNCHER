package net.kdt.pojavlaunch.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;

import androidx.annotation.NonNull;

import net.kdt.pojavlaunch.R;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shared Minecraft head loader used by the friends roster and the inbox.
 * Avatars are cached in memory and requests are deduplicated by the tag set on
 * the target view, so recycled RecyclerView holders never show a stale head.
 */
public final class MinecraftHeadLoader {

    private static final int MAX_CACHE = 96;
    private static final Map<String, Bitmap> CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MinecraftHeadLoader() { }

    public static void load(@NonNull ImageView target, @NonNull String username) {
        final String key = username.toLowerCase(Locale.ROOT);
        target.setTag(key);
        Bitmap cached = CACHE.get(key);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageResource(R.drawable.ic_profile_player);
        POOL.execute(() -> {
            HttpURLConnection connection = null;
            try {
                String encoded = URLEncoder.encode(username, "UTF-8");
                URL url = new URL("https://mc-heads.net/avatar/" + encoded + "/96");
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(4500);
                connection.setReadTimeout(6000);
                connection.setRequestProperty("User-Agent", "Devil-Launcher-Pro/1.0");
                if (connection.getResponseCode() == 200) {
                    try (InputStream is = connection.getInputStream()) {
                        Bitmap bitmap = BitmapFactory.decodeStream(is);
                        if (bitmap != null) {
                            if (CACHE.size() >= MAX_CACHE) CACHE.clear();
                            CACHE.put(key, bitmap);
                            MAIN.post(() -> {
                                if (key.equals(target.getTag()) && target.isAttachedToWindow()) {
                                    target.setImageBitmap(bitmap);
                                }
                            });
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }
}
