package org.mayweb.streamix;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

public final class StreamixMaterial3Loader extends FrameLayout {

    private static final int ACCENT = Color.rgb(213, 234, 50);
    private View indicatorView;

    public StreamixMaterial3Loader(Context context) {
        super(context);
        init(context);
    }

    public StreamixMaterial3Loader(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public StreamixMaterial3Loader(
            Context context,
            AttributeSet attrs,
            int defStyleAttr
    ) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        setClipChildren(false);
        setClipToPadding(false);

        indicatorView = createOfficial(context);

        if (indicatorView == null) {
            indicatorView = new FallbackIndicator(context);
        }

        addView(
                indicatorView,
                new LayoutParams(
                        LayoutParams.MATCH_PARENT,
                        LayoutParams.MATCH_PARENT
                )
        );
    }

    public void setIndicatorColors(int... colors) {
        if (colors == null || colors.length == 0) {
            colors = new int[] { ACCENT };
        }

        if (indicatorView instanceof FallbackIndicator) {
            ((FallbackIndicator) indicatorView)
                    .setIndicatorColor(colors[0]);
            return;
        }

        try {
            Method m =
                    indicatorView
                            .getClass()
                            .getMethod(
                                    "setIndicatorColor",
                                    int[].class
                            );

            m.invoke(
                    indicatorView,
                    (Object) colors
            );
        } catch (Throwable ignored) {
        }
    }

    public void show() {
        setVisibility(View.VISIBLE);

        if (indicatorView instanceof FallbackIndicator) {
            ((FallbackIndicator) indicatorView).start();
            return;
        }

        try {
            indicatorView
                    .getClass()
                    .getMethod("show")
                    .invoke(indicatorView);
        } catch (Throwable ignored) {
        }
    }

    public void hide() {
        if (indicatorView instanceof FallbackIndicator) {
            ((FallbackIndicator) indicatorView).stop();
        } else if (indicatorView != null) {
            try {
                indicatorView
                        .getClass()
                        .getMethod("hide")
                        .invoke(indicatorView);
            } catch (Throwable ignored) {
            }
        }

        setVisibility(View.GONE);
    }

    public boolean isUsingOfficialMaterialIndicator() {
        return indicatorView != null
                && !(indicatorView instanceof FallbackIndicator);
    }

    private View createOfficial(Context context) {
        try {
            Class<?> clazz =
                    Class.forName(
                            "com.google.android.material.loadingindicator.LoadingIndicator"
                    );

            Constructor<?> constructor =
                    clazz.getConstructor(Context.class);

            Object object =
                    constructor.newInstance(context);

            if (!(object instanceof View)) {
                return null;
            }

            View view = (View) object;
            int size = dp(context, 44);

            invokeInt(clazz, view, "setIndicatorSize", size);
            invokeInt(clazz, view, "setContainerWidth", size);
            invokeInt(clazz, view, "setContainerHeight", size);

            try {
                Method colors =
                        clazz.getMethod(
                                "setIndicatorColor",
                                int[].class
                        );

                colors.invoke(
                        view,
                        (Object) new int[] {
                                ACCENT,
                                Color.rgb(231, 248, 93),
                                Color.rgb(183, 207, 35)
                        }
                );
            } catch (Throwable ignored) {
            }

            try {
                clazz
                        .getMethod(
                                "setContainerColor",
                                int.class
                        )
                        .invoke(
                                view,
                                Color.TRANSPARENT
                        );
            } catch (Throwable ignored) {
            }

            return view;

        } catch (Throwable ignored) {
            return null;
        }
    }

    private void invokeInt(
            Class<?> clazz,
            View view,
            String method,
            int value
    ) {
        try {
            clazz
                    .getMethod(method, int.class)
                    .invoke(view, value);
        } catch (Throwable ignored) {
        }
    }

