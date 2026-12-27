package org.mayweb.streamix.youtube;

import android.content.Context;

import org.mayweb.streamix.ContinueWatchingItem;

import java.util.ArrayList;
import java.util.List;

/** Turns local YouTube history into Continue Watching cards and merges them in. */
public final class YouTubeContinueWatching {

    public static final String MEDIA_TYPE = "youtube";

    private YouTubeContinueWatching() {
    }

    /**
     * Continue Watching rows are keyed by a positive int id. YouTube ids are
     * strings, so each video gets a stable synthetic id far above any TMDb id.
     */
    public static int syntheticId(String videoId) {
        int hash = videoId == null ? 0 : videoId.hashCode();
        return 1_000_000_000 + (hash & 0x3FFFFFFF) % 1_000_000_000;
    }

    public static ContinueWatchingItem toItem(YouTubeResume.Entry entry) {
        ContinueWatchingItem item = new ContinueWatchingItem(
                syntheticId(entry.videoId),
                MEDIA_TYPE,
                entry.title,
                entry.posterUrl,
                entry.posterUrl,
                (int) Math.min(Integer.MAX_VALUE, entry.positionSeconds),
                (int) Math.min(Integer.MAX_VALUE, entry.durationSeconds));
        item.watchedAt = entry.watchedAt;
        item.youtubeVideoId = entry.videoId;
        item.youtubeChannel = entry.channel;
        return item;
    }

    /**
     * Returns a new list: the given Continue Watching items plus the YouTube
     * ones, each YouTube card placed by its watch time (newest first). Items
     * without a watch time are treated as older than any YouTube card.
     */
    public static ArrayList<ContinueWatchingItem> merge(
            Context context,
            ArrayList<ContinueWatchingItem> items) {

        ArrayList<ContinueWatchingItem> merged = new ArrayList<ContinueWatchingItem>();
        if (items != null) merged.addAll(items);
        if (context == null) return merged;

        List<YouTubeResume.Entry> history = YouTubeResume.list(context);
        for (YouTubeResume.Entry entry : history) {
            ContinueWatchingItem card = toItem(entry);

            int index = merged.size();
            for (int i = 0; i < merged.size(); i++) {
                ContinueWatchingItem other = merged.get(i);
                if (other != null && other.watchedAt < card.watchedAt) {
                    index = i;
                    break;
                }
            }
            merged.add(index, card);
        }
        return merged;
    }
}
