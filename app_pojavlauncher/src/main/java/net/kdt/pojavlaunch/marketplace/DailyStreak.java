package net.kdt.pojavlaunch.marketplace;

/** Bounded consecutive-day count and the independent seven-day reward cycle. */
public final class DailyStreak {
    public static final int MAX_COUNT = 10_000;
    public static final int REWARD_DAYS = 7;

    private DailyStreak() { }

    public static int boundedCount(long count) {
        return (int) Math.max(0L, Math.min((long) MAX_COUNT, count));
    }

    /** Day in the reward cycle for the next claim, not the total streak. */
    public static int nextRewardDay(long count, long lastRewardDay, boolean expired) {
        if (expired) return 1;
        int bounded = boundedCount(count);
        // Once the count is saturated, keep the reward cycle advancing. Below
        // the cap, derive the day from count for compatibility with older apps.
        if (bounded == MAX_COUNT && lastRewardDay >= 1 && lastRewardDay <= REWARD_DAYS)
            return (int) (lastRewardDay % REWARD_DAYS) + 1;
        return (bounded % REWARD_DAYS) + 1;
    }

    /** Consecutive-day count after the next successful claim. */
    public static int nextCount(long count, boolean expired) {
        return expired ? 1 : Math.min(MAX_COUNT, boundedCount(count) + 1);
    }
}
