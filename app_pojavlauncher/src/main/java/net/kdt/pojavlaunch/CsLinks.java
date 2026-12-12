package net.kdt.pojavlaunch;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import androidx.annotation.NonNull;

/**
 * The launcher's community links in ONE place.
 *
 * <p>The About page and the home brand cluster all point at the same
 * channels; keeping the URLs here means one edit updates every button.
 * {@link #open} tries the native app first (the YouTube / Discord app
 * claims these URLs) and falls back to the browser.
 */
public final class CsLinks {

    /** Community channels for Devil Launcher Pro. */
    public static final String DISCORD = "https://discord.gg/KgpXCZ4Ex";
    public static final String WEBSITE = "https://officialdevilstudios.netlify.app/";
    public static final String YOUTUBE = "https://www.youtube.com/@OfficialDevilclient";
    public static final String INSTAGRAM = "https://www.instagram.com/devillauncher?avpt=MXUyYXlhMGsybm0yMQ==";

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
