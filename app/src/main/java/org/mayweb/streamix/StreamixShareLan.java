package org.mayweb.streamix;

import android.content.Context;
import android.net.DhcpInfo;
import android.net.Network;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InterfaceAddress;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Streamix Share v1 LAN transport.
 *
 * Backend authorizes the share. This class moves bytes only across the LAN.
 * QR mode carries a short-lived endpoint directly. Manual 8-digit code mode
 * uses UDP discovery; the discovery response is AES-GCM encrypted with a key
 * derived from the pairing code + share UUID so endpoint secrets are not sent
 * as plaintext broadcasts.
 */
public final class StreamixShareLan {

    public static final int DISCOVERY_PORT = 39573;
    private static final int SOCKET_TIMEOUT_MS = 30000;
    private static final int DISCOVERY_TIMEOUT_MS = 10000;
    /**
     * QR / link format. An https App Link opens straight into Streamix when the phone's normal
     * camera scans the QR (and falls back to a web page if the app is missing). All secrets sit
     * in the URL fragment (#...), which browsers never send to the server.
     * Set to false to keep the old streamix://share?... format.
     */
    static final boolean QR_USE_HTTPS_LINK = true;
    public static final String QR_LINK_BASE = "https://api.streamix-app.online/app/share";
    private static final int REQUEST_TIMEOUT_MS = 10000;
    private static final int ACK_TIMEOUT_MS = 60000;
    private static final int STALL_TIMEOUT_MS = 45000;
    /** Sender gives up on a receiver that accepts no data for this long (tunable for tests). */
    static volatile int stallTimeoutMs = STALL_TIMEOUT_MS;
    private static final int BUFFER_SIZE = 128 * 1024;
    private static final int TRANSFER_VERSION = 2;
    private static final int TRANSFER_CHUNK_SIZE = 1024 * 1024;
    private static final int GCM_TAG_BYTES = 16;
    private static final int NONCE_PREFIX_BYTES = 4;
    private static final long LEGACY_GCM_MAX_BYTES = 32L * 1024L * 1024L;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private StreamixShareLan() {}

    public interface SenderListener {
        void onReady(Sender sender, String qrPayload);
        void onReceiverConnected();
        void onProgress(long sent, long total);
        void onCompleted();
        void onError(String message);
    }

    public interface ReceiveListener {
        void onProgress(long received, long total);
        void onCompleted(File file, long bytes, String sha256);
        void onError(String message);
    }

    public interface DiscoveryListener {
        void onFound(Endpoint endpoint);
        void onError(String message);
    }

    public static final class Endpoint {
        public String shareId = "";
        public String host = "";
        public int port = 0;
        public String lanToken = "";
        public String lanKey = "";
        public String pairingCode = "";
        public String pairingToken = "";
        /** Optional: sender's hotspot credentials (QR hotspot mode). */
        public String hotspotSsid = "";
        public String hotspotPass = "";
        public String hotspotSec = "";
    }

    public static final class Sender {
        private final File file;
        private final String shareId;
        private final String pairingCode;
        private final String pairingToken;
        private final String expectedSha256;
        private final String hotspotSsid;
        private final String hotspotPass;
        private final String hotspotSec;
        private final String hostHint;
        private final SenderListener listener;
        private volatile boolean closed;
        private volatile boolean finished;
        private volatile ServerSocket serverSocket;
        private volatile DatagramSocket discoverySocket;
        private volatile Socket activeSocket;
        private Thread serverThread;
        private Thread discoveryThread;
        private String host = "";
        private int port;
        private String lanToken = "";
        private String lanKey = "";

        private Sender(File file, String shareId, String pairingCode,
                       String pairingToken, String expectedSha256,
                       String hotspotSsid, String hotspotPass, String hotspotSec,
                       String hostHint, SenderListener listener) {
            this.file = file;
            this.shareId = safe(shareId);
            this.pairingCode = safe(pairingCode);
            this.pairingToken = safe(pairingToken);
            this.expectedSha256 = safe(expectedSha256).toLowerCase(Locale.US);
            this.hotspotSsid = safe(hotspotSsid);
            this.hotspotPass = safe(hotspotPass);
            this.hotspotSec = safe(hotspotSec);
            this.hostHint = safe(hostHint);
            this.listener = listener;
        }

        public String getHost() { return host; }
        public int getPort() { return port; }
        public String getQrPayload() {
            return buildQrPayload(this);
        }

        public void close() {
            closed = true;
            closeTransport();
            closeQuietly(activeSocket);
            activeSocket = null;
        }

        /** Stops accepting new connections (server + discovery) but leaves a running transfer alone. */
        private void closeTransport() {
            ServerSocket s = serverSocket;
            DatagramSocket d = discoverySocket;
            try { if (s != null) s.close(); } catch (Exception ignored) {}
            try { if (d != null) d.close(); } catch (Exception ignored) {}
        }

        private void start() throws Exception {
            if (file == null || !file.isFile() || !file.canRead() || file.length() <= 0L) {
                throw new Exception("Downloaded file is unavailable.");
            }
            if (shareId.isEmpty() || pairingCode.length() != 8) {
                throw new Exception("Share session is incomplete.");
            }

            host = hostHint.isEmpty() ? findBestLanIpv4() : hostHint;
            if (host.isEmpty()) throw new Exception("Connect both devices to the same Wi-Fi or hotspot.");

            lanToken = createToken(24);
            lanKey = createToken(32);

            ServerSocket server = new ServerSocket(0);
            server.setSoTimeout(1000);
            serverSocket = server;
            port = server.getLocalPort();

            // UDP discovery is only needed for manual-code mode. QR and hotspot
            // mode must keep working even if the discovery port is unavailable.
            try { startDiscoveryResponder(); } catch (Throwable ignored) {}

            serverThread = new Thread(new Runnable() {
                @Override public void run() { acceptLoop(); }
            }, "StreamixShareSender");
            serverThread.start();

            post(new Runnable() {
                @Override public void run() {
                    if (listener != null && !closed) listener.onReady(Sender.this, getQrPayload());
                }
            });
        }

