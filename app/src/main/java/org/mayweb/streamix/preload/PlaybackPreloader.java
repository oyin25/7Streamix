package org.mayweb.streamix.preload;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.mayweb.streamix.StreamixNetworkQuality;
import org.mayweb.streamix.addon.StreamResolver;
import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.torrent.LocalTorrentPlaybackResolver;
import org.mayweb.streamix.torrent.RecentTorrentStore;
import org.mayweb.streamix.torrent.TorrServerFileResolver;
import org.mayweb.streamix.settings.StreamixSettings;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Shared speculative playback preparation for Details, Home/hero,
 * Continue Watching and PlayerActivity.
 *
 * Stage: progressive add-on discovery.
 * - Providers publish sources as each add-on completes.
 * - First useful ranked source starts preparation immediately.
 * - While the user has NOT committed to Play, a later higher-ranked source may
 *   replace the speculative preparation.
 * - As soon as Play/manual selection/claim locks the choice, automatic upgrades
 *   stop. Failover is still allowed when the locked source itself fails.
 */
public final class PlaybackPreloader {

    public static final long DEFAULT_RELEASE_GRACE_MS = 20000L;

    private static final int MAX_AUTOMATIC_SOURCE_ATTEMPTS = 4;

    private static final Object LOCK = new Object();

    private static String currentKey = "";
    private static int generation = 0;
    private static int preparationGeneration = 0;

    private static boolean claimed = false;
    private static boolean resolving = false;
    private static boolean sourceSearchComplete = false;
    private static boolean selectionLocked = false;
    private static boolean preparationRunning = false;
    private static boolean preparationIsUpgrade = false;

    private static int automaticAttemptCount = 0;

    private static StreamResolver.ResolveRequest sourceRequest;
    private static LocalTorrentPlaybackResolver.Task playbackResolveTask;

    private static LocalTorrentPlaybackResolver.PlaybackResult preparedResult;
    private static StreamResolver.ResolveResult sourceResult;
    private static StreamSource activePreparingSource;

    private static final LinkedHashSet<String> failedAutomaticSourceKeys =
            new LinkedHashSet<String>();

    private static Context currentAppContext;
    private static String currentTitle = "";
    private static String currentPosterUrl = "";
    private static String currentMediaType = "";
    private static String currentVideoId = "";
    private static int currentSeason = 0;
    private static int currentEpisode = 0;

    private static final Handler MAIN_HANDLER =
            new Handler(Looper.getMainLooper());

    private PlaybackPreloader() {
    }

    public interface Callback {
        void onState(State state);
    }

    public static final class State {

        public static final String STATUS_IDLE = "idle";
        public static final String STATUS_SEARCHING = "searching";
        public static final String STATUS_PREPARING = "preparing";
        public static final String STATUS_READY = "ready";
        public static final String STATUS_NO_ADDONS = "no_addons";
        public static final String STATUS_NO_SOURCES = "no_sources";
        /** Providers could not be reached (offline, timeout, server error). Not the same as "no sources". */
        public static final String STATUS_CONNECTION_ERROR = "connection_error";
        public static final String STATUS_ERROR = "error";

        private final String mediaKey;
        private final String status;
        private final String message;
        private final int sourceCount;
        private final StreamSource recommendedSource;
        private final LocalTorrentPlaybackResolver.PlaybackResult playbackResult;

        private State(
                String mediaKey,
                String status,
                String message,
                int sourceCount,
                StreamSource recommendedSource,
                LocalTorrentPlaybackResolver.PlaybackResult playbackResult) {

            this.mediaKey = safe(mediaKey);
            this.status = safe(status);
            this.message = safe(message);
            this.sourceCount = Math.max(0, sourceCount);
            this.recommendedSource = recommendedSource;
            this.playbackResult = playbackResult;
        }

        public String getMediaKey() {
            return mediaKey;
        }

        public String getStatus() {
            return status;
        }

        public String getMessage() {
            return message;
        }

        public int getSourceCount() {
            return sourceCount;
        }

        public StreamSource getRecommendedSource() {
            return recommendedSource;
        }

        public LocalTorrentPlaybackResolver.PlaybackResult getPlaybackResult() {
            return playbackResult;
        }

        public boolean isReady() {
            return STATUS_READY.equals(status) && playbackResult != null;
        }
    }

    // ================================================================
    // PREPARE
    // ================================================================

    public static String prepare(
            Context context,
            String mediaType,
            String videoId,
            String title,
            int season,
            int episode,
            Callback callback) {

        return prepare(
                context,
                mediaType,
                videoId,
                title,
                season,
                episode,
                "",
                callback
        );
    }

