package org.mayweb.streamix.youtube;

import android.graphics.Outline;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions;

import org.mayweb.streamix.Movie;
import org.mayweb.streamix.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Landscape (16:9) card adapter for YouTube videos.
 * Used by Home rows and the Search "On YouTube" row.
 * Separate from PosterAdapter on purpose: PosterAdapter is built around TMDb
 * ids and 2:3 portrait posters.
 */
public class YouTubeVideoAdapter extends RecyclerView.Adapter<YouTubeVideoAdapter.Holder> {

    private final List<Movie> items = new ArrayList<Movie>();
    private final boolean tvLayout;

    public YouTubeVideoAdapter(List<Movie> movies, boolean tvLayout) {
        if (movies != null) items.addAll(movies);
        this.tvLayout = tvLayout;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_youtube_video, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull final Holder holder, int position) {
        final Movie movie = items.get(position);
        final android.content.Context context = holder.itemView.getContext();
        float density = context.getResources().getDisplayMetrics().density;

        // ---- size: phone ~64% of the screen, TV fixed ----
        int cardWidth;
        if (tvLayout) {
            cardWidth = Math.round(300f * density);
        } else {
            int screen = context.getResources().getDisplayMetrics().widthPixels;
            cardWidth = Math.round(screen * 0.64f);
            cardWidth = Math.max(Math.round(220f * density), Math.min(cardWidth, Math.round(340f * density)));
        }
        int pad = Math.round(3f * density);
        int thumbWidth = cardWidth - pad * 2;
        int thumbHeight = Math.round(thumbWidth * 9f / 16f);

        ViewGroup.LayoutParams cardParams = holder.card.getLayoutParams();
        if (cardParams == null) {
            cardParams = new RecyclerView.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        } else {
            cardParams.width = cardWidth;
        }
        holder.card.setLayoutParams(cardParams);

        ViewGroup.LayoutParams thumbParams = holder.thumbContainer.getLayoutParams();
        thumbParams.height = thumbHeight;
        holder.thumbContainer.setLayoutParams(thumbParams);

        // ---- content ----
        holder.title.setText(movie.getTitle());
        String channel = movie.getYoutubeChannel();
        holder.channel.setText(channel);
        holder.channel.setVisibility(channel.isEmpty() ? View.GONE : View.VISIBLE);

        String poster = movie.getPosterUrl();
        final String fallback = YouTubeVideo.fallbackThumbnail(movie.getYoutubeVideoId());

        Glide.with(holder.thumb)
                .load(poster == null || poster.isEmpty() ? fallback : poster)
                .error(Glide.with(holder.thumb).load(fallback))
                .centerCrop()
                .transition(DrawableTransitionOptions.withCrossFade(150))
                .into(holder.thumb);

        // ---- click / TV focus ----
        holder.card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                YouTubeDetailsActivity.open(v.getContext(), movie);
            }
        });

        holder.card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.animate().scaleX(hasFocus ? 1.04f : 1f).scaleY(hasFocus ? 1.04f : 1f)
                        .setDuration(120).start();
            }
        });
    }

    @Override
    public void onViewRecycled(@NonNull Holder holder) {
        super.onViewRecycled(holder);
        Glide.with(holder.thumb).clear(holder.thumb);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final View card;
        final FrameLayout thumbContainer;
        final ImageView thumb;
        final TextView title;
        final TextView channel;

        Holder(@NonNull View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.youtube_card);
            thumbContainer = itemView.findViewById(R.id.youtube_thumb_container);
            thumb = itemView.findViewById(R.id.youtube_thumb);
            title = itemView.findViewById(R.id.youtube_title);
            channel = itemView.findViewById(R.id.youtube_channel);

            final float radius = 12f * itemView.getResources().getDisplayMetrics().density;
            thumbContainer.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            thumbContainer.setClipToOutline(true);
        }
    }
}
