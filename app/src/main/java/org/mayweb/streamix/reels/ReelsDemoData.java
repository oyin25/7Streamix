package org.mayweb.streamix.reels;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Optional test data only. ReelsFragment.DEMO_MODE is false by default.
 * These are Google's public sample videos, not real Streamix movie trailers.
 */
final class ReelsDemoData {

    private static final String BASE =
            "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/";

    private ReelsDemoData() {
    }

    static List<ReelItem> create() {
        List<ReelItem> list = new ArrayList<>();

        list.add(make("sintel", "Sintel",
                "A lone warrior searches a harsh, frozen world for the dragon she once called a friend.",
                "Sintel", "2010", 15, "PG", 7.4f, 12400,
                "Fantasy", "Adventure", "Animation"));

        list.add(make("tears-of-steel", "Tears of Steel",
                "In a broken future Amsterdam, a group of fighters tries to save the world from an army of robots.",
                "TearsOfSteel", "2012", 12, "PG-13", 6.8f, 3200000,
                "Sci-Fi", "Action"));

        list.add(make("big-buck-bunny", "Big Buck Bunny",
                "A giant rabbit with a heart bigger than himself loses patience with three bullying rodents.",
                "BigBuckBunny", "2008", 10, "G", 7.1f, 950,
                "Comedy", "Family", "Animation"));

        return list;
    }

    private static ReelItem make(String id,
                                 String title,
                                 String overview,
                                 String file,
                                 String year,
                                 int minutes,
                                 String age,
                                 float rating,
                                 int likes,
                                 String... genres) {
        ReelItem item = new ReelItem();
        item.id = id;
        item.title = title;
        item.overview = overview;
        item.posterUrl = BASE + "images/" + file + ".jpg";
        item.trailerUrl = BASE + file + ".mp4";
        item.year = year;
        item.runtimeMinutes = minutes;
        item.ageRating = age;
        item.rating = rating;
        item.likeCount = likes;
        item.genres = new ArrayList<>(Arrays.asList(genres));

        item.watchOptions.add(new ReelItem.WatchOption(
                ReelItem.WatchOption.TYPE_STREAMIX,
                null,
                null).withBadge("In app"));

        return item;
    }
}
