package org.mayweb.streamix.settings;

import android.app.UiModeManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import org.mayweb.streamix.StreamixSession;
import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.StreamixEntitlementManager;

public final class StreamixSettings {

    private static final String PREFS = "streamix_user_settings_v1";

    public static final String PLAYER_INTERNAL = "internal";
    public static final String PLAYER_EXTERNAL = "external";

    public static final String ENGINE_AUTOMATIC = "automatic";
    public static final String ENGINE_LOCAL = "local";
    public static final String ENGINE_PRIVATE = "private";
    public static final String ENGINE_DEBRID = "debrid";

    /*
     * TV engine state pushed from a paired phone.
     *
     * NONE     -> TV uses its own normal Streamix settings.
     * PRIVATE  -> TV uses the accepted private TorrServer.
     * BUNDLED  -> TV explicitly uses the bundled localhost TorrServer.
     */
    public static final String TV_REMOTE_ENGINE_NONE = "none";
    public static final String TV_REMOTE_ENGINE_PRIVATE = "private";
    public static final String TV_REMOTE_ENGINE_BUNDLED = "bundled";

    public static final String PROFILE_SOFT = "soft";
    public static final String PROFILE_DEFAULT = "default";
    public static final String PROFILE_FAST = "fast";
    public static final String PROFILE_ULTRA_FAST = "ultra_fast";

    public static final String PRELOAD_NEVER = "never";
    public static final String PRELOAD_WIFI = "wifi";
    public static final String PRELOAD_ALWAYS = "always";

    public static final String DEBRID_OFF = "off";
    public static final String DEBRID_REAL = "real_debrid";
    public static final String DEBRID_ALL = "alldebrid";
    public static final String DEBRID_PREMIUMIZE = "premiumize";
    public static final String DEBRID_LINK = "debrid_link";

    public static final String AUTO_SUBTITLE_OFF = "off";
    public static final String AUTO_SUBTITLE_IF_NONE = "if_none";
    public static final String AUTO_SUBTITLE_IF_PREFERRED_MISSING = "if_preferred_missing";
    public static final String AUTO_SUBTITLE_ALWAYS = "always";

    public static final String UPDATE_NETWORK_WIFI = "wifi";
    public static final String UPDATE_NETWORK_ANY = "any";

    /*
     * Player style (graphics theme). To add a theme later:
     *   1. add a PLAYER_THEME_* id here,
     *   2. add it to PLAYER_THEME_IDS and PLAYER_THEME_LABELS (same order),
     *   3. add its layout in PlayerBinding.layoutNameFor() and its look in PlayerActivity.
     * The Settings screen builds its list from these arrays, so it needs no change.
     */
    public static final String PLAYER_THEME_MODERN = "modern";
    public static final String PLAYER_THEME_CLASSIC = "classic";

    private static final String[] PLAYER_THEME_IDS = {
            PLAYER_THEME_MODERN,
            PLAYER_THEME_CLASSIC
    };
    private static final String[] PLAYER_THEME_LABELS = {
            "Modern",
            "Classic"
    };

    private static final String K_PLAYER_THEME = "player_theme";
    private static final String K_PLAYER = "default_player";
    private static final String K_AUTO_NEXT = "auto_next";
    private static final String K_SKIP_INTRO = "skip_intro_learning";
    private static final String K_WATCH_NEXT = "tv_watch_next";
    private static final String K_SEEK = "seek_seconds";
    private static final String K_ENGINE = "streaming_engine";
    private static final String K_PRIVATE_SERVER = "private_torrserver";
    private static final String K_PRIVATE_SERVER_USERNAME = "private_torrserver_username";

