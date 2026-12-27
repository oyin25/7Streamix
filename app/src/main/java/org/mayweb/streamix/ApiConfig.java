package org.mayweb.streamix;

public class ApiConfig {

    // ============================================================
    // STREAMIX DEVELOPMENT SERVER
    //
    // Used only by development helpers that still need the PC/LAN
    // address. Playback itself must never construct a Node/VPS URL.
    // ============================================================

    public static final String STREAMIX_HOST =
            "";


    // ============================================================
    // LEGACY DEVELOPMENT PORT CONSTANTS
    //
    // Kept only so older helper classes still compile. The hardened
    // Android playback flow does NOT connect to Node/TorrServer by
    // using these values.
    // ============================================================

    public static final int STREAMIX_API_PORT =
            80;

    public static final int STREAMIX_STREAM_PORT =
            3000;

    public static final int TORRSERVER_PORT =
            8090;


    // ============================================================
    // MODE
    // ============================================================

    public static final boolean USE_LOCAL_BACKEND =
            false;

    // Development-only diagnostics. Keep both false in release builds.
    public static final boolean DEVELOPER_MODE = true;
    public static final boolean DEBUG_NETWORK_ERRORS = true;


    // ============================================================
    // STREAMIX PHP API
    //
    // Android talks to the PHP API for authenticated playback start,
    // heartbeat, switch and release. PHP/Node returns the signed media
    // URL dynamically. No public Node/VPS hostname is embedded here.
    // ============================================================

    public static final String STREAMIX_API_BASE_URL =
            "https://api.streamix-app.online/api/v1/";


    public static final String LOCAL_BACKEND_URL =
            "https://api.streamix-app.online/api/";

    // ============================================================
    // LEGACY DIRECT-STREAM COMPATIBILITY
    //
    // Intentionally blank. Older source files may still reference
    // getStreamBaseUrl(), so the symbol is retained to avoid compile
    // errors, but Android can no longer obtain a hard-coded Node/VPS
    // address from ApiConfig.
    // ============================================================

    @Deprecated
    public static final String STREAMIX_STREAM_BASE_URL = "";


    // ============================================================
    // TORRSERVER
    //
    // Android never communicates directly with TorrServer.
    // ============================================================

    @Deprecated
    public static final String TORRSERVER_PUBLIC_BASE_URL = "";


    // ============================================================
    // TMDB
    // ============================================================

    public static final String TMDB_BASE_URL =
            "https://api.themoviedb.org/3/";

    public static final String TMDB_IMAGE_BASE_URL =
            "https://image.tmdb.org/t/p/";

    public static final String TMDB_BEARER_TOKEN =
            "PASTE_YOUR_TMDB_BEARER_TOKEN_HERE";


    public static final String POSTER_SIZE =
            "w500";

    public static final String BACKDROP_SIZE =
            "w780";

    public static final String HERO_SIZE =
            "original";

    public static final String PROFILE_SIZE =
            "w185";


    // ============================================================
    // GOOGLE
    // ============================================================

    public static final String GOOGLE_WEB_CLIENT_ID =
            "466108210505-o7gpnhlj19q3ecqv6l8681185ei5fnqf.apps.googleusercontent.com";


    // ============================================================
    // GETTERS
    // ============================================================

    public static String getBaseUrl() {

        if (USE_LOCAL_BACKEND) {
            return LOCAL_BACKEND_URL;
        }

        return TMDB_BASE_URL;
    }


    public static String getStreamixApiBaseUrl() {
        return STREAMIX_API_BASE_URL;
    }


    /**
     * @deprecated Hardened Android playback must obtain signed playback
     * URLs from the PHP playback API. Kept only for source compatibility.
     */
    @Deprecated
    public static String getStreamBaseUrl() {
        return "";
    }


    /**
     * @deprecated Android must never connect directly to TorrServer.
     */
    @Deprecated
    public static String getTorrServerPublicBaseUrl() {
        return "";
    }


    // ============================================================
    // TMDB IMAGE HELPERS
    // ============================================================

    public static String buildPosterUrl(
            String posterPath
    ) {

        if (
                posterPath == null
                        || posterPath.trim().isEmpty()
                        || posterPath.equals("null")
        ) {
            return "";
        }


        if (
                posterPath.startsWith(
                        "http"
                )
        ) {
            return posterPath;
        }


        return TMDB_IMAGE_BASE_URL
                + POSTER_SIZE
                + posterPath;
    }


    public static String buildBackdropUrl(
            String backdropPath
    ) {

        if (
                backdropPath == null
                        || backdropPath.trim().isEmpty()
                        || backdropPath.equals("null")
        ) {
            return "";
        }


        if (
                backdropPath.startsWith(
                        "http"
                )
        ) {
            return backdropPath;
        }


        return TMDB_IMAGE_BASE_URL
                + BACKDROP_SIZE
                + backdropPath;
    }


    public static String buildHeroUrl(
            String backdropPath
    ) {

        if (
                backdropPath == null
                        || backdropPath.trim().isEmpty()
                        || backdropPath.equals("null")
        ) {
            return "";
        }


        if (
                backdropPath.startsWith(
                        "http"
                )
        ) {
            return backdropPath;
        }


        return TMDB_IMAGE_BASE_URL
                + HERO_SIZE
                + backdropPath;
    }


    public static String buildProfileUrl(
            String profilePath
    ) {

        if (
                profilePath == null
                        || profilePath.trim().isEmpty()
                        || profilePath.equals("null")
        ) {
            return "";
        }


        if (
                profilePath.startsWith(
                        "http"
                )
        ) {
            return profilePath;
        }


        return TMDB_IMAGE_BASE_URL
                + PROFILE_SIZE
                + profilePath;
    }
}
