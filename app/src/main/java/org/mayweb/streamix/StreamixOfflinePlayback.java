package org.mayweb.streamix;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import java.io.File;
import java.util.Locale;

public final class StreamixOfflinePlayback {

    private StreamixOfflinePlayback() {
    }

    public static int resolveResumeSeconds(
            Context context,
            StreamixDownloadSpec spec,
            int fallbackSeconds
    ) {
        int fallback = Math.max(0, fallbackSeconds);

        if (
                context == null
                        || spec == null
                        || spec.tmdbId <= 0
        ) {
            return fallback;
        }

        ContinueWatchingStore.Snapshot snapshot =
                ContinueWatchingStore.getSnapshot(
                        context,
                        normalizeMediaType(spec.mediaType),
                        spec.tmdbId,
                        spec.seasonNumber,
                        spec.episodeNumber
                );

        if (
                snapshot != null
                        && snapshot.exists
                        && !snapshot.completed
                        && snapshot.savedSeconds >= 5
        ) {
            return Math.max(
                    fallback,
                    snapshot.savedSeconds
            );
        }

        return fallback;
    }

    public static boolean open(
            Context context,
            StreamixDownloadSpec spec,
            int fallbackResumeSeconds
    ) {
        if (context == null || spec == null) {
            return false;
        }

        String localPath =
                safe(spec.localPath);

        if (localPath.isEmpty()) {
            Toast.makeText(
                    context,
                    "The offline file path is unavailable.",
                    Toast.LENGTH_LONG
            ).show();
            return false;
        }

        File file = new File(localPath);

        if (
                !file.isFile()
                        || !file.canRead()
                        || file.length() <= 0L
        ) {
            Toast.makeText(
                    context,
                    "This downloaded file is no longer available on the device.",
                    Toast.LENGTH_LONG
            ).show();
            return false;
        }

        Intent intent =
                new Intent(
                        context,
                        PlayerActivity.class
                );

        intent.putExtra("offline_playback", true);
        intent.putExtra("local_path", file.getAbsolutePath());
        intent.putExtra("download_id", safe(spec.downloadId));
        intent.putExtra("offline_quality", safe(spec.quality));
        intent.putExtra("selected_quality", safe(spec.quality));
        intent.putExtra("media_type", normalizeMediaType(spec.mediaType));
        intent.putExtra("tmdb_id", spec.tmdbId);
        intent.putExtra("title", displayTitle(spec));
        intent.putExtra("poster_url", safe(spec.posterUrl));
        intent.putExtra("backdrop_url", safe(spec.backdropUrl));
        intent.putExtra(
                "resume_seconds",
                resolveResumeSeconds(
                        context,
                        spec,
                        fallbackResumeSeconds
                )
        );

        if ("tv".equals(normalizeMediaType(spec.mediaType))) {
            intent.putExtra("season_number", spec.seasonNumber);
            intent.putExtra("episode_number", spec.episodeNumber);
            intent.putExtra("episode_tmdb_id", spec.episodeTmdbId);
            intent.putExtra("episode_title", safe(spec.episodeTitle));
            intent.putExtra("episode_still_url", safe(spec.stillUrl));
        }

        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }

        context.startActivity(intent);
        return true;
    }

    private static String displayTitle(
            StreamixDownloadSpec spec
    ) {
        if (spec == null) {
            return "Downloaded video";
        }

        if (
                "tv".equals(normalizeMediaType(spec.mediaType))
                        && !safe(spec.showTitle).isEmpty()
        ) {
            return safe(spec.showTitle);
        }

        if (!safe(spec.title).isEmpty()) {
            return safe(spec.title);
        }

        return "Downloaded video";
    }

    private static String normalizeMediaType(
            String value
    ) {
        String clean =
                safe(value).toLowerCase(Locale.US);

        return (
                "tv".equals(clean)
                        || "series".equals(clean)
                        || "show".equals(clean)
                        || "tvshow".equals(clean)
                        || "tv_show".equals(clean)
        ) ? "tv" : "movie";
    }

    private static String safe(
            String value
    ) {
        return value == null ? "" : value.trim();
    }
}
