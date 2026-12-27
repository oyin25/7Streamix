package org.mayweb.streamix;

import android.content.Context;

import org.json.JSONObject;

import org.mayweb.streamix.addon.StreamResolver;
import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.torrent.LocalTorrentPlaybackResolver;
import org.mayweb.streamix.torrent.TorrServerFileResolver;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Download-only adapter around the same installed-add-on and playback resolver
 * used by Streamix playback.
 *
 * The backend remains the entitlement/status control plane. This class is the
 * media-source data plane: installed Stremio add-ons -> direct URL or selected
 * Streamix engine -> HTTP URL.
 */
public final class StreamixDownloadSourceResolver {

    private static final long SOURCE_DISCOVERY_TIMEOUT_MS = 30000L;
    private static final long PLAYBACK_RESOLVE_TIMEOUT_MS = 120000L;

    private StreamixDownloadSourceResolver() {
    }

    public interface StopSignal {
        boolean shouldStop();
    }

    /**
     * UI-facing local source discovery.
     *
     * This is intentionally separate from resolve(), because the Download
     * screen needs the ranked source catalogue before it chooses a quality.
     * No Streamix backend source endpoint is involved.
     */
    public interface DiscoveryCallback {
        void onSuccess(List<StreamSource> sources);
        void onError(String message);

        /** Providers could not be reached; a retry may succeed. */
        void onConnectionError(String message);
    }

    public static StreamResolver.ResolveRequest discoverSources(
            Context context,
            String sourceMediaType,
            String videoId,
            final DiscoveryCallback callback) {

        if (context == null || callback == null) {
            return null;
        }

        String cleanVideoId =
                safe(videoId);

        if (cleanVideoId.isEmpty()) {
            callback.onError(
                    "Streamix is missing the IMDb/video identity required for local add-on discovery."
            );
            return null;
        }

        return StreamResolver.resolve(
                context.getApplicationContext(),
                normalizeMediaType(
                        sourceMediaType
                ),
                cleanVideoId,
                new StreamResolver.Callback() {
                    @Override
                    public void onComplete(
                            StreamResolver.ResolveResult result) {

                        if (result == null
                                || !result.hasInstalledProviders()) {

                            if (!StreamixNetworkQuality.isOnline(context)) {
                                callback.onConnectionError(
                                        "No internet connection. Connect and try again."
                                );
                                return;
                            }

                            callback.onError(
                                    "No streaming add-ons are installed in Streamix."
                            );
                            return;
                        }

                        if (!result.hasSources()) {
                            if (!StreamixNetworkQuality.isOnline(context)) {
                                callback.onConnectionError(
                                        "No internet connection. Connect and try again."
                                );
                                return;
                            }

                            if (result.getFailedProviders() > 0) {
                                callback.onConnectionError(
                                        "Couldn't reach your add-ons. Check your connection and try again."
                                );
                                return;
                            }

                            callback.onError(
                                    "No local add-on source was found for this title."
                            );
                            return;
                        }

                        ArrayList<StreamSource> downloadable =
                                new ArrayList<StreamSource>();

                        for (StreamSource source : result.getSources()) {
                            if (isDownloadableSource(source)) {
                                downloadable.add(
                                        source
                                );
                            }
                        }

                        if (downloadable.isEmpty()) {
                            callback.onError(
                                    "Installed add-ons returned sources, but none can be used for an offline download."
                            );
                            return;
                        }

                        callback.onSuccess(
                                Collections.unmodifiableList(
                                        downloadable
                                )
                        );
                    }
                }
        );
    }

    public static final class SourceFailure extends Exception {

        private final boolean retryable;

        public SourceFailure(
                String message,
                boolean retryable) {

            super(message);
            this.retryable = retryable;
        }

        public boolean isRetryable() {
            return retryable;
        }
    }

    public static final class Lease {

        private final StreamSource source;
        private final LocalTorrentPlaybackResolver.PlaybackResult playbackResult;
        private boolean released;

        private Lease(
                StreamSource source,
                LocalTorrentPlaybackResolver.PlaybackResult playbackResult) {

            this.source = source;
            this.playbackResult = playbackResult;
        }

