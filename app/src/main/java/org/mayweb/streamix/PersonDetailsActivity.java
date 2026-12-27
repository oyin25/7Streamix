package org.mayweb.streamix;

import android.app.ActivityOptions;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

public class PersonDetailsActivity extends AppCompatActivity {

    private View root;
    private View hero;
    private ImageView backButton;
    private ImageView heroBackdrop;
    private ImageView personPortrait;
    private TextView personName;
    private TextView personDepartment;
    private TextView personLife;
    private TextView personPlace;
    private TextView creditsCount;
    private TextView yearsActive;
    private TextView popularityValue;
    private TextView biography;
    private TextView biographyToggle;
    private RecyclerView knownForRecycler;
    private RecyclerView filmographyRecycler;
    private LinearLayout contentPanel;
    private LinearLayout statePanel;
    private TextView stateTitle;
    private TextView stateMessage;
    private TextView retryButton;
    private View progress;
    private TextView tabAll;
    private TextView tabMovies;
    private TextView tabSeries;

    private TmdbApiClient tmdbApi;
    private PersonCreditAdapter knownForAdapter;
    private PersonCreditAdapter filmographyAdapter;

    private final ArrayList<PersonCredit> allCredits = new ArrayList<>();
    private int personId;
    private String initialName = "";
    private String initialProfile = "";
    private boolean biographyExpanded = false;
    private String activeFilter = "all";
    private int personLoadGeneration = 0;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureWindow();
        setContentView(R.layout.person_details);
        bindViews();
        applyInsets();
        readIntent();
        setupRecyclerViews();
        setupClicks();
        tmdbApi = new TmdbApiClient(this);
        showImmediateHero();
        loadPerson();
    }

    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= 21) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            );
        }
    }

    private void bindViews() {
        root = findViewById(R.id.personRoot);
        hero = findViewById(R.id.personHero);
        backButton = findViewById(R.id.personBack);
        heroBackdrop = findViewById(R.id.personHeroBackdrop);
        personPortrait = findViewById(R.id.personPortrait);
        personName = findViewById(R.id.personName);
        personDepartment = findViewById(R.id.personDepartment);
        personLife = findViewById(R.id.personLife);
        personPlace = findViewById(R.id.personPlace);
        creditsCount = findViewById(R.id.personCreditsCount);
        yearsActive = findViewById(R.id.personYearsActive);
        popularityValue = findViewById(R.id.personPopularity);
        biography = findViewById(R.id.personBiography);
        biographyToggle = findViewById(R.id.personBiographyToggle);
        knownForRecycler = findViewById(R.id.personKnownForRecycler);
        filmographyRecycler = findViewById(R.id.personFilmographyRecycler);
        contentPanel = findViewById(R.id.personContentPanel);
        statePanel = findViewById(R.id.personStatePanel);
        stateTitle = findViewById(R.id.personStateTitle);
        stateMessage = findViewById(R.id.personStateMessage);
        retryButton = findViewById(R.id.personRetry);
        progress = findViewById(R.id.personProgress);
        tabAll = findViewById(R.id.personTabAll);
        tabMovies = findViewById(R.id.personTabMovies);
        tabSeries = findViewById(R.id.personTabSeries);
    }

    private void applyInsets() {
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.statusBars()
                            | WindowInsetsCompat.Type.navigationBars()
                            | WindowInsetsCompat.Type.displayCutout()
            );
            view.setPadding(
                    baseLeft,
                    baseTop,
                    baseRight,
                    baseBottom + bars.bottom
            );

            FrameLayout.LayoutParams backLp = (FrameLayout.LayoutParams) backButton.getLayoutParams();
            backLp.topMargin = dp(14) + bars.top;
            backButton.setLayoutParams(backLp);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void readIntent() {
        personId = getIntent().getIntExtra("person_id", 0);
        initialName = clean(getIntent().getStringExtra("person_name"));
        initialProfile = clean(getIntent().getStringExtra("profile_url"));
    }

    private void setupRecyclerViews() {
        knownForRecycler.setLayoutManager(
                new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        );
        knownForRecycler.setHasFixedSize(false);
        knownForRecycler.setItemAnimator(null);

        knownForAdapter = new PersonCreditAdapter(true, this::openCredit);
        knownForRecycler.setAdapter(knownForAdapter);

        int spans = calculateFilmographyColumns();
        filmographyRecycler.setLayoutManager(new GridLayoutManager(this, spans));
        filmographyRecycler.setHasFixedSize(false);
        filmographyRecycler.setItemAnimator(null);
        filmographyRecycler.setNestedScrollingEnabled(false);

        filmographyAdapter = new PersonCreditAdapter(false, this::openCredit);
        filmographyRecycler.setAdapter(filmographyAdapter);
    }

    private int calculateFilmographyColumns() {
        int widthDp = getResources().getConfiguration().screenWidthDp;
        if (isTvDevice()) {
            if (widthDp >= 1700) return 7;
            if (widthDp >= 1200) return 6;
            return 5;
        }
        if (widthDp >= 840) return 5;
        if (widthDp >= 600) return 4;
        return 3;
    }

    private void setupClicks() {
        backButton.setOnClickListener(v -> finishAfterTransition());
        retryButton.setOnClickListener(v -> loadPerson());
        biographyToggle.setOnClickListener(v -> toggleBiography());
        tabAll.setOnClickListener(v -> applyCreditFilter("all"));
        tabMovies.setOnClickListener(v -> applyCreditFilter("movie"));
        tabSeries.setOnClickListener(v -> applyCreditFilter("tv"));
    }

    private void showImmediateHero() {
        if (!isActivityAlive()) return;

        personName.setText(initialName.isEmpty() ? "Loading…" : initialName);
        if (!initialProfile.isEmpty()) {
            loadPortrait(initialProfile);
        }
    }

    private void loadPerson() {
        if (!isActivityAlive()) return;

        if (personId <= 0) {
            showError("Person unavailable", "This cast entry does not contain a valid person ID yet.");
            return;
        }

        final int loadGeneration = ++personLoadGeneration;

        setLoading(true);

        final boolean[] personLoaded = {false};
        final boolean[] creditsLoaded = {false};
        final String[] personError = {""};
        final String[] creditsError = {""};

        tmdbApi.getPersonDetails(personId, new TmdbApiClient.Callback<PersonDetails>() {
            @Override
            public void onSuccess(PersonDetails result) {
                if (!isPersonLoadCurrent(loadGeneration)) return;

                personLoaded[0] = true;
                bindPerson(result);
                maybeFinishLoading(loadGeneration, personLoaded, creditsLoaded, personError, creditsError);
            }

            @Override
            public void onError(String error) {
                if (!isPersonLoadCurrent(loadGeneration)) return;

                personLoaded[0] = true;
                personError[0] = error == null ? "Unable to load person" : error;
                maybeFinishLoading(loadGeneration, personLoaded, creditsLoaded, personError, creditsError);
            }
        });

        tmdbApi.getPersonCredits(personId, new TmdbApiClient.Callback<ArrayList<PersonCredit>>() {
            @Override
            public void onSuccess(ArrayList<PersonCredit> result) {
                if (!isPersonLoadCurrent(loadGeneration)) return;

                creditsLoaded[0] = true;
                bindCredits(result);
                maybeFinishLoading(loadGeneration, personLoaded, creditsLoaded, personError, creditsError);
            }

            @Override
            public void onError(String error) {
                if (!isPersonLoadCurrent(loadGeneration)) return;

                creditsLoaded[0] = true;
                creditsError[0] = error == null ? "Unable to load credits" : error;
                maybeFinishLoading(loadGeneration, personLoaded, creditsLoaded, personError, creditsError);
            }
        });
    }

    private void maybeFinishLoading(
            int loadGeneration,
            boolean[] personLoaded,
            boolean[] creditsLoaded,
            String[] personError,
            String[] creditsError
    ) {
        if (!isPersonLoadCurrent(loadGeneration)) return;
        if (!personLoaded[0] || !creditsLoaded[0]) return;
        setLoading(false);

        if (!personError[0].isEmpty() && !creditsError[0].isEmpty()) {
            showError("Couldn't load this person", "Check your connection and try again.");
            return;
        }

        statePanel.setVisibility(View.GONE);
        contentPanel.setVisibility(View.VISIBLE);
        animateContentIn();
    }

    private void bindPerson(PersonDetails person) {
        if (!isActivityAlive() || person == null) return;

        String name = clean(person.name);
        if (!name.isEmpty()) personName.setText(name);

        String department = clean(person.knownForDepartment);
        personDepartment.setText(department.isEmpty() ? "Film & Television" : department);

        String life = buildLifeText(person.birthday, person.deathday);
        setOptionalText(personLife, life);
        setOptionalText(personPlace, clean(person.placeOfBirth));

        if (!clean(person.profileUrl).isEmpty()) {
            loadPortrait(person.profileUrl);
        }

        String bio = clean(person.biography);
        if (bio.isEmpty()) {
            biography.setText("Biography information is not available yet.");
            biographyToggle.setVisibility(View.GONE);
        } else {
            biography.setText(bio);
            biography.setMaxLines(6);
            biographyToggle.setVisibility(bio.length() > 360 ? View.VISIBLE : View.GONE);
        }

        popularityValue.setText(person.popularity > 0
                ? String.valueOf(Math.round(person.popularity))
                : "—");
    }

    private void loadPortrait(String url) {
        if (!isActivityAlive()) return;

        String safeUrl = clean(url);
        if (safeUrl.isEmpty()) return;

        if (personPortrait != null) {
            Glide.with(personPortrait)
                    .load(safeUrl)
                    .placeholder(R.drawable.cast_placeholder)
                    .error(R.drawable.cast_placeholder)
                    .centerCrop()
                    .into(personPortrait);
        }

        if (heroBackdrop != null) {
            Glide.with(heroBackdrop)
                    .load(safeUrl)
                    .placeholder(R.drawable.cast_placeholder)
                    .error(R.drawable.cast_placeholder)
                    .centerCrop()
                    .into(heroBackdrop);
        }
    }

    private void bindCredits(ArrayList<PersonCredit> result) {
        if (!isActivityAlive()) return;

        allCredits.clear();
        if (result != null) allCredits.addAll(result);

        creditsCount.setText(String.valueOf(allCredits.size()));
        yearsActive.setText(calculateActiveYears(allCredits));

        ArrayList<PersonCredit> knownFor = new ArrayList<>(allCredits);
        Collections.sort(knownFor, (a, b) -> Double.compare(b.popularity, a.popularity));
        if (knownFor.size() > 12) {
            knownFor = new ArrayList<>(knownFor.subList(0, 12));
        }
        knownForAdapter.submit(knownFor);
        knownForRecycler.setVisibility(knownFor.isEmpty() ? View.GONE : View.VISIBLE);

        applyCreditFilter(activeFilter);
    }

    private void applyCreditFilter(String filter) {
        activeFilter = filter == null ? "all" : filter;
        ArrayList<PersonCredit> filtered = new ArrayList<>();

        for (PersonCredit credit : allCredits) {
            if ("all".equals(activeFilter) || activeFilter.equalsIgnoreCase(credit.mediaType)) {
                filtered.add(credit);
            }
        }

        Collections.sort(filtered, new Comparator<PersonCredit>() {
            @Override
            public int compare(PersonCredit a, PersonCredit b) {
                String da = clean(a.releaseDate);
                String db = clean(b.releaseDate);
                return db.compareTo(da);
            }
        });

        filmographyAdapter.submit(filtered);
        updateTabState();
    }

    private void updateTabState() {
        styleTab(tabAll, "all".equals(activeFilter));
        styleTab(tabMovies, "movie".equals(activeFilter));
        styleTab(tabSeries, "tv".equals(activeFilter));
    }

    private void styleTab(TextView view, boolean selected) {
        view.setTextColor(selected ? Color.BLACK : Color.WHITE);
        view.setBackgroundResource(selected
                ? R.drawable.bg_person_tab_selected
                : R.drawable.bg_person_tab_normal);
    }

    private void toggleBiography() {
        biographyExpanded = !biographyExpanded;
        biography.setMaxLines(biographyExpanded ? Integer.MAX_VALUE : 6);
        biographyToggle.setText(biographyExpanded ? "Show less" : "Read more");
    }

    private void openCredit(PersonCredit credit, ImageView sharedPoster) {
        Intent intent = new Intent(this, DetailsActivity.class);
        intent.putExtra("media_id", credit.tmdbId);
        intent.putExtra("tmdb_id", credit.tmdbId);
        intent.putExtra("media_type", credit.mediaType);
        intent.putExtra("title", credit.title);
        intent.putExtra("poster_url", credit.posterUrl);
        intent.putExtra("backdrop_url", credit.backdropUrl);
        intent.putExtra("release_date", credit.releaseDate);

        if (Build.VERSION.SDK_INT >= 21 && sharedPoster != null) {
            try {
                String transition = "credit_" + credit.mediaType + "_" + credit.tmdbId;
                sharedPoster.setTransitionName(transition);
                intent.putExtra("transition_name", transition);
                ActivityOptions options = ActivityOptions.makeSceneTransitionAnimation(
                        this,
                        sharedPoster,
                        transition
                );
                startActivity(intent, options.toBundle());
                return;
            } catch (Exception ignored) {
            }
        }

        startActivity(intent);
    }

    private void setLoading(boolean loading) {
        if (!isActivityAlive()) return;

        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        if (loading) {
            statePanel.setVisibility(View.GONE);
        }
    }

    private void showError(String title, String message) {
        if (!isActivityAlive()) return;

        progress.setVisibility(View.GONE);
        contentPanel.setVisibility(View.GONE);
        statePanel.setVisibility(View.VISIBLE);
        stateTitle.setText(title);
        stateMessage.setText(message);
    }

    private void animateContentIn() {
        if (!isActivityAlive()) return;

        View[] views = new View[]{
                personName,
                personDepartment,
                findViewById(R.id.personStats),
                findViewById(R.id.personKnownForSection),
                findViewById(R.id.personAboutSection),
                findViewById(R.id.personFilmographySection)
        };

        long delay = 20L;
        for (View view : views) {
            view.setAlpha(0f);
            view.setTranslationY(dp(14));
            view.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(delay)
                    .setDuration(300L)
                    .start();
            delay += 45L;
        }
    }

    private String buildLifeText(String birthday, String deathday) {
        String birth = formatDate(birthday);
        String death = formatDate(deathday);
        if (birth.isEmpty() && death.isEmpty()) return "";
        if (death.isEmpty()) return birth;
        if (birth.isEmpty()) return death;
        return birth + "  —  " + death;
    }

    private String calculateActiveYears(ArrayList<PersonCredit> credits) {
        int earliest = Integer.MAX_VALUE;
        int latest = 0;
        for (PersonCredit credit : credits) {
            String date = clean(credit.releaseDate);
            if (date.length() < 4) continue;
            try {
                int year = Integer.parseInt(date.substring(0, 4));
                if (year > 1800 && year < 2200) {
                    earliest = Math.min(earliest, year);
                    latest = Math.max(latest, year);
                }
            } catch (Exception ignored) {
            }
        }
        if (earliest == Integer.MAX_VALUE || latest == 0) return "—";
        return earliest == latest ? String.valueOf(earliest) : earliest + "–" + latest;
    }

    private String formatDate(String date) {
        String clean = clean(date);
        if (clean.length() < 10) return clean;
        try {
            String[] parts = clean.split("-");
            String[] months = {"", "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
            int month = Integer.parseInt(parts[1]);
            return parts[2] + " " + months[month] + " " + parts[0];
        } catch (Exception e) {
            return clean;
        }
    }

    private void setOptionalText(TextView view, String text) {
        if (text == null || text.trim().isEmpty()) {
            view.setVisibility(View.GONE);
        } else {
            view.setVisibility(View.VISIBLE);
            view.setText(text);
        }
    }

    private boolean isTvDevice() {
        int type = getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        return type == Configuration.UI_MODE_TYPE_TELEVISION
                || getResources().getConfiguration().smallestScreenWidthDp >= 720;
    }

    private boolean isActivityAlive() {
        if (isFinishing()) return false;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
                && isDestroyed()) {
            return false;
        }

        return true;
    }

    private boolean isPersonLoadCurrent(int loadGeneration) {
        return isActivityAlive()
                && loadGeneration == personLoadGeneration;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String clean(String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    protected void onDestroy() {
        /*
         * Invalidate callbacks that may already be queued on the main thread.
         * shutdown() stops executor work, but a callback posted just before
         * destruction can still arrive afterward.
         */
        personLoadGeneration++;

        if (tmdbApi != null) {
            tmdbApi.shutdown();
            tmdbApi = null;
        }

        super.onDestroy();
    }
}