    /**
     * Poster-aware progressive preparation.
     */
    public static String prepare(
            Context context,
            String mediaType,
            String videoId,
            String title,
            int season,
            int episode,
            String posterUrl,
            final Callback callback) {

        if (context == null) {
            return "";
        }

        final Context appContext = context.getApplicationContext();
        final String key = buildKey(mediaType, videoId, season, episode);

        if (key.isEmpty()) {
            notifyCallback(
                    callback,
                    new State(
                            "",
                            State.STATUS_ERROR,
                            "Missing IMDb/video ID.",
                            0,
                            null,
                            null
                    )
            );
            return "";
        }

        final int myGeneration;

        synchronized (LOCK) {
            if (key.equals(currentKey) && preparedResult != null) {
                notifyCallback(callback, createReadyStateLocked());
                return key;
            }

            if (
                    key.equals(currentKey)
                            && (sourceRequest != null || preparationRunning)
            ) {
                notifyCallback(callback, snapshotLocked());
                return key;
            }

            releaseCurrentLocked(true);

            currentKey = key;
            currentAppContext = appContext;
            currentTitle = safe(title);
            currentPosterUrl = safe(posterUrl);
            currentMediaType = normalizeMediaType(mediaType);
            currentVideoId = safe(videoId);
            currentSeason = Math.max(0, season);
            currentEpisode = Math.max(0, episode);

            RecentTorrentStore.maintenance(appContext);

            claimed = false;
            resolving = true;
            sourceSearchComplete = false;
            selectionLocked = false;
            preparationRunning = false;
            preparationIsUpgrade = false;
            activePreparingSource = null;
            automaticAttemptCount = 0;
            failedAutomaticSourceKeys.clear();

            generation++;
            myGeneration = generation;
        }

        notifyCallback(
                callback,
                new State(
                        key,
                        State.STATUS_SEARCHING,
                        "Finding sources...",
                        0,
                        null,
                        null
                )
        );

        StreamResolver.ResolveRequest request =
                StreamResolver.resolveProgressive(
                        appContext,
                        normalizeMediaType(mediaType),
                        videoId,
                        new StreamResolver.ProgressiveCallback() {
                            @Override
                            public void onUpdate(
                                    StreamResolver.ResolveResult result,
                                    boolean complete) {

                                handleProgressiveSourceUpdate(
                                        appContext,
                                        key,
                                        myGeneration,
                                        result,
                                        complete,
                                        callback
                                );
                            }
                        }
                );

        synchronized (LOCK) {
            if (
                    myGeneration == generation
                            && key.equals(currentKey)
                            && !sourceSearchComplete
            ) {
                sourceRequest = request;
            } else if (request != null) {
                request.cancel();
            }
        }

        return key;
    }

    private static void handleProgressiveSourceUpdate(
            Context appContext,
            String key,
            int expectedGeneration,
            StreamResolver.ResolveResult result,
            boolean complete,
            Callback callback) {

        boolean noAddons = false;
        boolean noSourcesFinal = false;
        boolean connectionProblem = false;
        String noSourcesMessage = "";

        synchronized (LOCK) {
            if (
                    expectedGeneration != generation
                            || !key.equals(currentKey)
            ) {
                return;
            }

            sourceResult = result;
            sourceSearchComplete = complete;

            if (complete) {
                sourceRequest = null;
            }

            if (result == null || !result.hasInstalledProviders()) {
                if (complete) {
                    resolving = false;
                    if (!StreamixNetworkQuality.isOnline(appContext)) {
                        // Offline: the private server could not be asked either.
                        connectionProblem = true;
                        noSourcesMessage = "No internet connection. Connect and retry.";
                    } else {
                        noAddons = true;
                    }
                }
            } else if (!result.hasSources() && complete) {
                resolving = false;

                if (!StreamixNetworkQuality.isOnline(appContext)) {
                    connectionProblem = true;
                    noSourcesMessage = "No internet connection. Connect and retry.";
                } else if (result.getFailedProviders() > 0) {
                    /*
                     * At least one provider did not answer (timeout, 5xx,
                     * dropped connection). Empty results are then incomplete,
                     * not proof that the title has no sources.
                     */
                    connectionProblem = true;
                    noSourcesMessage = "Couldn't reach "
                            + result.getFailedProviders() + " of "
                            + Math.max(result.getQueriedProviders(), result.getFailedProviders())
                            + " providers. Check your connection and retry.";
                } else {
                    noSourcesFinal = true;
                    noSourcesMessage = "No sources were found for this title.";
                }
            }
        }

        if (connectionProblem) {
            notifyCallback(
                    callback,
                    new State(
                            key,
                            State.STATUS_CONNECTION_ERROR,
                            noSourcesMessage,
                            0,
                            null,
                            null
                    )
            );
            return;
        }

        if (noAddons) {
            notifyCallback(
                    callback,
                    new State(
                            key,
                            State.STATUS_NO_ADDONS,
                            "No streaming add-ons installed.",
                            0,
                            null,
                            null
                    )
            );
            return;
        }

        if (noSourcesFinal) {
            notifyCallback(
                    callback,
                    new State(
                            key,
                            State.STATUS_NO_SOURCES,
                            noSourcesMessage,
                            0,
                            null,
                            null
                    )
            );
            return;
        }

        if (result == null || !result.hasSources()) {
            return;
        }

        considerBestProgressiveCandidate(
                appContext,
                key,
                expectedGeneration,
                callback
        );
    }

