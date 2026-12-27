package org.mayweb.streamix.youtube;

import java.util.Locale;

/** Small, allocation-light policies for choosing and checking existing TV streams. */
public final class YouTubeTvPlaybackPolicy {
    private YouTubeTvPlaybackPolicy() {}

    public static int score(int height, int preferredHeight, boolean hls,
                            boolean riskyCodec, String description) {
        int target = preferredHeight > 0 ? Math.min(720, Math.max(360, preferredHeight)) : 720;
        String text = description == null ? "" : description.toLowerCase(Locale.US);
        boolean avc = text.contains("avc1") || text.contains("h.264")
                || text.contains("h264") || text.contains("avc3");
        int score;
        if (height <= 0) score = 500;
        else if (height <= target) score = 1000 + Math.min(height, target);
        else score = 350 - Math.min(300, (height - target) / 4);
        if (avc) score += 120;
        if (hls) score -= 80;
        if (riskyCodec) score -= 2000;
        return score;
    }

    /** Count only time spent playing. A missing format can be retried sooner. */
    public static boolean shouldRetry(long playingMillis, boolean hasVideoFormat,
                                      boolean renderedFirstFrame) {
        if (renderedFirstFrame) return false;
        return playingMillis >= (hasVideoFormat ? 10000L : 4000L);
    }
}
