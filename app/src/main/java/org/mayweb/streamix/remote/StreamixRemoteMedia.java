package org.mayweb.streamix.remote;

import org.json.JSONObject;

public final class StreamixRemoteMedia {

    public int tmdbId = 0;
    public String mediaType = "movie";
    public String title = "";
    public String showTitle = "";
    public String posterUrl = "";
    public String backdropUrl = "";
    public String releaseDate = "";
    public String releaseYear = "";
    public int seasonNumber = -1;
    public int episodeNumber = 0;
    public int episodeTmdbId = 0;
    public String episodeTitle = "";
    public String stillUrl = "";
    public int resumeSeconds = 0;
    public String imdbId = "";

    public boolean localDownload = false;
    public String localStreamUrl = "";
    public String localProgressUrl = "";
    public String downloadId = "";
    public String mimeType = "";
    public String fileName = "";

    public JSONObject toJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("tmdb_id", tmdbId);
            out.put("media_type", safe(mediaType));
            out.put("title", safe(title));
            out.put("show_title", safe(showTitle));
            out.put("poster_url", safe(posterUrl));
            out.put("backdrop_url", safe(backdropUrl));
            out.put("release_date", safe(releaseDate));
            out.put("release_year", safe(releaseYear));
            out.put("season_number", seasonNumber);
            out.put("episode_number", episodeNumber);
            out.put("episode_tmdb_id", episodeTmdbId);
            out.put("episode_title", safe(episodeTitle));
            out.put("still_url", safe(stillUrl));
            out.put("resume_seconds", Math.max(0, resumeSeconds));
            out.put("imdb_id", safe(imdbId));
            out.put("local_download", localDownload);
            out.put("local_stream_url", safe(localStreamUrl));
            out.put("local_progress_url", safe(localProgressUrl));
            out.put("download_id", safe(downloadId));
            out.put("mime_type", safe(mimeType));
            out.put("file_name", safe(fileName));
        } catch (Exception ignored) {
        }
        return out;
    }

    public static StreamixRemoteMedia fromJson(JSONObject object) {
        StreamixRemoteMedia media = new StreamixRemoteMedia();
        if (object == null) {
            return media;
        }
        media.tmdbId = object.optInt("tmdb_id", 0);
        media.mediaType = object.optString("media_type", "movie");
        media.title = object.optString("title", "");
        media.showTitle = object.optString("show_title", "");
        media.posterUrl = object.optString("poster_url", "");
        media.backdropUrl = object.optString("backdrop_url", "");
        media.releaseDate = object.optString("release_date", "");
        media.releaseYear = object.optString("release_year", "");
        media.seasonNumber = object.optInt("season_number", -1);
        media.episodeNumber = object.optInt("episode_number", 0);
        media.episodeTmdbId = object.optInt("episode_tmdb_id", 0);
        media.episodeTitle = object.optString("episode_title", "");
        media.stillUrl = object.optString("still_url", "");
        media.resumeSeconds = Math.max(0, object.optInt("resume_seconds", 0));
        media.imdbId = object.optString("imdb_id", "");
        media.localDownload = object.optBoolean("local_download", false);
        media.localStreamUrl = object.optString("local_stream_url", "");
        media.localProgressUrl = object.optString("local_progress_url", "");
        media.downloadId = object.optString("download_id", "");
        media.mimeType = object.optString("mime_type", "");
        media.fileName = object.optString("file_name", "");
        return media;
    }

    public boolean isLocalDownload() {
        return localDownload
                && localStreamUrl != null
                && localStreamUrl.trim().startsWith("http://");
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
