package org.mayweb.streamix;

import org.json.JSONObject;

public class CommunityPost {

    public long id;
    public String body;
    public String status;
    public boolean deleted;
    public boolean edited;
    public int commentCount;

    public SocialAuthor author;
    public CommunityMedia media;

    public String createdAt;
    public String updatedAt;
    public String editedAt;

    public static CommunityPost fromJson(
            JSONObject object
    ) {
        if (object == null) {
            return null;
        }

        CommunityPost post =
                new CommunityPost();

        post.id =
                object.optLong(
                        "id",
                        0L
                );

        post.body =
                clean(
                        object.optString(
                                "body",
                                ""
                        )
                );

        post.status =
                clean(
                        object.optString(
                                "status",
                                "active"
                        )
                );

        post.deleted =
                object.optBoolean(
                        "is_deleted",
                        false
                );

        post.edited =
                object.optBoolean(
                        "is_edited",
                        false
                );

        post.commentCount =
                Math.max(
                        0,
                        object.optInt(
                                "comment_count",
                                0
                        )
                );

        post.author =
                SocialAuthor.fromJson(
                        object.optJSONObject(
                                "author"
                        )
                );

        post.media =
                CommunityMedia.fromJson(
                        object.optJSONObject(
                                "media"
                        )
                );

        post.createdAt =
                clean(
                        object.optString(
                                "created_at",
                                ""
                        )
                );

        post.updatedAt =
                clean(
                        object.optString(
                                "updated_at",
                                ""
                        )
                );

        post.editedAt =
                clean(
                        object.optString(
                                "edited_at",
                                ""
                        )
                );

        return post;
    }

    public boolean isOwnPost() {
        return author != null
                && author.isRequestingProfile;
    }

    private static String clean(
            String value
    ) {
        if (value == null) {
            return "";
        }

        String result =
                value.trim();

        if (
                "null".equalsIgnoreCase(result)
                        || "undefined".equalsIgnoreCase(result)
        ) {
            return "";
        }

        return result;
    }
}
