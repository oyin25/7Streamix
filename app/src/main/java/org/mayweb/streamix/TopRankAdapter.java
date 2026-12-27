package org.mayweb.streamix;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityOptionsCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.util.ArrayList;

public class TopRankAdapter
extends RecyclerView.Adapter<TopRankAdapter.TopViewHolder> {

    private final ArrayList<Movie> movieList;

    /*
     * ProviderActivity = true
     * Existing Home Top 10 = false
     */
    private final boolean useShimmer;


    // ============================================================
    // CONSTRUCTORS
    // ============================================================

    public TopRankAdapter(
        ArrayList<Movie> movieList
    ) {

        this(
            movieList,
            false
        );
    }


    public TopRankAdapter(
        ArrayList<Movie> movieList,
        boolean useShimmer
    ) {

        this.movieList =
            movieList;

        this.useShimmer =
            useShimmer;
    }


    // ============================================================
    // CREATE
    // ============================================================

    @NonNull
    @Override
    public TopViewHolder onCreateViewHolder(
        @NonNull ViewGroup parent,
        int viewType
    ) {

        View view =
            LayoutInflater
                .from(
                    parent.getContext()
                )
                .inflate(
                    R.layout.item_top_rank_movie,
                    parent,
                    false
                );


        return new TopViewHolder(
            view
        );
    }


    // ============================================================
    // BIND
    // ============================================================

    @Override
    public void onBindViewHolder(
        @NonNull final TopViewHolder holder,
        int position
    ) {

        if (
            movieList == null ||
            position < 0 ||
            position >= movieList.size()
        ) {
            return;
        }


        final Movie movie =
            movieList.get(
                position
            );


        if (movie == null) {

            resetHolder(
                holder
            );

            return;
        }


        holder.topNumber
            .setText(
                String.valueOf(
                    position + 1
                )
            );


        holder.itemView
            .setFocusable(
                true
            );


        holder.itemView
            .setFocusableInTouchMode(
                false
            );


        holder.itemView
            .setClickable(
                true
            );


        String posterUrl =
            movie.getPosterUrl();


        if (posterUrl == null) {
            posterUrl = "";
        }


        posterUrl =
            posterUrl.trim();


        final String finalPosterUrl =
            posterUrl;


        final String transitionName =
            "poster_"
            + safeMediaType(
                movie.getMediaType()
            )
            + "_"
            + movie.getTmdbId();


        final String bindingKey =
            safeMediaType(
                movie.getMediaType()
            )
            + "_"
            + movie.getTmdbId()
            + "_"
            + finalPosterUrl;


        holder.boundImageKey =
            bindingKey;


        if (
            Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.LOLLIPOP
        ) {

            holder.posterImage
                .setTransitionName(
                    transitionName
                );
        }


        bindPoster(
            holder,
            finalPosterUrl,
            bindingKey
        );


        bindClick(
            holder,
            movie,
            transitionName
        );
    }


    // ============================================================
    // POSTER
    // ============================================================

    private void bindPoster(
        @NonNull final TopViewHolder holder,
        @NonNull String posterUrl,
        @NonNull final String bindingKey
    ) {

        Context context =
            holder.posterImage
                .getContext();


        Glide.with(context)
            .clear(
                holder.posterImage
            );


        holder.posterImage
            .animate()
            .cancel();


        holder.posterSkeleton
            .animate()
            .cancel();


        holder.posterImage
            .setBackgroundColor(
                Color.TRANSPARENT
            );


        // ========================================================
        // SHIMMER MODE
        // ========================================================

        if (useShimmer) {

            holder.posterImage
                .setImageDrawable(
                    null
                );


            holder.posterImage
                .setVisibility(
                    View.INVISIBLE
                );


            holder.posterImage
                .setAlpha(
                    0f
                );


            holder.posterSkeleton
                .setAlpha(
                    1f
                );


            holder.posterSkeleton
                .setVisibility(
                    View.VISIBLE
                );


            holder.posterSkeleton
                .startShimmer();


            if (posterUrl.isEmpty()) {

                showPosterFailure(
                    holder
                );

                return;
            }


            Glide.with(context)
                .load(
                    posterUrl
                )
                .centerCrop()
                .dontAnimate()
                .listener(
                    new RequestListener<Drawable>() {

                        @Override
                        public boolean onLoadFailed(
                            @Nullable GlideException e,
                            Object model,
                            Target<Drawable> target,
                            boolean isFirstResource
                        ) {

                            /*
                             * RecyclerView may have reused this
                             * holder for another movie already.
                             */
                            if (
                                !bindingKey.equals(
                                    holder.boundImageKey
                                )
                            ) {

                                return false;
                            }


                            showPosterFailure(
                                holder
                            );


                            return false;
                        }


                        @Override
                        public boolean onResourceReady(
                            Drawable resource,
                            Object model,
                            Target<Drawable> target,
                            DataSource dataSource,
                            boolean isFirstResource
                        ) {

                            if (
                                !bindingKey.equals(
                                    holder.boundImageKey
                                )
                            ) {

                                return false;
                            }


                            showPosterLoaded(
                                holder
                            );


                            return false;
                        }
                    }
                )
                .into(
                    holder.posterImage
                );


            return;
        }


        // ========================================================
        // NORMAL PLACEHOLDER MODE
        // ========================================================

        holder.posterSkeleton
            .stopShimmer();


        holder.posterSkeleton
            .setVisibility(
                View.GONE
            );


        holder.posterImage
            .setVisibility(
                View.VISIBLE
            );


        holder.posterImage
            .setAlpha(
                1f
            );


        if (!posterUrl.isEmpty()) {

            Glide.with(context)
                .load(
                    posterUrl
                )
                .placeholder(
                    R.drawable.streamix_overlay_1
                )
                .error(
                    R.drawable.streamix_overlay_1
                )
                .centerCrop()
                .dontAnimate()
                .into(
                    holder.posterImage
                );

        } else {

            holder.posterImage
                .setImageResource(
                    R.drawable.streamix_overlay_1
                );
        }
    }


    // ============================================================
    // IMAGE SUCCESS
    // ============================================================

    private void showPosterLoaded(
        @NonNull final TopViewHolder holder
    ) {

        holder.posterImage
            .setBackgroundColor(
                Color.TRANSPARENT
            );


        holder.posterImage
            .setVisibility(
                View.VISIBLE
            );


        holder.posterImage
            .setAlpha(
                0f
            );


        holder.posterImage
            .animate()
            .alpha(
                1f
            )
            .setDuration(
                180L
            )
            .start();


        holder.posterSkeleton
            .animate()
            .alpha(
                0f
            )
            .setDuration(
                140L
            )
            .withEndAction(
                new Runnable() {

                    @Override
                    public void run() {

                        holder.posterSkeleton
                            .stopShimmer();


                        holder.posterSkeleton
                            .setVisibility(
                                View.GONE
                            );


                        holder.posterSkeleton
                            .setAlpha(
                                1f
                            );
                    }
                }
            )
            .start();
    }


    // ============================================================
    // IMAGE FAILURE
    // ============================================================

    private void showPosterFailure(
        @NonNull TopViewHolder holder
    ) {

        holder.posterSkeleton
            .animate()
            .cancel();


        holder.posterSkeleton
            .stopShimmer();


        holder.posterSkeleton
            .setVisibility(
                View.GONE
            );


        holder.posterSkeleton
            .setAlpha(
                1f
            );


        holder.posterImage
            .animate()
            .cancel();


        holder.posterImage
            .setImageDrawable(
                null
            );


        holder.posterImage
            .setVisibility(
                View.VISIBLE
            );


        holder.posterImage
            .setAlpha(
                1f
            );


        /*
         * Neutral fallback.
         *
         * We deliberately do NOT show the old
         * red Streamix placeholder in shimmer mode.
         */
        holder.posterImage
            .setBackgroundColor(
                Color.parseColor(
                    "#151515"
                )
            );
    }


    // ============================================================
    // CLICK
    // ============================================================

    private void bindClick(
        @NonNull final TopViewHolder holder,
        @NonNull final Movie movie,
        @NonNull final String transitionName
    ) {

        holder.itemView
            .setOnClickListener(
                new View.OnClickListener() {

                    @Override
                    public void onClick(
                        View view
                    ) {

                        if (
                            movie.getTmdbId() == 0
                        ) {
                            return;
                        }


                        Context context =
                            view.getContext();


                        String mediaType =
                            safeMediaType(
                                movie.getMediaType()
                            );


                        Intent intent =
                            new Intent(
                                context,
                                DetailsActivity.class
                            );


                        intent.putExtra(
                            "media_id",
                            movie.getTmdbId()
                        );


                        intent.putExtra(
                            "media_type",
                            mediaType
                        );


                        intent.putExtra(
                            "title",
                            safeValue(
                                movie.getTitle()
                            )
                        );


                        intent.putExtra(
                            "overview",
                            safeValue(
                                movie.getOverview()
                            )
                        );


                        intent.putExtra(
                            "poster_url",
                            safeValue(
                                movie.getPosterUrl()
                            )
                        );


                        intent.putExtra(
                            "backdrop_url",
                            safeValue(
                                movie.getBackdropUrl()
                            )
                        );


                        intent.putExtra(
                            "transition_name",
                            transitionName
                        );


                        if (
                            Build.VERSION.SDK_INT >=
                            Build.VERSION_CODES.LOLLIPOP
                            &&
                            context instanceof Activity
                        ) {

                            Bundle options =
                                ActivityOptionsCompat
                                    .makeSceneTransitionAnimation(
                                        (Activity) context,
                                        holder.posterImage,
                                        transitionName
                                    )
                                    .toBundle();


                            context.startActivity(
                                intent,
                                options
                            );

                        } else {

                            context.startActivity(
                                intent
                            );
                        }
                    }
                }
            );
    }


    // ============================================================
    // HELPERS
    // ============================================================

    private String safeMediaType(
        String value
    ) {

        if (
            value == null ||
            value.trim().isEmpty() ||
            "null".equalsIgnoreCase(
                value.trim()
            )
        ) {

            return "movie";
        }


        String normalized =
            value.trim()
                .toLowerCase();


        if (
            "tv".equals(normalized) ||
            "tv_show".equals(normalized) ||
            "tvshow".equals(normalized) ||
            "series".equals(normalized) ||
            "show".equals(normalized)
        ) {

            return "tv";
        }


        return "movie";
    }


    private String safeValue(
        String value
    ) {

        if (value == null) {
            return "";
        }


        return value.trim();
    }


    // ============================================================
    // COUNT
    // ============================================================

    @Override
    public int getItemCount() {

        if (movieList == null) {
            return 0;
        }


        return Math.min(
            movieList.size(),
            10
        );
    }


    // ============================================================
    // RECYCLE
    // ============================================================

    @Override
    public void onViewRecycled(
        @NonNull TopViewHolder holder
    ) {

        super.onViewRecycled(
            holder
        );


        Glide.with(
            holder.posterImage
                .getContext()
        )
        .clear(
            holder.posterImage
        );


        holder.boundImageKey =
            "";


        holder.itemView
            .setOnClickListener(
                null
            );


        holder.posterImage
            .animate()
            .cancel();


        holder.posterImage
            .setImageDrawable(
                null
            );


        holder.posterImage
            .setBackgroundColor(
                Color.TRANSPARENT
            );


        holder.posterImage
            .setVisibility(
                View.VISIBLE
            );


        holder.posterImage
            .setAlpha(
                1f
            );


        holder.posterSkeleton
            .animate()
            .cancel();


        holder.posterSkeleton
            .stopShimmer();


        holder.posterSkeleton
            .setVisibility(
                View.GONE
            );


        holder.posterSkeleton
            .setAlpha(
                1f
            );
    }


    private void resetHolder(
        @NonNull TopViewHolder holder
    ) {

        Glide.with(
            holder.posterImage
                .getContext()
        )
        .clear(
            holder.posterImage
        );


        holder.boundImageKey =
            "";


        holder.topNumber
            .setText("");


        holder.posterSkeleton
            .stopShimmer();


        holder.posterSkeleton
            .setVisibility(
                View.GONE
            );


        holder.posterImage
            .setImageDrawable(
                null
            );


        holder.posterImage
            .setBackgroundColor(
                Color.parseColor(
                    "#151515"
                )
            );


        holder.itemView
            .setOnClickListener(
                null
            );
    }


    // ============================================================
    // HOLDER
    // ============================================================

    public static class TopViewHolder
    extends RecyclerView.ViewHolder {

        final TopNumberTextView topNumber;

        final ImageView posterImage;

        final SkeletonShimmerView posterSkeleton;

        String boundImageKey =
            "";


        public TopViewHolder(
            @NonNull View itemView
        ) {

            super(
                itemView
            );


            topNumber =
                itemView.findViewById(
                    R.id.topRankNumber
                );


            posterImage =
                itemView.findViewById(
                    R.id.posterImage
                );


            posterSkeleton =
                itemView.findViewById(
                    R.id.topPosterSkeleton
                );
        }
    }
}