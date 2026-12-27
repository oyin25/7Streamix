package org.mayweb.streamix.metadata;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;
import org.mayweb.streamix.ApiConfig;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Reusable Streamix TMDB -> IMDb identity resolver.
 *
 * This class deliberately does NOT embed a TMDB API token in Android.
 * It uses Streamix's server-side identity endpoint, where the TMDB credential
 * already lives server-side:
 *
 *   GET /api/v1/media/external-id?media_type={movie|tv}&tmdb_id={id}
 *
 * Older media/details and trailer responses are retained only as compatibility
 * fallbacks for mixed-version deployments. Responses are inspected for
 * imdb_id / imdbId / external_ids.imdb_id. Successful mappings share the same
 * preference cache used by
 * StreamixMediaRouter, so playback, subtitles and future features reuse one
 * TMDB -> IMDb mapping instead of repeating network calls.
 */
public final class TmdbImdbResolver {

    private static final String TAG = "StreamixIdResolver";

    /* Keep this identical to StreamixMediaRouter's existing identity cache. */
    private static final String PREFS = "streamix_playback_identity_v1";
    private static final String IMDB_PREFIX = "imdb_";

    private static final int CONNECT_TIMEOUT_MS = 6500;
    private static final int READ_TIMEOUT_MS = 10000;

    private static final ExecutorService EXECUTOR =
            Executors.newFixedThreadPool(2);

    private static final Handler MAIN =
            new Handler(Looper.getMainLooper());

    private TmdbImdbResolver() {
    }

    public interface Callback {
        void onResolved(String imdbId);
        void onError(String message);
    }

