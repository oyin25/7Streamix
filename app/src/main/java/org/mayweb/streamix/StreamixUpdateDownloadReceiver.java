package org.mayweb.streamix;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class StreamixUpdateDownloadReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null
                || intent == null
                || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(
                intent.getAction()
        )) {
            return;
        }

        final long downloadId = intent.getLongExtra(
                DownloadManager.EXTRA_DOWNLOAD_ID,
                -1L
        );

        if (downloadId <= 0L) {
            return;
        }

        /*
         * Verification can hash a large APK and inspect its package metadata,
         * so it must not run on BroadcastReceiver.onReceive(). goAsync() keeps
         * the receiver process eligible to finish that asynchronous work.
         */
        final PendingResult pendingResult = goAsync();

        StreamixUpdateManager.handleDownloadComplete(
                context.getApplicationContext(),
                downloadId,
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            pendingResult.finish();
                        } catch (Throwable ignored) {
                        }
                    }
                }
        );
    }
}
