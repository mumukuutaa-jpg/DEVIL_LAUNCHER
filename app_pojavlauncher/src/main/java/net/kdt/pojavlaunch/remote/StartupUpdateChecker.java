package net.kdt.pojavlaunch.remote;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import net.kdt.pojavlaunch.BuildConfig;
import net.kdt.pojavlaunch.R;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** One fresh HTTPS read per launcher start; never uses cached forced-update data. */
public final class StartupUpdateChecker {
    private static final String DEFAULT_DOWNLOAD = "https://devilstudiowebsite.vercel.app";
    private static final int MAX_RESPONSE_BYTES = 65536;
    private final FragmentActivity activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean resumed;
    private boolean checked;
    private boolean inFlight;
    private boolean destroyed;
    private AlertDialog dialog;

    public StartupUpdateChecker(FragmentActivity activity) { this.activity = activity; }

    public void onResume() {
        resumed = true;
        if (checked || inFlight || destroyed) return;
        inFlight = true;
        checked = true;
        String configured = FirebaseSyncManager.effectiveDbUrl(activity);
        final String base = configured.isEmpty() ? FirebaseSocialManager.DB_URL : configured;
        new Thread(() -> {
            JSONObject result = fetch(base);
            main.post(() -> {
                inFlight = false;
                if (destroyed || activity.isFinishing() || activity.isDestroyed()) return;
                if (!resumed) { checked = false; return; }
                if (result != null) showIfNeeded(result);
            });
        }, "launcher-update-check").start();
    }

    public void onPause() { resumed = false; }

    public void onDestroy() {
        destroyed = true;
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private static JSONObject fetch(String base) {
        HttpURLConnection connection = null;
        try {
            URI uri = new URI(base);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) return null;
            connection = (HttpURLConnection) new URL(base.replaceAll("/+$", "") + "/update.json").openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Cache-Control", "no-cache");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return null;
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int n, size = 0;
                while ((n = input.read(buffer)) != -1) {
                    size += n;
                    if (size > MAX_RESPONSE_BYTES) return null;
                    out.write(buffer, 0, n);
                }
                return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void showIfNeeded(JSONObject data) {
        data = ReleaseChannel.fromContext(activity).select(data);
        // The old admin schema remains readable; new keys take precedence.
        String latest = string(data, "latestVersion", string(data, "version", ""));
        String minimum = string(data, "minVersion", "");
        boolean force = data.optBoolean("forceUpdate", data.optBoolean("force", false));
        UpdatePolicy.Decision decision = UpdatePolicy.evaluate(BuildConfig.VERSION_NAME, latest, minimum, force);
        if (!decision.show || (dialog != null && dialog.isShowing())) return;
        String title = string(data, "title", activity.getString(R.string.update_warning_title));
        String message = string(data, "message", string(data, "changelog",
                activity.getString(R.string.update_warning_message)));
        String rawUrl = string(data, "downloadUrl", string(data, "url", DEFAULT_DOWNLOAD));
        String url = safeDownloadUrl(rawUrl);

        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(22, 22, 26));
        background.setCornerRadius(16 * activity.getResources().getDisplayMetrics().density);
        background.setStroke(Math.max(1, Math.round(activity.getResources().getDisplayMetrics().density)), 0xff23232a);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                .setBackground(background)
                .setTitle(title)
                .setMessage(message)
                .setCancelable(!decision.required)
                .setPositiveButton(R.string.update_warning_download, null);
        if (!decision.required) builder.setNegativeButton(R.string.update_warning_later, (d, w) -> d.dismiss());
        dialog = builder.create();
        dialog.setCanceledOnTouchOutside(!decision.required);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xffef4444);
        if (!decision.required) dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(0xffbdbdc4);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                if (!decision.required) dialog.dismiss();
            } catch (Exception ignored) {
                Toast.makeText(activity, R.string.update_warning_browser_error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static String string(JSONObject json, String key, String fallback) {
        Object value = json.opt(key);
        if (!(value instanceof String)) return fallback;
        String s = ((String) value).trim();
        return s.isEmpty() ? fallback : s;
    }

    private static String safeDownloadUrl(String value) {
        try {
            URI uri = new URI(value);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getUserInfo() == null) return value;
        } catch (Exception ignored) { }
        return DEFAULT_DOWNLOAD;
    }
}
