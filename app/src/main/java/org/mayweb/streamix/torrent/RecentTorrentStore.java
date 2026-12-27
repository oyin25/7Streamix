package org.mayweb.streamix.torrent;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.settings.SecureTokenStore;
import org.mayweb.streamix.settings.StreamixSettings;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Streamix-owned TorrServer history.
 *
 * Only a source that is actually claimed by a player is recorded. Details-page
 * speculation remains temporary. A claimed torrent can stay warm for a short
 * period and is then DROPPED (unloaded) while its TorrServer DB entry remains.
 *
 * Streamix only removes hashes recorded by this store, so unrelated torrents on
 * a user's private TorrServer are never cleared by the Recent Streams screen.
 */
public final class RecentTorrentStore {

    private static final String TAG = "StreamixRecentTorrent";
    private static final String PREFS = "streamix_recent_torrents_v1";
    private static final String KEY_ITEMS = "items";

    private static final long REUSE_MAX_AGE_MS =
            14L * 24L * 60L * 60L * 1000L;

    private static final long STALE_ACTIVE_MS =
            6L * 60L * 60L * 1000L;

    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor();

    private RecentTorrentStore() {
    }

    public static final class Record {
        private final JSONObject object;

        private Record(JSONObject object) {
            this.object = cloneObject(object);
        }

        public String getId() {
            return string(object, "id");
        }

        public String getMediaKey() {
            return string(object, "media_key");
        }

        public String getTitle() {
            return string(object, "title");
        }

        public String getMediaType() {
            return string(object, "media_type");
        }

        public String getVideoId() {
            return string(object, "video_id");
        }

        public int getSeason() {
            return object != null ? object.optInt("season", 0) : 0;
        }

        public int getEpisode() {
            return object != null ? object.optInt("episode", 0) : 0;
        }

        public String getHash() {
            return string(object, "hash");
        }

        public int getFileId() {
            return object != null ? object.optInt("file_id", -1) : -1;
        }

        public String getFileName() {
            return string(object, "file_name");
        }

        public long getFileSize() {
            return object != null ? Math.max(0L, object.optLong("file_size", 0L)) : 0L;
        }

        public String getServerBaseUrl() {
            return string(object, "server_url");
        }

        public String getQuality() {
            return string(object, "quality");
        }

        public String getAddonName() {
            return string(object, "addon");
        }

        public String getReleaseType() {
            return string(object, "release_type");
        }

        public String getCodec() {
            return string(object, "codec");
        }

        public int getPeers() {
            return object != null ? Math.max(0, object.optInt("peers", 0)) : 0;
        }

        public long getLastUsedAt() {
            return object != null ? Math.max(0L, object.optLong("last_used", 0L)) : 0L;
        }

        public long getWarmUntil() {
            return object != null ? Math.max(0L, object.optLong("warm_until", 0L)) : 0L;
        }

        public boolean isActive() {
            return object != null && object.optBoolean("active", false);
        }

        public boolean isReusable() {
            return object != null && object.optBoolean("reusable", true);
        }

        public boolean isWarm() {
            return isActive() || getWarmUntil() > System.currentTimeMillis();
        }
    }

