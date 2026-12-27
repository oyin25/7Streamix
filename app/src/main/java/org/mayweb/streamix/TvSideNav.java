package org.mayweb.streamix;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;


/** Floating pill: shows the current page, and opens into all pages when focused. */
final class TvSideNav extends LinearLayout {

    static final int NO_PAGE = -1;
    private final ArrayList<Item> items = new ArrayList<Item>();

    TvSideNav(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(8), dp(3), dp(6), dp(3));
        setBackground(box(0xCC141418, 18));
        ImageView logo = new ImageView(c);
        logo.setImageResource(R.drawable.main_sidebar_logo);
        addView(logo, new LayoutParams(dp(20), dp(20)));
    }

    /** Moves focus to the current page's button. */
    static boolean focusFrom(View from) {
        View bar = from.getRootView().findViewWithTag("tvNav");
        if (!(bar instanceof TvSideNav)) return false;
        for (Item item : ((TvSideNav) bar).items) {
            if (item.isSelected()) return item.requestFocus();
        }
        return false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) {
            View pager = getRootView().findViewById(R.id.viewpager1);
            if (event.getAction() == KeyEvent.ACTION_DOWN && pager != null) {
                for (View v : pager.getFocusables(FOCUS_DOWN)) {
                    if (v.getGlobalVisibleRect(new Rect()) && v.requestFocus()) break;
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void refresh() {
        boolean open = hasFocus();
        for (Item item : items) {
            item.setVisibility(open || item.isSelected() ? VISIBLE : GONE);
        }
    }

    void add(int icon, String label, int page, final Runnable action) {
        Item item = new Item(getContext(), icon, page);
        item.setContentDescription(label);
        item.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        items.add(item);
        addView(item, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        setTag("tvNav");
        refresh();
    }

    void addAvatar(View avatar) {
        ((ViewGroup) avatar.getParent()).removeView(avatar);
        avatar.setStateListAnimator(null);
        LayoutParams p = new LayoutParams(dp(22), dp(22));
        p.leftMargin = dp(6);
        addView(avatar, p);
    }

    void select(int page) {
        for (Item item : items) item.setSelected(item.page == page);
        refresh();
    }

    /** Coming from the content, focus always lands on the current page. */
    @Override
    public void addFocusables(ArrayList<View> views, int direction, int mode) {
        if (!hasFocus()) {
            for (Item item : items) {
                if (item.isSelected()) { views.add(item); return; }
            }
        }
        super.addFocusables(views, direction, mode);
    }

    private int dp(float v) {
        return Math.round(v * TvCatalogView.unit(getContext()));
    }

    private GradientDrawable box(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private final class Item extends TextView {
        final int page;

        Item(Context c, int res, int page) {
            super(c);
            this.page = page;
            setFocusable(true);
            setClickable(true);
            setGravity(Gravity.CENTER);
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(11));
            setPadding(dp(10), 0, dp(10), 0);
            Drawable icon = c.getDrawable(res).mutate();
            icon.setBounds(0, 0, dp(14), dp(14));
            setCompoundDrawables(icon, null, null, null);
            setCompoundDrawablePadding(dp(6));
        }

        @Override
        public void setContentDescription(CharSequence label) {
            super.setContentDescription(label);
            setText(label);
            paint();
        }

        @Override public void setSelected(boolean s) { super.setSelected(s); paint(); }

        @Override
        protected void onFocusChanged(boolean f, int direction, Rect previous) {
            super.onFocusChanged(f, direction, previous);
            paint();
            TvSideNav.this.post(new Runnable() {
                @Override public void run() { refresh(); }
            });
        }

        private void paint() {
            int color = isFocused() ? 0xFF111114 : isSelected() ? Color.WHITE : 0xFFA6A6AE;
            setTextColor(color);
            Drawable icon = getCompoundDrawables()[0];
            if (icon != null) icon.setTint(color);
            setBackground(box(isFocused() ? Color.WHITE : Color.TRANSPARENT, 15));
        }
    }
}
