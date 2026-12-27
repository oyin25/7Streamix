package org.mayweb.streamix;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import com.bumptech.glide.Glide;
import java.util.ArrayList;

/** TV search: compact QWERTY keyboard and genres on the left, poster grid on the right. */
final class TvSearchView extends FrameLayout {
    private static final int COLUMNS = 5;
    private final float unit;
    private final SearchFragmentActivity owner;
    private final TmdbApiClient api;
    private final TextView field, heading;
    private final ScrollView scroller;
    private final FrameLayout grid;
    private final LinearLayout genres, shows, recent;
    private final ImageView backdrop;
    private final TextView info;
    private static final int VOICE = 7041;
    private TmdbApiClient.DiscoverQuery browsing;
    private int pages;
    private boolean busy;
    private String query = "";
    private int latest;
    private final Runnable search = new Runnable() {
        @Override public void run() { load(); }
    };

    static View wrap(View classic, SearchFragmentActivity owner) {
        FrameLayout screen = new FrameLayout(classic.getContext());
        classic.setVisibility(GONE);
        screen.addView(classic, -1, -1);
        screen.addView(new TvSearchView(classic.getContext(), owner), -1, -1);
        return screen;
    }

    private TvSearchView(Context context, SearchFragmentActivity owner) {
        super(context);
        this.owner = owner;
        unit = TvCatalogView.unit(context);
        api = new TmdbApiClient(context);
        setBackgroundColor(0xFF141414);

        backdrop = new ImageView(context);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(0.45f);
        addView(backdrop, -1, -1);
        View shade = new View(context);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] {0xF2141414, 0xB3141414, 0x66141414}));
        addView(shade, -1, -1);

        field = text("", 16, Color.WHITE);
        field.setBackground(box(0xFF222222));
        field.setPadding(dp(14), 0, dp(14), 0);
        place(this, field, 48, 69, 232, 38);
        TextView mic = text("\uD83C\uDFA4", 16, Color.WHITE);
        mic.setContentDescription("Voice search");
        mic.setGravity(Gravity.CENTER);
        button(mic, 0xFF2B2B2B);
        mic.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { listen(); }
        });
        place(this, mic, 284, 69, 40, 38);

        String[] lines = {"1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm"};
        int[] starts = {48, 48, 64, 90};
        for (int r = 0; r < lines.length; r++) {
            for (int i = 0; i < lines[r].length(); i++) {
                String c = lines[r].substring(i, i + 1);
                key(c, starts[r] + i * 28, 117 + r * 33, 24, c);
            }
        }
        key("\u2423", 48, 249, 135, " ");
        key("\u232b", 186, 249, 67, "back");
        key("clear", 257, 249, 67, "clear");

        genres = new LinearLayout(context);
        genres.setOrientation(LinearLayout.VERTICAL);
        ScrollView list = new ScrollView(context);
        list.setVerticalScrollBarEnabled(false);
        shows = new LinearLayout(context);
        shows.setOrientation(LinearLayout.VERTICAL);
        recent = new LinearLayout(context);
        recent.setOrientation(LinearLayout.VERTICAL);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(recent);
        column.addView(genres);
        column.addView(shows);
        list.addView(column);
        place(this, list, 48, 292, 276, 248);

        heading = text("", 22, Color.WHITE);
        place(this, heading, 340, 62, 590, 30);
        info = text("", 14, 0xFFCCCCCC);
        place(this, info, 340, 94, 590, 20);
        grid = new FrameLayout(context);
        scroller = new ScrollView(context);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.addView(grid);
        place(this, scroller, 340, 120, 590, 420);

        showRecent();
        loadGenres(genres, "movie", "Movies");
        loadGenres(shows, "tv", "TV shows");
        load();
    }

    private void key(String label, int x, int y, int width, final String value) {
        final TextView key = text(label, 14, Color.WHITE);
        key.setGravity(Gravity.CENTER);
        button(key, 0xFF2B2B2B);
        key.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { type(value); }
        });
        place(this, key, x, y, width, 28);
    }

    private void button(final TextView view, final int rest) {
        view.setFocusable(true);
        view.setBackground(box(rest));
        view.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean focused) {
                v.setBackground(box(focused ? Color.WHITE : rest));
                view.setTextColor(focused ? Color.BLACK : Color.WHITE);
            }
        });
    }

    private void type(String value) {
        if (value.equals("clear")) query = "";
        else if (value.equals("back")) query = query.isEmpty() ? "" : query.substring(0, query.length() - 1);
        else if (query.length() < 60) query += value;
        field.setText(query);
        browsing = null;
        latest++; // drops answers to what was typed before
        removeCallbacks(search);
        postDelayed(search, 350);
    }

    private void load() {
        browsing = null;
        final int request = ++latest;
        final String asked = query.trim();
        final String title = asked.isEmpty() ? "Popular searches" : "Results for \u201c" + asked + "\u201d";
        heading.setText(title);
        TmdbApiClient.Callback<ArrayList<Movie>> callback = new TmdbApiClient.Callback<ArrayList<Movie>>() {
            @Override public void onSuccess(ArrayList<Movie> found) { show(request, title, found); }
            @Override public void onError(String error) { fail(request); }
        };
        // The app's own search, so typo matching and Kids profile rules stay the same.
        if (asked.isEmpty()) api.getTrendingAll(callback);
        else owner.searchMultiFuzzy(asked, callback);
    }

    private void loadGenres(final LinearLayout into, final String type, final String label) {
        api.getGenres(type, new TmdbApiClient.Callback<TmdbApiClient.GenreCatalog>() {
            @Override public void onSuccess(final TmdbApiClient.GenreCatalog catalog) {
                post(new Runnable() {
                    @Override public void run() {
                        into.removeAllViews();
                        section(into, label);
                        for (final TmdbApiClient.GenreOption genre : catalog.forMediaType(type)) {
                            row(into, genre.name, new OnClickListener() {
                                @Override public void onClick(View v) { browse(genre, type); }
                            });
                        }
                    }
                });
            }
            @Override public void onError(String error) { }
        });
    }

    private void section(LinearLayout into, String label) {
        TextView title = text(label.toUpperCase(java.util.Locale.US), 11, 0xFF999999);
        title.setPadding(dp(12), 0, 0, 0);
        into.addView(title, new LinearLayout.LayoutParams(-1, dp(32)));
    }

    private void row(LinearLayout into, String label, OnClickListener click) {
        TextView item = text(label, 16, Color.WHITE);
        item.setPadding(dp(12), 0, 0, 0);
        button(item, Color.TRANSPARENT);
        item.setOnClickListener(click);
        into.addView(item, new LinearLayout.LayoutParams(-1, dp(36)));
    }

    private void browse(TmdbApiClient.GenreOption genre, String type) {
        removeCallbacks(search);
        browsing = new TmdbApiClient.DiscoverQuery();
        browsing.mediaType = type;
        browsing.genreIds = String.valueOf(genre.id);
        pages = 1;
        heading.setText(genre.name + (type.equals("tv") ? " TV shows" : " movies"));
        fetch(++latest, 1);
    }

    private void fetch(final int request, final int page) {
        busy = true;
        browsing.page = page;
        final String title = heading.getText().toString();
        api.getDiscover(browsing, new TmdbApiClient.Callback<TmdbApiClient.DiscoverResult>() {
            @Override public void onSuccess(final TmdbApiClient.DiscoverResult result) {
                post(new Runnable() {
                    @Override public void run() {
                        if (request != latest) return;
                        busy = false;
                        pages = result.totalPages;
                        if (page == 1) show(request, title, result.results);
                        else for (Movie movie : result.results) addPoster(movie, grid.getChildCount());
                    }
                });
            }
            @Override public void onError(String error) {
                if (page == 1) fail(request);
                else post(new Runnable() {
                    @Override public void run() { busy = false; }
                });
            }
        });
    }

    private android.content.SharedPreferences store() {
        return getContext().getSharedPreferences("tv_search", Context.MODE_PRIVATE);
    }

    private String recentKey() {
        return "recent_" + StreamixSession.getSelectedProfileId(getContext());
    }

    private void remember(String text) {
        if (text.isEmpty()) return;
        java.util.List<String> kept = new ArrayList<>();
        kept.add(text);
        for (String old : store().getString(recentKey(), "").split("\n")) {
            if (!old.isEmpty() && !old.equalsIgnoreCase(text) && kept.size() < 4) kept.add(old);
        }
        store().edit().putString(recentKey(), android.text.TextUtils.join("\n", kept)).apply();
        showRecent();
    }

    private void showRecent() {
        recent.removeAllViews();
        String saved = store().getString(recentKey(), "");
        if (saved.isEmpty()) return;
        section(recent, "Recent");
        for (final String old : saved.split("\n")) {
            row(recent, old, new OnClickListener() {
                @Override public void onClick(View v) { heard(old); }
            });
        }
    }

    private void listen() {
        Intent intent = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        try {
            owner.startActivityForResult(intent, VOICE);
        } catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(getContext(), "Voice search is not available on this TV", Toast.LENGTH_SHORT).show();
        }
    }

    /** Receives the spoken words from the fragment. */
    static void onVoice(View screen, int code, Intent data) {
        if (code != VOICE || data == null || !(screen instanceof ViewGroup)) return;
        ArrayList<String> said = data.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS);
        View search = ((ViewGroup) screen).getChildAt(1);
        if (said != null && !said.isEmpty() && search instanceof TvSearchView) {
            ((TvSearchView) search).heard(said.get(0));
        }
    }

    private void heard(String words) {
        removeCallbacks(search);
        query = words;
        field.setText(words);
        load();
    }

    private void fail(final int request) {
        post(new Runnable() {
            @Override public void run() {
                if (request != latest) return;
                grid.removeAllViews();
                heading.setText("Search failed. Please try again.");
            }
        });
    }

    private void show(final int request, final String title, final ArrayList<Movie> found) {
        post(new Runnable() {
            @Override public void run() {
                if (request != latest) return;
                grid.removeAllViews();
                info.setText("");
                scroller.scrollTo(0, 0);
                heading.setText(found.isEmpty() ? "No results" : title);
                for (int i = 0; i < found.size(); i++) addPoster(found.get(i), i);
            }
        });
    }

    private void addPoster(final Movie movie, int index) {
        final int row = index / COLUMNS;
        ImageView card = new ImageView(getContext());
        card.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.setFocusable(true);
        card.setBackground(box(0xFF222222));
        card.setClipToOutline(true);
        card.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean focused) {
                int edge = focused ? dp(2) : 0;
                v.setPadding(edge, edge, edge, edge);
                v.setBackground(box(focused ? Color.WHITE : 0xFF222222));
                v.animate().scaleX(focused ? 1.07f : 1f).scaleY(focused ? 1.07f : 1f).setDuration(150).start();
                if (focused) {
                    preview(movie);
                    if (browsing != null && !busy && browsing.page < pages
                            && row >= (grid.getChildCount() - 1) / COLUMNS - 1) {
                        fetch(latest, browsing.page + 1);
                    }
                }
                if (focused) post(new Runnable() {
                    @Override public void run() { scroller.smoothScrollTo(0, dp(row * 170)); }
                });
            }
        });
        card.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { open(movie); }
        });
        place(grid, card, 6 + index % COLUMNS * 115, 6 + row * 170, 104, 155);
        Glide.with(card).load(movie.getPosterUrl()).centerCrop().into(card);
    }

    private void preview(Movie movie) {
        String facts = movie.getTitle();
        String date = movie.getReleaseDate();
        if (date != null && date.length() >= 4) facts += "  \u00b7  " + date.substring(0, 4);
        if (movie.getRating() > 0) facts += String.format(java.util.Locale.US, "  \u00b7  \u2605 %.1f", movie.getRating());
        info.setText(facts);
        String art = movie.getBackdropUrl();
        if (art != null && !art.isEmpty()) Glide.with(backdrop).load(art).centerCrop().into(backdrop);
    }

    private void open(Movie movie) {
        remember(query.trim());
        if (movie.getTmdbId() <= 0) return;
        Intent intent = new Intent(getContext(), DetailsActivity.class);
        intent.putExtra("media_id", movie.getTmdbId());
        intent.putExtra("media_type", movie.getMediaType());
        intent.putExtra("title", movie.getTitle());
        intent.putExtra("overview", movie.getOverview());
        intent.putExtra("poster_url", movie.getPosterUrl());
        intent.putExtra("backdrop_url", movie.getBackdropUrl());
        intent.putExtra("release_date", movie.getReleaseDate());
        getContext().startActivity(intent);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        // Keep Left and Right inside search, so the pager does not flip pages at the edges.
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            View next = FocusFinder.getInstance().findNextFocus(this, findFocus(),
                    code == KeyEvent.KEYCODE_DPAD_LEFT ? FOCUS_LEFT : FOCUS_RIGHT);
            if (down && next != null) next.requestFocus();
            return true;
        }
        // A real keyboard, or the number keys on a remote.
        int typed = event.getUnicodeChar();
        if (code == KeyEvent.KEYCODE_DEL || Character.isLetterOrDigit(typed)) {
            if (down) type(code == KeyEvent.KEYCODE_DEL ? "back" : String.valueOf((char) typed));
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private int dp(int value) {
        return Math.round(value * unit);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * unit);
        view.setTextColor(color);
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private GradientDrawable box(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(5));
        return shape;
    }

    private void place(FrameLayout parent, View child, int x, int y, int width, int height) {
        LayoutParams params = new LayoutParams(dp(width), dp(height));
        params.leftMargin = dp(x);
        params.topMargin = dp(y);
        parent.addView(child, params);
    }
}
