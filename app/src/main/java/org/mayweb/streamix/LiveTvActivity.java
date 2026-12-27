package org.mayweb.streamix;

import android.app.UiModeManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.json.JSONArray;
import org.mayweb.streamix.addon.ui.AddonManagerActivity;
import org.mayweb.streamix.live.LiveChannelSession;
import org.mayweb.streamix.live.LiveStreamPlayerActivity;
import org.mayweb.streamix.live.SportReminderDialog;
import org.mayweb.streamix.live.SportReminderManager;
import org.mayweb.streamix.live.SportRemindersDialog;
import org.mayweb.streamix.live.SportTimeText;
import org.mayweb.streamix.live.SportEvent;
import org.mayweb.streamix.live.SportRepository;
import org.mayweb.streamix.live.SportStreams;
import org.mayweb.streamix.live.SportTvPane;
import org.mayweb.streamix.live.SportTvPreviewPlayer;
import org.mayweb.streamix.preload.PlaybackPreloader;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;

/**
 * Streamix Sport.
 *
 * One page for every sports add-on the user has installed. Each add-on's
 * catalogs are read straight from its manifest, merged, and shown as:
 *   hero (best live event)  ->  Live now  ->  Starting soon  ->  Later
 *   ->  24/7 channels  ->  Replays
 *
 * Tapping an event does everything in one step: ask the add-ons for streams,
 * pick the best one, start playing. If that source fails the player moves on
 * to the next one by itself.
 *
 * The class keeps its historical name (LiveTvActivity) so the manifest entry
 * and MainActivity launch code do not change.
 */
public class LiveTvActivity extends AppCompatActivity {

    private static final long TICK_MS = 30000L;
    private static final long REFRESH_MS = 60000L;

    private static final String FILTER_ALL = "\u0001all";
    private static final String FILTER_LIVE = "\u0001live";

    private static final String SEC_LIVE = "live";
    private static final String SEC_SOON = "soon";
    private static final String SEC_LATER = "later";
    private static final String SEC_MORE = "more";
    private static final String SEC_CHANNELS = "channels";
    private static final String SEC_REPLAYS = "replays";

    private static final int T_HERO = 0;
    private static final int T_HEADER = 1;
    private static final int T_EVENT = 2;
    private static final int T_MORE = 3;
    private static final int T_NOTICE = 4;
    private static final int T_LOADING = 5;

    private static final int ACTION_NONE = 0;
    private static final int ACTION_MANAGE_ADDONS = 1;
    private static final int ACTION_RETRY = 2;
    private static final int ACTION_SHOW_ALL = 3;
    private static final int ACTION_CLEAR_SEARCH = 4;

    // ---- state ----
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SportRepository.Handle loadHandle;
    private SportRepository.Snapshot snapshot;
    private SportStreams.Handle startHandle;

    private String sportFilter = FILTER_ALL;
    private String query = "";
    private String sourceFilter = "";
    private String startingKey = "";
    private final HashSet<String> expanded = new HashSet<String>();

    private boolean destroyed = false;
    private boolean initialFocusDone = false;
    private long lastLoadAt = 0L;

    // ---- layout mode ----
    private boolean tv;
    private boolean wide;
    private int columns = 1;
    private int pageH;
    private int cellInset;

    // ---- TV split layout (real television only) ----
    private boolean tvSplit;
    private float ui = 1f;
    private int pageV;
    private boolean tvInitialFocusDone = false;
    private String tvShownKey = "";
    private SportEvent tvFocused;
    private RecyclerView tvList;
    private TvListAdapter tvAdapter;
    private SportTvPane tvPane;
    private SportTvPreviewPlayer tvPreview;

    // ---- colors ----
    private int cBg;
    private int cSurface;
    private int cSurface2;
    private int cSurface3;
    private int cText;
    private int cText2;
    private int cMuted;
    private int cAccent;
    private int cLive;
    private int cUpcoming;
    private static final int C_ON_ACCENT = Color.parseColor("#14110A");

    // ---- views ----
    private TextView subtitleView;
    private ImageView sourcesButton;
    private ProgressBar loadBar;
    private LinearLayout searchRow;
    private EditText searchInput;
    private RecyclerView chipsList;
    private RecyclerView feed;
    private View startingPill;
    private TextView startingText;
    private ChipAdapter chipAdapter;
    private FeedAdapter feedAdapter;
    private GridLayoutManager gridManager;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;

            if (snapshot != null) {
                snapshot = snapshot.refreshStates(System.currentTimeMillis());
                renderAll();
            }

            if (System.currentTimeMillis() - lastLoadAt > REFRESH_MS) {
                reload();
            }

