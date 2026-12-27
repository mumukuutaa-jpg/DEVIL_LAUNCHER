package net.kdt.pojavlaunch.recorder;

/** One fail-closed gate shared by the recorder UI, service and shop. */
public final class RecorderAvailability {
    private RecorderAvailability() { }
    public static boolean isAvailable() { return false; }
}
