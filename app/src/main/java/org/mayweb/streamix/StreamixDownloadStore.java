package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;

import org.json.JSONObject;

import java.io.File;

public final class StreamixDownloadStore {

    private static final String PREF_NAME =
            "streamix_download_transfer_store";

    private static final String KEY_PREFIX =
            "download_";

    private StreamixDownloadStore() {
    }

    private static SharedPreferences prefs(
            Context context
    ) {
        return context.getApplicationContext()
                .getSharedPreferences(
                        PREF_NAME,
                        Context.MODE_PRIVATE
                );
    }

    public static synchronized void save(
            Context context,
            StreamixDownloadSpec spec
    ) {
        if (
                context == null
                        || spec == null
                        || spec.downloadId == null
                        || spec.downloadId.trim().isEmpty()
        ) {
            return;
        }

        try {
            spec.updatedAtMs =
                    System.currentTimeMillis();

            prefs(context)
                    .edit()
                    .putString(
                            KEY_PREFIX
                                    + spec.downloadId,
                            spec.toJson()
                                    .toString()
                    )
                    .apply();

        } catch (Exception ignored) {
        }
    }

    public static synchronized StreamixDownloadSpec get(
            Context context,
            String downloadId
    ) {
        if (
                context == null
                        || downloadId == null
                        || downloadId.trim().isEmpty()
        ) {
            return null;
        }

        String raw =
                prefs(context)
                        .getString(
                                KEY_PREFIX
                                        + downloadId,
                                ""
                        );

        if (
                raw == null
                        || raw.trim().isEmpty()
        ) {
            return null;
        }

        try {
            return StreamixDownloadSpec.fromJson(
                    new JSONObject(raw)
            );

        } catch (Exception ignored) {
            return null;
        }
    }


    /**
     * Returns every locally persisted download that belongs to the cached
     * Streamix account/profile on this device. No network access is performed.
     *
     * When an access token expires we intentionally preserve userId/profileId,
     * therefore this list is still available in airplane mode. After an explicit
     * logout StreamixSession.clear() removes that identity and this method returns
     * an empty list instead of exposing another profile's downloads.
     */
    public static synchronized java.util.ArrayList<StreamixDownloadSpec>
    getAllForCurrentProfile(Context context) {
        java.util.ArrayList<StreamixDownloadSpec> result =
                new java.util.ArrayList<>();

        if (context == null) {
            return result;
        }

        int cachedUserId =
                StreamixSession.getUserId(context);

        int selectedProfileId =
                StreamixSession.getSelectedProfileId(context);

        if (cachedUserId <= 0 && selectedProfileId <= 0) {
            return result;
        }

        java.util.Map<String, ?> all =
                prefs(context).getAll();

        for (java.util.Map.Entry<String, ?> entry : all.entrySet()) {
            if (
                    entry == null
                            || entry.getKey() == null
                            || !entry.getKey().startsWith(KEY_PREFIX)
                            || !(entry.getValue() instanceof String)
            ) {
                continue;
            }

            try {
                StreamixDownloadSpec spec =
                        StreamixDownloadSpec.fromJson(
                                new JSONObject((String) entry.getValue())
                        );

                if (
                        spec == null
                                || spec.downloadId == null
                                || spec.downloadId.trim().isEmpty()
                ) {
                    continue;
                }

                if (
                        cachedUserId > 0
                                && spec.userId > 0
                                && spec.userId != cachedUserId
                ) {
                    continue;
                }

                if (
                        selectedProfileId > 0
                                && spec.profileId > 0
                                && spec.profileId != selectedProfileId
                ) {
                    continue;
                }

                /*
                 * If there is no selected profile, do not expose a download that
                 * is explicitly owned by a profile. This is the safe behavior
                 * after an explicit logout/profile reset.
                 */
                if (selectedProfileId <= 0 && spec.profileId > 0) {
                    continue;
                }

                result.add(spec);

            } catch (Throwable ignored) {
            }
        }

        java.util.Collections.sort(
                result,
                new java.util.Comparator<StreamixDownloadSpec>() {
                    @Override
                    public int compare(
                            StreamixDownloadSpec first,
                            StreamixDownloadSpec second
                    ) {
                        long a = first != null ? first.updatedAtMs : 0L;
                        long b = second != null ? second.updatedAtMs : 0L;
                        return a == b ? 0 : (a < b ? 1 : -1);
                    }
                }
        );

        return result;
    }


