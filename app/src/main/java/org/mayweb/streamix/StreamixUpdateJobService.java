package org.mayweb.streamix;

import android.app.job.JobParameters;
import android.app.job.JobService;

public class StreamixUpdateJobService extends JobService {

    @Override
    public boolean onStartJob(final JobParameters params) {
        StreamixUpdateManager.runScheduledCheck(
                this,
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            jobFinished(params, false);
                        } catch (Throwable ignored) {
                        }
                    }
                }
        );

        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        /*
         * This is a periodic job. Android will run a later periodic instance;
         * DownloadManager transfers already started by a previous check are
         * independent of this service.
         */
        return false;
    }
}
