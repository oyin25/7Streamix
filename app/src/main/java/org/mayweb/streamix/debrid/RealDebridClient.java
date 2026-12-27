package org.mayweb.streamix.debrid;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.torrent.TorrServerFileResolver;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class RealDebridClient {

    private static final String BASE = "https://api.real-debrid.com/rest/1.0";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 16000;

    private final String token;

    public RealDebridClient(String token) {
        this.token = token == null ? "" : token.trim();
    }

    public static final class Account {
        public final String username;
        public final String type;
        public final String expiration;
        public final boolean premium;

        Account(String username, String type, String expiration) {
            this.username = safe(username);
            this.type = safe(type);
            this.expiration = safe(expiration);
            this.premium = "premium".equalsIgnoreCase(this.type);
        }
    }

    public static final class DebridResult {
        private final String torrentId;
        private final String directUrl;
        private final String fileName;
        private final long fileSize;

        DebridResult(String torrentId, String directUrl, String fileName, long fileSize) {
            this.torrentId = safe(torrentId);
            this.directUrl = safe(directUrl);
            this.fileName = safe(fileName);
            this.fileSize = Math.max(0L, fileSize);
        }

        public String getTorrentId() { return torrentId; }
        public String getDirectUrl() { return directUrl; }
        public String getFileName() { return fileName; }
        public long getFileSize() { return fileSize; }
    }

    public Account getAccount() throws Exception {
        JSONObject user = getJson(BASE + "/user");
        return new Account(
                user.optString("username", ""),
                user.optString("type", ""),
                user.optString("expiration", "")
        );
    }

    public DebridResult resolveTorrent(
            StreamSource source,
            TorrServerFileResolver.MediaContext mediaContext,
            boolean preferCached,
            long maxWaitMs) throws Exception {

        requireToken();

        if (source == null || !source.isTorrent()) {
            throw new Exception("Real-Debrid needs a torrent source.");
        }

        String magnet = buildMagnet(source);
        JSONObject added = postFormJson(
                BASE + "/torrents/addMagnet",
                "magnet=" + enc(magnet)
        );

        String torrentId = added.optString("id", "").trim();
        if (torrentId.isEmpty()) {
            throw new Exception("Real-Debrid did not return a torrent ID.");
        }

        try {
            JSONObject info = waitForFiles(torrentId, Math.min(10000L, Math.max(5000L, maxWaitMs / 3L)));
            JSONObject selectedFile = chooseFile(info.optJSONArray("files"), source, mediaContext);

            if (selectedFile == null) {
                throw new Exception("Real-Debrid could not identify the requested video file.");
            }

            int fileId = selectedFile.optInt("id", -1);
            if (fileId <= 0) {
                throw new Exception("Real-Debrid returned an invalid file ID.");
            }

            postForm(
                    BASE + "/torrents/selectFiles/" + encPath(torrentId),
                    "files=" + fileId
            );

            long deadline = System.currentTimeMillis() + Math.max(10000L, maxWaitMs);
            JSONObject readyInfo = null;

            while (System.currentTimeMillis() < deadline) {
                JSONObject current = getJson(BASE + "/torrents/info/" + encPath(torrentId));
                String status = current.optString("status", "").trim().toLowerCase(Locale.US);
                JSONArray links = current.optJSONArray("links");

                if (links != null && links.length() > 0) {
                    readyInfo = current;
                    break;
                }

                if ("magnet_error".equals(status)
                        || "error".equals(status)
                        || "virus".equals(status)
                        || "dead".equals(status)) {
                    throw new Exception("Real-Debrid rejected this torrent source (" + status + ").");
                }

                if (preferCached && "downloading".equals(status)) {
                    int progress = current.optInt("progress", 0);
                    if (progress < 100 && System.currentTimeMillis() + 2500L >= deadline) {
                        throw new Exception("This torrent is not cached on Real-Debrid yet.");
                    }
                }

                sleep(650L);
            }

            if (readyInfo == null) {
                throw new Exception(
                        preferCached
                                ? "This torrent is not ready in Real-Debrid cache."
                                : "Real-Debrid is still preparing this torrent."
                );
            }

            JSONArray links = readyInfo.optJSONArray("links");
            if (links == null || links.length() == 0) {
                throw new Exception("Real-Debrid returned no playback link.");
            }

            String restricted = links.optString(0, "").trim();
            if (restricted.isEmpty()) {
                throw new Exception("Real-Debrid returned an empty playback link.");
            }

            JSONObject unrestricted = postFormJson(
                    BASE + "/unrestrict/link",
                    "link=" + enc(restricted)
            );

            String download = unrestricted.optString("download", "").trim();
            if (download.isEmpty()) {
                throw new Exception("Real-Debrid could not generate a direct playback URL.");
            }

            String filename = unrestricted.optString(
                    "filename",
                    basename(selectedFile.optString("path", source.getFilename()))
            );

            long size = unrestricted.optLong(
                    "filesize",
                    selectedFile.optLong("bytes", source.getSizeBytes())
            );

            return new DebridResult(torrentId, download, filename, size);

        } catch (Exception error) {
            deleteTorrentQuietly(torrentId);
            throw error;
        }
    }

    public void deleteTorrentQuietly(String torrentId) {
        if (torrentId == null || torrentId.trim().isEmpty() || token.isEmpty()) return;
        HttpURLConnection connection = null;
        try {
            connection = open(BASE + "/torrents/delete/" + encPath(torrentId), "DELETE");
            connection.getResponseCode();
        } catch (Exception ignored) {
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private JSONObject waitForFiles(String torrentId, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + Math.max(5000L, timeoutMs);
        JSONObject last = null;

        while (System.currentTimeMillis() < deadline) {
            last = getJson(BASE + "/torrents/info/" + encPath(torrentId));
            JSONArray files = last.optJSONArray("files");
            if (files != null && files.length() > 0) return last;

            String status = last.optString("status", "").toLowerCase(Locale.US);
            if ("magnet_error".equals(status) || "error".equals(status) || "dead".equals(status)) {
                throw new Exception("Real-Debrid could not read torrent metadata.");
            }

            sleep(500L);
        }

        throw new Exception("Real-Debrid torrent metadata took too long.");
    }

    private JSONObject chooseFile(
            JSONArray files,
            StreamSource source,
            TorrServerFileResolver.MediaContext mediaContext) {

        if (files == null || files.length() == 0) return null;

        String wantedFilename = basename(source.getFilename()).toLowerCase(Locale.US);

        if (!wantedFilename.isEmpty()) {
            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null) continue;
                String candidate = basename(file.optString("path", "")).toLowerCase(Locale.US);
                if (wantedFilename.equals(candidate)) return file;
            }

            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null) continue;
                String candidate = basename(file.optString("path", "")).toLowerCase(Locale.US);
                if (candidate.contains(wantedFilename) || wantedFilename.contains(candidate)) return file;
            }
        }

        if (mediaContext != null && mediaContext.isSeries() && mediaContext.episode > 0) {
            String sxe = String.format(Locale.US, "s%02de%02d", mediaContext.season, mediaContext.episode);
            String x = mediaContext.season + "x" + String.format(Locale.US, "%02d", mediaContext.episode);

            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null) continue;
                String path = file.optString("path", "").toLowerCase(Locale.US);
                if (isVideo(path) && (path.contains(sxe) || path.contains(x))) return file;
            }
        }

        int fileIdx = source.getFileIdx();
        if (fileIdx >= 0 && fileIdx < files.length()) {
            JSONObject indexed = files.optJSONObject(fileIdx);
            if (indexed != null && isVideo(indexed.optString("path", ""))) return indexed;
        }

        JSONObject largest = null;
        long largestSize = -1L;

        for (int i = 0; i < files.length(); i++) {
            JSONObject file = files.optJSONObject(i);
            if (file == null) continue;
            String path = file.optString("path", "");
            if (!isVideo(path)) continue;
            long size = file.optLong("bytes", 0L);
            if (size > largestSize) {
                largest = file;
                largestSize = size;
            }
        }

        return largest;
    }

    private String buildMagnet(StreamSource source) throws Exception {
        String hash = source.getInfoHash() == null ? "" : source.getInfoHash().trim();
        if (hash.isEmpty()) throw new Exception("Torrent source has no info hash.");

        StringBuilder magnet = new StringBuilder("magnet:?xt=urn:btih:");
        magnet.append(hash);

        List<String> trackers = new ArrayList<String>();
        if (source.getTorrentSources() != null) trackers.addAll(source.getTorrentSources());

        for (String raw : trackers) {
            if (raw == null) continue;
            String tracker = raw.trim();
            if (tracker.toLowerCase(Locale.US).startsWith("tracker:")) {
                tracker = tracker.substring("tracker:".length()).trim();
            }
            if (tracker.isEmpty()) continue;
            if (!tracker.contains("://")) continue;
            magnet.append("&tr=").append(enc(tracker));
        }

        return magnet.toString();
    }

    private JSONObject getJson(String address) throws Exception {
        HttpURLConnection connection = open(address, "GET");
        try {
            int code = connection.getResponseCode();
            String body = read(connection);
            if (code < 200 || code >= 300) throw apiError(code, body);
            return body.trim().isEmpty() ? new JSONObject() : new JSONObject(body);
        } finally {
            connection.disconnect();
        }
    }

    private JSONObject postFormJson(String address, String form) throws Exception {
        String body = postForm(address, form);
        return body.trim().isEmpty() ? new JSONObject() : new JSONObject(body);
    }

    private String postForm(String address, String form) throws Exception {
        HttpURLConnection connection = open(address, "POST");
        OutputStream output = null;
        try {
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            byte[] payload = form.getBytes("UTF-8");
            output = connection.getOutputStream();
            output.write(payload);
            output.flush();

            int code = connection.getResponseCode();
            String body = read(connection);

            if (!((code >= 200 && code < 300) || code == 202)) {
                throw apiError(code, body);
            }

            return body;
        } finally {
            if (output != null) try { output.close(); } catch (Exception ignored) {}
            connection.disconnect();
        }
    }

    private HttpURLConnection open(String address, String method) throws Exception {
        requireToken();
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(READ_TIMEOUT_MS);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "Streamix-Android");
        return connection;
    }

    private Exception apiError(int code, String body) {
        String message = "Real-Debrid request failed (HTTP " + code + ").";
        try {
            JSONObject object = new JSONObject(body == null ? "" : body);
            String detail = object.optString("error", "").trim();
            if (!detail.isEmpty()) message = detail;
        } catch (Exception ignored) {
        }
        return new Exception(message);
    }

    private String read(HttpURLConnection connection) throws Exception {
        InputStream stream = connection.getResponseCode() >= 400
                ? connection.getErrorStream()
                : connection.getInputStream();
        if (stream == null) return "";

        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"));
        StringBuilder out = new StringBuilder();
        String line;
        while ((line = reader.readLine()) != null) out.append(line).append('\n');
        reader.close();
        return out.toString();
    }

    private void requireToken() throws Exception {
        if (token.isEmpty()) throw new Exception("Real-Debrid API token is not configured.");
    }

    private static String enc(String value) throws Exception {
        return URLEncoder.encode(value == null ? "" : value, "UTF-8");
    }

    private static String encPath(String value) throws Exception {
        return enc(value).replace("+", "%20");
    }

    private static boolean isVideo(String path) {
        String value = safe(path).toLowerCase(Locale.US);
        return value.endsWith(".mkv") || value.endsWith(".mp4") || value.endsWith(".m4v")
                || value.endsWith(".avi") || value.endsWith(".webm") || value.endsWith(".mov")
                || value.endsWith(".ts") || value.endsWith(".m2ts") || value.endsWith(".mts")
                || value.endsWith(".mpg") || value.endsWith(".mpeg") || value.endsWith(".vob")
                || value.endsWith(".wmv") || value.endsWith(".flv");
    }

    private static String basename(String path) {
        String value = safe(path).replace('\\', '/');
        int slash = value.lastIndexOf('/');
        return slash >= 0 && slash + 1 < value.length() ? value.substring(slash + 1) : value;
    }

    private static void sleep(long ms) throws Exception {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new Exception("Real-Debrid request cancelled.");
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
