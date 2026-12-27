package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Durable local Continue Watching store.
 *
 * Production compatibility rules:
 * 1. The existing SharedPreferences file name "WatchHistory" is preserved.
 * 2. Existing movie_123 / tv_123_s1_e2 keys are preserved as a compatibility
 *    mirror so older code paths can continue reading them safely.
 * 3. New profile-scoped records live beside the old keys using a cw2_ prefix.
 * 4. Existing unscoped production history is claimed once by the active
 *    account/profile and copied, never deleted during migration.
 */
public final class ContinueWatchingStore {

    private static final String PREFS = "WatchHistory";
    private static final String V2_PREFIX = "cw2_";
    private static final String LEGACY_CLAIMED = "cw2_legacy_claimed";
    private static final String LEGACY_OWNER_USER = "cw2_legacy_owner_user";
    private static final String LEGACY_OWNER_PROFILE = "cw2_legacy_owner_profile";

    private static final double COMPLETION_RATIO = 0.92d;
    private static final int MINIMUM_PROGRESS_SECONDS = 5;

    private static final Pattern MOVIE_KEY =
            Pattern.compile("^movie_(\\d+)$");

    private static final Pattern TV_EPISODE_KEY =
            Pattern.compile("^tv_(\\d+)_s(\\d+)_e(\\d+)$");

    private static final Pattern LEGACY_TV_KEY =
            Pattern.compile("^tv_(\\d+)$");

    private static final String[] RECORD_SUFFIXES = new String[] {
            "_duration",
            "_time",
            "_title",
            "_poster",
            "_backdrop",
            "_show_title",
            "_episode_title",
            "_still",
            "_episode_tmdb_id",
            "_dirty",
            "_revision",
            "_progress_version",
            "_completed",
            "_dismissed",
            "_owner_user",
            "_owner_profile"
    };

    private ContinueWatchingStore() {
    }

    public static final class Snapshot {
        public boolean exists = false;
        public String baseKey = "";
        public String storageKey = "";

        public int mediaId = 0;
        public String mediaType = "movie";
        public int seasonNumber = -1;
        public int episodeNumber = 0;
        public int episodeTmdbId = 0;

        public String title = "";
        public String posterUrl = "";
        public String backdropUrl = "";
        public String showTitle = "";
        public String episodeTitle = "";
        public String stillUrl = "";

        public int savedSeconds = 0;
        public int durationSeconds = 0;
        public long watchedAt = 0L;

        public boolean dirty = false;
        public boolean completed = false;
        /** Removed by hand from Continue Watching, not actually finished. */
        public boolean dismissed = false;
        public long revision = 0L;
        public int progressVersion = 0;
        public int ownerUserId = 0;
        public int ownerProfileId = 0;

        public boolean isEpisode() {
            return "tv".equalsIgnoreCase(mediaType)
                    && seasonNumber >= 0
                    && episodeNumber > 0;
        }
    }

    /**
     * Legacy source-compatible method. Existing callers can keep using it.
     * New player code should use saveLocalMutation() so it can retain the
     * exact revision associated with an in-flight server write.
     */
    public static void save(
            Context context,
            long tmdbId,
            String mediaType,
            String title,
            String posterUrl,
            String backdropUrl,
            int seasonNumber,
            int episodeNumber,
            int episodeTmdbId,
            String showTitle,
            String episodeTitle,
            String stillUrl,
            double positionSeconds,
            double durationSeconds
    ) {
        boolean completed =
                durationSeconds > 0.0
                        && positionSeconds / durationSeconds >= COMPLETION_RATIO;

        saveLocalMutation(
                context,
                tmdbId,
                mediaType,
                title,
                posterUrl,
                backdropUrl,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                showTitle,
                episodeTitle,
                stillUrl,
                positionSeconds,
                durationSeconds,
                completed
        );
    }