    /*
     * Phone-side remembered state and TV-side accepted remote engine override.
     * These are local SharedPreferences only; none of this goes to the backend.
     */
    private static final String K_USE_PRIVATE_SERVER_FOR_TV =
            "use_private_server_for_tv";
    private static final String K_TV_REMOTE_ENGINE_MODE =
            "tv_remote_engine_mode";
    private static final String K_TV_REMOTE_PRIVATE_SERVER =
            "tv_remote_private_torrserver";
    private static final String K_TV_REMOTE_PRIVATE_USERNAME =
            "tv_remote_private_torrserver_username";
    private static final String K_RUN_BG = "run_server_background";
    private static final String K_PROFILE = "torrent_profile";
    private static final String K_APPLY_PROFILE_PRIVATE = "apply_profile_private_torrserver";
    private static final String K_CACHE_MB = "cache_mb";
    private static final String K_PLAYER_BUFFER_AHEAD_SECONDS = "player_buffer_ahead_seconds";
    private static final String K_PRELOAD = "preload_mode";
    private static final String K_AUTO_FALLBACK = "auto_source_fallback";
    private static final String K_DEBRID = "debrid_provider";
    private static final String K_PREFER_CACHED = "prefer_debrid_cached";
    private static final String K_FALLBACK_P2P = "debrid_fallback_p2p";
    private static final String K_MAX_RES = "max_resolution";
    private static final String K_MIN_PEERS = "minimum_peers";
    private static final String K_MAX_FILE_GB = "max_file_gb";
    private static final String K_RELEASE_PREF = "release_preference";
    private static final String K_SUB_LANG = "subtitle_language";
    private static final String K_SUB_SECONDARY = "subtitle_secondary";
    private static final String K_AUTO_SUBTITLE_MODE = "auto_subtitle_mode";
    private static final String K_ONLINE_SUBTITLES_ENABLED = "online_subtitles_enabled";
    private static final String K_OPENSUBTITLES_USERNAME = "opensubtitles_username";
    private static final String K_SSA = "ssa_ass";
    private static final String K_AUDIO_LANG = "audio_language";
    private static final String K_AUDIO_SECONDARY = "audio_secondary";
    private static final String K_PASSTHROUGH = "audio_passthrough";
    private static final String K_MOBILE_DATA = "mobile_data";
    private static final String K_PARALLEL = "parallel_addons";
    private static final String K_VERBOSE = "verbose_logs";
    private static final String K_TECH_SOURCE = "technical_source";
    private static final String K_KEEP_TORRENTS = "keep_torrents";
    private static final String K_KEEP_WARM_MINUTES = "keep_warm_minutes";
    private static final String K_RECENT_TORRENT_LIMIT = "recent_torrent_limit";

    /*
     * App update preferences.
     *
     * Automatic updates are ON by default. Runtime/update-transfer state is
     * maintained separately by StreamixUpdateManager so resetting normal
     * settings does not corrupt an in-progress Android DownloadManager job.
     */
    private static final String K_AUTO_UPDATES = "automatic_updates";
    private static final String K_UPDATE_NETWORK = "update_download_network";

    private StreamixSettings() {
    }

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getDefaultPlayer(Context c) {
        return p(c).getString(K_PLAYER, PLAYER_INTERNAL);
    }

    public static void setDefaultPlayer(Context c, String v) {
        p(c).edit().putString(K_PLAYER, safe(v, PLAYER_INTERNAL)).apply();
    }

    public static String getPlayerTheme(Context c) {
        String stored = p(c).getString(K_PLAYER_THEME, PLAYER_THEME_MODERN);
        for (String id : PLAYER_THEME_IDS) {
            if (id.equals(stored)) return stored;
        }
        return PLAYER_THEME_MODERN;
    }

    public static void setPlayerTheme(Context c, String v) {
        String value = PLAYER_THEME_MODERN;
        for (String id : PLAYER_THEME_IDS) {
            if (id.equals(v)) value = id;
        }
        p(c).edit().putString(K_PLAYER_THEME, value).apply();
    }

    public static boolean isClassicPlayerTheme(Context c) {
        return PLAYER_THEME_CLASSIC.equals(getPlayerTheme(c));
    }

    public static String[] playerThemeIds() {
        return PLAYER_THEME_IDS.clone();
    }

    public static String[] playerThemeLabels() {
        return PLAYER_THEME_LABELS.clone();
    }

    public static String labelPlayerTheme(Context c) {
        String current = getPlayerTheme(c);
        for (int i = 0; i < PLAYER_THEME_IDS.length; i++) {
            if (PLAYER_THEME_IDS[i].equals(current)) return PLAYER_THEME_LABELS[i];
        }
        return PLAYER_THEME_LABELS[0];
    }

    public static boolean isAutoNext(Context c) {
        return p(c).getBoolean(K_AUTO_NEXT, true);
    }

    public static void setAutoNext(Context c, boolean v) {
        p(c).edit().putBoolean(K_AUTO_NEXT, v).apply();
    }

    /** Learn each show's intro from the viewer and offer a Skip intro button. */
    public static boolean isSkipIntroEnabled(Context c) {
        return p(c).getBoolean(K_SKIP_INTRO, true);
    }

    public static void setSkipIntroEnabled(Context c, boolean v) {
        p(c).edit().putBoolean(K_SKIP_INTRO, v).apply();
    }

    /** Publish Continue Watching to the Android TV home screen. */
    public static boolean isWatchNextEnabled(Context c) {
        return p(c).getBoolean(K_WATCH_NEXT, true);
    }

    public static void setWatchNextEnabled(Context c, boolean v) {
        p(c).edit().putBoolean(K_WATCH_NEXT, v).apply();
    }

    public static int getSeekSeconds(Context c) {
        return p(c).getInt(K_SEEK, 10);
    }

    public static void setSeekSeconds(Context c, int v) {
        p(c).edit().putInt(K_SEEK, Math.max(5, Math.min(60, v))).apply();
    }

    public static String getStreamingEngine(Context c) {
        return p(c).getString(K_ENGINE, ENGINE_AUTOMATIC);
    }

    public static void setStreamingEngine(Context c, String v) {
        p(c).edit().putString(K_ENGINE, safe(v, ENGINE_AUTOMATIC)).apply();
    }

