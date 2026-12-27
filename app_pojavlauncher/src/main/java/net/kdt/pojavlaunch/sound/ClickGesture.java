package net.kdt.pojavlaunch.sound;

/** Pure tap-versus-drag/cancel filter. Does not alter event dispatch. */
public final class ClickGesture {
    private float x, y, slop;
    private long started;
    private boolean tracking;
    public void start(float x, float y, float slop, long time) {
        this.x=x; this.y=y; this.slop=slop; started=time; tracking=true;
    }
    public void move(float x, float y) {
        float dx=x-this.x, dy=y-this.y;
        if (dx*dx + dy*dy > slop*slop) tracking=false;
    }
    public boolean finish(float x, float y, long time, long maxDuration) {
        move(x,y);
        boolean tap=tracking && time>=started && time-started<maxDuration;
        tracking=false;
        return tap;
    }
    public void cancel() { tracking=false; }
}
