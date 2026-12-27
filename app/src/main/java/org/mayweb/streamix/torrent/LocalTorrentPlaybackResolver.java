package org.mayweb.streamix.torrent;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.debrid.RealDebridClient;
import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.settings.SecureTokenStore;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


public final class LocalTorrentPlaybackResolver {

    private static final String TAG = "StreamixLocalResolver";

    private LocalTorrentPlaybackResolver() {
    }


    // ================================================================
    // CALLBACK
    // ================================================================

    public interface Callback {

        void onSuccess(
                PlaybackResult result
        );


        void onError(
                String error
        );
    }


    // ================================================================
    // TASK
    // ================================================================

    public static final class Task {

        private volatile boolean cancelled =
                false;

        private ExecutorService executor;


        private Task() {
        }


        public void cancel() {

            cancelled =
                    true;


            ExecutorService current =
                    executor;


            if (current != null) {

                try {

                    current.shutdownNow();

                } catch (Exception ignored) {
                }
            }
        }


        public boolean isCancelled() {
            return cancelled;
        }
    }


    // ================================================================
    // PLAYBACK RESULT
    // ================================================================

    public static final class PlaybackResult {

        private final StreamSource source;
        private final String playbackUrl;
        private final TorrServerFileResolver.ResolvedTorrent torrent;
        private final RealDebridClient.DebridResult debrid;


        private PlaybackResult(
                StreamSource source,
                String playbackUrl,
                TorrServerFileResolver.ResolvedTorrent torrent,
                RealDebridClient.DebridResult debrid) {

            this.source =
                    source;

            this.playbackUrl =
                    playbackUrl != null
                            ?
                    playbackUrl
                            :
                    "";

            this.torrent =
                    torrent;

            this.debrid =
                    debrid;
        }


        public StreamSource getSource() {
            return source;
        }


        public String getPlaybackUrl() {
            return playbackUrl;
        }


        public boolean isTorrent() {
            return torrent != null;
        }


        public TorrServerFileResolver.ResolvedTorrent getTorrent() {
            return torrent;
        }


        public boolean isDebrid() {
            return debrid != null;
        }

        public RealDebridClient.DebridResult getDebrid() {
            return debrid;
        }


        public String getHash() {

            return torrent != null
                    ?
            torrent.getHash()
                    :
            "";
        }


        public int getFileId() {

            return torrent != null
                    ?
            torrent.getFileId()
                    :
            -1;
        }


        public String getFileName() {

            return torrent != null
                    ?
            torrent.getFileName()
                    :
            "";
        }
    }


    // ================================================================
    // RESOLVE ASYNC
    // ================================================================

