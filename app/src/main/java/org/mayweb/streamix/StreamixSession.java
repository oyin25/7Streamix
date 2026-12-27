package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.UUID;

public class StreamixSession {

    private static final String PREF_NAME = "streamix_session";
    private static final String DEVICE_PREF_NAME = "streamix_device_identity";
    private static final String KEY_INSTALLATION_DEVICE_ID = "installation_device_id";

    private static final String KEY_TOKEN = "access_token";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_NAME = "name";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_AVATAR = "avatar_url";
    private static final String KEY_IS_PRO = "is_pro";
    private static final String KEY_PRO_EXPIRES_AT = "pro_expires_at";

    private static final String KEY_PROFILE_ID = "selected_profile_id";
    private static final String KEY_PROFILE_NAME = "selected_profile_name";
    private static final String KEY_PROFILE_AVATAR = "selected_profile_avatar";
    private static final String KEY_PROFILE_IS_KIDS = "selected_profile_is_kids";
    private static final String KEY_PROFILE_MATURITY = "selected_profile_maturity_rating";
    private static final String KEY_PROFILE_PIN_PROTECTED = "selected_profile_pin_protected";
    private static final String KEY_PROFILE_DEVICE_TRUSTED = "selected_profile_current_device_trusted";

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    private static SharedPreferences devicePrefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(DEVICE_PREF_NAME, Context.MODE_PRIVATE);
    }

    public static void saveAuth(Context context, String token, JSONObject user) {
        if (token == null) token = "";
        if (user == null) user = new JSONObject();

        int oldUserId = getUserId(context);
        int newUserId = user.optInt("id", 0);

        SharedPreferences.Editor editor = prefs(context).edit();

        editor.putString(KEY_TOKEN, token)
                .putInt(KEY_USER_ID, newUserId)
                .putString(KEY_NAME, user.optString("name", "Streamix User"))
                .putString(KEY_EMAIL, user.optString("email", ""))
                .putString(
                        KEY_AVATAR,
                        user.optString(
                                "avatar_url",
                                user.optString("picture", "")
                        )
                )
                .putBoolean(KEY_IS_PRO, user.optBoolean("is_pro", false))
                .putString(
                        KEY_PRO_EXPIRES_AT,
                        user.optString("pro_expires_at", "")
                );

        if (oldUserId != 0 && newUserId != 0 && oldUserId != newUserId) {
            clearSelectedProfile(editor);
            StreamixProfileCredentialStore.clearUser(context, oldUserId);
        }

        editor.apply();
    }

    public static void saveAccessToken(
            Context context,
            String token
    ) {
        prefs(context).edit()
                .putString(
                        KEY_TOKEN,
                        token != null ? token : ""
                )
                .apply();
    }

    /*
     * Pre-auth device identity used by TV pairing.
     *
     * Unlike getOrCreateDeviceId(), this does not require a logged-in
     * account because the TV needs an identity before pairing begins.
     */
    public static String getOrCreateInstallationDeviceId(
            Context context
    ) {
        SharedPreferences store =
                devicePrefs(
                        context
                );

        String existing =
                store.getString(
                        KEY_INSTALLATION_DEVICE_ID,
                        ""
                );

        if (
                existing != null
                        && !existing.trim().isEmpty()
        ) {
            return existing.trim();
        }

        String created =
                UUID.randomUUID()
                        .toString();

        store.edit()
                .putString(
                        KEY_INSTALLATION_DEVICE_ID,
                        created
                )
                .apply();

        return created;
    }

    /**
     * Canonical Streamix device identity for auth/playback/download/FCM.
     * It is the same existing installation_device_id used by Streamix auth.
     */
    public static String getStableDeviceId(Context context) {
        return getOrCreateInstallationDeviceId(context);
    }

    public static void updateUser(Context context, JSONObject user) {
        if (user == null) return;

        prefs(context).edit()
                .putInt(KEY_USER_ID, user.optInt("id", getUserId(context)))
                .putString(KEY_NAME, user.optString("name", getName(context)))
                .putString(KEY_EMAIL, user.optString("email", getEmail(context)))
                .putString(
                        KEY_AVATAR,
                        user.optString(
                                "avatar_url",
                                user.optString("picture", getAvatarUrl(context))
                        )
                )
                .putBoolean(KEY_IS_PRO, user.optBoolean("is_pro", isPro(context)))
                .putString(
                        KEY_PRO_EXPIRES_AT,
                        user.optString("pro_expires_at", getProExpiresAt(context))
                )
                .apply();
    }

    public static boolean isLoggedIn(Context context) {
        String token = getToken(context);
        return token != null && !token.trim().isEmpty();
    }

    public static String getToken(Context context) {
        return prefs(context).getString(KEY_TOKEN, "");
    }

    public static int getUserId(Context context) {
        return prefs(context).getInt(KEY_USER_ID, 0);
    }

    public static String getName(Context context) {
        return prefs(context).getString(KEY_NAME, "");
    }

    public static String getEmail(Context context) {
        return prefs(context).getString(KEY_EMAIL, "");
    }

    public static String getAvatarUrl(Context context) {
        return prefs(context).getString(KEY_AVATAR, "");
    }

    public static boolean isPro(Context context) {
        return prefs(context).getBoolean(KEY_IS_PRO, false);
    }

    public static String getProExpiresAt(Context context) {
        return prefs(context).getString(KEY_PRO_EXPIRES_AT, "");
    }

    public static void saveSelectedProfile(
            Context context,
            int profileId,
            String name,
            String avatarUrl,
            boolean isKids
    ) {
        String maturity = "";
        boolean pinProtected = false;
        boolean deviceTrusted = false;

        if (profileId > 0 && profileId == getSelectedProfileId(context)) {
            maturity = getSelectedProfileMaturityRating(context);
            pinProtected = isSelectedProfilePinProtected(context);
            deviceTrusted = isSelectedProfileCurrentDeviceTrusted(context);
        }

        saveSelectedProfile(
                context,
                profileId,
                name,
                avatarUrl,
                isKids,
                maturity,
                pinProtected,
                deviceTrusted
        );
    }

    public static void saveSelectedProfile(
            Context context,
            int profileId,
            String name,
            String avatarUrl,
            boolean isKids,
            String maturityRating,
            boolean pinProtected,
            boolean currentDeviceTrusted
    ) {
        if (profileId <= 0) {
            clearSelectedProfile(context);
            return;
        }

        int oldProfileId = getSelectedProfileId(context);
        if (oldProfileId > 0 && oldProfileId != profileId) {
            /* Preserve a freshly-authorized token for the NEW profile. */
            if (StreamixProfileAccess.getActiveProfileId() != profileId) {
                StreamixProfileAccess.clear();
            }
        }

        prefs(context).edit()
                .putInt(KEY_PROFILE_ID, profileId)
                .putString(KEY_PROFILE_NAME, name != null ? name : "")
                .putString(KEY_PROFILE_AVATAR, avatarUrl != null ? avatarUrl : "")
                .putBoolean(KEY_PROFILE_IS_KIDS, isKids)
                .putString(KEY_PROFILE_MATURITY, maturityRating != null ? maturityRating : "")
                .putBoolean(KEY_PROFILE_PIN_PROTECTED, pinProtected)
                .putBoolean(KEY_PROFILE_DEVICE_TRUSTED, currentDeviceTrusted)
                .apply();
    }

    public static void saveSelectedProfile(Context context, JSONObject profile) {
        if (profile == null) {
            clearSelectedProfile(context);
            return;
        }

        int id = profile.optInt("id", profile.optInt("profile_id", 0));

        String avatar = profile.optString(
                "avatar_url",
                profile.optString(
                        "avatar",
                        profile.optString("picture", "")
                )
        );

        boolean kids = profile.optBoolean(
                "is_kids",
                profile.optBoolean("kids", false)
        );

        String maturity = profile.optString("maturity_rating", "");
        boolean pinProtected = profile.optBoolean("is_pin_protected", false);
        boolean currentDeviceTrusted = profile.optBoolean("current_device_trusted", false);

        saveSelectedProfile(
                context,
                id,
                profile.optString("name", "Profile"),
                avatar,
                kids,
                maturity,
                pinProtected,
                currentDeviceTrusted
        );
    }

    public static int getSelectedProfileId(Context context) {
        return prefs(context).getInt(KEY_PROFILE_ID, 0);
    }

    public static String getSelectedProfileName(Context context) {
        return prefs(context).getString(KEY_PROFILE_NAME, "");
    }

    public static String getSelectedProfileAvatar(Context context) {
        return prefs(context).getString(KEY_PROFILE_AVATAR, "");
    }

    public static boolean isSelectedProfileKids(Context context) {
        return prefs(context).getBoolean(KEY_PROFILE_IS_KIDS, false);
    }

    public static String getSelectedProfileMaturityRating(Context context) {
        return prefs(context).getString(KEY_PROFILE_MATURITY, "");
    }

    public static boolean isSelectedProfilePinProtected(Context context) {
        return prefs(context).getBoolean(KEY_PROFILE_PIN_PROTECTED, false);
    }

    public static boolean isSelectedProfileCurrentDeviceTrusted(Context context) {
        return prefs(context).getBoolean(KEY_PROFILE_DEVICE_TRUSTED, false);
    }

    public static boolean hasSelectedProfile(Context context) {
        return getSelectedProfileId(context) > 0;
    }

    public static void clearSelectedProfile(Context context) {
        SharedPreferences.Editor editor = prefs(context).edit();
        clearSelectedProfile(editor);
        editor.apply();
    }

    private static void clearSelectedProfile(SharedPreferences.Editor editor) {
        editor.remove(KEY_PROFILE_ID);
        editor.remove(KEY_PROFILE_NAME);
        editor.remove(KEY_PROFILE_AVATAR);
        editor.remove(KEY_PROFILE_IS_KIDS);
        editor.remove(KEY_PROFILE_MATURITY);
        editor.remove(KEY_PROFILE_PIN_PROTECTED);
        editor.remove(KEY_PROFILE_DEVICE_TRUSTED);
        StreamixProfileAccess.clear();
    }

    public static String getOrCreateDeviceId(Context context) {
        int userId = getUserId(context);

        if (userId <= 0) {
            return "";
        }

        String key = "device_id_user_" + userId;
        SharedPreferences store = devicePrefs(context);

        String existing = store.getString(key, "");

        if (existing != null && !existing.trim().isEmpty()) {
            return existing;
        }

        String created = UUID.randomUUID().toString();

        store.edit()
                .putString(key, created)
                .apply();

        return created;
    }

    public static String getDeviceName() {
        String manufacturer =
                android.os.Build.MANUFACTURER != null
                        ? android.os.Build.MANUFACTURER.trim()
                        : "";

        String model =
                android.os.Build.MODEL != null
                        ? android.os.Build.MODEL.trim()
                        : "";

        String result = (manufacturer + " " + model).trim();

        return result.isEmpty() ? "Android device" : result;
    }

    /**
     * Clears only the online bearer credential.
     *
     * This is used when the backend returns HTTP 401 because an access token
     * expired or was revoked. The account/profile identity is deliberately kept
     * so locally downloaded media remains attributable to the same viewer while
     * the device is offline.
     *
     * Explicit logout must continue to call clear(), which removes the complete
     * account session.
     */
    public static void clearAuthenticationToken(Context context) {
        prefs(context).edit()
                .remove(KEY_TOKEN)
                .apply();
        StreamixProfileAccess.clear();
    }

    public static void clear(Context context) {
        int userId = getUserId(context);
        StreamixProfileAccess.clear();
        if (userId > 0) {
            StreamixProfileCredentialStore.clearUser(context, userId);
        }
        prefs(context).edit().clear().apply();
    }
}
