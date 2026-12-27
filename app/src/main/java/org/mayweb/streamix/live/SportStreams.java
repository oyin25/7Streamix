package org.mayweb.streamix.live;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Turns "the user tapped an event" into an ordered list of playable streams.
 *
 * Every add-on that listed the event is asked in parallel, plus any other
 * installed add-on that explicitly declares it can stream this id. The best
 * source is first; the rest are kept as automatic fallbacks for the player.
 */
public final class SportStreams {

    private static final long TOTAL_TIMEOUT_MS = 16000L;
    private static final long GRACE_AFTER_FIRST_MS = 1200L;
    private static final int MAX_EXTRA_ADDONS = 4;
    private static final int MAX_CANDIDATES = 12;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final ExecutorService POOL = Executors.newCachedThreadPool(
            new ThreadFactory() {
                @Override
                public Thread newThread(Runnable runnable) {
                    Thread thread = new Thread(runnable, "SportStreams");
                    thread.setDaemon(true);
                    return thread;
                }
            });

    private SportStreams() {
    }

    // ---------------------------------------------------------------------
    // Types
    // ---------------------------------------------------------------------

    public static final class Candidate {
        public final String label;
        public final String sourceName;
        public final String url;
        public final String mime;
        public final HashMap<String, String> headers;
        final int score;

        Candidate(
                String label,
                String sourceName,
                String url,
                String mime,
                HashMap<String, String> headers,
                int score) {

            this.label = label;
            this.sourceName = sourceName;
            this.url = url;
            this.mime = mime;
            this.headers = headers;
            this.score = score;
        }

        public JSONObject toJson() {
            JSONObject object = new JSONObject();
            try {
                object.put("label", label);
                object.put("source", sourceName);
                object.put("url", url);
                object.put("mime", mime);

                JSONObject headerObject = new JSONObject();
                for (java.util.Map.Entry<String, String> entry
                        : headers.entrySet()) {
                    headerObject.put(entry.getKey(), entry.getValue());
                }
                object.put("headers", headerObject);
            } catch (Exception ignored) {
            }
            return object;
        }
    }

    public static final class Result {
        public final ArrayList<Candidate> candidates;
        /** Add-on only offered torrent links. */
        public final boolean torrentOnly;
        /** Add-on only offered links that open in another app. */
        public final boolean externalOnly;
        public final boolean unreachable;
        public final String message;

        Result(
                ArrayList<Candidate> candidates,
                boolean torrentOnly,
                boolean externalOnly,
                boolean unreachable,
                String message) {

            this.candidates = candidates;
            this.torrentOnly = torrentOnly;
            this.externalOnly = externalOnly;
            this.unreachable = unreachable;
            this.message = message == null ? "" : message;
        }

        public boolean hasStreams() {
            return !candidates.isEmpty();
        }
    }

    public interface Callback {
        /** Delivered on the main thread unless the request was cancelled. */
        void onResult(Result result);
    }

    public static final class Handle {
        private volatile boolean cancelled;

        public void cancel() {
            cancelled = true;
        }

        boolean isCancelled() {
            return cancelled;
        }
    }

    private static final class Query {
        final SportSource source;
        final String type;
        final String id;
        final boolean home;

        Query(SportSource source, String type, String id, boolean home) {
            this.source = source;
            this.type = type;
            this.id = id;
            this.home = home;
        }
    }

    /** Streams parsed from one add-on response. */
    static final class Parsed {
        final ArrayList<Candidate> playable = new ArrayList<Candidate>();
        boolean sawTorrent;
        boolean sawExternal;
    }

    // ---------------------------------------------------------------------
    // Resolve
    // ---------------------------------------------------------------------

