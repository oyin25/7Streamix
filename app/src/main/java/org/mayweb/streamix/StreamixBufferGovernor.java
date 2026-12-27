package org.mayweb.streamix;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

import java.util.ArrayDeque;

/**
 * Stops the "play 5 seconds, stall, play 5 seconds, stall" loop on slow links.
 *
 * ExoPlayer already pauses when its buffer runs dry and resumes once
 * bufferForPlaybackAfterRebuffer is reached. On a connection slower than the
 * video that threshold is reached again and again, so playback keeps
 * thrashing. This governor watches for repeated stalls and, from the second
 * one inside two minutes, holds playback until a larger, deliberately chosen
 * cushion has been downloaded. One longer wait replaces many short ones.
 *
 * Rules that keep it safe:
 *  - it only reacts to real stalls (never to a user seek or to the first load);
 *  - the first stall is left to ExoPlayer, the hold begins from the second;
 *  - a hold never lasts more than 45 seconds;
 *  - tapping play while holding ends the hold immediately;
 *  - a hold ends if the player window is no longer visible.
 *
 * It uses only stable Player APIs, so it does not depend on a particular
 * Media3 LoadControl signature.
 */
public final class StreamixBufferGovernor implements Player.Listener {

    public interface Callback {
        /** Main thread. percent is 0..100 while holding. */
        void onHoldChanged(boolean holding, int percent);

        /** Main thread. Connection is persistently slower than the video. */
        void onSlowConnection();

        /** Main thread. False when the player window is gone or closing. */
        boolean isHostVisible();
    }

    private static final long TICK_MS = 500L;
    private static final long STALL_WINDOW_MS = 120_000L;
    private static final long HOLD_WINDOW_MS = 360_000L;
    private static final long MAX_HOLD_MS = 45_000L;
    private static final long MIN_TARGET_MS = 8_000L;
    private static final long HINT_COOLDOWN_MS = 600_000L;

    private final ExoPlayer player;
    private final Callback callback;
    private final long hardCapMs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final ArrayDeque<Long> stallTimes = new ArrayDeque<Long>();
    private final ArrayDeque<Long> holdTimes = new ArrayDeque<Long>();

    private boolean released;
    private boolean holding;
    private boolean selfChange;
    private boolean seeking;
    private int lastState;

    private long holdStartedAt;
    private long lastTickAt;
    private long lastHintAt;

    private int totalStalls;
    private long watchedMs;

