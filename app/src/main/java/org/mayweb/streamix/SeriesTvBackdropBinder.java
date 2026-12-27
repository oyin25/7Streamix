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
 * TV series-page binder for the blended full-page backdrop layout.
 * Move this file into your real package before integrating it.
 */
public final class SeriesTvBackdropBinder {

    private SeriesTvBackdropBinder() {
    }

    @NonNull
    public static SeriesViews bind(@NonNull View root) {
        SeriesViews views = new SeriesViews();
        views.seriesBackdropImage = requireView(root, R.id.seriesBackdropImage);
        views.seriesBackdropOverlay = requireView(root, R.id.seriesBackdropOverlay);
        views.seriesBackdropSideScrim = requireView(root, R.id.seriesBackdropSideScrim);
        views.seriesBackdropBottomFade = requireView(root, R.id.seriesBackdropBottomFade);
        views.vscrollSeries = requireView(root, R.id.vscrollSeries);
        views.seriesRoot = requireView(root, R.id.seriesRoot);
        views.seriesHeader = requireView(root, R.id.seriesHeader);
        views.seriesPageTitle = requireView(root, R.id.seriesPageTitle);
        views.seriesPageSubtitle = requireView(root, R.id.seriesPageSubtitle);
        views.seriesChipScroll = requireView(root, R.id.seriesChipScroll);
        views.seriesChipContainer = requireView(root, R.id.seriesChipContainer);
        views.chipAll = requireView(root, R.id.chipAll);
        views.chipDrama = requireView(root, R.id.chipDrama);
        views.chipComedy = requireView(root, R.id.chipComedy);
        views.chipCrime = requireView(root, R.id.chipCrime);
        views.chipSciFi = requireView(root, R.id.chipSciFi);
        views.genreRowsRecyclerView = requireView(root, R.id.genreRowsRecyclerView);

        views.chips = new TextView[] {
                views.chipAll,
                views.chipDrama,
                views.chipComedy,
                views.chipCrime,
                views.chipSciFi
        };
        return views;
    }

    public static void applyBackdrop(
            @NonNull SeriesViews views,
            @NonNull SeriesBackdropContent content,
            @Nullable BackdropImageLoader loader
    ) {
        @DrawableRes int fallbackResId = content.fallbackResId != 0
                ? content.fallbackResId
                : R.drawable.series_backdrop_reference;

        CharSequence contentDescription = !TextUtils.isEmpty(content.contentDescription)
                ? content.contentDescription
                : views.seriesPageTitle.getText();
        views.seriesBackdropImage.setContentDescription(contentDescription);

        if (loader != null && !TextUtils.isEmpty(content.backdropSource)) {
            loader.load(views.seriesBackdropImage, content.backdropSource, fallbackResId);
        } else {
            Drawable fallback = ContextCompat.getDrawable(
                    views.seriesBackdropImage.getContext(),
                    fallbackResId
            );
            views.seriesBackdropImage.setImageDrawable(fallback);
        }
    }

    public static void setSelectedChip(@NonNull SeriesViews views, @IdRes int selectedChipId) {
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

    public static final class SeriesBackdropContent {
        @DrawableRes public int fallbackResId;
        @Nullable public String backdropSource;
        @Nullable public CharSequence contentDescription;
    }

    public static final class SeriesViews {
        public ImageView seriesBackdropImage;
        public View seriesBackdropOverlay;
        public View seriesBackdropSideScrim;
        public View seriesBackdropBottomFade;
        public NestedScrollView vscrollSeries;
        public View seriesRoot;
        public View seriesHeader;
        public TextView seriesPageTitle;
        public TextView seriesPageSubtitle;
        public View seriesChipScroll;
        public View seriesChipContainer;
        public TextView chipAll;
        public TextView chipDrama;
        public TextView chipComedy;
        public TextView chipCrime;
        public TextView chipSciFi;
        public RecyclerView genreRowsRecyclerView;

        TextView[] chips;
    }
}
