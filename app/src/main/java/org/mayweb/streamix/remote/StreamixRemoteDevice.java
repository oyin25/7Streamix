package org.mayweb.streamix.remote;

import org.json.JSONObject;

public final class StreamixRemoteDevice {

    public String serviceName = "";
    public String deviceId = "";
    public String displayName = "Streamix TV";
    public String host = "";
    public int port = 0;
    public String token = "";
    public boolean paired = false;

    public StreamixRemoteDevice() {
    }

    public StreamixRemoteDevice copy() {
        StreamixRemoteDevice copy = new StreamixRemoteDevice();
        copy.serviceName = safe(serviceName);
        copy.deviceId = safe(deviceId);
        copy.displayName = safe(displayName);
        copy.host = safe(host);
        copy.port = port;
        copy.token = safe(token);
        copy.paired = paired;
        return copy;
    }

    public JSONObject toJson() {
        JSONObject out = new JSONObject();
        try {
            out.put("service_name", safe(serviceName));
            out.put("device_id", safe(deviceId));
            out.put("display_name", safe(displayName));
            out.put("host", safe(host));
            out.put("port", port);
            out.put("token", safe(token));
            out.put("paired", paired);
        } catch (Exception ignored) {
        }
        return out;
    }

    public static StreamixRemoteDevice fromJson(JSONObject object) {
        StreamixRemoteDevice device = new StreamixRemoteDevice();
        if (object == null) {
            return device;
        }
        device.serviceName = object.optString("service_name", "");
        device.deviceId = object.optString("device_id", "");
        device.displayName = object.optString("display_name", "Streamix TV");
        device.host = object.optString("host", "");
        device.port = object.optInt("port", 0);
        device.token = object.optString("token", "");
        device.paired = object.optBoolean("paired", !device.token.isEmpty());
        return device;
    }

    public boolean hasEndpoint() {
        return !safe(host).isEmpty() && port > 0;
    }

    public boolean hasPairing() {
        return paired && !safe(deviceId).isEmpty() && !safe(token).isEmpty();
    }

    public String key() {
        if (!safe(deviceId).isEmpty()) {
            return deviceId;
        }
        if (!safe(serviceName).isEmpty()) {
            return serviceName;
        }
        return safe(host) + ":" + port;
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
