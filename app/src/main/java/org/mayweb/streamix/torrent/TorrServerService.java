package org.mayweb.streamix.torrent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import org.mayweb.streamix.R;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;


public class TorrServerService extends Service {

    // ================================================================
    // ACTIONS
    // ================================================================

    public static final String ACTION_START =
            "org.mayweb.streamix.action.START_TORRSERVER";

    public static final String ACTION_STOP =
            "org.mayweb.streamix.action.STOP_TORRSERVER";

    public static final String ACTION_STATUS =
            "org.mayweb.streamix.action.TORRSERVER_STATUS";

    public static final String EXTRA_STATUS =
            "status";


    // ================================================================
    // CONSTANTS
    // ================================================================

    private static final String TAG =
            "StreamixTorrServer";

    private static final String CHANNEL_ID =
            "streamix_local_streaming";

    private static final int NOTIFICATION_ID =
            8090;

    private static final int TORRSERVER_PORT =
            8090;

    private static final String TORRSERVER_BASE_URL =
            "http://127.0.0.1:8090";

    private static final String TORRSERVER_HEALTH_URL =
            TORRSERVER_BASE_URL + "/echo";


    // ================================================================
    // PROCESS / FOREGROUND STATE
    // ================================================================

    private static Process torrProcess;

    private static volatile boolean launchInProgress =
            false;

    private volatile boolean foregroundActive =
            false;


    // ================================================================
    // SERVICE LIFECYCLE
    // ================================================================

