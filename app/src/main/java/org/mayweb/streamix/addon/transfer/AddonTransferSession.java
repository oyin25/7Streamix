package org.mayweb.streamix.addon.transfer;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.addon.AddonStore;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Direct phone -> Android TV add-on transfer.
 *
 * No Streamix backend is involved. The TV exposes a short-lived LAN-only
 * receiver, the QR contains only its private LAN address plus a one-time token,
 * and the TV re-downloads/validates every provider manifest before saving it.
 */
public final class AddonTransferSession {

    private static final String TAG = "StreamixAddonTransfer";

    private static final int MAX_TRANSFER_BYTES = 256 * 1024;
    private static final int MAX_ADDONS = 20;
    private static final int MAX_MANIFEST_BYTES = 2 * 1024 * 1024;

    private static final int MANIFEST_CONNECT_TIMEOUT_MS = 12000;
    private static final int MANIFEST_READ_TIMEOUT_MS = 18000;
    private static final int PHONE_CONNECT_TIMEOUT_MS = 10000;
    private static final int PHONE_READ_TIMEOUT_MS = 30000;

    private static final long SESSION_TTL_MS = 5L * 60L * 1000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final SecureRandom RANDOM = new SecureRandom();

    private AddonTransferSession() {
    }

    public interface ReceiverListener {
        void onReady(Receiver receiver, String qrPayload, String localAddress, int port);
        void onTransferComplete(int added, int updated, int failed);
        void onError(String message);
    }

    public interface SendListener {
        void onSuccess(int added, int updated, int failed);
        void onError(String message);
    }

    public static final class Receiver {
        private final Context appContext;
        private final ReceiverListener listener;

        private volatile boolean closed;
        private volatile boolean completed;

        private ServerSocket serverSocket;
        private ExecutorService executor;
        private String token = "";
        private String encryptionSecret = "";
        private String host = "";
        private int port;
        private long expiresAt;

        private Receiver(Context context, ReceiverListener listener) {
            this.appContext = context.getApplicationContext();
            this.listener = listener;
        }

        public String getHost() {
            return host;
        }

        public int getPort() {
            return port;
        }

        public boolean isClosed() {
            return closed;
        }

        public void close() {
            closed = true;
            try {
                if (serverSocket != null) serverSocket.close();
            } catch (Exception ignored) {
            }
            serverSocket = null;

            if (executor != null) {
                executor.shutdownNow();
                executor = null;
            }
        }

