package org.mayweb.streamix;

import android.app.NotificationManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import android.os.Build;
import android.os.PersistableBundle;

public final class StreamixDownloadScheduler {

    private static final String EXTRA_DOWNLOAD_ID =
            "download_id";

    /*
     * Some OEM Android builds accept a user-initiated JobScheduler job but
     * delay its actual start. While that happens the persisted record remains
     * PREPARED and the UI appears stuck at 0%.
     *
     * Give UIDT a short chance to start, then transparently move the same
     * download to the already-declared foreground dataSync service.
     */
    private static final long UIDT_START_WATCHDOG_MS = 5000L;

    private StreamixDownloadScheduler() {
    }

    public static boolean enqueue(
            Context context,
            StreamixDownloadSpec spec
    ) {
        if (
                context == null
                        || spec == null
                        || spec.downloadId == null
                        || spec.downloadId.trim().isEmpty()
        ) {
            return false;
        }

        StreamixDownloadStore.save(
                context,
                spec
        );

        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            return scheduleUserInitiatedJob(
                    context,
                    spec
            );
        }

        return startForegroundFallback(
                context,
                spec.downloadId
        );
    }

    public static boolean pause(
            Context context,
            String downloadId
    ) {
        if (context == null
                || downloadId == null
                || downloadId.trim().isEmpty()) {
            return false;
        }

        return pause(
                context,
                StreamixDownloadStore.get(context, downloadId)
        );
    }


    /**
     * UUID-safe control path. The caller may already have resolved a card's old
     * UUID to the current local StreamixDownloadSpec by media identity.
     */
    public static boolean pause(
            Context context,
            StreamixDownloadSpec spec
    ) {
        if (context == null
                || spec == null
                || spec.downloadId == null
                || spec.downloadId.trim().isEmpty()) {
            return false;
        }

        String downloadId = spec.downloadId.trim();
        String current = spec.status != null ? spec.status.trim() : "";

        if ("completed".equalsIgnoreCase(current)
                || "deleted".equalsIgnoreCase(current)) {
            return false;
        }

        spec.status = "paused";
        spec.lastError = "";
        spec.downloadSpeedBytesPerSecond = 0L;
        spec.speedUpdatedAtMs = System.currentTimeMillis();

        StreamixDownloadStore.save(context, spec);

        stopSystemTransfer(context, downloadId);
        cancelNotification(context, downloadId);

        return true;
    }


    public static boolean resume(
            Context context,
            String downloadId
    ) {
        if (context == null
                || downloadId == null
                || downloadId.trim().isEmpty()) {
            return false;
        }

        return resume(
                context,
                StreamixDownloadStore.get(context, downloadId)
        );
    }


    /**
     * UUID-safe resume path using the already-resolved local transfer record.
     */
    public static boolean resume(
            Context context,
            StreamixDownloadSpec spec
    ) {
        if (context == null
                || spec == null
                || spec.downloadId == null
                || spec.downloadId.trim().isEmpty()) {
            return false;
        }

        String current = spec.status != null ? spec.status.trim() : "";

        if ("completed".equalsIgnoreCase(current)
                || "deleted".equalsIgnoreCase(current)
                || "failed".equalsIgnoreCase(current)) {
            return false;
        }

        // Force a fresh media URL while preserving the source recipe and .part
        // bytes. The transfer engine will resolve the source again on enqueue.
        spec.status = "prepared";
        spec.lastError = "";
        spec.downloadUrl = "";
        spec.downloadSpeedBytesPerSecond = 0L;
        spec.speedUpdatedAtMs = System.currentTimeMillis();

        StreamixDownloadStore.save(context, spec);

        return enqueue(context, spec);
    }


    public static boolean cancelDownload(
            final Context context,
            final String downloadId
    ) {
        if (context == null
                || downloadId == null
                || downloadId.trim().isEmpty()) {
            return false;
        }

        return cancelDownload(
                context,
                StreamixDownloadStore.get(context, downloadId)
        );
    }


    /**
     * Delete/cancel using the resolved local spec rather than doing a second
     * lookup by a potentially stale Downloads-card UUID.
     *
     * Local file removal is authoritative for "Delete from this device". The
     * backend status update remains best-effort and cannot block local deletion.
     */
    public static boolean cancelDownload(
            final Context context,
            final StreamixDownloadSpec spec
    ) {
        if (context == null
                || spec == null
                || spec.downloadId == null
                || spec.downloadId.trim().isEmpty()) {
            return false;
        }

        final Context app = context.getApplicationContext();
        final String downloadId = spec.downloadId.trim();

        spec.status = "deleted";
        spec.lastError = "";
        spec.downloadUrl = "";
        spec.downloadSpeedBytesPerSecond = 0L;
        spec.speedUpdatedAtMs = System.currentTimeMillis();

        StreamixDownloadStore.save(app, spec);

        // Stop whatever Android worker currently owns the authoritative UUID.
        stopSystemTransfer(app, downloadId);

        // Delete the actual final/.part file from this device. This runs before
        // any network operation and therefore works offline.
        boolean localDeleted = StreamixDownloadStore.deleteLocalFiles(app, spec);

        cancelNotification(app, downloadId);

        // Backend sync is deliberately best effort. A network/API failure must
        // never resurrect the physical file or make local delete return false.
        new Thread(
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            StreamixDownloadBackgroundApi api =
                                    new StreamixDownloadBackgroundApi(app);

                            api.updateStatus(
                                    spec.downloadId,
                                    spec.profileId,
                                    spec.deviceId,
                                    "deleted"
                            );

                        } catch (Exception ignored) {
                        }
                    }
                },
                "StreamixDeleteSync"
        ).start();

        return localDeleted;
    }

    private static boolean scheduleUserInitiatedJob(
            Context context,
            StreamixDownloadSpec spec
    ) {

        try {
            JobScheduler scheduler =
                    (JobScheduler)
                            context.getSystemService(
                                    Context.JOB_SCHEDULER_SERVICE
                            );

            if (scheduler == null) {
                return startForegroundFallback(
                        context,
                        spec.downloadId
                );
            }

            PersistableBundle extras =
                    new PersistableBundle();

            extras.putString(
                    EXTRA_DOWNLOAD_ID,
                    spec.downloadId
            );

            JobInfo.Builder builder =
                    new JobInfo.Builder(
                            jobIdFor(
                                    spec.downloadId
                            ),
                            new ComponentName(
                                    context,
                                    StreamixDownloadJobService.class
                            )
                    )
                            .setExtras(
                                    extras
                            )
                            .setUserInitiated(
                                    true
                            )
                            .setRequiredNetworkType(
                                    JobInfo.NETWORK_TYPE_ANY
                            )
                            /*
                             * Android's default retry policy starts at 30 seconds
                             * and is exponential. Streamix already performs its own
                             * short reconnects, so the system-level fallback should
                             * be predictable and relatively quick.
                             */
                            .setBackoffCriteria(
                                    10000L,
                                    JobInfo.BACKOFF_POLICY_LINEAR
                            );

            long remaining =
                    spec.fileSize > 0
                            ? Math.max(
                            0L,
                            spec.fileSize
                                    - spec.downloadedBytes
                    )
                            : -1L;

            if (remaining > 0) {
                builder.setEstimatedNetworkBytes(
                        remaining,
                        0L
                );
            }

            int result =
                    scheduler.schedule(
                            builder.build()
                    );

            if (result != JobScheduler.RESULT_SUCCESS) {
                /*
                 * schedule() is allowed to fail by returning RESULT_FAILURE
                 * without throwing. The old code returned false here and left
                 * a PREPARED record at 0%. Fall back immediately instead.
                 */
                return startForegroundFallback(
                        context,
                        spec.downloadId
                );
            }

            startUidtStartWatchdog(
                    context,
                    spec.downloadId
            );

            return true;

        } catch (Exception e) {
            /*
             * If a device/vendor rejects UIDT scheduling, fall back
             * to the foreground transfer service rather than losing
             * the user's prepared download.
             */
            return startForegroundFallback(
                    context,
                    spec.downloadId
            );
        }
    }

    private static void startUidtStartWatchdog(
            Context context,
            String downloadId
    ) {
        if (
                context == null
                        || downloadId == null
                        || downloadId.trim().isEmpty()
        ) {
            return;
        }

        final Context app =
                context.getApplicationContext();

        final String id =
                downloadId.trim();

        new Thread(
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            Thread.sleep(
                                    UIDT_START_WATCHDOG_MS
                            );
                        } catch (InterruptedException ignored) {
                            Thread.currentThread().interrupt();
                            return;
                        }

                        StreamixDownloadSpec latest =
                                StreamixDownloadStore.get(
                                        app,
                                        id
                                );

                        if (latest == null) {
                            return;
                        }

                        String status =
                                latest.status != null
                                        ? latest.status.trim()
                                        : "";

                        /*
                         * The engine changes PREPARED -> DOWNLOADING almost
                         * immediately after a worker actually starts. Therefore
                         * a record that is still PREPARED after the grace period
                         * means the accepted UIDT job never began executing.
                         *
                         * Do not switch workers for paused/deleted/completed/
                         * failed/retrying records, and do not disturb a job that
                         * has already entered the engine.
                         */
                        if (!"prepared".equalsIgnoreCase(status)) {
                            return;
                        }

                        cancelUidtJob(
                                app,
                                id
                        );

                        startForegroundFallback(
                                app,
                                id
                        );
                    }
                },
                "StreamixUIDTWatchdog"
        ).start();
    }

    private static void cancelUidtJob(
            Context context,
            String downloadId
    ) {
        try {
            JobScheduler scheduler =
                    (JobScheduler)
                            context.getSystemService(
                                    Context.JOB_SCHEDULER_SERVICE
                            );

            if (scheduler != null) {
                scheduler.cancel(
                        jobIdFor(
                                downloadId
                        )
                );
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean startForegroundFallback(
            Context context,
            String downloadId
    ) {

        try {
            Intent intent =
                    new Intent(
                            context,
                            StreamixDownloadForegroundService.class
                    );

            intent.putExtra(
                    EXTRA_DOWNLOAD_ID,
                    downloadId
            );

            if (
                    Build.VERSION.SDK_INT
                            >= Build.VERSION_CODES.O
            ) {
                context.startForegroundService(
                        intent
                );
            } else {
                context.startService(
                        intent
                );
            }

            return true;

        } catch (Exception e) {
            return false;
        }
    }

    private static void stopSystemTransfer(
            Context context,
            String downloadId
    ) {
        if (
                context == null
                        || downloadId == null
                        || downloadId.trim().isEmpty()
        ) {
            return;
        }

        // Android 14+ UIDT job.
        try {
            JobScheduler scheduler =
                    (JobScheduler)
                            context.getSystemService(
                                    Context.JOB_SCHEDULER_SERVICE
                            );

            if (scheduler != null) {
                scheduler.cancel(
                        jobIdFor(
                                downloadId
                        )
                );
            }
        } catch (Exception ignored) {
        }

        // Older Android / UIDT fallback foreground service.
        try {
            Intent stopIntent =
                    new Intent(
                            context,
                            StreamixDownloadForegroundService.class
                    );

            stopIntent.setAction(
                    StreamixDownloadForegroundService
                            .ACTION_STOP_DOWNLOAD
            );

            stopIntent.putExtra(
                    EXTRA_DOWNLOAD_ID,
                    downloadId
            );

            context.startService(
                    stopIntent
            );

        } catch (Exception ignored) {
        }
    }

    private static void cancelNotification(
            Context context,
            String downloadId
    ) {
        try {
            NotificationManager manager =
                    (NotificationManager)
                            context.getSystemService(
                                    Context.NOTIFICATION_SERVICE
                            );

            if (manager != null) {
                manager.cancel(
                        notificationIdFor(
                                downloadId
                        )
                );
            }
        } catch (Exception ignored) {
        }
    }

    public static String getDownloadId(
            Intent intent
    ) {
        if (intent == null) {
            return "";
        }

        String value =
                intent.getStringExtra(
                        EXTRA_DOWNLOAD_ID
                );

        return value != null
                ? value
                : "";
    }

    public static String getDownloadId(
            PersistableBundle extras
    ) {
        if (extras == null) {
            return "";
        }

        String value =
                extras.getString(
                        EXTRA_DOWNLOAD_ID,
                        ""
                );

        return value != null
                ? value
                : "";
    }

    public static int jobIdFor(
            String downloadId
    ) {
        int hash =
                downloadId != null
                        ? downloadId.hashCode()
                        : 0;

        return 20000
                + (
                hash
                        & 0x3FFFFFFF
        );
    }

    public static int notificationIdFor(
            String downloadId
    ) {
        int hash =
                downloadId != null
                        ? downloadId.hashCode()
                        : 0;

        return 30000
                + (
                hash
                        & 0x0FFFFFFF
        );
    }
}
