package org.mayweb.streamix.live;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;

/**
 * Right-hand column of the TV Sport page.
 *
 * Top:    a 16:9 preview (artwork, or the muted live video once it is running)
 * Bottom: what the focused row is - status, title, league, description.
 *
 * The pane is passive. The page tells it what is focused through
 * {@link #show(Info)} and what the preview player is doing through
 * {@link #setVideoPlaying(boolean)} / {@link #setLoading(boolean)}.
 *
 * It sizes itself to the space it is given: the preview is always exactly
 * 16:9 and never takes more than {@link Style#previewShare} of the height, so
 * the details always have room on short screens and the pane simply gets
 * narrower instead of cropping the picture.
 */
public final class SportTvPane extends LinearLayout {

    /** Colors and scale. Everything else is derived from these. */
    public static final class Style {
        /** Multiplier applied to every dimension and text size. */
        public float ui = 1f;
        public boolean showDescription = true;
        /** Largest share of the pane height the preview may take. */
        public float previewShare = 0.54f;

        public int surface;
        public int surface3;
        public int text;
        public int text2;
        public int muted;
        public int accent;
    }

    /** Everything needed to show one event. Built by the Sport page. */
    public static final class Info {
        public String key = "";
        public String badge = "";
        public int badgeColor = Color.TRANSPARENT;
        public String kicker = "";
        public int kickerColor = Color.WHITE;
        public String timeText = "";
        public String title = "";
        public String meta = "";
        public String description = "";
        public String artUrl = "";
        public int fallbackIcon;
        public String hint = "";
        public boolean live;
    }

    private static final long ART_FADE_MS = 280L;
    private static final long VIDEO_FADE_MS = 420L;
    private static final long DETAILS_OUT_MS = 100L;
    private static final long DETAILS_IN_MS = 240L;

    private final Style style;
    private final Context appContext;
    private final DecelerateInterpolator decel = new DecelerateInterpolator(1.6f);

    private final FrameLayout preview;
    private final PlayerView playerView;
    private final FrameLayout artGroup;
    private final ImageView fallbackIcon;
    private final TextView badge;
    private final LinearLayout hintRow;
    private final TextView hintLabel;
    private final ProgressBar spinner;

    private final LinearLayout details;
    private final LinearLayout kickerRow;
    private final View liveDot;
    private final TextView kicker;
    private final TextView timeText;
    private final TextView title;
    private final TextView meta;
    private final TextView description;

    private ImageView artFront;
    private ImageView artBack;

    private String shownKey = "";
    private String artUrl = "";
    private int artGeneration;
    private boolean hasContent;
    private boolean pulseWanted;
    private boolean released;
    private CustomTarget<Drawable> artTarget;
    private ObjectAnimator dotPulse;

    public SportTvPane(Context context, Style style) {
        super(context);

        this.style = style;
        this.appContext = context.getApplicationContext();

        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);

        // ------------------------------------------------------------------
        // Preview frame
        // ------------------------------------------------------------------

        preview = new FrameLayout(context);
        preview.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(context);
        playerView.setUseController(false);
        playerView.setControllerAutoShow(false);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
        playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        playerView.setFocusable(false);
        playerView.setClickable(false);
        playerView.setBackgroundColor(Color.BLACK);
        preview.addView(playerView, matchParent());

        artGroup = new FrameLayout(context);

