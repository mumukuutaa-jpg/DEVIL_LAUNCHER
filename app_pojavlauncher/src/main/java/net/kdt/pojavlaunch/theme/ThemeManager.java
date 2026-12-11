package net.kdt.pojavlaunch.theme;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.ProgressBar;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StyleRes;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.view.ViewCompat;
import androidx.palette.graphics.Palette;

import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.fragments.RightPaneHomeFragment;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.io.File;
import java.util.Locale;

/** Launcher theme persistence, preset resolution, and runtime custom-color support. */
public final class ThemeManager {

    private static final String PREFS_NAME = "devillauncher_settings";
    private static final String DRAFT_PREFS_NAME = "pojav_preferences_draft";

    /** Legacy integer preference retained so existing installs migrate cleanly. */
    private static final String KEY_THEME = "launcher_theme";
    private static final String KEY_THEME_ID = "launcher_theme_preset";
    public static final String KEY_GRADIENT = "enable_bg_gradient";
    public static final String KEY_CUSTOM_THEME_ENABLED = "custom_theme_enabled";
    public static final String KEY_CUSTOM_THEME_ACCENT = "custom_theme_accent";
    public static final String KEY_CUSTOM_THEME_BACKGROUND = "custom_theme_background";

    public static final String DEFAULT_CUSTOM_ACCENT = "#22C55E";
    public static final String DEFAULT_CUSTOM_BACKGROUND = "#0B120E";

    /** Christmas is deliberately first: it is the default for new installs and reset. */
    public static final Preset[] PRESETS = {
        new Preset("christmas", "Christmas Edition", R.style.AppTheme,
                R.style.AppTheme_Gradient, Color.rgb(34, 197, 94)),
        new Preset("midnight_blue", "Midnight Blue", R.style.AppTheme_MidnightBlue,
                R.style.AppTheme_MidnightBlue_Gradient, Color.rgb(78, 154, 219)),
        new Preset("forest_green", "Forest Green", R.style.AppTheme_ForestGreen,
                R.style.AppTheme_ForestGreen_Gradient, Color.rgb(76, 175, 80)),
        new Preset("crimson", "Crimson", R.style.AppTheme_Crimson,
                R.style.AppTheme_Crimson_Gradient, Color.rgb(229, 57, 53)),
        new Preset("amethyst", "Amethyst", R.style.AppTheme_Amethyst,
                R.style.AppTheme_Amethyst_Gradient, Color.rgb(142, 106, 184)),
        new Preset("arctic", "Arctic", R.style.AppTheme_Arctic,
                R.style.AppTheme_Arctic_Gradient, Color.rgb(78, 154, 168)),
    };

    private ThemeManager() { }

    /** Store a preset in both the live settings and the settings draft. */
    public static void applyPreset(@NonNull Context context, @NonNull Preset preset) {
        SharedPreferences.Editor main = mainPrefs(context).edit()
                .putInt(KEY_THEME, preset.styleRes)
                .putString(KEY_THEME_ID, preset.id)
                .putBoolean(KEY_CUSTOM_THEME_ENABLED, false);
        main.apply();

        SharedPreferences.Editor draft = draftPrefs(context).edit()
                .putInt(KEY_THEME, preset.styleRes)
                .putString(KEY_THEME_ID, preset.id)
                .putBoolean(KEY_CUSTOM_THEME_ENABLED, false);
        draft.apply();
    }

    /** Legacy helper retained for callers that only have LauncherPreferences. */
    public static void applyPreset(@NonNull Preset preset) {
        SharedPreferences preferences = LauncherPreferences.DEFAULT_PREF;
        if (preferences == null) return;
        preferences.edit()
                .putInt(KEY_THEME, preset.styleRes)
                .putString(KEY_THEME_ID, preset.id)
                .putBoolean(KEY_CUSTOM_THEME_ENABLED, false)
                .apply();
    }

    public static void resetToDefault(@NonNull Context context) {
        applyPreset(context, PRESETS[0]);
    }

    public static void resetToDefault() {
        applyPreset(PRESETS[0]);
    }

    public static void setGradientEnabled(@NonNull Context context, boolean enabled) {
        mainPrefs(context).edit().putBoolean(KEY_GRADIENT, enabled).apply();
        draftPrefs(context).edit().putBoolean(KEY_GRADIENT, enabled).apply();
    }

    public static boolean isGradientEnabled(@NonNull Context context) {
        return mainPrefs(context).getBoolean(KEY_GRADIENT, false);
    }

