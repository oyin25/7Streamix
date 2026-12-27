package org.mayweb.streamix;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.airbnb.lottie.LottieAnimationView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;

public class SeeAllActivity extends AppCompatActivity {

    // Sketchware-compatible direct view references.
    // Do not use generated ViewBinding classes here because Sketchware does not
    // generate SeeAllBinding for manually replaced layouts.
    private LinearLayout seeAllContent;
    private ImageView btnCloseSeeAll;
    private TextView seeAllEyebrow;
    private TextView seeAllTitle;
    private FrameLayout filterButtonShell;
    private ImageView btnFilter;
    private View filterActiveDot;
    private TextView seeAllSubtitle;
    private TextView seeAllCount;
    private HorizontalScrollView activeFilterScroll;
    private LinearLayout activeFilterChips;
    private RecyclerView seeAllRecyclerView;
    private StreamixWavyProgressBar seeAllProgress;
    private LinearLayout seeAllState;
    private LottieAnimationView seeAllStateLottie;
    private TextView seeAllStateTitle;
    private TextView seeAllStateMessage;
    private TextView seeAllStateAction;
    private View filterScrim;
    private LinearLayout filterPanel;
    private TextView filterClear;
    private ImageView filterClose;
    private ChipGroup mediaTypeGroup;
    private ChipGroup sortGroup;
    private ChipGroup genreGroup;
    private TextView ratingValue;
    private SeekBar ratingSeek;
    private EditText yearFrom;
    private EditText yearTo;
    private EditText languageInput;
    private EditText countryInput;
    private TextView filterSummary;
    private TextView filterApply;
    private TmdbApiClient tmdbApi;
    private StreamixAccountApiClient accountApi;

    private final ArrayList<Movie> items = new ArrayList<>();
    private SeeAllAdapter adapter;
    private GridLayoutManager gridLayoutManager;

    private String categoryKey = "trending_movies";
    private String categoryTitle = "Trending Movies";
    private String countryCode = "";
    private String countryName = "";
    private String countryMediaType = "movie";

    private int currentPage = 0;
    private int discoverTotalPages = Integer.MAX_VALUE;
    private int discoverTotalResults = 0;
    private boolean isLoading = false;
    private boolean hasMore = true;
    private boolean peopleMode = false;
    private boolean watchlistMode = false;
    private final ArrayList<GenreRow> tvRows = new ArrayList<>();
    private final ArrayList<ContinueWatchingItem> tvResume = new ArrayList<>();
    private android.widget.FrameLayout tvList;
    private boolean tvMode = false;
    private boolean filterOpen = false;

    private boolean kidsMode = false;
    private static final int KIDS_SEE_ALL_INITIAL_TARGET = 12;
    private static final int KIDS_SEE_ALL_AUTO_SCAN_MAX_PAGE = 12;
    private int lastFocusedAdapterPosition = RecyclerView.NO_POSITION;

    private final LinkedHashSet<Integer> selectedGenreIds = new LinkedHashSet<>();
    private TmdbApiClient.GenreCatalog genreCatalog = new TmdbApiClient.GenreCatalog();

    private String selectedMediaType = "movie";
    private String selectedSort = "popularity";
    private double selectedMinRating = -1d;
    private int selectedYearFrom = 0;
    private int selectedYearTo = 0;
    private String selectedLanguage = "";
    private String selectedCountry = "";
    private String selectedGenreMode = "or";
    private boolean discoverMode = false;

    private int originalContentPaddingLeft;
    private int originalContentPaddingTop;
    private int originalContentPaddingRight;
    private int originalContentPaddingBottom;

    private int originalFilterPaddingLeft;
    private int originalFilterPaddingTop;
    private int originalFilterPaddingRight;
    private int originalFilterPaddingBottom;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tvMode = isTvDevice();
        setContentView(R.layout.see_all);
        bindViews();

        configureWindow();
        readIntent();
        kidsMode = StreamixSession.isSelectedProfileKids(this);
        setupInsets();
        setupHeader();
        setupRecycler();
        setupFilterPanel();

        tmdbApi = new TmdbApiClient(this);
        accountApi = new StreamixAccountApiClient(this);

        if (!peopleMode && !watchlistMode) {
            loadGenres();
        } else {
            filterButtonShell.setVisibility(View.GONE);
        }

