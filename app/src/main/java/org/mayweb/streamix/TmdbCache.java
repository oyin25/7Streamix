package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;

public class TmdbCache {

    private static final String PREF_NAME = "tmdb_cache";

    public static final long TEN_MINUTES = 10 * 60 * 1000L;
    public static final long ONE_HOUR = 60 * 60 * 1000L;
    public static final long ONE_DAY = 24 * 60 * 60 * 1000L;
    public static final long SEVEN_DAYS = 7 * 24 * 60 * 60 * 1000L;

    private final SharedPreferences prefs;

    public TmdbCache(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public void save(String key, String json) {
        prefs.edit()
                .putString(key + "_json", json)
                .putLong(key + "_time", System.currentTimeMillis())
                .apply();
    }

    public String get(String key, long maxAgeMs) {
        String json = prefs.getString(key + "_json", "");
        long savedTime = prefs.getLong(key + "_time", 0);

        if (json == null || json.trim().isEmpty()) {
            return "";
        }

        long age = System.currentTimeMillis() - savedTime;

        if (age > maxAgeMs) {
            return "";
        }

        return json;
    }

    public String getAny(String key) {
        String json = prefs.getString(key + "_json", "");

        if (json == null) {
            return "";
        }

        return json;
    }

    public void clear() {
        prefs.edit().clear().apply();
    }
}