    /** Save the user's custom accent and surface colors and activate that palette. */
    public static void applyCustomColors(@NonNull Context context,
                                         @NonNull String accentHex,
                                         @NonNull String backgroundHex) {
        String accent = normalizeHexColor(accentHex);
        String background = normalizeHexColor(backgroundHex);

        SharedPreferences.Editor main = mainPrefs(context).edit()
                .putString(KEY_CUSTOM_THEME_ACCENT, accent)
                .putString(KEY_CUSTOM_THEME_BACKGROUND, background)
                .putBoolean(KEY_CUSTOM_THEME_ENABLED, true)
                .putInt(KEY_THEME, PRESETS[0].styleRes)
                .putString(KEY_THEME_ID, PRESETS[0].id);
        main.apply();

        SharedPreferences.Editor draft = draftPrefs(context).edit()
                .putString(KEY_CUSTOM_THEME_ACCENT, accent)
                .putString(KEY_CUSTOM_THEME_BACKGROUND, background)
                .putBoolean(KEY_CUSTOM_THEME_ENABLED, true)
                .putInt(KEY_THEME, PRESETS[0].styleRes)
                .putString(KEY_THEME_ID, PRESETS[0].id);
        draft.apply();
    }

    public static boolean isCustomThemeEnabled(@NonNull Context context) {
        return mainPrefs(context).getBoolean(KEY_CUSTOM_THEME_ENABLED, false);
    }

    public static String getCustomAccentHex(@NonNull Context context) {
        return mainPrefs(context).getString(KEY_CUSTOM_THEME_ACCENT, DEFAULT_CUSTOM_ACCENT);
    }

    public static String getCustomBackgroundHex(@NonNull Context context) {
        return mainPrefs(context).getString(KEY_CUSTOM_THEME_BACKGROUND, DEFAULT_CUSTOM_BACKGROUND);
    }

    public static int getCustomAccentColor(@NonNull Context context) {
        return parseColor(getCustomAccentHex(context), Color.parseColor(DEFAULT_CUSTOM_ACCENT));
    }

    public static int getCustomBackgroundColor(@NonNull Context context) {
        return parseColor(getCustomBackgroundHex(context), Color.parseColor(DEFAULT_CUSTOM_BACKGROUND));
    }

    /** Returns the theme style for the selected preset and gradient setting. */
    @StyleRes
    public static int getSavedTheme(@NonNull Context context) {
        return getSavedTheme(mainPrefs(context));
    }

    /** Compatibility overload for older launcher code. */
    @StyleRes
    public static int getSavedTheme() {
        SharedPreferences preferences = LauncherPreferences.DEFAULT_PREF;
        return getSavedTheme(preferences);
    }

    @StyleRes
    private static int getSavedTheme(@Nullable SharedPreferences preferences) {
        Preset preset = getActivePreset(preferences);
        boolean gradient = preferences != null && preferences.getBoolean(KEY_GRADIENT, false);
        return gradient ? preset.gradientStyleRes : preset.styleRes;
    }

    @NonNull
    public static Preset getActivePreset(@NonNull Context context) {
        return getActivePreset(mainPrefs(context));
    }

    @NonNull
    private static Preset getActivePreset(@Nullable SharedPreferences preferences) {
        if (preferences != null) {
            String id = preferences.getString(KEY_THEME_ID, null);
            if (id != null) {
                for (Preset preset : PRESETS) {
                    if (preset.id.equals(id)) return preset;
                }
            }

            // Existing releases stored a style resource id. Keep that path for
            // upgrade compatibility, then fall back to the new Christmas default.
            int style = preferences.getInt(KEY_THEME, PRESETS[0].styleRes);
            for (Preset preset : PRESETS) {
                if (preset.styleRes == style) return preset;
            }
        }
        return PRESETS[0];
    }

    public static boolean isPresetSelected(@NonNull Context context, @NonNull Preset preset) {
        return !isCustomThemeEnabled(context) && getActivePreset(context).id.equals(preset.id);
    }

    /**
     * Apply user-entered colors to system bars, the launcher backdrop, and the
     * standard interactive controls. App-branded artwork stays untouched.
     */
    public static void applyCustomTheme(@NonNull Activity activity) {
        if (!isCustomThemeEnabled(activity)) return;

        final int accent = getCustomAccentColor(activity);
        final int background = getCustomBackgroundColor(activity);
        Window window = activity.getWindow();
        int barColor = darken(background, 0.72f);
        window.setStatusBarColor(barColor);
        window.setNavigationBarColor(barColor);

        View content = activity.findViewById(android.R.id.content);
        if (content != null) {
            if (isGradientEnabled(activity)) {
                content.setBackground(createCustomBackground(background, accent));
            } else {
                content.setBackgroundColor(background);
            }
            tintInteractiveControls(content, accent);
        }
    }

    /** Tint controls in fragment roots created after the activity's initial view. */
    public static void applyCustomThemeToView(@NonNull View view) {
        Context context = view.getContext();
        if (!isCustomThemeEnabled(context)) return;
        tintInteractiveControls(view, getCustomAccentColor(context));
    }

