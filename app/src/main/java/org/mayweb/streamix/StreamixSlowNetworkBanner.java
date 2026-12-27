package org.mayweb.streamix;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Small, flat "slow connection" notice for the player.
 *
 * Restrained on purpose: 6 dp corners, one hairline border, 12 sp / 11 sp
 * text, one 15 dp icon, no buttons, no sound. It never covers the centre of
 * the picture, and on touch devices a tap dismisses it.
 *
 * It keeps watching for the whole playback session and shows again whenever
 * the stream struggles, but it stays calm:
 *
 *  - a single stall must last about 3 s (7 s while the first frame loads);
 *  - two or more stalls inside 45 s count as trouble even if each was short;
 *  - it stays up for at most 7 s, then waits at least 18 s before it may
 *    return, and returns only if the stream is still struggling;
 *  - the hint changes between appearances so it does not repeat itself;
 *  - tapping it away silences it for 45 s.
 */
public final class StreamixSlowNetworkBanner {

    private static final long SHOW_DELAY_PLAYING_MS = 3_000L;
    private static final long SHOW_DELAY_STARTUP_MS = 7_000L;
    private static final long REPEATED_STALL_WINDOW_MS = 45_000L;
    private static final int REPEATED_STALL_COUNT = 2;
    private static final long MIN_VISIBLE_MS = 2_500L;
    private static final long MAX_VISIBLE_MS = 7_000L;
    private static final long HIDE_AFTER_RECOVERY_MS = 1_200L;
    private static final long COOLDOWN_MS = 18_000L;
    private static final long DISMISS_SNOOZE_MS = 45_000L;
    private static final long HOLD_MIN_GAP_MS = 8_000L;

    private static final String[] HINTS = new String[] {
            "Try moving to another location or connect to a different Wi\u2011Fi network.",
            "Still having trouble. Try a different Wi\u2011Fi network or choose a lower\u2011quality source.",
            "Your connection is unstable. Moving closer to the router can help."
    };

    private final Activity activity;
    private final FrameLayout parent;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final boolean television;
    private final java.util.ArrayDeque<Long> stallStarts = new java.util.ArrayDeque<Long>();

    private LinearLayout view;
    private TextView titleView;
    private TextView hintView;

    private boolean released;
    private boolean everPlayed;
    private boolean stalled;
    private boolean visible;
    private int shownCount;
    private long shownAt;
    private long hiddenAt;
    private long snoozedUntil;

    private final Runnable evaluateRunnable = new Runnable() {
        @Override
        public void run() {
            evaluate();
        }
    };

    private final Runnable hideRunnable = new Runnable() {
        @Override
        public void run() {
            hide(false);
        }
    };

    public StreamixSlowNetworkBanner(Activity activity, FrameLayout parent) {
        this.activity = activity;
        this.parent = parent;
        this.television = isTelevision(activity);
    }

    // ------------------------------------------------------------------
    // Signals from the player
    // ------------------------------------------------------------------

    /** The player entered or left the buffering state. */
    public void onBufferingChanged(boolean buffering) {
        if (released) return;

        long now = SystemClock.elapsedRealtime();

        if (buffering) {
            if (stalled) return;
            stalled = true;

            if (everPlayed) {
                stallStarts.addLast(now);
                while (!stallStarts.isEmpty()
                        && now - stallStarts.peekFirst() > REPEATED_STALL_WINDOW_MS) {
                    stallStarts.removeFirst();
                }
            }

            handler.removeCallbacks(hideRunnable);
            handler.removeCallbacks(evaluateRunnable);

            if (visible) return;

            long delay;
            if (!everPlayed) {
                delay = SHOW_DELAY_STARTUP_MS;
            } else if (stallStarts.size() >= REPEATED_STALL_COUNT) {
                // Several short stalls in a row: that already feels like a bad connection.
                delay = 600L;
            } else {
                delay = SHOW_DELAY_PLAYING_MS;
            }

            handler.postDelayed(evaluateRunnable, delay);
            return;
        }

        everPlayed = true;
        stalled = false;
        handler.removeCallbacks(evaluateRunnable);

        // Three short stalls inside 45 s: each was brief, but together they are a bad connection.
        if (!visible
                && stallStarts.size() >= 3
                && waitBeforeShow(false) == 0L) {
            show();
        }

        scheduleHide(HIDE_AFTER_RECOVERY_MS);
    }

    /** StreamixBufferGovernor started or finished holding playback. */
    public void onHold(boolean holding) {
        if (released) return;

        if (holding) {
            everPlayed = true;
            stalled = true;
            handler.removeCallbacks(hideRunnable);
            handler.removeCallbacks(evaluateRunnable);

            long now = SystemClock.elapsedRealtime();
            if (!visible && (hiddenAt == 0L || now - hiddenAt >= HOLD_MIN_GAP_MS)) {
                show();
            }
        } else {
            stalled = false;
            scheduleHide(HIDE_AFTER_RECOVERY_MS);
        }
    }