    public static synchronized boolean deleteLocalFiles(
            Context context,
            StreamixDownloadSpec spec
    ) {
        if (
                context == null
                        || spec == null
        ) {
            return false;
        }

        boolean success =
                true;

        // Final file saved by the transfer engine.
        if (
                spec.localPath != null
                        && !spec.localPath.trim().isEmpty()
        ) {
            try {
                File finalByPath =
                        new File(
                                spec.localPath.trim()
                        );

                if (
                        finalByPath.exists()
                                && !finalByPath.delete()
                ) {
                    success = false;
                }
            } catch (Exception ignored) {
                success = false;
            }
        }

        // The regular Streamix download directory.
        try {
            File directory =
                    context.getApplicationContext()
                            .getExternalFilesDir(
                                    Environment.DIRECTORY_MOVIES
                            );

            if (directory == null) {
                directory =
                        new File(
                                context.getApplicationContext()
                                        .getFilesDir(),
                                "Movies"
                        );
            }

            directory =
                    new File(
                            directory,
                            "Streamix"
                    );

            if (
                    spec.fileName != null
                            && !spec.fileName.trim().isEmpty()
            ) {
                File finalFile =
                        new File(
                                directory,
                                spec.fileName
                        );

                File partialFile =
                        new File(
                                directory,
                                spec.fileName
                                        + ".part"
                        );

                if (
                        finalFile.exists()
                                && !finalFile.delete()
                ) {
                    success = false;
                }

                if (
                        partialFile.exists()
                                && !partialFile.delete()
                ) {
                    success = false;
                }
            }

        } catch (Exception ignored) {
            success = false;
        }

        spec.localPath = "";
        spec.downloadedBytes = 0L;

        save(
                context,
                spec
        );

        return success;
    }


    /**
     * Find a completed local download matching the exact media identity.
     * Continue Watching has media identity but not download_id, so this is
     * the bridge from playback history to the device's local file.
     */
    public static synchronized StreamixDownloadSpec findCompletedForMedia(
            Context context,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber
    ) {
        if (context == null || tmdbId <= 0) {
            return null;
        }

        String wantedType =
                normalizeMediaType(mediaType);

        int selectedProfileId =
                StreamixSession.getSelectedProfileId(context);

        StreamixDownloadSpec best = null;
        long bestUpdatedAt = Long.MIN_VALUE;

        java.util.Map<String, ?> all =
                prefs(context).getAll();

        for (java.util.Map.Entry<String, ?> entry : all.entrySet()) {
            if (
                    entry == null
                            || entry.getKey() == null
                            || !entry.getKey().startsWith(KEY_PREFIX)
                            || !(entry.getValue() instanceof String)
            ) {
                continue;
            }

            try {
                StreamixDownloadSpec spec =
                        StreamixDownloadSpec.fromJson(
                                new JSONObject(
                                        (String) entry.getValue()
                                )
                        );

                if (
                        spec == null
                                || spec.tmdbId != tmdbId
                                || !"completed".equalsIgnoreCase(
                                spec.status == null ? "" : spec.status.trim()
                        )
                ) {
                    continue;
                }

                if (
                        selectedProfileId > 0
                                && spec.profileId > 0
                                && selectedProfileId != spec.profileId
                ) {
                    continue;
                }

                if (
                        !wantedType.equals(
                                normalizeMediaType(spec.mediaType)
                        )
                ) {
                    continue;
                }

                if ("tv".equals(wantedType)) {
                    if (
                            spec.seasonNumber != seasonNumber
                                    || spec.episodeNumber != episodeNumber
                    ) {
                        continue;
                    }
                }

                if (!hasUsableLocalFile(spec)) {
                    continue;
                }

                if (
                        best == null
                                || spec.updatedAtMs > bestUpdatedAt
                ) {
                    best = spec;
                    bestUpdatedAt = spec.updatedAtMs;
                }

            } catch (Throwable ignored) {
            }
        }

        return best;
    }


