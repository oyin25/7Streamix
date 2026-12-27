package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Durable, no-UI synchronization for work created when PlayerActivity closes.
 *
 * Design goals:
 * 1. Navigation is never blocked by network I/O.
 * 2. Final playback progress survives Activity destruction and, when possible,
 *    process death through a tiny SharedPreferences queue.
 * 3. The most recent close snapshot wins if the same title is closed again
 *    while an older network request is still in flight.
 * 4. Progress-version conflicts are refreshed and retried safely.
 * 5. Lease release is best-effort only; the backend lease timeout remains the
 *    final safety net for killed processes/offline devices.
 *
 * This intentionally does NOT use a foreground service. A foreground service
 * would require a user-visible persistent notification for work that normally
 * lasts only a few milliseconds/seconds. It also does not require WorkManager,
 * keeping this helper compatible with the existing Sketchware project setup.
 */
public final class StreamixPlaybackCloseSync {

    private static final String TAG = "StreamixCloseSync";
    private static final String PREFS = "streamix_playback_close_sync";
    private static final String JOB_PREFIX = "progress_job_";
    private static final String MARKER_PREFIX = "recent_progress_";
    private static final long OPTIMISTIC_MARKER_TTL_MS = 5L * 60L * 1000L;

    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 12_000;

    private static final long BASE_RETRY_MS = 10_000L;
    private static final long MAX_RETRY_MS = 15L * 60L * 1000L;

    /*
     * A single serialized lane prevents a burst of close/retry requests from
     * competing with each other. Delayed retry support keeps transient network
     * failures self-healing while the app process remains alive.
     */
    private static final ScheduledExecutorService EXECUTOR =
            Executors.newSingleThreadScheduledExecutor();

    /*
     * De-duplicate only the exact same persisted job generation. A newer close
     * snapshot gets a new job_id and may queue immediately even if an older
     * generation is still running. Generation checks prevent the older request
     * from deleting or mutating the newer snapshot.
     */
    private static final Set<String> SCHEDULED_PROGRESS_RUNS =
            new HashSet<String>();

    private static final Set<String> ACTIVE_LEASE_IDS =
            new HashSet<String>();

    private StreamixPlaybackCloseSync() {
    }

    /**
     * Called before PlayerActivity.finish(). No network request is executed on
     * the caller thread; this method only persists/schedules tiny background
     * jobs and returns immediately.
     */
    public static void enqueue(
            Context context,
            JSONObject progressBody,
            String leaseId
    ) {
        if (context == null) {
            return;
        }

        Context app = context.getApplicationContext();

        final int userId = StreamixSession.getUserId(app);
        final int profileId = StreamixSession.getSelectedProfileId(app);
        final String token = safe(StreamixSession.getToken(app));

        if (progressBody != null) {
            persistAndScheduleProgress(
                    app,
                    progressBody,
                    userId,
                    profileId
            );
        }

        String cleanLease = safe(leaseId);

        if (
                !cleanLease.isEmpty()
                        && userId > 0
                        && profileId > 0
                        && !token.isEmpty()
        ) {
            /*
             * Capture authentication/profile NOW. A user can change profile or
             * sign out immediately after leaving the player; that must not make
             * this lease release use another profile's identity.
             */
            scheduleLeaseRelease(
                    app,
                    cleanLease,
                    userId,
                    profileId,
                    token
            );
        }
    }