        /*
         * The accept thread only accepts. Every connection is served on its own
         * thread, so a dead/stalled transfer can never block the receiver's
         * retry (the old design served the file on the accept thread: a retry
         * was accepted by the OS but never answered until the dead transfer
         * timed out, which looked like "both devices stuck").
         */
        private void acceptLoop() {
            while (!closed && !finished) {
                Socket socket = null;
                try {
                    socket = serverSocket.accept();
                    if (socket.getInetAddress() == null || !isPrivateLanAddress(socket.getInetAddress())) {
                        writeHttpError(socket, 403, "LAN only");
                        continue;
                    }
                    final Socket accepted = socket;
                    socket = null; // ownership moves to the worker thread
                    Thread worker = new Thread(new Runnable() {
                        @Override public void run() { serveConnection(accepted); }
                    }, "StreamixShareSenderXfer");
                    worker.setDaemon(true);
                    worker.start();
                } catch (SocketTimeoutException ignored) {
                } catch (final Throwable error) {
                    if (!closed && !finished) postError(friendlyTransportError(error));
                } finally {
                    if (socket != null) closeQuietly(socket);
                }
            }
        }

        private void serveConnection(Socket socket) {
            try {
                handleTransfer(socket);
            } catch (final Throwable error) {
                // Only the current, authenticated transfer may report errors.
                // A transfer we replaced on purpose (or a stray probe) stays silent.
                if (!closed && !finished && isCurrent(socket)) {
                    postError(friendlyTransportError(error));
                }
            } finally {
                closeQuietly(socket);
                synchronized (this) {
                    if (activeSocket == socket) activeSocket = null;
                }
            }
        }

        private void claimTransfer(Socket socket) {
            Socket previous;
            synchronized (this) {
                previous = activeSocket;
                activeSocket = socket;
            }
            // The receiver is retrying, so its previous connection is dead or stuck.
            if (previous != null && previous != socket) closeQuietly(previous);
        }

        private boolean isCurrent(Socket socket) {
            return activeSocket == socket;
        }

        private void postIfCurrent(Socket socket, Runnable runnable) {
            if (isCurrent(socket)) post(runnable);
        }

        private void handleTransfer(final Socket socket) throws Exception {
            socket.setSoTimeout(REQUEST_TIMEOUT_MS);
            InputStream input = new BufferedInputStream(socket.getInputStream(), 8192);

            String request = readAsciiLine(input, 8192);
            if (request == null || !request.startsWith("GET /file ")) {
                writeHttpError(socket, 404, "Unknown path");
                return;
            }

            String requestToken = "";
            String requestShareId = "";
            long requestedStart = 0L;

            while (true) {
                String line = readAsciiLine(input, 8192);
                if (line == null || line.isEmpty()) break;
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
                String value = line.substring(colon + 1).trim();
                if ("x-streamix-lan-token".equals(name)) {
                    requestToken = value;
                } else if ("x-streamix-share-id".equals(name)) {
                    requestShareId = value;
                } else if ("x-streamix-start-chunk".equals(name)) {
                    try { requestedStart = Long.parseLong(value); } catch (Exception ignored) { requestedStart = 0L; }
                }
            }

            if (!constantTimeEquals(lanToken, requestToken) || !constantTimeEquals(shareId, requestShareId)) {
                writeHttpError(socket, 401, "Invalid share transport credential");
                return;
            }

            claimTransfer(socket);
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);

            postIfCurrent(socket, new Runnable() {
                @Override public void run() {
                    if (listener != null && !closed) listener.onReceiverConnected();
                }
            });

            /*
             * Transport v2: independent 1 MiB AES-GCM records (bounded RAM).
             * The receiver may resume at a record boundary (X-Streamix-Start-Chunk),
             * so an interrupted multi-GB transfer does not restart from zero.
             */
            final long total = file.length();
            final long chunkCount = (total + TRANSFER_CHUNK_SIZE - 1L) / TRANSFER_CHUNK_SIZE;
            final long startChunk = (requestedStart > 0L && requestedStart < chunkCount) ? requestedStart : 0L;
            final long offset = startChunk * (long) TRANSFER_CHUNK_SIZE;
            long encryptedLength = (total - offset) + ((chunkCount - startChunk) * GCM_TAG_BYTES);

            byte[] noncePrefix = new byte[NONCE_PREFIX_BYTES];
            RANDOM.nextBytes(noncePrefix);

            String headers =
                    "HTTP/1.1 200 OK\r\n"
                            + "Content-Type: application/octet-stream\r\n"
                            + "Content-Length: " + encryptedLength + "\r\n"
                            + "X-Streamix-Transfer-Version: " + TRANSFER_VERSION + "\r\n"
                            + "X-Streamix-Chunk-Size: " + TRANSFER_CHUNK_SIZE + "\r\n"
                            + "X-Streamix-Start-Chunk: " + startChunk + "\r\n"
                            + "X-Streamix-Nonce-Prefix: " + Base64.encodeToString(noncePrefix, Base64.NO_WRAP) + "\r\n"
                            + "X-Streamix-Plain-Length: " + total + "\r\n"
                            + "X-Streamix-Sha256: " + expectedSha256 + "\r\n"
                            + "Connection: close\r\n"
                            + "Cache-Control: no-store\r\n"
                            + "\r\n";

            OutputStream rawOut = new BufferedOutputStream(socket.getOutputStream(), BUFFER_SIZE);
            rawOut.write(headers.getBytes("US-ASCII"));
            rawOut.flush();

            /*
             * Java sockets have a read timeout but NO write timeout: if the
             * receiver vanishes (Wi-Fi drop, screen off) a write can block for
             * many minutes. The watchdog closes the socket if no record has been
             * written for stallTimeoutMs, which unblocks the write immediately.
             */
            final AtomicLong lastActivity = new AtomicLong(System.nanoTime());
            final AtomicBoolean transferDone = new AtomicBoolean(false);
            final AtomicBoolean stalled = new AtomicBoolean(false);
            Thread watchdog = new Thread(new Runnable() {
                @Override public void run() {
                    while (!transferDone.get() && !closed) {
                        try { Thread.sleep(1000L); } catch (InterruptedException e) { return; }
                        long idleMs = (System.nanoTime() - lastActivity.get()) / 1000000L;
                        if (!transferDone.get() && idleMs > stallTimeoutMs) {
                            stalled.set(true);
                            closeQuietly(socket);
                            return;
                        }
                    }
                }
            }, "StreamixShareWatchdog");
            watchdog.setDaemon(true);
            watchdog.start();

