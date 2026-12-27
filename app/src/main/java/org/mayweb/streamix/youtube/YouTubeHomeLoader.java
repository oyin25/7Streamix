package org.mayweb.streamix.youtube;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.mayweb.streamix.Movie;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Loads the YouTube shelves for Home and the YouTube results for Search.
 * All callbacks are delivered on the main thread.
 */
public final class YouTubeHomeLoader {

    public interface ShelfCallback {
        void onShelf(YouTubeConfig.Shelf shelf, List<Movie> videos);
    }

    public interface SearchCallback {
        void onResult(List<Movie> videos);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3, new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "streamix-youtube");
            t.setDaemon(true);
            return t;
        }
    });

    private static final int CHANNEL_PER_SOURCE = 3;

    private YouTubeHomeLoader() {
    }

    // ------------------------------------------------------------------
    // Home
    // ------------------------------------------------------------------

    public static void loadShelves(Context context, final ShelfCallback callback) {
        if (context == null || callback == null) return;
        final Context app = context.getApplicationContext();

        YouTubeConfig.refreshRemoteAsync(app, org.mayweb.streamix.ApiConfig.STREAMIX_API_BASE_URL);

        for (final YouTubeConfig.Shelf shelf : YouTubeConfig.shelves(app)) {
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    final List<Movie> movies = buildShelf(app, shelf);
                    if (movies.isEmpty()) return;
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            callback.onShelf(shelf, movies);
                        }
                    });
                }
            });
        }
    }

    private static List<Movie> buildShelf(Context context, YouTubeConfig.Shelf shelf) {
        List<YouTubeVideo> merged;
        try {
            merged = shelf.channelsLatest ? channelsLatest(context, shelf) : fromQueries(context, shelf);
        } catch (Exception e) {
            merged = new ArrayList<YouTubeVideo>();
        }

        List<Movie> out = new ArrayList<Movie>();
        for (YouTubeVideo video : merged) out.add(video.toMovie());
        return out;
    }

    private static List<YouTubeVideo> fromQueries(Context context, YouTubeConfig.Shelf shelf) {
        List<List<YouTubeVideo>> lists = new ArrayList<List<YouTubeVideo>>();
        for (String query : shelf.queries) {
            try {
                lists.add(filter(YouTubeAddonClient.search(context, query, shelf.sort, 0), shelf.filterNoise));
            } catch (Exception ignored) {
            }
        }
        return YouTubeParser.interleave(lists, shelf.max);
    }

    /**
     * Newest uploads of each priority channel. The add-on has no "channel
     * uploads" catalog, so we search the channel name sorted by upload date and
     * keep only results whose channel really is that channel.
     */
    private static List<YouTubeVideo> channelsLatest(Context context, YouTubeConfig.Shelf shelf) {
        List<List<YouTubeVideo>> lists = new ArrayList<List<YouTubeVideo>>();

        for (YouTubeConfig.Channel channel : YouTubeConfig.priorityChannels(context)) {
            try {
                List<YouTubeVideo> found = YouTubeAddonClient.search(
                        context, channel.name + " full movie", YouTubeConfig.SORT_LATEST, 0);

                List<YouTubeVideo> mine = new ArrayList<YouTubeVideo>();
                for (YouTubeVideo video : filter(found, shelf.filterNoise)) {
                    boolean idMatch = !channel.id.isEmpty() && channel.id.equals(video.channelId);
                    if (idMatch || YouTubeParser.sameChannel(video.channelName, channel.name)) {
                        mine.add(video);
                        if (mine.size() >= CHANNEL_PER_SOURCE) break;
                    }
                }
                if (!mine.isEmpty()) lists.add(mine);
            } catch (Exception ignored) {
            }
        }
        return YouTubeParser.interleave(lists, shelf.max);
    }

    private static List<YouTubeVideo> filter(List<YouTubeVideo> in, boolean noise) {
        if (!noise) return in;
        List<YouTubeVideo> out = new ArrayList<YouTubeVideo>();
        for (YouTubeVideo video : in) {
            if (!YouTubeParser.isNoise(video.title)) out.add(video);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Search
    // ------------------------------------------------------------------

    public static void search(Context context, final String query, final SearchCallback callback) {
        if (context == null || callback == null) return;
        final Context app = context.getApplicationContext();

        POOL.execute(new Runnable() {
            @Override
            public void run() {
                final List<Movie> movies = new ArrayList<Movie>();
                try {
                    // Search keeps everything (no noise filter): the user asked for it.
                    for (YouTubeVideo video : YouTubeAddonClient.search(app, query, "", 0)) {
                        movies.add(video.toMovie());
                        if (movies.size() >= 40) break;
                    }
                } catch (Exception ignored) {
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        callback.onResult(movies);
                    }
                });
            }
        });
    }
}
