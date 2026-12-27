package org.mayweb.streamix;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ProgressBar;

/**
 * Sketchware-safe Material 3 Expressive-style circular wavy loader.
 * Extends ProgressBar so existing ProgressBar fields/casts keep working.
 */
public class StreamixWavyProgressBar extends ProgressBar {

    private static final long ANIMATION_MS = 1600L;

    private int indicatorColor = Color.parseColor("#D5EA32");
    private int trackColor = Color.parseColor("#34373F");

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path indicatorPath = new Path();

    private ValueAnimator animator;
    private float fraction = 0f;
    private float density = 1f;

    public StreamixWavyProgressBar(Context context) {
        super(context);
        init();
    }

    public StreamixWavyProgressBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public StreamixWavyProgressBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        setIndeterminateDrawable(null);
        setProgressDrawable(null);
        setWillNotDraw(false);

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackPaint.setStrokeJoin(Paint.Join.ROUND);

        indicatorPaint.setStyle(Paint.Style.STROKE);
        indicatorPaint.setStrokeCap(Paint.Cap.ROUND);
        indicatorPaint.setStrokeJoin(Paint.Join.ROUND);

        float stroke = dp(5f);
        trackPaint.setStrokeWidth(stroke);
        indicatorPaint.setStrokeWidth(stroke);
        trackPaint.setColor(trackColor);
        indicatorPaint.setColor(indicatorColor);
    }

    public void setIndicatorColor(int color) {
        indicatorColor = color;
        indicatorPaint.setColor(color);
        invalidate();
    }

    public void setTrackColor(int color) {
        trackColor = color;
        trackPaint.setColor(color);
        invalidate();
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (width <= 0 || height <= 0) return;

        float cx = getPaddingLeft() + width / 2f;
        float cy = getPaddingTop() + height / 2f;
        float half = Math.min(width, height) / 2f;
        float radius = Math.max(dp(6f), half - indicatorPaint.getStrokeWidth() - dp(2f));

        canvas.drawCircle(cx, cy, radius, trackPaint);
        drawWavyArc(canvas, cx, cy, radius);
    }

    private void drawWavyArc(Canvas canvas, float cx, float cy, float baseRadius) {
        float rotation = 360f * fraction;
        float pulse = (float)(0.5 - 0.5 * Math.cos(fraction * Math.PI * 2.0));
        float sweep = 82f + 215f * pulse;
        float start = -90f + rotation + 115f * (1f - pulse);

        float waveBreath = 0.35f + 0.65f * (float)(0.5 + 0.5 * Math.sin(fraction * Math.PI * 4.0));
        float amplitude = dp(2.25f) * waveBreath;
        float wavePhase = fraction * 720f;
        int samples = Math.max(30, Math.round(sweep / 4f));

        indicatorPath.reset();

        for (int i = 0; i <= samples; i++) {
            float local = i / (float)samples;
            float angleDeg = start + sweep * local;
            double angle = Math.toRadians(angleDeg);
            float wave = (float)Math.sin(Math.toRadians(angleDeg * 6f + wavePhase));
            float edgeFade = (float)Math.sin(Math.PI * local);
            edgeFade = Math.max(0f, Math.min(1f, edgeFade));
            float radius = baseRadius + amplitude * wave * edgeFade;
            float x = cx + (float)Math.cos(angle) * radius;
            float y = cy + (float)Math.sin(angle) * radius;
            if (i == 0) indicatorPath.moveTo(x, y);
            else indicatorPath.lineTo(x, y);
        }

        canvas.drawPath(indicatorPath, indicatorPaint);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (getVisibility() == View.VISIBLE) startAnimator();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimator();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE && isAttachedCompat()) startAnimator();
        else stopAnimator();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == View.VISIBLE && getVisibility() == View.VISIBLE && isAttachedCompat()) startAnimator();
        else if (visibility != View.VISIBLE) stopAnimator();
    }

    private void startAnimator() {
        if (animator != null && animator.isRunning()) return;
        stopAnimator();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(ANIMATION_MS);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.RESTART);
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                Object value = animation.getAnimatedValue();
                if (value instanceof Float) fraction = (Float)value;
                invalidate();
            }
        });
        animator.start();
    }

    private void stopAnimator() {
        if (animator != null) {
            animator.cancel();
            animator.removeAllUpdateListeners();
            animator = null;
        }
    }

    private boolean isAttachedCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) return isAttachedToWindow();
        return getWindowToken() != null;
    }

    private float dp(float value) {
        return value * density;
    }
}