    public static Handle resolve(
            final Context context,
            final SportEvent event,
            final Callback callback) {

        final Handle handle = new Handle();
        final Context app = context.getApplicationContext();

        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Result result;
                try {
                    result = doResolve(app, event, handle);
                } catch (Exception failure) {
                    result = new Result(
                            new ArrayList<Candidate>(),
                            false, false, true,
                            "Couldn't start the stream.");
                }

                final Result finalResult = result;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!handle.isCancelled() && callback != null) {
                            callback.onResult(finalResult);
                        }
                    }
                });
            }
        });

        return handle;
    }

    private static Result doResolve(
            Context context,
            SportEvent event,
            final Handle handle) throws Exception {

        ArrayList<Query> queries = buildQueries(context, event);

        if (queries.isEmpty()) {
            return new Result(
                    new ArrayList<Candidate>(),
                    false, false, false,
                    "None of your add-ons can stream this event.");
        }

        final ArrayList<Candidate> all = new ArrayList<Candidate>();
        final boolean[] flags = new boolean[3]; // torrent, external, reached
        final CountDownLatch done = new CountDownLatch(queries.size());
        final AtomicBoolean firstOk = new AtomicBoolean(false);

        for (final Query query : queries) {
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (!handle.isCancelled()) {
                            JSONObject root = SportHttp.getJson(
                                    query.source.streamUrl(query.type, query.id),
                                    8000,
                                    12000);

                            Parsed parsed = parseStreams(
                                    query.source.name, root, query.home);

                            synchronized (all) {
                                flags[2] = true;
                                all.addAll(parsed.playable);
                                if (parsed.sawTorrent) flags[0] = true;
                                if (parsed.sawExternal) flags[1] = true;
                            }

                            if (!parsed.playable.isEmpty()) {
                                firstOk.set(true);
                            }
                        }
                    } catch (Exception ignored) {
                        // One add-on failing must not stop the others.
                    } finally {
                        done.countDown();
                    }
                }
            });
        }

        long started = System.currentTimeMillis();
        long firstOkAt = 0L;

        while (!handle.isCancelled()) {
            if (done.getCount() == 0L) break;

            long now = System.currentTimeMillis();
            if (firstOk.get()) {
                if (firstOkAt == 0L) firstOkAt = now;
                if (now - firstOkAt >= GRACE_AFTER_FIRST_MS) break;
            }
            if (now - started >= TOTAL_TIMEOUT_MS) break;

            Thread.sleep(40L);
        }

        ArrayList<Candidate> ranked;
        boolean torrent;
        boolean external;
        boolean reached;

        synchronized (all) {
            ranked = rank(all);
            torrent = flags[0];
            external = flags[1];
            reached = flags[2];
        }

        if (!ranked.isEmpty()) {
            return new Result(ranked, false, false, false, "");
        }

        return new Result(
                ranked,
                torrent,
                external,
                !reached,
                reached ? "" : "Couldn't reach your sports add-ons.");
    }

    private static ArrayList<Query> buildQueries(
            Context context,
            SportEvent event) {

        ArrayList<Query> queries = new ArrayList<Query>();
        HashSet<String> seen = new HashSet<String>();

        for (SportEvent.Ref ref : event.refs) {
            if (!ref.source.canStream(ref.type, ref.id)) continue;

            String key = ref.source.key + "|" + ref.type + "|" + ref.id;
            if (seen.add(key)) {
                queries.add(new Query(ref.source, ref.type, ref.id, true));
            }
        }

        if (event.refs.isEmpty() || event.state == SportEvent.State.CHANNEL) {
            return queries;
        }

        SportEvent.Ref first = event.refs.get(0);
        int extras = 0;

        for (SportSource other
                : SportSource.allInstalledForStreams(context)) {

            if (extras >= MAX_EXTRA_ADDONS) break;
            if (!other.canStreamStrict(first.type, first.id)) continue;

            String key = other.key + "|" + first.type + "|" + first.id;
            if (seen.add(key)) {
                queries.add(new Query(other, first.type, first.id, false));
                extras++;
            }
        }

        return queries;
    }

    // ---------------------------------------------------------------------
    // Parsing and ranking
    // ---------------------------------------------------------------------

    static Parsed parseStreams(
            String sourceName,
            JSONObject root,
            boolean home) {

        Parsed parsed = new Parsed();
        JSONArray streams = root == null ? null : root.optJSONArray("streams");
        if (streams == null) return parsed;

        for (int i = 0; i < streams.length(); i++) {
            JSONObject raw = streams.optJSONObject(i);
            if (raw == null) continue;

            String url = raw.optString("url", "").trim();
            String lower = url.toLowerCase(Locale.US);
            boolean http = lower.startsWith("http://")
                    || lower.startsWith("https://");

            if (!http) {
                if (!raw.optString("infoHash", "").trim().isEmpty()
                        || lower.startsWith("magnet:")) {
                    parsed.sawTorrent = true;
                } else if (!raw.optString("externalUrl", "").trim().isEmpty()
                        || !raw.optString("ytId", "").trim().isEmpty()) {
                    parsed.sawExternal = true;
                }
                continue;
            }

            if (isPlaceholder(lower)) continue;

            String name = firstLine(raw.optString("name", ""));
            String title = firstLine(raw.optString("title",
                    raw.optString("description", "")));

            String label = name;
            if (label.isEmpty()) label = title;
            if (label.isEmpty()) label = sourceName;
            if (!name.isEmpty() && !title.isEmpty()
                    && !title.equalsIgnoreCase(name)
                    && label.length() + title.length() < 56) {
                label = name + " \u00B7 " + title;
            }

            JSONObject hints = raw.optJSONObject("behaviorHints");
            HashMap<String, String> headers = readHeaders(hints);

            boolean notWebReady = hints != null
                    && hints.optBoolean("notWebReady", false);

            String text = name + " " + title + " "
                    + raw.optString("description", "");

            int score = score(lower, text, notWebReady, home, i);

            parsed.playable.add(new Candidate(
                    label,
                    sourceName,
                    url,
                    guessMime(lower),
                    headers,
                    score));
        }

        return parsed;
    }

    static int score(
            String lowerUrl,
            String text,
            boolean notWebReady,
            boolean home,
            int position) {

        int score = 50;
        String lowerText = text.toLowerCase(Locale.US);

        if (lowerUrl.contains(".m3u8") || lowerUrl.contains("/hls")) score += 25;
        else if (lowerUrl.contains(".mpd")) score += 15;
        else if (lowerUrl.contains(".mp4")) score += 10;
        else if (lowerUrl.contains(".ts")) score += 5;

        if (lowerText.contains("2160") || lowerText.contains("4k")
                || lowerText.contains("uhd")) score += 24;
        else if (lowerText.contains("1080") || lowerText.contains("fhd")) score += 20;
        else if (lowerText.contains("720") || lowerText.matches("(?s).*\\bhd\\b.*")) score += 14;
        else if (lowerText.contains("480")) score += 4;

        if (lowerText.contains("backup")) score -= 3;
        if (notWebReady) score -= 8;
        if (home) score += 6;

        // Add-ons list their best source first.
        score -= Math.min(position, 10);

        return score;
    }

    static ArrayList<Candidate> rank(ArrayList<Candidate> input) {
        ArrayList<Candidate> sorted = new ArrayList<Candidate>(input);

        // Stable sort keeps the add-on's own order for equal scores.
        Collections.sort(sorted, new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                return b.score - a.score;
            }
        });

        ArrayList<Candidate> result = new ArrayList<Candidate>();
        HashSet<String> urls = new HashSet<String>();

        for (Candidate candidate : sorted) {
            if (urls.add(candidate.url) && result.size() < MAX_CANDIDATES) {
                result.add(candidate);
            }
        }
        return result;
    }

    private static HashMap<String, String> readHeaders(JSONObject hints) {
        HashMap<String, String> headers = new HashMap<String, String>();
        if (hints == null) return headers;

        JSONObject proxy = hints.optJSONObject("proxyHeaders");
        collectHeaders(proxy == null ? null : proxy.optJSONObject("request"), headers);
        collectHeaders(hints.optJSONObject("headers"), headers);
        return headers;
    }

    private static void collectHeaders(
            JSONObject object,
            HashMap<String, String> out) {

        if (object == null) return;

        JSONArray names = object.names();
        if (names == null) return;

        for (int i = 0; i < names.length(); i++) {
            String key = names.optString(i, "");
            String value = object.optString(key, "");
            if (!key.isEmpty() && !value.isEmpty()) out.put(key, value);
        }
    }

    private static String guessMime(String lowerUrl) {
        if (lowerUrl.contains(".m3u8")) return "application/x-mpegURL";
        if (lowerUrl.contains(".mpd")) return "application/dash+xml";
        return "";
    }

    private static String firstLine(String value) {
        if (value == null) return "";
        String clean = value.trim();
        int newline = clean.indexOf('\n');
        if (newline >= 0) clean = clean.substring(0, newline).trim();
        return clean;
    }

    /** Public demo clips add-ons return when the real feed is not ready. */
    static boolean isPlaceholder(String lowerUrl) {
        return lowerUrl.contains("demo.unified-streaming.com")
                || lowerUrl.contains("tears-of-steel")
                || lowerUrl.contains("tearsofsteel")
                || lowerUrl.contains("bigbuckbunny")
                || lowerUrl.contains("big-buck-bunny")
                || lowerUrl.contains("bbb_sunflower")
                || lowerUrl.contains("/sintel/")
                || lowerUrl.contains("sample-videos.com")
                || lowerUrl.contains("test-videos.co.uk")
                || lowerUrl.contains("storage.googleapis.com/shaka-demo-assets")
                || lowerUrl.contains("commondatastorage.googleapis.com/gtv-videos-bucket/sample")
                || lowerUrl.contains("test-streams.mux.dev")
                || lowerUrl.contains("dash.akamaized.net/akamai/bbb")
                || lowerUrl.contains("bitdash-a.akamaihd.net/content/sintel")
                || lowerUrl.contains("/sample/")
                || lowerUrl.contains("sample-video")
                || lowerUrl.contains("test-stream");
    }
}
