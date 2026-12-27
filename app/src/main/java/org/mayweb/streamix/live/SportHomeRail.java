package org.mayweb.streamix.live;

import android.app.Activity;
import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.mayweb.streamix.LiveTvActivity;

import java.util.ArrayList;
import java.util.Collections;

/**
 * "Live now" rail for the Home screen.
 *
 * Shows only popular matches that are actually live (top competitions, see
 * {@link SportRepository}'s scoring) and stays completely hidden otherwise, so
 * users who have no sports add-on never see it and never pay for a request.
 *
 * Self-contained: Home creates it, inserts it into its content column, and
 * calls {@link #start()} / {@link #stop()} from onResume / onPause.
 */
public final class SportHomeRail extends LinearLayout {

    /** Events scoring below this (top-competition boost is +50) are not "popular". */
    static final int MIN_SCORE = 50;
    private static final int MAX_CARDS = 8;

    private static final long FRESH_MS = 60000L;
    private static final long TICK_MS = 30000L;

    private static final String PREFS = "streamix_sport";
    private static final String K_HOME = "show_on_home";

    // Shared by every instance so coming back to Home is instant.
    private static SportRepository.Snapshot cache;
    private static long cacheAt = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<SportEvent> events = new ArrayList<SportEvent>();
    private final Activity activity;
    private final boolean tv;
    private final int pageH;

