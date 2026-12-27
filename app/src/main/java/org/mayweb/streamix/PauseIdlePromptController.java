package org.mayweb.streamix;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

public class PauseIdlePromptController {

    private static final long IDLE_DELAY_MS = 5000L;
    private static final long ANIM_DURATION_MS = 240L;

    private final View promptRoot;

    /*
     * The TV layout marks its root tag="fade_only" (full-screen scrim, so
     * scaling would show an edge) and one child tag="slide" (the info block).
     * The phone layout has neither tag and keeps the original scale animation.
     */
    private final boolean fadeOnly;
    private final View slideView;

    private final TextView titleView;
    private final TextView episodeView;
    private final TextView metaView;
    private final TextView genresView;
    private final TextView descriptionView;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private boolean currentlyVisible = false;
    private boolean released = false;

    private final Runnable showRunnable =
            new Runnable() {
                @Override
                public void run() {
                    playShowAnimation();
                }
            };

    public PauseIdlePromptController(
            View promptRoot,
            TextView titleView,
            TextView episodeView,
            TextView metaView,
            TextView genresView,
            TextView descriptionView
    ) {
        this.promptRoot = promptRoot;
        this.fadeOnly =
                promptRoot != null
                        && "fade_only".equals(promptRoot.getTag());
        this.slideView =
                promptRoot != null && fadeOnly
                        ? promptRoot.findViewWithTag("slide")
                        : null;
        this.titleView = titleView;
        this.episodeView = episodeView;
        this.metaView = metaView;
        this.genresView = genresView;
        this.descriptionView = descriptionView;
    }

    public void onPaused(
            String titleText,
            String episodeText,
            String metaText,
            String genresText,
            String descriptionText
    ) {
        if (released || promptRoot == null) {
            return;
        }

        bindRequiredText(
                titleView,
                titleText,
                "Streamix"
        );

        bindOptionalText(
                episodeView,
                episodeText
        );

        bindOptionalText(
                metaView,
                metaText
        );

        bindOptionalText(
                genresView,
                genresText
        );

        bindOptionalText(
                descriptionView,
                descriptionText
        );

        handler.removeCallbacks(
                showRunnable
        );

        if (currentlyVisible) {
            return;
        }

        handler.postDelayed(
                showRunnable,
                IDLE_DELAY_MS
        );
    }

    private void bindRequiredText(
            TextView view,
            String value,
            String fallback
    ) {
        if (view == null) {
            return;
        }

        String clean =
                value != null
                        ? value.trim()
                        : "";

        view.setText(
                clean.isEmpty()
                        ? fallback
                        : clean
        );

        view.setVisibility(
                View.VISIBLE
        );
    }

    private void bindOptionalText(
            TextView view,
            String value
    ) {
        if (view == null) {
            return;
        }

        String clean =
                value != null
                        ? value.trim()
                        : "";

        if (clean.isEmpty()) {

            view.setText("");

            view.setVisibility(
                    View.GONE
            );

        } else {

            view.setText(clean);

            view.setVisibility(
                    View.VISIBLE
            );
        }
    }

    public void onResumedOrDismissed() {

        handler.removeCallbacks(
                showRunnable
        );

        if (promptRoot == null) {
            currentlyVisible = false;
            return;
        }

        promptRoot.animate().cancel();

        if (!currentlyVisible) {

            promptRoot.setAlpha(0f);

            promptRoot.setVisibility(
                    View.INVISIBLE
            );

            return;
        }

        playHideAnimation();
    }

    private void playShowAnimation() {

        if (released || promptRoot == null) {
            currentlyVisible = false;
            return;
        }

        currentlyVisible = true;

        promptRoot.animate().cancel();

        promptRoot.setVisibility(
                View.VISIBLE
        );

        promptRoot.setAlpha(0f);

        if (fadeOnly) {

            promptRoot.setScaleX(1f);
            promptRoot.setScaleY(1f);

            if (slideView != null) {

                slideView.animate().cancel();

                slideView.setTranslationX(
                        -28f * promptRoot.getResources()
                                .getDisplayMetrics().density
                );

                slideView.animate()
                        .translationX(0f)
                        .setDuration(
                                ANIM_DURATION_MS + 80L
                        )
                        .setInterpolator(
                                new DecelerateInterpolator()
                        )
                        .start();
            }

            promptRoot.animate()
                    .alpha(1f)
                    .setDuration(
                            ANIM_DURATION_MS + 80L
                    )
                    .setInterpolator(
                            new DecelerateInterpolator()
                    )
                    .start();

            return;
        }

        promptRoot.setScaleX(0.94f);
        promptRoot.setScaleY(0.94f);

        promptRoot.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(
                        ANIM_DURATION_MS
                )
                .setInterpolator(
                        new DecelerateInterpolator()
                )
                .start();
    }

    private void playHideAnimation() {

        if (promptRoot == null) {
            currentlyVisible = false;
            return;
        }

        promptRoot.animate().cancel();

        if (fadeOnly) {

            promptRoot.animate()
                    .alpha(0f)
                    .setDuration(
                            ANIM_DURATION_MS
                    )
                    .setInterpolator(
                            new AccelerateInterpolator()
                    )
                    .withEndAction(
                            new Runnable() {
                                @Override
                                public void run() {

                                    if (promptRoot != null) {

                                        promptRoot.setVisibility(
                                                View.INVISIBLE
                                        );
                                    }

                                    currentlyVisible = false;
                                }
                            }
                    )
                    .start();

            return;
        }

        promptRoot.animate()
                .alpha(0f)
                .scaleX(0.94f)
                .scaleY(0.94f)
                .setDuration(
                        ANIM_DURATION_MS
                )
                .setInterpolator(
                        new AccelerateInterpolator()
                )
                .withEndAction(
                        new Runnable() {
                            @Override
                            public void run() {

                                if (promptRoot != null) {

                                    promptRoot.setVisibility(
                                            View.INVISIBLE
                                    );
                                }

                                currentlyVisible = false;
                            }
                        }
                )
                .start();
    }

    public void release() {

        released = true;

        handler.removeCallbacks(
                showRunnable
        );

        if (promptRoot != null) {

            promptRoot.animate().cancel();

            promptRoot.setAlpha(0f);

            promptRoot.setVisibility(
                    View.INVISIBLE
            );
        }

        currentlyVisible = false;
    }
}