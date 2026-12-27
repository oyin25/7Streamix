package org.mayweb.streamix;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONArray;
import org.json.JSONObject;

public final class StreamixFcmManager {

    public static final String CHANNEL_ID =
        "streamix_recommendations";

    private static final String TAG =
        "StreamixFCM";

    private static final String DIAG_PREF =
        "streamix_fcm_diagnostics";

    private static final Handler MAIN =
        new Handler(Looper.getMainLooper());

    private static final long[] RETRY_DELAYS_MS =
        new long[] {
            5000L,
            15000L,
            45000L,
            120000L,
            600000L,
            1800000L
        };

    private StreamixFcmManager() {
    }

    public static void ensureNotificationChannel(
        Context context
    ) {
        if (
            context == null
            || Build.VERSION.SDK_INT
            < Build.VERSION_CODES.O
        ) {
            return;
        }

        try {
            Context app =
                context.getApplicationContext();

            NotificationManager manager =
                (NotificationManager)
                app.getSystemService(
                    Context.NOTIFICATION_SERVICE
                );

            if (manager == null) {
                Log.w(
                    TAG,
                    "[CHANNEL] NotificationManager unavailable."
                );
                return;
            }

            NotificationChannel existing =
                manager.getNotificationChannel(
                    CHANNEL_ID
                );

            if (existing == null) {
                NotificationChannel channel =
                    new NotificationChannel(
                        CHANNEL_ID,
                        "Streamix recommendations",
                        NotificationManager.IMPORTANCE_HIGH
                    );

                channel.setDescription(
                    "Recommendations, continue-watching updates and Streamix alerts."
                );

                channel.setShowBadge(true);

                manager.createNotificationChannel(
                    channel
                );

                Log.i(
                    TAG,
                    "[CHANNEL] Created: "
                    + CHANNEL_ID
                    + " importance=HIGH"
                );

            } else {
                /*
                 * Android does not allow an app to silently raise the
                 * importance of an already-created channel. Keep the viewer's
                 * existing channel settings and log the current level. A fresh
                 * install creates this channel at HIGH importance.
                 */
                Log.i(
                    TAG,
                    "[CHANNEL] Ready: "
                    + CHANNEL_ID
                    + " importance="
                    + existing.getImportance()
                );
            }

        } catch (Throwable error) {
            Log.e(
                TAG,
                "[CHANNEL] Failed to create notification channel.",
                error
            );
        }
    }

    public static void registerCurrentToken(
        Context context
    ) {
        lastStaleAttemptElapsed = android.os.SystemClock.elapsedRealtime();

        registerCurrentToken(
            context,
            0
        );
    }

    private static void registerCurrentToken(
        Context context,
        final int retryAttempt
    ) {
        if (context == null) {
            return;
        }

        final Context app =
            context.getApplicationContext();

        ensureNotificationChannel(
            app
        );

        Log.i(
            TAG,
            "[START] loggedIn="
            + StreamixSession.isLoggedIn(app)
            + " userId="
            + StreamixSession.getUserId(app)
            + " profileId="
            + StreamixSession.getSelectedProfileId(app)
            + " retry="
            + retryAttempt
        );

        saveDiagnostic(
            app,
            "last_stage",
            "start"
        );

        if (!StreamixSession.isLoggedIn(app)) {
            Log.i(
                TAG,
                "[SKIP] No authenticated Streamix session."
            );
            saveDiagnostic(
                app,
                "last_stage",
                "skipped_not_logged_in"
            );
            return;
        }

        try {
            FirebaseApp firebaseApp;

            try {
                firebaseApp =
                    FirebaseApp.getInstance();

            } catch (IllegalStateException notInitialized) {
                firebaseApp =
                    FirebaseApp.initializeApp(
                        app
                    );
            }

            if (firebaseApp == null) {
                Log.e(
                    TAG,
                    "[FIREBASE_CONFIG] Default Firebase app could not initialize. "
                    + "Check google-services.json / Google Services resources."
                );

                saveDiagnostic(
                    app,
                    "last_stage",
                    "firebase_config_missing"
                );
                return;
            }

            FirebaseMessaging messaging =
                FirebaseMessaging.getInstance();

            /*
             * Force-enable auto init in case an older build or manifest
             * disabled it. This setting persists across restarts.
             */
            messaging.setAutoInitEnabled(
                true
            );

            Log.i(
                TAG,
                "[TOKEN] Requesting current Firebase registration token..."
            );

            saveDiagnostic(
                app,
                "last_stage",
                "requesting_token"
            );

            /*
             * Sketchware projects can carry an older Firebase Messaging SDK
             * where FirebaseMessaging.getToken() does not exist at compile
             * time. Do NOT call getToken() directly here.
             *
             * requestFirebaseTokenCompat() supports both:
             *
             * 1) Modern Firebase:
             *      FirebaseMessaging.getToken()
             *
             * 2) Older Firebase used by many Sketchware projects:
             *      FirebaseInstanceId.getInstance().getInstanceId()
             *      or the older synchronous FirebaseInstanceId.getToken()
             *
             * Reflection keeps this source compatible with both generations.
             */
            requestFirebaseTokenCompat(
                app,
                messaging,
                retryAttempt
            );

        } catch (Throwable error) {
            Log.e(
                TAG,
                "[FIREBASE] Unable to initialize Firebase Messaging.",
                error
            );

            saveDiagnostic(
                app,
                "last_stage",
                "firebase_exception"
            );

            scheduleRetry(
                app,
                retryAttempt
            );
        }
    }

