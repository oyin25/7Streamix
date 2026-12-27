package org.mayweb.streamix;

import android.app.Activity;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;

import java.util.concurrent.Executor;

/**
 * Thin framework-only biometric/device-credential prompt.
 *
 * No biometric data, phone PIN, password, pattern, face, or fingerprint data is
 * ever returned to Streamix. Android only reports success/cancel/error locally.
 */
public final class StreamixDeviceAuth {

    public interface Callback {
        void onAuthenticated();
        void onUseStreamixPin();
        void onCancelled();
        void onError(String message);
    }

    private StreamixDeviceAuth() {
    }

    public static void authenticate(
            final Activity activity,
            String profileName,
            final Callback callback
    ) {
        if (activity == null || callback == null) {
            return;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            callback.onUseStreamixPin();
            return;
        }

        try {
            final Executor mainExecutor = new Executor() {
                @Override
                public void execute(Runnable command) {
                    activity.runOnUiThread(command);
                }
            };

            String safeName = profileName != null && !profileName.trim().isEmpty()
                    ? profileName.trim()
                    : "this profile";

            BiometricPrompt.Builder builder = new BiometricPrompt.Builder(activity)
                    .setTitle("Unlock " + safeName)
                    .setSubtitle("Use your device security to continue");

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(
                        android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
                                | android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
                );
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setDeviceCredentialAllowed(true);
            } else {
                builder.setNegativeButton(
                        "Use Streamix PIN",
                        mainExecutor,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface dialog, int which) {
                                callback.onUseStreamixPin();
                            }
                        }
                );
            }

            BiometricPrompt prompt = builder.build();
            CancellationSignal cancellationSignal = new CancellationSignal();

            prompt.authenticate(
                    cancellationSignal,
                    mainExecutor,
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(
                                BiometricPrompt.AuthenticationResult result
                        ) {
                            callback.onAuthenticated();
                        }

                        @Override
                        public void onAuthenticationError(
                                int errorCode,
                                CharSequence errString
                        ) {
                            if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                    || errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED) {
                                callback.onCancelled();
                                return;
                            }

                            callback.onUseStreamixPin();
                        }

                        @Override
                        public void onAuthenticationFailed() {
                            // Keep the system prompt open. Android will allow another attempt.
                        }
                    }
            );

        } catch (Throwable error) {
            callback.onUseStreamixPin();
        }
    }
}
