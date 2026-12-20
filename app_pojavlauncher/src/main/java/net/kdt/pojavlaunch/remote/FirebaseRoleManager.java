package net.kdt.pojavlaunch.remote;

import android.text.TextUtils;
import android.util.LruCache;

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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * DEVIL LAUNCHER PRO — role badges and hidden founder access.
 *
 * <p>Roles live at {@code user_badges/{uid}/role} and default to {@code MEMBER}
 * when missing or null. The founder PIN is never readable from the database:
 * it lives at {@code founder_access/pin} with read denied, and verification
 * probes {@code founder_verify/{pushId}} whose rules only accept the exact PIN.
 * Role assignment writes {@code {role, secret}} to {@code user_badges/{uid}},
 * and the rules require {@code secret} to equal the founder PIN.</p>
 */
public final class FirebaseRoleManager {

    public static final String NODE_USER_BADGES = "user_badges";
    public static final String PIN_NODE = "founder_access";
    public static final String PIN_KEY = "pin";
    public static final String VERIFY_NODE = "founder_verify";

    public static final String KEY_UNLOCKED_BADGES = "unlockedBadges";
    public static final String KEY_FEATURED_BADGES = "featuredBadges";
    public static final String BADGE_XMAS_2026 = "xmas_2026";
    /** 2027-01-01T00:00:00Z — xmas_2026 can be claimed until this server-time instant. */
    public static final long XMAS_2026_AVAILABLE_UNTIL_MS = 1798761600000L;

    private static final String[] LEGACY_BADGE_KEYS = {
            "badge", "badgeId", "badge_id", "singleBadge", "single_badge",
            "roleBadge", "role_badge", "featuredBadge", "featured_badge",
            "activeBadge", "active_badge", "selectedBadge", "selected_badge",
            "currentBadge", "current_badge", "badges"
    };

    public static final String ROLE_FOUNDER = "FOUNDER";
    public static final String ROLE_CO_FOUNDER = "CO_FOUNDER";
    public static final String ROLE_DEVELOPER = "DEVELOPER";
    public static final String ROLE_PARTNER = "PARTNER";
    public static final String ROLE_VIP = "VIP";
    public static final String ROLE_TESTER = "TESTER";
    public static final String ROLE_MEMBER = "MEMBER";

    public static final String[] ROLES = {
            ROLE_FOUNDER, ROLE_CO_FOUNDER, ROLE_DEVELOPER, ROLE_PARTNER,
            ROLE_VIP, ROLE_TESTER, ROLE_MEMBER
    };

    private static final LruCache<String, String> ROLE_CACHE = new LruCache<>(256);

    public interface RoleCallback {
        void onRole(@NonNull String role);
    }

    public interface PinCallback {
        void onResult(boolean unlocked, @NonNull String message);
    }

    public interface ActionCallback {
        void onResult(boolean success, @NonNull String message);
    }

    public interface UserCallback {
        void onResult(@Nullable String uid, @Nullable String friendCode, @Nullable String error);
    }

    public interface BadgeCollectionCallback {
        void onResult(@NonNull BadgeCollection collection);
    }

    public interface ServerTimeCallback {
        void onTime(long serverNowMs);
    }

    public interface BadgeClaimCallback {
        /** @param newlyClaimed true only when this call wrote the badge; false when already owned. */
        void onResult(boolean success, boolean newlyClaimed, @NonNull String message);
    }

    public interface EconomyCallback {
        void onResult(boolean success, @NonNull String message);
    }

    public static final long MIN_COINS = 0L;
    public static final long MAX_COINS = 1_000_000_000L;
    public static final int MIN_STREAK = 0;
    public static final int MAX_STREAK = net.kdt.pojavlaunch.marketplace.DailyStreak.MAX_COUNT;


    /**
     * Multi-badge collection stored under {@code user_badges/{uid}} without
     * touching the legacy {@code role}/{@code secret} keys.
     */
    public static final class BadgeCollection {
        public String role = ROLE_MEMBER;
        public final List<String> unlocked = new ArrayList<>();
        public final List<String> featured = new ArrayList<>();