            FileInputStream fileIn = new FileInputStream(file);
            try {
                if (offset > 0L) fileIn.getChannel().position(offset);

                byte[] plainBuffer = new byte[TRANSFER_CHUNK_SIZE];
                byte[] encryptedBuffer = new byte[TRANSFER_CHUNK_SIZE + GCM_TAG_BYTES];
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                SecretKeySpec key = buildAesKey(lanKey);

                long sent = offset;
                long chunkIndex = startChunk;

                if (offset > 0L) {
                    final long resumed = offset;
                    postIfCurrent(socket, new Runnable() {
                        @Override public void run() {
                            if (listener != null && !closed) listener.onProgress(resumed, total);
                        }
                    });
                }

                while (!closed && sent < total) {
                    int wanted = (int) Math.min((long) TRANSFER_CHUNK_SIZE, total - sent);
                    readFully(fileIn, plainBuffer, 0, wanted);

                    byte[] iv = buildTransferIv(noncePrefix, chunkIndex);
                    cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
                    cipher.updateAAD(buildTransferAad(shareId, total, chunkIndex));
                    int encryptedBytes = cipher.doFinal(plainBuffer, 0, wanted, encryptedBuffer, 0);
                    if (encryptedBytes != wanted + GCM_TAG_BYTES) {
                        throw new Exception("Unexpected encrypted chunk size.");
                    }

                    rawOut.write(encryptedBuffer, 0, encryptedBytes);
                    lastActivity.set(System.nanoTime());

                    sent += wanted;
                    chunkIndex++;

                    final long progress = sent;
                    postIfCurrent(socket, new Runnable() {
                        @Override public void run() {
                            if (listener != null && !closed) listener.onProgress(progress, total);
                        }
                    });
                }

                if (closed) throw new Exception("Transfer cancelled.");
                rawOut.flush();
                transferDone.set(true);

                /*
                 * "Sent" is not "received". Half-close our side, then wait for the
                 * receiver's verdict (it answers after checking size + SHA-256).
                 * Only a verified OK is reported as completed.
                 */
                try { socket.shutdownOutput(); } catch (Exception ignored) {}
                socket.setSoTimeout(ACK_TIMEOUT_MS);
                String ack = "";
                try { ack = safe(readAsciiLine(input, 64)); } catch (Exception ignored) {}

                if ("OK".equals(ack)) {
                    finished = true;
                    postIfCurrent(socket, new Runnable() {
                        @Override public void run() {
                            if (listener != null && !closed) listener.onCompleted();
                        }
                    });
                    closeTransport();
                    return;
                }
                if ("FAIL".equals(ack)) {
                    throw new Exception("The receiver could not verify the file.");
                }
                throw new Exception("The receiver did not confirm the transfer.");

            } catch (Exception error) {
                if (stalled.get()) {
                    throw new Exception("The receiver stopped responding. Waiting for it to reconnect.");
                }
                throw error;
            } finally {
                transferDone.set(true);
                try { fileIn.close(); } catch (Exception ignored) {}
            }
        }

