package org.mayweb.streamix;

public class ContinueWatchingItem {

    public int mediaId;
    public String mediaType;
    public String title;
    public String posterUrl;
    public String backdropUrl;
    public int savedSeconds;
    public int durationSeconds;

    public int seasonNumber = -1;
    public int episodeNumber = 0;
    public int episodeTmdbId = 0;

    public String showTitle = "";
    public String episodeTitle = "";
    public String stillUrl = "";

    /* YouTube cards (local only, no TMDb id): see youtube/YouTubeContinueWatching */
    public String youtubeVideoId = "";
    public String youtubeChannel = "";

    public boolean isYouTube() {
        return youtubeVideoId != null && !youtubeVideoId.isEmpty();
    }

    public int progressVersion = 0;
    public boolean serverBacked = false;
    public long watchedAt = 0L;

    /*
     * Local-first synchronization metadata.
     *
     * These fields are deliberately additive. Existing callers and old
     * production SharedPreferences keys remain valid.
     */
    public boolean localDirty = false;
    public boolean localCompleted = false;
    public long localRevision = 0L;
    public int localOwnerUserId = 0;
    public int localOwnerProfileId = 0;
    public String localStorageKey = "";

    public ContinueWatchingItem(
            int mediaId,
            String mediaType,
            String title,
            String posterUrl,
            String backdropUrl,
            int savedSeconds,
            int durationSeconds
    ) {
        this.mediaId = mediaId;
        this.mediaType = safe(mediaType);
        this.title = safe(title);
        this.posterUrl = safe(posterUrl);
        this.backdropUrl = safe(backdropUrl);
        this.savedSeconds = Math.max(0, savedSeconds);
        this.durationSeconds = Math.max(0, durationSeconds);
    }

    public ContinueWatchingItem(
            int mediaId,
            String mediaType,
            String title,
            String posterUrl,
            String backdropUrl,
            int savedSeconds,
            int durationSeconds,
            int seasonNumber,
            int episodeNumber,
            int episodeTmdbId,
            String showTitle,
            String episodeTitle,
            String stillUrl,
            int progressVersion,
            boolean serverBacked,
            long watchedAt
    ) {
        this(
                mediaId,
                mediaType,
                title,
                posterUrl,
                backdropUrl,
                savedSeconds,
                durationSeconds
        );

        this.seasonNumber = seasonNumber;
        this.episodeNumber = episodeNumber;
        this.episodeTmdbId = episodeTmdbId;
        this.showTitle = safe(showTitle);
        this.episodeTitle = safe(episodeTitle);
        this.stillUrl = safe(stillUrl);
        this.progressVersion = Math.max(0, progressVersion);
        this.serverBacked = serverBacked;
        this.watchedAt = watchedAt;
    }

    public ContinueWatchingItem(
            int mediaId,
            String mediaType,
            String title,
            String posterUrl,
            String backdropUrl,
            int savedSeconds,
            int durationSeconds,
            int seasonNumber,
            int episodeNumber,
            int episodeTmdbId,
            String showTitle,
            String episodeTitle,
            String stillUrl,
            int progressVersion,
            boolean serverBacked,
            long watchedAt,
            boolean localDirty,
            boolean localCompleted,
            long localRevision,
            int localOwnerUserId,
            int localOwnerProfileId,
            String localStorageKey
    ) {
        this(
                mediaId,
                mediaType,
                title,
                posterUrl,
                backdropUrl,
                savedSeconds,
                durationSeconds,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                showTitle,
                episodeTitle,
                stillUrl,
                progressVersion,
                serverBacked,
                watchedAt
        );

        this.localDirty = localDirty;
        this.localCompleted = localCompleted;
        this.localRevision = Math.max(0L, localRevision);
        this.localOwnerUserId = Math.max(0, localOwnerUserId);
        this.localOwnerProfileId = Math.max(0, localOwnerProfileId);
        this.localStorageKey = safe(localStorageKey);
    }

    public boolean isEpisode() {
        return "tv".equalsIgnoreCase(mediaType)
                && seasonNumber >= 0
                && episodeNumber > 0;
    }

    public String getDisplayTitle() {
        if (isEpisode()) {
            String show = !showTitle.isEmpty() ? showTitle : title;
            if (!show.isEmpty()) {
                return show;
            }
            if (!episodeTitle.isEmpty()) {
                return episodeTitle;
            }
        }

        return !title.isEmpty() ? title : "Continue Watching";
    }

    public String getEpisodeLabel() {
        if (!isEpisode()) {
            return "";
        }

        StringBuilder builder = new StringBuilder();
        builder.append("S").append(seasonNumber)
                .append(" E").append(episodeNumber);

        if (!episodeTitle.isEmpty()) {
            builder.append(" • ").append(episodeTitle);
        }

        return builder.toString();
    }

    public String getBestArtworkUrl() {
        if (isEpisode() && stillUrl != null && !stillUrl.trim().isEmpty()) {
            return stillUrl.trim();
        }

        if (backdropUrl != null && !backdropUrl.trim().isEmpty()) {
            return backdropUrl.trim();
        }

        return posterUrl != null ? posterUrl.trim() : "";
    }

    /**
     * Stable media identity retained for backward compatibility with the
     * production WatchHistory keys.
     */
    public String getLocalHistoryKey() {
        if (isEpisode()) {
            return "tv_" + mediaId
                    + "_s" + seasonNumber
                    + "_e" + episodeNumber;
        }

        return ("tv".equalsIgnoreCase(mediaType) ? "tv_" : "movie_")
                + mediaId;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