    private static void considerBestProgressiveCandidate(
            Context appContext,
            String key,
            int expectedGeneration,
            Callback callback) {

        StreamSource candidateToStart = null;
        State stateToPublish = null;

        synchronized (LOCK) {
            if (
                    expectedGeneration != generation
                            || !key.equals(currentKey)
                            || sourceResult == null
                            || sourceResult.getSources().isEmpty()
            ) {
                return;
            }

            if (claimed) {
                return;
            }

            StreamSource best = findBestAutomaticCandidateLocked(false);

            if (best == null) {
                if (preparedResult != null) {
                    stateToPublish = createReadyStateLocked();
                } else if (sourceSearchComplete && !preparationRunning) {
                    resolving = false;
                    stateToPublish = new State(
                            currentKey,
                            State.STATUS_ERROR,
                            "The available sources could not be prepared.",
                            sourceResult.getSources().size(),
                            sourceResult.getBestSource(),
                            null
                    );
                }
            } else if (!preparationRunning && preparedResult == null) {
                candidateToStart = best;
            } else {
                StreamSource current = preparedResult != null
                        ? preparedResult.getSource()
                        : activePreparingSource;

                boolean canUpgrade =
                        !selectionLocked
                                && current != null
                                && isStrictlyBetterLocked(best, current);

                if (canUpgrade) {
                    candidateToStart = best;
                } else if (preparedResult != null) {
                    stateToPublish = createReadyStateLocked();
                } else {
                    stateToPublish = new State(
                            currentKey,
                            State.STATUS_PREPARING,
                            "Preparing playback...",
                            sourceResult.getSources().size(),
                            activePreparingSource != null
                                    ? activePreparingSource
                                    : sourceResult.getBestSource(),
                            null
                    );
                }
            }
        }

        if (candidateToStart != null) {
            startAutomaticCandidate(
                    appContext,
                    key,
                    expectedGeneration,
                    candidateToStart,
                    callback
            );
            return;
        }

        if (stateToPublish != null) {
            notifyCallback(callback, stateToPublish);
        }
    }

    private static void startAutomaticCandidate(
            final Context appContext,
            final String key,
            final int expectedGeneration,
            final StreamSource candidate,
            final Callback callback) {

        final int myPreparationGeneration;
        final String title;
        final String mediaType;
        final int season;
        final int episode;
        final String posterUrl;
        final int sourceCount;
        final boolean isUpgrade;

        synchronized (LOCK) {
            if (
                    expectedGeneration != generation
                            || !key.equals(currentKey)
                            || candidate == null
                            || claimed
            ) {
                return;
            }

            String stableKey = safeStableKey(candidate);
            if (
                    !stableKey.isEmpty()
                            && failedAutomaticSourceKeys.contains(stableKey)
            ) {
                return;
            }

            int attemptLimit = automaticAttemptLimitLocked(appContext);

            if (automaticAttemptCount >= attemptLimit) {
                if (preparedResult != null) {
                    notifyCallback(callback, createReadyStateLocked());
                } else if (sourceSearchComplete) {
                    resolving = false;
                    notifyCallback(
                            callback,
                            new State(
                                    key,
                                    State.STATUS_ERROR,
                                    "The available torrent sources are currently too slow to start reliably.",
                                    sourceResult != null ? sourceResult.getSources().size() : 0,
                                    sourceResult != null ? sourceResult.getBestSource() : candidate,
                                    null
                            )
                    );
                }
                return;
            }

            if (playbackResolveTask != null) {
                playbackResolveTask.cancel();
                playbackResolveTask = null;
            }

            preparationGeneration++;
            myPreparationGeneration = preparationGeneration;

            preparationRunning = true;
            preparationIsUpgrade = preparedResult != null;
            isUpgrade = preparationIsUpgrade;
            activePreparingSource = candidate;
            resolving = true;
            automaticAttemptCount++;

            title = currentTitle;
            posterUrl = currentPosterUrl;
            mediaType = currentMediaType;
            season = currentSeason;
            episode = currentEpisode;
            sourceCount = sourceResult != null ? sourceResult.getSources().size() : 1;
        }

        String quality = safe(candidate.getQualityLabel());
        if (quality.isEmpty()) {
            quality = "selected";
        }

        notifyCallback(
                callback,
                new State(
                        key,
                        State.STATUS_PREPARING,
                        isUpgrade
                                ? "A better " + quality + " source was found. Preparing it..."
                                : "Preparing " + quality + " source...",
                        sourceCount,
                        candidate,
                        null
                )
        );

        TorrServerFileResolver.MediaContext mediaContext =
                new TorrServerFileResolver.MediaContext(
                        title,
                        mediaType,
                        season,
                        episode,
                        posterUrl
                );

        LocalTorrentPlaybackResolver.Task task =
                LocalTorrentPlaybackResolver.resolve(
                        appContext,
                        candidate,
                        mediaContext,
                        new LocalTorrentPlaybackResolver.Callback() {
                            @Override
                            public void onSuccess(
                                    LocalTorrentPlaybackResolver.PlaybackResult result) {

                                LocalTorrentPlaybackResolver.PlaybackResult oldPrepared = null;
                                State readyState = null;

                                synchronized (LOCK) {
                                    if (
                                            expectedGeneration != generation
                                                    || myPreparationGeneration != preparationGeneration
                                                    || !key.equals(currentKey)
                                    ) {
                                        LocalTorrentPlaybackResolver.release(result);
                                        return;
                                    }

                                    oldPrepared = preparedResult;
                                    preparedResult = result;
                                    playbackResolveTask = null;
                                    preparationRunning = false;
                                    preparationIsUpgrade = false;
                                    activePreparingSource = null;
                                    resolving = false;

                                    readyState = createReadyStateLocked();
                                }

                                if (
                                        oldPrepared != null
                                                && oldPrepared != result
                                                && !samePreparedSource(oldPrepared, result)
                                ) {
                                    LocalTorrentPlaybackResolver.release(oldPrepared);
                                }

                                notifyCallback(callback, readyState);
                            }

                            @Override
                            public void onError(String error) {
                                handleAutomaticCandidateFailure(
                                        appContext,
                                        key,
                                        expectedGeneration,
                                        myPreparationGeneration,
                                        candidate,
                                        error,
                                        callback
                                );
                            }
                        }
                );

        synchronized (LOCK) {
            if (
                    expectedGeneration == generation
                            && myPreparationGeneration == preparationGeneration
                            && key.equals(currentKey)
                            && preparationRunning
            ) {
                playbackResolveTask = task;
            } else if (task != null) {
                task.cancel();
            }
        }
    }

