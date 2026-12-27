package org.mayweb.streamix.source.ui;

import android.app.Activity;
import android.app.Dialog;
import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.PrivateContentClient;
import org.mayweb.streamix.addon.StreamSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Provider-grouped Streamix source picker.
 *
 * Sources remain ranked inside each provider, but Torrentio, Magnetio and
 * future add-ons no longer get visually mixed into one long list.
 */
public final class SourceSelectionDialog {

    public interface OnSourceSelectedListener {
        void onSourceSelected(StreamSource source);
    }

    private static final int BG = Color.rgb(10, 10, 13);
    private static final int CARD = Color.rgb(18, 18, 23);
    private static final int CARD_ALT = Color.rgb(24, 24, 30);
    private static final int BORDER = Color.rgb(43, 43, 51);
    private static final int TEXT = Color.rgb(245, 245, 247);
    private static final int VALUE = Color.rgb(190, 190, 198);
    private static final int MUTED = Color.rgb(128, 128, 137);
    private static final int ACCENT = Color.rgb(213, 234, 50);

    private SourceSelectionDialog() {
    }

    private static ActiveSession activeSession;

    private static final class ActiveSession {
        final Activity activity;
        final Dialog dialog;
        final TextView subtitle;
        final TextView empty;
        final LinearLayout tabs;
        final SourceAdapter adapter;
        final boolean television;
        final LinkedHashMap<String, ArrayList<StreamSource>> grouped;
        final String[] selectedProviderRef;

        ActiveSession(
                Activity activity,
                Dialog dialog,
                TextView subtitle,
                TextView empty,
                LinearLayout tabs,
                SourceAdapter adapter,
                boolean television,
                LinkedHashMap<String, ArrayList<StreamSource>> grouped,
                String[] selectedProviderRef) {
            this.activity = activity;
            this.dialog = dialog;
            this.subtitle = subtitle;
            this.empty = empty;
            this.tabs = tabs;
            this.adapter = adapter;
            this.television = television;
            this.grouped = grouped;
            this.selectedProviderRef = selectedProviderRef;
        }
    }

