package org.mayweb.streamix.youtube;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.StreamixRegion;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Built-in YouTube add-on configuration.
 *
 * The add-on is NOT stored in AddonStore: users never install, see, disable
 * or delete it. Defaults are compiled in; the backend can override them
 * (GET /api/v1/youtube/config) so channels, shelves and add-on mirrors can be
 * changed without shipping a new APK. The last good remote copy is cached.
 */
public final class YouTubeConfig {

    private static final String PREFS = "streamix_youtube_config";
    private static final String KEY_REMOTE_JSON = "remote_json";
    private static final String KEY_REMOTE_AT = "remote_at";
    private static final String KEY_REMOTE_COUNTRY = "remote_country";
    private static final long REMOTE_REFRESH_MS = 6L * 60L * 60L * 1000L;

    /** "{}" = default (empty) add-on configuration, URL-encoded. */
    public static final String[] DEFAULT_ADDON_BASES = new String[]{
            "https://youtubio.elfhosted.com/%7B%7D/"
    };

    public static final String SORT_POPULAR = "View Count";
    public static final String SORT_LATEST = "Upload Date";

    // ------------------------------------------------------------------
    // Model
    // ------------------------------------------------------------------

    public static final class Shelf {
        public final String id;
        public final String title;
        public final List<String> queries;
        public final String sort;
        public final int max;
        public final boolean filterNoise;
        /** true = built from priority channels' newest uploads. */
        public final boolean channelsLatest;
        /** Position on the Home screen (0 = first row). */
        public final int homeIndex;

        public Shelf(
                String id,
                String title,
                List<String> queries,
                String sort,
                int max,
                boolean filterNoise,
                boolean channelsLatest,
                int homeIndex) {
            this.id = id;
            this.title = title;
            this.queries = queries == null ? Collections.<String>emptyList() : queries;
            this.sort = sort == null ? "" : sort;
            this.max = max <= 0 ? 20 : max;
            this.filterNoise = filterNoise;
            this.channelsLatest = channelsLatest;
            this.homeIndex = Math.max(0, homeIndex);
        }
    }

    public static final class Channel {
        public final String name;
        public final String id;

        public Channel(String name, String id) {
            this.name = name == null ? "" : name.trim();
            this.id = id == null ? "" : id.trim();
        }
    }

    private YouTubeConfig() {
    }

    // ------------------------------------------------------------------
    // Defaults
    // ------------------------------------------------------------------

    private static List<String> q(String... values) {
        return new ArrayList<String>(Arrays.asList(values));
    }

    public static List<Shelf> defaultShelves() {
        List<Shelf> list = new ArrayList<Shelf>();

        // Front page: what people are watching right now (recent + most viewed).
        list.add(new Shelf("yoruba_popular", "Popular Yoruba Movies",
                q("latest yoruba movie 2026 full movie", "yoruba movie 2026 premium", "new yoruba movie this week"),
                SORT_POPULAR, 20, true, false, 1));

        list.add(new Shelf("channels_latest", "New From Top Yoruba Channels",
                q(), SORT_LATEST, 20, true, true, 3));

        list.add(new Shelf("yoruba_new", "Latest Yoruba Movies",
                q("latest yoruba movie 2026", "yoruba movie 2026 full movie"),
                SORT_LATEST, 20, true, false, 5));

        list.add(new Shelf("nollywood_popular", "Popular Nollywood on YouTube",
                q("latest nollywood movie 2026 full movie", "nigerian movie 2026 full movie"),
                SORT_POPULAR, 20, true, false, 8));

        list.add(new Shelf("igbo_popular", "Igbo Movies",
                q("latest igbo movie 2026 full movie", "igbo nollywood movie 2026"),
                SORT_POPULAR, 20, true, false, 11));

        list.add(new Shelf("hausa_popular", "Hausa Films",
                q("latest hausa film 2026 full", "kannywood 2026 full film"),
                SORT_POPULAR, 20, true, false, 14));

        return list;
    }

