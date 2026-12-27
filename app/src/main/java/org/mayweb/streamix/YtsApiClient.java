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
import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class YtsApiClient {
	
	private static final String BASE_URL = "https://movies-api.accel.li/api/v2/";
	
	private static final int CONNECT_TIMEOUT = 15000;
	private static final int READ_TIMEOUT = 20000;
	
	private static final long CACHE_TTL_MS = 5 * 60 * 1000; // 5 minutes
	
	public static final String SORT_DATE_ADDED = "date_added";
	public static final String SORT_RATING = "rating";
	public static final String SORT_YEAR = "year";
	public static final String SORT_LIKE_COUNT = "like_count";
	public static final String SORT_DOWNLOAD_COUNT = "download_count";
	public static final String SORT_TITLE = "title";
	
	public static final String ORDER_DESC = "desc";
	public static final String ORDER_ASC = "asc";
	
	private final Context context;
	private final ExecutorService executor;
	private final Handler mainHandler;
	private final Map<String, CacheEntry> memoryCache;
	
	public YtsApiClient(Context context) {
		this.context = context.getApplicationContext();
		this.executor = Executors.newSingleThreadExecutor();
		this.mainHandler = new Handler(Looper.getMainLooper());
		this.memoryCache = new HashMap<>();
	}
	
	public interface Callback<T> {
		void onSuccess(T result);
		void onError(String error);
	}
	
	private interface JsonParser<T> {
		T parse(JSONObject json) throws Exception;
	}
	
	public void listMovies(MovieQuery query, Callback<MovieListResponse> callback) {
		String url = buildUrl("list_movies.json", query.toParams());
		
		execute(url, new JsonParser<MovieListResponse>() {
			@Override
			public MovieListResponse parse(JSONObject json) throws Exception {
				return parseMovieList(json);
			}
		}, callback);
	}
	
	public void movieDetails(int movieId, boolean withImages, boolean withCast, Callback<YtsMovie> callback) {
		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		params.put("movie_id", String.valueOf(movieId));
		params.put("with_images", String.valueOf(withImages));
		params.put("with_cast", String.valueOf(withCast));
		
		String url = buildUrl("movie_details.json", params);
		
		execute(url, new JsonParser<YtsMovie>() {
			@Override
			public YtsMovie parse(JSONObject json) throws Exception {
				JSONObject data = json.optJSONObject("data");
				if (data == null) {
					throw new Exception("Missing movie data");
				}
				
				JSONObject movie = data.optJSONObject("movie");
				if (movie == null) {
					throw new Exception("Movie not found");
				}
				
				return parseMovie(movie);
			}
		}, callback);
	}
	
	public void suggestions(int movieId, Callback<ArrayList<YtsMovie>> callback) {
		LinkedHashMap<String, String> params = new LinkedHashMap<>();
		params.put("movie_id", String.valueOf(movieId));
		
		String url = buildUrl("movie_suggestions.json", params);
		
		execute(url, new JsonParser<ArrayList<YtsMovie>>() {
			@Override
			public ArrayList<YtsMovie> parse(JSONObject json) throws Exception {
				JSONObject data = json.optJSONObject("data");
				ArrayList<YtsMovie> movies = new ArrayList<>();
				
				if (data == null) {
					return movies;
				}
				
				JSONArray array = data.optJSONArray("movies");
				
				if (array == null) {
					array = data.optJSONArray("movie_suggestions");
				}
				
				if (array == null) {
					return movies;
				}
				
				for (int i = 0; i < array.length(); i++) {
					JSONObject item = array.optJSONObject(i);
					if (item != null) {
						movies.add(parseMovie(item));
					}
				}
				
				return movies;
			}
		}, callback);
	}
	
	public void shutdown() {
		executor.shutdownNow();
	}
	
	private <T> void execute(final String url, final JsonParser<T> parser, final Callback<T> callback) {
		executor.execute(new Runnable() {
			@Override
			public void run() {
				try {
					String response = getResponseWithCache(url);
					JSONObject json = new JSONObject(response);
					
					String status = json.optString("status", "error");
					if (!"ok".equalsIgnoreCase(status)) {
						String message = json.optString("status_message", "API request failed");
						throw new Exception(message);
					}
					
					final T parsed = parser.parse(json);
					
					mainHandler.post(new Runnable() {
						@Override
						public void run() {
							callback.onSuccess(parsed);
						}
					});
					
				} catch (final Exception e) {
					mainHandler.post(new Runnable() {
						@Override
						public void run() {
							callback.onError(cleanError(e));
						}
					});
				}
			}
		});
	}
	
	private String getResponseWithCache(String url) throws Exception {
		CacheEntry fresh = getFreshCache(url);
		if (fresh != null) {
			return fresh.body;
		}
		
		Exception lastError = null;
		
		for (int attempt = 1; attempt <= 2; attempt++) {
			try {
				String body = request(url);
				saveCache(url, body);
				return body;
			} catch (Exception e) {
				lastError = e;
				
				try {
					Thread.sleep(600);
				} catch (InterruptedException ignored) {
				}
			}
		}
		
		CacheEntry stale = getAnyCache(url);
		if (stale != null) {
			return stale.body;
		}
		
		throw lastError;
	}
	
	private String request(String urlString) throws Exception {
		HttpURLConnection connection = null;
		
		try {
			URL url = new URL(urlString);
			connection = (HttpURLConnection) url.openConnection();
			
			connection.setRequestMethod("GET");
			connection.setConnectTimeout(CONNECT_TIMEOUT);
			connection.setReadTimeout(READ_TIMEOUT);
			connection.setUseCaches(true);
			connection.setRequestProperty("Accept", "application/json");
			connection.setRequestProperty("User-Agent", "NetflixCloneAndroid/1.0");
			
			int responseCode = connection.getResponseCode();
			
			InputStream inputStream;
			
			if (responseCode >= 200 && responseCode < 300) {
				inputStream = connection.getInputStream();
			} else {
				inputStream = connection.getErrorStream();
			}
			
			String body = readStream(inputStream);
			
			if (responseCode < 200 || responseCode >= 300) {
				throw new IOException("HTTP " + responseCode + ": " + body);
			}
			
			return body;
			
		} finally {
			if (connection != null) {
				connection.disconnect();
			}
		}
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
	
	private String buildUrl(String endpoint, LinkedHashMap<String, String> params) {
		StringBuilder builder = new StringBuilder();
		builder.append(BASE_URL).append(endpoint);
		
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
	
	private MovieListResponse parseMovieList(JSONObject root) throws Exception {
		JSONObject data = root.optJSONObject("data");
		
		MovieListResponse response = new MovieListResponse();
		
		if (data == null) {
			response.movies = new ArrayList<>();
			return response;
		}
		
		response.movieCount = data.optInt("movie_count", 0);
		response.limit = data.optInt("limit", 0);
		response.pageNumber = data.optInt("page_number", 1);
		
		ArrayList<YtsMovie> movies = new ArrayList<>();
		JSONArray array = data.optJSONArray("movies");
		
		if (array != null) {
			for (int i = 0; i < array.length(); i++) {
				JSONObject item = array.optJSONObject(i);
				
				if (item != null) {
					movies.add(parseMovie(item));
				}
			}
		}
		
		response.movies = movies;
		
		return response;
	}
	
	private YtsMovie parseMovie(JSONObject item) {
		YtsMovie movie = new YtsMovie();
		
		movie.id = item.optInt("id", 0);
		movie.imdbCode = item.optString("imdb_code", "");
		movie.title = item.optString("title", "");
		movie.titleEnglish = item.optString("title_english", "");
		movie.titleLong = item.optString("title_long", "");
		movie.slug = item.optString("slug", "");
		movie.year = item.optInt("year", 0);
		movie.rating = item.optDouble("rating", 0);
		movie.runtime = item.optInt("runtime", 0);
		movie.language = item.optString("language", "");
		movie.mpaRating = item.optString("mpa_rating", "");
		movie.youtubeTrailerCode = item.optString("yt_trailer_code", "");
		
		movie.summary = firstNotEmpty(
		item.optString("summary", ""),
		item.optString("description_intro", ""),
		item.optString("description_full", "")
		);
		
		movie.description = firstNotEmpty(
		item.optString("description_full", ""),
		item.optString("description_intro", ""),
		item.optString("summary", "")
		);
		
		movie.backgroundImage = item.optString("background_image", "");
		movie.backgroundImageOriginal = item.optString("background_image_original", "");
		
		movie.smallCoverImage = item.optString("small_cover_image", "");
		movie.mediumCoverImage = item.optString("medium_cover_image", "");
		movie.largeCoverImage = item.optString("large_cover_image", "");
		
		movie.mediumScreenshotImage1 = item.optString("medium_screenshot_image1", "");
		movie.mediumScreenshotImage2 = item.optString("medium_screenshot_image2", "");
		movie.mediumScreenshotImage3 = item.optString("medium_screenshot_image3", "");
		
		movie.largeScreenshotImage1 = item.optString("large_screenshot_image1", "");
		movie.largeScreenshotImage2 = item.optString("large_screenshot_image2", "");
		movie.largeScreenshotImage3 = item.optString("large_screenshot_image3", "");
		
		movie.genres = new ArrayList<>();
		
		JSONArray genresArray = item.optJSONArray("genres");
		
		if (genresArray != null) {
			for (int i = 0; i < genresArray.length(); i++) {
				String genre = genresArray.optString(i, "");
				
				if (!genre.trim().isEmpty()) {
					movie.genres.add(genre);
				}
			}
		}
		
		return movie;
	}
	
	private String firstNotEmpty(String one, String two) {
		if (one != null && !one.trim().isEmpty()) return one;
		if (two != null && !two.trim().isEmpty()) return two;
		return "";
	}
	
	private String firstNotEmpty(String one, String two, String three) {
		if (one != null && !one.trim().isEmpty()) return one;
		if (two != null && !two.trim().isEmpty()) return two;
		if (three != null && !three.trim().isEmpty()) return three;
		return "";
	}
	
	private String cleanError(Exception e) {
		if (e == null || e.getMessage() == null) {
			return "Something went wrong";
		}
		
		String message = e.getMessage();
		
		if (message.contains("Unable to resolve host")) {
			return "No internet connection or API host is unreachable";
		}
		
		if (message.contains("timeout")) {
			return "Request timed out. Please try again";
		}
		
		return message;
	}
	
	private synchronized CacheEntry getFreshCache(String url) {
		CacheEntry entry = memoryCache.get(url);
		
		if (entry == null) {
			return null;
		}
		
		long age = System.currentTimeMillis() - entry.time;
		
		if (age <= CACHE_TTL_MS) {
			return entry;
		}
		
		return null;
	}
	
	private synchronized CacheEntry getAnyCache(String url) {
		return memoryCache.get(url);
	}
	
	private synchronized void saveCache(String url, String body) {
		memoryCache.put(url, new CacheEntry(body, System.currentTimeMillis()));
	}
	
	private static class CacheEntry {
		String body;
		long time;
		
		CacheEntry(String body, long time) {
			this.body = body;
			this.time = time;
		}
	}
	
	public static class MovieQuery {
		private int limit = 20;
		private int page = 1;
		private String quality = "";
		private int minimumRating = 0;
		private String queryTerm = "";
		private String genre = "";
		private String sortBy = SORT_DATE_ADDED;
		private String orderBy = ORDER_DESC;
		private boolean withRtRatings = false;
		
		public MovieQuery limit(int limit) {
			if (limit < 1) limit = 1;
			if (limit > 50) limit = 50;
			this.limit = limit;
			return this;
		}
		
		public MovieQuery page(int page) {
			if (page < 1) page = 1;
			this.page = page;
			return this;
		}
		
		public MovieQuery quality(String quality) {
			this.quality = quality;
			return this;
		}
		
		public MovieQuery minimumRating(int rating) {
			if (rating < 0) rating = 0;
			if (rating > 9) rating = 9;
			this.minimumRating = rating;
			return this;
		}
		
		public MovieQuery search(String search) {
			this.queryTerm = search;
			return this;
		}
		
		public MovieQuery genre(String genre) {
			this.genre = genre;
			return this;
		}
		
		public MovieQuery sortBy(String sortBy) {
			this.sortBy = sortBy;
			return this;
		}
		
		public MovieQuery orderBy(String orderBy) {
			this.orderBy = orderBy;
			return this;
		}
		
		public MovieQuery withRtRatings(boolean withRtRatings) {
			this.withRtRatings = withRtRatings;
			return this;
		}
		
		LinkedHashMap<String, String> toParams() {
			LinkedHashMap<String, String> params = new LinkedHashMap<>();
			
			params.put("limit", String.valueOf(limit));
			params.put("page", String.valueOf(page));
			params.put("quality", quality);
			params.put("minimum_rating", String.valueOf(minimumRating));
			params.put("query_term", queryTerm);
			params.put("genre", genre);
			params.put("sort_by", sortBy);
			params.put("order_by", orderBy);
			
			if (withRtRatings) {
				params.put("with_rt_ratings", "true");
			}
			
			return params;
		}
	}
	
	public static class MovieListResponse {
		public int movieCount;
		public int limit;
		public int pageNumber;
		public ArrayList<YtsMovie> movies;
	}
	
	public static class YtsMovie {
		public int id;
		public String imdbCode;
		public String title;
		public String titleEnglish;
		public String titleLong;
		public String slug;
		public int year;
		public double rating;
		public int runtime;
		public String language;
		public String mpaRating;
		public String youtubeTrailerCode;
		public String summary;
		public String description;
		public String backgroundImage;
		public String backgroundImageOriginal;
		
		public String smallCoverImage;
		public String mediumCoverImage;
		public String largeCoverImage;
		
		public String mediumScreenshotImage1;
		public String mediumScreenshotImage2;
		public String mediumScreenshotImage3;
		
		public String largeScreenshotImage1;
		public String largeScreenshotImage2;
		public String largeScreenshotImage3;
		public ArrayList<String> genres;
	}
}