        public StreamSource getSource() {
            return source;
        }

        public LocalTorrentPlaybackResolver.PlaybackResult getPlaybackResult() {
            return playbackResult;
        }

        public String getPlaybackUrl() {
            if (playbackResult == null) {
                return "";
            }

            String value = playbackResult.getPlaybackUrl();
            return value != null ? value.trim() : "";
        }

        public String getResolvedMode() {
            if (playbackResult == null) {
                return "";
            }

            if (playbackResult.isDebrid()) {
                return "debrid";
            }

            if (playbackResult.isTorrent()
                    && playbackResult.getTorrent() != null) {

                String base = safe(
                        playbackResult.getTorrent().getServerBaseUrl()
                );

                if (base.startsWith("http://127.0.0.1:")
                        || base.startsWith("http://localhost:")
                        || base.startsWith("https://127.0.0.1:")
                        || base.startsWith("https://localhost:")) {
                    return "local_torrserver";
                }

                return "private_torrserver";
            }

            if (source != null && source.hasPlayableDirectUrl()) {
                return "addon_direct";
            }

            return "direct";
        }

        public long getResolvedFileSize() {
            if (playbackResult != null
                    && playbackResult.isTorrent()
                    && playbackResult.getTorrent() != null
                    && playbackResult.getTorrent().getFileSize() > 0L) {

                return playbackResult.getTorrent().getFileSize();
            }

            if (source != null && source.getSizeBytes() > 0L) {
                return source.getSizeBytes();
            }

            return -1L;
        }

        public String getResolvedFileName() {
            if (playbackResult != null
                    && playbackResult.isTorrent()
                    && playbackResult.getTorrent() != null) {

                String value = safe(
                        playbackResult.getTorrent().getFileName()
                );

                if (!value.isEmpty()) {
                    return value;
                }
            }

            return source != null
                    ? safe(source.getFilename())
                    : "";
        }

        public synchronized void release() {
            if (released) {
                return;
            }

            released = true;

            if (playbackResult != null
                    && playbackResult.isTorrent()) {

                LocalTorrentPlaybackResolver.release(
                        playbackResult
                );
            }
        }
    }

    public static Lease resolve(
            Context context,
            StreamixDownloadSpec spec,
            boolean forceRediscover,
            StopSignal stopSignal) throws Exception {

        if (context == null || spec == null) {
            throw new SourceFailure("Download source information is missing.", false);
        }

        final Context app =
                context.getApplicationContext();

        throwIfStopped(stopSignal);

        StreamSource source = null;

        /*
         * A saved source recipe is especially useful for Local/Private
         * TorrServer resumes because it can recreate the same infoHash without
         * querying every add-on again. Direct URLs may expire; the download
         * engine forces a rediscovery if the resulting HTTP URL is rejected.
         */
        if (!forceRediscover
                && spec.sourceTransportJson != null
                && !spec.sourceTransportJson.trim().isEmpty()) {

            try {
                source =
                        StreamSource.fromTransportJson(
                                new JSONObject(
                                        spec.sourceTransportJson
                                )
                        );
            } catch (Exception ignored) {
                source = null;
            }

            if (source != null && !isDownloadableSource(source)) {
                source = null;
            }
        }

        if (source == null) {
            source =
                    discoverSource(
                            app,
                            spec,
                            stopSignal
                    );
        }

        throwIfStopped(stopSignal);

        final CountDownLatch latch =
                new CountDownLatch(1);

        final AtomicReference<LocalTorrentPlaybackResolver.PlaybackResult> resultRef =
                new AtomicReference<LocalTorrentPlaybackResolver.PlaybackResult>();

        final AtomicReference<String> errorRef =
                new AtomicReference<String>("");

        TorrServerFileResolver.MediaContext mediaContext =
                new TorrServerFileResolver.MediaContext(
                        displayTitle(spec),
                        safe(spec.mediaType),
                        spec.seasonNumber,
                        spec.episodeNumber
                );

        final LocalTorrentPlaybackResolver.Task task =
                LocalTorrentPlaybackResolver.resolve(
                        app,
                        source,
                        mediaContext,
                        new LocalTorrentPlaybackResolver.Callback() {
                            @Override
                            public void onSuccess(
                                    LocalTorrentPlaybackResolver.PlaybackResult result) {

                                resultRef.set(result);
                                latch.countDown();
                            }

                            @Override
                            public void onError(
                                    String error) {

                                errorRef.set(
                                        safe(error)
                                );
                                latch.countDown();
                            }
                        }
                );

        boolean completed =
                awaitLatch(
                        latch,
                        PLAYBACK_RESOLVE_TIMEOUT_MS,
                        stopSignal
                );

        if (!completed) {
            task.cancel();
            throw new SourceFailure(
                    "Local streaming service took too long to prepare this download.",
                    true
            );
        }

        throwIfStopped(stopSignal);

        LocalTorrentPlaybackResolver.PlaybackResult playback =
                resultRef.get();

        if (playback == null
                || safe(playback.getPlaybackUrl()).isEmpty()) {

            String message =
                    safe(errorRef.get());

            throw new SourceFailure(
                    message.isEmpty()
                            ? "Unable to prepare a local download source."
                            : message,
                    true
            );
        }

        return new Lease(
                source,
                playback
        );
    }

