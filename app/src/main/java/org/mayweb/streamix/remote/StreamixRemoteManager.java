package org.mayweb.streamix.remote;

import android.app.Activity;
import android.app.Dialog;
import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.mayweb.streamix.R;
import org.mayweb.streamix.StreamixSession;
import org.mayweb.streamix.StreamixEntitlementManager;
import org.mayweb.streamix.PlayerActivity;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.settings.SecureTokenStore;

public final class StreamixRemoteManager {

    public interface TvEventListener {
        void onRemotePairingCode(String code, String controllerName);
        void onRemoteCommand(String command);
        void onRemotePlay(StreamixRemoteMedia media);
        void onRemoteHostStateChanged(boolean running, String message);
    }

    public interface SendCallback {
        void onSuccess();
        void onError(String message);
    }

    private static final Object LOCK = new Object();
    private static StreamixRemoteTvHost tvHost;
    private static WeakReference<TvEventListener> activeTvListener =
            new WeakReference<TvEventListener>(null);
    private static WeakReference<Dialog> activePairingDialog =
            new WeakReference<Dialog>(null);

    private static WeakReference<Dialog> activeEngineDialog =
            new WeakReference<Dialog>(null);

    /*
     * Foreground Android-TV Activity used to host confirmation UI. MainActivity
     * and PlayerActivity already call registerTvListener(context,...), so they
     * are captured automatically. SettingsActivity registers itself explicitly.
     */
    private static WeakReference<Activity> activeTvActivity =
            new WeakReference<Activity>(null);

    static final int ENGINE_CONFIRM_ACCEPTED = 1;
    static final int ENGINE_CONFIRM_DECLINED = 0;
    static final int ENGINE_CONFIRM_UNAVAILABLE = -1;
    static final int ENGINE_CONFIRM_TIMEOUT = -2;

    private static final Handler MAIN =
            new Handler(
                    Looper.getMainLooper()
            );

    private StreamixRemoteManager() {
    }

    /**
     * Cached StreamixSession entitlement is the immediate UI/runtime truth.
     * /auth/me refreshes that cache asynchronously in the background.
     */
    private static boolean hasCachedPremium(
            Context context) {

        return context != null
                &&
                StreamixSession.isLoggedIn(
                        context
                )
                &&
                StreamixSession.isPro(
                        context
                );
    }

    /**
     * The Streamix TV screen that can show a confirmation right now, or null
     * when the TV app is not in the foreground.
     */
    static Activity getActiveTvActivity() {
        synchronized (LOCK) {
            return activeTvActivity.get();
        }
    }

    /**
     * Phone side: Remote TV is a Premium feature and only exists on phones.
     * Add-on transfer falls back to the QR code when this is false.
     */
    public static boolean canUseRemoteTv(Context context) {
        return context != null
                && !isTvDevice(context)
                && hasCachedPremium(context);
    }

