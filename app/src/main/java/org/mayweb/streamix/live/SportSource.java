package org.mayweb.streamix.live;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.addon.AddonStore;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A Stremio add-on that Sport can list events from.
 *
 * Any installed add-on whose manifest looks sports/live related qualifies. No
 * add-on is hard-coded: highfly "Sports Streams", MediaFusion, StremVerse,
 * Flix-Streams live events and so on are all handled by reading the manifest.
 * The built-in StremVerse source is only a fallback for users who have not
 * installed anything yet.
 */
public final class SportSource {

    public static final int ROLE_EVENTS = 0;
    public static final int ROLE_LIVE = 1;
    public static final int ROLE_UPCOMING = 2;
    public static final int ROLE_REPLAY = 3;
    public static final int ROLE_CHANNELS = 4;

    static final String BUILTIN_MANIFEST_URL =
            "https://stremverse1.alwaysdata.net/manifest.json";

    private static final int MAX_CATALOGS_PER_SOURCE = 14;

    private static final Pattern SPORT_SIGNAL = Pattern.compile(
            "(?i)(sport|live\\s*events?|\\bevents?\\b|fixture|football|soccer"
                    + "|basketball|\\bnba\\b|\\bnfl\\b|\\bnhl\\b|\\bmlb\\b|\\bufc\\b"
                    + "|\\bmma\\b|boxing|\\bwwe\\b|\\bf1\\b|formula\\s*[1e]|motogp"
                    + "|nascar|cricket|tennis|golf|rugby|hockey|baseball|volleyball"
                    + "|handball|darts|snooker|cycling|\\bleague\\b|premier|champions"
                    + "|bundesliga|serie\\s*a|la\\s*liga|stremverse|\\bdazn\\b|\\bespn\\b"
                    + "|\\bmatch(es)?\\b)");

    private static final Pattern ROLE_REPLAY_RE = Pattern.compile(
            "(?i)(replay|recap|highlight|full\\s*match|\\bvod\\b|archive|condensed"
                    + "|on\\s*demand|past\\s*(matches|events)|finished)");

    private static final Pattern ROLE_CHANNELS_RE = Pattern.compile(
            "(?i)(24\\s*/?\\s*7|channels?|iptv|\\btv\\b)");

    private static final Pattern ROLE_UPCOMING_RE = Pattern.compile(
            "(?i)(upcoming|schedule|scheduled|\\blater\\b|tomorrow|\\bnext\\b"
                    + "|fixtures|coming)");

    private static final Pattern ROLE_LIVE_RE = Pattern.compile(
            "(?i)(live\\s*now|\\blive\\b|now\\s*playing|in\\s*play|on\\s*air"
                    + "|happening\\s*now|ongoing)");

    private static final Pattern GENERIC_CATALOG_NAME = Pattern.compile(
            "(?i)^(today|events?|all|sports?|matches|games|live|live\\s*now"
                    + "|upcoming|scheduled|featured|popular|trending|discover"
                    + "|live\\s*events?|live\\s*sports?|\\s*)$");

    /** One browsable list exposed by the add-on's manifest. */
    public static final class Catalog {
        public final String id;
        public final String type;
        public final String name;
        public final int role;
        public final boolean supportsSkip;
        public final boolean requiresGenre;
        public final boolean usable;
        public final ArrayList<String> genres;
        /** Extra path segment that must always be sent, e.g. "genre=All". */
        public final String fixedExtra;
        /** League name implied by the catalog itself (league rows). */
        public final String leagueHint;

        Catalog(String id,
                String type,
                String name,
                int role,
                boolean supportsSkip,
                boolean requiresGenre,
                boolean usable,
                ArrayList<String> genres,
                String fixedExtra,
                String leagueHint) {

            this.id = id;
            this.type = type;
            this.name = name;
            this.role = role;
            this.supportsSkip = supportsSkip;
            this.requiresGenre = requiresGenre;
            this.usable = usable;
            this.genres = genres;
            this.fixedExtra = fixedExtra == null ? "" : fixedExtra;
            this.leagueHint = leagueHint == null ? "" : leagueHint;
        }
    }

    public final String key;
    public final String name;
    public final String addonId;
    public final String manifestUrl;
    public final String logo;
    public final boolean builtIn;
    public final ArrayList<Catalog> catalogs;

    final String root;
    final String querySuffix;
    private final JSONObject manifest;

