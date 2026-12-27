package org.mayweb.streamix.youtube;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;
import org.mayweb.streamix.StreamixDownloadScheduler;
import org.mayweb.streamix.StreamixDownloadSpec;
import org.mayweb.streamix.StreamixDownloadStore;
import org.mayweb.streamix.StreamixSession;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Everything the YouTube details page and the download engine need to
 * download a YouTube video in a chosen resolution.
 *
 * Only DIRECT, progressive (audio + video in one file) streams can be saved:
 * HLS manifests and the in-player embed cannot be written to a single file.
 */
public final class YouTubeDownloads {

    /** Flip to true if YouTube downloads should be a Premium-only feature. */
    public static final boolean REQUIRE_PREMIUM = false;

    public static final String MEDIA_TYPE = "youtube";

    /** Shown (and matched by the details page) when nothing can be saved to a file. */
    public static final String MSG_NO_STREAMS =
            "No downloadable version of this video is available. It can still be streamed.";

    private static final int PROBE_CONNECT_MS = 6000;
    private static final int PROBE_READ_MS = 8000;

    private static final ExecutorService IO = Executors.newFixedThreadPool(4);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private YouTubeDownloads() {
    }

    /**
     * The add-on answered, but offers nothing that can be saved to a file.
     * Unlike a network error this will not fix itself, so the engine fails the
     * download instead of retrying forever.
     */
    public static final class NoStreamException extends IOException {
        public NoStreamException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------
    // Options for the quality picker
    // ------------------------------------------------------------------

    public interface OptionsCallback {
        void onOptions(List<YouTubeDownloadOption> options);

        void onError(String message);
    }

