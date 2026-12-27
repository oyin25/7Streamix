package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Learns a show's intro from the viewer.
 *
 * When the viewer skips forward by 25 s to 4 min in the first 15 minutes of an
 * episode, PlayerActivity reports it here. The first report is kept as a
 * candidate. A second, similar report (start and end within 20 s) in another
 * episode of the same season confirms it, and from then on the player offers a
 * "Skip intro" button over that range.
 *
 * Everything is stored locally; nothing is sent to a server.
 */
final class StreamixIntroStore {

    private static final String PREFS = "StreamixIntro";

    private static final double TOLERANCE_SECONDS = 20.0;
    private static final double MIN_INTRO_SECONDS = 25.0;
    private static final double MAX_INTRO_SECONDS = 240.0;
    private static final double MAX_START_SECONDS = 900.0;

    static final class Intro {
        final int start;
        final int end;

        Intro(int start, int end) {
            this.start = start;
            this.end = end;
        }
    }

    private StreamixIntroStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Intro parse(String value) {
        if (value == null) {
            return null;
        }
        try {
            String[] parts = value.split(",");
            if (parts.length != 2) {
                return null;
            }
            int start = Integer.parseInt(parts[0].trim());
            int end = Integer.parseInt(parts[1].trim());
            return end > start && start >= 0 ? new Intro(start, end) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Season-specific intro first, then the show-wide one. */
    static Intro get(Context context, long tmdbId, int season) {
        SharedPreferences p = prefs(context);
        Intro intro = parse(p.getString("i:" + tmdbId + ":" + season, null));
        if (intro == null) {
            intro = parse(p.getString("i:" + tmdbId, null));
        }
        return intro;
    }

    /**
     * @return true if this report confirmed (and saved) an intro.
     */
    static boolean reportSkip(
            Context context,
            long tmdbId,
            int season,
            double startSeconds,
            double endSeconds
    ) {
        double length = endSeconds - startSeconds;
        if (
                startSeconds < 0.0
                        || startSeconds > MAX_START_SECONDS
                        || length < MIN_INTRO_SECONDS
                        || length > MAX_INTRO_SECONDS
        ) {
            return false;
        }

        SharedPreferences p = prefs(context);
        String candidateKey = "c:" + tmdbId + ":" + season;
        Intro candidate = parse(p.getString(candidateKey, null));

        if (
                candidate != null
                        && Math.abs(candidate.start - startSeconds) <= TOLERANCE_SECONDS
                        && Math.abs(candidate.end - endSeconds) <= TOLERANCE_SECONDS
        ) {
            int start = (int) Math.round(Math.min(candidate.start, startSeconds));
            int end = (int) Math.round((candidate.end + endSeconds) / 2.0);
            String value = start + "," + end;

            p.edit()
                    .putString("i:" + tmdbId + ":" + season, value)
                    .putString("i:" + tmdbId, value)
                    .remove(candidateKey)
                    .apply();
            return true;
        }

        p.edit()
                .putString(
                        candidateKey,
                        Math.round(startSeconds) + "," + Math.round(endSeconds)
                )
                .apply();
        return false;
    }

    static void clear(Context context, long tmdbId) {
        SharedPreferences p = prefs(context);
        SharedPreferences.Editor editor = p.edit();
        for (String key : p.getAll().keySet()) {
            if (
                    key.equals("i:" + tmdbId)
                            || key.startsWith("i:" + tmdbId + ":")
                            || key.startsWith("c:" + tmdbId + ":")
            ) {
                editor.remove(key);
            }
        }
        editor.apply();
    }
}