        private void startDiscoveryResponder() throws Exception {
            DatagramSocket socket = new DatagramSocket(null);
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress(DISCOVERY_PORT));
            socket.setBroadcast(true);
            socket.setSoTimeout(1000);
            discoverySocket = socket;
            discoveryThread = new Thread(new Runnable() {
                @Override public void run() {
                    byte[] buffer = new byte[4096];
                    while (!closed && !finished) {
                        try {
                            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                            discoverySocket.receive(packet);
                            String text = new String(packet.getData(), packet.getOffset(), packet.getLength(), "UTF-8");
                            String prefix = "STREAMIX_SHARE_DISCOVER|" + shareId + "|";
                            if (!text.startsWith(prefix)) continue;
                            String nonce = text.substring(prefix.length()).trim();
                            if (nonce.length() < 8) continue;

                            JSONObject endpoint = new JSONObject();
                            endpoint.put("share_id", shareId);

                            // Ask the routing table which local address reaches this receiver.
                            String routeHost = findRouteIpv4(packet.getAddress());
                            endpoint.put("host", routeHost.isEmpty() ? host : routeHost);
                            endpoint.put("port", port);
                            endpoint.put("lan_token", lanToken);
                            endpoint.put("lan_key", lanKey);
                            endpoint.put("nonce", nonce);
                            JSONObject encrypted = encryptDiscovery(pairingCode, shareId, endpoint.toString());
                            String response = "STREAMIX_SHARE_ENDPOINT|"
                                    + Base64.encodeToString(encrypted.toString().getBytes("UTF-8"), Base64.NO_WRAP);
                            byte[] out = response.getBytes("UTF-8");
                            discoverySocket.send(new DatagramPacket(out, out.length, packet.getAddress(), packet.getPort()));
                        } catch (SocketTimeoutException ignored) {
                        } catch (Exception ignored) {
                        }
                    }
                }
            }, "StreamixShareDiscoverySender");
            discoveryThread.setDaemon(true);
            discoveryThread.start();
        }

        private void postError(final String message) {
            post(new Runnable() {
                @Override public void run() {
                    if (listener != null && !closed) {
                        listener.onError(safe(message).isEmpty() ? "LAN transfer failed." : safe(message));
                    }
                }
            });
        }
    }

    public static Sender startSender(File file, String shareId, String pairingCode,
                                     String pairingToken, String sha256,
                                     SenderListener listener) {
        return startSender(file, shareId, pairingCode, pairingToken, sha256, "", "", "", "", listener);
    }

    /**
     * Hotspot-aware variant. When hotspotSsid is non-empty the QR also carries
     * the credentials so the receiver can join the sender's hotspot by itself.
     * hostHint is the sender's own address on that hotspot (may be empty).
     */
    public static Sender startSender(File file, String shareId, String pairingCode,
                                     String pairingToken, String sha256,
                                     String hotspotSsid, String hotspotPass, String hotspotSec,
                                     String hostHint, SenderListener listener) {
        final Sender sender = new Sender(file, shareId, pairingCode, pairingToken, sha256,
                hotspotSsid, hotspotPass, hotspotSec, hostHint, listener);
        new Thread(new Runnable() {
            @Override public void run() {
                try { sender.start(); }
                catch (final Exception error) {
                    post(new Runnable() {
                        @Override public void run() {
                            if (sender.listener != null) sender.listener.onError(error.getMessage() == null ? "Unable to start sharing." : error.getMessage());
                        }
                    });
                    sender.close();
                }
            }
        }, "StreamixShareSenderStart").start();
        return sender;
    }

    /** True when this device has a usable Wi-Fi / hotspot / Ethernet LAN address right now. */
    public static boolean hasLan() {
        try { return !findBestLanIpv4().isEmpty(); } catch (Throwable ignored) { return false; }
    }

    /** Accepts https://api.streamix-app.online/app/share#... (new) and streamix://share?... (old). Returns null if invalid. */
    public static Endpoint parseQrPayload(String raw) {
        java.util.Map<String, String> p = extractShareParams(raw);
        if (p == null) return null;
        try {
            Endpoint e = new Endpoint();
            e.shareId = safe(p.get("share_id"));
            e.pairingCode = safe(p.get("code"));
            e.pairingToken = safe(p.get("token"));
            e.host = safe(p.get("host"));
            e.lanToken = safe(p.get("lan_token"));
            e.lanKey = safe(p.get("lan_key"));
            e.hotspotSsid = safe(p.get("ssid"));
            e.hotspotPass = safe(p.get("pass"));
            e.hotspotSec = safe(p.get("sec"));
            try { e.port = Integer.parseInt(safe(p.get("port"))); } catch (Exception ignored) { e.port = 0; }
            if (e.shareId.isEmpty() || e.pairingCode.length() != 8 || e.pairingToken.length() != 64
                    || !isPrivateIpv4Literal(e.host) || e.port <= 0 || e.port > 65535
                    || e.lanToken.length() < 32 || e.lanKey.length() < 48) return null;
            return e;
        } catch (Exception ignored) { return null; }
    }

    static java.util.Map<String, String> extractShareParams(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        String lower = s.toLowerCase(Locale.US);
        String rest;
        if (lower.startsWith("streamix://share")) rest = s.substring("streamix://share".length());
        else if (lower.startsWith(QR_LINK_BASE)) rest = s.substring(QR_LINK_BASE.length());
        else return null;
        if (!rest.isEmpty() && rest.charAt(0) != '?' && rest.charAt(0) != '#' && rest.charAt(0) != '/') return null;

        String query = "";
        String fragment = "";
        int hash = rest.indexOf('#');
        if (hash >= 0) { fragment = rest.substring(hash + 1); rest = rest.substring(0, hash); }
        int q = rest.indexOf('?');
        if (q >= 0) query = rest.substring(q + 1);

        java.util.Map<String, String> out = new java.util.HashMap<String, String>();
        putParams(out, query);
        putParams(out, fragment);
        return out;
    }

    private static void putParams(java.util.Map<String, String> out, String text) {
        for (String part : text.split("&")) {
            if (part.isEmpty()) continue;
            int eq = part.indexOf('=');
            String key = eq >= 0 ? part.substring(0, eq) : part;
            String value = eq >= 0 ? part.substring(eq + 1) : "";
            try { out.put(java.net.URLDecoder.decode(key, "UTF-8"), java.net.URLDecoder.decode(value, "UTF-8")); }
            catch (Exception ignored) {}
        }
    }

    private static String buildQrPayload(Sender s) {
        StringBuilder out = new StringBuilder();
        out.append("share_id=").append(Uri.encode(s.shareId));
        out.append("&code=").append(Uri.encode(s.pairingCode));
        out.append("&token=").append(Uri.encode(s.pairingToken));
        out.append("&host=").append(Uri.encode(s.host));
        out.append("&port=").append(s.port);
        out.append("&lan_token=").append(Uri.encode(s.lanToken));
        out.append("&lan_key=").append(Uri.encode(s.lanKey));
        if (!s.hotspotSsid.isEmpty()) {
            out.append("&ssid=").append(Uri.encode(s.hotspotSsid));
            out.append("&pass=").append(Uri.encode(s.hotspotPass));
            out.append("&sec=").append(Uri.encode(s.hotspotSec.isEmpty() ? "wpa2" : s.hotspotSec));
        }
        out.append("&v=2");
        return QR_USE_HTTPS_LINK ? QR_LINK_BASE + "#" + out : "streamix://share?" + out;
    }

    public static void discover(final Context context, final String shareId,
                                final String pairingCode, final DiscoveryListener listener) {
        new Thread(new Runnable() {
            @Override public void run() {
                DatagramSocket socket = null;
                try {
                    String nonce = createToken(12);
                    String query = "STREAMIX_SHARE_DISCOVER|" + safe(shareId) + "|" + nonce;
                    byte[] queryBytes = query.getBytes("UTF-8");
                    socket = new DatagramSocket();
                    socket.setBroadcast(true);
                    socket.setSoTimeout(1200);

                    // Without this, Android sends the broadcast over mobile data when the
                    // Wi-Fi/hotspot has no internet, and the sender never hears it.
                    Network wifi = StreamixShareNetwork.findWifiNetwork(context);
                    if (wifi != null) {
                        try { wifi.bindSocket(socket); } catch (Throwable ignored) {}
                    }

                    List<InetAddress> targets = discoveryTargets(context);
                    sendToAll(socket, queryBytes, targets);

                    long deadline = System.currentTimeMillis() + DISCOVERY_TIMEOUT_MS;
                    byte[] buffer = new byte[8192];
                    while (System.currentTimeMillis() < deadline) {
                        try {
                            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                            socket.receive(packet);
                            String text = new String(packet.getData(), packet.getOffset(), packet.getLength(), "UTF-8");
                            if (!text.startsWith("STREAMIX_SHARE_ENDPOINT|")) continue;
                            String b64 = text.substring("STREAMIX_SHARE_ENDPOINT|".length());
                            String envelopeJson = new String(Base64.decode(b64, Base64.DEFAULT), "UTF-8");
                            String plain = decryptDiscovery(pairingCode, shareId, new JSONObject(envelopeJson));
                            JSONObject o = new JSONObject(plain);
                            if (!nonce.equals(o.optString("nonce", "")) || !safe(shareId).equals(o.optString("share_id", ""))) continue;
                            final Endpoint endpoint = new Endpoint();
                            endpoint.shareId = safe(shareId);
                            endpoint.pairingCode = safe(pairingCode);
                            endpoint.host = o.optString("host", "");
                            endpoint.port = o.optInt("port", 0);
                            endpoint.lanToken = o.optString("lan_token", "");
                            endpoint.lanKey = o.optString("lan_key", "");
                            if (!isPrivateIpv4Literal(endpoint.host) || endpoint.port <= 0 || endpoint.lanKey.length() < 48) continue;
                            post(new Runnable() { @Override public void run() { if (listener != null) listener.onFound(endpoint); } });
                            return;
                        } catch (SocketTimeoutException ignored) {
                            sendToAll(socket, queryBytes, targets);
                        } catch (Exception ignored) {
                            // malformed or foreign packet: keep listening
                        }
                    }
                    throw new Exception("Sender not found on this local network. Keep both devices on the same Wi-Fi or hotspot.");
                } catch (final Exception error) {
                    post(new Runnable() { @Override public void run() { if (listener != null) listener.onError(error.getMessage()); } });
                } finally {
                    if (socket != null) socket.close();
                }
            }
        }, "StreamixShareDiscoveryReceiver").start();
    }

    /** Gateway (unicast: covers "sender is the hotspot"), limited broadcast, and every interface's own subnet broadcast. */
    private static List<InetAddress> discoveryTargets(Context context) {
        List<InetAddress> out = new ArrayList<InetAddress>();
        java.util.HashSet<String> seen = new java.util.HashSet<String>();
        try {
            String gateway = StreamixShareNetwork.findGatewayIpv4(context);
            if (!gateway.isEmpty() && seen.add(gateway)) out.add(InetAddress.getByName(gateway));
        } catch (Throwable ignored) {}
        try {
            InetAddress all = InetAddress.getByName("255.255.255.255");
            if (seen.add(all.getHostAddress())) out.add(all);
        } catch (Throwable ignored) {}
        try {
            Enumeration<NetworkInterface> nets = NetworkInterface.getNetworkInterfaces();
            if (nets != null) {
                for (NetworkInterface ni : Collections.list(nets)) {
                    try {
                        if (!ni.isUp() || ni.isLoopback() || isCellularName(safe(ni.getName()).toLowerCase(Locale.US))) continue;
                        for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                            InetAddress local = ia.getAddress();
                            InetAddress b = ia.getBroadcast();
                            if (b != null && local instanceof Inet4Address && local.isSiteLocalAddress() && seen.add(b.getHostAddress())) out.add(b);
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        try {
            InetAddress calculated = calculateBroadcast(context);
            if (calculated != null && seen.add(calculated.getHostAddress())) out.add(calculated);
        } catch (Throwable ignored) {}
        return out;
    }

    private static void sendToAll(DatagramSocket socket, byte[] data, List<InetAddress> targets) {
        for (InetAddress target : targets) {
            try { sendBroadcast(socket, data, target); } catch (Throwable ignored) {}
        }
    }

    public static final class ReceiveHandle {
        private volatile boolean cancelled;
        private volatile Socket socket;

        public void cancel() {
            cancelled = true;
            closeQuietly(socket);
        }

        public boolean isCancelled() { return cancelled; }

        private void attach(Socket s) throws Exception {
            socket = s;
            if (cancelled) throw new Exception("Transfer cancelled.");
        }
    }

    public static ReceiveHandle receive(Endpoint endpoint, File targetPart, long expectedBytes,
                                        String expectedSha256, ReceiveListener listener) {
        return receive(endpoint, targetPart, expectedBytes, expectedSha256, null, listener);
    }

    /**
     * network: the Wi-Fi/hotspot Network to use (null = process default). Pass it whenever the
     * Wi-Fi has no internet, otherwise Android routes the connection over mobile data.
     * An existing targetPart is resumed at the last complete record.
     */
    public static ReceiveHandle receive(final Endpoint endpoint, final File targetPart,
                                        final long expectedBytes, final String expectedSha256,
                                        final Network network, final ReceiveListener listener) {
        final ReceiveHandle handle = new ReceiveHandle();
        new Thread(new Runnable() {
            @Override public void run() {
                runReceive(handle, endpoint, targetPart, expectedBytes, expectedSha256, network, listener);
            }
        }, "StreamixShareReceiver").start();
        return handle;
    }

    private static void runReceive(ReceiveHandle handle, Endpoint endpoint, File targetPart,
                                   final long expectedBytes, String expectedSha256,
                                   Network network, final ReceiveListener listener) {
        Socket socket = null;
        FileOutputStream fileOut = null;

        try {
            if (endpoint == null) throw new Exception("Sender endpoint is missing.");
            if (targetPart == null) throw new Exception("Destination is unavailable.");

            File parent = targetPart.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new Exception("Unable to create download folder.");
            }

            long partLength = targetPart.isFile() ? targetPart.length() : 0L;
            long resumeChunks = 0L;
            if (partLength >= TRANSFER_CHUNK_SIZE && expectedBytes > 0L) {
                resumeChunks = Math.min(partLength / TRANSFER_CHUNK_SIZE,
                        (expectedBytes - 1L) / TRANSFER_CHUNK_SIZE);
            }

            socket = new Socket();
            handle.attach(socket);
            if (network != null) network.bindSocket(socket);
            socket.connect(new InetSocketAddress(endpoint.host, endpoint.port), 10000);
            socket.setSoTimeout(SOCKET_TIMEOUT_MS);

            OutputStream out = socket.getOutputStream();
            String request = "GET /file HTTP/1.1\r\n"
                    + "Host: " + endpoint.host + "\r\n"
                    + "X-Streamix-Share-Id: " + endpoint.shareId + "\r\n"
                    + "X-Streamix-Lan-Token: " + endpoint.lanToken + "\r\n"
                    + (resumeChunks > 0L ? "X-Streamix-Start-Chunk: " + resumeChunks + "\r\n" : "")
                    + "Connection: close\r\n"
                    + "\r\n";
            out.write(request.getBytes("US-ASCII"));
            out.flush();

            InputStream raw = new BufferedInputStream(socket.getInputStream(), BUFFER_SIZE);
            String status = readAsciiLine(raw, 8192);
            if (status == null || !status.contains(" 200 ")) {
                throw new Exception("Sender refused the file transfer.");
            }

            String ivText = "";
            String noncePrefixText = "";
            long plainLength = -1L;
            String senderHash = "";
            int transferVersion = 1;
            int chunkSize = -1;
            long echoedStart = 0L;

            while (true) {
                String line = readAsciiLine(raw, 8192);
                if (line == null || line.isEmpty()) break;
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
                String value = line.substring(colon + 1).trim();

                if ("x-streamix-iv".equals(name)) {
                    ivText = value;
                } else if ("x-streamix-nonce-prefix".equals(name)) {
                    noncePrefixText = value;
                } else if ("x-streamix-transfer-version".equals(name)) {
                    try { transferVersion = Integer.parseInt(value); } catch (Exception ignored) {}
                } else if ("x-streamix-chunk-size".equals(name)) {
                    try { chunkSize = Integer.parseInt(value); } catch (Exception ignored) {}
                } else if ("x-streamix-start-chunk".equals(name)) {
                    try { echoedStart = Long.parseLong(value); } catch (Exception ignored) {}
                } else if ("x-streamix-plain-length".equals(name)) {
                    try { plainLength = Long.parseLong(value); } catch (Exception ignored) {}
                } else if ("x-streamix-sha256".equals(name)) {
                    senderHash = value.toLowerCase(Locale.US);
                }
            }

            if (plainLength != expectedBytes || !safe(expectedSha256).equalsIgnoreCase(senderHash)) {
                throw new Exception("Sender metadata does not match the authorized share.");
            }

            // The sender tells us where it actually started; 0 means a full restart.
            if (echoedStart != 0L && echoedStart != resumeChunks) {
                throw new Exception("Sender resume point does not match.");
            }
            long startChunk = echoedStart;
            if (startChunk > 0L && (transferVersion < 2 || chunkSize != TRANSFER_CHUNK_SIZE)) {
                throw new Exception("Sender chunk size does not match the resume point.");
            }

            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long resumeBytes = startChunk * (long) TRANSFER_CHUNK_SIZE;

            if (resumeBytes > 0L) {
                RandomAccessFile raf = new RandomAccessFile(targetPart, "rw");
                try { raf.setLength(resumeBytes); } finally { raf.close(); }
                hashPrefix(targetPart, resumeBytes, digest);
                fileOut = new FileOutputStream(targetPart, true);
            } else {
                fileOut = new FileOutputStream(targetPart, false);
            }

            long received;
            if (transferVersion >= 2) {
                received = receiveChunkedV2(raw, fileOut, digest, endpoint, expectedBytes,
                        chunkSize, noncePrefixText, startChunk, listener);
            } else {
                if (expectedBytes > LEGACY_GCM_MAX_BYTES) {
                    throw new Exception("The sender is using an older Streamix Share transport. Update Streamix on both devices and retry.");
                }
                received = receiveLegacyV1(raw, fileOut, digest, endpoint, expectedBytes, ivText, listener);
            }

            fileOut.flush();
            fileOut.close();
            fileOut = null;

            String hash = toHex(digest.digest());

            if (received != expectedBytes) {
                sendAck(out, "FAIL");
                throw new Exception("Received file size does not match.");
            }
            if (!hash.equalsIgnoreCase(expectedSha256)) {
                sendAck(out, "FAIL");
                throw new Exception("Received file hash does not match.");
            }

            // Tell the sender the file is complete and verified (it is waiting for this).
            sendAck(out, "OK");

            final long finalReceived = received;
            final String finalHash = hash;
            final File finalFile = targetPart;
            post(new Runnable() {
                @Override public void run() {
                    if (listener != null) listener.onCompleted(finalFile, finalReceived, finalHash);
                }
            });

        } catch (final Throwable error) {
            // Keep the partial file so the retry can resume. Only discard it when
            // the content itself is known to be bad.
            String lower = safe(error.getMessage()).toLowerCase(Locale.US);
            if (lower.contains("does not match") && targetPart != null && targetPart.exists()) {
                targetPart.delete();
            }

            if (!handle.cancelled) {
                final String message = friendlyTransportError(error);
                post(new Runnable() {
                    @Override public void run() {
                        if (listener != null) listener.onError(message);
                    }
                });
            }
        } finally {
            try { if (fileOut != null) fileOut.close(); } catch (Exception ignored) {}
            closeQuietly(socket);
        }
    }

    private static void sendAck(OutputStream out, String verdict) {
        try {
            out.write((verdict + "\r\n").getBytes("US-ASCII"));
            out.flush();
        } catch (Exception ignored) {
        }
    }

    private static void hashPrefix(File file, long bytes, MessageDigest digest) throws Exception {
        InputStream in = new FileInputStream(file);
        try {
            byte[] buffer = new byte[BUFFER_SIZE];
            long left = bytes;
            while (left > 0L) {
                int read = in.read(buffer, 0, (int) Math.min((long) buffer.length, left));
                if (read < 0) throw new Exception("Partial file is shorter than expected.");
                digest.update(buffer, 0, read);
                left -= read;
            }
        } finally {
            in.close();
        }
    }

    private static long receiveChunkedV2(
            InputStream raw,
            FileOutputStream fileOut,
            MessageDigest digest,
            Endpoint endpoint,
            long expectedBytes,
            int chunkSize,
            String noncePrefixText,
            long startChunk,
            final ReceiveListener listener
    ) throws Exception {

        if (chunkSize < 64 * 1024 || chunkSize > 4 * 1024 * 1024) {
            throw new Exception("Invalid Streamix Share chunk size.");
        }

        byte[] noncePrefix = Base64.decode(noncePrefixText, Base64.DEFAULT);
        if (noncePrefix.length != NONCE_PREFIX_BYTES) {
            throw new Exception("Invalid Streamix Share nonce.");
        }

        byte[] encryptedBuffer = new byte[chunkSize + GCM_TAG_BYTES];
        byte[] plainBuffer = new byte[chunkSize];
        SecretKeySpec key = buildAesKey(endpoint.lanKey);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

        long received = startChunk * (long) chunkSize;
        long chunkIndex = startChunk;
        final long total = expectedBytes;

        if (received > 0L) {
            final long resumed = received;
            post(new Runnable() {
                @Override public void run() {
                    if (listener != null) listener.onProgress(resumed, total);
                }
            });
        }

        while (received < expectedBytes) {
            int plainChunk = (int) Math.min((long) chunkSize, expectedBytes - received);
            int encryptedChunk = plainChunk + GCM_TAG_BYTES;

            readFully(raw, encryptedBuffer, 0, encryptedChunk);

            byte[] iv = buildTransferIv(noncePrefix, chunkIndex);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            cipher.updateAAD(buildTransferAad(endpoint.shareId, expectedBytes, chunkIndex));

            int plainBytes = cipher.doFinal(encryptedBuffer, 0, encryptedChunk, plainBuffer, 0);
            if (plainBytes != plainChunk) {
                throw new Exception("Encrypted transfer chunk is incomplete.");
            }

            fileOut.write(plainBuffer, 0, plainBytes);
            digest.update(plainBuffer, 0, plainBytes);

            received += plainBytes;
            chunkIndex++;

            final long progress = received;
            post(new Runnable() {
                @Override public void run() {
                    if (listener != null) listener.onProgress(progress, total);
                }
            });
        }

        return received;
    }


    private static long receiveLegacyV1(
            InputStream raw,
            FileOutputStream fileOut,
            MessageDigest digest,
            Endpoint endpoint,
            long expectedBytes,
            String ivText,
            final ReceiveListener listener
    ) throws Exception {

        byte[] iv =
                Base64.decode(
                        ivText,
                        Base64.DEFAULT
                );

        if (iv.length != 12) {
            throw new Exception(
                    "Invalid transfer encryption IV."
            );
        }

        Cipher cipher =
                Cipher.getInstance(
                        "AES/GCM/NoPadding"
                );

        cipher.init(
                Cipher.DECRYPT_MODE,
                buildAesKey(
                        endpoint.lanKey
                ),
                new GCMParameterSpec(
                        128,
                        iv
                )
        );

        javax.crypto.CipherInputStream decrypted =
                new javax.crypto.CipherInputStream(
                        raw,
                        cipher
                );

        byte[] buffer =
                new byte[
                        BUFFER_SIZE
                ];

        long received = 0L;
        int read;

        while (
                (
                        read =
                                decrypted.read(
                                        buffer
                                )
                ) >= 0
        ) {
            if (read == 0) {
                continue;
            }

            fileOut.write(
                    buffer,
                    0,
                    read
            );

            digest.update(
                    buffer,
                    0,
                    read
            );

            received +=
                    read;

            final long progress =
                    received;

            post(
                    new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) {
                                listener.onProgress(
                                        progress,
                                        expectedBytes
                                );
                            }
                        }
                    }
            );
        }

        return received;
    }


    private static JSONObject encryptDiscovery(String code, String shareId, String plain) throws Exception {
        byte[] iv = new byte[12]; RANDOM.nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, discoveryKey(code, shareId), new GCMParameterSpec(128, iv));
        byte[] encrypted = cipher.doFinal(plain.getBytes("UTF-8"));
        JSONObject out = new JSONObject();
        out.put("iv", Base64.encodeToString(iv, Base64.NO_WRAP));
        out.put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP));
        return out;
    }

    private static String decryptDiscovery(String code, String shareId, JSONObject envelope) throws Exception {
        byte[] iv = Base64.decode(envelope.optString("iv", ""), Base64.DEFAULT);
        byte[] encrypted = Base64.decode(envelope.optString("data", ""), Base64.DEFAULT);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, discoveryKey(code, shareId), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(encrypted), "UTF-8");
    }

    private static SecretKeySpec discoveryKey(String code, String shareId) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        return new SecretKeySpec(d.digest(("streamix-share-v1|" + safe(shareId) + "|" + safe(code)).getBytes("UTF-8")), "AES");
    }

    private static SecretKeySpec buildAesKey(String secret) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        return new SecretKeySpec(d.digest(safe(secret).getBytes("UTF-8")), "AES");
    }

    private static byte[] buildTransferIv(
            byte[] noncePrefix,
            long chunkIndex
    ) throws Exception {
        if (
                noncePrefix == null
                        || noncePrefix.length
                        != NONCE_PREFIX_BYTES
        ) {
            throw new Exception(
                    "Invalid transfer nonce prefix."
            );
        }

        byte[] iv =
                new byte[12];

        System.arraycopy(
                noncePrefix,
                0,
                iv,
                0,
                NONCE_PREFIX_BYTES
        );

        for (
                int i = 0;
                i < 8;
                i++
        ) {
            iv[
                    NONCE_PREFIX_BYTES
                            + i
                    ] =
                    (byte)
                            (
                                    chunkIndex
                                            >>> (
                                            56
                                                    - (
                                                    i
                                                            * 8
                                            )
                                    )
                            );
        }

        return iv;
    }


    private static byte[] buildTransferAad(
            String shareId,
            long plainLength,
            long chunkIndex
    ) throws Exception {
        return (
                "streamix-share-v2|"
                        + safe(
                        shareId
                )
                        + "|"
                        + plainLength
                        + "|"
                        + chunkIndex
        )
                .getBytes(
                        "UTF-8"
                );
    }


    private static void readFully(
            InputStream input,
            byte[] buffer,
            int offset,
            int length
    ) throws Exception {
        int total = 0;

        while (total < length) {
            int read =
                    input.read(
                            buffer,
                            offset
                                    + total,
                            length
                                    - total
                    );

            if (read < 0) {
                throw new Exception(
                        "Encrypted transfer ended unexpectedly."
                );
            }

            if (read == 0) {
                continue;
            }

            total +=
                    read;
        }
    }


    private static String findRouteIpv4(
            InetAddress remote
    ) {
        DatagramSocket probe = null;

        try {
            if (remote == null) {
                return "";
            }

            probe =
                    new DatagramSocket();

            probe.connect(
                    remote,
                    9
            );

            InetAddress local =
                    probe.getLocalAddress();

            if (
                    local instanceof Inet4Address
                            && !local.isLoopbackAddress()
                            && local.isSiteLocalAddress()
            ) {
                return safe(
                        local.getHostAddress()
                );
            }

        } catch (Throwable ignored) {
        } finally {
            if (probe != null) {
                probe.close();
            }
        }

        return "";
    }


    private static String friendlyTransportError(
            Throwable error
    ) {
        if (error == null) {
            return "LAN transfer failed.";
        }

        String name =
                error.getClass()
                        .getName();

        String message =
                safe(
                        error.getMessage()
                );

        String lower =
                message.toLowerCase(
                        Locale.US
                );

        if (
                error instanceof OutOfMemoryError
                        || lower.contains(
                        "failed to allocate"
                )
        ) {
            return "The encrypted transfer ran out of memory. Update Streamix on both devices and retry.";
        }

        if (
                name.contains(
                        "AEADBadTagException"
                )
                        || lower.contains(
                        "bad_decrypt"
                )
                        || lower.contains(
                        "bad decrypt"
                )
                        || lower.contains(
                        "tag mismatch"
                )
        ) {
            return "The encrypted transfer was interrupted or corrupted. Retry the same share.";
        }

        if (
                error instanceof SocketTimeoutException
                        || lower.contains(
                        "timed out"
                )
                        || lower.contains(
                        "failed to connect"
                )
                        || lower.contains(
                        "connection refused"
                )
                        || lower.contains(
                        "network is unreachable"
                )
                        || lower.contains(
                        "no route to host"
                )
        ) {
            return "Could not reach the sender on the local network. Keep both devices on the same Wi-Fi or hotspot and retry.";
        }

        if (
                lower.contains(
                        "encrypted transfer ended unexpectedly"
                )
                        || lower.contains(
                        "connection reset"
                )
                        || lower.contains(
                        "broken pipe"
                )
        ) {
            return "The local transfer was interrupted. Keep both devices nearby and retry the same share.";
        }

        return message.isEmpty()
                ? "LAN transfer failed."
                : message;
    }


    private static void sendBroadcast(DatagramSocket socket, byte[] data, InetAddress address) throws Exception {
        DatagramPacket packet = new DatagramPacket(data, data.length, address, DISCOVERY_PORT);
        socket.send(packet);
    }

    private static InetAddress calculateBroadcast(Context context) {
        try {
            WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            DhcpInfo dhcp = wifi != null ? wifi.getDhcpInfo() : null;
            if (dhcp == null || dhcp.ipAddress == 0 || dhcp.netmask == 0) return null;
            int broadcast = (dhcp.ipAddress & dhcp.netmask) | ~dhcp.netmask;
            byte[] quads = new byte[4];
            for (int k = 0; k < 4; k++) quads[k] = (byte) ((broadcast >> k * 8) & 0xFF);
            return InetAddress.getByAddress(quads);
        } catch (Exception ignored) { return null; }
    }

    public static String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        InputStream input = new BufferedInputStream(new FileInputStream(file), BUFFER_SIZE);
        byte[] buffer = new byte[BUFFER_SIZE];
        try {
            int read;
            while ((read = input.read(buffer)) >= 0) if (read > 0) digest.update(buffer, 0, read);
        } finally { input.close(); }
        return toHex(digest.digest());
    }

    private static String toHex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(String.format(Locale.US, "%02x", b & 0xff));
        return out.toString();
    }

    private static String findBestLanIpv4() throws Exception {
        Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
        if (all == null) return "";
        String preferred = "";
        String fallback = "";
        for (NetworkInterface network : Collections.list(all)) {
            try { if (!network.isUp() || network.isLoopback()) continue; } catch (Exception ignored) { continue; }
            String name = safe(network.getName()).toLowerCase(Locale.US);
            // Never advertise the mobile-data address: carriers hand out 10.x addresses that look "private".
            if (isCellularName(name)) continue;
            Enumeration<InetAddress> addresses = network.getInetAddresses();
            if (addresses == null) continue;
            for (InetAddress address : Collections.list(addresses)) {
                if (!(address instanceof Inet4Address) || address.isLoopbackAddress() || !address.isSiteLocalAddress()) continue;
                String value = address.getHostAddress();
                if (isWifiLikeName(name)) {
                    if (preferred.isEmpty()) preferred = value;
                } else if (fallback.isEmpty()) {
                    fallback = value;
                }
            }
        }
        return preferred.isEmpty() ? fallback : preferred;
    }

    static boolean isCellularName(String n) {
        return n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || n.startsWith("ppp")
                || n.startsWith("tun") || n.startsWith("v4-") || n.startsWith("clat") || n.startsWith("dummy")
                || n.startsWith("ipsec") || n.startsWith("wg") || n.startsWith("usb") || n.startsWith("rndis");
    }

    static boolean isWifiLikeName(String n) {
        return n.startsWith("wlan") || n.startsWith("swlan") || n.startsWith("softap") || n.startsWith("ap")
                || n.startsWith("wifi") || n.startsWith("eth") || n.startsWith("p2p");
    }

    private static void closeQuietly(Closeable closeable) {
        try { if (closeable != null) closeable.close(); } catch (Exception ignored) {}
    }

    private static boolean isPrivateLanAddress(InetAddress address) {
        return address instanceof Inet4Address && address.isSiteLocalAddress();
    }

    private static boolean isPrivateIpv4Literal(String host) {
        try {
            InetAddress address = InetAddress.getByName(host);
            return address instanceof Inet4Address && address.isSiteLocalAddress();
        } catch (Exception ignored) { return false; }
    }

    private static String createToken(int byteCount) {
        byte[] bytes = new byte[Math.max(16, byteCount)];
        RANDOM.nextBytes(bytes);
        return toHex(bytes);
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        try {
            byte[] a = safe(expected).getBytes("UTF-8");
            byte[] b = safe(actual).getBytes("UTF-8");
            if (a.length != b.length) return false;
            int diff = 0;
            for (int i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
            return diff == 0;
        } catch (Exception ignored) { return false; }
    }

    private static String readAsciiLine(InputStream input, int maxBytes) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int previous = -1;
        while (buffer.size() < maxBytes) {
            int value = input.read();
            if (value < 0) { if (buffer.size() == 0) return null; break; }
            if (previous == '\r' && value == '\n') {
                byte[] raw = buffer.toByteArray();
                return new String(raw, 0, Math.max(0, raw.length - 1), "US-ASCII");
            }
            buffer.write(value); previous = value;
        }
        if (buffer.size() >= maxBytes) throw new Exception("Header line is too large.");
        return new String(buffer.toByteArray(), "US-ASCII");
    }

    private static void writeHttpError(Socket socket, int status, String message) throws Exception {
        byte[] payload = ("{\"ok\":false,\"error\":\"" + safe(message).replace("\"", "") + "\"}").getBytes("UTF-8");
        String reason = status == 401 ? "Unauthorized" : status == 403 ? "Forbidden" : status == 404 ? "Not Found" : "Error";
        String headers = "HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: application/json\r\nContent-Length: " + payload.length + "\r\nConnection: close\r\n\r\n";
        OutputStream out = socket.getOutputStream(); out.write(headers.getBytes("US-ASCII")); out.write(payload); out.flush();
    }

    private static void post(Runnable runnable) { MAIN.post(runnable); }
    private static String safe(String value) { return value == null ? "" : value.trim(); }
}
