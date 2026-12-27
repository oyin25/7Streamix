package org.mayweb.streamix.torrent;

import android.net.Uri;
import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.settings.SecureTokenStore;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;


public final class TorrServerFileResolver {

    private static final String TAG = "StreamixTorrServerResolver";


    public interface CancellationSignal {
        boolean isCancelled();
    }


    private CancellationSignal cancellationSignal;


    public TorrServerFileResolver setCancellationSignal(
            CancellationSignal signal) {

        cancellationSignal =
                signal;

        return this;
    }


    private void throwIfCancelled()
            throws Exception {

        if (
                Thread.currentThread().isInterrupted()
                        ||
                (
                cancellationSignal != null
                        &&
                cancellationSignal.isCancelled()
                )
        ) {

            throw new InterruptedException(
                    "Playback preparation was cancelled."
            );
        }
    }


    // ================================================================
    // LOCAL TORRSERVER
    // ================================================================

    public static final String BASE_URL =
            "http://127.0.0.1:8090";

    private final String baseUrl;
    private final String torrentsUrl;
    private final String streamUrl;
    private final String healthUrl;
    private final String basicAuthorization;
    private final String torrentProfile;

    public TorrServerFileResolver() {
        this(BASE_URL, "", "", StreamixSettings.PROFILE_DEFAULT);
    }

    public TorrServerFileResolver(Context context) {
        this(
                StreamixSettings.getTorrServerBaseUrl(context),
                StreamixSettings.getPrivateTorrServerUsername(context),
                SecureTokenStore.getPrivateServerPassword(context),
                StreamixSettings.getTorrentProfile(context)
        );
    }

    /**
     * Creates a resolver for an explicit server URL while preserving the
     * configured private-server credentials when the URL matches the user's
     * private TorrServer.
     */
    public TorrServerFileResolver(
            Context context,
            String configuredBaseUrl) {

        this(
                configuredBaseUrl,
                privateUsernameFor(
                        context,
                        configuredBaseUrl
                ),
                privatePasswordFor(
                        context,
                        configuredBaseUrl
                ),
                context != null
                        ?
                StreamixSettings.getTorrentProfile(context)
                        :
                StreamixSettings.PROFILE_DEFAULT
        );
    }

    public TorrServerFileResolver(String configuredBaseUrl) {
        this(configuredBaseUrl, "", "", StreamixSettings.PROFILE_DEFAULT);
    }

    public TorrServerFileResolver(
            String configuredBaseUrl,
            String username,
            String password) {
        this(configuredBaseUrl, username, password, StreamixSettings.PROFILE_DEFAULT);
    }

    private TorrServerFileResolver(
            String configuredBaseUrl,
            String username,
            String password,
            String profile) {

        String clean = configuredBaseUrl == null ? "" : configuredBaseUrl.trim();
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        if (clean.isEmpty()) clean = BASE_URL;
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            clean = "http://" + clean;
        }

        this.baseUrl = clean;
        this.torrentsUrl = clean + "/torrents";
        this.streamUrl = clean + "/stream/stream";
        this.healthUrl = clean + "/echo";

        String u = username == null ? "" : username.trim();
        String pw = password == null ? "" : password;
        if (!u.isEmpty()) {
            String raw = u + ":" + pw;
            this.basicAuthorization = "Basic " + Base64.encodeToString(
                    raw.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    Base64.NO_WRAP
            );
        } else {
            this.basicAuthorization = "";
        }

