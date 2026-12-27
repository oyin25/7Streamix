package org.mayweb.streamix.live;

import android.app.Activity;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;

import org.mayweb.streamix.R;
import org.mayweb.streamix.StreamixTvPlayers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

/**
 * Channel switcher that slides over the playing video, so a viewer can change
 * channel without leaving the player.
 *
 * Built to stay light on weak Android TV boxes: only translation and alpha are
 * animated (on a hardware layer), there is no blur, rows are flat and
 * recycled, and the panel is GONE while closed.
 */
public final class LiveChannelPanel {

    public interface Host {
        void onChannelPicked(SportEvent event);

        void onPanelOpened();

        void onPanelClosed();
    }

    private static final String TAB_FAV = "fav";
    private static final String TAB_RECENT = "recent";
    private static final String TAB_LIVE = "live";
    private static final String TAB_ALL = "all";
    private static final String TAB_CAT = "cat:";

    private static final long IDLE_CLOSE_MS = 12000L;
    private static final long CARD_FLASH_MS = 3200L;
    private static final long TAB_SWITCH_DELAY_MS = 140L;

    private static final class Tab {
        final String id;
        final String label;
        TextView view;

        Tab(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private final Activity activity;
    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LiveChannelStore store;
    private final boolean tv;
    private final int panelWidth;
    private final int slideDistance;

    private final View scrim;
    private final LinearLayout panel;
    private final HorizontalScrollView tabsScroll;
    private final LinearLayout tabsRow;
    private final RecyclerView list;
    private final LinearLayoutManager layoutManager;
    private final TextView emptyView;
    private final TextView countView;

    private final LinearLayout card;
    private final TextView cardStatus;
    private final ImageView cardThumb;
    private final TextView cardTitle;
    private final TextView cardSub;
    private final TextView cardDesc;

    private final RowAdapter adapter = new RowAdapter();

    private final ArrayList<SportEvent> channels = new ArrayList<SportEvent>();
    private final ArrayList<SportEvent> liveEvents = new ArrayList<SportEvent>();
    private final HashMap<String, SportEvent> byKey = new HashMap<String, SportEvent>();
    private final HashMap<String, Integer> numbers = new HashMap<String, Integer>();
    private final ArrayList<Tab> tabs = new ArrayList<Tab>();
    private final ArrayList<SportEvent> shown = new ArrayList<SportEvent>();
    private final HashSet<String> failed = new HashSet<String>();

    private SportEvent currentEvent;
    private String currentKey = "";
    private String tuningKey = "";
    private String lastStartedKey = "";
    private String activeTab = "";
    private String pendingTab = "";
    private boolean open = false;

    private final Runnable idleRun = new Runnable() {
        @Override
        public void run() {
            close();
        }
    };

    private final Runnable tabSwitchRun = new Runnable() {
        @Override
        public void run() {
            if (!pendingTab.isEmpty() && !pendingTab.equals(activeTab)) {
                selectTab(pendingTab);
            }
        }
    };

    private final Runnable hideCardRun = new Runnable() {
        @Override
        public void run() {
            if (!open) hideCard();
        }
    };

    private final Runnable revertCardRun = new Runnable() {
        @Override
        public void run() {
            renderCurrentCard();
        }
    };

    public LiveChannelPanel(Activity activity, FrameLayout root, Host host) {
        this.activity = activity;
        this.host = host;
        this.store = new LiveChannelStore(activity);
        this.tv = StreamixTvPlayers.isTv(activity);

        int screenDp = (int) (activity.getResources().getDisplayMetrics().widthPixels
                / activity.getResources().getDisplayMetrics().density);
        int widthDp = Math.min(tv ? 400 : 340, (int) (screenDp * 0.55f));
        panelWidth = dp(widthDp);

        int margin = dp(tv ? 24 : 12);
        slideDistance = panelWidth + margin + dp(24);

        // ---- scrim: soft left-to-right fade so the panel reads on any video ----
        scrim = new View(activity);
        GradientDrawable fade = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xE6080A0D, 0x99080A0D, 0x00080A0D});
        scrim.setBackground(fade);
        scrim.setVisibility(View.GONE);
        scrim.setClickable(true);
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        root.addView(scrim, new FrameLayout.LayoutParams(
                panelWidth + margin + dp(140),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START));

