package org.mayweb.streamix;

import android.animation.*;
import android.app.*;
import android.app.Activity;
import android.content.*;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.net.*;
import android.net.Uri;
import android.os.*;
import android.os.Bundle;
import android.text.*;
import android.text.style.*;
import android.util.*;
import android.view.*;
import android.view.View;
import android.view.View.*;
import android.view.animation.*;
import android.webkit.*;
import android.widget.*;
import androidx.annotation.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.media3.ui.*;
import androidx.recyclerview.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.Adapter;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;
import com.budiyev.android.codescanner.*;
import com.bumptech.glide.Glide;
import com.google.android.material.*;
import com.google.firebase.FirebaseApp;
import com.shobhitpuri.custombuttons.*;
import java.io.*;
import java.io.InputStream;
import java.text.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSnapHelper;
import android.view.ViewGroup;

import androidx.core.app.ActivityOptionsCompat;


import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;


import android.view.KeyEvent;

import androidx.recyclerview.widget.RecyclerView;


import org.mayweb.streamix.playback.StreamixMediaRouter;
import org.mayweb.streamix.youtube.YouTubeConfig;
import org.mayweb.streamix.live.SportHomeRail;
import org.mayweb.streamix.youtube.YouTubeContinueWatching;
import org.mayweb.streamix.youtube.YouTubeHomeLoader;

public class HomeFragmentActivity extends Fragment {
	
	
	private ArrayList<GenreRow> homeRows =
	new ArrayList<>();
	
	private static final int KIDS_HOME_TARGET_PER_ROW = 10;
	private static final int KIDS_HOME_MIN_PER_ROW = 4;
	private final LinkedHashMap<String, ArrayList<Movie>> kidsHomeRawRows =
	new LinkedHashMap<>();
	private final ArrayList<Movie> kidsHomeMoviePool = new ArrayList<>();
	private final ArrayList<Movie> kidsHomeTvPool = new ArrayList<>();
	private final ArrayList<Movie> kidsHomeMixedPool = new ArrayList<>();
	
	private GenreRowAdapter homeAdapter;
	
	
	// ============================================================
	// WATCH PROVIDERS
	// ============================================================
	
	private ArrayList<ProviderInfo> homeProviders =
	new ArrayList<>();
	
	private ProviderRailAdapter providerRailAdapter;
	private View servicesSection;

	/*
	 * Media already used by the large rotating provider spotlight row.
	 * Later Home rows are filtered against this set so the same title does not
	 * immediately appear again underneath the spotlight shelf.
	 */
	private final HashSet<String> providerSpotlightMediaKeys =
	new HashSet<>();

	private static final int PROVIDER_SPOTLIGHT_MAX_ITEMS = 12;
	private static final int PROVIDER_SPOTLIGHT_MIN_ITEMS = 5;
	
	
	
	
	private TmdbApiClient tmdbApi;
	
	
	private ArrayList<Movie> topNigeriaMovies = new ArrayList<>();
	private ArrayList<Movie> topTvShowsToday = new ArrayList<>();
	
	private TopRankAdapter topNigeriaMoviesAdapter;
	private TopRankAdapter topTvShowsTodayAdapter;
	
	
	private boolean heroContentHidden = false;
	private int lastHeroScrollY = 0;
	
	/*
	 * Lifecycle-safe fixed-hero scroll observer.
	 * Samsung DeX may dispatch one final scroll/draw callback from the old
	 * ViewRoot after this Fragment's view has started detaching.
	 */
	private ViewTreeObserver fixedHeroViewTreeObserver;
	private ViewTreeObserver.OnScrollChangedListener fixedHeroScrollChangedListener;
	private float homeDisplayDensity = 1f;
	
	private StreamixAccountApiClient accountApi;
	private Movie currentHeroMovie;

	// Mobile hero pager: "Because you watched", or trending when there is no history yet.
	private HeroPagerLayout heroPager;
	private final ArrayList<Movie> heroTrending = new ArrayList<>();
	private BecauseYouWatched.Result heroPicks;
	private boolean heroPicksResolved = false;
	private int heroPicksGeneration = 0;

	// Rich hero metadata loaded from /media/details.
	private int heroMetadataRequestGeneration = 0;
	private final Map<String, MediaDetails> heroMetadataMemoryCache = new HashMap<>();
	private final Handler heroMetadataHandler = new Handler(Looper.getMainLooper());
	private Runnable pendingHeroMetadataRunnable;
	private HorizontalScrollView heroRichMetaScroll;
	private LinearLayout heroRichMetaRow;
	private HeroMetaChip heroImdbMetaChip;
	private HeroMetaChip heroTmdbMetaChip;
	private HeroMetaChip heroYearMetaChip;
	private HeroMetaChip heroCountryMetaChip;
	private HeroMetaChip heroTypeMetaChip;
	private HeroMetaChip heroGenreMetaChip;
	private HeroMetaChip heroCertificationMetaChip;

	private HeroTrailerController heroTrailerController;
	private int heroTrailerRequestGeneration = 0;

	private boolean homeLoading = true;
	private boolean homeInitialDataReady = false;
	private boolean homeHeroImageReady = false;
	private boolean homeWatchlistRequestRunning = false;
	private boolean heroWatchlistAdded = false;
	private int heroWatchlistCheckId = 0;
	
	private int heroLogoRequestId = 0;
	
	private final Handler heroLogoHandler =
	new Handler(
	Looper.getMainLooper()
	);
	
	private Runnable pendingHeroLogoRunnable;
	
	private final Map<String, String>
	heroLogoMemoryCache =
	new HashMap<>();
	
	private final Set<String>
	heroLogoMissingCache =
	new HashSet<>();
	
	
	private int lastFocusedProviderPosition =
	RecyclerView.NO_POSITION;
	
	private final Handler homeShimmerHandler =
	new Handler(
	Looper.getMainLooper()
	);
	
	private ArrayList<ContinueWatchingItem> continueWatchingItems =
	new ArrayList<>();
	
	private ContinueWatchingAdapter continueWatchingAdapter;
	
	private int continueWatchingLoadGeneration = 0;
	
	private final Runnable resumeHomeShimmerRunnable =
	new Runnable() {
		
		@Override
		public void run() {
			
			SkeletonShimmerView
			.setGlobalPaused(
			false
			);
		}
	};       
	private HomeFragmentBinding binding;
	
	private SharedPreferences hs;
	private Intent i = new Intent();
	
	@NonNull
	@Override
	public View onCreateView(@NonNull LayoutInflater _inflater, @Nullable ViewGroup _container, @Nullable Bundle _savedInstanceState) {
		homeDisplayDensity = _inflater.getContext().getResources().getDisplayMetrics().density;
		binding = HomeFragmentBinding.inflate(_inflater, _container, false);
		initialize(_savedInstanceState, binding.getRoot());
		FirebaseApp.initializeApp(getContext());
		initializeLogic();
		if (getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
			return TvCatalogView.wrap(binding.getRoot(), homeRows, continueWatchingItems, "home");
		}
		return binding.getRoot();
	}
	
