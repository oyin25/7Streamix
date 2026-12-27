package org.mayweb.streamix;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ArgbEvaluator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.app.UiModeManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.graphics.Paint;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public class ChooseProfileActivity extends AppCompatActivity {

  public static final String EXTRA_RETURN_RESULT_ONLY = "return_profile_result_only";

  public static final String EXTRA_PROFILE_CHANGED = "profile_changed";

  public static final String EXTRA_PROFILE_ID = "selected_profile_id";

  public static final String EXTRA_PROFILE_PORTAL_HANDOFF = "profile_portal_handoff";

  public static final String EXTRA_PROFILE_PORTAL_START_SIZE = "profile_portal_start_size";

  private static Bitmap pendingProfilePortalHandoffBitmap;

  public static synchronized Bitmap consumeProfilePortalHandoffBitmap() {
    Bitmap bitmap = pendingProfilePortalHandoffBitmap;
    pendingProfilePortalHandoffBitmap = null;
    return bitmap;
  }

  private static final int MAX_ACTIVE_PROFILES = 5;

  /*
   * Profile hero carousel.
   *
   * The profile screen deliberately uses a slower cadence than Home:
   * users are choosing an identity, so the art should feel alive without
   * behaving like an advertisement carousel.
   */
  private static final int PROFILE_HERO_LIMIT = 5;

  private static final long HERO_SCENE_MS = 9000L;

  private static final long HERO_CROSSFADE_MS = 1250L;

  private static final long HERO_TEXT_FADE_MS = 320L;

  /* Resilience: the hero is decorative, so it retries quietly instead of failing silently. */
  private static final int HERO_TRENDING_MAX_RETRIES = 4;

  private static final long HERO_TRENDING_RETRY_MS = 1500L;

  private static final long HERO_IMAGE_RETRY_MS = 1200L;

  /* Glide's default network timeout is 2.5s, far too short for mobile data. */
  private static final int HERO_IMAGE_TIMEOUT_MS = 20000;

  private RecyclerView rvProfiles;
  private TextView chooseTitle;

  private StreamixProfileChooserAdapter adapter;

  private StreamixAccountApiClient accountApi;
  private TmdbApiClient tmdbApi;

  /*
   * Optional cinematic views.  They are looked up with findViewById so a
   * separate TV layout can omit the second layer and still keep profile
   * selection functional.
   */
  private ImageView heroImageFront;
  private ImageView heroImageBack;
  private TextView heroEyebrow;
  private TextView heroHeadline;
  private View heroBlend;
  private View profilePageRoot;
  private View profileBodySurface;
  private View profileScrollRoot;

  /*
   * Mobile "dome" layout (choose_profile.xml). All of these stay null on the TV layout, which
   * therefore keeps its original flat-surface behaviour untouched.
   */
  private View profileDomeSheet;
  private StreamixProfileDomeDrawable profileDome;
  private GradientDrawable heroBlendDrawable;

  /* Rank of each hero inside its own media type's trending order (parallel to profileHeroItems). */
  private final ArrayList<Integer> profileHeroRanks = new ArrayList<>();

  private static final int HERO_BLEND_STOPS = 12;

  /*
   * Shared mobile + TV profile loading state.
   * Created from Java so the phone and TV layouts can keep their own
   * composition while using the exact same retry behavior.
   */
  private LinearLayout profileLoadState;
  private StreamixMaterial3Loader profileLoadingIndicator;
  private TextView profileLoadMessage;
  private TextView profileRetryButton;
  private LinearLayout profileDownloadsButton;
  private ImageView profileDownloadsIcon;
  private TextView profileDownloadsLabel;

  private final ArrayList<Movie> profileHeroItems = new ArrayList<>();

  private final Handler profileHeroHandler = new Handler(Looper.getMainLooper());

  private Runnable profileHeroSwapRunnable;

  private boolean heroFrontIsCurrent = true;
  private boolean profileHeroStarted = false;
  private boolean heroTrendingLoading = false;
  private boolean heroSceneShown = false;
  private int heroTrendingRetry = 0;
  private int heroImageFailures = 0;
  private boolean activityResumed = false;

  private int profileHeroIndex = -1;
  private int profileHeroLoadToken = 0;

  private int currentAdaptiveColor = Color.rgb(12, 13, 15);

  private ValueAnimator adaptiveColorAnimator;

  private final ArrayList<Profile> realProfiles = new ArrayList<>();

  private final ArrayList<Profile> displayItems = new ArrayList<>();

  private boolean loadingProfiles = false;
  private boolean returnResultOnly = false;
  private boolean tvDevice = false;
  private Dialog createProfileDialog;
  private Dialog editProfileDialog;
  private Dialog deleteProfileDialog;

  // ============================================================
  // STREAMIX PROFILE PORTAL
  // ============================================================
  private FrameLayout profilePortalOverlay;
  private ImageView profilePortalAvatar;
  private View profilePortalSource;
  private View profilePortalScrim;
  private AnimatorSet profilePortalAnimator;
  private boolean profilePortalRunning = false;
  private float profilePortalSourceX = 0f;
  private float profilePortalSourceY = 0f;
  private int profilePortalSourceWidth = 0;
  private int profilePortalSourceHeight = 0;
  private Bitmap profilePortalBitmap;
  private boolean profilePortalMainHandoffPending = false;
  private int profilePortalMainStartSize = 0;

  @Override
  protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);

    /*
     * A normal Back/gesture exit from the chooser is a cancellation.
     * Only selectProfile() is allowed to change this to RESULT_OK.
     *
     * This prevents ProfileActivity from interpreting a plain Back action
     * as a profile switch and returning to Home.
     */
    setResult(RESULT_CANCELED);

    tvDevice = isTvDevice();
    setContentView(tvDevice ? R.layout.choose_profile_tv : R.layout.choose_profile);

    setupSystemBars();

    if (!StreamixSession.isLoggedIn(this)) {
      Intent loginIntent = new Intent(this, LoginActivity.class);

      loginIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);

      startActivity(loginIntent);

      finish();
      return;
    }

    /*
     * If this chooser was launched for a result, never launch MainActivity
     * ourselves. The caller owns the navigation transition. This makes the
     * behavior safe even if an older caller forgot to include
     * EXTRA_RETURN_RESULT_ONLY and prevents the "Main opens twice" effect.
     */
    boolean requestedResultOnly =
        getIntent() != null && getIntent().getBooleanExtra(EXTRA_RETURN_RESULT_ONLY, false);

    returnResultOnly = requestedResultOnly || getCallingActivity() != null;

    rvProfiles = findViewById(R.id.rv_profiles);

    chooseTitle = findViewById(R.id.txt_choose_title);

    heroImageFront = findViewById(R.id.img_hero_art);

    heroImageBack = findViewById(R.id.img_hero_art_next);

    heroEyebrow = findViewById(R.id.txt_hero_eyebrow);

    heroHeadline = findViewById(R.id.txt_hero_headline);

    heroBlend = findViewById(R.id.profile_hero_blend);

    profilePageRoot = findViewById(R.id.profile_page_root);

    profileBodySurface = findViewById(R.id.profile_body_surface);

    profileScrollRoot = findViewById(R.id.profile_scroll_root);

    profileDomeSheet = findViewById(R.id.profile_dome_sheet);

    if (!tvDevice && profileDomeSheet != null) {
      profileDome = new StreamixProfileDomeDrawable(this);
      profileDomeSheet.setBackground(profileDome);
      currentAdaptiveColor = StreamixProfilePalette.DEFAULT_SKY;
      applyProfileSurfaceColor(currentAdaptiveColor);
    }

    setupProfileLoadState();
    StreamixProfileUi.applyTypeface(findViewById(R.id.sx_profile_foreground));
    StreamixProfileUi.applyInsets(findViewById(R.id.sx_profile_foreground), tvDevice);
    View backButton = findViewById(R.id.sx_profile_back);
    backButton.setVisibility(returnResultOnly ? View.VISIBLE : View.GONE);
    backButton.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            onBackPressed();
          }
        });

    accountApi = new StreamixAccountApiClient(this);

    tmdbApi = new TmdbApiClient(this);

    setupProfileGrid();
    loadProfiles(false);
    loadCinematicProfileHeroes();
  }

  private void setupProfileGrid() {
    if (tvDevice) {
      rvProfiles.setLayoutManager(
          new androidx.recyclerview.widget.LinearLayoutManager(
              this, androidx.recyclerview.widget.LinearLayoutManager.HORIZONTAL, false));
    } else {
      rvProfiles.setLayoutManager(new GridLayoutManager(this, 2));
    }
    adapter =
        new StreamixProfileChooserAdapter(
            displayItems,
            new StreamixProfileChooserAdapter.OnProfileActionListener() {
              @Override
              public void onProfileClicked(Profile profile, int position, View avatarView) {
                if (loadingProfiles || profile == null || !profile.isRealProfile()) {
                  return;
                }

                if (adapter.isEditMode()) {
                  showEditProfileDialog(profile);
                } else {
                  startProfilePortal(profile, avatarView);
                }
              }

              @Override
              public void onAddClicked() {
                if (loadingProfiles) return;
                if (realProfiles.size() >= MAX_ACTIVE_PROFILES) {
                  Toast.makeText(
                          ChooseProfileActivity.this,
                          "This account already has the maximum of "
                              + MAX_ACTIVE_PROFILES
                              + " profiles.",
                          Toast.LENGTH_LONG)
                      .show();
                  return;
                }

                showCreateProfileDialog();
              }

              @Override
              public void onEditToggled(boolean editModeNowOn) {
                if (chooseTitle != null) {
                  chooseTitle.setText(editModeNowOn ? "Manage profiles" : chooseTitleText());
                }
              }
            });

    adapter.setTvMode(tvDevice);
    rvProfiles.setAdapter(adapter);
    rvProfiles.setNestedScrollingEnabled(false);
    rvProfiles.setHasFixedSize(false);
    rvProfiles.setItemAnimator(null);
    rvProfiles.setDescendantFocusability(RecyclerView.FOCUS_AFTER_DESCENDANTS);
    findViewById(R.id.sx_profile_foreground)
        .addOnLayoutChangeListener(
            new View.OnLayoutChangeListener() {
              @Override
              public void onLayoutChange(
                  View view,
                  int left,
                  int top,
                  int right,
                  int bottom,
                  int oldLeft,
                  int oldTop,
                  int oldRight,
                  int oldBottom) {
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                  updateResponsiveProfileGrid();
                }
              }
            });
    rvProfiles.post(
        new Runnable() {
          @Override
          public void run() {
            updateResponsiveProfileGrid();
          }
        });
  }

  private void updateResponsiveProfileGrid() {
    if (rvProfiles == null || adapter == null) return;
    View content = findViewById(R.id.sx_profile_foreground);
    int available = content.getWidth() - content.getPaddingLeft() - content.getPaddingRight();
    if (!tvDevice && profileDomeSheet != null) {
      /* The dome sheet is full-bleed and carries the 40dp side padding itself. */
      available =
          profileDomeSheet.getWidth()
              - profileDomeSheet.getPaddingLeft()
              - profileDomeSheet.getPaddingRight();
    }
    if (available <= 0) return;
    float density = getResources().getDisplayMetrics().density;
    int cell;
    int railWidth;
    if (tvDevice) {
      int count = Math.max(1, adapter.getItemCount());
      // Reserve edge room for the lime focus ring and scale without clipping.
      int railAvailable = Math.max(1, available - dp(16));
      cell = StreamixProfileLayout.tvCellWidth(railAvailable, count, density);
      railWidth = cell * count;
    } else {
      int columns =
          StreamixProfileLayout.mobileColumns(
              available,
              density,
              getResources().getConfiguration().fontScale,
              adapter.getItemCount());
      GridLayoutManager grid = (GridLayoutManager) rvProfiles.getLayoutManager();
      if (grid != null && grid.getSpanCount() != columns) grid.setSpanCount(columns);
      railWidth = StreamixProfileLayout.mobileRailWidth(available, columns, density);
      if (profileDome != null) {
        /* Reference geometry: cells never wider than ~115dp, so the columns stay a tight pair. */
        railWidth =
            Math.min(
                railWidth,
                columns * getResources().getDimensionPixelSize(R.dimen.sx_dome_cell_max));
      }
      cell = railWidth / columns;
    }
    android.view.ViewGroup.LayoutParams params = rvProfiles.getLayoutParams();
    if (params.width != railWidth) {
      params.width = railWidth;
      rvProfiles.setLayoutParams(params);
    }
    int avatar = StreamixProfileLayout.avatarSize(cell, density, tvDevice);
    if (!tvDevice) {
      avatar =
          Math.min(avatar, getResources().getDimensionPixelSize(R.dimen.sx_profile_avatar_max));
      if (profileDome != null) {
        /* Reference geometry: ~74dp tiles. Only ever shrinks, never enlarges, your own sizing. */
        avatar =
            Math.min(avatar, getResources().getDimensionPixelSize(R.dimen.sx_dome_avatar_ref));
      }
    }
    adapter.setTileMetrics(cell, avatar);
  }

  // ============================================================
  // CINEMATIC PROFILE HERO
  // ============================================================

  private void loadCinematicProfileHeroes() {
    if (tmdbApi == null || heroTrendingLoading || profileHeroStarted) {
      return;
    }

    heroTrendingLoading = true;

    /*
     * PUBLIC request: no profile headers and no PIN-lock gate, so a locked or stale "selected
     * profile" can never blank the chooser background.
     */
    tmdbApi.getPublicTrendingAll(
        new TmdbApiClient.Callback<ArrayList<Movie>>() {
          @Override
          public void onSuccess(ArrayList<Movie> trending) {
            heroTrendingLoading = false;

            if (isFinishing() || isDestroyedCompat()) {
              return;
            }

            ArrayList<Movie> picked = new ArrayList<>();
            ArrayList<Integer> pickedRanks = new ArrayList<>();

            if (trending != null) {
              java.util.HashSet<String> seen = new java.util.HashSet<>();
              int movieRank = 0;
              int tvRank = 0;

              for (Movie movie : trending) {
                if (picked.size() >= PROFILE_HERO_LIMIT) {
                  break;
                }

                if (movie == null) {
                  continue;
                }

                String mediaType = cleanText(movie.getMediaType()).toLowerCase(java.util.Locale.US);

                if (!"movie".equals(mediaType) && !"tv".equals(mediaType)) {
                  continue;
                }

                /*
                 * Rank inside its own media type, counted BEFORE the artwork/duplicate filters so
                 * it matches the real trending order.
                 */
                int typeRank = "tv".equals(mediaType) ? ++tvRank : ++movieRank;

                String artwork = resolveProfileHeroArtwork(movie);

                if (artwork.isEmpty()) {
                  continue;
                }

                String identity = mediaType + ":" + movie.getTmdbId();

                if (!seen.add(identity)) {
                  continue;
                }

                picked.add(movie);
                pickedRanks.add(typeRank);
              }
            }

            if (picked.isEmpty()) {
              /*
               * Keep the XML fallback artwork and copy, and try again quietly.
               * Profile selection must never depend on TMDB.
               */
              scheduleHeroTrendingRetry();
              return;
            }

            profileHeroItems.clear();
            profileHeroRanks.clear();
            profileHeroItems.addAll(picked);
            profileHeroRanks.addAll(pickedRanks);

            heroTrendingRetry = 0;
            heroImageFailures = 0;
            heroSceneShown = false;
            profileHeroIndex = -1;
            profileHeroStarted = true;

            /*
             * Warm every scene up front so later crossfades never wait on the network.
             * Same options as the real load, so the cache entry is reused.
             */
            for (Movie movie : profileHeroItems) {
              try {
                heroRequest(resolveProfileHeroArtwork(movie)).preload();
              } catch (Exception ignored) {
              }
            }

            showNextProfileHero(true);
          }

          @Override
          public void onError(String error) {
            heroTrendingLoading = false;

            /*
             * The hero is decorative.  A network/backend failure must never block choosing a
             * profile, but it also must not fail silently forever: retry with a short backoff.
             */
            scheduleHeroTrendingRetry();
          }
        });
  }

  private void scheduleHeroTrendingRetry() {
    if (heroTrendingRetry >= HERO_TRENDING_MAX_RETRIES
        || isFinishing()
        || isDestroyedCompat()) {
      return;
    }

    heroTrendingRetry++;

    profileHeroHandler.postDelayed(
        new Runnable() {
          @Override
          public void run() {
            if (isFinishing() || isDestroyedCompat()) {
              return;
            }

            loadCinematicProfileHeroes();
          }
        },
        HERO_TRENDING_RETRY_MS * heroTrendingRetry);
  }

  private RequestBuilder<Bitmap> heroRequest(String url) {
    return Glide.with(this)
        .asBitmap()
        .load(url)
        .timeout(HERO_IMAGE_TIMEOUT_MS)
        .override(tvDevice ? 1600 : 1080, tvDevice ? 900 : 1350)
        .centerCrop();
  }

  private String resolveProfileHeroArtwork(Movie movie) {
    if (movie == null) {
      return "";
    }

    String backdrop = cleanText(movie.getBackdropUrl());

    if (!backdrop.isEmpty()) {
      return backdrop;
    }

    return cleanText(movie.getPosterUrl());
  }

  private void showNextProfileHero(boolean firstScene) {
    if (profileHeroItems.isEmpty()) {
      return;
    }

    profileHeroHandler.removeCallbacksAndMessages(null);

    profileHeroIndex = (profileHeroIndex + 1) % profileHeroItems.size();

    final Movie movie = profileHeroItems.get(profileHeroIndex);

    final String artworkUrl = resolveProfileHeroArtwork(movie);

    if (artworkUrl.isEmpty()) {
      scheduleNextProfileHero();
      return;
    }

    final ImageView incoming;
    final ImageView outgoing;

    if (firstScene) {
      /*
       * Crossfade away from the XML fallback image using the second layer.
       */
      incoming = heroImageBack != null ? heroImageBack : heroImageFront;

      outgoing = incoming == heroImageFront ? null : heroImageFront;
    } else if (heroImageFront != null && heroImageBack != null) {
      if (heroFrontIsCurrent) {
        incoming = heroImageBack;
        outgoing = heroImageFront;
      } else {
        incoming = heroImageFront;
        outgoing = heroImageBack;
      }
    } else {
      incoming = heroImageFront;
      outgoing = null;
    }

    if (incoming == null) {
      return;
    }

    final int loadToken = ++profileHeroLoadToken;

    heroRequest(artworkUrl)
        .into(
            new CustomTarget<Bitmap>() {
              @Override
              public void onResourceReady(Bitmap resource, Transition<? super Bitmap> transition) {
                if (resource == null
                    || loadToken != profileHeroLoadToken
                    || isFinishing()
                    || isDestroyedCompat()) {
                  return;
                }

                bindCinematicHeroScene(incoming, outgoing, movie, resource, firstScene);
              }

              @Override
              public void onLoadCleared(android.graphics.drawable.Drawable placeholder) {}

              @Override
              public void onLoadFailed(android.graphics.drawable.Drawable errorDrawable) {
                if (loadToken != profileHeroLoadToken) {
                  return;
                }

                /*
                 * One bad image must not kill the carousel (or leave the screen blank).
                 * Move to the next scene quickly instead of waiting a full scene length,
                 * but stop after a couple of full laps so we never spin forever offline.
                 */
                heroImageFailures++;

                if (heroImageFailures > profileHeroItems.size() * 2) {
                  return;
                }

                profileHeroHandler.postDelayed(
                    new Runnable() {
                      @Override
                      public void run() {
                        if (!activityResumed || isFinishing() || isDestroyedCompat()) {
                          return;
                        }

                        showNextProfileHero(false);
                      }
                    },
                    HERO_IMAGE_RETRY_MS);
              }
            });
  }

  private void bindCinematicHeroScene(
      final ImageView incoming,
      final ImageView outgoing,
      Movie movie,
      Bitmap bitmap,
      boolean firstScene) {
    if (incoming == null || bitmap == null) {
      scheduleNextProfileHero();
      return;
    }

    incoming.animate().cancel();

    if (outgoing != null) {
      outgoing.animate().cancel();
    }

    incoming.setImageBitmap(bitmap);
    heroSceneShown = true;
    heroImageFailures = 0;

    /*
     * Must happen BEFORE the reduced-motion branch: the second layer can start INVISIBLE in
     * XML, and with animations off the old code returned without ever showing it, so the
     * hero stayed blank.
     */
    incoming.setVisibility(View.VISIBLE);

    if (!StreamixProfileUi.animationsEnabled(this)) {
      incoming.setAlpha(1f);
      incoming.setScaleX(1f);
      incoming.setScaleY(1f);
      incoming.setTranslationX(0f);
      incoming.setTranslationY(0f);
      if (outgoing != null) outgoing.setAlpha(0f);
      heroFrontIsCurrent = incoming == heroImageFront;
      applyProfileSurfaceColor(deriveRoomColor(bitmap));
      showProfileHeroCopyInstantly(movie);
      /* Keep rotating (as plain cuts) so reduced-motion users still see every poster. */
      scheduleNextProfileHero();
      return;
    }

    /*
     * Alternate between two camera languages:
     *
     * even scenes  -> wide image gently breathes outward (zoom out)
     * odd scenes   -> camera slowly pushes toward the subject (zoom in)
     *
     * Translation changes direction too, so the motion is not a repetitive
     * center-scale effect.
     */
    final boolean zoomOut = profileHeroIndex % 2 == 0;

    float startScale = zoomOut ? 1.105f : 1.025f;

    float endScale = zoomOut ? 1.025f : 1.105f;

    float startX = dp(zoomOut ? -10 : 9);

    float endX = dp(zoomOut ? 9 : -10);

    float startY = dp(zoomOut ? 5 : -3);

    float endY = dp(zoomOut ? -4 : 5);

    incoming.setAlpha(outgoing == null ? 0f : 0f);

    incoming.setScaleX(startScale);

    incoming.setScaleY(startScale);

    incoming.setTranslationX(startX);

    incoming.setTranslationY(startY);

    ObjectAnimator fadeIn = ObjectAnimator.ofFloat(incoming, View.ALPHA, 0f, 1f);

    fadeIn.setDuration(HERO_CROSSFADE_MS);

    fadeIn.setInterpolator(new DecelerateInterpolator());

    ObjectAnimator scaleX = ObjectAnimator.ofFloat(incoming, View.SCALE_X, startScale, endScale);

    ObjectAnimator scaleY = ObjectAnimator.ofFloat(incoming, View.SCALE_Y, startScale, endScale);

    ObjectAnimator translateX = ObjectAnimator.ofFloat(incoming, View.TRANSLATION_X, startX, endX);

    ObjectAnimator translateY = ObjectAnimator.ofFloat(incoming, View.TRANSLATION_Y, startY, endY);

    scaleX.setDuration(HERO_SCENE_MS);

    scaleY.setDuration(HERO_SCENE_MS);

    translateX.setDuration(HERO_SCENE_MS);

    translateY.setDuration(HERO_SCENE_MS);

    AccelerateDecelerateInterpolator cameraInterpolator = new AccelerateDecelerateInterpolator();

    scaleX.setInterpolator(cameraInterpolator);

    scaleY.setInterpolator(cameraInterpolator);

    translateX.setInterpolator(cameraInterpolator);

    translateY.setInterpolator(cameraInterpolator);

    AnimatorSet incomingSet = new AnimatorSet();

    incomingSet.playTogether(fadeIn, scaleX, scaleY, translateX, translateY);

    incomingSet.start();

    if (outgoing != null && outgoing != incoming) {
      final float outgoingScale = Math.max(1f, outgoing.getScaleX());

      outgoing
          .animate()
          .alpha(0f)
          .scaleX(outgoingScale + 0.018f)
          .scaleY(outgoingScale + 0.018f)
          .translationX(outgoing.getTranslationX() + dp(zoomOut ? 7 : -7))
          .setDuration(HERO_CROSSFADE_MS)
          .setInterpolator(new DecelerateInterpolator())
          .withEndAction(
              new Runnable() {
                @Override
                public void run() {
                  if (outgoing != incoming) {
                    outgoing.setAlpha(0f);
                  }
                }
              })
          .start();
    }

    if (incoming == heroImageFront) {
      heroFrontIsCurrent = true;
    } else if (incoming == heroImageBack) {
      heroFrontIsCurrent = false;
    }

    animateProfileHeroCopy(movie);

    animateAdaptiveProfileColor(deriveRoomColor(bitmap));

    scheduleNextProfileHero();
  }

  private void animateProfileHeroCopy(final Movie movie) {
    if (movie == null || heroHeadline == null) {
      return;
    }

    if (heroEyebrow != null) {
      heroEyebrow.animate().cancel();

      heroEyebrow.animate().alpha(0f).translationY(-dp(4)).setDuration(HERO_TEXT_FADE_MS).start();
    }

    heroHeadline.animate().cancel();

    heroHeadline
        .animate()
        .alpha(0f)
        .translationY(-dp(5))
        .setDuration(HERO_TEXT_FADE_MS)
        .withEndAction(
            new Runnable() {
              @Override
              public void run() {
                if (isFinishing() || isDestroyedCompat()) {
                  return;
                }

                if (heroEyebrow != null) {
                  String type = "tv".equalsIgnoreCase(movie.getMediaType()) ? "SERIES" : "MOVIE";

                  heroEyebrow.setText(
                      profileDome != null
                          ? trendingRankLabel(movie)
                          : "STREAMIX PICKS  •  "
                              + type
                              + "  •  "
                              + (profileHeroIndex + 1)
                              + "/"
                              + profileHeroItems.size());

                  heroEyebrow.setTranslationY(dp(5));

                  heroEyebrow
                      .animate()
                      .alpha(1f)
                      .translationY(0f)
                      .setDuration(HERO_TEXT_FADE_MS + 120L)
                      .setInterpolator(new DecelerateInterpolator())
                      .start();
                }

                String title = cleanText(movie.getTitle());

                if (title.isEmpty()) {
                  title = "Who is watching?";
                }

                heroHeadline.setText(title);

                heroHeadline.setTranslationY(dp(7));

                heroHeadline
                    .animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(HERO_TEXT_FADE_MS + 150L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
              }
            })
        .start();
  }

  private void scheduleNextProfileHero() {
    if (!profileHeroStarted || profileHeroItems.size() <= 1) {
      return;
    }

    if (profileHeroSwapRunnable != null) {
      profileHeroHandler.removeCallbacks(profileHeroSwapRunnable);
    }

    profileHeroSwapRunnable =
        new Runnable() {
          @Override
          public void run() {
            if (!activityResumed || isFinishing() || isDestroyedCompat()) {
              return;
            }

            showNextProfileHero(false);
          }
        };

    profileHeroHandler.postDelayed(profileHeroSwapRunnable, HERO_SCENE_MS);
  }

  /**
   * Derives a cinematic color from the current artwork without introducing a Palette dependency.
   *
   * <p>We sample the bitmap, find a saturation-weighted average hue, then deliberately clamp
   * saturation and brightness. The result keeps the artwork's identity (blue, teal, burgundy,
   * olive...) but never turns the profile area into a bright or toy-like block of color.
   */
  private int deriveMutedProfileColor(Bitmap bitmap) {
    if (bitmap == null || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
      return Color.rgb(12, 13, 15);
    }

    int width = bitmap.getWidth();

    int height = bitmap.getHeight();

    int stepX = Math.max(1, width / 44);

    int stepY = Math.max(1, height / 44);

    double hueX = 0d;
    double hueY = 0d;
    double saturationTotal = 0d;
    double valueTotal = 0d;
    double weightTotal = 0d;

    float[] hsv = new float[3];

    /*
     * Give the lower 70% slightly more influence because that is the region
     * visually blending into the profile list.
     */
    int startY = Math.max(0, height / 5);

    for (int y = startY; y < height; y += stepY) {
      for (int x = 0; x < width; x += stepX) {
        int pixel = bitmap.getPixel(x, y);

        int alpha = Color.alpha(pixel);

        if (alpha < 180) {
          continue;
        }

        Color.colorToHSV(pixel, hsv);

        float saturation = hsv[1];

        float value = hsv[2];

        /*
         * Ignore crushed blacks and blown highlights. They are useful
         * for contrast but poor sources for the room tone.
         */
        if (value < 0.08f || value > 0.93f) {
          continue;
        }

        double weight = 0.32d + saturation * 0.95d;

        double radians = Math.toRadians(hsv[0]);

        hueX += Math.cos(radians) * weight;

        hueY += Math.sin(radians) * weight;

        saturationTotal += saturation * weight;

        valueTotal += value * weight;

        weightTotal += weight;
      }
    }

    if (weightTotal <= 0d) {
      return Color.rgb(12, 13, 15);
    }

    float averageSaturation = (float) (saturationTotal / weightTotal);

    float averageValue = (float) (valueTotal / weightTotal);

    float hue = (float) Math.toDegrees(Math.atan2(hueY, hueX));

    if (hue < 0f) {
      hue += 360f;
    }

    /*
     * Restrained Streamix room tone.
     */
    float saturation = clamp(averageSaturation * 0.40f, 0.10f, 0.30f);

    if (averageSaturation < 0.10f) {
      saturation = 0.05f;
    }

    float value = clamp(averageValue * 0.23f, 0.075f, 0.16f);

    int derived = Color.HSVToColor(new float[] {hue, saturation, value});

    /*
     * One final mix toward Streamix near-black ensures even yellow/orange
     * banners remain sophisticated.
     */
    return blendColor(derived, Color.rgb(9, 10, 12), 0.28f);
  }

  // ============================================================
  // DOME PALETTE (mobile layout only)
  // ============================================================

  /**
   * The one colour the whole screen eases to for an artwork.
   *
   * <p>Mobile derives a tinted "sky" with {@link StreamixProfilePalette} (hue histogram, so skin
   * tones and subjects do not hijack the mood). TV keeps {@link #deriveMutedProfileColor}.
   */
  private int deriveRoomColor(Bitmap bitmap) {
    if (profileDome == null) {
      return deriveMutedProfileColor(bitmap);
    }

    if (bitmap == null || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
      return StreamixProfilePalette.DEFAULT_SKY;
    }

    final Bitmap source = bitmap;

    return StreamixProfilePalette.skyColor(
        StreamixProfilePalette.sampleArtwork(
            new StreamixProfilePalette.PixelSource() {
              @Override
              public int width() {
                return source.getWidth();
              }

              @Override
              public int height() {
                return source.getHeight();
              }

              @Override
              public int pixel(int x, int y) {
                return source.getPixel(x, y);
              }
            }));
  }

  /**
   * Called on every frame of the colour animation with the animated sky. Everything else (dome
   * gradient, bottom strip, navigation bar) is derived from it, so all surfaces move together.
   */
  private void applyDomePalette(int sky) {
    final int domeBottom = StreamixProfilePalette.domeBottom(sky);

    profileDome.setColors(sky, StreamixProfilePalette.domeTop(sky), domeBottom);

    if (profilePageRoot != null) {
      profilePageRoot.setBackgroundColor(sky);
    }

    if (profileScrollRoot != null) {
      profileScrollRoot.setBackgroundColor(sky);
    }

    if (profileBodySurface != null) {
      /* Static strip under the navigation bar; same colour as the bottom of the dome gradient. */
      profileBodySurface.setBackgroundColor(domeBottom);
    }

    updateProfileHeroBlend(sky);

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
      getWindow().setNavigationBarColor(domeBottom);
    }
  }

  /**
   * Fade from the artwork into the sky, living inside the hero zone so it always ends exactly where
   * the dome sheet begins, however tall the profile grid is.
   *
   * <p>Every stop keeps the sky's RGB and only changes alpha. (A fade from Color.TRANSPARENT would
   * interpolate through black and leave a dark band.)
   */
  private void updateDomeHeroBlend(int sky) {
    final int[] colors = new int[HERO_BLEND_STOPS];

    for (int i = 0; i < HERO_BLEND_STOPS; i++) {
      float position = i / (float) (HERO_BLEND_STOPS - 1);

      colors[i] = withAlpha(sky, Math.round(255f * smoothStep(0.55f, 1f, position)));
    }

    if (heroBlendDrawable == null) {
      heroBlendDrawable = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);

      heroBlend.setBackground(heroBlendDrawable);
    } else {
      heroBlendDrawable.setColors(colors);
    }
  }

  private float smoothStep(float edge0, float edge1, float x) {
    float t = clamp((x - edge0) / (edge1 - edge0), 0f, 1f);

    return t * t * (3f - 2f * t);
  }

  private String chooseTitleText() {
    return profileDome != null
        ? getString(R.string.sx_dome_choose_title)
        : "Who is watching?";
  }

  private String trendingRankLabel(Movie movie) {
    boolean tv = "tv".equalsIgnoreCase(cleanText(movie.getMediaType()));

    int rank =
        profileHeroIndex >= 0 && profileHeroIndex < profileHeroRanks.size()
            ? profileHeroRanks.get(profileHeroIndex)
            : profileHeroIndex + 1;

    return "#" + rank + " in Trending " + (tv ? "TV Shows" : "Movies");
  }

  /** Reduced-motion path: same copy as {@link #animateProfileHeroCopy}, without the animation. */
  private void showProfileHeroCopyInstantly(Movie movie) {
    if (profileDome == null || movie == null || heroHeadline == null) {
      return;
    }

    if (heroEyebrow != null) {
      heroEyebrow.animate().cancel();
      heroEyebrow.setText(trendingRankLabel(movie));
      heroEyebrow.setAlpha(1f);
      heroEyebrow.setTranslationY(0f);
    }

    String title = cleanText(movie.getTitle());

    heroHeadline.animate().cancel();
    heroHeadline.setText(title.isEmpty() ? chooseTitleText() : title);
    heroHeadline.setAlpha(1f);
    heroHeadline.setTranslationY(0f);
  }


  private void animateAdaptiveProfileColor(final int targetColor) {
    if (targetColor == 0 || targetColor == currentAdaptiveColor) {
      updateProfileHeroBlend(targetColor);
      return;
    }

    if (adaptiveColorAnimator != null) {
      adaptiveColorAnimator.cancel();
    }

    adaptiveColorAnimator =
        ValueAnimator.ofObject(new ArgbEvaluator(), currentAdaptiveColor, targetColor);

    adaptiveColorAnimator.setDuration(1450L);

    adaptiveColorAnimator.setInterpolator(new DecelerateInterpolator());

    adaptiveColorAnimator.addUpdateListener(
        new ValueAnimator.AnimatorUpdateListener() {
          @Override
          public void onAnimationUpdate(ValueAnimator animation) {
            int color = (Integer) animation.getAnimatedValue();

            applyProfileSurfaceColor(color);
          }
        });

    adaptiveColorAnimator.addListener(
        new AnimatorListenerAdapter() {
          @Override
          public void onAnimationEnd(Animator animation) {
            currentAdaptiveColor = targetColor;
          }

          @Override
          public void onAnimationCancel(Animator animation) {
            currentAdaptiveColor = targetColor;
          }
        });

    adaptiveColorAnimator.start();
  }

  private void applyProfileSurfaceColor(int color) {
    if (profileDome != null) {
      applyDomePalette(color);
      return;
    }

    if (profilePageRoot != null) {
      profilePageRoot.setBackgroundColor(color);
    }

    if (profileBodySurface != null) {
      profileBodySurface.setBackgroundColor(color);
    }

    if (profileScrollRoot != null) {
      profileScrollRoot.setBackgroundColor(color);
    }

    updateProfileHeroBlend(color);

    if (!tvDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
      getWindow().setNavigationBarColor(color);
    }
  }

  private void updateProfileHeroBlend(int bodyColor) {
    if (heroBlend == null) {
      return;
    }

    if (profileDome != null) {
      updateDomeHeroBlend(bodyColor);
      return;
    }

    /*
     * TV gets a much longer dissolve than mobile.
     *
     * The TV layout places this drawable across the lower portion of the
     * artwork and places the profile rail inside that dissolve. The solid
     * adaptive room tone begins only after the artwork is already heavily
     * blended, so there is no visible horizontal end-of-poster line.
     */
    final int[] colors;

    if (tvDevice) {
      colors =
          new int[] {
            Color.TRANSPARENT,
            withAlpha(bodyColor, 0x18),
            withAlpha(bodyColor, 0x58),
            withAlpha(bodyColor, 0xB8),
            withAlpha(bodyColor, 0xEE),
            bodyColor
          };
    } else {
      colors =
          new int[] {
            Color.TRANSPARENT, withAlpha(bodyColor, 0x55), withAlpha(bodyColor, 0xD8), bodyColor
          };
    }

    GradientDrawable blend = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);

    heroBlend.setBackground(blend);
  }

  private int withAlpha(int color, int alpha) {
    return Color.argb(
        Math.max(0, Math.min(255, alpha)), Color.red(color), Color.green(color), Color.blue(color));
  }

  private int blendColor(int first, int second, float secondAmount) {
    secondAmount = clamp(secondAmount, 0f, 1f);

    float firstAmount = 1f - secondAmount;

    return Color.rgb(
        Math.round(Color.red(first) * firstAmount + Color.red(second) * secondAmount),
        Math.round(Color.green(first) * firstAmount + Color.green(second) * secondAmount),
        Math.round(Color.blue(first) * firstAmount + Color.blue(second) * secondAmount));
  }

  private float clamp(float value, float min, float max) {
    return Math.max(min, Math.min(max, value));
  }

  private String cleanText(String value) {
    if (value == null) {
      return "";
    }

    String cleaned = value.trim();

    return "null".equalsIgnoreCase(cleaned) ? "" : cleaned;
  }

  private void loadProfiles(final boolean keepEditMode) {
    if (loadingProfiles || accountApi == null) {
      return;
    }

    loadingProfiles = true;

    final boolean previousEditMode = adapter != null && adapter.isEditMode();

    showProfileLoadingState();

    accountApi.getProfiles(
        new StreamixAccountApiClient.Callback<JSONObject>() {
          @Override
          public void onSuccess(JSONObject result) {
            loadingProfiles = false;

            if (isFinishing() || isDestroyedCompat()) {
              return;
            }

            hideProfileLoadState();

            realProfiles.clear();
            realProfiles.addAll(parseProfiles(result));

            if (realProfiles.isEmpty()) {
              if (chooseTitle != null) {
                chooseTitle.setText("No Profiles");
              }

              /*
               * Keep the Add/Edit tiles available. An empty
               * account should still be recoverable without
               * leaving this screen.
               */
              rebuildDisplayItems(false);

              rvProfiles.setVisibility(View.VISIBLE);

              rvProfiles.setAlpha(1f);

              Toast.makeText(
                      ChooseProfileActivity.this,
                      "No active Streamix profile was returned for this account.",
                      Toast.LENGTH_LONG)
                  .show();

              focusSelectedProfileOnTv();
              return;
            }

            repairSelectedProfileIfNeeded();

            rebuildDisplayItems(keepEditMode && previousEditMode);

            if (chooseTitle != null) {
              chooseTitle.setText(adapter.isEditMode() ? "Manage profiles" : chooseTitleText());
            }

            rvProfiles.setVisibility(View.VISIBLE);

            rvProfiles.setAlpha(1f);

            focusSelectedProfileOnTv();
          }

          @Override
          public void onError(String error) {
            loadingProfiles = false;

            if (isFinishing() || isDestroyedCompat()) {
              return;
            }

            String clean = cleanError(error, "Unable to load profiles.");

            if (isExpiredSessionError(clean)) {
              handleExpiredProfileSession();
              return;
            }

            showProfileLoadError(clean);
          }
        });
  }

  /**
   * Shared mobile + TV retry UI. It is inserted beside rv_profiles so no extra shared XML IDs are
   * required.
   */
  private void setupProfileLoadState() {
    if (rvProfiles == null || profileLoadState != null) {
      return;
    }

    android.view.ViewParent rawParent = rvProfiles.getParent();

    if (!(rawParent instanceof android.view.ViewGroup)) {
      return;
    }

    final android.view.ViewGroup parent = (android.view.ViewGroup) rawParent;

    profileLoadState = new LinearLayout(this);

    profileLoadState.setOrientation(LinearLayout.VERTICAL);

    profileLoadState.setGravity(Gravity.CENTER);

    profileLoadState.setPadding(dp(tvDevice ? 24 : 18), dp(8), dp(tvDevice ? 24 : 18), dp(8));

    profileLoadState.setVisibility(View.GONE);

    profileLoadingIndicator = new StreamixMaterial3Loader(this);

    profileLoadingIndicator.setIndicatorColors(
        Color.parseColor("#D5EA32"), Color.parseColor("#E7F85D"), Color.parseColor("#B7CF23"));

    LinearLayout.LayoutParams loaderParams =
        new LinearLayout.LayoutParams(dp(tvDevice ? 64 : 56), dp(tvDevice ? 64 : 56));

    loaderParams.gravity = Gravity.CENTER_HORIZONTAL;

    profileLoadState.addView(profileLoadingIndicator, loaderParams);

    profileLoadMessage = new TextView(this);

    profileLoadMessage.setTextColor(Color.parseColor("#C8CAD0"));

    profileLoadMessage.setTextSize(tvDevice ? 16f : 14f);

    profileLoadMessage.setGravity(Gravity.CENTER);

    profileLoadMessage.setMaxWidth(dp(tvDevice ? 520 : 330));

    profileLoadMessage.setLineSpacing(0f, 1.08f);

    profileLoadMessage.setVisibility(View.GONE);

    profileLoadState.addView(
        profileLoadMessage,
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    profileRetryButton = new TextView(this);

    profileRetryButton.setText("Try Again");

    profileRetryButton.setTextColor(Color.WHITE);

    profileRetryButton.setTextSize(tvDevice ? 16f : 15f);

    profileRetryButton.setGravity(Gravity.CENTER);

    profileRetryButton.setMinWidth(dp(tvDevice ? 150 : 132));

    profileRetryButton.setMinHeight(dp(tvDevice ? 50 : 46));

    profileRetryButton.setPadding(dp(24), dp(10), dp(24), dp(10));

    profileRetryButton.setClickable(true);

    profileRetryButton.setFocusable(true);

    profileRetryButton.setFocusableInTouchMode(false);

    profileRetryButton.setVisibility(View.GONE);

    profileRetryButton.setBackground(createProfileRetryBackground(false));

    profileRetryButton.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            if (!loadingProfiles) {
              loadProfiles(false);
            }
          }
        });

    profileRetryButton.setOnFocusChangeListener(
        new View.OnFocusChangeListener() {
          @Override
          public void onFocusChange(View view, boolean hasFocus) {
            profileRetryButton.setBackground(createProfileRetryBackground(hasFocus));

            profileRetryButton.animate().cancel();

            profileRetryButton
                .animate()
                .scaleX(hasFocus ? 1.045f : 1f)
                .scaleY(hasFocus ? 1.045f : 1f)
                .setDuration(150L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
          }
        });

    LinearLayout.LayoutParams buttonParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    buttonParams.topMargin = dp(tvDevice ? 18 : 14);

    profileLoadState.addView(profileRetryButton, buttonParams);

    /*
     * Offline library action. The icon is a real ImageView, never a text
     * glyph, so it renders consistently on phones and Android TV.
     */
    profileDownloadsButton = new LinearLayout(this);

    profileDownloadsButton.setOrientation(LinearLayout.HORIZONTAL);

    profileDownloadsButton.setGravity(Gravity.CENTER);

    profileDownloadsButton.setPadding(dp(20), dp(10), dp(20), dp(10));

    profileDownloadsButton.setMinimumWidth(dp(tvDevice ? 180 : 152));

    profileDownloadsButton.setMinimumHeight(dp(tvDevice ? 50 : 46));

    profileDownloadsButton.setClickable(true);
    profileDownloadsButton.setFocusable(true);
    profileDownloadsButton.setFocusableInTouchMode(false);
    profileDownloadsButton.setVisibility(View.GONE);
    profileDownloadsButton.setBackground(createProfileOfflineActionBackground(false));

    profileDownloadsIcon = new ImageView(this);

    profileDownloadsIcon.setImageResource(R.drawable.sx_profile_download);

    profileDownloadsIcon.setColorFilter(Color.parseColor("#D5EA32"));

    profileDownloadsIcon.setContentDescription(null);

    LinearLayout.LayoutParams offlineIconParams =
        new LinearLayout.LayoutParams(dp(tvDevice ? 22 : 20), dp(tvDevice ? 22 : 20));

    offlineIconParams.rightMargin = dp(9);

    profileDownloadsButton.addView(profileDownloadsIcon, offlineIconParams);

    profileDownloadsLabel = new TextView(this);

    profileDownloadsLabel.setText("Downloads");

    profileDownloadsLabel.setTextColor(Color.WHITE);

    profileDownloadsLabel.setTextSize(tvDevice ? 16f : 15f);

    profileDownloadsLabel.setTypeface(
        android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    profileDownloadsButton.addView(
        profileDownloadsLabel,
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    profileDownloadsButton.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            openOfflineDownloads();
          }
        });

    profileDownloadsButton.setOnFocusChangeListener(
        new View.OnFocusChangeListener() {
          @Override
          public void onFocusChange(View view, boolean hasFocus) {
            profileDownloadsButton.setBackground(createProfileOfflineActionBackground(hasFocus));

            profileDownloadsButton.animate().cancel();

            profileDownloadsButton
                .animate()
                .scaleX(hasFocus ? 1.045f : 1f)
                .scaleY(hasFocus ? 1.045f : 1f)
                .setDuration(150L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
          }
        });

    LinearLayout.LayoutParams offlineButtonParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    offlineButtonParams.topMargin = dp(tvDevice ? 10 : 9);

    profileLoadState.addView(profileDownloadsButton, offlineButtonParams);

    android.view.ViewGroup.LayoutParams stateParams;

    if (parent instanceof LinearLayout) {
      LinearLayout.LayoutParams params =
          new LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

      params.topMargin = dp(tvDevice ? 14 : (profileDome != null ? 28 : 10));

      stateParams = params;
    } else {
      stateParams =
          new android.view.ViewGroup.LayoutParams(
              android.view.ViewGroup.LayoutParams.MATCH_PARENT,
              android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    int recyclerIndex = parent.indexOfChild(rvProfiles);

    parent.addView(
        profileLoadState, Math.min(parent.getChildCount(), recyclerIndex + 1), stateParams);
  }

  private GradientDrawable createProfileRetryBackground(boolean focused) {
    GradientDrawable drawable = new GradientDrawable();

    drawable.setShape(GradientDrawable.RECTANGLE);

    drawable.setCornerRadius(dp(tvDevice ? 12 : 10));

    drawable.setColor(focused ? Color.parseColor("#2A2E1D") : Color.parseColor("#C922252B"));

    drawable.setStroke(
        dp(focused ? 2 : 1), focused ? Color.parseColor("#D5EA32") : Color.parseColor("#4A4D55"));

    return drawable;
  }

  private GradientDrawable createProfileOfflineActionBackground(boolean focused) {
    GradientDrawable drawable = new GradientDrawable();

    drawable.setShape(GradientDrawable.RECTANGLE);

    drawable.setCornerRadius(dp(tvDevice ? 12 : 10));

    drawable.setColor(focused ? Color.parseColor("#252A16") : Color.parseColor("#B916191D"));

    drawable.setStroke(
        dp(focused ? 2 : 1), focused ? Color.parseColor("#D5EA32") : Color.parseColor("#3C4148"));

    return drawable;
  }

  private void showProfileLoadingState() {
    if (profileLoadState != null) {
      profileLoadState.setVisibility(View.VISIBLE);
    }

    if (profileLoadingIndicator != null) {
      profileLoadingIndicator.show();
    }

    if (profileLoadMessage != null) {
      profileLoadMessage.setVisibility(View.GONE);
    }

    if (profileRetryButton != null) {
      profileRetryButton.setVisibility(View.GONE);
    }

    if (profileDownloadsButton != null) {
      profileDownloadsButton.setVisibility(View.GONE);
    }

    if (chooseTitle != null && (adapter == null || !adapter.isEditMode())) {
      chooseTitle.setText(chooseTitleText());
    }

    if (rvProfiles != null) {
      rvProfiles.setVisibility(View.VISIBLE);

      rvProfiles.setAlpha(0.28f);
    }
  }

  private void hideProfileLoadState() {
    if (profileLoadingIndicator != null) {
      profileLoadingIndicator.hide();
    }

    if (profileLoadState != null) {
      profileLoadState.setVisibility(View.GONE);
    }

    if (profileLoadMessage != null) {
      profileLoadMessage.setVisibility(View.GONE);
    }

    if (profileRetryButton != null) {
      profileRetryButton.setVisibility(View.GONE);
    }

    if (profileDownloadsButton != null) {
      profileDownloadsButton.setVisibility(View.GONE);
    }

    if (rvProfiles != null) {
      rvProfiles.setVisibility(View.VISIBLE);

      rvProfiles.setAlpha(1f);
    }
  }

  private void showProfileLoadError(String error) {
    String message = cleanError(error, "Unable to load profiles.");

    boolean offlineLike = isOfflineProfileError(message);

    if (chooseTitle != null) {
      chooseTitle.setText(offlineLike ? "You're Offline" : "Profiles Unavailable");
    }

    boolean hasExistingItems = adapter != null && adapter.getItemCount() > 0;

    if (rvProfiles != null) {
      rvProfiles.setVisibility(hasExistingItems ? View.VISIBLE : View.GONE);

      rvProfiles.setAlpha(1f);
    }

    if (profileLoadingIndicator != null) {
      profileLoadingIndicator.hide();
    }

    if (profileLoadMessage != null) {
      profileLoadMessage.setVisibility(View.VISIBLE);

      profileLoadMessage.setText(
          offlineLike
              ? "Streamix can't reach the server right now. You can retry or watch videos already"
                  + " downloaded to this device."
              : message);
    }

    if (profileRetryButton != null) {
      profileRetryButton.setVisibility(View.VISIBLE);
    }

    if (profileDownloadsButton != null) {
      profileDownloadsButton.setVisibility(View.VISIBLE);
    }

    if (profileLoadState != null) {
      profileLoadState.setVisibility(View.VISIBLE);
    }

    if (tvDevice && profileRetryButton != null) {
      profileRetryButton.postDelayed(
          new Runnable() {
            @Override
            public void run() {
              if (profileRetryButton != null
                  && profileRetryButton.getVisibility() == View.VISIBLE) {
                profileRetryButton.requestFocus();
              }
            }
          },
          90L);
    }
  }

  private boolean isExpiredSessionError(String error) {
    String lower = error != null ? error.trim().toLowerCase(java.util.Locale.US) : "";

    return lower.contains("session has expired")
        || lower.contains("session expired")
        || lower.contains("sign in again");
  }

  private boolean isOfflineProfileError(String error) {
    String lower = error != null ? error.trim().toLowerCase(java.util.Locale.US) : "";

    return lower.contains("no internet")
        || lower.contains("connection")
        || lower.contains("temporarily unavailable")
        || lower.contains("taking longer")
        || lower.contains("secure connection");
  }

  private void handleExpiredProfileSession() {
    Toast.makeText(this, "Your Streamix session expired. Please sign in again.", Toast.LENGTH_LONG)
        .show();

    Intent loginIntent = new Intent(this, LoginActivity.class);

    loginIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

    startActivity(loginIntent);
    finish();
  }

  private void openOfflineDownloads() {
    Intent downloadsIntent = new Intent(this, MainActivity.class);

    downloadsIntent.putExtra("open_download_fragment", true);

    downloadsIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

    startActivity(downloadsIntent);
    finish();
  }

  private List<Profile> parseProfiles(JSONObject root) {
    ArrayList<Profile> profiles = new ArrayList<>();

    JSONArray array = extractProfilesArray(root);

    if (array == null) {
      return profiles;
    }

    for (int i = 0; i < array.length(); i++) {
      JSONObject object = array.optJSONObject(i);

      Profile profile = Profile.fromJson(object);

      if (profile == null || !"active".equalsIgnoreCase(profile.getStatus())) {
        continue;
      }

      profiles.add(profile);
    }

    return profiles;
  }

  private JSONArray extractProfilesArray(JSONObject root) {
    if (root == null) {
      return null;
    }

    JSONArray array = root.optJSONArray("profiles");

    if (array != null) {
      return array;
    }

    array = root.optJSONArray("results");

    if (array != null) {
      return array;
    }

    Object data = root.opt("data");

    if (data instanceof JSONArray) {
      return (JSONArray) data;
    }

    if (data instanceof JSONObject) {
      JSONObject dataObject = (JSONObject) data;

      array = dataObject.optJSONArray("profiles");

      if (array != null) {
        return array;
      }

      array = dataObject.optJSONArray("results");

      if (array != null) {
        return array;
      }

      array = dataObject.optJSONArray("items");

      if (array != null) {
        return array;
      }

      array = dataObject.optJSONArray("data");
    }

    return array;
  }

  private void repairSelectedProfileIfNeeded() {
    int selectedId = StreamixSession.getSelectedProfileId(this);

    Profile selected = findRealProfileById(selectedId);

    if (selected != null) {
      /*
       * Refresh locally stored display information in case the
       * profile name/avatar/kids state changed on another device.
       */
      StreamixSession.saveSelectedProfile(this, selected.toJson());

      return;
    }

    Profile fallback = findPrimaryProfile();

    if (fallback == null && !realProfiles.isEmpty()) {
      fallback = realProfiles.get(0);
    }

    if (fallback != null) {
      StreamixSession.saveSelectedProfile(this, fallback.toJson());
    } else {
      StreamixSession.clearSelectedProfile(this);
    }
  }

  private void rebuildDisplayItems(boolean keepEditMode) {
    displayItems.clear();
    displayItems.addAll(realProfiles);

    if (realProfiles.size() < MAX_ACTIVE_PROFILES) {
      displayItems.add(Profile.createAction(Profile.ACTION_ADD, "Add", R.drawable.sx_profile_add));
    }

    displayItems.add(Profile.createAction(Profile.ACTION_EDIT, "Edit", R.drawable.sx_profile_edit));

    adapter.setItems(displayItems);

    adapter.setSelectedProfileId(StreamixSession.getSelectedProfileId(this));

    adapter.setEditMode(keepEditMode);
    updateResponsiveProfileGrid();
  }

  private void startProfilePortal(final Profile profile, final View avatarView) {
    if (profile == null || profile.getId() <= 0 || profilePortalRunning) return;

    if (avatarView == null || avatarView.getWidth() <= 0 || avatarView.getHeight() <= 0) {
      selectProfileAfterPortalCentered(profile);
      return;
    }

    final View root = findViewById(android.R.id.content);
    if (!(root instanceof ViewGroup) || root.getWidth() <= 0 || root.getHeight() <= 0) {
      selectProfileAfterPortalCentered(profile);
      return;
    }

    Bitmap snapshot = captureProfilePortalBitmap(avatarView);
    if (snapshot == null) {
      selectProfileAfterPortalCentered(profile);
      return;
    }

    profilePortalBitmap = snapshot;
    profilePortalMainHandoffPending = false;
    profilePortalMainStartSize = 0;

    profilePortalRunning = true;
    profileHeroHandler.removeCallbacksAndMessages(null);
    if (adaptiveColorAnimator != null) adaptiveColorAnimator.cancel();

    final ViewGroup rootGroup = (ViewGroup) root;
    final int[] rootLocation = new int[2];
    final int[] sourceLocation = new int[2];
    root.getLocationOnScreen(rootLocation);
    avatarView.getLocationOnScreen(sourceLocation);

    profilePortalSource = avatarView;
    profilePortalSourceX = sourceLocation[0] - rootLocation[0];
    profilePortalSourceY = sourceLocation[1] - rootLocation[1];
    profilePortalSourceWidth = avatarView.getWidth();
    profilePortalSourceHeight = avatarView.getHeight();

    profilePortalOverlay = new FrameLayout(this);
    profilePortalOverlay.setClickable(true);
    profilePortalOverlay.setFocusable(true);
    profilePortalOverlay.setClipChildren(false);
    profilePortalOverlay.setClipToPadding(false);

    profilePortalScrim = new View(this);
    profilePortalScrim.setBackgroundColor(Color.BLACK);
    profilePortalScrim.setAlpha(0f);
    profilePortalOverlay.addView(
        profilePortalScrim,
        new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));

    profilePortalAvatar = new ImageView(this);
    profilePortalAvatar.setImageBitmap(snapshot);
    profilePortalAvatar.setScaleType(ImageView.ScaleType.FIT_XY);
    profilePortalAvatar.setX(profilePortalSourceX);
    profilePortalAvatar.setY(profilePortalSourceY);
    profilePortalAvatar.setElevation(dp(tvDevice ? 28 : 20));
    FrameLayout.LayoutParams avatarLp =
        new FrameLayout.LayoutParams(profilePortalSourceWidth, profilePortalSourceHeight);
    profilePortalOverlay.addView(profilePortalAvatar, avatarLp);

    rootGroup.addView(
        profilePortalOverlay,
        new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));

    avatarView.setAlpha(0f);
    applyProfilePortalBlur(true);

    float centerX = (root.getWidth() - profilePortalSourceWidth) / 2f;
    float centerY = (root.getHeight() - profilePortalSourceHeight) / 2f;
    float centerScale = tvDevice ? 1.10f : 1.12f;

    ObjectAnimator moveX =
        ObjectAnimator.ofFloat(profilePortalAvatar, View.X, profilePortalSourceX, centerX);
    ObjectAnimator moveY =
        ObjectAnimator.ofFloat(profilePortalAvatar, View.Y, profilePortalSourceY, centerY);
    ObjectAnimator scaleX =
        ObjectAnimator.ofFloat(profilePortalAvatar, View.SCALE_X, 1f, centerScale);
    ObjectAnimator scaleY =
        ObjectAnimator.ofFloat(profilePortalAvatar, View.SCALE_Y, 1f, centerScale);
    ObjectAnimator dim = ObjectAnimator.ofFloat(profilePortalScrim, View.ALPHA, 0f, 0.58f);

    profilePortalAnimator = new AnimatorSet();
    profilePortalAnimator.playTogether(moveX, moveY, scaleX, scaleY, dim);
    profilePortalAnimator.setDuration(tvDevice ? 420L : 360L);
    profilePortalAnimator.setInterpolator(new DecelerateInterpolator(1.55f));
    profilePortalAnimator.addListener(
        new AnimatorListenerAdapter() {
          @Override
          public void onAnimationEnd(Animator animation) {
            if (!profilePortalRunning || isFinishing() || isDestroyedCompat()) return;
            selectProfileAfterPortalCentered(profile);
          }
        });
    profilePortalAnimator.start();
  }

  private void selectProfileAfterPortalCentered(final Profile profile) {
    if (profile == null || profile.getId() <= 0) {
      restoreProfilePortal();
      return;
    }

    if (profile.isPinProtected()) {
      StreamixProfileUnlockCoordinator.ensureProfileAccess(
          this,
          profile.getId(),
          profile.getName(),
          true,
          new StreamixProfileUnlockCoordinator.Callback() {
            @Override
            public void onGranted() {
              if (isFinishing() || isDestroyedCompat()) return;
              finishProfilePortal(profile);
            }

            @Override
            public void onCancelled() {
              if (!isFinishing() && !isDestroyedCompat()) restoreProfilePortal();
            }

            @Override
            public void onError(String message) {
              if (isFinishing() || isDestroyedCompat()) return;
              Toast.makeText(
                      ChooseProfileActivity.this,
                      message != null && !message.trim().isEmpty()
                          ? message
                          : "Unable to unlock this profile.",
                      Toast.LENGTH_LONG)
                  .show();
              restoreProfilePortal();
            }
          });
      return;
    }

    StreamixProfileAccess.clear();
    finishProfilePortal(profile);
  }

  private Bitmap captureProfilePortalBitmap(View source) {
    if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) return null;
    try {
      Bitmap bitmap =
          Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
      Canvas canvas = new Canvas(bitmap);
      source.draw(canvas);
      return bitmap;
    } catch (Throwable ignored) {
      return null;
    }
  }

  private void finishProfilePortal(final Profile profile) {
    if (!profilePortalRunning || profilePortalOverlay == null || profilePortalAvatar == null) {
      completeProfileSelection(profile);
      return;
    }

    ProfilePortalBurstView burst = new ProfilePortalBurstView(this);
    FrameLayout.LayoutParams burstLp =
        new FrameLayout.LayoutParams(dp(tvDevice ? 300 : 240), dp(tvDevice ? 300 : 240));
    burstLp.gravity = Gravity.TOP | Gravity.START;
    burst.setX(
        profilePortalAvatar.getX()
            + (profilePortalSourceWidth - burstLp.width) / 2f);
    burst.setY(
        profilePortalAvatar.getY()
            + (profilePortalSourceHeight - burstLp.height) / 2f);
    profilePortalOverlay.addView(burst, 1, burstLp);
    burst.startBurst();

    profilePortalAvatar.animate().cancel();
    profilePortalAvatar
        .animate()
        .scaleX(tvDevice ? 1.18f : 1.21f)
        .scaleY(tvDevice ? 1.18f : 1.21f)
        .setDuration(120L)
        .setInterpolator(new DecelerateInterpolator())
        .withEndAction(
            new Runnable() {
              @Override
              public void run() {
                if (profilePortalAvatar == null || !profilePortalRunning) return;

                /*
                 * When this chooser was opened only for a result there is no MainActivity
                 * destination to receive the avatar. Finish with a short cinematic fade.
                 */
                if (returnResultOnly) {
                  /*
                   * The chooser is returning through ProfileActivity, but MainActivity is
                   * still the final visual destination. Preserve the exact avatar snapshot
                   * and portal size in the result so Main can finish the same handoff when
                   * ProfileActivity immediately returns to it.
                   */
                  profilePortalMainHandoffPending = true;
                  profilePortalMainStartSize =
                      Math.max(
                          1,
                          Math.round(
                              Math.max(profilePortalSourceWidth, profilePortalSourceHeight)
                                  * profilePortalAvatar.getScaleX()));

                  synchronized (ChooseProfileActivity.class) {
                    pendingProfilePortalHandoffBitmap = profilePortalBitmap;
                  }

                  AnimatorSet resultOnlyExit = new AnimatorSet();
                  resultOnlyExit.playTogether(
                      ObjectAnimator.ofFloat(
                          profilePortalAvatar,
                          View.ALPHA,
                          profilePortalAvatar.getAlpha(),
                          0f),
                      ObjectAnimator.ofFloat(
                          profilePortalScrim,
                          View.ALPHA,
                          profilePortalScrim.getAlpha(),
                          1f));
                  resultOnlyExit.setDuration(180L);
                  resultOnlyExit.setInterpolator(new DecelerateInterpolator());
                  profilePortalAnimator = resultOnlyExit;
                  resultOnlyExit.addListener(
                      new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                          cleanupProfilePortal(false);
                          completeProfileSelection(profile);
                        }
                      });
                  resultOnlyExit.start();
                  return;
                }

                /*
                 * Do NOT fly toward a guessed top-right coordinate here. MainActivity
                 * owns the real destination View, so keep this avatar centered and let
                 * MainActivity finish the second half of the handoff after its
                 * binding.profileAvatar has actually been measured.
                 */
                profilePortalMainHandoffPending = true;
                profilePortalMainStartSize =
                    Math.max(
                        1,
                        Math.round(
                            Math.max(profilePortalSourceWidth, profilePortalSourceHeight)
                                * profilePortalAvatar.getScaleX()));

                synchronized (ChooseProfileActivity.class) {
                  pendingProfilePortalHandoffBitmap = profilePortalBitmap;
                }

                AnimatorSet handoffHold = new AnimatorSet();
                handoffHold.playTogether(
                    ObjectAnimator.ofFloat(
                        profilePortalScrim,
                        View.ALPHA,
                        profilePortalScrim.getAlpha(),
                        1f),
                    ObjectAnimator.ofFloat(
                        profilePortalAvatar,
                        View.SCALE_X,
                        profilePortalAvatar.getScaleX(),
                        profilePortalAvatar.getScaleX() * 0.985f),
                    ObjectAnimator.ofFloat(
                        profilePortalAvatar,
                        View.SCALE_Y,
                        profilePortalAvatar.getScaleY(),
                        profilePortalAvatar.getScaleY() * 0.985f));
                handoffHold.setDuration(170L);
                handoffHold.setInterpolator(new DecelerateInterpolator());
                profilePortalAnimator = handoffHold;
                handoffHold.addListener(
                    new AnimatorListenerAdapter() {
                      @Override
                      public void onAnimationEnd(Animator animation) {
                        if (!profilePortalRunning || isFinishing() || isDestroyedCompat()) return;
                        completeProfileSelection(profile);
                      }
                    });
                handoffHold.start();
              }
            })
        .start();
  }

  private void restoreProfilePortal() {
    if (!profilePortalRunning) return;

    if (profilePortalOverlay == null || profilePortalAvatar == null) {
      cleanupProfilePortal(true);
      return;
    }

    profilePortalAnimator = new AnimatorSet();
    profilePortalAnimator.playTogether(
        ObjectAnimator.ofFloat(
            profilePortalAvatar, View.X, profilePortalAvatar.getX(), profilePortalSourceX),
        ObjectAnimator.ofFloat(
            profilePortalAvatar, View.Y, profilePortalAvatar.getY(), profilePortalSourceY),
        ObjectAnimator.ofFloat(profilePortalAvatar, View.SCALE_X, profilePortalAvatar.getScaleX(), 1f),
        ObjectAnimator.ofFloat(profilePortalAvatar, View.SCALE_Y, profilePortalAvatar.getScaleY(), 1f),
        ObjectAnimator.ofFloat(profilePortalScrim, View.ALPHA, profilePortalScrim.getAlpha(), 0f));
    profilePortalAnimator.setDuration(tvDevice ? 300L : 260L);
    profilePortalAnimator.setInterpolator(new DecelerateInterpolator(1.4f));
    profilePortalAnimator.addListener(
        new AnimatorListenerAdapter() {
          @Override
          public void onAnimationEnd(Animator animation) {
            cleanupProfilePortal(true);
          }
        });
    profilePortalAnimator.start();
  }

  private void cleanupProfilePortal(boolean restoreSource) {
    if (profilePortalAnimator != null) {
      profilePortalAnimator.removeAllListeners();
      profilePortalAnimator.cancel();
      profilePortalAnimator = null;
    }

    applyProfilePortalBlur(false);

    if (restoreSource && profilePortalSource != null) {
      profilePortalSource.setAlpha(1f);
    }

    if (profilePortalOverlay != null) {
      try {
        ViewGroup parent = (ViewGroup) profilePortalOverlay.getParent();
        if (parent != null) parent.removeView(profilePortalOverlay);
      } catch (Throwable ignored) {
      }
    }

    profilePortalOverlay = null;
    profilePortalAvatar = null;
    profilePortalScrim = null;
    profilePortalSource = null;
    profilePortalBitmap = null;
    profilePortalRunning = false;

    if (restoreSource || !profilePortalMainHandoffPending) {
      synchronized (ChooseProfileActivity.class) {
        pendingProfilePortalHandoffBitmap = null;
      }
    }

    if (activityResumed && profileHeroStarted && !profileHeroItems.isEmpty()) {
      scheduleNextProfileHero();
    } else if (activityResumed && !profileHeroStarted && !heroTrendingLoading) {
      loadCinematicProfileHeroes();
    }
  }

  private void applyProfilePortalBlur(boolean enabled) {
    if (profilePageRoot == null) return;

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      try {
        profilePageRoot.setRenderEffect(
            enabled
                ? android.graphics.RenderEffect.createBlurEffect(
                    dp(16), dp(16), android.graphics.Shader.TileMode.CLAMP)
                : null);
      } catch (Throwable ignored) {
      }
    }

    profilePageRoot.animate().cancel();
    profilePageRoot
        .animate()
        .scaleX(enabled ? 0.985f : 1f)
        .scaleY(enabled ? 0.985f : 1f)
        .setDuration(enabled ? 300L : 220L)
        .setInterpolator(new DecelerateInterpolator())
        .start();
  }

  private static final class ProfilePortalBurstView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float progress = 0f;

    ProfilePortalBurstView(Context context) {
      super(context);
      setWillNotDraw(false);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void startBurst() {
      ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
      animator.setDuration(430L);
      animator.setInterpolator(new DecelerateInterpolator());
      animator.addUpdateListener(
          animation -> {
            progress = (Float) animation.getAnimatedValue();
            invalidate();
          });
      animator.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      float cx = getWidth() / 2f;
      float cy = getHeight() / 2f;
      float maxRadius = Math.min(getWidth(), getHeight()) * 0.46f;
      float radius = maxRadius * progress;

      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(Math.max(2f, getWidth() * 0.012f * (1f - progress)));
      paint.setColor(Color.argb((int) (220 * (1f - progress)), 213, 234, 50));
      canvas.drawCircle(cx, cy, radius, paint);

      paint.setStrokeWidth(Math.max(1.5f, getWidth() * 0.007f));
      paint.setColor(Color.argb((int) (185 * (1f - progress)), 255, 255, 255));
      for (int i = 0; i < 12; i++) {
        double angle = Math.toRadians(i * 30d);
        float inner = radius * 0.72f;
        float outer = radius * (1.06f + (i % 3) * 0.06f);
        canvas.drawLine(
            cx + (float) Math.cos(angle) * inner,
            cy + (float) Math.sin(angle) * inner,
            cx + (float) Math.cos(angle) * outer,
            cy + (float) Math.sin(angle) * outer,
            paint);
      }
    }
  }

  private void completeProfileSelection(Profile profile) {
    if (profile == null || profile.getId() <= 0) {
      return;
    }

    /*
     * For a protected profile, the coordinator has already activated the
     * target profile token before this call. The current StreamixSession
     * implementation preserves that freshly-authorized target token while
     * changing the selected profile ID.
     */
    StreamixSession.saveSelectedProfile(this, profile.toJson());

    Intent result = new Intent();
    result.putExtra(EXTRA_PROFILE_CHANGED, true);
    result.putExtra(EXTRA_PROFILE_ID, profile.getId());

    if (profilePortalMainHandoffPending) {
      result.putExtra(EXTRA_PROFILE_PORTAL_HANDOFF, true);
      result.putExtra(EXTRA_PROFILE_PORTAL_START_SIZE, profilePortalMainStartSize);
    }

    setResult(RESULT_OK, result);

    if (returnResultOnly) {
      finish();
      return;
    }

    openMainForSelectedProfile();
  }

  private void openMainForSelectedProfile() {

    Intent mainIntent = new Intent(this, MainActivity.class);

    /*
     * A profile switch changes the profile header used by watchlist,
     * progress, Continue Watching and downloads. Recreating MainActivity
     * avoids any old fragment/adapter continuing to show the previous
     * profile's cached UI.
     */

    mainIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);

    mainIntent.putExtra("profile_switched", true);

    mainIntent.putExtra(EXTRA_PROFILE_ID, StreamixSession.getSelectedProfileId(this));

    if (profilePortalMainHandoffPending) {
      mainIntent.putExtra(EXTRA_PROFILE_PORTAL_HANDOFF, true);
      mainIntent.putExtra(EXTRA_PROFILE_PORTAL_START_SIZE, profilePortalMainStartSize);
    }

    startActivity(mainIntent);
    overridePendingTransition(0, 0);

    finish();
  }

  // ============================================================
  // CREATE / EDIT / DELETE
  // ============================================================

  private void showCreateProfileDialog() {
    if (isFinishing() || isDestroyedCompat()) {
      return;
    }

    if (createProfileDialog != null && createProfileDialog.isShowing()) {
      return;
    }

    final ProfileEditorViews editor = createProfileEditorViews(null);

    createProfileDialog = new Dialog(this);

    createProfileDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

    createProfileDialog.setCancelable(true);

    createProfileDialog.setCanceledOnTouchOutside(!tvDevice);

    FrameLayout scene = new FrameLayout(this);

    scene.setPadding(
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16));

    final LinearLayout card = new LinearLayout(this);

    card.setOrientation(LinearLayout.VERTICAL);

    card.setPadding(
        dp(tvDevice ? 30 : 24),
        dp(tvDevice ? 28 : 24),
        dp(tvDevice ? 30 : 24),
        dp(tvDevice ? 24 : 22));

    GradientDrawable cardBackground = new GradientDrawable();

    cardBackground.setShape(GradientDrawable.RECTANGLE);

    cardBackground.setColor(Color.parseColor("#F20C0F13"));

    cardBackground.setCornerRadius(dp(tvDevice ? 22 : 20));

    cardBackground.setStroke(dp(1), Color.parseColor("#3B4048"));

    card.setBackground(cardBackground);

    TextView eyebrow = new TextView(this);

    eyebrow.setText("NEW PROFILE");

    eyebrow.setTextColor(Color.parseColor("#D5EA32"));

    eyebrow.setTextSize(tvDevice ? 12f : 11f);

    eyebrow.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
      eyebrow.setLetterSpacing(0.12f);
    }

    card.addView(
        eyebrow,
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    TextView title = new TextView(this);

    title.setText("Create a Streamix profile");

    title.setTextColor(Color.WHITE);

    title.setTextSize(tvDevice ? 25f : 22f);

    title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    LinearLayout.LayoutParams titleParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    titleParams.topMargin = dp(7);

    card.addView(title, titleParams);

    TextView subtitle = new TextView(this);

    subtitle.setText("Give this viewer their own watchlist, progress and recommendations.");

    subtitle.setTextColor(Color.parseColor("#A9ADB4"));

    subtitle.setTextSize(tvDevice ? 15f : 13.5f);

    subtitle.setLineSpacing(0f, 1.08f);

    LinearLayout.LayoutParams subtitleParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    subtitleParams.topMargin = dp(7);

    card.addView(subtitle, subtitleParams);

    /*
     * Reuse the exact profile editor controls already used by create/edit
     * so the API payload and maturity semantics stay unchanged. Only the
     * visual shell and focus treatment are upgraded.
     */
    editor.root.setPadding(0, 0, 0, 0);

    editor.name.setPadding(dp(16), 0, dp(16), 0);

    editor.name.setMinHeight(dp(tvDevice ? 54 : 50));

    editor.name.setBackground(createFancyProfileFieldBackground(false));

    editor.name.setSelectAllOnFocus(false);

    editor.name.setOnFocusChangeListener(
        new View.OnFocusChangeListener() {
          @Override
          public void onFocusChange(View view, boolean hasFocus) {
            editor.name.setBackground(createFancyProfileFieldBackground(hasFocus));
          }
        });

    if (editor.maturity != null) {
      editor.maturity.setBackground(createFancyProfileFieldBackground(false));

      editor.maturity.setPadding(dp(12), 0, dp(12), 0);

      editor.maturity.setFocusable(true);
    }

    LinearLayout.LayoutParams editorParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    editorParams.topMargin = dp(tvDevice ? 22 : 18);

    card.addView(editor.root, editorParams);

    LinearLayout actions = new LinearLayout(this);

    actions.setOrientation(LinearLayout.HORIZONTAL);

    actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

    LinearLayout.LayoutParams actionsParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    actionsParams.topMargin = dp(tvDevice ? 24 : 20);

    card.addView(actions, actionsParams);

    final TextView cancelButton = createFancyProfileAction("Cancel", false);

    final TextView createButton = createFancyProfileAction("Create profile", true);

    LinearLayout.LayoutParams cancelParams =
        new LinearLayout.LayoutParams(0, dp(tvDevice ? 52 : 48), 1f);

    LinearLayout.LayoutParams createParams =
        new LinearLayout.LayoutParams(0, dp(tvDevice ? 52 : 48), 1f);

    createParams.leftMargin = dp(10);

    actions.addView(cancelButton, cancelParams);

    actions.addView(createButton, createParams);

    StreamixProfileUi.attachDialogCard(this, scene, card, tvDevice);

    createProfileDialog.setContentView(scene);

    Window window = createProfileDialog.getWindow();

    if (window != null) {
      window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));

      window.setLayout(
          WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);

      WindowManager.LayoutParams params = window.getAttributes();

      params.dimAmount = 0.76f;

      window.setAttributes(params);

      window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

      window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    cancelButton.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            if (createProfileDialog != null && createProfileDialog.isShowing()) {
              createProfileDialog.dismiss();
            }
          }
        });

    createButton.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            String name = editor.name.getText().toString().trim();

            if (name.isEmpty()) {
              editor.name.setError("Enter a profile name");

              editor.name.requestFocus();
              return;
            }

            createProfile(
                createProfileDialog,
                createButton,
                cancelButton,
                name,
                editor.kids.isChecked(),
                selectedMaturity(editor.maturity));
          }
        });

    createProfileDialog.setOnDismissListener(
        new DialogInterface.OnDismissListener() {
          @Override
          public void onDismiss(DialogInterface dialog) {
            createProfileDialog = null;
          }
        });

    createProfileDialog.show();

    card.setAlpha(0f);

    card.setScaleX(0.94f);

    card.setScaleY(0.94f);

    card.animate()
        .alpha(1f)
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(220L)
        .setInterpolator(new DecelerateInterpolator())
        .start();

    if (tvDevice) {
      editor.name.post(
          new Runnable() {
            @Override
            public void run() {
              editor.name.requestFocus();
            }
          });
    }
  }

  private TextView createFancyProfileAction(String text, final boolean primary) {
    final TextView button = new TextView(this);

    button.setText(text);

    button.setGravity(Gravity.CENTER);

    button.setTextSize(tvDevice ? 15f : 14f);

    button.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    button.setTextColor(primary ? Color.BLACK : Color.WHITE);

    button.setClickable(true);

    button.setFocusable(true);

    button.setFocusableInTouchMode(false);

    button.setBackground(createFancyProfileActionBackground(primary, false));

    button.setOnFocusChangeListener(
        new View.OnFocusChangeListener() {
          @Override
          public void onFocusChange(View view, boolean hasFocus) {
            button.setBackground(createFancyProfileActionBackground(primary, hasFocus));

            button.animate().cancel();

            button
                .animate()
                .scaleX(hasFocus ? 1.035f : 1f)
                .scaleY(hasFocus ? 1.035f : 1f)
                .setDuration(120L)
                .start();
          }
        });

    return button;
  }

  private GradientDrawable createFancyProfileActionBackground(boolean primary, boolean focused) {
    GradientDrawable drawable = new GradientDrawable();

    drawable.setShape(GradientDrawable.RECTANGLE);

    drawable.setCornerRadius(dp(tvDevice ? 13 : 12));

    if (primary) {
      drawable.setColor(focused ? Color.parseColor("#E7F85D") : Color.parseColor("#D5EA32"));

      drawable.setStroke(
          dp(focused ? 2 : 1), focused ? Color.WHITE : Color.parseColor("#70FFFFFF"));

    } else {
      drawable.setColor(focused ? Color.parseColor("#282D33") : Color.parseColor("#171B20"));

      drawable.setStroke(
          dp(focused ? 2 : 1), focused ? Color.parseColor("#D5EA32") : Color.parseColor("#3B4048"));
    }

    return drawable;
  }

  private GradientDrawable createFancyProfileFieldBackground(boolean focused) {
    GradientDrawable drawable = new GradientDrawable();

    drawable.setShape(GradientDrawable.RECTANGLE);

    drawable.setCornerRadius(dp(tvDevice ? 12 : 11));

    drawable.setColor(focused ? Color.parseColor("#20252A") : Color.parseColor("#15191E"));

    drawable.setStroke(
        dp(focused ? 2 : 1), focused ? Color.parseColor("#D5EA32") : Color.parseColor("#353A42"));

    return drawable;
  }

  private void createProfile(
      final Dialog dialog,
      final TextView createButton,
      final TextView cancelButton,
      String name,
      boolean kids,
      String maturityRating) {
    if (accountApi == null || dialog == null) {
      return;
    }

    try {
      JSONObject body = new JSONObject();

      body.put("name", name);

      body.put("avatar_id", JSONObject.NULL);

      body.put("avatar_url", JSONObject.NULL);

      body.put("is_kids", kids);

      body.put("maturity_rating", kids ? maturityRating : JSONObject.NULL);

      setCreateProfileDialogWorking(createButton, cancelButton, true);

      accountApi.createProfile(
          body,
          new StreamixAccountApiClient.Callback<JSONObject>() {
            @Override
            public void onSuccess(JSONObject result) {
              if (isFinishing() || isDestroyedCompat()) {
                return;
              }

              try {
                if (dialog.isShowing()) {
                  dialog.dismiss();
                }
              } catch (Exception ignored) {
              }

              Toast.makeText(ChooseProfileActivity.this, "Profile created", Toast.LENGTH_SHORT)
                  .show();

              loadProfiles(false);
            }

            @Override
            public void onError(String error) {
              if (isFinishing() || isDestroyedCompat()) {
                return;
              }

              setCreateProfileDialogWorking(createButton, cancelButton, false);

              Toast.makeText(
                      ChooseProfileActivity.this,
                      cleanError(error, "Unable to create profile."),
                      Toast.LENGTH_LONG)
                  .show();
            }
          });

    } catch (Exception e) {
      setCreateProfileDialogWorking(createButton, cancelButton, false);

      Toast.makeText(this, "Unable to create profile.", Toast.LENGTH_LONG).show();
    }
  }

  private void setCreateProfileDialogWorking(
      TextView createButton, TextView cancelButton, boolean working) {
    if (createButton != null) {
      createButton.setEnabled(!working);

      createButton.setAlpha(working ? 0.62f : 1f);

      createButton.setText(working ? "Creating…" : "Create profile");
    }

    if (cancelButton != null) {
      cancelButton.setEnabled(!working);

      cancelButton.setAlpha(working ? 0.55f : 1f);
    }
  }

  private void showEditProfileDialog(final Profile profile) {
    if (profile == null || isFinishing() || isDestroyedCompat()) {
      return;
    }

    if (editProfileDialog != null && editProfileDialog.isShowing()) {
      return;
    }

    final ProfileEditorViews editor = createProfileEditorViews(profile);

    styleProfileEditorForCustomDialog(editor);

    editProfileDialog = new Dialog(this);

    editProfileDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

    editProfileDialog.setCancelable(true);

    editProfileDialog.setCanceledOnTouchOutside(!tvDevice);

    FrameLayout scene = new FrameLayout(this);

    scene.setPadding(
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16));

    final LinearLayout card = createProfileEditorDialogCard();

    TextView eyebrow = new TextView(this);

    eyebrow.setText(profile.isPrimary() ? "PRIMARY PROFILE" : "MANAGE PROFILE");

    eyebrow.setTextColor(Color.parseColor("#D5EA32"));

    eyebrow.setTextSize(tvDevice ? 12f : 11f);

    eyebrow.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
      eyebrow.setLetterSpacing(0.12f);
    }

    card.addView(eyebrow);

    TextView title = new TextView(this);

    title.setText(profile.isPrimary() ? "Edit primary profile" : "Edit profile");

    title.setTextColor(Color.WHITE);

    title.setTextSize(tvDevice ? 25f : 22f);

    title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    LinearLayout.LayoutParams titleParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    titleParams.topMargin = dp(7);

    card.addView(title, titleParams);

    TextView subtitle = new TextView(this);

    subtitle.setText(
        profile.isPrimary()
            ? "Update the main profile name and viewing preferences."
            : "Update this viewer's name, kids mode and maturity limit.");

    subtitle.setTextColor(Color.parseColor("#A9ADB4"));

    subtitle.setTextSize(tvDevice ? 15f : 13.5f);

    subtitle.setLineSpacing(0f, 1.08f);

    LinearLayout.LayoutParams subtitleParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    subtitleParams.topMargin = dp(7);

    card.addView(subtitle, subtitleParams);

    LinearLayout.LayoutParams editorParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    editorParams.topMargin = dp(tvDevice ? 22 : 18);

    card.addView(editor.root, editorParams);

    LinearLayout actions = new LinearLayout(this);

    actions.setOrientation(LinearLayout.HORIZONTAL);

    actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

    LinearLayout.LayoutParams actionsParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    actionsParams.topMargin = dp(tvDevice ? 24 : 20);

    card.addView(actions, actionsParams);

    final TextView cancelButton = createFancyProfileAction("Cancel", false);

    final TextView saveButton = createFancyProfileAction("Save changes", true);

    LinearLayout.LayoutParams cancelParams =
        new LinearLayout.LayoutParams(0, dp(tvDevice ? 52 : 48), 1f);

    LinearLayout.LayoutParams saveParams =
        new LinearLayout.LayoutParams(0, dp(tvDevice ? 52 : 48), 1f);

    saveParams.leftMargin = dp(10);

    actions.addView(cancelButton, cancelParams);

    actions.addView(saveButton, saveParams);

    final TextView deleteButton;

    if (!profile.isPrimary()) {
      deleteButton = createDestructiveProfileAction("Delete profile");

      LinearLayout.LayoutParams deleteParams =
          new LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.MATCH_PARENT, dp(tvDevice ? 50 : 46));

      deleteParams.topMargin = dp(10);

      card.addView(deleteButton, deleteParams);
    } else {
      deleteButton = null;
    }

    StreamixProfileUi.attachDialogCard(this, scene, card, tvDevice);

    editProfileDialog.setContentView(scene);

    configureCustomProfileDialogWindow(editProfileDialog, 0.76f);

    cancelButton.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            if (editProfileDialog != null && editProfileDialog.isShowing()) {
              editProfileDialog.dismiss();
            }
          }
        });

    saveButton.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            String name = editor.name.getText().toString().trim();

            if (name.isEmpty()) {
              editor.name.setError("Enter a profile name");

              editor.name.requestFocus();
              return;
            }

            updateProfile(
                editProfileDialog,
                saveButton,
                cancelButton,
                deleteButton,
                profile,
                name,
                editor.kids.isChecked(),
                selectedMaturity(editor.maturity));
          }
        });

    if (deleteButton != null) {
      deleteButton.setOnClickListener(
          new View.OnClickListener() {
            @Override
            public void onClick(View view) {
              showDeleteProfileConfirmation(editProfileDialog, profile);
            }
          });
    }

    wireProfileDialogHorizontalDpad(cancelButton, saveButton);

    if (tvDevice && deleteButton != null) {
      saveButton.setOnKeyListener(
          new View.OnKeyListener() {
            @Override
            public boolean onKey(View view, int keyCode, android.view.KeyEvent event) {
              if (event == null || event.getAction() != android.view.KeyEvent.ACTION_DOWN) {
                return false;
              }

              if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
                cancelButton.requestFocus();
                return true;
              }

              if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                deleteButton.requestFocus();
                return true;
              }

              if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                  || keyCode == android.view.KeyEvent.KEYCODE_ENTER) {
                view.performClick();
                return true;
              }

              return false;
            }
          });

      deleteButton.setOnKeyListener(
          new View.OnKeyListener() {
            @Override
            public boolean onKey(View view, int keyCode, android.view.KeyEvent event) {
              if (event == null || event.getAction() != android.view.KeyEvent.ACTION_DOWN) {
                return false;
              }

              if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP) {
                saveButton.requestFocus();
                return true;
              }

              if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                  || keyCode == android.view.KeyEvent.KEYCODE_ENTER) {
                view.performClick();
                return true;
              }

              return false;
            }
          });
    }

    editProfileDialog.setOnDismissListener(
        new DialogInterface.OnDismissListener() {
          @Override
          public void onDismiss(DialogInterface dialog) {
            editProfileDialog = null;
          }
        });

    editProfileDialog.show();

    animateProfileDialogCard(card);

    if (tvDevice) {
      editor.name.post(
          new Runnable() {
            @Override
            public void run() {
              editor.name.requestFocus();
            }
          });
    }
  }

  private LinearLayout createProfileEditorDialogCard() {
    LinearLayout card = new LinearLayout(this);

    card.setOrientation(LinearLayout.VERTICAL);

    card.setPadding(
        dp(tvDevice ? 30 : 24),
        dp(tvDevice ? 28 : 24),
        dp(tvDevice ? 30 : 24),
        dp(tvDevice ? 24 : 22));

    GradientDrawable background = new GradientDrawable();

    background.setShape(GradientDrawable.RECTANGLE);

    background.setColor(Color.parseColor("#F20C0F13"));

    background.setCornerRadius(dp(tvDevice ? 22 : 20));

    background.setStroke(dp(1), Color.parseColor("#3B4048"));

    card.setBackground(background);

    return card;
  }

  private void styleProfileEditorForCustomDialog(final ProfileEditorViews editor) {
    if (editor == null) {
      return;
    }

    editor.root.setPadding(0, 0, 0, 0);

    editor.name.setPadding(dp(16), 0, dp(16), 0);

    editor.name.setMinHeight(dp(tvDevice ? 54 : 50));

    editor.name.setBackground(createFancyProfileFieldBackground(false));

    editor.name.setOnFocusChangeListener(
        new View.OnFocusChangeListener() {
          @Override
          public void onFocusChange(View view, boolean hasFocus) {
            editor.name.setBackground(createFancyProfileFieldBackground(hasFocus));
          }
        });

    if (editor.maturity != null) {
      editor.maturity.setBackground(createFancyProfileFieldBackground(false));

      editor.maturity.setPadding(dp(12), 0, dp(12), 0);

      editor.maturity.setFocusable(true);
    }
  }

  private void configureCustomProfileDialogWindow(Dialog dialog, float dimAmount) {
    if (dialog == null) {
      return;
    }

    Window window = dialog.getWindow();

    if (window == null) {
      return;
    }

    window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));

    window.setLayout(
        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);

    WindowManager.LayoutParams params = window.getAttributes();

    params.dimAmount = dimAmount;

    window.setAttributes(params);

    window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  }

  private void animateProfileDialogCard(View card) {
    if (card == null) {
      return;
    }

    card.setAlpha(0f);

    card.setScaleX(0.94f);

    card.setScaleY(0.94f);

    card.animate()
        .alpha(1f)
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(220L)
        .setInterpolator(new DecelerateInterpolator())
        .start();
  }

  private TextView createDestructiveProfileAction(String text) {
    final TextView button = new TextView(this);

    button.setText(text);

    button.setGravity(Gravity.CENTER);

    button.setTextSize(tvDevice ? 15f : 14f);

    button.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    button.setTextColor(Color.parseColor("#FF8585"));

    button.setClickable(true);

    button.setFocusable(true);

    button.setFocusableInTouchMode(false);

    button.setBackground(createDestructiveProfileBackground(false));

    button.setOnFocusChangeListener(
        new View.OnFocusChangeListener() {
          @Override
          public void onFocusChange(View view, boolean hasFocus) {
            button.setBackground(createDestructiveProfileBackground(hasFocus));

            button.animate().cancel();

            button
                .animate()
                .scaleX(hasFocus ? 1.03f : 1f)
                .scaleY(hasFocus ? 1.03f : 1f)
                .setDuration(120L)
                .start();
          }
        });

    return button;
  }

  private GradientDrawable createDestructiveProfileBackground(boolean focused) {
    GradientDrawable drawable = new GradientDrawable();

    drawable.setShape(GradientDrawable.RECTANGLE);

    drawable.setCornerRadius(dp(tvDevice ? 13 : 12));

    drawable.setColor(focused ? Color.parseColor("#3A2024") : Color.parseColor("#20171A"));

    drawable.setStroke(
        dp(focused ? 2 : 1), focused ? Color.parseColor("#FF7777") : Color.parseColor("#613238"));

    return drawable;
  }

  private void wireProfileDialogHorizontalDpad(final View left, final View right) {
    if (!tvDevice || left == null || right == null) {
      return;
    }

    left.setOnKeyListener(
        new View.OnKeyListener() {
          @Override
          public boolean onKey(View view, int keyCode, android.view.KeyEvent event) {
            if (event == null || event.getAction() != android.view.KeyEvent.ACTION_DOWN) {
              return false;
            }

            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
              right.requestFocus();
              return true;
            }

            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == android.view.KeyEvent.KEYCODE_ENTER) {
              view.performClick();
              return true;
            }

            return false;
          }
        });

    right.setOnKeyListener(
        new View.OnKeyListener() {
          @Override
          public boolean onKey(View view, int keyCode, android.view.KeyEvent event) {
            if (event == null || event.getAction() != android.view.KeyEvent.ACTION_DOWN) {
              return false;
            }

            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT) {
              left.requestFocus();
              return true;
            }

            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == android.view.KeyEvent.KEYCODE_ENTER) {
              view.performClick();
              return true;
            }

            return false;
          }
        });
  }

  private void updateProfile(
      final Dialog dialog,
      final TextView saveButton,
      final TextView cancelButton,
      final TextView deleteButton,
      final Profile profile,
      final String name,
      final boolean kids,
      final String maturityRating) {
    if (accountApi == null || profile == null || dialog == null) {
      return;
    }

    setEditProfileDialogWorking(saveButton, cancelButton, deleteButton, true);

    accountApi.updateProfile(
        profile.getId(),
        profile.buildUpdatePayload(name, kids, maturityRating),
        new StreamixAccountApiClient.Callback<JSONObject>() {
          @Override
          public void onSuccess(JSONObject result) {
            if (isFinishing() || isDestroyedCompat()) {
              return;
            }

            if (StreamixSession.getSelectedProfileId(ChooseProfileActivity.this)
                == profile.getId()) {
              StreamixSession.saveSelectedProfile(
                  ChooseProfileActivity.this,
                  profile.getId(),
                  name,
                  profile.getAvatarUrl(),
                  kids,
                  kids ? maturityRating : "",
                  StreamixSession.isSelectedProfilePinProtected(ChooseProfileActivity.this),
                  StreamixSession.isSelectedProfileCurrentDeviceTrusted(
                      ChooseProfileActivity.this));

              Intent changedResult = new Intent();
              changedResult.putExtra(EXTRA_PROFILE_CHANGED, true);
              changedResult.putExtra(EXTRA_PROFILE_ID, profile.getId());
              setResult(RESULT_OK, changedResult);
            }

            try {
              if (dialog.isShowing()) {
                dialog.dismiss();
              }
            } catch (Exception ignored) {
            }

            Toast.makeText(ChooseProfileActivity.this, "Profile updated", Toast.LENGTH_SHORT)
                .show();

            loadProfiles(true);
          }

          @Override
          public void onError(String error) {
            if (isFinishing() || isDestroyedCompat()) {
              return;
            }

            setEditProfileDialogWorking(saveButton, cancelButton, deleteButton, false);

            Toast.makeText(
                    ChooseProfileActivity.this,
                    cleanError(error, "Unable to update profile."),
                    Toast.LENGTH_LONG)
                .show();
          }
        });
  }

  private void setEditProfileDialogWorking(
      TextView saveButton, TextView cancelButton, TextView deleteButton, boolean working) {
    if (saveButton != null) {
      saveButton.setEnabled(!working);

      saveButton.setAlpha(working ? 0.62f : 1f);

      saveButton.setText(working ? "Saving…" : "Save changes");
    }

    if (cancelButton != null) {
      cancelButton.setEnabled(!working);

      cancelButton.setAlpha(working ? 0.55f : 1f);
    }

    if (deleteButton != null) {
      deleteButton.setEnabled(!working);

      deleteButton.setAlpha(working ? 0.55f : 1f);
    }
  }

  private void showDeleteProfileConfirmation(final Dialog editDialog, final Profile profile) {
    if (profile == null || profile.isPrimary() || isFinishing() || isDestroyedCompat()) {
      return;
    }

    if (deleteProfileDialog != null && deleteProfileDialog.isShowing()) {
      return;
    }

    deleteProfileDialog = new Dialog(this);

    deleteProfileDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

    deleteProfileDialog.setCancelable(true);

    deleteProfileDialog.setCanceledOnTouchOutside(!tvDevice);

    FrameLayout scene = new FrameLayout(this);

    scene.setPadding(
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16),
        dp(tvDevice ? 28 : 16));

    final LinearLayout card = createProfileEditorDialogCard();

    TextView eyebrow = new TextView(this);

    eyebrow.setText("REMOVE PROFILE");

    eyebrow.setTextColor(Color.parseColor("#FF8585"));

    eyebrow.setTextSize(tvDevice ? 12f : 11f);

    eyebrow.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    card.addView(eyebrow);

    TextView title = new TextView(this);

    title.setText("Delete " + profile.getName() + "?");

    title.setTextColor(Color.WHITE);

    title.setTextSize(tvDevice ? 24f : 21f);

    title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);

    LinearLayout.LayoutParams titleParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    titleParams.topMargin = dp(8);

    card.addView(title, titleParams);

    TextView message = new TextView(this);

    message.setText(
        "This removes this profile and its profile-specific Streamix data. This action cannot be"
            + " undone.");

    message.setTextColor(Color.parseColor("#A9ADB4"));

    message.setTextSize(tvDevice ? 15f : 14f);

    message.setLineSpacing(0f, 1.08f);

    LinearLayout.LayoutParams messageParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    messageParams.topMargin = dp(10);

    card.addView(message, messageParams);

    LinearLayout actions = new LinearLayout(this);

    actions.setOrientation(LinearLayout.HORIZONTAL);

    LinearLayout.LayoutParams rowParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    rowParams.topMargin = dp(tvDevice ? 24 : 20);

    card.addView(actions, rowParams);

    final TextView cancelDelete = createFancyProfileAction("Cancel", false);

    final TextView confirmDelete = createDestructiveProfileAction("Delete profile");

    LinearLayout.LayoutParams leftParams =
        new LinearLayout.LayoutParams(0, dp(tvDevice ? 52 : 48), 1f);

    LinearLayout.LayoutParams rightParams =
        new LinearLayout.LayoutParams(0, dp(tvDevice ? 52 : 48), 1f);

    rightParams.leftMargin = dp(10);

    actions.addView(cancelDelete, leftParams);

    actions.addView(confirmDelete, rightParams);

    StreamixProfileUi.attachDialogCard(this, scene, card, tvDevice);

    deleteProfileDialog.setContentView(scene);

    configureCustomProfileDialogWindow(deleteProfileDialog, 0.82f);

    cancelDelete.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            if (deleteProfileDialog != null && deleteProfileDialog.isShowing()) {
              deleteProfileDialog.dismiss();
            }
          }
        });

    confirmDelete.setOnClickListener(
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            deleteProfile(editDialog, deleteProfileDialog, confirmDelete, cancelDelete, profile);
          }
        });

    wireProfileDialogHorizontalDpad(cancelDelete, confirmDelete);

    deleteProfileDialog.setOnDismissListener(
        new DialogInterface.OnDismissListener() {
          @Override
          public void onDismiss(DialogInterface dialog) {
            deleteProfileDialog = null;
          }
        });

    deleteProfileDialog.show();

    animateProfileDialogCard(card);

    if (tvDevice) {
      cancelDelete.post(
          new Runnable() {
            @Override
            public void run() {
              cancelDelete.requestFocus();
            }
          });
    }
  }

  private void deleteProfile(
      final Dialog editDialog,
      final Dialog confirmDialog,
      final TextView deleteButton,
      final TextView cancelButton,
      final Profile profile) {
    if (accountApi == null || profile == null || profile.isPrimary()) {
      return;
    }

    setDeleteProfileDialogWorking(deleteButton, cancelButton, true);

    accountApi.deleteProfile(
        profile.getId(),
        new StreamixAccountApiClient.Callback<Boolean>() {
          @Override
          public void onSuccess(Boolean result) {
            if (isFinishing() || isDestroyedCompat()) {
              return;
            }

            if (StreamixSession.getSelectedProfileId(ChooseProfileActivity.this)
                == profile.getId()) {
              StreamixSession.clearSelectedProfile(ChooseProfileActivity.this);
            }

            try {
              if (confirmDialog != null && confirmDialog.isShowing()) {
                confirmDialog.dismiss();
              }
            } catch (Exception ignored) {
            }

            try {
              if (editDialog != null && editDialog.isShowing()) {
                editDialog.dismiss();
              }
            } catch (Exception ignored) {
            }

            Toast.makeText(ChooseProfileActivity.this, "Profile deleted", Toast.LENGTH_SHORT)
                .show();

            loadProfiles(false);
          }

          @Override
          public void onError(String error) {
            if (isFinishing() || isDestroyedCompat()) {
              return;
            }

            setDeleteProfileDialogWorking(deleteButton, cancelButton, false);

            Toast.makeText(
                    ChooseProfileActivity.this,
                    cleanError(error, "Unable to delete profile."),
                    Toast.LENGTH_LONG)
                .show();
          }
        });
  }

  private void setDeleteProfileDialogWorking(
      TextView deleteButton, TextView cancelButton, boolean working) {
    if (deleteButton != null) {
      deleteButton.setEnabled(!working);

      deleteButton.setAlpha(working ? 0.62f : 1f);

      deleteButton.setText(working ? "Deleting…" : "Delete profile");
    }

    if (cancelButton != null) {
      cancelButton.setEnabled(!working);

      cancelButton.setAlpha(working ? 0.55f : 1f);
    }
  }

  private ProfileEditorViews createProfileEditorViews(Profile profile) {
    final ProfileEditorViews result = new ProfileEditorViews();

    LinearLayout root = new LinearLayout(this);

    root.setOrientation(LinearLayout.VERTICAL);

    int horizontal = dp(22);

    root.setPadding(horizontal, dp(8), horizontal, dp(4));

    EditText name = new EditText(this);

    name.setSingleLine(true);
    name.setMinHeight(dp(48));
    name.setFilters(
        new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(120)});

    name.setHint("Profile name");
    name.setContentDescription("Profile name");

    name.setTextColor(Color.WHITE);

    name.setHintTextColor(Color.parseColor("#96969B"));

    name.setTextSize(tvDevice ? 18f : 16f);

    if (profile != null) {
      name.setText(profile.getName());

      name.setSelection(name.getText().length());
    }

    root.addView(
        name,
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    CheckBox kids = new CheckBox(this);

    kids.setText("Kids profile");
    kids.setButtonTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#D5EA32")));
    kids.setMinHeight(dp(48));

    kids.setTextColor(Color.WHITE);

    kids.setTextSize(14f);

    if (profile != null) {
      kids.setChecked(profile.isKids());
    }

    LinearLayout.LayoutParams kidsParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    kidsParams.topMargin = dp(12);

    root.addView(kids, kidsParams);

    TextView maturityLabel = new TextView(this);

    maturityLabel.setText("Maturity limit");

    maturityLabel.setTextColor(Color.parseColor("#A6A6AC"));

    maturityLabel.setTextSize(12f);

    LinearLayout.LayoutParams labelParams =
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);

    labelParams.topMargin = dp(10);

    root.addView(maturityLabel, labelParams);

    Spinner maturity = new Spinner(this, Spinner.MODE_DROPDOWN);
    maturity.setMinimumHeight(dp(tvDevice ? 56 : 48));
    maturity.setPopupBackgroundDrawable(
        new android.graphics.drawable.ColorDrawable(Color.parseColor("#202023")));
    maturity.setContentDescription("Maturity limit");

    String[] ratings = new String[] {"TV-Y", "TV-Y7", "TV-G", "TV-PG", "TV-14"};

    ArrayAdapter<String> spinnerAdapter =
        new ArrayAdapter<String>(this, R.layout.sx_profile_spinner_item, ratings);

    spinnerAdapter.setDropDownViewResource(R.layout.sx_profile_spinner_dropdown);

    maturity.setAdapter(spinnerAdapter);

    String currentRating = profile != null ? profile.getMaturityRating() : "TV-PG";

    int ratingIndex = 3;

    for (int i = 0; i < ratings.length; i++) {
      if (ratings[i].equalsIgnoreCase(currentRating)) {
        ratingIndex = i;
        break;
      }
    }

    maturity.setSelection(ratingIndex);

    root.addView(
        maturity,
        new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

    View.OnClickListener updateMaturityState =
        new View.OnClickListener() {
          @Override
          public void onClick(View view) {
            boolean enabled = result.kids != null && result.kids.isChecked();

            if (result.maturity != null) {
              result.maturity.setEnabled(enabled);

              result.maturity.setAlpha(enabled ? 1f : 0.45f);
            }

            if (result.maturityLabel != null) {
              result.maturityLabel.setAlpha(enabled ? 1f : 0.45f);
            }
          }
        };

    result.root = root;

    result.name = name;

    result.kids = kids;

    result.maturity = maturity;

    result.maturityLabel = maturityLabel;

    kids.setOnClickListener(updateMaturityState);

    updateMaturityState.onClick(kids);

    return result;
  }

  private String selectedMaturity(Spinner spinner) {
    if (spinner == null || spinner.getSelectedItem() == null) {
      return "TV-PG";
    }

    String value = String.valueOf(spinner.getSelectedItem()).trim();

    return value.isEmpty() ? "TV-PG" : value;
  }

  // ============================================================
  // HELPERS
  // ============================================================

  private Profile findRealProfileById(int profileId) {
    if (profileId <= 0) {
      return null;
    }

    for (Profile profile : realProfiles) {
      if (profile != null && profile.getId() == profileId) {
        return profile;
      }
    }

    return null;
  }

  private Profile findPrimaryProfile() {
    for (Profile profile : realProfiles) {
      if (profile != null && profile.isPrimary()) {
        return profile;
      }
    }

    return null;
  }

  private void focusSelectedProfileOnTv() {
    if (!tvDevice || rvProfiles == null || adapter == null) return;
    int selectedId = StreamixSession.getSelectedProfileId(this);
    int position = 0;
    for (int i = 0; i < displayItems.size(); i++) {
      Profile item = displayItems.get(i);
      if (item != null && item.isRealProfile() && item.getId() == selectedId) {
        position = i;
        break;
      }
    }
    final int target = position;
    rvProfiles.scrollToPosition(target);
    rvProfiles.post(
        new Runnable() {
          @Override
          public void run() {
            RecyclerView.ViewHolder holder = rvProfiles.findViewHolderForAdapterPosition(target);
            if (holder != null) holder.itemView.requestFocus();
            else
              rvProfiles.postDelayed(
                  new Runnable() {
                    @Override
                    public void run() {
                      if (isFinishing() || isDestroyedCompat()) return;
                      RecyclerView.ViewHolder retry =
                          rvProfiles.findViewHolderForAdapterPosition(target);
                      if (retry != null) retry.itemView.requestFocus();
                    }
                  },
                  80L);
          }
        });
  }

  private boolean isTvDevice() {
    int type = getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;

    if (type == Configuration.UI_MODE_TYPE_TELEVISION) {
      return true;
    }

    try {
      UiModeManager manager = (UiModeManager) getSystemService(Context.UI_MODE_SERVICE);

      return manager != null
          && manager.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
    } catch (Exception ignored) {
      return false;
    }
  }

  private void setupSystemBars() {
    Window window = getWindow();

    WindowCompat.setDecorFitsSystemWindows(window, false);

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
      window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);

      window.setStatusBarColor(Color.TRANSPARENT);

      window.setNavigationBarColor(tvDevice ? Color.BLACK : Color.TRANSPARENT);
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      View decor = window.getDecorView();

      int flags = decor.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        /* The dome is always dark, so the gesture pill / nav icons must be light. */
        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
      }

      decor.setSystemUiVisibility(flags);
    }

    if (!tvDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      /* Let the dome gradient reach the bottom edge without the system's translucent scrim. */
      window.setNavigationBarContrastEnforced(false);
    }
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  private String cleanError(String error, String fallback) {
    if (error == null) {
      return fallback;
    }

    String cleaned = error.trim();

    return cleaned.isEmpty() ? fallback : cleaned;
  }

  private boolean isDestroyedCompat() {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1 && isDestroyed();
  }

  @Override
  public void onBackPressed() {
    /*
     * Do not switch profile and do not launch MainActivity.
     * Just return to the ProfileActivity that opened this chooser.
     */
    setResult(RESULT_CANCELED);

    finish();
  }

  @Override
  protected void onResume() {
    super.onResume();

    activityResumed = true;

    if (profileHeroStarted && !profileHeroItems.isEmpty()) {
      if (!heroSceneShown) {
        /* Nothing has been shown yet (earlier loads failed or were paused): try again now. */
        heroImageFailures = 0;
        showNextProfileHero(false);
      } else {
        /*
         * If the first scene has already been bound, continue the carousel.
         * The callback is always replaced, so repeated onResume calls cannot
         * create multiple timers.
         */
        scheduleNextProfileHero();
      }
    } else if (!profileHeroStarted
        && !heroTrendingLoading
        && heroTrendingRetry >= HERO_TRENDING_MAX_RETRIES) {
      /* We gave up earlier (offline?). Coming back to the screen earns a fresh attempt. */
      heroTrendingRetry = 0;
      loadCinematicProfileHeroes();
    }
  }

  @Override
  protected void onPause() {
    activityResumed = false;

    if (profileHeroSwapRunnable != null) {
      profileHeroHandler.removeCallbacks(profileHeroSwapRunnable);
    }

    super.onPause();
  }

  @Override
  protected void onDestroy() {
    if (profilePortalRunning) {
      cleanupProfilePortal(true);
    }
    if (createProfileDialog != null && createProfileDialog.isShowing()) {
      try {
        createProfileDialog.dismiss();
      } catch (Exception ignored) {
      }
    }

    createProfileDialog = null;

    if (editProfileDialog != null && editProfileDialog.isShowing()) {
      try {
        editProfileDialog.dismiss();
      } catch (Exception ignored) {
      }
    }

    editProfileDialog = null;

    if (deleteProfileDialog != null && deleteProfileDialog.isShowing()) {
      try {
        deleteProfileDialog.dismiss();
      } catch (Exception ignored) {
      }
    }

    deleteProfileDialog = null;

    ++profileHeroLoadToken;

    profileHeroHandler.removeCallbacksAndMessages(null);

    if (adaptiveColorAnimator != null) {
      adaptiveColorAnimator.cancel();
      adaptiveColorAnimator = null;
    }

    if (heroImageFront != null) {
      heroImageFront.animate().cancel();
    }

    if (heroImageBack != null) {
      heroImageBack.animate().cancel();
    }

    if (tmdbApi != null) {
      tmdbApi.shutdown();
      tmdbApi = null;
    }

    if (accountApi != null) {
      accountApi.shutdown();
      accountApi = null;
    }

    if (profileLoadingIndicator != null) {
      profileLoadingIndicator.hide();
      profileLoadingIndicator = null;
    }

    super.onDestroy();
  }

  private static class ProfileEditorViews {
    LinearLayout root;
    EditText name;
    CheckBox kids;
    Spinner maturity;
    TextView maturityLabel;
  }
}
