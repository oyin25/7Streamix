package org.mayweb.streamix.playback;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import org.mayweb.streamix.ApiConfig;
import org.mayweb.streamix.PlayerActivity;
import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.addon.ui.AddonTransferTvDialog;
import org.mayweb.streamix.preload.PlaybackPreloader;
import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.torrent.LocalTorrentPlaybackResolver;
import org.mayweb.streamix.torrent.RecentTorrentStore;
import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.remote.StreamixRemoteMedia;
import org.mayweb.streamix.remote.StreamixRemoteDevice;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


/**
 * Single playback entry point for Streamix surfaces outside DetailsActivity.
 *
 * Stage 13 callers:
 * - Home hero Play / Resume
 * - Continue Watching
 *
 * The important rule is that these callers no longer open PlayerActivity
 * directly. The router resolves the exact playback identity, prepares the same
 * add-on/TorrServer/Real-Debrid source engine used by DetailsActivity, and only
 * then hands the already-prepared result to the configured player.
 */
public final class StreamixMediaRouter {

    private static final String TAG = "StreamixMediaRouter";

    private static final Handler MAIN =
            new Handler(
                    Looper.getMainLooper()
            );

    private static final ExecutorService EXECUTOR =
            Executors.newSingleThreadExecutor();

    private static final Object LOCK =
            new Object();

    private static int generation = 0;

    /*
     * Progressive source discovery can continue after a stream becomes ready.
     * Guard the player handoff so a later provider result cannot open a second
     * PlayerActivity for the same user tap.
     */
    private static int playbackLaunchGeneration = -1;

    private static Dialog activeRemoteUnavailableDialog;

    private static String activePreloadKey = "";
    private static PlaybackLaunchDialog activeDialog;

    private static int addonTransferDialogGeneration =
            -1;

    private static boolean externalClaimOwned = false;
    private static long externalLaunchElapsed = 0L;

    private static final String PREFS =
            "streamix_playback_identity_v1";

    private static final String IMDB_PREFIX =
            "imdb_";

    private static final int CONNECT_TIMEOUT_MS = 6500;
    private static final int READ_TIMEOUT_MS = 10000;

    private StreamixMediaRouter() {
    }


    // =====================================================================
    // REQUEST
    // =====================================================================

    public static final class Request {

        public int tmdbId = 0;
        public String mediaType = "movie";

        public String title = "";
        public String showTitle = "";

        public String posterUrl = "";
        public String backdropUrl = "";

        public String releaseDate = "";
        public String releaseYear = "";

        public int seasonNumber = -1;
        public int episodeNumber = 0;
        public int episodeTmdbId = 0;

        public String episodeTitle = "";
        public String stillUrl = "";

        public int resumeSeconds = 0;

        public String imdbId = "";

        public Request() {
        }

        public boolean isSeries() {
            return "tv".equalsIgnoreCase(
                    normalizeMediaType(mediaType)
            );
        }

        public boolean hasExactEpisode() {
            return isSeries()
                    &&
                    seasonNumber >= 0
                    &&
                    episodeNumber > 0;
        }

        public String displayTitle() {

            if (
                    isSeries()
                            &&
                    !safe(showTitle).isEmpty()
            ) {
                return safe(showTitle);
            }

            if (!safe(title).isEmpty()) {
                return safe(title);
            }

            return isSeries()
                    ?
                    "TV Series"
                    :
                    "Movie";
        }
    }


    /**
     * Public control-plane identity used by features such as Downloads.
     *
     * This exposes only the resolved IMDb/Stremio video identity. It does not
     * expose or resolve media URLs, so callers can keep using their own local
     * source lifecycle while sharing the same TMDB -> IMDb fallback logic as
     * Home/Continue Watching.
     */
    public static final class SourceIdentity {

        private final String imdbId;
        private final String videoId;
        private final String sourceMediaType;
        private final int seasonNumber;
        private final int episodeNumber;

        private SourceIdentity(
                String imdbId,
                String videoId,
                String sourceMediaType,
                int seasonNumber,
                int episodeNumber) {

            this.imdbId = safe(imdbId);
            this.videoId = safe(videoId);
            this.sourceMediaType = safe(sourceMediaType);
            this.seasonNumber = seasonNumber;
            this.episodeNumber = episodeNumber;
        }

        public String getImdbId() {
            return imdbId;
        }

        public String getVideoId() {
            return videoId;
        }

        public String getSourceMediaType() {
            return sourceMediaType;
        }

        public int getSeasonNumber() {
            return seasonNumber;
        }

        public int getEpisodeNumber() {
            return episodeNumber;
        }
    }


    public interface IdentityCallback {
        void onReady(SourceIdentity identity);
        void onError(String message);
    }


