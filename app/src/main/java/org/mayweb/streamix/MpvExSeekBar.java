package org.mayweb.streamix;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.widget.SeekBar;

/**
 * SeekBar-compatible recreation of mpvEx's current Thick timeline style.
 *
 * mpvEx's Thick style uses a 16dp pill track, a 14dp gap around the playhead,
 * and a narrow 6dp x 16dp vertical rounded thumb. This class preserves the
 * normal Android SeekBar API, so the existing Streamix PlayerActivity can keep
 * using progress, secondaryProgress and OnSeekBarChangeListener unchanged.
 *
 * Two looks share this class:
 *  - Modern (default): the mpvEx Thick pill described above.
 *  - Classic: a thin 3dp line with a round thumb, drawn in Holo blue. It is switched on by
 *    android:tag="classic" in layout/player_classic.xml, or in code with setClassic(true).
 */
public class MpvExSeekBar extends SeekBar {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF playedRect = new RectF();
    private final RectF bufferedRect = new RectF();
    private final RectF unplayedRect = new RectF();
    private final RectF thumbRect = new RectF();

    private int accentColor = Color.rgb(213, 234, 50);
    private int bufferedColor = Color.argb(112, 255, 255, 255);
    private int unplayedColor = Color.argb(77, 213, 234, 50);

    private float density;
    private boolean scrubbing = false;
    private boolean classic = false;

    private static final int CLASSIC_ACCENT = Color.rgb(51, 181, 229);
    private static final int CLASSIC_UNPLAYED = Color.argb(77, 255, 255, 255);
    private static final int CLASSIC_BUFFERED = Color.argb(153, 255, 255, 255);

    public MpvExSeekBar(Context context) {
        super(context);
        init(context);
    }

