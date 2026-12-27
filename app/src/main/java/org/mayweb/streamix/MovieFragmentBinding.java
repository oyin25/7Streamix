package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

/**
 * Sketchware-compatible lightweight binding for R.layout.movie_fragment.
 *
 * This project uses binding-style Java source but Sketchware does not
 * generate Android ViewBinding classes. Keep this class in files/java.
 */
public final class MovieFragmentBinding {
    private final View root;
    public final android.widget.TextView chipAction;
    public final android.widget.TextView chipAll;
    public final android.widget.TextView chipComedy;
    public final android.widget.TextView chipHorror;
    public final android.widget.TextView chipSciFi;
    public final androidx.recyclerview.widget.RecyclerView genreRowsRecyclerView;
    public final android.widget.TextView moviePageSubtitle;
    public final android.widget.TextView moviePageTitle;
    public final androidx.core.widget.NestedScrollView vscrollMovie;

    private MovieFragmentBinding(View root) {
        this.root = root;
        this.chipAction = (android.widget.TextView) requireView(root, R.id.chipAction, "chipAction");
        this.chipAll = (android.widget.TextView) requireView(root, R.id.chipAll, "chipAll");
        this.chipComedy = (android.widget.TextView) requireView(root, R.id.chipComedy, "chipComedy");
        this.chipHorror = (android.widget.TextView) requireView(root, R.id.chipHorror, "chipHorror");
        this.chipSciFi = (android.widget.TextView) requireView(root, R.id.chipSciFi, "chipSciFi");
        this.genreRowsRecyclerView = (androidx.recyclerview.widget.RecyclerView) requireView(root, R.id.genreRowsRecyclerView, "genreRowsRecyclerView");
        this.moviePageSubtitle = (android.widget.TextView) requireView(root, R.id.moviePageSubtitle, "moviePageSubtitle");
        this.moviePageTitle = (android.widget.TextView) requireView(root, R.id.moviePageTitle, "moviePageTitle");
        this.vscrollMovie = (androidx.core.widget.NestedScrollView) requireView(root, R.id.vscrollMovie, "vscrollMovie");
    }

    public static MovieFragmentBinding inflate(LayoutInflater inflater) {
        View root = inflater.inflate(R.layout.movie_fragment, null, false);
        return new MovieFragmentBinding(root);
    }

    public static MovieFragmentBinding inflate(LayoutInflater inflater, ViewGroup parent, boolean attachToParent) {
        View root = inflater.inflate(R.layout.movie_fragment, parent, false);
        if (attachToParent && parent != null) {
            parent.addView(root);
        }
        return new MovieFragmentBinding(root);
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
