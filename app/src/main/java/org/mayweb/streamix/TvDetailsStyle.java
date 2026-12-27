package org.mayweb.streamix;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.*;
import android.widget.*;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

/** Centered, cinematic TV layout for the details page, applied over the existing views. */
final class TvDetailsStyle {

    interface Imdb {
        String get();
    }

    private TvDetailsStyle() {
    }

    static Drawable fallbackBackdrop() {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF3B1D8F, 0xFF0E7490, 0xFF9D174D});
        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setGradientRadius(700f);
        glow.setGradientCenter(0.7f, 0.25f);
        glow.setColors(new int[] {0x99F59E0B, 0x00F59E0B});
        return new LayerDrawable(new Drawable[] {base, glow});
    }

    private static GradientDrawable fade(GradientDrawable.Orientation from, int... colors) {
        return new GradientDrawable(from, colors);
    }

    static void apply(final Activity activity, final DetailTvBinder.DetailViews v, final Imdb imdb) {
        if (!(v.detailHeader instanceof ViewGroup)) return;
        final ViewGroup header = (ViewGroup) v.detailHeader;
        int screen = activity.getResources().getDisplayMetrics().heightPixels;

        header.getLayoutParams().height = Math.round(screen * 0.82f);
        stretch(v.detailBackdropImage);
        stretch(v.detailGradient);
        // The full-size backdrop must never take focus: it traps the remote,
        // because the buttons sit inside its bounds.
        v.detailBackdropImage.setFocusable(false);
        v.detailBackdropImage.setFocusableInTouchMode(false);

        // Solid black on every edge so the artwork melts into the page.
        v.detailGradient.setBackground(new LayerDrawable(new Drawable[] {
                new android.graphics.drawable.ColorDrawable(0x55000000),
                fade(GradientDrawable.Orientation.BOTTOM_TOP, 0xFF000000, 0xE6000000, 0x33000000, 0x00000000),
                fade(GradientDrawable.Orientation.TOP_BOTTOM, 0xB3000000, 0x00000000, 0x00000000, 0x00000000),
                fade(GradientDrawable.Orientation.LEFT_RIGHT, 0xFF000000, 0x00000000, 0x00000000, 0x00000000),
                fade(GradientDrawable.Orientation.RIGHT_LEFT, 0xFF000000, 0x00000000, 0x00000000, 0x00000000)}));
        View bottomFade = activity.findViewById(R.id.detailBottomFade);
        if (bottomFade != null) bottomFade.setVisibility(View.GONE);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setPadding(dp(activity, 120), dp(activity, 48), dp(activity, 120), dp(activity, 24));
        header.addView(column, new ViewGroup.LayoutParams(-1, -1));

        final ImageView logo = new ImageView(activity);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setVisibility(View.GONE);
        column.addView(logo, new LinearLayout.LayoutParams(dp(activity, 420), dp(activity, 130)));

        move(v.detailTitleBox, column, -1, 0);
        move(v.detailOverview, column, dp(activity, 680), dp(activity, 14));
        move(v.detailButtons, column, -2, dp(activity, 22));
        v.detailHeaderContent.setVisibility(View.GONE);

        v.detailOverview.setTextSize(15);
        v.detailOverview.setMaxLines(3);
        v.detailOverview.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.detailTitle.setTextSize(44);
        v.detailButtons.setOrientation(LinearLayout.HORIZONTAL);
        v.detailButtons.setGravity(Gravity.CENTER);
        center(v.detailTitleBox);
        v.detailOverview.setGravity(Gravity.CENTER);

        final View sourceRow = activity.findViewById(R.id.playbackSourceRow);
        if (sourceRow != null) {
            View holder = sourceRow;
            while (holder.getParent() != v.detailButtons && holder.getParent() instanceof View) {
                holder = (View) holder.getParent();
            }
            holder.setVisibility(View.GONE);
            TextView sources = new TextView(activity);
            sources.setText("Sources  \u203A");
            sources.setClickable(true);
            sources.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    sourceRow.performClick();
                }
            });
            v.detailButtons.addView(sources, new LinearLayout.LayoutParams(-2, -2));
        }

        final TextView restart = new TextView(activity);
        restart.setText("\u21BA  Play from beginning");
        restart.setClickable(true);
        restart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                ((DetailsActivity) activity).playFromBeginning();
            }
        });
        v.detailButtons.addView(restart, 1, new LinearLayout.LayoutParams(-2, -2));

        View previous = null;
        for (int i = 0; i < v.detailButtons.getChildCount(); i++) {
            View button = v.detailButtons.getChildAt(i);
            if (button.getVisibility() != View.VISIBLE) continue;
            pill(activity, button);
            button.setFocusable(true);
            if (button.getId() == View.NO_ID) button.setId(View.generateViewId());
            if (previous != null) {
                previous.setNextFocusRightId(button.getId());
                button.setNextFocusLeftId(previous.getId());
                button.setNextFocusDownId(previous.getNextFocusDownId());
                button.setNextFocusUpId(previous.getNextFocusUpId());
            }
            previous = button;
        }
        restart.setVisibility(View.GONE);
        addProgress(activity, v, column, restart);
        // The containers must pass focus through to the buttons.
        for (ViewGroup group : new ViewGroup[] {header, column, v.detailButtons}) {
            group.setFocusable(false);
            group.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        v.detailButtons.getViewTreeObserver().addOnGlobalFocusChangeListener(
                new ViewTreeObserver.OnGlobalFocusChangeListener() {
                    @Override
                    public void onGlobalFocusChanged(View oldFocus, View newFocus) {
                        for (int i = 0; i < v.detailButtons.getChildCount(); i++) {
                            View child = v.detailButtons.getChildAt(i);
                            boolean focused = child.hasFocus();
                            tint(child, focused ? 0xFF111114 : Color.WHITE);
                            child.animate().scaleX(focused ? 1.08f : 1f)
                                    .scaleY(focused ? 1.08f : 1f).setDuration(110).start();
                        }
                    }
                });

        tightenRows(activity, v);
        // Play is disabled while sources load, so keep trying until it takes focus.
        v.detailPlayButton.postDelayed(new Runnable() {
            int tries = 60;

            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                View current = activity.getCurrentFocus();
                // Stop if the person has already moved somewhere else.
                if (current != null && current != v.btnBack
                        && current != v.detailBackdropImage) return;
                v.detailPlayButton.setFocusable(true);
                if (!v.detailPlayButton.requestFocus() && --tries > 0) {
                    v.detailPlayButton.postDelayed(this, 250);
                }
            }
        }, 100);

        // Title logo once the IMDb id is known; the text title stays as fallback.
        logo.postDelayed(new Runnable() {
            int tries = 20;

            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                String id = imdb.get();
                if (id == null || !id.startsWith("tt")) {
                    if (--tries > 0) logo.postDelayed(this, 500);
                    return;
                }
                logo.setVisibility(View.INVISIBLE);
                Glide.with(activity)
                        .load("https://images.metahub.space/logo/medium/" + id + "/img")
                        .listener(new RequestListener<Drawable>() {
                            @Override
                            public boolean onLoadFailed(GlideException e, Object model,
                                    Target<Drawable> target, boolean first) {
                                logo.setVisibility(View.GONE);
                                return false;
                            }

                            @Override
                            public boolean onResourceReady(Drawable r, Object model,
                                    Target<Drawable> target, DataSource source, boolean first) {
                                logo.setVisibility(View.VISIBLE);
                                // Dark logos vanish on the dark backdrop: show them in white.
                                if (isDark(r)) logo.setColorFilter(Color.WHITE);
                                v.detailTitle.setVisibility(View.GONE);
                                return false;
                            }
                        })
                        .into(logo);
            }
        }, 100);
    }

    /** Progress bar and time left, refreshed so it is right after returning from the player. */
    private static void addProgress(final Activity a, final DetailTvBinder.DetailViews v,
            LinearLayout column, final View restart) {
        final LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setVisibility(View.GONE);
        final ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFD5EA32));
        final TextView left = new TextView(a);
        left.setTextColor(0xCCFFFFFF);
        left.setTextSize(13);
        left.setPadding(dp(a, 12), 0, 0, 0);
        row.addView(bar, new LinearLayout.LayoutParams(dp(a, 220), dp(a, 4)));
        row.addView(left);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = dp(a, 14);
        column.addView(row, column.indexOfChild(v.detailOverview), params);

        final int mediaId = a.getIntent().getIntExtra("media_id", 0);
        row.post(new Runnable() {
            @Override
            public void run() {
                if (a.isFinishing() || a.isDestroyed()) return;
                ContinueWatchingItem found = null;
                String type = a.getIntent().getStringExtra("media_type");
                for (ContinueWatchingItem item : ContinueWatchingStore.load(a)) {
                    if (item.mediaId == mediaId
                            && ("tv".equals(type) == (item.seasonNumber >= 0))) {
                        found = item;
                        break;
                    }
                }
                boolean show = found != null && found.savedSeconds >= 5
                        && found.durationSeconds > found.savedSeconds;
                if (show) {
                    bar.setProgress((int) (1000L * found.savedSeconds / found.durationSeconds));
                    int minutes = Math.max(1, (found.durationSeconds - found.savedSeconds) / 60);
                    String time = (minutes >= 60 ? (minutes / 60) + "h " : "") + (minutes % 60) + "m left";
                    left.setText(found.seasonNumber >= 0
                            ? "S" + found.seasonNumber + " E" + found.episodeNumber + " \u00B7 " + time
                            : time);
                }
                row.setVisibility(show ? View.VISIBLE : View.GONE);
                restart.setVisibility(show ? View.VISIBLE : View.GONE);
                // Keep left/right correct whether or not the restart button is shown.
                View previous = null;
                for (int i = 0; i < v.detailButtons.getChildCount(); i++) {
                    View button = v.detailButtons.getChildAt(i);
                    if (button.getVisibility() != View.VISIBLE) continue;
                    if (previous != null) {
                        previous.setNextFocusRightId(button.getId());
                        button.setNextFocusLeftId(previous.getId());
                    }
                    previous = button;
                }
                row.postDelayed(this, 2000);
            }
        });
    }

    private static boolean isDark(Drawable logo) {
        android.graphics.Bitmap small = android.graphics.Bitmap.createBitmap(
                48, 16, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Rect old = logo.copyBounds();
        logo.setBounds(0, 0, 48, 16);
        logo.draw(new android.graphics.Canvas(small));
        logo.setBounds(old);
        long total = 0;
        int count = 0;
        for (int x = 0; x < 48; x++) {
            for (int y = 0; y < 16; y++) {
                int c = small.getPixel(x, y);
                if (Color.alpha(c) < 128) continue;
                total += (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10;
                count++;
            }
        }
        small.recycle();
        return count > 0 && total / count < 110;
    }

    private static void tightenRows(final Activity a, final DetailTvBinder.DetailViews v) {
        spacing(a, v.trailerSection, 0);
        spacing(a, v.trailerTitle, 0);
        spacing(a, v.trailerRecyclerView, 8);
        spacing(a, v.castTitle, 16);
        spacing(a, v.castRecyclerView, 8);
        spacing(a, v.recommendationTitle, 16);
        spacing(a, v.recommendationRecyclerView, 8);
        for (TextView title : new TextView[] {v.trailerTitle, v.castTitle, v.recommendationTitle}) {
            title.setTextColor(Color.WHITE);
            title.setTextSize(20);
        }
        v.trailerRecyclerView.addOnChildAttachStateChangeListener(
                new androidx.recyclerview.widget.RecyclerView.OnChildAttachStateChangeListener() {
                    @Override
                    public void onChildViewAttachedToWindow(View card) {
                        TextView name = card.findViewById(R.id.trailerName);
                        if (name != null) {
                            name.setTextColor(Color.WHITE);
                            name.setTextSize(13);
                            name.setMinLines(1);
                            name.setMaxLines(1);
                            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        }
                        if (android.os.Build.VERSION.SDK_INT >= 23) card.setForeground(ring(a));
                    }

                    @Override
                    public void onChildViewDetachedFromWindow(View card) {
                    }
                });
        v.recommendationRecyclerView.addOnChildAttachStateChangeListener(
                new androidx.recyclerview.widget.RecyclerView.OnChildAttachStateChangeListener() {
                    @Override
                    public void onChildViewAttachedToWindow(View card) {
                        v.recommendationTitle.setText("More Like This");
                        v.recommendationTitle.setVisibility(View.VISIBLE);
                    }

                    @Override
                    public void onChildViewDetachedFromWindow(View card) {
                    }
                });
    }

    /** White outline around the focused card. */
    private static Drawable ring(Activity a) {
        GradientDrawable outline = new GradientDrawable();
        outline.setStroke(dp(a, 2), Color.WHITE);
        outline.setCornerRadius(dp(a, 10));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_focused}, outline);
        return states;
    }

    private static void spacing(Activity a, View view, int top) {
        view.setMinimumHeight(0);
        view.setPadding(view.getPaddingLeft(), 0, view.getPaddingRight(), 0);
        ViewGroup.LayoutParams params = view.getLayoutParams();
        if (params instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) params;
            margins.topMargin = dp(a, top);
            margins.bottomMargin = 0;
        }
        params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        view.setLayoutParams(params);
    }

    private static void pill(Activity a, View button) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.WHITE);
        focused.setCornerRadius(dp(a, 20));
        GradientDrawable idle = new GradientDrawable();
        idle.setColor(0x33FFFFFF);
        idle.setCornerRadius(dp(a, 20));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_focused}, focused);
        states.addState(new int[0], idle);
        button.setBackground(states);
        button.setMinimumWidth(0);
        button.setPadding(dp(a, 22), 0, dp(a, 22), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(a, 40));
        p.setMargins(dp(a, 6), 0, dp(a, 6), 0);
        button.setLayoutParams(p);
        compact(button);
        if (button instanceof LinearLayout) ((LinearLayout) button).setGravity(Gravity.CENTER);
        tint(button, button.hasFocus() ? 0xFF111114 : Color.WHITE);
    }

    /** One line of 14sp text per button. */
    private static void compact(View view) {
        if (view instanceof TextView) {
            ((TextView) view).setTextSize(14);
            ((TextView) view).setTypeface(Typeface.DEFAULT_BOLD);
        }
        if (view.getId() == R.id.playbackSourceMetaText) view.setVisibility(View.GONE);
        if (view instanceof ImageView) {
            // Same icon size in every button.
            int size = Math.round(16 * view.getResources().getDisplayMetrics().density);
            view.getLayoutParams().width = size;
            view.getLayoutParams().height = size;
            view.setPadding(0, 0, 0, 0);
        }
        if (view instanceof LinearLayout) ((LinearLayout) view).setGravity(Gravity.CENTER);
        if (view instanceof ViewGroup) {
            view.setBackgroundTintList(null);
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof ViewGroup) {
                    child.setBackground(null);
                    child.setPadding(0, 0, 0, 0);
                    child.setMinimumHeight(0);
                    child.getLayoutParams().width = -2;
                    child.getLayoutParams().height = -2;
                }
                compact(child);
            }
        }
    }

    private static void tint(View view, int color) {
        if (view instanceof TextView) ((TextView) view).setTextColor(color);
        if (view instanceof ImageView) ((ImageView) view).setColorFilter(color);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) tint(group.getChildAt(i), color);
        }
    }

    private static void center(View view) {
        if (view instanceof LinearLayout) ((LinearLayout) view).setGravity(Gravity.CENTER_HORIZONTAL);
        if (view instanceof TextView) ((TextView) view).setGravity(Gravity.CENTER);
        if (view instanceof HorizontalScrollView) ((HorizontalScrollView) view).setFillViewport(true);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) center(group.getChildAt(i));
        }
    }

    private static void move(View view, LinearLayout column, int width, int top) {
        ((ViewGroup) view.getParent()).removeView(view);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, -2);
        p.topMargin = top;
        p.gravity = Gravity.CENTER_HORIZONTAL;
        column.addView(view, p);
    }

    private static void stretch(View view) {
        view.getLayoutParams().width = -1;
        view.getLayoutParams().height = -1;
    }

    private static int dp(Activity a, int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }
}
