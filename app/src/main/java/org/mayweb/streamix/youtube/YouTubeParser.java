package org.mayweb.streamix.youtube;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java parsing / ranking helpers for the YouTube add-on.
 * Nothing here touches Android, so every method is unit-testable.
 */
public final class YouTubeParser {

    public static final String ID_PREFIX = "yt_id:";

    private static final Pattern HEIGHT_P = Pattern.compile("(?<!\\d)(\\d{3,4})\\s*[pP](?![a-zA-Z])");
    private static final Pattern HEIGHT_X = Pattern.compile("(?<!\\d)\\d{3,4}\\s*[xX]\\s*(\\d{3,4})(?!\\d)");
    private static final Pattern YT_WATCH = Pattern.compile(
            "(?:youtube\\.com/watch\\?(?:[^#\\s]*&)?v=|youtu\\.be/|youtube\\.com/embed/|stremio-yt://)([A-Za-z0-9_-]{11})");

    /** Titles that are not full videos worth showing on a movie shelf. */
    private static final Pattern NOISE = Pattern.compile(
            "(?i)(#shorts?\\b|\\bshorts?\\b|\\btrailer\\b|\\bteaser\\b|\\breaction\\b|\\breview\\b|"
                    + "\\bbehind the scenes\\b|\\bbts\\b|\\bsnippet\\b|\\bpromo\\b|\\bclip\\b|\\bhighlights?\\b|"
                    + "\\bepisode recap\\b|\\bmusic video\\b)");

    private YouTubeParser() {
    }

    // ------------------------------------------------------------------
    // IDs
    // ------------------------------------------------------------------

    public static String stripPrefix(String id) {
        if (id == null) return "";
        String value = id.trim();
        if (value.startsWith(ID_PREFIX)) value = value.substring(ID_PREFIX.length());
        return value.trim();
    }

    public static String withPrefix(String videoId) {
        String raw = stripPrefix(videoId);
        return raw.isEmpty() ? "" : ID_PREFIX + raw;
    }

    // ------------------------------------------------------------------
    // Catalog
    // ------------------------------------------------------------------

