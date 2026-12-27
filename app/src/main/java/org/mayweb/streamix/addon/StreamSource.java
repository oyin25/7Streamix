package org.mayweb.streamix.addon;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class StreamSource {

    private static final Pattern SIZE_PATTERN =
            Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*(TB|TiB|GB|GiB|MB|MiB)");

    private static final Pattern PEER_PATTERN =
            Pattern.compile("👤\\s*(\\d+)");

    private static final Pattern SEED_PATTERN =
            Pattern.compile("(?i)(?:seeders?|seeds?)\\s*[:=]?\\s*(\\d+)");

    private final String addonName;
    private final String addonId;
    private final String manifestUrl;
    private final String name;
    private final String title;
    private final String directUrl;
    private final String infoHash;
    private final int fileIdx;
    private final String filename;
    private final List<String> torrentSources;
    private final String resolution;
    private final String codec;
    private final String audio;
    private final String hdr;
    private final String releaseType;
    private final long sizeBytes;
    private final int peers;
    private final String releaseGroup;
    private final String originalJson;

    private StreamSource(
            String addonName,
            String addonId,
            String manifestUrl,
            String name,
            String title,
            String directUrl,
            String infoHash,
            int fileIdx,
            String filename,
            List<String> torrentSources,
            String resolution,
            String codec,
            String audio,
            String hdr,
            String releaseType,
            long sizeBytes,
            int peers,
            String releaseGroup,
            String originalJson) {

        this.addonName = safe(addonName);
        this.addonId = safe(addonId);
        this.manifestUrl = safe(manifestUrl);
        this.name = safe(name);
        this.title = safe(title);
        this.directUrl = safe(directUrl);
        this.infoHash = safe(infoHash).toLowerCase(Locale.US);
        this.fileIdx = fileIdx;
        this.filename = safe(filename);

        this.torrentSources =
                torrentSources != null
                        ? Collections.unmodifiableList(
                                new ArrayList<String>(torrentSources))
                        : Collections.<String>emptyList();

        this.resolution = safe(resolution);
        this.codec = safe(codec);
        this.audio = safe(audio);
        this.hdr = safe(hdr);
        this.releaseType = safe(releaseType);
        this.sizeBytes = Math.max(0L, sizeBytes);
        this.peers = Math.max(0, peers);
        this.releaseGroup = safe(releaseGroup);
        this.originalJson = safe(originalJson);
    }

    public static StreamSource fromJson(
            String addonName,
            String addonId,
            String manifestUrl,
            JSONObject raw) {

        if (raw == null) {
            return null;
        }

        String name = raw.optString("name", "");
        String title = raw.optString("title", "");
        String directUrl = raw.optString("url", "").trim();
        String infoHash = raw.optString("infoHash", "").trim();

        int fileIdx =
                raw.has("fileIdx")
                        ? raw.optInt("fileIdx", -1)
                        : -1;

        JSONObject behaviorHints =
                raw.optJSONObject("behaviorHints");

        String filename = "";

        if (behaviorHints != null) {
            filename =
                    behaviorHints.optString("filename", "").trim();
        }

        List<String> torrentSources =
                new ArrayList<String>();

        JSONArray rawSources =
                raw.optJSONArray("sources");

        if (rawSources != null) {
            for (int i = 0; i < rawSources.length(); i++) {
                String value =
                        rawSources.optString(i, "").trim();

                if (!value.isEmpty()) {
                    torrentSources.add(value);
                }
            }
        }

        String combined =
                safe(name)
                        + "\n"
                        + safe(title)
                        + "\n"
                        + safe(filename);

        return new StreamSource(
                addonName,
                addonId,
                manifestUrl,
                name,
                title,
                directUrl,
                infoHash,
                fileIdx,
                filename,
                torrentSources,
                parseResolution(combined),
                parseCodec(combined),
                parseAudio(combined),
                parseHdr(combined),
                parseReleaseType(combined),
                parseSizeBytes(combined),
                parsePeers(combined),
                parseReleaseGroup(title),
                raw.toString());
    }

    public boolean isTorrent() {
        return !infoHash.isEmpty();
    }

    public boolean isDirect() {
        return !directUrl.isEmpty();
    }

    /**
     * A Stremio add-on may return both a direct HTTP URL and torrent metadata
     * (for example Torrentio configured with a debrid provider). In that case
     * the direct URL is already the resolved playback source and must win over
     * the torrent fallback.
     */
    public boolean hasPlayableDirectUrl() {
        if (directUrl == null) {
            return false;
        }

        String value = directUrl.trim().toLowerCase(Locale.US);

        return value.startsWith("http://")
                || value.startsWith("https://");
    }

    public boolean isPlayable() {
        return isTorrent() || isDirect();
    }

    public String getDisplayTitle() {
        if (!title.trim().isEmpty()) {
            return title.trim();
        }

        if (!filename.trim().isEmpty()) {
            return filename.trim();
        }

        if (!name.trim().isEmpty()) {
            return name.trim();
        }

        return "Playback source";
    }

    public String getQualityLabel() {
        return resolution.isEmpty()
                ? "AUTO"
                : resolution;
    }

    public String getSourceTypeLabel() {
        if (isDirect()) {
            return "Direct";
        }

        if (isTorrent()) {
            return "P2P";
        }

        return "Unknown";
    }

    public String getReadableSize() {
        if (sizeBytes <= 0L) {
            return "";
        }

        double gb =
                sizeBytes / (1024.0 * 1024.0 * 1024.0);

        if (gb >= 1.0) {
            return trimNumber(gb) + " GB";
        }

        double mb =
                sizeBytes / (1024.0 * 1024.0);

        return trimNumber(mb) + " MB";
    }

    public String getStableKey() {
        if (isTorrent()) {
            return "torrent:"
                    + infoHash
                    + ":"
                    + fileIdx;
        }

        if (isDirect()) {
            return "url:" + directUrl.trim();
        }

        return "raw:" + originalJson.hashCode();
    }

    public JSONObject getOriginalJson() {
        try {
            return new JSONObject(originalJson);
        } catch (Exception ignored) {
            return new JSONObject();
        }
    }

    public JSONObject toTransportJson() {
        JSONObject out = new JSONObject();

        try {
            out.put("addonName", addonName);
            out.put("addonId", addonId);
            out.put("manifestUrl", manifestUrl);
            out.put("stream", getOriginalJson());
        } catch (Exception ignored) {
        }

        return out;
    }

    public static StreamSource fromTransportJson(
            JSONObject transport) {

        if (transport == null) {
            return null;
        }

        JSONObject stream =
                transport.optJSONObject("stream");

        if (stream == null) {
            return null;
        }

        return fromJson(
                transport.optString("addonName", ""),
                transport.optString("addonId", ""),
                transport.optString("manifestUrl", ""),
                stream);
    }

    public String getAddonName() {
        return addonName;
    }

    public String getAddonId() {
        return addonId;
    }

    public String getManifestUrl() {
        return manifestUrl;
    }

    public String getName() {
        return name;
    }

    public String getTitle() {
        return title;
    }

    public String getDirectUrl() {
        return directUrl;
    }

    public String getInfoHash() {
        return infoHash;
    }

    public int getFileIdx() {
        return fileIdx;
    }

    public String getFilename() {
        return filename;
    }

    public List<String> getTorrentSources() {
        return torrentSources;
    }

    public String getResolution() {
        return resolution;
    }

    public String getCodec() {
        return codec;
    }

    public String getAudio() {
        return audio;
    }

    public String getHdr() {
        return hdr;
    }

    public String getReleaseType() {
        return releaseType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public int getPeers() {
        return peers;
    }

    public String getReleaseGroup() {
        return releaseGroup;
    }

    private static String parseResolution(
            String input) {

        String value = upper(input);

        if (containsAny(value, "2160P", "4K", "UHD")) {
            return "4K";
        }

        if (value.contains("1440P")) {
            return "1440p";
        }

        if (value.contains("1080P")) {
            return "1080p";
        }

        if (value.contains("720P")) {
            return "720p";
        }

        if (containsAny(value, "576P", "576I")) {
            return "576p";
        }

        if (containsAny(value, "480P", "480I")) {
            return "480p";
        }

        return "";
    }

    private static String parseCodec(
            String input) {

        String value = upper(input);

        if (containsAny(value, "AV1", "AV01")) {
            return "AV1";
        }

        if (containsAny(value, "H.265", "H265", "X265", "HEVC")) {
            if (containsAny(value, "10BIT", "10-BIT", "10 BIT")) {
                return "HEVC 10-bit";
            }

            return "HEVC";
        }

        if (containsAny(value, "H.264", "H264", "X264", "AVC")) {
            return "H.264";
        }

        if (containsAny(value, "VP9", "VP09")) {
            return "VP9";
        }

        return "";
    }

    private static String parseAudio(
            String input) {

        String value = upper(input);

        if (containsAny(value, "TRUEHD", "TRUE-HD")) {
            return "TrueHD";
        }

        if (containsAny(value, "DTS-HD", "DTSHD")) {
            return "DTS-HD";
        }

        if (value.contains("DTS")) {
            return "DTS";
        }

        if (containsAny(
                value,
                "EAC3",
                "E-AC3",
                "DD+",
                "DDP",
                "DOLBY DIGITAL PLUS")) {

            return "E-AC3";
        }

        if (containsAny(
                value,
                "AC3",
                "AC-3",
                "DOLBY DIGITAL")) {

            return "AC3";
        }

        if (value.contains("AAC")) {
            return "AAC";
        }

        if (value.contains("OPUS")) {
            return "Opus";
        }

        return "";
    }

    private static String parseHdr(
            String input) {

        String value = upper(input);

        boolean dolbyVision =
                containsAny(
                        value,
                        "DOLBY VISION",
                        "DOLBYVISION",
                        " DV ",
                        " DV|",
                        "|DV ",
                        "[DV]");

        boolean hdr =
                containsAny(
                        value,
                        "HDR10+",
                        "HDR10",
                        " HDR ",
                        " HDR|",
                        "|HDR ",
                        "[HDR]");

        if (dolbyVision && hdr) {
            return "DV + HDR";
        }

        if (dolbyVision) {
            return "Dolby Vision";
        }

        if (value.contains("HDR10+")) {
            return "HDR10+";
        }

        if (hdr) {
            return "HDR";
        }

        return "";
    }

    private static String parseReleaseType(
            String input) {

        String value = upper(input);

        if (containsAny(
                value,
                "BLURAY REMUX",
                "BLU-RAY REMUX",
                "BDREMUX",
                "REMUX")) {

            return "REMUX";
        }

        if (containsAny(value, "WEB-DL", "WEBDL", "WEB.DL")) {
            return "WEB-DL";
        }

        if (containsAny(value, "WEBRIP", "WEB-RIP", "WEB.RIP")) {
            return "WEBRip";
        }

        if (containsAny(
                value,
                "BLURAY",
                "BLU-RAY",
                "BDRIP",
                "BRRIP")) {

            return "BluRay";
        }

        if (value.contains("HDTV")) {
            return "HDTV";
        }

        if (containsAny(value, "DVDRIP", "DVD-RIP")) {
            return "DVDRip";
        }

        if (containsAny(
                value,
                "HDCAM",
                "CAMRIP",
                "TELESYNC",
                " CAM ")) {

            return "CAM";
        }

        return "";
    }

    private static long parseSizeBytes(
            String input) {

        if (input == null) {
            return 0L;
        }

        Matcher matcher =
                SIZE_PATTERN.matcher(input);

        if (!matcher.find()) {
            return 0L;
        }

        try {
            double number =
                    Double.parseDouble(matcher.group(1));

            String unit =
                    matcher.group(2)
                            .toUpperCase(Locale.US);

            double multiplier;

            if (unit.startsWith("TB") || unit.startsWith("TIB")) {
                multiplier =
                        1024.0
                                * 1024.0
                                * 1024.0
                                * 1024.0;
            } else if (
                    unit.startsWith("GB")
                            || unit.startsWith("GIB")) {

                multiplier =
                        1024.0
                                * 1024.0
                                * 1024.0;
            } else {
                multiplier =
                        1024.0
                                * 1024.0;
            }

            double result =
                    number * multiplier;

            if (result <= 0 || result > Long.MAX_VALUE) {
                return 0L;
            }

            return (long) result;

        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static int parsePeers(
            String input) {

        if (input == null) {
            return 0;
        }

        Matcher peerMatcher =
                PEER_PATTERN.matcher(input);

        if (peerMatcher.find()) {
            try {
                return Integer.parseInt(
                        peerMatcher.group(1));
            } catch (Exception ignored) {
            }
        }

        Matcher seedMatcher =
                SEED_PATTERN.matcher(input);

        if (seedMatcher.find()) {
            try {
                return Integer.parseInt(
                        seedMatcher.group(1));
            } catch (Exception ignored) {
            }
        }

        return 0;
    }

    private static String parseReleaseGroup(
            String input) {

        if (input == null) {
            return "";
        }

        int gear =
                input.indexOf('⚙');

        if (gear < 0 || gear + 1 >= input.length()) {
            return "";
        }

        String after =
                input.substring(gear + 1).trim();

        int newline =
                after.indexOf('\n');

        if (newline >= 0) {
            after =
                    after.substring(0, newline).trim();
        }

        return after;
    }

    private static String safe(
            String value) {

        return value != null
                ? value
                : "";
    }

    private static String upper(
            String value) {

        return safe(value)
                .toUpperCase(Locale.US);
    }

    private static boolean containsAny(
            String input,
            String... values) {

        if (input == null || values == null) {
            return false;
        }

        for (String value : values) {
            if (value != null && input.contains(value)) {
                return true;
            }
        }

        return false;
    }

    private static String trimNumber(
            double value) {

        if (Math.abs(value - Math.round(value)) < 0.05) {
            return String.valueOf(Math.round(value));
        }

        return String.format(
                        Locale.US,
                        "%.2f",
                        value)
                .replaceAll("0+$", "")
                .replaceAll("\\.$", "");
    }
}
