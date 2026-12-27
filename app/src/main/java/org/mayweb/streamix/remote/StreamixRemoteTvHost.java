package org.mayweb.streamix.remote;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.addon.transfer.AddonTransferSession;
import org.mayweb.streamix.StreamixSession;
import org.mayweb.streamix.StreamixEntitlementManager;
import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.settings.SecureTokenStore;
import org.mayweb.streamix.torrent.TorrServerManager;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class StreamixRemoteTvHost {

    private static final String TAG =
            "StreamixRemoteTvHost";

    interface Listener {
        void onPairingCode(String code, String controllerName);
        void onRemoteCommand(String command);
        void onRemotePlay(StreamixRemoteMedia media);
        void onHostStateChanged(boolean running, String message);
    }

    private static final long PAIR_CODE_LIFETIME_MS = 120000L;

    private final Context context;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService clientExecutor = Executors.newCachedThreadPool();
    private final SecureRandom random = new SecureRandom();

    private volatile Listener listener;
    private volatile boolean running = false;
    private volatile boolean entitlementRefreshInFlight = false;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private NsdManager nsdManager;
    private NsdManager.RegistrationListener registrationListener;
    private WifiManager.MulticastLock multicastLock;

    private String pendingControllerId = "";
    private String pendingControllerName = "";
    private String pendingCode = "";
    private long pendingCodeExpiresAt = 0L;

    StreamixRemoteTvHost(Context context) {
        this.context = context.getApplicationContext();
    }

    synchronized void setListener(Listener listener) {
        this.listener = listener;
    }

    synchronized boolean isRunning() {
        return running;
    }

    synchronized void start() {
        if (
                !StreamixSession.isLoggedIn(context)
                        ||
                !StreamixSession.isPro(context)
        ) {
            if (running) {
                stop();
            }

            notifyHostState(
                    false,
                    "Remote TV requires an active Streamix Premium subscription."
            );
            return;
        }

        if (running) {
            return;
        }

        try {
            acquireMulticastLock();
            serverSocket = new ServerSocket(0);
            running = true;
            startAcceptLoop();
            registerNsd(serverSocket.getLocalPort());
            notifyHostState(true, "Remote TV ready");

            /*
             * Start immediately from the cached login/session entitlement,
             * then silently verify /auth/me. A downgrade stops the host as soon
             * as the fresh account response arrives.
             */
            refreshEntitlementInBackground();
        } catch (Exception error) {
            running = false;
            closeServerSocket();
            releaseMulticastLock();
            notifyHostState(false, safeMessage(error, "Unable to start Remote TV."));
        }
    }

    synchronized void stop() {
        running = false;
        unregisterNsd();
        closeServerSocket();
        releaseMulticastLock();
        pendingControllerId = "";
        pendingControllerName = "";
        pendingCode = "";
        pendingCodeExpiresAt = 0L;
        notifyHostState(false, "Remote TV stopped");
    }

    private void refreshEntitlementInBackground() {
        if (entitlementRefreshInFlight) {
            return;
        }

        if (
                !StreamixSession.isLoggedIn(
                        context
                )
        ) {
            return;
        }

        entitlementRefreshInFlight =
                true;

        StreamixEntitlementManager.refresh(
                context,
                true,
                new StreamixEntitlementManager.Callback() {
                    @Override
                    public void onResult(
                            boolean premium,
                            boolean verified,
                            String message
                    ) {
                        entitlementRefreshInFlight =
                                false;

                        if (
                                verified
                                        &&
                                !premium
                        ) {
                            /*
                             * StreamixSession has already been refreshed by
                             * /auth/me. Immediately revoke the LAN host.
                             */
                            stop();
                        }
                    }
                }
        );
    }


    private void startAcceptLoop() {
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                while (running) {
                    try {
                        final Socket socket = serverSocket.accept();
                        clientExecutor.execute(new Runnable() {
                            @Override
                            public void run() {
                                handleClient(socket);
                            }
                        });
                    } catch (Exception error) {
                        if (running) {
                            notifyHostState(false, safeMessage(error, "Remote TV connection failed."));
                        }
                        break;
                    }
                }
            }
        }, "StreamixRemoteTvHost");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void handleClient(Socket socket) {
        try {
            socket.setSoTimeout(8000);
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
            );
            BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)
            );

            String line = reader.readLine();
            JSONObject request = line == null || line.trim().isEmpty()
                    ? new JSONObject()
                    : new JSONObject(line);

            request.put("peer", socket.getInetAddress().getHostAddress());
            JSONObject response = processRequest(request);
            writer.write(response.toString());
            writer.write("\n");
            writer.flush();
        } catch (Exception ignored) {
        } finally {
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private JSONObject processRequest(JSONObject request) {
        String type = request.optString("type", "").trim();
        String controllerId = request.optString("controller_id", "").trim();

        if (
                !StreamixSession.isLoggedIn(context)
                        ||
                !StreamixSession.isPro(context)
        ) {
            return errorResponse(
                    "Remote TV requires an active Streamix Premium subscription."
            );
        }

        if (StreamixRemoteProtocol.TYPE_PING.equals(type)) {
            JSONObject out = okResponse();
            putDeviceIdentity(out);
            String token = request.optString("token", "").trim();
            outPut(
                    out,
                    "paired",
                    StreamixRemotePairingStore.isControllerTrusted(
                            context,
                            controllerId,
                            token
                    )
            );
            return out;
        }

        if (StreamixRemoteProtocol.TYPE_PAIR_BEGIN.equals(type)) {
            if (controllerId.isEmpty()) {
                return errorResponse("Controller identity is missing.");
            }

            String controllerName = request.optString("controller_name", "Streamix Mobile").trim();
            String code = String.format(java.util.Locale.US, "%06d", random.nextInt(1000000));

            synchronized (this) {
                pendingControllerId = controllerId;
                pendingControllerName = controllerName.isEmpty() ? "Streamix Mobile" : controllerName;
                pendingCode = code;
                pendingCodeExpiresAt = System.currentTimeMillis() + PAIR_CODE_LIFETIME_MS;
            }

            notifyPairingCode(code, pendingControllerName);

            JSONObject out = new JSONObject();
            outPut(out, "status", StreamixRemoteProtocol.STATUS_PAIR_REQUIRED);
            outPut(out, "message", "Enter the code shown on your TV.");
            putDeviceIdentity(out);
            return out;
        }

        if (StreamixRemoteProtocol.TYPE_PAIR_CONFIRM.equals(type)) {
            String code = request.optString("code", "").trim();
            if (!isPendingPairValid(controllerId, code)) {
                return errorResponse("Pairing code is invalid or expired.");
            }

            String token = UUID.randomUUID().toString() + UUID.randomUUID().toString().replace("-", "");
            StreamixRemotePairingStore.trustController(context, controllerId, token);
            clearPendingPair();

            JSONObject out = okResponse();
            outPut(out, "status", StreamixRemoteProtocol.STATUS_PAIRED);
            outPut(out, "token", token);
            putDeviceIdentity(out);
            return out;
        }

        String token = request.optString("token", "").trim();
        if (!StreamixRemotePairingStore.isControllerTrusted(context, controllerId, token)) {
            return errorResponse("This phone is not paired with the TV.");
        }

        String targetDeviceId = request.optString("target_device_id", "").trim();
        String ownDeviceId = StreamixRemotePairingStore.getLocalDeviceId(context);
        if (!targetDeviceId.isEmpty() && !ownDeviceId.equals(targetDeviceId)) {
            return errorResponse("The Remote TV request was sent to a different device.");
        }

        if (
                StreamixRemoteProtocol.TYPE_TV_ENGINE_STATUS.equals(
                        type
                )
        ) {
            JSONObject out =
                    okResponse();

            String mode =
                    StreamixSettings.getTvRemoteEngineMode(
                            context
                    );

            outPut(
                    out,
                    "engine_mode",
                    mode
            );

            outPut(
                    out,
                    "private_enabled",
                    StreamixSettings.isTvRemotePrivateEngineActive(
                            context
                    )
            );

            outPut(
                    out,
                    "server_url",
                    StreamixSettings.getTvRemotePrivateServerUrl(
                            context
                    )
            );

            return out;
        }

        if (
                StreamixRemoteProtocol.TYPE_TV_ENGINE_CONFIG.equals(
                        type
                )
        ) {
            JSONObject configObject =
                    request.optJSONObject(
                            "engine_config"
                    );

            final StreamixRemoteEngineConfig config =
                    StreamixRemoteEngineConfig.fromJson(
                            configObject
                    );

            if (
                    config.isPrivate()
                            &&
                    StreamixSettings.normalizeServerUrl(
                            config.serverUrl
                    ).isEmpty()
            ) {
                return errorResponse(
                        "Private TorrServer URL is missing."
                );
            }

            int decision =
                    StreamixRemoteManager.requestTvEngineConfirmation(
                            config
                    );

            if (
                    decision
                            ==
                    StreamixRemoteManager.ENGINE_CONFIRM_UNAVAILABLE
            ) {
                return errorResponse(
                        "Open Streamix on the TV to confirm this engine change."
                );
            }

            if (
                    decision
                            ==
                    StreamixRemoteManager.ENGINE_CONFIRM_TIMEOUT
            ) {
                return errorResponse(
                        "TV confirmation timed out."
                );
            }

            if (
                    decision
                            !=
                    StreamixRemoteManager.ENGINE_CONFIRM_ACCEPTED
            ) {
                JSONObject out =
                        okResponse();

                outPut(
                        out,
                        "applied",
                        false
                );

                outPut(
                        out,
                        "declined",
                        true
                );

                outPut(
                        out,
                        "engine_mode",
                        StreamixSettings.getTvRemoteEngineMode(
                                context
                        )
                );

                outPut(
                        out,
                        "message",
                        "The TV kept its current streaming engine."
                );

                return out;
            }

            if (config.isPrivate()) {
                StreamixSettings.applyTvRemotePrivateEngine(
                        context,
                        config.serverUrl,
                        config.username
                );

                SecureTokenStore.setTvRemotePrivateServerPassword(
                        context,
                        config.password
                );

                StreamixRemoteUi.showMessage(
                        context,
                        "Private TorrServer is now this TV's streaming engine."
                );

            } else {
                StreamixSettings.applyTvRemoteBundledEngine(
                        context
                );

                SecureTokenStore.clearTvRemotePrivateServerPassword(
                        context
                );

                /*
                 * Start the bundled engine now so the next Play tap does not
                 * have to pay its cold-start cost.
                 */
                TorrServerManager.ensureRunning(
                        context
                );

                StreamixRemoteUi.showMessage(
                        context,
                        "Bundled TorrServer is now this TV's streaming engine."
                );
            }

            JSONObject out =
                    okResponse();

            outPut(
                    out,
                    "applied",
                    true
            );

            outPut(
                    out,
                    "declined",
                    false
            );

            outPut(
                    out,
                    "engine_mode",
                    StreamixSettings.getTvRemoteEngineMode(
                            context
                    )
            );

            outPut(
                    out,
                    "private_enabled",
                    StreamixSettings.isTvRemotePrivateEngineActive(
                            context
                    )
            );

            outPut(
                    out,
                    "server_url",
                    StreamixSettings.getTvRemotePrivateServerUrl(
                            context
                    )
            );

            return out;
        }

        if (StreamixRemoteProtocol.TYPE_APP_INFO.equals(type)
                || StreamixRemoteProtocol.TYPE_APP_UPDATE.equals(type)) {
            try {
                return StreamixRemoteProtocol.TYPE_APP_INFO.equals(type)
                        ? TvAppUpdate.info(context) : TvAppUpdate.receive(context, request);
            } catch (Exception e) {
                return errorResponse("The TV couldn\u2019t take the update.");
            }
        }

        if (StreamixRemoteProtocol.TYPE_TV_ADDONS_LIST.equals(type)) {
            JSONObject out = okResponse();
            outPut(out, "addons", AddonTransferSession.describeInstalled(context));
            return out;
        }

        if (StreamixRemoteProtocol.TYPE_TV_ADDONS_TRANSFER.equals(type)) {
            return handleAddonTransfer(request);
        }

        if (StreamixRemoteProtocol.TYPE_TV_ADDONS_REMOVE.equals(type)) {
            String key = request.optString("url_key", "").trim();
            if (key.isEmpty()) {
                return errorResponse("Add-on identity is missing.");
            }

            if (!AddonTransferSession.removeByKey(context, key)) {
                // Already gone (for example removed on the TV a moment ago).
                // The phone just needs the truth, so answer with the list.
                JSONObject out = okResponse();
                outPut(out, "removed", false);
                outPut(out, "addons", AddonTransferSession.describeInstalled(context));
                return out;
            }

            toastOnMain("An add-on was removed from this TV by your phone.");

            JSONObject out = okResponse();
            outPut(out, "removed", true);
            outPut(out, "addons", AddonTransferSession.describeInstalled(context));
            return out;
        }

        if (StreamixRemoteProtocol.TYPE_TV_ADDONS_SET_ENABLED.equals(type)) {
            String key = request.optString("url_key", "").trim();
            if (key.isEmpty()) {
                return errorResponse("Add-on identity is missing.");
            }

            boolean enabled = request.optBoolean("enabled", true);
            boolean changed = AddonTransferSession.setEnabledByKey(context, key, enabled);

            JSONObject out = okResponse();
            outPut(out, "changed", changed);
            outPut(out, "addons", AddonTransferSession.describeInstalled(context));
            return out;
        }

        if (StreamixRemoteProtocol.TYPE_COMMAND.equals(type)) {
            String command = request.optString("command", "").trim();
            if (command.isEmpty()) {
                return errorResponse("Remote command is missing.");
            }
            notifyCommand(command);
            return okResponse();
        }

        if (
                StreamixRemoteProtocol.TYPE_PLAY_LOCAL_DOWNLOAD.equals(type)
        ) {
            JSONObject mediaObject =
                    request.optJSONObject("media");

            StreamixRemoteMedia media =
                    StreamixRemoteMedia.fromJson(mediaObject);

            if (
                    media == null
                            || !media.isLocalDownload()
                            || media.tmdbId <= 0
            ) {
                return errorResponse(
                        "Local download playback information is invalid."
                );
            }

            String probeError =
                    probeLocalDownloadSource(
                            media
                    );

            if (
                    probeError != null
                            && !probeError.isEmpty()
            ) {
                return errorResponse(
                        probeError
                );
            }

            notifyPlay(media);
            return okResponse();
        }

        if (StreamixRemoteProtocol.TYPE_PLAY_MEDIA.equals(type)) {
            JSONObject mediaObject = request.optJSONObject("media");
            StreamixRemoteMedia media = StreamixRemoteMedia.fromJson(mediaObject);
            if (media.tmdbId <= 0) {
                return errorResponse("Media identity is missing.");
            }
            notifyPlay(media);
            return okResponse();
        }

        return errorResponse("Unsupported Remote TV request.");
    }

    /**
     * Phone asked this TV to install add-ons.
     *
     * 1. The TV downloads and validates every manifest itself.
     * 2. If nothing would change it answers straight away (no pointless
     *    prompt).
     * 3. Otherwise the viewer is asked on screen, listing exactly what was
     *    verified. Nothing is saved without a yes.
     *
     * Runs on a client thread and blocks while the dialog is open.
     */
    private JSONObject handleAddonTransfer(JSONObject request) {
        JSONArray requested = request.optJSONArray("addons");
        if (requested == null || requested.length() == 0) {
            return errorResponse("The phone did not send any add-ons.");
        }

        String phoneName = request.optString("controller_name", "").trim();
        if (phoneName.startsWith("Streamix \u2022 ")) {
            phoneName = phoneName.substring("Streamix \u2022 ".length()).trim();
        }
        if (phoneName.isEmpty()) {
            phoneName = "Your phone";
        }

        AddonTransferSession.Plan plan =
                AddonTransferSession.prepare(context, requested);

        if (plan.items.isEmpty()) {
            return errorResponse(
                    plan.firstFailure.isEmpty()
                            ? "None of the add-ons passed TV verification."
                            : "The TV could not verify this add-on: " + plan.firstFailure
            );
        }

        if (plan.pendingCount() == 0) {
            JSONObject out = okResponse();
            outPut(out, "applied", false);
            outPut(out, "declined", false);
            outPut(out, "unchanged", true);
            outPut(out, "failed", plan.failed);
            outPut(out, "addons", AddonTransferSession.describeInstalled(context));
            return out;
        }

        int decision = StreamixRemoteAddonConfirm.request(phoneName, plan);

        if (decision == StreamixRemoteManager.ENGINE_CONFIRM_UNAVAILABLE) {
            return errorResponse(StreamixRemoteProtocol.MSG_TV_NOT_READY);
        }

        if (decision == StreamixRemoteManager.ENGINE_CONFIRM_TIMEOUT) {
            return errorResponse(StreamixRemoteProtocol.MSG_TV_CONFIRM_TIMEOUT);
        }

        if (decision != StreamixRemoteManager.ENGINE_CONFIRM_ACCEPTED) {
            JSONObject out = okResponse();
            outPut(out, "applied", false);
            outPut(out, "declined", true);
            outPut(out, "unchanged", false);
            outPut(out, "addons", AddonTransferSession.describeInstalled(context));
            return out;
        }

        AddonTransferSession.ApplyResult result =
                AddonTransferSession.apply(context, plan, false);

        int saved = result.added + result.updated;

        if (saved > 0) {
            toastOnMain(
                    saved == 1
                            ? "1 add-on added from " + phoneName
                            : saved + " add-ons added from " + phoneName
            );
        }

        JSONObject out = okResponse();
        outPut(out, "applied", saved > 0);
        outPut(out, "declined", false);
        outPut(out, "unchanged", false);
        outPut(out, "added", result.added);
        outPut(out, "updated", result.updated);
        outPut(out, "failed", result.failed);
        outPut(out, "addons", AddonTransferSession.describeInstalled(context));
        return out;
    }

    /** Requests are answered on worker threads; toasts need the main thread. */
    private void toastOnMain(final String message) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                StreamixRemoteUi.showMessage(context, message);
            }
        });
    }

    private synchronized boolean isPendingPairValid(String controllerId, String code) {
        return !pendingControllerId.isEmpty()
                && pendingControllerId.equals(controllerId)
                && !pendingCode.isEmpty()
                && pendingCode.equals(code)
                && System.currentTimeMillis() <= pendingCodeExpiresAt;
    }

    private synchronized void clearPendingPair() {
        pendingControllerId = "";
        pendingControllerName = "";
        pendingCode = "";
        pendingCodeExpiresAt = 0L;
    }

    private void registerNsd(int port) {
        nsdManager = (NsdManager) context.getSystemService(Context.NSD_SERVICE);
        if (nsdManager == null) {
            return;
        }

        NsdServiceInfo serviceInfo = new NsdServiceInfo();
        String deviceId = StreamixRemotePairingStore.getLocalDeviceId(context);
        String suffix = deviceId.length() >= 4
                ? deviceId.substring(deviceId.length() - 4)
                : deviceId;
        serviceInfo.setServiceName(StreamixRemotePairingStore.getTvDisplayName() + " " + suffix);
        serviceInfo.setServiceType(StreamixRemoteProtocol.SERVICE_TYPE);
        serviceInfo.setPort(port);

        registrationListener = new NsdManager.RegistrationListener() {
            @Override
            public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
                notifyHostState(true, "Remote TV is running, but discovery registration failed (" + errorCode + ").");
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
            }

            @Override
            public void onServiceRegistered(NsdServiceInfo serviceInfo) {
                notifyHostState(true, "Remote TV available on local Wi-Fi");
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo serviceInfo) {
            }
        };

        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener);
        } catch (Exception error) {
            notifyHostState(true, safeMessage(error, "Remote TV discovery registration failed."));
        }
    }

    private void unregisterNsd() {
        if (nsdManager != null && registrationListener != null) {
            try {
                nsdManager.unregisterService(registrationListener);
            } catch (Exception ignored) {
            }
        }
        registrationListener = null;
        nsdManager = null;
    }

    private void acquireMulticastLock() {
        try {
            WifiManager wifiManager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wifiManager != null) {
                multicastLock = wifiManager.createMulticastLock("streamix_remote_tv");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
            }
        } catch (Exception ignored) {
            multicastLock = null;
        }
    }

    private void releaseMulticastLock() {
        if (multicastLock != null) {
            try {
                if (multicastLock.isHeld()) {
                    multicastLock.release();
                }
            } catch (Exception ignored) {
            }
            multicastLock = null;
        }
    }

    private String probeLocalDownloadSource(
            StreamixRemoteMedia media
    ) {
        if (
                media == null
                        || media.localStreamUrl == null
                        || !media.localStreamUrl.trim()
                        .startsWith("http://")
        ) {
            return "The phone did not provide a valid local media URL.";
        }

        HttpURLConnection connection =
                null;

        java.io.InputStream input =
                null;

        URL sourceUrl =
                null;

        String endpoint =
                "phone";

        try {
            sourceUrl =
                    new URL(
                            media.localStreamUrl.trim()
                    );

            int sourcePort =
                    sourceUrl.getPort();

            if (sourcePort <= 0) {
                sourcePort =
                        sourceUrl.getDefaultPort();
            }

            endpoint =
                    sourceUrl.getHost()
                            + (
                            sourcePort > 0
                                    ? ":" + sourcePort
                                    : ""
                    );

            Log.i(
                    TAG,
                    "Offline LAN preflight starting -> "
                            + endpoint
            );

            connection =
                    (HttpURLConnection)
                            sourceUrl.openConnection();

            connection.setConnectTimeout(
                    4500
            );

            connection.setReadTimeout(
                    4500
            );

            connection.setInstanceFollowRedirects(
                    false
            );

            connection.setRequestMethod(
                    "GET"
            );

            connection.setRequestProperty(
                    "Range",
                    "bytes=0-1"
            );

            connection.setRequestProperty(
                    "Accept-Encoding",
                    "identity"
            );

            int code =
                    connection.getResponseCode();

            Log.i(
                    TAG,
                    "Offline LAN preflight HTTP="
                            + code
                            + " from "
                            + endpoint
            );

            if (
                    code != HttpURLConnection.HTTP_OK
                            && code != HttpURLConnection.HTTP_PARTIAL
            ) {
                return "The TV reached the phone at "
                        + endpoint
                        + ", but the local video server returned HTTP "
                        + code
                        + ".";
            }

            input =
                    connection.getInputStream();

            int firstByte =
                    input.read();

            if (firstByte < 0) {
                return "The TV reached the phone at "
                        + endpoint
                        + ", but the downloaded video returned no data.";
            }

            Log.i(
                    TAG,
                    "Offline LAN preflight succeeded -> "
                            + endpoint
            );

            return "";

        } catch (java.net.SocketTimeoutException timeout) {
            Log.e(
                    TAG,
                    "Offline LAN preflight timeout -> "
                            + endpoint,
                    timeout
            );

            return "The TV cannot reach the phone at "
                    + endpoint
                    + ". Keep both devices on the same Wi-Fi/LAN and check AP/client isolation.";

        } catch (java.net.ConnectException connectError) {
            Log.e(
                    TAG,
                    "Offline LAN preflight connection refused -> "
                            + endpoint,
                    connectError
            );

            return "The TV cannot connect to the phone at "
                    + endpoint
                    + ". Keep both devices on the same Wi-Fi/LAN and check router client isolation.";

        } catch (Throwable error) {
            Log.e(
                    TAG,
                    "Offline LAN preflight failed -> "
                            + endpoint,
                    error
            );

            String message =
                    error.getMessage();

            return message == null
                    || message.trim().isEmpty()
                    ? "The TV could not open the phone's local video stream at "
                    + endpoint
                    + "."
                    : "The TV could not open the phone's local video stream at "
                    + endpoint
                    + ": "
                    + message.trim();

        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Throwable ignored) {
                }
            }

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private void closeServerSocket() {
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (Exception ignored) {
            }
            serverSocket = null;
        }
    }

    private JSONObject okResponse() {
        JSONObject out = new JSONObject();
        outPut(out, "status", StreamixRemoteProtocol.STATUS_OK);
        outPut(out, "protocol", StreamixRemoteProtocol.VERSION);
        return out;
    }

    private JSONObject errorResponse(String message) {
        JSONObject out = new JSONObject();
        outPut(out, "status", StreamixRemoteProtocol.STATUS_ERROR);
        outPut(out, "message", message == null ? "Remote TV request failed." : message);
        putDeviceIdentity(out);
        return out;
    }

    private void putDeviceIdentity(JSONObject out) {
        outPut(out, "device_id", StreamixRemotePairingStore.getLocalDeviceId(context));
        outPut(out, "device_name", StreamixRemotePairingStore.getTvDisplayName());
    }

    private static void outPut(JSONObject out, String key, Object value) {
        try {
            out.put(key, value);
        } catch (Exception ignored) {
        }
    }

    private void notifyPairingCode(final String code, final String controllerName) {
        final Listener current = listener;
        if (current == null) {
            return;
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Listener latest = listener;
                if (latest != null) {
                    latest.onPairingCode(code, controllerName);
                }
            }
        });
    }

    private void notifyCommand(final String command) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Listener latest = listener;
                if (latest != null) {
                    latest.onRemoteCommand(command);
                }
            }
        });
    }

    private void notifyPlay(final StreamixRemoteMedia media) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Listener latest = listener;
                if (latest != null) {
                    latest.onRemotePlay(media);
                }
            }
        });
    }

    private void notifyHostState(final boolean isRunning, final String message) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                Listener latest = listener;
                if (latest != null) {
                    latest.onHostStateChanged(isRunning, message);
                }
            }
        });
    }

    private static String safeMessage(Throwable error, String fallback) {
        if (error == null || error.getMessage() == null || error.getMessage().trim().isEmpty()) {
            return fallback;
        }
        return error.getMessage().trim();
    }
}
