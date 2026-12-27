package org.mayweb.streamix.live;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Muted, low-bandwidth preview for the TV Sport page.
 *
 * The page calls {@link #show(SportEvent)} every time focus lands on a row.
 * Nothing starts until the focus has rested on the same row for a moment, so
 * scrolling quickly through the list never opens a single connection. After
 * that the event's streams are resolved (the same way the full screen player
 * does it), the first usable one is played muted, and the next one is tried
 * if it fails.
 *
 * If nothing works the preview just stays idle: the page keeps showing the
 * artwork and the user never sees an error for a feature they did not ask for.
 *
 * Everything runs on the main thread.
 */
public final class SportTvPreviewPlayer {

    public static final int STATE_IDLE = 0;
    public static final int STATE_LOADING = 1;
    public static final int STATE_PLAYING = 2;
    public static final int STATE_FAILED = 3;

    public interface Listener {
        void onPreviewState(String eventKey, int state);
    }

    /** How long focus has to rest on a row before a preview is started. */
    private static final long DWELL_MS = 1200L;
    private static final long START_TIMEOUT_MS = 12000L;
    private static final long CACHE_TTL_MS = 90000L;
    private static final int MAX_ATTEMPTS = 3;
    private static final int MAX_CACHE = 8;

    private static final class Cached {
        final long at;
        final ArrayList<SportStreams.Candidate> candidates;

        Cached(long at, ArrayList<SportStreams.Candidate> candidates) {
            this.at = at;
            this.candidates = candidates;
        }
    }

