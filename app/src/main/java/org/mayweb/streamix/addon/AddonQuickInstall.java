package org.mayweb.streamix.addon;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * One-step add-on installer used by the first-run screen.
 *
 * It performs exactly the same checks as AddonInstallActivity (fetch the
 * manifest, make sure it is a Stremio manifest that exposes "stream", then
 * AddonStore.save) but without an intermediate confirmation page, because the
 * user already chose the provider by tapping its Install button.
 */
public final class AddonQuickInstall {

    public interface Callback {
        /** Always delivered on the main thread. */
        void onInstalled(String addonName);

        /** Always delivered on the main thread. */
        void onFailed(String message);
    }

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 25000;
    private static final int MAX_MANIFEST_BYTES = 2 * 1024 * 1024;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AddonQuickInstall() {
    }

    /** True when an add-on with this manifest URL is already installed. */
    public static boolean isInstalled(Context context, String manifestUrl) {
        if (context == null || manifestUrl == null) return false;
        return AddonStore.findByManifestUrl(context, manifestUrl) != null;
    }

    public static void install(
            final Context context,
            final String manifestUrl,
            final Callback callback) {

        final Context app = context.getApplicationContext();

        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(manifestUrl).openConnection();
                    connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    connection.setReadTimeout(READ_TIMEOUT_MS);
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestMethod("GET");
                    connection.setRequestProperty("Accept", "application/json");
                    connection.setRequestProperty("User-Agent", "Streamix-Android-AddonInstaller");

                    int code = connection.getResponseCode();
                    if (code < 200 || code >= 300) {
                        throw new Exception("The provider answered with HTTP " + code + ".");
                    }

                    InputStream input = connection.getInputStream();
                    BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"));
                    StringBuilder body = new StringBuilder();
                    char[] buffer = new char[4096];
                    int total = 0;
                    int read;
                    while ((read = reader.read(buffer)) >= 0) {
                        total += read;
                        if (total > MAX_MANIFEST_BYTES) {
                            reader.close();
                            throw new Exception("The provider manifest is unexpectedly large.");
                        }
                        body.append(buffer, 0, read);
                    }
                    reader.close();

                    final JSONObject manifest = new JSONObject(body.toString());
                    validate(manifest);

                    if (!AddonStore.save(app, manifestUrl, manifest)) {
                        throw new Exception("Streamix could not save this add-on.");
                    }

                    final String name = manifest.optString("name", "Add-on").trim();
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            if (callback != null) callback.onInstalled(name);
                        }
                    });

                } catch (final Exception error) {
                    final String message = friendly(error);
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            if (callback != null) callback.onFailed(message);
                        }
                    });
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        });
        worker.setName("StreamixAddonQuickInstall");
        worker.start();
    }

    private static void validate(JSONObject manifest) throws Exception {
        String id = manifest.optString("id", "").trim();
        String name = manifest.optString("name", "").trim();
        if (id.isEmpty() || name.isEmpty()) {
            throw new Exception("This is not a valid Stremio add-on manifest.");
        }

        JSONArray resources = manifest.optJSONArray("resources");
        boolean hasStream = false;
        if (resources != null) {
            for (int i = 0; i < resources.length(); i++) {
                Object item = resources.opt(i);
                if (item instanceof String) {
                    if ("stream".equalsIgnoreCase((String) item)) hasStream = true;
                } else if (item instanceof JSONObject) {
                    if ("stream".equalsIgnoreCase(((JSONObject) item).optString("name", ""))) {
                        hasStream = true;
                    }
                }
            }
        }
        if (!hasStream) {
            throw new Exception("This add-on does not provide playback streams.");
        }
    }

    private static String friendly(Exception error) {
        if (error instanceof java.net.UnknownHostException
                || error instanceof java.net.ConnectException) {
            return "No internet connection. Check your network and try again.";
        }
        if (error instanceof java.net.SocketTimeoutException) {
            return "The provider took too long to answer. Try again.";
        }
        String message = error.getMessage();
        return message == null || message.trim().isEmpty()
                ? "Could not install this add-on."
                : message;
    }
}
