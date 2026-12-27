package org.mayweb.streamix.youtube;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView;

/** Owns one visible YouTube player and releases it when leaving YouTube playback. */
public final class StreamixYouTubePlayerHost implements LifecycleEventObserver {
    private static final String TAG = "StreamixYouTube";
    private final Activity activity;
    private final LifecycleOwner owner;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private FrameLayout container, host;
    private View nativeView;
    private YouTubePlayerView view;
    private YouTubePlayer player;
    private boolean playWhenResumed;
    private int generation;
    private Runnable timeout;

    public interface Listener {
        void onReady();
        void onState(PlayerConstants.PlayerState state);
        void onTime(float seconds);
        void onDuration(float seconds);
        void onLoadedFraction(float fraction);
        void onFailure(String reason);
    }

    public StreamixYouTubePlayerHost(Activity activity, LifecycleOwner owner, Listener listener) {
        this.activity = activity;
        this.owner = owner;
        this.listener = listener;
        owner.getLifecycle().addObserver(this);
    }

    /** Call on the main thread with the actual, visible player container. */
    public void start(FrameLayout parent, View nativePlayer, String id, float seconds, boolean autoplay) {
        release();
        if (parent == null || nativePlayer == null || id == null || !id.matches("[A-Za-z0-9_-]{11}")) {
            listener.onFailure("INVALID_VIDEO_OR_HOST");
            return;
        }
        final int session = ++generation;
        container = parent;
        nativeView = nativePlayer;
        final long deadline = SystemClock.uptimeMillis() + 15000L;
        waitForContainer(session, id, seconds, autoplay, deadline);
    }

