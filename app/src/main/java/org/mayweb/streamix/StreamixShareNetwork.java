package org.mayweb.streamix;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.DhcpInfo;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.RouteInfo;
import android.net.wifi.SoftApConfiguration;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;

/**
 * Network provisioning for Streamix Share.
 *
 * What Android allows a normal app to do (and what it does not):
 *  - Turning the regular tethering hotspot on/off is system-only since Android 8.
 *  - startLocalOnlyHotspot() (API 26+) creates a private, internet-less hotspot with a
 *    random SSID/passphrase. This is what the sender uses.
 *  - The receiver joins it with WifiNetworkSpecifier (API 29+). Android always shows
 *    its own "Connect" prompt; an app cannot suppress it. API 26-28 joins silently.
 *  - The joined network is NOT the default network, so mobile data keeps working for the
 *    Streamix backend while the file sockets are bound to the hotspot Network.
 *
 * Needs: ACCESS_FINE_LOCATION (API 26-32) or NEARBY_WIFI_DEVICES (API 33+), plus
 * CHANGE_WIFI_STATE, ACCESS_WIFI_STATE, ACCESS_NETWORK_STATE, CHANGE_NETWORK_STATE.
 */
public final class StreamixShareNetwork {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String NEARBY_WIFI_DEVICES = "android.permission.NEARBY_WIFI_DEVICES";

    private StreamixShareNetwork() {}

    // ------------------------------------------------------------------ permissions