    @Override
    public void onCreate() {

        super.onCreate();

        createNotificationChannel();
    }


    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId) {

        /*
         * IMPORTANT:
         *
         * Do NOT treat a null Intent as ACTION_START.
         *
         * The old implementation returned START_STICKY. Android could later
         * recreate this Service while Streamix was backgrounded and deliver a
         * null Intent. The old code converted that into ACTION_START and then
         * called startForeground(), which can throw
         * ForegroundServiceStartNotAllowedException on modern Android.
         *
         * A local TorrServer is safe to restart the next time Streamix becomes
         * visible or playback explicitly asks for it, so a null resurrection
         * is deliberately ignored.
         */
        if (intent == null) {

            Log.w(
                    TAG,
                    "Ignoring null service restart. "
                            + "TorrServer will restart from a visible Streamix screen when needed."
            );

            TorrServerManager.notifyProcessStopped();

            stopSelf(
                    startId
            );

            return START_NOT_STICKY;
        }


        String action =
                intent.getAction();


        if (
                action == null
                        ||
                action.trim().isEmpty()
        ) {

            action =
                    ACTION_START;
        }


        if (
                ACTION_STOP.equals(
                        action
                )
        ) {

            stopTorrServer();

            stopForegroundCompat();

            stopSelf(
                    startId
            );

            return START_NOT_STICKY;
        }


        /*
         * The service must successfully become foreground BEFORE the native
         * TorrServer process is launched.
         *
         * If Android says this app is currently not allowed to promote a
         * foreground service, fail closed and let the next visible Activity or
         * playback request try again. Never crash the whole Streamix process.
         */
        boolean foregroundStarted =
                tryStartForegroundCompat(
                        createNotification(
                                "Starting local streaming engine..."
                        )
                );


        if (!foregroundStarted) {

            TorrServerManager.notifyProcessStopped();

            stopSelf(
                    startId
            );

            return START_NOT_STICKY;
        }


        startTorrServer();


        /*
         * Do not ask Android to resurrect this service with a null Intent.
         *
         * While alive, this is still a normal foreground service and remains
         * available when Streamix moves to the background. If Android kills the
         * process, Streamix starts it again on the next valid foreground entry.
         */
        return START_NOT_STICKY;
    }


    // ================================================================
    // FOREGROUND SERVICE
    // ================================================================

    private boolean tryStartForegroundCompat(
            Notification notification) {

        try {

            if (
                    Build.VERSION.SDK_INT
                            >= Build.VERSION_CODES.Q
            ) {

                startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                );

            } else {

                startForeground(
                        NOTIFICATION_ID,
                        notification
                );
            }


            foregroundActive =
                    true;

            return true;

        } catch (Throwable error) {

            foregroundActive =
                    false;


            Log.w(
                    TAG,
                    "Foreground promotion rejected: "
                            + error.getClass().getName()
                            + ": "
                            + String.valueOf(
                                    error.getMessage()
                            ),
                    error
            );


            sendStatus(
                    "TorrServer start deferred because Android "
                            + "did not allow a foreground service at this moment."
            );


            return false;
        }
    }


    private void stopForegroundCompat() {

        if (!foregroundActive) {
            return;
        }


        try {

            if (
                    Build.VERSION.SDK_INT
                            >= Build.VERSION_CODES.N
            ) {

                stopForeground(
                        STOP_FOREGROUND_REMOVE
                );

            } else {

                stopForeground(
                        true
                );
            }

        } catch (Throwable ignored) {
        }


        foregroundActive =
                false;
    }


    // ================================================================
    // START TORRSERVER
    // ================================================================

    private synchronized void startTorrServer() {

        if (isProcessAlive()) {

            updateNotification(
                    "Local streaming engine is running"
            );

            sendStatus(
                    "TorrServer process is already running."
            );

            return;
        }


        if (launchInProgress) {

            sendStatus(
                    "TorrServer startup is already in progress."
            );

            return;
        }


        launchInProgress =
                true;


        Thread launcher =
                new Thread(
                        new Runnable() {

                            @Override
                            public void run() {

                                launchTorrServerProcess();
                            }
                        }
                );


        launcher.setName(
                "StreamixTorrServerLauncher"
        );

        launcher.start();
    }


    private void launchTorrServerProcess() {

        try {

            ApplicationInfo appInfo =
                    getApplicationInfo();


            String nativeDir =
                    appInfo.nativeLibraryDir;


            File binary =
                    new File(
                            nativeDir,
                            "libtorrserver.so"
                    );


            Log.d(
                    TAG,
                    "nativeLibraryDir = "
                            +
                    nativeDir
            );

            Log.d(
                    TAG,
                    "binary = "
                            +
                    binary.getAbsolutePath()
            );

            Log.d(
                    TAG,
                    "exists = "
                            +
                    binary.exists()
            );

            Log.d(
                    TAG,
                    "length = "
                            +
                    binary.length()
            );

            Log.d(
                    TAG,
                    "canRead = "
                            +
                    binary.canRead()
            );

            Log.d(
                    TAG,
                    "canExecute before = "
                            +
                    binary.canExecute()
            );


            if (!binary.exists()) {

                String error =
                        "TorrServer binary is missing:\n"
                                +
                        binary.getAbsolutePath();


                Log.e(
                        TAG,
                        error
                );

                sendStatus(
                        error
                );

                updateNotification(
                        "Local streaming engine failed to start"
                );

                return;
            }


            if (!binary.canExecute()) {

                boolean changed =
                        binary.setExecutable(
                                true,
                                false
                        );


                Log.d(
                        TAG,
                        "setExecutable result = "
                                +
                        changed
                );
            }


            Log.d(
                    TAG,
                    "canExecute after = "
                            +
                    binary.canExecute()
            );


            if (!binary.canExecute()) {

                String error =
                        "TorrServer binary exists but Android does not "
                                +
                        "allow it to execute.";


                Log.e(
                        TAG,
                        error
                );

                sendStatus(
                        error
                );

                updateNotification(
                        "Local streaming engine failed to start"
                );

                return;
            }


            File configDir =
                    new File(
                            getFilesDir(),
                            "torrserver"
                    );


            if (!configDir.exists()) {

                boolean created =
                        configDir.mkdirs();


                Log.d(
                        TAG,
                        "configDir created = "
                                +
                        created
                );
            }


            if (
                    !configDir.exists()
                            ||
                    !configDir.isDirectory()
            ) {

                String error =
                        "Unable to create TorrServer data directory:\n"
                                +
                        configDir.getAbsolutePath();


                Log.e(
                        TAG,
                        error
                );

                sendStatus(
                        error
                );

                updateNotification(
                        "Local streaming engine failed to start"
                );

                return;
            }


            // ========================================================
            // COMMAND
            // ========================================================

            List<String> command =
                    new ArrayList<String>();


            command.add(
                    binary.getAbsolutePath()
            );

            command.add(
                    "--port"
            );

            command.add(
                    String.valueOf(
                            TORRSERVER_PORT
                    )
            );

            command.add(
                    "--path"
            );

            command.add(
                    configDir.getAbsolutePath()
            );


            Log.d(
                    TAG,
                    "COMMAND = "
                            +
                    command
            );


            sendStatus(
                    "Launching local TorrServer on port "
                            +
                    TORRSERVER_PORT
                            +
                    "..."
            );


            ProcessBuilder processBuilder =
                    new ProcessBuilder(
                            command
                    );


            processBuilder.directory(
                    configDir
            );


            processBuilder.redirectErrorStream(
                    true
            );


            Process newProcess =
                    processBuilder.start();


            synchronized (
                    TorrServerService.class
            ) {

                torrProcess =
                        newProcess;
            }


            Log.d(
                    TAG,
                    "ProcessBuilder.start() succeeded"
            );


            startOutputReader(
                    newProcess
            );


            boolean ready =
                    waitForServerReady(
                            newProcess,
                            10000L
                    );


            if (!isProcessAlive(
                    newProcess
            )) {

                int exitCode =
                        getExitCodeSafe(
                                newProcess
                        );


                String error =
                        "TorrServer exited during startup. Exit code: "
                                +
                        exitCode;


                Log.e(
                        TAG,
                        error
                );

                sendStatus(
                        error
                );

                updateNotification(
                        "Local streaming engine stopped"
                );


                synchronized (
                        TorrServerService.class
                ) {

                    if (
                            torrProcess
                                    ==
                            newProcess
                    ) {

                        torrProcess =
                                null;
                    }
                }


                TorrServerManager.notifyProcessStopped();

                return;
            }


            if (ready) {

                updateNotification(
                        "Local streaming engine is ready"
                );


                sendStatus(
                        "ONLINE\n"
                                +
                        TORRSERVER_BASE_URL
                );

            } else {

                updateNotification(
                        "Local streaming engine is starting"
                );


                sendStatus(
                        "TorrServer process is alive but port "
                                +
                        TORRSERVER_PORT
                                +
                        " is still starting."
                );
            }

        } catch (Throwable error) {

            Log.e(
                    TAG,
                    "TORRSERVER START FAILURE",
                    error
            );


            sendStatus(
                    "START ERROR\n\n"
                            +
                    error.getClass()
                            .getName()
                            +
                    "\n\n"
                            +
                    String.valueOf(
                            error.getMessage()
                    )
            );


            updateNotification(
                    "Local streaming engine failed to start"
            );


            synchronized (
                    TorrServerService.class
            ) {

                torrProcess =
                        null;
            }


            TorrServerManager.notifyProcessStopped();

        } finally {

            launchInProgress =
                    false;
        }
    }


    // ================================================================
    // OUTPUT READER
    // ================================================================

    private void startOutputReader(
            final Process process) {

        Thread outputThread =
                new Thread(
                        new Runnable() {

                            @Override
                            public void run() {

                                BufferedReader reader =
                                        null;

                                try {

                                    reader =
                                            new BufferedReader(
                                                    new InputStreamReader(
                                                            process.getInputStream()
                                                    )
                                            );


                                    String line;


                                    while (
                                            (line =
                                                    reader.readLine())
                                                    != null
                                    ) {

                                        Log.d(
                                                TAG,
                                                "[TORRSERVER] "
                                                        +
                                                line
                                        );
                                    }

                                } catch (Exception error) {

                                    Log.e(
                                            TAG,
                                            "Output reader error",
                                            error
                                    );

                                } finally {

                                    if (reader != null) {

                                        try {

                                            reader.close();

                                        } catch (
                                                Exception ignored
                                        ) {
                                        }
                                    }


                                    if (
                                            !isProcessAlive(
                                                    process
                                            )
                                    ) {

                                        synchronized (
                                                TorrServerService.class
                                        ) {

                                            if (
                                                    torrProcess
                                                            ==
                                                    process
                                            ) {

                                                torrProcess =
                                                        null;
                                            }
                                        }


                                        TorrServerManager
                                                .notifyProcessStopped();
                                    }
                                }
                            }
                        }
                );


        outputThread.setName(
                "StreamixTorrServerOutput"
        );

        outputThread.start();
    }


    // ================================================================
    // HEALTH CHECK
    // ================================================================

    private boolean waitForServerReady(
            Process process,
            long timeoutMs) {

        long startedAt =
                System.currentTimeMillis();


        while (
                System.currentTimeMillis()
                        -
                startedAt
                        <
                timeoutMs
        ) {

            if (
                    !isProcessAlive(
                            process
                    )
            ) {

                return false;
            }


            if (isHttpServerResponding()) {

                return true;
            }


            try {

                Thread.sleep(
                        250L
                );

            } catch (
                InterruptedException ignored
            ) {

                Thread.currentThread()
                        .interrupt();

                return false;
            }
        }


        return false;
    }


    private boolean isHttpServerResponding() {

        HttpURLConnection connection =
                null;


        try {

            URL url =
                    new URL(
                            TORRSERVER_HEALTH_URL
                    );


            connection =
                    (HttpURLConnection)
                            url.openConnection();


            connection.setConnectTimeout(
                    750
            );

            connection.setReadTimeout(
                    750
            );

            connection.setRequestMethod(
                    "GET"
            );


            int responseCode =
                    connection.getResponseCode();


            return responseCode >= 200
                    &&
            responseCode < 500;


        } catch (Exception ignored) {

            return false;


        } finally {

            if (connection != null) {

                connection.disconnect();
            }
        }
    }


    // ================================================================
    // STOP
    // ================================================================

    private synchronized void stopTorrServer() {

        Process process =
                torrProcess;


        if (process == null) {

            launchInProgress =
                    false;


            sendStatus(
                    "TorrServer is not running."
            );


            TorrServerManager
                    .notifyProcessStopped();

            return;
        }


        try {

            process.destroy();


            try {

                Thread.sleep(
                        350L
                );

            } catch (
                InterruptedException ignored
            ) {

                Thread.currentThread()
                        .interrupt();
            }


            if (
                    isProcessAlive(
                            process
                    )
            ) {

                if (
                        Build.VERSION.SDK_INT
                                >= Build.VERSION_CODES.O
                ) {

                    process.destroyForcibly();

                } else {

                    process.destroy();
                }
            }

        } catch (Exception error) {

            Log.e(
                    TAG,
                    "Stop error",
                    error
            );
        }


        synchronized (
                TorrServerService.class
        ) {

            if (
                    torrProcess
                            ==
                    process
            ) {

                torrProcess =
                        null;
            }
        }


        launchInProgress =
                false;


        TorrServerManager
                .notifyProcessStopped();


        sendStatus(
                "TorrServer stopped."
        );
    }


    // ================================================================
    // PROCESS HELPERS
    // ================================================================

    private boolean isProcessAlive() {

        return isProcessAlive(
                torrProcess
        );
    }


    private static boolean isProcessAlive(
            Process process) {

        if (process == null) {
            return false;
        }


        try {

            process.exitValue();

            return false;

        } catch (
                IllegalThreadStateException ignored
        ) {

            return true;
        }
    }


    private int getExitCodeSafe(
            Process process) {

        if (process == null) {
            return -999;
        }


        try {

            return process.exitValue();

        } catch (Exception ignored) {

            return -999;
        }
    }


    // ================================================================
    // STATUS BROADCAST
    // ================================================================

    private void sendStatus(
            String message) {

        Log.d(
                TAG,
                "STATUS: "
                        +
                message
        );


        Intent intent =
                new Intent(
                        ACTION_STATUS
                );


        intent.setPackage(
                getPackageName()
        );


        intent.putExtra(
                EXTRA_STATUS,
                message
        );


        sendBroadcast(
                intent
        );
    }


    // ================================================================
    // NOTIFICATION
    // ================================================================

    private void createNotificationChannel() {

        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.O
        ) {

            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL_ID,
                            "Streamix local streaming",
                            NotificationManager.IMPORTANCE_LOW
                    );


            channel.setDescription(
                    "Keeps the local Streamix streaming engine available."
            );


            NotificationManager manager =
                    getSystemService(
                            NotificationManager.class
                    );


            if (manager != null) {

                manager.createNotificationChannel(
                        channel
                );
            }
        }
    }


    private Notification createNotification(
            String text) {

        Intent launchIntent =
                getPackageManager()
                        .getLaunchIntentForPackage(
                                getPackageName()
                        );


        if (launchIntent == null) {

            launchIntent =
                    new Intent();
        }


        launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP
                        |
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        );


        int pendingFlags =
                PendingIntent.FLAG_UPDATE_CURRENT;


        if (
                Build.VERSION.SDK_INT
                        >= Build.VERSION_CODES.M
        ) {

            pendingFlags |=
                    PendingIntent.FLAG_IMMUTABLE;
        }


        PendingIntent pendingIntent =
                PendingIntent.getActivity(
                        this,
                        8090,
                        launchIntent,
                        pendingFlags
                );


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


        return builder
                .setSmallIcon(
                        R.drawable.ic_streamix_map
                )
                .setContentTitle(
                        "Streamix streaming engine"
                )
                .setContentText(
                        text
                )
                .setContentIntent(
                        pendingIntent
                )
                .setOngoing(
                        true
                )
                .setOnlyAlertOnce(
                        true
                )
                .setCategory(
                        Notification.CATEGORY_SERVICE
                )
                .build();
    }


    private void updateNotification(
            String text) {

        if (!foregroundActive) {
            return;
        }


        NotificationManager manager =
                (NotificationManager)
                        getSystemService(
                                NOTIFICATION_SERVICE
                        );


        if (manager == null) {
            return;
        }


        manager.notify(
                NOTIFICATION_ID,
                createNotification(
                        text
                )
        );
    }


    // ================================================================
    // DESTROY
    // ================================================================

    @Override
    public void onDestroy() {

        stopTorrServer();

        stopForegroundCompat();

        super.onDestroy();
    }


    // ================================================================
    // BIND
    // ================================================================

    @Override
    public IBinder onBind(
            Intent intent) {

        return null;
    }
}
