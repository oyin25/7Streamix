package org.mayweb.streamix.reels;

import java.util.ArrayList;
import java.util.List;

/**
 * One full-screen reel.
 *
 * The feed only needs to provide metadata + tmdbId/mediaType.
 * ReelsActivity resolves the actual trailer URL through the same
 * Streamix trailer endpoint used by DetailsActivity.
 */
public class ReelItem {

    public String id;
    public long tmdbId;
    /** "movie" or "tv". */
    public String mediaType = "movie";
    /** Filled by your feed or by the trailer response when available. */
    public String imdbId;

    public String title;
    public String overview;
    public String posterUrl;
    public String backdropUrl;
    public String year;
    public int runtimeMinutes;
    public String ageRating;
    public float rating;
    public List<String> genres = new ArrayList<String>();
    public List<WatchOption> watchOptions = new ArrayList<WatchOption>();

    /** Optional public/deep share URL. */
    public String shareUrl;

    // Trailer cache. These are resolved by ReelsActivity through StreamixAccountApiClient.getTrailer().
    public String trailerUrl;
    public String trailerType;
    public String trailerMimeType;
    public long trailerExpiresAt;

    // User state.
    public int likeCount;
    public boolean liked;
    public boolean saved;

    public String stableKey() {
        if (id != null && !id.trim().isEmpty()) {
            return id.trim();
        }
        return (mediaType == null ? "movie" : mediaType) + ":" + tmdbId;
    }

    /** One row in the "Where to watch" sheet. */
    public static class WatchOption {
        public static final int TYPE_STREAMIX = 0;
        public static final int TYPE_CINEMA = 1;
        public static final int TYPE_STREAMING = 2;
        public static final int TYPE_RENT = 3;

        public int type;
        /** Provider/row title. Null uses the default title for the type. */
        public String provider;
        /** External provider/showtime URL. Ignored for TYPE_STREAMIX. */
        public String url;
        /** Optional square provider logo. */
        public String logoUrl;
        /** Optional small lime badge, e.g. "In app", "Free" or "New". */
        public String badge;

        public WatchOption(int type, String provider, String url) {
            this.type = type;
            this.provider = provider;
            this.url = url;
        }

        public WatchOption withLogo(String logoUrl) {
            this.logoUrl = logoUrl;
            return this;
        }

        public WatchOption withBadge(String badge) {
            this.badge = badge;
            return this;
        }
    }
}