            handler.postDelayed(this, TICK_MS);
        }
    };

    private final Runnable applySearch = new Runnable() {
        @Override
        public void run() {
            rebuildFeed();
        }
    };

    // =====================================================================
    // Lifecycle
    // =====================================================================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String playKey = getIntent() == null
                ? null : getIntent().getStringExtra(EXTRA_PLAY_EVENT_KEY);
        autoPlayKey = playKey == null ? "" : playKey;
        SportReminderManager.restoreAll(this);
        reminderKeys.addAll(SportReminderManager.keys(this));

        cBg = color(R.color.live_bg);
        cSurface = color(R.color.live_surface);
        cSurface2 = color(R.color.live_surface_2);
        cSurface3 = color(R.color.live_surface_3);
        cText = color(R.color.live_text_primary);
        cText2 = color(R.color.live_text_secondary);
        cMuted = color(R.color.live_text_muted);
        cAccent = color(R.color.live_accent);
        cLive = color(R.color.live_danger);
        cUpcoming = color(R.color.live_upcoming);

        getWindow().setStatusBarColor(cBg);
        getWindow().setNavigationBarColor(Color.BLACK);

        tv = isTvDevice();
        float density = getResources().getDisplayMetrics().density;
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels / density);
        wide = tv || getResources().getConfiguration().smallestScreenWidthDp >= 600;
        columns = wide ? Math.max(2, Math.min(4, widthDp / 320)) : 1;
        pageH = dp(tv ? 44 : (wide ? 28 : 16));
        cellInset = wide ? dp(6) : 0;

        tvSplit = isRealTelevision();
        if (tvSplit) setupTvMetrics();

        if (savedInstanceState != null) {
            sportFilter = safe(savedInstanceState.getString("sport", FILTER_ALL));
            if (sportFilter.isEmpty()) sportFilter = FILTER_ALL;
        }

        setContentView(tvSplit ? buildTvContent() : buildContent());
        renderAll();
        reload();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("sport", sportFilter);
    }

    @Override
    protected void onResume() {
        super.onResume();

        handler.removeCallbacks(tick);
        handler.postDelayed(tick, TICK_MS);

        if (tvPreview != null) tvPreview.onHostResume();

        // Coming back from the player or from add-on management.
        if (snapshot != null
                && System.currentTimeMillis() - lastLoadAt > REFRESH_MS) {
            reload();
        }
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        if (tvPreview != null) tvPreview.onHostPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);

        if (loadHandle != null) loadHandle.cancel();
        if (startHandle != null) startHandle.cancel();

        if (feed != null) feed.setAdapter(null);
        if (tvList != null) tvList.setAdapter(null);
        if (tvPreview != null) tvPreview.release();
        if (tvPane != null) tvPane.release();
        if (chipsList != null) chipsList.setAdapter(null);

        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (startHandle != null) {
            cancelStart();
            restartTvPreview();
            return;
        }

        if (searchRow.getVisibility() == View.VISIBLE) {
            closeSearch();
            return;
        }

        super.onBackPressed();
    }

    private boolean isUiAlive() {
        if (destroyed || isFinishing()) return false;
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1
                || !isDestroyed();
    }

    // =====================================================================
    // Loading
    // =====================================================================

    private void reload() {
        if (loadHandle != null) loadHandle.cancel();

        lastLoadAt = System.currentTimeMillis();
        loadBar.setVisibility(View.VISIBLE);

        loadHandle = SportRepository.load(
                this,
                new SportRepository.Listener() {
                    @Override
                    public void onSnapshot(SportRepository.Snapshot next) {
                        if (!isUiAlive()) return;

                        // First load is progressive. A silent refresh keeps the
                        // current list on screen until the new one is complete.
                        boolean progressive = snapshot == null;
                        if (progressive || !next.loading) {
                            snapshot = next;
                            renderAll();
                            maybeAutoPlay();
                        }

                        loadBar.setVisibility(next.loading ? View.VISIBLE : View.GONE);
                        if (!next.loading) lastLoadAt = System.currentTimeMillis();
                    }
                });
    }

    private void renderAll() {
        if (!isUiAlive()) return;

        // The selected sport may no longer exist after a refresh.
        if (snapshot != null
                && !FILTER_ALL.equals(sportFilter)
                && !FILTER_LIVE.equals(sportFilter)
                && !snapshot.loading
                && !sportExists(sportFilter)) {
            sportFilter = FILTER_ALL;
        }

        updateSubtitle();
        updateChips();
        rebuildFeed();
    }

    private boolean sportExists(String sport) {
        for (SportEvent event : snapshot.events) {
            if (event.sport.equals(sport)) return true;
        }
        return false;
    }

    private void updateSubtitle() {
        if (snapshot == null) {
            subtitleView.setText("Finding live sports\u2026");
            sourcesButton.setVisibility(View.GONE);
            return;
        }

        StringBuilder text = new StringBuilder();
        int live = snapshot.liveCount();

        if (!snapshot.hasAnySource()) {
            text.append("No sports add-on installed");
        } else {
            text.append(live > 0 ? live + " live now" : "Nothing live now");
            if (!snapshot.events.isEmpty()) {
                text.append("  \u00B7  ").append(snapshot.events.size()).append(" events");
            }

            ArrayList<String> names = new ArrayList<String>();
            for (SportRepository.SourceStatus status : snapshot.sources) {
                if (!names.contains(status.source.name)) names.add(status.source.name);
            }
            if (!names.isEmpty()) {
                text.append("  \u00B7  ").append(names.get(0));
                if (names.size() > 1) text.append(" +").append(names.size() - 1);
            }
        }

        subtitleView.setText(text.toString());
        sourcesButton.setVisibility(
                snapshot.sources.size() >= 2 ? View.VISIBLE : View.GONE);
    }

    // =====================================================================
    // Filtering and feed model
    // =====================================================================

    private static final class Row {
        final int type;
        SportEvent event;
        String title = "";
        String body = "";
        String section = "";
        int count;
        boolean expanded;
        int action = ACTION_NONE;
        String actionLabel = "";

        Row(int type) {
            this.type = type;
        }
    }

    private boolean matches(SportEvent event) {
        if (FILTER_LIVE.equals(sportFilter)) {
            if (!event.isLive()) return false;
        } else if (!FILTER_ALL.equals(sportFilter)) {
            if (!event.sport.equals(sportFilter)) return false;
        }

        if (!sourceFilter.isEmpty()) {
            boolean listed = false;
            for (SportEvent.Ref ref : event.refs) {
                if (ref.source.key.equals(sourceFilter)) {
                    listed = true;
                    break;
                }
            }
            if (!listed) return false;
        }

        if (!query.isEmpty()) {
            String haystack = (event.title + " " + event.league + " "
                    + event.sport).toLowerCase(Locale.getDefault());
            for (String word : query.toLowerCase(Locale.getDefault()).split("\\s+")) {
                if (!word.isEmpty() && !haystack.contains(word)) return false;
            }
        }

        return true;
    }

    private int limit(int base) {
        if (columns <= 1) return base;
        return ((base + columns - 1) / columns) * columns;
    }

    private void rebuildFeed() {
        if (tvSplit) {
            rebuildTvFeed();
            return;
        }

        if (feedAdapter == null) return;

        ArrayList<Row> rows = new ArrayList<Row>();
        long now = System.currentTimeMillis();

        if (snapshot == null) {
            rows.add(new Row(T_LOADING));
            feedAdapter.submit(rows);
            return;
        }

        if (!snapshot.hasAnySource()) {
            Row notice = new Row(T_NOTICE);
            notice.title = "Add a sports add-on";
            notice.body = "Install any Stremio sports add-on and its live and "
                    + "upcoming events show up here. Tap an event and it starts playing.";
            notice.action = ACTION_MANAGE_ADDONS;
            notice.actionLabel = "Manage add-ons";
            rows.add(notice);
            feedAdapter.submit(rows);
            return;
        }

        ArrayList<SportEvent> live = new ArrayList<SportEvent>();
        ArrayList<SportEvent> soon = new ArrayList<SportEvent>();
        ArrayList<SportEvent> later = new ArrayList<SportEvent>();
        ArrayList<SportEvent> more = new ArrayList<SportEvent>();
        ArrayList<SportEvent> channels = new ArrayList<SportEvent>();
        ArrayList<SportEvent> replays = new ArrayList<SportEvent>();

        for (SportEvent event : snapshot.events) {
            if (!matches(event)) continue;

            switch (event.state) {
                case LIVE:
                    live.add(event);
                    break;
                case UPCOMING:
                    if (SportRepository.startsSoon(event, now)) soon.add(event);
                    else later.add(event);
                    break;
                case CHANNEL:
                    channels.add(event);
                    break;
                case REPLAY:
                    replays.add(event);
                    break;
                default:
                    more.add(event);
                    break;
            }
        }

        Collections.sort(live, SportRepository.BY_POPULARITY);
        Collections.sort(soon, SportRepository.BY_START);
        Collections.sort(later, SportRepository.BY_START);
        Collections.sort(more, SportRepository.BY_POPULARITY);

        int shown = live.size() + soon.size() + later.size() + more.size()
                + channels.size() + replays.size();

        if (shown == 0) {
            rows.addAll(emptyRows());
            addFooterNotices(rows);
            feedAdapter.submit(rows);
            return;
        }

        // ---- hero + live ----
        SportEvent hero = null;
        if (query.isEmpty() && !live.isEmpty()) {
            hero = live.get(0);
            Row heroRow = new Row(T_HERO);
            heroRow.event = hero;
            rows.add(heroRow);
        } else if (live.isEmpty() && !FILTER_LIVE.equals(sportFilter)) {
            Row info = new Row(T_NOTICE);
            info.title = "Nothing is live right now";
            SportEvent next = soon.isEmpty() ? null : soon.get(0);
            info.body = next != null
                    ? "Next up: " + next.title + "  \u00B7  " + timeLabel(next, now)
                    : "Upcoming events will appear here as add-ons publish them.";
            rows.add(info);
        }

        ArrayList<SportEvent> liveList = new ArrayList<SportEvent>(live);
        if (hero != null) liveList.remove(0);

        addSection(rows, SEC_LIVE,
                hero != null ? "Also live now" : "Live now",
                liveList, limit(wide ? 9 : 8));
        addSection(rows, SEC_SOON, "Starting soon", soon, limit(6));
        addSection(rows, SEC_LATER, "Later", later, limit(4));
        addSection(rows, SEC_MORE, "Events", more, limit(6));
        addSection(rows, SEC_CHANNELS, "24/7 channels", channels, limit(6));
        addSection(rows, SEC_REPLAYS, "Replays", replays, limit(6));

        addFooterNotices(rows);
        feedAdapter.submit(rows);

        if (tv && !initialFocusDone && !rows.isEmpty()) {
            initialFocusDone = true;
            feed.post(new Runnable() {
                @Override
                public void run() {
                    RecyclerView.ViewHolder first =
                            feed.findViewHolderForAdapterPosition(0);
                    if (first != null) first.itemView.requestFocus();
                }
            });
        }
    }

    private void addSection(
            ArrayList<Row> rows,
            String key,
            String title,
            ArrayList<SportEvent> events,
            int collapsedLimit) {

        if (events.isEmpty()) return;

        boolean open = expanded.contains(key);
        int visible = open ? events.size() : Math.min(events.size(), collapsedLimit);

        Row header = new Row(T_HEADER);
        header.title = title;
        header.section = key;
        header.count = events.size();
        rows.add(header);

        for (int i = 0; i < visible; i++) {
            Row row = new Row(T_EVENT);
            row.event = events.get(i);
            row.section = key;
            rows.add(row);
        }

        if (events.size() > collapsedLimit) {
            Row toggle = new Row(T_MORE);
            toggle.section = key;
            toggle.count = events.size();
            toggle.expanded = open;
            rows.add(toggle);
        }
    }

    private ArrayList<Row> emptyRows() {
        ArrayList<Row> rows = new ArrayList<Row>();

        if (snapshot.loading) {
            rows.add(new Row(T_LOADING));
            return rows;
        }

        Row notice = new Row(T_NOTICE);

        if (!query.isEmpty()) {
            notice.title = "No results for \u201C" + query + "\u201D";
            notice.body = "Try a team, league or sport name.";
            notice.action = ACTION_CLEAR_SEARCH;
            notice.actionLabel = "Clear search";
        } else if (snapshot.events.isEmpty()) {
            if (snapshot.allFailed()) {
                notice.title = "Couldn\u2019t reach your sports add-ons";
                notice.body = "Check your connection and try again.";
                notice.action = ACTION_RETRY;
                notice.actionLabel = "Try again";
            } else {
                notice.title = "No events right now";
                notice.body = "Your add-ons haven\u2019t published any matches yet. "
                        + "Check back closer to kick-off.";
                notice.action = ACTION_RETRY;
                notice.actionLabel = "Refresh";
            }
        } else {
            notice.title = FILTER_LIVE.equals(sportFilter)
                    ? "Nothing is live right now"
                    : "No events for this filter";
            notice.body = "Switch to All to see upcoming events.";
            notice.action = ACTION_SHOW_ALL;
            notice.actionLabel = "Show all";
        }

        rows.add(notice);
        return rows;
    }

    private void addFooterNotices(ArrayList<Row> rows) {
        if (snapshot == null || snapshot.loading) return;

        ArrayList<String> failed = new ArrayList<String>();
        for (SportRepository.SourceStatus status : snapshot.sources) {
            if (status.done && !status.error.isEmpty() && status.events == 0
                    && !failed.contains(status.source.name)) {
                failed.add(status.source.name);
            }
        }

        if (!failed.isEmpty() && !snapshot.allFailed()) {
            Row notice = new Row(T_NOTICE);
            notice.title = "Some add-ons didn\u2019t respond";
            notice.body = TextUtils.join(", ", failed);
            notice.action = ACTION_RETRY;
            notice.actionLabel = "Try again";
            rows.add(notice);
        }

        if (snapshot.usingBuiltIn) {
            Row notice = new Row(T_NOTICE);
            notice.title = "Showing the built-in source";
            notice.body = "Install a sports add-on to use your own sources.";
            notice.action = ACTION_MANAGE_ADDONS;
            notice.actionLabel = "Manage add-ons";
            rows.add(notice);
        }
    }

    // =====================================================================
    // One-tap playback
    // =====================================================================

    // Set by the reminder alert: play this match as soon as the schedule has loaded.
    public static final String EXTRA_PLAY_EVENT_KEY = "play_event_key";
    private String autoPlayKey = "";

    // Matches that have a reminder, for the bell on cards and the header button.
    private final HashSet<String> reminderKeys = new HashSet<String>();
    private ImageView remindersButton;

    private void refreshReminders() {
        reminderKeys.clear();
        reminderKeys.addAll(SportReminderManager.keys(this));

        if (remindersButton != null) {
            remindersButton.setColorFilter(reminderKeys.isEmpty() ? cText : cAccent);
        }
        if (snapshot != null) renderAll();
    }

    private void showReminders() {
        SportRemindersDialog.show(this, new Runnable() {
            @Override
            public void run() {
                refreshReminders();
            }
        }, new SportRemindersDialog.Opener() {
            @Override
            public void open(String eventKey) {
                openEventByKey(eventKey);
            }
        });
    }

    private void openEventByKey(String key) {
        if (snapshot != null) {
            for (SportEvent candidate : snapshot.events) {
                if (candidate.key.equals(key)) {
                    startEvent(candidate);
                    return;
                }
            }
        }
        Toast.makeText(this, "That match isn\u2019t in the schedule right now.",
                Toast.LENGTH_SHORT).show();
    }

    private void maybeAutoPlay() {
        if (autoPlayKey.isEmpty() || snapshot == null) return;

        for (SportEvent candidate : snapshot.events) {
            if (autoPlayKey.equals(candidate.key)) {
                autoPlayKey = "";
                startEventNow(candidate);
                return;
            }
        }

        if (!snapshot.loading) {
            autoPlayKey = "";
            Toast.makeText(this, "Couldn\u2019t find that match yet.", Toast.LENGTH_SHORT).show();
        }
    }

    private void startEvent(final SportEvent event) {
        // A match that is hours away has no stream: offer a reminder instead.
        if (SportReminderDialog.shouldOffer(event)) {
            SportReminderDialog.show(this, event, new Runnable() {
                @Override
                public void run() {
                    startEventNow(event);
                }
            }, new Runnable() {
                @Override
                public void run() {
                    refreshReminders();
                }
            });
            return;
        }
        startEventNow(event);
    }

    private void startEventNow(final SportEvent event) {
        if (event == null || !isUiAlive()) return;
        if (startHandle != null && event.key.equals(startingKey)) return;

        cancelStart();
        stopTvPreview();

        startingKey = event.key;
        startingText.setText("Starting " + event.title + "\u2026");
        showStartingPill(true);

        startHandle = SportStreams.resolve(
                this,
                event,
                new SportStreams.Callback() {
                    @Override
                    public void onResult(SportStreams.Result result) {
                        if (!isUiAlive()) return;

                        startHandle = null;
                        startingKey = "";
                        showStartingPill(false);

                        if (result.hasStreams()) {
                            launchPlayer(event, result);
                        } else {
                            handleNoStream(event, result);
                        }
                    }
                });
    }

    private void cancelStart() {
        if (startHandle != null) {
            startHandle.cancel();
            startHandle = null;
        }
        startingKey = "";
        showStartingPill(false);
    }

    private void launchPlayer(SportEvent event, SportStreams.Result result) {
        JSONArray candidates = new JSONArray();
        for (SportStreams.Candidate candidate : result.candidates) {
            candidates.put(candidate.toJson());
        }

        boolean liveLike = event.state == SportEvent.State.LIVE
                || event.state == SportEvent.State.CHANNEL;

        if (snapshot != null) LiveChannelSession.set(snapshot.events);

        Intent intent = new Intent(this, LiveStreamPlayerActivity.class);
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_EVENT_KEY, event.key);
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_CANDIDATES_JSON, candidates.toString());
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_TITLE, event.title);
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_SUBTITLE, metaLine(event));
        intent.putExtra(LiveStreamPlayerActivity.EXTRA_IS_LIVE, liveLike);
        startActivity(intent);
    }

    private void handleNoStream(SportEvent event, SportStreams.Result result) {
        restartTvPreview();

        // Recorded content that only exists as a torrent still goes through
        // the app's existing replay pipeline (TorrServer / debrid).
        if (result.torrentOnly && !event.refs.isEmpty()) {
            String type = event.refs.get(0).type;
            if ("movie".equalsIgnoreCase(type) || "series".equalsIgnoreCase(type)) {
                prepareTorrentReplay(event, type);
                return;
            }
        }

        String message;

        if (result.unreachable) {
            message = result.message.isEmpty()
                    ? "Couldn\u2019t reach your sports add-ons."
                    : result.message;
        } else if (result.torrentOnly) {
            message = "This source only offers torrent links, which can\u2019t play as a live stream.";
        } else if (result.externalOnly) {
            message = "This source opens in another app and isn\u2019t supported here.";
        } else if (event.state == SportEvent.State.UPCOMING) {
            message = "Not started yet \u2014 "
                    + timeLabel(event, System.currentTimeMillis()) + ".";
        } else {
            message = "No working stream yet. Try again in a moment.";
        }

        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private int replayGeneration = 0;

    private void prepareTorrentReplay(final SportEvent event, final String type) {
        final int generation = ++replayGeneration;
        final SportEvent.Ref ref = event.refs.get(0);

        Toast.makeText(this, "Preparing replay\u2026", Toast.LENGTH_SHORT).show();

        final String[] preloadKey = new String[1];

        preloadKey[0] = PlaybackPreloader.prepare(
                this,
                type,
                ref.id,
                event.title,
                -1,
                0,
                new PlaybackPreloader.Callback() {
                    @Override
                    public void onState(PlaybackPreloader.State state) {
                        if (!isUiAlive() || generation != replayGeneration) return;
                        if (state == null) return;

                        if (state.isReady()) {
                            Intent intent = new Intent(LiveTvActivity.this, PlayerActivity.class);
                            intent.putExtra("media_type", type);
                            intent.putExtra("title", event.title);
                            intent.putExtra("poster_url", event.poster);
                            intent.putExtra("backdrop_url", event.background);
                            intent.putExtra("streamix_local_streaming", true);
                            intent.putExtra("streamix_preload_key", preloadKey[0]);
                            startActivity(intent);
                            return;
                        }

                        String status = state.getStatus();
                        if (PlaybackPreloader.State.STATUS_NO_ADDONS.equals(status)
                                || PlaybackPreloader.State.STATUS_NO_SOURCES.equals(status)
                                || PlaybackPreloader.State.STATUS_CONNECTION_ERROR.equals(status)
                                || PlaybackPreloader.State.STATUS_ERROR.equals(status)) {

                            String message = safe(state.getMessage());
                            if (message.isEmpty()) {
                                message = "This replay doesn\u2019t have a usable source right now.";
                            }
                            Toast.makeText(LiveTvActivity.this, message, Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private void showStartingPill(boolean show) {
        if (startingPill == null) return;

        startingPill.animate().cancel();

        if (show) {
            startingPill.setVisibility(View.VISIBLE);
            startingPill.setAlpha(0f);
            startingPill.setTranslationY(dp(12));
            startingPill.animate().alpha(1f).translationY(0f).setDuration(180L).start();
        } else {
            startingPill.setVisibility(View.GONE);
        }
    }

    // =====================================================================
    // Header, chips, search
    // =====================================================================

    private View buildContent() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(cBg);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        column.addView(buildHeader());

        loadBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loadBar.setIndeterminate(true);
        loadBar.setIndeterminateTintList(ColorStateList.valueOf(cAccent));
        loadBar.setVisibility(View.GONE);
        column.addView(loadBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        column.addView(buildSearchRow());

        chipsList = new RecyclerView(this);
        chipsList.setLayoutManager(
                new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        chipsList.setClipToPadding(false);
        chipsList.setPadding(pageH - dp(4), dp(4), pageH - dp(4), dp(8));
        chipAdapter = new ChipAdapter();
        chipsList.setAdapter(chipAdapter);
        column.addView(chipsList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        feed = new RecyclerView(this);
        gridManager = new GridLayoutManager(this, columns);
        gridManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                Row row = feedAdapter == null ? null : feedAdapter.rowAt(position);
                return row != null && row.type == T_EVENT ? 1 : columns;
            }
        });
        feed.setLayoutManager(gridManager);
        feed.setClipToPadding(false);
        feed.setPadding(pageH - cellInset, dp(2), pageH - cellInset, dp(28));
        feed.setItemViewCacheSize(8);
        feedAdapter = new FeedAdapter();
        feed.setAdapter(feedAdapter);
        column.addView(feed, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(buildStartingPill());
        return root;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(pageH - dp(8), dp(8), pageH - dp(8), dp(6));

        header.addView(iconButton(
                R.drawable.ic_live_back, "Back", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onBackPressed();
                    }
                }));

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView trophy = new ImageView(this);
        trophy.setImageResource(R.drawable.ic_live_generic_sport);
        trophy.setColorFilter(cAccent);
        titleRow.addView(trophy, new LinearLayout.LayoutParams(dp(22), dp(22)));

        TextView title = new TextView(this);
        title.setText("Sport");
        title.setTextColor(cText);
        title.setTextSize(tv ? 28f : 24f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.leftMargin = dp(8);
        titleRow.addView(title, titleParams);
        titleBlock.addView(titleRow);

        subtitleView = new TextView(this);
        subtitleView.setTextColor(cText2);
        subtitleView.setTextSize(12f);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        titleBlock.addView(subtitleView);

        LinearLayout.LayoutParams blockParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blockParams.leftMargin = dp(4);
        header.addView(titleBlock, blockParams);

        remindersButton = iconButton(
                R.drawable.ic_live_bell, "My reminders", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showReminders();
                    }
                });
        remindersButton.setColorFilter(reminderKeys.isEmpty() ? cText : cAccent);
        header.addView(remindersButton);

        header.addView(iconButton(
                R.drawable.ic_live_search, "Search", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toggleSearch();
                    }
                }));

        sourcesButton = iconButton(
                R.drawable.ic_live_filter, "Filter by add-on", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showSourcePicker();
                    }
                });
        sourcesButton.setVisibility(View.GONE);
        header.addView(sourcesButton);

        header.addView(iconButton(
                R.drawable.ic_sport_refresh, "Refresh", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        reload();
                    }
                }));

        return header;
    }

    private ImageView iconButton(int icon, String description, View.OnClickListener click) {
        ImageView button = new ImageView(this);
        button.setImageResource(icon);
        button.setColorFilter(cText);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(dp(11), dp(11), dp(11), dp(11));
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setClickable(true);
        button.setBackground(focusSurface(dp(24), Color.TRANSPARENT));
        button.setOnClickListener(click);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(46), dp(46)));
        addTvFocusScale(button, 1.12f);
        return button;
    }

    private View buildSearchRow() {
        searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setVisibility(View.GONE);
        searchRow.setBackground(round(cSurface3, tvSplit ? tdp(6) : dp(14)));
        searchRow.setPadding(dp(14), 0, dp(6), 0);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_live_search);
        icon.setColorFilter(cText2);
        searchRow.addView(icon, new LinearLayout.LayoutParams(dp(18), dp(18)));

        searchInput = new EditText(this);
        searchInput.setHint("Search teams, leagues, sports");
        searchInput.setHintTextColor(cMuted);
        searchInput.setTextColor(cText);
        searchInput.setTextSize(15f);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setPadding(dp(10), dp(12), dp(10), dp(12));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString().trim();
                handler.removeCallbacks(applySearch);
                handler.postDelayed(applySearch, 180L);
            }
        });
        searchRow.addView(searchInput, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView clear = actionButton(
                R.drawable.ic_sport_close, "Close search", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        closeSearch();
                    }
                });
        if (!tvSplit) clear.setColorFilter(cText2);
        searchRow.addView(clear);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(pageH, dp(6), pageH, dp(4));
        searchRow.setLayoutParams(params);
        return searchRow;
    }

    private void toggleSearch() {
        if (searchRow.getVisibility() == View.VISIBLE) {
            closeSearch();
            return;
        }

        searchRow.setVisibility(View.VISIBLE);
        searchInput.requestFocus();

        InputMethodManager imm =
                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
    }

    private void closeSearch() {
        searchInput.setText("");
        query = "";
        searchRow.setVisibility(View.GONE);

        InputMethodManager imm =
                (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);

        rebuildFeed();
    }

    private void showSourcePicker() {
        if (snapshot == null || snapshot.sources.size() < 2) return;

        final ArrayList<String> keys = new ArrayList<String>();
        ArrayList<String> labels = new ArrayList<String>();
        keys.add("");
        labels.add("All add-ons");

        for (SportRepository.SourceStatus status : snapshot.sources) {
            keys.add(status.source.key);
            labels.add(status.source.name);
        }

        int checked = Math.max(0, keys.indexOf(sourceFilter));

        new AlertDialog.Builder(this)
                .setTitle("Show events from")
                .setSingleChoiceItems(
                        labels.toArray(new CharSequence[0]),
                        checked,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(
                                    android.content.DialogInterface dialog,
                                    int which) {
                                sourceFilter = keys.get(which);
                                dialog.dismiss();
                                rebuildFeed();
                            }
                        })
                .setNegativeButton("Close", null)
                .show();
    }

    // ---- chips ----

    private static final class Chip {
        String key = "";
        String label = "";
        int icon;
        boolean live;
    }

    private final ArrayList<Chip> chips = new ArrayList<Chip>();

    private void updateChips() {
        chips.clear();

        Chip all = new Chip();
        all.key = FILTER_ALL;
        all.label = "All";
        all.icon = R.drawable.ic_live_all;
        chips.add(all);

        if (snapshot != null) {
            int liveCount = snapshot.liveCount();
            if (liveCount > 0 || FILTER_LIVE.equals(sportFilter)) {
                Chip live = new Chip();
                live.key = FILTER_LIVE;
                live.label = "Live " + liveCount;
                live.live = true;
                chips.add(live);
            }

            final LinkedHashMap<String, int[]> counts = new LinkedHashMap<String, int[]>();
            for (SportEvent event : snapshot.events) {
                int[] pair = counts.get(event.sport);
                if (pair == null) {
                    pair = new int[2];
                    counts.put(event.sport, pair);
                }
                pair[0]++;
                if (event.isLive()) pair[1]++;
            }

            ArrayList<String> sports = new ArrayList<String>(counts.keySet());
            Collections.sort(sports, new java.util.Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    boolean oa = "Other".equals(a);
                    boolean ob = "Other".equals(b);
                    if (oa != ob) return oa ? 1 : -1;

                    int[] ca = counts.get(a);
                    int[] cb = counts.get(b);
                    if (ca[1] != cb[1]) return cb[1] - ca[1];
                    if (ca[0] != cb[0]) return cb[0] - ca[0];
                    return a.compareToIgnoreCase(b);
                }
            });

            for (String sport : sports) {
                Chip chip = new Chip();
                chip.key = sport;
                chip.label = sport;
                chip.icon = sportIcon(sport);
                chips.add(chip);
            }
        }

        chipAdapter.notifyDataSetChanged();
    }

    private final class ChipHolder extends RecyclerView.ViewHolder {
        final LinearLayout root;
        final ImageView icon;
        final View dot;
        final TextView label;

        ChipHolder(LinearLayout root, ImageView icon, View dot, TextView label) {
            super(root);
            this.root = root;
            this.icon = icon;
            this.dot = dot;
            this.label = label;
        }
    }

    private final class ChipAdapter extends RecyclerView.Adapter<ChipHolder> {

        ChipAdapter() {
            // Stable ids keep D-pad focus on the chip that was just selected
            // when the list is refreshed.
            setHasStableIds(true);
        }

        @Override
        public long getItemId(int position) {
            return chips.get(position).key.hashCode();
        }

        @Override
        public ChipHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            if (tvSplit) return createTvChip();

            LinearLayout root = new LinearLayout(LiveTvActivity.this);
            root.setOrientation(LinearLayout.HORIZONTAL);
            root.setGravity(Gravity.CENTER_VERTICAL);
            root.setPadding(dp(14), 0, dp(16), 0);
            root.setFocusable(true);
            root.setClickable(true);

            ImageView icon = new ImageView(LiveTvActivity.this);
            root.addView(icon, new LinearLayout.LayoutParams(dp(16), dp(16)));

            View dot = new View(LiveTvActivity.this);
            dot.setBackground(round(Color.WHITE, dp(5)));
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(8), dp(8));
            dotParams.rightMargin = dp(2);
            root.addView(dot, dotParams);

            TextView label = new TextView(LiveTvActivity.this);
            label.setTextSize(13f);
            label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            label.setSingleLine(true);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            labelParams.leftMargin = dp(8);
            root.addView(label, labelParams);

            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
            params.setMargins(dp(4), 0, dp(4), 0);
            root.setLayoutParams(params);
            addTvFocusScale(root, 1.08f);

            return new ChipHolder(root, icon, dot, label);
        }

        @Override
        public void onBindViewHolder(ChipHolder holder, int position) {
            final Chip chip = chips.get(position);

            if (tvSplit) {
                bindTvChip(holder, chip);
                return;
            }

            boolean selected = chip.key.equals(sportFilter);

            int fill = selected ? (chip.live ? cLive : cAccent) : cSurface3;
            int ink = selected ? (chip.live ? Color.WHITE : C_ON_ACCENT) : cText;

            holder.root.setBackground(chipBackground(fill, dp(19)));

            holder.label.setText(chip.label);
            holder.label.setTextColor(ink);

            if (chip.live) {
                holder.icon.setVisibility(View.GONE);
                holder.dot.setVisibility(View.VISIBLE);
                holder.dot.setBackground(round(selected ? Color.WHITE : cLive, dp(5)));
                ((LinearLayout.LayoutParams) holder.label.getLayoutParams()).leftMargin = dp(6);
            } else {
                holder.dot.setVisibility(View.GONE);
                holder.icon.setVisibility(View.VISIBLE);
                holder.icon.setImageResource(chip.icon);
                holder.icon.setColorFilter(selected ? C_ON_ACCENT : cText2);
                ((LinearLayout.LayoutParams) holder.label.getLayoutParams()).leftMargin = dp(8);
            }

            holder.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sportFilter = chip.key;
                    expanded.clear();
                    updateChips();
                    rebuildFeed();
                    scrollFeedToTop();
                }
            });
        }

        @Override
        public int getItemCount() {
            return chips.size();
        }
    }

    // =====================================================================
    // Feed adapter
    // =====================================================================

    private static final class AspectLayout extends FrameLayout {
        private final float ratio;

        AspectLayout(Context context, float ratio) {
            super(context);
            this.ratio = ratio;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int height = Math.round(width / ratio);
            super.onMeasure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }
    }

    private static final class SimpleHolder extends RecyclerView.ViewHolder {
        SimpleHolder(View view) {
            super(view);
        }
    }

    private static final class EventHolder extends RecyclerView.ViewHolder {
        final FrameLayout root;
        final ImageView art;
        final ImageView fallback;
        final TextView badge;
        final TextView title;
        final TextView meta;
        final TextView status;
        final ImageView action;

        EventHolder(
                FrameLayout root,
                ImageView art,
                ImageView fallback,
                TextView badge,
                TextView title,
                TextView meta,
                TextView status,
                ImageView action) {

            super(root);
            this.root = root;
            this.art = art;
            this.fallback = fallback;
            this.badge = badge;
            this.title = title;
            this.meta = meta;
            this.status = status;
            this.action = action;
        }
    }

    private final class HeroHolder extends RecyclerView.ViewHolder {
        final FrameLayout root;
        final ImageView art;
        final ImageView fallback;
        final TextView kicker;
        final TextView title;
        final TextView meta;

        HeroHolder(
                FrameLayout root,
                ImageView art,
                ImageView fallback,
                TextView kicker,
                TextView title,
                TextView meta) {

            super(root);
            this.root = root;
            this.art = art;
            this.fallback = fallback;
            this.kicker = kicker;
            this.title = title;
            this.meta = meta;
        }
    }

    private final class FeedAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private final ArrayList<Row> rows = new ArrayList<Row>();

        FeedAdapter() {
            setHasStableIds(true);
        }

        Row rowAt(int position) {
            return position >= 0 && position < rows.size() ? rows.get(position) : null;
        }

        void submit(ArrayList<Row> next) {
            rows.clear();
            rows.addAll(next);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public long getItemId(int position) {
            Row row = rows.get(position);
            if (row.event != null) {
                return ((long) row.event.key.hashCode() << 8) | (row.type & 0xFF);
            }
            return ((long) (row.section + row.title + row.type).hashCode() << 8)
                    | (row.type & 0xFF);
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            switch (viewType) {
                case T_HERO:
                    return buildHero();
                case T_HEADER:
                    return new SimpleHolder(buildHeaderView());
                case T_EVENT:
                    return wide ? buildCard() : buildRow();
                case T_MORE:
                    return new SimpleHolder(buildMoreView());
                case T_NOTICE:
                    return new SimpleHolder(buildNoticeView());
                default:
                    return new SimpleHolder(buildLoadingView());
            }
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            Row row = rows.get(position);

            if (holder instanceof HeroHolder) {
                bindHero((HeroHolder) holder, row.event);
            } else if (holder instanceof EventHolder) {
                bindEvent((EventHolder) holder, row.event);
            } else if (row.type == T_HEADER) {
                bindHeader((LinearLayout) holder.itemView, row);
            } else if (row.type == T_MORE) {
                bindMore((TextView) holder.itemView, row);
            } else if (row.type == T_NOTICE) {
                bindNotice((LinearLayout) holder.itemView, row);
            }
        }

        @Override
        public void onViewRecycled(RecyclerView.ViewHolder holder) {
            ImageView art = null;
            if (holder instanceof EventHolder) art = ((EventHolder) holder).art;
            if (holder instanceof HeroHolder) art = ((HeroHolder) holder).art;

            if (art != null) {
                Glide.with(getApplicationContext()).clear(art);
                art.setImageDrawable(null);
            }
        }
    }

    // ---- section header / more / notice / loading ----

    private View buildHeaderView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dot.setBackground(round(cLive, dp(5)));
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(9), dp(9));
        dotParams.rightMargin = dp(8);
        root.addView(dot, dotParams);

        TextView title = new TextView(this);
        title.setTextColor(cText);
        title.setTextSize(tv ? 20f : 18f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title);

        TextView count = new TextView(this);
        count.setTextColor(cText2);
        count.setTextSize(13f);
        count.setPadding(dp(8), 0, 0, 0);
        root.addView(count);

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(cellInset, dp(22), cellInset, dp(10));
        root.setLayoutParams(params);
        return root;
    }

    private void bindHeader(LinearLayout root, Row row) {
        View dot = root.getChildAt(0);
        TextView title = (TextView) root.getChildAt(1);
        TextView count = (TextView) root.getChildAt(2);

        dot.setVisibility(SEC_LIVE.equals(row.section) ? View.VISIBLE : View.GONE);
        title.setText(row.title);
        count.setText(String.valueOf(row.count));
    }

    private View buildMoreView() {
        TextView button = new TextView(this);
        button.setTextColor(cText);
        button.setTextSize(13f);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(18), dp(10), dp(18), dp(10));
        button.setFocusable(true);
        button.setClickable(true);
        button.setBackground(focusSurface(dp(20), cSurface2));
        addTvFocusScale(button, 1.06f);

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(cellInset, dp(8), cellInset, 0);
        button.setLayoutParams(params);
        return button;
    }

    private void bindMore(TextView button, final Row row) {
        button.setText(row.expanded ? "Show less" : "Show all " + row.count);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (expanded.contains(row.section)) expanded.remove(row.section);
                else expanded.add(row.section);
                rebuildFeed();
            }
        });
    }

    private View buildNoticeView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(16), dp(18), dp(16));
        root.setBackground(round(cSurface2, dp(18)));

        TextView title = new TextView(this);
        title.setTextColor(cText);
        title.setTextSize(16f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title);

        TextView body = new TextView(this);
        body.setTextColor(cText2);
        body.setTextSize(13f);
        body.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyParams.topMargin = dp(4);
        root.addView(body, bodyParams);

        TextView action = new TextView(this);
        action.setTextColor(C_ON_ACCENT);
        action.setTextSize(13f);
        action.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        action.setGravity(Gravity.CENTER);
        action.setPadding(dp(18), dp(9), dp(18), dp(9));
        action.setFocusable(true);
        action.setClickable(true);
        action.setBackground(round(cAccent, dp(20)));
        addTvFocusScale(action, 1.06f);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        actionParams.topMargin = dp(12);
        root.addView(action, actionParams);

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(cellInset, dp(14), cellInset, dp(4));
        root.setLayoutParams(params);
        return root;
    }

    private void bindNotice(LinearLayout root, final Row row) {
        ((TextView) root.getChildAt(0)).setText(row.title);

        TextView body = (TextView) root.getChildAt(1);
        body.setText(row.body);
        body.setVisibility(row.body.isEmpty() ? View.GONE : View.VISIBLE);

        TextView action = (TextView) root.getChildAt(2);
        if (row.action == ACTION_NONE) {
            action.setVisibility(View.GONE);
            return;
        }

        action.setVisibility(View.VISIBLE);
        action.setText(row.actionLabel);
        action.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runNoticeAction(row.action);
            }
        });
    }

    private void runNoticeAction(int action) {
        switch (action) {
            case ACTION_MANAGE_ADDONS:
                startActivity(new Intent(this, AddonManagerActivity.class));
                break;
            case ACTION_RETRY:
                reload();
                break;
            case ACTION_SHOW_ALL:
                sportFilter = FILTER_ALL;
                sourceFilter = "";
                updateChips();
                rebuildFeed();
                break;
            case ACTION_CLEAR_SEARCH:
                closeSearch();
                break;
            default:
                break;
        }
    }

    private View buildLoadingView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(0, dp(72), 0, dp(72));

        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(cAccent));
        root.addView(spinner, new LinearLayout.LayoutParams(dp(36), dp(36)));

        TextView label = new TextView(this);
        label.setText("Finding live sports\u2026");
        label.setTextColor(cText2);
        label.setTextSize(14f);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(14);
        root.addView(label, labelParams);

        root.setLayoutParams(new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    // ---- hero ----

    private HeroHolder buildHero() {
        float ratio = wide ? 4.0f : 16f / 9f;
        AspectLayout root = new AspectLayout(this, ratio);
        clipRounded(root, dp(22));
        root.setBackground(round(cSurface2, dp(22)));
        root.setForeground(focusStroke(dp(22)));
        root.setFocusable(true);
        root.setClickable(true);

        GradientDrawable base = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{cSurface3, cSurface});
        View baseView = new View(this);
        baseView.setBackground(base);
        root.addView(baseView, match());

        ImageView fallback = new ImageView(this);
        fallback.setColorFilter(cText);
        fallback.setAlpha(0.10f);
        FrameLayout.LayoutParams fallbackParams = new FrameLayout.LayoutParams(
                dp(wide ? 120 : 96), dp(wide ? 120 : 96), Gravity.CENTER_VERTICAL | Gravity.END);
        fallbackParams.rightMargin = dp(28);
        root.addView(fallback, fallbackParams);

        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(art, match());

        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.parseColor("#F2080A0D"), Color.parseColor("#990B0D11"),
                        Color.TRANSPARENT}));
        root.addView(scrim, match());

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.BOTTOM);
        content.setPadding(dp(18), dp(14), dp(18), dp(16));

        TextView kicker = new TextView(this);
        kicker.setTextColor(cText);
        kicker.setTextSize(12f);
        kicker.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        kicker.setSingleLine(true);
        kicker.setEllipsize(TextUtils.TruncateAt.END);
        kicker.setCompoundDrawablePadding(dp(8));
        content.addView(kicker);

        TextView title = new TextView(this);
        title.setTextColor(cText);
        title.setTextSize(wide ? 28f : 21f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = dp(6);
        content.addView(title, titleParams);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);

        TextView meta = new TextView(this);
        meta.setTextColor(cText2);
        meta.setTextSize(13f);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        bottom.addView(meta, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView watch = new TextView(this);
        watch.setText("  Watch now");
        watch.setTextColor(C_ON_ACCENT);
        watch.setTextSize(13f);
        watch.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        watch.setGravity(Gravity.CENTER);
        watch.setPadding(dp(14), dp(8), dp(16), dp(8));
        watch.setBackground(round(cAccent, dp(20)));
        watch.setCompoundDrawablesWithIntrinsicBounds(
                tinted(R.drawable.ic_live_play, C_ON_ACCENT, dp(16)), null, null, null);
        bottom.addView(watch);

        LinearLayout.LayoutParams bottomParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bottomParams.topMargin = dp(10);
        content.addView(bottom, bottomParams);

        root.addView(content, match());

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(cellInset, dp(6), cellInset, dp(4));
        root.setLayoutParams(params);
        addTvFocusScale(root, 1.02f);

        return new HeroHolder(root, art, fallback, kicker, title, meta);
    }

    private void bindHero(HeroHolder holder, final SportEvent event) {
        holder.title.setText(event.title);
        holder.meta.setText(timeLabel(event, System.currentTimeMillis())
                + sourceSuffix(event));

        holder.kicker.setText("LIVE NOW  \u00B7  " + metaLine(event));
        holder.kicker.setCompoundDrawablesWithIntrinsicBounds(
                dotDrawable(cLive, dp(9)), null, null, null);

        holder.fallback.setImageResource(sportIcon(event.sport));
        loadArt(holder.art, event.artwork(), 1280, 720);

        holder.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startEvent(event);
            }
        });
    }

    // ---- event row (phone) and card (tablet / TV) ----

    private EventHolder buildRow() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(round(cSurface2, dp(16)));
        root.setForeground(focusStroke(dp(16)));
        root.setFocusable(true);
        root.setClickable(true);
        clipRounded(root, dp(16));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(8), dp(8), dp(10), dp(8));

        AspectLayout thumb = new AspectLayout(this, 16f / 9f);
        clipRounded(thumb, dp(11));
        thumb.setBackground(round(cSurface3, dp(11)));

        ImageView fallback = new ImageView(this);
        fallback.setColorFilter(cText);
        fallback.setAlpha(0.25f);
        thumb.addView(fallback, new FrameLayout.LayoutParams(
                dp(26), dp(26), Gravity.CENTER));

        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.addView(art, match());

        TextView badge = badgeView();
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        badgeParams.setMargins(dp(6), dp(6), 0, 0);
        thumb.addView(badge, badgeParams);

        content.addView(thumb, new LinearLayout.LayoutParams(dp(132), ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setTextColor(cText);
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);

        TextView meta = new TextView(this);
        meta.setTextColor(cText2);
        meta.setTextSize(12f);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        metaParams.topMargin = dp(3);
        texts.addView(meta, metaParams);

        TextView status = new TextView(this);
        status.setTextSize(12f);
        status.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(3);
        texts.addView(status, statusParams);

        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.leftMargin = dp(12);
        content.addView(texts, textParams);

        ImageView action = actionCircle();
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(dp(38), dp(38));
        actionParams.leftMargin = dp(8);
        content.addView(action, actionParams);

        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(cellInset, dp(5), cellInset, dp(5));
        root.setLayoutParams(params);
        addTvFocusScale(root, 1.03f);

        return new EventHolder(root, art, fallback, badge, title, meta, status, action);
    }

    private EventHolder buildCard() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(round(cSurface2, dp(18)));
        root.setForeground(focusStroke(dp(18)));
        root.setFocusable(true);
        root.setClickable(true);
        clipRounded(root, dp(18));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        AspectLayout thumb = new AspectLayout(this, 16f / 9f);
        thumb.setBackground(round(cSurface3, 0));

        ImageView fallback = new ImageView(this);
        fallback.setColorFilter(cText);
        fallback.setAlpha(0.22f);
        thumb.addView(fallback, new FrameLayout.LayoutParams(
                dp(40), dp(40), Gravity.CENTER));

        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.addView(art, match());

        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.parseColor("#990B0D11"), Color.TRANSPARENT}));
        thumb.addView(scrim, match());

        TextView badge = badgeView();
        FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        badgeParams.setMargins(dp(10), dp(10), 0, 0);
        thumb.addView(badge, badgeParams);

        ImageView action = actionCircle();
        FrameLayout.LayoutParams actionParams = new FrameLayout.LayoutParams(
                dp(40), dp(40), Gravity.BOTTOM | Gravity.END);
        actionParams.setMargins(0, 0, dp(10), dp(10));
        thumb.addView(action, actionParams);

        content.addView(thumb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), dp(11), dp(14), dp(13));

        TextView title = new TextView(this);
        title.setTextColor(cText);
        title.setTextSize(tv ? 16f : 15f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setMinLines(2);
        texts.addView(title);

        TextView meta = new TextView(this);
        meta.setTextColor(cText2);
        meta.setTextSize(12f);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        metaParams.topMargin = dp(4);
        texts.addView(meta, metaParams);

        TextView status = new TextView(this);
        status.setTextSize(12f);
        status.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.topMargin = dp(3);
        texts.addView(status, statusParams);

        content.addView(texts, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(cellInset, dp(6), cellInset, dp(6));
        root.setLayoutParams(params);
        addTvFocusScale(root, 1.05f);

        return new EventHolder(root, art, fallback, badge, title, meta, status, action);
    }

    private TextView badgeView() {
        TextView badge = new TextView(this);
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(10f);
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setLetterSpacing(0.08f);
        badge.setPadding(dp(7), dp(3), dp(7), dp(3));
        return badge;
    }

    private ImageView actionCircle() {
        ImageView action = new ImageView(this);
        action.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        action.setPadding(dp(10), dp(10), dp(10), dp(10));
        return action;
    }

    private void bindEvent(final EventHolder holder, final SportEvent event) {
        long now = System.currentTimeMillis();
        SportEvent.State state = event.state;
        boolean playable = state == SportEvent.State.LIVE
                || state == SportEvent.State.CHANNEL
                || state == SportEvent.State.REPLAY;

        holder.title.setText(event.title);
        holder.meta.setText(metaLine(event) + sourceSuffix(event));
        holder.status.setText(wide ? timeLabel(event, now) : phoneStatus(event, now));

        int statusColor = cText2;
        if (state == SportEvent.State.LIVE) statusColor = cLive;
        else if (state == SportEvent.State.UPCOMING) statusColor = cUpcoming;
        holder.status.setTextColor(statusColor);

        if (state == SportEvent.State.LIVE) {
            holder.badge.setText("LIVE");
            holder.badge.setBackground(round(cLive, dp(6)));
            holder.badge.setVisibility(View.VISIBLE);
        } else if (state == SportEvent.State.CHANNEL) {
            holder.badge.setText("24/7");
            holder.badge.setBackground(round(Color.parseColor("#B3000000"), dp(6)));
            holder.badge.setVisibility(View.VISIBLE);
        } else if (state == SportEvent.State.REPLAY) {
            holder.badge.setText("REPLAY");
            holder.badge.setBackground(round(Color.parseColor("#B3000000"), dp(6)));
            holder.badge.setVisibility(View.VISIBLE);
        } else {
            holder.badge.setVisibility(View.GONE);
        }

        boolean reminded = !playable && reminderKeys.contains(event.key);
        holder.action.setImageResource(playable
                ? R.drawable.ic_live_play
                : (reminded ? R.drawable.ic_live_bell_on : R.drawable.ic_live_clock));
        holder.action.setColorFilter(playable ? C_ON_ACCENT : (reminded ? cAccent : cText2));
        holder.action.setBackground(round(
                playable ? cAccent
                        : (reminded
                        ? Color.argb(0x33, Color.red(cAccent), Color.green(cAccent), Color.blue(cAccent))
                        : Color.parseColor("#33FFFFFF")),
                dp(24)));

        holder.fallback.setImageResource(
                state == SportEvent.State.CHANNEL
                        ? R.drawable.ic_live_tv
                        : sportIcon(event.sport));
        loadArt(holder.art, event.artwork(), 640, 360);

        holder.root.setAlpha(event.key.equals(startingKey) ? 0.6f : 1f);
        holder.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startEvent(event);
            }
        });
    }

    private void loadArt(ImageView view, String url, int w, int h) {
        if (!isUiAlive()) return;

        Glide.with(getApplicationContext()).clear(view);
        view.setImageDrawable(null);

        if (url == null || url.isEmpty()) return;

        Glide.with(getApplicationContext())
                .load(url)
                .override(w, h)
                .centerCrop()
                .into(view);
    }

    // ---- starting pill ----

    private View buildStartingPill() {
        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(16), dp(10), dp(8), dp(10));

        GradientDrawable bg = round(Color.parseColor("#F2171B21"), tvSplit ? tdp(8) : dp(26));
        bg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        pill.setBackground(bg);
        pill.setVisibility(View.GONE);
        pill.setElevation(dp(8));

        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(cAccent));
        pill.addView(spinner, new LinearLayout.LayoutParams(dp(20), dp(20)));

        startingText = new TextView(this);
        startingText.setTextColor(cText);
        startingText.setTextSize(13f);
        startingText.setSingleLine(true);
        startingText.setEllipsize(TextUtils.TruncateAt.END);
        startingText.setMaxWidth(dp(wide ? 420 : 220));
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        textParams.leftMargin = dp(12);
        pill.addView(startingText, textParams);

        TextView cancel = new TextView(this);
        cancel.setText("Cancel");
        cancel.setTextColor(tvSplit ? stateful(cAccent, C_FOCUS_INK) : ColorStateList.valueOf(cAccent));
        cancel.setTextSize(13f);
        cancel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        cancel.setPadding(dp(14), dp(8), dp(14), dp(8));
        cancel.setFocusable(true);
        cancel.setClickable(true);
        cancel.setBackground(tvSplit
                ? tvFocusBackground(Color.TRANSPARENT, tdp(6))
                : focusSurface(dp(18), Color.TRANSPARENT));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelStart();
                restartTvPreview();
            }
        });
        pill.addView(cancel);

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.bottomMargin = dp(24);
        pill.setLayoutParams(params);

        startingPill = pill;
        return pill;
    }

    // =====================================================================
    // TV split layout
    //
    //   left:  channel / event list      right: preview + details of focus
    //
    // Used on real televisions only. Phones and tablets keep the feed above.
    // =====================================================================

    private static final int C_FOCUS_FILL = Color.parseColor("#F1F3F6");
    private static final int C_FOCUS_INK = Color.parseColor("#0B0D10");
    private static final int C_FOCUS_INK2 = Color.parseColor("#4B525D");
    private static final int C_FOCUS_LIVE = Color.parseColor("#D01F3C");
    private static final int C_FOCUS_UPCOMING = Color.parseColor("#1D63C7");

    /** Focus has to rest this long before the details pane switches. */
    private static final long TV_FOCUS_SETTLE_MS = 80L;

    private boolean isRealTelevision() {
        UiModeManager manager = (UiModeManager) getSystemService(Context.UI_MODE_SERVICE);

        if (manager != null
                && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION) {
            return true;
        }

        PackageManager packages = getPackageManager();
        return packages.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                || !packages.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
    }

    /**
     * Android TV hands apps roughly 960x540dp on 1080p and 4K sets alike, but
     * some boxes report more. Everything on this page is designed for 540dp of
     * height and scaled from there, so it fits whatever the set reports.
     */
    private void setupTvMetrics() {
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        float heightDp = metrics.heightPixels / metrics.density;

        ui = Math.max(0.85f, Math.min(1.8f, heightDp / 540f));
        pageH = Math.max(dp(40), Math.round(metrics.widthPixels * 0.04f));
        pageV = Math.max(dp(20), Math.round(metrics.heightPixels * 0.04f));
        cellInset = 0;
    }

    /** dp scaled for the TV layout. */
    private int tdp(float value) {
        return dp(value * ui);
    }

    /** sp scaled for the TV layout. */
    private float tsp(float value) {
        return value * ui;
    }

    private ColorStateList stateful(int idle, int focused) {
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_focused},
                        new int[]{}
                },
                new int[]{focused, idle});
    }

    /** Flat fill that turns light while focused. Fades instead of snapping. */
    private StateListDrawable tvFocusBackground(int idleColor, int radius) {
        StateListDrawable states = new StateListDrawable();
        states.addState(
                new int[]{android.R.attr.state_focused},
                round(C_FOCUS_FILL, radius));
        states.addState(
                new int[]{android.R.attr.state_pressed},
                round(C_FOCUS_FILL, radius));
        states.addState(new int[]{}, round(idleColor, radius));
        states.setEnterFadeDuration(110);
        states.setExitFadeDuration(170);
        return states;
    }

    private StateListDrawable ovalStates(int idleColor, int focusedColor, int size) {
        GradientDrawable focused = new GradientDrawable();
        focused.setShape(GradientDrawable.OVAL);
        focused.setColor(focusedColor);
        focused.setSize(size, size);

        GradientDrawable idle = new GradientDrawable();
        idle.setShape(GradientDrawable.OVAL);
        idle.setColor(idleColor);
        idle.setSize(size, size);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, idle);
        return states;
    }

    private void disableDefaultFocusHighlight(View view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setDefaultFocusHighlightEnabled(false);
        }
    }

    private ImageView actionButton(int icon, String description, View.OnClickListener click) {
        return tvSplit
                ? tvIconButton(icon, description, click)
                : iconButton(icon, description, click);
    }

    private void scrollFeedToTop() {
        if (tvSplit) {
            if (tvList != null) tvList.scrollToPosition(0);
        } else if (feed != null) {
            feed.scrollToPosition(0);
        }
    }

    // ---- build ----

    private View buildTvContent() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(cBg);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(0, pageV, 0, 0);
        root.addView(column, match());

        column.addView(buildTvHeader());
        column.addView(buildSearchRow());

        chipsList = new RecyclerView(this);
        chipsList.setLayoutManager(
                new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        chipsList.setClipToPadding(false);
        chipsList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        chipsList.setPadding(pageH - tdp(3), tdp(4), pageH - tdp(3), tdp(12));
        chipAdapter = new ChipAdapter();
        chipsList.setAdapter(chipAdapter);
        column.addView(chipsList, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setClipChildren(false);
        column.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- left: list ----
        tvList = new RecyclerView(this);
        tvList.setLayoutManager(new LinearLayoutManager(this));
        tvList.setClipToPadding(false);
        tvList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        tvList.setItemViewCacheSize(8);
        tvList.setPadding(pageH, tdp(2), tdp(14), pageV + tdp(8));
        tvList.setVerticalFadingEdgeEnabled(true);
        tvList.setFadingEdgeLength(tdp(36));
        tvAdapter = new TvListAdapter();
        tvList.setAdapter(tvAdapter);
        content.addView(tvList, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.47f));

        // ---- right: preview + details ----
        FrameLayout rightHolder = new FrameLayout(this);
        rightHolder.setClipChildren(false);
        rightHolder.setPadding(tdp(14), tdp(4), pageH, pageV + tdp(8));
        content.addView(rightHolder, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.53f));

        SportTvPane.Style style = new SportTvPane.Style();
        style.ui = ui;
        style.previewShare = 0.57f;
        style.surface = cSurface;
        style.surface3 = cSurface3;
        style.text = cText;
        style.text2 = cText2;
        style.muted = cMuted;
        style.accent = cAccent;

        tvPane = new SportTvPane(this, style);
        rightHolder.addView(tvPane, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.END));

        tvPane.showPlaceholder(
                "Sport",
                "Finding live sports\u2026",
                R.drawable.ic_live_generic_sport);

        tvPreview = new SportTvPreviewPlayer(
                this,
                tvPane.getPlayerView(),
                new SportTvPreviewPlayer.Listener() {
                    @Override
                    public void onPreviewState(String eventKey, int state) {
                        if (!isUiAlive() || tvPane == null) return;

                        tvPane.setLoading(state == SportTvPreviewPlayer.STATE_LOADING);
                        tvPane.setVideoPlaying(state == SportTvPreviewPlayer.STATE_PLAYING);
                    }
                });

        // Thin load indicator on the very top edge: it never moves the layout.
        loadBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        loadBar.setIndeterminate(true);
        loadBar.setIndeterminateTintList(ColorStateList.valueOf(cAccent));
        loadBar.setVisibility(View.GONE);
        root.addView(loadBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP));

        root.addView(buildStartingPill());
        return root;
    }

    private View buildTvHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(pageH, 0, pageH - tdp(6), tdp(10));

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView trophy = new ImageView(this);
        trophy.setImageResource(R.drawable.ic_live_generic_sport);
        trophy.setColorFilter(cAccent);
        titleRow.addView(trophy, new LinearLayout.LayoutParams(tdp(24), tdp(24)));

        TextView title = new TextView(this);
        title.setText("Sport");
        title.setTextColor(cText);
        title.setTextSize(tsp(26f));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.leftMargin = tdp(10);
        titleRow.addView(title, titleParams);
        titleBlock.addView(titleRow);

        subtitleView = new TextView(this);
        subtitleView.setTextColor(cText2);
        subtitleView.setTextSize(tsp(12f));
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        titleBlock.addView(subtitleView);

        header.addView(titleBlock, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        remindersButton = tvIconButton(
                R.drawable.ic_live_bell, "My reminders", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showReminders();
                    }
                });
        remindersButton.setColorFilter(reminderKeys.isEmpty() ? cText : cAccent);
        header.addView(remindersButton);

        header.addView(tvIconButton(
                R.drawable.ic_live_search, "Search", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        toggleSearch();
                    }
                }));

        sourcesButton = tvIconButton(
                R.drawable.ic_live_filter, "Filter by add-on", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showSourcePicker();
                    }
                });
        sourcesButton.setVisibility(View.GONE);
        header.addView(sourcesButton);

        header.addView(tvIconButton(
                R.drawable.ic_sport_refresh, "Refresh", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        reload();
                    }
                }));

        return header;
    }

    private ImageView tvIconButton(int icon, String description, View.OnClickListener click) {
        ImageView button = new ImageView(this);
        button.setImageResource(icon);
        button.setImageTintList(stateful(cText, C_FOCUS_INK));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(tdp(11), tdp(11), tdp(11), tdp(11));
        button.setContentDescription(description);
        button.setFocusable(true);
        button.setClickable(true);
        disableDefaultFocusHighlight(button);
        button.setBackground(tvFocusBackground(Color.TRANSPARENT, tdp(6)));
        button.setOnClickListener(click);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(tdp(44), tdp(44));
        params.leftMargin = tdp(6);
        button.setLayoutParams(params);
        return button;
    }

    // ---- feed ----

    private void rebuildTvFeed() {
        if (tvAdapter == null) return;

        ArrayList<Row> rows = new ArrayList<Row>();
        long now = System.currentTimeMillis();

        if (snapshot == null) {
            rows.add(new Row(T_LOADING));
            tvAdapter.submit(rows);
            syncTvPane(rows);
            return;
        }

        if (!snapshot.hasAnySource()) {
            Row notice = new Row(T_NOTICE);
            notice.title = "Add a sports add-on";
            notice.body = "Install any Stremio sports add-on and its live and "
                    + "upcoming events show up here. Select an event and it "
                    + "starts playing.";
            notice.action = ACTION_MANAGE_ADDONS;
            notice.actionLabel = "Manage add-ons";
            rows.add(notice);
            tvAdapter.submit(rows);
            syncTvPane(rows);
            focusFirstTvRow(rows);
            return;
        }

        ArrayList<SportEvent> live = new ArrayList<SportEvent>();
        ArrayList<SportEvent> soon = new ArrayList<SportEvent>();
        ArrayList<SportEvent> later = new ArrayList<SportEvent>();
        ArrayList<SportEvent> more = new ArrayList<SportEvent>();
        ArrayList<SportEvent> channels = new ArrayList<SportEvent>();
        ArrayList<SportEvent> replays = new ArrayList<SportEvent>();

        for (SportEvent event : snapshot.events) {
            if (!matches(event)) continue;

            switch (event.state) {
                case LIVE:
                    live.add(event);
                    break;
                case UPCOMING:
                    if (SportRepository.startsSoon(event, now)) soon.add(event);
                    else later.add(event);
                    break;
                case CHANNEL:
                    channels.add(event);
                    break;
                case REPLAY:
                    replays.add(event);
                    break;
                default:
                    more.add(event);
                    break;
            }
        }

        Collections.sort(live, SportRepository.BY_POPULARITY);
        Collections.sort(soon, SportRepository.BY_START);
        Collections.sort(later, SportRepository.BY_START);
        Collections.sort(more, SportRepository.BY_POPULARITY);

        int shown = live.size() + soon.size() + later.size() + more.size()
                + channels.size() + replays.size();

        if (shown == 0) {
            rows.addAll(emptyRows());
            addFooterNotices(rows);
            tvAdapter.submit(rows);
            syncTvPane(rows);
            focusFirstTvRow(rows);
            return;
        }

        if (live.isEmpty() && !FILTER_LIVE.equals(sportFilter)) {
            Row info = new Row(T_NOTICE);
            info.title = "Nothing is live right now";
            SportEvent next = soon.isEmpty() ? null : soon.get(0);
            info.body = next != null
                    ? "Next up: " + next.title + "  \u00B7  " + timeLabel(next, now)
                    : "Upcoming events will appear here as add-ons publish them.";
            rows.add(info);
        }

        addTvSection(rows, SEC_LIVE, "Live now", live);
        addTvSection(rows, SEC_SOON, "Starting soon", soon);
        addTvSection(rows, SEC_LATER, "Later", later);
        addTvSection(rows, SEC_MORE, "Events", more);
        addTvSection(rows, SEC_CHANNELS, "24/7 channels", channels);
        addTvSection(rows, SEC_REPLAYS, "Replays", replays);

        addFooterNotices(rows);

        tvAdapter.submit(rows);
        syncTvPane(rows);
        focusFirstTvRow(rows);
    }

    private void addTvSection(
            ArrayList<Row> rows,
            String key,
            String title,
            ArrayList<SportEvent> events) {

        if (events.isEmpty()) return;

        Row header = new Row(T_HEADER);
        header.title = title;
        header.section = key;
        header.count = events.size();
        rows.add(header);

        for (SportEvent event : events) {
            Row row = new Row(T_EVENT);
            row.event = event;
            row.section = key;
            rows.add(row);
        }
    }

    /**
     * After every rebuild: make sure the pane shows something sensible. If the
     * remembered event is still in the list keep it, otherwise fall back to the
     * first event, so the right side is never stale or empty while there is
     * something to show.
     */
    private void syncTvPane(ArrayList<Row> rows) {
        if (tvPane == null) return;

        SportEvent first = null;
        SportEvent remembered = null;

        for (Row row : rows) {
            if (row.type != T_EVENT || row.event == null) continue;
            if (first == null) first = row.event;
            if (row.event.key.equals(tvShownKey)) remembered = row.event;
        }

        if (first == null) {
            tvFocused = null;
            tvShownKey = "";
            handler.removeCallbacks(tvApplyFocus);

            if (tvPreview != null) tvPreview.show(null);

            if (snapshot == null || snapshot.loading) {
                tvPane.showPlaceholder(
                        "Sport",
                        "Finding live sports\u2026",
                        R.drawable.ic_live_generic_sport);
            } else {
                tvPane.showPlaceholder(
                        "Nothing to preview",
                        "Live matches, channels and replays from your add-ons "
                                + "appear here.",
                        R.drawable.ic_live_generic_sport);
            }
            return;
        }

        tvFocused = remembered != null ? remembered : first;
        applyTvFocus();
    }

    private void focusFirstTvRow(ArrayList<Row> rows) {
        if (tvInitialFocusDone) return;

        int target = -1;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.type == T_EVENT
                    || (row.type == T_NOTICE && row.action != ACTION_NONE)) {
                target = i;
                break;
            }
        }

        if (target < 0) return;

        tvInitialFocusDone = true;
        requestTvFocusAt(target, 0);
    }

    private void requestTvFocusAt(final int position, final int attempt) {
        if (tvList == null || !isUiAlive()) return;

        tvList.post(new Runnable() {
            @Override
            public void run() {
                if (tvList == null || !isUiAlive()) return;

                RecyclerView.ViewHolder holder =
                        tvList.findViewHolderForAdapterPosition(position);

                if (holder != null) {
                    holder.itemView.requestFocus();
                    return;
                }

                if (attempt < 4) {
                    tvList.scrollToPosition(position);
                    requestTvFocusAt(position, attempt + 1);
                }
            }
        });
    }

    // ---- focus -> pane + preview ----

    private final Runnable tvApplyFocus = new Runnable() {
        @Override
        public void run() {
            applyTvFocus();
        }
    };

    private void onTvRowFocused(SportEvent event) {
        tvFocused = event;

        handler.removeCallbacks(tvApplyFocus);
        handler.postDelayed(
                tvApplyFocus,
                event.key.equals(tvShownKey) ? 0L : TV_FOCUS_SETTLE_MS);
    }

    private void applyTvFocus() {
        if (!isUiAlive() || tvPane == null || tvFocused == null) return;

        SportEvent event = tvFocused;
        boolean changed = !event.key.equals(tvShownKey);

        tvPane.show(tvInfo(event));

        if (changed) {
            tvShownKey = event.key;
            if (tvPreview != null) tvPreview.show(event);
        }
    }

    private void stopTvPreview() {
        if (tvPreview != null) tvPreview.stop();
    }

    private void restartTvPreview() {
        if (tvPreview != null) tvPreview.restart();
    }

    private SportTvPane.Info tvInfo(SportEvent event) {
        long now = System.currentTimeMillis();
        SportTvPane.Info info = new SportTvPane.Info();

        info.key = event.key;
        info.title = event.title;
        info.meta = metaLine(event) + tvSourceLine(event);
        info.description = safe(event.description);
        info.artUrl = event.artwork() == null ? "" : event.artwork();
        info.fallbackIcon = event.state == SportEvent.State.CHANNEL
                ? R.drawable.ic_live_tv
                : sportIcon(event.sport);

        switch (event.state) {
            case LIVE:
                info.badge = "LIVE";
                info.badgeColor = cLive;
                info.kicker = "LIVE NOW";
                info.kickerColor = cLive;
                info.live = true;
                info.hint = "Watch live";
                if (event.startMs > 0L && event.startMs <= now) {
                    long minutes = (now - event.startMs) / 60000L;
                    if (minutes < 1L) info.timeText = "Just started";
                    else if (minutes < 180L) info.timeText = "Started " + minutes + " min ago";
                    else info.timeText = "Since " + clock(event.startMs);
                }
                break;

            case UPCOMING:
                info.badge = "UPCOMING";
                info.badgeColor = Color.parseColor("#2A5FA8");
                info.kicker = "UPCOMING";
                info.kickerColor = cUpcoming;
                info.timeText = timeLabel(event, now);
                break;

            case CHANNEL:
                info.badge = "24/7";
                info.badgeColor = Color.parseColor("#B3000000");
                info.kicker = "CHANNEL";
                info.kickerColor = cAccent;
                info.timeText = "Always on";
                info.hint = "Watch live";
                break;

            case REPLAY:
                info.badge = "REPLAY";
                info.badgeColor = Color.parseColor("#B3000000");
                info.kicker = "REPLAY";
                info.kickerColor = cText2;
                info.timeText = event.startMs > 0L ? dayLabel(event.startMs, now) : "";
                info.hint = "Watch replay";
                break;

            default:
                info.kicker = "EVENT";
                info.kickerColor = cText2;
                info.timeText = timeLabel(event, now);
                break;
        }

        return info;
    }

    private String tvSourceLine(SportEvent event) {
        ArrayList<String> names = event.sourceNames();
        if (names.isEmpty()) return "";
        return "  \u00B7  " + names.get(0)
                + (names.size() > 1 ? " +" + (names.size() - 1) : "");
    }

    // ---- list ----

    private static final class TvRowHolder extends RecyclerView.ViewHolder {
        final LinearLayout root;
        final ImageView art;
        final ImageView fallback;
        final TextView title;
        final TextView meta;
        final TextView statusTop;
        final TextView statusBottom;

        TvRowHolder(
                LinearLayout root,
                ImageView art,
                ImageView fallback,
                TextView title,
                TextView meta,
                TextView statusTop,
                TextView statusBottom) {

            super(root);
            this.root = root;
            this.art = art;
            this.fallback = fallback;
            this.title = title;
            this.meta = meta;
            this.statusTop = statusTop;
            this.statusBottom = statusBottom;
        }
    }

    private final class TvListAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

        private final ArrayList<Row> rows = new ArrayList<Row>();

        TvListAdapter() {
            setHasStableIds(true);
        }

        void submit(ArrayList<Row> next) {
            rows.clear();
            rows.addAll(next);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public long getItemId(int position) {
            Row row = rows.get(position);
            if (row.event != null) {
                return ((long) row.event.key.hashCode() << 8) | (row.type & 0xFF);
            }
            return ((long) (row.section + row.title + row.type).hashCode() << 8)
                    | (row.type & 0xFF);
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            switch (viewType) {
                case T_HEADER:
                    return new SimpleHolder(buildTvSectionView());
                case T_EVENT:
                    return buildTvRow();
                case T_NOTICE:
                    return new SimpleHolder(buildTvNoticeView());
                default:
                    return new SimpleHolder(buildLoadingView());
            }
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            Row row = rows.get(position);

            if (holder instanceof TvRowHolder) {
                bindTvRow((TvRowHolder) holder, row.event);
            } else if (row.type == T_HEADER) {
                bindHeader((LinearLayout) holder.itemView, row);
            } else if (row.type == T_NOTICE) {
                bindNotice((LinearLayout) holder.itemView, row);
            }
        }

        @Override
        public void onViewRecycled(RecyclerView.ViewHolder holder) {
            if (holder instanceof TvRowHolder) {
                ImageView art = ((TvRowHolder) holder).art;
                Glide.with(getApplicationContext()).clear(art);
                art.setImageDrawable(null);
            }
        }
    }

    private View buildTvSectionView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(tdp(10), 0, tdp(10), 0);

        View dot = new View(this);
        dot.setBackground(round(cLive, dp(5)));
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(tdp(7), tdp(7));
        dotParams.rightMargin = tdp(8);
        root.addView(dot, dotParams);

        TextView title = new TextView(this);
        title.setTextColor(cText2);
        title.setTextSize(tsp(12f));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setLetterSpacing(0.12f);
        title.setAllCaps(true);
        root.addView(title);

        TextView count = new TextView(this);
        count.setTextColor(cMuted);
        count.setTextSize(tsp(12f));
        count.setPadding(tdp(8), 0, 0, 0);
        root.addView(count);

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, tdp(18), 0, tdp(6));
        root.setLayoutParams(params);
        return root;
    }

    private View buildTvNoticeView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(tdp(16), tdp(14), tdp(16), tdp(16));
        root.setBackground(round(cSurface2, tdp(6)));

        TextView title = new TextView(this);
        title.setTextColor(cText);
        title.setTextSize(tsp(17f));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title);

        TextView body = new TextView(this);
        body.setTextColor(cText2);
        body.setTextSize(tsp(13f));
        body.setLineSpacing(tdp(2), 1f);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyParams.topMargin = tdp(4);
        root.addView(body, bodyParams);

        TextView action = new TextView(this);
        action.setTextColor(C_ON_ACCENT);
        action.setTextSize(tsp(13f));
        action.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        action.setGravity(Gravity.CENTER);
        action.setPadding(tdp(18), tdp(9), tdp(18), tdp(9));
        action.setFocusable(true);
        action.setClickable(true);
        disableDefaultFocusHighlight(action);
        action.setBackground(tvFocusBackground(cAccent, tdp(6)));
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        actionParams.topMargin = tdp(12);
        root.addView(action, actionParams);

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, tdp(6), 0, tdp(4));
        root.setLayoutParams(params);
        return root;
    }

    private TvRowHolder buildTvRow() {
        final LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(tdp(8), tdp(6), tdp(14), tdp(6));
        root.setFocusable(true);
        root.setClickable(true);
        disableDefaultFocusHighlight(root);
        root.setBackground(tvFocusBackground(Color.TRANSPARENT, tdp(6)));

        // ---- thumbnail (16:9) ----
        FrameLayout thumb = new FrameLayout(this);
        thumb.setBackground(round(cSurface3, tdp(3)));
        clipRounded(thumb, tdp(3));

        ImageView fallback = new ImageView(this);
        fallback.setColorFilter(cText);
        fallback.setAlpha(0.25f);
        thumb.addView(fallback, new FrameLayout.LayoutParams(
                tdp(22), tdp(22), Gravity.CENTER));

        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.addView(art, match());

        root.addView(thumb, new LinearLayout.LayoutParams(tdp(92), tdp(52)));

        // ---- title + meta ----
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setDuplicateParentStateEnabled(true);
        title.setTextColor(stateful(cText, C_FOCUS_INK));
        title.setTextSize(tsp(15f));
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(title);

        TextView meta = new TextView(this);
        meta.setDuplicateParentStateEnabled(true);
        meta.setTextColor(stateful(cText2, C_FOCUS_INK2));
        meta.setTextSize(tsp(12f));
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        metaParams.topMargin = tdp(2);
        texts.addView(meta, metaParams);

        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.leftMargin = tdp(12);
        root.addView(texts, textParams);

        // ---- trailing status ----
        LinearLayout trailing = new LinearLayout(this);
        trailing.setOrientation(LinearLayout.VERTICAL);
        trailing.setGravity(Gravity.END);

        TextView statusTop = new TextView(this);
        statusTop.setDuplicateParentStateEnabled(true);
        statusTop.setTextSize(tsp(12f));
        statusTop.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        statusTop.setSingleLine(true);
        statusTop.setGravity(Gravity.END);
        trailing.addView(statusTop);

        TextView statusBottom = new TextView(this);
        statusBottom.setDuplicateParentStateEnabled(true);
        statusBottom.setTextColor(stateful(cMuted, C_FOCUS_INK2));
        statusBottom.setTextSize(tsp(11f));
        statusBottom.setSingleLine(true);
        statusBottom.setGravity(Gravity.END);
        LinearLayout.LayoutParams bottomParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bottomParams.topMargin = tdp(2);
        trailing.addView(statusBottom, bottomParams);

        LinearLayout.LayoutParams trailingParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        trailingParams.leftMargin = tdp(10);
        root.addView(trailing, trailingParams);

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, tdp(2), 0, tdp(2));
        root.setLayoutParams(params);

        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Object tag = v.getTag();
                if (tag instanceof SportEvent) startEvent((SportEvent) tag);
            }
        });

        root.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) return;

                Object tag = v.getTag();
                if (tag instanceof SportEvent) onTvRowFocused((SportEvent) tag);

                keepTvRowCentered(v);
            }
        });

        return new TvRowHolder(root, art, fallback, title, meta, statusTop, statusBottom);
    }

    private void bindTvRow(TvRowHolder holder, SportEvent event) {
        long now = System.currentTimeMillis();

        holder.root.setTag(event);
        holder.root.setAlpha(event.key.equals(startingKey) ? 0.6f : 1f);

        holder.title.setText(event.title);
        holder.meta.setText(metaLine(event) + sourceSuffix(event));

        holder.fallback.setImageResource(
                event.state == SportEvent.State.CHANNEL
                        ? R.drawable.ic_live_tv
                        : sportIcon(event.sport));
        loadArt(holder.art, event.artwork(), 320, 180);

        int idle = cText2;
        int focused = C_FOCUS_INK2;
        if (event.state == SportEvent.State.LIVE) {
            idle = cLive;
            focused = C_FOCUS_LIVE;
        } else if (event.state == SportEvent.State.UPCOMING) {
            idle = cUpcoming;
            focused = C_FOCUS_UPCOMING;
        }

        holder.statusTop.setTextColor(stateful(idle, focused));
        holder.statusTop.setText(tvStatusTop(event, now));
        if (reminderKeys.contains(event.key)) {
            holder.statusTop.setCompoundDrawablesWithIntrinsicBounds(
                    tinted(R.drawable.ic_live_bell_on, cAccent, dp(13)), null, null, null);
            holder.statusTop.setCompoundDrawablePadding(dp(4));
        } else {
            holder.statusTop.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null);
        }

        String bottom = tvStatusBottom(event, now);
        holder.statusBottom.setText(bottom);
        holder.statusBottom.setVisibility(bottom.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private String tvStatusTop(SportEvent event, long now) {
        if (event.state == SportEvent.State.LIVE) return "LIVE";
        if (event.state == SportEvent.State.CHANNEL) return "24/7";
        if (event.state == SportEvent.State.REPLAY) return "Replay";

        if (event.state == SportEvent.State.UPCOMING) {
            if (event.startMs <= 0L) return "Soon";

            long mins = (event.startMs - now) / 60000L;
            if (mins < 0L) return "Starting";
            if (mins < 60L) return "in " + Math.max(1L, mins) + " min";
            return clock(event.startMs);
        }

        return event.startMs > 0L ? clock(event.startMs) : "";
    }

    private String tvStatusBottom(SportEvent event, long now) {
        if (event.state == SportEvent.State.LIVE) {
            if (event.startMs > 0L && event.startMs <= now) {
                long minutes = (now - event.startMs) / 60000L;
                if (minutes >= 1L && minutes < 180L) return minutes + " min";
            }
            return "";
        }

        if (event.state == SportEvent.State.UPCOMING) {
            if (event.startMs <= 0L) return "";
            long mins = (event.startMs - now) / 60000L;
            return mins >= 60L ? dayLabel(event.startMs, now) : "";
        }

        if (event.state == SportEvent.State.REPLAY && event.startMs > 0L) {
            return dayLabel(event.startMs, now);
        }

        return "";
    }

    /**
     * Keeps the focused row near the middle of the list while moving, so the
     * next rows are always visible below it. Near the ends the list simply
     * stops scrolling.
     */
    private void keepTvRowCentered(View row) {
        if (tvList == null) return;

        int top = tvList.getPaddingTop();
        int visible = tvList.getHeight() - top - tvList.getPaddingBottom();
        if (visible <= 0) return;

        int rowCenter = (row.getTop() + row.getBottom()) / 2;
        int delta = rowCenter - (top + visible / 2);

        if (Math.abs(delta) > row.getHeight() / 2) {
            tvList.smoothScrollBy(0, delta);
        }
    }

    // ---- TV chips (flat, fill changes on focus) ----

    private ChipHolder createTvChip() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(tdp(14), 0, tdp(16), 0);
        root.setFocusable(true);
        root.setClickable(true);
        disableDefaultFocusHighlight(root);

        ImageView icon = new ImageView(this);
        icon.setDuplicateParentStateEnabled(true);
        root.addView(icon, new LinearLayout.LayoutParams(tdp(16), tdp(16)));

        View dot = new View(this);
        dot.setDuplicateParentStateEnabled(true);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(tdp(8), tdp(8));
        dotParams.rightMargin = tdp(2);
        root.addView(dot, dotParams);

        TextView label = new TextView(this);
        label.setDuplicateParentStateEnabled(true);
        label.setTextSize(tsp(13f));
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setSingleLine(true);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        labelParams.leftMargin = tdp(8);
        root.addView(label, labelParams);

        RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, tdp(38));
        params.setMargins(tdp(3), 0, tdp(3), 0);
        root.setLayoutParams(params);

        return new ChipHolder(root, icon, dot, label);
    }

    private void bindTvChip(ChipHolder holder, final Chip chip) {
        boolean selected = chip.key.equals(sportFilter);

        int fill = selected ? (chip.live ? cLive : cAccent) : cSurface3;
        int ink = selected ? (chip.live ? Color.WHITE : C_ON_ACCENT) : cText;

        holder.root.setBackground(tvFocusBackground(fill, tdp(6)));

        holder.label.setText(chip.label);
        holder.label.setTextColor(stateful(ink, C_FOCUS_INK));

        if (chip.live) {
            holder.icon.setVisibility(View.GONE);
            holder.dot.setVisibility(View.VISIBLE);
            holder.dot.setBackground(ovalStates(
                    selected ? Color.WHITE : cLive, C_FOCUS_LIVE, tdp(8)));
            ((LinearLayout.LayoutParams) holder.label.getLayoutParams()).leftMargin = tdp(6);
        } else {
            holder.dot.setVisibility(View.GONE);
            holder.icon.setVisibility(View.VISIBLE);
            holder.icon.setImageResource(chip.icon);
            holder.icon.setImageTintList(stateful(selected ? ink : cText2, C_FOCUS_INK));
            ((LinearLayout.LayoutParams) holder.label.getLayoutParams()).leftMargin = tdp(8);
        }

        holder.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sportFilter = chip.key;
                expanded.clear();
                updateChips();
                rebuildFeed();
                scrollFeedToTop();
            }
        });
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (tvSplit
                && (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                && tvFocused != null) {
            startEvent(tvFocused);
            return true;
        }

        return super.onKeyDown(keyCode, event);
    }

    // =====================================================================
    // Labels
    // =====================================================================

    private String metaLine(SportEvent event) {
        if (event.state == SportEvent.State.CHANNEL) {
            return event.league.isEmpty() ? "Channel" : event.league;
        }
        if (!event.league.isEmpty() && !event.league.equalsIgnoreCase(event.sport)) {
            return event.league + "  \u00B7  " + event.sport;
        }
        return event.sport;
    }

    private String sourceSuffix(SportEvent event) {
        if (snapshot == null || snapshot.sources.size() < 2) return "";
        ArrayList<String> names = event.sourceNames();
        if (names.isEmpty()) return "";
        return "  \u00B7  " + names.get(0) + (names.size() > 1 ? " +" + (names.size() - 1) : "");
    }

    /**
     * Two-line status for the narrow phone rows: date and time on one line,
     * the countdown (or how long ago it started) on the other.
     */
    private CharSequence phoneStatus(SportEvent event, long now) {
        SpannableStringBuilder out = new SpannableStringBuilder();

        if (event.state == SportEvent.State.UPCOMING && event.startMs > 0L) {
            long diff = event.startMs - now;
            if (diff >= 0L) {
                addPart(out, SportTimeText.dateTime(this, event.startMs, now), cText2, false);
                out.append('\n');
                addPart(out, SportTimeText.countdown(diff), cUpcoming, true);
                return out;
            }
        }

        if (event.state == SportEvent.State.LIVE && event.startMs > 0L
                && event.startMs <= now) {
            addPart(out, SportTimeText.sinceStart(event.startMs, now), cLive, true);
            out.append('\n');
            addPart(out, SportTimeText.dateTime(this, event.startMs, now), cText2, false);
            return out;
        }

        // No time known: show what the add-on says about the match, like the TV info panel.
        if (event.startMs <= 0L
                && (event.state == SportEvent.State.UNKNOWN
                || event.state == SportEvent.State.UPCOMING)) {
            String about = shortDescription(event.description);
            if (!about.isEmpty()) {
                addPart(out, about, cText2, false);
                return out;
            }
        }

        addPart(out, timeLabel(event, now), 0, true);
        return out;
    }

    private String shortDescription(String text) {
        if (text == null) return "";
        String clean = text.replaceAll("\\s+", " ").trim();
        return clean.length() > 140 ? clean.substring(0, 140).trim() + "\u2026" : clean;
    }

    private void addPart(SpannableStringBuilder out, String text, int color, boolean bold) {
        int start = out.length();
        out.append(text);
        int end = out.length();
        if (color != 0) {
            out.setSpan(new ForegroundColorSpan(color), start, end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (bold) {
            out.setSpan(new StyleSpan(Typeface.BOLD), start, end,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private String timeLabel(SportEvent event, long now) {
        switch (event.state) {
            case LIVE:
                if (event.startMs > 0L && event.startMs <= now) {
                    long minutes = (now - event.startMs) / 60000L;
                    if (minutes < 1) return "Just started";
                    if (minutes < 180) return "Live  \u00B7  started " + minutes + " min ago";
                    return "Live  \u00B7  since " + clock(event.startMs);
                }
                return "Live now";

            case UPCOMING:
                if (event.startMs <= 0L) return "Upcoming";
                long diff = event.startMs - now;
                if (diff < 0L) return "Starting now";
                return SportTimeText.dateTime(this, event.startMs, now)
                        + "  \u00B7  " + SportTimeText.countdown(diff);

            case CHANNEL:
                return "Always on";

            case REPLAY:
                return event.startMs > 0L
                        ? "Replay  \u00B7  " + dayLabel(event.startMs, now)
                        : "Replay";

            default:
                return event.startMs > 0L
                        ? dayLabel(event.startMs, now) + "  " + clock(event.startMs)
                        : "Time not announced";
        }
    }

    private String clock(long millis) {
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(millis));
    }

    private String dayLabel(long millis, long now) {
        java.util.Calendar a = java.util.Calendar.getInstance();
        java.util.Calendar b = java.util.Calendar.getInstance();
        a.setTimeInMillis(now);
        b.setTimeInMillis(millis);

        int dayDiff = b.get(java.util.Calendar.DAY_OF_YEAR) - a.get(java.util.Calendar.DAY_OF_YEAR)
                + (b.get(java.util.Calendar.YEAR) - a.get(java.util.Calendar.YEAR)) * 365;

        if (dayDiff == 0) return "Today";
        if (dayDiff == 1) return "Tomorrow";
        if (dayDiff == -1) return "Yesterday";
        return new SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(new Date(millis));
    }

    private int sportIcon(String sport) {
        String s = sport == null ? "" : sport.toLowerCase(Locale.US);

        if (s.equals("football") || s.equals("american football")) return R.drawable.ic_live_football;
        if (s.equals("basketball")) return R.drawable.ic_live_basketball;
        if (s.equals("baseball")) return R.drawable.ic_live_baseball;
        if (s.equals("hockey")) return R.drawable.ic_live_hockey;
        if (s.equals("tennis")) return R.drawable.ic_live_tennis;
        if (s.equals("cricket")) return R.drawable.ic_live_cricket;
        if (s.equals("golf")) return R.drawable.ic_live_golf;
        if (s.equals("rugby")) return R.drawable.ic_live_rugby;
        if (s.equals("boxing") || s.equals("mma") || s.equals("wrestling")) {
            return R.drawable.ic_live_boxing;
        }
        if (s.equals("motorsport")) return R.drawable.ic_live_motorsport;
        return R.drawable.ic_live_generic_sport;
    }

    // =====================================================================
    // Drawing helpers
    // =====================================================================

    private GradientDrawable round(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    /** Transparent overlay that draws an accent outline while focused. */
    private StateListDrawable focusStroke(int radius) {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.TRANSPARENT);
        focused.setCornerRadius(radius);
        focused.setStroke(dp(3), cAccent);

        GradientDrawable idle = new GradientDrawable();
        idle.setColor(Color.TRANSPARENT);
        idle.setCornerRadius(radius);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, idle);
        return states;
    }

    private StateListDrawable focusSurface(int radius, int idleColor) {
        GradientDrawable focused = round(cSurface3, radius);
        focused.setStroke(dp(2), cAccent);

        GradientDrawable pressed = round(cSurface3, radius);
        GradientDrawable idle = round(idleColor, radius);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, idle);
        return states;
    }

    private StateListDrawable chipBackground(int fill, int radius) {
        GradientDrawable focused = round(fill, radius);
        focused.setStroke(dp(2), Color.WHITE);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, round(fill, radius));
        return states;
    }

    private void clipRounded(View view, final int radius) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        view.setClipToOutline(true);
    }

    private android.graphics.drawable.Drawable tinted(int res, int color, int size) {
        android.graphics.drawable.Drawable drawable =
                ContextCompat.getDrawable(this, res);
        if (drawable == null) return null;

        drawable = drawable.mutate();
        drawable.setTint(color);
        drawable.setBounds(0, 0, size, size);
        return drawable;
    }

    private android.graphics.drawable.Drawable dotDrawable(int color, int size) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        dot.setSize(size, size);
        dot.setBounds(0, 0, size, size);
        return dot;
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int color(int res) {
        return ContextCompat.getColor(this, res);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String safe(String value) {
        return value != null ? value.trim() : "";
    }

    private boolean isTvDevice() {
        UiModeManager manager = (UiModeManager) getSystemService(Context.UI_MODE_SERVICE);

        if (manager != null
                && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION) {
            return true;
        }

        Configuration configuration = getResources().getConfiguration();
        return configuration.smallestScreenWidthDp >= 600
                && configuration.orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private void addTvFocusScale(final View view, final float scale) {
        if (view == null || !tv) return;

        view.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.animate()
                        .scaleX(hasFocus ? scale : 1f)
                        .scaleY(hasFocus ? scale : 1f)
                        .setDuration(150L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        });
    }
}
