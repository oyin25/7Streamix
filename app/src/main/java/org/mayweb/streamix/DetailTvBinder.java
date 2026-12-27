package org.mayweb.streamix;

import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.cardview.widget.CardView;
import androidx.core.content.ContextCompat;
import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

/**
 * Optional TV helper for the details screen.
 * Keeps focus routing lightweight and supports fallback art loading.
 */
public final class DetailTvBinder {

    private DetailTvBinder() {
    }

    @NonNull
    public static DetailViews bind(@NonNull View root) {
        DetailViews views = new DetailViews();
        views.detailScroll = requireView(root, R.id.detailScroll);
        views.detailRoot = requireView(root, R.id.detailRoot);
        views.detailHeader = requireView(root, R.id.detailHeader);
        views.detailBackdropImage = requireView(root, R.id.detailBackdropImage);
        views.detailGradient = requireView(root, R.id.detailGradient);
        views.btnBack = requireView(root, R.id.btnBack);
        views.imageview5 = requireView(root, R.id.imageview5);
        views.detailHeaderContent = requireView(root, R.id.detailHeaderContent);
        views.detailPosterImage = requireView(root, R.id.detailPosterImage);
        views.detailTitleBox = requireView(root, R.id.detailTitleBox);
        views.detailTitle = requireView(root, R.id.detailTitle);
        views.detailMeta = requireView(root, R.id.detailMeta);
        views.detailRating = requireView(root, R.id.detailRating);
        views.detailButtons = requireView(root, R.id.detailButtons);
        views.detailPlayButton = requireView(root, R.id.detailPlayButton);
        views.imageview4 = requireView(root, R.id.imageview4);
        views.textview7 = requireView(root, R.id.textview7);
        views.detailSaveButton = requireView(root, R.id.detailSaveButton);
        views.textview8 = requireView(root, R.id.textview8);
        views.detailOverview = requireView(root, R.id.detailOverview);
        views.trailerSection = requireView(root, R.id.trailerSection);
        views.trailerTitle = requireView(root, R.id.trailerTitle);
        views.trailerRecyclerView = requireView(root, R.id.trailerRecyclerView);
        views.castTitle = requireView(root, R.id.castTitle);
        views.castRecyclerView = requireView(root, R.id.castRecyclerView);
        views.recommendationTitle = requireView(root, R.id.recommendationTitle);
        views.recommendationRecyclerView = requireView(root, R.id.recommendationRecyclerView);
        return views;
    }

    public static void applyArtwork(
            @NonNull DetailViews views,
            @NonNull DetailArtContent content,
            @Nullable ImageLoader loader
    ) {
        bindImage(
                views.detailBackdropImage,
                content.backdropSource,
                content.backdropFallbackResId != 0 ? content.backdropFallbackResId : R.drawable.detail_backdrop_placeholder,
                loader
        );
        bindImage(
                views.detailPosterImage,
                content.posterSource,
                content.posterFallbackResId != 0 ? content.posterFallbackResId : R.drawable.detail_poster_placeholder,
                loader
        );
    }

    public static void configureFocus(@NonNull DetailViews views) {
        syncFocusTargets(views);
    }

    public static void syncFocusTargets(@NonNull DetailViews views) {
        View firstTarget = findFirstVisibleTarget(views);
        int firstTargetId = firstTarget.getId();

        views.btnBack.setNextFocusDownId(views.detailPlayButton.getId());
        views.btnBack.setNextFocusRightId(views.detailPlayButton.getId());

        views.detailPlayButton.setNextFocusUpId(views.btnBack.getId());
        views.detailPlayButton.setNextFocusLeftId(views.btnBack.getId());
        views.detailPlayButton.setNextFocusRightId(views.detailSaveButton.getId());
        views.detailPlayButton.setNextFocusDownId(firstTargetId);

        views.detailSaveButton.setNextFocusUpId(views.btnBack.getId());
        views.detailSaveButton.setNextFocusLeftId(views.detailPlayButton.getId());
        views.detailSaveButton.setNextFocusDownId(firstTargetId);
    }

    private static void bindImage(
            @NonNull ImageView target,
            @Nullable String source,
            @DrawableRes int fallbackResId,
            @Nullable ImageLoader loader
    ) {
        if (loader != null && !TextUtils.isEmpty(source)) {
            loader.load(target, source, fallbackResId);
            return;
        }

        Drawable fallback = ContextCompat.getDrawable(target.getContext(), fallbackResId);
        target.setImageDrawable(fallback);
    }

    @NonNull
    private static View findFirstVisibleTarget(@NonNull DetailViews views) {
        if (views.trailerSection.getVisibility() == View.VISIBLE
                && views.trailerRecyclerView.getVisibility() == View.VISIBLE) {
            return views.trailerRecyclerView;
        }
        if (views.castRecyclerView.getVisibility() == View.VISIBLE) {
            return views.castRecyclerView;
        }
        return views.recommendationRecyclerView;
    }

    @NonNull
    private static <T extends View> T requireView(@NonNull View root, @IdRes int id) {
        T view = root.findViewById(id);
        if (view == null) {
            throw new IllegalStateException("Missing required view ID: " + id);
        }
        return view;
    }

    public interface ImageLoader {
        void load(@NonNull ImageView target, @Nullable String source, @DrawableRes int fallbackResId);
    }

    public static final class DetailArtContent {
        @DrawableRes public int backdropFallbackResId;
        @DrawableRes public int posterFallbackResId;
        @Nullable public String backdropSource;
        @Nullable public String posterSource;
    }

    public static final class DetailViews {
        public NestedScrollView detailScroll;
        public View detailRoot;
        public View detailHeader;
        public ImageView detailBackdropImage;
        public View detailGradient;
        public CardView btnBack;
        public ImageView imageview5;
        public LinearLayout detailHeaderContent;
        public ImageView detailPosterImage;
        public LinearLayout detailTitleBox;
        public TextView detailTitle;
        public TextView detailMeta;
        public TextView detailRating;
        public LinearLayout detailButtons;
        public LinearLayout detailPlayButton;
        public ImageView imageview4;
        public TextView textview7;
        public LinearLayout detailSaveButton;
        public TextView textview8;
        public TextView detailOverview;
        public LinearLayout trailerSection;
        public TextView trailerTitle;
        public RecyclerView trailerRecyclerView;
        public TextView castTitle;
        public RecyclerView castRecyclerView;
        public TextView recommendationTitle;
        public RecyclerView recommendationRecyclerView;
    }
}
