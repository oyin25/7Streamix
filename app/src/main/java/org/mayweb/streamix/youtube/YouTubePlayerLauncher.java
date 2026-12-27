package org.mayweb.streamix.youtube;

import android.content.Context;
import android.content.Intent;

import org.mayweb.streamix.Movie;
import org.mayweb.streamix.PlayerActivity;

/** Opens PlayerActivity in YouTube mode. */
public final class YouTubePlayerLauncher {

    public static final String EXTRA_VIDEO_ID = "youtube_video_id";
    public static final String EXTRA_CHANNEL = "youtube_channel";

    private YouTubePlayerLauncher() {
    }

    public static void play(Context context, Movie movie) {
        if (context == null || movie == null || !movie.isYouTube()) return;
        play(context, movie.getYoutubeVideoId(), movie.getTitle(), movie.getYoutubeChannel(), movie.getPosterUrl());
    }

    public static void play(Context context, String videoId, String title, String channel, String posterUrl) {
        if (context == null || videoId == null || videoId.trim().isEmpty()) return;

        Intent intent = new Intent(context, PlayerActivity.class);
        intent.putExtra(EXTRA_VIDEO_ID, YouTubeParser.stripPrefix(videoId));
        intent.putExtra(EXTRA_CHANNEL, channel == null ? "" : channel);
        intent.putExtra("title", title == null ? "" : title);
        intent.putExtra("poster_url", posterUrl == null ? "" : posterUrl);
        intent.putExtra("backdrop_url", posterUrl == null ? "" : posterUrl);
        intent.putExtra("media_type", Movie.MEDIA_TYPE_YOUTUBE);
        if (!(context instanceof android.app.Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }
}