    private SportSource(
            String name,
            String addonId,
            String manifestUrl,
            String logo,
            boolean builtIn,
            JSONObject manifest,
            ArrayList<Catalog> catalogs) {

        this.name = name;
        this.addonId = addonId;
        this.manifestUrl = manifestUrl;
        this.key = manifestUrl;
        this.logo = logo;
        this.builtIn = builtIn;
        this.manifest = manifest;
        this.catalogs = catalogs;

        String base = manifestUrl;
        String suffix = "";
        int q = base.indexOf('?');
        if (q >= 0) {
            suffix = base.substring(q);
            base = base.substring(0, q);
        }

        if (base.toLowerCase(Locale.US).endsWith("manifest.json")) {
            base = base.substring(0, base.length() - "manifest.json".length());
        }
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }

        this.root = base;
        this.querySuffix = suffix;
    }

    // ---------------------------------------------------------------------
    // URLs
    // ---------------------------------------------------------------------

    String catalogUrl(Catalog catalog, String extra) {
        StringBuilder url = new StringBuilder(root)
                .append("/catalog/")
                .append(Uri.encode(catalog.type))
                .append('/')
                .append(Uri.encode(catalog.id));

        if (extra != null && !extra.isEmpty()) {
            url.append('/').append(extra);
        }

        return url.append(".json").append(querySuffix).toString();
    }

    String streamUrl(String type, String id) {
        return root
                + "/stream/"
                + Uri.encode(type)
                + "/"
                + Uri.encode(id, ":")
                + ".json"
                + querySuffix;
    }

    // ---------------------------------------------------------------------
    // Stream capability
    // ---------------------------------------------------------------------

    /**
     * True when this add-on declares a "stream" resource that covers the given
     * meta type and id. Mirrors how Stremio itself picks stream providers.
     */
    public boolean canStream(String type, String id) {
        if (builtIn) return true;

        JSONArray resources = manifest.optJSONArray("resources");
        if (resources == null) return false;

        for (int i = 0; i < resources.length(); i++) {
            Object entry = resources.opt(i);

            JSONArray types = manifest.optJSONArray("types");
            JSONArray prefixes = manifest.optJSONArray("idPrefixes");

            if (entry instanceof String) {
                if (!"stream".equalsIgnoreCase((String) entry)) continue;

            } else if (entry instanceof JSONObject) {
                JSONObject object = (JSONObject) entry;
                if (!"stream".equalsIgnoreCase(object.optString("name", ""))) {
                    continue;
                }
                if (object.optJSONArray("types") != null) {
                    types = object.optJSONArray("types");
                }
                if (object.optJSONArray("idPrefixes") != null) {
                    prefixes = object.optJSONArray("idPrefixes");
                }

            } else {
                continue;
            }

            if (arrayContains(types, type, true)
                    && prefixMatches(prefixes, id)) {
                return true;
            }
        }

        return false;
    }

    private static boolean arrayContains(
            JSONArray array,
            String wanted,
            boolean emptyMeansYes) {

        if (array == null || array.length() == 0) return emptyMeansYes;

        for (int i = 0; i < array.length(); i++) {
            if (wanted.equalsIgnoreCase(array.optString(i, ""))) return true;
        }
        return false;
    }

    private static boolean prefixMatches(JSONArray prefixes, String id) {
        if (prefixes == null || prefixes.length() == 0) return true;

        for (int i = 0; i < prefixes.length(); i++) {
            String prefix = prefixes.optString(i, "");
            if (!prefix.isEmpty() && id.startsWith(prefix)) return true;
        }
        return false;
    }

    /**
     * Like {@link #canStream} but requires the add-on to declare id prefixes.
     * Used when asking add-ons that did NOT list the event, so a generic
     * stream add-on is never queried with ids it knows nothing about.
     */
    public boolean canStreamStrict(String type, String id) {
        if (builtIn) return true;

        JSONArray resources = manifest.optJSONArray("resources");
        if (resources == null) return false;

        for (int i = 0; i < resources.length(); i++) {
            Object entry = resources.opt(i);

            JSONArray types = manifest.optJSONArray("types");
            JSONArray prefixes = manifest.optJSONArray("idPrefixes");

            if (entry instanceof JSONObject) {
                JSONObject object = (JSONObject) entry;
                if (!"stream".equalsIgnoreCase(object.optString("name", ""))) {
                    continue;
                }
                if (object.optJSONArray("types") != null) {
                    types = object.optJSONArray("types");
                }
                if (object.optJSONArray("idPrefixes") != null) {
                    prefixes = object.optJSONArray("idPrefixes");
                }
            } else if (!(entry instanceof String)
                    || !"stream".equalsIgnoreCase((String) entry)) {
                continue;
            }

            if (prefixes != null
                    && prefixes.length() > 0
                    && arrayContains(types, type, true)
                    && prefixMatches(prefixes, id)) {
                return true;
            }
        }

        return false;
    }

    /** Every enabled installed add-on, for stream lookups only. */
    static ArrayList<SportSource> allInstalledForStreams(Context context) {
        ArrayList<SportSource> result = new ArrayList<SportSource>();
        if (context == null) return result;

        JSONArray installed = AddonStore.getAll(context);
        if (installed == null) return result;

        for (int i = 0; i < installed.length(); i++) {
            JSONObject entry = installed.optJSONObject(i);
            if (entry == null || !entry.optBoolean("enabled", true)) continue;

            String manifestUrl = entry.optString("manifestUrl", "").trim();
            JSONObject manifest = entry.optJSONObject("manifest");
            if (manifestUrl.isEmpty() || manifest == null) continue;

            result.add(new SportSource(
                    manifest.optString("name", "Add-on").trim(),
                    manifest.optString("id", "").trim(),
                    manifestUrl,
                    "",
                    false,
                    manifest,
                    new ArrayList<Catalog>()));
        }

        return result;
    }

    // ---------------------------------------------------------------------
    // Discovery
    // ---------------------------------------------------------------------

    /** Every enabled installed add-on that looks like a sports/live source. */
    public static ArrayList<SportSource> discover(Context context) {
        ArrayList<SportSource> result = new ArrayList<SportSource>();
        if (context == null) return result;

        JSONArray installed = AddonStore.getAll(context);
        if (installed == null) return result;

        for (int i = 0; i < installed.length(); i++) {
            JSONObject entry = installed.optJSONObject(i);
            if (entry == null) continue;
            if (!entry.optBoolean("enabled", true)) continue;

            String manifestUrl = entry.optString("manifestUrl", "").trim();
            JSONObject manifest = entry.optJSONObject("manifest");
            if (manifestUrl.isEmpty() || manifest == null) continue;

            SportSource source = fromManifest(manifestUrl, manifest, false);
            if (source != null) result.add(source);
        }

        return result;
    }

    /** First-party fallback used only when the user has no sports add-on. */
    public static SportSource builtIn() {
        ArrayList<Catalog> catalogs = new ArrayList<Catalog>();

        catalogs.add(new Catalog(
                "stremverse_live_events", "tv", "Live Events",
                ROLE_LIVE, false, false, true,
                new ArrayList<String>(), "", ""));

        catalogs.add(new Catalog(
                "stremverse_xtra_events", "tv", "StremVerse Xtra",
                ROLE_EVENTS, false, false, true,
                new ArrayList<String>(), "", ""));

        catalogs.add(new Catalog(
                "stremverse_replays", "tv", "Replays",
                ROLE_REPLAY, false, false, true,
                new ArrayList<String>(), "genre=All", ""));

        return new SportSource(
                "StremVerse",
                "com.stremverse.org",
                BUILTIN_MANIFEST_URL,
                "",
                true,
                new JSONObject(),
                catalogs);
    }

    /**
     * Parses a manifest. Returns null when the add-on has nothing Sport can
     * list. Package-private so it can be unit tested without Android.
     */
    static SportSource fromManifest(
            String manifestUrl,
            JSONObject manifest,
            boolean builtIn) {

        JSONArray rawCatalogs = manifest.optJSONArray("catalogs");
        if (rawCatalogs == null || rawCatalogs.length() == 0) return null;

        String name = manifest.optString("name", "Sports add-on").trim();
        String addonId = manifest.optString("id", "").trim();
        String description = manifest.optString("description", "");

        boolean addonIsSporty =
                SPORT_SIGNAL.matcher(name + " " + addonId + " " + description)
                        .find();

        ArrayList<Catalog> parsed = new ArrayList<Catalog>();
        boolean anyCatalogSporty = false;

        for (int i = 0; i < rawCatalogs.length(); i++) {
            JSONObject raw = rawCatalogs.optJSONObject(i);
            if (raw == null) continue;

            Catalog catalog = parseCatalog(raw);
            if (catalog == null) continue;

            boolean sporty = catalogLooksSporty(raw, catalog);
            if (sporty) anyCatalogSporty = true;

            // In a sports add-on every catalog is sports. In a general add-on
            // only the sporty ones are used.
            if (catalog.usable && (addonIsSporty || sporty)) {
                parsed.add(catalog);
            }
        }

        if (parsed.isEmpty()) return null;
        if (!addonIsSporty && !anyCatalogSporty) return null;

        // Most useful catalogs first so the cap never drops "Live Now".
        ArrayList<Catalog> ordered = new ArrayList<Catalog>();
        int[] priority = {
                ROLE_LIVE, ROLE_UPCOMING, ROLE_EVENTS, ROLE_CHANNELS, ROLE_REPLAY
        };
        for (int role : priority) {
            for (Catalog catalog : parsed) {
                if (catalog.role == role
                        && ordered.size() < MAX_CATALOGS_PER_SOURCE) {
                    ordered.add(catalog);
                }
            }
        }

        return new SportSource(
                name,
                addonId,
                manifestUrl,
                manifest.optString("logo", "").trim(),
                builtIn,
                manifest,
                ordered);
    }

    private static boolean catalogLooksSporty(JSONObject raw, Catalog catalog) {
        String type = catalog.type.toLowerCase(Locale.US);
        if (type.equals("events") || type.equals("event")
                || type.equals("sport") || type.equals("sports")) {
            return true;
        }

        StringBuilder text = new StringBuilder();
        text.append(catalog.id).append(' ').append(catalog.name);
        for (String genre : catalog.genres) {
            text.append(' ').append(genre);
        }

        return SPORT_SIGNAL.matcher(text).find();
    }

    private static Catalog parseCatalog(JSONObject raw) {
        String id = raw.optString("id", "").trim();
        String type = raw.optString("type", "").trim();
        String name = raw.optString("name", id).trim();
        if (id.isEmpty() || type.isEmpty()) return null;

        boolean skip = false;
        boolean requiresGenre = false;
        boolean usable = true;
        ArrayList<String> genres = new ArrayList<String>();

        // Current manifest format.
        JSONArray extra = raw.optJSONArray("extra");
        if (extra != null) {
            for (int i = 0; i < extra.length(); i++) {
                JSONObject item = extra.optJSONObject(i);
                if (item == null) continue;

                String extraName = item.optString("name", "");
                boolean required = item.optBoolean("isRequired", false);

                if ("skip".equalsIgnoreCase(extraName)) {
                    skip = true;
                } else if ("genre".equalsIgnoreCase(extraName)) {
                    collectStrings(item.optJSONArray("options"), genres);
                    if (required) requiresGenre = true;
                } else if (required) {
                    usable = false;
                }
            }
        }

        // Legacy manifest format.
        JSONArray supported = raw.optJSONArray("extraSupported");
        if (supported != null) {
            for (int i = 0; i < supported.length(); i++) {
                if ("skip".equalsIgnoreCase(supported.optString(i, ""))) {
                    skip = true;
                }
            }
        }

        JSONArray requiredLegacy = raw.optJSONArray("extraRequired");
        if (requiredLegacy != null) {
            for (int i = 0; i < requiredLegacy.length(); i++) {
                String requiredName = requiredLegacy.optString(i, "");
                if ("genre".equalsIgnoreCase(requiredName)) {
                    requiresGenre = true;
                } else if (!"skip".equalsIgnoreCase(requiredName)) {
                    usable = false;
                }
            }
        }

        collectStrings(raw.optJSONArray("genres"), genres);

        if (requiresGenre && genres.isEmpty()) usable = false;

        int role = classifyRole(id, name);
        String leagueHint = "";

        if (role == ROLE_EVENTS
                && !GENERIC_CATALOG_NAME.matcher(name).find()
                && !name.isEmpty()) {
            leagueHint = name;
        }

        return new Catalog(
                id, type, name, role, skip, requiresGenre, usable,
                genres, "", leagueHint);
    }

    static int classifyRole(String id, String name) {
        String text = name + " " + id.replace('_', ' ').replace('-', ' ');

        if (ROLE_REPLAY_RE.matcher(text).find()) return ROLE_REPLAY;
        if (ROLE_CHANNELS_RE.matcher(text).find()) return ROLE_CHANNELS;
        if (ROLE_UPCOMING_RE.matcher(text).find()) return ROLE_UPCOMING;
        if (ROLE_LIVE_RE.matcher(text).find()) return ROLE_LIVE;
        return ROLE_EVENTS;
    }

    private static void collectStrings(JSONArray array, ArrayList<String> out) {
        if (array == null) return;

        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, "").trim();
            if (!value.isEmpty() && !out.contains(value)) out.add(value);
        }
    }
}
