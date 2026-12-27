package net.kdt.pojavlaunch.marketplace;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.MutableData;
import com.google.firebase.database.Query;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.Transaction;
import com.google.firebase.database.ValueEventListener;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.customcontrols.CustomControls;
import net.kdt.pojavlaunch.customcontrols.LayoutSanitizer;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * DEVIL LAUNCHER PRO — v1.0.4 Marketplace, Devil Coins &amp; Daily Rewards.
 *
 * <p>Everything lives in the canonical social RTDB instance. Single source of
 * truth for wallet is {@code users/{uid}/profile/coins}; the daily-reward node
 * mirrors that value in {@code users/{uid}/daily_rewards/coins} (req: both stay
 * in sync). All coin mutations are single root-level transactions so the two
 * mirrors can never drift.</p>
 *
 * <pre>
 * market_layouts/{layoutId}                  title, authorUid, authorName, tag, layoutJson,
 *                                           downloadCount, shareCode, createdAt
 * share_codes/{DV-XXXX}                      { layoutId, createdAt }
 * layout_installs/{layoutId}/{uid}           { uid, layoutId, at }  (one count per user)
 * users/{uid}/profile/coins                  long — canonical Devil Coins balance
 * users/{uid}/profile/owned_colors/{key}     true
 * users/{uid}/profile/active_name_color      color key or null
 * users/{uid}/daily_rewards/{...}            last_claim_timestamp, streak_count, coins
 * </pre>
 *
 * <p>Every public method degrades gracefully: no callback is ever invoked with
 * a null on error, and bad JSON / missing codes are reported as readable strings.</p>
 */
public final class FirebaseMarketplaceRepository {

    private static final String TAG = "DevilMarket";

    public static final String NODE_MARKET_LAYOUTS = "market_layouts";
    public static final String NODE_SHARE_CODES = "share_codes";
    public static final String NODE_LAYOUT_INSTALLS = "layout_installs";
    public static final String NODE_USERS = "users";
    public static final String NODE_PROFILE = "profile";
    public static final String NODE_DAILY_REWARDS = "daily_rewards";

    public static final String KEY_COINS = "coins";
    public static final String KEY_OWNED_COLORS = "owned_colors";
    public static final String KEY_ACTIVE_NAME_COLOR = "active_name_color";
    public static final String KEY_LAST_CLAIM = "last_claim_timestamp";
    public static final String KEY_STREAK = "streak_count";
    public static final String KEY_REWARD_DAY = "reward_day";

    /** 7-day repeating curve: 50, 75, 100, 125, 150, 200, 500. */
    public static final int[] STREAK_REWARDS = {50, 75, 100, 125, 150, 200, 500};
    public static final long CLAIM_INTERVAL_MS = 24L * 60L * 60L * 1000L;
    public static final long STREAK_RESET_MS = 48L * 60L * 60L * 1000L;
    public static final int CREATOR_REWARD = 10;

    private static final char[] CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final String CODE_PREFIX = "DV-";
    private static final int MAX_JSON_LENGTH = 512 * 1024;

    private FirebaseMarketplaceRepository() {
    }

    // ───────────────────────────── models ─────────────────────────────

    public static final class MarketLayout {
        public String id = "";
        public String title = "";
        public String authorUid = "";
        public String authorName = "";
        public String tag = "";
        public String layoutJson = "";
        public String shareCode = "";
        public long downloadCount = 0L;
        public long createdAt = 0L;
        /** Marketplace 2.0 optional metadata (old nodes default to Controls). */
        public String category = "Controls";
        public double rating = 0.0;
        public long ratingCount = 0L;
        public double ratingSum = 0.0;

        public String safeFileName() {
            String clean = title == null ? "" : title.replaceAll("[^A-Za-z0-9._-]", "_").trim();
            if (clean.isEmpty()) clean = "market_layout";
            if (!clean.toLowerCase(Locale.ROOT).endsWith(".json")) clean += ".json";
            return clean;
        }
    }

    public static final class ShopColor {
        public final String key;
        public final String label;
        public final int argb;
        public final int price;

        public ShopColor(String key, String label, int argb, int price) {
            this.key = key;
            this.label = label;
            this.argb = argb;
            this.price = price;
        }

        public String priceLabel() {
            return String.format(Locale.US, "%,d", price);
        }
    }

    /** Derived daily-reward view model — never stored, computed from the node. */
    public static final class DailyState {
        public long lastClaimTimestamp = 0L;
        public int streakCount = 0;
        public long coins = 0L;
        public boolean canClaim = false;
        public long hoursUntilClaim = 0L;
        public long millisUntilClaim = 0L;
        public int nextStreak = 1;
        public int nextReward = STREAK_REWARDS[0];
        public boolean streakResets = false;
    }

    public interface ResultCallback {
        void onSuccess(@NonNull String message);
        void onError(@NonNull String message);
    }

    public interface UploadCallback {
        void onSuccess(@NonNull String layoutId, @NonNull String shareCode);
        void onError(@NonNull String message);
    }

    public interface LayoutCallback {
        void onLayout(@NonNull MarketLayout layout);
        void onError(@NonNull String message);
    }

    public interface LayoutsListener {
        void onLayouts(@NonNull List<MarketLayout> layouts);
        void onError(@NonNull String message);
    }

    public interface ProfileListener {
        void onProfile(long coins, @NonNull Set<String> ownedColors, @Nullable String activeColor,
                       boolean watermarkRemoved, @NonNull Set<String> ownedCosmetics);
        void onError(@NonNull String message);
    }