    /**
     * Finds the newest readable local file for the exact movie/episode identity,
     * regardless of which backend/claim UUID currently owns it.
     *
     * This is intentionally UUID-independent. Share claims can replace a backend
     * download UUID while the physical file remains the same Android file.
     */
    public static synchronized StreamixDownloadSpec findUsableForMedia(
            Context context,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber
    ) {
        if (context == null || tmdbId <= 0) {
            return null;
        }

        String wantedType = normalizeMediaType(mediaType);
        int selectedProfileId = StreamixSession.getSelectedProfileId(context);

        StreamixDownloadSpec best = null;
        long bestUpdatedAt = Long.MIN_VALUE;

        java.util.Map<String, ?> all = prefs(context).getAll();

        for (java.util.Map.Entry<String, ?> entry : all.entrySet()) {
            if (entry == null
                    || entry.getKey() == null
                    || !entry.getKey().startsWith(KEY_PREFIX)
                    || !(entry.getValue() instanceof String)) {
                continue;
            }

            try {
                StreamixDownloadSpec spec = StreamixDownloadSpec.fromJson(
                        new JSONObject((String) entry.getValue())
                );

                if (spec == null
                        || spec.tmdbId != tmdbId
                        || !wantedType.equals(normalizeMediaType(spec.mediaType))) {
                    continue;
                }

                if (selectedProfileId > 0
                        && spec.profileId > 0
                        && selectedProfileId != spec.profileId) {
                    continue;
                }

                if ("tv".equals(wantedType)
                        && (spec.seasonNumber != seasonNumber
                        || spec.episodeNumber != episodeNumber)) {
                    continue;
                }

                if (!hasUsableLocalFile(spec)) {
                    continue;
                }

                if (best == null || spec.updatedAtMs > bestUpdatedAt) {
                    best = spec;
                    bestUpdatedAt = spec.updatedAtMs;
                }

            } catch (Throwable ignored) {
            }
        }

        return best;
    }


    /**
     * Finds the newest local transfer record for an exact movie/episode identity.
     * Unlike findUsableForMedia(), this also works for prepared/downloading/paused
     * records whose final video file does not exist yet.
     */
    public static synchronized StreamixDownloadSpec findLatestForMedia(
            Context context,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber
    ) {
        if (context == null || tmdbId <= 0) {
            return null;
        }

        String wantedType = normalizeMediaType(mediaType);
        int selectedProfileId = StreamixSession.getSelectedProfileId(context);

        StreamixDownloadSpec best = null;
        long bestUpdatedAt = Long.MIN_VALUE;

        java.util.Map<String, ?> all = prefs(context).getAll();

        for (java.util.Map.Entry<String, ?> entry : all.entrySet()) {
            if (entry == null
                    || entry.getKey() == null
                    || !entry.getKey().startsWith(KEY_PREFIX)
                    || !(entry.getValue() instanceof String)) {
                continue;
            }

            try {
                StreamixDownloadSpec spec = StreamixDownloadSpec.fromJson(
                        new JSONObject((String) entry.getValue())
                );

                if (spec == null
                        || spec.tmdbId != tmdbId
                        || !wantedType.equals(normalizeMediaType(spec.mediaType))) {
                    continue;
                }

                if (selectedProfileId > 0
                        && spec.profileId > 0
                        && selectedProfileId != spec.profileId) {
                    continue;
                }

                if ("tv".equals(wantedType)
                        && (spec.seasonNumber != seasonNumber
                        || spec.episodeNumber != episodeNumber)) {
                    continue;
                }

                if (best == null || spec.updatedAtMs > bestUpdatedAt) {
                    best = spec;
                    bestUpdatedAt = spec.updatedAtMs;
                }

            } catch (Throwable ignored) {
            }
        }

        return best;
    }