        // ---- panel ----
        panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(14), dp(14), dp(10));
        panel.setBackground(shape(0xEB111419, dp(14), dp(1), 0x26FFFFFF));
        panel.setVisibility(View.GONE);
        panel.setClickable(true);

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                panelWidth,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.START);
        panelParams.setMargins(margin, margin, 0, margin);
        root.addView(panel, panelParams);

        // header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.BOTTOM);

        LinearLayout titles = new LinearLayout(activity);
        titles.setOrientation(LinearLayout.VERTICAL);

        TextView kicker = text("LIVE TV", 10f, color(R.color.live_text_muted), true);
        kicker.setLetterSpacing(0.14f);
        titles.addView(kicker);

        TextView title = text("Channels", 20f, Color.WHITE, true);
        titles.addView(title);

        header.addView(titles, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        countView = text("", 11f, color(R.color.live_text_muted), false);
        header.addView(countView);

        panel.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // tabs
        tabsScroll = new HorizontalScrollView(activity);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        tabsScroll.setClipToPadding(false);
        tabsScroll.setPadding(dp(2), dp(2), dp(2), dp(2));

        tabsRow = new LinearLayout(activity);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsScroll.addView(tabsRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams tabsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tabsParams.topMargin = dp(12);
        tabsParams.bottomMargin = dp(8);
        panel.addView(tabsScroll, tabsParams);

        // list
        FrameLayout listHolder = new FrameLayout(activity);

        list = new RecyclerView(activity);
        layoutManager = new LinearLayoutManager(activity);
        list.setLayoutManager(layoutManager);
        list.setAdapter(adapter);
        list.setItemAnimator(null);
        list.setHasFixedSize(true);
        list.setItemViewCacheSize(8);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setClipToPadding(false);
        list.setPadding(dp(2), dp(2), dp(2), dp(2));
        listHolder.addView(list, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        emptyView = text("", 13f, color(R.color.live_text_secondary), false);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(24), dp(24), dp(24), dp(24));
        emptyView.setVisibility(View.GONE);
        listHolder.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        panel.addView(listHolder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        if (tv) {
            LinearLayout hints = new LinearLayout(activity);
            hints.setOrientation(LinearLayout.HORIZONTAL);
            hints.setGravity(Gravity.CENTER_VERTICAL);
            hints.setPadding(dp(4), dp(10), dp(4), dp(2));
            addHint(hints, "OK", "Watch");
            addHint(hints, "< >", "Tabs");
            addHint(hints, "HOLD OK", "Favourite");
            addHint(hints, "BACK", "Close");
            panel.addView(hints, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // ---- now-watching card (bottom right) ----
        card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(shape(0xF0111419, dp(12), dp(1), 0x26FFFFFF));
        card.setVisibility(View.GONE);

        LinearLayout cardTop = new LinearLayout(activity);
        cardTop.setOrientation(LinearLayout.HORIZONTAL);
        cardTop.setGravity(Gravity.CENTER_VERTICAL);

        TextView cardKicker = text("\u25CF  Watching now", 11f,
                color(R.color.live_accent), true);
        cardTop.addView(cardKicker, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        cardStatus = text("", 11f, color(R.color.live_status), true);
        cardTop.addView(cardStatus);
        card.addView(cardTop);

        LinearLayout cardMid = new LinearLayout(activity);
        cardMid.setOrientation(LinearLayout.HORIZONTAL);
        cardMid.setGravity(Gravity.CENTER_VERTICAL);

        cardThumb = new ImageView(activity);
        cardThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cardThumb.setBackground(shape(color(R.color.live_surface_3), dp(6), 0, 0));
        cardMid.addView(cardThumb, new LinearLayout.LayoutParams(dp(104), dp(58)));

        LinearLayout cardText = new LinearLayout(activity);
        cardText.setOrientation(LinearLayout.VERTICAL);

        cardTitle = text("", 15f, Color.WHITE, true);
        cardTitle.setSingleLine(true);
        cardTitle.setEllipsize(TextUtils.TruncateAt.END);
        cardText.addView(cardTitle);

        cardSub = text("", 12f, color(R.color.live_text_secondary), false);
        cardSub.setSingleLine(true);
        cardSub.setEllipsize(TextUtils.TruncateAt.END);
        cardText.addView(cardSub);

        LinearLayout.LayoutParams cardTextParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cardTextParams.leftMargin = dp(12);
        cardMid.addView(cardText, cardTextParams);

        LinearLayout.LayoutParams cardMidParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cardMidParams.topMargin = dp(10);
        card.addView(cardMid, cardMidParams);

        cardDesc = text("", 11f, color(R.color.live_text_muted), false);
        cardDesc.setMaxLines(2);
        cardDesc.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        descParams.topMargin = dp(8);
        card.addView(cardDesc, descParams);

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                dp(tv ? 340 : 290),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        cardParams.setMargins(0, 0, margin, margin);
        root.addView(card, cardParams);
    }

    // =====================================================================
    // Public API
    // =====================================================================

    public boolean isOpen() {
        return open;
    }

    public boolean canOpen() {
        return LiveChannelSession.size() > 1;
    }

    public void open() {
        if (open || !canOpen()) return;

        loadData();
        buildTabs();
        open = true;

        handler.removeCallbacks(hideCardRun);
        handler.removeCallbacks(revertCardRun);

        scrim.animate().cancel();
        panel.animate().cancel();

        scrim.setVisibility(View.VISIBLE);
        panel.setVisibility(View.VISIBLE);
        scrim.setAlpha(0f);
        panel.setAlpha(0f);
        panel.setTranslationX(-slideDistance);

        scrim.animate()
                .alpha(1f)
                .setDuration(240L)
                .start();

        panel.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(280L)
                .setInterpolator(new DecelerateInterpolator(1.8f))
                .withLayer()
                .start();

        renderCurrentCard();
        showCard(110L);

        host.onPanelOpened();
        focusCurrentSoon();
        scheduleIdle();
    }

    public void close() {
        if (!open) return;
        open = false;

        handler.removeCallbacks(idleRun);
        handler.removeCallbacks(tabSwitchRun);

        scrim.animate().cancel();
        panel.animate().cancel();

        scrim.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!open) scrim.setVisibility(View.GONE);
                    }
                })
                .start();

        panel.animate()
                .translationX(-slideDistance)
                .alpha(0f)
                .setDuration(200L)
                .setInterpolator(new AccelerateInterpolator(1.4f))
                .withLayer()
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!open) panel.setVisibility(View.GONE);
                    }
                })
                .start();

        hideCard();
        host.onPanelClosed();
    }

    public void destroy() {
        handler.removeCallbacksAndMessages(null);
        scrim.animate().cancel();
        panel.animate().cancel();
        card.animate().cancel();
    }

    public void onUserActivity() {
        if (open) scheduleIdle();
    }

    /** @return true when the key was consumed by the panel. */
    public boolean handleKey(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;

        if (code == KeyEvent.KEYCODE_BACK
                || code == KeyEvent.KEYCODE_ESCAPE
                || code == KeyEvent.KEYCODE_MENU) {
            if (down) close();
            return true;
        }

        // Left / Right while browsing the list move between the tabs
        // (Favourites, Recent, Live, All...). Back closes the panel.
        if ((code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT)
                && list.hasFocus()) {
            if (down) switchTab(code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
            return true;
        }

        return false;
    }

    /** The event that is on screen when the player opens. */
    public void setCurrent(SportEvent event) {
        currentEvent = event;
        currentKey = event == null ? "" : event.key;
        lastStartedKey = "";
        renderCurrentCard();
    }

    /** A channel was picked; the old stream keeps playing until the new one is ready. */
    public void setTuning(SportEvent event) {
        if (event == null) return;

        handler.removeCallbacks(revertCardRun);
        tuningKey = event.key;
        lastStartedKey = "";

        renderCard(event, "Tuning\u2026", color(R.color.live_accent));
        adapter.notifyDataSetChanged();

        if (!open) showCardBriefly();
    }

    /** Playback of {@code event} actually started. */
    public void onPlaybackStarted(SportEvent event) {
        if (event == null) return;
        if (event.key.equals(lastStartedKey) && tuningKey.isEmpty()) return;

        lastStartedKey = event.key;
        tuningKey = "";
        currentEvent = event;
        currentKey = event.key;
        failed.remove(event.key);
        store.addRecent(event.key);

        renderCard(event, isLiveLike(event) ? "Live" : "Replay", color(R.color.live_status));
        if (open) adapter.notifyDataSetChanged();
        if (!open && card.getVisibility() == View.VISIBLE) {
            handler.removeCallbacks(hideCardRun);
            handler.postDelayed(hideCardRun, 1600L);
        }
    }

    /** Looking up streams failed; whatever was playing keeps playing. */
    public void setFailed(SportEvent event, String message) {
        if (event == null) return;

        tuningKey = "";
        failed.add(event.key);
        adapter.notifyDataSetChanged();

        if (currentEvent != null) {
            renderCard(currentEvent, message, color(R.color.live_danger));
        } else {
            renderCard(event, message, color(R.color.live_danger));
        }

        handler.removeCallbacks(revertCardRun);
        handler.postDelayed(revertCardRun, 2800L);

        if (!open) showCardBriefly();
    }

    /** Every source of this channel failed. */
    public void markFailed(SportEvent event) {
        if (event == null) return;

        failed.add(event.key);
        if (event.key.equals(tuningKey)) {
            tuningKey = "";
            currentEvent = event;
            currentKey = event.key;
        }
        renderCard(event, "Unavailable", color(R.color.live_danger));
        if (open) adapter.notifyDataSetChanged();
    }

    /** Next or previous channel for CH+/CH-, skipping known-dead ones. */
    public SportEvent adjacent(int delta) {
        loadData();

        ArrayList<SportEvent> base = channels;
        if (currentEvent != null
                && currentEvent.state == SportEvent.State.LIVE
                && liveEvents.size() > 1) {
            base = liveEvents;
        }
        if (base.size() < 2) base = liveEvents;
        if (base.size() < 2) return null;

        String anchor = tuningKey.isEmpty() ? currentKey : tuningKey;
        int index = -1;
        for (int i = 0; i < base.size(); i++) {
            if (base.get(i).key.equals(anchor)) {
                index = i;
                break;
            }
        }

        int count = base.size();
        int start = index < 0 ? (delta > 0 ? -1 : 0) : index;

        for (int step = 1; step <= count; step++) {
            int i = (((start + delta * step) % count) + count) % count;
            SportEvent candidate = base.get(i);
            if (candidate.key.equals(anchor)) return null;
            if (!failed.contains(candidate.key) || step == count) return candidate;
        }
        return null;
    }

    // =====================================================================
    // Data
    // =====================================================================

    private void loadData() {
        channels.clear();
        liveEvents.clear();
        byKey.clear();
        numbers.clear();

        for (SportEvent event : LiveChannelSession.get()) {
            byKey.put(event.key, event);
            if (event.state == SportEvent.State.CHANNEL) {
                channels.add(event);
            } else if (event.state == SportEvent.State.LIVE) {
                liveEvents.add(event);
            }
        }

        for (int i = 0; i < channels.size(); i++) {
            numbers.put(channels.get(i).key, i + 1);
        }

        if (currentEvent != null && !byKey.containsKey(currentEvent.key)) {
            byKey.put(currentEvent.key, currentEvent);
        }
    }

    private String categoryOf(SportEvent event) {
        String sport = event.sport == null ? "" : event.sport.trim();
        if (sport.isEmpty() || "Other".equalsIgnoreCase(sport)) return "General";
        return sport;
    }

    private ArrayList<SportEvent> itemsFor(String id) {
        ArrayList<SportEvent> out = new ArrayList<SportEvent>();

        if (TAB_LIVE.equals(id)) {
            out.addAll(liveEvents);
        } else if (TAB_ALL.equals(id)) {
            out.addAll(channels);
        } else if (TAB_FAV.equals(id)) {
            for (SportEvent event : channels) {
                if (store.isFav(event.key)) out.add(event);
            }
            for (SportEvent event : liveEvents) {
                if (store.isFav(event.key)) out.add(event);
            }
        } else if (TAB_RECENT.equals(id)) {
            for (String key : store.recents()) {
                SportEvent event = byKey.get(key);
                if (event != null) out.add(event);
            }
        } else if (id.startsWith(TAB_CAT)) {
            String name = id.substring(TAB_CAT.length());
            for (SportEvent event : channels) {
                if (name.equals(categoryOf(event))) out.add(event);
            }
        }
        return out;
    }

    // =====================================================================
    // Tabs
    // =====================================================================

    private void buildTabs() {
        tabs.clear();
        tabsRow.removeAllViews();

        tabs.add(new Tab(TAB_FAV, "Favourites"));
        if (!itemsFor(TAB_RECENT).isEmpty()) tabs.add(new Tab(TAB_RECENT, "Recent"));
        if (!liveEvents.isEmpty()) tabs.add(new Tab(TAB_LIVE, "Live now"));
        tabs.add(new Tab(TAB_ALL, "All " + channels.size()));

        final HashMap<String, Integer> counts = new HashMap<String, Integer>();
        for (SportEvent event : channels) {
            String category = categoryOf(event);
            Integer old = counts.get(category);
            counts.put(category, old == null ? 1 : old + 1);
        }

        if (counts.size() > 1) {
            ArrayList<String> names = new ArrayList<String>(counts.keySet());
            Collections.sort(names, new Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    return counts.get(b) - counts.get(a);
                }
            });
            for (int i = 0; i < names.size() && i < 6; i++) {
                tabs.add(new Tab(TAB_CAT + names.get(i), names.get(i)));
            }
        }

        for (final Tab tab : tabs) {
            TextView view = text(tabLabel(tab), 12f, color(R.color.live_text_secondary), true);
            view.setGravity(Gravity.CENTER);
            view.setPadding(dp(12), dp(7), dp(12), dp(7));
            view.setFocusable(true);
            view.setClickable(true);
            view.setBackground(tabBackground());
            view.setSingleLine(true);

            view.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    handler.removeCallbacks(tabSwitchRun);
                    selectTab(tab.id);
                }
            });

            view.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    if (!hasFocus || tab.id.equals(activeTab)) return;
                    pendingTab = tab.id;
                    handler.removeCallbacks(tabSwitchRun);
                    handler.postDelayed(tabSwitchRun, TAB_SWITCH_DELAY_MS);
                }
            });

            tab.view = view;

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            params.rightMargin = dp(6);
            tabsRow.addView(view, params);
        }

        String start = defaultTab();
        activeTab = "";
        selectTab(start);
    }

    private String defaultTab() {
        if (currentEvent != null && currentEvent.state == SportEvent.State.LIVE
                && !liveEvents.isEmpty()) {
            return TAB_LIVE;
        }
        if (store.favCount() > 0 && !itemsFor(TAB_FAV).isEmpty()) return TAB_FAV;
        return TAB_ALL;
    }

    private String tabLabel(Tab tab) {
        if (TAB_FAV.equals(tab.id)) {
            int count = itemsFor(TAB_FAV).size();
            return count > 0 ? tab.label + "  " + count : tab.label;
        }
        return tab.label;
    }

    private void selectTab(String id) {
        if (id == null || id.isEmpty()) return;

        activeTab = id;
        pendingTab = id;

        for (Tab tab : tabs) {
            if (tab.view == null) continue;
            boolean on = tab.id.equals(id);
            tab.view.setSelected(on);
            tab.view.setTextColor(on
                    ? color(R.color.live_accent)
                    : color(R.color.live_text_secondary));
        }

        shown.clear();
        shown.addAll(itemsFor(id));
        adapter.notifyDataSetChanged();
        layoutManager.scrollToPositionWithOffset(0, 0);

        int total = shown.size();
        countView.setText(total + (total == 1 ? " channel" : " channels"));

        if (shown.isEmpty()) {
            emptyView.setText(TAB_FAV.equals(id)
                    ? "No favourites yet.\nHold OK on a channel to add one."
                    : "Nothing here yet.");
            emptyView.setVisibility(View.VISIBLE);
        } else {
            emptyView.setVisibility(View.GONE);
        }
    }

    private void switchTab(int delta) {
        int index = -1;
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).id.equals(activeTab)) {
                index = i;
                break;
            }
        }

        int next = index + delta;
        if (index < 0 || next < 0 || next >= tabs.size()) return;

        handler.removeCallbacks(tabSwitchRun);
        Tab tab = tabs.get(next);
        selectTab(tab.id);

        if (tab.view != null) {
            tabsScroll.smoothScrollTo(Math.max(0, tab.view.getLeft() - dp(24)), 0);
        }

        // Quick slide so the change reads as moving sideways.
        list.animate().cancel();
        list.setTranslationX(delta * dp(18));
        list.setAlpha(0.35f);
        list.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(180L)
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .withLayer()
                .start();

        if (!shown.isEmpty()) {
            focusRowLater(0, 2);
        } else if (tab.view != null) {
            tab.view.requestFocus();
        }
    }

    private void refreshFavouriteTab() {
        for (Tab tab : tabs) {
            if (TAB_FAV.equals(tab.id) && tab.view != null) {
                tab.view.setText(tabLabel(tab));
            }
        }
    }

    // =====================================================================
    // Focus, idle
    // =====================================================================

    private void scheduleIdle() {
        handler.removeCallbacks(idleRun);
        handler.postDelayed(idleRun, IDLE_CLOSE_MS);
    }

    private void focusCurrentSoon() {
        list.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!open) return;

                if (shown.isEmpty()) {
                    for (Tab tab : tabs) {
                        if (tab.id.equals(activeTab) && tab.view != null) {
                            tab.view.requestFocus();
                            return;
                        }
                    }
                    return;
                }

                int position = 0;
                for (int i = 0; i < shown.size(); i++) {
                    if (shown.get(i).key.equals(currentKey)) {
                        position = i;
                        break;
                    }
                }

                layoutManager.scrollToPositionWithOffset(position, dp(80));
                focusRowLater(position, 2);
            }
        }, 120L);
    }

    private void focusRowLater(final int position, final int attempts) {
        list.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!open) return;

                RecyclerView.ViewHolder holder =
                        list.findViewHolderForAdapterPosition(position);
                if (holder != null) {
                    holder.itemView.requestFocus();
                } else if (attempts > 0) {
                    focusRowLater(position, attempts - 1);
                } else {
                    list.requestFocus();
                }
            }
        }, 50L);
    }

    // =====================================================================
    // Card
    // =====================================================================

    private void renderCurrentCard() {
        if (currentEvent == null) return;

        String status;
        int statusColor;
        if (failed.contains(currentEvent.key)) {
            status = "Unavailable";
            statusColor = color(R.color.live_danger);
        } else {
            status = isLiveLike(currentEvent) ? "Live" : "Replay";
            statusColor = color(R.color.live_status);
        }
        renderCard(currentEvent, status, statusColor);
    }

    private void renderCard(SportEvent event, String status, int statusColor) {
        if (event == null) return;

        cardStatus.setText(status);
        cardStatus.setTextColor(statusColor);
        cardTitle.setText(event.title);
        cardSub.setText(subLine(event));

        String description = event.description == null ? "" : event.description.trim();
        cardDesc.setText(description);
        cardDesc.setVisibility(description.isEmpty() ? View.GONE : View.VISIBLE);

        String art = event.artwork();
        Glide.with(activity.getApplicationContext()).clear(cardThumb);
        cardThumb.setImageDrawable(null);
        if (art != null && !art.isEmpty()) {
            Glide.with(activity.getApplicationContext())
                    .load(art)
                    .override(dp(208), dp(116))
                    .transform(new CenterCrop(), new RoundedCorners(dp(6)))
                    .into(cardThumb);
        }
    }

    private void showCard(long delay) {
        card.animate().cancel();

        if (card.getVisibility() == View.VISIBLE && card.getAlpha() >= 1f) return;

        card.setVisibility(View.VISIBLE);
        card.setAlpha(0f);
        card.setTranslationY(dp(24));
        card.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(240L)
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .withLayer()
                .start();
    }

    private void hideCard() {
        handler.removeCallbacks(hideCardRun);
        card.animate().cancel();

        if (card.getVisibility() != View.VISIBLE) return;

        card.animate()
                .alpha(0f)
                .translationY(dp(16))
                .setStartDelay(0L)
                .setDuration(180L)
                .setInterpolator(new AccelerateInterpolator(1.3f))
                .withLayer()
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!open) card.setVisibility(View.GONE);
                    }
                })
                .start();
    }

    private void showCardBriefly() {
        showCard(0L);
        handler.removeCallbacks(hideCardRun);
        handler.postDelayed(hideCardRun, CARD_FLASH_MS);
    }

    // =====================================================================
    // Rows
    // =====================================================================

    private final class RowHolder extends RecyclerView.ViewHolder {
        final LinearLayout root;
        final TextView number;
        final ImageView logo;
        final TextView title;
        final TextView sub;
        final ProgressBar spinner;
        final EqView eq;
        final ImageView star;

        RowHolder(LinearLayout root, TextView number, ImageView logo, TextView title,
                  TextView sub, ProgressBar spinner, EqView eq, ImageView star) {
            super(root);
            this.root = root;
            this.number = number;
            this.logo = logo;
            this.title = title;
            this.sub = sub;
            this.spinner = spinner;
            this.eq = eq;
            this.star = star;
        }
    }

    private final class RowAdapter extends RecyclerView.Adapter<RowHolder> {

        @Override
        public RowHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), 0, dp(12), 0);
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackground(rowBackground());

            RecyclerView.LayoutParams rowParams = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
            rowParams.bottomMargin = dp(4);
            row.setLayoutParams(rowParams);

            TextView number = text("", 12f, color(R.color.live_text_muted), true);
            number.setGravity(Gravity.CENTER);
            row.addView(number, new LinearLayout.LayoutParams(dp(34),
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            ImageView logo = new ImageView(activity);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            logo.setPadding(dp(4), dp(4), dp(4), dp(4));
            logo.setBackground(shape(color(R.color.live_surface_4), dp(8), 0, 0));
            LinearLayout.LayoutParams logoParams =
                    new LinearLayout.LayoutParams(dp(40), dp(40));
            logoParams.leftMargin = dp(4);
            row.addView(logo, logoParams);

            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);

            TextView title = text("", 14f, Color.WHITE, true);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            column.addView(title);

            TextView sub = text("", 11f, color(R.color.live_text_muted), false);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            column.addView(sub);

            LinearLayout.LayoutParams columnParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            columnParams.leftMargin = dp(12);
            row.addView(column, columnParams);

            ProgressBar spinner = new ProgressBar(
                    activity, null, android.R.attr.progressBarStyleSmall);
            spinner.getIndeterminateDrawable().setColorFilter(
                    color(R.color.live_accent), PorterDuff.Mode.SRC_IN);
            spinner.setVisibility(View.GONE);
            LinearLayout.LayoutParams spinnerParams =
                    new LinearLayout.LayoutParams(dp(16), dp(16));
            spinnerParams.leftMargin = dp(8);
            row.addView(spinner, spinnerParams);

            EqView eq = new EqView(activity, color(R.color.live_accent));
            eq.setVisibility(View.GONE);
            LinearLayout.LayoutParams eqParams =
                    new LinearLayout.LayoutParams(dp(16), dp(14));
            eqParams.leftMargin = dp(8);
            row.addView(eq, eqParams);

            ImageView star = new ImageView(activity);
            star.setImageResource(R.drawable.ic_ch_star);
            star.setVisibility(View.GONE);
            LinearLayout.LayoutParams starParams =
                    new LinearLayout.LayoutParams(dp(16), dp(16));
            starParams.leftMargin = dp(8);
            row.addView(star, starParams);

            final RowHolder holder =
                    new RowHolder(row, number, logo, title, sub, spinner, eq, star);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int position = holder.getAdapterPosition();
                    if (position == RecyclerView.NO_POSITION || position >= shown.size()) return;
                    host.onChannelPicked(shown.get(position));
                }
            });

            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    int position = holder.getAdapterPosition();
                    if (position == RecyclerView.NO_POSITION || position >= shown.size()) {
                        return true;
                    }
                    toggleFavourite(holder, position);
                    return true;
                }
            });

            return holder;
        }

        @Override
        public void onBindViewHolder(RowHolder holder, int position) {
            SportEvent event = shown.get(position);

            boolean current = event.key.equals(currentKey) && tuningKey.isEmpty();
            boolean tuning = event.key.equals(tuningKey);
            boolean dead = failed.contains(event.key);

            holder.root.setActivated(current || tuning);
            holder.root.setAlpha(dead && !current ? 0.5f : 1f);

            Integer number = numbers.get(event.key);
            if (number != null) {
                holder.number.setText(String.valueOf(number));
                holder.number.setTextColor(color(R.color.live_text_muted));
            } else {
                holder.number.setText("\u25CF");
                holder.number.setTextColor(color(R.color.live_danger));
            }

            holder.title.setText(event.title);

            if (dead) {
                holder.sub.setText("Unavailable right now");
                holder.sub.setTextColor(color(R.color.live_danger));
            } else {
                holder.sub.setText(subLine(event));
                holder.sub.setTextColor(color(R.color.live_text_muted));
            }

            holder.spinner.setVisibility(tuning ? View.VISIBLE : View.GONE);
            holder.eq.setVisibility(current ? View.VISIBLE : View.GONE);
            holder.eq.setPlaying(current);
            holder.star.setVisibility(store.isFav(event.key) ? View.VISIBLE : View.GONE);

            Glide.with(activity.getApplicationContext()).clear(holder.logo);
            holder.logo.setImageDrawable(null);
            String art = event.poster != null && !event.poster.isEmpty()
                    ? event.poster : event.background;
            if (art != null && !art.isEmpty()) {
                Glide.with(activity.getApplicationContext())
                        .load(art)
                        .override(dp(80), dp(80))
                        .fitCenter()
                        .into(holder.logo);
            }
        }

        @Override
        public void onViewRecycled(RowHolder holder) {
            holder.eq.setPlaying(false);
            Glide.with(activity.getApplicationContext()).clear(holder.logo);
            holder.logo.setImageDrawable(null);
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    private void toggleFavourite(RowHolder holder, final int position) {
        SportEvent event = shown.get(position);
        boolean now = store.toggleFav(event.key);

        refreshFavouriteTab();

        if (TAB_FAV.equals(activeTab) && !now) {
            shown.remove(position);
            adapter.notifyItemRemoved(position);

            int total = shown.size();
            countView.setText(total + (total == 1 ? " channel" : " channels"));

            if (shown.isEmpty()) {
                selectTab(TAB_FAV);
                for (Tab tab : tabs) {
                    if (TAB_FAV.equals(tab.id) && tab.view != null) tab.view.requestFocus();
                }
            } else {
                focusRowLater(Math.min(position, shown.size() - 1), 2);
            }
            return;
        }

        holder.star.setVisibility(now ? View.VISIBLE : View.GONE);
        if (now) {
            holder.star.setScaleX(0.4f);
            holder.star.setScaleY(0.4f);
            holder.star.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220L)
                    .setInterpolator(new OvershootInterpolator(2.2f))
                    .start();
        }
    }

    // =====================================================================
    // Small views and helpers
    // =====================================================================

    /** Three bars that bounce while a channel is playing. One cheap animator. */
    private static final class EqView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private ValueAnimator animator;
        private float phase = 0f;
        private boolean playing = false;

        EqView(Activity activity, int color) {
            super(activity);
            paint.setColor(color);
        }

        void setPlaying(boolean on) {
            playing = on;
            if (on && isAttachedToWindow()) start();
            else stop();
        }

        private void start() {
            if (animator != null) return;
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(900L);
            animator.setInterpolator(new LinearInterpolator());
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    phase = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            animator.start();
        }

        private void stop() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (playing) start();
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float bar = w / 5f;

            for (int i = 0; i < 3; i++) {
                double angle = (phase + i * 0.33f) * Math.PI * 2.0;
                float level = 0.35f + 0.65f * (float) (0.5 + 0.5 * Math.sin(angle));
                float left = i * bar * 2f;
                rect.set(left, h * (1f - level), left + bar, h);
                canvas.drawRoundRect(rect, bar / 2f, bar / 2f, paint);
            }
        }
    }

    private void addHint(LinearLayout parent, String key, String label) {
        TextView keyView = text(key, 9f, color(R.color.live_text_secondary), true);
        keyView.setPadding(dp(6), dp(2), dp(6), dp(2));
        keyView.setBackground(shape(Color.TRANSPARENT, dp(4), dp(1), 0x40FFFFFF));
        parent.addView(keyView);

        TextView labelView = text(label, 10f, color(R.color.live_text_muted), false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.leftMargin = dp(6);
        params.rightMargin = dp(14);
        parent.addView(labelView, params);
    }

    private StateListDrawable rowBackground() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                shape(color(R.color.live_surface_3), dp(10), dp(2), color(R.color.live_accent)));
        states.addState(new int[]{android.R.attr.state_activated},
                shape(color(R.color.live_accent_faint), dp(10), dp(1), color(R.color.live_accent_soft)));
        states.addState(new int[]{},
                shape(Color.TRANSPARENT, dp(10), 0, 0));
        states.setEnterFadeDuration(140);
        states.setExitFadeDuration(140);
        return states;
    }

    private StateListDrawable tabBackground() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                shape(color(R.color.live_surface_3), dp(8), dp(2), 0xCCFFFFFF));
        states.addState(new int[]{android.R.attr.state_selected},
                shape(color(R.color.live_accent_soft), dp(8), 0, 0));
        states.addState(new int[]{},
                shape(color(R.color.live_surface_2), dp(8), 0, 0));
        states.setEnterFadeDuration(120);
        states.setExitFadeDuration(120);
        return states;
    }

    private GradientDrawable shape(int fill, int radius, int strokeWidth, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0) drawable.setStroke(strokeWidth, strokeColor);
        return drawable;
    }

    private TextView text(String value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setIncludeFontPadding(false);
        return view;
    }

    private String subLine(SportEvent event) {
        String first = event.league == null || event.league.isEmpty()
                ? categoryOf(event) : event.league;

        ArrayList<String> names = event.sourceNames();
        if (!names.isEmpty() && event.state == SportEvent.State.CHANNEL) {
            return first + "  \u00B7  " + names.get(0);
        }
        if (event.state == SportEvent.State.LIVE) {
            return first + "  \u00B7  Live";
        }
        return first;
    }

    private boolean isLiveLike(SportEvent event) {
        return event.state == SportEvent.State.LIVE
                || event.state == SportEvent.State.CHANNEL;
    }

    private int color(int res) {
        return ContextCompat.getColor(activity, res);
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}
