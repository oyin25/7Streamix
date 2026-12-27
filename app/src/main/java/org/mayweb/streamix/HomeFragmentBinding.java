package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

/**
 * Sketchware-compatible lightweight binding for R.layout.home_fragment.
 *
 * This project uses binding-style Java source but Sketchware does not
 * generate Android ViewBinding classes. Keep this class in files/java.
 */
public final class HomeFragmentBinding {
    private final View root;
    public final android.widget.LinearLayout btnAddWatchList;
    public final android.widget.LinearLayout btnMoreInfo;
    public final android.widget.LinearLayout btnPlay;
    public final androidx.recyclerview.widget.RecyclerView continueWatchingRecyclerView;
    public final android.widget.LinearLayout continueWatchingSection;
    public final android.widget.TextView continueWatchingTitle;
    public final androidx.recyclerview.widget.RecyclerView genreRowsRecyclerView;
    public final android.widget.TextView heroDescription;
    public final android.widget.ImageView heroImage;
    public final android.widget.ImageView heroLogo;
    public final android.widget.TextView heroTitle;
    public final androidx.media3.ui.PlayerView heroTrailerPlayerView;
    public final org.mayweb.streamix.SkeletonShimmerView homeHeroImageSkeleton;
    public final android.widget.FrameLayout homeSkeletonOverlay;
    public final android.widget.ImageView imageview6;
    public final android.widget.LinearLayout linear13;
    public final androidx.recyclerview.widget.RecyclerView providerRailRecyclerView;
    public final android.widget.TextView textview33;
    public final androidx.recyclerview.widget.RecyclerView topNigeriaMoviesRecyclerView;
    public final android.widget.LinearLayout topNigeriaMoviesSection;
    public final androidx.recyclerview.widget.RecyclerView topTvShowsTodayRecyclerView;
    public final android.widget.LinearLayout topTvShowsTodaySection;
    public final androidx.core.widget.NestedScrollView vscroll2;

    private HomeFragmentBinding(View root) {
        this.root = root;
        this.btnAddWatchList = (android.widget.LinearLayout) requireView(root, R.id.btnAddWatchList, "btnAddWatchList");
        this.btnMoreInfo = (android.widget.LinearLayout) requireView(root, R.id.btnMoreInfo, "btnMoreInfo");
        this.btnPlay = (android.widget.LinearLayout) requireView(root, R.id.btnPlay, "btnPlay");
        this.continueWatchingRecyclerView = (androidx.recyclerview.widget.RecyclerView) requireView(root, R.id.continueWatchingRecyclerView, "continueWatchingRecyclerView");
        this.continueWatchingSection = (android.widget.LinearLayout) requireView(root, R.id.continueWatchingSection, "continueWatchingSection");
        this.continueWatchingTitle = (android.widget.TextView) requireView(root, R.id.continueWatchingTitle, "continueWatchingTitle");
        this.genreRowsRecyclerView = (androidx.recyclerview.widget.RecyclerView) requireView(root, R.id.genreRowsRecyclerView, "genreRowsRecyclerView");
        this.heroDescription = (android.widget.TextView) requireView(root, R.id.heroDescription, "heroDescription");
        this.heroImage = (android.widget.ImageView) requireView(root, R.id.heroImage, "heroImage");
        this.heroLogo = (android.widget.ImageView) requireView(root, R.id.heroLogo, "heroLogo");
        this.heroTitle = (android.widget.TextView) requireView(root, R.id.heroTitle, "heroTitle");
        this.heroTrailerPlayerView = (androidx.media3.ui.PlayerView) requireView(root, R.id.heroTrailerPlayerView, "heroTrailerPlayerView");
        this.homeHeroImageSkeleton = (org.mayweb.streamix.SkeletonShimmerView) requireView(root, R.id.homeHeroImageSkeleton, "homeHeroImageSkeleton");
        this.homeSkeletonOverlay = (android.widget.FrameLayout) requireView(root, R.id.homeSkeletonOverlay, "homeSkeletonOverlay");
        this.imageview6 = (android.widget.ImageView) requireView(root, R.id.imageview6, "imageview6");
        this.linear13 = (android.widget.LinearLayout) requireView(root, R.id.linear13, "linear13");
        this.providerRailRecyclerView = (androidx.recyclerview.widget.RecyclerView) requireView(root, R.id.providerRailRecyclerView, "providerRailRecyclerView");
        this.textview33 = (android.widget.TextView) requireView(root, R.id.textview33, "textview33");
        this.topNigeriaMoviesRecyclerView = (androidx.recyclerview.widget.RecyclerView) requireView(root, R.id.topNigeriaMoviesRecyclerView, "topNigeriaMoviesRecyclerView");
        this.topNigeriaMoviesSection = (android.widget.LinearLayout) requireView(root, R.id.topNigeriaMoviesSection, "topNigeriaMoviesSection");
        this.topTvShowsTodayRecyclerView = (androidx.recyclerview.widget.RecyclerView) requireView(root, R.id.topTvShowsTodayRecyclerView, "topTvShowsTodayRecyclerView");
        this.topTvShowsTodaySection = (android.widget.LinearLayout) requireView(root, R.id.topTvShowsTodaySection, "topTvShowsTodaySection");
        this.vscroll2 = (androidx.core.widget.NestedScrollView) requireView(root, R.id.vscroll2, "vscroll2");
    }

    public static HomeFragmentBinding inflate(LayoutInflater inflater) {
        View root = inflater.inflate(R.layout.home_fragment, null, false);
        return new HomeFragmentBinding(root);
    }

    public static HomeFragmentBinding inflate(LayoutInflater inflater, ViewGroup parent, boolean attachToParent) {
        View root = inflater.inflate(R.layout.home_fragment, parent, false);
        if (attachToParent && parent != null) {
            parent.addView(root);
        }
        return new HomeFragmentBinding(root);
    }

    public View getRoot() {
        return root;
    }

    private static View requireView(View root, int id, String name) {
        View view = root.findViewById(id);
        if (view == null) {
            throw new IllegalStateException("Missing required view: " + name);
        }
        return view;
    }
}