    public static List<YouTubeVideo> parseCatalog(String json) {
        List<YouTubeVideo> out = new ArrayList<YouTubeVideo>();
        if (json == null || json.trim().isEmpty()) return out;

        try {
            JSONArray metas = new JSONObject(json).optJSONArray("metas");
            if (metas == null) return out;

            Set<String> seen = new HashSet<String>();

            for (int i = 0; i < metas.length(); i++) {
                JSONObject meta = metas.optJSONObject(i);
                if (meta == null) continue;

                String id = stripPrefix(meta.optString("id", ""));
                // 11 chars = video; channel ids start with UC and are 24 chars.
                if (id.length() != 11 || !seen.add(id)) continue;

                String title = meta.optString("name", "").trim();
                if (title.isEmpty()) continue;

                String poster = meta.optString("poster", "");
                String channelName = "";
                String channelId = "";

                JSONArray links = meta.optJSONArray("links");
                if (links != null) {
                    for (int j = 0; j < links.length(); j++) {
                        JSONObject link = links.optJSONObject(j);
                        if (link == null) continue;
                        channelName = link.optString("name", "");
                        channelId = channelIdFromLink(link.optString("url", ""));
                        break;
                    }
                }

                out.add(new YouTubeVideo(id, title, channelName, channelId, poster));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    /** Link url looks like ...yt_id%3AUCxxxxxxxxxxxxxxxxxxxxxx or ...yt_id:UC... */
    static String channelIdFromLink(String url) {
        if (url == null) return "";
        int index = url.lastIndexOf("yt_id%3A");
        int skip = 8;
        if (index < 0) {
            index = url.lastIndexOf("yt_id:");
            skip = 6;
        }
        if (index < 0) return "";
        String tail = url.substring(index + skip);
        int end = 0;
        while (end < tail.length()) {
            char c = tail.charAt(end);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '-') end++;
            else break;
        }
        String id = tail.substring(0, end);
        return "null".equalsIgnoreCase(id) ? "" : id;
    }

    public static boolean isNoise(String title) {
        return title != null && NOISE.matcher(title).find();
    }

    public static String normalizeChannel(String name) {
        if (name == null) return "";
        return name.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }

    public static boolean sameChannel(String a, String b) {
        String x = normalizeChannel(a);
        String y = normalizeChannel(b);
        if (x.isEmpty() || y.isEmpty()) return false;
        return x.equals(y) || x.contains(y) || y.contains(x);
    }

    /** Round-robin merge so one query/channel cannot fill a whole shelf. */
    public static List<YouTubeVideo> interleave(List<List<YouTubeVideo>> lists, int max) {
        List<YouTubeVideo> out = new ArrayList<YouTubeVideo>();
        Set<String> seen = new HashSet<String>();
        int round = 0;
        boolean added = true;
        while (added && out.size() < max) {
            added = false;
            for (List<YouTubeVideo> list : lists) {
                if (list == null || round >= list.size()) continue;
                added = true;
                YouTubeVideo video = list.get(round);
                if (seen.add(video.videoId)) {
                    out.add(video);
                    if (out.size() >= max) break;
                }
            }
            round++;
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Streams
    // ------------------------------------------------------------------

    public static List<YouTubeStream> parseStreams(String json, String requestedVideoId) {
        List<YouTubeStream> out = new ArrayList<YouTubeStream>();
        if (json == null || json.trim().isEmpty()) return out;

        try {
            JSONArray streams = new JSONObject(json).optJSONArray("streams");
            if (streams == null) return out;

            String embedId = stripPrefix(requestedVideoId);

            for (int i = 0; i < streams.length(); i++) {
                JSONObject s = streams.optJSONObject(i);
                if (s == null) continue;

                String name = s.optString("name", "");
                String title = s.optString("title", "");
                String description = s.optString("description", "");
                String text = name + " " + title + " " + description;
                String lowerText = text.toLowerCase(Locale.US);

                // Never feed audio-only / video-only halves to the player.
                if (lowerText.contains("audio only") || lowerText.contains("video only")
                        || lowerText.contains("audio-only") || lowerText.contains("video-only")) {
                    continue;
                }

                String url = s.optString("url", "").trim();
                String ytId = s.optString("ytId", "").trim();
                String externalUrl = s.optString("externalUrl", "").trim();

                if (ytId.isEmpty()) {
                    Matcher m = YT_WATCH.matcher(url.isEmpty() ? externalUrl : url);
                    if (url.startsWith("stremio-yt://") || (url.isEmpty() && m.find(0))) {
                        m = YT_WATCH.matcher(url.isEmpty() ? externalUrl : url);
                        if (m.find()) ytId = m.group(1);
                    }
                }

                boolean direct = url.startsWith("http://") || url.startsWith("https://");
                boolean embedOnly = !direct && !ytId.isEmpty();
                if (!direct && !embedOnly) continue;

                // Another app's "Nuvio Player"-style external entries carry no media.
                if (direct && isYouTubeWatchPage(url)) {
                    direct = false;
                    if (ytId.isEmpty()) {
                        Matcher m = YT_WATCH.matcher(url);
                        if (m.find()) ytId = m.group(1);
                    }
                    url = "";
                    if (ytId.isEmpty()) continue;
                }

                String lowerUrl = url.toLowerCase(Locale.US);
                boolean hls = lowerUrl.contains(".m3u8") || lowerUrl.contains("/manifest/hls")
                        || lowerText.contains("hls");

                int height = inferHeight(text);

                boolean risky = lowerText.contains("vp9") || lowerText.contains("vp09")
                        || lowerText.contains("av01") || lowerText.contains("av1")
                        || lowerText.contains("webm")
                        || lowerUrl.contains("mime=video%2fwebm")
                        || lowerUrl.contains("mime=video/webm")
                        || lowerUrl.contains(".webm");

                Map<String, String> headers = new LinkedHashMap<String, String>();
                JSONObject hints = s.optJSONObject("behaviorHints");
                if (hints != null) {
                    JSONObject proxy = hints.optJSONObject("proxyHeaders");
                    JSONObject request = proxy != null ? proxy.optJSONObject("request") : null;
                    if (request != null) {
                        java.util.Iterator<String> keys = request.keys();
                        while (keys.hasNext()) {
                            String key = keys.next();
                            String value = request.optString(key, "");
                            if (!key.isEmpty() && !value.isEmpty()) headers.put(key, value);
                        }
                    }
                }

                String label = !title.trim().isEmpty() ? firstLine(title) : name.trim();
                if (ytId.isEmpty() && !embedId.isEmpty() && !direct) ytId = embedId;

                out.add(new YouTubeStream(url, ytId, label, height, hls, risky, headers));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static boolean isYouTubeWatchPage(String url) {
        String lower = url.toLowerCase(Locale.US);
        return lower.contains("youtube.com/watch") || lower.contains("youtu.be/");
    }

    private static String firstLine(String value) {
        String text = value.trim();
        int newline = text.indexOf('\n');
        return newline > 0 ? text.substring(0, newline).trim() : text;
    }

    public static int inferHeight(String text) {
        if (text == null) return 0;
        Matcher p = HEIGHT_P.matcher(text);
        if (p.find()) {
            try {
                return Integer.parseInt(p.group(1));
            } catch (Exception ignored) {
            }
        }
        Matcher x = HEIGHT_X.matcher(text);
        if (x.find()) {
            try {
                return Integer.parseInt(x.group(1));
            } catch (Exception ignored) {
            }
        }
        String lower = text.toLowerCase(Locale.US);
        if (lower.contains("4k") || lower.contains("uhd")) return 2160;
        if (lower.contains("2k")) return 1440;
        if (lower.contains("full hd")) return 1080;
        if (lower.contains("hd")) return 720;
        return 0;
    }

    /**
     * Order for playback attempts: direct URLs first (best fit to the
     * preferred height, then lower, then higher), embeds last.
     */
    public static List<YouTubeStream> rank(List<YouTubeStream> streams, final int preferredHeight) {
        return rank(streams, preferredHeight, false);
    }

    /**
     * @param avoidHls true on TVs and old Android: an adaptive HLS manifest can pick a VP9/AV1
     *                 rendition the device cannot show (sound, no picture), while a plain
     *                 progressive MP4 is almost always H.264.
     */
    public static List<YouTubeStream> rank(
            List<YouTubeStream> streams,
            final int preferredHeight,
            final boolean avoidHls) {
        List<YouTubeStream> direct = new ArrayList<YouTubeStream>();
        List<YouTubeStream> embeds = new ArrayList<YouTubeStream>();
        for (YouTubeStream s : streams) {
            if (s.isDirect()) direct.add(s);
            else if (s.isEmbed()) embeds.add(s);
        }

        Collections.sort(direct, new Comparator<YouTubeStream>() {
            @Override
            public int compare(YouTubeStream a, YouTubeStream b) {
                return Integer.compare(score(b, preferredHeight, avoidHls), score(a, preferredHeight, avoidHls));
            }
        });

        List<YouTubeStream> out = new ArrayList<YouTubeStream>(direct);
        if (!embeds.isEmpty()) out.add(embeds.get(0));
        return out;
    }

    private static int score(YouTubeStream s, int preferred, boolean avoidHls) {
        int h = s.height;
        int score;
        if (h <= 0) score = 500;                       // unknown height: middle of the pack
        else if (h <= preferred) score = 1000 + h;     // closest below the target wins
        else score = 1000 - (h - preferred) / 10;      // above target is worse the higher it goes
        if (s.hls) score -= avoidHls ? 400 : 5;        // progressive files seek better (and are safer on TVs)
        if (s.riskyCodec) score -= 2000;               // VP9/AV1/WebM only after every safe stream
        return score;
    }
}
