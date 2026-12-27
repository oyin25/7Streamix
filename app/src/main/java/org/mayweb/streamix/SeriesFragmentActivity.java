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

public class SeriesFragmentActivity extends Fragment {
	
	private TmdbApiClient tmdbApi;
	private ArrayList<GenreRow> seriesRows = new ArrayList<>();
	private GenreRowAdapter seriesAdapter;
	
	// ============================================================
	// SERIES LOADING
	// ============================================================
	
	private boolean seriesLoading = true;
	
	private boolean seriesInitialContentShown = false;
	
	private View seriesSkeletonContainer;
	
	
	private final Runnable seriesResumeShimmerRunnable =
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
	private SeriesTvBackdropBinder.SeriesViews seriesTvViews;
	private SeriesFragmentBinding binding;
	private boolean seriesViewDestroyed = false;
	
	@NonNull
	@Override
	public View onCreateView(@NonNull LayoutInflater _inflater, @Nullable ViewGroup _container, @Nullable Bundle _savedInstanceState) {
		seriesViewDestroyed = false;
		binding = SeriesFragmentBinding.inflate(_inflater, _container, false);
		initialize(_savedInstanceState, binding.getRoot());
		FirebaseApp.initializeApp(getContext());
		initializeLogic();
		if (getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
			return TvCatalogView.wrap(binding.getRoot(), seriesRows, new ArrayList<ContinueWatchingItem>(), "series");
		}
		return binding.getRoot();
	}
	
