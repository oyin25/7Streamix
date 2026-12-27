package org.mayweb.streamix;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.Glide;

import org.mayweb.streamix.metadata.TmdbImdbResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** TV home: one snapping row at a time and a fixed focus frame the posters slide under. */
final class TvCatalogView extends FrameLayout {

    private static final int LEFT = 48, TOP = 297, WIDTH = 86, HEIGHT = 130, STEP = 99, ROW = 222;
    private TextView caption, year;
    private long lastKey;

    static float unit(Context c) {
        return c.getResources().getDisplayMetrics().widthPixels / 960f;
    }

    /** Covers a classic TV page with the catalog. */
    static View wrap(View classic, List<GenreRow> rows, List<ContinueWatchingItem> resume, String page) {
        FrameLayout screen = new FrameLayout(classic.getContext());
        ((android.view.ViewGroup) classic).setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        classic.setVisibility(GONE);
        screen.addView(classic, -1, -1);
        screen.addView(new TvCatalogView(classic.getContext(), rows, resume, page), -1, -1);
        return screen;
    }

    private final List<GenreRow> source;
    private final List<ContinueWatchingItem> resume;
    private final List<String> titles = new ArrayList<>();
    private final List<List<Movie>> rows = new ArrayList<>();
    private final List<FrameLayout> rowViews = new ArrayList<>();
    private final List<Integer> columns = new ArrayList<>();
    private final ImageView backdrop, logo;
    private final TextView kind, name, meta, overview;
    private final FrameLayout track;
    private final View ring;
    private final TimeInterpolator ease = new DecelerateInterpolator(1.6f);
    private final float density = unit(getContext());
    private final TmdbApiClient api;
    private android.animation.ObjectAnimator drift;
    private String signature = "";
    private View progressTrack, progressFill;
    private TextView progressText;
    private int lift, logoHeight;
    private final String store;
    private final java.util.Map<String, List<Movie>> saved = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, FrameLayout> built = new java.util.HashMap<>();
    private final Runnable expire = new Runnable() {
        @Override
        public void run() {
            if (!hasLiveRows()) return;
            saved.clear();
            save();
        }
    };
    private int row = 0;
    private Movie shown;
    private final String page;
    private BecauseYouWatched.Result because;
    private int becauseRequest;
    private static final String PICKS_HEADING = "Based on what you watched";
    private boolean browsed;

    // ---- streaming services row ----
    private static final String SERVICES_HEADING = "Streaming services";
    private static final int SERVICE_STEP = ServiceCard.WIDTH + 13;
    private final List<Movie> services = new ArrayList<>();
    private final java.util.Map<Integer, ProviderInfo> providers = new java.util.HashMap<>();
    private final java.util.Map<Integer, List<String>> walls = new java.util.HashMap<>();
    private PosterWall wall;
    private boolean loadingProviders;

