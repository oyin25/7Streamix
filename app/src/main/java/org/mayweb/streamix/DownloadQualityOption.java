package org.mayweb.streamix;

import org.json.JSONObject;
import org.mayweb.streamix.addon.StreamSource;

import java.util.Locale;

/**
 * One visible download choice.
 *
 * Legacy server-generated options are still supported by the JSONObject
 * constructor, but new downloads are built from a locally discovered
 * StreamSource. For local options, the exact source recipe/stable key stays on
 * the Android device and is never sent to the Streamix backend.
 */
public class DownloadQualityOption {

    public final String optionId;
    public final String quality;
    public final String label;

    public final int width;
    public final int height;

    public final String container;
    public final String mimeType;
    public final String codec;
    public final String releaseType;

    public final long sizeBytes;
    public final String sizeText;
    public final boolean sizeKnown;

    /*
     * Kept under the old field name so DownloadQualityAdapter remains
     * backwards compatible. In local-add-on mode "possible" means the source
     * can be resolved into a downloadable HTTP file by Streamix's local engine,
     * including torrent/debrid/TorrServer sources.
     */
    public final boolean directDownloadPossible;

    public final boolean localAddonOption;
    public final String sourceStableKey;
    public final String sourceTransportJson;
    public final String addonName;
    public final String sourceTitle;
    public final String sourceType;
    public final String audio;
    public final int peers;

    /**
     * Legacy backend option.
     */
    public DownloadQualityOption(JSONObject object) {
        if (object == null) object = new JSONObject();

        optionId = object.optString("option_id", "");
        quality = object.optString("quality", "");

        label = object.optString(
                "label",
                quality == null || quality.trim().isEmpty()
                        ? "Video"
                        : normalizeQualityLabel(quality)
        );

        width = object.optInt("width", 0);
        height = object.optInt("height", 0);
        container = object.optString("container", "");
        mimeType = object.optString("mime_type", "");
        codec = object.optString("codec", "");
        releaseType = object.optString("release_type", "");

        sizeKnown = object.optBoolean("size_known", false);

        if (object.isNull("size_bytes")) {
            sizeBytes = -1L;
        } else {
            sizeBytes = object.optLong("size_bytes", -1L);
        }

        sizeText = object.optString(
                "size_text",
                sizeKnown && sizeBytes >= 0
                        ? formatBytes(sizeBytes)
                        : "Size unknown"
        );

        directDownloadPossible =
                object.optBoolean(
                        "direct_download_possible",
                        false
                );

        localAddonOption = false;
        sourceStableKey = "";
        sourceTransportJson = "";
        addonName = "";
        sourceTitle = "";
        sourceType = "";
        audio = "";
        peers = 0;
    }

    /**
     * New local-add-on option.
     */
    public DownloadQualityOption(StreamSource source) {

        String qualityValue =
                source != null
                        ? safe(source.getQualityLabel())
                        : "";

        if (qualityValue.isEmpty()) {
            qualityValue = "AUTO";
        }

        quality = normalizeQualityLabel(qualityValue);
        label = quality;

        width = 0;
        height = getQualityHeightInternal(quality);

        String fileName =
                source != null
                        ? safe(source.getFilename())
                        : "";

        container =
                extensionFromFileName(
                        fileName
                );

        mimeType =
                mimeForContainer(
                        container
                );

        codec =
                source != null
                        ? safe(source.getCodec())
                        : "";

        releaseType =
                source != null
                        ? safe(source.getReleaseType())
                        : "";

        long sourceSize =
                source != null
                        ? source.getSizeBytes()
                        : -1L;

        sizeBytes =
                sourceSize > 0L
                        ? sourceSize
                        : -1L;

        sizeKnown =
                sizeBytes > 0L;

        String readable =
                source != null
                        ? safe(source.getReadableSize())
                        : "";

        sizeText =
                !readable.isEmpty()
                        ? readable
                        : sizeKnown
                        ? formatBytes(sizeBytes)
                        : "Size unknown";

        directDownloadPossible =
                StreamixDownloadSourceResolver.isDownloadableSource(
                        source
                );

        localAddonOption = true;

        sourceStableKey =
                source != null
                        ? safe(source.getStableKey())
                        : "";

        String transport = "";

        if (source != null) {
            try {
                transport =
                        source.toTransportJson()
                                .toString();
            } catch (Exception ignored) {
                transport = "";
            }
        }

        sourceTransportJson = transport;

        optionId =
                sourceStableKey;

        addonName =
                source != null
                        ? safe(source.getAddonName())
                        : "";

        sourceTitle =
                source != null
                        ? safe(source.getDisplayTitle())
                        : "";

        sourceType =
                source != null
                        ? safe(source.getSourceTypeLabel())
                        : "";

        audio =
                source != null
                        ? safe(source.getAudio())
                        : "";

        peers =
                source != null
                        ? Math.max(
                        0,
                        source.getPeers()
                )
                        : 0;
    }

