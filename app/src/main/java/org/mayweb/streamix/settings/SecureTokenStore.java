package org.mayweb.streamix.settings;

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

public final class SecureTokenStore {

    private static final String PREFS = "streamix_secure_settings_v1";
    private static final String KEY_ALIAS = "streamix_settings_aes_v1";
    private static final String K_DEBRID_TOKEN = "debrid_token";
    private static final String K_LEGACY_TOKEN = "debrid_token_legacy";
    private static final String K_PRIVATE_SERVER_PASSWORD = "private_server_password";
    private static final String K_PRIVATE_SERVER_PASSWORD_LEGACY = "private_server_password_legacy";

    /*
     * Private TorrServer credentials received from a paired phone and accepted
     * by this Android TV. Keep these separate from the TV user's own Settings.
     */
    private static final String K_TV_REMOTE_PRIVATE_SERVER_PASSWORD =
            "tv_remote_private_server_password";
    private static final String K_TV_REMOTE_PRIVATE_SERVER_PASSWORD_LEGACY =
            "tv_remote_private_server_password_legacy";
    private static final String K_OPENSUBTITLES_PASSWORD = "opensubtitles_password";
    private static final String K_OPENSUBTITLES_PASSWORD_LEGACY = "opensubtitles_password_legacy";

    private SecureTokenStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void setDebridToken(Context context, String token) {
        String clean = token == null ? "" : token.trim();

        if (clean.isEmpty()) {
            prefs(context).edit()
                    .remove(K_DEBRID_TOKEN)
                    .remove(K_LEGACY_TOKEN)
                    .apply();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                prefs(context).edit()
                        .putString(K_DEBRID_TOKEN, encrypt(clean))
                        .remove(K_LEGACY_TOKEN)
                        .apply();
                return;
            } catch (Exception ignored) {
            }
        }

        prefs(context).edit()
                .putString(K_LEGACY_TOKEN, clean)
                .apply();
    }

    public static String getDebridToken(Context context) {
        SharedPreferences p = prefs(context);
        String encrypted = p.getString(K_DEBRID_TOKEN, "");

        if (!encrypted.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                return decrypt(encrypted);
            } catch (Exception ignored) {
            }
        }

        return p.getString(K_LEGACY_TOKEN, "");
    }

    public static boolean hasDebridToken(Context context) {
        return !getDebridToken(context).trim().isEmpty();
    }

    public static void setPrivateServerPassword(Context context, String password) {
        setSecret(
                context,
                K_PRIVATE_SERVER_PASSWORD,
                K_PRIVATE_SERVER_PASSWORD_LEGACY,
                password
        );
    }

    public static String getPrivateServerPassword(Context context) {
        return getSecret(
                context,
                K_PRIVATE_SERVER_PASSWORD,
                K_PRIVATE_SERVER_PASSWORD_LEGACY
        );
    }

    public static void setTvRemotePrivateServerPassword(
            Context context,
            String password) {

        setSecret(
                context,
                K_TV_REMOTE_PRIVATE_SERVER_PASSWORD,
                K_TV_REMOTE_PRIVATE_SERVER_PASSWORD_LEGACY,
                password
        );
    }

    public static String getTvRemotePrivateServerPassword(
            Context context) {

        return getSecret(
                context,
                K_TV_REMOTE_PRIVATE_SERVER_PASSWORD,
                K_TV_REMOTE_PRIVATE_SERVER_PASSWORD_LEGACY
        );
    }

    public static void clearTvRemotePrivateServerPassword(
            Context context) {

        prefs(context)
                .edit()
                .remove(K_TV_REMOTE_PRIVATE_SERVER_PASSWORD)
                .remove(K_TV_REMOTE_PRIVATE_SERVER_PASSWORD_LEGACY)
                .apply();
    }

    public static String getEffectivePrivateServerPassword(
            Context context) {

        if (
                StreamixSettings.isTvRemotePrivateEngineActive(
                        context
                )
        ) {
            return getTvRemotePrivateServerPassword(
                    context
            );
        }

        return getPrivateServerPassword(
                context
        );
    }

    public static void setOpenSubtitlesPassword(Context context, String password) {
        setSecret(
                context,
                K_OPENSUBTITLES_PASSWORD,
                K_OPENSUBTITLES_PASSWORD_LEGACY,
                password
        );
    }

    public static String getOpenSubtitlesPassword(Context context) {
        return getSecret(
                context,
                K_OPENSUBTITLES_PASSWORD,
                K_OPENSUBTITLES_PASSWORD_LEGACY
        );
    }

    public static boolean hasOpenSubtitlesPassword(Context context) {
        return !getOpenSubtitlesPassword(context).trim().isEmpty();
    }

    private static void setSecret(
            Context context,
            String encryptedKey,
            String legacyKey,
            String value) {

        String clean = value == null ? "" : value.trim();

        if (clean.isEmpty()) {
            prefs(context).edit().remove(encryptedKey).remove(legacyKey).apply();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                prefs(context).edit()
                        .putString(encryptedKey, encrypt(clean))
                        .remove(legacyKey)
                        .apply();
                return;
            } catch (Exception ignored) {
            }
        }

        prefs(context).edit().putString(legacyKey, clean).apply();
    }

    private static String getSecret(
            Context context,
            String encryptedKey,
            String legacyKey) {

        SharedPreferences p = prefs(context);
        String encrypted = p.getString(encryptedKey, "");

        if (!encrypted.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                return decrypt(encrypted);
            } catch (Exception ignored) {
            }
        }

        return p.getString(legacyKey, "");
    }

    public static void clear(Context context) {
        prefs(context).edit().clear().apply();
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);

        if (keyStore.containsAlias(KEY_ALIAS)) {
            return (SecretKey) keyStore.getKey(KEY_ALIAS, null);
        }

        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
        );

        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build();

        generator.init(spec);
        return generator.generateKey();
    }

    private static String encrypt(String plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());

        byte[] encrypted = cipher.doFinal(
                plain.getBytes(StandardCharsets.UTF_8)
        );

        return Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                + ":"
                + Base64.encodeToString(encrypted, Base64.NO_WRAP);
    }

    private static String decrypt(String encrypted) throws Exception {
        String[] parts = encrypted.split(":", 2);

        if (parts.length != 2) {
            throw new IllegalArgumentException("Invalid token data.");
        }

        byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
        byte[] data = Base64.decode(parts[1], Base64.NO_WRAP);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                new GCMParameterSpec(128, iv)
        );

        byte[] plain = cipher.doFinal(data);
        return new String(plain, StandardCharsets.UTF_8);
    }
}
