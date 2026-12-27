package org.mayweb.streamix;

import java.util.Locale;

/** Turns whatever the user copied into a manifest URL the add-on installer accepts. */
public final class ManifestLink {

    private ManifestLink() {
    }

    /** Accepts https/http or stremio:// links to a manifest.json; returns "" otherwise. */
    public static String normalize(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty() || text.contains(" ") || text.contains("\n")) return "";

        if (text.regionMatches(true, 0, "stremio://", 0, "stremio://".length())) {
            text = "https://" + text.substring("stremio://".length());
        }

        String lower = text.toLowerCase(Locale.US);
        if (!(lower.startsWith("https://") || lower.startsWith("http://"))) return "";
        if (!lower.contains("manifest.json")) return "";
        return text;
    }
}
