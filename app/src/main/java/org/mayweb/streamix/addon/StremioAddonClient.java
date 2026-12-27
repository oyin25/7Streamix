package org.mayweb.streamix.addon;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class StremioAddonClient {

    private static final int CONNECT_TIMEOUT_MS = 9000;
    private static final int READ_TIMEOUT_MS = 12000;
    private static final int MAX_RESPONSE_CHARS = 8 * 1024 * 1024;

    private final String manifestUrl;
    private final JSONObject manifest;
    private final String addonName;
    private final String addonId;

    public StremioAddonClient(
            String manifestUrl,
            JSONObject manifest) {

        this.manifestUrl =
                manifestUrl != null
                        ? manifestUrl.trim()
                        : "";

        this.manifest =
                manifest != null
                        ? manifest
                        : new JSONObject();

        this.addonName =
                this.manifest.optString(
                        "name",
                        "Streaming Add-on");

        this.addonId =
                this.manifest.optString(
                        "id",
                        "");
    }

    public List<StreamSource> fetchStreams(
            String mediaType,
            String videoId)
            throws Exception {

        String normalizedType =
                normalizeMediaType(mediaType);

        String normalizedVideoId =
                videoId != null
                        ? videoId.trim()
                        : "";

        if (normalizedVideoId.isEmpty()) {
            throw new Exception("Missing video ID.");
        }

        if (!supportsStreams()
                || !supportsType(normalizedType)
                || !supportsId(normalizedVideoId)) {

            return new ArrayList<StreamSource>();
        }

        String endpoint =
                buildStreamEndpoint(
                        normalizedType,
                        normalizedVideoId);

        String raw =
                httpGet(endpoint);

        JSONObject response =
                new JSONObject(raw);

        JSONArray streams =
                response.optJSONArray("streams");

        List<StreamSource> result =
                new ArrayList<StreamSource>();

        if (streams == null) {
            return result;
        }

        for (int i = 0; i < streams.length(); i++) {

            JSONObject stream =
                    streams.optJSONObject(i);

            if (stream == null) {
                continue;
            }

            // Some add-ons return an error message disguised as a stream.
            String label = (stream.optString("name") + " " + stream.optString("title")
                    + " " + stream.optString("description")).toLowerCase(java.util.Locale.US);
            if (label.contains("match not found")) {
                continue;
            }

            StreamSource source =
                    StreamSource.fromJson(
                            addonName,
                            addonId,
                            manifestUrl,
                            stream);

            if (source != null && source.isPlayable()) {
                result.add(source);
            }
        }

        return result;
    }

    public boolean supportsStreams() {

        JSONArray resources =
                manifest.optJSONArray("resources");

        if (resources == null) {
            return false;
        }

        for (int i = 0; i < resources.length(); i++) {

            Object item =
                    resources.opt(i);

            if (item instanceof String) {
                if ("stream".equalsIgnoreCase(
                        String.valueOf(item))) {

                    return true;
                }
            } else if (item instanceof JSONObject) {

                String name =
                        ((JSONObject) item)
                                .optString("name", "");

                if ("stream".equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }

        return false;
    }

    /** Honours idPrefixes, so an add-on is only asked about IDs it handles. */
    public boolean supportsId(String videoId) {
        JSONArray prefixes = manifest.optJSONArray("idPrefixes");
        JSONArray resources = manifest.optJSONArray("resources");
        for (int i = 0; resources != null && i < resources.length(); i++) {
            JSONObject item = resources.optJSONObject(i);
            if (item != null && "stream".equalsIgnoreCase(item.optString("name"))
                    && item.optJSONArray("idPrefixes") != null) {
                prefixes = item.optJSONArray("idPrefixes");
            }
        }
        if (prefixes == null || prefixes.length() == 0) {
            // An add-on that lists "tv" (live) without ID prefixes is a live/sports
            // add-on: don't ask it for IMDb movies or episodes.
            JSONArray types = manifest.optJSONArray("types");
            for (int i = 0; types != null && i < types.length(); i++) {
                if ("tv".equalsIgnoreCase(types.optString(i)) && videoId.startsWith("tt")) return false;
            }
            return true;
        }
        for (int i = 0; i < prefixes.length(); i++) {
            if (videoId.startsWith(prefixes.optString(i))) return true;
        }
        return false;
    }

    public boolean supportsType(
            String mediaType) {

        String wanted =
                normalizeMediaType(mediaType);

        JSONArray types =
                manifest.optJSONArray("types");

        if (types == null) {
            return supportsStreams();
        }

        for (int i = 0; i < types.length(); i++) {

            String type =
                    normalizeMediaType(
                            types.optString(i, ""));

            if (wanted.equalsIgnoreCase(type)) {
                return true;
            }
        }

        return false;
    }

    public String buildStreamEndpoint(
            String mediaType,
            String videoId)
            throws Exception {

        if (manifestUrl.isEmpty()) {
            throw new Exception(
                    "Add-on manifest URL is empty.");
        }

        String base = manifestUrl;
        String querySuffix = "";

        int queryIndex =
                base.indexOf('?');

        if (queryIndex >= 0) {
            querySuffix =
                    base.substring(queryIndex);

            base =
                    base.substring(0, queryIndex);
        }

        String lower =
                base.toLowerCase(Locale.US);

        if (lower.endsWith("manifest.json")) {
            base =
                    base.substring(
                            0,
                            base.length()
                                    - "manifest.json".length());
        }

        if (!base.endsWith("/")) {
            base += "/";
        }

        String encodedType =
                Uri.encode(
                        normalizeMediaType(mediaType));

        String encodedVideoId =
                Uri.encode(
                        videoId,
                        ":");

        return base
                + "stream/"
                + encodedType
                + "/"
                + encodedVideoId
                + ".json"
                + querySuffix;
    }

    private String httpGet(
            String address)
            throws Exception {

        HttpURLConnection connection = null;
        InputStream input = null;

        try {
            URL url =
                    new URL(address);

            connection =
                    (HttpURLConnection)
                            url.openConnection();

            connection.setConnectTimeout(
                    CONNECT_TIMEOUT_MS);

            connection.setReadTimeout(
                    READ_TIMEOUT_MS);

            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET");

            connection.setRequestProperty(
                    "Accept",
                    "application/json");

            connection.setRequestProperty(
                    "User-Agent",
                    "Streamix-Android/1.0");

            int responseCode =
                    connection.getResponseCode();

            if (responseCode < 200 || responseCode >= 300) {

                String errorBody =
                        readErrorBody(connection);

                if (errorBody.isEmpty()) {
                    throw new Exception(
                            addonName
                                    + " returned HTTP "
                                    + responseCode);
                }

                throw new Exception(
                        addonName
                                + " returned HTTP "
                                + responseCode
                                + ": "
                                + errorBody);
            }

            input =
                    connection.getInputStream();

            return readBody(input);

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

    private String readBody(
            InputStream input)
            throws Exception {

        BufferedReader reader =
                new BufferedReader(
                        new InputStreamReader(
                                input,
                                "UTF-8"));

        StringBuilder out =
                new StringBuilder();

        char[] buffer =
                new char[4096];

        int total = 0;
        int read;

        while ((read = reader.read(buffer)) != -1) {

            total += read;

            if (total > MAX_RESPONSE_CHARS) {
                throw new Exception(
                        "Add-on stream response is too large.");
            }

            out.append(buffer, 0, read);
        }

        return out.toString();
    }

    private String readErrorBody(
            HttpURLConnection connection) {

        if (connection == null) {
            return "";
        }

        InputStream input = null;
        BufferedReader reader = null;

        try {
            input =
                    connection.getErrorStream();

            if (input == null) {
                return "";
            }

            reader =
                    new BufferedReader(
                            new InputStreamReader(
                                    input,
                                    "UTF-8"));

            StringBuilder out =
                    new StringBuilder();

            char[] buffer =
                    new char[512];

            int total = 0;
            int read;

            while ((read = reader.read(buffer)) != -1) {

                total += read;

                if (total > 2048) {
                    break;
                }

                out.append(buffer, 0, read);
            }

            return out.toString().trim();

        } catch (Exception ignored) {
            return "";

        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }

            if (input != null) {
                try {
                    input.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    public static String normalizeMediaType(
            String mediaType) {

        if (mediaType == null) {
            return "movie";
        }

        String value =
                mediaType.trim()
                        .toLowerCase(Locale.US);

        if ("tv".equals(value)
                || "series".equals(value)
                || "show".equals(value)) {

            return "series";
        }

        return "movie";
    }
}