    public static String getPrivateTorrServerUrl(Context c) {
        return normalizeServerUrl(p(c).getString(K_PRIVATE_SERVER, ""));
    }

    public static void setPrivateTorrServerUrl(Context c, String v) {
        p(c).edit().putString(K_PRIVATE_SERVER, normalizeServerUrl(v)).apply();
    }

    public static String getPrivateTorrServerUsername(Context c) {
        return p(c).getString(K_PRIVATE_SERVER_USERNAME, "");
    }

    public static void setPrivateTorrServerUsername(Context c, String v) {
        p(c).edit().putString(K_PRIVATE_SERVER_USERNAME, v == null ? "" : v.trim()).apply();
    }

    /**
     * Phone-side last confirmed state of the TV control.
     *
     * This is not authoritative while the TV is offline; SettingsActivity
     * refreshes it from the paired TV whenever the TV can be reached.
     */
    public static boolean isUsePrivateServerForTv(Context c) {
        return p(c).getBoolean(
                K_USE_PRIVATE_SERVER_FOR_TV,
                false
        );
    }

    public static void setUsePrivateServerForTv(
            Context c,
            boolean enabled) {

        p(c).edit()
                .putBoolean(
                        K_USE_PRIVATE_SERVER_FOR_TV,
                        enabled
                )
                .apply();
    }

    public static String getTvRemoteEngineMode(
            Context c) {

        String mode =
                p(c).getString(
                        K_TV_REMOTE_ENGINE_MODE,
                        TV_REMOTE_ENGINE_NONE
                );

        if (TV_REMOTE_ENGINE_PRIVATE.equals(mode)) {
            return TV_REMOTE_ENGINE_PRIVATE;
        }

        if (TV_REMOTE_ENGINE_BUNDLED.equals(mode)) {
            return TV_REMOTE_ENGINE_BUNDLED;
        }

        return TV_REMOTE_ENGINE_NONE;
    }

    public static void applyTvRemotePrivateEngine(
            Context c,
            String serverUrl,
            String username) {

        String url =
                normalizeServerUrl(
                        serverUrl
                );

        p(c).edit()
                .putString(
                        K_TV_REMOTE_ENGINE_MODE,
                        TV_REMOTE_ENGINE_PRIVATE
                )
                .putString(
                        K_TV_REMOTE_PRIVATE_SERVER,
                        url
                )
                .putString(
                        K_TV_REMOTE_PRIVATE_USERNAME,
                        username == null ? "" : username.trim()
                )
                .apply();
    }

    public static void applyTvRemoteBundledEngine(
            Context c) {

        p(c).edit()
                .putString(
                        K_TV_REMOTE_ENGINE_MODE,
                        TV_REMOTE_ENGINE_BUNDLED
                )
                .remove(
                        K_TV_REMOTE_PRIVATE_SERVER
                )
                .remove(
                        K_TV_REMOTE_PRIVATE_USERNAME
                )
                .apply();

        SecureTokenStore.clearTvRemotePrivateServerPassword(
                c
        );
    }

    public static void clearTvRemoteEngineOverride(
            Context c) {

        p(c).edit()
                .putString(
                        K_TV_REMOTE_ENGINE_MODE,
                        TV_REMOTE_ENGINE_NONE
                )
                .remove(
                        K_TV_REMOTE_PRIVATE_SERVER
                )
                .remove(
                        K_TV_REMOTE_PRIVATE_USERNAME
                )
                .apply();

        SecureTokenStore.clearTvRemotePrivateServerPassword(
                c
        );
    }

    public static String getTvRemotePrivateServerUrl(
            Context c) {

        return normalizeServerUrl(
                p(c).getString(
                        K_TV_REMOTE_PRIVATE_SERVER,
                        ""
                )
        );
    }

    public static String getTvRemotePrivateServerUsername(
            Context c) {

        String value =
                p(c).getString(
                        K_TV_REMOTE_PRIVATE_USERNAME,
                        ""
                );

        return value == null ? "" : value.trim();
    }

    public static boolean isTvRemotePrivateEngineActive(
            Context c) {

        return isTelevision(c)
                &&
                TV_REMOTE_ENGINE_PRIVATE.equals(
                        getTvRemoteEngineMode(c)
                )
                &&
                /*
                 * Premium-only means live verified Premium, not merely an old
                 * cached is_pro=true value from a previous app process.
                 */
                StreamixEntitlementManager.isPremiumVerified(c)
                &&
                !getTvRemotePrivateServerUrl(c).isEmpty();
    }

    public static boolean isTvRemoteBundledEngineActive(
            Context c) {

        if (!isTelevision(c)) {
            return false;
        }

        String mode =
                getTvRemoteEngineMode(c);

        /*
         * A stored private override is Premium-only. When Premium is no longer
         * active, fail safely back to bundled TorrServer instead of continuing
         * to use the remote private server.
         */
        if (
                TV_REMOTE_ENGINE_PRIVATE.equals(
                        mode
                )
                        &&
                !isTvRemotePrivateEngineActive(c)
        ) {
            return true;
        }

        return TV_REMOTE_ENGINE_BUNDLED.equals(
                mode
        );
    }

