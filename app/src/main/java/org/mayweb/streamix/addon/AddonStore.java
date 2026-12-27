package org.mayweb.streamix.addon;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

public final class AddonStore {

    private static final String PREFS =
            "streamix_addons";

    private static final String KEY_ADDONS =
            "installed_addons";

    private AddonStore() {
    }


    // ================================================================
    // CHANGE NOTIFICATION
    // ================================================================

    /**
     * Fired (on the main thread) after any write to the add-on list, from
     * any source: the user, an update, or a transfer from another device.
     * Screens use it to stay accurate instead of remembering old state.
     */
    public interface ChangeListener {
        void onAddonsChanged();
    }

    private static final java.util.concurrent.CopyOnWriteArrayList<ChangeListener>
            LISTENERS =
            new java.util.concurrent.CopyOnWriteArrayList<ChangeListener>();

    private static final Handler MAIN =
            new Handler(Looper.getMainLooper());

    public static void addChangeListener(ChangeListener listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void removeChangeListener(ChangeListener listener) {
        if (listener != null) {
            LISTENERS.remove(listener);
        }
    }

    private static void notifyChanged() {
        if (LISTENERS.isEmpty()) {
            return;
        }

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                for (ChangeListener listener : LISTENERS) {
                    try {
                        listener.onAddonsChanged();
                    } catch (Exception ignored) {
                    }
                }
            }
        });
    }


    // ================================================================
    // READ
    // ================================================================

    public static synchronized JSONArray getAll(
            Context context) {

        if (context == null) {
            return new JSONArray();
        }

        try {

            Context appContext =
                    context.getApplicationContext();

            SharedPreferences prefs =
                    appContext.getSharedPreferences(
                            PREFS,
                            Context.MODE_PRIVATE
                    );

            String raw =
                    prefs.getString(
                            KEY_ADDONS,
                            "[]"
                    );

            if (raw == null
                    ||
                raw.trim().isEmpty()) {

                return new JSONArray();
            }

            return new JSONArray(
                    raw
            );

        } catch (Exception ignored) {

            return new JSONArray();
        }
    }


    public static synchronized int count(
            Context context) {

        return getAll(
                context
        ).length();
    }


    public static synchronized JSONObject findByManifestUrl(
            Context context,
            String manifestUrl) {

        if (manifestUrl == null) {
            return null;
        }

        String wanted =
                manifestUrl.trim();

        if (wanted.isEmpty()) {
            return null;
        }

        JSONArray addons =
                getAll(
                        context
                );

        for (
                int i = 0;
                i < addons.length();
                i++
        ) {

            JSONObject item =
                    addons.optJSONObject(
                            i
                    );

            if (item == null) {
                continue;
            }

            String existingUrl =
                    item.optString(
                            "manifestUrl",
                            ""
                    ).trim();

            if (wanted.equalsIgnoreCase(
                    existingUrl
            )) {

                return item;
            }
        }

        return null;
    }


    public static synchronized JSONObject findByAddonId(
            Context context,
            String addonId) {

        if (addonId == null) {
            return null;
        }

        String wanted =
                addonId.trim();

        if (wanted.isEmpty()) {
            return null;
        }

        JSONArray addons =
                getAll(
                        context
                );

        for (
                int i = 0;
                i < addons.length();
                i++
        ) {

            JSONObject item =
                    addons.optJSONObject(
                            i
                    );

            if (item == null) {
                continue;
            }

            JSONObject manifest =
                    item.optJSONObject(
                            "manifest"
                    );

            if (manifest == null) {
                continue;
            }

            String existingId =
                    manifest.optString(
                            "id",
                            ""
                    ).trim();

            if (wanted.equalsIgnoreCase(
                    existingId
            )) {

                return item;
            }
        }

        return null;
    }


    // ================================================================
    // SAVE / UPDATE
    // ================================================================

    public static synchronized boolean save(
            Context context,
            String manifestUrl,
            JSONObject manifest) {

        if (context == null
                ||
            manifestUrl == null
                ||
            manifest == null) {

            return false;
        }

        String normalizedUrl =
                manifestUrl.trim();

        if (normalizedUrl.isEmpty()) {
            return false;
        }

        String newId =
                manifest.optString(
                        "id",
                        ""
                ).trim();

        if (newId.isEmpty()) {
            return false;
        }

        try {

            JSONArray old =
                    getAll(
                            context
                    );

            JSONArray result =
                    new JSONArray();

            boolean previousEnabled =
                    true;

            /*
             * Reinstalling the same provider replaces the old
             * configuration while preserving its enabled state.
             *
             * This is important for configured providers such as
             * Torrentio where a new install URL may contain a new
             * quality/provider configuration.
             */
            for (
                    int i = 0;
                    i < old.length();
                    i++
            ) {

                JSONObject item =
                        old.optJSONObject(
                                i
                        );

                if (item == null) {
                    continue;
                }

                String existingUrl =
                        item.optString(
                                "manifestUrl",
                                ""
                        ).trim();

                JSONObject existingManifest =
                        item.optJSONObject(
                                "manifest"
                        );

                String existingId =
                        "";

                if (existingManifest != null) {

                    existingId =
                            existingManifest
                                    .optString(
                                            "id",
                                            ""
                                    )
                                    .trim();
                }

                boolean sameUrl =
                        normalizedUrl.equalsIgnoreCase(
                                existingUrl
                        );

                boolean sameId =
                        !newId.isEmpty()
                                &&
                        newId.equalsIgnoreCase(
                                existingId
                        );

                if (sameUrl
                        ||
                    sameId) {

                    previousEnabled =
                            item.optBoolean(
                                    "enabled",
                                    true
                            );

                    continue;
                }

                result.put(
                        item
                );
            }


            JSONObject addon =
                    new JSONObject();

            addon.put(
                    "manifestUrl",
                    normalizedUrl
            );

            addon.put(
                    "manifest",
                    manifest
            );

            addon.put(
                    "enabled",
                    previousEnabled
            );

            addon.put(
                    "installedAt",
                    System.currentTimeMillis()
            );

            result.put(
                    addon
            );


            return write(
                    context,
                    result
            );

        } catch (Exception ignored) {

            return false;
        }
    }


    // ================================================================
    // ENABLE / DISABLE
    // ================================================================

    public static synchronized boolean setEnabled(
            Context context,
            String manifestUrl,
            boolean enabled) {

        if (context == null
                ||
            manifestUrl == null) {

            return false;
        }

        String wanted =
                manifestUrl.trim();

        if (wanted.isEmpty()) {
            return false;
        }

        try {

            JSONArray old =
                    getAll(
                            context
                    );

            JSONArray result =
                    new JSONArray();

            boolean changed =
                    false;

            for (
                    int i = 0;
                    i < old.length();
                    i++
            ) {

                JSONObject item =
                        old.optJSONObject(
                                i
                        );

                if (item == null) {
                    continue;
                }

                String existingUrl =
                        item.optString(
                                "manifestUrl",
                                ""
                        ).trim();

                if (wanted.equalsIgnoreCase(
                        existingUrl
                )) {

                    item.put(
                            "enabled",
                            enabled
                    );

                    changed =
                            true;
                }

                result.put(
                        item
                );
            }

            if (!changed) {
                return false;
            }

            return write(
                    context,
                    result
            );

        } catch (Exception ignored) {

            return false;
        }
    }


    public static synchronized boolean isEnabled(
            Context context,
            String manifestUrl) {

        JSONObject item =
                findByManifestUrl(
                        context,
                        manifestUrl
                );

        if (item == null) {
            return false;
        }

        return item.optBoolean(
                "enabled",
                true
        );
    }


    // ================================================================
    // REMOVE
    // ================================================================

    public static synchronized boolean remove(
            Context context,
            String manifestUrl) {

        if (context == null
                ||
            manifestUrl == null) {

            return false;
        }

        String wanted =
                manifestUrl.trim();

        if (wanted.isEmpty()) {
            return false;
        }

        try {

            JSONArray old =
                    getAll(
                            context
                    );

            JSONArray result =
                    new JSONArray();

            boolean removed =
                    false;

            for (
                    int i = 0;
                    i < old.length();
                    i++
            ) {

                JSONObject item =
                        old.optJSONObject(
                                i
                        );

                if (item == null) {
                    continue;
                }

                String existingUrl =
                        item.optString(
                                "manifestUrl",
                                ""
                        ).trim();

                if (wanted.equalsIgnoreCase(
                        existingUrl
                )) {

                    removed =
                            true;

                    continue;
                }

                result.put(
                        item
                );
            }

            if (!removed) {
                return false;
            }

            return write(
                    context,
                    result
            );

        } catch (Exception ignored) {

            return false;
        }
    }


    public static synchronized boolean clear(
            Context context) {

        if (context == null) {
            return false;
        }

        try {

            Context appContext =
                    context.getApplicationContext();

            return appContext
                    .getSharedPreferences(
                            PREFS,
                            Context.MODE_PRIVATE
                    )
                    .edit()
                    .remove(
                            KEY_ADDONS
                    )
                    .commit();

        } catch (Exception ignored) {

            return false;
        }
    }


    // ================================================================
    // INTERNAL WRITE
    // ================================================================

    private static boolean write(
            Context context,
            JSONArray addons) {

        if (context == null
                ||
            addons == null) {

            return false;
        }

        try {

            Context appContext =
                    context.getApplicationContext();

            boolean saved = appContext
                    .getSharedPreferences(
                            PREFS,
                            Context.MODE_PRIVATE
                    )
                    .edit()
                    .putString(
                            KEY_ADDONS,
                            addons.toString()
                    )
                    .commit();

            if (saved) {
                notifyChanged();
            }

            return saved;

        } catch (Exception ignored) {

            return false;
        }
    }
}
