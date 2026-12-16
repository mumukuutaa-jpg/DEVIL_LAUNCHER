package net.kdt.pojavlaunch.notifications;

import org.junit.Test;
import static org.junit.Assert.*;

public class NotificationCursorTest {
    @Test public void baselineDoesNotReplayOldEvents() {
        assertFalse(NotificationCursor.newer(99, "a", 100, "", false));
        assertFalse(NotificationCursor.newer(100, "a", 100, "", false));
        assertTrue(NotificationCursor.newer(101, "a", 100, "", false));
    }
    @Test public void equalTimeUsesStableEventId() {
        assertFalse(NotificationCursor.newer(100, "a", 100, "a", true));
        assertFalse(NotificationCursor.newer(100, "a", 100, "b", true));
        assertTrue(NotificationCursor.newer(100, "c", 100, "b", true));
    }
    @Test public void rejectsInvalidAndOldEvents() {
        assertFalse(NotificationCursor.newer(0, "x", 0, "", false));
        assertFalse(NotificationCursor.newer(200, "", 100, "a", true));
        assertFalse(NotificationCursor.newer(99, "z", 100, "a", true));
        assertTrue(NotificationCursor.newer(101, "a", 100, "z", true));
    }
}