    public interface DailyListener {
        void onState(@NonNull DailyState state);
        void onError(@NonNull String message);
    }

    public interface ClaimCallback {
        void onClaimed(int streak, int reward, long newBalance);
        void onError(@NonNull String message);
    }

    public interface ColorCallback {
        void onColor(@Nullable String key, @Nullable Integer argb);
        void onError(@NonNull String message);
    }

    // ───────────────────────────── catalog ─────────────────────────────

    private static final List<ShopColor> SHOP_COLORS = buildColors();

    @NonNull
    public static List<ShopColor> shopColors() {
        return SHOP_COLORS;
    }

    @Nullable
    public static ShopColor colorByKey(@Nullable String key) {
        if (TextUtils.isEmpty(key)) return null;
        for (ShopColor c : SHOP_COLORS) {
            if (c.key.equalsIgnoreCase(key)) return c;
        }
        return null;
    }

    /** Convenience for Global Chat (Day 2): resolve a stored color key to ARGB. */
    @Nullable
    public static Integer colorArgb(@Nullable String key) {
        ShopColor c = colorByKey(key);
        return c == null ? null : c.argb;
    }

    @NonNull
    public static String displayName(@NonNull Context ctx) {
        try {
            String name = FirebaseSocialManager.resolveIdentity(ctx).displayName();
            return TextUtils.isEmpty(name) ? "Player" : name;
        } catch (Throwable t) {
            return "Player";
        }
    }

    private static List<ShopColor> buildColors() {
        List<ShopColor> list = new ArrayList<>();
        // 1,000 – 5,000
        list.add(new ShopColor("white", "White", 0xFFFFFFFF, 1000));
        list.add(new ShopColor("light_gray", "Light Gray", 0xFFD3D3D3, 1000));
        list.add(new ShopColor("blue", "Blue", 0xFF3B82F6, 2000));
        list.add(new ShopColor("green", "Green", 0xFF22C55E, 2000));
        list.add(new ShopColor("yellow", "Yellow", 0xFFFDE047, 2500));
        list.add(new ShopColor("orange", "Orange", 0xFFF97316, 3000));
        list.add(new ShopColor("cyan", "Cyan", 0xFF22D3EE, 3500));
        list.add(new ShopColor("brown", "Brown", 0xFF9A6B4F, 5000));
        // 10,000 – 25,000
        list.add(new ShopColor("crimson_red", "Crimson Red", 0xFFE50914, 10000));
        list.add(new ShopColor("sakura_pink", "Sakura Pink", 0xFFFF8FB8, 10000));
        list.add(new ShopColor("purple", "Purple", 0xFFA855F7, 12000));
        list.add(new ShopColor("lime", "Lime", 0xFFA3E635, 12000));
        list.add(new ShopColor("teal", "Teal", 0xFF14B8A6, 15000));
        list.add(new ShopColor("gold", "Gold", 0xFFFFC628, 18000));
        list.add(new ShopColor("coral", "Coral", 0xFFFF7F72, 20000));
        list.add(new ShopColor("indigo", "Indigo", 0xFF6366F1, 25000));
        // 50,000 – 100,000
        list.add(new ShopColor("midnight_violet", "Midnight Violet", 0xFF6D28D9, 50000));
        list.add(new ShopColor("blood_red", "Blood Red", 0xFF8B0000, 55000));
        list.add(new ShopColor("neon_magenta", "Neon Magenta", 0xFFFF00D9, 60000));
        list.add(new ShopColor("electric_cyan", "Electric Cyan", 0xFF00F0FF, 70000));
        list.add(new ShopColor("emerald", "Emerald", 0xFF10B981, 80000));
        list.add(new ShopColor("royal_gold", "Royal Gold", 0xFFFFD700, 100000));
        return Collections.unmodifiableList(list);
    }

    // ───────────────────────────── refs ─────────────────────────────

    @NonNull
    private static DatabaseReference root() {
        return FirebaseSocialManager.db().getReference();
    }

    @NonNull
    private static DatabaseReference userRef(@NonNull String uid) {
        return root().child(NODE_USERS).child(uid);
    }

    @NonNull
    private static DatabaseReference profileRef(@NonNull String uid) {
        return userRef(uid).child(NODE_PROFILE);
    }

    @NonNull
    public static FirebaseSocialManager.Identity identity(@NonNull Context ctx) {
        return FirebaseSocialManager.resolveIdentity(ctx);
    }

    // ───────────────────────────── profile / wallet ─────────────────────────────