    /**
     * Channels whose newest uploads get priority. Names are matched against
     * the channel shown on each search result, so ids are optional.
     * Only add-on-searchable names matter; ids are kept for future use.
     */
    public static List<Channel> defaultChannels() {
        List<Channel> list = new ArrayList<Channel>();
        list.add(new Channel("Yorubaplus", "UCeAH89bVuCLxp7MPOBZFZNQ"));
        list.add(new Channel("Faaji Tv", "UCY0W7QZJgGhp59K_Iaktxng"));
        list.add(new Channel("ApataTV+", "UC83tx3zGcvQ_rXzsZigTnEA"));
        list.add(new Channel("YorubaClassic Tv", "UCurglmSwxArcvQ1SXKPCCNg"));
        list.add(new Channel("OlumoTV", ""));
        list.add(new Channel("Yorubawood", ""));
        list.add(new Channel("ExcelTv", ""));
        list.add(new Channel("NigbatiTV", ""));
        return list;
    }

    // ------------------------------------------------------------------
    // Country packs (built-in, used when the backend has nothing for a country)
    // ------------------------------------------------------------------

    private static final int[] SLOTS = {1, 3, 5, 8, 11, 14};

    private static void add(
            List<Shelf> list, String id, String title, String sort, List<String> queries) {

        int slot = SLOTS[Math.min(list.size(), SLOTS.length - 1)];
        list.add(new Shelf(id, title, queries, sort, 20, true, false, slot));
    }

    /** Shelves for a country. Nigeria keeps the original Yoruba/Nollywood set. */
    public static List<Shelf> defaultShelvesFor(String countryCode) {
        String cc = countryCode == null ? "" : countryCode.trim().toUpperCase(java.util.Locale.US);

        if ("NG".equals(cc)) return defaultShelves();

        List<Shelf> list = new ArrayList<Shelf>();
        String name = StreamixRegion.nameFor(cc);

        if ("GH".equals(cc)) {
            add(list, "gh_popular", "Popular Ghana Movies", SORT_POPULAR,
                    q("latest ghana movie 2026 full movie", "ghallywood movie 2026"));
            add(list, "gh_twi", "Twi Movies", SORT_POPULAR,
                    q("latest twi movie 2026 full movie", "kumawood movie 2026"));
            add(list, "gh_new", "New Ghana Movies", SORT_LATEST,
                    q("ghana movie 2026", "new ghana movie this week"));
        } else if ("KE".equals(cc)) {
            add(list, "ke_popular", "Popular Kenyan Movies", SORT_POPULAR,
                    q("latest kenyan movie 2026 full movie", "kenyan film 2026"));
            add(list, "ke_swahili", "Swahili Movies", SORT_POPULAR,
                    q("swahili movie 2026 full movie", "filamu ya kiswahili 2026"));
            add(list, "ke_new", "New Kenyan Films", SORT_LATEST,
                    q("kenyan movie 2026", "new kenyan film this week"));
        } else if ("ZA".equals(cc)) {
            add(list, "za_popular", "Popular South African Films", SORT_POPULAR,
                    q("south african movie 2026 full movie", "mzansi film 2026 full"));
            add(list, "za_zulu", "Zulu & Xhosa Movies", SORT_POPULAR,
                    q("zulu movie 2026 full movie", "xhosa movie 2026 full movie"));
            add(list, "za_new", "New South African Movies", SORT_LATEST,
                    q("south african movie 2026", "mzansi movie this week"));
        } else if ("IN".equals(cc)) {
            add(list, "in_hindi", "Popular Hindi Movies", SORT_POPULAR,
                    q("latest hindi movie 2026 full movie", "bollywood full movie 2026"));
            add(list, "in_dubbed", "South Indian Movies (Hindi Dubbed)", SORT_POPULAR,
                    q("south indian hindi dubbed movie 2026 full movie"));
            add(list, "in_tamil", "Tamil Movies", SORT_POPULAR,
                    q("latest tamil movie 2026 full movie"));
            add(list, "in_telugu", "Telugu Movies", SORT_POPULAR,
                    q("latest telugu movie 2026 full movie"));
        } else if ("KR".equals(cc)) {
            add(list, "kr_movies", "Korean Movies", SORT_POPULAR,
                    q("korean movie full english sub 2026", "korean film full movie"));
            add(list, "kr_drama", "Korean Dramas", SORT_POPULAR,
                    q("korean drama full episode english sub 2026"));
        } else if ("US".equals(cc) || "GB".equals(cc) || "CA".equals(cc)
                || "AU".equals(cc) || "IE".equals(cc) || "NZ".equals(cc)) {
            addEnglishPack(list);
        } else if (StreamixRegion.GLOBAL.equals(cc)) {
            addEnglishPack(list);
        } else {
            addLanguagePack(list, cc, name);
        }

        if (list.isEmpty()) addEnglishPack(list);
        return list;
    }

