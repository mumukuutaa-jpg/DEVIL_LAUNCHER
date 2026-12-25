package net.kdt.pojavlaunch.theme;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StyleRes;

import net.kdt.pojavlaunch.R;

/**
 * DEVIL LAUNCHER PRO v1.0.7 — Manual theme engine.
 *
 * <p>Five hand-tuned dark themes. Selection is always manual (persisted locally
 * in the launcher preference store) and never auto-switches from wallpapers or
 * the system setting. Every theme exposes the same Material attributes so all
 * existing flat obsidian/crimson screens keep working without per-screen code.</p>
 */
public final class ThemeManager {

    private static final String KEY_THEME = "launcher_theme";
    private static final String KEY_THEME_ID = "launcher_theme_id";
    private static final String PREF_FALLBACK = "devillauncher_settings";

    public static final String KEY_GRADIENT = "enable_bg_gradient";

    public static final Preset[] PRESETS = {
        new Preset("default_crimson", "Default Crimson & Black",
                R.style.AppTheme, 0xFFE50914, 0xFF090608, 0xFF140B0E),
        new Preset("midnight_gold", "Midnight Gold & Obsidian",
                R.style.AppTheme_MidnightGold, 0xFFD4AF37, 0xFF07080B, 0xFF121116),
        new Preset("obsidian_ice", "Obsidian Ice",
                R.style.AppTheme_ObsidianIce, 0xFF38BDF8, 0xFF060A11, 0xFF0D141F),
        new Preset("cyber_violet", "Cyber Violet",
                R.style.AppTheme_CyberViolet, 0xFFA855F7, 0xFF0B0614, 0xFF160D24),
        new Preset("emerald_dark", "Emerald Dark",
                R.style.AppTheme_EmeraldDark, 0xFF10B981, 0xFF04100C, 0xFF0B1A14),
    };

    private ThemeManager() {}

    @NonNull
    private static SharedPreferences prefs(@Nullable Context context) {
        try {
            if (net.kdt.pojavlaunch.prefs.LauncherPreferences.DEFAULT_PREF != null) {
                return net.kdt.pojavlaunch.prefs.LauncherPreferences.DEFAULT_PREF;
            }
        } catch (Throwable ignored) {}
        if (context != null) {
            return context.getSharedPreferences(PREF_FALLBACK, Context.MODE_PRIVATE);
        }
        return null;
    }

    @NonNull
    public static Preset getSelectedPreset() {
        return getSelectedPreset(null);
    }

    @NonNull
    public static Preset getSelectedPreset(@Nullable Context context) {
        Preset p = presetById(readThemeId(prefs(context)));
        return p == null ? PRESETS[0] : p;
    }

    @StyleRes
    public static int getSavedTheme(@Nullable Context context) {
        return getSelectedPreset(context).styleRes;
    }

    @NonNull
    public static String getSelectedThemeName() {
        return getSelectedPreset().name;
    }

    @Nullable
    private static String readThemeId(@Nullable SharedPreferences sp) {
        if (sp == null) return null;
        try {
            String id = sp.getString(KEY_THEME_ID, null);
            if (id != null) return id;
            int style = sp.getInt(KEY_THEME, 0);
            if (style != 0) {
                for (Preset preset : PRESETS) {
                    if (preset.styleRes == style) return preset.id;
                }
                // Map legacy styles to the nearest new preset.
                if (style == R.style.AppTheme_Amethyst) return "cyber_violet";
                if (style == R.style.AppTheme_Arctic) return "obsidian_ice";
                if (style == R.style.AppTheme_ForestGreen) return "emerald_dark";
                if (style == R.style.AppTheme_MidnightBlue) return "obsidian_ice";
                if (style == R.style.AppTheme_Crimson) return "default_crimson";
            }
        } catch (Throwable ignored) {}
        return null;
    }

    @Nullable
    public static Preset presetById(@Nullable String id) {
        if (id == null) return null;
        for (Preset preset : PRESETS) {
            if (preset.id.equalsIgnoreCase(id.trim()) || preset.name.equalsIgnoreCase(id.trim())) {
                return preset;
            }
        }
        return null;
    }

    /** Client-side gate: server rules must enforce ownership for production use. */
    public static boolean canApplyPreset(@NonNull Context context, @NonNull Preset preset) {
        return "default_crimson".equals(preset.id)
                || net.kdt.pojavlaunch.marketplace.CosmeticEntitlements.owns(context,
                    net.kdt.pojavlaunch.marketplace.CosmeticCatalog.themeKey(preset.id));
    }

    public static void applyPreset(@NonNull Context context, @NonNull Preset preset) {
        if (!canApplyPreset(context, preset)) return;
        SharedPreferences sp = prefs(context);
        if (sp == null) return;
        sp.edit()
                .putString(KEY_THEME_ID, preset.id)
                .putInt(KEY_THEME, preset.styleRes)
                .putBoolean(KEY_GRADIENT, false)
                .apply();
    }

    public static void resetToDefault(@NonNull Context context) {
        applyPreset(context, PRESETS[0]);
    }

    /**
     * Apply the current theme's bgMainDrawable to a preference fragment's root view.
     * Called from LauncherPreferenceFragment.onViewCreated().
     */
    public static void applyToPrefView(@NonNull android.view.View view) {
        android.util.TypedValue tv = new android.util.TypedValue();
        view.getContext().getTheme().resolveAttribute(
                net.kdt.pojavlaunch.R.attr.bgMainDrawable, tv, true);
        if (tv.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT
                && tv.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
            view.setBackgroundColor(tv.data);
        } else if (tv.resourceId != 0) {
            view.setBackgroundResource(tv.resourceId);
        }
    }

    /**
     * Call in Activity.onCreate() BEFORE setContentView().
     * Returns the manually selected theme style (never auto-switched).
     */
    @StyleRes
    public static int getSavedTheme() {
        return getSelectedPreset().styleRes;
    }

    /**
     * Legacy entry point kept for source compatibility. Themes are manual-only,
     * so wallpaper colour extraction never changes the selected theme.
     */
    public static boolean applyFromCustomBackground() {
        return false;
    }

    public static final class Preset {
        public final String id;
        public final String name;
        public final int styleRes;
        public final int gradientStyleRes;
        public final int accentColor;
        public final int backgroundColor;
        public final int surfaceColor;

        public Preset(String id, String name, int styleRes, int accentColor,
                      int backgroundColor, int surfaceColor) {
            this(id, name, styleRes, styleRes, accentColor, backgroundColor, surfaceColor);
        }

        public Preset(String id, String name, int styleRes, int gradientStyleRes,
                      int accentColor, int backgroundColor, int surfaceColor) {
            this.id = id;
            this.name = name;
            this.styleRes = styleRes;
            this.gradientStyleRes = gradientStyleRes;
            this.accentColor = accentColor;
            this.backgroundColor = backgroundColor;
            this.surfaceColor = surfaceColor;
        }
    }
}