    private final Runnable showHero = new Runnable() {
        @Override
        public void run() {
            updateHero();
        }
    };

    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            rebuildIfChanged();
            postDelayed(this, 300);
        }
    };

    TvCatalogView(Context context, List<GenreRow> source, List<ContinueWatchingItem> resume, String page) {
        super(context);
        api = new TmdbApiClient(context);
        // One copy per profile, so a kids profile never sees another profile's rows.
        store = page + "_" + StreamixSession.getSelectedProfileId(context);
        readSaved();
        this.page = page;
        this.source = source;
        this.resume = resume;
        setBackgroundColor(0xFF0B0B10);
        setFocusable(true);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

        backdrop = image(ImageView.ScaleType.CENTER_CROP);
        addView(backdrop, new LayoutParams(-1, -1));
        wall = new PosterWall(context, density);
        wall.setVisibility(INVISIBLE);
        addView(wall, new LayoutParams(-1, -1));
        addView(shade(GradientDrawable.Orientation.LEFT_RIGHT, 0xB30B0B10, 0x260B0B10, 0x000B0B10), new LayoutParams(-1, -1));
        addView(shade(GradientDrawable.Orientation.BOTTOM_TOP, 0xFF0B0B10, 0xF20B0B10, 0xB80B0B10, 0x660B0B10, 0x000B0B10),
                new LayoutParams(-1, dp(320), android.view.Gravity.BOTTOM));

        kind = label(11, 0xFFFF7A7A);
        kind.setLetterSpacing(0.2f);
        place(this, kind, LEFT, 144, 500, 18);
        logo = image(ImageView.ScaleType.FIT_START);
        place(this, logo, LEFT, 166, 370, 64);
        name = label(36, Color.WHITE);
        place(this, name, LEFT, 180, 640, 52);
        meta = label(14, 0xDDFFFFFF);
        place(this, meta, LEFT, 236, 700, 22);
        overview = label(1, 0); // not shown in this layout
        progressTrack = new View(context);
        progressTrack.setBackgroundColor(0x44FFFFFF);
        place(this, progressTrack, LEFT, 222, 220, 4);
        progressFill = new View(context);
        progressFill.setBackgroundColor(0xFFFFFFFF);
        place(this, progressFill, LEFT, 222, 1, 4);
        progressText = label(13, 0xCCFFFFFF);
        place(this, progressText, LEFT + 232, 215, 260, 18);

        track = new FrameLayout(context);
        track.setClipChildren(false);
        addView(track, new LayoutParams(-1, -1));

        ring = new View(context);
        GradientDrawable outline = new GradientDrawable();
        outline.setStroke(dp(2), Color.WHITE);
        outline.setCornerRadius(dp(12));
        ring.setBackground(outline);
        ring.setVisibility(INVISIBLE);
        place(this, ring, LEFT - 6, TOP - 8, WIDTH + 12, HEIGHT + 16);
        caption = label(12, Color.WHITE);
        place(this, caption, LEFT, TOP + HEIGHT + 9, WIDTH + 8, 18);
        year = label(10, 0x99FFFFFF);
        place(this, year, LEFT, TOP + HEIGHT + 27, 100, 16);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(watch);
        refreshBecause();
        loadProviders();
        postDelayed(expire, 10000);
        drift = android.animation.ObjectAnimator.ofPropertyValuesHolder(backdrop,
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1.08f, 1.15f),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1.08f, 1.15f));
        drift.setDuration(55000);
        drift.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        drift.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        drift.start();
        post(new Runnable() {
            @Override public void run() {
                // Off-screen pager pages must not steal focus.
                if (getGlobalVisibleRect(new android.graphics.Rect())) requestFocus();
            }
        });
    }

    @Override
    protected void onDetachedFromWindow() {
        if (drift != null) drift.cancel();
        removeCallbacks(watch);
        removeCallbacks(expire);
        save();
        removeCallbacks(showHero);
        // A service page is thrown away when closed; Home pages can be re-attached.
        if (page.startsWith("provider_")) api.shutdown();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        ring.setVisibility(focused && !isServices(row) ? VISIBLE : INVISIBLE);
        if (isServices(row)) slide(row, true);
    }

    @Override
    public boolean onKeyDown(int key, KeyEvent event) {
        if (rows.isEmpty()) return super.onKeyDown(key, event);
        int column = columns.get(row);
        // Paces a held button so each poster glides into the frame.
        if (event.getRepeatCount() > 0 && key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (event.getEventTime() - lastKey < 110) return true;
        }
        lastKey = event.getEventTime();
        if ((key >= KeyEvent.KEYCODE_DPAD_UP && key <= KeyEvent.KEYCODE_DPAD_CENTER)
                || key == KeyEvent.KEYCODE_ENTER) browsed = true;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (column < rows.get(row).size() - 1) move(row, column + 1);
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (column == 0) return TvSideNav.focusFrom(this);
                move(row, column - 1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (row < rows.size() - 1) move(row + 1, columns.get(row + 1));
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (row == 0) return TvSideNav.focusFrom(this);
                move(row - 1, columns.get(row - 1));
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (event.getRepeatCount() == 0) open(rows.get(row).get(column));
                return true;
            default:
                return super.onKeyDown(key, event);
        }
    }

    private void move(int newRow, int column) {
        move(newRow, column, true);
    }

    private void move(int newRow, int column, boolean animate) {
        row = newRow;
        columns.set(row, column);
        for (int i = 0; i < rowViews.size(); i++) {
            View view = rowViews.get(i);
            float y = dp((i - row) * ROW);
            float alpha = i < row ? 0f : i == row ? 1f : 0.7f;
            if (animate) {
                view.animate().translationY(y).alpha(alpha).setInterpolator(ease).setDuration(280).start();
            } else {
                view.animate().cancel();
                view.setTranslationY(y);
                view.setAlpha(alpha);
            }
        }
        slide(row, animate);
        Movie now = rows.get(row).get(column);
        caption.setText(now.getTitle());
        year.setText(yearOf(now));
        // A service card draws its own focus outline and needs no caption.
        boolean cards = isServices(row);
        caption.setVisibility(cards ? INVISIBLE : VISIBLE);
        year.setVisibility(cards ? INVISIBLE : VISIBLE);
        ring.setVisibility(!cards && isFocused() ? VISIBLE : INVISIBLE);
        load(row);
        load(row + 1);
        // Wait for the remote to pause before swapping the big artwork.
        removeCallbacks(showHero);
        postDelayed(showHero, 180);
    }

    /** How far a row scrolls: never past the point where its last poster is in view. */
    private int scroll(int index) {
        int step = isServices(index) ? SERVICE_STEP : STEP;
        int width = isServices(index) ? ServiceCard.WIDTH : WIDTH;
        int end = LEFT + (rows.get(index).size() - 1) * step + width;
        return Math.min(columns.get(index) * step, Math.max(0, end - (960 - LEFT)));
    }

    private void slide(int index, boolean animate) {
        FrameLayout strip = (FrameLayout) rowViews.get(index).getChildAt(1);
        int column = columns.get(index);
        float x = -dp(scroll(index));
        if (index == row && !isServices(index)) {
            float frame = dp(column * STEP - scroll(index));
            for (View v : new View[] {ring, caption, year}) {
                v.animate().translationX(frame).setInterpolator(ease).setDuration(animate ? 240 : 0).start();
            }
        }
        if (animate) strip.animate().translationX(x).setInterpolator(ease).setDuration(240).start();
        else strip.setTranslationX(x);
        for (int i = 0; i < strip.getChildCount(); i++) {
            View card = strip.getChildAt(i);
            boolean active = i == column && index == row;
            if (card instanceof ServiceCard) {
                ((ServiceCard) card).highlight(active && isFocused());
                continue;
            }
            card.animate().scaleX(active ? 1.1f : 1f).scaleY(active ? 1.1f : 1f)
                    .setDuration(200).start();
        }
    }

    /** Loads only the posters near the visible part of a row. */
    private void load(int index) {
        if (index < 0 || index >= rows.size() || isServices(index)) return;
        FrameLayout strip = (FrameLayout) rowViews.get(index).getChildAt(1);
        int column = columns.get(index);
        for (int i = Math.max(0, column - 10); i < Math.min(strip.getChildCount(), column + 12); i++) {
            final ImageView card = (ImageView) strip.getChildAt(i);
            if (card.getTag() != null) continue;
            card.setTag(Boolean.TRUE);
            final Movie item = rows.get(index).get(i);
            String poster = item.getPosterUrl();
            if (poster != null && !poster.isEmpty()) {
                Glide.with(card).load(poster).centerCrop().into(card);
            } else {
                details(item, new Found() {
                    @Override public void use(MediaDetails found) {
                        if (card.isAttachedToWindow()) Glide.with(card).load(found.posterUrl).centerCrop().into(card);
                    }
                });
            }
        }
    }

    private void rebuildIfChanged() {
        java.util.Map<String, List<Movie>> merged = new java.util.LinkedHashMap<>();
        if (because != null) merged.put(PICKS_HEADING, because.picks);
        if (!resume.isEmpty()) {
            List<Movie> watching = new ArrayList<>();
            for (ContinueWatchingItem item : resume) {
                watching.add(new Movie(item.title, item.posterUrl) {
                    @Override public int getTmdbId() { return item.mediaId; }
                    @Override public String getMediaType() { return item.mediaType; }
                    @Override public String getBackdropUrl() { return item.backdropUrl; }
                });
            }
            merged.put("Continue Watching", watching);
        }
        merged.putAll(saved);
        for (GenreRow r : source) {
            if (!r.isSkeleton() && !r.getMovies().isEmpty()) merged.put(r.getRowTitle(), new ArrayList<>(r.getMovies()));
        }

        // Services sit after the personal rows, or after the first row for a new viewer.
        if (!services.isEmpty() && !merged.isEmpty()) {
            int at = (because != null ? 1 : 0) + (resume.isEmpty() ? 0 : 1);
            at = Math.min(Math.max(1, at), merged.size());
            java.util.Map<String, List<Movie>> ordered = new java.util.LinkedHashMap<>();
            for (java.util.Map.Entry<String, List<Movie>> entry : merged.entrySet()) {
                if (ordered.size() == at) ordered.put(SERVICES_HEADING, services);
                ordered.put(entry.getKey(), entry.getValue());
            }
            if (!ordered.containsKey(SERVICES_HEADING)) ordered.put(SERVICES_HEADING, services);
            merged = ordered;
        }

        List<String> ids = new ArrayList<>();
        for (java.util.Map.Entry<String, List<Movie>> entry : merged.entrySet()) {
            StringBuilder id = new StringBuilder(entry.getKey());
            for (Movie movie : entry.getValue()) id.append(',').append(movie.getTmdbId());
            ids.add(id.toString());
        }
        String key = ids.toString();
        if (key.equals(signature)) return;
        signature = key;

        // Stay on the same row and poster, even if rows above have arrived.
        String current = row < titles.size() ? titles.get(row) : null;
        java.util.Map<String, Integer> places = new java.util.HashMap<>();
        for (int r = 0; r < titles.size(); r++) places.put(titles.get(r), columns.get(r));

        titles.clear();
        rows.clear();
        columns.clear();
        rowViews.clear();
        track.removeAllViews();
        java.util.Map<String, FrameLayout> keep = new java.util.HashMap<>();
        for (java.util.Map.Entry<String, List<Movie>> entry : merged.entrySet()) {
            String id = ids.get(rows.size());
            Integer place = places.get(entry.getKey());
            titles.add(entry.getKey());
            rows.add(entry.getValue());
            columns.add(place == null ? 0 : Math.min(place, entry.getValue().size() - 1));
            FrameLayout view = built.remove(id);
            if (view == null) view = buildRow(entry.getKey(), entry.getValue().size());
            keep.put(id, view);
            track.addView(view, new LayoutParams(-1, -1));
            rowViews.add(view);
        }
        built.clear();
        built.putAll(keep);
        if (rows.isEmpty()) return;
        row = titles.contains(current) ? titles.indexOf(current) : Math.min(row, rows.size() - 1);
        // Suggestions arrive late; until the remote is used, open on the first row.
        if (!browsed) row = 0;
        for (int r = 0; r < rows.size(); r++) slide(r, false);
        move(row, columns.get(row), false);
        if (shown != null && !providers.containsKey(shown.getTmdbId())) showProgress(shown);
    }

    private FrameLayout buildRow(String heading, int count) {
        FrameLayout view = new FrameLayout(getContext());
        view.setClipChildren(false);
        TextView title = label(14, Color.WHITE);
        title.setText(heading);
        place(view, title, LEFT, TOP - 34, 700, 24);
        FrameLayout strip = new FrameLayout(getContext());
        strip.setClipChildren(false);
        if (SERVICES_HEADING.equals(heading)) {
            title.setText(ServiceCard.heading());
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 11 * density);
            title.setLetterSpacing(0.1f);
            for (int i = 0; i < services.size(); i++) {
                ProviderInfo provider = providers.get(services.get(i).getTmdbId());
                place(strip, new ServiceCard(getContext(), provider, density, Glide.with(this)),
                        LEFT + i * SERVICE_STEP, TOP, ServiceCard.WIDTH, ServiceCard.HEIGHT);
            }
            view.addView(strip, new LayoutParams(dp(LEFT + count * SERVICE_STEP + 40), -1));
            return view;
        }
        for (int i = 0; i < count; i++) {
            ImageView card = image(ImageView.ScaleType.CENTER_CROP);
            GradientDrawable corners = new GradientDrawable();
            corners.setColor(0xFF1B1B22);
            corners.setCornerRadius(dp(10));
            card.setBackground(corners);
            card.setClipToOutline(true);
            place(strip, card, LEFT + i * STEP, TOP, WIDTH, HEIGHT);
        }
        view.addView(strip, new LayoutParams(dp(LEFT + count * STEP + 40), -1));
        return view;
    }

    /** True when rows from an earlier visit are ready to show. */
    boolean hasSaved() {
        return !saved.isEmpty();
    }

    TmdbApiClient api() {
        return api;
    }

    private boolean hasLiveRows() {
        for (GenreRow r : source) {
            if (!r.isSkeleton() && !r.getMovies().isEmpty()) return true;
        }
        return false;
    }

    private void save() {
        if (!hasLiveRows()) return;
        try {
            org.json.JSONArray all = new org.json.JSONArray();
            for (GenreRow r : source) {
                if (r.isSkeleton() || r.getMovies().isEmpty()) continue;
                org.json.JSONArray list = new org.json.JSONArray();
                for (Movie m : r.getMovies()) {
                    if (list.length() == 20) break;
                    list.put(new org.json.JSONObject()
                            .put("title", m.getTitle()).put("poster", m.getPosterUrl())
                            .put("backdrop", m.getBackdropUrl()).put("id", m.getTmdbId())
                            .put("type", m.getMediaType()).put("date", m.getReleaseDate())
                            .put("rating", m.getRating()).put("overview", m.getOverview()));
                }
                all.put(new org.json.JSONObject().put("row", r.getRowTitle()).put("movies", list));
            }
            getContext().getSharedPreferences("tv_rows", Context.MODE_PRIVATE)
                    .edit().putString(store, all.toString()).apply();
        } catch (org.json.JSONException ignored) {
        }
    }

    private void readSaved() {
        try {
            org.json.JSONArray all = new org.json.JSONArray(getContext()
                    .getSharedPreferences("tv_rows", Context.MODE_PRIVATE).getString(store, "[]"));
            for (int r = 0; r < all.length(); r++) {
                org.json.JSONArray list = all.getJSONObject(r).getJSONArray("movies");
                List<Movie> movies = new ArrayList<>();
                for (int i = 0; i < list.length(); i++) {
                    final org.json.JSONObject o = list.getJSONObject(i);
                    movies.add(new Movie(o.optString("title"), o.optString("poster")) {
                        @Override public int getTmdbId() { return o.optInt("id"); }
                        @Override public String getMediaType() { return o.optString("type"); }
                        @Override public String getBackdropUrl() { return o.optString("backdrop"); }
                        @Override public String getReleaseDate() { return o.optString("date"); }
                        @Override public double getRating() { return o.optDouble("rating", 0); }
                        @Override public String getOverview() { return o.optString("overview"); }
                    });
                }
                saved.put(all.getJSONObject(r).getString("row"), movies);
            }
        } catch (org.json.JSONException ignored) {
            saved.clear();
        }
    }

    private void updateHero() {
        if (rows.isEmpty()) return;
        final Movie movie = rows.get(row).get(columns.get(row));
        if (!isAttachedToWindow() || (shown != null && shown.getTmdbId() == movie.getTmdbId()
                && android.text.TextUtils.equals(shown.getMediaType(), movie.getMediaType())
                && android.text.TextUtils.equals(shown.getTitle(), movie.getTitle()))) return;
        shown = movie;
        ProviderInfo provider = providers.get(movie.getTmdbId());
        if (provider != null) {
            showService(movie, provider);
            return;
        }
        wall.setVisibility(INVISIBLE);
        backdrop.setVisibility(VISIBLE);
        logo.clearColorFilter();
        String art = movie.getBackdropUrl();
        showArt(art == null || art.isEmpty() ? movie.getPosterUrl() : art);
        details(movie, new Found() {
            @Override public void use(MediaDetails found) {
                if (shown != movie || !isAttachedToWindow()) return;
                if (found.backdropUrl != null && !found.backdropUrl.isEmpty()) showArt(found.backdropUrl);
                StringBuilder facts = new StringBuilder();
                if (found.releaseDate != null && found.releaseDate.length() >= 4) facts.append(found.releaseDate, 0, 4);
                if (found.genresText != null && !found.genresText.isEmpty()) {
                    facts.append(facts.length() > 0 ? "  \u00b7  " : "").append(found.genresText);
                }
                if (found.rating > 0) {
                    facts.append(facts.length() > 0 ? "  \u00b7  " : "").append(String.format(Locale.US, "\u2605 %.1f", found.rating));
                }
                if (facts.length() > 0) meta.setText(facts);
            }
        });

        String reason = because != null && row < titles.size() && PICKS_HEADING.equals(titles.get(row))
                ? because.reasonFor(movie) : null;
        kind.setText(reason != null ? "BECAUSE YOU WATCHED " + reason.toUpperCase(java.util.Locale.getDefault())
                : "tv".equals(movie.getMediaType()) ? "SERIES" : "FILM");
        name.setText(movie.getTitle());
        name.setVisibility(VISIBLE);
        Glide.with(this).clear(logo);
        logoHeight = 0;
        showProgress(movie);
        String info = yearOf(movie);
        if (movie.getRating() > 0) info += String.format(Locale.US, "  \u00b7  \u2605 %.1f", movie.getRating());
        meta.setText(info);

        if (movie.getTmdbId() <= 0) return;
        TmdbImdbResolver.resolve(getContext(), movie.getTmdbId(), movie.getMediaType(),
                new TmdbImdbResolver.Callback() {
                    @Override
                    public void onResolved(final String imdbId) {
                        post(new Runnable() {
                            @Override
                            public void run() {
                                if (shown == movie && isAttachedToWindow()) showLogo(imdbId);
                            }
                        });
                    }

                    @Override
                    public void onError(String message) {
                    }
                });
    }

    private boolean isServices(int index) {
        return index >= 0 && index < titles.size() && SERVICES_HEADING.equals(titles.get(index));
    }

    /** Services are listed as stand-in titles with negative ids, so the row code can hold them. */
    private void loadProviders() {
        if (!"home".equals(page) || loadingProviders || !services.isEmpty()) return;
        loadingProviders = true;
        api.getProviders(new TmdbApiClient.Callback<ProviderListResult>() {
            @Override
            public void onSuccess(ProviderListResult result) {
                loadingProviders = false;
                if (result == null || result.providers == null) return;
                services.clear();
                for (final ProviderInfo provider : result.providers) {
                    if (provider == null || provider.id <= 0) continue;
                    providers.put(-provider.id, provider);
                    services.add(new Movie(ServiceCard.displayName(provider), "") {
                        @Override public int getTmdbId() { return -provider.id; }
                        @Override public String getMediaType() { return "provider"; }
                    });
                }
            }

            @Override
            public void onError(String error) {
                loadingProviders = false;
            }
        });
    }

    /** Big logo, one line of text and the service's own posters. */
    private void showService(final Movie item, ProviderInfo provider) {
        backdrop.setVisibility(INVISIBLE);
        kind.setText("");
        progressTrack.setVisibility(GONE);
        progressFill.setVisibility(GONE);
        progressText.setVisibility(GONE);
        meta.setText("Popular today  \u00b7  Films  \u00b7  Series");
        name.setText(item.getTitle());
        name.setVisibility(VISIBLE);
        moveTo(name, 180);
        Glide.with(this).clear(logo);
        LayoutParams box = (LayoutParams) logo.getLayoutParams();
        box.width = dp(220);
        box.height = dp(62);
        box.topMargin = dp(164);
        logo.setLayoutParams(box);
        ServiceCard.loadLogo(Glide.with(this), logo, provider, new ServiceCard.Guard() {
            @Override public boolean current() { return shown == item; }
        }, new Runnable() {
            @Override public void run() { if (shown == item) name.setVisibility(INVISIBLE); }
        });

        final int id = provider.id;
        List<String> known = walls.get(id);
        wall.show(Glide.with(this), known);
        if (known != null) return;
        api.getProviderHome(id, "US", new TmdbApiClient.Callback<ProviderHomeResult>() {
            @Override
            public void onSuccess(ProviderHomeResult result) {
                if (result == null) return;
                java.util.LinkedHashSet<String> posters = new java.util.LinkedHashSet<>();
                addPosters(posters, result.top10);
                for (GenreRow r : result.rows) addPosters(posters, r.getMovies());
                walls.put(id, new ArrayList<>(posters));
                // Only if the viewer is still on this service.
                if (shown == item && isAttachedToWindow()) wall.show(Glide.with(TvCatalogView.this), walls.get(id));
            }

            @Override
            public void onError(String error) {
                // The plain dark background stays; coming back tries again.
            }
        });
    }

    private static void addPosters(java.util.Set<String> into, List<Movie> movies) {
        for (Movie m : movies) {
            if (into.size() >= 28) return;
            if (m != null && BecauseYouWatchedPicker.has(m.getPosterUrl())) into.add(m.getPosterUrl());
        }
    }

    private static String yearOf(Movie movie) {
        String date = movie.getReleaseDate();
        return date != null && date.length() >= 4 ? date.substring(0, 4) : "";
    }

    /** Time left for any title that has been started, under its logo. */
    private void showProgress(Movie movie) {
        ContinueWatchingItem found = null;
        for (ContinueWatchingItem item : ContinueWatchingStore.load(getContext())) {
            if (item.mediaId == movie.getTmdbId() && "tv".equals(movie.getMediaType()) == (item.seasonNumber >= 0)) {
                found = item;
                break;
            }
        }
        boolean show = found != null && found.savedSeconds >= 5 && found.durationSeconds > found.savedSeconds;
        if (show) {
            LayoutParams fill = (LayoutParams) progressFill.getLayoutParams();
            fill.width = dp((int) Math.max(1, 220L * found.savedSeconds / found.durationSeconds));
            progressFill.setLayoutParams(fill);
            int minutes = (int) Math.max(1, (found.durationSeconds - found.savedSeconds) / 60);
            String left = (minutes >= 60 ? (minutes / 60) + "h " : "") + (minutes % 60) + "m left";
            progressText.setText(found.seasonNumber >= 0
                    ? "S" + found.seasonNumber + " E" + found.episodeNumber + " \u00b7 " + left : left);
        }
        int visibility = show ? VISIBLE : GONE;
        progressTrack.setVisibility(visibility);
        progressFill.setVisibility(visibility);
        progressText.setVisibility(visibility);
        lift = show ? 20 : 0;
        arrange();
    }

    /** Stacks label, logo or name, and progress above the facts line. */
    private void arrange() {
        moveTo(name, 180 - lift);
        if (logoHeight > 0) {
            moveTo(logo, 229 - lift - logoHeight);
            moveTo(kind, 229 - lift - logoHeight - 20);
        } else {
            moveTo(logo, 166 - lift);
            moveTo(kind, 155 - lift);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        // Back from the player: the same title may have more progress now.
        if (focused && shown != null && !providers.containsKey(shown.getTmdbId())) showProgress(shown);
        if (focused) refreshBecause();
        if (focused) loadProviders();
    }

    private void refreshBecause() {
        if (!"home".equals(page)) return;
        final int request = ++becauseRequest;
        BecauseYouWatched.load(getContext(), api, new BecauseYouWatched.Listener() {
            @Override
            public void onResult(BecauseYouWatched.Result result) {
                if (request == becauseRequest) because = result;
            }
        });
    }

    private void moveTo(View view, int y) {
        LayoutParams params = (LayoutParams) view.getLayoutParams();
        params.topMargin = dp(y);
        view.setLayoutParams(params);
    }

    private static final class TrimLogo extends com.bumptech.glide.load.resource.bitmap.BitmapTransformation {
        @Override
        protected android.graphics.Bitmap transform(com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool pool,
                android.graphics.Bitmap source, int outWidth, int outHeight) {
            int width = source.getWidth(), height = source.getHeight();
            int left = width, right = -1, top = height, bottom = -1;
            int[] line = new int[width];
            for (int y = 0; y < height; y++) {
                source.getPixels(line, 0, width, 0, y, width, 1);
                for (int x = 0; x < width; x++) {
                    if ((line[x] >>> 24) <= 24) continue;
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                    top = Math.min(top, y);
                    bottom = y;
                }
            }
            if (right < 0) return source;
            return android.graphics.Bitmap.createBitmap(source, left, top, right - left + 1, bottom - top + 1);
        }

        @Override
        public void updateDiskCacheKey(java.security.MessageDigest digest) {
            digest.update("trim-logo".getBytes());
        }

        @Override public boolean equals(Object other) { return other instanceof TrimLogo; }
        @Override public int hashCode() { return "trim-logo".hashCode(); }
    }

    private interface Found {
        void use(MediaDetails found);
    }

    private void details(Movie movie, final Found then) {
        if (movie.getTmdbId() <= 0) return;
        api.getMediaDetails(movie.getTmdbId(), movie.getMediaType(), new TmdbApiClient.Callback<MediaDetails>() {
            @Override public void onSuccess(final MediaDetails found) {
                if (found != null) post(new Runnable() {
                    @Override public void run() { then.use(found); }
                });
            }
            @Override public void onError(String error) {
            }
        });
    }

    private void showArt(String url) {
        if (url == null) return;
        // Ask TMDB for a sharp, screen-sized copy.
        Glide.with(this).load(url.replaceFirst("/t/p/w(300|500|780)/", "/t/p/w1280/")).centerCrop().into(backdrop);
    }

    private void showLogo(String imdbId) {
        Glide.with(this).load("https://images.metahub.space/logo/medium/" + imdbId + "/img")
                .override(com.bumptech.glide.request.target.Target.SIZE_ORIGINAL)
                .transform(new TrimLogo())
                .into(new com.bumptech.glide.request.target.ImageViewTarget<android.graphics.drawable.Drawable>(logo) {
                    @Override
                    protected void setResource(android.graphics.drawable.Drawable art) {
                        logo.setImageDrawable(art);
                        if (art == null || art.getIntrinsicWidth() <= 0) return;
                        name.setVisibility(INVISIBLE);
                        // Up to 375 x 82, always resting just above the facts line.
                        int height = Math.min(82, 375 * art.getIntrinsicHeight() / art.getIntrinsicWidth());
                        LayoutParams box = (LayoutParams) logo.getLayoutParams();
                        box.width = dp(375);
                        box.height = dp(height);
                        logo.setLayoutParams(box);
                        logoHeight = height;
                        arrange();
                    }
                });
    }

    private void open(Movie movie) {
        ProviderInfo provider = providers.get(movie.getTmdbId());
        if (provider != null) {
            ServiceCard.open(getContext(), provider);
            return;
        }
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

    private ImageView image(ImageView.ScaleType scale) {
        ImageView view = new ImageView(getContext());
        view.setScaleType(scale);
        return view;
    }

    private TextView label(int size, int color) {
        TextView view = new TextView(getContext());
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * density);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setSingleLine(true);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    private View shade(GradientDrawable.Orientation direction, int... colors) {
        View view = new View(getContext());
        view.setBackground(new GradientDrawable(direction, colors));
        return view;
    }

    private void place(FrameLayout parent, View child, int x, int y, int width, int height) {
        LayoutParams params = new LayoutParams(dp(width), dp(height));
        params.leftMargin = dp(x);
        params.topMargin = dp(y);
        parent.addView(child, params);
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