    /**
     * Saves the local mutation first and marks it dirty until the backend
     * acknowledges this exact revision.
     *
     * @return local revision, or 0 if nothing was saved.
     */
    public static long saveLocalMutation(
            Context context,
            long tmdbId,
            String mediaType,
            String title,
            String posterUrl,
            String backdropUrl,
            int seasonNumber,
            int episodeNumber,
            int episodeTmdbId,
            String showTitle,
            String episodeTitle,
            String stillUrl,
            double positionSeconds,
            double durationSeconds,
            boolean forceCompleted
    ) {
        if (context == null || tmdbId <= 0L) {
            return 0L;
        }

        int position = (int) Math.max(0, Math.round(positionSeconds));
        int duration = (int) Math.max(0, Math.round(durationSeconds));

        boolean completed =
                forceCompleted
                        || (duration > 0
                        && ((double) position / (double) duration) >= COMPLETION_RATIO);

        if (position < MINIMUM_PROGRESS_SECONDS && !completed) {
            return 0L;
        }

        String normalizedType = normalizeMediaType(mediaType);
        String baseKey = buildBaseKey(
                tmdbId,
                normalizedType,
                seasonNumber,
                episodeNumber
        );

        if (baseKey.isEmpty()) {
            return 0L;
        }

        ensureLegacyMigration(context);

        SharedPreferences prefs = prefs(context);
        String storageKey = storageKeyForCurrentProfile(context, baseKey);

        long oldRevision = readLongCompat(
                prefs,
                storageKey + "_revision",
                0L
        );

        long revision = Math.max(0L, oldRevision) + 1L;
        int existingVersion = prefs.getInt(storageKey + "_progress_version", 0);
        long now = System.currentTimeMillis();

        int storedPosition = completed && duration > 0
                ? duration
                : position;

        SharedPreferences.Editor editor = prefs.edit();

        writeRecord(
                editor,
                storageKey,
                storedPosition,
                duration,
                now,
                title,
                posterUrl,
                backdropUrl,
                normalizedType,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                showTitle,
                episodeTitle,
                stillUrl,
                true,
                completed,
                revision,
                existingVersion,
                currentUserId(context),
                currentProfileId(context)
        );

        /*
         * Keep the old production keys alive as a compatibility mirror.
         * Completed items are removed from that mirror so old Home code will
         * still hide completed titles exactly as it did before this update.
         */
        if (storageKey.equals(baseKey)) {
            // No scoped identity is available yet; the main record is legacy.
        } else if (shouldWriteLegacyCompatibilityMirror(context) && completed) {
            removeRecord(editor, baseKey);
        } else if (shouldWriteLegacyCompatibilityMirror(context)) {
            writeLegacyMirror(
                    editor,
                    baseKey,
                    storedPosition,
                    duration,
                    now,
                    title,
                    posterUrl,
                    backdropUrl,
                    normalizedType,
                    seasonNumber,
                    episodeNumber,
                    episodeTmdbId,
                    showTitle,
                    episodeTitle,
                    stillUrl
            );
        }

        editor.apply();
        return revision;
    }

    /**
     * Store a backend state as clean local state. This is only used when no
     * unsynced local mutation is allowed to win.
     */
    public static void saveServerSnapshot(
            Context context,
            long tmdbId,
            String mediaType,
            String title,
            String posterUrl,
            String backdropUrl,
            int seasonNumber,
            int episodeNumber,
            int episodeTmdbId,
            String showTitle,
            String episodeTitle,
            String stillUrl,
            double positionSeconds,
            double durationSeconds,
            boolean completed,
            int progressVersion
    ) {
        if (context == null || tmdbId <= 0L) {
            return;
        }

        String normalizedType = normalizeMediaType(mediaType);
        String baseKey = buildBaseKey(
                tmdbId,
                normalizedType,
                seasonNumber,
                episodeNumber
        );

        if (baseKey.isEmpty()) {
            return;
        }

        ensureLegacyMigration(context);

        SharedPreferences prefs = prefs(context);
        String storageKey = storageKeyForCurrentProfile(context, baseKey);

        Snapshot current = readSnapshot(prefs, storageKey, baseKey);

        // A server row without artwork must not wipe what this device already saved.
        if (posterUrl == null || posterUrl.trim().isEmpty()) posterUrl = current.posterUrl;
        if (backdropUrl == null || backdropUrl.trim().isEmpty()) backdropUrl = current.backdropUrl;

        /* Never let a server refresh erase an unsynced local mutation. */
        if (current.exists && current.dirty) {
            updateProgressVersionKeepingDirty(
                    context,
                    normalizedType,
                    (int) tmdbId,
                    seasonNumber,
                    episodeNumber,
                    progressVersion
            );
            return;
        }

        int position = (int) Math.max(0, Math.round(positionSeconds));
        int duration = (int) Math.max(0, Math.round(durationSeconds));

        if (completed && duration > 0) {
            position = duration;
        }

        if (!completed && position < MINIMUM_PROGRESS_SECONDS) {
            remove(context, normalizedType, (int) tmdbId, seasonNumber, episodeNumber);
            return;
        }

        long watchedAt = current.exists && current.watchedAt > 0L
                ? current.watchedAt
                : System.currentTimeMillis();

        long revision = current.exists ? current.revision : 0L;

        SharedPreferences.Editor editor = prefs.edit();

        writeRecord(
                editor,
                storageKey,
                position,
                duration,
                watchedAt,
                title,
                posterUrl,
                backdropUrl,
                normalizedType,
                seasonNumber,
                episodeNumber,
                episodeTmdbId,
                showTitle,
                episodeTitle,
                stillUrl,
                false,
                completed,
                revision,
                Math.max(0, progressVersion),
                currentUserId(context),
                currentProfileId(context)
        );

        if (
                !storageKey.equals(baseKey)
                        && shouldWriteLegacyCompatibilityMirror(context)
        ) {
            if (completed) {
                removeRecord(editor, baseKey);
            } else {
                writeLegacyMirror(
                        editor,
                        baseKey,
                        position,
                        duration,
                        watchedAt,
                        title,
                        posterUrl,
                        backdropUrl,
                        normalizedType,
                        seasonNumber,
                        episodeNumber,
                        episodeTmdbId,
                        showTitle,
                        episodeTitle,
                        stillUrl
                );
            }
        }

        editor.apply();
    }