    /** Loads the add-on streams, keeps the downloadable ones, probes each file size. */
    public static void loadOptions(
            final Context context,
            final String videoId,
            final OptionsCallback callback) {

        final Context app = context.getApplicationContext();

        IO.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<YouTubeStream> streams = YouTubeAddonClient.streams(app, videoId);
                    final List<YouTubeDownloadOption> options = buildOptions(streams);

                    if (options.isEmpty()) {
                        postError(callback, MSG_NO_STREAMS);
                        return;
                    }

                    probeAllSizes(options);

                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onOptions(options);
                        }
                    });

                } catch (Exception e) {
                    postError(callback,
                            "Could not load the available resolutions. "
                                    + "Check your connection and try again.");
                }
            }
        });
    }

    private static void postError(final OptionsCallback callback, final String message) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(message);
            }
        });
    }

    /**
     * One option per height, highest first. Direct URLs only. When one height
     * exists in both a safe (H.264/MP4) and a risky (VP9/WebM) encode the safe
     * one wins, so the saved file plays on every TV box.
     */
    public static List<YouTubeDownloadOption> buildOptions(List<YouTubeStream> streams) {
        Map<Integer, YouTubeDownloadOption> byHeight =
                new LinkedHashMap<Integer, YouTubeDownloadOption>();

        if (streams != null) {
            for (YouTubeStream s : streams) {
                if (s == null || !s.isDirect() || s.hls) continue;

                String lower = s.url.toLowerCase(Locale.US);
                if (lower.contains(".m3u8") || lower.contains(".mpd")
                        || lower.contains("/manifest/")) {
                    continue;
                }

                boolean webm = lower.contains("mime=video%2fwebm")
                        || lower.contains("mime=video/webm")
                        || lower.contains(".webm");

                YouTubeDownloadOption candidate = new YouTubeDownloadOption(
                        s.height,
                        s.url,
                        webm ? "webm" : "mp4",
                        s.riskyCodec || webm,
                        s.headers);

                YouTubeDownloadOption current = byHeight.get(candidate.height);
                if (current == null || (current.riskyCodec && !candidate.riskyCodec)) {
                    byHeight.put(candidate.height, candidate);
                }
            }
        }

        List<YouTubeDownloadOption> out = new ArrayList<YouTubeDownloadOption>(byHeight.values());
        Collections.sort(out, new Comparator<YouTubeDownloadOption>() {
            @Override
            public int compare(YouTubeDownloadOption a, YouTubeDownloadOption b) {
                return Integer.compare(b.height, a.height);
            }
        });
        return out;
    }

    // ------------------------------------------------------------------
    // Size probing (so the picker can show "720p · 148 MB")
    // ------------------------------------------------------------------

    private static void probeAllSizes(final List<YouTubeDownloadOption> options) {
        final CountDownLatch latch = new CountDownLatch(options.size());

        for (final YouTubeDownloadOption option : options) {
            IO.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        option.sizeBytes = probeSize(option.url, option.headers);
                    } catch (Throwable ignored) {
                    } finally {
                        latch.countDown();
                    }
                }
            });
        }

        try {
            latch.await(12, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    /** Asks for byte 0 only and reads the total from Content-Range / Content-Length. */
    public static long probeSize(String url, Map<String, String> headers) {
        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(PROBE_CONNECT_MS);
            connection.setReadTimeout(PROBE_READ_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "*/*");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("User-Agent", "Streamix-Android-Download");
            connection.setRequestProperty("Range", "bytes=0-0");
            applyHeaders(connection, headers);

            int code = connection.getResponseCode();

            if (code == HttpURLConnection.HTTP_PARTIAL) {
                String range = connection.getHeaderField("Content-Range");
                int slash = range == null ? -1 : range.lastIndexOf('/');
                if (slash >= 0) {
                    try {
                        long total = Long.parseLong(range.substring(slash + 1).trim());
                        if (total > 0L) return total;
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (code == HttpURLConnection.HTTP_OK) {
                long length = connection.getContentLength();
                if (length > 0L) return length;
            }
        } catch (Exception ignored) {
        } finally {
            if (connection != null) connection.disconnect();
        }

        return -1L;
    }

    public static void applyHeaders(HttpURLConnection connection, Map<String, String> headers) {
        if (connection == null || headers == null) return;
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() == null || e.getKey().isEmpty() || e.getValue() == null) continue;
            connection.setRequestProperty(e.getKey(), e.getValue());
        }
    }

    // ------------------------------------------------------------------
    // Starting a download
    // ------------------------------------------------------------------

    public static final int START_OK = 0;
    public static final int START_ALREADY_DOWNLOADED = 1;
    public static final int START_ALREADY_ACTIVE = 2;
    public static final int START_FAILED = 3;

    public static int start(
            Context context,
            String videoId,
            String title,
            String channel,
            String posterUrl,
            YouTubeDownloadOption option) {

        if (context == null || option == null || videoId == null || videoId.trim().isEmpty()) {
            return START_FAILED;
        }

        Context app = context.getApplicationContext();
        String cleanId = YouTubeParser.stripPrefix(videoId);

        String reuseId = "";

        for (StreamixDownloadSpec existing : StreamixDownloadStore.getAllForCurrentProfile(app)) {
            if (!isYouTubeSpec(existing)
                    || !cleanId.equals(existing.videoId)
                    || !option.qualityLabel().equalsIgnoreCase(existing.quality)) {
                continue;
            }

            String status = existing.status == null ? "" : existing.status.trim().toLowerCase(Locale.US);

            if ("completed".equals(status)) {
                if (StreamixDownloadStore.hasUsableLocalFile(existing)) {
                    return START_ALREADY_DOWNLOADED;
                }
                reuseId = existing.downloadId;
            } else if ("failed".equals(status) || "deleted".equals(status)
                    || "cancelled".equals(status) || "canceled".equals(status)
                    || "error".equals(status)) {
                reuseId = existing.downloadId;
            } else {
                return START_ALREADY_ACTIVE;
            }
        }

        StreamixDownloadSpec spec = new StreamixDownloadSpec();

        spec.downloadId = reuseId.isEmpty() ? "yt-" + UUID.randomUUID() : reuseId;
        spec.userId = StreamixSession.getUserId(app);
        spec.profileId = StreamixSession.getSelectedProfileId(app);
        spec.deviceId = StreamixSession.getOrCreateDeviceId(app);
        spec.deviceName = StreamixSession.getDeviceName();

        spec.sourceStrategy = StreamixDownloadSpec.SOURCE_STRATEGY_YOUTUBE;
        spec.videoId = cleanId;
        spec.sourceMediaType = MEDIA_TYPE;
        spec.mediaType = MEDIA_TYPE;
        spec.tmdbId = 0;

        spec.title = title == null ? "" : title.trim();
        spec.showTitle = channel == null ? "" : channel.trim();
        spec.posterUrl = posterUrl == null ? "" : posterUrl.trim();
        spec.backdropUrl = spec.posterUrl;

        spec.quality = option.qualityLabel();
        spec.fileSize = option.sizeBytes;
        spec.mimeType = option.mimeType;
        spec.container = option.container;

        spec.sourceTransportJson = transportJson(cleanId, option);
        spec.sourceStableKey = option.stableKey(cleanId);

        spec.downloadUrl = "";
        spec.expiresAt = "";
        spec.fileName = buildFileName(spec);
        spec.status = "prepared";
        spec.lastError = "";
        spec.downloadedBytes = 0L;

        StreamixDownloadStore.save(app, spec);

        return StreamixDownloadScheduler.enqueue(app, spec) ? START_OK : START_FAILED;
    }

    public static boolean isYouTubeSpec(StreamixDownloadSpec spec) {
        return spec != null
                && StreamixDownloadSpec.SOURCE_STRATEGY_YOUTUBE.equalsIgnoreCase(
                spec.sourceStrategy == null ? "" : spec.sourceStrategy.trim());
    }

    private static String buildFileName(StreamixDownloadSpec spec) {
        String base = spec.title.isEmpty() ? "YouTube video" : spec.title;

        String cleaned = base.replaceAll("[\\\\/:*?\"<>|]", "_")
                .replaceAll("\\s+", " ")
                .trim();

        if (cleaned.length() > 100) cleaned = cleaned.substring(0, 100).trim();
        if (cleaned.isEmpty()) cleaned = "YouTube video";

        return cleaned + " - " + spec.quality + "." + spec.container;
    }

    // ------------------------------------------------------------------
    // Re-resolving a fresh URL (called by the download engine, background thread)
    // ------------------------------------------------------------------

    /**
     * YouTube media URLs expire after a few hours, so the engine asks for a new
     * one whenever it starts, resumes, or gets a 401/403/404/410. The same
     * height is returned when it still exists, else the closest lower one,
     * else the closest higher one.
     */
    public static YouTubeDownloadOption resolveForSpec(Context context, StreamixDownloadSpec spec)
            throws IOException {

        String videoId = YouTubeParser.stripPrefix(spec.videoId);
        if (videoId.isEmpty()) throw new IOException("YouTube video id is missing.");

        int wanted = wantedHeight(spec);

        List<YouTubeDownloadOption> options =
                buildOptions(YouTubeAddonClient.streams(context, videoId));

        if (options.isEmpty()) {
            throw new NoStreamException(MSG_NO_STREAMS);
        }

        YouTubeDownloadOption best = null;

        for (YouTubeDownloadOption o : options) {           // sorted high -> low
            if (o.height == wanted) {
                best = o;
                break;
            }
        }

        if (best == null) {
            for (YouTubeDownloadOption o : options) {       // closest lower
                if (o.height < wanted) {
                    best = o;
                    break;
                }
            }
        }

        if (best == null) best = options.get(options.size() - 1); // closest higher

        best.sizeBytes = probeSize(best.url, best.headers);
        return best;
    }

    public static int wantedHeight(StreamixDownloadSpec spec) {
        try {
            JSONObject json = new JSONObject(spec.sourceTransportJson);
            return json.optInt("height", 0);
        } catch (Exception ignored) {
            return 0;
        }
    }

    public static String transportJson(String videoId, YouTubeDownloadOption option) {
        try {
            JSONObject json = new JSONObject();
            json.put("type", "youtube");
            json.put("video_id", videoId);
            json.put("height", option.height);
            json.put("container", option.container);

            JSONObject headers = new JSONObject();
            for (Map.Entry<String, String> e : option.headers.entrySet()) {
                headers.put(e.getKey(), e.getValue());
            }
            json.put("headers", headers);

            return json.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Request headers the add-on asked for (proxyHeaders), stored with the spec. */
    public static Map<String, String> headersFromSpec(StreamixDownloadSpec spec) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        try {
            JSONObject headers = new JSONObject(spec.sourceTransportJson).optJSONObject("headers");
            if (headers == null) return out;

            Iterator<String> keys = headers.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                String value = headers.optString(key, "");
                if (!key.isEmpty() && !value.isEmpty()) out.put(key, value);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Display helper
    // ------------------------------------------------------------------

    public static String formatSize(long bytes) {
        if (bytes <= 0L) return "";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024.0) return String.format(Locale.US, "%.1f GB", mb / 1024.0);
        return String.format(Locale.US, "%.0f MB", mb);
    }
}
