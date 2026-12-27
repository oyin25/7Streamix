package org.mayweb.streamix;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

public class NowPlayingBadgeController {

    private static final long ENTER_DELAY_MS = 350L;
    private static final long HOLD_DURATION_MS = 3200L;
    private static final long ENTER_ANIM_MS = 260L;
    private static final long EXIT_ANIM_MS = 220L;

    private final View badgeRoot;
    private final TextView metaTextView;
    private final TextView titleTextView;

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private boolean currentlyVisible = false;
    private boolean released = false;

    private final Runnable enterRunnable =
            new Runnable() {
                @Override
                public void run() {
                    playEnterAnimation();
                }
            };

    private final Runnable autoHideRunnable =
            new Runnable() {
                @Override
                public void run() {
                    playExitAnimation();
                }
            };

    public NowPlayingBadgeController(
            View badgeRoot,
            TextView metaTextView,
            TextView titleTextView
    ) {
        this.badgeRoot = badgeRoot;
        this.metaTextView = metaTextView;
        this.titleTextView = titleTextView;
    }

    public void showAfterControlsHidden(
            String metaText,
            String titleText
    ) {
        if (released || badgeRoot == null) {
            return;
        }

        handler.removeCallbacks(enterRunnable);
        handler.removeCallbacks(autoHideRunnable);

        if (titleTextView != null) {

            String title =
                    titleText != null
                            ? titleText.trim()
                            : "";

            titleTextView.setText(
                    title.isEmpty()
                            ? "Now Playing"
                            : title
            );
        }

        if (metaTextView != null) {

            String meta =
                    metaText != null
                            ? metaText.trim()
                            : "";

            if (meta.isEmpty()) {

                metaTextView.setVisibility(
                        View.GONE
                );

            } else {

                metaTextView.setText(meta);

                metaTextView.setVisibility(
                        View.VISIBLE
                );
            }
        }

        handler.postDelayed(
                enterRunnable,
                ENTER_DELAY_MS
        );
    }

    public void cancelAndHide() {

        handler.removeCallbacks(
                enterRunnable
        );

        handler.removeCallbacks(
                autoHideRunnable
        );

        if (badgeRoot == null) {
            currentlyVisible = false;
            return;
        }

        badgeRoot.animate().cancel();

        if (!currentlyVisible) {

            badgeRoot.setAlpha(0f);

            badgeRoot.setVisibility(
                    View.INVISIBLE
            );

            return;
        }

        playExitAnimation();
    }

    private void playEnterAnimation() {

        if (released || badgeRoot == null) {
            currentlyVisible = false;
            return;
        }

        currentlyVisible = true;

        badgeRoot.animate().cancel();

        float density =
                badgeRoot
                        .getResources()
                        .getDisplayMetrics()
                        .density;

        badgeRoot.setVisibility(
                View.VISIBLE
        );

        badgeRoot.setAlpha(0f);

        badgeRoot.setTranslationX(
                -40f * density
        );

        badgeRoot.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(
                        ENTER_ANIM_MS
                )
                .setInterpolator(
                        new DecelerateInterpolator()
                )
                .withEndAction(
                        new Runnable() {
                            @Override
                            public void run() {

                                if (!released) {

                                    handler.postDelayed(
                                            autoHideRunnable,
                                            HOLD_DURATION_MS
                                    );
                                }
                            }
                        }
                )
                .start();
    }

    private void playExitAnimation() {

        if (badgeRoot == null) {
            currentlyVisible = false;
            return;
        }

        handler.removeCallbacks(
                autoHideRunnable
        );

        badgeRoot.animate().cancel();

        float density =
                badgeRoot
                        .getResources()
                        .getDisplayMetrics()
                        .density;

        badgeRoot.animate()
                .alpha(0f)
                .translationX(
                        -40f * density
                )
                .setDuration(
                        EXIT_ANIM_MS
                )
                .setInterpolator(
                        new AccelerateInterpolator()
                )
                .withEndAction(
                        new Runnable() {
                            @Override
                            public void run() {

                                if (badgeRoot != null) {

                                    badgeRoot.setVisibility(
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
                enterRunnable
        );

        handler.removeCallbacks(
                autoHideRunnable
        );

        if (badgeRoot != null) {

            badgeRoot.animate().cancel();

            badgeRoot.setAlpha(0f);

            badgeRoot.setVisibility(
                    View.INVISIBLE
            );
        }

        currentlyVisible = false;
    }
}