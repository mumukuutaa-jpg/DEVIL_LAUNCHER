package net.kdt.pojavlaunch.sound;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Bundle;
import android.view.ActionMode;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.SeekBar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import net.kdt.pojavlaunch.R;
import java.util.List;

/** Launcher-process-only click feedback; never consumes input or requests audio focus. */
public final class LauncherClickSound {
    public static final String PREF_KEY = "button_click_sounds";
    private static SoundPool pool;
    private static int sample;
    private static volatile boolean loaded;
    private LauncherClickSound() { }

    public static boolean isEnabled(Context context) {
        return context.getSharedPreferences("devillauncher_settings", Context.MODE_PRIVATE)
                .getBoolean(PREF_KEY, true);
    }

    private static synchronized void prepare(Context context) {
        if (pool != null) return;
        try {
            AudioAttributes attributes = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            SoundPool created = new SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attributes).build();
            created.setOnLoadCompleteListener((soundPool, id, status) -> {
                if (soundPool == pool && id == sample) loaded = status == 0;
            });
            pool = created;
            sample = created.load(context.getApplicationContext(), R.raw.launcher_click, 1);
        } catch (RuntimeException e) {
            if (pool != null) pool.release();
            pool = null; loaded = false;
            android.util.Log.w("LauncherClickSound", "Click sound unavailable", e);
        }
    }
    private static void play(Context context) {
        if (!isEnabled(context)) return;
        prepare(context);
        if (pool != null && loaded) {
            try { pool.play(sample, 0.45f, 0.45f, 1, 0, 1f); }
            catch (RuntimeException e) { android.util.Log.w("LauncherClickSound", "Could not play click", e); }
        }
    }

    /** Register only in the launcher process: game controls must never make UI click sounds. */
    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
                prepare(activity);
                wrap(activity.getWindow(), activity);
                if (activity instanceof FragmentActivity) {
                    ((FragmentActivity) activity).getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                            new FragmentManager.FragmentLifecycleCallbacks() {
                                @Override public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment fragment) {
                                    if (fragment instanceof DialogFragment) {
                                        android.app.Dialog dialog = ((DialogFragment) fragment).getDialog();
                                        if (dialog != null) wrap(dialog.getWindow(), activity);
                                    }
                                }
                            }, true);
                }
            }
            @Override public void onActivityResumed(@NonNull Activity activity) { wrap(activity.getWindow(), activity); }
            @Override public void onActivityStarted(@NonNull Activity a) { }
            @Override public void onActivityPaused(@NonNull Activity a) { }
            @Override public void onActivityStopped(@NonNull Activity a) { }
            @Override public void onActivitySaveInstanceState(@NonNull Activity a, @NonNull Bundle state) { }
            @Override public void onActivityDestroyed(@NonNull Activity a) { }
        });
    }

    private static void wrap(@Nullable Window window, Context context) {
        if (window == null) return;
        Window.Callback previous = window.getCallback();
        if (previous == null || previous instanceof SoundCallback) return;
        window.setCallback(new SoundCallback(previous, window, context.getApplicationContext()));
    }

    /** Hit-test only real clickable views or enabled list rows; never treat a scroll as a click. */
    @Nullable private static View findTarget(View view, int x, int y) {
        if (view == null || !view.isShown() || !view.isEnabled()) return null;
        Rect r = new Rect();
        if (!view.getGlobalVisibleRect(r) || !r.contains(x, y)) return null;
        if (view instanceof EditText || view instanceof SeekBar) return null;
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=group.getChildCount()-1;i>=0;i--) {
                View target=findTarget(group.getChildAt(i), x, y);
                if (target != null) return target;
            }
        }
        if (view instanceof AbsListView) {
            AbsListView list=(AbsListView)view;
            int[] location=new int[2]; list.getLocationOnScreen(location);
            int position=list.pointToPosition(x-location[0],y-location[1]);
            if (position != AdapterView.INVALID_POSITION && list.getAdapter() != null
                    && list.getAdapter().isEnabled(position)) return view;
            return null;
        }
        return view.isClickable() && (view.hasOnClickListeners()
                || view instanceof net.kdt.pojavlaunch.prefs.CustomToggleView) ? view : null;
    }

    private static void silencePlatformClick(View view) {
        // The custom sound replaces, rather than doubles, Android's default effect.
        for (View current=view; current != null; ) {
            current.setSoundEffectsEnabled(false);
            ViewParent parent=current.getParent();
            current=parent instanceof View ? (View) parent : null;
        }
    }

    private static final class SoundCallback implements Window.Callback {
        private final Window.Callback wrapped;
        private final Window window;
        private final Context context;
        private final ClickGesture gesture = new ClickGesture();
        private View target;
        SoundCallback(Window.Callback wrapped, Window window, Context context) {
            this.wrapped=wrapped; this.window=window; this.context=context;
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action=event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                target=findTarget(window.getDecorView(), (int)event.getRawX(), (int)event.getRawY());
                if (target != null) {
                    silencePlatformClick(target);
                    gesture.start(event.getRawX(), event.getRawY(), ViewConfiguration.get(context).getScaledTouchSlop(), event.getEventTime());
                } else gesture.cancel();
            } else if (action == MotionEvent.ACTION_MOVE) gesture.move(event.getRawX(),event.getRawY());
            else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) { gesture.cancel(); target=null; }
            boolean tap=false;
            if (action == MotionEvent.ACTION_UP && target != null) {
                Rect bounds = new Rect();
                tap=target.isShown() && target.isEnabled() && target.getGlobalVisibleRect(bounds)
                        && bounds.contains((int)event.getRawX(), (int)event.getRawY())
                        && gesture.finish(event.getRawX(),event.getRawY(),event.getEventTime(), ViewConfiguration.getLongPressTimeout());
                target=null;
            }
            boolean handled=wrapped.dispatchTouchEvent(event);
            if (tap && handled) play(context);
            return handled;
        }
        @Override public boolean dispatchKeyEvent(KeyEvent e) { return wrapped.dispatchKeyEvent(e); }
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent e) { return wrapped.dispatchKeyShortcutEvent(e); }
        @Override public boolean dispatchTrackballEvent(MotionEvent e) { return wrapped.dispatchTrackballEvent(e); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent e) { return wrapped.dispatchGenericMotionEvent(e); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e) { return wrapped.dispatchPopulateAccessibilityEvent(e); }
        @Override public View onCreatePanelView(int id) { return wrapped.onCreatePanelView(id); }
        @Override public boolean onCreatePanelMenu(int id, Menu menu) { return wrapped.onCreatePanelMenu(id,menu); }
        @Override public boolean onPreparePanel(int id, View v, Menu menu) { return wrapped.onPreparePanel(id,v,menu); }
        @Override public boolean onMenuOpened(int id, Menu menu) { return wrapped.onMenuOpened(id,menu); }
        @Override public boolean onMenuItemSelected(int id, MenuItem item) { return wrapped.onMenuItemSelected(id,item); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) { wrapped.onWindowAttributesChanged(attrs); }
        @Override public void onContentChanged() { wrapped.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean focus) { wrapped.onWindowFocusChanged(focus); }
        @Override public void onAttachedToWindow() { wrapped.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { wrapped.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int id, Menu menu) { wrapped.onPanelClosed(id,menu); }
        @Override public boolean onSearchRequested() { return wrapped.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent event) { return wrapped.onSearchRequested(event); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return wrapped.onWindowStartingActionMode(callback); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return wrapped.onWindowStartingActionMode(callback,type); }
        @Override public void onActionModeStarted(ActionMode mode) { wrapped.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(ActionMode mode) { wrapped.onActionModeFinished(mode); }
        @Override public void onProvideKeyboardShortcuts(List<KeyboardShortcutGroup> data, Menu menu, int id) { wrapped.onProvideKeyboardShortcuts(data,menu,id); }
        @Override public void onPointerCaptureChanged(boolean captured) { wrapped.onPointerCaptureChanged(captured); }
    }
}