    public static void recordClaim(
            Context context,
            String mediaKey,
            String title,
            String mediaType,
            String videoId,
            int season,
            int episode,
            LocalTorrentPlaybackResolver.PlaybackResult result) {

        if (context == null || result == null || !result.isTorrent()
                || result.getTorrent() == null || result.getSource() == null
                || safe(result.getHash()).isEmpty()) {
            return;
        }

        final Context app = context.getApplicationContext();

        if (!StreamixSettings.isKeepRecentTorrents(app)) {
            return;
        }

        final TorrServerFileResolver.ResolvedTorrent torrent = result.getTorrent();
        final StreamSource source = result.getSource();
        final long now = System.currentTimeMillis();
        final String server = normalizeServer(torrent.getServerBaseUrl());
        final String hash = safe(result.getHash()).toLowerCase(Locale.US);

        JSONObject item = new JSONObject();

        try {
            item.put("id", buildRecordId(server, mediaKey));
            item.put("media_key", safe(mediaKey));
            item.put("title", safe(title));
            item.put("media_type", safe(mediaType));
            item.put("video_id", safe(videoId));
            item.put("season", Math.max(0, season));
            item.put("episode", Math.max(0, episode));
            item.put("hash", hash);
            item.put("file_id", torrent.getFileId());
            item.put("file_name", safe(torrent.getFileName()));
            item.put("file_size", Math.max(0L, torrent.getFileSize()));
            item.put("server_url", server);
            item.put("torrent_link", safe(torrent.getTorrentLink()));
            item.put("source", source.toTransportJson());
            item.put("quality", safe(source.getQualityLabel()));
            item.put("addon", safe(source.getAddonName()));
            item.put("release_type", safe(source.getReleaseType()));
            item.put("codec", safe(source.getCodec()));
            item.put("peers", Math.max(0, source.getPeers()));
            item.put("last_used", now);
            item.put("active", true);
            item.put("warm_until", Long.MAX_VALUE);
            item.put("reusable", true);
            item.put("reuse_failures", 0);
        } catch (Exception e) {
            Log.w(TAG, "Unable to create recent torrent record", e);
            return;
        }

        final ArrayList<JSONObject> evicted = new ArrayList<JSONObject>();

        synchronized (LOCK) {
            ArrayList<JSONObject> items = loadList(app);
            String id = item.optString("id", "");
            boolean replaced = false;

            for (int i = 0; i < items.size(); i++) {
                if (id.equals(items.get(i).optString("id", ""))) {
                    items.set(i, item);
                    replaced = true;
                    break;
                }
            }

            if (!replaced) {
                items.add(item);
            }

            sortNewest(items);

            int limit = StreamixSettings.getRecentTorrentLimit(app);
            while (items.size() > limit) {
                evicted.add(items.remove(items.size() - 1));
            }

            saveList(app, items);

            for (JSONObject old : evicted) {
                if (!hasHashReference(
                        items,
                        old.optString("server_url", ""),
                        old.optString("hash", ""))) {
                    removeFromServerAsync(app, old);
                }
            }
        }

        promoteToDatabaseAsync(app, item);
    }

    public static void onPlaybackReleased(
            Context context,
            LocalTorrentPlaybackResolver.PlaybackResult result) {

        if (context == null || result == null || !result.isTorrent()
                || result.getTorrent() == null) {
            return;
        }

        final Context app = context.getApplicationContext();

        if (!StreamixSettings.isKeepRecentTorrents(app)) {
            LocalTorrentPlaybackResolver.release(result);
            return;
        }

        final String server = normalizeServer(result.getTorrent().getServerBaseUrl());
        final String hash = safe(result.getHash()).toLowerCase(Locale.US);
        final long now = System.currentTimeMillis();
        final long warmMs =
                StreamixSettings.getKeepWarmMinutes(app) * 60L * 1000L;

        String recordId = "";

        synchronized (LOCK) {
            ArrayList<JSONObject> items = loadList(app);
            JSONObject match = findNewestByServerHash(items, server, hash);

            if (match == null) {
                LocalTorrentPlaybackResolver.release(result);
                return;
            }

            try {
                match.put("active", false);
                match.put("last_used", now);
                match.put("warm_until", now + warmMs);
            } catch (Exception ignored) {
            }

            recordId = match.optString("id", "");
            sortNewest(items);
            saveList(app, items);
        }

        scheduleWarmDrop(app, recordId, warmMs);
    }

    public static StreamSource findReusableSource(
            Context context,
            String mediaKey) {

        if (context == null || safe(mediaKey).isEmpty()
                || !StreamixSettings.isKeepRecentTorrents(context)) {
            return null;
        }

        maintenance(context);

        synchronized (LOCK) {
            JSONObject object = findByMediaKey(loadList(context), mediaKey);

            if (object == null || !object.optBoolean("reusable", true)) {
                return null;
            }

            long age = System.currentTimeMillis()
                    - Math.max(0L, object.optLong("last_used", 0L));

            if (age < 0L || age > REUSE_MAX_AGE_MS) {
                return null;
            }

            JSONObject sourceJson = object.optJSONObject("source");
            if (sourceJson == null) {
                return null;
            }

            try {
                return StreamSource.fromTransportJson(sourceJson);
            } catch (Exception e) {
                return null;
            }
        }
    }

