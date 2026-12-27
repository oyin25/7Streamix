package org.mayweb.streamix.live;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads sports events from every installed sports add-on.
 *
 * What "LIVE" means is decided here, add-on neutral, in this order:
 *   1. an explicit flag in the meta ("live": true, status "live" ...)
 *   2. a LIVE marker in the title / release info
 *   3. the start time against a typical duration for that sport
 *   4. the catalog the row came from ("Live Now" => live)
 */
public final class SportRepository {

    /** Set to false to never fall back to the built-in StremVerse source. */
    public static final boolean BUILT_IN_FALLBACK = true;

    private static final int MAX_PAGES = 4;
    private static final int MAX_GENRE_OPTIONS = 8;
    private static final int MAX_EVENTS = 900;
    private static final long SOON_WINDOW_MS = 24L * 60L * 60L * 1000L;
    private static final long START_TOLERANCE_MS = 5L * 60L * 1000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final ExecutorService POOL = Executors.newFixedThreadPool(
            6,
            new ThreadFactory() {
                @Override
                public Thread newThread(Runnable runnable) {
                    Thread thread = new Thread(runnable, "SportRepository");
                    thread.setDaemon(true);
                    return thread;
                }
            });

    private SportRepository() {
    }

    // ---------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------

    public interface Listener {
        /** Called on the main thread, possibly many times while loading. */
        void onSnapshot(Snapshot snapshot);
    }

    public static final class SourceStatus {
        public final SportSource source;
        public boolean done;
        /** Set only when the add-on finished and produced no events at all. */
        public String error = "";
        public int events;
        String lastError = "";

        SourceStatus(SportSource source) {
            this.source = source;
        }
    }

    public static final class Snapshot {
        public final ArrayList<SportEvent> events;
        public final ArrayList<SourceStatus> sources;
        public final boolean loading;
        public final boolean usingBuiltIn;
        public final long loadedAt;
        final ArrayList<Raw> raws;

        Snapshot(
                ArrayList<SportEvent> events,
                ArrayList<SourceStatus> sources,
                boolean loading,
                boolean usingBuiltIn,
                long loadedAt,
                ArrayList<Raw> raws) {

            this.events = events;
            this.sources = sources;
            this.loading = loading;
            this.usingBuiltIn = usingBuiltIn;
            this.loadedAt = loadedAt;
            this.raws = raws;
        }

        /**
         * Re-evaluates LIVE / upcoming against the clock without touching the
         * network, so countdowns and "went live" transitions stay accurate.
         */
        public Snapshot refreshStates(long now) {
            return new Snapshot(
                    merge(raws, now),
                    sources,
                    loading,
                    usingBuiltIn,
                    loadedAt,
                    raws);
        }

        public int liveCount() {
            int count = 0;
            for (SportEvent event : events) {
                if (event.isLive()) count++;
            }
            return count;
        }

        public boolean hasAnySource() {
            return !sources.isEmpty();
        }

        public boolean allFailed() {
            if (sources.isEmpty()) return false;
            for (SourceStatus status : sources) {
                if (!status.done || status.error.isEmpty()) return false;
            }
            return true;
        }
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

    public static Handle load(final Context context, final Listener listener) {
        return start(context, listener, false);
    }

    /**
     * Light load for the Home screen: only live-oriented catalogs, one page
     * each, and never the built-in fallback source. A user with no sports
     * add-on installed costs zero network requests.
     */
    public static Handle loadHome(final Context context, final Listener listener) {
        return start(context, listener, true);
    }

    private static Handle start(
            final Context context,
            final Listener listener,
            final boolean home) {

        final Handle handle = new Handle();
        final Context app = context.getApplicationContext();

        POOL.execute(new Runnable() {
            @Override
            public void run() {
                runLoad(app, listener, handle, home);
            }
        });

        return handle;
    }

    /** Catalogs worth loading for the Home rail: "Live Now" style lists and generic "Today" lists. */
    private static ArrayList<SportSource.Catalog> catalogsFor(
            SportSource source,
            boolean home) {

        if (!home) return source.catalogs;

        ArrayList<SportSource.Catalog> picked = new ArrayList<SportSource.Catalog>();
        for (SportSource.Catalog catalog : source.catalogs) {
            boolean liveList = catalog.role == SportSource.ROLE_LIVE;
            boolean genericToday = catalog.role == SportSource.ROLE_EVENTS
                    && catalog.leagueHint.isEmpty();

            if ((liveList || genericToday) && !catalog.requiresGenre) {
                picked.add(catalog);
            }
            if (picked.size() >= 3) break;
        }
        return picked;
    }

