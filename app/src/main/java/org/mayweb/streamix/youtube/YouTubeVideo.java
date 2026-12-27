package org.mayweb.streamix.youtube;

import org.mayweb.streamix.Movie;

/**
 * One YouTube video returned by the built-in YouTube add-on catalog.
 * Pure Java (no Android classes) so it can be unit tested on a PC.
 */
public final class YouTubeVideo {

    public final String videoId;
    public final String title;
    public final String channelName;
    public final String channelId;
    public final String posterUrl;

    public YouTubeVideo(
            String videoId,
            String title,
            String channelName,
            String channelId,
            String posterUrl) {

        this.videoId = videoId == null ? "" : videoId.trim();
        this.title = title == null ? "" : title.trim();
        this.channelName = channelName == null ? "" : channelName.trim();
        this.channelId = channelId == null ? "" : channelId.trim();

        String poster = posterUrl == null ? "" : posterUrl.trim();
        this.posterUrl = poster.isEmpty() ? fallbackThumbnail(this.videoId) : poster;
    }

    /** 16:9 thumbnail that exists for every YouTube video. */
    public static String fallbackThumbnail(String videoId) {
        if (videoId == null || videoId.isEmpty()) return "";
        return "https://i.ytimg.com/vi/" + videoId + "/mqdefault.jpg";
    }

    public String fallbackPosterUrl() {
        return fallbackThumbnail(videoId);
    }

    /**
     * Streamix rows are made of Movie objects. YouTube items use
     * mediaType "youtube", tmdbId 0, and carry the video id + channel.
     */
    public Movie toMovie() {
        Movie movie = new Movie(
                0,
                Movie.MEDIA_TYPE_YOUTUBE,
                title,
                channelName,
                posterUrl,
                posterUrl,
                "",
                0.0);
        movie.setYoutubeVideoId(videoId);
        movie.setYoutubeChannel(channelName);
        movie.setYoutubeChannelId(channelId);
        return movie;
    }
}
