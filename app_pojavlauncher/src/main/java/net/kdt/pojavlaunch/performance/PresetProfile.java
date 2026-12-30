package net.kdt.pojavlaunch.performance;

/** Values used by the existing one-click device optimizer. Never changes a renderer or JVM args. */
public enum PresetProfile {
    LOW("low", PerformanceMode.PERFORMANCE, 70, false, "2", false),
    MEDIUM("med", PerformanceMode.NORMAL, 85, true, "1", true),
    HIGH("high", PerformanceMode.MAXIMUM, 100, true, "0", true);

    public final String key;
    public final PerformanceMode mode;
    public final int resolution;
    public final boolean vsync, alternateSurface;
    public final String fsr;
    PresetProfile(String key, PerformanceMode mode, int resolution, boolean vsync, String fsr, boolean alternateSurface) {
        this.key=key; this.mode=mode; this.resolution=resolution; this.vsync=vsync;
        this.fsr=fsr; this.alternateSurface=alternateSurface;
    }
    public static PresetProfile forIndex(int index) {
        return index == 0 ? LOW : index == 1 ? MEDIUM : HIGH;
    }
    public int requestedRam(int maxRam, int highRam) {
        switch (this) {
            case LOW: return Math.min(1536, maxRam);
            case MEDIUM: return Math.min(3072, maxRam);
            default: return Math.max(4096, Math.min(highRam, maxRam));
        }
    }
}