    public String getInfoText() {
        StringBuilder builder =
                new StringBuilder();

        appendPart(
                builder,
                addonName
        );

        appendPart(
                builder,
                releaseType
        );

        appendPart(
                builder,
                codec
        );

        appendPart(
                builder,
                audio
        );

        if (!container.isEmpty()) {
            appendPart(
                    builder,
                    container.toUpperCase(
                            Locale.US
                    )
            );
        }

        if (
                peers > 0
                        && localAddonOption
        ) {
            appendPart(
                    builder,
                    peers
                            + (
                            peers == 1
                                    ? " peer"
                                    : " peers"
                    )
            );
        }

        if (
                builder.length() == 0
                        && width > 0
                        && height > 0
        ) {
            builder.append(width)
                    .append("×")
                    .append(height);
        }

        if (
                builder.length() == 0
                        && !sourceType.isEmpty()
        ) {
            builder.append(
                    sourceType
            );
        }

        return builder.length() == 0
                ? "Video"
                : builder.toString();
    }

    public String getSizeLabel() {
        if (!sizeKnown || sizeBytes < 0) {
            return "Size unknown";
        }

        if (
                sizeText != null
                        && !sizeText.trim().isEmpty()
        ) {
            return sizeText.trim();
        }

        return formatBytes(
                sizeBytes
        );
    }

    public int getQualityHeight() {
        return getQualityHeightInternal(
                quality
        );
    }

    public String getQualityBucket() {
        int value =
                getQualityHeight();

        if (value > 0) {
            return String.valueOf(
                    value
            );
        }

        String clean =
                safe(quality)
                        .toLowerCase(
                                Locale.US
                        );

        return clean.isEmpty()
                ? "auto"
                : clean;
    }

    private static String normalizeQualityLabel(
            String value
    ) {
        String clean =
                safe(value);

        if (clean.isEmpty()) {
            return "AUTO";
        }

        String lower =
                clean.toLowerCase(
                        Locale.US
                );

        if (
                "4k".equals(lower)
                        || lower.contains("2160")
                        || lower.contains("uhd")
        ) {
            return "2160p";
        }

        if (lower.matches("^\\d{3,4}$")) {
            return lower + "p";
        }

        if (lower.matches("^\\d{3,4}p$")) {
            return lower;
        }

        if (
                "auto".equals(lower)
                        || "automatic".equals(lower)
        ) {
            return "AUTO";
        }

        return clean;
    }

    private static int getQualityHeightInternal(
            String value
    ) {
        String clean =
                safe(value)
                        .toLowerCase(
                                Locale.US
                        )
                        .replace(
                                " ",
                                ""
                        );

        if (clean.isEmpty()) {
            return 0;
        }

        if (
                clean.contains("2160")
                        || "4k".equals(clean)
                        || clean.contains("uhd")
        ) {
            return 2160;
        }

        if (clean.contains("1440")) return 1440;
        if (clean.contains("1080")) return 1080;
        if (clean.contains("720")) return 720;
        if (clean.contains("576")) return 576;
        if (clean.contains("480")) return 480;
        if (clean.contains("360")) return 360;

        try {
            String digits =
                    clean.replaceAll(
                            "[^0-9]",
                            ""
                    );

            return digits.isEmpty()
                    ? 0
                    : Integer.parseInt(
                    digits
            );
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static String extensionFromFileName(
            String fileName
    ) {
        String clean =
                safe(fileName);

        int query =
                clean.indexOf(
                        '?'
                );

        if (query >= 0) {
            clean =
                    clean.substring(
                            0,
                            query
                    );
        }

        int dot =
                clean.lastIndexOf(
                        '.'
                );

        if (
                dot < 0
                        || dot >= clean.length() - 1
        ) {
            return "";
        }

        String extension =
                clean.substring(
                        dot + 1
                )
                        .toLowerCase(
                                Locale.US
                        );

        if (
                "mkv".equals(extension)
                        || "mp4".equals(extension)
                        || "webm".equals(extension)
                        || "avi".equals(extension)
                        || "mov".equals(extension)
                        || "m4v".equals(extension)
                        || "ts".equals(extension)
                        || "m2ts".equals(extension)
        ) {
            return extension;
        }

        return "";
    }

    private static String mimeForContainer(
            String container
    ) {
        String extension =
                safe(container)
                        .toLowerCase(
                                Locale.US
                        );

        if ("mp4".equals(extension)
                || "m4v".equals(extension)) {
            return "video/mp4";
        }

        if ("webm".equals(extension)) {
            return "video/webm";
        }

        if ("mkv".equals(extension)) {
            return "video/x-matroska";
        }

        if ("avi".equals(extension)) {
            return "video/x-msvideo";
        }

        if ("mov".equals(extension)) {
            return "video/quicktime";
        }

        if ("ts".equals(extension)
                || "m2ts".equals(extension)) {
            return "video/mp2t";
        }

        return "";
    }

    private static void appendPart(
            StringBuilder builder,
            String value
    ) {
        String clean =
                safe(value);

        if (clean.isEmpty()) {
            return;
        }

        if (builder.length() > 0) {
            builder.append(" • ");
        }

        builder.append(
                clean
        );
    }

    private static String formatBytes(long bytes) {
        if (bytes < 0) return "Unknown";

        double value = bytes;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int index = 0;

        while (value >= 1024d && index < units.length - 1) {
            value /= 1024d;
            index++;
        }

        if (index == 0) {
            return ((long) value) + " " + units[index];
        }

        return String.format(
                Locale.US,
                "%.1f %s",
                value,
                units[index]
        );
    }

    private static String safe(
            String value
    ) {
        return value == null
                ? ""
                : value.trim();
    }
}