    private static void addEnglishPack(List<Shelf> list) {
        add(list, "en_popular", "Popular Full Movies", SORT_POPULAR,
                q("full movie 2026 free", "full movie english 2026"));
        add(list, "en_action", "Action Movies", SORT_POPULAR,
                q("full action movie 2026", "action movie full english"));
        add(list, "en_docs", "Documentaries", SORT_POPULAR,
                q("full documentary 2026", "best documentary full"));
        add(list, "en_family", "Family Movies", SORT_POPULAR,
                q("full family movie 2026", "family movie full english"));
    }

    /** A country-named pack, plus a language pack where one clearly applies. */
    private static void addLanguagePack(List<Shelf> list, String cc, String name) {
        if (!StreamixRegion.GLOBAL.equals(cc) && !name.isEmpty()) {
            add(list, "cc_popular", "Popular " + name + " Movies", SORT_POPULAR,
                    q(name + " movie 2026 full movie", "latest " + name + " film full"));
            add(list, "cc_new", "New " + name + " Movies", SORT_LATEST,
                    q(name + " movie 2026", "new " + name + " film this week"));
        }

        String language = null;
        String title = null;
        String queries = null;

        if (isOneOf(cc, "FR", "BE", "SN", "CI", "CM", "CD", "ML", "BF", "TG", "BJ", "MA", "DZ", "TN")) {
            language = "fr"; title = "Films en fran\u00E7ais";
            queries = "film complet en fran\u00E7ais 2026|film complet vf 2026";
        } else if (isOneOf(cc, "ES", "MX", "AR", "CO", "CL", "PE", "VE", "EC", "UY", "BO")) {
            language = "es"; title = "Pel\u00EDculas en espa\u00F1ol";
            queries = "pel\u00EDcula completa en espa\u00F1ol 2026|pel\u00EDcula completa latino 2026";
        } else if (isOneOf(cc, "BR", "PT", "AO", "MZ")) {
            language = "pt"; title = "Filmes completos";
            queries = "filme completo dublado 2026|filme completo em portugu\u00EAs 2026";
        } else if (isOneOf(cc, "DE", "AT", "CH")) {
            language = "de"; title = "Spielfilme auf Deutsch";
            queries = "ganzer film deutsch 2026|spielfilm deutsch komplett 2026";
        } else if ("TR".equals(cc)) {
            language = "tr"; title = "T\u00FCrk Filmleri";
            queries = "t\u00FCrk filmi tek par\u00E7a 2026|yerli film full izle 2026";
        } else if ("ID".equals(cc)) {
            language = "id"; title = "Film Indonesia";
            queries = "film indonesia full movie 2026|film bioskop indonesia terbaru full";
        } else if ("PH".equals(cc)) {
            language = "tl"; title = "Tagalog Movies";
            queries = "tagalog movie full 2026|pinoy movie full 2026";
        } else if ("PK".equals(cc)) {
            language = "ur"; title = "Pakistani Movies";
            queries = "pakistani movie full 2026|urdu film full movie 2026";
        } else if (isOneOf(cc, "EG", "SA", "AE", "IQ", "JO", "LB", "KW", "QA")) {
            language = "ar"; title = "\u0623\u0641\u0644\u0627\u0645 \u0639\u0631\u0628\u064A\u0629";
            queries = "\u0641\u064A\u0644\u0645 \u0639\u0631\u0628\u064A \u0643\u0627\u0645\u0644 2026|\u0641\u064A\u0644\u0645 \u0643\u0627\u0645\u0644 \u0627\u0644\u0622\u0646";
        }

        if (language != null) {
            add(list, "lang_" + language, title, SORT_POPULAR, q(queries.split("\\|")));
        }

        add(list, "en_popular", "Popular Full Movies", SORT_POPULAR,
                q("full movie 2026 free", "full movie english 2026"));
    }

