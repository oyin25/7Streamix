package org.mayweb.streamix;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.Application;
import android.app.DownloadManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.UiModeManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONObject;
import org.mayweb.streamix.settings.StreamixSettings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Streamix self-update controller.
 *
 * Flow:
 * 1. initialize() registers foreground Activity tracking, repairs persisted
 *    updater state, schedules periodic checks and performs a due startup check.
 * 2. JobScheduler checks the backend periodically when automatic updates are on.
 * 3. DownloadManager owns the APK transfer.
 * 4. The completed APK is verified only by SHA-256 and versionName.
 * 5. If Streamix is visible, a ready-to-install dialog is shown. If Streamix
 *    is backgrounded, a notification is posted and the dialog is shown on the
 *    next Activity resume.
 * 6. Android's package installer remains the final installation authority.
 */
public final class StreamixUpdateManager {

    public static final String CONFIG_URL =
            "https://api.streamix-app.online/api/v1/app/config";

    public static final String CHANNEL_ID =
            "streamix_updates";

    public static final int UPDATE_NOTIFICATION_ID =
            8412;

    public static final int PERIODIC_JOB_ID =
            8411;

    private static final long PERIODIC_INTERVAL_MS =
            6L * 60L * 60L * 1000L;

    private static final long PERIODIC_FLEX_MS =
            60L * 60L * 1000L;

    private static final long STARTUP_CHECK_MIN_INTERVAL_MS =
            6L * 60L * 60L * 1000L;

    private static final long READY_DIALOG_SNOOZE_MS =
            4L * 60L * 60L * 1000L;

    private static final int CONNECT_TIMEOUT_MS =
            10000;

    private static final int READ_TIMEOUT_MS =
            12000;

    private static final String PREFS =
            "streamix_update_state_v1";

    private static final String K_STATUS =
            "status";

    private static final String K_LAST_CHECK_MS =
            "last_check_ms";

    private static final String K_LAST_ERROR =
            "last_error";

    private static final String K_LATEST_VERSION_NAME =
            "latest_version_name";

    private static final String K_LATEST_VERSION_CODE =
            "latest_version_code";

    private static final String K_MIN_VERSION_CODE =
            "minimum_version_code";

    private static final String K_MIN_VERSION_NAME =
            "minimum_version_name";

    private static final String K_FORCE_UPDATE =
            "force_update";

    private static final String K_APK_URL =
            "apk_url";

    private static final String K_APK_SHA256 =
            "apk_sha256";

    private static final String K_APK_SIZE =
            "apk_size_bytes";

    private static final String K_RELEASE_NOTES =
            "release_notes";

    private static final String K_PUBLISHED_AT =
            "published_at";

    private static final String K_DOWNLOAD_ID =
            "download_id";

    private static final String K_DOWNLOAD_FILE =
            "download_file";

    private static final String K_DOWNLOAD_VERSION_CODE =
            "download_version_code";

    private static final String K_DOWNLOAD_VERSION_NAME =
            "download_version_name";

    private static final String K_READY_DIALOG_SNOOZE_UNTIL_MS =
            "ready_dialog_snooze_until_ms";

    public static final String STATUS_IDLE =
            "idle";

    public static final String STATUS_CHECKING =
            "checking";

    public static final String STATUS_UP_TO_DATE =
            "up_to_date";

    public static final String STATUS_AVAILABLE =
            "available";

    public static final String STATUS_DOWNLOADING =
            "downloading";

    public static final String STATUS_READY =
            "ready";

    public static final String STATUS_ERROR =
            "error";

    private static final String TAG =
            "StreamixUpdater";

    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor();

    private static final Handler MAIN =
            new Handler(Looper.getMainLooper());

    private static final Object LIFECYCLE_LOCK =
            new Object();

    private static boolean lifecycleRegistered =
            false;

    private static WeakReference<Activity> foregroundActivity =
            new WeakReference<Activity>(null);

    private static boolean readyDialogShowing =
            false;

    private StreamixUpdateManager() {
    }

    public interface Callback {
        void onComplete(Result result);
    }

    public static final class Result {

        public final boolean success;
        public final boolean updateAvailable;
        public final boolean downloadStarted;
        public final boolean updateReady;
        public final String message;
        public final String versionName;
        public final long versionCode;

        Result(
                boolean success,
                boolean updateAvailable,
                boolean downloadStarted,
                boolean updateReady,
                String message,
                String versionName,
                long versionCode) {

            this.success = success;
            this.updateAvailable = updateAvailable;
            this.downloadStarted = downloadStarted;
            this.updateReady = updateReady;
            this.message = message == null ? "" : message;
            this.versionName = versionName == null ? "" : versionName;
            this.versionCode = versionCode;
        }
    }

    private static final class UpdateInfo {
        String packageName = "";
        String versionName = "";
        long versionCode = 0L;
        String minimumVersionName = "";
        long minimumVersionCode = 0L;
        boolean forceUpdate = false;
        String apkUrl = "";
        String sha256 = "";
        long apkSize = 0L;
        String releaseNotes = "";
        String publishedAt = "";
    }

    // ============================================================
    // INITIALIZATION / FOREGROUND TRACKING
    // ============================================================

    public static void initialize(Context context) {
        if (context == null) {
            return;
        }

        Context app = context.getApplicationContext();

        registerActivityTracking(app);
        cleanupAlreadyInstalledDownload(app);
        recoverPersistedDownloadAsync(app);
        schedulePeriodicCheck(app);
        checkIfDueInBackground(app);
    }

    private static void registerActivityTracking(Context context) {
        if (!(context instanceof Application)) {
            return;
        }

        synchronized (LIFECYCLE_LOCK) {
            if (lifecycleRegistered) {
                return;
            }

            final Application application = (Application) context;

            application.registerActivityLifecycleCallbacks(
                    new Application.ActivityLifecycleCallbacks() {
                        @Override
                        public void onActivityCreated(Activity activity, Bundle state) {
                        }

                        @Override
                        public void onActivityStarted(Activity activity) {
                        }

                        @Override
                        public void onActivityResumed(Activity activity) {
                            foregroundActivity =
                                    new WeakReference<Activity>(activity);

                            if (shouldOfferReadyDialogIn(activity)) {
                                maybeShowReadyDialog(activity);
                            }
                        }

                        @Override
                        public void onActivityPaused(Activity activity) {
                            Activity current = foregroundActivity.get();
                            if (current == activity) {
                                foregroundActivity =
                                        new WeakReference<Activity>(null);
                            }
                        }

                        @Override
                        public void onActivityStopped(Activity activity) {
                        }

                        @Override
                        public void onActivitySaveInstanceState(Activity activity, Bundle state) {
                        }

                        @Override
                        public void onActivityDestroyed(Activity activity) {
                            Activity current = foregroundActivity.get();
                            if (current == activity) {
                                foregroundActivity =
                                        new WeakReference<Activity>(null);
                            }
                        }
                    }
            );

            lifecycleRegistered = true;
        }
    }

    private static boolean shouldOfferReadyDialogIn(Activity activity) {
        if (activity == null || activity instanceof StreamixUpdateInstallActivity) {
            return false;
        }

        if (activity.isFinishing()) {
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
                && activity.isDestroyed()) {
            return false;
        }

        /*
         * Avoid interrupting the launcher/splash transition. The next real
         * Activity resume will offer the update.
         */
        return !"SplashActivity".equals(activity.getClass().getSimpleName());
    }

    // ============================================================
    // SCHEDULING
    // ============================================================

