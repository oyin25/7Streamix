package org.mayweb.streamix;

import org.json.JSONObject;

import java.io.File;
import java.util.Locale;

public class OfflineDownloadItem {

    public final String id;
    public final int profileId;

    public final String mediaType;
    public final int tmdbId;

    public final int seasonNumber;
    public final int episodeNumber;
    public final int episodeTmdbId;

    public final String title;
    public final String episodeTitle;

    public final String posterUrl;
    public final String backdropUrl;
    public final String stillUrl;

    public final String quality;
    public final long fileSize;

    public final String status;
    public final String deviceId;
    public final String entitlementType;

    public final boolean availableOffline;

    public final String createdAt;
    public final String completedAt;
    public final String updatedAt;

    // ------------------------------------------------------------
    // Local transfer state.
    //
    // Server status remains authoritative for ownership/entitlement,
    // while this local state reflects what THIS device is doing now.
    // ------------------------------------------------------------

    private boolean hasLocalState = false;
    private long localDownloadedBytes = 0L;
    private long localFileSize = -1L;
    private long localDownloadSpeedBytesPerSecond = 0L;

    private String localStatus = "";
    private String localLastError = "";
    private String localPath = "";

    private boolean localFileExists = false;

    public OfflineDownloadItem(JSONObject object) {
        if (object == null) {
            object = new JSONObject();
        }

        id = object.optString("id", "");
        profileId = object.optInt("profile_id", 0);

        mediaType = object.optString(
                "media_type",
                "movie"
        );

        tmdbId = object.optInt(
                "tmdb_id",
                0
        );

        seasonNumber = object.optInt(
                "season_number",
                0
        );

        episodeNumber = object.optInt(
                "episode_number",
                0
        );

        episodeTmdbId = object.optInt(
                "episode_tmdb_id",
                0
        );

        title = object.optString(
                "title",
                ""
        );

        episodeTitle = object.optString(
                "episode_title",
                ""
        );

        posterUrl = object.optString(
                "poster_url",
                ""
        );

        backdropUrl = object.optString(
                "backdrop_url",
                ""
        );

        stillUrl = object.optString(
                "still_url",
                object.optString(
                        "episode_still_url",
                        ""
                )
        );

        quality = object.optString(
                "quality",
                ""
        );

        fileSize =
                object.isNull("file_size")
                        ? -1L
                        : object.optLong(
                        "file_size",
                        -1L
                );

        status = object.optString(
                "status",
                ""
        );

        deviceId = object.optString(
                "device_id",
                ""
        );

        entitlementType = object.optString(
                "entitlement_type",
                ""
        );

        availableOffline =
                object.optBoolean(
                        "available_offline",
                        false
                );

        createdAt = object.optString(
                "created_at",
                ""
        );

        completedAt = object.optString(
                "completed_at",
                object.optString(
                        "downloaded_at",
                        ""
                )
        );

        updatedAt = object.optString(
                "updated_at",
                ""
        );
    }

    /**
     * Builds the same adapter model directly from the local transfer store.
     * This is used when GET /downloads cannot be reached (airplane mode, DNS
     * failure, server outage, or an expired online session).
     */
    public static OfflineDownloadItem fromLocalSpec(
            StreamixDownloadSpec spec
    ) {
        if (
                spec == null
                        || spec.downloadId == null
                        || spec.downloadId.trim().isEmpty()
        ) {
            return null;
        }

        try {
            JSONObject object =
                    new JSONObject();

            object.put("id", spec.downloadId);
            object.put("profile_id", spec.profileId);
            object.put("media_type", spec.mediaType);
            object.put("tmdb_id", spec.tmdbId);
            object.put("season_number", spec.seasonNumber);
            object.put("episode_number", spec.episodeNumber);
            object.put("episode_tmdb_id", spec.episodeTmdbId);

            String displayTitle =
                    spec.title != null
                            ? spec.title.trim()
                            : "";

            if (
                    "tv".equalsIgnoreCase(spec.mediaType)
                            && spec.showTitle != null
                            && !spec.showTitle.trim().isEmpty()
            ) {
                displayTitle = spec.showTitle.trim();
            }

            object.put("title", displayTitle);
            object.put("episode_title", spec.episodeTitle);
            object.put("poster_url", spec.posterUrl);
            object.put("backdrop_url", spec.backdropUrl);
            object.put("still_url", spec.stillUrl);
            object.put("quality", spec.quality);

            if (spec.fileSize >= 0L) {
                object.put("file_size", spec.fileSize);
            }

            object.put("status", spec.status);
            object.put("device_id", spec.deviceId);
            object.put(
                    "available_offline",
                    StreamixDownloadStore.hasUsableLocalFile(spec)
            );

            OfflineDownloadItem item =
                    new OfflineDownloadItem(object);

            item.applyLocalSpec(spec);
            return item;

        } catch (Throwable ignored) {
            return null;
        }
    }


