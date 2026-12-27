package org.mayweb.streamix;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.bumptech.glide.RequestManager;

import java.util.ArrayList;
import java.util.List;

/**
 * The mobile Home hero as a pager. The artwork slides with the finger; the existing
 * logo, description and buttons fade out and are rebound for the new page.
 */
public class HeroPagerLayout extends FrameLayout {

    public interface Listener {
        void onInteraction();
        void onPage(Movie movie);
    }

    private final List<Movie> movies = new ArrayList<>();
    private final List<String> reasons = new ArrayList<>();
    private final List<ImageView> pages = new ArrayList<>();
    private final int slop, minFling;

    private FrameLayout strip;
    private LinearLayout content, indicator;
    private TextView caption;
    private View heroImage, excluded;
    private Listener listener;
    private String signature = "", label = "";
    private int page, contentPadding;
    private float position, downX, downY, startX, startPosition;
    private boolean eligible, dragging;
    private VelocityTracker velocity;
    private ValueAnimator settle;

    public HeroPagerLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        ViewConfiguration config = ViewConfiguration.get(context);
        slop = config.getScaledTouchSlop();
        minFling = config.getScaledMinimumFlingVelocity() * 6;
    }

    /** @param excluded a child that scrolls sideways itself (the provider rail). */
    void attach(LinearLayout content, View heroImage, View excluded) {
        this.content = content;
        this.heroImage = heroImage;
        this.excluded = excluded;
    }

    boolean isShowing() {
        return !movies.isEmpty();
    }

    View currentArt() {
        return pages.get(page);
    }

    /** @param why for each item, the title written after the label; null for a plain label. */
    void show(RequestManager glide, List<Movie> items, String heading, List<String> why, Listener callback) {
        if (content == null || items == null || items.isEmpty()) return;
        listener = callback;
        StringBuilder id = new StringBuilder(heading).append(why);
        for (Movie m : items) id.append(',').append(m.getMediaType()).append(m.getTmdbId());
        // Unchanged after a resume: stay on the page the person chose.
        if (id.toString().equals(signature)) return;
        clear();
        signature = id.toString();
        movies.addAll(items);
        label = heading;
        if (why != null) reasons.addAll(why);

        strip = new FrameLayout(getContext());
        for (Movie m : movies) {
            ImageView view = new ImageView(getContext());
            view.setScaleType(ImageView.ScaleType.CENTER_CROP);
            view.setBackgroundColor(0xFF000000);
            strip.addView(view, new LayoutParams(-1, -1));
            pages.add(view);
            String art = BecauseYouWatchedPicker.has(m.getBackdropUrl()) ? m.getBackdropUrl() : m.getPosterUrl();
            glide.load(art).override(1080, 720).centerCrop().into(view);
        }
        // Above the old still image, below the trailer and the scrim.
        addView(strip, indexOfChild(heroImage) + 1, new LayoutParams(-1, -1));

        caption = new TextView(getContext());
        caption.setTextSize(12);
        caption.setTextColor(0xB3FFFFFF);
        caption.setGravity(Gravity.CENTER);
        caption.setSingleLine(true);
        caption.setEllipsize(TextUtils.TruncateAt.END);
        caption.setShadowLayer(dp(4), 0, dp(1), 0xCC000000);
        content.addView(caption, 0, new LinearLayout.LayoutParams(-1, -2));

        if (movies.size() > 1) {
            indicator = new LinearLayout(getContext());
            indicator.setGravity(Gravity.CENTER);
            for (int i = 0; i < movies.size(); i++) {
                final int target = i;
                // A thin bar inside a finger-sized touch area.
                FrameLayout touch = new FrameLayout(getContext());
                touch.addView(new View(getContext()), new LayoutParams(dp(16), dp(2), Gravity.CENTER));
                touch.setContentDescription(movies.get(i).getTitle() + ", " + (i + 1) + " of " + movies.size());
                touch.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (listener != null) listener.onInteraction();
                        animateTo(target);
                    }
                });
                indicator.addView(touch, new LinearLayout.LayoutParams(dp(24), dp(28)));
            }
            content.addView(indicator, new LinearLayout.LayoutParams(-1, -2));
            contentPadding = content.getPaddingBottom();
            content.setPadding(content.getPaddingLeft(), content.getPaddingTop(), content.getPaddingRight(), dp(4));
        }
        page = 0;
        place(0);
        mark();
        if (listener != null) listener.onPage(movies.get(0));
    }

    void clear() {
        if (settle != null) settle.cancel();
        if (strip != null) removeView(strip);
        if (content != null) {
            if (caption != null) content.removeView(caption);
            if (indicator != null) {
                content.removeView(indicator);
                content.setPadding(content.getPaddingLeft(), content.getPaddingTop(),
                        content.getPaddingRight(), contentPadding);
            }
            content.setAlpha(1f);
        }
        strip = null;
        caption = null;
        indicator = null;
        movies.clear();
        reasons.clear();
        pages.clear();
        signature = "";
        page = 0;
        position = 0;
        dragging = false;
    }

    private void place(float to) {
        position = to;
        for (int i = 0; i < pages.size(); i++) {
            float offset = i - position;
            pages.get(i).setTranslationX(offset * getWidth());
            // INVISIBLE (not GONE) so Glide can still size and preload the neighbours.
            pages.get(i).setVisibility(Math.abs(offset) < 1f ? VISIBLE : INVISIBLE);
        }
        content.setAlpha(Math.max(0f, 1f - Math.abs(position - page) * 2f));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        if (isShowing()) place(position);
    }

    private void animateTo(final int target) {
        if (settle != null) settle.cancel();
        settle = ValueAnimator.ofFloat(position, target);
        settle.setDuration(260);
        settle.setInterpolator(new DecelerateInterpolator(1.6f));
        settle.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                if (isShowing()) place((Float) animation.getAnimatedValue());
            }
        });
        settle.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled || !isShowing()) return;
                boolean changed = page != target;
                page = target;
                place(target);
                mark();
                if (changed && listener != null) listener.onPage(movies.get(target));
            }
        });
        settle.start();
    }

    /** Updates the label and indicator for the current page. */
    private void mark() {
        if (reasons.isEmpty()) {
            caption.setText(label);
        } else {
            SpannableString text = new SpannableString(label + " " + reasons.get(page));
            int from = label.length() + 1;
            text.setSpan(new StyleSpan(Typeface.BOLD), from, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new ForegroundColorSpan(0xFFFFFFFF), from, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            caption.setText(text);
        }
        if (indicator == null) return;
        for (int i = 0; i < indicator.getChildCount(); i++) {
            ((FrameLayout) indicator.getChildAt(i)).getChildAt(0)
                    .setBackgroundColor(i == page ? 0xFFFFFFFF : 0x4DFFFFFF);
        }
    }

    // ---- touch ----

    /** Stops the tab ViewPager from taking sideways swipes that belong to the hero. */
    @Override
    public boolean canScrollHorizontally(int direction) {
        return movies.size() > 1;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            dragging = false;
            boolean onRail = excluded != null && excluded.getVisibility() == VISIBLE
                    && downY >= excluded.getTop() && downY <= excluded.getBottom();
            eligible = movies.size() > 1 && !onRail;
        } else if (action == MotionEvent.ACTION_MOVE && startsDrag(event)) {
            return true;
        }
        return super.onInterceptTouchEvent(event);
    }

    private boolean startsDrag(MotionEvent event) {
        if (!eligible || dragging) return dragging;
        float dx = event.getX() - downX;
        if (Math.abs(dx) <= slop || Math.abs(dx) <= Math.abs(event.getY() - downY) * 1.2f) return false;
        dragging = true;
        if (settle != null) settle.cancel();
        startX = event.getX();
        startPosition = position;
        velocity = VelocityTracker.obtain();
        velocity.addMovement(event);
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        if (listener != null) listener.onInteraction();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        // Claim presses on empty artwork so the moves keep arriving here.
        if (action == MotionEvent.ACTION_DOWN) return eligible || super.onTouchEvent(event);
        if (action == MotionEvent.ACTION_MOVE) {
            if (!dragging) {
                startsDrag(event);
            } else if (isShowing()) {
                velocity.addMovement(event);
                float to = startPosition - (event.getX() - startX) / Math.max(1, getWidth());
                float last = movies.size() - 1;
                if (to < 0) to *= 0.3f;
                if (to > last) to = last + (to - last) * 0.3f;
                place(to);
            }
            return true;
        }
        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && dragging) {
            velocity.computeCurrentVelocity(1000);
            float speed = action == MotionEvent.ACTION_UP ? velocity.getXVelocity() : 0;
            velocity.recycle();
            velocity = null;
            dragging = false;
            if (isShowing()) {
                // A quick flick turns the page; a slow drag needs a quarter of the width.
                float moved = position - page;
                int target = speed < -minFling ? (int) Math.floor(position) + 1
                        : speed > minFling ? (int) Math.ceil(position) - 1
                        : moved > 0.25f ? (int) Math.ceil(position)
                        : moved < -0.25f ? (int) Math.floor(position)
                        : page;
                animateTo(Math.max(0, Math.min(movies.size() - 1, target)));
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
