package org.mayweb.streamix.live;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/** Tiny JSON-over-HTTP helper shared by the Sport data layer. */
final class SportHttp {

    private static final int MAX_CHARS = 6 * 1024 * 1024;

    private SportHttp() {
    }

    static JSONObject getJson(String url, int connectMs, int readMs)
            throws Exception {

        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(connectMs);
            connection.setReadTimeout(readMs);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "Streamix-Android-Sport/1.0");

            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }

            String body = read(connection.getInputStream());
            if (body.trim().isEmpty()) {
                throw new Exception("Empty response");
            }

            return new JSONObject(body);

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String read(InputStream input) throws Exception {
        if (input == null) return "";

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, "UTF-8"));
        StringBuilder out = new StringBuilder();
        char[] buffer = new char[4096];
        int total = 0;
        int read;

        try {
            while ((read = reader.read(buffer)) >= 0) {
                total += read;
                if (total > MAX_CHARS) {
                    throw new Exception("Response too large");
                }
                out.append(buffer, 0, read);
            }
        } finally {
            try {
                reader.close();
            } catch (Exception ignored) {
            }
        }

        return out.toString();
    }
}
