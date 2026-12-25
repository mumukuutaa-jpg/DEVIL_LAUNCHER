package net.kdt.pojavlaunch.coins;

import android.content.Context;
import android.content.SharedPreferences;

public class CoinsManager {
    private static final String PREFS_NAME = "devil_coins_prefs";
    private static final String KEY_COINS = "coins_amount";

    public static long getCoins(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_COINS, 0);
    }

    public static void addCoins(Context ctx, long amount) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long current = prefs.getLong(KEY_COINS, 0);
        prefs.edit().putLong(KEY_COINS, current + amount).apply();
    }

    public static boolean spendCoins(Context ctx, long amount) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long current = prefs.getLong(KEY_COINS, 0);
        if (current >= amount) {
            prefs.edit().putLong(KEY_COINS, current - amount).apply();
            return true;
        }
        return false;
    }
}