    public static void schedulePeriodicCheck(Context context) {
        if (context == null) {
            return;
        }

        Context app = context.getApplicationContext();

        JobScheduler scheduler =
                (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);

        if (scheduler == null) {
            return;
        }

        if (!StreamixSettings.isAutomaticUpdatesEnabled(app)) {
            scheduler.cancel(PERIODIC_JOB_ID);
            return;
        }

        JobInfo.Builder builder =
                new JobInfo.Builder(
                        PERIODIC_JOB_ID,
                        new ComponentName(app, StreamixUpdateJobService.class)
                );

        builder.setRequiredNetworkType(
                StreamixSettings.isUpdateWifiOnly(app)
                        ? JobInfo.NETWORK_TYPE_UNMETERED
                        : JobInfo.NETWORK_TYPE_ANY
        );

        builder.setPersisted(true);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            builder.setPeriodic(
                    PERIODIC_INTERVAL_MS,
                    PERIODIC_FLEX_MS
            );
        } else {
            builder.setPeriodic(PERIODIC_INTERVAL_MS);
        }

        try {
            int result = scheduler.schedule(builder.build());
            if (result != JobScheduler.RESULT_SUCCESS) {
                Log.w(TAG, "Periodic update job was not accepted by JobScheduler.");
            }
        } catch (Throwable error) {
            Log.w(TAG, "Unable to schedule periodic update check.", error);
        }
    }

    public static void cancelPeriodicCheck(Context context) {
        if (context == null) {
            return;
        }

        JobScheduler scheduler =
                (JobScheduler) context
                        .getApplicationContext()
                        .getSystemService(Context.JOB_SCHEDULER_SERVICE);

        if (scheduler != null) {
            scheduler.cancel(PERIODIC_JOB_ID);
        }
    }

    public static void checkIfDueInBackground(final Context context) {
        if (context == null
                || !StreamixSettings.isAutomaticUpdatesEnabled(context)) {
            return;
        }

        long last = state(context).getLong(K_LAST_CHECK_MS, 0L);
        long now = System.currentTimeMillis();

        if (last > 0L && now - last < STARTUP_CHECK_MIN_INTERVAL_MS) {
            return;
        }

        checkForUpdates(context, false, null);
    }

    public static void runScheduledCheck(
            final Context context,
            final Runnable finished) {

        if (context == null
                || !StreamixSettings.isAutomaticUpdatesEnabled(context)) {
            runSafely(finished);
            return;
        }

        checkForUpdates(
                context,
                false,
                new Callback() {
                    @Override
                    public void onComplete(Result result) {
                        runSafely(finished);
                    }
                }
        );
    }

    // ============================================================
    // UPDATE CHECK
    // ============================================================

    public static void checkForUpdates(
            final Context context,
            final boolean userInitiated,
            final Callback callback) {

        if (context == null) {
            postResult(
                    callback,
                    new Result(
                            false,
                            false,
                            false,
                            false,
                            "Context unavailable.",
                            "",
                            0L
                    )
            );
            return;
        }

        final Context app = context.getApplicationContext();

        /*
         * Never destroy a valid READY/DOWNLOADING state just to display
         * "Checking". The previous implementation did that, which could make
         * a periodic check re-download an APK that was already ready.
         */
        String existingStatus = getStatus(app);
        if (!STATUS_READY.equals(existingStatus)
                && !STATUS_DOWNLOADING.equals(existingStatus)) {
            setStatus(app, STATUS_CHECKING, "");
        }

        EXECUTOR.execute(
                new Runnable() {
                    @Override
                    public void run() {
                        Result result;

                        try {
                            UpdateInfo info = fetchUpdateInfo();

                            validateMetadata(app, info);
                            saveLatestInfo(app, info);

                            state(app)
                                    .edit()
                                    .putLong(K_LAST_CHECK_MS, System.currentTimeMillis())
                                    .apply();

                            String installedVersionName =
                                    getInstalledVersionName(app);

                            /*
                             * Streamix self-update identity is versionName-based.
                             * This is intentional for the Sketchware build flow,
                             * where versionCode may remain unchanged between
                             * directly distributed APK releases.
                             */
                            if (compareVersionNames(
                                    info.versionName,
                                    installedVersionName
                            ) <= 0) {
                                cleanupAlreadyInstalledDownload(app);
                                setStatus(app, STATUS_UP_TO_DATE, "");

                                result = new Result(
                                        true,
                                        false,
                                        false,
                                        false,
                                        "Streamix is up to date.",
                                        info.versionName,
                                        info.versionCode
                                );

                            } else {
                                /*
                                 * A verified APK file is the source of truth once a
                                 * download has finished. DownloadManager rows are only
                                 * transfer state and may disappear on some phones.
                                 *
                                 * First recover the deterministic local APK directly
                                 * from disk using the latest backend SHA-256/versionName.
                                 */
                                boolean localReady =
                                        recoverVerifiedLocalApkForVersion(
                                                app,
                                                info
                                        );

                                if (!localReady) {
                                    /*
                                     * Compatibility/recovery path for a transfer that
                                     * completed but has not yet been promoted to READY.
                                     */
                                    recoverCompletedDownloadForVersion(
                                            app,
                                            info.versionName
                                    );
                                }

                                if (isReadyForVersion(app, info.versionName)) {
                                    setStatus(app, STATUS_READY, "");
                                    showReadySurfaces(app);

                                    result = new Result(
                                            true,
                                            true,
                                            false,
                                            true,
                                            "Streamix "
                                                    + info.versionName
                                                    + " is ready to install.",
                                            info.versionName,
                                            info.versionCode
                                    );

                                } else {
                                    boolean shouldDownload =
                                            userInitiated
                                                    || StreamixSettings.isAutomaticUpdatesEnabled(app);

                                    if (shouldDownload) {
                                        long downloadId = enqueueDownload(app, info);

                                        if (downloadId <= 0L) {
                                            throw new Exception(
                                                    "Unable to start the update download."
                                            );
                                        }

                                        result = new Result(
                                                true,
                                                true,
                                                true,
                                                false,
                                                "Downloading Streamix "
                                                        + info.versionName
                                                        + " in the background.",
                                                info.versionName,
                                                info.versionCode
                                        );

                                    } else {
                                        setStatus(app, STATUS_AVAILABLE, "");

                                        result = new Result(
                                                true,
                                                true,
                                                false,
                                                false,
                                                "Streamix "
                                                        + info.versionName
                                                        + " is available.",
                                                info.versionName,
                                                info.versionCode
                                        );
                                    }
                                }
                            }

                        } catch (Throwable error) {
                            String message = safeMessage(
                                    error,
                                    "Unable to check for updates."
                            );

                            /*
                             * Do not erase an active/ready transfer merely because
                             * a metadata refresh failed.
                             */
                            String status = getStatus(app);
                            if (!STATUS_READY.equals(status)
                                    && !STATUS_DOWNLOADING.equals(status)) {
                                setStatus(app, STATUS_ERROR, message);
                            } else {
                                state(app)
                                        .edit()
                                        .putString(K_LAST_ERROR, message)
                                        .apply();
                            }

                            result = new Result(
                                    false,
                                    false,
                                    false,
                                    isUpdateReady(app),
                                    message,
                                    "",
                                    0L
                            );
                        }

                        postResult(callback, result);
                    }
                }
        );
    }

    private static UpdateInfo fetchUpdateInfo() throws Exception {
        HttpURLConnection connection = null;
        InputStream input = null;

        try {
            URL url = new URL(CONFIG_URL);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty(
                    "User-Agent",
                    "Streamix-Android-Updater/2.0"
            );
            connection.connect();

            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception(
                        "Update service returned HTTP " + code + "."
                );
            }

            input = connection.getInputStream();
            String raw = readText(input);

            JSONObject root = new JSONObject(raw);
            JSONObject nested = root.optJSONObject("data");
            JSONObject data = nested == null ? root : nested;

            UpdateInfo info = new UpdateInfo();

            info.packageName = clean(
                    data.optString(
                            "package_name",
                            "org.mayweb.streamix"
                    )
            );

            info.versionName = clean(
                    data.optString(
                            "latest_version",
                            data.optString("version_name", "")
                    )
            );

            info.versionCode = optLong(
                    data,
                    "latest_version_code",
                    optLong(data, "version_code", 0L)
            );

            info.minimumVersionName = clean(
                    data.optString("minimum_supported_version", "")
            );

            info.minimumVersionCode = optLong(
                    data,
                    "minimum_version_code",
                    0L
            );

            info.forceUpdate = data.optBoolean("force_update", false);

            info.apkUrl = clean(data.optString("apk_url", ""));

            info.sha256 = clean(
                    data.optString(
                            "apk_sha256",
                            data.optString("sha256", "")
                    )
            ).toLowerCase(Locale.US);

            info.apkSize = optLong(data, "apk_size_bytes", 0L);
            info.releaseNotes = clean(data.optString("release_notes", ""));
            info.publishedAt = clean(data.optString("published_at", ""));

            return info;

        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Throwable ignored) {
                }
            }

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void validateMetadata(
            Context context,
            UpdateInfo info) throws Exception {

        if (info == null) {
            throw new Exception("Update metadata is missing.");
        }

        if (info.versionName.isEmpty()) {
            throw new Exception(
                    "Update service has not published latest_version yet."
            );
        }

        if (info.packageName.isEmpty()
                || !context.getPackageName().equals(info.packageName)) {
            throw new Exception(
                    "Update package name does not match Streamix."
            );
        }

        if (info.apkUrl.isEmpty()
                || !info.apkUrl.toLowerCase(Locale.US).startsWith("https://")) {
            throw new Exception("Update APK URL must be HTTPS.");
        }

        if (!info.sha256.matches("^[0-9a-f]{64}$")) {
            throw new Exception(
                    "Update APK SHA-256 is missing or invalid."
            );
        }

    }

    private static void saveLatestInfo(Context context, UpdateInfo info) {
        SharedPreferences s = state(context);
        String previousVersionName = clean(
                s.getString(K_LATEST_VERSION_NAME, "")
        );

        SharedPreferences.Editor editor = s.edit()
                .putString(K_LATEST_VERSION_NAME, info.versionName)
                .putLong(K_LATEST_VERSION_CODE, info.versionCode)
                .putLong(K_MIN_VERSION_CODE, info.minimumVersionCode)
                .putString(K_MIN_VERSION_NAME, info.minimumVersionName)
                .putBoolean(K_FORCE_UPDATE, info.forceUpdate)
                .putString(K_APK_URL, info.apkUrl)
                .putString(K_APK_SHA256, info.sha256)
                .putLong(K_APK_SIZE, info.apkSize)
                .putString(K_RELEASE_NOTES, info.releaseNotes)
                .putString(K_PUBLISHED_AT, info.publishedAt);

        if (!previousVersionName.equals(info.versionName)) {
            editor.remove(K_READY_DIALOG_SNOOZE_UNTIL_MS);
        }

        editor.apply();
    }

    // ============================================================
    // DOWNLOAD
    // ============================================================

    private static long enqueueDownload(
            Context context,
            UpdateInfo info) throws Exception {

        if (isDownloadInProgressForVersion(context, info.versionName)) {
            return state(context).getLong(K_DOWNLOAD_ID, -1L);
        }

        clearStaleDownloadState(context);

        DownloadManager manager =
                (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);

        if (manager == null) {
            throw new Exception("Android DownloadManager is unavailable.");
        }

        File externalDownloads =
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);

        if (externalDownloads == null) {
            throw new Exception(
                    "Android update storage is currently unavailable."
            );
        }

        File directory = new File(externalDownloads, "updates");

        if (!directory.exists()
                && !directory.mkdirs()
                && !directory.isDirectory()) {
            throw new Exception(
                    "Unable to create the update download directory."
            );
        }

        File target = new File(
                directory,
                "streamix-update-" + safeFileToken(info.versionName) + ".apk"
        );

        if (target.exists() && !target.delete()) {
            throw new Exception(
                    "Unable to replace the previous update file."
            );
        }

        DownloadManager.Request request =
                new DownloadManager.Request(Uri.parse(info.apkUrl));

        request.setTitle("Streamix " + info.versionName);
        request.setDescription("Downloading app update");
        request.setMimeType("application/vnd.android.package-archive");
        request.setAllowedOverRoaming(false);
        request.setAllowedOverMetered(
                !StreamixSettings.isUpdateWifiOnly(context)
        );
        request.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE
        );
        request.setDestinationInExternalFilesDir(
                context,
                Environment.DIRECTORY_DOWNLOADS,
                "updates/" + target.getName()
        );

        long id = manager.enqueue(request);

        state(context)
                .edit()
                .putString(K_STATUS, STATUS_DOWNLOADING)
                .putLong(K_DOWNLOAD_ID, id)
                .putString(K_DOWNLOAD_FILE, target.getAbsolutePath())
                .putLong(K_DOWNLOAD_VERSION_CODE, info.versionCode)
                .putString(K_DOWNLOAD_VERSION_NAME, info.versionName)
                .putString(K_LAST_ERROR, "")
                .apply();

        return id;
    }

    public static void handleDownloadComplete(
            Context context,
            long completedDownloadId) {

        handleDownloadComplete(
                context,
                completedDownloadId,
                null
        );
    }

    public static void handleDownloadComplete(
            final Context context,
            final long completedDownloadId,
            final Runnable finished) {

        if (context == null || completedDownloadId <= 0L) {
            runSafely(finished);
            return;
        }

        final Context app = context.getApplicationContext();

        long expectedId = state(app).getLong(K_DOWNLOAD_ID, -1L);
        if (expectedId != completedDownloadId) {
            runSafely(finished);
            return;
        }

        EXECUTOR.execute(
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            verifyCompletedDownload(
                                    app,
                                    completedDownloadId
                            );

                            setStatus(app, STATUS_READY, "");
                            state(app)
                                    .edit()
                                    .remove(K_READY_DIALOG_SNOOZE_UNTIL_MS)
                                    .apply();

                            showReadySurfaces(app);

                        } catch (Throwable error) {
                            String message = safeMessage(
                                    error,
                                    "Downloaded update could not be verified."
                            );

                            /*
                             * A completed DownloadManager row is not useful once
                             * its APK is missing or has failed verification. Clear
                             * BOTH the file and the remembered DownloadManager
                             * state so the next metadata check can download a fresh
                             * copy instead of getting trapped on the stale record.
                             */
                            clearStaleDownloadState(app);
                            setStatus(app, STATUS_ERROR, message);

                        } finally {
                            runSafely(finished);
                        }
                    }
                }
        );
    }

    private static void recoverPersistedDownloadAsync(final Context context) {
        if (context == null) {
            return;
        }

        final Context app = context.getApplicationContext();

        EXECUTOR.execute(
                new Runnable() {
                    @Override
                    public void run() {
                        SharedPreferences s = state(app);
                        String versionName = clean(
                                s.getString(K_DOWNLOAD_VERSION_NAME, "")
                        );

                        if (versionName.isEmpty()) {
                            return;
                        }

                        /*
                         * Do not depend on DownloadManager after the APK exists.
                         * Some phone vendors prune completed DownloadManager rows,
                         * while the APK in app-specific storage remains perfectly
                         * usable. Verify that file first and restore READY directly.
                         */
                        try {
                            if (recoverVerifiedLocalApkFromStoredState(app)) {
                                showReadySurfaces(app);
                                return;
                            }
                        } catch (Throwable error) {
                            Log.w(
                                    TAG,
                                    "Stored update APK failed local recovery.",
                                    error
                            );
                        }

                        long id = s.getLong(K_DOWNLOAD_ID, -1L);
                        if (id <= 0L) {
                            return;
                        }

                        int downloadStatus = queryDownloadStatus(app, id);

                        if (downloadStatus == DownloadManager.STATUS_SUCCESSFUL) {
                            try {
                                verifyCompletedDownload(app, id);
                                setStatus(app, STATUS_READY, "");
                                state(app)
                                        .edit()
                                        .remove(K_READY_DIALOG_SNOOZE_UNTIL_MS)
                                        .apply();
                                showReadySurfaces(app);
                            } catch (Throwable error) {
                                String message = safeMessage(
                                        error,
                                        "Downloaded update could not be verified."
                                );

                                clearStaleDownloadState(app);
                                setStatus(app, STATUS_ERROR, message);

                                if (StreamixSettings.isAutomaticUpdatesEnabled(app)) {
                                    checkForUpdates(app, false, null);
                                }
                            }

                        } else if (downloadStatus == DownloadManager.STATUS_FAILED) {
                            clearStaleDownloadState(app);
                            setStatus(
                                    app,
                                    STATUS_ERROR,
                                    "The previous update download failed. Streamix is checking for a fresh copy."
                            );

                            if (StreamixSettings.isAutomaticUpdatesEnabled(app)) {
                                checkForUpdates(app, false, null);
                            }

                        } else if (downloadStatus == -1) {
                            /*
                             * A missing DownloadManager row alone is NOT a reason to
                             * delete a downloaded APK. We already checked the local
                             * file above. Only clear the transfer record when there is
                             * no usable local APK left.
                             */
                            if (!hasStoredApkFile(app)) {
                                clearStaleDownloadState(app);
                            }
                        }
                    }
                }
        );
    }

    private static boolean recoverCompletedDownloadForVersion(
            Context context,
            String versionName) throws Exception {

        SharedPreferences s = state(context);

        if (!clean(s.getString(K_DOWNLOAD_VERSION_NAME, ""))
                .equals(clean(versionName))) {
            return false;
        }

        /*
         * Prefer the actual APK over DownloadManager history.
         */
        if (recoverVerifiedLocalApkFromStoredState(context)) {
            return true;
        }

        long id = s.getLong(K_DOWNLOAD_ID, -1L);
        if (id <= 0L) {
            return false;
        }

        int downloadStatus = queryDownloadStatus(context, id);

        if (downloadStatus == DownloadManager.STATUS_SUCCESSFUL) {
            try {
                verifyCompletedDownload(context, id);
                setStatus(context, STATUS_READY, "");
                return true;

            } catch (Throwable error) {
                Log.w(
                        TAG,
                        "Stored completed update is stale or invalid; downloading a fresh copy.",
                        error
                );
                clearStaleDownloadState(context);
                return false;
            }
        }

        if (downloadStatus == DownloadManager.STATUS_FAILED) {
            clearStaleDownloadState(context);
        } else if (downloadStatus == -1 && !hasStoredApkFile(context)) {
            clearStaleDownloadState(context);
        }

        return false;
    }

    private static void verifyCompletedDownload(
            Context context,
            long downloadId) throws Exception {

        int downloadStatus = queryDownloadStatus(context, downloadId);
        if (downloadStatus != DownloadManager.STATUS_SUCCESSFUL) {
            throw new Exception(
                    "Update download did not complete successfully."
            );
        }

        SharedPreferences s = state(context);
        String path = clean(s.getString(K_DOWNLOAD_FILE, ""));
        String expectedVersionName = clean(
                s.getString(K_DOWNLOAD_VERSION_NAME, "")
        );
        String expectedHash = clean(
                s.getString(K_APK_SHA256, "")
        ).toLowerCase(Locale.US);

        if (path.isEmpty()) {
            throw new Exception("Downloaded update APK path is missing.");
        }

        verifyLocalApkFile(
                context,
                new File(path),
                expectedVersionName,
                expectedHash
        );
    }

    /**
     * Restores a downloaded update without consulting DownloadManager.
     * This is the important phone-safe path after a completed transfer.
     */
    private static boolean recoverVerifiedLocalApkFromStoredState(
            Context context) throws Exception {

        SharedPreferences s = state(context);
        String versionName = clean(
                s.getString(K_DOWNLOAD_VERSION_NAME, "")
        );
        String hash = clean(
                s.getString(K_APK_SHA256, "")
        ).toLowerCase(Locale.US);

        if (versionName.isEmpty() || hash.isEmpty()) {
            return false;
        }

        File apk = findStoredOrExpectedApk(context, versionName);
        if (apk == null || !apk.isFile() || apk.length() <= 0L) {
            return false;
        }

        verifyLocalApkFile(
                context,
                apk,
                versionName,
                hash
        );

        state(context)
                .edit()
                .putString(K_STATUS, STATUS_READY)
                .putString(K_DOWNLOAD_FILE, apk.getAbsolutePath())
                .putString(K_DOWNLOAD_VERSION_NAME, versionName)
                .putString(K_LAST_ERROR, "")
                .apply();

        return true;
    }

    /**
     * Uses freshly fetched server metadata to recover a verified APK even when
     * the old DownloadManager record or some updater preference fields vanished.
     */
    private static boolean recoverVerifiedLocalApkForVersion(
            Context context,
            UpdateInfo info) {

        if (context == null
                || info == null
                || clean(info.versionName).isEmpty()
                || clean(info.sha256).isEmpty()) {
            return false;
        }

        File apk = findStoredOrExpectedApk(
                context,
                info.versionName
        );

        if (apk == null || !apk.isFile() || apk.length() <= 0L) {
            return false;
        }

        try {
            verifyLocalApkFile(
                    context,
                    apk,
                    info.versionName,
                    info.sha256
            );

            state(context)
                    .edit()
                    .putString(K_STATUS, STATUS_READY)
                    .putString(K_DOWNLOAD_FILE, apk.getAbsolutePath())
                    .putString(K_DOWNLOAD_VERSION_NAME, info.versionName)
                    .putLong(K_DOWNLOAD_VERSION_CODE, info.versionCode)
                    .putString(K_LAST_ERROR, "")
                    .remove(K_READY_DIALOG_SNOOZE_UNTIL_MS)
                    .apply();

            return true;

        } catch (Throwable error) {
            Log.w(TAG, "Existing local update APK is invalid.", error);

            try {
                if (apk.exists() && !apk.delete()) {
                    Log.w(TAG, "Unable to delete invalid update APK: " + apk);
                }
            } catch (Throwable ignored) {
            }

            return false;
        }
    }

    private static void verifyLocalApkFile(
            Context context,
            File apk,
            String expectedVersionName,
            String expectedHash) throws Exception {

        if (apk == null || !apk.isFile() || apk.length() <= 0L) {
            throw new Exception("Downloaded update APK is missing.");
        }

        String expected = clean(expectedHash).toLowerCase(Locale.US);
        String actual = sha256File(apk);

        if (expected.isEmpty() || !expected.equals(actual)) {
            throw new Exception(
                    "Downloaded APK failed SHA-256 verification."
            );
        }

        PackageInfo archive = getArchivePackageInfo(
                context.getPackageManager(),
                apk.getAbsolutePath()
        );

        if (archive == null) {
            throw new Exception(
                    "Downloaded file is not a readable Android APK."
            );
        }

        String archiveVersionName = clean(archive.versionName);
        String expectedVersion = clean(expectedVersionName);
        String installedVersionName = getInstalledVersionName(context);

        if (archiveVersionName.isEmpty()
                || expectedVersion.isEmpty()
                || !archiveVersionName.equals(expectedVersion)
                || compareVersionNames(
                        archiveVersionName,
                        installedVersionName
                ) <= 0) {
            throw new Exception(
                    "Downloaded APK versionName does not match the expected newer Streamix release."
            );
        }
    }

    private static boolean hasStoredApkFile(Context context) {
        String path = clean(
                state(context).getString(K_DOWNLOAD_FILE, "")
        );

        return !path.isEmpty()
                && new File(path).isFile();
    }

    private static File findStoredOrExpectedApk(
            Context context,
            String versionName) {

        SharedPreferences s = state(context);
        String storedPath = clean(
                s.getString(K_DOWNLOAD_FILE, "")
        );

        if (!storedPath.isEmpty()) {
            File stored = new File(storedPath);
            if (stored.isFile() && stored.length() > 0L) {
                return stored;
            }
        }

        File externalDownloads =
                context.getExternalFilesDir(
                        Environment.DIRECTORY_DOWNLOADS
                );

        if (externalDownloads == null) {
            return null;
        }

        File expected = new File(
                new File(externalDownloads, "updates"),
                "streamix-update-"
                        + safeFileToken(versionName)
                        + ".apk"
        );

        return expected.isFile() ? expected : null;
    }

    private static int queryDownloadStatus(Context context, long downloadId) {
        if (context == null || downloadId <= 0L) {
            return -1;
        }

        DownloadManager manager =
                (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);

        if (manager == null) {
            return -1;
        }

        DownloadManager.Query query = new DownloadManager.Query();
        query.setFilterById(downloadId);

        android.database.Cursor cursor = null;

        try {
            cursor = manager.query(query);
            if (cursor == null || !cursor.moveToFirst()) {
                return -1;
            }

            int index = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
            if (index < 0) {
                return -1;
            }

            return cursor.getInt(index);

        } catch (Throwable ignored) {
            return -1;

        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // ============================================================
    // READY / DIALOG / INSTALL
    // ============================================================

    public static boolean isUpdateReady(Context context) {
        if (context == null) {
            return false;
        }

        if (!STATUS_READY.equals(getStatus(context))) {
            return false;
        }

        String path = clean(
                state(context).getString(K_DOWNLOAD_FILE, "")
        );

        return !path.isEmpty() && new File(path).isFile();
    }

    private static boolean isReadyForVersion(
            Context context,
            String versionName) {

        return isUpdateReady(context)
                && clean(
                        state(context).getString(
                                K_DOWNLOAD_VERSION_NAME,
                                ""
                        )
                ).equals(clean(versionName));
    }

    public static void openInstaller(Context context) {
        if (context == null || !isUpdateReady(context)) {
            return;
        }

        Intent intent = new Intent(
                context,
                StreamixUpdateInstallActivity.class
        );

        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }

        context.startActivity(intent);
    }

    static Uri getReadyApkUri(Context context) throws Exception {
        String path = clean(
                state(context).getString(K_DOWNLOAD_FILE, "")
        );

        if (path.isEmpty()) {
            throw new Exception("Update APK is unavailable.");
        }

        File apk = new File(path);

        if (!apk.isFile()) {
            throw new Exception("Update APK is unavailable.");
        }

        return FileProvider.getUriForFile(
                context,
                context.getPackageName() + ".update-files",
                apk
        );
    }

    private static void showReadySurfaces(Context context) {
        showReadyNotification(context);

        final Activity activity = foregroundActivity.get();
        if (!shouldOfferReadyDialogIn(activity)) {
            return;
        }

        MAIN.post(
                new Runnable() {
                    @Override
                    public void run() {
                        maybeShowReadyDialog(activity);
                    }
                }
        );
    }

    public static void maybeShowReadyDialog(final Activity activity) {
        if (!shouldOfferReadyDialogIn(activity)
                || !isUpdateReady(activity)) {
            return;
        }

        synchronized (LIFECYCLE_LOCK) {
            if (readyDialogShowing) {
                return;
            }
        }

        final boolean mandatory = isUpdateMandatory(activity);

        long snoozeUntil = state(activity).getLong(
                K_READY_DIALOG_SNOOZE_UNTIL_MS,
                0L
        );

        if (!mandatory && snoozeUntil > System.currentTimeMillis()) {
            return;
        }

        final SharedPreferences s = state(activity);
        String version = clean(
                s.getString(K_DOWNLOAD_VERSION_NAME, "")
        );
        String notes = clean(
                s.getString(K_RELEASE_NOTES, "")
        );

        try {
            synchronized (LIFECYCLE_LOCK) {
                readyDialogShowing = true;
            }

            Runnable onInstall = new Runnable() {
                @Override
                public void run() {
                    state(activity)
                            .edit()
                            .remove(K_READY_DIALOG_SNOOZE_UNTIL_MS)
                            .apply();

                    openInstaller(activity);
                }
            };

            Runnable onLater = null;

            if (!mandatory) {
                onLater = new Runnable() {
                    @Override
                    public void run() {
                        state(activity)
                                .edit()
                                .putLong(
                                        K_READY_DIALOG_SNOOZE_UNTIL_MS,
                                        System.currentTimeMillis()
                                                + READY_DIALOG_SNOOZE_MS
                                )
                                .apply();
                    }
                };
            }

            Dialog dialog = buildReadyDialog(
                    activity,
                    version,
                    notes,
                    mandatory,
                    onInstall,
                    onLater
            );

            dialog.setCancelable(!mandatory);
            dialog.setCanceledOnTouchOutside(!mandatory);
            dialog.setOnDismissListener(
                    new DialogInterface.OnDismissListener() {
                        @Override
                        public void onDismiss(DialogInterface dialogInterface) {
                            synchronized (LIFECYCLE_LOCK) {
                                readyDialogShowing = false;
                            }
                        }
                    }
            );
            dialog.show();

        } catch (Throwable error) {
            synchronized (LIFECYCLE_LOCK) {
                readyDialogShowing = false;
            }

            Log.w(TAG, "Unable to show update-ready dialog.", error);
        }
    }

    // ============================================================
    // UPDATE-READY DIALOG UI (built in code, no XML / ViewBinding)
    // ============================================================

    private static final int UI_SURFACE = 0xFF15171B;
    private static final int UI_STROKE = 0x1FFFFFFF;
    private static final int UI_ACCENT = 0xFFD5EA32;
    private static final int UI_ACCENT_PRESSED = 0xFFBCCF28;
    private static final int UI_ACCENT_TINT = 0x26D5EA32;
    private static final int UI_ON_ACCENT = 0xFF10130A;
    private static final int UI_TEXT = 0xFFF3F4EE;
    private static final int UI_TEXT_SOFT = 0xFFD2D5C8;
    private static final int UI_TEXT_MUTED = 0xFF9DA294;
    private static final int UI_FOCUS_RING = 0xFFFFFFFF;
    private static final int UI_GHOST_PRESSED = 0x1FFFFFFF;
    private static final int UI_GHOST_FOCUSED = 0x14FFFFFF;

    private static Dialog buildReadyDialog(
            final Activity activity,
            String version,
            String notes,
            boolean mandatory,
            final Runnable onInstall,
            final Runnable onLater) {

        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        boolean tv = isTelevision(activity);

        // TV is viewed from the couch: everything is scaled up 25%.
        final float ts = tv ? 1.25f : 1f;
        final float scale = metrics.density * ts;

        // Short screens (landscape phones, TVs) get side-by-side buttons
        // and a shorter notes area so the card never overflows.
        float availableDp = metrics.heightPixels / scale;
        boolean compact = availableDp < 520f;

        int width = Math.min(
                px(scale, tv ? 460f : 400f),
                Math.round(metrics.widthPixels * 0.92f)
        );

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(
                px(scale, 24f),
                px(scale, 24f),
                px(scale, 24f),
                px(scale, 20f)
        );
        card.setBackground(
                rounded(
                        UI_SURFACE,
                        px(scale, 28f),
                        UI_STROKE,
                        Math.max(1, px(scale, 1f))
                )
        );

        // ---- Header: glyph + version pill ----
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        header.addView(
                new DownloadGlyphView(activity),
                new LinearLayout.LayoutParams(
                        px(scale, 48f),
                        px(scale, 48f)
                )
        );

        header.addView(
                new View(activity),
                new LinearLayout.LayoutParams(0, 1, 1f)
        );

        if (!version.isEmpty()) {
            TextView pill = label(
                    activity,
                    (version.startsWith("v") || version.startsWith("V"))
                            ? version
                            : "v" + version,
                    13f * ts,
                    UI_ACCENT,
                    true
            );
            pill.setSingleLine(true);
            pill.setPadding(
                    px(scale, 12f),
                    px(scale, 6f),
                    px(scale, 12f),
                    px(scale, 6f)
            );
            pill.setBackground(rounded(UI_ACCENT_TINT, px(scale, 999f), 0, 0));
            header.addView(
                    pill,
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    )
            );
        }

        card.addView(
                header,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        // ---- Title + subtitle ----
        TextView title = label(
                activity,
                mandatory ? "Update required" : "Update ready to install",
                22f * ts,
                UI_TEXT,
                true
        );
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleLp.topMargin = px(scale, 18f);
        card.addView(title, titleLp);

        TextView subtitle = label(
                activity,
                mandatory
                        ? "This update is required to keep using Streamix. It has been downloaded and verified."
                        : "The new version has been downloaded and verified.",
                14.5f * ts,
                UI_TEXT_MUTED,
                false
        );
        subtitle.setLineSpacing(px(scale, 2f), 1f);
        LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        subtitleLp.topMargin = px(scale, 6f);
        card.addView(subtitle, subtitleLp);

        // ---- What's new ----
        List<String> lines = releaseNoteLines(notes);

        if (!lines.isEmpty()) {
            TextView heading = label(
                    activity,
                    "What's new",
                    13.5f * ts,
                    UI_TEXT,
                    true
            );
            LinearLayout.LayoutParams headingLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            headingLp.topMargin = px(scale, 22f);
            card.addView(heading, headingLp);

            int maxNotesPx = px(scale, Math.min(190f, availableDp * 0.30f));

            MaxHeightScrollView scroll =
                    new MaxHeightScrollView(activity, maxNotesPx);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.setVerticalFadingEdgeEnabled(true);
            scroll.setFadingEdgeLength(px(scale, 24f));

            if (tv) {
                // Lets the D-pad scroll long release notes.
                scroll.setFocusable(true);
            }

            LinearLayout list = new LinearLayout(activity);
            list.setOrientation(LinearLayout.VERTICAL);

            boolean bullets = lines.size() > 1;

            for (String line : lines) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);

                if (bullets) {
                    View dot = new View(activity);
                    dot.setBackground(rounded(UI_ACCENT, px(scale, 3f), 0, 0));
                    LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                            px(scale, 6f),
                            px(scale, 6f)
                    );
                    dotLp.topMargin = px(scale, 6f);
                    dotLp.rightMargin = px(scale, 12f);
                    row.addView(dot, dotLp);
                }

                TextView text = label(
                        activity,
                        line,
                        14.5f * ts,
                        UI_TEXT_SOFT,
                        false
                );
                text.setLineSpacing(px(scale, 2f), 1f);
                row.addView(
                        text,
                        new LinearLayout.LayoutParams(
                                0,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                1f
                        )
                );

                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
                rowLp.bottomMargin = px(scale, 8f);
                list.addView(row, rowLp);
            }

            scroll.addView(
                    list,
                    new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    )
            );

            LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            scrollLp.topMargin = px(scale, 10f);
            card.addView(scroll, scrollLp);
        }

        // ---- Buttons ----
        final TextView install = actionButton(
                activity,
                "Install now",
                true,
                scale,
                ts
        );
        install.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dialog.dismiss();
                        if (onInstall != null) {
                            onInstall.run();
                        }
                    }
                }
        );

        TextView later = null;

        if (onLater != null) {
            later = actionButton(activity, "Later", false, scale, ts);
            later.setOnClickListener(
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            dialog.dismiss();
                            onLater.run();
                        }
                    }
            );
        }

        int buttonHeight = px(scale, compact ? 48f : 52f);

        if (compact) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);

            if (later != null) {
                LinearLayout.LayoutParams laterLp = new LinearLayout.LayoutParams(
                        0,
                        buttonHeight,
                        1f
                );
                laterLp.rightMargin = px(scale, 12f);
                row.addView(later, laterLp);
            }

            row.addView(
                    install,
                    new LinearLayout.LayoutParams(0, buttonHeight, 1f)
            );

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            rowLp.topMargin = px(scale, 20f);
            card.addView(row, rowLp);

        } else {
            LinearLayout.LayoutParams installLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    buttonHeight
            );
            installLp.topMargin = px(scale, 24f);
            card.addView(install, installLp);

            if (later != null) {
                LinearLayout.LayoutParams laterLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        buttonHeight
                );
                laterLp.topMargin = px(scale, 8f);
                card.addView(later, laterLp);
            }
        }

        // ---- Window ----
        dialog.setContentView(
                card,
                new ViewGroup.LayoutParams(
                        width,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.68f);
            window.setGravity(Gravity.CENTER);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        // Entrance: the card settles in once, in response to the dialog opening.
        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);

        dialog.setOnShowListener(
                new DialogInterface.OnShowListener() {
                    @Override
                    public void onShow(DialogInterface dialogInterface) {
                        card.animate()
                                .alpha(1f)
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(180L)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();

                        // D-pad users land on the primary action.
                        install.requestFocus();
                    }
                }
        );

        return dialog;
    }

    private static TextView actionButton(
            Context context,
            String text,
            boolean primary,
            float scale,
            float ts) {

        TextView button = label(
                context,
                text,
                16f * ts,
                primary ? UI_ON_ACCENT : UI_TEXT,
                true
        );
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setClickable(true);
        button.setFocusable(true);

        int radius = px(scale, 16f);
        int hairline = Math.max(1, px(scale, 1f));
        int ring = Math.max(2, px(scale, 2.5f));

        StateListDrawable background = new StateListDrawable();

        if (primary) {
            background.addState(
                    new int[] { android.R.attr.state_pressed },
                    rounded(UI_ACCENT_PRESSED, radius, 0, 0)
            );
            background.addState(
                    new int[] { android.R.attr.state_focused },
                    rounded(UI_ACCENT, radius, UI_FOCUS_RING, ring)
            );
            background.addState(
                    new int[] {},
                    rounded(UI_ACCENT, radius, 0, 0)
            );
        } else {
            background.addState(
                    new int[] { android.R.attr.state_pressed },
                    rounded(UI_GHOST_PRESSED, radius, UI_STROKE, hairline)
            );
            background.addState(
                    new int[] { android.R.attr.state_focused },
                    rounded(UI_GHOST_FOCUSED, radius, UI_ACCENT, ring)
            );
            background.addState(
                    new int[] {},
                    rounded(Color.TRANSPARENT, radius, UI_STROKE, hairline)
            );
        }

        button.setBackground(background);

        button.setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(View v, boolean hasFocus) {
                        float target = hasFocus ? 1.03f : 1f;
                        v.animate()
                                .scaleX(target)
                                .scaleY(target)
                                .setDuration(120L)
                                .start();
                    }
                }
        );

        return button;
    }

    private static TextView label(
            Context context,
            String text,
            float sizeSp,
            int color,
            boolean medium) {

        TextView view = new TextView(context);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setIncludeFontPadding(false);
        view.setTypeface(
                Typeface.create(
                        medium ? "sans-serif-medium" : "sans-serif",
                        Typeface.NORMAL
                )
        );
        return view;
    }

    private static GradientDrawable rounded(
            int fill,
            int radiusPx,
            int strokeColor,
            int strokePx) {

        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(radiusPx);

        if (strokePx > 0) {
            drawable.setStroke(strokePx, strokeColor);
        }

        return drawable;
    }

    private static int px(float scale, float dp) {
        return Math.round(dp * scale);
    }

    private static boolean isTelevision(Context context) {
        try {
            UiModeManager manager = (UiModeManager) context.getSystemService(
                    Context.UI_MODE_SERVICE
            );

            return manager != null
                    && manager.getCurrentModeType()
                    == Configuration.UI_MODE_TYPE_TELEVISION;

        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Turns backend release notes into clean lines: strips bullet markers,
     * markdown emphasis and headings, and keeps at most 10 lines.
     */
    private static List<String> releaseNoteLines(String notes) {
        List<String> out = new ArrayList<String>();
        String[] rawLines = limitText(notes, 1200).split("\\r?\\n");

        for (String raw : rawLines) {
            String line = raw.replace("**", "").replace("`", "");
            line = line.replaceFirst("^[\\s\\-*\u2022\u00B7#>]+", "").trim();

            if (!line.isEmpty()) {
                out.add(line);
            }

            if (out.size() >= 10) {
                break;
            }
        }

        return out;
    }

    /** Scroll container that stops growing at a fixed height. */
    private static final class MaxHeightScrollView extends ScrollView {

        private final int maxHeightPx;

        MaxHeightScrollView(Context context, int maxHeightPx) {
            super(context);
            this.maxHeightPx = maxHeightPx;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int mode = View.MeasureSpec.getMode(heightSpec);
            int size = View.MeasureSpec.getSize(heightSpec);

            if (mode == View.MeasureSpec.UNSPECIFIED || size > maxHeightPx) {
                heightSpec = View.MeasureSpec.makeMeasureSpec(
                        maxHeightPx,
                        View.MeasureSpec.AT_MOST
                );
            }

            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Download-tray glyph drawn with a Canvas, so no drawable resource is needed. */
    private static final class DownloadGlyphView extends View {

        private final Paint tile = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF bounds = new RectF();

        DownloadGlyphView(Context context) {
            super(context);

            tile.setStyle(Paint.Style.FILL);
            tile.setColor(UI_ACCENT_TINT);

            stroke.setStyle(Paint.Style.STROKE);
            stroke.setColor(UI_ACCENT);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float u = Math.min(w, h);
            float cx = w / 2f;
            float cy = h / 2f;

            bounds.set(0f, 0f, w, h);
            canvas.drawRoundRect(bounds, u * 0.32f, u * 0.32f, tile);

            stroke.setStrokeWidth(u * 0.06f);

            path.reset();

            // Shaft
            path.moveTo(cx, cy - u * 0.20f);
            path.lineTo(cx, cy + u * 0.10f);

            // Arrowhead
            path.moveTo(cx - u * 0.13f, cy - u * 0.03f);
            path.lineTo(cx, cy + u * 0.10f);
            path.lineTo(cx + u * 0.13f, cy - u * 0.03f);

            // Tray
            path.moveTo(cx - u * 0.19f, cy + u * 0.22f);
            path.lineTo(cx + u * 0.19f, cy + u * 0.22f);

            canvas.drawPath(path, stroke);
        }
    }

    private static boolean isUpdateMandatory(Context context) {
        SharedPreferences s = state(context);

        if (s.getBoolean(K_FORCE_UPDATE, false)) {
            return true;
        }

        String minimumVersionName = clean(
                s.getString(K_MIN_VERSION_NAME, "")
        );
        if (minimumVersionName.isEmpty()) {
            return false;
        }

        try {
            return compareVersionNames(
                    getInstalledVersionName(context),
                    minimumVersionName
            ) < 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void showReadyNotification(Context context) {
        if (context == null || !isUpdateReady(context)) {
            return;
        }

        ensureNotificationChannel(context);

        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        NotificationManager manager =
                (NotificationManager) context.getSystemService(
                        Context.NOTIFICATION_SERVICE
                );

        if (manager == null) {
            return;
        }

        SharedPreferences s = state(context);
        String version = clean(
                s.getString(K_DOWNLOAD_VERSION_NAME, "")
        );
        boolean mandatory = isUpdateMandatory(context);

        Intent install = new Intent(
                context,
                StreamixUpdateInstallActivity.class
        );

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        PendingIntent pending = PendingIntent.getActivity(
                context,
                UPDATE_NOTIFICATION_ID,
                install,
                flags
        );

        String title = version.isEmpty()
                ? "Streamix update ready"
                : "Streamix " + version + " is ready";

        String body = mandatory
                ? "This update is required. Tap to install the verified update."
                : "Tap to install the verified update.";

        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(R.mipmap.ic_launcher)
                        .setContentTitle(title)
                        .setContentText(body)
                        .setStyle(
                                new NotificationCompat.BigTextStyle()
                                        .bigText(body)
                        )
                        .setAutoCancel(!mandatory)
                        .setOngoing(mandatory)
                        .setOnlyAlertOnce(true)
                        .setPriority(NotificationCompat.PRIORITY_HIGH)
                        .setContentIntent(pending)
                        .addAction(0, "Install", pending);

        manager.notify(UPDATE_NOTIFICATION_ID, builder.build());
    }

    private static void ensureNotificationChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }

        NotificationManager manager =
                (NotificationManager) context.getSystemService(
                        Context.NOTIFICATION_SERVICE
                );

        if (manager == null) {
            return;
        }

        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Streamix updates",
                NotificationManager.IMPORTANCE_HIGH
        );

        channel.setDescription(
                "Background app-update download and installation readiness."
        );

        manager.createNotificationChannel(channel);
    }

    private static void cancelReadyNotification(Context context) {
        NotificationManager manager =
                (NotificationManager) context.getSystemService(
                        Context.NOTIFICATION_SERVICE
                );

        if (manager != null) {
            manager.cancel(UPDATE_NOTIFICATION_ID);
        }
    }

    // ============================================================
    // STATUS
    // ============================================================

    public static String getStatus(Context context) {
        return context == null
                ? STATUS_IDLE
                : state(context).getString(K_STATUS, STATUS_IDLE);
    }

    public static String getStatusLabel(Context context) {
        String status = getStatus(context);
        SharedPreferences s = state(context);

        String version = clean(
                s.getString(
                        K_DOWNLOAD_VERSION_NAME,
                        s.getString(K_LATEST_VERSION_NAME, "")
                )
        );

        if (STATUS_CHECKING.equals(status)) {
            return "Checking…";
        }

        if (STATUS_DOWNLOADING.equals(status)) {
            return version.isEmpty()
                    ? "Downloading…"
                    : "Downloading " + version;
        }

        if (STATUS_READY.equals(status)) {
            return version.isEmpty()
                    ? "Ready to install"
                    : version + " ready to install";
        }

        if (STATUS_AVAILABLE.equals(status)) {
            return version.isEmpty()
                    ? "Update available"
                    : version + " available";
        }

        if (STATUS_UP_TO_DATE.equals(status)) {
            return "Up to date";
        }

        if (STATUS_ERROR.equals(status)) {
            return "Check failed";
        }

        return "Not checked yet";
    }

    public static String getLastCheckLabel(Context context) {
        long value = state(context).getLong(K_LAST_CHECK_MS, 0L);

        if (value <= 0L) {
            return "Never checked";
        }

        long age = Math.max(
                0L,
                System.currentTimeMillis() - value
        );

        long minutes = age / 60000L;

        if (minutes < 1L) {
            return "Checked just now";
        }

        if (minutes < 60L) {
            return "Checked " + minutes + "m ago";
        }

        long hours = minutes / 60L;

        if (hours < 24L) {
            return "Checked " + hours + "h ago";
        }

        long days = hours / 24L;
        return "Checked " + days + "d ago";
    }

    public static String getLastError(Context context) {
        return state(context).getString(K_LAST_ERROR, "");
    }

    // ============================================================
    // INTERNAL STATE / RECOVERY
    // ============================================================

    private static SharedPreferences state(Context context) {
        return context
                .getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void setStatus(
            Context context,
            String status,
            String error) {

        state(context)
                .edit()
                .putString(K_STATUS, clean(status))
                .putString(K_LAST_ERROR, clean(error))
                .apply();
    }

    private static boolean isDownloadInProgressForVersion(
            Context context,
            String versionName) {

        SharedPreferences s = state(context);

        if (!clean(s.getString(K_DOWNLOAD_VERSION_NAME, ""))
                .equals(clean(versionName))) {
            return false;
        }

        long downloadId = s.getLong(K_DOWNLOAD_ID, -1L);
        if (downloadId <= 0L) {
            return false;
        }

        int status = queryDownloadStatus(context, downloadId);

        if (status == DownloadManager.STATUS_PENDING
                || status == DownloadManager.STATUS_RUNNING
                || status == DownloadManager.STATUS_PAUSED) {

            if (!STATUS_DOWNLOADING.equals(getStatus(context))) {
                setStatus(context, STATUS_DOWNLOADING, "");
            }

            return true;
        }

        return false;
    }

    private static void clearStaleDownloadState(Context context) {
        SharedPreferences s = state(context);
        long downloadId = s.getLong(K_DOWNLOAD_ID, -1L);

        if (downloadId > 0L) {
            DownloadManager manager =
                    (DownloadManager) context.getSystemService(
                            Context.DOWNLOAD_SERVICE
                    );

            if (manager != null) {
                try {
                    manager.remove(downloadId);
                } catch (Throwable ignored) {
                }
            }
        }

        deleteReadyFile(context);

        s.edit()
                .remove(K_DOWNLOAD_ID)
                .remove(K_DOWNLOAD_FILE)
                .remove(K_DOWNLOAD_VERSION_CODE)
                .remove(K_DOWNLOAD_VERSION_NAME)
                .remove(K_READY_DIALOG_SNOOZE_UNTIL_MS)
                .apply();
    }

    private static void deleteReadyFile(Context context) {
        String path = clean(
                state(context).getString(K_DOWNLOAD_FILE, "")
        );

        if (path.isEmpty()) {
            return;
        }

        try {
            File file = new File(path);
            if (file.exists() && !file.delete()) {
                Log.w(TAG, "Unable to delete stale update file: " + path);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cleanupAlreadyInstalledDownload(Context context) {
        if (context == null) {
            return;
        }

        try {
            SharedPreferences s = state(context);
            String storedVersionName = clean(
                    s.getString(K_DOWNLOAD_VERSION_NAME, "")
            );

            if (storedVersionName.isEmpty()) {
                return;
            }

            String installedVersionName = getInstalledVersionName(context);

            if (compareVersionNames(
                    storedVersionName,
                    installedVersionName
            ) <= 0) {
                clearStaleDownloadState(context);
                cancelReadyNotification(context);

                if (getStatus(context).equals(STATUS_READY)
                        || getStatus(context).equals(STATUS_DOWNLOADING)) {
                    setStatus(context, STATUS_IDLE, "");
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // ============================================================
    // VERSION / PACKAGE METADATA HELPERS
    // ============================================================

    private static String getInstalledVersionName(Context context)
            throws Exception {

        PackageInfo info = getInstalledPackageInfo(
                context.getPackageManager(),
                context.getPackageName()
        );

        return info == null ? "" : clean(info.versionName);
    }

    /**
     * Compares human release names such as 3.0.9 and 3.0.10.
     * Numeric dot-separated segments are compared numerically, so 3.0.10 is
     * correctly newer than 3.0.9. A stable version is treated as newer than
     * a prerelease with the same numeric core (for example 3.1.0 > 3.1.0-beta).
     */
    private static int compareVersionNames(String first, String second) {
        String a = normalizeVersionName(first);
        String b = normalizeVersionName(second);

        if (a.equals(b)) {
            return 0;
        }

        String[] aMainAndPre = splitMainAndPreRelease(a);
        String[] bMainAndPre = splitMainAndPreRelease(b);

        String[] aParts = aMainAndPre[0].split("\\.");
        String[] bParts = bMainAndPre[0].split("\\.");
        int count = Math.max(aParts.length, bParts.length);

        for (int i = 0; i < count; i++) {
            String av = i < aParts.length ? aParts[i] : "0";
            String bv = i < bParts.length ? bParts[i] : "0";

            int numeric = compareNumericToken(av, bv);
            if (numeric != 0) {
                return numeric;
            }
        }

        String aPre = aMainAndPre[1];
        String bPre = bMainAndPre[1];

        if (aPre.isEmpty() && !bPre.isEmpty()) {
            return 1;
        }

        if (!aPre.isEmpty() && bPre.isEmpty()) {
            return -1;
        }

        return aPre.compareToIgnoreCase(bPre);
    }

    private static String normalizeVersionName(String value) {
        String out = clean(value).toLowerCase(Locale.US);

        if ((out.startsWith("v") || out.startsWith("V"))
                && out.length() > 1
                && Character.isDigit(out.charAt(1))) {
            out = out.substring(1);
        }

        int buildMetadata = out.indexOf('+');
        if (buildMetadata >= 0) {
            out = out.substring(0, buildMetadata);
        }

        return out;
    }

    private static String[] splitMainAndPreRelease(String value) {
        int dash = value.indexOf('-');
        if (dash < 0) {
            return new String[] { value, "" };
        }

        return new String[] {
                value.substring(0, dash),
                value.substring(dash + 1)
        };
    }

    private static int compareNumericToken(String first, String second) {
        String a = leadingDigits(first);
        String b = leadingDigits(second);

        if (!a.isEmpty() && !b.isEmpty()) {
            a = stripLeadingZeros(a);
            b = stripLeadingZeros(b);

            if (a.length() != b.length()) {
                return a.length() > b.length() ? 1 : -1;
            }

            int result = a.compareTo(b);
            if (result != 0) {
                return result > 0 ? 1 : -1;
            }

            String aRest = first.substring(leadingDigits(first).length());
            String bRest = second.substring(leadingDigits(second).length());
            return aRest.compareToIgnoreCase(bRest);
        }

        return first.compareToIgnoreCase(second);
    }

    private static String leadingDigits(String value) {
        if (value == null) {
            return "";
        }

        int end = 0;
        while (end < value.length()
                && Character.isDigit(value.charAt(end))) {
            end++;
        }

        return value.substring(0, end);
    }

    private static String stripLeadingZeros(String value) {
        int index = 0;
        while (index < value.length() - 1
                && value.charAt(index) == '0') {
            index++;
        }
        return value.substring(index);
    }

    private static String safeFileToken(String versionName) {
        String value = clean(versionName);
        if (value.isEmpty()) {
            return "update";
        }

        return value.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static PackageInfo getInstalledPackageInfo(
            PackageManager pm,
            String packageName) throws Exception {

        return pm.getPackageInfo(packageName, 0);
    }

    private static PackageInfo getArchivePackageInfo(
            PackageManager pm,
            String apkPath) {

        return pm.getPackageArchiveInfo(apkPath, 0);
    }

    // ============================================================
    // IO / JSON HELPERS
    // ============================================================

    private static String sha256File(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        FileInputStream input = new FileInputStream(file);

        try {
            byte[] buffer = new byte[128 * 1024];
            int read;

            while ((read = input.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        } finally {
            input.close();
        }

        return hex(digest.digest());
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();

        if (bytes != null) {
            for (byte value : bytes) {
                out.append(
                        String.format(
                                Locale.US,
                                "%02x",
                                value & 0xff
                        )
                );
            }
        }

        return out.toString();
    }

    private static String readText(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;

        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }

        return new String(
                output.toByteArray(),
                StandardCharsets.UTF_8
        );
    }

    private static long optLong(
            JSONObject object,
            String key,
            long fallback) {

        if (object == null) {
            return fallback;
        }

        try {
            Object value = object.opt(key);

            if (value instanceof Number) {
                return ((Number) value).longValue();
            }

            String text = clean(String.valueOf(value));
            if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
                return fallback;
            }

            return Long.parseLong(text);

        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static void postResult(
            final Callback callback,
            final Result result) {

        if (callback == null) {
            return;
        }

        MAIN.post(
                new Runnable() {
                    @Override
                    public void run() {
                        callback.onComplete(result);
                    }
                }
        );
    }

    private static String safeMessage(
            Throwable error,
            String fallback) {

        if (error == null
                || error.getMessage() == null
                || error.getMessage().trim().isEmpty()) {
            return fallback;
        }

        return error.getMessage().trim();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String limitText(String value, int maxLength) {
        String clean = clean(value);

        if (clean.length() <= maxLength) {
            return clean;
        }

        return clean.substring(0, Math.max(0, maxLength - 1)) + "…";
    }

    private static void runSafely(Runnable runnable) {
        if (runnable == null) {
            return;
        }

        try {
            runnable.run();
        } catch (Throwable ignored) {
        }
    }
}