    public static Task resolve(
            Context context,
            StreamSource source,
            TorrServerFileResolver.MediaContext mediaContext,
            Callback callback) {

        final Task task =
                new Task();


        final Context appContext =
                context != null
                        ?
                context.getApplicationContext()
                        :
                null;


        final Handler mainHandler =
                new Handler(
                        Looper.getMainLooper()
                );


        if (
                appContext == null
                        ||
                source == null
                        ||
                callback == null
        ) {

            return task;
        }


        final ExecutorService executor =
                Executors.newSingleThreadExecutor();


        task.executor =
                executor;


        executor.execute(
                new Runnable() {

                    @Override
                    public void run() {

                        TorrServerFileResolver cleanupResolver =
                                null;

                        TorrServerFileResolver.ResolvedTorrent cleanupTorrent =
                                null;

                        boolean playbackResultDelivered =
                                false;


                        try {

                            if (task.isCancelled()) {
                                return;
                            }


                            PlaybackResult result;


                            /*
                             * Direct-first is intentional.
                             *
                             * Debrid-enabled Stremio add-ons such as Torrentio can
                             * return BOTH a ready HTTP(S) URL and infoHash metadata.
                             * The old isDirect() && !isTorrent() condition discarded
                             * that ready URL and unnecessarily sent the hash back
                             * through TorrServer.
                             */
                            if (
                                    source.hasPlayableDirectUrl()
                                            ||
                                    (
                                            source.isDirect()
                                                    &&
                                            !source.isTorrent()
                                    )
                            ) {

                                result =
                                        new PlaybackResult(
                                                source,
                                                source.getDirectUrl(),
                                                null,
                                                null
                                        );

                            } else {

                                result =
                                        resolveTorrentSource(
                                                appContext,
                                                source,
                                                mediaContext,
                                                task
                                        );


                                if (
                                        result != null
                                                &&
                                        result.isTorrent()
                                ) {
                                    cleanupTorrent = result.getTorrent();
                                    cleanupResolver = new TorrServerFileResolver(
                                            appContext,
                                            result.getTorrent().getServerBaseUrl()
                                    );
                                }
                            }


                            if (task.isCancelled()) {
                                return;
                            }


                            final PlaybackResult finalResult =
                                    result;


                            playbackResultDelivered =
                                    true;


                            mainHandler.post(
                                    new Runnable() {

                                        @Override
                                        public void run() {

                                            if (
                                                    task.isCancelled()
                                            ) {

                                                return;
                                            }


                                            callback.onSuccess(
                                                    finalResult
                                            );
                                        }
                                    }
                            );

                        } catch (
                                final Exception error
                        ) {

                            if (
                                    task.isCancelled()
                                            ||
                                    error instanceof InterruptedException
                            ) {
                                return;
                            }


                            if (
                                    !playbackResultDelivered
                                            &&
                                    cleanupResolver != null
                                            &&
                                    cleanupTorrent != null
                                            &&
                                    !cleanupTorrent.getHash()
                                            .isEmpty()
                            ) {

                                cleanupResolver.drop(
                                        cleanupTorrent.getHash()
                                );
                            }


                            final String message =
                                    safeError(
                                            error
                                    );


                            mainHandler.post(
                                    new Runnable() {

                                        @Override
                                        public void run() {

                                            if (
                                                    task.isCancelled()
                                            ) {

                                                return;
                                            }


                                            callback.onError(
                                                    message
                                            );
                                        }
                                    }
                            );

                        } finally {

                            try {

                                executor.shutdown();

                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
        );


        return task;
    }


    // ================================================================
    // ENGINE SELECTION
    // ================================================================

    private static PlaybackResult resolveTorrentSource(
            Context appContext,
            StreamSource source,
            TorrServerFileResolver.MediaContext mediaContext,
            final Task task)
            throws Exception {

        /*
         * On Android TV this may be a locally accepted phone override:
         * PRIVATE -> use the phone-supplied private TorrServer.
         * LOCAL   -> explicitly use bundled localhost TorrServer.
         *
         * Phones and TVs without an override keep their normal setting.
         */
        String engine =
                StreamixSettings.getEffectiveStreamingEngine(
                        appContext
                );

        boolean tryDebrid =
                StreamixSettings.shouldTryDebrid(
                        appContext
                );

        if (tryDebrid) {
            try {
                RealDebridClient client =
                        new RealDebridClient(
                                SecureTokenStore.getDebridToken(
                                        appContext
                                )
                        );

                RealDebridClient.DebridResult debrid =
                        client.resolveTorrent(
                                source,
                                mediaContext,
                                StreamixSettings.isPreferDebridCached(
                                        appContext
                                ),
                                18000L
                        );

                return new PlaybackResult(
                        source,
                        debrid.getDirectUrl(),
                        null,
                        debrid
                );

            } catch (Exception debridError) {
                boolean canFallback =
                        StreamixSettings.isDebridFallbackP2p(
                                appContext
                        );

                if (
                        StreamixSettings.ENGINE_DEBRID.equals(
                                engine
                        )
                                &&
                        !canFallback
                ) {
                    throw debridError;
                }
            }
        }

        boolean privateServer =
                StreamixSettings.shouldUsePrivateTorrServer(
                        appContext
                );


        if (!privateServer) {

            TorrServerManager.ensureRunning(
                    appContext
            );
        }


        TorrServerFileResolver resolver =
                new TorrServerFileResolver(
                        appContext
                ).setCancellationSignal(
                        new TorrServerFileResolver.CancellationSignal() {
                            @Override
                            public boolean isCancelled() {

                                return task != null
                                        &&
                                task.isCancelled();
                            }
                        }
                );


        TorrServerFileResolver.ResolvedTorrent primaryTorrent =
                null;


        /*
         * Apply the real TorrServer profile before the next torrent is added.
         * If the server is busy or private management is disabled, playback
         * continues without interrupting anything.
         */
        TorrServerProfileManager.Result profileResult =
                TorrServerProfileManager.ensureForPlayback(
                        appContext,
                        resolver.getBaseUrl()
                );

        Log.i(
                TAG,
                "TORRSERVER_PROFILE status="
                        +
                profileResult.getStatus()
                        +
                " message="
                        +
                profileResult.getMessage()
        );


        try {

            Log.i(
                    TAG,
                    "TORRSERVER_ROUTE base="
                            +
                    resolver.getBaseUrl()
            );


            primaryTorrent =
                    resolver.resolve(
                            source,
                            mediaContext
                    );


            resolver.warmForPlayback(
                    primaryTorrent
            );


            return new PlaybackResult(
                    source,
                    primaryTorrent.getPlaybackUrl(),
                    primaryTorrent,
                    null
            );

        } catch (Exception primaryError) {

            /*
             * A warm-up failure means this candidate should not remain as a
             * ghost entry on the private/local TorrServer while Streamix tries
             * the next ranked source.
             */
            if (
                    primaryTorrent != null
                            &&
                    !primaryTorrent.getHash()
                            .isEmpty()
            ) {

                resolver.drop(
                        primaryTorrent.getHash()
                );
            }


            if (
                    privateServer
                            &&
                    StreamixSettings.ENGINE_AUTOMATIC.equals(
                            engine
                    )
            ) {

                Log.w(
                        TAG,
                        "PRIVATE_TORRSERVER_FAILED_AUTOMATIC_FALLBACK error="
                                +
                        safeError(
                                primaryError
                        )
                );

                TorrServerManager.ensureRunning(
                        appContext
                );


                TorrServerFileResolver fallbackResolver =
                        new TorrServerFileResolver(
                                TorrServerFileResolver.BASE_URL
                        ).setCancellationSignal(
                                new TorrServerFileResolver.CancellationSignal() {
                                    @Override
                                    public boolean isCancelled() {

                                        return task != null
                                                &&
                                        task.isCancelled();
                                    }
                                }
                        );


                TorrServerProfileManager.Result fallbackProfileResult =
                        TorrServerProfileManager.ensureForPlayback(
                                appContext,
                                fallbackResolver.getBaseUrl()
                        );

                Log.i(
                        TAG,
                        "TORRSERVER_PROFILE fallback status="
                                +
                        fallbackProfileResult.getStatus()
                                +
                        " message="
                                +
                        fallbackProfileResult.getMessage()
                );


                TorrServerFileResolver.ResolvedTorrent fallbackTorrent =
                        null;


                try {

                    Log.i(
                            TAG,
                            "TORRSERVER_ROUTE fallback="
                                    +
                            fallbackResolver.getBaseUrl()
                    );


                    fallbackTorrent =
                            fallbackResolver.resolve(
                                    source,
                                    mediaContext
                            );


                    fallbackResolver.warmForPlayback(
                            fallbackTorrent
                    );


                    return new PlaybackResult(
                            source,
                            fallbackTorrent.getPlaybackUrl(),
                            fallbackTorrent,
                            null
                    );

                } catch (Exception fallbackError) {

                    if (
                            fallbackTorrent != null
                                    &&
                            !fallbackTorrent.getHash()
                                    .isEmpty()
                    ) {

                        fallbackResolver.drop(
                                fallbackTorrent.getHash()
                        );
                    }


                    throw fallbackError;
                }
            }


            throw primaryError;
        }
    }


    // ================================================================
    // PRELOAD ASYNC
    // ================================================================

    public static Task preload(
            final PlaybackResult result) {

        final Task task =
                new Task();


        if (
                result == null
                        ||
                !result.isTorrent()
                        ||
                result.getTorrent() == null
        ) {

            return task;
        }


        final ExecutorService executor =
                Executors.newSingleThreadExecutor();


        task.executor =
                executor;


        executor.execute(
                new Runnable() {

                    @Override
                    public void run() {

                        try {

                            if (task.isCancelled()) {
                                return;
                            }


                            TorrServerFileResolver resolver =
                                    new TorrServerFileResolver(
                                            result.getTorrent().getServerBaseUrl()
                                    );


                            resolver.preload(
                                    result.getTorrent()
                            );

                        } catch (Exception ignored) {

                            /*
                             * Speculative preload failure must never make
                             * an otherwise valid source unplayable.
                             */

                        } finally {

                            try {

                                executor.shutdown();

                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
        );


        return task;
    }


    // ================================================================
    // RELEASE TORRENT
    // ================================================================

    public static void release(
            final PlaybackResult result) {

        if (
                result == null
                        ||
                !result.isTorrent()
                        ||
                result.getHash()
                        .isEmpty()
        ) {

            return;
        }


        Thread thread =
                new Thread(
                        new Runnable() {

                            @Override
                            public void run() {

                                new TorrServerFileResolver(
                                        result.getTorrent() != null
                                                ? result.getTorrent().getServerBaseUrl()
                                                : TorrServerFileResolver.BASE_URL
                                ).drop(
                                        result.getHash()
                                );
                            }
                        }
                );


        thread.setName(
                "StreamixTorrentRelease"
        );


        thread.start();
    }


    // ================================================================
    // ERROR
    // ================================================================

    private static String safeError(
            Throwable error) {

        if (error == null) {

            return "Unable to prepare this playback source.";
        }


        String message =
                error.getMessage();


        if (
                message == null
                        ||
                message.trim()
                        .isEmpty()
        ) {

            return "Unable to prepare this playback source.";
        }


        String clean =
                message.trim();


        String lower =
                clean.toLowerCase(
                        java.util.Locale.US
                );


        /*
         * Preserve structured TorrServer diagnostics.
         *
         * Example:
         * "Private TorrServer could not prepare this torrent..."
         * may contain an inner "Read timed out". The old test below matched the
         * inner words and threw away the useful server/API explanation.
         */
        if (
                lower.startsWith(
                        "private torrserver"
                )
                        ||
                lower.startsWith(
                        "torrserver did not provide"
                )
                        ||
                lower.startsWith(
                        "torrent status returned"
                )
        ) {

            return clean;
        }


        if (
                lower.equals(
                        "read timed out"
                )
                        ||
                lower.equals(
                        "sockettimeoutexception"
                )
                        ||
                lower.equals(
                        "timeout"
                )
        ) {

            return "This source is taking too long to start. Streamix is trying another source.";
        }


        return clean;
    }
}
