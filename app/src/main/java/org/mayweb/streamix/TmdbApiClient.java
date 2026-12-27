package org.mayweb.streamix;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.IOException;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TmdbApiClient {
	
	private final Context context;
	private final TmdbCache cache;
	private final ExecutorService executor;
	private final Handler mainHandler;
	private volatile boolean shutdownRequested = false;
	
	private static final int CONNECT_TIMEOUT = 15000;
	private static final int READ_TIMEOUT = 20000;
	
	// IMPORTANT:
	// Do not use localhost on Android.
	// Use your PC IP address while testing locally.
	private static final String STREAMIX_API_BASE_URL =
	ApiConfig.getStreamixApiBaseUrl();
	
	public TmdbApiClient(Context context) {
		this.context = context.getApplicationContext();
		this.cache = new TmdbCache(context);
		this.executor = Executors.newSingleThreadExecutor();
		this.mainHandler = new Handler(Looper.getMainLooper());
	}
	
	public interface Callback<T> {
		void onSuccess(T result);
		void onError(String error);
	}


	public static final class DiscoverQuery {
		public String mediaType = "movie";
		public int page = 1;
		public String sortBy = "popularity";
		public String genreIds = "";
		public String genreMode = "or";
		public String releaseDateFrom = "";
		public String releaseDateTo = "";
		public int releaseYearFrom = 0;
		public int releaseYearTo = 0;
		public double voteAverageGte = -1d;
		public double voteAverageLte = -1d;
		public String language = "";
		public String country = "";
		public Boolean includeAdult = null;
		public String originalLanguage = "";
		public String withKeywords = "";
		public String withoutGenres = "";

		public DiscoverQuery copy() {
			DiscoverQuery q = new DiscoverQuery();
			q.mediaType = mediaType;
			q.page = page;
			q.sortBy = sortBy;
			q.genreIds = genreIds;
			q.genreMode = genreMode;
			q.releaseDateFrom = releaseDateFrom;
			q.releaseDateTo = releaseDateTo;
			q.releaseYearFrom = releaseYearFrom;
			q.releaseYearTo = releaseYearTo;
			q.voteAverageGte = voteAverageGte;
			q.voteAverageLte = voteAverageLte;
			q.language = language;
			q.country = country;
			q.includeAdult = includeAdult;
			q.originalLanguage = originalLanguage;
			q.withKeywords = withKeywords;
			q.withoutGenres = withoutGenres;
			return q;
		}
	}

	public static final class DiscoverResult {
		public int page = 1;
		public int totalPages = 1;
		public int totalResults = 0;
		public final ArrayList<Movie> results = new ArrayList<>();
	}

	public static final class GenreOption {
		public final int id;
		public final String name;

		public GenreOption(int id, String name) {
			this.id = id;
			this.name = name == null ? "" : name.trim();
		}
	}

	public static final class GenreCatalog {
		public final ArrayList<GenreOption> movie = new ArrayList<>();
		public final ArrayList<GenreOption> tv = new ArrayList<>();

		public ArrayList<GenreOption> forMediaType(String mediaType) {
			return "tv".equalsIgnoreCase(mediaType) ? tv : movie;
		}
	}
	
	private interface Parser<T> {
		T parse(String json) throws Exception;
	}
	
	public void getHomeRows(final Callback<ArrayList<GenreRow>> callback) {
		final ArrayList<GenreRow> rows = new ArrayList<>();
		
		getTrendingAll(new Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> trending) {
				if (trending != null && !trending.isEmpty()) {
					rows.add(new GenreRow("Trending Now", trending));
				}
				
				getPopularMovies(new Callback<ArrayList<Movie>>() {
					@Override
					public void onSuccess(ArrayList<Movie> popularMovies) {
						if (popularMovies != null && !popularMovies.isEmpty()) {
							rows.add(new GenreRow("Popular Movies", popularMovies));
						}
						
						getPopularTv(new Callback<ArrayList<Movie>>() {
							@Override
							public void onSuccess(ArrayList<Movie> popularTv) {
								if (popularTv != null && !popularTv.isEmpty()) {
									rows.add(new GenreRow("Popular TV Series", popularTv));
								}
								
								callback.onSuccess(rows);
							}
							
							@Override
							public void onError(String error) {
								callback.onSuccess(rows);
							}
						});
					}
					
					@Override
					public void onError(String error) {
						callback.onSuccess(rows);
					}
				});
			}
			
			@Override
			public void onError(String error) {
				callback.onError(error);
			}
		});
	}
	
	/**
	 * Trending list for the profile chooser hero.
	 *
	 * This is deliberately PUBLIC: it sends no profile/token headers and is not blocked by a
	 * PIN-locked "selected profile". The chooser is where a profile gets selected, so the
	 * decorative hero must never depend on one.
	 */
	public void getPublicTrendingAll(Callback<ArrayList<Movie>> callback) {
		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		params.put("category", "trending_all");
		params.put("page", "1");

		requestJson(
		"hero_trending_all_page_1",
		"browse/category",
		params,
		TmdbCache.ONE_DAY,
		new Parser<ArrayList<Movie>>() {
			@Override
			public ArrayList<Movie> parse(String json) throws Exception {
				return parseMediaList(json);
			}
		},
		callback,
		true
		);
	}

	public void getTrendingAll(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("trending_all", 1, callback);
	}
	
	public void getTrendingMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("trending_movies", 1, callback);
	}
	
	public void getPopularMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("popular_movies", 1, callback);
	}
	
	public void getNowPlayingMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("now_playing_movies", 1, callback);
	}
	
	public void getUpcomingMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("upcoming_movies", 1, callback);
	}
	
	public void getTopRatedMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("top_rated_movies", 1, callback);
	}
	
	public void getPopularTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("popular_tv", 1, callback);
	}
	
	public void getTrendingTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("trending_tv", 1, callback);
	}
	
	public void getTopRatedTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("top_rated_tv", 1, callback);
	}
	
	public void getOnTheAirTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("airing_today_tv", 1, callback);
	}
	
	public void getAiringTodayTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("airing_today_tv", 1, callback);
	}
	
	public void getActionMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("movie_action", 1, callback);
	}
	
	public void getComedyMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("movie_comedy", 1, callback);
	}
	
	public void getHorrorMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("movie_horror", 1, callback);
	}
	
	public void getSciFiMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("movie_scifi", 1, callback);
	}
	
	public void getAnimationMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("movie_animation", 1, callback);
	}
	
	public void getDramaTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("tv_drama", 1, callback);
	}
	
	public void getComedyTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("tv_comedy", 1, callback);
	}
	
	public void getCrimeTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("tv_crime", 1, callback);
	}
	
	public void getAnimationTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("cartoon_tv", 1, callback);
	}
	
	public void getSciFiFantasyTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("tv_scifi", 1, callback);
	}
	
	public void getActionAdventureTv(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("tv_action_adventure", 1, callback);
	}
	
	public void getNigeriaMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("nigeria_movies", 1, callback);
	}
	
	public void getNigeriaTvShows(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("nigeria_tv", 1, callback);
	}
	
	public void getCartoonMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("cartoon_movies", 1, callback);
	}
	
	public void getCartoonTvShows(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("cartoon_tv", 1, callback);
	}
	
	public void getCrimeMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("crime_movies", 1, callback);
	}
	
	public void getCrimeTvShows(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("crime_tv", 1, callback);
	}
	
	public void getMatureThrillerMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("crime_movies", 1, callback);
	}
	
	public void getRomanceMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("romance_movies", 1, callback);
	}
	
	public void getRomanticDramaMovies(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("romance_movies", 1, callback);
	}
	
	public void getRomanticTvShows(Callback<ArrayList<Movie>> callback) {
		getPagedCategory("tv_drama", 1, callback);
	}
	
	public void searchMulti(String query, Callback<ArrayList<Movie>> callback) {
		if (query == null || query.trim().isEmpty()) {
			callback.onSuccess(new ArrayList<Movie>());
			return;
		}
		
		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		params.put("q", query.trim());
		params.put("page", "1");
		
		String cacheKey = "backend_search_" + query.toLowerCase().trim();
		
		requestList(
		cacheKey,
		"search",
		params,
		TmdbCache.TEN_MINUTES,
		callback
		);
	}
	
	public void getPagedCategory(String categoryKey, int page, Callback<ArrayList<Movie>> callback) {
		if (categoryKey == null || categoryKey.trim().isEmpty()) {
			categoryKey = "trending_movies";
		}
		
		if (page < 1) {
			page = 1;
		}
		
		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		params.put("category", categoryKey);
		params.put("page", String.valueOf(page));
		
		String cacheKey = "backend_category_" + categoryKey + "_page_" + page;
		
		requestList(
		cacheKey,
		"browse/category",
		params,
		TmdbCache.ONE_DAY,
		callback
		);
	}
	
	public void getPagedCountry(String mediaType, String countryCode, int page, Callback<ArrayList<Movie>> callback) {
		if (page < 1) {
			page = 1;
		}
		
		if (mediaType == null || mediaType.trim().isEmpty()) {
			mediaType = "movie";
		}
		
		if (countryCode == null || countryCode.trim().isEmpty()) {
			countryCode = "US";
		}
		
		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		params.put("category", "country_filter");
		params.put("media_type", mediaType);
		params.put("country", countryCode);
		params.put("page", String.valueOf(page));
		
		String cacheKey = "backend_country_" + mediaType + "_" + countryCode + "_page_" + page;
		
		requestList(
		cacheKey,
		"browse/category",
		params,
		TmdbCache.ONE_DAY,
		callback
		);
	}
	

	public void getDiscover(final DiscoverQuery sourceQuery, Callback<DiscoverResult> callback) {
		final DiscoverQuery query = sourceQuery != null ? sourceQuery.copy() : new DiscoverQuery();

		if (!"tv".equalsIgnoreCase(query.mediaType)) {
			query.mediaType = "movie";
		} else {
			query.mediaType = "tv";
		}

		if (query.page < 1) query.page = 1;

		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		params.put("media_type", query.mediaType);
		params.put("page", String.valueOf(query.page));
		params.put("sort_by", cleanQueryValue(query.sortBy).isEmpty() ? "popularity" : cleanQueryValue(query.sortBy));
		putIfPresent(params, "genre_ids", query.genreIds);
		putIfPresent(params, "genre_mode", query.genreMode);
		putIfPresent(params, "release_date_from", query.releaseDateFrom);
		putIfPresent(params, "release_date_to", query.releaseDateTo);
		if (query.releaseYearFrom > 0) params.put("release_year_from", String.valueOf(query.releaseYearFrom));
		if (query.releaseYearTo > 0) params.put("release_year_to", String.valueOf(query.releaseYearTo));
		if (query.voteAverageGte >= 0d) params.put("vote_average_gte", trimDouble(query.voteAverageGte));
		if (query.voteAverageLte >= 0d) params.put("vote_average_lte", trimDouble(query.voteAverageLte));
		putIfPresent(params, "language", query.language);
		putIfPresent(params, "country", query.country);
		if (query.includeAdult != null) params.put("include_adult", query.includeAdult.booleanValue() ? "true" : "false");
		putIfPresent(params, "original_language", query.originalLanguage);
		putIfPresent(params, "with_keywords", query.withKeywords);
		putIfPresent(params, "without_genres", query.withoutGenres);

		StringBuilder keyBuilder = new StringBuilder("backend_discover_v1");
		for (Map.Entry<String, String> entry : params.entrySet()) {
			keyBuilder.append("_").append(entry.getKey()).append("_").append(entry.getValue());
		}

		String cacheKey = "backend_discover_v1_" + Integer.toHexString(keyBuilder.toString().hashCode());

		requestJson(
			cacheKey,
			"browse/discover",
			params,
			TmdbCache.TEN_MINUTES,
			new Parser<DiscoverResult>() {
				@Override
				public DiscoverResult parse(String json) throws Exception {
					return parseDiscoverResult(json);
				}
			},
			callback
		);
	}

	public void getGenres(String mediaType, Callback<GenreCatalog> callback) {
		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		String normalized = cleanQueryValue(mediaType).toLowerCase(java.util.Locale.US);
		if ("movie".equals(normalized) || "tv".equals(normalized)) {
			params.put("media_type", normalized);
		}

		String cacheKey = normalized.isEmpty()
			? "backend_genres_v1_all"
			: "backend_genres_v1_" + normalized;

		requestJson(
			cacheKey,
			"browse/genres",
			params,
			TmdbCache.ONE_DAY,
			new Parser<GenreCatalog>() {
				@Override
				public GenreCatalog parse(String json) throws Exception {
					return parseGenreCatalog(json);
				}
			},
			callback
		);
	}

	private DiscoverResult parseDiscoverResult(String json) throws Exception {
		JSONObject root = new JSONObject(json);
		JSONObject envelope = root.optJSONObject("data");
		JSONObject source = envelope != null ? envelope : root;

		DiscoverResult result = new DiscoverResult();
		result.page = source.optInt("page", root.optInt("page", 1));
		result.totalPages = source.optInt("total_pages", root.optInt("total_pages", 1));
		result.totalResults = source.optInt("total_results", root.optInt("total_results", 0));

		JSONArray array = source.optJSONArray("results");
		if (array == null) array = root.optJSONArray("results");

		if (array != null) {
			for (int i = 0; i < array.length(); i++) {
				JSONObject item = array.optJSONObject(i);
				if (item == null) continue;
				Movie movie = parseMediaItem(item);
				if (movie != null) result.results.add(movie);
			}
		}

		if (result.totalResults <= 0 && !result.results.isEmpty()) {
			result.totalResults = result.results.size();
		}
		if (result.totalPages < result.page) result.totalPages = result.page;

		return result;
	}

	private GenreCatalog parseGenreCatalog(String json) throws Exception {
		JSONObject root = new JSONObject(json);
		JSONObject source = root.optJSONObject("data");
		if (source == null) source = root;

		GenreCatalog catalog = new GenreCatalog();
		parseGenreArray(source.optJSONArray("movie"), catalog.movie);
		parseGenreArray(source.optJSONArray("tv"), catalog.tv);

		if (catalog.movie.isEmpty() && catalog.tv.isEmpty()) {
			JSONArray genres = source.optJSONArray("genres");
			String type = cleanQueryValue(source.optString("media_type", ""));
			if ("tv".equalsIgnoreCase(type)) {
				parseGenreArray(genres, catalog.tv);
			} else {
				parseGenreArray(genres, catalog.movie);
			}
		}

		return catalog;
	}

	private void parseGenreArray(JSONArray array, ArrayList<GenreOption> output) {
		if (array == null || output == null) return;
		for (int i = 0; i < array.length(); i++) {
			JSONObject item = array.optJSONObject(i);
			if (item == null) continue;
			int id = item.optInt("id", 0);
			String name = cleanQueryValue(item.optString("name", ""));
			if (id > 0 && !name.isEmpty()) {
				output.add(new GenreOption(id, name));
			}
		}
	}

	private void putIfPresent(LinkedHashMap<String, String> params, String key, String value) {
		String clean = cleanQueryValue(value);
		if (!clean.isEmpty()) params.put(key, clean);
	}

	private String cleanQueryValue(String value) {
		if (value == null) return "";
		String clean = value.trim();
		return "null".equalsIgnoreCase(clean) ? "" : clean;
	}

	private String trimDouble(double value) {
		if (Math.rint(value) == value) return String.valueOf((int) value);
		return String.format(java.util.Locale.US, "%.1f", value);
	}

	public void getMediaDetails(int mediaId, String mediaType, Callback<MediaDetails> callback) {
		if (mediaId <= 0) {
			callback.onError("Invalid media id");
			return;
		}
		
		if (mediaType == null || mediaType.trim().isEmpty()) {
			mediaType = "movie";
		}
		
		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		params.put("media_type", mediaType);
		params.put("tmdb_id", String.valueOf(mediaId));
		
		String cacheKey =
		"backend_details_v4_" +
		mediaType +
		"_" +
		mediaId;
		
		requestJson(
		cacheKey,
		"media/details",
		params,
		TmdbCache.ONE_DAY,
		new Parser<MediaDetails>() {
			@Override
			public MediaDetails parse(String json) throws Exception {
				return parseMediaDetails(json);
			}
		},
		callback
		);
	}
	

	public void getPersonDetails(
	int personId,
	Callback<PersonDetails> callback
	) {
		if (personId <= 0) {
			callback.onError("Invalid person id");
			return;
		}

		LinkedHashMap<String, String> params = new LinkedHashMap<>();

		requestJson(
		"backend_person_" + personId,
		"browse/person/" + personId,
		params,
		TmdbCache.ONE_DAY,
		new Parser<PersonDetails>() {
			@Override
			public PersonDetails parse(String json) throws Exception {
				return parsePersonDetails(json);
			}
		},
		callback
		);
	}

	public void getPersonCredits(
	int personId,
	Callback<ArrayList<PersonCredit>> callback
	) {
		if (personId <= 0) {
			callback.onError("Invalid person id");
			return;
		}

		LinkedHashMap<String, String> params = new LinkedHashMap<>();

		requestJson(
		"backend_person_credits_" + personId,
		"browse/person/" + personId + "/credits",
		params,
		TmdbCache.ONE_DAY,
		new Parser<ArrayList<PersonCredit>>() {
			@Override
			public ArrayList<PersonCredit> parse(String json) throws Exception {
				return parsePersonCredits(json);
			}
		},
		callback
		);
	}

	public void getTvSeason(
	int mediaId,
	int seasonNumber,
	Callback<SeasonDetails> callback
	) {
		if (mediaId <= 0) {
			callback.onError("Invalid media id");
			return;
		}
		
		/*
* Season 0 is valid.
* TMDb uses it for Specials.
*/		
		if (seasonNumber < 0) {
			callback.onError("Invalid season number");
			return;
		}
		
		LinkedHashMap<String, String> params =
		new LinkedHashMap<>();
		
		params.put("media_type", "tv");
		params.put(
		"tmdb_id",
		String.valueOf(mediaId)
		);
		params.put(
		"season_number",
		String.valueOf(seasonNumber)
		);
		
		/*
* Android cache is separate from backend cache.
* This prevents another HTTP request when the user
* switches back to a season already opened.
*/		
		String cacheKey =
		"backend_tv_season_"
		+ mediaId
		+ "_"
		+ seasonNumber;
		
		requestJson(
		cacheKey,
		"media/season",
		params,
		TmdbCache.ONE_DAY,
		new Parser<SeasonDetails>() {
			@Override
			public SeasonDetails parse(
			String json
			) throws Exception {
				
				return parseSeasonDetails(
				json
				);
			}
		},
		callback
		);
	}
	
	private void requestList(
	final String cacheKey,
	final String endpoint,
	final LinkedHashMap<String, String> params,
	final long cacheAge,
	final Callback<ArrayList<Movie>> callback
	) {
		requestJson(cacheKey, endpoint, params, cacheAge, new Parser<ArrayList<Movie>>() {
			@Override
			public ArrayList<Movie> parse(String json) throws Exception {
				return parseMediaList(json);
			}
		}, callback);
	}
	
	private <T> void requestJson(
	final String cacheKey,
	final String endpoint,
	final LinkedHashMap<String, String> params,
	final long cacheAge,
	final Parser<T> parser,
	final Callback<T> callback
	) {
		requestJson(cacheKey, endpoint, params, cacheAge, parser, callback, false);
	}

	private static boolean isEmptyResult(Object value) {
		return value instanceof java.util.Collection
			&& ((java.util.Collection<?>) value).isEmpty();
	}

	private <T> void requestJson(
	final String cacheKey,
	final String endpoint,
	final LinkedHashMap<String, String> params,
	final long cacheAge,
	final Parser<T> parser,
	final Callback<T> callback,
	final boolean publicRequest
	) {
		if (shutdownRequested || executor.isShutdown() || executor.isTerminated()) {
			return;
		}

		try {
			executor.execute(new Runnable() {
				@Override
				public void run() {
					if (shutdownRequested) {
						return;
					}

					final String scopedCacheKey = publicRequest
						? "public_" + cacheKey
						: profileScopedCacheKey(cacheKey);

					int selectedProfileId = StreamixSession.getSelectedProfileId(context);
					if (
						!publicRequest
						&& StreamixSession.isLoggedIn(context)
						&& selectedProfileId > 0
						&& StreamixSession.isSelectedProfilePinProtected(context)
						&& !StreamixProfileAccess.hasActiveToken(selectedProfileId)
					) {
						postIfActive(new Runnable() {
							@Override
							public void run() {
								callback.onError("PROFILE_LOCKED: Unlock this profile to continue.");
							}
						});
						return;
					}

					try {
						String cached = cache.get(scopedCacheKey, cacheAge);

						if (cached != null && !cached.trim().isEmpty()) {
							final T cachedResult = parser.parse(cached);

							if (!isEmptyResult(cachedResult)) {
								postIfActive(new Runnable() {
									@Override
									public void run() {
										callback.onSuccess(cachedResult);
									}
								});

								return;
							}
							/* An empty cached list is a poisoned cache: fall through to the network. */
						}

						String url = buildBackendUrl(endpoint, params);
						String json = request(url, publicRequest);

						if (shutdownRequested) {
							return;
						}

						final T result = parser.parse(json);

						if (!isEmptyResult(result)) {
							cache.save(scopedCacheKey, json);
						}

						postIfActive(new Runnable() {
							@Override
							public void run() {
								callback.onSuccess(result);
							}
						});

					} catch (final Exception e) {
						if (shutdownRequested) {
							return;
						}

						if (!isSecurityOrPolicyError(e)) {
							try {
								String stale = cache.getAny(scopedCacheKey);

								if (stale != null && !stale.trim().isEmpty()) {
									final T staleResult = parser.parse(stale);

									postIfActive(new Runnable() {
										@Override
										public void run() {
											callback.onSuccess(staleResult);
										}
									});

									return;
								}
							} catch (Exception ignored) {
							}
						}

						postIfActive(new Runnable() {
							@Override
							public void run() {
								callback.onError(cleanError(e));
							}
						});
					}
				}
			});
		} catch (java.util.concurrent.RejectedExecutionException ignored) {
			/*
			 * A lifecycle shutdown can race with a late request submission.
			 * Once this client is shutting down, silently drop that stale request.
			 */
		}
	}

	private void postIfActive(final Runnable runnable) {
		if (runnable == null || shutdownRequested) {
			return;
		}

		mainHandler.post(new Runnable() {
			@Override
			public void run() {
				if (!shutdownRequested) {
					runnable.run();
				}
			}
		});
	}
	
	private String request(String urlString) throws Exception {
		return request(urlString, false);
	}

	private String request(String urlString, boolean publicRequest) throws Exception {
		HttpURLConnection connection = null;
		
		try {
			URL url = new URL(urlString);
			connection = (HttpURLConnection) url.openConnection();
			
			connection.setRequestMethod("GET");
			connection.setConnectTimeout(CONNECT_TIMEOUT);
			connection.setReadTimeout(READ_TIMEOUT);
			connection.setUseCaches(false);
			connection.setRequestProperty("Accept", "application/json");

			if (!publicRequest) {
				applyOptionalProfileContext(connection);
			}
			
			int responseCode = connection.getResponseCode();
			
			InputStream inputStream;
			
			if (responseCode >= 200 && responseCode < 300) {
				inputStream = connection.getInputStream();
			} else {
				inputStream = connection.getErrorStream();
			}
			
			String body = readStream(inputStream);
			
			if (responseCode < 200 || responseCode >= 300) {
				String backendMessage = extractBackendMessage(body);
				String backendCode = extractBackendCode(body);

				String combined = backendCode;
				if (combined == null) combined = "";
				combined = combined.trim();

				if (!backendMessage.trim().isEmpty()) {
					combined = combined.isEmpty()
						? backendMessage.trim()
						: combined + ": " + backendMessage.trim();
				}

				if (!combined.isEmpty()) {
					throw new IOException(combined);
				}
				
				throw new IOException("HTTP " + responseCode + ": " + body);
			}
			
			JSONObject root = new JSONObject(body);
			
			if (root.has("status") && !root.optBoolean("status", true)) {
				String message = root.optString("message", "Request failed");
				String code = root.optString("code", "").trim();
				throw new IOException(code.isEmpty() ? message : code + ": " + message);
			}
			
			return body;
			
		} finally {
			if (connection != null) {
				connection.disconnect();
			}
		}
	}
	

	private void applyOptionalProfileContext(HttpURLConnection connection) {
		if (connection == null) {
			return;
		}

		String accountToken = StreamixSession.getToken(context);
		if (accountToken != null && !accountToken.trim().isEmpty()) {
			String bearer = "Bearer " + accountToken.trim();
			connection.setRequestProperty("Authorization", bearer);
			connection.setRequestProperty("X-Streamix-Authorization", bearer);
		}

		int profileId = StreamixSession.getSelectedProfileId(context);
		if (profileId > 0) {
			connection.setRequestProperty(
				"X-Streamix-Profile-Id",
				String.valueOf(profileId)
			);

			String profileToken = StreamixProfileAccess.getToken(profileId);
			if (profileToken != null && !profileToken.trim().isEmpty()) {
				connection.setRequestProperty(
					"X-Streamix-Profile-Token",
					profileToken.trim()
				);
			}
		}
	}

	private String profileScopedCacheKey(String rawKey) {
		String base = rawKey != null ? rawKey : "streamix";
		int userId = StreamixSession.getUserId(context);
		int profileId = StreamixSession.getSelectedProfileId(context);

		if (userId <= 0 || profileId <= 0) {
			return "public_" + base;
		}

		String maturity = StreamixSession.getSelectedProfileMaturityRating(context);
		if (maturity == null) maturity = "";

		return "profile_"
			+ userId
			+ "_"
			+ profileId
			+ "_kids_"
			+ (StreamixSession.isSelectedProfileKids(context) ? "1" : "0")
			+ "_m_"
			+ Integer.toHexString(maturity.trim().toUpperCase(java.util.Locale.US).hashCode())
			+ "_"
			+ base;
	}

	private boolean isSecurityOrPolicyError(Exception error) {
		String message = error != null && error.getMessage() != null
			? error.getMessage().trim().toUpperCase(java.util.Locale.US)
			: "";

		return message.startsWith("PROFILE_")
			|| message.startsWith("KIDS_")
			|| message.startsWith("AUTH_")
			|| message.startsWith("HTTP 401")
			|| message.startsWith("HTTP 403")
			|| message.startsWith("HTTP 409")
			|| message.startsWith("HTTP 422");
	}

	private String readStream(InputStream inputStream) throws Exception {
		if (inputStream == null) {
			return "";
		}
		
		BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
		StringBuilder builder = new StringBuilder();
		
		String line;
		
		while ((line = reader.readLine()) != null) {
			builder.append(line);
		}
		
		reader.close();
		
		return builder.toString();
	}
	
	private String buildBackendUrl(String endpoint, LinkedHashMap<String, String> params) {
		StringBuilder builder = new StringBuilder();
		
		builder.append(STREAMIX_API_BASE_URL);
		
		if (!STREAMIX_API_BASE_URL.endsWith("/")) {
			builder.append("/");
		}
		
		builder.append(endpoint);
		
		if (params != null && !params.isEmpty()) {
			builder.append("?");
			
			boolean first = true;
			
			for (Map.Entry<String, String> entry : params.entrySet()) {
				String key = entry.getKey();
				String value = entry.getValue();
				
				if (value == null || value.trim().isEmpty()) {
					continue;
				}
				
				if (!first) {
					builder.append("&");
				}
				
				try {
					builder.append(URLEncoder.encode(key, "UTF-8"));
					builder.append("=");
					builder.append(URLEncoder.encode(value, "UTF-8"));
				} catch (Exception ignored) {
				}
				
				first = false;
			}
		}
		
		return builder.toString();
	}
	

	private PersonDetails parsePersonDetails(String json) throws Exception {
		JSONObject root = new JSONObject(json);
		JSONObject object = root.optJSONObject("person");

		if (object == null) {
			object = root.optJSONObject("data");
		}

		if (object == null) {
			object = root;
		}

		PersonDetails person = new PersonDetails();
		person.personId = object.optInt("person_id", object.optInt("id", 0));
		person.name = object.optString("name", "");
		person.biography = object.optString("biography", "");
		person.birthday = object.optString("birthday", "");
		person.deathday = object.optString("deathday", "");
		person.placeOfBirth = object.optString("place_of_birth", "");
		person.knownForDepartment = object.optString("known_for_department", "");
		person.gender = object.optInt("gender", 0);
		person.popularity = object.optDouble("popularity", 0);
		person.profileUrl = object.optString("profile_url", "");

		if (person.profileUrl.trim().isEmpty()) {
			String profilePath = object.optString("profile_path", "");
			if (!profilePath.trim().isEmpty()) {
				person.profileUrl = ApiConfig.buildProfileUrl(profilePath);
			}
		}

		JSONArray aliases = object.optJSONArray("also_known_as");
		if (aliases != null) {
			for (int i = 0; i < aliases.length(); i++) {
				String alias = aliases.optString(i, "").trim();
				if (!alias.isEmpty()) person.alsoKnownAs.add(alias);
			}
		}

		return person;
	}

	private ArrayList<PersonCredit> parsePersonCredits(String json) throws Exception {
		ArrayList<PersonCredit> credits = new ArrayList<>();
		JSONObject root = new JSONObject(json);
		JSONArray results = root.optJSONArray("results");

		if (results == null) {
			JSONObject data = root.optJSONObject("data");
			if (data != null) results = data.optJSONArray("results");
		}

		if (results == null) return credits;

		for (int i = 0; i < results.length(); i++) {
			JSONObject item = results.optJSONObject(i);
			if (item == null) continue;

			PersonCredit credit = new PersonCredit();
			credit.tmdbId = item.optInt("tmdb_id", item.optInt("id", 0));
			credit.mediaType = item.optString("media_type", "movie");
			credit.title = item.optString("title", item.optString("name", ""));
			credit.character = item.optString("character", "");
			credit.job = item.optString("job", "");
			credit.posterUrl = item.optString("poster_url", "");
			credit.backdropUrl = item.optString("backdrop_url", "");
			credit.releaseDate = item.optString("release_date", item.optString("first_air_date", ""));
			credit.rating = item.optDouble("rating", item.optDouble("vote_average", 0));
			credit.popularity = item.optDouble("popularity", 0);

			if (credit.tmdbId > 0 && !credit.title.trim().isEmpty()) {
				credits.add(credit);
			}
		}

		return credits;
	}

	private ArrayList<Movie> parseMediaList(String json) throws Exception {
		ArrayList<Movie> movies = new ArrayList<>();
		
		JSONObject root = new JSONObject(json);
		JSONArray results = root.optJSONArray("results");
		
		if (results == null) {
			JSONObject data = root.optJSONObject("data");
			
			if (data != null) {
				results = data.optJSONArray("results");
			}
		}
		
		if (results == null) {
			return movies;
		}
		
		for (int i = 0; i < results.length(); i++) {
			JSONObject item = results.optJSONObject(i);
			
			if (item == null) {
				continue;
			}
			
			Movie movie = parseMediaItem(item);
			
			if (movie != null) {
				movies.add(movie);
			}
		}
		
		return movies;
	}
	
	private Movie parseMediaItem(JSONObject item) {
		int id = item.optInt("tmdb_id", item.optInt("id", 0));
		
		String mediaType = item.optString("media_type", "");
		
		if (mediaType.trim().isEmpty()) {
			if (item.has("known_for_department") || item.has("profile_path") || item.has("profile_url")) {
				mediaType = "person";
			} else if (item.has("first_air_date") || item.has("name")) {
				mediaType = "tv";
			} else {
				mediaType = "movie";
			}
		}
		
		if ("person".equalsIgnoreCase(mediaType)) {
			String name = item.optString("title", "");
			
			if (name.trim().isEmpty()) {
				name = item.optString("name", "");
			}
			
			if (name.trim().isEmpty()) {
				return null;
			}
			
			String profileUrl = item.optString("poster_url", "");
			
			if (profileUrl.trim().isEmpty()) {
				profileUrl = item.optString("profile_url", "");
			}
			
			if (profileUrl.trim().isEmpty()) {
				String profilePath = item.optString("profile_path", "");
				
				if (!profilePath.trim().isEmpty()) {
					profileUrl = ApiConfig.buildProfileUrl(profilePath);
				}
			}
			
			String overview = item.optString("overview", "");
			
			if (overview.trim().isEmpty()) {
				overview = item.optString("known_for_department", "Acting");
			}
			
			double popularity = item.optDouble("rating", item.optDouble("popularity", 0));
			
			return new Movie(
			id,
			"person",
			name,
			overview,
			profileUrl,
			"",
			"",
			popularity
			);
		}
		
		String title = item.optString("title", "");
		
		if (title.trim().isEmpty()) {
			title = item.optString("name", "");
		}
		
		if (title.trim().isEmpty()) {
			return null;
		}
		
		if (!mediaType.equals("movie") && !mediaType.equals("tv")) {
			return null;
		}
		
		String overview = item.optString("overview", "");
		
		String posterUrl = item.optString("poster_url", "");
		String backdropUrl = item.optString("backdrop_url", "");
		
		if (posterUrl.trim().isEmpty()) {
			String posterPath = item.optString("poster_path", "");
			
			if (!posterPath.trim().isEmpty()) {
				posterUrl = ApiConfig.buildPosterUrl(posterPath);
			}
		}
		
		if (backdropUrl.trim().isEmpty()) {
			String backdropPath = item.optString("backdrop_path", "");
			
			if (!backdropPath.trim().isEmpty()) {
				backdropUrl = ApiConfig.buildBackdropUrl(backdropPath);
			}
		}
		
		String releaseDate = item.optString("release_date", "");
		
		if (releaseDate.trim().isEmpty()) {
			releaseDate = item.optString("first_air_date", "");
		}
		
		double rating = item.optDouble("rating", item.optDouble("vote_average", 0));
		
		Movie movie = new Movie(
		id,
		mediaType,
		title,
		overview,
		posterUrl,
		backdropUrl,
		releaseDate,
		rating
		);
		
		String badgeText = item.optString("badge_text", "");
		String qualityText = item.optString("quality_text", "");
		
		if (!badgeText.trim().isEmpty()) {
			movie.setBadgeText(badgeText);
		}
		
		if (!qualityText.trim().isEmpty()) {
			movie.setQualityText(qualityText);
		}
		
		return movie;
	}
	
	private String extractImdbId(JSONObject object) {
		if (object == null) {
			return "";
		}
		
		String imdbId =
		object.optString(
		"imdb_id",
		""
		).trim();
		
		if (imdbId.isEmpty()) {
			imdbId =
			object.optString(
			"imdbId",
			""
			).trim();
		}
		
		if (imdbId.isEmpty()) {
			JSONObject externalIds =
			object.optJSONObject(
			"external_ids"
			);
			
			if (externalIds == null) {
				externalIds =
				object.optJSONObject(
				"externalIds"
				);
			}
			
			if (externalIds != null) {
				imdbId =
				externalIds.optString(
				"imdb_id",
				externalIds.optString(
					"imdbId",
					""
				)
				).trim();
			}
		}
		
		if (!imdbId.matches("(?i)^tt\\d+$")) {
			return "";
		}
		
		return imdbId.toLowerCase(
		java.util.Locale.US
		);
	}
	
	private MediaDetails parseMediaDetails(String json) throws Exception {
		JSONObject root = new JSONObject(json);
		
		JSONObject data = root.optJSONObject("data");
		
		if (data == null) {
			data = root.optJSONObject("media");
		}
		
		if (data == null) {
			data = root.optJSONObject("details");
		}
		
		if (data == null) {
			data = root;
		}
		
		MediaDetails details = new MediaDetails();
		
		details.id = data.optInt("tmdb_id", data.optInt("id", 0));
		details.mediaType = data.optString("media_type", "");
		
		if (details.mediaType.trim().isEmpty()) {
			details.mediaType = data.optString("type", "movie");
		}
		
		details.imdbId =
		extractImdbId(
		data
		);
		
		if (details.imdbId.isEmpty()) {
			details.imdbId =
			extractImdbId(
			root
			);
		}
		
		/*
		 * IMDb metadata is normalized by the Streamix backend.
		 * It is intentionally kept separate from TMDB vote_average.
		 */
		details.imdbRating =
		parseNullableDouble(
		data.opt("imdb_rating")
		);
		
		details.imdbVotes =
		parseNullableLong(
		data.opt("imdb_votes")
		);
		
		parseCountryMetadata(
		data,
		details
		);
		
		String title = data.optString("title", "");
		
		if (title.trim().isEmpty()) {
			title = data.optString("name", "");
		}
		
		details.title = title;
		details.overview = data.optString("overview", "");
		
		details.posterUrl = data.optString("poster_url", "");
		
		if (details.posterUrl.trim().isEmpty()) {
			String posterPath = data.optString("poster_path", "");
			
			if (!posterPath.trim().isEmpty()) {
				details.posterUrl = ApiConfig.buildPosterUrl(posterPath);
			}
		}
		
		details.backdropUrl = data.optString("backdrop_url", "");
		
		if (details.backdropUrl.trim().isEmpty()) {
			String backdropPath = data.optString("backdrop_path", "");
			
			if (!backdropPath.trim().isEmpty()) {
				details.backdropUrl = ApiConfig.buildBackdropUrl(backdropPath);
			}
		}
		
		details.releaseDate = data.optString("release_date", "");
		
		if (details.releaseDate.trim().isEmpty()) {
			details.releaseDate = data.optString("first_air_date", "");
		}
		
		details.rating =
		data.optDouble(
		"rating",
		data.optDouble(
		"vote_average",
		0
		)
		);
		
		
		/*
* Provider/network/studio,
* certification and verified quality.
*/		
		parsePresentationMetadata(
		data,
		details
		);
		
		
		details.genresText =
		parseGenresText(
		data
		);
		
		
		
		details.runtimeText =
		data.optString(
		"runtime_text",
		""
		);
		
		if (details.runtimeText.trim().isEmpty()) {
			
			details.runtimeText =
			parseRuntimeText(
			data,
			details.mediaType
			);
		}
		
		
		
		
		/*
* TV-only metadata:
*
* number_of_seasons
* number_of_episodes
* show_status
* seasons[]
* last/next episode
*/		
		if (
		"tv".equalsIgnoreCase(
		details.mediaType
		)
		) {
			parseTvDataIntoDetails(
			data,
			details
			);
		}
		
		
		parseCastIntoDetails(data, details);
		parseTrailersIntoDetails(data, details);
		parseRecommendationsIntoDetails(data, details);
		
		return details;
	}
	
	private double parseNullableDouble(Object value) {
		if (value == null || value == JSONObject.NULL) {
			return 0.0;
		}
		
		try {
			double parsed = Double.parseDouble(String.valueOf(value).trim());
			return parsed > 0.0 ? parsed : 0.0;
		} catch (Exception ignored) {
			return 0.0;
		}
	}

	private long parseNullableLong(Object value) {
		if (value == null || value == JSONObject.NULL) {
			return 0L;
		}
		
		try {
			String text = String.valueOf(value).replace(",", "").trim();
			long parsed = Long.parseLong(text);
			return Math.max(0L, parsed);
		} catch (Exception ignored) {
			return 0L;
		}
	}

	private void parseCountryMetadata(
	JSONObject data,
	MediaDetails details
	) {
		if (data == null || details == null) {
			return;
		}
		
		details.originCountries.clear();
		details.productionCountries.clear();
		
		JSONArray origin = data.optJSONArray("origin_country");
		
		if (origin != null) {
			for (int i = 0; i < origin.length(); i++) {
				String code = cleanBackendText(origin.optString(i, "")).toUpperCase(java.util.Locale.US);
				if (!code.isEmpty() && !details.originCountries.contains(code)) {
					details.originCountries.add(code);
				}
			}
		} else {
			String single = cleanBackendText(data.optString("origin_country", ""));
			if (!single.isEmpty()) {
				details.originCountries.add(single.toUpperCase(java.util.Locale.US));
			}
		}
		
		JSONArray production = data.optJSONArray("production_countries");
		
		if (production != null) {
			for (int i = 0; i < production.length(); i++) {
				JSONObject item = production.optJSONObject(i);
				if (item == null) {
					continue;
				}
				String code = cleanBackendText(item.optString("iso_3166_1", "")).toUpperCase(java.util.Locale.US);
				String name = cleanBackendText(item.optString("name", ""));
				if (!code.isEmpty() || !name.isEmpty()) {
					details.productionCountries.add(new ProductionCountry(code, name));
				}
			}
		}
	}

	private void parseTvDataIntoDetails(
	JSONObject data,
	MediaDetails details
	) {
		
		if (data == null || details == null) {
			return;
		}
		
		
		details.numberOfSeasons =
		data.optInt(
		"number_of_seasons",
		0
		);
		
		details.numberOfEpisodes =
		data.optInt(
		"number_of_episodes",
		0
		);
		
		details.showStatus =
		data.optString(
		"show_status",
		""
		);
		
		details.inProduction =
		data.optBoolean(
		"in_production",
		false
		);
		
		details.lastAirDate =
		data.optString(
		"last_air_date",
		""
		);
		
		
		/*
* Optional next episode.
*
* Ended shows may return:
*
* "next_episode_to_air": null
*/		
		JSONObject nextEpisode =
		data.optJSONObject(
		"next_episode_to_air"
		);
		
		if (nextEpisode != null) {
			details.nextEpisodeToAir =
			parseEpisode(
			nextEpisode
			);
		}
		
		
		/*
* Last aired episode.
*/		
		JSONObject lastEpisode =
		data.optJSONObject(
		"last_episode_to_air"
		);
		
		if (lastEpisode != null) {
			details.lastEpisodeToAir =
			parseEpisode(
			lastEpisode
			);
		}
		
		
		/*
* Lightweight season list.
*
* Episodes are deliberately NOT contained
* here. They are fetched from media/season.
*/		
		JSONArray seasons =
		data.optJSONArray(
		"seasons"
		);
		
		if (seasons == null) {
			return;
		}
		
		
		for (
		int i = 0;
		i < seasons.length();
		i++
		) {
			
			JSONObject item =
			seasons.optJSONObject(i);
			
			if (item == null) {
				continue;
			}
			
			Season season =
			parseSeason(item);
			
			if (season != null) {
				details.seasons.add(
				season
				);
			}
		}
	}
	
	private Season parseSeason(
	JSONObject item
	) {
		
		if (item == null) {
			return null;
		}
		
		
		Season season =
		new Season();
		
		
		season.id =
		item.optInt(
		"id",
		0
		);
		
		
		season.seasonNumber =
		item.optInt(
		"season_number",
		0
		);
		
		
		season.name =
		item.optString(
		"name",
		""
		);
		
		
		season.overview =
		item.optString(
		"overview",
		""
		);
		
		
		season.airDate =
		item.optString(
		"air_date",
		""
		);
		
		
		season.episodeCount =
		item.optInt(
		"episode_count",
		0
		);
		
		
		season.posterPath =
		item.optString(
		"poster_path",
		""
		);
		
		
		season.posterUrl =
		item.optString(
		"poster_url",
		""
		);
		
		
		/*
* Backend normally already provides poster_url.
*
* Keep this fallback so Android still works if
* only poster_path is returned someday.
*/		
		if (
		season.posterUrl.trim().isEmpty()
		&&
		!season.posterPath.trim().isEmpty()
		) {
			
			season.posterUrl =
			ApiConfig.buildPosterUrl(
			season.posterPath
			);
		}
		
		
		return season;
	}
	
	private Episode parseEpisode(
	JSONObject item
	) {
		
		if (item == null) {
			return null;
		}
		
		
		Episode episode =
		new Episode();
		
		
		episode.id =
		item.optInt(
		"id",
		0
		);
		
		
		episode.episodeNumber =
		item.optInt(
		"episode_number",
		0
		);
		
		
		episode.seasonNumber =
		item.optInt(
		"season_number",
		0
		);
		
		
		episode.name =
		item.optString(
		"name",
		""
		);
		
		
		episode.overview =
		item.optString(
		"overview",
		""
		);
		
		
		episode.airDate =
		item.optString(
		"air_date",
		""
		);
		
		
		episode.runtime =
		item.optInt(
		"runtime",
		0
		);
		
		
		episode.voteAverage =
		item.optDouble(
		"vote_average",
		0
		);
		
		
		episode.voteCount =
		item.optInt(
		"vote_count",
		0
		);
		
		
		episode.stillPath =
		item.optString(
		"still_path",
		""
		);
		
		
		episode.stillUrl =
		item.optString(
		"still_url",
		""
		);
		
		
		episode.episodeType =
		item.optString(
		"episode_type",
		""
		);
		
		
		return episode;
	}
	
	private SeasonDetails parseSeasonDetails(
	String json
	) throws Exception {
		
		JSONObject root =
		new JSONObject(json);
		
		
		/*
* Current backend returns season fields
* directly at the root.
*
* Keep these fallbacks so it remains
* compatible with a future envelope.
*/		
		JSONObject data =
		root.optJSONObject("data");
		
		if (data == null) {
			data =
			root.optJSONObject(
			"season"
			);
		}
		
		if (data == null) {
			data =
			root.optJSONObject(
			"details"
			);
		}
		
		if (data == null) {
			data = root;
		}
		
		
		SeasonDetails details =
		new SeasonDetails();
		
		
		details.tmdbId =
		data.optInt(
		"tmdb_id",
		0
		);
		
		
		details.seasonId =
		data.optInt(
		"season_id",
		data.optInt(
		"id",
		0
		)
		);
		
		
		details.id =
		data.optInt(
		"id",
		details.seasonId
		);
		
		
		details.seasonNumber =
		data.optInt(
		"season_number",
		0
		);
		
		
		details.name =
		data.optString(
		"name",
		""
		);
		
		
		details.overview =
		data.optString(
		"overview",
		""
		);
		
		
		details.airDate =
		data.optString(
		"air_date",
		""
		);
		
		
		details.posterPath =
		data.optString(
		"poster_path",
		""
		);
		
		
		details.posterUrl =
		data.optString(
		"poster_url",
		""
		);
		
		
		if (
		details.posterUrl.trim().isEmpty()
		&&
		!details.posterPath.trim().isEmpty()
		) {
			
			details.posterUrl =
			ApiConfig.buildPosterUrl(
			details.posterPath
			);
		}
		
		
		details.episodeCount =
		data.optInt(
		"episode_count",
		0
		);
		
		
		JSONArray episodes =
		data.optJSONArray(
		"episodes"
		);
		
		
		if (episodes != null) {
			
			for (
			int i = 0;
			i < episodes.length();
			i++
			) {
				
				JSONObject item =
				episodes.optJSONObject(i);
				
				if (item == null) {
					continue;
				}
				
				
				Episode episode =
				parseEpisode(item);
				
				
				if (episode != null) {
					details.episodes.add(
					episode
					);
				}
			}
		}
		
		
		return details;
	}
	
	private String parseGenresText(JSONObject data) {
		String genresText = data.optString("genres_text", "");
		
		if (!genresText.trim().isEmpty()) {
			return genresText;
		}
		
		JSONArray genres = data.optJSONArray("genres");
		StringBuilder builder = new StringBuilder();
		
		if (genres != null) {
			for (int i = 0; i < genres.length(); i++) {
				String name = "";
				
				JSONObject genreObject = genres.optJSONObject(i);
				
				if (genreObject != null) {
					name = genreObject.optString("name", "");
				} else {
					name = genres.optString(i, "");
				}
				
				if (!name.trim().isEmpty()) {
					if (builder.length() > 0) {
						builder.append(" • ");
					}
					
					builder.append(name);
				}
			}
		}
		
		return builder.toString();
	}
	
	private String parseRuntimeText(JSONObject data, String mediaType) {
		if ("tv".equalsIgnoreCase(mediaType)) {
			JSONArray episodeRunTime = data.optJSONArray("episode_run_time");
			
			if (episodeRunTime != null && episodeRunTime.length() > 0) {
				int minutes = episodeRunTime.optInt(0, 0);
				
				if (minutes > 0) {
					return minutes + "m";
				}
			}
			
			return "";
		}
		
		int runtime = data.optInt("runtime", 0);
		
		if (runtime <= 0) {
			return "";
		}
		
		int hours = runtime / 60;
		int minutes = runtime % 60;
		
		if (hours > 0) {
			return hours + "h " + minutes + "m";
		}
		
		return minutes + "m";
	}
	
	private void parseOriginAndCertification(
	JSONObject data,
	MediaDetails details
	) {
		
		if (
		data == null ||
		details == null
		) {
			return;
		}
		
		
		details.originProviderName = "";
		details.originProviderLogoUrl = "";
		details.certification = "";
		
		
		// ========================================================
		// 1. NORMALIZED BACKEND FORMAT
		// ========================================================
		
		/*
* Preferred backend response:
*
* "origin_provider": {
*     "name": "HBO",
*     "logo_path": "/...",
*     "logo_url": "https://..."
* },
*
* "certification": "TV-MA"
*/		
		
		JSONObject originProvider =
		data.optJSONObject(
		"origin_provider"
		);
		
		
		if (originProvider != null) {
			
			details.originProviderName =
			cleanJsonText(
			originProvider.optString(
			"name",
			""
			)
			);
			
			
			details.originProviderLogoUrl =
			cleanJsonText(
			originProvider.optString(
			"logo_url",
			""
			)
			);
			
			
			if (
			details.originProviderLogoUrl
			.trim()
			.isEmpty()
			) {
				
				String logoPath =
				cleanJsonText(
				originProvider.optString(
				"logo_path",
				""
				)
				);
				
				
				details.originProviderLogoUrl =
				buildTmdbLogoUrl(
				logoPath
				);
			}
		}
		
		
		/*
* Also support flat backend fields.
*/		
		
		if (
		details.originProviderName
		.trim()
		.isEmpty()
		) {
			
			details.originProviderName =
			firstUsableString(
			data,
			"origin_provider_name",
			"provider_name",
			"network_name",
			"studio_name"
			);
		}
		
		
		if (
		details.originProviderLogoUrl
		.trim()
		.isEmpty()
		) {
			
			String logo =
			firstUsableString(
			data,
			"origin_provider_logo_url",
			"provider_logo_url",
			"network_logo_url",
			"studio_logo_url"
			);
			
			
			details.originProviderLogoUrl =
			buildTmdbLogoUrl(
			logo
			);
		}
		
		
		details.certification =
		firstUsableString(
		data,
		"certification",
		"content_rating",
		"age_rating"
		);
		
		
		// ========================================================
		// 2. RAW TMDB FALLBACK
		// ========================================================
		
		boolean isTv =
		"tv".equalsIgnoreCase(
		details.mediaType
		);
		
		
		if (isTv) {
			
			/*
* TV shows have networks[].
*
* This is the preferred "origin"
* source for series.
*/			
			if (
			details.originProviderName
			.trim()
			.isEmpty() &&
			details.originProviderLogoUrl
			.trim()
			.isEmpty()
			) {
				
				parseProviderArray(
				data.optJSONArray(
				"networks"
				),
				details
				);
			}
			
			
			/*
* content_ratings:
*
* {
*   "results": [
*      {
*         "iso_3166_1": "US",
*         "rating": "TV-MA"
*      }
*   ]
* }
*/			
			if (
			details.certification
			.trim()
			.isEmpty()
			) {
				
				details.certification =
				parseTvCertification(
				data
				);
			}
			
		} else {
			
			/*
* For movies use the production company
* rather than a watch provider.
*
* A watch provider means where the movie
* can currently be watched, not necessarily
* who originated/produced it.
*/			
			if (
			details.originProviderName
			.trim()
			.isEmpty() &&
			details.originProviderLogoUrl
			.trim()
			.isEmpty()
			) {
				
				parseProviderArray(
				data.optJSONArray(
				"production_companies"
				),
				details
				);
			}
			
			
			if (
			details.certification
			.trim()
			.isEmpty()
			) {
				
				details.certification =
				parseMovieCertification(
				data
				);
			}
		}
	}
	
	private void parseProviderArray(
	JSONArray array,
	MediaDetails details
	) {
		
		if (
		array == null ||
		details == null ||
		array.length() == 0
		) {
			return;
		}
		
		
		JSONObject firstUsable =
		null;
		
		
		/*
* Prefer an entry that actually has
* a logo.
*/		
		for (
		int i = 0;
		i < array.length();
		i++
		) {
			
			JSONObject item =
			array.optJSONObject(i);
			
			
			if (item == null) {
				continue;
			}
			
			
			String name =
			cleanJsonText(
			item.optString(
			"name",
			""
			)
			);
			
			
			String logoUrl =
			cleanJsonText(
			item.optString(
			"logo_url",
			""
			)
			);
			
			
			String logoPath =
			cleanJsonText(
			item.optString(
			"logo_path",
			""
			)
			);
			
			
			if (
			!name.isEmpty() &&
			(
			!logoUrl.isEmpty() ||
			!logoPath.isEmpty()
			)
			) {
				
				firstUsable = item;
				break;
			}
			
			
			if (
			firstUsable == null &&
			!name.isEmpty()
			) {
				
				firstUsable = item;
			}
		}
		
		
		if (firstUsable == null) {
			return;
		}
		
		
		details.originProviderName =
		cleanJsonText(
		firstUsable.optString(
		"name",
		""
		)
		);
		
		
		String logoUrl =
		cleanJsonText(
		firstUsable.optString(
		"logo_url",
		""
		)
		);
		
		
		if (!logoUrl.isEmpty()) {
			
			details.originProviderLogoUrl =
			buildTmdbLogoUrl(
			logoUrl
			);
			
			return;
		}
		
		
		String logoPath =
		cleanJsonText(
		firstUsable.optString(
		"logo_path",
		""
		)
		);
		
		
		details.originProviderLogoUrl =
		buildTmdbLogoUrl(
		logoPath
		);
	}
	
	private String parseTvCertification(
	JSONObject data
	) {
		
		JSONObject contentRatings =
		data.optJSONObject(
		"content_ratings"
		);
		
		
		if (contentRatings == null) {
			return "";
		}
		
		
		JSONArray results =
		contentRatings.optJSONArray(
		"results"
		);
		
		
		if (
		results == null ||
		results.length() == 0
		) {
			return "";
		}
		
		
		String fallback = "";
		
		
		for (
		int i = 0;
		i < results.length();
		i++
		) {
			
			JSONObject item =
			results.optJSONObject(i);
			
			
			if (item == null) {
				continue;
			}
			
			
			String country =
			cleanJsonText(
			item.optString(
			"iso_3166_1",
			""
			)
			);
			
			
			String rating =
			cleanJsonText(
			item.optString(
			"rating",
			""
			)
			);
			
			
			if (rating.isEmpty()) {
				continue;
			}
			
			
			/*
* Your requested TV-MA / TV-14 style
* corresponds to the US rating system,
* so prefer US where TMDB has one.
*/			
			if (
			"US".equalsIgnoreCase(
			country
			)
			) {
				return rating;
			}
			
			
			if (fallback.isEmpty()) {
				fallback = rating;
			}
		}
		
		
		return fallback;
	}
	
	private String parseMovieCertification(
	JSONObject data
	) {
		
		JSONObject releaseDates =
		data.optJSONObject(
		"release_dates"
		);
		
		
		if (releaseDates == null) {
			return "";
		}
		
		
		JSONArray results =
		releaseDates.optJSONArray(
		"results"
		);
		
		
		if (
		results == null ||
		results.length() == 0
		) {
			return "";
		}
		
		
		String fallback = "";
		
		
		for (
		int i = 0;
		i < results.length();
		i++
		) {
			
			JSONObject countryResult =
			results.optJSONObject(i);
			
			
			if (countryResult == null) {
				continue;
			}
			
			
			String country =
			cleanJsonText(
			countryResult.optString(
			"iso_3166_1",
			""
			)
			);
			
			
			JSONArray releases =
			countryResult.optJSONArray(
			"release_dates"
			);
			
			
			if (releases == null) {
				continue;
			}
			
			
			for (
			int j = 0;
			j < releases.length();
			j++
			) {
				
				JSONObject release =
				releases.optJSONObject(j);
				
				
				if (release == null) {
					continue;
				}
				
				
				String certification =
				cleanJsonText(
				release.optString(
				"certification",
				""
				)
				);
				
				
				if (certification.isEmpty()) {
					continue;
				}
				
				
				if (
				"US".equalsIgnoreCase(
				country
				)
				) {
					return certification;
				}
				
				
				if (fallback.isEmpty()) {
					fallback =
					certification;
				}
			}
		}
		
		
		return fallback;
	}
	
	private String buildTmdbLogoUrl(
	String value
	) {
		
		if (value == null) {
			return "";
		}
		
		
		value = value.trim();
		
		
		if (
		value.isEmpty() ||
		"null".equalsIgnoreCase(value)
		) {
			return "";
		}
		
		
		/*
* Backend may already return the
* complete URL.
*/		
		if (
		value.startsWith("http://") ||
		value.startsWith("https://")
		) {
			return value;
		}
		
		
		if (!value.startsWith("/")) {
			value = "/" + value;
		}
		
		
		return
		"https://image.tmdb.org/t/p/w185"
		+ value;
	}
	
	
	private String cleanJsonText(
	String value
	) {
		
		if (value == null) {
			return "";
		}
		
		
		value =
		value.trim();
		
		
		if (
		value.isEmpty() ||
		"null".equalsIgnoreCase(value) ||
		"undefined".equalsIgnoreCase(value)
		) {
			return "";
		}
		
		
		return value;
	}
	
	
	private String firstUsableString(
	JSONObject object,
	String... keys
	) {
		
		if (
		object == null ||
		keys == null
		) {
			return "";
		}
		
		
		for (String key : keys) {
			
			String value =
			cleanJsonText(
			object.optString(
			key,
			""
			)
			);
			
			
			if (!value.isEmpty()) {
				return value;
			}
		}
		
		
		return "";
	}
	
	private void parseCastIntoDetails(JSONObject data, MediaDetails details) {
		JSONArray castArray = data.optJSONArray("cast");
		
		if (castArray == null) {
			JSONObject credits = data.optJSONObject("credits");
			
			if (credits != null) {
				castArray = credits.optJSONArray("cast");
			}
		}
		
		if (castArray == null) {
			return;
		}
		
		for (int i = 0; i < castArray.length() && i < 15; i++) {
			JSONObject castItem = castArray.optJSONObject(i);
			
			if (castItem == null) {
				continue;
			}
			
			int personId = castItem.optInt("person_id", castItem.optInt("tmdb_id", castItem.optInt("id", 0)));
			String name = castItem.optString("name", "");
			String character = castItem.optString("character", "");
			
			String profileUrl = castItem.optString("profile_url", "");
			
			if (profileUrl.trim().isEmpty()) {
				String profilePath = castItem.optString("profile_path", "");
				
				if (!profilePath.trim().isEmpty()) {
					profileUrl = ApiConfig.buildProfileUrl(profilePath);
				}
			}
			
			if (!name.trim().isEmpty()) {
				details.cast.add(new CastMember(personId, name, character, profileUrl));
			}
		}
	}
	
	private void parseTrailersIntoDetails(JSONObject data, MediaDetails details) {
		JSONArray trailers = data.optJSONArray("trailers");
		
		if (trailers == null) {
			JSONObject videos = data.optJSONObject("videos");
			
			if (videos != null) {
				trailers = videos.optJSONArray("results");
			}
		}
		
		if (trailers == null) {
			return;
		}
		
		for (int i = 0; i < trailers.length(); i++) {
			JSONObject video = trailers.optJSONObject(i);
			
			if (video == null) {
				continue;
			}
			
			String site = video.optString("site", "YouTube");
			String type = video.optString("type", "");
			String key = video.optString("key", "");
			String name = video.optString("name", "");
			
			if (key.trim().isEmpty()) {
				key = video.optString("youtube_key", "");
			}
			
			if (!"YouTube".equalsIgnoreCase(site)) {
				continue;
			}
			
			if (key == null || key.trim().isEmpty()) {
				continue;
			}
			
			TrailerVideo trailer = new TrailerVideo(name, type, site, key);
			details.trailers.add(trailer);
			
			if ((details.trailerKey == null || details.trailerKey.trim().isEmpty())
			&& "Trailer".equalsIgnoreCase(type)) {
				
				details.trailerSite = site;
				details.trailerKey = key;
				details.trailerName = name;
				details.trailerUrl = trailer.videoUrl;
			}
		}
		
		if ((details.trailerKey == null || details.trailerKey.trim().isEmpty())
		&& details.trailers != null
		&& !details.trailers.isEmpty()) {
			
			TrailerVideo first = details.trailers.get(0);
			
			details.trailerSite = first.site;
			details.trailerKey = first.key;
			details.trailerName = first.name;
			details.trailerUrl = first.videoUrl;
		}
	}
	
	private void parseRecommendationsIntoDetails(JSONObject data, MediaDetails details) {
		JSONArray recommendations = data.optJSONArray("recommendations");
		
		if (recommendations == null) {
			JSONObject recommendationsObject = data.optJSONObject("recommendations");
			
			if (recommendationsObject != null) {
				recommendations = recommendationsObject.optJSONArray("results");
			}
		}
		
		if (recommendations != null) {
			addMovieArrayToRecommendations(recommendations, details);
		}
		
		if (!details.recommendations.isEmpty()) {
			return;
		}
		
		JSONArray similar = data.optJSONArray("similar");
		
		if (similar == null) {
			JSONObject similarObject = data.optJSONObject("similar");
			
			if (similarObject != null) {
				similar = similarObject.optJSONArray("results");
			}
		}
		
		if (similar != null) {
			addMovieArrayToRecommendations(similar, details);
		}
	}
	
	private void addMovieArrayToRecommendations(JSONArray array, MediaDetails details) {
		for (int i = 0; i < array.length(); i++) {
			JSONObject item = array.optJSONObject(i);
			
			if (item == null) {
				continue;
			}
			
			Movie movie = parseMediaItem(item);
			
			if (movie != null) {
				details.recommendations.add(movie);
			}
		}
	}
	
	private String extractBackendMessage(String body) {
		if (body == null || body.trim().isEmpty()) {
			return "";
		}
		
		try {
			JSONObject root = new JSONObject(body);
			return root.optString("message", "");
		} catch (Exception e) {
			return "";
		}
	}
	

	private String extractBackendCode(String body) {
		if (body == null || body.trim().isEmpty()) {
			return "";
		}

		try {
			JSONObject root = new JSONObject(body);
			return root.optString("code", "").trim();
		} catch (Exception e) {
			return "";
		}
	}

	private String cleanError(Exception e) {
		if (e == null || e.getMessage() == null) {
			return "Something went wrong";
		}
		
		String message = e.getMessage();
		
		if (message.contains("Unable to resolve host")) {
			return "Cannot connect to Streamix backend";
		}
		
		if (message.toLowerCase().contains("timeout")) {
			return "Request timed out";
		}
		
		if (message.contains("Cleartext")) {
			return "HTTP is blocked. Enable cleartext traffic or use HTTPS.";
		}
		
		if (message.contains("Route not found")) {
			return "Backend route not found. Check your API base URL.";
		}
		
		if (message.contains("TMDB is not configured")) {
			return "TMDB key is missing on backend.";
		}
		
		return message;
	}
	
	public void shutdown() {
		shutdownRequested = true;
		mainHandler.removeCallbacksAndMessages(null);
		executor.shutdownNow();
	}
	
	private void parsePresentationMetadata(
	JSONObject data,
	MediaDetails details
	) {
		
		if (
		data == null ||
		details == null
		) {
			return;
		}
		
		
		// ========================================================
		// RESET
		// ========================================================
		
		details.originProviderName = "";
		details.originProviderLogoUrl = "";
		details.certification = "";
		details.qualityText = "";
		details.maxVerifiedQuality = 0;
		
		
		// ========================================================
		// ORIGIN PROVIDER
		// ========================================================
		
		JSONObject provider =
		data.optJSONObject(
		"origin_provider"
		);
		
		
		if (provider != null) {
			
			details.originProviderName =
			cleanBackendText(
			provider.optString(
			"name",
			""
			)
			);
			
			
			details.originProviderLogoUrl =
			cleanBackendText(
			provider.optString(
			"logo_url",
			""
			)
			);
			
			
			/*
* Defensive fallback in case the backend
* only supplies logo_path someday.
*/			
			if (
			details.originProviderLogoUrl
			.isEmpty()
			) {
				
				String logoPath =
				cleanBackendText(
				provider.optString(
				"logo_path",
				""
				)
				);
				
				
				if (!logoPath.isEmpty()) {
					
					if (!logoPath.startsWith("/")) {
						logoPath =
						"/" + logoPath;
					}
					
					
					details.originProviderLogoUrl =
					"https://image.tmdb.org/t/p/w185"
					+ logoPath;
				}
			}
		}
		
		
		// ========================================================
		// CERTIFICATION
		// ========================================================
		
		details.certification =
		cleanBackendText(
		data.optString(
		"certification",
		""
		)
		);
		
		
		// ========================================================
		// QUALITY
		// ========================================================
		
		details.qualityText =
		cleanBackendText(
		data.optString(
		"quality_text",
		""
		)
		);
		
		
		/*
* Backend returns null for unknown quality.
*
* optInt() would also produce 0 for null,
* which is exactly what MediaDetails uses
* for "unknown".
*/		
		details.maxVerifiedQuality =
		data.optInt(
		"max_verified_quality",
		0
		);
	}
	
	public void getProviders(
	Callback<ProviderListResult> callback
	) {
		
		LinkedHashMap<String, String> params =
		new LinkedHashMap<>();
		
		
		requestJson(
		"backend_providers_v1",
		"providers",
		params,
		TmdbCache.ONE_DAY,
		new Parser<ProviderListResult>() {
			
			@Override
			public ProviderListResult parse(
			String json
			) throws Exception {
				
				return parseProviderList(
				json
				);
			}
		},
		callback
		);
	}
	
	public void getProviderHome(
	int providerId,
	String region,
	Callback<ProviderHomeResult> callback
	) {
		
		if (providerId <= 0) {
			
			callback.onError(
			"Invalid provider"
			);
			
			return;
		}
		
		
		if (
		region == null ||
		region.trim().isEmpty()
		) {
			
			region = "US";
		}
		
		
		region =
		region.trim()
		.toUpperCase(
		java.util.Locale.US
		);
		
		
		LinkedHashMap<String, String> params =
		new LinkedHashMap<>();
		
		params.put(
		"region",
		region
		);
		
		
		/*
* Keep the Android cache relatively short.
*
* PHP already caches provider discovery for
* 12 hours and reapplies stored quality_text
* after reading its cache.
*
* A 10-minute Android cache lets HD/4K badges
* update without repeating expensive TMDB work.
*/		
		String cacheKey =
		"backend_provider_home_v1_" +
		providerId +
		"_" +
		region;
		
		
		requestJson(
		cacheKey,
		"providers/" +
		providerId +
		"/home",
		params,
		TmdbCache.TEN_MINUTES,
		new Parser<ProviderHomeResult>() {
			
			@Override
			public ProviderHomeResult parse(
			String json
			) throws Exception {
				
				return parseProviderHome(
				json
				);
			}
		},
		callback
		);
	}
	
	private ProviderListResult parseProviderList(
	String json
	) throws Exception {
		
		JSONObject root =
		new JSONObject(json);
		
		
		ProviderListResult result =
		new ProviderListResult();
		
		
		JSONArray data =
		root.optJSONArray(
		"data"
		);
		
		
		if (data != null) {
			
			for (
			int i = 0;
			i < data.length();
			i++
			) {
				
				JSONObject item =
				data.optJSONObject(i);
				
				
				if (item == null) {
					continue;
				}
				
				
				ProviderInfo provider =
				parseProviderInfo(
				item
				);
				
				
				if (provider.id > 0) {
					
					result.providers.add(
					provider
					);
				}
			}
		}
		
		
		result.attribution =
		parseProviderAttribution(
		root.optJSONObject(
		"attribution"
		)
		);
		
		
		return result;
	}
	
	private ProviderHomeResult parseProviderHome(
	String json
	) throws Exception {
		
		JSONObject root =
		new JSONObject(json);
		
		
		ProviderHomeResult result =
		new ProviderHomeResult();
		
		
		result.region =
		cleanBackendText(
		root.optString(
		"region",
		""
		)
		);
		
		
		// ========================================================
		// PROVIDER
		// ========================================================
		
		JSONObject providerObject =
		root.optJSONObject(
		"provider"
		);
		
		
		if (providerObject != null) {
			
			result.provider =
			parseProviderInfo(
			providerObject
			);
		}
		
		
		// ========================================================
		// HERO
		// ========================================================
		
		JSONObject heroObject =
		root.optJSONObject(
		"hero"
		);
		
		
		if (heroObject != null) {
			
			result.hero =
			parseMediaItem(
			heroObject
			);
		}
		
		
		// ========================================================
		// TOP 10 / POPULAR TODAY
		// ========================================================
		
		result.top10Title =
		cleanBackendText(
		root.optString(
		"top10_title",
		"Popular Today"
		)
		);
		
		
		if (
		result.top10Title.isEmpty()
		) {
			
			result.top10Title =
			"Popular Today";
		}
		
		
		JSONArray top10 =
		root.optJSONArray(
		"top10"
		);
		
		
		if (top10 != null) {
			
			for (
			int i = 0;
			i < top10.length();
			i++
			) {
				
				JSONObject item =
				top10.optJSONObject(i);
				
				
				if (item == null) {
					continue;
				}
				
				
				Movie movie =
				parseMediaItem(
				item
				);
				
				
				if (movie != null) {
					
					result.top10.add(
					movie
					);
				}
			}
		}
		
		
		// ========================================================
		// DYNAMIC ROWS
		// ========================================================
		
		JSONArray rows =
		root.optJSONArray(
		"rows"
		);
		
		
		if (rows != null) {
			
			for (
			int i = 0;
			i < rows.length();
			i++
			) {
				
				JSONObject rowObject =
				rows.optJSONObject(i);
				
				
				if (rowObject == null) {
					continue;
				}
				
				
				String title =
				cleanBackendText(
				rowObject.optString(
				"title",
				""
				)
				);
				
				
				JSONArray mediaArray =
				rowObject.optJSONArray(
				"results"
				);
				
				
				if (
				title.isEmpty() ||
				mediaArray == null
				) {
					continue;
				}
				
				
				ArrayList<Movie> movies =
				new ArrayList<>();
				
				
				for (
				int j = 0;
				j < mediaArray.length();
				j++
				) {
					
					JSONObject item =
					mediaArray
					.optJSONObject(j);
					
					
					if (item == null) {
						continue;
					}
					
					
					Movie movie =
					parseMediaItem(
					item
					);
					
					
					if (movie != null) {
						
						movies.add(
						movie
						);
					}
				}
				
				
				/*
* Don't create empty sections.
*/				
				if (!movies.isEmpty()) {
					
					result.rows.add(
					new GenreRow(
					title,
					movies
					)
					);
				}
			}
		}
		
		
		/*
* Backend may add attribution directly to
* this endpoint now or later.
*/		
		result.attribution =
		parseProviderAttribution(
		root.optJSONObject(
		"attribution"
		)
		);
		
		
		return result;
	}
	
	private ProviderInfo parseProviderInfo(
	JSONObject item
	) {
		
		ProviderInfo provider =
		new ProviderInfo();
		
		
		if (item == null) {
			return provider;
		}
		
		
		provider.id =
		item.optInt(
		"id",
		0
		);
		
		
		provider.name =
		cleanBackendText(
		item.optString(
		"name",
		""
		)
		);
		
		
		provider.logoPath =
		cleanBackendText(
		item.optString(
		"logo_path",
		""
		)
		);
		
		
		provider.logoUrl =
		cleanBackendText(
		item.optString(
		"logo_url",
		""
		)
		);
		
		
		provider.themePrimary =
		cleanBackendText(
		item.optString(
		"theme_primary",
		"#D5EA32"
		)
		);
		
		
		provider.themeSecondary =
		cleanBackendText(
		item.optString(
		"theme_secondary",
		"#000000"
		)
		);
		
		
		return provider;
	}
	
	private ProviderAttribution parseProviderAttribution(
	JSONObject object
	) {
		
		ProviderAttribution attribution =
		new ProviderAttribution();
		
		
		if (object == null) {
			return attribution;
		}
		
		
		attribution.required =
		object.optBoolean(
		"required",
		false
		);
		
		
		attribution.source =
		cleanBackendText(
		object.optString(
		"source",
		""
		)
		);
		
		
		attribution.displayText =
		cleanBackendText(
		object.optString(
		"display_text",
		""
		)
		);
		
		
		attribution.url =
		cleanBackendText(
		object.optString(
		"url",
		""
		)
		);
		
		
		return attribution;
	}
	
	private String cleanBackendText(
	String value
	) {
		
		if (value == null) {
			return "";
		}
		
		
		value =
		value.trim();
		
		
		if (
		value.isEmpty() ||
		"null".equalsIgnoreCase(value) ||
		"undefined".equalsIgnoreCase(value)
		) {
			return "";
		}
		
		
		return value;
	}
	
	public void getMediaTitleLogo(
	int mediaId,
	String mediaType,
	Callback<String> callback
	) {
		
		if (mediaId <= 0) {
			callback.onSuccess("");
			return;
		}
		
		
		if ("tv".equalsIgnoreCase(mediaType)) {
			mediaType = "tv";
		} else {
			mediaType = "movie";
		}
		
		
		LinkedHashMap<String, String> params =
		new LinkedHashMap<>();
		
		
		params.put(
		"media_type",
		mediaType
		);
		
		
		params.put(
		"tmdb_id",
		String.valueOf(mediaId)
		);
		
		
		params.put(
		"language",
		"en"
		);
		
		
		String cacheKey =
		"backend_title_logo_v1_"
		+ mediaType
		+ "_"
		+ mediaId
		+ "_en";
		
		
		requestJson(
		cacheKey,
		"media/title-logo",
		params,
		TmdbCache.ONE_DAY,
		new Parser<String>() {
			
			@Override
			public String parse(
			String json
			) throws Exception {
				
				JSONObject root =
				new JSONObject(json);
				
				
				JSONObject data =
				root.optJSONObject(
				"data"
				);
				
				
				if (data == null) {
					return "";
				}
				
				
				String logoUrl =
				cleanBackendText(
				data.optString(
				"logo_url",
				""
				)
				);
				
				
				return logoUrl;
			}
		},
		callback
		);
	}
	
}
