package org.mayweb.streamix;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.mayweb.streamix.reels.ReelItem;
import org.mayweb.streamix.reels.ReelsFeedSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/**
 * Built-in Reels catalogue feed backed by the same TMDB client already used by Home.
 *
 * It deliberately fetches metadata only. ReelsActivity resolves the real trailer URL
 * lazily for the currently snapped item through StreamixAccountApiClient.getTrailer().
 * That keeps opening Reels fast and avoids resolving dozens of signed trailer URLs that
 * the viewer may never reach.
 */
public final class StreamixReelsFeedProvider implements ReelsFeedSource.Provider {

    private static final int REQUEST_COUNT = 5;
    private static final int MAX_REELS = 90;

    private final Object lock = new Object();

    private TmdbApiClient tmdbApi;
    private ReelsFeedSource.Callback callback;

    private ArrayList<Movie> trending = new ArrayList<Movie>();
    private ArrayList<Movie> nowPlaying = new ArrayList<Movie>();
    private ArrayList<Movie> popularMovies = new ArrayList<Movie>();
    private ArrayList<Movie> popularTv = new ArrayList<Movie>();
    private ArrayList<Movie> upcomingMovies = new ArrayList<Movie>();

    private int completedRequests = 0;
    private int failedRequests = 0;
    private boolean delivered = false;

    @Override
    public void loadInitial(Context context, ReelsFeedSource.Callback callback) {
        if (context == null || callback == null) {
            if (callback != null) {
                callback.onError("Unable to open the Reels catalogue.");
            }
            return;
        }

        this.callback = callback;
        this.tmdbApi = new TmdbApiClient(context.getApplicationContext());

        loadTrending();
        loadNowPlaying();
        loadPopularMovies();
        loadPopularTv();
        loadUpcoming();
    }

    private void loadTrending() {
        tmdbApi.getTrendingAll(new TmdbApiClient.Callback<ArrayList<Movie>>() {
            @Override
            public void onSuccess(ArrayList<Movie> movies) {
                trending = safeList(movies);
                finishRequest(false);
            }

            @Override
            public void onError(String error) {
                finishRequest(true);
            }
        });
    }

