package net.kdt.pojavlaunch.playtime;

import org.junit.Test;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.TimeZone;
import static org.junit.Assert.*;

public class PlayTimeStatsTest {
    private static final TimeZone UTC=TimeZone.getTimeZone("UTC");
    private static long time(int day,int hour,int minute) {
        Calendar c=Calendar.getInstance(UTC); c.clear(); c.set(2026, Calendar.DECEMBER, day, hour, minute); return c.getTimeInMillis();
    }
    @Test public void splitsMidnightAndCountsOneSessionPerDay() {
        long start=time(27,23,30), end=time(28,0,30);
        PlayTimeStats s=PlayTimeStats.calculate(Arrays.asList(
                new PlayTimeStats.Interval("one","Profile A",start,start,end),
                new PlayTimeStats.Interval("one","Profile A",start,time(28,1,0),time(28,1,30)),
                new PlayTimeStats.Interval("two","Profile B",time(21,12,0),time(21,12,0),time(21,13,0))
        ),time(28,12,0),UTC);
        assertEquals(150*60_000L,s.total);
        assertEquals(60*60_000L,s.today);
        assertEquals(30*60_000L,s.yesterday);
        assertEquals(90*60_000L,s.lastWeek);
        assertEquals(s.total,s.month);
        assertEquals(2,s.sessions); assertEquals(1,s.todaySessions);
        assertEquals(60*60_000L,s.week[0]); assertEquals(2,s.bestStreak);
        assertEquals("Profile A",s.topProfile); assertEquals("2026-12-21",s.topDay);
    }
    @Test public void emptyAndInvalidIntervalsDoNotInventPlay() {
        PlayTimeStats s=PlayTimeStats.calculate(Collections.singletonList(
                new PlayTimeStats.Interval("bad","x",time(28,0,0),time(28,1,0),time(28,0,0))),time(28,2,0),UTC);
        assertEquals(0,s.total); assertEquals(0,s.sessions); assertNull(s.topProfile);
        assertNull(s.favouriteTime); assertEquals(0,s.bestStreak);
    }
    @Test public void timezoneUsesLocalDate() {
        TimeZone zone=TimeZone.getTimeZone("Asia/Dhaka");
        long start=time(27,20,0),end=time(27,21,0);
        PlayTimeStats s=PlayTimeStats.calculate(Collections.singletonList(
                new PlayTimeStats.Interval("a","p",start,start,end)),time(28,1,0),zone);
        assertEquals(60*60_000L,s.today); assertEquals(0,s.yesterday); assertEquals(1,s.todaySessions);
    }
}
