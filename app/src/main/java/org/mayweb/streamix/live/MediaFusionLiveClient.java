package org.mayweb.streamix.live;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.addon.AddonStore;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Provider-neutral Stremio live/replay catalog client used by Streamix Live TV.
 *
 * The client discovers installed add-ons by manifest capability instead of by a
 * hard-coded MediaFusion URL. This keeps user-specific configuration embedded in
 * the installed manifest path intact.
 */
public final class MediaFusionLiveClient {

    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 24000;
    private static final int MAX_RESPONSE_CHARS = 5 * 1024 * 1024;

    // Streamix first-party live-sports source. This is intentionally independent
    // from AddonStore so users do not need to install/configure the addon.
    public static final String STREMVERSE_MANIFEST_URL =
            "https://stremverse1.alwaysdata.net/manifest.json";
    public static final String STREMVERSE_ROOT =
            "https://stremverse1.alwaysdata.net";
    public static final String STREMVERSE_ADDON_ID = "com.stremverse.org";
    public static final String STREMVERSE_LIVE_CATALOG = "stremverse_live_events";
    public static final String STREMVERSE_XTRA_CATALOG = "stremverse_xtra_events";
    public static final String STREMVERSE_REPLAYS_CATALOG = "stremverse_replays";
    public static final String STREMVERSE_HIGHLIGHTS_CATALOG = "stremverse_highlights";

    private static final ExecutorService EXECUTOR =
            Executors.newFixedThreadPool(4);

    private static final Handler MAIN =
            new Handler(Looper.getMainLooper());

    private MediaFusionLiveClient() {
    }

    public interface ProviderCallback {
        void onResult(Provider provider);
    }

    public interface ItemsCallback {
        void onSuccess(ArrayList<LiveItem> items);
        void onError(String message);
    }

    public interface StreamsCallback {
        void onSuccess(ArrayList<LiveStream> streams);
        void onError(String message);
    }

    public static final class CatalogSpec {
        public final String id;
        public final String type;
        public final String name;

        private CatalogSpec(String id, String type, String name) {
            this.id = safe(id);
            this.type = safe(type);
            this.name = safe(name);
        }
    }

    public static final class Provider {
        public final String addonName;
        public final String addonId;
        public final String manifestUrl;
        public final String addonRoot;
        public final ArrayList<String> sports;
        public final ArrayList<CatalogSpec> catalogs;
        public final boolean hasLiveSportEvents;
        public final boolean hasLiveTv;

        private Provider(
                String addonName,
                String addonId,
                String manifestUrl,
                String addonRoot,
                ArrayList<String> sports,
                ArrayList<CatalogSpec> catalogs,
                boolean hasLiveSportEvents,
                boolean hasLiveTv) {

            this.addonName = safe(addonName);
            this.addonId = safe(addonId);
            this.manifestUrl = safe(manifestUrl);
            this.addonRoot = safe(addonRoot);
            this.sports = sports != null
                    ? sports
                    : new ArrayList<String>();
            this.catalogs = catalogs != null
                    ? catalogs
                    : new ArrayList<CatalogSpec>();
            this.hasLiveSportEvents = hasLiveSportEvents;
            this.hasLiveTv = hasLiveTv;
        }

        public CatalogSpec findCatalog(String id) {
            String wanted = safe(id);
            for (CatalogSpec spec : catalogs) {
                if (spec != null && wanted.equalsIgnoreCase(spec.id)) {
                    return spec;
                }
            }
            return null;
        }
    }

    public static final class LiveItem {
        public final String id;
        public final String type;
        public final String name;
        public final String poster;
        public final String background;
        public final String description;
        public final String releaseInfo;
        public final long eventStartTimestamp;
        public final ArrayList<String> genres;
        public final String catalogId;
        public final String catalogName;
        public final boolean replay;

        private LiveItem(
                String id,
                String type,
                String name,
                String poster,
                String background,
                String description,
                String releaseInfo,
                long eventStartTimestamp,
                ArrayList<String> genres,
                String catalogId,
                String catalogName,
                boolean replay) {

            this.id = safe(id);
            this.type = safe(type);
            this.name = safe(name);
            this.poster = safe(poster);
            this.background = safe(background);
            this.description = safe(description);
            this.releaseInfo = safe(releaseInfo);
            this.eventStartTimestamp = Math.max(0L, eventStartTimestamp);
            this.genres = genres != null
                    ? genres
                    : new ArrayList<String>();
            this.catalogId = safe(catalogId);
            this.catalogName = safe(catalogName);
            this.replay = replay;
        }

        public String bestArtwork() {
            if (!background.isEmpty()) return background;
            return poster;
        }

        public String primaryGenre() {
            return genres.isEmpty() ? "" : safe(genres.get(0));
        }

        public String stableKey() {
            return type + ":" + id;
        }
    }

    public static final class LiveStream {
        public final String name;
        public final String title;
        public final String description;
        public final String url;
        public final String externalUrl;
        public final HashMap<String, String> requestHeaders;
        public final boolean notWebReady;

