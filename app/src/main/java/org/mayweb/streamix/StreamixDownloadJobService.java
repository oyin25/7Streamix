package org.mayweb.streamix;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;

import android.app.job.JobParameters;
import android.app.job.JobService;

import android.content.Context;
import android.content.Intent;

import android.os.Build;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class StreamixDownloadJobService
extends JobService {
	
	private static final String CHANNEL_ID =
	"streamix_downloads";

	/*
	 * Fast in-process retries before JobScheduler is asked to reschedule.
	 */
	private static final long[] FAST_RETRY_DELAYS_MS = {
	2000L,
	5000L,
	10000L
	};
	
	private final ConcurrentHashMap<Integer, AtomicBoolean> stopFlags =
	new ConcurrentHashMap<>();
	
	@Override
	public boolean onStartJob(
	final JobParameters params
	) {
		
		final String downloadId =
		StreamixDownloadScheduler
		.getDownloadId(
		params.getExtras()
		);
		
		if (
		downloadId == null
		|| downloadId.trim().isEmpty()
		) {
			jobFinished(
			params,
			false
			);
			
			return false;
		}
		
		createChannel();
		
		final int notificationId =
		StreamixDownloadScheduler
		.notificationIdFor(
		downloadId
		);
		
		final AtomicBoolean stopFlag =
		new AtomicBoolean(
		false
		);
		
		stopFlags.put(
		params.getJobId(),
		stopFlag
		);

        /*
         * onStartJob() means Android actually started the UIDT job. Move the
         * persisted state out of PREPARED immediately so the scheduler's 5s
         * "job never started" watchdog cannot incorrectly launch a second
         * foreground worker while entitlement/source preparation is still busy.
         */
        markWorkerStarted(
                downloadId
        );
		
		Notification notification =
		buildNotification(
		downloadId,
		0L,
		-1L,
		"Starting download…"
		);
		
		if (
		Build.VERSION.SDK_INT
		>= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
		) {
			setNotification(
			params,
			notificationId,
			notification,
			JobService
			.JOB_END_NOTIFICATION_POLICY_DETACH
			);
		}
		
        new Thread(
                new Runnable() {
                    @Override
                    public void run() {

                        int fastRetryIndex =
                                0;

                        while (!stopFlag.get()) {

                            int result =
                                    StreamixDownloadEngine.run(
                                            StreamixDownloadJobService.this,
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
                                                    if (
                                                            Build.VERSION.SDK_INT
                                                                    >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                                                    ) {
                                                        try {
                                                            updateTransferredNetworkBytes(
                                                                    params,
                                                                    Math.max(
                                                                            0L,
                                                                            spec.downloadedBytes
                                                                    ),
                                                                    0L
                                                            );

                                                            setNotification(
                                                                    params,
                                                                    notificationId,
                                                                    buildNotification(
                                                                            downloadId,
                                                                            spec.downloadedBytes,
                                                                            spec.fileSize,
                                                                            notificationText(
                                                                                    spec
                                                                            )
                                                                    ),
                                                                    JobService
                                                                            .JOB_END_NOTIFICATION_POLICY_DETACH
                                                            );

                                                        } catch (Exception ignored) {
                                                        }
                                                    }
                                                }
                                            }
                                    );

                            if (stopFlag.get()) {
                                stopFlags.remove(
                                        params.getJobId()
                                );
                                return;
                            }

                            StreamixDownloadSpec finalSpec =
                                    StreamixDownloadStore.get(
                                            StreamixDownloadJobService.this,
                                            downloadId
                                    );

                            if (
                                    result
                                            != StreamixDownloadEngine.RESULT_RETRY
                            ) {

                                stopFlags.remove(
                                        params.getJobId()
                                );

                                if (
                                        finalSpec != null
                                                && Build.VERSION.SDK_INT
                                                >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                                ) {
                                    setNotification(
                                            params,
                                            notificationId,
                                            buildNotification(
                                                    downloadId,
                                                    finalSpec.downloadedBytes,
                                                    finalSpec.fileSize,
                                                    notificationText(
                                                            finalSpec
                                                    )
                                            ),
                                            JobService
                                                    .JOB_END_NOTIFICATION_POLICY_DETACH
                                    );
                                }

                                jobFinished(
                                        params,
                                        false
                                );

                                return;
                            }

                            if (finalSpec == null) {
                                stopFlags.remove(
                                        params.getJobId()
                                );

                                jobFinished(
                                        params,
                                        true
                                );

                                return;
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

                                stopFlags.remove(
                                        params.getJobId()
                                );

                                jobFinished(
                                        params,
                                        false
                                );

                                return;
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
                                    StreamixDownloadJobService.this,
                                    finalSpec
                            );

                            if (
                                    Build.VERSION.SDK_INT
                                            >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                            ) {
                                setNotification(
                                        params,
                                        notificationId,
                                        buildNotification(
                                                downloadId,
                                                finalSpec.downloadedBytes,
                                                finalSpec.fileSize,
                                                notificationText(
                                                        finalSpec
                                                )
                                        ),
                                        JobService
                                                .JOB_END_NOTIFICATION_POLICY_DETACH
                                );
                            }

                            if (
                                    fastRetryIndex
                                            < FAST_RETRY_DELAYS_MS.length
                            ) {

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
                                    stopFlags.remove(
                                            params.getJobId()
                                    );
                                    return;
                                }

                                continue;
                            }

                            /*
                             * The transfer already tried immediate reconnects inside
                             * StreamixDownloadEngine plus these short job-level
                             * retries. Only now hand the job back to Android for a
                             * system-level reschedule.
                             */
                            stopFlags.remove(
                                    params.getJobId()
                            );

                            jobFinished(
                                    params,
                                    true
                            );

                            return;
                        }

                        stopFlags.remove(
                                params.getJobId()
                        );
                    }
                },
                "StreamixDownloadJob"
        ).start();
		
		return true;
	}
	
	@Override
	public boolean onStopJob(
	JobParameters params
	) {
		
		AtomicBoolean flag =
		stopFlags.get(
		params.getJobId()
		);
		
		if (flag != null) {
			flag.set(
			true
			);
		}
		
		return true;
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


	private Notification buildNotification(
	String downloadId,
	long downloaded,
	long total,
	String status
	) {
		
		StreamixDownloadSpec spec =
		StreamixDownloadStore.get(
		this,
		downloadId
		);
		
		String title =
		spec != null
		&& spec.title != null
		&& !spec.title.trim().isEmpty()
		? spec.title
		: "Streamix download";
		
		Notification.Builder builder;
		
		if (
		Build.VERSION.SDK_INT
		>= Build.VERSION_CODES.O
		) {
			builder =
			new Notification.Builder(
			this,
			CHANNEL_ID
			);
		} else {
			builder =
			new Notification.Builder(
			this
			);
		}
		
		builder.setSmallIcon(
		R.drawable.icon_download_round
		);
		
		builder.setContentTitle(
		title
		);
		
		builder.setContentText(
		status
		);
		
		builder.setOnlyAlertOnce(
		true
		);
		
		boolean transferActive =
		spec == null
		|| "prepared".equalsIgnoreCase(
		spec.status
		)
		|| "downloading".equalsIgnoreCase(
		spec.status
		);
		
		builder.setOngoing(
		transferActive
		);
		
		builder.setContentIntent(
		buildContentIntent()
		);
		
		if (total > 0) {
			int progress =
			(int) Math.min(
			100L,
			(
			downloaded
			* 100L
			)
			/ total
			);
			
			builder.setProgress(
			100,
			progress,
			false
			);
			
		} else if (
		spec == null
		|| !"completed"
		.equalsIgnoreCase(
		spec.status
		)
		) {
			builder.setProgress(
			0,
			0,
			true
			);
		}
		
		return builder.build();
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
		4221,
		intent,
		flags
		);
	}
	
	private String notificationText(
	StreamixDownloadSpec spec
	) {
		
		if (spec == null) {
			return "Downloading…";
		}
		
		if (
		"completed".equalsIgnoreCase(
		spec.status
		)
		) {
			return "Ready offline";
		}
		
		if (
		"paused".equalsIgnoreCase(
		spec.status
		)
		) {
			return "Download paused";
		}
		
		if (
		"deleted".equalsIgnoreCase(
		spec.status
		)
		) {
			return "Download removed";
		}
		
		if (
		"failed".equalsIgnoreCase(
		spec.status
		)
		) {
			return spec.lastError != null
			&& !spec.lastError.trim().isEmpty()
			? spec.lastError
			: "Download failed";
		}
		
		if (
		"retrying".equalsIgnoreCase(
		spec.status
		)
		) {
			
			if (
			spec.lastError != null
			&& !spec.lastError
			.trim()
			.isEmpty()
			) {
				return "Reconnecting • "
				+ spec.lastError.trim();
			}
			
			return "Reconnecting…";
		}
		
		if (
		spec.fileSize > 0
		) {
			int percent =
			(int) Math.min(
			100L,
			(
			spec.downloadedBytes
			* 100L
			)
			/ spec.fileSize
			);
			
			return percent
			+ "% downloaded"
                    + (
                    spec.downloadSpeedBytesPerSecond > 0L
                            ? " • "
                            + OfflineDownloadItem.formatRate(
                                    spec.downloadSpeedBytesPerSecond
                            )
                            : ""
                    );
		}
		
		return "Downloading…";
	}
	
	private void createChannel() {
		
		if (
		Build.VERSION.SDK_INT
		< Build.VERSION_CODES.O
		) {
			return;
		}
		
		NotificationManager manager =
		(NotificationManager)
		getSystemService(
		Context.NOTIFICATION_SERVICE
		);
		
		if (manager == null) {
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
		
		manager.createNotificationChannel(
		channel
		);
	}
}
