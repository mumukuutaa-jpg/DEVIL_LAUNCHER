package net.kdt.pojavlaunch.remote;

import android.text.TextUtils;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * DEVIL LAUNCHER PRO — role badges and hidden founder access.
 *
 * <p>Roles live at {@code user_badges/{uid}/role} and default to {@code MEMBER}
 * when missing or null. The founder PIN is never stored in this source: it is
 * read from {@code founder_access/pin} in Firebase and compared locally. Role
 * assignment writes {@code {role, secret}} to {@code user_badges/{uid}}.
 */
public final class FirebaseRoleManager {

    public static final String NODE_USER_BADGES = "user_badges";
    public static final String PIN_NODE = "founder_access";
    public static final String PIN_KEY = "pin";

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

    /** Compares the entered PIN with the Firebase-hosted founder PIN. */
    public static void verifyFounderPin(@Nullable final String pin, @NonNull final PinCallback callback) {
        if (TextUtils.isEmpty(pin)) {
            callback.onResult(false, "Enter the founder PIN.");
            return;
        }
        FirebaseSocialManager.db().getReference(PIN_NODE).child(PIN_KEY)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(@NonNull DataSnapshot snapshot) {
                        Object value = snapshot.getValue();
                        String expected = value == null ? "" : String.valueOf(value).trim();
                        if (!TextUtils.isEmpty(expected) && expected.equals(pin.trim())) {
                            callback.onResult(true, "Founder access granted.");
                        } else {
                            callback.onResult(false, "Incorrect founder PIN.");
                        }
                    }

                    @Override
                    public void onCancelled(@NonNull DatabaseError error) {
                        callback.onResult(false, "Could not verify PIN: " + error.getMessage());
                    }
                });
    }

    /** Writes the selected role plus the entered PIN as the badge secret. */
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
        FirebaseSocialManager.db().getReference(NODE_USER_BADGES).child(uid.trim())
                .setValue(values, (error, ref) -> {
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

    @NonNull
    private static String codeOf(@NonNull DataSnapshot snapshot, @NonNull String fallback) {
        Object code = snapshot.child("friendCode").getValue();
        if (code == null) code = snapshot.child("displayName").getValue();
        if (code == null) return fallback;
        return String.valueOf(code);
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