        private LiveStream(
                String name,
                String title,
                String description,
                String url,
                String externalUrl,
                HashMap<String, String> requestHeaders,
                boolean notWebReady) {

            this.name = safe(name);
            this.title = safe(title);
            this.description = safe(description);
            this.url = safe(url);
            this.externalUrl = safe(externalUrl);
            this.requestHeaders = requestHeaders != null
                    ? requestHeaders
                    : new HashMap<String, String>();
            this.notWebReady = notWebReady;
        }

        public String playableUrl() {
            if (!url.isEmpty()) return url;

            String lower = externalUrl.toLowerCase(Locale.US);
            if (lower.contains(".m3u8")
                    || lower.contains(".mpd")
                    || lower.contains(".mp4")
                    || lower.contains(".mkv")
                    || lower.contains(".ts")) {
                return externalUrl;
            }

            return "";
        }

        public String displayName() {
            if (!name.isEmpty()) return name;
            if (!title.isEmpty()) return title;
            return "Live source";
        }
    }

    /**
     * Returns Streamix's preferred live provider. StremVerse is built in, so this
     * method succeeds even when AddonStore is empty. Keeping the old method name
     * avoids breaking LiveTvActivity call sites that already use it.
     */
    public static Provider findInstalledLiveProvider(Context context) {
        return builtInStremVerseProvider();
    }

    /** Creates the first-party StremVerse provider without touching AddonStore. */
    public static Provider builtInStremVerseProvider() {
        ArrayList<String> sports = new ArrayList<String>();
        // Union of StremVerse Live Events + StremVerse Xtra sport genres.
        sports.add("Football");
        sports.add("Cricket");
        sports.add("Basketball");
        sports.add("Baseball");
        sports.add("Tennis");
        sports.add("Motorsport");
        sports.add("Boxing");
        sports.add("Rugby");
        sports.add("American Football");
        sports.add("Cycling");
        sports.add("Ice Hockey");
        sports.add("Golf");
        sports.add("MMA");
        sports.add("Volleyball");
        sports.add("Handball");
        sports.add("Aussie Rules");
        sports.add("Wrestling");
        sports.add("Darts");
        sports.add("Athletics");
        sports.add("Billiards");
        sports.add("Canoeing");
        sports.add("Rowing");
        sports.add("Lacrosse");
        sports.add("Hockey");
        sports.add("Judo");
        sports.add("Padel");
        sports.add("Softball");
        sports.add("Triathlon");
        sports.add("Other");

        ArrayList<CatalogSpec> catalogs = new ArrayList<CatalogSpec>();
        catalogs.add(new CatalogSpec(STREMVERSE_LIVE_CATALOG, "tv", "Live Events"));
        catalogs.add(new CatalogSpec(STREMVERSE_XTRA_CATALOG, "tv", "StremVerse Xtra"));
        catalogs.add(new CatalogSpec(STREMVERSE_REPLAYS_CATALOG, "tv", "Replays"));
        catalogs.add(new CatalogSpec(STREMVERSE_HIGHLIGHTS_CATALOG, "tv", "Highlights"));
        catalogs.add(new CatalogSpec("stremverse_iptv", "tv", "StremVerse IPTV"));

        return new Provider(
                "StremVerse",
                STREMVERSE_ADDON_ID,
                STREMVERSE_MANIFEST_URL,
                STREMVERSE_ROOT,
                sports,
                catalogs,
                true,
                false
        );
    }

    /**
     * Optional legacy provider discovery retained for future fallback/replay use.
     * It is deliberately not required for the built-in StremVerse path.
     */
    public static Provider findOptionalInstalledAddonProvider(Context context) {
        if (context == null) return null;

        JSONArray installed = AddonStore.getAll(context);
        if (installed == null) return null;

        Provider best = null;
        int bestScore = -1;

        for (int i = 0; i < installed.length(); i++) {
            JSONObject entry = installed.optJSONObject(i);
            if (entry == null || !entry.optBoolean("enabled", true)) {
                continue;
            }

            JSONObject manifest = entry.optJSONObject("manifest");
            if (manifest == null) continue;

            String manifestUrl = entry.optString("manifestUrl", "").trim();
            if (manifestUrl.isEmpty()) continue;

            JSONArray rawCatalogs = manifest.optJSONArray("catalogs");
            if (rawCatalogs == null) continue;

            boolean hasEvents = false;
            boolean hasLiveTv = false;
            boolean hasReplayCatalog = false;
            LinkedHashSet<String> sportSet = new LinkedHashSet<String>();
            ArrayList<CatalogSpec> catalogSpecs = new ArrayList<CatalogSpec>();

            for (int c = 0; c < rawCatalogs.length(); c++) {
                JSONObject catalog = rawCatalogs.optJSONObject(c);
                if (catalog == null) continue;

                String id = catalog.optString("id", "").trim();
                String type = catalog.optString("type", "").trim();
                String name = catalog.optString("name", id).trim();

                if (id.isEmpty() || type.isEmpty()) continue;

                catalogSpecs.add(new CatalogSpec(id, type, name));

                if (("live_sport_events".equals(id)
                        && "events".equalsIgnoreCase(type))
                        || (STREMVERSE_LIVE_CATALOG.equals(id)
                        && "tv".equalsIgnoreCase(type))
                        || (STREMVERSE_XTRA_CATALOG.equals(id)
                        && "tv".equalsIgnoreCase(type))) {
                    hasEvents = true;
                    collectGenreOptions(catalog, sportSet);
                }

                if ("live_tv".equals(id)
                        && "tv".equalsIgnoreCase(type)) {
                    hasLiveTv = true;
                }

                if (isKnownReplayCatalog(id)
                        || STREMVERSE_REPLAYS_CATALOG.equals(id)) {
                    hasReplayCatalog = true;
                    addSportForReplayCatalog(id, sportSet);
                }
            }

            if (!hasEvents && !hasLiveTv && !hasReplayCatalog) {
                continue;
            }

            Provider candidate = new Provider(
                    manifest.optString("name", "Live provider"),
                    manifest.optString("id", ""),
                    manifestUrl,
                    manifestRoot(manifestUrl),
                    new ArrayList<String>(sportSet),
                    catalogSpecs,
                    hasEvents,
                    hasLiveTv
            );

            int score = 0;
            if (hasEvents) score += 100;
            if (hasLiveTv) score += 20;
            if (hasReplayCatalog) score += 40;
            score += Math.min(20, catalogSpecs.size());

            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }

        return best;
    }

