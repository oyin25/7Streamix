package org.mayweb.streamix;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.ArrayList;

public final class StreamixEntitlementManager {

    public interface Callback {
        void onResult(
                boolean premium,
                boolean verified,
                String message
        );
    }

    private static final Object LOCK = new Object();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long SOFT_CACHE_MS = 3000L;

    private static boolean inFlight = false;
    private static long lastVerifiedAt = 0L;
    private static boolean lastVerifiedPremium = false;

    private static final ArrayList<Callback> pendingCallbacks =
            new ArrayList<Callback>();

    private StreamixEntitlementManager() {
    }

    public static boolean isPremiumCached(Context context) {
        return context != null
                && StreamixSession.isLoggedIn(context)
                && StreamixSession.isPro(context);
    }

    /**
     * True only after /auth/me has verified Premium in this app process.
     * A stale SharedPreferences value from an older login is not enough.
     */
    public static boolean isPremiumVerified(Context context) {
        synchronized (LOCK) {
            return lastVerifiedAt > 0L
                    && lastVerifiedPremium
                    && isPremiumCached(context);
        }
    }

    public static void refresh(
            Context context,
            boolean forceNetwork,
            Callback callback
    ) {
        if (context == null) {
            deliver(callback, false, false, "Context is unavailable.");
            return;
        }

        final Context appContext = context.getApplicationContext();

        if (!StreamixSession.isLoggedIn(appContext)) {
            deliver(callback, false, true, "Sign in to Streamix first.");
            return;
        }

        synchronized (LOCK) {
            long age = System.currentTimeMillis() - lastVerifiedAt;

            if (
                    !forceNetwork
                            && lastVerifiedAt > 0L
                            && age >= 0L
                            && age <= SOFT_CACHE_MS
            ) {
                deliver(callback, lastVerifiedPremium, true, "");
                return;
            }

            if (callback != null) {
                pendingCallbacks.add(callback);
            }

            if (inFlight) {
                return;
            }

            inFlight = true;
        }

        final StreamixAccountApiClient api =
                new StreamixAccountApiClient(appContext);

        api.me(
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override
                    public void onSuccess(JSONObject result) {
                        boolean premium = isPremiumCached(appContext);

                        synchronized (LOCK) {
                            lastVerifiedAt = System.currentTimeMillis();
                            lastVerifiedPremium = premium;
                        }

                        api.shutdown();
                        finishPending(premium, true, "");
                    }

                    @Override
                    public void onError(String error) {
                        boolean cachedPremium = isPremiumCached(appContext);

                        api.shutdown();

                        finishPending(
                                cachedPremium,
                                false,
                                clean(error)
                        );
                    }
                }
        );
    }

    private static void finishPending(
            final boolean premium,
            final boolean verified,
            final String message
    ) {
        final ArrayList<Callback> callbacks = new ArrayList<Callback>();

        synchronized (LOCK) {
            callbacks.addAll(pendingCallbacks);
            pendingCallbacks.clear();
            inFlight = false;
        }

        MAIN.post(
                new Runnable() {
                    @Override
                    public void run() {
                        for (Callback callback : callbacks) {
                            if (callback != null) {
                                callback.onResult(
                                        premium,
                                        verified,
                                        message
                                );
                            }
                        }
                    }
                }
        );
    }

    private static void deliver(
            final Callback callback,
            final boolean premium,
            final boolean verified,
            final String message
    ) {
        if (callback == null) {
            return;
        }

        MAIN.post(
                new Runnable() {
                    @Override
                    public void run() {
                        callback.onResult(
                                premium,
                                verified,
                                message
                        );
                    }
                }
        );
    }

    private static String clean(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "Unable to verify your Streamix subscription.";
        }
        return value.trim();
    }
}
