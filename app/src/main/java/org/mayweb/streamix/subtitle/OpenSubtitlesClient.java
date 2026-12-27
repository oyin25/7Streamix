package org.mayweb.streamix.subtitle;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.settings.StreamixSettings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Built-in Streamix subtitle client backed by Stremio's OpenSubtitles v3 addon.
 *
 * No OpenSubtitles application API key, username, password or bearer token is
 * required by Streamix. The addon is queried with the same IMDb-style IDs used
 * by Stremio:
 *
 * movie  -> /subtitles/movie/tt1234567.json
 * series -> /subtitles/series/tt1234567:1:2.json
 */
public final class OpenSubtitlesClient {

    private static final String TAG = "StreamixOpenSubs";
    private static final String ADDON_BASE = "https://opensubtitles-v3.strem.io";
    private static final String MANIFEST_URL = ADDON_BASE + "/manifest.json";

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final long MAX_SUBTITLE_BYTES = 10L * 1024L * 1024L;

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private OpenSubtitlesClient() {
    }

    public static final class SearchRequest {
        public final String imdbId;
        public final long tmdbId;
        public final int episodeTmdbId;
        public final boolean series;
        public final int seasonNumber;
        public final int episodeNumber;
        public final String title;
        public final String year;
        public final String languageCode;

        public SearchRequest(
                String imdbId,
                long tmdbId,
                int episodeTmdbId,
                boolean series,
                int seasonNumber,
                int episodeNumber,
                String title,
                String year,
                String languageCode) {

            this.imdbId = normalizeImdbId(imdbId);
            this.tmdbId = Math.max(0L, tmdbId);
            this.episodeTmdbId = Math.max(0, episodeTmdbId);
            this.series = series;
            this.seasonNumber = seasonNumber;
            this.episodeNumber = episodeNumber;
            this.title = clean(title);
            this.year = clean(year);
            this.languageCode = normalizeLanguage(languageCode);
        }
    }

    public static final class DownloadedSubtitle {
        public final File file;
        public final String languageCode;
        public final String languageName;
        public final String sourceFileName;
        public final int remainingDownloads;

        DownloadedSubtitle(
                File file,
                String languageCode,
                String languageName,
                String sourceFileName,
                int remainingDownloads) {
            this.file = file;
            this.languageCode = languageCode;
            this.languageName = languageName;
            this.sourceFileName = sourceFileName;
            this.remainingDownloads = remainingDownloads;
        }
    }

    public interface Callback {
        void onSuccess(DownloadedSubtitle subtitle);
        void onNotFound();
        void onError(String message, boolean configurationError);
    }

    public static final class SubtitleResult {
        public final String id;
        public final String url;
        public final String languageCode;
        public final String languageName;
        public final String fileName;
        public final String releaseName;
        public final String releaseFormat;
        public final String releaseGroup;
        public final int fpsMilli;
        public final int season;
        public final int episode;
        public final int score;

        SubtitleResult(SubtitleCandidate candidate) {
            this.id = candidate.id;
            this.url = candidate.url;
            this.languageCode = candidate.language;
            this.languageName = languageDisplayName(candidate.language);
            this.fileName = candidate.fileName;
            this.releaseName = candidate.releaseName;
            this.releaseFormat = candidate.releaseFormat;
            this.releaseGroup = candidate.releaseGroup;
            this.fpsMilli = candidate.fpsMilli;
            this.season = candidate.season;
            this.episode = candidate.episode;
            this.score = candidate.score;
        }

        public String stableKey() {
            if (id != null && !id.trim().isEmpty()) return "id_" + id.trim();
            if (url != null && !url.trim().isEmpty()) {
                return "url_" + Integer.toHexString(url.trim().hashCode());
            }
            if (fileName != null && !fileName.trim().isEmpty()) {
                return "file_" + Integer.toHexString(fileName.trim().hashCode());
            }
            return "";
        }
    }

    public interface SearchCallback {
        void onSuccess(List<SubtitleResult> results);
        void onError(String message, boolean configurationError);
    }

    public interface TestCallback {
        void onResult(boolean success, String message);
    }

    private static final class SubtitleCandidate {
        String id;
        String url;
        String language;
        String fileName;
        String releaseName;
        String releaseFormat;
        String releaseGroup;
        int fpsMilli;
        int season;
        int episode;
        int score;
    }

    private static final class HttpResult {
        int code;
        String body;
    }