    private static void tintInteractiveControls(@NonNull View view, int accent) {
        ColorStateList accentTint = ColorStateList.valueOf(accent);
        if (view instanceof SwitchCompat) {
            SwitchCompat toggle = (SwitchCompat) view;
            toggle.setThumbTintList(accentTint);
            toggle.setTrackTintList(ColorStateList.valueOf(withAlpha(accent, 0.42f)));
        } else if (view instanceof CompoundButton) {
            ((CompoundButton) view).setButtonTintList(accentTint);
        }

        if (view instanceof ProgressBar) {
            ProgressBar progress = (ProgressBar) view;
            progress.setProgressTintList(accentTint);
            progress.setIndeterminateTintList(accentTint);
        }
        if (view instanceof Button) {
            ViewCompat.setBackgroundTintList(view, accentTint);
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintInteractiveControls(group.getChildAt(i), accent);
            }
        }
    }

    private static GradientDrawable createCustomBackground(int background, int accent) {
        int tintedTop = blend(background, accent, 0.10f);
        int darkerBottom = darken(background, 0.82f);
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{tintedTop, background, darkerBottom});
        drawable.setGradientType(GradientDrawable.LINEAR_GRADIENT);
        return drawable;
    }

    private static int blend(int base, int overlay, float amount) {
        float inverse = 1f - amount;
        return Color.rgb(
                Math.round(Color.red(base) * inverse + Color.red(overlay) * amount),
                Math.round(Color.green(base) * inverse + Color.green(overlay) * amount),
                Math.round(Color.blue(base) * inverse + Color.blue(overlay) * amount));
    }

    private static int darken(int color, float amount) {
        return Color.rgb(
                Math.round(Color.red(color) * amount),
                Math.round(Color.green(color) * amount),
                Math.round(Color.blue(color) * amount));
    }

    private static int withAlpha(int color, float alpha) {
        return Color.argb(Math.round(255f * alpha), Color.red(color), Color.green(color), Color.blue(color));
    }

    /**
     * Apply the current theme's bgMainDrawable to a preference fragment's root view.
     * Called by theme-aware screens when they need the standard preset background.
     */
    public static void applyToPrefView(@NonNull View view) {
        android.util.TypedValue tv = new android.util.TypedValue();
        view.getContext().getTheme().resolveAttribute(R.attr.bgMainDrawable, tv, true);
        if (tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
            view.setBackgroundColor(tv.data);
        } else if (tv.resourceId != 0) {
            view.setBackgroundResource(tv.resourceId);
        }
    }

    /**
     * Use Palette API to pick a nearby preset from a custom home image.
     * Retained for the existing custom-wallpaper flow.
     */
    public static boolean applyFromCustomBackground() {
        File bgFile = new File(RightPaneHomeFragment.CUSTOM_BG_PATH);
        if (!bgFile.exists()) return false;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = 4;
        Bitmap bmp = BitmapFactory.decodeFile(bgFile.getAbsolutePath(), opts);
        if (bmp == null) return false;

        Palette palette = Palette.from(bmp).maximumColorCount(24).generate();
        bmp.recycle();

        Palette.Swatch dominant = firstNonNull(
                palette.getDarkVibrantSwatch(),
                palette.getVibrantSwatch(),
                palette.getDarkMutedSwatch(),
                palette.getMutedSwatch());
        if (dominant == null) return false;

        float[] hsl = dominant.getHsl();
        float[] presetHues = {145f, 210f, 120f, 0f, 280f, 185f};
        Preset best = PRESETS[0];
        float bestDist = Float.MAX_VALUE;
        for (int i = 0; i < PRESETS.length; i++) {
            float dist = Math.abs(hsl[0] - presetHues[i]);
            if (dist > 180) dist = 360 - dist;
            if (dist < bestDist) {
                bestDist = dist;
                best = PRESETS[i];
            }
        }

        applyPreset(best);
        return true;
    }

    @NonNull
    public static String normalizeHexColor(@NonNull String rawColor) {
        String value = rawColor.trim();
        if (!value.startsWith("#")) value = "#" + value;
        if (!value.matches("#[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException("Enter a six-digit RGB color such as #22C55E");
        }
        return value.toUpperCase(Locale.US);
    }

    private static int parseColor(@Nullable String value, int fallback) {
        try {
            return Color.parseColor(normalizeHexColor(value == null ? "" : value));
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    @NonNull
    private static SharedPreferences mainPrefs(@NonNull Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @NonNull
    private static SharedPreferences draftPrefs(@NonNull Context context) {
        return context.getSharedPreferences(DRAFT_PREFS_NAME, Context.MODE_PRIVATE);
    }

    @SafeVarargs
    private static <T> T firstNonNull(T... items) {
        for (T item : items) if (item != null) return item;
        return null;
    }

    public static final class Preset {
        public final String id;
        public final String name;
        public final int styleRes;
        public final int gradientStyleRes;
        public final int swatchColor;

        public Preset(String id, String name, int styleRes, int gradientStyleRes, int swatchColor) {
            this.id = id;
            this.name = name;
            this.styleRes = styleRes;
            this.gradientStyleRes = gradientStyleRes;
            this.swatchColor = swatchColor;
        }
    }
}
