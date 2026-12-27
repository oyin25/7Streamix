package org.mayweb.streamix;

import org.json.JSONObject;

public class StreamixDownloadSpec {

    public static final String SOURCE_STRATEGY_LEGACY_BACKEND = "legacy_backend";
    public static final String SOURCE_STRATEGY_LOCAL_ADDON = "local_addon";
    public static final String SOURCE_STRATEGY_LOCAL_COPY = "local_copy";
    public static final String SOURCE_STRATEGY_PEER_TRANSFER = "peer_transfer";
    public static final String SOURCE_STRATEGY_YOUTUBE = "youtube";

    public String downloadId = "";

    public int userId = 0;
    public int profileId = 0;

    public String deviceId = "";
    public String deviceName = "";

    // Backend control-plane identity. These keep entitlement/payment/status
    // authoritative on Streamix without making the backend the media source.
    public String scanId = "";
    public String optionId = "";

    // Local add-on playback identity.
    public String imdbId = "";
    public String videoId = "";
    public String sourceMediaType = "";

    public String mediaType = "movie";
    public int tmdbId = 0;

    public int seasonNumber = 0;
    public int episodeNumber = 0;
    public int episodeTmdbId = 0;

    public String title = "";
    public String showTitle = "";
    public String episodeTitle = "";

    public String posterUrl = "";
    public String backdropUrl = "";
    public String stillUrl = "";

    public String quality = "";
    public long fileSize = -1L;

    public String mimeType = "";
    public String container = "";
    public String sha256 = "";

    /**
     * Ephemeral resolved media URL. For SOURCE_STRATEGY_LOCAL_ADDON this is
     * produced on-device from the installed add-on + active streaming engine.
     * It is intentionally safe to clear and regenerate.
     */
    public String downloadUrl = "";
    public String expiresAt = "";

    public String sourceStrategy = SOURCE_STRATEGY_LEGACY_BACKEND;
    public String sourceTransportJson = "";
    public String sourceStableKey = "";
    public String resolvedSourceMode = "";
    public String resolvedEngine = "";

    public String fileName = "";
    public String localPath = "";

    public long downloadedBytes = 0L;

    // Live transfer telemetry. downloadSpeedBytesPerSecond is persisted so the
    // Downloads screen can render the latest measured speed even though the
    // transfer worker runs outside the Fragment/Activity lifecycle.
    public long downloadSpeedBytesPerSecond = 0L;
    public long speedUpdatedAtMs = 0L;

    public String status = "prepared";
    public String lastError = "";

    public long updatedAtMs = 0L;

    public JSONObject toJson() throws Exception {
        JSONObject object = new JSONObject();

        object.put("download_id", downloadId);
        object.put("user_id", userId);
        object.put("profile_id", profileId);

        object.put("device_id", deviceId);
        object.put("device_name", deviceName);

        object.put("scan_id", scanId);
        object.put("option_id", optionId);

        object.put("imdb_id", imdbId);
        object.put("video_id", videoId);
        object.put("source_media_type", sourceMediaType);

        object.put("media_type", mediaType);
        object.put("tmdb_id", tmdbId);

        object.put("season_number", seasonNumber);
        object.put("episode_number", episodeNumber);
        object.put("episode_tmdb_id", episodeTmdbId);

        object.put("title", title);
        object.put("show_title", showTitle);
        object.put("episode_title", episodeTitle);

        object.put("poster_url", posterUrl);
        object.put("backdrop_url", backdropUrl);
        object.put("still_url", stillUrl);

        object.put("quality", quality);
        object.put("file_size", fileSize);

        object.put("mime_type", mimeType);
        object.put("container", container);
        object.put("sha256", sha256);

        object.put("download_url", downloadUrl);
        object.put("expires_at", expiresAt);

        object.put("source_strategy", sourceStrategy);
        object.put("source_transport_json", sourceTransportJson);
        object.put("source_stable_key", sourceStableKey);
        object.put("resolved_source_mode", resolvedSourceMode);
        object.put("resolved_engine", resolvedEngine);

        object.put("file_name", fileName);
        object.put("local_path", localPath);

        object.put("downloaded_bytes", downloadedBytes);
        object.put("download_speed_bps", downloadSpeedBytesPerSecond);
        object.put("speed_updated_at_ms", speedUpdatedAtMs);
        object.put("status", status);
        object.put("last_error", lastError);

        object.put("updated_at_ms", updatedAtMs);

        return object;
    }

    public static StreamixDownloadSpec fromJson(JSONObject object) {
        StreamixDownloadSpec spec = new StreamixDownloadSpec();

        if (object == null) {
            return spec;
        }

        spec.downloadId = object.optString("download_id", "");
        spec.userId = object.optInt("user_id", 0);
        spec.profileId = object.optInt("profile_id", 0);

        spec.deviceId = object.optString("device_id", "");
        spec.deviceName = object.optString("device_name", "");

        spec.scanId = object.optString("scan_id", "");
        spec.optionId = object.optString("option_id", "");

        spec.imdbId = object.optString("imdb_id", "");
        spec.videoId = object.optString("video_id", "");
        spec.sourceMediaType = object.optString("source_media_type", "");

        spec.mediaType = object.optString("media_type", "movie");
        spec.tmdbId = object.optInt("tmdb_id", 0);

        spec.seasonNumber = object.optInt("season_number", 0);
        spec.episodeNumber = object.optInt("episode_number", 0);
        spec.episodeTmdbId = object.optInt("episode_tmdb_id", 0);

        spec.title = object.optString("title", "");
        spec.showTitle = object.optString("show_title", "");
        spec.episodeTitle = object.optString("episode_title", "");

        spec.posterUrl = object.optString("poster_url", "");
        spec.backdropUrl = object.optString("backdrop_url", "");
        spec.stillUrl = object.optString("still_url", "");

        spec.quality = object.optString("quality", "");
        spec.fileSize = object.optLong("file_size", -1L);

        spec.mimeType = object.optString("mime_type", "");
        spec.container = object.optString("container", "");
        spec.sha256 = object.optString("sha256", "");

        spec.downloadUrl = object.optString("download_url", "");
        spec.expiresAt = object.optString("expires_at", "");

        spec.sourceStrategy = object.optString(
                "source_strategy",
                SOURCE_STRATEGY_LEGACY_BACKEND
        );
        spec.sourceTransportJson = object.optString("source_transport_json", "");
        spec.sourceStableKey = object.optString("source_stable_key", "");
        spec.resolvedSourceMode = object.optString("resolved_source_mode", "");
        spec.resolvedEngine = object.optString("resolved_engine", "");

        spec.fileName = object.optString("file_name", "");
        spec.localPath = object.optString("local_path", "");

        spec.downloadedBytes = object.optLong("downloaded_bytes", 0L);
        spec.downloadSpeedBytesPerSecond = object.optLong("download_speed_bps", 0L);
        spec.speedUpdatedAtMs = object.optLong("speed_updated_at_ms", 0L);
        spec.status = object.optString("status", "prepared");
        spec.lastError = object.optString("last_error", "");

        spec.updatedAtMs = object.optLong("updated_at_ms", 0L);

        return spec;
    }
}