    private final Context appContext;
    private final PlayerView playerView;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final LinkedHashMap<String, Cached> cache =
            new LinkedHashMap<String, Cached>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
                    return size() > MAX_CACHE;
                }
            };

    private ExoPlayer player;
    private SportStreams.Handle resolving;
    private Runnable dwellTask;
    private Runnable timeoutTask;

    private SportEvent target;
    private ArrayList<SportStreams.Candidate> candidates =
            new ArrayList<SportStreams.Candidate>();
    private int attempt;
    private boolean triedHls;
    private boolean hostPaused;
    private boolean released;
    private int generation;
    private int state = STATE_IDLE;

    public SportTvPreviewPlayer(Context context, PlayerView playerView, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.playerView = playerView;
        this.listener = listener;
    }

    // ---------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------

    /** Focus landed on this event. Pass null when there is nothing to preview. */
    public void show(SportEvent event) {
        if (released) return;

        target = event;
        generation++;
        cancelWork();

        if (event == null || !eligible(event) || hostPaused) {
            setState(STATE_IDLE);
            return;
        }

        final int gen = generation;
        final SportEvent chosen = event;

        setState(STATE_IDLE);

        dwellTask = new Runnable() {
            @Override
            public void run() {
                dwellTask = null;
                begin(chosen, gen);
            }
        };
        handler.postDelayed(dwellTask, DWELL_MS);
    }

    /** Stop playing but remember the event so {@link #restart()} can resume. */
    public void stop() {
        if (released) return;

        generation++;
        cancelWork();
        setState(STATE_IDLE);
    }

    /** Start over for the last event, e.g. after a failed full screen start. */
    public void restart() {
        if (released || target == null) return;
        show(target);
    }

    public void onHostPause() {
        hostPaused = true;
        stop();
    }

    public void onHostResume() {
        hostPaused = false;
        restart();
    }

    public void release() {
        if (released) return;

        stop();
        released = true;
        handler.removeCallbacksAndMessages(null);
        cache.clear();
    }

    public int getState() {
        return state;
    }

    // ---------------------------------------------------------------------
    // Flow
    // ---------------------------------------------------------------------

    private boolean eligible(SportEvent event) {
        return event.state == SportEvent.State.LIVE
                || event.state == SportEvent.State.CHANNEL;
    }

    private void begin(final SportEvent event, final int gen) {
        if (gen != generation || released || hostPaused) return;

        Cached cached = cache.get(event.key);
        if (cached != null
                && System.currentTimeMillis() - cached.at < CACHE_TTL_MS
                && !cached.candidates.isEmpty()) {

            candidates = cached.candidates;
            attempt = 0;
            triedHls = false;
            setState(STATE_LOADING);
            playCandidate(gen);
            return;
        }

        setState(STATE_LOADING);

        resolving = SportStreams.resolve(
                appContext,
                event,
                new SportStreams.Callback() {
                    @Override
                    public void onResult(SportStreams.Result result) {
                        if (gen != generation || released) return;

                        resolving = null;

                        if (result == null || !result.hasStreams()) {
                            fail(gen);
                            return;
                        }

                        candidates = new ArrayList<SportStreams.Candidate>(result.candidates);
                        cache.put(event.key, new Cached(
                                System.currentTimeMillis(), candidates));

                        attempt = 0;
                        triedHls = false;
                        playCandidate(gen);
                    }
                });
    }

    private void playCandidate(final int gen) {
        if (gen != generation || released) return;

        releasePlayer();
        cancelTimeout();

        if (attempt >= candidates.size() || attempt >= MAX_ATTEMPTS) {
            fail(gen);
            return;
        }

        SportStreams.Candidate candidate = candidates.get(attempt);
        if (candidate == null || candidate.url == null || candidate.url.isEmpty()) {
            attempt++;
            playCandidate(gen);
            return;
        }

        HashMap<String, String> headers = new HashMap<String, String>();
        if (candidate.headers != null) headers.putAll(candidate.headers);

        // Media3 applies its own User-Agent last, so a custom one has to be
        // passed through setUserAgent instead of the request properties.
        String userAgent = "Streamix-Android-Live/1.0";
        for (Map.Entry<String, String> entry
                : new HashMap<String, String>(headers).entrySet()) {
            if ("user-agent".equalsIgnoreCase(entry.getKey())) {
                userAgent = entry.getValue();
                headers.remove(entry.getKey());
            }
        }

        DefaultHttpDataSource.Factory httpFactory =
                new DefaultHttpDataSource.Factory()
                        .setAllowCrossProtocolRedirects(true)
                        .setConnectTimeoutMs(8000)
                        .setReadTimeoutMs(10000)
                        .setUserAgent(userAgent);

        if (!headers.isEmpty()) {
            httpFactory.setDefaultRequestProperties(headers);
        }

        DefaultMediaSourceFactory mediaSourceFactory =
                new DefaultMediaSourceFactory(
                        new DefaultDataSource.Factory(appContext, httpFactory));

        // Small buffers: this is a thumbnail, not the main event.
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(2500, 9000, 1000, 1500)
                .build();

        final ExoPlayer next = org.mayweb.streamix.StreamixTvPlayers.builder(appContext)
                .setMediaSourceFactory(mediaSourceFactory)
                .setLoadControl(loadControl)
                .build();

        next.setVolume(0f);
        next.setTrackSelectionParameters(
                next.getTrackSelectionParameters()
                        .buildUpon()
                        .setMaxVideoSize(1280, 720)
                        .build());

        next.addListener(new Player.Listener() {
            @Override
            public void onRenderedFirstFrame() {
                if (next != player || gen != generation) return;

                cancelTimeout();
                setState(STATE_PLAYING);
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                if (next != player || gen != generation) return;
                handleError(error, gen);
            }
        });

        player = next;
        playerView.setPlayer(next);

        MediaItem.Builder item = new MediaItem.Builder().setUri(candidate.url);
        if (candidate.mime != null && !candidate.mime.isEmpty()) {
            item.setMimeType(candidate.mime);
        } else if (triedHls) {
            item.setMimeType(MimeTypes.APPLICATION_M3U8);
        }

        next.setMediaItem(item.build());
        next.prepare();
        next.play();

        timeoutTask = new Runnable() {
            @Override
            public void run() {
                timeoutTask = null;
                if (gen != generation || state == STATE_PLAYING) return;
                advance(gen);
            }
        };
        handler.postDelayed(timeoutTask, START_TIMEOUT_MS);
    }

    private void handleError(PlaybackException error, int gen) {
        if (player == null) return;

        // Live window slipped past: jump to the live edge and carry on.
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition();
            player.prepare();
            return;
        }

        SportStreams.Candidate current = attempt < candidates.size()
                ? candidates.get(attempt)
                : null;

        // Extension-less HLS URLs look like unknown files to Media3. Retry
        // the same source once, telling the player it is HLS.
        boolean container =
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                        || error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED;

        if (container
                && !triedHls
                && current != null
                && (current.mime == null || current.mime.isEmpty())) {
            triedHls = true;
            playCandidate(gen);
            return;
        }

        advance(gen);
    }

    private void advance(int gen) {
        attempt++;
        triedHls = false;
        playCandidate(gen);
    }

    private void fail(int gen) {
        if (gen != generation) return;

        releasePlayer();
        cancelTimeout();
        setState(STATE_FAILED);
    }

    // ---------------------------------------------------------------------
    // Housekeeping
    // ---------------------------------------------------------------------

    private void cancelWork() {
        if (dwellTask != null) {
            handler.removeCallbacks(dwellTask);
            dwellTask = null;
        }

        cancelTimeout();

        if (resolving != null) {
            resolving.cancel();
            resolving = null;
        }

        releasePlayer();
    }

    private void cancelTimeout() {
        if (timeoutTask != null) {
            handler.removeCallbacks(timeoutTask);
            timeoutTask = null;
        }
    }

    private void releasePlayer() {
        if (player == null) return;

        ExoPlayer old = player;
        player = null;

        try {
            playerView.setPlayer(null);
        } catch (Exception ignored) {
        }

        try {
            old.release();
        } catch (Exception ignored) {
        }
    }

    private void setState(int next) {
        if (state == next) return;

        state = next;

        if (listener != null) {
            listener.onPreviewState(target == null ? "" : target.key, next);
        }
    }
}
