package org.mayweb.streamix.addon;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.PrivateApiConfig;
import org.mayweb.streamix.StreamixSession;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Talks to YOUR PHP content server and returns its answer as normal StreamSource objects,
 * so ranking, the source picker, PlayerActivity and downloads treat them like any add-on stream.
 */
public final class PrivateContentClient {

    public static final String ADDON_NAME = "Streamix Private";
    public static final String ADDON_ID = "streamix.private";

    private static final int CONNECT_TIMEOUT_MS = 6000;
    private static final int READ_TIMEOUT_MS = 10000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    private static final Pattern VIDEO_ID =
            Pattern.compile("^tt\\d{5,10}(?::\\d{1,3}:\\d{1,4})?$");

    private static final Object SECRET_LOCK = new Object();
    private static volatile byte[] cachedSecret;

    /** Seconds to add to the phone clock so wrong-clock TVs/phones still sign correctly. */
    private static volatile long clockOffsetSeconds = 0L;

    private PrivateContentClient() {
    }

    /** Only IMDb-style ids exist on your server. */
    public static boolean accepts(String videoId) {
        return videoId != null && VIDEO_ID.matcher(videoId.trim()).matches();
    }

    public static List<StreamSource> fetchStreams(
            Context context,
            String mediaType,
            String videoId) throws Exception {

        List<StreamSource> result = new ArrayList<StreamSource>();

        if (!PrivateApiConfig.isConfigured() || context == null || !accepts(videoId)) {
            return result;
        }

        String type = StremioAddonClient.normalizeMediaType(mediaType);
        String id = videoId.trim();

        // A movie id has no ":" part, a series id always has ":season:episode".
        boolean looksLikeEpisode = id.indexOf(':') >= 0;
        if (("movie".equals(type)) == looksLikeEpisode) {
            return result;
        }

        String route = "/v1/streams/" + type + "/" + id;
        String address = PrivateApiConfig.BASE_URL
                + "v1/streams/" + type + "/" + Uri.encode(id, ":") + ".json";

        byte[] secret = secret(context);
        String device = StreamixSession.getStableDeviceId(context);

        String body = null;

        // Attempt 2 exists only for a phone/TV whose clock is wrong: the 401 tells us the real time.
        for (int attempt = 0; attempt < 2; attempt++) {

            long now = System.currentTimeMillis() / 1000L + clockOffsetSeconds;
            String nonce = PrivateSigner.newNonce();
            String signature = PrivateSigner.sign(secret, "GET", route, now, nonce, device);

            HttpURLConnection connection = null;
            InputStream input = null;

            try {
                connection = (HttpURLConnection) new URL(address).openConnection();
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "Streamix-Android/1.0");
                connection.setRequestProperty("X-SX-Key-Id", PrivateApiConfig.KEY_ID);
                connection.setRequestProperty("X-SX-Device", device);
                connection.setRequestProperty("X-SX-Time", String.valueOf(now));
                connection.setRequestProperty("X-SX-Nonce", nonce);
                connection.setRequestProperty("X-SX-Sig", signature);

                int code = connection.getResponseCode();

                if (code == 401 && attempt == 0) {
                    String errorBody = readAll(connection.getErrorStream());
                    long serverTime = new JSONObject(errorBody).optLong("server_time", 0L);
                    long local = System.currentTimeMillis() / 1000L;

                    long correctedOffset = serverTime - local;

                    if (serverTime > 0L && Math.abs(correctedOffset - clockOffsetSeconds) > 5L) {
                        clockOffsetSeconds = correctedOffset;
                        continue; // our clock was off: retry once with the corrected time
                    }
                }

                if (code == 401) {
                    throw new Exception(
                            "Private server rejected this build. Check KEY_BLOB_HEX and that the app is signed with the same certificate you gave keygen.");
                }

                if (code == 429) {
                    throw new Exception("Private server is rate limiting this device.");
                }

                if (code < 200 || code >= 300) {
                    throw new Exception("Private server returned HTTP " + code);
                }

                input = connection.getInputStream();
                body = readAll(input);
                break;

            } finally {
                if (input != null) {
                    try {
                        input.close();
                    } catch (Exception ignored) {
                    }
                }
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }

        if (body == null) {
            throw new Exception("Private server did not answer.");
        }

        JSONArray streams = new JSONObject(body).optJSONArray("streams");

        if (streams == null) {
            return result;
        }

        for (int i = 0; i < streams.length(); i++) {
            JSONObject raw = streams.optJSONObject(i);

            if (raw == null) {
                continue;
            }

            StreamSource source = StreamSource.fromJson(ADDON_NAME, ADDON_ID, "", raw);

            if (source != null && source.isPlayable()) {
                result.add(source);
            }
        }

        return result;
    }

    // ------------------------------------------------------------------
    // Key handling
    // ------------------------------------------------------------------

    private static byte[] secret(Context context) throws Exception {
        byte[] existing = cachedSecret;

        if (existing != null) {
            return existing;
        }

        synchronized (SECRET_LOCK) {
            if (cachedSecret == null) {
                cachedSecret = PrivateSigner.deriveSecret(
                        PrivateApiConfig.KEY_BLOB_HEX,
                        signingCertSha256(context.getApplicationContext()));
            }
            return cachedSecret;
        }
    }

    /** SHA-256 of the APK signing certificate = the fingerprint keytool / apksigner prints. */
    private static byte[] signingCertSha256(Context context) throws Exception {
        PackageManager pm = context.getPackageManager();
        String packageName = context.getPackageName();
        Signature[] signatures;

        if (Build.VERSION.SDK_INT >= 28) {
            PackageInfo info = pm.getPackageInfo(
                    packageName, PackageManager.GET_SIGNING_CERTIFICATES);
            signatures = info.signingInfo.getApkContentsSigners();
        } else {
            @SuppressWarnings("deprecation")
            PackageInfo info = pm.getPackageInfo(
                    packageName, PackageManager.GET_SIGNATURES);
            signatures = info.signatures;
        }

        if (signatures == null || signatures.length == 0) {
            throw new Exception("App has no signing certificate.");
        }

        return MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray());
    }

    private static String readAll(InputStream input) throws Exception {
        if (input == null) {
            return "";
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        int read;

        while ((read = input.read(buffer)) != -1) {
            total += read;

            if (total > MAX_RESPONSE_BYTES) {
                throw new Exception("Private server response is too large.");
            }

            out.write(buffer, 0, read);
        }

        return out.toString("UTF-8");
    }
}
