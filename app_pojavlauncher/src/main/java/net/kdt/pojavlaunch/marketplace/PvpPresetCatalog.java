package net.kdt.pojavlaunch.marketplace;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;

import androidx.annotation.NonNull;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.performance.PerformanceMode;
import net.kdt.pojavlaunch.prefs.LauncherPreferences;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Curated one-tap PvP control presets and PvP optimization metadata
 * shipped with DEVIL LAUNCHER PRO v1.0.7.
 */
public final class PvpPresetCatalog {

    public static final String PREF_PVP_OPTIMIZED = "pvp_optimized";

    private PvpPresetCatalog() {}

    public static final class Preset {
        public final String id;
        public final String name;
        public final String tagline;
        public final String description;
        public final String assetPath;
        public final String fileName;
        public final int accentColor;

        Preset(String id, String name, String tagline, String description,
               String assetPath, String fileName, int accentColor) {
            this.id = id;
            this.name = name;
            this.tagline = tagline;
            this.description = description;
            this.assetPath = assetPath;
            this.fileName = fileName;
            this.accentColor = accentColor;
        }
    }

    private static final List<Preset> PRESETS = Collections.unmodifiableList(Arrays.asList(
            new Preset("sword", "Sword", "1.8 / 1.9 Sword PvP",
                    "W-tap & S-tap buttons, rod swap, block-hit right-click and a 9-slot hotbar strip.",
                    "presets/devil_preset_sword.json", "devil_pvp_sword.json", 0xFFE50914),
            new Preset("nethpot", "NethPot", "Pot / Pearl / W-tap",
                    "Dedicated potion, pearl and tap buttons for netherite pot PvP duels.",
                    "presets/devil_preset_nethpot.json", "devil_pvp_nethpot.json", 0xFFF59E0B),
            new Preset("mace", "Mace", "Wind Charge & Smash",
                    "Mace smash jump button, wind-charge key, pearl swap and sneak-tap for 1.21 PvP.",
                    "presets/devil_preset_mace.json", "devil_pvp_mace.json", 0xFFA855F7),
            new Preset("uhc", "UHC", "Bow / Rod / E-Gap",
                    "Bow, rod, golden apple and shield buttons tuned for UHC and crystal fights.",
                    "presets/devil_preset_uhc.json", "devil_pvp_uhc.json", 0xFF10B981)
    ));

    @NonNull
    public static List<Preset> all() {
        return PRESETS;
    }

    /**
     * Copies the bundled preset into the launcher controls folder and selects it
     * as the active control layout. Returns the installed file.
     */
    @NonNull
    public static File install(@NonNull Context context, @NonNull Preset preset) throws Exception {
        AssetManager assets = context.getAssets();
        String json;
        try (InputStream in = assets.open(preset.assetPath)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            json = out.toString("UTF-8");
        }
        String invalid = FirebaseMarketplaceRepository.validateLayoutJson(json);
        if (invalid != null) throw new IllegalStateException(invalid);
        File dir = new File(Tools.CTRLMAP_PATH);
        if (!dir.exists() && !dir.mkdirs()) throw new java.io.IOException("Cannot create controls folder");
        File target = new File(dir, preset.fileName);
        try (FileOutputStream fos = new FileOutputStream(target)) {
            fos.write(json.getBytes(StandardCharsets.UTF_8));
        }
        LauncherPreferences.PREF_DEFAULTCTRL_PATH = target.getAbsolutePath();
        LauncherPreferences.DEFAULT_PREF.edit()
                .putString("defaultCtrl", target.getAbsolutePath())
                .putString("pvp_preset_active", preset.id)
                .apply();
        return target;
    }

    public static boolean isPresetActive(@NonNull String id) {
        try {
            SharedPreferences sp = LauncherPreferences.DEFAULT_PREF;
            return sp != null && id.equals(sp.getString("pvp_preset_active", ""));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** One-tap PvP optimization: enables the PERFORMANCE performance mode only. */
    public static void applyOptimization() {
        try {
            LauncherPreferences.DEFAULT_PREF.edit()
                    .putString(PerformanceMode.PREF_KEY, PerformanceMode.PERFORMANCE.key)
                    .putBoolean(PREF_PVP_OPTIMIZED, true)
                    .apply();
        } catch (Throwable ignored) {}
    }

    public static boolean isOptimized() {
        try {
            SharedPreferences sp = LauncherPreferences.DEFAULT_PREF;
            return sp != null && sp.getBoolean(PREF_PVP_OPTIMIZED, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @NonNull
    public static final String[] MODPACK_LINES = {
            "Sodium / Embeddium — renderer optimization",
            "Lithium — server & tick optimization",
            "FerriteCore — lower RAM usage",
            "Krypton — network stack optimization",
            "ImmediatelyFast — faster GUI & HUD",
            "EntityCulling — skip hidden entities",
            "C2ME — multithreaded chunk generation (optional)"
    };
}
