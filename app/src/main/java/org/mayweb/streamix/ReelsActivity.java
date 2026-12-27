package org.mayweb.streamix;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;
import org.mayweb.streamix.reels.ReelItem;
import org.mayweb.streamix.reels.ReelsAdapter;
import org.mayweb.streamix.reels.ReelsFeedSource;
import org.mayweb.streamix.reels.WatchOptionsSheet;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Standalone Streamix Reels screen.
 *
 * This is intentionally an Activity, not a Fragment. MainActivity launches it directly.
 * Trailer playback uses the same StreamixAccountApiClient.getTrailer(mediaType, tmdbId)
 * contract and the same HLS/MP4 MIME handling used by DetailsActivity.
 */
public class ReelsActivity extends AppCompatActivity implements ReelsAdapter.Listener {

    private static final long PROGRESS_INTERVAL_MS = 250L;
    private static final long TRAILER_EXPIRY_SAFETY_SECONDS = 90L;

    /*
     * TikTok-style look-ahead. Keep this small on purpose: one or two silent
     * players are enough to make the next swipes feel immediate without
     * downloading half the feed.
     */
    private static final String PRELOAD_TAG = "StreamixReelsPreload";
    private static final int PRELOAD_AHEAD_MAX = 2;
    private static final int PRELOAD_MIN_BUFFER_MS = 2500;
    private static final int PRELOAD_MAX_BUFFER_MS = 12000;
    private static final int PRELOAD_PLAYBACK_MS = 350;
    private static final int PRELOAD_REBUFFER_MS = 900;

    private static final String STATE_POSITION = "reels_position";
    private static final String STATE_MUTED = "reels_muted";
    private static final String PREFS = "streamix_reels_state";

    private RecyclerView recycler;
    private LinearLayoutManager layoutManager;
    private PagerSnapHelper snapHelper;
    private ReelsAdapter adapter;

    private ImageButton btnBack;
    private ImageButton btnMute;
    private ProgressBar progress;
    private ProgressBar loader;
    private View stateContainer;
    private TextView stateTitle;
    private TextView stateBody;
    private TextView stateAction;

    private ExoPlayer player;
    private ReelsAdapter.ReelViewHolder currentHolder;
    private ReelItem currentItem;

    private int currentPosition = 0;
    private boolean muted = true;
    private boolean userPaused = false;
    private boolean sheetOpen = false;
    private boolean resumed = false;

    private int trailerRequestGeneration = 0;
    private int currentPlaybackRetryCount = 0;

    private boolean started = false;
    private String waitingForPrefetchKey = null;

    /*
     * Resolved + buffered next reels. The map never grows beyond the current
     * one/two-item look-ahead window because trimPreloadsToDesiredWindow() releases
     * everything else as soon as the user changes direction/position.
     */
    private final LinkedHashMap<String, PreloadedTrailer> preloadedTrailers =
            new LinkedHashMap<String, PreloadedTrailer>();
    private final HashSet<String> resolvingPreloadKeys =
            new HashSet<String>();

    private static final class PreloadedTrailer {
        final String key;
        final ReelItem item;
        final ExoPlayer player;

        PreloadedTrailer(String key, ReelItem item, ExoPlayer player) {
            this.key = key;
            this.item = item;
            this.player = player;
        }
    }

