package org.mayweb.streamix.remote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

/**
 * Finds a paired TV again after its network address changed.
 *
 * The TV opens its control socket on a random port every time Streamix TV
 * starts and announces it over NSD. The phone stores the host and port from
 * the last time it saw the TV, so after the TV app restarts that saved
 * address is stale and connecting fails. The Remote TV screen repaired this
 * by running discovery when it opened; this class does the same thing on
 * demand, for any action that needs the TV (Play on TV, commands, local
 * download playback).
 *
 * Must be started on the main thread. The callback arrives on the main thread.
 */
final class StreamixRemoteEndpointResolver {

    interface Callback {
        void onResolved(StreamixRemoteDevice refreshed);

        void onFailed();
    }

    private static final long TIMEOUT_MS = 6000L;

    private final Context context;
    private final StreamixRemoteDevice stale;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());

    private StreamixRemoteDiscovery discovery;
    private boolean finished;

    private final Runnable timeout = new Runnable() {
        @Override
        public void run() {
            finish(null);
        }
    };

    private StreamixRemoteEndpointResolver(
            Context context,
            StreamixRemoteDevice stale,
            Callback callback) {

        this.context = context.getApplicationContext();
        this.stale = stale;
        this.callback = callback;
    }

    static void resolve(Context context, StreamixRemoteDevice stale, Callback callback) {
        if (context == null || stale == null) {
            if (callback != null) callback.onFailed();
            return;
        }
        new StreamixRemoteEndpointResolver(context, stale, callback).start();
    }

    private void start() {
        main.postDelayed(timeout, TIMEOUT_MS);

        discovery = new StreamixRemoteDiscovery(
                context,
                new StreamixRemoteDiscovery.Listener() {
                    @Override
                    public void onDeviceFound(StreamixRemoteDevice found) {
                        verify(found);
                    }

                    @Override
                    public void onDeviceLost(String serviceName) {
                    }

                    @Override
                    public void onDiscoveryError(String message) {
                        finish(null);
                    }
                }
        );
        discovery.start();
    }

    /** Pings the announced address and accepts it only if it is the same TV. */
    private void verify(final StreamixRemoteDevice found) {
        if (finished || found == null || !found.hasEndpoint()) return;

        final StreamixRemoteDevice candidate = found.copy();
        candidate.deviceId = stale.deviceId;
        candidate.token = stale.token;
        candidate.paired = stale.paired;

        StreamixRemoteClient.ping(
                context,
                candidate,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject response) {
                        if (finished) return;

                        String foundId = response.optString("device_id", "");
                        boolean sameTv = !safe(stale.deviceId).isEmpty()
                                ? safe(stale.deviceId).equals(foundId)
                                : safe(stale.serviceName).equals(safe(found.serviceName));

                        if (!sameTv) return;

                        StreamixRemoteDevice refreshed = stale.copy();
                        refreshed.host = found.host;
                        refreshed.port = found.port;
                        if (!safe(foundId).isEmpty()) refreshed.deviceId = foundId;
                        refreshed.paired = response.optBoolean("paired", stale.paired);

                        finish(refreshed);
                    }

                    @Override
                    public void onError(String message) {
                        // A stale NSD answer for another address. Keep listening.
                    }
                }
        );
    }

    private void finish(StreamixRemoteDevice refreshed) {
        if (finished) return;
        finished = true;

        main.removeCallbacks(timeout);

        if (discovery != null) {
            discovery.stop();
            discovery = null;
        }

        if (refreshed != null) {
            // Remember the new address, but only for the TV the user selected.
            StreamixRemoteDevice selected = StreamixRemotePairingStore.getSelectedTv(context);
            if (selected != null
                    && !safe(selected.deviceId).isEmpty()
                    && selected.deviceId.equals(refreshed.deviceId)) {
                StreamixRemotePairingStore.saveSelectedTv(context, refreshed);
            }
        }

        if (callback == null) return;
        if (refreshed != null) callback.onResolved(refreshed);
        else callback.onFailed();
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
