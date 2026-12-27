package org.mayweb.streamix.reels;

import android.content.Context;

import androidx.annotation.Nullable;

import org.mayweb.streamix.StreamixReelsFeedProvider;

import java.util.List;

/**
 * Feed bridge used by ReelsActivity.
 *
 * By default this uses StreamixReelsFeedProvider, which mirrors the catalogue sources
 * already used by HomeFragmentActivity (Trending, Now Playing, Popular Movies,
 * Popular TV and Upcoming). You can still install a custom provider later without
 * changing ReelsActivity.
 */
public final class ReelsFeedSource {

    public interface Callback {
        void onLoaded(@Nullable List<ReelItem> items);
        void onError(@Nullable String message);
    }

    public interface Provider {
        void loadInitial(Context context, Callback callback);
    }

    private static volatile Provider customProvider;

    private ReelsFeedSource() {
    }

    public static void install(@Nullable Provider value) {
        customProvider = value;
    }

    public static boolean hasProvider() {
        // A built-in Streamix provider is always available now.
        return true;
    }

    public static void loadInitial(Context context, Callback callback) {
        Provider current = customProvider;
        if (current == null) {
            current = new StreamixReelsFeedProvider();
        }
        current.loadInitial(context, callback);
    }
}