    public void applyLocalSpec(
            StreamixDownloadSpec spec
    ) {
        hasLocalState = false;
        localDownloadedBytes = 0L;
        localFileSize = -1L;
        localDownloadSpeedBytesPerSecond = 0L;
        localStatus = "";
        localLastError = "";
        localPath = "";
        localFileExists = false;

        if (
                spec == null
                        || spec.downloadId == null
                        || id == null
                        || !id.equals(
                        spec.downloadId
                )
        ) {
            return;
        }

        if (
                profileId > 0
                        && spec.profileId > 0
                        && profileId
                        != spec.profileId
        ) {
            return;
        }

        if (
                deviceId != null
                        && !deviceId.trim().isEmpty()
                        && spec.deviceId != null
                        && !spec.deviceId.trim().isEmpty()
                        && !deviceId.equals(
                        spec.deviceId
                )
        ) {
            return;
        }

        hasLocalState = true;

        localDownloadedBytes =
                Math.max(
                        0L,
                        spec.downloadedBytes
                );

        localFileSize =
                spec.fileSize;

        localDownloadSpeedBytesPerSecond =
                Math.max(
                        0L,
                        spec.downloadSpeedBytesPerSecond
                );

        localStatus =
                spec.status != null
                        ? spec.status.trim()
                        : "";

        localLastError =
                spec.lastError != null
                        ? spec.lastError.trim()
                        : "";

        localPath =
                spec.localPath != null
                        ? spec.localPath.trim()
                        : "";

        if (!localPath.isEmpty()) {
            try {
                localFileExists =
                        new File(
                                localPath
                        ).isFile();
            } catch (Exception ignored) {
                localFileExists = false;
            }
        }
    }

    public boolean hasLocalState() {
        return hasLocalState;
    }

    public String getEffectiveStatus() {
        if (
                hasLocalState
                        && localStatus != null
                        && !localStatus.trim().isEmpty()
        ) {
            return localStatus.trim();
        }

        return status != null
                ? status.trim()
                : "";
    }

    public String getLocalLastError() {
        return localLastError != null
                ? localLastError
                : "";
    }

    public String getLocalPath() {
        return localPath != null
                ? localPath
                : "";
    }

    public long getDownloadedBytes() {
        if (hasLocalState) {
            return Math.max(
                    0L,
                    localDownloadedBytes
            );
        }

        if (
                availableOffline
                        && fileSize > 0
        ) {
            return fileSize;
        }

        return 0L;
    }

    public long getProgressTotalBytes() {
        if (fileSize > 0) {
            return fileSize;
        }

        if (
                hasLocalState
                        && localFileSize > 0
        ) {
            return localFileSize;
        }

        return -1L;
    }

    public int getProgressPercent() {
        long total =
                getProgressTotalBytes();

        if (total <= 0) {
            return 0;
        }

        return (int) Math.min(
                100L,
                (
                        getDownloadedBytes()
                                * 100L
                )
                        / total
        );
    }

    public long getDownloadSpeedBytesPerSecond() {
        return hasLocalState
                ? Math.max(0L, localDownloadSpeedBytesPerSecond)
                : 0L;
    }

    public String getProgressText() {
        long downloaded =
                getDownloadedBytes();

        long total =
                getProgressTotalBytes();

        long speed =
                getDownloadSpeedBytesPerSecond();

        String speedSuffix =
                speed > 0L
                        && isActiveTransfer()
                        ? "  •  " + formatRate(speed)
                        : "";

        if (total > 0) {
            return getProgressPercent()
                    + "%  •  "
                    + formatBytes(downloaded)
                    + " / "
                    + formatBytes(total)
                    + speedSuffix;
        }

        if (downloaded > 0) {
            return formatBytes(downloaded)
                    + " downloaded"
                    + speedSuffix;
        }

        if (speed > 0L) {
            return formatRate(speed);
        }

        return "Preparing transfer…";
    }

