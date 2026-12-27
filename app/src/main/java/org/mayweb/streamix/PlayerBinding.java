package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.media3.ui.PlayerView;

/**
 * Manual lightweight binding for player.xml.
 *
 * Sketchware did not generate PlayerBinding after the player layout was split
 * into mobile and television resource variants. This class intentionally does
 * not depend on Android ViewBinding generation; it inflates R.layout.player
 * normally, so Android still selects the correct qualified resource
 * (layout/player.xml on mobile, layout-television/player.xml on TV).
 */
public final class PlayerBinding {

    private final FrameLayout root;
    private final boolean classic;

    public final FrameLayout playerRoot;
    public final FrameLayout controllerOverlay;
    public final FrameLayout playerContainer;

    public final PlayerView playerView;

    public final View gestureSurface;
    public final View globalScrim;
    public final View topScrim;
    public final View bottomScrim;

    public final LinearLayout topControls;
    public final LinearLayout bottomControls;
    public final LinearLayout centerControls;
    public final LinearLayout linear30;

    public final ImageView backButton;
    public final ImageView lockButton;
    public final ImageView resizeButton;
    public final ImageView rewindButton;
    public final ImageView playPauseButton;
    public final ImageView forwardButton;
    public final ImageView previousEpisodeButton;
    public final ImageView nextEpisodeButton;

    public final TextView videoTitle;
    public final TextView videoMetadata;
    public final TextView currentTime;
    public final TextView totalTime;

    public final LinearLayout speedButton;
    public final LinearLayout subtitleButton;
    public final LinearLayout audioButton;
    public final LinearLayout qualityButton;
    public final LinearLayout seriesButton;
    public final LinearLayout castButton;

    public final TextView speedValue;
    public final TextView subtitleValue;
    public final TextView audioValue;
    public final TextView qualityValue;
    public final TextView seriesValue;

    public final MpvExSeekBar videoSeekbar;

    public final LinearLayout bufferingContainer;
    public final TextView bufferingText;

    public final LinearLayout doubleTapLeft;
    public final LinearLayout doubleTapRight;

    public final LinearLayout gestureIndicator;
    public final ImageView gestureIndicatorIcon;
    public final TextView gestureIndicatorValue;
    public final TextView gestureIndicatorLabel;

    private PlayerBinding(View rootView, boolean classic) {
        this.classic = classic;
        if (!(rootView instanceof FrameLayout)) {
            throw new IllegalStateException("player.xml root must be FrameLayout");
        }

        root = (FrameLayout) rootView;

        playerRoot = require(rootView, R.id.player_root, FrameLayout.class);
        playerContainer = require(rootView, R.id.player_container, FrameLayout.class);
        playerView = require(rootView, R.id.player_view, PlayerView.class);

        gestureSurface = require(rootView, R.id.gesture_surface, View.class);

        controllerOverlay = require(rootView, R.id.controller_overlay, FrameLayout.class);
        globalScrim = require(rootView, R.id.global_scrim, View.class);
        topScrim = require(rootView, R.id.top_scrim, View.class);
        bottomScrim = require(rootView, R.id.bottom_scrim, View.class);

        topControls = require(rootView, R.id.top_controls, LinearLayout.class);
        bottomControls = require(rootView, R.id.bottom_controls, LinearLayout.class);
        centerControls = require(rootView, R.id.center_controls, LinearLayout.class);
        linear30 = require(rootView, R.id.linear30, LinearLayout.class);

        backButton = require(rootView, R.id.back_button, ImageView.class);
        lockButton = require(rootView, R.id.lock_button, ImageView.class);
        resizeButton = require(rootView, R.id.resize_button, ImageView.class);
        rewindButton = require(rootView, R.id.rewind_button, ImageView.class);
        playPauseButton = require(rootView, R.id.play_pause_button, ImageView.class);
        forwardButton = require(rootView, R.id.forward_button, ImageView.class);
        previousEpisodeButton = require(rootView, R.id.previous_episode_button, ImageView.class);
        nextEpisodeButton = require(rootView, R.id.next_episode_button, ImageView.class);

        videoTitle = require(rootView, R.id.video_title, TextView.class);
        videoMetadata = require(rootView, R.id.video_metadata, TextView.class);
        currentTime = require(rootView, R.id.current_time, TextView.class);
        totalTime = require(rootView, R.id.total_time, TextView.class);

        speedButton = require(rootView, R.id.speed_button, LinearLayout.class);
        subtitleButton = require(rootView, R.id.subtitle_button, LinearLayout.class);
        audioButton = require(rootView, R.id.audio_button, LinearLayout.class);
        qualityButton = require(rootView, R.id.quality_button, LinearLayout.class);
        seriesButton = require(rootView, R.id.series_button, LinearLayout.class);
        castButton = require(rootView, R.id.cast_button, LinearLayout.class);

        speedValue = require(rootView, R.id.speed_value, TextView.class);
        subtitleValue = require(rootView, R.id.subtitle_value, TextView.class);
        audioValue = require(rootView, R.id.audio_value, TextView.class);
        qualityValue = require(rootView, R.id.quality_value, TextView.class);
        seriesValue = require(rootView, R.id.series_value, TextView.class);

        videoSeekbar = require(rootView, R.id.video_seekbar, MpvExSeekBar.class);

        bufferingContainer = require(rootView, R.id.buffering_container, LinearLayout.class);
        bufferingText = require(rootView, R.id.buffering_text, TextView.class);

        doubleTapLeft = require(rootView, R.id.double_tap_left, LinearLayout.class);
        doubleTapRight = require(rootView, R.id.double_tap_right, LinearLayout.class);

        gestureIndicator = require(rootView, R.id.gesture_indicator, LinearLayout.class);
        gestureIndicatorIcon = require(rootView, R.id.gesture_indicator_icon, ImageView.class);
        gestureIndicatorValue = require(rootView, R.id.gesture_indicator_value, TextView.class);
        gestureIndicatorLabel = require(rootView, R.id.gesture_indicator_label, TextView.class);
    }

