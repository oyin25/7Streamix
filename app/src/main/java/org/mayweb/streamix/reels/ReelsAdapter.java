package org.mayweb.streamix.reels;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.TextUtils;
import android.transition.TransitionManager;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.media3.ui.PlayerView;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.mayweb.streamix.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ReelsAdapter extends RecyclerView.Adapter<ReelsAdapter.ReelViewHolder> {

    public interface Listener {
        void onTogglePlayback(ReelViewHolder holder);
        void onWatchClicked(ReelItem item);
        void onDetailsClicked(ReelItem item);
        void onShareClicked(ReelItem item);
        void onLikeChanged(ReelItem item);
        void onSaveChanged(ReelItem item);
    }

    private final List<ReelItem> items = new ArrayList<>();
    private final Listener listener;

    public ReelsAdapter(Listener listener) {
        this.listener = listener;
        setHasStableIds(true);
    }

    public void setItems(List<ReelItem> newItems) {
        items.clear();
        if (newItems != null) items.addAll(newItems);
        notifyDataSetChanged();
    }

    public void addItems(List<ReelItem> more) {
        if (more == null || more.isEmpty()) return;
        int start = items.size();
        items.addAll(more);
        notifyItemRangeInserted(start, more.size());
    }

    public ReelItem getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        ReelItem item = items.get(position);
        if (item.id != null) return item.id.hashCode();
        if (item.tmdbId > 0) return (item.mediaType == null ? 0 : item.mediaType.hashCode()) * 31L + item.tmdbId;
        return RecyclerView.NO_ID - position;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public ReelViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_reel, parent, false);
        return new ReelViewHolder(view, listener);
    }

    @Override
    public void onBindViewHolder(@NonNull ReelViewHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public void onViewRecycled(@NonNull ReelViewHolder holder) {
        holder.recycle();
        super.onViewRecycled(holder);
    }

    public static class ReelViewHolder extends RecyclerView.ViewHolder implements View.OnClickListener {

        private static final int OVERVIEW_COLLAPSED_LINES = 2;
        private static final int OVERVIEW_EXPANDED_LINES = 8;

        public final PlayerView playerView;

        private final View gestureSurface;
        private final ImageView poster;
        private final ImageView pauseIndicator;
        private final ImageView likeBurst;
        private final ProgressBar buffering;
        private final LinearLayout chips;
        private final View ratingGroup;
        private final TextView title;
        private final TextView rating;
        private final TextView year;
        private final TextView runtime;
        private final TextView age;
        private final TextView overview;
        private final TextView likeCount;
        private final TextView saveLabel;
        private final ImageButton btnLike;
        private final ImageButton btnSave;
        private final ImageButton btnShare;
        private final ImageButton btnDetails;
        private final View btnWatch;
        private final Listener listener;

        private ReelItem item;
        private boolean overviewExpanded;

        @SuppressLint("ClickableViewAccessibility")
        ReelViewHolder(@NonNull View v, Listener listener) {
            super(v);
            this.listener = listener;

            playerView = v.findViewById(R.id.reel_player);
            gestureSurface = v.findViewById(R.id.reel_gesture_surface);
            poster = v.findViewById(R.id.reel_poster);
            pauseIndicator = v.findViewById(R.id.reel_pause_indicator);
            likeBurst = v.findViewById(R.id.reel_like_burst);
            buffering = v.findViewById(R.id.reel_buffering);
            chips = v.findViewById(R.id.reel_chips);
            ratingGroup = v.findViewById(R.id.reel_rating_group);
            title = v.findViewById(R.id.reel_title);
            rating = v.findViewById(R.id.reel_rating);
            year = v.findViewById(R.id.reel_year);
            runtime = v.findViewById(R.id.reel_runtime);
            age = v.findViewById(R.id.reel_age);
            overview = v.findViewById(R.id.reel_overview);
            likeCount = v.findViewById(R.id.reel_like_count);
            saveLabel = v.findViewById(R.id.reel_save_label);
            btnLike = v.findViewById(R.id.reel_btn_like);
            btnSave = v.findViewById(R.id.reel_btn_save);
            btnShare = v.findViewById(R.id.reel_btn_share);
            btnDetails = v.findViewById(R.id.reel_btn_details);
            btnWatch = v.findViewById(R.id.reel_btn_watch);

            btnLike.setOnClickListener(this);
            btnSave.setOnClickListener(this);
            btnShare.setOnClickListener(this);
            btnDetails.setOnClickListener(this);
            btnWatch.setOnClickListener(this);
            overview.setOnClickListener(this);

            final GestureDetector detector = new GestureDetector(v.getContext(),
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onDown(MotionEvent e) {
                            return true;
                        }

                        @Override
                        public boolean onSingleTapConfirmed(MotionEvent e) {
                            ReelViewHolder.this.listener.onTogglePlayback(ReelViewHolder.this);
                            return true;
                        }

                        @Override
                        public boolean onDoubleTap(MotionEvent e) {
                            likeFromDoubleTap();
                            return true;
                        }
                    });

            gestureSurface.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View view, MotionEvent event) {
                    return detector.onTouchEvent(event);
                }
            });
        }

        void bind(ReelItem item) {
            this.item = item;
            Context ctx = itemView.getContext();
            overviewExpanded = false;

            if (!TextUtils.isEmpty(item.posterUrl)) {
                Glide.with(itemView).load(item.posterUrl).centerCrop().into(poster);
            } else {
                Glide.with(itemView).clear(poster);
                poster.setImageDrawable(null);
            }

            title.setText(TextUtils.isEmpty(item.title) ? "" : item.title);
            bindMeta(ctx);
            bindChips(ctx);

            overview.setText(item.overview);
            overview.setMaxLines(OVERVIEW_COLLAPSED_LINES);
            overview.setVisibility(TextUtils.isEmpty(item.overview) ? View.GONE : View.VISIBLE);

            renderLike(false);
            renderSave(false);
            resetPlaybackState();
        }

        private void bindMeta(Context ctx) {
            boolean hasRating = item.rating > 0f;
            ratingGroup.setVisibility(hasRating ? View.VISIBLE : View.GONE);
            if (hasRating) rating.setText(ctx.getString(R.string.reels_rating_format, item.rating));
            setTextOrGone(year, item.year);
            setTextOrGone(runtime, formatRuntime(ctx, item.runtimeMinutes));
            setTextOrGone(age, item.ageRating);
        }

        private void bindChips(Context ctx) {
            chips.removeAllViews();
            int count = item.genres == null ? 0 : Math.min(3, item.genres.size());
            LayoutInflater inflater = LayoutInflater.from(ctx);
            for (int i = 0; i < count; i++) {
                TextView chip = (TextView) inflater.inflate(R.layout.item_reel_chip, chips, false);
                chip.setText(item.genres.get(i));
                chips.addView(chip);
            }
            chips.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
        }

        public void showVideo() {
            playerView.animate().cancel();
            playerView.animate()
                    .alpha(1f)
                    .setDuration(220)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        public void hideVideo() {
            playerView.animate().cancel();
            playerView.setAlpha(0f);
        }

        public void setBuffering(boolean isBuffering) {
            buffering.setVisibility(isBuffering ? View.VISIBLE : View.GONE);
        }

        public void setPausedIndicator(boolean paused) {
            pauseIndicator.animate().cancel();
            if (paused) {
                pauseIndicator.setScaleX(0.82f);
                pauseIndicator.setScaleY(0.82f);
                pauseIndicator.animate()
                        .alpha(1f).scaleX(1f).scaleY(1f)
                        .setDuration(160)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else {
                pauseIndicator.animate()
                        .alpha(0f)
                        .setDuration(140)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        }

        public void resetPlaybackState() {
            hideVideo();
            setBuffering(false);
            pauseIndicator.animate().cancel();
            pauseIndicator.setAlpha(0f);
            likeBurst.animate().cancel();
            likeBurst.setAlpha(0f);
        }

        void recycle() {
            Glide.with(itemView).clear(poster);
            resetPlaybackState();
            playerView.setPlayer(null);
            item = null;
        }

        @Override
        public void onClick(View v) {
            if (item == null) return;
            int id = v.getId();
            if (id == R.id.reel_btn_watch) {
                listener.onWatchClicked(item);
            } else if (id == R.id.reel_btn_details) {
                listener.onDetailsClicked(item);
            } else if (id == R.id.reel_btn_share) {
                listener.onShareClicked(item);
            } else if (id == R.id.reel_btn_like) {
                toggleLike();
            } else if (id == R.id.reel_btn_save) {
                toggleSave();
            } else if (id == R.id.reel_overview) {
                toggleOverview();
            }
        }

        private void toggleLike() {
            item.liked = !item.liked;
            item.likeCount = Math.max(0, item.likeCount + (item.liked ? 1 : -1));
            renderLike(true);
            listener.onLikeChanged(item);
        }

        private void toggleSave() {
            item.saved = !item.saved;
            renderSave(true);
            listener.onSaveChanged(item);
        }

        private void toggleOverview() {
            overviewExpanded = !overviewExpanded;
            if (itemView instanceof ViewGroup) {
                TransitionManager.beginDelayedTransition((ViewGroup) itemView);
            }
            overview.setMaxLines(overviewExpanded ? OVERVIEW_EXPANDED_LINES : OVERVIEW_COLLAPSED_LINES);
        }

        private void likeFromDoubleTap() {
            if (item == null) return;
            if (!item.liked) toggleLike();

            likeBurst.animate().cancel();
            likeBurst.setScaleX(0.6f);
            likeBurst.setScaleY(0.6f);
            likeBurst.setAlpha(0f);
            likeBurst.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(180)
                    .setInterpolator(new OvershootInterpolator(1.6f))
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            likeBurst.animate()
                                    .alpha(0f)
                                    .setStartDelay(260)
                                    .setDuration(220)
                                    .setInterpolator(new DecelerateInterpolator())
                                    .start();
                        }
                    })
                    .start();
        }

        private void renderLike(boolean animate) {
            btnLike.setImageResource(item.liked ? R.drawable.ic_reel_heart_filled : R.drawable.ic_reel_heart);
            likeCount.setText(formatCount(item.likeCount));
            if (animate) pop(btnLike);
        }

        private void renderSave(boolean animate) {
            btnSave.setImageResource(item.saved ? R.drawable.ic_reel_bookmark_filled : R.drawable.ic_reel_bookmark);
            saveLabel.setText(item.saved ? R.string.reels_saved : R.string.reels_save);
            if (animate) pop(btnSave);
        }

        private static void pop(final View v) {
            v.animate().cancel();
            v.animate()
                    .scaleX(1.22f).scaleY(1.22f)
                    .setDuration(100)
                    .setInterpolator(new DecelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            v.animate()
                                    .scaleX(1f).scaleY(1f)
                                    .setDuration(180)
                                    .setInterpolator(new OvershootInterpolator(2f))
                                    .start();
                        }
                    })
                    .start();
        }
    }

    private static void setTextOrGone(TextView view, String text) {
        if (TextUtils.isEmpty(text)) {
            view.setVisibility(View.GONE);
        } else {
            view.setText(text);
            view.setVisibility(View.VISIBLE);
        }
    }

    private static String formatRuntime(Context ctx, int minutes) {
        if (minutes <= 0) return null;
        int h = minutes / 60;
        int m = minutes % 60;
        if (h == 0) return ctx.getString(R.string.reels_runtime_minutes, m);
        if (m == 0) return ctx.getString(R.string.reels_runtime_hours, h);
        return ctx.getString(R.string.reels_runtime_hours_minutes, h, m);
    }

    static String formatCount(int n) {
        if (n < 1000) return String.valueOf(n);
        if (n < 1000000) return trimZero(n / 1000f) + "K";
        return trimZero(n / 1000000f) + "M";
    }

    private static String trimZero(float value) {
        String s = String.format(Locale.US, "%.1f", value);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }
}