    public boolean isReadyOffline() {
        if (hasLocalState) {
            return "completed".equalsIgnoreCase(
                    getEffectiveStatus()
            )
                    && localFileExists;
        }

        return availableOffline;
    }

    public boolean isPaused() {
        return "paused".equalsIgnoreCase(
                getEffectiveStatus()
        );
    }

    public boolean isRetrying() {
        return "retrying".equalsIgnoreCase(
                getEffectiveStatus()
        );
    }

    public boolean isFailed() {
        return "failed".equalsIgnoreCase(
                getEffectiveStatus()
        );
    }

    public boolean isDeleted() {
        return "deleted".equalsIgnoreCase(
                getEffectiveStatus()
        );
    }

    public boolean isActiveTransfer() {
        String clean =
                getEffectiveStatus()
                        .toLowerCase(
                                Locale.US
                        );

        return "prepared".equals(clean)
                || "started".equals(clean)
                || "downloading".equals(clean);
    }

    public boolean shouldShowProgress() {
        return isActiveTransfer()
                || isPaused()
                || isRetrying()
                || (
                isFailed()
                        && getDownloadedBytes() > 0
        );
    }

    public boolean isEpisode() {
        return "tv".equalsIgnoreCase(
                mediaType
        )
                && episodeNumber > 0;
    }

    public String getPrimaryTitle() {
        String clean =
                title != null
                        ? title.trim()
                        : "";

        if (!clean.isEmpty()) {
            return clean;
        }

        return isEpisode()
                ? "TV Episode"
                : "Movie";
    }

    public String getEpisodeLine() {
        if (!isEpisode()) {
            return "";
        }

        StringBuilder builder =
                new StringBuilder();

        if (seasonNumber >= 0) {
            builder.append("S")
                    .append(seasonNumber);
        }

        if (episodeNumber > 0) {
            if (builder.length() > 0) {
                builder.append(" ");
            }

            builder.append("E")
                    .append(episodeNumber);
        }

        String episode =
                episodeTitle != null
                        ? episodeTitle.trim()
                        : "";

        if (!episode.isEmpty()) {
            if (builder.length() > 0) {
                builder.append(" • ");
            }

            builder.append(episode);
        }

        return builder.toString();
    }

    public String getQualityLabel() {
        String clean =
                quality != null
                        ? quality.trim()
                        : "";

        if (clean.isEmpty()) {
            return "Video";
        }

        return clean.toLowerCase(
                Locale.US
        ).endsWith("p")
                ? clean
                : clean + "p";
    }

    public String getSizeText() {
        if (fileSize < 0) {
            return "Size unknown";
        }

        return formatBytes(
                fileSize
        );
    }

    public String getArtworkUrl() {
        if (
                isEpisode()
                        && stillUrl != null
                        && !stillUrl.trim().isEmpty()
        ) {
            return stillUrl.trim();
        }

        if (
                backdropUrl != null
                        && !backdropUrl.trim().isEmpty()
        ) {
            return backdropUrl.trim();
        }

        if (
                posterUrl != null
                        && !posterUrl.trim().isEmpty()
        ) {
            return posterUrl.trim();
        }

        return "";
    }

    public static String formatRate(
            long bytesPerSecond
    ) {
        return formatBytes(
                Math.max(0L, bytesPerSecond)
        ) + "/s";
    }

    public static String formatBytes(
            long bytes
    ) {
        if (bytes < 0) {
            return "Unknown";
        }

        double value =
                bytes;

        String[] units =
                {
                        "B",
                        "KB",
                        "MB",
                        "GB",
                        "TB"
                };

        int unit = 0;

        while (
                value >= 1024d
                        && unit < units.length - 1
        ) {
            value /= 1024d;
            unit++;
        }

        if (unit == 0) {
            return ((long) value)
                    + " "
                    + units[unit];
        }

        return String.format(
                Locale.US,
                "%.1f %s",
                value,
                units[unit]
        );
    }
}
