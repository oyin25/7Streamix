package org.mayweb.streamix;

import org.json.JSONObject;

public class CommunityMedia {

    public String mediaType;
    public int tmdbId;
    public String title;
    public String posterUrl;
    public String backdropUrl;
    public String releaseDate;

    public static CommunityMedia fromJson(
            JSONObject object
    ) {
        if (object == null) {
            return null;
        }

        CommunityMedia media =
                new CommunityMedia();

        media.mediaType =
                clean(
                        object.optString(
                                "media_type",
                                "movie"
                        )
                );

        media.tmdbId =
                object.optInt(
                        "tmdb_id",
                        0
                );

        media.title =
                clean(
                        object.optString(
                                "title",
                                ""
                        )
                );

        media.posterUrl =
                clean(
                        object.optString(
                                "poster_url",
                                ""
                        )
                );

        media.backdropUrl =
                clean(
                        object.optString(
                                "backdrop_url",
                                ""
                        )
                );

        media.releaseDate =
                clean(
                        object.optString(
                                "release_date",
                                ""
                        )
                );

        return media;
    }

    public String bestArtwork() {
        if (
                backdropUrl != null
                        && !backdropUrl.isEmpty()
        ) {
            return backdropUrl;
        }

        return posterUrl != null
                ? posterUrl
                : "";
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