        if (watchlistMode) loadWatchlistItems();
        else loadNextPage();
    }

    private void bindViews() {
        seeAllContent = (LinearLayout) findViewById(R.id.seeAllContent);
        btnCloseSeeAll = (ImageView) findViewById(R.id.btnCloseSeeAll);
        seeAllEyebrow = (TextView) findViewById(R.id.seeAllEyebrow);
        seeAllTitle = (TextView) findViewById(R.id.seeAllTitle);
        filterButtonShell = (FrameLayout) findViewById(R.id.filterButtonShell);
        btnFilter = (ImageView) findViewById(R.id.btnFilter);
        filterActiveDot = findViewById(R.id.filterActiveDot);
        seeAllSubtitle = (TextView) findViewById(R.id.seeAllSubtitle);
        seeAllCount = (TextView) findViewById(R.id.seeAllCount);
        activeFilterScroll = (HorizontalScrollView) findViewById(R.id.activeFilterScroll);
        activeFilterChips = (LinearLayout) findViewById(R.id.activeFilterChips);
        seeAllRecyclerView = (RecyclerView) findViewById(R.id.seeAllRecyclerView);
        seeAllProgress = (StreamixWavyProgressBar) findViewById(R.id.seeAllProgress);
        seeAllState = (LinearLayout) findViewById(R.id.seeAllState);
        seeAllStateLottie = (LottieAnimationView) findViewById(R.id.seeAllStateLottie);
        seeAllStateTitle = (TextView) findViewById(R.id.seeAllStateTitle);
        seeAllStateMessage = (TextView) findViewById(R.id.seeAllStateMessage);
        seeAllStateAction = (TextView) findViewById(R.id.seeAllStateAction);
        filterScrim = findViewById(R.id.filterScrim);
        filterPanel = (LinearLayout) findViewById(R.id.filterPanel);
        filterClear = (TextView) findViewById(R.id.filterClear);
        filterClose = (ImageView) findViewById(R.id.filterClose);
        mediaTypeGroup = (ChipGroup) findViewById(R.id.mediaTypeGroup);
        sortGroup = (ChipGroup) findViewById(R.id.sortGroup);
        genreGroup = (ChipGroup) findViewById(R.id.genreGroup);
        ratingValue = (TextView) findViewById(R.id.ratingValue);
        ratingSeek = (SeekBar) findViewById(R.id.ratingSeek);
        yearFrom = (EditText) findViewById(R.id.yearFrom);
        yearTo = (EditText) findViewById(R.id.yearTo);
        languageInput = (EditText) findViewById(R.id.languageInput);
        countryInput = (EditText) findViewById(R.id.countryInput);
        filterSummary = (TextView) findViewById(R.id.filterSummary);
        filterApply = (TextView) findViewById(R.id.filterApply);
    }

    private void configureWindow() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.BLACK);
        }
        WindowCompat.setDecorFitsSystemWindows(window, false);
    }

    private void readIntent() {
        Intent intent = getIntent();
        if (intent == null) return;

        categoryKey = clean(intent.getStringExtra("category_key"));
        categoryTitle = clean(intent.getStringExtra("category_title"));
        if (categoryKey.isEmpty()) categoryKey = "trending_movies";
        if (categoryTitle.isEmpty()) categoryTitle = "Trending Movies";

        watchlistMode = "watchlist".equalsIgnoreCase(categoryKey)
                || "watchlist".equalsIgnoreCase(clean(intent.getStringExtra("source")));

        peopleMode = "popular_people".equalsIgnoreCase(categoryKey)
                || categoryKey.toLowerCase(Locale.US).contains("people")
                || categoryKey.toLowerCase(Locale.US).contains("person");

        countryCode = clean(intent.getStringExtra("country_code"));
        countryName = clean(intent.getStringExtra("country_name"));
        countryMediaType = clean(intent.getStringExtra("country_media_type"));
        if (countryMediaType.isEmpty()) countryMediaType = "movie";

        selectedMediaType = inferInitialMediaType();
        String initialType = clean(intent.getStringExtra("initial_media_type"));
        if ("movie".equalsIgnoreCase(initialType) || "tv".equalsIgnoreCase(initialType)) {
            selectedMediaType = initialType.toLowerCase(Locale.US);
            discoverMode = true;
        }

        String initialGenres = clean(intent.getStringExtra("initial_genre_ids"));
        if (!initialGenres.isEmpty()) {
            parseGenreIds(initialGenres, selectedGenreIds);
            discoverMode = !selectedGenreIds.isEmpty();
        }

        String initialSort = clean(intent.getStringExtra("initial_sort_by"));
        if (!initialSort.isEmpty()) {
            selectedSort = initialSort.toLowerCase(Locale.US);
            discoverMode = true;
        }

        selectedYearFrom = intent.getIntExtra("initial_year_from", 0);
        selectedYearTo = intent.getIntExtra("initial_year_to", 0);
        if (selectedYearFrom > 0 || selectedYearTo > 0) discoverMode = true;
    }

    private String inferInitialMediaType() {
        String key = categoryKey != null ? categoryKey.toLowerCase(Locale.US) : "";
        if ("country_filter".equals(key)) return "tv".equalsIgnoreCase(countryMediaType) ? "tv" : "movie";
        if (key.contains("tv") || key.contains("series")) return "tv";
        return "movie";
    }

    private void setupInsets() {
        originalContentPaddingLeft = seeAllContent.getPaddingLeft();
        originalContentPaddingTop = seeAllContent.getPaddingTop();
        originalContentPaddingRight = seeAllContent.getPaddingRight();
        originalContentPaddingBottom = seeAllContent.getPaddingBottom();

        originalFilterPaddingLeft = filterPanel.getPaddingLeft();
        originalFilterPaddingTop = filterPanel.getPaddingTop();
        originalFilterPaddingRight = filterPanel.getPaddingRight();
        originalFilterPaddingBottom = filterPanel.getPaddingBottom();

        View root = findViewById(android.R.id.content);

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets statusAndCutout = windowInsets.getInsets(
                    WindowInsetsCompat.Type.statusBars()
                            | WindowInsetsCompat.Type.displayCutout());

            Insets navigation = windowInsets.getInsets(
                    WindowInsetsCompat.Type.navigationBars());

            int leftSafe = Math.max(statusAndCutout.left, navigation.left);
            int rightSafe = Math.max(statusAndCutout.right, navigation.right);

            /*
             * Main See All content respects both the status/cutout area and
             * Android's bottom navigation area. This keeps the poster grid,
             * empty state and footer controls clear of 3-button navigation
             * as well as gesture navigation.
             */
            seeAllContent.setPadding(
                    originalContentPaddingLeft + leftSafe,
                    originalContentPaddingTop + statusAndCutout.top,
                    originalContentPaddingRight + rightSafe,
                    originalContentPaddingBottom + navigation.bottom);

            /*
             * IMPORTANT:
             * filterPanel is a sibling overlay, not a child of seeAllContent.
             * Previously it never received the top inset, which is why the
             * close button could sit inside the status bar. Give the drawer
             * its own safe padding on every edge.
             */
            filterPanel.setPadding(
                    originalFilterPaddingLeft + leftSafe,
                    originalFilterPaddingTop + statusAndCutout.top,
                    originalFilterPaddingRight + rightSafe,
                    originalFilterPaddingBottom + navigation.bottom);

            adaptLayout();
            return windowInsets;
        });

        ViewCompat.requestApplyInsets(root);
    }

    private void setupHeader() {
        seeAllTitle.setText(categoryTitle);
        seeAllEyebrow.setText(watchlistMode ? "YOUR LIBRARY" : peopleMode ? "PEOPLE" : "DISCOVER");
        seeAllSubtitle.setText(buildSubtitle());
        btnCloseSeeAll.setOnClickListener(v -> finish());
        btnFilter.setOnClickListener(v -> openFilters());
        filterScrim.setOnClickListener(v -> closeFilters(true));
        filterClose.setOnClickListener(v -> closeFilters(true));
        filterClear.setOnClickListener(v -> clearFilters(false));
        filterApply.setOnClickListener(v -> applyFiltersFromUi());
    }

    private String buildSubtitle() {
        if (watchlistMode) return "Everything you saved, ready when you are.";
        if (peopleMode) return "Popular people across movies and television.";
        if ("country_filter".equals(categoryKey) && !countryName.isEmpty()) {
            return "Titles connected to " + countryName + ".";
        }
        if (kidsMode) {
            return "Explore more titles available for this Kids profile and refine them with filters.";
        }
        return "Explore more titles and shape the collection with filters.";
    }

    private void setupRecycler() {
        gridLayoutManager = new GridLayoutManager(this, peopleMode ? 4 : 3);
        seeAllRecyclerView.setLayoutManager(gridLayoutManager);
        adapter = new SeeAllAdapter(items, peopleMode, tvMode);
        seeAllRecyclerView.setAdapter(adapter);
        seeAllRecyclerView.setHasFixedSize(false);
        seeAllRecyclerView.setItemViewCacheSize(tvMode ? 30 : 20);
        seeAllRecyclerView.setNestedScrollingEnabled(false);
        seeAllRecyclerView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        seeAllRecyclerView.setItemAnimator(null);

        seeAllRecyclerView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> {
            if (r - l != orr - ol) updateResponsiveGrid();
        });
        seeAllRecyclerView.post(this::updateResponsiveGrid);

        seeAllRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                if (dy <= 0 || isLoading || !hasMore || watchlistMode) return;
                int visible = gridLayoutManager.getChildCount();
                int total = gridLayoutManager.getItemCount();
                int first = gridLayoutManager.findFirstVisibleItemPosition();
                if (visible + first >= total - Math.max(6, gridLayoutManager.getSpanCount() * 2)) {
                    loadNextPage();
                }
            }
        });
    }

    private void adaptLayout() {
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int panelWidth;
        if (tvMode) {
            panelWidth = Math.min(dp(460), Math.round(screenWidth * 0.38f));
        } else {
            panelWidth = Math.min(dp(390), Math.round(screenWidth * 0.90f));
        }
        ViewGroup.LayoutParams params = filterPanel.getLayoutParams();
        params.width = Math.max(dp(tvMode ? 390 : 300), panelWidth);
        filterPanel.setLayoutParams(params);
        updateResponsiveGrid();
    }

    private void updateResponsiveGrid() {
        if (seeAllRecyclerView == null || adapter == null || gridLayoutManager == null) return;
        int available = seeAllRecyclerView.getWidth()
                - seeAllRecyclerView.getPaddingLeft()
                - seeAllRecyclerView.getPaddingRight();
        if (available <= 0) return;

        float density = getResources().getDisplayMetrics().density;
        int minCellDp;
        int maxCellDp;
        if (peopleMode) {
            minCellDp = tvMode ? 150 : 92;
            maxCellDp = tvMode ? 205 : 135;
        } else {
            minCellDp = tvMode ? 175 : 108;
            maxCellDp = tvMode ? 225 : 148;
        }
        int gap = dp(tvMode ? 14 : 8);
        int minCell = Math.round(minCellDp * density);
        int maxCell = Math.round(maxCellDp * density);
        int span = Math.max(2, (available + gap) / (minCell + gap));
        if (tvMode) span = Math.max(4, span);
        if (peopleMode && !tvMode) span = Math.max(3, span);

        int width = Math.max(1, (available - gap * Math.max(0, span - 1)) / span);
        if (width > maxCell) {
            span = Math.max(2, (available + gap) / (maxCell + gap));
            if (tvMode) span = Math.max(4, span);
            width = Math.max(1, (available - gap * Math.max(0, span - 1)) / span);
        }

        if (gridLayoutManager.getSpanCount() != span) gridLayoutManager.setSpanCount(span);
        int posterHeight = peopleMode ? width : Math.round(width * 1.50f);
        adapter.setCardMetrics(width, posterHeight);
    }

    private void setupFilterPanel() {
        createBaseChips();
        ratingSeek.setMax(20);
        ratingSeek.setProgress(0);
        ratingSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (progress <= 0) ratingValue.setText("Any");
                else ratingValue.setText(String.format(Locale.US, "%.1f+", progress / 2f));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        mediaTypeGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds == null || checkedIds.isEmpty()) return;
            Chip chip = group.findViewById(checkedIds.get(0));
            if (chip == null || chip.getTag() == null) return;
            String type = String.valueOf(chip.getTag());
            if (!type.equals(selectedMediaType)) {
                selectedMediaType = type;
                selectedGenreIds.clear();
                renderGenresForSelectedType();
            }
        });
    }

    private void createBaseChips() {
        mediaTypeGroup.removeAllViews();
        sortGroup.removeAllViews();
        addChoiceChip(mediaTypeGroup, "Movies", "movie", "movie".equals(selectedMediaType));
        addChoiceChip(mediaTypeGroup, "Series", "tv", "tv".equals(selectedMediaType));

        addChoiceChip(sortGroup, "Popular", "popularity", "popularity".equals(selectedSort));
        addChoiceChip(sortGroup, "Newest", "newest", "newest".equals(selectedSort));
        addChoiceChip(sortGroup, "Rating", "rating", "rating".equals(selectedSort));
        addChoiceChip(sortGroup, "A–Z", "title", "title".equals(selectedSort));
    }

    private Chip addChoiceChip(ChipGroup group, String text, String tag, boolean checked) {
        Chip chip = createChip(text);
        chip.setTag(tag);
        chip.setCheckable(true);
        chip.setChecked(checked);
        group.addView(chip);
        return chip;
    }

    private Chip createChip(String text) {
        Chip chip = new Chip(this);
        chip.setText(text);
        chip.setTextSize(tvMode ? 13.5f : 12f);
        chip.setCheckable(true);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setCheckedIconVisible(true);
        chip.setCheckedIconTint(ColorStateList.valueOf(Color.parseColor("#11120D")));
        chip.setChipCornerRadius(dp(18));
        chip.setChipMinHeight(dp(tvMode ? 44 : 38));
        chip.setChipStrokeWidth(dp(1));
        chip.setChipBackgroundColor(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Color.parseColor("#D5EA32"), Color.parseColor("#121419")}));
        chip.setChipStrokeColor(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Color.parseColor("#D5EA32"), Color.parseColor("#343840")}));
        chip.setTextColor(new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Color.parseColor("#10110D"), Color.WHITE}));
        chip.setRippleColor(ColorStateList.valueOf(Color.parseColor("#33D5EA32")));
        return chip;
    }

    private void loadGenres() {
        if (tmdbApi == null) return;
        tmdbApi.getGenres("", new TmdbApiClient.Callback<TmdbApiClient.GenreCatalog>() {
            @Override
            public void onSuccess(TmdbApiClient.GenreCatalog result) {
                if (isFinishing()) return;
                genreCatalog = result != null ? result : new TmdbApiClient.GenreCatalog();
                renderGenresForSelectedType();
            }

            @Override
            public void onError(String error) {
                if (isFinishing()) return;
                filterSummary.setText("Genres are temporarily unavailable. Other filters still work.");
            }
        });
    }

    private void renderGenresForSelectedType() {
        genreGroup.removeAllViews();
        ArrayList<TmdbApiClient.GenreOption> genres = genreCatalog.forMediaType(selectedMediaType);
        for (TmdbApiClient.GenreOption genre : genres) {
            Chip chip = createChip(genre.name);
            chip.setTag(genre.id);
            chip.setChecked(selectedGenreIds.contains(genre.id));
            genreGroup.addView(chip);
        }
    }

    private void openFilters() {
        if (peopleMode || watchlistMode || filterOpen) return;
        lastFocusedAdapterPosition = gridLayoutManager.findFirstCompletelyVisibleItemPosition();
        syncUiFromAppliedFilters();
        filterOpen = true;
        filterScrim.setVisibility(View.VISIBLE);
        filterPanel.setVisibility(View.VISIBLE);
        filterScrim.setAlpha(0f);
        filterPanel.setTranslationX(filterPanel.getWidth() > 0 ? filterPanel.getWidth() : dp(380));
        filterPanel.setAlpha(0.96f);
        filterScrim.animate().alpha(1f).setDuration(180L).start();
        filterPanel.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(260L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (tvMode) {
                        View first = mediaTypeGroup.getChildCount() > 0 ? mediaTypeGroup.getChildAt(0) : filterApply;
                        first.requestFocus();
                    }
                })
                .start();
        seeAllContent.animate().scaleX(0.988f).scaleY(0.988f).alpha(0.74f).setDuration(220L).start();
    }

    private void closeFilters(boolean restoreFocus) {
        if (!filterOpen) return;
        filterOpen = false;
        filterScrim.animate().alpha(0f).setDuration(160L).withEndAction(() -> filterScrim.setVisibility(View.GONE)).start();
        filterPanel.animate()
                .translationX(filterPanel.getWidth())
                .alpha(0.96f)
                .setDuration(210L)
                .withEndAction(() -> filterPanel.setVisibility(View.GONE))
                .start();
        seeAllContent.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220L).start();
        if (restoreFocus && tvMode) restoreGridFocus();
    }

    private void restoreGridFocus() {
        seeAllRecyclerView.postDelayed(() -> {
            int position = lastFocusedAdapterPosition >= 0 ? lastFocusedAdapterPosition : 0;
            RecyclerView.ViewHolder holder = seeAllRecyclerView.findViewHolderForAdapterPosition(position);
            if (holder != null) holder.itemView.requestFocus();
            else btnFilter.requestFocus();
        }, 120L);
    }

    private void syncUiFromAppliedFilters() {
        checkChipByTag(mediaTypeGroup, selectedMediaType);
        checkChipByTag(sortGroup, selectedSort);
        renderGenresForSelectedType();
        ratingSeek.setProgress(selectedMinRating < 0 ? 0 : Math.round((float) selectedMinRating * 2f));
        yearFrom.setText(selectedYearFrom > 0 ? String.valueOf(selectedYearFrom) : "");
        yearTo.setText(selectedYearTo > 0 ? String.valueOf(selectedYearTo) : "");
        languageInput.setText(selectedLanguage);
        countryInput.setText(selectedCountry);
    }

    private void checkChipByTag(ChipGroup group, String tag) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (!(child instanceof Chip)) continue;
            Chip chip = (Chip) child;
            chip.setChecked(tag.equals(String.valueOf(chip.getTag())));
        }
    }

    private void applyFiltersFromUi() {
        String mediaType = checkedTag(mediaTypeGroup, selectedMediaType);
        String sort = checkedTag(sortGroup, "popularity");
        LinkedHashSet<Integer> genres = new LinkedHashSet<>();
        for (int i = 0; i < genreGroup.getChildCount(); i++) {
            View child = genreGroup.getChildAt(i);
            if (child instanceof Chip && ((Chip) child).isChecked() && child.getTag() instanceof Integer) {
                genres.add((Integer) child.getTag());
            }
        }

        int from = parseYear(yearFrom, "From year");
        if (from == -1) return;
        int to = parseYear(yearTo, "To year");
        if (to == -1) return;
        if (from > 0 && to > 0 && from > to) {
            yearFrom.setError("Must be before To year");
            yearFrom.requestFocus();
            return;
        }

        selectedMediaType = mediaType;
        selectedSort = sort;
        selectedGenreIds.clear();
        selectedGenreIds.addAll(genres);
        int progress = ratingSeek.getProgress();
        selectedMinRating = progress <= 0 ? -1d : progress / 2d;
        selectedYearFrom = from;
        selectedYearTo = to;
        selectedLanguage = clean(languageInput.getText().toString()).toLowerCase(Locale.US);
        selectedCountry = clean(countryInput.getText().toString()).toUpperCase(Locale.US);

        if (!selectedLanguage.isEmpty() && !selectedLanguage.matches("^[a-zA-Z]{2,8}([_-][a-zA-Z]{2,8})?$")) {
            languageInput.setError("Use a language code such as en");
            languageInput.requestFocus();
            return;
        }
        if (!selectedCountry.isEmpty() && !selectedCountry.matches("^[A-Z]{2}$")) {
            countryInput.setError("Use a 2-letter country code such as NG");
            countryInput.requestFocus();
            return;
        }

        discoverMode = hasActiveDiscoverFilters();
        closeFilters(false);
        resetAndReload();
    }

    private int parseYear(EditText input, String label) {
        String text = clean(input.getText().toString());
        if (text.isEmpty()) return 0;
        try {
            int value = Integer.parseInt(text);
            int maxYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 15;
            if (value < 1870 || value > maxYear) {
                input.setError(label + " must be between 1870 and " + maxYear);
                return -1;
            }
            return value;
        } catch (Exception e) {
            input.setError("Enter a valid year");
            return -1;
        }
    }

    private String checkedTag(ChipGroup group, String fallback) {
        int id = group.getCheckedChipId();
        if (id == View.NO_ID) return fallback;
        Chip chip = group.findViewById(id);
        return chip != null && chip.getTag() != null ? String.valueOf(chip.getTag()) : fallback;
    }

    private void clearFilters(boolean reloadNow) {
        selectedMediaType = inferInitialMediaType();
        selectedSort = "popularity";
        selectedGenreIds.clear();
        selectedMinRating = -1d;
        selectedYearFrom = 0;
        selectedYearTo = 0;
        selectedLanguage = "";
        selectedCountry = "";
        selectedGenreMode = "or";
        discoverMode = false;
        syncUiFromAppliedFilters();
        updateFilterDecoration();
        if (reloadNow) resetAndReload();
    }

    private boolean hasActiveDiscoverFilters() {
        if (!selectedGenreIds.isEmpty()) return true;
        if (!"popularity".equals(selectedSort)) return true;
        if (selectedMinRating >= 0d) return true;
        if (selectedYearFrom > 0 || selectedYearTo > 0) return true;
        if (!selectedLanguage.isEmpty() || !selectedCountry.isEmpty()) return true;
        return !selectedMediaType.equals(inferInitialMediaType());
    }

    private void resetAndReload() {
        currentPage = 0;
        discoverTotalPages = Integer.MAX_VALUE;
        discoverTotalResults = 0;
        hasMore = true;
        items.clear();
        adapter.notifyDataSetChanged();
        hideState();
        updateFilterDecoration();
        loadNextPage();
    }

    private void updateFilterDecoration() {
        boolean active = discoverMode || hasActiveDiscoverFilters();
        filterActiveDot.setVisibility(active ? View.VISIBLE : View.GONE);
        activeFilterChips.removeAllViews();
        if (!active) {
            activeFilterScroll.setVisibility(View.GONE);
            return;
        }

        addActiveSummaryChip("tv".equals(selectedMediaType) ? "Series" : "Movies");
        if (!"popularity".equals(selectedSort)) addActiveSummaryChip(friendlySort(selectedSort));
        if (!selectedGenreIds.isEmpty()) addActiveSummaryChip(selectedGenreIds.size() + (selectedGenreIds.size() == 1 ? " genre" : " genres"));
        if (selectedMinRating >= 0d) addActiveSummaryChip(String.format(Locale.US, "★ %.1f+", selectedMinRating));
        if (selectedYearFrom > 0 || selectedYearTo > 0) {
            addActiveSummaryChip((selectedYearFrom > 0 ? selectedYearFrom : "Any") + "–" + (selectedYearTo > 0 ? selectedYearTo : "Now"));
        }
        if (!selectedLanguage.isEmpty()) addActiveSummaryChip(selectedLanguage.toUpperCase(Locale.US));
        if (!selectedCountry.isEmpty()) addActiveSummaryChip(selectedCountry);
        activeFilterScroll.setVisibility(View.VISIBLE);
    }

    private void addActiveSummaryChip(String text) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextColor(Color.parseColor("#D5EA32"));
        chip.setTextSize(11f);
        chip.setGravity(android.view.Gravity.CENTER);
        chip.setPadding(dp(12), dp(6), dp(12), dp(6));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Color.parseColor("#171A12"));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.parseColor("#5AD5EA32"));
        chip.setBackground(bg);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        lp.setMarginEnd(dp(7));
        activeFilterChips.addView(chip, lp);
    }

    private String friendlySort(String sort) {
        if ("newest".equals(sort)) return "Newest";
        if ("rating".equals(sort)) return "Top rated";
        if ("title".equals(sort)) return "A–Z";
        if ("oldest".equals(sort)) return "Oldest";
        return "Popular";
    }

    private void loadNextPage() {
        if (isLoading || !hasMore || watchlistMode) return;

        isLoading = true;
        final int requestedPage = currentPage + 1;
        showLoading(items.isEmpty());

        if (discoverMode || hasActiveDiscoverFilters()) {
            TmdbApiClient.DiscoverQuery query = buildDiscoverQuery(requestedPage);

            tmdbApi.getDiscover(
                    query,
                    new TmdbApiClient.Callback<TmdbApiClient.DiscoverResult>() {
                        @Override
                        public void onSuccess(TmdbApiClient.DiscoverResult result) {
                            if (isFinishing()) return;

                            isLoading = false;
                            hideLoading();

                            if (result == null) {
                                handleKidsSparseOrEmptyPage(requestedPage, false);
                                return;
                            }

                            currentPage = result.page > 0 ? result.page : requestedPage;
                            discoverTotalPages = Math.max(1, result.totalPages);
                            discoverTotalResults = Math.max(0, result.totalResults);
                            appendResultsUnique(result.results);
                            hasMore = currentPage < discoverTotalPages;
                            updateCount();
                            maybeAutoFillKidsSeeAll();
                        }

                        @Override
                        public void onError(String error) {
                            handlePageError(error, requestedPage);
                        }
                    });
            return;
        }

        requestNormalPage(
                requestedPage,
                new TmdbApiClient.Callback<ArrayList<Movie>>() {
                    @Override
                    public void onSuccess(ArrayList<Movie> result) {
                        if (isFinishing()) return;

                        isLoading = false;
                        hideLoading();
                        currentPage = requestedPage;

                        if (result == null || result.isEmpty()) {
                            handleKidsSparseOrEmptyPage(requestedPage, true);
                            return;
                        }

                        appendResultsUnique(result);
                        updateCount();
                        hasMore = true;
                        maybeAutoFillKidsSeeAll();
                    }

                    @Override
                    public void onError(String error) {
                        handlePageError(error, requestedPage);
                    }
                });
    }

    private void maybeAutoFillKidsSeeAll() {
        if (
                !kidsMode
                || watchlistMode
                || isLoading
                || !hasMore
                || items.size() >= KIDS_SEE_ALL_INITIAL_TARGET
                || currentPage >= KIDS_SEE_ALL_AUTO_SCAN_MAX_PAGE
        ) {
            return;
        }

        seeAllRecyclerView.post(
                new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing()) {
                            loadNextPage();
                        }
                    }
                });
    }

    private void handleKidsSparseOrEmptyPage(int requestedPage, boolean categoryMode) {
        currentPage = requestedPage;

        if (
                kidsMode
                && requestedPage < KIDS_SEE_ALL_AUTO_SCAN_MAX_PAGE
                && items.size() < KIDS_SEE_ALL_INITIAL_TARGET
        ) {
            hasMore = true;
            seeAllRecyclerView.post(
                    new Runnable() {
                        @Override
                        public void run() {
                            if (!isFinishing()) {
                                loadNextPage();
                            }
                        }
                    });
            return;
        }

        if (!categoryMode) {
            hasMore = currentPage < discoverTotalPages;
        } else {
            hasMore = false;
        }

        if (items.isEmpty()) {
            showEmptyState();
        } else {
            hideState();
            updateCount();
        }
    }

    private void appendResultsUnique(ArrayList<Movie> result) {
        if (result == null || result.isEmpty()) return;

        java.util.HashSet<String> existing = new java.util.HashSet<>();
        for (Movie item : items) {
            if (item != null) existing.add(seeAllMediaKey(item));
        }

        ArrayList<Movie> additions = new ArrayList<>();
        for (Movie item : result) {
            if (item == null) continue;
            String key = seeAllMediaKey(item);
            if (key.isEmpty() || !existing.add(key)) continue;
            additions.add(item);
        }

        if (additions.isEmpty()) return;

        hideState();
        int start = items.size();
        items.addAll(additions);
        adapter.notifyItemRangeInserted(start, additions.size());
    }

    private String seeAllMediaKey(Movie movie) {
        if (movie == null || movie.getTmdbId() <= 0) return "";
        String type = movie.getMediaType();
        if (type == null || type.trim().isEmpty()) type = "movie";
        return type.trim().toLowerCase(Locale.US) + ":" + movie.getTmdbId();
    }

    private TmdbApiClient.DiscoverQuery buildDiscoverQuery(int page) {
        TmdbApiClient.DiscoverQuery q = new TmdbApiClient.DiscoverQuery();
        q.mediaType = selectedMediaType;
        q.page = page;
        q.sortBy = selectedSort;
        q.genreIds = joinGenreIds();
        q.genreMode = selectedGenreMode;
        q.releaseYearFrom = selectedYearFrom;
        q.releaseYearTo = selectedYearTo;
        q.voteAverageGte = selectedMinRating;
        q.language = selectedLanguage;
        q.country = selectedCountry;
        q.includeAdult = Boolean.FALSE;
        return q;
    }

    private String joinGenreIds() {
        StringBuilder sb = new StringBuilder();
        for (Integer id : selectedGenreIds) {
            if (id == null || id <= 0) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        return sb.toString();
    }

    private void requestNormalPage(int page, TmdbApiClient.Callback<ArrayList<Movie>> callback) {
        if ("country_filter".equals(categoryKey)) {
            tmdbApi.getPagedCountry(countryMediaType, countryCode, page, callback);
        } else {
            tmdbApi.getPagedCategory(categoryKey, page, callback);
        }
    }

    private void appendResults(ArrayList<Movie> result) {
        if (result == null || result.isEmpty()) {
            if (items.isEmpty()) showEmptyState();
            return;
        }
        hideState();
        int start = items.size();
        items.addAll(result);
        adapter.notifyItemRangeInserted(start, result.size());
    }

    private void handleEmptyPage(int requestedPage) {
        isLoading = false;
        hideLoading();
        currentPage = requestedPage;
        hasMore = false;
        if (items.isEmpty()) showEmptyState();
    }

    private void handlePageError(String error, int requestedPage) {
        isLoading = false;
        hideLoading();
        if (items.isEmpty()) showErrorState(error);
        else Toast.makeText(this, cleanError(error), Toast.LENGTH_SHORT).show();
    }

    private void loadWatchlistItems() {
        if (isLoading) return;
        if (!StreamixSession.isLoggedIn(this)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        if (StreamixSession.isSelectedProfilePinProtected(this)
                && !StreamixProfileAccess.hasActiveToken(StreamixSession.getSelectedProfileId(this))) {
            hideTvWatchlist();
            ensureWatchlistProfileAccess();
            return;
        }

        isLoading = true;
        hasMore = false;
        showLoading(items.isEmpty());
        accountApi.getWatchlist(new StreamixAccountApiClient.Callback<ArrayList<Movie>>() {
            @Override
            public void onSuccess(ArrayList<Movie> result) {
                if (isFinishing()) return;
                isLoading = false;
                hideLoading();
                items.clear();
                if (result != null) items.addAll(result);
                adapter.notifyDataSetChanged();
                updateCount();
                if (items.isEmpty()) showWatchlistEmptyState();
                else hideState();
                showTvWatchlist();
            }

            @Override
            public void onError(String error) {
                if (isFinishing()) return;
                isLoading = false;
                hideLoading();
                hideTvWatchlist();
                if (StreamixProfileUnlockCoordinator.isProfileLockedError(error)) {
                    recoverWatchlistProfileAccess();
                    return;
                }
                showErrorState(StreamixProfileUnlockCoordinator.friendlyContentError(error));
            }
        });
    }

    private void ensureWatchlistProfileAccess() {
        StreamixProfileUnlockCoordinator.ensureSelectedProfileAccess(this,
                new StreamixProfileUnlockCoordinator.Callback() {
                    @Override public void onGranted() { if (!isFinishing()) loadWatchlistItems(); }
                    @Override public void onCancelled() { if (!isFinishing()) showWatchlistLockedState(); }
                    @Override public void onError(String message) {
                        if (!isFinishing()) showState(R.raw.sx_error_connection, "Unable to unlock profile",
                                message != null && !message.trim().isEmpty() ? message : "Unlock this profile to view your watchlist.",
                                "Unlock", SeeAllActivity.this::ensureWatchlistProfileAccess);
                    }
                });
    }

    /** TV: the saved titles in the same layout as Home. Loading, PIN and empty states stay as before. */
    private void showTvWatchlist() {
        if (!getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) return;
        if (items.isEmpty()) {
            hideTvWatchlist();
            return;
        }
        ArrayList<Movie> movies = new ArrayList<>();
        ArrayList<Movie> series = new ArrayList<>();
        for (Movie movie : items) {
            if ("tv".equalsIgnoreCase(movie.getMediaType())) series.add(movie);
            else movies.add(movie);
        }
        tvRows.clear();
        if (!movies.isEmpty()) tvRows.add(new GenreRow("My Movies", movies));
        if (!series.isEmpty()) tvRows.add(new GenreRow("My TV Shows", series));
        tvResume.clear();
        tvResume.addAll(ContinueWatchingStore.load(this));
        if (tvList != null) return; // the list notices its rows changed

        // Always start from the live list, never a saved copy that may hold removed titles.
        getSharedPreferences("tv_rows", MODE_PRIVATE).edit()
                .remove("watchlist_" + StreamixSession.getSelectedProfileId(this)).apply();
        float unit = TvCatalogView.unit(this);
        tvList = new android.widget.FrameLayout(this);
        final TvCatalogView catalog = new TvCatalogView(this, tvRows, tvResume, "watchlist");
        tvList.addView(catalog, -1, -1);

        TextView title = new TextView(this);
        title.setText("My Watchlist");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 13 * unit);
        title.setPadding(Math.round(14 * unit), Math.round(6 * unit), Math.round(14 * unit), Math.round(6 * unit));
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setColor(0xCC141418);
        pill.setCornerRadius(18 * unit);
        title.setBackground(pill);
        android.widget.FrameLayout.LayoutParams at = new android.widget.FrameLayout.LayoutParams(-2, -2);
        at.setMargins(Math.round(48 * unit), Math.round(26 * unit), 0, 0);
        tvList.addView(title, at);

        seeAllContent.setVisibility(View.GONE);
        addContentView(tvList, new android.view.ViewGroup.LayoutParams(-1, -1));
        catalog.post(new Runnable() {
            @Override public void run() { catalog.requestFocus(); }
        });
    }

    private void hideTvWatchlist() {
        if (tvList == null) return;
        ((android.view.ViewGroup) tvList.getParent()).removeView(tvList);
        tvList = null;
        seeAllContent.setVisibility(View.VISIBLE);
    }

    private void recoverWatchlistProfileAccess() {
        StreamixProfileUnlockCoordinator.recoverSelectedProfileAccess(this,
                new StreamixProfileUnlockCoordinator.Callback() {
                    @Override public void onGranted() { if (!isFinishing()) loadWatchlistItems(); }
                    @Override public void onCancelled() { if (!isFinishing()) showWatchlistLockedState(); }
                    @Override public void onError(String message) {
                        if (!isFinishing()) showState(R.raw.sx_error_connection, "Unable to unlock profile",
                                message != null && !message.trim().isEmpty() ? message : "Unlock this profile to view your watchlist.",
                                "Unlock", SeeAllActivity.this::ensureWatchlistProfileAccess);
                    }
                });
    }

    private void showWatchlistLockedState() {
        showState(R.raw.sx_error_connection, "Locked profile",
                "Unlock this profile to view your watchlist.", "Unlock", this::ensureWatchlistProfileAccess);
    }

    private void showLoading(boolean fullScreen) {
        if (fullScreen) {
            hideState();
            seeAllProgress.setVisibility(View.VISIBLE);
        }
    }

    private void hideLoading() {
        seeAllProgress.setVisibility(View.GONE);
    }

    private void updateCount() {
        int count = discoverTotalResults > 0 ? discoverTotalResults : items.size();
        if (count <= 0) {
            seeAllCount.setVisibility(View.GONE);
            return;
        }
        seeAllCount.setText(count + (count == 1 ? " title" : " titles"));
        seeAllCount.setVisibility(View.VISIBLE);
        filterSummary.setText(discoverTotalResults > 0 ? discoverTotalResults + " results" : "");
    }

    private void showEmptyState() {
        boolean filtered = discoverMode || hasActiveDiscoverFilters();
        showState(
                filtered ? R.raw.sx_empty_filter : R.raw.sx_empty_catalog,
                filtered ? "Nothing matches yet" : "Nothing here yet",
                filtered
                        ? "Try widening the year range or removing one of your selected genres."
                        : "This collection does not have anything to show right now.",
                filtered ? "Reset filters" : "Try again",
                filtered ? () -> clearFilters(true) : this::resetAndReload);
    }

    private void showWatchlistEmptyState() {
        showState(
                R.raw.sx_empty_catalog,
                "Your list is waiting",
                "Save movies and series you want to come back to. They’ll appear right here.",
                "Discover",
                this::finish);
    }

    private void showErrorState(String error) {
        showState(
                R.raw.sx_error_connection,
                "We couldn’t load this",
                cleanError(error),
                "Try again",
                () -> {
                    if (watchlistMode) loadWatchlistItems();
                    else resetAndReload();
                });
    }

    private void showState(int animationRes, String title, String message, String action, Runnable onAction) {
        seeAllRecyclerView.setVisibility(View.GONE);
        seeAllState.setVisibility(View.VISIBLE);
        seeAllStateTitle.setText(title);
        seeAllStateMessage.setText(message);
        seeAllStateAction.setText(action);
        seeAllStateAction.setOnClickListener(v -> onAction.run());
        seeAllStateLottie.setAnimation(animationRes);
        seeAllStateLottie.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        seeAllStateLottie.playAnimation();
        if (tvMode) seeAllStateAction.requestFocus();
    }

    private void hideState() {
        seeAllState.setVisibility(View.GONE);
        seeAllRecyclerView.setVisibility(View.VISIBLE);
        seeAllStateLottie.cancelAnimation();
    }

    private String cleanError(String error) {
        String value = clean(error);
        if (value.isEmpty()) return "Check your connection and try again.";
        return StreamixProfileUnlockCoordinator.friendlyContentError(value);
    }

    private void parseGenreIds(String csv, LinkedHashSet<Integer> output) {
        if (csv == null || output == null) return;
        String[] parts = csv.split(",");
        for (String part : parts) {
            try {
                int id = Integer.parseInt(part.trim());
                if (id > 0) output.add(id);
            } catch (Exception ignored) {}
        }
    }

    private String clean(String value) {
        if (value == null) return "";
        String clean = value.trim();
        return "null".equalsIgnoreCase(clean) ? "" : clean;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private boolean isTvDevice() {
        int type = getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        return type == Configuration.UI_MODE_TYPE_TELEVISION;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (watchlistMode && accountApi != null && !isLoading) loadWatchlistItems();
    }

    @Override
    public void onBackPressed() {
        if (filterOpen) {
            closeFilters(true);
            return;
        }
        super.onBackPressed();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (filterOpen && event != null && event.getAction() == KeyEvent.ACTION_DOWN
                && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            closeFilters(true);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onDestroy() {
        if (tmdbApi != null) tmdbApi.shutdown();
        if (accountApi != null) accountApi.shutdown();
        super.onDestroy();
    }
}