	private void initialize(Bundle _savedInstanceState, View _view) {
		binding.chipAll.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Trending TV Series", "trending_tv");
			}
		});
		
		binding.chipDrama.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Drama TV Series", "tv_drama");
			}
		});
		
		binding.chipComedy.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Comedy TV Series", "tv_comedy");
			}
		});
		
		binding.chipCrime.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Crime TV Series", "tv_crime");
			}
		});
		
		binding.chipSciFi.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				openSeeAll("Sci-Fi TV Series", "tv_scifi");
			}
		});
	}
	
	private void initializeLogic() {
		
		// ========================================================
		// OPTIONAL SKELETON
		// Exists in both updated mobile and TV layouts.
		// ========================================================
		
		seriesSkeletonContainer =
		binding.getRoot()
		.findViewById(
		R.id.seriesSkeletonContainer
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
		
		setupSeriesRecycler();
		
		setupTvBackdropIfAvailable();
		
		setupSeriesScrollShimmerPerformance();
		
		
		// ========================================================
		// INITIAL LOADING
		// ========================================================
		
		showSeriesLoading(
		true
		);
		
		
		applyKidsSeriesUi();
		loadSeriesTabFromTmdb();
		
	}
	
	@Override
	public void onDestroyView() {
		seriesViewDestroyed = true;

		if (binding != null) {
			if (binding.vscrollSeries != null) {
				binding.vscrollSeries.removeCallbacks(seriesResumeShimmerRunnable);
				binding.vscrollSeries.setOnScrollChangeListener(
					(androidx.core.widget.NestedScrollView.OnScrollChangeListener) null
				);
			}

			if (binding.genreRowsRecyclerView != null) {
				binding.genreRowsRecyclerView.animate().cancel();
			}
		}

		if (seriesSkeletonContainer != null) {
			seriesSkeletonContainer.animate().cancel();
		}

		SkeletonShimmerView.setGlobalPaused(false);

		if (tmdbApi != null) {
			tmdbApi.shutdown();
			tmdbApi = null;
		}

		seriesTvViews = null;
		seriesSkeletonContainer = null;

		super.onDestroyView();
		binding = null;
	}

	@Override
	public void onDestroy() {
		seriesViewDestroyed = true;
		SkeletonShimmerView.setGlobalPaused(false);

		if (tmdbApi != null) {
			tmdbApi.shutdown();
			tmdbApi = null;
		}

		super.onDestroy();
	}

	private boolean isSeriesUiAlive() {
		return !seriesViewDestroyed
			&& isAdded()
			&& binding != null
			&& tmdbApi != null;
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
	
	private void setupSeriesRecycler() {
		
		seriesRows.clear();
		
		
		/*
	 * true enables PosterAdapter shimmer.
	 */
		seriesAdapter =
		new GenreRowAdapter(
		seriesRows,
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
		seriesAdapter
		);
		
		
		optimizeRecyclerView(
		binding.genreRowsRecyclerView
		);
		
		
		if (
		seriesSkeletonContainer != null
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
	
	private void loadSeriesTabFromTmdb() {
		if (!isSeriesUiAlive()) return;
		seriesRows.clear();
		if (isKidsMode()) {
			loadKidsSeriesTab();
			return;
		}
		
		tmdbApi.getTrendingTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> series) {
				addSeriesRow("Trending TV Series", series);
				loadPopularSeries();
			}
			
			@Override
			public void onError(String error) {
				loadPopularSeries();
			}
		});
	}
	
	private void loadPopularSeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getPopularTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> series) {
				addSeriesRow("Popular TV Series", series);
				loadAiringTodaySeries();
			}
			
			@Override
			public void onError(String error) {
				loadAiringTodaySeries();
			}
		});
	}
	
	private void loadAiringTodaySeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getAiringTodayTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> series) {
				addSeriesRow("Airing Today", series);
				loadOnTheAirSeries();
			}
			
			@Override
			public void onError(String error) {
				loadOnTheAirSeries();
			}
		});
	}
	
	private void loadOnTheAirSeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getOnTheAirTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> series) {
				addSeriesRow("On The Air", series);
				loadTopRatedSeries();
			}
			
			@Override
			public void onError(String error) {
				loadTopRatedSeries();
			}
		});
	}
	
	private void loadTopRatedSeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getTopRatedTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> series) {
				addSeriesRow("Top Rated Series", series);
				loadDramaSeries();
			}
			
			@Override
			public void onError(String error) {
				loadDramaSeries();
			}
		});
	}
	
	private void loadDramaSeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getDramaTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> series) {
				addSeriesRow("Drama Series", series);
				loadComedySeries();
			}
			
			@Override
			public void onError(String error) {
				loadComedySeries();
			}
		});
	}
	
	private void loadComedySeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getComedyTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> series) {
				addSeriesRow("Comedy Series", series);
				loadSciFiFantasySeries();
			}
			
			@Override
			public void onError(String error) {
				loadSciFiFantasySeries();
			}
		});
	}
	
	private void loadSciFiFantasySeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getSciFiFantasyTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> series) {
				addSeriesRow("Sci-Fi & Fantasy", series);
				loadAnimationSeries();
			}
			
			@Override
			public void onError(String error) {
				loadAnimationSeries();
			}
		});
	}
	
	
	private void addSeriesRow(
	String title,
	ArrayList<Movie> series
	) {
		if (!isSeriesUiAlive()) return;
		
		if (
		series == null ||
		series.isEmpty()
		) {
			
			return;
		}
		
		
		seriesRows.add(
		new GenreRow(
		title,
		series
		)
		);
		
		
		if (
		seriesAdapter != null
		) {
			
			seriesAdapter
			.notifyDataSetChanged();
			
			
			binding.genreRowsRecyclerView
			.requestLayout();
		}
		
		
		/*
	 * As soon as the first useful row exists,
	 * stop the initial page skeleton.
	 *
	 * Don't wait for all nine API calls.
	 */
		if (
		!seriesInitialContentShown
		) {
			
			seriesInitialContentShown =
			true;
			
			
			showSeriesLoading(
			false
			);
		}
	}
	
	private void loadAnimationSeries() {
		if (!isSeriesUiAlive()) return;
		
		tmdbApi.getAnimationTv(
		new TmdbApiClient.Callback<ArrayList<Movie>>() {
			
			@Override
			public void onSuccess(
			ArrayList<Movie> series
			) {
				
				addSeriesRow(
				"Animation Series",
				series
				);
				
				
				finishSeriesInitialLoadingIfNeeded();
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				finishSeriesInitialLoadingIfNeeded();
			}
		}
		);
	}
	
	private boolean isKidsMode() {
		if (seriesViewDestroyed || !isAdded()) return false;
		Context context = getContext();
		return context != null && StreamixSession.isSelectedProfileKids(context);
	}

	private void applyKidsSeriesUi() {
		if (!isKidsMode() || binding == null) return;

		binding.seriesPageTitle.setText("Kids Series");
		binding.seriesPageSubtitle.setText("Colorful shows, animated worlds and family adventures selected for your Kids profile");
		binding.chipAll.setText("For Kids");
		binding.chipDrama.setText("Animation");
		binding.chipComedy.setText("Comedy");
		binding.chipCrime.setVisibility(View.GONE);
		binding.chipSciFi.setText("Adventure");

		binding.chipAll.setOnClickListener(v -> openSeeAll("Popular Kids Series", "popular_tv"));
		binding.chipDrama.setOnClickListener(v -> openSeeAll("Animated Series", "cartoon_tv"));
		binding.chipComedy.setOnClickListener(v -> openSeeAll("Comedy for Kids", "tv_comedy"));
		binding.chipSciFi.setOnClickListener(v -> openSeeAll("Adventure Series", "tv_action_adventure"));

		applyKidsSeriesVisualTheme();
	}

	private void applyKidsSeriesVisualTheme() {
		if (binding == null || !isKidsMode()) return;

		final View root = binding.getRoot();
		final boolean tvLayout = root.findViewById(R.id.seriesBackdropImage) != null;

		if (!tvLayout) {
			GradientDrawable pageGradient = new GradientDrawable(
				GradientDrawable.Orientation.TL_BR,
				new int[] {
					Color.parseColor("#070B1D"),
					Color.parseColor("#13102B"),
					Color.parseColor("#071522")
				}
			);
			root.setBackground(pageGradient);

			View scroll = root.findViewById(R.id.vscrollSeries);
			if (scroll != null) scroll.setBackgroundColor(Color.TRANSPARENT);

			View content = root.findViewById(R.id.seriesRoot);
			if (content != null) content.setBackgroundColor(Color.TRANSPARENT);
		}

		binding.seriesPageSubtitle.setTextColor(Color.parseColor("#C9C8DC"));
		applyKidsGradientText(binding.seriesPageTitle);

		styleKidsChip(binding.chipAll, new int[] {
			Color.parseColor("#41E9FF"), Color.parseColor("#6A63FF")
		}, Color.WHITE);
		styleKidsChip(binding.chipDrama, new int[] {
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

	private void loadKidsSeriesTab() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getPopularTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> series) { addSeriesRow("Popular Kids Series", series); loadKidsAnimationSeries(); }
			@Override public void onError(String error) { loadKidsAnimationSeries(); }
		});
	}

	private void loadKidsAnimationSeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getAnimationTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> series) { addSeriesRow("Animated Series", series); loadKidsComedySeries(); }
			@Override public void onError(String error) { loadKidsComedySeries(); }
		});
	}

	private void loadKidsComedySeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getComedyTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> series) { addSeriesRow("Laugh Together", series); loadKidsAdventureSeries(); }
			@Override public void onError(String error) { loadKidsAdventureSeries(); }
		});
	}

	private void loadKidsAdventureSeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getActionAdventureTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> series) { addSeriesRow("Family Adventures", series); loadKidsAiringSeries(); }
			@Override public void onError(String error) { loadKidsAiringSeries(); }
		});
	}

	private void loadKidsAiringSeries() {
		if (!isSeriesUiAlive()) return;
		tmdbApi.getAiringTodayTv(new TmdbApiClient.Callback<ArrayList<Movie>>() {
			@Override public void onSuccess(ArrayList<Movie> series) { addSeriesRow("New Episodes for Kids", series); finishSeriesInitialLoadingIfNeeded(); }
			@Override public void onError(String error) { finishSeriesInitialLoadingIfNeeded(); }
		});
	}

	private void finishSeriesInitialLoadingIfNeeded() {
		if (!isSeriesUiAlive()) return;
		
		if (
		seriesInitialContentShown
		) {
			
			return;
		}
		
		
		/*
	 * Every Series request finished without
	 * returning a useful row.
	 *
	 * Never leave users on an infinite skeleton.
	 */
		seriesInitialContentShown =
		true;
		
		
		showSeriesLoading(
		false
		);
	}
	
	private void showSeriesLoading(
	boolean loading
	) {
		if (binding == null || seriesViewDestroyed) return;
		
		seriesLoading =
		loading;
		
		
		if (
		seriesSkeletonContainer == null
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
		
		
		seriesSkeletonContainer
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
			
			
			seriesSkeletonContainer
			.setVisibility(
			View.VISIBLE
			);
			
			
			seriesSkeletonContainer
			.setAlpha(
			1f
			);
			
			
			return;
		}
		
		
		// ========================================================
		// REAL SERIES ROWS ENTER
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
		
		seriesSkeletonContainer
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
				!seriesLoading &&
				seriesSkeletonContainer != null
				) {
					
					seriesSkeletonContainer
					.setVisibility(
					View.GONE
					);
					
					
					seriesSkeletonContainer
					.setAlpha(
					1f
					);
				}
			}
		}
		)
		.start();
	}
	
	private void setupSeriesScrollShimmerPerformance() {
		
		if (
		binding == null ||
		binding.vscrollSeries == null
		) {
			
			return;
		}
		
		
		binding.vscrollSeries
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
				
				if (
				scrollY == oldScrollY
				) {
					
					return;
				}
				
				
				SkeletonShimmerView
				.setGlobalPaused(
				true
				);
				
				
				view.removeCallbacks(
				seriesResumeShimmerRunnable
				);
				
				
				view.postDelayed(
				seriesResumeShimmerRunnable,
				120L
				);
			}
		}
		);
	}
	
	private void setupTvBackdropIfAvailable() {
		View root = binding.getRoot();
		
		// Mobile layout will not have the TV-only backdrop view.
		if (root.findViewById(R.id.seriesBackdropImage) == null) {
			return;
		}
		
		seriesTvViews = SeriesTvBackdropBinder.bind(root);
		
		SeriesTvBackdropBinder.SeriesBackdropContent content =
		new SeriesTvBackdropBinder.SeriesBackdropContent();
		content.fallbackResId = R.drawable.series_backdrop_reference;
		content.contentDescription = "Series page background";
		
		// null loader = use only the bundled fallback background for now
		SeriesTvBackdropBinder.applyBackdrop(seriesTvViews, content, null);
		SeriesTvBackdropBinder.setSelectedChip(seriesTvViews, R.id.chipAll);
		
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
		if (seriesViewDestroyed || !isAdded() || getContext() == null) return;
		Intent intent = new Intent(getContext(), SeeAllActivity.class);
		intent.putExtra("category_title", title);
		intent.putExtra("category_key", categoryKey);
		startActivity(intent);
		
	}
	
}
