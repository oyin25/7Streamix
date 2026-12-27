package org.mayweb.streamix;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * One muted Home-hero trailer player shared by the currently selected hero.
 *
 * Design rules:
 * - Hero artwork is always the permanent fallback.
 * - PlayerView stays alpha=0 until a real first video frame exists.
 * - No controller, spinner, buffering label or error UI is ever displayed.
 * - Touch / D-pad interaction immediately returns to artwork and pauses video.
 * - After an idle period the already-ready trailer fades back in.
 * - MP4 trailers are downloaded completely before first display when practical.
 * - HLS is cached through Media3 and is never shown before first frame.
 */
public final class HeroTrailerController {

    private static final String TAG = "StreamixHeroTrailer";

    private static final long MOBILE_IDLE_MS = 5000L;
    private static final long TV_IDLE_MS = 6500L;
    private static final long FADE_IN_MS = 360L;
    private static final long FADE_OUT_MS = 180L;

    private static final long MP4_FILE_CACHE_LIMIT_BYTES =
            384L * 1024L * 1024L;

    private static final long MAX_SINGLE_MP4_CACHE_BYTES =
            180L * 1024L * 1024L;

    private static final long HLS_CACHE_LIMIT_BYTES =
            160L * 1024L * 1024L;

    private static SimpleCache sharedHlsCache;
    private static StandaloneDatabaseProvider sharedHlsDatabase;

    private final Context appContext;
    private final PlayerView playerView;
    private final ImageView bannerView;
    private final boolean tvMode;

    private final Handler main =
            new Handler(Looper.getMainLooper());

    private final ExecutorService downloadExecutor =
            Executors.newSingleThreadExecutor();

    private ExoPlayer player;

    private volatile int mediaGeneration = 0;
    private String currentHeroKey = "";

    private boolean released = false;
    private boolean lifecyclePaused = false;
    private boolean userActive = false;
    private boolean firstFrameReady = false;
    private boolean videoVisible = false;
    private boolean bufferingFallbackVisible = false;

    // Last resolved trailer, so it can be re-prepared after the player was
    // released while Home was in the background (e.g. during full-screen playback).
    private String lastTrailerKey;
    private String lastTrailerUrl;
    private String lastTrailerType;
    private String lastTrailerMime;

    private final Runnable idleRunnable = new Runnable() {
        @Override
        public void run() {
            if (released) {
                return;
            }

            userActive = false;

            if (
                    !lifecyclePaused
                            && firstFrameReady
                            && player != null
            ) {
                try {
                    player.play();
                } catch (Throwable ignored) {
                }

                showVideoIfReady();
            }
        }
    };

    private final Runnable bufferingArtworkFallback = new Runnable() {
        @Override
        public void run() {
            if (
                    released
                            || lifecyclePaused
                            || userActive
                            || player == null
                            || player.getPlaybackState() != Player.STATE_BUFFERING
            ) {
                return;
            }

            bufferingFallbackVisible = true;
            fadeToBanner(false);
        }
    };

    public HeroTrailerController(
            Context context,
            PlayerView playerView,
            ImageView bannerView,
            boolean tvMode) {

        appContext = context.getApplicationContext();
        this.playerView = playerView;
        this.bannerView = bannerView;
        this.tvMode = tvMode;

        configurePlayerView();
    }

    private void configurePlayerView() {
        playerView.setUseController(false);
        playerView.setKeepContentOnPlayerReset(false);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
        playerView.setClickable(false);
        playerView.setFocusable(false);
        playerView.setAlpha(0f);
        playerView.setVisibility(View.VISIBLE);
    }

    /**
     * Called immediately when Home changes hero, before the trailer API returns.
     */
    public void beginHero(
            String heroKey,
            boolean causedByUserInteraction) {

        if (released) {
            return;
        }

        mediaGeneration++;
        currentHeroKey = safe(heroKey);
        firstFrameReady = false;
        bufferingFallbackVisible = false;

        main.removeCallbacks(bufferingArtworkFallback);
        main.removeCallbacks(idleRunnable);

        stopCurrentMedia();
        showBannerImmediately();

        userActive = causedByUserInteraction;

        if (causedByUserInteraction) {
            scheduleIdleResume();
        }
    }