        /** True when the role badge matches or the collectible id is unlocked/legacy. */
        public boolean hasBadge(@Nullable Object rawId) {
            String id = normalizeBadgeId(rawId);
            if (TextUtils.isEmpty(id)) return false;
            if (isRoleId(id)) {
                return normalizeRole(role).equals(id) || unlocked.contains(id);
            }
            return unlocked.contains(id);
        }

        /** Role first, then collectibles in unlock order. */
        @NonNull
        public List<String> effectiveBadgeIds() {
            Set<String> out = new LinkedHashSet<>();
            out.add(normalizeRole(role));
            out.addAll(unlocked);
            return new ArrayList<>(out);
        }

        /** Featured badges filtered to owned ones; falls back to the full owned set. */
        @NonNull
        public List<String> featuredOrEffective() {
            Set<String> out = new LinkedHashSet<>();
            for (String id : featured) {
                if (hasBadge(id)) out.add(normalizeBadgeId(id));
            }
            if (out.isEmpty()) out.addAll(effectiveBadgeIds());
            return new ArrayList<>(out);
        }
    }

    private FirebaseRoleManager() { }

    /** Reads one role. Missing/null/invalid values resolve to {@code MEMBER}. */
    public static void getRole(@Nullable final String uid, @NonNull final RoleCallback callback) {
        if (TextUtils.isEmpty(uid)) {
            callback.onRole(ROLE_MEMBER);
            return;
        }
        final String key = uid.trim();
        String cached = ROLE_CACHE.get(key);
        if (cached != null) {
            callback.onRole(cached);
            return;
        }
        FirebaseSocialManager.db().getReference(NODE_USER_BADGES).child(key).child("role")
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        String role = normalizeRole(snapshot.getValue());
                        ROLE_CACHE.put(key, role);
                        callback.onRole(role);
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        callback.onRole(ROLE_MEMBER);
                    }
                });
    }

    /**
     * Verifies the entered PIN server-side without exposing its value: a write
     * to {@code founder_verify/{pushId}} succeeds only when it matches
     * {@code founder_access/pin}, and the probe node is removed afterwards.
     */
    public static void verifyFounderPin(@Nullable final String pin, @NonNull final PinCallback callback) {
        if (TextUtils.isEmpty(pin)) {
            callback.onResult(false, "Enter the founder PIN.");
            return;
        }
        final String trimmed = pin.trim();
        if (TextUtils.isEmpty(trimmed)) {
            callback.onResult(false, "Enter the founder PIN.");
            return;
        }
        try {
            // Under production rules founder_access is not readable, so this
            // read is denied and we verify via the write-validated probe below.
            // Under legacy open rules the read succeeds and we compare locally.
            FirebaseSocialManager.db().getReference(PIN_NODE).child(PIN_KEY)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            Object value = snapshot.getValue();
                            String expected = value == null ? "" : String.valueOf(value).trim();
                            if (TextUtils.isEmpty(expected) || !expected.equals(trimmed)) {
                                callback.onResult(false, "Incorrect founder PIN.");
                            } else {
                                callback.onResult(true, "Founder access granted.");
                            }
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) {
                            String msg = error.getMessage();
                            String lower = msg == null ? "" : msg.toLowerCase(Locale.ROOT);
                            if (lower.contains("permission") || lower.contains("denied")) {
                                verifyViaProbe(trimmed, callback);
                            } else {
                                callback.onResult(false, "Could not verify PIN: "
                                        + (TextUtils.isEmpty(msg) ? "check connection and try again" : msg));
                            }
                        }
                    });
        } catch (Throwable t) {
            callback.onResult(false, "Could not verify PIN: " + t.getMessage());
        }
    }

    private static void verifyViaProbe(@NonNull String trimmedPin, @NonNull final PinCallback callback) {
        try {
            final DatabaseReference probe = FirebaseSocialManager.db()
                    .getReference(VERIFY_NODE).push();
            probe.setValue(trimmedPin).addOnCompleteListener(task -> {
                if (task.isSuccessful()) {
                    probe.removeValue();
                    callback.onResult(true, "Founder access granted.");
                    return;
                }
                Exception ex = task.getException();
                String message = ex == null ? null : ex.getMessage();
                String lower = message == null ? "" : message.toLowerCase(Locale.ROOT);
                if (lower.contains("permission") || lower.contains("denied")) {
                    callback.onResult(false, "Incorrect founder PIN.");
                } else {
                    callback.onResult(false, "Could not verify PIN: "
                            + (TextUtils.isEmpty(message) ? "check connection and try again" : message));
                }
            });
        } catch (Throwable t) {
            callback.onResult(false, "Could not verify PIN: " + t.getMessage());
        }
    }

    /** Writes the selected role plus the entered PIN as the badge secret (server rules check it). */
    public static void assignRole(@Nullable String uid, @Nullable String role,
                                  @Nullable String secret, @NonNull final ActionCallback callback) {
        if (TextUtils.isEmpty(uid)) {
            callback.onResult(false, "Select a user first.");
            return;
        }
        final String normalized = normalizeRole(role);
        Map<String, Object> values = new HashMap<>();
        values.put("role", normalized);
        values.put("secret", secret == null ? "" : secret);
        // updateChildren preserves unlockedBadges/featuredBadges instead of
        // wiping a member's badge collection when a role is assigned later.
        FirebaseSocialManager.db().getReference(NODE_USER_BADGES).child(uid.trim())
                .updateChildren(values, (error, ref) -> {
                    if (error == null) {
                        ROLE_CACHE.put(uid.trim(), normalized);
                        callback.onResult(true, "Role set to " + label(normalized) + ".");
                    } else {
                        callback.onResult(false, "Could not assign role: " + error.getMessage());
                    }
                });
    }

    /**
     * Finds a target by {@code Name#1234}, friend code, display name, or raw uid.
     */
    public static void findUser(@Nullable String raw, @NonNull final UserCallback callback) {
        final String query = raw == null ? "" : raw.trim();
        if (TextUtils.isEmpty(query)) {
            callback.onResult(null, null, "Enter a #tag or user ID.");
            return;
        }
        String code = FirebaseSocialManager.normalizeCode(query);
        if (code != null) {
            FirebaseSocialManager.lookupUser(code, new FirebaseSocialManager.UserCallback() {
                @Override
                public void onResult(@Nullable FirebaseSocialManager.User user) {
                    if (user == null) {
                        callback.onResult(null, null, "User does not exist.");
                        return;
                    }
                    callback.onResult(user.uid, user.nameWithTag(), null);
                }

                @Override
                public void onError(@NonNull String message) {
                    callback.onResult(null, null, message);
                }
            });
            return;
        }
        final DatabaseReference users = FirebaseSocialManager.db().getReference("users");
        users.child(query).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    callback.onResult(snapshot.getKey(), codeOf(snapshot, query), null);
                    return;
                }
                queryUserFields(users, query.toLowerCase(Locale.ROOT), callback);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                callback.onResult(null, null, error.getMessage());
            }
        });
    }

    private static void queryField(@NonNull final DatabaseReference users,
                                   @NonNull final String[] fields,
                                   @NonNull final String query,
                                   final int index,
                                   @NonNull final UserCallback callback) {
        if (index >= fields.length) {
            callback.onResult(null, null, "User does not exist.");
            return;
        }
        Query q = users.orderByChild(fields[index]).equalTo(query);
        q.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                for (DataSnapshot child : snapshot.getChildren()) {
                    if (!child.exists()) continue;
                    String uid = child.getKey();
                    if (!TextUtils.isEmpty(uid)) {
                        callback.onResult(uid, codeOf(child, query), null);
                        return;
                    }
                }
                queryField(users, fields, query, index + 1, callback); // array overload
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                callback.onResult(null, null, error.getMessage());
            }
        });
    }

    private static void queryUserFields(@NonNull DatabaseReference users,
                                        @NonNull String query,
                                        @NonNull UserCallback callback) {
        queryField(users, new String[]{"friendCode", "displayName", "username"}, query, 0, callback);
    }


    /**
     * Founder-only economy editor (gated by FounderPanelDialog PIN flow).
     * Sets exact coins and streak for a user. Coins are written to both the
     * canonical wallet (users/{uid}/profile/coins) and the daily_rewards mirror
     * so existing UI/claim logic stays consistent.
     */
    public static void setUserEconomy(@Nullable String uid,
                                      @Nullable String coinsRaw,
                                      @Nullable String streakRaw,
                                      @NonNull final EconomyCallback callback) {
        if (TextUtils.isEmpty(uid)) {
            callback.onResult(false, "Select a user first.");
            return;
        }
        final String safeUid = uid.trim();
        if (TextUtils.isEmpty(safeUid)) {
            callback.onResult(false, "Select a user first.");
            return;
        }

        final String coinsText = coinsRaw == null ? "" : coinsRaw.trim();
        final String streakText = streakRaw == null ? "" : streakRaw.trim();
        if (TextUtils.isEmpty(coinsText)) {
            callback.onResult(false, "Enter a coins value.");
            return;
        }
        if (TextUtils.isEmpty(streakText)) {
            callback.onResult(false, "Enter a streak value.");
            return;
        }

        final long coins;
        try {
            if (!coinsText.matches("-?\\d+")) {
                callback.onResult(false, "Coins must be a whole number.");
                return;
            }
            coins = Long.parseLong(coinsText);
        } catch (Throwable t) {
            callback.onResult(false, "Coins value is too large or invalid.");
            return;
        }
        if (coins < MIN_COINS || coins > MAX_COINS) {
            callback.onResult(false, "Coins must be between 0 and 1,000,000,000.");
            return;
        }

        final int streak;
        try {
            if (!streakText.matches("-?\\d+")) {
                callback.onResult(false, "Streak must be a whole number.");
                return;
            }
            long streakLong = Long.parseLong(streakText);
            if (streakLong < MIN_STREAK || streakLong > MAX_STREAK) {
                callback.onResult(false, "Streak must be between 0 and 10,000.");
                return;
            }
            streak = (int) streakLong;
        } catch (Throwable t) {
            callback.onResult(false, "Streak value is invalid.");
            return;
        }

        Map<String, Object> updates = new HashMap<>();
        updates.put("users/" + safeUid + "/profile/coins", coins);
        updates.put("users/" + safeUid + "/daily_rewards/coins", coins);
        updates.put("users/" + safeUid + "/daily_rewards/streak_count", streak);
        updates.put("users/" + safeUid + "/daily_rewards/reward_day", streak % 7);

        try {
            FirebaseSocialManager.db().getReference().updateChildren(updates, (error, ref) -> {
                if (error == null) {
                    callback.onResult(true, "Updated coins to " + coins + " and streak to " + streak + ".");
                } else {
                    String msg = error.getMessage();
                    callback.onResult(false, "Could not update economy: "
                            + (TextUtils.isEmpty(msg) ? "unknown error" : msg));
                }
            });
        } catch (Throwable t) {
            callback.onResult(false, "Could not update economy: " + t.getMessage());
        }
    }
    @NonNull
    private static String codeOf(@NonNull DataSnapshot snapshot, @NonNull String fallback) {
        Object code = snapshot.child("friendCode").getValue();
        if (code == null) code = snapshot.child("displayName").getValue();
        if (code == null) return fallback;
        return String.valueOf(code);
    }

    // ───────────────────────── badge collection ─────────────────────────

    /**
     * One-shot read of {@code user_badges/{uid}} that understands both the new
     * {@code unlockedBadges}/{@code featuredBadges} maps/lists and legacy
     * single-badge keys, while preserving the existing {@code role}/{@code secret}
     * schema. No persistent listener is registered.
     */
    public static void loadBadgeCollection(@Nullable final String uid,
                                           @NonNull final BadgeCollectionCallback callback) {
        if (TextUtils.isEmpty(uid)) {
            callback.onResult(new BadgeCollection());
            return;
        }
        final String key = uid.trim();
        try {
            FirebaseSocialManager.db().getReference(NODE_USER_BADGES).child(key)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            callback.onResult(parseBadgeCollection(snapshot));
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) {
                            loadBadgeCollectionFallback(key, callback);
                        }
                    });
        } catch (Throwable ignored) {
            loadBadgeCollectionFallback(key, callback);
        }
    }

    private static void loadBadgeCollectionFallback(@NonNull final String key,
                                                    @NonNull final BadgeCollectionCallback callback) {
        getRole(key, role -> {
            final BadgeCollection collection = new BadgeCollection();
            collection.role = role;
            try {
                FirebaseSocialManager.db().getReference(NODE_USER_BADGES).child(key)
                        .child(KEY_UNLOCKED_BADGES)
                        .addListenerForSingleValueEvent(new ValueEventListener() {
                            @Override
                            public void onDataChange(@NonNull DataSnapshot snapshot) {
                                addParsedSet(snapshot, collection.unlocked);
                                loadFeaturedFallback(key, collection, callback);
                            }

                            @Override
                            public void onCancelled(@NonNull DatabaseError error) {
                                callback.onResult(collection);
                            }
                        });
            } catch (Throwable ignored) {
                callback.onResult(collection);
            }
        });
    }

    private static void loadFeaturedFallback(@NonNull String key,
                                             @NonNull final BadgeCollection collection,
                                             @NonNull final BadgeCollectionCallback callback) {
        try {
            FirebaseSocialManager.db().getReference(NODE_USER_BADGES).child(key)
                    .child(KEY_FEATURED_BADGES)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            addParsedSet(snapshot, collection.featured);
                            callback.onResult(collection);
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) {
                            callback.onResult(collection);
                        }
                    });
        } catch (Throwable ignored) {
            callback.onResult(collection);
        }
    }

    @NonNull
    private static BadgeCollection parseBadgeCollection(@Nullable DataSnapshot snapshot) {
        BadgeCollection collection = new BadgeCollection();
        if (snapshot == null || !snapshot.exists()) return collection;
        collection.role = normalizeRole(snapshot.child("role").getValue());
        addParsedSet(snapshot.child(KEY_UNLOCKED_BADGES), collection.unlocked);
        addParsedSet(snapshot.child(KEY_FEATURED_BADGES), collection.featured);
        for (String legacyKey : LEGACY_BADGE_KEYS) {
            DataSnapshot legacy = snapshot.child(legacyKey);
            if (!legacy.exists()) continue;
            List<String> temp = new ArrayList<>();
            addParsedSet(legacy, temp);
            for (String id : temp) {
                addUnique(collection.unlocked, id);
                if (legacyKey.toLowerCase(Locale.ROOT).contains("featured")
                        || legacyKey.toLowerCase(Locale.ROOT).contains("active")) {
                    addUnique(collection.featured, id);
                }
            }
        }
        return collection;
    }

    private static void addParsedSet(@Nullable DataSnapshot node, @NonNull List<String> out) {
        if (node == null || !node.exists()) return;
        Object raw = node.getValue();
        if (raw instanceof String || raw instanceof Number) {
            addUnique(out, normalizeBadgeId(raw));
            return;
        }
        if (!node.hasChildren()) return;
        for (DataSnapshot child : node.getChildren()) {
            String key = child.getKey();
            Object value = child.getValue();
            if (key != null && isNumericKey(key)) {
                // Firebase list form: [{id: "xmas_2026"}, ...] or ["xmas_2026", ...]
                if (value instanceof String || value instanceof Number) {
                    addUnique(out, normalizeBadgeId(value));
                } else {
                    addSnapshotId(child, out);
                }
                continue;
            }
            if (value instanceof Boolean && !((Boolean) value)) continue;
            if (value instanceof String
                    && "false".equalsIgnoreCase(((String) value).trim())) continue;
            // Map form: { xmas_2026: true } or { xmas_2026: { ...metadata } }
            String id = normalizeBadgeId(key);
            if (!TextUtils.isEmpty(id)) {
                addUnique(out, id);
            } else {
                addSnapshotId(child, out);
            }
        }
    }

    private static void addSnapshotId(@Nullable DataSnapshot snapshot, @NonNull List<String> out) {
        if (snapshot == null || !snapshot.exists()) return;
        Object value = snapshot.getValue();
        if (value instanceof String || value instanceof Number) {
            addUnique(out, normalizeBadgeId(value));
            return;
        }
        if (value instanceof Boolean) {
            if ((Boolean) value) addUnique(out, normalizeBadgeId(snapshot.getKey()));
            return;
        }
        String[] keys = {"id", "badgeId", "badge", "role", "name"};
        for (String key : keys) {
            DataSnapshot idNode = snapshot.child(key);
            if (idNode.exists()) {
                String id = normalizeBadgeId(idNode.getValue());
                if (!TextUtils.isEmpty(id)) {
                    addUnique(out, id);
                    return;
                }
            }
        }
    }

    private static void addUnique(@NonNull List<String> out, @Nullable String id) {
        if (TextUtils.isEmpty(id)) return;
        if (!out.contains(id)) out.add(id);
    }

    private static boolean isNumericKey(@NonNull String key) {
        for (int i = 0; i < key.length(); i++) {
            if (!Character.isDigit(key.charAt(i))) return false;
        }
        return key.length() > 0;
    }

    /**
     * Current server-corrected time using a one-shot {@code .info/serverTimeOffset}
     * query. Falls back to local time only when Firebase cannot be reached.
     */
    public static void getServerTimeNow(@NonNull final ServerTimeCallback callback) {
        try {
            FirebaseSocialManager.db().getReference(".info/serverTimeOffset")
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            long offset = 0L;
                            Object value = snapshot.getValue();
                            if (value instanceof Number) {
                                offset = ((Number) value).longValue();
                            }
                            callback.onTime(System.currentTimeMillis() + offset);
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) {
                            callback.onTime(System.currentTimeMillis());
                        }
                    });
        } catch (Throwable ignored) {
            callback.onTime(System.currentTimeMillis());
        }
    }

    /**
     * Claims {@code xmas_2026} once, only before the server-time cutoff. The
     * transaction writes only {@code unlockedBadges/xmas_2026}, leaving
     * {@code role}/{@code secret} and every other child untouched. Once written
     * the badge is permanent: later calls report already-owned and do not fail
     * just because the event window has closed.
     */
    public static void claimXmas2026(@Nullable final String uid,
                                     @NonNull final BadgeClaimCallback callback) {
        if (TextUtils.isEmpty(uid)) {
            callback.onResult(false, false, "Sign in with a profile first.");
            return;
        }
        final String key = uid.trim();
        // Duplicate guard for already-owned badges even after the cutoff.
        loadBadgeCollection(key, collection -> {
            if (collection.hasBadge(BADGE_XMAS_2026)) {
                callback.onResult(true, false, "You already own the Xmas 2026 badge.");
                return;
            }
            getServerTimeNow(serverNowMs -> {
                if (serverNowMs >= XMAS_2026_AVAILABLE_UNTIL_MS) {
                    callback.onResult(false, false,
                            "The Xmas 2026 event has ended. This badge can no longer be claimed.");
                    return;
                }
                runXmasClaimTransaction(key, callback);
            });
        });
    }

    private static void runXmasClaimTransaction(@NonNull String key,
                                                @NonNull final BadgeClaimCallback callback) {
        final AtomicBoolean alreadyOwned = new AtomicBoolean(false);
        try {
            DatabaseReference badgeRef = FirebaseSocialManager.db()
                    .getReference(NODE_USER_BADGES).child(key)
                    .child(KEY_UNLOCKED_BADGES).child(BADGE_XMAS_2026);
            badgeRef.runTransaction(new Transaction.Handler() {
                @NonNull
                @Override
                public Transaction.Result doTransaction(@NonNull MutableData data) {
                    if (data.getValue() != null) {
                        alreadyOwned.set(true);
                        return Transaction.abort();
                    }
                    Map<String, Object> badge = new HashMap<>();
                    badge.put("id", BADGE_XMAS_2026);
                    badge.put("badgeId", BADGE_XMAS_2026);
                    badge.put("source", "limited_event");
                    badge.put("permanent", true);
                    badge.put("unlockedAt", ServerValue.TIMESTAMP);
                    badge.put("unlockedAtLocal", System.currentTimeMillis());
                    data.setValue(badge);
                    return Transaction.success(data);
                }

                @Override
                public void onComplete(@Nullable DatabaseError error,
                                       boolean committed,
                                       @Nullable DataSnapshot snapshot) {
                    if (error != null) {
                        callback.onResult(false, false, "Could not claim badge: "
                                + error.getMessage());
                        return;
                    }
                    if (!committed) {
                        if (alreadyOwned.get()
                                || (snapshot != null && snapshot.exists())) {
                            callback.onResult(true, false,
                                    "You already own the Xmas 2026 badge.");
                        } else {
                            callback.onResult(false, false,
                                    "Claim conflict — please try again.");
                        }
                        return;
                    }
                    // Mirror into featuredBadges/xmas_2026 without touching role/secret.
                    try {
                        FirebaseSocialManager.db().getReference(NODE_USER_BADGES)
                                .child(key).child(KEY_FEATURED_BADGES)
                                .child(BADGE_XMAS_2026)
                                .setValue(true, (featureError, ref) ->
                                        callback.onResult(true, true,
                                                "Xmas 2026 badge claimed — permanently yours!"));
                    } catch (Throwable ignored) {
                        callback.onResult(true, true,
                                "Xmas 2026 badge claimed — permanently yours!");
                    }
                }
            });
        } catch (Throwable t) {
            callback.onResult(false, false, "Could not claim badge: " + t.getMessage());
        }
    }

    @NonNull
    public static String normalizeBadgeId(@Nullable Object value) {
        if (value == null) return "";
        String raw = String.valueOf(value).trim();
        if (TextUtils.isEmpty(raw)) return "";
        String upper = raw.toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if ("COFOUNDER".equals(upper)) upper = ROLE_CO_FOUNDER;
        for (String role : ROLES) {
            if (role.equals(upper)) return role;
        }
        if ("XMAS2026".equals(upper) || "XMAS_2026".equals(upper)
                || "WINTER_2026".equals(upper) || "WINTER2026".equals(upper)
                || "CHRISTMAS_2026".equals(upper) || "CHRISTMAS2026".equals(upper)) {
            return BADGE_XMAS_2026;
        }
        return raw.toLowerCase(Locale.ROOT);
    }

    public static boolean isRoleId(@Nullable String badgeId) {
        if (TextUtils.isEmpty(badgeId)) return false;
        for (String role : ROLES) {
            if (role.equals(badgeId)) return true;
        }
        return false;
    }

    @NonNull
    public static String normalizeRole(@Nullable Object value) {
        if (value == null) return ROLE_MEMBER;
        String raw = String.valueOf(value).trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if ("COFOUNDER".equals(raw)) raw = ROLE_CO_FOUNDER;
        for (String role : ROLES) {
            if (role.equals(raw)) return role;
        }
        return ROLE_MEMBER;
    }

    @NonNull
    public static String label(@Nullable String role) {
        String normalized = normalizeRole(role);
        return ROLE_CO_FOUNDER.equals(normalized) ? "CO-FOUNDER" : normalized;
    }
}
