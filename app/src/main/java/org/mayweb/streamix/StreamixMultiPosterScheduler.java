package org.mayweb.streamix;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import android.util.Log;

/**
 * Native Android scheduler for rich Multi Poster notification rendering.
 *
 * This deliberately uses JobScheduler instead of WorkManager. Streamix already
 * uses JobScheduler for its download subsystem, and using the platform API here
 * avoids pulling WorkManager's transitive AndroidX dependency graph into
 * Sketchware just to perform one short background rendering task.
 */
public final class StreamixMultiPosterScheduler {

    private static final String TAG = "StreamixFCM";

    static final String EXTRA_NOTIFICATION_ID = "notification_id";
    static final String EXTRA_TITLE = "title";
    static final String EXTRA_BODY = "body";
    static final String EXTRA_IMAGE_URL = "image_url";
    static final String EXTRA_DEEP_LINK = "deep_link";
    static final String EXTRA_TYPE = "type";
    static final String EXTRA_STYLE = "style";
    static final String EXTRA_IMAGE_MODE = "image_mode";
    static final String EXTRA_ARTWORK_TYPE = "artwork_type";
    static final String EXTRA_MEDIA_TYPE = "media_type";
    static final String EXTRA_TMDB_ID = "tmdb_id";
    static final String EXTRA_CAMPAIGN_ID = "campaign_id";
    static final String EXTRA_MEDIA_ITEMS = "media_items";
    static final String EXTRA_POSTER_URLS = "poster_urls";

    private StreamixMultiPosterScheduler() {
    }

    public static boolean enqueue(
        Context context,
        int notificationId,
        String title,
        String body,
        String imageUrl,
        String deepLink,
        String type,
        String style,
        String imageMode,
        String artworkType,
        String mediaType,
        int tmdbId,
        String campaignId,
        String mediaItemsJson,
        String posterUrlsJson
    ) {
        if (context == null) {
            return false;
        }

        Context app = context.getApplicationContext();

        JobScheduler scheduler =
            (JobScheduler) app.getSystemService(
                Context.JOB_SCHEDULER_SERVICE
            );

        if (scheduler == null) {
            Log.w(TAG, "[MULTI_POSTER_JOB] JobScheduler unavailable.");
            return false;
        }

        PersistableBundle extras = buildExtras(
            notificationId,
            title,
            body,
            imageUrl,
            deepLink,
            type,
            style,
            imageMode,
            artworkType,
            mediaType,
            tmdbId,
            campaignId,
            mediaItemsJson,
            posterUrlsJson
        );

        int jobId = jobIdFor(notificationId);

        /*
         * Android 12+ expedited JobScheduler is the closest platform-only
         * equivalent to an expedited WorkManager request. High-priority FCM
         * gives the app a short execution allowance, so schedule immediately.
         */
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                JobInfo expedited =
                    baseBuilder(app, jobId, extras)
                    .setExpedited(true)
                    .build();

                int result = scheduler.schedule(expedited);

                if (result == JobScheduler.RESULT_SUCCESS) {
                    Log.i(
                        TAG,
                        "[MULTI_POSTER_JOB] Expedited job scheduled id="
                        + jobId
                    );
                    return true;
                }

                Log.w(
                    TAG,
                    "[MULTI_POSTER_JOB] Expedited scheduling returned failure; falling back."
                );

            } catch (Throwable error) {
                Log.w(
                    TAG,
                    "[MULTI_POSTER_JOB] Expedited scheduling rejected; falling back.",
                    error
                );
            }
        }

        try {
            JobInfo fallback =
                baseBuilder(app, jobId, extras)
                .setMinimumLatency(0L)
                .setOverrideDeadline(15000L)
                .build();

            int result = scheduler.schedule(fallback);

            boolean success =
                result == JobScheduler.RESULT_SUCCESS;

            Log.i(
                TAG,
                "[MULTI_POSTER_JOB] Standard job scheduled="
                + success
                + " id="
                + jobId
            );

            return success;

        } catch (Throwable error) {
            Log.e(
                TAG,
                "[MULTI_POSTER_JOB] Unable to schedule rich notification render.",
                error
            );
            return false;
        }
    }


    static PersistableBundle buildExtras(
        int notificationId,
        String title,
        String body,
        String imageUrl,
        String deepLink,
        String type,
        String style,
        String imageMode,
        String artworkType,
        String mediaType,
        int tmdbId,
        String campaignId,
        String mediaItemsJson,
        String posterUrlsJson
    ) {
        PersistableBundle extras = new PersistableBundle();
        extras.putInt(EXTRA_NOTIFICATION_ID, notificationId);
        extras.putString(EXTRA_TITLE, safe(title));
        extras.putString(EXTRA_BODY, safe(body));
        extras.putString(EXTRA_IMAGE_URL, safe(imageUrl));
        extras.putString(EXTRA_DEEP_LINK, safe(deepLink));
        extras.putString(EXTRA_TYPE, safe(type));
        extras.putString(EXTRA_STYLE, safe(style));
        extras.putString(EXTRA_IMAGE_MODE, safe(imageMode));
        extras.putString(EXTRA_ARTWORK_TYPE, safe(artworkType));
        extras.putString(EXTRA_MEDIA_TYPE, safe(mediaType));
        extras.putInt(EXTRA_TMDB_ID, Math.max(0, tmdbId));
        extras.putString(EXTRA_CAMPAIGN_ID, safe(campaignId));
        extras.putString(EXTRA_MEDIA_ITEMS, safe(mediaItemsJson));
        extras.putString(EXTRA_POSTER_URLS, safe(posterUrlsJson));
        return extras;
    }

    private static JobInfo.Builder baseBuilder(
        Context context,
        int jobId,
        PersistableBundle extras
    ) {
        return new JobInfo.Builder(
            jobId,
            new ComponentName(
                context,
                StreamixMultiPosterJobService.class
            )
        )
        .setExtras(extras)
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
    }

    private static int jobIdFor(int notificationId) {
        /*
         * Namespace rich-notification jobs away from the IDs Streamix uses for
         * its download JobScheduler work.
         */
        return 0x5A000000 | (notificationId & 0x00FFFFFF);
    }

    private static String safe(String value) {
        return value != null ? value : "";
    }
}