    // Smoothed "seconds of video downloaded per second of real time".
    private float fillRate = -1f;
    private long rateWindowStart;
    private long rateWindowEnd;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (released) return;
            onTick();
            handler.postDelayed(this, TICK_MS);
        }
    };

    /**
     * @param hardCapMs upper bound for the cushion it will wait for. Keep it
     *                  below the load control's max buffer, because the player
     *                  never buffers more than that.
     */
    public StreamixBufferGovernor(ExoPlayer player, long hardCapMs, Callback callback) {
        this.player = player;
        this.callback = callback;
        this.hardCapMs = Math.max(MIN_TARGET_MS, hardCapMs);
        this.lastState = player.getPlaybackState();
        this.lastTickAt = SystemClock.elapsedRealtime();

        player.addListener(this);
        handler.postDelayed(tick, TICK_MS);
    }

    // ------------------------------------------------------------------
    // Public state
    // ------------------------------------------------------------------

    public boolean isHolding() {
        return holding;
    }

    public int getStallCount() {
        return totalStalls;
    }

    public long getWatchedMs() {
        return watchedMs;
    }

    public void release() {
        if (released) return;
        released = true;
        holding = false;
        handler.removeCallbacksAndMessages(null);
        try {
            player.removeListener(this);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Player.Listener
    // ------------------------------------------------------------------

    @Override
    public void onPlaybackStateChanged(int state) {
        if (released) return;

        int previous = lastState;
        lastState = state;

        if (state == Player.STATE_BUFFERING
                && previous == Player.STATE_READY
                && !seeking
                && !holding
                && player.getPlayWhenReady()) {
            onStall();
        }

        if (state == Player.STATE_READY || state == Player.STATE_ENDED) {
            seeking = false;
        }

        if (state == Player.STATE_ENDED && holding) {
            endHold(false);
        }
    }

    @Override
    public void onPositionDiscontinuity(
            Player.PositionInfo oldPosition,
            Player.PositionInfo newPosition,
            int reason) {

        if (released) return;

        if (reason == Player.DISCONTINUITY_REASON_SEEK
                || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
            seeking = true;
        }
        // Position jumped: the fill-rate window is meaningless now.
        rateWindowStart = 0L;
    }

    @Override
    public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
        if (released || selfChange) return;

        // The user tapped play while we were holding: respect it right away.
        if (holding && playWhenReady) {
            endHold(false);
        }
    }

    // ------------------------------------------------------------------
    // Stall + hold logic
    // ------------------------------------------------------------------

    private void onStall() {
        long now = SystemClock.elapsedRealtime();
        totalStalls++;

        stallTimes.addLast(now);
        trim(stallTimes, now, STALL_WINDOW_MS);

        if (stallTimes.size() >= 2) {
            beginHold(now);
        }
    }

    private void beginHold(long now) {
        holding = true;
        holdStartedAt = now;

        holdTimes.addLast(now);
        trim(holdTimes, now, HOLD_WINDOW_MS);

        selfChange = true;
        try {
            player.setPlayWhenReady(false);
        } finally {
            selfChange = false;
        }

        callback.onHoldChanged(true, 0);

        if (holdTimes.size() >= 3
                && fillRate >= 0f
                && fillRate < 0.8f
                && now - lastHintAt > HINT_COOLDOWN_MS) {
            lastHintAt = now;
            callback.onSlowConnection();
        }
    }

    private void endHold(boolean resume) {
        if (!holding) return;
        holding = false;

        if (resume) {
            selfChange = true;
            try {
                player.setPlayWhenReady(true);
            } finally {
                selfChange = false;
            }
        }
        callback.onHoldChanged(false, 100);
    }

    private long computeTarget() {
        int recent = stallTimes.size();

        long target = MIN_TARGET_MS + 4_000L * Math.max(0, recent - 2);

        // If the link is slower than the video, waiting for a fixed cushion
        // only delays the next stall. Size the cushion from the measured gap.
        if (fillRate >= 0f && fillRate < 0.95f) {
            long duration = player.getDuration();
            long remaining = duration > 0
                    ? Math.max(0L, duration - player.getCurrentPosition())
                    : 0L;
            long deficit = (long) ((1f - Math.max(0.05f, fillRate)) * remaining);
            target = Math.max(target, 6_000L + deficit);
        }

        return Math.min(target, hardCapMs);
    }

    // ------------------------------------------------------------------
    // Ticker
    // ------------------------------------------------------------------

    private void onTick() {
        long now = SystemClock.elapsedRealtime();

        if (player.isPlaying() && !holding) {
            watchedMs += Math.max(0L, now - lastTickAt);
        }
        lastTickAt = now;

        sampleFillRate(now);

        if (!holding) return;

        if (!callback.isHostVisible()) {
            // Never resume playback from a background/closing screen.
            endHold(false);
            return;
        }

        long buffered = player.getTotalBufferedDuration();
        long target = computeTarget();

        boolean enough = buffered >= target;
        boolean loadingStopped = !player.isLoading() && buffered >= 2_000L;
        boolean timedOut = now - holdStartedAt > MAX_HOLD_MS;
        boolean ended = player.getPlaybackState() == Player.STATE_ENDED;

        if (enough || loadingStopped || timedOut || ended) {
            endHold(true);
            return;
        }

        int percent = (int) Math.max(0L, Math.min(100L, buffered * 100L / Math.max(1L, target)));
        callback.onHoldChanged(true, percent);
    }

    private void sampleFillRate(long now) {
        if (!player.isLoading()) {
            rateWindowStart = 0L;
            return;
        }

        long end = player.getCurrentPosition() + player.getTotalBufferedDuration();

        if (rateWindowStart == 0L) {
            rateWindowStart = now;
            rateWindowEnd = end;
            return;
        }

        long elapsed = now - rateWindowStart;
        if (elapsed < 3_000L) return;

        float sample = (end - rateWindowEnd) / (float) elapsed;
        if (sample < 0f) sample = 0f;
        if (sample > 20f) sample = 20f;

        fillRate = fillRate < 0f ? sample : (0.6f * fillRate + 0.4f * sample);

        rateWindowStart = now;
        rateWindowEnd = end;
    }

    private static void trim(ArrayDeque<Long> times, long now, long windowMs) {
        while (!times.isEmpty() && now - times.peekFirst() > windowMs) {
            times.removeFirst();
        }
    }
}
