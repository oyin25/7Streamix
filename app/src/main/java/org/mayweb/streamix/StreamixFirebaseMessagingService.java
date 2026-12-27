package org.mayweb.streamix;

import android.Manifest;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import android.os.SystemClock;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Streamix Android FCM receiver.
 *
 * Normal Android campaigns use notification + data, so Google Play services
 * can provide the safe system-rendered fallback when Streamix is backgrounded.
 *
 * Multi Poster campaigns are intentionally HIGH-priority data-only messages.
 * They enter onMessageReceived() and attempt the rich RemoteViews render
 * immediately while FCM has already woken the app. Native JobScheduler is now
 * a retry/refinement path only, because OEM background policy may defer jobs
 * until Streamix is opened. No WorkManager dependency is required.
 */
public class StreamixFirebaseMessagingService
extends FirebaseMessagingService {

    private static final String TAG = "StreamixFCM";

    public static final String ACTION_NOTIFICATION_OPEN =
        "STREAMIX_NOTIFICATION_OPEN";

    private static final int MAX_MULTI_POSTER_IMAGES = 10;

    @Override
    public void onNewToken(String token) {
        super.onNewToken(token);

        Log.i(
            TAG,
            "[TOKEN_REFRESH] Firebase issued a new token. present="
            + (token != null && !token.trim().isEmpty())
        );

        StreamixFcmManager.registerToken(
            getApplicationContext(),
            token
        );
    }

    @Override
    public void onMessageReceived(RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);

        if (remoteMessage == null) {
            return;
        }

        Map<String, String> data =
            remoteMessage.getData();

        String title = clean(value(data, "title"));
        String body = clean(value(data, "body"));
        String imageUrl = clean(value(data, "image_url"));
        String posterUrl = clean(value(data, "poster_url"));
        String deepLink = clean(value(data, "deep_link"));
        String type = clean(value(data, "type"));
        String style = normalizeStyle(value(data, "style"));
        String imageMode = normalizeImageMode(
            value(data, "image_mode"),
            style,
            imageUrl
        );
        String artworkType = normalizeArtworkType(
            value(data, "artwork_type")
        );
        String mediaItemsJson = clean(
            value(data, "media_items")
        );
        String posterUrlsJson = clean(
            value(data, "poster_urls")
        );
        String campaignId = clean(
            value(data, "campaign_id")
        );

        String mediaType =
            normalizeMediaType(value(data, "media_type"));

        int tmdbId =
            parsePositiveInt(value(data, "tmdb_id"));

        RemoteMessage.Notification notification =
            remoteMessage.getNotification();

        if (
            title.isEmpty()
            && notification != null
        ) {
            title = clean(notification.getTitle());
        }

        if (
            body.isEmpty()
            && notification != null
        ) {
            body = clean(notification.getBody());
        }

        if (title.isEmpty()) {
            title = "Streamix";
        }

        if (imageUrl.isEmpty()) {
            imageUrl = posterUrl;
        }

        if (
            deepLink.isEmpty()
            && tmdbId > 0
        ) {
            deepLink =
                "streamix://"
                + mediaType
                + "/"
                + tmdbId;
        }

        int mediaItemCount = countMediaItems(
            mediaItemsJson,
            posterUrlsJson
        );

        Log.i(
            TAG,
            "[MESSAGE] Received"
            + " id=" + safeMessageId(remoteMessage)
            + " campaign=" + safeLogValue(campaignId)
            + " style=" + style
            + " imageMode=" + imageMode
            + " artwork=" + artworkType
            + " mediaType=" + mediaType
            + " tmdbId=" + tmdbId
            + " mediaItems=" + mediaItemCount
        );

        StreamixFcmManager.ensureNotificationChannel(this);

        StreamixFcmManager.recordMessage(
            this,
            safeMessageId(remoteMessage),
            campaignId,
            "received"
        );

        showStreamixNotification(
            remoteMessage,
            title,
            body,
            imageUrl,
            deepLink,
            type,
            style,
            imageMode,
            artworkType,
            mediaType,
            tmdbId,
            campaignId,
            mediaItemsJson,
            posterUrlsJson
        );
    }

    private void showStreamixNotification(
        RemoteMessage message,
        String title,
        String body,
        String imageUrl,
        String deepLink,
        String type,
        String style,
        String imageMode,
        String artworkType,
        String mediaType,
        int tmdbId,
        String campaignId,
        String mediaItemsJson,
        String posterUrlsJson
    ) {
        if (
            Build.VERSION.SDK_INT >= 33
            && ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            )
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(
                TAG,
                "[DISPLAY] Message received but POST_NOTIFICATIONS is not granted."
            );

            StreamixFcmManager.recordMessage(
                this,
                safeMessageId(message),
                campaignId,
                "blocked_permission"
            );
            return;
        }

        NotificationManager manager =
            (NotificationManager)
            getSystemService(
                Context.NOTIFICATION_SERVICE
            );

        if (manager == null) {
            Log.w(
                TAG,
                "[DISPLAY] NotificationManager unavailable."
            );
            return;
        }

        String displayBlocker =
            StreamixFcmManager.displayBlocker(this);

        if (!displayBlocker.isEmpty()) {
            Log.w(
                TAG,
                "[DISPLAY] Android may hide this notification: "
                + displayBlocker
            );

            StreamixFcmManager.recordMessage(
                this,
                safeMessageId(message),
                campaignId,
                "blocked_" + displayBlocker
            );
        }

        PendingIntent contentIntent =
            buildContentIntent(
                message,
                deepLink,
                type,
                style,
                imageMode,
                artworkType,
                mediaType,
                tmdbId,
                campaignId
            );

        NotificationCompat.Builder builder =
            new NotificationCompat.Builder(
                this,
                StreamixFcmManager.CHANNEL_ID
            )
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(resolveCategory(style))
            .setColor(
                ContextCompat.getColor(
                    this,
                    R.color.streamix
                )
            );

        if (contentIntent != null) {
            builder.setContentIntent(contentIntent);
        }

        int notificationId =
            createNotificationId(message);

        /*
         * Multi Poster is now intentionally sent by the PHP backend as a
         * HIGH-priority DATA-ONLY FCM message. That guarantees this service is
         * given the opportunity to create the true RemoteViews notification
         * instead of Android's standard one-image renderer taking over.
         *
         * Post a fast text fallback first, then hand the richer network/image
         * work to Android's native JobScheduler. This keeps onMessageReceived()
         * short and avoids introducing WorkManager and its large AndroidX
         * dependency graph into the Sketchware project.
         */
        if (
            "multi_poster".equals(imageMode)
            || "multi_poster".equals(style)
        ) {
            /*
             * IMPORTANT:
             * Do the first rich render while the HIGH-priority data FCM
             * callback is alive. JobScheduler is excellent for retries, but
             * OEM/background policy may defer a scheduled network job until
             * Streamix is foregrounded. That was the cause of notifications
             * showing text first and suddenly gaining artwork when the app was
             * opened.
             *
             * Keep this attempt bounded. v9 uses an atomic artwork policy:
             * the rich 5x2 grid is posted only when every requested tile has
             * been fully downloaded/decoded. Successful tiles are cached to
             * disk, so the background retry only fetches missing artwork.
             */
            PersistableBundle richExtras =
                StreamixMultiPosterScheduler.buildExtras(
                    notificationId,
                    title,
                    body,
                    imageUrl,
                    deepLink,
                    type,
                    style,
                    imageMode,
                    artworkType,
                    mediaType,
                    tmdbId,
                    campaignId,
                    mediaItemsJson,
                    posterUrlsJson
                );

            long renderStarted = SystemClock.elapsedRealtime();

            StreamixMultiPosterNotificationRenderer.RenderResult renderResult =
                StreamixMultiPosterNotificationRenderer.renderDetailed(
                    getApplicationContext(),
                    richExtras,
                    false
                );

            long renderMs =
                SystemClock.elapsedRealtime() - renderStarted;

            Log.i(
                TAG,
                "[MULTI_POSTER] Immediate rich render"
                + " posted=" + renderResult.posted
                + " loaded=" + renderResult.loadedCount
                + "/" + renderResult.requestedCount
                + " ms=" + renderMs
                + " id=" + notificationId
            );

            if (!renderResult.posted) {
                applyTextOnlyStyle(
                    builder,
                    title,
                    body
                );

                try {
                    manager.notify(
                        notificationId,
                        builder.build()
                    );

                    Log.i(
                        TAG,
                        "[MULTI_POSTER] Posted text fallback after immediate artwork attempt id="
                        + notificationId
                    );
                } catch (Throwable error) {
                    Log.e(
                        TAG,
                        "[MULTI_POSTER] Unable to post text fallback notification.",
                        error
                    );
                }
            }

            /*
             * Queue JobScheduler only when the immediate pass was incomplete.
             * It becomes a quiet retry/refinement path rather than the primary
             * renderer. The same notification ID is reused and the custom
             * builder uses setOnlyAlertOnce(true), so a later successful retry
             * updates the existing card without another alert sound.
             */
            boolean queued = false;

            if (!renderResult.isComplete()) {
                queued = StreamixMultiPosterScheduler.enqueue(
                    this,
                    notificationId,
                    title,
                    body,
                    imageUrl,
                    deepLink,
                    type,
                    style,
                    imageMode,
                    artworkType,
                    mediaType,
                    tmdbId,
                    campaignId,
                    mediaItemsJson,
                    posterUrlsJson
                );
            }

            Log.i(
                TAG,
                "[MULTI_POSTER] Retry job queued="
                + queued
                + " complete="
                + renderResult.isComplete()
                + " id="
                + notificationId
            );

            return;

        } else if ("small_icon".equals(imageMode)) {
            applySmallPosterStyle(
                builder,
                title,
                body,
                imageUrl
            );

        } else if ("none".equals(imageMode)) {
            applyTextOnlyStyle(
                builder,
                title,
                body
            );

        } else {
            applyBigPictureStyle(
                builder,
                title,
                body,
                imageUrl
            );
        }

        try {
            manager.notify(
                notificationId,
                builder.build()
            );

            Log.i(
                TAG,
                "[DISPLAY] Notification displayed"
                + " id=" + notificationId
                + " style=" + style
                + " imageMode=" + imageMode
            );

        } catch (Throwable error) {
            Log.e(
                TAG,
                "[DISPLAY] Unable to post notification.",
                error
            );
        }
    }

    private void applyBigPictureStyle(
        NotificationCompat.Builder builder,
        String title,
        String body,
        String imageUrl
    ) {
        Bitmap picture =
            loadNotificationImage(imageUrl);

        if (picture != null) {
            builder.setLargeIcon(picture);
            builder.setStyle(
                new NotificationCompat.BigPictureStyle()
                .bigPicture(picture)
                .bigLargeIcon((Bitmap) null)
                .setBigContentTitle(title)
                .setSummaryText(body)
            );
            return;
        }

        applyTextOnlyStyle(
            builder,
            title,
            body
        );
    }

    /**
     * "Small Poster" from the admin currently arrives as image_mode=small_icon.
     * Android's real status-bar small icon must be an app resource, not a remote
     * movie poster. The remote poster is therefore used as the large icon while
     * the body remains a readable BigText notification.
     */
    private void applySmallPosterStyle(
        NotificationCompat.Builder builder,
        String title,
        String body,
        String imageUrl
    ) {
        Bitmap poster =
            loadNotificationImage(imageUrl);

        if (poster != null) {
            builder.setLargeIcon(poster);
        }

        applyTextOnlyStyle(
            builder,
            title,
            body
        );
    }

    private void applyTextOnlyStyle(
        NotificationCompat.Builder builder,
        String title,
        String body
    ) {
        if (
            body != null
            && !body.trim().isEmpty()
        ) {
            builder.setStyle(
                new NotificationCompat.BigTextStyle()
                .bigText(body)
                .setBigContentTitle(title)
            );
        }
    }

    /**
     * Creates a real visual multi-poster notification without requiring a
     * custom XML RemoteViews layout. Up to eight remote TMDB images are loaded,
     * center-cropped and composed into one bitmap collage, then displayed with
     * BigPictureStyle. This works whenever FirebaseMessagingService is invoked.
     *
     * When the process is dead, Google Play services renders the backend's
     * standard single-image notification fallback instead, as expected.
     */
    private void applyMultiPosterStyle(
        NotificationCompat.Builder builder,
        String title,
        String body,
        String fallbackImageUrl,
        String artworkType,
        String mediaItemsJson,
        String posterUrlsJson
    ) {
        ArrayList<String> urls =
            extractMultiPosterUrls(
                mediaItemsJson,
                posterUrlsJson,
                artworkType,
                fallbackImageUrl
            );

        if (urls.isEmpty()) {
            applyBigPictureStyle(
                builder,
                title,
                body,
                fallbackImageUrl
            );
            return;
        }

        ArrayList<Bitmap> tiles =
            loadPreparedTiles(
                urls,
                artworkType
            );

        if (tiles.isEmpty()) {
            applyBigPictureStyle(
                builder,
                title,
                body,
                fallbackImageUrl
            );
            return;
        }

        Bitmap collage =
            createArtworkCollage(
                tiles,
                artworkType
            );

        if (collage == null) {
            Bitmap first = tiles.get(0);
            builder.setLargeIcon(first);
            builder.setStyle(
                new NotificationCompat.BigPictureStyle()
                .bigPicture(first)
                .bigLargeIcon((Bitmap) null)
                .setBigContentTitle(title)
                .setSummaryText(body)
            );
            return;
        }

        builder.setLargeIcon(
            tiles.get(0)
        );

        builder.setStyle(
            new NotificationCompat.BigPictureStyle()
            .bigPicture(collage)
            .bigLargeIcon((Bitmap) null)
            .setBigContentTitle(title)
            .setSummaryText(body)
        );

        Log.i(
            TAG,
            "[MULTI_POSTER] Rendered collage with "
            + tiles.size()
            + " image(s), artwork="
            + artworkType
        );
    }

    private PendingIntent buildContentIntent(
        RemoteMessage message,
        String deepLink,
        String type,
        String style,
        String imageMode,
        String artworkType,
        String mediaType,
        int tmdbId,
        String campaignId
    ) {
        int resolvedTmdbId = tmdbId;
        String resolvedMediaType =
            normalizeMediaType(mediaType);

        Uri linkUri = null;

        if (
            deepLink != null
            && !deepLink.trim().isEmpty()
        ) {
            try {
                linkUri = Uri.parse(deepLink.trim());

                if (
                    "streamix".equalsIgnoreCase(
                        linkUri.getScheme()
                    )
                ) {
                    String host = linkUri.getHost();

                    if (
                        "movie".equalsIgnoreCase(host)
                        || "tv".equalsIgnoreCase(host)
                    ) {
                        resolvedMediaType =
                            "tv".equalsIgnoreCase(host)
                            ? "tv"
                            : "movie";

                        if (resolvedTmdbId <= 0) {
                            List<String> segments =
                                linkUri.getPathSegments();

                            if (
                                segments != null
                                && !segments.isEmpty()
                            ) {
                                resolvedTmdbId =
                                    parsePositiveInt(
                                        segments.get(0)
                                    );
                            }
                        }
                    }
                }

            } catch (Throwable ignored) {
                linkUri = null;
            }
        }

        Intent mainIntent =
            new Intent(
                this,
                MainActivity.class
            );

        mainIntent.addFlags(
            Intent.FLAG_ACTIVITY_CLEAR_TOP
            | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        int requestCode =
            createNotificationId(message);

        int flags =
            PendingIntent.FLAG_UPDATE_CURRENT;

        if (
            Build.VERSION.SDK_INT
            >= Build.VERSION_CODES.M
        ) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        if (resolvedTmdbId > 0) {
            Intent detailIntent =
                new Intent(
                    this,
                    DetailsActivity.class
                );

            detailIntent.putExtra(
                "media_id",
                resolvedTmdbId
            );
            detailIntent.putExtra(
                "tmdb_id",
                resolvedTmdbId
            );
            detailIntent.putExtra(
                "media_type",
                resolvedMediaType
            );
            detailIntent.putExtra(
                "notification_type",
                type != null ? type : ""
            );
            detailIntent.putExtra(
                "notification_style",
                style != null ? style : ""
            );
            detailIntent.putExtra(
                "notification_image_mode",
                imageMode != null ? imageMode : ""
            );
            detailIntent.putExtra(
                "notification_artwork_type",
                artworkType != null ? artworkType : ""
            );
            detailIntent.putExtra(
                "notification_campaign_id",
                campaignId != null ? campaignId : ""
            );

            if (linkUri != null) {
                detailIntent.setData(linkUri);
            }

            return PendingIntent.getActivities(
                this,
                requestCode,
                new Intent[] {
                    mainIntent,
                    detailIntent
                },
                flags
            );
        }

        /*
         * Announcement / campaign without a single media destination.
         * Use the same action as the backend click_action so MainActivity can
         * identify this as a notification open even in the foreground path.
         */
        mainIntent.setAction(
            ACTION_NOTIFICATION_OPEN
        );
        mainIntent.putExtra(
            "deep_link",
            deepLink != null ? deepLink : ""
        );
        mainIntent.putExtra(
            "type",
            type != null ? type : ""
        );
        mainIntent.putExtra(
            "style",
            style != null ? style : ""
        );
        mainIntent.putExtra(
            "image_mode",
            imageMode != null ? imageMode : ""
        );
        mainIntent.putExtra(
            "artwork_type",
            artworkType != null ? artworkType : ""
        );
        mainIntent.putExtra(
            "campaign_id",
            campaignId != null ? campaignId : ""
        );

        return PendingIntent.getActivity(
            this,
            requestCode,
            mainIntent,
            flags
        );
    }

    private ArrayList<String> extractMultiPosterUrls(
        String mediaItemsJson,
        String posterUrlsJson,
        String artworkType,
        String fallbackImageUrl
    ) {
        LinkedHashSet<String> unique =
            new LinkedHashSet<String>();

        if (
            mediaItemsJson != null
            && !mediaItemsJson.trim().isEmpty()
        ) {
            try {
                JSONArray items =
                    new JSONArray(
                        mediaItemsJson.trim()
                    );

                for (
                    int i = 0;
                    i < items.length()
                    && unique.size() < MAX_MULTI_POSTER_IMAGES;
                    i++
                ) {
                    JSONObject item =
                        items.optJSONObject(i);

                    if (item == null) {
                        continue;
                    }

                    String url;

                    if ("backdrop".equals(artworkType)) {
                        url = firstNonEmpty(
                            item.optString("backdrop_url", ""),
                            item.optString("image_url", ""),
                            item.optString("poster_url", "")
                        );
                    } else {
                        url = firstNonEmpty(
                            item.optString("poster_url", ""),
                            item.optString("image_url", ""),
                            item.optString("backdrop_url", "")
                        );
                    }

                    addUsableImageUrl(
                        unique,
                        url
                    );
                }

            } catch (Throwable error) {
                Log.w(
                    TAG,
                    "[MULTI_POSTER] Unable to parse media_items JSON.",
                    error
                );
            }
        }

        if (
            posterUrlsJson != null
            && !posterUrlsJson.trim().isEmpty()
            && unique.size() < MAX_MULTI_POSTER_IMAGES
        ) {
            try {
                JSONArray urls =
                    new JSONArray(
                        posterUrlsJson.trim()
                    );

                for (
                    int i = 0;
                    i < urls.length()
                    && unique.size() < MAX_MULTI_POSTER_IMAGES;
                    i++
                ) {
                    addUsableImageUrl(
                        unique,
                        urls.optString(i, "")
                    );
                }

            } catch (Throwable error) {
                Log.w(
                    TAG,
                    "[MULTI_POSTER] Unable to parse poster_urls JSON.",
                    error
                );
            }
        }

        if (
            unique.isEmpty()
            && fallbackImageUrl != null
            && !fallbackImageUrl.trim().isEmpty()
        ) {
            addUsableImageUrl(
                unique,
                fallbackImageUrl
            );
        }

        return new ArrayList<String>(
            unique
        );
    }

    private ArrayList<Bitmap> loadPreparedTiles(
        ArrayList<String> urls,
        String artworkType
    ) {
        ArrayList<Bitmap> tiles =
            new ArrayList<Bitmap>();

        if (urls == null || urls.isEmpty()) {
            return tiles;
        }

        final boolean backdrop =
            "backdrop".equals(artworkType);

        final int targetWidth =
            backdrop ? 320 : 220;

        final int targetHeight =
            backdrop ? 180 : 330;

        for (
            int i = 0;
            i < urls.size()
            && tiles.size() < MAX_MULTI_POSTER_IMAGES;
            i++
        ) {
            Bitmap raw =
                loadNotificationImage(
                    urls.get(i)
                );

            if (raw == null) {
                continue;
            }

            Bitmap tile =
                centerCropBitmap(
                    raw,
                    targetWidth,
                    targetHeight
                );

            if (tile != null) {
                tiles.add(tile);
            }

            if (
                tile != raw
                && raw != null
                && !raw.isRecycled()
            ) {
                try {
                    raw.recycle();
                } catch (Throwable ignored) {
                }
            }
        }

        return tiles;
    }

    private Bitmap createArtworkCollage(
        ArrayList<Bitmap> tiles,
        String artworkType
    ) {
        if (tiles == null || tiles.isEmpty()) {
            return null;
        }

        int count = Math.min(
            tiles.size(),
            MAX_MULTI_POSTER_IMAGES
        );

        int columns;

        if (count <= 2) {
            columns = count;
        } else if (count <= 4) {
            columns = count;
        } else {
            columns = 4;
        }

        int rows =
            (int) Math.ceil(
                count / (double) columns
            );

        boolean backdrop =
            "backdrop".equals(artworkType);

        int cellWidth =
            backdrop ? 320 : 220;

        int cellHeight =
            backdrop ? 180 : 330;

        int gap = 4;

        int width =
            columns * cellWidth
            + (columns - 1) * gap;

        int height =
            rows * cellHeight
            + (rows - 1) * gap;

        try {
            Bitmap result =
                Bitmap.createBitmap(
                    width,
                    height,
                    Bitmap.Config.ARGB_8888
                );

            Canvas canvas =
                new Canvas(result);

            canvas.drawColor(
                Color.BLACK
            );

            Paint paint =
                new Paint(
                    Paint.ANTI_ALIAS_FLAG
                    | Paint.FILTER_BITMAP_FLAG
                );

            for (int i = 0; i < count; i++) {
                Bitmap tile = tiles.get(i);

                if (
                    tile == null
                    || tile.isRecycled()
                ) {
                    continue;
                }

                int row = i / columns;
                int column = i % columns;

                int left =
                    column * (cellWidth + gap);

                int top =
                    row * (cellHeight + gap);

                Rect destination =
                    new Rect(
                        left,
                        top,
                        left + cellWidth,
                        top + cellHeight
                    );

                canvas.drawBitmap(
                    tile,
                    null,
                    destination,
                    paint
                );
            }

            return result;

        } catch (Throwable error) {
            Log.w(
                TAG,
                "[MULTI_POSTER] Unable to build collage bitmap.",
                error
            );
            return null;
        }
    }

    private Bitmap centerCropBitmap(
        Bitmap source,
        int targetWidth,
        int targetHeight
    ) {
        if (
            source == null
            || source.isRecycled()
            || source.getWidth() <= 0
            || source.getHeight() <= 0
            || targetWidth <= 0
            || targetHeight <= 0
        ) {
            return null;
        }

        try {
            int sourceWidth = source.getWidth();
            int sourceHeight = source.getHeight();

            float sourceRatio =
                sourceWidth / (float) sourceHeight;

            float targetRatio =
                targetWidth / (float) targetHeight;

            int cropLeft = 0;
            int cropTop = 0;
            int cropWidth = sourceWidth;
            int cropHeight = sourceHeight;

            if (sourceRatio > targetRatio) {
                cropWidth =
                    Math.round(
                        sourceHeight * targetRatio
                    );
                cropLeft =
                    Math.max(
                        0,
                        (sourceWidth - cropWidth) / 2
                    );
            } else if (sourceRatio < targetRatio) {
                cropHeight =
                    Math.round(
                        sourceWidth / targetRatio
                    );
                cropTop =
                    Math.max(
                        0,
                        (sourceHeight - cropHeight) / 2
                    );
            }

            Bitmap output =
                Bitmap.createBitmap(
                    targetWidth,
                    targetHeight,
                    Bitmap.Config.ARGB_8888
                );

            Canvas canvas =
                new Canvas(output);

            Paint paint =
                new Paint(
                    Paint.ANTI_ALIAS_FLAG
                    | Paint.FILTER_BITMAP_FLAG
                );

            Rect sourceRect =
                new Rect(
                    cropLeft,
                    cropTop,
                    cropLeft + cropWidth,
                    cropTop + cropHeight
                );

            Rect targetRect =
                new Rect(
                    0,
                    0,
                    targetWidth,
                    targetHeight
                );

            canvas.drawBitmap(
                source,
                sourceRect,
                targetRect,
                paint
            );

            return output;

        } catch (Throwable error) {
            Log.w(
                TAG,
                "Unable to prepare notification artwork tile.",
                error
            );
            return source;
        }
    }

    private Bitmap loadNotificationImage(String imageUrl) {
        if (
            imageUrl == null
            || imageUrl.trim().isEmpty()
        ) {
            return null;
        }

        HttpURLConnection connection = null;
        InputStream input = null;

        try {
            URL url = new URL(imageUrl.trim());
            String protocol = url.getProtocol();

            if (
                !"https".equalsIgnoreCase(protocol)
                && !"http".equalsIgnoreCase(protocol)
            ) {
                return null;
            }

            connection =
                (HttpURLConnection)
                url.openConnection();

            connection.setConnectTimeout(3500);
            connection.setReadTimeout(4500);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty(
                "Accept",
                "image/*"
            );

            int code =
                connection.getResponseCode();

            if (
                code < 200
                || code >= 300
            ) {
                return null;
            }

            input = connection.getInputStream();

            return BitmapFactory.decodeStream(input);

        } catch (Throwable error) {
            Log.w(
                TAG,
                "Unable to load notification image: "
                + safeUrlHost(imageUrl),
                error
            );
            return null;

        } finally {
            try {
                if (input != null) {
                    input.close();
                }
            } catch (Exception ignored) {
            }

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private int createNotificationId(RemoteMessage message) {
        String messageId =
            message != null
            ? message.getMessageId()
            : null;

        if (
            messageId != null
            && !messageId.trim().isEmpty()
        ) {
            int value = messageId.hashCode();

            return value == Integer.MIN_VALUE
                ? 1
                : Math.abs(value);
        }

        long now = System.currentTimeMillis();

        int value = (int) (
            now ^ (now >>> 32)
        );

        if (value == Integer.MIN_VALUE) {
            return 1;
        }

        value = Math.abs(value);
        return value == 0 ? 1 : value;
    }

    private int countMediaItems(
        String mediaItemsJson,
        String posterUrlsJson
    ) {
        try {
            if (
                mediaItemsJson != null
                && !mediaItemsJson.trim().isEmpty()
            ) {
                return new JSONArray(
                    mediaItemsJson.trim()
                ).length();
            }
        } catch (Throwable ignored) {
        }

        try {
            if (
                posterUrlsJson != null
                && !posterUrlsJson.trim().isEmpty()
            ) {
                return new JSONArray(
                    posterUrlsJson.trim()
                ).length();
            }
        } catch (Throwable ignored) {
        }

        return 0;
    }

    private String resolveCategory(String style) {
        if ("announcement".equals(style)) {
            return NotificationCompat.CATEGORY_MESSAGE;
        }

        if ("continue_watching".equals(style)) {
            return NotificationCompat.CATEGORY_RECOMMENDATION;
        }

        return NotificationCompat.CATEGORY_RECOMMENDATION;
    }

    private String normalizeStyle(String value) {
        String cleanValue =
            clean(value).toLowerCase();

        if ("continue_watching".equals(cleanValue)) {
            return "continue_watching";
        }

        if ("multi_poster".equals(cleanValue)) {
            return "multi_poster";
        }

        if ("announcement".equals(cleanValue)) {
            return "announcement";
        }

        return "recommendation";
    }

    private String normalizeImageMode(
        String value,
        String style,
        String imageUrl
    ) {
        String cleanValue =
            clean(value).toLowerCase();

        if (
            "multi_poster".equals(cleanValue)
            || "multiple_poster".equals(cleanValue)
            || "multiple_posters".equals(cleanValue)
        ) {
            return "multi_poster";
        }

        if (
            "small_icon".equals(cleanValue)
            || "small_poster".equals(cleanValue)
            || "poster".equals(cleanValue)
        ) {
            return "small_icon";
        }

        if (
            "none".equals(cleanValue)
            || "text_only".equals(cleanValue)
            || "text".equals(cleanValue)
        ) {
            return "none";
        }

        if (
            "big_picture".equals(cleanValue)
            || "big".equals(cleanValue)
        ) {
            return "big_picture";
        }

        if ("multi_poster".equals(style)) {
            return "multi_poster";
        }

        if (
            imageUrl != null
            && !imageUrl.trim().isEmpty()
        ) {
            return "big_picture";
        }

        return "none";
    }

    private String normalizeArtworkType(String value) {
        return "backdrop".equalsIgnoreCase(
            clean(value)
        )
        ? "backdrop"
        : "poster";
    }

    private String value(
        Map<String, String> data,
        String key
    ) {
        if (
            data == null
            || key == null
        ) {
            return "";
        }

        String value = data.get(key);
        return value != null ? value : "";
    }

    private String clean(String value) {
        return value != null ? value.trim() : "";
    }

    private String normalizeMediaType(String value) {
        return "tv".equalsIgnoreCase(clean(value))
            ? "tv"
            : "movie";
    }

    private int parsePositiveInt(String value) {
        try {
            int parsed =
                Integer.parseInt(clean(value));

            return parsed > 0 ? parsed : 0;

        } catch (Exception ignored) {
            return 0;
        }
    }

    private String firstNonEmpty(
        String first,
        String second,
        String third
    ) {
        if (
            first != null
            && !first.trim().isEmpty()
        ) {
            return first.trim();
        }

        if (
            second != null
            && !second.trim().isEmpty()
        ) {
            return second.trim();
        }

        if (
            third != null
            && !third.trim().isEmpty()
        ) {
            return third.trim();
        }

        return "";
    }

    private void addUsableImageUrl(
        LinkedHashSet<String> output,
        String value
    ) {
        if (
            output == null
            || output.size() >= MAX_MULTI_POSTER_IMAGES
            || value == null
            || value.trim().isEmpty()
        ) {
            return;
        }

        String cleanUrl = value.trim();

        try {
            Uri uri = Uri.parse(cleanUrl);
            String scheme = uri.getScheme();

            if (
                "https".equalsIgnoreCase(scheme)
                || "http".equalsIgnoreCase(scheme)
            ) {
                output.add(cleanUrl);
            }
        } catch (Throwable ignored) {
        }
    }

    private String safeMessageId(RemoteMessage message) {
        if (message == null) {
            return "none";
        }

        String id = message.getMessageId();
        return safeLogValue(id);
    }

    private String safeLogValue(String value) {
        if (
            value == null
            || value.trim().isEmpty()
        ) {
            return "none";
        }

        String cleanValue = value.trim();

        if (cleanValue.length() <= 32) {
            return cleanValue;
        }

        return cleanValue.substring(0, 32);
    }

    private String safeUrlHost(String value) {
        try {
            Uri uri = Uri.parse(
                value != null ? value.trim() : ""
            );

            String host = uri.getHost();
            return host != null ? host : "unknown-host";

        } catch (Throwable ignored) {
            return "unknown-host";
        }
    }
}