    private static void handleAutomaticCandidateFailure(
            Context appContext,
            String key,
            int expectedGeneration,
            int expectedPreparationGeneration,
            StreamSource failedSource,
            String error,
            Callback callback) {

        StreamSource nextCandidate = null;
        State fallbackState = null;

        synchronized (LOCK) {
            if (
                    expectedGeneration != generation
                            || expectedPreparationGeneration != preparationGeneration
                            || !key.equals(currentKey)
            ) {
                return;
            }

            playbackResolveTask = null;
            preparationRunning = false;
            preparationIsUpgrade = false;
            activePreparingSource = null;

            String failedKey = safeStableKey(failedSource);
            if (!failedKey.isEmpty()) {
                failedAutomaticSourceKeys.add(failedKey);
            }

            if (preparedResult != null) {
                if (!selectionLocked && !claimed) {
                    nextCandidate = findBestAutomaticCandidateLocked(true);
                }

                if (nextCandidate == null) {
                    resolving = false;
                    fallbackState = createReadyStateLocked();
                }
            } else {
                nextCandidate = findBestAutomaticCandidateLocked(false);

                if (nextCandidate == null) {
                    if (!sourceSearchComplete) {
                        resolving = true;
                        fallbackState = new State(
                                currentKey,
                                State.STATUS_SEARCHING,
                                "Waiting for more sources...",
                                sourceResult != null ? sourceResult.getSources().size() : 0,
                                sourceResult != null ? sourceResult.getBestSource() : null,
                                null
                        );
                    } else {
                        resolving = false;

                        String finalError = safe(error);
                        if (finalError.isEmpty()) {
                            finalError = "The available sources could not be prepared. Please choose another source.";
                        }

                        if (
                                StreamixSettings.ENGINE_PRIVATE.equals(
                                        StreamixSettings.getStreamingEngine(appContext)
                                )
                                        && !finalError.toLowerCase(Locale.US).startsWith("private torrserver")
                        ) {
                            finalError = "Private TorrServer: " + finalError;
                        }

                        fallbackState = new State(
                                currentKey,
                                State.STATUS_ERROR,
                                finalError,
                                sourceResult != null ? sourceResult.getSources().size() : 0,
                                sourceResult != null ? sourceResult.getBestSource() : failedSource,
                                null
                        );
                    }
                }
            }
        }

        if (nextCandidate != null) {
            startAutomaticCandidate(
                    appContext,
                    key,
                    expectedGeneration,
                    nextCandidate,
                    callback
            );
            return;
        }

        if (fallbackState != null) {
            notifyCallback(callback, fallbackState);
        }
    }

    // ================================================================
    // KNOWN SUCCESSFUL SOURCE
    // ================================================================

    public static String prepareKnownSource(
            Context context,
            String mediaType,
            String videoId,
            String title,
            int season,
            int episode,
            final StreamSource source,
            final Callback callback) {

        return prepareKnownSource(
                context,
                mediaType,
                videoId,
                title,
                season,
                episode,
                "",
                source,
                callback
        );
    }