    private static StreamSource discoverSource(
            Context context,
            final StreamixDownloadSpec spec,
            StopSignal stopSignal) throws Exception {

        String videoId =
                safe(spec.videoId);

        if (videoId.isEmpty()) {
            throw new SourceFailure(
                    "Streamix is missing the IMDb/video identity required for local add-on discovery.",
                    false
            );
        }

        final CountDownLatch latch =
                new CountDownLatch(1);

        final AtomicReference<StreamResolver.ResolveResult> resultRef =
                new AtomicReference<StreamResolver.ResolveResult>();

        final StreamResolver.ResolveRequest request =
                StreamResolver.resolve(
                        context,
                        normalizeMediaType(
                                !safe(spec.sourceMediaType).isEmpty()
                                        ? spec.sourceMediaType
                                        : spec.mediaType
                        ),
                        videoId,
                        new StreamResolver.Callback() {
                            @Override
                            public void onComplete(
                                    StreamResolver.ResolveResult result) {

                                resultRef.set(result);
                                latch.countDown();
                            }
                        }
                );

        boolean completed =
                awaitLatch(
                        latch,
                        SOURCE_DISCOVERY_TIMEOUT_MS,
                        stopSignal
                );

        if (!completed) {
            if (request != null) {
                request.cancel();
            }

            throw new SourceFailure(
                    "Installed streaming add-ons took too long to respond.",
                    true
            );
        }

        throwIfStopped(stopSignal);

        StreamResolver.ResolveResult result =
                resultRef.get();

        if (result == null
                || !result.hasInstalledProviders()) {

            throw new SourceFailure(
                    "No streaming add-ons are installed in Streamix.",
                    false
            );
        }

        if (!result.hasSources()) {
            throw new SourceFailure(
                    result.allProvidersFailed()
                            ? "Installed streaming add-ons could not be reached."
                            : "No local add-on source was found for this title.",
                    result.allProvidersFailed()
            );
        }

        StreamSource selected =
                chooseSource(
                        result.getSources(),
                        spec
                );

        if (selected == null) {
            throw new SourceFailure(
                    "No installed add-on source matches the selected download quality.",
                    false
            );
        }

        return selected;
    }