    /**
     * Replays due persisted progress jobs for the currently logged-in account.
     * Home calls this on resume, so a process killed during the previous close
     * gets another chance without delaying UI rendering.
     */
    public static void drainPending(Context context) {
        if (context == null) {
            return;
        }

        Context app = context.getApplicationContext();

        if (!StreamixSession.isLoggedIn(app)) {
            return;
        }

        int currentUserId = StreamixSession.getUserId(app);

        if (currentUserId <= 0) {
            return;
        }

        Map<String, ?> all = prefs(app).getAll();
        long now = System.currentTimeMillis();

        if (all != null && !all.isEmpty()) {
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String key = entry.getKey();

            if (
                    key == null
                            || !key.startsWith(JOB_PREFIX)
                            || !(entry.getValue() instanceof String)
            ) {
                continue;
            }

            try {
                JSONObject job = new JSONObject((String) entry.getValue());

                int jobUserId = job.optInt("user_id", 0);

                /*
                 * Keep another account's pending job stored, but never replay
                 * it with the current account token. If that account signs in
                 * again later, its own Home resume can drain it.
                 */
                if (jobUserId != currentUserId) {
                    continue;
                }

                String jobId = safe(job.optString("job_id", ""));

                if (jobId.isEmpty()) {
                    /* Upgrade a queue entry from an early build safely. */
                    jobId = UUID.randomUUID().toString();
                    job.put("job_id", jobId);
                    prefs(app).edit().putString(key, job.toString()).apply();
                }

                long nextRetryAt = job.optLong("next_retry_at_ms", 0L);

                if (nextRetryAt > now) {
                    schedulePersistedProgress(
                            app,
                            key,
                            jobId,
                            nextRetryAt - now
                    );
                } else {
                    schedulePersistedProgress(app, key, jobId, 0L);
                }

            } catch (Exception badJob) {
                Log.w(TAG, "Dropping invalid persisted progress job", badJob);
                prefs(app).edit().remove(key).apply();
            }
        }
        }

