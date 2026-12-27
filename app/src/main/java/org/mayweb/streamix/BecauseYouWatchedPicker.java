package org.mayweb.streamix;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pure rules behind "Because you watched" (no Android imports, so they can be tested). */
final class BecauseYouWatchedPicker {

    static final int MAX_PICKS = 5;
    static final int MIN_PICKS = 3;

    static final class Watched {
        final int id;
        final String type, title;
        final int savedSeconds, durationSeconds;
        final boolean completed, dismissed;

        Watched(int id, String type, String title, int savedSeconds, int durationSeconds,
                boolean completed, boolean dismissed) {
            this.id = id;
            this.type = type;
            this.title = title;
            this.savedSeconds = savedSeconds;
            this.durationSeconds = durationSeconds;
            this.completed = completed;
            this.dismissed = dismissed;
        }

        /** Finished, or watched for 10 minutes or a quarter of its length. */
        boolean counts() {
            if (dismissed || id <= 0) return false;
            return completed || savedSeconds >= 600
                    || (durationSeconds > 0 && savedSeconds * 4L >= durationSeconds);
        }
    }

    static String key(String type, int id) {
        return ("tv".equalsIgnoreCase(type) ? "tv_" : "movie_") + id;
    }

    /** Newest titles that count, one per film or show. */
    static List<Watched> seeds(List<Watched> newestFirst, int max) {
        List<Watched> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Watched w : newestFirst) {
            if (out.size() == max) break;
            if (w.counts() && seen.add(key(w.type, w.id))) out.add(w);
        }
        return out;
    }

    /** Unseen, released titles with artwork; those with a backdrop come first. */
    static ArrayList<Movie> pick(List<Movie> recommendations, Set<String> seen, String today) {
        ArrayList<Movie> wide = new ArrayList<>();
        ArrayList<Movie> tall = new ArrayList<>();
        Set<String> used = new HashSet<>(seen);
        for (Movie m : recommendations) {
            if (m == null || m.getTmdbId() <= 0) continue;
            if (!"movie".equalsIgnoreCase(m.getMediaType()) && !"tv".equalsIgnoreCase(m.getMediaType())) continue;
            String date = m.getReleaseDate();
            if (date != null && date.length() == 10 && date.compareTo(today) > 0) continue;
            boolean backdrop = has(m.getBackdropUrl());
            if (!backdrop && !has(m.getPosterUrl())) continue;
            if (!used.add(key(m.getMediaType(), m.getTmdbId()))) continue;
            (backdrop ? wide : tall).add(m);
        }
        wide.addAll(tall);
        return new ArrayList<>(wide.subList(0, Math.min(MAX_PICKS, wide.size())));
    }

    /**
     * Takes turns between the titles watched (newest first).
     * Each entry is {which list, position in it}.
     */
    static List<int[]> mix(List<? extends List<Movie>> lists) {
        List<int[]> out = new ArrayList<>();
        Set<String> used = new HashSet<>();
        int[] next = new int[lists.size()];
        boolean added = true;
        while (added && out.size() < MAX_PICKS) {
            added = false;
            for (int i = 0; i < lists.size() && out.size() < MAX_PICKS; i++) {
                List<Movie> list = lists.get(i);
                while (next[i] < list.size()) {
                    int at = next[i]++;
                    Movie m = list.get(at);
                    if (used.add(key(m.getMediaType(), m.getTmdbId()))) {
                        out.add(new int[]{i, at});
                        added = true;
                        break;
                    }
                }
            }
        }
        return out;
    }

    static boolean has(String url) {
        return url != null && !url.trim().isEmpty() && !"null".equals(url);
    }
}
