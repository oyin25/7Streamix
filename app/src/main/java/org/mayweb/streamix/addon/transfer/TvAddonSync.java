package org.mayweb.streamix.addon.transfer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.addon.AddonStore;
import org.mayweb.streamix.remote.StreamixRemoteClient;
import org.mayweb.streamix.remote.StreamixRemoteDevice;
import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.remote.StreamixRemoteProtocol;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Phone side of "manage add-ons on my TV".
 *
 * Rule: the TV is the only source of truth. Nothing here remembers what was
 * sent before. Every status the UI shows comes from a fresh {@link #fetch}
 * (or from the reply to a change, which carries the TV's list afterwards).
 * If the TV cannot be reached the UI shows exactly that, never a stale
 * "already on TV".
 *
 * All callbacks arrive on the main thread.
 */
public final class TvAddonSync {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private TvAddonSync() {
    }

    // =====================================================================
    // Model
    // =====================================================================

    /** One add-on as the TV reports it. Never includes the provider URL. */
    public static final class TvAddon {
        public final String id;
        public final String name;
        public final String version;
        public final String host;
        public final String urlKey;
        public final boolean enabled;

        TvAddon(JSONObject json) {
            this.id = json.optString("id", "").trim();
            this.name = json.optString("name", "").trim();
            this.version = json.optString("version", "").trim();
            this.host = json.optString("host", "").trim();
            this.urlKey = json.optString("url_key", "").trim();
            this.enabled = json.optBoolean("enabled", true);
        }

        public String displayName() {
            return name.isEmpty() ? "Streaming add-on" : name;
        }
    }

    public enum Match {
        /** The TV does not have it. */
        NOT_ON_TV,
        /** The TV has this exact provider. */
        ON_TV,
        /** The TV has the same provider but a different version or setup. */
        ON_TV_DIFFERENT
    }

    /** What the TV said it has, at one moment. */
    public static final class Snapshot {
        public final ArrayList<TvAddon> addons = new ArrayList<TvAddon>();
        public final String tvName;
        public final long at = System.currentTimeMillis();

        Snapshot(JSONArray list, String tvName) {
            this.tvName = tvName;

            if (list != null) {
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item != null) addons.add(new TvAddon(item));
                }
            }
        }

        public TvAddon byKey(String key) {
            if (key == null || key.isEmpty()) return null;
            for (TvAddon addon : addons) {
                if (key.equals(addon.urlKey)) return addon;
            }
            return null;
        }

        public TvAddon byId(String id) {
            if (id == null || id.isEmpty()) return null;
            for (TvAddon addon : addons) {
                if (id.equalsIgnoreCase(addon.id)) return addon;
            }
            return null;
        }

        /** The TV's copy of a phone add-on (same URL first, then same provider id). */
        public TvAddon findFor(JSONObject phoneEntry) {
            if (phoneEntry == null) return null;

            String url = phoneEntry.optString("manifestUrl", "").trim();
            TvAddon exact = byKey(AddonTransferSession.urlKey(url));
            if (exact != null) return exact;

            return byId(manifestId(phoneEntry));
        }

        public Match match(JSONObject phoneEntry) {
            if (phoneEntry == null) return Match.NOT_ON_TV;

            String url = phoneEntry.optString("manifestUrl", "").trim();
            TvAddon exact = byKey(AddonTransferSession.urlKey(url));

            if (exact != null) {
                String phoneVersion = manifestVersion(phoneEntry);
                boolean versionDiffers = !phoneVersion.isEmpty()
                        && !exact.version.isEmpty()
                        && !phoneVersion.equals(exact.version);

                return versionDiffers ? Match.ON_TV_DIFFERENT : Match.ON_TV;
            }

            return byId(manifestId(phoneEntry)) != null
                    ? Match.ON_TV_DIFFERENT
                    : Match.NOT_ON_TV;
        }

        /** Add-ons the TV has that this phone does not. */
        public ArrayList<TvAddon> onlyOnTv(JSONArray phoneAddons) {
            ArrayList<TvAddon> out = new ArrayList<TvAddon>();

            for (TvAddon addon : addons) {
                boolean onPhone = false;

                if (phoneAddons != null) {
                    for (int i = 0; i < phoneAddons.length() && !onPhone; i++) {
                        JSONObject entry = phoneAddons.optJSONObject(i);
                        if (entry == null) continue;

                        TvAddon found = findFor(entry);
                        onPhone = found != null && found.urlKey.equals(addon.urlKey);
                    }
                }

                if (!onPhone) out.add(addon);
            }

            return out;
        }
    }

    public enum FailureKind {
        /** No TV chosen, or the TV no longer trusts this phone. */
        NOT_PAIRED,
        /** The TV answered but Streamix is not on screen to ask the viewer. */
        TV_NOT_READY,
        /** The TV asked, nobody answered in time. */
        TIMED_OUT,
        /** The TV could not be reached on the network. */
        OFFLINE,
        /** The TV app is too old to know these requests. */
        TV_OUTDATED,
        /** The TV refused or could not do it. See the message. */
        REJECTED
    }

    public static final class Failure {
        public final FailureKind kind;
        public final String message;

        Failure(FailureKind kind, String message) {
            this.kind = kind;
            this.message = message;
        }
    }

    // =====================================================================
    // Link
    // =====================================================================

    /** Can this phone use the paired-TV flow at all (Premium, phone)? */
    public static boolean remoteAvailable(Context context) {
        return StreamixRemoteManager.canUseRemoteTv(context);
    }

    /** The TV this phone is paired with, or null. */
    public static StreamixRemoteDevice pairedTv(Context context) {
        StreamixRemoteDevice tv = StreamixRemoteManager.getSelectedTv(context);
        return tv != null && tv.hasPairing() ? tv : null;
    }

    /** Friendly name for sentences: "BRAVIA 4K", or "your TV". */
    public static String tvName(Context context) {
        StreamixRemoteDevice tv = pairedTv(context);
        if (tv == null) return "your TV";

        String name = tv.displayName == null ? "" : tv.displayName.trim();
        String prefix = "Streamix TV \u2022 ";

        if (name.startsWith(prefix) && name.length() > prefix.length()) {
            name = name.substring(prefix.length()).trim();
        }

        return name.isEmpty() ? "your TV" : name;
    }

    // =====================================================================
    // Calls
    // =====================================================================

    public interface FetchCallback {
        void onSuccess(Snapshot snapshot);

        void onFailure(Failure failure);
    }

    /** Asks the TV what it has installed right now. */
    public static void fetch(final Context context, final FetchCallback callback) {
        final StreamixRemoteDevice tv = pairedTv(context);
        if (tv == null) {
            failLater(callback, notPaired());
            return;
        }

        final String name = tvName(context);

        StreamixRemoteClient.getTvAddons(context, tv, new StreamixRemoteClient.Callback() {
            @Override
            public void onSuccess(JSONObject response) {
                if (callback != null) {
                    callback.onSuccess(new Snapshot(response.optJSONArray("addons"), name));
                }
            }

            @Override
            public void onError(String message) {
                if (callback != null) callback.onFailure(classify(message));
            }
        });
    }

    public interface SendCallback {
        /** The viewer accepted. Counts are what the TV actually saved. */
        void onApplied(int added, int updated, int failed, Snapshot after);

        /** The TV already had exactly this. Nothing to do. */
        void onUnchanged(Snapshot after);

        /** The viewer chose "Not now" on the TV. */
        void onDeclined(Snapshot after);

        void onFailure(Failure failure);
    }

    /**
     * Sends add-ons to the TV. The TV verifies them and asks its viewer.
     *
     * @param manifestUrls the phone's add-ons to send, or null for all
     */
    public static void send(
            final Context context,
            List<String> manifestUrls,
            final SendCallback callback) {

        final StreamixRemoteDevice tv = pairedTv(context);
        if (tv == null) {
            failLater(callback, notPaired());
            return;
        }

        JSONArray payload = buildPayload(context, manifestUrls);
        if (payload.length() == 0) {
            failLater(callback, new Failure(
                    FailureKind.REJECTED,
                    "There are no add-ons on this phone to send."));
            return;
        }

        final String name = tvName(context);

        StreamixRemoteClient.sendTvAddons(context, tv, payload, new StreamixRemoteClient.Callback() {
            @Override
            public void onSuccess(JSONObject response) {
                if (callback == null) return;

                Snapshot after = new Snapshot(response.optJSONArray("addons"), name);

                if (response.optBoolean("declined", false)) {
                    callback.onDeclined(after);
                } else if (response.optBoolean("unchanged", false)) {
                    callback.onUnchanged(after);
                } else if (response.optBoolean("applied", false)) {
                    callback.onApplied(
                            response.optInt("added", 0),
                            response.optInt("updated", 0),
                            response.optInt("failed", 0),
                            after);
                } else {
                    callback.onFailure(new Failure(
                            FailureKind.REJECTED,
                            "The TV could not save this add-on."));
                }
            }

            @Override
            public void onError(String message) {
                if (callback != null) callback.onFailure(classify(message));
            }
        });
    }

    public interface ChangeCallback {
        /** The change went through. The snapshot is the TV's list afterwards. */
        void onDone(Snapshot after);

        void onFailure(Failure failure);
    }

    public static void remove(
            final Context context,
            TvAddon addon,
            final ChangeCallback callback) {

        final StreamixRemoteDevice tv = pairedTv(context);
        if (tv == null || addon == null) {
            failLater(callback, notPaired());
            return;
        }

        final String name = tvName(context);

        StreamixRemoteClient.removeTvAddon(context, tv, addon.urlKey, new StreamixRemoteClient.Callback() {
            @Override
            public void onSuccess(JSONObject response) {
                if (callback != null) {
                    callback.onDone(new Snapshot(response.optJSONArray("addons"), name));
                }
            }

            @Override
            public void onError(String message) {
                if (callback != null) callback.onFailure(classify(message));
            }
        });
    }

    public static void setEnabled(
            final Context context,
            TvAddon addon,
            boolean enabled,
            final ChangeCallback callback) {

        final StreamixRemoteDevice tv = pairedTv(context);
        if (tv == null || addon == null) {
            failLater(callback, notPaired());
            return;
        }

        final String name = tvName(context);

        StreamixRemoteClient.setTvAddonEnabled(context, tv, addon.urlKey, enabled, new StreamixRemoteClient.Callback() {
            @Override
            public void onSuccess(JSONObject response) {
                if (callback != null) {
                    callback.onDone(new Snapshot(response.optJSONArray("addons"), name));
                }
            }

            @Override
            public void onError(String message) {
                if (callback != null) callback.onFailure(classify(message));
            }
        });
    }

    // =====================================================================
    // Helpers
    // =====================================================================

    /** The phone's add-ons as transfer entries. null = every add-on. */
    private static JSONArray buildPayload(Context context, List<String> manifestUrls) {
        ArrayList<String> wantedKeys = null;
        if (manifestUrls != null) {
            wantedKeys = new ArrayList<String>();
            for (String url : manifestUrls) {
                wantedKeys.add(AddonTransferSession.urlKey(url));
            }
        }

        JSONArray out = new JSONArray();
        JSONArray all = AddonStore.getAll(context);

        for (int i = 0; i < all.length(); i++) {
            JSONObject entry = all.optJSONObject(i);
            if (entry == null || entry.optJSONObject("manifest") == null) continue;

            String url = entry.optString("manifestUrl", "").trim();
            if (url.isEmpty()) continue;

            if (wantedKeys != null && !wantedKeys.contains(AddonTransferSession.urlKey(url))) {
                continue;
            }

            try {
                JSONObject item = new JSONObject();
                item.put("manifest_url", url);
                item.put("enabled", entry.optBoolean("enabled", true));
                out.put(item);
            } catch (Exception ignored) {
            }
        }

        return out;
    }

    private static String manifestId(JSONObject entry) {
        JSONObject manifest = entry.optJSONObject("manifest");
        return manifest == null ? "" : manifest.optString("id", "").trim();
    }

    private static String manifestVersion(JSONObject entry) {
        JSONObject manifest = entry.optJSONObject("manifest");
        return manifest == null ? "" : manifest.optString("version", "").trim();
    }

    private static Failure notPaired() {
        return new Failure(
                FailureKind.NOT_PAIRED,
                "Pair your TV first in Remote TV.");
    }

    /** Turns a transport or TV message into something the UI can act on. */
    static Failure classify(String rawMessage) {
        String message = rawMessage == null ? "" : rawMessage.trim();
        String lower = message.toLowerCase(Locale.US);

        if (lower.contains("not paired")) {
            return new Failure(
                    FailureKind.NOT_PAIRED,
                    "Your TV no longer recognises this phone. Pair it again in Remote TV.");
        }

        if (message.startsWith(StreamixRemoteProtocol.MSG_TV_NOT_READY)
                || lower.startsWith("open streamix on the tv")) {
            return new Failure(
                    FailureKind.TV_NOT_READY,
                    "Open Streamix on your TV, then try again.");
        }

        if (lower.contains("confirmation timed out")) {
            return new Failure(
                    FailureKind.TIMED_OUT,
                    "Nobody answered on the TV in time.");
        }

        if (lower.contains("unsupported remote tv request")) {
            return new Failure(
                    FailureKind.TV_OUTDATED,
                    "Update Streamix on your TV to manage add-ons from your phone.");
        }

        if (lower.contains("premium")) {
            return new Failure(FailureKind.REJECTED, message);
        }

        boolean transport = lower.isEmpty()
                || lower.contains("connect")
                || lower.contains("timed out")
                || lower.contains("unreachable")
                || lower.contains("network")
                || lower.contains("reach the tv")
                || lower.contains("empty response")
                || lower.contains("refused")
                || lower.contains("route")
                || lower.contains("socket")
                || lower.contains("address is unavailable")
                || lower.contains("failed to");

        if (transport) {
            return new Failure(
                    FailureKind.OFFLINE,
                    "Your TV isn't reachable. Make sure it is on, on the same Wi\u2011Fi, and Streamix is open.");
        }

        return new Failure(FailureKind.REJECTED, message);
    }

    private static void failLater(final FetchCallback callback, final Failure failure) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) callback.onFailure(failure);
            }
        });
    }

    private static void failLater(final SendCallback callback, final Failure failure) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) callback.onFailure(failure);
            }
        });
    }

    private static void failLater(final ChangeCallback callback, final Failure failure) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (callback != null) callback.onFailure(failure);
            }
        });
    }
}
