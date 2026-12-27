package org.mayweb.streamix;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;
import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.remote.StreamixRemoteMedia;

import java.io.File;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class StreamixLocalCastService
extends Service {

    private static final String TAG =
            "StreamixLocalCast";

    public static final String ACTION_START =
            "org.mayweb.streamix.action.START_LOCAL_TV_CAST";

    public static final String ACTION_STOP =
            "org.mayweb.streamix.action.STOP_LOCAL_TV_CAST";

    private static final String EXTRA_SPEC_JSON =
            "spec_json";

    private static final String EXTRA_RESUME_SECONDS =
            "resume_seconds";

    private static final String CHANNEL_ID =
            "streamix_local_tv";

    private static final int NOTIFICATION_ID =
            8461;

    private static final long IDLE_STOP_MS =
            30L * 60L * 1000L;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private StreamixLocalMediaServer mediaServer;
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;

    private final Runnable idleStopRunnable =
            new Runnable() {
                @Override
                public void run() {
                    StreamixLocalMediaServer server =
                            mediaServer;

                    if (
                            server == null
                                    || System.currentTimeMillis()
                                    - server.getLastActivityMs()
                                    >= IDLE_STOP_MS
                    ) {
                        stopSelf();
                        return;
                    }

                    mainHandler.postDelayed(
                            this,
                            60000L
                    );
                }
            };

    public static void startCast(
            Context context,
            StreamixDownloadSpec spec,
            int resumeSeconds
    ) {
        if (context == null || spec == null) {
            return;
        }

        try {
            Intent intent =
                    new Intent(
                            context,
                            StreamixLocalCastService.class
                    );

            intent.setAction(ACTION_START);

            intent.putExtra(
                    EXTRA_SPEC_JSON,
                    spec.toJson().toString()
            );

            intent.putExtra(
                    EXTRA_RESUME_SECONDS,
                    Math.max(0, resumeSeconds)
            );

            if (
                    Build.VERSION.SDK_INT
                            >= Build.VERSION_CODES.O
            ) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }

        } catch (Throwable error) {
            Toast.makeText(
                    context,
                    error.getMessage() == null
                            ? "Unable to start local TV playback."
                            : error.getMessage(),
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();

        ensureChannel();
        acquireLocks();
    }

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId
    ) {
        if (
                intent != null
                        && ACTION_STOP.equals(
                        intent.getAction()
                )
        ) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(
                NOTIFICATION_ID,
                buildNotification(
                        "Preparing local TV playback…",
                        false
                )
        );

        if (
                intent == null
                        || !ACTION_START.equals(
                        intent.getAction()
                )
        ) {
            stopSelf();
            return START_NOT_STICKY;
        }

        final String raw =
                intent.getStringExtra(
                        EXTRA_SPEC_JSON
                );

        final int resume =
                Math.max(
                        0,
                        intent.getIntExtra(
                                EXTRA_RESUME_SECONDS,
                                0
                        )
                );

        executor.execute(
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            StreamixDownloadSpec spec =
                                    StreamixDownloadSpec.fromJson(
                                            new JSONObject(
                                                    raw == null
                                                            ? "{}"
                                                            : raw
                                            )
                                    );

                            startSession(
                                    spec,
                                    resume
                            );

                        } catch (Throwable error) {
                            notifyFailure(
                                    error.getMessage() == null
                                            ? "Local download metadata is invalid."
                                            : error.getMessage()
                            );
                        }
                    }
                }
        );

        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(
            Intent intent
    ) {
        return null;
    }

    private void startSession(
            final StreamixDownloadSpec spec,
            final int resumeSeconds
    ) {
        try {
            stopMediaServer();

            if (
                    spec == null
                            || !StreamixDownloadStore
                            .hasUsableLocalFile(spec)
            ) {
                throw new Exception(
                        "The downloaded file is unavailable."
                );
            }

            if (!isOwnedStreamixDownload(spec.localPath)) {
                throw new Exception(
                        "Streamix will only share its own downloaded files."
                );
            }

            if (
                    !StreamixSession.isLoggedIn(this)
                            || !StreamixSession.isPro(this)
            ) {
                throw new Exception(
                        "Watch on TV requires Streamix Premium."
                );
            }

            if (
                    !StreamixRemoteManager
                    .hasSelectedTvReadyForLocalPlayback(this)
            ) {
                throw new Exception(
                        "No paired TV is connected."
                );
            }

            final String token =
                    newToken();

            mediaServer =
                    new StreamixLocalMediaServer(
                            new File(spec.localPath),
                            token,
                            spec.mimeType,
                            new StreamixLocalMediaServer.ProgressListener() {
                                @Override
                                public void onProgress(
                                        double positionSeconds,
                                        double durationSeconds,
                                        boolean completed
                                ) {
                                    savePhoneProgress(
                                            spec,
                                            positionSeconds,
                                            durationSeconds,
                                            completed
                                    );
                                }
                            }
                    );

            final String selectedTvHost =
                    StreamixRemoteManager
                            .getSelectedTvHost(this);

            Log.i(
                    TAG,
                    "Starting offline TV session; selectedTv="
                            + safe(selectedTvHost)
            );

            mediaServer.start(
                    selectedTvHost
            );

            Log.i(
                    TAG,
                    "Phone local video endpoint advertised as "
                            + mediaServer.getHostAddress()
                            + ":"
                            + mediaServer.getPort()
                            + " mime="
                            + mediaServer.getMimeType()
            );

            StreamixRemoteMedia media =
                    buildRemoteMedia(
                            spec,
                            mediaServer.getMediaUrl(),
                            mediaServer.getProgressUrl(),
                            mediaServer.getMimeType(),
                            resumeSeconds
                    );

            StreamixRemoteManager.sendPlayLocalDownload(
                    this,
                    media,
                    new StreamixRemoteManager.SendCallback() {
                        @Override
                        public void onSuccess() {
                            Log.i(
                                    TAG,
                                    "TV preflight succeeded; local playback command accepted."
                            );

                            updateNotification(
                                    "Streaming "
                                            + displayTitle(spec)
                                            + " to TV",
                                    true
                            );

                            mainHandler.removeCallbacks(
                                    idleStopRunnable
                            );

                            mainHandler.postDelayed(
                                    idleStopRunnable,
                                    60000L
                            );
                        }

                        @Override
                        public void onError(
                                String message
                        ) {
                            Log.e(
                                    TAG,
                                    "TV preflight/play command failed: "
                                            + (
                                            message == null
                                                    ? "unknown"
                                                    : message
                                    )
                            );

                            notifyFailure(
                                    message == null
                                            ? "Unable to reach the paired TV."
                                            : message
                            );
                        }
                    }
            );

        } catch (Throwable error) {
            Log.e(
                    TAG,
                    "Offline TV session setup failed.",
                    error
            );

            notifyFailure(
                    error.getMessage() == null
                            ? "Unable to start local TV playback."
                            : error.getMessage()
            );
        }
    }

    private StreamixRemoteMedia buildRemoteMedia(
            StreamixDownloadSpec spec,
            String streamUrl,
            String progressUrl,
            String resolvedMimeType,
            int resumeSeconds
    ) {
        StreamixRemoteMedia media =
                new StreamixRemoteMedia();

        media.localDownload = true;
        media.localStreamUrl = streamUrl;
        media.localProgressUrl = progressUrl;
        media.downloadId = safe(spec.downloadId);
        media.mimeType =
                safe(
                        resolvedMimeType
                );

        media.fileName =
                !safe(spec.fileName).isEmpty()
                        ? safe(spec.fileName)
                        : new File(
                        spec.localPath
                ).getName();

        media.tmdbId = spec.tmdbId;
        media.mediaType =
                normalizeMediaType(spec.mediaType);
        media.title = displayTitle(spec);
        media.showTitle = safe(spec.showTitle);
        media.posterUrl = safe(spec.posterUrl);
        media.backdropUrl = safe(spec.backdropUrl);
        media.seasonNumber = spec.seasonNumber;
        media.episodeNumber = spec.episodeNumber;
        media.episodeTmdbId = spec.episodeTmdbId;
        media.episodeTitle = safe(spec.episodeTitle);
        media.stillUrl = safe(spec.stillUrl);
        media.resumeSeconds =
                Math.max(0, resumeSeconds);
        media.imdbId = safe(spec.imdbId);

        return media;
    }

    private void savePhoneProgress(
            StreamixDownloadSpec spec,
            double position,
            double duration,
            boolean completed
    ) {
        if (
                spec == null
                        || spec.tmdbId <= 0
                        || duration <= 0.0
        ) {
            return;
        }

        ContinueWatchingStore.saveLocalMutation(
                this,
                spec.tmdbId,
                normalizeMediaType(spec.mediaType),
                displayTitle(spec),
                safe(spec.posterUrl),
                safe(spec.backdropUrl),
                spec.seasonNumber,
                spec.episodeNumber,
                spec.episodeTmdbId,
                safe(spec.showTitle),
                safe(spec.episodeTitle),
                safe(spec.stillUrl),
                Math.max(0.0, position),
                Math.max(0.0, duration),
                completed
        );
    }

    private boolean isOwnedStreamixDownload(
            String path
    ) {
        if (safe(path).isEmpty()) {
            return false;
        }

        try {
            File candidate =
                    new File(path.trim());

            String candidatePath =
                    candidate.getCanonicalPath();

            File movies =
                    getExternalFilesDir(
                            android.os.Environment.DIRECTORY_MOVIES
                    );

            if (movies != null) {
                File allowedDirectory =
                        new File(
                                movies,
                                "Streamix"
                        );

                String allowed =
                        allowedDirectory.getCanonicalPath();

                if (
                        candidatePath.equals(allowed)
                                || candidatePath.startsWith(
                                allowed + File.separator
                        )
                ) {
                    return true;
                }
            }

            String internal =
                    getFilesDir().getCanonicalPath();

            return candidatePath.equals(internal)
                    || candidatePath.startsWith(
                    internal + File.separator
            );

        } catch (Throwable ignored) {
            return false;
        }
    }

    private void notifyFailure(
            final String message
    ) {
        mainHandler.post(
                new Runnable() {
                    @Override
                    public void run() {
                        String clean =
                                safe(message).isEmpty()
                                        ? "Unable to start local TV playback."
                                        : message.trim();

                        Log.e(
                                TAG,
                                "Offline TV failure shown to user: "
                                        + clean
                        );

                        updateNotification(
                                clean,
                                false
                        );

                        Toast.makeText(
                                StreamixLocalCastService.this,
                                clean,
                                Toast.LENGTH_LONG
                        ).show();

                        mainHandler.postDelayed(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        stopSelf();
                                    }
                                },
                                2200L
                        );
                    }
                }
        );
    }

    private Notification buildNotification(
            String text,
            boolean withStop
    ) {
        Intent open =
                new Intent(
                        this,
                        MainActivity.class
                );

        int flags =
                PendingIntent.FLAG_UPDATE_CURRENT;

        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.M
        ) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        PendingIntent openPending =
                PendingIntent.getActivity(
                        this,
                        NOTIFICATION_ID,
                        open,
                        flags
                );

        Notification.Builder builder =
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.O
                        ? new Notification.Builder(
                        this,
                        CHANNEL_ID
                )
                        : new Notification.Builder(this);

        builder.setSmallIcon(R.mipmap.ic_launcher);
        builder.setContentTitle("Streamix • Watch on TV");
        builder.setContentText(
                safe(text).isEmpty()
                        ? "Local TV playback"
                        : text
        );
        builder.setOngoing(withStop);
        builder.setOnlyAlertOnce(true);
        builder.setContentIntent(openPending);

        if (withStop) {
            Intent stop =
                    new Intent(
                            this,
                            StreamixLocalCastService.class
                    );

            stop.setAction(ACTION_STOP);

            PendingIntent stopPending =
                    PendingIntent.getService(
                            this,
                            NOTIFICATION_ID + 1,
                            stop,
                            flags
                    );

            builder.addAction(
                    0,
                    "Stop",
                    stopPending
            );
        }

        return builder.build();
    }

    private void updateNotification(
            String text,
            boolean withStop
    ) {
        NotificationManager manager =
                (NotificationManager)
                        getSystemService(
                                Context.NOTIFICATION_SERVICE
                        );

        if (manager != null) {
            manager.notify(
                    NOTIFICATION_ID,
                    buildNotification(
                            text,
                            withStop
                    )
            );
        }
    }

    private void ensureChannel() {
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
                        "Local TV playback",
                        NotificationManager.IMPORTANCE_LOW
                );

        channel.setDescription(
                "Streams downloaded Streamix videos from this phone to your paired TV."
        );

        manager.createNotificationChannel(channel);
    }

    private void acquireLocks() {
        try {
            PowerManager power =
                    (PowerManager)
                            getSystemService(
                                    Context.POWER_SERVICE
                            );

            if (power != null) {
                wakeLock =
                        power.newWakeLock(
                                PowerManager.PARTIAL_WAKE_LOCK,
                                "Streamix:LocalTvCast"
                        );

                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Throwable ignored) {
            wakeLock = null;
        }

        try {
            WifiManager wifi =
                    (WifiManager)
                            getApplicationContext()
                            .getSystemService(
                                    Context.WIFI_SERVICE
                            );

            if (wifi != null) {
                wifiLock =
                        wifi.createWifiLock(
                                WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                                "Streamix:LocalTvCastWifi"
                        );

                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
            }
        } catch (Throwable ignored) {
            wifiLock = null;
        }
    }

    private void releaseLocks() {
        if (wakeLock != null) {
            try {
                if (wakeLock.isHeld()) {
                    wakeLock.release();
                }
            } catch (Throwable ignored) {
            }
            wakeLock = null;
        }

        if (wifiLock != null) {
            try {
                if (wifiLock.isHeld()) {
                    wifiLock.release();
                }
            } catch (Throwable ignored) {
            }
            wifiLock = null;
        }
    }

    private void stopMediaServer() {
        StreamixLocalMediaServer server =
                mediaServer;

        mediaServer = null;

        if (server != null) {
            server.stop();
        }
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        stopMediaServer();
        releaseLocks();
        executor.shutdownNow();
        super.onDestroy();
    }

    private String displayTitle(
            StreamixDownloadSpec spec
    ) {
        if (spec == null) {
            return "Downloaded video";
        }

        if (
                "tv".equals(
                        normalizeMediaType(spec.mediaType)
                )
                        && !safe(spec.showTitle).isEmpty()
        ) {
            return safe(spec.showTitle);
        }

        if (!safe(spec.title).isEmpty()) {
            return safe(spec.title);
        }

        return "Downloaded video";
    }

    private String normalizeMediaType(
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

    private String newToken() {
        return UUID.randomUUID()
                .toString()
                .replace("-", "")
                + UUID.randomUUID()
                .toString()
                .replace("-", "");
    }

    private String safe(
            String value
    ) {
        return value == null ? "" : value.trim();
    }
}
