package org.mayweb.streamix;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;

import java.net.HttpURLConnection;
import java.net.URL;

public final class StreamixDownloadBackgroundApi {

    public static class HttpFailure extends Exception {
        public final int statusCode;
        public final String code;

        public HttpFailure(
                int statusCode,
                String code,
                String message
        ) {
            super(message);
            this.statusCode = statusCode;
            this.code = code != null ? code : "";
        }
    }

    private final Context context;

    public StreamixDownloadBackgroundApi(
            Context context
    ) {
        this.context =
                context.getApplicationContext();
    }

    public JSONObject refreshUrl(
            String downloadId,
            int profileId,
            String deviceId,
            String deviceName
    ) throws Exception {

        JSONObject body =
                new JSONObject();

        body.put(
                "device_id",
                deviceId
        );

        body.put(
                "device_name",
                deviceName != null
                        ? deviceName
                        : ""
        );

        return request(
                "POST",
                "downloads/"
                        + safePath(downloadId)
                        + "/refresh-url",
                body,
                profileId
        );
    }

    public JSONObject checkAccess(
            String scanId,
            int profileId,
            String deviceId
    ) throws Exception {

        JSONObject body =
                new JSONObject();

        body.put(
                "scan_id",
                scanId != null ? scanId : ""
        );

        body.put(
                "device_id",
                deviceId != null ? deviceId : ""
        );

        return request(
                "POST",
                "downloads/access",
                body,
                profileId
        );
    }


    /**
     * Revalidates entitlement for a local-add-on download using only account,
     * device and canonical media identity. The backend must not resolve a
     * source or return media bytes.
     */
    public JSONObject checkAccessByMedia(
            String downloadId,
            int profileId,
            String deviceId,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber,
            int episodeTmdbId
    ) throws Exception {

        JSONObject body =
                new JSONObject();

        body.put(
                "source_strategy",
                "local_addon"
        );

        if (
                downloadId != null
                        && !downloadId.trim().isEmpty()
        ) {
            body.put(
                    "download_id",
                    downloadId.trim()
            );
        }

        body.put(
                "device_id",
                deviceId != null
                        ? deviceId
                        : ""
        );

        String type =
                mediaType != null
                        && "tv".equalsIgnoreCase(
                        mediaType.trim()
                )
                        ? "tv"
                        : "movie";

        body.put(
                "media_type",
                type
        );

        body.put(
                "tmdb_id",
                tmdbId
        );

        if ("tv".equals(type)) {
            body.put(
                    "season_number",
                    seasonNumber
            );

            body.put(
                    "episode_number",
                    episodeNumber
            );

            if (episodeTmdbId > 0) {
                body.put(
                        "episode_tmdb_id",
                        episodeTmdbId
                );
            }
        }

        return request(
                "POST",
                "downloads/access",
                body,
                profileId
        );
    }

    public JSONObject updateStatus(
            String downloadId,
            int profileId,
            String deviceId,
            String status
    ) throws Exception {

        JSONObject body =
                new JSONObject();

        body.put(
                "device_id",
                deviceId
        );

        body.put(
                "status",
                status
        );

        return request(
                "POST",
                "downloads/"
                        + safePath(downloadId)
                        + "/status",
                body,
                profileId
        );
    }

