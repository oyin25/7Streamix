package org.mayweb.streamix;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;

import android.content.Context;
import android.content.Intent;

import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class StreamixDownloadForegroundService
        extends Service {

    public static final String ACTION_STOP_DOWNLOAD =
            "org.mayweb.streamix.action.STOP_DOWNLOAD";

    private static final String CHANNEL_ID =
            "streamix_downloads";

    private static final int SUMMARY_NOTIFICATION_ID =
            39001;

    /*
     * Short service-owned retry window before leaving the download in a
     * visible retrying state for manual recovery.
     */
    private static final long[] FAST_RETRY_DELAYS_MS = {
            2000L,
            5000L,
            10000L,
            20000L,
            30000L
    };

    private final ExecutorService executor =
            Executors.newCachedThreadPool();

    private final ConcurrentHashMap<String, AtomicBoolean> active =
            new ConcurrentHashMap<>();

    private NotificationManager notificationManager;

    @Override
    public void onCreate() {
        super.onCreate();

        notificationManager =
                (NotificationManager)
                        getSystemService(
                                Context.NOTIFICATION_SERVICE
                        );

        createChannel();
    }

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId
    ) {

        final String downloadId =
                StreamixDownloadScheduler
                        .getDownloadId(
                                intent
                        );

        if (
                intent != null
                        && ACTION_STOP_DOWNLOAD.equals(
                        intent.getAction()
                )
        ) {
            AtomicBoolean flag =
                    active.get(
                            downloadId
                    );

            if (flag != null) {
                flag.set(
                        true
                );
            }

            return START_NOT_STICKY;
        }

        if (
                downloadId == null
                        || downloadId.trim().isEmpty()
        ) {
            stopSelf(
                    startId
            );

            return START_NOT_STICKY;
        }

        startForeground(
                SUMMARY_NOTIFICATION_ID,
                buildSummaryNotification()
        );

        if (
                active.containsKey(
                        downloadId
                )
        ) {
            return START_REDELIVER_INTENT;
        }

        final AtomicBoolean stopFlag =
                new AtomicBoolean(
                        false
                );

        active.put(
                downloadId,
                stopFlag
        );

        markWorkerStarted(
                downloadId
        );

        executor.execute(
                new Runnable() {
                    @Override
                    public void run() {

                        int fastRetryIndex =
                                0;

                        while (!stopFlag.get()) {

                            int result =
                                    StreamixDownloadEngine.run(
                                            StreamixDownloadForegroundService.this,
                                            downloadId,
                                            new StreamixDownloadEngine.Controller() {
                                                @Override
                                                public boolean shouldStop() {
                                                    return stopFlag.get();
                                                }

                                                @Override
                                                public void onProgress(
                                                        StreamixDownloadSpec spec
                                                ) {
                                                    showDownloadNotification(
                                                            spec
                                                    );
                                                }
                                            }
                                    );

                            if (stopFlag.get()) {
                                break;
                            }

                            StreamixDownloadSpec finalSpec =
                                    StreamixDownloadStore.get(
                                            StreamixDownloadForegroundService.this,
                                            downloadId
                                    );

                            if (
                                    result
                                            != StreamixDownloadEngine.RESULT_RETRY
                            ) {

                                if (finalSpec != null) {
                                    showDownloadNotification(
                                            finalSpec
                                    );
                                }

                                break;
                            }

                            if (finalSpec == null) {
                                break;
                            }

                            String finalStatus =
                                    finalSpec.status != null
                                            ? finalSpec.status.trim()
                                            : "";

                            if (
                                    "paused".equalsIgnoreCase(
                                            finalStatus
                                    )
                                            || "deleted".equalsIgnoreCase(
                                            finalStatus
                                    )
                            ) {
                                showDownloadNotification(
                                        finalSpec
                                );
                                break;
                            }

                            finalSpec.status =
                                    "retrying";

                            finalSpec.downloadSpeedBytesPerSecond =
                                    0L;

                            finalSpec.speedUpdatedAtMs =
                                    System.currentTimeMillis();

                            if (
                                    finalSpec.lastError == null
                                            || finalSpec.lastError
                                            .trim()
                                            .isEmpty()
                            ) {
                                finalSpec.lastError =
                                        "Download interrupted. Reconnecting…";
                            }

                            StreamixDownloadStore.save(
                                    StreamixDownloadForegroundService.this,
                                    finalSpec
                            );

                            showDownloadNotification(
                                    finalSpec
                            );

                            if (
                                    fastRetryIndex
                                            >= FAST_RETRY_DELAYS_MS.length
                            ) {
                                /*
                                 * Leave a visible retrying state for manual retry.
                                 * We already exhausted engine-level reconnects plus
                                 * the service-level retry window.
                                 */
                                break;
                            }

                            long delayMs =
                                    FAST_RETRY_DELAYS_MS[
                                            fastRetryIndex
                                    ];

                            fastRetryIndex++;

                            if (
                                    !waitForRetry(
                                            stopFlag,
                                            delayMs
                                    )
                            ) {
                                break;
                            }
                        }

                        active.remove(
                                downloadId
                        );

                        if (active.isEmpty()) {
                            stopForeground(
                                    true
                            );

                            stopSelf();

                        } else if (
                                notificationManager != null
                        ) {
                            notificationManager.notify(
                                    SUMMARY_NOTIFICATION_ID,
                                    buildSummaryNotification()
                            );
                        }
                    }
                }
        );

        return START_REDELIVER_INTENT;
    }

    @Override
    public void onDestroy() {

        for (
                AtomicBoolean flag
                : active.values()
        ) {
            flag.set(
                    true
            );
        }

        executor.shutdownNow();

        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(
            Intent intent
    ) {
        return null;
    }

    private void markWorkerStarted(
            String downloadId
    ) {

        StreamixDownloadSpec spec =
                StreamixDownloadStore.get(
                        this,
                        downloadId
                );

        if (spec == null) {
            return;
        }

        String status =
                spec.status != null
                        ? spec.status.trim()
                        : "";

        if (
                "prepared".equalsIgnoreCase(status)
                        || "retrying".equalsIgnoreCase(status)
        ) {
            spec.status =
                    "started";

            spec.downloadSpeedBytesPerSecond =
                    0L;

            spec.speedUpdatedAtMs =
                    System.currentTimeMillis();

            StreamixDownloadStore.save(
                    this,
                    spec
            );
        }
    }


    private boolean waitForRetry(
            AtomicBoolean stopFlag,
            long delayMs
    ) {

        long deadline =
                android.os.SystemClock.elapsedRealtime()
                        + Math.max(
                        0L,
                        delayMs
                );

        while (
                android.os.SystemClock.elapsedRealtime()
                        < deadline
        ) {

            if (
                    stopFlag != null
                            && stopFlag.get()
            ) {
                return false;
            }

            long remaining =
                    deadline
                            - android.os.SystemClock.elapsedRealtime();

            try {
                Thread.sleep(
                        Math.max(
                                1L,
                                Math.min(
                                        250L,
                                        remaining
                                )
                        )
                );

            } catch (InterruptedException interrupted) {
                Thread.currentThread()
                        .interrupt();

                return false;
            }
        }

        return stopFlag == null
                || !stopFlag.get();
    }


    private void showDownloadNotification(
            StreamixDownloadSpec spec
    ) {

        if (
                spec == null
                        || notificationManager == null
        ) {
            return;
        }

        notificationManager.notify(
                StreamixDownloadScheduler
                        .notificationIdFor(
                                spec.downloadId
                        ),
                buildDownloadNotification(
                        spec
                )
        );

        notificationManager.notify(
                SUMMARY_NOTIFICATION_ID,
                buildSummaryNotification()
        );
    }

    private Notification buildSummaryNotification() {

        Notification.Builder builder =
                newBuilder();

        builder.setSmallIcon(
                R.drawable.icon_download_round
        );

        builder.setContentTitle(
                "Streamix downloads"
        );

        int count =
                active.size();

        builder.setContentText(
                count > 0
                        ? count
                        + (
                        count == 1
                                ? " download active"
                                : " downloads active"
                )
                        : "Preparing download…"
        );

        builder.setOngoing(
                true
        );

        builder.setOnlyAlertOnce(
                true
        );

        builder.setContentIntent(
                buildContentIntent()
        );

        return builder.build();
    }

    private Notification buildDownloadNotification(
            StreamixDownloadSpec spec
    ) {

        Notification.Builder builder =
                newBuilder();

        String title =
                spec.title != null
                        && !spec.title.trim().isEmpty()
                        ? spec.title
                        : "Streamix download";

        builder.setSmallIcon(
                R.drawable.icon_download_round
        );

        builder.setContentTitle(
                title
        );

        builder.setOnlyAlertOnce(
                true
        );

        builder.setContentIntent(
                buildContentIntent()
        );

        if (
                "completed".equalsIgnoreCase(
                        spec.status
                )
        ) {
            builder.setContentText(
                    "Ready offline"
            );

            builder.setOngoing(
                    false
            );

        } else if (
                "paused".equalsIgnoreCase(
                        spec.status
                )
        ) {
            builder.setContentText(
                    "Download paused"
            );

            builder.setOngoing(
                    false
            );

        } else if (
                "retrying".equalsIgnoreCase(
                        spec.status
                )
        ) {
            builder.setContentText(
                    spec.lastError != null
                            && !spec.lastError.trim().isEmpty()
                            ? "Reconnecting • " + spec.lastError.trim()
                            : "Reconnecting…"
            );

            builder.setOngoing(
                    false
            );

        } else if (
                "failed".equalsIgnoreCase(
                        spec.status
                )
        ) {
            builder.setContentText(
                    spec.lastError != null
                            && !spec.lastError
                            .trim()
                            .isEmpty()
                            ? spec.lastError
                            : "Download failed"
            );

            builder.setOngoing(
                    false
            );

        } else {
            builder.setOngoing(
                    true
            );

            if (spec.fileSize > 0) {
                int percent =
                        (int) Math.min(
                                100L,
                                (
                                        spec.downloadedBytes
                                                * 100L
                                )
                                        / spec.fileSize
                        );

                builder.setProgress(
                        100,
                        percent,
                        false
                );

                builder.setContentText(
                        percent
                                + "% downloaded"
                                + (
                                spec.downloadSpeedBytesPerSecond > 0L
                                        ? " • "
                                        + OfflineDownloadItem.formatRate(
                                                spec.downloadSpeedBytesPerSecond
                                        )
                                        : ""
                        )
                );

            } else {
                builder.setProgress(
                        0,
                        0,
                        true
                );

                builder.setContentText(
                        "Downloading…"
                );
            }
        }

        return builder.build();
    }

    private Notification.Builder newBuilder() {

        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.O
        ) {
            return new Notification.Builder(
                    this,
                    CHANNEL_ID
            );
        }

        return new Notification.Builder(
                this
        );
    }

    private PendingIntent buildContentIntent() {

        Intent intent =
                new Intent(
                        this,
                        MainActivity.class
                );

        intent.putExtra(
                "open_download_library",
                true
        );

        intent.addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        int flags =
                PendingIntent.FLAG_UPDATE_CURRENT;

        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.M
        ) {
            flags |=
                    PendingIntent.FLAG_IMMUTABLE;
        }

        return PendingIntent.getActivity(
                this,
                4222,
                intent,
                flags
        );
    }

    private void createChannel() {

        if (
                Build.VERSION.SDK_INT
                        < Build.VERSION_CODES.O
                        || notificationManager == null
        ) {
            return;
        }

        NotificationChannel channel =
                new NotificationChannel(
                        CHANNEL_ID,
                        "Streamix downloads",
                        NotificationManager
                                .IMPORTANCE_LOW
                );

        channel.setDescription(
                "Shows progress for offline video downloads."
        );

        notificationManager.createNotificationChannel(
                channel
        );
    }
}
