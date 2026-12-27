package org.mayweb.streamix.live;

import android.app.Activity;
import android.content.Intent;
import android.widget.Toast;

import org.json.JSONArray;

/** One-tap play for a Sport event, used by surfaces other than the Sport page. */
public final class SportPlayback {

    private SportPlayback() {
    }

    /**
     * Finds the best stream and starts the player. {@code onFinished} runs on
     * the main thread once the lookup is over (played, failed or no stream).
     */
    public static SportStreams.Handle start(
            final Activity activity,
            final SportEvent event,
            final Runnable onFinished) {

        return SportStreams.resolve(
                activity,
                event,
                new SportStreams.Callback() {
                    @Override
                    public void onResult(SportStreams.Result result) {
                        if (onFinished != null) onFinished.run();
                        if (activity.isFinishing()) return;

                        if (result.hasStreams()) {
                            launch(activity, event, result);
                        } else {
                            Toast.makeText(
                                    activity,
                                    messageFor(event, result),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private static void launch(
            Activity activity,
            SportEvent event,
            SportStreams.Result result) {

        JSONArray candidates = new JSONArray();
        for (SportStreams.Candidate candidate : result.candidates) {
            candidates.put(candidate.toJson());
        }

        String subtitle = event.league.isEmpty() ? event.sport : event.league;
        boolean liveLike = event.state == SportEvent.State.LIVE
                || event.state == SportEvent.State.CHANNEL;

        Intent intent = new Intent(activity, LiveStreamPlayerActivity.class);
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_EVENT_KEY, event.key);
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_CANDIDATES_JSON, candidates.toString());
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_TITLE, event.title);
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_SUBTITLE, subtitle);
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_IS_LIVE, liveLike);
        activity.startActivity(intent);
    }

    static String messageFor(SportEvent event, SportStreams.Result result) {
        if (result.unreachable) {
            return result.message.isEmpty()
                    ? "Couldn\u2019t reach your sports add-ons."
                    : result.message;
        }
        if (result.torrentOnly) {
            return "This source only offers torrent links, which can\u2019t play as a live stream.";
        }
        if (result.externalOnly) {
            return "This source opens in another app and isn\u2019t supported here.";
        }
        if (event.state == SportEvent.State.UPCOMING) {
            return "This match hasn\u2019t started yet.";
        }
        return "No working stream yet. Try again in a moment.";
    }
}