        /*
         * The close queue is not the only source of durable work anymore. A
         * process can die after ContinueWatchingStore saved a local mutation
         * but before PlayerActivity had a chance to enqueue its close job.
         * Scan the local dirty store and create/refresh queue jobs as needed.
         */
        scheduleDirtyLocalSnapshots(app, currentUserId);
    }

    /**
     * Protects Home from a race where a completed title has already been
     * removed from the local Continue Watching store but an older in-flight
     * server GET still returns it. The marker is short-lived and contains no
     * authentication secret.
     */
    public static boolean isRecentCompletion(
            Context context,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber
    ) {
        if (context == null || tmdbId <= 0) {
            return false;
        }

        Context app = context.getApplicationContext();
        int userId = StreamixSession.getUserId(app);
        int profileId = StreamixSession.getSelectedProfileId(app);

        if (userId <= 0 || profileId <= 0) {
            return false;
        }

        String identity = buildProgressIdentity(
                profileId,
                normalizeMediaType(mediaType),
                tmdbId,
                seasonNumber,
                episodeNumber
        );

        String key = MARKER_PREFIX + identity;
        String raw = prefs(app).getString(key, "");

        if (raw == null || raw.trim().isEmpty()) {
            return false;
        }

        try {
            JSONObject marker = new JSONObject(raw);
            long createdAt = marker.optLong("created_at_ms", 0L);

            if (
                    createdAt <= 0L
                            || System.currentTimeMillis() - createdAt
                            > OPTIMISTIC_MARKER_TTL_MS
            ) {
                prefs(app).edit().remove(key).apply();
                return false;
            }

            if (
                    marker.optInt("user_id", 0) != userId
                            || marker.optInt("profile_id", 0) != profileId
            ) {
                return false;
            }

            JSONObject body = marker.optJSONObject("body");
            return body != null && body.optBoolean("completed", false);

        } catch (Exception invalidMarker) {
            prefs(app).edit().remove(key).apply();
            return false;
        }
    }

    private static void persistAndScheduleProgress(
            Context app,
            JSONObject progressBody,
            int userId,
            int profileId
    ) {
        try {
            if (userId <= 0 || profileId <= 0) {
                return;
            }

            JSONObject body = new JSONObject(progressBody.toString());
            String jobId = UUID.randomUUID().toString();

            ContinueWatchingStore.Snapshot localSnapshot =
                    getLocalSnapshotForBody(app, body);

            long localRevision =
                    localSnapshot.exists ? localSnapshot.revision : 0L;

            JSONObject job = new JSONObject();
            job.put("job_id", jobId);
            job.put("user_id", userId);
            job.put("profile_id", profileId);
            job.put("local_revision", localRevision);
            job.put("attempts", 0);
            job.put("created_at_ms", System.currentTimeMillis());
            job.put("next_retry_at_ms", 0L);
            job.put("body", body);

            String identity = buildProgressIdentity(profileId, body);
            String key = JOB_PREFIX + identity;

            /*
             * A short-lived optimistic marker prevents a stale server response
             * from visually undoing the state the viewer just created. It is
             * especially important for completed titles because the local
             * ContinueWatchingStore correctly removes those items.
             */
            JSONObject marker = new JSONObject();
            marker.put("user_id", userId);
            marker.put("profile_id", profileId);
            marker.put("created_at_ms", System.currentTimeMillis());
            marker.put("body", new JSONObject(body.toString()));

            /* Latest snapshot atomically replaces an older generation. */
            prefs(app).edit()
                    .putString(key, job.toString())
                    .putString(MARKER_PREFIX + identity, marker.toString())
                    .apply();

            schedulePersistedProgress(app, key, jobId, 0L);

        } catch (Exception error) {
            Log.w(TAG, "Unable to queue final playback progress", error);
        }
    }

    private static void schedulePersistedProgress(
            final Context app,
            final String key,
            final String jobId,
            long delayMs
    ) {
        if (safe(key).isEmpty() || safe(jobId).isEmpty()) {
            return;
        }

        final String runId = key + "#" + jobId;

        synchronized (SCHEDULED_PROGRESS_RUNS) {
            if (!SCHEDULED_PROGRESS_RUNS.add(runId)) {
                return;
            }
        }

        long safeDelay = Math.max(0L, delayMs);

        EXECUTOR.schedule(
                new Runnable() {
                    @Override
                    public void run() {
                        long retryDelay = -1L;

                        try {
                            retryDelay = runProgressJob(app, key, jobId);
                        } finally {
                            synchronized (SCHEDULED_PROGRESS_RUNS) {
                                SCHEDULED_PROGRESS_RUNS.remove(runId);
                            }
                        }

                        if (retryDelay >= 0L) {
                            schedulePersistedProgress(
                                    app,
                                    key,
                                    jobId,
                                    retryDelay
                            );
                        }
                    }
                },
                safeDelay,
                TimeUnit.MILLISECONDS
        );
    }

    /**
     * @return retry delay in milliseconds, or -1 when no in-process retry is
     * needed. Persisted jobs are still recoverable through drainPending().
     */
    private static long runProgressJob(
            Context app,
            String key,
            String expectedJobId
    ) {
        JSONObject job = loadJobIfGenerationMatches(app, key, expectedJobId);

        if (job == null) {
            /* Replaced/deleted generation. */
            return -1L;
        }

        int currentUserId = StreamixSession.getUserId(app);
        int jobUserId = job.optInt("user_id", 0);
        int profileId = job.optInt("profile_id", 0);
        String token = safe(StreamixSession.getToken(app));
        JSONObject body = job.optJSONObject("body");

        if (
                currentUserId <= 0
                        || currentUserId != jobUserId
                        || profileId <= 0
                        || token.isEmpty()
                        || body == null
        ) {
            /*
             * Account is no longer available. Keep the persisted job; a later
             * login for the same account can replay it via drainPending().
             */
            return -1L;
        }

        try {
            HttpResult result = requestJson(
                    "POST",
                    "progress",
                    body,
                    token,
                    profileId
            );

            if (result.isSuccess()) {
                acknowledgeLocalProgress(app, job, body, result);
                removeJobIfGenerationMatches(app, key, expectedJobId);
                Log.d(TAG, "FINAL_PROGRESS_SYNC_OK key=" + key);
                return -1L;
            }

            if (
                    result.code == 409
                            && "PROGRESS_VERSION_CONFLICT".equalsIgnoreCase(
                            result.machineCode
                    )
            ) {
                HttpResult retry =
                        refreshVersionAndRetry(body, token, profileId);

                if (retry != null && retry.isSuccess()) {
                    acknowledgeLocalProgress(app, job, body, retry);
                    removeJobIfGenerationMatches(app, key, expectedJobId);
                    Log.d(
                            TAG,
                            "FINAL_PROGRESS_SYNC_OK_AFTER_CONFLICT key=" + key
                    );
                    return -1L;
                }
            }

            return persistRetryIfGenerationMatches(
                    app,
                    key,
                    expectedJobId,
                    job,
                    result.safeMessage()
            );

        } catch (Exception error) {
            return persistRetryIfGenerationMatches(
                    app,
                    key,
                    expectedJobId,
                    job,
                    safe(error.getMessage())
            );
        }
    }

    private static HttpResult refreshVersionAndRetry(
            JSONObject body,
            String token,
            int profileId
    ) {
        try {
            String mediaType = normalizeMediaType(
                    body.optString("media_type", "movie")
            );

            int tmdbId = body.optInt("tmdb_id", 0);

            if (tmdbId <= 0) {
                return null;
            }

            StringBuilder path = new StringBuilder("progress?media_type=")
                    .append(encode(mediaType))
                    .append("&tmdb_id=")
                    .append(tmdbId);

            if ("tv".equals(mediaType)) {
                int season = body.optInt("season_number", -1);
                int episode = body.optInt("episode_number", 0);

                if (season < 0 || episode <= 0) {
                    return null;
                }

                path.append("&season_number=")
                        .append(season)
                        .append("&episode_number=")
                        .append(episode);
            }

            HttpResult current = requestJson(
                    "GET",
                    path.toString(),
                    null,
                    token,
                    profileId
            );

            int version = 0;

            if (current.isSuccess()) {
                JSONObject progress = extractProgressObject(current.json);

                if (progress != null) {
                    version = Math.max(
                            0,
                            progress.optInt("progress_version", 0)
                    );
                }
            } else if (current.code != 404) {
                return null;
            }

            body.put("expected_version", version);

            return requestJson(
                    "POST",
                    "progress",
                    body,
                    token,
                    profileId
            );

        } catch (Exception error) {
            Log.w(TAG, "Conflict refresh/retry failed", error);
            return null;
        }
    }

    private static void acknowledgeLocalProgress(
            Context app,
            JSONObject job,
            JSONObject body,
            HttpResult response
    ) {
        if (app == null || job == null || body == null) return;

        long localRevision = Math.max(
                0L,
                job.optLong("local_revision", 0L)
        );

        if (localRevision <= 0L) return;

        int fallbackVersion = Math.max(
                0,
                body.optInt("expected_version", 0) + 1
        );

        int serverVersion = extractProgressVersion(
                response != null ? response.json : null,
                fallbackVersion
        );

        ContinueWatchingStore.markSyncedIfRevisionMatches(
                app,
                body.optString("media_type", "movie"),
                body.optInt("tmdb_id", 0),
                body.optInt("season_number", -1),
                body.optInt("episode_number", 0),
                localRevision,
                serverVersion
        );
    }

    private static int extractProgressVersion(
            JSONObject root,
            int fallback
    ) {
        JSONObject progress = extractProgressObject(root);
        if (progress == null) return Math.max(0, fallback);

        return Math.max(
                0,
                progress.optInt("progress_version", fallback)
        );
    }

    private static ContinueWatchingStore.Snapshot getLocalSnapshotForBody(
            Context app,
            JSONObject body
    ) {
        if (app == null || body == null) {
            return new ContinueWatchingStore.Snapshot();
        }

        return ContinueWatchingStore.getSnapshot(
                app,
                body.optString("media_type", "movie"),
                body.optInt("tmdb_id", 0),
                body.optInt("season_number", -1),
                body.optInt("episode_number", 0)
        );
    }

    private static void scheduleDirtyLocalSnapshots(
            Context app,
            int currentUserId
    ) {
        if (app == null || currentUserId <= 0) return;

        int profileId = StreamixSession.getSelectedProfileId(app);
        String token = safe(StreamixSession.getToken(app));

        if (profileId <= 0 || token.isEmpty()) return;

        java.util.ArrayList<ContinueWatchingStore.Snapshot> dirty =
                ContinueWatchingStore.loadDirtySnapshots(app);

        if (dirty == null || dirty.isEmpty()) return;

        for (ContinueWatchingStore.Snapshot snapshot : dirty) {
            if (snapshot == null || !snapshot.exists || !snapshot.dirty) continue;

            try {
                JSONObject body = buildProgressBodyFromSnapshot(app, snapshot);
                if (body == null) continue;

                String identity = buildProgressIdentity(profileId, body);
                String key = JOB_PREFIX + identity;
                String existingRaw = prefs(app).getString(key, "");

                long existingRevision = 0L;

                if (existingRaw != null && !existingRaw.trim().isEmpty()) {
                    try {
                        JSONObject existing = new JSONObject(existingRaw);
                        existingRevision = Math.max(
                                0L,
                                existing.optLong("local_revision", 0L)
                        );
                    } catch (Exception ignored) {
                    }
                }

                if (existingRevision >= snapshot.revision && snapshot.revision > 0L) {
                    continue;
                }

                persistAndScheduleProgress(
                        app,
                        body,
                        currentUserId,
                        profileId
                );

            } catch (Exception error) {
                Log.w(TAG, "Unable to queue dirty local progress", error);
            }
        }
    }

    private static JSONObject buildProgressBodyFromSnapshot(
            Context app,
            ContinueWatchingStore.Snapshot snapshot
    ) {
        if (app == null || snapshot == null || !snapshot.exists) return null;

        try {
            String deviceId = safe(StreamixSession.getOrCreateDeviceId(app));
            if (deviceId.isEmpty()) return null;

            boolean tv =
                    (
                            app.getResources().getConfiguration().uiMode
                                    & android.content.res.Configuration.UI_MODE_TYPE_MASK
                    )
                            == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;

            JSONObject body = new JSONObject();
            body.put("device_id", deviceId);
            body.put("device_name", StreamixSession.getDeviceName());
            body.put("device_type", tv ? "tv" : "mobile");
            body.put("platform", tv ? "android_tv" : "android");
            body.put("playback_session_id", UUID.randomUUID().toString());
            body.put("expected_version", Math.max(0, snapshot.progressVersion));
            body.put("media_type", normalizeMediaType(snapshot.mediaType));
            body.put("tmdb_id", snapshot.mediaId);
            body.put(
                    "title",
                    snapshot.isEpisode() && !safe(snapshot.episodeTitle).isEmpty()
                            ? safe(snapshot.episodeTitle)
                            : safe(snapshot.title)
            );
            body.put("poster_url", safe(snapshot.posterUrl));
            body.put("backdrop_url", safe(snapshot.backdropUrl));
            body.put("position_seconds", Math.max(0, snapshot.savedSeconds));
            body.put("duration_seconds", Math.max(0, snapshot.durationSeconds));
            body.put("completed", snapshot.completed);

            if (snapshot.isEpisode()) {
                body.put("season_number", snapshot.seasonNumber);
                body.put("episode_number", snapshot.episodeNumber);

                if (snapshot.episodeTmdbId > 0) {
                    body.put("episode_tmdb_id", snapshot.episodeTmdbId);
                }

                body.put(
                        "show_title",
                        !safe(snapshot.showTitle).isEmpty()
                                ? safe(snapshot.showTitle)
                                : safe(snapshot.title)
                );
                body.put("episode_title", safe(snapshot.episodeTitle));
                body.put("still_url", safe(snapshot.stillUrl));
            }

            return body;

        } catch (Exception error) {
            Log.w(TAG, "Unable to build dirty local progress body", error);
            return null;
        }
    }

    private static void scheduleLeaseRelease(
            final Context app,
            final String leaseId,
            final int userId,
            final int profileId,
            final String token
    ) {
        synchronized (ACTIVE_LEASE_IDS) {
            if (!ACTIVE_LEASE_IDS.add(leaseId)) {
                return;
            }
        }

        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    /*
                     * Token/profile were captured at close time. The user can
                     * navigate/change profile without changing this request.
                     */
                    if (
                            userId <= 0
                                    || profileId <= 0
                                    || safe(token).isEmpty()
                    ) {
                        return;
                    }

                    HttpResult result = requestJson(
                            "DELETE",
                            "playback/" + encode(leaseId),
                            null,
                            token,
                            profileId
                    );

                    if (
                            result.isSuccess()
                                    || result.code == 404
                                    || result.code == 410
                    ) {
                        Log.d(
                                TAG,
                                "PLAYBACK_LEASE_RELEASE_OK lease=" + leaseId
                        );
                    } else {
                        Log.w(
                                TAG,
                                "Lease release failed; server expiry will clean it. "
                                        + result.safeMessage()
                        );
                    }

                } catch (Exception error) {
                    Log.w(
                            TAG,
                            "Lease release failed; server expiry will clean it.",
                            error
                    );
                } finally {
                    synchronized (ACTIVE_LEASE_IDS) {
                        ACTIVE_LEASE_IDS.remove(leaseId);
                    }
                }
            }
        });
    }

    private static JSONObject loadJobIfGenerationMatches(
            Context app,
            String key,
            String expectedJobId
    ) {
        String raw = prefs(app).getString(key, "");

        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }

        try {
            JSONObject job = new JSONObject(raw);
            String storedJobId = safe(job.optString("job_id", ""));

            if (!expectedJobId.equals(storedJobId)) {
                return null;
            }

            return job;
        } catch (Exception error) {
            Log.w(TAG, "Invalid persisted progress job", error);
            return null;
        }
    }

    private static void removeJobIfGenerationMatches(
            Context app,
            String key,
            String expectedJobId
    ) {
        JSONObject current = loadJobIfGenerationMatches(
                app,
                key,
                expectedJobId
        );

        if (current != null) {
            prefs(app).edit().remove(key).apply();
        }
    }

    /**
     * Persists retry metadata only if this request still owns the currently
     * stored generation. A stale in-flight request can never overwrite a newer
     * close snapshot.
     */
    private static long persistRetryIfGenerationMatches(
            Context app,
            String key,
            String expectedJobId,
            JSONObject job,
            String reason
    ) {
        JSONObject current = loadJobIfGenerationMatches(
                app,
                key,
                expectedJobId
        );

        if (current == null) {
            return -1L;
        }

        try {
            int attempts = Math.max(0, current.optInt("attempts", 0)) + 1;
            long delay = calculateRetryDelay(attempts);

            current.put("attempts", attempts);
            current.put(
                    "next_retry_at_ms",
                    System.currentTimeMillis() + delay
            );

            /*
             * If conflict handling refreshed expected_version, retain the
             * mutated body for the next retry when this generation still owns
             * the slot.
             */
            JSONObject latestBody = job != null ? job.optJSONObject("body") : null;
            if (latestBody != null) {
                current.put("body", latestBody);
            }

            /* Generation guard immediately before committing. */
            JSONObject stillCurrent = loadJobIfGenerationMatches(
                    app,
                    key,
                    expectedJobId
            );

            if (stillCurrent == null) {
                return -1L;
            }

            prefs(app).edit()
                    .putString(key, current.toString())
                    .apply();

            Log.w(
                    TAG,
                    "Final progress queued for retry in "
                            + delay
                            + "ms: "
                            + safe(reason)
            );

            return delay;

        } catch (Exception error) {
            Log.w(TAG, "Unable to persist progress retry metadata", error);
            return -1L;
        }
    }

    private static long calculateRetryDelay(int attempts) {
        int safeAttempts = Math.max(1, attempts);
        long delay = BASE_RETRY_MS;

        for (int i = 1; i < safeAttempts; i++) {
            if (delay >= MAX_RETRY_MS / 2L) {
                return MAX_RETRY_MS;
            }
            delay *= 2L;
        }

        return Math.min(delay, MAX_RETRY_MS);
    }

    private static HttpResult requestJson(
            String method,
            String path,
            JSONObject body,
            String token,
            int profileId
    ) throws Exception {
        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection) new URL(buildUrl(path)).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty(
                    "X-Streamix-Profile-Id",
                    String.valueOf(profileId)
            );

            if (
                    body != null
                            && ("POST".equals(method)
                            || "PUT".equals(method)
                            || "PATCH".equals(method))
            ) {
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);

                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                OutputStream output = connection.getOutputStream();

                try {
                    output.write(bytes);
                    output.flush();
                } finally {
                    try {
                        output.close();
                    } catch (Exception ignored) {
                    }
                }
            }

            int code = connection.getResponseCode();

            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();

            String raw = readStream(stream);
            JSONObject json = null;

            if (raw != null && !raw.trim().isEmpty()) {
                try {
                    json = new JSONObject(raw);
                } catch (Exception ignored) {
                }
            }

            String machineCode = json != null
                    ? safe(json.optString("code", ""))
                    : "";

            return new HttpResult(code, json, raw, machineCode);

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static JSONObject extractProgressObject(JSONObject root) {
        if (root == null) {
            return null;
        }

        if (
                root.has("progress_version")
                        || root.has("position_seconds")
                        || root.has("progress_seconds")
        ) {
            return root;
        }

        String[] names = {"progress", "item", "data"};

        for (String name : names) {
            JSONObject object = root.optJSONObject(name);

            if (object == null) {
                continue;
            }

            if (
                    object.has("progress_version")
                            || object.has("position_seconds")
                            || object.has("progress_seconds")
            ) {
                return object;
            }

            JSONObject nested = object.optJSONObject("progress");

            if (nested != null) {
                return nested;
            }
        }

        return null;
    }

    private static String buildProgressIdentity(
            int profileId,
            JSONObject body
    ) {
        return buildProgressIdentity(
                profileId,
                normalizeMediaType(body.optString("media_type", "movie")),
                body.optInt("tmdb_id", 0),
                body.optInt("season_number", -1),
                body.optInt("episode_number", 0)
        );
    }

    private static String buildProgressIdentity(
            int profileId,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber
    ) {
        String normalizedType = normalizeMediaType(mediaType);

        StringBuilder key = new StringBuilder()
                .append(profileId)
                .append('_')
                .append(normalizedType)
                .append('_')
                .append(tmdbId);

        if ("tv".equals(normalizedType)) {
            key.append("_s")
                    .append(seasonNumber)
                    .append("_e")
                    .append(episodeNumber);
        }

        return key.toString();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String buildUrl(String path) {
        String base = ApiConfig.getStreamixApiBaseUrl();

        if (!base.endsWith("/")) {
            base += "/";
        }

        if (path.startsWith("/")) {
            path = path.substring(1);
        }

        return base + path;
    }

    private static String readStream(InputStream input) throws Exception {
        if (input == null) {
            return "";
        }

        BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8)
        );

        try {
            StringBuilder builder = new StringBuilder();
            String line;

            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }

            return builder.toString();

        } finally {
            try {
                reader.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(
                    value != null ? value : "",
                    "UTF-8"
            );
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String normalizeMediaType(String value) {
        return "tv".equalsIgnoreCase(safe(value)) ? "tv" : "movie";
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class HttpResult {
        final int code;
        final JSONObject json;
        final String raw;
        final String machineCode;

        HttpResult(
                int code,
                JSONObject json,
                String raw,
                String machineCode
        ) {
            this.code = code;
            this.json = json;
            this.raw = raw != null ? raw : "";
            this.machineCode = machineCode != null ? machineCode : "";
        }

        boolean isSuccess() {
            return code >= 200 && code < 300;
        }

        String safeMessage() {
            if (json != null) {
                String message = safe(json.optString("message", ""));
                if (!message.isEmpty()) return message;

                String error = safe(json.optString("error", ""));
                if (!error.isEmpty()) return error;

                String codeText = safe(json.optString("code", ""));
                if (!codeText.isEmpty()) return codeText;
            }

            if (!raw.trim().isEmpty()) {
                return raw.trim();
            }

            return "HTTP " + code;
        }
    }
}
