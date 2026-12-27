package org.mayweb.streamix.youtube;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * One downloadable resolution of a YouTube video: a direct, progressive
 * (video + audio in one file) URL returned by the built-in YouTube add-on.
 * Pure Java, no Android classes.
 */
public final class YouTubeDownloadOption {

    public final int height;
    public final String url;
    public final String container;   // "mp4" or "webm"
    public final String mimeType;
    public final boolean riskyCodec; // VP9/AV1/WebM: some TV boxes show no picture
    public final Map<String, String> headers;

    /** Filled in by YouTubeDownloads.probeSize(); -1 = unknown. */
    public long sizeBytes = -1L;

    public YouTubeDownloadOption(
            int height,
            String url,
            String container,
            boolean riskyCodec,
            Map<String, String> headers) {

        this.height = Math.max(0, height);
        this.url = url == null ? "" : url.trim();

        String c = container == null ? "" : container.trim().toLowerCase(Locale.US);
        this.container = c.isEmpty() ? "mp4" : c;
        this.mimeType = "webm".equals(this.container) ? "video/webm" : "video/mp4";
        this.riskyCodec = riskyCodec;

        this.headers = headers == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<String, String>(headers));
    }

    /** "720p", or "Standard" when the add-on gave no height. */
    public String qualityLabel() {
        return height > 0 ? height + "p" : "Standard";
    }

    /** Stable identity used to decide whether a .part file may be resumed. */
    public String stableKey(String videoId) {
        return "yt:" + (videoId == null ? "" : videoId) + ":" + height + ":" + container;
    }
}
