package org.mayweb.streamix.remote;

import org.json.JSONObject;

/**
 * Local-LAN Remote TV engine configuration.
 *
 * This object is transferred only through the paired Streamix Remote TV
 * socket. It is never persisted to the Streamix backend.
 */
public final class StreamixRemoteEngineConfig {

    public static final String MODE_PRIVATE = "private";
    public static final String MODE_BUNDLED = "bundled";

    public String mode = MODE_BUNDLED;
    public String serverUrl = "";
    public String username = "";
    public String password = "";

    public StreamixRemoteEngineConfig() {
    }

    public static StreamixRemoteEngineConfig privateServer(
            String serverUrl,
            String username,
            String password) {

        StreamixRemoteEngineConfig config =
                new StreamixRemoteEngineConfig();

        config.mode = MODE_PRIVATE;
        config.serverUrl = safe(serverUrl);
        config.username = safe(username);
        config.password = password == null ? "" : password;

        return config;
    }

    public static StreamixRemoteEngineConfig bundledServer() {
        StreamixRemoteEngineConfig config =
                new StreamixRemoteEngineConfig();

        config.mode = MODE_BUNDLED;
        return config;
    }

    public boolean isPrivate() {
        return MODE_PRIVATE.equals(mode);
    }

    public boolean isBundled() {
        return MODE_BUNDLED.equals(mode);
    }

    public JSONObject toJson() {
        JSONObject out = new JSONObject();

        try {
            out.put("mode", safe(mode));
            out.put("server_url", safe(serverUrl));
            out.put("username", safe(username));

            /*
             * The password is required when the user's private TorrServer uses
             * HTTP Basic Auth. The existing Remote TV transport is local-LAN
             * only and already requires a paired controller token.
             *
             * The TV stores this value with SecureTokenStore after acceptance.
             */
            out.put("password", password == null ? "" : password);
        } catch (Exception ignored) {
        }

        return out;
    }

    public static StreamixRemoteEngineConfig fromJson(JSONObject object) {
        StreamixRemoteEngineConfig config =
                new StreamixRemoteEngineConfig();

        if (object == null) {
            return config;
        }

        String mode =
                safe(
                        object.optString(
                                "mode",
                                MODE_BUNDLED
                        )
                ).toLowerCase(java.util.Locale.US);

        config.mode =
                MODE_PRIVATE.equals(mode)
                        ? MODE_PRIVATE
                        : MODE_BUNDLED;

        config.serverUrl =
                safe(
                        object.optString(
                                "server_url",
                                ""
                        )
                );

        config.username =
                safe(
                        object.optString(
                                "username",
                                ""
                        )
                );

        config.password =
                object.optString(
                        "password",
                        ""
                );

        return config;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