    public static void resolveSourceIdentity(
            final Context context,
            final Request request,
            final IdentityCallback callback) {

        if (context == null || request == null || callback == null) {
            return;
        }

        resolveTargetAsync(
                context.getApplicationContext(),
                request,
                new ResolveCallback() {
                    @Override
                    public void onReady(
                            final ResolvedTarget target) {

                        MAIN.post(
                                new Runnable() {
                                    @Override
                                    public void run() {

                                        if (target == null) {
                                            callback.onError(
                                                    "Playback identity could not be resolved."
                                            );
                                            return;
                                        }

                                        callback.onReady(
                                                new SourceIdentity(
                                                        target.imdbId,
                                                        target.videoId,
                                                        target.sourceMediaType,
                                                        target.seasonNumber,
                                                        target.episodeNumber
                                                )
                                        );
                                    }
                                }
                        );
                    }

                    @Override
                    public void onError(
                            final String message) {

                        MAIN.post(
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        callback.onError(
                                                safe(message).isEmpty()
                                                        ? "Playback identity could not be resolved."
                                                        : message
                                        );
                                    }
                                }
                        );
                    }
                }
        );
    }


    private static final class ResolvedTarget {

        Request request;
        String imdbId = "";
        String videoId = "";

        String sourceMediaType = "movie";

        int seasonNumber = -1;
        int episodeNumber = 0;

        int episodeTmdbId = 0;
        String episodeTitle = "";
        String stillUrl = "";
    }


    private interface ResolveCallback {
        void onReady(ResolvedTarget target);
        void onError(String message);
    }


    // =====================================================================
    // PUBLIC
    // =====================================================================

    public static void play(
            final Context context,
            final Request request) {

        if (context == null || request == null) {
            return;
        }

        final Request localCopy =
                copyRequest(
                        request
                );

        if (
                routeToRemoteTvIfEnabled(
                        context,
                        request,
                        new Runnable() {
                            @Override
                            public void run() {
                                playLocal(
                                        context,
                                        localCopy
                                );
                            }
                        }
                )
        ) {
            return;
        }

        playLocal(
                context,
                localCopy
        );
    }


    /**
     * Starts playback on this Android device even when the phone has a Remote
     * TV selected. TV-side receivers use this entry point so a remotely
     * requested title can never bounce back to another TV.
     */
    public static void playLocal(
            Context context,
            Request request) {

        if (context == null || request == null) {
            return;
        }

        final Context appContext =
                context.getApplicationContext();

        final Activity activity =
                context instanceof Activity
                        ?
                (Activity) context
                        :
                null;

        if (request.tmdbId <= 0) {
            showFailure(
                    activity,
                    "This title is missing its TMDB identity."
            );
            return;
        }

        if (
                "person".equalsIgnoreCase(
                        safe(request.mediaType)
                )
        ) {
            showFailure(
                    activity,
                    "This item cannot be played."
            );
            return;
        }

        final int myGeneration;

        synchronized (LOCK) {
            generation++;
            myGeneration = generation;
            addonTransferDialogGeneration = -1;
            playbackLaunchGeneration = -1;
        }

        /*
         * A second rapid tap should not leave the first speculative torrent
         * running in the background.
         */
        cancelActivePreparation(
                appContext,
                false
        );

        showDialog(
                activity,
                request.displayTitle()
        );

        updateDialog(
                myGeneration,
                PlaybackLaunchDialog.STEP_IDENTITY,
                "Preparing playback",
                "Checking title and episode identity",
                ""
        );

        resolveTargetAsync(
                appContext,
                request,
                new ResolveCallback() {
                    @Override
                    public void onReady(
                            final ResolvedTarget target) {

                        MAIN.post(
                                new Runnable() {
                                    @Override
                                    public void run() {

                                        if (!isCurrent(myGeneration)) {
                                            return;
                                        }

                                        prepareResolvedTarget(
                                                appContext,
                                                activity,
                                                target,
                                                myGeneration
                                        );
                                    }
                                }
                        );
                    }

                    @Override
                    public void onError(
                            final String message) {

                        MAIN.post(
                                new Runnable() {
                                    @Override
                                    public void run() {

                                        if (!isCurrent(myGeneration)) {
                                            return;
                                        }

                                        updateDialog(
                                                myGeneration,
                                                PlaybackLaunchDialog.STEP_ERROR,
                                                "Unable to prepare playback",
                                                safe(message).isEmpty()
                                                        ?
                                                "Playback identity could not be resolved."
                                                        :
                                                message,
                                                ""
                                        );
                                    }
                                }
                        );
                    }
                }
        );
    }


    public static boolean routeToRemoteTvIfEnabled(
            final Context context,
            final Request request) {

        return routeToRemoteTvIfEnabled(
                context,
                request,
                null
        );
    }


    /**
     * Attempts Play on TV.
     *
     * The method returns true once Remote TV owns this user action. If the TV
     * later proves unreachable, Streamix shows a custom fallback dialog instead
     * of silently eating the Play tap.
     */
    public static boolean routeToRemoteTvIfEnabled(
            final Context context,
            final Request request,
            final Runnable localFallback) {

        if (context == null || request == null) {
            return false;
        }

        if (!StreamixRemoteManager.isPlayOnTvEnabled(context)) {
            return false;
        }

        final StreamixRemoteMedia media =
                new StreamixRemoteMedia();

        media.tmdbId =
                request.tmdbId;

        media.mediaType =
                normalizeMediaType(
                        request.mediaType
                );

        media.title =
                safe(request.title);

        media.showTitle =
                safe(request.showTitle);

        media.posterUrl =
                safe(request.posterUrl);

        media.backdropUrl =
                safe(request.backdropUrl);

        media.releaseDate =
                safe(request.releaseDate);

        media.releaseYear =
                safe(request.releaseYear);

        media.seasonNumber =
                request.seasonNumber;

        media.episodeNumber =
                request.episodeNumber;

        media.episodeTmdbId =
                request.episodeTmdbId;

        media.episodeTitle =
                safe(request.episodeTitle);

        media.stillUrl =
                safe(request.stillUrl);

        media.resumeSeconds =
                Math.max(
                        0,
                        request.resumeSeconds
                );

        media.imdbId =
                normalizeImdbId(
                        request.imdbId
                );

        final StreamixRemoteDevice selectedTv =
                StreamixRemoteManager.getSelectedTv(
                        context
                );

        StreamixRemoteManager.sendPlayMedia(
                context,
                media,
                new StreamixRemoteManager.SendCallback() {

                    @Override
                    public void onSuccess() {

                        String name =
                                selectedTv != null
                                        &&
                                !safe(
                                        selectedTv.displayName
                                ).isEmpty()
                                        ?
                                selectedTv.displayName
                                        :
                                "TV";

                        StreamixRemoteManager.toast(
                                context,
                                "Playing on "
                                        +
                                name
                        );
                    }

                    @Override
                    public void onError(
                            final String message) {

                        MAIN.post(
                                new Runnable() {
                                    @Override
                                    public void run() {

                                        showRemoteUnavailableDialog(
                                                context,
                                                request,
                                                message,
                                                localFallback
                                        );
                                    }
                                }
                        );
                    }
                }
        );

        return true;
    }


    private static void showRemoteUnavailableDialog(
            Context context,
            final Request request,
            String errorMessage,
            final Runnable localFallback) {

        if (!(context instanceof Activity)) {

            StreamixRemoteManager.toast(
                    context,
                    "Remote TV is unavailable. Make sure both devices are on the same Wi-Fi."
            );

            return;
        }

        final Activity activity =
                (Activity) context;

        if (
                activity.isFinishing()
                        ||
                (
                android.os.Build.VERSION.SDK_INT >= 17
                        &&
                activity.isDestroyed()
                )
        ) {
            return;
        }

        if (
                activeRemoteUnavailableDialog != null
                        &&
                activeRemoteUnavailableDialog.isShowing()
        ) {
            try {
                activeRemoteUnavailableDialog.dismiss();
            } catch (Exception ignored) {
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
                true
        );

        FrameLayout scene =
                new FrameLayout(
                        activity
                );

        scene.setPadding(
                remoteDp(activity, 18),
                remoteDp(activity, 18),
                remoteDp(activity, 18),
                remoteDp(activity, 18)
        );

        final LinearLayout card =
                new LinearLayout(
                        activity
                );

        card.setOrientation(
                LinearLayout.VERTICAL
        );

        card.setGravity(
                Gravity.CENTER_HORIZONTAL
        );

        card.setPadding(
                remoteDp(activity, 22),
                remoteDp(activity, 24),
                remoteDp(activity, 22),
                remoteDp(activity, 20)
        );

        card.setBackground(
                remoteRounded(
                        Color.rgb(18, 18, 22),
                        remoteDp(activity, 24),
                        Color.rgb(49, 49, 57),
                        remoteDp(activity, 1)
                )
        );

        ImageView tvIcon =
                new ImageView(
                        activity
                );

        tvIcon.setImageDrawable(
                new RemoteTvStatusDrawable(
                        Color.rgb(213, 234, 50),
                        activity.getResources()
                                .getDisplayMetrics()
                                .density
                )
        );

        tvIcon.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        tvIcon.setContentDescription(
                "Remote TV unavailable"
        );

        FrameLayout iconShell =
                new FrameLayout(
                        activity
                );

        iconShell.setBackground(
                remoteRounded(
                        Color.rgb(30, 31, 27),
                        remoteDp(activity, 18),
                        Color.rgb(67, 72, 35),
                        remoteDp(activity, 1)
                )
        );

        iconShell.addView(
                tvIcon,
                new FrameLayout.LayoutParams(
                        remoteDp(activity, 30),
                        remoteDp(activity, 30),
                        Gravity.CENTER
                )
        );

        card.addView(
                iconShell,
                new LinearLayout.LayoutParams(
                        remoteDp(activity, 62),
                        remoteDp(activity, 62)
                )
        );

        TextView title =
                remoteText(
                        activity,
                        "Can't reach your TV",
                        21f,
                        Color.WHITE,
                        true
                );

        title.setGravity(
                Gravity.CENTER
        );

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        titleParams.topMargin =
                remoteDp(activity, 16);

        card.addView(
                title,
                titleParams
        );

        TextView message =
                remoteText(
                        activity,
                        "Make sure your phone and Streamix TV are connected to the same Wi-Fi network and Streamix is open on your TV.",
                        13.5f,
                        Color.rgb(170, 170, 178),
                        false
                );

        message.setGravity(
                Gravity.CENTER
        );

        message.setLineSpacing(
                0f,
                1.12f
        );

        LinearLayout.LayoutParams messageParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        messageParams.topMargin =
                remoteDp(activity, 10);

        card.addView(
                message,
                messageParams
        );

        String reason =
                safe(
                        errorMessage
                );

        if (!reason.isEmpty()) {

            TextView reasonText =
                    remoteText(
                            activity,
                            reason,
                            11.5f,
                            Color.rgb(118, 118, 126),
                            false
                    );

            reasonText.setGravity(
                    Gravity.CENTER
            );

            reasonText.setMaxLines(
                    2
            );

            reasonText.setEllipsize(
                    TextUtils.TruncateAt.END
            );

            LinearLayout.LayoutParams reasonParams =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    );

            reasonParams.topMargin =
                    remoteDp(activity, 8);

            card.addView(
                    reasonText,
                    reasonParams
            );
        }

        LinearLayout buttons =
                new LinearLayout(
                        activity
                );

        buttons.setOrientation(
                LinearLayout.HORIZONTAL
        );

        LinearLayout.LayoutParams buttonsParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        remoteDp(activity, 50)
                );

        buttonsParams.topMargin =
                remoteDp(activity, 20);

        card.addView(
                buttons,
                buttonsParams
        );

        final LinearLayout playHere =
                remoteActionButton(
                        activity,
                        "Play here",
                        true
                );

        final LinearLayout close =
                remoteActionButton(
                        activity,
                        "Close",
                        false
                );

        LinearLayout.LayoutParams actionParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        1f
                );

        buttons.addView(
                playHere,
                actionParams
        );

        LinearLayout.LayoutParams closeParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        1f
                );

        closeParams.leftMargin =
                remoteDp(activity, 9);

        buttons.addView(
                close,
                closeParams
        );

        playHere.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view) {

                        try {
                            dialog.dismiss();
                        } catch (Exception ignored) {
                        }

                        if (localFallback != null) {

                            localFallback.run();

                        } else {

                            playLocal(
                                    activity,
                                    copyRequest(
                                            request
                                    )
                            );
                        }
                    }
                }
        );

        close.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View view) {

                        try {
                            dialog.dismiss();
                        } catch (Exception ignored) {
                        }
                    }
                }
        );

        FrameLayout.LayoutParams cardParams =
                new FrameLayout.LayoutParams(
                        Math.min(
                                activity.getResources()
                                        .getDisplayMetrics()
                                        .widthPixels
                                        -
                                remoteDp(activity, 36),
                                remoteDp(activity, 430)
                        ),
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER
                );

        scene.addView(
                card,
                cardParams
        );

        dialog.setContentView(
                scene
        );

        dialog.show();

        activeRemoteUnavailableDialog =
                dialog;

        Window window =
                dialog.getWindow();

        if (window != null) {

            window.setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(
                            Color.TRANSPARENT
                    )
            );

            window.addFlags(
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND
            );

            WindowManager.LayoutParams params =
                    window.getAttributes();

            params.width =
                    WindowManager.LayoutParams.MATCH_PARENT;

            params.height =
                    WindowManager.LayoutParams.MATCH_PARENT;

            params.gravity =
                    Gravity.CENTER;

            params.dimAmount =
                    0.76f;

            window.setAttributes(
                    params
            );
        }

        playHere.requestFocus();
    }


    /**
     * Small TV glyph for the Remote TV fallback dialog.
     *
     * It is rendered inside a real ImageView, so this dialog has no dependency
     * on an extra drawable resource and never uses a TextView as a fake icon.
     */
    private static final class RemoteTvStatusDrawable
            extends Drawable {

        private final Paint paint =
                new Paint(
                        Paint.ANTI_ALIAS_FLAG
                );

        private final int color;
        private final float density;

        RemoteTvStatusDrawable(
                int color,
                float density) {

            this.color =
                    color;

            this.density =
                    Math.max(
                            1f,
                            density
                    );

            paint.setStyle(
                    Paint.Style.STROKE
            );

            paint.setStrokeCap(
                    Paint.Cap.ROUND
            );

            paint.setStrokeJoin(
                    Paint.Join.ROUND
            );

            paint.setStrokeWidth(
                    1.8f
                            *
                    this.density
            );
        }

        @Override
        public void draw(
                Canvas canvas) {

            if (canvas == null) {
                return;
            }

            android.graphics.Rect bounds =
                    getBounds();

            if (
                    bounds == null
                            ||
                    bounds.width() <= 0
                            ||
                    bounds.height() <= 0
            ) {
                return;
            }

            paint.setColor(
                    color
            );

            float size =
                    Math.min(
                            bounds.width(),
                            bounds.height()
                    );

            float unit =
                    size / 24f;

            float left =
                    bounds.centerX()
                            -
                    12f * unit;

            float top =
                    bounds.centerY()
                            -
                    12f * unit;

            canvas.save();

            canvas.translate(
                    left,
                    top
            );

            RectF screen =
                    new RectF(
                            2.7f * unit,
                            4.2f * unit,
                            21.3f * unit,
                            17.4f * unit
                    );

            canvas.drawRoundRect(
                    screen,
                    2.1f * unit,
                    2.1f * unit,
                    paint
            );

            canvas.drawLine(
                    9f * unit,
                    20f * unit,
                    15f * unit,
                    20f * unit,
                    paint
            );

            canvas.drawLine(
                    12f * unit,
                    17.7f * unit,
                    12f * unit,
                    20f * unit,
                    paint
            );

            /*
             * Three short wireless arcs inside the screen make it visually
             * specific to Remote TV rather than a generic monitor.
             */
            RectF wifiOuter =
                    new RectF(
                            7.1f * unit,
                            7.2f * unit,
                            16.9f * unit,
                            17f * unit
                    );

            canvas.drawArc(
                    wifiOuter,
                    220f,
                    100f,
                    false,
                    paint
            );

            RectF wifiInner =
                    new RectF(
                            9.1f * unit,
                            9.1f * unit,
                            14.9f * unit,
                            14.9f * unit
                    );

            canvas.drawArc(
                    wifiInner,
                    220f,
                    100f,
                    false,
                    paint
            );

            Paint dot =
                    new Paint(
                            Paint.ANTI_ALIAS_FLAG
                    );

            dot.setColor(
                    color
            );

            dot.setStyle(
                    Paint.Style.FILL
            );

            canvas.drawCircle(
                    12f * unit,
                    14.2f * unit,
                    0.9f * unit,
                    dot
            );

            canvas.restore();
        }

        @Override
        public void setAlpha(
                int alpha) {

            paint.setAlpha(
                    alpha
            );

            invalidateSelf();
        }

        @Override
        public void setColorFilter(
                android.graphics.ColorFilter colorFilter) {

            paint.setColorFilter(
                    colorFilter
            );

            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }


    private static LinearLayout remoteActionButton(
            Context context,
            String label,
            boolean primary) {

        LinearLayout button =
                new LinearLayout(
                        context
                );

        button.setGravity(
                Gravity.CENTER
        );

        button.setOrientation(
                LinearLayout.HORIZONTAL
        );

        button.setClickable(
                true
        );

        button.setFocusable(
                true
        );

        button.setFocusableInTouchMode(
                false
        );

        button.setBackground(
                remoteRounded(
                        primary
                                ?
                        Color.rgb(213, 234, 50)
                                :
                        Color.rgb(29, 29, 34),
                        remoteDp(context, 15),
                        primary
                                ?
                        Color.rgb(213, 234, 50)
                                :
                        Color.rgb(54, 54, 62),
                        remoteDp(context, 1)
                )
        );

        TextView text =
                remoteText(
                        context,
                        label,
                        14f,
                        primary
                                ?
                        Color.rgb(18, 18, 18)
                                :
                        Color.WHITE,
                        true
                );

        button.addView(
                text
        );

        return button;
    }


    private static TextView remoteText(
            Context context,
            String value,
            float size,
            int color,
            boolean bold) {

        TextView text =
                new TextView(
                        context
                );

        text.setText(
                value
        );

        text.setTextSize(
                size
        );

        text.setTextColor(
                color
        );

        if (bold) {
            text.setTypeface(
                    android.graphics.Typeface.DEFAULT,
                    android.graphics.Typeface.BOLD
            );
        }

        return text;
    }


    private static GradientDrawable remoteRounded(
            int fill,
            float radius,
            int stroke,
            float strokeWidth) {

        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(
                fill
        );

        drawable.setCornerRadius(
                radius
        );

        if (strokeWidth > 0f) {
            drawable.setStroke(
                    Math.max(
                            1,
                            Math.round(
                                    strokeWidth
                            )
                    ),
                    stroke
            );
        }

        return drawable;
    }


    private static int remoteDp(
            Context context,
            float value) {

        return Math.round(
                value
                        *
                context.getResources()
                        .getDisplayMetrics()
                        .density
        );
    }



    /**
     * Home calls this from onResume(). It releases the torrent that was claimed
     * for an external player after the user has actually returned to Streamix.
     *
     * The small time guard prevents a transient chooser lifecycle callback from
     * immediately killing the stream before the selected external player opens.
     */
    public static void onHostResumed(
            Context context) {

        if (!externalClaimOwned) {
            return;
        }

        if (
                SystemClock.elapsedRealtime()
                        -
                externalLaunchElapsed
                        <
                1800L
        ) {
            return;
        }

        releaseExternalClaim();
    }


    public static void releaseExternalClaim() {

        if (!externalClaimOwned) {
            return;
        }

        try {
            PlaybackPreloader.releaseClaimedPlayback();
        } catch (Exception ignored) {
        }

        externalClaimOwned = false;
        externalLaunchElapsed = 0L;
    }


    // =====================================================================
    // PREPARATION
    // =====================================================================

    private static void prepareResolvedTarget(
            final Context appContext,
            final Activity activity,
            final ResolvedTarget target,
            final int myGeneration) {

        if (target == null || target.videoId.isEmpty()) {
            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_ERROR,
                    "Unable to prepare playback",
                    "Streamix could not build the add-on video identity.",
                    ""
            );
            return;
        }

        final int targetSeason =
                target.sourceMediaType.equals("series")
                        ? target.seasonNumber
                        : 0;

        final int targetEpisode =
                target.sourceMediaType.equals("series")
                        ? target.episodeNumber
                        : 0;

        final String mediaKey =
                PlaybackPreloader.buildKey(
                        target.sourceMediaType,
                        target.videoId,
                        targetSeason,
                        targetEpisode
                );

        final StreamSource recentSource =
                RecentTorrentStore.findReusableSource(
                        appContext,
                        mediaKey
                );

        if (recentSource != null) {

            String detail =
                    !safe(recentSource.getQualityLabel()).isEmpty()
                            ? safe(recentSource.getQualityLabel())
                            : "Last successful source";

            if (!safe(recentSource.getAddonName()).isEmpty()) {
                detail += " • " + safe(recentSource.getAddonName());
            }

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_PREPARING,
                    "Reopening recent source",
                    detail,
                    StreamixSettings.labelEngine(appContext)
            );

            String preloadKey =
                    PlaybackPreloader.prepareKnownSource(
                            appContext,
                            target.sourceMediaType,
                            target.videoId,
                            target.request.displayTitle(),
                            targetSeason,
                            targetEpisode,
                            target.request.posterUrl,
                            recentSource,
                            new PlaybackPreloader.Callback() {
                                @Override
                                public void onState(
                                        final PlaybackPreloader.State state) {

                                    MAIN.post(
                                            new Runnable() {
                                                @Override
                                                public void run() {

                                                    if (!isCurrent(myGeneration)) {
                                                        return;
                                                    }

                                                    if (
                                                            state != null
                                                                    &&
                                                            PlaybackPreloader.State.STATUS_ERROR.equals(
                                                                    state.getStatus()
                                                            )
                                                    ) {
                                                        /*
                                                         * A stale swarm/source must never trap playback.
                                                         * Fall back immediately to the normal provider search.
                                                         */
                                                        RecentTorrentStore.markReuseFailed(
                                                                appContext,
                                                                mediaKey
                                                        );

                                                        startFullSourceSearch(
                                                                appContext,
                                                                activity,
                                                                target,
                                                                myGeneration
                                                        );

                                                        return;
                                                    }

                                                    handlePreloadState(
                                                            appContext,
                                                            activity,
                                                            target,
                                                            state,
                                                            myGeneration
                                                    );
                                                }
                                            }
                                    );
                                }
                            }
                    );

            activePreloadKey =
                    preloadKey == null ? "" : preloadKey.trim();

            if (!activePreloadKey.isEmpty()) {
                /*
                 * Hero/Continue Watching got here because the user already
                 * pressed Play. Keep the first prepared winner stable while
                 * slower providers continue filling the source list.
                 */
                PlaybackPreloader.lockSelection(
                        activePreloadKey
                );
                return;
            }
        }

        startFullSourceSearch(
                appContext,
                activity,
                target,
                myGeneration
        );
    }


    private static void startFullSourceSearch(
            final Context appContext,
            final Activity activity,
            final ResolvedTarget target,
            final int myGeneration) {

        updateDialog(
                myGeneration,
                PlaybackLaunchDialog.STEP_SEARCHING,
                "Finding sources",
                target.sourceMediaType.equals("series")
                        ? "Checking installed add-ons for S"
                        + target.seasonNumber
                        + " E"
                        + target.episodeNumber
                        : "Checking installed playback add-ons",
                ""
        );

        String preloadKey =
                PlaybackPreloader.prepare(
                        appContext,
                        target.sourceMediaType,
                        target.videoId,
                        target.request.displayTitle(),
                        target.sourceMediaType.equals("series")
                                ? target.seasonNumber
                                : 0,
                        target.sourceMediaType.equals("series")
                                ? target.episodeNumber
                                : 0,
                        target.request.posterUrl,
                        new PlaybackPreloader.Callback() {
                            @Override
                            public void onState(
                                    final PlaybackPreloader.State state) {

                                MAIN.post(
                                        new Runnable() {
                                            @Override
                                            public void run() {

                                                if (!isCurrent(myGeneration)) {
                                                    return;
                                                }

                                                handlePreloadState(
                                                        appContext,
                                                        activity,
                                                        target,
                                                        state,
                                                        myGeneration
                                                );
                                            }
                                        }
                                );
                            }
                        }
                );

        activePreloadKey =
                preloadKey == null ? "" : preloadKey.trim();

        if (!activePreloadKey.isEmpty()) {
            PlaybackPreloader.lockSelection(
                    activePreloadKey
            );
        }

        if (activePreloadKey.isEmpty()) {
            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_ERROR,
                    "Unable to prepare playback",
                    "The source engine could not create a playback request.",
                    ""
            );
        }
    }


    private static void handlePreloadState(
            Context appContext,
            Activity activity,
            ResolvedTarget target,
            PlaybackPreloader.State state,
            int myGeneration) {

        if (state == null) {
            return;
        }

        String status =
                safe(
                        state.getStatus()
                );

        StreamSource source =
                state.getRecommendedSource();

        if (
                PlaybackPreloader.State.STATUS_SEARCHING.equals(
                        status
                )
        ) {

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_SEARCHING,
                    "Finding the best source",
                    state.getSourceCount() > 0
                            ?
                    state.getSourceCount()
                            + " sources discovered"
                            :
                    "Checking installed playback add-ons",
                    ""
            );

            return;
        }

        if (
                PlaybackPreloader.State.STATUS_PREPARING.equals(
                        status
                )
        ) {

            String quality =
                    source != null
                            &&
                    !safe(source.getQualityLabel()).isEmpty()
                            ?
                    safe(source.getQualityLabel())
                            :
                    "selected";

            String detail =
                    buildSourceDetail(
                            source,
                            state.getSourceCount()
                    );

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_PREPARING,
                    "Preparing " + quality + " stream",
                    detail,
                    StreamixSettings.labelEngine(appContext)
            );

            return;
        }

        if (
                PlaybackPreloader.State.STATUS_READY.equals(
                        status
                )
        ) {

            synchronized (LOCK) {

                if (playbackLaunchGeneration == myGeneration) {
                    return;
                }

                playbackLaunchGeneration =
                        myGeneration;
            }

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_READY,
                    "Stream ready",
                    StreamixSettings.PLAYER_EXTERNAL.equals(
                            StreamixSettings.getDefaultPlayer(appContext)
                    )
                            ?
                    "Opening your external player"
                            :
                    "Opening Streamix Player",
                    StreamixSettings.labelEngine(appContext)
            );

            if (
                    StreamixSettings.PLAYER_EXTERNAL.equals(
                            StreamixSettings.getDefaultPlayer(appContext)
                    )
            ) {

                openExternalPlayer(
                        appContext,
                        activity,
                        target,
                        state,
                        myGeneration
                );

            } else {

                openInternalPlayer(
                        appContext,
                        target,
                        state,
                        myGeneration
                );
            }

            return;
        }

        if (
                PlaybackPreloader.State.STATUS_NO_ADDONS.equals(
                        status
                )
        ) {

            if (
                    activity != null
                            && AddonTransferTvDialog.isTvDevice(activity)
            ) {
                boolean shouldShow = false;

                synchronized (LOCK) {
                    if (addonTransferDialogGeneration != myGeneration) {
                        addonTransferDialogGeneration = myGeneration;
                        shouldShow = true;
                    }
                }

                if (shouldShow) {
                    dismissDialog(myGeneration);

                    AddonTransferTvDialog.show(
                            activity,
                            true,
                            new AddonTransferTvDialog.Listener() {
                                @Override
                                public void onTransferComplete(
                                        int added,
                                        int updated,
                                        int failed
                                ) {
                                    synchronized (LOCK) {
                                        if (addonTransferDialogGeneration == myGeneration) {
                                            addonTransferDialogGeneration = -1;
                                        }
                                    }

                                    if (activity.isFinishing() || activity.isDestroyed()) {
                                        return;
                                    }

                                    /* Retry the exact Hero / Continue-Watching request. */
                                    play(
                                            activity,
                                            copyRequest(target.request)
                                    );
                                }

                                @Override
                                public void onCancelled() {
                                    synchronized (LOCK) {
                                        if (addonTransferDialogGeneration == myGeneration) {
                                            addonTransferDialogGeneration = -1;
                                        }
                                    }
                                }
                            }
                    );
                }

                return;
            }

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_ERROR,
                    "No streaming add-ons",
                    "Install a playback add-on in Streamix Settings.",
                    ""
            );

            return;
        }

        if (
                PlaybackPreloader.State.STATUS_NO_SOURCES.equals(
                        status
                )
                        || PlaybackPreloader.State.STATUS_CONNECTION_ERROR.equals(
                        status
                )
        ) {

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_ERROR,
                    PlaybackPreloader.State.STATUS_CONNECTION_ERROR.equals(status) ? "Connection problem" : "No playback source found",
                    !safe(state.getMessage()).isEmpty()
                            ?
                    state.getMessage()
                            :
                    "Try another title, episode, or add-on.",
                    ""
            );

            return;
        }

        if (
                PlaybackPreloader.State.STATUS_ERROR.equals(
                        status
                )
        ) {

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_ERROR,
                    "Source preparation failed",
                    !safe(state.getMessage()).isEmpty()
                            ?
                    state.getMessage()
                            :
                    "Try another source.",
                    ""
            );
        }
    }


    // =====================================================================
    // PLAYER HANDOFF
    // =====================================================================

    private static void openInternalPlayer(
            Context context,
            ResolvedTarget target,
            PlaybackPreloader.State state,
            int myGeneration) {

        String key =
                state != null
                        ?
                safe(state.getMediaKey())
                        :
                "";

        if (key.isEmpty()) {
            key = activePreloadKey;
        }

        Intent intent =
                buildPlayerIntent(
                        context,
                        target,
                        key
                );

        if (!(context instanceof Activity)) {
            intent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
            );
        }

        try {

            context.startActivity(
                    intent
            );

            dismissDialog(
                    myGeneration
            );

            /*
             * Do NOT claim here. PlayerActivity receives the exact preload key
             * and claims the prepared result itself.
             */
            activePreloadKey = "";

        } catch (Exception error) {

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_ERROR,
                    "Unable to open Streamix Player",
                    safeError(error),
                    ""
            );
        }
    }


    private static void openExternalPlayer(
            Context appContext,
            Activity activity,
            ResolvedTarget target,
            PlaybackPreloader.State state,
            int myGeneration) {

        String key =
                state != null
                        ?
                safe(state.getMediaKey())
                        :
                "";

        if (key.isEmpty()) {
            key = activePreloadKey;
        }

        LocalTorrentPlaybackResolver.PlaybackResult result =
                PlaybackPreloader.claim(
                        key
                );

        if (
                result == null
                        ||
                safe(result.getPlaybackUrl()).isEmpty()
        ) {

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_ERROR,
                    "Source was prepared but could not be opened",
                    "Please choose another source and retry.",
                    ""
            );

            return;
        }

        Intent viewIntent =
                new Intent(
                        Intent.ACTION_VIEW
                );

        viewIntent.setDataAndType(
                Uri.parse(
                        result.getPlaybackUrl().trim()
                ),
                "video/*"
        );

        String displayTitle =
                target.request.displayTitle();

        if (!displayTitle.isEmpty()) {

            viewIntent.putExtra(
                    "title",
                    displayTitle
            );

            viewIntent.putExtra(
                    Intent.EXTRA_TITLE,
                    displayTitle
            );
        }

        Intent chooser =
                Intent.createChooser(
                        viewIntent,
                        "Play with"
                );

        if (activity == null) {
            chooser.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK
            );
        }

        try {

            externalClaimOwned = true;
            externalLaunchElapsed =
                    SystemClock.elapsedRealtime();

            if (activity != null) {
                activity.startActivity(
                        chooser
                );
            } else {
                appContext.startActivity(
                        chooser
                );
            }

            activePreloadKey = "";
            dismissDialog(
                    myGeneration
            );

        } catch (Exception error) {

            externalClaimOwned = false;
            externalLaunchElapsed = 0L;

            try {
                PlaybackPreloader.releaseClaimedPlayback();
            } catch (Exception ignored) {
            }

            updateDialog(
                    myGeneration,
                    PlaybackLaunchDialog.STEP_ERROR,
                    "No external player available",
                    "Install or enable a video player, or switch Streamix to Internal Player.",
                    ""
            );
        }
    }


    private static Intent buildPlayerIntent(
            Context context,
            ResolvedTarget target,
            String preloadKey) {

        Request request =
                target.request;

        Intent intent =
                new Intent(
                        context,
                        PlayerActivity.class
                );

        intent.putExtra(
                "tmdb_id",
                request.tmdbId
        );

        intent.putExtra(
                "media_type",
                normalizeMediaType(
                        request.mediaType
                )
        );

        intent.putExtra(
                "title",
                request.isSeries()
                        &&
                !safe(request.showTitle).isEmpty()
                        ?
                safe(request.showTitle)
                        :
                request.displayTitle()
        );

        intent.putExtra(
                "poster_url",
                safe(request.posterUrl)
        );

        intent.putExtra(
                "backdrop_url",
                safe(request.backdropUrl)
        );

        intent.putExtra(
                "release_date",
                safe(request.releaseDate)
        );

        intent.putExtra(
                "release_year",
                safe(request.releaseYear)
        );

        if (request.resumeSeconds > 0) {
            intent.putExtra(
                    "resume_seconds",
                    request.resumeSeconds
            );
        }

        intent.putExtra(
                "streamix_local_streaming",
                true
        );

        intent.putExtra(
                "imdb_id",
                target.imdbId
        );

        if (!safe(preloadKey).isEmpty()) {
            intent.putExtra(
                    "streamix_preload_key",
                    preloadKey
            );
        }

        if (
                target.sourceMediaType.equals(
                        "series"
                )
        ) {

            intent.putExtra(
                    "show_title",
                    !safe(request.showTitle).isEmpty()
                            ?
                    safe(request.showTitle)
                            :
                    request.displayTitle()
            );

            intent.putExtra(
                    "season_number",
                    target.seasonNumber
            );

            intent.putExtra(
                    "episode_number",
                    target.episodeNumber
            );

            intent.putExtra(
                    "episode_tmdb_id",
                    target.episodeTmdbId
            );

            intent.putExtra(
                    "episode_title",
                    safe(target.episodeTitle)
            );

            intent.putExtra(
                    "episode_still_url",
                    safe(target.stillUrl)
            );

            intent.putExtra(
                    "still_url",
                    safe(target.stillUrl)
            );
        }

        return intent;
    }


    // =====================================================================
    // IDENTITY RESOLUTION
    // =====================================================================

    private static void resolveTargetAsync(
            final Context context,
            final Request original,
            final ResolveCallback callback) {

        EXECUTOR.execute(
                new Runnable() {
                    @Override
                    public void run() {

                        try {

                            Request request =
                                    copyRequest(
                                            original
                                    );

                            ResolvedTarget target =
                                    new ResolvedTarget();

                            target.request =
                                    request;

                            String imdb =
                                    normalizeImdbId(
                                            request.imdbId
                                    );

                            JSONObject details =
                                    null;

                            if (imdb.isEmpty()) {

                                imdb =
                                        getCachedImdbId(
                                                context,
                                                request.mediaType,
                                                request.tmdbId
                                        );
                            }

                            /*
                             * AUTHORITATIVE TMDB -> IMDb RESOLUTION
                             *
                             * The backend now exposes a dedicated identity endpoint:
                             *
                             * GET /api/v1/media/external-id
                             *     ?media_type={movie|tv}
                             *     &tmdb_id={id}
                             *
                             * This is the normal path for Stremio/add-on identity.
                             * media/details remains metadata-only, while the trailer
                             * endpoint is retained below strictly as a legacy fallback.
                             */
                            if (imdb.isEmpty()) {

                                try {

                                    JSONObject externalIdentity =
                                            requestExternalIdentity(
                                                    request.mediaType,
                                                    request.tmdbId
                                            );

                                    imdb =
                                            extractImdbId(
                                                    externalIdentity
                                            );

                                } catch (Exception identityError) {

                                    Log.w(
                                            TAG,
                                            "media/external-id failed tmdb="
                                                    +
                                            request.tmdbId
                                                    +
                                            " type="
                                                    +
                                            request.mediaType
                                                    +
                                            " error="
                                                    +
                                            safeError(identityError)
                                    );
                                }
                            }

                            /*
                             * TV requests without an exact S/E still need full metadata
                             * so we can choose the first playable season/episode. Identity
                             * resolution and metadata resolution are intentionally separate.
                             */
                            boolean needDetails =
                                    request.isSeries()
                                            &&
                                    !request.hasExactEpisode();

                            if (needDetails) {

                                try {

                                    details =
                                            requestMediaDetails(
                                                    request.mediaType,
                                                    request.tmdbId
                                            );

                                    mergePresentationFields(
                                            request,
                                            details
                                    );

                                    /*
                                     * Backward compatibility only. New servers should
                                     * resolve IMDb through media/external-id above.
                                     */
                                    if (imdb.isEmpty()) {
                                        imdb =
                                                extractImdbId(
                                                        details
                                                );
                                    }

                                } catch (Exception detailsError) {

                                    Log.w(
                                            TAG,
                                            "media/details metadata request tmdb="
                                                    +
                                            request.tmdbId
                                                    +
                                            " type="
                                                    +
                                            request.mediaType
                                                    +
                                            " error="
                                                    +
                                            safeError(detailsError)
                                    );
                                }
                            }

                            /*
                             * Legacy compatibility for an older backend deployment.
                             * This path is reached only when the dedicated external-id
                             * endpoint did not provide an IMDb identity.
                             */
                            if (imdb.isEmpty() && details == null) {

                                try {

                                    details =
                                            requestMediaDetails(
                                                    request.mediaType,
                                                    request.tmdbId
                                            );

                                    imdb =
                                            extractImdbId(
                                                    details
                                            );

                                    mergePresentationFields(
                                            request,
                                            details
                                    );

                                } catch (Exception detailsError) {

                                    Log.w(
                                            TAG,
                                            "legacy media/details identity fallback tmdb="
                                                    +
                                            request.tmdbId
                                                    +
                                            " type="
                                                    +
                                            request.mediaType
                                                    +
                                            " error="
                                                    +
                                            safeError(detailsError)
                                    );
                                }
                            }

                            if (imdb.isEmpty()) {

                                try {

                                    JSONObject trailerIdentity =
                                            requestTrailerIdentity(
                                                    request.mediaType,
                                                    request.tmdbId
                                            );

                                    imdb =
                                            extractImdbId(
                                                    trailerIdentity
                                            );

                                } catch (Exception trailerError) {

                                    Log.w(
                                            TAG,
                                            "legacy trailer identity fallback tmdb="
                                                    +
                                            request.tmdbId
                                                    +
                                            " type="
                                                    +
                                            request.mediaType
                                                    +
                                            " error="
                                                    +
                                            safeError(trailerError)
                                    );
                                }
                            }

                            if (imdb.isEmpty()) {

                                throw new Exception(
                                        "Streamix could not resolve the IMDb ID for this title."
                                );
                            }

                            cacheImdbId(
                                    context,
                                    request.mediaType,
                                    request.tmdbId,
                                    imdb
                            );

                            target.imdbId =
                                    imdb;

                            if (!request.isSeries()) {

                                target.sourceMediaType =
                                        "movie";

                                target.videoId =
                                        imdb;

                                callback.onReady(
                                        target
                                );

                                return;
                            }

                            target.sourceMediaType =
                                    "series";

                            if (request.hasExactEpisode()) {

                                target.seasonNumber =
                                        request.seasonNumber;

                                target.episodeNumber =
                                        request.episodeNumber;

                                target.episodeTmdbId =
                                        request.episodeTmdbId;

                                target.episodeTitle =
                                        safe(request.episodeTitle);

                                target.stillUrl =
                                        safe(request.stillUrl);

                            } else {

                                if (details == null) {
                                    details =
                                            requestMediaDetails(
                                                    "tv",
                                                    request.tmdbId
                                            );
                                }

                                int season =
                                        chooseFirstPlayableSeason(
                                                details
                                        );

                                if (season < 0) {
                                    season = 1;
                                }

                                JSONObject firstEpisode =
                                        requestFirstEpisode(
                                                request.tmdbId,
                                                season
                                        );

                                int episode =
                                        firstEpisode.optInt(
                                                "episode_number",
                                                1
                                        );

                                if (episode <= 0) {
                                    episode = 1;
                                }

                                target.seasonNumber =
                                        season;

                                target.episodeNumber =
                                        episode;

                                target.episodeTmdbId =
                                        firstEpisode.optInt(
                                                "id",
                                                firstEpisode.optInt(
                                                        "tmdb_id",
                                                        0
                                                )
                                        );

                                target.episodeTitle =
                                        firstEpisode.optString(
                                                "name",
                                                firstEpisode.optString(
                                                        "title",
                                                        ""
                                                )
                                        );

                                target.stillUrl =
                                        extractStillUrl(
                                                firstEpisode
                                        );

                                request.seasonNumber =
                                        target.seasonNumber;

                                request.episodeNumber =
                                        target.episodeNumber;

                                request.episodeTmdbId =
                                        target.episodeTmdbId;

                                request.episodeTitle =
                                        target.episodeTitle;

                                request.stillUrl =
                                        target.stillUrl;
                            }

                            target.videoId =
                                    imdb
                                            +
                                    ":"
                                            +
                                    target.seasonNumber
                                            +
                                    ":"
                                            +
                                    target.episodeNumber;

                            callback.onReady(
                                    target
                            );

                        } catch (Exception error) {

                            callback.onError(
                                    safeError(error)
                            );
                        }
                    }
                }
        );
    }


    private static JSONObject requestExternalIdentity(
            String mediaType,
            int tmdbId)
            throws Exception {

        String url =
                buildApiUrl(
                        "media/external-id",
                        "media_type",
                        normalizeMediaType(mediaType),
                        "tmdb_id",
                        String.valueOf(tmdbId)
                );

        return requestJson(
                url
        );
    }


    private static JSONObject requestMediaDetails(
            String mediaType,
            int tmdbId)
            throws Exception {

        String url =
                buildApiUrl(
                        "media/details",
                        "media_type",
                        normalizeMediaType(mediaType),
                        "tmdb_id",
                        String.valueOf(tmdbId)
                );

        return requestJson(
                url
        );
    }


    private static JSONObject requestTrailerIdentity(
            String mediaType,
            int tmdbId)
            throws Exception {

        String type =
                "tv".equalsIgnoreCase(
                        normalizeMediaType(mediaType)
                )
                        ?
                "tv"
                        :
                "movie";

        String url =
                buildApiUrl(
                        "trailer/"
                                +
                        type
                                +
                        "/"
                                +
                        tmdbId
                );

        return requestJson(
                url
        );
    }


    private static JSONObject requestFirstEpisode(
            int tmdbId,
            int seasonNumber)
            throws Exception {

        String url =
                buildApiUrl(
                        "media/season",
                        "media_type",
                        "tv",
                        "tmdb_id",
                        String.valueOf(tmdbId),
                        "season_number",
                        String.valueOf(seasonNumber)
                );

        JSONObject root =
                requestJson(
                        url
                );

        JSONObject data =
                unwrap(
                        root,
                        "data",
                        "season",
                        "details"
                );

        JSONArray episodes =
                data.optJSONArray(
                        "episodes"
                );

        if (
                episodes == null
                        ||
                episodes.length() == 0
        ) {

            throw new Exception(
                    "No episodes were returned for Season "
                            +
                    seasonNumber
                            +
                    "."
            );
        }

        JSONObject fallback =
                null;

        for (
                int i = 0;
                i < episodes.length();
                i++
        ) {

            JSONObject item =
                    episodes.optJSONObject(i);

            if (item == null) {
                continue;
            }

            if (fallback == null) {
                fallback = item;
            }

            int number =
                    item.optInt(
                            "episode_number",
                            0
                    );

            if (number > 0) {
                return item;
            }
        }

        if (fallback != null) {
            return fallback;
        }

        throw new Exception(
                "No playable episode was returned."
        );
    }


    private static int chooseFirstPlayableSeason(
            JSONObject root) {

        JSONObject data =
                unwrap(
                        root,
                        "data",
                        "media",
                        "details"
                );

        JSONArray seasons =
                data.optJSONArray(
                        "seasons"
                );

        if (
                seasons == null
                        ||
                seasons.length() == 0
        ) {
            return 1;
        }

        int bestPositive =
                Integer.MAX_VALUE;

        int seasonZero =
                -1;

        for (
                int i = 0;
                i < seasons.length();
                i++
        ) {

            JSONObject season =
                    seasons.optJSONObject(i);

            if (season == null) {
                continue;
            }

            int number =
                    season.optInt(
                            "season_number",
                            -1
                    );

            int count =
                    season.optInt(
                            "episode_count",
                            -1
                    );

            if (count == 0) {
                continue;
            }

            if (
                    number > 0
                            &&
                    number < bestPositive
            ) {
                bestPositive =
                        number;
            }

            if (number == 0) {
                seasonZero = 0;
            }
        }

        if (bestPositive != Integer.MAX_VALUE) {
            return bestPositive;
        }

        if (seasonZero == 0) {
            return 0;
        }

        return 1;
    }


    private static String extractImdbId(
            JSONObject root) {

        if (root == null) {
            return "";
        }

        String direct =
                normalizeImdbId(
                        firstString(
                                root,
                                "imdb_id",
                                "imdbId"
                        )
                );

        if (!direct.isEmpty()) {
            return direct;
        }

        JSONObject data =
                unwrap(
                        root,
                        "data",
                        "media",
                        "details"
                );

        direct =
                normalizeImdbId(
                        firstString(
                                data,
                                "imdb_id",
                                "imdbId"
                        )
                );

        if (!direct.isEmpty()) {
            return direct;
        }

        JSONObject externalIds =
                data.optJSONObject(
                        "external_ids"
                );

        if (externalIds == null) {
            externalIds =
                    data.optJSONObject(
                            "externalIds"
                    );
        }

        if (externalIds == null) {
            externalIds =
                    root.optJSONObject(
                            "external_ids"
                    );
        }

        if (externalIds == null) {
            externalIds =
                    root.optJSONObject(
                            "externalIds"
                    );
        }

        if (externalIds != null) {

            direct =
                    normalizeImdbId(
                            firstString(
                                    externalIds,
                                    "imdb_id",
                                    "imdbId"
                            )
                    );
        }

        return direct;
    }


    private static void mergePresentationFields(
            Request request,
            JSONObject root) {

        if (request == null || root == null) {
            return;
        }

        JSONObject data =
                unwrap(
                        root,
                        "data",
                        "media",
                        "details"
                );

        if (safe(request.title).isEmpty()) {
            request.title =
                    firstString(
                            data,
                            "title",
                            "name"
                    );
        }

        if (safe(request.showTitle).isEmpty() && request.isSeries()) {
            request.showTitle =
                    request.title;
        }

        if (safe(request.posterUrl).isEmpty()) {
            request.posterUrl =
                    firstString(
                            data,
                            "poster_url"
                    );
        }

        if (safe(request.backdropUrl).isEmpty()) {
            request.backdropUrl =
                    firstString(
                            data,
                            "backdrop_url"
                    );
        }

        if (safe(request.releaseDate).isEmpty()) {
            request.releaseDate =
                    firstString(
                            data,
                            "release_date",
                            "first_air_date"
                    );
        }

        if (
                safe(request.releaseYear).isEmpty()
                        &&
                safe(request.releaseDate).length() >= 4
        ) {

            String year =
                    request.releaseDate.substring(
                            0,
                            4
                    );

            if (year.matches("\\d{4}")) {
                request.releaseYear =
                        year;
            }
        }
    }


    // =====================================================================
    // HTTP / CACHE
    // =====================================================================

    private static JSONObject requestJson(
            String urlString)
            throws Exception {

        HttpURLConnection connection =
                null;

        try {

            connection =
                    (HttpURLConnection)
                            new URL(
                                    urlString
                            ).openConnection();

            connection.setRequestMethod(
                    "GET"
            );

            connection.setConnectTimeout(
                    CONNECT_TIMEOUT_MS
            );

            connection.setReadTimeout(
                    READ_TIMEOUT_MS
            );

            connection.setUseCaches(
                    false
            );

            connection.setRequestProperty(
                    "Accept",
                    "application/json"
            );

            int response =
                    connection.getResponseCode();

            InputStream input =
                    response >= 200
                            &&
                    response < 300
                            ?
                    connection.getInputStream()
                            :
                    connection.getErrorStream();

            String body =
                    readAll(
                            input
                    );

            if (
                    response < 200
                            ||
                    response >= 300
            ) {

                throw new Exception(
                        "Streamix API returned HTTP "
                                +
                        response
                );
            }

            JSONObject root =
                    new JSONObject(
                            body
                    );

            if (
                    root.has("status")
                            &&
                    !root.optBoolean(
                            "status",
                            true
                    )
            ) {

                throw new Exception(
                        root.optString(
                                "message",
                                "Request failed"
                        )
                );
            }

            return root;

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }


    private static String buildApiUrl(
            String endpoint,
            String... pairs)
            throws Exception {

        String base =
                ApiConfig.getStreamixApiBaseUrl();

        if (base == null) {
            base = "";
        }

        base =
                base.trim();

        while (base.endsWith("/")) {
            base =
                    base.substring(
                            0,
                            base.length() - 1
                    );
        }

        StringBuilder url =
                new StringBuilder();

        url.append(base)
                .append("/")
                .append(endpoint);

        boolean first =
                true;

        if (pairs != null) {

            for (
                    int i = 0;
                    i + 1 < pairs.length;
                    i += 2
            ) {

                String key =
                        safe(
                                pairs[i]
                        );

                String value =
                        safe(
                                pairs[i + 1]
                        );

                if (key.isEmpty() || value.isEmpty()) {
                    continue;
                }

                url.append(
                        first
                                ?
                        "?"
                                :
                        "&"
                );

                first =
                        false;

                url.append(
                        URLEncoder.encode(
                                key,
                                "UTF-8"
                        )
                );

                url.append("=");

                url.append(
                        URLEncoder.encode(
                                value,
                                "UTF-8"
                        )
                );
            }
        }

        return url.toString();
    }


    private static String readAll(
            InputStream input)
            throws Exception {

        if (input == null) {
            return "";
        }

        BufferedReader reader =
                new BufferedReader(
                        new InputStreamReader(
                                input,
                                StandardCharsets.UTF_8
                        )
                );

        StringBuilder text =
                new StringBuilder();

        String line;

        while (
                (line = reader.readLine())
                        != null
        ) {
            text.append(
                    line
            );
        }

        try {
            reader.close();
        } catch (Exception ignored) {
        }

        return text.toString();
    }


    private static String getCachedImdbId(
            Context context,
            String mediaType,
            int tmdbId) {

        if (context == null || tmdbId <= 0) {
            return "";
        }

        return normalizeImdbId(
                context
                        .getApplicationContext()
                        .getSharedPreferences(
                                PREFS,
                                Context.MODE_PRIVATE
                        )
                        .getString(
                                imdbKey(
                                        mediaType,
                                        tmdbId
                                ),
                                ""
                        )
        );
    }


    private static void cacheImdbId(
            Context context,
            String mediaType,
            int tmdbId,
            String imdbId) {

        String normalized =
                normalizeImdbId(
                        imdbId
                );

        if (
                context == null
                        ||
                tmdbId <= 0
                        ||
                normalized.isEmpty()
        ) {
            return;
        }

        context
                .getApplicationContext()
                .getSharedPreferences(
                        PREFS,
                        Context.MODE_PRIVATE
                )
                .edit()
                .putString(
                        imdbKey(
                                mediaType,
                                tmdbId
                        ),
                        normalized
                )
                .apply();
    }


    private static String imdbKey(
            String mediaType,
            int tmdbId) {

        return IMDB_PREFIX
                +
                normalizeMediaType(
                        mediaType
                )
                +
                "_"
                +
                tmdbId;
    }


    // =====================================================================
    // UI / CANCELLATION
    // =====================================================================

    private static void showDialog(
            Activity activity,
            String title) {

        dismissDialogNow();

        if (
                activity == null
                        ||
                activity.isFinishing()
                        ||
                activity.isDestroyed()
        ) {
            return;
        }

        activeDialog =
                new PlaybackLaunchDialog(
                        activity,
                        new Runnable() {
                            @Override
                            public void run() {

                                synchronized (LOCK) {
                                    generation++;
                                }

                                cancelActivePreparation(
                                        activity.getApplicationContext(),
                                        true
                                );
                            }
                        }
                );

        activeDialog.show(
                title
        );
    }


    private static void updateDialog(
            int myGeneration,
            int step,
            String title,
            String message,
            String engine) {

        if (!isCurrent(myGeneration)) {
            return;
        }

        if (activeDialog != null) {
            activeDialog.update(
                    step,
                    title,
                    message,
                    engine
            );
        }
    }


    private static void dismissDialog(
            int myGeneration) {

        if (!isCurrent(myGeneration)) {
            return;
        }

        dismissDialogNow();
    }


    private static void dismissDialogNow() {

        if (activeDialog != null) {

            try {
                activeDialog.dismiss();
            } catch (Exception ignored) {
            }

            activeDialog =
                    null;
        }
    }


    private static void cancelActivePreparation(
            Context context,
            boolean dismissDialog) {

        String key =
                activePreloadKey;

        activePreloadKey =
                "";

        if (!safe(key).isEmpty()) {

            try {
                PlaybackPreloader.releaseNow(
                        context,
                        key
                );
            } catch (Exception ignored) {
            }
        }

        if (dismissDialog) {
            dismissDialogNow();
        }
    }


    private static boolean isCurrent(
            int myGeneration) {

        synchronized (LOCK) {
            return myGeneration == generation;
        }
    }


    private static void showFailure(
            Activity activity,
            String message) {

        if (
                activity == null
                        ||
                activity.isFinishing()
                        ||
                activity.isDestroyed()
        ) {
            return;
        }

        PlaybackLaunchDialog dialog =
                new PlaybackLaunchDialog(
                        activity,
                        null
                );

        dialog.show(
                "Playback"
        );

        dialog.update(
                PlaybackLaunchDialog.STEP_ERROR,
                "Unable to start playback",
                message,
                ""
        );
    }


    // =====================================================================
    // HELPERS
    // =====================================================================

    private static String buildSourceDetail(
            StreamSource source,
            int count) {

        StringBuilder value =
                new StringBuilder();

        if (count > 0) {
            value.append(count)
                    .append(
                            count == 1
                                    ?
                            " source"
                                    :
                            " sources"
                    );
        }

        if (
                source != null
                        &&
                !safe(source.getAddonName()).isEmpty()
        ) {

            appendPart(
                    value,
                    source.getAddonName()
            );
        }

        if (
                source != null
                        &&
                !safe(source.getReleaseType()).isEmpty()
        ) {

            appendPart(
                    value,
                    source.getReleaseType()
            );
        }

        if (
                source != null
                        &&
                source.getPeers() > 0
        ) {

            appendPart(
                    value,
                    source.getPeers()
                            +
                    " peers"
            );
        }

        return value.length() > 0
                ?
        value.toString()
                :
        "Preparing selected source";
    }


    private static void appendPart(
            StringBuilder builder,
            String part) {

        String value =
                safe(part);

        if (value.isEmpty()) {
            return;
        }

        if (builder.length() > 0) {
            builder.append(" • ");
        }

        builder.append(
                value
        );
    }


    private static JSONObject unwrap(
            JSONObject root,
            String... names) {

        if (root == null) {
            return new JSONObject();
        }

        if (names != null) {

            for (String name : names) {

                JSONObject value =
                        root.optJSONObject(
                                name
                        );

                if (value != null) {
                    return value;
                }
            }
        }

        return root;
    }


    private static String firstString(
            JSONObject object,
            String... names) {

        if (object == null || names == null) {
            return "";
        }

        for (String name : names) {

            if (
                    name != null
                            &&
                    object.has(name)
                            &&
                    !object.isNull(name)
            ) {

                String value =
                        safe(
                                object.optString(
                                        name,
                                        ""
                                )
                        );

                if (!value.isEmpty()) {
                    return value;
                }
            }
        }

        return "";
    }


    private static String extractStillUrl(
            JSONObject episode) {

        if (episode == null) {
            return "";
        }

        return firstString(
                episode,
                "still_url",
                "episode_still_url"
        );
    }


    private static String normalizeMediaType(
            String value) {

        String type =
                safe(value)
                        .toLowerCase(Locale.US);

        if (
                "tv".equals(type)
                        ||
                "series".equals(type)
                        ||
                "show".equals(type)
        ) {
            return "tv";
        }

        return "movie";
    }


    private static String normalizeImdbId(
            String value) {

        String imdb =
                safe(value)
                        .toLowerCase(Locale.US);

        if (
                imdb.matches(
                        "^tt\\d{5,12}$"
                )
        ) {
            return imdb;
        }

        return "";
    }


    private static Request copyRequest(
            Request source) {

        Request target =
                new Request();

        target.tmdbId =
                source.tmdbId;

        target.mediaType =
                normalizeMediaType(
                        source.mediaType
                );

        target.title =
                safe(source.title);

        target.showTitle =
                safe(source.showTitle);

        target.posterUrl =
                safe(source.posterUrl);

        target.backdropUrl =
                safe(source.backdropUrl);

        target.releaseDate =
                safe(source.releaseDate);

        target.releaseYear =
                safe(source.releaseYear);

        target.seasonNumber =
                source.seasonNumber;

        target.episodeNumber =
                source.episodeNumber;

        target.episodeTmdbId =
                source.episodeTmdbId;

        target.episodeTitle =
                safe(source.episodeTitle);

        target.stillUrl =
                safe(source.stillUrl);

        target.resumeSeconds =
                Math.max(
                        0,
                        source.resumeSeconds
                );

        target.imdbId =
                normalizeImdbId(
                        source.imdbId
                );

        return target;
    }


    private static String safeError(
            Throwable error) {

        if (error == null) {
            return "Playback preparation failed.";
        }

        String message =
                error.getMessage();

        if (
                message == null
                        ||
                message.trim().isEmpty()
        ) {
            return error.getClass()
                    .getSimpleName();
        }

        return message.trim();
    }


    private static String safe(
            String value) {

        return value == null
                ?
        ""
                :
        value.trim();
    }
}
