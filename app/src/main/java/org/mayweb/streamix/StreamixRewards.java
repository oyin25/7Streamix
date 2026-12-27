package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/**
 * Client side of the daily rewards system.
 *
 * Everything that matters is decided by the Streamix backend: whether a task
 * is done, whether a free download can be claimed, and whether a download is
 * allowed. The app only reports facts (a check-in, minutes watched) and shows
 * what the server answers. Nothing stored here can unlock a download.
 */
public final class StreamixRewards {

    private static final String PREFS = "streamix_rewards";
    private static final String K_PENDING_WATCH_SECONDS = "pending_watch_seconds";

    /** Report watch time once at least this much has accumulated. */
    private static final int MIN_REPORT_SECONDS = 30;

    private StreamixRewards() {
    }

    /**
     * Call when a playback session ends. Time is queued locally and sent to
     * the server; if the request fails it stays queued for the next session.
     */
    public static void reportWatch(Context context, long watchedMs) {
        if (context == null) return;

        final Context app = context.getApplicationContext();

        if (!StreamixSession.isLoggedIn(app)) return;

        final SharedPreferences prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        int pending = prefs.getInt(K_PENDING_WATCH_SECONDS, 0)
                + (int) Math.max(0L, watchedMs / 1000L);

        if (pending < MIN_REPORT_SECONDS) {
            prefs.edit().putInt(K_PENDING_WATCH_SECONDS, pending).apply();
            return;
        }

        final int sending = pending;
        prefs.edit().putInt(K_PENDING_WATCH_SECONDS, 0).apply();

        new StreamixAccountApiClient(app).rewardsReportWatch(
                sending,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        // Server owns the totals. Nothing to keep.
                    }

                    @Override
                    public void onError(String error) {
                        SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                        p.edit()
                                .putInt(K_PENDING_WATCH_SECONDS,
                                        p.getInt(K_PENDING_WATCH_SECONDS, 0) + sending)
                                .apply();
                    }
                }
        );
    }

    /** Some backends wrap the payload as {"data": {...}}. */
    public static JSONObject unwrap(JSONObject root) {
        if (root == null) return new JSONObject();
        if (root.has("tasks") || root.has("download_credits")) return root;

        JSONObject data = root.optJSONObject("data");
        return data != null ? data : root;
    }
}
