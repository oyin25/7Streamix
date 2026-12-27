package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

/**
 * Sketchware-compatible lightweight binding for R.layout.search_fragment.
 *
 * This project uses binding-style Java source but Sketchware does not
 * generate Android ViewBinding classes. Keep this class in files/java.
 */
public final class SearchFragmentBinding {
    private final View root;
    public final android.widget.EditText edittext1;
    public final android.widget.LinearLayout quickTrendChip1;
    public final android.widget.LinearLayout quickTrendChip2;
    public final android.widget.LinearLayout quickTrendChip3;
    public final android.widget.LinearLayout quickTrendChip4;
    public final android.widget.LinearLayout quickTrendChip5;
    public final android.widget.LinearLayout quickTrendChip6;
    public final android.widget.TextView quickTrendSubtitle;
    public final android.widget.TextView quickTrendTitle;
    public final androidx.recyclerview.widget.RecyclerView recyclerview1;
    public final android.widget.TextView searchEyebrow;
    public final android.widget.LinearLayout searchInputCard;
    public final android.widget.ImageView searchInputIcon;
    public final android.widget.TextView searchPageSubtitle;
    public final android.widget.TextView searchPageTitle;
    public final android.widget.TextView textview10;
    public final android.widget.TextView textview12;
    public final android.widget.TextView textview14;
    public final android.widget.TextView textview16;
    public final android.widget.TextView textview18;
    public final android.widget.TextView textview8;
    public final androidx.core.widget.NestedScrollView vscrollSearch;

    private SearchFragmentBinding(View root) {
        this.root = root;
        this.edittext1 = (android.widget.EditText) requireView(root, R.id.edittext1, "edittext1");
        this.quickTrendChip1 = (android.widget.LinearLayout) requireView(root, R.id.quickTrendChip1, "quickTrendChip1");
        this.quickTrendChip2 = (android.widget.LinearLayout) requireView(root, R.id.quickTrendChip2, "quickTrendChip2");
        this.quickTrendChip3 = (android.widget.LinearLayout) requireView(root, R.id.quickTrendChip3, "quickTrendChip3");
        this.quickTrendChip4 = (android.widget.LinearLayout) requireView(root, R.id.quickTrendChip4, "quickTrendChip4");
        this.quickTrendChip5 = (android.widget.LinearLayout) requireView(root, R.id.quickTrendChip5, "quickTrendChip5");
        this.quickTrendChip6 = (android.widget.LinearLayout) requireView(root, R.id.quickTrendChip6, "quickTrendChip6");
        this.quickTrendSubtitle = (android.widget.TextView) requireView(root, R.id.quickTrendSubtitle, "quickTrendSubtitle");
        this.quickTrendTitle = (android.widget.TextView) requireView(root, R.id.quickTrendTitle, "quickTrendTitle");
        this.recyclerview1 = (androidx.recyclerview.widget.RecyclerView) requireView(root, R.id.recyclerview1, "recyclerview1");
        this.searchEyebrow = (android.widget.TextView) requireView(root, R.id.searchEyebrow, "searchEyebrow");
        this.searchInputCard = (android.widget.LinearLayout) requireView(root, R.id.searchInputCard, "searchInputCard");
        this.searchInputIcon = (android.widget.ImageView) requireView(root, R.id.searchInputIcon, "searchInputIcon");
        this.searchPageSubtitle = (android.widget.TextView) requireView(root, R.id.searchPageSubtitle, "searchPageSubtitle");
        this.searchPageTitle = (android.widget.TextView) requireView(root, R.id.searchPageTitle, "searchPageTitle");
        this.textview10 = (android.widget.TextView) requireView(root, R.id.textview10, "textview10");
        this.textview12 = (android.widget.TextView) requireView(root, R.id.textview12, "textview12");
        this.textview14 = (android.widget.TextView) requireView(root, R.id.textview14, "textview14");
        this.textview16 = (android.widget.TextView) requireView(root, R.id.textview16, "textview16");
        this.textview18 = (android.widget.TextView) requireView(root, R.id.textview18, "textview18");
        this.textview8 = (android.widget.TextView) requireView(root, R.id.textview8, "textview8");
        this.vscrollSearch = (androidx.core.widget.NestedScrollView) requireView(root, R.id.vscrollSearch, "vscrollSearch");
    }

    public static SearchFragmentBinding inflate(LayoutInflater inflater) {
        View root = inflater.inflate(R.layout.search_fragment, null, false);
        return new SearchFragmentBinding(root);
    }

    public static SearchFragmentBinding inflate(LayoutInflater inflater, ViewGroup parent, boolean attachToParent) {
        View root = inflater.inflate(R.layout.search_fragment, parent, false);
        if (attachToParent && parent != null) {
            parent.addView(root);
        }
        return new SearchFragmentBinding(root);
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
