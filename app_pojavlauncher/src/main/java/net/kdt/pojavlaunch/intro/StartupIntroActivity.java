package net.kdt.pojavlaunch.intro;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.sound.UiSoundManager;

/** Full spotlight intro; playback is not dismissible by tapping or pressing Back. */
public final class StartupIntroActivity extends Activity {
    public static final String PREF_INTRO_ENABLED = "pref_intro_enabled";
    private static final long DURATION_MS = 3000L;
    private static final long IMPACT_MS = 2200L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private View root, logo, sweep;
    private ViewTreeObserver.OnPreDrawListener preDrawListener;
    private boolean ended;

    public static boolean isEnabled(Context context) {
        return context.getSharedPreferences(UiSoundManager.PREFS, Context.MODE_PRIVATE)
                .getBoolean(PREF_INTRO_ENABLED, true);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!isEnabled(this) || state != null) { finish(); return; }
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        setContentView(R.layout.activity_startup_intro);
        root = findViewById(R.id.intro_root);
        logo = findViewById(R.id.intro_logo);
        sweep = findViewById(R.id.intro_sweep);
        UiSoundManager.getInstance(this); // Begin asynchronous loading before impact.
        // A posted runnable can run before the first layout and see zero-sized views.
        preDrawListener = () -> {
            removePreDrawListener();
            startIntro();
            return true;
        };
        root.getViewTreeObserver().addOnPreDrawListener(preDrawListener);
    }

    private void startIntro() {
        if (ended || isFinishing()) return;
        // Transforms and a static cone use the hardware canvas, without a video or frame bitmaps.
        logo.setTranslationY(-root.getHeight());
        logo.setRotation(-22f);
        sweep.setAlpha(0f);
        sweep.setTranslationX(-sweep.getWidth());
        logo.animate().translationY(0f).rotation(-4f).setDuration(750)
                .setInterpolator(new DecelerateInterpolator(1.4f)).start();
        handler.postDelayed(() -> {
            if (ended || isFinishing()) return;
            logo.animate().translationY(-root.getHeight()*.025f).rotation(5f).setDuration(800)
                    .setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator()).start();
        }, 750L);
        handler.postDelayed(() -> {
            if (ended || isFinishing()) return;
            logo.animate().translationY(root.getHeight()*.27f).rotation(0f).setDuration(650)
                    .setInterpolator(new AccelerateInterpolator(1.2f)).start();
        }, 1550L);
        handler.postDelayed(() -> {
            if (ended || isFinishing()) return;
            UiSoundManager.getInstance(this).playThud();
            logo.setScaleX(1.10f); logo.setScaleY(.90f);
            logo.animate().scaleX(1f).scaleY(1f).setDuration(260)
                    .setInterpolator(new DecelerateInterpolator()).start();
            sweep.setAlpha(.95f);
            sweep.animate().translationX(root.getWidth() + sweep.getWidth()).alpha(0f)
                    .setDuration(650).setInterpolator(new DecelerateInterpolator()).start();
        }, IMPACT_MS);
        handler.postDelayed(this::finishIntro, DURATION_MS);
    }

    private void removePreDrawListener() {
        if (root != null && preDrawListener != null) {
            ViewTreeObserver observer = root.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnPreDrawListener(preDrawListener);
            preDrawListener = null;
        }
    }

    private void finishIntro() {
        if (ended) return;
        ended = true;
        removePreDrawListener();
        handler.removeCallbacksAndMessages(null);
        if (logo != null) logo.animate().cancel();
        if (sweep != null) sweep.animate().cancel();
        finish();
        overridePendingTransition(0, 0);
    }

    @Override public void onBackPressed() { /* The intro plays through while visible. */ }
    @Override protected void onStop() {
        super.onStop();
        // A backgrounded intro must not surprise the user with delayed audio or restart.
        if (!isFinishing()) finishIntro();
    }
    @Override protected void onDestroy() {
        removePreDrawListener();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
