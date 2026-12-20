package net.kdt.pojavlaunch.marketplace;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class DailyStreakTest {
    @Test public void sevenDayRewardsRepeatWithoutResettingCount() {
        assertEquals(1, DailyStreak.nextRewardDay(0, 0, false));
        assertEquals(7, DailyStreak.nextRewardDay(6, 0, false));
        assertEquals(1, DailyStreak.nextRewardDay(7, 0, false));
        assertEquals(8, DailyStreak.nextCount(7, false));
    }

    @Test public void countIsBoundedAndExpiresSafely() {
        assertEquals(10000, DailyStreak.nextCount(9999, false));
        assertEquals(10000, DailyStreak.nextCount(10000, false));
        assertEquals(10000, DailyStreak.boundedCount(Long.MAX_VALUE));
        assertEquals(0, DailyStreak.boundedCount(-1));
        assertEquals(1, DailyStreak.nextCount(10000, true));
        assertEquals(1, DailyStreak.nextRewardDay(10000, 0, true));
        assertEquals(5, DailyStreak.nextRewardDay(10000, 0, false));
        assertEquals(6, DailyStreak.nextRewardDay(10000, 5, false));
        assertEquals(1, DailyStreak.nextRewardDay(10000, 7, false));
        assertEquals(1, DailyStreak.nextRewardDay(7, 3, false));
    }
}