    public static String prepareKnownSource(
            Context context,
            String mediaType,
            String videoId,
            String title,
            int season,
            int episode,
            String posterUrl,
            final StreamSource source,
            final Callback callback) {

        if (context == null || source == null) {
            return "";
        }

        final Context appContext = context.getApplicationContext();
        final String key = buildKey(mediaType, videoId, season, episode);

        if (key.isEmpty()) {
            notifyCallback(
                    callback,
                    new State(
                            "",
                            State.STATUS_ERROR,
                            "Missing IMDb/video ID.",
                            0,
                            source,
                            null
                    )
            );
            return "";
        }

        final int myGeneration;
        final int myPreparationGeneration;

        synchronized (LOCK) {
            if (
                    key.equals(currentKey)
                            && preparedResult != null
                            && preparedResult.getSource() != null
                            && safeStableKey(preparedResult.getSource()).equals(safeStableKey(source))
            ) {
                selectionLocked = true;
                notifyCallback(callback, createReadyStateLocked());
                return key;
            }

            releaseCurrentLocked(true);

            currentKey = key;
            currentAppContext = appContext;
            currentTitle = safe(title);
            currentPosterUrl = safe(posterUrl);
            currentMediaType = normalizeMediaType(mediaType);
            currentVideoId = safe(videoId);
            currentSeason = Math.max(0, season);
            currentEpisode = Math.max(0, episode);

            sourceResult = null;
            claimed = false;
            resolving = true;
            sourceSearchComplete = true;
            selectionLocked = true;
            preparationRunning = true;
            preparationIsUpgrade = false;
            activePreparingSource = source;
            automaticAttemptCount = 0;
            failedAutomaticSourceKeys.clear();

            generation++;
            preparationGeneration++;
            myGeneration = generation;
            myPreparationGeneration = preparationGeneration;
        }

        notifyCallback(
                callback,
                new State(
                        key,
                        State.STATUS_PREPARING,
                        "Reopening recent source...",
                        1,
                        source,
                        null
                )
        );

        TorrServerFileResolver.MediaContext mediaContext =
                new TorrServerFileResolver.MediaContext(
                        title,
                        mediaType,
                        season,
                        episode,
                        posterUrl
                );

        LocalTorrentPlaybackResolver.Task task =
                LocalTorrentPlaybackResolver.resolve(
                        appContext,
                        source,
                        mediaContext,
                        new LocalTorrentPlaybackResolver.Callback() {
                            @Override
                            public void onSuccess(
                                    LocalTorrentPlaybackResolver.PlaybackResult result) {

                                State state;
                                synchronized (LOCK) {
                                    if (
                                            myGeneration != generation
                                                    || myPreparationGeneration != preparationGeneration
                                                    || !key.equals(currentKey)
                                    ) {
                                        LocalTorrentPlaybackResolver.release(result);
                                        return;
                                    }

                                    preparedResult = result;
                                    playbackResolveTask = null;
                                    preparationRunning = false;
                                    activePreparingSource = null;
                                    resolving = false;
                                    state = createReadyStateLocked();
                                }

                                notifyCallback(callback, state);
                            }

                            @Override
                            public void onError(String error) {
                                synchronized (LOCK) {
                                    if (
                                            myGeneration != generation
                                                    || myPreparationGeneration != preparationGeneration
                                                    || !key.equals(currentKey)
                                    ) {
                                        return;
                                    }

                                    playbackResolveTask = null;
                                    preparationRunning = false;
                                    activePreparingSource = null;
                                    resolving = false;
                                }

                                notifyCallback(
                                        callback,
                                        new State(
                                                key,
                                                State.STATUS_ERROR,
                                                error != null && !error.trim().isEmpty()
                                                        ? error
                                                        : "The recent source is no longer available.",
                                                1,
                                                source,
                                                null
                                        )
                                );
                            }
                        }
                );

        synchronized (LOCK) {
            if (
                    myGeneration == generation
                            && myPreparationGeneration == preparationGeneration
                            && key.equals(currentKey)
                            && preparationRunning
            ) {
                playbackResolveTask = task;
            } else if (task != null) {
                task.cancel();
            }
        }

        return key;
    }

    // ================================================================
    // USER COMMIT / CLAIM
    // ================================================================

    /**
     * Called the moment the user commits to Play. It stops speculative
     * replacement by later providers, while allowing the current preparation
     * to finish.
     */
    public static void lockSelection(String mediaKey) {
        LocalTorrentPlaybackResolver.Task taskToCancel = null;

        synchronized (LOCK) {
            if (
                    mediaKey == null
                            || !mediaKey.equals(currentKey)
            ) {
                return;
            }

            selectionLocked = true;

            /*
             * PLAY WAS PRESSED:
             *
             * A progressive provider may have discovered a better source while
             * the previously prepared source is already READY. In that case the
             * newer source is only a speculative upgrade. Do not allow it to
             * replace/drop the stream the player is about to claim.
             *
             * If there is no previously prepared source yet, leave the current
             * first preparation running. The lock only prevents later automatic
             * upgrades; the user should not have to restart preparation.
             */
            if (
                    preparationRunning
                            && preparationIsUpgrade
                            && preparedResult != null
            ) {
                taskToCancel = playbackResolveTask;
                playbackResolveTask = null;

                /*
                 * Invalidate any success/error callback already queued by the
                 * speculative task. A late success will fail the generation
                 * check and release only the unused replacement result.
                 */
                preparationGeneration++;
                preparationRunning = false;
                preparationIsUpgrade = false;
                activePreparingSource = null;
                resolving = false;
            }
        }

        /* Never cancel a resolver while holding the shared preloader lock. */
        if (taskToCancel != null) {
            taskToCancel.cancel();
        }
    }

    public static LocalTorrentPlaybackResolver.PlaybackResult claim(
            String mediaKey) {

        LocalTorrentPlaybackResolver.Task taskToCancel = null;
        LocalTorrentPlaybackResolver.PlaybackResult result;

        synchronized (LOCK) {
            if (
                    mediaKey == null
                            || !mediaKey.equals(currentKey)
            ) {
                return null;
            }

            selectionLocked = true;

            /*
             * Claiming is stronger than merely locking selection. If a better
             * source upgrade is still warming while an older READY source is
             * available, freeze the READY source now. This prevents a late
             * progressive-provider result from replacing and releasing the URL
             * that PlayerActivity just claimed.
             */
            if (
                    preparationRunning
                            && preparationIsUpgrade
                            && preparedResult != null
            ) {
                taskToCancel = playbackResolveTask;
                playbackResolveTask = null;
                preparationGeneration++;
                preparationRunning = false;
                preparationIsUpgrade = false;
                activePreparingSource = null;
                resolving = false;
            }

            if (preparedResult == null) {
                result = null;
            } else {
                claimed = true;
                resolving = false;

                if (
                        currentAppContext != null
                                && preparedResult.isTorrent()
                ) {
                    RecentTorrentStore.recordClaim(
                            currentAppContext,
                            currentKey,
                            currentTitle,
                            currentMediaType,
                            currentVideoId,
                            currentSeason,
                            currentEpisode,
                            preparedResult
                    );
                }

                result = preparedResult;
            }
        }

        if (taskToCancel != null) {
            taskToCancel.cancel();
        }

        return result;
    }

