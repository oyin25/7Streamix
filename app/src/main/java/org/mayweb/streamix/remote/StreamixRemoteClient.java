package org.mayweb.streamix.remote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class StreamixRemoteClient {

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int READ_TIMEOUT_MS = 6000;

    /*
     * Engine changes intentionally wait for the viewer to answer the TV
     * confirmation dialog, so this request gets a longer read window.
     */
    private static final int ENGINE_CONFIRM_READ_TIMEOUT_MS = 70000;

    /*
     * Add-on transfer: the TV first downloads and checks each provider
     * (up to ~25s), then waits up to 60s for the viewer to accept.
     */
    private static final int ADDON_CONFIRM_READ_TIMEOUT_MS = 100000;

    public interface Callback {
        void onSuccess(JSONObject response);
        void onError(String message);
    }

    private StreamixRemoteClient() {
    }

    public static void ping(
            Context context,
            StreamixRemoteDevice device,
            Callback callback) {

        JSONObject request = baseRequest(context, StreamixRemoteProtocol.TYPE_PING, device);
        try {
            request.put("token", device == null ? "" : safe(device.token));
        } catch (Exception ignored) {
        }
        // A ping probes one specific address; never rediscover from here.
        execute(context, device, request, callback, READ_TIMEOUT_MS, false);
    }

    public static void beginPair(
            Context context,
            StreamixRemoteDevice device,
            Callback callback) {

        JSONObject request = baseRequest(context, StreamixRemoteProtocol.TYPE_PAIR_BEGIN, device);
        try {
            request.put("controller_name", StreamixRemotePairingStore.getLocalDeviceName());
        } catch (Exception ignored) {
        }
        execute(context, device, request, callback, READ_TIMEOUT_MS, false);
    }

    public static void confirmPair(
            Context context,
            StreamixRemoteDevice device,
            String code,
            Callback callback) {

        JSONObject request = baseRequest(context, StreamixRemoteProtocol.TYPE_PAIR_CONFIRM, device);
        try {
            request.put("code", safe(code));
            request.put("controller_name", StreamixRemotePairingStore.getLocalDeviceName());
        } catch (Exception ignored) {
        }
        execute(context, device, request, callback, READ_TIMEOUT_MS, false);
    }

    public static void sendCommand(
            Context context,
            StreamixRemoteDevice device,
            String command,
            Callback callback) {

        JSONObject request = authenticatedRequest(
                context,
                StreamixRemoteProtocol.TYPE_COMMAND,
                device
        );
        try {
            request.put("command", safe(command));
        } catch (Exception ignored) {
        }
        execute(context, device, request, callback, READ_TIMEOUT_MS, true);
    }

    public static void sendPlayMedia(
            Context context,
            StreamixRemoteDevice device,
            StreamixRemoteMedia media,
            Callback callback) {

        JSONObject request = authenticatedRequest(
                context,
                StreamixRemoteProtocol.TYPE_PLAY_MEDIA,
                device
        );
        try {
            request.put("media", media == null ? new JSONObject() : media.toJson());
        } catch (Exception ignored) {
        }
        execute(context, device, request, callback, READ_TIMEOUT_MS, true);
    }

    public static void sendPlayLocalDownload(
            Context context,
            StreamixRemoteDevice device,
            StreamixRemoteMedia media,
            Callback callback) {

        JSONObject request =
                authenticatedRequest(
                        context,
                        StreamixRemoteProtocol.TYPE_PLAY_LOCAL_DOWNLOAD,
                        device
                );

        try {
            request.put(
                    "media",
                    media == null
                            ? new JSONObject()
                            : media.toJson()
            );
        } catch (Exception ignored) {
        }

        execute(context, device, request, callback, READ_TIMEOUT_MS, true);
    }


    public static void getTvEngineStatus(
            Context context,
            StreamixRemoteDevice device,
            Callback callback) {

        JSONObject request =
                authenticatedRequest(
                        context,
                        StreamixRemoteProtocol.TYPE_TV_ENGINE_STATUS,
                        device
                );

        execute(context, device, request, callback, READ_TIMEOUT_MS, true);
    }

    public static void sendTvEngineConfig(
            Context context,
            StreamixRemoteDevice device,
            StreamixRemoteEngineConfig config,
            Callback callback) {

        JSONObject request =
                authenticatedRequest(
                        context,
                        StreamixRemoteProtocol.TYPE_TV_ENGINE_CONFIG,
                        device
                );

        try {
            request.put(
                    "engine_config",
                    config == null
                            ? new JSONObject()
                            : config.toJson()
            );
        } catch (Exception ignored) {
        }

        execute(context, device, request, callback, ENGINE_CONFIRM_READ_TIMEOUT_MS, true);
    }

    // ---- streaming add-ons on the TV ----

    static void getAppInfo(Context context, StreamixRemoteDevice device, Callback callback) {
        execute(context, device, authenticatedRequest(context, StreamixRemoteProtocol.TYPE_APP_INFO, device),
                callback, READ_TIMEOUT_MS, true);
    }

    static void sendAppUpdate(Context context, StreamixRemoteDevice device, int port, long size, Callback callback) {
        JSONObject request = authenticatedRequest(context, StreamixRemoteProtocol.TYPE_APP_UPDATE, device);
        try {
            request.put("port", port).put("size", size);
        } catch (org.json.JSONException ignored) {
        }
        execute(context, device, request, callback, READ_TIMEOUT_MS, true);
    }

    public static void getTvAddons(
            Context context,
            StreamixRemoteDevice device,
            Callback callback) {

        JSONObject request = authenticatedRequest(
                context,
                StreamixRemoteProtocol.TYPE_TV_ADDONS_LIST,
                device
        );

        execute(context, device, request, callback, READ_TIMEOUT_MS, true);
    }

    /**
     * @param addons [{ "manifest_url": "...", "enabled": true }, ...]
     */
    public static void sendTvAddons(
            Context context,
            StreamixRemoteDevice device,
            JSONArray addons,
            Callback callback) {

        JSONObject request = authenticatedRequest(
                context,
                StreamixRemoteProtocol.TYPE_TV_ADDONS_TRANSFER,
                device
        );

        try {
            request.put("addons", addons == null ? new JSONArray() : addons);
            request.put("controller_name", StreamixRemotePairingStore.getLocalDeviceName());
        } catch (Exception ignored) {
        }

        execute(context, device, request, callback, ADDON_CONFIRM_READ_TIMEOUT_MS, true);
    }

    public static void removeTvAddon(
            Context context,
            StreamixRemoteDevice device,
            String urlKey,
            Callback callback) {

        JSONObject request = authenticatedRequest(
                context,
                StreamixRemoteProtocol.TYPE_TV_ADDONS_REMOVE,
                device
        );

        try {
            request.put("url_key", safe(urlKey));
        } catch (Exception ignored) {
        }

        execute(context, device, request, callback, READ_TIMEOUT_MS, true);
    }

    public static void setTvAddonEnabled(
            Context context,
            StreamixRemoteDevice device,
            String urlKey,
            boolean enabled,
            Callback callback) {

        JSONObject request = authenticatedRequest(
                context,
                StreamixRemoteProtocol.TYPE_TV_ADDONS_SET_ENABLED,
                device
        );

        try {
            request.put("url_key", safe(urlKey));
            request.put("enabled", enabled);
        } catch (Exception ignored) {
        }

        execute(context, device, request, callback, READ_TIMEOUT_MS, true);
    }

    private static JSONObject baseRequest(
            Context context,
            String type,
            StreamixRemoteDevice device) {

        JSONObject request = new JSONObject();
        try {
            request.put("protocol", StreamixRemoteProtocol.VERSION);
            request.put("type", safe(type));
            request.put("controller_id", StreamixRemotePairingStore.getLocalDeviceId(context));
            if (device != null && device.deviceId != null && !device.deviceId.trim().isEmpty()) {
                request.put("target_device_id", device.deviceId.trim());
            }
        } catch (Exception ignored) {
        }
        return request;
    }

    private static JSONObject authenticatedRequest(
            Context context,
            String type,
            StreamixRemoteDevice device) {

        JSONObject request = baseRequest(context, type, device);
        try {
            request.put("token", device == null ? "" : safe(device.token));
        } catch (Exception ignored) {
        }
        return request;
    }

    private static void execute(
            final Context context,
            final StreamixRemoteDevice device,
            final JSONObject request,
            final Callback callback,
            final int readTimeoutMs,
            final boolean allowRediscovery) {

        if (device == null || !device.hasEndpoint()) {
            postError(callback, "TV network address is unavailable. Scan again.");
            return;
        }

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                Socket socket = null;
                boolean connectFailed = false;

                try {
                    socket = new Socket();

                    try {
                        socket.connect(
                                new InetSocketAddress(device.host, device.port),
                                CONNECT_TIMEOUT_MS
                        );
                    } catch (Exception connectError) {
                        connectFailed = true;
                        throw connectError;
                    }

                    socket.setSoTimeout(
                            Math.max(
                                    READ_TIMEOUT_MS,
                                    readTimeoutMs
                            )
                    );

                    BufferedWriter writer = new BufferedWriter(
                            new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)
                    );
                    writer.write(request.toString());
                    writer.write("\n");
                    writer.flush();

                    BufferedReader reader = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
                    );
                    String line = reader.readLine();
                    if (line == null || line.trim().isEmpty()) {
                        throw new Exception("TV returned an empty response.");
                    }

                    final JSONObject response = new JSONObject(line);
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            if (callback == null) {
                                return;
                            }
                            String status = response.optString("status", "");
                            if (StreamixRemoteProtocol.STATUS_ERROR.equals(status)) {
                                callback.onError(response.optString("message", "Remote TV request failed."));
                            } else {
                                callback.onSuccess(response);
                            }
                        }
                    });

                } catch (final Exception error) {
                    final String message = error.getMessage();

                    if (allowRediscovery && connectFailed && context != null) {
                        /*
                         * The saved address no longer answers. The TV picks a new
                         * port each time Streamix TV starts, so look it up again
                         * (what the Remote TV screen did on open) and retry once.
                         */
                        MAIN.post(new Runnable() {
                            @Override
                            public void run() {
                                StreamixRemoteEndpointResolver.resolve(
                                        context,
                                        device,
                                        new StreamixRemoteEndpointResolver.Callback() {
                                            @Override
                                            public void onResolved(StreamixRemoteDevice refreshed) {
                                                execute(
                                                        context,
                                                        refreshed,
                                                        request,
                                                        callback,
                                                        readTimeoutMs,
                                                        false
                                                );
                                            }

                                            @Override
                                            public void onFailed() {
                                                postError(callback, message);
                                            }
                                        }
                                );
                            }
                        });
                    } else {
                        postError(callback, message == null ? "Unable to reach the TV." : message);
                    }
                } finally {
                    if (socket != null) {
                        try {
                            socket.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        });
    }

    private static void postError(final Callback callback, final String message) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) {
                    callback.onError(message == null || message.trim().isEmpty()
                            ? "Unable to reach the TV."
                            : message.trim());
                }
            }
        });
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