    public void noTrailer(String heroKey) {
        if (!matches(heroKey) || released) {
            return;
        }

        firstFrameReady = false;
        stopCurrentMedia();
        showBannerImmediately();
    }

    /**
     * URL resolution is performed by HomeFragmentActivity through the existing
     * Streamix trailer API. This method owns caching/player preparation only.
     */
    public void prepareResolvedTrailer(
            final String heroKey,
            final String url,
            final String type,
            final String mimeType) {

        if (
                released
                        || !matches(heroKey)
                        || TextUtils.isEmpty(url)
        ) {
            return;
        }

        lastTrailerKey = heroKey;
        lastTrailerUrl = url;
        lastTrailerType = type;
        lastTrailerMime = mimeType;

        final int generation = mediaGeneration;
        final String normalizedType = normalizeType(type, mimeType, url);

        if ("mp4".equals(normalizedType)) {
            prepareMp4WithFullCache(
                    heroKey,
                    url,
                    generation
            );
            return;
        }

        preparePlayerSource(
                heroKey,
                Uri.parse(url),
                "hls".equals(normalizedType)
                        ? MimeTypes.APPLICATION_M3U8
                        : null,
                generation
        );
    }

    public void onUserInteraction() {
        if (released) {
            return;
        }

        userActive = true;
        main.removeCallbacks(idleRunnable);

        if (player != null) {
            try {
                player.pause();
            } catch (Throwable ignored) {
            }
        }

        fadeToBanner(true);
        scheduleIdleResume();
    }

    public void onHostPause() {
        if (released) {
            return;
        }

        lifecyclePaused = true;
        main.removeCallbacks(idleRunnable);
        main.removeCallbacks(bufferingArtworkFallback);

        // Do NOT just pause: a paused ExoPlayer keeps its hardware decoder and
        // up to ~2 minutes of buffered data in memory while the main player runs.
        // Release it fully; it is recreated lazily by ensurePlayer().
        mediaGeneration++;
        firstFrameReady = false;
        bufferingFallbackVisible = false;

        if (player != null) {
            try {
                playerView.setPlayer(null);
            } catch (Throwable ignored) {
            }

            try {
                player.release();
            } catch (Throwable ignored) {
            }

            player = null;
        }

        fadeToBanner(false);
    }

    public void onHostResume() {
        if (released) {
            return;
        }

        lifecyclePaused = false;

        // The player was released in onHostPause(); bring the trailer back.
        if (
                player == null
                        && lastTrailerUrl != null
                        && matches(lastTrailerKey)
        ) {
            prepareResolvedTrailer(
                    lastTrailerKey,
                    lastTrailerUrl,
                    lastTrailerType,
                    lastTrailerMime
            );
        }

        // Returning from Details/player counts as fresh interaction. Keep Home
        // calm for one idle interval instead of instantly showing moving video.
        userActive = true;
        scheduleIdleResume();
    }

    public void release() {
        if (released) {
            return;
        }

        released = true;
        mediaGeneration++;
        main.removeCallbacksAndMessages(null);

        if (player != null) {
            try {
                playerView.setPlayer(null);
            } catch (Throwable ignored) {
            }

            try {
                player.release();
            } catch (Throwable ignored) {
            }

            player = null;
        }

        downloadExecutor.shutdownNow();
        playerView.animate().cancel();
        bannerView.animate().cancel();
    }

    private void scheduleIdleResume() {
        if (released || lifecyclePaused) {
            return;
        }

        main.removeCallbacks(idleRunnable);
        main.postDelayed(
                idleRunnable,
                tvMode ? TV_IDLE_MS : MOBILE_IDLE_MS
        );
    }

