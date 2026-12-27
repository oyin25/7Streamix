package org.mayweb.streamix.torrent;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;

public final class TorrServerManager {

    private static final String TAG =
            "StreamixTorrServer";

    private static final Object LOCK =
            new Object();

    /*
     * Prevents repeated start requests during the same
     * Streamix application process.
     */
    private static volatile boolean startRequested =
            false;


    private TorrServerManager() {
    }


    // ================================================================
    // ENSURE TORRSERVER IS RUNNING
    // ================================================================

    public static void ensureRunning(
            Context context) {

        if (context == null) {
            return;
        }


        synchronized (LOCK) {

            if (startRequested) {
                return;
            }

            startRequested = true;
        }


        Context appContext =
                context.getApplicationContext();


        Intent intent =
                new Intent(
                        appContext,
                        TorrServerService.class
                );


        intent.setAction(
                TorrServerService.ACTION_START
        );


        try {

            if (
                    Build.VERSION.SDK_INT
                            >= Build.VERSION_CODES.O
            ) {

                appContext.startForegroundService(
                        intent
                );

            } else {

                appContext.startService(
                        intent
                );
            }

        } catch (Throwable error) {

            Log.w(
                    TAG,
                    "TorrServer start request rejected: "
                            + error.getClass().getName()
                            + ": "
                            + String.valueOf(
                                    error.getMessage()
                            ),
                    error
            );


            synchronized (LOCK) {

                startRequested = false;
            }
        }
    }


    // ================================================================
    // STOP TORRSERVER
    // ================================================================

    public static void stop(
            Context context) {

        if (context == null) {
            return;
        }


        Context appContext =
                context.getApplicationContext();


        Intent intent =
                new Intent(
                        appContext,
                        TorrServerService.class
                );


        /*
         * stopService() is safer than starting the Service again with an
         * ACTION_STOP command. Starting a Service only to stop it can itself
         * be rejected when Streamix is backgrounded on modern Android.
         *
         * TorrServerService.onDestroy() already destroys the native process.
         */
        try {

            appContext.stopService(
                    intent
            );

        } catch (Throwable error) {

            Log.w(
                    TAG,
                    "Unable to stop TorrServer service cleanly.",
                    error
            );
        }


        synchronized (LOCK) {

            startRequested = false;
        }
    }


    // ================================================================
    // PROCESS EXIT / START REJECTION CALLBACK
    // ================================================================

    public static void notifyProcessStopped() {

        synchronized (LOCK) {

            startRequested = false;
        }
    }


    // ================================================================
    // STATE
    // ================================================================

    public static boolean wasStartRequested() {

        return startRequested;
    }
}