    public static boolean isTvDevice(Context context) {
        if (context == null) {
            return false;
        }
        UiModeManager manager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        return manager != null
                && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    public static void ensureTvHost(Context context) {
        if (context == null || !isTvDevice(context)) {
            return;
        }

        if (!hasCachedPremium(context)) {
            stopTvHost(context);
            return;
        }

        synchronized (LOCK) {
            if (tvHost == null) {
                tvHost =
                        new StreamixRemoteTvHost(
                                context.getApplicationContext()
                        );
                tvHost.setListener(hostListener);
            }
            tvHost.start();
        }
    }


    public static void stopTvHost(Context context) {
        if (context == null || !isTvDevice(context)) {
            return;
        }

        synchronized (LOCK) {
            if (tvHost != null) {
                tvHost.stop();
                tvHost = null;
            }
        }
    }


    public static void onEntitlementChanged(Context context) {
        if (context == null) {
            return;
        }

        boolean premium =
                StreamixSession.isLoggedIn(context)
                        &&
                StreamixSession.isPro(context);

        if (!premium) {
            StreamixRemotePairingStore.setPlayOnTvEnabled(
                    context,
                    false
            );

            StreamixSettings.setUsePrivateServerForTv(
                    context,
                    false
            );

            if (isTvDevice(context)) {
                /*
                 * The phone-supplied private engine is Premium-only.
                 * On downgrade the TV safely returns to bundled TorrServer
                 * and the copied password is removed from secure storage.
                 */
                StreamixSettings.applyTvRemoteBundledEngine(
                        context
                );

                SecureTokenStore.clearTvRemotePrivateServerPassword(
                        context
                );
            }
        }

        if (isTvDevice(context)) {
            if (premium) {
                ensureTvHost(context);
            } else {
                stopTvHost(context);
            }
        }
    }

    public static void registerTvListener(Context context, TvEventListener listener) {
        if (context == null || listener == null || !isTvDevice(context)) {
            return;
        }

        synchronized (LOCK) {
            activeTvListener =
                    new WeakReference<TvEventListener>(
                            listener
                    );

            if (context instanceof Activity) {
                activeTvActivity =
                        new WeakReference<Activity>(
                                (Activity) context
                        );
            }
        }
    }

    public static void unregisterTvListener(TvEventListener listener) {
        synchronized (LOCK) {
            TvEventListener current =
                    activeTvListener.get();

            if (current == listener) {
                activeTvListener =
                        new WeakReference<TvEventListener>(
                                null
                        );

                activeTvActivity =
                        new WeakReference<Activity>(
                                null
                        );
            }
        }
    }

    /**
     * Used by TV screens such as SettingsActivity that need to host a Remote
     * TV confirmation dialog but do not consume navigation/play callbacks.
     */
    public static void registerTvUiHost(
            Activity activity) {

        if (
                activity == null
                        ||
                !isTvDevice(activity)
        ) {
            return;
        }

        synchronized (LOCK) {
            activeTvActivity =
                    new WeakReference<Activity>(
                            activity
                    );
        }

        ensureTvHost(
                activity
        );
    }

    public static void unregisterTvUiHost(
            Activity activity) {

        if (activity == null) {
            return;
        }

        synchronized (LOCK) {
            Activity current =
                    activeTvActivity.get();

            if (current == activity) {
                activeTvActivity =
                        new WeakReference<Activity>(
                                null
                        );
            }
        }
    }

    public static boolean isPlayOnTvEnabled(Context context) {
        return context != null
                && !isTvDevice(context)
                && hasCachedPremium(context)
                && StreamixRemotePairingStore.isPlayOnTvEnabled(context);
    }

    public static StreamixRemoteDevice getSelectedTv(Context context) {
        return context == null ? null : StreamixRemotePairingStore.getSelectedTv(context);
    }

    public static void setPlayOnTvEnabled(Context context, boolean enabled) {
        if (context == null) {
            return;
        }

        boolean allow =
                enabled
                        &&
                hasCachedPremium(context);

        StreamixRemotePairingStore.setPlayOnTvEnabled(
                context,
                allow
        );
    }

    public static void disconnectSelectedTv(Context context) {
        if (context != null) {
            StreamixRemotePairingStore.clearSelectedTv(context);
        }
    }

    public static void sendCommand(
            final Context context,
            final String command,
            final SendCallback callback) {

        if (context == null) {
            if (callback != null) callback.onError("Context is unavailable.");
            return;
        }

        if (
                !hasCachedPremium(context)
        ) {
            StreamixRemotePairingStore.setPlayOnTvEnabled(
                    context,
                    false
            );

            if (callback != null) {
                callback.onError(
                        "Remote TV requires an active Streamix Premium subscription."
                );
            }
            return;
        }

        final StreamixRemoteDevice device = StreamixRemotePairingStore.getSelectedTv(context);
        if (device == null || !device.hasPairing() || !device.hasEndpoint()) {
            if (callback != null) callback.onError("No paired TV is connected.");
            return;
        }

        StreamixRemoteClient.sendCommand(
                context,
                device,
                command,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject response) {
                        if (callback != null) callback.onSuccess();
                    }

                    @Override
                    public void onError(String message) {
                        if (callback != null) callback.onError(message);
                    }
                }
        );
    }

    public static void sendPlayMedia(
            final Context context,
            final StreamixRemoteMedia media,
            final SendCallback callback) {

        if (context == null) {
            if (callback != null) callback.onError("Context is unavailable.");
            return;
        }

        if (
                !hasCachedPremium(context)
        ) {
            StreamixRemotePairingStore.setPlayOnTvEnabled(
                    context,
                    false
            );

            if (callback != null) {
                callback.onError(
                        "Remote TV requires an active Streamix Premium subscription."
                );
            }
            return;
        }

        final StreamixRemoteDevice device = StreamixRemotePairingStore.getSelectedTv(context);
        if (device == null || !device.hasPairing() || !device.hasEndpoint()) {
            if (callback != null) callback.onError("Remote TV is not connected. Open Remote TV and scan again.");
            return;
        }

        StreamixRemoteClient.sendPlayMedia(
                context,
                device,
                media,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject response) {
                        if (callback != null) callback.onSuccess();
                    }

                    @Override
                    public void onError(String message) {
                        if (callback != null) callback.onError(message);
                    }
                }
        );
    }

    public static boolean hasSelectedTvReadyForLocalPlayback(
            Context context) {

        if (context == null) {
            return false;
        }

        StreamixRemoteDevice device =
                StreamixRemotePairingStore.getSelectedTv(context);

        return device != null
                && device.hasPairing()
                && device.hasEndpoint();
    }


    public static String getSelectedTvHost(
            Context context) {

        StreamixRemoteDevice device =
                context == null
                        ? null
                        : StreamixRemotePairingStore.getSelectedTv(context);

        if (
                device == null
                        || device.host == null
        ) {
            return "";
        }

        return device.host.trim();
    }


    public static void sendPlayLocalDownload(
            final Context context,
            final StreamixRemoteMedia media,
            final SendCallback callback) {

        if (context == null) {
            if (callback != null) {
                callback.onError("Context is unavailable.");
            }
            return;
        }

        /*
         * Offline Watch on TV uses the already-saved account entitlement.
         * Do not turn this button into a live Internet entitlement check.
         */
        if (!hasCachedPremium(context)) {
            if (callback != null) {
                callback.onError(
                        "Watch on TV requires an active Streamix Premium subscription."
                );
            }
            return;
        }

        if (
                media == null
                        || !media.isLocalDownload()
        ) {
            if (callback != null) {
                callback.onError(
                        "Local download playback information is invalid."
                );
            }
            return;
        }

        final StreamixRemoteDevice device =
                StreamixRemotePairingStore.getSelectedTv(context);

        if (
                device == null
                        || !device.hasPairing()
                        || !device.hasEndpoint()
        ) {
            if (callback != null) {
                callback.onError("No paired TV is connected.");
            }
            return;
        }

        StreamixRemoteClient.sendPlayLocalDownload(
                context,
                device,
                media,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject response) {
                        if (callback != null) {
                            callback.onSuccess();
                        }
                    }

                    @Override
                    public void onError(String message) {
                        if (callback != null) {
                            callback.onError(message);
                        }
                    }
                }
        );
    }


    public static void openLocalDownloadPlayback(
            Context context,
            StreamixRemoteMedia media) {

        if (
                context == null
                        || media == null
                        || !media.isLocalDownload()
        ) {
            return;
        }

        Intent intent =
                new Intent(
                        context,
                        PlayerActivity.class
                );

        /*
         * Keep offline_playback=true so PlayerActivity skips backend leases,
         * provider resolution, TorrServer and remote progress API calls.
         */
        intent.putExtra("offline_playback", true);
        intent.putExtra("offline_lan_playback", true);
        intent.putExtra("offline_lan_url", media.localStreamUrl);
        intent.putExtra("offline_lan_progress_url", media.localProgressUrl);
        intent.putExtra("offline_mime_type", media.mimeType);
        intent.putExtra("offline_file_name", media.fileName);
        intent.putExtra("download_id", media.downloadId);
        intent.putExtra("media_type", media.mediaType);
        intent.putExtra("tmdb_id", media.tmdbId);
        intent.putExtra("title", media.title);
        intent.putExtra("poster_url", media.posterUrl);
        intent.putExtra("backdrop_url", media.backdropUrl);
        intent.putExtra("resume_seconds", Math.max(0, media.resumeSeconds));

        if ("tv".equalsIgnoreCase(media.mediaType)) {
            intent.putExtra("season_number", media.seasonNumber);
            intent.putExtra("episode_number", media.episodeNumber);
            intent.putExtra("episode_tmdb_id", media.episodeTmdbId);
            intent.putExtra("episode_title", media.episodeTitle);
            intent.putExtra("episode_still_url", media.stillUrl);
        }

        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }

        context.startActivity(intent);
    }


    public static boolean dispatchNavigationKey(Activity activity, String command) {
        if (activity == null || command == null) {
            return false;
        }

        int keyCode;
        if (StreamixRemoteProtocol.COMMAND_UP.equals(command)) {
            keyCode = KeyEvent.KEYCODE_DPAD_UP;
        } else if (StreamixRemoteProtocol.COMMAND_DOWN.equals(command)) {
            keyCode = KeyEvent.KEYCODE_DPAD_DOWN;
        } else if (StreamixRemoteProtocol.COMMAND_LEFT.equals(command)) {
            keyCode = KeyEvent.KEYCODE_DPAD_LEFT;
        } else if (StreamixRemoteProtocol.COMMAND_RIGHT.equals(command)) {
            keyCode = KeyEvent.KEYCODE_DPAD_RIGHT;
        } else if (StreamixRemoteProtocol.COMMAND_OK.equals(command)) {
            keyCode = KeyEvent.KEYCODE_DPAD_CENTER;
        } else {
            return false;
        }

        long now = android.os.SystemClock.uptimeMillis();
        activity.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        activity.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        return true;
    }

    public static void showPairingCodeDialog(
            final Activity activity,
            String code,
            String controllerName) {

        if (activity == null || activity.isFinishing()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed()) {
            return;
        }

        Dialog previous = activePairingDialog.get();
        if (previous != null && previous.isShowing()) {
            try {
                previous.dismiss();
            } catch (Throwable ignored) {
            }
        }

        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_remote_pair_code_tv);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);

        final TextView controller =
                (TextView) dialog.findViewById(R.id.remoteTvPairControllerName);
        final TextView codeText =
                (TextView) dialog.findViewById(R.id.remoteTvPairCode);
        final TextView done =
                (TextView) dialog.findViewById(R.id.remoteTvPairDone);

        String name = controllerName == null || controllerName.trim().isEmpty()
                ? "Streamix Mobile"
                : controllerName.trim();
        String value = code == null ? "" : code.trim();

        if (controller != null) {
            controller.setText(name + " wants to connect to this TV");
        }

        if (codeText != null) {
            codeText.setText(formatPairingCode(value));
        }

        if (done != null) {
            done.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (dialog.isShowing()) {
                        dialog.dismiss();
                    }
                }
            });
        }

        dialog.show();
        activePairingDialog = new WeakReference<Dialog>(dialog);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams params = window.getAttributes();
            params.width = isTvDevice(activity)
                    ? Math.min(
                            activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 96),
                            dp(activity, 620)
                    )
                    : WindowManager.LayoutParams.MATCH_PARENT;
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.gravity = Gravity.CENTER;
            params.dimAmount = 0.78f;
            window.setAttributes(params);
        }

        if (done != null && isTvDevice(activity)) {
            done.requestFocus();
        }

        new Handler(Looper.getMainLooper()).postDelayed(
                new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing()) {
                            return;
                        }
                        if (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed()) {
                            return;
                        }
                        if (dialog.isShowing()) {
                            dialog.dismiss();
                        }
                    }
                },
                120000L
        );
    }

    static int requestTvEngineConfirmation(
            final StreamixRemoteEngineConfig config) {

        final Activity activity =
                activeTvActivity.get();

        if (
                activity == null
                        ||
                activity.isFinishing()
                        ||
                (
                Build.VERSION.SDK_INT >= 17
                        &&
                activity.isDestroyed()
                )
        ) {
            return ENGINE_CONFIRM_UNAVAILABLE;
        }

        final CountDownLatch latch =
                new CountDownLatch(
                        1
                );

        final AtomicInteger decision =
                new AtomicInteger(
                        ENGINE_CONFIRM_DECLINED
                );

        final AtomicBoolean answered =
                new AtomicBoolean(
                        false
                );

        MAIN.post(
                new Runnable() {
                    @Override
                    public void run() {
                        showTvEngineConfirmationDialog(
                                activity,
                                config,
                                decision,
                                answered,
                                latch
                        );
                    }
                }
        );

        try {
            boolean completed =
                    latch.await(
                            60L,
                            TimeUnit.SECONDS
                    );

            if (!completed) {
                MAIN.post(
                        new Runnable() {
                            @Override
                            public void run() {
                                Dialog dialog =
                                        activeEngineDialog.get();

                                if (
                                        dialog != null
                                                &&
                                        dialog.isShowing()
                                ) {
                                    try {
                                        dialog.dismiss();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        }
                );

                return ENGINE_CONFIRM_TIMEOUT;
            }

            return decision.get();

        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return ENGINE_CONFIRM_TIMEOUT;
        }
    }


    private static void showTvEngineConfirmationDialog(
            final Activity activity,
            final StreamixRemoteEngineConfig config,
            final AtomicInteger decision,
            final AtomicBoolean answered,
            final CountDownLatch latch) {

        if (
                activity == null
                        ||
                activity.isFinishing()
                        ||
                (
                Build.VERSION.SDK_INT >= 17
                        &&
                activity.isDestroyed()
                )
        ) {
            if (
                    answered.compareAndSet(
                            false,
                            true
                    )
            ) {
                decision.set(
                        ENGINE_CONFIRM_UNAVAILABLE
                );

                latch.countDown();
            }
            return;
        }

        Dialog previous =
                activeEngineDialog.get();

        if (
                previous != null
                        &&
                previous.isShowing()
        ) {
            try {
                previous.dismiss();
            } catch (Throwable ignored) {
            }
        }

        final Dialog dialog =
                new Dialog(
                        activity
                );

        dialog.requestWindowFeature(
                Window.FEATURE_NO_TITLE
        );

        dialog.setCancelable(
                true
        );

        dialog.setCanceledOnTouchOutside(
                false
        );

        LinearLayout root =
                new LinearLayout(
                        activity
                );

        root.setOrientation(
                LinearLayout.VERTICAL
        );

        root.setPadding(
                dp(activity, 28),
                dp(activity, 26),
                dp(activity, 28),
                dp(activity, 26)
        );

        root.setBackground(
                roundedBackground(
                        Color.rgb(18, 18, 23),
                        Color.rgb(49, 49, 58),
                        dp(activity, 20)
                )
        );

        ImageView icon =
                new ImageView(
                        activity
                );

        icon.setImageResource(
                R.drawable.ic_settings_server
        );

        icon.setColorFilter(
                Color.rgb(213, 234, 50)
        );

        icon.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        LinearLayout.LayoutParams iconParams =
                new LinearLayout.LayoutParams(
                        dp(activity, 50),
                        dp(activity, 50)
                );

        iconParams.gravity =
                Gravity.CENTER_HORIZONTAL;

        root.addView(
                icon,
                iconParams
        );

        TextView title =
                new TextView(
                        activity
                );

        boolean privateMode =
                config != null
                        &&
                config.isPrivate();

        title.setText(
                privateMode
                        ?
                "Use private TorrServer?"
                        :
                "Return to bundled TorrServer?"
        );

        title.setTextColor(
                Color.WHITE
        );

        title.setTextSize(
                22f
        );

        title.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        title.setGravity(
                Gravity.CENTER
        );

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        titleParams.topMargin =
                dp(activity, 14);

        root.addView(
                title,
                titleParams
        );

        TextView body =
                new TextView(
                        activity
                );

        if (privateMode) {
            String server =
                    config == null
                            ?
                    ""
                            :
                    config.serverUrl;

            body.setText(
                    "Streamix Mobile wants this TV to use the private TorrServer below as its streaming engine.\n\n"
                            +
                    server
                            +
                    "\n\nThis setting stays on this TV until you change it again."
            );
        } else {
            body.setText(
                    "Streamix Mobile wants this TV to stop using the phone-supplied private server and return to the bundled TorrServer."
            );
        }

        body.setTextColor(
                Color.rgb(190, 190, 198)
        );

        body.setTextSize(
                15f
        );

        body.setGravity(
                Gravity.CENTER
        );

        body.setLineSpacing(
                0f,
                1.14f
        );

        LinearLayout.LayoutParams bodyParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        bodyParams.topMargin =
                dp(activity, 12);

        root.addView(
                body,
                bodyParams
        );

        LinearLayout actions =
                new LinearLayout(
                        activity
                );

        actions.setOrientation(
                LinearLayout.HORIZONTAL
        );

        actions.setGravity(
                Gravity.CENTER
        );

        TextView no =
                engineDialogButton(
                        activity,
                        "No",
                        false
                );

        TextView yes =
                engineDialogButton(
                        activity,
                        privateMode
                                ?
                        "Yes, use it"
                                :
                        "Yes, use bundled",
                        true
                );

        LinearLayout.LayoutParams noParams =
                new LinearLayout.LayoutParams(
                        0,
                        dp(activity, 52),
                        1f
                );

        LinearLayout.LayoutParams yesParams =
                new LinearLayout.LayoutParams(
                        0,
                        dp(activity, 52),
                        1.3f
                );

        yesParams.leftMargin =
                dp(activity, 12);

        actions.addView(
                no,
                noParams
        );

        actions.addView(
                yes,
                yesParams
        );

        /*
         * Android TV:
         * do not rely on the framework guessing horizontal focus inside a
         * dynamically-created Dialog. Wire the D-pad path explicitly.
         */
        no.setFocusable(true);
        no.setFocusableInTouchMode(false);
        yes.setFocusable(true);
        yes.setFocusableInTouchMode(false);

        no.setOnKeyListener(
                new View.OnKeyListener() {
                    @Override
                    public boolean onKey(
                            View v,
                            int keyCode,
                            android.view.KeyEvent event) {

                        if (
                                event == null
                                        ||
                                event.getAction()
                                        !=
                                android.view.KeyEvent.ACTION_DOWN
                        ) {
                            return false;
                        }

                        if (
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                        ) {
                            yes.requestFocus();
                            return true;
                        }

                        if (
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_CENTER
                                        ||
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_ENTER
                        ) {
                            v.performClick();
                            return true;
                        }

                        return false;
                    }
                }
        );

        yes.setOnKeyListener(
                new View.OnKeyListener() {
                    @Override
                    public boolean onKey(
                            View v,
                            int keyCode,
                            android.view.KeyEvent event) {

                        if (
                                event == null
                                        ||
                                event.getAction()
                                        !=
                                android.view.KeyEvent.ACTION_DOWN
                        ) {
                            return false;
                        }

                        if (
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_LEFT
                        ) {
                            no.requestFocus();
                            return true;
                        }

                        if (
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_CENTER
                                        ||
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_ENTER
                        ) {
                            v.performClick();
                            return true;
                        }

                        return false;
                    }
                }
        );

        LinearLayout.LayoutParams actionsParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );

        actionsParams.topMargin =
                dp(activity, 24);

        root.addView(
                actions,
                actionsParams
        );

        no.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (
                                answered.compareAndSet(
                                        false,
                                        true
                                )
                        ) {
                            decision.set(
                                    ENGINE_CONFIRM_DECLINED
                            );

                            latch.countDown();
                        }

                        if (dialog.isShowing()) {
                            dialog.dismiss();
                        }
                    }
                }
        );

        yes.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (
                                answered.compareAndSet(
                                        false,
                                        true
                                )
                        ) {
                            decision.set(
                                    ENGINE_CONFIRM_ACCEPTED
                            );

                            latch.countDown();
                        }

                        if (dialog.isShowing()) {
                            dialog.dismiss();
                        }
                    }
                }
        );

        dialog.setOnKeyListener(
                new android.content.DialogInterface.OnKeyListener() {
                    @Override
                    public boolean onKey(
                            android.content.DialogInterface ignored,
                            int keyCode,
                            android.view.KeyEvent event) {

                        if (
                                event == null
                                        ||
                                event.getAction()
                                        !=
                                android.view.KeyEvent.ACTION_DOWN
                        ) {
                            return false;
                        }

                        if (
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_LEFT
                        ) {
                            no.requestFocus();
                            return true;
                        }

                        if (
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                                        ||
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_UP
                                        ||
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_DOWN
                        ) {
                            yes.requestFocus();
                            return true;
                        }

                        if (
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_DPAD_CENTER
                                        ||
                                keyCode
                                        ==
                                android.view.KeyEvent.KEYCODE_ENTER
                        ) {
                            if (no.hasFocus()) {
                                no.performClick();
                            } else {
                                yes.performClick();
                            }
                            return true;
                        }

                        return false;
                    }
                }
        );

        dialog.setOnCancelListener(
                new android.content.DialogInterface.OnCancelListener() {
                    @Override
                    public void onCancel(
                            android.content.DialogInterface ignored) {

                        if (
                                answered.compareAndSet(
                                        false,
                                        true
                                )
                        ) {
                            decision.set(
                                    ENGINE_CONFIRM_DECLINED
                            );

                            latch.countDown();
                        }
                    }
                }
        );

        dialog.setContentView(
                root
        );

        dialog.show();

        activeEngineDialog =
                new WeakReference<Dialog>(
                        dialog
                );

        Window window =
                dialog.getWindow();

        if (window != null) {
            window.setBackgroundDrawableResource(
                    android.R.color.transparent
            );

            window.addFlags(
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND
            );

            WindowManager.LayoutParams params =
                    window.getAttributes();

            params.width =
                    Math.min(
                            activity
                                    .getResources()
                                    .getDisplayMetrics()
                                    .widthPixels
                                    -
                            dp(activity, 100),
                            dp(activity, 650)
                    );

            params.height =
                    WindowManager.LayoutParams.WRAP_CONTENT;

            params.gravity =
                    Gravity.CENTER;

            params.dimAmount =
                    0.78f;

            window.setAttributes(
                    params
            );
        }

        /*
         * requestFocus() before/at Dialog.show() is unreliable on several
         * Android TV firmwares. Post it after the window has been attached.
         */
        yes.postDelayed(
                new Runnable() {
                    @Override
                    public void run() {
                        if (
                                dialog.isShowing()
                                        &&
                                yes.isEnabled()
                        ) {
                            yes.requestFocus();
                        }
                    }
                },
                120L
        );
    }


    static TextView engineDialogButton(
            final Context context,
            String text,
            final boolean primaryAction) {

        final TextView view =
                new TextView(
                        context
                );

        view.setText(
                text
        );

        view.setTextSize(
                14f
        );

        view.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        view.setGravity(
                Gravity.CENTER
        );

        view.setFocusable(
                true
        );

        view.setFocusableInTouchMode(
                false
        );

        view.setClickable(
                true
        );

        view.setSingleLine(
                true
        );

        /*
         * Unfocused state is intentionally dark on TV.
         * The lime focus state makes it obvious where the D-pad cursor is.
         */
        applyEngineDialogButtonFocus(
                context,
                view,
                false,
                primaryAction
        );

        view.setOnFocusChangeListener(
                new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(
                            View v,
                            boolean hasFocus) {

                        applyEngineDialogButtonFocus(
                                context,
                                view,
                                hasFocus,
                                primaryAction
                        );

                        if (hasFocus) {
                            view.animate()
                                    .scaleX(1.045f)
                                    .scaleY(1.045f)
                                    .setDuration(110L)
                                    .start();
                        } else {
                            view.animate()
                                    .scaleX(1f)
                                    .scaleY(1f)
                                    .setDuration(90L)
                                    .start();
                        }
                    }
                }
        );

        return view;
    }


    static void applyEngineDialogButtonFocus(
            Context context,
            TextView view,
            boolean focused,
            boolean primaryAction) {

        if (
                context == null
                        ||
                view == null
        ) {
            return;
        }

        if (focused) {
            view.setTextColor(
                    Color.rgb(18, 18, 18)
            );

            view.setBackground(
                    roundedBackground(
                            Color.rgb(213, 234, 50),
                            Color.rgb(229, 246, 85),
                            dp(context, 12)
                    )
            );

            return;
        }

        view.setTextColor(
                primaryAction
                        ?
                Color.rgb(213, 234, 50)
                        :
                Color.WHITE
        );

        view.setBackground(
                roundedBackground(
                        primaryAction
                                ?
                        Color.rgb(30, 31, 25)
                                :
                        Color.rgb(34, 34, 42),
                        primaryAction
                                ?
                        Color.rgb(77, 84, 35)
                                :
                        Color.rgb(57, 57, 68),
                        dp(context, 12)
                )
        );
    }


    static GradientDrawable roundedBackground(
            int fill,
            int stroke,
            int radiusPx) {

        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(
                fill
        );

        drawable.setCornerRadius(
                radiusPx
        );

        drawable.setStroke(
                1,
                stroke
        );

        return drawable;
    }


    private static String formatPairingCode(String code) {
        String value = code == null ? "" : code.trim();
        if (value.length() == 6) {
            return value.substring(0, 3) + "  " + value.substring(3);
        }
        return value;
    }

    static int dp(Context context, float value) {
        if (context == null) {
            return Math.round(value);
        }
        return Math.round(
                value * context.getResources().getDisplayMetrics().density
        );
    }

    public static void openRemoteTvScreen(Context context) {
        if (context == null) {
            return;
        }
        Intent intent = new Intent(context, RemoteTvActivity.class);
        if (!(context instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    public static void toast(Context context, String message) {
        StreamixRemoteUi.showMessage(context, message);
    }

    private static final StreamixRemoteTvHost.Listener hostListener =
            new StreamixRemoteTvHost.Listener() {
                @Override
                public void onPairingCode(String code, String controllerName) {
                    TvEventListener listener = activeTvListener.get();
                    if (listener != null) {
                        listener.onRemotePairingCode(code, controllerName);
                    }
                }

                @Override
                public void onRemoteCommand(String command) {
                    TvEventListener listener = activeTvListener.get();
                    if (listener != null) {
                        listener.onRemoteCommand(command);
                    }
                }

                @Override
                public void onRemotePlay(StreamixRemoteMedia media) {
                    TvEventListener listener = activeTvListener.get();
                    if (listener != null) {
                        listener.onRemotePlay(media);
                    }
                }

                @Override
                public void onHostStateChanged(boolean running, String message) {
                    TvEventListener listener = activeTvListener.get();
                    if (listener != null) {
                        listener.onRemoteHostStateChanged(running, message);
                    }
                }
            };
}