    public static boolean isHotspotSupported(Context context) {
        return Build.VERSION.SDK_INT >= 26
                && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI);
    }

    /** Runtime permissions still missing for creating / joining a hotspot. */
    public static String[] missingPermissions(Context context) {
        String needed = Build.VERSION.SDK_INT >= 33 ? NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION;
        if (context.checkSelfPermission(needed) == PackageManager.PERMISSION_GRANTED) return new String[0];
        return new String[]{needed};
    }

    /** Android 8-12 refuse to start a hotspot (and to scan for the SSID) while the Location toggle is off. */
    public static boolean locationToggleOk(Context context) {
        if (Build.VERSION.SDK_INT >= 33) return true;
        try {
            LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return true;
            if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
            return Settings.Secure.getInt(context.getContentResolver(), Settings.Secure.LOCATION_MODE, 0) != 0;
        } catch (Throwable ignored) {
            return true;
        }
    }

    // ------------------------------------------------------------------ sender: local-only hotspot

    public interface HotspotListener {
        void onStarted(String ssid, String passphrase, String security, String hostIp);
        void onFailed(String message);
    }

    public static final class Hotspot {
        private volatile WifiManager.LocalOnlyHotspotReservation reservation;
        private volatile boolean closed;

        /** Turns the hotspot off. Call when the share ends, fails, or is cancelled. */
        public void close() {
            closed = true;
            WifiManager.LocalOnlyHotspotReservation r = reservation;
            reservation = null;
            try { if (r != null) r.close(); } catch (Throwable ignored) {}
        }
    }

    public static Hotspot startHotspot(final Context context, final HotspotListener listener) {
        final Hotspot handle = new Hotspot();
        final Context app = context.getApplicationContext();

        if (!isHotspotSupported(app)) {
            fail(listener, "This device cannot create a hotspot from an app (Android 8.0+ with Wi-Fi is required).");
            return handle;
        }
        if (missingPermissions(app).length > 0) {
            fail(listener, "Allow \"Nearby devices\" (or Location on older Android) so Streamix can create the hotspot.");
            return handle;
        }

        try {
            WifiManager wifi = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            wifi.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback() {
                @Override
                public void onStarted(WifiManager.LocalOnlyHotspotReservation reservation) {
                    handle.reservation = reservation;
                    if (handle.closed) {
                        try { reservation.close(); } catch (Throwable ignored) {}
                        return;
                    }
                    String ssid = "";
                    String pass = "";
                    String sec = "wpa2";
                    try {
                        if (Build.VERSION.SDK_INT >= 30) {
                            SoftApConfiguration c = reservation.getSoftApConfiguration();
                            ssid = c.getSsid() == null ? "" : c.getSsid();
                            pass = c.getPassphrase() == null ? "" : c.getPassphrase();
                            int type = c.getSecurityType();
                            if (type == SoftApConfiguration.SECURITY_TYPE_WPA3_SAE) sec = "wpa3";
                            else if (type == SoftApConfiguration.SECURITY_TYPE_OPEN) sec = "open";
                        } else {
                            WifiConfiguration c = reservation.getWifiConfiguration();
                            ssid = unquote(c == null ? "" : c.SSID);
                            pass = unquote(c == null ? "" : c.preSharedKey);
                        }
                    } catch (Throwable ignored) {}

                    if (ssid.isEmpty()) {
                        handle.close();
                        fail(listener, "Android started the hotspot but did not return its name.");
                        return;
                    }
                    final String finalSsid = ssid;
                    final String finalPass = pass;
                    final String finalSec = sec;
                    // The AP interface shows up a moment after the callback.
                    new Thread(new Runnable() {
                        @Override public void run() {
                            String ip = "";
                            for (int i = 0; i < 25 && ip.isEmpty() && !handle.closed; i++) {
                                ip = findHotspotIpv4();
                                if (ip.isEmpty()) {
                                    try { Thread.sleep(200L); } catch (InterruptedException e) { return; }
                                }
                            }
                            if (ip.isEmpty()) ip = "192.168.43.1";
                            final String hostIp = ip;
                            if (handle.closed) return;
                            MAIN.post(new Runnable() {
                                @Override public void run() {
                                    if (!handle.closed && listener != null) {
                                        listener.onStarted(finalSsid, finalPass, finalSec, hostIp);
                                    }
                                }
                            });
                        }
                    }, "StreamixShareHotspotIp").start();
                }

                @Override
                public void onStopped() {
                    if (!handle.closed) {
                        handle.closed = true;
                        fail(listener, "The hotspot was stopped by Android. Start the share again.");
                    }
                }

                @Override
                public void onFailed(int reason) {
                    handle.closed = true;
                    fail(listener, describeHotspotFailure(reason));
                }
            }, MAIN);
        } catch (SecurityException e) {
            fail(listener, "Streamix is not allowed to create a hotspot. Grant the permission and turn Location on.");
        } catch (Throwable e) {
            fail(listener, "Could not start the hotspot: " + (e.getMessage() == null ? "unknown error" : e.getMessage()));
        }
        return handle;
    }

    private static String describeHotspotFailure(int reason) {
        switch (reason) {
            case WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE:
                return "Android cannot start Streamix's hotspot while your normal hotspot or Wi-Fi Direct is on. Turn it off, or put both devices on the same Wi-Fi.";
            case WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED:
                return "Hotspots are disabled on this device by policy.";
            case WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL:
                return "No Wi-Fi channel is free for a hotspot right now. Try again in a moment.";
            default:
                return "Android could not start the hotspot. Make sure Location is turned on, then try again.";
        }
    }

    private static void fail(final HotspotListener listener, final String message) {
        MAIN.post(new Runnable() {
            @Override public void run() { if (listener != null) listener.onFailed(message); }
        });
    }

    /** The sender's own address on the hotspot it just created (hotspot gateways are normally x.x.x.1). */
    static String findHotspotIpv4() {
        try {
            Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            if (all == null) return "";
            String apNamed = "";
            for (NetworkInterface ni : Collections.list(all)) {
                try { if (!ni.isUp() || ni.isLoopback()) continue; } catch (Exception ignored) { continue; }
                String name = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.US);
                if (StreamixShareLan.isCellularName(name) || !StreamixShareLan.isWifiLikeName(name)) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String ip = a.getHostAddress();
                    if (ip.endsWith(".1")) return ip;
                    if (apNamed.isEmpty() && (name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap"))) apNamed = ip;
                }
            }
            return apNamed;
        } catch (Throwable ignored) {
            return "";
        }
    }

    // ------------------------------------------------------------------ receiver: join the hotspot

    public interface JoinListener {
        /** network: bind file sockets to it. gatewayIp: the sender's address. */
        void onJoined(Network network, String gatewayIp);
        void onFailed(String message);
    }

    public static final class Join {
        private ConnectivityManager cm;
        private ConnectivityManager.NetworkCallback callback;
        private volatile boolean closed;
        private volatile boolean delivered;

        /** Leaves the hotspot; Android then reconnects the previous Wi-Fi by itself. */
        public void close() {
            closed = true;
            try { if (cm != null && callback != null) cm.unregisterNetworkCallback(callback); } catch (Throwable ignored) {}
            callback = null;
        }
    }

    public static Join joinHotspot(final Context context, final String ssid, final String passphrase,
                                   final String security, final JoinListener listener, final long timeoutMs) {
        final Join join = new Join();
        final Context app = context.getApplicationContext();
        join.cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);

        if (ssid == null || ssid.isEmpty()) {
            failJoin(listener, "The QR code has no hotspot details.");
            return join;
        }

        // The user may already have joined the hotspot by hand (manual fallback): just use it.
        if (deliverIfAlreadyConnected(app, ssid, join, listener)) return join;

        if (Build.VERSION.SDK_INT >= 29) {
            try {
                WifiNetworkSpecifier.Builder spec = new WifiNetworkSpecifier.Builder().setSsid(ssid);
                if ("wpa3".equals(security)) spec.setWpa3Passphrase(passphrase);
                else if (!"open".equals(security) && passphrase != null && !passphrase.isEmpty()) spec.setWpa2Passphrase(passphrase);

                NetworkRequest request = new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(spec.build())
                        .build();

                join.callback = new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(Network network) {
                        tryDeliver(join, network, join.cm.getLinkProperties(network), listener, false);
                        // If DHCP info is slow, fall back to a derived gateway after 5 s.
                        final Network n = network;
                        MAIN.postDelayed(new Runnable() {
                            @Override public void run() {
                                if (!join.closed && !join.delivered) {
                                    tryDeliver(join, n, join.cm.getLinkProperties(n), listener, true);
                                }
                            }
                        }, 5000L);
                    }
                    @Override public void onLinkPropertiesChanged(Network network, LinkProperties lp) {
                        tryDeliver(join, network, lp, listener, false);
                    }
                    @Override public void onUnavailable() {
                        if (join.closed || join.delivered) return;
                        join.close();
                        failJoin(listener, "Could not join the sender's hotspot. Tap Connect when Android asks, and keep the devices close.");
                    }
                    @Override public void onLost(Network network) {
                        // Before delivery: nothing to report. After delivery the transfer's own error handling takes over.
                    }
                };
                join.cm.requestNetwork(request, join.callback, MAIN, (int) timeoutMs);
            } catch (Throwable e) {
                join.close();
                failJoin(listener, "Could not join the hotspot: " + (e.getMessage() == null ? "unknown error" : e.getMessage()));
            }
            return join;
        }

        joinLegacy(app, join, ssid, passphrase, security, listener, timeoutMs);
        return join;
    }

    public static boolean isWifiEnabled(Context context) {
        try {
            WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            return wm == null || wm.isWifiEnabled();
        } catch (Throwable ignored) {
            return true;
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean deliverIfAlreadyConnected(Context app, String ssid, final Join join, final JoinListener listener) {
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            if (info == null || !("\"" + ssid + "\"").equals(info.getSSID())) return false;
            final Network net = findWifiNetwork(app);
            final String gateway = findGatewayIpv4(app);
            if (net == null || gateway.isEmpty()) return false;
            join.delivered = true;
            MAIN.post(new Runnable() {
                @Override public void run() { if (!join.closed && listener != null) listener.onJoined(net, gateway); }
            });
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void tryDeliver(Join join, Network network, LinkProperties lp,
                                   JoinListener listener, boolean allowGuess) {
        if (join.closed || join.delivered || network == null) return;
        String gateway = gatewayOf(lp, allowGuess);
        if (gateway.isEmpty()) return;
        join.delivered = true;
        if (listener != null) listener.onJoined(network, gateway);
    }

    /** API 26-28 only: Android allows silent joins there (deprecated on 29+, never used there). */
    @SuppressWarnings("deprecation")
    private static void joinLegacy(final Context app, final Join join, final String ssid, final String pass,
                                   final String security, final JoinListener listener, final long timeoutMs) {
        final WifiManager wifi = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        try {
            if (!wifi.isWifiEnabled()) wifi.setWifiEnabled(true);
            WifiConfiguration conf = new WifiConfiguration();
            conf.SSID = "\"" + ssid + "\"";
            if ("open".equals(security) || pass == null || pass.isEmpty()) {
                conf.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            } else {
                conf.preSharedKey = "\"" + pass + "\"";
            }
            int id = wifi.addNetwork(conf);
            if (id < 0) {
                for (WifiConfiguration existing : wifi.getConfiguredNetworks()) {
                    if (conf.SSID.equals(existing.SSID)) { id = existing.networkId; break; }
                }
            }
            if (id < 0) { failJoin(listener, "Android refused to add the sender's hotspot."); return; }
            wifi.disconnect();
            wifi.enableNetwork(id, true);
            wifi.reconnect();
        } catch (Throwable e) {
            failJoin(listener, "Could not join the hotspot: " + (e.getMessage() == null ? "unknown error" : e.getMessage()));
            return;
        }

        final long deadline = System.currentTimeMillis() + timeoutMs;
        final String quoted = "\"" + ssid + "\"";
        MAIN.postDelayed(new Runnable() {
            @Override public void run() {
                if (join.closed || join.delivered) return;
                try {
                    WifiInfo info = wifi.getConnectionInfo();
                    DhcpInfo dhcp = wifi.getDhcpInfo();
                    if (info != null && quoted.equals(info.getSSID()) && dhcp != null && dhcp.gateway != 0) {
                        Network net = findWifiNetwork(app);
                        if (net != null) {
                            join.delivered = true;
                            if (listener != null) listener.onJoined(net, intToIp(dhcp.gateway));
                            return;
                        }
                    }
                } catch (Throwable ignored) {}
                if (System.currentTimeMillis() > deadline) {
                    failJoin(listener, "Could not join the sender's hotspot. Keep the devices close and try again.");
                    return;
                }
                MAIN.postDelayed(this, 500L);
            }
        }, 1000L);
    }

    private static void failJoin(final JoinListener listener, final String message) {
        MAIN.post(new Runnable() {
            @Override public void run() { if (listener != null) listener.onFailed(message); }
        });
    }

    // ------------------------------------------------------------------ shared helpers

    /** The Wi-Fi Network (client connection), or null (for example when we ARE the hotspot). */
    @SuppressWarnings("deprecation")
    public static Network findWifiNetwork(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            Network[] all = cm.getAllNetworks();
            if (all == null) return null;
            Network any = null;
            for (Network n : all) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue;
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return n;
                if (any == null) any = n;
            }
            return any;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** The router / hotspot-owner address of the Wi-Fi we are connected to, or "". */
    @SuppressWarnings("deprecation")
    public static String findGatewayIpv4(Context context) {
        try {
            Network wifi = findWifiNetwork(context);
            if (wifi != null) {
                ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
                String gw = gatewayOf(cm.getLinkProperties(wifi), false);
                if (!gw.isEmpty()) return gw;
            }
            WifiManager wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            DhcpInfo dhcp = wm != null ? wm.getDhcpInfo() : null;
            if (dhcp != null && dhcp.gateway != 0) return intToIp(dhcp.gateway);
        } catch (Throwable ignored) {}
        return "";
    }

    private static String gatewayOf(LinkProperties lp, boolean allowGuess) {
        if (lp == null) return "";
        for (RouteInfo r : lp.getRoutes()) {
            if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address) return r.getGateway().getHostAddress();
        }
        for (RouteInfo r : lp.getRoutes()) {
            if (r.hasGateway() && r.getGateway() instanceof Inet4Address) return r.getGateway().getHostAddress();
        }
        for (InetAddress dns : lp.getDnsServers()) {
            if (dns instanceof Inet4Address && dns.isSiteLocalAddress()) return dns.getHostAddress();
        }
        if (allowGuess) {
            for (LinkAddress la : lp.getLinkAddresses()) {
                InetAddress a = la.getAddress();
                if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                    byte[] b = a.getAddress();
                    return (b[0] & 0xff) + "." + (b[1] & 0xff) + "." + (b[2] & 0xff) + ".1";
                }
            }
        }
        return "";
    }

    private static String intToIp(int value) {
        return (value & 0xff) + "." + ((value >> 8) & 0xff) + "." + ((value >> 16) & 0xff) + "." + ((value >> 24) & 0xff);
    }

    private static String unquote(String value) {
        if (value == null) return "";
        String v = value.trim();
        if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1);
        return v;
    }
}
