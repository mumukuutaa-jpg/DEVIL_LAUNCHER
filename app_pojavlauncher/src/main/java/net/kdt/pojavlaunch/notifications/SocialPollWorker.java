package net.kdt.pojavlaunch.notifications;

import android.content.Context;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;
import net.kdt.pojavlaunch.remote.FirebaseSocialManager;
import java.util.concurrent.TimeUnit;

/** WorkManager is opportunistic: Android can delay runs, especially after force-stop. */
public final class SocialPollWorker extends Worker {
    public SocialPollWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }
    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        if (!SocialNotifications.isEnabled(context)) return Result.success();
        try {
            String uid = FirebaseSocialManager.resolveIdentity(context).uid;
            SocialNotifications.initializeAccount(context, uid);
            DatabaseReference root = FirebaseSocialManager.db().getReference();
            DataSnapshot inbox = Tasks.await(root.child("inbox").child(uid).get(), 20, TimeUnit.SECONDS);
            for (DataSnapshot item : inbox.getChildren()) SocialNotifications.inbox(context, uid, item);
            DataSnapshot chats = Tasks.await(root.child("userChats").child(uid).get(), 20, TimeUnit.SECONDS);
            for (DataSnapshot chat : chats.getChildren()) {
                if (isStopped()) return Result.retry();
                String id = chat.getKey();
                if (id == null || !Boolean.TRUE.equals(chat.getValue())) continue;
                DataSnapshot messages = Tasks.await(root.child("chats").child(id)
                        .child("messages").limitToLast(50).get(), 20, TimeUnit.SECONDS);
                for (DataSnapshot message : messages.getChildren()) SocialNotifications.message(context, uid, id, message);
            }
            return Result.success();
        } catch (Exception e) {
            Log.w("SocialNotifications", "Social background check failed", e);
            return Result.retry();
        }
    }
}