    // ---------------------------------------------------------------------
    // Loading
    // ---------------------------------------------------------------------

    private static void runLoad(
            Context context,
            final Listener listener,
            final Handle handle,
            final boolean home) {

        ArrayList<SportSource> sources = SportSource.discover(context);
        boolean builtIn = false;

        if (sources.isEmpty() && BUILT_IN_FALLBACK && !home) {
            sources.add(SportSource.builtIn());
            builtIn = true;
        }

        final ArrayList<SourceStatus> statuses = new ArrayList<SourceStatus>();
        for (SportSource source : sources) {
            statuses.add(new SourceStatus(source));
        }

        final ArrayList<Raw> raws = new ArrayList<Raw>();
        final boolean usingBuiltIn = builtIn;
        final Object lock = new Object();

        int totalTasks = 0;
        for (SportSource source : sources) {
            totalTasks += catalogsFor(source, home).size();
        }

        final int[] pending = {totalTasks};
        final Publisher publisher = new Publisher(
                listener, handle, statuses, raws, usingBuiltIn, lock, pending);

        if (totalTasks == 0) {
            for (SourceStatus status : statuses) status.done = true;
            publisher.publish();
            return;
        }

        publisher.publish();

        for (final SourceStatus status : statuses) {
            final SportSource source = status.source;
            final ArrayList<SportSource.Catalog> toLoad = catalogsFor(source, home);
            final int[] remaining = {toLoad.size()};

            if (toLoad.isEmpty()) {
                synchronized (lock) {
                    status.done = true;
                }
            }

            for (final SportSource.Catalog catalog : toLoad) {
                POOL.execute(new Runnable() {
                    @Override
                    public void run() {
                        String error = "";
                        ArrayList<Raw> loaded = new ArrayList<Raw>();

                        try {
                            if (!handle.isCancelled()) {
                                loadCatalog(source, catalog, loaded, handle, home);
                            }
                        } catch (Exception failure) {
                            error = message(failure);
                        }

                        synchronized (lock) {
                            raws.addAll(loaded);
                            status.events += loaded.size();
                            if (!error.isEmpty()) status.lastError = error;
                            remaining[0]--;
                            pending[0]--;

                            if (remaining[0] <= 0) {
                                status.done = true;

                                // One broken catalog is not a broken add-on.
                                // Only report an error when nothing loaded.
                                if (status.events == 0) {
                                    status.error = status.lastError;
                                }
                            }
                        }

                        publisher.publish();
                    }
                });
            }
        }
    }

    /** Coalesces rapid catalog completions into few UI updates. */
    private static final class Publisher {
        private final Listener listener;
        private final Handle handle;
        private final ArrayList<SourceStatus> statuses;
        private final ArrayList<Raw> raws;
        private final boolean usingBuiltIn;
        private final Object lock;
        private final int[] pending;
        private long lastPostAt = 0L;
        private boolean scheduled = false;

        Publisher(
                Listener listener,
                Handle handle,
                ArrayList<SourceStatus> statuses,
                ArrayList<Raw> raws,
                boolean usingBuiltIn,
                Object lock,
                int[] pending) {

            this.listener = listener;
            this.handle = handle;
            this.statuses = statuses;
            this.raws = raws;
            this.usingBuiltIn = usingBuiltIn;
            this.lock = lock;
            this.pending = pending;
        }

        void publish() {
            if (handle.isCancelled()) return;

            final Snapshot snapshot;
            final boolean last;

            synchronized (lock) {
                last = pending[0] <= 0;
                long now = System.currentTimeMillis();

                // Always deliver the final snapshot; throttle intermediates.
                if (!last) {
                    if (scheduled) return;
                    if (now - lastPostAt < 350L && lastPostAt != 0L) {
                        scheduled = true;
                        MAIN.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                synchronized (lock) {
                                    scheduled = false;
                                }
                                POOL.execute(new Runnable() {
                                    @Override
                                    public void run() {
                                        publish();
                                    }
                                });
                            }
                        }, 350L);
                        return;
                    }
                }

                lastPostAt = now;