    @SuppressWarnings({
        "rawtypes",
        "unchecked"
    })
    private static void requestFirebaseTokenCompat(
        final Context app,
        final FirebaseMessaging messaging,
        final int retryAttempt
    ) {
        /*
         * FIRST: modern FirebaseMessaging.getToken().
         *
         * It is invoked reflectively so this Java file still compiles against
         * the older Firebase Messaging library currently present in Sketchware.
         */
        try {
            java.lang.reflect.Method modernGetToken =
                messaging
                .getClass()
                .getMethod(
                    "getToken"
                );

            Object modernResult =
                modernGetToken.invoke(
                    messaging
                );

            if (
                modernResult
                instanceof Task
            ) {
                Log.i(
                    TAG,
                    "[TOKEN] Using FirebaseMessaging.getToken() compatibility path."
                );

                ((Task) modernResult)
                .addOnCompleteListener(
                    new OnCompleteListener() {
                        @Override
                        public void onComplete(
                            Task task
                        ) {
                            handleFirebaseTokenTaskResult(
                                app,
                                task,
                                retryAttempt
                            );
                        }
                    }
                );

                return;
            }

        } catch (NoSuchMethodException unsupportedModernApi) {
            Log.i(
                TAG,
                "[TOKEN] FirebaseMessaging.getToken() not present; trying legacy FirebaseInstanceId."
            );

        } catch (Throwable error) {
            Log.w(
                TAG,
                "[TOKEN] Modern Firebase token API failed; trying legacy FirebaseInstanceId.",
                unwrapReflectionError(
                    error
                )
            );
        }


        /*
         * SECOND: older FirebaseInstanceId.getInstance().getInstanceId().
         *
         * This path is expected on older Firebase Messaging versions where
         * FirebaseMessaging.getToken() has not yet been introduced.
         */
        try {
            final Class<?> instanceIdClass =
                Class.forName(
                    "com.google.firebase.iid.FirebaseInstanceId"
                );

            java.lang.reflect.Method getInstance =
                instanceIdClass
                .getMethod(
                    "getInstance"
                );

            final Object instanceId =
                getInstance.invoke(
                    null
                );

            if (instanceId == null) {
                throw new Exception(
                    "FirebaseInstanceId.getInstance() returned null."
                );
            }

            try {
                java.lang.reflect.Method getInstanceId =
                    instanceIdClass
                    .getMethod(
                        "getInstanceId"
                    );

                Object legacyTask =
                    getInstanceId.invoke(
                        instanceId
                    );

                if (
                    legacyTask
                    instanceof Task
                ) {
                    Log.i(
                        TAG,
                        "[TOKEN] Using FirebaseInstanceId.getInstanceId() compatibility path."
                    );

                    ((Task) legacyTask)
                    .addOnCompleteListener(
                        new OnCompleteListener() {
                            @Override
                            public void onComplete(
                                Task task
                            ) {
                                if (
                                    task == null
                                    || !task.isSuccessful()
                                ) {
                                    Throwable cause =
                                        task != null
                                        ? task.getException()
                                        : null;

                                    handleFirebaseTokenFailure(
                                        app,
                                        retryAttempt,
                                        cause,
                                        "FirebaseInstanceId.getInstanceId() failed."
                                    );
                                    return;
                                }

                                Object result =
                                    task.getResult();

                                String token =
                                    extractTokenFromFirebaseResult(
                                        result
                                    );

                                handleFirebaseTokenValue(
                                    app,
                                    token,
                                    retryAttempt
                                );
                            }
                        }
                    );

                    return;
                }

            } catch (NoSuchMethodException noGetInstanceId) {
                Log.i(
                    TAG,
                    "[TOKEN] FirebaseInstanceId.getInstanceId() not present; trying legacy synchronous getToken()."
                );
            }


            /*
             * THIRD: very old FirebaseInstanceId.getToken().
             * Some legacy installations expose this synchronously.
             */
            try {
                java.lang.reflect.Method legacyGetToken =
                    instanceIdClass
                    .getMethod(
                        "getToken"
                    );

                Object tokenResult =
                    legacyGetToken.invoke(
                        instanceId
                    );

                String token =
                    tokenResult != null
                    ? String.valueOf(
                        tokenResult
                    )
                    : "";

                Log.i(
                    TAG,
                    "[TOKEN] Using FirebaseInstanceId.getToken() compatibility path."
                );

                handleFirebaseTokenValue(
                    app,
                    token,
                    retryAttempt
                );

                return;

            } catch (NoSuchMethodException noSimpleGetToken) {
                /*
                 * Last legacy API shape:
                 * getToken(String authorizedEntity, String scope)
                 */
                try {
                    String senderId =
                        FirebaseApp
                        .getInstance()
                        .getOptions()
                        .getGcmSenderId();

                    if (
                        senderId == null
                        || senderId.trim().isEmpty()
                    ) {
                        throw new Exception(
                            "Firebase sender ID is unavailable."
                        );
                    }

                    java.lang.reflect.Method scopedGetToken =
                        instanceIdClass
                        .getMethod(
                            "getToken",
                            String.class,
                            String.class
                        );

                    Object tokenResult =
                        scopedGetToken.invoke(
                            instanceId,
                            senderId.trim(),
                            "FCM"
                        );

                    String token =
                        tokenResult != null
                        ? String.valueOf(
                            tokenResult
                        )
                        : "";

                    Log.i(
                        TAG,
                        "[TOKEN] Using legacy FirebaseInstanceId.getToken(senderId, FCM) compatibility path."
                    );

                    handleFirebaseTokenValue(
                        app,
                        token,
                        retryAttempt
                    );

                    return;

                } catch (Throwable finalLegacyError) {
                    throw new Exception(
                        "No compatible Firebase token API is available.",
                        unwrapReflectionError(
                            finalLegacyError
                        )
                    );
                }
            }

        } catch (Throwable legacyError) {
            handleFirebaseTokenFailure(
                app,
                retryAttempt,
                unwrapReflectionError(
                    legacyError
                ),
                "Unable to obtain a Firebase messaging token."
            );
        }
    }