        View base = new View(context);
        base.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{style.surface3, style.surface}));
        artGroup.addView(base, matchParent());

        fallbackIcon = new ImageView(context);
        fallbackIcon.setColorFilter(style.text);
        fallbackIcon.setAlpha(0.14f);
        FrameLayout.LayoutParams iconParams =
                new FrameLayout.LayoutParams(p(76), p(76), Gravity.CENTER);
        artGroup.addView(fallbackIcon, iconParams);

        artFront = new ImageView(context);
        artFront.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artFront.setAlpha(0f);
        artGroup.addView(artFront, matchParent());

        artBack = new ImageView(context);
        artBack.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artBack.setAlpha(0f);
        artGroup.addView(artBack, matchParent());

        preview.addView(artGroup, matchParent());

        // Light scrim so the overlays stay readable over any picture.
        View scrim = new View(context);
        scrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.parseColor("#99000000"), Color.TRANSPARENT}));
        FrameLayout.LayoutParams scrimParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, p(72), Gravity.BOTTOM);
        preview.addView(scrim, scrimParams);

        badge = new TextView(context);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(sp(10f));
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setLetterSpacing(0.1f);
        badge.setPadding(p(8), p(3), p(8), p(3));
        badge.setVisibility(GONE);
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        badgeParams.setMargins(p(12), p(12), 0, 0);
        preview.addView(badge, badgeParams);

        hintRow = new LinearLayout(context);
        hintRow.setOrientation(HORIZONTAL);
        hintRow.setGravity(Gravity.CENTER_VERTICAL);
        hintRow.setVisibility(GONE);

        TextView keycap = new TextView(context);
        keycap.setText("OK");
        keycap.setTextColor(style.text);
        keycap.setTextSize(sp(10f));
        keycap.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        keycap.setPadding(p(7), p(2), p(7), p(2));
        keycap.setBackground(rect(Color.parseColor("#40FFFFFF"), 3));
        hintRow.addView(keycap);

        hintLabel = new TextView(context);
        hintLabel.setTextColor(style.text);
        hintLabel.setTextSize(sp(12f));
        hintLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.leftMargin = p(8);
        hintRow.addView(hintLabel, labelParams);

        FrameLayout.LayoutParams hintParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.START);
        hintParams.setMargins(p(12), 0, 0, p(10));
        preview.addView(hintRow, hintParams);

        spinner = new ProgressBar(context);
        spinner.setIndeterminate(true);
        spinner.setIndeterminateTintList(
                android.content.res.ColorStateList.valueOf(style.accent));
        spinner.setAlpha(0f);
        spinner.setVisibility(GONE);
        FrameLayout.LayoutParams spinnerParams =
                new FrameLayout.LayoutParams(p(20), p(20), Gravity.BOTTOM | Gravity.END);
        spinnerParams.setMargins(0, 0, p(12), p(10));
        preview.addView(spinner, spinnerParams);

        addView(preview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, p(200)));

        // ------------------------------------------------------------------
        // Details
        // ------------------------------------------------------------------

        details = new LinearLayout(context);
        details.setOrientation(VERTICAL);
        details.setAlpha(0f);

        kickerRow = new LinearLayout(context);
        kickerRow.setOrientation(HORIZONTAL);
        kickerRow.setGravity(Gravity.CENTER_VERTICAL);

        liveDot = new View(context);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(p(8), p(8));
        dotParams.rightMargin = p(7);
        kickerRow.addView(liveDot, dotParams);

        kicker = new TextView(context);
        kicker.setTextSize(sp(11f));
        kicker.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        kicker.setLetterSpacing(0.12f);
        kicker.setSingleLine(true);
        kickerRow.addView(kicker);

        timeText = new TextView(context);
        timeText.setTextColor(style.text2);
        timeText.setTextSize(sp(12f));
        timeText.setSingleLine(true);
        timeText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        timeParams.leftMargin = p(10);
        kickerRow.addView(timeText, timeParams);

        details.addView(kickerRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        title = new TextView(context);
        title.setTextColor(style.text);
        title.setTextSize(sp(22f));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = p(6);
        details.addView(title, titleParams);

        meta = new TextView(context);
        meta.setTextColor(style.text2);
        meta.setTextSize(sp(13f));
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        metaParams.topMargin = p(4);
        details.addView(meta, metaParams);

        description = new TextView(context);
        description.setTextColor(style.muted);
        description.setTextSize(sp(13f));
        description.setLineSpacing(p(2), 1f);
        // Two lines on a standard 540dp-high TV, three when there is more room.
        description.setMaxLines(style.ui < 1.1f ? 2 : 3);
        description.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        descParams.topMargin = p(8);
        details.addView(description, descParams);

        LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        detailsParams.topMargin = p(14);
        addView(details, detailsParams);
    }

    // ---------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------

    /** The view the preview player should render into. */
    public PlayerView getPlayerView() {
        return playerView;
    }

    /** Show an event. Safe to call often; the same event just refreshes text. */
    public void show(final Info info) {
        if (released || info == null) return;

        final boolean same = hasContent && info.key.equals(shownKey);

        details.animate().cancel();

        if (same) {
            // A refresh tick (clock moved, list rebuilt). No animation.
            apply(info);
            details.setAlpha(1f);
            details.setTranslationY(0f);
            return;
        }

        loadArt(info.artUrl);

        if (!hasContent) {
            hasContent = true;
            apply(info);
            details.setTranslationY(p(10));
            details.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(DETAILS_IN_MS + 60L)
                    .setInterpolator(decel)
                    .start();
            return;
        }

        details.animate()
                .alpha(0f)
                .translationY(-p(6))
                .setDuration(DETAILS_OUT_MS)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (released) return;

                        apply(info);
                        details.setTranslationY(p(10));
                        details.animate()
                                .alpha(1f)
                                .translationY(0f)
                                .setDuration(DETAILS_IN_MS)
                                .setInterpolator(decel)
                                .start();
                    }
                })
                .start();
    }

    /** Nothing to show: a quiet empty state instead of a stale preview. */
    public void showPlaceholder(String titleText, String subtitleText, int icon) {
        Info info = new Info();
        info.key = "\u0000placeholder";
        info.title = titleText == null ? "" : titleText;
        info.meta = subtitleText == null ? "" : subtitleText;
        info.fallbackIcon = icon;
        show(info);
    }

    /** True once the muted video is rendering: artwork fades away. */
    public void setVideoPlaying(boolean playing) {
        if (released) return;

        artGroup.animate().cancel();
        artGroup.animate()
                .alpha(playing ? 0f : 1f)
                .setDuration(playing ? VIDEO_FADE_MS : ART_FADE_MS)
                .setInterpolator(decel)
                .start();
    }

    public void setLoading(final boolean loading) {
        if (released) return;

        spinner.animate().cancel();

        if (loading) {
            spinner.setVisibility(VISIBLE);
            spinner.animate().alpha(1f).setDuration(200L).start();
        } else {
            spinner.animate()
                    .alpha(0f)
                    .setDuration(160L)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            spinner.setVisibility(GONE);
                        }
                    })
                    .start();
        }
    }

    public void release() {
        released = true;

        details.animate().cancel();
        artGroup.animate().cancel();
        artFront.animate().cancel();
        artBack.animate().cancel();
        spinner.animate().cancel();

        clearArtTarget();
        stopPulse();
    }

    // ---------------------------------------------------------------------
    // Layout
    // ---------------------------------------------------------------------

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int availW = MeasureSpec.getSize(widthSpec);
        int availH = MeasureSpec.getSize(heightSpec);

        // Preview is always 16:9. If the pane is short, it gets narrower
        // instead of taller, so the details below never get squeezed out.
        int maxPreviewH = Math.round(availH * style.previewShare);
        int width = Math.min(availW, Math.round(maxPreviewH * 16f / 9f));
        int previewH = Math.round(width * 9f / 16f);

        // Changed in place: the child is measured right below.
        ViewGroup.LayoutParams lp = preview.getLayoutParams();
        lp.height = previewH;

        super.onMeasure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(availH, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (pulseWanted) startPulse();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopPulse();
        super.onDetachedFromWindow();
    }

    // ---------------------------------------------------------------------
    // Content
    // ---------------------------------------------------------------------

    private void apply(Info info) {
        shownKey = info.key;

        if (info.badge.isEmpty()) {
            badge.setVisibility(GONE);
        } else {
            badge.setText(info.badge);
            badge.setBackground(rect(info.badgeColor, 3));
            badge.setVisibility(VISIBLE);
        }

        boolean hasKicker = !info.kicker.isEmpty() || !info.timeText.isEmpty();
        kickerRow.setVisibility(hasKicker ? VISIBLE : GONE);

        kicker.setText(info.kicker);
        kicker.setTextColor(info.kickerColor);
        kicker.setVisibility(info.kicker.isEmpty() ? GONE : VISIBLE);

        timeText.setText(info.timeText);
        timeText.setVisibility(info.timeText.isEmpty() ? GONE : VISIBLE);
        ((LinearLayout.LayoutParams) timeText.getLayoutParams()).leftMargin =
                info.kicker.isEmpty() ? 0 : p(10);

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(info.kickerColor);
        liveDot.setBackground(dot);
        liveDot.setVisibility(info.live ? VISIBLE : GONE);

        title.setText(info.title);

        meta.setText(info.meta);
        meta.setVisibility(info.meta.isEmpty() ? GONE : VISIBLE);

        boolean showDesc = style.showDescription && !info.description.isEmpty();
        description.setText(info.description);
        description.setVisibility(showDesc ? VISIBLE : GONE);

        if (info.hint.isEmpty()) {
            hintRow.setVisibility(GONE);
        } else {
            hintLabel.setText(info.hint);
            hintRow.setVisibility(VISIBLE);
        }

        if (info.fallbackIcon != 0) {
            fallbackIcon.setImageResource(info.fallbackIcon);
        }

        pulseWanted = info.live;
        if (info.live) startPulse();
        else stopPulse();
    }

    // ---------------------------------------------------------------------
    // Artwork
    // ---------------------------------------------------------------------

    private void loadArt(String url) {
        String next = url == null ? "" : url;
        if (next.equals(artUrl)) return;

        artUrl = next;
        artGeneration++;
        clearArtTarget();

        if (next.isEmpty()) {
            fadeOutArt();
            return;
        }

        final int generation = artGeneration;

        artTarget = new CustomTarget<Drawable>(960, 540) {
            @Override
            public void onResourceReady(Drawable resource, Transition<? super Drawable> transition) {
                if (released || generation != artGeneration) return;
                crossfadeTo(resource);
            }

            @Override
            public void onLoadFailed(Drawable errorDrawable) {
                if (released || generation != artGeneration) return;
                fadeOutArt();
            }

            @Override
            public void onLoadCleared(Drawable placeholder) {
            }
        };

        Glide.with(appContext).load(next).centerCrop().into(artTarget);
    }

    private void clearArtTarget() {
        if (artTarget != null) {
            try {
                Glide.with(appContext).clear(artTarget);
            } catch (Exception ignored) {
            }
            artTarget = null;
        }
    }

    /** New picture fades in over the old one. The old one never flashes off. */
    private void crossfadeTo(Drawable drawable) {
        final ImageView incoming = artBack;
        final ImageView outgoing = artFront;

        artFront = incoming;
        artBack = outgoing;

        incoming.animate().cancel();
        outgoing.animate().cancel();

        incoming.setImageDrawable(drawable);
        incoming.setAlpha(0f);
        incoming.bringToFront();

        incoming.animate()
                .alpha(1f)
                .setDuration(ART_FADE_MS)
                .setInterpolator(decel)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        outgoing.setAlpha(0f);
                        outgoing.setImageDrawable(null);
                    }
                })
                .start();
    }

    private void fadeOutArt() {
        final ImageView current = artFront;

        current.animate().cancel();
        current.animate()
                .alpha(0f)
                .setDuration(ART_FADE_MS)
                .setInterpolator(decel)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        current.setImageDrawable(null);
                    }
                })
                .start();
    }

    // ---------------------------------------------------------------------
    // Live dot
    // ---------------------------------------------------------------------

    private void startPulse() {
        if (released || dotPulse != null) return;

        dotPulse = ObjectAnimator.ofFloat(liveDot, View.ALPHA, 1f, 0.25f);
        dotPulse.setDuration(900L);
        dotPulse.setRepeatMode(ValueAnimator.REVERSE);
        dotPulse.setRepeatCount(ValueAnimator.INFINITE);
        dotPulse.start();
    }

    private void stopPulse() {
        if (dotPulse != null) {
            dotPulse.cancel();
            dotPulse = null;
        }
        liveDot.setAlpha(1f);
    }

    // ---------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------

    private int p(float dp) {
        return Math.round(dp * style.ui * getResources().getDisplayMetrics().density);
    }

    private float sp(float size) {
        return size * style.ui;
    }

    private GradientDrawable rect(int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(p(radiusDp));
        return drawable;
    }

    private FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
    }
}
