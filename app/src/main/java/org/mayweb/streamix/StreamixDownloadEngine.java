package org.mayweb.streamix;

import android.content.Context;
import android.os.Environment;
import android.os.SystemClock;
import android.util.Base64;

import org.json.JSONObject;
import org.mayweb.streamix.youtube.YouTubeDownloadOption;
import org.mayweb.streamix.youtube.YouTubeDownloads;

import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.settings.SecureTokenStore;
import org.mayweb.streamix.settings.StreamixSettings;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public final class StreamixDownloadEngine {

    public static final int RESULT_SUCCESS = 1;
    public static final int RESULT_RETRY = 2;
    public static final int RESULT_TERMINAL_FAILURE = 3;

    private static final int MAX_ATTEMPTS = 8;

    /*
     * Keep transfer persistence/UI updates time-based. The old implementation
     * persisted after every 1 MiB OR every second, which could generate dozens
     * of SharedPreferences writes and notification updates per second on a fast
     * localhost TorrServer transfer.
     */
    private static final long PROGRESS_UPDATE_INTERVAL_MS = 1000L;
    private static final int DOWNLOAD_BUFFER_BYTES = 512 * 1024;
    private static final int FAST_RECONNECT_BEFORE_REDISCOVER = 2;

    public interface Controller {
        boolean shouldStop();
        void onProgress(StreamixDownloadSpec spec);
    }

    private StreamixDownloadEngine() {
    }

    public static int run(
            Context context,
            String downloadId,
            final Controller controller) {

        final Context app =
                context.getApplicationContext();

        final StreamixDownloadSpec spec =
                StreamixDownloadStore.get(
                        app,
                        downloadId
                );

        if (spec == null) {
            return RESULT_TERMINAL_FAILURE;
        }

        if ("paused".equalsIgnoreCase(spec.status)
                || "deleted".equalsIgnoreCase(spec.status)) {
            return RESULT_SUCCESS;
        }

        final StreamixDownloadBackgroundApi api =
                new StreamixDownloadBackgroundApi(
                        app
                );

        final boolean localAddonMode =
                StreamixDownloadSpec.SOURCE_STRATEGY_LOCAL_ADDON
                        .equalsIgnoreCase(
                                safe(spec.sourceStrategy)
                        );

        final boolean youtubeMode =
                StreamixDownloadSpec.SOURCE_STRATEGY_YOUTUBE
                        .equalsIgnoreCase(
                                safe(spec.sourceStrategy)
                        );

        /*
         * Modes whose media URL is re-created on this device when it expires
         * (local add-on sources and YouTube).
         */
        final boolean refreshableMode =
                localAddonMode || youtubeMode;

        StreamixDownloadSourceResolver.Lease sourceLease =
                null;

        try {
            /*
             * New local-add-on downloads are never allowed to resolve media
             * until the Streamix control plane confirms the entitlement.
             */
            if (localAddonMode) {
                if (localAddonMode) {
                    verifyDownloadAccess(api, spec);
                }
            }

            spec.status =
                    "downloading";

            spec.lastError =
                    "";

            spec.downloadSpeedBytesPerSecond = 0L;
            spec.speedUpdatedAtMs = 0L;

            StreamixDownloadStore.save(
                    app,
                    spec
            );

            notifyProgress(
                    controller,
                    spec
            );

            /*
             * Do not block the media data plane on a best-effort control-plane
             * status update. Entitlement was already verified above.
             */
            bestEffortStatusAsync(
                    api,
                    spec,
                    "started"
            );

            File directory =
                    app.getExternalFilesDir(
                            Environment.DIRECTORY_MOVIES
                    );

            if (directory == null) {
                directory =
                        new File(
                                app.getFilesDir(),
                                "Movies"
                        );
            }

            directory =
                    new File(
                            directory,
                            "Streamix"
                    );

            if (!directory.exists()
                    && !directory.mkdirs()
                    && !directory.exists()) {

                return failTerminal(
                        app,
                        spec,
                        "Unable to create download folder.",
                        api,
                        controller
                );
            }

            boolean forceRediscover =
                    false;

            int attempts =
                    0;

            int consecutiveTransferFailures =
                    0;

            while (attempts < MAX_ATTEMPTS) {
                attempts++;

                if (shouldStop(controller)) {
                    preserveUserControlState(
                            app,
                            spec
                    );

                    return RESULT_RETRY;
                }

                String previousSourceKey =
                        safe(spec.sourceStableKey);

                if (localAddonMode) {
                    if (sourceLease == null
                            || safe(spec.downloadUrl).isEmpty()) {

                        if (sourceLease != null) {
                            sourceLease.release();
                            sourceLease = null;
                        }

                        sourceLease =
                                StreamixDownloadSourceResolver.resolve(
                                        app,
                                        spec,
                                        forceRediscover,
                                        new StreamixDownloadSourceResolver.StopSignal() {
                                            @Override
                                            public boolean shouldStop() {
                                                return StreamixDownloadEngine
                                                        .shouldStop(
                                                                controller
                                                        );
                                            }
                                        }
                                );

                        forceRediscover =
                                false;

                        StreamSource resolvedSource =
                                sourceLease.getSource();

                        String resolvedKey =
                                resolvedSource != null
                                        ? safe(
                                        resolvedSource.getStableKey()
                                )
                                        : "";

                        /*
                         * Range-resuming bytes from a different release corrupts
                         * the file. If the old source identity cannot be found,
                         * safely restart the partial file before switching.
                         */
                        if (!previousSourceKey.isEmpty()
                                && !resolvedKey.isEmpty()
                                && !previousSourceKey.equals(resolvedKey)) {

                            File oldPartial =
                                    partialFileFor(
                                            directory,
                                            spec.fileName
                                    );

                            if (oldPartial.exists()
                                    && oldPartial.length() > 0L) {

                                if (!oldPartial.delete()) {
                                    RandomAccessFile reset =
                                            null;

                                    try {
                                        reset =
                                                new RandomAccessFile(
                                                        oldPartial,
                                                        "rw"
                                                );

                                        reset.setLength(
                                                0L
                                        );

                                    } finally {
                                        if (reset != null) {
                                            try {
                                                reset.close();
                                            } catch (Exception ignored) {
                                            }
                                        }
                                    }
                                }

                                spec.downloadedBytes =
                                        0L;
                            }
                        }

                        applyResolvedSource(
                                app,
                                directory,
                                spec,
                                sourceLease
                        );

                        StreamixDownloadStore.save(
                                app,
                                spec
                        );

                        notifyProgress(
                                controller,
                                spec
                        );
                    }

                } else if (youtubeMode) {
                    /*
                     * YouTube: no backend control plane. Ask the built-in
                     * add-on for a fresh direct URL of the chosen resolution.
                     */
                    if (safe(spec.downloadUrl).isEmpty()) {
                        try {
                            applyYouTubeSource(
                                    app,
                                    directory,
                                    spec
                            );
                        } catch (YouTubeDownloads.NoStreamException noStream) {
                            return failTerminal(
                                    app,
                                    spec,
                                    noStream.getMessage(),
                                    api,
                                    controller
                            );
                        }

                        StreamixDownloadStore.save(
                                app,
                                spec
                        );

                        notifyProgress(
                                controller,
                                spec
                        );
                    }

                } else {
                    /*
                     * Backward compatibility only. Downloads saved before the
                     * local-add-on migration retain the old backend URL refresh.
                     */
                    if (safe(spec.downloadUrl).isEmpty()) {
                        if (!refreshLegacyBackendUrl(
                                api,
                                spec
                        )) {

                            return failTerminal(
                                    app,
                                    spec,
                                    "Unable to refresh legacy download URL.",
                                    api,
                                    controller
                            );
                        }
                    }
                }

                File finalFile =
                        finalFileFor(
                                directory,
                                spec.fileName
                        );

                File partialFile =
                        partialFileFor(
                                directory,
                                spec.fileName
                        );

                if (finalFile.exists()
                        && spec.fileSize > 0L
                        && finalFile.length() == spec.fileSize) {

                    spec.localPath =
                            finalFile.getAbsolutePath();

                    spec.downloadedBytes =
                            finalFile.length();

                    return complete(
                            app,
                            spec,
                            api,
                            controller
                    );
                }

                long existing =
                        partialFile.exists()
                                ? partialFile.length()
                                : 0L;

                spec.downloadedBytes =
                        existing;

                HttpURLConnection connection =
                        null;

                RandomAccessFile output =
                        null;

                try {
                    URL url =
                            new URL(
                                    spec.downloadUrl
                            );

                    connection =
                            (HttpURLConnection)
                                    url.openConnection();

                    connection.setRequestMethod(
                            "GET"
                    );

                    boolean localLoopback =
                            isLoopbackAddress(
                                    spec.downloadUrl
                            );

                    boolean torrServerMode =
                            isTorrServerResolvedMode(
                                    spec.resolvedSourceMode
                            );

                    connection.setConnectTimeout(
                            localLoopback
                                    ? 4000
                                    : (
                                    torrServerMode
                                            ? 10000
                                            : 15000
                            )
                    );

                    connection.setReadTimeout(
                            localLoopback
                                    ? 20000
                                    : (
                                    torrServerMode
                                            ? 30000
                                            : 45000
                            )
                    );

                    connection.setInstanceFollowRedirects(
                            true
                    );

                    connection.setRequestProperty(
                            "Accept",
                            "*/*"
                    );

                    connection.setRequestProperty(
                            "Accept-Encoding",
                            "identity"
                    );

                    connection.setRequestProperty(
                            "User-Agent",
                            "Streamix-Android-Download"
                    );

                    applyPrivateTorrServerAuthorization(
                            app,
                            connection,
                            spec.downloadUrl
                    );

                    if (youtubeMode) {
                        YouTubeDownloads.applyHeaders(
                                connection,
                                YouTubeDownloads.headersFromSpec(
                                        spec
                                )
                        );
                    }

                    if (existing > 0L) {
                        connection.setRequestProperty(
                                "Range",
                                "bytes="
                                        + existing
                                        + "-"
                        );
                    }

                    int code =
                            connection.getResponseCode();

                    if (code == 401
                            || code == 403
                            || code == 404
                            || code == 410) {

                        connection.disconnect();
                        connection = null;

                        if (refreshableMode) {
                            /*
                             * A TorBox/debrid signed URL can expire, or a
                             * TorrServer stream can be dropped. Re-check the
                             * commercial gate, then recreate the media URL from
                             * installed add-ons. Never ask the backend for bytes.
                             */
                            if (localAddonMode) {
                                verifyDownloadAccess(api, spec);
                            }

                            spec.downloadUrl =
                                    "";

                            forceRediscover =
                                    true;

                            if (sourceLease != null) {
                                sourceLease.release();
                                sourceLease = null;
                            }

                            continue;
                        }

                        if (!refreshLegacyBackendUrl(
                                api,
                                spec
                        )) {

                            return failTerminal(
                                    app,
                                    spec,
                                    "Download access expired.",
                                    api,
                                    controller
                            );
                        }

                        continue;
                    }

                    if (code == 416) {
                        long rangeTotal =
                                parseContentRangeTotal(
                                        connection.getHeaderField(
                                                "Content-Range"
                                        )
                                );

                        if (rangeTotal > 0L) {
                            spec.fileSize =
                                    rangeTotal;
                        }

                        if (spec.fileSize > 0L
                                && existing == spec.fileSize) {

                            if (!finalizePartial(
                                    partialFile,
                                    finalFile
                            )) {

                                return failTerminal(
                                        app,
                                        spec,
                                        "Unable to finalize downloaded file.",
                                        api,
                                        controller
                                );
                            }

                            spec.localPath =
                                    finalFile.getAbsolutePath();

                            spec.downloadedBytes =
                                    finalFile.length();

                            return complete(
                                    app,
                                    spec,
                                    api,
                                    controller
                            );
                        }

                        if (refreshableMode) {
                            if (localAddonMode) {
                                verifyDownloadAccess(api, spec);
                            }

                            spec.downloadUrl =
                                    "";

                            forceRediscover =
                                    true;

                            if (sourceLease != null) {
                                sourceLease.release();
                                sourceLease = null;
                            }

                            continue;
                        }

                        if (!refreshLegacyBackendUrl(
                                api,
                                spec
                        )) {
                            return RESULT_RETRY;
                        }

                        continue;
                    }

                    if (code != HttpURLConnection.HTTP_OK
                            && code != HttpURLConnection.HTTP_PARTIAL) {

                        if (code >= 500) {
                            spec.lastError =
                                    "Download source returned HTTP "
                                            + code
                                            + ".";

                            consecutiveTransferFailures++;

                            if (
                                    refreshableMode
                                            && consecutiveTransferFailures
                                            >= FAST_RECONNECT_BEFORE_REDISCOVER
                            ) {
                                spec.downloadUrl = "";
                                forceRediscover = true;

                                if (sourceLease != null) {
                                    sourceLease.release();
                                    sourceLease = null;
                                }
                            }

                            spec.downloadSpeedBytesPerSecond = 0L;

                            StreamixDownloadStore.save(
                                    app,
                                    spec
                            );

                            notifyProgress(
                                    controller,
                                    spec
                            );

                            if (
                                    prepareFastRetry(
                                            controller,
                                            attempts
                                    )
                            ) {
                                continue;
                            }

                            return RESULT_RETRY;
                        }

                        if (refreshableMode) {
                            spec.downloadUrl =
                                    "";

                            forceRediscover =
                                    true;

                            if (sourceLease != null) {
                                sourceLease.release();
                                sourceLease = null;
                            }

                            continue;
                        }

                        return failTerminal(
                                app,
                                spec,
                                "Download server returned HTTP "
                                        + code
                                        + ".",
                                api,
                                controller
                        );
                    }

                    boolean append =
                            existing > 0L
                                    && code
                                    == HttpURLConnection.HTTP_PARTIAL;

                    if (existing > 0L
                            && code
                            == HttpURLConnection.HTTP_OK) {

                        /*
                         * Server ignored Range. Restart safely instead of
                         * appending duplicate bytes.
                         */
                        existing =
                                0L;
                    }

                    updateExpectedSizeFromResponse(
                            spec,
                            connection,
                            code,
                            existing
                    );

                    output =
                            new RandomAccessFile(
                                    partialFile,
                                    "rw"
                            );

                    if (!append) {
                        output.setLength(
                                0L
                        );
                    }

                    output.seek(
                            existing
                    );

                    byte[] buffer =
                            new byte[
                                    DOWNLOAD_BUFFER_BYTES
                            ];

                    long downloaded =
                            existing;

                    long lastPersistElapsed =
                            SystemClock.elapsedRealtime();

                    long speedWindowBytes =
                            downloaded;

                    long speedWindowElapsed =
                            lastPersistElapsed;

                    java.io.InputStream input =
                            new BufferedInputStream(
                                    connection.getInputStream(),
                                    DOWNLOAD_BUFFER_BYTES
                            );

                    try {
                        int read;

                        while ((read =
                                input.read(
                                        buffer
                                )) != -1) {

                            if (shouldStop(controller)) {
                                spec.downloadedBytes =
                                        downloaded;

                                preserveUserControlState(
                                        app,
                                        spec
                                );

                                return RESULT_RETRY;
                            }

                            output.write(
                                    buffer,
                                    0,
                                    read
                            );

                            downloaded +=
                                    read;

                            long nowElapsed =
                                    SystemClock.elapsedRealtime();

                            if (nowElapsed
                                    - lastPersistElapsed
                                    >= PROGRESS_UPDATE_INTERVAL_MS) {

                                spec.downloadedBytes =
                                        downloaded;

                                long speedElapsed =
                                        Math.max(
                                                1L,
                                                nowElapsed
                                                        - speedWindowElapsed
                                        );

                                long speedBytes =
                                        Math.max(
                                                0L,
                                                downloaded
                                                        - speedWindowBytes
                                        );

                                long instantSpeed =
                                        (
                                                speedBytes
                                                        * 1000L
                                        )
                                                / speedElapsed;

                                spec.downloadSpeedBytesPerSecond =
                                        smoothSpeed(
                                                spec.downloadSpeedBytesPerSecond,
                                                instantSpeed
                                        );

                                spec.speedUpdatedAtMs =
                                        System.currentTimeMillis();

                                StreamixDownloadStore.save(
                                        app,
                                        spec
                                );

                                notifyProgress(
                                        controller,
                                        spec
                                );

                                lastPersistElapsed =
                                        nowElapsed;

                                speedWindowBytes =
                                        downloaded;

                                speedWindowElapsed =
                                        nowElapsed;

                                if (downloaded > existing) {
                                    consecutiveTransferFailures =
                                            0;
                                }
                            }
                        }

                    } finally {
                        input.close();
                    }

                    spec.downloadedBytes =
                            downloaded;

                    spec.downloadSpeedBytesPerSecond = 0L;
                    spec.speedUpdatedAtMs =
                            System.currentTimeMillis();

                    StreamixDownloadStore.save(
                            app,
                            spec
                    );

                    notifyProgress(
                            controller,
                            spec
                    );

                    if (spec.fileSize > 0L
                            && downloaded != spec.fileSize) {

                        if (downloaded < spec.fileSize) {
                            spec.lastError =
                                    "Connection ended before the full file was received.";

                            consecutiveTransferFailures++;

                            if (
                                    refreshableMode
                                            && consecutiveTransferFailures
                                            >= FAST_RECONNECT_BEFORE_REDISCOVER
                            ) {
                                spec.downloadUrl = "";
                                forceRediscover = true;

                                if (sourceLease != null) {
                                    sourceLease.release();
                                    sourceLease = null;
                                }
                            }

                            spec.downloadSpeedBytesPerSecond = 0L;

                            StreamixDownloadStore.save(
                                    app,
                                    spec
                            );

                            notifyProgress(
                                    controller,
                                    spec
                            );

                            if (
                                    prepareFastRetry(
                                            controller,
                                            attempts
                                    )
                            ) {
                                continue;
                            }

                            return RESULT_RETRY;
                        }

                        return failTerminal(
                                app,
                                spec,
                                "Downloaded file is larger than the expected file size.",
                                api,
                                controller
                        );
                    }

                    if (!finalizePartial(
                            partialFile,
                            finalFile
                    )) {

                        return failTerminal(
                                app,
                                spec,
                                "Unable to finalize downloaded file.",
                                api,
                                controller
                        );
                    }

                    spec.localPath =
                            finalFile.getAbsolutePath();

                    spec.downloadedBytes =
                            finalFile.length();

                    return complete(
                            app,
                            spec,
                            api,
                            controller
                    );

                } catch (java.net.SocketTimeoutException error) {
                    spec.lastError =
                            "Connection stalled.";

                    consecutiveTransferFailures++;

                    if (
                            refreshableMode
                                    && consecutiveTransferFailures
                                    >= FAST_RECONNECT_BEFORE_REDISCOVER
                    ) {
                        spec.downloadUrl = "";
                        forceRediscover = true;

                        if (sourceLease != null) {
                            sourceLease.release();
                            sourceLease = null;
                        }
                    }

                    spec.downloadSpeedBytesPerSecond = 0L;

                    StreamixDownloadStore.save(
                            app,
                            spec
                    );

                    notifyProgress(
                            controller,
                            spec
                    );

                    if (
                            prepareFastRetry(
                                    controller,
                                    attempts
                            )
                    ) {
                        continue;
                    }

                    return RESULT_RETRY;

                } catch (java.io.IOException error) {
                    spec.lastError =
                            error.getMessage() != null
                                    ? error.getMessage()
                                    : "Network error.";

                    consecutiveTransferFailures++;

                    if (
                            refreshableMode
                                    && consecutiveTransferFailures
                                    >= FAST_RECONNECT_BEFORE_REDISCOVER
                    ) {
                        spec.downloadUrl = "";
                        forceRediscover = true;

                        if (sourceLease != null) {
                            sourceLease.release();
                            sourceLease = null;
                        }
                    }

                    spec.downloadSpeedBytesPerSecond = 0L;

                    StreamixDownloadStore.save(
                            app,
                            spec
                    );

                    notifyProgress(
                            controller,
                            spec
                    );

                    if (
                            prepareFastRetry(
                                    controller,
                                    attempts
                            )
                    ) {
                        continue;
                    }

                    return RESULT_RETRY;

                } finally {
                    if (output != null) {
                        try {
                            output.close();
                        } catch (Exception ignored) {
                        }
                    }

                    if (connection != null) {
                        connection.disconnect();
                    }
                }
            }

            return RESULT_RETRY;

        } catch (StreamixDownloadBackgroundApi.HttpFailure error) {
            if (error.statusCode == 402
                    || error.statusCode == 401
                    || error.statusCode == 404
                    || error.statusCode == 409
                    || error.statusCode == 410
                    || error.statusCode == 422) {

                return failTerminal(
                        app,
                        spec,
                        error.getMessage(),
                        api,
                        controller
                );
            }

            spec.lastError =
                    error.getMessage() != null
                            ? error.getMessage()
                            : "Download service temporarily unavailable.";

            StreamixDownloadStore.save(
                    app,
                    spec
            );

            notifyProgress(
                    controller,
                    spec
            );

            return RESULT_RETRY;

        } catch (StreamixDownloadSourceResolver.SourceFailure error) {
            if (error.isRetryable()) {
                spec.lastError =
                        error.getMessage() != null
                                ? error.getMessage()
                                : "Local source is temporarily unavailable.";

                spec.downloadUrl =
                        "";

                StreamixDownloadStore.save(
                        app,
                        spec
                );

                notifyProgress(
                        controller,
                        spec
                );

                return RESULT_RETRY;
            }

            return failTerminal(
                    app,
                    spec,
                    error.getMessage(),
                    api,
                    controller
            );

        } catch (InterruptedException error) {
            preserveUserControlState(
                    app,
                    spec
            );

            return RESULT_RETRY;

        } catch (Exception error) {
            spec.lastError =
                    error.getMessage() != null
                            ? error.getMessage()
                            : "Download service temporarily unavailable.";

            StreamixDownloadStore.save(
                    app,
                    spec
            );

            notifyProgress(
                    controller,
                    spec
            );

            return RESULT_RETRY;

        } finally {
            /*
             * A TorrServer source must stay alive for the entire transfer.
             * Release only after this run has completed/stopped/failed.
             */
            if (sourceLease != null) {
                sourceLease.release();
            }
        }
    }

    private static void verifyDownloadAccess(
            StreamixDownloadBackgroundApi api,
            StreamixDownloadSpec spec) throws Exception {

        if (spec == null) {
            throw new StreamixDownloadBackgroundApi.HttpFailure(
                    422,
                    "DOWNLOAD_IDENTITY_REQUIRED",
                    "Download authorization is missing."
            );
        }

        if (spec.tmdbId <= 0) {
            throw new StreamixDownloadBackgroundApi.HttpFailure(
                    422,
                    "DOWNLOAD_MEDIA_REQUIRED",
                    "Download media identity is missing."
            );
        }

        JSONObject root =
                api.checkAccessByMedia(
                        spec.downloadId,
                        spec.profileId,
                        spec.deviceId,
                        spec.mediaType,
                        spec.tmdbId,
                        spec.seasonNumber,
                        spec.episodeNumber,
                        spec.episodeTmdbId
                );

        JSONObject access =
                extractAccess(
                        root
                );

        boolean allowed =
                access != null
                        && access.optBoolean(
                        "can_download",
                        false
                );

        if (!allowed) {
            String reason =
                    access != null
                            ? safe(
                            access.optString(
                                    "reason",
                                    ""
                            )
                    )
                            : "";

            throw new StreamixDownloadBackgroundApi.HttpFailure(
                    402,
                    "DOWNLOAD_NOT_ALLOWED",
                    reason.isEmpty()
                            ? "Download access is no longer available for this title."
                            : reason
            );
        }
    }

    private static JSONObject extractAccess(
            JSONObject root) {

        if (root == null) {
            return null;
        }

        JSONObject access =
                root.optJSONObject(
                        "access"
                );

        if (access != null) {
            return access;
        }

        JSONObject data =
                root.optJSONObject(
                        "data"
                );

        if (data != null) {
            access =
                    data.optJSONObject(
                            "access"
                    );

            if (access != null) {
                return access;
            }
        }

        if (root.has("can_download")
                || root.has("access_type")) {
            return root;
        }

        return null;
    }

    /**
     * YouTube counterpart of applyResolvedSource(): resolves a fresh direct URL
     * for the resolution chosen on the details page and applies it to the spec.
     * A partial file is only resumed when the new file has the same size,
     * otherwise Range-resuming would stitch two different encodes together.
     */
    private static void applyYouTubeSource(
            Context app,
            File directory,
            StreamixDownloadSpec spec) throws Exception {

        YouTubeDownloadOption option =
                YouTubeDownloads.resolveForSpec(
                        app,
                        spec
                );

        File partial =
                partialFileFor(
                        directory,
                        spec.fileName
                );

        boolean hasPartial =
                partial.exists()
                        && partial.length() > 0L;

        boolean sameFile =
                safe(spec.sourceStableKey)
                        .equals(
                                option.stableKey(
                                        spec.videoId
                                )
                        )
                        && (
                        option.sizeBytes <= 0L
                                || spec.fileSize <= 0L
                                || option.sizeBytes == spec.fileSize
                );

        if (hasPartial && !sameFile) {
            if (!partial.delete()) {
                RandomAccessFile reset =
                        null;

                try {
                    reset =
                            new RandomAccessFile(
                                    partial,
                                    "rw"
                            );

                    reset.setLength(
                            0L
                    );

                } finally {
                    if (reset != null) {
                        try {
                            reset.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }

            spec.downloadedBytes =
                    0L;
        }

        spec.downloadUrl =
                option.url;

        spec.expiresAt =
                "";

        spec.resolvedSourceMode =
                "youtube";

        spec.resolvedEngine =
                "youtube-addon";

        spec.sourceTransportJson =
                YouTubeDownloads.transportJson(
                        spec.videoId,
                        option
                );

        spec.sourceStableKey =
                option.stableKey(
                        spec.videoId
                );

        spec.mimeType =
                option.mimeType;

        if (option.sizeBytes > 0L) {
            spec.fileSize =
                    option.sizeBytes;
        }

        /*
         * The file name was chosen when the download was created. If the
         * add-on had to fall back to another height, keep the saved name but
         * record the real resolution.
         */
        spec.quality =
                option.qualityLabel();

        if (!hasPartial || !sameFile) {
            String extension =
                    option.container;

            if (!safe(extension).isEmpty()
                    && !extension.equalsIgnoreCase(
                    extensionFromFileName(
                            spec.fileName
                    )
            )) {
                spec.fileName =
                        replaceExtension(
                                spec.fileName,
                                extension
                        );
            }

            spec.container =
                    extension;
        }
    }

    private static void applyResolvedSource(
            Context app,
            File directory,
            StreamixDownloadSpec spec,
            StreamixDownloadSourceResolver.Lease lease) throws Exception {

        if (lease == null
                || safe(lease.getPlaybackUrl()).isEmpty()) {

            throw new Exception(
                    "Local source resolver returned an empty media URL."
            );
        }

        StreamSource source =
                lease.getSource();

        spec.downloadUrl =
                lease.getPlaybackUrl();

        spec.expiresAt =
                "";

        spec.resolvedSourceMode =
                lease.getResolvedMode();

        spec.resolvedEngine =
                StreamixSettings.getStreamingEngine(
                        app
                );

        if (source != null) {
            spec.sourceTransportJson =
                    source.toTransportJson()
                            .toString();

            spec.sourceStableKey =
                    safe(
                            source.getStableKey()
                    );
        }

        long resolvedSize =
                lease.getResolvedFileSize();

        if (resolvedSize > 0L) {
            spec.fileSize =
                    resolvedSize;
        }

        String resolvedFileName =
                safe(
                        lease.getResolvedFileName()
                );

        if (!resolvedFileName.isEmpty()) {
            String extension =
                    extensionFromFileName(
                            resolvedFileName
                    );

            if (!extension.isEmpty()) {
                spec.container =
                        extension;

                File currentPartial =
                        partialFileFor(
                                directory,
                                spec.fileName
                        );

                /*
                 * Change the extension only before bytes exist. Once a .part
                 * file exists, its path is part of the resume contract.
                 */
                if (!currentPartial.exists()
                        || currentPartial.length() <= 0L) {

                    spec.fileName =
                            replaceExtension(
                                    spec.fileName,
                                    extension
                            );
                }
            }
        }
    }

    private static void updateExpectedSizeFromResponse(
            StreamixDownloadSpec spec,
            HttpURLConnection connection,
            int responseCode,
            long existing) {

        long total =
                parseContentRangeTotal(
                        connection.getHeaderField(
                                "Content-Range"
                        )
                );

        if (total <= 0L
                && responseCode
                == HttpURLConnection.HTTP_OK) {

            try {
                long length =
                        parseLongHeader(
                                connection.getHeaderField(
                                        "Content-Length"
                                )
                        );

                if (length > 0L) {
                    total =
                            length;
                }
            } catch (Exception ignored) {
            }
        }

        if (total <= 0L
                && responseCode
                == HttpURLConnection.HTTP_PARTIAL) {

            try {
                long length =
                        parseLongHeader(
                                connection.getHeaderField(
                                        "Content-Length"
                                )
                        );

                if (length > 0L
                        && existing >= 0L) {

                    /*
                     * Used only when Content-Range is missing. Most compliant
                     * Range servers provide the exact total above.
                     */
                    total =
                            existing
                                    + length;
                }
            } catch (Exception ignored) {
            }
        }

        if (total > 0L) {
            spec.fileSize =
                    total;
        }
    }

    private static long parseLongHeader(
            String value) {

        String text =
                safe(value);

        if (text.isEmpty()) {
            return -1L;
        }

        try {
            return Long.parseLong(
                    text
            );

        } catch (Exception ignored) {
            return -1L;
        }
    }

    private static long parseContentRangeTotal(
            String value) {

        String text =
                safe(value);

        if (text.isEmpty()) {
            return -1L;
        }

        int slash =
                text.lastIndexOf(
                        '/'
                );

        if (slash < 0
                || slash >= text.length() - 1) {
            return -1L;
        }

        String total =
                text.substring(
                        slash + 1
                ).trim();

        if ("*".equals(total)) {
            return -1L;
        }

        try {
            return Long.parseLong(
                    total
            );

        } catch (Exception ignored) {
            return -1L;
        }
    }

    private static void applyPrivateTorrServerAuthorization(
            Context context,
            HttpURLConnection connection,
            String address) {

        if (context == null
                || connection == null) {
            return;
        }

        String privateBase =
                StreamixSettings.normalizeServerUrl(
                        StreamixSettings.getPrivateTorrServerUrl(
                                context
                        )
                );

        String target =
                safe(address);

        if (privateBase.isEmpty()
                || target.isEmpty()
                || !(
                target.equalsIgnoreCase(
                        privateBase
                )
                        ||
                target.toLowerCase(Locale.US)
                        .startsWith(
                                (
                                        privateBase
                                                + "/"
                                ).toLowerCase(
                                        Locale.US
                                )
                        )
        )) {
            return;
        }

        String username =
                safe(
                        StreamixSettings.getPrivateTorrServerUsername(
                                context
                        )
                );

        if (username.isEmpty()) {
            return;
        }

        String password =
                SecureTokenStore.getPrivateServerPassword(
                        context
                );

        String raw =
                username
                        + ":"
                        + (
                        password != null
                                ? password
                                : ""
                );

        String encoded =
                Base64.encodeToString(
                        raw.getBytes(
                                StandardCharsets.UTF_8
                        ),
                        Base64.NO_WRAP
                );

        connection.setRequestProperty(
                "Authorization",
                "Basic "
                        + encoded
        );
    }

    private static boolean refreshLegacyBackendUrl(
            StreamixDownloadBackgroundApi api,
            StreamixDownloadSpec spec) throws Exception {

        JSONObject root =
                api.refreshUrl(
                        spec.downloadId,
                        spec.profileId,
                        spec.deviceId,
                        spec.deviceName
                );

        String newUrl =
                root.optString(
                        "download_url",
                        ""
                );

        if (safe(newUrl).isEmpty()) {
            return false;
        }

        spec.downloadUrl =
                newUrl.trim();

        spec.expiresAt =
                root.optString(
                        "expires_at",
                        spec.expiresAt
                );

        return true;
    }

    private static void preserveUserControlState(
            Context context,
            StreamixDownloadSpec spec) {

        if (context == null
                || spec == null) {
            return;
        }

        StreamixDownloadSpec latest =
                StreamixDownloadStore.get(
                        context,
                        spec.downloadId
                );

        if (latest != null) {
            String latestStatus =
                    safe(
                            latest.status
                    );

            if ("paused".equalsIgnoreCase(
                    latestStatus
            )
                    || "deleted".equalsIgnoreCase(
                    latestStatus
            )) {

                spec.status =
                        latestStatus;

                spec.lastError =
                        latest.lastError != null
                                ? latest.lastError
                                : "";

                spec.downloadUrl =
                        latest.downloadUrl != null
                                ? latest.downloadUrl
                                : "";

                spec.downloadSpeedBytesPerSecond = 0L;
                spec.speedUpdatedAtMs =
                        System.currentTimeMillis();
            }
        }

        StreamixDownloadStore.save(
                context,
                spec
        );
    }

    private static boolean shouldStop(
            Controller controller) {

        return controller != null
                && controller.shouldStop();
    }

    private static File finalFileFor(
            File directory,
            String fileName) {

        return new File(
                directory,
                safeFileName(
                        fileName
                )
        );
    }

    private static File partialFileFor(
            File directory,
            String fileName) {

        return new File(
                directory,
                safeFileName(
                        fileName
                )
                        + ".part"
        );
    }

    private static boolean finalizePartial(
            File partialFile,
            File finalFile) {

        if (partialFile == null
                || finalFile == null
                || !partialFile.exists()) {
            return false;
        }

        if (finalFile.exists()
                && !finalFile.delete()) {
            return false;
        }

        return partialFile.renameTo(
                finalFile
        );
    }

    private static String replaceExtension(
            String fileName,
            String extension) {

        String clean =
                safeFileName(
                        fileName
                );

        String ext =
                safe(extension)
                        .toLowerCase(
                                Locale.US
                        );

        if (ext.isEmpty()) {
            return clean;
        }

        int dot =
                clean.lastIndexOf(
                        '.'
                );

        if (dot > 0) {
            clean =
                    clean.substring(
                            0,
                            dot
                    );
        }

        return clean
                + "."
                + ext;
    }

    private static String extensionFromFileName(
            String fileName) {

        String clean =
                safe(fileName);

        int query =
                clean.indexOf(
                        '?'
                );

        if (query >= 0) {
            clean =
                    clean.substring(
                            0,
                            query
                    );
        }

        int dot =
                clean.lastIndexOf(
                        '.'
                );

        if (dot < 0
                || dot >= clean.length() - 1) {
            return "";
        }

        String ext =
                clean.substring(
                        dot + 1
                )
                        .toLowerCase(
                                Locale.US
                        );

        if ("mkv".equals(ext)
                || "mp4".equals(ext)
                || "webm".equals(ext)
                || "avi".equals(ext)
                || "mov".equals(ext)
                || "m4v".equals(ext)
                || "ts".equals(ext)
                || "m2ts".equals(ext)) {
            return ext;
        }

        return "";
    }

    private static String safeFileName(
            String value) {

        String clean =
                safe(value);

        if (clean.isEmpty()) {
            return "Streamix-download.bin";
        }

        return clean;
    }

    private static boolean prepareFastRetry(
            Controller controller,
            int attempt
    ) {

        if (
                attempt >= MAX_ATTEMPTS
                        || shouldStop(controller)
        ) {
            return false;
        }

        long delayMs =
                Math.min(
                        5000L,
                        750L
                                * Math.max(
                                1,
                                attempt
                        )
                );

        long deadline =
                SystemClock.elapsedRealtime()
                        + delayMs;

        while (
                SystemClock.elapsedRealtime()
                        < deadline
        ) {

            if (shouldStop(controller)) {
                return false;
            }

            long remaining =
                    deadline
                            - SystemClock.elapsedRealtime();

            try {
                Thread.sleep(
                        Math.max(
                                1L,
                                Math.min(
                                        250L,
                                        remaining
                                )
                        )
                );

            } catch (InterruptedException interrupted) {
                Thread.currentThread()
                        .interrupt();

                return false;
            }
        }

        return !shouldStop(controller);
    }


    private static long smoothSpeed(
            long previous,
            long instant
    ) {

        long cleanInstant =
                Math.max(
                        0L,
                        instant
                );

        if (previous <= 0L) {
            return cleanInstant;
        }

        return (
                previous * 3L
                        + cleanInstant * 2L
        ) / 5L;
    }


    private static boolean isLoopbackAddress(
            String address
    ) {

        String value =
                safe(address)
                        .toLowerCase(
                                Locale.US
                        );

        return value.startsWith(
                "http://127.0.0.1:"
        )
                || value.startsWith(
                "https://127.0.0.1:"
        )
                || value.startsWith(
                "http://localhost:"
        )
                || value.startsWith(
                "https://localhost:"
        );
    }


    private static boolean isTorrServerResolvedMode(
            String mode
    ) {

        String value =
                safe(mode)
                        .toLowerCase(
                                Locale.US
                        );

        return "local_torrserver".equals(
                value
        )
                || "private_torrserver".equals(
                value
        );
    }


    private static void bestEffortStatusAsync(
            final StreamixDownloadBackgroundApi api,
            final StreamixDownloadSpec spec,
            final String status
    ) {

        if (api == null || spec == null || YouTubeDownloads.isYouTubeSpec(spec)) {
            return;
        }

        new Thread(
                new Runnable() {
                    @Override
                    public void run() {
                        bestEffortStatus(
                                api,
                                spec,
                                status
                        );
                    }
                },
                "StreamixDownloadStatus"
        ).start();
    }


    private static void bestEffortStatus(
            StreamixDownloadBackgroundApi api,
            StreamixDownloadSpec spec,
            String status) {

        if (YouTubeDownloads.isYouTubeSpec(spec)) {
            return;
        }

        for (int attempt = 0;
             attempt < 3;
             attempt++) {

            try {
                api.updateStatus(
                        spec.downloadId,
                        spec.profileId,
                        spec.deviceId,
                        status
                );

                return;

            } catch (Exception ignored) {
                try {
                    Thread.sleep(
                            (attempt + 1)
                                    * 700L
                    );
                } catch (Exception ignoredSleep) {
                }
            }
        }
    }

    private static int complete(
            Context context,
            StreamixDownloadSpec spec,
            StreamixDownloadBackgroundApi api,
            Controller controller) {

        spec.status =
                "completed";

        spec.lastError =
                "";

        spec.downloadSpeedBytesPerSecond = 0L;
        spec.speedUpdatedAtMs =
                System.currentTimeMillis();

        /*
         * Never persist an ephemeral signed/direct stream URL as the authority
         * for a completed local download.
         */
        if (StreamixDownloadSpec.SOURCE_STRATEGY_LOCAL_ADDON
                .equalsIgnoreCase(
                        safe(spec.sourceStrategy)
                )) {
            spec.downloadUrl =
                    "";
        }

        if (YouTubeDownloads.isYouTubeSpec(spec)) {
            spec.downloadUrl =
                    "";
        }

        StreamixDownloadStore.save(
                context,
                spec
        );

        bestEffortStatus(
                api,
                spec,
                "completed"
        );

        notifyProgress(
                controller,
                spec
        );

        return RESULT_SUCCESS;
    }

    private static int failTerminal(
            Context context,
            StreamixDownloadSpec spec,
            String message,
            StreamixDownloadBackgroundApi api,
            Controller controller) {

        /*
         * A user pause/delete can race an error. Respect the user's newer
         * explicit state instead of overwriting it with FAILED.
         */
        StreamixDownloadSpec latest =
                StreamixDownloadStore.get(
                        context,
                        spec.downloadId
                );

        if (latest != null
                && (
                "paused".equalsIgnoreCase(
                        safe(latest.status)
                )
                        ||
                "deleted".equalsIgnoreCase(
                        safe(latest.status)
                )
        )) {

            spec.status =
                    latest.status;

            spec.lastError =
                    latest.lastError;

            StreamixDownloadStore.save(
                    context,
                    spec
            );

            notifyProgress(
                    controller,
                    spec
            );

            return RESULT_RETRY;
        }

        spec.status =
                "failed";

        spec.downloadSpeedBytesPerSecond = 0L;
        spec.speedUpdatedAtMs =
                System.currentTimeMillis();

        spec.lastError =
                message != null
                        ? message
                        : "Download failed.";

        StreamixDownloadStore.save(
                context,
                spec
        );

        bestEffortStatus(
                api,
                spec,
                "failed"
        );

        notifyProgress(
                controller,
                spec
        );

        return RESULT_TERMINAL_FAILURE;
    }

    private static void notifyProgress(
            Controller controller,
            StreamixDownloadSpec spec) {

        if (controller != null) {
            controller.onProgress(
                    spec
            );
        }
    }

    private static String safe(
            String value) {

        return value == null
                ? ""
                : value.trim();
    }
}
