package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;

import org.mayweb.streamix.addon.StreamSource;

/** Remembers the last source and track languages the viewer chose. */
public final class PlaybackChoiceMemory {

    private PlaybackChoiceMemory() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("streamix_choices", Context.MODE_PRIVATE);
    }

    public static void saveSource(Context c, StreamSource s) {
        prefs(c).edit().putString("addon", s.getAddonId())
                .putString("quality", s.getResolution()).apply();
    }

    /** Higher means closer to the last pick: same add-on counts most, then quality. */
    public static int matchScore(Context c, StreamSource s) {
        if (c == null) return 0;
        SharedPreferences p = prefs(c);
        int score = 0;
        if (p.getString("addon", "?").equals(s.getAddonId())) score += 2;
        if (p.getString("quality", "?").equals(s.getResolution())) score += 1;
        return score;
    }

    public static void saveLanguage(Context c, String key, String value) {
        if (value != null) prefs(c).edit().putString(key, value).apply();
    }

    public static String language(Context c, String key) {
        return prefs(c).getString(key, null);
    }
}
