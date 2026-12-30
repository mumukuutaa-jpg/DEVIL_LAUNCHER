package net.kdt.pojavlaunch.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Adapter to the existing single-friend world-invite flow; not an authenticated squad service. */
public final class SquadInvite {
    private SquadInvite() { }
    public static void sendToFriend(@NonNull FirebaseSocialManager.Identity self,
                                    @NonNull String targetUid, @NonNull String targetName,
                                    @Nullable String worldName, @Nullable String connectionInfo,
                                    @NonNull FirebaseWorldInviteManager.SimpleCallback callback) {
        FirebaseWorldInviteManager.sendInvite(self,targetUid,targetName,worldName,connectionInfo,callback);
    }
}