    public static LocalTorrentPlaybackResolver.PlaybackResult peek(
            String mediaKey) {

        synchronized (LOCK) {
            if (
                    mediaKey == null
                            || !mediaKey.equals(currentKey)
            ) {
                return null;
            }

            return preparedResult;
        }
    }

    // ================================================================
    // SOURCE LIST
    // ================================================================

    public static List<StreamSource> getSources(String mediaKey) {
        synchronized (LOCK) {
            if (
                    mediaKey == null
                            || !mediaKey.equals(currentKey)
                            || sourceResult == null
            ) {
                return java.util.Collections.emptyList();
            }

            return new ArrayList<StreamSource>(sourceResult.getSources());
        }
    }

    // ================================================================
    // MANUAL SOURCE SELECTION
    // ================================================================

    public static void selectSource(
            Context context,
            String mediaKey,
            StreamSource source,
            String title,
            String mediaType,
            int season,
            int episode,
            Callback callback) {

        selectSource(
                context,
                mediaKey,
                source,
                title,
                mediaType,
                season,
                episode,
                "",
                callback
        );
    }

    public static void selectSource(
            Context context,
            String mediaKey,
            final StreamSource source,
            String title,
            String mediaType,
            int season,
            int episode,
            String posterUrl,
            final Callback callback) {

        if (
                context == null
                        || source == null
                        || mediaKey == null
                        || mediaKey.trim().isEmpty()
        ) {
            notifyCallback(
                    callback,
                    new State(
                            safe(mediaKey),
                            State.STATUS_ERROR,
                            "Unable to select this playback source.",
                            0,
                            source,
                            null
                    )
            );
            return;
        }

        final Context appContext = context.getApplicationContext();
        final String key = mediaKey.trim();
        final int myGeneration;
        final int myPreparationGeneration;
        LocalTorrentPlaybackResolver.PlaybackResult oldResult;

        synchronized (LOCK) {
            if (!key.equals(currentKey)) {
                notifyCallback(
                        callback,
                        new State(
                                key,
                                State.STATUS_ERROR,
                                "This source list is no longer active.",
                                0,
                                source,
                                null
                        )
                );
                return;
            }

            currentTitle = safe(title);
            if (!safe(posterUrl).isEmpty()) {
                currentPosterUrl = safe(posterUrl);
            }
            currentMediaType = normalizeMediaType(mediaType);
            currentSeason = Math.max(0, season);
            currentEpisode = Math.max(0, episode);

            if (
                    preparedResult != null
                            && preparedResult.getSource() != null
                            && safeStableKey(preparedResult.getSource()).equals(safeStableKey(source))
            ) {
                selectionLocked = true;
                notifyCallback(callback, createReadyStateLocked());
                return;
            }

            selectionLocked = true;

            if (playbackResolveTask != null) {
                playbackResolveTask.cancel();
                playbackResolveTask = null;
            }

            preparationGeneration++;
            myPreparationGeneration = preparationGeneration;

            oldResult = preparedResult;
            preparedResult = null;
            claimed = false;
            resolving = true;
            preparationRunning = true;
            preparationIsUpgrade = false;
            activePreparingSource = source;

            myGeneration = generation;
        }

        if (oldResult != null && oldResult.isTorrent()) {
            LocalTorrentPlaybackResolver.release(oldResult);
        }

        notifyCallback(
                callback,
                new State(
                        key,
                        State.STATUS_PREPARING,
                        "Preparing selected source...",
                        currentSourceCount(),
                        source,
                        null
                )
        );

        TorrServerFileResolver.MediaContext mediaContext =
                new TorrServerFileResolver.MediaContext(
                        title,
                        mediaType,
                        season,
                        episode,
                        posterUrl
                );

        LocalTorrentPlaybackResolver.Task task =
                LocalTorrentPlaybackResolver.resolve(
                        appContext,
                        source,
                        mediaContext,
                        new LocalTorrentPlaybackResolver.Callback() {
                            @Override
                            public void onSuccess(
                                    LocalTorrentPlaybackResolver.PlaybackResult result) {

                                State state;
                                synchronized (LOCK) {
                                    if (
                                            myGeneration != generation
                                                    || myPreparationGeneration != preparationGeneration
                                                    || !key.equals(currentKey)
                                    ) {
                                        LocalTorrentPlaybackResolver.release(result);
                                        return;
                                    }

                                    preparedResult = result;
                                    playbackResolveTask = null;
                                    preparationRunning = false;
                                    activePreparingSource = null;
                                    resolving = false;
                                    state = createReadyStateLocked();
                                }

                                notifyCallback(callback, state);
                            }

                            @Override
                            public void onError(String error) {
                                synchronized (LOCK) {
                                    if (
                                            myGeneration != generation
                                                    || myPreparationGeneration != preparationGeneration
                                                    || !key.equals(currentKey)
                                    ) {
                                        return;
                                    }

                                    playbackResolveTask = null;
                                    preparationRunning = false;
                                    activePreparingSource = null;
                                    resolving = false;
                                }

                                notifyCallback(
                                        callback,
                                        new State(
                                                key,
                                                State.STATUS_ERROR,
                                                safe(error).isEmpty()
                                                        ? "Unable to prepare the selected source."
                                                        : error,
                                                currentSourceCount(),
                                                source,
                                                null
                                        )
                                );
                            }
                        }
                );

        synchronized (LOCK) {
            if (
                    myGeneration == generation
                            && myPreparationGeneration == preparationGeneration
                            && key.equals(currentKey)
                            && preparationRunning
            ) {
                playbackResolveTask = task;
            } else if (task != null) {
                task.cancel();
            }
        }
    }

