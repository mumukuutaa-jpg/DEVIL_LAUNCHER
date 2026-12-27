package net.kdt.pojavlaunch.sound;

import org.junit.Test;
import static org.junit.Assert.*;

public class ClickGestureTest {
    @Test public void quickTapPlaysOnlyOnce() {
        ClickGesture gesture = new ClickGesture();
        gesture.start(10, 20, 8, 100);
        assertTrue(gesture.finish(13, 22, 200, 500));
        assertFalse(gesture.finish(13, 22, 201, 500));
    }
    @Test public void dragsLongPressesAndCancelStaySilent() {
        ClickGesture gesture = new ClickGesture();
        gesture.start(0, 0, 8, 0);
        gesture.move(9, 0);
        assertFalse(gesture.finish(0, 0, 50, 500));
        gesture.start(0, 0, 8, 0);
        assertFalse(gesture.finish(0, 0, 500, 500));
        gesture.start(0, 0, 8, 0);
        gesture.cancel();
        assertFalse(gesture.finish(0, 0, 100, 500));
    }
}