    public static String getEffectiveStreamingEngine(
            Context c) {

        if (isTvRemotePrivateEngineActive(c)) {
            return ENGINE_PRIVATE;
        }

        if (isTvRemoteBundledEngineActive(c)) {
            return ENGINE_LOCAL;
        }

        return getStreamingEngine(c);
    }

    public static String getEffectivePrivateTorrServerUrl(
            Context c) {

        if (isTvRemotePrivateEngineActive(c)) {
            return getTvRemotePrivateServerUrl(
                    c
            );
        }

        return getPrivateTorrServerUrl(
                c
        );
    }

    public static String getEffectivePrivateTorrServerUsername(
            Context c) {

        if (isTvRemotePrivateEngineActive(c)) {
            return getTvRemotePrivateServerUsername(
                    c
            );
        }

        return getPrivateTorrServerUsername(
                c
        );
    }

    public static boolean isRealDebridConfigured(Context c) {
        return DEBRID_REAL.equals(getDebridProvider(c))
                && SecureTokenStore.hasDebridToken(c);
    }

    public static boolean shouldTryDebrid(Context c) {
        String engine =
                getEffectiveStreamingEngine(
                        c
                );

        return isRealDebridConfigured(c)
                && (
                ENGINE_DEBRID.equals(engine)
                        ||
                ENGINE_AUTOMATIC.equals(engine)
                );
    }

    public static boolean shouldUsePrivateTorrServer(Context c) {
        String engine =
                getEffectiveStreamingEngine(
                        c
                );

        String url =
                getEffectivePrivateTorrServerUrl(
                        c
                );

        return !url.isEmpty()
                &&
                (
                ENGINE_PRIVATE.equals(engine)
                        ||
                ENGINE_AUTOMATIC.equals(engine)
                );
    }

    public static String getTorrServerBaseUrl(Context c) {
        if (shouldUsePrivateTorrServer(c)) {
            return getEffectivePrivateTorrServerUrl(
                    c
            );
        }

        return "http://127.0.0.1:8090";
    }

    public static boolean isRunServerInBackground(Context c) {
        return p(c).getBoolean(K_RUN_BG, true);
    }

    public static void setRunServerInBackground(Context c, boolean v) {
        p(c).edit().putBoolean(K_RUN_BG, v).apply();
    }

    public static String getTorrentProfile(Context c) {
        return p(c).getString(K_PROFILE, PROFILE_DEFAULT);
    }

    public static void setTorrentProfile(Context c, String v) {
        p(c).edit().putString(K_PROFILE, safe(v, PROFILE_DEFAULT)).apply();
    }

    public static boolean isApplyProfileToPrivateTorrServer(Context c) {
        return p(c).getBoolean(K_APPLY_PROFILE_PRIVATE, false);
    }

    public static void setApplyProfileToPrivateTorrServer(Context c, boolean v) {
        p(c).edit().putBoolean(K_APPLY_PROFILE_PRIVATE, v).apply();
    }

    public static int getCacheMb(Context c) {
        return p(c).getInt(K_CACHE_MB, 0);
    }

    public static void setCacheMb(Context c, int v) {
        p(c).edit().putInt(K_CACHE_MB, Math.max(0, v)).apply();
    }

    /**
     * Maximum amount of network media the internal Media3 player may buffer
     * ahead of the current playback position. The value is intentionally
     * bounded so a mistaken preference cannot make Streamix pull an
     * unreasonably large part of a stream/torrent.
     */
    public static int getPlayerBufferAheadSeconds(Context c) {
        int value = p(c).getInt(K_PLAYER_BUFFER_AHEAD_SECONDS, 60);

        if (value <= 15) return 15;
        if (value <= 30) return 30;
        if (value <= 60) return 60;
        if (value <= 180) return 180;
        return 300;
    }

    /**
     * Buffer-ahead actually used by the player. Android TV is capped at 30 s
     * because buffered media lives on a small Java heap there.
     */
    public static int getEffectivePlayerBufferAheadSeconds(Context c) {
        int value = getPlayerBufferAheadSeconds(c);
        return StreamixRemoteManager.isTvDevice(c) ? Math.min(value, 30) : value;
    }

    public static void setPlayerBufferAheadSeconds(Context c, int seconds) {
        int clean;

        if (seconds <= 15) {
            clean = 15;
        } else if (seconds <= 30) {
            clean = 30;
        } else if (seconds <= 60) {
            clean = 60;
        } else if (seconds <= 180) {
            clean = 180;
        } else {
            clean = 300;
        }

        p(c).edit()
                .putInt(K_PLAYER_BUFFER_AHEAD_SECONDS, clean)
                .apply();
    }