    @SuppressWarnings("rawtypes")
    private static void handleFirebaseTokenTaskResult(
        Context app,
        Task task,
        int retryAttempt
    ) {
        if (
            task == null
            || !task.isSuccessful()
        ) {
            Throwable cause =
                task != null
                ? task.getException()
                : null;

            handleFirebaseTokenFailure(
                app,
                retryAttempt,
                cause,
                "Firebase token request failed."
            );
            return;
        }

        Object result =
            task.getResult();

        String token =
            extractTokenFromFirebaseResult(
                result
            );

        handleFirebaseTokenValue(
            app,
            token,
            retryAttempt
        );
    }


    private static String extractTokenFromFirebaseResult(
        Object result
    ) {
        if (result == null) {
            return "";
        }

        if (result instanceof String) {
            return ((String) result).trim();
        }

        /*
         * FirebaseInstanceId.getInstanceId() returns an InstanceIdResult-like
         * object whose token is exposed by getToken().
         */
        try {
            java.lang.reflect.Method getToken =
                result
                .getClass()
                .getMethod(
                    "getToken"
                );

            Object token =
                getToken.invoke(
                    result
                );

            return token != null
                ? String.valueOf(
                    token
                ).trim()
                : "";

        } catch (Throwable ignored) {
            return "";
        }
    }


    private static void handleFirebaseTokenValue(
        Context app,
        String token,
        int retryAttempt
    ) {
        if (
            token == null
            || token.trim().isEmpty()
        ) {
            handleFirebaseTokenFailure(
                app,
                retryAttempt,
                null,
                "Firebase returned an empty messaging token."
            );
            return;
        }

        String cleanToken =
            token.trim();

        Log.i(
            TAG,
            "[TOKEN] Token acquired. length="
            + cleanToken.length()
        );

        saveDiagnostic(
            app,
            "last_stage",
            "token_acquired"
        );

        saveDiagnostic(
            app,
            "last_token_suffix",
            safeSuffix(cleanToken)
        );

        ensureProfileAndRegister(
            app,
            cleanToken,
            retryAttempt
        );
    }


    private static void handleFirebaseTokenFailure(
        Context app,
        int retryAttempt,
        Throwable cause,
        String message
    ) {
        Log.e(
            TAG,
            "[TOKEN] "
            + (
                message != null
                ? message
                : "Firebase token request failed."
            ),
            cause
        );

        saveDiagnostic(
            app,
            "last_stage",
            "token_failed"
        );

        scheduleRetry(
            app,
            retryAttempt
        );
    }