    /**
     * Kept only for source compatibility with older Streamix builds.
     * The Stremio OpenSubtitles v3 provider does not require an app API key.
     */
    @Deprecated
    public static boolean hasAppApiKey() {
        return true;
    }

    public static void testConfiguration(final Context context, final TestCallback callback) {
        if (context == null || callback == null) return;

        final Context app = context.getApplicationContext();

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    HttpResult response = request(app, MANIFEST_URL, "application/json");
                    if (response.code < 200 || response.code >= 300) {
                        postTest(
                                callback,
                                false,
                                "OpenSubtitles provider returned HTTP " + response.code + "."
                        );
                        return;
                    }

                    JSONObject manifest = new JSONObject(response.body);
                    if (!manifestSupportsSubtitles(manifest)) {
                        postTest(callback, false, "OpenSubtitles provider is online but did not advertise subtitle support.");
                        return;
                    }

                    postTest(callback, true, "OpenSubtitles via Stremio is ready. No account or API key is required.");
                } catch (Exception error) {
                    Log.w(TAG, "Subtitle provider test failed", error);
                    postTest(callback, false, safeMessage(error, "Unable to reach the OpenSubtitles provider."));
                }
            }
        });
    }

    public static void search(
            final Context context,
            final SearchRequest request,
            final SearchCallback callback) {

        if (context == null || request == null || callback == null) return;

        if (!StreamixSettings.isOnlineSubtitlesEnabled(context)) {
            postSearchError(callback, "Online subtitles are disabled in Streamix Settings.", true);
            return;
        }

        if (!isValidImdbId(request.imdbId)) {
            postSearchSuccess(callback, Collections.<SubtitleResult>emptyList());
            return;
        }

        final Context app = context.getApplicationContext();

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<SubtitleCandidate> candidates = searchCandidates(app, request);
                    ArrayList<SubtitleResult> results = new ArrayList<>();
                    for (SubtitleCandidate candidate : candidates) {
                        if (candidate != null) results.add(new SubtitleResult(candidate));
                    }
                    postSearchSuccess(callback, results);
                } catch (ProviderException error) {
                    postSearchError(callback, error.getMessage(), error.configurationError);
                } catch (Exception error) {
                    Log.w(TAG, "Subtitle catalogue request failed", error);
                    postSearchError(callback, safeMessage(error, "Unable to load online subtitles right now."), false);
                }
            }
        });
    }

    public static void download(
            final Context context,
            final SearchRequest request,
            final SubtitleResult result,
            final Callback callback) {

        if (context == null || request == null || result == null || callback == null) return;

        if (!StreamixSettings.isOnlineSubtitlesEnabled(context)) {
            callback.onError("Online subtitles are disabled in Streamix Settings.", true);
            return;
        }

        if (!isValidImdbId(request.imdbId)) {
            postNotFound(callback);
            return;
        }

        if (!isSafeSubtitleUrl(result.url)) {
            postError(callback, "OpenSubtitles returned an invalid subtitle URL.", false);
            return;
        }

        final Context app = context.getApplicationContext();

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    File cached = findCachedExactSubtitle(app, request, result);
                    if (cached != null) {
                        postSuccess(callback, new DownloadedSubtitle(
                                cached,
                                result.languageCode,
                                result.languageName,
                                result.fileName,
                                -1
                        ));
                        return;
                    }

                    File subtitleFile = downloadRawSubtitle(
                            app,
                            result.url,
                            request,
                            result.languageCode,
                            result.fileName,
                            exactCacheBaseName(request, result)
                    );

                    postSuccess(callback, new DownloadedSubtitle(
                            subtitleFile,
                            result.languageCode,
                            result.languageName,
                            result.fileName,
                            -1
                    ));
                } catch (ProviderException error) {
                    postError(callback, error.getMessage(), error.configurationError);
                } catch (Exception error) {
                    Log.w(TAG, "Selected subtitle download failed", error);
                    postError(callback, safeMessage(error, "Unable to download this subtitle right now."), false);
                }
            }
        });
    }

    public static void downloadBest(
            final Context context,
            final SearchRequest request,
            final Callback callback) {

        if (context == null || request == null || callback == null) return;

        if (!StreamixSettings.isOnlineSubtitlesEnabled(context)) {
            callback.onError("Online subtitles are disabled in Streamix Settings.", true);
            return;
        }

        if (request.languageCode.isEmpty()) {
            callback.onError("No subtitle language was selected.", true);
            return;
        }

        if (!isValidImdbId(request.imdbId)) {
            postNotFound(callback);
            return;
        }

        final Context app = context.getApplicationContext();

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    File cachedFile = findCachedSubtitle(app, request);
                    if (cachedFile != null) {
                        postSuccess(
                                callback,
                                new DownloadedSubtitle(
                                        cachedFile,
                                        request.languageCode,
                                        StreamixSettings.subtitleLanguageLabel(request.languageCode),
                                        cachedFile.getName(),
                                        -1
                                )
                        );
                        return;
                    }

                    SubtitleCandidate candidate = searchBest(app, request);
                    if (candidate == null || candidate.url.isEmpty()) {
                        postNotFound(callback);
                        return;
                    }

                    File subtitleFile = downloadRawSubtitle(
                            app,
                            candidate.url,
                            request,
                            candidate.language,
                            candidate.fileName
                    );

                    postSuccess(
                            callback,
                            new DownloadedSubtitle(
                                    subtitleFile,
                                    candidate.language,
                                    StreamixSettings.subtitleLanguageLabel(candidate.language),
                                    candidate.fileName,
                                    -1
                            )
                    );
                } catch (ProviderException error) {
                    postError(callback, error.getMessage(), error.configurationError);
                } catch (Exception error) {
                    Log.w(TAG, "Automatic subtitle request failed", error);
                    postError(callback, safeMessage(error, "Unable to download subtitles right now."), false);
                }
            }
        });
    }

    private static SubtitleCandidate searchBest(
            Context context,
            SearchRequest request) throws Exception {

        List<SubtitleCandidate> candidates = searchCandidates(context, request);
        SubtitleCandidate best = null;

        for (SubtitleCandidate candidate : candidates) {
            if (candidate == null) continue;
            if (!request.languageCode.isEmpty()
                    && !request.languageCode.equals(candidate.language)) {
                continue;
            }
            if (best == null || candidate.score > best.score) {
                best = candidate;
            }
        }

        return best;
    }

    private static List<SubtitleCandidate> searchCandidates(
            Context context,
            SearchRequest request) throws Exception {

        String endpoint = buildSubtitleEndpoint(request);
        if (endpoint.isEmpty()) return Collections.emptyList();

        HttpResult response = request(context, endpoint, "application/json");

        if (response.code == 404) return Collections.emptyList();

        if (response.code < 200 || response.code >= 300) {
            throw new ProviderException(
                    "OpenSubtitles provider returned HTTP " + response.code + ".",
                    false
            );
        }

        JSONObject root = new JSONObject(response.body);
        JSONArray subtitles = root.optJSONArray("subtitles");
        if (subtitles == null || subtitles.length() == 0) {
            return Collections.emptyList();
        }

        ArrayList<SubtitleCandidate> results = new ArrayList<>();

        for (int i = 0; i < subtitles.length(); i++) {
            JSONObject item = subtitles.optJSONObject(i);
            if (item == null) continue;

            String candidateLanguage = normalizeLanguage(item.optString("lang", ""));
            if (candidateLanguage.isEmpty()) continue;

            if (!request.languageCode.isEmpty()
                    && !request.languageCode.equals(candidateLanguage)) {
                continue;
            }

            String url = clean(item.optString("url", ""));
            if (!isSafeSubtitleUrl(url)) continue;

            String fileName = clean(item.optString("subtitleFileName", ""));
            if (!isSupportedSubtitleFile(fileName)) continue;

            SubtitleCandidate candidate = new SubtitleCandidate();
            candidate.id = clean(item.optString("id", ""));
            candidate.url = url;
            candidate.language = candidateLanguage;
            candidate.fileName = fileName.isEmpty() ? "subtitle.srt" : fileName;
            candidate.releaseName = clean(item.optString("movieReleaseName", ""));
            candidate.releaseFormat = clean(item.optString("releaseFormat", ""));
            candidate.releaseGroup = clean(item.optString("releaseGroup", ""));
            candidate.fpsMilli = Math.max(0, item.optInt("fpsMilli", 0));
            candidate.season = Math.max(0, item.optInt("season", 0));
            candidate.episode = Math.max(0, item.optInt("episode", 0));
            candidate.score = scoreCandidate(request, candidate);
            results.add(candidate);
        }

        Collections.sort(results, new Comparator<SubtitleCandidate>() {
            @Override
            public int compare(SubtitleCandidate a, SubtitleCandidate b) {
                int byScore = Integer.compare(b.score, a.score);
                if (byScore != 0) return byScore;

                String aLang = languageDisplayName(a.language);
                String bLang = languageDisplayName(b.language);
                int byLanguage = aLang.compareToIgnoreCase(bLang);
                if (byLanguage != 0) return byLanguage;

                return a.fileName.compareToIgnoreCase(b.fileName);
            }
        });

        return results;
    }

    private static String buildSubtitleEndpoint(SearchRequest request) {
        if (request == null || !isValidImdbId(request.imdbId)) return "";

        if (request.series) {
            if (request.seasonNumber < 0 || request.episodeNumber <= 0) return "";

            return ADDON_BASE
                    + "/subtitles/series/"
                    + request.imdbId
                    + ":"
                    + request.seasonNumber
                    + ":"
                    + request.episodeNumber
                    + ".json";
        }

        return ADDON_BASE
                + "/subtitles/movie/"
                + request.imdbId
                + ".json";
    }

    private static int scoreCandidate(
            SearchRequest request,
            SubtitleCandidate candidate) {

        int score = 0;

        String lowerName = candidate.fileName.toLowerCase(Locale.US);
        if (lowerName.endsWith(".srt")) score += 5000;
        else if (lowerName.endsWith(".vtt")) score += 4000;
        else if (lowerName.endsWith(".ass") || lowerName.endsWith(".ssa")) score += 3000;

        String normalizedTitle = normalizeText(request.title);
        String normalizedRelease = normalizeText(candidate.releaseName);
        String normalizedFile = normalizeText(stripExtension(candidate.fileName));

        if (!normalizedTitle.isEmpty()) {
            if (normalizedRelease.contains(normalizedTitle)) score += 1200;
            if (normalizedFile.contains(normalizedTitle)) score += 900;
        }

        if (request.year.matches("\\d{4}")) {
            if (normalizedRelease.contains(request.year)) score += 500;
            if (normalizedFile.contains(request.year)) score += 350;
        }

        if (request.series) {
            if (candidate.season > 0 && candidate.season == request.seasonNumber) score += 500;
            if (candidate.episode > 0 && candidate.episode == request.episodeNumber) score += 700;
        }

        if (!candidate.releaseFormat.isEmpty()) score += 20;
        if (!candidate.releaseGroup.isEmpty()) score += 10;
        if (candidate.fpsMilli > 0) score += 5;

        return score;
    }

    private static File downloadRawSubtitle(
            Context context,
            String link,
            SearchRequest request,
            String language,
            String sourceName) throws Exception {

        return downloadRawSubtitle(
                context,
                link,
                request,
                language,
                sourceName,
                cacheBaseName(request, language)
        );
    }

    private static File downloadRawSubtitle(
            Context context,
            String link,
            SearchRequest request,
            String language,
            String sourceName,
            String targetBaseName) throws Exception {

        HttpURLConnection connection = null;
        InputStream input = null;
        FileOutputStream output = null;
        File temp = null;

        try {
            URL url = new URL(link);
            if (!"https".equalsIgnoreCase(url.getProtocol())) {
                throw new ProviderException("Subtitle provider returned an unsafe download URL.", false);
            }

            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", userAgent(context));
            connection.setRequestProperty("Accept", "text/plain,*/*;q=0.8");

            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new ProviderException("Subtitle file download failed with HTTP " + code + ".", false);
            }

            File directory = autoSubtitleDirectory(context);
            if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory()) {
                throw new Exception("Unable to create subtitle storage folder.");
            }

            String extension = subtitleExtension(sourceName);
            String baseName = clean(targetBaseName).replaceAll("[^A-Za-z0-9_-]+", "_");
            if (baseName.isEmpty()) baseName = cacheBaseName(request, language);
            temp = new File(directory, baseName + ".part");
            File finalFile = new File(directory, baseName + extension);

            input = connection.getInputStream();
            output = new FileOutputStream(temp, false);

            byte[] buffer = new byte[8192];
            long total = 0L;
            int read;

            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_SUBTITLE_BYTES) {
                    throw new Exception("Subtitle file is unexpectedly large.");
                }
                output.write(buffer, 0, read);
            }

            output.flush();

            if (total < 8L) {
                throw new Exception("Downloaded subtitle file is empty.");
            }

            closeQuietly(output);
            output = null;
            closeQuietly(input);
            input = null;

            if (!temp.renameTo(finalFile)) {
                copyFile(temp, finalFile);
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }

            return finalFile;
        } finally {
            closeQuietly(output);
            closeQuietly(input);
            if (connection != null) connection.disconnect();
            if (temp != null && temp.isFile() && temp.getName().endsWith(".part")) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    private static HttpResult request(
            Context context,
            String url,
            String accept) throws Exception {

        HttpURLConnection connection = null;
        InputStream input = null;
        OutputStream output = null;

        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", userAgent(context));
            connection.setRequestProperty("Accept", accept == null ? "application/json" : accept);

            int code = connection.getResponseCode();
            input = code >= 200 && code < 400
                    ? connection.getInputStream()
                    : connection.getErrorStream();

            HttpResult result = new HttpResult();
            result.code = code;
            result.body = input != null ? readString(input) : "";
            return result;
        } finally {
            closeQuietly(output);
            closeQuietly(input);
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean manifestSupportsSubtitles(JSONObject manifest) {
        if (manifest == null) return false;

        JSONArray resources = manifest.optJSONArray("resources");
        if (resources == null) return false;

        for (int i = 0; i < resources.length(); i++) {
            Object item = resources.opt(i);
            if (item instanceof String) {
                if ("subtitles".equalsIgnoreCase(clean((String) item))) return true;
            } else if (item instanceof JSONObject) {
                String name = clean(((JSONObject) item).optString("name", ""));
                if ("subtitles".equalsIgnoreCase(name)) return true;
            }
        }

        return false;
    }

    private static boolean isSafeSubtitleUrl(String value) {
        try {
            URL url = new URL(clean(value));
            return "https".equalsIgnoreCase(url.getProtocol())
                    && url.getHost() != null
                    && !url.getHost().trim().isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isSupportedSubtitleFile(String fileName) {
        String lower = clean(fileName).toLowerCase(Locale.US);
        if (lower.isEmpty()) return true;
        return lower.endsWith(".srt")
                || lower.endsWith(".vtt")
                || lower.endsWith(".ass")
                || lower.endsWith(".ssa");
    }

    private static String normalizeLanguage(String value) {
        String raw = clean(value).toLowerCase(Locale.US);
        if (raw.isEmpty()) return "";

        if ("pob".equals(raw) || "pb".equals(raw)) return "pt";

        String known = StreamixSettings.subtitleLanguageCode(raw);
        if (!known.isEmpty()) return known;

        if (raw.matches("[a-z]{3}")) {
            String[] iso2 = Locale.getISOLanguages();
            for (String code : iso2) {
                try {
                    Locale locale = new Locale(code);
                    if (raw.equalsIgnoreCase(locale.getISO3Language())) {
                        return code.toLowerCase(Locale.US);
                    }
                } catch (MissingResourceException ignored) {
                }
            }
        }

        return raw.matches("[a-z]{2,3}") ? raw : "";
    }

    private static String languageDisplayName(String languageCode) {
        String code = normalizeLanguage(languageCode);
        if (code.isEmpty()) return "Subtitle";

        String known = StreamixSettings.subtitleLanguageLabel(code);
        if (!known.equalsIgnoreCase(code)) return known;

        try {
            Locale locale = new Locale(code);
            String display = clean(locale.getDisplayLanguage(Locale.ENGLISH));
            if (!display.isEmpty() && !display.equalsIgnoreCase(code)) {
                return display;
            }
        } catch (Throwable ignored) {
        }

        return code.toUpperCase(Locale.US);
    }

    private static String normalizeImdbId(String value) {
        String imdb = clean(value).toLowerCase(Locale.US);
        if (imdb.matches("tt\\d+")) return imdb;
        if (imdb.matches("\\d+")) return "tt" + imdb;
        return "";
    }

    private static boolean isValidImdbId(String value) {
        return value != null && value.matches("tt\\d+");
    }

    private static File autoSubtitleDirectory(Context context) {
        return new File(context.getFilesDir(), "streamix_auto_subtitles");
    }

    private static File findCachedSubtitle(Context context, SearchRequest request) {
        File directory = autoSubtitleDirectory(context);
        if (!directory.isDirectory()) return null;

        String base = cacheBaseName(request, request.languageCode);
        String[] extensions = new String[]{".srt", ".vtt", ".ass", ".ssa"};

        for (String extension : extensions) {
            File file = new File(directory, base + extension);
            if (file.isFile() && file.length() >= 8L) return file;
        }

        return null;
    }

    private static File findCachedExactSubtitle(
            Context context,
            SearchRequest request,
            SubtitleResult result) {

        File directory = autoSubtitleDirectory(context);
        if (!directory.isDirectory()) return null;

        String base = exactCacheBaseName(request, result);
        String extension = subtitleExtension(result.fileName);
        File file = new File(directory, base + extension);
        return file.isFile() && file.length() >= 8L ? file : null;
    }

    private static String exactCacheBaseName(
            SearchRequest request,
            SubtitleResult result) {

        String key = result != null ? clean(result.stableKey()) : "";
        if (key.isEmpty()) key = "selected";

        key = key.replaceAll("[^A-Za-z0-9_-]+", "_");
        if (key.length() > 64) key = key.substring(0, 64);

        String language = result != null ? result.languageCode : "und";
        return cacheBaseName(request, language) + "_os_" + key;
    }

    private static String cacheBaseName(SearchRequest request, String language) {
        String identity;

        if (request.series) {
            if (request.episodeTmdbId > 0) {
                identity = "episode_tmdb_" + request.episodeTmdbId;
            } else if (request.tmdbId > 0) {
                identity = "tv_" + request.tmdbId
                        + "_s" + request.seasonNumber
                        + "e" + request.episodeNumber;
            } else if (!request.imdbId.isEmpty()) {
                identity = request.imdbId
                        + "_s" + request.seasonNumber
                        + "e" + request.episodeNumber;
            } else {
                identity = request.title + "_s" + request.seasonNumber + "e" + request.episodeNumber;
            }
        } else if (request.tmdbId > 0) {
            identity = "movie_tmdb_" + request.tmdbId;
        } else if (!request.imdbId.isEmpty()) {
            identity = request.imdbId;
        } else {
            identity = request.title + "_" + request.year;
        }

        identity = clean(identity).replaceAll("[^A-Za-z0-9_-]+", "_");
        if (identity.isEmpty()) identity = "streamix";

        String lang = clean(language).toLowerCase(Locale.US).replaceAll("[^a-z0-9_-]", "");
        if (lang.isEmpty()) lang = "und";

        return identity + "_" + lang;
    }

    private static String subtitleExtension(String sourceName) {
        String lower = clean(sourceName).toLowerCase(Locale.US);
        if (lower.endsWith(".vtt")) return ".vtt";
        if (lower.endsWith(".ass")) return ".ass";
        if (lower.endsWith(".ssa")) return ".ssa";
        return ".srt";
    }

    private static String normalizeText(String value) {
        String text = clean(value).toLowerCase(Locale.US);
        return text
                .replace('&', ' ')
                .replaceAll("['’`]", "")
                .replaceAll("[^a-z0-9]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String stripExtension(String value) {
        String name = clean(value);
        int dot = name.lastIndexOf('.');
        if (dot > 0) return name.substring(0, dot);
        return name;
    }

    private static String userAgent(Context context) {
        String version = "1.0";
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (info != null && info.versionName != null && !info.versionName.trim().isEmpty()) {
                version = info.versionName.trim();
            }
        } catch (Exception ignored) {
        }
        return "Streamix v" + version;
    }

    private static String readString(InputStream input) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void copyFile(File source, File destination) throws Exception {
        InputStream input = null;
        FileOutputStream output = null;
        try {
            input = new FileInputStream(source);
            output = new FileOutputStream(destination, false);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            output.flush();
        } finally {
            closeQuietly(output);
            closeQuietly(input);
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private static String safeMessage(Throwable error, String fallback) {
        if (error == null || error.getMessage() == null || error.getMessage().trim().isEmpty()) {
            return fallback;
        }
        return error.getMessage().trim();
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (Exception ignored) {
        }
    }

    private static void postSuccess(final Callback callback, final DownloadedSubtitle subtitle) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onSuccess(subtitle);
            }
        });
    }

    private static void postNotFound(final Callback callback) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onNotFound();
            }
        });
    }

    private static void postError(
            final Callback callback,
            final String message,
            final boolean configurationError) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(message, configurationError);
            }
        });
    }

    private static void postTest(
            final TestCallback callback,
            final boolean success,
            final String message) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onResult(success, message);
            }
        });
    }

    private static void postSearchSuccess(
            final SearchCallback callback,
            final List<SubtitleResult> results) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onSuccess(
                        results != null
                                ? results
                                : Collections.<SubtitleResult>emptyList()
                );
            }
        });
    }

    private static void postSearchError(
            final SearchCallback callback,
            final String message,
            final boolean configurationError) {

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(message, configurationError);
            }
        });
    }

    private static final class ProviderException extends Exception {
        final boolean configurationError;

        ProviderException(String message, boolean configurationError) {
            super(message);
            this.configurationError = configurationError;
        }
    }
}
