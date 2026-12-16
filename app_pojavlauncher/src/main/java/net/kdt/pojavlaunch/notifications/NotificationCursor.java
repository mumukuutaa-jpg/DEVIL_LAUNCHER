package net.kdt.pojavlaunch.notifications;

/** Ordering for same-millisecond events without losing notifications across chats. */
final class NotificationCursor {
    private NotificationCursor() { }
    static boolean newer(long timestamp, String id, long previous, String previousId,
                         boolean hasPrevious) {
        if (timestamp <= 0 || id == null || id.isEmpty()) return false;
        if (!hasPrevious) return timestamp > previous;
        if (timestamp != previous) return timestamp > previous;
        return id.compareTo(previousId == null ? "" : previousId) > 0;
    }
}
