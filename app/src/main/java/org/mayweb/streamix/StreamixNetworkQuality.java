package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

/**
 * Chooses how aggressively the player should buffer for the current network.
 *
 * Two signals are combined:
 *
 *  1. What Android reports about the link right now (transport + downstream
 *     estimate). Useful on a very first launch, but only a rough prior.
 *  2. What actually happened in earlier sessions on the same kind of network
 *     (stalls per minute watched, smoothed). This is the real truth about the
 *     user's connection, and it works the same for HTTP, debrid and TorrServer
 *     streams because it measures the outcome, not the transport.
 *
 * GOOD reproduces the buffer values Streamix already used, so users on a fast
 * connection see no change. FAIR and POOR wait for more data before starting
 * and before resuming, and keep a larger forward buffer.
 */
public final class StreamixNetworkQuality {

    public static final int TIER_GOOD = 0;
    public static final int TIER_FAIR = 1;
    public static final int TIER_POOR = 2;

    private static final String PREFS = "streamix_network_quality";
    private static final String K_RATE_PREFIX = "stall_rate_per_min_";

    /** Values for DefaultLoadControl.Builder (all in milliseconds). */
    public static final class Plan {
        public final int tier;
        public final int minBufferMs;
        public final int maxBufferMs;
        public final int startMs;
        public final int rebufferMs;
        public final int backBufferMs;

        Plan(int tier, int minBufferMs, int maxBufferMs, int startMs, int rebufferMs, int backBufferMs) {
            this.tier = tier;
            this.minBufferMs = minBufferMs;
            this.maxBufferMs = maxBufferMs;
            this.startMs = startMs;
            this.rebufferMs = rebufferMs;
            this.backBufferMs = backBufferMs;
        }

        public String describe() {
            String name = tier == TIER_POOR ? "POOR" : tier == TIER_FAIR ? "FAIR" : "GOOD";
            return name + " min=" + minBufferMs + " max=" + maxBufferMs
                    + " start=" + startMs + " rebuffer=" + rebufferMs
                    + " back=" + backBufferMs;
        }
    }

    private StreamixNetworkQuality() {
    }

    /**
     * @param bufferAheadMs  forward buffer the player would normally use (already capped for TV)
     * @param baseBackMs     back buffer the player would normally use
     * @param fastLocalStart true for phone + local TorrServer (existing very fast start)
     */
    public static Plan plan(
            Context context,
            boolean tv,
            boolean fastLocalStart,
            int bufferAheadMs,
            int baseBackMs) {

        int tier = currentTier(context);

        // GOOD == the values Streamix shipped with.
        int min = Math.min(15_000, bufferAheadMs);
        int max = bufferAheadMs;
        int start = fastLocalStart ? 150 : 1_000;
        int rebuffer = fastLocalStart ? 5_000 : 8_000;
        int back = fastLocalStart ? Math.min(15_000, baseBackMs) : baseBackMs;

        if (tier == TIER_FAIR) {
            start = Math.max(start, fastLocalStart ? 1_500 : 2_000);
            rebuffer = Math.max(rebuffer, 6_000);
            max = Math.max(max, tv ? 30_000 : 45_000);
            min = Math.max(min, 20_000);
        } else if (tier == TIER_POOR) {
            start = Math.max(start, fastLocalStart ? 3_000 : 4_000);
            rebuffer = Math.max(rebuffer, 12_000);
            max = Math.max(max, tv ? 40_000 : 75_000);
            min = Math.max(min, 30_000);
            back = Math.max(back, tv ? 15_000 : 40_000);
        }

        // DefaultLoadControl requires: start/rebuffer <= min <= max.
        min = Math.min(min, max);
        min = Math.max(min, Math.max(start, rebuffer));
        max = Math.max(max, min);

        return new Plan(tier, min, max, start, rebuffer, back);
    }

    public static int currentTier(Context context) {
        int baseTier = TIER_GOOD;
        String transport = "other";

        try {
            ConnectivityManager cm = (ConnectivityManager)
                    context.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network active = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);

            if (caps != null) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    transport = "wifi";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    transport = "cell";
                } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                    transport = "eth";
                }

                int kbps = caps.getLinkDownstreamBandwidthKbps();
                if (kbps > 0) {
                    if (kbps < 3_000) baseTier = TIER_POOR;
                    else if (kbps < 9_000) baseTier = TIER_FAIR;
                }
            }
        } catch (Throwable ignored) {
            // Fall through with GOOD and no history: the safest default.
        }

        float rate = readRate(context, transport);
        if (rate < 0f) {
            return baseTier;
        }

        int historyTier = rate >= 0.6f ? TIER_POOR : rate >= 0.2f ? TIER_FAIR : TIER_GOOD;

        // The device says "very slow link" but earlier sessions were smooth:
        // trust the sessions, but stay one step cautious.
        if (baseTier == TIER_POOR && historyTier == TIER_GOOD) {
            return TIER_FAIR;
        }
        return historyTier;
    }

    /**
     * Records how a finished playback session went. Call once when the player
     * is released.
     *
     * @param watchedMs time actually spent playing (not buffering)
     * @param stalls    unexpected mid-playback stalls (seeks excluded)
     */
    public static void recordSession(Context context, long watchedMs, int stalls) {
        if (context == null) return;

        // Too short to say anything, unless it was already clearly bad.
        if (watchedMs < 60_000L && stalls < 2) return;

        float minutes = Math.max(1f, watchedMs / 60_000f);
        float sessionRate = stalls / minutes;

        String transport = transportKey(context);
        float old = readRate(context, transport);
        float updated = old < 0f ? sessionRate : (0.6f * old + 0.4f * sessionRate);

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putFloat(K_RATE_PREFIX + transport, updated)
                .apply();
    }

    // ------------------------------------------------------------------
    // Connectivity helpers
    // ------------------------------------------------------------------

    private static volatile int cachedTierValue = TIER_GOOD;
    private static volatile long cachedTierAt = 0L;

    /**
     * Same as currentTier() but re-evaluated at most every 5 seconds. Safe to
     * call from sorting comparators (SourceRanker).
     */
    public static int cachedTier(Context context) {
        long now = System.currentTimeMillis();
        if (now - cachedTierAt < 5_000L) {
            return cachedTierValue;
        }
        int tier = currentTier(context);
        cachedTierValue = tier;
        cachedTierAt = now;
        return tier;
    }

    /** True when Android reports a network that can reach the internet. */
    public static boolean isOnline(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    context.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network active = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
            return caps != null
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable ignored) {
            // If we cannot tell, do not claim the user is offline.
            return true;
        }
    }

    // ------------------------------------------------------------------

    private static float readRate(Context context, String transport) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getFloat(K_RATE_PREFIX + transport, -1f);
    }

    private static String transportKey(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    context.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network active = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
            if (caps != null) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "cell";
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "eth";
            }
        } catch (Throwable ignored) {
        }
        return "other";
    }
}
