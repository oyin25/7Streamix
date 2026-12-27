package org.mayweb.streamix;

public class Movie {
	
	public static final String MEDIA_TYPE_YOUTUBE = "youtube";
	
	// YouTube items (tmdbId is always 0 for these)
	private String youtubeVideoId = "";
	private String youtubeChannel = "";
	private String youtubeChannelId = "";
	
	private final String title;
	private final int posterResId;
	private final String posterUrl;
	
	private int tmdbId;
	private String mediaType; // movie or tv
	private String overview;
	private String backdropUrl;
	private String releaseDate;
	private String badgeText = "";
	private String qualityText = "";
	private double rating;
	
	// Old constructor for local drawable posters
	public Movie(String title, int posterResId) {
		this.title = title;
		this.posterResId = posterResId;
		this.posterUrl = "";
		this.tmdbId = 0;
		this.mediaType = "";
		this.overview = "";
		this.backdropUrl = "";
		this.releaseDate = "";
		this.rating = 0;
	}
	
	// Old constructor for poster URL
	public Movie(String title, String posterUrl) {
		this.title = title;
		this.posterUrl = posterUrl;
		this.posterResId = 0;
		this.tmdbId = 0;
		this.mediaType = "";
		this.overview = "";
		this.backdropUrl = "";
		this.releaseDate = "";
		this.rating = 0;
	}
	
	// New constructor for TMDB
	public Movie(
	int tmdbId,
	String mediaType,
	String title,
	String overview,
	String posterUrl,
	String backdropUrl,
	String releaseDate,
	double rating
	) {
		this.tmdbId = tmdbId;
		this.mediaType = mediaType;
		this.title = title;
		this.overview = overview;
		this.posterUrl = posterUrl;
		this.backdropUrl = backdropUrl;
		this.releaseDate = releaseDate;
		this.rating = rating;
		this.posterResId = 0;
	}
	
	public String getTitle() {
		return title;
	}
	
	public int getPosterResId() {
		return posterResId;
	}
	
	public String getPosterUrl() {
		return posterUrl;
	}
	
	public int getTmdbId() {
		return tmdbId;
	}
	
	public String getMediaType() {
		return mediaType;
	}
	
	public String getOverview() {
		return overview;
	}
	
	public String getBackdropUrl() {
		return backdropUrl;
	}
	
	public String getReleaseDate() {
		return releaseDate;
	}
	
	public double getRating() {
		return rating;
	}
	
	public String getBadgeText() {
		return badgeText;
	}
	
	public void setBadgeText(String badgeText) {
		this.badgeText = badgeText;
	}
	
	public String getQualityText() {
		return qualityText;
	}
	
	public void setQualityText(String qualityText) {
		this.qualityText = qualityText;
	}
	
	public boolean isYouTube() {
		return MEDIA_TYPE_YOUTUBE.equals(mediaType)
		&& youtubeVideoId != null
		&& !youtubeVideoId.isEmpty();
	}
	
	public String getYoutubeVideoId() {
		return youtubeVideoId == null ? "" : youtubeVideoId;
	}
	
	public void setYoutubeVideoId(String youtubeVideoId) {
		this.youtubeVideoId = youtubeVideoId == null ? "" : youtubeVideoId;
	}
	
	public String getYoutubeChannel() {
		return youtubeChannel == null ? "" : youtubeChannel;
	}
	
	public void setYoutubeChannel(String youtubeChannel) {
		this.youtubeChannel = youtubeChannel == null ? "" : youtubeChannel;
	}
	
	public String getYoutubeChannelId() {
		return youtubeChannelId == null ? "" : youtubeChannelId;
	}
	
	public void setYoutubeChannelId(String youtubeChannelId) {
		this.youtubeChannelId = youtubeChannelId == null ? "" : youtubeChannelId;
	}
}
