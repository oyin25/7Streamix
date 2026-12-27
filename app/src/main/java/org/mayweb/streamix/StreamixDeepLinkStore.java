package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Small app-private handoff store for App-Link actions that arrive before the
 * user is authenticated. Only one pending action is kept at a time.
 *
 * This is navigation state, never payment or entitlement evidence.
 */
public final class StreamixDeepLinkStore {

    private static final String PREFS = "streamix_pending_app_link";
    private static final String KEY_KIND = "kind";
    private static final String KEY_VALUE = "value";
    private static final String KEY_CREATED_AT = "created_at";

    private static final String KIND_PAYMENT = "payment";
    private static final String KIND_PAIRING = "pairing";

    /* TV pairing is server-side 10 minutes; local state should not outlive it. */
    private static final long PAIRING_MAX_AGE_MS = 12L * 60L * 1000L;

    /* Payment return is only a route back into verification, not proof. */
    private static final long PAYMENT_MAX_AGE_MS = 24L * 60L * 60L * 1000L;

    private StreamixDeepLinkStore() {
    }

    public static void savePendingPairingToken(Context context, String token) {
        save(context, KIND_PAIRING, clean(token));
    }

    public static void savePendingPaymentUri(Context context, String uri) {
        save(context, KIND_PAYMENT, clean(uri));
    }

    public static String consumePendingPairingToken(Context context) {
        return consume(context, KIND_PAIRING, PAIRING_MAX_AGE_MS);
    }

    public static String consumePendingPaymentUri(Context context) {
        return consume(context, KIND_PAYMENT, PAYMENT_MAX_AGE_MS);
    }

    public static void clear(Context context) {
        if (context == null) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .apply();
    }

    private static void save(Context context, String kind, String value) {
        if (context == null || value.isEmpty()) return;

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_KIND, kind)
                .putString(KEY_VALUE, value)
                .putLong(KEY_CREATED_AT, System.currentTimeMillis())
                .apply();
    }

    private static String consume(Context context, String expectedKind, long maxAgeMs) {
        if (context == null) return "";

        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String kind = clean(prefs.getString(KEY_KIND, ""));
        String value = clean(prefs.getString(KEY_VALUE, ""));
        long createdAt = prefs.getLong(KEY_CREATED_AT, 0L);

        if (!expectedKind.equals(kind)) return "";

        prefs.edit().clear().apply();

        long age = createdAt > 0L ? System.currentTimeMillis() - createdAt : Long.MAX_VALUE;
        if (value.isEmpty() || age < 0L || age > maxAgeMs) return "";
        return value;
    }

    private static String clean(String value) {
        if (value == null) return "";
        String result = value.trim();
        return "null".equalsIgnoreCase(result) ? "" : result;
    }
}