    private RecyclerView list;
    private CardAdapter adapter;
    private SportRepository.Handle loadHandle;
    private SportStreams.Handle playHandle;
    private String startingKey = "";
    private boolean started = false;
    private boolean shownOnce = false;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!started) return;

            if (cache != null) {
                cache = cache.refreshStates(System.currentTimeMillis());
                render();
            }
            if (System.currentTimeMillis() - cacheAt > FRESH_MS) refresh();

            handler.postDelayed(this, TICK_MS);
        }
    };

    public SportHomeRail(Activity activity) {
        super(activity);
        this.activity = activity;
        this.tv = isTv(activity);
        this.pageH = dp(tv ? 48 : 16);

        setOrientation(VERTICAL);
        setVisibility(GONE);
        buildHeader();
        buildList();
    }

    // ---------------------------------------------------------------------
    // Preference
    // ---------------------------------------------------------------------

    public static boolean isEnabled(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(K_HOME, true);
    }

    public static void setEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(K_HOME, enabled).apply();
    }

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    public void start() {
        started = true;

        if (!isEnabled(activity)) {
            setVisibility(GONE);
            return;
        }

        if (cache != null) render();

        if (System.currentTimeMillis() - cacheAt > FRESH_MS) refresh();

        handler.removeCallbacks(tick);
        handler.postDelayed(tick, TICK_MS);
    }

    public void stop() {
        started = false;
        handler.removeCallbacksAndMessages(null);

        if (loadHandle != null) {
            loadHandle.cancel();
            loadHandle = null;
        }
        if (playHandle != null) {
            playHandle.cancel();
            playHandle = null;
            startingKey = "";
        }
    }

    private void refresh() {
        if (loadHandle != null) loadHandle.cancel();

        loadHandle = SportRepository.loadHome(
                activity,
                new SportRepository.Listener() {
                    @Override
                    public void onSnapshot(SportRepository.Snapshot snapshot) {
                        if (!started || activity.isFinishing()) return;
                        if (snapshot.loading) return; // render only the final result

                        cache = snapshot;
                        cacheAt = System.currentTimeMillis();
                        render();
                    }
                });
    }

    // ---------------------------------------------------------------------
    // Model
    // ---------------------------------------------------------------------

    private void render() {
        ArrayList<SportEvent> next = new ArrayList<SportEvent>();

        if (cache != null) {
            for (SportEvent event : cache.events) {
                if (event.isLive() && event.score >= MIN_SCORE) next.add(event);
            }
        }

        Collections.sort(next, SportRepository.BY_POPULARITY);
        if (next.size() > MAX_CARDS) {
            next = new ArrayList<SportEvent>(next.subList(0, MAX_CARDS));
        }

        boolean same = next.size() == events.size();
        for (int i = 0; same && i < next.size(); i++) {
            same = next.get(i).key.equals(events.get(i).key);
        }

        if (!same) {
            events.clear();
            events.addAll(next);
            adapter.notifyDataSetChanged();
        }

        if (events.isEmpty()) {
            setVisibility(GONE);
            return;
        }

        if (getVisibility() != VISIBLE) {
            setVisibility(VISIBLE);
            if (!shownOnce) {
                shownOnce = true;
                setAlpha(0f);
                animate().alpha(1f).setDuration(220L).start();
            } else {
                setAlpha(1f);
            }
        }
    }

    // ---------------------------------------------------------------------
    // UI
    // ---------------------------------------------------------------------

    private void buildHeader() {
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(pageH, dp(18), pageH, dp(8));

        View dot = new View(activity);
        dot.setBackground(round(Color.rgb(255, 77, 100), dp(5)));
        LayoutParams dotParams = new LayoutParams(dp(9), dp(9));
        dotParams.rightMargin = dp(8);
        header.addView(dot, dotParams);

        TextView title = new TextView(activity);
        title.setText("Live now");
        title.setTextColor(Color.WHITE);
        title.setTextSize(tv ? 20f : 18f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(title);

        TextView sport = new TextView(activity);
        sport.setText("  \u00B7  Sport");
        sport.setTextColor(Color.rgb(150, 150, 160));
        sport.setTextSize(13f);
        header.addView(sport);

        View spacer = new View(activity);
        header.addView(spacer, new LayoutParams(0, 1, 1f));

        TextView seeAll = new TextView(activity);
        seeAll.setText("See all");
        seeAll.setTextColor(Color.rgb(213, 234, 50));
        seeAll.setTextSize(13f);
        seeAll.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        seeAll.setPadding(dp(12), dp(8), dp(12), dp(8));
        seeAll.setFocusable(true);
        seeAll.setClickable(true);
        seeAll.setBackground(focusRing(dp(16), Color.TRANSPARENT));
        seeAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                activity.startActivity(new Intent(activity, LiveTvActivity.class));
            }
        });
        header.addView(seeAll);

        addView(header, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildList() {
        list = new RecyclerView(activity);
        list.setLayoutManager(new LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false));
        list.setHasFixedSize(true);
        list.setItemViewCacheSize(4);
        list.setClipToPadding(false);
        list.setPadding(pageH - dp(5), 0, pageH - dp(5), dp(4));
        list.setOverScrollMode(OVER_SCROLL_NEVER);
        adapter = new CardAdapter();
        list.setAdapter(adapter);

        addView(list, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private int cardWidth() {
        if (tv) return dp(300);
        int screen = activity.getResources().getDisplayMetrics().widthPixels;
        return Math.max(dp(240), Math.min(dp(320), Math.round(screen * 0.68f)));
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final FrameLayout root;
        final android.widget.ImageView art;
        final TextView title;
        final TextView meta;
        final TextView time;

        Holder(FrameLayout root, android.widget.ImageView art, TextView title,
               TextView meta, TextView time) {
            super(root);
            this.time = time;
            this.root = root;
            this.art = art;
            this.title = title;
            this.meta = meta;
        }
    }

    private final class CardAdapter extends RecyclerView.Adapter<Holder> {

        CardAdapter() {
            setHasStableIds(true);
        }

        @Override
        public long getItemId(int position) {
            return events.get(position).key.hashCode();
        }

        @Override
        public int getItemCount() {
            return events.size();
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            final int width = cardWidth();
            final int height = Math.round(width * 9f / 16f);

            FrameLayout root = new FrameLayout(activity);
            root.setBackground(round(Color.rgb(28, 28, 34), dp(16)));
            root.setForeground(focusStroke(dp(16)));
            root.setFocusable(true);
            root.setClickable(true);
            root.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(16));
                }
            });
            root.setClipToOutline(true);

            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(width, height);
            params.setMargins(dp(5), dp(4), dp(5), dp(4));
            root.setLayoutParams(params);

            android.widget.ImageView art = new android.widget.ImageView(activity);
            art.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
            root.addView(art, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            View scrim = new View(activity);
            scrim.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    new int[]{Color.parseColor("#F2080A0D"), Color.parseColor("#80080A0D"),
                            Color.TRANSPARENT}));
            root.addView(scrim, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView badge = new TextView(activity);
            badge.setText("LIVE");
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(10f);
            badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            badge.setLetterSpacing(0.08f);
            badge.setPadding(dp(7), dp(3), dp(7), dp(3));
            badge.setBackground(round(Color.rgb(255, 77, 100), dp(6)));
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.START);
            badgeParams.setMargins(dp(10), dp(10), 0, 0);
            root.addView(badge, badgeParams);

            LinearLayout texts = new LinearLayout(activity);
            texts.setOrientation(VERTICAL);
            texts.setPadding(dp(12), 0, dp(12), dp(10));

            TextView title = new TextView(activity);
            title.setTextColor(Color.WHITE);
            title.setTextSize(14.5f);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);

            TextView meta = new TextView(activity);
            meta.setTextColor(Color.rgb(190, 190, 200));
            meta.setTextSize(11.5f);
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(meta);

            TextView time = new TextView(activity);
            time.setTextColor(Color.rgb(255, 120, 135));
            time.setTextSize(11f);
            time.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            time.setSingleLine(true);
            time.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            timeParams.topMargin = dp(2);
            texts.addView(time, timeParams);

            root.addView(texts, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM));

            return new Holder(root, art, title, meta, time);
        }

        @Override
        public void onBindViewHolder(final Holder holder, int position) {
            final SportEvent event = events.get(position);

            holder.title.setText(event.title);
            holder.meta.setText(event.league.isEmpty() ? event.sport
                    : event.league + "  \u00B7  " + event.sport);
            holder.root.setAlpha(event.key.equals(startingKey) ? 0.6f : 1f);

            long now = System.currentTimeMillis();
            if (event.startMs > 0L && event.startMs <= now) {
                holder.time.setText(SportTimeText.sinceStart(event.startMs, now)
                        + "  \u00B7  " + SportTimeText.clock(activity, event.startMs));
                holder.time.setVisibility(View.VISIBLE);
            } else {
                holder.time.setVisibility(View.GONE);
            }

            Glide.with(activity.getApplicationContext()).clear(holder.art);
            holder.art.setImageDrawable(null);
            String art = event.artwork();
            if (art != null && !art.isEmpty()) {
                Glide.with(activity.getApplicationContext())
                        .load(art)
                        .override(640, 360)
                        .centerCrop()
                        .into(holder.art);
            }

            holder.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    play(event);
                }
            });
        }

        @Override
        public void onViewRecycled(Holder holder) {
            Glide.with(activity.getApplicationContext()).clear(holder.art);
            holder.art.setImageDrawable(null);
        }
    }

    private void play(SportEvent event) {
        if (playHandle != null) return;

        if (LiveChannelSession.size() == 0) LiveChannelSession.set(events);

        startingKey = event.key;
        adapter.notifyDataSetChanged();

        playHandle = SportPlayback.start(activity, event, new Runnable() {
            @Override
            public void run() {
                playHandle = null;
                startingKey = "";
                adapter.notifyDataSetChanged();
            }
        });
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private GradientDrawable round(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private StateListDrawable focusStroke(int radius) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.TRANSPARENT);
        focused.setCornerRadius(radius);
        focused.setStroke(dp(3), Color.rgb(213, 234, 50));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, round(Color.TRANSPARENT, radius));
        return states;
    }

    private StateListDrawable focusRing(int radius, int idle) {
        GradientDrawable focused = round(Color.rgb(42, 42, 50), radius);
        focused.setStroke(dp(2), Color.rgb(213, 234, 50));

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, round(idle, radius));
        return states;
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static boolean isTv(Context context) {
        UiModeManager manager = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
        if (manager != null
                && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION) {
            return true;
        }

        Configuration configuration = context.getResources().getConfiguration();
        return configuration.smallestScreenWidthDp >= 600
                && configuration.orientation == Configuration.ORIENTATION_LANDSCAPE;
    }
}
