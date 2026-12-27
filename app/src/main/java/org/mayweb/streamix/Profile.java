package org.mayweb.streamix;

import android.graphics.Color;

import org.json.JSONObject;

/**
 * Production Streamix profile model.
 *
 * TYPE_PROFILE represents a real backend profile.
 * TYPE_ACTION represents the Add / Edit action tiles that share the grid.
 */
public class Profile {

    public static final int TYPE_PROFILE = 0;
    public static final int TYPE_ACTION = 1;

    public static final int ACTION_ADD = 0;
    public static final int ACTION_EDIT = 1;

    private final int viewType;

    // Real profile fields.
    private int id;
    private String name = "";
    private String avatarId = "";
    private String avatarUrl = "";
    private boolean primary;
    private boolean kids;
    private String maturityRating = "";
    private boolean pinProtected;
    private boolean currentDeviceTrusted;
    private String status = "active";

    // Action-tile fields.
    private int actionKind = -1;
    private int actionIconRes = 0;

    private Profile(int viewType) {
        this.viewType = viewType;
    }

    public static Profile fromJson(JSONObject object) {
        if (object == null) {
            return null;
        }

        int id = object.optInt(
                "id",
                object.optInt("profile_id", 0)
        );

        if (id <= 0) {
            return null;
        }

        Profile profile = new Profile(TYPE_PROFILE);
        profile.id = id;
        profile.name = clean(
                object.optString("name", "Profile")
        );
        if (profile.name.isEmpty()) {
            profile.name = "Profile";
        }

        profile.avatarId = clean(
                object.optString("avatar_id", "")
        );

        profile.avatarUrl = clean(
                object.optString(
                        "avatar_url",
                        object.optString(
                                "avatar",
                                object.optString("picture", "")
                        )
                )
        );

        profile.primary = readBoolean(
                object,
                "is_primary",
                false
        );

        profile.kids = readBoolean(
                object,
                "is_kids",
                readBoolean(object, "kids", false)
        );

        profile.maturityRating = clean(
                object.optString("maturity_rating", "")
        );

        profile.pinProtected = readBoolean(
                object,
                "is_pin_protected",
                false
        );

        profile.currentDeviceTrusted = readBoolean(
                object,
                "current_device_trusted",
                false
        );

        profile.status = clean(
                object.optString("status", "active")
        );

        return profile;
    }

    public static Profile createAction(
            int actionKind,
            String label,
            int iconRes
    ) {
        Profile profile = new Profile(TYPE_ACTION);
        profile.name = label != null ? label : "";
        profile.actionKind = actionKind;
        profile.actionIconRes = iconRes;
        return profile;
    }

    public JSONObject toJson() {
        JSONObject object = new JSONObject();

        try {
            object.put("id", id);
            object.put("name", name);
            object.put(
                    "avatar_id",
                    avatarId.isEmpty()
                            ? JSONObject.NULL
                            : avatarId
            );
            object.put(
                    "avatar_url",
                    avatarUrl.isEmpty()
                            ? JSONObject.NULL
                            : avatarUrl
            );
            object.put("is_primary", primary);
            object.put("is_kids", kids);
            object.put(
                    "maturity_rating",
                    maturityRating.isEmpty()
                            ? JSONObject.NULL
                            : maturityRating
            );
            object.put("is_pin_protected", pinProtected);
            object.put("current_device_trusted", currentDeviceTrusted);
            object.put("status", status);
        } catch (Exception ignored) {
        }

        return object;
    }

    public int getViewType() {
        return viewType;
    }

    public boolean isRealProfile() {
        return viewType == TYPE_PROFILE;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getAvatarId() {
        return avatarId;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public boolean isPrimary() {
        return primary;
    }

    public boolean isKids() {
        return kids;
    }

    public String getMaturityRating() {
        return maturityRating;
    }

    public boolean isPinProtected() {
        return pinProtected;
    }

    public boolean isCurrentDeviceTrusted() {
        return currentDeviceTrusted;
    }

    public String getStatus() {
        return status;
    }

    public int getActionKind() {
        return actionKind;
    }

    public int getActionIconRes() {
        return actionIconRes;
    }

    /**
     * Stable fallback color for profiles without an uploaded avatar.
     * No test-project R.color dependency is required.
     */
    public int getFallbackAvatarColor() {
        final int[] palette = new int[] {
                Color.rgb(77, 127, 247),   // blue
                Color.rgb(210, 235, 46),   // chartreuse
                Color.rgb(164, 92, 246),   // violet
                Color.rgb(255, 111, 97),   // coral
                Color.rgb(39, 190, 160)    // teal
        };

        int seed = id;

        if (seed <= 0 && name != null) {
            seed = name.hashCode();
        }

        if (seed == Integer.MIN_VALUE) {
            seed = 0;
        }

        return palette[
                Math.abs(seed) % palette.length
        ];
    }

    public JSONObject buildUpdatePayload(
            String newName,
            boolean newKids,
            String newMaturityRating
    ) {
        JSONObject body = new JSONObject();

        try {
            body.put(
                    "name",
                    clean(newName)
            );

            body.put(
                    "avatar_id",
                    avatarId.isEmpty()
                            ? JSONObject.NULL
                            : avatarId
            );

            body.put(
                    "avatar_url",
                    avatarUrl.isEmpty()
                            ? JSONObject.NULL
                            : avatarUrl
            );

            body.put(
                    "is_kids",
                    newKids
            );

            body.put(
                    "maturity_rating",
                    newKids
                            && !clean(newMaturityRating).isEmpty()
                            ? clean(newMaturityRating)
                            : JSONObject.NULL
            );
        } catch (Exception ignored) {
        }

        return body;
    }

    private static boolean readBoolean(
            JSONObject object,
            String key,
            boolean fallback
    ) {
        if (object == null || !object.has(key)) {
            return fallback;
        }

        Object value = object.opt(key);

        if (value instanceof Boolean) {
            return (Boolean) value;
        }

        if (value instanceof Number) {
            return ((Number) value).intValue() != 0;
        }

        if (value != null) {
            String text = String.valueOf(value).trim();

            if ("1".equals(text)) {
                return true;
            }

            if ("0".equals(text)) {
                return false;
            }

            if ("true".equalsIgnoreCase(text)) {
                return true;
            }

            if ("false".equalsIgnoreCase(text)) {
                return false;
            }
        }

        return fallback;
    }

    private static String clean(String value) {
        if (value == null) {
            return "";
        }

        String cleaned = value.trim();

        if ("null".equalsIgnoreCase(cleaned)) {
            return "";
        }

        return cleaned;
    }
}