    public static String labelPlayerBufferAhead(Context c) {
        int seconds = getEffectivePlayerBufferAheadSeconds(c);

        if (seconds < 60) return seconds + " seconds";
        if (seconds == 60) return "1 minute";
        return (seconds / 60) + " minutes";
    }

    public static String getPreloadMode(Context c) {
        return p(c).getString(K_PRELOAD, PRELOAD_WIFI);
    }

    public static void setPreloadMode(Context c, String v) {
        p(c).edit().putString(K_PRELOAD, safe(v, PRELOAD_WIFI)).apply();
    }

    // Smart source choice on slow internet: auto / always / off
    public static final String SMART_SOURCES_AUTO = "auto";
    public static final String SMART_SOURCES_ALWAYS = "always";
    public static final String SMART_SOURCES_OFF = "off";
    private static final String K_SMART_SOURCES = "smart_sources_mode";

    public static String getSmartSourcesMode(Context c) {
        String v = p(c).getString(K_SMART_SOURCES, SMART_SOURCES_AUTO);
        if (SMART_SOURCES_ALWAYS.equals(v) || SMART_SOURCES_OFF.equals(v)) return v;
        return SMART_SOURCES_AUTO;
    }

    public static void setSmartSourcesMode(Context c, String v) {
        p(c).edit().putString(K_SMART_SOURCES, safe(v, SMART_SOURCES_AUTO)).apply();
    }

    public static String labelSmartSources(Context c) {
        String v = getSmartSourcesMode(c);
        if (SMART_SOURCES_ALWAYS.equals(v)) return "Always smaller";
        if (SMART_SOURCES_OFF.equals(v)) return "Off";
        return "Automatic";
    }

    public static boolean isAutoSourceFallback(Context c) {
        return p(c).getBoolean(K_AUTO_FALLBACK, true);
    }

    public static void setAutoSourceFallback(Context c, boolean v) {
        p(c).edit().putBoolean(K_AUTO_FALLBACK, v).apply();
    }

    public static String getDebridProvider(Context c) {
        return p(c).getString(K_DEBRID, DEBRID_OFF);
    }

    public static void setDebridProvider(Context c, String v) {
        p(c).edit().putString(K_DEBRID, safe(v, DEBRID_OFF)).apply();
    }

    public static boolean isPreferDebridCached(Context c) {
        return p(c).getBoolean(K_PREFER_CACHED, true);
    }

    public static void setPreferDebridCached(Context c, boolean v) {
        p(c).edit().putBoolean(K_PREFER_CACHED, v).apply();
    }

    public static boolean isDebridFallbackP2p(Context c) {
        return p(c).getBoolean(K_FALLBACK_P2P, true);
    }

    public static void setDebridFallbackP2p(Context c, boolean v) {
        p(c).edit().putBoolean(K_FALLBACK_P2P, v).apply();
    }

    public static String getMaxResolution(Context c) {
        return p(c).getString(K_MAX_RES, "auto");
    }

    public static void setMaxResolution(Context c, String v) {
        p(c).edit().putString(K_MAX_RES, safe(v, "auto")).apply();
    }

    public static int getMinimumPeers(Context c) {
        return p(c).getInt(K_MIN_PEERS, 3);
    }

    public static void setMinimumPeers(Context c, int v) {
        p(c).edit().putInt(K_MIN_PEERS, Math.max(0, v)).apply();
    }

    public static int getMaxFileGb(Context c) {
        return p(c).getInt(K_MAX_FILE_GB, 0);
    }

    public static void setMaxFileGb(Context c, int v) {
        p(c).edit().putInt(K_MAX_FILE_GB, Math.max(0, v)).apply();
    }

    public static String getReleasePreference(Context c) {
        return p(c).getString(K_RELEASE_PREF, "balanced");
    }

    public static void setReleasePreference(Context c, String v) {
        p(c).edit().putString(K_RELEASE_PREF, safe(v, "balanced")).apply();
    }

    public static String getSubtitleLanguage(Context c) {
        return p(c).getString(K_SUB_LANG, "English");
    }

    public static void setSubtitleLanguage(Context c, String v) {
        p(c).edit().putString(K_SUB_LANG, safe(v, "English")).apply();
    }

    public static String getSubtitleSecondary(Context c) {
        return p(c).getString(K_SUB_SECONDARY, "None");
    }

    public static void setSubtitleSecondary(Context c, String v) {
        p(c).edit().putString(K_SUB_SECONDARY, safe(v, "None")).apply();
    }

    public static boolean isOnlineSubtitlesEnabled(Context c) {
        return p(c).getBoolean(K_ONLINE_SUBTITLES_ENABLED, true);
    }

    public static void setOnlineSubtitlesEnabled(Context c, boolean enabled) {
        p(c).edit().putBoolean(K_ONLINE_SUBTITLES_ENABLED, enabled).apply();
    }

