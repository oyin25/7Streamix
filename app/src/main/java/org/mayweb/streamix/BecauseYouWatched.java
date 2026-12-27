package org.mayweb.streamix;

import android.content.Context;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Turns this profile's watch history into up to five suggestions. */
final class BecauseYouWatched {

    /** How many recent titles are mixed together. */
    private static final int SOURCES = 3;

    static final class Result {
        final ArrayList<Movie> picks = new ArrayList<>();
        /** For each pick, the title that led to it. */
        final ArrayList<String> reasons = new ArrayList<>();

        String reasonFor(Movie movie) {
            for (int i = 0; i < picks.size(); i++) {
                if (picks.get(i).getTmdbId() == movie.getTmdbId()
                        && picks.get(i).getMediaType().equals(movie.getMediaType())) return reasons.get(i);
            }
            return null;
        }
    }

    interface Listener {
        /** null when there is nothing to suggest. Always called on the main thread. */
        void onResult(Result result);
    }

    static void load(Context context, TmdbApiClient api, Listener listener) {
        if (!StreamixSession.isLoggedIn(context)) {
            listener.onResult(null);
            return;
        }
        List<BecauseYouWatchedPicker.Watched> history = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ContinueWatchingStore.Snapshot s : ContinueWatchingStore.history(context)) {
            String title = s.isEpisode() && !s.showTitle.isEmpty() ? s.showTitle : s.title;
            history.add(new BecauseYouWatchedPicker.Watched(s.mediaId, s.mediaType, title,
                    s.savedSeconds, s.durationSeconds, s.completed, s.dismissed));
            seen.add(BecauseYouWatchedPicker.key(s.mediaType, s.mediaId));
        }
        attempt(api, BecauseYouWatchedPicker.seeds(history, 5), 0, seen,
                new ArrayList<ArrayList<Movie>>(), new ArrayList<String>(), listener);
    }

    /** Gathers suggestions for three recent titles, skipping any that have none. */
    private static void attempt(final TmdbApiClient api, final List<BecauseYouWatchedPicker.Watched> seeds,
                                final int index, final Set<String> seen,
                                final List<ArrayList<Movie>> lists, final List<String> titles,
                                final Listener listener) {
        if (index >= seeds.size() || lists.size() == SOURCES) {
            Result result = new Result();
            for (int[] at : BecauseYouWatchedPicker.mix(lists)) {
                result.picks.add(lists.get(at[0]).get(at[1]));
                result.reasons.add(titles.get(at[0]));
            }
            listener.onResult(result.picks.size() >= BecauseYouWatchedPicker.MIN_PICKS ? result : null);
            return;
        }
        final BecauseYouWatchedPicker.Watched seed = seeds.get(index);
        api.getMediaDetails(seed.id, seed.type, new TmdbApiClient.Callback<MediaDetails>() {
            @Override
            public void onSuccess(MediaDetails details) {
                if (details != null) {
                    String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
                    ArrayList<Movie> picks = BecauseYouWatchedPicker.pick(details.recommendations, seen, today);
                    String title = details.title != null && !details.title.trim().isEmpty()
                            ? details.title.trim() : seed.title;
                    if (!picks.isEmpty() && !title.isEmpty()) {
                        lists.add(picks);
                        titles.add(title);
                    }
                }
                attempt(api, seeds, index + 1, seen, lists, titles, listener);
            }

            @Override
            public void onError(String error) {
                attempt(api, seeds, index + 1, seen, lists, titles, listener);
            }
        });
    }
}
