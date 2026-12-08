package net.kdt.pojavlaunch;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import androidx.annotation.NonNull;

/**
 * Phase 8 — the launcher's community links in ONE place.
 *
 * <p>The About page, the Devil Pro promo and now the home brand cluster all
 * point at the same channels; keeping the URLs here means one edit updates
 * every button. {@link #open} tries the native app first (the YouTube /
 * Discord app claims these URLs) and falls back to the browser.
 */
public final class CsLinks {

    /** Community channels for Devil Launcher Pro. */
    public static final String DISCORD = "https://discord.gg/26MA9a2Xk";
    public static final String YOUTUBE = "https://youtube.com/@thedevilops?si=OeEJIRCyLzbN1UJa";
    public static final String WEBSITE = "https://github.com/mumukuutaa-jpg/DEVIL_LAUNCHER";
    public static final String GITHUB = "https://github.com/mumukuutaa-jpg/DEVIL_LAUNCHER";

    private CsLinks() {}

    public static void open(@NonNull Context ctx, @NonNull String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(ctx, "No app can open this link", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(ctx, "Could not open link", Toast.LENGTH_SHORT).show();
        }
    }
}
