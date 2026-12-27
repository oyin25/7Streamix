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
import android.view.View;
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
import androidx.recyclerview.widget.LinearLayoutManager;
import android.view.ViewGroup;

import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.TextView;


public class SearchFragmentActivity extends Fragment {
	
	private TmdbApiClient tmdbApi;
	
	private ArrayList<GenreRow> searchRows = new ArrayList<>();
	
	// YouTube results arrive independently of TMDb; the row is always kept last.
	private GenreRow youtubeSearchRow = null;
	private boolean tmdbSearchDone = false;
	private boolean youtubeSearchDone = false;

	private GenreRowAdapter searchAdapter;
	
	// ============================================================
	// SEARCH CONTENT LOADING
	// ============================================================
	
	private boolean searchLoading = true;
	
	private View searchSkeletonContainer;
	
	/*
 * Each new default/search request gets a new ID.
 *
 * This prevents an older API response from hiding the
 * skeleton or replacing a newer search result.
 */
	private int searchContentRequestId = 0;
	
	
	private Runnable searchResumeShimmerRunnable;
	
	private Handler searchHandler = new Handler(Looper.getMainLooper());
	private Runnable searchRunnable;
	private String lastSearchQuery = "";
	
	
	private StreamixAccountApiClient accountApi;
	private String lastLoggedSearchQuery = "";
	private SearchFragmentBinding binding;
	private String query = "";
	
	@NonNull
	@Override
	public View onCreateView(@NonNull LayoutInflater _inflater, @Nullable ViewGroup _container, @Nullable Bundle _savedInstanceState) {
		binding = SearchFragmentBinding.inflate(_inflater, _container, false);
		initialize(_savedInstanceState, binding.getRoot());
		FirebaseApp.initializeApp(getContext());
		initializeLogic();
		if (getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
			return TvSearchView.wrap(binding.getRoot(), this);
		}
		return binding.getRoot();
	}
	