    /**
     * Resolve a TMDB movie or TV-series id to its canonical IMDb tt id.
     * Callback is always delivered on the Android main thread.
     */
    public static void resolve(
            final Context context,
            final int tmdbId,
            final String mediaType,
            final Callback callback) {

        if (callback == null) return;

        if (context == null) {
            postError(callback, "Android context is unavailable.");
            return;
        }

        if (tmdbId <= 0) {
            postError(callback, "Invalid TMDB ID.");
            return;
        }

        final Context app = context.getApplicationContext();
        final String normalizedType = normalizeMediaType(mediaType);

        String cached = getCached(app, normalizedType, tmdbId);
        if (!cached.isEmpty()) {
            postResolved(callback, cached);
            return;
        }

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                String imdb = "";
                Exception externalFailure = null;
                Exception detailsFailure = null;

                /*
                 * Normal path: use the dedicated backend identity endpoint.
                 * This keeps the TMDB credential server-side and avoids making
                 * playback/subtitle identity depend on media presentation data.
                 */
                try {
                    JSONObject identity = requestJson(
                            buildApiUrl(
                                    "media/external-id",
                                    "media_type", normalizedType,
                                    "tmdb_id", String.valueOf(tmdbId)
                            )
                    );
                    imdb = extractImdbId(identity);
                } catch (Exception error) {
                    externalFailure = error;
                    Log.w(
                            TAG,
                            "media/external-id failed for "
                                    + normalizedType + ":" + tmdbId,
                            error
                    );
                }

                /*
                 * Compatibility fallback for older backend deployments that
                 * predate /media/external-id. Do not use this as the normal path.
                 */
                if (imdb.isEmpty()) {
                    try {
                        JSONObject details = requestJson(
                                buildApiUrl(
                                        "media/details",
                                        "media_type", normalizedType,
                                        "tmdb_id", String.valueOf(tmdbId)
                                )
                        );
                        imdb = extractImdbId(details);
                    } catch (Exception error) {
                        detailsFailure = error;
                        Log.d(
                                TAG,
                                "Legacy media/details did not resolve IMDb for "
                                        + normalizedType + ":" + tmdbId,
                                error
                        );
                    }
                }

                /* Last-resort compatibility with the previous Android flow. */
                if (imdb.isEmpty()) {
                    try {
                        JSONObject trailer = requestJson(
                                buildApiUrl(
                                        "trailer/"
                                                + normalizedType
                                                + "/"
                                                + tmdbId
                                )
                        );
                        imdb = extractImdbId(trailer);
                    } catch (Exception error) {
                        Log.w(
                                TAG,
                                "Legacy trailer identity fallback failed for "
                                        + normalizedType + ":" + tmdbId,
                                error
                        );

                        String message = safeMessage(externalFailure);
                        if (message.isEmpty()) {
                            message = safeMessage(error);
                        }
                        if (message.isEmpty()) {
                            message = safeMessage(detailsFailure);
                        }
                        if (message.isEmpty()) {
                            message = "Streamix could not resolve an IMDb ID for this TMDB title.";
                        }
                        postError(callback, message);
                        return;
                    }
                }

                imdb = normalizeImdbId(imdb);

                if (imdb.isEmpty()) {
                    postError(
                            callback,
                            "Streamix could not resolve an IMDb ID for this title."
                    );
                    return;
                }

                cache(app, normalizedType, tmdbId, imdb);
                postResolved(callback, imdb);
            }
        });
    }

    /** Returns a cached mapping immediately, or an empty string when unknown. */
    public static String getCached(
            Context context,
            int tmdbId,
            String mediaType) {
        if (context == null) return "";
        return getCached(
                context.getApplicationContext(),
                normalizeMediaType(mediaType),
                tmdbId
        );
    }

    /** Allows callers that already know IMDb to seed the shared mapping cache. */
    public static void remember(
            Context context,
            int tmdbId,
            String mediaType,
            String imdbId) {
        if (context == null) return;
        cache(
                context.getApplicationContext(),
                normalizeMediaType(mediaType),
                tmdbId,
                imdbId
        );
    }

    private static String getCached(
            Context context,
            String mediaType,
            int tmdbId) {

        if (context == null || tmdbId <= 0) return "";

        SharedPreferences prefs =
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        return normalizeImdbId(
                prefs.getString(
                        cacheKey(mediaType, tmdbId),
                        ""
                )
        );
    }

    private static void cache(
            Context context,
            String mediaType,
            int tmdbId,
            String imdbId) {

        String clean = normalizeImdbId(imdbId);

        if (context == null || tmdbId <= 0 || clean.isEmpty()) return;

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(cacheKey(mediaType, tmdbId), clean)
                .apply();
    }

    private static String cacheKey(String mediaType, int tmdbId) {
        return IMDB_PREFIX
                + normalizeMediaType(mediaType)
                + "_"
                + tmdbId;
    }

    private static String extractImdbId(JSONObject root) {
        if (root == null) return "";

        String direct = normalizeImdbId(
                firstString(root, "imdb_id", "imdbId")
        );
        if (!direct.isEmpty()) return direct;

        JSONObject data = unwrap(root, "data", "media", "details");

        direct = normalizeImdbId(
                firstString(data, "imdb_id", "imdbId")
        );
        if (!direct.isEmpty()) return direct;

        JSONObject externalIds = data.optJSONObject("external_ids");
        if (externalIds == null) {
            externalIds = data.optJSONObject("externalIds");
        }
        if (externalIds == null) {
            externalIds = root.optJSONObject("external_ids");
        }
        if (externalIds == null) {
            externalIds = root.optJSONObject("externalIds");
        }

        if (externalIds != null) {
            direct = normalizeImdbId(
                    firstString(externalIds, "imdb_id", "imdbId")
            );
        }

        return direct;
    }

    private static JSONObject unwrap(
            JSONObject root,
            String... keys) {

        if (root == null) return new JSONObject();

        if (keys != null) {
            for (String key : keys) {
                if (key == null || key.trim().isEmpty()) continue;
                JSONObject child = root.optJSONObject(key);
                if (child != null) return child;
            }
        }

        return root;
    }

    private static String firstString(
            JSONObject object,
            String... keys) {

        if (object == null || keys == null) return "";

        for (String key : keys) {
            if (key == null || key.trim().isEmpty()) continue;
            String value = object.optString(key, "");
            if (value != null && !value.trim().isEmpty()
                    && !"null".equalsIgnoreCase(value.trim())) {
                return value.trim();
            }
        }

        return "";
    }

    private static JSONObject requestJson(String urlString) throws Exception {
        HttpURLConnection connection = null;
        InputStream input = null;

        try {
            connection = (HttpURLConnection) new URL(urlString).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/json");

            int response = connection.getResponseCode();
            input = response >= 200 && response < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();

            String body = readAll(input);

            if (response < 200 || response >= 300) {
                String message = extractErrorMessage(body);
                if (!message.isEmpty()) throw new Exception(message);
                throw new Exception("Streamix API returned HTTP " + response + ".");
            }

            JSONObject root = new JSONObject(body);

            if (root.has("status") && !root.optBoolean("status", true)) {
                throw new Exception(
                        root.optString("message", "Identity request failed.")
                );
            }

            return root;
        } finally {
            if (input != null) {
                try { input.close(); } catch (Exception ignored) { }
            }
            if (connection != null) connection.disconnect();
        }
    }

    private static String buildApiUrl(
            String endpoint,
            String... pairs) throws Exception {

        String base = ApiConfig.getStreamixApiBaseUrl();
        base = base == null ? "" : base.trim();

        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }

        StringBuilder url = new StringBuilder();
        url.append(base).append("/").append(endpoint);

        boolean first = true;

        if (pairs != null) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                String key = safe(pairs[i]);
                String value = safe(pairs[i + 1]);
                if (key.isEmpty() || value.isEmpty()) continue;

                url.append(first ? "?" : "&");
                first = false;
                url.append(URLEncoder.encode(key, "UTF-8"));
                url.append("=");
                url.append(URLEncoder.encode(value, "UTF-8"));
            }
        }

        return url.toString();
    }

    private static String readAll(InputStream input) throws Exception {
        if (input == null) return "";

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8)
        );

        StringBuilder text = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) {
            text.append(line);
        }

        return text.toString();
    }

    private static String extractErrorMessage(String body) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            JSONObject root = new JSONObject(body);
            String message = root.optString("message", "").trim();
            if (!message.isEmpty()) return message;
            return root.optString("error", "").trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String normalizeImdbId(String value) {
        if (value == null) return "";
        String clean = value.trim().toLowerCase(Locale.US);
        return clean.matches("^tt\\d+$") ? clean : "";
    }

    private static String normalizeMediaType(String value) {
        return "tv".equalsIgnoreCase(safe(value)) ? "tv" : "movie";
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String safeMessage(Throwable error) {
        if (error == null || error.getMessage() == null) return "";
        return error.getMessage().trim();
    }

    private static void postResolved(
            final Callback callback,
            final String imdbId) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onResolved(imdbId);
            }
        });
    }

    private static void postError(
            final Callback callback,
            final String message) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(message);
            }
        });
    }
}