    private void prepareMp4WithFullCache(
            final String heroKey,
            final String url,
            final int generation) {

        final File cacheDir =
                new File(
                        appContext.getCacheDir(),
                        "streamix_hero_trailer_files"
                );

        if (!cacheDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cacheDir.mkdirs();
        }

        final File cached =
                new File(
                        cacheDir,
                        sha256(heroKey) + ".mp4"
                );

        if (cached.isFile() && cached.length() > 256 * 1024L) {
            //noinspection ResultOfMethodCallIgnored
            cached.setLastModified(System.currentTimeMillis());

            preparePlayerSource(
                    heroKey,
                    Uri.fromFile(cached),
                    MimeTypes.VIDEO_MP4,
                    generation
            );
            return;
        }

        downloadExecutor.execute(
                new Runnable() {
                    @Override
                    public void run() {
                        File prepared = null;
                        boolean fallbackToNetwork = false;

                        try {
                            trimMp4Cache(cacheDir, MP4_FILE_CACHE_LIMIT_BYTES);

                            File temp =
                                    new File(
                                            cacheDir,
                                            sha256(heroKey) + ".download"
                                    );

                            if (temp.exists()) {
                                //noinspection ResultOfMethodCallIgnored
                                temp.delete();
                            }

                            HttpURLConnection connection = null;

                            try {
                                connection =
                                        (HttpURLConnection)
                                                new URL(url).openConnection();

                                connection.setConnectTimeout(12000);
                                connection.setReadTimeout(30000);
                                connection.setInstanceFollowRedirects(true);
                                connection.setRequestProperty(
                                        "User-Agent",
                                        "Streamix-Hero/1.0"
                                );
                                connection.setRequestProperty(
                                        "Accept",
                                        "video/mp4,video/*;q=0.9,*/*;q=0.5"
                                );

                                int code = connection.getResponseCode();

                                if (code < 200 || code >= 300) {
                                    throw new Exception("HTTP " + code);
                                }

                                long declaredLength = -1L;

                                try {
                                    String contentLengthHeader =
                                            connection.getHeaderField("Content-Length");

                                    if (contentLengthHeader != null) {
                                        declaredLength =
                                                Long.parseLong(
                                                        contentLengthHeader.trim()
                                                );
                                    }
                                } catch (Throwable ignored) {
                                    declaredLength = -1L;
                                }

                                if (
                                        declaredLength > 0
                                                && declaredLength > MAX_SINGLE_MP4_CACHE_BYTES
                                ) {
                                    fallbackToNetwork = true;
                                } else {
                                    InputStream raw =
                                            connection.getInputStream();

                                    BufferedInputStream input =
                                            new BufferedInputStream(raw, 64 * 1024);

                                    BufferedOutputStream output =
                                            new BufferedOutputStream(
                                                    new FileOutputStream(temp),
                                                    64 * 1024
                                            );

                                    byte[] buffer = new byte[64 * 1024];
                                    long total = 0L;
                                    int read;

                                    try {
                                        while ((read = input.read(buffer)) >= 0) {
                                            if (
                                                    released
                                                            || generation != mediaGeneration
                                                            || !matches(heroKey)
                                            ) {
                                                throw new CancelledDownloadException();
                                            }

                                            total += read;

                                            if (total > MAX_SINGLE_MP4_CACHE_BYTES) {
                                                fallbackToNetwork = true;
                                                break;
                                            }

                                            output.write(buffer, 0, read);
                                        }
                                    } finally {
                                        try { output.flush(); } catch (Throwable ignored) {}
                                        try { output.close(); } catch (Throwable ignored) {}
                                        try { input.close(); } catch (Throwable ignored) {}
                                    }

                                    if (!fallbackToNetwork && temp.length() > 256 * 1024L) {
                                        if (cached.exists()) {
                                            //noinspection ResultOfMethodCallIgnored
                                            cached.delete();
                                        }

                                        if (!temp.renameTo(cached)) {
                                            copyFile(temp, cached);
                                            //noinspection ResultOfMethodCallIgnored
                                            temp.delete();
                                        }

                                        //noinspection ResultOfMethodCallIgnored
                                        cached.setLastModified(System.currentTimeMillis());
                                        prepared = cached;
                                    } else {
                                        //noinspection ResultOfMethodCallIgnored
                                        temp.delete();
                                    }
                                }
                            } finally {
                                if (connection != null) {
                                    connection.disconnect();
                                }
                            }
                        } catch (CancelledDownloadException ignored) {
                            return;
                        } catch (Throwable error) {
                            Log.d(TAG, "MP4 background cache fallback: " + error.getMessage());
                            fallbackToNetwork = true;
                        }

                        final File finalPrepared = prepared;
                        final boolean useNetwork = fallbackToNetwork || prepared == null;

                        main.post(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        if (
                                                released
                                                        || generation != mediaGeneration
                                                        || !matches(heroKey)
                                        ) {
                                            return;
                                        }

                                        if (!useNetwork && finalPrepared != null) {
                                            preparePlayerSource(
                                                    heroKey,
                                                    Uri.fromFile(finalPrepared),
                                                    MimeTypes.VIDEO_MP4,
                                                    generation
                                            );
                                        } else {
                                            // Still no spinner: stream stays alpha=0 until first frame.
                                            preparePlayerSource(
                                                    heroKey,
                                                    Uri.parse(url),
                                                    MimeTypes.VIDEO_MP4,
                                                    generation
                                            );
                                        }
                                    }
                                }
                        );
                    }
                }
        );
    }

    private void preparePlayerSource(
            final String heroKey,
            Uri uri,
            String mimeType,
            final int generation) {

        if (
                released
                        || generation != mediaGeneration
                        || !matches(heroKey)
        ) {
            return;
        }

        ensurePlayer();

        if (player == null) {
            return;
        }

        firstFrameReady = false;
        bufferingFallbackVisible = false;
        showBannerImmediately();

        MediaItem.Builder itemBuilder =
                new MediaItem.Builder()
                        .setUri(uri);

        if (!TextUtils.isEmpty(mimeType)) {
            itemBuilder.setMimeType(mimeType);
        }

        try {
            player.stop();
            player.clearMediaItems();
            player.setMediaItem(itemBuilder.build());
            player.setRepeatMode(Player.REPEAT_MODE_ONE);
            player.setVolume(0f);
            player.prepare();

            // Needed to render the first frame. PlayerView is alpha=0 until the
            // listener confirms a frame, so users never see preparation/buffering.
            player.play();
        } catch (Throwable error) {
            Log.w(TAG, "Unable to prepare hero trailer", error);
            firstFrameReady = false;
            showBannerImmediately();
        }
    }

    private void ensurePlayer() {
        if (player != null || released || lifecyclePaused) {
            return;
        }

        try {
            DefaultDataSource.Factory upstream =
                    new DefaultDataSource.Factory(appContext);

            CacheDataSource.Factory cacheFactory =
                    new CacheDataSource.Factory()
                            .setCache(getSharedHlsCache(appContext))
                            .setUpstreamDataSourceFactory(upstream)
                            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);

            DefaultMediaSourceFactory mediaSourceFactory =
                    new DefaultMediaSourceFactory(cacheFactory);

            DefaultLoadControl loadControl =
                    new DefaultLoadControl.Builder()
                            .setBufferDurationsMs(
                                    15000,
                                    120000,
                                    1200,
                                    2200
                            )
                            .build();

            /*
             * STREAMIX TV-SAFE MEDIA3 PATH
             *
             * This mirrors the compatibility strategy already proven by the
             * shared Streamix PlayerActivity:
             *
             * - Android TV gets the manual MediaCodec selector that avoids
             *   Media3 MediaCodecUtil calls into broken vendor framework APIs
             *   such as MediaCodecInfo.isAlias().
             * - Android TV disables Surface.setFrameRate calls.
             * - Phones keep the normal Media3 codec/frame-rate path.
             */
            DefaultRenderersFactory renderersFactory =
                    new DefaultRenderersFactory(appContext)
                            .setEnableDecoderFallback(true);

            if (tvMode) {

                renderersFactory.setMediaCodecSelector(
                        createTvSafeMediaCodecSelector()
                );
            }


            ExoPlayer.Builder builder =
                    new ExoPlayer.Builder(
                            appContext,
                            renderersFactory
                    )
                            .setMediaSourceFactory(mediaSourceFactory)
                            .setLoadControl(loadControl);


            if (tvMode) {

                builder.setVideoChangeFrameRateStrategy(
                        C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
                );
            }


            player =
                    builder.build();

            player.setVolume(0f);
            player.setRepeatMode(Player.REPEAT_MODE_ONE);

            Log.i(
                    TAG,
                    tvMode
                            ?
                    "Hero Media3 TV-safe codec selector + frame-rate protection enabled"
                            :
                    "Hero Media3 standard mobile renderer path enabled"
            );

            player.addListener(
                    new Player.Listener() {
                        @Override
                        public void onRenderedFirstFrame() {
                            if (released) {
                                return;
                            }

                            firstFrameReady = true;
                            bufferingFallbackVisible = false;
                            main.removeCallbacks(bufferingArtworkFallback);

                            if (lifecyclePaused || userActive) {
                                try {
                                    player.pause();
                                } catch (Throwable ignored) {
                                }
                                return;
                            }

                            showVideoIfReady();
                        }

                        @Override
                        public void onPlaybackStateChanged(int playbackState) {
                            if (released) {
                                return;
                            }

                            main.removeCallbacks(bufferingArtworkFallback);

                            if (
                                    playbackState == Player.STATE_BUFFERING
                                            && firstFrameReady
                                            && videoVisible
                            ) {
                                main.postDelayed(
                                        bufferingArtworkFallback,
                                        850L
                                );
                            } else if (
                                    playbackState == Player.STATE_READY
                                            && firstFrameReady
                            ) {
                                if (
                                        bufferingFallbackVisible
                                                && !userActive
                                                && !lifecyclePaused
                                ) {
                                    bufferingFallbackVisible = false;
                                    showVideoIfReady();
                                }
                            }
                        }

                        @Override
                        public void onPlayerError(PlaybackException error) {
                            firstFrameReady = false;
                            bufferingFallbackVisible = false;
                            main.removeCallbacks(bufferingArtworkFallback);
                            showBannerImmediately();
                        }
                    }
            );

            playerView.setPlayer(player);
        } catch (Throwable error) {
            Log.w(TAG, "Unable to create hero player", error);
            player = null;
            showBannerImmediately();
        }
    }

    private void showVideoIfReady() {
        if (
                released
                        || lifecyclePaused
                        || userActive
                        || !firstFrameReady
                        || player == null
        ) {
            return;
        }

        playerView.animate().cancel();
        bannerView.animate().cancel();

        playerView.setVisibility(View.VISIBLE);

        bannerView.animate()
                .alpha(0f)
                .setDuration(FADE_IN_MS)
                .start();

        playerView.animate()
                .alpha(1f)
                .setDuration(FADE_IN_MS)
                .start();

        videoVisible = true;
    }

    private void fadeToBanner(boolean animated) {
        playerView.animate().cancel();
        bannerView.animate().cancel();

        if (!animated) {
            playerView.setAlpha(0f);
            bannerView.setAlpha(1f);
            videoVisible = false;
            return;
        }

        playerView.animate()
                .alpha(0f)
                .setDuration(FADE_OUT_MS)
                .start();

        bannerView.animate()
                .alpha(1f)
                .setDuration(FADE_OUT_MS)
                .start();

        videoVisible = false;
    }

    private void showBannerImmediately() {
        playerView.animate().cancel();
        bannerView.animate().cancel();
        playerView.setAlpha(0f);
        playerView.setVisibility(View.VISIBLE);
        bannerView.setAlpha(1f);
        videoVisible = false;
    }

    private void stopCurrentMedia() {
        main.removeCallbacks(bufferingArtworkFallback);

        if (player != null) {
            try {
                player.pause();
                player.stop();
                player.clearMediaItems();
            } catch (Throwable ignored) {
            }
        }
    }

    private boolean matches(String heroKey) {
        return safe(heroKey).equals(currentHeroKey);
    }

    private static String normalizeType(
            String type,
            String mime,
            String url) {

        String normalized = safe(type).toLowerCase(Locale.US);
        String normalizedMime = safe(mime).toLowerCase(Locale.US);
        String normalizedUrl = safe(url).toLowerCase(Locale.US);

        if ("mp4".equals(normalized) || normalizedMime.contains("mp4")) {
            return "mp4";
        }

        if (
                "hls".equals(normalized)
                        || normalizedMime.contains("mpegurl")
                        || normalizedUrl.contains(".m3u8")
        ) {
            return "hls";
        }

        return normalized;
    }


    // ============================================================
    // ANDROID TV MEDIA3 COMPATIBILITY
    // ============================================================

    /**
     * Same decoder enumeration strategy used by Streamix PlayerActivity.
     *
     * Some vendor Android TV ROMs report an API level where
     * MediaCodecInfo.isAlias() should exist, while their actual framework
     * omits the method. Media3's default MediaCodecUtil then throws a
     * NoSuchMethodError before decoder selection finishes.
     *
     * This selector enumerates the platform codec list directly using older,
     * widely available APIs and constructs Media3 codec descriptors manually.
     */
    private MediaCodecSelector createTvSafeMediaCodecSelector() {

        return new MediaCodecSelector() {
            @Override
            public java.util.List<
                    androidx.media3.exoplayer.mediacodec.MediaCodecInfo>
            getDecoderInfos(
                    String requestedMimeType,
                    boolean requiresSecureDecoder,
                    boolean requiresTunnelingDecoder) {

                ArrayList<
                        androidx.media3.exoplayer.mediacodec.MediaCodecInfo>
                        result =
                        new ArrayList<
                                androidx.media3.exoplayer.mediacodec.MediaCodecInfo>();


                if (
                        requestedMimeType == null
                                ||
                        requestedMimeType.isEmpty()
                ) {

                    return result;
                }


                android.media.MediaCodecInfo[] codecInfos;


                try {

                    codecInfos =
                            new android.media.MediaCodecList(
                                    android.media.MediaCodecList.ALL_CODECS
                            )
                                    .getCodecInfos();

                } catch (Throwable error) {

                    Log.e(
                            TAG,
                            "Unable to query TV MediaCodec list",
                            error
                    );

                    return result;
                }


                for (
                        android.media.MediaCodecInfo platformCodec :
                        codecInfos
                ) {

                    if (platformCodec == null) {
                        continue;
                    }


                    try {

                        if (platformCodec.isEncoder()) {
                            continue;
                        }


                        String codecName =
                                platformCodec.getName();


                        if (
                                !requiresSecureDecoder
                                        &&
                                codecName != null
                                        &&
                                codecName.toLowerCase(
                                        Locale.US
                                )
                                        .endsWith(
                                                ".secure"
                                        )
                        ) {

                            continue;
                        }


                        String[] supportedTypes =
                                platformCodec.getSupportedTypes();


                        if (supportedTypes == null) {
                            continue;
                        }


                        for (
                                String codecMimeType :
                                supportedTypes
                        ) {

                            if (
                                    codecMimeType == null
                                            ||
                                    !codecMimeType.equalsIgnoreCase(
                                            requestedMimeType
                                    )
                            ) {

                                continue;
                            }


                            android.media.MediaCodecInfo.CodecCapabilities
                                    capabilities;


                            try {

                                capabilities =
                                        platformCodec
                                                .getCapabilitiesForType(
                                                        codecMimeType
                                                );

                            } catch (Throwable ignored) {

                                continue;
                            }


                            boolean secureSupported =
                                    supportsFeatureSafely(
                                            capabilities,
                                            android.media.MediaCodecInfo
                                                    .CodecCapabilities
                                                    .FEATURE_SecurePlayback
                                    );


                            if (
                                    requiresSecureDecoder
                                            &&
                                    !secureSupported
                            ) {

                                continue;
                            }


                            boolean tunnelingSupported =
                                    supportsFeatureSafely(
                                            capabilities,
                                            android.media.MediaCodecInfo
                                                    .CodecCapabilities
                                                    .FEATURE_TunneledPlayback
                                    );


                            if (
                                    requiresTunnelingDecoder
                                            &&
                                    !tunnelingSupported
                            ) {

                                continue;
                            }


                            boolean softwareOnly =
                                    looksLikeSoftwareCodec(
                                            codecName
                                    );


                            androidx.media3.exoplayer.mediacodec.MediaCodecInfo
                                    info =
                                    androidx.media3.exoplayer.mediacodec
                                            .MediaCodecInfo
                                            .newInstance(
                                                    codecName,
                                                    requestedMimeType,
                                                    codecMimeType,
                                                    capabilities,
                                                    !softwareOnly,
                                                    softwareOnly,
                                                    looksLikeVendorCodec(
                                                            codecName
                                                    ),
                                                    false,
                                                    requiresSecureDecoder
                                            );


                            result.add(
                                    info
                            );

                            break;
                        }


                    } catch (Throwable codecError) {

                        Log.w(
                                TAG,
                                "Ignoring broken TV codec while preparing hero trailer",
                                codecError
                        );
                    }
                }


                return Collections.unmodifiableList(
                        result
                );
            }
        };
    }


    private boolean supportsFeatureSafely(
            android.media.MediaCodecInfo.CodecCapabilities capabilities,
            String feature) {

        if (
                capabilities == null
                        ||
                feature == null
        ) {

            return false;
        }


        try {

            return capabilities
                    .isFeatureSupported(
                            feature
                    );

        } catch (Throwable ignored) {

            return false;
        }
    }


    private boolean looksLikeSoftwareCodec(
            String codecName) {

        if (codecName == null) {
            return false;
        }


        String name =
                codecName.toLowerCase(
                        Locale.US
                );


        return name.startsWith("omx.google.")
                ||
        name.startsWith("c2.android.")
                ||
        name.startsWith("c2.google.")
                ||
        name.startsWith("omx.ffmpeg.")
                ||
        name.startsWith("omx.pv.")
                ||
        (
                name.startsWith("omx.sec.")
                        &&
                name.contains(".sw.")
        );
    }


    private boolean looksLikeVendorCodec(
            String codecName) {

        if (codecName == null) {
            return true;
        }


        String name =
                codecName.toLowerCase(
                        Locale.US
                );


        return !(
                name.startsWith("omx.google.")
                        ||
                name.startsWith("c2.android.")
                        ||
                name.startsWith("c2.google.")
        );
    }


    private static synchronized SimpleCache getSharedHlsCache(Context context) {
        if (sharedHlsCache != null) {
            return sharedHlsCache;
        }

        File directory =
                new File(
                        context.getCacheDir(),
                        "streamix_hero_hls_cache"
                );

        if (!directory.exists()) {
            //noinspection ResultOfMethodCallIgnored
            directory.mkdirs();
        }

        sharedHlsDatabase =
                new StandaloneDatabaseProvider(context);

        sharedHlsCache =
                new SimpleCache(
                        directory,
                        new LeastRecentlyUsedCacheEvictor(HLS_CACHE_LIMIT_BYTES),
                        sharedHlsDatabase
                );

        return sharedHlsCache;
    }

    private static void trimMp4Cache(
            File directory,
            long maxBytes) {

        File[] raw = directory.listFiles();
        if (raw == null || raw.length == 0) {
            return;
        }

        ArrayList<File> files = new ArrayList<File>();
        long total = 0L;

        for (File file : raw) {
            if (file != null && file.isFile() && file.getName().endsWith(".mp4")) {
                files.add(file);
                total += Math.max(0L, file.length());
            }
        }

        if (total <= maxBytes) {
            return;
        }

        Collections.sort(
                files,
                new Comparator<File>() {
                    @Override
                    public int compare(File left, File right) {
                        long leftTime = left.lastModified();
                        long rightTime = right.lastModified();

                        if (leftTime < rightTime) {
                            return -1;
                        }

                        if (leftTime > rightTime) {
                            return 1;
                        }

                        return 0;
                    }
                }
        );

        for (File file : files) {
            if (total <= maxBytes) {
                break;
            }

            long length = Math.max(0L, file.length());
            if (file.delete()) {
                total -= length;
            }
        }
    }

    private static void copyFile(File source, File destination) throws Exception {
        BufferedInputStream input =
                new BufferedInputStream(new java.io.FileInputStream(source));

        BufferedOutputStream output =
                new BufferedOutputStream(new FileOutputStream(destination));

        byte[] buffer = new byte[64 * 1024];
        int read;

        try {
            while ((read = input.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
            }
            output.flush();
        } finally {
            try { input.close(); } catch (Throwable ignored) {}
            try { output.close(); } catch (Throwable ignored) {}
        }
    }

    private static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] data = digest.digest(safe(input).getBytes("UTF-8"));
            StringBuilder out = new StringBuilder();
            for (byte b : data) {
                out.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            return out.toString();
        } catch (Throwable ignored) {
            return Integer.toHexString(safe(input).hashCode());
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class CancelledDownloadException extends Exception {
    }
}