    public static StreamSource getSelectedSource(String mediaKey) {
        synchronized (LOCK) {
            if (
                    mediaKey == null
                            || !mediaKey.equals(currentKey)
                            || preparedResult == null
            ) {
                return null;
            }

            return preparedResult.getSource();
        }
    }

    // ================================================================
    // RELEASE
    // ================================================================

    public static void release(Context context, String mediaKey) {
        release(context, mediaKey, DEFAULT_RELEASE_GRACE_MS);
    }

    public static void release(
            Context context,
            final String mediaKey,
            long graceMs) {

        if (mediaKey == null) {
            return;
        }

        final int expectedGeneration;

        synchronized (LOCK) {
            if (!mediaKey.equals(currentKey)) {
                return;
            }
            expectedGeneration = generation;
        }

        MAIN_HANDLER.postDelayed(
                new Runnable() {
                    @Override
                    public void run() {
                        synchronized (LOCK) {
                            if (
                                    expectedGeneration != generation
                                            || !mediaKey.equals(currentKey)
                                            || claimed
                            ) {
                                return;
                            }

                            releaseCurrentLocked(true);
                            generation++;
                        }
                    }
                },
                Math.max(0L, graceMs)
        );
    }

    public static void releaseNow(Context context, String mediaKey) {
        synchronized (LOCK) {
            if (
                    mediaKey != null
                            && !mediaKey.equals(currentKey)
            ) {
                return;
            }

            if (claimed) {
                return;
            }

            releaseCurrentLocked(true);
            generation++;
        }
    }

    public static void releaseClaimedPlayback() {
        synchronized (LOCK) {
            releaseCurrentLocked(true);
            generation++;
        }
    }

    // ================================================================
    // SNAPSHOT
    // ================================================================

    public static State snapshot() {
        synchronized (LOCK) {
            return snapshotLocked();
        }
    }

    private static State snapshotLocked() {
        if (preparedResult != null) {
            return createReadyStateLocked();
        }

        if (preparationRunning) {
            return new State(
                    currentKey,
                    State.STATUS_PREPARING,
                    "Preparing playback...",
                    currentSourceCountLocked(),
                    activePreparingSource != null
                            ? activePreparingSource
                            : sourceResult != null
                            ? sourceResult.getBestSource()
                            : null,
                    null
            );
        }

        if (sourceRequest != null || resolving) {
            return new State(
                    currentKey,
                    State.STATUS_SEARCHING,
                    "Finding sources...",
                    currentSourceCountLocked(),
                    sourceResult != null ? sourceResult.getBestSource() : null,
                    null
            );
        }

        return new State(
                currentKey,
                State.STATUS_IDLE,
                "",
                currentSourceCountLocked(),
                sourceResult != null ? sourceResult.getBestSource() : null,
                null
        );
    }

    private static State createReadyStateLocked() {
        StreamSource recommended =
                preparedResult != null
                        ? preparedResult.getSource()
                        : sourceResult != null
                        ? sourceResult.getBestSource()
                        : null;

        int sourceCount =
                sourceResult != null
                        ? sourceResult.getSources().size()
                        : preparedResult != null
                        ? 1
                        : 0;

        return new State(
                currentKey,
                State.STATUS_READY,
                "Ready to play",
                sourceCount,
                recommended,
                preparedResult
        );
    }

    // ================================================================
    // INTERNAL HELPERS
    // ================================================================

    private static StreamSource findBestAutomaticCandidateLocked(
            boolean requireBetterThanPrepared) {

        if (sourceResult == null || sourceResult.getSources().isEmpty()) {
            return null;
        }

        List<StreamSource> candidates = sourceResult.getSources();
        int preparedIndex = -1;
        String preparedKey = "";

        if (
                requireBetterThanPrepared
                        && preparedResult != null
                        && preparedResult.getSource() != null
        ) {
            preparedKey = safeStableKey(preparedResult.getSource());
            preparedIndex = indexOfSourceLocked(preparedResult.getSource());
        }

        for (int i = 0; i < candidates.size(); i++) {
            StreamSource candidate = candidates.get(i);
            if (candidate == null || !candidate.isPlayable()) {
                continue;
            }

            String key = safeStableKey(candidate);
            if (!key.isEmpty() && failedAutomaticSourceKeys.contains(key)) {
                continue;
            }

            if (
                    !preparedKey.isEmpty()
                            && preparedKey.equals(key)
            ) {
                continue;
            }

            if (requireBetterThanPrepared) {
                if (preparedIndex >= 0 && i >= preparedIndex) {
                    continue;
                }
            }

            return candidate;
        }

        return null;
    }

