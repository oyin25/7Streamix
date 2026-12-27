package org.mayweb.streamix;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;

import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;

import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLException;
import javax.net.ssl.SSLHandshakeException;

public class StreamixAccountApiClient {
	
	private final Context context;
	private final ExecutorService executor;
	private final Handler mainHandler;
	
	private static final int CONNECT_TIMEOUT = 15000;
	private static final int READ_TIMEOUT = 20000;
	private static final int PLAYBACK_READ_TIMEOUT = 190000;
	
	private static final String PROFILE_HEADER =
	"X-Streamix-Profile-Id";

	private static final String AUTHORIZATION_HEADER =
	"Authorization";

	private static final String STREAMIX_AUTHORIZATION_HEADER =
	"X-Streamix-Authorization";

	private static final String PROFILE_TOKEN_HEADER =
	"X-Streamix-Profile-Token";
	
	public StreamixAccountApiClient(Context context) {
		this.context = context.getApplicationContext();
		this.executor = Executors.newSingleThreadExecutor();
		this.mainHandler = new Handler(Looper.getMainLooper());
	}
	
	public interface Callback<T> {
		void onSuccess(T result);
		void onError(String error);
	}
	
	private interface Parser<T> {
		T parse(String json) throws Exception;
	}
	
	// ============================================================
	// AUTH
	// ============================================================
	