    private StreamixAccountApiClient accountApi;
    private SharedPreferences statePrefs;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            handler.postDelayed(this, PROGRESS_INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        configureWindow();
        setContentView(R.layout.activity_reels);

        recycler = findViewById(R.id.reels_recycler);
        btnBack = findViewById(R.id.reels_btn_back);
        btnMute = findViewById(R.id.reels_btn_mute);
        progress = findViewById(R.id.reels_progress);
        loader = findViewById(R.id.reels_loader);
        stateContainer = findViewById(R.id.reels_state);
        stateTitle = findViewById(R.id.reels_state_title);
        stateBody = findViewById(R.id.reels_state_body);
        stateAction = findViewById(R.id.reels_state_action);

        if (savedInstanceState != null) {
            currentPosition = savedInstanceState.getInt(STATE_POSITION, 0);
            muted = savedInstanceState.getBoolean(STATE_MUTED, true);
        }

        statePrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        accountApi = new StreamixAccountApiClient(this);

        setupRecycler();
        renderMuteIcon();

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        btnMute.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleMute();
            }
        });

        requestReels();
    }

    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            window.getDecorView().setSystemUiVisibility(0);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        initPlayer();
        recycler.post(new Runnable() {
            @Override
            public void run() {
                if (adapter == null || adapter.getItemCount() == 0) return;
                if (currentPosition > 0 && currentPosition < adapter.getItemCount()) {
                    layoutManager.scrollToPositionWithOffset(currentPosition, 0);
                }
                playSnappedPage();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        ensureCurrentTrailerFreshAndResume();
        handler.removeCallbacks(progressTicker);
        handler.post(progressTicker);
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(progressTicker);
        if (player != null) player.setPlayWhenReady(false);
        super.onPause();
    }

    @Override
    protected void onStop() {
        started = false;
        waitingForPrefetchKey = null;
        releaseCurrentHolder();
        releaseAllPreloads();
        releasePlayer();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        trailerRequestGeneration++;
        releaseAllPreloads();
        resolvingPreloadKeys.clear();
        if (accountApi != null) {
            accountApi.shutdown();
            accountApi = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putInt(STATE_POSITION, currentPosition);
        outState.putBoolean(STATE_MUTED, muted);
        super.onSaveInstanceState(outState);
    }

    private boolean isActivitySafe() {
        if (isFinishing()) return false;
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1 || !isDestroyed();
    }

    private void setupRecycler() {
        layoutManager = new LinearLayoutManager(this, RecyclerView.VERTICAL, false);
        adapter = new ReelsAdapter(this);
        snapHelper = new PagerSnapHelper();

        recycler.setLayoutManager(layoutManager);
        recycler.setAdapter(adapter);
        recycler.setHasFixedSize(true);
        recycler.setItemAnimator(null);
        recycler.setItemViewCacheSize(2);
        snapHelper.attachToRecyclerView(recycler);

        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return;

                View snap = snapHelper.findSnapView(layoutManager);
                if (snap == null) return;

                int pos = layoutManager.getPosition(snap);
                if (pos == RecyclerView.NO_POSITION || pos >= adapter.getItemCount()) return;

                if (pos != currentPosition || currentHolder == null) {
                    startPlayback(recycler.getChildViewHolder(snap), pos);
                }
            }
        });

        recycler.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
            @Override
            public void onChildViewAttachedToWindow(@NonNull View view) {
                if (currentHolder != null || player == null || adapter.getItemCount() == 0) return;
                int pos = layoutManager.getPosition(view);
                if (pos == currentPosition && pos >= 0 && pos < adapter.getItemCount()) {
                    startPlayback(recycler.getChildViewHolder(view), pos);
                }
            }

            @Override
            public void onChildViewDetachedFromWindow(@NonNull View view) {
                if (currentHolder != null && currentHolder.itemView == view) {
                    releaseCurrentHolder();
                    if (player != null) player.setPlayWhenReady(false);
                }
            }
        });
    }

    // -----------------------------------------------------------------------------------------
    // Feed
    // -----------------------------------------------------------------------------------------

    private void requestReels() {
        loader.setVisibility(View.VISIBLE);
        stateContainer.setVisibility(View.GONE);

        ReelsFeedSource.loadInitial(this, new ReelsFeedSource.Callback() {
            @Override
            public void onLoaded(@Nullable final List<ReelItem> items) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        submitReels(items);
                    }
                });
            }

            @Override
            public void onError(@Nullable final String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showReelsError(message);
                    }
                });
            }
        });
    }

    /** You can also call this directly if your own Activity code already has a list. */
    public void submitReels(@Nullable List<ReelItem> list) {
        if (!isActivitySafe() || adapter == null) return;

        loader.setVisibility(View.GONE);

        if (list == null || list.isEmpty()) {
            adapter.setItems(null);
            showState(
                    R.string.reels_empty_title,
                    getString(R.string.reels_empty_body),
                    false
            );
            return;
        }

        for (ReelItem item : list) {
            normalizeItem(item);
            restoreLocalState(item);
        }

        stateContainer.setVisibility(View.GONE);
        adapter.setItems(list);
        currentPosition = Math.min(currentPosition, list.size() - 1);

        recycler.post(new Runnable() {
            @Override
            public void run() {
                if (adapter == null || adapter.getItemCount() == 0) return;
                layoutManager.scrollToPositionWithOffset(currentPosition, 0);
                playSnappedPage();
            }
        });
    }

    public void appendReels(@Nullable List<ReelItem> more) {
        if (adapter == null || more == null || more.isEmpty()) return;
        for (ReelItem item : more) {
            normalizeItem(item);
            restoreLocalState(item);
        }
        adapter.addItems(more);
        scheduleNextTrailerPreloads(currentPosition);
    }

    private void showReelsError(@Nullable String message) {
        loader.setVisibility(View.GONE);
        String body = TextUtils.isEmpty(message)
                ? getString(R.string.reels_error_body)
                : message;
        showState(R.string.reels_error_title, body, true);
    }

    private void showState(int titleRes, String body, boolean withRetry) {
        stateTitle.setText(titleRes);
        stateBody.setText(body);
        stateAction.setVisibility(withRetry ? View.VISIBLE : View.GONE);
        stateAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestReels();
            }
        });
        stateContainer.setVisibility(View.VISIBLE);
    }

    private void normalizeItem(ReelItem item) {
        if (item == null) return;

        if (TextUtils.isEmpty(item.mediaType)) {
            item.mediaType = "movie";
        } else if (!"tv".equalsIgnoreCase(item.mediaType)) {
            item.mediaType = "movie";
        } else {
            item.mediaType = "tv";
        }

        if (item.watchOptions == null) {
            item.watchOptions = new java.util.ArrayList<ReelItem.WatchOption>();
        }

        boolean hasStreamix = false;
        for (ReelItem.WatchOption option : item.watchOptions) {
            if (option != null && option.type == ReelItem.WatchOption.TYPE_STREAMIX) {
                hasStreamix = true;
                break;
            }
        }

        if (!hasStreamix) {
            item.watchOptions.add(0, new ReelItem.WatchOption(
                    ReelItem.WatchOption.TYPE_STREAMIX,
                    null,
                    null
            ).withBadge("In app"));
        }
    }

    // -----------------------------------------------------------------------------------------
    // Player
    // -----------------------------------------------------------------------------------------

    private void initPlayer() {
        if (player != null) return;
        player = createPlayer(false);
        player.setVolume(muted ? 0f : 1f);
    }

    /**
     * Every player, including silent look-ahead players, gets the same listener.
     * UI callbacks are applied only when that exact player is the current player.
     */
    private ExoPlayer createPlayer(boolean preloadMode) {
        ExoPlayer.Builder builder = StreamixTvPlayers.builder(this);

        if (preloadMode) {
            DefaultLoadControl preloadLoadControl =
                    new DefaultLoadControl.Builder()
                            .setBufferDurationsMs(
                                    PRELOAD_MIN_BUFFER_MS,
                                    PRELOAD_MAX_BUFFER_MS,
                                    PRELOAD_PLAYBACK_MS,
                                    PRELOAD_REBUFFER_MS
                            )
                            .setPrioritizeTimeOverSizeThresholds(true)
                            .build();
            builder.setLoadControl(preloadLoadControl);
        }

        final ExoPlayer created = builder.build();
        created.setRepeatMode(Player.REPEAT_MODE_ONE);
        created.setVolume(preloadMode ? 0f : (muted ? 0f : 1f));

        created.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (created == player && currentHolder != null) {
                    currentHolder.setBuffering(state == Player.STATE_BUFFERING);
                }
            }

            @Override
            public void onRenderedFirstFrame() {
                if (created == player && currentHolder != null) {
                    currentHolder.showVideo();
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                if (created != player) {
                    removePreloadByPlayer(created, true);
                    return;
                }

                if (currentHolder != null) {
                    currentHolder.hideVideo();
                    currentHolder.setBuffering(false);
                }

                if (currentItem != null && currentPlaybackRetryCount < 1) {
                    currentPlaybackRetryCount++;
                    invalidateTrailerCache(currentItem);
                    int generation = ++trailerRequestGeneration;
                    resolveTrailer(currentItem, generation, true);
                }
            }
        });

        return created;
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }

    private void playSnappedPage() {
        if (recycler == null || layoutManager == null || player == null || adapter == null) return;
        if (adapter.getItemCount() == 0) return;

        View snap = snapHelper.findSnapView(layoutManager);
        if (snap == null) return;

        int position = layoutManager.getPosition(snap);
        if (position == RecyclerView.NO_POSITION || position >= adapter.getItemCount()) return;

        startPlayback(recycler.getChildViewHolder(snap), position);
    }

    private void startPlayback(RecyclerView.ViewHolder holder, int position) {
        if (!(holder instanceof ReelsAdapter.ReelViewHolder)) return;
        if (position < 0 || position >= adapter.getItemCount()) return;

        trailerRequestGeneration++;
        releaseCurrentHolder();

        currentPosition = position;
        currentPlaybackRetryCount = 0;
        userPaused = false;
        waitingForPrefetchKey = null;
        currentHolder = (ReelsAdapter.ReelViewHolder) holder;
        currentItem = adapter.getItem(position);
        progress.setProgress(0);

        if (currentItem == null || currentItem.tmdbId <= 0) {
            if (currentHolder != null) currentHolder.setBuffering(false);
            scheduleNextTrailerPreloads(position);
            return;
        }

        /*
         * Fast path: the next reel was already resolved and buffered by a silent
         * ExoPlayer. Promote that exact player instead of preparing the URL again.
         */
        PreloadedTrailer preloaded = takeFreshPreload(currentItem);
        if (preloaded != null) {
            ExoPlayer previous = player;
            if (previous != null && previous != preloaded.player) {
                try {
                    previous.release();
                } catch (Exception ignored) {
                }
            }

            player = preloaded.player;
            currentHolder.playerView.setPlayer(player);
            currentHolder.hideVideo();

            int state = player.getPlaybackState();
            if (state == Player.STATE_ENDED) {
                player.seekTo(0L);
            }
            currentHolder.setBuffering(
                    state != Player.STATE_READY && state != Player.STATE_ENDED
            );

            player.setRepeatMode(Player.REPEAT_MODE_ONE);
            player.setVolume(muted ? 0f : 1f);
            player.setPlayWhenReady(shouldPlay());

            Log.d(PRELOAD_TAG, "Promoted buffered reel " + currentItem.stableKey());
            scheduleNextTrailerPreloads(position);
            return;
        }

        if (player == null) {
            initPlayer();
        }
        if (player == null) {
            currentHolder.setBuffering(false);
            return;
        }

        currentHolder.playerView.setPlayer(player);
        player.stop();
        player.clearMediaItems();

        if (hasFreshTrailer(currentItem)) {
            prepareTrailerSource(currentItem);
        } else {
            currentHolder.setBuffering(true);
            String key = currentItem.stableKey();

            /*
             * If this title was already being resolved in the look-ahead request,
             * wait for that same request instead of issuing a duplicate HTTP call.
             */
            if (resolvingPreloadKeys.contains(key)) {
                waitingForPrefetchKey = key;
                Log.d(PRELOAD_TAG, "Current reel is waiting for in-flight prefetch " + key);
            } else {
                int generation = ++trailerRequestGeneration;
                resolveTrailer(currentItem, generation, false);
            }
        }

        scheduleNextTrailerPreloads(position);
    }

    private void resolveTrailer(final ReelItem item,
                                final int generation,
                                final boolean refreshing) {
        if (accountApi == null || item == null || item.tmdbId <= 0) {
            stopTrailerLoading();
            return;
        }

        accountApi.getTrailer(
                item.mediaType,
                (int) item.tmdbId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        if (!isActivitySafe()) return;

                        if (!applyTrailerResponse(item, result)) {
                            if (isCurrentPlayback(item, generation)) {
                                stopTrailerLoading();
                            }
                            return;
                        }

                        if (isCurrentPlayback(item, generation)) {
                            prepareTrailerSource(item);
                            scheduleNextTrailerPreloads(currentPosition);
                        }
                    }

                    @Override
                    public void onError(String error) {
                        if (!isActivitySafe()) return;
                        if (isCurrentPlayback(item, generation)) {
                            stopTrailerLoading();
                        }
                    }
                }
        );
    }

    /** Mirrors DetailsActivity's trailer response contract. */
    private boolean applyTrailerResponse(ReelItem item, JSONObject root) {
        if (item == null || root == null || !root.optBoolean("success", false)) {
            return false;
        }

        String imdbId = extractStreamingImdbId(root);
        if (!TextUtils.isEmpty(imdbId)) {
            item.imdbId = imdbId;
        }

        JSONObject stream = root.optJSONObject("stream");
        if (stream == null) {
            return false;
        }

        String url = stream.optString("url", "").trim();
        String type = stream.optString("type", "").trim().toLowerCase(Locale.US);
        String mime = stream.optString("mime_type", "").trim().toLowerCase(Locale.US);

        if (url.isEmpty()) {
            return false;
        }

        if (!"hls".equals(type) && !"mp4".equals(type)) {
            if (mime.contains("mpegurl") || mime.contains("m3u8")) {
                type = "hls";
            } else if (mime.contains("mp4")) {
                type = "mp4";
            } else {
                return false;
            }
        }

        item.trailerUrl = url;
        item.trailerType = type;
        item.trailerMimeType = mime;
        item.trailerExpiresAt = root.optLong("expires_at", 0L);
        return true;
    }

    /** Mirrors DetailsActivity's MediaItem MIME selection for HLS/MP4. */
    private void prepareTrailerSource(ReelItem item) {
        if (player == null || item == null || TextUtils.isEmpty(item.trailerUrl)) {
            stopTrailerLoading();
            return;
        }

        MediaItem mediaItem = buildTrailerMediaItem(item);
        if (mediaItem == null) {
            stopTrailerLoading();
            return;
        }

        if (currentHolder != null) {
            currentHolder.setBuffering(true);
            currentHolder.hideVideo();
        }

        player.setMediaItem(mediaItem);
        player.prepare();
        player.setVolume(muted ? 0f : 1f);
        player.setPlayWhenReady(shouldPlay());
    }

    private MediaItem buildTrailerMediaItem(ReelItem item) {
        if (item == null || TextUtils.isEmpty(item.trailerUrl)) {
            return null;
        }

        MediaItem.Builder mediaBuilder = new MediaItem.Builder()
                .setUri(item.trailerUrl.trim());

        if ("hls".equalsIgnoreCase(item.trailerType)) {
            mediaBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
        } else if ("mp4".equalsIgnoreCase(item.trailerType)) {
            mediaBuilder.setMimeType(MimeTypes.VIDEO_MP4);
        } else if (!TextUtils.isEmpty(item.trailerMimeType)) {
            mediaBuilder.setMimeType(item.trailerMimeType.trim());
        }

        return mediaBuilder.build();
    }

    // -----------------------------------------------------------------------------------------
    // Two-reel look-ahead: resolve signed URLs + buffer the first seconds in silent players.
    // -----------------------------------------------------------------------------------------

    private int getPreloadAheadCount() {
        try {
            ConnectivityManager connectivity =
                    (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (connectivity != null && connectivity.isActiveNetworkMetered()) {
                return 1;
            }
        } catch (Exception ignored) {
        }
        return PRELOAD_AHEAD_MAX;
    }

    private void scheduleNextTrailerPreloads(int anchorPosition) {
        if (!started || accountApi == null || adapter == null || adapter.getItemCount() == 0) {
            return;
        }

        final Set<String> desired = new HashSet<String>();

        for (int offset = 1; offset <= getPreloadAheadCount(); offset++) {
            int position = anchorPosition + offset;
            if (position < 0 || position >= adapter.getItemCount()) {
                continue;
            }

            ReelItem item = adapter.getItem(position);
            if (item == null || item.tmdbId <= 0L) {
                continue;
            }

            desired.add(item.stableKey());
        }

        trimPreloadsToDesiredWindow(desired);

        for (int offset = 1; offset <= getPreloadAheadCount(); offset++) {
            int position = anchorPosition + offset;
            if (position < 0 || position >= adapter.getItemCount()) {
                continue;
            }

            ReelItem item = adapter.getItem(position);
            if (item == null || item.tmdbId <= 0L) {
                continue;
            }

            String key = item.stableKey();
            PreloadedTrailer existing = preloadedTrailers.get(key);
            if (existing != null && hasFreshTrailer(item)) {
                continue;
            }

            if (hasFreshTrailer(item)) {
                preparePreloadPlayer(item);
                continue;
            }

            resolveTrailerForPreload(item);
        }
    }

    private void resolveTrailerForPreload(final ReelItem item) {
        if (!started || accountApi == null || item == null || item.tmdbId <= 0L) {
            return;
        }

        final String key = item.stableKey();
        if (resolvingPreloadKeys.contains(key)) {
            return;
        }

        resolvingPreloadKeys.add(key);
        Log.d(PRELOAD_TAG, "Resolving next reel " + key);

        accountApi.getTrailer(
                item.mediaType,
                (int) item.tmdbId,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        resolvingPreloadKeys.remove(key);
                        if (!isActivitySafe()) return;

                        if (!applyTrailerResponse(item, result)) {
                            if (isCurrentItemKey(key) && key.equals(waitingForPrefetchKey)) {
                                waitingForPrefetchKey = null;
                                stopTrailerLoading();
                            }
                            return;
                        }

                        /*
                         * The user may have swiped onto this item while its prefetch
                         * request was still in flight. In that case immediately use
                         * the resolved URL as the foreground source, with no duplicate
                         * trailer API request.
                         */
                        if (isCurrentItemKey(key)) {
                            waitingForPrefetchKey = null;
                            prepareTrailerSource(item);
                            scheduleNextTrailerPreloads(currentPosition);
                            return;
                        }

                        if (started && isDesiredPreloadItem(item)) {
                            preparePreloadPlayer(item);
                        }
                    }

                    @Override
                    public void onError(String error) {
                        resolvingPreloadKeys.remove(key);
                        if (!isActivitySafe()) return;

                        if (isCurrentItemKey(key) && key.equals(waitingForPrefetchKey)) {
                            waitingForPrefetchKey = null;
                            int generation = ++trailerRequestGeneration;
                            resolveTrailer(item, generation, false);
                        }
                    }
                }
        );
    }

    private void preparePreloadPlayer(ReelItem item) {
        if (!started || item == null || !hasFreshTrailer(item) || !isDesiredPreloadItem(item)) {
            return;
        }

        final String key = item.stableKey();
        if (preloadedTrailers.containsKey(key)) {
            return;
        }

        MediaItem mediaItem = buildTrailerMediaItem(item);
        if (mediaItem == null) {
            return;
        }

        ExoPlayer preloadPlayer = createPlayer(true);
        preloadPlayer.setVolume(0f);
        preloadPlayer.setPlayWhenReady(false);
        preloadPlayer.setMediaItem(mediaItem);
        preloadPlayer.prepare();

        preloadedTrailers.put(
                key,
                new PreloadedTrailer(key, item, preloadPlayer)
        );

        Log.d(PRELOAD_TAG, "Buffering ahead " + key);
    }

    private PreloadedTrailer takeFreshPreload(ReelItem item) {
        if (item == null) return null;

        String key = item.stableKey();
        PreloadedTrailer entry = preloadedTrailers.remove(key);
        if (entry == null) {
            return null;
        }

        if (!hasFreshTrailer(item) || entry.player == null || entry.player.getMediaItemCount() == 0) {
            releasePreloadedEntry(entry);
            return null;
        }

        return entry;
    }

    private boolean isDesiredPreloadItem(ReelItem candidate) {
        if (!started || candidate == null || adapter == null) {
            return false;
        }

        String candidateKey = candidate.stableKey();
        for (int offset = 1; offset <= getPreloadAheadCount(); offset++) {
            int position = currentPosition + offset;
            if (position < 0 || position >= adapter.getItemCount()) {
                continue;
            }

            ReelItem desired = adapter.getItem(position);
            if (desired != null && candidateKey.equals(desired.stableKey())) {
                return true;
            }
        }

        return false;
    }

    private boolean isCurrentItemKey(String key) {
        return currentItem != null
                && key != null
                && key.equals(currentItem.stableKey())
                && currentHolder != null;
    }

    private void trimPreloadsToDesiredWindow(Set<String> desired) {
        Iterator<Map.Entry<String, PreloadedTrailer>> iterator =
                preloadedTrailers.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<String, PreloadedTrailer> mapEntry = iterator.next();
            PreloadedTrailer entry = mapEntry.getValue();

            boolean keep = desired != null
                    && desired.contains(mapEntry.getKey())
                    && entry != null
                    && hasFreshTrailer(entry.item);

            if (!keep) {
                iterator.remove();
                releasePreloadedEntry(entry);
            }
        }
    }

    private void removePreloadByPlayer(ExoPlayer source, boolean release) {
        if (source == null) return;

        Iterator<Map.Entry<String, PreloadedTrailer>> iterator =
                preloadedTrailers.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<String, PreloadedTrailer> mapEntry = iterator.next();
            PreloadedTrailer entry = mapEntry.getValue();
            if (entry != null && entry.player == source) {
                iterator.remove();
                if (release) {
                    releasePreloadedEntry(entry);
                }
                return;
            }
        }

        if (release && source != player) {
            try {
                source.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void releasePreloadedEntry(PreloadedTrailer entry) {
        if (entry == null || entry.player == null) return;
        try {
            entry.player.stop();
            entry.player.release();
        } catch (Exception ignored) {
        }
    }

    private void releaseAllPreloads() {
        for (PreloadedTrailer entry : preloadedTrailers.values()) {
            releasePreloadedEntry(entry);
        }
        preloadedTrailers.clear();
    }

    private void stopTrailerLoading() {
        if (currentHolder != null) {
            currentHolder.setBuffering(false);
            currentHolder.hideVideo();
        }
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
    }

    private boolean hasFreshTrailer(ReelItem item) {
        if (item == null || TextUtils.isEmpty(item.trailerUrl)) {
            return false;
        }

        if (item.trailerExpiresAt <= 0L) {
            return true;
        }

        long now = System.currentTimeMillis() / 1000L;
        return now < item.trailerExpiresAt - TRAILER_EXPIRY_SAFETY_SECONDS;
    }

    private void invalidateTrailerCache(ReelItem item) {
        if (item == null) return;
        item.trailerUrl = null;
        item.trailerType = null;
        item.trailerMimeType = null;
        item.trailerExpiresAt = 0L;
    }

    private boolean isCurrentPlayback(ReelItem item, int generation) {
        return generation == trailerRequestGeneration
                && currentItem == item
                && currentHolder != null;
    }

    private void ensureCurrentTrailerFreshAndResume() {
        if (player == null || currentHolder == null || currentItem == null) return;

        if (!hasFreshTrailer(currentItem)) {
            currentHolder.setBuffering(true);
            String key = currentItem.stableKey();
            if (resolvingPreloadKeys.contains(key)) {
                waitingForPrefetchKey = key;
            } else {
                int generation = ++trailerRequestGeneration;
                resolveTrailer(currentItem, generation, true);
            }
            return;
        }

        player.setPlayWhenReady(shouldPlay());
    }

    private void releaseCurrentHolder() {
        trailerRequestGeneration++;
        waitingForPrefetchKey = null;
        if (currentHolder != null) {
            currentHolder.playerView.setPlayer(null);
            currentHolder.resetPlaybackState();
            currentHolder = null;
        }
        currentItem = null;
    }

    private boolean shouldPlay() {
        return resumed && !sheetOpen && !userPaused;
    }

    private void updateProgress() {
        if (player == null || progress == null) return;
        long duration = player.getDuration();
        if (duration > 0L && duration != C.TIME_UNSET) {
            progress.setProgress((int) (player.getCurrentPosition() * 1000L / duration));
        } else {
            progress.setProgress(0);
        }
    }

    private void toggleMute() {
        muted = !muted;
        if (player != null) {
            player.setVolume(muted ? 0f : 1f);
        }
        renderMuteIcon();
    }

    private void renderMuteIcon() {
        if (btnMute == null) return;
        btnMute.setImageResource(muted
                ? R.drawable.ic_reel_volume_off
                : R.drawable.ic_reel_volume_on);
        btnMute.setContentDescription(getString(
                muted ? R.string.reels_unmute : R.string.reels_mute
        ));
    }

    @Override
    public void onTogglePlayback(ReelsAdapter.ReelViewHolder holder) {
        if (player == null || holder != currentHolder || currentItem == null) return;
        if (!hasFreshTrailer(currentItem)) return;

        boolean play = !player.getPlayWhenReady();
        userPaused = !play;
        player.setPlayWhenReady(play);
        holder.setPausedIndicator(!play);
    }

    // -----------------------------------------------------------------------------------------
    // Actions
    // -----------------------------------------------------------------------------------------

    @Override
    public void onWatchClicked(ReelItem item) {
        showWatchSheet(item);
    }

    @Override
    public void onDetailsClicked(ReelItem item) {
        openDetails(item);
    }

    @Override
    public void onShareClicked(ReelItem item) {
        String text = getString(
                R.string.reels_share_text,
                TextUtils.isEmpty(item.title) ? "this title" : item.title
        );
        if (!TextUtils.isEmpty(item.shareUrl)) {
            text = text + "\n" + item.shareUrl;
        }

        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, getString(R.string.reels_share)));
    }

    @Override
    public void onLikeChanged(ReelItem item) {
        if (item == null) return;
        statePrefs.edit()
                .putBoolean(item.stableKey() + ":liked", item.liked)
                .putInt(item.stableKey() + ":likeCount", item.likeCount)
                .apply();
    }

    @Override
    public void onSaveChanged(ReelItem item) {
        if (item == null) return;
        statePrefs.edit()
                .putBoolean(item.stableKey() + ":saved", item.saved)
                .apply();
        Toast.makeText(
                this,
                item.saved ? R.string.reels_list_added : R.string.reels_list_removed,
                Toast.LENGTH_SHORT
        ).show();
    }

    private void restoreLocalState(ReelItem item) {
        if (item == null || statePrefs == null) return;
        String key = item.stableKey();
        if (statePrefs.contains(key + ":liked")) {
            item.liked = statePrefs.getBoolean(key + ":liked", item.liked);
        }
        if (statePrefs.contains(key + ":likeCount")) {
            item.likeCount = statePrefs.getInt(key + ":likeCount", item.likeCount);
        }
        if (statePrefs.contains(key + ":saved")) {
            item.saved = statePrefs.getBoolean(key + ":saved", item.saved);
        }
    }

    private void showWatchSheet(final ReelItem item) {
        sheetOpen = true;
        if (player != null) {
            player.setPlayWhenReady(false);
        }

        WatchOptionsSheet.show(this, item, new WatchOptionsSheet.Listener() {
            @Override
            public void onOptionSelected(ReelItem reel, ReelItem.WatchOption option) {
                openOption(reel, option);
            }

            @Override
            public void onSheetDismissed() {
                sheetOpen = false;
                if (player != null && currentHolder != null) {
                    player.setPlayWhenReady(shouldPlay());
                }
            }
        });
    }

    private void openOption(ReelItem item, ReelItem.WatchOption option) {
        if (option == null) return;

        if (option.type == ReelItem.WatchOption.TYPE_STREAMIX) {
            openDetails(item);
            return;
        }

        if (TextUtils.isEmpty(option.url)) {
            Toast.makeText(this, R.string.reels_link_error, Toast.LENGTH_SHORT).show();
            return;
        }

        Uri uri = Uri.parse(option.url);
        String scheme = uri.getScheme();
        if (TextUtils.isEmpty(scheme)
                || "javascript".equalsIgnoreCase(scheme)
                || "file".equalsIgnoreCase(scheme)) {
            Toast.makeText(this, R.string.reels_link_error, Toast.LENGTH_SHORT).show();
            return;
        }

        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.reels_link_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void openDetails(ReelItem item) {
        if (item == null || item.tmdbId <= 0L) {
            Toast.makeText(this, R.string.reels_link_error, Toast.LENGTH_SHORT).show();
            return;
        }

        Intent intent = new Intent(this, DetailsActivity.class);
        int tmdbId = (int) Math.min(Integer.MAX_VALUE, item.tmdbId);

        intent.putExtra("media_id", tmdbId);
        intent.putExtra("tmdb_id", tmdbId);
        intent.putExtra("media_type", "tv".equalsIgnoreCase(item.mediaType) ? "tv" : "movie");
        intent.putExtra("title", safe(item.title));
        intent.putExtra("overview", safe(item.overview));
        intent.putExtra("poster_url", safe(item.posterUrl));
        intent.putExtra("backdrop_url", safe(item.backdropUrl));
        intent.putExtra("release_year", safe(item.year));

        if (!TextUtils.isEmpty(item.imdbId)) {
            intent.putExtra("imdb_id", item.imdbId);
        }

        startActivity(intent);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    // -----------------------------------------------------------------------------------------
    // Same IMDb extraction rules used by DetailsActivity
    // -----------------------------------------------------------------------------------------

    private String extractStreamingImdbId(JSONObject object) {
        if (object == null) return "";

        String value = normalizeStreamingImdbId(
                object.optString("imdb_id", object.optString("imdbId", ""))
        );
        if (!value.isEmpty()) return value;

        JSONObject data = object.optJSONObject("data");
        if (data != null) {
            value = normalizeStreamingImdbId(
                    data.optString("imdb_id", data.optString("imdbId", ""))
            );
            if (!value.isEmpty()) return value;
        }

        JSONObject externalIds = object.optJSONObject("external_ids");
        if (externalIds == null) {
            externalIds = object.optJSONObject("externalIds");
        }
        if (externalIds != null) {
            value = normalizeStreamingImdbId(
                    externalIds.optString("imdb_id", externalIds.optString("imdbId", ""))
            );
        }

        return value;
    }

    private String normalizeStreamingImdbId(String value) {
        if (value == null) return "";
        String clean = value.trim().toLowerCase(Locale.US);
        if (!clean.matches("^tt\\d+$")) return "";
        return clean;
    }
}