    private static boolean isStrictlyBetterLocked(
            StreamSource candidate,
            StreamSource current) {

        if (candidate == null || current == null) {
            return false;
        }

        String candidateKey = safeStableKey(candidate);
        String currentKeyValue = safeStableKey(current);

        if (
                !candidateKey.isEmpty()
                        && candidateKey.equals(currentKeyValue)
        ) {
            return false;
        }

        int candidateIndex = indexOfSourceLocked(candidate);
        int currentIndex = indexOfSourceLocked(current);

        if (candidateIndex < 0) {
            return false;
        }

        if (currentIndex < 0) {
            return true;
        }

        return candidateIndex < currentIndex;
    }

    private static int indexOfSourceLocked(StreamSource source) {
        if (source == null || sourceResult == null) {
            return -1;
        }

        String key = safeStableKey(source);
        List<StreamSource> list = sourceResult.getSources();

        for (int i = 0; i < list.size(); i++) {
            StreamSource item = list.get(i);
            if (item == null) {
                continue;
            }

            if (
                    !key.isEmpty()
                            && key.equals(safeStableKey(item))
            ) {
                return i;
            }
        }

        return -1;
    }

    private static int automaticAttemptLimitLocked(Context context) {
        int configured = StreamixSettings.isAutoSourceFallback(context)
                ? MAX_AUTOMATIC_SOURCE_ATTEMPTS
                : 1;

        return Math.max(1, configured);
    }

    private static int currentSourceCount() {
        synchronized (LOCK) {
            return currentSourceCountLocked();
        }
    }

    private static int currentSourceCountLocked() {
        return sourceResult != null
                ? sourceResult.getSources().size()
                : preparedResult != null
                ? 1
                : activePreparingSource != null
                ? 1
                : 0;
    }

    private static boolean samePreparedSource(
            LocalTorrentPlaybackResolver.PlaybackResult a,
            LocalTorrentPlaybackResolver.PlaybackResult b) {

        if (a == null || b == null || a.getSource() == null || b.getSource() == null) {
            return false;
        }

        String aKey = safeStableKey(a.getSource());
        String bKey = safeStableKey(b.getSource());

        return !aKey.isEmpty() && aKey.equals(bKey);
    }

    private static String safeStableKey(StreamSource source) {
        if (source == null) {
            return "";
        }

        String key = source.getStableKey();
        return key != null ? key.trim() : "";
    }

    private static void releaseCurrentLocked(boolean dropTorrent) {
        if (sourceRequest != null) {
            sourceRequest.cancel();
            sourceRequest = null;
        }

        if (playbackResolveTask != null) {
            playbackResolveTask.cancel();
            playbackResolveTask = null;
        }

        LocalTorrentPlaybackResolver.PlaybackResult oldResult = preparedResult;
        Context oldContext = currentAppContext;
        boolean wasClaimed = claimed;

        preparedResult = null;
        sourceResult = null;
        activePreparingSource = null;

        resolving = false;
        sourceSearchComplete = false;
        selectionLocked = false;
        preparationRunning = false;
        preparationIsUpgrade = false;
        claimed = false;
        automaticAttemptCount = 0;
        failedAutomaticSourceKeys.clear();

        preparationGeneration++;

        currentKey = "";
        currentAppContext = null;
        currentTitle = "";
        currentPosterUrl = "";
        currentMediaType = "";
        currentVideoId = "";
        currentSeason = 0;
        currentEpisode = 0;

        if (
                dropTorrent
                        && oldResult != null
                        && oldResult.isTorrent()
        ) {
            if (wasClaimed && oldContext != null) {
                RecentTorrentStore.onPlaybackReleased(
                        oldContext,
                        oldResult
                );
            } else {
                LocalTorrentPlaybackResolver.release(oldResult);
            }
        }
    }

    // ================================================================
    // KEY
    // ================================================================

    public static String buildKey(
            String mediaType,
            String videoId,
            int season,
            int episode) {

        String id = safe(videoId).trim();
        if (id.isEmpty()) {
            return "";
        }

        String type = normalizeMediaType(mediaType);

        if ("series".equals(type)) {
            return "series:"
                    + id
                    + ":s"
                    + Math.max(0, season)
                    + ":e"
                    + Math.max(0, episode);
        }

        return "movie:" + id;
    }

    private static String normalizeMediaType(String value) {
        String type = safe(value)
                .trim()
                .toLowerCase(Locale.US);

        if (
                "tv".equals(type)
                        || "series".equals(type)
                        || "show".equals(type)
        ) {
            return "series";
        }

        return "movie";
    }

    private static void notifyCallback(
            final Callback callback,
            final State state) {

        if (callback == null) {
            return;
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback.onState(state);
            return;
        }

        MAIN_HANDLER.post(
                new Runnable() {
                    @Override
                    public void run() {
                        callback.onState(state);
                    }
                }
        );
    }

    private static String safe(String value) {
        return value != null ? value : "";
    }
}