	private void initialize(Bundle _savedInstanceState, View _view) {
		
		binding.searchInputCard.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				binding.edittext1.requestFocus();
			}
		});
		
		binding.searchInputIcon.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				if (!binding.edittext1.getText().toString().trim().isEmpty()) {
					query = binding.edittext1.getText().toString();
					if (query.length() < 2) {
						lastSearchQuery = "";
						loadDefaultSearchRows();
						return;
					}
					
					if (query.equalsIgnoreCase(lastSearchQuery)) {
						return;
					}
					
					lastSearchQuery = query;
					performSearch(query);
				} else {
					
				}
			}
		});
	}
	
	private void initializeLogic() {
		binding.edittext1.setSingleLine(true);
		binding.edittext1.setLines(1);
		searchResumeShimmerRunnable =
		new Runnable() {
			
			@Override
			public void run() {
				
				SkeletonShimmerView
				.setGlobalPaused(
				false
				);
			}
		};
		
		
		// ========================================================
		// SKELETON
		// ========================================================
		
		searchSkeletonContainer =
		binding.getRoot()
		.findViewById(
		R.id.searchSkeletonContainer
		);
		
		
		// ========================================================
		// API
		// ========================================================
		
		tmdbApi =
		new TmdbApiClient(
		requireContext()
		);
		
		
		accountApi =
		new StreamixAccountApiClient(
		requireContext()
		);
		
		
		// ========================================================
		// UI
		// ========================================================
		
		setupSearchRecycler();
		
		setupSearchTyping();
		
		setupTrendingSearchClicks();
		
		setupTvSearchFocusStyle();
		
		setupSearchScrollShimmerPerformance();
		
		
		// ========================================================
		// TRENDING SEARCH CHIPS
		// ========================================================
		
		bindTrendingSearches(
		getFallbackTrendingSearches()
		);
		applyKidsSearchUi();
		
		
		loadTrendingSearchesFromBackend();
		
		
		// ========================================================
		// DEFAULT CONTENT
		// ========================================================
		
		loadDefaultSearchRows();
		
		
		// ========================================================
		// KEYBOARD SEARCH
		// ========================================================
		
		binding.edittext1
		.setOnEditorActionListener(
		new TextView.OnEditorActionListener() {
			
			@Override
			public boolean onEditorAction(
			TextView view,
			int actionId,
			KeyEvent event
			) {
				
				if (
				actionId ==
				EditorInfo.IME_ACTION_SEARCH
				||
				actionId ==
				EditorInfo.IME_ACTION_GO
				) {
					
					_executeSearch(
					binding.edittext1
					.getText()
					.toString()
					.trim()
					);
					
					
					return true;
				}
				
				
				return false;
			}
		}
		);
		
	}
	
	
	@Override
	public void onDestroy() {
		super.onDestroy();
		
		
		if (
		searchHandler != null &&
		searchRunnable != null
		) {
			
			searchHandler
			.removeCallbacks(
			searchRunnable
			);
		}
		
		
		if (
		binding != null &&
		binding.vscrollSearch != null &&
		searchResumeShimmerRunnable != null
		) {
			
			binding.vscrollSearch
			.removeCallbacks(
			searchResumeShimmerRunnable
			);
		}
		
		
		SkeletonShimmerView
		.setGlobalPaused(
		false
		);
		
		
		if (
		tmdbApi != null
		) {
			
			tmdbApi.shutdown();
		}
		
		
		if (
		accountApi != null
		) {
			
			accountApi.shutdown();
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
	
	private boolean isKidsMode() {
		return isAdded() && StreamixSession.isSelectedProfileKids(requireContext());
	}

	private void applyKidsSearchUi() {
		if (!isKidsMode() || binding == null) return;
		binding.searchEyebrow.setText("KIDS SEARCH");
		binding.searchPageTitle.setText("Find something fun");
		binding.searchPageSubtitle.setText("Search movies and shows available for this Kids profile");
		binding.edittext1.setHint("Search Kids movies and shows");
		binding.quickTrendTitle.setText("Popular with Kids");
		binding.quickTrendSubtitle.setText("Safe ideas to get started");
	}

	private void setupSearchRecycler() {
		
		searchRows.clear();
		
		
		searchAdapter =
		new GenreRowAdapter(
		searchRows,
		true
		);
		
		
		binding.recyclerview1
		.setLayoutManager(
		new LinearLayoutManager(
		requireContext()
		)
		);
		
		
		binding.recyclerview1
		.setAdapter(
		searchAdapter
		);
		
		
		binding.recyclerview1
		.setHasFixedSize(
		false
		);
		
		
		binding.recyclerview1
		.setItemViewCacheSize(
		10
		);
		
		
		binding.recyclerview1
		.setNestedScrollingEnabled(
		false
		);
		
		
		binding.recyclerview1
		.setOverScrollMode(
		View.OVER_SCROLL_NEVER
		);
		
		
		binding.recyclerview1
		.setItemAnimator(
		null
		);
		
		
		binding.recyclerview1
		.setFocusable(
		false
		);
		
		
		binding.recyclerview1
		.setFocusableInTouchMode(
		false
		);
		
		
		binding.recyclerview1
		.setDescendantFocusability(
		ViewGroup.FOCUS_AFTER_DESCENDANTS
		);
		
		
		if (
		searchSkeletonContainer != null
		) {
			
			binding.recyclerview1
			.setVisibility(
			View.INVISIBLE
			);
			
			
			binding.recyclerview1
			.setAlpha(
			0f
			);
		}
	}
	
	private void loadDefaultSearchRows() {
		
		if (
		tmdbApi == null ||
		searchAdapter == null
		) {
			
			return;
		}
		
		
		final int requestId =
		++searchContentRequestId;
		
		
		showSearchLoading(
		true
		);
		
		
		searchRows.clear();
		
		
		searchAdapter
		.notifyDataSetChanged();
		
		
		tmdbApi.getPopularMovies(
		new TmdbApiClient.Callback<ArrayList<Movie>>() {
			
			@Override
			public void onSuccess(
			ArrayList<Movie> movies
			) {
				
				if (
				!isCurrentSearchRequest(
				requestId
				)
				) {
					
					return;
				}
				
				
				if (
				movies != null &&
				!movies.isEmpty()
				) {
					
					searchRows.add(
					new GenreRow(
					isKidsMode() ? "Movies for Kids" : "Trending Movies",
					movies
					)
					);
					
					
					searchAdapter
					.notifyDataSetChanged();
					
					
					binding.recyclerview1
					.requestLayout();
					
					
					/*
				 * First useful default row exists.
				 * Show it immediately.
				 */
					showSearchLoading(
					false
					);
				}
				
				
				loadDefaultTvShowsRow(
				requestId
				);
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				if (
				!isCurrentSearchRequest(
				requestId
				)
				) {
					
					return;
				}
				
				
				loadDefaultTvShowsRow(
				requestId
				);
			}
		}
		);
	}
	
	private void loadDefaultTvShowsRow(
	final int requestId
	) {
		
		tmdbApi.getTrendingTv(
		new TmdbApiClient.Callback<ArrayList<Movie>>() {
			
			@Override
			public void onSuccess(
			ArrayList<Movie> shows
			) {
				
				if (
				!isCurrentSearchRequest(
				requestId
				)
				) {
					
					return;
				}
				
				
				if (
				shows != null &&
				!shows.isEmpty()
				) {
					
					searchRows.add(
					new GenreRow(
					isKidsMode() ? "Shows for Kids" : "Trending TV Shows",
					shows
					)
					);
					
					
					searchAdapter
					.notifyDataSetChanged();
					
					
					binding.recyclerview1
					.requestLayout();
				}
				
				
				/*
			 * Second default request is finished.
			 *
			 * Even if both endpoints returned nothing,
			 * never leave skeleton running forever.
			 */
				showSearchLoading(
				false
				);
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				if (
				!isCurrentSearchRequest(
				requestId
				)
				) {
					
					return;
				}
				
				
				showSearchLoading(
				false
				);
			}
		}
		);
	}
	
	
	
	private void setupSearchTyping() {
		binding.edittext1.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}
			
			@Override
			public void onTextChanged(final CharSequence s, int start, int before, int count) {
				
				/*
			final String query = s.toString().trim();
			
			if (searchRunnable != null) {
				searchHandler.removeCallbacks(searchRunnable);
			}
			
			searchRunnable = new Runnable() {
				@Override
				public void run() {
					if (query.length() < 2) {
						lastSearchQuery = "";
						loadDefaultSearchRows();
						return;
					}
					
					if (query.equalsIgnoreCase(lastSearchQuery)) {
						return;
					}
					
					lastSearchQuery = query;
					performSearch(query);
				}
			};
			
			searchHandler.postDelayed(searchRunnable, 500);
            
            */
			}
			
			@Override
			public void afterTextChanged(Editable s) {
			}
		});
	}
	
	private void setupTrendingSearchClicks() {
		binding.quickTrendChip1.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				setSearchTextAndRun(binding.textview8.getText().toString());
			}
		});
		
		binding.quickTrendChip2.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				setSearchTextAndRun(binding.textview10.getText().toString());
			}
		});
		
		binding.quickTrendChip3.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				setSearchTextAndRun(binding.textview12.getText().toString());
			}
		});
		
		binding.quickTrendChip4.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				setSearchTextAndRun(binding.textview14.getText().toString());
			}
		});
		
		binding.quickTrendChip5.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				setSearchTextAndRun(binding.textview16.getText().toString());
			}
		});
		
		binding.quickTrendChip6.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				setSearchTextAndRun(binding.textview18.getText().toString());
			}
		});
	}
	
	private void setSearchTextAndRun(String query) {
		if (query == null) return;
		
		binding.edittext1.setText(query);
		binding.edittext1.setSelection(binding.edittext1.getText().length());
		
		lastSearchQuery = query;
		performSearch(query);
	}
	
	private void performSearch(
	final String query
	) {
		
		if (
		tmdbApi == null ||
		searchAdapter == null
		) {
			
			return;
		}
		
		
		if (
		query == null ||
		query.trim().isEmpty()
		) {
			
			loadDefaultSearchRows();
			
			return;
		}
		
		
		final String cleanQuery =
		query.trim();
		
		
		final int requestId =
		++searchContentRequestId;
		
		
		// ========================================================
		// SHOW RESULT SKELETON
		// ========================================================
		
		showSearchLoading(
		true
		);
		
		
		searchRows.clear();
		
		
		searchAdapter
		.notifyDataSetChanged();
		
		
		// ========================================================
		// SEARCH
		// ========================================================
		
		startYouTubeSearch(cleanQuery, requestId);
		
		searchMultiFuzzy(
		cleanQuery,
		new TmdbApiClient.Callback<ArrayList<Movie>>() {
			
			@Override
			public void onSuccess(
			ArrayList<Movie> results
			) {
				
				if (
				!isCurrentSearchRequest(
				requestId
				)
				) {
					
					return;
				}
				
				
				/*
			 * API request has completed.
			 *
			 * Skeleton must end whether results exist or not.
			 */
				if (
				results == null ||
				results.isEmpty()
				) {
					
					showSearchLoading(
					false
					);
					
					tmdbSearchDone = true;
					
					if (youtubeSearchRow != null) {
						// TMDb has nothing but YouTube does: show it.
						insertYouTubeSearchRow();
						searchAdapter.notifyDataSetChanged();
					} else if (youtubeSearchDone) {
						Toast.makeText(
						requireContext(),
						"No results found",
						Toast.LENGTH_SHORT
						).show();
					}
					// else: YouTube is still loading; it adds its row (or the toast) when it arrives.
					
					return;
				}
				
				
				ArrayList<Movie> movies =
				new ArrayList<>();
				
				
				ArrayList<Movie> tvShows =
				new ArrayList<>();
				
				
				ArrayList<Movie> people =
				new ArrayList<>();
				
				
				for (
				int i = 0;
				i < results.size();
				i++
				) {
					
					Movie item =
					results.get(i);
					
					
					if (
					item == null
					) {
						
						continue;
					}
					
					
					String type =
					item.getMediaType();
					
					
					if (
					"movie".equalsIgnoreCase(
					type
					)
					) {
						
						movies.add(
						item
						);
						
					} else if (
					"tv".equalsIgnoreCase(
					type
					)
					) {
						
						tvShows.add(
						item
						);
						
					} else if (
					"person".equalsIgnoreCase(
					type
					)
					) {
						
						people.add(
						item
						);
					}
				}
				
				
				if (
				!movies.isEmpty()
				) {
					
					searchRows.add(
					new GenreRow(
					"Movies",
					movies
					)
					);
				}
				
				
				if (
				!tvShows.isEmpty()
				) {
					
					searchRows.add(
					new GenreRow(
					"TV Shows",
					tvShows
					)
					);
				}
				
				
				if (
				!isKidsMode() && !people.isEmpty()
				) {
					
					searchRows.add(
					new GenreRow(
					"Artists & Actresses",
					people
					)
					);
				}
				
				tmdbSearchDone = true;
				insertYouTubeSearchRow();
				
				
				String trendTitle =
				pickBestSearchTrendTitle(
				cleanQuery,
				movies,
				tvShows,
				people
				);
				
				
				if (
				trendTitle != null &&
				!trendTitle.trim().isEmpty()
				) {
					
					logSearchToBackend(
					trendTitle
					);
				}
				
				
				searchAdapter
				.notifyDataSetChanged();
				
				
				binding.recyclerview1
				.requestLayout();
				
				
				showSearchLoading(
				false
				);
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				if (
				!isCurrentSearchRequest(
				requestId
				)
				) {
					
					return;
				}
				
				
				showSearchLoading(
				false
				);
				
				
				tmdbSearchDone = true;
				if (youtubeSearchRow != null && insertYouTubeSearchRow()) {
					searchAdapter.notifyDataSetChanged();
				}
				
				Toast.makeText(
				requireContext(),
				error,
				Toast.LENGTH_SHORT
				).show();
			}
		}
		);
	}
	
	private void startYouTubeSearch(
	final String cleanQuery,
	final int requestId
	) {
		
		youtubeSearchRow = null;
		tmdbSearchDone = false;
		youtubeSearchDone = false;
		
		// Never show unfiltered YouTube results on Kids profiles.
		if (!isAdded() || isKidsMode()) return;
		
		org.mayweb.streamix.youtube.YouTubeHomeLoader.search(
		requireContext(),
		cleanQuery,
		new org.mayweb.streamix.youtube.YouTubeHomeLoader.SearchCallback() {
			@Override
			public void onResult(java.util.List<Movie> videos) {
				if (
				!isAdded()
				|| binding == null
				|| searchAdapter == null
				|| !isCurrentSearchRequest(requestId)
				) {
					return;
				}
				
				youtubeSearchDone = true;
				
				if (videos == null || videos.isEmpty()) {
					// Nothing from YouTube. If TMDb also came back empty, say so.
					if (tmdbSearchDone && searchRows.isEmpty()) {
						Toast.makeText(
						requireContext(),
						"No results found",
						Toast.LENGTH_SHORT
						).show();
					}
					return;
				}
				
				youtubeSearchRow = new GenreRow("On YouTube", new ArrayList<Movie>(videos));
				
				// TMDb already finished: insert now. Otherwise TMDb inserts it.
				if (tmdbSearchDone && insertYouTubeSearchRow()) {
					searchAdapter.notifyDataSetChanged();
					binding.recyclerview1.requestLayout();
				}
			}
		}
		);
	}
	
	/** Puts the YouTube row above "Artists & Actresses" (or last if there is none). */
	private boolean insertYouTubeSearchRow() {
		if (youtubeSearchRow == null || searchRows.contains(youtubeSearchRow)) return false;
		
		int index = searchRows.size();
		for (int i = 0; i < searchRows.size(); i++) {
			GenreRow row = searchRows.get(i);
			if (row != null && "Artists & Actresses".equals(row.getRowTitle())) {
				index = i;
				break;
			}
		}
		searchRows.add(index, youtubeSearchRow);
		return true;
	}
	
	// ============================================================
	// FUZZY SEARCH: "Kole oso" must find "Koleoso"
	// ============================================================
	
	private static String letters(String value) {
		if (value == null) return "";
		return value.toLowerCase(Locale.US).replaceAll("[^\\p{L}\\p{N}]", "");
	}
	
	/** Original query first, then spelling variants (never more than 3). */
	private ArrayList<String> buildSearchVariants(String query) {
		ArrayList<String> variants = new ArrayList<>();
		String base = query == null ? "" : query.trim().replaceAll("\\s+", " ");
		if (base.isEmpty()) return variants;
		variants.add(base);
		
		// "Kole oso" -> "Koleoso", "Spider man" -> "Spiderman"
		if (base.indexOf(' ') > 0 && base.split(" ").length <= 3) {
			String joined = base.replace(" ", "");
			if (joined.length() >= 5 && !variants.contains(joined)) variants.add(joined);
		}
		
		// "Spider-Man" / "Spider.Man" -> "Spider Man"
		String spaced = base.replaceAll("[-_.:]+", " ").replaceAll("\\s+", " ").trim();
		if (!spaced.isEmpty() && !variants.contains(spaced)) variants.add(spaced);
		
		return variants.size() > 3 ? new ArrayList<>(variants.subList(0, 3)) : variants;
	}
	
	private int relevantCount(ArrayList<Movie> list, String normalizedQuery) {
		if (list == null || normalizedQuery.isEmpty()) return 0;
		int count = 0;
		for (Movie movie : list) {
			if (movie != null && letters(movie.getTitle()).contains(normalizedQuery)) count++;
		}
		return count;
	}
	
	/**
	 * Runs the TMDb search for the typed text AND its spelling variants, then
	 * merges the results (de-duplicated, most relevant list first).
	 */
	void searchMultiFuzzy(
	final String query,
	final TmdbApiClient.Callback<ArrayList<Movie>> callback
	) {
		final ArrayList<String> variants = buildSearchVariants(query);
		
		if (variants.size() <= 1) {
			tmdbApi.searchMulti(query, callback);
			return;
		}
		
		final Object lock = new Object();
		final ArrayList<ArrayList<Movie>> collected = new ArrayList<>();
		for (int i = 0; i < variants.size(); i++) collected.add(null);
		final int[] pending = new int[] { variants.size() };
		final String[] firstError = new String[] { null };
		final boolean[] anySuccess = new boolean[] { false };
		final String normalizedQuery = letters(query);
		
		for (int i = 0; i < variants.size(); i++) {
			final int index = i;
			
			tmdbApi.searchMulti(
			variants.get(i),
			new TmdbApiClient.Callback<ArrayList<Movie>>() {
				@Override
				public void onSuccess(ArrayList<Movie> result) {
					finishVariant(index, result, null);
				}
				
				@Override
				public void onError(String error) {
					finishVariant(index, null, error);
				}
				
				private void finishVariant(int variantIndex, ArrayList<Movie> result, String error) {
					ArrayList<ArrayList<Movie>> ordered = null;
					String failure = null;
					
					synchronized (lock) {
						if (result != null) {
							collected.set(variantIndex, result);
							anySuccess[0] = true;
						} else if (firstError[0] == null) {
							firstError[0] = error == null ? "Search failed" : error;
						}
						
						pending[0]--;
						if (pending[0] > 0) return;
						
						if (!anySuccess[0]) {
							failure = firstError[0];
						} else {
							ordered = new ArrayList<>(collected);
						}
					}
					
					if (failure != null) {
						callback.onError(failure);
						return;
					}
					
					// Most relevant list first; the typed text wins ties.
					int bestIndex = 0;
					int bestScore = -1;
					for (int j = 0; j < ordered.size(); j++) {
						int score = relevantCount(ordered.get(j), normalizedQuery);
						if (score > bestScore) {
							bestScore = score;
							bestIndex = j;
						}
					}
					
					ArrayList<Movie> merged = new ArrayList<>();
					HashSet<String> seen = new HashSet<>();
					
					ArrayList<Integer> order = new ArrayList<>();
					order.add(bestIndex);
					for (int j = 0; j < ordered.size(); j++) {
						if (j != bestIndex) order.add(j);
					}
					
					for (int position : order) {
						ArrayList<Movie> list = ordered.get(position);
						if (list == null) continue;
						for (Movie movie : list) {
							if (movie == null) continue;
							String key = movie.getMediaType() + ":" + movie.getTmdbId();
							if (seen.add(key)) merged.add(movie);
						}
					}
					
					callback.onSuccess(merged);
				}
			}
			);
		}
	}
	
	private boolean isCurrentSearchRequest(
	int requestId
	) {
		
		return
		requestId ==
		searchContentRequestId;
	}
	
	private void showSearchLoading(
	boolean loading
	) {
		
		/*
	 * If we already finished loading, a second
	 * false call should not start another fade animation.
	 *
	 * This happens because default Movies can finish first,
	 * then default TV finishes afterward.
	 */
		if (
		!loading &&
		!searchLoading
		) {
			
			return;
		}
		
		
		searchLoading =
		loading;
		
		
		if (
		binding == null
		) {
			
			return;
		}
		
		
		if (
		searchSkeletonContainer == null
		) {
			
			binding.recyclerview1
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.recyclerview1
			.setAlpha(
			1f
			);
			
			
			return;
		}
		
		
		// ========================================================
		// CANCEL PREVIOUS TRANSITIONS
		// ========================================================
		
		searchSkeletonContainer
		.animate()
		.cancel();
		
		
		binding.recyclerview1
		.animate()
		.cancel();
		
		
		// ========================================================
		// SHOW LOADING
		// ========================================================
		
		if (loading) {
			
			binding.recyclerview1
			.setVisibility(
			View.INVISIBLE
			);
			
			
			binding.recyclerview1
			.setAlpha(
			0f
			);
			
			
			searchSkeletonContainer
			.setVisibility(
			View.VISIBLE
			);
			
			
			searchSkeletonContainer
			.setAlpha(
			1f
			);
			
			
			return;
		}
		
		
		// ========================================================
		// SHOW REAL SEARCH CONTENT
		// ========================================================
		
		binding.recyclerview1
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.recyclerview1
		.setAlpha(
		0f
		);
		
		
		binding.recyclerview1
		.animate()
		.alpha(
		1f
		)
		.setDuration(
		200L
		)
		.start();
		
		
		// ========================================================
		// REMOVE INITIAL SKELETON
		// ========================================================
		
		searchSkeletonContainer
		.animate()
		.alpha(
		0f
		)
		.setDuration(
		150L
		)
		.withEndAction(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				binding == null ||
				searchSkeletonContainer == null
				) {
					
					return;
				}
				
				
				if (
				searchLoading
				) {
					
					return;
				}
				
				
				searchSkeletonContainer
				.setVisibility(
				View.GONE
				);
				
				
				searchSkeletonContainer
				.setAlpha(
				1f
				);
			}
		}
		)
		.start();
	}
	
	private void setupSearchScrollShimmerPerformance() {
		
		if (
		binding == null ||
		binding.vscrollSearch == null
		) {
			
			return;
		}
		
		
		binding.vscrollSearch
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
				
				
				if (
				searchResumeShimmerRunnable != null
				) {
					
					view.removeCallbacks(
					searchResumeShimmerRunnable
					);
					
					
					view.postDelayed(
					searchResumeShimmerRunnable,
					120L
					);
				}
			}
		}
		);
	}
	
	private void setupTvSearchFocusStyle() {
		if (binding == null) return;
		
		binding.searchInputCard.setOnFocusChangeListener(new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(View v, boolean hasFocus) {
				binding.searchInputCard.setSelected(hasFocus);
			}
		});
		
		binding.edittext1.setOnFocusChangeListener(new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(View v, boolean hasFocus) {
				binding.searchInputCard.setSelected(hasFocus);
			}
		});
	}
	
	private ArrayList<String> getFallbackTrendingSearches() {
		ArrayList<String> list = new ArrayList<>();
		if (isKidsMode()) {
			list.add("Animation");
			list.add("Family");
			list.add("Adventure");
			list.add("Comedy");
			list.add("Cartoons");
			list.add("Kids Movies");
		} else {
			list.add("Avatar"); list.add("Wednesday"); list.add("The Boys");
			list.add("Silo"); list.add("Obsession"); list.add("Mushoku Tensei");
		}
		return list;
	}
	
	private void loadTrendingSearchesFromBackend() {
		if (accountApi == null) {
			return;
		}
		
		accountApi.getTrendingSearches(new StreamixAccountApiClient.Callback<ArrayList<String>>() {
			@Override
			public void onSuccess(ArrayList<String> result) {
				if (result != null && !result.isEmpty()) {
					bindTrendingSearches(result);
				}
			}
			
			@Override
			public void onError(String error) {
				bindTrendingSearches(getFallbackTrendingSearches());
			}
		});
	}
	
	private void bindTrendingSearches(ArrayList<String> trends) {
		if (trends == null) {
			trends = getFallbackTrendingSearches();
		}
		
		setTrendChip(binding.quickTrendChip1, binding.textview8, trends, 0);
		setTrendChip(binding.quickTrendChip2, binding.textview10, trends, 1);
		setTrendChip(binding.quickTrendChip3, binding.textview12, trends, 2);
		setTrendChip(binding.quickTrendChip4, binding.textview14, trends, 3);
		setTrendChip(binding.quickTrendChip5, binding.textview16, trends, 4);
		setTrendChip(binding.quickTrendChip6, binding.textview18, trends, 5);
	}
	
	private void setTrendChip(View chip, TextView label, ArrayList<String> trends, int index) {
		if (chip == null || label == null) {
			return;
		}
		
		if (trends != null && trends.size() > index) {
			String text = trends.get(index);
			
			if (text != null && !text.trim().isEmpty()) {
				label.setText(text.trim());
				chip.setVisibility(View.VISIBLE);
				return;
			}
		}
		
		chip.setVisibility(View.GONE);
	}
	
	private void logSearchToBackend(String query) {
		if (accountApi == null) {
			return;
		}
		
		if (query == null || query.trim().length() < 2) {
			return;
		}
		
		query = query.trim();
		
		if (query.equalsIgnoreCase(lastLoggedSearchQuery)) {
			return;
		}
		
		lastLoggedSearchQuery = query;
		
		accountApi.logSearchQuery(query, new StreamixAccountApiClient.Callback<Boolean>() {
			@Override
			public void onSuccess(Boolean result) {
			}
			
			@Override
			public void onError(String error) {
			}
		});
	}
	
	private String pickBestSearchTrendTitle(String query, ArrayList<Movie> movies, ArrayList<Movie> tvShows, ArrayList<Movie> people) {
		if (movies != null && !movies.isEmpty()) {
			Movie movie = movies.get(0);
			
			if (movie != null && movie.getTitle() != null && !movie.getTitle().trim().isEmpty()) {
				return movie.getTitle().trim();
			}
		}
		
		if (tvShows != null && !tvShows.isEmpty()) {
			Movie show = tvShows.get(0);
			
			if (show != null && show.getTitle() != null && !show.getTitle().trim().isEmpty()) {
				return show.getTitle().trim();
			}
		}
		
		if (people != null && !people.isEmpty()) {
			Movie person = people.get(0);
			
			if (person != null && person.getTitle() != null && !person.getTitle().trim().isEmpty()) {
				return person.getTitle().trim();
			}
		}
		
		if (query != null) {
			return query.trim();
		}
		
		return "";
		
	}
	
	
	public void _executeSearch(final String _query) {
		if (!binding.edittext1.getText().toString().trim().isEmpty()) {
			if (_query.length() < 2) {
				lastSearchQuery = "";
				loadDefaultSearchRows();
				return;
			}
			
			if (_query.equalsIgnoreCase(lastSearchQuery)) {
				return;
			}
			
			lastSearchQuery = _query;
			performSearch(_query);
		} else {
			
		}
	}
	

	@Override
	public void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		TvSearchView.onVoice(getView(), requestCode, data);
	}
}