    public static void markReuseFailed(Context context, String mediaKey) {
        if (context == null || safe(mediaKey).isEmpty()) {
            return;
        }

        synchronized (LOCK) {
            ArrayList<JSONObject> items = loadList(context);
            JSONObject object = findByMediaKey(items, mediaKey);

            if (object == null) {
                return;
            }

            int failures = Math.max(0, object.optInt("reuse_failures", 0)) + 1;

            try {
                object.put("reuse_failures", failures);
                if (failures >= 2) {
                    object.put("reusable", false);
                }
            } catch (Exception ignored) {
            }

            saveList(context, items);
        }
    }

    public static List<Record> getRecords(Context context) {
        if (context == null) {
            return Collections.emptyList();
        }

        maintenance(context);

        synchronized (LOCK) {
            ArrayList<JSONObject> items = loadList(context);
            sortNewest(items);

            ArrayList<Record> records = new ArrayList<Record>();
            for (JSONObject item : items) {
                records.add(new Record(item));
            }
            return records;
        }
    }

    public static int count(Context context) {
        if (context == null) {
            return 0;
        }

        synchronized (LOCK) {
            return loadList(context).size();
        }
    }

    public static void remove(
            Context context,
            String recordId,
            Runnable callback) {

        if (context == null || safe(recordId).isEmpty()) {
            if (callback != null) callback.run();
            return;
        }

        final Context app = context.getApplicationContext();
        JSONObject removed = null;
        boolean stillReferenced = false;

        synchronized (LOCK) {
            ArrayList<JSONObject> items = loadList(app);

            for (int i = items.size() - 1; i >= 0; i--) {
                JSONObject item = items.get(i);
                if (recordId.equals(item.optString("id", ""))) {
                    removed = item;
                    items.remove(i);
                    break;
                }
            }

            if (removed != null) {
                stillReferenced = hasHashReference(
                        items,
                        removed.optString("server_url", ""),
                        removed.optString("hash", "")
                );
            }

            saveList(app, items);
        }

        final JSONObject removedFinal = removed;
        final boolean referencedFinal = stillReferenced;

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                if (removedFinal != null && !referencedFinal) {
                    removeFromServer(app, removedFinal);
                }

                if (callback != null) {
                    MAIN.post(callback);
                }
            }
        });
    }

    public static void clearAll(Context context, Runnable callback) {
        if (context == null) {
            if (callback != null) callback.run();
            return;
        }

        final Context app = context.getApplicationContext();
        final ArrayList<JSONObject> old;

        synchronized (LOCK) {
            old = loadList(app);
            saveList(app, new ArrayList<JSONObject>());
        }

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                Set<String> done = new HashSet<String>();

                for (JSONObject item : old) {
                    String key = normalizeServer(item.optString("server_url", ""))
                            + "|" + safe(item.optString("hash", "")).toLowerCase(Locale.US);

                    if (done.add(key)) {
                        removeFromServer(app, item);
                    }
                }

                if (callback != null) {
                    MAIN.post(callback);
                }
            }
        });
    }

    /**
     * Cleans up delayed warm entries after app/process restarts.
     */
    public static void maintenance(Context context) {
        if (context == null) {
            return;
        }

        final Context app = context.getApplicationContext();
        final long now = System.currentTimeMillis();
        final ArrayList<String> expiredIds = new ArrayList<String>();
        final ArrayList<JSONObject> evicted = new ArrayList<JSONObject>();

        synchronized (LOCK) {
            ArrayList<JSONObject> items = loadList(app);
            boolean changed = false;

            sortNewest(items);

            int limit = StreamixSettings.getRecentTorrentLimit(app);
            while (items.size() > limit) {
                evicted.add(items.remove(items.size() - 1));
                changed = true;
            }

            for (JSONObject item : items) {
                boolean active = item.optBoolean("active", false);
                long lastUsed = item.optLong("last_used", 0L);

                /*
                 * Process death can leave a stale "active" bit. Do not keep a
                 * swarm permanently warm because Android killed Streamix.
                 */
                if (active && lastUsed > 0L && now - lastUsed > STALE_ACTIVE_MS) {
                    try {
                        item.put("active", false);
                        item.put("warm_until", 0L);
                        active = false;
                        changed = true;
                    } catch (Exception ignored) {
                    }
                }

                if (!active && item.optLong("warm_until", 0L) <= now) {
                    expiredIds.add(item.optString("id", ""));
                }
            }

            if (changed) {
                saveList(app, items);
            }

            for (JSONObject old : evicted) {
                if (!hasHashReference(
                        items,
                        old.optString("server_url", ""),
                        old.optString("hash", ""))) {
                    removeFromServerAsync(app, old);
                }
            }
        }

        for (String id : expiredIds) {
            scheduleWarmDrop(app, id, 0L);
        }
    }

    private static void scheduleWarmDrop(
            final Context context,
            final String recordId,
            long delayMs) {

        if (context == null || safe(recordId).isEmpty()) {
            return;
        }

        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                dropIfExpired(context.getApplicationContext(), recordId);
            }
        }, Math.max(0L, delayMs));
    }

    private static void dropIfExpired(Context context, String recordId) {
        JSONObject target = null;
        long reschedule = -1L;

        synchronized (LOCK) {
            ArrayList<JSONObject> items = loadList(context);

            for (JSONObject item : items) {
                if (!recordId.equals(item.optString("id", ""))) {
                    continue;
                }

                if (item.optBoolean("active", false)) {
                    return;
                }

                long remaining =
                        item.optLong("warm_until", 0L) - System.currentTimeMillis();

                if (remaining > 0L) {
                    reschedule = remaining;
                } else {
                    target = cloneObject(item);
                }
                break;
            }
        }

        if (reschedule > 0L) {
            scheduleWarmDrop(context, recordId, reschedule);
            return;
        }

        if (target == null) {
            return;
        }

        final JSONObject targetFinal = target;
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                dropFromServer(context, targetFinal);
            }
        });
    }

    private static void promoteToDatabaseAsync(
            final Context context,
            final JSONObject item) {

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String link = safe(item.optString("torrent_link", ""));
                    if (link.isEmpty()) {
                        return;
                    }

                    JSONObject body = new JSONObject();
                    body.put("action", "add");
                    body.put("link", link);
                    body.put("title", item.optString("title", ""));
                    body.put("category", item.optString("media_type", ""));
                    body.put("save_to_db", true);

                    postTorrentRequest(
                            context,
                            item.optString("server_url", ""),
                            body
                    );
                } catch (Exception e) {
                    Log.w(TAG, "Unable to save recent torrent to TorrServer DB: "
                            + e.getMessage());
                }
            }
        });
    }

    private static void dropFromServer(Context context, JSONObject item) {
        try {
            String hash = safe(item.optString("hash", ""));
            if (hash.isEmpty()) return;

            JSONObject body = new JSONObject();
            body.put("action", "drop");
            body.put("hash", hash);

            postTorrentRequest(
                    context,
                    item.optString("server_url", ""),
                    body
            );
        } catch (Exception e) {
            Log.w(TAG, "Unable to drop recent torrent: " + e.getMessage());
        }
    }

    private static void removeFromServerAsync(
            final Context context,
            final JSONObject item) {

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                removeFromServer(context, item);
            }
        });
    }

    private static void removeFromServer(Context context, JSONObject item) {
        try {
            String hash = safe(item.optString("hash", ""));
            if (hash.isEmpty()) return;

            JSONObject body = new JSONObject();
            body.put("action", "rem");
            body.put("hash", hash);

            postTorrentRequest(
                    context,
                    item.optString("server_url", ""),
                    body
            );
        } catch (Exception e) {
            Log.w(TAG, "Unable to remove recent torrent: " + e.getMessage());
        }
    }

    private static String postTorrentRequest(
            Context context,
            String baseUrl,
            JSONObject body) throws Exception {

        HttpURLConnection connection = null;

        try {
            String base = normalizeServer(baseUrl);
            if (base.isEmpty()) {
                throw new Exception("Missing TorrServer URL.");
            }

            connection = (HttpURLConnection)
                    new URL(base + "/torrents").openConnection();

            connection.setRequestMethod("POST");
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(9000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");

            applyAuth(context, base, connection);

            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            OutputStream output = connection.getOutputStream();
            output.write(payload);
            output.flush();
            output.close();

            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 400
                    ? connection.getInputStream()
                    : connection.getErrorStream();

            String response = readAll(input);

            if (code < 200 || code >= 300) {
                throw new Exception("TorrServer HTTP " + code
                        + (response.isEmpty() ? "" : ": " + response));
            }

            return response;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void applyAuth(
            Context context,
            String baseUrl,
            HttpURLConnection connection) {

        if (context == null || connection == null) {
            return;
        }

        String configured = normalizeServer(
                StreamixSettings.getPrivateTorrServerUrl(context)
        );

        if (configured.isEmpty()
                || !configured.equalsIgnoreCase(normalizeServer(baseUrl))) {
            return;
        }

        String username = safe(
                StreamixSettings.getPrivateTorrServerUsername(context)
        );

        if (username.isEmpty()) {
            return;
        }

        String password = SecureTokenStore.getPrivateServerPassword(context);
        String raw = username + ":" + (password == null ? "" : password);
        String token = Base64.encodeToString(
                raw.getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP
        );

        connection.setRequestProperty("Authorization", "Basic " + token);
    }

    private static ArrayList<JSONObject> loadList(Context context) {
        ArrayList<JSONObject> result = new ArrayList<JSONObject>();

        try {
            String raw = prefs(context).getString(KEY_ITEMS, "[]");
            JSONArray array = new JSONArray(raw == null ? "[]" : raw);

            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) {
                    result.add(item);
                }
            }
        } catch (Exception ignored) {
        }

        return result;
    }

    private static void saveList(Context context, List<JSONObject> items) {
        JSONArray array = new JSONArray();

        if (items != null) {
            for (JSONObject item : items) {
                if (item != null) array.put(item);
            }
        }

        prefs(context)
                .edit()
                .putString(KEY_ITEMS, array.toString())
                .apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONObject findByMediaKey(
            List<JSONObject> items,
            String mediaKey) {

        String wanted = safe(mediaKey);

        for (JSONObject item : items) {
            if (wanted.equals(item.optString("media_key", ""))) {
                return item;
            }
        }

        return null;
    }

    private static JSONObject findNewestByServerHash(
            List<JSONObject> items,
            String server,
            String hash) {

        String wantedServer = normalizeServer(server);
        String wantedHash = safe(hash).toLowerCase(Locale.US);

        JSONObject best = null;
        long bestTime = Long.MIN_VALUE;

        for (JSONObject item : items) {
            if (!wantedServer.equalsIgnoreCase(
                    normalizeServer(item.optString("server_url", "")))) {
                continue;
            }

            if (!wantedHash.equalsIgnoreCase(
                    item.optString("hash", ""))) {
                continue;
            }

            long time = item.optLong("last_used", 0L);
            if (time > bestTime) {
                best = item;
                bestTime = time;
            }
        }

        return best;
    }

    private static boolean hasHashReference(
            List<JSONObject> items,
            String server,
            String hash) {

        return findNewestByServerHash(items, server, hash) != null;
    }

    private static void sortNewest(List<JSONObject> items) {
        Collections.sort(items, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject left, JSONObject right) {
                long a = left != null ? left.optLong("last_used", 0L) : 0L;
                long b = right != null ? right.optLong("last_used", 0L) : 0L;
                return a == b ? 0 : (a > b ? -1 : 1);
            }
        });
    }

    private static JSONObject cloneObject(JSONObject object) {
        if (object == null) return null;

        try {
            return new JSONObject(object.toString());
        } catch (Exception e) {
            return null;
        }
    }

    private static String buildRecordId(String server, String mediaKey) {
        return Integer.toHexString(
                (safe(server) + "|" + safe(mediaKey)).hashCode()
        );
    }

    private static String normalizeServer(String value) {
        String result = safe(value);

        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }

        if (!result.isEmpty()
                && !result.startsWith("http://")
                && !result.startsWith("https://")) {
            result = "http://" + result;
        }

        return result;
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

        try {
            reader.close();
        } catch (Exception ignored) {
        }

        return text.toString();
    }

    private static String string(JSONObject object, String key) {
        return object == null ? "" : safe(object.optString(key, ""));
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