        this.torrentProfile = profile == null || profile.trim().isEmpty()
                ? StreamixSettings.PROFILE_DEFAULT
                : profile.trim();
    }

    public String getBaseUrl() {
        return baseUrl;
    }


    private static String privateUsernameFor(
            Context context,
            String configuredBaseUrl) {

        if (
                context == null
                        ||
                !isConfiguredPrivateServer(
                        context,
                        configuredBaseUrl
                )
        ) {
            return "";
        }

        return StreamixSettings
                .getPrivateTorrServerUsername(
                        context
                );
    }


    private static String privatePasswordFor(
            Context context,
            String configuredBaseUrl) {

        if (
                context == null
                        ||
                !isConfiguredPrivateServer(
                        context,
                        configuredBaseUrl
                )
        ) {
            return "";
        }

        return SecureTokenStore
                .getPrivateServerPassword(
                        context
                );
    }


    private static boolean isConfiguredPrivateServer(
            Context context,
            String configuredBaseUrl) {

        if (context == null) {
            return false;
        }

        String expected =
                normalizeBaseUrlStatic(
                        StreamixSettings
                                .getPrivateTorrServerUrl(
                                        context
                                )
                );

        String actual =
                normalizeBaseUrlStatic(
                        configuredBaseUrl
                );

        return !expected.isEmpty()
                &&
                expected.equalsIgnoreCase(
                        actual
                );
    }


    private static String normalizeBaseUrlStatic(
            String input) {

        String clean =
                input == null
                        ?
                ""
                        :
                input.trim();

        while (clean.endsWith("/")) {
            clean =
                    clean.substring(
                            0,
                            clean.length() - 1
                    );
        }

        if (
                !clean.isEmpty()
                        &&
                !clean.startsWith("http://")
                        &&
                !clean.startsWith("https://")
        ) {
            clean =
                    "http://"
                            +
                    clean;
        }

        return clean;
    }


    // ================================================================
    // TIMEOUTS
    // ================================================================

    private static final int CONNECT_TIMEOUT_MS =
            1800;

    private static final int READ_TIMEOUT_MS =
            10000;

    private static final long SERVER_READY_TIMEOUT_MS =
            10000L;

    private static final long TORRENT_METADATA_TIMEOUT_MS =
            18000L;

    private static final long METADATA_POLL_DELAY_MS =
            250L;

    /*
     * Private / remote TorrServer waits are progress-aware.
     *
     * NO_PROGRESS:
     *   Only fails when the remote server has made no observable progress for
     *   this long. Any useful status/body change resets the timer.
     *
     * HARD_LIMIT:
     *   Emergency ceiling so a dead task can never survive forever.
     *
     * These are intentionally much larger than localhost values because a
     * private TorrServer may be behind a slow mobile link, VPS, RDP machine,
     * VPN or congested ISP route.
     */
    private static final long REMOTE_METADATA_NO_PROGRESS_TIMEOUT_MS =
            60000L;

    private static final long REMOTE_METADATA_HARD_LIMIT_MS =
            180000L;

    private static final long REMOTE_METADATA_POLL_DELAY_MS =
            900L;

    private static final int REMOTE_STATUS_CONNECT_TIMEOUT_MS =
            10000;

    private static final int REMOTE_STATUS_READ_TIMEOUT_MS =
            30000;


    // ================================================================
    // VIDEO EXTENSIONS
    // ================================================================

    private static final String[] VIDEO_EXTENSIONS = {
            ".mkv",
            ".mp4",
            ".m4v",
            ".avi",
            ".webm",
            ".mov",
            ".ts",
            ".m2ts",
            ".mts",
            ".mpg",
            ".mpeg",
            ".vob",
            ".wmv",
            ".flv"
    };


    // ================================================================
    // MEDIA CONTEXT
    // ================================================================

    public static final class MediaContext {

        public final String title;
        public final String mediaType;
        public final int season;
        public final int episode;
        public final String posterUrl;


        public MediaContext(
                String title,
                String mediaType,
                int season,
                int episode) {

            this(
                    title,
                    mediaType,
                    season,
                    episode,
                    ""
            );
        }


        public MediaContext(
                String title,
                String mediaType,
                int season,
                int episode,
                String posterUrl) {

            this.title =
                    safe(title);

            this.mediaType =
                    normalizeMediaType(
                            mediaType
                    );

            this.season =
                    Math.max(
                            0,
                            season
                    );

            this.episode =
                    Math.max(
                            0,
                            episode
                    );

            this.posterUrl =
                    safe(posterUrl).trim();
        }


        public boolean isSeries() {

            return "series".equals(
                    mediaType
            );
        }
    }


    // ================================================================
    // RESOLVED TORRENT
    // ================================================================

    public static final class ResolvedTorrent {

        private final String hash;
        private final int fileId;
        private final String fileName;
        private final String filePath;
        private final long fileSize;
        private final String playbackUrl;
        private final String torrentLink;
        private final String serverBaseUrl;


        private ResolvedTorrent(
                String hash,
                int fileId,
                String fileName,
                String filePath,
                long fileSize,
                String playbackUrl,
                String torrentLink,
                String serverBaseUrl) {

            this.hash =
                    safe(hash)
                            .toLowerCase(
                                    Locale.US
                            );

            this.fileId =
                    fileId;

            this.fileName =
                    safe(fileName);

            this.filePath =
                    safe(filePath);

            this.fileSize =
                    Math.max(
                            0L,
                            fileSize
                    );

            this.playbackUrl =
                    safe(playbackUrl);

            this.torrentLink =
                    safe(torrentLink);

            this.serverBaseUrl =
                    safe(serverBaseUrl);
        }


        public String getHash() {
            return hash;
        }


        public int getFileId() {
            return fileId;
        }


        public String getFileName() {
            return fileName;
        }


        public String getFilePath() {
            return filePath;
        }


        public long getFileSize() {
            return fileSize;
        }


        public String getPlaybackUrl() {
            return playbackUrl;
        }


        public String getTorrentLink() {
            return torrentLink;
        }

        public String getServerBaseUrl() {
            return serverBaseUrl;
        }
    }


    // ================================================================
    // TORRENT FILE
    // ================================================================

    private static final class TorrentFile {

        final int id;
        final String path;
        final String name;
        final long length;


        TorrentFile(
                int id,
                String path,
                long length) {

            this.id =
                    id;

            this.path =
                    safe(path);

            this.name =
                    basename(
                            path
                    );

            this.length =
                    Math.max(
                            0L,
                            length
                    );
        }
    }


    // ================================================================
    // RESOLVE
    // ================================================================

    public ResolvedTorrent resolve(
            StreamSource source,
            MediaContext context)
            throws Exception {

        throwIfCancelled();


        if (source == null) {

            throw new Exception(
                    "No playback source was selected."
            );
        }


        if (!source.isTorrent()) {

            throw new Exception(
                    "The selected source is not a torrent."
            );
        }


        String infoHash =
                source.getInfoHash()
                        .trim()
                        .toLowerCase(
                                Locale.US
                        );


        if (infoHash.isEmpty()) {

            throw new Exception(
                    "The selected torrent has no info hash."
            );
        }


        final boolean remoteServer =
                isRemoteServer();


        /*
         * IMPORTANT:
         *
         * The old gate used an 800 ms /echo probe repeatedly before ANY
         * torrent API request was allowed to run.
         *
         * That is correct for 127.0.0.1, but wrong for a private remote
         * TorrServer. A remote server can be perfectly healthy and still take
         * >800 ms to answer because of Internet latency, Windows scheduling,
         * VPN/RDP routing, etc.
         *
         * In that case Streamix used the whole 10 second readiness window and
         * cancelled before POST /torrents or /stream?...&stat ever happened.
         *
         * This exactly explains:
         *   Settings: Online / API ready
         *   Details: source taking too long
         *   Private TorrServer UI: no new Titanic
         *
         * For a remote server the real TorrServer API request itself is the
         * readiness test, so do not put a localhost-style /echo gate in front
         * of it.
         */
        if (
                !remoteServer
                        &&
                !waitForServerReady(
                        SERVER_READY_TIMEOUT_MS
                )
        ) {

            throw new Exception(
                    "Bundled TorrServer is not ready."
            );
        }


        String torrentLink =
                buildTorrentLink(
                        source,
                        context
                );


        JSONObject torrent =
                null;

        JSONObject status =
                null;

        String hash =
                infoHash;


        if (remoteServer) {

            /*
             * PRIVATE / REMOTE FAST PATH
             *
             * Older Matrix builds and remote servers are most compatible with
             * the long-standing /stream endpoint:
             *
             *   /stream/name?link=<magnet>&stat
             *
             * That call both loads the torrent and waits for metadata, so it
             * avoids:
             *
             *   /echo -> action=get -> action=add -> stat
             *
             * over a high-latency Internet connection.
             *
             * It also matches the API route used by the original working
             * Streamix proof-of-concept.
             */
            Log.i(
                    TAG,
                    "REMOTE_TORRSERVER_METADATA_FAST_PATH server="
                            +
                    baseUrl
            );


            Exception directStatError =
                    null;


            try {

                status =
                        waitForTorrentMetadata(
                                "",
                                torrentLink
                        );

            } catch (Exception error) {

                directStatError =
                        error;


                Log.w(
                        TAG,
                        "REMOTE_TORRSERVER_STAT_FAILED server="
                                +
                        baseUrl
                                +
                        " error="
                                +
                        safeErrorMessage(
                                error
                        )
                );
            }


            /*
             * Compatibility fallback:
             * If this private Matrix build refuses magnet+stat, use the
             * /torrents registration ladder added in Stage 13.6.
             */
            if (
                    status == null
                            ||
                    !hasFiles(
                            status
                    )
            ) {

                torrent =
                        getTorrent(
                                infoHash
                        );


                if (torrent == null) {

                    try {

                        torrent =
                                addTorrent(
                                        torrentLink,
                                        context,
                                        source
                                );

                    } catch (Exception addError) {

                        if (directStatError != null) {

                            throw new Exception(
                                    "Private TorrServer could not prepare this torrent. "
                                            +
                                    "Direct metadata request: "
                                            +
                                    safeErrorMessage(
                                            directStatError
                                    )
                                            +
                                    " Registration fallback: "
                                            +
                                    safeErrorMessage(
                                            addError
                                    )
                            );
                        }


                        throw addError;
                    }
                }


                String registeredHash =
                        extractHash(
                                torrent
                        );


                if (!registeredHash.isEmpty()) {
                    hash =
                            registeredHash;
                }


                if (
                        torrent != null
                                &&
                        hasFiles(
                                torrent
                        )
                ) {

                    status =
                            torrent;

                } else {

                    status =
                            waitForTorrentMetadata(
                                    hash,
                                    torrentLink
                            );
                }
            }

        } else {

            /*
             * Bundled localhost path. Keep the existing DB-aware registration
             * behavior because it is fast locally and already proven stable.
             */
            torrent =
                    getTorrent(
                            infoHash
                    );


            if (torrent == null) {

                torrent =
                        addTorrent(
                                torrentLink,
                                context,
                                source
                        );
            }


            String registeredHash =
                    extractHash(
                            torrent
                    );


            if (!registeredHash.isEmpty()) {

                hash =
                        registeredHash;
            }


            if (
                    torrent != null
                            &&
                    hasFiles(
                            torrent
                    )
            ) {

                status =
                        torrent;

            } else {

                status =
                        waitForTorrentMetadata(
                                hash,
                                torrentLink
                        );
            }
        }


        String statusHash =
                extractHash(
                        status
                );


        if (!statusHash.isEmpty()) {

            hash =
                    statusHash;
        }


        if (hash.isEmpty()) {

            hash =
                    infoHash;
        }


        /*
         * TorrServer may already have loaded this hash through the fast
         * /stream?...&stat route or from a previous session. In that case the
         * normal action=add body is never sent, so apply title/category/poster
         * metadata explicitly after the hash is known.
         *
         * This is best-effort presentation metadata only. A failure here must
         * never make an otherwise playable stream fail.
         */
        applyTorrentPresentation(
                hash,
                context
        );


        List<TorrentFile> files =
                parseFiles(
                        status
                );


        if (files.isEmpty()) {

            throw new Exception(
                    (
                    remoteServer
                            ?
                    "Private TorrServer"
                            :
                    "TorrServer"
                    )
                            +
                    " returned no files for this torrent."
            );
        }


        TorrentFile selected =
                selectFile(
                        files,
                        source,
                        context
                );


        if (selected == null) {

            throw new Exception(
                    "No playable video file was found in this torrent."
            );
        }


        /*
         * PRIVATE SERVER:
         *
         * Prefer the oldest and widest-compatible TorrServer playback route.
         * Matrix 142.x and newer support /stream?...&play. This is also the
         * exact route used by the original proof-of-concept.
         *
         * BUNDLED SERVER:
         * Keep /play/hash/id because Matrix.144.1 is already proven there.
         */
        String playbackUrl;


        if (remoteServer) {

            String displayName =
                    !selected.name.isEmpty()
                            ?
                    selected.name
                            :
                    "stream";


            playbackUrl =
                    baseUrl
                            +
                    "/stream/"
                            +
                    Uri.encode(
                            displayName
                    )
                            +
                    "?link="
                            +
                    Uri.encode(
                            hash
                    )
                            +
                    "&index="
                            +
                    selected.id
                            +
                    "&play";

        } else {

            playbackUrl =
                    baseUrl
                            +
                    "/play/"
                            +
                    Uri.encode(
                            hash
                    )
                            +
                    "/"
                            +
                    selected.id;
        }


        Log.i(
                TAG,
                "TORRSERVER_RESOLVED server="
                        +
                baseUrl
                        +
                " remote="
                        +
                remoteServer
                        +
                " hash="
                        +
                hash
                        +
                " fileId="
                        +
                selected.id
                        +
                " file="
                        +
                selected.name
        );


        return new ResolvedTorrent(
                hash,
                selected.id,
                selected.name,
                selected.path,
                selected.length,
                playbackUrl,
                torrentLink,
                baseUrl
        );
    }


    // ================================================================
    // PRELOAD
    // ================================================================

    /**
     * Starts TorrServer's own preload operation.
     *
     * This method blocks until TorrServer finishes/cancels the preload,
     * therefore call it only from a worker thread.
     */
    public void preload(
            ResolvedTorrent torrent)
            throws Exception {

        if (torrent == null) {
            return;
        }


        if (torrent.getHash().isEmpty()) {
            return;
        }


        String displayName =
                torrent.getFileName()
                        .isEmpty()
                        ?
                "stream"
                        :
                torrent.getFileName();


        String address =
                baseUrl
                        +
                "/stream/"
                        +
                Uri.encode(
                        displayName
                )
                        +
                "?link="
                        +
                Uri.encode(
                        torrent.getHash()
                )
                        +
                "&index="
                        +
                torrent.getFileId()
                        +
                "&preload=1";


        HttpURLConnection connection =
                null;


        try {

            connection =
                    openGet(
                            address,
                            2500,
                            120000
                    );


            int code =
                    connection.getResponseCode();


            /*
             * TorrServer may return a short JSON/stat body or no useful
             * body here. We only need to force the request to execute.
             */
            if (
                    code < 200
                            ||
                    code >= 500
            ) {

                throw new Exception(
                        "TorrServer preload returned HTTP "
                                +
                        code
                );
            }


            drainQuietly(
                    connection
            );

        } finally {

            if (connection != null) {

                connection.disconnect();
            }
        }
    }



    // ================================================================
    // STARTUP READINESS GATE
    // ================================================================

    /*
     * Stage 7.1:
     *
     * The first Stage 7 gate asked for too much data with a 5 second
     * socket-read timeout. A healthy torrent that needed a little time
     * to connect to peers could therefore fail with raw "Read timed out".
     *
     * We now use a smaller warm target, retry within one overall window,
     * and accept a source once it has proved that real video bytes can
     * reach localhost.
     */
    public static final int DEFAULT_STARTUP_TARGET_BYTES =
            256 * 1024;

    public static final int MINIMUM_STARTUP_BYTES =
            64 * 1024;

    public static final long DEFAULT_STARTUP_WARM_TIMEOUT_MS =
            20000L;

    private static final int STARTUP_PROBE_READ_TIMEOUT_MS =
            8000;

    private static final long STARTUP_PROBE_RETRY_DELAY_MS =
            250L;


    public long warmForPlayback(
            ResolvedTorrent torrent)
            throws Exception {

        int targetBytes = DEFAULT_STARTUP_TARGET_BYTES;
        long timeoutMs = DEFAULT_STARTUP_WARM_TIMEOUT_MS;

        /*
         * The profile is intentionally applied only to Streamix startup
         * aggressiveness here. We do not mutate TorrServer /settings while
         * active torrents exist because that can interrupt playback.
         */
        if (StreamixSettings.PROFILE_SOFT.equals(torrentProfile)) {
            targetBytes = 128 * 1024;
            timeoutMs = 24000L;
        } else if (StreamixSettings.PROFILE_FAST.equals(torrentProfile)) {
            targetBytes = 192 * 1024;
            timeoutMs = 18000L;
        } else if (StreamixSettings.PROFILE_ULTRA_FAST.equals(torrentProfile)) {
            targetBytes = 96 * 1024;
            timeoutMs = 14000L;
        }

        return warmForPlayback(
                torrent,
                targetBytes,
                timeoutMs
        );
    }


    /**
     * Proves that TorrServer can actually deliver beginning-of-file bytes.
     *
     * Unlike Stage 7, a single socket timeout no longer immediately fails
     * the source. Streamix reconnects to localhost and gives TorrServer the
     * remainder of the overall startup window to obtain pieces from peers.
     */
    public long warmForPlayback(
            ResolvedTorrent torrent,
            int targetBytes,
            long maxWaitMs)
            throws Exception {

        if (torrent == null) {

            throw new Exception(
                    "No resolved torrent is available for startup warmup."
            );
        }


        /*
         * Do not make a remote/private server download video bytes to Android
         * merely to prove that Android can later download the same bytes again.
         *
         * That warm gate was designed for the bundled localhost engine. On a
         * private server it adds a second Internet round trip before Media3 or
         * the external player is even opened, and it can turn a healthy remote
         * source into a false timeout.
         *
         * For a private server, successful torrent metadata + file selection is
         * enough. The actual player becomes the first byte consumer.
         */
        if (isRemoteServer()) {

            Log.i(
                    TAG,
                    "REMOTE_TORRSERVER_SKIP_CLIENT_WARMUP server="
                            +
                    baseUrl
            );

            return 0L;
        }


        String address =
                safe(
                        torrent.getPlaybackUrl()
                ).trim();


        if (address.isEmpty()) {

            throw new Exception(
                    "The local playback URL is empty."
            );
        }


        int requestedBytes =
                Math.max(
                        MINIMUM_STARTUP_BYTES,
                        targetBytes
                );


        long overallTimeout =
                Math.max(
                        8000L,
                        maxWaitMs
                );


        long deadline =
                System.currentTimeMillis()
                        +
                overallTimeout;


        long bestReceived =
                0L;


        Exception lastError =
                null;


        while (
                System.currentTimeMillis()
                        <
                deadline
        ) {

            HttpURLConnection connection =
                    null;

            InputStream input =
                    null;


            long received =
                    0L;


            try {

                long remaining =
                        deadline
                                -
                        System.currentTimeMillis();


                if (remaining <= 0L) {
                    break;
                }


                URL url =
                        new URL(
                                address
                        );


                connection =
                        (HttpURLConnection)
                                url.openConnection();


                connection.setConnectTimeout(
                        3000
                );


                int readTimeout =
                        (int) Math.max(
                                1500L,
                                Math.min(
                                        STARTUP_PROBE_READ_TIMEOUT_MS,
                                        remaining
                                )
                        );


                connection.setReadTimeout(
                        readTimeout
                );


                connection.setInstanceFollowRedirects(
                        true
                );


                connection.setRequestMethod(
                        "GET"
                );


                connection.setRequestProperty(
                        "Range",
                        "bytes=0-"
                                +
                        (requestedBytes - 1)
                );


                connection.setRequestProperty(
                        "Accept",
                        "*/*"
                );


                connection.setRequestProperty(
                        "Connection",
                        "close"
                );


                connection.setRequestProperty(
                        "User-Agent",
                        "Streamix-Android-StartupWarmup"
                );


                if (!basicAuthorization.isEmpty()) {
                    connection.setRequestProperty(
                            "Authorization",
                            basicAuthorization
                    );
                }


                int code =
                        connection.getResponseCode();


                if (
                        code != HttpURLConnection.HTTP_OK
                                &&
                        code != HttpURLConnection.HTTP_PARTIAL
                ) {

                    lastError =
                            new Exception(
                                    "Local startup probe returned HTTP "
                                            +
                                    code
                            );


                    sleepQuietly(
                            STARTUP_PROBE_RETRY_DELAY_MS
                    );


                    continue;
                }


                input =
                        connection.getInputStream();


                byte[] buffer =
                        new byte[16 * 1024];


                while (
                        received
                                <
                        requestedBytes
                                &&
                        System.currentTimeMillis()
                                <
                        deadline
                ) {

                    int wanted =
                            (int) Math.min(
                                    buffer.length,
                                    requestedBytes
                                            -
                                    received
                            );


                    int read =
                            input.read(
                                    buffer,
                                    0,
                                    wanted
                            );


                    if (read < 0) {
                        break;
                    }


                    if (read == 0) {
                        continue;
                    }


                    received +=
                            read;


                    if (
                            received
                                    >
                            bestReceived
                    ) {

                        bestReceived =
                                received;
                    }
                }


                /*
                 * Ideal path: enough bytes to give Media3 a head start.
                 */
                if (
                        received
                                >=
                        requestedBytes
                ) {

                    return received;
                }


                /*
                 * If the connection stopped after delivering a meaningful
                 * amount of real data, that is already enough proof that
                 * the source is alive. Media3 can begin while TorrServer's
                 * background preload continues.
                 */
                if (
                        received
                                >=
                        MINIMUM_STARTUP_BYTES
                ) {

                    return received;
                }

            } catch (
                    java.net.SocketTimeoutException timeout
            ) {

                lastError =
                        timeout;


                /*
                 * Important: do not surface "Read timed out" merely because
                 * one probe paused. If this attempt already delivered useful
                 * bytes, accept it. Otherwise reconnect and retry.
                 */
                if (
                        received
                                >=
                        MINIMUM_STARTUP_BYTES
                ) {

                    return received;
                }


                if (
                        received
                                >
                        bestReceived
                ) {

                    bestReceived =
                            received;
                }

            } catch (Exception error) {

                lastError =
                        error;


                if (
                        received
                                >=
                        MINIMUM_STARTUP_BYTES
                ) {

                    return received;
                }


                if (
                        received
                                >
                        bestReceived
                ) {

                    bestReceived =
                            received;
                }

            } finally {

                if (input != null) {

                    try {

                        input.close();

                    } catch (Exception ignored) {
                    }
                }


                if (connection != null) {

                    connection.disconnect();
                }
            }


            if (
                    System.currentTimeMillis()
                            <
                    deadline
            ) {

                sleepQuietly(
                        STARTUP_PROBE_RETRY_DELAY_MS
                );
            }
        }


        if (
                bestReceived
                        >=
                MINIMUM_STARTUP_BYTES
        ) {

            return bestReceived;
        }


        String suffix =
                "";


        if (
                lastError != null
                        &&
                lastError.getMessage() != null
                        &&
                !lastError.getMessage()
                        .trim()
                        .isEmpty()
        ) {

            suffix =
                    " Last probe: "
                            +
                    lastError.getMessage()
                            .trim();
        }


        throw new Exception(
                "This torrent source is taking too long to start. "
                        +
                "Streamix will try another source."
                        +
                suffix
        );
    }


    // ================================================================
    // TORRSERVER PRESENTATION METADATA
    // ================================================================

    private void applyTorrentPresentation(
            String hash,
            MediaContext context) {

        if (
                context == null
                        ||
                !isHttpPosterUrl(
                        context.posterUrl
                )
        ) {
            return;
        }

        String normalizedHash =
                safe(hash)
                        .trim()
                        .toLowerCase(
                                Locale.US
                        );

        if (normalizedHash.isEmpty()) {
            return;
        }

        try {

            JSONObject body =
                    new JSONObject();

            body.put(
                    "action",
                    "set"
            );

            body.put(
                    "hash",
                    normalizedHash
            );

            body.put(
                    "title",
                    safe(
                            context.title
                    )
            );

            body.put(
                    "poster",
                    context.posterUrl
            );

            body.put(
                    "category",
                    safe(
                            context.mediaType
                    )
            );

            HttpResult result =
                    postJson(
                            torrentsUrl,
                            body,
                            isRemoteServer()
                                    ?
                            4500
                                    :
                            1800,
                            isRemoteServer()
                                    ?
                            12000
                                    :
                            5000
                    );

            if (
                    result.code >= 200
                            &&
                    result.code < 300
            ) {

                Log.i(
                        TAG,
                        "TORRENT_PRESENTATION_UPDATED hash="
                                +
                        normalizedHash
                                +
                        " poster=yes"
                );

            } else {

                Log.w(
                        TAG,
                        "TORRENT_PRESENTATION_UPDATE_FAILED hash="
                                +
                        normalizedHash
                                +
                        " http="
                                +
                        result.code
                );
            }

        } catch (Exception error) {

            Log.w(
                    TAG,
                    "TORRENT_PRESENTATION_UPDATE_FAILED hash="
                            +
                    normalizedHash
                            +
                    " error="
                            +
                    safeErrorMessage(
                            error
                    )
            );
        }
    }


    private static boolean isHttpPosterUrl(
            String value) {

        String url =
                safe(value)
                        .trim()
                        .toLowerCase(
                                Locale.US
                        );

        return url.startsWith(
                "http://"
        )
                ||
        url.startsWith(
                "https://"
        );
    }


    // ================================================================
    // DROP / RELEASE
    // ================================================================

    /**
     * Disconnects the torrent from TorrServer without saving it.
     *
     * Used for speculative DetailsActivity preloads when the user leaves
     * the title without playing it.
     */
    public void drop(
            String hash) {

        String normalized =
                safe(hash)
                        .trim()
                        .toLowerCase(
                                Locale.US
                        );


        if (normalized.isEmpty()) {
            return;
        }


        try {

            JSONObject body =
                    new JSONObject();

            body.put(
                    "action",
                    "drop"
            );

            body.put(
                    "hash",
                    normalized
            );


            postJson(
                    torrentsUrl,
                    body,
                    2000,
                    5000
            );

        } catch (Exception ignored) {
        }
    }


    // ================================================================
    // CAPABILITY PROBE
    // ================================================================

    public static final class ServerProbe {

        private final boolean online;
        private final boolean apiReady;
        private final int apiHttpCode;
        private final long latencyMs;
        private final String message;

        ServerProbe(
                boolean online,
                boolean apiReady,
                int apiHttpCode,
                long latencyMs,
                String message) {

            this.online =
                    online;

            this.apiReady =
                    apiReady;

            this.apiHttpCode =
                    apiHttpCode;

            this.latencyMs =
                    Math.max(
                            0L,
                            latencyMs
                    );

            this.message =
                    safe(message);
        }

        public boolean isOnline() {
            return online;
        }

        public boolean isApiReady() {
            return apiReady;
        }

        public int getApiHttpCode() {
            return apiHttpCode;
        }

        public long getLatencyMs() {
            return latencyMs;
        }

        public String getMessage() {
            return message;
        }
    }


    /**
     * Non-destructive private/local TorrServer check.
     *
     * /echo proves network reachability.
     * /torrents action=list proves the actual JSON API and Basic Auth work.
     *
     * It deliberately DOES NOT add a test torrent.
     */
    public ServerProbe probeCapabilities() {

        long started =
                System.currentTimeMillis();

        HttpURLConnection echo =
                null;

        try {

            echo =
                    openGet(
                            healthUrl,
                            1800,
                            1800
                    );

            int echoCode =
                    echo.getResponseCode();

            if (
                    echoCode < 200
                            ||
                    echoCode >= 500
            ) {

                return new ServerProbe(
                        false,
                        false,
                        echoCode,
                        System.currentTimeMillis() - started,
                        "Echo returned HTTP "
                                +
                        echoCode
                );
            }

        } catch (Exception error) {

            return new ServerProbe(
                    false,
                    false,
                    0,
                    System.currentTimeMillis() - started,
                    safeErrorMessage(
                            error
                    )
            );

        } finally {

            if (echo != null) {
                echo.disconnect();
            }
        }


        try {

            JSONObject body =
                    new JSONObject();

            body.put(
                    "action",
                    "list"
            );

            HttpResult result =
                    postJson(
                            torrentsUrl,
                            body,
                            2200,
                            4500
                    );

            long latency =
                    System.currentTimeMillis()
                            -
                    started;

            if (
                    result.code >= 200
                            &&
                    result.code < 300
            ) {

                return new ServerProbe(
                        true,
                        true,
                        result.code,
                        latency,
                        "API ready"
                );
            }

            return new ServerProbe(
                    true,
                    false,
                    result.code,
                    latency,
                    compactResponse(
                            result.body
                    )
            );

        } catch (Exception error) {

            return new ServerProbe(
                    true,
                    false,
                    0,
                    System.currentTimeMillis() - started,
                    safeErrorMessage(
                            error
                    )
            );
        }
    }


    // ================================================================
    // HEALTH
    // ================================================================

    public boolean isServerReady() {

        HttpURLConnection connection =
                null;


        try {

            connection =
                    openGet(
                            healthUrl,
                            800,
                            800
                    );


            int code =
                    connection.getResponseCode();


            return code >= 200
                    &&
            code < 500;

        } catch (Exception ignored) {

            return false;

        } finally {

            if (connection != null) {

                connection.disconnect();
            }
        }
    }


    private boolean waitForServerReady(
            long timeoutMs) {

        long deadline =
                System.currentTimeMillis()
                        +
                timeoutMs;


        while (
                System.currentTimeMillis()
                        <=
                deadline
        ) {

            if (isServerReady()) {
                return true;
            }


            sleepQuietly(
                    200L
            );
        }


        return false;
    }


    // ================================================================
    // TORRENT REGISTRATION
    // ================================================================

    private JSONObject getTorrent(
            String hash) {

        try {

            JSONObject body =
                    new JSONObject();

            body.put(
                    "action",
                    "get"
            );

            body.put(
                    "hash",
                    hash
            );


            HttpResult result =
                    postJson(
                            torrentsUrl,
                            body,
                            isRemoteServer()
                                    ?
                            4500
                                    :
                            1800,
                            isRemoteServer()
                                    ?
                            12000
                                    :
                            6000
                    );


            if (
                    result.code == 404
                            ||
                    result.body.trim()
                            .isEmpty()
            ) {

                return null;
            }


            if (
                    result.code < 200
                            ||
                    result.code >= 300
            ) {

                return null;
            }


            return firstObject(
                    result.body
            );

        } catch (Exception ignored) {

            return null;
        }
    }


    private JSONObject addTorrent(
            String torrentLink,
            MediaContext context,
            StreamSource source)
            throws Exception {

        throwIfCancelled();


        String infoHash =
                source != null
                        ?
                safe(
                        source.getInfoHash()
                ).toLowerCase(
                        Locale.US
                )
                        :
                "";

        /*
         * TorrServer's REST API accepts link as:
         * - full magnet
         * - a plain info hash
         * - another torrent URL
         *
         * Some remote/older Matrix builds are less tolerant of large magnets
         * containing many tracker parameters. The bundled build accepts the
         * complete magnet, so keep that as the first and best attempt.
         *
         * Private-server compatibility order:
         * 1. complete Streamix magnet
         * 2. minimal magnet (xt + dn, no tracker list)
         * 3. plain info hash
         */
        Set<String> candidates =
                new LinkedHashSet<String>();

        String full =
                safe(
                        torrentLink
                );

        if (!full.isEmpty()) {
            candidates.add(
                    full
            );
        }

        String minimal =
                buildMinimalTorrentLink(
                        source,
                        context
                );

        if (!minimal.isEmpty()) {
            candidates.add(
                    minimal
            );
        }

        if (!infoHash.isEmpty()) {
            candidates.add(
                    infoHash
            );
        }


        HttpResult lastFailure =
                null;

        int attempt =
                0;


        for (String candidate : candidates) {

            attempt++;

            JSONObject body =
                    buildAddTorrentBody(
                            candidate,
                            context,
                            source
                    );

            Log.i(
                    TAG,
                    "TORRENT_ADD attempt="
                            +
                    attempt
                            +
                    " server="
                            +
                    baseUrl
                            +
                    " linkType="
                            +
                    describeTorrentLink(
                            candidate
                    )
            );


            HttpResult result;

            try {

                result =
                        postJson(
                                torrentsUrl,
                                body,
                                isRemoteServer()
                                        ?
                                5000
                                        :
                                3000,
                                isRemoteServer()
                                        ?
                                22000
                                        :
                                15000
                        );

            } catch (Exception transportError) {

                Log.w(
                        TAG,
                        "TORRENT_ADD transport failure attempt="
                                +
                        attempt
                                +
                        " server="
                                +
                        baseUrl
                                +
                        " error="
                                +
                        safeErrorMessage(
                                transportError
                        )
                );

                /*
                 * A remote connection can disappear after TorrServer accepted
                 * the add request but before Android received its response.
                 * Always verify by hash before treating that as failure.
                 */
                JSONObject afterTransport =
                        getTorrent(
                                infoHash
                        );

                if (afterTransport != null) {
                    return afterTransport;
                }

                lastFailure =
                        new HttpResult(
                                0,
                                safeErrorMessage(
                                        transportError
                                )
                        );

                continue;
            }


            if (
                    result.code >= 200
                            &&
                    result.code < 300
            ) {

                JSONObject object =
                        firstObject(
                                result.body
                        );

                if (object == null) {

                    object =
                            getTorrent(
                                    infoHash
                            );
                }

                if (object == null) {

                    object =
                            new JSONObject();

                    object.put(
                            "hash",
                            infoHash
                    );
                }

                Log.i(
                        TAG,
                        "TORRENT_ADD success attempt="
                                +
                        attempt
                                +
                        " server="
                                +
                        baseUrl
                );

                return object;
            }


            lastFailure =
                    result;


            Log.w(
                    TAG,
                    "TORRENT_ADD rejected attempt="
                            +
                    attempt
                            +
                    " server="
                            +
                    baseUrl
                            +
                    " http="
                            +
                    result.code
                            +
                    " response="
                            +
                    compactResponse(
                            result.body
                    )
            );


            /*
             * The request may still have resulted in a loaded torrent on
             * certain builds. Reuse it instead of sending the same torrent
             * twice.
             */
            JSONObject existing =
                    getTorrent(
                            infoHash
                    );

            if (existing != null) {
                return existing;
            }


            /*
             * Authentication/permission failures will not be fixed by changing
             * the magnet representation.
             */
            if (
                    result.code == 401
                            ||
                    result.code == 403
            ) {
                break;
            }


            sleepQuietly(
                    160L
            );
        }


        JSONObject finalExisting =
                getTorrent(
                        infoHash
                );

        if (finalExisting != null) {
            return finalExisting;
        }


        throw new Exception(
                buildRegistrationFailureMessage(
                        lastFailure,
                        Math.max(
                                1,
                                attempt
                        )
                )
        );
    }


    private JSONObject buildAddTorrentBody(
            String candidate,
            MediaContext context,
            StreamSource source)
            throws Exception {

        JSONObject body =
                new JSONObject();

        body.put(
                "action",
                "add"
        );

        body.put(
                "link",
                candidate
        );

        body.put(
                "title",
                context != null
                        &&
                !context.title.isEmpty()
                        ?
                context.title
                        :
                source != null
                        ?
                source.getDisplayTitle()
                        :
                ""
        );

        body.put(
                "category",
                context != null
                        ?
                context.mediaType
                        :
                ""
        );

        if (
                context != null
                        &&
                isHttpPosterUrl(
                        context.posterUrl
                )
        ) {
            body.put(
                    "poster",
                    context.posterUrl
            );
        }

        /*
         * Details-page preparation remains temporary. RecentTorrentStore
         * promotes a torrent into the DB only after a player actually claims
         * it.
         */
        body.put(
                "save_to_db",
                false
        );

        return body;
    }


    private String buildMinimalTorrentLink(
            StreamSource source,
            MediaContext context) {

        if (source == null) {
            return "";
        }

        String infoHash =
                safe(
                        source.getInfoHash()
                );

        if (infoHash.isEmpty()) {
            return "";
        }

        StringBuilder magnet =
                new StringBuilder();

        magnet.append(
                "magnet:?xt=urn:btih:"
        );

        magnet.append(
                Uri.encode(
                        infoHash
                )
        );


        String displayName =
                !safe(
                        source.getFilename()
                ).isEmpty()
                        ?
                safe(
                        source.getFilename()
                )
                        :
                context != null
                        ?
                safe(
                        context.title
                )
                        :
                safe(
                        source.getDisplayTitle()
                );


        if (!displayName.isEmpty()) {

            magnet.append(
                    "&dn="
            );

            magnet.append(
                    Uri.encode(
                            displayName
                    )
            );
        }


        return magnet.toString();
    }


    private String buildRegistrationFailureMessage(
            HttpResult result,
            int attempts) {

        String prefix =
                isPrivateLookingBaseUrl()
                        ?
                "Private TorrServer could not register this torrent."
                        :
                "TorrServer could not register this torrent.";

        if (result == null) {

            return prefix
                    +
                    " No response was received after "
                    +
                    attempts
                    +
                    (
                    attempts == 1
                            ?
                    " attempt."
                            :
                    " attempts."
                    );
        }


        if (result.code == 401) {

            return prefix
                    +
                    " HTTP 401 Unauthorized. Check the private server username and password.";
        }


        if (result.code == 403) {

            return prefix
                    +
                    " HTTP 403 Forbidden. The server is reachable but does not allow this API action.";
        }


        String response =
                compactResponse(
                        result.body
                );


        String message =
                prefix
                        +
                (
                result.code > 0
                        ?
                " HTTP "
                        +
                result.code
                        +
                "."
                        :
                ""
                );


        if (!response.isEmpty()) {

            message +=
                    " Server response: "
                            +
                    response;
        }


        if (attempts > 1) {

            message +=
                    " Streamix also tried a minimal magnet and the plain info hash.";
        }


        return message;
    }


    private boolean isRemoteServer() {

        String lower =
                baseUrl.toLowerCase(
                        Locale.US
                );

        return !lower.contains(
                "127.0.0.1"
        )
                &&
                !lower.contains(
                "localhost"
        );
    }


    private boolean isPrivateLookingBaseUrl() {

        return isRemoteServer();
    }


    /*
     * Kept below as a separate method name because registration diagnostics
     * use the wording "Private TorrServer".
     */
    private static String describeTorrentLink(
            String value) {

        String clean =
                safe(
                        value
                );

        if (
                clean.startsWith(
                        "magnet:"
                )
        ) {

            return clean.contains(
                    "&tr="
            )
                    ?
            "full-magnet"
                    :
            "minimal-magnet";
        }

        if (
                clean.matches(
                        "(?i)^[a-f0-9]{40}$"
                )
        ) {
            return "info-hash";
        }

        return "link";
    }


    private static String compactResponse(
            String value) {

        String clean =
                safe(
                        value
                )
                        .replace(
                                '\n',
                                ' '
                        )
                        .replace(
                                '\r',
                                ' '
                        )
                        .replaceAll(
                                "\\s+",
                                " "
                        );

        /*
         * Avoid dumping an entire HTML proxy error page into the UI.
         */
        if (clean.length() > 260) {

            clean =
                    clean.substring(
                            0,
                            260
                    )
                            +
                    "…";
        }

        return clean;
    }


    private static String safeErrorMessage(
            Throwable error) {

        if (error == null) {
            return "Unknown error";
        }

        String message =
                error.getMessage();

        if (
                message == null
                        ||
                message.trim().isEmpty()
        ) {
            return error.getClass()
                    .getSimpleName();
        }

        return message.trim();
    }


    // ================================================================
    // METADATA
    // ================================================================

    private JSONObject waitForTorrentMetadata(
            String hash,
            String fallbackLink)
            throws Exception {

        final boolean remote =
                isRemoteServer();


        if (!remote) {

            /*
             * Local bundled TorrServer remains intentionally aggressive.
             * 127.0.0.1 should not need Internet-sized waits.
             */
            long deadline =
                    System.currentTimeMillis()
                            +
                    TORRENT_METADATA_TIMEOUT_MS;


            Exception lastError =
                    null;


            while (
                    System.currentTimeMillis()
                            <=
                    deadline
            ) {

                throwIfCancelled();


                try {

                    JSONObject status =
                            getTorrentStatus(
                                    !safe(hash)
                                            .isEmpty()
                                            ?
                                    hash
                                            :
                                    fallbackLink
                            );


                    if (
                            status != null
                                    &&
                            hasFiles(
                                    status
                            )
                    ) {

                        return status;
                    }

                } catch (InterruptedException cancelled) {

                    throw cancelled;

                } catch (Exception error) {

                    lastError =
                            error;
                }


                sleepInterruptibly(
                        METADATA_POLL_DELAY_MS
                );
            }


            if (lastError != null) {

                throw new Exception(
                        "TorrServer did not provide torrent metadata in time: "
                                +
                        safe(
                                lastError.getMessage()
                        )
                );
            }


            throw new Exception(
                    "TorrServer did not provide torrent metadata in time."
            );
        }


        /*
         * PRIVATE / REMOTE PROGRESS-AWARE WAIT
         *
         * Do not assume a healthy remote server must answer in 10/20/26
         * seconds. We keep waiting while there is observable progress.
         *
         * The no-progress clock resets when:
         * - the server returns a new/different status body
         * - a hash appears/changes
         * - file metadata changes
         *
         * Socket timeouts are retryable and do NOT immediately kill the
         * preparation task.
         */
        final long startedAt =
                System.currentTimeMillis();

        long lastProgressAt =
                startedAt;

        String lastProgressSignature =
                "";

        Exception lastError =
                null;

        int consecutiveTransportErrors =
                0;

        int successfulPolls =
                0;


        Log.i(
                TAG,
                "REMOTE_METADATA_WAIT_BEGIN server="
                        +
                baseUrl
                        +
                " noProgressMs="
                        +
                REMOTE_METADATA_NO_PROGRESS_TIMEOUT_MS
                        +
                " hardLimitMs="
                        +
                REMOTE_METADATA_HARD_LIMIT_MS
        );


        while (true) {

            throwIfCancelled();


            long now =
                    System.currentTimeMillis();

            long totalElapsed =
                    now
                            -
                    startedAt;

            long idleElapsed =
                    now
                            -
                    lastProgressAt;


            if (
                    totalElapsed
                            >=
                    REMOTE_METADATA_HARD_LIMIT_MS
            ) {

                throw new Exception(
                        "Private TorrServer did not finish preparing this torrent after "
                                +
                        formatWaitDuration(
                                totalElapsed
                        )
                                +
                        ". The task was stopped by the emergency limit."
                                +
                        (
                        lastError != null
                                ?
                        " Last error: "
                                +
                        safeErrorMessage(
                                lastError
                        )
                                :
                        ""
                        )
                );
            }


            if (
                    idleElapsed
                            >=
                    REMOTE_METADATA_NO_PROGRESS_TIMEOUT_MS
            ) {

                throw new Exception(
                        "Private TorrServer made no preparation progress for "
                                +
                        formatWaitDuration(
                                idleElapsed
                        )
                                +
                        "."
                                +
                        (
                        lastError != null
                                ?
                        " Last error: "
                                +
                        safeErrorMessage(
                                lastError
                        )
                                :
                        ""
                        )
                );
            }


            try {

                JSONObject status =
                        getTorrentStatus(
                                !safe(hash)
                                        .isEmpty()
                                        ?
                                hash
                                        :
                                fallbackLink
                        );


                successfulPolls++;

                consecutiveTransportErrors =
                        0;


                if (
                        status != null
                                &&
                        hasFiles(
                                status
                        )
                ) {

                    Log.i(
                            TAG,
                            "REMOTE_METADATA_READY server="
                                    +
                            baseUrl
                                    +
                            " elapsedMs="
                                    +
                            (
                            System.currentTimeMillis()
                                    -
                            startedAt
                            )
                                    +
                            " polls="
                                    +
                            successfulPolls
                    );

                    return status;
                }


                String signature =
                        metadataProgressSignature(
                                status
                        );


                if (
                        !signature.isEmpty()
                                &&
                        !signature.equals(
                                lastProgressSignature
                        )
                ) {

                    lastProgressSignature =
                            signature;

                    lastProgressAt =
                            System.currentTimeMillis();


                    Log.i(
                            TAG,
                            "REMOTE_METADATA_PROGRESS server="
                                    +
                            baseUrl
                                    +
                            " elapsedMs="
                                    +
                            (
                            lastProgressAt
                                    -
                            startedAt
                            )
                                    +
                            " signature="
                                    +
                            compactLogValue(
                                    signature
                            )
                    );
                }

            } catch (InterruptedException cancelled) {

                throw cancelled;

            } catch (Exception error) {

                lastError =
                        error;

                consecutiveTransportErrors++;


                Log.w(
                        TAG,
                        "REMOTE_METADATA_RETRY server="
                                +
                        baseUrl
                                +
                        " transportErrors="
                                +
                        consecutiveTransportErrors
                                +
                        " elapsedMs="
                                +
                        (
                        System.currentTimeMillis()
                                -
                        startedAt
                        )
                                +
                        " error="
                                +
                        safeErrorMessage(
                                error
                        )
                );


                /*
                 * A single HTTP/socket timeout is not proof that TorrServer
                 * stopped working. Keep retrying until the no-progress timer
                 * or emergency ceiling actually expires.
                 */
            }


            sleepInterruptibly(
                    REMOTE_METADATA_POLL_DELAY_MS
            );
        }
    }


    private String metadataProgressSignature(
            JSONObject status) {

        if (status == null) {
            return "";
        }


        /*
         * TorrServer Matrix builds do not all expose exactly the same status
         * fields. Using the compact JSON representation lets Streamix notice
         * progress across versions without hard-coding one schema.
         *
         * We cap the text so an unexpectedly large status payload does not
         * become an expensive comparison.
         */
        String raw =
                status.toString();


        if (raw.length() > 4096) {
            raw =
                    raw.substring(
                            0,
                            4096
                    );
        }


        return Integer.toHexString(
                raw.hashCode()
        )
                +
        ":"
                +
        raw.length();
    }


    private static String compactLogValue(
            String value) {

        String clean =
                safe(
                        value
                );

        if (clean.length() > 96) {
            return clean.substring(
                    0,
                    96
            );
        }

        return clean;
    }


    private static String formatWaitDuration(
            long millis) {

        long seconds =
                Math.max(
                        1L,
                        millis / 1000L
                );


        if (seconds < 60L) {
            return seconds + " seconds";
        }


        long minutes =
                seconds / 60L;

        long remainder =
                seconds % 60L;


        return remainder > 0L
                ?
        minutes
                +
        "m "
                +
        remainder
                +
        "s"
                :
        minutes
                +
        " minutes";
    }


    private void sleepInterruptibly(
            long millis)
            throws Exception {

        throwIfCancelled();


        try {

            Thread.sleep(
                    Math.max(
                            1L,
                            millis
                    )
            );

        } catch (InterruptedException interrupted) {

            Thread.currentThread()
                    .interrupt();

            throw interrupted;
        }


        throwIfCancelled();
    }


    private JSONObject getTorrentStatus(
            String linkOrHash)
            throws Exception {

        String address =
                streamUrl
                        +
                "?link="
                        +
                Uri.encode(
                        linkOrHash
                )
                        +
                "&stat=1";


        HttpURLConnection connection =
                null;


        try {

            throwIfCancelled();


            connection =
                    openGet(
                            address,
                            isRemoteServer()
                                    ?
                            REMOTE_STATUS_CONNECT_TIMEOUT_MS
                                    :
                            1800,
                            isRemoteServer()
                                    ?
                            REMOTE_STATUS_READ_TIMEOUT_MS
                                    :
                            7000
                    );


            int code =
                    connection.getResponseCode();


            if (
                    code < 200
                            ||
                    code >= 300
            ) {

                String errorBody =
                        readResponse(
                                connection
                        );

                String compact =
                        compactResponse(
                                errorBody
                        );

                throw new Exception(
                        "Torrent status returned HTTP "
                                +
                        code
                                +
                        (
                        compact.isEmpty()
                                ?
                        ""
                                :
                        ". Server response: "
                                +
                        compact
                        )
                );
            }


            String body =
                    readResponse(
                            connection
                    );


            JSONObject object =
                    firstObject(
                            body
                    );


            if (object == null) {

                return new JSONObject();
            }


            return object;

        } finally {

            if (connection != null) {

                connection.disconnect();
            }
        }
    }


    // ================================================================
    // FILE SELECTION
    // ================================================================

    private List<TorrentFile> parseFiles(
            JSONObject status) {

        List<TorrentFile> result =
                new ArrayList<TorrentFile>();


        if (status == null) {
            return result;
        }


        JSONArray files =
                status.optJSONArray(
                        "file_stats"
                );


        if (files == null) {

            files =
                    status.optJSONArray(
                            "fileStats"
                    );
        }


        if (files == null) {
            return result;
        }


        for (
                int i = 0;
                i < files.length();
                i++
        ) {

            JSONObject item =
                    files.optJSONObject(
                            i
                    );


            if (item == null) {
                continue;
            }


            int id =
                    item.optInt(
                            "id",
                            i
                    );


            String path =
                    item.optString(
                            "path",
                            item.optString(
                                    "name",
                                    ""
                            )
                    );


            long length =
                    optLong(
                            item,
                            "length",
                            optLong(
                                    item,
                                    "size",
                                    0L
                            )
                    );


            result.add(
                    new TorrentFile(
                            id,
                            path,
                            length
                    )
            );
        }


        return result;
    }


    private TorrentFile selectFile(
            List<TorrentFile> files,
            StreamSource source,
            MediaContext context) {

        List<TorrentFile> videos =
                new ArrayList<TorrentFile>();


        for (
                TorrentFile file : files
        ) {

            if (
                    file != null
                            &&
                    isVideoFile(
                            file.name
                    )
            ) {

                videos.add(
                        file
                );
            }
        }


        if (videos.isEmpty()) {
            return null;
        }


        /*
         * 1. Exact filename/path match is safest for Torrentio season
         *    packs. It prevents a provider "fileIdx" from being treated
         *    as a TorrServer ID when those numbering schemes differ.
         */
        String providerFilename =
                safe(
                        source.getFilename()
                ).trim();


        if (!providerFilename.isEmpty()) {

            String normalizedWanted =
                    normalizePath(
                            providerFilename
                    );


            for (
                    TorrentFile file : videos
            ) {

                String normalizedPath =
                        normalizePath(
                                file.path
                        );


                String normalizedName =
                        normalizePath(
                                file.name
                        );


                if (
                        normalizedPath.equals(
                                normalizedWanted
                        )
                                ||
                        normalizedName.equals(
                                normalizedWanted
                        )
                                ||
                        normalizedPath.endsWith(
                                "/"
                                        +
                                normalizedWanted
                        )
                ) {

                    return file;
                }
            }


            /*
             * Providers sometimes return just the basename while the
             * torrent has folders, or slightly different separators.
             */
            String wantedBase =
                    normalizePath(
                            basename(
                                    providerFilename
                            )
                    );


            for (
                    TorrentFile file : videos
            ) {

                if (
                        normalizePath(
                                file.name
                        ).equals(
                                wantedBase
                        )
                ) {

                    return file;
                }
            }
        }


        /*
         * 2. Series: use SxxExx / 1x01 style matching before any raw
         *    numeric provider index.
         */
        if (
                context != null
                        &&
                context.isSeries()
                        &&
                context.season > 0
                        &&
                context.episode > 0
        ) {

            List<TorrentFile> episodeMatches =
                    new ArrayList<TorrentFile>();


            for (
                    TorrentFile file : videos
            ) {

                if (
                        matchesEpisode(
                                file.path,
                                context.season,
                                context.episode
                        )
                ) {

                    episodeMatches.add(
                            file
                    );
                }
            }


            if (!episodeMatches.isEmpty()) {

                return largestFile(
                        episodeMatches
                );
            }
        }


        /*
         * 3. Only now try provider fileIdx as an actual TorrServer file
         *    id. This still works for simple torrents where IDs match.
         */
        if (
                source.getFileIdx()
                        >= 0
        ) {

            for (
                    TorrentFile file : videos
            ) {

                if (
                        file.id
                                ==
                        source.getFileIdx()
                ) {

                    return file;
                }
            }
        }


        /*
         * 4. Single video torrents are unambiguous.
         */
        if (
                videos.size()
                        ==
                1
        ) {

            return videos.get(
                    0
            );
        }


        /*
         * 5. Movie/unknown fallback: largest video is normally the main
         *    feature rather than sample/trailer/extras.
         */
        return largestFile(
                videos
        );
    }


    private TorrentFile largestFile(
            List<TorrentFile> files) {

        TorrentFile best =
                null;


        for (
                TorrentFile file : files
        ) {

            if (file == null) {
                continue;
            }


            if (
                    best == null
                            ||
                    file.length
                            >
                    best.length
            ) {

                best =
                        file;
            }
        }


        return best;
    }


    private boolean matchesEpisode(
            String path,
            int season,
            int episode) {

        String value =
                safe(path)
                        .toLowerCase(
                                Locale.US
                        );


        String sxxexx =
                String.format(
                        Locale.US,
                        "s%02de%02d",
                        season,
                        episode
                );


        String sxex =
                String.format(
                        Locale.US,
                        "s%de%d",
                        season,
                        episode
                );


        String xStyle =
                String.format(
                        Locale.US,
                        "%dx%02d",
                        season,
                        episode
                );


        String xStyleLoose =
                String.format(
                        Locale.US,
                        "%dx%d",
                        season,
                        episode
                );


        return value.contains(
                sxxexx
        )
                ||
        value.contains(
                sxex
        )
                ||
        value.contains(
                xStyle
        )
                ||
        value.contains(
                xStyleLoose
        );
    }


    private boolean isVideoFile(
            String name) {

        String lower =
                safe(name)
                        .toLowerCase(
                                Locale.US
                        );


        for (
                String extension : VIDEO_EXTENSIONS
        ) {

            if (
                    lower.endsWith(
                            extension
                    )
            ) {

                return true;
            }
        }


        return false;
    }


    private boolean hasFiles(
            JSONObject status) {

        if (status == null) {
            return false;
        }


        JSONArray files =
                status.optJSONArray(
                        "file_stats"
                );


        if (files == null) {

            files =
                    status.optJSONArray(
                            "fileStats"
                    );
        }


        return files != null
                &&
        files.length() > 0;
    }


    // ================================================================
    // MAGNET
    // ================================================================

    private String buildTorrentLink(
            StreamSource source,
            MediaContext context) {

        String infoHash =
                source.getInfoHash()
                        .trim();


        StringBuilder magnet =
                new StringBuilder();


        magnet.append(
                "magnet:?xt=urn:btih:"
        );


        magnet.append(
                Uri.encode(
                        infoHash
                )
        );


        String displayName =
                !source.getFilename()
                        .trim()
                        .isEmpty()
                        ?
                source.getFilename()
                        .trim()
                        :
                context != null
                        ?
                context.title
                        :
                source.getDisplayTitle();


        if (
                displayName != null
                        &&
                !displayName.trim()
                        .isEmpty()
        ) {

            magnet.append(
                    "&dn="
            );


            magnet.append(
                    Uri.encode(
                            displayName.trim()
                    )
            );
        }


        List<String> suppliedSources =
                source.getTorrentSources();


        if (suppliedSources != null) {

            for (
                    String raw : suppliedSources
            ) {

                String value =
                        safe(raw)
                                .trim();


                if (value.isEmpty()) {
                    continue;
                }


                String lower =
                        value.toLowerCase(
                                Locale.US
                        );


                String tracker =
                        "";


                if (
                        lower.startsWith(
                                "tracker:"
                        )
                ) {

                    tracker =
                            value.substring(
                                    "tracker:".length()
                            ).trim();

                } else if (
                        lower.startsWith(
                                "udp://"
                        )
                                ||
                        lower.startsWith(
                                "http://"
                        )
                                ||
                        lower.startsWith(
                                "https://"
                        )
                ) {

                    tracker =
                            value;
                }


                if (!tracker.isEmpty()) {

                    magnet.append(
                            "&tr="
                    );


                    magnet.append(
                            Uri.encode(
                                    tracker
                            )
                    );
                }
            }
        }


        return magnet.toString();
    }


    // ================================================================
    // HASH
    // ================================================================

    private String extractHash(
            JSONObject object) {

        if (object == null) {
            return "";
        }


        String hash =
                object.optString(
                        "hash",
                        ""
                ).trim();


        if (!hash.isEmpty()) {
            return hash.toLowerCase(
                    Locale.US
            );
        }


        hash =
                object.optString(
                        "info_hash",
                        ""
                ).trim();


        return hash.toLowerCase(
                Locale.US
        );
    }


    // ================================================================
    // HTTP
    // ================================================================

    private static final class HttpResult {

        final int code;
        final String body;


        HttpResult(
                int code,
                String body) {

            this.code =
                    code;

            this.body =
                    body != null
                            ?
                    body
                            :
                    "";
        }
    }


    private HttpResult postJson(
            String address,
            JSONObject body,
            int connectTimeout,
            int readTimeout)
            throws Exception {

        throwIfCancelled();


        HttpURLConnection connection =
                null;

        OutputStream output =
                null;


        try {

            URL url =
                    new URL(
                            address
                    );


            connection =
                    (HttpURLConnection)
                            url.openConnection();


            connection.setConnectTimeout(
                    connectTimeout
            );

            connection.setReadTimeout(
                    readTimeout
            );

            connection.setRequestMethod(
                    "POST"
            );

            connection.setDoOutput(
                    true
            );

            connection.setRequestProperty(
                    "Content-Type",
                    "application/json; charset=utf-8"
            );

            connection.setRequestProperty(
                    "Accept",
                    "application/json"
            );


            if (!basicAuthorization.isEmpty()) {
                connection.setRequestProperty(
                        "Authorization",
                        basicAuthorization
                );
            }


            byte[] payload =
                    body.toString()
                            .getBytes(
                                    "UTF-8"
                            );


            output =
                    connection.getOutputStream();


            output.write(
                    payload
            );

            output.flush();


            int code =
                    connection.getResponseCode();


            String response =
                    readResponse(
                            connection
                    );


            return new HttpResult(
                    code,
                    response
            );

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


    private HttpURLConnection openGet(
            String address,
            int connectTimeout,
            int readTimeout)
            throws Exception {

        throwIfCancelled();


        URL url =
                new URL(
                        address
                );


        HttpURLConnection connection =
                (HttpURLConnection)
                        url.openConnection();


        connection.setConnectTimeout(
                connectTimeout
        );

        connection.setReadTimeout(
                readTimeout
        );

        connection.setRequestMethod(
                "GET"
        );

        connection.setRequestProperty(
                "Accept",
                "application/json,*/*"
        );


        if (!basicAuthorization.isEmpty()) {
            connection.setRequestProperty(
                    "Authorization",
                    basicAuthorization
            );
        }


        return connection;
    }


    private String readResponse(
            HttpURLConnection connection)
            throws Exception {

        InputStream stream =
                null;


        try {

            int code =
                    connection.getResponseCode();


            if (code >= 400) {

                stream =
                        connection.getErrorStream();

            } else {

                stream =
                        connection.getInputStream();
            }


            if (stream == null) {
                return "";
            }


            BufferedReader reader =
                    new BufferedReader(
                            new InputStreamReader(
                                    stream,
                                    "UTF-8"
                            )
                    );


            StringBuilder out =
                    new StringBuilder();


            char[] buffer =
                    new char[4096];


            int read;


            while (
                    (read =
                            reader.read(
                                    buffer
                            ))
                            != -1
            ) {

                throwIfCancelled();


                out.append(
                        buffer,
                        0,
                        read
                );
            }


            reader.close();


            return out.toString();

        } finally {

            if (stream != null) {

                try {

                    stream.close();

                } catch (Exception ignored) {
                }
            }
        }
    }


    private void drainQuietly(
            HttpURLConnection connection) {

        if (connection == null) {
            return;
        }


        InputStream stream =
                null;


        try {

            int code =
                    connection.getResponseCode();


            stream =
                    code >= 400
                            ?
                    connection.getErrorStream()
                            :
                    connection.getInputStream();


            if (stream == null) {
                return;
            }


            byte[] buffer =
                    new byte[4096];


            while (
                    stream.read(
                            buffer
                    )
                            != -1
            ) {
            }

        } catch (Exception ignored) {

        } finally {

            if (stream != null) {

                try {

                    stream.close();

                } catch (Exception ignored) {
                }
            }
        }
    }


    // ================================================================
    // JSON
    // ================================================================

    private JSONObject firstObject(
            String raw) {

        String text =
                safe(raw)
                        .trim();


        if (text.isEmpty()) {
            return null;
        }


        try {

            if (
                    text.startsWith(
                            "["
                    )
            ) {

                JSONArray array =
                        new JSONArray(
                                text
                        );


                return array.length() > 0
                        ?
                array.optJSONObject(
                        0
                )
                        :
                null;
            }


            return new JSONObject(
                    text
            );

        } catch (Exception ignored) {

            return null;
        }
    }


    private long optLong(
            JSONObject object,
            String key,
            long fallback) {

        if (object == null) {
            return fallback;
        }


        try {

            Object raw =
                    object.opt(
                            key
                    );


            if (
                    raw instanceof Number
            ) {

                return ((Number) raw)
                        .longValue();
            }


            if (raw != null) {

                return Long.parseLong(
                        String.valueOf(
                                raw
                        )
                );
            }

        } catch (Exception ignored) {
        }


        return fallback;
    }


    // ================================================================
    // HELPERS
    // ================================================================

    private static String normalizeMediaType(
            String mediaType) {

        String value =
                safe(mediaType)
                        .trim()
                        .toLowerCase(
                                Locale.US
                        );


        if (
                "tv".equals(
                        value
                )
                        ||
                "series".equals(
                        value
                )
                        ||
                "show".equals(
                        value
                )
        ) {

            return "series";
        }


        return "movie";
    }


    private static String normalizePath(
            String value) {

        return safe(value)
                .replace(
                        '\\',
                        '/'
                )
                .trim()
                .toLowerCase(
                        Locale.US
                );
    }


    private static String basename(
            String path) {

        String value =
                safe(path)
                        .replace(
                                '\\',
                                '/'
                        );


        int slash =
                value.lastIndexOf(
                        '/'
                );


        if (
                slash >= 0
                        &&
                slash + 1 < value.length()
        ) {

            return value.substring(
                    slash + 1
            );
        }


        return value;
    }


    private static String safe(
            String value) {

        return value != null
                ?
        value
                :
        "";
    }


    private static void sleepQuietly(
            long millis) {

        try {

            Thread.sleep(
                    millis
            );

        } catch (
            InterruptedException ignored
        ) {

            Thread.currentThread()
                    .interrupt();
        }
    }
}
