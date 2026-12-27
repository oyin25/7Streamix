package org.mayweb.streamix.source;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;

import org.mayweb.streamix.addon.StreamSource;

public final class SourceCompatibility {

    private SourceCompatibility() {
    }

    public static int score(
            Context context,
            StreamSource source) {

        if (source == null) {
            return -1000;
        }

        int score = 100;
        boolean television = isTelevision(context);

        String codec = source.getCodec();
        String audio = source.getAudio();
        String hdr = source.getHdr();

        if ("H.264".equalsIgnoreCase(codec)) {
            score += 24;

        } else if (codec.startsWith("HEVC")) {

            if (hasDecoder("video/hevc")) {
                score += 14;
            } else {
                score -= 45;
            }

            if (codec.contains("10-bit")) {
                score -= television ? 2 : 7;
            }

        } else if ("AV1".equalsIgnoreCase(codec)) {

            if (hasDecoder("video/av01")) {
                score += 10;
            } else {
                score -= 55;
            }

        } else if ("VP9".equalsIgnoreCase(codec)) {

            if (hasDecoder("video/x-vnd.on2.vp9")) {
                score += 7;
            } else {
                score -= 25;
            }
        }

        if (hdr.contains("Dolby Vision")
                || hdr.startsWith("DV")) {

            if (hasDecoder("video/dolby-vision")) {
                score += 3;
            } else {
                score -= television ? 15 : 28;
            }
        }

        if ("AAC".equalsIgnoreCase(audio)
                || "Opus".equalsIgnoreCase(audio)) {

            score += 10;

        } else if ("E-AC3".equalsIgnoreCase(audio)) {

            if (hasDecoder("audio/eac3")) {
                score += 6;
            } else {
                score -= 9;
            }

        } else if ("AC3".equalsIgnoreCase(audio)) {

            if (hasDecoder("audio/ac3")) {
                score += 5;
            } else {
                score -= 8;
            }

        } else if ("TrueHD".equalsIgnoreCase(audio)) {

            score -= television ? 4 : 18;

        } else if (audio.startsWith("DTS")) {

            score -= television ? 5 : 17;
        }

        return score;
    }

    public static String label(
            Context context,
            StreamSource source) {

        int value = score(context, source);

        if (value >= 125) {
            return "Excellent compatibility";
        }

        if (value >= 105) {
            return "Good compatibility";
        }

        if (value >= 80) {
            return "May depend on device support";
        }

        return "Lower compatibility";
    }

    private static boolean isTelevision(
            Context context) {

        if (context == null) {
            return false;
        }

        try {
            UiModeManager manager =
                    (UiModeManager)
                            context.getSystemService(
                                    Context.UI_MODE_SERVICE);

            return manager != null
                    && manager.getCurrentModeType()
                    == Configuration.UI_MODE_TYPE_TELEVISION;

        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean hasDecoder(
            String mimeType) {

        if (mimeType == null
                || mimeType.trim().isEmpty()) {

            return false;
        }

        if (Build.VERSION.SDK_INT < 21) {
            return false;
        }

        try {
            MediaCodecList codecList =
                    new MediaCodecList(
                            MediaCodecList.ALL_CODECS);

            MediaCodecInfo[] infos =
                    codecList.getCodecInfos();

            for (MediaCodecInfo info : infos) {

                if (info == null || info.isEncoder()) {
                    continue;
                }

                String[] supported =
                        info.getSupportedTypes();

                for (String type : supported) {

                    if (mimeType.equalsIgnoreCase(type)) {
                        return true;
                    }
                }
            }

        } catch (Exception ignored) {
        }

        return false;
    }
}
