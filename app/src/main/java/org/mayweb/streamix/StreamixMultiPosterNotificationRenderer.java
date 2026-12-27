package org.mayweb.streamix;

import android.Manifest;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Build;
import android.os.PersistableBundle;
import android.util.Log;
import android.view.View;
import android.widget.RemoteViews;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Builds the MovieBox-style compact/expanded Multi Poster notification using a real
 * RemoteViews grid. Up to 10 artwork tiles are independent ImageViews and
 * can therefore have its own PendingIntent/deep link.
 */
public final class StreamixMultiPosterNotificationRenderer {

    private static final String TAG = "StreamixFCM";
    private static final int MAX_ITEMS = 10;
    private static final int IMMEDIATE_NETWORK_BUDGET_SECONDS = 6;
    private static final int BACKGROUND_NETWORK_BUDGET_SECONDS = 12;
    private static final long CACHE_MAX_AGE_MS = 48L * 60L * 60L * 1000L;
    private static final int MAX_IMAGE_DOWNLOAD_BYTES = 2 * 1024 * 1024;

    private static final int[] IMAGE_VIEW_IDS = new int[] {
        R.id.multi_image_1,
        R.id.multi_image_2,
        R.id.multi_image_3,
        R.id.multi_image_4,
        R.id.multi_image_5,
        R.id.multi_image_6,
        R.id.multi_image_7,
        R.id.multi_image_8,
        R.id.multi_image_9,
        R.id.multi_image_10
    };

    private static final int[] COMPACT_IMAGE_VIEW_IDS = new int[] {
        R.id.compact_image_1,
        R.id.compact_image_2,
        R.id.compact_image_3
    };

    private StreamixMultiPosterNotificationRenderer() {
    }

    public static final class RenderResult {
        public final boolean posted;
        public final int loadedCount;
        public final int requestedCount;

        RenderResult(
            boolean posted,
            int loadedCount,
            int requestedCount
        ) {
            this.posted = posted;
            this.loadedCount = Math.max(0, loadedCount);
            this.requestedCount = Math.max(0, requestedCount);
        }

        public boolean isComplete() {
            return posted
                && requestedCount > 0
                && loadedCount >= requestedCount;
        }
    }

    public static boolean render(
        Context context,
        PersistableBundle extras
    ) {
        return renderDetailed(context, extras).posted;
    }

    public static RenderResult renderDetailed(
        Context context,
        PersistableBundle extras
    ) {
        return renderDetailed(context, extras, false);
    }

    public static RenderResult renderDetailed(
        Context context,
        PersistableBundle extras,
        boolean backgroundRetry
    ) {
        if (context == null || extras == null) {
            return new RenderResult(false, 0, 0);
        }

        Context app = context.getApplicationContext();

        if (
            Build.VERSION.SDK_INT >= 33
            && ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(
                TAG,
                "[MULTI_POSTER_RENDER] POST_NOTIFICATIONS is not granted."
            );
            return new RenderResult(false, 0, 0);
        }

        StreamixFcmManager.ensureNotificationChannel(app);

        NotificationManager manager =
            (NotificationManager) app.getSystemService(
                Context.NOTIFICATION_SERVICE
            );

        if (manager == null) {
            return new RenderResult(false, 0, 0);
        }

        int notificationId =
            extras.getInt(
                StreamixMultiPosterScheduler.EXTRA_NOTIFICATION_ID,
                1
            );

        String title = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_TITLE,
            "Streamix"
        );

