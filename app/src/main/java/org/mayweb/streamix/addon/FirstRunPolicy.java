package org.mayweb.streamix.addon;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Decides whether the user already has an add-on that can supply movies and
 * series. The "Set up your sources" page is for people who do not.
 *
 * A sports-only add-on (events / live TV) must not count: installing one from
 * the sports suggestion would otherwise hide the page that recommends
 * Torrentio and Magnetio, leaving the user with nothing to stream movies from.
 */
public final class FirstRunPolicy {

    private FirstRunPolicy() {
    }

    public static boolean hasStreamSource(Context context) {
        if (context == null) return false;

        JSONArray installed = AddonStore.getAll(context);
        if (installed == null) return false;

        for (int i = 0; i < installed.length(); i++) {
            JSONObject entry = installed.optJSONObject(i);
            if (entry == null) continue;
            if (!entry.optBoolean("enabled", true)) continue;

            JSONObject manifest = entry.optJSONObject("manifest");

            // Unknown manifest: assume it is a real source rather than nag.
            if (manifest == null) return true;

            JSONArray types = manifest.optJSONArray("types");
            if (types == null || types.length() == 0) return true;

            for (int t = 0; t < types.length(); t++) {
                String type = types.optString(t, "");
                if ("movie".equalsIgnoreCase(type)
                        || "series".equalsIgnoreCase(type)
                        || "anime".equalsIgnoreCase(type)) {
                    return true;
                }
            }
        }

        return false;
    }
}
