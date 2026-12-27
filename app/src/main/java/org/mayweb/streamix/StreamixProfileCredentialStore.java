package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keystore-backed storage for trusted profile credentials.
 *
 * The raw profile credential is never written to SharedPreferences. Android's
 * system biometric/device credential UI is still required by the chooser before
 * this class is asked to decrypt and exchange the credential.
 */
public final class StreamixProfileCredentialStore {

    private static final String PREF_NAME = "streamix_profile_credentials_v1";
    private static final String KEY_ALIAS = "streamix_profile_credential_aes_v1";

    private StreamixProfileCredentialStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private static String itemKey(int userId, int profileId) {
        return "credential_u" + userId + "_p" + profileId;
    }

    private static String expiryKey(int userId, int profileId) {
        return "expiry_u" + userId + "_p" + profileId;
    }

    public static boolean hasCredential(Context context, int userId, int profileId) {
        if (context == null || userId <= 0 || profileId <= 0) {
            return false;
        }

        String value = prefs(context).getString(itemKey(userId, profileId), "");
        return value != null && !value.trim().isEmpty();
    }

    public static String readCredential(Context context, int userId, int profileId) {
        if (!hasCredential(context, userId, profileId)) {
            return "";
        }

        try {
            String encoded = prefs(context).getString(itemKey(userId, profileId), "");
            if (encoded == null || encoded.trim().isEmpty()) {
                return "";
            }

            String[] parts = encoded.split("\\.", 2);
            if (parts.length != 2) {
                removeCredential(context, userId, profileId);
                return "";
            }

            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] ciphertext = Base64.decode(parts[1], Base64.NO_WRAP);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), new GCMParameterSpec(128, iv));

            byte[] plaintext = cipher.doFinal(ciphertext);
            String token = new String(plaintext, StandardCharsets.UTF_8).trim();

            if (token.isEmpty()) {
                removeCredential(context, userId, profileId);
            }

            return token;

        } catch (Throwable ignored) {
            removeCredential(context, userId, profileId);
            return "";
        }
    }

    public static boolean saveCredential(
            Context context,
            int userId,
            int profileId,
            String credential,
            String expiresAt
    ) {
        if (context == null || userId <= 0 || profileId <= 0) {
            return false;
        }

        String clean = credential != null ? credential.trim() : "";
        if (clean.isEmpty()) {
            return false;
        }

        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());

            byte[] ciphertext = cipher.doFinal(clean.getBytes(StandardCharsets.UTF_8));
            String iv = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP);
            String data = Base64.encodeToString(ciphertext, Base64.NO_WRAP);

            prefs(context).edit()
                    .putString(itemKey(userId, profileId), iv + "." + data)
                    .putString(expiryKey(userId, profileId), expiresAt != null ? expiresAt : "")
                    .apply();

            return true;

        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void removeCredential(Context context, int userId, int profileId) {
        if (context == null || userId <= 0 || profileId <= 0) {
            return;
        }

        prefs(context).edit()
                .remove(itemKey(userId, profileId))
                .remove(expiryKey(userId, profileId))
                .apply();
    }

    public static void clearUser(Context context, int userId) {
        if (context == null || userId <= 0) {
            return;
        }

        SharedPreferences store = prefs(context);
        SharedPreferences.Editor editor = store.edit();
        String prefix = "credential_u" + userId + "_";
        String expiryPrefix = "expiry_u" + userId + "_";

        for (String key : store.getAll().keySet()) {
            if (key != null && (key.startsWith(prefix) || key.startsWith(expiryPrefix))) {
                editor.remove(key);
            }
        }

        editor.apply();
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);

        java.security.Key existing = keyStore.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) {
            return (SecretKey) existing;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            throw new IllegalStateException("Android Keystore AES requires Android 6.0+");
        }

        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
        );

        generator.init(
                new KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
                )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build()
        );

        return generator.generateKey();
    }
}