    public static void saveServerItem(
            Context context,
            ContinueWatchingItem item
    ) {
        if (context == null || item == null || item.mediaId <= 0) {
            return;
        }

        saveServerSnapshot(
                context,
                item.mediaId,
                item.mediaType,
                item.title,
                item.posterUrl,
                item.backdropUrl,
                item.seasonNumber,
                item.episodeNumber,
                item.episodeTmdbId,
                item.showTitle,
                item.episodeTitle,
                item.stillUrl,
                item.savedSeconds,
                item.durationSeconds,
                false,
                item.progressVersion
        );
    }

    public static ArrayList<ContinueWatchingItem> load(Context context) {
        ArrayList<ContinueWatchingItem> result = new ArrayList<>();

        if (context == null) {
            return result;
        }

        ensureLegacyMigration(context);

        SharedPreferences prefs = prefs(context);
        String scopePrefix = scopePrefix(context);
        Map<String, ?> all = prefs.getAll();

        if (all == null || all.isEmpty()) {
            return result;
        }

        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String storageKey = entry.getKey();
            if (storageKey == null) continue;

            String baseKey;

            if (!scopePrefix.isEmpty()) {
                if (!storageKey.startsWith(scopePrefix)) continue;
                baseKey = storageKey.substring(scopePrefix.length());
            } else {
                if (storageKey.startsWith(V2_PREFIX)) continue;
                baseKey = storageKey;
            }

            Identity identity = parseBaseKey(baseKey);
            if (identity == null) continue;

            Snapshot snapshot = readSnapshot(prefs, storageKey, baseKey);
            if (!snapshot.exists || snapshot.completed) continue;
            if (snapshot.savedSeconds < MINIMUM_PROGRESS_SECONDS) continue;

            if (
                    snapshot.durationSeconds > 0
                            && ((double) snapshot.savedSeconds
                            / (double) snapshot.durationSeconds) >= COMPLETION_RATIO
            ) {
                continue;
            }

            result.add(toItem(snapshot));
        }

