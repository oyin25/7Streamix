package org.mayweb.streamix;

/**
 * Settings for YOUR private content server.
 *
 * KEY_ID and KEY_BLOB_HEX come from:  php tools/keygen.php --cert=<release cert SHA-256>
 * The blob is NOT the raw secret: it is the secret XOR-ed with a value derived from the
 * APK's signing certificate, so a re-signed / repackaged copy of the app cannot rebuild it.
 */
public final class PrivateApiConfig {

    private PrivateApiConfig() {
    }

    public static final boolean ENABLED = true;

    /** Public base URL of the PHP API, WITH trailing slash. HTTPS only. */
    public static final String BASE_URL = "https://watch.streamix-app.online/";

    public static final String KEY_ID = "k1";

    public static final String KEY_BLOB_HEX = "f2866893634ed58fafc0ea0d95d40db97d7de536aee5b98ddc2be4c466e9554a";

    public static boolean isConfigured() {
        return ENABLED
                && BASE_URL.startsWith("https://")
                && BASE_URL.endsWith("/")
                && KEY_BLOB_HEX.length() == 64
                && KEY_BLOB_HEX.matches("[0-9a-fA-F]{64}");
    }
}