    public static String getAutoSubtitleMode(Context c) {
        String value = p(c).getString(K_AUTO_SUBTITLE_MODE, AUTO_SUBTITLE_OFF);
        if (AUTO_SUBTITLE_IF_NONE.equals(value)) return value;
        if (AUTO_SUBTITLE_IF_PREFERRED_MISSING.equals(value)) return value;
        if (AUTO_SUBTITLE_ALWAYS.equals(value)) return value;
        return AUTO_SUBTITLE_OFF;
    }

    public static void setAutoSubtitleMode(Context c, String v) {
        String value = safe(v, AUTO_SUBTITLE_OFF);
        if (!AUTO_SUBTITLE_IF_NONE.equals(value)
                && !AUTO_SUBTITLE_IF_PREFERRED_MISSING.equals(value)
                && !AUTO_SUBTITLE_ALWAYS.equals(value)) {
            value = AUTO_SUBTITLE_OFF;
        }
        p(c).edit().putString(K_AUTO_SUBTITLE_MODE, value).apply();
    }

    public static String labelAutoSubtitleMode(Context c) {
        String value = getAutoSubtitleMode(c);
        if (AUTO_SUBTITLE_IF_NONE.equals(value)) return "If none found";
        if (AUTO_SUBTITLE_IF_PREFERRED_MISSING.equals(value)) return "When needed";
        if (AUTO_SUBTITLE_ALWAYS.equals(value)) return "Always";
        return "Off";
    }

    public static String getOpenSubtitlesUsername(Context c) {
        String value = p(c).getString(K_OPENSUBTITLES_USERNAME, "");
        return value == null ? "" : value.trim();
    }

    public static void setOpenSubtitlesUsername(Context c, String v) {
        p(c).edit().putString(
                K_OPENSUBTITLES_USERNAME,
                v == null ? "" : v.trim()
        ).apply();
    }

    /**
     * Converts the language labels shown in Settings (or common ISO-639 values
     * reported by Media3) to the 2-letter code used by OpenSubtitles.com.
     */
    public static String subtitleLanguageCode(String value) {
        if (value == null) return "";
        String v = value.trim().toLowerCase(java.util.Locale.US);
        if (v.isEmpty() || "none".equals(v) || "off".equals(v) || "und".equals(v)) return "";

        if ("english".equals(v) || "en".equals(v) || "eng".equals(v)) return "en";
        if ("spanish".equals(v) || "es".equals(v) || "spa".equals(v)) return "es";
        if ("french".equals(v) || "fr".equals(v) || "fra".equals(v) || "fre".equals(v)) return "fr";
        if ("german".equals(v) || "de".equals(v) || "deu".equals(v) || "ger".equals(v)) return "de";
        if ("portuguese".equals(v) || "pt".equals(v) || "por".equals(v)) return "pt";
        if ("italian".equals(v) || "it".equals(v) || "ita".equals(v)) return "it";
        if ("dutch".equals(v) || "nl".equals(v) || "nld".equals(v) || "dut".equals(v)) return "nl";
        if ("russian".equals(v) || "ru".equals(v) || "rus".equals(v)) return "ru";
        if ("polish".equals(v) || "pl".equals(v) || "pol".equals(v)) return "pl";
        if ("turkish".equals(v) || "tr".equals(v) || "tur".equals(v)) return "tr";
        if ("arabic".equals(v) || "ar".equals(v) || "ara".equals(v)) return "ar";
        if ("hindi".equals(v) || "hi".equals(v) || "hin".equals(v)) return "hi";
        if ("indonesian".equals(v) || "id".equals(v) || "ind".equals(v)) return "id";
        if ("japanese".equals(v) || "ja".equals(v) || "jpn".equals(v)) return "ja";
        if ("korean".equals(v) || "ko".equals(v) || "kor".equals(v)) return "ko";
        if ("chinese".equals(v) || "zh".equals(v) || "zho".equals(v) || "chi".equals(v)) return "zh";
        if ("vietnamese".equals(v) || "vi".equals(v) || "vie".equals(v)) return "vi";

        return v.length() == 2 ? v : "";
    }

    public static String subtitleLanguageLabel(String code) {
        String v = subtitleLanguageCode(code);
        if ("en".equals(v)) return "English";
        if ("es".equals(v)) return "Spanish";
        if ("fr".equals(v)) return "French";
        if ("de".equals(v)) return "German";
        if ("pt".equals(v)) return "Portuguese";
        if ("it".equals(v)) return "Italian";
        if ("nl".equals(v)) return "Dutch";
        if ("ru".equals(v)) return "Russian";
        if ("pl".equals(v)) return "Polish";
        if ("tr".equals(v)) return "Turkish";
        if ("ar".equals(v)) return "Arabic";
        if ("hi".equals(v)) return "Hindi";
        if ("id".equals(v)) return "Indonesian";
        if ("ja".equals(v)) return "Japanese";
        if ("ko".equals(v)) return "Korean";
        if ("zh".equals(v)) return "Chinese";
        if ("vi".equals(v)) return "Vietnamese";
        return code == null || code.trim().isEmpty() ? "Subtitle" : code.trim();
    }

