package org.mayweb.streamix;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

public class StreamixUpdateInstallActivity extends Activity {

    private static final int REQUEST_UNKNOWN_SOURCES = 8413;

    private boolean installerLaunched = false;
    private boolean settingsLaunched = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            installerLaunched = savedInstanceState.getBoolean(
                    "installerLaunched",
                    false
            );
            settingsLaunched = savedInstanceState.getBoolean(
                    "settingsLaunched",
                    false
            );
        }

        if (!installerLaunched) {
            tryInstall();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("installerLaunched", installerLaunched);
        outState.putBoolean("settingsLaunched", settingsLaunched);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data) {

        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_UNKNOWN_SOURCES) {
            settingsLaunched = false;

            if (canRequestPackageInstallsSafely()) {
                // Permission granted in Settings, continue with the install.
                tryInstall();
                return;
            }

            // The user came back without allowing it. Do not reopen Settings,
            // that would trap them in a loop.
            Toast.makeText(
                    this,
                    "Allow Streamix to install updates, then try again.",
                    Toast.LENGTH_LONG
            ).show();
            finish();
        }
    }

    private void tryInstall() {
        if (!StreamixUpdateManager.isUpdateReady(this)) {
            Toast.makeText(
                    this,
                    "The Streamix update is no longer available.",
                    Toast.LENGTH_LONG
            ).show();
            finish();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!isInstallPermissionDeclared()) {
                Toast.makeText(
                        this,
                        "Streamix is missing the REQUEST_INSTALL_PACKAGES manifest permission.",
                        Toast.LENGTH_LONG
                ).show();
                finish();
                return;
            }

            if (!canRequestPackageInstallsSafely()) {
                requestInstallPermission();
                return;
            }
        }

        if (installerLaunched) {
            return;
        }

        installerLaunched = true;

        try {
            Uri apk = StreamixUpdateManager.getReadyApkUri(this);

            Intent install = new Intent(Intent.ACTION_VIEW);
            install.setDataAndType(
                    apk,
                    "application/vnd.android.package-archive"
            );
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            if (install.resolveActivity(getPackageManager()) == null) {
                throw new Exception(
                        "No Android package installer is available on this device."
                );
            }

            startActivity(install);

        } catch (Throwable error) {
            installerLaunched = false;

            Toast.makeText(
                    this,
                    error.getMessage() == null
                            ? "Unable to open the Streamix update installer."
                            : error.getMessage(),
                    Toast.LENGTH_LONG
            ).show();

            finish();
        }
    }

    /**
     * Checks that the manifest declares REQUEST_INSTALL_PACKAGES.
     *
     * Do not use checkPermission() for this: the permission is
     * signature|appop, so it reports DENIED even when it is declared.
     * Whether the user has allowed installs is answered by
     * canRequestPackageInstalls() instead.
     */
    private boolean isInstallPermissionDeclared() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(
                    getPackageName(),
                    PackageManager.GET_PERMISSIONS
            );

            if (info.requestedPermissions != null) {
                for (String permission : info.requestedPermissions) {
                    if (Manifest.permission.REQUEST_INSTALL_PACKAGES
                            .equals(permission)) {
                        return true;
                    }
                }
            }

            return false;

        } catch (Throwable error) {
            // Could not read the manifest; let canRequestPackageInstalls()
            // decide instead of blocking the update.
            return true;
        }
    }

    private boolean canRequestPackageInstallsSafely() {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                return true;
            }

            return getPackageManager().canRequestPackageInstalls();

        } catch (Throwable error) {
            return false;
        }
    }

    /**
     * REQUEST_INSTALL_PACKAGES is declared in the manifest and cannot be
     * granted through requestPermissions(). The runtime request is Android's
     * "Install unknown apps" screen for this app; the result comes back in
     * onActivityResult().
     */
    private void requestInstallPermission() {
        if (settingsLaunched) {
            return;
        }

        settingsLaunched = true;

        Toast.makeText(
                this,
                "Turn on \"Allow from this source\" to install the update.",
                Toast.LENGTH_LONG
        ).show();

        try {
            Intent permission = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName())
            );

            startActivityForResult(
                    permission,
                    REQUEST_UNKNOWN_SOURCES
            );

        } catch (Throwable error) {
            settingsLaunched = false;

            Toast.makeText(
                    this,
                    "Allow Streamix to install app updates in Android settings.",
                    Toast.LENGTH_LONG
            ).show();

            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (installerLaunched && hasWindowFocus()) {
            getWindow()
                    .getDecorView()
                    .postDelayed(
                            new Runnable() {
                                @Override
                                public void run() {
                                    if (!isFinishing() && hasWindowFocus()) {
                                        finish();
                                    }
                                }
                            },
                            900L
                    );
        }
    }
}