    private static Throwable unwrapReflectionError(
        Throwable error
    ) {
        if (
            error
            instanceof java.lang.reflect.InvocationTargetException
        ) {
            Throwable cause =
                ((java.lang.reflect.InvocationTargetException) error)
                .getCause();

            if (cause != null) {
                return cause;
            }
        }

        return error;
    }


    /**
     * Called from FirebaseMessagingService.onNewToken().
     */
    public static void registerToken(
        Context context,
        String token
    ) {
        if (
            context == null
            || token == null
            || token.trim().isEmpty()
        ) {
            return;
        }

        Context app =
            context.getApplicationContext();

        Log.i(
            TAG,
            "[TOKEN_REFRESH] New Firebase token received. length="
            + token.trim().length()
        );

        if (!StreamixSession.isLoggedIn(app)) {
            Log.i(
                TAG,
                "[TOKEN_REFRESH] User is logged out; registration deferred until login/startup."
            );
            return;
        }

        saveDiagnostic(
            app,
            "last_token_suffix",
            safeSuffix(token)
        );

        ensureProfileAndRegister(
            app,
            token.trim(),
            0
        );
    }

    private static void ensureProfileAndRegister(
        final Context app,
        final String token,
        final int retryAttempt
    ) {
        int profileId =
            StreamixSession.getSelectedProfileId(
                app
            );

        if (profileId > 0) {
            sendTokenToBackend(
                app,
                token,
                retryAttempt
            );
            return;
        }

        /*
         * Mobile auth can succeed even when the auth response does not contain
         * primary_profile. FCM requires X-Streamix-Profile-Id, so repair the
         * missing selected profile from GET /profiles before registering.
         */
        Log.i(
            TAG,
            "[PROFILE] No selected profile. Loading account profiles..."
        );

        saveDiagnostic(
            app,
            "last_stage",
            "loading_profile"
        );

        final StreamixAccountApiClient api =
            new StreamixAccountApiClient(
                app
            );

        api.getProfiles(
            new StreamixAccountApiClient.Callback<JSONObject>() {
                @Override
                public void onSuccess(
                    JSONObject result
                ) {
                    JSONObject profile =
                        choosePrimaryProfile(
                            result
                        );

                    if (profile == null) {
                        Log.e(
                            TAG,
                            "[PROFILE] Backend returned no usable profile. FCM cannot register yet."
                        );

                        saveDiagnostic(
                            app,
                            "last_stage",
                            "profile_missing"
                        );

                        api.shutdown();
                        scheduleRetry(
                            app,
                            retryAttempt
                        );
                        return;
                    }

                    StreamixSession.saveSelectedProfile(
                        app,
                        profile
                    );

                    int savedProfileId =
                        StreamixSession.getSelectedProfileId(
                            app
                        );

                    Log.i(
                        TAG,
                        "[PROFILE] Selected profile repaired. profileId="
                        + savedProfileId
                    );

                    api.shutdown();

                    if (savedProfileId <= 0) {
                        scheduleRetry(
                            app,
                            retryAttempt
                        );
                        return;
                    }

                    sendTokenToBackend(
                        app,
                        token,
                        retryAttempt
                    );
                }

                @Override
                public void onError(
                    String error
                ) {
                    Log.e(
                        TAG,
                        "[PROFILE] Unable to load profiles: "
                        + (
                            error != null
                            ? error
                            : "Unknown error"
                        )
                    );

                    saveDiagnostic(
                        app,
                        "last_stage",
                        "profile_load_failed"
                    );

                    api.shutdown();

                    scheduleRetry(
                        app,
                        retryAttempt
                    );
                }
            }
        );
    }