    private void waitForContainer(int session, String id, float seconds,
                                  boolean autoplay, long deadline) {
        if (session != generation || activity.isFinishing() || container == null) return;
        FrameLayout parent = container;
        int width = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
        int height = parent.getHeight() - parent.getPaddingTop() - parent.getPaddingBottom();
        if (parent.getWindowToken() == null || !parent.isShown() || width <= 0 || height <= 0) {
            if (SystemClock.uptimeMillis() >= deadline) {
                Log.w(TAG, "Container not measured: " + width + "x" + height
                    + " attached=" + (parent.getWindowToken() != null) + " shown=" + parent.isShown());
                fail("PLAYER_CONTAINER_NOT_READY");
            } else {
                main.postDelayed(() -> waitForContainer(session, id, seconds, autoplay, deadline), 100L);
            }
            return;
        }
        nativeView.setVisibility(View.INVISIBLE);
        host = new FrameLayout(activity);
        host.setBackgroundColor(0xff000000);
        parent.addView(host, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        view = new YouTubePlayerView(activity);
        view.setEnableAutomaticInitialization(false);
        host.addView(view, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        parent.requestLayout();
        waitForPlayer(session, view, id, seconds, autoplay, deadline);
    }

    private void waitForPlayer(int session, YouTubePlayerView current, String id,
                               float seconds, boolean autoplay, long deadline) {
        if (session != generation || view != current || activity.isFinishing()) return;
        if (current.getWindowToken() == null || current.getWidth() <= 0 || current.getHeight() <= 0) {
            if (SystemClock.uptimeMillis() >= deadline) {
                Log.w(TAG, "Player not measured: " + current.getWidth() + "x" + current.getHeight()
                    + " host=" + host.getWidth() + "x" + host.getHeight()
                    + " container=" + container.getWidth() + "x" + container.getHeight());
                fail("PLAYER_LAYOUT_ZERO");
            } else {
                main.postDelayed(() -> waitForPlayer(session, current, id, seconds, autoplay, deadline), 100L);
            }
            return;
        }
        Log.i(TAG, "Initializing measured player " + current.getWidth() + "x" + current.getHeight());
        armTimeout(session, "INITIALIZATION_TIMEOUT");
        IFramePlayerOptions options = new IFramePlayerOptions.Builder(activity)
            .controls(0).fullscreen(0).ccLoadPolicy(0).build();
        current.initialize(new AbstractYouTubePlayerListener() {
            @Override public void onReady(YouTubePlayer p) {
                dispatch(session, () -> {
                    player = p;
                    Log.i(TAG, "ready; host " + host.getWidth() + "x" + host.getHeight()
                        + ", player " + current.getWidth() + "x" + current.getHeight());
                    listener.onReady();
                    if (owner.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                        armTimeout(session, "PLAYBACK_TIMEOUT");
                    }
                    if (autoplay && !activity.isFinishing()
                        && owner.getLifecycle().getCurrentState().isAtLeast(
                            androidx.lifecycle.Lifecycle.State.RESUMED)) {
                        p.loadVideo(id, Math.max(0f, seconds));
                    } else {
                        playWhenResumed = autoplay;
                        p.cueVideo(id, Math.max(0f, seconds));
                    }
                });
            }
            @Override public void onStateChange(YouTubePlayer p, PlayerConstants.PlayerState state) {
                dispatch(session, () -> {
                    Log.d(TAG, "state " + state);
                    if (state == PlayerConstants.PlayerState.PLAYING
                        || state == PlayerConstants.PlayerState.PAUSED
                        || state == PlayerConstants.PlayerState.VIDEO_CUED
                        || state == PlayerConstants.PlayerState.ENDED) cancelTimeout();
                    listener.onState(state);
                });
            }
            @Override public void onCurrentSecond(YouTubePlayer p, float s) {
                dispatch(session, () -> listener.onTime(s));
            }
            @Override public void onVideoDuration(YouTubePlayer p, float s) {
                dispatch(session, () -> listener.onDuration(s));
            }
            @Override public void onVideoLoadedFraction(YouTubePlayer p, float f) {
                dispatch(session, () -> listener.onLoadedFraction(f));
            }
            @Override public void onError(YouTubePlayer p, PlayerConstants.PlayerError error) {
                dispatch(session, () -> fail("YOUTUBE_" + error.name()));
            }
        }, options);
    }

    private void dispatch(int session, Runnable action) {
        main.post(() -> {
            if (session == generation && view != null && !activity.isFinishing()
                && owner.getLifecycle().getCurrentState() != Lifecycle.State.DESTROYED) action.run();
        });
    }
    private void armTimeout(int session, String reason) {
        cancelTimeout();
        timeout = () -> {
            if (session == generation && view != null) fail(reason);
        };
        main.postDelayed(timeout, 30000L);
    }
    private void cancelTimeout() {
        if (timeout != null) main.removeCallbacks(timeout);
        timeout = null;
    }
    private void fail(String reason) {
        Log.w(TAG, reason);
        release();
        listener.onFailure(reason);
    }
    @Override public void onStateChanged(LifecycleOwner source, Lifecycle.Event event) {
        if (event == Lifecycle.Event.ON_RESUME && view != null && player == null) {
            armTimeout(generation, "INITIALIZATION_TIMEOUT");
        }
        if (event == Lifecycle.Event.ON_RESUME && playWhenResumed && player != null) {
            playWhenResumed = false;
            armTimeout(generation, "PLAYBACK_TIMEOUT");
            player.play();
        }
        if (event == Lifecycle.Event.ON_STOP) {
            cancelTimeout();
            pause();
        }
        if (event == Lifecycle.Event.ON_DESTROY) {
            release();
            owner.getLifecycle().removeObserver(this);
        }
    }
    public void play() { if (player != null) player.play(); }
    public void pause() { if (player != null) player.pause(); }
    public void seek(float seconds) { if (player != null) player.seekTo(Math.max(0f, seconds)); }
    public void speed(double speed) {
        if (player == null) return;
        PlayerConstants.PlaybackRate best = PlayerConstants.PlaybackRate.RATE_1;
        double distance = Double.MAX_VALUE;
        double[] rates = {0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2};
        PlayerConstants.PlaybackRate[] values = {
            PlayerConstants.PlaybackRate.RATE_0_25, PlayerConstants.PlaybackRate.RATE_0_5,
            PlayerConstants.PlaybackRate.RATE_0_75, PlayerConstants.PlaybackRate.RATE_1,
            PlayerConstants.PlaybackRate.RATE_1_25, PlayerConstants.PlaybackRate.RATE_1_5,
            PlayerConstants.PlaybackRate.RATE_1_75, PlayerConstants.PlaybackRate.RATE_2
        };
        for (int i = 0; i < rates.length; i++) {
            if (Math.abs(rates[i] - speed) < distance) {
                distance = Math.abs(rates[i] - speed);
                best = values[i];
            }
        }
        player.setPlaybackRate(best);
    }
    /** Call on the main thread. Invalidates callbacks from the old player. */
    public void release() {
        generation++;
        cancelTimeout();
        main.removeCallbacksAndMessages(null);
        player = null;
        playWhenResumed = false;
        if (view != null) {
            view.release();
            view = null;
        }
        if (host != null && container != null) container.removeView(host);
        if (nativeView != null) nativeView.setVisibility(View.VISIBLE);
        host = null;
        container = null;
        nativeView = null;
    }
}
