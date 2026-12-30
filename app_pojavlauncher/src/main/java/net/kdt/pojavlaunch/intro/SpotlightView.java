package net.kdt.pojavlaunch.intro;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/** Static, bitmap-free layered cone; the logo and impact sweep animate separately. */
public final class SpotlightView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cone=new Path();
    private Shader white, red;
    public SpotlightView(Context context, AttributeSet attrs) { super(context,attrs); }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        white=new LinearGradient(0,0,0,h*.88f,new int[]{0x55FFFFFF,0x18FFFFFF,0x00FFFFFF},null,Shader.TileMode.CLAMP);
        red=new LinearGradient(0,0,0,h*.9f,new int[]{0x66DC143C,0x20DC143C,0x00DC143C},null,Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w=getWidth(),h=getHeight();
        cone.reset(); cone.moveTo(w*.46f,0); cone.lineTo(w*.54f,0); cone.lineTo(w*.82f,h*.92f); cone.lineTo(w*.18f,h*.92f); cone.close();
        paint.setShader(red); c.drawPath(cone,paint);
        cone.reset(); cone.moveTo(w*.49f,0); cone.lineTo(w*.51f,0); cone.lineTo(w*.68f,h*.84f); cone.lineTo(w*.32f,h*.84f); cone.close();
        paint.setShader(white); c.drawPath(cone,paint); paint.setShader(null);
    }
}