    public FrameLayout getRoot() {
        return root;
    }

    /** True when the Classic mobile layout (layout/player_classic.xml) is the one on screen. */
    public boolean isClassic() {
        return classic;
    }

    /**
     * Layout resource name for a style. Add new styles here. Android TV never calls this with
     * classic = true; it keeps the television layout.
     */
    private static String layoutNameFor(boolean classic) {
        return classic ? "player_classic" : null;
    }

    /**
     * Inflates the requested style. If the classic layout is missing from the project, or it is
     * missing a view the code needs, this quietly falls back to the standard player layout.
     */
    public static PlayerBinding inflate(LayoutInflater inflater, boolean classic) {
        if (inflater == null) {
            throw new IllegalArgumentException("LayoutInflater is null");
        }

        if (classic) {
            try {
                String name = layoutNameFor(true);
                int layoutId = inflater.getContext().getResources().getIdentifier(
                        name, "layout", inflater.getContext().getPackageName());
                if (layoutId != 0) {
                    View rootView = inflater.inflate(layoutId, null, false);
                    return new PlayerBinding(rootView, true);
                }
            } catch (RuntimeException ignored) {
                // fall through to the standard layout
            }
        }

        return inflate(inflater);
    }

    public static PlayerBinding inflate(LayoutInflater inflater) {
        if (inflater == null) {
            throw new IllegalArgumentException("LayoutInflater is null");
        }

        View rootView = inflater.inflate(R.layout.player, null, false);
        return new PlayerBinding(rootView, false);
    }

    public static PlayerBinding inflate(
            LayoutInflater inflater,
            ViewGroup parent,
            boolean attachToParent
    ) {
        if (inflater == null) {
            throw new IllegalArgumentException("LayoutInflater is null");
        }

        View rootView = inflater.inflate(R.layout.player, parent, attachToParent);
        return new PlayerBinding(rootView, false);
    }

    public static PlayerBinding bind(View rootView) {
        if (rootView == null) {
            throw new IllegalArgumentException("Root view is null");
        }

        return new PlayerBinding(rootView, false);
    }

    private static <T extends View> T require(
            View rootView,
            int id,
            Class<T> type
    ) {
        View view = rootView.findViewById(id);

        if (view == null) {
            throw new IllegalStateException(
                    "Missing required player view: "
                            + rootView.getResources().getResourceEntryName(id)
            );
        }

        if (!type.isInstance(view)) {
            throw new IllegalStateException(
                    "Wrong type for player view "
                            + rootView.getResources().getResourceEntryName(id)
                            + ": expected "
                            + type.getSimpleName()
                            + ", got "
                            + view.getClass().getSimpleName()
            );
        }

        return type.cast(view);
    }
}
