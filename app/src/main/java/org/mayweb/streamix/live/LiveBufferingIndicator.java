package org.mayweb.streamix.live;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import org.mayweb.streamix.R;

/**
 * Buffering feedback for the live player that stays out of the way: a small
 * glass pill with a spinning arc in the bottom-left corner, and a thin light
 * that sweeps along the bottom edge. Nothing is drawn in the middle of the
 * picture.
 *
 * It only appears after a short delay, so quick hiccups cause no flicker, and
 * the animators run only while it is visible.
 */
final class LiveBufferingIndicator {

    private static final long SHOW_DELAY_MS = 450L;

    private final Activity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final SweepLine sweep;
    private final LinearLayout pill;
    private final ArcSpinner spinner;
    private final TextView label;

    private String pendingLabel = "";
    private boolean visible = false;
    private boolean panelOpen = false;

    private final Runnable showRun = new Runnable() {
        @Override
        public void run() {
            reveal();
        }
    };

    LiveBufferingIndicator(Activity activity, FrameLayout root) {
        this.activity = activity;

        int accent = ContextCompat.getColor(activity, R.color.live_accent);

        sweep = new SweepLine(activity, accent);
        sweep.setVisibility(View.GONE);
        sweep.setAlpha(0f);
        root.addView(sweep, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3),
                Gravity.BOTTOM));

        pill = new LinearLayout(activity);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(10), dp(7), dp(14), dp(7));

        GradientDrawable glass = new GradientDrawable();
        glass.setColor(0xE6111419);
        glass.setCornerRadius(dp(10));
        glass.setStroke(dp(1), 0x26FFFFFF);
        pill.setBackground(glass);
        pill.setVisibility(View.GONE);
        pill.setAlpha(0f);

        spinner = new ArcSpinner(activity, accent);
        pill.addView(spinner, new LinearLayout.LayoutParams(dp(18), dp(18)));

        label = new TextView(activity);
        label.setTextColor(0xEBFFFFFF);
        label.setTextSize(12f);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setLetterSpacing(0.02f);
        label.setSingleLine(true);
        label.setIncludeFontPadding(false);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.leftMargin = dp(9);
        pill.addView(label, labelParams);

        FrameLayout.LayoutParams pillParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        pillParams.leftMargin = dp(28);
        pillParams.bottomMargin = dp(26);
        root.addView(pill, pillParams);
    }

    /** Starts (after a short delay) or updates the indicator. */
    void show(String text) {
        pendingLabel = text == null ? "" : text;

        if (visible) {
            label.setText(pendingLabel);
            return;
        }

        handler.removeCallbacks(showRun);
        handler.postDelayed(showRun, SHOW_DELAY_MS);
    }

    void hide() {
        handler.removeCallbacks(showRun);
        if (!visible) return;
        visible = false;

        sweep.animate().cancel();
        sweep.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!visible) {
                            sweep.stop();
                            sweep.setVisibility(View.GONE);
                        }
                    }
                })
                .start();

        pill.animate().cancel();
        pill.animate()
                .alpha(0f)
                .translationY(dp(6))
                .setDuration(160L)
                .setInterpolator(new AccelerateInterpolator(1.2f))
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!visible) {
                            spinner.stop();
                            pill.setVisibility(View.GONE);
                        }
                    }
                })
                .start();
    }

    /**
     * Bottom-left while the picture is clear; top-right while the channel panel
     * is open, so it never sits on top of the panel.
     */
    void setPanelOpen(boolean value) {
        if (panelOpen == value) return;
        panelOpen = value;

        if (!visible) {
            place();
            return;
        }

        pill.animate().cancel();
        pill.animate()
                .alpha(0f)
                .setDuration(110L)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        place();
                        if (!visible) return;
                        pill.setTranslationY(panelOpen ? -dp(8) : dp(8));
                        pill.animate()
                                .alpha(1f)
                                .translationY(0f)
                                .setDuration(220L)
                                .setInterpolator(new DecelerateInterpolator(1.6f))
                                .start();
                    }
                })
                .start();
    }

    private void place() {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) pill.getLayoutParams();
        if (panelOpen) {
            params.gravity = Gravity.TOP | Gravity.END;
            params.setMargins(0, dp(24), dp(28), 0);
        } else {
            params.gravity = Gravity.BOTTOM | Gravity.START;
            params.setMargins(dp(28), 0, 0, dp(26));
        }
        pill.setLayoutParams(params);
    }

    void destroy() {
        handler.removeCallbacksAndMessages(null);
        sweep.animate().cancel();
        pill.animate().cancel();
        sweep.stop();
        spinner.stop();
    }

    private void reveal() {
        visible = true;
        label.setText(pendingLabel);

        sweep.animate().cancel();
        sweep.setVisibility(View.VISIBLE);
        sweep.start();
        sweep.animate().alpha(1f).setDuration(220L).start();

        pill.animate().cancel();
        pill.setVisibility(View.VISIBLE);
        spinner.start();

        place();
        pill.setAlpha(0f);
        pill.setTranslationY(panelOpen ? -dp(8) : dp(8));
        pill.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .start();
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    // ---------------------------------------------------------------------
    // Views
    // ---------------------------------------------------------------------

    /** A soft comet of light that travels along the bottom edge. */
    private static final class SweepLine extends View {
        private final Paint trackPaint = new Paint();
        private final Paint cometPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int accent;
        private float segment = 0f;
        private float progress = 0f;
        private ValueAnimator animator;

        SweepLine(Activity activity, int accent) {
            super(activity);
            this.accent = accent;
            trackPaint.setColor(0x14FFFFFF);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            segment = w * 0.30f;
            cometPaint.setShader(new LinearGradient(
                    0f, 0f, segment, 0f,
                    new int[]{
                            Color.argb(0, Color.red(accent), Color.green(accent), Color.blue(accent)),
                            accent,
                            0xFFFFE9A8},
                    new float[]{0f, 0.75f, 1f},
                    Shader.TileMode.CLAMP));
        }

        void start() {
            if (animator != null) return;
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(1400L);
            animator.setInterpolator(new AccelerateDecelerateInterpolator());
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    progress = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        }

        void stop() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || segment <= 0f) return;

            canvas.drawRect(0f, 0f, w, h, trackPaint);

            float x = -segment + progress * (w + segment);
            canvas.save();
            canvas.translate(x, 0f);
            canvas.drawRect(0f, 0f, segment, h, cometPaint);
            canvas.restore();
        }
    }

    /** A thin arc with a fading tail that turns. */
    private static final class ArcSpinner extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF oval = new RectF();
        private final int accent;
        private float angle = 0f;
        private ValueAnimator animator;

        ArcSpinner(Activity activity, int accent) {
            super(activity);
            this.accent = accent;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);

            float stroke = Math.max(2f, w * 0.12f);
            paint.setStrokeWidth(stroke);

            float inset = stroke / 2f + 0.5f;
            oval.set(inset, inset, w - inset, h - inset);

            paint.setShader(new SweepGradient(
                    w / 2f, h / 2f,
                    new int[]{
                            Color.argb(0, Color.red(accent), Color.green(accent), Color.blue(accent)),
                            accent},
                    new float[]{0f, 0.75f}));
        }

        void start() {
            if (animator != null) return;
            animator = ValueAnimator.ofFloat(0f, 360f);
            animator.setDuration(900L);
            animator.setInterpolator(new LinearInterpolator());
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    angle = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        }

        void stop() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.save();
            canvas.rotate(angle, getWidth() / 2f, getHeight() / 2f);
            canvas.drawArc(oval, 0f, 270f, false, paint);
            canvas.restore();
        }
    }
}
