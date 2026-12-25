package net.kdt.pojavlaunch.marketplace;

import android.content.Context;
import androidx.annotation.NonNull;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.ValueEventListener;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import java.util.HashSet;
import java.util.Set;

/** Session-only, account-scoped cosmetic ownership. Not a security boundary. */
public final class CosmeticEntitlements {
    private static String cachedUid = "";
    private static Set<String> owned = new HashSet<>();
    private CosmeticEntitlements() { }

    public interface Callback { void onComplete(boolean success); }

    public static synchronized boolean owns(@NonNull Context context, @NonNull String key) {
        try {
            return FirebaseSocialManager.resolveIdentity(context).uid.equals(cachedUid) && owned.contains(key);
        } catch (RuntimeException error) { return false; }
    }

    public static synchronized void accept(@NonNull String uid, @NonNull Set<String> keys) {
        cachedUid = uid;
        owned = new HashSet<>(keys);
    }

    public static synchronized void add(@NonNull String uid, @NonNull String key) {
        if (!uid.equals(cachedUid)) { cachedUid = uid; owned.clear(); }
        owned.add(key);
    }

    public static void refresh(@NonNull Context context, @NonNull Callback callback) {
        final String uid;
        try { uid = FirebaseSocialManager.resolveIdentity(context).uid; }
        catch (RuntimeException error) { callback.onComplete(false); return; }
        try {
            FirebaseSocialManager.db().getReference("users").child(uid).child("profile")
                    .child("owned_cosmetics").addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override public void onDataChange(@NonNull DataSnapshot snapshot) {
                            Set<String> keys = new HashSet<>();
                            for (DataSnapshot child : snapshot.getChildren())
                                if (Boolean.TRUE.equals(child.getValue(Boolean.class)) && child.getKey() != null)
                                    keys.add(child.getKey());
                            accept(uid, keys);
                            callback.onComplete(true);
                        }
                        @Override public void onCancelled(@NonNull DatabaseError error) {
                            callback.onComplete(false);
                        }
                    });
        } catch (RuntimeException error) { callback.onComplete(false); }
    }
}
