package org.mayweb.streamix;

import org.json.JSONObject;

public class SocialAuthor {

    public int profileId;
    public String name;
    public String avatarUrl;
    public boolean isRequestingProfile;

    public SocialAuthor(
            int profileId,
            String name,
            String avatarUrl,
            boolean isRequestingProfile
    ) {
        this.profileId = profileId;
        this.name = clean(name);
        this.avatarUrl = clean(avatarUrl);
        this.isRequestingProfile = isRequestingProfile;
    }

    public static SocialAuthor fromJson(
            JSONObject object
    ) {
        if (object == null) {
            return new SocialAuthor(
                    0,
                    "Streamix User",
                    "",
                    false
            );
        }

        return new SocialAuthor(
                object.optInt("profile_id", 0),
                object.optString("name", "Streamix User"),
                object.optString("avatar_url", ""),
                object.optBoolean(
                        "is_requesting_profile",
                        false
                )
        );
    }

    private static String clean(
            String value
    ) {
        if (value == null) {
            return "";
        }

        String result = value.trim();

        if (
                "null".equalsIgnoreCase(result)
                        || "undefined".equalsIgnoreCase(result)
        ) {
            return "";
        }

        return result;
    }
}