        private void start() throws Exception {
            host = findBestLanIpv4();
            if (host.isEmpty()) {
                throw new Exception(
                        "TV has no usable local-network address. Connect the TV and phone to the same Wi-Fi or LAN."
                );
            }

            token = createToken(18);
            encryptionSecret = createToken(32);
            serverSocket = new ServerSocket(0);
            serverSocket.setReuseAddress(true);
            serverSocket.setSoTimeout(1000);
            port = serverSocket.getLocalPort();
            expiresAt = System.currentTimeMillis() + SESSION_TTL_MS;

            postReady(buildQrPayload(host, port, token, encryptionSecret));

            executor = Executors.newSingleThreadExecutor();
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    acceptLoop();
                }
            });
        }

        private void acceptLoop() {
            while (!closed && !completed) {
                if (System.currentTimeMillis() >= expiresAt) {
                    postError("Add-on transfer session expired. Open a new QR code and try again.");
                    close();
                    return;
                }

                Socket socket = null;
                try {
                    socket = serverSocket.accept();

                    if (socket.getInetAddress() == null || !isPrivateLanAddress(socket.getInetAddress())) {
                        writeHttpJson(socket, 403,
                                errorJson("Only devices on the same local network can transfer add-ons."));
                        continue;
                    }

                    handleSocket(socket);

                } catch (SocketTimeoutException ignored) {
                    // Used only to periodically check close/expiry.
                } catch (Exception error) {
                    if (!closed && !completed) {
                        Log.w(TAG, "Receiver error", error);
                        postError(safeMessage(error, "Unable to receive add-ons from the phone."));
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
        }

        private void handleSocket(Socket socket) throws Exception {
            socket.setSoTimeout(PHONE_READ_TIMEOUT_MS);
            InputStream input = socket.getInputStream();

            String requestLine = readAsciiLine(input, 4096);
            if (requestLine == null || !requestLine.startsWith("POST ")) {
                writeHttpJson(socket, 405, errorJson("POST required."));
                return;
            }

            String[] requestParts = requestLine.split(" ");
            String path = requestParts.length > 1 ? requestParts[1] : "";
            if (!"/addons".equals(path)) {
                writeHttpJson(socket, 404, errorJson("Unknown transfer path."));
                return;
            }

            int contentLength = -1;
            String requestToken = "";

            while (true) {
                String line = readAsciiLine(input, 8192);
                if (line == null || line.length() == 0) break;

                int colon = line.indexOf(':');
                if (colon <= 0) continue;

                String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
                String value = line.substring(colon + 1).trim();

                if ("content-length".equals(name)) {
                    try {
                        contentLength = Integer.parseInt(value);
                    } catch (Exception ignored) {
                        contentLength = -1;
                    }
                } else if ("x-streamix-transfer-token".equals(name)) {
                    requestToken = value;
                }
            }

            if (!constantTimeEquals(token, requestToken)) {
                writeHttpJson(socket, 401, errorJson("Invalid transfer token."));
                return;
            }

            if (contentLength <= 0 || contentLength > MAX_TRANSFER_BYTES) {
                writeHttpJson(socket, 413, errorJson("Transfer payload is missing or too large."));
                return;
            }

            byte[] bodyBytes = readExactly(input, contentLength);
            JSONObject encryptedEnvelope =
                    new JSONObject(new String(bodyBytes, "UTF-8"));

            String plainJson = decryptPayload(
                    encryptionSecret,
                    encryptedEnvelope
            );

            JSONObject root = new JSONObject(plainJson);
            JSONArray addons = root.optJSONArray("addons");

            if (addons == null || addons.length() == 0) {
                writeHttpJson(socket, 400,
                        errorJson("The phone has no streaming add-ons to transfer."));
                return;
            }

            Plan plan = prepare(appContext, addons);
            ApplyResult applied = apply(appContext, plan, true);

            int added = applied.added;
            int updated = applied.updated;
            int failed = applied.failed;

            if (added + updated <= 0) {
                writeHttpJson(
                        socket,
                        400,
                        errorJson("None of the transferred add-ons passed TV verification.")
                );
                postError("The phone connected, but none of its add-ons passed TV verification.");
                return;
            }

            JSONObject response = new JSONObject();
            response.put("ok", true);
            response.put("added", added);
            response.put("updated", updated);
            response.put("failed", failed);
            writeHttpJson(socket, 200, response);

            if (added + updated > 0) {
                completed = true;
                final int finalAdded = added;
                final int finalUpdated = updated;
                final int finalFailed = failed;

                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (listener != null) {
                            listener.onTransferComplete(finalAdded, finalUpdated, finalFailed);
                        }
                    }
                });
                close();
            }
        }

        private void postReady(final String payload) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    if (!closed && listener != null) {
                        listener.onReady(Receiver.this, payload, host, port);
                    }
                }
            });
        }

        private void postError(final String message) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    if (listener != null) listener.onError(message);
                }
            });
        }
    }

    public static Receiver startReceiver(Context context, ReceiverListener listener) {
        if (context == null) {
            if (listener != null) listener.onError("TV context is unavailable.");
            return null;
        }

        final Receiver receiver = new Receiver(context, listener);
        Thread starter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    receiver.start();
                } catch (Exception error) {
                    receiver.postError(safeMessage(error, "Unable to start TV add-on transfer."));
                    receiver.close();
                }
            }
        });
        starter.setName("StreamixAddonTransferReceiverStart");
        starter.start();
        return receiver;
    }

    public static void sendFromPhone(
            final Context context,
            final String qrPayload,
            final SendListener listener
    ) {
        sendFromPhone(context, qrPayload, null, listener);
    }

    /**
     * @param onlyUrls manifest URLs to send, or null for every provider.
     */
    public static void sendFromPhone(
            final Context context,
            final String qrPayload,
            final Collection<String> onlyUrls,
            final SendListener listener
    ) {
        if (context == null) {
            if (listener != null) listener.onError("Phone context is unavailable.");
            return;
        }

        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    Endpoint endpoint = parseQrPayload(qrPayload);
                    if (endpoint == null) {
                        throw new Exception("This QR code is not a Streamix add-on transfer code.");
                    }

                    JSONArray addons = buildTransferAddonArray(context, onlyUrls);
                    if (addons.length() == 0) {
                        throw new Exception("There are no streaming add-ons installed on this phone.");
                    }

                    JSONObject body = new JSONObject();
                    body.put("version", 1);
                    body.put("addons", addons);

                    JSONObject encryptedEnvelope = encryptPayload(
                            endpoint.encryptionSecret,
                            body.toString()
                    );

                    byte[] payload = encryptedEnvelope.toString().getBytes("UTF-8");

                    URL url = new URL(
                            "http://" + endpoint.host + ":" + endpoint.port + "/addons"
                    );
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setRequestMethod("POST");
                    connection.setConnectTimeout(PHONE_CONNECT_TIMEOUT_MS);
                    connection.setReadTimeout(PHONE_READ_TIMEOUT_MS);
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    connection.setRequestProperty("X-Streamix-Transfer-Token", endpoint.token);
                    connection.setRequestProperty("Connection", "close");
                    connection.setFixedLengthStreamingMode(payload.length);

                    OutputStream output = connection.getOutputStream();
                    output.write(payload);
                    output.flush();
                    output.close();

                    int code = connection.getResponseCode();
                    InputStream input = (code >= 200 && code < 300)
                            ? connection.getInputStream()
                            : connection.getErrorStream();

                    String responseText = readTextLimited(input, MAX_TRANSFER_BYTES);
                    JSONObject response = responseText.isEmpty()
                            ? new JSONObject()
                            : new JSONObject(responseText);

                    if (code < 200 || code >= 300 || !response.optBoolean("ok", false)) {
                        throw new Exception(
                                response.optString("error", "TV returned HTTP " + code)
                        );
                    }

                    final int added = response.optInt("added", 0);
                    final int updated = response.optInt("updated", 0);
                    final int failed = response.optInt("failed", 0);

                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) listener.onSuccess(added, updated, failed);
                        }
                    });

                } catch (final Exception error) {
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) {
                                listener.onError(
                                        safeMessage(error, "Unable to transfer add-ons to this TV.")
                                );
                            }
                        }
                    });
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        });
        worker.setName("StreamixAddonTransferSender");
        worker.start();
    }

    public static int countTransferable(Context context) {
        return buildTransferAddonArray(context).length();
    }

    public static boolean hasEnabledAddons(Context context) {
        JSONArray all = AddonStore.getAll(context);
        for (int i = 0; i < all.length(); i++) {
            JSONObject entry = all.optJSONObject(i);
            if (entry != null
                    && entry.optJSONObject("manifest") != null
                    && !TextUtils.isEmpty(entry.optString("manifestUrl", ""))
                    && entry.optBoolean("enabled", true)) {
                return true;
            }
        }
        return false;
    }

    private static JSONArray buildTransferAddonArray(Context context) {
        return buildTransferAddonArray(context, null);
    }

    private static JSONArray buildTransferAddonArray(
            Context context,
            Collection<String> onlyUrls
    ) {
        JSONArray out = new JSONArray();
        JSONArray all = AddonStore.getAll(context);

        ArrayList<String> onlyKeys = null;
        if (onlyUrls != null) {
            onlyKeys = new ArrayList<String>();
            for (String wanted : onlyUrls) {
                onlyKeys.add(urlKey(wanted));
            }
        }

        for (int i = 0; i < all.length(); i++) {
            JSONObject entry = all.optJSONObject(i);
            if (entry == null || entry.optJSONObject("manifest") == null) continue;

            String url = entry.optString("manifestUrl", "").trim();
            if (url.isEmpty()) continue;

            if (onlyKeys != null && !onlyKeys.contains(urlKey(url))) continue;

            try {
                JSONObject item = new JSONObject();
                item.put("manifestUrl", url);
                item.put("enabled", entry.optBoolean("enabled", true));
                out.put(item);
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    public static boolean isAddonTransferQr(String raw) {
        return parseQrPayload(raw) != null;
    }

    private static String buildQrPayload(
            String host,
            int port,
            String token,
            String encryptionSecret
    ) {
        return "streamix://addon-transfer"
                + "?host=" + Uri.encode(host)
                + "&port=" + port
                + "&token=" + Uri.encode(token)
                + "&key=" + Uri.encode(encryptionSecret)
                + "&v=1";
    }

    private static Endpoint parseQrPayload(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;

        try {
            Uri uri = Uri.parse(raw.trim());
            if (!"streamix".equalsIgnoreCase(uri.getScheme())
                    || !"addon-transfer".equalsIgnoreCase(uri.getHost())) {
                return null;
            }

            String host = safe(uri.getQueryParameter("host"));
            String token = safe(uri.getQueryParameter("token"));
            String encryptionSecret = safe(uri.getQueryParameter("key"));
            int port;
            try {
                port = Integer.parseInt(safe(uri.getQueryParameter("port")));
            } catch (Exception ignored) {
                return null;
            }

            if (host.isEmpty()
                    || token.length() < 24
                    || encryptionSecret.length() < 48
                    || port <= 0
                    || port > 65535
                    || !isPrivateIpv4Literal(host)) {
                return null;
            }

            Endpoint endpoint = new Endpoint();
            endpoint.host = host;
            endpoint.port = port;
            endpoint.token = token;
            endpoint.encryptionSecret = encryptionSecret;
            return endpoint;

        } catch (Exception ignored) {
            return null;
        }
    }

    private static final class Endpoint {
        String host = "";
        int port;
        String token = "";
        String encryptionSecret = "";
    }

    // The provider URLs may contain private/debrid configuration tokens.
    // Encrypt the LAN transfer so those URLs never travel as clear-text HTTP.
    private static JSONObject encryptPayload(String secret, String plainText)
            throws Exception {
        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                Cipher.ENCRYPT_MODE,
                buildAesKey(secret),
                new GCMParameterSpec(128, iv)
        );

        byte[] encrypted = cipher.doFinal(plainText.getBytes("UTF-8"));

        JSONObject envelope = new JSONObject();
        envelope.put("v", 1);
        envelope.put("iv", Base64.encodeToString(iv, Base64.NO_WRAP));
        envelope.put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP));
        return envelope;
    }

    private static String decryptPayload(String secret, JSONObject envelope)
            throws Exception {
        String ivText = envelope.optString("iv", "");
        String dataText = envelope.optString("data", "");
        if (ivText.isEmpty() || dataText.isEmpty()) {
            throw new Exception("Encrypted transfer payload is incomplete.");
        }

        byte[] iv = Base64.decode(ivText, Base64.DEFAULT);
        byte[] encrypted = Base64.decode(dataText, Base64.DEFAULT);
        if (iv.length != 12 || encrypted.length == 0) {
            throw new Exception("Encrypted transfer payload is invalid.");
        }

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                Cipher.DECRYPT_MODE,
                buildAesKey(secret),
                new GCMParameterSpec(128, iv)
        );

        return new String(cipher.doFinal(encrypted), "UTF-8");
    }

    private static SecretKeySpec buildAesKey(String secret) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] key = digest.digest(safe(secret).getBytes("UTF-8"));
        return new SecretKeySpec(key, "AES");
    }

    // =====================================================================
    // Shared add-on handling
    //
    // Used by both ways of getting add-ons onto a TV:
    //   * the QR code transfer (receiver above)
    //   * the paired Remote TV transfer (TV_ADDONS_* requests)
    //
    // Either way the TV never trusts what the phone says about a provider.
    // It downloads every manifest itself and only keeps what validates.
    // =====================================================================

    public static final int KIND_NEW = 0;
    public static final int KIND_UPDATE = 1;
    public static final int KIND_SAME = 2;

    private static final long PREPARE_DEADLINE_MS = 25000L;

    /** One verified provider, ready to be saved. */
    public static final class PlanItem {
        public final String manifestUrl;
        public final boolean enabled;
        public final JSONObject manifest;
        public final int kind;
        public final String id;
        public final String name;
        public final String version;
        public final String host;

        PlanItem(String manifestUrl, boolean enabled, JSONObject manifest, int kind) {
            this.manifestUrl = manifestUrl;
            this.enabled = enabled;
            this.manifest = manifest;
            this.kind = kind;
            this.id = manifest.optString("id", "").trim();
            this.name = manifest.optString("name", "").trim();
            this.version = manifest.optString("version", "").trim();
            this.host = hostOf(manifestUrl);
        }
    }

    /** What would change on this device if the request were accepted. */
    public static final class Plan {
        public final ArrayList<PlanItem> items = new ArrayList<PlanItem>();
        public int failed;
        public String firstFailure = "";

        void fail(String reason) {
            failed++;
            if (firstFailure.isEmpty() && reason != null) {
                firstFailure = reason.trim();
            }
        }

        /** Providers that actually change something. */
        public int pendingCount() {
            int count = 0;
            for (PlanItem item : items) {
                if (item.kind != KIND_SAME) count++;
            }
            return count;
        }
    }

    public static final class ApplyResult {
        public int added;
        public int updated;
        public int failed;
    }

    /**
     * Downloads and validates every requested manifest (in parallel, so a
     * slow provider does not hold up the rest) and works out what is new,
     * what updates an existing provider and what the device already has.
     *
     * Blocking. Call from a worker thread.
     */
    public static Plan prepare(Context context, JSONArray requested) {
        final Context appContext = context.getApplicationContext();
        final Plan plan = new Plan();

        if (requested == null) return plan;

        ArrayList<String> urls = new ArrayList<String>();
        ArrayList<Boolean> enabledFlags = new ArrayList<Boolean>();

        int count = Math.min(requested.length(), MAX_ADDONS);
        for (int i = 0; i < count; i++) {
            JSONObject item = requested.optJSONObject(i);
            if (item == null) {
                plan.fail("Invalid add-on entry.");
                continue;
            }

            String raw = item.optString(
                    "manifestUrl",
                    item.optString("manifest_url", "")
            );

            String url;
            try {
                url = normalizeManifestUrl(raw);
            } catch (Exception invalidUrl) {
                plan.fail(safeMessage(invalidUrl, "Unsupported add-on URL."));
                continue;
            }

            if (url.isEmpty()) {
                plan.fail("Add-on URL is missing.");
                continue;
            }

            if (urls.contains(url)) continue;

            urls.add(url);
            enabledFlags.add(Boolean.valueOf(item.optBoolean("enabled", true)));
        }

        if (urls.isEmpty()) return plan;

        ExecutorService pool = Executors.newFixedThreadPool(
                Math.max(1, Math.min(4, urls.size()))
        );

        try {
            ArrayList<Future<JSONObject>> futures = new ArrayList<Future<JSONObject>>();
            for (final String url : urls) {
                futures.add(pool.submit(new Callable<JSONObject>() {
                    @Override
                    public JSONObject call() throws Exception {
                        return fetchAndValidateManifest(url);
                    }
                }));
            }

            long deadline = System.currentTimeMillis() + PREPARE_DEADLINE_MS;

            for (int i = 0; i < futures.size(); i++) {
                String url = urls.get(i);
                Future<JSONObject> future = futures.get(i);

                try {
                    long wait = Math.max(1L, deadline - System.currentTimeMillis());
                    JSONObject manifest = future.get(wait, TimeUnit.MILLISECONDS);

                    plan.items.add(classify(
                            appContext,
                            url,
                            enabledFlags.get(i).booleanValue(),
                            manifest
                    ));

                } catch (Exception error) {
                    future.cancel(true);
                    Throwable cause = error.getCause() != null ? error.getCause() : error;
                    plan.fail(safeMessage(cause, "Provider verification failed."));
                    Log.w(TAG, "Provider verification failed: " + url, cause);
                }
            }
        } finally {
            pool.shutdownNow();
        }

        return plan;
    }

    private static PlanItem classify(
            Context context,
            String url,
            boolean enabled,
            JSONObject manifest
    ) {
        JSONObject byUrl = AddonStore.findByManifestUrl(context, url);
        JSONObject byId = AddonStore.findByAddonId(context, manifest.optString("id", ""));
        JSONObject existing = byUrl != null ? byUrl : byId;

        int kind;
        if (existing == null) {
            kind = KIND_NEW;
        } else {
            JSONObject existingManifest = existing.optJSONObject("manifest");
            String oldVersion = existingManifest == null
                    ? ""
                    : existingManifest.optString("version", "").trim();
            String newVersion = manifest.optString("version", "").trim();

            boolean identical = byUrl != null
                    && existing.optBoolean("enabled", true) == enabled
                    && oldVersion.equals(newVersion);

            kind = identical ? KIND_SAME : KIND_UPDATE;
        }

        return new PlanItem(url, enabled, manifest, kind);
    }

    /**
     * Saves a verified plan.
     *
     * @param includeUnchanged QR transfer re-saves everything (it has always
     *                         counted those as "updated"); the paired TV flow
     *                         skips providers that would not change anything.
     */
    public static ApplyResult apply(Context context, Plan plan, boolean includeUnchanged) {
        Context appContext = context.getApplicationContext();
        ApplyResult result = new ApplyResult();
        result.failed = plan.failed;

        for (PlanItem item : plan.items) {
            if (item.kind == KIND_SAME && !includeUnchanged) continue;

            if (!AddonStore.save(appContext, item.manifestUrl, item.manifest)) {
                result.failed++;
                continue;
            }

            AddonStore.setEnabled(appContext, item.manifestUrl, item.enabled);

            if (item.kind == KIND_NEW) result.added++;
            else result.updated++;
        }

        return result;
    }

    // ---- what this device has, described without its private URLs ----

    /**
     * Stable key for a provider that does not reveal its URL.
     *
     * Provider URLs often embed private configuration (debrid tokens), so
     * the TV never sends them back to the phone. Both devices compare this
     * key instead.
     */
    public static String urlKey(String manifestUrl) {
        String value = safe(manifestUrl);

        try {
            value = normalizeManifestUrl(value);
        } catch (Exception ignored) {
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.toLowerCase(Locale.US).getBytes("UTF-8"));

            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 16; i++) {
                out.append(String.format(Locale.US, "%02x", hash[i] & 0xff));
            }
            return out.toString();
        } catch (Exception impossible) {
            return "";
        }
    }

    /** The installed providers, exactly as they are right now. */
    public static JSONArray describeInstalled(Context context) {
        JSONArray out = new JSONArray();
        JSONArray all = AddonStore.getAll(context);

        for (int i = 0; i < all.length(); i++) {
            JSONObject entry = all.optJSONObject(i);
            if (entry == null) continue;

            JSONObject manifest = entry.optJSONObject("manifest");
            String url = entry.optString("manifestUrl", "").trim();
            if (manifest == null || url.isEmpty()) continue;

            try {
                JSONObject item = new JSONObject();
                item.put("id", manifest.optString("id", "").trim());
                item.put("name", manifest.optString("name", "").trim());
                item.put("version", manifest.optString("version", "").trim());
                item.put("host", hostOf(url));
                item.put("enabled", entry.optBoolean("enabled", true));
                item.put("url_key", urlKey(url));
                out.put(item);
            } catch (Exception ignored) {
            }
        }

        return out;
    }

    public static boolean removeByKey(Context context, String key) {
        String url = findStoredUrl(context, key);
        return !url.isEmpty() && AddonStore.remove(context, url);
    }

    public static boolean setEnabledByKey(Context context, String key, boolean enabled) {
        String url = findStoredUrl(context, key);
        return !url.isEmpty() && AddonStore.setEnabled(context, url, enabled);
    }

    private static String findStoredUrl(Context context, String key) {
        String wanted = safe(key);
        if (wanted.isEmpty()) return "";

        JSONArray all = AddonStore.getAll(context);
        for (int i = 0; i < all.length(); i++) {
            JSONObject entry = all.optJSONObject(i);
            if (entry == null) continue;

            String url = entry.optString("manifestUrl", "").trim();
            if (!url.isEmpty() && wanted.equals(urlKey(url))) {
                return url;
            }
        }
        return "";
    }

    private static String hostOf(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return host == null ? "" : host;
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String normalizeManifestUrl(String raw) throws Exception {
        String value = safe(raw);
        if (value.isEmpty()) return "";

        if (value.regionMatches(true, 0, "stremio://", 0, "stremio://".length())) {
            value = "https://" + value.substring("stremio://".length());
        } else if (!value.regionMatches(true, 0, "https://", 0, "https://".length())
                && !value.regionMatches(true, 0, "http://", 0, "http://".length())) {
            throw new Exception("Unsupported add-on URL.");
        }

        Uri uri = Uri.parse(value);
        String host = uri.getHost();
        if (host == null || host.trim().isEmpty()) {
            throw new Exception("Add-on URL has no host.");
        }

        String lower = value.toLowerCase(Locale.US);
        if (!lower.endsWith("/manifest.json") && !lower.endsWith("manifest.json")) {
            if (!value.endsWith("/")) value += "/";
            value += "manifest.json";
        }
        return value;
    }

    private static JSONObject fetchAndValidateManifest(String manifestUrl) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(manifestUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(MANIFEST_CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(MANIFEST_READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "Streamix-Addon-Transfer/1.0");

            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("Provider returned HTTP " + code + ".");
            }

            String json = readTextLimited(connection.getInputStream(), MAX_MANIFEST_BYTES);
            JSONObject manifest = new JSONObject(json);
            validateManifest(manifest);
            return manifest;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void validateManifest(JSONObject manifest) throws Exception {
        if (manifest == null) throw new Exception("Provider returned an empty manifest.");

        String id = manifest.optString("id", "").trim();
        String name = manifest.optString("name", "").trim();
        if (id.isEmpty() || name.isEmpty()) {
            throw new Exception("Invalid Stremio provider manifest.");
        }

        JSONArray resources = manifest.optJSONArray("resources");
        boolean hasStream = false;

        if (resources != null) {
            for (int i = 0; i < resources.length(); i++) {
                Object item = resources.opt(i);
                if (item instanceof String
                        && "stream".equalsIgnoreCase(String.valueOf(item))) {
                    hasStream = true;
                    break;
                }
                if (item instanceof JSONObject
                        && "stream".equalsIgnoreCase(
                        ((JSONObject) item).optString("name", "")
                )) {
                    hasStream = true;
                    break;
                }
            }
        }

        if (!hasStream) {
            throw new Exception("This provider does not expose playback streams.");
        }
    }

    private static String findBestLanIpv4() throws Exception {
        Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
        if (all == null) return "";

        String fallback = "";
        for (NetworkInterface network : Collections.list(all)) {
            try {
                if (!network.isUp() || network.isLoopback()) continue;
            } catch (Exception ignored) {
                continue;
            }

            String name = safe(network.getName()).toLowerCase(Locale.US);
            Enumeration<InetAddress> addresses = network.getInetAddresses();
            if (addresses == null) continue;

            for (InetAddress address : Collections.list(addresses)) {
                if (!(address instanceof Inet4Address)
                        || address.isLoopbackAddress()
                        || !address.isSiteLocalAddress()) {
                    continue;
                }

                String value = address.getHostAddress();
                if (name.startsWith("wlan")
                        || name.startsWith("wifi")
                        || name.startsWith("eth")) {
                    return value;
                }
                if (fallback.isEmpty()) fallback = value;
            }
        }
        return fallback;
    }

    private static boolean isPrivateLanAddress(InetAddress address) {
        return address instanceof Inet4Address && address.isSiteLocalAddress();
    }

    private static boolean isPrivateIpv4Literal(String host) {
        try {
            InetAddress address = InetAddress.getByName(host);
            return address instanceof Inet4Address && address.isSiteLocalAddress();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String createToken(int byteCount) {
        byte[] bytes = new byte[Math.max(16, byteCount)];
        RANDOM.nextBytes(bytes);
        StringBuilder out = new StringBuilder();
        for (byte value : bytes) {
            out.append(String.format(Locale.US, "%02x", value & 0xff));
        }
        return out.toString();
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        byte[] a;
        byte[] b;
        try {
            a = safe(expected).getBytes("UTF-8");
            b = safe(actual).getBytes("UTF-8");
        } catch (Exception impossible) {
            return false;
        }

        if (a.length != b.length) return false;
        int diff = 0;
        for (int i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
        return diff == 0;
    }

    private static String readAsciiLine(InputStream input, int maxBytes) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int previous = -1;

        while (buffer.size() < maxBytes) {
            int value = input.read();
            if (value < 0) {
                if (buffer.size() == 0) return null;
                break;
            }

            if (previous == '\r' && value == '\n') {
                byte[] raw = buffer.toByteArray();
                int length = Math.max(0, raw.length - 1);
                return new String(raw, 0, length, "US-ASCII");
            }

            buffer.write(value);
            previous = value;
        }

        if (buffer.size() >= maxBytes) throw new Exception("HTTP header line is too large.");
        return new String(buffer.toByteArray(), "US-ASCII");
    }

    private static byte[] readExactly(InputStream input, int length) throws Exception {
        byte[] out = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = input.read(out, offset, length - offset);
            if (read < 0) throw new Exception("Phone disconnected before transfer completed.");
            offset += read;
        }
        return out;
    }

    private static String readTextLimited(InputStream input, int maxBytes) throws Exception {
        if (input == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;

        try {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                total += read;
                if (total > maxBytes) throw new Exception("Response is unexpectedly large.");
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), "UTF-8");
        } finally {
            try {
                input.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void writeHttpJson(Socket socket, int status, JSONObject body) throws Exception {
        byte[] payload = body.toString().getBytes("UTF-8");
        String reason;
        switch (status) {
            case 200: reason = "OK"; break;
            case 400: reason = "Bad Request"; break;
            case 401: reason = "Unauthorized"; break;
            case 403: reason = "Forbidden"; break;
            case 404: reason = "Not Found"; break;
            case 405: reason = "Method Not Allowed"; break;
            case 413: reason = "Payload Too Large"; break;
            default: reason = "Error"; break;
        }

        String headers =
                "HTTP/1.1 " + status + " " + reason + "\r\n"
                        + "Content-Type: application/json; charset=utf-8\r\n"
                        + "Content-Length: " + payload.length + "\r\n"
                        + "Connection: close\r\n"
                        + "Cache-Control: no-store\r\n\r\n";

        OutputStream output = socket.getOutputStream();
        output.write(headers.getBytes("US-ASCII"));
        output.write(payload);
        output.flush();
    }

    private static JSONObject errorJson(String message) {
        JSONObject root = new JSONObject();
        try {
            root.put("ok", false);
            root.put("error", safe(message));
        } catch (Exception ignored) {
        }
        return root;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String safeMessage(Throwable error, String fallback) {
        if (error == null || error.getMessage() == null || error.getMessage().trim().isEmpty()) {
            return fallback;
        }
        return error.getMessage().trim();
    }
}