    public MpvExSeekBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public MpvExSeekBar(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        density = getResources().getDisplayMetrics().density;

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                accentColor = getResources().getColor(R.color.streamix_mpvex_accent, context.getTheme());
                bufferedColor = getResources().getColor(R.color.streamix_mpvex_seek_buffered, context.getTheme());
                unplayedColor = getResources().getColor(R.color.streamix_mpvex_seek_unplayed, context.getTheme());
            } else {
                //noinspection deprecation
                accentColor = getResources().getColor(R.color.streamix_mpvex_accent);
                //noinspection deprecation
                bufferedColor = getResources().getColor(R.color.streamix_mpvex_seek_buffered);
                //noinspection deprecation
                unplayedColor = getResources().getColor(R.color.streamix_mpvex_seek_unplayed);
            }
        } catch (Throwable ignored) {
        }

        // PlayerActivity replaces max with the real media duration in milliseconds.
        // Start at 1 so an unknown duration can never render as a full timeline.
        setMax(1);
        setProgress(0);
        setSecondaryProgress(0);
        setSplitTrack(false);
        setThumb(new ColorDrawable(Color.TRANSPARENT));
        setProgressDrawable(new ColorDrawable(Color.TRANSPARENT));
        setBackgroundColor(Color.TRANSPARENT);
        setWillNotDraw(false);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        // The Classic layout marks its seek bar with android:tag="classic".
        if ("classic".equals(getTag())) {
            setClassic(true);
        }
    }

    /** Switches between the Modern pill and the Classic thin-line look. */
    public void setClassic(boolean value) {
        if (classic != value) {
            classic = value;
            invalidate();
        }
    }

    public boolean isClassic() {
        return classic;
    }

    /**
     * Kept so PlayerActivity can call the same hook for play/pause state.
     * Thick mpvEx style does not need to change its geometry when paused.
     */
    public void setPaused(boolean ignored) {
        // Thick geometry does not change between play/pause states.
        // Avoid an otherwise unnecessary redraw on TV.
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        if (classic) {
            drawClassic(canvas);
            return;
        }

        final float left = getPaddingLeft();
        final float right = getWidth() - getPaddingRight();
        final float width = Math.max(1f, right - left);
        final float cy = getHeight() * 0.5f;

        final int max = Math.max(1, getMax());
        final float playedFraction = clamp(getProgress() / (float) max);
        final float playedX = left + width * playedFraction;

        // Values taken from mpvEx's SeekbarStyle.Thick implementation.
        final float trackHeight = dp(16f);
        final float trackRadius = trackHeight * 0.5f;
        final float gapHalf = dp(14f) * 0.5f;
        final float thumbWidth = dp(6f);
        final float thumbHeight = dp(16f);

        final float top = cy - trackHeight * 0.5f;
        final float bottom = cy + trackHeight * 0.5f;
        final float gapStart = Math.max(left, playedX - gapHalf);
        final float gapEnd = Math.min(right, playedX + gapHalf);

        paint.setStyle(Paint.Style.FILL);

        // Played segment. Both outside and gap-facing ends are rounded in Thick mode.
        if (gapStart > left) {
            paint.setColor(accentColor);
            playedRect.set(left, top, gapStart, bottom);
            canvas.drawRoundRect(
                    playedRect,
                    trackRadius,
                    trackRadius,
                    paint
            );
        }

        // Unplayed segment starts after the 14dp playhead gap.
        if (right > gapEnd) {
            paint.setColor(unplayedColor);
            unplayedRect.set(gapEnd, top, right, bottom);
            canvas.drawRoundRect(
                    unplayedRect,
                    trackRadius,
                    trackRadius,
                    paint
            );
        }

        /*
         * Buffered progress is intentionally a different neutral color so it
         * cannot be mistaken for watched progress. Only the area AHEAD of the
         * playhead is painted as buffered.
         */
        final float bufferedFraction = clamp(
                Math.max(getProgress(), getSecondaryProgress()) / (float) max
        );
        final float bufferedX = left + width * bufferedFraction;

        if (bufferedX > gapEnd) {
            paint.setColor(bufferedColor);
            bufferedRect.set(gapEnd, top, Math.min(right, bufferedX), bottom);
            canvas.drawRoundRect(
                    bufferedRect,
                    trackRadius,
                    trackRadius,
                    paint
            );
        }

        // Narrow vertical Material3-style playhead used by mpvEx Thick seekbar.
        paint.setColor(accentColor);
        thumbRect.set(
                playedX - thumbWidth * 0.5f,
                cy - thumbHeight * 0.5f,
                playedX + thumbWidth * 0.5f,
                cy + thumbHeight * 0.5f
        );
        canvas.drawRoundRect(thumbRect, thumbWidth * 0.5f, thumbWidth * 0.5f, paint);

        // Slight emphasis while dragging, without changing the hit/seek behavior.
        if (scrubbing) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1f));
            paint.setColor(Color.argb(70, 255, 255, 255));
            canvas.drawRoundRect(thumbRect, thumbWidth * 0.5f, thumbWidth * 0.5f, paint);
        }
    }

    /** Classic look: thin track, light buffer, blue progress, round thumb that grows while dragging. */
    private void drawClassic(Canvas canvas) {
        final float left = getPaddingLeft();
        final float right = getWidth() - getPaddingRight();
        final float width = Math.max(1f, right - left);
        final float cy = getHeight() * 0.5f;

        final int max = Math.max(1, getMax());
        final float playedX = left + width * clamp(getProgress() / (float) max);
        final float bufferedX = left + width * clamp(
                Math.max(getProgress(), getSecondaryProgress()) / (float) max
        );

        final float half = dp(1.5f);          // 3dp track
        final float top = cy - half;
        final float bottom = cy + half;

        paint.setStyle(Paint.Style.FILL);

        paint.setColor(CLASSIC_UNPLAYED);
        canvas.drawRect(left, top, right, bottom, paint);

        if (bufferedX > playedX) {
            paint.setColor(CLASSIC_BUFFERED);
            canvas.drawRect(playedX, top, Math.min(right, bufferedX), bottom, paint);
        }

        paint.setColor(CLASSIC_ACCENT);
        canvas.drawRect(left, top, playedX, bottom, paint);

        final float thumbRadius = dp(scrubbing ? 11f : 8f);
        paint.setColor(CLASSIC_ACCENT);
        canvas.drawCircle(playedX, cy, thumbRadius, paint);

        if (scrubbing) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2f));
            paint.setColor(Color.WHITE);
            canvas.drawCircle(playedX, cy, thumbRadius, paint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event != null) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    scrubbing = true;
                    invalidate();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    scrubbing = false;
                    invalidate();
                    break;
            }
        }
        return super.onTouchEvent(event);
    }

    private float dp(float value) {
        return value * density;
    }

    private float clamp(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