        String body = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_BODY,
            ""
        );

        String imageUrl = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_IMAGE_URL,
            ""
        );

        String deepLink = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_DEEP_LINK,
            ""
        );

        String type = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_TYPE,
            "multi_poster"
        );

        String style = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_STYLE,
            "multi_poster"
        );

        String imageMode = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_IMAGE_MODE,
            "multi_poster"
        );

        String artworkType = normalizeArtworkType(
            value(
                extras,
                StreamixMultiPosterScheduler.EXTRA_ARTWORK_TYPE,
                "poster"
            )
        );

        String mediaType = normalizeMediaType(
            value(
                extras,
                StreamixMultiPosterScheduler.EXTRA_MEDIA_TYPE,
                "movie"
            )
        );

        int tmdbId = extras.getInt(
            StreamixMultiPosterScheduler.EXTRA_TMDB_ID,
            0
        );

        String campaignId = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_CAMPAIGN_ID,
            ""
        );

        String mediaItemsJson = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_MEDIA_ITEMS,
            ""
        );

        String posterUrlsJson = value(
            extras,
            StreamixMultiPosterScheduler.EXTRA_POSTER_URLS,
            ""
        );

        ArrayList<MediaItem> items =
            parseMediaItems(
                mediaItemsJson,
                posterUrlsJson,
                artworkType,
                imageUrl
            );

        final int requestedCount = items.size();

        if (items.isEmpty()) {
            Log.w(
                TAG,
                "[MULTI_POSTER_RENDER] No usable media artwork."
            );
            return new RenderResult(false, 0, 0);
        }

        pruneArtworkCache(app);

        loadArtworkConcurrently(
            app,
            items,
            artworkType,
            backgroundRetry
                ? BACKGROUND_NETWORK_BUDGET_SECONDS
                : IMMEDIATE_NETWORK_BUDGET_SECONDS
        );

        int loadedCount = 0;

        for (int i = 0; i < items.size(); i++) {
            Bitmap bitmap = items.get(i).bitmap;
            if (bitmap != null) {
                loadedCount++;
            }
        }

        /*
         * Atomic publish rule: never expose a half-filled poster grid.
         * Every requested tile must be decoded successfully before the rich
         * RemoteViews replaces the text fallback. Successfully downloaded
         * artwork is already persisted in the notification disk cache, so a
         * later retry only has to fetch the missing tiles.
         */
        if (loadedCount < requestedCount) {
            Log.w(
                TAG,
                "[MULTI_POSTER_RENDER] Artwork set incomplete; rich grid withheld"
                + " loaded=" + loadedCount
                + "/" + requestedCount
                + " retry=" + backgroundRetry
            );

            recycleLoadedBitmaps(items);
            return new RenderResult(
                false,
                loadedCount,
                requestedCount
            );
        }

        int layoutId =
            "backdrop".equals(artworkType)
            ? R.layout.notification_streamix_multi_backdrop
            : R.layout.notification_streamix_multi_poster;

        RemoteViews expanded =
            new RemoteViews(
                app.getPackageName(),
                layoutId
            );

        int compactLayoutId =
            "backdrop".equals(artworkType)
            ? R.layout.notification_streamix_multi_backdrop_compact
            : R.layout.notification_streamix_multi_poster_compact;

        RemoteViews compact =
            new RemoteViews(
                app.getPackageName(),
                compactLayoutId
            );

        expanded.setTextViewText(
            R.id.multi_title,
            title
        );

        compact.setTextViewText(
            R.id.compact_title,
            title
        );

        if (body.trim().isEmpty()) {
            expanded.setViewVisibility(
                R.id.multi_body,
                View.GONE
            );
            compact.setViewVisibility(
                R.id.compact_body,
                View.GONE
            );
        } else {
            expanded.setViewVisibility(
                R.id.multi_body,
                View.VISIBLE
            );
            expanded.setTextViewText(
                R.id.multi_body,
                body
            );

            compact.setViewVisibility(
                R.id.compact_body,
                View.VISIBLE
            );
            compact.setTextViewText(
                R.id.compact_body,
                body
            );
        }

        int visibleSlot = 0;

        for (int i = 0; i < IMAGE_VIEW_IDS.length; i++) {
            int viewId = IMAGE_VIEW_IDS[i];

            while (
                visibleSlot < items.size()
                && items.get(visibleSlot).bitmap == null
            ) {
                visibleSlot++;
            }

            if (visibleSlot >= items.size()) {
                expanded.setViewVisibility(
                    viewId,
                    View.INVISIBLE
                );
                continue;
            }

            MediaItem item = items.get(visibleSlot);

            expanded.setViewVisibility(
                viewId,
                View.VISIBLE
            );

            expanded.setImageViewBitmap(
                viewId,
                item.bitmap
            );

            PendingIntent tileIntent =
                buildDestinationPendingIntent(
                    app,
                    notificationId,
                    visibleSlot + 1,
                    item.deepLink,
                    type,
                    style,
                    imageMode,
                    artworkType,
                    item.mediaType,
                    item.tmdbId,
                    campaignId
                );

            if (tileIntent != null) {
                expanded.setOnClickPendingIntent(
                    viewId,
                    tileIntent
                );
            }

            visibleSlot++;
        }

        /*
         * Compact state: MovieBox-like row with three small poster/backdrop
         * thumbnails. No largeIcon is used, because that creates the extra
         * top-right artwork that made the previous Streamix notification busy.
         */
        int compactSlot = 0;

        for (int i = 0; i < COMPACT_IMAGE_VIEW_IDS.length; i++) {
            int viewId = COMPACT_IMAGE_VIEW_IDS[i];

            while (
                compactSlot < items.size()
                && items.get(compactSlot).bitmap == null
            ) {
                compactSlot++;
            }

            if (compactSlot >= items.size()) {
                compact.setViewVisibility(
                    viewId,
                    View.GONE
                );
                continue;
            }

            MediaItem item = items.get(compactSlot);

            compact.setViewVisibility(
                viewId,
                View.VISIBLE
            );
            compact.setImageViewBitmap(
                viewId,
                item.bitmap
            );

            PendingIntent compactTileIntent =
                buildDestinationPendingIntent(
                    app,
                    notificationId,
                    20 + compactSlot,
                    item.deepLink,
                    type,
                    style,
                    imageMode,
                    artworkType,
                    item.mediaType,
                    item.tmdbId,
                    campaignId
                );

            if (compactTileIntent != null) {
                compact.setOnClickPendingIntent(
                    viewId,
                    compactTileIntent
                );
            }

            compactSlot++;
        }

        PendingIntent overallIntent =
            buildDestinationPendingIntent(
                app,
                notificationId,
                0,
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
                app,
                StreamixFcmManager.CHANNEL_ID
            )
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setStyle(
                new NotificationCompat.DecoratedCustomViewStyle()
            )
            .setCustomContentView(compact)
            .setCustomBigContentView(expanded)
            .setCustomHeadsUpContentView(compact);

        try {
            builder.setColor(
                ContextCompat.getColor(
                    app,
                    R.color.streamix
                )
            );
        } catch (Throwable ignored) {
        }


        if (overallIntent != null) {
            builder.setContentIntent(overallIntent);
        }

        try {
            manager.notify(
                notificationId,
                builder.build()
            );

            Log.i(
                TAG,
                "[MULTI_POSTER_RENDER] Posted RemoteViews notification"
                + " id=" + notificationId
                + " loaded=" + loadedCount
                + " artwork=" + artworkType
                + " campaign=" + safeLog(campaignId)
            );

            return new RenderResult(
                true,
                loadedCount,
                requestedCount
            );

        } catch (Throwable error) {
            Log.e(
                TAG,
                "[MULTI_POSTER_RENDER] Unable to post RemoteViews notification.",
                error
            );
            return new RenderResult(
                false,
                loadedCount,
                requestedCount
            );
        }
    }

    private static ArrayList<MediaItem> parseMediaItems(
        String mediaItemsJson,
        String posterUrlsJson,
        String artworkType,
        String fallbackImageUrl
    ) {
        ArrayList<MediaItem> result =
            new ArrayList<MediaItem>();

        LinkedHashSet<String> usedUrls =
            new LinkedHashSet<String>();

        if (!clean(mediaItemsJson).isEmpty()) {
            try {
                JSONArray array =
                    new JSONArray(mediaItemsJson.trim());

                for (
                    int i = 0;
                    i < array.length()
                    && result.size() < MAX_ITEMS;
                    i++
                ) {
                    JSONObject object =
                        array.optJSONObject(i);

                    if (object == null) {
                        continue;
                    }

                    String poster = clean(
                        object.optString("poster_url", "")
                    );
                    String backdrop = clean(
                        object.optString("backdrop_url", "")
                    );
                    String generic = clean(
                        object.optString("image_url", "")
                    );

                    String primary =
                        "backdrop".equals(artworkType)
                        ? firstNonEmpty(backdrop, generic, poster)
                        : firstNonEmpty(poster, generic, backdrop);

                    if (
                        !isUsableHttpUrl(primary)
                        || usedUrls.contains(primary)
                    ) {
                        continue;
                    }

                    usedUrls.add(primary);

                    MediaItem item = new MediaItem();
                    item.tmdbId = Math.max(
                        0,
                        object.optInt("tmdb_id", 0)
                    );
                    item.mediaType = normalizeMediaType(
                        object.optString("media_type", "movie")
                    );
                    item.title = clean(
                        object.optString("title", "")
                    );
                    item.deepLink = clean(
                        object.optString("deep_link", "")
                    );

                    if ("backdrop".equals(artworkType)) {
                        addCandidate(item, backdrop);
                        addCandidate(item, generic);
                        addCandidate(item, poster);
                    } else {
                        addCandidate(item, poster);
                        addCandidate(item, generic);
                        addCandidate(item, backdrop);
                    }

                    if (item.artworkCandidates.isEmpty()) {
                        continue;
                    }

                    item.artworkUrl =
                        item.artworkCandidates.get(0);

                    if (
                        item.deepLink.isEmpty()
                        && item.tmdbId > 0
                    ) {
                        item.deepLink =
                            "streamix://"
                            + item.mediaType
                            + "/"
                            + item.tmdbId;
                    }

                    result.add(item);
                }

            } catch (Throwable error) {
                Log.w(
                    TAG,
                    "[MULTI_POSTER_RENDER] Unable to parse media_items.",
                    error
                );
            }
        }

        /* Backward-compatible fallback for older campaigns. */
        if (
            result.size() < MAX_ITEMS
            && !clean(posterUrlsJson).isEmpty()
        ) {
            try {
                JSONArray array =
                    new JSONArray(posterUrlsJson.trim());

                for (
                    int i = 0;
                    i < array.length()
                    && result.size() < MAX_ITEMS;
                    i++
                ) {
                    String url = clean(
                        array.optString(i, "")
                    );

                    if (
                        !isUsableHttpUrl(url)
                        || usedUrls.contains(url)
                    ) {
                        continue;
                    }

                    usedUrls.add(url);

                    MediaItem item = new MediaItem();
                    item.mediaType = "movie";
                    addCandidate(item, url);
                    item.artworkUrl = url;
                    result.add(item);
                }

            } catch (Throwable error) {
                Log.w(
                    TAG,
                    "[MULTI_POSTER_RENDER] Unable to parse poster_urls.",
                    error
                );
            }
        }

        if (
            result.isEmpty()
            && isUsableHttpUrl(fallbackImageUrl)
        ) {
            MediaItem item = new MediaItem();
            item.mediaType = "movie";
            addCandidate(item, fallbackImageUrl);
            item.artworkUrl = clean(fallbackImageUrl);
            result.add(item);
        }

        return result;
    }

    private static void addCandidate(
        MediaItem item,
        String url
    ) {
        if (item == null || !isUsableHttpUrl(url)) {
            return;
        }

        String cleanUrl = clean(url);
        if (!item.artworkCandidates.contains(cleanUrl)) {
            item.artworkCandidates.add(cleanUrl);
        }
    }

    private static void loadArtworkConcurrently(
        final Context context,
        final ArrayList<MediaItem> items,
        final String artworkType,
        final int networkBudgetSeconds
    ) {
        if (
            context == null
            || items == null
            || items.isEmpty()
        ) {
            return;
        }

        int threadCount = Math.min(5, items.size());
        ExecutorService executor =
            Executors.newFixedThreadPool(threadCount);

        ArrayList<Callable<Bitmap>> tasks =
            new ArrayList<Callable<Bitmap>>();

        for (int i = 0; i < items.size(); i++) {
            final MediaItem item = items.get(i);

            tasks.add(
                new Callable<Bitmap>() {
                    @Override
                    public Bitmap call() {
                        return loadPreparedArtwork(
                            context,
                            item,
                            artworkType
                        );
                    }
                }
            );
        }

        try {
            List<Future<Bitmap>> futures =
                executor.invokeAll(
                    tasks,
                    Math.max(1, networkBudgetSeconds),
                    TimeUnit.SECONDS
                );

            for (
                int i = 0;
                i < futures.size()
                && i < items.size();
                i++
            ) {
                Future<Bitmap> future = futures.get(i);

                if (
                    future == null
                    || future.isCancelled()
                ) {
                    continue;
                }

                try {
                    items.get(i).bitmap = future.get();
                } catch (Throwable ignored) {
                }
            }

        } catch (Throwable error) {
            Log.w(
                TAG,
                "[MULTI_POSTER_RENDER] Artwork batch interrupted.",
                error
            );

        } finally {
            executor.shutdownNow();
        }
    }

    private static Bitmap loadPreparedArtwork(
        Context context,
        MediaItem item,
        String artworkType
    ) {
        if (context == null || item == null) {
            return null;
        }

        final boolean backdrop =
            "backdrop".equals(artworkType);
        final int targetWidth = backdrop ? 200 : 128;
        final int targetHeight = backdrop ? 112 : 192;
        final float radius = backdrop ? 14f : 16f;

        ArrayList<String> candidates =
            new ArrayList<String>();
        candidates.addAll(item.artworkCandidates);

        if (
            candidates.isEmpty()
            && isUsableHttpUrl(item.artworkUrl)
        ) {
            candidates.add(item.artworkUrl);
        }

        /* Cache-first. No network request is made for an already prepared tile. */
        for (int i = 0; i < candidates.size(); i++) {
            String candidate = candidates.get(i);
            Bitmap cached = readPreparedFromCache(
                context,
                candidate,
                artworkType,
                targetWidth,
                targetHeight
            );
            if (cached != null) {
                item.artworkUrl = candidate;
                return cached;
            }
        }

        /*
         * Try the preferred artwork first, then the item's alternate image_url /
         * poster/backdrop URL. This prevents one bad TMDB artwork URL from leaving
         * the entire 10-item campaign permanently incomplete.
         */
        for (int i = 0; i < candidates.size(); i++) {
            String candidate = candidates.get(i);
            Bitmap raw = downloadBitmap(
                candidate,
                artworkType
            );

            if (raw == null) {
                continue;
            }

            Bitmap prepared = cropRounded(
                raw,
                targetWidth,
                targetHeight,
                radius
            );

            if (
                prepared != raw
                && !raw.isRecycled()
            ) {
                try {
                    raw.recycle();
                } catch (Throwable ignored) {
                }
            }

            if (prepared == null) {
                continue;
            }

            writePreparedToCache(
                context,
                candidate,
                artworkType,
                targetWidth,
                targetHeight,
                prepared
            );

            item.artworkUrl = candidate;
            return prepared;
        }

        return null;
    }

    private static Bitmap downloadBitmap(
        String imageUrl,
        String artworkType
    ) {
        if (!isUsableHttpUrl(imageUrl)) {
            return null;
        }

        HttpURLConnection connection = null;
        InputStream input = null;
        ByteArrayOutputStream output = null;

        try {
            String requestUrl = optimizeNotificationImageUrl(
                imageUrl,
                artworkType
            );
            URL url = new URL(requestUrl);
            connection =
                (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(2200);
            connection.setReadTimeout(4200);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "image/*");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty(
                "User-Agent",
                "Streamix-Android-Notification/1.1"
            );

            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                return null;
            }

            long expected = -1L;
            try {
                expected = connection.getContentLengthLong();
            } catch (Throwable ignored) {
            }

            if (expected > MAX_IMAGE_DOWNLOAD_BYTES) {
                return null;
            }

            input = connection.getInputStream();
            output = new ByteArrayOutputStream(
                expected > 0L && expected < 512L * 1024L
                    ? (int) expected
                    : 64 * 1024
            );

            byte[] buffer = new byte[8192];
            int read;
            int total = 0;

            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_IMAGE_DOWNLOAD_BYTES) {
                    return null;
                }
                output.write(buffer, 0, read);
            }

            byte[] bytes = output.toByteArray();

            /*
             * Never decode a truncated body into a partially-painted poster.
             * TMDB normally returns Content-Length; when it does, require the
             * complete body before BitmapFactory sees it.
             */
            if (
                expected > 0L
                && bytes.length < expected
            ) {
                Log.w(
                    TAG,
                    "[MULTI_POSTER_RENDER] Truncated artwork rejected host="
                    + safeHost(imageUrl)
                    + " bytes=" + bytes.length
                    + "/" + expected
                );
                return null;
            }

            Bitmap decoded = BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.length
            );

            if (
                decoded == null
                || decoded.getWidth() < 40
                || decoded.getHeight() < 40
            ) {
                if (decoded != null && !decoded.isRecycled()) {
                    try {
                        decoded.recycle();
                    } catch (Throwable ignored) {
                    }
                }
                return null;
            }

            return decoded;

        } catch (Throwable error) {
            Log.w(
                TAG,
                "[MULTI_POSTER_RENDER] Artwork download failed host="
                + safeHost(imageUrl)
            );
            return null;

        } finally {
            try {
                if (input != null) {
                    input.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (output != null) {
                    output.close();
                }
            } catch (Throwable ignored) {
            }

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String optimizeNotificationImageUrl(
        String imageUrl,
        String artworkType
    ) {
        String cleanUrl = clean(imageUrl);
        if (cleanUrl.isEmpty()) {
            return cleanUrl;
        }

        if (cleanUrl.contains("image.tmdb.org/t/p/")) {
            String tmdbSize =
                "backdrop".equals(artworkType)
                ? "w300"
                : "w185";

            return cleanUrl.replaceFirst(
                "/t/p/(original|w[0-9]+)/",
                "/t/p/" + tmdbSize + "/"
            );
        }

        return cleanUrl;
    }

    private static File artworkCacheDirectory(Context context) {
        File directory = new File(
            context.getCacheDir(),
            "streamix_notification_artwork_v1"
        );
        if (!directory.exists()) {
            try {
                directory.mkdirs();
            } catch (Throwable ignored) {
            }
        }
        return directory;
    }

    private static File artworkCacheFile(
        Context context,
        String imageUrl,
        String artworkType,
        int width,
        int height
    ) {
        String key = sha256(
            clean(imageUrl)
            + "|"
            + clean(artworkType)
            + "|"
            + width
            + "x"
            + height
        );
        return new File(
            artworkCacheDirectory(context),
            key + ".png"
        );
    }

    private static Bitmap readPreparedFromCache(
        Context context,
        String imageUrl,
        String artworkType,
        int width,
        int height
    ) {
        try {
            File file = artworkCacheFile(
                context,
                imageUrl,
                artworkType,
                width,
                height
            );

            if (!file.isFile() || file.length() <= 0L) {
                return null;
            }

            Bitmap bitmap = BitmapFactory.decodeFile(
                file.getAbsolutePath()
            );

            if (
                bitmap == null
                || bitmap.getWidth() != width
                || bitmap.getHeight() != height
            ) {
                try {
                    file.delete();
                } catch (Throwable ignored) {
                }
                if (bitmap != null && !bitmap.isRecycled()) {
                    try {
                        bitmap.recycle();
                    } catch (Throwable ignored) {
                    }
                }
                return null;
            }

            try {
                file.setLastModified(System.currentTimeMillis());
            } catch (Throwable ignored) {
            }

            return bitmap;

        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writePreparedToCache(
        Context context,
        String imageUrl,
        String artworkType,
        int width,
        int height,
        Bitmap bitmap
    ) {
        if (bitmap == null || bitmap.isRecycled()) {
            return;
        }

        FileOutputStream output = null;
        File temp = null;

        try {
            File target = artworkCacheFile(
                context,
                imageUrl,
                artworkType,
                width,
                height
            );
            temp = new File(
                target.getParentFile(),
                target.getName() + ".part"
            );

            output = new FileOutputStream(temp, false);
            boolean compressed = bitmap.compress(
                Bitmap.CompressFormat.PNG,
                100,
                output
            );
            output.flush();
            output.close();
            output = null;

            if (!compressed || temp.length() <= 0L) {
                temp.delete();
                return;
            }

            if (target.exists()) {
                target.delete();
            }

            if (!temp.renameTo(target)) {
                /* If atomic rename is unavailable, simply discard this cache write. */
                temp.delete();
            }

        } catch (Throwable ignored) {
            if (temp != null) {
                try {
                    temp.delete();
                } catch (Throwable ignoredAgain) {
                }
            }
        } finally {
            try {
                if (output != null) {
                    output.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void pruneArtworkCache(Context context) {
        try {
            File directory = artworkCacheDirectory(context);
            File[] files = directory.listFiles();
            if (files == null) {
                return;
            }

            long cutoff =
                System.currentTimeMillis()
                - CACHE_MAX_AGE_MS;

            for (int i = 0; i < files.length; i++) {
                File file = files[i];
                if (
                    file == null
                    || !file.isFile()
                ) {
                    continue;
                }

                if (
                    file.getName().endsWith(".part")
                    || file.lastModified() < cutoff
                ) {
                    try {
                        file.delete();
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest =
                MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(
                clean(value).getBytes("UTF-8")
            );
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < bytes.length; i++) {
                builder.append(
                    String.format("%02x", bytes[i] & 0xff)
                );
            }
            return builder.toString();
        } catch (Throwable ignored) {
            return Integer.toHexString(clean(value).hashCode());
        }
    }

    private static void recycleLoadedBitmaps(
        ArrayList<MediaItem> items
    ) {
        if (items == null) {
            return;
        }

        for (int i = 0; i < items.size(); i++) {
            Bitmap bitmap = items.get(i).bitmap;
            if (bitmap != null && !bitmap.isRecycled()) {
                try {
                    bitmap.recycle();
                } catch (Throwable ignored) {
                }
            }
            items.get(i).bitmap = null;
        }
    }

    private static Bitmap cropRounded(
        Bitmap source,
        int targetWidth,
        int targetHeight,
        float cornerRadius
    ) {
        if (
            source == null
            || source.isRecycled()
            || source.getWidth() <= 0
            || source.getHeight() <= 0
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
                cropWidth = Math.round(
                    sourceHeight * targetRatio
                );
                cropLeft = Math.max(
                    0,
                    (sourceWidth - cropWidth) / 2
                );
            } else if (sourceRatio < targetRatio) {
                cropHeight = Math.round(
                    sourceWidth / targetRatio
                );
                cropTop = Math.max(
                    0,
                    (sourceHeight - cropHeight) / 2
                );
            }

            Bitmap cropped =
                Bitmap.createBitmap(
                    source,
                    cropLeft,
                    cropTop,
                    cropWidth,
                    cropHeight
                );

            Bitmap scaled =
                Bitmap.createScaledBitmap(
                    cropped,
                    targetWidth,
                    targetHeight,
                    true
                );

            if (
                cropped != source
                && cropped != scaled
                && !cropped.isRecycled()
            ) {
                try {
                    cropped.recycle();
                } catch (Throwable ignored) {
                }
            }

            Bitmap output =
                Bitmap.createBitmap(
                    targetWidth,
                    targetHeight,
                    Bitmap.Config.ARGB_8888
                );

            Canvas canvas = new Canvas(output);
            Paint paint = new Paint(
                Paint.ANTI_ALIAS_FLAG
                | Paint.FILTER_BITMAP_FLAG
            );

            BitmapShader shader =
                new BitmapShader(
                    scaled,
                    Shader.TileMode.CLAMP,
                    Shader.TileMode.CLAMP
                );
            paint.setShader(shader);

            RectF rect =
                new RectF(
                    0f,
                    0f,
                    targetWidth,
                    targetHeight
                );

            canvas.drawRoundRect(
                rect,
                cornerRadius,
                cornerRadius,
                paint
            );

            if (
                scaled != source
                && !scaled.isRecycled()
            ) {
                try {
                    scaled.recycle();
                } catch (Throwable ignored) {
                }
            }

            return output;

        } catch (Throwable error) {
            Log.w(
                TAG,
                "[MULTI_POSTER_RENDER] Unable to crop artwork.",
                error
            );
            return source;
        }
    }

    private static PendingIntent buildDestinationPendingIntent(
        Context context,
        int notificationId,
        int slot,
        String deepLink,
        String type,
        String style,
        String imageMode,
        String artworkType,
        String mediaType,
        int tmdbId,
        String campaignId
    ) {
        String resolvedMediaType = normalizeMediaType(mediaType);
        int resolvedTmdbId = Math.max(0, tmdbId);
        Uri linkUri = null;

        if (!clean(deepLink).isEmpty()) {
            try {
                linkUri = Uri.parse(deepLink.trim());

                if (
                    "streamix".equalsIgnoreCase(linkUri.getScheme())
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
                context,
                MainActivity.class
            );
        mainIntent.addFlags(
            Intent.FLAG_ACTIVITY_CLEAR_TOP
            | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        int requestCode =
            safeRequestCode(
                notificationId,
                slot
            );

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        if (resolvedTmdbId > 0) {
            Intent detailIntent =
                new Intent(
                    context,
                    DetailsActivity.class
                );
            detailIntent.putExtra("media_id", resolvedTmdbId);
            detailIntent.putExtra("tmdb_id", resolvedTmdbId);
            detailIntent.putExtra("media_type", resolvedMediaType);
            detailIntent.putExtra("notification_type", clean(type));
            detailIntent.putExtra("notification_style", clean(style));
            detailIntent.putExtra("notification_image_mode", clean(imageMode));
            detailIntent.putExtra("notification_artwork_type", clean(artworkType));
            detailIntent.putExtra("notification_campaign_id", clean(campaignId));

            if (linkUri != null) {
                detailIntent.setData(linkUri);
            }

            return PendingIntent.getActivities(
                context,
                requestCode,
                new Intent[] {
                    mainIntent,
                    detailIntent
                },
                flags
            );
        }

        mainIntent.setAction(
            StreamixFirebaseMessagingService.ACTION_NOTIFICATION_OPEN
        );
        mainIntent.putExtra("deep_link", clean(deepLink));
        mainIntent.putExtra("type", clean(type));
        mainIntent.putExtra("style", clean(style));
        mainIntent.putExtra("image_mode", clean(imageMode));
        mainIntent.putExtra("artwork_type", clean(artworkType));
        mainIntent.putExtra("campaign_id", clean(campaignId));

        return PendingIntent.getActivity(
            context,
            requestCode,
            mainIntent,
            flags
        );
    }

    private static int safeRequestCode(
        int notificationId,
        int slot
    ) {
        long value =
            ((long) notificationId * 31L)
            + slot
            + 101L;
        int code = (int) (value ^ (value >>> 32));
        if (code == Integer.MIN_VALUE) {
            return 1;
        }
        code = Math.abs(code);
        return code == 0 ? 1 : code;
    }

    private static int parsePositiveInt(String value) {
        try {
            int parsed = Integer.parseInt(clean(value));
            return Math.max(0, parsed);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static String normalizeArtworkType(String value) {
        return "backdrop".equalsIgnoreCase(clean(value))
            ? "backdrop"
            : "poster";
    }

    private static String normalizeMediaType(String value) {
        return "tv".equalsIgnoreCase(clean(value))
            ? "tv"
            : "movie";
    }

    private static String firstNonEmpty(
        String first,
        String second,
        String third
    ) {
        if (!clean(first).isEmpty()) {
            return clean(first);
        }
        if (!clean(second).isEmpty()) {
            return clean(second);
        }
        return clean(third);
    }

    private static boolean isUsableHttpUrl(String value) {
        String cleanValue = clean(value);
        if (cleanValue.isEmpty()) {
            return false;
        }

        try {
            URL url = new URL(cleanValue);
            String protocol = url.getProtocol();
            return "https".equalsIgnoreCase(protocol)
                || "http".equalsIgnoreCase(protocol);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String safeHost(String value) {
        try {
            return new URL(clean(value)).getHost();
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private static String safeLog(String value) {
        String cleanValue = clean(value);
        if (cleanValue.length() > 40) {
            return cleanValue.substring(0, 40);
        }
        return cleanValue;
    }

    private static String value(
        PersistableBundle bundle,
        String key,
        String fallback
    ) {
        if (bundle == null) {
            return fallback;
        }

        String value = bundle.getString(key);
        return value != null ? value : fallback;
    }

    private static String clean(String value) {
        return value != null ? value.trim() : "";
    }

    private static final class MediaItem {
        int tmdbId;
        String mediaType = "movie";
        String title = "";
        String deepLink = "";
        String artworkUrl = "";
        final ArrayList<String> artworkCandidates = new ArrayList<String>();
        Bitmap bitmap;
    }
}
