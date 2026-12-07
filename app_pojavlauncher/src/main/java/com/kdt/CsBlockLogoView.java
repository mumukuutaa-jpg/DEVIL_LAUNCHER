package com.kdt;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.R;

/**
 * Animated DEVIL LAUNCHER PRO emblem for the live launch console.
 *
 * <p>Displays the crimson beveled "D" brand mark with a pulsing ember halo,
 * subtle dual crimson orbital arcs, bloom entrance reveal, and a gentle
 * breathing float animation while Minecraft boots.
 *
 * <p>Class name preserved for layout/Java compatibility.
 */
public final class CsBlockLogoView extends View {

    private static final long REVEAL_MS = 560L;
    private static final long IDLE_PERIOD_MS = 3400L;

    private final Paint mBitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mOrbitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mOrbitSubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mDstRect = new RectF();
    private final RectF mOrbitRect = new RectF();

    @Nullable
    private Bitmap mLogoBitmap;
    private ValueAnimator mAnimator;
    private long mRevealStartedAt = -1L;
    private float mIdlePhase;
    private boolean mInstant;

    public CsBlockLogoView(Context context) { this(context, null); }
    public CsBlockLogoView(Context context, @Nullable AttributeSet attrs) { this(context, attrs, 0); }
    public CsBlockLogoView(Context context, @Nullable AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        try {
            mLogoBitmap = BitmapFactory.decodeResource(getResources(), R.drawable.cs_logo);
        } catch (Throwable ignored) {
            mLogoBitmap = null;
        }
        mHaloPaint.setStyle(Paint.Style.FILL);
        mOrbitPaint.setStyle(Paint.Style.STROKE);
        mOrbitPaint.setStrokeCap(Paint.Cap.ROUND);
        mOrbitPaint.setColor(0x99E50914);
        mOrbitSubPaint.setStyle(Paint.Style.STROKE);
        mOrbitSubPaint.setStrokeCap(Paint.Cap.ROUND);
        mOrbitSubPaint.setColor(0x66FF7A85);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    /** Replays the full emblem reveal. */
    public void startReveal() {
        mInstant = false;
        mRevealStartedAt = -1L;
        ensureAnimator();
        invalidate();
    }

    /** Shows the finished mark without replaying the reveal. */
    public void showInstantly() {
        mInstant = true;
        ensureAnimator();
        invalidate();
    }

    private void ensureAnimator() {
        if (mAnimator != null && mAnimator.isRunning()) return;
        mAnimator = ValueAnimator.ofFloat(0f, 1f);
        mAnimator.setDuration(IDLE_PERIOD_MS);
        mAnimator.setRepeatCount(ValueAnimator.INFINITE);
        mAnimator.setInterpolator(new LinearInterpolator());
        mAnimator.addUpdateListener(a -> {
            mIdlePhase = (float) a.getAnimatedValue();
            if (mRevealStartedAt < 0L) mRevealStartedAt = SystemClock.uptimeMillis();
            invalidate();
        });
        mAnimator.start();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ensureAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mAnimator != null) {
            mAnimator.cancel();
            mAnimator = null;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = resolveSize(Math.round(dp(150)), widthMeasureSpec);
        int height = resolveSize(Math.round(dp(76)), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float minSide = Math.min(w, h);
        float haloR = Math.max(1f, minSide * 0.68f);
        mHaloPaint.setShader(new RadialGradient(
                cx, cy, haloR,
                new int[]{0x52E50914, 0x1E8F0610, 0x00000000},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP));

        float logoSize = minSide * 0.80f;
        mDstRect.set(cx - logoSize * 0.5f, cy - logoSize * 0.5f,
                cx + logoSize * 0.5f, cy + logoSize * 0.5f);

        float orbitR = minSide * 0.44f;
        mOrbitRect.set(cx - orbitR, cy - orbitR, cx + orbitR, cy + orbitR);
        mOrbitPaint.setStrokeWidth(Math.max(1.5f, dp(1.8f)));
        mOrbitSubPaint.setStrokeWidth(Math.max(1f, dp(1.1f)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long elapsed = mInstant || mRevealStartedAt < 0L
                ? REVEAL_MS
                : SystemClock.uptimeMillis() - mRevealStartedAt;
        float p = Math.max(0f, Math.min(1f, elapsed / (float) REVEAL_MS));
        float eased = 1f - (1f - p) * (1f - p) * (1f - p);

        float breath = (float) Math.sin(mIdlePhase * Math.PI * 2.0) * 0.5f + 0.5f;
        float floatY = p >= 1f ? (breath - 0.5f) * dp(2.0f) : 0f;
        float cx = w * 0.5f;
        float cy = h * 0.5f;

        // Pulsing crimson radial halo
        mHaloPaint.setAlpha(Math.round((155 + breath * 95) * eased));
        canvas.drawCircle(cx, cy, Math.min(w, h) * 0.66f, mHaloPaint);

        // Sweeping crimson orbital ring arcs
        float spinDeg = mIdlePhase * 360f;
        mOrbitPaint.setAlpha(Math.round(165 * eased));
        canvas.drawArc(mOrbitRect, spinDeg - 40f, 92f * eased, false, mOrbitPaint);
        mOrbitSubPaint.setAlpha(Math.round(125 * eased));
        canvas.drawArc(mOrbitRect, spinDeg + 145f, 64f * eased, false, mOrbitSubPaint);

        // Centered Devil "D" logo mark with entrance scale pop + subtle breathing float
        if (mLogoBitmap != null && !mLogoBitmap.isRecycled()) {
            float scale = 0.78f + 0.22f * eased + (p >= 1f ? (breath - 0.5f) * 0.025f : 0f);
            mBitmapPaint.setAlpha(Math.round(255 * eased));
            canvas.save();
            canvas.translate(0f, floatY);
            canvas.scale(scale, scale, cx, cy);
            canvas.drawBitmap(mLogoBitmap, null, mDstRect, mBitmapPaint);
            canvas.restore();
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
