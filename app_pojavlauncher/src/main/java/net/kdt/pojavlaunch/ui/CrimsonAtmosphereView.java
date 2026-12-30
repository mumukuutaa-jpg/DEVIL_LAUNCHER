package net.kdt.pojavlaunch.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** Small, bitmap-free GPU canvas backdrop. Animation runs only while explicitly started and visible. */
public final class CrimsonAtmosphereView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Shader glow;
    private boolean running;
    public CrimsonAtmosphereView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    public void start() { running = true; invalidate(); }
    public void stop() { running = false; removeCallbacks(frame); }
    private final Runnable frame = () -> { if (running && isShown() && getWindowVisibility() == VISIBLE) invalidate(); };
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        if (w>0 && h>0) glow = new RadialGradient(w*.68f,h*.28f,Math.max(w,h)*.72f,
                new int[]{0xFF39101B,0xFF15090E,0xFF050506},null,Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (glow == null) return;
        if (!"overlay".equals(getTag())) {
            paint.setShader(glow); canvas.drawRect(0,0,getWidth(),getHeight(),paint); paint.setShader(null);
        }
        float phase=(SystemClock.uptimeMillis()%24000L)/24000f;
        float density=getResources().getDisplayMetrics().density;
        for (int i=0;i<12;i++) {
            float x=getWidth()*((i*0.618034f+0.13f)%1f);
            float y=getHeight()*(1f-((phase+(i*0.173f))%1f));
            x+=(float)Math.sin(phase*6.283+i)*8f*density;
            paint.setColor(i%3==0 ? 0x45FF6B76 : 0x37DC143C);
            canvas.drawCircle(x,y,(i%3==0?1.5f:1f)*density,paint);
        }
        if (running && isShown() && getWindowVisibility()==VISIBLE) {
            removeCallbacks(frame); postDelayed(frame,50L);
        }
    }
    @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }
}