    private JSONObject request(
            String method,
            String path,
            JSONObject body,
            int profileId
    ) throws Exception {

        String token =
                StreamixSession.getToken(
                        context
                );

        if (
                token == null
                        || token.trim().isEmpty()
        ) {
            throw new HttpFailure(
                    401,
                    "AUTH_REQUIRED",
                    "Please sign in again."
            );
        }

        if (profileId <= 0) {
            throw new HttpFailure(
                    422,
                    "PROFILE_REQUIRED",
                    "Download profile is missing."
            );
        }

        HttpURLConnection connection =
                null;

        try {
            URL url =
                    new URL(
                            buildUrl(path)
                    );

            connection =
                    (HttpURLConnection)
                            url.openConnection();

            connection.setRequestMethod(
                    method
            );

            connection.setConnectTimeout(
                    15000
            );

            connection.setReadTimeout(
                    30000
            );

            connection.setRequestProperty(
                    "Accept",
                    "application/json"
            );

            connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
            );

            String bearer =
                    "Bearer "
                            + token.trim();

            /*
             * Keep both account-auth transports aligned with
             * StreamixAccountApiClient. Some hosting/PHP paths can strip the
             * standard Authorization header before the request reaches PHP.
             */
            connection.setRequestProperty(
                    "Authorization",
                    bearer
            );

            connection.setRequestProperty(
                    "X-Streamix-Authorization",
                    bearer
            );

            connection.setRequestProperty(
                    "X-Streamix-Profile-Id",
                    String.valueOf(
                            profileId
                    )
            );

            /*
             * Protected profiles require the profile credential on every
             * profile-aware backend request, including background download
             * entitlement/status calls. The foreground UI already activates
             * this process-local token after PIN/biometric unlock.
             */
            String profileToken =
                    StreamixProfileAccess.getToken(
                            profileId
                    );

            if (
                    profileToken != null
                            && !profileToken.trim().isEmpty()
            ) {
                connection.setRequestProperty(
                        "X-Streamix-Profile-Token",
                        profileToken.trim()
                );
            }

            if (body != null) {
                connection.setDoOutput(
                        true
                );

                OutputStream outputStream =
                        connection.getOutputStream();

                outputStream.write(
                        body.toString()
                                .getBytes(
                                        "UTF-8"
                                )
                );

                outputStream.flush();
                outputStream.close();
            }

            int status =
                    connection.getResponseCode();

            InputStream stream;

            if (
                    status >= 200
                            && status < 300
            ) {
                stream =
                        connection.getInputStream();
            } else {
                stream =
                        connection.getErrorStream();
            }

            String raw =
                    readStream(
                            stream
                    );

            JSONObject root;

            try {
                root =
                        raw == null
                                || raw.trim()
                                .isEmpty()
                                ? new JSONObject()
                                : new JSONObject(
                                raw
                        );

            } catch (Exception parseError) {
                if (
                        status >= 200
                                && status < 300
                ) {
                    throw new Exception(
                            "Invalid Streamix API response."
                    );
                }

                throw new HttpFailure(
                        status,
                        "",
                        "Server error "
                                + status
                );
            }

            if (
                    status < 200
                            || status >= 300
            ) {
                String code =
                        root.optString(
                                "code",
                                ""
                        );

                String message =
                        root.optString(
                                "message",
                                root.optString(
                                        "error",
                                        "Server error "
                                                + status
                                )
                        );

                if (status == 401) {
                    StreamixSession.clear(
                            context
                    );
                }

                throw new HttpFailure(
                        status,
                        code,
                        message
                );
            }

            return root;

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private String buildUrl(
            String path
    ) {
        String base =
                ApiConfig
                        .getStreamixApiBaseUrl();

        if (!base.endsWith("/")) {
            base += "/";
        }

        if (path.startsWith("/")) {
            path =
                    path.substring(1);
        }

        return base + path;
    }

    private String readStream(
            InputStream stream
    ) throws Exception {

        if (stream == null) {
            return "";
        }

        BufferedReader reader =
                new BufferedReader(
                        new InputStreamReader(
                                stream
                        )
                );

        StringBuilder builder =
                new StringBuilder();

        String line;

        while (
                (line = reader.readLine())
                        != null
        ) {
            builder.append(
                    line
            );
        }

        reader.close();

        return builder.toString();
    }

    private String safePath(
            String value
    ) {
        if (value == null) {
            return "";
        }

        return value.replaceAll(
                "[^A-Za-z0-9_-]",
                ""
        );
    }
}
