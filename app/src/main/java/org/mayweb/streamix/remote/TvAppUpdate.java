package org.mayweb.streamix.remote;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.*;
import org.json.JSONObject;
import org.mayweb.streamix.addon.transfer.TvAddonSync;

/** Sends this phone's installed APK to the paired TV over the local network. */
public final class TvAppUpdate {
    private static boolean checked;

    private static PackageInfo self(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    static JSONObject info(Context c) throws Exception {
        return new JSONObject().put("status", "ok")
                .put("version_code", self(c).versionCode).put("version_name", self(c).versionName);
    }

    /** manual = the Settings button: reports errors and allows re-sending the same version. */
    public static void check(final Activity a, final boolean manual) {
        if (!manual && checked) return;
        final StreamixRemoteDevice tv = TvAddonSync.pairedTv(a);
        if (tv == null) {
            if (manual) toast(a, "Pair your TV in Remote first.");
            return;
        }
        StreamixRemoteClient.getAppInfo(a, tv, new StreamixRemoteClient.Callback() {
            public void onSuccess(JSONObject r) {
                checked = true;
                int theirs = r.optInt("version_code"), mine = self(a).versionCode;
                if (a.isFinishing() || theirs == 0) return;
                if (theirs > mine || (theirs == mine && !manual)) {
                    if (manual) toast(a, "Your TV has a newer version.");
                    return;
                }
                new AlertDialog.Builder(a)
                        .setTitle(theirs == mine ? "Reinstall on your TV?" : "Update your TV?")
                        .setMessage(TvAddonSync.tvName(a) + " has version " + r.optString("version_name")
                                + ". This phone has " + self(a).versionName + ".")
                        .setNegativeButton("Not now", null)
                        .setPositiveButton("Install on TV", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int w) { send(a, tv); }
                        }).show();
            }
            public void onError(String message) {
                if (manual) toast(a, "Open Streamix on your TV, then try again. " + message);
            }
        });
    }

    private static void send(final Activity a, StreamixRemoteDevice tv) {
        ApplicationInfo app = a.getApplicationInfo();
        if (app.splitSourceDirs != null) {
            toast(a, "This install is split into parts. Use a single APK build.");
            return;
        }
        final File apk = new File(app.sourceDir);
        try {
            final ServerSocket server = new ServerSocket(0);
            server.setSoTimeout(30000);
            new Thread() {
                public void run() {
                    try (ServerSocket s = server; Socket peer = s.accept();
                         InputStream in = new FileInputStream(apk)) {
                        copy(in, peer.getOutputStream());
                    } catch (Exception ignored) { }
                }
            }.start();
            StreamixRemoteClient.sendAppUpdate(a, tv, server.getLocalPort(), apk.length(),
                    new StreamixRemoteClient.Callback() {
                        public void onSuccess(JSONObject r) {
                            toast(a, r.optString("message", "Sending. Keep Streamix open."));
                        }
                        public void onError(String message) { toast(a, message); }
                    });
        } catch (IOException e) {
            toast(a, "Couldn\u2019t start the transfer.");
        }
    }

    /** TV side. The request is already authenticated by the host. */
    static JSONObject receive(final Context c, JSONObject request) throws Exception {
        if (Build.VERSION.SDK_INT >= 26 && !c.getPackageManager().canRequestPackageInstalls()) {
            c.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return new JSONObject().put("status", "ok")
                    .put("message", "Allow installs on your TV, then send again.");
        }
        final String host = request.getString("peer");
        final int port = request.getInt("port");
        final long size = request.getLong("size");
        final File apk = new File(c.getExternalFilesDir("Download"), "updates/from-phone.apk");
        apk.getParentFile().mkdirs();
        new Thread() {
            public void run() {
                try (Socket s = new Socket(host, port); OutputStream out = new FileOutputStream(apk)) {
                    s.setSoTimeout(30000);
                    copy(s.getInputStream(), out);
                    PackageInfo p = c.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
                    if (apk.length() != size || p == null || !p.packageName.equals(c.getPackageName())) return;
                    Uri uri = FileProvider.getUriForFile(c, c.getPackageName() + ".update-files", apk);
                    c.startActivity(new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION));
                } catch (Exception ignored) { }
            }
        }.start();
        return new JSONObject().put("status", "ok").put("message", "Sending. Confirm the install on your TV.");
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        out.flush();
    }

    private static void toast(Context c, String message) {
        Toast.makeText(c, message, Toast.LENGTH_LONG).show();
    }
}
