package net.kdt.pojavlaunch.playtime;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Private SQLite store shared by launcher/game processes; writes are serialized off the UI thread. */
public final class PlayTimeStore extends SQLiteOpenHelper {
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor();
    private static final long CHECKPOINT_MS = 30_000L;
    private static final String TAG = "PlayTimeStore";
    public PlayTimeStore(Context context) { super(context.getApplicationContext(), "play_time.db", null, 1); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE intervals (session TEXT NOT NULL, profile TEXT NOT NULL, session_start INTEGER NOT NULL, start INTEGER NOT NULL, end INTEGER NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }

    public List<PlayTimeStats.Interval> readAll() {
        List<PlayTimeStats.Interval> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("intervals", new String[]{"session","profile","session_start","start","end"}, null,null,null,null,null)) {
            while(c.moveToNext()) out.add(new PlayTimeStats.Interval(c.getString(0),c.getString(1),c.getLong(2),c.getLong(3),c.getLong(4)));
        }
        return out;
    }

    /** One game activity session; duration starts only after a rendered frame, not at PLAY. */
    public static final class Recorder {
        private final Context context;
        private final String id, profile;
        private long sessionStart;
        private final Handler handler = new Handler(Looper.getMainLooper());
        private long startWall, startElapsed;
        private boolean active;
        private final Runnable tick = new Runnable() { @Override public void run() {
            if (!active) return;
            checkpoint(); handler.postDelayed(this, CHECKPOINT_MS);
        }};
        public Recorder(Context context, String id, String profile, long sessionStart) {
            this.context=context.getApplicationContext(); this.id=id == null ? UUID.randomUUID().toString() : id;
            this.profile=profile == null || profile.isEmpty() ? "Unknown profile" : profile;
            this.sessionStart=sessionStart;
        }
        public String id() { return id; }
        public long sessionStart() { return sessionStart; }
        public void resume() {
            if (active) return;
            active=true; startWall=System.currentTimeMillis(); startElapsed=SystemClock.elapsedRealtime();
            if (sessionStart <= 0) sessionStart=startWall;
            handler.postDelayed(tick, CHECKPOINT_MS);
        }
        public void pause() {
            if (!active) return;
            handler.removeCallbacks(tick); checkpoint(); active=false;
        }
        private void checkpoint() {
            long wall=System.currentTimeMillis(), elapsed=SystemClock.elapsedRealtime();
            long duration=Math.max(0, elapsed-startElapsed), start=startWall;
            startWall=wall; startElapsed=elapsed;
            if (duration == 0) return;
            WRITER.execute(() -> {
                try (PlayTimeStore store = new PlayTimeStore(context)) {
                    ContentValues v=new ContentValues(); v.put("session",id); v.put("profile",profile);
                    v.put("session_start",sessionStart); v.put("start",start); v.put("end",start+duration);
                    store.getWritableDatabase().insertOrThrow("intervals",null,v);
                } catch (RuntimeException e) { Log.e(TAG,"Could not save play time",e); }
            });
        }
    }
}