	public void register(
	String name,
	String email,
	String password,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("name", name);
			body.put("email", email);
			body.put("password", password);
			putAuthDeviceFields(body);
			
			requestJson(
			"POST",
			"auth/register",
			body,
			false,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json) throws Exception {
					JSONObject root = new JSONObject(json);
					saveAuthFromResponse(root);
					return root;
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	
	public void login(
	String email,
	String password,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("email", email);
			body.put("password", password);
			putAuthDeviceFields(body);
			
			requestJson(
			"POST",
			"auth/login",
			body,
			false,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json) throws Exception {
					JSONObject root = new JSONObject(json);
					saveAuthFromResponse(root);
					return root;
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	
	public void logout(final Callback<Boolean> callback) {
		requestJson(
		"POST",
		"auth/logout",
		new JSONObject(),
		true,
		new Parser<Boolean>() {
			@Override
			public Boolean parse(String json) throws Exception {
				StreamixSession.clear(context);
				return true;
			}
		},
		callback
		);
	}
	
	public void me(Callback<JSONObject> callback) {
		requestJson(
		"GET",
		"auth/me",
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				JSONObject root = new JSONObject(json);
				JSONObject user = extractUser(root);
				
				if (user != null) {
					StreamixSession.updateUser(context, user);
				}
				
				return root;
			}
		},
		callback
		);
	}
	
	public void loginWithGoogle(
	String idToken,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("id_token", idToken);
			body.put(
			"device_name",
			StreamixSession.getDeviceName()
			);
			putAuthDeviceFields(body);
			
			requestJson(
			"POST",
			"auth/google",
			body,
			false,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json) throws Exception {
					JSONObject root = new JSONObject(json);
					saveAuthFromResponse(root);
					return root;
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	

	// ============================================================
	// FCM NOTIFICATION DEVICE REGISTRATION
	//
	// IMPORTANT:
	// This request deliberately does NOT use the generic authenticated
	// request() path, because generic HTTP 401 handling clears the Streamix
	// session. FCM registration is best-effort and must NEVER log a viewer
	// out or block login if the notification backend is unavailable.
	// ============================================================

	public void registerFcmToken(
	final JSONObject requestBody,
	final Callback<JSONObject> callback
	) {
		executor.execute(
		new Runnable() {
			@Override
			public void run() {
				HttpURLConnection connection = null;

				try {
					final String accessToken =
						StreamixSession.getToken(context);

					final int profileId =
						StreamixSession.getSelectedProfileId(context);

					if (
						accessToken == null
						|| accessToken.trim().isEmpty()
					) {
						throw new Exception(
							"FCM registration skipped: Streamix access token is missing."
						);
					}

					if (profileId <= 0) {
						throw new Exception(
							"FCM registration skipped: selected profile is missing."
						);
					}

					JSONObject body =
						requestBody != null
						? new JSONObject(requestBody.toString())
						: new JSONObject();

					/*
					 * Backend owns profile association through the header only.
					 * Never leak profile/user ids into the body.
					 */
					body.remove("profile_id");
					body.remove("user_id");

					URL url =
						new URL(
							buildUrl(
								"notifications/fcm-token"
							)
						);

					connection =
						(HttpURLConnection)
						url.openConnection();

					connection.setRequestMethod("POST");
					connection.setConnectTimeout(CONNECT_TIMEOUT);
					connection.setReadTimeout(READ_TIMEOUT);
					connection.setDoOutput(true);

					connection.setRequestProperty(
						"Accept",
						"application/json"
					);

					connection.setRequestProperty(
						"Content-Type",
						"application/json"
					);

					applyAuthHeaders(
						connection,
						accessToken
					);

					connection.setRequestProperty(
						PROFILE_HEADER,
						String.valueOf(profileId)
					);

					OutputStream outputStream =
						connection.getOutputStream();

					outputStream.write(
						body.toString()
						.getBytes("UTF-8")
					);

					outputStream.flush();
					outputStream.close();

					final int responseCode =
						connection.getResponseCode();

					InputStream inputStream =
						responseCode >= 200
						&& responseCode < 300
						? connection.getInputStream()
						: connection.getErrorStream();

					String rawResponse =
						readStream(inputStream);

					Log.i(
						"StreamixFCMHTTP",
						"POST /notifications/fcm-token -> HTTP "
						+ responseCode
						+ " profile="
						+ profileId
					);

					if (
						responseCode < 200
						|| responseCode >= 300
					) {
						String serverMessage =
							parseServerError(
								rawResponse,
								responseCode
							);

						throw new Exception(
							"HTTP "
							+ responseCode
							+ (
								serverMessage != null
								&& !serverMessage.trim().isEmpty()
								? " - " + serverMessage.trim()
								: ""
							)
						);
					}

					final JSONObject result =
						rawResponse != null
						&& !rawResponse.trim().isEmpty()
						? new JSONObject(rawResponse)
						: new JSONObject().put(
							"status",
							true
						);

					mainHandler.post(
						new Runnable() {
							@Override
							public void run() {
								callback.onSuccess(
									result
								);
							}
						}
					);

				} catch (final Exception error) {
					Log.e(
						"StreamixFCMHTTP",
						"FCM backend registration failed.",
						error
					);

					mainHandler.post(
						new Runnable() {
							@Override
							public void run() {
								callback.onError(
									error.getMessage() != null
									? error.getMessage()
									: "FCM registration failed."
								);
							}
						}
					);

				} finally {
					if (connection != null) {
						connection.disconnect();
					}
				}
			}
		}
	);
}


	// ============================================================
	// ACCOUNT / CONFIG
	// ============================================================
	
	public void getSubscriptionStatus(
	Callback<JSONObject> callback
	) {
		requestJson(
		"GET",
		"subscription/status",
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	public void getAppConfig(
	Callback<JSONObject> callback
	) {
		requestJson(
		"GET",
		"app/config",
		null,
		false,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}


	// ============================================================
	// FEATURED TRAILER — PUBLIC STREAMIX API
	//
	// Backend contract:
	// GET /api/v1/trailer/{movie|tv}/{tmdbId}
	// No auth/profile header is required.
	// ============================================================

	public void getTrailer(
	String mediaType,
	int tmdbId,
	Callback<JSONObject> callback
	) {
		if (tmdbId <= 0) {
			callback.onError("Invalid media");
			return;
		}

		String type =
		mediaType != null
		&& "tv".equalsIgnoreCase(
			mediaType.trim()
		)
		? "tv"
		: "movie";

		requestJson(
			"GET",
			"trailer/"
			+ type
			+ "/"
			+ tmdbId,
			null,
			false,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
		);
	}
	
	// ============================================================
	// PROFILE MANAGEMENT
	//
	// These are ACCOUNT-level routes. They do not send the active
	// profile header because the route itself identifies the profile.
	// ============================================================
	
	public void getProfiles(
	Callback<JSONObject> callback
	) {
		requestJson(
		"GET",
		"profiles",
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	public void getProfile(
	int profileId,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}
		
		requestJson(
		"GET",
		"profiles/" + profileId,
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	public void createProfile(
	JSONObject body,
	Callback<JSONObject> callback
	) {
		requestJson(
		"POST",
		"profiles",
		body != null ? body : new JSONObject(),
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	public void updateProfile(
	int profileId,
	JSONObject body,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}
		
		requestJson(
		"POST",
		"profiles/" + profileId,
		body != null ? body : new JSONObject(),
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	public void deleteProfile(
	int profileId,
	Callback<Boolean> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}
		
		requestJson(
		"DELETE",
		"profiles/" + profileId,
		null,
		true,
		new Parser<Boolean>() {
			@Override
			public Boolean parse(String json) throws Exception {
				return true;
			}
		},
		callback
		);
	}
	

	// ============================================================
	// PROFILE SECURITY / TRUSTED DEVICES
	// ============================================================

	public void setProfilePin(
	int profileId,
	String pin,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}

		String cleanPin = pin != null ? pin.trim() : "";
		if (!cleanPin.matches("^(?:\\d{4}|\\d{6})$")) {
			callback.onError("PROFILE_PIN_FORMAT_INVALID: Use a 4 or 6 digit PIN.");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("pin", cleanPin);

			requestJson(
			"POST",
			"profiles/" + profileId + "/pin",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json) throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void removeProfilePin(
	int profileId,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}

		requestJson(
		"DELETE",
		"profiles/" + profileId + "/pin",
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return json == null || json.trim().isEmpty()
					? new JSONObject().put("status", true).put("success", true)
					: new JSONObject(json);
			}
		},
		callback
		);
	}

	public void getProfileAccess(
	int profileId,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}

		requestJson(
		"GET",
		"profiles/" + profileId + "/access",
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}

	public void unlockProfileWithPin(
	int profileId,
	String pin,
	boolean trustDevice,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}

		String cleanPin = pin != null ? pin.trim() : "";
		if (!cleanPin.matches("^(?:\\d{4}|\\d{6})$")) {
			callback.onError("PROFILE_PIN_FORMAT_INVALID: Use a 4 or 6 digit PIN.");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("pin", cleanPin);
			body.put("device_id", getStableInstallationDeviceId());
			body.put("device_name", StreamixSession.getDeviceName());
			body.put("platform", getCurrentPlatform());
			body.put("trust_device", trustDevice);

			requestJson(
			"POST",
			"profiles/" + profileId + "/unlock",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json) throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void unlockProfileWithTrustToken(
	int profileId,
	String trustToken,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}

		String cleanToken = trustToken != null ? trustToken.trim() : "";
		if (cleanToken.isEmpty()) {
			callback.onError("PROFILE_LOCKED: Profile credential is missing.");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("trust_token", cleanToken);

			requestJson(
			"POST",
			"profiles/" + profileId + "/unlock",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json) throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void getProfileTrustedDevices(
	int profileId,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0) {
			callback.onError("Invalid profile");
			return;
		}

		requestJson(
		"GET",
		"profiles/" + profileId + "/trusted-devices",
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}

	public void revokeProfileTrustedDevice(
	int profileId,
	int trustedDeviceId,
	Callback<JSONObject> callback
	) {
		if (profileId <= 0 || trustedDeviceId <= 0) {
			callback.onError("Invalid trusted device");
			return;
		}

		requestJson(
		"DELETE",
		"profiles/" + profileId + "/trusted-devices/" + trustedDeviceId,
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return json == null || json.trim().isEmpty()
					? new JSONObject().put("status", true).put("success", true)
					: new JSONObject(json);
			}
		},
		callback
		);
	}

	// ============================================================
	// PROFILE-AWARE WATCHLIST
	//
	// Existing callers do not change. The selected profile header
	// is added here. If none is stored, no header is sent and the
	// backend intentionally falls back to the primary profile.
	// ============================================================
	
	public void getWatchlist(
	Callback<ArrayList<Movie>> callback
	) {
		requestProfileJson(
		"GET",
		"watchlist",
		null,
		new Parser<ArrayList<Movie>>() {
			@Override
			public ArrayList<Movie> parse(String json)
			throws Exception {
				return parseMovieListFromAnyResponse(json);
			}
		},
		callback
		);
	}
	
	public void addToWatchlist(
	Movie movie,
	Callback<Boolean> callback
	) {
		if (movie == null) {
			callback.onError("Invalid movie");
			return;
		}
		
		try {
			JSONObject body = buildWatchlistBody(movie);
			
			requestProfileJson(
			"POST",
			"watchlist",
			body,
			new Parser<Boolean>() {
				@Override
				public Boolean parse(String json)
				throws Exception {
					return true;
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	
	public void removeFromWatchlist(
	Movie movie,
	Callback<Boolean> callback
	) {
		if (movie == null) {
			callback.onError("Invalid movie");
			return;
		}
		
		String mediaType = movie.getMediaType();
		String tmdbId =
		String.valueOf(movie.getTmdbId());
		
		String path =
		"watchlist/item?tmdb_id="
		+ encode(tmdbId)
		+ "&media_type="
		+ encode(mediaType);
		
		requestProfileJson(
		"DELETE",
		path,
		null,
		new Parser<Boolean>() {
			@Override
			public Boolean parse(String json)
			throws Exception {
				return true;
			}
		},
		callback
		);
	}
	
	public void toggleWatchlist(
	Movie movie,
	Callback<JSONObject> callback
	) {
		if (movie == null) {
			callback.onError("Invalid movie");
			return;
		}
		
		try {
			JSONObject body = buildWatchlistBody(movie);
			
			requestProfileJson(
			"POST",
			"watchlist/toggle",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	
	private JSONObject buildWatchlistBody(
	Movie movie
	) throws Exception {
		JSONObject body = new JSONObject();
		
		body.put("tmdb_id", movie.getTmdbId());
		body.put("media_type", movie.getMediaType());
		body.put("title", movie.getTitle());
		body.put("poster_url", movie.getPosterUrl());
		body.put("backdrop_url", movie.getBackdropUrl());
		body.put("overview", movie.getOverview());
		body.put("release_date", movie.getReleaseDate());
		body.put("rating", movie.getRating());
		
		// Never send profile_id in JSON. Backend requires header.
		return body;
	}
	
	
	// ============================================================
	// PLAYBACK PROGRESS / CONTINUE WATCHING
	//
	// All routes are authenticated and profile-aware. The selected
	// profile is carried by X-Streamix-Profile-Id, never in JSON.
	// ============================================================
	
	public void getPlaybackProgress(
	String mediaType,
	int tmdbId,
	int seasonNumber,
	int episodeNumber,
	Callback<JSONObject> callback
	) {
		if (tmdbId <= 0) {
			callback.onError("Invalid media");
			return;
		}
		
		String normalizedType =
		mediaType != null
		? mediaType.trim().toLowerCase(java.util.Locale.US)
		: "movie";
		
		if (!"tv".equals(normalizedType)) {
			normalizedType = "movie";
		}
		
		String path =
		"progress?media_type="
		+ encode(normalizedType)
		+ "&tmdb_id="
		+ tmdbId;
		
		if ("tv".equals(normalizedType)) {
			if (seasonNumber < 0 || episodeNumber <= 0) {
				callback.onError("Invalid episode");
				return;
			}
			
			path +=
			"&season_number="
			+ seasonNumber
			+ "&episode_number="
			+ episodeNumber;
		}
		
		requestProfileJson(
		"GET",
		path,
		null,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json)
			throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	public void savePlaybackProgress(
	JSONObject requestBody,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body =
			requestBody != null
			? new JSONObject(requestBody.toString())
			: new JSONObject();
			
			/*
			 * Profile ownership is resolved only from the selected-profile
			 * header. Never leak account/profile ids into this payload.
			 */
			body.remove("profile_id");
			body.remove("user_id");
			
			requestProfileJson(
			"POST",
			"progress",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	
	public void getContinueWatching(
	int page,
	int perPage,
	Callback<JSONObject> callback
	) {
		int safePage = page > 0 ? page : 1;
		int safePerPage = perPage > 0 ? perPage : 20;
		
		String path =
		"continue-watching?page="
		+ safePage
		+ "&per_page="
		+ safePerPage;
		
		requestProfileJson(
		"GET",
		path,
		null,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json)
			throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	// ============================================================
	// DOWNLOADS
	//
	// All download requests are:
	// - authenticated
	// - selected-profile aware
	//
	// Profile ID is NEVER sent in body/query.
	// requestProfileJson() sends X-Streamix-Profile-Id.
	// ============================================================
	
	public void scanDownload(
	JSONObject requestBody,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body =
			requestBody != null
			? new JSONObject(requestBody.toString())
			: new JSONObject();
			
			/*
* Backend explicitly rejects profile_id
* inside request bodies.
*/			
			body.remove("profile_id");
			
			requestProfileJson(
			"POST",
			"downloads/scan",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(
			cleanError(e)
			);
		}
	}
	
	
	public void checkDownloadAccess(
	String scanId,
	String deviceId,
	Callback<JSONObject> callback
	) {
		if (
		scanId == null ||
		scanId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid download scan"
			);
			return;
		}
		
		if (
		deviceId == null ||
		deviceId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid device"
			);
			return;
		}
		
		try {
			JSONObject body =
			new JSONObject();
			
			body.put(
			"scan_id",
			scanId.trim()
			);
			
			body.put(
			"device_id",
			deviceId.trim()
			);
			
			requestProfileJson(
			"POST",
			"downloads/access",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(
			cleanError(e)
			);
		}
	}
	
	
	public void prepareDownload(
	String scanId,
	String optionId,
	String deviceId,
	String deviceName,
	Callback<JSONObject> callback
	) {
		if (
		scanId == null ||
		scanId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid download scan"
			);
			return;
		}
		
		if (
		optionId == null ||
		optionId.trim().isEmpty()
		) {
			callback.onError(
			"Choose a download quality first"
			);
			return;
		}
		
		if (
		deviceId == null ||
		deviceId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid device"
			);
			return;
		}
		
		try {
			JSONObject body =
			new JSONObject();
			
			body.put(
			"scan_id",
			scanId.trim()
			);
			
			body.put(
			"option_id",
			optionId.trim()
			);
			
			body.put(
			"device_id",
			deviceId.trim()
			);
			
			body.put(
			"device_name",
			deviceName != null
			? deviceName
			: ""
			);
			
			requestProfileJson(
			"POST",
			"downloads/prepare",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(
			cleanError(e)
			);
		}
	}
	
	

	/**
	 * Local-add-on download entitlement check.
	 *
	 * Unlike the legacy scan-based flow, Android sends only the canonical media
	 * identity + device identity. The backend must NOT search providers or
	 * resolve any media source here.
	 */
	public void checkLocalDownloadAccess(
	String mediaType,
	int tmdbId,
	int seasonNumber,
	int episodeNumber,
	int episodeTmdbId,
	String deviceId,
	Callback<JSONObject> callback
	) {
		if (tmdbId <= 0) {
			callback.onError("Invalid media");
			return;
		}

		if (
		deviceId == null
		|| deviceId.trim().isEmpty()
		) {
			callback.onError("Invalid device");
			return;
		}

		try {
			String type =
			normalizeSocialMediaType(mediaType);

			JSONObject body =
			new JSONObject();

			body.put(
			"source_strategy",
			"local_addon"
			);

			body.put(
			"media_type",
			type
			);

			body.put(
			"tmdb_id",
			tmdbId
			);

			body.put(
			"device_id",
			deviceId.trim()
			);

			if ("tv".equals(type)) {
				if (seasonNumber < 0 || episodeNumber <= 0) {
					callback.onError("Invalid episode");
					return;
				}

				body.put(
				"season_number",
				seasonNumber
				);

				body.put(
				"episode_number",
				episodeNumber
				);

				if (episodeTmdbId > 0) {
					body.put(
					"episode_tmdb_id",
					episodeTmdbId
					);
				}
			}

			requestProfileJson(
			"POST",
			"downloads/access",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);

		} catch (Exception e) {
			callback.onError(
			cleanError(e)
			);
		}
	}


	/**
	 * Creates the authoritative download record for a locally selected source.
	 *
	 * Security boundary:
	 * - media identity is used for entitlement;
	 * - quality/file metadata is descriptive only;
	 * - source URL, magnet, infoHash, provider token and add-on transport JSON
	 *   are deliberately never sent to Streamix.
	 */
	public void prepareLocalDownload(
	String mediaType,
	int tmdbId,
	int seasonNumber,
	int episodeNumber,
	int episodeTmdbId,
	String title,
	String showTitle,
	String episodeTitle,
	String posterUrl,
	String backdropUrl,
	String stillUrl,
	String releaseDate,
	int releaseYear,
	String quality,
	long fileSize,
	String mimeType,
	String container,
	String deviceId,
	String deviceName,
	Callback<JSONObject> callback
	) {
		if (tmdbId <= 0) {
			callback.onError("Invalid media");
			return;
		}

		if (
		deviceId == null
		|| deviceId.trim().isEmpty()
		) {
			callback.onError("Invalid device");
			return;
		}

		try {
			String type =
			normalizeSocialMediaType(mediaType);

			JSONObject body =
			new JSONObject();

			body.put(
			"source_strategy",
			"local_addon"
			);

			body.put(
			"media_type",
			type
			);

			body.put(
			"tmdb_id",
			tmdbId
			);

			body.put(
			"device_id",
			deviceId.trim()
			);

			body.put(
			"device_name",
			deviceName != null
			? deviceName
			: ""
			);

			if (title != null && !title.trim().isEmpty()) {
				body.put("title", title.trim());
			}

			if (showTitle != null && !showTitle.trim().isEmpty()) {
				body.put("show_title", showTitle.trim());
			}

			if (posterUrl != null && !posterUrl.trim().isEmpty()) {
				body.put("poster_url", posterUrl.trim());
			}

			if (backdropUrl != null && !backdropUrl.trim().isEmpty()) {
				body.put("backdrop_url", backdropUrl.trim());
			}

			if (releaseDate != null && !releaseDate.trim().isEmpty()) {
				body.put("release_date", releaseDate.trim());
			}

			if (releaseYear > 0) {
				body.put("year", releaseYear);
			}

			if (quality != null && !quality.trim().isEmpty()) {
				body.put("quality", quality.trim());
			}

			if (fileSize > 0L) {
				body.put("file_size", fileSize);
			}

			if (mimeType != null && !mimeType.trim().isEmpty()) {
				body.put("mime_type", mimeType.trim());
			}

			if (container != null && !container.trim().isEmpty()) {
				body.put("container", container.trim());
			}

			if ("tv".equals(type)) {
				if (seasonNumber < 0 || episodeNumber <= 0) {
					callback.onError("Invalid episode");
					return;
				}

				body.put(
				"season_number",
				seasonNumber
				);

				body.put(
				"episode_number",
				episodeNumber
				);

				if (episodeTmdbId > 0) {
					body.put(
					"episode_tmdb_id",
					episodeTmdbId
					);
				}

				if (episodeTitle != null && !episodeTitle.trim().isEmpty()) {
					body.put(
					"episode_title",
					episodeTitle.trim()
					);
				}

				if (stillUrl != null && !stillUrl.trim().isEmpty()) {
					body.put(
					"still_url",
					stillUrl.trim()
					);
				}
			}

			requestProfileJson(
			"POST",
			"downloads/prepare",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);

		} catch (Exception e) {
			callback.onError(
			cleanError(e)
			);
		}
	}

	public void getDownloads(
	String deviceId,
	int page,
	int perPage,
	Callback<JSONObject> callback
	) {
		if (
		deviceId == null ||
		deviceId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid device"
			);
			return;
		}
		
		if (page < 1) {
			page = 1;
		}
		
		if (perPage < 1) {
			perPage = 20;
		}
		
		String path =
		"downloads?device_id="
		+ encode(deviceId.trim())
		+ "&page="
		+ page
		+ "&per_page="
		+ perPage;
		
		requestProfileJson(
		"GET",
		path,
		null,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json)
			throws Exception {
				
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	public void refreshDownloadUrl(
	String downloadId,
	String deviceId,
	String deviceName,
	Callback<JSONObject> callback
	) {
		if (
		downloadId == null ||
		downloadId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid download"
			);
			return;
		}
		
		if (
		deviceId == null ||
		deviceId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid device"
			);
			return;
		}
		
		try {
			JSONObject body =
			new JSONObject();
			
			body.put(
			"device_id",
			deviceId.trim()
			);
			
			body.put(
			"device_name",
			deviceName != null
			? deviceName
			: ""
			);
			
			requestProfileJson(
			"POST",
			"downloads/"
			+ encode(downloadId.trim())
			+ "/refresh-url",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(
			cleanError(e)
			);
		}
	}
	
	
	public void updateDownloadStatus(
	String downloadId,
	String deviceId,
	String status,
	Callback<JSONObject> callback
	) {
		if (
		downloadId == null ||
		downloadId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid download"
			);
			return;
		}
		
		if (
		deviceId == null ||
		deviceId.trim().isEmpty()
		) {
			callback.onError(
			"Invalid device"
			);
			return;
		}
		
		String cleanStatus =
		status != null
		? status.trim()
		: "";
		
		if (
		!"started".equals(cleanStatus) &&
		!"completed".equals(cleanStatus) &&
		!"failed".equals(cleanStatus) &&
		!"deleted".equals(cleanStatus)
		) {
			callback.onError(
			"Invalid download status"
			);
			return;
		}
		
		try {
			JSONObject body =
			new JSONObject();
			
			body.put(
			"device_id",
			deviceId.trim()
			);
			
			body.put(
			"status",
			cleanStatus
			);
			
			requestProfileJson(
			"POST",
			"downloads/"
			+ encode(downloadId.trim())
			+ "/status",
			body,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(
			cleanError(e)
			);
		}
	}
	


	// ============================================================
	// SOCIAL — MEDIA COMMENTS
	//
	// All social routes are authenticated and profile-aware.
	// The selected profile is carried only in
	// X-Streamix-Profile-Id.
	// ============================================================

	public void getMediaComments(
	String mediaType,
	int tmdbId,
	int page,
	int perPage,
	Callback<JSONObject> callback
	) {
		String type = normalizeSocialMediaType(mediaType);

		if (tmdbId <= 0) {
			callback.onError("Invalid media");
			return;
		}

		int safePage = Math.max(1, page);
		int safePerPage = Math.min(50, Math.max(1, perPage));

		String path =
		"media/comments?media_type="
		+ encode(type)
		+ "&tmdb_id="
		+ tmdbId
		+ "&page="
		+ safePage
		+ "&per_page="
		+ safePerPage;

		requestProfileObject(
		"GET",
		path,
		null,
		callback
		);
	}

	public void createMediaComment(
	String mediaType,
	int tmdbId,
	String bodyText,
	long parentCommentId,
	Callback<JSONObject> callback
	) {
		if (tmdbId <= 0) {
			callback.onError("Invalid media");
			return;
		}

		String cleanBody =
		bodyText != null
		? bodyText.trim()
		: "";

		if (cleanBody.isEmpty()) {
			callback.onError("Write a comment first");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put(
			"media_type",
			normalizeSocialMediaType(mediaType)
			);
			body.put("tmdb_id", tmdbId);
			body.put("body", cleanBody);

			if (parentCommentId > 0) {
				body.put(
				"parent_comment_id",
				parentCommentId
				);
			} else {
				body.put(
				"parent_comment_id",
				JSONObject.NULL
				);
			}

			requestProfileObject(
			"POST",
			"media/comments",
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void getMediaCommentThread(
	long commentId,
	Callback<JSONObject> callback
	) {
		if (commentId <= 0) {
			callback.onError("Invalid comment");
			return;
		}

		requestProfileObject(
		"GET",
		"media/comments/"
		+ commentId
		+ "/thread",
		null,
		callback
		);
	}

	public void updateMediaComment(
	long commentId,
	String bodyText,
	Callback<JSONObject> callback
	) {
		if (commentId <= 0) {
			callback.onError("Invalid comment");
			return;
		}

		String cleanBody =
		bodyText != null
		? bodyText.trim()
		: "";

		if (cleanBody.isEmpty()) {
			callback.onError("Comment cannot be empty");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("body", cleanBody);

			requestProfileObject(
			"PATCH",
			"media/comments/" + commentId,
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void deleteMediaComment(
	long commentId,
	Callback<JSONObject> callback
	) {
		if (commentId <= 0) {
			callback.onError("Invalid comment");
			return;
		}

		requestProfileObject(
		"DELETE",
		"media/comments/" + commentId,
		null,
		callback
		);
	}

	public void reportMediaComment(
	long commentId,
	String reason,
	Callback<JSONObject> callback
	) {
		if (commentId <= 0) {
			callback.onError("Invalid comment");
			return;
		}

		String cleanReason =
		reason != null
		? reason.trim()
		: "";

		if (cleanReason.length() < 3) {
			callback.onError("Enter a report reason");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("reason", cleanReason);

			requestProfileObject(
			"POST",
			"media/comments/"
			+ commentId
			+ "/report",
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}


	// ============================================================
	// SOCIAL — COMMUNITY
	// ============================================================

	public void getCommunityFeed(
	int page,
	int perPage,
	Callback<JSONObject> callback
	) {
		int safePage = Math.max(1, page);
		int safePerPage = Math.min(50, Math.max(1, perPage));

		requestProfileObject(
		"GET",
		"community/feed?page="
		+ safePage
		+ "&per_page="
		+ safePerPage,
		null,
		callback
		);
	}

	public void createCommunityPost(
	String bodyText,
	String mediaType,
	int tmdbId,
	Callback<JSONObject> callback
	) {
		String cleanBody =
		bodyText != null
		? bodyText.trim()
		: "";

		if (cleanBody.isEmpty()) {
			callback.onError("Write something first");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("body", cleanBody);

			if (tmdbId > 0) {
				body.put(
				"media_type",
				normalizeSocialMediaType(mediaType)
				);
				body.put("tmdb_id", tmdbId);
			} else {
				body.put("media_type", JSONObject.NULL);
				body.put("tmdb_id", JSONObject.NULL);
			}

			requestProfileObject(
			"POST",
			"community/posts",
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void getCommunityPost(
	long postId,
	Callback<JSONObject> callback
	) {
		if (postId <= 0) {
			callback.onError("Invalid post");
			return;
		}

		requestProfileObject(
		"GET",
		"community/posts/" + postId,
		null,
		callback
		);
	}

	public void updateCommunityPost(
	long postId,
	String bodyText,
	Callback<JSONObject> callback
	) {
		if (postId <= 0) {
			callback.onError("Invalid post");
			return;
		}

		String cleanBody =
		bodyText != null
		? bodyText.trim()
		: "";

		if (cleanBody.isEmpty()) {
			callback.onError("Post cannot be empty");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("body", cleanBody);

			requestProfileObject(
			"PATCH",
			"community/posts/" + postId,
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void deleteCommunityPost(
	long postId,
	Callback<JSONObject> callback
	) {
		if (postId <= 0) {
			callback.onError("Invalid post");
			return;
		}

		requestProfileObject(
		"DELETE",
		"community/posts/" + postId,
		null,
		callback
		);
	}

	public void reportCommunityPost(
	long postId,
	String reason,
	Callback<JSONObject> callback
	) {
		if (postId <= 0) {
			callback.onError("Invalid post");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put(
			"reason",
			reason != null ? reason.trim() : ""
			);

			requestProfileObject(
			"POST",
			"community/posts/"
			+ postId
			+ "/report",
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void getCommunityComments(
	long postId,
	int page,
	int perPage,
	Callback<JSONObject> callback
	) {
		if (postId <= 0) {
			callback.onError("Invalid post");
			return;
		}

		int safePage = Math.max(1, page);
		int safePerPage = Math.min(50, Math.max(1, perPage));

		requestProfileObject(
		"GET",
		"community/posts/"
		+ postId
		+ "/comments?page="
		+ safePage
		+ "&per_page="
		+ safePerPage,
		null,
		callback
		);
	}

	public void createCommunityComment(
	long postId,
	String bodyText,
	long parentCommentId,
	Callback<JSONObject> callback
	) {
		if (postId <= 0) {
			callback.onError("Invalid post");
			return;
		}

		String cleanBody =
		bodyText != null
		? bodyText.trim()
		: "";

		if (cleanBody.isEmpty()) {
			callback.onError("Write a comment first");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("body", cleanBody);

			if (parentCommentId > 0) {
				body.put(
				"parent_comment_id",
				parentCommentId
				);
			} else {
				body.put(
				"parent_comment_id",
				JSONObject.NULL
				);
			}

			requestProfileObject(
			"POST",
			"community/posts/"
			+ postId
			+ "/comments",
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void getCommunityCommentThread(
	long commentId,
	Callback<JSONObject> callback
	) {
		if (commentId <= 0) {
			callback.onError("Invalid comment");
			return;
		}

		requestProfileObject(
		"GET",
		"community/comments/"
		+ commentId
		+ "/thread",
		null,
		callback
		);
	}

	public void updateCommunityComment(
	long commentId,
	String bodyText,
	Callback<JSONObject> callback
	) {
		if (commentId <= 0) {
			callback.onError("Invalid comment");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put(
			"body",
			bodyText != null ? bodyText.trim() : ""
			);

			requestProfileObject(
			"PATCH",
			"community/comments/" + commentId,
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void deleteCommunityComment(
	long commentId,
	Callback<JSONObject> callback
	) {
		if (commentId <= 0) {
			callback.onError("Invalid comment");
			return;
		}

		requestProfileObject(
		"DELETE",
		"community/comments/" + commentId,
		null,
		callback
		);
	}

	public void reportCommunityComment(
	long commentId,
	String reason,
	Callback<JSONObject> callback
	) {
		if (commentId <= 0) {
			callback.onError("Invalid comment");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put(
			"reason",
			reason != null ? reason.trim() : ""
			);

			requestProfileObject(
			"POST",
			"community/comments/"
			+ commentId
			+ "/report",
			body,
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}


	// ============================================================
	// PLAYBACK LEASES — AUTHENTICATED PHP CONTROL PLANE
	// ============================================================

	/**
	 * Starts or idempotently reacquires playback through the PHP API.
	 * The caller owns the playback_session_id and must keep it stable
	 * for the lifetime of the PlayerActivity.
	 */
	public void startPlayback(
	JSONObject body,
	Callback<JSONObject> callback
	) {
		JSONObject safeBody = body != null ? body : new JSONObject();
		requestProfileJsonWithTimeout(
		"POST",
		"playback/start",
		safeBody,
		PLAYBACK_READ_TIMEOUT,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}

	/** Refreshes the lease and returns a renewed signed playback URL. */
	public void heartbeatPlayback(
	String leaseId,
	Callback<JSONObject> callback
	) {
		String id = leaseId != null ? leaseId.trim() : "";
		if (id.isEmpty()) {
			callback.onError("PLAYBACK_LEASE_MISSING: Playback lease is unavailable.");
			return;
		}
		requestProfileJson(
		"POST",
		"playback/" + encode(id) + "/heartbeat",
		new JSONObject(),
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}

	/**
	 * Atomically switches quality/source or episode while retaining the
	 * existing lease/concurrency slot. Body fields are intentionally
	 * flexible so PlayerActivity can send quality or episode identity.
	 */
	public void switchPlayback(
	String leaseId,
	JSONObject body,
	Callback<JSONObject> callback
	) {
		String id = leaseId != null ? leaseId.trim() : "";
		if (id.isEmpty()) {
			callback.onError("PLAYBACK_LEASE_MISSING: Playback lease is unavailable.");
			return;
		}
		requestProfileJsonWithTimeout(
		"POST",
		"playback/" + encode(id) + "/switch",
		body != null ? body : new JSONObject(),
		PLAYBACK_READ_TIMEOUT,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}

	/** Explicitly releases an active lease. Lease expiry remains the fallback. */
	public void releasePlayback(
	String leaseId,
	Callback<JSONObject> callback
	) {
		String id = leaseId != null ? leaseId.trim() : "";
		if (id.isEmpty()) {
			callback.onSuccess(new JSONObject());
			return;
		}
		requestProfileJson(
		"DELETE",
		"playback/" + encode(id),
		null,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				if (json == null || json.trim().isEmpty()) {
					return new JSONObject().put("status", true);
				}
				return new JSONObject(json);
			}
		},
		callback
		);
	}

	// ============================================================
	// PAYMENTS — RAW ANDROID CHECKOUT BRIDGE
	// ============================================================

	// ---------------------------------------------------------------
	// Daily rewards (server-authoritative)
	// ---------------------------------------------------------------

	private Parser<JSONObject> rewardsParser() {
		return new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json) throws Exception {
				return new JSONObject(json);
			}
		};
	}

	/** Today's tasks, streak and free-download credits. */
	public void getRewards(Callback<JSONObject> callback) {
		requestJson("GET", "rewards", null, true, rewardsParser(), callback);
	}

	/** Marks today's check-in task as done. */
	public void rewardsCheckIn(Callback<JSONObject> callback) {
		requestJson("POST", "rewards/checkin", new JSONObject(), true, rewardsParser(), callback);
	}

	/** Reports watch time. The server validates and caps it per day. */
	public void rewardsReportWatch(int seconds, Callback<JSONObject> callback) {
		try {
			JSONObject body = new JSONObject();
			body.put("seconds", Math.max(0, seconds));
			requestJson("POST", "rewards/watch", body, true, rewardsParser(), callback);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	/** Turns a finished day into one free download credit. */
	public void rewardsClaim(Callback<JSONObject> callback) {
		requestJson("POST", "rewards/claim", new JSONObject(), true, rewardsParser(), callback);
	}

	public void getSubscriptionPlans(
	Callback<JSONObject> callback
	) {
		requestJson(
		"GET",
		"subscription/plans",
		null,
		false,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json)
			throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}

	/**
	 * Legacy overload. New Android code should always call the explicit-provider
	 * overload below. Leaving provider empty intentionally delegates only to the
	 * backend's documented legacy payment_provider fallback.
	 */
	public void createSubscriptionCheckout(
	int planId,
	Callback<JSONObject> callback
	) {
		createSubscriptionCheckout(planId, "", callback);
	}

	/**
	 * Create a server-authoritative subscription checkout. Android supplies only
	 * plan identity + provider. Amount and currency are never sent by Android.
	 */
	public void createSubscriptionCheckout(
	int planId,
	String provider,
	Callback<JSONObject> callback
	) {
		if (planId <= 0) {
			callback.onError("Invalid subscription plan");
			return;
		}

		String normalizedProvider = normalizePaymentProvider(provider);
		if (provider != null && !provider.trim().isEmpty() && normalizedProvider.isEmpty()) {
			callback.onError("Invalid payment provider");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("planId", planId);

			if (!normalizedProvider.isEmpty()) {
				body.put("provider", normalizedProvider);
			}

			requestJson(
			"POST",
			"subscription/checkout",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	/** Legacy verification overload retained for existing callers. */
	public void verifySubscriptionCheckout(
	String checkoutReference,
	Callback<JSONObject> callback
	) {
		verifySubscriptionCheckout(
		checkoutReference,
		"",
		"subscription",
		callback
		);
	}

	/**
	 * Verify a subscription checkout against server-owned payment state.
	 * Provider/purpose are identity hints only; amount and currency are never
	 * supplied by Android.
	 */
	public void verifySubscriptionCheckout(
	String checkoutReference,
	String provider,
	String purpose,
	Callback<JSONObject> callback
	) {
		String reference = checkoutReference != null ? checkoutReference.trim() : "";
		if (reference.isEmpty()) {
			callback.onError("Missing checkout reference");
			return;
		}

		String normalizedProvider = normalizePaymentProvider(provider);
		if (provider != null && !provider.trim().isEmpty() && normalizedProvider.isEmpty()) {
			callback.onError("Invalid payment provider");
			return;
		}

		String normalizedPurpose =
		purpose != null
		? purpose.trim().toLowerCase(java.util.Locale.US)
		: "";

		if (!normalizedPurpose.isEmpty() && !"subscription".equals(normalizedPurpose)) {
			callback.onError("Invalid payment purpose");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("checkoutReference", reference);
			if (!normalizedProvider.isEmpty()) body.put("provider", normalizedProvider);
			body.put("purpose", "subscription");

			requestJson(
			"POST",
			"subscription/verify",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	/** Legacy overload retained for old callers. */
	public void createDownloadPurchaseCheckout(
	String mediaType,
	int tmdbId,
	int seasonNumber,
	int episodeNumber,
	int episodeTmdbId,
	Callback<JSONObject> callback
	) {
		createDownloadPurchaseCheckout(
		"",
		mediaType,
		tmdbId,
		seasonNumber,
		episodeNumber,
		episodeTmdbId,
		callback
		);
	}

	/**
	 * Create an exact movie/episode download checkout for a selected provider.
	 * Android never sends price or currency; the backend derives both.
	 */
	public void createDownloadPurchaseCheckout(
	String provider,
	String mediaType,
	int tmdbId,
	int seasonNumber,
	int episodeNumber,
	int episodeTmdbId,
	Callback<JSONObject> callback
	) {
		if (tmdbId <= 0) {
			callback.onError("Invalid media");
			return;
		}

		String normalizedProvider = normalizePaymentProvider(provider);
		if (provider != null && !provider.trim().isEmpty() && normalizedProvider.isEmpty()) {
			callback.onError("Invalid payment provider");
			return;
		}

		try {
			String type = normalizeSocialMediaType(mediaType);

			JSONObject body = new JSONObject();
			body.put("media_type", type);
			body.put("tmdb_id", tmdbId);

			if (!normalizedProvider.isEmpty()) {
				body.put("provider", normalizedProvider);
			}

			if ("tv".equals(type)) {
				body.put("season_number", seasonNumber);
				body.put("episode_number", episodeNumber);

				if (episodeTmdbId > 0) {
					body.put(
					"episode_tmdb_id",
					episodeTmdbId
					);
				}
			}

			requestJson(
			"POST",
			"downloads/purchase/checkout",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	/** Legacy verification overload retained for existing callers. */
	public void verifyDownloadPurchaseCheckout(
	String checkoutReference,
	Callback<JSONObject> callback
	) {
		verifyDownloadPurchaseCheckout(
		checkoutReference,
		"",
		"download",
		callback
		);
	}

	/**
	 * Verify a paid-download checkout before DownloadActivity rechecks access.
	 * Entitlement still comes exclusively from /downloads/access.
	 */
	public void verifyDownloadPurchaseCheckout(
	String checkoutReference,
	String provider,
	String purpose,
	Callback<JSONObject> callback
	) {
		String reference = checkoutReference != null ? checkoutReference.trim() : "";
		if (reference.isEmpty()) {
			callback.onError("Missing checkout reference");
			return;
		}

		String normalizedProvider = normalizePaymentProvider(provider);
		if (provider != null && !provider.trim().isEmpty() && normalizedProvider.isEmpty()) {
			callback.onError("Invalid payment provider");
			return;
		}

		String normalizedPurpose =
		purpose != null
		? purpose.trim().toLowerCase(java.util.Locale.US)
		: "";

		if (!normalizedPurpose.isEmpty() && !"download".equals(normalizedPurpose)) {
			callback.onError("Invalid payment purpose");
			return;
		}

		try {
			JSONObject body = new JSONObject();
			body.put("checkoutReference", reference);
			if (!normalizedProvider.isEmpty()) body.put("provider", normalizedProvider);
			body.put("purpose", "download");

			requestJson(
			"POST",
			"downloads/purchase/verify",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);

		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	private String normalizePaymentProvider(String provider) {
		String value = provider != null
		? provider.trim().toLowerCase(java.util.Locale.US)
		: "";

		if ("lemon_squeezy".equals(value) || "lemon-squeezy".equals(value)) {
			value = "lemonsqueezy";
		}

		if (value.isEmpty()) return "";
		if ("paystack".equals(value) || "lemonsqueezy".equals(value)) return value;
		return "";
	}

	private void requestProfileObject(
	String method,
	String path,
	JSONObject body,
	Callback<JSONObject> callback
	) {
		requestProfileJson(
		method,
		path,
		body,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json)
			throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}

	private String normalizeSocialMediaType(
	String mediaType
	) {
		if (
		mediaType != null
		&& "tv".equalsIgnoreCase(
		mediaType.trim()
		)
		) {
			return "tv";
		}

		return "movie";
	}


	// ============================================================
	// STREAMIX SHARE V1 — OFFLINE PEER TRANSFER CONTROL PLANE
	// ============================================================

	public void claimLocalDownloadCopy(
	String downloadId,
	String deviceId,
	String deviceName,
	long fileSize,
	String sha256,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("device_id", deviceId != null ? deviceId.trim() : "");
			body.put("file_size", fileSize);
			body.put("sha256", sha256 != null ? sha256.trim().toLowerCase(Locale.US) : "");
			if (deviceName != null && !deviceName.trim().isEmpty()) {
				body.put("device_name", deviceName.trim());
			}
			requestProfileObject(
				"POST",
				"downloads/" + encode(downloadId != null ? downloadId.trim() : "") + "/claim-local-copy",
				body,
				callback
			);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void createDownloadShare(
	String downloadId,
	String deviceId,
	long fileSize,
	String sha256,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("download_id", downloadId != null ? downloadId.trim() : "");
			body.put("device_id", deviceId != null ? deviceId.trim() : "");
			body.put("file_size", fileSize);
			body.put("sha256", sha256 != null ? sha256.trim().toLowerCase(Locale.US) : "");
			requestProfileObject("POST", "downloads/shares", body, callback);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void resolveDownloadShare(
	String pairingCode,
	String pairingToken,
	String deviceId,
	String deviceName,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("pairing_code", pairingCode != null ? pairingCode.trim() : "");
			if (pairingToken != null && !pairingToken.trim().isEmpty()) {
				body.put("pairing_token", pairingToken.trim());
			}
			body.put("device_id", deviceId != null ? deviceId.trim() : "");
			if (deviceName != null && !deviceName.trim().isEmpty()) {
				body.put("device_name", deviceName.trim());
			}
			requestProfileObject("POST", "downloads/shares/resolve", body, callback);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void acceptDownloadShare(
	String shareId,
	String deviceId,
	String deviceName,
	String resolveToken,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("device_id", deviceId != null ? deviceId.trim() : "");
			if (deviceName != null && !deviceName.trim().isEmpty()) body.put("device_name", deviceName.trim());
			body.put("resolve_token", resolveToken != null ? resolveToken.trim() : "");
			requestProfileObject("POST", "downloads/shares/" + encode(shareId) + "/accept", body, callback);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void markDownloadShareTransferring(
	String shareId,
	String deviceId,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("device_id", deviceId != null ? deviceId.trim() : "");
			requestProfileObject("POST", "downloads/shares/" + encode(shareId) + "/transferring", body, callback);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void completeDownloadShare(
	String shareId,
	String deviceId,
	long receivedBytes,
	String sha256,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("device_id", deviceId != null ? deviceId.trim() : "");
			body.put("received_bytes", receivedBytes);
			body.put("sha256", sha256 != null ? sha256.trim().toLowerCase(Locale.US) : "");
			requestProfileObject("POST", "downloads/shares/" + encode(shareId) + "/complete", body, callback);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void cancelDownloadShare(
	String shareId,
	String deviceId,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("device_id", deviceId != null ? deviceId.trim() : "");
			requestProfileObject("POST", "downloads/shares/" + encode(shareId) + "/cancel", body, callback);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void failDownloadShare(
	String shareId,
	String deviceId,
	String reason,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("device_id", deviceId != null ? deviceId.trim() : "");
			body.put("reason", reason != null ? reason.trim() : "unknown");
			requestProfileObject("POST", "downloads/shares/" + encode(shareId) + "/fail", body, callback);
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}

	public void getDownloadShareStatus(
	String shareId,
	String deviceId,
	Callback<JSONObject> callback
	) {
		String path = "downloads/shares/" + encode(shareId)
			+ "?device_id=" + encode(deviceId != null ? deviceId.trim() : "");
		requestProfileObject("GET", path, null, callback);
	}

	public void getDownloadShareQuota(
	Callback<JSONObject> callback
	) {
		requestProfileObject("GET", "downloads/shares/quota", null, callback);
	}

	// ============================================================
	// ACCOUNT DEVICES
	//
	// Device registration is account-level, not profile-level.
	// These calls deliberately use requestJson() instead of
	// requestProfileJson(), so X-Streamix-Profile-Id is not sent.
	// ============================================================
	
	public void getDevices(
	Callback<JSONObject> callback
	) {
		requestJson(
		"GET",
		"devices",
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json)
			throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	public void removeDevice(
	int deviceId,
	Callback<JSONObject> callback
	) {
		if (deviceId <= 0) {
			callback.onError("Invalid device");
			return;
		}
		
		requestJson(
		"DELETE",
		"devices/" + deviceId,
		null,
		true,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(String json)
			throws Exception {
				return new JSONObject(json);
			}
		},
		callback
		);
	}
	
	// ============================================================
	// TV PAIRING
	// ============================================================
	
	public void approveTvPairingByCode(
	String pairingCode,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("pairing_code", pairingCode);
			
			requestJson(
			"POST",
			"tv/pairing/approve",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	
	public void approveTvPairingByToken(
	String pairingToken,
	Callback<JSONObject> callback
	) {
		try {
			JSONObject body = new JSONObject();
			body.put("pairing_token", pairingToken);
			
			requestJson(
			"POST",
			"tv/pairing/approve",
			body,
			true,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(String json)
				throws Exception {
					return new JSONObject(json);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	
	// ============================================================
	// SEARCH
	// ============================================================
	
	public void getTrendingSearches(
	Callback<ArrayList<String>> callback
	) {
		requestJson(
		"GET",
		"search/trending?limit=6",
		null,
		false,
		new Parser<ArrayList<String>>() {
			@Override
			public ArrayList<String> parse(String json)
			throws Exception {
				ArrayList<String> list =
				new ArrayList<>();
				
				JSONObject root =
				new JSONObject(json);
				
				JSONArray array = null;
				
				Object data =
				root.opt("data");
				
				if (data instanceof JSONArray) {
					array = (JSONArray) data;
				}
				
				if (array == null) {
					array =
					root.optJSONArray("results");
				}
				
				if (array == null) {
					return list;
				}
				
				for (
				int i = 0;
				i < array.length();
				i++
				) {
					Object item =
					array.opt(i);
					
					if (item instanceof String) {
						String text =
						String.valueOf(item)
						.trim();
						
						if (!text.isEmpty()) {
							list.add(text);
						}
						
					} else if (
					item instanceof JSONObject
					) {
						JSONObject obj =
						(JSONObject) item;
						
						String text =
						obj.optString(
						"query",
						obj.optString(
						"term",
						obj.optString(
						"title",
						""
						)
						)
						).trim();
						
						if (!text.isEmpty()) {
							list.add(text);
						}
					}
				}
				
				return list;
			}
		},
		callback
		);
	}
	
	public void logSearchQuery(
	String query,
	Callback<Boolean> callback
	) {
		if (
		query == null
		|| query.trim().length() < 2
		) {
			callback.onSuccess(true);
			return;
		}
		
		try {
			JSONObject body = new JSONObject();
			body.put("query", query.trim());
			
			requestJson(
			"POST",
			"search/log",
			body,
			false,
			new Parser<Boolean>() {
				@Override
				public Boolean parse(String json)
				throws Exception {
					return true;
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(cleanError(e));
		}
	}
	


	private void putAuthDeviceFields(
	JSONObject body
	) throws Exception {
		if (body == null) {
			return;
		}

		boolean tv =
		(
		context.getResources()
		.getConfiguration()
		.uiMode
		& Configuration.UI_MODE_TYPE_MASK
		)
		== Configuration.UI_MODE_TYPE_TELEVISION;

		body.put(
		"device_id",
		getStableInstallationDeviceId()
		);

		body.put(
		"device_name",
		StreamixSession.getDeviceName()
		);

		body.put(
		"platform",
		tv ? "android_tv" : "android"
		);

		body.put(
		"device_type",
		tv ? "tv" : "mobile"
		);
	}

	private String getCurrentPlatform() {
		boolean tv =
		(
		context.getResources()
		.getConfiguration()
		.uiMode
		& Configuration.UI_MODE_TYPE_MASK
		)
		== Configuration.UI_MODE_TYPE_TELEVISION;

		return tv ? "android_tv" : "android";
	}

	private String getStableInstallationDeviceId() {
		return StreamixSession.getOrCreateInstallationDeviceId(context);
	}

	// ============================================================
	// AUTH RESPONSE HELPERS
	// ============================================================
	
	private void saveAuthFromResponse(
	JSONObject root
	) {
		if (root == null) {
			return;
		}
		
		String token =
		root.optString(
		"access_token",
		""
		);
		
		JSONObject data =
		root.optJSONObject(
		"data"
		);
		
		if (
		(token == null ||
		token.trim().isEmpty()) &&
		data != null
		) {
			token =
			data.optString(
			"access_token",
			""
			);
		}
		
		
		JSONObject user =
		extractUser(
		root
		);
		
		
		if (
		token != null &&
		!token.trim().isEmpty() &&
		user != null
		) {
			StreamixSession.saveAuth(
			context,
			token,
			user
			);
		}
		
		
		// ========================================================
		// PRIMARY PROFILE
		// ========================================================
		
		JSONObject primaryProfile =
		root.optJSONObject(
		"primary_profile"
		);
		
		
		if (
		primaryProfile == null &&
		data != null
		) {
			primaryProfile =
			data.optJSONObject(
			"primary_profile"
			);
		}
		
		
		/*
* Only select the primary automatically if
* Android currently has no active profile.
*
* Later, when the user switches to Kids,
* Family, etc., API refreshes must not
* silently reset them back to Primary.
*/		
		if (
		primaryProfile != null &&
		!StreamixSession.hasSelectedProfile(
		context
		)
		) {
			StreamixSession.saveSelectedProfile(
			context,
			primaryProfile
			);
		}
	}
	
	private JSONObject extractUser(
	JSONObject root
	) {
		if (root == null) return null;
		
		JSONObject user =
		root.optJSONObject("user");
		
		if (user != null) return user;
		
		JSONObject data =
		root.optJSONObject("data");
		
		if (data != null) {
			user =
			data.optJSONObject("user");
			
			if (user != null) {
				return user;
			}
		}
		
		return null;
	}
	
	// ============================================================
	// WATCHLIST PARSING
	// ============================================================
	
	private ArrayList<Movie> parseMovieListFromAnyResponse(
	String json
	) throws Exception {
		ArrayList<Movie> movies =
		new ArrayList<>();
		
		JSONObject root =
		new JSONObject(json);
		
		JSONArray array =
		root.optJSONArray("results");
		
		if (array == null) {
			array =
			root.optJSONArray("watchlist");
		}
		
		if (array == null) {
			array =
			root.optJSONArray("items");
		}
		
		Object data =
		root.opt("data");
		
		if (
		array == null
		&& data instanceof JSONArray
		) {
			array =
			(JSONArray) data;
		}
		
		if (
		array == null
		&& data instanceof JSONObject
		) {
			JSONObject dataObject =
			(JSONObject) data;
			
			array =
			dataObject.optJSONArray("results");
			
			if (array == null) {
				array =
				dataObject.optJSONArray(
				"watchlist"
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
		
		if (array == null) {
			return movies;
		}
		
		for (
		int i = 0;
		i < array.length();
		i++
		) {
			JSONObject item =
			array.optJSONObject(i);
			
			if (item == null) continue;
			
			Movie movie =
			parseMovieItem(item);
			
			if (movie != null) {
				movies.add(movie);
			}
		}
		
		return movies;
	}
	
	private Movie parseMovieItem(
	JSONObject item
	) {
		int tmdbId =
		item.optInt(
		"tmdb_id",
		item.optInt("id", 0)
		);
		
		String mediaType =
		item.optString(
		"media_type",
		"movie"
		);
		
		String title =
		item.optString(
		"title",
		""
		);
		
		if (title.trim().isEmpty()) {
			title =
			item.optString(
			"name",
			""
			);
		}
		
		if (
		tmdbId == 0
		|| title.trim().isEmpty()
		) {
			return null;
		}
		
		String overview =
		item.optString(
		"overview",
		""
		);
		
		String posterUrl =
		item.optString(
		"poster_url",
		""
		);
		
		String backdropUrl =
		item.optString(
		"backdrop_url",
		""
		);
		
		String releaseDate =
		item.optString(
		"release_date",
		""
		);
		
		if (
		releaseDate == null
		|| releaseDate.trim().isEmpty()
		|| releaseDate.equals("null")
		) {
			releaseDate =
			item.optString(
			"first_air_date",
			""
			);
		}
		
		if (
		releaseDate == null
		|| releaseDate.trim().isEmpty()
		|| releaseDate.equals("null")
		) {
			releaseDate =
			item.optString(
			"date",
			""
			);
		}
		
		double rating =
		item.optDouble(
		"rating",
		item.optDouble(
		"vote_average",
		0
		)
		);
		
		Movie movie =
		new Movie(
		tmdbId,
		mediaType,
		title,
		overview,
		posterUrl,
		backdropUrl,
		releaseDate,
		rating
		);
		
		movie.setBadgeText(
		item.optString(
		"badge_text",
		""
		)
		);
		
		movie.setQualityText(
		item.optString(
		"quality_text",
		""
		)
		);
		
		return movie;
	}
	
	// ============================================================
	// REQUEST CORE
	// ============================================================
	
	private <T> void requestJson(
	final String method,
	final String path,
	final JSONObject body,
	final boolean requiresAuth,
	final Parser<T> parser,
	final Callback<T> callback
	) {
		requestJson(
		method,
		path,
		body,
		requiresAuth,
		false,
		parser,
		callback
		);
	}
	
	private <T> void requestProfileJson(
	final String method,
	final String path,
	final JSONObject body,
	final Parser<T> parser,
	final Callback<T> callback
	) {
		requestJson(
		method,
		path,
		body,
		true,
		true,
		parser,
		callback
		);
	}


	private <T> void requestProfileJsonWithTimeout(
	final String method,
	final String path,
	final JSONObject body,
	final int readTimeoutMs,
	final Parser<T> parser,
	final Callback<T> callback
	) {
		requestJson(
		method,
		path,
		body,
		true,
		true,
		Math.max(1000, readTimeoutMs),
		parser,
		callback
		);
	}
	
	private <T> void requestJson(
	final String method,
	final String path,
	final JSONObject body,
	final boolean requiresAuth,
	final boolean profileAware,
	final Parser<T> parser,
	final Callback<T> callback
	) {
		requestJson(
		method,
		path,
		body,
		requiresAuth,
		profileAware,
		READ_TIMEOUT,
		parser,
		callback
		);
	}

	private <T> void requestJson(
	final String method,
	final String path,
	final JSONObject body,
	final boolean requiresAuth,
	final boolean profileAware,
	final int readTimeoutMs,
	final Parser<T> parser,
	final Callback<T> callback
	) {
		executor.execute(
		new Runnable() {
			@Override
			public void run() {
				try {
					String response = request(
					method,
					path,
					body,
					requiresAuth,
					profileAware,
					readTimeoutMs
					);
					final T result = parser.parse(response);
					mainHandler.post(new Runnable() {
						@Override
						public void run() {
							callback.onSuccess(result);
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
	
	private String request(
	String method,
	String path,
	JSONObject body,
	boolean requiresAuth,
	boolean profileAware,
	int readTimeoutMs
	) throws Exception {
		HttpURLConnection connection = null;
		
		try {
			URL url =
			new URL(
			buildUrl(path)
			);
			
			connection =
			(HttpURLConnection)
			url.openConnection();
			
			connection.setRequestMethod(method);
			connection.setConnectTimeout(CONNECT_TIMEOUT);
			connection.setReadTimeout(Math.max(1000, readTimeoutMs));
			
			connection.setRequestProperty(
			"Accept",
			"application/json"
			);
			
			connection.setRequestProperty(
			"Content-Type",
			"application/json"
			);
			
			if (requiresAuth) {
				String token =
				StreamixSession.getToken(
				context
				);
				
				if (
				token == null
				|| token.trim().isEmpty()
				) {
					throw new Exception(
					"Please login first"
					);
				}
				
				applyAuthHeaders(
					connection,
					token
				);
			}
			
			if (profileAware) {
				int profileId =
				StreamixSession
				.getSelectedProfileId(
				context
				);
				
				if (profileId > 0) {
					connection.setRequestProperty(
					PROFILE_HEADER,
					String.valueOf(
					profileId
					)
					);

					String profileToken =
					StreamixProfileAccess.getToken(profileId);

					if (profileToken != null && !profileToken.trim().isEmpty()) {
						connection.setRequestProperty(
						PROFILE_TOKEN_HEADER,
						profileToken.trim()
						);
					}
				}
			}
			
			if (
			body != null
			&& (
			"POST".equals(method)
			|| "PUT".equals(method)
			|| "PATCH".equals(method)
			)
			) {
				connection.setDoOutput(true);
				
				OutputStream outputStream =
				connection.getOutputStream();
				
				outputStream.write(
				body.toString()
				.getBytes("UTF-8")
				);
				
				outputStream.flush();
				outputStream.close();
			}
			
			int responseCode =
			connection.getResponseCode();
			
			InputStream inputStream;
			
			if (
			responseCode >= 200
			&& responseCode < 300
			) {
				inputStream =
				connection.getInputStream();
			} else {
				inputStream =
				connection.getErrorStream();
			}
			
			String response =
			readStream(inputStream);
			
			if (responseCode == 401) {
				if (requiresAuth) {
					/*
					 * HTTP 401 invalidates the online credential, not the device's
					 * downloaded library. Keep cached account/profile identity so
					 * offline playback remains available until the viewer signs in
					 * again. Explicit logout still performs a full StreamixSession.clear().
					 */
					StreamixSession.clearAuthenticationToken(
					context
					);

					throw new Exception(
					"Session expired. Please sign in again."
					);
				} else {
					throw new Exception(
					parseServerError(
					response,
					responseCode
					)
					);
				}
			}
			
			if (
			responseCode < 200
			|| responseCode >= 300
			) {
				throw new Exception(
				parseServerError(
				response,
				responseCode
				)
				);
			}
			
			return response;
			
		} finally {
			if (connection != null) {
				connection.disconnect();
			}
		}
	}
	
	/**
	 * Sends both authentication transports with the exact same Bearer token.
	 *
	 * Authorization remains the standards-based primary header.
	 * X-Streamix-Authorization is the Streamix transport fallback for hosting
	 * environments that strip Authorization before the request reaches PHP.
	 */
	private void applyAuthHeaders(
	HttpURLConnection connection,
	String rawToken
	) throws Exception {
		if (connection == null) {
			throw new Exception("Streamix connection is unavailable.");
		}

		String token =
		rawToken != null
		? rawToken.trim()
		: "";

		if (token.isEmpty()) {
			throw new Exception("Please login first");
		}

		String bearer = "Bearer " + token;

		connection.setRequestProperty(
			AUTHORIZATION_HEADER,
			bearer
		);

		connection.setRequestProperty(
			STREAMIX_AUTHORIZATION_HEADER,
			bearer
		);
	}

	private String buildUrl(
	String path
	) {
		String base =
		ApiConfig.getStreamixApiBaseUrl();
		
		if (!base.endsWith("/")) {
			base += "/";
		}
		
		if (path.startsWith("/")) {
			path =
			path.substring(1);
		}
		
		return base + path;
	}
	
	private String readStream(
	InputStream inputStream
	) throws Exception {
		if (inputStream == null) {
			return "";
		}
		
		BufferedReader reader =
		new BufferedReader(
		new InputStreamReader(
		inputStream
		)
		);
		
		StringBuilder builder =
		new StringBuilder();
		
		String line;
		
		while (
		(line = reader.readLine())
		!= null
		) {
			builder.append(line);
		}
		
		reader.close();
		
		return builder.toString();
	}
	
	private String parseServerError(
	String response,
	int responseCode
	) {
		try {
			JSONObject root =
			new JSONObject(response);
			
			String message =
			root.optString(
			"message",
			""
			);
			
			String error =
			root.optString(
			"error",
			""
			);
			
			String code =
			root.optString(
			"code",
			""
			);
			
			/*
			 * Progress conflict handling needs the machine-readable code.
			 * Preserve it even when the backend also supplied a message.
			 */
			String normalizedCode = code != null ? code.trim().toUpperCase(Locale.US) : "";
			boolean preserveCode =
			"PROGRESS_VERSION_CONFLICT".equals(normalizedCode)
			|| normalizedCode.startsWith("PLAYBACK_")
			|| normalizedCode.startsWith("STREAM_")
			|| normalizedCode.startsWith("PLAN_")
			|| normalizedCode.startsWith("SUBSCRIPTION_")
			|| normalizedCode.startsWith("PAYMENT_")
			|| normalizedCode.startsWith("PROFILE_")
			|| normalizedCode.startsWith("KIDS_")
			|| normalizedCode.startsWith("SHARE_")
			|| normalizedCode.contains("CONCURRENT_STREAM");
			if (preserveCode && !normalizedCode.isEmpty()) {
				String detail = !message.trim().isEmpty() ? message.trim() : error.trim();
				return normalizedCode + (!detail.isEmpty() ? ": " + detail : "");
			}
			
			if (!message.trim().isEmpty()) {
				return message;
			}
			
			if (!error.trim().isEmpty()) {
				return error;
			}
			
			if (!code.trim().isEmpty()) {
				return code;
			}
			
		} catch (Exception ignored) {
		}
		
		return "Server error " + responseCode;
	}

	private String cleanError(
	Exception e
	) {
		logDebugError(e);

		if (e == null) {
			return "Something went wrong. Please try again.";
		}

		if (e instanceof UnknownHostException
		|| e instanceof NoRouteToHostException) {
			return "No internet connection. Check your connection and try again.";
		}

		if (e instanceof SocketTimeoutException) {
			return "Streamix is taking longer than expected. Please try again.";
		}

		if (e instanceof ConnectException) {
			return "Streamix is temporarily unavailable. Please try again shortly.";
		}

		if (e instanceof SSLHandshakeException || e instanceof SSLException) {
			return "A secure connection to Streamix could not be established.";
		}

		String message = e.getMessage() == null ? "" : e.getMessage().trim();
		String lower = message.toLowerCase(Locale.US);

		if (lower.contains("please login first")
		|| lower.contains("please log in first")) {
			return "Please sign in to continue.";
		}

		if (lower.contains("session expired")
		|| lower.contains("unauthorized")) {
			return "Your session has expired. Please sign in again.";
		}

		if (lower.contains("timeout")
		|| lower.contains("timed out")
		|| lower.contains("etimedout")) {
			return "Streamix is taking longer than expected. Please try again.";
		}

		if (lower.contains("unable to resolve host")
		|| lower.contains("unknown host")
		|| lower.contains("name or service not known")) {
			return "No internet connection. Check your connection and try again.";
		}

		if (lower.contains("failed to connect")
		|| lower.contains("connection refused")
		|| lower.contains("connectexception")
		|| lower.contains("connection reset")
		|| lower.contains("network is unreachable")
		|| lower.contains("no route to host")) {
			return "Streamix is temporarily unavailable. Please try again shortly.";
		}

		String upper = message.toUpperCase(Locale.US);
		if (upper.startsWith("PLAYBACK_")
		|| upper.startsWith("STREAM_")
		|| upper.startsWith("PLAN_")
		|| upper.startsWith("SUBSCRIPTION_")
		|| upper.startsWith("PAYMENT_")
		|| upper.startsWith("PROFILE_")
		|| upper.startsWith("KIDS_")
		|| upper.startsWith("PROGRESS_VERSION_CONFLICT")
		|| upper.contains("CONCURRENT_STREAM")) {
			return message;
		}

		if (isSafeUserMessage(message)) {
			return message;
		}

		return "Something went wrong. Please try again.";
	}

	private void logDebugError(Exception e) {
		if (ApiConfig.DEBUG_NETWORK_ERRORS && e != null) {
			Log.e("StreamixNetwork", "API request failed", e);
		}
	}

	private boolean isSafeUserMessage(String message) {
		if (message == null || message.trim().isEmpty()) {
			return false;
		}

		String text = message.trim();
		String lower = text.toLowerCase(Locale.US);

		if (lower.contains("http://")
		|| lower.contains("https://")
		|| lower.contains("api.streamix-app.online")
		|| lower.contains("java.")
		|| lower.contains("exception")
		|| lower.contains("socket")
		|| lower.contains("localhost")
		|| lower.contains("127.0.0.1")
		|| lower.contains("failed to connect")
		|| lower.contains("from /")
		|| lower.contains("(port ")
		|| lower.contains("stack trace")
		|| lower.contains("/var/")
		|| lower.contains("/home/")) {
			return false;
		}

		if (text.matches(".*\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b.*")) {
			return false;
		}

		return text.length() <= 180;
	}
	
	private String encode(
	String value
	) {
		try {
			return URLEncoder.encode(
			value,
			"UTF-8"
			);
		} catch (Exception e) {
			return "";
		}
	}
	
	public void shutdown() {
		executor.shutdownNow();
	}
	
	/*
	 * Used by the player after queuing its final progress write.
	 * Existing queued network work is allowed to finish.
	 */
	public void shutdownGracefully() {
		executor.shutdown();
	}
	
	public void startTvPairing(
	String deviceName,
	String deviceUid,
	Callback<JSONObject> callback
	) {
		if (
		deviceUid == null
		|| deviceUid.trim().isEmpty()
		) {
			callback.onError(
			"TV device identity is missing."
			);
			return;
		}
		
		try {
			JSONObject body =
			new JSONObject();
			
			body.put(
			"device_name",
			deviceName != null
			&& !deviceName.trim().isEmpty()
			? deviceName.trim()
			: "Streamix TV"
			);
			
			body.put(
			"device_uid",
			deviceUid.trim()
			);
			
			body.put(
			"platform",
			"android_tv"
			);
			
			requestJson(
			"POST",
			"tv/pairing/start",
			body,
			false,
			new Parser<JSONObject>() {
				@Override
				public JSONObject parse(
				String json
				) throws Exception {
					return new JSONObject(
					json
					);
				}
			},
			callback
			);
			
		} catch (Exception e) {
			callback.onError(
			cleanError(
			e
			)
			);
		}
	}
	
	
	public void getTvPairingStatus(
	String pairingSessionId,
	Callback<JSONObject> callback
	) {
		if (
		pairingSessionId == null
		|| pairingSessionId
		.trim()
		.isEmpty()
		) {
			callback.onError(
			"Pairing session is missing."
			);
			return;
		}
		
		String path =
		"tv/pairing/status?pairing_session_id="
		+ encode(
		pairingSessionId.trim()
		);
		
		requestJson(
		"GET",
		path,
		null,
		false,
		new Parser<JSONObject>() {
			@Override
			public JSONObject parse(
			String json
			) throws Exception {
				return new JSONObject(
				json
				);
			}
		},
		callback
		);
	}
	
}