    private static StreamSource chooseSource(
            List<StreamSource> sources,
            StreamixDownloadSpec spec) {

        if (sources == null || sources.isEmpty()) {
            return null;
        }

        String previousKey =
                safe(spec.sourceStableKey);

        /*
         * Prefer the exact previously-used content identity. For Torrentio +
         * TorBox the stable key is still the torrent infoHash/file index even
         * though playback correctly uses the fresh direct URL.
         */
        if (!previousKey.isEmpty()) {
            for (StreamSource source : sources) {
                if (source == null || !isDownloadableSource(source)) {
                    continue;
                }

                if (previousKey.equals(
                        safe(source.getStableKey())
                )) {
                    return source;
                }
            }
        }

        int target =
                qualityHeight(
                        spec.quality
                );

        if (target <= 0) {
            for (StreamSource source : sources) {
                if (source != null && isDownloadableSource(source)) {
                    return source;
                }
            }

            return null;
        }

        // Exact requested quality first, preserving the existing rank order.
        for (StreamSource source : sources) {
            if (source == null || !isDownloadableSource(source)) {
                continue;
            }

            if (qualityHeight(source.getQualityLabel()) == target) {
                return source;
            }
        }

        // If exact is unavailable, use the nearest lower quality, never higher.
        StreamSource bestLower = null;
        int bestLowerHeight = -1;
        StreamSource unknownQuality = null;

        for (StreamSource source : sources) {
            if (source == null || !isDownloadableSource(source)) {
                continue;
            }

            int height =
                    qualityHeight(
                            source.getQualityLabel()
                    );

            if (height <= 0) {
                if (unknownQuality == null) {
                    unknownQuality = source;
                }
                continue;
            }

            if (height < target
                    && height > bestLowerHeight) {

                bestLower = source;
                bestLowerHeight = height;
            }
        }

        if (bestLower != null) {
            return bestLower;
        }

        return unknownQuality;
    }

    public static boolean isDownloadableSource(
            StreamSource source) {

        return source != null
                && (
                source.isTorrent()
                        ||
                source.hasPlayableDirectUrl()
        );
    }

    private static boolean awaitLatch(
            CountDownLatch latch,
            long timeoutMs,
            StopSignal stopSignal) throws Exception {

        long deadline =
                System.currentTimeMillis()
                        + Math.max(1000L, timeoutMs);

        while (System.currentTimeMillis() < deadline) {
            throwIfStopped(stopSignal);

            if (latch.await(
                    250L,
                    TimeUnit.MILLISECONDS
            )) {
                return true;
            }
        }

        return false;
    }

    private static void throwIfStopped(
            StopSignal stopSignal) throws InterruptedException {

        if (Thread.currentThread().isInterrupted()
                || (
                stopSignal != null
                        && stopSignal.shouldStop()
        )) {

            throw new InterruptedException(
                    "Download was stopped."
            );
        }
    }

    private static int qualityHeight(
            String value) {

        String q =
                safe(value)
                        .toLowerCase(
                                Locale.US
                        )
                        .replace(" ", "");

        if (q.isEmpty()
                || "auto".equals(q)
                || "automatic".equals(q)) {
            return 0;
        }

        if (q.contains("2160")
                || "4k".equals(q)
                || q.contains("uhd")) {
            return 2160;
        }

        if (q.contains("1440")) return 1440;
        if (q.contains("1080")) return 1080;
        if (q.contains("720")) return 720;
        if (q.contains("576")) return 576;
        if (q.contains("480")) return 480;
        if (q.contains("360")) return 360;

        try {
            String digits =
                    q.replaceAll(
                            "[^0-9]",
                            ""
                    );

            return digits.isEmpty()
                    ? 0
                    : Integer.parseInt(digits);

        } catch (Exception ignored) {
            return 0;
        }
    }

    private static String normalizeMediaType(
            String value) {

        String type =
                safe(value)
                        .toLowerCase(
                                Locale.US
                        );

        if ("tv".equals(type)
                || "series".equals(type)
                || "show".equals(type)) {
            return "series";
        }

        return "movie";
    }

    private static String displayTitle(
            StreamixDownloadSpec spec) {

        if (spec == null) {
            return "Streamix download";
        }

        if ("tv".equalsIgnoreCase(
                safe(spec.mediaType)
        )) {

            if (!safe(spec.showTitle).isEmpty()) {
                return safe(spec.showTitle);
            }
        }

        if (!safe(spec.title).isEmpty()) {
            return safe(spec.title);
        }

        return "Streamix download";
    }

    private static String safe(
            String value) {

        return value == null
                ? ""
                : value.trim();
    }
}