	private void initialize(Bundle _savedInstanceState, View _view) {
		hs = getContext().getSharedPreferences("hs", Activity.MODE_PRIVATE);
		
		binding.btnAddWatchList.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				noteHeroTrailerInteraction();
				toggleHeroWatchlist();
			}
		});
		
		binding.btnPlay.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				noteHeroTrailerInteraction();
				playHeroMovie();
			}
		});
		
		binding.btnMoreInfo.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				noteHeroTrailerInteraction();
				openHeroDetails();
			}
		});
	}
	
	private void initializeLogic() {
		_makeStatusBarTransparent();
		
		setupResponsiveMobileHomeLayout();
		
		showHomeLoading(true);
		
		tmdbApi =
		new TmdbApiClient(
		requireContext()
		);
		
		
		accountApi =
		new StreamixAccountApiClient(
		requireContext()
		);


		setupHeroTrailerExperience();
		setupHeroMetadataUi();
		setupHeroPager();
		applyKidsHomeTheme();
		
		
		updateHeroWatchlistIcon(
		false
		);
		
		
		// ========================================================
		// PROVIDER RAIL
		// ========================================================
		
		setupProviderRail();
		
		loadHomeProviders();
		
		
		// ========================================================
		// EXISTING HOME
		// ========================================================
		
		if (
		getResources()
		.getBoolean(
		R.bool.enable_fixed_tv_hero_scroll
		)
		) {
			
			setupFixedHeroScrollAnimation();
		}
		
		
		setupGenreRecycler();
		
		setupContinueWatching();
		installSportRail();

		setupHomeShimmerPerformance();
		
		
		if (shouldShowTop10Rows()) {
			
			setupTopRankRows();
			
		} else {
			
			hideTop10Rows();
		}
		
		
		loadHomeFromTmdb();
		
		if (StreamixSession.isLoggedIn(requireContext())) {
			/* Replay any durable progress created while the app was offline. */
			StreamixPlaybackCloseSync.drainPending(requireContext());
		}
		
		loadContinueWatching();
		
		
		if (shouldShowTop10Rows()) {
			
			loadTopRankRows();
		}
		
		
	}
	
	@Override
	public void onDestroyView() {
		if (sportRail != null) {
			sportRail.stop();
			sportRail = null;
		}
		heroPicksGeneration++;
		if (heroPager != null) {
			heroPager.clear();
			heroPager = null;
		}
		youtubeSkeletonRows.clear();
		youtubeLoadGeneration++;
		youtubeHandler.removeCallbacksAndMessages(null);
		pendingYouTubeShelves.clear();
		removeFixedHeroScrollListener();
		if (binding != null) {
			if (binding.vscroll2 != null) {
				binding.vscroll2.setOnScrollChangeListener((androidx.core.widget.NestedScrollView.OnScrollChangeListener) null);
			}
			if (binding.linear13 != null) {
				binding.linear13.animate().cancel();
			}
			if (binding.getRoot() != null) {
				binding.getRoot().animate().cancel();
			}
		}
		super.onDestroyView();
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		
		
		homeShimmerHandler
		.removeCallbacks(
		resumeHomeShimmerRunnable
		);

		if (pendingHeroMetadataRunnable != null) {
			heroMetadataHandler.removeCallbacks(pendingHeroMetadataRunnable);
			pendingHeroMetadataRunnable = null;
		}
		
		
		SkeletonShimmerView
		.setGlobalPaused(
		false
		);
		
		
		
		
		if (heroTrailerController != null) {
			heroTrailerController.release();
			heroTrailerController = null;
		}



		if (tmdbApi != null) {
			
			tmdbApi.shutdown();
		}
		
		
		if (accountApi != null) {
			
			accountApi.shutdown();
		}
		
	}
	
	
	@Override
	public void onResume() {
		super.onResume();
		if (sportRail != null) sportRail.start();

		/*
		 * If the user just returned from VLC/another external player, the
		 * router can release the TorrServer claim that kept that stream alive.
		 */
		StreamixMediaRouter.onHostResumed(
		requireContext()
		);
		
		
		SkeletonShimmerView
		.setGlobalPaused(
		false
		);
		
		
		if (
		continueWatchingAdapter != null
		) {
			
			if (!StreamixSession.isLoggedIn(requireContext())) {
				
				clearContinueWatchingForLoggedOutUser();
				
			} else {
				
				/*
				 * Progress jobs and dirty local snapshots are durable. Replaying
				 * them never blocks Home because the worker uses its own executor.
				 */
				StreamixPlaybackCloseSync.drainPending(requireContext());
				
				/*
		 * PlayerActivity saves its latest local snapshot
		 * synchronously before its asynchronous server write.
		 *
		 * Show that immediately so Home never returns with
		 * the old progress bar.
		 */
				loadLocalContinueWatching();
				
				
				if (
				binding != null
				&& isAdded()
				) {
					
					binding.continueWatchingRecyclerView
					.postDelayed(
					new Runnable() {
						
						@Override
						public void run() {
							
							if (
							binding == null
							|| !isAdded()
							) {
								return;
							}
							
							
							/*
						 * Give PlayerActivity's final POST enough
						 * time to reach the account backend, then
						 * reconcile from the source of truth.
						 */
							loadContinueWatching();
						}
					},
					850L
					);
				}
			}
			
		}
		
		
		checkHeroWatchlistState();
		loadHeroPicks();


		if (heroTrailerController != null) {
			heroTrailerController.onHostResume();
		}
		
	}
	
	/*
	 * ViewPager keeps neighbouring tabs RESUMED, so Home's onPause() never runs
	 * while the user is on Movies/Series. Without this the hero trailer kept
	 * its decoder and ~2 minutes of buffer alive behind the visible tab.
	 */
	@SuppressWarnings("deprecation")
	@Override
	public void setUserVisibleHint(boolean isVisibleToUser) {
		super.setUserVisibleHint(isVisibleToUser);

		if (heroTrailerController != null) {
			if (isVisibleToUser) {
				heroTrailerController.onHostResume();
			} else {
				heroTrailerController.onHostPause();
			}
		}
	}

	@Override
	public void onPause() {
		if (sportRail != null) sportRail.stop();
		if (heroTrailerController != null) {
			heroTrailerController.onHostPause();
		}

		super.onPause();
		
	}
	public void _block() {
	}


	// ============================================================
	// HOME HERO TRAILER
	// ============================================================

	private void setupHeroTrailerExperience() {
		if (
		binding == null
		|| binding.heroTrailerPlayerView == null
		|| binding.heroImage == null
		) {
			return;
		}


		boolean tvMode =
		getResources()
		.getBoolean(
		R.bool.enable_fixed_tv_hero_scroll
		);


		heroTrailerController =
		new HeroTrailerController(
		requireContext(),
		binding.heroTrailerPlayerView,
		binding.heroImage,
		tvMode
		);


		installHeroInteractionObservers();
	}



	private void installHeroInteractionObservers() {
		if (binding == null || binding.getRoot() == null) {
			return;
		}

		/*
		 * Keep the root as the normal CoordinatorLayout so Sketchware can
		 * continue generating HomeFragmentBinding. We observe interaction
		 * using normal framework callbacks instead of a custom XML root.
		 */
		if (binding.vscroll2 != null) {
			binding.vscroll2.setOnTouchListener(
			new View.OnTouchListener() {
				@Override
				public boolean onTouch(View view, MotionEvent event) {
					if (event != null) {
						int action = event.getActionMasked();
						if (action == MotionEvent.ACTION_DOWN
						|| action == MotionEvent.ACTION_MOVE) {
							noteHeroTrailerInteraction();
						}
					}
					return false;
				}
			}
			);

			if (Build.VERSION.SDK_INT >= 23) {
				binding.vscroll2.setOnScrollChangeListener(
				new View.OnScrollChangeListener() {
					@Override
					public void onScrollChange(
					View view,
					int scrollX,
					int scrollY,
					int oldScrollX,
					int oldScrollY
					) {
						if (scrollX != oldScrollX || scrollY != oldScrollY) {
							noteHeroTrailerInteraction();
						}
					}
				}
				);
			}
		}

		/*
		 * Android TV D-pad navigation changes focus. Watching global focus
		 * gives us a reliable "user active" signal without stealing key
		 * events from any existing button or RecyclerView listener.
		 */
		binding.getRoot()
		.getViewTreeObserver()
		.addOnGlobalFocusChangeListener(
		new ViewTreeObserver.OnGlobalFocusChangeListener() {
			@Override
			public void onGlobalFocusChanged(
			View oldFocus,
			View newFocus
			) {
				if (newFocus != null) {
					noteHeroTrailerInteraction();
				}
			}
		}
		);
	}


	private void noteHeroTrailerInteraction() {
		if (heroTrailerController != null) {
			heroTrailerController.onUserInteraction();
		}
	}


	private void prepareHeroTrailer(
	final Movie movie,
	boolean causedByUserInteraction
	) {
		if (
		movie == null
		|| heroTrailerController == null
		|| accountApi == null
		) {
			return;
		}


		final int tmdbId =
		movie.getTmdbId();


		if (tmdbId <= 0) {
			return;
		}


		final String normalizedMediaType =
		safeMediaType(
		movie.getMediaType()
		);


		if (
		!"movie".equals(normalizedMediaType)
		&& !"tv".equals(normalizedMediaType)
		) {
			return;
		}


		final String heroKey =
		buildHeroTrailerKey(
		normalizedMediaType,
		tmdbId
		);


		final int generation =
		++heroTrailerRequestGeneration;


		heroTrailerController.beginHero(
		heroKey,
		causedByUserInteraction
		);


		accountApi.getTrailer(
		normalizedMediaType,
		tmdbId,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(
			JSONObject result
			) {
				if (
				binding == null
				|| !isAdded()
				|| generation != heroTrailerRequestGeneration
				|| !isSameMovie(movie, currentHeroMovie)
				|| heroTrailerController == null
				) {
					return;
				}


				if (
				result == null
				|| !result.optBoolean("success", false)
				) {
					heroTrailerController.noTrailer(heroKey);
					return;
				}


				JSONObject stream =
				result.optJSONObject(
				"stream"
				);


				if (stream == null) {
					heroTrailerController.noTrailer(heroKey);
					return;
				}


				String url =
				stream.optString(
				"url",
				""
				).trim();


				String type =
				stream.optString(
				"type",
				""
				).trim();


				String mime =
				stream.optString(
				"mime_type",
				""
				).trim();


				if (url.isEmpty()) {
					heroTrailerController.noTrailer(heroKey);
					return;
				}


				heroTrailerController
				.prepareResolvedTrailer(
				heroKey,
				url,
				type,
				mime
				);
			}


			@Override
			public void onError(
			String error
			) {
				if (
				binding == null
				|| !isAdded()
				|| generation != heroTrailerRequestGeneration
				|| heroTrailerController == null
				) {
					return;
				}


				/* Hero trailer is optional: stay silently on artwork. */
				heroTrailerController.noTrailer(heroKey);
			}
		}
		);
	}


	private String buildHeroTrailerKey(
	String mediaType,
	int tmdbId
	) {
		return safeMediaType(mediaType)
		+ "_"
		+ tmdbId;
	}
	

	// ============================================================
	// KIDS HOME VISUAL THEME
	// ============================================================
	private void applyKidsHomeTheme() {
		if (binding == null || !isKidsMode()) return;

		/*
		 * Kids Mode keeps the Streamix layout and interaction model, but changes
		 * the atmosphere. Adult profiles never enter this method.
		 */
		GradientDrawable pageBackground = new GradientDrawable(
			GradientDrawable.Orientation.TOP_BOTTOM,
			new int[] {
				Color.parseColor("#070A18"),
				Color.parseColor("#100B26"),
				Color.parseColor("#07131F"),
				Color.parseColor("#03060C")
			}
		);
		pageBackground.setGradientType(GradientDrawable.LINEAR_GRADIENT);
		binding.vscroll2.setBackground(pageBackground);
		View kidsLinear8 = binding.getRoot().findViewById(R.id.linear8);
		if (kidsLinear8 != null) {
			kidsLinear8.setBackgroundColor(Color.TRANSPARENT);
		}

		/* A colored cinema scrim over the hero instead of the adult black-only fade. */
		View kidsHeroScrim = binding.getRoot().findViewById(R.id.view12);
		if (kidsHeroScrim != null) {
			GradientDrawable heroTint = new GradientDrawable(
				GradientDrawable.Orientation.TOP_BOTTOM,
				new int[] {
					Color.parseColor("#2200D6FF"),
					Color.parseColor("#09000000"),
					Color.parseColor("#5A160B38"),
					Color.parseColor("#F003060C")
				}
			);
			kidsHeroScrim.setBackground(heroTint);
		}

		binding.heroTitle.setTextColor(Color.WHITE);
		binding.heroDescription.setTextColor(Color.parseColor("#F1EEFF"));

		/* Play is the bright kids CTA; secondary actions remain dark and premium. */
		GradientDrawable play = new GradientDrawable(
			GradientDrawable.Orientation.LEFT_RIGHT,
			new int[] {
				Color.parseColor("#35D9F3"),
				Color.parseColor("#8668FF"),
				Color.parseColor("#FF64B5")
			}
		);
		play.setCornerRadius(dpToPx(14));
		play.setStroke(dpToPx(1), Color.parseColor("#75FFFFFF"));
		binding.btnPlay.setBackground(play);
		TextView kidsPlayText = binding.getRoot().findViewById(R.id.textview3);
		ImageView kidsPlayIcon = binding.getRoot().findViewById(R.id.imageview3);
		if (kidsPlayText != null) kidsPlayText.setTextColor(Color.WHITE);
		if (kidsPlayIcon != null) kidsPlayIcon.setColorFilter(Color.WHITE);

		GradientDrawable secondary = createKidsSecondaryHeroButton();
		binding.btnAddWatchList.setBackground(secondary);
		binding.textview33.setTextColor(Color.WHITE);
		binding.imageview6.setColorFilter(Color.WHITE);

		binding.btnMoreInfo.setBackground(createKidsSecondaryHeroButton());
		TextView kidsMoreInfoText = binding.getRoot().findViewById(R.id.textview4);
		ImageView kidsMoreInfoIcon = binding.getRoot().findViewById(R.id.imageview4);
		if (kidsMoreInfoText != null) kidsMoreInfoText.setTextColor(Color.WHITE);
		if (kidsMoreInfoIcon != null) kidsMoreInfoIcon.setColorFilter(Color.WHITE);

		/* Continue Watching and the optional Top 10 headings follow the same palette. */
		styleKidsSectionHeading(binding.continueWatchingTitle, 0);
		TextView kidsTopMoviesTitle = binding.getRoot().findViewById(R.id.topNigeriaMoviesTitle);
		TextView kidsTopShowsTitle = binding.getRoot().findViewById(R.id.topTvShowsTodayTitle);
		styleKidsSectionHeading(kidsTopMoviesTitle, 1);
		styleKidsSectionHeading(kidsTopShowsTitle, 2);

		/* Skeleton should belong to the Kids world too, instead of flashing pure black. */
		if (binding.homeSkeletonOverlay != null) {
			binding.homeSkeletonOverlay.setBackgroundColor(Color.parseColor("#070A18"));
		}
		View kidsSkeletonScroll = binding.getRoot().findViewById(R.id.vscroll3);
		if (kidsSkeletonScroll != null) {
			kidsSkeletonScroll.setBackgroundColor(Color.parseColor("#070A18"));
		}
	}

	private GradientDrawable createKidsSecondaryHeroButton() {
		GradientDrawable background = new GradientDrawable();
		background.setShape(GradientDrawable.RECTANGLE);
		background.setColor(Color.parseColor("#C820193D"));
		background.setCornerRadius(dpToPx(14));
		background.setStroke(dpToPx(1), Color.parseColor("#704CDAF7"));
		return background;
	}

	private void styleKidsSectionHeading(TextView view, int accentIndex) {
		if (view == null) return;
		view.setTextColor(kidsAccentColor(accentIndex));
		view.setShadowLayer(dpToPx(5), 0f, dpToPx(1), Color.parseColor("#66000000"));
	}

	private int kidsAccentColor(int index) {
		int[] accents = new int[] {
			Color.parseColor("#57E4FF"),
			Color.parseColor("#A98CFF"),
			Color.parseColor("#FF78BC"),
			Color.parseColor("#FFD36A")
		};
		int safe = Math.abs(index) % accents.length;
		return accents[safe];
	}

	private void setupGenreRecycler() {
		
		homeRows.clear();
		
		
		if (
		getResources()
		.getBoolean(
		R.bool.enable_fixed_tv_hero_scroll
		)
		) {
			
			homeAdapter =
			new GenreRowAdapter(
			homeRows,
			
			new PosterAdapter.OnPosterFocusListener() {
				
				@Override
				public void onPosterFocused(
				Movie movie
				) {
					
					updateTvHeroFromFocusedPoster(
					movie
					);
				}
			},
			
			true
			);
			
		} else {
			
			homeAdapter =
			new GenreRowAdapter(
			homeRows,
			true
			);
		}
		
		
		binding.genreRowsRecyclerView
		.setLayoutManager(
		new LinearLayoutManager(
		getContext()
		)
		);
		
		
		binding.genreRowsRecyclerView
		.setAdapter(
		homeAdapter
		);
		
		
		optimizeRecyclerView(
		binding.genreRowsRecyclerView
		);
		
		
		/*
	 * IMPORTANT:
	 *
	 * genreRowsRecyclerView starts empty and its height grows
	 * as TMDB genre rows arrive.
	 *
	 * It is therefore NOT a fixed-size RecyclerView.
	 *
	 * Keeping setHasFixedSize(true) can leave Android TV with
	 * the RecyclerView measured at its initial empty height
	 * until another Activity causes a full layout pass.
	 */
		binding.genreRowsRecyclerView
		.setHasFixedSize(
		false
		);
		
		binding.genreRowsRecyclerView
		.setPreserveFocusAfterLayout(
		true
		);
	}
	
	
	
	private void bindHeroMovie(Movie movie) {
		if (movie == null) {
			return;
		}
		
		// The pager owns the hero once it is up; just release the loading screen.
		if (heroPager != null && heroPager.isShowing()) {
			homeHeroImageReady = true;
			maybeFinishHomeLoading();
			return;
		}
		
		bindHeroDetails(movie);
		loadHeroImage(movie.getBackdropUrl(), movie.getPosterUrl());
		prepareHeroTrailer(movie, false);
	}
	
	private void bindHeroDetails(Movie movie) {
		currentHeroMovie = movie;
		updateHeroWatchlistIcon(false);
		checkHeroWatchlistState();
		
		
		loadHeroTitleArtwork(
		movie,
		false
		);

		loadHeroMetadata(movie);
		
		String description = movie.getOverview();
		
		if (description == null || description.trim().isEmpty()) {
			description = "No description available.";
		}
		
		binding.heroDescription.setText(description);
	}
	
	
	// ============================================================
	// HERO PAGER (MOBILE)
	// ============================================================
	
	private void setupHeroPager() {
		heroPager = null;
		heroPicks = null;
		heroPicksResolved = false;
		heroTrending.clear();
		currentHeroMovie = null;
		if (getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) return;
		View frame = binding.getRoot().findViewById(R.id.frame_layout11);
		if (frame instanceof HeroPagerLayout) {
			heroPager = (HeroPagerLayout) frame;
			heroPager.attach(binding.linear13, binding.heroImage,
					binding.getRoot().findViewById(R.id.providerRailRecyclerView));
		}
	}
	
	private void loadHeroPicks() {
		if (heroPager == null || tmdbApi == null) return;
		final int generation = ++heroPicksGeneration;
		BecauseYouWatched.load(requireContext(), tmdbApi, new BecauseYouWatched.Listener() {
			@Override
			public void onResult(BecauseYouWatched.Result result) {
				if (generation != heroPicksGeneration || !isAdded()) return;
				heroPicks = result;
				heroPicksResolved = true;
				applyHeroPager();
			}
		});
	}
	
	private void applyHeroPager() {
		// Waits for the history lookup so trending never flashes before the real picks.
		if (heroPager == null || !heroPicksResolved || !isAdded()) return;
		HeroPagerLayout.Listener listener = new HeroPagerLayout.Listener() {
			@Override
			public void onInteraction() {
				noteHeroTrailerInteraction();
			}
			
			@Override
			public void onPage(Movie movie) {
				if (isSameMovie(movie, currentHeroMovie)) return;
				bindHeroDetails(movie);
				prepareHeroTrailer(movie, true);
			}
		};
		if (heroPicks != null) {
			heroPager.show(Glide.with(this), heroPicks.picks, "Because you watched", heroPicks.reasons, listener);
		} else if (!heroTrending.isEmpty()) {
			heroPager.show(Glide.with(this), heroTrending, "Trending now", null, listener);
		} else if (heroPager.isShowing()) {
			heroPager.clear();
			if (currentHeroMovie != null) {
				loadHeroImage(currentHeroMovie.getBackdropUrl(), currentHeroMovie.getPosterUrl());
			}
		}
	}
	
	
	private void setupHeroMetadataUi() {
		if (binding == null || binding.linear13 == null || binding.heroTitle == null) {
			return;
		}

		if (heroRichMetaScroll != null) {
			return;
		}

		/* Hide the older TV-only text metadata row when that layout is active. */
		View legacyRow = binding.getRoot().findViewById(R.id.heroMetaRow);
		if (legacyRow != null) {
			legacyRow.setVisibility(View.GONE);
		}

		heroRichMetaScroll = new HorizontalScrollView(requireContext());
		heroRichMetaScroll.setHorizontalScrollBarEnabled(false);
		heroRichMetaScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		heroRichMetaScroll.setFillViewport(true);
		heroRichMetaScroll.setClipToPadding(false);
		heroRichMetaScroll.setVisibility(View.GONE);

		heroRichMetaRow = new LinearLayout(requireContext());
		heroRichMetaRow.setOrientation(LinearLayout.HORIZONTAL);
		heroRichMetaRow.setGravity(
			isTvRemoteFocusEnabled()
			? Gravity.CENTER_VERTICAL | Gravity.START
			: Gravity.CENTER
		);
		heroRichMetaRow.setPadding(0, 0, 0, 0);

		heroRichMetaScroll.addView(
			heroRichMetaRow,
			new HorizontalScrollView.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
		);

		heroImdbMetaChip = createHeroMetaChip(R.drawable.ic_imdb_logo, true, "IMDb rating");
		heroTmdbMetaChip = createHeroMetaChip(R.drawable.ic_tmdb_logo, true, "TMDB rating");
		heroYearMetaChip = createHeroMetaChip(R.drawable.ic_calendar_year, false, "Release year");
		heroCountryMetaChip = createHeroMetaChip(R.drawable.ic_country, false, "Country");
		heroTypeMetaChip = createHeroMetaChip(R.drawable.ic_media_type, false, "Media type");
		heroGenreMetaChip = createHeroMetaChip(R.drawable.ic_genre, false, "Genres");
		heroCertificationMetaChip = createHeroMetaChip(R.drawable.ic_certification, false, "Certification");

		int titleIndex = binding.linear13.indexOfChild(binding.heroTitle);
		int insertIndex = titleIndex >= 0 ? titleIndex + 1 : 0;

		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT,
			ViewGroup.LayoutParams.WRAP_CONTENT
		);
		params.topMargin = dpToPx(8);

		binding.linear13.addView(
			heroRichMetaScroll,
			Math.min(insertIndex, binding.linear13.getChildCount()),
			params
		);
	}

	private HeroMetaChip createHeroMetaChip(
	int iconRes,
	boolean brandLogo,
	String description
	) {
		HeroMetaChip chip = new HeroMetaChip();

		chip.root = new LinearLayout(requireContext());
		chip.root.setOrientation(LinearLayout.HORIZONTAL);
		chip.root.setGravity(Gravity.CENTER_VERTICAL);
		chip.root.setPadding(dpToPx(8), dpToPx(5), dpToPx(8), dpToPx(5));
		chip.root.setVisibility(View.GONE);

		GradientDrawable bg = new GradientDrawable();
		bg.setShape(GradientDrawable.RECTANGLE);
		bg.setCornerRadius(dpToPx(12));
		if (isKidsMode()) {
			bg.setColor(Color.parseColor("#9A16142F"));
			bg.setStroke(dpToPx(1), Color.parseColor("#6657E4FF"));
		} else {
			bg.setColor(Color.parseColor("#520A0A0C"));
			bg.setStroke(dpToPx(1), Color.parseColor("#34FFFFFF"));
		}
		chip.root.setBackground(bg);

		chip.icon = new ImageView(requireContext());
		chip.icon.setImageResource(iconRes);
		chip.icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
		chip.icon.setContentDescription(description);

		if (!brandLogo) {
			chip.icon.setColorFilter(Color.parseColor("#DADADF"));
		}

		int iconWidth = brandLogo ? dpToPx(24) : dpToPx(14);
		int iconHeight = brandLogo ? dpToPx(15) : dpToPx(14);

		LinearLayout.LayoutParams iconParams =
			new LinearLayout.LayoutParams(iconWidth, iconHeight);

		chip.root.addView(chip.icon, iconParams);

		chip.text = new TextView(requireContext());
		chip.text.setTextColor(Color.WHITE);
		chip.text.setTextSize(11f);
		chip.text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		chip.text.setSingleLine(true);
		chip.text.setEllipsize(TextUtils.TruncateAt.END);

		LinearLayout.LayoutParams textParams =
			new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			);
		textParams.leftMargin = dpToPx(5);
		chip.root.addView(chip.text, textParams);

		LinearLayout.LayoutParams rootParams =
			new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			);
		rootParams.rightMargin = dpToPx(6);
		heroRichMetaRow.addView(chip.root, rootParams);

		return chip;
	}

	private void loadHeroMetadata(final Movie movie) {
		if (movie == null || binding == null || !isAdded()) {
			return;
		}

		showHeroMovieFallbackMetadata(movie);

		final String key = mediaKey(movie);
		if (key.isEmpty()) {
			return;
		}

		final int generation = ++heroMetadataRequestGeneration;
		MediaDetails memory = heroMetadataMemoryCache.get(key);

		if (memory != null) {
			bindHeroMetadata(memory);
			return;
		}

		if (tmdbApi == null) {
			return;
		}

		if (pendingHeroMetadataRunnable != null) {
			heroMetadataHandler.removeCallbacks(pendingHeroMetadataRunnable);
		}

		pendingHeroMetadataRunnable = new Runnable() {
			@Override
			public void run() {
				pendingHeroMetadataRunnable = null;

				if (
					binding == null
					|| !isAdded()
					|| generation != heroMetadataRequestGeneration
					|| currentHeroMovie == null
					|| !key.equals(mediaKey(currentHeroMovie))
				) {
					return;
				}

				requestHeroMetadataNow(movie, key, generation);
			}
		};

		/*
		 * TV users often sweep across several posters with DPAD. Debouncing keeps
		 * those transient focus states from generating unnecessary details/OMDb
		 * lookups. Mobile's initial hero can load immediately.
		 */
		if (isTvRemoteFocusEnabled()) {
			heroMetadataHandler.postDelayed(pendingHeroMetadataRunnable, 180L);
		} else {
			pendingHeroMetadataRunnable.run();
		}
	}

	private void requestHeroMetadataNow(
	final Movie movie,
	final String key,
	final int generation
	) {
		tmdbApi.getMediaDetails(
			movie.getTmdbId(),
			safeMediaType(movie.getMediaType()),
			new TmdbApiClient.Callback<MediaDetails>() {
				@Override
				public void onSuccess(MediaDetails details) {
					if (
						details == null
						|| binding == null
						|| !isAdded()
						|| generation != heroMetadataRequestGeneration
						|| currentHeroMovie == null
						|| !key.equals(mediaKey(currentHeroMovie))
					) {
						return;
					}

					heroMetadataMemoryCache.put(key, details);
					bindHeroMetadata(details);
				}

				@Override
				public void onError(String error) {
					/* Keep the immediate Movie fallback metadata. */
				}
			}
		);
	}

	private void showHeroMovieFallbackMetadata(Movie movie) {
		if (heroRichMetaScroll == null || movie == null) {
			return;
		}

		hideHeroMetaChip(heroImdbMetaChip);
		hideHeroMetaChip(heroCountryMetaChip);
		hideHeroMetaChip(heroGenreMetaChip);
		hideHeroMetaChip(heroCertificationMetaChip);

		setHeroMetaChip(
			heroTmdbMetaChip,
			movie.getRating() > 0
			? Math.round(movie.getRating() * 10.0) + "%"
			: ""
		);

		setHeroMetaChip(heroYearMetaChip, getHomeMovieYear(movie.getReleaseDate()));
		setHeroMetaChip(heroTypeMetaChip, heroMediaTypeLabel(movie.getMediaType()));

		updateHeroMetaRowVisibility();
	}

	private void bindHeroMetadata(MediaDetails details) {
		if (details == null || heroRichMetaScroll == null) {
			return;
		}

		setHeroMetaChip(
			heroImdbMetaChip,
			details.imdbRating > 0
			? String.format(Locale.US, "%.1f", details.imdbRating)
			: ""
		);

		setHeroMetaChip(
			heroTmdbMetaChip,
			details.rating > 0
			? Math.round(details.rating * 10.0) + "%"
			: ""
		);

		setHeroMetaChip(heroYearMetaChip, getHomeMovieYear(details.releaseDate));
		setHeroMetaChip(heroCountryMetaChip, heroCountryLabel(details));
		setHeroMetaChip(heroTypeMetaChip, heroMediaTypeLabel(details.mediaType));
		setHeroMetaChip(heroGenreMetaChip, compactHeroGenres(details.genresText));
		setHeroMetaChip(heroCertificationMetaChip, details.certification);

		updateHeroMetaRowVisibility();
	}

	private void setHeroMetaChip(HeroMetaChip chip, String value) {
		if (chip == null || chip.root == null || chip.text == null) {
			return;
		}

		String clean = value == null ? "" : value.trim();
		boolean visible = !clean.isEmpty()
			&& !"null".equalsIgnoreCase(clean)
			&& !"undefined".equalsIgnoreCase(clean);

		chip.root.setVisibility(visible ? View.VISIBLE : View.GONE);
		if (visible) {
			chip.text.setText(clean);
		}
	}

	private void hideHeroMetaChip(HeroMetaChip chip) {
		if (chip != null && chip.root != null) {
			chip.root.setVisibility(View.GONE);
		}
	}

	private void updateHeroMetaRowVisibility() {
		if (heroRichMetaScroll == null || heroRichMetaRow == null) {
			return;
		}

		boolean any = false;
		for (int i = 0; i < heroRichMetaRow.getChildCount(); i++) {
			View child = heroRichMetaRow.getChildAt(i);
			if (child != null && child.getVisibility() == View.VISIBLE) {
				any = true;
				break;
			}
		}

		heroRichMetaScroll.setVisibility(any ? View.VISIBLE : View.GONE);
	}

	private String heroCountryLabel(MediaDetails details) {
		if (details == null) {
			return "";
		}

		if (details.originCountries != null && !details.originCountries.isEmpty()) {
			return details.originCountries.get(0);
		}

		if (details.productionCountries != null && !details.productionCountries.isEmpty()) {
			ProductionCountry country = details.productionCountries.get(0);
			if (country != null) {
				return !country.isoCode.isEmpty() ? country.isoCode : country.name;
			}
		}

		return "";
	}

	private String compactHeroGenres(String genres) {
		if (genres == null || genres.trim().isEmpty()) {
			return "";
		}

		String[] parts = genres.split("\\s*•\\s*");
		StringBuilder out = new StringBuilder();

		for (int i = 0; i < parts.length && i < 2; i++) {
			String part = parts[i] == null ? "" : parts[i].trim();
			if (part.isEmpty()) {
				continue;
			}
			if (out.length() > 0) {
				out.append(" • ");
			}
			out.append(part);
		}

		return out.toString();
	}

	private String heroMediaTypeLabel(String mediaType) {
		return "tv".equalsIgnoreCase(safeMediaType(mediaType))
			? "TV"
			: "Movie";
	}

	private static final class HeroMetaChip {
		LinearLayout root;
		ImageView icon;
		TextView text;
	}

	private void loadHomeFromTmdb() {
		
		homeRows.clear();
		kidsHomeRawRows.clear();
		kidsHomeMoviePool.clear();
		kidsHomeTvPool.clear();
		kidsHomeMixedPool.clear();
		providerSpotlightMediaKeys.clear();
		loadYouTubeHomeShelves();
		
		
		homeInitialDataReady =
		false;
		
		
		homeHeroImageReady =
		false;
		
		
		tmdbApi.getTrendingAll(
		new TmdbApiClient.Callback<ArrayList<Movie>>() {
			
			@Override
			public void onSuccess(
			ArrayList<Movie> trending
			) {
				
				if (
				binding == null ||
				!isAdded()
				) {
					return;
				}
				
				
				if (
				trending != null &&
				!trending.isEmpty()
				) {
					
					/*
                 * This is enough initial content to build Home.
                 */
					homeInitialDataReady =
					true;
					
					
					bindHeroMovie(
					trending.get(0)
					);
					
					heroTrending.clear();
					for (Movie movie : trending) {
						if (heroTrending.size() == BecauseYouWatchedPicker.MAX_PICKS) break;
						if (movie != null && movie.getTmdbId() > 0
								&& BecauseYouWatchedPicker.has(movie.getBackdropUrl())
								&& !"person".equalsIgnoreCase(movie.getMediaType())) {
							heroTrending.add(movie);
						}
					}
					applyHeroPager();
					
					
					addHomeRow(
					"Trending Now",
					trending
					);
					
				} else {
					
					/*
                 * API completed but returned no hero.
                 * Never leave loading stuck forever.
                 */
					homeInitialDataReady =
					true;
					
					
					homeHeroImageReady =
					true;
					
					
					maybeFinishHomeLoading();
				}
				
				
				/*
             * Remaining rows continue independently.
             */
				loadNewReleases();
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				if (
				binding == null ||
				!isAdded()
				) {
					return;
				}
				
				
				/*
             * Network failure must never leave the
             * full-page skeleton running forever.
             */
				homeInitialDataReady =
				true;
				
				
				homeHeroImageReady =
				true;
				
				
				maybeFinishHomeLoading();
				
				
				Toast.makeText(
				requireContext(),
				error,
				Toast.LENGTH_SHORT
				).show();
				
				
				/*
             * Still try loading the remaining Home content.
             */
				loadNewReleases();
			}
		}
		);
	}
	
	private void loadNewReleases() {
		tmdbApi.getNowPlayingMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				if (movies != null && !movies.isEmpty()) {
					addHomeRow(
					"New Releases",
					movies
					);
				}
				
				loadUpcomingMovies();
			}
			
			@Override
			public void onError(String error) {
				loadUpcomingMovies();
			}
		});
	}
	
	private void loadPopularMovies() {
		tmdbApi.getPopularMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				if (movies != null && !movies.isEmpty()) {
					if (
					movies != null
					&& !movies.isEmpty()
					) {
						
						addHomeRow(
						"Popular Movies",
						movies
						);
					}
				}
				
				loadPopularTv();
			}
			
			@Override
			public void onError(String error) {
				loadPopularTv();
			}
		});
	}
	
	private void loadPopularTv() {
		tmdbApi.getPopularTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> tvShows) {
				if (tvShows != null && !tvShows.isEmpty()) {
					if (
					tvShows != null
					&& !tvShows.isEmpty()
					) {
						
						addHomeRow(
						"Popular TV Series",
						tvShows
						);
					}
				}
				
				loadNigeriaMovies();
			}
			
			@Override
			public void onError(String error) {
				loadNigeriaMovies();
			}
		});
	}
	
	private void loadHeroImage(
	String backdropUrl,
	String posterUrl
	) {
		
		if (
		binding == null ||
		!isAdded()
		) {
			return;
		}
		
		
		homeHeroImageReady =
		false;
		
		
		String imageUrl =
		backdropUrl;
		
		
		if (
		imageUrl == null ||
		imageUrl.trim().isEmpty()
		) {
			
			imageUrl =
			posterUrl;
		}
		
		
		// ========================================================
		// PREPARE HERO
		// ========================================================
		
		Glide.with(this)
		.clear(
		binding.heroImage
		);
		
		
		binding.heroImage
		.animate()
		.cancel();
		
		
		binding.homeHeroImageSkeleton
		.animate()
		.cancel();
		
		
		binding.heroImage
		.setImageDrawable(
		null
		);
		
		
		binding.heroImage
		.setAlpha(
		0f
		);
		
		
		binding.heroImage
		.setVisibility(
		View.INVISIBLE
		);
		
		
		/*
     * Local hero shimmer.
     *
     * During initial loading the full-page overlay covers this,
     * but after that it is useful for TV hero switching too.
     */
		binding.homeHeroImageSkeleton
		.setAlpha(
		1f
		);
		
		
		binding.homeHeroImageSkeleton
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.homeHeroImageSkeleton
		.startShimmer();
		
		
		// ========================================================
		// NO IMAGE AVAILABLE
		// ========================================================
		
		if (
		imageUrl == null ||
		imageUrl.trim().isEmpty()
		) {
			
			finishInitialHeroImage(
			false
			);
			
			return;
		}
		
		
		// ========================================================
		// LOAD BACKDROP
		// ========================================================
		
		Glide.with(this)
		.load(
		imageUrl
		)
		.override(
		1080,
		720
		)
		.centerCrop()
		.dontAnimate()
		.listener(
		new RequestListener<Drawable>() {
			
			@Override
			public boolean onLoadFailed(
			@Nullable GlideException e,
			Object model,
			Target<Drawable> target,
			boolean isFirstResource
			) {
				
				finishInitialHeroImage(
				false
				);
				
				return false;
			}
			
			
			@Override
			public boolean onResourceReady(
			Drawable resource,
			Object model,
			Target<Drawable> target,
			DataSource dataSource,
			boolean isFirstResource
			) {
				
				finishInitialHeroImage(
				true
				);
				
				return false;
			}
		}
		)
		.into(
		binding.heroImage
		);
	}
	
	private void finishInitialHeroImage(
	boolean success
	) {
		
		if (
		binding == null ||
		!isAdded()
		) {
			return;
		}
		
		
		binding.homeHeroImageSkeleton
		.animate()
		.cancel();
		
		
		binding.homeHeroImageSkeleton
		.stopShimmer();
		
		
		if (success) {
			
			binding.heroImage
			.setBackgroundColor(
			Color.TRANSPARENT
			);
			
			
			binding.heroImage
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.heroImage
			.setAlpha(
			0f
			);
			
			
			binding.heroImage
			.animate()
			.alpha(
			1f
			)
			.setDuration(
			180L
			)
			.start();
			
		} else {
			
			/*
         * Clean dark fallback.
         * No Streamix red placeholder.
         */
			binding.heroImage
			.setImageDrawable(
			null
			);
			
			
			binding.heroImage
			.setBackgroundColor(
			Color.BLACK
			);
			
			
			binding.heroImage
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.heroImage
			.setAlpha(
			1f
			);
		}
		
		
		binding.homeHeroImageSkeleton
		.setVisibility(
		View.GONE
		);
		
		
		binding.homeHeroImageSkeleton
		.setAlpha(
		1f
		);
		
		
		homeHeroImageReady =
		true;
		
		
		maybeFinishHomeLoading();
	}
	
	private void maybeFinishHomeLoading() {
		
		if (
		!homeInitialDataReady ||
		!homeHeroImageReady
		) {
			
			return;
		}
		
		
		showHomeLoading(
		false
		);
	}
	
	private void showHomeLoading(
	boolean loading
	) {
		
		if (binding == null) {
			return;
		}
		
		
		homeLoading =
		loading;
		
		
		binding.homeSkeletonOverlay
		.animate()
		.cancel();
		
		
		if (loading) {
			
			binding.homeSkeletonOverlay
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.homeSkeletonOverlay
			.setAlpha(
			1f
			);
			
			
			return;
		}
		
		
		binding.homeSkeletonOverlay
		.animate()
		.alpha(
		0f
		)
		.setDuration(
		180L
		)
		.withEndAction(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				binding != null &&
				!homeLoading
				) {
					
					binding.homeSkeletonOverlay
					.setVisibility(
					View.GONE
					);
					
					
					binding.homeSkeletonOverlay
					.setAlpha(
					1f
					);
				}
			}
		}
		)
		.start();
	}
	
	private void loadUpcomingMovies() {
		tmdbApi.getUpcomingMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				ArrayList<Movie> comingSoon = new ArrayList<>();
				
				if (movies != null && !movies.isEmpty()) {
					for (int i = 0; i < movies.size(); i++) {
						Movie movie = movies.get(i);
						
						if (isFutureReleaseDate(movie.getReleaseDate())) {
							movie.setBadgeText("Soon");
							comingSoon.add(movie);
						}
					}
				}
				
				if (!comingSoon.isEmpty()) {
					if (!comingSoon.isEmpty()) {
						
						addHomeRow(
						"Coming Soon",
						comingSoon
						);
					}
				}
				
				/*
				 * The large provider spotlight deliberately loads here so it is
				 * inserted immediately after Coming Soon and before Popular Movies.
				 */
				loadProviderSpotlightShelf();
			}
			
			@Override
			public void onError(String error) {
				loadProviderSpotlightShelf();
			}
		});
	}


	// ============================================================
	// ROTATING PROVIDER SPOTLIGHT
	// ============================================================

	private void loadProviderSpotlightShelf() {
		if (tmdbApi == null) {
			loadPopularMovies();
			return;
		}


		tmdbApi.getProviders(
		new TmdbApiClient.Callback<ProviderListResult>() {
			@Override
			public void onSuccess(ProviderListResult result) {
				if (
				!isAdded()
				|| binding == null
				) {
					return;
				}


				ArrayList<ProviderInfo> candidates =
				buildProviderSpotlightCandidates(result);


				if (candidates.isEmpty()) {
					loadPopularMovies();
					return;
				}


				/*
				 * Every fresh Home load gets a different major service when
				 * possible: Netflix, Hulu, Apple TV+, Prime Video, Disney+, Max,
				 * Paramount+, Peacock, Crunchyroll, MUBI, STARZ, etc.
				 */
				Collections.shuffle(
				candidates,
				new Random(System.nanoTime())
				);


				tryProviderSpotlightCandidate(
				candidates,
				0
				);
			}


			@Override
			public void onError(String error) {
				loadPopularMovies();
			}
		}
		);
	}


	private ArrayList<ProviderInfo> buildProviderSpotlightCandidates(
	ProviderListResult result
	) {
		ArrayList<ProviderInfo> output =
		new ArrayList<>();


		if (
		result == null
		|| result.providers == null
		) {
			return output;
		}


		HashSet<Integer> seenProviderIds =
		new HashSet<>();


		for (ProviderInfo provider : result.providers) {
			if (
			provider == null
			|| provider.id <= 0
			|| !isProviderSpotlightEligible(provider.name)
			|| seenProviderIds.contains(provider.id)
			) {
				continue;
			}


			seenProviderIds.add(provider.id);
			output.add(provider);
		}


		return output;
	}


	private boolean isProviderSpotlightEligible(String providerName) {
		String name =
		providerName == null
		? ""
		: providerName.trim().toLowerCase(Locale.US);


		if (name.isEmpty()) {
			return false;
		}


		return
		name.contains("netflix")
		|| name.equals("hulu")
		|| name.contains("apple tv")
		|| name.contains("prime video")
		|| name.contains("amazon prime")
		|| name.contains("disney")
		|| name.equals("max")
		|| name.contains("hbo max")
		|| name.contains("paramount")
		|| name.contains("peacock")
		|| name.contains("crunchyroll")
		|| name.equals("mubi")
		|| name.contains("starz")
		|| name.contains("britbox")
		|| name.contains("discovery+")
		|| name.contains("discovery plus");
	}


	private void tryProviderSpotlightCandidate(
	final ArrayList<ProviderInfo> candidates,
	final int index
	) {
		if (
		!isAdded()
		|| binding == null
		) {
			return;
		}


		if (
		candidates == null
		|| index < 0
		|| index >= candidates.size()
		) {
			loadPopularMovies();
			return;
		}


		final ProviderInfo provider =
		candidates.get(index);


		if (provider == null || provider.id <= 0) {
			tryProviderSpotlightCandidate(
			candidates,
			index + 1
			);
			return;
		}


		/*
		 * Editorial shelf rather than local subscription availability.
		 * US gives the broadest major-platform catalog and allows services such
		 * as Hulu to participate even when the device locale is elsewhere.
		 */
		tmdbApi.getProviderHome(
		provider.id,
		"US",
		new TmdbApiClient.Callback<ProviderHomeResult>() {
			@Override
			public void onSuccess(ProviderHomeResult result) {
				if (
				!isAdded()
				|| binding == null
				) {
					return;
				}


				ArrayList<Movie> movies =
				buildProviderSpotlightMovies(result);


				if (
				movies.size()
				< PROVIDER_SPOTLIGHT_MIN_ITEMS
				) {
					tryProviderSpotlightCandidate(
					candidates,
					index + 1
					);
					return;
				}


				providerSpotlightMediaKeys.clear();


				for (Movie movie : movies) {
					String key = mediaKey(movie);


					if (!key.isEmpty()) {
						providerSpotlightMediaKeys.add(key);
					}
				}


				String displayProvider =
				providerSpotlightDisplayName(
				provider.name
				);


				addHomeRow(
				"Only on " + displayProvider,
				movies
				);


				loadPopularMovies();
			}


			@Override
			public void onError(String error) {
				tryProviderSpotlightCandidate(
				candidates,
				index + 1
				);
			}
		}
		);
	}


	private ArrayList<Movie> buildProviderSpotlightMovies(
	ProviderHomeResult result
	) {
		LinkedHashMap<String, Movie> unique =
		new LinkedHashMap<>();


		HashSet<String> alreadyVisible =
		collectVisibleHomeMediaKeys();


		if (result != null) {
			addProviderSpotlightMovie(
			unique,
			alreadyVisible,
			result.hero
			);


			if (result.top10 != null) {
				for (Movie movie : result.top10) {
					addProviderSpotlightMovie(
					unique,
					alreadyVisible,
					movie
					);
				}
			}


			if (result.rows != null) {
				for (GenreRow row : result.rows) {
					if (
					row == null
					|| row.getMovies() == null
					) {
						continue;
					}


					for (Movie movie : row.getMovies()) {
						addProviderSpotlightMovie(
						unique,
						alreadyVisible,
						movie
						);
					}
				}
			}
		}


		ArrayList<Movie> output =
		new ArrayList<>(unique.values());


		/*
		 * Keep provider selection random, but also avoid presenting exactly the
		 * same provider item ordering every time its cached catalog is reused.
		 */
		Collections.shuffle(
		output,
		new Random(System.nanoTime())
		);


		if (output.size() > PROVIDER_SPOTLIGHT_MAX_ITEMS) {
			return new ArrayList<>(
			output.subList(
			0,
			PROVIDER_SPOTLIGHT_MAX_ITEMS
			)
			);
		}


		return output;
	}


	private void addProviderSpotlightMovie(
	LinkedHashMap<String, Movie> unique,
	HashSet<String> alreadyVisible,
	Movie movie
	) {
		if (movie == null || movie.getTmdbId() <= 0) {
			return;
		}


		String posterUrl =
		movie.getPosterUrl();


		if (posterUrl == null || posterUrl.trim().isEmpty()) {
			return;
		}


		String key =
		mediaKey(movie);


		if (
		key.isEmpty()
		|| alreadyVisible.contains(key)
		|| unique.containsKey(key)
		) {
			return;
		}


		unique.put(
		key,
		movie
		);
	}


	private HashSet<String> collectVisibleHomeMediaKeys() {
		HashSet<String> keys =
		new HashSet<>();


		if (currentHeroMovie != null) {
			String heroKey = mediaKey(currentHeroMovie);


			if (!heroKey.isEmpty()) {
				keys.add(heroKey);
			}
		}


		for (GenreRow row : homeRows) {
			if (row == null || row.getMovies() == null) {
				continue;
			}


			for (Movie movie : row.getMovies()) {
				String key = mediaKey(movie);


				if (!key.isEmpty()) {
					keys.add(key);
				}
			}
		}


		for (Movie movie : topNigeriaMovies) {
			String key = mediaKey(movie);


			if (!key.isEmpty()) {
				keys.add(key);
			}
		}


		for (Movie movie : topTvShowsToday) {
			String key = mediaKey(movie);


			if (!key.isEmpty()) {
				keys.add(key);
			}
		}


		return keys;
	}


	private String mediaKey(Movie movie) {
		if (movie == null || movie.getTmdbId() <= 0) {
			return "";
		}


		String mediaType =
		movie.getMediaType();


		if (mediaType == null) {
			mediaType = "movie";
		}


		mediaType =
		mediaType.trim().toLowerCase(Locale.US);


		if (
		mediaType.equals("series")
		|| mediaType.equals("show")
		|| mediaType.equals("tv_show")
		|| mediaType.equals("tvshow")
		) {
			mediaType = "tv";
		}


		if (!mediaType.equals("tv")) {
			mediaType = "movie";
		}


		return mediaType + "_" + movie.getTmdbId();
	}


	private String providerSpotlightDisplayName(String providerName) {
		String value =
		providerName == null
		? "Streaming"
		: providerName.trim();


		String lower =
		value.toLowerCase(Locale.US);


		if (lower.contains("netflix")) {
			return "Netflix";
		}


		if (lower.equals("hulu")) {
			return "Hulu";
		}


		if (lower.contains("apple tv")) {
			return "Apple TV+";
		}


		if (
		lower.contains("prime video")
		|| lower.contains("amazon prime")
		) {
			return "Prime Video";
		}


		if (lower.contains("disney")) {
			return "Disney+";
		}


		if (
		lower.equals("max")
		|| lower.contains("hbo max")
		) {
			return "Max";
		}


		if (lower.contains("paramount")) {
			return "Paramount+";
		}


		if (lower.contains("peacock")) {
			return "Peacock";
		}


		if (lower.contains("crunchyroll")) {
			return "Crunchyroll";
		}


		if (lower.equals("mubi")) {
			return "MUBI";
		}


		if (lower.contains("starz")) {
			return "STARZ";
		}


		if (lower.contains("britbox")) {
			return "BritBox";
		}


		if (lower.contains("discovery")) {
			return "discovery+";
		}


		return value.isEmpty()
		? "Streaming"
		: value;
	}


	private boolean isProviderSpotlightTitle(String title) {
		return title != null
		&& title.trim().toLowerCase(Locale.US).startsWith("only on ");
	}
	
	private boolean isFutureReleaseDate(String releaseDate) {
		if (releaseDate == null || releaseDate.trim().isEmpty()) {
			return false;
		}
		
		try {
			java.text.SimpleDateFormat format =
			new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
			
			format.setLenient(false);
			
			java.util.Date release = format.parse(releaseDate);
			
			java.util.Calendar todayCal = java.util.Calendar.getInstance();
			todayCal.set(java.util.Calendar.HOUR_OF_DAY, 0);
			todayCal.set(java.util.Calendar.MINUTE, 0);
			todayCal.set(java.util.Calendar.SECOND, 0);
			todayCal.set(java.util.Calendar.MILLISECOND, 0);
			
			java.util.Date today = todayCal.getTime();
			
			return release != null && release.after(today);
			
		} catch (Exception e) {
			return false;
		}
		
	}
	
	
	// ============================================================
	// RESPONSIVE MOBILE HOME GEOMETRY
	// ============================================================
	private void setupResponsiveMobileHomeLayout() {
		if (
		binding == null
		|| isTvRemoteFocusEnabled()
		) {
			return;
		}


		final View root =
		binding.getRoot();


		root.post(
		new Runnable() {
			@Override
			public void run() {
				if (
				binding == null
				|| !isAdded()
				) {
					return;
				}


				int viewportWidth =
				root.getWidth();


				int viewportHeight =
				root.getHeight();


				DisplayMetrics metrics =
				getResources()
				.getDisplayMetrics();


				if (viewportWidth <= 0) {
					viewportWidth =
					metrics.widthPixels;
				}


				if (viewportHeight <= 0) {
					viewportHeight =
					metrics.heightPixels;
				}


				if (
				viewportWidth <= 0
				|| viewportHeight <= 0
				) {
					return;
				}


				/*
				 * Hero height follows the device viewport instead of a fixed
				 * @dimen value. Portrait uses about 64% of visible height,
				 * keeping the hero proportion consistent between a phone and
				 * an emulator with a different density/resolution.
				 */
				float heroHeightFraction =
				viewportHeight >= viewportWidth
				? 0.74f
				: 0.90f;


				int heroHeight =
				Math.max(
				1,
				Math.round(
				viewportHeight * heroHeightFraction
				)
				);


				setResponsiveViewHeight(
				R.id.frame_layout11,
				heroHeight
				);


				/* Keep the full-page loading skeleton exactly aligned. */
				setResponsiveViewHeight(
				R.id.frame_layout33,
				heroHeight
				);


				/*
				 * The provider rail previously used a fixed 82dp top margin.
				 * 14.5% of hero height reproduces that placement on a typical
				 * phone while scaling cleanly with the hero itself.
				 */
				int providerTopMargin =
				Math.round(
				heroHeight * 0.145f
				);


				setResponsiveTopMargin(
				R.id.providerRailRecyclerView,
				providerTopMargin
				);


				setResponsiveTopMargin(
				R.id.hscroll4,
				providerTopMargin
				);


				/*
				 * Match the loading poster skeletons to PosterAdapter's new
				 * responsive standard-card geometry.
				 */
				int standardPosterWidth =
				Math.max(
				1,
				Math.round(
				viewportWidth * 0.255f
				)
				);


				int standardPosterHeight =
				Math.max(
				1,
				Math.round(
				standardPosterWidth * 1.5f
				)
				);


				int cardGap =
				Math.max(
				1,
				Math.round(
				viewportWidth * 0.018f
				)
				);


				int railSideInset =
				Math.max(
				1,
				Math.round(
				viewportWidth * 0.030f
				)
				);


				int[] skeletonPosterIds =
				new int[] {
				R.id.skeleton_shimmer_view53,
				R.id.skeleton_shimmer_view54,
				R.id.skeleton_shimmer_view55,
				R.id.skeleton_shimmer_view56,
				R.id.skeleton_shimmer_view60,
				R.id.skeleton_shimmer_view61,
				R.id.skeleton_shimmer_view62
				};


				for (
				int i = 0;
				i < skeletonPosterIds.length;
				i++
				) {
					boolean firstInRow =
					i == 0
					|| i == 4;


					setResponsiveSkeletonPosterSize(
					skeletonPosterIds[i],
					standardPosterWidth,
					standardPosterHeight,
					firstInRow ? 0 : cardGap
					);
				}


				setResponsiveHorizontalPadding(
				R.id.linear52,
				railSideInset
				);


				setResponsiveHorizontalPadding(
				R.id.linear59,
				railSideInset
				);
			}
		}
		);
	}


	private void setResponsiveViewHeight(
	int viewId,
	int height
	) {
		if (binding == null) {
			return;
		}


		View view =
		binding.getRoot()
		.findViewById(
		viewId
		);


		if (view == null) {
			return;
		}


		ViewGroup.LayoutParams params =
		view.getLayoutParams();


		if (params == null) {
			return;
		}


		params.height =
		height;


		view.setLayoutParams(
		params
		);
	}


	private void setResponsiveTopMargin(
	int viewId,
	int topMargin
	) {
		if (binding == null) {
			return;
		}


		View view =
		binding.getRoot()
		.findViewById(
		viewId
		);


		if (view == null) {
			return;
		}


		ViewGroup.LayoutParams rawParams =
		view.getLayoutParams();


		if (
		!(rawParams
		instanceof ViewGroup.MarginLayoutParams)
		) {
			return;
		}


		ViewGroup.MarginLayoutParams params =
		(ViewGroup.MarginLayoutParams) rawParams;


		params.topMargin =
		topMargin;


		view.setLayoutParams(
		params
		);
	}


	private void setResponsiveSkeletonPosterSize(
	int viewId,
	int width,
	int height,
	int startMargin
	) {
		if (binding == null) {
			return;
		}


		View view =
		binding.getRoot()
		.findViewById(
		viewId
		);


		if (view == null) {
			return;
		}


		ViewGroup.LayoutParams rawParams =
		view.getLayoutParams();


		if (rawParams == null) {
			return;
		}


		rawParams.width =
		width;


		rawParams.height =
		height;


		if (
		rawParams
		instanceof ViewGroup.MarginLayoutParams
		) {
			ViewGroup.MarginLayoutParams marginParams =
			(ViewGroup.MarginLayoutParams) rawParams;


			marginParams.leftMargin =
			startMargin;


			if (Build.VERSION.SDK_INT >= 17) {
				marginParams.setMarginStart(
				startMargin
				);
			}
		}


		view.setLayoutParams(
		rawParams
		);
	}


	private void setResponsiveHorizontalPadding(
	int viewId,
	int horizontalPadding
	) {
		if (binding == null) {
			return;
		}


		View view =
		binding.getRoot()
		.findViewById(
		viewId
		);


		if (view == null) {
			return;
		}


		view.setPadding(
		horizontalPadding,
		view.getPaddingTop(),
		horizontalPadding,
		view.getPaddingBottom()
		);
	}


	public void _makeStatusBarTransparent() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			Window window = requireActivity().getWindow();
			
			window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
			window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
			window.setStatusBarColor(Color.TRANSPARENT);
			
			window.getDecorView().setSystemUiVisibility(
			View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
			View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
			);
		}
	}
	
	
	public void _continueWatch() {
	}
	
	
	private void setupContinueWatching() {
		
		continueWatchingItems =
		new ArrayList<>();
		
		
		continueWatchingAdapter =
		new ContinueWatchingAdapter(
		continueWatchingItems
		);
		
		
		LinearLayoutManager layoutManager =
		new LinearLayoutManager(
		requireContext(),
		LinearLayoutManager.HORIZONTAL,
		false
		);
		
		
		binding.continueWatchingRecyclerView
		.setLayoutManager(
		layoutManager
		);
		
		
		binding.continueWatchingRecyclerView
		.setAdapter(
		continueWatchingAdapter
		);
		
		
		binding.continueWatchingRecyclerView
		.setClipToPadding(
		false
		);
		
		
		binding.continueWatchingRecyclerView
		.setClipChildren(
		false
		);
		
		
		binding.continueWatchingRecyclerView
		.setNestedScrollingEnabled(
		false
		);
		
		
		binding.continueWatchingRecyclerView
		.setOverScrollMode(
		View.OVER_SCROLL_NEVER
		);
		
		
		binding.continueWatchingRecyclerView
		.setItemAnimator(
		null
		);
		
		
		/*
     * RecyclerView itself must NOT become the cursor.
     * Its movie cards / Remove buttons own focus.
     */
		binding.continueWatchingRecyclerView
		.setFocusable(
		false
		);
		
		
		binding.continueWatchingRecyclerView
		.setFocusableInTouchMode(
		false
		);
		
		
		binding.continueWatchingRecyclerView
		.setDescendantFocusability(
		ViewGroup.FOCUS_AFTER_DESCENDANTS
		);
		
		
		binding.continueWatchingRecyclerView
		.setPreserveFocusAfterLayout(
		true
		);
		
		
		/*
     * Allow the focused card to draw outside its normal bounds.
     */
		binding.continueWatchingSection
		.setClipChildren(
		false
		);
		
		
		int sidePadding =
		dpToPx(
		42
		);
		
		
		binding.continueWatchingRecyclerView
		.setPadding(
		sidePadding,
		0,
		sidePadding,
		0
		);
		
		
		/*
     * Center Snap/Zoom is useful for touch/mobile,
     * but on TV it competes with DPAD focus ownership.
     */
		if (
		getResources()
		.getBoolean(
		R.bool.enable_continue_watching_snap_zoom
		)
		&& !isTvRemoteFocusEnabled()
		) {
			
			LinearSnapHelper snapHelper =
			new LinearSnapHelper();
			
			
			snapHelper.attachToRecyclerView(
			binding.continueWatchingRecyclerView
			);
			
			
			attachCenterZoomEffect(
			binding.continueWatchingRecyclerView
			);
		}
		
		
		binding.continueWatchingSection
		.setVisibility(
		View.GONE
		);
	}
	
	private void loadContinueWatching() {
		
		if (
		binding == null
		|| !isAdded()
		) {
			return;
		}
		
		/*
		 * LOCAL-FIRST RULE:
		 *
		 * Render the local snapshot immediately. The server response is then
		 * reconciled per media identity instead of replacing this list.
		 */
		final ArrayList<ContinueWatchingItem> localItems =
		ContinueWatchingStore.load(requireContext());
		
		showContinueWatchingItems(localItems);
		
		final int loadGeneration =
		++continueWatchingLoadGeneration;
		
		if (
		!StreamixSession.isLoggedIn(requireContext())
		|| accountApi == null
		) {
			return;
		}
		
		accountApi.getContinueWatching(
		1,
		20,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				if (
				binding == null
				|| !isAdded()
				|| loadGeneration != continueWatchingLoadGeneration
				) {
					return;
				}
				
				ArrayList<ContinueWatchingItem> serverItems =
				parseServerContinueWatching(result);
				
				ArrayList<ContinueWatchingItem> merged =
				mergeContinueWatchingLocalFirst(
				localItems,
				serverItems
				);
				
				showContinueWatchingItems(merged);
				
				/*
				 * A server refresh may have supplied a newer progress_version for
				 * dirty local rows. Give the durable worker another chance now.
				 */
				StreamixPlaybackCloseSync.drainPending(requireContext());
			}
			
			@Override
			public void onError(String error) {
				if (
				binding == null
				|| !isAdded()
				|| loadGeneration != continueWatchingLoadGeneration
				) {
					return;
				}
				
				/*
				 * Keep the already-rendered local state. Do NOT recursively call
				 * loadContinueWatching(); that previously created an offline retry
				 * loop while connectivity remained unavailable.
				 */
			}
		}
		);
	}
	
	private ArrayList<ContinueWatchingItem> mergeContinueWatchingLocalFirst(
	ArrayList<ContinueWatchingItem> localItems,
	ArrayList<ContinueWatchingItem> serverItems
	) {
		/*
		 * The network request may finish after a close-sync acknowledgement or
		 * another local save. Re-read the store at reconciliation time so the
		 * dirty decision is based on current durable state, not a stale object.
		 */
		localItems = ContinueWatchingStore.load(requireContext());
		
		LinkedHashMap<String, ContinueWatchingItem> localByKey =
		new LinkedHashMap<>();
		
		if (localItems != null) {
			for (ContinueWatchingItem local : localItems) {
				if (local == null || local.mediaId <= 0) continue;
				localByKey.put(continueWatchingIdentity(local), local);
			}
		}
		
		LinkedHashMap<String, ContinueWatchingItem> serverByKey =
		new LinkedHashMap<>();
		
		if (serverItems != null) {
			for (ContinueWatchingItem server : serverItems) {
				if (server == null || server.mediaId <= 0) continue;
				
				/*
				 * A dirty completion tombstone must outrank a stale server GET.
				 * The older five-minute close-sync marker remains as an additional
				 * race guard for already-acknowledged completions.
				 */
				ContinueWatchingStore.Snapshot localSnapshot =
				ContinueWatchingStore.getSnapshot(
				requireContext(),
				server.mediaType,
				server.mediaId,
				server.seasonNumber,
				server.episodeNumber
				);
				
				if (
				(localSnapshot.exists
				&& localSnapshot.dirty
				&& localSnapshot.completed)
				|| StreamixPlaybackCloseSync.isRecentCompletion(
				requireContext(),
				server.mediaType,
				server.mediaId,
				server.seasonNumber,
				server.episodeNumber
				)
				) {
					continue;
				}
				
				serverByKey.put(continueWatchingIdentity(server), server);
			}
		}
		
		ArrayList<ContinueWatchingItem> result = new ArrayList<>();
		HashSet<String> emitted = new HashSet<>();
		
		/*
		 * Unsynced local mutations are authoritative regardless of age.
		 */
		if (localItems != null) {
			for (ContinueWatchingItem local : localItems) {
				if (
				local == null
				|| local.mediaId <= 0
				|| !local.localDirty
				) {
					continue;
				}
				
				String key = continueWatchingIdentity(local);
				ContinueWatchingItem server = serverByKey.get(key);
				
				if (server != null) {
					local.serverBacked = true;
					local.progressVersion = server.progressVersion;
					
					ContinueWatchingStore.updateProgressVersionKeepingDirty(
					requireContext(),
					local.mediaType,
					local.mediaId,
					local.seasonNumber,
					local.episodeNumber,
					server.progressVersion
					);
				}
				
				result.add(local);
				emitted.add(key);
			}
		}
		
		/*
		 * For clean/local-missing rows, the server is allowed to win. Persist
		 * that result locally so the next offline Home has the same position.
		 */
		for (Map.Entry<String, ContinueWatchingItem> entry : serverByKey.entrySet()) {
			if (!emitted.add(entry.getKey())) {
				continue;
			}
			ContinueWatchingItem server = entry.getValue();
			ContinueWatchingStore.saveServerItem(requireContext(), server);
			ContinueWatchingStore.Snapshot saved = ContinueWatchingStore.getSnapshot(requireContext(), server.mediaType,
					server.mediaId, server.seasonNumber, server.episodeNumber);
			server.watchedAt = saved.watchedAt;
			if (!BecauseYouWatchedPicker.has(server.posterUrl)) server.posterUrl = saved.posterUrl;
			if (!BecauseYouWatchedPicker.has(server.backdropUrl)) server.backdropUrl = saved.backdropUrl;
			result.add(server);
		}
		// Remember this order. Titles the server no longer lists are remembered at the back.
		ArrayList<ContinueWatchingItem> order = new ArrayList<>(result);
		if (localItems != null) {
			for (ContinueWatchingItem local : localItems) {
				if (local != null && !emitted.contains(continueWatchingIdentity(local))) order.add(local);
			}
		}
		ContinueWatchingOrder.saveOrder(requireContext(), order);
		return result;
	}
	
	private String continueWatchingIdentity(ContinueWatchingItem item) {
		if (item == null) return "";
		
		if (item.isEpisode()) {
			return "tv:"
			+ item.mediaId
			+ ":s" + item.seasonNumber
			+ ":e" + item.episodeNumber;
		}
		
		return (
		"tv".equalsIgnoreCase(item.mediaType)
		? "tv:"
		: "movie:"
		)
		+ item.mediaId;
	}

	private void loadLocalContinueWatching() {
		
		if (
		binding == null
		|| !isAdded()
		) {
			return;
		}
		
		if (!StreamixSession.isLoggedIn(requireContext())) {
			clearContinueWatchingForLoggedOutUser();
			return;
		}
		
		
		ArrayList<ContinueWatchingItem>
		localItems =
		ContinueWatchingStore.load(
		requireContext()
		);
		
		
		showContinueWatchingItems(
		localItems
		);
	}
	
	private void clearContinueWatchingForLoggedOutUser() {
		
		/*
     * Invalidate any Continue Watching request that was started
     * before the user logged out.
     */
		continueWatchingLoadGeneration++;
		
		if (continueWatchingItems != null) {
			continueWatchingItems.clear();
		}
		
		if (continueWatchingAdapter != null) {
			continueWatchingAdapter.notifyDataSetChanged();
		}
		
		if (binding != null) {
			binding.continueWatchingSection.setVisibility(
			View.GONE
			);
		}
	}
	
	
	private void showContinueWatchingItems(
	ArrayList<ContinueWatchingItem> items
	) {
		
		if (
		binding == null
		|| continueWatchingAdapter == null
		) {
			return;
		}
		
		if (
		!isAdded()
		|| !StreamixSession.isLoggedIn(requireContext())
		) {
			clearContinueWatchingForLoggedOutUser();
			return;
		}
		
		
		// YouTube history is local-only; kids profiles never see it.
		if (!isKidsMode()) {
			items = YouTubeContinueWatching.merge(requireContext(), items);
		}
		
		
		continueWatchingItems.clear();
		
		
		if (
		items != null
		&& !items.isEmpty()
		) {
			
			int limit =
			Math.min(
			20,
			items.size()
			);
			
			
			for (
			int i = 0;
			i < limit;
			i++
			) {
				
				ContinueWatchingItem item =
				items.get(i);
				
				
				if (
				item != null
				&& item.mediaId > 0
				) {
					
					continueWatchingItems.add(
					item
					);
				}
			}
		}
		
		
		continueWatchingAdapter
		.notifyDataSetChanged();
		
		
		binding.continueWatchingSection
		.setVisibility(
		continueWatchingItems.isEmpty()
		? View.GONE
		: View.VISIBLE
		);
	}
	
	
	private ArrayList<ContinueWatchingItem>
	parseServerContinueWatching(
	JSONObject root
	) {
		
		ArrayList<ContinueWatchingItem> items =
		new ArrayList<>();
		
		
		JSONArray array =
		extractContinueWatchingArray(
		root
		);
		
		
		if (array == null) {
			return items;
		}
		
		
		for (
		int i = 0;
		i < array.length();
		i++
		) {
			
			JSONObject object =
			array.optJSONObject(i);
			
			
			if (object == null) {
				continue;
			}
			
			
			// ========================================================
			// MEDIA ID
			// ========================================================
			
			int mediaId =
			object.optInt(
			"tmdb_id",
			object.optInt(
			"id",
			0
			)
			);
			
			
			if (mediaId <= 0) {
				continue;
			}
			
			
			// ========================================================
			// MEDIA TYPE
			// ========================================================
			
			String mediaType =
			object.optString(
			"media_type",
			"movie"
			)
			.trim()
			.toLowerCase(
			java.util.Locale.US
			);
			
			
			if (
			!"tv".equals(
			mediaType
			)
			) {
				
				mediaType =
				"movie";
			}
			
			
			// ========================================================
			// TITLES
			// ========================================================
			
			String title =
			cleanContinueWatchingString(
			object.optString(
			"title",
			""
			)
			);
			
			
			String showTitle =
			cleanContinueWatchingString(
			object.optString(
			"show_title",
			""
			)
			);
			
			
			String episodeTitle =
			cleanContinueWatchingString(
			object.optString(
			"episode_title",
			""
			)
			);
			
			
			if (
			"tv".equals(
			mediaType
			)
			&& title.isEmpty()
			&& !showTitle.isEmpty()
			) {
				
				title =
				showTitle;
			}
			
			
			// ========================================================
			// ARTWORK
			// ========================================================
			
			String poster =
			cleanContinueWatchingString(
			object.optString(
			"poster_url",
			""
			)
			);
			
			
			String backdrop =
			cleanContinueWatchingString(
			object.optString(
			"backdrop_url",
			""
			)
			);
			
			
			String still =
			cleanContinueWatchingString(
			object.optString(
			"still_url",
			
			object.optString(
			"episode_still_url",
			""
			)
			)
			);
			
			
			// ========================================================
			// PROGRESS
			// ========================================================
			
			int position =
			Math.max(
			0,
			
			object.optInt(
			"position_seconds",
			
			object.optInt(
			"progress_seconds",
			0
			)
			)
			);
			
			
			int duration =
			Math.max(
			0,
			
			object.optInt(
			"duration_seconds",
			0
			)
			);
			
			
			/*
         * Items at 00:00 do not belong in Continue Watching.
         */
			if (position <= 0) {
				continue;
			}
			
			
			// ========================================================
			// TV EPISODE IDENTITY
			// ========================================================
			
			int seasonNumber =
			object.optInt(
			"season_number",
			-1
			);
			
			
			int episodeNumber =
			object.optInt(
			"episode_number",
			0
			);
			
			
			int episodeTmdbId =
			object.optInt(
			"episode_tmdb_id",
			0
			);
			
			
			// ========================================================
			// OPTIMISTIC PROGRESS VERSION
			// ========================================================
			
			int progressVersion =
			Math.max(
			0,
			
			object.optInt(
			"progress_version",
			0
			)
			);
			
			
			ContinueWatchingItem item =
			new ContinueWatchingItem(
			
			mediaId,
			mediaType,
			
			title,
			
			poster,
			backdrop,
			
			position,
			duration,
			
			seasonNumber,
			episodeNumber,
			episodeTmdbId,
			
			showTitle,
			episodeTitle,
			still,
			
			progressVersion,
			
			/*
                 * This item came from the account server.
                 */
			true,
			
			0L
			);
			
			
			items.add(
			item
			);
		}
		
		
		return items;
	}
	
	
	private JSONArray extractContinueWatchingArray(
	JSONObject root
	) {
		
		if (root == null) {
			return null;
		}
		
		
		/*
     * Support the response shapes currently used by
     * Streamix and a few compatible wrapped forms.
     */
		JSONArray array =
		root.optJSONArray(
		"results"
		);
		
		
		if (array == null) {
			
			array =
			root.optJSONArray(
			"continue_watching"
			);
		}
		
		
		if (array == null) {
			
			array =
			root.optJSONArray(
			"items"
			);
		}
		
		
		Object data =
		root.opt(
		"data"
		);
		
		
		// ============================================================
		// data: [...]
		// ============================================================
		
		if (
		array == null
		&& data instanceof JSONArray
		) {
			
			array =
			(JSONArray) data;
		}
		
		
		// ============================================================
		// data: { results: [...] }
		// ============================================================
		
		if (
		array == null
		&& data instanceof JSONObject
		) {
			
			JSONObject dataObject =
			(JSONObject) data;
			
			
			array =
			dataObject.optJSONArray(
			"results"
			);
			
			
			if (array == null) {
				
				array =
				dataObject.optJSONArray(
				"continue_watching"
				);
			}
			
			
			if (array == null) {
				
				array =
				dataObject.optJSONArray(
				"items"
				);
			}
			
			
			if (array == null) {
				
				array =
				dataObject.optJSONArray(
				"data"
				);
			}
		}
		
		
		return array;
	}
	
	
	private String cleanContinueWatchingString(
	String value
	) {
		
		if (value == null) {
			return "";
		}
		
		
		value =
		value.trim();
		
		
		if (
		"null".equalsIgnoreCase(
		value
		)
		|| "undefined".equalsIgnoreCase(
		value
		)
		) {
			
			return "";
		}
		
		
		return value;
	}
	
	private void attachCenterZoomEffect(final RecyclerView recyclerView) {
		recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
				super.onScrolled(rv, dx, dy);
				applyCenterZoom(rv);
			}
		});
		
		recyclerView.post(new Runnable() {
			@Override
			public void run() {
				applyCenterZoom(recyclerView);
			}
		});
	}
	
	private void applyCenterZoom(RecyclerView recyclerView) {
		int recyclerCenter = recyclerView.getWidth() / 2;
		
		for (int i = 0; i < recyclerView.getChildCount(); i++) {
			View child = recyclerView.getChildAt(i);
			
			int childCenter = (child.getLeft() + child.getRight()) / 2;
			int distanceFromCenter = Math.abs(recyclerCenter - childCenter);
			
			float distanceRatio = Math.min(1f, distanceFromCenter / (float) recyclerCenter);
			
			float scale = 1.0f - (0.12f * distanceRatio);
			float alpha = 1.0f - (0.25f * distanceRatio);
			
			child.setScaleX(scale);
			child.setScaleY(scale);
			child.setAlpha(alpha);
			
			child.setTranslationY(10f * distanceRatio);
		}
	}
	
	private int dpToPx(int dp) {
		/* Avoid Fragment.getResources() from late DeX/ViewTreeObserver callbacks. */
		float density = homeDisplayDensity > 0f ? homeDisplayDensity : 1f;
		return (int) (dp * density + 0.5f);
	}
	
	
	public void _NigeriansAndMore() {
	}
	
	private void loadNigeriaMovies() {
		prepareCountryTitles();
		if (isGlobalRegion()) {
			loadNigeriaTvShows();
			return;
		}
		tmdbApi.getPagedCountry("movie", activeCountryCode, 1, new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				if (movies != null && !movies.isEmpty()) {
					if (
					movies != null
					&& !movies.isEmpty()
					) {
						
						addHomeRow(
						countryMoviesRowTitle,
						movies
						);
					}
				}
				
				loadNigeriaTvShows();
			}
			
			@Override
			public void onError(String error) {
				loadNigeriaTvShows();
			}
		});
	}
	
	private void loadNigeriaTvShows() {
		prepareCountryTitles();
		if (isGlobalRegion()) {
			loadCartoonMovies();
			return;
		}
		tmdbApi.getPagedCountry("tv", activeCountryCode, 1, new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> shows) {
				if (shows != null && !shows.isEmpty()) {
					if (
					shows != null
					&& !shows.isEmpty()
					) {
						
						addHomeRow(
						countryShowsRowTitle,
						shows
						);
					}
				}
				
				loadCartoonMovies();
			}
			
			@Override
			public void onError(String error) {
				loadCartoonMovies();
			}
		});
	}
	
	private void loadCartoonMovies() {
		tmdbApi.getCartoonMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				if (movies != null && !movies.isEmpty()) {
					if (
					movies != null
					&& !movies.isEmpty()
					) {
						
						addHomeRow(
						"👨‍👩‍👧‍👦 Cartoon Movies",
						movies
						);
					}
				}
				
				loadCartoonTvShows();
			}
			
			@Override
			public void onError(String error) {
				loadCartoonTvShows();
			}
		});
	}
	
	private void loadCartoonTvShows() {
		tmdbApi.getCartoonTvShows(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> shows) {
				if (shows != null && !shows.isEmpty()) {
					if (
					shows != null
					&& !shows.isEmpty()
					) {
						
						addHomeRow(
						"🎎 Cartoon TV Shows",
						shows
						);
					}
				}
				
				loadCrimeMovies();
			}
			
			@Override
			public void onError(String error) {
				loadCrimeMovies();
			}
		});
	}
	
	private void loadCrimeMovies() {
		tmdbApi.getCrimeMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				if (movies != null && !movies.isEmpty()) {
					if (
					movies != null
					&& !movies.isEmpty()
					) {
						
						addHomeRow(
						"🕵️ Crime Movies",
						movies
						);
					}
				}
				
				loadCrimeTvShows();
			}
			
			@Override
			public void onError(String error) {
				loadCrimeTvShows();
			}
		});
	}
	
	private void loadCrimeTvShows() {
		tmdbApi.getCrimeTvShows(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> shows) {
				if (shows != null && !shows.isEmpty()) {
					if (
					shows != null
					&& !shows.isEmpty()
					) {
						
						addHomeRow(
						"🚔 Crime TV Shows",
						shows
						);
					}
				}
				
				loadRomanceMovies();
			}
			
			@Override
			public void onError(String error) {
				loadRomanceMovies();
			}
		});
	}
	
	private void loadRomanceMovies() {
		tmdbApi.getRomanceMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				if (movies != null && !movies.isEmpty()) {
					if (
					movies != null
					&& !movies.isEmpty()
					) {
						
						addHomeRow(
						"💕 Romantic Movies",
						movies
						);
					}
				}
				
				loadRomanticDramaMovies();
			}
			
			@Override
			public void onError(String error) {
				loadRomanticDramaMovies();
			}
		});
	}
	
	private void loadRomanticDramaMovies() {
		tmdbApi.getRomanticDramaMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				if (movies != null && !movies.isEmpty()) {
					if (
					movies != null
					&& !movies.isEmpty()
					) {
						
						addHomeRow(
						"❤️ Romantic Drama",
						movies
						);
					}
				}
				
				loadRomanticTvShows();
			}
			
			@Override
			public void onError(String error) {
				loadRomanticTvShows();
			}
		});
	}
	
	private void loadRomanticTvShows() {
		tmdbApi.getRomanticTvShows(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> shows) {
				if (shows != null && !shows.isEmpty()) {
					if (
					shows != null
					&& !shows.isEmpty()
					) {
						
						addHomeRow(
						"💞 Romantic TV Stories",
						shows
						);
					}
				}
			}
			
			@Override
			public void onError(String error) {
			}
		});
		
	}
	
	
	public void _loadTopRank() {
	}
	
	private void setupTopRankRows() {
		topNigeriaMovies = new ArrayList<>();
		topTvShowsToday = new ArrayList<>();
		
		topNigeriaMoviesAdapter =
		new TopRankAdapter(
		topNigeriaMovies,
		true
		);
		
		
		topTvShowsTodayAdapter =
		new TopRankAdapter(
		topTvShowsToday,
		true
		);
		
		binding.topNigeriaMoviesRecyclerView.setLayoutManager(
		new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
		);
		
		binding.topNigeriaMoviesRecyclerView.setFocusable(false);
		binding.topNigeriaMoviesRecyclerView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
		
		
		binding.topTvShowsTodayRecyclerView.setLayoutManager(
		new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
		);
		
		binding.topTvShowsTodayRecyclerView.setFocusable(false);
		binding.topTvShowsTodayRecyclerView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
		
		binding.topNigeriaMoviesRecyclerView.setAdapter(topNigeriaMoviesAdapter);
		binding.topTvShowsTodayRecyclerView.setAdapter(topTvShowsTodayAdapter);
		
		optimizeRecyclerView(binding.topNigeriaMoviesRecyclerView);
		optimizeRecyclerView(binding.topTvShowsTodayRecyclerView);
		
		binding.topNigeriaMoviesRecyclerView.setClipToPadding(false);
		binding.topTvShowsTodayRecyclerView.setClipToPadding(false);
		
		binding.topNigeriaMoviesSection.setVisibility(View.GONE);
		binding.topTvShowsTodaySection.setVisibility(View.GONE);
		
	}
	
	private void loadTopRankRows() {
		if (!shouldShowTop10Rows()) {
			hideTop10Rows();
			return;
		}
		
		loadTopNigeriaMovies();
		loadTopTvShowsToday();
	}
	
	private void loadTopNigeriaMovies() {
		prepareCountryTitles();
		if (isGlobalRegion()) {
			binding.topNigeriaMoviesSection.setVisibility(View.GONE);
			return;
		}
		android.widget.TextView topTitle =
			binding.getRoot().findViewById(R.id.topNigeriaMoviesTitle);
		if (topTitle != null && !isKidsMode()) {
			topTitle.setText("Top 10 Movies in " + StreamixRegion.nameFor(activeCountryCode));
		}
		tmdbApi.getPagedCountry("movie", activeCountryCode, 1, new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				if (movies == null || movies.isEmpty()) {
					binding.topNigeriaMoviesSection.setVisibility(View.GONE);
					return;
				}
				
				topNigeriaMovies.clear();
				
				for (Movie movie : movies) {
					if (topNigeriaMovies.size() >= 10) {
						break;
					}


					String key = mediaKey(movie);


					if (
					!key.isEmpty()
					&& providerSpotlightMediaKeys.contains(key)
					) {
						continue;
					}


					topNigeriaMovies.add(movie);
				}
				
				topNigeriaMoviesAdapter.notifyDataSetChanged();
				binding.topNigeriaMoviesSection.setVisibility(View.VISIBLE);
			}
			
			@Override
			public void onError(String error) {
				binding.topNigeriaMoviesSection.setVisibility(View.GONE);
			}
		});
	}
	
	private void loadTopTvShowsToday() {
		tmdbApi.getTrendingTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> shows) {
				if (shows == null || shows.isEmpty()) {
					binding.topTvShowsTodaySection.setVisibility(View.GONE);
					return;
				}
				
				topTvShowsToday.clear();
				
				for (Movie movie : shows) {
					if (topTvShowsToday.size() >= 10) {
						break;
					}


					String key = mediaKey(movie);


					if (
					!key.isEmpty()
					&& providerSpotlightMediaKeys.contains(key)
					) {
						continue;
					}


					topTvShowsToday.add(movie);
				}
				
				topTvShowsTodayAdapter.notifyDataSetChanged();
				binding.topTvShowsTodaySection.setVisibility(View.VISIBLE);
			}
			
			@Override
			public void onError(String error) {
				binding.topTvShowsTodaySection.setVisibility(View.GONE);
			}
		});
		
	}
	
	
	public void _helper() {
	}
	private void optimizeRecyclerView(RecyclerView recyclerView) {
		if (recyclerView == null) return;
		
		recyclerView.setHasFixedSize(true);
		recyclerView.setItemViewCacheSize(12);
		recyclerView.setNestedScrollingEnabled(false);
		recyclerView.setOverScrollMode(View.OVER_SCROLL_NEVER);
		recyclerView.setItemAnimator(null);
		
		recyclerView.setFocusable(false);
		recyclerView.setFocusableInTouchMode(false);
		recyclerView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
	}
	private void hideTop10Rows() {
		binding.topNigeriaMoviesSection.setVisibility(View.GONE);
		binding.topTvShowsTodaySection.setVisibility(View.GONE);
	}
	private boolean shouldShowTop10Rows() {
		return getResources().getBoolean(R.bool.enable_home_top10_rows);
		
	}
	
	private boolean isTvRemoteFocusEnabled() {
		return getResources().getBoolean(R.bool.enable_tv_remote_focus_shortcuts);
	}
	
	private void focusFirstPosterInGenreRows() {
		if (binding == null || binding.genreRowsRecyclerView == null) return;
		
		binding.genreRowsRecyclerView.postDelayed(new Runnable() {
			@Override
			public void run() {
				RecyclerView outerRecycler = binding.genreRowsRecyclerView;
				
				if (outerRecycler.getChildCount() == 0) {
					return;
				}
				
				View firstRow = outerRecycler.getChildAt(0);
				if (firstRow == null) return;
				
				RecyclerView innerRecycler = firstRow.findViewById(R.id.rowRecyclerView);
				if (innerRecycler == null || innerRecycler.getChildCount() == 0) {
					return;
				}
				
				View firstPoster = innerRecycler.getChildAt(0);
				if (firstPoster != null) {
					firstPoster.requestFocus();
				}
			}
		}, 80);
	}
	
	private void focusFirstHomeContent() {
		
		if (binding == null) {
			return;
		}
		
		
		/*
     * Continue Watching is physically the first content row
     * beneath the Home hero.
     */
		if (
		binding.continueWatchingSection
		.getVisibility()
		== View.VISIBLE
		&& continueWatchingAdapter != null
		&& continueWatchingAdapter
		.getItemCount()
		> 0
		) {
			
			final RecyclerView recyclerView =
			binding.continueWatchingRecyclerView;
			
			
			recyclerView.scrollToPosition(
			0
			);
			
			
			recyclerView.postDelayed(
			new Runnable() {
				@Override
				public void run() {
					
					RecyclerView.ViewHolder holder =
					recyclerView
					.findViewHolderForAdapterPosition(
					0
					);
					
					
					if (
					holder != null
					&& holder.itemView != null
					&& holder.itemView
					.isFocusable()
					) {
						
						holder.itemView
						.requestFocus();
						
						return;
					}
					
					
					/*
                         * If CW has not completed layout yet,
                         * use the normal movie rows.
                         */
					focusFirstPosterInGenreRows();
				}
			},
			60L
			);
			
			
			return;
		}
		
		
		focusFirstPosterInGenreRows();
	}
	
	private void setupFixedHeroScrollAnimation() {
		if (!getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
			return;
		}
		if (binding == null || binding.vscroll2 == null || binding.linear13 == null) {
			return;
		}
		removeFixedHeroScrollListener();
		fixedHeroViewTreeObserver = binding.vscroll2.getViewTreeObserver();
		fixedHeroScrollChangedListener = new ViewTreeObserver.OnScrollChangedListener() {
			@Override
			public void onScrollChanged() {
				if (binding == null || binding.vscroll2 == null || binding.linear13 == null || !isAdded()) {
					return;
				}
				int scrollY = binding.vscroll2.getScrollY();
				int hidePoint = dpToPx(55);
				int showPoint = dpToPx(8);
				if (scrollY > hidePoint) {
					hideHeroContent();
				} else if (scrollY <= showPoint) {
					showHeroContent();
				}
				lastHeroScrollY = scrollY;
			}
		};
		if (fixedHeroViewTreeObserver != null && fixedHeroViewTreeObserver.isAlive()) {
			fixedHeroViewTreeObserver.addOnScrollChangedListener(fixedHeroScrollChangedListener);
		}
	}

	private void removeFixedHeroScrollListener() {
		if (fixedHeroViewTreeObserver != null && fixedHeroScrollChangedListener != null && fixedHeroViewTreeObserver.isAlive()) {
			try {
				fixedHeroViewTreeObserver.removeOnScrollChangedListener(fixedHeroScrollChangedListener);
			} catch (Throwable ignored) {
			}
		}
		fixedHeroViewTreeObserver = null;
		fixedHeroScrollChangedListener = null;
	}

	private void hideHeroContent() {
		if (!getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
			return;
		}
		
		if (heroContentHidden || binding == null || binding.linear13 == null) {
			return;
		}
		
		heroContentHidden = true;
		
		if (
		binding.btnPlay.hasFocus()
		|| binding.btnAddWatchList.hasFocus()
		|| binding.btnMoreInfo.hasFocus()
		) {
			
			focusFirstHomeContent();
		}
		
		binding.linear13.animate()
		.translationX(-binding.linear13.getWidth() - dpToPx(80))
		.alpha(0f)
		.setDuration(260)
		.setInterpolator(new DecelerateInterpolator())
		.start();
	}
	
	private void showHeroContent() {
		if (!getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
			return;
		}
		
		if (binding == null || binding.linear13 == null || binding.vscroll2 == null) {
			return;
		}
		
		if (binding.vscroll2.getScrollY() > dpToPx(8)) {
			return;
		}
		
		if (!heroContentHidden) {
			return;
		}
		
		heroContentHidden = false;
		
		binding.linear13.animate()
		.translationX(0f)
		.alpha(1f)
		.setDuration(260)
		.setInterpolator(new DecelerateInterpolator())
		.start();
	}
	
	private void updateTvHeroFromFocusedPoster(Movie movie) {
		if (!getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
			return;
		}
		
		if (movie == null || binding == null) {
			return;
		}
		
		currentHeroMovie = movie;
		updateHeroWatchlistIcon(false);
		checkHeroWatchlistState();
		
		loadHeroTitleArtwork(
		movie,
		true
		);

		loadHeroMetadata(movie);
		
		String description = movie.getOverview();
		
		if (description == null || description.trim().isEmpty()) {
			description = "No description available.";
		}
		
		binding.heroDescription.setText(description);


		prepareHeroTrailer(
		movie,
		true
		);
		
		String imageUrl = movie.getBackdropUrl();
		
		if (imageUrl == null || imageUrl.trim().isEmpty()) {
			imageUrl = movie.getPosterUrl();
		}
		
		if (imageUrl == null || imageUrl.trim().isEmpty()) {
			return;
		}
		
		loadTvFocusedHeroImage(
		imageUrl
		);
	}
	
	private void loadTvFocusedHeroImage(
	String imageUrl
	) {
		
		if (
		binding == null ||
		!isAdded()
		) {
			return;
		}
		
		
		Glide.with(this)
		.clear(
		binding.heroImage
		);
		
		
		binding.heroImage
		.animate()
		.cancel();
		
		
		binding.homeHeroImageSkeleton
		.animate()
		.cancel();
		
		
		// ========================================================
		// SHOW SHIMMER
		// ========================================================
		
		binding.heroImage
		.setImageDrawable(
		null
		);
		
		
		binding.heroImage
		.setAlpha(
		0f
		);
		
		
		binding.heroImage
		.setVisibility(
		View.INVISIBLE
		);
		
		
		binding.homeHeroImageSkeleton
		.setAlpha(
		1f
		);
		
		
		binding.homeHeroImageSkeleton
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.homeHeroImageSkeleton
		.startShimmer();
		
		
		// ========================================================
		// NO IMAGE
		// ========================================================
		
		if (
		imageUrl == null ||
		imageUrl.trim().isEmpty()
		) {
			
			finishTvFocusedHeroImage(
			false
			);
			
			return;
		}
		
		
		// ========================================================
		// LOAD REAL BACKDROP
		// ========================================================
		
		Glide.with(this)
		.load(
		imageUrl
		)
		.override(
		1280,
		720
		)
		.centerCrop()
		.dontAnimate()
		.listener(
		new RequestListener<Drawable>() {
			
			@Override
			public boolean onLoadFailed(
			@Nullable GlideException e,
			Object model,
			Target<Drawable> target,
			boolean isFirstResource
			) {
				
				finishTvFocusedHeroImage(
				false
				);
				
				return false;
			}
			
			
			@Override
			public boolean onResourceReady(
			Drawable resource,
			Object model,
			Target<Drawable> target,
			DataSource dataSource,
			boolean isFirstResource
			) {
				
				finishTvFocusedHeroImage(
				true
				);
				
				return false;
			}
		}
		)
		.into(
		binding.heroImage
		);
	}
	
	private void finishTvFocusedHeroImage(
	boolean success
	) {
		
		if (
		binding == null ||
		!isAdded()
		) {
			return;
		}
		
		
		binding.homeHeroImageSkeleton
		.animate()
		.cancel();
		
		
		binding.homeHeroImageSkeleton
		.stopShimmer();
		
		
		if (success) {
			
			binding.heroImage
			.setBackgroundColor(
			Color.TRANSPARENT
			);
			
			
			binding.heroImage
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.heroImage
			.setAlpha(
			0f
			);
			
			
			binding.heroImage
			.animate()
			.alpha(
			1f
			)
			.setDuration(
			180L
			)
			.start();
			
		} else {
			
			binding.heroImage
			.setImageDrawable(
			null
			);
			
			
			binding.heroImage
			.setBackgroundColor(
			Color.BLACK
			);
			
			
			binding.heroImage
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.heroImage
			.setAlpha(
			1f
			);
		}
		
		
		binding.homeHeroImageSkeleton
		.setVisibility(
		View.GONE
		);
		
		
		binding.homeHeroImageSkeleton
		.setAlpha(
		1f
		);
	}
	
	private void updateHeroWatchlistIcon(boolean added) {
		heroWatchlistAdded = added;
		
		if (binding == null || binding.imageview6 == null) {
			return;
		}
		
		if (added) {
			binding.imageview6.setImageResource(R.drawable.ic_bookmark);
			binding.textview33.setText("Saved");
			binding.btnAddWatchList.setContentDescription("Remove from watchlist");
		} else {
			binding.imageview6.setImageResource(R.drawable.ic_bookmark_outline);
			binding.textview33.setText("Watchlist");
			binding.btnAddWatchList.setContentDescription("Add to watchlist");
		}
	}
	
	private void checkHeroWatchlistState() {
		if (accountApi == null || currentHeroMovie == null) {
			updateHeroWatchlistIcon(false);
			return;
		}
		
		if (!StreamixSession.isLoggedIn(requireContext())) {
			updateHeroWatchlistIcon(false);
			return;
		}
		
		if (currentHeroMovie.getTmdbId() == 0) {
			updateHeroWatchlistIcon(false);
			return;
		}
		
		final Movie checkingMovie = currentHeroMovie;
		final int requestId = ++heroWatchlistCheckId;
		
		accountApi.getWatchlist(new StreamixAccountApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> result) {
				if (binding == null) {
					return;
				}
				
				if (requestId != heroWatchlistCheckId) {
					return;
				}
				
				if (!isSameMovie(checkingMovie, currentHeroMovie)) {
					return;
				}
				
				boolean found = false;
				
				if (result != null) {
					for (Movie item : result) {
						if (isSameMovie(item, checkingMovie)) {
							found = true;
							break;
						}
					}
				}
				
				updateHeroWatchlistIcon(found);
			}
			
			@Override
			public void onError(String error) {
				if (requestId != heroWatchlistCheckId) {
					return;
				}
				
				updateHeroWatchlistIcon(false);
			}
		});
	}
	
	private void toggleHeroWatchlist() {
		if (homeWatchlistRequestRunning) {
			Toast.makeText(requireContext(), "Please wait...", Toast.LENGTH_SHORT).show();
			return;
		}
		
		if (currentHeroMovie == null) {
			Toast.makeText(requireContext(), "Movie not ready yet", Toast.LENGTH_SHORT).show();
			return;
		}
		
		if (currentHeroMovie.getTmdbId() == 0) {
			Toast.makeText(requireContext(), "Media ID not found", Toast.LENGTH_SHORT).show();
			return;
		}
		
		if (!StreamixSession.isLoggedIn(requireContext())) {
			Toast.makeText(requireContext(), "Please login first", Toast.LENGTH_SHORT).show();
			
			Intent intent = new Intent(requireContext(), LoginActivity.class);
			startActivity(intent);
			return;
		}
		
		if (accountApi == null) {
			accountApi = new StreamixAccountApiClient(requireContext());
		}
		
		homeWatchlistRequestRunning = true;
		binding.btnAddWatchList.setEnabled(false);
		binding.btnAddWatchList.setAlpha(0.65f);
		
		accountApi.toggleWatchlist(currentHeroMovie, new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				homeWatchlistRequestRunning = false;
				
				if (binding != null) {
					binding.btnAddWatchList.setEnabled(true);
					binding.btnAddWatchList.setAlpha(1f);
				}
				
				boolean isAdded = result.optBoolean(
				"is_added",
				result.optBoolean("added", !heroWatchlistAdded)
				);
				
				updateHeroWatchlistIcon(isAdded);
				
				String message = result.optString("message", "");
				
				if (message == null || message.trim().isEmpty()) {
					message = isAdded ? "Added to watchlist" : "Removed from watchlist";
				}
				
				Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
			}
			
			@Override
			public void onError(String error) {
				homeWatchlistRequestRunning = false;
				
				if (binding != null) {
					binding.btnAddWatchList.setEnabled(true);
					binding.btnAddWatchList.setAlpha(1f);
				}
				
				Toast.makeText(requireContext(), error, Toast.LENGTH_SHORT).show();
			}
		});
	}
	
	private void playHeroMovie() {

		if (currentHeroMovie == null) {
			Toast.makeText(
			requireContext(),
			"Movie not ready yet",
			Toast.LENGTH_SHORT
			).show();
			return;
		}


		if (currentHeroMovie.getTmdbId() == 0) {
			Toast.makeText(
			requireContext(),
			"Media ID not found",
			Toast.LENGTH_SHORT
			).show();
			return;
		}


		if (
		"person".equalsIgnoreCase(
		currentHeroMovie.getMediaType()
		)
		) {
			Toast.makeText(
			requireContext(),
			"This item cannot be played",
			Toast.LENGTH_SHORT
			).show();
			return;
		}


		String mediaType =
		safeMediaType(
		currentHeroMovie.getMediaType()
		);


		ContinueWatchingItem resumeItem =
		findContinueWatchingForHero(
		currentHeroMovie.getTmdbId(),
		mediaType
		);


		StreamixMediaRouter.Request request =
		new StreamixMediaRouter.Request();

		request.tmdbId =
		currentHeroMovie.getTmdbId();

		request.mediaType =
		mediaType;

		request.title =
		currentHeroMovie.getTitle();

		request.showTitle =
		"tv".equalsIgnoreCase(mediaType)
		? currentHeroMovie.getTitle()
		: "";

		request.posterUrl =
		currentHeroMovie.getPosterUrl();

		request.backdropUrl =
		currentHeroMovie.getBackdropUrl();

		request.releaseDate =
		currentHeroMovie.getReleaseDate();

		request.releaseYear =
		getHomeMovieYear(
		currentHeroMovie.getReleaseDate()
		);


		// ========================================================
		// EXISTING CONTINUE WATCHING POSITION
		// ========================================================

		if (resumeItem != null) {

			request.resumeSeconds =
			Math.max(
			0,
			resumeItem.savedSeconds
			);


			/*
			 * TV hero:
			 *
			 * If Continue Watching already knows the exact episode, preserve it.
			 * Otherwise StreamixMediaRouter resolves the first playable episode
			 * through the same media/details + media/season control plane.
			 */
			if (resumeItem.isEpisode()) {

				request.showTitle =
				resumeItem.showTitle != null
				&& !resumeItem.showTitle.trim().isEmpty()
				? resumeItem.showTitle.trim()
				: currentHeroMovie.getTitle();

				request.seasonNumber =
				resumeItem.seasonNumber;

				request.episodeNumber =
				resumeItem.episodeNumber;

				request.episodeTmdbId =
				resumeItem.episodeTmdbId;

				request.episodeTitle =
				resumeItem.episodeTitle != null
				? resumeItem.episodeTitle
				: "";

				request.stillUrl =
				resumeItem.stillUrl != null
				? resumeItem.stillUrl
				: "";
			}
		}


		/*
		 * IMPORTANT:
		 *
		 * Home no longer opens PlayerActivity directly.
		 *
		 * The router now:
		 * 1. resolves cached IMDb/exact episode identity,
		 * 2. asks installed add-ons for sources,
		 * 3. ranks/prepares through Local/Private TorrServer or Real-Debrid,
		 * 4. hands the READY source to Internal or External player.
		 */
		StreamixMediaRouter.play(
		requireActivity(),
		request
		);
	}

	private ContinueWatchingItem findContinueWatchingForHero(
	int tmdbId,
	String mediaType
	) {
		
		if (
		continueWatchingItems == null
		|| continueWatchingItems.isEmpty()
		|| tmdbId <= 0
		) {
			return null;
		}
		
		
		String normalizedType =
		safeMediaType(
		mediaType
		);
		
		
		/*
	 * Continue Watching is newest-first,
	 * so the first matching TV episode is
	 * also the episode the user watched most recently.
	 */
		for (
		ContinueWatchingItem item
		: continueWatchingItems
		) {
			
			if (item == null) {
				continue;
			}
			
			
			if (
			item.mediaId == tmdbId
			&& normalizedType.equalsIgnoreCase(
			safeMediaType(
			item.mediaType
			)
			)
			) {
				return item;
			}
		}
		
		
		return null;
	}
	
	
	private String getHomeMovieYear(
	String releaseDate
	) {
		
		if (releaseDate == null) {
			return "";
		}
		
		
		String value =
		releaseDate.trim();
		
		
		if (
		value.length() >= 4
		) {
			
			String year =
			value.substring(
			0,
			4
			);
			
			
			if (
			year.matches(
			"\\d{4}"
			)
			) {
				return year;
			}
		}
		
		
		return "";
	}
	
	private void openHeroDetails() {
		if (currentHeroMovie == null) {
			Toast.makeText(requireContext(), "Movie not ready yet", Toast.LENGTH_SHORT).show();
			return;
		}
		
		if (currentHeroMovie.getTmdbId() == 0) {
			Toast.makeText(requireContext(), "Media ID not found", Toast.LENGTH_SHORT).show();
			return;
		}
		
		if ("person".equalsIgnoreCase(currentHeroMovie.getMediaType())) {
			Toast.makeText(requireContext(), currentHeroMovie.getTitle(), Toast.LENGTH_SHORT).show();
			return;
		}
		
		String transitionName = "hero_transition_" 
		+ currentHeroMovie.getTmdbId() 
		+ "_" 
		+ safeMediaType(currentHeroMovie.getMediaType());
		
		Intent detailsIntent = new Intent(requireContext(), DetailsActivity.class);
		detailsIntent.putExtra("media_id", currentHeroMovie.getTmdbId());
		detailsIntent.putExtra("media_type", safeMediaType(currentHeroMovie.getMediaType()));
		detailsIntent.putExtra("title", currentHeroMovie.getTitle());
		detailsIntent.putExtra("overview", currentHeroMovie.getOverview());
		detailsIntent.putExtra("poster_url", currentHeroMovie.getPosterUrl());
		detailsIntent.putExtra("backdrop_url", currentHeroMovie.getBackdropUrl());
		detailsIntent.putExtra("transition_name", transitionName);
		
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			View heroArt = heroPager != null && heroPager.isShowing()
					? heroPager.currentArt() : binding.heroImage;
			heroArt.setTransitionName(transitionName);
			
			Bundle options = ActivityOptionsCompat
			.makeSceneTransitionAnimation(
			requireActivity(),
			heroArt,
			transitionName
			)
			.toBundle();
			
			startActivity(detailsIntent, options);
		} else {
			startActivity(detailsIntent);
		}
	}
	
	private boolean isSameMovie(Movie first, Movie second) {
		if (first == null || second == null) {
			return false;
		}
		
		if (first.getTmdbId() == 0 || second.getTmdbId() == 0) {
			return false;
		}
		
		String firstType = safeMediaType(first.getMediaType());
		String secondType = safeMediaType(second.getMediaType());
		
		return first.getTmdbId() == second.getTmdbId()
		&& firstType.equalsIgnoreCase(secondType);
	}
	
	private String safeMediaType(String value) {
		if (value == null || value.trim().isEmpty() || value.equals("null")) {
			return "movie";
		}
		
		return value.trim();
		
	}
	
	
	public void _setupProviderRai() {
	}
	private void setupProviderRail() {
		
		homeProviders.clear();
		
		
		providerRailAdapter =
		new ProviderRailAdapter(
		homeProviders,
		new ProviderRailAdapter.OnProviderClickListener() {
			
			@Override
			public void onProviderClick(
			ProviderInfo provider
			) {
				
				openProviderPage(
				provider
				);
			}
			
			
			@Override
			public void onProviderFocused(
			int position,
			View providerView
			) {
				
				lastFocusedProviderPosition =
				position;
			}
			
			
			@Override
			public boolean onProviderNavigateDown(
			int position,
			View providerView
			) {
				
				lastFocusedProviderPosition =
				position;
				
				
				return moveProviderFocusToHeroAction(
				providerView
				);
			}
		}
		);
		
		
		LinearLayoutManager layoutManager =
		new LinearLayoutManager(
		requireContext(),
		LinearLayoutManager.HORIZONTAL,
		false
		);
		
		
		binding.providerRailRecyclerView
		.setLayoutManager(
		layoutManager
		);
		
		
		binding.providerRailRecyclerView
		.setAdapter(
		providerRailAdapter
		);
		
		
		binding.providerRailRecyclerView
		.setClipToPadding(
		false
		);
		
		
		binding.providerRailRecyclerView
		.setClipChildren(
		false
		);
		
		
		binding.providerRailRecyclerView
		.setNestedScrollingEnabled(
		false
		);
		
		
		binding.providerRailRecyclerView
		.setOverScrollMode(
		View.OVER_SCROLL_NEVER
		);
		
		
		binding.providerRailRecyclerView
		.setItemAnimator(
		null
		);
		
		
		/*
     * RecyclerView itself must never steal TV focus.
     * Its provider children own focus.
     */
		binding.providerRailRecyclerView
		.setFocusable(
		false
		);
		
		
		binding.providerRailRecyclerView
		.setDescendantFocusability(
		ViewGroup.FOCUS_AFTER_DESCENDANTS
		);
		
		
		/*
     * UP from any hero action should return to
     * whichever provider chip the user came from.
     */
		setupHeroActionProviderNavigation();
		
		
		/*
     * Hide until provider data arrives.
     */
		binding.providerRailRecyclerView
		.setVisibility(
		View.INVISIBLE
		);
	}
	
	private boolean moveProviderFocusToHeroAction(
	View providerView
	) {
		
		if (
		binding == null
		|| providerView == null
		) {
			
			return false;
		}
		
		
		View[] heroActions =
		new View[] {
			binding.btnPlay,
			binding.btnAddWatchList,
			binding.btnMoreInfo
		};
		
		
		int[] providerLocation =
		new int[2];
		
		
		providerView
		.getLocationOnScreen(
		providerLocation
		);
		
		
		float providerCenterX =
		providerLocation[0]
		+ (
		providerView.getWidth()
		/ 2f
		);
		
		
		View closestView =
		null;
		
		
		float closestDistance =
		Float.MAX_VALUE;
		
		
		for (
		View action
		: heroActions
		) {
			
			if (
			action == null
			|| action.getVisibility()
			!= View.VISIBLE
			|| !action.isEnabled()
			|| !action.isFocusable()
			) {
				
				continue;
			}
			
			
			int[] actionLocation =
			new int[2];
			
			
			action.getLocationOnScreen(
			actionLocation
			);
			
			
			float actionCenterX =
			actionLocation[0]
			+ (
			action.getWidth()
			/ 2f
			);
			
			
			float distance =
			Math.abs(
			providerCenterX
			- actionCenterX
			);
			
			
			if (
			distance
			< closestDistance
			) {
				
				closestDistance =
				distance;
				
				closestView =
				action;
			}
		}
		
		
		if (closestView == null) {
			
			return false;
		}
		
		
		closestView
		.requestFocus();
		
		
		return true;
	}
	
	private void setupHeroActionProviderNavigation() {
		
		if (binding == null) {
			return;
		}
		
		
		View.OnKeyListener heroActionKeyListener =
		new View.OnKeyListener() {
			
			@Override
			public boolean onKey(
			View view,
			int keyCode,
			KeyEvent event
			) {
				
				if (
				event == null
				|| event.getAction()
				!= KeyEvent.ACTION_DOWN
				) {
					return false;
				}
				
				
				// ================================================
				// UP → RETURN TO LAST PROVIDER
				// ================================================
				
				if (
				keyCode
				== KeyEvent.KEYCODE_DPAD_UP
				) {
					
					return restoreProviderFocus();
				}
				
				
				// ================================================
				// DOWN → ENTER FIRST MOVIE POSTER ROW
				// ================================================
				
				if (
				keyCode
				== KeyEvent.KEYCODE_DPAD_DOWN
				) {
					
					focusFirstHomeContent();
					
					/*
                     * Consume this key so Android doesn't perform
                     * its own focus search and jump to the sidebar.
                     */
					return true;
				}
				
				
				return false;
			}
		};
		
		
		binding.btnPlay
		.setOnKeyListener(
		heroActionKeyListener
		);
		
		
		binding.btnAddWatchList
		.setOnKeyListener(
		heroActionKeyListener
		);
		
		
		binding.btnMoreInfo
		.setOnKeyListener(
		heroActionKeyListener
		);
	}
	
	private boolean restoreProviderFocus() {
		
		if (
		binding == null
		|| lastFocusedProviderPosition
		== RecyclerView.NO_POSITION
		) {
			
			return false;
		}
		
		
		RecyclerView.LayoutManager manager =
		binding.providerRailRecyclerView
		.getLayoutManager();
		
		
		if (manager == null) {
			
			return false;
		}
		
		
		View providerView =
		manager.findViewByPosition(
		lastFocusedProviderPosition
		);
		
		
		if (
		providerView != null
		&& providerView.isFocusable()
		) {
			
			providerView
			.requestFocus();
			
			
			return true;
		}
		
		
		/*
     * The provider may have been horizontally recycled.
     * Scroll it back into the rail first.
     */
		binding.providerRailRecyclerView
		.scrollToPosition(
		lastFocusedProviderPosition
		);
		
		
		binding.providerRailRecyclerView
		.post(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				binding == null
				) {
					
					return;
				}
				
				
				RecyclerView.LayoutManager
				postedManager =
				binding.providerRailRecyclerView
				.getLayoutManager();
				
				
				if (
				postedManager == null
				) {
					
					return;
				}
				
				
				View restoredView =
				postedManager
				.findViewByPosition(
				lastFocusedProviderPosition
				);
				
				
				if (
				restoredView != null
				&& restoredView.isFocusable()
				) {
					
					restoredView
					.requestFocus();
				}
			}
		}
		);
		
		
		/*
     * Consume UP immediately so Android doesn't
     * perform its own focus search into the sidebar.
     */
		return true;
		
	}
	
	
	public void _loadHomeProvider() {
	}
	private void loadHomeProviders() {
		
		if (tmdbApi == null) {
			return;
		}
		
		
		tmdbApi.getProviders(
		new TmdbApiClient.Callback<ProviderListResult>() {
			
			@Override
			public void onSuccess(
			ProviderListResult result
			) {
				
				if (
				!isAdded() ||
				binding == null
				) {
					return;
				}
				
				
				homeProviders.clear();
				
				
				if (
				result != null &&
				result.providers != null
				) {
					
					homeProviders.addAll(
					result.providers
					);
				}
				
				
				// Phones show the services as their own row in the list, not over the hero.
				if (!getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
					showServicesSection();
					return;
				}
				
				
				if (providerRailAdapter != null) {
					
					providerRailAdapter
					.notifyDataSetChanged();
				}
				
				
				if (
				homeProviders.isEmpty()
				) {
					
					binding.providerRailRecyclerView
					.setVisibility(
					View.GONE
					);
					
					return;
				}
				
				
				binding.providerRailRecyclerView
				.setAlpha(
				0f
				);
				
				
				binding.providerRailRecyclerView
				.setVisibility(
				View.VISIBLE
				);
				
				
				binding.providerRailRecyclerView
				.animate()
				.alpha(
				1f
				)
				.setDuration(
				220L
				)
				.start();
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				if (
				!isAdded() ||
				binding == null
				) {
					return;
				}
				
				
				binding.providerRailRecyclerView
				.setVisibility(
				View.GONE
				);
				
				
				/*
                 * Keep this Toast for now while testing.
                 * Later we can remove it so Home fails silently.
                 */
				Toast.makeText(
				requireContext(),
				"Providers: " + error,
				Toast.LENGTH_SHORT
				).show();
			}
		}
		);
		
	}
	
	
	private void showServicesSection() {
		binding.providerRailRecyclerView.setVisibility(View.GONE);
		View anchor = binding.continueWatchingSection;
		if (anchor == null || !(anchor.getParent() instanceof android.widget.LinearLayout)) return;
		android.widget.LinearLayout column = (android.widget.LinearLayout) anchor.getParent();
		if (servicesSection != null) column.removeView(servicesSection);
		servicesSection = null;
		if (homeProviders.isEmpty()) return;
		servicesSection = ServiceCard.section(requireContext(), Glide.with(this), homeProviders);
		column.addView(servicesSection, column.indexOfChild(anchor) + 1,
				new android.widget.LinearLayout.LayoutParams(-1, -2));
	}
	
	public void _openProviderPag() {
	}
	private void openProviderPage(
	ProviderInfo provider
	) {
		
		if (provider == null) {
			return;
		}
		
		
		if (provider.id <= 0) {
			
			Toast.makeText(
			requireContext(),
			"Invalid provider",
			Toast.LENGTH_SHORT
			).show();
			
			return;
		}
		
		
		Intent intent =
		new Intent(
		requireContext(),
		ProviderActivity.class
		);
		
		
		intent.putExtra(
		"provider_id",
		provider.id
		);
		
		
		intent.putExtra(
		"provider_name",
		safeProviderValue(
		provider.name
		)
		);
		
		
		intent.putExtra(
		"provider_logo_url",
		safeProviderValue(
		provider.logoUrl
		)
		);
		
		
		intent.putExtra(
		"theme_primary",
		safeProviderValue(
		provider.themePrimary
		)
		);
		
		
		intent.putExtra(
		"theme_secondary",
		safeProviderValue(
		provider.themeSecondary
		)
		);
		
		
		startActivity(
		intent
		);
		
	}
	
	
	public void _safeProviderValu() {
	}
	private String safeProviderValue(
	String value
	) {
		
		if (value == null) {
			return "";
		}
		
		
		return value.trim();
		
	}
	
	
	public void _loadHeroTitleArtwor() {
	}
	private void loadHeroTitleArtwork(
	final Movie movie,
	boolean debounce
	) {
		
		if (
		binding == null ||
		movie == null
		) {
			return;
		}
		
		
		showHeroTitleFallback(
		movie.getTitle()
		);
		
		
		if (
		movie.getTmdbId() <= 0 ||
		"person".equalsIgnoreCase(
		movie.getMediaType()
		)
		) {
			return;
		}
		
		
		if (pendingHeroLogoRunnable != null) {
			
			heroLogoHandler.removeCallbacks(
			pendingHeroLogoRunnable
			);
			
			pendingHeroLogoRunnable = null;
		}
		
		
		final int requestId =
		++heroLogoRequestId;
		
		
		final Movie requestedMovie =
		movie;
		
		
		final String mediaType =
		safeMediaType(
		movie.getMediaType()
		);
		
		
		final String cacheKey =
		mediaType
		+ "_"
		+ movie.getTmdbId();
		
		
		if (
		heroLogoMemoryCache.containsKey(
		cacheKey
		)
		) {
			
			String logoUrl =
			heroLogoMemoryCache.get(
			cacheKey
			);
			
			
			if (
			logoUrl != null &&
			!logoUrl.trim().isEmpty()
			) {
				
				displayHeroTitleLogo(
				logoUrl,
				requestedMovie,
				requestId
				);
			}
			
			return;
		}
		
		
		if (
		heroLogoMissingCache.contains(
		cacheKey
		)
		) {
			return;
		}
		
		
		pendingHeroLogoRunnable =
		new Runnable() {
			
			@Override
			public void run() {
				
				pendingHeroLogoRunnable =
				null;
				
				
				if (
				tmdbApi == null ||
				binding == null ||
				!isAdded()
				) {
					return;
				}
				
				
				tmdbApi.getMediaTitleLogo(
				requestedMovie.getTmdbId(),
				mediaType,
				new TmdbApiClient.Callback<String>() {
					
					@Override
					public void onSuccess(
					String logoUrl
					) {
						
						if (
						logoUrl == null ||
						logoUrl.trim().isEmpty()
						) {
							
							heroLogoMissingCache.add(
							cacheKey
							);
							
							return;
						}
						
						
						logoUrl =
						logoUrl.trim();
						
						
						heroLogoMemoryCache.put(
						cacheKey,
						logoUrl
						);
						
						
						if (
						requestId !=
						heroLogoRequestId
						) {
							return;
						}
						
						
						if (
						!isSameMovie(
						requestedMovie,
						currentHeroMovie
						)
						) {
							return;
						}
						
						
						displayHeroTitleLogo(
						logoUrl,
						requestedMovie,
						requestId
						);
					}
					
					
					@Override
					public void onError(
					String error
					) {
						// Keep text fallback silently.
					}
				}
				);
			}
		};
		
		
		if (debounce) {
			
			heroLogoHandler.postDelayed(
			pendingHeroLogoRunnable,
			180L
			);
			
		} else {
			
			heroLogoHandler.post(
			pendingHeroLogoRunnable
			);
		}
	}
	
	private void showHeroTitleFallback(
	String title
	) {
		
		if (binding == null) {
			return;
		}
		
		
		Glide.with(this)
		.clear(
		binding.heroLogo
		);
		
		
		binding.heroLogo
		.animate()
		.cancel();
		
		
		binding.heroLogo
		.setImageDrawable(
		null
		);
		
		
		binding.heroLogo
		.setVisibility(
		View.GONE
		);
		
		
		binding.heroLogo
		.setAlpha(
		1f
		);
		
		
		binding.heroTitle
		.setText(
		title == null ? "" : title
		);
		
		
		binding.heroTitle
		.setVisibility(
		View.VISIBLE
		);
	}
	
	private void displayHeroTitleLogo(
	final String logoUrl,
	final Movie requestedMovie,
	final int requestId
	) {
		
		if (
		binding == null
		|| !isAdded()
		|| logoUrl == null
		|| logoUrl.trim().isEmpty()
		) {
			return;
		}
		
		
		if (
		requestId != heroLogoRequestId
		|| !isSameMovie(
		requestedMovie,
		currentHeroMovie
		)
		) {
			return;
		}
		
		
		/*
	 * Keep the text title alive until the logo has actually loaded.
	 * A failed/old request therefore never leaves the Hero title blank.
	 */
		Glide.with(this)
		.clear(
		binding.heroLogo
		);
		
		
		binding.heroLogo
		.animate()
		.cancel();
		
		
		binding.heroLogo
		.setVisibility(
		View.INVISIBLE
		);
		
		
		binding.heroLogo
		.setAlpha(
		0f
		);
		
		
		Glide.with(this)
		.load(
		logoUrl
		)
		.fitCenter()
		.dontAnimate()
		.listener(
		new RequestListener<Drawable>() {
			
			@Override
			public boolean onLoadFailed(
			@Nullable GlideException e,
			Object model,
			Target<Drawable> target,
			boolean isFirstResource
			) {
				
				if (
				binding == null
				|| !isAdded()
				) {
					return true;
				}
				
				
				final String fallbackTitle =
				requestedMovie != null
				? requestedMovie.getTitle()
				: "";
				
				
				/*
			 * Do not clear a Glide target from inside Glide's own callback.
			 * Post the fallback work to the ImageView instead.
			 */
				binding.heroLogo.post(
				new Runnable() {
					
					@Override
					public void run() {
						
						if (
						binding == null
						|| !isAdded()
						) {
							return;
						}
						
						
						if (
						requestId
						!= heroLogoRequestId
						) {
							return;
						}
						
						
						if (
						!isSameMovie(
						requestedMovie,
						currentHeroMovie
						)
						) {
							return;
						}
						
						
						showHeroTitleFallback(
						fallbackTitle
						);
					}
				}
				);
				
				
				return true;
			}
			
			
			@Override
			public boolean onResourceReady(
			Drawable resource,
			Object model,
			Target<Drawable> target,
			DataSource dataSource,
			boolean isFirstResource
			) {
				
				if (
				binding == null
				|| !isAdded()
				) {
					return false;
				}
				
				
				if (
				requestId
				!= heroLogoRequestId
				|| !isSameMovie(
				requestedMovie,
				currentHeroMovie
				)
				) {
					return false;
				}
				
				
				/*
			 * --------------------------------------------------------
			 * ADAPTIVE HERO LOGO
			 * --------------------------------------------------------
			 *
			 * TMDB title artwork is transparent PNG artwork supplied by
			 * studios/users. Some titles are intentionally painted almost
			 * pure black. That can look fine on a bright TV backdrop but
			 * disappear on the darker/mobile Hero composition.
			 *
			 * We inspect the ACTUAL pixels that Glide downloaded instead
			 * of guessing from the movie/title. Mobile gets the stronger
			 * correction. TV keeps the original artwork unless the logo is
			 * extremely dark, because its larger/different Hero placement
			 * often already gives the artwork enough contrast.
			 */
				Drawable adaptiveResource =
				prepareAdaptiveHeroLogo(
				resource
				);
				
				
				boolean replacedResource =
				adaptiveResource != null
				&& adaptiveResource != resource;
				
				
				if (replacedResource) {
					binding.heroLogo.setImageDrawable(
					adaptiveResource
					);
				}
				
				
				binding.heroTitle
				.setVisibility(
				View.GONE
				);
				
				
				binding.heroLogo
				.setVisibility(
				View.VISIBLE
				);
				
				
				binding.heroLogo
				.animate()
				.cancel();
				
				
				binding.heroLogo
				.setAlpha(
				0f
				);
				
				
				binding.heroLogo
				.animate()
				.alpha(
				1f
				)
				.setDuration(
				180L
				)
				.start();
				
				
				/*
			 * Returning true tells Glide that we manually installed the
			 * adapted drawable. Otherwise Glide should install the normal
			 * original resource itself.
			 */
				return replacedResource;
			}
		}
		)
		.into(
		binding.heroLogo
		);
		
	}
	
	
	/*
	 * ============================================================
	 * ADAPTIVE HERO LOGO HELPERS
	 * ============================================================
	 */
	private Drawable prepareAdaptiveHeroLogo(
	Drawable original
	) {
		
		if (
		original == null
		|| binding == null
		|| !isAdded()
		) {
			return original;
		}
		
		
		Bitmap source =
		drawableToSafeBitmap(
		original
		);
		
		
		if (
		source == null
		|| source.getWidth() <= 0
		|| source.getHeight() <= 0
		) {
			return original;
		}
		
		
		HeroLogoTone tone =
		analyzeHeroLogoTone(
		source
		);
		
		
		if (
		tone == null
		|| tone.visiblePixelCount < 24
		) {
			return original;
		}
		
		
		boolean tvMode =
		isTvHeroLogoMode();
		
		
		if (tvMode) {
			/*
		 * TV intentionally uses a conservative rescue rule.
		 * The same black artwork can be perfectly readable on the
		 * brighter/larger TV Hero, so do not repaint every dark logo.
		 */
			boolean extremelyDark =
			tone.averageLuminance < 34f
			&& tone.darkPixelRatio > 0.90f;
			
			
			if (!extremelyDark) {
				return original;
			}
			
			
			Bitmap outlined =
			createOutlinedHeroLogo(
			source,
			false
			);
			
			
			return outlined == null
			? original
			: new BitmapDrawable(
			getResources(),
			outlined
			);
		}
		
		
		/*
	 * MOBILE:
	 * A predominantly neutral/black logo is changed to a clean
	 * white silhouette. Dark coloured artwork keeps its own colours
	 * and receives only a thin light outline.
	 */
		boolean veryDarkNeutralLogo =
		tone.averageLuminance < 58f
		&& tone.darkPixelRatio > 0.78f
		&& tone.averageChroma < 34f;
		
		
		if (veryDarkNeutralLogo) {
			Bitmap whiteLogo =
			createWhiteHeroLogo(
			source
			);
			
			
			return whiteLogo == null
			? original
			: new BitmapDrawable(
			getResources(),
			whiteLogo
			);
		}
		
		
		boolean needsContrastHelp =
		(tone.averageLuminance < 105f
		&& tone.darkPixelRatio > 0.55f)
		|| tone.darkPixelRatio > 0.72f;
		
		
		if (!needsContrastHelp) {
			return original;
		}
		
		
		Bitmap outlined =
		createOutlinedHeroLogo(
		source,
		true
		);
		
		
		return outlined == null
		? original
		: new BitmapDrawable(
		getResources(),
		outlined
		);
	}
	
	
	private boolean isTvHeroLogoMode() {
		
		if (!isAdded()) {
			return false;
		}
		
		
		int uiModeType =
		getResources()
		.getConfiguration()
		.uiMode
		& Configuration.UI_MODE_TYPE_MASK;
		
		
		if (
		uiModeType
		== Configuration.UI_MODE_TYPE_TELEVISION
		) {
			return true;
		}
		
		
		/*
	 * Streamix already uses this resource switch for the dedicated
	 * TV Home behavior. Keeping it here also covers TV-style resource
	 * variants on devices that do not correctly report uiMode=TV.
	 */
		try {
			return getResources()
			.getBoolean(
			R.bool.enable_fixed_tv_hero_scroll
			);
		} catch (Exception ignored) {
			return false;
		}
	}
	
	
	private Bitmap drawableToSafeBitmap(
	Drawable drawable
	) {
		
		if (drawable == null) {
			return null;
		}
		
		
		if (
		drawable instanceof BitmapDrawable
		) {
			Bitmap bitmap =
			((BitmapDrawable) drawable)
			.getBitmap();
			
			
			if (
			bitmap != null
			&& !bitmap.isRecycled()
			) {
				return bitmap;
			}
		}
		
		
		int width =
		Math.max(
		1,
		drawable.getIntrinsicWidth()
		);
		
		
		int height =
		Math.max(
		1,
		drawable.getIntrinsicHeight()
		);
		
		
		/*
	 * Cap unusually large artwork so analysis cannot create a huge
	 * temporary bitmap on lower-memory Android TV hardware.
	 */
		final int maxSide = 1400;
		
		
		if (
		width > maxSide
		|| height > maxSide
		) {
			float scale =
			Math.min(
			maxSide / (float) width,
			maxSide / (float) height
			);
			
			width =
			Math.max(
			1,
			Math.round(width * scale)
			);
			
			height =
			Math.max(
			1,
			Math.round(height * scale)
			);
		}
		
		
		try {
			Bitmap bitmap =
			Bitmap.createBitmap(
			width,
			height,
			Bitmap.Config.ARGB_8888
			);
			
			Canvas canvas =
			new Canvas(
			bitmap
			);
			
			int oldLeft =
			drawable.getBounds().left;
			int oldTop =
			drawable.getBounds().top;
			int oldRight =
			drawable.getBounds().right;
			int oldBottom =
			drawable.getBounds().bottom;
			
			drawable.setBounds(
			0,
			0,
			width,
			height
			);
			
			drawable.draw(
			canvas
			);
			
			drawable.setBounds(
			oldLeft,
			oldTop,
			oldRight,
			oldBottom
			);
			
			return bitmap;
			
		} catch (Throwable ignored) {
			return null;
		}
	}
	
	
	private HeroLogoTone analyzeHeroLogoTone(
	Bitmap bitmap
	) {
		
		if (
		bitmap == null
		|| bitmap.isRecycled()
		) {
			return null;
		}
		
		
		int width =
		bitmap.getWidth();
		
		int height =
		bitmap.getHeight();
		
		
		if (
		width <= 0
		|| height <= 0
		) {
			return null;
		}
		
		
		/*
	 * Sample at most roughly 20k points. Transparent padding is not
	 * counted, which is essential for TMDB title PNGs.
	 */
		int step =
		Math.max(
		1,
		(int) Math.sqrt(
		(width * (double) height)
		/ 20000d
		)
		);
		
		
		long visible = 0L;
		long dark = 0L;
		double luminanceTotal = 0d;
		double chromaTotal = 0d;
		
		
		for (
		int y = 0;
		y < height;
		y += step
		) {
			for (
			int x = 0;
			x < width;
			x += step
			) {
				int color =
				bitmap.getPixel(
				x,
				y
				);
				
				int alpha =
				Color.alpha(
				color
				);
				
				
				if (alpha < 40) {
					continue;
				}
				
				
				int red =
				Color.red(
				color
				);
				
				int green =
				Color.green(
				color
				);
				
				int blue =
				Color.blue(
				color
				);
				
				
				double luminance =
				(0.2126d * red)
				+ (0.7152d * green)
				+ (0.0722d * blue);
				
				
				int max =
				Math.max(
				red,
				Math.max(
				green,
				blue
				)
				);
				
				int min =
				Math.min(
				red,
				Math.min(
				green,
				blue
				)
				);
				
				
				visible++;
				luminanceTotal += luminance;
				chromaTotal += (max - min);
				
				
				if (luminance < 92d) {
					dark++;
				}
			}
		}
		
		
		if (visible <= 0L) {
			return null;
		}
		
		
		HeroLogoTone tone =
		new HeroLogoTone();
		
		tone.visiblePixelCount =
		visible;
		
		tone.averageLuminance =
		(float) (
		luminanceTotal
		/ visible
		);
		
		tone.darkPixelRatio =
		(float) dark
		/ (float) visible;
		
		tone.averageChroma =
		(float) (
		chromaTotal
		/ visible
		);
		
		
		return tone;
	}
	
	
	private Bitmap createWhiteHeroLogo(
	Bitmap source
	) {
		
		if (
		source == null
		|| source.isRecycled()
		) {
			return null;
		}
		
		
		try {
			Bitmap output =
			Bitmap.createBitmap(
			source.getWidth(),
			source.getHeight(),
			Bitmap.Config.ARGB_8888
			);
			
			Canvas canvas =
			new Canvas(
			output
			);
			
			Paint paint =
			new Paint(
			Paint.ANTI_ALIAS_FLAG
			| Paint.FILTER_BITMAP_FLAG
			);
			
			paint.setColorFilter(
			new PorterDuffColorFilter(
			Color.WHITE,
			PorterDuff.Mode.SRC_IN
			)
			);
			
			canvas.drawBitmap(
			source,
			0f,
			0f,
			paint
			);
			
			return output;
			
		} catch (Throwable ignored) {
			return null;
		}
	}
	
	
	private Bitmap createOutlinedHeroLogo(
	Bitmap source,
	boolean strongerMobileOutline
	) {
		
		if (
		source == null
		|| source.isRecycled()
		) {
			return null;
		}
		
		
		try {
			int minSide =
			Math.max(
			1,
			Math.min(
			source.getWidth(),
			source.getHeight()
			)
			);
			
			int stroke =
			Math.max(
			1,
			Math.round(
			minSide
			* (
			strongerMobileOutline
			? 0.012f
			: 0.008f
			)
			)
			);
			
			/* Keep the halo controlled on unusually large source PNGs. */
			stroke =
			Math.min(
			stroke,
			12
			);
			
			
			Bitmap output =
			Bitmap.createBitmap(
			source.getWidth(),
			source.getHeight(),
			Bitmap.Config.ARGB_8888
			);
			
			Canvas canvas =
			new Canvas(
			output
			);
			
			Paint outlinePaint =
			new Paint(
			Paint.ANTI_ALIAS_FLAG
			| Paint.FILTER_BITMAP_FLAG
			);
			
			outlinePaint.setAlpha(
			strongerMobileOutline
			? 220
			: 165
			);
			
			outlinePaint.setColorFilter(
			new PorterDuffColorFilter(
			Color.WHITE,
			PorterDuff.Mode.SRC_IN
			)
			);
			
			
			int[][] offsets =
			new int[][] {
			{-stroke, 0},
			{stroke, 0},
			{0, -stroke},
			{0, stroke},
			{-stroke, -stroke},
			{stroke, -stroke},
			{-stroke, stroke},
			{stroke, stroke}
			};
			
			
			for (
			int[] offset
			: offsets
			) {
				canvas.drawBitmap(
				source,
				offset[0],
				offset[1],
				outlinePaint
				);
			}
			
			
			Paint originalPaint =
			new Paint(
			Paint.ANTI_ALIAS_FLAG
			| Paint.FILTER_BITMAP_FLAG
			);
			
			canvas.drawBitmap(
			source,
			0f,
			0f,
			originalPaint
			);
			
			return output;
			
		} catch (Throwable ignored) {
			return null;
		}
	}
	
	
	private static class HeroLogoTone {
		long visiblePixelCount;
		float averageLuminance;
		float darkPixelRatio;
		float averageChroma;
	}

	
	public void _addMovieRo() {
	}
	// ============================================================
	// YOUTUBE SHELVES (built-in YouTube add-on)
	// ============================================================
	
	private final Handler youtubeHandler = new Handler(Looper.getMainLooper());
	private int youtubeLoadGeneration = 0;
	private final java.util.HashSet<String> youtubeShownIds = new java.util.HashSet<>();
	private final java.util.ArrayList<Object[]> pendingYouTubeShelves = new java.util.ArrayList<>();
	
	private final Runnable youtubeForceFlushRunnable = new Runnable() {
		@Override
		public void run() {
			// Nothing arrived in time: stop showing the loading placeholder.
			removeYouTubeSkeletons();
			flushPendingYouTubeShelves(true);
		}
	};
	
	private void loadYouTubeHomeShelves() {
		android.content.Context context = getContext();
		
		// YouTube is unfiltered content: never shown on Kids profiles.
		if (context == null || isKidsMode()) return;
		
		final int generation = ++youtubeLoadGeneration;
		pendingYouTubeShelves.clear();
		youtubeShownIds.clear();
		youtubeHandler.removeCallbacks(youtubeForceFlushRunnable);
		youtubeHandler.postDelayed(youtubeForceFlushRunnable, 8000L);
		insertYouTubeSkeletons(context);
		YouTubeHomeLoader.loadShelves(
		context,
		new YouTubeHomeLoader.ShelfCallback() {
			@Override
			public void onShelf(
			YouTubeConfig.Shelf shelf,
			java.util.List<Movie> videos
			) {
				if (
				generation != youtubeLoadGeneration
				|| binding == null
				|| homeAdapter == null
				|| videos == null
				|| videos.isEmpty()
				|| isKidsMode()
				) {
					return;
				}
				
				pendingYouTubeShelves.add(
				new Object[] {
				Integer.valueOf(shelf.homeIndex),
				new GenreRow(shelf.title, new ArrayList<Movie>(videos))
				}
				);
				scheduleYouTubeFlush();
			}
		}
		);
	}
	
	/*
	 * Shelves arrive one by one. Waiting 250 ms groups them into a single
	 * insertion pass instead of one layout pass per shelf.
	 */
	private final Runnable youtubeSoftFlushRunnable = new Runnable() {
		@Override
		public void run() {
			flushPendingYouTubeShelves(false);
		}
	};
	
	private void scheduleYouTubeFlush() {
		youtubeHandler.removeCallbacks(youtubeSoftFlushRunnable);
		youtubeHandler.postDelayed(youtubeSoftFlushRunnable, 250L);
	}
	
	/*
	 * A shelf is inserted at its configured Home position as soon as the
	 * TMDb rows above it exist, so YouTube rows land near the top without
	 * ever jumping above the first TMDb rows. After 8 seconds whatever is
	 * still waiting is inserted anyway (slow TMDb / offline TMDb).
	 */
	private void flushPendingYouTubeShelves(boolean force) {
		if (binding == null || homeAdapter == null || pendingYouTubeShelves.isEmpty()) return;
		
		java.util.Collections.sort(
		pendingYouTubeShelves,
		new java.util.Comparator<Object[]>() {
			@Override
			public int compare(Object[] a, Object[] b) {
				return ((Integer) a[0]).compareTo((Integer) b[0]);
			}
		}
		);
		
		boolean changed = false;
		java.util.Iterator<Object[]> iterator = pendingYouTubeShelves.iterator();
		while (iterator.hasNext()) {
			Object[] pending = iterator.next();
			int wanted = ((Integer) pending[0]).intValue();
			
			if (!force && homeRows.size() < wanted) continue;
			
			GenreRow shelfRow = (GenreRow) pending[1];
			iterator.remove();
			
			// The same video must not appear in two YouTube shelves.
			java.util.List<Movie> shelfMovies = shelfRow.getMovies();
			for (int i = shelfMovies.size() - 1; i >= 0; i--) {
				if (!youtubeShownIds.add(shelfMovies.get(i).getYoutubeVideoId())) {
					shelfMovies.remove(i);
				}
			}
			if (shelfMovies.size() < 3) continue;
			
			removeYouTubeSkeletons();
			int insertAt = Math.min(wanted, homeRows.size());
			homeRows.add(insertAt, shelfRow);
			// Only the new row is drawn; every other row (and its images) stays untouched.
			homeAdapter.notifyItemInserted(insertAt);
			changed = true;
		}
		
		if (!changed) return;
	}
	
		// ============================================================
	// COUNTRY (replaces the old fixed "Nigeria" rows)
	// ============================================================
	private String activeCountryCode = "";
	private String countryMoviesRowTitle = "";
	private String countryShowsRowTitle = "";

	private boolean isGlobalRegion() {
		return StreamixRegion.GLOBAL.equals(activeCountryCode);
	}

	private void prepareCountryTitles() {
		android.content.Context context = getContext();
		activeCountryCode = context == null
			? StreamixRegion.GLOBAL
			: StreamixRegion.getCode(context);

		String name = StreamixRegion.nameFor(activeCountryCode);
		countryMoviesRowTitle = "\uD83D\uDD25 " + name + "\u2019s Top Movies";
		countryShowsRowTitle = "\u26A1 " + name + "\u2019s Top Shows";
	}

	// ============================================================
	// SPORT "LIVE NOW" RAIL
	// ============================================================
	private SportHomeRail sportRail;

	private void installSportRail() {
		if (sportRail != null || binding == null || isKidsMode()) return;
		if (getActivity() == null) return;

		android.view.View anchor = binding.continueWatchingSection;
		android.view.ViewParent parent = anchor == null ? null : anchor.getParent();
		if (!(parent instanceof android.widget.LinearLayout)) return;

		android.widget.LinearLayout column = (android.widget.LinearLayout) parent;
		if (column.getOrientation() != android.widget.LinearLayout.VERTICAL) return;

		sportRail = new SportHomeRail(getActivity());
		column.addView(
			sportRail,
			column.indexOfChild(anchor) + 1,
			new android.widget.LinearLayout.LayoutParams(
				android.view.ViewGroup.LayoutParams.MATCH_PARENT,
				android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
	}

	// ============================================================
	// YOUTUBE LOADING PLACEHOLDER
	// ============================================================
	private final java.util.ArrayList<GenreRow> youtubeSkeletonRows =
		new java.util.ArrayList<>();

	private void insertYouTubeSkeletons(android.content.Context context) {
		removeYouTubeSkeletons();
		if (homeAdapter == null || isKidsMode()) return;

		try {
			java.util.List<YouTubeConfig.Shelf> shelves = YouTubeConfig.shelves(context);
			if (shelves.isEmpty()) return;

			GenreRow placeholder = GenreRow.skeleton(shelves.get(0).title);
			int at = Math.min(1, homeRows.size());
			homeRows.add(at, placeholder);
			youtubeSkeletonRows.add(placeholder);
			homeAdapter.notifyItemInserted(at);
		} catch (Throwable ignored) {
		}
	}

	private void removeYouTubeSkeletons() {
		if (youtubeSkeletonRows.isEmpty()) return;

		for (GenreRow placeholder : new java.util.ArrayList<>(youtubeSkeletonRows)) {
			int index = homeRows.indexOf(placeholder);
			if (index >= 0) {
				homeRows.remove(index);
				if (homeAdapter != null) homeAdapter.notifyItemRemoved(index);
			}
		}
		youtubeSkeletonRows.clear();
	}

	private void addHomeRow(
	String title,
	ArrayList<Movie> movies
	) {
		if (movies == null || movies.isEmpty() || homeAdapter == null || binding == null) {
			return;
		}
		if (isKidsMode()) {
			addKidsDenseHomeRow(title, movies);
			return;
		}
		ArrayList<Movie> finalMovies = new ArrayList<>();
		boolean spotlightRow = isProviderSpotlightTitle(title);
		for (Movie movie : movies) {
			if (movie == null) continue;
			String key = mediaKey(movie);
			if (!spotlightRow && !key.isEmpty() && providerSpotlightMediaKeys.contains(key)) continue;
			finalMovies.add(movie);
		}
		if (finalMovies.isEmpty()) return;
		GenreRow built = new GenreRow(title, finalMovies);
		if (title.equals(countryMoviesRowTitle)) built.withCountry(activeCountryCode, "movie");
		else if (title.equals(countryShowsRowTitle)) built.withCountry(activeCountryCode, "tv");
		homeRows.add(built);
		if (isTvRemoteFocusEnabled()) refreshHomeAdapterPreservingTvFocus();
		// Only the new row is bound. notifyDataSetChanged() here re-laid out every
		// row each time a TMDB list arrived, which is what made the first scroll stutter.
		else homeAdapter.notifyItemInserted(homeRows.size() - 1);
		scheduleYouTubeFlush();
	}

	private void addKidsDenseHomeRow(String title, ArrayList<Movie> movies) {
		if (title == null || title.trim().isEmpty() || movies == null || movies.isEmpty()) return;
		if (!shouldKeepKidsHomeShelf(title)) return;
		title = kidsHomeShelfTitle(title);
		ArrayList<Movie> cleanedPrimary = new ArrayList<>();
		LinkedHashSet<String> seenPrimary = new LinkedHashSet<>();
		for (Movie movie : movies) {
			if (!isUsableKidsPosterItem(movie)) continue;
			String key = mediaKey(movie);
			if (key.isEmpty() || seenPrimary.contains(key)) continue;
			seenPrimary.add(key); cleanedPrimary.add(movie); addKidsPoolItem(movie);
		}
		if (cleanedPrimary.isEmpty()) return;
		kidsHomeRawRows.put(title.trim(), cleanedPrimary);
		rebuildKidsDenseHomeRows();
	}


	private boolean shouldKeepKidsHomeShelf(String title) {
		if (title == null) return false;
		String value = title.toLowerCase(Locale.US);
		/* These adult-themed shelves are intentionally not presented in Kids Home. */
		if (value.contains("crime")) return false;
		if (value.contains("romantic") || value.contains("romance")) return false;
		return true;
	}

	private String kidsHomeShelfTitle(String title) {
		if (title == null) return "For Kids";
		String value = title.trim();
		String lower = value.toLowerCase(Locale.US);

		if (lower.equals("trending now")) return "✨ Made for Kids";
		if (lower.contains("new release")) return "🌟 New Adventures";
		if (lower.contains("coming soon")) return "🚀 Coming Soon";
		if (lower.contains("popular movie")) return "🍿 Popular Kids Movies";
		if (lower.contains("popular tv") || lower.contains("popular series")) return "📺 Popular Kids Shows";
		if (lower.contains("cartoon") && lower.contains("tv")) return "🌈 Cartoon TV Shows";
		if (lower.contains("cartoon")) return "🎨 Animated Movies";
		String countryLower = StreamixRegion.nameFor(activeCountryCode).toLowerCase(Locale.US);
		if (!activeCountryCode.isEmpty() && !isGlobalRegion() && lower.contains(countryLower)) {
			return lower.contains("show")
				? "\uD83C\uDF0D Shows from " + StreamixRegion.nameFor(activeCountryCode)
				: "\uD83C\uDF0D Movies from " + StreamixRegion.nameFor(activeCountryCode);
		}
		if (lower.startsWith("only on ")) return value;
		return value;
	}

	private void addKidsPoolItem(Movie movie) {
		if (!isUsableKidsPosterItem(movie)) return;
		addUniqueKidsPoolItem(kidsHomeMixedPool, movie);
		String type = safeMediaType(movie.getMediaType());
		if ("tv".equalsIgnoreCase(type)) addUniqueKidsPoolItem(kidsHomeTvPool, movie);
		else addUniqueKidsPoolItem(kidsHomeMoviePool, movie);
	}

	private void addUniqueKidsPoolItem(ArrayList<Movie> pool, Movie movie) {
		if (pool == null || movie == null) return;
		String key = mediaKey(movie);
		if (key.isEmpty()) return;
		for (Movie existing : pool) if (existing != null && key.equals(mediaKey(existing))) return;
		pool.add(movie);
	}

	private boolean isUsableKidsPosterItem(Movie movie) {
		if (movie == null || movie.getTmdbId() <= 0) return false;
		String poster = movie.getPosterUrl();
		return poster != null && !poster.trim().isEmpty() && !"null".equalsIgnoreCase(poster.trim());
	}

	private void rebuildKidsDenseHomeRows() {
		if (!isKidsMode() || homeAdapter == null || binding == null) return;
		ArrayList<GenreRow> rebuilt = new ArrayList<>();
		for (Map.Entry<String, ArrayList<Movie>> entry : kidsHomeRawRows.entrySet()) {
			String title = entry.getKey();
			ArrayList<Movie> primary = entry.getValue();
			ArrayList<Movie> dense = buildDenseKidsRow(title, primary);
			boolean comingSoon = title != null && title.toLowerCase(Locale.US).contains("coming soon");
			if (dense.size() < KIDS_HOME_MIN_PER_ROW) continue;
			if (comingSoon && primary != null && primary.size() < KIDS_HOME_MIN_PER_ROW) continue;
			rebuilt.add(new GenreRow(title, dense));
		}
		homeRows.clear(); homeRows.addAll(rebuilt);
		if (isTvRemoteFocusEnabled()) refreshHomeAdapterPreservingTvFocus();
		else { homeAdapter.notifyDataSetChanged(); binding.genreRowsRecyclerView.requestLayout(); }
	}

	private ArrayList<Movie> buildDenseKidsRow(String title, ArrayList<Movie> primary) {
		ArrayList<Movie> result = new ArrayList<>();
		LinkedHashSet<String> rowKeys = new LinkedHashSet<>();
		appendKidsCandidates(result,rowKeys,primary,KIDS_HOME_TARGET_PER_ROW,0);
		ArrayList<Movie> preferredPool = isKidsTvShelf(title) ? kidsHomeTvPool : (isKidsMovieShelf(title) ? kidsHomeMoviePool : kidsHomeMixedPool);
		appendKidsCandidates(result,rowKeys,preferredPool,KIDS_HOME_TARGET_PER_ROW,kidsFallbackOffset(title,preferredPool));
		if (result.size() < KIDS_HOME_TARGET_PER_ROW) appendKidsCandidates(result,rowKeys,kidsHomeMixedPool,KIDS_HOME_TARGET_PER_ROW,kidsFallbackOffset(title+"_mixed",kidsHomeMixedPool));
		return result;
	}

	private void appendKidsCandidates(ArrayList<Movie> output, LinkedHashSet<String> keys, ArrayList<Movie> candidates, int target, int startOffset) {
		if (output == null || keys == null || candidates == null || candidates.isEmpty() || output.size() >= target) return;
		int size = candidates.size();
		int normalizedOffset = size > 0 ? Math.abs(startOffset) % size : 0;
		for (int step=0; step<size; step++) {
			Movie movie = candidates.get((normalizedOffset+step)%size);
			if (!isUsableKidsPosterItem(movie)) continue;
			String key = mediaKey(movie);
			if (key.isEmpty() || keys.contains(key)) continue;
			keys.add(key); output.add(movie);
			if (output.size() >= target) return;
		}
	}

	private int kidsFallbackOffset(String title, ArrayList<Movie> pool) {
		if (pool == null || pool.isEmpty()) return 0;
		int hash = title != null ? title.hashCode() : 0;
		if (hash == Integer.MIN_VALUE) hash = 0;
		return Math.abs(hash) % pool.size();
	}

	private boolean isKidsMode() {
		android.content.Context context = getContext();
		return context != null
		&& StreamixSession.isSelectedProfileKids(context);
	}
	
	private boolean isKidsMovieShelf(String title) {
		if (title == null) return false;
		String value = title.toLowerCase(Locale.US);
		return value.contains("movie") || value.contains("adventure") || value.contains("laugh") || value.contains("top picks");
	}

	private boolean isKidsTvShelf(String title) {
		if (title == null) return false;
		String value = title.toLowerCase(Locale.US);
		return value.contains("tv") || value.contains("series") || value.contains("show");
	}

	private void refreshHomeAdapterPreservingTvFocus() {
		
		if (
		binding == null
		|| homeAdapter == null
		|| binding.genreRowsRecyclerView == null
		) {
			return;
		}
		
		
		/*
	 * Capture where the TV cursor currently is.
	 */
		final TvHomeFocusState focusState =
		captureTvHomeFocusState();
		
		
		/*
	 * This is the refresh that the old Home implementation used.
	 *
	 * It forces GenreRowAdapter.onBindViewHolder() again,
	 * which recreates the nested PosterAdapters.
	 */
		homeAdapter.notifyDataSetChanged();
		
		
		/*
	 * Wait until RecyclerView has recreated/layout out its children,
	 * then restore the exact poster that had focus.
	 */
		binding.genreRowsRecyclerView.post(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				binding == null
				|| binding.genreRowsRecyclerView == null
				) {
					return;
				}
				
				
				/*
             * genreRowsRecyclerView lives inside a NestedScrollView
             * and grows as rows arrive.
             *
             * Explicitly allow Android TV to measure the new content.
             */
				binding.genreRowsRecyclerView
				.requestLayout();
				
				
				binding.genreRowsRecyclerView
				.invalidate();
				
				
				restoreTvHomeFocusState(
				focusState
				);
			}
		}
		);
	}
	
	
	private TvHomeFocusState captureTvHomeFocusState() {
		
		TvHomeFocusState state =
		new TvHomeFocusState();
		
		
		if (
		binding == null
		|| binding.genreRowsRecyclerView == null
		) {
			return state;
		}
		
		
		View focused =
		requireActivity().getCurrentFocus();
		
		
		if (focused == null) {
			return state;
		}
		
		
		View current =
		focused;
		
		
		RecyclerView innerRecycler =
		null;
		
		
		/*
	 * Walk upward from the focused poster until we find
	 * its horizontal RecyclerView.
	 */
		while (
		current != null
		&& current != binding.genreRowsRecyclerView
		) {
			
			ViewParent parent =
			current.getParent();
			
			
			if (
			parent instanceof RecyclerView
			) {
				
				RecyclerView recycler =
				(RecyclerView) parent;
				
				
				if (
				recycler !=
				binding.genreRowsRecyclerView
				) {
					
					innerRecycler =
					recycler;
					
					break;
				}
			}
			
			
			if (
			parent instanceof View
			) {
				
				current =
				(View) parent;
				
			} else {
				
				break;
			}
		}
		
		
		if (innerRecycler == null) {
			return state;
		}
		
		
		RecyclerView.ViewHolder posterHolder =
		innerRecycler.findContainingViewHolder(
		focused
		);
		
		
		if (posterHolder == null) {
			
			/*
		 * Focus normally belongs to the poster root itself.
		 */
			posterHolder =
			innerRecycler.findContainingViewHolder(
			current
			);
		}
		
		
		if (posterHolder == null) {
			return state;
		}
		
		
		int posterPosition =
		posterHolder.getBindingAdapterPosition();
		
		
		if (
		posterPosition ==
		RecyclerView.NO_POSITION
		) {
			return state;
		}
		
		
		/*
	 * Find which outer GenreRow contains this inner RecyclerView.
	 */
		View rowRoot =
		(View) innerRecycler.getParent();
		
		
		while (
		rowRoot != null
		&& rowRoot.getParent() !=
		binding.genreRowsRecyclerView
		) {
			
			ViewParent parent =
			rowRoot.getParent();
			
			
			if (
			parent instanceof View
			) {
				
				rowRoot =
				(View) parent;
				
			} else {
				
				rowRoot = null;
			}
		}
		
		
		if (rowRoot == null) {
			return state;
		}
		
		
		RecyclerView.ViewHolder rowHolder =
		binding.genreRowsRecyclerView
		.findContainingViewHolder(
		rowRoot
		);
		
		
		if (rowHolder == null) {
			return state;
		}
		
		
		int rowPosition =
		rowHolder.getBindingAdapterPosition();
		
		
		if (
		rowPosition ==
		RecyclerView.NO_POSITION
		) {
			return state;
		}
		
		
		state.valid = true;
		
		state.rowPosition =
		rowPosition;
		
		state.posterPosition =
		posterPosition;
		
		
		return state;
	}
	
	
	private void restoreTvHomeFocusState(
	final TvHomeFocusState state
	) {
		
		if (
		state == null
		|| !state.valid
		|| binding == null
		|| binding.genreRowsRecyclerView == null
		) {
			return;
		}
		
		
		final RecyclerView outer =
		binding.genreRowsRecyclerView;
		
		
		if (
		state.rowPosition < 0
		|| state.rowPosition >=
		homeRows.size()
		) {
			return;
		}
		
		
		/*
	 * Make sure the old row still exists onscreen.
	 */
		outer.scrollToPosition(
		state.rowPosition
		);
		
		
		outer.post(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (binding == null) {
					return;
				}
				
				
				RecyclerView.LayoutManager manager =
				outer.getLayoutManager();
				
				
				if (manager == null) {
					return;
				}
				
				
				View rowView =
				manager.findViewByPosition(
				state.rowPosition
				);
				
				
				if (rowView == null) {
					return;
				}
				
				
				final RecyclerView inner =
				rowView.findViewById(
				R.id.rowRecyclerView
				);
				
				
				if (inner == null) {
					return;
				}
				
				
				inner.scrollToPosition(
				state.posterPosition
				);
				
				
				inner.post(
				new Runnable() {
					
					@Override
					public void run() {
						
						RecyclerView.LayoutManager
						innerManager =
						inner.getLayoutManager();
						
						
						if (
						innerManager == null
						) {
							return;
						}
						
						
						View poster =
						innerManager.findViewByPosition(
						state.posterPosition
						);
						
						
						if (
						poster != null
						&& poster.isFocusable()
						) {
							
							poster.requestFocus();
						}
					}
				}
				);
			}
		}
		);
	}
	
	
	private static class TvHomeFocusState {
		
		boolean valid = false;
		
		int rowPosition =
		RecyclerView.NO_POSITION;
		
		int posterPosition =
		RecyclerView.NO_POSITION;
		
	}
	
	
	public void _setupHomeShimmerPerform() {
	}
	private void setupHomeShimmerPerformance() {
		
		if (
		binding == null
		|| binding.vscroll2 == null
		) {
			
			return;
		}
		
		
		binding.vscroll2
		.setOnScrollChangeListener(
		new androidx.core.widget.NestedScrollView.OnScrollChangeListener() {
			
			@Override
			public void onScrollChange(
			androidx.core.widget.NestedScrollView view,
			int scrollX,
			int scrollY,
			int oldScrollX,
			int oldScrollY
			) {
				
				pauseHomeShimmerTemporarily();
			}
		}
		);
		
		
		attachShimmerPauseToRecyclerView(
		binding.providerRailRecyclerView
		);
		
		
		attachShimmerPauseToRecyclerView(
		binding.continueWatchingRecyclerView
		);
		
		
		attachShimmerPauseToRecyclerView(
		binding.topNigeriaMoviesRecyclerView
		);
		
		
		attachShimmerPauseToRecyclerView(
		binding.topTvShowsTodayRecyclerView
		);
	}
	
	
	private void attachShimmerPauseToRecyclerView(
	RecyclerView recyclerView
	) {
		
		if (recyclerView == null) {
			
			return;
		}
		
		
		recyclerView
		.addOnScrollListener(
		new RecyclerView.OnScrollListener() {
			
			@Override
			public void onScrollStateChanged(
			@NonNull RecyclerView rv,
			int newState
			) {
				
				super.onScrollStateChanged(
				rv,
				newState
				);
				
				
				homeShimmerHandler
				.removeCallbacks(
				resumeHomeShimmerRunnable
				);
				
				
				if (
				newState
				== RecyclerView.SCROLL_STATE_IDLE
				) {
					
					homeShimmerHandler
					.postDelayed(
					resumeHomeShimmerRunnable,
					80L
					);
					
				} else {
					
					SkeletonShimmerView
					.setGlobalPaused(
					true
					);
				}
			}
		}
		);
	}
	
	
	private void pauseHomeShimmerTemporarily() {
		
		SkeletonShimmerView
		.setGlobalPaused(
		true
		);
		
		
		homeShimmerHandler
		.removeCallbacks(
		resumeHomeShimmerRunnable
		);
		
		
		homeShimmerHandler
		.postDelayed(
		resumeHomeShimmerRunnable,
		120L
		);
		
	}
	
}
