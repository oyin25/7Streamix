package org.mayweb.streamix;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Handles stremio:///detail/{movie|series}/{id} links sent by TV launchers.
 * These open a title; they are not add-on install links.
 */
public final class StremioLinkRouter {

    private static final String TAG = "StremioLinkRouter";

    private StremioLinkRouter() {
    }

    /** Returns true when the link was a title link and has been taken over. */
    public static boolean route(final Activity activity, String link) {
        final List<String> parts = parts(link);
        if (parts.size() < 3 || !"detail".equalsIgnoreCase(parts.get(0))) {
            return false;
        }

        // Same rule as Watch Next: never skip login, profile choice or PIN.
        if (!StreamixSession.isLoggedIn(activity)
                || !StreamixSession.hasSelectedProfile(activity)
                || StreamixSession.isSelectedProfilePinProtected(activity)) {
            Toast.makeText(activity, "Open your Streamix profile, then select the title again.",
                    Toast.LENGTH_LONG).show();
            activity.startActivity(new Intent(activity, SplashActivity.class));
            activity.finish();
            return true;
        }

        final boolean tv = "series".equalsIgnoreCase(parts.get(1))
                || "tv".equalsIgnoreCase(parts.get(1));
        final String id = parts.get(2);
        final String videoId = parts.size() > 3 ? parts.get(3) : "";

        new Thread(new Runnable() {
            @Override
            public void run() {
                int tmdbId = 0;
                String title = "";
                try {
                    if (id.startsWith("tmdb:")) {
                        tmdbId = Integer.parseInt(id.split(":")[1]);
                    } else if (id.matches("tt\\d+")) {
                        JSONObject meta = fetchMeta(tv ? "series" : "movie", id);
                        tmdbId = meta.optInt("moviedb_id", 0);
                        title = meta.optString("name", "");
                    }
                } catch (Exception error) {
                    Log.w(TAG, "Unable to resolve " + id, error);
                }
                open(activity, tmdbId, tv, id, videoId, title);
            }
        }, "sx-stremio-link").start();
        return true;
    }

    private static void open(final Activity activity, final int tmdbId, final boolean tv,
                             final String id, final String videoId, final String title) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) return;

                if (tmdbId <= 0) {
                    Toast.makeText(activity, "Streamix could not find this title.",
                            Toast.LENGTH_LONG).show();
                } else {
                    Intent intent = new Intent(activity, DetailsActivity.class);
                    intent.putExtra("media_id", tmdbId);
                    intent.putExtra("media_type", tv ? "tv" : "movie");
                    intent.putExtra("title", title);
                    if (id.startsWith("tt")) intent.putExtra("imdb_id", id);
                    if (tv && videoId.matches(".*:\\d{1,4}:\\d{1,5}")) {
                        String[] bits = videoId.split(":");
                        intent.putExtra("season", Integer.parseInt(bits[bits.length - 2]));
                        intent.putExtra("episode", Integer.parseInt(bits[bits.length - 1]));
                    }
                    activity.startActivity(intent);
                }
                activity.finish();
            }
        });
    }

    private static List<String> parts(String link) {
        List<String> parts = new ArrayList<>();
        if (link == null) return parts;

        Uri uri = Uri.parse(link.trim());
        if (!"stremio".equalsIgnoreCase(uri.getScheme())) return parts;

        // Covers both stremio:///detail/... and stremio://detail/...
        if ("detail".equalsIgnoreCase(uri.getHost())) parts.add("detail");
        parts.addAll(uri.getPathSegments());
        return parts;
    }

    private static JSONObject fetchMeta(String type, String imdbId) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "https://v3-cinemeta.strem.io/meta/" + type + "/" + imdbId + ".json")
                .openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return new JSONObject(out.toString("UTF-8")).getJSONObject("meta");
        } finally {
            connection.disconnect();
        }
    }
}
