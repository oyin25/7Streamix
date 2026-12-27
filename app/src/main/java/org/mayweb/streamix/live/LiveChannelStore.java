package org.mayweb.streamix.live;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/** Favourite and recently-working channels, kept on the device. */
final class LiveChannelStore {

    private static final String PREFS = "streamix_live_channels";
    private static final String KEY_FAVS = "favs";
    private static final String KEY_RECENTS = "recents";
    private static final int MAX_RECENTS = 24;

    private final SharedPreferences prefs;
    private final HashSet<String> favs = new HashSet<String>();
    private final ArrayList<String> recents = new ArrayList<String>();

    LiveChannelStore(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        Set<String> saved = prefs.getStringSet(KEY_FAVS, null);
        if (saved != null) favs.addAll(saved);

        try {
            JSONArray array = new JSONArray(prefs.getString(KEY_RECENTS, "[]"));
            for (int i = 0; i < array.length(); i++) {
                String key = array.optString(i, "");
                if (!key.isEmpty()) recents.add(key);
            }
        } catch (Exception ignored) {
        }
    }

    boolean isFav(String key) {
        return favs.contains(key);
    }

    int favCount() {
        return favs.size();
    }

    /** @return true when the channel is now a favourite. */
    boolean toggleFav(String key) {
        boolean now;
        if (favs.contains(key)) {
            favs.remove(key);
            now = false;
        } else {
            favs.add(key);
            now = true;
        }
        prefs.edit().putStringSet(KEY_FAVS, new HashSet<String>(favs)).apply();
        return now;
    }

    ArrayList<String> recents() {
        return new ArrayList<String>(recents);
    }

    void addRecent(String key) {
        if (key == null || key.isEmpty()) return;
        recents.remove(key);
        recents.add(0, key);
        while (recents.size() > MAX_RECENTS) recents.remove(recents.size() - 1);

        JSONArray array = new JSONArray();
        for (String item : recents) array.put(item);
        prefs.edit().putString(KEY_RECENTS, array.toString()).apply();
    }
}
