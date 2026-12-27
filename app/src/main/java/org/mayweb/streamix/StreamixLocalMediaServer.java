package org.mayweb.streamix;

import android.util.Log;
import android.webkit.MimeTypeMap;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.RandomAccessFile;
import java.net.Inet4Address;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class StreamixLocalMediaServer {

    private static final String TAG =
            "StreamixLocalMedia";

    interface ProgressListener {
        void onProgress(
                double positionSeconds,
                double durationSeconds,
                boolean completed
        );
    }

    private final File file;
    private final String token;
    private final String mimeType;
    private final String mediaUrlSuffix;
    private final ProgressListener progressListener;

    private final ExecutorService clients =
            Executors.newCachedThreadPool();

    private volatile boolean running = false;
    private volatile long lastActivityMs =
            System.currentTimeMillis();

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private String hostAddress = "";
    private int port = 0;

    StreamixLocalMediaServer(
            File file,
            String token,
            String suppliedMimeType,
            ProgressListener progressListener
    ) {
        this.file = file;
        this.token = safe(token);
        this.mimeType = detectMimeType(
                suppliedMimeType,
                file
        );

        this.mediaUrlSuffix =
                safeUrlSuffix(
                        file
                );

        this.progressListener = progressListener;
    }

    synchronized void start(
            String peerHost
    ) throws Exception {

        if (running) {
            return;
        }

        if (
                file == null
                        || !file.isFile()
                        || !file.canRead()
                        || file.length() <= 0L
        ) {
            throw new Exception(
                    "Downloaded file is unavailable."
            );
        }

        if (token.isEmpty()) {
            throw new Exception(
                    "Local playback token is missing."
            );
        }

        String cleanPeerHost =
                safe(peerHost);

        if (cleanPeerHost.isEmpty()) {
            throw new Exception(
                    "The paired TV LAN address is missing."
            );
        }

        /*
         * Ask Android which LOCAL IPv4 address it would actually use to reach
         * the selected TV. This is much safer than guessing from the list of
         * Wi-Fi/mobile/VPN/tether interfaces.
         *
         * DatagramSocket.connect() does not send a packet here; it only lets
         * the kernel choose the route/interface for the destination.
         */
        Inet4Address advertisedAddress =
                findRouteIpv4Address(
                        cleanPeerHost
                );

        if (advertisedAddress == null) {
            advertisedAddress =
                    findBestIpv4Address(
                            cleanPeerHost
                    );
        }

        if (advertisedAddress == null) {
            throw new Exception(
                    "No local Wi-Fi/LAN address is available for the paired TV."
            );
        }

        /*
         * IMPORTANT:
         * Listen on ALL local IPv4 interfaces. The old implementation bound
         * the HTTP server only to the guessed interface. If that guess was
         * wrong, phone -> TV remote commands still worked, but TV -> phone
         * video requests timed out.
         */
        serverSocket =
                new ServerSocket();

        serverSocket.setReuseAddress(
                true
        );

        serverSocket.bind(
                new InetSocketAddress(
                        0
                ),
                24
        );

        hostAddress =
                advertisedAddress.getHostAddress();

        port =
                serverSocket.getLocalPort();

        Log.i(
                TAG,
                "Local media server ready; TV="
                        + cleanPeerHost
                        + " advertisedPhoneIp="
                        + hostAddress
                        + " listenPort="
                        + port
                        + " bind=0.0.0.0"
        );

        running = true;
        lastActivityMs =
                System.currentTimeMillis();

        acceptThread =
                new Thread(
                        new Runnable() {
                            @Override
                            public void run() {
                                acceptLoop();
                            }
                        },
                        "StreamixLocalMediaServer"
                );

        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    synchronized void stop() {
        running = false;

        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (Throwable ignored) {
            }

            serverSocket = null;
        }

        clients.shutdownNow();
    }

    long getLastActivityMs() {
        return lastActivityMs;
    }

    String getMediaUrl() {
        return "http://"
                + hostAddress
                + ":"
                + port
                + "/media/"
                + token
                + mediaUrlSuffix;
    }

    String getMimeType() {
        return mimeType;
    }

    String getHostAddress() {
        return hostAddress;
    }

    int getPort() {
        return port;
    }

    String getProgressUrl() {
        return "http://"
                + hostAddress
                + ":"
                + port
                + "/progress/"
                + token;
    }

    private void acceptLoop() {
        while (running) {
            try {
                final Socket socket =
                        serverSocket.accept();

                clients.execute(
                        new Runnable() {
                            @Override
                            public void run() {
                                handleClient(socket);
                            }
                        }
                );

            } catch (Throwable error) {
                break;
            }
        }
    }

    private void handleClient(
            Socket socket
    ) {
        if (socket == null) {
            return;
        }

        try {
            socket.setSoTimeout(20000);

            BufferedInputStream input =
                    new BufferedInputStream(
                            socket.getInputStream()
                    );

            BufferedOutputStream output =
                    new BufferedOutputStream(
                            socket.getOutputStream()
                    );

            String requestLine =
                    readLine(input);

            if (
                    requestLine == null
                            || requestLine.trim().isEmpty()
            ) {
                return;
            }

            String[] parts =
                    requestLine.trim().split("\\s+");

            if (parts.length < 2) {
                writeSimple(
                        output,
                        400,
                        "Bad Request",
                        "Bad request"
                );
                return;
            }

            String method =
                    parts[0].trim().toUpperCase(Locale.US);

            String path =
                    parts[1].trim();

            Map<String, String> headers =
                    readHeaders(input);

            lastActivityMs =
                    System.currentTimeMillis();

            if (
                    ("/media/" + token + mediaUrlSuffix).equals(path)
            ) {
                Log.d(
                        TAG,
                        "Media request from="
                                + remoteAddressOf(socket)
                                + " method="
                                + method
                                + " range="
                                + safe(headers.get("range"))
                );
                if (
                        !"GET".equals(method)
                                && !"HEAD".equals(method)
                ) {
                    writeSimple(
                            output,
                            405,
                            "Method Not Allowed",
                            "Method not allowed"
                    );
                    return;
                }

                serveMedia(
                        method,
                        headers,
                        output
                );
                return;
            }

            if (
                    ("/progress/" + token).equals(path)
            ) {
                Log.d(
                        TAG,
                        "Progress update from="
                                + remoteAddressOf(socket)
                );
                if (!"POST".equals(method)) {
                    writeSimple(
                            output,
                            405,
                            "Method Not Allowed",
                            "Method not allowed"
                    );
                    return;
                }

                handleProgress(
                        input,
                        headers,
                        output
                );
                return;
            }

            writeSimple(
                    output,
                    404,
                    "Not Found",
                    "Not found"
            );

        } catch (Throwable error) {
            Log.w(
                    TAG,
                    "Local media client failed from="
                            + remoteAddressOf(socket)
                            + " error="
                            + safeError(error)
            );
        } finally {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private void serveMedia(
            String method,
            Map<String, String> headers,
            BufferedOutputStream output
    ) throws Exception {

        long total = file.length();
        long start = 0L;
        long end = total - 1L;
        boolean partial = false;

        String range = headers.get("range");

        if (
                range != null
                        && range.toLowerCase(Locale.US)
                        .startsWith("bytes=")
        ) {
            String value =
                    range.substring(6).trim();

            int comma = value.indexOf(',');
            if (comma >= 0) {
                value = value.substring(0, comma).trim();
            }

            int dash = value.indexOf('-');

            if (dash >= 0) {
                String startText =
                        value.substring(0, dash).trim();

                String endText =
                        value.substring(dash + 1).trim();

                if (
                        startText.isEmpty()
                                && !endText.isEmpty()
                ) {
                    long suffixLength =
                            Long.parseLong(
                                    endText
                            );

                    if (suffixLength <= 0L) {
                        throw new IllegalArgumentException(
                                "Invalid suffix byte range."
                        );
                    }

                    start =
                            Math.max(
                                    0L,
                                    total - suffixLength
                            );

                    end =
                            total - 1L;

                } else {
                    if (!startText.isEmpty()) {
                        start =
                                Long.parseLong(
                                        startText
                                );
                    }

                    if (!endText.isEmpty()) {
                        end =
                                Long.parseLong(
                                        endText
                                );
                    } else {
                        end =
                                total - 1L;
                    }
                }

                partial = true;
            }
        }

        if (start < 0L || start >= total) {
            String headers416 =
                    "HTTP/1.1 416 Range Not Satisfiable\r\n"
                            + "Content-Range: bytes */"
                            + total
                            + "\r\n"
                            + "Connection: close\r\n\r\n";

            output.write(
                    headers416.getBytes(
                            StandardCharsets.US_ASCII
                    )
            );
            output.flush();
            return;
        }

        end = Math.min(end, total - 1L);

        if (end < start) {
            end = total - 1L;
        }

        long contentLength =
                end - start + 1L;

        StringBuilder response =
                new StringBuilder();

        response.append(
                partial
                        ? "HTTP/1.1 206 Partial Content\r\n"
                        : "HTTP/1.1 200 OK\r\n"
        );

        response.append("Content-Type: ")
                .append(mimeType)
                .append("\r\n");

        response.append("Accept-Ranges: bytes\r\n");

        response.append("Content-Length: ")
                .append(contentLength)
                .append("\r\n");

        if (partial) {
            response.append("Content-Range: bytes ")
                    .append(start)
                    .append("-")
                    .append(end)
                    .append("/")
                    .append(total)
                    .append("\r\n");
        }

        response.append("Cache-Control: no-store\r\n");
        response.append("Connection: close\r\n\r\n");

        output.write(
                response.toString()
                        .getBytes(
                                StandardCharsets.US_ASCII
                        )
        );

        if ("HEAD".equals(method)) {
            output.flush();
            return;
        }

        RandomAccessFile random =
                new RandomAccessFile(file, "r");

        try {
            random.seek(start);

            byte[] buffer =
                    new byte[128 * 1024];

            long remaining =
                    contentLength;

            while (running && remaining > 0L) {
                int wanted =
                        (int) Math.min(
                                (long) buffer.length,
                                remaining
                        );

                int read =
                        random.read(
                                buffer,
                                0,
                                wanted
                        );

                if (read < 0) {
                    break;
                }

                output.write(
                        buffer,
                        0,
                        read
                );

                remaining -= read;
                lastActivityMs =
                        System.currentTimeMillis();
            }

            output.flush();

        } finally {
            random.close();
        }
    }

    private void handleProgress(
            BufferedInputStream input,
            Map<String, String> headers,
            BufferedOutputStream output
    ) throws Exception {

        int contentLength = 0;

        try {
            contentLength =
                    Integer.parseInt(
                            safe(
                                    headers.get("content-length")
                            )
                    );
        } catch (Throwable ignored) {
        }

        if (
                contentLength <= 0
                        || contentLength > 65536
        ) {
            writeSimple(
                    output,
                    400,
                    "Bad Request",
                    "Progress body is missing."
            );
            return;
        }

        byte[] body =
                new byte[contentLength];

        int offset = 0;

        while (offset < contentLength) {
            int read =
                    input.read(
                            body,
                            offset,
                            contentLength - offset
                    );

            if (read < 0) {
                break;
            }

            offset += read;
        }

        if (offset != contentLength) {
            writeSimple(
                    output,
                    400,
                    "Bad Request",
                    "Incomplete progress body."
            );
            return;
        }

        JSONObject json =
                new JSONObject(
                        new String(
                                body,
                                StandardCharsets.UTF_8
                        )
                );

        double position =
                Math.max(
                        0.0,
                        json.optDouble(
                                "position_seconds",
                                0.0
                        )
                );

        double duration =
                Math.max(
                        0.0,
                        json.optDouble(
                                "duration_seconds",
                                0.0
                        )
                );

        boolean completed =
                json.optBoolean(
                        "completed",
                        false
                );

        if (progressListener != null) {
            progressListener.onProgress(
                    position,
                    duration,
                    completed
            );
        }

        lastActivityMs =
                System.currentTimeMillis();

        output.write(
                (
                        "HTTP/1.1 204 No Content\r\n"
                                + "Content-Length: 0\r\n"
                                + "Connection: close\r\n\r\n"
                ).getBytes(
                        StandardCharsets.US_ASCII
                )
        );

        output.flush();
    }

    private Map<String, String> readHeaders(
            BufferedInputStream input
    ) throws Exception {

        HashMap<String, String> headers =
                new HashMap<String, String>();

        while (true) {
            String line = readLine(input);

            if (line == null || line.isEmpty()) {
                break;
            }

            int colon = line.indexOf(':');

            if (colon <= 0) {
                continue;
            }

            headers.put(
                    line.substring(0, colon)
                            .trim()
                            .toLowerCase(Locale.US),
                    line.substring(colon + 1).trim()
            );
        }

        return headers;
    }

    private String readLine(
            BufferedInputStream input
    ) throws Exception {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        int previous = -1;

        while (true) {
            int value = input.read();

            if (value < 0) {
                if (output.size() == 0) {
                    return null;
                }
                break;
            }

            if (previous == '\r' && value == '\n') {
                byte[] bytes = output.toByteArray();
                int length = bytes.length;

                if (
                        length > 0
                                && bytes[length - 1] == '\r'
                ) {
                    length--;
                }

                return new String(
                        bytes,
                        0,
                        length,
                        StandardCharsets.US_ASCII
                );
            }

            output.write(value);
            previous = value;

            if (output.size() > 16384) {
                throw new Exception(
                        "HTTP header is too large."
                );
            }
        }

        return new String(
                output.toByteArray(),
                StandardCharsets.US_ASCII
        );
    }

    private void writeSimple(
            BufferedOutputStream output,
            int code,
            String reason,
            String body
    ) throws Exception {

        byte[] bytes =
                safe(body).getBytes(
                        StandardCharsets.UTF_8
                );

        String headers =
                "HTTP/1.1 "
                        + code
                        + " "
                        + safe(reason)
                        + "\r\n"
                        + "Content-Type: text/plain; charset=utf-8\r\n"
                        + "Content-Length: "
                        + bytes.length
                        + "\r\n"
                        + "Connection: close\r\n\r\n";

        output.write(
                headers.getBytes(
                        StandardCharsets.US_ASCII
                )
        );

        output.write(bytes);
        output.flush();
    }

    private Inet4Address findRouteIpv4Address(
            String peerHost
    ) {
        DatagramSocket routeSocket =
                null;

        try {
            String clean =
                    safe(peerHost);

            if (clean.isEmpty()) {
                return null;
            }

            InetAddress[] destinations =
                    InetAddress.getAllByName(
                            clean
                    );

            if (destinations == null) {
                return null;
            }

            for (InetAddress destination : destinations) {
                if (!(destination instanceof Inet4Address)) {
                    continue;
                }

                try {
                    routeSocket =
                            new DatagramSocket();

                    routeSocket.connect(
                            destination,
                            9
                    );

                    InetAddress local =
                            routeSocket.getLocalAddress();

                    if (
                            local instanceof Inet4Address
                                    && !local.isAnyLocalAddress()
                                    && !local.isLoopbackAddress()
                                    && !local.isLinkLocalAddress()
                    ) {
                        Inet4Address selected =
                                (Inet4Address) local;

                        Log.i(
                                TAG,
                                "Android route selected local IP "
                                        + selected.getHostAddress()
                                        + " for TV "
                                        + destination.getHostAddress()
                        );

                        return selected;
                    }

                } catch (Throwable routeError) {
                    Log.d(
                            TAG,
                            "Route lookup candidate failed: "
                                    + safeError(routeError)
                    );

                } finally {
                    if (routeSocket != null) {
                        try {
                            routeSocket.close();
                        } catch (Throwable ignored) {
                        }

                        routeSocket = null;
                    }
                }
            }

        } catch (Throwable error) {
            Log.d(
                    TAG,
                    "Route lookup failed: "
                            + safeError(error)
            );

        } finally {
            if (routeSocket != null) {
                try {
                    routeSocket.close();
                } catch (Throwable ignored) {
                }
            }
        }

        return null;
    }


    private Inet4Address findBestIpv4Address(
            String peerHost
    ) throws Exception {

        Inet4Address peer = parseIpv4(peerHost);

        ArrayList<Inet4Address> candidates =
                new ArrayList<Inet4Address>();

        Enumeration<NetworkInterface> interfaces =
                NetworkInterface.getNetworkInterfaces();

        if (interfaces != null) {
            while (interfaces.hasMoreElements()) {
                NetworkInterface network =
                        interfaces.nextElement();

                if (
                        network == null
                                || !network.isUp()
                                || network.isLoopback()
                ) {
                    continue;
                }

                Enumeration<InetAddress> addresses =
                        network.getInetAddresses();

                while (addresses.hasMoreElements()) {
                    InetAddress address =
                            addresses.nextElement();

                    if (
                            address instanceof Inet4Address
                                    && !address.isLoopbackAddress()
                                    && !address.isLinkLocalAddress()
                    ) {
                        candidates.add(
                                (Inet4Address) address
                        );
                    }
                }
            }
        }

        Inet4Address best = null;
        int bestScore = Integer.MIN_VALUE;

        for (Inet4Address candidate : candidates) {
            int score = 0;

            if (
                    peer != null
                            && same24(candidate, peer)
            ) {
                score += 1000;
            }

            if (isPrivate(candidate)) {
                score += 200;
            }

            if (
                    candidate.getHostAddress()
                            .startsWith("192.168.")
            ) {
                score += 30;
            }

            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }

        return best;
    }

    private Inet4Address parseIpv4(
            String host
    ) {
        try {
            String clean = safe(host);

            if (clean.isEmpty()) {
                return null;
            }

            InetAddress address =
                    InetAddress.getByName(clean);

            return address instanceof Inet4Address
                    ? (Inet4Address) address
                    : null;

        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean same24(
            Inet4Address first,
            Inet4Address second
    ) {
        if (first == null || second == null) {
            return false;
        }

        byte[] a = first.getAddress();
        byte[] b = second.getAddress();

        return a.length == 4
                && b.length == 4
                && a[0] == b[0]
                && a[1] == b[1]
                && a[2] == b[2];
    }

    private boolean isPrivate(
            Inet4Address address
    ) {
        byte[] bytes = address.getAddress();

        int a = bytes[0] & 0xff;
        int b = bytes[1] & 0xff;

        return a == 10
                || (
                a == 172
                        && b >= 16
                        && b <= 31
                )
                || (
                a == 192
                        && b == 168
                );
    }

    private static String detectMimeType(
            String supplied,
            File file
    ) {
        String value = safe(supplied);

        if (!value.isEmpty()) {
            return value;
        }

        String name =
                file == null ? "" : file.getName();

        int dot = name.lastIndexOf('.');

        if (
                dot >= 0
                        && dot < name.length() - 1
        ) {
            String extension =
                    name.substring(dot + 1)
                            .toLowerCase(Locale.US);

            String inferred =
                    MimeTypeMap.getSingleton()
                            .getMimeTypeFromExtension(
                                    extension
                            );

            if (
                    inferred != null
                            && !inferred.trim().isEmpty()
            ) {
                return inferred.trim();
            }

            if ("mkv".equals(extension)) {
                return "video/x-matroska";
            }
        }

        return "application/octet-stream";
    }

    private static String remoteAddressOf(
            Socket socket
    ) {
        if (
                socket == null
                        || socket.getInetAddress() == null
        ) {
            return "unknown";
        }

        String address =
                socket.getInetAddress()
                        .getHostAddress();

        return safe(address).isEmpty()
                ? "unknown"
                : address;
    }


    private static String safeError(
            Throwable error
    ) {
        if (error == null) {
            return "unknown";
        }

        String message =
                error.getMessage();

        if (
                message == null
                        || message.trim().isEmpty()
        ) {
            return error.getClass()
                    .getSimpleName();
        }

        return error.getClass()
                .getSimpleName()
                + ": "
                + message.trim();
    }


    private static String safeUrlSuffix(
            File file
    ) {
        if (file == null) {
            return "";
        }

        String name =
                file.getName();

        if (name == null) {
            return "";
        }

        int dot =
                name.lastIndexOf('.');

        if (
                dot < 0
                        || dot >= name.length() - 1
        ) {
            return "";
        }

        String extension =
                name.substring(
                        dot + 1
                ).trim()
                        .toLowerCase(
                                Locale.US
                        );

        if (!extension.matches("^[a-z0-9]{1,8}$")) {
            return "";
        }

        return "."
                + extension;
    }


    private static String safe(
            String value
    ) {
        return value == null ? "" : value.trim();
    }
}
