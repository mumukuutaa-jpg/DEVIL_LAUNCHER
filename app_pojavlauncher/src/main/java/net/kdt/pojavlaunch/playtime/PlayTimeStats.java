package net.kdt.pojavlaunch.playtime;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/** Pure aggregation of foreground intervals, using local calendar boundaries. */
public final class PlayTimeStats {
    public static final class Interval {
        public final String session, profile;
        public final long sessionStart, start, end;
        public Interval(String session, String profile, long sessionStart, long start, long end) {
            this.session = session; this.profile = profile; this.sessionStart = sessionStart;
            this.start = start; this.end = end;
        }
    }
    public long total, today, yesterday, lastWeek, month, lastPlayed;
    public final long[] week = new long[7];
    public int sessions, todaySessions, bestStreak;
    public String topProfile, topDay, favouriteTime;

    public static PlayTimeStats calculate(List<Interval> intervals, long now, TimeZone zone) {
        PlayTimeStats out = new PlayTimeStats();
        Calendar today = day(now, zone);
        Calendar monday = (Calendar) today.clone();
        monday.add(Calendar.DAY_OF_MONTH, -((monday.get(Calendar.DAY_OF_WEEK) + 5) % 7));
        Calendar previousMonday = (Calendar) monday.clone(); previousMonday.add(Calendar.DAY_OF_MONTH, -7);
        Calendar tomorrow = (Calendar) today.clone(); tomorrow.add(Calendar.DAY_OF_MONTH, 1);
        Calendar yesterday = (Calendar) today.clone(); yesterday.add(Calendar.DAY_OF_MONTH, -1);
        Calendar monthStart = (Calendar) today.clone(); monthStart.set(Calendar.DAY_OF_MONTH, 1);
        Calendar nextMonth = (Calendar) monthStart.clone(); nextMonth.add(Calendar.MONTH, 1);
        Set<String> sessions = new HashSet<>(), todays = new HashSet<>();
        Map<String, Long> profiles = new HashMap<>(), dates = new HashMap<>();
        Map<String, Long> dateStarts = new HashMap<>();
        long[] hours = new long[4];
        for (Interval interval : intervals) {
            if (interval.end <= interval.start || interval.start <= 0) continue;
            long duration = interval.end - interval.start;
            out.total += duration;
            out.lastPlayed = Math.max(out.lastPlayed, interval.end);
            sessions.add(interval.session);
            if (interval.end > today.getTimeInMillis() && interval.start < tomorrow.getTimeInMillis())
                todays.add(interval.session);
            String profile = interval.profile == null || interval.profile.isEmpty() ? "Unknown profile" : interval.profile;
            profiles.put(profile, profiles.containsKey(profile) ? profiles.get(profile) + duration : duration);
            long cursor = interval.start;
            while (cursor < interval.end) {
                Calendar hour = Calendar.getInstance(zone); hour.setTimeInMillis(cursor);
                int bucket = hour.get(Calendar.HOUR_OF_DAY) / 6;
                Calendar next = (Calendar) hour.clone();
                next.set(Calendar.MINUTE, 0); next.set(Calendar.SECOND, 0); next.set(Calendar.MILLISECOND, 0);
                next.add(Calendar.HOUR_OF_DAY, 1);
                long boundary = next.getTimeInMillis();
                if (boundary <= cursor) boundary = cursor + 60_000L;
                long end = Math.min(interval.end, boundary);
                long piece = end - cursor;
                hours[bucket] += piece;
                Calendar d = day(cursor, zone);
                long ds = d.getTimeInMillis();
                String key = String.format(Locale.US, "%04d-%02d-%02d", d.get(Calendar.YEAR), d.get(Calendar.MONTH)+1, d.get(Calendar.DAY_OF_MONTH));
                dates.put(key, dates.containsKey(key) ? dates.get(key) + piece : piece);
                dateStarts.put(key, ds);
                if (ds == today.getTimeInMillis()) out.today += piece;
                if (ds == yesterday.getTimeInMillis()) out.yesterday += piece;
                if (ds >= previousMonday.getTimeInMillis() && ds < monday.getTimeInMillis()) out.lastWeek += piece;
                if (ds >= monthStart.getTimeInMillis() && ds < nextMonth.getTimeInMillis()) out.month += piece;
                Calendar weekDay = (Calendar) monday.clone();
                for (int i=0; i<7; i++) {
                    if (ds == weekDay.getTimeInMillis()) { out.week[i] += piece; break; }
                    weekDay.add(Calendar.DAY_OF_MONTH, 1);
                }
                cursor = end;
            }
        }
        out.sessions = sessions.size(); out.todaySessions = todays.size();
        long best = 0;
        for (Map.Entry<String, Long> e : profiles.entrySet())
            if (e.getValue() > best || (e.getValue() == best && out.topProfile != null && e.getKey().compareTo(out.topProfile) < 0)) {
                best=e.getValue(); out.topProfile=e.getKey();
            }
        List<String> ordered = new ArrayList<>(dates.keySet()); Collections.sort(ordered);
        long top = 0; int streak = 0; Calendar expected = null;
        for (String date : ordered) {
            long start = dateStarts.get(date);
            if (expected != null && expected.getTimeInMillis() == start) streak++; else streak=1;
            out.bestStreak = Math.max(out.bestStreak, streak);
            expected = day(start, zone); expected.add(Calendar.DAY_OF_MONTH, 1);
            if (dates.get(date) > top) { top=dates.get(date); out.topDay=date; }
        }
        String[] labels = {"Night · 00–06", "Morning · 06–12", "Afternoon · 12–18", "Evening · 18–24"};
        int favourite = 0; for (int i=1; i<4; i++) if (hours[i] > hours[favourite]) favourite=i;
        if (out.total > 0) out.favouriteTime=labels[favourite];
        return out;
    }
    private static Calendar day(long time, TimeZone zone) {
        Calendar c=Calendar.getInstance(zone); c.setTimeInMillis(time);
        c.set(Calendar.HOUR_OF_DAY,0); c.set(Calendar.MINUTE,0); c.set(Calendar.SECOND,0); c.set(Calendar.MILLISECOND,0);
        return c;
    }
}
