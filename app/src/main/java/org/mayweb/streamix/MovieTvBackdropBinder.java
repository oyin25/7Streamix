package org.mayweb.streamix;

import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

/**
 * TV movie-page binder for the blended full-page backdrop layout.
 * Move this file into your real package before integrating it.
 */
public final class MovieTvBackdropBinder {

    private MovieTvBackdropBinder() {
    }

    @NonNull
    public static MovieViews bind(@NonNull View root) {
        MovieViews views = new MovieViews();
        views.movieBackdropImage = requireView(root, R.id.movieBackdropImage);
        views.movieBackdropOverlay = requireView(root, R.id.movieBackdropOverlay);
        views.movieBackdropSideScrim = requireView(root, R.id.movieBackdropSideScrim);
        views.movieBackdropBottomFade = requireView(root, R.id.movieBackdropBottomFade);
        views.vscrollMovie = requireView(root, R.id.vscrollMovie);
        views.movieRoot = requireView(root, R.id.movieRoot);
        views.movieHeader = requireView(root, R.id.movieHeader);
        views.moviePageTitle = requireView(root, R.id.moviePageTitle);
        views.moviePageSubtitle = requireView(root, R.id.moviePageSubtitle);
        views.movieChipScroll = requireView(root, R.id.movieChipScroll);
        views.movieChipContainer = requireView(root, R.id.movieChipContainer);
        views.chipAll = requireView(root, R.id.chipAll);
        views.chipAction = requireView(root, R.id.chipAction);
        views.chipComedy = requireView(root, R.id.chipComedy);
        views.chipHorror = requireView(root, R.id.chipHorror);
        views.chipSciFi = requireView(root, R.id.chipSciFi);
        views.genreRowsRecyclerView = requireView(root, R.id.genreRowsRecyclerView);

        views.chips = new TextView[] {
                views.chipAll,
                views.chipAction,
                views.chipComedy,
                views.chipHorror,
                views.chipSciFi
        };
        return views;
    }

    public static void applyBackdrop(
            @NonNull MovieViews views,
            @NonNull MovieBackdropContent content,
            @Nullable BackdropImageLoader loader
    ) {
        @DrawableRes int fallbackResId = content.fallbackResId != 0
                ? content.fallbackResId
                : R.drawable.movie_backdrop_reference;

        CharSequence contentDescription = !TextUtils.isEmpty(content.contentDescription)
                ? content.contentDescription
                : views.moviePageTitle.getText();
        views.movieBackdropImage.setContentDescription(contentDescription);

        if (loader != null && !TextUtils.isEmpty(content.backdropSource)) {
            loader.load(views.movieBackdropImage, content.backdropSource, fallbackResId);
        } else {
            Drawable fallback = ContextCompat.getDrawable(
                    views.movieBackdropImage.getContext(),
                    fallbackResId
            );
            views.movieBackdropImage.setImageDrawable(fallback);
        }
    }

    public static void setSelectedChip(@NonNull MovieViews views, @IdRes int selectedChipId) {
        boolean matched = false;
        for (TextView chip : views.chips) {
            boolean selected = chip.getId() == selectedChipId;
            chip.setSelected(selected);
            chip.setActivated(selected);
            matched = matched || selected;
        }

        if (!matched) {
            views.chipAll.setSelected(true);
            views.chipAll.setActivated(true);
        }
    }

    @NonNull
    private static <T extends View> T requireView(@NonNull View root, @IdRes int id) {
        T view = root.findViewById(id);
        if (view == null) {
            throw new IllegalStateException("Missing required view ID: " + id);
        }
        return view;
    }

    public interface BackdropImageLoader {
        void load(@NonNull ImageView target, @NonNull String source, @DrawableRes int fallbackResId);
    }

    public static final class MovieBackdropContent {
        @DrawableRes public int fallbackResId;
        @Nullable public String backdropSource;
        @Nullable public CharSequence contentDescription;
    }

    public static final class MovieViews {
        public ImageView movieBackdropImage;
        public View movieBackdropOverlay;
        public View movieBackdropSideScrim;
        public View movieBackdropBottomFade;
        public NestedScrollView vscrollMovie;
        public View movieRoot;
        public View movieHeader;
        public TextView moviePageTitle;
        public TextView moviePageSubtitle;
        public View movieChipScroll;
        public View movieChipContainer;
        public TextView chipAll;
        public TextView chipAction;
        public TextView chipComedy;
        public TextView chipHorror;
        public TextView chipSciFi;
        public RecyclerView genreRowsRecyclerView;

        TextView[] chips;
    }
}
