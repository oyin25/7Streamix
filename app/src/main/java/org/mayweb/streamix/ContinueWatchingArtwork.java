package org.mayweb.streamix;

import android.content.Context;

/** Looks up artwork for Continue Watching cards that were saved without it. */
final class ContinueWatchingArtwork {

    private static TmdbApiClient api;

    interface Listener {
        /** The item now carries new artwork. Called on the main thread. */
        void onFound();
    }

    static void find(Context context, final ContinueWatchingItem item, final Listener listener) {
        final Context app = context.getApplicationContext();
        // YouTube ids are not TMDB ids.
        if (item.mediaId <= 0 || "youtube".equalsIgnoreCase(item.mediaType)) return;
        if (api == null) api = new TmdbApiClient(app);
        api.getMediaDetails((int) item.mediaId, item.isEpisode() ? "tv" : item.mediaType,
                new TmdbApiClient.Callback<MediaDetails>() {
                    @Override
                    public void onSuccess(MediaDetails details) {
                        if (details == null) return;
                        String poster = BecauseYouWatchedPicker.has(details.posterUrl) ? details.posterUrl : "";
                        String backdrop = BecauseYouWatchedPicker.has(details.backdropUrl) ? details.backdropUrl : "";
                        if (poster.isEmpty() && backdrop.isEmpty()) return;
                        if (!poster.isEmpty()) item.posterUrl = poster;
                        if (!backdrop.isEmpty()) item.backdropUrl = backdrop;
                        ContinueWatchingStore.saveArtwork(app, item, poster, backdrop);
                        listener.onFound();
                    }

                    @Override
                    public void onError(String error) {
                        // The placeholder stays; the next bind tries again.
                    }
                });
    }
}