        return ContinueWatchingOrder.sortLocal(context, result);
    }

    /** Returns dirty records, including completion tombstones. */
    public static ArrayList<Snapshot> loadDirtySnapshots(Context context) {
        ArrayList<Snapshot> result = new ArrayList<>();

        if (context == null) return result;

        ensureLegacyMigration(context);

        SharedPreferences prefs = prefs(context);
        String scopePrefix = scopePrefix(context);
        Map<String, ?> all = prefs.getAll();

        if (all == null || all.isEmpty()) return result;

        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String storageKey = entry.getKey();
            if (storageKey == null) continue;

            String baseKey;

            if (!scopePrefix.isEmpty()) {
                if (!storageKey.startsWith(scopePrefix)) continue;
                baseKey = storageKey.substring(scopePrefix.length());
            } else {
                if (storageKey.startsWith(V2_PREFIX)) continue;
                baseKey = storageKey;
            }

            if (parseBaseKey(baseKey) == null) continue;

            Snapshot snapshot = readSnapshot(prefs, storageKey, baseKey);
            if (snapshot.exists && snapshot.dirty) {
                result.add(snapshot);
            }
        }

        Collections.sort(
                result,
                new Comparator<Snapshot>() {
                    @Override
                    public int compare(Snapshot first, Snapshot second) {
                        if (second.watchedAt > first.watchedAt) return 1;
                        if (second.watchedAt < first.watchedAt) return -1;
                        return 0;
                    }
                }
        );

        return result;
    }

    public static Snapshot getSnapshot(
            Context context,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber
    ) {
        if (context == null || tmdbId <= 0) {
            return new Snapshot();
        }

        ensureLegacyMigration(context);

        String normalizedType = normalizeMediaType(mediaType);
        String baseKey = buildBaseKey(
                tmdbId,
                normalizedType,
                seasonNumber,
                episodeNumber
        );

        if (baseKey.isEmpty()) return new Snapshot();

        SharedPreferences prefs = prefs(context);
        String storageKey = storageKeyForCurrentProfile(context, baseKey);

        return readSnapshot(prefs, storageKey, baseKey);
    }

    public static boolean markSyncedIfRevisionMatches(
            Context context,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber,
            long expectedRevision,
            int serverProgressVersion
    ) {
        if (context == null || tmdbId <= 0 || expectedRevision <= 0L) {
            return false;
        }

        ensureLegacyMigration(context);

        String baseKey = buildBaseKey(
                tmdbId,
                normalizeMediaType(mediaType),
                seasonNumber,
                episodeNumber
        );

        if (baseKey.isEmpty()) return false;

        SharedPreferences prefs = prefs(context);
        String storageKey = storageKeyForCurrentProfile(context, baseKey);

        if (!prefs.contains(storageKey)) return false;

        long currentRevision = readLongCompat(
                prefs,
                storageKey + "_revision",
                0L
        );

        if (currentRevision != expectedRevision) {
            return false;
        }

        prefs.edit()
                .putBoolean(storageKey + "_dirty", false)
                .putInt(
                        storageKey + "_progress_version",
                        Math.max(0, serverProgressVersion)
                )
                .apply();

        return true;
    }

    public static void updateProgressVersionKeepingDirty(
            Context context,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber,
            int serverProgressVersion
    ) {
        if (context == null || tmdbId <= 0) return;

        ensureLegacyMigration(context);

        String baseKey = buildBaseKey(
                tmdbId,
                normalizeMediaType(mediaType),
                seasonNumber,
                episodeNumber
        );

        if (baseKey.isEmpty()) return;

        SharedPreferences prefs = prefs(context);
        String storageKey = storageKeyForCurrentProfile(context, baseKey);

        if (!prefs.contains(storageKey)) return;

        prefs.edit()
                .putInt(
                        storageKey + "_progress_version",
                        Math.max(0, serverProgressVersion)
                )
                .apply();
    }

    /**
     * Local-first removal used for a local-only Continue Watching card. It
     * creates a durable completion tombstone instead of throwing away the only
     * state that can tell the backend the item was removed.
     */
    public static long markCompleted(
            Context context,
            ContinueWatchingItem item
    ) {
        if (context == null || item == null || item.mediaId <= 0) {
            return 0L;
        }

        int duration = Math.max(0, item.durationSeconds);
        int position = duration > 0
                ? duration
                : Math.max(MINIMUM_PROGRESS_SECONDS, item.savedSeconds);

        long revision = saveLocalMutation(
                context,
                item.mediaId,
                item.mediaType,
                item.title,
                item.posterUrl,
                item.backdropUrl,
                item.seasonNumber,
                item.episodeNumber,
                item.episodeTmdbId,
                item.showTitle,
                item.episodeTitle,
                item.stillUrl,
                position,
                duration,
                true
        );

        String baseKey = buildBaseKey(item.mediaId, item.mediaType, item.seasonNumber, item.episodeNumber);
        if (revision > 0L && !baseKey.isEmpty()) {
            prefs(context).edit()
                    .putBoolean(storageKeyForCurrentProfile(context, baseKey) + "_dismissed", true)
                    .apply();
        }
        return revision;
    }

    /** Fills in artwork on an existing record without touching its progress. */
    static void saveArtwork(Context context, ContinueWatchingItem item, String poster, String backdrop) {
        String baseKey = buildBaseKey(item.mediaId, item.mediaType, item.seasonNumber, item.episodeNumber);
        if (baseKey.isEmpty()) return;
        String key = storageKeyForCurrentProfile(context, baseKey);
        SharedPreferences prefs = prefs(context);
        if (!readSnapshot(prefs, key, baseKey).exists) return;
        SharedPreferences.Editor editor = prefs.edit();
        if (!poster.isEmpty()) editor.putString(key + "_poster", poster);
        if (!backdrop.isEmpty()) editor.putString(key + "_backdrop", backdrop);
        editor.apply();
    }

    /** Every record for this profile, finished ones included, newest first. */
    static ArrayList<Snapshot> history(Context context) {
        ArrayList<Snapshot> result = new ArrayList<>();
        if (context == null) return result;
        ensureLegacyMigration(context);
        SharedPreferences prefs = prefs(context);
        String scope = scopePrefix(context);
        for (String storageKey : prefs.getAll().keySet()) {
            if (scope.isEmpty() ? storageKey.startsWith(V2_PREFIX) : !storageKey.startsWith(scope)) continue;
            String baseKey = storageKey.substring(scope.length());
            if (parseBaseKey(baseKey) == null) continue;
            Snapshot snapshot = readSnapshot(prefs, storageKey, baseKey);
            if (snapshot.exists) result.add(snapshot);
        }
        Collections.sort(result, new Comparator<Snapshot>() {
            @Override
            public int compare(Snapshot first, Snapshot second) {
                return Long.compare(second.watchedAt, first.watchedAt);
            }
        });
        return result;
    }

    public static void remove(Context context, ContinueWatchingItem item) {
        if (context == null || item == null) {
            return;
        }

        remove(
                context,
                item.mediaType,
                item.mediaId,
                item.seasonNumber,
                item.episodeNumber
        );
    }

    public static void remove(
            Context context,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber
    ) {
        if (context == null || tmdbId <= 0) return;

        String baseKey = buildBaseKey(
                tmdbId,
                normalizeMediaType(mediaType),
                seasonNumber,
                episodeNumber
        );

        removeByKey(context, baseKey);
    }

    public static void removeByKey(Context context, String key) {
        if (context == null || key == null || key.trim().isEmpty()) {
            return;
        }

        String clean = key.trim();
        String baseKey = clean;

        if (clean.startsWith(V2_PREFIX)) {
            int marker = clean.indexOf("__");
            if (marker >= 0 && marker + 2 < clean.length()) {
                baseKey = clean.substring(marker + 2);
            }
        }

        if (parseBaseKey(baseKey) == null) return;

        ensureLegacyMigration(context);

        SharedPreferences prefs = prefs(context);
        SharedPreferences.Editor editor = prefs.edit();

        String scoped = storageKeyForCurrentProfile(context, baseKey);
        removeRecord(editor, scoped);

        if (
                !scoped.equals(baseKey)
                        && shouldWriteLegacyCompatibilityMirror(context)
        ) {
            /* Only the profile that claimed legacy history owns this mirror. */
            removeRecord(editor, baseKey);
        }

        editor.apply();
    }

    // ---------------------------------------------------------------------
    // Migration and storage helpers
    // ---------------------------------------------------------------------

    private static synchronized void ensureLegacyMigration(Context context) {
        if (context == null) return;

        int userId = currentUserId(context);
        int profileId = currentProfileId(context);

        if (userId <= 0 || profileId <= 0) {
            return;
        }

        SharedPreferences prefs = prefs(context);

        boolean claimed = prefs.getBoolean(LEGACY_CLAIMED, false);
        int ownerUser = prefs.getInt(LEGACY_OWNER_USER, 0);
        int ownerProfile = prefs.getInt(LEGACY_OWNER_PROFILE, 0);

        if (claimed) {
            /*
             * During the transition release, an older code path may still
             * write the legacy movie_/tv_ key directly. Only the profile that
             * originally claimed the legacy namespace is allowed to import
             * such a newer mirror, preventing another profile from stealing it.
             */
            if (ownerUser == userId && ownerProfile == profileId) {
                importNewerLegacyMirrors(context, userId, profileId);
            }
            return;
        }

        String prefix = scopePrefix(userId, profileId);
        Map<String, ?> all = prefs.getAll();
        SharedPreferences.Editor editor = prefs.edit();

        if (all != null) {
            for (Map.Entry<String, ?> entry : all.entrySet()) {
                String baseKey = entry.getKey();

                if (baseKey == null || baseKey.startsWith(V2_PREFIX)) continue;
                if (parseBaseKey(baseKey) == null) continue;

                String scopedKey = prefix + baseKey;
                if (prefs.contains(scopedKey)) continue;

                int position = readInt(entry.getValue());
                if (position < MINIMUM_PROGRESS_SECONDS) continue;

                int duration = prefs.getInt(baseKey + "_duration", 0);
                long watchedAt = prefs.getLong(baseKey + "_time", 0L);
                boolean completed =
                        duration > 0
                                && ((double) position / (double) duration) >= COMPLETION_RATIO;

                Identity identity = parseBaseKey(baseKey);
                if (identity == null) continue;

                writeRecord(
                        editor,
                        scopedKey,
                        completed && duration > 0 ? duration : position,
                        duration,
                        watchedAt,
                        prefs.getString(baseKey + "_title", ""),
                        prefs.getString(baseKey + "_poster", ""),
                        prefs.getString(baseKey + "_backdrop", ""),
                        identity.mediaType,
                        identity.seasonNumber,
                        identity.episodeNumber,
                        prefs.getInt(baseKey + "_episode_tmdb_id", 0),
                        prefs.getString(baseKey + "_show_title", ""),
                        prefs.getString(baseKey + "_episode_title", ""),
                        prefs.getString(baseKey + "_still", ""),
                        /*
                         * Existing production local state gets one safe sync
                         * pass. If it was already on the server, the write is
                         * idempotent apart from the normal progress version.
                         */
                        true,
                        completed,
                        1L,
                        0,
                        userId,
                        profileId
                );
            }
        }

        editor.putBoolean(LEGACY_CLAIMED, true);
        editor.putInt(LEGACY_OWNER_USER, userId);
        editor.putInt(LEGACY_OWNER_PROFILE, profileId);
        editor.apply();
    }

    private static void importNewerLegacyMirrors(
            Context context,
            int userId,
            int profileId
    ) {
        SharedPreferences prefs = prefs(context);
        Map<String, ?> all = prefs.getAll();
        if (all == null || all.isEmpty()) return;

        String prefix = scopePrefix(userId, profileId);
        SharedPreferences.Editor editor = prefs.edit();
        boolean changed = false;

        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String baseKey = entry.getKey();
            if (baseKey == null || baseKey.startsWith(V2_PREFIX)) continue;

            Identity identity = parseBaseKey(baseKey);
            if (identity == null) continue;

            int position = readInt(entry.getValue());
            if (position < MINIMUM_PROGRESS_SECONDS) continue;

            String scopedKey = prefix + baseKey;
            long legacyTime = prefs.getLong(baseKey + "_time", 0L);
            long scopedTime = prefs.getLong(scopedKey + "_time", 0L);

            if (prefs.contains(scopedKey) && legacyTime <= scopedTime) {
                continue;
            }

            int duration = prefs.getInt(baseKey + "_duration", 0);
            boolean completed =
                    duration > 0
                            && ((double) position / (double) duration) >= COMPLETION_RATIO;

            long oldRevision = readLongCompat(
                    prefs,
                    scopedKey + "_revision",
                    0L
            );

            writeRecord(
                    editor,
                    scopedKey,
                    completed && duration > 0 ? duration : position,
                    duration,
                    legacyTime,
                    prefs.getString(baseKey + "_title", ""),
                    prefs.getString(baseKey + "_poster", ""),
                    prefs.getString(baseKey + "_backdrop", ""),
                    identity.mediaType,
                    identity.seasonNumber,
                    identity.episodeNumber,
                    prefs.getInt(baseKey + "_episode_tmdb_id", 0),
                    prefs.getString(baseKey + "_show_title", ""),
                    prefs.getString(baseKey + "_episode_title", ""),
                    prefs.getString(baseKey + "_still", ""),
                    true,
                    completed,
                    Math.max(1L, oldRevision + 1L),
                    prefs.getInt(scopedKey + "_progress_version", 0),
                    userId,
                    profileId
            );

            changed = true;
        }

        if (changed) editor.apply();
    }

    private static Snapshot readSnapshot(
            SharedPreferences prefs,
            String storageKey,
            String baseKey
    ) {
        Snapshot snapshot = new Snapshot();

        if (prefs == null || storageKey == null || storageKey.isEmpty()) {
            return snapshot;
        }

        if (!prefs.contains(storageKey)) {
            return snapshot;
        }

        Identity identity = parseBaseKey(baseKey);
        if (identity == null) return snapshot;

        snapshot.exists = true;
        snapshot.baseKey = baseKey;
        snapshot.storageKey = storageKey;
        snapshot.mediaId = identity.mediaId;
        snapshot.mediaType = identity.mediaType;
        snapshot.seasonNumber = identity.seasonNumber;
        snapshot.episodeNumber = identity.episodeNumber;

        snapshot.savedSeconds = readInt(prefs.getAll().get(storageKey));
        snapshot.durationSeconds = prefs.getInt(storageKey + "_duration", 0);
        snapshot.watchedAt = prefs.getLong(storageKey + "_time", 0L);

        snapshot.title = safe(prefs.getString(storageKey + "_title", ""));
        snapshot.posterUrl = safe(prefs.getString(storageKey + "_poster", ""));
        snapshot.backdropUrl = safe(prefs.getString(storageKey + "_backdrop", ""));
        snapshot.showTitle = safe(prefs.getString(storageKey + "_show_title", ""));
        snapshot.episodeTitle = safe(prefs.getString(storageKey + "_episode_title", ""));
        snapshot.stillUrl = safe(prefs.getString(storageKey + "_still", ""));
        snapshot.episodeTmdbId = prefs.getInt(storageKey + "_episode_tmdb_id", 0);

        snapshot.dirty = prefs.getBoolean(storageKey + "_dirty", false);
        snapshot.completed = prefs.getBoolean(storageKey + "_completed", false);
        snapshot.revision = readLongCompat(prefs, storageKey + "_revision", 0L);
        snapshot.dismissed = prefs.getBoolean(storageKey + "_dismissed", false);
        snapshot.progressVersion = Math.max(
                0,
                prefs.getInt(storageKey + "_progress_version", 0)
        );
        snapshot.ownerUserId = Math.max(
                0,
                prefs.getInt(storageKey + "_owner_user", 0)
        );
        snapshot.ownerProfileId = Math.max(
                0,
                prefs.getInt(storageKey + "_owner_profile", 0)
        );

        return snapshot;
    }

    private static ContinueWatchingItem toItem(Snapshot snapshot) {
        return new ContinueWatchingItem(
                snapshot.mediaId,
                snapshot.mediaType,
                snapshot.title,
                snapshot.posterUrl,
                snapshot.backdropUrl,
                snapshot.savedSeconds,
                snapshot.durationSeconds,
                snapshot.seasonNumber,
                snapshot.episodeNumber,
                snapshot.episodeTmdbId,
                snapshot.showTitle,
                snapshot.episodeTitle,
                snapshot.stillUrl,
                snapshot.progressVersion,
                snapshot.progressVersion > 0,
                snapshot.watchedAt,
                snapshot.dirty,
                snapshot.completed,
                snapshot.revision,
                snapshot.ownerUserId,
                snapshot.ownerProfileId,
                snapshot.storageKey
        );
    }

    private static void writeRecord(
            SharedPreferences.Editor editor,
            String key,
            int position,
            int duration,
            long watchedAt,
            String title,
            String posterUrl,
            String backdropUrl,
            String mediaType,
            int seasonNumber,
            int episodeNumber,
            int episodeTmdbId,
            String showTitle,
            String episodeTitle,
            String stillUrl,
            boolean dirty,
            boolean completed,
            long revision,
            int progressVersion,
            int ownerUserId,
            int ownerProfileId
    ) {
        editor.putInt(key, Math.max(0, position));
        editor.putInt(key + "_duration", Math.max(0, duration));
        editor.putLong(key + "_time", Math.max(0L, watchedAt));
        editor.putString(key + "_title", safe(title));
        editor.putString(key + "_poster", safe(posterUrl));
        editor.putString(key + "_backdrop", safe(backdropUrl));

        if (
                "tv".equalsIgnoreCase(mediaType)
                        && seasonNumber >= 0
                        && episodeNumber > 0
        ) {
            editor.putString(key + "_show_title", safe(showTitle));
            editor.putString(key + "_episode_title", safe(episodeTitle));
            editor.putString(key + "_still", safe(stillUrl));
            editor.putInt(key + "_episode_tmdb_id", Math.max(0, episodeTmdbId));
        } else {
            editor.remove(key + "_show_title");
            editor.remove(key + "_episode_title");
            editor.remove(key + "_still");
            editor.remove(key + "_episode_tmdb_id");
        }

        editor.putBoolean(key + "_dirty", dirty);
        editor.putBoolean(key + "_completed", completed);
        editor.remove(key + "_dismissed");
        editor.putLong(key + "_revision", Math.max(0L, revision));
        editor.putInt(key + "_progress_version", Math.max(0, progressVersion));
        editor.putInt(key + "_owner_user", Math.max(0, ownerUserId));
        editor.putInt(key + "_owner_profile", Math.max(0, ownerProfileId));
    }

    private static void writeLegacyMirror(
            SharedPreferences.Editor editor,
            String key,
            int position,
            int duration,
            long watchedAt,
            String title,
            String posterUrl,
            String backdropUrl,
            String mediaType,
            int seasonNumber,
            int episodeNumber,
            int episodeTmdbId,
            String showTitle,
            String episodeTitle,
            String stillUrl
    ) {
        editor.putInt(key, Math.max(0, position));
        editor.putInt(key + "_duration", Math.max(0, duration));
        editor.putLong(key + "_time", Math.max(0L, watchedAt));
        editor.putString(key + "_title", safe(title));
        editor.putString(key + "_poster", safe(posterUrl));
        editor.putString(key + "_backdrop", safe(backdropUrl));

        if (
                "tv".equalsIgnoreCase(mediaType)
                        && seasonNumber >= 0
                        && episodeNumber > 0
        ) {
            editor.putString(key + "_show_title", safe(showTitle));
            editor.putString(key + "_episode_title", safe(episodeTitle));
            editor.putString(key + "_still", safe(stillUrl));
            editor.putInt(key + "_episode_tmdb_id", Math.max(0, episodeTmdbId));
        }
    }

    private static void removeRecord(
            SharedPreferences.Editor editor,
            String key
    ) {
        if (editor == null || key == null || key.trim().isEmpty()) return;

        editor.remove(key);

        for (String suffix : RECORD_SUFFIXES) {
            editor.remove(key + suffix);
        }
    }

    private static String storageKeyForCurrentProfile(
            Context context,
            String baseKey
    ) {
        String prefix = scopePrefix(context);
        return prefix.isEmpty() ? baseKey : prefix + baseKey;
    }

    private static String scopePrefix(Context context) {
        return scopePrefix(currentUserId(context), currentProfileId(context));
    }

    private static String scopePrefix(int userId, int profileId) {
        if (userId <= 0 || profileId <= 0) return "";
        return V2_PREFIX + "u" + userId + "_p" + profileId + "__";
    }

    private static int currentUserId(Context context) {
        try {
            return Math.max(0, StreamixSession.getUserId(context));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int currentProfileId(Context context) {
        try {
            return Math.max(0, StreamixSession.getSelectedProfileId(context));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean shouldWriteLegacyCompatibilityMirror(
            Context context
    ) {
        if (context == null) return false;

        int userId = currentUserId(context);
        int profileId = currentProfileId(context);

        /* Before profile identity is available, the legacy key is the record. */
        if (userId <= 0 || profileId <= 0) return true;

        SharedPreferences prefs = prefs(context);

        if (!prefs.getBoolean(LEGACY_CLAIMED, false)) {
            return true;
        }

        return prefs.getInt(LEGACY_OWNER_USER, 0) == userId
                && prefs.getInt(LEGACY_OWNER_PROFILE, 0) == profileId;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String buildBaseKey(
            long tmdbId,
            String mediaType,
            int seasonNumber,
            int episodeNumber
    ) {
        if (tmdbId <= 0L) return "";

        String normalizedType = normalizeMediaType(mediaType);

        if (
                "tv".equals(normalizedType)
                        && seasonNumber >= 0
                        && episodeNumber > 0
        ) {
            return "tv_" + tmdbId
                    + "_s" + seasonNumber
                    + "_e" + episodeNumber;
        }

        return ("tv".equals(normalizedType) ? "tv_" : "movie_") + tmdbId;
    }

    private static Identity parseBaseKey(String key) {
        if (key == null || key.trim().isEmpty()) return null;

        Matcher movieMatcher = MOVIE_KEY.matcher(key);
        Matcher episodeMatcher = TV_EPISODE_KEY.matcher(key);
        Matcher legacyTvMatcher = LEGACY_TV_KEY.matcher(key);

        try {
            if (movieMatcher.matches()) {
                return new Identity(
                        Integer.parseInt(movieMatcher.group(1)),
                        "movie",
                        -1,
                        0
                );
            }

            if (episodeMatcher.matches()) {
                return new Identity(
                        Integer.parseInt(episodeMatcher.group(1)),
                        "tv",
                        Integer.parseInt(episodeMatcher.group(2)),
                        Integer.parseInt(episodeMatcher.group(3))
                );
            }

            if (legacyTvMatcher.matches()) {
                return new Identity(
                        Integer.parseInt(legacyTvMatcher.group(1)),
                        "tv",
                        -1,
                        0
                );
            }
        } catch (Exception ignored) {
        }

        return null;
    }

    private static int readInt(Object value) {
        if (value == null) return 0;

        try {
            if (value instanceof Integer) return (Integer) value;
            if (value instanceof Long) return ((Long) value).intValue();
            if (value instanceof Number) return ((Number) value).intValue();
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static long readLongCompat(
            SharedPreferences prefs,
            String key,
            long fallback
    ) {
        if (prefs == null || key == null) return fallback;

        Object value = prefs.getAll().get(key);
        if (value == null) return fallback;

        try {
            if (value instanceof Long) return (Long) value;
            if (value instanceof Integer) return ((Integer) value).longValue();
            if (value instanceof Number) return ((Number) value).longValue();
            return Long.parseLong(String.valueOf(value));
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static String normalizeMediaType(String value) {
        return "tv".equalsIgnoreCase(safe(value)) ? "tv" : "movie";
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static final class Identity {
        final int mediaId;
        final String mediaType;
        final int seasonNumber;
        final int episodeNumber;

        Identity(
                int mediaId,
                String mediaType,
                int seasonNumber,
                int episodeNumber
        ) {
            this.mediaId = mediaId;
            this.mediaType = mediaType;
            this.seasonNumber = seasonNumber;
            this.episodeNumber = episodeNumber;
        }
    }
}
