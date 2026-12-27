package org.mayweb.streamix;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.os.Build;
import android.provider.BaseColumns;
import android.util.Log;

import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.settings.StreamixSettings;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Publishes Continue Watching to the Android TV home screen ("Play Next" /
 * Watch Next row), so viewers can resume without opening Streamix first.
 *
 * - Android TV only, API 26+ (framework TvContract, no extra library).
 * - Never publishes for Kids or PIN-protected profiles, or when the viewer
 *   turned the setting off; in those cases it removes what it published.
 * - Rows are updated in place, never deleted-and-recreated, so an item the
 *   viewer removed from the row with the TV launcher stays removed.
 * - Tapping a row opens WatchNextLaunchActivity, which resumes playback.
 *
 * Call syncAsync(context) whenever Streamix goes to the background.
 */
public final class StreamixWatchNext {

    private static final String TAG = "StreamixWatchNext";
    private static final int MAX_ITEMS = 8;
    private static final long PROGRESS_SYNC_INTERVAL_MS = 30_000L;
    private static long lastProgressSync = -PROGRESS_SYNC_INTERVAL_MS;

    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor();

    private StreamixWatchNext() {
    }

    /** Refresh Watch Next during playback without querying the TV provider on every tick. */
    public static synchronized void syncProgressAsync(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || !StreamixRemoteManager.isTvDevice(context)) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastProgressSync < PROGRESS_SYNC_INTERVAL_MS) return;
        lastProgressSync = now;
        syncAsync(context);
    }

    /** Safe from any thread. Waits briefly so the latest progress is saved first. */
    public static void syncAsync(final Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }

        final Context app = context.getApplicationContext();

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(1200L);
                } catch (InterruptedException ignored) {
                }
                syncNow(app);
            }
        });
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.O)
    private static void syncNow(Context context) {
        try {
            if (!StreamixRemoteManager.isTvDevice(context)) {
                return;
            }

            boolean allowed =
                    StreamixSettings.isWatchNextEnabled(context)
                            && StreamixSession.isLoggedIn(context)
                            && StreamixSession.hasSelectedProfile(context)
                            && !StreamixSession.isSelectedProfileKids(context)
                            && !StreamixSession.isSelectedProfilePinProtected(context);

            ArrayList<ContinueWatchingItem> items =
                    allowed
                            ? ContinueWatchingStore.load(context)
                            : new ArrayList<ContinueWatchingItem>();

            ContentResolver resolver = context.getContentResolver();
            Map<String, Long> existing = queryExisting(resolver);
            Set<String> wanted = new HashSet<String>();

            int published = 0;
            for (ContinueWatchingItem item : items) {
                if (item == null || item.mediaId <= 0) {
                    continue;
                }
                if (published >= MAX_ITEMS) {
                    break;
                }

                String providerId = providerId(item);
                wanted.add(providerId);

                ContentValues values = toValues(context, item, providerId);
                Long rowId = existing.get(providerId);

                if (rowId != null) {
                    resolver.update(
                            ContentUris.withAppendedId(
                                    TvContract.WatchNextPrograms.CONTENT_URI,
                                    rowId
                            ),
                            values,
                            null,
                            null
                    );
                } else {
                    resolver.insert(
                            TvContract.WatchNextPrograms.CONTENT_URI,
                            values
                    );
                }
                published++;
            }

            for (Map.Entry<String, Long> entry : existing.entrySet()) {
                if (!wanted.contains(entry.getKey())) {
                    resolver.delete(
                            ContentUris.withAppendedId(
                                    TvContract.WatchNextPrograms.CONTENT_URI,
                                    entry.getValue()
                            ),
                            null,
                            null
                    );
                }
            }

            Log.i(TAG, "Watch Next synced: " + published + " item(s), allowed=" + allowed);
        } catch (Throwable error) {
            /*
             * If this is a SecurityException, add
             * <uses-permission android:name="com.android.providers.tv.permission.WRITE_EPG_DATA"/>
             * to AndroidManifest.xml (see README_FEATURES.txt).
             */
            Log.w(TAG, "Watch Next sync failed", error);
        }
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.O)
    private static Map<String, Long> queryExisting(ContentResolver resolver) {
        Map<String, Long> result = new HashMap<String, Long>();
        Cursor cursor = null;
        try {
            cursor = resolver.query(
                    TvContract.WatchNextPrograms.CONTENT_URI,
                    new String[]{
                            BaseColumns._ID,
                            TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID
                    },
                    null,
                    null,
                    null
            );
            while (cursor != null && cursor.moveToNext()) {
                String providerId = cursor.getString(1);
                if (providerId != null) {
                    result.put(providerId, cursor.getLong(0));
                }
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return result;
    }

    private static String providerId(ContinueWatchingItem item) {
        return "cw:" + safe(item.mediaType) + ":" + item.mediaId
                + (item.isEpisode()
                ? ":s" + item.seasonNumber + "e" + item.episodeNumber
                : "");
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.O)
    private static ContentValues toValues(
            Context context,
            ContinueWatchingItem item,
            String providerId
    ) {
        boolean episode = item.isEpisode();
        ContentValues v = new ContentValues();

        v.put(
                TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
                TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
        );
        v.put(
                TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
                item.watchedAt > 0L ? item.watchedAt : System.currentTimeMillis()
        );
        v.put(
                TvContract.WatchNextPrograms.COLUMN_TYPE,
                episode
                        ? TvContract.WatchNextPrograms.TYPE_TV_EPISODE
                        : TvContract.WatchNextPrograms.TYPE_MOVIE
        );

        String title = episode && !safe(item.showTitle).isEmpty()
                ? safe(item.showTitle)
                : item.getDisplayTitle();
        v.put(TvContract.WatchNextPrograms.COLUMN_TITLE, title);

        if (episode) {
            v.put(
                    TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
                    String.valueOf(item.seasonNumber)
            );
            v.put(
                    TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
                    String.valueOf(item.episodeNumber)
            );
            v.put(
                    TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE,
                    safe(item.episodeTitle)
            );
            v.put(
                    TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION,
                    "S" + item.seasonNumber + " E" + item.episodeNumber
                            + (safe(item.episodeTitle).isEmpty()
                            ? ""
                            : " \u2022 " + safe(item.episodeTitle))
            );
        } else {
            v.put(
                    TvContract.WatchNextPrograms.COLUMN_SHORT_DESCRIPTION,
                    "Resume watching"
            );
        }

        String landscape = episode && !safe(item.stillUrl).isEmpty()
                ? safe(item.stillUrl)
                : safe(item.backdropUrl);

        if (!landscape.isEmpty()) {
            v.put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, landscape);
            v.put(
                    TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
                    TvContract.WatchNextPrograms.ASPECT_RATIO_16_9
            );
        } else if (!safe(item.posterUrl).isEmpty()) {
            v.put(TvContract.WatchNextPrograms.COLUMN_POSTER_ART_URI, safe(item.posterUrl));
            v.put(
                    TvContract.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
                    TvContract.WatchNextPrograms.ASPECT_RATIO_2_3
            );
        }

        v.put(
                TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS,
                Math.max(0, item.durationSeconds) * 1000L
        );
        v.put(
                TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
                Math.max(0, item.savedSeconds) * 1000L
        );
        v.put(TvContract.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, providerId);
        v.put(
                TvContract.WatchNextPrograms.COLUMN_INTENT_URI,
                buildLaunchIntent(context, item).toUri(Intent.URI_INTENT_SCHEME)
        );

        return v;
    }

    private static Intent buildLaunchIntent(Context context, ContinueWatchingItem item) {
        Intent intent = new Intent(context, WatchNextLaunchActivity.class);

        intent.putExtra(WatchNextLaunchActivity.EXTRA_PROFILE_ID, StreamixSession.getSelectedProfileId(context));
        intent.putExtra("media_id", item.mediaId);
        intent.putExtra("media_type", safe(item.mediaType));
        intent.putExtra("title", item.getDisplayTitle());
        intent.putExtra("poster_url", safe(item.posterUrl));
        intent.putExtra("backdrop_url", safe(item.backdropUrl));
        intent.putExtra("resume_seconds", Math.max(0, item.savedSeconds));

        if (item.isEpisode()) {
            intent.putExtra("show_title", safe(item.showTitle));
            intent.putExtra("season_number", item.seasonNumber);
            intent.putExtra("episode_number", item.episodeNumber);
            intent.putExtra("episode_tmdb_id", item.episodeTmdbId);
            intent.putExtra("episode_title", safe(item.episodeTitle));
            intent.putExtra("still_url", safe(item.stillUrl));
        }

        return intent;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