    /** Creates the profile node with safe defaults if it does not exist yet. */
    public static void ensureProfile(@NonNull FirebaseSocialManager.Identity id,
                                     @Nullable ResultCallback callback) {
        try {
            DatabaseReference ref = profileRef(id.uid);
            ref.addListenerForSingleValueEvent(new ValueEventListener() {
                @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                    Map<String, Object> defaults = new HashMap<>();
                    if (!snapshot.child(KEY_COINS).exists()) defaults.put(KEY_COINS, 0L);
                    if (!snapshot.child(KEY_OWNED_COLORS).exists()) defaults.put(KEY_OWNED_COLORS, new HashMap<>());
                    if (!snapshot.hasChild(KEY_ACTIVE_NAME_COLOR)) defaults.put(KEY_ACTIVE_NAME_COLOR, null);
                    if (defaults.isEmpty()) {
                        if (callback != null) callback.onSuccess("Profile ready");
                        return;
                    }
                    ref.updateChildren(defaults, (error, ignored) -> {
                        if (callback == null) return;
                        if (error == null) callback.onSuccess("Profile ready");
                        else callback.onError(readable(error));
                    });
                }

                @Override public void onCancelled(@NonNull DatabaseError error) {
                    if (callback != null) callback.onError(readable(error));
                }
            });
        } catch (Throwable t) {
            if (callback != null) callback.onError(readable(t));
        }
    }

    /** Live wallet listener. Owned colors + equipped color are delivered together. */
    @NonNull
    public static ValueEventListener observeProfile(@NonNull String uid,
                                                    @NonNull ProfileListener listener) {
        ValueEventListener v = new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                long coins = number(snapshot.child(KEY_COINS).getValue());
                Set<String> owned = new HashSet<>();
                DataSnapshot ownedNode = snapshot.child(KEY_OWNED_COLORS);
                for (DataSnapshot child : ownedNode.getChildren()) {
                    if (Boolean.TRUE.equals(child.getValue(Boolean.class)) && child.getKey() != null) {
                        owned.add(child.getKey());
                    }
                }
                String active = string(snapshot.child(KEY_ACTIVE_NAME_COLOR).getValue());
                boolean watermarkRemoved = Boolean.TRUE.equals(snapshot.child("watermark_removed").getValue(Boolean.class));
                Set<String> cosmetics = new HashSet<>();
                for (DataSnapshot child : snapshot.child("owned_cosmetics").getChildren())
                    if (child.getKey() != null && Boolean.TRUE.equals(child.getValue(Boolean.class)))
                        cosmetics.add(child.getKey());
                listener.onProfile(coins, owned, TextUtils.isEmpty(active) ? null : active, watermarkRemoved, cosmetics);
            }

            @Override public void onCancelled(@NonNull DatabaseError error) {
                listener.onError(readable(error));
            }
        };
        try {
            profileRef(uid).addValueEventListener(v);
        } catch (Throwable t) {
            listener.onError(readable(t));
        }
        return v;
    }

    public static void removeProfileListener(@NonNull String uid, @NonNull ValueEventListener v) {
        try { profileRef(uid).removeEventListener(v); } catch (Throwable ignored) { }
    }

    /**
     * Day 2 hook: Global Chat reads {@code users/{uid}/profile/active_name_color}
     * through this method. Returns the key plus its resolved ARGB when available.
     */
    public static void getActiveNameColor(@NonNull String uid, @NonNull ColorCallback callback) {
        try {
            profileRef(uid).child(KEY_ACTIVE_NAME_COLOR)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                            String key = string(snapshot.getValue());
                            callback.onColor(TextUtils.isEmpty(key) ? null : key, colorArgb(key));
                        }

                        @Override public void onCancelled(@NonNull DatabaseError error) {
                            callback.onError(readable(error));
                        }
                    });
        } catch (Throwable t) {
            callback.onError(readable(t));
        }
    }

    /** Buys a color atomically: checks ownership + balance, deducts, mirrors wallet. */
    public static void buyColor(@NonNull String uid, @NonNull String colorKey,
                                @NonNull ResultCallback callback) {
        final ShopColor color = colorByKey(colorKey);
        if (color == null) {
            callback.onError("Unknown color.");
            return;
        }
        final AtomicReference<String> reason = new AtomicReference<>("Not enough Devil Coins.");
        try {
            userRef(uid).runTransaction(new Transaction.Handler() {
                @NonNull @Override public Transaction.Result doTransaction(@NonNull MutableData data) {
                    MutableData profile = data.child(NODE_PROFILE);
                    long balance = number(profile.child(KEY_COINS).getValue());
                    if (Boolean.TRUE.equals(profile.child(KEY_OWNED_COLORS).child(color.key).getValue(Boolean.class))) {
                        reason.set("You already own this color.");
                        return Transaction.abort();
                    }
                    if (balance < color.price) {
                        reason.set("Not enough Devil Coins. You need " + color.priceLabel() + ".");
                        return Transaction.abort();
                    }
                    data.child(NODE_PROFILE).child(KEY_COINS).setValue(balance - color.price);
                    data.child(NODE_PROFILE).child(KEY_OWNED_COLORS).child(color.key).setValue(true);
                    data.child(NODE_DAILY_REWARDS).child(KEY_COINS).setValue(balance - color.price);
                    return Transaction.success(data);
                }

                @Override public void onComplete(@Nullable DatabaseError error, boolean committed,
                                                 @Nullable DataSnapshot snapshot) {
                    if (error != null) callback.onError(readable(error));
                    else if (!committed) callback.onError(reason.get());
                    else callback.onSuccess(color.label + " unlocked for " + color.priceLabel() + " coins");
                }
            });
        } catch (Throwable t) {
            callback.onError(readable(t));
        }
    }

    /** Idempotently spends from the canonical wallet and grants watermark removal in one transaction. */
    public static void buyWatermarkRemoval(@NonNull String uid, @NonNull ResultCallback callback) {
        if (!net.kdt.pojavlaunch.recorder.RecorderAvailability.isAvailable()) {
            callback.onError("Recorder is coming soon. Watermark purchases are unavailable."); return;
        }
        if (TextUtils.isEmpty(uid)) { callback.onError("Player identity unavailable."); return; }
        try {
            userRef(uid).addListenerForSingleValueEvent(new ValueEventListener() {
                @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                    if (!snapshot.exists()) {
                        callback.onError("Profile is unavailable. Connect and try again.");
                        return;
                    }
                    runWatermarkTransaction(uid, callback);
                }
                @Override public void onCancelled(@NonNull DatabaseError error) {
                    callback.onError(readable(error));
                }
            });
        } catch (Throwable error) { callback.onError(readable(error)); }
    }

    private static void runWatermarkTransaction(@NonNull String uid, @NonNull ResultCallback callback) {
        final AtomicReference<String> reason = new AtomicReference<>("Not enough Devil Coins. You need 30,000.");
        try {
            userRef(uid).runTransaction(new Transaction.Handler() {
                @NonNull @Override public Transaction.Result doTransaction(@NonNull MutableData data) {
                    if (data.getValue() == null) {
                        reason.set("Profile is unavailable. Connect and try again.");
                        return Transaction.abort();
                    }
                    MutableData profile = data.child(NODE_PROFILE);
                    if (Boolean.TRUE.equals(profile.child("watermark_removed").getValue(Boolean.class)))
                        return Transaction.success(data);
                    long balance = number(profile.child(KEY_COINS).getValue());
                    if (balance < 30000L) return Transaction.abort();
                    profile.child(KEY_COINS).setValue(balance - 30000L);
                    profile.child("watermark_removed").setValue(true);
                    data.child(NODE_DAILY_REWARDS).child(KEY_COINS).setValue(balance - 30000L);
                    return Transaction.success(data);
                }
                @Override public void onComplete(@Nullable DatabaseError error, boolean committed,
                                                 @Nullable DataSnapshot snapshot) {
                    if (error != null) callback.onError(readable(error));
                    else if (!committed) callback.onError(reason.get());
                    else if (snapshot == null || !Boolean.TRUE.equals(snapshot.child(NODE_PROFILE)
                            .child("watermark_removed").getValue(Boolean.class)))
                        callback.onError("Unlock could not be confirmed.");
                    else callback.onSuccess("Watermark removal unlocked.");
                }
            }, false);
        } catch (Throwable error) { callback.onError(readable(error)); }
    }

    /** Buy a single fixed-price cosmetic with the entitlement and both wallet mirrors atomic. */
    public static void buyCosmetic(@NonNull String uid, @NonNull String key, @NonNull ResultCallback callback) {
        if (TextUtils.isEmpty(uid) || !CosmeticCatalog.isPurchasable(key)) {
            callback.onError("Unknown cosmetic or player."); return;
        }
        try {
            userRef(uid).addListenerForSingleValueEvent(new ValueEventListener() {
                @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                    if (!snapshot.exists()) { callback.onError("Profile unavailable."); return; }
                    try {
                        userRef(uid).runTransaction(new Transaction.Handler() {
                            @NonNull @Override public Transaction.Result doTransaction(@NonNull MutableData data) {
                                if (data.getValue() == null) return Transaction.abort();
                                MutableData profile = data.child(NODE_PROFILE);
                                MutableData entitlement = profile.child("owned_cosmetics").child(key);
                                if (Boolean.TRUE.equals(entitlement.getValue(Boolean.class))) return Transaction.success(data);
                                long balance = number(profile.child(KEY_COINS).getValue());
                                if (balance < CosmeticCatalog.PRICE) return Transaction.abort();
                                profile.child(KEY_COINS).setValue(balance - CosmeticCatalog.PRICE);
                                data.child(NODE_DAILY_REWARDS).child(KEY_COINS).setValue(balance - CosmeticCatalog.PRICE);
                                entitlement.setValue(true);
                                return Transaction.success(data);
                            }
                            @Override public void onComplete(@Nullable DatabaseError error, boolean committed,
                                                             @Nullable DataSnapshot result) {
                                if (error != null) callback.onError(readable(error));
                                else if (!committed) callback.onError("Not enough coins or profile unavailable.");
                                else if (result == null || !Boolean.TRUE.equals(result.child(NODE_PROFILE)
                                        .child("owned_cosmetics").child(key).getValue(Boolean.class)))
                                    callback.onError("Ownership could not be confirmed.");
                                else callback.onSuccess("Unlock confirmed.");
                            }
                        }, false);
                    } catch (Throwable error) { callback.onError(readable(error)); }
                }
                @Override public void onCancelled(@NonNull DatabaseError error) { callback.onError(readable(error)); }
            });
        } catch (Throwable error) { callback.onError(readable(error)); }
    }

    /** Equips an owned color; pass null to unequip. */
    public static void setActiveColor(@NonNull String uid, @Nullable String colorKey,
                                      @NonNull ResultCallback callback) {
        final String key = TextUtils.isEmpty(colorKey) ? null : colorKey;
        if (key != null && colorByKey(key) == null) {
            callback.onError("Unknown color.");
            return;
        }
        try {
            DatabaseReference ref = profileRef(uid).child(KEY_ACTIVE_NAME_COLOR);
            if (key == null) {
                ref.setValue(null, (error, ignored) -> {
                    if (error == null) callback.onSuccess("Name color removed");
                    else callback.onError(readable(error));
                });
                return;
            }
            profileRef(uid).child(KEY_OWNED_COLORS).child(key)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override public void onDataChange(@NonNull DataSnapshot owned) {
                            if (!Boolean.TRUE.equals(owned.getValue(Boolean.class))) {
                                callback.onError("Buy this color before equipping it.");
                                return;
                            }
                            ref.setValue(key, (error, ignored) -> {
                                if (error == null) {
                                    callback.onSuccess("Name color equipped: " + colorByKey(key).label);
                                } else callback.onError(readable(error));
                            });
                        }

                        @Override public void onCancelled(@NonNull DatabaseError error) {
                            callback.onError(readable(error));
                        }
                    });
        } catch (Throwable t) {
            callback.onError(readable(t));
        }
    }

    // ───────────────────────────── daily rewards ─────────────────────────────

    /**
     * Live view of the wallet ({@code users/{uid}/profile/coins}) plus the
     * {@code users/{uid}/daily_rewards} timestamps. One listener on the user
     * node keeps both values consistent with MarketplaceFragment.
     */
    @NonNull
    public static ValueEventListener observeDaily(@NonNull String uid,
                                                  @NonNull DailyListener listener) {
        ValueEventListener v = new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                DataSnapshot daily = snapshot.hasChild(NODE_DAILY_REWARDS)
                        ? snapshot.child(NODE_DAILY_REWARDS) : null;
                DailyState state = dailyState(daily, System.currentTimeMillis());
                // Canonical wallet: same path MarketplaceFragment observes.
                state.coins = number(snapshot.child(NODE_PROFILE).child(KEY_COINS).getValue());
                listener.onState(state);
            }

            @Override public void onCancelled(@NonNull DatabaseError error) {
                listener.onError(readable(error));
            }
        };
        try {
            userRef(uid).addValueEventListener(v);
        } catch (Throwable t) {
            listener.onError(readable(t));
        }
        return v;
    }

    public static void removeDailyListener(@NonNull String uid, @NonNull ValueEventListener v) {
        try { userRef(uid).removeEventListener(v); } catch (Throwable ignored) { }
    }

    @NonNull
    public static DailyState dailyState(@Nullable DataSnapshot snapshot, long now) {
        DailyState s = new DailyState();
        if (snapshot == null || !snapshot.exists()) {
            // A brand-new player has never claimed: first reward is immediately available.
            s.canClaim = true;
            s.millisUntilClaim = 0L;
            s.hoursUntilClaim = 0L;
            s.nextStreak = 1;
            s.nextReward = STREAK_REWARDS[0];
            return s;
        }
        s.lastClaimTimestamp = number(snapshot.child(KEY_LAST_CLAIM).getValue());
        s.streakCount = DailyStreak.boundedCount(number(snapshot.child(KEY_STREAK).getValue()));
        s.coins = number(snapshot.child(KEY_COINS).getValue());
        long elapsed = s.lastClaimTimestamp <= 0L ? Long.MAX_VALUE : now - s.lastClaimTimestamp;
        s.canClaim = elapsed >= CLAIM_INTERVAL_MS;
        if (s.canClaim) {
            s.millisUntilClaim = 0L;
            s.hoursUntilClaim = 0L;
        } else {
            long remaining = CLAIM_INTERVAL_MS - elapsed;
            if (remaining <= 0L) {
                s.canClaim = true;
                s.millisUntilClaim = 0L;
                s.hoursUntilClaim = 0L;
            } else {
                s.millisUntilClaim = remaining;
                s.hoursUntilClaim = (remaining + 3599999L) / 3600000L;
            }
        }
        s.streakResets = s.lastClaimTimestamp > 0L && elapsed > STREAK_RESET_MS;
        s.nextStreak = DailyStreak.nextRewardDay(s.streakCount,
                number(snapshot.child(KEY_REWARD_DAY).getValue()), s.streakResets);
        s.nextReward = STREAK_REWARDS[s.nextStreak - 1];
        return s;
    }

    /** Claims once per 24h; >48h resets to Day 1. Awards into wallet + mirror atomically. */
    public static void claimDaily(@NonNull String uid, @NonNull ClaimCallback callback) {
        final AtomicReference<String> reason = new AtomicReference<>("Come back tomorrow.");
        final long now = System.currentTimeMillis();
        try {
            userRef(uid).runTransaction(new Transaction.Handler() {
                final int[] awarded = {0, 0}; // streak, reward

                @NonNull @Override public Transaction.Result doTransaction(@NonNull MutableData data) {
                    MutableData daily = data.child(NODE_DAILY_REWARDS);
                    long last = number(daily.child(KEY_LAST_CLAIM).getValue());
                    long elapsed = last <= 0L ? Long.MAX_VALUE : now - last;
                    if (elapsed < CLAIM_INTERVAL_MS) {
                        reason.set("Come back tomorrow — reward already claimed today.");
                        return Transaction.abort();
                    }
                    long streak = number(daily.child(KEY_STREAK).getValue());
                    boolean expired = last > 0L && elapsed > STREAK_RESET_MS;
                    int rewardDay = DailyStreak.nextRewardDay(streak, number(daily.child(KEY_REWARD_DAY).getValue()), expired);
                    int nextStreak = DailyStreak.nextCount(streak, expired);
                    int reward = STREAK_REWARDS[rewardDay - 1];
                    long wallet = number(data.child(NODE_PROFILE).child(KEY_COINS).getValue());
                    long newBalance = wallet + reward;

                    // Same transaction: coins + streak first, lastClaim last.
                    // Aborting on any write/validation failure leaves all four untouched.
                    data.child(NODE_PROFILE).child(KEY_COINS).setValue(newBalance);
                    data.child(NODE_DAILY_REWARDS).child(KEY_COINS).setValue(newBalance);
                    data.child(NODE_DAILY_REWARDS).child(KEY_STREAK).setValue(nextStreak);
                    data.child(NODE_DAILY_REWARDS).child(KEY_REWARD_DAY).setValue(rewardDay);
                    data.child(NODE_DAILY_REWARDS).child(KEY_LAST_CLAIM).setValue(now);
                    awarded[0] = rewardDay;
                    awarded[1] = reward;
                    return Transaction.success(data);
                }

                @Override public void onComplete(@Nullable DatabaseError error, boolean committed,
                                                 @Nullable DataSnapshot snapshot) {
                    if (error != null) callback.onError(readable(error));
                    else if (!committed) callback.onError(reason.get());
                    else {
                        long balance = snapshot == null ? 0L
                                : number(snapshot.child(NODE_PROFILE).child(KEY_COINS).getValue());
                        callback.onClaimed(awarded[0], awarded[1], balance);
                    }
                }
            });
        } catch (Throwable t) {
            callback.onError(readable(t));
        }
    }

    // ───────────────────────────── market layouts ─────────────────────────────

    @NonNull
    public static ValueEventListener observeLayouts(@NonNull LayoutsListener listener) {
        ValueEventListener v = new ValueEventListener() {
            @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                List<MarketLayout> layouts = new ArrayList<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    MarketLayout l = layoutFrom(child);
                    if (l != null && !TextUtils.isEmpty(l.layoutJson)) layouts.add(l);
                }
                Collections.sort(layouts, (a, b) -> Long.compare(b.createdAt, a.createdAt));
                listener.onLayouts(layouts);
            }

            @Override public void onCancelled(@NonNull DatabaseError error) {
                listener.onError(readable(error));
            }
        };
        try {
            root().child(NODE_MARKET_LAYOUTS).addValueEventListener(v);
        } catch (Throwable t) {
            listener.onError(readable(t));
        }
        return v;
    }

    public static void removeLayoutsListener(@NonNull ValueEventListener v) {
        try { root().child(NODE_MARKET_LAYOUTS).removeEventListener(v); } catch (Throwable ignored) { }
    }

    /** Offline-safe JSON validation — never throws. */
    @Nullable
    public static String validateLayoutJson(@Nullable String json) {
        if (TextUtils.isEmpty(json)) return "The file is empty.";
        if (json.length() > MAX_JSON_LENGTH) return "This layout is too large (512 KB max).";
        try {
            CustomControls controls = Tools.GLOBAL_GSON.fromJson(json, CustomControls.class);
            if (controls == null) return "Invalid control layout JSON.";
            controls.applyDefaults();
            LayoutSanitizer.sanitizeLayout(controls);
            if (controls.mControlDataList.isEmpty()
                    && controls.mJoystickDataList.isEmpty()
                    && controls.mDrawerDataList.isEmpty()) {
                return "This layout has no controls.";
            }
            return null;
        } catch (Throwable t) {
            return "Invalid JSON: " + readable(t);
        }
    }

    public static void uploadLayout(@NonNull FirebaseSocialManager.Identity id,
                                    @NonNull String title, @NonNull String tag,
                                    @NonNull String layoutJson, @NonNull UploadCallback callback) {
        uploadLayout(id, title, tag, "Controls", layoutJson, callback);
    }

    public static void uploadLayout(@NonNull FirebaseSocialManager.Identity id,
                                    @NonNull String title, @NonNull String tag,
                                    @NonNull String category, @NonNull String layoutJson,
                                    @NonNull UploadCallback callback) {
        String error = validateLayoutJson(layoutJson);
        if (error != null) {
            callback.onError(error);
            return;
        }
        final String safeTitle = title.trim();
        if (safeTitle.length() < 2 || safeTitle.length() > 48) {
            callback.onError("Title must be 2–48 characters.");
            return;
        }
        final String safeTag = tag.trim().isEmpty() ? "Custom" : tag.trim();
        final String safeCategory = normalizeCategory(category);
        final DatabaseReference layoutsRef = root().child(NODE_MARKET_LAYOUTS);
        final String layoutId = layoutsRef.push().getKey();
        if (TextUtils.isEmpty(layoutId)) {
            callback.onError("Could not create a layout id. Are you offline?");
            return;
        }
        final String code = newShareCode();
        Map<String, Object> layout = new HashMap<>();
        layout.put("id", layoutId);
        layout.put("title", safeTitle);
        layout.put("authorUid", id.uid);
        layout.put("authorName", id.displayName());
        layout.put("tag", safeTag);
        layout.put("category", safeCategory);
        layout.put("layoutJson", layoutJson);
        layout.put("shareCode", code);
        layout.put("downloadCount", 0L);
        layout.put("rating", 0.0);
        layout.put("ratingCount", 0L);
        layout.put("ratingSum", 0.0);
        layout.put("createdAt", ServerValue.TIMESTAMP);
        layout.put("createdAtLocal", System.currentTimeMillis());

        Map<String, Object> codeEntry = new HashMap<>();
        codeEntry.put("layoutId", layoutId);
        codeEntry.put("title", safeTitle);
        codeEntry.put("createdAt", ServerValue.TIMESTAMP);

        Map<String, Object> updates = new HashMap<>();
        updates.put(NODE_MARKET_LAYOUTS + "/" + layoutId, layout);
        updates.put(NODE_SHARE_CODES + "/" + code, codeEntry);
        root().updateChildren(updates, (e, ignored) -> {
            if (e == null) callback.onSuccess(layoutId, code);
            else callback.onError(readable(e));
        });
    }

    @NonNull
    public static String normalizeCategory(@Nullable String raw) {
        String v = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (v.startsWith("cursor")) return "Cursors";
        if (v.startsWith("theme")) return "Themes";
        if (v.startsWith("modpack")) return "Modpacks";
        return "Controls";
    }

    /**
     * Adds a 1–5 star rating to a community layout (transaction keeps the cached
     * average and count consistent without overwriting other writers).
     */
    public static void rateLayout(@NonNull String layoutId, int stars,
                                  @NonNull ResultCallback callback) {
        final int safeStars = Math.max(1, Math.min(5, stars));
        if (TextUtils.isEmpty(layoutId)) {
            callback.onError("Layout not available for rating.");
            return;
        }
        try {
            root().child(NODE_MARKET_LAYOUTS).child(layoutId)
                    .runTransaction(new Transaction.Handler() {
                        @NonNull @Override
                        public Transaction.Result doTransaction(@NonNull MutableData data) {
                            if (data.getValue() == null) return Transaction.abort();
                            long count = number(data.child("ratingCount").getValue()) + 1L;
                            double sum = 0.0;
                            Object sumValue = data.child("ratingSum").getValue();
                            if (sumValue instanceof Number) sum = ((Number) sumValue).doubleValue();
                            else {
                                double current = 0.0;
                                Object currentValue = data.child("rating").getValue();
                                if (currentValue instanceof Number) current = ((Number) currentValue).doubleValue();
                                long oldCount = count - 1L;
                                sum = current * oldCount;
                            }
                            sum += safeStars;
                            data.child("ratingCount").setValue(count);
                            data.child("ratingSum").setValue(sum);
                            data.child("rating").setValue(sum / count);
                            return Transaction.success(data);
                        }

                        @Override public void onComplete(@Nullable DatabaseError error,
                                                         boolean committed,
                                                         @Nullable DataSnapshot snapshot) {
                            if (error != null) callback.onError(readable(error));
                            else if (!committed) callback.onError("This layout is no longer available.");
                            else callback.onSuccess("Thanks! Rating saved (" + safeStars + "★)");
                        }
                    });
        } catch (Throwable t) {
            callback.onError(readable(t));
        }
    }

    @NonNull
    private static String newShareCode() {
        StringBuilder sb = new StringBuilder(CODE_PREFIX);
        Random r = new Random();
        for (int i = 0; i < 4; i++) sb.append(CODE_ALPHABET[r.nextInt(CODE_ALPHABET.length)]);
        return sb.toString();
    }

    /** Returns the existing share code for a layout, creating one if missing. */
    public static void shareCodeForLayout(@NonNull String layoutId, @NonNull ResultCallback callback) {
        try {
            DatabaseReference ref = root().child(NODE_MARKET_LAYOUTS).child(layoutId).child("shareCode");
            ref.addListenerForSingleValueEvent(new ValueEventListener() {
                @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                    String existing = string(snapshot.getValue());
                    if (!TextUtils.isEmpty(existing)) {
                        callback.onSuccess(existing);
                        return;
                    }
                    String code = newShareCode();
                    Map<String, Object> updates = new HashMap<>();
                    updates.put(NODE_MARKET_LAYOUTS + "/" + layoutId + "/shareCode", code);
                    updates.put(NODE_SHARE_CODES + "/" + code + "/layoutId", layoutId);
                    updates.put(NODE_SHARE_CODES + "/" + code + "/createdAt", ServerValue.TIMESTAMP);
                    root().updateChildren(updates, (e, ignored) -> {
                        if (e == null) callback.onSuccess(code);
                        else callback.onError(readable(e));
                    });
                }

                @Override public void onCancelled(@NonNull DatabaseError error) {
                    callback.onError(readable(error));
                }
            });
        } catch (Throwable t) {
            callback.onError(readable(t));
        }
    }

    /** Redeems DV-XXXX → the layout it points at. */
    public static void redeemShareCode(@NonNull String rawCode, @NonNull LayoutCallback callback) {
        final String code = normalizeCode(rawCode);
        if (code == null) {
            callback.onError("Enter a valid code like DV-A7K2.");
            return;
        }
        try {
            root().child(NODE_SHARE_CODES).child(code)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                            String layoutId = string(snapshot.child("layoutId").getValue());
                            if (TextUtils.isEmpty(layoutId)) {
                                callback.onError("Share code not found.");
                                return;
                            }
                            root().child(NODE_MARKET_LAYOUTS).child(layoutId)
                                    .addListenerForSingleValueEvent(new ValueEventListener() {
                                        @Override public void onDataChange(@NonNull DataSnapshot layoutSnap) {
                                            MarketLayout layout = layoutFrom(layoutSnap);
                                            if (layout == null || TextUtils.isEmpty(layout.layoutJson)) {
                                                callback.onError("This code points to a missing layout.");
                                                return;
                                            }
                                            callback.onLayout(layout);
                                        }

                                        @Override public void onCancelled(@NonNull DatabaseError error) {
                                            callback.onError(readable(error));
                                        }
                                    });
                        }

                        @Override public void onCancelled(@NonNull DatabaseError error) {
                            callback.onError(readable(error));
                        }
                    });
        } catch (Throwable t) {
            callback.onError(readable(t));
        }
    }

    @Nullable
    public static String normalizeCode(@Nullable String raw) {
        if (raw == null) return null;
        String code = raw.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (!code.startsWith(CODE_PREFIX)) code = CODE_PREFIX + code;
        return code.matches("DV-[A-HJ-NP-Z2-9]{4}") ? code : null;
    }

    /**
     * Registers an install. One count per (layout,user); author installs earn
     * nothing; everyone else increments downloadCount and pays the author +10.
     */
    public static void registerInstall(@NonNull FirebaseSocialManager.Identity id,
                                       @NonNull MarketLayout layout,
                                       @NonNull ResultCallback callback) {
        final String error = validateLayoutJson(layout.layoutJson);
        if (error != null) {
            callback.onError(error);
            return;
        }
        final DatabaseReference marker = root().child(NODE_LAYOUT_INSTALLS)
                .child(layout.id).child(id.uid);
        try {
            marker.runTransaction(new Transaction.Handler() {
                @NonNull @Override public Transaction.Result doTransaction(@NonNull MutableData data) {
                    if (data.getValue() == null) {
                        Map<String, Object> m = new HashMap<>();
                        m.put("uid", id.uid);
                        m.put("layoutId", layout.id);
                        m.put("authorUid", layout.authorUid);
                        m.put("at", ServerValue.TIMESTAMP);
                        data.setValue(m);
                        return Transaction.success(data);
                    }
                    return Transaction.abort(); // already counted for this user
                }

                @Override public void onComplete(@Nullable DatabaseError e, boolean firstTime,
                                                 @Nullable DataSnapshot snapshot) {
                    if (e != null) {
                        callback.onError(readable(e));
                        return;
                    }
                    if (!firstTime) {
                        callback.onSuccess("Layout installed (already counted)");
                        return;
                    }
                    if (TextUtils.isEmpty(layout.authorUid) || layout.authorUid.equals(id.uid)) {
                        callback.onSuccess("Your own layout was installed — no reward");
                        return;
                    }
                    Map<String, Object> updates = new HashMap<>();
                    updates.put(NODE_MARKET_LAYOUTS + "/" + layout.id + "/downloadCount",
                            ServerValue.increment(1L));
                    updates.put(NODE_USERS + "/" + layout.authorUid + "/" + NODE_PROFILE
                            + "/" + KEY_COINS, ServerValue.increment((long) CREATOR_REWARD));
                    updates.put(NODE_USERS + "/" + layout.authorUid + "/" + NODE_DAILY_REWARDS
                            + "/" + KEY_COINS, ServerValue.increment((long) CREATOR_REWARD));
                    root().updateChildren(updates, (err, ignored) -> {
                        if (err == null) {
                            callback.onSuccess("Installed — creator earned +" + CREATOR_REWARD + " coins");
                        } else callback.onError(readable(err));
                    });
                }
            });
        } catch (Throwable t) {
            callback.onError(readable(t));
        }
    }

    @Nullable
    private static MarketLayout layoutFrom(@NonNull DataSnapshot snapshot) {
        if (!snapshot.exists() || snapshot.getValue() == null) return null;
        MarketLayout l = new MarketLayout();
        l.id = TextUtils.isEmpty(snapshot.getKey()) ? string(snapshot.child("id").getValue())
                : snapshot.getKey();
        l.title = string(snapshot.child("title").getValue());
        l.authorUid = string(snapshot.child("authorUid").getValue());
        l.authorName = string(snapshot.child("authorName").getValue());
        l.tag = string(snapshot.child("tag").getValue());
        l.layoutJson = string(snapshot.child("layoutJson").getValue());
        l.shareCode = string(snapshot.child("shareCode").getValue());
        l.downloadCount = number(snapshot.child("downloadCount").getValue());
        l.createdAt = number(snapshot.child("createdAt").getValue());
        if (l.createdAt <= 0L) l.createdAt = number(snapshot.child("createdAtLocal").getValue());
        l.category = normalizeCategory(string(snapshot.child("category").getValue()));
        l.ratingCount = number(snapshot.child("ratingCount").getValue());
        l.ratingSum = doubleNumber(snapshot.child("ratingSum").getValue());
        l.rating = doubleNumber(snapshot.child("rating").getValue());
        if (l.rating <= 0.0 && l.ratingCount > 0L && l.ratingSum > 0.0) {
            l.rating = l.ratingSum / l.ratingCount;
        }
        if (TextUtils.isEmpty(l.title)) l.title = "Untitled layout";
        if (TextUtils.isEmpty(l.tag)) l.tag = "Custom";
        return l;
    }

    // ───────────────────────────── helpers ─────────────────────────────

    @NonNull
    private static String string(@Nullable Object value) {
        if (value == null) return "";
        return String.valueOf(value);
    }

    private static double doubleNumber(@Nullable Object value) {
        try {
            if (value == null) return 0.0;
            if (value instanceof Number) return ((Number) value).doubleValue();
            return Double.parseDouble(String.valueOf(value).trim());
        } catch (Throwable ignored) {
            return 0.0;
        }
    }

    private static long number(@Nullable Object value) {
        try {
            if (value == null) return 0L;
            if (value instanceof Number) return ((Number) value).longValue();
            return Long.parseLong(String.valueOf(value).trim());
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    @NonNull
    private static String readable(@NonNull DatabaseError error) {
        String m = error.getMessage();
        return TextUtils.isEmpty(m) ? "Firebase is unavailable (offline?)." : m;
    }

    @NonNull
    private static String readable(@NonNull Throwable t) {
        String m = t.getMessage();
        return TextUtils.isEmpty(m) ? "Something went wrong." : m;
    }
}
