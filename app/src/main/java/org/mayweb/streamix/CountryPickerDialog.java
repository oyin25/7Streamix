package org.mayweb.streamix;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Full-screen country picker. Built in code and shown as a dialog, so it needs
 * no layout XML and no AndroidManifest entry.
 */
public final class CountryPickerDialog {

    public interface Listener {
        /** @param changed true when the saved country differs from before. */
        void onDone(boolean changed);
    }

    private static final int BG = Color.rgb(7, 7, 10);
    private static final int CARD = Color.rgb(23, 23, 29);
    private static final int TEXT = Color.rgb(244, 244, 246);
    private static final int MUTED = Color.rgb(150, 150, 160);
    private static final int ACCENT = Color.rgb(213, 234, 50);

    private CountryPickerDialog() {
    }

    private static final class Item {
        final String code;
        final String flag;
        final String name;
        final boolean suggested;

        Item(String code, String flag, String name, boolean suggested) {
            this.code = code;
            this.flag = flag;
            this.name = name;
            this.suggested = suggested;
        }
    }

    public static void show(
            final Activity activity,
            final boolean firstRun,
            final Listener listener) {

        if (activity == null || activity.isFinishing()) return;

        final String before = StreamixRegion.getCode(activity);
        final String detected = StreamixRegion.detect(activity);

        final Dialog dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);

        final boolean[] finished = {false};

        final Runnable finish = new Runnable() {
            @Override
            public void run() {
                if (finished[0]) return;
                finished[0] = true;

                String now = StreamixRegion.getCode(activity);
                if (listener != null) listener.onDone(!now.equals(before));
            }
        };

        // Back / outside tap: first run keeps the detected country, a later
        // change simply cancels.
        dialog.setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
            @Override
            public void onCancel(android.content.DialogInterface d) {
                if (firstRun && !StreamixRegion.hasChosen(activity)) {
                    StreamixRegion.set(activity, detected);
                }
                finish.run();
            }
        });

        final float density = activity.getResources().getDisplayMetrics().density;
        final int pad = Math.round(20 * density);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(pad, Math.round(28 * density), pad, 0);

        TextView title = new TextView(activity);
        title.setText(firstRun ? "Where are you watching from?" : "Choose your country");
        title.setTextColor(TEXT);
        title.setTextSize(24f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title);

        TextView subtitle = new TextView(activity);
        subtitle.setText("Trending, top picks and YouTube are tailored to your country. "
                + "You can change this any time from the menu.");
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(13.5f);
        subtitle.setLineSpacing(Math.round(2 * density), 1f);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        subParams.topMargin = Math.round(6 * density);
        root.addView(subtitle, subParams);

        final EditText search = new EditText(activity);
        search.setHint("Search countries");
        search.setHintTextColor(MUTED);
        search.setTextColor(TEXT);
        search.setTextSize(15f);
        search.setSingleLine(true);
        search.setPadding(Math.round(16 * density), Math.round(12 * density),
                Math.round(16 * density), Math.round(12 * density));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setColor(CARD);
        searchBg.setCornerRadius(Math.round(14 * density));
        search.setBackground(searchBg);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        searchParams.topMargin = Math.round(16 * density);
        searchParams.bottomMargin = Math.round(8 * density);
        root.addView(search, searchParams);

        final RecyclerView list = new RecyclerView(activity);
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setHasFixedSize(true);
        list.setItemAnimator(null);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, Math.round(24 * density));

        final String current = StreamixRegion.getCode(activity);

        final Adapter adapter = new Adapter(
                activity, current,
                new Adapter.OnPick() {
                    @Override
                    public void onPick(String code) {
                        StreamixRegion.set(activity, code);
                        dialog.dismiss();
                        finish.run();
                    }
                });
        list.setAdapter(adapter);
        adapter.setItems(buildItems(activity, detected, ""));

        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                adapter.setItems(buildItems(
                        activity, detected, s == null ? "" : s.toString()));
            }
        });

        dialog.setContentView(root);
        dialog.show();
    }

    private static ArrayList<Item> buildItems(
            Context context,
            String detected,
            String query) {

        ArrayList<Item> items = new ArrayList<Item>();
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.getDefault());

        if (needle.isEmpty()) {
            if (!StreamixRegion.GLOBAL.equals(detected)) {
                items.add(new Item(
                        detected,
                        StreamixRegion.flagFor(detected),
                        StreamixRegion.nameFor(detected),
                        true));
            }
            items.add(new Item(
                    StreamixRegion.GLOBAL, StreamixRegion.flagFor(StreamixRegion.GLOBAL),
                    "Worldwide (no country)", false));
        }

        for (StreamixRegion.Country country : StreamixRegion.all()) {
            if (needle.isEmpty() && country.code.equals(detected)) continue;
            if (!needle.isEmpty() && !country.search.contains(needle)) continue;
            items.add(new Item(country.code, country.flag, country.name, false));
        }

        return items;
    }

    // ---------------------------------------------------------------------

    private static final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {

        interface OnPick {
            void onPick(String code);
        }

        private final Context context;
        private final String current;
        private final OnPick onPick;
        private final ArrayList<Item> items = new ArrayList<Item>();

        Adapter(Context context, String current, OnPick onPick) {
            this.context = context;
            this.current = current;
            this.onPick = onPick;
        }

        void setItems(ArrayList<Item> next) {
            items.clear();
            items.addAll(next);
            notifyDataSetChanged();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final TextView flag;
            final TextView name;
            final TextView tag;

            Holder(LinearLayout root, TextView flag, TextView name, TextView tag) {
                super(root);
                this.flag = flag;
                this.name = name;
                this.tag = tag;
            }
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            float density = context.getResources().getDisplayMetrics().density;

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Math.round(14 * density), Math.round(12 * density),
                    Math.round(14 * density), Math.round(12 * density));
            row.setFocusable(true);
            row.setClickable(true);

            GradientDrawable focused = new GradientDrawable();
            focused.setColor(CARD);
            focused.setCornerRadius(Math.round(14 * density));
            focused.setStroke(Math.round(2 * density), ACCENT);

            GradientDrawable idle = new GradientDrawable();
            idle.setColor(Color.TRANSPARENT);
            idle.setCornerRadius(Math.round(14 * density));

            StateListDrawable states = new StateListDrawable();
            states.addState(new int[]{android.R.attr.state_focused}, focused);
            states.addState(new int[]{android.R.attr.state_pressed}, focused);
            states.addState(new int[]{}, idle);
            row.setBackground(states);

            TextView flag = new TextView(context);
            flag.setTextSize(24f);
            row.addView(flag, new LinearLayout.LayoutParams(
                    Math.round(40 * density), ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView name = new TextView(context);
            name.setTextColor(TEXT);
            name.setTextSize(16f);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tag = new TextView(context);
            tag.setTextColor(ACCENT);
            tag.setTextSize(12f);
            tag.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            row.addView(tag);

            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            return new Holder(row, flag, name, tag);
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            final Item item = items.get(position);

            holder.flag.setText(item.flag);
            holder.name.setText(item.name);

            if (item.code.equals(current)) holder.tag.setText("\u2713 Current");
            else if (item.suggested) holder.tag.setText("Suggested");
            else holder.tag.setText("");

            holder.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onPick.onPick(item.code);
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }
}
