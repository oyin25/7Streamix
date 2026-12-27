package org.mayweb.streamix.youtube;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Talks to the built-in YouTube add-on (Stremio protocol).
 * Tries each configured base URL in order (failover) and caches catalog pages.
 */
public final class YouTubeAddonClient {

    private static final String CATALOG_ID = "yt_id::ytsearch";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final long CATALOG_TTL_MS = 10L * 60L * 1000L;
    private static final int CACHE_LIMIT = 40;

    private static final class CacheEntry {
        final long at;
        final List<YouTubeVideo> videos;

        CacheEntry(long at, List<YouTubeVideo> videos) {
            this.at = at;
            this.videos = videos;
        }
    }

    private static final Map<String, CacheEntry> CACHE =
            new LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > CACHE_LIMIT;
                }
            };

    private YouTubeAddonClient() {
    }

    // ------------------------------------------------------------------
    // Catalog (search)
    // ------------------------------------------------------------------

    public static List<YouTubeVideo> search(Context context, String query, String sort, int skip)
            throws IOException {

        String cleaned = query == null ? "" : query.trim();
        if (cleaned.isEmpty()) return new ArrayList<YouTubeVideo>();

        String cacheKey = cleaned.toLowerCase(java.util.Locale.US) + "|" + sort + "|" + skip;
        long now = System.currentTimeMillis();

        synchronized (CACHE) {
            CacheEntry hit = CACHE.get(cacheKey);
            if (hit != null && now - hit.at < CATALOG_TTL_MS) {
                return new ArrayList<YouTubeVideo>(hit.videos);
            }
        }

        StringBuilder extra = new StringBuilder("search=").append(encode(cleaned));
        if (sort != null && !sort.isEmpty()) extra.append("&genre=").append(encode(sort));
        if (skip > 0) extra.append("&skip=").append(skip);

        String path = "catalog/YouTube/" + CATALOG_ID + "/" + extra + ".json";

        IOException last = null;
        for (String base : YouTubeConfig.addonBases(context)) {
            try {
                String json = get(base + path);
                List<YouTubeVideo> videos = YouTubeParser.parseCatalog(json);
                synchronized (CACHE) {
                    CACHE.put(cacheKey, new CacheEntry(now, videos));
                }
                return new ArrayList<YouTubeVideo>(videos);
            } catch (IOException e) {
                last = e;
            }
        }

        // Network down? A stale cache entry is better than an empty shelf.
        synchronized (CACHE) {
            CacheEntry stale = CACHE.get(cacheKey);
            if (stale != null) return new ArrayList<YouTubeVideo>(stale.videos);
        }
        throw last != null ? last : new IOException("No YouTube add-on endpoint configured");
    }

    // ------------------------------------------------------------------
    // Streams
    // ------------------------------------------------------------------

    public static List<YouTubeStream> streams(Context context, String videoId) throws IOException {
        String prefixed = YouTubeParser.withPrefix(videoId);
        if (prefixed.isEmpty()) return new ArrayList<YouTubeStream>();

        // ':' must stay readable for the add-on router: yt_id:ABCDEFGHIJK
        String path = "stream/YouTube/" + prefixed + ".json";

        IOException last = null;
        List<YouTubeStream> best = new ArrayList<YouTubeStream>();

        for (String base : YouTubeConfig.addonBases(context)) {
            try {
                String json = get(base + path);
                List<YouTubeStream> parsed = YouTubeParser.parseStreams(json, videoId);
                if (!parsed.isEmpty()) return parsed;
                // Empty answer: remember it, but try the next mirror.
            } catch (IOException e) {
                last = e;
            }
        }

        if (best.isEmpty() && last != null) throw last;
        return best;
    }

    // ------------------------------------------------------------------
    // HTTP
    // ------------------------------------------------------------------

    private static String get(String url) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "Streamix/1.0 (Android)");

            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("YouTube add-on HTTP " + code);
            }

            InputStream stream = connection.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            char[] buffer = new char[8192];
            int read;
            while ((read = reader.read(buffer)) != -1) sb.append(buffer, 0, read);
            reader.close();
            return sb.toString();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return value;
        }
    }
}
