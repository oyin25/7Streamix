package org.mayweb.streamix;

import org.json.JSONObject;

public class CommunityComment {

    public long id;
    public long parentCommentId;
    public long rootCommentId;
    public long postId;

    public String body;
    public String status;

    public boolean deleted;
    public boolean edited;

    public int replyCount;
    public int depth = 0;

    public String createdAt;
    public String updatedAt;
    public String editedAt;

    public SocialAuthor author;

    public static CommunityComment fromJson(
            JSONObject object
    ) {
        if (object == null) {
            return null;
        }

        CommunityComment item =
                new CommunityComment();

        item.id =
                object.optLong(
                        "id",
                        0L
                );

        item.parentCommentId =
                object.isNull(
                        "parent_comment_id"
                )
                        ? 0L
                        : object.optLong(
                        "parent_comment_id",
                        0L
                );

        item.rootCommentId =
                object.isNull(
                        "root_comment_id"
                )
                        ? 0L
                        : object.optLong(
                        "root_comment_id",
                        0L
                );

        item.postId =
                object.optLong(
                        "post_id",
                        0L
                );

        item.body =
                clean(
                        object.optString(
                                "body",
                                ""
                        )
                );

        item.status =
                clean(
                        object.optString(
                                "status",
                                "active"
                        )
                );

        item.deleted =
                object.optBoolean(
                        "is_deleted",
                        false
                );

        item.edited =
                object.optBoolean(
                        "is_edited",
                        false
                );

        item.replyCount =
                Math.max(
                        0,
                        object.optInt(
                                "reply_count",
                                0
                        )
                );

        item.createdAt =
                clean(
                        object.optString(
                                "created_at",
                                ""
                        )
                );

        item.updatedAt =
                clean(
                        object.optString(
                                "updated_at",
                                ""
                        )
                );

        item.editedAt =
                clean(
                        object.optString(
                                "edited_at",
                                ""
                        )
                );

        item.author =
                SocialAuthor.fromJson(
                        object.optJSONObject(
                                "author"
                        )
                );

        return item;
    }

    public boolean isOwnComment() {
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