    public static boolean isSsaAssEnabled(Context c) {
        return p(c).getBoolean(K_SSA, false);
    }

    public static void setSsaAssEnabled(Context c, boolean v) {
        p(c).edit().putBoolean(K_SSA, v).apply();
    }

    public static String getAudioLanguage(Context c) {
        return p(c).getString(K_AUDIO_LANG, "English");
    }

    public static void setAudioLanguage(Context c, String v) {
        p(c).edit().putString(K_AUDIO_LANG, safe(v, "English")).apply();
    }

    public static String getAudioSecondary(Context c) {
        return p(c).getString(K_AUDIO_SECONDARY, "None");
    }

    public static void setAudioSecondary(Context c, String v) {
        p(c).edit().putString(K_AUDIO_SECONDARY, safe(v, "None")).apply();
    }

    public static boolean isAudioPassthrough(Context c) {
        return p(c).getBoolean(K_PASSTHROUGH, false);
    }

    public static void setAudioPassthrough(Context c, boolean v) {
        p(c).edit().putBoolean(K_PASSTHROUGH, v).apply();
    }

    public static boolean isMobileDataAllowed(Context c) {
        return p(c).getBoolean(K_MOBILE_DATA, true);
    }

    public static void setMobileDataAllowed(Context c, boolean v) {
        p(c).edit().putBoolean(K_MOBILE_DATA, v).apply();
    }

    public static int getParallelAddonRequests(Context c) {
        return p(c).getInt(K_PARALLEL, 4);
    }

    public static void setParallelAddonRequests(Context c, int v) {
        p(c).edit().putInt(K_PARALLEL, Math.max(1, Math.min(8, v))).apply();
    }

    public static boolean isVerboseLogs(Context c) {
        return p(c).getBoolean(K_VERBOSE, false);
    }

    public static void setVerboseLogs(Context c, boolean v) {
        p(c).edit().putBoolean(K_VERBOSE, v).apply();
    }

    public static boolean isShowTechnicalSource(Context c) {
        return p(c).getBoolean(K_TECH_SOURCE, false);
    }

    public static void setShowTechnicalSource(Context c, boolean v) {
        p(c).edit().putBoolean(K_TECH_SOURCE, v).apply();
    }

    public static boolean isKeepRecentTorrents(Context c) {
        return p(c).getBoolean(K_KEEP_TORRENTS, true);
    }

    public static void setKeepRecentTorrents(Context c, boolean v) {
        p(c).edit().putBoolean(K_KEEP_TORRENTS, v).apply();
    }

    public static boolean isKeepTorrents(Context c) {
        return isKeepRecentTorrents(c);
    }

    public static void setKeepTorrents(Context c, boolean v) {
        setKeepRecentTorrents(c, v);
    }

    public static int getKeepWarmMinutes(Context c) {
        return Math.max(0, Math.min(120, p(c).getInt(K_KEEP_WARM_MINUTES, 30)));
    }

    public static void setKeepWarmMinutes(Context c, int minutes) {
        p(c).edit().putInt(
                K_KEEP_WARM_MINUTES,
                Math.max(0, Math.min(120, minutes))
        ).apply();
    }

    public static int getRecentTorrentLimit(Context c) {
        return Math.max(5, Math.min(50, p(c).getInt(K_RECENT_TORRENT_LIMIT, 15)));
    }

    public static void setRecentTorrentLimit(Context c, int value) {
        p(c).edit().putInt(
                K_RECENT_TORRENT_LIMIT,
                Math.max(5, Math.min(50, value))
        ).apply();
    }

    public static String labelKeepWarm(Context c) {
        int minutes = getKeepWarmMinutes(c);
        if (minutes <= 0) return "Off";
        if (minutes == 60) return "1 hour";
        if (minutes == 120) return "2 hours";
        return minutes + " minutes";
    }

    public static String labelRecentTorrentLimit(Context c) {
        return getRecentTorrentLimit(c) + " streams";
    }

    public static boolean isAutomaticUpdatesEnabled(
            Context c) {

        return p(c).getBoolean(
                K_AUTO_UPDATES,
                true
        );
    }

    public static void setAutomaticUpdatesEnabled(
            Context c,
            boolean enabled) {

        p(c).edit()
                .putBoolean(
                        K_AUTO_UPDATES,
                        enabled
                )
                .apply();
    }

    public static String getUpdateNetwork(
            Context c) {

        String value =
                p(c).getString(
                        K_UPDATE_NETWORK,
                        UPDATE_NETWORK_WIFI
                );

        if (UPDATE_NETWORK_ANY.equals(value)) {
            return UPDATE_NETWORK_ANY;
        }

        return UPDATE_NETWORK_WIFI;
    }