    public void release() {
        released = true;
        handler.removeCallbacksAndMessages(null);
        if (view != null && view.getParent() == parent) {
            parent.removeView(view);
        }
        view = null;
        visible = false;
    }

    // ------------------------------------------------------------------
    // Decision + show / hide
    // ------------------------------------------------------------------

    /** How long to wait before the notice may appear (0 = now). */
    private long waitBeforeShow(boolean offline) {
        long now = SystemClock.elapsedRealtime();

        if (now < snoozedUntil) {
            return snoozedUntil - now;
        }
        if (!offline && hiddenAt != 0L && now - hiddenAt < COOLDOWN_MS) {
            return COOLDOWN_MS - (now - hiddenAt);
        }
        return 0L;
    }

    /** Called when a stall has lasted long enough, and again after each cooldown. */
    private void evaluate() {
        if (released || !stalled || visible) return;

        long waitFor = waitBeforeShow(!StreamixNetworkQuality.isOnline(activity));

        if (waitFor > 0L) {
            // Still struggling once the quiet period ends: look again then.
            handler.removeCallbacks(evaluateRunnable);
            handler.postDelayed(evaluateRunnable, waitFor + 50L);
            return;
        }

        show();
    }

    private void scheduleHide(long delay) {
        if (!visible) return;

        long sinceShown = SystemClock.elapsedRealtime() - shownAt;
        long wait = Math.max(delay, MIN_VISIBLE_MS - sinceShown);

        handler.removeCallbacks(hideRunnable);
        handler.postDelayed(hideRunnable, wait);
    }

    private void show() {
        if (released || visible || activity.isFinishing()) return;

        boolean offline = !StreamixNetworkQuality.isOnline(activity);

        ensureView();

        if (offline) {
            titleView.setText("No internet connection");
            hintView.setText("Check your Wi\u2011Fi or mobile data.");
        } else {
            titleView.setText("Slow internet connection");
            hintView.setText(HINTS[shownCount % HINTS.length]);
        }

        shownCount++;
        visible = true;
        shownAt = SystemClock.elapsedRealtime();

        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(-dp(6));
        view.setVisibility(View.VISIBLE);
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(180L)
                .start();

        handler.removeCallbacks(hideRunnable);
        handler.postDelayed(hideRunnable, MAX_VISIBLE_MS);
    }

    private void hide(boolean byUser) {
        if (!visible || view == null) return;

        visible = false;
        hiddenAt = SystemClock.elapsedRealtime();
        handler.removeCallbacks(hideRunnable);

        if (byUser) {
            snoozedUntil = hiddenAt + DISMISS_SNOOZE_MS;
        }

        view.animate()
                .alpha(0f)
                .setDuration(150L)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (view != null && !visible) {
                            view.setVisibility(View.GONE);
                        }
                    }
                })
                .start();

        // Gone but the stream is still struggling: come back after the quiet period.
        if (stalled && !released) {
            handler.removeCallbacks(evaluateRunnable);
            handler.postDelayed(
                    evaluateRunnable,
                    byUser ? DISMISS_SNOOZE_MS + 50L : COOLDOWN_MS + 50L
            );
        }
    }

    // ------------------------------------------------------------------
    // View
    // ------------------------------------------------------------------

    private void ensureView() {
        if (view != null) return;

        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(12), dp(8));
        row.setVisibility(View.GONE);
        row.setElevation(dp(2));

        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.parseColor("#EB131316"));
        background.setCornerRadius(dp(6));
        background.setStroke(Math.max(1, dp(1) / 2), Color.parseColor("#33FFFFFF"));
        row.setBackground(background);

        ImageView icon = new ImageView(activity);
        icon.setImageResource(R.drawable.ic_slow_network);
        icon.setColorFilter(Color.parseColor("#F2B84B"));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(15), dp(15));
        iconParams.rightMargin = dp(9);
        iconParams.gravity = Gravity.TOP;
        iconParams.topMargin = dp(1);
        row.addView(icon, iconParams);

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);

        titleView = new TextView(activity);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(12f);
        titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        titleView.setSingleLine(true);
        texts.addView(titleView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        hintView = new TextView(activity);
        hintView.setTextColor(Color.parseColor("#B4B4BC"));
        hintView.setTextSize(11f);
        hintView.setMaxLines(2);
        hintView.setEllipsize(TextUtils.TruncateAt.END);
        hintView.setMaxWidth(dp(280));
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = dp(1);
        texts.addView(hintView, hintParams);

        row.addView(texts, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        if (!television) {
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hide(true);
                }
            });
        } else {
            row.setFocusable(false);
            row.setClickable(false);
        }

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.topMargin = television ? dp(40) : dp(64);
        params.leftMargin = dp(16);
        params.rightMargin = dp(16);

        parent.addView(row, params);
        view = row;
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static boolean isTelevision(Context context) {
        try {
            UiModeManager manager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
            return manager != null
                    && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