    private static boolean isOneOf(String value, String... options) {
        for (String option : options) {
            if (option.equals(value)) return true;
        }
        return false;
    }

    /** Channel priority list. Only Nigeria has curated channels; others rely on search. */
    public static List<Channel> defaultChannelsFor(String countryCode) {
        if ("NG".equalsIgnoreCase(countryCode)) return defaultChannels();
        return new ArrayList<Channel>();
    }

    // ------------------------------------------------------------------
    // Effective config (remote override on top of defaults)
    // ------------------------------------------------------------------

    /** Remote config for the user's country. Ignored unless the backend says it is for that country. */
    private static JSONObject cachedRemote(Context context) {
        JSONObject raw = cachedRemoteRaw(context);
        if (raw == null) return null;

        String code = StreamixRegion.getCode(context);
        String declared = raw.optString("country", "").trim();

        // A backend that does not know about countries returns one global
        // (Nigerian) list. Using it would put Nollywood on every home screen.
        if (declared.equalsIgnoreCase(code) || raw.optBoolean("global", false)) return raw;
        return null;
    }

    private static JSONObject cachedRemoteRaw(Context context) {
        try {
            String raw = prefs(context).getString(KEY_REMOTE_JSON, "");
            if (raw == null || raw.trim().isEmpty()) return null;
            return new JSONObject(raw);
        } catch (Exception e) {
            return null;
        }
    }

