package net.kdt.pojavlaunch.utils;

import android.content.Context;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.performance.DeviceCapability;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One place for the Day 1 Auto rules:
 * <ul>
 *   <li>Minecraft &lt;= 1.16.5 → Java 8, 1.17–1.20.4 → Java 17, 1.20.5+ → Java 21.</li>
 *   <li>Renderer defaults are suggested from compatible libs + the actual GPU.</li>
 * </ul>
 * Both rules only apply when the user has not pinned an explicit choice.
 */
public final class AutoRuntimePicker {
    public static final String RENDERER_GL4ES = "opengles2";
    public static final String RENDERER_ZINK = "opengles3_desktopgl_zink_kopper";
    public static final String RENDERER_MOBILEGLUES = "opengles_mobileglues";
    public static final String RENDERER_LTW = "opengles3_ltw";
    public static final String RENDERER_KW = "opengles3_KW";
    public static final String RENDERER_FREEDRENO = "gallium_freedreno";
    public static final String RENDERER_PANFROST = "gallium_panfrost";

    private static final Pattern VERSION = Pattern.compile(
            "(?<!\\d)(1|2[6-9])\\.(\\d+)(?:\\.(\\d+))?");

    private AutoRuntimePicker() {}

    /**
     * Version-id → minimum Java major. Loader suffixes and snapshot suffixes are
     * ignored; the asset version is used as a second hint when it is available.
     */
    public static int javaVersionForMinecraft(String versionId, String assetVersion) {
        int[] version = parseVersion(versionId);
        if (version[0] == 0) version = parseVersion(assetVersion);
        if (version[0] >= 2) return 21;
        if (version[0] == 1) {
            if (version[1] > 20 || (version[1] == 20 && version[2] >= 5)) return 21;
            if (version[1] >= 17) return 17;
        }
        return 8;
    }

    private static int[] parseVersion(String value) {
        if (value == null) return new int[]{0, 0, 0};
        Matcher m = VERSION.matcher(value.toLowerCase(Locale.US));
        if (!m.find()) return new int[]{0, 0, 0};
        int patch = 0;
        try {
            if (m.group(3) != null && !m.group(3).isEmpty()) patch = Integer.parseInt(m.group(3));
        } catch (NumberFormatException ignored) {
        }
        try {
            return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), patch};
        } catch (NumberFormatException ignored) {
            return new int[]{0, 0, 0};
        }
    }

    /**
     * GPU-aware default among only the renderers this device can actually load.
     * Manual profile renderer locks are handled by the caller; this method never
     * writes a profile or preference.
     */
    public static String recommendRenderer(Context context, String versionId, String assetVersion,
                                           boolean moddedNeedsGl33) {
        List<String> ids = compatibleIds(context);
        if (ids.isEmpty()) return RENDERER_GL4ES;

        boolean modern = javaVersionForMinecraft(versionId, assetVersion) >= 17;
        DeviceCapability device = DeviceCapability.current();

        // MobileGlues is the best compatibility default for modern versions and
        // for the Angelica GL 3.3 case, across Adreno and Mali.
        if ((modern || moddedNeedsGl33) && ids.contains(RENDERER_MOBILEGLUES)) {
            return RENDERER_MOBILEGLUES;
        }
        // Zink remains available in the picker; Auto only prefers it where the
        // GPU advertises a usable Vulkan driver and GLES 3.
        if (device.hasMatureVulkan() && ids.contains(RENDERER_ZINK)) {
            return RENDERER_ZINK;
        }
        if (ids.contains(RENDERER_LTW)) return RENDERER_LTW;
        if (ids.contains(RENDERER_KW)) return RENDERER_KW;
        if (ids.contains(RENDERER_GL4ES)) return RENDERER_GL4ES;
        if (ids.contains(RENDERER_ZINK)) return RENDERER_ZINK;
        return ids.get(0);
    }

    private static List<String> compatibleIds(Context context) {
        try {
            Tools.RenderersList list = Tools.getCompatibleRenderers(context);
            if (list != null && list.rendererIds != null) return list.rendererIds;
        } catch (Throwable ignored) {
        }
        return Collections.emptyList();
    }

    /** Short label for the non-intrusive Auto toast. */
    public static String displayName(String rendererId) {
        if (rendererId == null) return "Automatic";
        switch (rendererId) {
            case RENDERER_GL4ES: return "Holy GL4ES";
            case RENDERER_ZINK: return "Zink Vulkan";
            case RENDERER_MOBILEGLUES: return "MobileGlues";
            case RENDERER_LTW: return "LTW";
            case RENDERER_KW: return "Krypton Wrapper";
            case RENDERER_FREEDRENO: return "Freedreno";
            case RENDERER_PANFROST: return "Panfrost";
            default: return rendererId;
        }
    }
}