    /**
     * Refreshes an already-open source picker while add-ons are still
     * completing in the background. The current provider tab is preserved
     * whenever possible, so a late provider never kicks the viewer to another
     * tab.
     */
    public static void updateVisibleSources(
            final Activity activity,
            final List<StreamSource> sourceList,
            final StreamSource selectedSource) {

        if (activity == null) return;

        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                ActiveSession session = activeSession;
                if (session == null || session.activity != activity) return;
                if (session.dialog == null || !session.dialog.isShowing()) return;

                ArrayList<StreamSource> playable = new ArrayList<StreamSource>();
                if (sourceList != null) {
                    for (StreamSource source : sourceList) {
                        if (source != null && source.isPlayable()) {
                            playable.add(source);
                        }
                    }
                }

                LinkedHashMap<String, ArrayList<StreamSource>> fresh =
                        groupByProvider(playable);

                session.grouped.clear();
                session.grouped.putAll(fresh);

                String selectedKey = selectedSource != null
                        ? selectedSource.getStableKey()
                        : "";
                session.adapter.setSelectedKey(selectedKey);

                String provider = session.selectedProviderRef[0];
                if (provider == null || !session.grouped.containsKey(provider)) {
                    provider = providerForSelected(session.grouped, selectedSource);
                }
                if ((provider == null || provider.isEmpty()) && !session.grouped.isEmpty()) {
                    provider = session.grouped.keySet().iterator().next();
                }
                if (provider == null) provider = "";
                session.selectedProviderRef[0] = provider;

                int providerCount = session.grouped.size();
                session.subtitle.setText(
                        playable.size() + (playable.size() == 1 ? " source" : " sources")
                                + "  •  "
                                + providerCount + (providerCount == 1 ? " provider" : " providers")
                );

                session.empty.setVisibility(playable.isEmpty() ? View.VISIBLE : View.GONE);
                session.tabs.setVisibility(playable.isEmpty() ? View.GONE : View.VISIBLE);

                buildProviderTabs(
                        session.activity,
                        session.tabs,
                        session.grouped,
                        provider,
                        session.adapter,
                        session.television,
                        session.selectedProviderRef
                );

                session.adapter.replace(
                        provider.isEmpty() ? null : session.grouped.get(provider)
                );
            }
        });
    }

    public static void show(
            final Activity activity,
            List<StreamSource> sourceList,
            StreamSource selectedSource,
            final OnSourceSelectedListener listener) {

        if (activity == null || activity.isFinishing()) return;
        if (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed()) return;

        final ArrayList<StreamSource> allSources = new ArrayList<StreamSource>();
        if (sourceList != null) {
            for (StreamSource source : sourceList) {
                if (source != null && source.isPlayable()) {
                    allSources.add(source);
                }
            }
        }

        final LinkedHashMap<String, ArrayList<StreamSource>> grouped =
                groupByProvider(allSources);

        final boolean television = isTelevision(activity);
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(!television);

        FrameLayout scene = new FrameLayout(activity);
        scene.setBackgroundColor(Color.TRANSPARENT);

        final LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(
                dp(activity, television ? 28 : 18),
                dp(activity, television ? 22 : 18),
                dp(activity, television ? 28 : 18),
                dp(activity, television ? 22 : 18)
        );
        sheet.setBackground(rounded(
                BG,
                dp(activity, television ? 20 : 22),
                BORDER,
                dp(activity, 1)
        ));

        // Header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout closeTouch = new FrameLayout(activity);
        closeTouch.setClickable(true);
        closeTouch.setFocusable(true);
        closeTouch.setBackground(rounded(CARD_ALT, dp(activity, 13), BORDER, dp(activity, 1)));

        ImageView closeIcon = new ImageView(activity);
        closeIcon.setImageResource(R.drawable.ic_settings_back);
        closeIcon.setColorFilter(Color.WHITE);
        closeIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        closeIcon.setContentDescription("Close sources");
        closeTouch.addView(
                closeIcon,
                new FrameLayout.LayoutParams(
                        dp(activity, 22),
                        dp(activity, 22),
                        Gravity.CENTER
                )
        );
        closeTouch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        header.addView(
                closeTouch,
                new LinearLayout.LayoutParams(
                        dp(activity, television ? 48 : 44),
                        dp(activity, television ? 48 : 44)
                )
        );

        LinearLayout titleBox = new LinearLayout(activity);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        TextView title = text(activity, "Playback Sources", television ? 25 : 22, TEXT, true);
        titleBox.addView(title);

        String providerSummary = grouped.size() + (grouped.size() == 1 ? " provider" : " providers");
        TextView subtitle = text(
                activity,
                allSources.size() + (allSources.size() == 1 ? " source" : " sources")
                        + "  •  " + providerSummary,
                television ? 13.5f : 12.5f,
                MUTED,
                false
        );
        subtitle.setPadding(0, dp(activity, 3), 0, 0);
        titleBox.addView(subtitle);

        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        titleParams.leftMargin = dp(activity, 14);
        header.addView(titleBox, titleParams);
        sheet.addView(header);

        TextView help = text(
                activity,
                "Choose a provider first, then select its best available source. Results stay ranked inside each add-on.",
                television ? 14 : 12.5f,
                VALUE,
                false
        );
        help.setLineSpacing(0f, 1.08f);
        LinearLayout.LayoutParams helpParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        helpParams.topMargin = dp(activity, 14);
        sheet.addView(help, helpParams);

        // Provider tabs
        HorizontalScrollView tabScroll = new HorizontalScrollView(activity);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        final LinearLayout tabs = new LinearLayout(activity);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabScroll.addView(tabs, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        LinearLayout.LayoutParams tabScrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        tabScrollParams.topMargin = dp(activity, 16);
        tabScrollParams.bottomMargin = dp(activity, 12);
        sheet.addView(tabScroll, tabScrollParams);

        final RecyclerView recycler = new RecyclerView(activity);
        recycler.setLayoutManager(new LinearLayoutManager(activity));
        recycler.setClipToPadding(false);
        recycler.setOverScrollMode(View.OVER_SCROLL_NEVER);
        recycler.setPadding(0, 0, 0, dp(activity, 6));

        final String selectedKey = selectedSource != null ? selectedSource.getStableKey() : "";
        final SourceAdapter adapter = new SourceAdapter(
                activity,
                new ArrayList<StreamSource>(),
                selectedKey,
                television,
                new SourceAdapter.Listener() {
                    @Override
                    public void onClick(StreamSource source) {
                        if (listener != null) listener.onSourceSelected(source);
                        try {
                            dialog.dismiss();
                        } catch (Exception ignored) {
                        }
                    }
                }
        );
        recycler.setAdapter(adapter);

        LinearLayout.LayoutParams recyclerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
        );
        sheet.addView(recycler, recyclerParams);

        final TextView empty = text(
                activity,
                "No playable sources are available yet.",
                television ? 16 : 14,
                VALUE,
                false
        );
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(allSources.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setPadding(
                dp(activity, 16),
                dp(activity, 38),
                dp(activity, 16),
                dp(activity, 38)
        );
        sheet.addView(empty);

        final String[] selectedProviderRef = new String[] { "" };

        if (!grouped.isEmpty()) {
            String initialProvider = providerForSelected(grouped, selectedSource);
            if (initialProvider.isEmpty()) {
                initialProvider = grouped.keySet().iterator().next();
            }
            selectedProviderRef[0] = initialProvider;

            buildProviderTabs(
                    activity,
                    tabs,
                    grouped,
                    initialProvider,
                    adapter,
                    television,
                    selectedProviderRef
            );

            adapter.replace(grouped.get(initialProvider));
        }

        FrameLayout.LayoutParams sheetParams = new FrameLayout.LayoutParams(
                television ? dp(activity, 900) : ViewGroup.LayoutParams.MATCH_PARENT,
                television ? dp(activity, 650) : Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.82f)
        );
        sheetParams.gravity = television ? Gravity.CENTER : Gravity.BOTTOM;

        if (!television) {
            sheetParams.leftMargin = dp(activity, 8);
            sheetParams.rightMargin = dp(activity, 8);
            sheetParams.bottomMargin = dp(activity, 8);
        }

        if (television) {
            // Full-screen, two columns: title on the left, sources on the right.
            sheetParams.width = ViewGroup.LayoutParams.MATCH_PARENT;
            sheetParams.height = ViewGroup.LayoutParams.MATCH_PARENT;
            sheet.removeAllViews();
            sheet.setOrientation(LinearLayout.HORIZONTAL);
            sheet.setPadding(dp(activity, 56), dp(activity, 40), dp(activity, 56), dp(activity, 32));
            sheet.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[] { 0xFF15170C, 0xFF09090C, 0xFF09090C }));

            LinearLayout left = new LinearLayout(activity);
            left.setOrientation(LinearLayout.VERTICAL);
            left.addView(header);
            String movie = activity.getIntent().getStringExtra("title");
            if (movie != null && !movie.isEmpty()) {
                TextView movieView = text(activity, movie, 34, TEXT, true);
                movieView.setMaxLines(3);
                movieView.setPadding(0, dp(activity, 48), 0, 0);
                left.addView(movieView);
            }
            left.addView(help, helpParams);

            LinearLayout right = new LinearLayout(activity);
            right.setOrientation(LinearLayout.VERTICAL);
            right.addView(tabScroll, tabScrollParams);
            right.addView(recycler, recyclerParams);
            right.addView(empty);

            sheet.addView(left, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 2f));
            LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 3f);
            rightParams.leftMargin = dp(activity, 48);
            sheet.addView(right, rightParams);
            recycler.post(new Runnable() {
                @Override
                public void run() {
                    recycler.requestFocus();
                }
            });
        }

        scene.addView(sheet, sheetParams);
        dialog.setContentView(scene);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setDimAmount(television ? 0.58f : 0.72f);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.width = WindowManager.LayoutParams.MATCH_PARENT;
            lp.height = WindowManager.LayoutParams.MATCH_PARENT;
            lp.gravity = television ? Gravity.CENTER : Gravity.BOTTOM;
            window.setAttributes(lp);
        }

        dialog.setOnDismissListener(d -> {
            if (activeSession != null && activeSession.dialog == dialog) {
                activeSession = null;
            }
        });

        dialog.show();

        activeSession = new ActiveSession(
                activity,
                dialog,
                subtitle,
                empty,
                tabs,
                adapter,
                television,
                grouped,
                selectedProviderRef
        );
    }

    private static LinkedHashMap<String, ArrayList<StreamSource>> groupByProvider(
            List<StreamSource> sources) {

        LinkedHashMap<String, ArrayList<StreamSource>> grouped =
                new LinkedHashMap<String, ArrayList<StreamSource>>();

        for (StreamSource source : sources) {
            String provider = safeProvider(source);
            ArrayList<StreamSource> list = grouped.get(provider);
            if (list == null) {
                list = new ArrayList<StreamSource>();
                grouped.put(provider, list);
            }
            list.add(source);
        }

        // Your own server's provider always leads the list of providers.
        if (grouped.size() > 1 && grouped.containsKey(PrivateContentClient.ADDON_NAME)) {
            LinkedHashMap<String, ArrayList<StreamSource>> reordered =
                    new LinkedHashMap<String, ArrayList<StreamSource>>();

            reordered.put(
                    PrivateContentClient.ADDON_NAME,
                    grouped.get(PrivateContentClient.ADDON_NAME)
            );

            for (Map.Entry<String, ArrayList<StreamSource>> entry : grouped.entrySet()) {
                if (!PrivateContentClient.ADDON_NAME.equals(entry.getKey())) {
                    reordered.put(entry.getKey(), entry.getValue());
                }
            }

            return reordered;
        }

        return grouped;
    }

    private static String providerForSelected(
            LinkedHashMap<String, ArrayList<StreamSource>> grouped,
            StreamSource selected) {

        if (selected == null) return "";
        String key = selected.getStableKey();

        for (Map.Entry<String, ArrayList<StreamSource>> entry : grouped.entrySet()) {
            for (StreamSource source : entry.getValue()) {
                if (source != null && source.getStableKey().equals(key)) {
                    return entry.getKey();
                }
            }
        }

        return "";
    }

    private static void buildProviderTabs(
            final Activity activity,
            final LinearLayout tabs,
            final LinkedHashMap<String, ArrayList<StreamSource>> grouped,
            String selectedProvider,
            final SourceAdapter adapter,
            final boolean television,
            final String[] selectedProviderRef) {

        tabs.removeAllViews();

        for (final Map.Entry<String, ArrayList<StreamSource>> entry : grouped.entrySet()) {
            final String provider = entry.getKey();
            final boolean selected = provider.equals(selectedProvider);

            LinearLayout tab = new LinearLayout(activity);
            tab.setOrientation(LinearLayout.HORIZONTAL);
            tab.setGravity(Gravity.CENTER_VERTICAL);
            tab.setPadding(
                    dp(activity, television ? 16 : 13),
                    dp(activity, 9),
                    dp(activity, television ? 16 : 13),
                    dp(activity, 9)
            );
            tab.setClickable(true);
            tab.setFocusable(true);
            tab.setBackground(rounded(
                    selected ? Color.rgb(44, 48, 20) : CARD_ALT,
                    dp(activity, 999),
                    selected ? ACCENT : BORDER,
                    dp(activity, selected ? 1.5f : 1f)
            ));

            ImageView icon = new ImageView(activity);
            icon.setImageResource(R.drawable.ic_settings_addons);
            icon.setColorFilter(selected ? ACCENT : MUTED);
            tab.addView(icon, new LinearLayout.LayoutParams(dp(activity, 17), dp(activity, 17)));

            TextView label = text(
                    activity,
                    (PrivateContentClient.ADDON_NAME.equals(provider) ? "\u2605 " : "")
                            + provider + "  " + entry.getValue().size(),
                    television ? 13.5f : 12.5f,
                    selected ? ACCENT : VALUE,
                    selected
            );
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            labelParams.leftMargin = dp(activity, 7);
            tab.addView(label, labelParams);

            LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            tabParams.rightMargin = dp(activity, 8);
            tabs.addView(tab, tabParams);

            tab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectedProviderRef != null && selectedProviderRef.length > 0) {
                        selectedProviderRef[0] = provider;
                    }
                    adapter.replace(entry.getValue());
                    buildProviderTabs(
                            activity,
                            tabs,
                            grouped,
                            provider,
                            adapter,
                            television,
                            selectedProviderRef
                    );
                }
            });
        }
    }

    private static String safeProvider(StreamSource source) {
        if (source == null) return "Provider";
        String name = source.getAddonName();
        if (name == null || name.trim().isEmpty()) {
            name = source.getAddonId();
        }
        return name == null || name.trim().isEmpty() ? "Provider" : name.trim();
    }

    private static final class SourceAdapter extends RecyclerView.Adapter<SourceAdapter.Holder> {

        interface Listener {
            void onClick(StreamSource source);
        }

        private final Activity activity;
        private final ArrayList<StreamSource> sources = new ArrayList<StreamSource>();
        private String selectedKey;
        private final boolean television;
        private final Listener listener;

        SourceAdapter(
                Activity activity,
                List<StreamSource> initial,
                String selectedKey,
                boolean television,
                Listener listener) {
            this.activity = activity;
            this.selectedKey = selectedKey == null ? "" : selectedKey;
            this.television = television;
            this.listener = listener;
            replace(initial);
        }

        void setSelectedKey(String value) {
            selectedKey = value == null ? "" : value;
            notifyDataSetChanged();
        }

        void replace(List<StreamSource> replacement) {
            sources.clear();
            if (replacement != null) sources.addAll(replacement);
            notifyDataSetChanged();
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new Holder(buildSourceCard(activity, television));
        }

        @Override
        public void onBindViewHolder(final Holder holder, int position) {
            final StreamSource source = sources.get(position);
            final boolean selected = source.getStableKey().equals(selectedKey);
            final boolean providerBest = position == 0;

            holder.quality.setText(source.getQualityLabel());
            holder.title.setText(source.getDisplayTitle());
            holder.meta.setText(buildTechnicalLine(source));
            holder.stats.setText(buildStatsLine(source));
            boolean ownServer = PrivateContentClient.ADDON_ID.equals(source.getAddonId());
            holder.providerBest.setText(ownServer ? "\u2605 RECOMMENDED" : "BEST FROM PROVIDER");
            holder.providerBest.setVisibility((providerBest || ownServer) ? View.VISIBLE : View.GONE);
            holder.selectedIcon.setVisibility(selected ? View.VISIBLE : View.GONE);

            holder.iconShell.setBackground(rounded(
                    selected ? Color.rgb(50, 54, 20) : CARD_ALT,
                    dp(activity, 12),
                    selected ? ACCENT : BORDER,
                    dp(activity, 1)
            ));
            holder.sourceIcon.setColorFilter(selected ? ACCENT : VALUE);
            holder.root.setBackground(rounded(
                    CARD,
                    dp(activity, 16),
                    selected ? ACCENT : BORDER,
                    dp(activity, selected ? 1.5f : 1f)
            ));

            holder.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    org.mayweb.streamix.PlaybackChoiceMemory.saveSource(v.getContext(), source);
                    if (listener != null) listener.onClick(source);
                }
            });

            holder.root.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    if (!television) return;
                    holder.root.setBackground(rounded(
                            hasFocus ? Color.rgb(29, 31, 24) : CARD,
                            dp(activity, 16),
                            hasFocus || selected ? ACCENT : BORDER,
                            dp(activity, hasFocus || selected ? 1.5f : 1f)
                    ));
                }
            });
        }

        @Override
        public int getItemCount() {
            return sources.size();
        }

        static final class Holder extends RecyclerView.ViewHolder {
            LinearLayout root;
            FrameLayout iconShell;
            ImageView sourceIcon;
            TextView quality;
            TextView providerBest;
            TextView title;
            TextView meta;
            TextView stats;
            ImageView selectedIcon;

            Holder(View itemView) {
                super(itemView);
                root = (LinearLayout) itemView;
                iconShell = (FrameLayout) root.getChildAt(0);
                sourceIcon = (ImageView) iconShell.getChildAt(0);

                LinearLayout copy = (LinearLayout) root.getChildAt(1);
                LinearLayout badges = (LinearLayout) copy.getChildAt(0);
                quality = (TextView) badges.getChildAt(0);
                providerBest = (TextView) badges.getChildAt(1);
                title = (TextView) copy.getChildAt(1);
                meta = (TextView) copy.getChildAt(2);
                stats = (TextView) copy.getChildAt(3);

                selectedIcon = (ImageView) root.getChildAt(2);
            }
        }
    }

    private static LinearLayout buildSourceCard(Activity activity, boolean television) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(
                dp(activity, television ? 16 : 13),
                dp(activity, television ? 15 : 13),
                dp(activity, television ? 16 : 13),
                dp(activity, television ? 15 : 13)
        );
        root.setClickable(true);
        root.setFocusable(true);
        root.setBackground(rounded(CARD, dp(activity, 16), BORDER, dp(activity, 1)));

        RecyclerView.LayoutParams rootParams = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        rootParams.bottomMargin = dp(activity, 10);
        root.setLayoutParams(rootParams);

        FrameLayout iconShell = new FrameLayout(activity);
        iconShell.setBackground(rounded(CARD_ALT, dp(activity, 12), BORDER, dp(activity, 1)));

        ImageView sourceIcon = new ImageView(activity);
        sourceIcon.setImageResource(R.drawable.ic_settings_sources);
        sourceIcon.setColorFilter(VALUE);
        sourceIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iconShell.addView(
                sourceIcon,
                new FrameLayout.LayoutParams(dp(activity, 23), dp(activity, 23), Gravity.CENTER)
        );
        root.addView(
                iconShell,
                new LinearLayout.LayoutParams(
                        dp(activity, television ? 52 : 48),
                        dp(activity, television ? 52 : 48)
                )
        );

        LinearLayout copy = new LinearLayout(activity);
        copy.setOrientation(LinearLayout.VERTICAL);

        LinearLayout badges = new LinearLayout(activity);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setGravity(Gravity.CENTER_VERTICAL);

        TextView quality = text(activity, "AUTO", television ? 13.5f : 12.5f, Color.rgb(20, 20, 20), true);
        quality.setGravity(Gravity.CENTER);
        quality.setPadding(dp(activity, 10), dp(activity, 5), dp(activity, 10), dp(activity, 5));
        quality.setBackground(rounded(ACCENT, dp(activity, 999), ACCENT, 0));
        badges.addView(quality);

        TextView best = text(activity, "BEST FROM PROVIDER", television ? 11.5f : 10.5f, ACCENT, true);
        best.setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 8), dp(activity, 4));
        best.setBackground(rounded(Color.rgb(42, 46, 20), dp(activity, 999), Color.rgb(69, 76, 25), dp(activity, 1)));
        LinearLayout.LayoutParams bestParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        bestParams.leftMargin = dp(activity, 8);
        badges.addView(best, bestParams);
        copy.addView(badges);

        TextView title = text(activity, "Source", television ? 16.5f : 14.5f, TEXT, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleParams.topMargin = dp(activity, 8);
        copy.addView(title, titleParams);

        TextView meta = text(activity, "", television ? 13 : 11.5f, VALUE, false);
        meta.setMaxLines(1);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        metaParams.topMargin = dp(activity, 5);
        copy.addView(meta, metaParams);

        TextView stats = text(activity, "", television ? 12.5f : 11.5f, MUTED, false);
        stats.setMaxLines(1);
        stats.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        statsParams.topMargin = dp(activity, 4);
        copy.addView(stats, statsParams);

        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        copyParams.leftMargin = dp(activity, 12);
        root.addView(copy, copyParams);

        ImageView selected = new ImageView(activity);
        selected.setImageResource(R.drawable.ic_settings_check);
        selected.setColorFilter(ACCENT);
        selected.setVisibility(View.GONE);
        LinearLayout.LayoutParams selectedParams = new LinearLayout.LayoutParams(
                dp(activity, 22),
                dp(activity, 22)
        );
        selectedParams.leftMargin = dp(activity, 8);
        root.addView(selected, selectedParams);

        return root;
    }

    private static String buildTechnicalLine(StreamSource source) {
        ArrayList<String> parts = new ArrayList<String>();
        add(parts, source.getReleaseType());
        add(parts, source.getCodec());
        add(parts, source.getHdr());
        add(parts, source.getAudio());
        add(parts, source.getSourceTypeLabel());
        return join(parts);
    }

    private static String buildStatsLine(StreamSource source) {
        ArrayList<String> parts = new ArrayList<String>();
        add(parts, source.getReadableSize());
        if (source.getPeers() > 0) {
            parts.add(source.getPeers() + (source.getPeers() == 1 ? " peer" : " peers"));
        }
        String group = source.getReleaseGroup();
        if (group != null && !group.trim().isEmpty()) add(parts, group);
        return join(parts);
    }

    private static void add(List<String> parts, String value) {
        if (value != null && !value.trim().isEmpty()) parts.add(value.trim());
    }

    private static String join(List<String> parts) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) result.append("  •  ");
            result.append(parts.get(i));
        }
        return result.toString();
    }

    private static TextView text(
            Context context,
            String value,
            float size,
            int color,
            boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private static GradientDrawable rounded(
            int fill,
            float radius,
            int stroke,
            float strokeWidth) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0f) {
            drawable.setStroke(Math.max(1, Math.round(strokeWidth)), stroke);
        }
        return drawable;
    }

    private static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static boolean isTelevision(Context context) {
        try {
            UiModeManager manager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
            if (manager != null && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION) {
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