    public static void findInstalledLiveProviderAsync(
            final Context context,
            final ProviderCallback callback) {

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                final Provider provider = findInstalledLiveProvider(context);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (callback != null) callback.onResult(provider);
                    }
                });
            }
        });
    }

    public static void loadEvents(
            final Provider provider,
            final String genre,
            final ItemsCallback callback) {

        if (provider == null || provider.addonRoot.isEmpty()) {
            postItemsError(callback, "Live sports provider is unavailable.");
            return;
        }

        if (!provider.hasLiveSportEvents) {
            postItemsSuccess(callback, new ArrayList<LiveItem>());
            return;
        }

        /*
         * StremVerse is built in and exposes TV catalogs rather than
         * MediaFusion's events/live_sport_events catalog. Merge the normal
         * Live Events catalog with Xtra, then de-duplicate by Stremio id.
         */
        if (isStremVerse(provider)) {
            final String cleanGenre = safe(genre).trim();

            EXECUTOR.execute(new Runnable() {
                @Override
                public void run() {
                    ArrayList<LiveItem> merged = new ArrayList<LiveItem>();
                    HashSet<String> seen = new HashSet<String>();
                    String lastError = "";

                    String[] ids = {
                            STREMVERSE_LIVE_CATALOG,
                            STREMVERSE_XTRA_CATALOG
                    };

                    for (String id : ids) {
                        CatalogSpec spec = provider.findCatalog(id);
                        if (spec == null) continue;

                        try {
                            String path = "/catalog/"
                                    + Uri.encode(spec.type)
                                    + "/"
                                    + Uri.encode(spec.id);

                            if (!cleanGenre.isEmpty()
                                    && !"All".equalsIgnoreCase(cleanGenre)) {
                                path += "/genre=" + Uri.encode(cleanGenre);
                            }

                            ArrayList<LiveItem> items = requestCatalog(
                                    provider.addonRoot + path + ".json",
                                    spec.type,
                                    spec.id,
                                    spec.name,
                                    false
                            );

                            for (LiveItem item : items) {
                                if (item == null || item.id.isEmpty()) continue;
                                if (seen.add(item.stableKey())) {
                                    merged.add(item);
                                }
                            }

                        } catch (Exception error) {
                            lastError = cleanError(
                                    error,
                                    "Unable to load StremVerse live events."
                            );
                        }
                    }

                    if (!merged.isEmpty() || lastError.isEmpty()) {
                        postItemsSuccess(callback, merged);
                    } else {
                        postItemsError(callback, lastError);
                    }
                }
            });
            return;
        }

        // Legacy MediaFusion-compatible path.
        String path = "/catalog/events/live_sport_events";
        String cleanGenre = safe(genre).trim();

        if (!cleanGenre.isEmpty()
                && !"All".equalsIgnoreCase(cleanGenre)) {
            path += "/genre=" + Uri.encode(cleanGenre);
        }

        final String url = provider.addonRoot + path + ".json";
        loadCatalog(
                url,
                "events",
                "live_sport_events",
                "Live Sport Events",
                false,
                callback
        );
    }

    /**
     * Filters a catalog down to items that currently return at least one usable
     * stream. This removes dead rows and known demo/fallback URLs. Live-state
     * verification is performed by LiveSportsDirectory using SportsScore where
     * that sport is supported.
     */
    public static void loadStreamableEvents(
            final Provider provider,
            final String sport,
            final int maxChecks,
            final ItemsCallback callback) {

        loadEvents(provider, sport, new ItemsCallback() {
            @Override
            public void onSuccess(final ArrayList<LiveItem> items) {
                EXECUTOR.execute(new Runnable() {
                    @Override
                    public void run() {
                        ArrayList<LiveItem> output = new ArrayList<LiveItem>();
                        int checks = 0;
                        int max = Math.max(1, Math.min(80, maxChecks));

                        for (LiveItem item : items) {
                            if (item == null || item.id.isEmpty()) continue;
                            if (checks >= max) break;
                            checks++;

                            try {
                                ArrayList<LiveStream> streams =
                                        requestStreams(provider, item.type, item.id);

                                if (containsRealPlayableStream(streams)) {
                                    output.add(item);
                                }
                            } catch (Exception ignored) {
                                // A failed probe is treated as not streamable now.
                            }
                        }

                        postItemsSuccess(callback, output);
                    }
                });
            }

            @Override
            public void onError(String message) {
                postItemsError(callback, message);
            }
        });
    }

    public static void loadLiveChannels(
            final Provider provider,
            final ItemsCallback callback) {

        if (provider == null || !provider.hasLiveTv) {
            postItemsSuccess(
                    callback,
                    new ArrayList<LiveItem>()
            );
            return;
        }

        final CatalogSpec spec =
                provider.findCatalog("live_tv");

        final String name =
                spec != null
                        ? spec.name
                        : "Live TV";

        /*
         * Live TV catalogs are paginated with the standard Stremio "skip"
         * extra. Fetch several pages so Streamix does not only see the first
         * small group of channels and then incorrectly conclude that no sports
         * channel exists.
         *
         * A 50-item step is compatible with MediaFusion's catalog pagination;
         * duplicates are de-duplicated defensively.
         */
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {

                ArrayList<LiveItem> merged =
                        new ArrayList<LiveItem>();

                HashSet<String> seen =
                        new HashSet<String>();

                String lastError = "";

                final int[] skips = {
                        0,
                        50,
                        100,
                        150,
                        200
                };

                for (int skip : skips) {
                    try {
                        String url;

                        if (skip <= 0) {
                            url =
                                    provider.addonRoot
                                            + "/catalog/tv/live_tv.json";
                        } else {
                            url =
                                    provider.addonRoot
                                            + "/catalog/tv/live_tv/skip="
                                            + skip
                                            + ".json";
                        }

                        ArrayList<LiveItem> page =
                                requestCatalog(
                                        url,
                                        "tv",
                                        "live_tv",
                                        name,
                                        false
                                );

                        if (page == null
                                || page.isEmpty()) {

                            /*
                             * The first page may legitimately be empty on an
                             * instance with no Live TV data. Later pages cannot
                             * contain useful data in that case.
                             */
                            if (skip == 0) {
                                break;
                            }

                            /*
                             * Once a later page is empty, stop instead of
                             * issuing needless requests.
                             */
                            break;
                        }

                        for (LiveItem item : page) {
                            if (item == null
                                    || item.id.isEmpty()) {
                                continue;
                            }

                            if (seen.add(
                                    item.stableKey()
                            )) {
                                merged.add(item);
                            }
                        }

                    } catch (Exception error) {
                        lastError =
                                cleanError(
                                        error,
                                        "Unable to load Live TV channels."
                                );

                        /*
                         * Keep whatever earlier pages succeeded. Community
                         * instances can occasionally fail one paginated request.
                         */
                        if (!merged.isEmpty()) {
                            break;
                        }
                    }
                }

                if (!merged.isEmpty()
                        || lastError.isEmpty()) {

                    postItemsSuccess(
                            callback,
                            merged
                    );

                } else {

                    postItemsError(
                            callback,
                            lastError
                    );
                }
            }
        });
    }

    /**
     * Loads MediaFusion's recorded sports catalogs. These are separate from the
     * transient live_sport_events catalog and may contain full-match/replay
     * torrents when the corresponding catalog is enabled in the manifest.
     */
    public static void loadReplayItems(
            final Provider provider,
            final String sport,
            final ItemsCallback callback) {

        if (provider == null || provider.addonRoot.isEmpty()) {
            postItemsSuccess(callback, new ArrayList<LiveItem>());
            return;
        }

        if (isStremVerse(provider)) {
            final String genre = stremVerseReplayGenre(sport);
            if (genre.isEmpty()) {
                postItemsSuccess(callback, new ArrayList<LiveItem>());
                return;
            }

            CatalogSpec spec = provider.findCatalog(STREMVERSE_REPLAYS_CATALOG);
            if (spec == null) {
                postItemsSuccess(callback, new ArrayList<LiveItem>());
                return;
            }

            String url = provider.addonRoot
                    + "/catalog/" + Uri.encode(spec.type)
                    + "/" + Uri.encode(spec.id)
                    + "/genre=" + Uri.encode(genre)
                    + ".json";

            loadCatalog(
                    url,
                    spec.type,
                    spec.id,
                    spec.name,
                    true,
                    callback
            );
            return;
        }

        final ArrayList<CatalogSpec> specs =
                replayCatalogSpecsForSport(provider, sport);

        if (specs.isEmpty()) {
            postItemsSuccess(callback, new ArrayList<LiveItem>());
            return;
        }

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                ArrayList<LiveItem> merged = new ArrayList<LiveItem>();
                HashSet<String> seen = new HashSet<String>();
                String lastError = "";

                for (CatalogSpec spec : specs) {
                    if (spec == null) continue;

                    try {
                        String url = provider.addonRoot
                                + "/catalog/"
                                + Uri.encode(spec.type)
                                + "/"
                                + Uri.encode(spec.id)
                                + ".json";

                        ArrayList<LiveItem> items = requestCatalog(
                                url,
                                spec.type,
                                spec.id,
                                spec.name,
                                true
                        );

                        for (LiveItem item : items) {
                            if (item == null || item.id.isEmpty()) continue;

                            if ("other_sports".equals(spec.id)
                                    && !"All".equalsIgnoreCase(sport)
                                    && !itemLooksRelevantToSport(item, sport)) {
                                continue;
                            }

                            String key = item.stableKey();
                            if (seen.add(key)) merged.add(item);
                        }

                    } catch (Exception error) {
                        lastError = cleanError(error, "Unable to load replay catalog.");
                    }
                }

                if (!merged.isEmpty() || lastError.isEmpty()) {
                    postItemsSuccess(callback, merged);
                } else {
                    postItemsError(callback, lastError);
                }
            }
        });
    }

    public static boolean hasReplayCatalogForSport(
            Provider provider,
            String sport) {

        if (provider == null) return false;
        if (isStremVerse(provider)) {
            return provider.findCatalog(STREMVERSE_REPLAYS_CATALOG) != null
                    && !stremVerseReplayGenre(sport).isEmpty();
        }

        return !replayCatalogSpecsForSport(provider, sport).isEmpty();
    }

    public static String replayCatalogHint(String sport) {
        ArrayList<String> ids = replayCatalogIdsForSport(sport);
        if (ids.isEmpty()) return "Other Sports";

        String id = ids.get(0);
        if ("football".equals(id)) return "Football";
        if ("basketball".equals(id)) return "Basketball";
        if ("american_football".equals(id)) return "American Football";
        if ("baseball".equals(id)) return "Baseball";
        if ("hockey".equals(id)) return "Hockey";
        if ("rugby".equals(id)) return "Rugby/AFL";
        if ("fighting".equals(id)) return "Fighting (WWE, UFC)";
        if ("formula_racing".equals(id)) return "Formula Racing";
        if ("motogp_racing".equals(id)) return "MotoGP Racing";
        return "Other Sports";
    }

    public static void loadStreams(
            final Provider provider,
            final String type,
            final String id,
            final StreamsCallback callback) {

        if (provider == null || provider.addonRoot.isEmpty()) {
            postStreamsError(callback, "Live provider is unavailable.");
            return;
        }

        final String cleanId = safe(id).trim();
        if (cleanId.isEmpty()) {
            postStreamsError(callback, "This item has no stream id.");
            return;
        }

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    postStreamsSuccess(
                            callback,
                            requestStreams(provider, type, cleanId)
                    );

                } catch (Exception error) {
                    postStreamsError(
                            callback,
                            cleanError(error, "Unable to load stream sources.")
                    );
                }
            }
        });
    }

    private static ArrayList<LiveStream> requestStreams(
            Provider provider,
            String type,
            String id) throws Exception {

        ArrayList<LiveStream> result = new ArrayList<LiveStream>();
        if (provider == null || provider.addonRoot.isEmpty()) return result;

        String cleanType = safe(type).trim();
        if (cleanType.isEmpty()) {
            cleanType = isStremVerse(provider) ? "tv" : "events";
        }

        String cleanId = safe(id).trim();
        if (cleanId.isEmpty()) return result;

        String url = provider.addonRoot
                + "/stream/"
                + Uri.encode(cleanType)
                + "/"
                + Uri.encode(cleanId)
                + ".json";

        JSONObject root = requestJson(url);
        JSONArray rawStreams = root.optJSONArray("streams");

        if (rawStreams != null) {
            for (int i = 0; i < rawStreams.length(); i++) {
                JSONObject raw = rawStreams.optJSONObject(i);
                if (raw == null) continue;

                LiveStream parsed = parseStream(raw);
                if (parsed != null && !parsed.playableUrl().isEmpty()) {
                    /*
                     * StremVerse sometimes returns public demo/fallback videos
                     * when the real event feed is not ready. Never hand those
                     * URLs to the production player. The catalog item may still
                     * remain visible as scheduled/upcoming, but Watch must not
                     * launch a Blender/sample clip.
                     */
                    if (isStremVerse(provider)
                            && isKnownNonProductionStream(parsed)) {
                        continue;
                    }

                    result.add(parsed);
                }
            }
        }

        return result;
    }

    public static boolean containsRealPlayableStream(
            ArrayList<LiveStream> streams) {

        if (streams == null || streams.isEmpty()) return false;

        for (LiveStream stream : streams) {
            if (stream == null) continue;
            String url = safe(stream.playableUrl());
            if (url.isEmpty()) continue;
            if (isKnownNonProductionStream(stream)) continue;
            return true;
        }

        return false;
    }

    /**
     * Reject well-known public/sample media endpoints that addons can return as
     * placeholders while a real live feed is unavailable. This check is also
     * applied at playback time, not only during the earlier streamability probe.
     */
    public static boolean isKnownNonProductionStream(LiveStream stream) {
        if (stream == null) return true;

        String url = safe(stream.playableUrl()).toLowerCase(Locale.US);
        if (url.isEmpty()) return true;

        return url.contains("demo.unified-streaming.com")
                || url.contains("tears-of-steel")
                || url.contains("tearsofsteel")
                || url.contains("bigbuckbunny")
                || url.contains("big-buck-bunny")
                || url.contains("bbb_sunflower")
                || url.contains("/sintel/")
                || url.contains("sample-videos.com")
                || url.contains("test-videos.co.uk")
                || url.contains("storage.googleapis.com/shaka-demo-assets")
                || url.contains("commondatastorage.googleapis.com/gtv-videos-bucket/sample")
                || url.contains("test-streams.mux.dev")
                || url.contains("dash.akamaized.net/akamai/bbb")
                || url.contains("bitdash-a.akamaihd.net/content/sintel")
                || url.contains("/sample/")
                || url.contains("sample-video")
                || url.contains("test-stream");
    }

    public static boolean isStremVerse(Provider provider) {
        if (provider == null) return false;
        return STREMVERSE_ADDON_ID.equalsIgnoreCase(safe(provider.addonId))
                || STREMVERSE_ROOT.equalsIgnoreCase(safe(provider.addonRoot));
    }

    private static void loadCatalog(
            final String url,
            final String fallbackType,
            final String catalogId,
            final String catalogName,
            final boolean replay,
            final ItemsCallback callback) {

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    postItemsSuccess(
                            callback,
                            requestCatalog(
                                    url,
                                    fallbackType,
                                    catalogId,
                                    catalogName,
                                    replay
                            )
                    );
                } catch (Exception error) {
                    postItemsError(
                            callback,
                            cleanError(error, "Unable to load the catalog.")
                    );
                }
            }
        });
    }

    private static ArrayList<LiveItem> requestCatalog(
            String url,
            String fallbackType,
            String catalogId,
            String catalogName,
            boolean replay) throws Exception {

        JSONObject root = requestJson(url);
        JSONArray metas = root.optJSONArray("metas");
        ArrayList<LiveItem> items = new ArrayList<LiveItem>();

        if (metas != null) {
            for (int i = 0; i < metas.length(); i++) {
                JSONObject raw = metas.optJSONObject(i);
                if (raw == null) continue;

                LiveItem item = parseItem(
                        raw,
                        fallbackType,
                        catalogId,
                        catalogName,
                        replay
                );

                if (item != null && !item.id.isEmpty()) {
                    items.add(item);
                }
            }
        }

        return items;
    }

    private static LiveItem parseItem(
            JSONObject raw,
            String fallbackType,
            String catalogId,
            String catalogName,
            boolean replay) {

        if (raw == null) return null;

        String id = raw.optString("id", "").trim();
        String type = raw.optString("type", fallbackType).trim();
        String name = raw.optString(
                "name",
                raw.optString("title", replay ? "Sports replay" : "Live event")
        ).trim();

        String poster = raw.optString("poster", "").trim();
        String background = raw.optString(
                "background",
                raw.optString("backdrop", "")
        ).trim();

        String description = raw.optString("description", "").trim();
        String releaseInfo = raw.optString(
                "releaseInfo",
                raw.optString("release_info", "")
        ).trim();

        long start = raw.optLong(
                "event_start_timestamp",
                raw.optLong("eventStartTimestamp", 0L)
        );

        ArrayList<String> genres = new ArrayList<String>();
        JSONArray rawGenres = raw.optJSONArray("genres");
        if (rawGenres != null) {
            for (int i = 0; i < rawGenres.length(); i++) {
                String value = rawGenres.optString(i, "").trim();
                if (!value.isEmpty()) genres.add(value);
            }
        }

        return new LiveItem(
                id,
                type,
                name,
                poster,
                background,
                description,
                releaseInfo,
                start,
                genres,
                catalogId,
                catalogName,
                replay
        );
    }

    private static LiveStream parseStream(JSONObject raw) {
        if (raw == null) return null;

        String name = raw.optString("name", "").trim();
        String title = raw.optString("title", "").trim();
        String description = raw.optString("description", "").trim();
        String url = raw.optString("url", "").trim();
        String externalUrl = raw.optString("externalUrl", "").trim();

        JSONObject behaviorHints = raw.optJSONObject("behaviorHints");
        HashMap<String, String> headers = new HashMap<String, String>();
        boolean notWebReady = false;

        if (behaviorHints != null) {
            notWebReady = behaviorHints.optBoolean("notWebReady", false);

            JSONObject proxyHeaders =
                    behaviorHints.optJSONObject("proxyHeaders");
            JSONObject requestHeaders = proxyHeaders != null
                    ? proxyHeaders.optJSONObject("request")
                    : null;

            if (requestHeaders != null) {
                JSONArray names = requestHeaders.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String key = names.optString(i, "");
                        if (key.isEmpty()) continue;

                        String value = requestHeaders.optString(key, "");
                        if (!value.isEmpty()) headers.put(key, value);
                    }
                }
            }
        }

        return new LiveStream(
                name,
                title,
                description,
                url,
                externalUrl,
                headers,
                notWebReady
        );
    }

    private static String stremVerseReplayGenre(String sport) {
        String value = safe(sport).toLowerCase(Locale.US);
        if (value.isEmpty() || "all".equals(value)) return "All";
        if (value.contains("football") && !value.contains("american")) return "Football";
        if (value.contains("basketball")) return "Basketball";
        if (value.contains("baseball")) return "Baseball";
        if (value.contains("hockey")) return "Hockey";
        if (value.contains("motor")) return "Motorsport";
        return "";
    }

    private static ArrayList<CatalogSpec> replayCatalogSpecsForSport(
            Provider provider,
            String sport) {

        ArrayList<CatalogSpec> result = new ArrayList<CatalogSpec>();
        if (provider == null) return result;

        ArrayList<String> ids = replayCatalogIdsForSport(sport);
        LinkedHashSet<String> wanted = new LinkedHashSet<String>(ids);

        for (String id : wanted) {
            CatalogSpec spec = provider.findCatalog(id);
            if (spec != null) result.add(spec);
        }

        return result;
    }

    private static ArrayList<String> replayCatalogIdsForSport(String sport) {
        ArrayList<String> ids = new ArrayList<String>();
        String value = safe(sport).toLowerCase(Locale.US).trim();

        if (value.isEmpty() || "all".equals(value)) {
            ids.add("football");
            ids.add("basketball");
            ids.add("american_football");
            ids.add("baseball");
            ids.add("hockey");
            ids.add("rugby");
            ids.add("fighting");
            ids.add("formula_racing");
            ids.add("motogp_racing");
            ids.add("other_sports");
            return ids;
        }

        if (value.equals("football") || value.contains("soccer")) {
            ids.add("football");
            return ids;
        }

        if (value.contains("american football") || value.contains("nfl")) {
            ids.add("american_football");
            return ids;
        }

        if (value.contains("basketball")) {
            ids.add("basketball");
            return ids;
        }

        if (value.contains("baseball")) {
            ids.add("baseball");
            return ids;
        }

        if (value.contains("hockey")) {
            ids.add("hockey");
            return ids;
        }

        if (value.contains("rugby") || value.contains("afl")) {
            ids.add("rugby");
            return ids;
        }

        if (value.contains("boxing")
                || value.contains("mma")
                || value.contains("ufc")
                || value.contains("wwe")
                || value.contains("fighting")) {
            ids.add("fighting");
            return ids;
        }

        if (value.contains("motor")
                || value.contains("formula")
                || value.contains("f1")
                || value.contains("racing")) {
            ids.add("formula_racing");
            ids.add("motogp_racing");
            return ids;
        }

        ids.add("other_sports");
        return ids;
    }


    private static boolean itemLooksRelevantToSport(
            LiveItem item,
            String sport) {

        if (item == null) return false;

        String wanted = safe(sport).toLowerCase(Locale.US).trim();
        if (wanted.isEmpty() || "all".equals(wanted)) return true;

        StringBuilder source = new StringBuilder();
        source.append(item.name).append(' ')
                .append(item.description).append(' ')
                .append(item.releaseInfo).append(' ');

        for (String genre : item.genres) {
            source.append(genre).append(' ');
        }

        String haystack = source.toString()
                .toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();

        if (wanted.contains("futsal")) return haystack.contains("futsal");
        if (wanted.contains("tennis")) return haystack.contains("tennis");
        if (wanted.contains("cricket")) return haystack.contains("cricket");
        if (wanted.contains("golf")) return haystack.contains("golf");
        if (wanted.contains("cycling")) return haystack.contains("cycling");
        if (wanted.contains("volleyball")) return haystack.contains("volleyball");
        if (wanted.contains("handball")) return haystack.contains("handball");
        if (wanted.contains("floorball")) return haystack.contains("floorball");
        if (wanted.contains("athletics")) return haystack.contains("athletics");
        if (wanted.contains("horse racing")) return haystack.contains("horse");
        if (wanted.contains("dart")) return haystack.contains("dart");
        if (wanted.contains("bowling")) return haystack.contains("bowling");
        if (wanted.contains("squash")) return haystack.contains("squash");
        if (wanted.contains("netball")) return haystack.contains("netball");
        if (wanted.contains("lacrosse")) return haystack.contains("lacrosse");
        if (wanted.contains("gymnastics")) return haystack.contains("gymnastics");

        String first = wanted.split(" ")[0];
        return first.length() >= 4 && haystack.contains(first);
    }

    private static boolean isKnownReplayCatalog(String id) {
        String value = safe(id);
        return "football".equals(value)
                || "basketball".equals(value)
                || "american_football".equals(value)
                || "baseball".equals(value)
                || "hockey".equals(value)
                || "rugby".equals(value)
                || "fighting".equals(value)
                || "formula_racing".equals(value)
                || "motogp_racing".equals(value)
                || "other_sports".equals(value);
    }

    private static void addSportForReplayCatalog(
            String id,
            LinkedHashSet<String> sports) {

        if (sports == null) return;
        String value = safe(id);

        if ("football".equals(value)) sports.add("Football");
        else if ("basketball".equals(value)) sports.add("Basketball");
        else if ("american_football".equals(value)) sports.add("American Football");
        else if ("baseball".equals(value)) sports.add("Baseball");
        else if ("hockey".equals(value)) sports.add("Hockey");
        else if ("rugby".equals(value)) sports.add("Rugby/AFL");
        else if ("fighting".equals(value)) {
            sports.add("Boxing");
            sports.add("MMA");
        } else if ("formula_racing".equals(value)
                || "motogp_racing".equals(value)) {
            sports.add("Motor Sport");
        }
    }

    private static void collectGenreOptions(
            JSONObject catalog,
            LinkedHashSet<String> output) {

        JSONArray extra = catalog.optJSONArray("extra");
        if (extra == null) return;

        for (int i = 0; i < extra.length(); i++) {
            JSONObject item = extra.optJSONObject(i);
            if (item == null) continue;

            if (!"genre".equalsIgnoreCase(item.optString("name", ""))) {
                continue;
            }

            JSONArray options = item.optJSONArray("options");
            if (options == null) continue;

            for (int j = 0; j < options.length(); j++) {
                String value = options.optString(j, "").trim();
                if (!value.isEmpty()) output.add(value);
            }
        }
    }

    private static JSONObject requestJson(String requestUrl)
            throws Exception {

        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection)
                    new URL(requestUrl).openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty(
                    "User-Agent",
                    "Streamix-Android-Live/2.0"
            );

            int code = connection.getResponseCode();
            InputStream input = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();

            String body = readBody(input);

            if (code < 200 || code >= 300) {
                throw new Exception("Live provider returned HTTP " + code);
            }

            if (body.trim().isEmpty()) {
                throw new Exception("Live provider returned an empty response.");
            }

            return new JSONObject(body);

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readBody(InputStream input)
            throws Exception {

        if (input == null) return "";

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, "UTF-8")
        );

        StringBuilder body = new StringBuilder();
        char[] buffer = new char[4096];
        int total = 0;
        int read;

        try {
            while ((read = reader.read(buffer)) >= 0) {
                total += read;
                if (total > MAX_RESPONSE_CHARS) {
                    throw new Exception(
                            "Live provider response is unexpectedly large."
                    );
                }
                body.append(buffer, 0, read);
            }
        } finally {
            try {
                reader.close();
            } catch (Exception ignored) {
            }
        }

        return body.toString();
    }

    private static String manifestRoot(String manifestUrl) {
        String value = safe(manifestUrl).trim();
        if (value.isEmpty()) return "";

        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }

        String lower = value.toLowerCase(Locale.US);
        String suffix = "/manifest.json";

        if (lower.endsWith(suffix)) {
            return value.substring(0, value.length() - suffix.length());
        }

        if (lower.endsWith("manifest.json")) {
            return value.substring(
                    0,
                    value.length() - "manifest.json".length()
            ).replaceAll("/+$", "");
        }

        return value;
    }

    public static String guessMimeType(String url) {
        String value = safe(url).toLowerCase(Locale.US);

        if (value.contains(".m3u8")) {
            return "application/x-mpegURL";
        }

        if (value.contains(".mpd")) {
            return "application/dash+xml";
        }

        return "";
    }

    public static String headersToJson(Map<String, String> headers) {
        JSONObject object = new JSONObject();
        if (headers == null) return object.toString();

        try {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null
                        && entry.getValue() != null) {
                    object.put(entry.getKey(), entry.getValue());
                }
            }
        } catch (Exception ignored) {
        }

        return object.toString();
    }

    private static void postItemsSuccess(
            final ItemsCallback callback,
            final ArrayList<LiveItem> items) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onSuccess(
                            items != null
                                    ? items
                                    : new ArrayList<LiveItem>()
                    );
                }
            }
        });
    }

    private static void postItemsError(
            final ItemsCallback callback,
            final String message) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) callback.onError(message);
            }
        });
    }

    private static void postStreamsSuccess(
            final StreamsCallback callback,
            final ArrayList<LiveStream> streams) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onSuccess(
                            streams != null
                                    ? streams
                                    : new ArrayList<LiveStream>()
                    );
                }
            }
        });
    }

    private static void postStreamsError(
            final StreamsCallback callback,
            final String message) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) callback.onError(message);
            }
        });
    }

    private static String cleanError(Throwable error, String fallback) {
        if (error == null) return fallback;
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return fallback;
        return message.trim();
    }

    private static String safe(String value) {
        return value != null ? value.trim() : "";
    }
}
