package org.mayweb.streamix.youtube;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Local watch history for YouTube videos (resume position + what Continue
 * Watching needs to draw a card). Lives only on the device: YouTube videos have
 * no TMDb id, so they never touch the backend progress sync.
 *
 * Newest first, capped at 30 entries. Entries under 15 s or within the last
 * 30 s of the video are removed (nothing to resume).
 */
public final class YouTubeResume {

    public static final class Entry {
        public final String videoId;
        public final String title;
        public final String channel;
        public final String posterUrl;
        public final long positionSeconds;
        public final long durationSeconds;
        public final long watchedAt;

        Entry(String videoId, String title, String channel, String posterUrl,
              long positionSeconds, long durationSeconds, long watchedAt) {
            this.videoId = videoId;
            this.title = title;
            this.channel = channel;
            this.posterUrl = posterUrl;
            this.positionSeconds = positionSeconds;
            this.durationSeconds = durationSeconds;
            this.watchedAt = watchedAt;
        }
    }

    private static final String PREFS = "streamix_youtube_resume";
    private static final String KEY_LIST = "history_v2";
    private static final int LIMIT = 30;
    private static final Object LOCK = new Object();

    private YouTubeResume() {
    }

    public static long get(Context context, String videoId) {
        if (context == null || videoId == null || videoId.isEmpty()) return 0L;
        for (Entry entry : list(context)) {
            if (entry.videoId.equals(videoId)) return entry.positionSeconds;
        }
        return 0L;
    }

    public static List<Entry> list(Context context) {
        List<Entry> out = new ArrayList<Entry>();
        if (context == null) return out;

        synchronized (LOCK) {
            try {
                String raw = prefs(context).getString(KEY_LIST, "");
                if (raw == null || raw.isEmpty()) return out;
                JSONArray array = new JSONArray(raw);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject o = array.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id", "");
                    if (id.isEmpty()) continue;
                    out.add(new Entry(
                            id,
                            o.optString("title", ""),
                            o.optString("channel", ""),
                            o.optString("poster", ""),
                            o.optLong("pos", 0L),
                            o.optLong("dur", 0L),
                            o.optLong("at", 0L)));
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    public static void save(
            Context context,
            String videoId,
            String title,
            String channel,
            String posterUrl,
            long positionSeconds,
            long durationSeconds) {

        if (context == null || videoId == null || videoId.isEmpty()) return;

        // Nothing has loaded yet (duration unknown): never overwrite real progress.
        if (durationSeconds <= 0) return;

        boolean finished = positionSeconds >= durationSeconds - 30;
        if (positionSeconds < 15 || finished) {
            remove(context, videoId);
            return;
        }

        synchronized (LOCK) {
            List<Entry> entries = list(context);
            List<Entry> next = new ArrayList<Entry>();

            next.add(new Entry(
                    videoId,
                    title == null ? "" : title,
                    channel == null ? "" : channel,
                    posterUrl == null ? "" : posterUrl,
                    positionSeconds,
                    durationSeconds,
                    System.currentTimeMillis()));

            for (Entry entry : entries) {
                if (!entry.videoId.equals(videoId) && next.size() < LIMIT) next.add(entry);
            }
            write(context, next);
        }
    }

    public static void remove(Context context, String videoId) {
        if (context == null || videoId == null || videoId.isEmpty()) return;

        synchronized (LOCK) {
            List<Entry> next = new ArrayList<Entry>();
            boolean changed = false;
            for (Entry entry : list(context)) {
                if (entry.videoId.equals(videoId)) changed = true;
                else next.add(entry);
            }
            if (changed) write(context, next);
        }
    }

    private static void write(Context context, List<Entry> entries) {
        try {
            JSONArray array = new JSONArray();
            for (Entry entry : entries) {
                JSONObject o = new JSONObject();
                o.put("id", entry.videoId);
                o.put("title", entry.title);
                o.put("channel", entry.channel);
                o.put("poster", entry.posterUrl);
                o.put("pos", entry.positionSeconds);
                o.put("dur", entry.durationSeconds);
                o.put("at", entry.watchedAt);
                array.put(o);
            }
            prefs(context).edit().putString(KEY_LIST, array.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