    private static int dp(Context c, int value) {
        return Math.round(
                value
                        *
                c.getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    private static final class FallbackIndicator extends View {

        private static final int POINTS = 12;

        private final Paint paint =
                new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Path path =
                new Path();

        private final float[][] shapes = {
                {
                        1.00f, 0.89f, 1.03f, 0.90f,
                        1.01f, 0.90f, 1.05f, 0.90f,
                        1.01f, 0.88f, 1.03f, 0.90f
                },
                {
                        1.07f, 0.78f, 1.10f, 0.82f,
                        1.04f, 0.79f, 1.10f, 0.80f,
                        1.05f, 0.77f, 1.08f, 0.81f
                },
                {
                        0.98f, 0.91f, 1.07f, 0.86f,
                        1.08f, 0.88f, 0.99f, 0.92f,
                        1.06f, 0.86f, 1.07f, 0.89f
                },
                {
                        1.08f, 0.85f, 0.96f, 0.86f,
                        1.09f, 0.84f, 0.98f, 0.88f,
                        1.07f, 0.83f, 0.97f, 0.87f
                }
        };

        private ValueAnimator animator;
        private float progress;
        private int color = ACCENT;

        FallbackIndicator(Context context) {
            super(context);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        void setIndicatorColor(int value) {
            color = value;
            paint.setColor(value);
            invalidate();
        }

        void start() {
            if (animator != null && animator.isRunning()) {
                return;
            }

            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(1800L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(
                    new AccelerateDecelerateInterpolator()
            );

            animator.addUpdateListener(
                    new ValueAnimator.AnimatorUpdateListener() {
                        @Override
                        public void onAnimationUpdate(
                                ValueAnimator animation
                        ) {
                            progress =
                                    (Float)
                                            animation
                                                    .getAnimatedValue();
                            invalidate();
                        }
                    }
            );

            animator.start();
        }

        void stop() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();

            if (getVisibility() == View.VISIBLE) {
                start();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onVisibilityChanged(
                View changedView,
                int visibility
        ) {
            super.onVisibilityChanged(
                    changedView,
                    visibility
            );

            if (visibility == View.VISIBLE) {
                start();
            } else {
                stop();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            float min =
                    Math.min(
                            getWidth(),
                            getHeight()
                    );

            if (min <= 0f) {
                return;
            }

            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;

            paint.setStrokeWidth(
                    Math.max(
                            3f,
                            min * 0.105f
                    )
            );

            float radius = min * 0.30f;
            float phase = progress * shapes.length;

            int from =
                    ((int) Math.floor(phase))
                            %
                    shapes.length;

            int to =
                    (from + 1)
                            %
                    shapes.length;

            float fraction =
                    phase
                            -
                    (float) Math.floor(phase);

            float rotation =
                    progress * 540f;

            float[] xs = new float[POINTS];
            float[] ys = new float[POINTS];

            for (int i = 0; i < POINTS; i++) {
                float radial =
                        shapes[from][i]
                                +
                        (
                        shapes[to][i]
                                -
                        shapes[from][i]
                        )
                                *
                        fraction;

                double angle =
                        Math.toRadians(
                                rotation
                                        +
                                (
                                360f
                                        *
                                i
                                        /
                                POINTS
                                )
                        );

                xs[i] =
                        cx
                                +
                        (float) Math.cos(angle)
                                *
                        radius
                                *
                        radial;

                ys[i] =
                        cy
                                +
                        (float) Math.sin(angle)
                                *
                        radius
                                *
                        radial;
            }

            path.reset();

            path.moveTo(
                    (
                    xs[POINTS - 1]
                            +
                    xs[0]
                    )
                            *
                    0.5f,
                    (
                    ys[POINTS - 1]
                            +
                    ys[0]
                    )
                            *
                    0.5f
            );

            for (int i = 0; i < POINTS; i++) {
                int next =
                        (i + 1)
                                %
                        POINTS;

                path.quadTo(
                        xs[i],
                        ys[i],
                        (
                        xs[i]
                                +
                        xs[next]
                        )
                                *
                        0.5f,
                        (
                        ys[i]
                                +
                        ys[next]
                        )
                                *
                        0.5f
                );
            }

            path.close();

            paint.setColor(color);

            canvas.drawPath(
                    path,
                    paint
            );
        }
    }
}
