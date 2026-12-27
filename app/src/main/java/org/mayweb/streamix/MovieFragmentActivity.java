package org.mayweb.streamix;

import android.animation.*;
import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.net.*;
import android.os.*;
import android.text.*;
import android.text.style.*;
import android.util.*;
import android.view.*;
import android.view.View.*;
import android.view.animation.*;
import android.webkit.*;
import android.widget.*;
import androidx.annotation.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.arch.core.*;
import androidx.core.*;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.interpolator.*;
import androidx.media3.ui.*;
import androidx.profileinstaller.*;
import androidx.recyclerview.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.Adapter;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;
import androidx.startup.*;
import com.budiyev.android.codescanner.*;
import com.google.android.material.*;
import com.google.firebase.FirebaseApp;
import com.shobhitpuri.custombuttons.*;
import java.io.*;
import java.text.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

public class MovieFragmentActivity extends Fragment {
	
	private TmdbApiClient tmdbApi;
	private ArrayList<GenreRow> movieRows = new ArrayList<>();
	private GenreRowAdapter movieAdapter;
	
	// ============================================================
	// MOVIE LOADING
	// ============================================================
	
	private boolean movieLoading = true;
	
	private boolean movieInitialContentShown = false;
	
	private View movieSkeletonContainer;
	
	
	private final Runnable movieResumeShimmerRunnable =
	new Runnable() {
		
		@Override
		public void run() {
			
			SkeletonShimmerView
			.setGlobalPaused(
			false
			);
		}
	};
	
	@Nullable
	private MovieTvBackdropBinder.MovieViews movieTvViews;
	private MovieFragmentBinding binding;
	
	@NonNull
	@Override
	public View onCreateView(@NonNull LayoutInflater _inflater, @Nullable ViewGroup _container, @Nullable Bundle _savedInstanceState) {
		binding = MovieFragmentBinding.inflate(_inflater, _container, false);
		initialize(_savedInstanceState, binding.getRoot());
		FirebaseApp.initializeApp(getContext());
		initializeLogic();
		if (getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
			return TvCatalogView.wrap(binding.getRoot(), movieRows, new ArrayList<ContinueWatchingItem>(), "movies");
		}
		return binding.getRoot();
	}
	
