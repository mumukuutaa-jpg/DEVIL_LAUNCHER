package net.kdt.pojavlaunch.discord;

/**
 * Pure text helpers for the Rich Presence activity card.
 *
 * <p>Kept free of Android and SDK types on purpose: this is the only part of
 * the feature that can be unit tested on the JVM, and it is also the privacy
 * boundary - only the game version and the mod loader ever leave the device.
 */
public final class DiscordPresenceText {

    /** Discord rejects details/state longer than 128 characters. */
    private static final int MAX_FIELD = 128;

    public static final String LAUNCHER_DETAILS = "In the launcher";
    public static final String LAUNCHER_STATE = "Devil Launcher Pro \u00b7 Crimson Edition";

    /** Empty: the Discord client falls back to the application icon. */
    public static final String LARGE_IMAGE_KEY = "";
    public static final String LARGE_IMAGE_TEXT = "Devil Launcher Pro";

    private DiscordPresenceText() {}

    public static String launchingDetails(String versionId) {
        String version = prettyVersion(versionId);
        return version.isEmpty() ? "Launching Minecraft" : "Launching Minecraft " + version;
    }

    public static String playingDetails(String versionId) {
        String version = prettyVersion(versionId);
        return version.isEmpty() ? "Playing Minecraft" : "Playing Minecraft " + version;
    }

    public static String stateFor(String versionId) {
        return loaderFor(versionId) + " \u00b7 Devil Launcher Pro";
    }

    /** Best-effort loader name from a resolved version id. */
    public static String loaderFor(String versionId) {
        String id = versionId == null ? "" : versionId.toLowerCase(java.util.Locale.ROOT);
        if (id.contains("neoforge")) return "NeoForge";
        if (id.contains("fabric")) return "Fabric";
        if (id.contains("quilt")) return "Quilt";
        if (id.contains("optifine")) return "OptiFine";
        if (id.contains("forge")) return "Forge";
        return "Vanilla";
    }

    /**
     * Extracts the Minecraft version from ids like
     * {@code fabric-loader-0.16.9-1.21.4} or {@code 1.20.1-forge-47.2.0}.
     */
    public static String prettyVersion(String versionId) {
        if (versionId == null || versionId.isEmpty()) return "";

        String[] parts = versionId.split("-");
        int start = -1;
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].startsWith("1.") || parts[i].startsWith("2.")) {
                start = i;
                break;
            }
        }
        if (start < 0) {
            for (int i = 0; i < parts.length; i++) {
                if (!parts[i].isEmpty() && Character.isDigit(parts[i].charAt(0))) {
                    start = i;
                    break;
                }
            }
        }
        if (start < 0) return sanitize(versionId);

        StringBuilder out = new StringBuilder();
        for (int i = start; i < parts.length; i++) {
            if (out.length() > 0) out.append('-');
            out.append(parts[i]);
        }
        return sanitize(out.toString());
    }

    /** Strips control characters and caps the length Discord accepts. */
    public static String sanitize(String value) {
        if (value == null) return null;
        StringBuilder out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= 0x20 && c != 0x7f) out.append(c);
        }
        String cleaned = out.toString().trim();
        if (cleaned.length() > MAX_FIELD) cleaned = cleaned.substring(0, MAX_FIELD);
        return cleaned;
    }
}