    public static boolean hasUsableLocalFile(
            StreamixDownloadSpec spec
    ) {
        if (
                spec == null
                        || spec.localPath == null
                        || spec.localPath.trim().isEmpty()
        ) {
            return false;
        }

        try {
            File file =
                    new File(spec.localPath.trim());

            return file.isFile()
                    && file.canRead()
                    && file.length() > 0L;

        } catch (Throwable ignored) {
            return false;
        }
    }


    private static String normalizeMediaType(
            String value
    ) {
        String clean =
                value == null
                        ? ""
                        : value.trim().toLowerCase(
                        java.util.Locale.US
                );

        if (
                "tv".equals(clean)
                        || "series".equals(clean)
                        || "show".equals(clean)
                        || "tvshow".equals(clean)
                        || "tv_show".equals(clean)
        ) {
            return "tv";
        }

        return "movie";
    }


    /**
     * Atomically persist an existing local file under a new authoritative
     * backend download UUID, then remove the old preference key. The media
     * file itself is never moved or deleted.
     */
    public static synchronized boolean replaceDownloadId(
            Context context,
            String oldDownloadId,
            StreamixDownloadSpec spec
    ) {
        if (context == null
                || spec == null
                || spec.downloadId == null
                || spec.downloadId.trim().isEmpty()) {
            return false;
        }

        String newId = spec.downloadId.trim();
        String oldId = oldDownloadId != null ? oldDownloadId.trim() : "";

        try {
            spec.updatedAtMs = System.currentTimeMillis();

            SharedPreferences.Editor editor = prefs(context).edit();
            editor.putString(
                    KEY_PREFIX + newId,
                    spec.toJson().toString()
            );

            if (!oldId.isEmpty() && !oldId.equals(newId)) {
                editor.remove(KEY_PREFIX + oldId);
            }

            // commit() is intentional here: Android must persist the new UUID
            // before retrying Streamix Share against the backend.
            return editor.commit();

        } catch (Exception ignored) {
            return false;
        }
    }


    /**
     * Clear stale FAILED/DELETED local preference records for the same logical
     * media after prepare returns the canonical UUID. This never deletes media
     * files and never removes active/completed records.
     */
    public static synchronized void pruneTerminalDuplicatesForMedia(
            Context context,
            String keepDownloadId,
            String mediaType,
            int tmdbId,
            int seasonNumber,
            int episodeNumber
    ) {
        if (context == null || tmdbId <= 0) {
            return;
        }

        String keep = keepDownloadId == null ? "" : keepDownloadId.trim();
        String wantedType = normalizeMediaType(mediaType);
        java.util.Map<String, ?> all = prefs(context).getAll();
        SharedPreferences.Editor editor = prefs(context).edit();
        boolean changed = false;

        for (java.util.Map.Entry<String, ?> entry : all.entrySet()) {
            if (entry == null
                    || entry.getKey() == null
                    || !entry.getKey().startsWith(KEY_PREFIX)
                    || !(entry.getValue() instanceof String)) {
                continue;
            }

            try {
                StreamixDownloadSpec spec = StreamixDownloadSpec.fromJson(
                        new JSONObject((String) entry.getValue())
                );

                if (spec == null
                        || spec.downloadId == null
                        || keep.equals(spec.downloadId.trim())
                        || spec.tmdbId != tmdbId
                        || !wantedType.equals(normalizeMediaType(spec.mediaType))) {
                    continue;
                }

                if ("tv".equals(wantedType)
                        && (spec.seasonNumber != seasonNumber
                        || spec.episodeNumber != episodeNumber)) {
                    continue;
                }

                String status = spec.status == null
                        ? ""
                        : spec.status.trim().toLowerCase(java.util.Locale.US);

                if ("failed".equals(status) || "deleted".equals(status)) {
                    editor.remove(KEY_PREFIX + spec.downloadId);
                    changed = true;
                }

            } catch (Throwable ignored) {
            }
        }

        if (changed) {
            editor.apply();
        }
    }

    public static synchronized void remove(
            Context context,
            String downloadId
    ) {
        if (
                context == null
                        || downloadId == null
                        || downloadId.trim().isEmpty()
        ) {
            return;
        }

        prefs(context)
                .edit()
                .remove(
                        KEY_PREFIX
                                + downloadId
                )
                .apply();
    }
}
