package org.mayweb.streamix;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.PersistableBundle;
import android.util.Log;

/**
 * Executes the network/image work for a rich Multi Poster notification.
 */
public class StreamixMultiPosterJobService extends JobService {

    private static final String TAG = "StreamixFCM";

    @Override
    public boolean onStartJob(final JobParameters params) {
        if (params == null) {
            return false;
        }

        final PersistableBundle extras = params.getExtras();

        new Thread(
            new Runnable() {
                @Override
                public void run() {
                    StreamixMultiPosterNotificationRenderer.RenderResult result =
                        new StreamixMultiPosterNotificationRenderer.RenderResult(
                            false,
                            0,
                            0
                        );

                    try {
                        result =
                            StreamixMultiPosterNotificationRenderer.renderDetailed(
                                getApplicationContext(),
                                extras,
                                true
                            );

                        /*
                         * One quiet second pass is useful on cellular/Wi-Fi where
                         * nine tiles finished and one request briefly timed out.
                         * The first pass has already cached every successful tile,
                         * so this pass normally downloads only the missing image.
                         */
                        if (!result.isComplete()) {
                            try {
                                Thread.sleep(1200L);
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }

                            if (!Thread.currentThread().isInterrupted()) {
                                result =
                                    StreamixMultiPosterNotificationRenderer.renderDetailed(
                                        getApplicationContext(),
                                        extras,
                                        true
                                    );
                            }
                        }

                    } catch (Throwable error) {
                        Log.e(
                            TAG,
                            "[MULTI_POSTER_JOB] Rich render crashed.",
                            error
                        );
                    }

                    Log.i(
                        TAG,
                        "[MULTI_POSTER_JOB] Finished posted="
                        + result.posted
                        + " loaded="
                        + result.loadedCount
                        + "/"
                        + result.requestedCount
                    );

                    try {
                        jobFinished(params, false);
                    } catch (Throwable ignored) {
                    }
                }
            },
            "StreamixMultiPoster"
        ).start();

        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        /*
         * Ask JobScheduler to retry if Android stops the job before completion.
         * The existing quick fallback notification remains visible meanwhile.
         */
        Log.w(TAG, "[MULTI_POSTER_JOB] Job stopped; retry requested.");
        return true;
    }
}
