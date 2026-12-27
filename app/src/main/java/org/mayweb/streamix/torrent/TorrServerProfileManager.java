package org.mayweb.streamix.torrent;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import org.mayweb.streamix.settings.SecureTokenStore;
import org.mayweb.streamix.settings.StreamixSettings;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class TorrServerProfileManager {

    private static final String TAG = "StreamixTSProfile";

    private static final String PREFS =
            "streamix_torrserver_profile_state_v1";

    private static final String K_SIGNATURE =
            "signature";

    private static final String K_APPLIED_AT =
            "applied_at";

    private static final long VERIFY_TTL_MS =
            6L * 60L * 60L * 1000L;

    public static final int STATUS_APPLIED = 1;
    public static final int STATUS_ALREADY_APPLIED = 2;
    public static final int STATUS_SKIPPED_PRIVATE = 3;
    public static final int STATUS_BUSY = 4;
    public static final int STATUS_OFFLINE = 5;
    public static final int STATUS_ERROR = 6;

    private TorrServerProfileManager() {
    }

    public interface Callback {
        void onComplete(Result result);
    }

    public static final class Result {

        private final int status;
        private final String message;
        private final String serverUrl;
        private final String profile;

        Result(
                int status,
                String message,
                String serverUrl,
                String profile) {

            this.status = status;
            this.message = message == null ? "" : message;
            this.serverUrl = serverUrl == null ? "" : serverUrl;
            this.profile = profile == null ? "" : profile;
        }

        public int getStatus() {
            return status;
        }

        public String getMessage() {
            return message;
        }

        public String getServerUrl() {
            return serverUrl;
        }

        public String getProfile() {
            return profile;
        }

        public boolean isSuccess() {
            return status == STATUS_APPLIED
                    || status == STATUS_ALREADY_APPLIED
                    || status == STATUS_SKIPPED_PRIVATE;
        }
    }

    public static Result ensureForPlayback(
            Context context,
            String serverBaseUrl) {

        return applyInternal(
                context,
                serverBaseUrl,
                false
        );
    }

    public static void applyConfiguredProfileAsync(
            Context context,
            boolean forceVerify,
            Callback callback) {

        if (context == null) {
            if (callback != null) {
                callback.onComplete(
                        new Result(
                                STATUS_ERROR,
                                "Context is unavailable.",
                                "",
                                ""
                        )
                );
            }
            return;
        }

        final Context appContext =
                context.getApplicationContext();

        final String baseUrl =
                StreamixSettings.getTorrServerBaseUrl(
                        appContext
                );

        final Handler main =
                new Handler(
                        Looper.getMainLooper()
                );

        final ExecutorService executor =
                Executors.newSingleThreadExecutor();

        executor.execute(
                new Runnable() {
                    @Override
                    public void run() {

                        final Result result =
                                applyInternal(
                                        appContext,
                                        baseUrl,
                                        forceVerify
                                );

                        main.post(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        if (callback != null) {
                                            callback.onComplete(result);
                                        }
                                    }
                                }
                        );

                        try {
                            executor.shutdown();
                        } catch (Exception ignored) {
                        }
                    }
                }
        );
    }

    public static void markPending(Context context) {
        if (context == null) {
            return;
        }

        prefs(context)
                .edit()
                .remove(K_SIGNATURE)
                .remove(K_APPLIED_AT)
                .apply();
    }

    public static String profileSummary(Context context) {
        return StreamixSettings.labelTorrentServerTuning(context);
    }

    private static Result applyInternal(
            Context context,
            String serverBaseUrl,
            boolean forceVerify) {

        if (context == null) {
            return error("", "", "Context is unavailable.");
        }

        Context appContext =
                context.getApplicationContext();

        String baseUrl =
                normalizeBaseUrl(serverBaseUrl);

        String profile =
                StreamixSettings.getTorrentProfile(
                        appContext
                );

        boolean privateServer =
                isConfiguredPrivateServer(
                        appContext,
                        baseUrl
                );

        if (
                privateServer
                        &&
                !StreamixSettings.isApplyProfileToPrivateTorrServer(
                        appContext
                )
        ) {

            return new Result(
                    STATUS_SKIPPED_PRIVATE,
                    "Private server profile management is disabled.",
                    baseUrl,
                    profile
            );
        }

        String signature =
                baseUrl
                        +
                "|"
                        +
                profile;

        if (
                !forceVerify
                        &&
                isFreshAppliedSignature(
                        appContext,
                        signature
                )
        ) {

            return new Result(
                    STATUS_ALREADY_APPLIED,
                    "Torrent profile is already active.",
                    baseUrl,
                    profile
            );
        }

        Auth auth =
                authForServer(
                        appContext,
                        baseUrl
                );

        try {

            if (!ping(baseUrl, auth)) {
                return new Result(
                        STATUS_OFFLINE,
                        "TorrServer is offline.",
                        baseUrl,
                        profile
                );
            }

            JSONArray torrents =
                    listTorrents(
                            baseUrl,
                            auth
                    );

            if (hasLiveTorrent(torrents)) {
                return new Result(
                        STATUS_BUSY,
                        "Profile saved, but TorrServer is busy. Streamix will apply it before a later idle playback.",
                        baseUrl,
                        profile
                );
            }

            JSONObject current =
                    getSettings(
                            baseUrl,
                            auth
                    );

            if (current == null) {
                return error(
                        baseUrl,
                        profile,
                        "TorrServer did not return its settings."
                );
            }

            applyProfileValues(
                    current,
                    profile
            );

            setSettings(
                    baseUrl,
                    auth,
                    current
            );

            rememberApplied(
                    appContext,
                    signature
            );

            Log.i(
                    TAG,
                    "PROFILE_APPLIED server="
                            +
                    baseUrl
                            +
                    " profile="
                            +
                    profile
                            +
                    " tuning="
                            +
                    StreamixSettings.labelTorrentServerTuning(
                            appContext
                    )
            );

            return new Result(
                    STATUS_APPLIED,
                    "Applied "
                            +
                    StreamixSettings.labelProfile(appContext)
                            +
                    " to TorrServer.",
                    baseUrl,
                    profile
            );

        } catch (Exception e) {

            Log.w(
                    TAG,
                    "Unable to apply TorrServer profile: "
                            +
                    e.getMessage()
            );

            return error(
                    baseUrl,
                    profile,
                    safeError(e)
            );
        }
    }

    private static void applyProfileValues(
            JSONObject settings,
            String profile)
            throws Exception {

        long cacheBytes;
        int readAhead;
        int preloadPercent;
        int connections;
        int disconnectTimeout;

        if (
                StreamixSettings.PROFILE_SOFT.equals(
                        profile
                )
        ) {

            cacheBytes = 32L * 1024L * 1024L;
            readAhead = 70;
            preloadPercent = 25;
            connections = 20;
            disconnectTimeout = 20;

        } else if (
                StreamixSettings.PROFILE_FAST.equals(
                        profile
                )
        ) {

            cacheBytes = 96L * 1024L * 1024L;
            readAhead = 100;
            preloadPercent = 65;
            connections = 40;
            disconnectTimeout = 45;

        } else if (
                StreamixSettings.PROFILE_ULTRA_FAST.equals(
                        profile
                )
        ) {

            /*
             * Kept deliberately moderate. TorrServer's real process memory
             * can be noticeably higher than its configured CacheSize.
             */
            cacheBytes = 128L * 1024L * 1024L;
            readAhead = 100;
            preloadPercent = 80;
            connections = 60;
            disconnectTimeout = 60;

        } else {

            cacheBytes = 64L * 1024L * 1024L;
            readAhead = 95;
            preloadPercent = 50;
            connections = 25;
            disconnectTimeout = 30;
        }

        putFlexible(
                settings,
                "CacheSize",
                cacheBytes
        );

        putFlexible(
                settings,
                "ReaderReadAHead",
                readAhead
        );

        putFlexible(
                settings,
                "PreloadCache",
                preloadPercent
        );

        putFlexible(
                settings,
                "ConnectionsLimit",
                connections
        );

        putFlexible(
                settings,
                "TorrentDisconnectTimeout",
                disconnectTimeout
        );

        putFlexible(
                settings,
                "ResponsiveMode",
                true
        );

        /*
         * Preserve owner/security/storage choices. Streamix does NOT change:
         *
         * DownloadRateLimit / UploadRateLimit
         * TCP / UTP / DHT / PEX / UPnP switches
         * UseDisk / TorrentsSavePath
         * RemoveCacheOnDrop
         * encryption / retracker settings
         */
    }

    private static void putFlexible(
            JSONObject object,
            String canonicalKey,
            Object value)
            throws Exception {

        if (object.has(canonicalKey)) {
            object.put(canonicalKey, value);
            return;
        }

        String lowerFirst =
                canonicalKey.substring(0, 1)
                        .toLowerCase(Locale.US)
                        +
                canonicalKey.substring(1);

        if (object.has(lowerFirst)) {
            object.put(lowerFirst, value);
            return;
        }

        object.put(canonicalKey, value);
    }

    private static boolean hasLiveTorrent(
            JSONArray torrents) {

        if (
                torrents == null
                        ||
                torrents.length() == 0
        ) {
            return false;
        }

        for (
                int i = 0;
                i < torrents.length();
                i++
        ) {

            JSONObject item =
                    torrents.optJSONObject(i);

            if (item == null) {
                continue;
            }

            String stat =
                    firstString(
                            item,
                            "stat_string",
                            "StatString",
                            "status",
                            "Status"
                    ).toLowerCase(Locale.US);

            double speed =
                    firstDouble(
                            item,
                            "download_speed",
                            "DownloadSpeed"
                    );

            int activePeers =
                    (int) firstDouble(
                            item,
                            "active_peers",
                            "ActivePeers"
                    );

            if (
                    stat.contains("indb")
                            ||
                    stat.contains("in db")
                            ||
                    stat.contains("closed")
            ) {
                continue;
            }

            if (
                    speed > 0
                            ||
                    activePeers > 0
                            ||
                    stat.contains("working")
                            ||
                    stat.contains("preload")
                            ||
                    stat.contains("getting")
                            ||
                    stat.contains("added")
            ) {
                return true;
            }

            /*
             * Unknown loaded entries are treated conservatively as busy.
             */
            if (
                    !firstString(
                            item,
                            "hash",
                            "Hash"
                    ).isEmpty()
            ) {
                return true;
            }
        }

        return false;
    }

    private static boolean isConfiguredPrivateServer(
            Context context,
            String baseUrl) {

        String configured =
                normalizeBaseUrl(
                        StreamixSettings.getPrivateTorrServerUrl(
                                context
                        )
                );

        return !configured.isEmpty()
                &&
                configured.equalsIgnoreCase(
                        normalizeBaseUrl(baseUrl)
                );
    }

    private static boolean ping(
            String baseUrl,
            Auth auth) {

        HttpURLConnection connection =
                null;

        try {

            connection =
                    (HttpURLConnection)
                            new URL(
                                    baseUrl
                                            +
                                    "/echo"
                            ).openConnection();

            connection.setConnectTimeout(1800);
            connection.setReadTimeout(1800);
            connection.setRequestMethod("GET");

            applyAuth(
                    connection,
                    auth
            );

            int code =
                    connection.getResponseCode();

            return code >= 200 && code < 500;

        } catch (Exception ignored) {

            return false;

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static JSONArray listTorrents(
            String baseUrl,
            Auth auth)
            throws Exception {

        JSONObject body =
                new JSONObject();

        body.put(
                "action",
                "list"
        );

        String raw =
                postJson(
                        baseUrl + "/torrents",
                        auth,
                        body,
                        2500,
                        5000
                );

        if (
                raw == null
                        ||
                raw.trim().isEmpty()
        ) {
            return new JSONArray();
        }

        return new JSONArray(raw);
    }

    private static JSONObject getSettings(
            String baseUrl,
            Auth auth)
            throws Exception {

        JSONObject body =
                new JSONObject();

        body.put(
                "action",
                "get"
        );

        String raw =
                postJson(
                        baseUrl + "/settings",
                        auth,
                        body,
                        2500,
                        5000
                );

        if (
                raw == null
                        ||
                raw.trim().isEmpty()
        ) {
            return null;
        }

        return new JSONObject(raw);
    }

    private static void setSettings(
            String baseUrl,
            Auth auth,
            JSONObject settings)
            throws Exception {

        JSONObject body =
                new JSONObject();

        body.put(
                "action",
                "set"
        );

        body.put(
                "sets",
                settings
        );

        postJson(
                baseUrl + "/settings",
                auth,
                body,
                3000,
                10000
        );
    }

    private static String postJson(
            String url,
            Auth auth,
            JSONObject body,
            int connectTimeoutMs,
            int readTimeoutMs)
            throws Exception {

        HttpURLConnection connection =
                null;

        try {

            connection =
                    (HttpURLConnection)
                            new URL(url)
                                    .openConnection();

            connection.setRequestMethod("POST");
            connection.setConnectTimeout(connectTimeoutMs);
            connection.setReadTimeout(readTimeoutMs);
            connection.setDoOutput(true);

            connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
            );

            connection.setRequestProperty(
                    "Accept",
                    "application/json"
            );

            applyAuth(
                    connection,
                    auth
            );

            byte[] bytes =
                    body.toString()
                            .getBytes(
                                    StandardCharsets.UTF_8
                            );

            OutputStream output =
                    connection.getOutputStream();

            output.write(bytes);
            output.flush();
            output.close();

            int code =
                    connection.getResponseCode();

            InputStream input =
                    code >= 200
                            &&
                    code < 400
                            ?
                    connection.getInputStream()
                            :
                    connection.getErrorStream();

            String raw =
                    readAll(input);

            if (
                    code < 200
                            ||
                    code >= 300
            ) {

                throw new Exception(
                        "TorrServer returned HTTP "
                                +
                        code
                                +
                        (
                                raw.isEmpty()
                                        ?
                                ""
                                        :
                                ": " + raw
                                )
                );
            }

            return raw;

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void applyAuth(
            HttpURLConnection connection,
            Auth auth) {

        if (
                connection == null
                        ||
                auth == null
                        ||
                auth.username.isEmpty()
        ) {
            return;
        }

        String raw =
                auth.username
                        +
                ":"
                        +
                auth.password;

        String token =
                Base64.encodeToString(
                        raw.getBytes(
                                StandardCharsets.UTF_8
                        ),
                        Base64.NO_WRAP
                );

        connection.setRequestProperty(
                "Authorization",
                "Basic " + token
        );
    }

    private static String readAll(
            InputStream input)
            throws Exception {

        if (input == null) {
            return "";
        }

        BufferedReader reader =
                new BufferedReader(
                        new InputStreamReader(
                                input,
                                StandardCharsets.UTF_8
                        )
                );

        StringBuilder text =
                new StringBuilder();

        String line;

        while (
                (line = reader.readLine())
                        != null
        ) {
            text.append(line);
        }

        try {
            reader.close();
        } catch (Exception ignored) {
        }

        return text.toString();
    }

    private static Auth authForServer(
            Context context,
            String baseUrl) {

        if (
                isConfiguredPrivateServer(
                        context,
                        baseUrl
                )
        ) {

            return new Auth(
                    StreamixSettings.getPrivateTorrServerUsername(
                            context
                    ),
                    SecureTokenStore.getPrivateServerPassword(
                            context
                    )
            );
        }

        return new Auth("", "");
    }

    private static boolean isFreshAppliedSignature(
            Context context,
            String signature) {

        SharedPreferences p =
                prefs(context);

        String stored =
                p.getString(
                        K_SIGNATURE,
                        ""
                );

        long appliedAt =
                p.getLong(
                        K_APPLIED_AT,
                        0L
                );

        return signature.equals(stored)
                &&
                appliedAt > 0L
                &&
                System.currentTimeMillis() - appliedAt
                        <
                VERIFY_TTL_MS;
    }

    private static void rememberApplied(
            Context context,
            String signature) {

        prefs(context)
                .edit()
                .putString(
                        K_SIGNATURE,
                        signature
                )
                .putLong(
                        K_APPLIED_AT,
                        System.currentTimeMillis()
                )
                .apply();
    }

    private static SharedPreferences prefs(
            Context context) {

        return context
                .getApplicationContext()
                .getSharedPreferences(
                        PREFS,
                        Context.MODE_PRIVATE
                );
    }

    private static Result error(
            String baseUrl,
            String profile,
            String message) {

        return new Result(
                STATUS_ERROR,
                message,
                baseUrl,
                profile
        );
    }

    private static String normalizeBaseUrl(
            String input) {

        if (input == null) {
            return "";
        }

        String value =
                input.trim();

        while (value.endsWith("/")) {
            value =
                    value.substring(
                            0,
                            value.length() - 1
                    );
        }

        if (
                !value.isEmpty()
                        &&
                !value.startsWith("http://")
                        &&
                !value.startsWith("https://")
        ) {
            value =
                    "http://"
                            +
                    value;
        }

        return value;
    }

    private static String firstString(
            JSONObject object,
            String... names) {

        if (
                object == null
                        ||
                names == null
        ) {
            return "";
        }

        for (String name : names) {

            if (
                    name != null
                            &&
                    object.has(name)
                            &&
                    !object.isNull(name)
            ) {

                String value =
                        object.optString(
                                name,
                                ""
                        ).trim();

                if (!value.isEmpty()) {
                    return value;
                }
            }
        }

        return "";
    }

    private static double firstDouble(
            JSONObject object,
            String... names) {

        if (
                object == null
                        ||
                names == null
        ) {
            return 0.0;
        }

        for (String name : names) {

            if (
                    name != null
                            &&
                    object.has(name)
                            &&
                    !object.isNull(name)
            ) {

                try {
                    return object.getDouble(name);
                } catch (Exception ignored) {
                }
            }
        }

        return 0.0;
    }

    private static String safeError(
            Throwable error) {

        if (error == null) {
            return "Unable to apply torrent profile.";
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

    private static final class Auth {

        final String username;
        final String password;

        Auth(
                String username,
                String password) {

            this.username =
                    username == null
                            ?
                    ""
                            :
                    username.trim();

            this.password =
                    password == null
                            ?
                    ""
                            :
                    password;
        }
    }
}
