package org.mayweb.streamix.youtube;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One playable option returned by the add-on /stream endpoint.
 * Either a direct media URL (played by Media3) or a bare YouTube id
 * (played by the in-player YouTube embed).
 */
public final class YouTubeStream {

    public final String url;
    public final String ytId;
    public final String label;
    public final int height;
    public final boolean hls;
    /** VP9/AV1/WebM: many TV boxes play the sound but show no picture, so these go last. */
    public final boolean riskyCodec;
    public final Map<String, String> headers;

    public YouTubeStream(
            String url,
            String ytId,
            String label,
            int height,
            boolean hls,
            boolean riskyCodec,
            Map<String, String> headers) {

        this.url = url == null ? "" : url.trim();
        this.ytId = ytId == null ? "" : ytId.trim();
        this.label = label == null ? "" : label.trim();
        this.height = Math.max(0, height);
        this.hls = hls;
        this.riskyCodec = riskyCodec;
        this.headers = headers == null
                ? Collections.<String, String>emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<String, String>(headers));
    }

    public boolean isDirect() {
        return url.startsWith("http://") || url.startsWith("https://");
    }

    public boolean isEmbed() {
        return !isDirect() && !ytId.isEmpty();
    }

    public String displayLabel() {
        if (height > 0) return height + "p" + (hls ? " (HLS)" : "");
        if (!label.isEmpty()) return label;
        return hls ? "Auto (HLS)" : "Standard";
    }
}
