package org.mayweb.streamix;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

/**
 * Sketchware-compatible lightweight binding for R.layout.main.
 *
 * This project uses binding-style Java source but Sketchware does not
 * generate Android ViewBinding classes. Keep this class in files/java.
 */
public final class MainBinding {
    private final View root;
    public final android.widget.ImageView iconMenu;
    public final android.widget.ImageView iconSearch;
    public final android.widget.ImageView profileAvatar;
    public final androidx.viewpager.widget.ViewPager viewpager1;

    private MainBinding(View root) {
        this.root = root;
        this.iconMenu = (android.widget.ImageView) requireView(root, R.id.iconMenu, "iconMenu");
        this.iconSearch = (android.widget.ImageView) requireView(root, R.id.iconSearch, "iconSearch");
        this.profileAvatar = (android.widget.ImageView) requireView(root, R.id.profileAvatar, "profileAvatar");
        this.viewpager1 = (androidx.viewpager.widget.ViewPager) requireView(root, R.id.viewpager1, "viewpager1");
    }

    public static MainBinding inflate(LayoutInflater inflater) {
        View root = inflater.inflate(R.layout.main, null, false);
        return new MainBinding(root);
    }

    public static MainBinding inflate(LayoutInflater inflater, ViewGroup parent, boolean attachToParent) {
        View root = inflater.inflate(R.layout.main, parent, false);
        if (attachToParent && parent != null) {
            parent.addView(root);
        }
        return new MainBinding(root);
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
