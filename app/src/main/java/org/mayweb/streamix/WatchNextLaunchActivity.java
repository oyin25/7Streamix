package org.mayweb.streamix;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.mayweb.streamix.playback.StreamixMediaRouter;

/**
 * Entry point for the Android TV "Play Next" row (see StreamixWatchNext).
 *
 * Must be declared in AndroidManifest.xml as exported with a translucent theme
 * (see README_FEATURES.txt). It resumes playback through the same route that
 * the Home "Continue Watching" cards use, then closes itself once another
 * screen is in front.
 */
public class WatchNextLaunchActivity extends Activity {

    static final String EXTRA_PROFILE_ID = "sx_profile_id";

    private static final String TAG = "WatchNextLaunch";
    private static final long SAFETY_FINISH_MS = 60_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable safetyFinish = new Runnable() {
        @Override
        public void run() {
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean handled = false;
        try {
            handled = launch(getIntent());
        } catch (Throwable error) {
            Log.w(TAG, "Unable to resume from Watch Next", error);
        }

        if (!handled) {
            openApp();
            return;
        }

        handler.postDelayed(safetyFinish, SAFETY_FINISH_MS);
    }

    private void openApp() {
        Intent intent = new Intent(this, SplashActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
        finish();
    }

    private boolean launch(Intent intent) {
        if (intent == null) {
            return false;
        }

        int mediaId = intent.getIntExtra("media_id", 0);
        if (mediaId <= 0) {
            return false;
        }

        /*
         * Fall back to the normal app start (profile chooser, login, PIN)
         * whenever the session cannot be trusted to match the row.
         */
        if (
                !StreamixSession.isLoggedIn(this)
                        || !StreamixSession.hasSelectedProfile(this)
                        || StreamixSession.isSelectedProfilePinProtected(this)
        ) {
            return false;
        }

        int profileId = intent.getIntExtra(EXTRA_PROFILE_ID, 0);
        if (profileId != 0 && profileId != StreamixSession.getSelectedProfileId(this)) {
            return false;
        }

        String mediaType = value(intent, "media_type", "movie");
        int resumeSeconds = Math.max(0, intent.getIntExtra("resume_seconds", 0));
        int seasonNumber = intent.getIntExtra("season_number", -1);
        int episodeNumber = intent.getIntExtra("episode_number", 0);

        // The launch intent may have been published before the latest progress save.
        ContinueWatchingStore.Snapshot latest = ContinueWatchingStore.getSnapshot(
                this, mediaType, mediaId, seasonNumber, episodeNumber);
        if (latest.exists) {
            if (latest.completed) {
                StreamixWatchNext.syncAsync(this);
                return false;
            }
            resumeSeconds = Math.max(0, latest.savedSeconds);
        }

        StreamixMediaRouter.Request request = new StreamixMediaRouter.Request();
        request.tmdbId = mediaId;
        request.mediaType = mediaType;
        request.title = value(intent, "title", "");
        request.posterUrl = value(intent, "poster_url", "");
        request.backdropUrl = value(intent, "backdrop_url", "");
        request.resumeSeconds = resumeSeconds;

        if (intent.hasExtra("season_number")) {
            String showTitle = value(intent, "show_title", request.title);
            request.title = showTitle;
            request.showTitle = showTitle;
            request.seasonNumber = seasonNumber;
            request.episodeNumber = episodeNumber;
            request.episodeTmdbId = intent.getIntExtra("episode_tmdb_id", 0);
            request.episodeTitle = value(intent, "episode_title", "");
            request.stillUrl = value(intent, "still_url", "");
        }

        StreamixDownloadSpec localDownload =
                StreamixDownloadStore.findCompletedForMedia(
                        this,
                        mediaType,
                        mediaId,
                        seasonNumber,
                        episodeNumber
                );

        if (localDownload != null) {
            StreamixOfflinePlayback.open(this, localDownload, resumeSeconds);
            return true;
        }

        StreamixMediaRouter.play(this, request);
        return true;
    }

    private static String value(Intent intent, String key, String fallback) {
        String value = intent.getStringExtra(key);
        return value == null ? fallback : value;
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Another screen (the player) is now in front.
        handler.removeCallbacks(safetyFinish);
        finish();
    }
}