    public static List<String> addonBases(Context context) {
        List<String> bases = new ArrayList<String>();
        JSONObject remote = cachedRemoteRaw(context);
        if (remote != null) {
            JSONArray array = remote.optJSONArray("addon_bases");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    String base = normalizeBase(array.optString(i, ""));
                    if (!base.isEmpty() && !bases.contains(base)) bases.add(base);
                }
            }
        }
        // Compiled-in defaults always stay as the last fallback.
        for (String base : DEFAULT_ADDON_BASES) {
            String normalized = normalizeBase(base);
            if (!normalized.isEmpty() && !bases.contains(normalized)) bases.add(normalized);
        }
        return bases;
    }

    public static List<Shelf> shelves(Context context) {
        JSONObject remote = cachedRemote(context);
        if (remote != null) {
            JSONArray array = remote.optJSONArray("shelves");
            if (array != null && array.length() > 0) {
                List<Shelf> parsed = new ArrayList<Shelf>();
                for (int i = 0; i < array.length(); i++) {
                    JSONObject o = array.optJSONObject(i);
                    if (o == null) continue;
                    if (!o.optBoolean("enabled", true)) continue;

                    String id = o.optString("id", "").trim();
                    String title = o.optString("title", "").trim();
                    if (id.isEmpty() || title.isEmpty()) continue;

                    List<String> queries = new ArrayList<String>();
                    JSONArray qa = o.optJSONArray("queries");
                    if (qa != null) {
                        for (int j = 0; j < qa.length(); j++) {
                            String query = qa.optString(j, "").trim();
                            if (!query.isEmpty()) queries.add(query);
                        }
                    }

                    boolean channels = o.optBoolean("channels_latest", false);
                    if (queries.isEmpty() && !channels) continue;

                    parsed.add(new Shelf(
                            id,
                            title,
                            queries,
                            sortValue(o.optString("sort", "popular")),
                            o.optInt("max", 20),
                            o.optBoolean("filter_noise", true),
                            channels,
                            o.optInt("home_index", i * 3 + 1)));
                }
                if (!parsed.isEmpty()) return parsed;
            }
        }
        return defaultShelvesFor(StreamixRegion.getCode(context));
    }

    public static List<Channel> priorityChannels(Context context) {
        JSONObject remote = cachedRemote(context);
        if (remote != null) {
            JSONArray array = remote.optJSONArray("priority_channels");
            if (array != null && array.length() > 0) {
                List<Channel> parsed = new ArrayList<Channel>();
                for (int i = 0; i < array.length(); i++) {
                    JSONObject o = array.optJSONObject(i);
                    if (o == null) continue;
                    Channel channel = new Channel(o.optString("name", ""), o.optString("id", ""));
                    if (!channel.name.isEmpty()) parsed.add(channel);
                }
                if (!parsed.isEmpty()) return parsed;
            }
        }
        return defaultChannelsFor(StreamixRegion.getCode(context));
    }

    /** Accepts "popular"/"latest" or the add-on's literal sort names. */
    static String sortValue(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.US);
        if (value.equals("popular") || value.equals("view count") || value.equals("views")) return SORT_POPULAR;
        if (value.equals("latest") || value.equals("new") || value.equals("upload date")) return SORT_LATEST;
        if (value.isEmpty() || value.equals("relevance")) return "";
        return raw.trim();
    }

    static String normalizeBase(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return "";
        if (!value.startsWith("http://") && !value.startsWith("https://")) return "";
        if (value.endsWith("/manifest.json")) {
            value = value.substring(0, value.length() - "manifest.json".length());
        }
        if (!value.endsWith("/")) value += "/";
        return value;
    }

    // ------------------------------------------------------------------
    // Remote refresh (fire and forget, never blocks the UI)
    // ------------------------------------------------------------------

    public static void refreshRemoteAsync(final Context context, final String apiBaseUrl) {
        if (context == null || apiBaseUrl == null || apiBaseUrl.trim().isEmpty()) return;

        final Context app = context.getApplicationContext();
        final String country = StreamixRegion.getCode(app);
        long last = prefs(app).getLong(KEY_REMOTE_AT, 0L);
        boolean sameCountry = country.equals(prefs(app).getString(KEY_REMOTE_COUNTRY, ""));
        if (sameCountry && System.currentTimeMillis() - last < REMOTE_REFRESH_MS) return;

        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    String base = apiBaseUrl.endsWith("/") ? apiBaseUrl : apiBaseUrl + "/";
                    connection = (HttpURLConnection) new URL(base + "youtube/config?country="
                            + java.net.URLEncoder.encode(country, "UTF-8")).openConnection();
                    connection.setConnectTimeout(6000);
                    connection.setReadTimeout(8000);
                    connection.setRequestProperty("Accept", "application/json");

                    if (connection.getResponseCode() != 200) return;

                    InputStream stream = connection.getInputStream();
                    BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                    reader.close();

                    JSONObject json = new JSONObject(sb.toString());
                    if (json.has("shelves") || json.has("addon_bases") || json.has("priority_channels")) {
                        prefs(app).edit()
                                .putString(KEY_REMOTE_JSON, json.toString())
                                .putString(KEY_REMOTE_COUNTRY, country)
                                .putLong(KEY_REMOTE_AT, System.currentTimeMillis())
                                .apply();
                    }
                } catch (Exception ignored) {
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        }, "streamix-youtube-config");
        thread.setDaemon(true);
        thread.start();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