                ArrayList<SourceStatus> copy = new ArrayList<SourceStatus>();
                for (SourceStatus original : statuses) {
                    SourceStatus clone = new SourceStatus(original.source);
                    clone.done = original.done;
                    clone.error = original.error;
                    clone.lastError = original.lastError;
                    clone.events = original.events;
                    copy.add(clone);
                }

                ArrayList<Raw> rawCopy = new ArrayList<Raw>(raws);
                snapshot = new Snapshot(
                        merge(rawCopy, now),
                        copy,
                        !last,
                        usingBuiltIn,
                        now,
                        rawCopy);
            }

            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    if (!handle.isCancelled() && listener != null) {
                        listener.onSnapshot(snapshot);
                    }
                }
            });
        }
    }

    private static void loadCatalog(
            SportSource source,
            SportSource.Catalog catalog,
            ArrayList<Raw> out,
            Handle handle,
            boolean home) throws Exception {

        if (catalog.requiresGenre) {
            int count = 0;
            Exception last = null;

            for (String genre : catalog.genres) {
                if (handle.isCancelled() || count >= MAX_GENRE_OPTIONS) break;
                count++;

                try {
                    loadPages(
                            source, catalog,
                            "genre=" + Uri.encode(genre),
                            out, handle, home);
                } catch (Exception failure) {
                    last = failure;
                }
            }

            if (out.isEmpty() && last != null) throw last;
            return;
        }

        loadPages(source, catalog, catalog.fixedExtra, out, handle, home);
    }

    private static void loadPages(
            SportSource source,
            SportSource.Catalog catalog,
            String baseExtra,
            ArrayList<Raw> out,
            Handle handle,
            boolean home) throws Exception {

        int skip = 0;
        String previousFirstId = "";
        int maxPages = home ? 1 : MAX_PAGES;

        for (int page = 0; page < maxPages; page++) {
            if (handle.isCancelled()) return;

            String extra = baseExtra == null ? "" : baseExtra;
            if (skip > 0) {
                extra = extra.isEmpty() ? "skip=" + skip : extra + "&skip=" + skip;
            }

            JSONObject root = SportHttp.getJson(
                    source.catalogUrl(catalog, extra), 10000, 16000);

            JSONArray metas = root.optJSONArray("metas");
            if (metas == null || metas.length() == 0) return;

            ArrayList<Raw> pageItems = new ArrayList<Raw>();

            for (int i = 0; i < metas.length(); i++) {
                JSONObject meta = metas.optJSONObject(i);
                if (meta == null) continue;

                Raw raw = parseRaw(source, catalog, meta);
                if (raw != null) pageItems.add(raw);
            }

            if (pageItems.isEmpty()) return;

            String firstId = pageItems.get(0).id;

            // The same first row again means the add-on ignores "skip".
            if (page > 0 && firstId.equals(previousFirstId)) return;

            out.addAll(pageItems);

            if (!catalog.supportsSkip) return;

            previousFirstId = firstId;
            skip += metas.length();
        }
    }

    // ---------------------------------------------------------------------
    // Raw catalog rows
    // ---------------------------------------------------------------------

    /** One catalog row, before classification and merging. */
    static final class Raw {
        SportSource source;
        SportSource.Catalog catalog;
        String id = "";
        String type = "";
        String name = "";
        String poster = "";
        String background = "";
        String description = "";
        String releaseInfo = "";
        ArrayList<String> genres = new ArrayList<String>();
        /** null = unknown, otherwise the add-on's explicit live flag. */
        Boolean liveFlag = null;
        String status = "";
        long startMs = 0L;
        /** True when the time was found in the text, not in a data field. */
        boolean startFromText = false;
    }

    static Raw parseRaw(
            SportSource source,
            SportSource.Catalog catalog,
            JSONObject meta) {

        Raw raw = new Raw();
        raw.source = source;
        raw.catalog = catalog;
        raw.id = meta.optString("id", "").trim();
        raw.type = meta.optString("type", catalog.type).trim();
        if (raw.type.isEmpty()) raw.type = catalog.type;

        raw.name = meta.optString("name", meta.optString("title", "")).trim();
        raw.poster = url(meta.optString("poster", ""));
        raw.background = url(meta.optString(
                "background", meta.optString("backdrop", "")));
        raw.description = meta.optString("description", "").trim();
        raw.releaseInfo = meta.optString(
                "releaseInfo", meta.optString("release_info", "")).trim();

        JSONArray genres = meta.optJSONArray("genres");
        if (genres != null) {
            for (int i = 0; i < genres.length(); i++) {
                String value = genres.optString(i, "").trim();
                if (!value.isEmpty()) raw.genres.add(value);
            }
        } else {
            String single = meta.optString("genre", "").trim();
            if (!single.isEmpty()) raw.genres.add(single);
        }

        JSONObject hints = meta.optJSONObject("behaviorHints");

        if (meta.has("live")) {
            raw.liveFlag = Boolean.valueOf(meta.optBoolean("live", false));
        } else if (hints != null && hints.has("live")) {
            raw.liveFlag = Boolean.valueOf(hints.optBoolean("live", false));
        }

        raw.status = meta.optString("status", meta.optString("state", ""))
                .trim().toLowerCase(Locale.US);

        raw.startMs = parseStart(meta, hints, raw.releaseInfo);

        // Many add-ons only write the kickoff in the text. Read it from there.
        if (raw.startMs <= 0L) {
            long fromText = SportTextTime.extract(
                    System.currentTimeMillis(), raw.name, raw.releaseInfo, raw.description);
            if (fromText > 0L) {
                raw.startMs = fromText;
                raw.startFromText = true;
            }
        }

        if (raw.id.isEmpty() || raw.name.isEmpty()) return null;
        return raw;
    }

    private static String url(String value) {
        String clean = value == null ? "" : value.trim();
        String lower = clean.toLowerCase(Locale.US);
        return lower.startsWith("http://") || lower.startsWith("https://")
                ? clean
                : "";
    }

    private static final String[] START_KEYS = {
            "event_start_timestamp", "eventStartTimestamp", "startTimestamp",
            "start_timestamp", "startTime", "start_time", "start",
            "kickoff", "timestamp", "date_start"
    };

    private static final Pattern ISO = Pattern.compile(
            "(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2})(?::(\\d{2}))?"
                    + "(?:\\.\\d+)?\\s*(Z|[+-]\\d{2}:?\\d{2})?");

    static long parseStart(JSONObject meta, JSONObject hints, String releaseInfo) {
        for (String key : START_KEYS) {
            long value = readTime(meta, key);
            if (value > 0L) return value;
        }

        if (hints != null) {
            long value = readTime(hints, "eventStart");
            if (value > 0L) return value;
        }

        long fromReleased = readTime(meta, "released");
        if (fromReleased > 0L) return fromReleased;

        return isoToMillis(releaseInfo);
    }

    private static long readTime(JSONObject object, String key) {
        if (object == null || !object.has(key)) return 0L;

        Object value = object.opt(key);

        if (value instanceof Number) {
            return normalizeEpoch(((Number) value).longValue());
        }

        if (value instanceof String) {
            String text = ((String) value).trim();
            if (text.isEmpty()) return 0L;

            if (text.matches("\\d{9,13}")) {
                try {
                    return normalizeEpoch(Long.parseLong(text));
                } catch (Exception ignored) {
                    return 0L;
                }
            }
            return isoToMillis(text);
        }

        return 0L;
    }

    private static long normalizeEpoch(long value) {
        if (value <= 0L) return 0L;
        // Seconds vs milliseconds.
        return value < 100000000000L ? value * 1000L : value;
    }

    /** Date-only strings carry no kick-off time, so they return 0. */
    static long isoToMillis(String text) {
        if (text == null) return 0L;

        Matcher m = ISO.matcher(text);
        if (!m.find()) return 0L;

        try {
            java.util.Calendar calendar = java.util.Calendar.getInstance(
                    java.util.TimeZone.getTimeZone("UTC"), Locale.US);
            calendar.clear();
            calendar.set(
                    Integer.parseInt(m.group(1)),
                    Integer.parseInt(m.group(2)) - 1,
                    Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)),
                    Integer.parseInt(m.group(5)),
                    m.group(6) == null ? 0 : Integer.parseInt(m.group(6)));

            long millis = calendar.getTimeInMillis();
            String zone = m.group(7);

            if (zone != null && !zone.equals("Z")) {
                String digits = zone.substring(1).replace(":", "");
                int hours = Integer.parseInt(digits.substring(0, 2));
                int minutes = Integer.parseInt(digits.substring(2, 4));
                long offset = (hours * 60L + minutes) * 60000L;
                millis += zone.charAt(0) == '+' ? -offset : offset;
            }

            return millis;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    // ---------------------------------------------------------------------
    // Sport / league detection
    // ---------------------------------------------------------------------

    private static final class SportRule {
        final Pattern pattern;
        final String sport;

        SportRule(String regex, String sport) {
            this.pattern = Pattern.compile("(?i)" + regex);
            this.sport = sport;
        }
    }

    private static final SportRule[] SPORT_RULES = {
            new SportRule("horse\\s*racing|\\bhorses?\\b|greyhound", "Horse Racing"),
            new SportRule("american\\s*football|\\bnfl\\b|ncaaf|college\\s*football|\\bcfl\\b", "American Football"),
            new SportRule("ice\\s*hockey|\\bnhl\\b|\\bkhl\\b|hockey", "Hockey"),
            new SportRule("basketball|\\bnba\\b|euroleague|\\bwnba\\b|ncaab", "Basketball"),
            new SportRule("baseball|\\bmlb\\b|\\bnpb\\b", "Baseball"),
            new SportRule("\\bufc\\b|\\bmma\\b|bellator|\\bpfl\\b|one\\s*championship", "MMA"),
            new SportRule("boxing", "Boxing"),
            new SportRule("\\bwwe\\b|\\baew\\b|wrestling", "Wrestling"),
            new SportRule("formula\\s*[1e2]|\\bf1\\b|motogp|moto[23]|nascar|indycar|motorsport|motor\\s*sport|\\brally\\b|\\bwrc\\b|supercars|racing", "Motorsport"),
            new SportRule("cricket|\\bipl\\b|\\bbbl\\b|\\bt20\\b|\\bodi\\b", "Cricket"),
            new SportRule("tennis|\\batp\\b|\\bwta\\b|wimbledon|roland\\s*garros|us\\s*open|australian\\s*open", "Tennis"),
            new SportRule("\\bgolf\\b|\\bpga\\b|liv\\s*golf|dp\\s*world", "Golf"),
            new SportRule("rugby|six\\s*nations|super\\s*rugby|\\bnrl\\b|\\bafl\\b|aussie\\s*rules", "Rugby"),
            new SportRule("volleyball", "Volleyball"),
            new SportRule("handball", "Handball"),
            new SportRule("cycling|tour\\s*de|giro|vuelta", "Cycling"),
            new SportRule("darts", "Darts"),
            new SportRule("snooker|billiards|\\bpool\\b", "Snooker"),
            new SportRule("athletics|olympic", "Athletics"),
            new SportRule("e-?sports?|league\\s*of\\s*legends|counter-?strike|dota", "Esports"),
            new SportRule("football|soccer|premier\\s*league|la\\s*liga|serie\\s*a|bundesliga|ligue\\s*1|champions\\s*league|europa|uefa|fifa|\\bmls\\b|eredivisie|copa|world\\s*cup|\\bfa\\s*cup\\b|\\befl\\b|carabao|conference\\s*league|nations\\s*league", "Football"),
    };

    private static final Pattern GENERIC_GENRE = Pattern.compile(
            "(?i)^(live|live\\s*now|sports?|events?|today|tv|all|other|"
                    + "upcoming|scheduled|channels?|24\\s*/?\\s*7)$");

    static String detectSport(Raw raw) {
        // 1. Declared genres are the strongest signal.
        StringBuilder genres = new StringBuilder();
        for (String genre : raw.genres) genres.append(genre).append(" | ");
        String sport = matchSport(genres.toString());
        if (sport != null) return sport;

        // 2. League rows and catalog names ("Premier League").
        sport = matchSport(raw.catalog.name + " " + raw.catalog.leagueHint);
        if (sport != null) return sport;

        // 3. Title, then description.
        sport = matchSport(raw.name);
        if (sport != null) return sport;

        sport = matchSport(raw.releaseInfo + " " + firstChars(raw.description, 160));
        if (sport != null) return sport;

        // 4. An unfamiliar genre is still a better label than "Other".
        for (String genre : raw.genres) {
            if (!GENERIC_GENRE.matcher(genre).find()) return titleCase(genre);
        }

        return "Other";
    }

    private static String matchSport(String text) {
        if (text == null || text.trim().isEmpty()) return null;

        for (SportRule rule : SPORT_RULES) {
            if (rule.pattern.matcher(text).find()) return rule.sport;
        }
        return null;
    }

    /** Plain sport names that are labels, not leagues. */
    private static final HashSet<String> SPORT_WORDS = new HashSet<String>();

    static {
        String[] words = {
                "soccer", "football", "futbol", "basketball", "baseball", "hockey",
                "ice hockey", "tennis", "golf", "cricket", "rugby", "boxing",
                "mma", "motorsport", "motor sport", "racing", "wrestling",
                "cycling", "darts", "volleyball", "handball", "esports",
                "athletics", "snooker", "american football", "horse racing"
        };
        Collections.addAll(SPORT_WORDS, words);
    }

    static String detectLeague(Raw raw, String sport) {
        if (!raw.catalog.leagueHint.isEmpty()) return raw.catalog.leagueHint;

        for (String genre : raw.genres) {
            if (GENERIC_GENRE.matcher(genre).find()) continue;
            if (genre.equalsIgnoreCase(sport)) continue;
            if (SPORT_WORDS.contains(genre.toLowerCase(Locale.US))) continue;
            return genre;
        }

        String info = raw.releaseInfo.trim();
        if (info.length() >= 4
                && info.length() <= 40
                && !Character.isDigit(info.charAt(0))
                && !ISO.matcher(info).find()) {
            return info;
        }

        return "";
    }

    private static String firstChars(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String titleCase(String value) {
        String clean = value == null ? "" : value.trim();
        if (clean.isEmpty()) return clean;
        return clean.substring(0, 1).toUpperCase(Locale.US) + clean.substring(1);
    }

    // ---------------------------------------------------------------------
    // State inference
    // ---------------------------------------------------------------------

    private static final Pattern LIVE_MARK = Pattern.compile(
            "(?:\\uD83D\\uDD34|(?<![A-Za-z])LIVE(?![A-Za-z]))");

    static long durationMs(String sport) {
        long minutes;

        if ("Football".equals(sport)) minutes = 125;
        else if ("Basketball".equals(sport)) minutes = 155;
        else if ("American Football".equals(sport)) minutes = 215;
        else if ("Baseball".equals(sport)) minutes = 200;
        else if ("Hockey".equals(sport)) minutes = 160;
        else if ("Cricket".equals(sport)) minutes = 480;
        else if ("Tennis".equals(sport)) minutes = 240;
        else if ("Golf".equals(sport)) minutes = 360;
        else if ("Rugby".equals(sport)) minutes = 115;
        else if ("Motorsport".equals(sport)) minutes = 170;
        else if ("MMA".equals(sport) || "Boxing".equals(sport)
                || "Wrestling".equals(sport)) minutes = 270;
        else if ("Cycling".equals(sport)) minutes = 330;
        else minutes = 180;

        return minutes * 60L * 1000L;
    }

    static SportEvent.State inferState(Raw raw, String sport, long now) {
        int role = raw.catalog.role;

        if (role == SportSource.ROLE_REPLAY) return SportEvent.State.REPLAY;

        if (role == SportSource.ROLE_CHANNELS
                || "channel".equalsIgnoreCase(raw.type)) {
            return SportEvent.State.CHANNEL;
        }

        long start = raw.startMs;
        boolean startsLater = start > 0L && now < start - START_TOLERANCE_MS;

        // 1. Explicit status / flag from the add-on.
        String status = raw.status;
        if (!status.isEmpty()) {
            if (status.contains("finish") || status.equals("ended")
                    || status.equals("ft") || status.contains("complete")) {
                return SportEvent.State.ENDED;
            }
            if (status.contains("live") || status.contains("progress")
                    || status.contains("inplay") || status.contains("in_play")) {
                return startsLater ? SportEvent.State.UPCOMING : SportEvent.State.LIVE;
            }
            if (status.contains("sched") || status.contains("upcoming")
                    || status.contains("not_started")) {
                return SportEvent.State.UPCOMING;
            }
        }

        if (raw.liveFlag != null && raw.liveFlag.booleanValue()) {
            return SportEvent.State.LIVE;
        }

        // 2. A LIVE marker in the visible text.
        boolean marked = LIVE_MARK.matcher(raw.name).find()
                || LIVE_MARK.matcher(raw.releaseInfo).find()
                || LIVE_MARK.matcher(firstChars(raw.description, 60)).find();
        if (marked && !startsLater) return SportEvent.State.LIVE;

        // 3. Time window.
        if (start > 0L) {
            // A time read from text may be in an unknown zone: trust it only
            // for "not started yet", never to call a match live or finished.
            if (raw.startFromText) {
                if (startsLater) return SportEvent.State.UPCOMING;
                return role == SportSource.ROLE_LIVE
                        ? SportEvent.State.LIVE : SportEvent.State.UNKNOWN;
            }

            long duration = durationMs(sport);

            if (startsLater) return SportEvent.State.UPCOMING;
            if (now <= start + duration) return SportEvent.State.LIVE;

            // A "Live Now" catalog is trusted a little longer than the clock.
            if (role == SportSource.ROLE_LIVE
                    && now <= start + duration + duration / 2) {
                return SportEvent.State.LIVE;
            }
            return SportEvent.State.ENDED;
        }

        // 4. No time at all: fall back to the catalog the row came from.
        if (role == SportSource.ROLE_LIVE) return SportEvent.State.LIVE;
        if (role == SportSource.ROLE_UPCOMING) return SportEvent.State.UPCOMING;
        return SportEvent.State.UNKNOWN;
    }

    // ---------------------------------------------------------------------
    // Merge
    // ---------------------------------------------------------------------

    private static final Pattern BRACKETS = Pattern.compile("[\\[(].*?[\\])]");
    private static final Pattern NON_ALNUM = Pattern.compile("[^\\p{L}\\p{N}]+");

    private static final HashSet<String> STOPWORDS = new HashSet<String>();

    static {
        String[] words = {
                "live", "hd", "fhd", "uhd", "stream", "streams", "vs", "v",
                "fc", "cf", "sc", "the", "match", "game", "full", "replay"
        };
        Collections.addAll(STOPWORDS, words);
    }

    static String normalizeTitle(String title) {
        String text = BRACKETS.matcher(title == null ? "" : title).replaceAll(" ");
        text = NON_ALNUM.matcher(text.toLowerCase(Locale.US)).replaceAll(" ").trim();
        if (text.isEmpty()) return "";

        ArrayList<String> tokens = new ArrayList<String>();
        for (String token : text.split(" ")) {
            if (!token.isEmpty() && !STOPWORDS.contains(token)) tokens.add(token);
        }

        // "A vs B" and "B vs A" are the same match.
        Collections.sort(tokens);

        StringBuilder key = new StringBuilder();
        for (String token : tokens) {
            if (key.length() > 0) key.append(' ');
            key.append(token);
        }
        return key.toString();
    }

    private static int stateRank(SportEvent.State state) {
        switch (state) {
            case LIVE: return 4;
            case UPCOMING: return 3;
            case UNKNOWN: return 2;
            default: return 1;
        }
    }

    private static boolean timesCompatible(long a, long b) {
        if (a <= 0L || b <= 0L) return true;
        return Math.abs(a - b) <= 3L * 60L * 60L * 1000L;
    }

    static ArrayList<SportEvent> merge(List<Raw> raws, long now) {
        ArrayList<SportEvent.Builder> builders =
                new ArrayList<SportEvent.Builder>();
        HashMap<String, SportEvent.Builder> byRef =
                new HashMap<String, SportEvent.Builder>();
        HashMap<String, ArrayList<SportEvent.Builder>> byTitle =
                new HashMap<String, ArrayList<SportEvent.Builder>>();

        int order = 0;

        for (Raw raw : raws) {
            if (builders.size() >= MAX_EVENTS) break;

            String sport = detectSport(raw);
            SportEvent.State state = inferState(raw, sport, now);
            if (state == SportEvent.State.ENDED) continue;

            String refKey = raw.source.key + "|" + raw.type + "|" + raw.id;
            SportEvent.Builder target = byRef.get(refKey);

            String kind = state == SportEvent.State.REPLAY ? "#r"
                    : state == SportEvent.State.CHANNEL ? "#c" : "";
            String titleKey = normalizeTitle(raw.name);
            boolean mergeable = !titleKey.isEmpty()
                    && (titleKey.indexOf(' ') > 0
                    || state == SportEvent.State.CHANNEL);
            String indexKey = titleKey + kind;

            if (target == null && mergeable) {
                ArrayList<SportEvent.Builder> candidates = byTitle.get(indexKey);
                if (candidates != null) {
                    for (SportEvent.Builder candidate : candidates) {
                        if (timesCompatible(candidate.startMs, raw.startMs)) {
                            target = candidate;
                            break;
                        }
                    }
                }
            }

            if (target == null) {
                target = new SportEvent.Builder();
                target.title = raw.name;
                target.sport = sport;
                target.state = state;
                target.order = order++;
                builders.add(target);

                if (mergeable) {
                    ArrayList<SportEvent.Builder> list = byTitle.get(indexKey);
                    if (list == null) {
                        list = new ArrayList<SportEvent.Builder>();
                        byTitle.put(indexKey, list);
                    }
                    list.add(target);
                }
            }

            if (!target.hasRef(raw.source, raw.type, raw.id)) {
                target.refs.add(new SportEvent.Ref(raw.source, raw.type, raw.id));
            }
            byRef.put(refKey, target);

            if (stateRank(state) > stateRank(target.state)) target.state = state;
            if (target.startMs <= 0L) target.startMs = raw.startMs;
            if (target.poster.isEmpty()) target.poster = raw.poster;
            if (target.background.isEmpty()) target.background = raw.background;
            if (target.description.isEmpty()) target.description = raw.description;
            if ("Other".equals(target.sport)) target.sport = sport;
            if (target.league.isEmpty()) target.league = detectLeague(raw, sport);
        }

        ArrayList<SportEvent> events = new ArrayList<SportEvent>();
        for (SportEvent.Builder builder : builders) {
            builder.score = popularity(builder);
            events.add(builder.build());
        }
        return events;
    }

    // ---------------------------------------------------------------------
    // Ordering helpers used by the UI
    // ---------------------------------------------------------------------

    private static final Pattern TOP_COMPETITIONS = Pattern.compile(
            "(?i)(champions\\s*league|premier\\s*league|la\\s*liga|serie\\s*a"
                    + "|bundesliga|ligue\\s*1|world\\s*cup|\\beuro\\b|europa|\\bnba\\b"
                    + "|\\bnfl\\b|\\bnhl\\b|\\bmlb\\b|\\bufc\\b|formula\\s*1|\\bf1\\b"
                    + "|motogp|wimbledon|grand\\s*slam|\\bmasters\\b|olympic)");

    private static int popularity(SportEvent.Builder builder) {
        int score = 0;

        if (TOP_COMPETITIONS.matcher(
                builder.league + " " + builder.title).find()) {
            score += 50;
        }
        if (!builder.background.isEmpty() || !builder.poster.isEmpty()) {
            score += 10;
        }
        // Listed by several add-ons usually means it matters.
        score += Math.min(3, builder.refs.size() - 1) * 5;

        return score;
    }

    /** Sort: popular + artwork first, ties keep the add-on's own order. */
    public static final Comparator<SportEvent> BY_POPULARITY =
            new Comparator<SportEvent>() {
                @Override
                public int compare(SportEvent a, SportEvent b) {
                    if (a.score != b.score) return b.score - a.score;
                    return a.order - b.order;
                }
            };

    public static final Comparator<SportEvent> BY_START =
            new Comparator<SportEvent>() {
                @Override
                public int compare(SportEvent a, SportEvent b) {
                    long sa = a.startMs > 0L ? a.startMs : Long.MAX_VALUE;
                    long sb = b.startMs > 0L ? b.startMs : Long.MAX_VALUE;
                    if (sa != sb) return sa < sb ? -1 : 1;
                    return a.order - b.order;
                }
            };

    public static boolean startsSoon(SportEvent event, long now) {
        if (event.startMs <= 0L) return true;
        return event.startMs - now <= SOON_WINDOW_MS;
    }

    private static String message(Throwable error) {
        String text = error == null ? "" : error.getMessage();
        return text == null || text.trim().isEmpty()
                ? "Couldn't load"
                : text.trim();
    }

    /** Debug helper for unit tests. */
    static LinkedHashMap<String, Integer> countByState(List<SportEvent> events) {
        LinkedHashMap<String, Integer> counts =
                new LinkedHashMap<String, Integer>();
        for (SportEvent event : events) {
            String name = event.state.name();
            Integer current = counts.get(name);
            counts.put(name, current == null ? 1 : current + 1);
        }
        return counts;
    }
}
