package org.mayweb.streamix.source;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.util.DisplayMetrics;

import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.StreamixNetworkQuality;
import org.mayweb.streamix.settings.StreamixSettings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class SourceRanker {

    private SourceRanker() {
    }

    public static List<StreamSource> rank(
            Context context,
            List<StreamSource> sources) {

        List<StreamSource> result =
                new ArrayList<StreamSource>();

        if (sources != null) {
            result.addAll(sources);
        }

        final Context appContext =
                context != null
                        ? context.getApplicationContext()
                        : null;

        Collections.sort(
                result,
                new Comparator<StreamSource>() {

                    @Override
                    public int compare(
                            StreamSource left,
                            StreamSource right) {

                        // Your own server always comes first, then normal scoring.
                        boolean leftOwn =
                                "streamix.private".equals(left.getAddonId());
                        boolean rightOwn =
                                "streamix.private".equals(right.getAddonId());

                        if (leftOwn != rightOwn) {
                            return leftOwn ? -1 : 1;
                        }

                        // Then whatever the viewer picked last time.
                        int remembered =
                                org.mayweb.streamix.PlaybackChoiceMemory.matchScore(appContext, right)
                                - org.mayweb.streamix.PlaybackChoiceMemory.matchScore(appContext, left);
                        if (remembered != 0) {
                            return remembered;
                        }

                        int leftScore =
                                score(appContext, left);

                        int rightScore =
                                score(appContext, right);

                        if (leftScore != rightScore) {
                            return rightScore - leftScore;
                        }

                        return right.getPeers()
                                - left.getPeers();
                    }
                });

        return result;
    }

    public static StreamSource best(
            Context context,
            List<StreamSource> sources) {

        List<StreamSource> ranked =
                rank(context, sources);

        if (ranked.isEmpty()) {
            return null;
        }

        return ranked.get(0);
    }

    public static int score(
            Context context,
            StreamSource source) {

        if (source == null) {
            return Integer.MIN_VALUE / 4;
        }

        int score =
                SourceCompatibility.score(
                        context,
                        source);

        boolean television =
                isTelevision(context);

        boolean fourKDisplay =
                isLikely4KDisplay(context);

        if (source.isDirect()) {
            score += 10;
        }

        String resolution =
                source.getResolution();

        if ("4K".equalsIgnoreCase(resolution)) {

            if (television && fourKDisplay) {
                score += 48;
            } else {
                score += 18;
            }

        } else if ("1440p".equalsIgnoreCase(resolution)) {

            score += television ? 35 : 38;

        } else if ("1080p".equalsIgnoreCase(resolution)) {

            score += television ? 43 : 50;

        } else if ("720p".equalsIgnoreCase(resolution)) {

            score += 31;

        } else if ("576p".equalsIgnoreCase(resolution)) {

            score += 20;

        } else if ("480p".equalsIgnoreCase(resolution)) {

            score += 14;
        }

        int peers =
                source.getPeers();

        if (peers > 0) {

            double peerScore =
                    Math.log10(peers + 1.0)
                            * 13.0;

            score +=
                    (int) Math.min(
                            40.0,
                            peerScore);

            if (peers <= 2) {
                score -= 18;
            } else if (peers <= 5) {
                score -= 9;
            }
        }

        long size =
                source.getSizeBytes();

        if (size > 0L) {

            long gb =
                    1024L
                            * 1024L
                            * 1024L;

            if (!television) {

                if (size > 15L * gb) {
                    score -= 40;
                } else if (size > 8L * gb) {
                    score -= 27;
                } else if (size > 5L * gb) {
                    score -= 16;
                } else if (size > 3L * gb) {
                    score -= 7;
                } else if (
                        size >= 700L * 1024L * 1024L
                                && size <= 3L * gb) {

                    score += 7;
                }

            } else {

                if (size > 30L * gb) {
                    score -= 24;
                } else if (size > 18L * gb) {
                    score -= 13;
                } else if (size > 10L * gb) {
                    score -= 5;
                }
            }
        }

        String releaseType =
                source.getReleaseType();

        if ("WEB-DL".equalsIgnoreCase(releaseType)) {
            score += 9;
        } else if ("BluRay".equalsIgnoreCase(releaseType)) {
            score += 8;
        } else if ("WEBRip".equalsIgnoreCase(releaseType)) {
            score += 6;
        } else if ("REMUX".equalsIgnoreCase(releaseType)) {
            score += television ? 5 : -6;
        } else if ("CAM".equalsIgnoreCase(releaseType)) {
            score -= 70;
        }

        if (!source.isPlayable()) {
            score -= 1000;
        }

        if (context != null) {
            String maxResolution = StreamixSettings.getMaxResolution(context);
            int sourceHeight = resolutionHeight(source.getResolution());
            int maxHeight = parseMaxHeight(maxResolution);

            if (maxHeight > 0 && sourceHeight > maxHeight) {
                score -= 260;
            }

            int minimumPeers = StreamixSettings.getMinimumPeers(context);
            if (minimumPeers > 0 && source.getPeers() > 0 && source.getPeers() < minimumPeers) {
                score -= 110 + ((minimumPeers - source.getPeers()) * 3);
            }

            int maxFileGb = StreamixSettings.getMaxFileGb(context);
            if (maxFileGb > 0 && source.getSizeBytes() > 0L) {
                long limit = maxFileGb * 1024L * 1024L * 1024L;
                if (source.getSizeBytes() > limit) {
                    score -= 150;
                }
            }

            String preference = StreamixSettings.getReleasePreference(context);
            if ("webdl".equals(preference) && "WEB-DL".equalsIgnoreCase(source.getReleaseType())) {
                score += 28;
            } else if ("bluray".equals(preference) && "BluRay".equalsIgnoreCase(source.getReleaseType())) {
                score += 28;
            } else if ("small".equals(preference) && source.getSizeBytes() > 0L) {
                long gb = 1024L * 1024L * 1024L;
                if (source.getSizeBytes() <= 2L * gb) score += 26;
                else if (source.getSizeBytes() <= 4L * gb) score += 14;
                else if (source.getSizeBytes() >= 10L * gb) score -= 18;
            } else if ("seeded".equals(preference)) {
                score += Math.min(35, source.getPeers());
            }
        }

        score += slowNetworkAdjustment(context, source);

        return score;
    }

    /**
     * "Smart sources on slow internet". On a weak connection a smaller or
     * direct source that actually plays beats a bigger one that stalls.
     * Automatic mode only acts when StreamixNetworkQuality sees a FAIR or POOR
     * network; "always" behaves as if the network were POOR; "off" disables it.
     */
    private static int slowNetworkAdjustment(
            Context context,
            StreamSource source) {

        String mode = StreamixSettings.getSmartSourcesMode(context);

        if (StreamixSettings.SMART_SOURCES_OFF.equals(mode)) {
            return 0;
        }

        int tier = StreamixSettings.SMART_SOURCES_ALWAYS.equals(mode)
                ? StreamixNetworkQuality.TIER_POOR
                : StreamixNetworkQuality.cachedTier(context);

        if (tier == StreamixNetworkQuality.TIER_GOOD) {
            return 0;
        }

        boolean poor = tier == StreamixNetworkQuality.TIER_POOR;
        int adjustment = 0;

        long gb = 1024L * 1024L * 1024L;
        long size = source.getSizeBytes();

        if (size > 0L) {
            if (size >= 15L * gb) adjustment -= poor ? 110 : 55;
            else if (size >= 8L * gb) adjustment -= poor ? 80 : 38;
            else if (size >= 4L * gb) adjustment -= poor ? 50 : 20;
            else if (size >= 2L * gb) adjustment -= poor ? 22 : 6;
            else adjustment += poor ? 30 : 12;
        }

        String resolution = source.getResolution();

        if ("4K".equalsIgnoreCase(resolution)) {
            adjustment -= poor ? 60 : 24;
        } else if ("1440p".equalsIgnoreCase(resolution)) {
            adjustment -= poor ? 30 : 10;
        }

        // Direct HTTP streams (debrid / hosted) hold up better than swarms.
        if (source.isDirect()) {
            adjustment += poor ? 22 : 10;
        }

        return adjustment;
    }

    private static int parseMaxHeight(String value) {
        if (value == null || "auto".equalsIgnoreCase(value)) return 0;
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static int resolutionHeight(String value) {
        if (value == null) return 0;
        String clean = value.trim().toLowerCase();
        if (clean.contains("4k") || clean.contains("2160")) return 2160;
        if (clean.contains("1440")) return 1440;
        if (clean.contains("1080")) return 1080;
        if (clean.contains("720")) return 720;
        if (clean.contains("576")) return 576;
        if (clean.contains("480")) return 480;
        return 0;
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

    private static boolean isLikely4KDisplay(
            Context context) {

        if (context == null) {
            return false;
        }

        try {
            DisplayMetrics metrics =
                    context.getResources()
                            .getDisplayMetrics();

            int largest =
                    Math.max(
                            metrics.widthPixels,
                            metrics.heightPixels);

            return largest >= 3000;

        } catch (Exception ignored) {
            return false;
        }
    }
}