    public static void setUpdateNetwork(
            Context c,
            String value) {

        String clean =
                UPDATE_NETWORK_ANY.equals(value)
                        ?
                UPDATE_NETWORK_ANY
                        :
                UPDATE_NETWORK_WIFI;

        p(c).edit()
                .putString(
                        K_UPDATE_NETWORK,
                        clean
                )
                .apply();
    }

    public static boolean isUpdateWifiOnly(
            Context c) {

        return UPDATE_NETWORK_WIFI.equals(
                getUpdateNetwork(c)
        );
    }

    public static String labelUpdateNetwork(
            Context c) {

        return isUpdateWifiOnly(c)
                ?
        "Wi-Fi / unmetered"
                :
        "Wi-Fi + mobile data";
    }


    public static String labelPlayer(Context c) {
        return PLAYER_EXTERNAL.equals(getDefaultPlayer(c)) ? "External player" : "Internal ExoPlayer";
    }

    public static String labelEngine(Context c) {
        String v =
                getEffectiveStreamingEngine(
                        c
                );

        if (ENGINE_LOCAL.equals(v)) {
            return isTvRemoteBundledEngineActive(c)
                    ? "Local TorrServer • Phone override"
                    : "Local TorrServer";
        }

        if (ENGINE_PRIVATE.equals(v)) {
            return isTvRemotePrivateEngineActive(c)
                    ? "Private TorrServer • Phone override"
                    : "Private TorrServer";
        }

        if (ENGINE_DEBRID.equals(v)) return "Debrid";
        return "Automatic";
    }

    public static String labelProfile(Context c) {
        String v = getTorrentProfile(c);
        if (PROFILE_SOFT.equals(v)) return "Soft";
        if (PROFILE_FAST.equals(v)) return "Fast";
        if (PROFILE_ULTRA_FAST.equals(v)) return "Ultra Fast";
        return "Default";
    }

    public static String labelTorrentServerTuning(Context c) {
        String profile = getTorrentProfile(c);

        if (PROFILE_SOFT.equals(profile)) {
            return "32 MB • 70% read-ahead • 20 connections";
        }

        if (PROFILE_FAST.equals(profile)) {
            return "96 MB • 100% read-ahead • 40 connections";
        }

        if (PROFILE_ULTRA_FAST.equals(profile)) {
            return "128 MB • 100% read-ahead • 60 connections";
        }

        return "64 MB • 95% read-ahead • 25 connections";
    }

    public static String labelCache(Context c) {
        int mb = getCacheMb(c);
        if (mb <= 0) return "No persistent cache";
        if (mb >= 1024 && mb % 1024 == 0) return (mb / 1024) + " GB";
        return mb + " MB";
    }

    public static String labelPreload(Context c) {
        String v = getPreloadMode(c);
        if (PRELOAD_NEVER.equals(v)) return "Never";
        if (PRELOAD_ALWAYS.equals(v)) return "Always";
        return "Wi-Fi only";
    }

    public static String labelDebrid(Context c) {
        String v = getDebridProvider(c);
        if (DEBRID_REAL.equals(v)) return "Real-Debrid";
        if (DEBRID_ALL.equals(v)) return "AllDebrid";
        if (DEBRID_PREMIUMIZE.equals(v)) return "Premiumize";
        if (DEBRID_LINK.equals(v)) return "Debrid-Link";
        return "Off";
    }

    public static String labelResolution(Context c) {
        String v = getMaxResolution(c);
        if ("2160".equals(v)) return "4K";
        if ("1080".equals(v)) return "1080p";
        if ("720".equals(v)) return "720p";
        if ("480".equals(v)) return "480p";
        return "Automatic";
    }

    public static String labelMaxFile(Context c) {
        int v = getMaxFileGb(c);
        return v <= 0 ? "Unlimited" : v + " GB";
    }

    public static String labelReleasePreference(Context c) {
        String v = getReleasePreference(c);
        if ("webdl".equals(v)) return "Prefer WEB-DL";
        if ("bluray".equals(v)) return "Prefer BluRay";
        if ("small".equals(v)) return "Prefer smaller files";
        if ("seeded".equals(v)) return "Prefer more peers";
        return "Balanced";
    }

    private static boolean isTelevision(Context c) {
        if (c == null) {
            return false;
        }

        UiModeManager manager =
                (UiModeManager)
                        c.getSystemService(
                                Context.UI_MODE_SERVICE
                        );

        return manager != null
                &&
                manager.getCurrentModeType()
                        ==
                Configuration.UI_MODE_TYPE_TELEVISION;
    }

    public static String normalizeServerUrl(String v) {
        if (v == null) return "";
        String s = v.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.isEmpty()) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        return s;
    }

    public static void resetAll(Context c) {
        p(c).edit().clear().apply();
        SecureTokenStore.clear(c);
    }

    private static String safe(String v, String fallback) {
        return v == null || v.trim().isEmpty() ? fallback : v;
    }
}
