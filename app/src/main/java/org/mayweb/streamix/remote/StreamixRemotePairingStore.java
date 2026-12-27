package org.mayweb.streamix.remote;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONObject;

import java.util.UUID;

public final class StreamixRemotePairingStore {

    private static final String PREFS = "streamix_remote_tv_v1";
    private static final String K_LOCAL_DEVICE_ID = "local_device_id";
    private static final String K_SELECTED_TV = "selected_tv";
    private static final String K_PLAY_ON_TV = "play_on_tv_enabled";
    private static final String CONTROLLER_PREFIX = "controller_";

    private StreamixRemotePairingStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getLocalDeviceId(Context context) {
        SharedPreferences p = prefs(context);
        String value = p.getString(K_LOCAL_DEVICE_ID, "");
        if (value == null || value.trim().isEmpty()) {
            value = UUID.randomUUID().toString();
            p.edit().putString(K_LOCAL_DEVICE_ID, value).apply();
        }
        return value;
    }

    public static String getLocalDeviceName() {
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        String combined = (manufacturer + " " + model).trim();
        if (combined.isEmpty()) {
            return "Streamix Mobile";
        }
        return "Streamix • " + combined;
    }

    public static String getTvDisplayName() {
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        if (model.isEmpty()) {
            return "Streamix TV";
        }
        return "Streamix TV • " + model;
    }

    public static void saveSelectedTv(Context context, StreamixRemoteDevice device) {
        if (device == null) {
            clearSelectedTv(context);
            return;
        }
        prefs(context).edit().putString(K_SELECTED_TV, device.toJson().toString()).apply();
    }

    public static StreamixRemoteDevice getSelectedTv(Context context) {
        String raw = prefs(context).getString(K_SELECTED_TV, "");
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return StreamixRemoteDevice.fromJson(new JSONObject(raw));
        } catch (Exception ignored) {
            return null;
        }
    }

    public static void clearSelectedTv(Context context) {
        prefs(context).edit()
                .remove(K_SELECTED_TV)
                .putBoolean(K_PLAY_ON_TV, false)
                .apply();
    }

    public static boolean isPlayOnTvEnabled(Context context) {
        StreamixRemoteDevice selected = getSelectedTv(context);
        return selected != null
                && selected.hasPairing()
                && prefs(context).getBoolean(K_PLAY_ON_TV, false);
    }

    public static void setPlayOnTvEnabled(Context context, boolean enabled) {
        if (enabled) {
            StreamixRemoteDevice selected = getSelectedTv(context);
            if (selected == null || !selected.hasPairing()) {
                enabled = false;
            }
        }
        prefs(context).edit().putBoolean(K_PLAY_ON_TV, enabled).apply();
    }

    public static void trustController(Context context, String controllerId, String token) {
        String id = safe(controllerId);
        String value = safe(token);
        if (id.isEmpty() || value.isEmpty()) {
            return;
        }
        prefs(context).edit().putString(CONTROLLER_PREFIX + id, value).apply();
    }

    public static boolean isControllerTrusted(Context context, String controllerId, String token) {
        String id = safe(controllerId);
        String value = safe(token);
        if (id.isEmpty() || value.isEmpty()) {
            return false;
        }
        String stored = prefs(context).getString(CONTROLLER_PREFIX + id, "");
        return value.equals(stored);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