	private void initialize(Bundle _savedInstanceState, View _view) {
		binding.chipAll.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Trending Movies", "trending_movies");
			}
		});
		
		binding.chipAction.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Action Movies", "movie_action");
			}
		});
		
		binding.chipComedy.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Comedy Movies", "movie_comedy");
			}
		});
		
		binding.chipHorror.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Horror Movies", "movie_horror");
			}
		});
		
		binding.chipSciFi.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Sci-Fi Movies", "movie_scifi");
			}
		});
	}
	
	private void initializeLogic() {
		
		
		// ========================================================
		// FIND OPTIONAL MOVIE SKELETON
		// ========================================================
		
		movieSkeletonContainer =
		binding.getRoot()
		.findViewById(
		R.id.movieSkeletonContainer
		);
		
		
		// ========================================================
		// API
		// ========================================================
		
		tmdbApi =
		new TmdbApiClient(
		requireContext()
		);
		
		
		// ========================================================
		// UI
		// ========================================================
		
		setupMovieRecycler();
		
		setupTvBackdropIfAvailable();
		
		setupMovieScrollShimmerPerformance();
		
		
		// ========================================================
		// INITIAL LOADING
		// ========================================================
		
		showMovieLoading(
		true
		);
		
		
		applyKidsMovieUi();
		loadMovieTabFromTmdb();
		
	}
	
	@Override
	public void onDestroy() {
		super.onDestroy();
		
		
		if (
		binding != null &&
		binding.vscrollMovie != null
		) {
			
			binding.vscrollMovie
			.removeCallbacks(
			movieResumeShimmerRunnable
			);
		}
		
		
		/*
	 * Never allow this fragment to leave
	 * the global shimmer engine paused.
	 */
		SkeletonShimmerView
		.setGlobalPaused(
		false
		);
		
		
		if (
		tmdbApi != null
		) {
			
			tmdbApi.shutdown();
		}
		
		
		
	}
	
	@Override
	public void onPause() {
		super.onPause();
		
		
		SkeletonShimmerView
		.setGlobalPaused(
		false
		);
		
	}
	public void _block() {
	}
	
	private void setupMovieRecycler() {
		
		movieRows.clear();
		
		
		movieAdapter =
		new GenreRowAdapter(
		movieRows,
		true
		);
		
		
		binding.genreRowsRecyclerView
		.setLayoutManager(
		new LinearLayoutManager(
		requireContext()
		)
		);
		
		
		binding.genreRowsRecyclerView
		.setAdapter(
		movieAdapter
		);
		
		
		optimizeRecyclerView(
		binding.genreRowsRecyclerView
		);
		
		
		/*
	 * On layouts containing the initial skeleton,
	 * don't expose the empty RecyclerView underneath it.
	 */
		if (
		movieSkeletonContainer != null
		) {
			
			binding.genreRowsRecyclerView
			.setVisibility(
			View.INVISIBLE
			);
			
			
			binding.genreRowsRecyclerView
			.setAlpha(
			0f
			);
			
		} else {
			
			/*
		 * For example the existing TV layout, until we
		 * intentionally add its own skeleton.
		 */
			binding.genreRowsRecyclerView
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.genreRowsRecyclerView
			.setAlpha(
			1f
			);
		}
	}
	
	private void loadMovieTabFromTmdb() {
		movieRows.clear();
		if (isKidsMode()) {
			loadKidsMovieTab();
			return;
		}
		
		tmdbApi.getNowPlayingMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				addMovieRow("New Releases", movies);
				loadPopularMovies();
			}
			
			@Override
			public void onError(String error) {
				loadPopularMovies();
			}
		});
	}
	
	private void loadPopularMovies() {
		tmdbApi.getPopularMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				addMovieRow("Popular Movies", movies);
				loadTopRatedMovies();
			}
			
			@Override
			public void onError(String error) {
				loadTopRatedMovies();
			}
		});
	}
	
	private void loadTopRatedMovies() {
		tmdbApi.getTopRatedMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				addMovieRow("Top Rated Movies", movies);
				loadUpcomingMovies();
			}
			
			@Override
			public void onError(String error) {
				loadUpcomingMovies();
			}
		});
	}
	
	private void loadUpcomingMovies() {
		tmdbApi.getUpcomingMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				addMovieRow("Coming Soon", movies);
				loadActionMovies();
			}
			
			@Override
			public void onError(String error) {
				loadActionMovies();
			}
		});
	}
	
	private void loadActionMovies() {
		tmdbApi.getActionMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				addMovieRow("Action Movies", movies);
				loadComedyMovies();
			}
			
			@Override
			public void onError(String error) {
				loadComedyMovies();
			}
		});
	}
	
	private void loadComedyMovies() {
		tmdbApi.getComedyMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				addMovieRow("Comedy Movies", movies);
				loadHorrorMovies();
			}
			
			@Override
			public void onError(String error) {
				loadHorrorMovies();
			}
		});
	}
	
	private void loadHorrorMovies() {
		tmdbApi.getHorrorMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> movies) {
				addMovieRow("Horror Movies", movies);
				loadSciFiMovies();
			}
			
			@Override
			public void onError(String error) {
				loadSciFiMovies();
			}
		});
	}
	
	private void loadSciFiMovies() {
		
		tmdbApi.getSciFiMovies(
		new TmdbApiClient.Callback<ArrayList<Movie>>() {
			
			@Override
			public void onSuccess(
			ArrayList<Movie> movies
			) {
				
				addMovieRow(
				"Sci-Fi Movies",
				movies
				);
				
				
				/*
			 * This is the last API in the chain.
			 *
			 * If absolutely no row returned anything,
			 * loading still has to end.
			 */
				finishMovieInitialLoadingIfNeeded();
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				finishMovieInitialLoadingIfNeeded();
			}
		}
		);
	}
	
	private boolean isKidsMode() {
		return isAdded() && StreamixSession.isSelectedProfileKids(requireContext());
	}

	private void applyKidsMovieUi() {
		if (!isKidsMode() || binding == null) return;

		binding.moviePageTitle.setText("Kids Movies");
		binding.moviePageSubtitle.setText("Big adventures, funny favorites and animated stories picked for your Kids profile");
		binding.chipAll.setText("For Kids");
		binding.chipAction.setText("Adventure");
		binding.chipComedy.setText("Comedy");
		binding.chipHorror.setVisibility(View.GONE);
		binding.chipSciFi.setText("Animation");

		binding.chipAll.setOnClickListener(v -> openSeeAll("Popular for Kids", "popular_movies"));
		binding.chipAction.setOnClickListener(v -> openSeeAll("Adventure for Kids", "movie_action"));
		binding.chipComedy.setOnClickListener(v -> openSeeAll("Comedy for Kids", "movie_comedy"));
		binding.chipSciFi.setOnClickListener(v -> openSeeAll("Animated Movies", "movie_animation"));

		applyKidsMovieVisualTheme();
	}

	private void applyKidsMovieVisualTheme() {
		if (binding == null || !isKidsMode()) return;

		final View root = binding.getRoot();
		final boolean tvLayout = root.findViewById(R.id.movieBackdropImage) != null;

		if (!tvLayout) {
			GradientDrawable pageGradient = new GradientDrawable(
				GradientDrawable.Orientation.TL_BR,
				new int[] {
					Color.parseColor("#080A1C"),
					Color.parseColor("#10102A"),
					Color.parseColor("#07121F")
				}
			);
			root.setBackground(pageGradient);

			View scroll = root.findViewById(R.id.vscrollMovie);
			if (scroll != null) scroll.setBackgroundColor(Color.TRANSPARENT);

			View content = root.findViewById(R.id.movieRoot);
			if (content != null) content.setBackgroundColor(Color.TRANSPARENT);
		}

		binding.moviePageSubtitle.setTextColor(Color.parseColor("#C9C8DC"));
		applyKidsGradientText(binding.moviePageTitle);

		styleKidsChip(binding.chipAll, new int[] {
			Color.parseColor("#41E9FF"), Color.parseColor("#6A63FF")
		}, Color.WHITE);
		styleKidsChip(binding.chipAction, new int[] {
			Color.parseColor("#705CFF"), Color.parseColor("#B45CFF")
		}, Color.WHITE);
		styleKidsChip(binding.chipComedy, new int[] {
			Color.parseColor("#FF5CAA"), Color.parseColor("#FF8A5C")
		}, Color.WHITE);
		styleKidsChip(binding.chipSciFi, new int[] {
			Color.parseColor("#FFB84D"), Color.parseColor("#F5E65A")
		}, Color.parseColor("#15111A"));
	}

	private void styleKidsChip(TextView chip, int[] colors, int textColor) {
		if (chip == null) return;
		GradientDrawable background = new GradientDrawable(
			GradientDrawable.Orientation.LEFT_RIGHT, colors
		);
		background.setCornerRadius(dpKids(18));
		background.setStroke(Math.max(1, dpKids(1)), Color.parseColor("#38FFFFFF"));
		chip.setBackground(background);
		chip.setTextColor(textColor);
		if (Build.VERSION.SDK_INT >= 21) chip.setElevation(dpKids(2));
	}

	private void applyKidsGradientText(final TextView textView) {
		if (textView == null) return;
		textView.post(new Runnable() {
			@Override public void run() {
				float width = Math.max(1f, textView.getPaint().measureText(textView.getText().toString()));
				LinearGradient shader = new LinearGradient(
					0f, 0f, width, 0f,
					new int[] {
						Color.parseColor("#47E8FF"),
						Color.parseColor("#8D63FF"),
						Color.parseColor("#FF5CA8"),
						Color.parseColor("#FFD45C")
					},
					null, Shader.TileMode.CLAMP
				);
				textView.getPaint().setShader(shader);
				textView.invalidate();
			}
		});
	}

	private int dpKids(float value) {
		Context context = getContext();
		if (context == null) return Math.round(value);
		return Math.round(value * context.getResources().getDisplayMetrics().density);
	}

	private void loadKidsMovieTab() {
		tmdbApi.getPopularMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> movies) { addMovieRow("Popular for Kids", movies); loadKidsAnimationMovies(); }
			@Override public void onError(String error) { loadKidsAnimationMovies(); }
		});
	}

	private void loadKidsAnimationMovies() {
		tmdbApi.getAnimationMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> movies) { addMovieRow("Animated Movies", movies); loadKidsComedyMovies(); }
			@Override public void onError(String error) { loadKidsComedyMovies(); }
		});
	}

	private void loadKidsComedyMovies() {
		tmdbApi.getComedyMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> movies) { addMovieRow("Laugh Out Loud", movies); loadKidsAdventureMovies(); }
			@Override public void onError(String error) { loadKidsAdventureMovies(); }
		});
	}

	private void loadKidsAdventureMovies() {
		tmdbApi.getActionMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> movies) { addMovieRow("Family Adventures", movies); loadKidsNewMovies(); }
			@Override public void onError(String error) { loadKidsNewMovies(); }
		});
	}

	private void loadKidsNewMovies() {
		tmdbApi.getNowPlayingMovies(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> movies) { addMovieRow("New for Kids", movies); finishMovieInitialLoadingIfNeeded(); }
			@Override public void onError(String error) { finishMovieInitialLoadingIfNeeded(); }
		});
	}

	private void finishMovieInitialLoadingIfNeeded() {
		
		if (
		movieInitialContentShown
		) {
			
			return;
		}
		
		
		/*
	 * Every Movie endpoint finished and nothing usable
	 * was returned.
	 *
	 * Never show an infinite skeleton.
	 */
		movieInitialContentShown =
		true;
		
		
		showMovieLoading(
		false
		);
	}
	
	private void showMovieLoading(
	boolean loading
	) {
		
		movieLoading =
		loading;
		
		
		/*
	 * TV or another layout may not have this
	 * particular mobile skeleton.
	 */
		if (
		movieSkeletonContainer == null
		) {
			
			binding.genreRowsRecyclerView
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.genreRowsRecyclerView
			.setAlpha(
			1f
			);
			
			return;
		}
		
		
		movieSkeletonContainer
		.animate()
		.cancel();
		
		
		binding.genreRowsRecyclerView
		.animate()
		.cancel();
		
		
		if (loading) {
			
			binding.genreRowsRecyclerView
			.setVisibility(
			View.INVISIBLE
			);
			
			
			binding.genreRowsRecyclerView
			.setAlpha(
			0f
			);
			
			
			movieSkeletonContainer
			.setVisibility(
			View.VISIBLE
			);
			
			
			movieSkeletonContainer
			.setAlpha(
			1f
			);
			
			
			return;
		}
		
		
		// ========================================================
		// REAL CONTENT ENTERS
		// ========================================================
		
		binding.genreRowsRecyclerView
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.genreRowsRecyclerView
		.setAlpha(
		0f
		);
		
		
		binding.genreRowsRecyclerView
		.animate()
		.alpha(
		1f
		)
		.setDuration(
		220L
		)
		.start();
		
		
		// ========================================================
		// INITIAL SKELETON LEAVES
		// ========================================================
		
		movieSkeletonContainer
		.animate()
		.alpha(
		0f
		)
		.setDuration(
		160L
		)
		.withEndAction(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				!movieLoading &&
				movieSkeletonContainer != null
				) {
					
					movieSkeletonContainer
					.setVisibility(
					View.GONE
					);
					
					
					movieSkeletonContainer
					.setAlpha(
					1f
					);
				}
			}
		}
		)
		.start();
	}
	
	private void setupMovieScrollShimmerPerformance() {
		
		if (
		binding == null ||
		binding.vscrollMovie == null
		) {
			
			return;
		}
		
		
		binding.vscrollMovie
		.setOnScrollChangeListener(
		new androidx.core.widget.NestedScrollView.OnScrollChangeListener() {
			
			@Override
			public void onScrollChange(
			androidx.core.widget.NestedScrollView v,
			int scrollX,
			int scrollY,
			int oldScrollX,
			int oldScrollY
			) {
				
				if (
				scrollY == oldScrollY
				) {
					
					return;
				}
				
				
				/*
			 * Prioritize scrolling over decorative animation.
			 */
				SkeletonShimmerView
				.setGlobalPaused(
				true
				);
				
				
				v.removeCallbacks(
				movieResumeShimmerRunnable
				);
				
				
				v.postDelayed(
				movieResumeShimmerRunnable,
				120L
				);
			}
		}
		);
	}
	
	private void addMovieRow(
	String title,
	ArrayList<Movie> movies
	) {
		
		if (
		movies == null ||
		movies.isEmpty()
		) {
			
			return;
		}
		
		
		movieRows.add(
		new GenreRow(
		title,
		movies
		)
		);
		
		
		if (
		movieAdapter != null
		) {
			
			movieAdapter
			.notifyDataSetChanged();
			
			
			binding.genreRowsRecyclerView
			.requestLayout();
		}
		
		
		/*
	 * The moment one useful real row exists,
	 * don't keep the user waiting for all eight API calls.
	 */
		if (
		!movieInitialContentShown
		) {
			
			movieInitialContentShown =
			true;
			
			
			showMovieLoading(
			false
			);
		}
	}
	
	private void setupTvBackdropIfAvailable() {
		View root = binding.getRoot();
		
		// Mobile layout does not have the TV-only backdrop views.
		if (root.findViewById(R.id.movieBackdropImage) == null) {
			return;
		}
		
		movieTvViews = MovieTvBackdropBinder.bind(root);
		
		MovieTvBackdropBinder.MovieBackdropContent content =
		new MovieTvBackdropBinder.MovieBackdropContent();
		content.fallbackResId = R.drawable.movie_backdrop_reference;
		content.contentDescription = "Movie page background";
		
		// null loader = use the bundled fallback image only
		MovieTvBackdropBinder.applyBackdrop(movieTvViews, content, null);
		MovieTvBackdropBinder.setSelectedChip(movieTvViews, R.id.chipAll);
		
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
	
	
	public void _helper() {
	}
	private void optimizeRecyclerView(RecyclerView recyclerView) {
		if (recyclerView == null) return;
		
		recyclerView.setHasFixedSize(false);
		recyclerView.setItemViewCacheSize(12);
		recyclerView.setNestedScrollingEnabled(false);
		recyclerView.setOverScrollMode(View.OVER_SCROLL_NEVER);
		recyclerView.setItemAnimator(null);
		
		recyclerView.setFocusable(false);
		recyclerView.setFocusableInTouchMode(false);
		recyclerView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
	}
	
	private void openSeeAll(String title, String categoryKey) {
		Intent intent = new Intent(requireContext(), SeeAllActivity.class);
		intent.putExtra("category_title", title);
		intent.putExtra("category_key", categoryKey);
		startActivity(intent);
		
	}
	
}