    private static void sendTokenToBackend(
        final Context app,
        final String token,
        final int retryAttempt
    ) {
        final int profileId =
            StreamixSession.getSelectedProfileId(
                app
            );

        final String deviceId =
            StreamixSession.getStableDeviceId(
                app
            );

        if (
            profileId <= 0
            || deviceId == null
            || deviceId.trim().isEmpty()
        ) {
            Log.e(
                TAG,
                "[BACKEND] Registration prerequisites missing. profileId="
                + profileId
                + " deviceIdPresent="
                + (
                    deviceId != null
                    && !deviceId.trim().isEmpty()
                )
            );

            scheduleRetry(
                app,
                retryAttempt
            );
            return;
        }

        final StreamixAccountApiClient api =
            new StreamixAccountApiClient(
                app
            );

        try {
            JSONObject body =
                new JSONObject();

            body.put(
                "fcm_token",
                token
            );

            body.put(
                "device_id",
                deviceId.trim()
            );

            body.put(
                "device_name",
                StreamixSession.getDeviceName()
            );

            /*
             * Exact supplied backend contract.
             */
            body.put(
                "platform",
                "android"
            );

            body.put(
                "device_type",
                "mobile"
            );

            body.put(
                "app_version",
                getAppVersion(
                    app
                )
            );

            Log.i(
                TAG,
                "[BACKEND] Registering token. profileId="
                + profileId
                + " deviceIdSuffix="
                + safeSuffix(
                    deviceId
                )
                + " appVersion="
                + getAppVersion(app)
            );

            saveDiagnostic(
                app,
                "last_stage",
                "posting_backend"
            );

            api.registerFcmToken(
                body,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(
                        JSONObject result
                    ) {
                        boolean status =
                            result == null
                            || !result.has("status")
                            || result.optBoolean(
                                "status",
                                true
                            );

                        Log.i(
                            TAG,
                            "[SUCCESS] Notification device registered. "
                            + "profileId="
                            + profileId
                            + " status="
                            + status
                        );

                        saveDiagnostic(
                            app,
                            "last_stage",
                            "success"
                        );

                        saveDiagnostic(
                            app,
                            "last_profile_id",
                            String.valueOf(
                                profileId
                            )
                        );

                        saveDiagnostic(
                            app,
                            "last_success_at",
                            String.valueOf(
                                System.currentTimeMillis()
                            )
                        );

                        api.shutdown();
                    }

                    @Override
                    public void onError(
                        String error
                    ) {
                        Log.e(
                            TAG,
                            "[BACKEND] Registration failed: "
                            + (
                                error != null
                                ? error
                                : "Unknown error"
                            )
                        );

                        saveDiagnostic(
                            app,
                            "last_stage",
                            "backend_failed"
                        );

                        saveDiagnostic(
                            app,
                            "last_error",
                            error != null
                            ? error
                            : "Unknown error"
                        );

                        api.shutdown();

                        /*
                         * Crucially, registerFcmToken() does not clear the
                         * Streamix login session on an FCM error.
                         */
                        scheduleRetry(
                            app,
                            retryAttempt
                        );
                    }
                }
            );

        } catch (Exception error) {
            api.shutdown();

            Log.e(
                TAG,
                "[BACKEND] Unable to build registration payload.",
                error
            );

            scheduleRetry(
                app,
                retryAttempt
            );
        }
    }

    private static JSONObject choosePrimaryProfile(
        JSONObject root
    ) {
        JSONArray profiles =
            findProfilesArray(
                root
            );

        if (
            profiles == null
            || profiles.length() == 0
        ) {
            JSONObject direct =
                root != null
                ? root.optJSONObject(
                    "primary_profile"
                )
                : null;

            if (direct != null) {
                return direct;
            }

            JSONObject data =
                root != null
                ? root.optJSONObject(
                    "data"
                )
                : null;

            return data != null
                ? data.optJSONObject(
                    "primary_profile"
                )
                : null;
        }

        JSONObject first =
            null;

        for (
            int i = 0;
            i < profiles.length();
            i++
        ) {
            JSONObject profile =
                profiles.optJSONObject(
                    i
                );

            if (profile == null) {
                continue;
            }

            int id =
                profile.optInt(
                    "id",
                    profile.optInt(
                        "profile_id",
                        0
                    )
                );

            if (id <= 0) {
                continue;
            }

            if (first == null) {
                first = profile;
            }

            if (
                profile.optBoolean(
                    "is_primary",
                    false
                )
                || profile.optBoolean(
                    "primary",
                    false
                )
            ) {
                return profile;
            }
        }

        return first;
    }

    private static JSONArray findProfilesArray(
        JSONObject root
    ) {
        if (root == null) {
            return null;
        }

        JSONArray array =
            root.optJSONArray(
                "profiles"
            );

        if (array != null) {
            return array;
        }

        array =
            root.optJSONArray(
                "results"
            );

        if (array != null) {
            return array;
        }

        Object dataValue =
            root.opt(
                "data"
            );

        if (dataValue instanceof JSONArray) {
            return (JSONArray)
                dataValue;
        }

        if (dataValue instanceof JSONObject) {
            JSONObject data =
                (JSONObject)
                dataValue;

            array =
                data.optJSONArray(
                    "profiles"
                );

            if (array != null) {
                return array;
            }

            return data.optJSONArray(
                "results"
            );
        }

        return null;
    }

    private static void scheduleRetry(
        final Context app,
        final int retryAttempt
    ) {
        if (
            retryAttempt < 0
            || retryAttempt >= RETRY_DELAYS_MS.length
        ) {
            Log.e(
                TAG,
                "[RETRY] Registration retries exhausted."
            );
            return;
        }

        final int nextAttempt =
            retryAttempt + 1;

        long delay =
            RETRY_DELAYS_MS[
                retryAttempt
            ];

        Log.i(
            TAG,
            "[RETRY] Scheduling attempt "
            + nextAttempt
            + " in "
            + delay
            + " ms."
        );

        MAIN.postDelayed(
            new Runnable() {
                @Override
                public void run() {
                    if (
                        StreamixSession.isLoggedIn(
                            app
                        )
                    ) {
                        registerCurrentToken(
                            app,
                            nextAttempt
                        );
                    }
                }
            },
            delay
        );
    }

    private static String getAppVersion(
        Context context
    ) {
        try {
            @SuppressWarnings("deprecation")
            PackageInfo info =
                context
                .getPackageManager()
                .getPackageInfo(
                    context.getPackageName(),
                    0
                );

            if (
                info.versionName != null
                && !info.versionName.trim().isEmpty()
            ) {
                return info.versionName.trim();
            }

            if (
                Build.VERSION.SDK_INT
                >= 28
            ) {
                return String.valueOf(
                    info.getLongVersionCode()
                );
            }

            @SuppressWarnings("deprecation")
            int versionCode =
                info.versionCode;

            return String.valueOf(
                versionCode
            );

        } catch (Exception ignored) {
            return "";
        }
    }

    private static String safeSuffix(
        String value
    ) {
        if (value == null) {
            return "none";
        }

        String clean =
            value.trim();

        if (clean.length() <= 6) {
            return clean;
        }

        return clean.substring(
            clean.length() - 6
        );
    }


    // ============================================================
    // DIAGNOSTICS  (Settings > Developer > Notification diagnostics)
    // ============================================================

    private static final long STALE_AFTER_MS = 24L * 60L * 60L * 1000L;
    private static final long MIN_ATTEMPT_GAP_MS = 15L * 60L * 1000L;
    private static final int MAX_RECENT_MESSAGES = 8;
    private static final int TEST_NOTIFICATION_ID = 940001;

    private static long lastStaleAttemptElapsed = 0L;

    private static SharedPreferences diagPrefs(Context context) {
        return context
            .getApplicationContext()
            .getSharedPreferences(
                DIAG_PREF,
                Context.MODE_PRIVATE
            );
    }

    /**
     * Registration used to happen only when MainActivity was created. If the
     * phone/TV was offline then, or the app stayed open for days, the server
     * kept an old or missing token. Call this from MainActivity.onResume():
     * it re-registers when the last success is older than 24 h, failed, or was
     * for a different profile (throttled to once per 15 minutes).
     */
    public static void registerIfStale(Context context) {
        if (context == null) {
            return;
        }

        Context app = context.getApplicationContext();

        if (!StreamixSession.isLoggedIn(app)) {
            return;
        }

        SharedPreferences p = diagPrefs(app);

        long lastSuccess = 0L;
        try {
            lastSuccess = Long.parseLong(
                p.getString("last_success_at", "0")
            );
        } catch (Throwable ignored) {
        }

        boolean succeeded =
            "success".equals(p.getString("last_stage", ""));

        boolean sameProfile =
            String.valueOf(StreamixSession.getSelectedProfileId(app))
            .equals(p.getString("last_profile_id", ""));

        boolean fresh =
            System.currentTimeMillis() - lastSuccess < STALE_AFTER_MS;

        if (succeeded && sameProfile && fresh) {
            return;
        }

        long now = android.os.SystemClock.elapsedRealtime();

        if (
            lastStaleAttemptElapsed != 0L
            && now - lastStaleAttemptElapsed < MIN_ATTEMPT_GAP_MS
        ) {
            return;
        }

        Log.i(
            TAG,
            "[STALE] Re-registering. succeeded=" + succeeded
            + " sameProfile=" + sameProfile
            + " fresh=" + fresh
        );

        registerCurrentToken(app);
    }

    /** Keeps the last few pushes this device received, for the diagnostics screen. */
    public static void recordMessage(
        Context context,
        String messageId,
        String campaignId,
        String outcome
    ) {
        if (context == null) {
            return;
        }

        try {
            SharedPreferences p = diagPrefs(context);

            JSONArray old;
            try {
                old = new JSONArray(p.getString("recent_messages", "[]"));
            } catch (Throwable ignored) {
                old = new JSONArray();
            }

            JSONArray next = new JSONArray();
            for (int i = Math.max(0, old.length() - (MAX_RECENT_MESSAGES - 1)); i < old.length(); i++) {
                next.put(old.get(i));
            }

            JSONObject entry = new JSONObject();
            entry.put("t", System.currentTimeMillis());
            entry.put("id", messageId != null ? messageId : "");
            entry.put("campaign", campaignId != null ? campaignId : "");
            entry.put("outcome", outcome != null ? outcome : "");
            next.put(entry);

            p.edit().putString("recent_messages", next.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    /** @return "" if Android should display our notifications, else a short reason. */
    public static String displayBlocker(Context context) {
        try {
            Context app = context.getApplicationContext();

            if (
                Build.VERSION.SDK_INT >= 33
                && app.checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return "permission";
            }

            if (
                !androidx.core.app.NotificationManagerCompat
                .from(app)
                .areNotificationsEnabled()
            ) {
                return "notifications_off";
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationManager manager =
                    (NotificationManager) app.getSystemService(
                        Context.NOTIFICATION_SERVICE
                    );

                if (manager != null) {
                    NotificationChannel channel =
                        manager.getNotificationChannel(CHANNEL_ID);

                    if (
                        channel != null
                        && channel.getImportance()
                        == NotificationManager.IMPORTANCE_NONE
                    ) {
                        return "channel_off";
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        return "";
    }

    private static String describeBlocker(String blocker) {
        if ("permission".equals(blocker)) {
            return "Android notification permission is DENIED for Streamix.";
        }
        if ("notifications_off".equals(blocker)) {
            return "Notifications for Streamix are switched OFF in Android settings.";
        }
        if ("channel_off".equals(blocker)) {
            return "The \"Streamix recommendations\" channel is switched OFF in Android settings.";
        }
        return "";
    }

    private static String formatTime(long millis) {
        if (millis <= 0L) {
            return "never";
        }
        return java.text.DateFormat
            .getDateTimeInstance(
                java.text.DateFormat.MEDIUM,
                java.text.DateFormat.SHORT
            )
            .format(new java.util.Date(millis));
    }

    public static String buildDiagnosticsReport(Context context) {
        Context app = context.getApplicationContext();
        SharedPreferences p = diagPrefs(app);
        StringBuilder sb = new StringBuilder();

        boolean tv = false;
        try {
            tv = org.mayweb.streamix.remote.StreamixRemoteManager.isTvDevice(app);
        } catch (Throwable ignored) {
        }

        int profileId = StreamixSession.getSelectedProfileId(app);
        boolean loggedIn = StreamixSession.isLoggedIn(app);

        sb.append("THIS DEVICE\n");
        sb.append("Signed in: ").append(loggedIn ? "yes" : "NO").append('\n');
        sb.append("Profile id: ").append(profileId).append('\n');
        sb.append("Type: ").append(tv ? "Android TV" : "Phone / tablet");
        sb.append(" (sent to the server as \"mobile\")\n\n");

        String blocker = displayBlocker(app);

        sb.append("ANDROID SETTINGS\n");
        if (Build.VERSION.SDK_INT >= 33) {
            boolean granted =
                app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
            sb.append("Notification permission: ")
                .append(granted ? "granted" : "DENIED").append('\n');
        }
        sb.append("Notifications enabled: ")
            .append(androidx.core.app.NotificationManagerCompat.from(app).areNotificationsEnabled()
                ? "yes" : "NO").append('\n');

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                NotificationManager manager =
                    (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
                NotificationChannel channel =
                    manager != null ? manager.getNotificationChannel(CHANNEL_ID) : null;
                sb.append("Channel importance: ")
                    .append(channel == null ? "not created yet" : String.valueOf(channel.getImportance()))
                    .append(" (4 = high, 3 = default, 0 = OFF)\n");
            } catch (Throwable ignored) {
            }
        }

        try {
            android.os.PowerManager pm =
                (android.os.PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                sb.append("Battery optimisation: ")
                    .append(pm.isIgnoringBatteryOptimizations(app.getPackageName())
                        ? "Streamix is exempt"
                        : "applies to Streamix (can delay pushes on some phones)")
                    .append('\n');
            }
        } catch (Throwable ignored) {
        }

        try {
            android.app.ActivityManager am =
                (android.app.ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                sb.append("Background restricted: ")
                    .append(am.isBackgroundRestricted() ? "YES" : "no").append('\n');
            }
        } catch (Throwable ignored) {
        }

        long lastSuccess = 0L;
        try {
            lastSuccess = Long.parseLong(p.getString("last_success_at", "0"));
        } catch (Throwable ignored) {
        }

        String stage = p.getString("last_stage", "(never attempted)");
        String registeredProfile = p.getString("last_profile_id", "");

        sb.append("\nREGISTRATION WITH THE SERVER\n");
        sb.append("Last result: ").append(stage).append('\n');
        sb.append("Last success: ").append(formatTime(lastSuccess)).append('\n');
        sb.append("Registered for profile: ")
            .append(registeredProfile.isEmpty() ? "-" : registeredProfile).append('\n');
        sb.append("Token ends with: ")
            .append(p.getString("last_token_suffix", "-")).append('\n');

        String lastError = p.getString("last_error", "");
        if (!lastError.isEmpty() && !"success".equals(stage)) {
            sb.append("Last error: ").append(lastError).append('\n');
        }

        sb.append("\nPUSHES THAT REACHED THIS DEVICE\n");
        try {
            JSONArray recent = new JSONArray(p.getString("recent_messages", "[]"));
            if (recent.length() == 0) {
                sb.append("(none recorded yet)\n");
            }
            for (int i = recent.length() - 1; i >= 0; i--) {
                JSONObject e = recent.getJSONObject(i);
                sb.append(formatTime(e.optLong("t", 0L)))
                    .append("  ").append(e.optString("outcome", ""));
                String campaign = e.optString("campaign", "");
                if (!campaign.isEmpty()) {
                    sb.append("  campaign ").append(campaign);
                }
                sb.append('\n');
            }
        } catch (Throwable ignored) {
            sb.append("(unreadable)\n");
        }

        sb.append("\nRESULT\n");
        if (!loggedIn) {
            sb.append("Not signed in, so this device cannot receive account notifications.");
        } else if (!blocker.isEmpty()) {
            sb.append(describeBlocker(blocker))
                .append(" Pushes may arrive but Android will hide them. Fix it in system settings.");
        } else if (!"success".equals(stage)) {
            sb.append("This device is NOT registered with the server, so admin pushes cannot reach it. ")
                .append("Tap Re-register device.");
        } else if (!String.valueOf(profileId).equals(registeredProfile)) {
            sb.append("The server has this device under a different profile. ")
                .append("Tap Re-register device.");
        } else {
            sb.append("App side looks fine. If a push is missing here and nothing is listed above, ")
                .append("it never reached this device: check the admin side (target user/profile, ")
                .append("the token ending shown above, FCM response, message priority).");
        }

        sb.append("\n\nNote: pushes shown directly by Google Play services while the app is closed ")
            .append("are not logged above.");

        return sb.toString();
    }

    /** Posts a local notification: proves Android will display Streamix notifications. */
    public static boolean showTestNotification(Context context) {
        try {
            Context app = context.getApplicationContext();
            ensureNotificationChannel(app);

            String blocker = displayBlocker(app);
            if (!blocker.isEmpty()) {
                return false;
            }

            androidx.core.app.NotificationCompat.Builder builder =
                new androidx.core.app.NotificationCompat.Builder(app, CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("Streamix test notification")
                    .setContentText("If you can see this, Android can show Streamix notifications.")
                    .setAutoCancel(true)
                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH);

            androidx.core.app.NotificationManagerCompat
                .from(app)
                .notify(TEST_NOTIFICATION_ID, builder.build());
            return true;
        } catch (Throwable error) {
            Log.w(TAG, "Test notification failed", error);
            return false;
        }
    }

    public static void showDiagnosticsDialog(final android.app.Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }

        new android.app.AlertDialog.Builder(activity)
            .setTitle("Notification diagnostics")
            .setMessage(buildDiagnosticsReport(activity))
            .setPositiveButton(
                "Re-register device",
                new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        registerCurrentToken(activity);
                        android.widget.Toast.makeText(
                            activity,
                            "Registering. Open diagnostics again in a few seconds.",
                            android.widget.Toast.LENGTH_LONG
                        ).show();
                    }
                }
            )
            .setNeutralButton(
                "Test notification",
                new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        boolean shown = showTestNotification(activity);
                        android.widget.Toast.makeText(
                            activity,
                            shown
                                ? "Test notification sent. Check your notification shade."
                                : "Android is blocking Streamix notifications. See the diagnostics.",
                            android.widget.Toast.LENGTH_LONG
                        ).show();
                    }
                }
            )
            .setNegativeButton("Close", null)
            .show();
    }

    private static void saveDiagnostic(
        Context context,
        String key,
        String value
    ) {
        try {
            SharedPreferences prefs =
                context
                .getApplicationContext()
                .getSharedPreferences(
                    DIAG_PREF,
                    Context.MODE_PRIVATE
                );

            prefs.edit()
                .putString(
                    key,
                    value != null
                    ? value
                    : ""
                )
                .apply();

        } catch (Throwable ignored) {
        }
    }
}
