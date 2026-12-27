package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

/**
 * Sketchware-compatible lightweight binding for R.layout.series_fragment.
 *
 * This project uses binding-style Java source but Sketchware does not
 * generate Android ViewBinding classes. Keep this class in files/java.
 */
public final class SeriesFragmentBinding {
    private final View root;
    public final android.widget.TextView chipAll;
    public final android.widget.TextView chipComedy;
    public final android.widget.TextView chipCrime;
    public final android.widget.TextView chipDrama;
    public final android.widget.TextView chipSciFi;
    public final androidx.recyclerview.widget.RecyclerView genreRowsRecyclerView;
    public final android.widget.TextView seriesPageSubtitle;
    public final android.widget.TextView seriesPageTitle;
    public final androidx.core.widget.NestedScrollView vscrollSeries;

    private SeriesFragmentBinding(View root) {
        this.root = root;
        this.chipAll = (android.widget.TextView) requireView(root, R.id.chipAll, "chipAll");
        this.chipComedy = (android.widget.TextView) requireView(root, R.id.chipComedy, "chipComedy");
        this.chipCrime = (android.widget.TextView) requireView(root, R.id.chipCrime, "chipCrime");
        this.chipDrama = (android.widget.TextView) requireView(root, R.id.chipDrama, "chipDrama");
        this.chipSciFi = (android.widget.TextView) requireView(root, R.id.chipSciFi, "chipSciFi");
        this.genreRowsRecyclerView = (androidx.recyclerview.widget.RecyclerView) requireView(root, R.id.genreRowsRecyclerView, "genreRowsRecyclerView");
        this.seriesPageSubtitle = (android.widget.TextView) requireView(root, R.id.seriesPageSubtitle, "seriesPageSubtitle");
        this.seriesPageTitle = (android.widget.TextView) requireView(root, R.id.seriesPageTitle, "seriesPageTitle");
        this.vscrollSeries = (androidx.core.widget.NestedScrollView) requireView(root, R.id.vscrollSeries, "vscrollSeries");
    }

    public static SeriesFragmentBinding inflate(LayoutInflater inflater) {
        View root = inflater.inflate(R.layout.series_fragment, null, false);
        return new SeriesFragmentBinding(root);
    }

    public static SeriesFragmentBinding inflate(LayoutInflater inflater, ViewGroup parent, boolean attachToParent) {
        View root = inflater.inflate(R.layout.series_fragment, parent, false);
        if (attachToParent && parent != null) {
            parent.addView(root);
        }
        return new SeriesFragmentBinding(root);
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
