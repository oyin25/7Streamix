package org.mayweb.streamix;

import java.util.ArrayList;

public class MediaDetails {
    
    public int id;
    public String mediaType;
    public String imdbId = "";
    public String title;
    public String overview;
    public String posterUrl;
    public String backdropUrl;
    public String releaseDate;
    public String genresText;
    public String runtimeText;
    public double rating;

    // ============================================================
    // EXTERNAL RATINGS / COUNTRY METADATA
    // ============================================================

    public double imdbRating = 0.0;
    public long imdbVotes = 0L;

    public ArrayList<String> originCountries =
        new ArrayList<>();

    public ArrayList<ProductionCountry> productionCountries =
        new ArrayList<>();
    
    
    // ============================================================
    // ORIGIN / CERTIFICATION / VERIFIED QUALITY
    // ============================================================
    
    /*
     * Original network or production company.
     *
     * Examples:
     * HBO
     * Netflix
     * Apple TV+
     * 20th Century Fox
     */
    public String originProviderName = "";
    
    
    /*
     * Transparent provider/network/studio logo.
     */
    public String originProviderLogoUrl = "";
    
    
    /*
     * Examples:
     *
     * TV-MA
     * TV-14
     * PG-13
     * R
     */
    public String certification = "";
    
    
    /*
     * Verified stream quality badge.
     *
     * Examples:
     *
     * ""   = unknown / below badge threshold
     * HD   = verified 1080p
     * 4K   = verified 2160p
     */
    public String qualityText = "";
    
    
    /*
     * Highest verified resolution.
     *
     * Examples:
     *
     * 0    = unknown
     * 1080 = Full HD
     * 2160 = 4K
     */
    public int maxVerifiedQuality = 0;
    
    
    // ============================================================
    // TRAILER
    // ============================================================
    
    public String trailerName = "";
    public String trailerSite = "";
    public String trailerKey = "";
    public String trailerUrl = "";
    
    
    // ============================================================
    // CAST / RECOMMENDATIONS / TRAILERS
    // ============================================================
    
    public ArrayList<CastMember> cast =
        new ArrayList<>();
    
    public ArrayList<Movie> recommendations =
        new ArrayList<>();
    
    public ArrayList<TrailerVideo> trailers =
        new ArrayList<>();
    
    
    // ============================================================
    // TV SERIES DATA
    // ============================================================
    
    public int numberOfSeasons = 0;
    public int numberOfEpisodes = 0;
    
    public String showStatus = "";
    
    public boolean inProduction = false;
    
    public String lastAirDate = "";
    
    public Episode nextEpisodeToAir = null;
    public Episode lastEpisodeToAir = null;
    
    public ArrayList<Season> seasons =
        new ArrayList<>();
}