    private void loadNowPlaying() {
        tmdbApi.getNowPlayingMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
            @Override
            public void onSuccess(ArrayList<Movie> movies) {
                nowPlaying = safeList(movies);
                finishRequest(false);
            }

            @Override
            public void onError(String error) {
                finishRequest(true);
            }
        });
    }

    private void loadPopularMovies() {
        tmdbApi.getPopularMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
            @Override
            public void onSuccess(ArrayList<Movie> movies) {
                popularMovies = safeList(movies);
                finishRequest(false);
            }

            @Override
            public void onError(String error) {
                finishRequest(true);
            }
        });
    }

    private void loadPopularTv() {
        tmdbApi.getPopularTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
            @Override
            public void onSuccess(ArrayList<Movie> movies) {
                popularTv = safeList(movies);
                finishRequest(false);
            }

            @Override
            public void onError(String error) {
                finishRequest(true);
            }
        });
    }

    private void loadUpcoming() {
        tmdbApi.getUpcomingMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
            @Override
            public void onSuccess(ArrayList<Movie> movies) {
                upcomingMovies = safeList(movies);
                finishRequest(false);
            }

            @Override
            public void onError(String error) {
                finishRequest(true);
            }
        });
    }

    private ArrayList<Movie> safeList(@Nullable ArrayList<Movie> source) {
        return source != null ? source : new ArrayList<Movie>();
    }

    private void finishRequest(boolean failed) {
        boolean shouldDeliver = false;

        synchronized (lock) {
            if (delivered) {
                return;
            }

            completedRequests++;
            if (failed) {
                failedRequests++;
            }

            if (completedRequests >= REQUEST_COUNT) {
                delivered = true;
                shouldDeliver = true;
            }
        }

        if (!shouldDeliver) {
            return;
        }

        ArrayList<ReelItem> items = buildFeed();
        ReelsFeedSource.Callback target = callback;

        try {
            if (target != null) {
                if (items.isEmpty() && failedRequests >= REQUEST_COUNT) {
                    target.onError("Couldn\'t load movies and TV shows. Check your connection and try again.");
                } else {
                    target.onLoaded(items);
                }
            }
        } finally {
            shutdown();
        }
    }

    /**
     * Feed order:
     * 1. Trending is kept first because it already mixes movies + TV.
     * 2. Remaining shelves are round-robin interleaved so Reels does not become
     *    a long movie-only block before the first TV title appears.
     * 3. Duplicate TMDB identities are removed while insertion order is preserved.
     */
    private ArrayList<ReelItem> buildFeed() {
        LinkedHashMap<String, ReelItem> unique = new LinkedHashMap<String, ReelItem>();

        addAll(unique, trending, null);

        int index = 0;
        int max = Math.max(
                Math.max(nowPlaying.size(), popularMovies.size()),
                Math.max(popularTv.size(), upcomingMovies.size())
        );

        while (index < max && unique.size() < MAX_REELS) {
            addAt(unique, nowPlaying, index, "movie");
            addAt(unique, popularTv, index, "tv");
            addAt(unique, popularMovies, index, "movie");
            addAt(unique, upcomingMovies, index, "movie");
            index++;
        }

        ArrayList<ReelItem> output = new ArrayList<ReelItem>(unique.values());
        if (output.size() > MAX_REELS) {
            return new ArrayList<ReelItem>(output.subList(0, MAX_REELS));
        }
        return output;
    }

    private void addAll(LinkedHashMap<String, ReelItem> unique,
                        List<Movie> movies,
                        @Nullable String forcedType) {
        if (movies == null) {
            return;
        }

        for (Movie movie : movies) {
            if (unique.size() >= MAX_REELS) {
                return;
            }
            addMovie(unique, movie, forcedType);
        }
    }

    private void addAt(LinkedHashMap<String, ReelItem> unique,
                       List<Movie> movies,
                       int index,
                       String forcedType) {
        if (movies == null || index < 0 || index >= movies.size() || unique.size() >= MAX_REELS) {
            return;
        }
        addMovie(unique, movies.get(index), forcedType);
    }

    private void addMovie(LinkedHashMap<String, ReelItem> unique,
                          Movie movie,
                          @Nullable String forcedType) {
        if (movie == null || movie.getTmdbId() <= 0) {
            return;
        }

        String rawType = movie.getMediaType();
        if ("person".equalsIgnoreCase(safe(rawType))) {
            return;
        }

        String mediaType = !TextUtils.isEmpty(forcedType)
                ? forcedType
                : normalizeMediaType(rawType);

        String title = safe(movie.getTitle());
        String poster = safe(movie.getPosterUrl());
        String backdrop = safe(movie.getBackdropUrl());

        if (title.isEmpty()) {
            return;
        }

        // A Reel still has a visual fallback while its trailer URL is resolving.
        if (poster.isEmpty() && backdrop.isEmpty()) {
            return;
        }

        String key = mediaType + ":" + movie.getTmdbId();
        if (unique.containsKey(key)) {
            return;
        }

        ReelItem item = new ReelItem();
        item.id = key;
        item.tmdbId = movie.getTmdbId();
        item.mediaType = mediaType;
        item.title = title;
        item.overview = safe(movie.getOverview());
        item.posterUrl = poster;
        item.backdropUrl = backdrop;
        item.year = yearFromDate(movie.getReleaseDate());

        // Do not invent Netflix/cinema availability. The only guaranteed action here
        // is opening the title through Streamix itself.
        item.watchOptions.add(new ReelItem.WatchOption(
                ReelItem.WatchOption.TYPE_STREAMIX,
                null,
                null
        ).withBadge("In app"));

        unique.put(key, item);
    }

    private String normalizeMediaType(@Nullable String value) {
        String type = safe(value).toLowerCase(Locale.US);
        if ("tv".equals(type)
                || "series".equals(type)
                || "show".equals(type)
                || "tv_show".equals(type)
                || "tvshow".equals(type)) {
            return "tv";
        }
        return "movie";
    }

    private String yearFromDate(@Nullable String value) {
        String date = safe(value);
        if (date.length() >= 4) {
            String year = date.substring(0, 4);
            if (year.matches("\\d{4}")) {
                return year;
            }
        }
        return "";
    }

    private String safe(@Nullable String value) {
        return value == null ? "" : value.trim();
    }

    private void shutdown() {
        if (tmdbApi != null) {
            tmdbApi.shutdown();
            tmdbApi = null;
        }
        callback = null;
    }
}
