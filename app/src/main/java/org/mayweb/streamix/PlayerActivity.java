package org.mayweb.streamix;

import org.mayweb.streamix.youtube.StreamixYouTubePlayerHost;
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants;

import android.animation.*;
import android.app.*;
import android.app.Activity;
import android.app.DialogFragment;
import android.app.Fragment;
import android.app.FragmentManager;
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
import com.airbnb.lottie.*;
import java.io.*;
import java.text.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.preload.PlaybackPreloader;
import org.mayweb.streamix.torrent.LocalTorrentPlaybackResolver;
import org.mayweb.streamix.torrent.TorrServerFileResolver;
import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.playback.StreamixMediaRouter;
import org.mayweb.streamix.metadata.TmdbImdbResolver;
import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.remote.StreamixRemoteMedia;
import org.mayweb.streamix.remote.StreamixRemoteProtocol;
import org.mayweb.streamix.subtitle.OpenSubtitlesClient;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.appcompat.app.AppCompatActivity;

import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import org.mayweb.streamix.youtube.YouTubeAddonClient;
import org.mayweb.streamix.youtube.YouTubeParser;
import org.mayweb.streamix.youtube.YouTubePlayerLauncher;
import org.mayweb.streamix.youtube.YouTubeResume;
import org.mayweb.streamix.youtube.YouTubeStream;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.audio.AudioCapabilities;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.session.MediaSession;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerNotificationManager;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;

public class PlayerActivity extends AppCompatActivity {
	
	private StreamixMedia3Player mediaPlayer;
	
	/*
	 * Audio renderer policy:
	 * - Prefer FFmpeg so AAC Main / other device-problematic audio can play.
	 * - If FFmpeg itself fails for a specific source, disable only that failed
	 *   FFmpeg renderer and retry the SAME source through the platform renderer.
	 * - The disabled renderer is restored automatically when a new source is
	 *   opened, so one unusual file cannot poison the rest of the player session.
	 */
	private DefaultTrackSelector media3TrackSelector;
	private int disabledFailedAudioRendererIndex = -1;
	private boolean failedAudioRendererFallbackAttempted = false;
	
	// ============================================================
	// MEDIA3 SESSION / CACHE / NETWORK RECOVERY
	// ============================================================
	private static final String PLAYBACK_NOTIFICATION_CHANNEL_ID = "streamix_playback";
	private static final int PLAYBACK_NOTIFICATION_ID = 7307;
	private static final long MEDIA_CACHE_DEFAULT_BYTES = 512L * 1024L * 1024L;
	private static final String MEDIA_CACHE_FOLDER = "streamix_media_cache";
	
	private static SimpleCache sharedMediaCache;
	private static long sharedMediaCacheMaxBytes = -1L;
	private static StandaloneDatabaseProvider sharedCacheDatabaseProvider;
	
	private MediaSession mediaSession;
	private PlayerNotificationManager playerNotificationManager;
	
	private ConnectivityManager connectivityManager;
	private ConnectivityManager.NetworkCallback networkCallback;
	private boolean networkCallbackRegistered = false;
	private boolean networkAvailable = true;
	private boolean networkRecoveryPending = false;
	private boolean resumeWhenNetworkReturns = false;
	private long networkRecoveryPositionMs = 0L;
	
	private Handler playerHandler = new Handler(Looper.getMainLooper());
	
	private boolean userSeeking = false;
	private boolean controlsVisible = true;
	
	/*
	 * TV UI performance guard.
	 *
	 * Playback position itself still advances normally. These fields only
	 * throttle expensive controller view invalidations/text formatting while a
	 * movie is decoding. The older working player used a coarse 0..1000
	 * timeline, while the redesigned player moved to millisecond units. That
	 * made the SeekBar value change on almost every 350 ms progress callback.
	 */
	private static final long TV_TIMELINE_UI_INTERVAL_MS = 750L;
	private long lastTimelineUiUpdateElapsed = 0L;
	private long lastTimelinePositionSecond = Long.MIN_VALUE;
	private long lastTimelineDurationSecond = Long.MIN_VALUE;
	
	
	private float gestureStartX;
	private float gestureStartY;
	
	private float startBrightness;
	private int startVolume;
	
	private boolean adjustingBrightness = false;
	private boolean adjustingVolume = false;
	private boolean gestureActivated = false;
	
	private AudioManager audioManager;
	private int maxVolume;
	
	private static final float GESTURE_TRIGGER_DP = 28f;
	private static final float TAP_THRESHOLD_DP = 12f;

	// ---- system-gesture protection (back swipe, notification shade, home/minimize)
	private static final float EDGE_GUARD_SIDE_DP = 28f;
	private static final float EDGE_GUARD_TOP_DP = 40f;
	private static final float EDGE_GUARD_BOTTOM_DP = 36f;
	private static final float GESTURE_AXIS_RATIO = 1.4f;
	private int systemGestureLeft = 0;
	private int systemGestureTop = 0;
	private int systemGestureRight = 0;
	private int systemGestureBottom = 0;
	private boolean gestureEdgeStart = false;
	private boolean gestureMultiTouch = false;
	private float gestureOriginalWindowBrightness = -1f;

	// ---- hold left/right side for 2x rewind / fast-forward
	private static final long HOLD_SEEK_DELAY_MS = 350L;
	private static final double HOLD_SEEK_SPEED = 2.0;
	private static final long HOLD_REWIND_TICK_MS = 150L;
	private boolean holdSeekPending = false;
	private boolean holdSeekPendingForward = true;
	private boolean holdSeekActive = false;
	private boolean holdSeekForward = true;
	private double holdSeekSavedSpeed = 1.0;
	private final Runnable holdSeekStartRunnable = new Runnable() {
		@Override
		public void run() {
			if (!holdSeekPending) {
				return;
			}
			holdSeekPending = false;
			if (
				mediaPlayer == null
				|| mediaPlayer.isPaused()
				|| controlsLocked
				|| gestureActivated
				|| gestureMultiTouch
				|| playerClosing
				|| (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode())
			) {
				return;
			}
			startHoldSeek(holdSeekPendingForward);
		}
	};
	private final Runnable holdRewindTickRunnable = new Runnable() {
		@Override
		public void run() {
			if (!holdSeekActive || holdSeekForward || mediaPlayer == null || playerClosing) {
				return;
			}
			double position = mediaPlayer.getPositionSeconds();
			// The player still creeps forward at 0.1x while scrubbing, so step back a little extra.
			double target = Math.max(
				0.0,
				position - (HOLD_SEEK_SPEED + 0.1) * (HOLD_REWIND_TICK_MS / 1000.0)
			);
			mediaPlayer.seekToSeconds(target);
			showHoldSeekIndicator(false, target);
			playerHandler.postDelayed(this, HOLD_REWIND_TICK_MS);
		}
	};

	// ---- picture-in-picture
	private static final String ACTION_PIP_TOGGLE_PLAYBACK = "org.mayweb.streamix.PIP_TOGGLE_PLAYBACK";
	private ImageView pipButton;
	private boolean classicPlayerTheme = false;
	private TextView holdSeekBadge;
	private android.content.BroadcastReceiver pipActionReceiver;

	// ---- "Up next" card
	private static final int UP_NEXT_AUTO_SECONDS = 6;
	private LinearLayout upNextCard;
	private TextView upNextCountdownView;
	private int upNextSecondsLeft = 0;
	private final Runnable upNextTickRunnable = new Runnable() {
		@Override
		public void run() {
			if (upNextCard == null || playerClosing) {
				return;
			}
			upNextSecondsLeft--;
			if (upNextSecondsLeft <= 0) {
				hideUpNextCard();
				playAdjacentEpisode(1);
				return;
			}
			updateUpNextCountdownText();
			playerHandler.postDelayed(this, 1000L);
		}
	};
	
	
	private boolean adjustingSeek = false;
	
	private double gestureStartPosition = 0;
	private double gestureDuration = 0;
	private double gestureSeekTarget = 0;
	
	private long lastTapTime = 0;
	private float lastTapX = 0;
	private static final long DOUBLE_TAP_TIMEOUT = 300;
	
	private static final int REQUEST_SUBTITLE_FILE = 4102;
	private static final int REQUEST_SUBTITLE_DOWNLOAD_TREE = 4103;
	private static final String SUBTITLE_STORAGE_PREFS = "streamix_subtitle_storage";
	private static final String SUBTITLE_DOWNLOAD_TREE_KEY = "download_tree_uri";

	// ============================================================
	// PLAYER SETTINGS / SUBTITLE APPEARANCE
	// ============================================================
	private static final String PLAYER_SETTINGS_PREFS = "streamix_player_settings";
	private static final String PREF_SUBTITLE_CUSTOM = "subtitle_custom";
	private static final String PREF_SUBTITLE_TEXT_COLOR = "subtitle_text_color";
	private static final String PREF_SUBTITLE_BACKGROUND_COLOR = "subtitle_background_color";
	private static final String PREF_SUBTITLE_BACKGROUND_OPACITY = "subtitle_background_opacity";
	private static final String PREF_SUBTITLE_EDGE_COLOR = "subtitle_edge_color";
	private static final String PREF_SUBTITLE_EDGE_TYPE = "subtitle_edge_type";
	private static final String PREF_SUBTITLE_FONT = "subtitle_font";
	private static final String PREF_SUBTITLE_TEXT_SCALE = "subtitle_text_scale";
	private static final String PREF_SUBTITLE_POSITION = "subtitle_position";

	/*
	 * Per-player subtitle synchronization.
	 * Positive values delay captions; negative values advance them.
	 */
	private static final long MAX_SUBTITLE_DELAY_US = 10_000_000L;
	private static final String STATE_SUBTITLE_DELAY_US = "streamix_subtitle_delay_us";
	private volatile long subtitleDelayUs = 0L;

	private boolean subtitleStyleCustomized = false;
	private int subtitleTextColor = Color.WHITE;
	private int subtitleBackgroundColor = Color.BLACK;
	private int subtitleBackgroundOpacity = 0;
	private int subtitleEdgeColor = Color.BLACK;
	private int subtitleEdgeType = androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE;
	private String subtitleFontKey = "sans";
	private int subtitleTextScalePercent = 100;
	private int subtitlePositionPercent = 20;
	
	private final ArrayList<LocalSubtitleCandidate> localSubtitleMatches = new ArrayList<>();
	private boolean localSubtitleScanRunning = false;
	private String localSubtitleScanKey = "";
	private int subtitleDialogActiveTab = 0;
	private boolean subtitleFolderReturnShouldResume = false;

	// ============================================================
	// AUTOMATIC ONLINE SUBTITLES
	// ============================================================
	private boolean autoSubtitleDownloadRunning = false;
	private String autoSubtitleAttemptKey = "";
	private boolean autoSubtitleConfigurationWarningShown = false;

	/* Manual online OpenSubtitles catalogue shown inside the subtitle panel. */
	private final ArrayList<OpenSubtitlesClient.SubtitleResult> onlineSubtitleResults = new ArrayList<>();
	private boolean onlineSubtitleSearchRunning = false;
	private int onlineSubtitleSearchGeneration = 0;
	private String onlineSubtitleSearchKey = "";
	private String onlineSubtitleSearchError = "";
	private String onlineSubtitleDownloadKey = "";
	private String selectedOnlineSubtitleResultKey = "";
	private String manuallySelectedOnlineSubtitleMediaKey = "";
	private String pendingManualOnlineSubtitleMediaKey = "";

	/*
	 * TMDB -> IMDb identity recovery.
	 *
	 * StreamixMediaRouter already owns the proven, cached identity resolver used
	 * by Home/Continue Watching. The player reuses that same resolver whenever an
	 * older/direct caller launches PlayerActivity with only a TMDB id.
	 */
	private boolean imdbIdentityResolutionRunning = false;
	private int imdbIdentityResolutionGeneration = 0;
	private String imdbIdentityResolutionError = "";
	private boolean localPlaybackWaitingForImdb = false;
	private final Runnable autoSubtitleCheckRunnable = new Runnable() {
		@Override
		public void run() {
			maybeAutoDownloadSubtitle();
		}
	};
	
	private static final class LocalSubtitleCandidate {
		final Uri uri;
		final String name;
		final int score;
		
		LocalSubtitleCandidate(Uri uri, String name, int score) {
			this.uri = uri;
			this.name = name;
			this.score = score;
		}
	}
	
	private boolean controlsLocked = false;
	private boolean orientationLocked = false;
	private ImageView orientationLockButton;
	private static final String STATE_ORIENTATION_LOCKED = "streamix_orientation_locked";
	private static final long LOCKED_UNLOCK_CONTROL_TIMEOUT_MS = 2400L;
	
	private int resizeModeIndex = 1;
	
	private boolean resumeAfterDialog = false;
	
	private boolean subtitlePickerPending = false;
	
	private boolean pipTransitionRequested = false;
	private boolean playerDialogOpen = false;
	private PlayerSettingsPanelUi activePlayerSettingsPanel;

	
	private boolean isTvDevice = false;
	
	// ============================================================
	// ANDROID TV SCRUB / SEEK STATE
	// ============================================================
	private boolean tvScrubbing = false;
	private double tvScrubStartPosition = 0.0;
	private double tvScrubTarget = 0.0;
	private double tvScrubDuration = 0.0;
	
	/*
* TV scrubbing is preview-only until commit.
* We deliberately do not pause or repeatedly seek mpv while
* Left/Right is held, which avoids expensive torrent/HLS seeks.
*/	
	private FrameLayout tvSeekPreviewLayer;
	private LinearLayout tvSeekPreviewCard;
	private TextView tvSeekPreviewTime;
	private TextView tvSeekPreviewDelta;
	
	private final Runnable tvScrubCommitRunnable =
	new Runnable() {
		@Override
		public void run() {
			commitTvScrub();
		}
	};
	
	private PlayPauseMorphDrawable playPauseMorphDrawable;
	
	private NowPlayingBadgeController nowPlayingBadge;
	private PauseIdlePromptController pauseIdlePrompt;
	private String contentRating = ""; // wire this from your intent if you pass one — see below
	
	private String playerOverview = "";
	private String playerGenres = "";
	private String playerRuntime = "";
	private String playerOriginProvider = "";
	private double playerMediaRating = 0.0;
	
	
	private final Runnable singleTapRunnable = new Runnable() {
		@Override
		public void run() {
			if (controlsVisible) {
				hideControls();
			} else {
				showControls();
			}
		}
	};
	
	
	private final Runnable hideGestureIndicatorRunnable = new Runnable() {
		@Override
		public void run() {
			
			if (binding != null) {
				
				binding.gestureIndicator
				.animate()
				.alpha(0f)
				.setDuration(150)
				.withEndAction(new Runnable() {
					@Override
					public void run() {
						
						binding.gestureIndicator.setVisibility(
						View.GONE
						);
						
						binding.gestureIndicator.setAlpha(1f);
					}
				})
				.start();
			}
		}
	};
	
	private final Runnable hideControlsRunnable =
	new Runnable() {
		
		@Override
		public void run() {
			hideControls();
		}
	};

	private final Runnable hideLockedUnlockRunnable =
	new Runnable() {
		@Override
		public void run() {
			hideLockedUnlockControl();
		}
	};
	
	private final Runnable playbackHeartbeatRunnable = new Runnable() {
		@Override
		public void run() {
			sendPlaybackHeartbeat(false);
		}
	};
	
	private final Runnable stablePlaybackResetRunnable = new Runnable() {
		@Override
		public void run() {
			if (mediaPlayer != null && !mediaPlayer.isPaused()) {
				remoteRecoveryAttempts = 0;
			}
		}
	};
	
	private final Runnable localStablePlaybackResetRunnable = new Runnable() {
		@Override
		public void run() {
			if (mediaPlayer != null && !mediaPlayer.isPaused()) {
				localRecoveryAttempts = 0;
				localAutomaticFallbackAttempts = 0;
			}
		}
	};
	
	// Streamix backend state
	private static final String TAG = "StreamixMedia3";
	
	// Authenticated PHP playback control-plane state. Video bytes still flow
	// directly from the signed Node/media URL returned by the PHP API.
	private StreamixAccountApiClient playbackApi;
	private String playbackLeaseId = "";
	private long playbackHeartbeatIntervalMs = 60000L;
	private boolean heartbeatRequestRunning = false;
	private boolean leaseRecoveryRunning = false;
	private final Handler playbackLeaseHandler = new Handler(Looper.getMainLooper());
	private static final long HEARTBEAT_RETRY_MS = 15000L;
	
	// Bounded self-recovery prevents a Media3 source error from leaving the
	// player permanently dead until the Activity is reopened.
	private static final int MAX_REMOTE_RECOVERY_ATTEMPTS = 3;
	private int remoteRecoveryAttempts = 0;
	private boolean remoteRecoveryRunning = false;
	private long remoteRecoveryPositionMs = 0L;
	private boolean remoteRecoveryResume = true;
	
	private long tmdbId = 0L;
	private String mediaType = "movie";
	private String videoTitle = "";
	private String releaseDate = "";
	private String releaseYear = "";
	private String posterUrl = "";
	private String backdropUrl = "";
	
	private String requestedQuality = "auto";
	private String selectedQuality = "Auto";
	private String sourceQuality = "";
	private String streamId = "";
	private String playbackType = "";
	private String playbackUrl = "";
	private String playlistUrl = "";
	private String mimeType = "";
	private String fileName = "";
	private String engine = "";
	
	private boolean streamRequestRunning = false;
	private boolean switchRequestRunning = false;
	private boolean remoteReleaseStarted = false;
	private boolean playerClosing = false;
	
	// ============================================================
	// LOCAL / OFFLINE PLAYBACK
	// ============================================================
	private boolean offlinePlayback = false;
	private String offlineLocalPath = "";
	private String offlineDownloadId = "";
	private String offlineQuality = "";
	
	private boolean offlineLanPlayback = false;
	private String offlineLanUrl = "";
	private String offlineLanProgressUrl = "";
	private String offlineLanMimeType = "";
	private String offlineLanFileName = "";
	private final ExecutorService offlineLanProgressExecutor =
	Executors.newSingleThreadExecutor();
	
	// ============================================================
	// EXTERNAL VIDEO PLAYBACK (ACTION_VIEW)
	// ============================================================
	private boolean externalPlayback = false;
	private Uri externalPlaybackUri = null;
	private ParcelFileDescriptor externalParcelFileDescriptor = null;
	private String externalMimeType = "";
	
	// ============================================================
	// LOCAL STREAMING ENGINE (STREMIO ADD-ONS -> TORRSERVER)
	// ============================================================
	private boolean localStreamingPlayback = false;
	private boolean localPlaybackStartedEarly = false;
	private String localImdbId = "";
	private String localPreloadKey = "";
	private LocalTorrentPlaybackResolver.PlaybackResult localPlaybackResult;
	private boolean localPlaybackOwnedByPreloader = false;
	private final ArrayList<StreamSource> localDiscoveredSources = new ArrayList<>();
	private final Handler localPlaybackHandler = new Handler(Looper.getMainLooper());
	private int localPrepareGeneration = 0;
	private int localRecoveryAttempts = 0;
	private boolean localSourceSwitchRunning = false;
	private boolean localAutomaticFallbackRunning = false;
	private int localAutomaticFallbackAttempts = 0;
	private final LinkedHashSet<String> localFailedSourceIds = new LinkedHashSet<>();
	private static final int MAX_LOCAL_AUTOMATIC_FALLBACKS = 3;
	private boolean localPlaybackReleased = false;
	private boolean settingsExternalPlayerOpened = false;
	private long localPrepareStartedElapsed = 0L;
	private static final long LOCAL_PREPARE_POLL_MS = 180L;
	private static final long LOCAL_PREPARE_TIMEOUT_MS = 45000L;
	private static final int MAX_LOCAL_RECOVERY_ATTEMPTS = 2;
	
	private final ArrayList<HashMap<String, String>>
	availableQualityOptions = new ArrayList<>();
	
	private String defaultSourceId = "";
	private String currentSourceId = "";
	private boolean autoQualitySelected = true;
	
	private double pendingQualitySeekPosition = 0.0;
	private boolean restorePositionAfterQualityChange = false;
	private boolean resumeAfterQualityChange = true;
	private boolean qualitySwitchPlaybackPending = false;
	private boolean qualitySwitchSawTimelineReset = false;
	
	// ============================================================
	// CROSS-DEVICE PLAYBACK PROGRESS / CONTINUE WATCHING
	// ============================================================
	private StreamixAccountApiClient progressApi;
	private final String playbackSessionId =
	java.util.UUID.randomUUID().toString();
	
	private boolean progressSyncEnabled = false;
	private boolean progressInitialized = false;
	private boolean progressLoadRunning = false;
	private boolean progressWriteRunning = false;
	private boolean progressConflictRefreshRunning = false;
	private boolean progressClientClosing = false;
	
	private int progressVersion = 0;
	private long lastProgressSaveElapsed = 0L;
	private static final long PROGRESS_SAVE_INTERVAL_MS = 15000L;
	
	private double pendingInitialResumeSeconds = 0.0;
	private boolean initialResumeApplied = false;
	
	private double queuedProgressPosition = -1.0;
	private double queuedProgressDuration = 0.0;
	private boolean queuedProgressCompleted = false;
	private long queuedProgressLocalRevision = 0L;
	
	/*
* When true, this device owns an unsynced local mutation. The initial
* server GET may update progress_version, but it may not replace the
* local resume position until that mutation has been acknowledged.
*/	
	private boolean localResumeWasDirty = false;
	
	// ============================================================
	// TV SERIES / EPISODE STATE
	// ============================================================
	
	private TmdbApiClient tmdbApi;
	
	private boolean seriesMode = false;
	private int seasonNumber = -1;
	private int episodeNumber = 0;
	private int episodeTmdbId = 0;
	
	private String seasonName = "";
	private String episodeTitle = "";
	private String episodeAirDate = "";
	private String episodeStillUrl = "";
	
	private SeasonDetails currentSeasonDetails;
	private boolean seasonEpisodesLoading = false;
	private boolean episodeSwitchRunning = false;
	
	private final StreamixRemoteManager.TvEventListener remoteTvListener =
	new StreamixRemoteManager.TvEventListener() {
		@Override
		public void onRemotePairingCode(String code, String controllerName) {
			StreamixRemoteManager.showPairingCodeDialog(
			PlayerActivity.this,
			code,
			controllerName
			);
		}

		@Override
		public void onRemoteCommand(String command) {
			handleRemoteTvCommand(command);
		}

		@Override
		public void onRemotePlay(StreamixRemoteMedia media) {
			handleRemoteTvPlayRequest(media);
		}

		@Override
		public void onRemoteHostStateChanged(boolean running, String message) {
		}
	};

	private PlayerBinding binding;
	
	@Override
	protected void onCreate(Bundle _savedInstanceState) {
		super.onCreate(_savedInstanceState);
		
		detectTvDevice();
		binding =
		PlayerBinding.inflate(
		getLayoutInflater(),
		StreamixSettings.isClassicPlayerTheme(this) && !isTvDevice
		);
		classicPlayerTheme = binding.isClassic();
		
		setContentView(
		binding.getRoot()
		);

		StreamixRemoteManager.ensureTvHost(this);
		
		initialize(
		_savedInstanceState
		);
		
		/*
* Authentication must be checked before initializeLogic().
*
* initializeLogic() creates Media3, playback leases,
* notifications, progress synchronization and network requests.
*/		
		if (!StreamixSession.isLoggedIn(this)) {
			
			applyImmersiveFullscreen();
			
			showPlayerLoginRequiredDialog();
			
			return;
		}
		
		initializeLogic();
	}
	
	private void initialize(Bundle _savedInstanceState) {
		if (_savedInstanceState != null) {
			orientationLocked =
			_savedInstanceState.getBoolean(
			STATE_ORIENTATION_LOCKED,
			false
			);

			subtitleDelayUs =
			clampSubtitleDelayUs(
				_savedInstanceState.getLong(
					STATE_SUBTITLE_DELAY_US,
					0L
				)
			);
		}
	}
	
	@Override
	protected void onSaveInstanceState(Bundle outState) {
		if (outState != null) {
			outState.putBoolean(
			STATE_ORIENTATION_LOCKED,
			orientationLocked
			);

			outState.putLong(
				STATE_SUBTITLE_DELAY_US,
				subtitleDelayUs
			);
		}
		super.onSaveInstanceState(outState);
	}
	
	private void initializeLogic() {
		
		applyImmersiveFullscreen();
		applyCutoutSafeControllerInsets();
		if (getSupportActionBar() != null) {
			getSupportActionBar().hide();
		}
		
		getWindow().setFlags(
		WindowManager.LayoutParams.FLAG_FULLSCREEN,
		WindowManager.LayoutParams.FLAG_FULLSCREEN
		);
		
		/*
setRequestedOrientation(
android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
);
*/		
		
		getWindow().getDecorView().setSystemUiVisibility(
		View.SYSTEM_UI_FLAG_FULLSCREEN
		| View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
		| View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
		);
		
		detectTvDevice();
		
		/*
		 * Read the launch mode before Media3 is constructed. This lets local
		 * TorrServer playback use a dedicated HTTP timeout and startup buffer.
		 */
		readStreamixIntent();
		
		initializeMedia3Playback();
		initializeNetworkRecovery();
		
		/* Small "slow internet" notice (not used for the YouTube embed). */
		if (!youtubePlayback) {
			View playerRootView = findViewById(R.id.player_root);
			if (playerRootView instanceof FrameLayout) {
				slowBanner = new StreamixSlowNetworkBanner(this, (FrameLayout) playerRootView);
			}
		}
		
		mediaPlayer.setPlaybackListener(
		new PlaybackListener() {
			@Override
			public void onBufferingChanged(boolean buffering, int percent) {
				if (youtubePlayback) {
					handleYouTubeBuffering(buffering);
					return;
				}
				if (slowBanner != null) {
					slowBanner.onBufferingChanged(buffering);
				}
				if (buffering) {
					binding.bufferingContainer.setVisibility(View.VISIBLE);
					binding.bufferingText.setText("Buffering");
					// Keep the loading card visually centered instead of stacking it over the play button.
					binding.playPauseButton.setVisibility(View.INVISIBLE);
				} else {
					binding.bufferingContainer.setVisibility(View.GONE);
					binding.playPauseButton.setVisibility(View.VISIBLE);
				}
			}
			
			@Override
			public void onProgressChanged(double position, double duration, double bufferedDuration) {
				if (handleQualitySwitchProgress(position, duration)) {
					return;
				}
				if (duration <= 0) {
					return;
				}
				if (youtubePlayback && !youtubeReady && !youtubeEmbedMode) {
					markYouTubeReady();
				}
				if (applyInitialResumeIfReady(position, duration)) {
					return;
				}
				
				/*
				 * Continue Watching must keep working even when the controller is
				 * hidden. Save first, then decide whether any UI actually needs to
				 * be redrawn.
				 */
				maybeSavePlaybackProgress(position, duration);
				maybeSaveYouTubeResume(position, duration);
				
				/* Skip intro: learn from forward skips and offer the Skip intro button. */
				onSkipIntroTick(position, duration);
				
				if (
					!controlsVisible
					&& !userSeeking
					&& !tvScrubbing
				) {
					return;
				}
				
				long nowElapsed = SystemClock.elapsedRealtime();
				if (
					isTvDevice
					&& !userSeeking
					&& !tvScrubbing
					&& nowElapsed - lastTimelineUiUpdateElapsed
					< TV_TIMELINE_UI_INTERVAL_MS
				) {
					return;
				}
				lastTimelineUiUpdateElapsed = nowElapsed;
				
				long positionSecond = Math.max(0L, (long) position);
				long durationSecond = Math.max(0L, (long) duration);
				
				if (!tvScrubbing && positionSecond != lastTimelinePositionSecond) {
					lastTimelinePositionSecond = positionSecond;
					binding.currentTime.setText(formatTime(position));
				}
				
				if (durationSecond != lastTimelineDurationSecond) {
					lastTimelineDurationSecond = durationSecond;
					binding.totalTime.setText(formatTime(duration));
				}
				
				updateSeekbarFromPlayer(position, duration, bufferedDuration);
			}
			
			@Override
			public void onPauseChanged(boolean paused) {
				updatePlayPauseButton();
				updatePictureInPictureParams();
				if (paused) {
					if (pauseIdlePrompt != null && !networkRecoveryPending) {
						pauseIdlePrompt.onPaused(
						videoTitle,
						buildPauseEpisodeText(),
						buildPauseMetadataText(),
						playerGenres,
						buildPauseDescription()
						);
					}
					if (nowPlayingBadge != null) {
						nowPlayingBadge.cancelAndHide();
					}
				} else if (pauseIdlePrompt != null) {
					pauseIdlePrompt.onResumedOrDismissed();
				}
			}
			
			@Override
			public void onPlayerError(PlaybackException error) {
					lastPlayerError = error;
				if (recoverDamagedRead(error)) return;
				if (inspectUnreadableSource(error)) return;
				/*
				 * PREFER fixes sources whose platform AAC decoder lies about support,
				 * but another source can fail inside FfmpegAudioRenderer itself.
				 * In that case retry this exact source once with only the failed
				 * FFmpeg renderer disabled. MediaCodec then gets the audio track.
				 */
				if (tryFallbackFromFailedFfmpegAudioRenderer(error)) {
					return;
				}

				if (youtubePlayback) {
					handleYouTubePlaybackError(error);
					return;
				}
				
				if (localStreamingPlayback) {
					handleLocalPlaybackError(error);
					return;
				}
				
				if (!offlinePlayback && !externalPlayback && tmdbId > 0L) {
					handleRemotePlaybackError(error);
					return;
				}
				String code = error != null ? error.getErrorCodeName() : "PLAYBACK_ERROR";
				String message = error != null && error.getMessage() != null
				? error.getMessage()
				: "Unable to play this video.";
				showStreamError(code, message);
			}
		}
		);
		
		/*
		 * FAST LOCAL HANDOFF
		 *
		 * Media3 now receives the prepared TorrServer URL before we build the
		 * media notification, fetch presentation metadata, load episode lists,
		 * or initialize any legacy playback-lease client.
		 */
		if (localStreamingPlayback) {
			localPlaybackStartedEarly = true;
			startLocalStreamingPlayback();
		}
		
		/*
		 * The old /playback/start client is legacy-only. Do not even construct
		 * it on the normal local/add-on/TorrServer path.
		 */
		if (!localStreamingPlayback && !offlinePlayback && !externalPlayback) {
			initializePlaybackLeaseClient();
		}
		
		initializeMediaSessionAndNotification();
		
		/*
		 * Local/add-on playback already receives title/year/poster/backdrop from
		 * the router, so it does not need another presentation metadata request.
		 *
		 * Series playback still needs TmdbApiClient to populate the Episodes
		 * button and previous/next episode controls.
		 */
		if (
		!offlinePlayback
		&& !externalPlayback
		&& (
		!localStreamingPlayback
		|| seriesMode
		)
		) {
			tmdbApi =
			new TmdbApiClient(
			this
			);

			if (!localStreamingPlayback) {
				loadPlayerPresentationMetadata();
			}
		}
		
		if (binding.videoTitle != null) {
			binding.videoTitle.setText(videoTitle);
		}
		
		nowPlayingBadge = new NowPlayingBadgeController(
		findViewById(R.id.nowPlayingBadge),
		findViewById(R.id.nowPlayingRatingText),
		findViewById(R.id.nowPlayingTitleText)
		);
		
		pauseIdlePrompt = new PauseIdlePromptController(
		findViewById(R.id.pauseIdlePrompt),
		findViewById(R.id.pausePromptTitle),
		findViewById(R.id.pausePromptEpisode),
		findViewById(R.id.pausePromptMeta),
		findViewById(R.id.pausePromptGenres),
		findViewById(R.id.pausePromptDescription)
		);
		
		//Play Pause Animator
		
		playPauseMorphDrawable =
		new PlayPauseMorphDrawable(
		Color.WHITE,
		getResources().getDisplayMetrics().density
		);
		
		binding.playPauseButton.setImageDrawable(
		playPauseMorphDrawable
		);
		
		/*
* Set the correct initial state without
* playing the animation on Activity startup.
*/		
		updatePlayPauseButton(false);
		
		
		updatePlayerMetadata();
		
		setupPlayerControls();
		
		configureSeriesControls();
		
		if (
		seriesMode
		&& !offlinePlayback
		&& !externalPlayback
		) {
			loadCurrentSeasonForPlayer();
		}
		
		showControls();
		
		audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
		maxVolume = audioManager != null
		? audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
		: 0;
		
		setupSwipeGestures();
		
		detectTvDevice();
		
		initializeProgressSync();
		
		setupTvRemoteNavigation();
		
		updatePictureInPictureParams();
		
		if (youtubePlayback) {
			startYouTubePlayback();
		} else if (externalPlayback) {
			startExternalPlayback();
		} else if (offlinePlayback) {
			startOfflinePlayback();
		} else if (localStreamingPlayback) {
			if (!localPlaybackStartedEarly) {
				startLocalStreamingPlayback();
			}
		} else if (tmdbId > 0L) {
			/*
			 * Legacy compatibility path for older callers that do not yet send
			 * streamix_local_streaming=true. Normal DetailsActivity playback now
			 * uses the local add-on/TorrServer engine above.
			 */
			startStreamRequest();
		} else {
			showStreamError(
			"INVALID_TMDB_ID",
			"Invalid movie information was received."
			);
		}
	}
	
	@Override
	protected void onActivityResult(int _requestCode, int _resultCode, Intent _data) {
		super.onActivityResult(_requestCode, _resultCode, _data);
		
		
		if (_requestCode == REQUEST_SUBTITLE_DOWNLOAD_TREE) {
			subtitlePickerPending = false;
			
			boolean shouldResumeLater = subtitleFolderReturnShouldResume;
			subtitleFolderReturnShouldResume = false;
			
			if (
			_resultCode != RESULT_OK ||
			_data == null ||
			_data.getData() == null
			) {
				if (shouldResumeLater && mediaPlayer != null) {
					mediaPlayer.resume();
					updatePlayPauseButton();
				}
				resumeAfterDialog = false;
				return;
			}
			
			Uri treeUri = _data.getData();
			
			try {
				int takeFlags = _data.getFlags()
				& Intent.FLAG_GRANT_READ_URI_PERMISSION;
				
				if (takeFlags != 0) {
					getContentResolver().takePersistableUriPermission(
					treeUri,
					takeFlags
					);
				}
			} catch (Throwable permissionError) {
				Log.w(TAG, "Unable to persist subtitle folder permission", permissionError);
			}
			
			getSharedPreferences(SUBTITLE_STORAGE_PREFS, MODE_PRIVATE)
			.edit()
			.putString(SUBTITLE_DOWNLOAD_TREE_KEY, treeUri.toString())
			.apply();
			
			localSubtitleMatches.clear();
			localSubtitleScanKey = "";
			localSubtitleScanRunning = false;
			
			/*
* Re-open the subtitle dialog on Tracks. The movie is still paused.
* Preserve the pre-picker resume state so Done/Cancel behaves exactly
* like the original subtitle dialog.
*/			
			showSubtitleDialog();
			resumeAfterDialog = shouldResumeLater;
			return;
		}
		
		if (_requestCode == REQUEST_SUBTITLE_FILE) {
			
			subtitlePickerPending = false;
			
			
			
			// User cancelled or picker returned nothing
			if (
			_resultCode != RESULT_OK ||
			_data == null ||
			_data.getData() == null
			) {
				
				resumeAfterDialog = false;
				return;
			}
			
			Uri uri = _data.getData();
			
			try {
				
				String name =
				getDisplayName(uri);
				
				String extension =
				getExtension(name);
				
				File subtitleFolder =
				new File(
				getCacheDir(),
				"subtitles"
				);
				
				if (!subtitleFolder.exists()) {
					subtitleFolder.mkdirs();
				}
				
				File localFile =
				new File(
				subtitleFolder,
				"subtitle_" +
				System.currentTimeMillis() +
				extension
				);
				
				InputStream input =
				getContentResolver()
				.openInputStream(uri);
				
				FileOutputStream output =
				new FileOutputStream(localFile);
				
				byte[] buffer =
				new byte[8192];
				
				int length;
				
				while (
				input != null &&
				(length = input.read(buffer)) != -1
				) {
					
					output.write(
					buffer,
					0,
					length
					);
				}
				
				if (input != null) {
					input.close();
				}
				
				output.close();
				
				mediaPlayer.addSubtitle(
				localFile.getAbsolutePath(),
				name
				);
				
				binding.subtitleValue
				.setText(name);
				
				// Keep movie paused after returning from picker
				resumeAfterDialog = false;
				
			} catch (Exception e) {
				
				Toast.makeText(
				this,
				"Unable to load subtitle.",
				Toast.LENGTH_LONG
				).show();
			}
		}
		
		switch (_requestCode) {
			
			default:
			break;
		}
	}
	
	@Override
	public void onDestroy() {
		if (slowBanner != null) {
			slowBanner.release();
			slowBanner = null;
		}

		playerHandler.removeCallbacks(sleepTimerRunnable);
		hideSkipIntroButton();
		hideUpNextCard();
		stopHoldSeek();
		unregisterPipActionReceiver();

		StreamixRemoteManager.unregisterTvListener(remoteTvListener);

		if (
		activePlayerSettingsPanel != null
		&& activePlayerSettingsPanel.dialog != null
		&& activePlayerSettingsPanel.dialog.isShowing()
		) {
			resumeAfterDialog = false;
			try {
				activePlayerSettingsPanel.dialog.dismiss();
			} catch (Throwable ignored) {
			}
			activePlayerSettingsPanel = null;
			playerDialogOpen = false;
		}

		boolean finishingActivity =
		isFinishing();
		
		boolean changingConfiguration =
		isChangingConfigurations();
		
		Log.d(
		TAG,
		"PLAYER_ON_DESTROY"
		+ " finishing=" + finishingActivity
		+ " changingConfiguration=" + changingConfiguration
		+ " playerClosing=" + playerClosing
		+ " streamId=" + streamId
		);
		
		playerHandler.removeCallbacksAndMessages(null);
		playbackLeaseHandler.removeCallbacksAndMessages(null);
		
		if (nowPlayingBadge != null) {
			nowPlayingBadge.release();
			nowPlayingBadge = null;
		}
		
		if (pauseIdlePrompt != null) {
			pauseIdlePrompt.release();
			pauseIdlePrompt = null;
		}
		
		/*
* Do not interpret every Android Activity destruction
* as the viewer intentionally ending playback.
*/		
		if (
		!offlinePlayback
		&&
		!externalPlayback
		&&
		!localStreamingPlayback
		&&
		!playerClosing
		&&
		finishingActivity
		&&
		!changingConfiguration
		&&
		playbackLeaseId != null
		&&
		!playbackLeaseId.trim().isEmpty()
		) {
			
			Log.d(
			TAG,
			"PLAYER_RELEASE_FROM_DESTROY "
			+ streamId
			);
			
			releaseRemoteStream(false);
		}
		
		if (connectivityManager != null && networkCallback != null && networkCallbackRegistered) {
			try { connectivityManager.unregisterNetworkCallback(networkCallback); } catch (Throwable ignored) { }
			networkCallbackRegistered = false;
		}
		releaseMediaSessionAndNotification();
		
		if (
		localStreamingPlayback
		&& finishingActivity
		&& !changingConfiguration
		) {
			releaseLocalStreamingOwnership();
		}
		
		localPlaybackHandler.removeCallbacksAndMessages(null);
		
		if (mediaPlayer != null) {
			mediaPlayer.destroyPlayer();
			mediaPlayer = null;
		}
		
		closeExternalPlaybackDescriptor();
		
		if (tmdbApi != null) {
			tmdbApi.shutdown();
		}
		
		if (progressApi != null) {
			progressClientClosing = true;
			progressApi.shutdownGracefully();
			progressApi = null;
		}
		
		if (playbackApi != null) {
			// Let an already queued DELETE/heartbeat finish during Activity teardown.
			playbackApi.shutdownGracefully();
			playbackApi = null;
		}
		
		try {
			offlineLanProgressExecutor.shutdownNow();
		} catch (Throwable ignored) {
		}
		
		try {
			youtubeResolveGeneration++;
			youtubeUiHandler.removeCallbacksAndMessages(null);
			youtubeExecutor.shutdownNow();
		} catch (Throwable ignored) {
		}
		
		super.onDestroy();
	}
	
	@Override
	public void onPause() {
		stopHoldSeek();
		StreamixRemoteManager.unregisterTvListener(remoteTvListener);
		super.onPause();
		saveYouTubeResumeNow();
		
		
		/*
* Explicit player close captures the final local/server snapshot before
* finish(). Avoid creating a second close-time write from onPause().
*/		
		if (!playerClosing) {
			savePlaybackProgressNow(false);
		}
		
		boolean currentlyInPip =
		Build.VERSION.SDK_INT >=
		Build.VERSION_CODES.N
		&&
		isInPictureInPictureMode();
		
		
		/*
* PiP is playback, not background suspension.
*
* Don't pause Media3 while transitioning into PiP.
*/		
		if (
		currentlyInPip ||
		pipTransitionRequested
		) {
			
			return;
		}
		
		
		/*
* Normal Activity interruption:
*
* phone call
* another fullscreen Activity
* app background without PiP
*
* pause playback.
*/		
		if (mediaPlayer != null) {
			
			mediaPlayer.pause();
			
			updatePlayPauseButton();
		}
		
	}
	
	@Override
	public void onResume() {
		super.onResume();
		StreamixRemoteManager.registerTvListener(this, remoteTvListener);
		if (mediaPlayer != null) {
			mediaPlayer.onHostResume();
		}
	}
	@Override
	public void onBackPressed() {
		closeStreamixPlayer();
	}
	
	public void _moreblock() {
	}
	private void setupPlayerControls() {
		
		ensureOrientationLockButton();
		ensurePipButton();

		
		binding.backButton.setOnClickListener(v -> {
			closeStreamixPlayer();
		});
		
		binding.playPauseButton.setOnClickListener(v -> {
			if (networkRecoveryPending) {
				recoverPlaybackAfterNetworkInterruption(true);
			} else {
				mediaPlayer.togglePause();
			}
			updatePlayPauseButton();
			showControls();
		});
		
		binding.rewindButton.setOnClickListener(v -> {
			
			mediaPlayer.seekBySeconds(-getConfiguredSeekSeconds());
			
			showControls();
		});
		
		binding.forwardButton.setOnClickListener(v -> {
			
			mediaPlayer.seekBySeconds(getConfiguredSeekSeconds());
			
			showControls();
		});
		
		binding.previousEpisodeButton.setOnClickListener(
		v -> playAdjacentEpisode(-1)
		);
		
		binding.nextEpisodeButton.setOnClickListener(
		v -> playAdjacentEpisode(1)
		);
		
		binding.seriesButton.setOnClickListener(
		v -> showEpisodeMenu()
		);
		
		binding.speedButton.setOnClickListener(
		v -> showSpeedDialog()
		);
		
		binding.subtitleButton.setOnClickListener(
		v -> showSubtitleDialog()
		);
		
		binding.audioButton.setOnClickListener(
		v -> showAudioDialog()
		);
		
		binding.qualityButton.setOnClickListener(
		v -> showQualityDialog()
		);
		
		binding.castButton.setOnClickListener(
		v -> showCastDialog()
		);
		
		binding.lockButton.setOnClickListener(v -> {
			toggleControlsLock();
		});
		
		binding.resizeButton.setOnClickListener(
		v -> showResizeDialog()
		);
		
		
		binding.videoSeekbar.setOnSeekBarChangeListener(
		new SeekBar.OnSeekBarChangeListener() {
			
			@Override
			public void onStartTrackingTouch(SeekBar seekBar) {
				userSeeking = true;
			}
			
			@Override
			public void onStopTrackingTouch(SeekBar seekBar) {
				Double duration = mediaPlayer != null ? mediaPlayer.getDurationSeconds() : null;
				if (duration != null && duration > 0) {
					double target = seekbarProgressToSeconds(seekBar.getProgress());
					target = Math.max(0.0, Math.min(duration, target));
					mediaPlayer.seekToSeconds(target);
				}

				userSeeking = false;
				showControls();
			}

			@Override
			public void onProgressChanged(
			SeekBar seekBar,
			int progress,
			boolean fromUser
			) {
				if (!fromUser) return;

				double position = seekbarProgressToSeconds(progress);
				Double duration = mediaPlayer != null ? mediaPlayer.getDurationSeconds() : null;
				if (duration != null && duration > 0) {
					position = Math.min(duration, position);
				}

				binding.currentTime.setText(formatTime(position));
			}
		}
		);
	}
	
	
	private static final double SEEK_UNITS_PER_SECOND = 1000.0;

	private int secondsToSeekbarUnits(double seconds) {
		long units = Math.round(Math.max(0.0, seconds) * SEEK_UNITS_PER_SECOND);
		return (int) Math.max(0L, Math.min((long) Integer.MAX_VALUE, units));
	}

	private double seekbarProgressToSeconds(int progress) {
		return Math.max(0, progress) / SEEK_UNITS_PER_SECOND;
	}

	private void ensureSeekbarDuration(double durationSeconds) {
		if (binding == null || binding.videoSeekbar == null || durationSeconds <= 0.0) return;
		int durationUnits = Math.max(1, secondsToSeekbarUnits(durationSeconds));
		if (binding.videoSeekbar.getMax() != durationUnits) {
			binding.videoSeekbar.setMax(durationUnits);
		}
	}

	private void setSeekbarPositionSeconds(double positionSeconds, double durationSeconds) {
		if (binding == null || binding.videoSeekbar == null || durationSeconds <= 0.0) return;
		ensureSeekbarDuration(durationSeconds);
		int progress = secondsToSeekbarUnits(
			Math.max(0.0, Math.min(durationSeconds, positionSeconds))
		);
		binding.videoSeekbar.setProgress(
			Math.max(0, Math.min(binding.videoSeekbar.getMax(), progress))
		);
	}

	private void updateSeekbarFromPlayer(
		double positionSeconds,
		double durationSeconds,
		double bufferedAheadSeconds
	) {
		if (binding == null || binding.videoSeekbar == null || durationSeconds <= 0.0) return;

		ensureSeekbarDuration(durationSeconds);

		if (!userSeeking && !tvScrubbing) {
			int progressUnits = secondsToSeekbarUnits(
				Math.max(0.0, Math.min(durationSeconds, positionSeconds))
			);
			progressUnits = Math.max(
				0,
				Math.min(binding.videoSeekbar.getMax(), progressUnits)
			);
			
			if (binding.videoSeekbar.getProgress() != progressUnits) {
				binding.videoSeekbar.setProgress(progressUnits);
			}
		}

		/*
		 * Keep buffered progress for both phone and TV. MpvExSeekBar paints it
		 * with a separate neutral color, so buffered data is visible without
		 * looking like watched progress. The value is only assigned when it
		 * actually changes.
		 */
		double bufferedEnd = Math.max(
			positionSeconds,
			Math.min(durationSeconds, positionSeconds + Math.max(0.0, bufferedAheadSeconds))
		);
		int bufferedUnits = secondsToSeekbarUnits(bufferedEnd);
		bufferedUnits = Math.max(
			0,
			Math.min(binding.videoSeekbar.getMax(), bufferedUnits)
		);
		
		if (binding.videoSeekbar.getSecondaryProgress() != bufferedUnits) {
			binding.videoSeekbar.setSecondaryProgress(bufferedUnits);
		}
	}
	
	private void refreshControllerTimelineNow() {
		if (
			binding == null
			|| mediaPlayer == null
			|| binding.videoSeekbar == null
		) {
			return;
		}
		
		Double positionValue = mediaPlayer.getPositionSeconds();
		Double durationValue = mediaPlayer.getDurationSeconds();
		
		if (
			positionValue == null
			|| durationValue == null
			|| durationValue <= 0.0
		) {
			return;
		}
		
		double position = Math.max(0.0, positionValue);
		double duration = Math.max(0.0, durationValue);
		
		lastTimelineUiUpdateElapsed = 0L;
		lastTimelinePositionSecond = Math.max(0L, (long) position);
		lastTimelineDurationSecond = Math.max(0L, (long) duration);
		
		if (!tvScrubbing) {
			binding.currentTime.setText(formatTime(position));
		}
		binding.totalTime.setText(formatTime(duration));
		
		if (!userSeeking && !tvScrubbing) {
			setSeekbarPositionSeconds(position, duration);
		}
	}

	private String formatTime(double seconds) {
		
		long totalSeconds =
		Math.max(
		0,
		(long) seconds
		);
		
		long hours =
		totalSeconds / 3600;
		
		long minutes =
		(totalSeconds % 3600) / 60;
		
		long secs =
		totalSeconds % 60;
		
		if (hours > 0) {
			
			return String.format(
			Locale.US,
			"%02d:%02d:%02d",
			hours,
			minutes,
			secs
			);
		}
		
		return String.format(
		Locale.US,
		"%02d:%02d",
		minutes,
		secs
		);
	}
	
	private void updatePlayPauseButton() {
		updatePlayPauseButton(true);
	}
	
	
	private void updatePlayPauseButton(
	boolean animate
	) {
		
		if (
		mediaPlayer == null ||
		playPauseMorphDrawable == null
		) {
			return;
		}
		
		
		/*
* The button displays the ACTION available
* to the user:
*
* player paused  -> show PLAY
* player playing -> show PAUSE
*/		
		boolean showPauseIcon =
		!mediaPlayer.isPaused();
		
		
		playPauseMorphDrawable.setShowingPause(
		showPauseIcon,
		animate && !classicPlayerTheme
		);
		
		
		binding.playPauseButton
		.setContentDescription(
		showPauseIcon
		? "Pause"
		: "Play"
		);

		if (binding.videoSeekbar instanceof MpvExSeekBar) {
			((MpvExSeekBar) binding.videoSeekbar).setPaused(!showPauseIcon);
		}
	}
	
	
	private void showControls() {
		
		if (controlsLocked) {
			showLockedUnlockControl();
			return;
		}

		
		if (nowPlayingBadge != null) {
			nowPlayingBadge.cancelAndHide();
		}
		
		if (pauseIdlePrompt != null) {
			pauseIdlePrompt.onResumedOrDismissed();
		}
		
		hideGestureIndicatorNow();
		
		if (isTvDevice) {
			binding.controllerOverlay.animate().cancel();
			binding.topControls.animate().cancel();
			binding.bottomControls.animate().cancel();
			binding.centerControls.animate().cancel();
			
			controlsVisible = true;
			binding.controllerOverlay.setVisibility(View.VISIBLE);
			binding.controllerOverlay.setAlpha(1f);
			binding.topControls.setVisibility(View.VISIBLE);
			binding.topControls.setAlpha(1f);
			binding.topControls.setTranslationY(0f);
			binding.bottomControls.setVisibility(View.VISIBLE);
			binding.bottomControls.setAlpha(1f);
			binding.bottomControls.setTranslationY(0f);
			binding.centerControls.setVisibility(View.VISIBLE);
			binding.centerControls.setAlpha(1f);
			binding.centerControls.setScaleX(1f);
			binding.centerControls.setScaleY(1f);
			
			/* Top/bottom gradients are enough on TV; avoid an extra full-screen blend. */
			binding.globalScrim.setVisibility(View.GONE);
			binding.topScrim.setVisibility(View.VISIBLE);
			binding.bottomScrim.setVisibility(View.VISIBLE);
			
			refreshControllerTimelineNow();
			scheduleControlsAutoHide();
			return;
		}
		
		if (controlsVisible &&
		binding.controllerOverlay.getVisibility() == View.VISIBLE) {
			
			/*
* Re-arm the correct timeout for the current device.
* TV gets the longer 8 second window from
* scheduleControlsAutoHide().
*/			
			scheduleControlsAutoHide();
			
			return;
		}
		
		controlsVisible = true;
		
		binding.controllerOverlay
		.animate()
		.cancel();
		
		binding.topControls
		.animate()
		.cancel();
		
		binding.bottomControls
		.animate()
		.cancel();
		
		binding.centerControls
		.animate()
		.cancel();
		
		
		binding.controllerOverlay.setVisibility(View.VISIBLE);
		
		
		// Initial animation state
		binding.controllerOverlay.setAlpha(0f);
		
		binding.topControls.setAlpha(0f);
		binding.topControls.setTranslationY(-14f);
		
		binding.bottomControls.setAlpha(0f);
		binding.bottomControls.setTranslationY(18f);
		
		binding.centerControls.setAlpha(0f);
		binding.centerControls.setScaleX(0.94f);
		binding.centerControls.setScaleY(0.94f);
		
		
		// Overall backdrop fade
		binding.controllerOverlay
		.animate()
		.alpha(1f)
		.setDuration(200)
		.setInterpolator(
		new android.view.animation.DecelerateInterpolator()
		)
		.start();
		
		
		// Top controls slide gently down
		binding.topControls
		.animate()
		.alpha(1f)
		.translationY(0f)
		.setDuration(220)
		.setInterpolator(
		new android.view.animation.DecelerateInterpolator()
		)
		.start();
		
		
		// Bottom controls slide gently upward
		binding.bottomControls
		.animate()
		.alpha(1f)
		.translationY(0f)
		.setDuration(240)
		.setInterpolator(
		new android.view.animation.DecelerateInterpolator()
		)
		.start();
		
		
		// Center playback controls softly scale in
		binding.centerControls
		.animate()
		.alpha(1f)
		.scaleX(1f)
		.scaleY(1f)
		.setDuration(180)
		.setInterpolator(
		new android.view.animation.DecelerateInterpolator()
		)
		.start();
		
		
		scheduleControlsAutoHide();
	}
	
	private void hideControls() {
		
		if (controlsLocked) {
			hideLockedUnlockControl();
			return;
		}

		
		if (!controlsVisible) {
			return;
		}
		
		if (isTvDevice && tvScrubbing) {
			scheduleControlsAutoHide();
			return;
		}
		
		if (isTvDevice) {
			hideTvSeekPreview();
			controlsVisible = false;
			armPauseIdlePromptIfPaused();
			playerHandler.removeCallbacks(hideControlsRunnable);
			
			binding.controllerOverlay.animate().cancel();
			binding.topControls.animate().cancel();
			binding.bottomControls.animate().cancel();
			binding.centerControls.animate().cancel();
			binding.controllerOverlay.setVisibility(View.GONE);
			binding.controllerOverlay.setAlpha(1f);
			
			if (
				nowPlayingBadge != null
				&& mediaPlayer != null
				&& !mediaPlayer.isPaused()
			) {
				nowPlayingBadge.showAfterControlsHidden(
					buildNowPlayingMetadataText(),
					videoTitle
				);
			}
			return;
		}
		
		controlsVisible = false;
			armPauseIdlePromptIfPaused();
		
		playerHandler.removeCallbacks(
		hideControlsRunnable
		);
		
		
		binding.controllerOverlay
		.animate()
		.cancel();
		
		binding.topControls
		.animate()
		.cancel();
		
		binding.bottomControls
		.animate()
		.cancel();
		
		binding.centerControls
		.animate()
		.cancel();
		
		
		// Top moves slightly upward
		binding.topControls
		.animate()
		.alpha(0f)
		.translationY(-10f)
		.setDuration(160)
		.setInterpolator(
		new android.view.animation.AccelerateInterpolator()
		)
		.start();
		
		
		// Bottom moves slightly downward
		binding.bottomControls
		.animate()
		.alpha(0f)
		.translationY(14f)
		.setDuration(170)
		.setInterpolator(
		new android.view.animation.AccelerateInterpolator()
		)
		.start();
		
		
		// Center gently shrinks
		binding.centerControls
		.animate()
		.alpha(0f)
		.scaleX(0.95f)
		.scaleY(0.95f)
		.setDuration(140)
		.start();
		
		
		// Fade scrims + complete controller
		binding.controllerOverlay
		.animate()
		.alpha(0f)
		.setDuration(190)
		.withEndAction(new Runnable() {
			
			@Override
			public void run() {
				
				if (!controlsVisible) {
					
					binding.controllerOverlay.setVisibility(
					View.GONE
					);
					
					// Reset state for next opening.
					binding.controllerOverlay.setAlpha(1f);
					
					binding.topControls.setAlpha(1f);
					binding.topControls.setTranslationY(0f);
					
					binding.bottomControls.setAlpha(1f);
					binding.bottomControls.setTranslationY(0f);
					
					binding.centerControls.setAlpha(1f);
					binding.centerControls.setScaleX(1f);
					binding.centerControls.setScaleY(1f);
					if (
					nowPlayingBadge != null
					&& mediaPlayer != null
					&& !mediaPlayer.isPaused()
					) {
						nowPlayingBadge.showAfterControlsHidden(
						buildNowPlayingMetadataText(),
						videoTitle
						);
					}
				}
			}
		})
		.start();
	}
	
	private void showSpeedDialog() {
		showPlayerSettingsPanel(
			PlayerSettingsPage.SPEED,
			binding != null ? binding.speedButton : null
		);
	}
	
	private void showResizeDialog() {
		showPlayerSettingsPanel(
			PlayerSettingsPage.RESIZE,
			binding != null ? binding.resizeButton : null
		);
	}

	private void showSubtitleDialog() {
		showPlayerSettingsPanel(
			PlayerSettingsPage.SUBTITLES,
			binding != null ? binding.subtitleButton : null
		);
	}
	
	private void renderSubtitleTracks(
	PlayerSettingsPanelUi ui
	) {
		renderSubtitleDetail(ui);
	}
	
	private void renderExternalSubtitles(
	PlayerSettingsPanelUi ui
	) {
		renderSubtitleDetail(ui);
	}
	
	private TextView createDialogActionText(String text) {
		TextView view = new TextView(this);
		view.setText(text);
		view.setTextColor(Color.parseColor("#D5EA32"));
		view.setTextSize(isTvDevice ? 16f : 14f);
		view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
		view.setGravity(Gravity.CENTER_VERTICAL);
		view.setPadding(dp(16), dp(14), dp(16), dp(14));
		view.setClickable(true);
		view.setFocusable(isTvDevice);
		view.setFocusableInTouchMode(false);
		return view;
	}
	
	private void renderSubtitleSettings(PlayerSettingsPanelUi ui) {
		renderSubtitleAppearanceDetail(ui);
	}
	
	private TextView createDialogSectionTitle(String text) {
		TextView view = new TextView(this);
		view.setText(text != null ? text.toUpperCase(Locale.US) : "");
		view.setTextColor(Color.parseColor("#8D9582"));
		view.setTextSize(isTvDevice ? 12f : 10.5f);
		view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
		view.setLetterSpacing(0.10f);
		view.setPadding(dp(4), dp(18), dp(4), dp(8));
		return view;
	}
	
	
	// ============================================================
	// ONLINE SUBTITLES — OPENSUBTITLES VIA STREMIO
	// ============================================================
	private void renderOnlineSubtitleMatches(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Online • OpenSubtitles");

		if (!StreamixSettings.isOnlineSubtitlesEnabled(this)) {
			addPanelInfoText(
				ui.options,
				"Online subtitles are disabled in Streamix Settings."
			);
			return;
		}

		if (localImdbId == null || localImdbId.isEmpty()) {
			if (tmdbId <= 0L || tmdbId > Integer.MAX_VALUE) {
				addPanelInfoText(
					ui.options,
					"This title has neither a usable IMDb ID nor a TMDB ID, so online subtitles cannot be searched."
				);
				return;
			}

			if (!imdbIdentityResolutionRunning && imdbIdentityResolutionError.isEmpty()) {
				ensureCurrentImdbIdentity();
			}

			if (imdbIdentityResolutionRunning) {
				addPanelInfoText(
					ui.options,
					"Finding this title's IMDb ID from its TMDB identity…"
				);
				return;
			}

			if (!imdbIdentityResolutionError.isEmpty()) {
				addPanelInfoText(ui.options, imdbIdentityResolutionError);
				ui.options.addView(
					createSettingsRow(
						"Retry title lookup",
						"Resolve the IMDb ID from TMDB and reload OpenSubtitles",
						"RETRY",
						false,
						false,
						v -> {
							imdbIdentityResolutionError = "";
							ensureCurrentImdbIdentity();
							renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
						}
					)
				);
			}
			return;
		}

		final String mediaKey = buildOnlineSubtitleMediaKey();
		if (mediaKey.isEmpty()) {
			addPanelInfoText(
				ui.options,
				"Streamix resolved the title identity, but the current movie or episode key is incomplete."
			);
			return;
		}

		if (!mediaKey.equals(onlineSubtitleSearchKey)) {
			onlineSubtitleResults.clear();
			onlineSubtitleSearchError = "";
			if (!mediaKey.equals(manuallySelectedOnlineSubtitleMediaKey)) {
				selectedOnlineSubtitleResultKey = "";
			}
			startOnlineSubtitleSearch(ui, mediaKey);
		}

		if (onlineSubtitleSearchRunning && mediaKey.equals(onlineSubtitleSearchKey)) {
			addPanelInfoText(
				ui.options,
				"Searching OpenSubtitles for available releases…"
			);
			return;
		}

		if (!onlineSubtitleSearchError.isEmpty()) {
			addPanelInfoText(ui.options, onlineSubtitleSearchError);
			addOnlineSubtitleRefreshRow(ui);
			return;
		}

		if (onlineSubtitleResults.isEmpty()) {
			addPanelInfoText(
				ui.options,
				"No compatible online subtitles were returned for this title."
			);
			addOnlineSubtitleRefreshRow(ui);
			return;
		}

		final String preferredCode = StreamixSettings.subtitleLanguageCode(
			StreamixSettings.getSubtitleLanguage(this)
		);
		final String secondaryCode = StreamixSettings.subtitleLanguageCode(
			StreamixSettings.getSubtitleSecondary(this)
		);

		ArrayList<OpenSubtitlesClient.SubtitleResult> ordered =
			new ArrayList<>(onlineSubtitleResults);

		Collections.sort(
			ordered,
			new Comparator<OpenSubtitlesClient.SubtitleResult>() {
				@Override
				public int compare(
					OpenSubtitlesClient.SubtitleResult a,
					OpenSubtitlesClient.SubtitleResult b
				) {
					int aPriority = onlineSubtitleLanguagePriority(
						a != null ? a.languageCode : "",
						preferredCode,
						secondaryCode
					);
					int bPriority = onlineSubtitleLanguagePriority(
						b != null ? b.languageCode : "",
						preferredCode,
						secondaryCode
					);

					if (aPriority != bPriority) {
						return Integer.compare(aPriority, bPriority);
					}

					String aLanguage = a != null && a.languageName != null
						? a.languageName
						: "";
					String bLanguage = b != null && b.languageName != null
						? b.languageName
						: "";

					int byLanguage = aLanguage.compareToIgnoreCase(bLanguage);
					if (byLanguage != 0) return byLanguage;

					int aScore = a != null ? a.score : 0;
					int bScore = b != null ? b.score : 0;
					if (aScore != bScore) return Integer.compare(bScore, aScore);

					String aFile = a != null && a.fileName != null ? a.fileName : "";
					String bFile = b != null && b.fileName != null ? b.fileName : "";
					return aFile.compareToIgnoreCase(bFile);
				}
			}
		);

		addPanelInfoText(
			ui.options,
			ordered.size()
			+ (ordered.size() == 1 ? " release" : " releases")
			+ " available • preferred languages are listed first"
		);

		for (final OpenSubtitlesClient.SubtitleResult result : ordered) {
			if (result == null) continue;

			final String resultKey = onlineSubtitleResultKey(result);
			final boolean downloading =
				!resultKey.isEmpty()
				&& resultKey.equals(onlineSubtitleDownloadKey);
			final boolean selected =
				!resultKey.isEmpty()
				&& resultKey.equals(selectedOnlineSubtitleResultKey);

			String language =
				result.languageName != null && !result.languageName.trim().isEmpty()
				? result.languageName.trim()
				: (
					result.languageCode != null && !result.languageCode.trim().isEmpty()
					? result.languageCode.toUpperCase(Locale.US)
					: "Subtitle"
				);

			ui.options.addView(
				createSettingsRow(
					language,
					buildOnlineSubtitleDescription(result),
					downloading ? "LOADING" : buildOnlineSubtitleValue(result),
					selected,
					false,
					v -> {
						if (onlineSubtitleDownloadKey != null
							&& !onlineSubtitleDownloadKey.isEmpty()) {
							Toast.makeText(
								PlayerActivity.this,
								"Another subtitle is still loading…",
								Toast.LENGTH_SHORT
							).show();
							return;
						}

						downloadOnlineSubtitleResult(result, ui, mediaKey);
					}
				)
			);
		}

		addOnlineSubtitleRefreshRow(ui);
	}

	private void addOnlineSubtitleRefreshRow(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		ui.options.addView(
			createSettingsRow(
				"Refresh OpenSubtitles",
				"Query the online subtitle catalogue again",
				"REFRESH",
				false,
				false,
				v -> refreshOnlineSubtitleSearch(ui)
			)
		);
	}

	private void refreshOnlineSubtitleSearch(final PlayerSettingsPanelUi ui) {
		onlineSubtitleSearchGeneration++;
		onlineSubtitleSearchRunning = false;
		onlineSubtitleSearchKey = "";
		onlineSubtitleSearchError = "";
		onlineSubtitleResults.clear();

		if (
			ui != null
			&& ui.dialog != null
			&& ui.dialog.isShowing()
			&& ui.page == PlayerSettingsPage.SUBTITLES
		) {
			renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
		}
	}

	private void ensureCurrentImdbIdentity() {
		if (localImdbId != null && !localImdbId.isEmpty()) {
			imdbIdentityResolutionError = "";
			return;
		}

		if (imdbIdentityResolutionRunning) {
			return;
		}

		if (tmdbId <= 0L || tmdbId > Integer.MAX_VALUE) {
			imdbIdentityResolutionError =
				"Streamix cannot resolve an IMDb ID because this title has no usable TMDB ID.";
			refreshSubtitlePanelAfterIdentityChange();
			return;
		}

		final int generation = ++imdbIdentityResolutionGeneration;
		imdbIdentityResolutionRunning = true;
		imdbIdentityResolutionError = "";

		TmdbImdbResolver.resolve(
			this,
			(int) tmdbId,
			seriesMode ? "tv" : "movie",
			new TmdbImdbResolver.Callback() {
				@Override
				public void onResolved(String imdbId) {
					if (generation != imdbIdentityResolutionGeneration) return;

					imdbIdentityResolutionRunning = false;

					String resolved = normalizeLocalImdbId(imdbId);

					if (resolved.isEmpty()) {
						imdbIdentityResolutionError =
							"TMDB metadata was found, but no IMDb ID was returned for this title.";
						handleImdbIdentityResolutionFinished(false);
						return;
					}

					localImdbId = resolved;
					imdbIdentityResolutionError = "";

					/* Identity changed from TMDB-only to IMDb-aware: invalidate subtitle caches. */
					onlineSubtitleSearchGeneration++;
					onlineSubtitleSearchRunning = false;
					onlineSubtitleSearchKey = "";
					onlineSubtitleSearchError = "";
					onlineSubtitleResults.clear();
					autoSubtitleAttemptKey = "";

					Log.d(
						TAG,
						"TMDB_IMDB_RESOLVED tmdb=" + tmdbId
						+ " type=" + (seriesMode ? "tv" : "movie")
						+ " imdb=" + localImdbId
					);

					handleImdbIdentityResolutionFinished(true);
				}

				@Override
				public void onError(String message) {
					if (generation != imdbIdentityResolutionGeneration) return;

					imdbIdentityResolutionRunning = false;
					imdbIdentityResolutionError =
						message != null && !message.trim().isEmpty()
							? message.trim()
							: "Unable to resolve this TMDB title to an IMDb ID.";

					Log.w(
						TAG,
						"TMDB_IMDB_RESOLVE_FAILED tmdb=" + tmdbId
						+ " type=" + (seriesMode ? "tv" : "movie")
						+ " error=" + imdbIdentityResolutionError
					);

					handleImdbIdentityResolutionFinished(false);
				}
			}
		);
	}

	private void handleImdbIdentityResolutionFinished(boolean success) {
		refreshSubtitlePanelAfterIdentityChange();

		if (success) {
			scheduleAutoSubtitleCheck();

			if (localPlaybackWaitingForImdb) {
				localPlaybackWaitingForImdb = false;
				startLocalStreamingPlayback();
			}
			return;
		}

		if (localPlaybackWaitingForImdb) {
			localPlaybackWaitingForImdb = false;
			showStreamError(
				"IMDB_ID_MISSING",
				imdbIdentityResolutionError.isEmpty()
					? "Streamix could not resolve the IMDb ID required for this title."
					: imdbIdentityResolutionError
			);
		}
	}

	private void refreshSubtitlePanelAfterIdentityChange() {
		final PlayerSettingsPanelUi ui = activePlayerSettingsPanel;

		if (
			ui == null
			|| ui.dialog == null
			|| !ui.dialog.isShowing()
			|| ui.page != PlayerSettingsPage.SUBTITLES
		) {
			return;
		}

		playerHandler.post(
			new Runnable() {
				@Override
				public void run() {
					if (
						ui.dialog != null
						&& ui.dialog.isShowing()
						&& ui.page == PlayerSettingsPage.SUBTITLES
					) {
						renderPlayerSettingsPage(
							ui,
							PlayerSettingsPage.SUBTITLES
						);
					}
				}
			}
		);
	}

	private void startOnlineSubtitleSearch(
		final PlayerSettingsPanelUi ui,
		final String mediaKey
	) {
		if (mediaKey == null || mediaKey.isEmpty()) return;

		final int generation = ++onlineSubtitleSearchGeneration;
		onlineSubtitleSearchRunning = true;
		onlineSubtitleSearchKey = mediaKey;
		onlineSubtitleSearchError = "";

		OpenSubtitlesClient.SearchRequest request =
			buildOpenSubtitlesSearchRequest("");

		OpenSubtitlesClient.search(
			this,
			request,
			new OpenSubtitlesClient.SearchCallback() {
				@Override
				public void onSuccess(
					java.util.List<OpenSubtitlesClient.SubtitleResult> results
				) {
					if (generation != onlineSubtitleSearchGeneration) return;
					if (!mediaKey.equals(buildOnlineSubtitleMediaKey())) return;

					onlineSubtitleSearchRunning = false;
					onlineSubtitleSearchError = "";
					onlineSubtitleResults.clear();

					if (results != null) {
						onlineSubtitleResults.addAll(results);
					}

					refreshOnlineSubtitlePanelIfVisible(ui);
				}

				@Override
				public void onError(String message, boolean configurationError) {
					if (generation != onlineSubtitleSearchGeneration) return;
					if (!mediaKey.equals(buildOnlineSubtitleMediaKey())) return;

					onlineSubtitleSearchRunning = false;
					onlineSubtitleResults.clear();
					onlineSubtitleSearchError =
						message != null && !message.trim().isEmpty()
						? message.trim()
						: "Unable to load online subtitles right now.";

					refreshOnlineSubtitlePanelIfVisible(ui);
				}
			}
		);
	}

	private void downloadOnlineSubtitleResult(
		final OpenSubtitlesClient.SubtitleResult result,
		final PlayerSettingsPanelUi ui,
		final String mediaKey
	) {
		if (result == null || mediaKey == null || mediaKey.isEmpty()) return;

		final String resultKey = onlineSubtitleResultKey(result);
		if (resultKey.isEmpty()) return;

		onlineSubtitleDownloadKey = resultKey;
		pendingManualOnlineSubtitleMediaKey = mediaKey;
		refreshOnlineSubtitlePanelIfVisible(ui);

		OpenSubtitlesClient.download(
			this,
			buildOpenSubtitlesSearchRequest(result.languageCode),
			result,
			new OpenSubtitlesClient.Callback() {
				@Override
				public void onSuccess(OpenSubtitlesClient.DownloadedSubtitle subtitle) {
					if (resultKey.equals(onlineSubtitleDownloadKey)) {
						onlineSubtitleDownloadKey = "";
					}

					if (!mediaKey.equals(buildOnlineSubtitleMediaKey())) return;

					if (
						subtitle == null
						|| subtitle.file == null
						|| !subtitle.file.isFile()
						|| mediaPlayer == null
					) {
						if (mediaKey.equals(pendingManualOnlineSubtitleMediaKey)) {
							pendingManualOnlineSubtitleMediaKey = "";
						}
						refreshOnlineSubtitlePanelIfVisible(ui);
						return;
					}

					manuallySelectedOnlineSubtitleMediaKey = mediaKey;
					if (mediaKey.equals(pendingManualOnlineSubtitleMediaKey)) {
						pendingManualOnlineSubtitleMediaKey = "";
					}
					selectedOnlineSubtitleResultKey = resultKey;

					String languageLabel =
						result.languageName != null && !result.languageName.trim().isEmpty()
						? result.languageName.trim()
						: StreamixSettings.subtitleLanguageLabel(subtitle.languageCode);

					String trackLabel = languageLabel + " • OpenSubtitles";

					mediaPlayer.addSubtitle(
						subtitle.file.getAbsolutePath(),
						trackLabel,
						subtitle.languageCode
					);

					if (binding != null && binding.subtitleValue != null) {
						binding.subtitleValue.setText(languageLabel);
					}

					Toast.makeText(
						PlayerActivity.this,
						languageLabel + " subtitle loaded",
						Toast.LENGTH_SHORT
					).show();

					refreshOnlineSubtitlePanelIfVisible(ui);
				}

				@Override
				public void onNotFound() {
					if (resultKey.equals(onlineSubtitleDownloadKey)) {
						onlineSubtitleDownloadKey = "";
					}

					if (mediaKey.equals(pendingManualOnlineSubtitleMediaKey)) {
						pendingManualOnlineSubtitleMediaKey = "";
					}

					if (!mediaKey.equals(buildOnlineSubtitleMediaKey())) return;

					Toast.makeText(
						PlayerActivity.this,
						"This subtitle is no longer available.",
						Toast.LENGTH_LONG
					).show();

					refreshOnlineSubtitlePanelIfVisible(ui);
				}

				@Override
				public void onError(String message, boolean configurationError) {
					if (resultKey.equals(onlineSubtitleDownloadKey)) {
						onlineSubtitleDownloadKey = "";
					}

					if (mediaKey.equals(pendingManualOnlineSubtitleMediaKey)) {
						pendingManualOnlineSubtitleMediaKey = "";
					}

					if (!mediaKey.equals(buildOnlineSubtitleMediaKey())) return;

					Toast.makeText(
						PlayerActivity.this,
						message != null && !message.trim().isEmpty()
							? message.trim()
							: "Unable to download this subtitle.",
						Toast.LENGTH_LONG
					).show();

					refreshOnlineSubtitlePanelIfVisible(ui);
				}
			}
		);
	}

	private void refreshOnlineSubtitlePanelIfVisible(final PlayerSettingsPanelUi ui) {
		if (
			ui != null
			&& ui.dialog != null
			&& ui.dialog.isShowing()
			&& ui.page == PlayerSettingsPage.SUBTITLES
		) {
			renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
		}
	}

	private OpenSubtitlesClient.SearchRequest buildOpenSubtitlesSearchRequest(
		String languageCode
	) {
		return new OpenSubtitlesClient.SearchRequest(
			localImdbId,
			tmdbId,
			episodeTmdbId,
			seriesMode,
			seasonNumber,
			episodeNumber,
			videoTitle,
			releaseYear,
			languageCode
		);
	}

	private String buildOnlineSubtitleMediaKey() {
		return buildLocalVideoId(seasonNumber, episodeNumber);
	}

	private boolean hasManualOnlineSubtitleForCurrentMedia() {
		String key = buildOnlineSubtitleMediaKey();
		if (key.isEmpty()) return false;

		return key.equals(manuallySelectedOnlineSubtitleMediaKey)
			|| key.equals(pendingManualOnlineSubtitleMediaKey);
	}

	private int onlineSubtitleLanguagePriority(
		String languageCode,
		String preferredCode,
		String secondaryCode
	) {
		String language = languageCode == null ? "" : languageCode.trim().toLowerCase(Locale.US);
		String preferred = preferredCode == null ? "" : preferredCode.trim().toLowerCase(Locale.US);
		String secondary = secondaryCode == null ? "" : secondaryCode.trim().toLowerCase(Locale.US);

		if (!preferred.isEmpty() && preferred.equals(language)) return 0;
		if (!secondary.isEmpty() && secondary.equals(language)) return 1;
		return 2;
	}

	private String onlineSubtitleResultKey(OpenSubtitlesClient.SubtitleResult result) {
		if (result == null) return "";
		String key = result.stableKey();
		return key == null ? "" : key.trim();
	}

	private String buildOnlineSubtitleDescription(OpenSubtitlesClient.SubtitleResult result) {
		if (result == null) return "OpenSubtitles";

		StringBuilder text = new StringBuilder();
		appendSubtitleMeta(text, result.releaseName);
		appendSubtitleMeta(text, result.fileName);
		appendSubtitleMeta(text, result.releaseFormat);
		appendSubtitleMeta(text, result.releaseGroup);

		return text.length() > 0 ? text.toString() : "OpenSubtitles";
	}

	private void appendSubtitleMeta(StringBuilder target, String value) {
		if (target == null || value == null || value.trim().isEmpty()) return;
		if (target.length() > 0) target.append(" • ");
		target.append(value.trim());
	}

	private String buildOnlineSubtitleValue(OpenSubtitlesClient.SubtitleResult result) {
		if (result == null) return "";

		if (result.fpsMilli > 0) {
			double fps = result.fpsMilli / 1000.0;
			if (Math.abs(fps - Math.rint(fps)) < 0.0005) {
				return String.format(Locale.US, "%.0f FPS", fps);
			}
			return String.format(Locale.US, "%.3f FPS", fps);
		}

		String extension = getExtension(result.fileName);
		if (extension != null) {
			extension = extension.replace(".", "").trim();
			if (!extension.isEmpty()) return extension.toUpperCase(Locale.US);
		}

		return "ONLINE";
	}

	// ============================================================
	// LOCAL SUBTITLES — DOWNLOADS FOLDER MATCHING
	// ============================================================
	private void renderLocalSubtitleMatches(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Local subtitles");

		final String currentKey = buildLocalSubtitleScanKey();
		final String savedTree = getSavedSubtitleDownloadTree();

		if (!localSubtitleScanRunning && currentKey.equals(localSubtitleScanKey)) {
			renderLocalSubtitleCandidateRows(ui);
			return;
		}

		addPanelInfoText(
		ui.options,
		savedTree.isEmpty()
		? "Searching readable Downloads storage…"
		: "Searching Downloads for subtitles that match this title…"
		);

		if (!localSubtitleScanRunning) {
			startLocalSubtitleScan(ui, currentKey, savedTree);
		}
	}
	
	private void renderLocalSubtitleCandidateRows(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		if (localSubtitleMatches.isEmpty()) {
			addPanelInfoText(
			ui.options,
			"No matching .srt subtitle was found in Downloads."
			);
		} else {
			for (final LocalSubtitleCandidate candidate : localSubtitleMatches) {
				ui.options.addView(
				createSettingsRow(
				candidate.name,
				"Downloads • Local SRT",
				null,
				false,
				false,
				v -> loadLocalSubtitleCandidate(candidate, ui)
				)
				);
			}
		}

		ui.options.addView(createSettingsRow(
		"Refresh Downloads",
		"Scan again for matching subtitle files",
		"REFRESH",
		false,
		false,
		v -> {
			localSubtitleScanKey = "";
			localSubtitleMatches.clear();
			renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
		}
		));

		ui.options.addView(createSettingsRow(
		getSavedSubtitleDownloadTree().isEmpty()
		? "Link Downloads folder"
		: "Change Downloads folder",
		"Grant Streamix access to your subtitle folder",
		"+",
		false,
		false,
		v -> openSubtitleDownloadTreePicker(ui)
		));
	}
	
	private void startLocalSubtitleScan(
	final PlayerSettingsPanelUi ui,
	final String scanKey,
	final String savedTree
	) {
		localSubtitleScanRunning = true;
		
		new Thread(new Runnable() {
			@Override
			public void run() {
				final ArrayList<LocalSubtitleCandidate> found = new ArrayList<>();
				final HashSet<String> seen = new HashSet<>();
				
				/*
* Best-effort direct Downloads scan first. This works on legacy/
* permissive Android TV builds. On scoped-storage devices it simply
* returns no readable files and we fall back to the persisted SAF tree.
*/				
				try {
					File downloads = Environment.getExternalStoragePublicDirectory(
					Environment.DIRECTORY_DOWNLOADS
					);
					scanLegacySubtitleDirectory(downloads, found, seen, 0);
				} catch (Throwable directError) {
					Log.d(TAG, "Direct Downloads subtitle scan unavailable", directError);
				}
				
				if (savedTree != null && !savedTree.trim().isEmpty()) {
					try {
						scanSubtitleDocumentTree(Uri.parse(savedTree), found, seen);
					} catch (Throwable treeError) {
						Log.w(TAG, "Unable to scan linked Downloads folder", treeError);
					}
				}
				
				Collections.sort(found, new Comparator<LocalSubtitleCandidate>() {
					@Override
					public int compare(LocalSubtitleCandidate a, LocalSubtitleCandidate b) {
						int byScore = Integer.compare(b.score, a.score);
						if (byScore != 0) return byScore;
						return a.name.compareToIgnoreCase(b.name);
					}
				});
				
				/* Keep the dialog useful even if Downloads contains many subtitle files. */
				if (found.size() > 12) {
					found.subList(12, found.size()).clear();
				}
				
				runOnUiThread(new Runnable() {
					@Override
					public void run() {
						localSubtitleScanRunning = false;
						localSubtitleScanKey = scanKey;
						localSubtitleMatches.clear();
						localSubtitleMatches.addAll(found);
						
						if (
						ui != null &&
						ui.dialog != null &&
						ui.dialog.isShowing() &&
						ui.page == PlayerSettingsPage.SUBTITLES
						) {
							renderPlayerSettingsPage(
							ui,
							PlayerSettingsPage.SUBTITLES
							);
						}
					}
				});
			}
		}).start();
	}
	
	private void scanLegacySubtitleDirectory(
	File directory,
	ArrayList<LocalSubtitleCandidate> found,
	HashSet<String> seen,
	int depth
	) {
		if (directory == null || depth > 5 || !directory.isDirectory() || !directory.canRead()) return;
		File[] files;
		try {
			files = directory.listFiles();
		} catch (Throwable ignored) {
			return;
		}
		if (files == null) return;
		
		for (File file : files) {
			if (file == null) continue;
			if (file.isDirectory()) {
				scanLegacySubtitleDirectory(file, found, seen, depth + 1);
				continue;
			}
			String name = file.getName();
			if (!isSrtFileName(name)) continue;
			int score = scoreSubtitleFileName(name);
			if (score < 70) continue;
			String key = "name:" + name.toLowerCase(Locale.US);
			if (!seen.add(key)) continue;
			found.add(new LocalSubtitleCandidate(Uri.fromFile(file), name, score));
		}
	}
	
	private void scanSubtitleDocumentTree(
	Uri treeUri,
	ArrayList<LocalSubtitleCandidate> found,
	HashSet<String> seen
	) {
		if (treeUri == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return;
		String rootId = android.provider.DocumentsContract.getTreeDocumentId(treeUri);
		int[] visited = new int[] { 0 };
		scanSubtitleDocumentChildren(treeUri, rootId, found, seen, visited, 0);
	}
	
	private void scanSubtitleDocumentChildren(
	Uri treeUri,
	String parentDocumentId,
	ArrayList<LocalSubtitleCandidate> found,
	HashSet<String> seen,
	int[] visited,
	int depth
	) {
		if (treeUri == null || parentDocumentId == null || depth > 7 || visited[0] > 5000) return;
		
		Uri childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
		treeUri,
		parentDocumentId
		);
		
		String[] projection = new String[] {
			android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
			android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
			android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE
		};
		
		android.database.Cursor cursor = null;
		try {
			cursor = getContentResolver().query(childrenUri, projection, null, null, null);
			if (cursor == null) return;
			
			int idIndex = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID);
			int nameIndex = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME);
			int mimeIndex = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE);
			
			while (cursor.moveToNext() && visited[0] <= 5000) {
				visited[0]++;
				String documentId = idIndex >= 0 ? cursor.getString(idIndex) : null;
				String name = nameIndex >= 0 ? cursor.getString(nameIndex) : null;
				String mime = mimeIndex >= 0 ? cursor.getString(mimeIndex) : null;
				if (documentId == null) continue;
				
				if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
					scanSubtitleDocumentChildren(treeUri, documentId, found, seen, visited, depth + 1);
					continue;
				}
				
				if (!isSrtFileName(name)) continue;
				int score = scoreSubtitleFileName(name);
				if (score < 70) continue;
				
				Uri documentUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(
				treeUri,
				documentId
				);
				String key = "name:" + name.toLowerCase(Locale.US);
				if (!seen.add(key)) continue;
				found.add(new LocalSubtitleCandidate(documentUri, name, score));
			}
		} catch (Throwable error) {
			Log.w(TAG, "Unable to query subtitle directory", error);
		} finally {
			if (cursor != null) cursor.close();
		}
	}
	
	private boolean isSrtFileName(String name) {
		return name != null && name.trim().toLowerCase(Locale.US).endsWith(".srt");
	}
	
	private String buildLocalSubtitleScanKey() {
		StringBuilder key = new StringBuilder();
		key.append(normalizeSubtitleName(videoTitle));
		key.append('|').append(releaseYear == null ? "" : releaseYear.trim());
		if (seriesMode) {
			key.append("|s").append(seasonNumber).append("e").append(episodeNumber);
			key.append('|').append(normalizeSubtitleName(episodeTitle));
		}
		return key.toString();
	}
	
	private int scoreSubtitleFileName(String fileName) {
		if (!isSrtFileName(fileName)) return 0;
		
		String candidate = normalizeSubtitleName(stripSubtitleExtension(fileName));
		String title = normalizeSubtitleName(videoTitle);
		if (candidate.isEmpty() || title.isEmpty()) return 0;
		
		HashSet<String> candidateTokens = subtitleTokenSet(candidate);
		HashSet<String> titleTokens = subtitleTokenSet(title);
		if (titleTokens.isEmpty()) return 0;
		
		String compactCandidate = candidate.replace(" ", "");
		String compactTitle = title.replace(" ", "");
		
		int matchedTitleTokens = 0;
		for (String token : titleTokens) {
			if (candidateTokens.contains(token)) matchedTitleTokens++;
		}
		double coverage = matchedTitleTokens / (double) titleTokens.size();
		
		int score = (int) Math.round(coverage * 55.0);
		if (compactCandidate.contains(compactTitle)) score += 40;
		if (coverage >= 0.999) score += 10;
		else if (coverage >= 0.70) score += 20;
		else if (coverage >= 0.60 && releaseYear != null && releaseYear.matches("\\d{4}")) score += 20;
		
		/* Very short titles such as Up / Us / It need a stronger boundary signal. */
		if (titleTokens.size() == 1 && compactTitle.length() <= 3) {
			String only = titleTokens.iterator().next();
			if (!candidateTokens.contains(only)) return 0;
			if (releaseYear != null && !releaseYear.trim().isEmpty() && candidateTokens.contains(releaseYear.trim())) {
				score += 25;
			} else if (!candidate.equals(title) && !candidate.startsWith(title + " ")) {
				return 0;
			}
		}
		
		if (releaseYear != null && releaseYear.matches("\\d{4}")) {
			if (candidateTokens.contains(releaseYear)) score += 15;
			else {
				java.util.regex.Matcher yearMatcher = java.util.regex.Pattern
				.compile("(?:19|20)\\d{2}")
				.matcher(candidate);
				if (yearMatcher.find() && !releaseYear.equals(yearMatcher.group())) score -= 18;
			}
		}
		
		if (seriesMode) {
			int episodeState = subtitleEpisodeMatchState(candidate, seasonNumber, episodeNumber);
			if (episodeState < 0) return 0; // Explicitly names a different S/E.
			if (episodeState > 0) score += 45;
			
			String normalizedEpisodeTitle = normalizeSubtitleName(episodeTitle);
			if (!normalizedEpisodeTitle.isEmpty()) {
				String compactEpisode = normalizedEpisodeTitle.replace(" ", "");
				if (compactCandidate.contains(compactEpisode)) score += 25;
			}
			
			/* For series, require either the exact episode marker or episode title. */
			if (episodeState == 0) {
				String normalizedEpisodeTitle2 = normalizeSubtitleName(episodeTitle);
				if (normalizedEpisodeTitle2.isEmpty()
				|| !compactCandidate.contains(normalizedEpisodeTitle2.replace(" ", ""))) {
					return 0;
				}
			}
		}
		
		return Math.max(0, Math.min(150, score));
	}
	
	private int subtitleEpisodeMatchState(String normalizedCandidate, int season, int episode) {
		String compact = normalizedCandidate.replace(" ", "");
		
		java.util.regex.Matcher se = java.util.regex.Pattern
		.compile("s0*(\\d{1,3})e0*(\\d{1,3})")
		.matcher(compact);
		if (se.find()) {
			int s = safeParseInt(se.group(1));
			int e = safeParseInt(se.group(2));
			return (s == season && e == episode) ? 1 : -1;
		}
		
		java.util.regex.Matcher xe = java.util.regex.Pattern
		.compile("(?:^|[^0-9])0*(\\d{1,3})x0*(\\d{1,3})(?:[^0-9]|$)")
		.matcher(normalizedCandidate);
		if (xe.find()) {
			int s = safeParseInt(xe.group(1));
			int e = safeParseInt(xe.group(2));
			return (s == season && e == episode) ? 1 : -1;
		}
		
		java.util.regex.Pattern words = java.util.regex.Pattern.compile(
		"season\\s*0*" + season + "\\s*(?:episode|ep|e)\\s*0*" + episode + "(?:\\D|$)"
		);
		if (words.matcher(normalizedCandidate).find()) return 1;
		
		return 0;
	}
	
	private int safeParseInt(String value) {
		try { return Integer.parseInt(value); }
		catch (Exception ignored) { return -1; }
	}
	
	private String normalizeSubtitleName(String value) {
		if (value == null) return "";
		String normalized = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
		.replaceAll("\\p{M}+", "")
		.toLowerCase(Locale.US);
		
		/* Common release separators and punctuation become token boundaries. */
		normalized = normalized
		.replace('&', ' ')
		.replaceAll("['’`]", "")
		.replaceAll("[^a-z0-9]+", " ")
		.replaceAll("\\s+", " ")
		.trim();
		return normalized;
	}
	
	private HashSet<String> subtitleTokenSet(String normalized) {
		HashSet<String> result = new HashSet<>();
		if (normalized == null || normalized.trim().isEmpty()) return result;
		for (String token : normalized.split("\\s+")) {
			if (!token.isEmpty()) result.add(token);
		}
		return result;
	}
	
	private String stripSubtitleExtension(String name) {
		if (name == null) return "";
		String value = name.trim();
		if (value.toLowerCase(Locale.US).endsWith(".srt")) {
			return value.substring(0, value.length() - 4);
		}
		return value;
	}
	
	private String getSavedSubtitleDownloadTree() {
		return getSharedPreferences(SUBTITLE_STORAGE_PREFS, MODE_PRIVATE)
		.getString(SUBTITLE_DOWNLOAD_TREE_KEY, "");
	}
	
	private void openSubtitleDownloadTreePicker(final PlayerSettingsPanelUi ui) {
		if (isFinishing()) return;

		final Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
		intent.addFlags(
		Intent.FLAG_GRANT_READ_URI_PERMISSION
		| Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
		| Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
		);

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			try {
				Uri initial = android.provider.DocumentsContract.buildDocumentUri(
				"com.android.externalstorage.documents",
				"primary:Download"
				);
				intent.putExtra(
				android.provider.DocumentsContract.EXTRA_INITIAL_URI,
				initial
				);
			} catch (Throwable ignored) {
			}
		}

		subtitleFolderReturnShouldResume = resumeAfterDialog;
		subtitlePickerPending = true;

		Runnable launchPicker = new Runnable() {
			@Override
			public void run() {
				try {
					startActivityForResult(
					intent,
					REQUEST_SUBTITLE_DOWNLOAD_TREE
					);
				} catch (android.content.ActivityNotFoundException e) {
					subtitlePickerPending = false;
					boolean resume = subtitleFolderReturnShouldResume;
					subtitleFolderReturnShouldResume = false;

					if (resume && mediaPlayer != null) {
						mediaPlayer.resume();
						updatePlayPauseButton();
					}

					resumeAfterDialog = false;

					Toast.makeText(
					PlayerActivity.this,
					isTvDevice
					? "This TV has no folder picker. Manual Choose subtitle file is still available."
					: "No folder picker is available on this device.",
					Toast.LENGTH_LONG
					).show();
				} catch (SecurityException e) {
					subtitlePickerPending = false;
					boolean resume = subtitleFolderReturnShouldResume;
					subtitleFolderReturnShouldResume = false;

					if (resume && mediaPlayer != null) {
						mediaPlayer.resume();
						updatePlayPauseButton();
					}

					resumeAfterDialog = false;

					Toast.makeText(
					PlayerActivity.this,
					"Downloads folder access is blocked on this device.",
					Toast.LENGTH_LONG
					).show();
				}
			}
		};

		if (ui != null && ui.dialog != null && ui.dialog.isShowing()) {
			dismissPlayerSettingsPanel(ui, launchPicker);
		} else {
			launchPicker.run();
		}
	}
	
	private void loadLocalSubtitleCandidate(
	final LocalSubtitleCandidate candidate,
	final PlayerSettingsPanelUi ui
	) {
		if (candidate == null || candidate.uri == null) return;

		new Thread(new Runnable() {
			@Override
			public void run() {
				try {
					final File localFile =
					copySubtitleUriToCache(
					candidate.uri,
					candidate.name
					);

					runOnUiThread(new Runnable() {
						@Override
						public void run() {
							if (mediaPlayer == null) return;

							mediaPlayer.addSubtitle(
							localFile.getAbsolutePath(),
							candidate.name
							);

							binding.subtitleValue.setText(
							candidate.name
							);

							playerHandler.postDelayed(
							new Runnable() {
								@Override
								public void run() {
									if (
									ui != null
									&& ui.dialog != null
									&& ui.dialog.isShowing()
									&& ui.page == PlayerSettingsPage.SUBTITLES
									) {
										renderPlayerSettingsPage(
										ui,
										PlayerSettingsPage.SUBTITLES
										);
									}
								}
							},
							250L
							);
						}
					});

				} catch (final Exception e) {
					runOnUiThread(new Runnable() {
						@Override
						public void run() {
							Toast.makeText(
							PlayerActivity.this,
							"Unable to load subtitle.",
							Toast.LENGTH_LONG
							).show();
						}
					});
				}
			}
		}).start();
	}
	
	private File copySubtitleUriToCache(Uri uri, String displayName) throws Exception {
		if (uri == null) throw new FileNotFoundException("Subtitle URI is empty");
		String name = displayName != null && !displayName.trim().isEmpty()
		? displayName.trim()
		: "subtitle.srt";
		String extension = getExtension(name);
		File subtitleFolder = new File(getCacheDir(), "subtitles");
		if (!subtitleFolder.exists() && !subtitleFolder.mkdirs() && !subtitleFolder.isDirectory()) {
			throw new IOException("Unable to create subtitle cache");
		}
		File localFile = new File(
		subtitleFolder,
		"subtitle_" + System.currentTimeMillis() + extension
		);
		
		InputStream input;
		if ("file".equalsIgnoreCase(uri.getScheme())) {
			String path = uri.getPath();
			if (path == null) throw new FileNotFoundException("Subtitle path is unavailable");
			input = new FileInputStream(new File(path));
		} else {
			input = getContentResolver().openInputStream(uri);
		}
		if (input == null) throw new FileNotFoundException("Unable to open subtitle");
		
		FileOutputStream output = null;
		try {
			output = new FileOutputStream(localFile);
			byte[] buffer = new byte[8192];
			int length;
			while ((length = input.read(buffer)) != -1) {
				output.write(buffer, 0, length);
			}
			output.flush();
		} finally {
			try { input.close(); } catch (Throwable ignored) { }
			if (output != null) try { output.close(); } catch (Throwable ignored) { }
		}
		return localFile;
	}
	
	private void openSubtitlePicker() {
		
		if (isFinishing()) {
			subtitlePickerPending = false;
			resumeAfterDialog = false;
			return;
		}
		
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1
		&& isDestroyed()) {
			
			subtitlePickerPending = false;
			resumeAfterDialog = false;
			return;
		}
		
		
		/*
* ============================================================
* FIRST CHOICE:
* Android Storage Access Framework.
*
* Normal Android phones/tablets usually support this.
* Some Android TV firmwares remove DocumentsUI completely.
* ============================================================
*/		
		Intent openDocument =
		new Intent(Intent.ACTION_OPEN_DOCUMENT);
		
		openDocument.addCategory(
		Intent.CATEGORY_OPENABLE
		);
		
		openDocument.setType("*/*");
		
		openDocument.addFlags(
		Intent.FLAG_GRANT_READ_URI_PERMISSION
		);
		
		
		try {
			
			startActivityForResult(
			openDocument,
			REQUEST_SUBTITLE_FILE
			);
			
			return;
			
		} catch (android.content.ActivityNotFoundException e) {
			
			Log.w(
			TAG,
			"ACTION_OPEN_DOCUMENT unavailable. Trying GET_CONTENT.",
			e
			);
			
		} catch (SecurityException e) {
			
			Log.w(
			TAG,
			"ACTION_OPEN_DOCUMENT blocked. Trying GET_CONTENT.",
			e
			);
		}
		
		
		/*
* ============================================================
* SECOND CHOICE:
* Generic file manager.
*
* This is important for Android TV.
*
* File managers such as X-plore, FX, manufacturer file
* browsers, etc. frequently support GET_CONTENT even when
* the TV does not have Google's DocumentsUI.
* ============================================================
*/		
		Intent getContent =
		new Intent(Intent.ACTION_GET_CONTENT);
		
		getContent.addCategory(
		Intent.CATEGORY_OPENABLE
		);
		
		getContent.setType("*/*");
		
		getContent.addFlags(
		Intent.FLAG_GRANT_READ_URI_PERMISSION
		);
		
		
		try {
			
			startActivityForResult(
			getContent,
			REQUEST_SUBTITLE_FILE
			);
			
			return;
			
		} catch (android.content.ActivityNotFoundException e) {
			
			Log.w(
			TAG,
			"No compatible subtitle/file picker installed.",
			e
			);
			
		} catch (SecurityException e) {
			
			Log.w(
			TAG,
			"GET_CONTENT picker blocked.",
			e
			);
		}
		
		
		/*
* ============================================================
* NOTHING AVAILABLE
* ============================================================
*
* Important:
* reset this because your subtitle dialog sets it TRUE
* before calling openSubtitlePicker().
*/		
		subtitlePickerPending = false;
		resumeAfterDialog = false;
		
		
		Toast.makeText(
		this,
		isTvDevice
		? "No file browser is available on this TV. Install a file manager to choose subtitle files."
		: "No file picker is available on this device.",
		Toast.LENGTH_LONG
		).show();
	}
	
	private void toggleControlsLock() {

		controlsLocked = !controlsLocked;

		playerHandler.removeCallbacks(hideControlsRunnable);
		playerHandler.removeCallbacks(hideLockedUnlockRunnable);

		if (controlsLocked) {

			binding.lockButton.setImageResource(themed(R.drawable.icon_lock_outline));

			/*
			 * Locked mode has its own tiny UI state:
			 *
			 * - every normal controller is hidden;
			 * - the unlock icon is briefly shown after locking;
			 * - after that it disappears too;
			 * - touching the video while locked shows ONLY this icon.
			 */
			controlsVisible = false;

			if (nowPlayingBadge != null) {
				nowPlayingBadge.cancelAndHide();
			}

			if (pauseIdlePrompt != null) {
				pauseIdlePrompt.onResumedOrDismissed();
			}

			showLockedUnlockControl();

			Toast.makeText(
				this,
				"Controls locked",
				Toast.LENGTH_SHORT
			).show();

		} else {

			binding.lockButton.setImageResource(themed(R.drawable.icon_lock_open_outline));

			playerHandler.removeCallbacks(hideLockedUnlockRunnable);

			restoreNormalControllerVisibility();

			/*
			 * Force the normal controller to animate back from its hidden
			 * state instead of inheriting the locked-mode visibility.
			 */
			controlsVisible = false;
			showControls();

			Toast.makeText(
				this,
				"Controls unlocked",
				Toast.LENGTH_SHORT
			).show();
		}
	}

	private void showLockedUnlockControl() {

		if (!controlsLocked || binding == null) {
			return;
		}

		playerHandler.removeCallbacks(hideControlsRunnable);
		playerHandler.removeCallbacks(hideLockedUnlockRunnable);

		hideGestureIndicatorNow();

		/*
		 * Nothing except the controller-lock button is allowed to remain
		 * visible while the player is locked.
		 */
		binding.backButton.setVisibility(View.INVISIBLE);
		binding.linear30.setVisibility(View.INVISIBLE);

		if (orientationLockButton != null) {
			orientationLockButton.setVisibility(View.INVISIBLE);
		}

		binding.resizeButton.setVisibility(View.INVISIBLE);
		binding.centerControls.setVisibility(View.GONE);
		binding.bottomControls.setVisibility(View.GONE);

		binding.globalScrim.setVisibility(View.GONE);
		binding.topScrim.setVisibility(View.GONE);
		binding.bottomScrim.setVisibility(View.GONE);

		binding.controllerOverlay.animate().cancel();
		binding.topControls.animate().cancel();
		binding.lockButton.animate().cancel();

		binding.controllerOverlay.setVisibility(View.VISIBLE);
		binding.controllerOverlay.setAlpha(1f);
		binding.topControls.setVisibility(View.VISIBLE);
		binding.topControls.setAlpha(1f);
		binding.topControls.setTranslationY(0f);

		binding.lockButton.setVisibility(View.VISIBLE);
		binding.lockButton.setAlpha(0f);
		binding.lockButton.setScaleX(0.94f);
		binding.lockButton.setScaleY(0.94f);

		binding.lockButton
		.animate()
		.alpha(1f)
		.scaleX(1f)
		.scaleY(1f)
		.setDuration(120L)
		.setInterpolator(new DecelerateInterpolator())
		.start();

		controlsVisible = false;

		if (isTvDevice) {
			binding.lockButton.requestFocus();
		}

		playerHandler.postDelayed(
			hideLockedUnlockRunnable,
			isTvDevice ? 4000L : LOCKED_UNLOCK_CONTROL_TIMEOUT_MS
		);
	}

	private void hideLockedUnlockControl() {

		if (!controlsLocked || binding == null) {
			return;
		}

		playerHandler.removeCallbacks(hideLockedUnlockRunnable);

		if (binding.controllerOverlay.getVisibility() != View.VISIBLE) {
			return;
		}

		binding.lockButton.animate().cancel();
		binding.controllerOverlay.animate().cancel();

		binding.lockButton
		.animate()
		.alpha(0f)
		.scaleX(0.94f)
		.scaleY(0.94f)
		.setDuration(110L)
		.start();

		binding.controllerOverlay
		.animate()
		.alpha(0f)
		.setDuration(130L)
		.withEndAction(new Runnable() {
			@Override
			public void run() {
				if (!controlsLocked || binding == null) {
					return;
				}

				binding.controllerOverlay.setVisibility(View.GONE);
				binding.controllerOverlay.setAlpha(1f);
				binding.lockButton.setAlpha(1f);
				binding.lockButton.setScaleX(1f);
				binding.lockButton.setScaleY(1f);
				controlsVisible = false;
			}
		})
		.start();
	}

	private void restoreNormalControllerVisibility() {

		if (binding == null) {
			return;
		}

		binding.controllerOverlay.animate().cancel();
		binding.lockButton.animate().cancel();

		binding.controllerOverlay.setVisibility(View.VISIBLE);
		binding.controllerOverlay.setAlpha(1f);

		binding.backButton.setVisibility(View.VISIBLE);
		binding.linear30.setVisibility(View.VISIBLE);
		binding.lockButton.setVisibility(View.VISIBLE);
		binding.resizeButton.setVisibility(View.VISIBLE);

		if (orientationLockButton != null) {
			orientationLockButton.setVisibility(
				isTvDevice ? View.GONE : View.VISIBLE
			);
		}

		binding.centerControls.setVisibility(View.VISIBLE);
		binding.bottomControls.setVisibility(View.VISIBLE);

		binding.globalScrim.setVisibility(
			isTvDevice ? View.GONE : View.VISIBLE
		);
		binding.topScrim.setVisibility(View.VISIBLE);
		binding.bottomScrim.setVisibility(View.VISIBLE);
	}

	private void ensureOrientationLockButton() {

		if (
			binding == null
			|| binding.topControls == null
			|| isTvDevice
		) {
			return;
		}

		if (orientationLockButton != null) {
			updateOrientationLockButtonAppearance();
			return;
		}

		orientationLockButton = new ImageView(this);

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
			orientationLockButton.setId(View.generateViewId());
		}

		orientationLockButton.setPadding(
			dp(12),
			dp(12),
			dp(12),
			dp(12)
		);

		orientationLockButton.setScaleType(
			ImageView.ScaleType.FIT_CENTER
		);

		orientationLockButton.setBackgroundResource(
			glassButtonBackground()
		);

		orientationLockButton.setFocusable(true);
		orientationLockButton.setFocusableInTouchMode(false);
		orientationLockButton.setClickable(true);

		LinearLayout.LayoutParams params =
			new LinearLayout.LayoutParams(
				dp(45),
				dp(45)
			);

		params.leftMargin = dp(6);

		int resizeIndex =
			binding.topControls.indexOfChild(
				binding.resizeButton
			);

		if (resizeIndex < 0) {
			binding.topControls.addView(
				orientationLockButton,
				params
			);
		} else {
			binding.topControls.addView(
				orientationLockButton,
				resizeIndex,
				params
			);
		}

		orientationLockButton.setOnClickListener(
			new View.OnClickListener() {
				@Override
				public void onClick(View view) {
					toggleOrientationLock();
				}
			}
		);

		updateOrientationLockButtonAppearance();

		/*
		 * If Android recreated the Activity while the screen was already
		 * position-locked, restore that request for this player session.
		 */
		if (orientationLocked) {
			applyOrientationLockRequest(true);
		}
	}

	private void toggleOrientationLock() {

		if (isTvDevice) {
			return;
		}

		orientationLocked = !orientationLocked;

		updateOrientationLockButtonAppearance();
		applyOrientationLockRequest(orientationLocked);

		Toast.makeText(
			this,
			orientationLocked
			? "Screen position locked"
			: "Screen rotation unlocked",
			Toast.LENGTH_SHORT
		).show();

		showControls();
	}

	private void applyOrientationLockRequest(boolean locked) {

		if (isTvDevice) {
			return;
		}

		try {
			if (locked) {

				if (
					Build.VERSION.SDK_INT
					>= Build.VERSION_CODES.JELLY_BEAN_MR2
				) {
					/*
					 * SCREEN_ORIENTATION_LOCKED preserves the exact current
					 * sensor position, including reverse landscape/portrait.
					 */
					setRequestedOrientation(
						android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
					);
				} else {
					int currentOrientation =
						getResources().getConfiguration().orientation;

					setRequestedOrientation(
						currentOrientation == Configuration.ORIENTATION_LANDSCAPE
						? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
						: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
					);
				}

			} else {
				/*
				 * Your manifest uses fullSensor, so returning to FULL_SENSOR
				 * gives the Activity all four physical rotations again.
				 */
				setRequestedOrientation(
					android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
				);
			}
		} catch (Throwable error) {
			Log.w(
				TAG,
				"Unable to change player orientation lock",
				error
			);
		}
	}

	private void updateOrientationLockButtonAppearance() {

		if (orientationLockButton == null) {
			return;
		}

		orientationLockButton.setImageDrawable(
			new OrientationPositionLockDrawable(
				orientationLocked,
				getResources().getDisplayMetrics().density
			)
		);

		orientationLockButton.setContentDescription(
			orientationLocked
			? "Unlock screen position"
			: "Lock screen position"
		);

		orientationLockButton.setAlpha(1f);
	}

	private static final class OrientationPositionLockDrawable extends Drawable {

		private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final boolean locked;
		private final float density;

		OrientationPositionLockDrawable(
			boolean locked,
			float density
		) {
			this.locked = locked;
			this.density = Math.max(1f, density);

			strokePaint.setStyle(Paint.Style.STROKE);
			strokePaint.setStrokeCap(Paint.Cap.ROUND);
			strokePaint.setStrokeJoin(Paint.Join.ROUND);
			strokePaint.setStrokeWidth(1.65f * this.density);

			fillPaint.setStyle(Paint.Style.FILL);
		}

		@Override
		public void draw(Canvas canvas) {

			Rect bounds = getBounds();
			if (bounds == null || bounds.width() <= 0 || bounds.height() <= 0) {
				return;
			}

			float size = Math.min(bounds.width(), bounds.height());
			float unit = size / 24f;
			float left = bounds.centerX() - (12f * unit);
			float top = bounds.centerY() - (12f * unit);

			int color =
				locked
				? Color.parseColor("#D5EA32")
				: Color.WHITE;

			strokePaint.setColor(color);
			fillPaint.setColor(color);

			canvas.save();
			canvas.translate(left, top);

			/*
			 * Small display silhouette.
			 */
			RectF screen = new RectF(
				7f * unit,
				4.2f * unit,
				15.5f * unit,
				16.5f * unit
			);

			canvas.drawRoundRect(
				screen,
				1.6f * unit,
				1.6f * unit,
				strokePaint
			);

			/*
			 * Rotation arc and arrow head make this visually distinct from
			 * the separate "lock controls" icon beside it.
			 */
			RectF arc = new RectF(
				2.5f * unit,
				2f * unit,
				21.5f * unit,
				21f * unit
			);

			canvas.drawArc(
				arc,
				198f,
				105f,
				false,
				strokePaint
			);

			Path arrow = new Path();
			arrow.moveTo(18.8f * unit, 3.4f * unit);
			arrow.lineTo(21.5f * unit, 4.1f * unit);
			arrow.lineTo(20.1f * unit, 6.5f * unit);
			canvas.drawPath(arrow, strokePaint);

			/*
			 * Position-lock badge.
			 */
			RectF lockBody = new RectF(
				14.2f * unit,
				14.2f * unit,
				21.2f * unit,
				20.7f * unit
			);
			canvas.drawRoundRect(
				lockBody,
				1.2f * unit,
				1.2f * unit,
				fillPaint
			);

			Path shackle = new Path();

			if (locked) {
				shackle.moveTo(15.7f * unit, 14.2f * unit);
				shackle.cubicTo(
					15.7f * unit, 10.3f * unit,
					19.7f * unit, 10.3f * unit,
					19.7f * unit, 14.2f * unit
				);
			} else {
				shackle.moveTo(15.7f * unit, 14.2f * unit);
				shackle.cubicTo(
					15.7f * unit, 10.7f * unit,
					19.2f * unit, 10.4f * unit,
					19.4f * unit, 12.6f * unit
				);
				shackle.moveTo(19.4f * unit, 12.6f * unit);
				shackle.lineTo(21.1f * unit, 11.6f * unit);
			}

			canvas.drawPath(
				shackle,
				strokePaint
			);

			canvas.restore();
		}

		@Override
		public void setAlpha(int alpha) {
			strokePaint.setAlpha(alpha);
			fillPaint.setAlpha(alpha);
			invalidateSelf();
		}

		@Override
		public void setColorFilter(android.graphics.ColorFilter colorFilter) {
			strokePaint.setColorFilter(colorFilter);
			fillPaint.setColorFilter(colorFilter);
			invalidateSelf();
		}

		@Override
		public int getOpacity() {
			return android.graphics.PixelFormat.TRANSLUCENT;
		}

		@Override
		public int getIntrinsicWidth() {
			return Math.round(24f * density);
		}

		@Override
		public int getIntrinsicHeight() {
			return Math.round(24f * density);
		}
	}
	
	private void empty() {
		
	}
	
	
	public void _swipGesture() {
	}
	private void setupSwipeGestures() {
		
		View.OnTouchListener gestureListener =
		new View.OnTouchListener() {
			
			@Override
			public boolean onTouch(
			View v,
			MotionEvent event
			) {
				
				float x = event.getX();
				float y = event.getY();
				
				if (controlsLocked) {
					/*
					 * Locked playback consumes every movie gesture, but a touch
					 * must reveal the one control that can unlock the player.
					 */
					if (
						event.getActionMasked() == MotionEvent.ACTION_DOWN
						|| event.getActionMasked() == MotionEvent.ACTION_UP
					) {
						showLockedUnlockControl();
					}
					return true;
				}
				
				float density =
				getResources()
				.getDisplayMetrics()
				.density;
				
				float gestureThreshold =
				GESTURE_TRIGGER_DP * density;
				
				float tapThreshold =
				TAP_THRESHOLD_DP * density;
				
				
				switch (
				event.getActionMasked()
				) {
					
					
					// ==============================
					// DOWN
					// ==============================
					
					case MotionEvent.ACTION_DOWN: {
						
						gestureStartX = x;
						gestureStartY = y;

						// Touches that begin on a system-gesture edge only ever act as taps.
						gestureEdgeStart = isInSystemGestureZone(v, x, y);
						gestureMultiTouch = false;
						gestureOriginalWindowBrightness =
						getWindow().getAttributes().screenBrightness;

						// Press-and-hold on the left / right side: 2x rewind / fast-forward.
						cancelPendingHoldSeek();
						holdSeekActive = false;
						if (!isTvDevice) {
							float surfaceWidth = v.getWidth();
							if (x < surfaceWidth * 0.40f) {
								holdSeekPending = true;
								holdSeekPendingForward = false;
								playerHandler.postDelayed(holdSeekStartRunnable, HOLD_SEEK_DELAY_MS);
							} else if (x > surfaceWidth * 0.60f) {
								holdSeekPending = true;
								holdSeekPendingForward = true;
								playerHandler.postDelayed(holdSeekStartRunnable, HOLD_SEEK_DELAY_MS);
							}
						}
						
						adjustingBrightness = false;
						adjustingVolume = false;
						adjustingSeek = false;
						gestureActivated = false;
						
						
						// --------------------------
						// Brightness starting value
						// --------------------------
						
						WindowManager.LayoutParams lp =
						getWindow()
						.getAttributes();
						
						startBrightness =
						lp.screenBrightness;
						
						if (
						startBrightness < 0f
						) {
							
							try {
								
								startBrightness =
								android.provider.Settings.System
								.getInt(
								getContentResolver(),
								android.provider.Settings.System
								.SCREEN_BRIGHTNESS
								)
								/ 255f;
								
							} catch (
							Exception e
							) {
								
								startBrightness =
								0.5f;
							}
						}
						
						startBrightness =
						Math.max(
						0.05f,
						Math.min(
						1f,
						startBrightness
						)
						);
						
						
						// --------------------------
						// Volume starting value
						// --------------------------
						
						startVolume =
						audioManager
						.getStreamVolume(
						AudioManager
						.STREAM_MUSIC
						);
						
						
						// --------------------------
						// Seek starting position
						// --------------------------
						
						Double position =
						mediaPlayer != null
						? mediaPlayer
						.getPositionSeconds()
						: null;
						
						Double duration =
						mediaPlayer != null
						? mediaPlayer
						.getDurationSeconds()
						: null;
						
						
						gestureStartPosition =
						position != null
						? position
						: 0;
						
						
						gestureDuration =
						duration != null
						? duration
						: 0;
						
						
						gestureSeekTarget =
						gestureStartPosition;
						
						
						hideGestureIndicatorNow();
						
						return true;
					}
					
					
					// ==============================
					// MOVE
					// ==============================
					
					case MotionEvent.ACTION_MOVE: {

						if (holdSeekPending && !holdSeekActive) {
							if (
								Math.abs(x - gestureStartX) > tapThreshold
								|| Math.abs(y - gestureStartY) > tapThreshold
							) {
								cancelPendingHoldSeek();
							}
						}

						if (holdSeekActive) {
							// Finger stays down: keep the 2x mode, ignore sliding.
							return true;
						}

						if (gestureEdgeStart || gestureMultiTouch) {
							return true;
						}

						
						float dx =
						x - gestureStartX;
						
						float dy =
						y - gestureStartY;
						
						float absX =
						Math.abs(dx);
						
						float absY =
						Math.abs(dy);
						
						
						// --------------------------
						// Determine gesture type
						// --------------------------
						
						if (!gestureActivated) {
							
							if (
							!(absX >= gestureThreshold && absX > absY * GESTURE_AXIS_RATIO) &&
							!(absY >= gestureThreshold && absY > absX * GESTURE_AXIS_RATIO)
							) {
								
								return true;
							}
							
							
							gestureActivated = true;
							
							
							/*
* Horizontal movement wins.
*
* Horizontal = seek
*/							
							if (
							absX > absY
							) {
								
								adjustingSeek = true;
								
							}
							
							
							/*
* Vertical movement wins.
*/							
							else {
								
								if (
								gestureStartX <
								v.getWidth() / 2f
								) {
									
									adjustingBrightness =
									true;
									
								} else {
									
									adjustingVolume =
									true;
								}
							}
						}
						
						
						// ==========================
						// HORIZONTAL SEEK
						// ==========================
						
						if (adjustingSeek) {
							
							if (
							gestureDuration <= 0
							) {
								
								return true;
							}
							
							
							float horizontalPercent =
							dx /
							(float) v.getWidth();
							
							
							/*
* Full-screen horizontal swipe
* represents roughly 10% of movie,
* but limited to a useful range.
*/							
							
							double seekRange =
							gestureDuration *
							0.10;
							
							
							seekRange =
							Math.max(
							60,
							Math.min(
							600,
							seekRange
							)
							);
							
							
							double offset =
							horizontalPercent *
							seekRange;
							
							
							gestureSeekTarget =
							gestureStartPosition +
							offset;
							
							
							gestureSeekTarget =
							Math.max(
							0,
							Math.min(
							gestureDuration,
							gestureSeekTarget
							)
							);
							
							
							// ----------------------
							// Move seekbar preview
							// ----------------------
							
							setSeekbarPositionSeconds(
								gestureSeekTarget,
								gestureDuration
							);
							
							
							binding.currentTime
							.setText(
							formatTime(
							gestureSeekTarget
							)
							);
							
							
							showSeekGestureFeedback(
							gestureSeekTarget,
							offset
							);
							
							
							return true;
						}
						
						
						// ==========================
						// BRIGHTNESS
						// ==========================
						
						if (adjustingBrightness) {
							
							float verticalPercent =
							-dy /
							(float) v.getHeight();
							
							
							float newBrightness =
							startBrightness +
							(
							verticalPercent *
							1.5f
							);
							
							
							newBrightness =
							Math.max(
							0.05f,
							Math.min(
							1.0f,
							newBrightness
							)
							);
							
							
							WindowManager.LayoutParams params =
							getWindow()
							.getAttributes();
							
							
							params.screenBrightness =
							newBrightness;
							
							
							getWindow()
							.setAttributes(params);
							
							
							int percentage =
							Math.round(
							newBrightness *
							100f
							);
							
							
							showGestureIndicator(
							false,
							percentage
							);
							
							
							return true;
						}
						
						
						// ==========================
						// VOLUME
						// ==========================
						
						if (adjustingVolume) {
							
							float verticalPercent =
							-dy /
							(float) v.getHeight();
							
							
							int newVolume =
							startVolume +
							Math.round(
							verticalPercent *
							maxVolume *
							1.5f
							);
							
							
							newVolume =
							Math.max(
							0,
							Math.min(
							maxVolume,
							newVolume
							)
							);
							
							
							audioManager.setStreamVolume(
							AudioManager
							.STREAM_MUSIC,
							newVolume,
							0
							);
							
							
							int percentage =
							maxVolume > 0
							? Math.round(
							newVolume *
							100f /
							maxVolume
							)
							: 0;
							
							
							showGestureIndicator(
							true,
							percentage
							);
							
							
							return true;
						}
						
						
						return true;
					}
					
					
					// ==============================
					// UP
					// ==============================
					
					case MotionEvent.ACTION_UP: {

						if (holdSeekActive) {
							// The hold ended: restore normal playback and do not treat it as a tap.
							stopHoldSeek();
							gestureActivated = false;
							gestureEdgeStart = false;
							return true;
						}
						cancelPendingHoldSeek();

						if (gestureMultiTouch) {
							gestureMultiTouch = false;
							gestureEdgeStart = false;
							adjustingBrightness = false;
							adjustingVolume = false;
							adjustingSeek = false;
							gestureActivated = false;
							return true;
						}

						
						float dx =
						x - gestureStartX;
						
						float dy =
						y - gestureStartY;
						
						
						// ==========================
						// COMPLETE SEEK
						// ==========================
						
						if (adjustingSeek) {
							
							if (mediaPlayer != null) {
								mediaPlayer.seekToSeconds(gestureSeekTarget);
							}
							
							
							playerHandler
							.removeCallbacks(
							hideGestureIndicatorRunnable
							);
							
							
							playerHandler
							.postDelayed(
							hideGestureIndicatorRunnable,
							650
							);
							
							
							adjustingSeek = false;
							gestureActivated = false;
							
							return true;
						}
						
						
						// ==========================
						// COMPLETED VERTICAL SWIPE
						// ==========================
						
						if (
						adjustingBrightness ||
						adjustingVolume
						) {
							
							playerHandler
							.removeCallbacks(
							hideGestureIndicatorRunnable
							);
							
							
							playerHandler
							.postDelayed(
							hideGestureIndicatorRunnable,
							650
							);
							
							
							adjustingBrightness =
							false;
							
							adjustingVolume =
							false;
							
							gestureActivated =
							false;
							
							
							return true;
						}
						
						
						// ==========================
						// TAP / DOUBLE TAP
						// ==========================
						
						if (
						!gestureActivated &&
						Math.abs(dx) <=
						tapThreshold &&
						Math.abs(dy) <=
						tapThreshold
						) {
							
							long now =
							System.currentTimeMillis();
							
							
							boolean sameSide =
							(
							lastTapX <
							v.getWidth() / 2f
							)
							==
							(
							x <
							v.getWidth() / 2f
							);
							
							
							if (
							now -
							lastTapTime <=
							DOUBLE_TAP_TIMEOUT &&
							sameSide
							) {
								
								/*
* Second tap received.
*
* Cancel pending single tap.
*/								
								playerHandler
								.removeCallbacks(
								singleTapRunnable
								);
								
								
								boolean forward =
								x >=
								v.getWidth() / 2f;
								
								
								performDoubleTapSeek(
								forward
								);
								
								
								lastTapTime = 0;
								
								return true;
							}
							
							
							/*
* First tap.
*
* Wait briefly because this
* might become a double tap.
*/							
							lastTapTime = now;
							lastTapX = x;
							
							
							playerHandler
							.removeCallbacks(
							singleTapRunnable
							);
							
							
							playerHandler
							.postDelayed(
							singleTapRunnable,
							DOUBLE_TAP_TIMEOUT
							);
							
							
							return true;
						}
						
						
						adjustingBrightness = false;
						adjustingVolume = false;
						adjustingSeek = false;
						gestureActivated = false;
						
						
						return true;
					}
					
					
					// ==============================
					// SECOND FINGER
					// ==============================

					case MotionEvent.ACTION_POINTER_DOWN: {

						stopHoldSeek();
						gestureMultiTouch = true;
						adjustingSeek = false;
						adjustingBrightness = false;
						adjustingVolume = false;

						playerHandler.removeCallbacks(hideGestureIndicatorRunnable);
						playerHandler.postDelayed(hideGestureIndicatorRunnable, 300);

						return true;
					}


					// ==============================
					// CANCEL
					// ==============================
					
					case MotionEvent.ACTION_CANCEL: {

						stopHoldSeek();
						/*
						 * Android took the touch (back swipe, notification shade,
						 * home/minimize). Undo any volume/brightness change we made
						 * before the system claimed the gesture.
						 */
						undoGestureAdjustments();

						
						adjustingBrightness = false;
						adjustingVolume = false;
						adjustingSeek = false;
						gestureActivated = false;
						
						
						playerHandler
						.removeCallbacks(
						hideGestureIndicatorRunnable
						);
						
						
						playerHandler
						.postDelayed(
						hideGestureIndicatorRunnable,
						300
						);
						
						
						return true;
					}
				}
				
				
				return true;
			}
		};
		
		
		// Video surface
		binding.gestureSurface
		.setOnTouchListener(
		gestureListener
		);
		
		
		// Controller empty areas
		binding.controllerOverlay
		.setOnTouchListener(
		gestureListener
		);
	}
	

	// ============================================================
	// SYSTEM GESTURE PROTECTION
	// ============================================================

	/**
	 * True when a touch starts where Android owns the gesture: the side edges (back),
	 * the top edge (notification shade / status bar) and the bottom edge (home, recents,
	 * minimize). Player gestures never start there, so those system swipes just work.
	 */
	private boolean isInSystemGestureZone(View v, float x, float y) {
		float d = getResources().getDisplayMetrics().density;
		float left = Math.max(EDGE_GUARD_SIDE_DP * d, systemGestureLeft);
		float right = Math.max(EDGE_GUARD_SIDE_DP * d, systemGestureRight);
		float top = Math.max(EDGE_GUARD_TOP_DP * d, systemGestureTop);
		float bottom = Math.max(EDGE_GUARD_BOTTOM_DP * d, systemGestureBottom);
		return x < left
				|| x > v.getWidth() - right
				|| y < top
				|| y > v.getHeight() - bottom;
	}

	private void undoGestureAdjustments() {
		try {
			if (adjustingVolume && audioManager != null) {
				audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, startVolume, 0);
			}
			if (adjustingBrightness) {
				WindowManager.LayoutParams params = getWindow().getAttributes();
				params.screenBrightness = gestureOriginalWindowBrightness;
				getWindow().setAttributes(params);
			}
		} catch (Throwable ignored) {
		}
		gestureEdgeStart = false;
		gestureMultiTouch = false;
	}

	// ============================================================
	// UP NEXT CARD (series)
	// ============================================================

	private Episode findNextEpisodeInSeason() {
		if (currentSeasonDetails == null || currentSeasonDetails.episodes == null) {
			return null;
		}
		int index = findCurrentEpisodeIndex();
		if (index < 0 || index + 1 >= currentSeasonDetails.episodes.size()) {
			return null;
		}
		return currentSeasonDetails.episodes.get(index + 1);
	}

	/** Called when a series episode reaches the end of playback. */
	private void onSeriesEpisodeFinished() {
		if (playerClosing || binding == null || offlinePlayback) {
			return;
		}

		boolean autoNext = StreamixSettings.isAutoNext(this);

		if (currentSeasonDetails == null || currentSeasonDetails.episodes == null) {
			// Season list not loaded yet: keep the old behaviour (this loads it).
			if (autoNext) {
				playAdjacentEpisode(1);
			}
			return;
		}

		Episode next = findNextEpisodeInSeason();
		if (next == null) {
			// Last episode of the loaded season: leave the controls up.
			showControls();
			return;
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode()) {
			if (autoNext) {
				playAdjacentEpisode(1);
			}
			return;
		}

		showUpNextCard(next, autoNext);
	}

	private void showUpNextCard(final Episode next, boolean autoNext) {
		hideUpNextCard();
		if (binding == null || binding.playerRoot == null || next == null) {
			return;
		}

		hideControls();

		LinearLayout card = new LinearLayout(this);
		card.setOrientation(LinearLayout.VERTICAL);
		card.setPadding(dp(16), dp(14), dp(16), dp(14));
		card.setClickable(true); // swallow touches so the video gestures underneath stay quiet
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			card.setElevation(dp(10));
		}

		android.graphics.drawable.GradientDrawable background =
				new android.graphics.drawable.GradientDrawable();
		background.setColor(Color.parseColor(classicPlayerTheme ? "#F2161616" : "#F2101016"));
		background.setCornerRadius(themeRadius(18));
		background.setStroke(dp(1), Color.parseColor("#2A2B33"));
		card.setBackground(background);

		TextView label = new TextView(this);
		label.setText("UP NEXT");
		label.setTextColor(themeAccent());
		label.setTextSize(11f);
		label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		label.setLetterSpacing(classicPlayerTheme ? 0f : 0.12f);
		card.addView(label);

		String title = "S" + next.seasonNumber + " E" + next.episodeNumber;
		if (next.name != null && !next.name.trim().isEmpty()) {
			title += " \u2022 " + next.name.trim();
		}
		TextView titleView = new TextView(this);
		titleView.setText(title);
		titleView.setTextColor(Color.WHITE);
		titleView.setTextSize(16f);
		titleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		titleView.setMaxLines(2);
		titleView.setEllipsize(TextUtils.TruncateAt.END);
		LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		titleParams.topMargin = dp(4);
		card.addView(titleView, titleParams);

		String runtime = next.getRuntimeText();
		if (runtime != null && !runtime.trim().isEmpty()) {
			TextView meta = new TextView(this);
			meta.setText(runtime.trim());
			meta.setTextColor(Color.parseColor("#9A9AA3"));
			meta.setTextSize(12f);
			card.addView(meta);
		}

		upNextCountdownView = null;
		if (autoNext) {
			upNextCountdownView = new TextView(this);
			upNextCountdownView.setTextColor(Color.parseColor("#C9CBD3"));
			upNextCountdownView.setTextSize(12.5f);
			LinearLayout.LayoutParams countdownParams = new LinearLayout.LayoutParams(
					LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
			countdownParams.topMargin = dp(6);
			card.addView(upNextCountdownView, countdownParams);
		}

		LinearLayout buttons = new LinearLayout(this);
		buttons.setOrientation(LinearLayout.HORIZONTAL);
		buttons.setGravity(Gravity.CENTER_VERTICAL);

		TextView playNow = new TextView(this);
		playNow.setText("\u25B6  Play now");
		playNow.setTextColor(classicPlayerTheme ? Color.WHITE : Color.BLACK);
		playNow.setTextSize(14f);
		playNow.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		playNow.setGravity(Gravity.CENTER);
		playNow.setPadding(dp(14), dp(10), dp(14), dp(10));
		android.graphics.drawable.GradientDrawable playBg =
				new android.graphics.drawable.GradientDrawable();
		playBg.setColor(themeAccent());
		playBg.setCornerRadius(themeRadius(14));
		playNow.setBackground(playBg);
		playNow.setFocusable(true);
		playNow.setClickable(true);
		playNow.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				hideUpNextCard();
				playAdjacentEpisode(1);
			}
		});
		buttons.addView(playNow, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

		TextView close = new TextView(this);
		close.setText(autoNext ? "Cancel" : "Not now");
		close.setTextColor(Color.WHITE);
		close.setTextSize(14f);
		close.setGravity(Gravity.CENTER);
		close.setPadding(dp(14), dp(10), dp(14), dp(10));
		android.graphics.drawable.GradientDrawable closeBg =
				new android.graphics.drawable.GradientDrawable();
		closeBg.setColor(Color.TRANSPARENT);
		closeBg.setCornerRadius(themeRadius(14));
		closeBg.setStroke(dp(1), Color.parseColor("#3A3B44"));
		close.setBackground(closeBg);
		close.setFocusable(true);
		close.setClickable(true);
		close.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				hideUpNextCard();
				showControls();
			}
		});
		LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		closeParams.leftMargin = dp(8);
		buttons.addView(close, closeParams);

		LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		buttonsParams.topMargin = dp(12);
		card.addView(buttons, buttonsParams);

		int width = Math.min(dp(320), getResources().getDisplayMetrics().widthPixels - dp(48));
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
				width, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.CENTER_VERTICAL);
		params.rightMargin = Math.max(dp(24), binding.bottomControls.getPaddingRight());
		binding.playerRoot.addView(card, params);

		upNextCard = card;
		card.setAlpha(0f);
		card.setTranslationX(dp(24));
		card.animate().alpha(1f).translationX(0f).setDuration(220).start();

		if (autoNext) {
			upNextSecondsLeft = UP_NEXT_AUTO_SECONDS;
			updateUpNextCountdownText();
			playerHandler.removeCallbacks(upNextTickRunnable);
			playerHandler.postDelayed(upNextTickRunnable, 1000L);
		}

		if (isTvDevice) {
			playNow.requestFocus();
		}
	}

	private void updateUpNextCountdownText() {
		if (upNextCountdownView != null) {
			upNextCountdownView.setText("Playing in " + upNextSecondsLeft + "s");
		}
	}

	private void hideUpNextCard() {
		playerHandler.removeCallbacks(upNextTickRunnable);
		LinearLayout card = upNextCard;
		upNextCard = null;
		upNextCountdownView = null;
		if (card != null) {
			card.animate().cancel();
			ViewGroup parent = (ViewGroup) card.getParent();
			if (parent != null) {
				parent.removeView(card);
			}
		}
	}



	// ============================================================
	// PLAYER STYLE (Modern / Classic)
	// ============================================================

	private int classicRes(String name, int fallback) {
		int id = getResources().getIdentifier(name, "drawable", getPackageName());
		return id != 0 ? id : fallback;
	}

	/** Swaps a Modern icon for its Classic twin when the Classic style is on. */
	private int themed(int modernRes) {
		if (!classicPlayerTheme) {
			return modernRes;
		}
		String entry;
		try {
			entry = getResources().getResourceEntryName(modernRes);
		} catch (Exception e) {
			return modernRes;
		}
		String classic = null;
		if ("icon_replay_10_outline".equals(entry)) classic = "classic_ic_rewind";
		else if ("icon_forward_10_outline".equals(entry)) classic = "classic_ic_forward";
		else if ("icon_lock_outline".equals(entry)) classic = "classic_ic_lock";
		else if ("icon_lock_open_outline".equals(entry)) classic = "classic_ic_lock_open";
		else if ("icon_volume_outline".equals(entry)) classic = "classic_ic_volume";
		else if ("icon_brightness_outline".equals(entry)) classic = "classic_ic_brightness";
		return classic == null ? modernRes : classicRes(classic, modernRes);
	}

	private int glassButtonBackground() {
		return classicPlayerTheme
			? classicRes("classic_button_bg", R.drawable.player_glass_button_bg)
			: R.drawable.player_glass_button_bg;
	}

	private int themeAccent() {
		return Color.parseColor(classicPlayerTheme ? "#33B5E5" : "#D5EA32");
	}

	/** Corner radius: sharp in Classic, rounded in Modern. */
	private int themeRadius(int modernDp) {
		return dp(classicPlayerTheme ? 2 : modernDp);
	}

	// ============================================================
	// HOLD LEFT / RIGHT = 2x REWIND / FAST-FORWARD
	// ============================================================

	private void cancelPendingHoldSeek() {
		holdSeekPending = false;
		playerHandler.removeCallbacks(holdSeekStartRunnable);
	}

	private void startHoldSeek(boolean forward) {
		if (mediaPlayer == null || holdSeekActive) {
			return;
		}

		holdSeekActive = true;
		holdSeekForward = forward;
		gestureActivated = true; // this touch is no longer a tap or a swipe

		playerHandler.removeCallbacks(singleTapRunnable);
		try {
			binding.gestureSurface.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
		} catch (Throwable ignored) {
		}

		if (controlsVisible) {
			hideControls();
		}

		if (forward) {
			holdSeekSavedSpeed = mediaPlayer.getPlaybackSpeed();
			mediaPlayer.setPlaybackSpeed(HOLD_SEEK_SPEED);
			showHoldSeekIndicator(true, mediaPlayer.getPositionSeconds());
		} else {
			mediaPlayer.beginRewindScrub();
			showHoldSeekIndicator(false, mediaPlayer.getPositionSeconds());
			playerHandler.removeCallbacks(holdRewindTickRunnable);
			playerHandler.post(holdRewindTickRunnable);
		}
	}

	private void stopHoldSeek() {
		cancelPendingHoldSeek();
		if (!holdSeekActive) {
			return;
		}
		holdSeekActive = false;
		playerHandler.removeCallbacks(holdRewindTickRunnable);

		if (mediaPlayer != null) {
			if (holdSeekForward) {
				mediaPlayer.setPlaybackSpeed(holdSeekSavedSpeed);
			} else {
				mediaPlayer.endRewindScrub();
			}
		}

		hideHoldSeekBadge();
	}

	/**
	 * Small badge in the top-right corner: "2x >>" or "<< 2x". It never covers the middle of
	 * the picture and has no icon box, just text.
	 */
	private void showHoldSeekIndicator(boolean forward, double ignoredPositionSeconds) {
		if (binding == null || binding.playerRoot == null) {
			return;
		}

		String text = forward ? "2\u00D7  \u00BB\u00BB" : "\u00AB\u00AB  2\u00D7";

		if (holdSeekBadge == null) {
			TextView badge = new TextView(this);
			badge.setTextColor(Color.WHITE);
			badge.setTextSize(14f);
			badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
			badge.setGravity(Gravity.CENTER);
			badge.setPadding(dp(12), dp(6), dp(12), dp(6));
			badge.setClickable(false);
			badge.setFocusable(false);

			int classicBackground = classicPlayerTheme ? classicRes("classic_badge_bg", 0) : 0;
			if (classicBackground != 0) {
				badge.setBackgroundResource(classicBackground);
			} else {
				android.graphics.drawable.GradientDrawable pill =
					new android.graphics.drawable.GradientDrawable();
				pill.setColor(Color.parseColor("#B3000000"));
				pill.setCornerRadius(themeRadius(999));
				badge.setBackground(pill);
			}

			FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
				FrameLayout.LayoutParams.WRAP_CONTENT,
				FrameLayout.LayoutParams.WRAP_CONTENT,
				Gravity.TOP | Gravity.END
			);
			params.topMargin = Math.max(dp(16), binding.topControls.getPaddingTop() + dp(8));
			params.rightMargin = Math.max(dp(24), binding.bottomControls.getPaddingRight());
			binding.playerRoot.addView(badge, params);

			badge.setAlpha(0f);
			badge.animate().alpha(1f).setDuration(120).start();
			holdSeekBadge = badge;
		}

		if (!text.contentEquals(holdSeekBadge.getText())) {
			holdSeekBadge.setText(text);
		}
	}

	private void hideHoldSeekBadge() {
		final TextView badge = holdSeekBadge;
		holdSeekBadge = null;
		if (badge == null) {
			return;
		}
		badge.animate().cancel();
		badge.animate().alpha(0f).setDuration(120).withEndAction(new Runnable() {
			@Override
			public void run() {
				ViewGroup parent = (ViewGroup) badge.getParent();
				if (parent != null) {
					parent.removeView(badge);
				}
			}
		}).start();
	}

	// ============================================================
	// PAUSE "YOU'RE WATCHING" PROMPT
	// ============================================================

	/**
	 * Tapping pause arms the prompt, but the same tap calls showControls(), which
	 * dismisses it. When the controls hide again while still paused, arm it again so
	 * it appears after the usual idle delay.
	 */
	private void armPauseIdlePromptIfPaused() {
		if (
			pauseIdlePrompt == null
			|| mediaPlayer == null
			|| controlsLocked
			|| networkRecoveryPending
			|| !mediaPlayer.isPaused()
		) {
			return;
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode()) {
			return;
		}
		pauseIdlePrompt.onPaused(
			videoTitle,
			buildPauseEpisodeText(),
			buildPauseMetadataText(),
			playerGenres,
			buildPauseDescription()
		);
	}

	// ============================================================
	// PICTURE-IN-PICTURE BUTTON + HELPERS
	// ============================================================

	private void ensurePipButton() {
		if (
			binding == null
			|| binding.topControls == null
			|| isTvDevice
			|| pipButton != null
			|| Build.VERSION.SDK_INT < Build.VERSION_CODES.O
			|| !getPackageManager().hasSystemFeature(
				android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE
			)
		) {
			return;
		}

		pipButton = new ImageView(this);
		pipButton.setPadding(dp(12), dp(12), dp(12), dp(12));
		pipButton.setScaleType(ImageView.ScaleType.FIT_CENTER);
		pipButton.setBackgroundResource(glassButtonBackground());
		pipButton.setImageDrawable(new PipIconDrawable(Color.WHITE));
		pipButton.setContentDescription("Picture in picture");
		pipButton.setFocusable(true);
		pipButton.setFocusableInTouchMode(false);
		pipButton.setClickable(true);

		LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(45), dp(45));
		params.leftMargin = dp(6);

		View anchor = orientationLockButton != null ? orientationLockButton : binding.resizeButton;
		int index = binding.topControls.indexOfChild(anchor);
		if (index < 0) {
			binding.topControls.addView(pipButton, params);
		} else {
			binding.topControls.addView(pipButton, index, params);
		}

		pipButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				onPipButtonClicked();
			}
		});
	}

	private void onPipButtonClicked() {
		if (!canEnterPictureInPicture(true)) {
			Toast.makeText(this, "Picture-in-picture is not available right now", Toast.LENGTH_SHORT).show();
			return;
		}
		hideControls();
		if (!enterPlayerPictureInPictureInternal(true)) {
			showControls();
			Toast.makeText(
				this,
				"Couldn't start picture-in-picture. Check that it is allowed for Streamix in Settings.",
				Toast.LENGTH_LONG
			).show();
		}
	}

	/** Simple "window inside a window" icon, so no new drawable resource is needed. */
	private static final class PipIconDrawable extends android.graphics.drawable.Drawable {
		private final android.graphics.Paint stroke = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
		private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

		PipIconDrawable(int color) {
			stroke.setStyle(android.graphics.Paint.Style.STROKE);
			stroke.setColor(color);
			fill.setStyle(android.graphics.Paint.Style.FILL);
			fill.setColor(color);
		}

		@Override
		public void draw(android.graphics.Canvas canvas) {
			android.graphics.Rect b = getBounds();
			float w = b.width();
			float h = b.height();
			float pad = w * 0.10f;
			float sw = Math.max(2f, w * 0.085f);
			stroke.setStrokeWidth(sw);
			android.graphics.RectF outer = new android.graphics.RectF(
				b.left + pad + sw / 2f,
				b.top + h * 0.16f + sw / 2f,
				b.right - pad - sw / 2f,
				b.bottom - h * 0.16f - sw / 2f
			);
			canvas.drawRoundRect(outer, w * 0.10f, w * 0.10f, stroke);
			android.graphics.RectF inner = new android.graphics.RectF(
				outer.right - outer.width() * 0.50f,
				outer.bottom - outer.height() * 0.50f,
				outer.right - sw * 1.4f,
				outer.bottom - sw * 1.4f
			);
			canvas.drawRoundRect(inner, w * 0.05f, w * 0.05f, fill);
		}

		@Override public void setAlpha(int alpha) { stroke.setAlpha(alpha); fill.setAlpha(alpha); }
		@Override public void setColorFilter(android.graphics.ColorFilter filter) { stroke.setColorFilter(filter); fill.setColorFilter(filter); }
		@Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
	}

	private PictureInPictureParams buildPipParams() {
		PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();

		// Match the real video shape so the window has no black bars.
		android.util.Rational ratio = mediaPlayer != null ? mediaPlayer.getVideoAspectRatio() : null;
		if (ratio == null) {
			ratio = new android.util.Rational(16, 9);
		}
		builder.setAspectRatio(ratio);

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			builder.setSeamlessResizeEnabled(true);
		}

		// Lets Android animate the video shrinking into the PiP window.
		try {
			android.graphics.Rect hint = new android.graphics.Rect();
			if (
				binding != null
				&& binding.playerView != null
				&& binding.playerView.getGlobalVisibleRect(hint)
				&& !hint.isEmpty()
			) {
				builder.setSourceRectHint(hint);
			}
		} catch (Throwable ignored) {
		}

		try {
			builder.setActions(buildPipActions());
		} catch (Throwable ignored) {
		}

		return builder.build();
	}

	private java.util.List<android.app.RemoteAction> buildPipActions() {
		java.util.ArrayList<android.app.RemoteAction> actions =
			new java.util.ArrayList<android.app.RemoteAction>();
		boolean playing = mediaPlayer != null && !mediaPlayer.isPaused();

		Intent intent = new Intent(ACTION_PIP_TOGGLE_PLAYBACK).setPackage(getPackageName());
		android.app.PendingIntent pending = android.app.PendingIntent.getBroadcast(
			this,
			7401,
			intent,
			android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE
		);

		String title = playing ? "Pause" : "Play";
		actions.add(new android.app.RemoteAction(
			buildPipActionIcon(playing),
			title,
			title,
			pending
		));
		return actions;
	}

	private android.graphics.drawable.Icon buildPipActionIcon(boolean showPause) {
		android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
			96, 96, android.graphics.Bitmap.Config.ARGB_8888
		);
		android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
		android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
		paint.setColor(Color.WHITE);
		if (showPause) {
			canvas.drawRoundRect(new android.graphics.RectF(26, 20, 42, 76), 4, 4, paint);
			canvas.drawRoundRect(new android.graphics.RectF(54, 20, 70, 76), 4, 4, paint);
		} else {
			android.graphics.Path triangle = new android.graphics.Path();
			triangle.moveTo(30, 18);
			triangle.lineTo(30, 78);
			triangle.lineTo(78, 48);
			triangle.close();
			canvas.drawPath(triangle, paint);
		}
		return android.graphics.drawable.Icon.createWithBitmap(bitmap);
	}

	private void registerPipActionReceiver() {
		if (pipActionReceiver != null) {
			return;
		}
		pipActionReceiver = new android.content.BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				if (
					intent == null
					|| !ACTION_PIP_TOGGLE_PLAYBACK.equals(intent.getAction())
					|| mediaPlayer == null
				) {
					return;
				}
				mediaPlayer.togglePause();
				updatePlayPauseButton();
				updatePictureInPictureParams();
			}
		};
		android.content.IntentFilter filter = new android.content.IntentFilter(ACTION_PIP_TOGGLE_PLAYBACK);
		try {
			if (Build.VERSION.SDK_INT >= 33) {
				registerReceiver(pipActionReceiver, filter, 4); // 4 = Context.RECEIVER_NOT_EXPORTED
			} else {
				registerReceiver(pipActionReceiver, filter);
			}
		} catch (Throwable error) {
			pipActionReceiver = null;
		}
	}

	private void unregisterPipActionReceiver() {
		android.content.BroadcastReceiver receiver = pipActionReceiver;
		pipActionReceiver = null;
		if (receiver != null) {
			try {
				unregisterReceiver(receiver);
			} catch (Throwable ignored) {
			}
		}
	}

	private void showGestureIndicator(
	boolean volume,
	int percentage
	) {
		
		percentage =
		Math.max(
		0,
		Math.min(
		100,
		percentage
		)
		);
		
		
		playerHandler.removeCallbacks(
		hideGestureIndicatorRunnable
		);
		
		
		binding.gestureIndicator
		.animate()
		.cancel();
		
		
		binding.gestureIndicator.setVisibility(
		View.VISIBLE
		);
		
		binding.gestureIndicator.setAlpha(1f);
		
		
		binding.gestureIndicatorValue.setText(
		percentage + "%"
		);
		
		
		if (volume) {
			
			binding.gestureIndicatorLabel.setText(
			"Volume"
			);
			
			binding.gestureIndicatorIcon.setImageResource(themed(R.drawable.icon_volume_outline));
			
		} else {
			
			binding.gestureIndicatorLabel.setText(
			"Brightness"
			);
			
			binding.gestureIndicatorIcon.setImageResource(themed(R.drawable.icon_brightness_outline));
		}
	}
	private void hideGestureIndicatorNow() {
		
		playerHandler.removeCallbacks(
		hideGestureIndicatorRunnable
		);
		
		if (binding.gestureIndicator.getVisibility() != View.VISIBLE) {
			return;
		}
		
		binding.gestureIndicator
		.animate()
		.cancel();
		
		binding.gestureIndicator
		.animate()
		.alpha(0f)
		.setDuration(120)
		.withEndAction(new Runnable() {
			
			@Override
			public void run() {
				
				binding.gestureIndicator.setVisibility(
				View.GONE
				);
				
				binding.gestureIndicator.setAlpha(1f);
			}
		})
		.start();
	}
	private void empty2() {
	}
	
	
	public void _doubleTap() {
	}
	private void performDoubleTapSeek(boolean forward) {
		
		if (mediaPlayer == null) {
			return;
		}
		
		hideGestureIndicatorNow();
		
		if (forward) {
			
			mediaPlayer.seekBySeconds(getConfiguredSeekSeconds());
			
			animateDoubleTapFeedback(true);
			
		} else {
			
			mediaPlayer.seekBySeconds(-getConfiguredSeekSeconds());
			
			animateDoubleTapFeedback(false);
		}
	}
	
	private void showSeekFeedback(String text, boolean forward) {
		
		playerHandler.removeCallbacks(
		hideGestureIndicatorRunnable
		);
		
		binding.gestureIndicator
		.animate()
		.cancel();
		
		binding.gestureIndicator.setVisibility(
		View.VISIBLE
		);
		
		binding.gestureIndicator.setAlpha(1f);
		
		binding.gestureIndicatorValue.setText(
		text
		);
		
		binding.gestureIndicatorLabel.setText(
		forward ? "Forward" : "Rewind"
		);
		
		binding.gestureIndicatorIcon.setImageResource(themed(forward
		? R.drawable.icon_forward_10_outline
		: R.drawable.icon_replay_10_outline));
		
		playerHandler.postDelayed(
		hideGestureIndicatorRunnable,
		650
		);
	}
	
	private void showSeekGestureFeedback(
	double targetSeconds,
	double offsetSeconds
	) {
		
		playerHandler.removeCallbacks(
		hideGestureIndicatorRunnable
		);
		
		binding.gestureIndicator
		.animate()
		.cancel();
		
		binding.gestureIndicator.setVisibility(
		View.VISIBLE
		);
		
		binding.gestureIndicator.setAlpha(1f);
		
		String direction;
		
		if (offsetSeconds >= 0) {
			
			direction =
			"+" + formatTime(
			Math.abs(offsetSeconds)
			);
			
			binding.gestureIndicatorIcon.setImageResource(themed(R.drawable.icon_forward_10_outline));
			
		} else {
			
			direction =
			"-" + formatTime(
			Math.abs(offsetSeconds)
			);
			
			binding.gestureIndicatorIcon.setImageResource(themed(R.drawable.icon_replay_10_outline));
		}
		
		binding.gestureIndicatorValue.setText(
		direction
		);
		
		binding.gestureIndicatorLabel.setText(
		formatTime(targetSeconds)
		+ " / "
		+ formatTime(gestureDuration)
		);
	}
	
	private void animateDoubleTapFeedback(boolean forward) {
		
		View target =
		forward
		? binding.doubleTapRight
		: binding.doubleTapLeft;
		
		
		target.animate().cancel();
		
		target.setVisibility(View.VISIBLE);
		
		target.setAlpha(0f);
		
		target.setScaleX(0.86f);
		target.setScaleY(0.86f);
		
		
		target.animate()
		.alpha(1f)
		.scaleX(1f)
		.scaleY(1f)
		.setDuration(130)
		.setInterpolator(
		new android.view.animation.DecelerateInterpolator()
		)
		.withEndAction(new Runnable() {
			
			@Override
			public void run() {
				
				target.animate()
				.alpha(0f)
				.scaleX(1.06f)
				.scaleY(1.06f)
				.setStartDelay(280)
				.setDuration(180)
				.setInterpolator(
				new android.view.animation.AccelerateInterpolator()
				)
				.withEndAction(new Runnable() {
					
					@Override
					public void run() {
						
						target.setVisibility(
						View.GONE
						);
						
						target.setAlpha(1f);
						
						target.setScaleX(1f);
						target.setScaleY(1f);
					}
				})
				.start();
			}
		})
		.start();
	}
	private void empty3() {
	}
	
	
	public void _playerDialog() {
	}

	private enum PlayerSettingsPage {
		ROOT,
		QUALITY,
		AUDIO,
		SUBTITLES,
		SUBTITLE_APPEARANCE,
		SUBTITLE_FONT,
		SUBTITLE_EDGE,
		SPEED,
		RESIZE,
		CAST,
		EPISODES,
		SLEEP_TIMER
	}

	private static class PlayerSettingsPanelUi {
		Dialog dialog;
		View root;
		View scrim;
		View panel;
		TextView back;
		TextView kicker;
		TextView title;
		TextView close;
		FrameLayout bodyHost;
		ScrollView scroll;
		LinearLayout options;
		PlayerSettingsPage page = PlayerSettingsPage.ROOT;
		View anchor;
		boolean closing = false;
	}


	/*
	 * Player settings deliberately borrows the visual language from the
	 * Details season selector: one calm translucent surface, quiet rows,
	 * small type, a single lime focus/selection accent and a short unfold.
	 */
	private static final class PlayerSettingsMaxFrameLayout extends FrameLayout {
		private int maxHeightPx;

		PlayerSettingsMaxFrameLayout(Context context, int maxHeightPx) {
			super(context);
			this.maxHeightPx = Math.max(1, maxHeightPx);
		}

		@Override
		protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
			int size = MeasureSpec.getSize(heightMeasureSpec);
			int mode = MeasureSpec.getMode(heightMeasureSpec);
			int capped = Math.min(size > 0 ? size : maxHeightPx, maxHeightPx);
			int cappedSpec = MeasureSpec.makeMeasureSpec(
				capped,
				mode == MeasureSpec.EXACTLY ? MeasureSpec.AT_MOST : MeasureSpec.AT_MOST
			);
			super.onMeasure(widthMeasureSpec, cappedSpec);
		}
	}

	private final class PlayerSettingsCheckView extends View {
		private final Paint checkPaint;
		private boolean checked;

		PlayerSettingsCheckView(Context context) {
			super(context);
			checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
			checkPaint.setStyle(Paint.Style.STROKE);
			checkPaint.setStrokeWidth(1.55f * getResources().getDisplayMetrics().density);
			checkPaint.setStrokeCap(Paint.Cap.ROUND);
			checkPaint.setStrokeJoin(Paint.Join.ROUND);
			checkPaint.setColor(Color.parseColor("#14171A"));
		}

		void setChecked(boolean value) {
			checked = value;
			invalidate();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			if (!checked) return;
			float w = getWidth();
			float h = getHeight();
			Path path = new Path();
			path.moveTo(w * 0.24f, h * 0.53f);
			path.lineTo(w * 0.42f, h * 0.70f);
			path.lineTo(w * 0.78f, h * 0.30f);
			canvas.drawPath(path, checkPaint);
		}
	}

	private void showPlayerSettingsPanel(PlayerSettingsPage initialPage) {
		showPlayerSettingsPanel(
			initialPage,
			getDefaultPlayerSettingsAnchor(initialPage)
		);
	}

	private void showPlayerSettingsPanel(
	PlayerSettingsPage initialPage,
	View anchor
	) {
		if (initialPage == null) initialPage = PlayerSettingsPage.ROOT;

		if (
			activePlayerSettingsPanel != null
			&& activePlayerSettingsPanel.dialog != null
			&& activePlayerSettingsPanel.dialog.isShowing()
		) {
			renderPlayerSettingsPage(activePlayerSettingsPanel, initialPage);
			return;
		}

		final PlayerSettingsPanelUi ui = new PlayerSettingsPanelUi();
		ui.anchor = anchor;

		final DisplayMetrics dm = getResources().getDisplayMetrics();
		final boolean portrait =
			getResources().getConfiguration().orientation
			== Configuration.ORIENTATION_PORTRAIT;

		/*
		 * mpvEx-style PlayerSheet recreation:
		 * - full-screen 50% black scrim
		 * - centered bottom sheet
		 * - max 640dp in landscape / 420dp in portrait
		 * - 90% screen height in portrait
		 * - large rounded TOP corners, square bottom edge
		 *
		 * The settings content itself is still your existing Streamix logic.
		 */
		final FrameLayout root = new FrameLayout(this);
		root.setBackgroundColor(Color.TRANSPARENT);
		ui.root = root;

		final View scrim = new View(this);
		scrim.setBackgroundColor(
			Color.parseColor(
				isTvDevice ? "#12000000" : "#80000000"
			)
		);
		root.addView(
			scrim,
			new FrameLayout.LayoutParams(
				FrameLayout.LayoutParams.MATCH_PARENT,
				FrameLayout.LayoutParams.MATCH_PARENT
			)
		);
		ui.scrim = scrim;

		final int panelWidth;
		final int panelMaxHeight;
		
		if (isTvDevice) {
			/* Restore the compact TV popup geometry from the older smooth player. */
			int candidateWidth = Math.min(dp(410), Math.round(dm.widthPixels * 0.34f));
			panelWidth = Math.max(dp(360), candidateWidth);
			panelMaxHeight = Math.min(dp(680), Math.round(dm.heightPixels * 0.82f));
		} else {
			final int horizontalMargin = dp(12);
			final int maxSheetWidth = dp(portrait ? 420 : 640);
			panelWidth = Math.min(
				maxSheetWidth,
				Math.max(dp(280), dm.widthPixels - (horizontalMargin * 2))
			);
			panelMaxHeight = portrait
				? Math.max(dp(300), Math.round(dm.heightPixels * 0.90f))
				: Math.max(dp(260), dm.heightPixels - dp(12));
		}

		final PlayerSettingsMaxFrameLayout outerFrame =
			new PlayerSettingsMaxFrameLayout(this, panelMaxHeight);
		outerFrame.setBackground(createPlayerSettingsPopupBackground());
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			outerFrame.setClipToOutline(true);
			outerFrame.setElevation(dp(isTvDevice ? 12 : 8));
		}
		ui.panel = outerFrame;

		FrameLayout.LayoutParams panelParams =
			isTvDevice
			? createAnchoredPlayerSettingsLayoutParams(
				panelWidth,
				panelMaxHeight,
				anchor,
				dm
			)
			: new FrameLayout.LayoutParams(
				panelWidth,
				FrameLayout.LayoutParams.WRAP_CONTENT,
				Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
			);
		root.addView(outerFrame, panelParams);

		final LinearLayout panel = new LinearLayout(this);
		panel.setOrientation(LinearLayout.VERTICAL);
		panel.setPadding(
			dp(isTvDevice ? 10 : 16),
			dp(8),
			dp(isTvDevice ? 10 : 16),
			dp(isTvDevice ? 10 : 14)
		);
		outerFrame.addView(
			panel,
			new FrameLayout.LayoutParams(
				FrameLayout.LayoutParams.MATCH_PARENT,
				FrameLayout.LayoutParams.WRAP_CONTENT
			)
		);

		/* Material3 sheet drag handle. It is visual only; Back/outside tap still dismiss. */
		final FrameLayout handleHost = new FrameLayout(this);
		panel.addView(
			handleHost,
			new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				dp(isTvDevice ? 0 : 18)
			)
		);
		handleHost.setVisibility(isTvDevice ? View.GONE : View.VISIBLE);

		final View handle = new View(this);
		GradientDrawable handleBackground = new GradientDrawable();
		handleBackground.setColor(Color.parseColor("#777C72"));
		handleBackground.setCornerRadius(dp(2));
		handle.setBackground(handleBackground);
		FrameLayout.LayoutParams handleParams =
			new FrameLayout.LayoutParams(dp(32), dp(4), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
		handleParams.topMargin = dp(2);
		handleHost.addView(handle, handleParams);

		final LinearLayout header = new LinearLayout(this);
		header.setOrientation(LinearLayout.HORIZONTAL);
		header.setGravity(Gravity.CENTER_VERTICAL);
		header.setPadding(0, 0, 0, dp(4));
		panel.addView(
			header,
			new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				dp(isTvDevice ? 52 : 56)
			)
		);

		final TextView back = new TextView(this);
		back.setText("‹");
		back.setTextColor(Color.parseColor("#FFF8F6"));
		back.setTextSize(isTvDevice ? 30f : 28f);
		back.setGravity(Gravity.CENTER);
		back.setVisibility(View.GONE);
		back.setContentDescription("Back");
		back.setBackground(createPlayerSettingsHeaderBackground(false));
		header.addView(
			back,
			new LinearLayout.LayoutParams(dp(isTvDevice ? 40 : 42), dp(isTvDevice ? 40 : 42))
		);
		ui.back = back;

		final TextView kicker = new TextView(this);
		kicker.setVisibility(View.GONE);
		ui.kicker = kicker;

		final TextView title = new TextView(this);
		title.setTextColor(Color.parseColor("#FFF8F6"));
		title.setTextSize(isTvDevice ? 20f : 22f);
		title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		title.setSingleLine(true);
		title.setEllipsize(TextUtils.TruncateAt.END);
		title.setGravity(Gravity.CENTER_VERTICAL);
		LinearLayout.LayoutParams titleParams =
			new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
		titleParams.leftMargin = dp(8);
		titleParams.rightMargin = dp(8);
		header.addView(title, titleParams);
		ui.title = title;

		final TextView close = new TextView(this);
		close.setText("×");
		close.setTextColor(Color.parseColor("#C7CBC1"));
		close.setTextSize(isTvDevice ? 27f : 25f);
		close.setGravity(Gravity.CENTER);
		close.setContentDescription("Close settings");
		close.setBackground(createPlayerSettingsHeaderBackground(false));
		header.addView(
			close,
			new LinearLayout.LayoutParams(dp(isTvDevice ? 40 : 42), dp(isTvDevice ? 40 : 42))
		);
		ui.close = close;

		final FrameLayout bodyHost = new FrameLayout(this);
		ui.bodyHost = bodyHost;
		panel.addView(
			bodyHost,
			new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
			)
		);

		ui.dialog = new Dialog(this);
		ui.dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
		ui.dialog.setContentView(root);
		ui.dialog.setCanceledOnTouchOutside(false);

		Window window = ui.dialog.getWindow();
		if (window != null) {
			window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
			window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
			window.setDimAmount(0f);
		}

		/*
		 * TV: opening a settings panel is only UI and must not force a Media3
		 * play/pause state transition. Phone keeps the previous behavior.
		 */
		if (mediaPlayer != null && !isTvDevice) {
			resumeAfterDialog = !mediaPlayer.isPaused();
			if (resumeAfterDialog) {
				mediaPlayer.pause();
				updatePlayPauseButton();
			}
		} else {
			resumeAfterDialog = false;
		}

		playerDialogOpen = true;
		activePlayerSettingsPanel = ui;

		scrim.setOnClickListener(v -> dismissPlayerSettingsPanel(ui, null));
		close.setOnClickListener(v -> dismissPlayerSettingsPanel(ui, null));
		back.setOnClickListener(v -> handlePlayerSettingsBack(ui));

		if (isTvDevice) {
			scrim.setFocusable(false);
			scrim.setClickable(false);
			preparePanelHeaderFocusable(back);
			preparePanelHeaderFocusable(close);
		}

		ui.dialog.setOnKeyListener((dialog, keyCode, event) -> {
			if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) return false;
			if (keyCode == KeyEvent.KEYCODE_BACK) {
				handlePlayerSettingsBack(ui);
				return true;
			}
			return false;
		});

		ui.dialog.setOnDismissListener(dialog -> {
			playerDialogOpen = false;
			if (activePlayerSettingsPanel == ui) activePlayerSettingsPanel = null;

			if (subtitlePickerPending) return;

			if (resumeAfterDialog && mediaPlayer != null) {
				mediaPlayer.resume();
				updatePlayPauseButton();
			}
			resumeAfterDialog = false;
		});

		ui.dialog.show();

		if (window != null) {
			window.setLayout(
				WindowManager.LayoutParams.MATCH_PARENT,
				WindowManager.LayoutParams.MATCH_PARENT
			);
			window.setGravity(Gravity.FILL);
		}

		renderPlayerSettingsPage(ui, initialPage);
		animatePlayerSettingsPanelIn(ui);
	}

	private View getDefaultPlayerSettingsAnchor(
	PlayerSettingsPage page
	) {
		if (binding == null || page == null) {
			return null;
		}

		switch (page) {
			case SPEED:
				return binding.speedButton;

			case SUBTITLES:
			case SUBTITLE_APPEARANCE:
			case SUBTITLE_FONT:
			case SUBTITLE_EDGE:
				return binding.subtitleButton;

			case AUDIO:
				return binding.audioButton;

			case QUALITY:
				return binding.qualityButton;

			case RESIZE:
				return binding.resizeButton;

			case CAST:
				return binding.castButton;

			case EPISODES:
				return binding.seriesButton;

			case ROOT:
			default:
				return null;
		}
	}

	private FrameLayout.LayoutParams createAnchoredPlayerSettingsLayoutParams(
	int panelWidth,
	int panelMaxHeight,
	View anchor,
	DisplayMetrics dm
	) {
		final int screenWidth =
			dm != null
			? dm.widthPixels
			: getResources().getDisplayMetrics().widthPixels;

		final int screenHeight =
			dm != null
			? dm.heightPixels
			: getResources().getDisplayMetrics().heightPixels;

		final int edge =
			dp(isTvDevice ? 24 : 14);

		final int gap =
			dp(isTvDevice ? 14 : 10);

		/*
		 * Fallback only when the requested source view is not actually on
		 * screen. Normal player settings now use their own button as anchor.
		 */
		if (
			anchor == null
			|| !anchor.isShown()
			|| anchor.getWidth() <= 0
			|| anchor.getHeight() <= 0
		) {

			if (isTvDevice) {
				FrameLayout.LayoutParams fallback =
					new FrameLayout.LayoutParams(
						panelWidth,
						FrameLayout.LayoutParams.WRAP_CONTENT,
						Gravity.END | Gravity.CENTER_VERTICAL
					);
				fallback.rightMargin = edge;
				return fallback;
			}

			if (
				getResources().getConfiguration().orientation
				== Configuration.ORIENTATION_PORTRAIT
			) {
				FrameLayout.LayoutParams fallback =
					new FrameLayout.LayoutParams(
						panelWidth,
						FrameLayout.LayoutParams.WRAP_CONTENT,
						Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL
					);
				fallback.bottomMargin = dp(18);
				return fallback;
			}

			FrameLayout.LayoutParams fallback =
				new FrameLayout.LayoutParams(
					panelWidth,
					FrameLayout.LayoutParams.WRAP_CONTENT,
					Gravity.START | Gravity.CENTER_VERTICAL
				);
			fallback.leftMargin = dp(18);
			return fallback;
		}

		int[] location = new int[2];

		try {
			anchor.getLocationOnScreen(location);
		} catch (Throwable error) {
			location[0] = screenWidth / 2;
			location[1] = screenHeight / 2;
		}

		int anchorLeft = location[0];
		int anchorTop = location[1];
		int anchorRight = anchorLeft + anchor.getWidth();
		int anchorBottom = anchorTop + anchor.getHeight();
		int anchorCenterX = anchorLeft + (anchor.getWidth() / 2);
		int anchorCenterY = anchorTop + (anchor.getHeight() / 2);

		int left =
			clampPlayerPanelPosition(
				anchorCenterX - (panelWidth / 2),
				edge,
				Math.max(edge, screenWidth - panelWidth - edge)
			);

		/*
		 * Player action buttons live close to the bottom edge, so the panel
		 * grows upward from the exact button that opened it. Top-bar buttons
		 * (Resize, etc.) grow downward instead. This gives every setting a
		 * spatial relationship to its source instead of always appearing on
		 * the left.
		 */
		boolean preferAbove =
			anchorCenterY >= (screenHeight * 0.52f);

		if (preferAbove) {
			int bottomMargin =
				Math.max(
					edge,
					screenHeight - anchorTop + gap
				);

			FrameLayout.LayoutParams params =
				new FrameLayout.LayoutParams(
					panelWidth,
					FrameLayout.LayoutParams.WRAP_CONTENT,
					Gravity.START | Gravity.BOTTOM
				);

			params.leftMargin = left;
			params.bottomMargin = bottomMargin;

			/*
			 * If the estimated panel cannot fit above the source, use the
			 * larger side of the screen instead.
			 */
			if (
				screenHeight
				- bottomMargin
				< Math.min(panelMaxHeight, dp(220))
			) {
				int topMargin =
					Math.max(
						edge,
						anchorBottom + gap
					);

				params.gravity =
					Gravity.START | Gravity.TOP;
				params.bottomMargin = 0;
				params.topMargin = topMargin;
			}

			return params;
		}

		int topMargin =
			Math.max(
				edge,
				anchorBottom + gap
			);

		FrameLayout.LayoutParams params =
			new FrameLayout.LayoutParams(
				panelWidth,
				FrameLayout.LayoutParams.WRAP_CONTENT,
				Gravity.START | Gravity.TOP
			);

		params.leftMargin = left;
		params.topMargin = topMargin;

		if (
			screenHeight
				- topMargin
				< Math.min(panelMaxHeight, dp(220))
		) {
			params.gravity =
				Gravity.START | Gravity.BOTTOM;
			params.topMargin = 0;
			params.bottomMargin =
				Math.max(
					edge,
					screenHeight - anchorTop + gap
				);
		}

		return params;
	}

	private int clampPlayerPanelPosition(
	int value,
	int min,
	int max
	) {
		if (max < min) {
			return min;
		}

		return Math.max(
			min,
			Math.min(
				max,
				value
			)
		);
	}


	private void sizePlayerSettingsPanel(PlayerSettingsPanelUi ui) {
		/*
		 * Kept for compatibility with older call sites. The rebuilt settings
		 * shell is created programmatically with an explicit compact width and
		 * a max-height container, so no post-show resizing is required.
		 */
	}

	private void animatePlayerSettingsPanelIn(PlayerSettingsPanelUi ui) {
		if (ui == null || ui.panel == null || ui.scrim == null) return;

		ui.scrim.animate().cancel();
		ui.panel.animate().cancel();
		
		if (isTvDevice) {
			ui.scrim.setAlpha(1f);
			ui.panel.setAlpha(1f);
			ui.panel.setScaleX(1f);
			ui.panel.setScaleY(1f);
			ui.panel.setTranslationX(0f);
			ui.panel.setTranslationY(0f);
			return;
		}
		
		ui.scrim.setAlpha(0f);

		ui.scrim.animate()
		.alpha(1f)
		.setDuration(220L)
		.start();

		ui.panel.post(new Runnable() {
			@Override
			public void run() {
				if (
					ui.panel == null
					|| ui.dialog == null
					|| !ui.dialog.isShowing()
				) {
					return;
				}

				ui.panel.setAlpha(1f);
				ui.panel.setScaleX(1f);
				ui.panel.setScaleY(1f);
				ui.panel.setTranslationY(ui.panel.getHeight() + dp(24));

				ui.panel.animate()
				.translationY(0f)
				.setDuration(350L)
				.setInterpolator(new DecelerateInterpolator())
				.start();
			}
		});
	}

	private void dismissPlayerSettingsPanel(
	final PlayerSettingsPanelUi ui,
	final Runnable afterDismiss
	) {
		if (
			ui == null
			|| ui.dialog == null
			|| !ui.dialog.isShowing()
			|| ui.closing
		) {
			if (afterDismiss != null) afterDismiss.run();
			return;
		}

		ui.closing = true;
		
		if (isTvDevice) {
			try {
				ui.dialog.dismiss();
			} finally {
				if (afterDismiss != null) afterDismiss.run();
			}
			return;
		}

		if (ui.scrim != null) {
			ui.scrim.animate().cancel();
			ui.scrim.animate().alpha(0f).setDuration(220L).start();
		}

		if (ui.panel == null) {
			ui.dialog.dismiss();
			if (afterDismiss != null) afterDismiss.run();
			return;
		}

		ui.panel.animate().cancel();
		float exitDistance = Math.max(ui.panel.getHeight(), dp(260));
		ui.panel.animate()
		.translationY(exitDistance + dp(24))
		.setDuration(300L)
		.setInterpolator(new AccelerateInterpolator())
		.withEndAction(new Runnable() {
			@Override
			public void run() {
				try {
					if (ui.dialog != null && ui.dialog.isShowing()) {
						ui.dialog.dismiss();
					}
				} finally {
					if (afterDismiss != null) afterDismiss.run();
				}
			}
		})
		.start();
	}

	private void handlePlayerSettingsBack(PlayerSettingsPanelUi ui) {
		if (ui == null) return;

		switch (ui.page) {
			case SUBTITLE_FONT:
			case SUBTITLE_EDGE:
				renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLE_APPEARANCE);
				return;

			case SUBTITLE_APPEARANCE:
				renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
				return;

			case QUALITY:
			case AUDIO:
			case SUBTITLES:
			case SPEED:
			case RESIZE:
				renderPlayerSettingsPage(ui, PlayerSettingsPage.ROOT);
				return;

			case CAST:
			case EPISODES:
			case ROOT:
			default:
				dismissPlayerSettingsPanel(ui, null);
				return;
		}
	}

	private void renderPlayerSettingsPage(
	final PlayerSettingsPanelUi ui,
	final PlayerSettingsPage page
	) {
		if (ui == null || ui.bodyHost == null || page == null) return;

		PlayerSettingsPage previousPage = ui.page;
		boolean movingBack =
			(page == PlayerSettingsPage.ROOT)
			|| (page == PlayerSettingsPage.SUBTITLES && previousPage == PlayerSettingsPage.SUBTITLE_APPEARANCE)
			|| (page == PlayerSettingsPage.SUBTITLE_APPEARANCE
				&& (previousPage == PlayerSettingsPage.SUBTITLE_FONT
					|| previousPage == PlayerSettingsPage.SUBTITLE_EDGE));

		ui.page = page;

		/* Build the detail host in Java, just like the Details season popup. */
		final ScrollView scroll = new ScrollView(this);
		scroll.setFillViewport(false);
		scroll.setVerticalScrollBarEnabled(false);
		scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		scroll.setFocusable(false);
		scroll.setFocusableInTouchMode(false);
		scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);

		final LinearLayout options = new LinearLayout(this);
		options.setOrientation(LinearLayout.VERTICAL);
		options.setPadding(dp(2), dp(2), dp(2), dp(12));
		options.setFocusable(false);
		options.setFocusableInTouchMode(false);
		options.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);

		scroll.addView(
			options,
			new ScrollView.LayoutParams(
				ScrollView.LayoutParams.MATCH_PARENT,
				ScrollView.LayoutParams.WRAP_CONTENT
			)
		);

		ui.scroll = scroll;
		ui.options = options;
		ui.bodyHost.removeAllViews();
		ui.bodyHost.addView(
			scroll,
			new FrameLayout.LayoutParams(
				FrameLayout.LayoutParams.MATCH_PARENT,
				FrameLayout.LayoutParams.WRAP_CONTENT
			)
		);

		if (isTvDevice) {
			scroll.setAlpha(1f);
			scroll.setTranslationX(0f);
		} else {
			scroll.setAlpha(0f);
			scroll.setTranslationX(
				movingBack ? -dp(8) : dp(10)
			);
			scroll.animate()
			.alpha(1f)
			.translationX(0f)
			.setDuration(145L)
			.setInterpolator(new DecelerateInterpolator())
			.start();
		}

		if (ui.kicker != null) ui.kicker.setVisibility(View.GONE);

		switch (page) {
			case ROOT:
				ui.title.setText("Playback settings");
				ui.back.setVisibility(View.GONE);
				renderSettingsRoot(ui);
				break;
			case QUALITY:
				ui.title.setText("Video quality");
				ui.back.setVisibility(View.VISIBLE);
				renderQualityDetail(ui);
				break;
			case AUDIO:
				ui.title.setText("Audio");
				ui.back.setVisibility(View.VISIBLE);
				renderAudioDetail(ui);
				break;
			case SUBTITLES:
				ui.title.setText("Subtitles");
				ui.back.setVisibility(View.VISIBLE);
				renderSubtitleDetail(ui);
				break;
			case SUBTITLE_APPEARANCE:
				ui.title.setText("Subtitle appearance");
				ui.back.setVisibility(View.VISIBLE);
				renderSubtitleAppearanceDetail(ui);
				break;
			case SUBTITLE_FONT:
				ui.title.setText("Subtitle font");
				ui.back.setVisibility(View.VISIBLE);
				renderSubtitleFontDetail(ui);
				break;
			case SUBTITLE_EDGE:
				ui.title.setText("Subtitle edge");
				ui.back.setVisibility(View.VISIBLE);
				renderSubtitleEdgeDetail(ui);
				break;
			case SPEED:
				ui.title.setText("Playback speed");
				ui.back.setVisibility(View.VISIBLE);
				renderSpeedDetail(ui);
				break;
			case RESIZE:
				ui.title.setText("Resize mode");
				ui.back.setVisibility(View.VISIBLE);
				renderResizeDetail(ui);
				break;
			case CAST:
				ui.title.setText("Cast");
				ui.back.setVisibility(View.VISIBLE);
				renderCastPanel(ui);
				break;
			case SLEEP_TIMER:
				ui.title.setText("Sleep timer");
				ui.back.setVisibility(View.VISIBLE);
				renderSleepTimerDetail(ui);
				break;
			case EPISODES:
				ui.title.setText(
					seasonName != null && !seasonName.trim().isEmpty()
					? seasonName.trim() + " episodes"
					: "Season " + seasonNumber + " episodes"
				);
				ui.back.setVisibility(View.VISIBLE);
				renderEpisodesPanel(ui);
				break;
		}

		requestFirstPlayerPanelFocus(ui);
	}

	private void renderSettingsRoot(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Playback");

		ui.options.addView(createSettingsRow(
		"Video quality", null, getCurrentQualityDisplayValue(), false, true,
		v -> renderPlayerSettingsPage(ui, PlayerSettingsPage.QUALITY)
		));

		ui.options.addView(createSettingsRow(
		"Audio", null, getCurrentAudioDisplayValue(), false, true,
		v -> renderPlayerSettingsPage(ui, PlayerSettingsPage.AUDIO)
		));

		ui.options.addView(createSettingsRow(
		"Subtitles", null, getCurrentSubtitleDisplayValue(), false, true,
		v -> renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES)
		));

		ui.options.addView(createSettingsRow(
		"Playback speed", null, getCurrentSpeedDisplayValue(), false, true,
		v -> renderPlayerSettingsPage(ui, PlayerSettingsPage.SPEED)
		));

		ui.options.addView(createSettingsRow(
		"Resize", null, getResizeModeLabel(resizeModeIndex), false, true,
		v -> renderPlayerSettingsPage(ui, PlayerSettingsPage.RESIZE)
		));

		ui.options.addView(createSettingsRow(
		"Sleep timer", null, getSleepTimerDisplayValue(), false, true,
		v -> renderPlayerSettingsPage(ui, PlayerSettingsPage.SLEEP_TIMER)
		));
	}

	private void renderQualityDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Quality");

		if (youtubePlayback) {
			renderYouTubeQualityDetail(ui);
			return;
		}

		if (externalPlayback) {
			ui.options.addView(createSettingsRow(
			"Original",
			"External file • local playback",
			null,
			true,
			false,
			null
			));
			return;
		}

		if (offlinePlayback) {
			String quality = !sourceQuality.trim().isEmpty()
			? sourceQuality
			: selectedQuality;

			ui.options.addView(createSettingsRow(
			displayQualityLabel(quality),
			"Downloaded copy • offline",
			null,
			true,
			false,
			null
			));
			return;
		}

		ui.options.addView(createSettingsRow(
		"Auto",
		"Let Streamix choose the best source",
		null,
		autoQualitySelected,
		false,
		v -> {
			dismissPlayerSettingsPanel(ui, new Runnable() {
				@Override
				public void run() {
					switchToAutoQuality();
				}
			});
		}
		));

		for (HashMap<String, String> option : availableQualityOptions) {
			String quality = option.get("quality");
			String label = option.get("label");
			String sourceId = option.get("sourceId");
			String codec = option.get("codec");
			String releaseType = option.get("releaseType");

			if (label == null || label.trim().isEmpty()) {
				label = displayQualityLabel(quality);
			}

			StringBuilder details = new StringBuilder();
			if (codec != null && !codec.trim().isEmpty()) {
				details.append(codec.toUpperCase(Locale.US));
			}
			if (releaseType != null && !releaseType.trim().isEmpty()) {
				if (details.length() > 0) details.append(" • ");
				details.append(releaseType.toUpperCase(Locale.US));
			}

			boolean selected =
			!autoQualitySelected
			&& normalizeRequestedQuality(selectedQuality)
			.equals(normalizeRequestedQuality(quality));

			final String finalSourceId = sourceId;
			final String finalQuality = quality;
			final String finalLabel = label;

			ui.options.addView(createSettingsRow(
			finalLabel,
			details.length() > 0 ? details.toString() : "Streamix source",
			null,
			selected,
			false,
			v -> {
				dismissPlayerSettingsPanel(ui, new Runnable() {
					@Override
					public void run() {
						switchStreamSource(
						finalSourceId,
						finalQuality,
						finalLabel,
						false
						);
					}
				});
			}
			));
		}

		if (availableQualityOptions.isEmpty()) {
			addPanelInfoText(
			ui.options,
			"No alternate quality sources were returned for this stream."
			);
		}
	}

	private void renderAudioDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Audio tracks");

		java.util.List<StreamixMedia3Player.TrackInfo> tracks =
		mediaPlayer != null
		? mediaPlayer.getAudioTracks()
		: Collections.emptyList();

		if (tracks.isEmpty()) {
			addPanelInfoText(
			ui.options,
			"No alternate audio tracks were reported by this source."
			);
			return;
		}

		for (final StreamixMedia3Player.TrackInfo track : tracks) {
			final String name = track.getDisplayName();
			final String codec =
			track.codec != null && !track.codec.trim().isEmpty()
			? track.codec.toUpperCase(Locale.US)
			: "Audio";

			ui.options.addView(createSettingsRow(
			name,
			codec,
			null,
			track.selected,
			false,
			v -> {
				if (mediaPlayer != null) {
					mediaPlayer.selectAudioTrack(track.id);
				}

				String value =
				track.language != null && !track.language.trim().isEmpty()
				? track.language.toUpperCase(Locale.US)
				: codec;

				binding.audioValue.setText(value);
				dismissPlayerSettingsPanel(ui, null);
			}
			));
		}
	}

	private void renderSpeedDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null || mediaPlayer == null) return;

		addPanelSectionTitle(ui.options, "Speed");

		int currentPercent = (int) Math.round(
			Math.max(0.25, Math.min(2.0, mediaPlayer.getPlaybackSpeed()))
			* 100.0
		);

		ui.options.addView(
		createPlayerSettingsSeekRow(
			"Playback speed",
			"Drag on phone • Left / Right on TV",
			25,
			200,
			5,
			currentPercent,
			new SettingsSeekValueFormatter() {
				@Override
				public String format(int value) {
					return formatPlaybackSpeed(value / 100.0);
				}
			},
			new SettingsSeekValueListener() {
				@Override
				public void onValueChanged(int value) {
					double speed = value / 100.0;

					if (mediaPlayer != null) {
						mediaPlayer.setPlaybackSpeed(speed);
					}

					if (binding != null && binding.speedValue != null) {
						binding.speedValue.setText(
							formatPlaybackSpeed(speed)
						);
					}
				}

				@Override
				public void onValueCommitted(int value) {
					// Playback speed is intentionally session-scoped.
				}
			}
		)
		);

		ui.options.addView(
		createSettingsRow(
			"Normal speed",
			"Return to 1.0×",
			"RESET",
			Math.abs(mediaPlayer.getPlaybackSpeed() - 1.0) < 0.01,
			false,
			v -> {
				if (mediaPlayer != null) {
					mediaPlayer.setPlaybackSpeed(1.0);
				}

				if (binding != null && binding.speedValue != null) {
					binding.speedValue.setText("1.0×");
				}

				renderPlayerSettingsPage(
					ui,
					PlayerSettingsPage.SPEED
				);
			}
		)
		);
	}

	// ============================================================
	// ANDROID TV "PLAY NEXT" ROW
	// ============================================================

	@Override
	protected void onStop() {
		super.onStop();
		StreamixWatchNext.syncAsync(this);
	}

	// ============================================================
	// SLEEP TIMER
	// ============================================================

	private int sleepTimerMinutes = 0;
	private boolean sleepStopAtEnd = false;
	private long sleepTimerEndElapsed = 0L;

	private final Runnable sleepTimerRunnable = new Runnable() {
		@Override
		public void run() {
			applySleepTimerStop();
		}
	};

	private void setSleepTimerMinutes(int minutes) {
		playerHandler.removeCallbacks(sleepTimerRunnable);
		sleepStopAtEnd = false;
		sleepTimerMinutes = Math.max(0, minutes);

		if (sleepTimerMinutes > 0) {
			long delayMs = sleepTimerMinutes * 60_000L;
			sleepTimerEndElapsed = SystemClock.elapsedRealtime() + delayMs;
			playerHandler.postDelayed(sleepTimerRunnable, delayMs);
			Toast.makeText(
					this,
					"Sleep timer: playback stops in " + sleepTimerMinutes + " min",
					Toast.LENGTH_SHORT
			).show();
		} else {
			sleepTimerEndElapsed = 0L;
			Toast.makeText(this, "Sleep timer off", Toast.LENGTH_SHORT).show();
		}
	}

	private void setSleepStopAtEnd() {
		playerHandler.removeCallbacks(sleepTimerRunnable);
		sleepTimerMinutes = 0;
		sleepTimerEndElapsed = 0L;
		sleepStopAtEnd = true;
		Toast.makeText(
				this,
				seriesMode
						? "Playback will stop after this episode"
						: "Playback will stop after this movie",
				Toast.LENGTH_SHORT
		).show();
	}

	private String getSleepTimerDisplayValue() {
		if (sleepStopAtEnd) {
			return seriesMode ? "End of episode" : "End of movie";
		}
		if (sleepTimerEndElapsed > 0L) {
			long left = Math.max(0L, sleepTimerEndElapsed - SystemClock.elapsedRealtime());
			return ((int) Math.ceil(left / 60000.0)) + " min left";
		}
		return "Off";
	}

	/** Pauses, then closes the player the same way Back does (progress is saved). */
	private void applySleepTimerStop() {
		playerHandler.removeCallbacks(sleepTimerRunnable);
		sleepTimerMinutes = 0;
		sleepTimerEndElapsed = 0L;
		sleepStopAtEnd = false;

		if (playerClosing || isFinishing()) {
			return;
		}

		try {
			if (mediaPlayer != null) {
				mediaPlayer.pause();
			}
		} catch (Throwable ignored) {
		}

		Toast.makeText(this, "Sleep timer ended", Toast.LENGTH_LONG).show();
		closeStreamixPlayer();
	}

	private void renderSleepTimerDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Sleep timer");

		boolean off = !sleepStopAtEnd && sleepTimerEndElapsed <= 0L;

		ui.options.addView(createSettingsRow(
			"Off", "Keep playing", null, off, false,
			v -> {
				setSleepTimerMinutes(0);
				dismissPlayerSettingsPanel(ui, null);
			}
		));

		int[] options = {15, 30, 45, 60, 90};
		for (final int minutes : options) {
			boolean selected =
				!sleepStopAtEnd
				&& sleepTimerEndElapsed > 0L
				&& sleepTimerMinutes == minutes;

			ui.options.addView(createSettingsRow(
				minutes + " minutes", "Stop playback and close the player", null, selected, false,
				v -> {
					setSleepTimerMinutes(minutes);
					dismissPlayerSettingsPanel(ui, null);
				}
			));
		}

		ui.options.addView(createSettingsRow(
			seriesMode ? "End of this episode" : "End of this movie",
			"Stop when it finishes and do not play the next episode",
			null, sleepStopAtEnd, false,
			v -> {
				setSleepStopAtEnd();
				dismissPlayerSettingsPanel(ui, null);
			}
		));
	}

	// ============================================================
	// SKIP INTRO (learned from the viewer, see StreamixIntroStore)
	// ============================================================

	private static final double INTRO_MIN_SKIP_SECONDS = 25.0;
	private static final double INTRO_TICK_SLACK_SECONDS = 4.0;
	private static final double INTRO_MAX_START_SECONDS = 900.0;
	private static final long INTRO_STREAK_IDLE_MS = 3500L;

	private String introEpisodeKey = "";
	private int introKnownStart = -1;
	private int introKnownEnd = -1;
	private boolean introDismissed = false;
	private double introPrevPosition = -1.0;
	private long introPrevElapsed = 0L;
	private boolean introStreakActive = false;
	private double introStreakStart = 0.0;
	private double introStreakEnd = 0.0;
	private long introStreakLastElapsed = 0L;
	private long introIgnoreUntilElapsed = 0L;
	private TextView skipIntroButton;

	/** Called on every playback progress tick (about every 0.35 s / 0.75 s on TV). */
	private void onSkipIntroTick(double position, double duration) {
		try {
			if (
				playerClosing
				|| binding == null
				|| binding.playerRoot == null
				|| !seriesMode
				|| tmdbId <= 0L
				|| seasonNumber < 0
				|| duration < 600.0
			) {
				return;
			}

			if (!StreamixSettings.isSkipIntroEnabled(this)) {
				hideSkipIntroButton();
				return;
			}

			String key = tmdbId + ":" + seasonNumber + ":" + episodeNumber;
			if (!key.equals(introEpisodeKey)) {
				introEpisodeKey = key;
				resetIntroTracking();
			}

			long now = SystemClock.elapsedRealtime();

			/* 1) Learn: a forward jump that is much larger than normal playback. */
			if (introPrevPosition >= 0.0 && now >= introIgnoreUntilElapsed) {
				double wallSeconds = (now - introPrevElapsed) / 1000.0;
				double speed = mediaPlayer != null
					? Math.max(0.25, mediaPlayer.getPlaybackSpeed())
					: 1.0;
				double jump = (position - introPrevPosition) - (wallSeconds * speed);

				if (jump > INTRO_TICK_SLACK_SECONDS && introPrevPosition < INTRO_MAX_START_SECONDS) {
					if (!introStreakActive) {
						introStreakActive = true;
						introStreakStart = introPrevPosition;
					}
					introStreakEnd = position;
					introStreakLastElapsed = now;
				}
			}
			introPrevPosition = position;
			introPrevElapsed = now;

			if (introStreakActive && now - introStreakLastElapsed > INTRO_STREAK_IDLE_MS) {
				finishIntroStreak();
			}

			/* 2) Offer: show the button while playback is inside the known intro. */
			if (introKnownStart >= 0 && introKnownEnd > introKnownStart && !introDismissed) {
				double from = Math.max(0.0, introKnownStart - 10.0);
				double to = introKnownEnd - 3.0;

				if (position >= from && position < to) {
					showSkipIntroButton();
				} else {
					if (position >= to) {
						introDismissed = true;
					}
					hideSkipIntroButton();
				}
			} else {
				hideSkipIntroButton();
			}
		} catch (Throwable error) {
			Log.w(TAG, "Skip intro tick failed", error);
		}
	}

	private void resetIntroTracking() {
		introPrevPosition = -1.0;
		introStreakActive = false;
		introDismissed = false;
		introIgnoreUntilElapsed = 0L;
		hideSkipIntroButton();

		StreamixIntroStore.Intro intro =
			StreamixIntroStore.get(this, tmdbId, seasonNumber);
		introKnownStart = intro != null ? intro.start : -1;
		introKnownEnd = intro != null ? intro.end : -1;
	}

	private void finishIntroStreak() {
		introStreakActive = false;

		double start = introStreakStart;
		double end = introStreakEnd;
		if (end - start < INTRO_MIN_SKIP_SECONDS) {
			return;
		}

		boolean confirmed =
			StreamixIntroStore.reportSkip(this, tmdbId, seasonNumber, start, end);

		if (confirmed) {
			StreamixIntroStore.Intro intro =
				StreamixIntroStore.get(this, tmdbId, seasonNumber);
			if (intro != null) {
				introKnownStart = intro.start;
				introKnownEnd = intro.end;
				introDismissed = true; // you already skipped it in this episode
			}
			Toast.makeText(
				this,
				"Intro learned. Next episodes will show a Skip intro button.",
				Toast.LENGTH_LONG
			).show();
		}
	}

	private void showSkipIntroButton() {
		if (skipIntroButton != null && skipIntroButton.getParent() != null) {
			return;
		}

		TextView button = new TextView(this);
		button.setText(isTvDevice ? "Skip intro  \u2022  OK" : "Skip intro");
		button.setTextColor(classicPlayerTheme ? Color.WHITE : Color.BLACK);
		button.setTextSize(14f);
		button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		button.setGravity(Gravity.CENTER);
		button.setPadding(dp(18), dp(11), dp(18), dp(11));

		android.graphics.drawable.GradientDrawable background =
			new android.graphics.drawable.GradientDrawable();
		background.setColor(themeAccent());
		background.setCornerRadius(themeRadius(14));
		button.setBackground(background);

		button.setFocusable(true);
		button.setClickable(true);
		button.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				performSkipIntro();
			}
		});

		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
			FrameLayout.LayoutParams.WRAP_CONTENT,
			FrameLayout.LayoutParams.WRAP_CONTENT,
			Gravity.END | Gravity.BOTTOM
		);
		params.rightMargin = Math.max(dp(24), binding.bottomControls.getPaddingRight());
		params.bottomMargin = dp(isTvDevice ? 120 : 112);

		binding.playerRoot.addView(button, params);
		skipIntroButton = button;

		button.setAlpha(0f);
		button.animate().alpha(1f).setDuration(180L).start();
	}

	private void hideSkipIntroButton() {
		TextView button = skipIntroButton;
		if (button == null) {
			return;
		}
		skipIntroButton = null;
		button.animate().cancel();
		ViewGroup parent = (ViewGroup) button.getParent();
		if (parent != null) {
			parent.removeView(button);
		}
	}

	private void performSkipIntro() {
		if (mediaPlayer == null || introKnownEnd <= 0) {
			return;
		}

		introDismissed = true;
		introStreakActive = false;
		introPrevPosition = -1.0;
		introIgnoreUntilElapsed = SystemClock.elapsedRealtime() + 4000L; // do not "learn" our own skip
		hideSkipIntroButton();

		mediaPlayer.seekToSeconds((double) introKnownEnd);
	}


	private void renderResizeDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Picture fit");

		String[] descriptions = {
			"Crop edges slightly for a full-screen picture",
			"Show the complete frame without cropping",
			"Stretch the frame to fill the player",
			"Fit using the video width",
			"Fit using the video height"
		};

		for (int index = 0; index <= 4; index++) {
			final int mode = index;
			ui.options.addView(createSettingsRow(
			getResizeModeLabel(mode),
			descriptions[index],
			null,
			resizeModeIndex == mode,
			false,
			v -> {
				resizeModeIndex = mode;
				if (mediaPlayer != null) {
					mediaPlayer.setVideoResizeMode(mode);
				}
				dismissPlayerSettingsPanel(ui, null);
			}
			));
		}
	}

	private void renderSubtitleDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null || mediaPlayer == null) return;

		addPanelSectionTitle(ui.options, "Tracks");

		StreamixMedia3Player.TrackInfo selected =
		mediaPlayer.getSelectedSubtitleTrack();

		boolean subtitlesOff = selected == null;

		ui.options.addView(createSettingsRow(
		"Off",
		"Disable subtitles",
		null,
		subtitlesOff,
		false,
		v -> {
			mediaPlayer.disableSubtitles();
			binding.subtitleValue.setText("Off");
			renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
		}
		));

		for (final StreamixMedia3Player.TrackInfo track : mediaPlayer.getSubtitleTracks()) {
			if (track.external) continue;

			final String name =
			track.title != null && !track.title.isEmpty()
			? track.title
			: (
				track.language != null && !track.language.isEmpty()
				? track.language.toUpperCase(Locale.US)
				: "Subtitle " + track.id
			);

			String details =
			track.codec != null && !track.codec.isEmpty()
			? track.codec.toUpperCase(Locale.US) + " • Embedded"
			: "Embedded";

			ui.options.addView(createSettingsRow(
			name,
			details,
			null,
			track.selected,
			false,
			v -> {
				mediaPlayer.selectSubtitleTrack(track.id);
				binding.subtitleValue.setText(name);
				renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
			}
			));
		}

		addPanelSectionTitle(ui.options, "Synchronization");

		int currentDelayMs =
			(int) Math.round(
				Math.max(-10.0, Math.min(10.0, mediaPlayer.getSubtitleDelay()))
				* 1000.0
			);

		ui.options.addView(
			createPlayerSettingsSeekRow(
				"Subtitle timing",
				"Negative = earlier • Positive = later",
				-10000,
				10000,
				250,
				currentDelayMs,
				new SettingsSeekValueFormatter() {
					@Override
					public String format(int value) {
						return formatSubtitleDelayMs(value);
					}
				},
				new SettingsSeekValueListener() {
					@Override
					public void onValueChanged(int value) {
						if (mediaPlayer != null) {
							mediaPlayer.setSubtitleDelay(value / 1000.0);
						}
					}

					@Override
					public void onValueCommitted(int value) {
						if (mediaPlayer != null) {
							mediaPlayer.setSubtitleDelay(value / 1000.0);
							mediaPlayer.commitSubtitleDelay();
						}
					}
				}
			)
		);

		ui.options.addView(
			createSettingsRow(
				"Reset subtitle timing",
				"Return subtitles to their original timestamps",
				"RESET",
				Math.abs(mediaPlayer.getSubtitleDelay()) < 0.001,
				false,
				v -> {
					if (mediaPlayer != null) {
						mediaPlayer.setSubtitleDelay(0.0);
						mediaPlayer.commitSubtitleDelay();
					}
					renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
				}
			)
		);

		renderOnlineSubtitleMatches(ui);

		renderLocalSubtitleMatches(ui);

		addPanelSectionTitle(ui.options, "External");

		boolean foundExternal = false;
		for (final StreamixMedia3Player.TrackInfo track : mediaPlayer.getSubtitleTracks()) {
			if (!track.external) continue;
			foundExternal = true;

			final String path =
			track.externalFilename != null
			? track.externalFilename
			: "";

			final String name =
			track.title != null && !track.title.isEmpty()
			? track.title
			: getFileNameFromPath(path);

			ui.options.addView(createSettingsRow(
			name,
			path.isEmpty() ? "External subtitle" : path,
			null,
			track.selected,
			false,
			v -> {
				mediaPlayer.selectSubtitleTrack(track.id);
				binding.subtitleValue.setText(name);
				renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
			}
			));

			ui.options.addView(createSettingsRow(
			"Remove " + name,
			"Remove this subtitle from the current video",
			"REMOVE",
			false,
			false,
			v -> {
				mediaPlayer.removeSubtitleTrack(track.id);
				binding.subtitleValue.setText("Off");
				playerHandler.postDelayed(
				() -> {
					if (
					ui.dialog != null
					&& ui.dialog.isShowing()
					&& ui.page == PlayerSettingsPage.SUBTITLES
					) {
						renderPlayerSettingsPage(ui, PlayerSettingsPage.SUBTITLES);
					}
				},
				120L
				);
			}
			));
		}

		if (!foundExternal) {
			addPanelInfoText(
			ui.options,
			"No external subtitle is currently loaded."
			);
		}

		ui.options.addView(createSettingsRow(
		"Choose subtitle file",
		"Open a subtitle file from this device",
		"+",
		false,
		false,
		v -> {
			subtitlePickerPending = true;
			dismissPlayerSettingsPanel(
			ui,
			new Runnable() {
				@Override
				public void run() {
					playerHandler.postDelayed(
					new Runnable() {
						@Override
						public void run() {
							openSubtitlePicker();
						}
					},
					80L
					);
				}
			}
			);
		}
		));

		addPanelSectionTitle(ui.options, "Appearance");

		ui.options.addView(createSettingsRow(
		"Appearance",
		"Color, font, size, position and edge",
		subtitleStyleCustomized
		? subtitleTextScalePercent + "% • " + getSubtitleFontLabel()
		: "System",
		false,
		true,
		v -> renderPlayerSettingsPage(
			ui,
			PlayerSettingsPage.SUBTITLE_APPEARANCE
			)
		));
	}

	private String formatSubtitleDelayMs(int milliseconds) {
		if (milliseconds == 0) return "0.00 s";

		return String.format(
			Locale.US,
			"%+.2f s",
			milliseconds / 1000.0
		);
	}

	private long clampSubtitleDelayUs(long value) {
		return Math.max(
			-MAX_SUBTITLE_DELAY_US,
			Math.min(MAX_SUBTITLE_DELAY_US, value)
		);
	}

	private long subtitleRendererPositionUs(long playerPositionUs) {
		long shifted = playerPositionUs - clampSubtitleDelayUs(subtitleDelayUs);
		return Math.max(0L, shifted);
	}


	private void renderSubtitleAppearanceDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null || mediaPlayer == null) return;

		addPanelSectionTitle(ui.options, "Typography");

		ui.options.addView(
		createPlayerSettingsSeekRow(
			"Text size",
			"Scale subtitle text without changing the video",
			70,
			180,
			5,
			subtitleTextScalePercent,
			new SettingsSeekValueFormatter() {
				@Override
				public String format(int value) {
					return value + "%";
				}
			},
			new SettingsSeekValueListener() {
				@Override
				public void onValueChanged(int value) {
					subtitleStyleCustomized = true;
					subtitleTextScalePercent = value;
					applySubtitleAppearanceToPlayer();
				}

				@Override
				public void onValueCommitted(int value) {
					saveSubtitleAppearancePreferences();
				}
			}
		)
		);

		ui.options.addView(
		createSettingsRow(
			"Font",
			"Typeface used for subtitle text",
			getSubtitleFontLabel(),
			false,
			true,
			v -> renderPlayerSettingsPage(
				ui,
				PlayerSettingsPage.SUBTITLE_FONT
			)
		)
		);

		ui.options.addView(
		createPlayerSettingsSeekRow(
			"Vertical position",
			"Move subtitles upward away from the bottom edge",
			0,
			100,
			5,
			subtitlePositionPercent,
			new SettingsSeekValueFormatter() {
				@Override
				public String format(int value) {
					if (value <= 10) return "Low";
					if (value >= 85) return "High";
					return value + "%";
				}
			},
			new SettingsSeekValueListener() {
				@Override
				public void onValueChanged(int value) {
					subtitleStyleCustomized = true;
					subtitlePositionPercent = value;
					applySubtitleAppearanceToPlayer();
				}

				@Override
				public void onValueCommitted(int value) {
					saveSubtitleAppearancePreferences();
				}
			}
		)
		);

		addPanelSectionTitle(ui.options, "Colors");

		ui.options.addView(
		createSubtitleColorPalette(
			"Text color",
			subtitleTextColor,
			new int[] {
				Color.WHITE,
				Color.parseColor("#D5EA32"),
				Color.parseColor("#FFE66D"),
				Color.parseColor("#74D8FF"),
				Color.parseColor("#FFB86B"),
				Color.parseColor("#FF7A7A")
			},
			new SubtitleColorListener() {
				@Override
				public void onColorSelected(int color) {
					subtitleStyleCustomized = true;
					subtitleTextColor = color;
					applySubtitleAppearanceToPlayer();
					saveSubtitleAppearancePreferences();
				}
			}
		)
		);

		ui.options.addView(
		createSubtitleColorPalette(
			"Background color",
			subtitleBackgroundColor,
			new int[] {
				Color.BLACK,
				Color.parseColor("#181A1D"),
				Color.parseColor("#25282D"),
				Color.parseColor("#263238"),
				Color.parseColor("#102127"),
				Color.WHITE
			},
			new SubtitleColorListener() {
				@Override
				public void onColorSelected(int color) {
					subtitleStyleCustomized = true;
					subtitleBackgroundColor = color;
					applySubtitleAppearanceToPlayer();
					saveSubtitleAppearancePreferences();
				}
			}
		)
		);

		ui.options.addView(
		createPlayerSettingsSeekRow(
			"Background opacity",
			"0% removes the subtitle background",
			0,
			100,
			5,
			subtitleBackgroundOpacity,
			new SettingsSeekValueFormatter() {
				@Override
				public String format(int value) {
					return value + "%";
				}
			},
			new SettingsSeekValueListener() {
				@Override
				public void onValueChanged(int value) {
					subtitleStyleCustomized = true;
					subtitleBackgroundOpacity = value;
					applySubtitleAppearanceToPlayer();
				}

				@Override
				public void onValueCommitted(int value) {
					saveSubtitleAppearancePreferences();
				}
			}
		)
		);

		addPanelSectionTitle(ui.options, "Edge");

		ui.options.addView(
		createSettingsRow(
			"Edge style",
			"Outline or shadow around subtitle text",
			getSubtitleEdgeTypeLabel(),
			false,
			true,
			v -> renderPlayerSettingsPage(
				ui,
				PlayerSettingsPage.SUBTITLE_EDGE
			)
		)
		);

		ui.options.addView(
		createSubtitleColorPalette(
			"Edge color",
			subtitleEdgeColor,
			new int[] {
				Color.BLACK,
				Color.WHITE,
				Color.parseColor("#D5EA32"),
				Color.parseColor("#202020"),
				Color.parseColor("#505050")
			},
			new SubtitleColorListener() {
				@Override
				public void onColorSelected(int color) {
					subtitleStyleCustomized = true;
					subtitleEdgeColor = color;
					applySubtitleAppearanceToPlayer();
					saveSubtitleAppearancePreferences();
				}
			}
		)
		);

		addPanelSectionTitle(ui.options, "Reset");

		ui.options.addView(
		createSettingsRow(
			"Use system subtitle style",
			"Restore Android / source subtitle styling",
			"RESET",
			!subtitleStyleCustomized,
			false,
			v -> {
				resetSubtitleAppearance();
				renderPlayerSettingsPage(
					ui,
					PlayerSettingsPage.SUBTITLE_APPEARANCE
				);
			}
		)
		);
	}

	
	private void renderSubtitleFontDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Font");

		final String[][] fonts = new String[][] {
			{"sans", "Sans", "Clean system sans-serif"},
			{"sans_medium", "Sans Medium", "Slightly heavier sans-serif"},
			{"sans_bold", "Sans Bold", "High-contrast bold subtitle face"},
			{"sans_condensed", "Sans Condensed", "Compact cinema-style sans-serif"},
			{"serif", "Serif", "Traditional serif subtitle face"},
			{"mono", "Monospace", "Fixed-width subtitle face"}
		};

		for (final String[] font : fonts) {
			final String key = font[0];
			final String label = font[1];
			final String description = font[2];

			ui.options.addView(
			createSettingsRow(
				label,
				description,
				null,
				key.equals(subtitleFontKey),
				false,
				v -> {
					subtitleStyleCustomized = true;
					subtitleFontKey = key;
					applySubtitleAppearanceToPlayer();
					saveSubtitleAppearancePreferences();

					renderPlayerSettingsPage(
						ui,
						PlayerSettingsPage.SUBTITLE_APPEARANCE
					);
				}
			)
			);
		}
	}

	private void renderSubtitleEdgeDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Edge style");

		final int[] types = new int[] {
			androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE,
			androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
			androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
			androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_RAISED,
			androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DEPRESSED
		};

		final String[] labels = new String[] {
			"None",
			"Outline",
			"Drop shadow",
			"Raised",
			"Depressed"
		};

		final String[] descriptions = new String[] {
			"Plain subtitle text",
			"Strong readable outline",
			"Soft shadow behind the text",
			"Raised caption edge",
			"Recessed caption edge"
		};

		for (int i = 0; i < types.length; i++) {
			final int type = types[i];
			final String label = labels[i];
			final String description = descriptions[i];

			ui.options.addView(
			createSettingsRow(
				label,
				description,
				null,
				subtitleEdgeType == type,
				false,
				v -> {
					subtitleStyleCustomized = true;
					subtitleEdgeType = type;
					applySubtitleAppearanceToPlayer();
					saveSubtitleAppearancePreferences();

					renderPlayerSettingsPage(
						ui,
						PlayerSettingsPage.SUBTITLE_APPEARANCE
					);
				}
			)
			);
		}
	}

private void renderCastPanel(PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;

		addPanelSectionTitle(ui.options, "Devices");
		addPanelInfoText(
		ui.options,
		"No casting provider is connected yet. The panel is ready for device discovery and connection state when the casting provider is added."
		);
	}

	private void renderEpisodesPanel(final PlayerSettingsPanelUi ui) {
		if (
		ui == null
		|| ui.options == null
		|| currentSeasonDetails == null
		|| currentSeasonDetails.episodes == null
		) {
			return;
		}

		addPanelSectionTitle(ui.options, "Season " + seasonNumber);

		for (final Episode episode : currentSeasonDetails.episodes) {
			if (episode == null) continue;

			String title = "E" + episode.episodeNumber;
			if (episode.name != null && !episode.name.trim().isEmpty()) {
				title += " • " + episode.name.trim();
			}

			StringBuilder details = new StringBuilder();
			String runtime = episode.getRuntimeText();
			if (runtime != null && !runtime.trim().isEmpty()) {
				details.append(runtime.trim());
			}
			if (episode.airDate != null && !episode.airDate.trim().isEmpty()) {
				if (details.length() > 0) details.append(" • ");
				details.append(episode.airDate.trim());
			}

			boolean selected =
			(episodeTmdbId > 0 && episode.id == episodeTmdbId)
			|| (
				episode.seasonNumber == seasonNumber
				&& episode.episodeNumber == episodeNumber
			);

			ui.options.addView(createSettingsRow(
			title,
			details.length() > 0 ? details.toString() : null,
			null,
			selected,
			false,
			v -> {
				if (selected) {
					dismissPlayerSettingsPanel(ui, null);
					return;
				}

				/*
				 * Episode selection is intentional playback replacement.
				 * Do not resume the old episode while the panel closes.
				 */
				resumeAfterDialog = false;

				dismissPlayerSettingsPanel(
				ui,
				new Runnable() {
					@Override
					public void run() {
						switchToEpisode(episode);
					}
				}
				);
			}
			));
		}
	}

	
	private interface SettingsSeekValueFormatter {
		String format(int value);
	}

	private interface SettingsSeekValueListener {
		void onValueChanged(int value);
		void onValueCommitted(int value);
	}

	private interface SubtitleColorListener {
		void onColorSelected(int color);
	}

	private View createPlayerSettingsSeekRow(
	String title,
	String hint,
	int min,
	int max,
	int step,
	int current,
	final SettingsSeekValueFormatter formatter,
	final SettingsSeekValueListener listener
	) {
		final LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(dp(10), dp(8), dp(10), dp(7));
		root.setBackground(createPlayerSettingsRowBackground(false));

		LinearLayout header = new LinearLayout(this);
		header.setOrientation(LinearLayout.HORIZONTAL);
		header.setGravity(Gravity.CENTER_VERTICAL);

		TextView titleView = new TextView(this);
		titleView.setText(title != null ? title : "");
		titleView.setTextColor(Color.parseColor("#F2F2F2"));
		titleView.setTextSize(isTvDevice ? 16f : 14.5f);
		titleView.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
		header.addView(
			titleView,
			new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
		);

		final TextView valueView = new TextView(this);
		valueView.setTextColor(Color.parseColor("#D5EA32"));
		valueView.setTextSize(isTvDevice ? 12.5f : 11.5f);
		valueView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		valueView.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
		valueView.setPadding(dp(7), 0, dp(7), 0);
		valueView.setBackground(createPlayerSettingsValueChipBackground());

		final int safeStep = Math.max(1, step);
		final int safeMin = Math.min(min, max);
		final int safeMax = Math.max(min, max);
		final int safeCurrent = Math.max(safeMin, Math.min(safeMax, current));
		valueView.setText(formatter != null ? formatter.format(safeCurrent) : String.valueOf(safeCurrent));
		header.addView(
			valueView,
			new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(isTvDevice ? 26 : 24))
		);
		root.addView(header);

		if (hint != null && !hint.trim().isEmpty()) {
			TextView hintView = new TextView(this);
			hintView.setText(hint);
			hintView.setTextColor(Color.parseColor("#8E948B"));
			hintView.setTextSize(isTvDevice ? 12f : 10.8f);
			hintView.setPadding(0, dp(2), 0, 0);
			hintView.setSingleLine(true);
			hintView.setEllipsize(TextUtils.TruncateAt.END);
			root.addView(hintView);
		}

		final SeekBar seekBar = new SeekBar(this);
		int steps = Math.max(1, (safeMax - safeMin) / safeStep);
		seekBar.setMax(steps);
		int currentStep = Math.round((safeCurrent - safeMin) / (float) safeStep);
		seekBar.setProgress(Math.max(0, Math.min(steps, currentStep)));
		seekBar.setKeyProgressIncrement(1);
		seekBar.setSplitTrack(false);
		seekBar.setFocusable(isTvDevice);
		seekBar.setFocusableInTouchMode(false);
		seekBar.setClickable(true);

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			ColorStateList accent = ColorStateList.valueOf(Color.parseColor("#D5EA32"));
			seekBar.setProgressTintList(accent);
			seekBar.setThumbTintList(accent);
			seekBar.setProgressBackgroundTintList(
				ColorStateList.valueOf(Color.parseColor("#343934"))
			);
		}

		LinearLayout.LayoutParams seekParams =
			new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(isTvDevice ? 42 : 36));
		seekParams.topMargin = dp(2);
		root.addView(seekBar, seekParams);

		seekBar.setOnFocusChangeListener(new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(View v, boolean hasFocus) {
				root.setBackground(createPlayerSettingsRowBackground(hasFocus));
				if (hasFocus && isTvDevice) playerHandler.removeCallbacks(hideControlsRunnable);
			}
		});

		seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
			@Override
			public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
				int value = safeMin + (progress * safeStep);
				value = Math.max(safeMin, Math.min(safeMax, value));
				valueView.setText(formatter != null ? formatter.format(value) : String.valueOf(value));
				if (listener != null) {
					listener.onValueChanged(value);
					if (isTvDevice && fromUser) listener.onValueCommitted(value);
				}
			}
			@Override
			public void onStartTrackingTouch(SeekBar bar) {
				if (!isTvDevice) playerHandler.removeCallbacks(hideControlsRunnable);
			}
			@Override
			public void onStopTrackingTouch(SeekBar bar) {
				int value = safeMin + (bar.getProgress() * safeStep);
				value = Math.max(safeMin, Math.min(safeMax, value));
				if (listener != null) listener.onValueCommitted(value);
			}
		});

		LinearLayout.LayoutParams params =
			new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
		params.topMargin = dp(2);
		root.setLayoutParams(params);
		return root;
	}

	private View createSubtitleColorPalette(
	String title,
	final int selectedColor,
	final int[] colors,
	final SubtitleColorListener listener
	) {
		final LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.VERTICAL);
		root.setPadding(dp(10), dp(8), dp(10), dp(8));

		LinearLayout header = new LinearLayout(this);
		header.setOrientation(LinearLayout.HORIZONTAL);
		header.setGravity(Gravity.CENTER_VERTICAL);

		TextView titleView = new TextView(this);
		titleView.setText(title != null ? title : "");
		titleView.setTextColor(Color.parseColor("#F2F2F2"));
		titleView.setTextSize(isTvDevice ? 16f : 14.5f);
		titleView.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
		header.addView(titleView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

		final TextView value = new TextView(this);
		value.setText(colorLabel(selectedColor));
		value.setTextColor(Color.parseColor("#9EA39E"));
		value.setTextSize(isTvDevice ? 11.5f : 10.5f);
		header.addView(value);
		root.addView(header);

		HorizontalScrollView scroller = new HorizontalScrollView(this);
		scroller.setHorizontalScrollBarEnabled(false);
		scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
		scroller.setFillViewport(false);

		final LinearLayout chips = new LinearLayout(this);
		chips.setOrientation(LinearLayout.HORIZONTAL);
		chips.setGravity(Gravity.CENTER_VERTICAL);
		chips.setPadding(0, dp(7), 0, dp(1));
		chips.setTag(Integer.valueOf(selectedColor));

		if (colors != null) {
			for (final int color : colors) {
				final TextView chip = new TextView(this);
				chip.setTag(Integer.valueOf(color));
				boolean selected = (color & 0x00FFFFFF) == (selectedColor & 0x00FFFFFF);
				chip.setText(selected ? "✓" : "");
				chip.setTextSize(isTvDevice ? 13f : 11.5f);
				chip.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
				chip.setGravity(Gravity.CENTER);
				chip.setTextColor(isLightColor(color) ? Color.BLACK : Color.WHITE);
				chip.setBackground(createColorChipBackground(color, selected, false));
				chip.setClickable(true);
				chip.setFocusable(isTvDevice);
				chip.setFocusableInTouchMode(false);

				chip.setOnFocusChangeListener(new View.OnFocusChangeListener() {
					@Override
					public void onFocusChange(View v, boolean hasFocus) {
						Object tag = chips.getTag();
						int currentSelected = tag instanceof Integer ? (Integer) tag : selectedColor;
						boolean nowSelected = (color & 0x00FFFFFF) == (currentSelected & 0x00FFFFFF);
						chip.setBackground(createColorChipBackground(color, nowSelected, hasFocus));
					}
				});

				chip.setOnClickListener(new View.OnClickListener() {
					@Override
					public void onClick(View v) {
						chips.setTag(Integer.valueOf(color));
						value.setText(colorLabel(color));
						for (int index = 0; index < chips.getChildCount(); index++) {
							View child = chips.getChildAt(index);
							if (!(child instanceof TextView)) continue;
							TextView colorChip = (TextView) child;
							Object colorTag = colorChip.getTag();
							if (!(colorTag instanceof Integer)) continue;
							int chipColor = (Integer) colorTag;
							boolean nowSelected = (chipColor & 0x00FFFFFF) == (color & 0x00FFFFFF);
							colorChip.setText(nowSelected ? "✓" : "");
							colorChip.setBackground(createColorChipBackground(chipColor, nowSelected, colorChip.hasFocus()));
						}
						if (listener != null) listener.onColorSelected(color);
					}
				});

				LinearLayout.LayoutParams chipParams =
					new LinearLayout.LayoutParams(dp(isTvDevice ? 38 : 31), dp(isTvDevice ? 38 : 31));
				chipParams.setMarginEnd(dp(isTvDevice ? 10 : 8));
				chips.addView(chip, chipParams);
			}
		}

		scroller.addView(
			chips,
			new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
		);
		root.addView(scroller);
		return root;
	}

	private Drawable createSettingsFocusBackground(
	boolean focused
	) {
		return createPlayerSettingsRowBackground(focused);
	}

	private Drawable createColorChipBackground(
	int color,
	boolean selected,
	boolean focused
	) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setShape(GradientDrawable.OVAL);
		drawable.setColor(color);

		if (focused) {
			drawable.setStroke(dp(2), Color.parseColor("#D5EA32"));
		} else if (selected) {
			drawable.setStroke(dp(2), Color.parseColor("#BBD5EA32"));
		} else {
			drawable.setStroke(dp(1), Color.parseColor("#4AFFFFFF"));
		}
		return drawable;
	}

	private Drawable createPlayerSettingsPopupBackground() {
		GradientDrawable drawable = new GradientDrawable();
		if (isTvDevice) {
			drawable.setColor(Color.parseColor("#F2141414"));
			drawable.setCornerRadius(dp(16));
			drawable.setStroke(dp(1), Color.parseColor("#22FFFFFF"));
			return drawable;
		}
		
		drawable.setColor(Color.parseColor("#FF141510"));
		float r = dp(28);
		drawable.setCornerRadii(new float[] { r, r, r, r, 0f, 0f, 0f, 0f });
		return drawable;
	}

	private Drawable createPlayerSettingsRowBackground(boolean focused) {
		GradientDrawable shape = new GradientDrawable();
		
		if (isTvDevice) {
			shape.setCornerRadius(dp(11));
			if (focused) {
				shape.setColor(Color.parseColor("#242424"));
				shape.setStroke(dp(1), Color.parseColor("#D5EA32"));
			} else {
				shape.setColor(Color.TRANSPARENT);
			}
			return shape;
		}
		
		shape.setCornerRadius(dp(18));
		if (focused) {
			shape.setColor(Color.parseColor("#FF2A2D23"));
			shape.setStroke(dp(2), Color.parseColor("#D5EA32"));
		} else {
			shape.setColor(Color.parseColor("#FF20221B"));
			shape.setStroke(dp(1), Color.parseColor("#406F746A"));
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			ColorStateList rippleColor = ColorStateList.valueOf(Color.parseColor("#33FFFFFF"));
			return new RippleDrawable(rippleColor, shape, shape);
		}
		return shape;
	}

	private Drawable createPlayerSettingsIndicatorBackground(boolean selected) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setShape(GradientDrawable.OVAL);
		if (selected) {
			drawable.setColor(Color.parseColor("#D5EA32"));
		} else {
			drawable.setColor(Color.TRANSPARENT);
			drawable.setStroke(dp(1), Color.parseColor("#8A959B90"));
		}
		return drawable;
	}

	private Drawable createPlayerSettingsValueChipBackground() {
		GradientDrawable drawable = new GradientDrawable();
		if (isTvDevice) {
			drawable.setColor(Color.parseColor("#2A2A2A"));
			drawable.setCornerRadius(dp(12));
			return drawable;
		}
		drawable.setColor(Color.parseColor("#FF34382C"));
		drawable.setCornerRadius(dp(16));
		drawable.setStroke(dp(1), Color.parseColor("#406F746A"));
		return drawable;
	}

	private Drawable createPlayerSettingsHeaderBackground(boolean focused) {
		GradientDrawable drawable = new GradientDrawable();
		if (isTvDevice) {
			drawable.setCornerRadius(dp(10));
			if (focused) {
				drawable.setColor(Color.parseColor("#242424"));
				drawable.setStroke(dp(1), Color.parseColor("#D5EA32"));
			} else {
				drawable.setColor(Color.TRANSPARENT);
			}
			return drawable;
		}
		drawable.setCornerRadius(dp(23));
		if (focused) {
			drawable.setColor(Color.parseColor("#FF2A2D23"));
			drawable.setStroke(dp(2), Color.parseColor("#D5EA32"));
		} else {
			drawable.setColor(Color.parseColor("#0020221B"));
		}
		return drawable;
	}

	private boolean isLightColor(int color) {
		double luminance =
		(0.299 * Color.red(color))
		+
		(0.587 * Color.green(color))
		+
		(0.114 * Color.blue(color));

		return luminance > 170.0;
	}

	private String colorLabel(int color) {
		return String.format(
			Locale.US,
			"#%06X",
			(0xFFFFFF & color)
		);
	}

	private String formatPlaybackSpeed(double speed) {
		double value = Math.max(
			0.25,
			Math.min(2.0, speed)
		);

		if (Math.abs(value - 1.0) < 0.001) {
			return "1.0×";
		}

		String formatted =
		String.format(
			Locale.US,
			"%.2f",
			value
		);

		while (
		formatted.contains(".")
		&& formatted.endsWith("0")
		) {
			formatted =
			formatted.substring(
				0,
				formatted.length() - 1
			);
		}

		if (formatted.endsWith(".")) {
			formatted += "0";
		}

		return formatted + "×";
	}

	private String getSubtitleFontLabel() {
		if ("sans_medium".equals(subtitleFontKey)) {
			return "Sans Medium";
		}

		if ("sans_bold".equals(subtitleFontKey)) {
			return "Sans Bold";
		}

		if ("sans_condensed".equals(subtitleFontKey)) {
			return "Sans Condensed";
		}

		if ("serif".equals(subtitleFontKey)) {
			return "Serif";
		}

		if ("mono".equals(subtitleFontKey)) {
			return "Monospace";
		}

		return "Sans";
	}

	private String getSubtitleEdgeTypeLabel() {
		switch (subtitleEdgeType) {
			case androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE:
				return "None";

			case androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW:
				return "Drop shadow";

			case androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_RAISED:
				return "Raised";

			case androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_DEPRESSED:
				return "Depressed";

			case androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE:
			default:
				return "Outline";
		}
	}

	private void loadSubtitleAppearancePreferences() {
		SharedPreferences prefs =
		getSharedPreferences(
			PLAYER_SETTINGS_PREFS,
			MODE_PRIVATE
		);

		subtitleStyleCustomized =
		prefs.getBoolean(
			PREF_SUBTITLE_CUSTOM,
			false
		);

		subtitleTextColor =
		prefs.getInt(
			PREF_SUBTITLE_TEXT_COLOR,
			Color.WHITE
		);

		subtitleBackgroundColor =
		prefs.getInt(
			PREF_SUBTITLE_BACKGROUND_COLOR,
			Color.BLACK
		);

		subtitleBackgroundOpacity =
		Math.max(
			0,
			Math.min(
				100,
				prefs.getInt(
					PREF_SUBTITLE_BACKGROUND_OPACITY,
					0
				)
			)
		);

		subtitleEdgeColor =
		prefs.getInt(
			PREF_SUBTITLE_EDGE_COLOR,
			Color.BLACK
		);

		subtitleEdgeType =
		prefs.getInt(
			PREF_SUBTITLE_EDGE_TYPE,
			androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE
		);

		subtitleFontKey =
		prefs.getString(
			PREF_SUBTITLE_FONT,
			"sans"
		);

		if (
		subtitleFontKey == null
		|| subtitleFontKey.trim().isEmpty()
		) {
			subtitleFontKey = "sans";
		}

		subtitleTextScalePercent =
		Math.max(
			70,
			Math.min(
				180,
				prefs.getInt(
					PREF_SUBTITLE_TEXT_SCALE,
					100
				)
			)
		);

		subtitlePositionPercent =
		Math.max(
			0,
			Math.min(
				100,
				prefs.getInt(
					PREF_SUBTITLE_POSITION,
					20
				)
			)
		);
	}

	private void saveSubtitleAppearancePreferences() {
		getSharedPreferences(
			PLAYER_SETTINGS_PREFS,
			MODE_PRIVATE
		)
		.edit()
		.putBoolean(
			PREF_SUBTITLE_CUSTOM,
			subtitleStyleCustomized
		)
		.putInt(
			PREF_SUBTITLE_TEXT_COLOR,
			subtitleTextColor
		)
		.putInt(
			PREF_SUBTITLE_BACKGROUND_COLOR,
			subtitleBackgroundColor
		)
		.putInt(
			PREF_SUBTITLE_BACKGROUND_OPACITY,
			subtitleBackgroundOpacity
		)
		.putInt(
			PREF_SUBTITLE_EDGE_COLOR,
			subtitleEdgeColor
		)
		.putInt(
			PREF_SUBTITLE_EDGE_TYPE,
			subtitleEdgeType
		)
		.putString(
			PREF_SUBTITLE_FONT,
			subtitleFontKey
		)
		.putInt(
			PREF_SUBTITLE_TEXT_SCALE,
			subtitleTextScalePercent
		)
		.putInt(
			PREF_SUBTITLE_POSITION,
			subtitlePositionPercent
		)
		.apply();
	}

	private void applySubtitleAppearanceToPlayer() {
		if (mediaPlayer == null) return;

		mediaPlayer.applySubtitleAppearance(
			subtitleStyleCustomized,
			subtitleTextColor,
			subtitleBackgroundColor,
			subtitleBackgroundOpacity,
			subtitleEdgeColor,
			subtitleEdgeType,
			subtitleFontKey,
			subtitleTextScalePercent,
			subtitlePositionPercent
		);
	}

	private void resetSubtitleAppearance() {
		subtitleStyleCustomized = false;
		subtitleTextColor = Color.WHITE;
		subtitleBackgroundColor = Color.BLACK;
		subtitleBackgroundOpacity = 0;
		subtitleEdgeColor = Color.BLACK;
		subtitleEdgeType =
		androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE;
		subtitleFontKey = "sans";
		subtitleTextScalePercent = 100;
		subtitlePositionPercent = 20;

		saveSubtitleAppearancePreferences();
		applySubtitleAppearanceToPlayer();
	}

private View createSettingsRow(
	String title,
	String subtitle,
	String value,
	boolean selected,
	boolean drillDown,
	View.OnClickListener listener
	) {
		final LinearLayout row = new LinearLayout(this);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(isTvDevice ? 10 : 16), dp(isTvDevice ? 4 : 9), dp(isTvDevice ? 9 : 14), dp(isTvDevice ? 4 : 9));
		row.setMinimumHeight(dp(isTvDevice ? 60 : 62));
		row.setBackground(createPlayerSettingsRowBackground(false));
		row.setSelected(selected);

		final boolean showIndicator =
			selected
			|| (!drillDown && (value == null || value.trim().isEmpty()));

		if (showIndicator) {
			final PlayerSettingsCheckView indicator = new PlayerSettingsCheckView(this);
			indicator.setChecked(selected);
			indicator.setBackground(createPlayerSettingsIndicatorBackground(selected));
			LinearLayout.LayoutParams indicatorParams =
				new LinearLayout.LayoutParams(dp(isTvDevice ? 23 : 21), dp(isTvDevice ? 23 : 21));
			indicatorParams.rightMargin = dp(11);
			row.addView(indicator, indicatorParams);
		}

		final LinearLayout textBox = new LinearLayout(this);
		textBox.setOrientation(LinearLayout.VERTICAL);
		textBox.setGravity(Gravity.CENTER_VERTICAL);

		final TextView titleView = new TextView(this);
		titleView.setText(title != null ? title : "");
		titleView.setTextColor(selected ? Color.parseColor("#D5EA32") : Color.parseColor("#FFF8F6"));
		titleView.setTextSize(isTvDevice ? 17f : 15.5f);
		titleView.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
		titleView.setSingleLine(true);
		titleView.setEllipsize(TextUtils.TruncateAt.END);
		textBox.addView(
			titleView,
			new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
			)
		);

		if (subtitle != null && !subtitle.trim().isEmpty()) {
			TextView subtitleView = new TextView(this);
			subtitleView.setText(subtitle.trim());
			subtitleView.setTextColor(Color.parseColor("#959B90"));
			subtitleView.setTextSize(isTvDevice ? 13f : 12f);
			subtitleView.setSingleLine(true);
			subtitleView.setEllipsize(TextUtils.TruncateAt.END);
			subtitleView.setPadding(0, dp(2), 0, 0);
			textBox.addView(subtitleView);
		}

		LinearLayout.LayoutParams textParams =
			new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
		textParams.rightMargin = dp(8);
		row.addView(textBox, textParams);

		if (value != null && !value.trim().isEmpty()) {
			TextView valueView = new TextView(this);
			valueView.setText(value.trim());
			valueView.setGravity(Gravity.CENTER);
			valueView.setSingleLine(true);
			valueView.setTextSize(isTvDevice ? 11.5f : 10.5f);
			valueView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
			valueView.setTextColor(selected ? Color.parseColor("#D5EA32") : Color.parseColor("#C7CBC1"));
			valueView.setPadding(dp(10), 0, dp(10), 0);
			valueView.setBackground(createPlayerSettingsValueChipBackground());
			LinearLayout.LayoutParams valueParams =
				new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(isTvDevice ? 30 : 28));
			valueParams.rightMargin = drillDown ? dp(5) : 0;
			row.addView(valueView, valueParams);
		}

		if (drillDown) {
			TextView chevron = new TextView(this);
			chevron.setText("›");
			chevron.setTextColor(Color.parseColor("#7F847F"));
			chevron.setTextSize(isTvDevice ? 22f : 20f);
			chevron.setGravity(Gravity.CENTER);
			row.addView(
				chevron,
				new LinearLayout.LayoutParams(dp(20), dp(isTvDevice ? 32 : 28))
			);
		}

		if (listener != null) {
			row.setOnClickListener(listener);
			row.setClickable(true);
			row.setEnabled(true);
		} else {
			row.setClickable(false);
			row.setEnabled(true);
		}

		row.setFocusable(isTvDevice && listener != null);
		row.setFocusableInTouchMode(false);

		if (isTvDevice) {
			row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
				@Override
				public void onFocusChange(View v, boolean hasFocus) {
					row.animate().cancel();
					row.setScaleX(1f);
					row.setScaleY(1f);
					row.setBackground(createPlayerSettingsRowBackground(hasFocus));
				}
			});
		}

		LinearLayout.LayoutParams params =
			new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.WRAP_CONTENT
			);
		params.topMargin = dp(isTvDevice ? 2 : 6);
		row.setLayoutParams(params);

		return row;
	}

	private void addPanelSectionTitle(
	LinearLayout parent,
	String text
	) {
		if (parent == null) return;

		TextView title = new TextView(this);
		title.setText(text != null ? text.toUpperCase(Locale.US) : "");
		title.setTextColor(Color.parseColor("#D5EA32"));
		title.setTextSize(isTvDevice ? 11.5f : 10f);
		title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			title.setLetterSpacing(0.07f);
		}
		title.setPadding(dp(12), dp(isTvDevice ? 18 : 16), dp(12), dp(7));
		parent.addView(title);
	}

	private void addPanelInfoText(
	LinearLayout parent,
	String text
	) {
		if (parent == null) return;
		TextView note = new TextView(this);
		note.setText(text != null ? text : "");
		note.setTextColor(Color.parseColor("#959B90"));
		note.setTextSize(isTvDevice ? 13f : 11.5f);
		note.setLineSpacing(0f, 1.10f);
		note.setPadding(dp(10), dp(7), dp(10), dp(13));
		parent.addView(note);
	}

	private void preparePanelHeaderFocusable(final View view) {
		if (view == null) return;
		view.setFocusable(true);
		view.setFocusableInTouchMode(false);
		view.setClickable(true);
		view.setScaleX(1f);
		view.setScaleY(1f);
		view.setBackground(createPlayerSettingsHeaderBackground(false));
		view.setOnFocusChangeListener(new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(View v, boolean hasFocus) {
				v.animate().cancel();
				v.setScaleX(1f);
				v.setScaleY(1f);
				v.setBackground(createPlayerSettingsHeaderBackground(hasFocus));
			}
		});
	}

	private void requestFirstPlayerPanelFocus(final PlayerSettingsPanelUi ui) {
		if (!isTvDevice || ui == null || ui.options == null) return;

		ui.options.postDelayed(
		new Runnable() {
			@Override
			public void run() {
				if (
					ui.dialog == null
					|| !ui.dialog.isShowing()
					|| ui.options == null
				) {
					return;
				}

				View first =
				findFirstFocusablePlayerSettingsView(
					ui.options
				);

				if (first != null) {
					first.requestFocus();

					if (ui.scroll != null) {
						ui.scroll.scrollTo(0, 0);
					}

					return;
				}

				if (
					ui.back != null
					&& ui.back.getVisibility()
					== View.VISIBLE
				) {
					ui.back.requestFocus();

				} else if (ui.close != null) {
					ui.close.requestFocus();
				}
			}
		},
		70L
		);
	}

	private View findFirstFocusablePlayerSettingsView(View view) {
		if (
			view == null
			|| view.getVisibility() != View.VISIBLE
			|| !view.isEnabled()
		) {
			return null;
		}

		if (view.isFocusable()) {
			return view;
		}

		if (view instanceof ViewGroup) {
			ViewGroup group = (ViewGroup) view;

			for (
				int i = 0;
				i < group.getChildCount();
				i++
			) {
				View found =
				findFirstFocusablePlayerSettingsView(
					group.getChildAt(i)
				);

				if (found != null) {
					return found;
				}
			}
		}

		return null;
	}

	private String getCurrentQualityDisplayValue() {
		if (youtubePlayback) return getYouTubeQualityLabel();
		if (externalPlayback) return "Original";
		if (offlinePlayback) {
			String q = !sourceQuality.trim().isEmpty()
			? sourceQuality
			: selectedQuality;
			return displayQualityLabel(q);
		}
		return autoQualitySelected
		? "Auto"
		: displayQualityLabel(selectedQuality);
	}

	private String getCurrentAudioDisplayValue() {
		if (binding != null && binding.audioValue != null) {
			CharSequence value = binding.audioValue.getText();
			if (value != null && !value.toString().trim().isEmpty()) {
				return value.toString().trim();
			}
		}
		return "Default";
	}

	private String getCurrentSubtitleDisplayValue() {
		if (binding != null && binding.subtitleValue != null) {
			CharSequence value = binding.subtitleValue.getText();
			if (value != null && !value.toString().trim().isEmpty()) {
				return value.toString().trim();
			}
		}
		return "Off";
	}

	private String getCurrentSpeedDisplayValue() {
		if (mediaPlayer == null) return "1.0×";
		return formatPlaybackSpeed(
			mediaPlayer.getPlaybackSpeed()
		);
	}

	private String getResizeModeLabel(int mode) {
		switch (mode) {
			case 0:
				return "Full screen";
			case 1:
				return "Fit screen";
			case 2:
				return "Stretch";
			case 3:
				return "Fit width";
			case 4:
			default:
				return "Fit height";
		}
	}

	private int dp(int value) {
		return Math.round(
		value *
		getResources()
		.getDisplayMetrics()
		.density
		);
	}

	private void empty4() {
	}

	
	
	public void _otherHelper() {
	}
	
	private String getDisplayName(
	Uri uri
	) {
		
		String result = null;
		
		
		android.database.Cursor cursor =
		getContentResolver()
		.query(
		uri,
		null,
		null,
		null,
		null
		);
		
		
		if (cursor != null) {
			
			try {
				
				int index =
				cursor.getColumnIndex(
				android.provider
				.OpenableColumns
				.DISPLAY_NAME
				);
				
				
				if (
				index >= 0 &&
				cursor.moveToFirst()
				) {
					
					result =
					cursor.getString(index);
				}
				
			} finally {
				
				cursor.close();
			}
		}
		
		
		if (result == null) {
			
			result =
			uri.getLastPathSegment();
		}
		
		
		return result != null
		? result
		: "subtitle";
	}
	
	
	private String getExtension(
	String fileName
	) {
		
		if (fileName == null) {
			return ".srt";
		}
		
		int dot =
		fileName.lastIndexOf('.');
		
		if (
		dot < 0 ||
		dot ==
		fileName.length() - 1
		) {
			
			return ".srt";
		}
		
		return fileName.substring(dot);
	}
	
	
	private String getFileNameFromPath(
	String path
	) {
		
		if (
		path == null ||
		path.isEmpty()
		) {
			
			return "External subtitle";
		}
		
		return new File(path)
		.getName();
		
	}
	
	
	private void scheduleAutoSubtitleCheck() {
		if (playerHandler == null) return;
		playerHandler.removeCallbacks(autoSubtitleCheckRunnable);
		playerHandler.postDelayed(autoSubtitleCheckRunnable, 650L);
	}

	private void maybeAutoDownloadSubtitle() {
		if (
			playerClosing
			|| offlineLanPlayback
			|| mediaPlayer == null
			|| mediaPlayer.getPlayer() == null
		) {
			return;
		}

		if (!StreamixSettings.isOnlineSubtitlesEnabled(this)) {
			return;
		}

		if (hasManualOnlineSubtitleForCurrentMedia()) {
			return;
		}

		/*
		 * Older/direct PlayerActivity callers may provide only TMDB identity.
		 * Resolve IMDb first, then this method is scheduled again automatically.
		 */
		if (localImdbId == null || localImdbId.isEmpty()) {
			if (tmdbId > 0L && tmdbId <= Integer.MAX_VALUE) {
				ensureCurrentImdbIdentity();
			}
			return;
		}

		String mode = StreamixSettings.getAutoSubtitleMode(this);
		if (StreamixSettings.AUTO_SUBTITLE_OFF.equals(mode)) return;

		String preferredName = StreamixSettings.getSubtitleLanguage(this);
		String preferredCode = StreamixSettings.subtitleLanguageCode(preferredName);
		if (preferredCode.isEmpty()) return;

		boolean hasAnySubtitle = hasAnyUsableSubtitleTrack();
		boolean hasPreferred = hasSubtitleLanguage(preferredCode);

		if (
			StreamixSettings.AUTO_SUBTITLE_IF_NONE.equals(mode)
			&& hasAnySubtitle
		) {
			return;
		}

		if (
			StreamixSettings.AUTO_SUBTITLE_IF_PREFERRED_MISSING.equals(mode)
			&& hasPreferred
		) {
			return;
		}

		String secondaryCode = StreamixSettings.subtitleLanguageCode(
			StreamixSettings.getSubtitleSecondary(this)
		);
		if (preferredCode.equals(secondaryCode)) secondaryCode = "";

		final String attemptKey = buildAutoSubtitleAttemptKey(
			mode,
			preferredCode,
			secondaryCode
		);

		if (attemptKey.equals(autoSubtitleAttemptKey)) return;
		if (autoSubtitleDownloadRunning) return;

		autoSubtitleAttemptKey = attemptKey;
		autoSubtitleDownloadRunning = true;

		requestAutomaticSubtitle(
			attemptKey,
			preferredCode,
			secondaryCode,
			true
		);
	}

	private void requestAutomaticSubtitle(
		final String attemptKey,
		final String languageCode,
		final String secondaryCode,
		final boolean allowSecondaryFallback
	) {
		OpenSubtitlesClient.SearchRequest request =
		new OpenSubtitlesClient.SearchRequest(
			localImdbId,
			tmdbId,
			episodeTmdbId,
			seriesMode,
			seasonNumber,
			episodeNumber,
			videoTitle,
			releaseYear,
			languageCode
		);

		OpenSubtitlesClient.downloadBest(
			this,
			request,
			new OpenSubtitlesClient.Callback() {
				@Override
				public void onSuccess(
				OpenSubtitlesClient.DownloadedSubtitle subtitle
				) {
					if (!isAutoSubtitleAttemptCurrent(attemptKey)) {
						autoSubtitleDownloadRunning = false;
						autoSubtitleAttemptKey = "";
						scheduleAutoSubtitleCheck();
						return;
					}

					autoSubtitleDownloadRunning = false;

					if (hasManualOnlineSubtitleForCurrentMedia()) {
						return;
					}

					if (
						subtitle == null
						|| subtitle.file == null
						|| !subtitle.file.isFile()
						|| mediaPlayer == null
					) {
						return;
					}

					String label =
					StreamixSettings.subtitleLanguageLabel(subtitle.languageCode)
					+ " • OpenSubtitles";

					mediaPlayer.addSubtitle(
						subtitle.file.getAbsolutePath(),
						label,
						subtitle.languageCode
					);

					if (binding != null && binding.subtitleValue != null) {
						binding.subtitleValue.setText(
							StreamixSettings.subtitleLanguageLabel(subtitle.languageCode)
						);
					}

					Log.d(
						TAG,
						"AUTO_SUBTITLE_READY language="
						+ subtitle.languageCode
						+ " file="
						+ subtitle.file.getName()
					);
				}

				@Override
				public void onNotFound() {
					if (!isAutoSubtitleAttemptCurrent(attemptKey)) {
						autoSubtitleDownloadRunning = false;
						autoSubtitleAttemptKey = "";
						scheduleAutoSubtitleCheck();
						return;
					}

					if (
						allowSecondaryFallback
						&& secondaryCode != null
						&& !secondaryCode.isEmpty()
						&& !secondaryCode.equals(languageCode)
						&& !hasSubtitleLanguage(secondaryCode)
					) {
						requestAutomaticSubtitle(
							attemptKey,
							secondaryCode,
							"",
							false
						);
						return;
					}

					autoSubtitleDownloadRunning = false;
					Log.d(TAG, "AUTO_SUBTITLE_NOT_FOUND language=" + languageCode);
				}

				@Override
				public void onError(String message, boolean configurationError) {
					if (!isAutoSubtitleAttemptCurrent(attemptKey)) {
						autoSubtitleDownloadRunning = false;
						autoSubtitleAttemptKey = "";
						scheduleAutoSubtitleCheck();
						return;
					}

					autoSubtitleDownloadRunning = false;

					if (configurationError) {
						showAutoSubtitleConfigurationWarning(message);
					} else {
						Log.w(TAG, "AUTO_SUBTITLE_FAILED " + message);
					}
				}
			}
		);
	}

	private boolean hasAnyUsableSubtitleTrack() {
		if (mediaPlayer == null) return false;
		for (StreamixMedia3Player.TrackInfo track : mediaPlayer.getSubtitleTracks()) {
			if (track != null && track.supported) return true;
		}
		return false;
	}

	private boolean hasSubtitleLanguage(String wantedCode) {
		String wanted = StreamixSettings.subtitleLanguageCode(wantedCode);
		if (wanted.isEmpty() || mediaPlayer == null) return false;

		String wantedLabel = StreamixSettings.subtitleLanguageLabel(wanted)
			.toLowerCase(Locale.US);

		for (StreamixMedia3Player.TrackInfo track : mediaPlayer.getSubtitleTracks()) {
			if (track == null || !track.supported) continue;

			String trackCode = StreamixSettings.subtitleLanguageCode(track.language);
			if (wanted.equals(trackCode)) return true;

			String title = track.title != null
				? track.title.trim().toLowerCase(Locale.US)
				: "";

			if (
				!title.isEmpty()
				&& (
					title.equals(wanted)
					|| title.contains(wantedLabel)
					|| title.startsWith(wanted + " ")
					|| title.startsWith(wanted + "-")
				)
			) {
				return true;
			}
		}

		return false;
	}

	private String buildAutoSubtitleAttemptKey(
		String mode,
		String preferredCode,
		String secondaryCode
	) {
		String identity;

		if (seriesMode) {
			identity = "tv:"
				+ tmdbId
				+ ":"
				+ seasonNumber
				+ ":"
				+ episodeNumber
				+ ":"
				+ episodeTmdbId;
		} else if (tmdbId > 0L) {
			identity = "movie:" + tmdbId;
		} else if (localImdbId != null && !localImdbId.isEmpty()) {
			identity = "imdb:" + localImdbId;
		} else {
			identity = "title:"
				+ (videoTitle != null ? videoTitle.trim().toLowerCase(Locale.US) : "")
				+ ":"
				+ releaseYear;
		}

		return identity
			+ ":"
			+ mode
			+ ":"
			+ preferredCode
			+ ":"
			+ secondaryCode;
	}

	private boolean isAutoSubtitleAttemptCurrent(String attemptKey) {
		if (attemptKey == null || attemptKey.isEmpty()) return false;

		String mode = StreamixSettings.getAutoSubtitleMode(this);
		String primary = StreamixSettings.subtitleLanguageCode(
			StreamixSettings.getSubtitleLanguage(this)
		);
		String secondary = StreamixSettings.subtitleLanguageCode(
			StreamixSettings.getSubtitleSecondary(this)
		);
		if (primary.equals(secondary)) secondary = "";

		return attemptKey.equals(
			buildAutoSubtitleAttemptKey(mode, primary, secondary)
		);
	}

	private void showAutoSubtitleConfigurationWarning(String message) {
		if (autoSubtitleConfigurationWarningShown) {
			Log.w(TAG, "AUTO_SUBTITLE_CONFIGURATION " + message);
			return;
		}

		autoSubtitleConfigurationWarningShown = true;
		Toast.makeText(
			this,
			message != null && !message.trim().isEmpty()
				? message
				: "Automatic subtitles need attention in Streamix Settings.",
			Toast.LENGTH_LONG
		).show();
	}

	public void _showQuality() {
	}
	private void showQualityDialog() {
		showPlayerSettingsPanel(
			PlayerSettingsPage.QUALITY,
			binding != null ? binding.qualityButton : null
		);
	}
	
	public void _showCast() {
	}
	private void showCastDialog() {
		showPlayerSettingsPanel(
			PlayerSettingsPage.CAST,
			binding != null ? binding.castButton : null
		);
	}
	
	
	
	// ============================================================
	// TV SERIES PLAYER CONTROLS
	// ============================================================
	
	private void configureSeriesControls() {
		
		if (offlinePlayback) {
			binding.previousEpisodeButton
			.setVisibility(
			View.GONE
			);
			
			binding.nextEpisodeButton
			.setVisibility(
			View.GONE
			);
			
			binding.seriesButton
			.setVisibility(
			View.GONE
			);
			
			return;
		}
		
		int visibility =
		seriesMode
		? View.VISIBLE
		: View.GONE;
		
		binding.previousEpisodeButton
		.setVisibility(
		visibility
		);
		
		binding.nextEpisodeButton
		.setVisibility(
		visibility
		);
		
		binding.seriesButton
		.setVisibility(
		visibility
		);
		
		updateSeriesControls();
	}
	
	
	private void loadCurrentSeasonForPlayer() {
		
		if (
		offlinePlayback ||
		!seriesMode ||
		tmdbApi == null ||
		tmdbId <= 0 ||
		tmdbId > Integer.MAX_VALUE ||
		seasonEpisodesLoading
		) {
			return;
		}
		
		seasonEpisodesLoading =
		true;
		
		updateSeriesControls();
		
		tmdbApi.getTvSeason(
		(int) tmdbId,
		seasonNumber,
		new TmdbApiClient.Callback<SeasonDetails>() {
			
			@Override
			public void onSuccess(
			SeasonDetails result
			) {
				
				if (
				isFinishing() ||
				(
				Build.VERSION.SDK_INT >= 17 &&
				isDestroyed()
				)
				) {
					return;
				}
				
				seasonEpisodesLoading =
				false;
				
				currentSeasonDetails =
				result;
				
				if (
				result != null &&
				result.name != null &&
				!result.name.trim().isEmpty()
				) {
					seasonName =
					result.name.trim();
				}
				
				updateSeriesControls();
			}
			
			@Override
			public void onError(
			String error
			) {
				
				seasonEpisodesLoading =
				false;
				
				updateSeriesControls();
				
				Log.e(
				TAG,
				"Unable to load current season: " +
				error
				);
			}
		}
		);
	}
	
	
	private void updateSeriesControls() {
		
		if (
		binding == null ||
		!seriesMode
		) {
			return;
		}
		
		binding.seriesValue.setText(
		"S" +
		seasonNumber +
		" E" +
		episodeNumber
		);
		
		int currentIndex =
		findCurrentEpisodeIndex();
		
		boolean canPrevious =
		!seasonEpisodesLoading &&
		!episodeSwitchRunning &&
		currentIndex > 0;
		
		boolean canNext =
		!seasonEpisodesLoading &&
		!episodeSwitchRunning &&
		currentSeasonDetails != null &&
		currentSeasonDetails.episodes != null &&
		currentIndex >= 0 &&
		currentIndex <
		currentSeasonDetails.episodes.size() - 1;
		
		setEpisodeButtonEnabled(
		binding.previousEpisodeButton,
		canPrevious
		);
		
		setEpisodeButtonEnabled(
		binding.nextEpisodeButton,
		canNext
		);
		
		boolean menuEnabled =
		!seasonEpisodesLoading &&
		!episodeSwitchRunning &&
		currentSeasonDetails != null &&
		currentSeasonDetails.episodes != null &&
		!currentSeasonDetails.episodes.isEmpty();
		
		binding.seriesButton.setEnabled(
		menuEnabled
		);
		
		binding.seriesButton.setAlpha(
		menuEnabled
		? 1f
		: 0.55f
		);
	}
	
	
	private void setEpisodeButtonEnabled(
	ImageView button,
	boolean enabled
	) {
		
		if (button == null) {
			return;
		}
		
		button.setEnabled(
		enabled
		);
		
		button.setAlpha(
		enabled
		? 1f
		: 0.35f
		);
	}
	
	
	private int findCurrentEpisodeIndex() {
		
		if (
		currentSeasonDetails == null ||
		currentSeasonDetails.episodes == null
		) {
			return -1;
		}
		
		for (
		int i = 0;
		i < currentSeasonDetails.episodes.size();
		i++
		) {
			
			Episode episode =
			currentSeasonDetails.episodes.get(i);
			
			if (episode == null) {
				continue;
			}
			
			if (
			episodeTmdbId > 0 &&
			episode.id == episodeTmdbId
			) {
				return i;
			}
			
			if (
			episode.seasonNumber == seasonNumber &&
			episode.episodeNumber == episodeNumber
			) {
				return i;
			}
		}
		
		return -1;
	}
	
	
	private void playAdjacentEpisode(
	int direction
	) {
		
		if (
		offlinePlayback ||
		!seriesMode ||
		episodeSwitchRunning ||
		streamRequestRunning ||
		switchRequestRunning
		) {
			return;
		}
		
		if (
		currentSeasonDetails == null ||
		currentSeasonDetails.episodes == null
		) {
			
			loadCurrentSeasonForPlayer();
			return;
		}
		
		int currentIndex =
		findCurrentEpisodeIndex();
		
		if (currentIndex < 0) {
			return;
		}
		
		int targetIndex =
		currentIndex +
		direction;
		
		if (
		targetIndex < 0 ||
		targetIndex >=
		currentSeasonDetails.episodes.size()
		) {
			return;
		}
		
		Episode target =
		currentSeasonDetails.episodes.get(
		targetIndex
		);
		
		switchToEpisode(
		target
		);
	}
	
	
	private void showEpisodeMenu() {
		if (offlinePlayback || !seriesMode) {
			return;
		}

		if (
		currentSeasonDetails == null
		|| currentSeasonDetails.episodes == null
		|| currentSeasonDetails.episodes.isEmpty()
		) {
			loadCurrentSeasonForPlayer();
			Toast.makeText(
			this,
			"Loading episodes…",
			Toast.LENGTH_SHORT
			).show();
			return;
		}

		showPlayerSettingsPanel(
			PlayerSettingsPage.EPISODES,
			binding != null ? binding.seriesButton : null
		);
	}
	
	
	private void switchToEpisode(
	Episode target
	) {
		if (localStreamingPlayback) {
			switchToEpisodeLocally(
			target
			);
			return;
		}
		
		if (
		offlinePlayback
		|| externalPlayback
		|| target == null
		|| episodeSwitchRunning
		|| streamRequestRunning
		|| switchRequestRunning
		) {
			return;
		}

		/*
		 * Current UI only navigates inside the loaded season.
		 * Cross-season navigation can be added separately.
		 */
		if (target.seasonNumber != seasonNumber) {
			return;
		}

		initializePlaybackLeaseClient();

		if (playbackApi == null) {
			showStreamError(
			"PLAYBACK_API_UNAVAILABLE",
			"Playback service is unavailable."
			);
			return;
		}

		final JSONObject body;
		try {
			body = buildEpisodePlaybackRequestBody(target);
		} catch (Exception e) {
			showStreamError(
			"EPISODE_SWITCH_REQUEST_ERROR",
			e.getMessage() != null
			? e.getMessage()
			: "Unable to prepare the next episode."
			);
			return;
		}

		savePlaybackProgressNow(false);

		episodeSwitchRunning = true;
		updateSeriesControls();

		/*
		 * Stop scheduling heartbeats for the old lease while /start
		 * performs the same-session episode transition. If /start fails,
		 * the old heartbeat loop is resumed below.
		 */
		playbackLeaseHandler.removeCallbacks(
		playbackHeartbeatRunnable
		);

		if (mediaPlayer != null) {
			mediaPlayer.pause();
			updatePlayPauseButton();
		}

		setPlaybackStatus(
		"Opening S"
		+ target.seasonNumber
		+ " E"
		+ target.episodeNumber
		+ "…",
		true
		);

		/*
		 * Backend contract:
		 *
		 * POST /api/v1/playback/start
		 *
		 * Reuse playbackSessionId and send the NEW exact episode identity.
		 *
		 * Do NOT use playback/{leaseId}/switch here. That endpoint is
		 * source/quality-only and is what caused VALIDATION_ERROR.
		 */
		playbackApi.startPlayback(
		body,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				/*
				 * Commit episode identity before Media3 receives the new
				 * MediaItem so metadata/progress now belong to the target.
				 */
				applyEpisodeForPlayback(
				target,
				false
				);

				remoteRecoveryAttempts = 0;
				pendingQualitySeekPosition = 0.0;
				restorePositionAfterQualityChange = false;
				qualitySwitchPlaybackPending = false;
				qualitySwitchSawTimelineReset = false;

				if (
				applyPlaybackLeasePayload(
				result,
				false,
				true
				)
				) {
					startPlaybackHeartbeatLoop();
				} else {
					setPlaybackStatus("", false);
				}
			}

			@Override
			public void onError(String error) {
				episodeSwitchRunning = false;
				updateSeriesControls();
				setPlaybackStatus("", false);

				Log.w(
				TAG,
				"Episode start failed: " + safeLogError(error)
				);

				/*
				 * /start did not replace the lease, so keep the existing
				 * episode alive and continue its heartbeat.
				 */
				if (
				playbackLeaseId != null
				&& !playbackLeaseId.trim().isEmpty()
				) {
					startPlaybackHeartbeatLoop();
				}

				if (mediaPlayer != null) {
					mediaPlayer.resume();
					updatePlayPauseButton();
				}

				showStreamError(
				extractMachineCode(
				error,
				"EPISODE_SWITCH_FAILED"
				),
				stripMachineCode(
				error,
				"Unable to switch episode."
				)
				);
			}
		}
		);
	}
	
	private void applyEpisodeForPlayback(Episode episode) {
		applyEpisodeForPlayback(episode, true);
	}
	
	private void applyEpisodeForPlayback(Episode episode, boolean requestPlayback) {
		if (episode == null) {
			episodeSwitchRunning = false;
			updateSeriesControls();
			return;
		}
		seasonNumber = episode.seasonNumber;
		episodeNumber = episode.episodeNumber;
		episodeTmdbId = episode.id;
		episodeTitle = episode.name != null ? episode.name : "";
		episodeAirDate = episode.airDate != null ? episode.airDate : "";
		episodeStillUrl = episode.stillUrl != null ? episode.stillUrl : "";
		seriesMode = true;
		
		availableQualityOptions.clear();
		defaultSourceId = "";
		currentSourceId = "";
		playbackUrl = "";
		playlistUrl = "";
		playbackType = "";
		sourceQuality = "";
		mimeType = "";
		fileName = "";
		engine = "";
		requestedQuality = autoQualitySelected ? "auto" : normalizeRequestedQuality(selectedQuality);
		
		binding.currentTime.setText("00:00");
		binding.totalTime.setText("00:00");
		binding.videoSeekbar.setMax(1);
		binding.videoSeekbar.setProgress(0);
		binding.videoSeekbar.setSecondaryProgress(0);
		autoSubtitleAttemptKey = "";
		onlineSubtitleSearchGeneration++;
		onlineSubtitleSearchRunning = false;
		onlineSubtitleSearchKey = "";
		onlineSubtitleSearchError = "";
		onlineSubtitleDownloadKey = "";
		selectedOnlineSubtitleResultKey = "";
		pendingManualOnlineSubtitleMediaKey = "";
		onlineSubtitleResults.clear();

		/*
		 * IMPORTANT: clear the switch lock BEFORE recomputing the episode
		 * controls. The previous order called updateSeriesControls() while this
		 * flag was still true, so Next/Previous and the Episodes menu were left
		 * disabled after a successful switch until some unrelated later refresh.
		 */
		episodeSwitchRunning = false;

		updatePlayerMetadata();
		resetProgressForCurrentMedia();
		updateSeriesControls();

		if (requestPlayback) startStreamRequest();
	}
	
	private void handleRemoteTvCommand(String command) {
		if (command == null || !isTvDevice) {
			return;
		}

		if (StreamixRemoteProtocol.COMMAND_PLAY_PAUSE.equals(command)) {
			if (networkRecoveryPending) {
				recoverPlaybackAfterNetworkInterruption(true);
			} else if (mediaPlayer != null) {
				mediaPlayer.togglePause();
			}
			updatePlayPauseButton();
			showControls();
			return;
		}

		if (StreamixRemoteProtocol.COMMAND_REWIND.equals(command)) {
			if (mediaPlayer != null) {
				mediaPlayer.seekBySeconds(-getConfiguredSeekSeconds());
			}
			showControls();
			return;
		}

		if (StreamixRemoteProtocol.COMMAND_FORWARD.equals(command)) {
			if (mediaPlayer != null) {
				mediaPlayer.seekBySeconds(getConfiguredSeekSeconds());
			}
			showControls();
			return;
		}

		if (StreamixRemoteProtocol.COMMAND_PREVIOUS_EPISODE.equals(command)) {
			playAdjacentEpisode(-1);
			return;
		}

		if (StreamixRemoteProtocol.COMMAND_NEXT_EPISODE.equals(command)) {
			playAdjacentEpisode(1);
			return;
		}

		if (StreamixRemoteProtocol.COMMAND_BACK.equals(command)) {
			closeStreamixPlayer();
			return;
		}

		if (StreamixRemoteProtocol.COMMAND_HOME.equals(command)) {
			Intent homeIntent = new Intent(this, MainActivity.class);
			homeIntent.addFlags(
			Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP
			);
			closeStreamixPlayer();
			startActivity(homeIntent);
			return;
		}

		showControls();
		StreamixRemoteManager.dispatchNavigationKey(this, command);
	}

	private void handleRemoteTvPlayRequest(StreamixRemoteMedia media) {
		if (media == null || !isTvDevice) return;
		if (media.isLocalDownload()) {
			final StreamixRemoteMedia localMedia = media;
			closeStreamixPlayer();
			new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
				@Override public void run() {
					StreamixRemoteManager.openLocalDownloadPlayback(getApplicationContext(), localMedia);
				}
			}, 180L);
			return;
		}
		final StreamixMediaRouter.Request request = buildRemoteRouterRequest(media);
		closeStreamixPlayer();
		new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
			@Override public void run() {
				StreamixMediaRouter.playLocal(getApplicationContext(), request);
			}
		}, 180L);
	}

	private StreamixMediaRouter.Request buildRemoteRouterRequest(
	StreamixRemoteMedia media
	) {
		StreamixMediaRouter.Request request =
		new StreamixMediaRouter.Request();
		request.tmdbId = media.tmdbId;
		request.mediaType = media.mediaType;
		request.title = media.title;
		request.showTitle = media.showTitle;
		request.posterUrl = media.posterUrl;
		request.backdropUrl = media.backdropUrl;
		request.releaseDate = media.releaseDate;
		request.releaseYear = media.releaseYear;
		request.seasonNumber = media.seasonNumber;
		request.episodeNumber = media.episodeNumber;
		request.episodeTmdbId = media.episodeTmdbId;
		request.episodeTitle = media.episodeTitle;
		request.stillUrl = media.stillUrl;
		request.resumeSeconds = media.resumeSeconds;
		request.imdbId = media.imdbId;
		return request;
	}

	public void _androidTV() {
	}
	private void detectTvDevice() {
		
		android.app.UiModeManager uiModeManager =
		(android.app.UiModeManager)
		getSystemService(
		Context.UI_MODE_SERVICE
		);
		
		if (uiModeManager == null) {
			isTvDevice = false;
			return;
		}
		
		isTvDevice =
		uiModeManager.getCurrentModeType()
		==
		Configuration.UI_MODE_TYPE_TELEVISION;
	}
	private void setupTvRemoteNavigation() {
		if (!isTvDevice || binding == null) {
			return;
		}
		
		View[] controls = {
			binding.backButton,
			binding.lockButton,
			binding.resizeButton,
			
			binding.rewindButton,
			binding.playPauseButton,
			binding.forwardButton,
			
			binding.speedButton,
			binding.subtitleButton,
			binding.audioButton,
			binding.qualityButton,
			binding.castButton
		};
		
		for (View control : controls) {
			if (control == null) {
				continue;
			}
			
			control.setFocusable(true);
			control.setFocusableInTouchMode(false);
			control.setClickable(true);
			
			/*
* IMPORTANT:
* No Java focus animation on TV.
*
* tv_circle_bg / tv_play_circle_bg / tv_action_bg
* already handle focused state visually.
*/			
			control.animate().cancel();
			control.setScaleX(1f);
			control.setScaleY(1f);
			control.setAlpha(1f);
		}
		
		binding.gestureSurface.setFocusable(false);
		
		createTvSeekPreviewOverlay();
		setupTvSeekbarNavigation();
		
		
		// ============================================================
		// TOP ROW
		// ============================================================
		
		binding.backButton.setNextFocusRightId(
		binding.lockButton.getId()
		);
		
		binding.lockButton.setNextFocusLeftId(
		binding.backButton.getId()
		);
		
		binding.lockButton.setNextFocusRightId(
		binding.resizeButton.getId()
		);
		
		binding.resizeButton.setNextFocusLeftId(
		binding.lockButton.getId()
		);
		
		
		// ============================================================
		// TOP -> CENTER
		// ============================================================
		
		binding.backButton.setNextFocusDownId(
		binding.rewindButton.getId()
		);
		
		binding.lockButton.setNextFocusDownId(
		binding.playPauseButton.getId()
		);
		
		binding.resizeButton.setNextFocusDownId(
		binding.forwardButton.getId()
		);
		
		
		// ============================================================
		// CENTER ROW
		// ============================================================
		
		binding.rewindButton.setNextFocusLeftId(
		binding.rewindButton.getId()
		);
		
		binding.rewindButton.setNextFocusRightId(
		binding.playPauseButton.getId()
		);
		
		binding.playPauseButton.setNextFocusLeftId(
		binding.rewindButton.getId()
		);
		
		binding.playPauseButton.setNextFocusRightId(
		binding.forwardButton.getId()
		);
		
		binding.forwardButton.setNextFocusLeftId(
		binding.playPauseButton.getId()
		);
		
		binding.forwardButton.setNextFocusRightId(
		binding.forwardButton.getId()
		);
		
		
		// ============================================================
		// CENTER -> TOP
		// ============================================================
		
		binding.rewindButton.setNextFocusUpId(
		binding.backButton.getId()
		);
		
		binding.playPauseButton.setNextFocusUpId(
		binding.lockButton.getId()
		);
		
		binding.forwardButton.setNextFocusUpId(
		binding.resizeButton.getId()
		);
		
		
		// ============================================================
		// CENTER -> ACTIONS
		//
		// This is the important TV correction.
		//
		// TV layout:
		//
		// CENTER CONTROLS
		//       ↓
		// ACTION ITEMS
		//       ↓
		// SEEKBAR
		// ============================================================
		
		binding.rewindButton.setNextFocusDownId(
		binding.speedButton.getId()
		);
		
		binding.playPauseButton.setNextFocusDownId(
		binding.audioButton.getId()
		);
		
		binding.forwardButton.setNextFocusDownId(
		binding.qualityButton.getId()
		);
		
		
		// ============================================================
		// ACTION ROW — HORIZONTAL
		// ============================================================
		
		binding.speedButton.setNextFocusLeftId(
		binding.speedButton.getId()
		);
		
		binding.speedButton.setNextFocusRightId(
		binding.subtitleButton.getId()
		);
		
		
		binding.subtitleButton.setNextFocusLeftId(
		binding.speedButton.getId()
		);
		
		binding.subtitleButton.setNextFocusRightId(
		binding.audioButton.getId()
		);
		
		
		binding.audioButton.setNextFocusLeftId(
		binding.subtitleButton.getId()
		);
		
		binding.audioButton.setNextFocusRightId(
		binding.qualityButton.getId()
		);
		
		
		binding.qualityButton.setNextFocusLeftId(
		binding.audioButton.getId()
		);
		
		binding.qualityButton.setNextFocusRightId(
		binding.castButton.getId()
		);
		
		
		binding.castButton.setNextFocusLeftId(
		binding.qualityButton.getId()
		);
		
		binding.castButton.setNextFocusRightId(
		binding.castButton.getId()
		);
		
		
		// ============================================================
		// ACTIONS -> CENTER
		// ============================================================
		
		binding.speedButton.setNextFocusUpId(
		binding.rewindButton.getId()
		);
		
		binding.subtitleButton.setNextFocusUpId(
		binding.rewindButton.getId()
		);
		
		binding.audioButton.setNextFocusUpId(
		binding.playPauseButton.getId()
		);
		
		binding.qualityButton.setNextFocusUpId(
		binding.forwardButton.getId()
		);
		
		binding.castButton.setNextFocusUpId(
		binding.forwardButton.getId()
		);
		
		
		// ============================================================
		// ACTIONS -> SEEKBAR
		// ============================================================
		
		binding.speedButton.setNextFocusDownId(
		binding.videoSeekbar.getId()
		);
		
		binding.subtitleButton.setNextFocusDownId(
		binding.videoSeekbar.getId()
		);
		
		binding.audioButton.setNextFocusDownId(
		binding.videoSeekbar.getId()
		);
		
		binding.qualityButton.setNextFocusDownId(
		binding.videoSeekbar.getId()
		);
		
		binding.castButton.setNextFocusDownId(
		binding.videoSeekbar.getId()
		);
		
		
		// ============================================================
		// INITIAL TV FOCUS
		// ============================================================
		
		binding.playPauseButton.post(new Runnable() {
			@Override
			public void run() {
				if (controlsVisible && !controlsLocked) {
					binding.playPauseButton.requestFocus();
				}
			}
		});
	}
	
	private void setupTvSeekbarNavigation() {
		binding.videoSeekbar.setFocusable(true);
		binding.videoSeekbar.setFocusableInTouchMode(false);
		binding.videoSeekbar.setClickable(true);
		
		/*
* TV layout puts actions ABOVE the seekbar.
*
* Therefore:
*
*   actions
*      ↓
*   seekbar
*
* Pressing UP from seekbar returns to the middle action.
*/		
		binding.videoSeekbar.setNextFocusUpId(
		binding.audioButton.getId()
		);
		
		/*
* Seekbar is the final bottom control.
* Do not allow DOWN to unexpectedly jump elsewhere.
*/		
		binding.videoSeekbar.setNextFocusDownId(
		binding.videoSeekbar.getId()
		);
		
		
		// No seekbar zoom/alpha animation.
		binding.videoSeekbar.setOnFocusChangeListener(
		new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(
			View v,
			boolean hasFocus
			) {
				v.animate().cancel();
				v.setScaleX(1f);
				v.setScaleY(1f);
				v.setAlpha(1f);
				
				if (hasFocus) {
					scheduleControlsAutoHide();
					
				} else if (tvScrubbing) {
					commitTvScrub();
					
				} else {
					hideTvSeekPreview();
				}
			}
		}
		);
		
		
		binding.videoSeekbar.setOnKeyListener(
		new View.OnKeyListener() {
			@Override
			public boolean onKey(
			View v,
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
				
				
				// LEFT = scrub backward
				if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
					moveTvScrub(
					false,
					event.getRepeatCount()
					);
					
					return true;
				}
				
				
				// RIGHT = scrub forward
				if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
					moveTvScrub(
					true,
					event.getRepeatCount()
					);
					
					return true;
				}
				
				
				// ENTER / OK commits current preview position.
				if (
				keyCode == KeyEvent.KEYCODE_DPAD_CENTER
				|| keyCode == KeyEvent.KEYCODE_ENTER
				|| keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
				) {
					if (tvScrubbing) {
						commitTvScrub();
						return true;
					}
				}
				
				
				// BACK cancels preview and restores original position.
				if (
				keyCode == KeyEvent.KEYCODE_BACK
				&& tvScrubbing
				) {
					cancelTvScrub();
					return true;
				}
				
				return false;
			}
		}
		);
	}
	
	private void beginTvScrubIfNeeded() {
		if (tvScrubbing || mediaPlayer == null) {
			return;
		}
		
		Double duration = mediaPlayer.getDurationSeconds();
		Double position = mediaPlayer.getPositionSeconds();
		
		if (
		duration == null
		|| duration <= 0
		|| position == null
		) {
			return;
		}
		
		tvScrubbing = true;
		userSeeking = true;
		tvScrubDuration = duration;
		tvScrubStartPosition = Math.max(
		0.0,
		Math.min(duration, position)
		);
		tvScrubTarget = tvScrubStartPosition;
		
		/*
* IMPORTANT:
*
* Do NOT pause mpv here.
* The movie keeps playing while the TV user previews a target.
* Only the UI thumb/time changes until one final seek is committed.
*/		
		playerHandler.removeCallbacks(hideControlsRunnable);
		playerHandler.removeCallbacks(tvScrubCommitRunnable);
		
		showTvScrubFeedback(
		tvScrubTarget,
		0.0
		);
	}
	
	private void moveTvScrub(
	boolean forward,
	int repeatCount
	) {
		beginTvScrubIfNeeded();
		
		if (!tvScrubbing || tvScrubDuration <= 0) {
			return;
		}
		
		double stepSeconds;
		
		/*
* Holding the D-pad accelerates without generating repeated
* network seeks. We only move the preview target here.
*/		
		if (repeatCount >= 15) {
			stepSeconds = 60.0;
		} else if (repeatCount >= 6) {
			stepSeconds = 30.0;
		} else {
			stepSeconds = 10.0;
		}
		
		tvScrubTarget += forward
		? stepSeconds
		: -stepSeconds;
		
		tvScrubTarget = Math.max(
		0.0,
		Math.min(
		tvScrubDuration,
		tvScrubTarget
		)
		);
		
		setSeekbarPositionSeconds(tvScrubTarget, tvScrubDuration);
		
		binding.currentTime.setText(
		formatTime(tvScrubTarget)
		);
		
		showTvScrubFeedback(
		tvScrubTarget,
		tvScrubTarget - tvScrubStartPosition
		);
		
		playerHandler.removeCallbacks(tvScrubCommitRunnable);
		
		/*
* If the user stops pressing the remote, commit after a short
* grace period. CENTER/ENTER or leaving the seekbar commits
* immediately.
*/		
		playerHandler.postDelayed(
		tvScrubCommitRunnable,
		1100
		);
	}
	
	private void commitTvScrub() {
		if (!tvScrubbing) {
			return;
		}
		
		playerHandler.removeCallbacks(tvScrubCommitRunnable);
		
		final double target = tvScrubTarget;
		final double duration = tvScrubDuration;
		
		tvScrubbing = false;
		
		/*
* Keep UI progress pinned briefly while mpv processes the seek,
* so an old time-pos callback cannot visually snap the thumb back.
*/		
		userSeeking = true;
		
		if (mediaPlayer != null) {
			mediaPlayer.seekToSeconds(target);
		}
		
		binding.currentTime.setText(
		formatTime(target)
		);
		
		if (duration > 0.0) {
			setSeekbarPositionSeconds(target, duration);
		}
		
		playerHandler.postDelayed(
		new Runnable() {
			@Override
			public void run() {
				userSeeking = false;
			}
		},
		350
		);
		
		hideTvSeekPreview();
		updatePlayPauseButton();
		scheduleControlsAutoHide();
	}
	
	private void cancelTvScrub() {
		if (!tvScrubbing) {
			return;
		}
		
		playerHandler.removeCallbacks(tvScrubCommitRunnable);
		
		double original = tvScrubStartPosition;
		
		tvScrubbing = false;
		userSeeking = false;
		
		if (tvScrubDuration > 0) {
			setSeekbarPositionSeconds(original, tvScrubDuration);
		}
		
		binding.currentTime.setText(
		formatTime(original)
		);
		
		hideTvSeekPreview();
		updatePlayPauseButton();
		scheduleControlsAutoHide();
	}
	
	private void createTvSeekPreviewOverlay() {
		if (
		!isTvDevice
		|| binding == null
		|| binding.controllerOverlay == null
		|| tvSeekPreviewLayer != null
		) {
			return;
		}
		
		tvSeekPreviewLayer =
		new FrameLayout(this);
		
		tvSeekPreviewLayer.setClipChildren(false);
		tvSeekPreviewLayer.setClipToPadding(false);
		tvSeekPreviewLayer.setPadding(
		dp(26),
		0,
		dp(26),
		0
		);
		tvSeekPreviewLayer.setVisibility(View.GONE);
		tvSeekPreviewLayer.setClickable(false);
		tvSeekPreviewLayer.setFocusable(false);
		
		FrameLayout.LayoutParams layerParams =
		new FrameLayout.LayoutParams(
		FrameLayout.LayoutParams.MATCH_PARENT,
		dp(74),
		Gravity.BOTTOM
		);
		
		/*
* In smpv.xml the seekbar is inside the 150dp bottom panel.
* This places the preview card just above the timeline without
* requiring any Sketchware XML changes.
*/		
		layerParams.bottomMargin = dp(126);
		
		tvSeekPreviewCard =
		new LinearLayout(this);
		
		tvSeekPreviewCard.setOrientation(
		LinearLayout.VERTICAL
		);
		tvSeekPreviewCard.setGravity(
		Gravity.CENTER
		);
		tvSeekPreviewCard.setPadding(
		dp(16),
		dp(9),
		dp(16),
		dp(9)
		);
		tvSeekPreviewCard.setClickable(false);
		tvSeekPreviewCard.setFocusable(false);
		
		GradientDrawable cardBackground =
		new GradientDrawable();
		
		cardBackground.setColor(
		Color.parseColor("#EE171719")
		);
		cardBackground.setCornerRadius(
		dp(14)
		);
		cardBackground.setStroke(
		dp(1),
		Color.parseColor("#66FFC107")
		);
		
		tvSeekPreviewCard.setBackground(
		cardBackground
		);
		
		tvSeekPreviewTime =
		new TextView(this);
		
		tvSeekPreviewTime.setText(
		"00:00"
		);
		tvSeekPreviewTime.setTextColor(
		Color.WHITE
		);
		tvSeekPreviewTime.setTextSize(
		16f
		);
		tvSeekPreviewTime.setTypeface(
		android.graphics.Typeface.DEFAULT,
		android.graphics.Typeface.BOLD
		);
		tvSeekPreviewTime.setGravity(
		Gravity.CENTER
		);
		
		tvSeekPreviewDelta =
		new TextView(this);
		
		tvSeekPreviewDelta.setText(
		"+00:00"
		);
		tvSeekPreviewDelta.setTextColor(
		Color.parseColor("#FFC107")
		);
		tvSeekPreviewDelta.setTextSize(
		10.5f
		);
		tvSeekPreviewDelta.setGravity(
		Gravity.CENTER
		);
		tvSeekPreviewDelta.setPadding(
		0,
		dp(2),
		0,
		0
		);
		
		tvSeekPreviewCard.addView(
		tvSeekPreviewTime,
		new LinearLayout.LayoutParams(
		LinearLayout.LayoutParams.WRAP_CONTENT,
		LinearLayout.LayoutParams.WRAP_CONTENT
		)
		);
		
		tvSeekPreviewCard.addView(
		tvSeekPreviewDelta,
		new LinearLayout.LayoutParams(
		LinearLayout.LayoutParams.WRAP_CONTENT,
		LinearLayout.LayoutParams.WRAP_CONTENT
		)
		);
		
		FrameLayout.LayoutParams cardParams =
		new FrameLayout.LayoutParams(
		FrameLayout.LayoutParams.WRAP_CONTENT,
		FrameLayout.LayoutParams.WRAP_CONTENT,
		Gravity.START | Gravity.BOTTOM
		);
		
		tvSeekPreviewLayer.addView(
		tvSeekPreviewCard,
		cardParams
		);
		
		binding.controllerOverlay.addView(
		tvSeekPreviewLayer,
		layerParams
		);
		
		tvSeekPreviewLayer.bringToFront();
	}
	
	private void showTvScrubFeedback(
	final double targetSeconds,
	double offsetSeconds
	) {
		if (
		tvSeekPreviewLayer == null
		|| tvSeekPreviewCard == null
		|| tvSeekPreviewTime == null
		|| tvSeekPreviewDelta == null
		) {
			createTvSeekPreviewOverlay();
		}
		
		if (
		tvSeekPreviewLayer == null
		|| tvSeekPreviewCard == null
		) {
			return;
		}
		
		String delta =
		(offsetSeconds >= 0 ? "+" : "-")
		+ formatTime(
		Math.abs(offsetSeconds)
		);
		
		tvSeekPreviewTime.setText(
		formatTime(targetSeconds)
		);
		
		tvSeekPreviewDelta.setText(
		delta
		+ "  •  "
		+ formatTime(tvScrubDuration)
		);
		
		if (
		tvSeekPreviewLayer.getVisibility()
		!= View.VISIBLE
		) {
			tvSeekPreviewLayer.setVisibility(
			View.VISIBLE
			);
			tvSeekPreviewLayer.setAlpha(0f);
			tvSeekPreviewCard.setScaleX(0.92f);
			tvSeekPreviewCard.setScaleY(0.92f);
			
			tvSeekPreviewLayer.animate()
			.alpha(1f)
			.setDuration(100)
			.start();
			
			tvSeekPreviewCard.animate()
			.scaleX(1f)
			.scaleY(1f)
			.setDuration(120)
			.setInterpolator(
			new DecelerateInterpolator()
			)
			.start();
		}
		
		tvSeekPreviewLayer.bringToFront();
		
		tvSeekPreviewLayer.post(
		new Runnable() {
			@Override
			public void run() {
				updateTvSeekPreviewPosition(
				targetSeconds
				);
			}
		}
		);
	}
	
	private void updateTvSeekPreviewPosition(
	double targetSeconds
	) {
		if (
		tvSeekPreviewLayer == null
		|| tvSeekPreviewCard == null
		|| tvScrubDuration <= 0.0
		) {
			return;
		}
		
		int layerWidth =
		tvSeekPreviewLayer.getWidth();
		
		int cardWidth =
		tvSeekPreviewCard.getWidth();
		
		if (layerWidth <= 0 || cardWidth <= 0) {
			return;
		}
		
		int availableWidth =
		Math.max(
		0,
		layerWidth
		- tvSeekPreviewLayer.getPaddingLeft()
		- tvSeekPreviewLayer.getPaddingRight()
		- cardWidth
		);
		
		float ratio =
		(float) Math.max(
		0.0,
		Math.min(
		1.0,
		targetSeconds / tvScrubDuration
		)
		);
		
		tvSeekPreviewCard.setTranslationX(
		availableWidth * ratio
		);
	}
	
	private void hideTvSeekPreview() {
		if (tvSeekPreviewLayer == null) {
			return;
		}
		
		tvSeekPreviewLayer.animate().cancel();
		
		tvSeekPreviewLayer.animate()
		.alpha(0f)
		.setDuration(120)
		.withEndAction(
		new Runnable() {
			@Override
			public void run() {
				if (tvSeekPreviewLayer != null) {
					tvSeekPreviewLayer.setVisibility(
					View.GONE
					);
					tvSeekPreviewLayer.setAlpha(1f);
				}
			}
		}
		)
		.start();
	}
	
	
	@Override
	public boolean dispatchKeyEvent(
	KeyEvent event
	) {
		
		if (
		!isTvDevice ||
		event == null
		) {
			
			return super.dispatchKeyEvent(
			event
			);
		}
		
		if (playerDialogOpen) {
			return super.dispatchKeyEvent(event);
		}
		
		
		/*
* Only act once when the button goes down.
*/		
		if (
		event.getAction()
		!=
		KeyEvent.ACTION_DOWN
		) {
			
			return super.dispatchKeyEvent(
			event
			);
		}
		
		
		int keyCode =
		event.getKeyCode();
		
		
		// ========================================================
		// HARDWARE MEDIA BUTTONS
		// ========================================================
		
		if (
		keyCode ==
		KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
		||
		keyCode ==
		KeyEvent.KEYCODE_MEDIA_PLAY
		||
		keyCode ==
		KeyEvent.KEYCODE_MEDIA_PAUSE
		) {
			
			if (mediaPlayer != null) {
				
				if (
				keyCode ==
				KeyEvent.KEYCODE_MEDIA_PLAY
				) {
					
					mediaPlayer.resume();
					
				} else if (
				keyCode ==
				KeyEvent.KEYCODE_MEDIA_PAUSE
				) {
					
					mediaPlayer.pause();
					
				} else {
					
					mediaPlayer.togglePause();
				}
				
				updatePlayPauseButton();
			}
			
			return true;
		}
		
		
		if (
		keyCode ==
		KeyEvent.KEYCODE_MEDIA_REWIND
		) {
			
			if (mediaPlayer != null) {
				mediaPlayer.seekBySeconds(-getConfiguredSeekSeconds());
			}
			
			animateDoubleTapFeedback(false);
			
			return true;
		}
		
		
		if (
		keyCode ==
		KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
		) {
			
			if (mediaPlayer != null) {
				mediaPlayer.seekBySeconds(getConfiguredSeekSeconds());
			}
			
			animateDoubleTapFeedback(true);
			
			return true;
		}
		
		
		// ========================================================
		// BACK
		// ========================================================
		
		if (
		keyCode ==
		KeyEvent.KEYCODE_BACK
		) {
			
			if (tvScrubbing) {
				cancelTvScrub();
				return true;
			}
			
			/*
* Don't trap a TV user inside locked mode.
*/			
			if (controlsLocked) {
				
				toggleControlsLock();
				
				return true;
			}
			
			
			/*
* First Back hides controller.
* Second Back leaves player.
*/			
			if (controlsVisible) {
				
				hideControls();
				
				return true;
			}
			
			
			closeStreamixPlayer();
			
			return true;
		}
		
		
		// ========================================================
		// LOCKED CONTROLLER
		// ========================================================
		
		if (controlsLocked) {
			/*
			 * TV has no touch surface. Any navigation/OK key while locked
			 * reveals only the unlock icon and places focus on it.
			 */
			switch (keyCode) {
				case KeyEvent.KEYCODE_DPAD_CENTER:
				case KeyEvent.KEYCODE_ENTER:
				case KeyEvent.KEYCODE_NUMPAD_ENTER:
				case KeyEvent.KEYCODE_DPAD_LEFT:
				case KeyEvent.KEYCODE_DPAD_RIGHT:
				case KeyEvent.KEYCODE_DPAD_UP:
				case KeyEvent.KEYCODE_DPAD_DOWN:
					showLockedUnlockControl();
					binding.lockButton.requestFocus();
					return true;
			}
			return true;
		}
		
		// ========================================================
		// CONTROLLER CURRENTLY HIDDEN
		// ========================================================
		
		if (!controlsVisible) {
			
			switch (keyCode) {
				
				case KeyEvent.KEYCODE_DPAD_CENTER:
				case KeyEvent.KEYCODE_ENTER:
				case KeyEvent.KEYCODE_NUMPAD_ENTER:
				
				if (skipIntroButton != null && skipIntroButton.getParent() != null) {
					performSkipIntro();
					return true;
				}
				
				showControls();
				
				binding.playPauseButton
				.requestFocus();
				
				return true;
				
				
				case KeyEvent.KEYCODE_DPAD_LEFT:
				
				if (mediaPlayer != null) {
					mediaPlayer.seekBySeconds(-getConfiguredSeekSeconds());
				}
				
				animateDoubleTapFeedback(false);
				
				return true;
				
				
				case KeyEvent.KEYCODE_DPAD_RIGHT:
				
				if (mediaPlayer != null) {
					mediaPlayer.seekBySeconds(getConfiguredSeekSeconds());
				}
				
				animateDoubleTapFeedback(true);
				
				return true;
				
				
				case KeyEvent.KEYCODE_DPAD_UP:
				case KeyEvent.KEYCODE_DPAD_DOWN:
				
				showControls();
				
				binding.playPauseButton
				.requestFocus();
				
				return true;
			}
		}
		
		
		/*
* While controls are visible, let Android's normal
* focus system move among the controls.
*
* DPAD_CENTER will then trigger the existing
* OnClickListener of whichever control is focused.
*/		
		return super.dispatchKeyEvent(
		event
		);
	}
	private void scheduleControlsAutoHide() {
		
		if (controlsLocked) {
			playerHandler.removeCallbacks(hideControlsRunnable);
			return;
		}

		
		playerHandler.removeCallbacks(
		hideControlsRunnable
		);
		
		
		/*
* Give TV remote users more time.
*/		
		long delay =
		isTvDevice
		? 8000
		: 4000;
		
		
		playerHandler.postDelayed(
		hideControlsRunnable,
		delay
		);
		
	}
	
	
	// ============================================================
	// MEDIA3 FOUNDATION: CACHE + ADAPTIVE + AUDIO FOCUS
	// ============================================================
	private static synchronized SimpleCache getSharedMediaCache(Context context) {
		Context appContext = context.getApplicationContext();
		int configuredMb = StreamixSettings.getCacheMb(appContext);
		long configuredBytes = configuredMb > 0
		? configuredMb * 1024L * 1024L
		: MEDIA_CACHE_DEFAULT_BYTES;
		
		if (sharedMediaCache != null && sharedMediaCacheMaxBytes == configuredBytes) {
			return sharedMediaCache;
		}
		
		if (sharedMediaCache != null) {
			try {
				sharedMediaCache.release();
			} catch (Exception ignored) {
			}
			sharedMediaCache = null;
			sharedCacheDatabaseProvider = null;
		}
		
		File storageRoot = appContext.getExternalFilesDir(null);
		if (storageRoot == null) storageRoot = appContext.getCacheDir();
		File cacheDirectory = new File(storageRoot, MEDIA_CACHE_FOLDER);
		if (!cacheDirectory.exists()) cacheDirectory.mkdirs();
		sharedCacheDatabaseProvider = new StandaloneDatabaseProvider(appContext);
		sharedMediaCache = new SimpleCache(
		cacheDirectory,
		new LeastRecentlyUsedCacheEvictor(configuredBytes),
		sharedCacheDatabaseProvider
		);
		sharedMediaCacheMaxBytes = configuredBytes;
		return sharedMediaCache;
	}
	
	/** Upper bound for the buffer cushion StreamixBufferGovernor may wait for. */
	private int streamixBufferCapMs = 30_000;
	private StreamixSlowNetworkBanner slowBanner;
	
	/** Called by StreamixBufferGovernor while it holds playback to refill the buffer. */
	private void onBufferHold(boolean holding, int percent) {
		if (binding == null || youtubePlayback) return;
		
		if (slowBanner != null) {
			slowBanner.onHold(holding);
		}
		
		if (holding) {
			binding.bufferingContainer.setVisibility(View.VISIBLE);
			binding.bufferingText.setText("Buffering to keep playback smooth \u00B7 " + percent + "%");
			binding.playPauseButton.setVisibility(View.INVISIBLE);
			return;
		}
		
		ExoPlayer exo = mediaPlayer == null ? null : mediaPlayer.getPlayer();
		if (exo != null && exo.getPlaybackState() == Player.STATE_BUFFERING) {
			binding.bufferingText.setText("Buffering");
			return;
		}
		binding.bufferingText.setText("Buffering");
		binding.bufferingContainer.setVisibility(View.GONE);
		binding.playPauseButton.setVisibility(View.VISIBLE);
	}
	
	private DefaultMediaSourceFactory createCachedMediaSourceFactory() {
		DefaultDataSource.Factory upstreamFactory;
		
		if (localStreamingPlayback) {
			DefaultHttpDataSource.Factory localHttpFactory =
			new DefaultHttpDataSource.Factory()
			.setConnectTimeoutMs(5_000)
			.setReadTimeoutMs(75_000)
			.setAllowCrossProtocolRedirects(true)
			.setUserAgent("Streamix-Local-TorrServer");
			
			upstreamFactory = new DefaultDataSource.Factory(this, localHttpFactory);
		} else if (youtubePlayback) {
			// Signed googlevideo URLs change on every lookup: never put them in the disk cache.
			youtubeHttpFactory = new DefaultHttpDataSource.Factory()
			.setConnectTimeoutMs(10_000)
			.setReadTimeoutMs(30_000)
			.setAllowCrossProtocolRedirects(true)
			.setUserAgent(YOUTUBE_USER_AGENT);
			
			return new DefaultMediaSourceFactory(
			new DefaultDataSource.Factory(this, youtubeHttpFactory)
			);
		} else {
			/*
			 * Slow-network hardening: the default 8 s connect/read timeouts turn a
			 * slow-but-working connection into a playback error.
			 */
			DefaultHttpDataSource.Factory slowNetHttpFactory =
			new DefaultHttpDataSource.Factory()
			.setConnectTimeoutMs(15_000)
			.setReadTimeoutMs(30_000)
			.setAllowCrossProtocolRedirects(true);
			
			upstreamFactory = new DefaultDataSource.Factory(this, slowNetHttpFactory);
		}
		
		/*
		 * No persistent cache means exactly that. We bypass Media3 SimpleCache
		 * instead of silently keeping the old fixed 512 MB cache.
		 */
		if (localStreamingPlayback || StreamixSettings.getCacheMb(this) <= 0) {
			return new DefaultMediaSourceFactory(upstreamFactory)
			.setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(8));
		}
		
		CacheDataSource.Factory cacheFactory = new CacheDataSource.Factory()
		.setCache(getSharedMediaCache(this))
		.setUpstreamDataSourceFactory(upstreamFactory)
		.setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
		
		return new DefaultMediaSourceFactory(cacheFactory)
		.setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(8));
	}

	private void initializeMedia3Playback() {
		PlayerView playerView = binding.playerView;
		playerView.setUseController(false);
		playerView.setKeepContentOnPlayerReset(true);
		if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
			resizeModeIndex = 0;
			playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
		} else {
			resizeModeIndex = 1;
			playerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
		}
		
		/*
		 * FFmpeg audio extension is intentionally preferred over the platform
		 * MediaCodec audio renderer when it supports the current format.
		 *
		 * EXTENSION_RENDERER_MODE_ON places extension renderers after the core
		 * MediaCodec renderer. Some Android devices accept AAC Main (mp4a.40.1)
		 * during capability checks and then fail inside MediaCodecAudioRenderer,
		 * so the FFmpeg renderer never gets a chance to own that track.
		 *
		 * PREFER keeps MediaCodec video decoding intact, while allowing the
		 * FFmpeg AUDIO extension to take priority for formats it can decode.
		 */
		/*
		 * Build a Streamix-specific audio sink policy.
		 *
		 * Phones/tablets:
		 * Do not advertise encoded AC3/EAC3/DTS passthrough to the core
		 * MediaCodecAudioRenderer. Some Android devices report that an encoded
		 * format can be sent directly to AudioTrack even though the built-in
		 * speaker path cannot actually render it. The result is exactly what we
		 * saw with the downloaded AVI: video keeps playing while AC3 is silent.
		 *
		 * By using DEFAULT_AUDIO_CAPABILITIES without a Context, the sink exposes
		 * PCM output only. If FFmpeg fails and Streamix disables the failed
		 * FfmpegAudioRenderer, MediaCodecAudioRenderer is therefore forced to use
		 * a real platform decoder and output PCM rather than silently bypassing
		 * the encoded AC3 stream.
		 *
		 * Android TV:
		 * Keep Media3's normal Context-aware audio capabilities so HDMI / receiver
		 * passthrough remains available on television devices.
		 */
		DefaultRenderersFactory renderersFactory =
		new DefaultRenderersFactory(this) {
			@Override
			protected void buildTextRenderers(
			Context context,
			androidx.media3.exoplayer.text.TextOutput output,
			Looper outputLooper,
			int extensionRendererMode,
			ArrayList<androidx.media3.exoplayer.Renderer> out
			) {
				int firstTextRenderer = out.size();

				super.buildTextRenderers(
					context,
					output,
					outputLooper,
					extensionRendererMode,
					out
				);

				for (int index = firstTextRenderer; index < out.size(); index++) {
					androidx.media3.exoplayer.Renderer baseRenderer = out.get(index);

					out.set(
						index,
						new androidx.media3.exoplayer.ForwardingRenderer(baseRenderer) {
							@Override
							public void render(
								long positionUs,
								long elapsedRealtimeUs
							) throws ExoPlaybackException {
								super.render(
									subtitleRendererPositionUs(positionUs),
									elapsedRealtimeUs
								);
							}

							@Override
							public void resetPosition(
								long positionUs,
								boolean sampleStreamIsResetToKeyFrame
							) throws ExoPlaybackException {
								super.resetPosition(
									subtitleRendererPositionUs(positionUs),
									sampleStreamIsResetToKeyFrame
								);
							}
						}
					);
				}
			}

			@Override
			protected AudioSink buildAudioSink(
			Context context,
			boolean enableFloatOutput,
			boolean enableAudioOutputPlaybackParameters
			) {
				/*
				 * The Settings > Audio > "Audio passthrough" switch was stored but never
				 * read here, so Android TV always advertised encoded AC3/EAC3/DTS
				 * passthrough. On TVs whose HDMI/ARC path cannot actually render it,
				 * single-audio-track AVI/MKV files played video with NO sound.
				 * Passthrough is now used on TV only when the user turned it on.
				 */
				if (!isTvDevice || !StreamixSettings.isAudioPassthrough(context)) {
					Log.i(
					TAG,
					(isTvDevice ? "TV_AUDIO_SINK" : "PHONE_AUDIO_SINK")
					+ " encoded passthrough disabled; PCM decode required"
					);
					
					@SuppressWarnings("deprecation")
					DefaultAudioSink sink =
					new DefaultAudioSink.Builder()
					.setAudioCapabilities(
					AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES
					)
					.setEnableFloatOutput(
					enableFloatOutput
					)
					.setEnableAudioOutputPlaybackParameters(
					enableAudioOutputPlaybackParameters
					)
					.build();
					
					return sink;
				}
				
				return super.buildAudioSink(
				context,
				enableFloatOutput,
				enableAudioOutputPlaybackParameters
				);
			}
		}
		.setEnableDecoderFallback(true)
		.setExtensionRendererMode(
		DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
		);
		
		if (isTvDevice) {
			renderersFactory.setMediaCodecSelector(
			createTvSafeMediaCodecSelector()
			);
		}
		
		DefaultLoadControl.Builder loadControlBuilder =
		new DefaultLoadControl.Builder();

		/*
		 * User-configurable forward reserve. This is read once when the internal
		 * player is created, so Settings correctly advertises that a change applies
		 * to the next playback. Pausing Media3 only changes playWhenReady; it does
		 * not release the player, so loading may continue until this max buffer is
		 * filled.
		 */
		final int configuredBufferAheadMs =
		Math.max(
		15_000,
		StreamixSettings.getPlayerBufferAheadSeconds(this) * 1000
		);
		
		/*
		 * MEMORY SAFETY (fixes OutOfMemoryError on Android TV).
		 *
		 * ExoPlayer keeps buffered media in byte[] segments on the Java heap.
		 * A time-only buffer limit (prioritizeTimeOverSize = true) ignores the
		 * byte limit, so high-bitrate files can need hundreds of MB. TVs often
		 * have a ~256 MB heap, so we cap the buffer by bytes (about 1/4 of the
		 * heap, between 24 and 100 MB) and keep the TV forward buffer short.
		 */
		final long heapMb = Runtime.getRuntime().maxMemory() / (1024L * 1024L);
		final int bufferBytesCap =
		(int) (Math.max(24L, Math.min(100L, heapMb / 4L)) * 1024L * 1024L);
		final int bufferAheadMs = isTvDevice
		? Math.min(configuredBufferAheadMs, 30_000)
		: configuredBufferAheadMs;
		final int backBufferMs = isTvDevice ? 10_000 : 30_000;
		
		// Full-screen playback does not need cached poster bitmaps: free them,
		// and log heap numbers so OOM reports can be matched to a device.
		StreamixMemory.releaseImageMemory(this);
		Log.i(TAG, "PLAYER_MEMORY " + StreamixMemory.summary(this)
		+ " | bufferCap=" + (bufferBytesCap / (1024 * 1024)) + " MB"
		+ " | aheadMs=" + bufferAheadMs
		+ " | tv=" + isTvDevice);
		
		/*
		 * Network-aware buffering for low / slow internet.
		 *
		 * GOOD networks keep exactly the previous values. FAIR and POOR networks
		 * wait for more data before starting and before resuming, and keep a
		 * larger forward buffer. The byte cap above is unchanged, so this does
		 * not bring back the Android TV out-of-memory problem.
		 *
		 * retainBackBufferFromKeyframe = true: with false, a seek backwards by
		 * less than the back-buffer length could still find its keyframe
		 * already discarded and had to reload from the network.
		 */
		final boolean fastLocalStart = localStreamingPlayback && !isTvDevice;
		final StreamixNetworkQuality.Plan netPlan =
		StreamixNetworkQuality.plan(this, isTvDevice, fastLocalStart, bufferAheadMs, backBufferMs);
		streamixBufferCapMs = Math.min(60_000, Math.round(netPlan.maxBufferMs * 0.8f));
		Log.i(TAG, "NET_PLAN " + netPlan.describe() + " | fastLocalStart=" + fastLocalStart);
		
		loadControlBuilder
		.setBufferDurationsMsForStreaming(
		netPlan.minBufferMs,
		netPlan.maxBufferMs,
		netPlan.startMs,
		netPlan.rebufferMs
		)
		.setPrioritizeTimeOverSizeThresholdsForStreaming(false)
		.setTargetBufferBytes(bufferBytesCap)
		.setBufferDurationsMsForLocalPlayback(
		fastLocalStart ? 500 : 1_000,
		fastLocalStart ? 3_000 : 5_000,
		fastLocalStart ? 100 : 250,
		fastLocalStart ? 350 : 400
		)
		.setPrioritizeTimeOverSizeThresholdsForLocalPlayback(false)
		.setBackBuffer(netPlan.backBufferMs, true);
		
		DefaultLoadControl loadControl =
		loadControlBuilder.build();
		
		AdaptiveTrackSelection.Factory adaptiveFactory = new AdaptiveTrackSelection.Factory(
		15_000,
		35_000,
		25_000,
		0.65f
		);
		media3TrackSelector = new DefaultTrackSelector(this, adaptiveFactory);
		
		if (youtubePlayback) {
			/*
			 * Never pick a video track the device cannot decode (ExoPlayer does that by
			 * default when nothing else fits, which is how you get sound with no picture).
			 * With this off, an undecodable stream raises an error and the app moves on to
			 * the next stream. TVs and old Android also stay at 720p or below.
			 */
			DefaultTrackSelector.Parameters.Builder ytParams = media3TrackSelector
			.buildUponParameters()
			.setExceedRendererCapabilitiesIfNecessary(false);
			
			if (youtubeSafeModeDevice()) {
				ytParams.setMaxVideoSize(1280, 720);
			}
			media3TrackSelector.setParameters(ytParams);
		}
		
		AudioAttributes audioAttributes = new AudioAttributes.Builder()
		.setUsage(C.USAGE_MEDIA)
		.setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
		.build();
		
		ExoPlayer.Builder builder = new ExoPlayer.Builder(this, renderersFactory)
		.setMediaSourceFactory(createCachedMediaSourceFactory())
		.setTrackSelector(media3TrackSelector)
		.setLoadControl(loadControl)
		.setAudioAttributes(audioAttributes, true)
		.setHandleAudioBecomingNoisy(true)
		.setSeekBackIncrementMs(10_000L)
		.setSeekForwardIncrementMs(10_000L);
		
		if (isTvDevice) {
			builder.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
		}
		
		mediaPlayer = new StreamixMedia3Player(playerView, builder.build());

		/*
* Restore the user's subtitle appearance before any text track is
* rendered. This applies equally to phone and Android TV.
*/
		loadSubtitleAppearancePreferences();
		applySubtitleAppearanceToPlayer();
		
		/*
* Verify the optional FFmpeg extension without introducing a hard
* compile-time dependency in PlayerActivity. The renderer factory above
* discovers FfmpegAudioRenderer by reflection when the extension is
* present in the Media3 local library.
*/		
		logFfmpegAudioExtensionState();
	}
	

	/**
	 * Re-enables a renderer that was disabled only because the previous source
	 * failed inside FfmpegAudioRenderer. Called only when play(source) opens a
	 * genuinely new source. retryAtSeconds() intentionally does NOT call this,
	 * otherwise the retry would immediately re-enable the renderer that failed.
	 */
	private void resetAudioRendererFallbackForNewSource() {
		failedAudioRendererFallbackAttempted = false;

		if (
		media3TrackSelector == null
		|| disabledFailedAudioRendererIndex < 0
		) {
			disabledFailedAudioRendererIndex = -1;
			return;
		}

		try {
			media3TrackSelector.setParameters(
			media3TrackSelector
			.getParameters()
			.buildUpon()
			.setRendererDisabled(
			disabledFailedAudioRendererIndex,
			false
			)
			);

			Log.d(
			TAG,
			"Re-enabled audio renderer index="
			+ disabledFailedAudioRendererIndex
			+ " for new source"
			);

		} catch (Throwable error) {
			Log.w(
			TAG,
			"Unable to re-enable previous audio renderer",
			error
			);
		}

		disabledFailedAudioRendererIndex = -1;
	}

	/**
	 * One-shot renderer failover for a source that FfmpegAudioRenderer reports
	 * as supported but then fails to decode at runtime.
	 *
	 * This is intentionally renderer-specific. We do not globally turn FFmpeg
	 * off because it is required for files such as AAC Main (mp4a.40.1) that
	 * fail on some Android MediaCodec implementations.
	 */
	private boolean tryFallbackFromFailedFfmpegAudioRenderer(
	PlaybackException error
	) {
		if (
		error == null
		|| failedAudioRendererFallbackAttempted
		|| media3TrackSelector == null
		|| mediaPlayer == null
		|| !(error instanceof ExoPlaybackException)
		) {
			return false;
		}

		ExoPlaybackException exoError =
		(ExoPlaybackException) error;

		if (exoError.type != ExoPlaybackException.TYPE_RENDERER) {
			return false;
		}

		String rendererName =
		exoError.rendererName != null
		? exoError.rendererName
		: "";

		if (
		rendererName
		.toLowerCase(Locale.US)
		.indexOf("ffmpegaudiorenderer") < 0
		) {
			return false;
		}

		final int rendererIndex = exoError.rendererIndex;

		if (rendererIndex < 0) {
			return false;
		}

		failedAudioRendererFallbackAttempted = true;
		disabledFailedAudioRendererIndex = rendererIndex;

		Double positionValue = mediaPlayer.getPositionSeconds();
		double position =
		positionValue != null
		? Math.max(0.0, positionValue)
		: 0.0;

		boolean resumeAfterFallback = !mediaPlayer.isPaused();

		try {
			String formatText = "";

			if (exoError.rendererFormat != null) {
				Format format = exoError.rendererFormat;
				formatText =
				" mime=" + String.valueOf(format.sampleMimeType)
				+ " codecs=" + String.valueOf(format.codecs)
				+ " channels=" + format.channelCount
				+ " rate=" + format.sampleRate;
			}

			Log.w(
			TAG,
			"FFMPEG_AUDIO_RENDERER_FAILED"
			+ " index=" + rendererIndex
			+ formatText
			+ " -> retrying with platform audio renderer"
			);

			media3TrackSelector.setParameters(
			media3TrackSelector
			.getParameters()
			.buildUpon()
			.setRendererDisabled(
			rendererIndex,
			true
			)
			);

			setPlaybackStatus(
			"Trying compatible audio…",
			true
			);

			mediaPlayer.retryAtSeconds(
			position,
			resumeAfterFallback
			);

			return true;

		} catch (Throwable fallbackError) {
			Log.e(
			TAG,
			"Audio renderer fallback failed",
			fallbackError
			);

			return false;
		}
	}

	private void logFfmpegAudioExtensionState() {
		try {
			Class<?> libraryClass = Class.forName(
			"androidx.media3.decoder.ffmpeg.FfmpegLibrary"
			);
			
			java.lang.reflect.Method availableMethod =
			libraryClass.getMethod("isAvailable");
			
			Object result = availableMethod.invoke(null);
			boolean available = result instanceof Boolean && (Boolean) result;
			
			Log.i(
			TAG,
			"FFmpeg audio extension available=" + available
			);
		} catch (Throwable error) {
			Log.w(
			TAG,
			"FFmpeg audio extension is not available in this Media3 build",
			error
			);
		}
	}
	
	@Override
	public void onTrimMemory(int level) {
		super.onTrimMemory(level);
		StreamixMemory.trim(this, level);
		Log.w(TAG, "onTrimMemory level=" + level + " " + StreamixMemory.summary(this));
	}
	
	private MediaCodecSelector createTvSafeMediaCodecSelector() {
		return new MediaCodecSelector() {
			@Override
			public java.util.List<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> getDecoderInfos(
			String requestedMimeType,
			boolean requiresSecureDecoder,
			boolean requiresTunnelingDecoder
			) {
				ArrayList<androidx.media3.exoplayer.mediacodec.MediaCodecInfo> result = new ArrayList<>();
				if (requestedMimeType == null || requestedMimeType.isEmpty()) return result;
				android.media.MediaCodecInfo[] codecInfos;
				try {
					codecInfos = new android.media.MediaCodecList(android.media.MediaCodecList.ALL_CODECS).getCodecInfos();
				} catch (Throwable error) {
					Log.e(TAG, "Unable to query MediaCodec list", error);
					return result;
				}
				for (android.media.MediaCodecInfo platformCodec : codecInfos) {
					if (platformCodec == null) continue;
					try {
						if (platformCodec.isEncoder()) continue;
						String codecName = platformCodec.getName();
						if (!requiresSecureDecoder && codecName != null && codecName.toLowerCase(Locale.US).endsWith(".secure")) continue;
						String[] supportedTypes = platformCodec.getSupportedTypes();
						if (supportedTypes == null) continue;
						for (String codecMimeType : supportedTypes) {
							if (codecMimeType == null || !codecMimeType.equalsIgnoreCase(requestedMimeType)) continue;
							android.media.MediaCodecInfo.CodecCapabilities capabilities;
							try {
								capabilities = platformCodec.getCapabilitiesForType(codecMimeType);
							} catch (Throwable ignored) {
								continue;
							}
							boolean secureSupported = supportsFeatureSafely(capabilities, android.media.MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback);
							if (requiresSecureDecoder && !secureSupported) continue;
							boolean tunnelingSupported = supportsFeatureSafely(capabilities, android.media.MediaCodecInfo.CodecCapabilities.FEATURE_TunneledPlayback);
							if (requiresTunnelingDecoder && !tunnelingSupported) continue;
							boolean softwareOnly = looksLikeSoftwareCodec(codecName);
							androidx.media3.exoplayer.mediacodec.MediaCodecInfo info = androidx.media3.exoplayer.mediacodec.MediaCodecInfo.newInstance(
							codecName,
							requestedMimeType,
							codecMimeType,
							capabilities,
							!softwareOnly,
							softwareOnly,
							looksLikeVendorCodec(codecName),
							false,
							requiresSecureDecoder
							);
							result.add(info);
							break;
						}
					} catch (Throwable codecError) {
						Log.w(TAG, "Ignoring broken TV codec", codecError);
					}
				}
				return Collections.unmodifiableList(result);
			}
		};
	}
	
	private boolean supportsFeatureSafely(android.media.MediaCodecInfo.CodecCapabilities capabilities, String feature) {
		if (capabilities == null || feature == null) return false;
		try { return capabilities.isFeatureSupported(feature); }
		catch (Throwable ignored) { return false; }
	}
	
	private boolean looksLikeSoftwareCodec(String codecName) {
		if (codecName == null) return false;
		String name = codecName.toLowerCase(Locale.US);
		return name.startsWith("omx.google.")
		|| name.startsWith("c2.android.")
		|| name.startsWith("c2.google.")
		|| name.startsWith("omx.ffmpeg.")
		|| name.startsWith("omx.pv.")
		|| (name.startsWith("omx.sec.") && name.contains(".sw."));
	}
	
	private boolean looksLikeVendorCodec(String codecName) {
		if (codecName == null) return true;
		String name = codecName.toLowerCase(Locale.US);
		return !(name.startsWith("omx.google.") || name.startsWith("c2.android.") || name.startsWith("c2.google."));
	}
	
	// ============================================================
	// MEDIA SESSION + NOTIFICATION + HEADSET / SYSTEM CONTROLS
	// ============================================================
	private PendingIntent createPlaybackContentIntent() {
		Intent launch = getIntent() != null ? new Intent(getIntent()) : new Intent();
		launch.setClass(this, PlayerActivity.class);
		launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
		int flags = PendingIntent.FLAG_UPDATE_CURRENT;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
		return PendingIntent.getActivity(this, PLAYBACK_NOTIFICATION_ID, launch, flags);
	}
	
	private void createPlaybackNotificationChannel() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
		NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
		if (manager == null) return;
		NotificationChannel channel = new NotificationChannel(
		PLAYBACK_NOTIFICATION_CHANNEL_ID,
		"Streamix playback",
		NotificationManager.IMPORTANCE_LOW
		);
		channel.setDescription("Playback controls for the current Streamix video");
		channel.setShowBadge(false);
		channel.setSound(null, null);
		manager.createNotificationChannel(channel);
	}
	
	private void initializeMediaSessionAndNotification() {
		if (mediaPlayer == null || mediaPlayer.getPlayer() == null || mediaSession != null) return;
		final ExoPlayer exo = mediaPlayer.getPlayer();
		PendingIntent contentIntent = createPlaybackContentIntent();
		mediaSession = new MediaSession.Builder(this, exo)
		.setId("streamix_playback_" + playbackSessionId)
		.setSessionActivity(contentIntent)
		.setShowPlayButtonIfPlaybackIsSuppressed(true)
		.build();
		createPlaybackNotificationChannel();
		PlayerNotificationManager.MediaDescriptionAdapter descriptionAdapter = new PlayerNotificationManager.MediaDescriptionAdapter() {
			@Override
			public CharSequence getCurrentContentTitle(Player notificationPlayer) {
				return seriesMode && episodeTitle != null && !episodeTitle.trim().isEmpty()
				? videoTitle + " • " + episodeTitle
				: videoTitle;
			}
			@Override
			public PendingIntent createCurrentContentIntent(Player notificationPlayer) {
				return contentIntent;
			}
			@Override
			public CharSequence getCurrentContentText(Player notificationPlayer) {
				String text = buildNowPlayingMetadataText();
				return text == null || text.trim().isEmpty() ? "Streamix" : text;
			}
			@Override
			public Bitmap getCurrentLargeIcon(Player notificationPlayer, PlayerNotificationManager.BitmapCallback callback) {
				return null;
			}
		};
		playerNotificationManager = new PlayerNotificationManager.Builder(
		this,
		PLAYBACK_NOTIFICATION_ID,
		PLAYBACK_NOTIFICATION_CHANNEL_ID,
		descriptionAdapter
		)
		.setSmallIconResourceId(R.drawable.media3_notification_small_icon)
		.build();
		playerNotificationManager.setMediaSessionToken(mediaSession.getPlatformToken());
		playerNotificationManager.setUsePlayPauseActions(true);
		playerNotificationManager.setUseRewindAction(true);
		playerNotificationManager.setUseFastForwardAction(true);
		playerNotificationManager.setUseRewindActionInCompactView(true);
		playerNotificationManager.setUseFastForwardActionInCompactView(true);
		playerNotificationManager.setUsePreviousAction(false);
		playerNotificationManager.setUseNextAction(false);
		playerNotificationManager.setUseStopAction(false);
		playerNotificationManager.setUseChronometer(true);
		playerNotificationManager.setPlayer(exo);
	}
	
	private void releaseMediaSessionAndNotification() {
		if (playerNotificationManager != null) {
			playerNotificationManager.setPlayer(null);
			playerNotificationManager = null;
		}
		if (mediaSession != null) {
			mediaSession.release();
			mediaSession = null;
		}
	}
	
	// ============================================================
	// NETWORK INTERRUPTION RECOVERY
	// ============================================================
	private void initializeNetworkRecovery() {
		connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
		networkAvailable = isNetworkCurrentlyAvailable();
		if (connectivityManager == null) return;
		networkCallback = new ConnectivityManager.NetworkCallback() {
			@Override
			public void onAvailable(Network network) {
				playerHandler.post(() -> handleNetworkAvailable());
			}
			@Override
			public void onLost(Network network) {
				playerHandler.postDelayed(() -> {
					if (!isNetworkCurrentlyAvailable()) handleNetworkLost();
				}, 300L);
			}
		};
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
				connectivityManager.registerDefaultNetworkCallback(networkCallback);
			} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
				NetworkRequest request = new NetworkRequest.Builder()
				.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
				.build();
				connectivityManager.registerNetworkCallback(request, networkCallback);
			}
			networkCallbackRegistered = true;
		} catch (Throwable error) {
			Log.w(TAG, "Unable to register network callback", error);
		}
	}
	
	private boolean isNetworkCurrentlyAvailable() {
		if (connectivityManager == null) return true;
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
				Network network = connectivityManager.getActiveNetwork();
				if (network == null) return false;
				NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
				if (capabilities == null) return false;
				if (offlineLanPlayback) {
					return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
					|| capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
				}
				return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
			}
			NetworkInfo info = connectivityManager.getActiveNetworkInfo();
			return info != null && info.isConnected();
		} catch (Throwable error) { return true; }
	}

	private boolean isCurrentSourceNetworkStream() {
		String source = playbackUrl == null ? "" : playbackUrl.toLowerCase(Locale.US);
		return source.startsWith("http://") || source.startsWith("https://");
	}
	
	private void handleNetworkLost() {
		if (!networkAvailable || !isCurrentSourceNetworkStream()) return;
		networkAvailable = false;
		networkRecoveryPending = true;
		if (mediaPlayer != null) {
			Double pos = mediaPlayer.getPositionSeconds();
			networkRecoveryPositionMs = Math.max(0L, Math.round((pos != null ? pos : 0.0) * 1000.0));
			resumeWhenNetworkReturns = !mediaPlayer.isPaused();
			mediaPlayer.pause();
		}
		showNetworkWaitingUi("No network • waiting");
		showControls();
	}
	
	private void handleNetworkAvailable() {
		boolean wasOffline = !networkAvailable;
		networkAvailable = true;
		if (!wasOffline || !networkRecoveryPending) return;
		if (resumeWhenNetworkReturns) {
			recoverPlaybackAfterNetworkInterruption(true);
		} else {
			binding.bufferingContainer.setVisibility(View.GONE);
			binding.playPauseButton.setVisibility(View.VISIBLE);
			updatePlayPauseButton(false);
		}
	}
	
	private boolean isRecoverableNetworkError(PlaybackException error) {
		if (error == null) return false;
		return error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
		|| error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT;
	}
	
	private void handleRecoverableNetworkPlayerError(PlaybackException error) {
		networkRecoveryPending = true;
		if (mediaPlayer != null) {
			Double pos = mediaPlayer.getPositionSeconds();
			networkRecoveryPositionMs = Math.max(networkRecoveryPositionMs,
			Math.round((pos != null ? pos : 0.0) * 1000.0));
			resumeWhenNetworkReturns = !mediaPlayer.isPaused();
			mediaPlayer.pause();
		}
		networkAvailable = isNetworkCurrentlyAvailable();
		if (!networkAvailable) {
			showNetworkWaitingUi(offlineLanPlayback
			? "Phone network unavailable • waiting"
			: "No network • waiting");
			showControls();
			return;
		}
		if (offlineLanPlayback) {
			if (mediaPlayer != null) {
				mediaPlayer.retryAtSeconds(networkRecoveryPositionMs / 1000.0, resumeWhenNetworkReturns);
			}
			networkRecoveryPending = false;
			return;
		}
		if (localStreamingPlayback) beginLocalPlaybackRecovery(error, resumeWhenNetworkReturns);
		else beginRemotePlaybackRecovery(error, resumeWhenNetworkReturns);
	}

	private void showNetworkWaitingUi(String message) {
		binding.bufferingContainer.setVisibility(View.VISIBLE);
		binding.bufferingText.setText(message);
		binding.playPauseButton.setVisibility(View.VISIBLE);
		if (playPauseMorphDrawable != null) {
			playPauseMorphDrawable.setShowingPause(false, true);
			binding.playPauseButton.setContentDescription("Play");
		}
		if (pauseIdlePrompt != null) pauseIdlePrompt.onResumedOrDismissed();
	}
	
	private void recoverPlaybackAfterNetworkInterruption(boolean playAfterRecovery) {
		if (mediaPlayer == null) return;
		if (isCurrentSourceNetworkStream() && !isNetworkCurrentlyAvailable()) {
			networkAvailable = false;
			networkRecoveryPending = true;
			resumeWhenNetworkReturns = playAfterRecovery;
			showNetworkWaitingUi(offlineLanPlayback
			? "Phone network unavailable • Play queued"
			: "No network • Play queued");
			return;
		}
		networkAvailable = true;
		if (offlineLanPlayback) {
			mediaPlayer.retryAtSeconds(networkRecoveryPositionMs / 1000.0, playAfterRecovery);
			networkRecoveryPending = false;
			return;
		}
		remoteRecoveryPositionMs = Math.max(remoteRecoveryPositionMs, networkRecoveryPositionMs);
		remoteRecoveryResume = playAfterRecovery;
		if (localStreamingPlayback) beginLocalPlaybackRecovery(null, playAfterRecovery);
		else beginRemotePlaybackRecovery(null, playAfterRecovery);
	}

	// ============================================================
	// EDGE-TO-EDGE / CUTOUT SAFETY
	// ============================================================
	private void applyImmersiveFullscreen() {
		try {
			WindowManager.LayoutParams attributes = getWindow().getAttributes();
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
				attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
			} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
				attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
			}
			getWindow().setAttributes(attributes);
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
				getWindow().setStatusBarColor(Color.TRANSPARENT);
				getWindow().setNavigationBarColor(Color.TRANSPARENT);
			}
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				getWindow().setNavigationBarContrastEnforced(false);
				getWindow().setStatusBarContrastEnforced(false);
			}
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
				getWindow().setDecorFitsSystemWindows(false);
				WindowInsetsController controller = getWindow().getInsetsController();
				if (controller != null) {
					controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
					controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
				}
			} else {
				getWindow().getDecorView().setSystemUiVisibility(
				View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
				| View.SYSTEM_UI_FLAG_FULLSCREEN
				| View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
				| View.SYSTEM_UI_FLAG_LAYOUT_STABLE
				| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
				| View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
				);
			}
		} catch (Throwable error) {
			Log.w(TAG, "Unable to apply immersive fullscreen", error);
		}
	}
	
	private void applyCutoutSafeControllerInsets() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || binding == null) return;
		binding.playerRoot.setOnApplyWindowInsetsListener((view, insets) -> {
			try {
				DisplayCutout cutout = insets.getDisplayCutout();
				int safeLeft = cutout != null ? cutout.getSafeInsetLeft() : 0;
				int safeTop = cutout != null ? cutout.getSafeInsetTop() : 0;
				int safeRight = cutout != null ? cutout.getSafeInsetRight() : 0;
				int safeBottom = cutout != null ? cutout.getSafeInsetBottom() : 0;
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
					android.graphics.Insets g = insets.getInsets(WindowInsets.Type.systemGestures());
					systemGestureLeft = g.left;
					systemGestureTop = g.top;
					systemGestureRight = g.right;
					systemGestureBottom = g.bottom;
				} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
					android.graphics.Insets g = insets.getSystemGestureInsets();
					systemGestureLeft = g.left;
					systemGestureTop = g.top;
					systemGestureRight = g.right;
					systemGestureBottom = g.bottom;
				}
				binding.topControls.setPadding(dp(24) + safeLeft, binding.topControls.getPaddingTop(), dp(24) + safeRight, binding.topControls.getPaddingBottom());
				binding.bottomControls.setPadding(dp(24) + safeLeft, binding.bottomControls.getPaddingTop(), dp(24) + safeRight, binding.bottomControls.getPaddingBottom());
				ViewGroup.LayoutParams rawTop = binding.topControls.getLayoutParams();
				if (rawTop instanceof FrameLayout.LayoutParams) {
					FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawTop;
					lp.topMargin = safeTop;
					binding.topControls.setLayoutParams(lp);
				}
				ViewGroup.LayoutParams rawBottom = binding.bottomControls.getLayoutParams();
				if (rawBottom instanceof FrameLayout.LayoutParams) {
					FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawBottom;
					lp.bottomMargin = safeBottom;
					binding.bottomControls.setLayoutParams(lp);
				}
			} catch (Throwable error) {
				Log.w(TAG, "Unable to apply cutout safety", error);
			}
			return insets;
		});
		binding.playerRoot.requestApplyInsets();
	}
	
	@Override
	public void onWindowFocusChanged(boolean hasFocus) {
		super.onWindowFocusChanged(hasFocus);
		if (hasFocus) applyImmersiveFullscreen();
	}
	
	public void _pipSetting() {
	}
	private boolean canEnterPictureInPicture() {
		return canEnterPictureInPicture(false);
	}

	/**
	 * fromUser = the user pressed the PiP button: allowed even while paused.
	 * Automatic entry (minimising) still requires active playback.
	 */
	private boolean canEnterPictureInPicture(boolean fromUser) {

		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return false;
		}

		if (mediaPlayer == null) {
			return false;
		}

		if (!getPackageManager().hasSystemFeature(
			android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE
		)) {
			return false;
		}

		if (!fromUser && mediaPlayer.isPaused()) {
			return false;
		}

		/*
		 * Never trigger PiP while Android's subtitle picker
		 * is being launched.
		 */
		if (!fromUser && subtitlePickerPending) {
			return false;
		}

		if (playerDialogOpen) {
			return false;
		}

		return true;
	}

	private void updatePictureInPictureParams() {

		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return;
		}

		try {
			setPictureInPictureParams(buildPipParams());
		} catch (Exception e) {
			e.printStackTrace();
		}
	}
	@Override
	public void onUserLeaveHint() {
		
		super.onUserLeaveHint();
		
		
		if (!canEnterPictureInPicture()) {
			return;
		}
		
		
		enterPlayerPictureInPicture();
	}
	private void enterPlayerPictureInPicture() {
		enterPlayerPictureInPictureInternal(false);
	}

	private boolean enterPlayerPictureInPictureInternal(boolean fromUser) {

		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return false;
		}

		if (!canEnterPictureInPicture(fromUser)) {
			return false;
		}

		try {

			pipTransitionRequested = true;

			hideGestureIndicatorNow();
			stopHoldSeek();
			hideUpNextCard();

			playerHandler.removeCallbacks(hideControlsRunnable);

			registerPipActionReceiver();

			boolean entered = enterPictureInPictureMode(buildPipParams());

			if (!entered) {
				pipTransitionRequested = false;
				unregisterPipActionReceiver();
			}

			return entered;

		} catch (Exception e) {

			pipTransitionRequested = false;
			unregisterPipActionReceiver();

			e.printStackTrace();
			return false;
		}
	}
	@Override
	public void onPictureInPictureModeChanged(
	boolean isInPictureInPictureMode,
	Configuration newConfig
	) {
		
		super.onPictureInPictureModeChanged(
		isInPictureInPictureMode,
		newConfig
		);
		
		
		pipTransitionRequested = false;
		
		if (!isInPictureInPictureMode) {
			unregisterPipActionReceiver();
		}
		
		
		if (isInPictureInPictureMode) {
			
			hideUpNextCard();
			
			// Remove all custom controller UI.
			
			playerHandler.removeCallbacks(
			hideControlsRunnable
			);
			
			playerHandler.removeCallbacks(
			singleTapRunnable
			);
			
			hideGestureIndicatorNow();
			
			
			binding.controllerOverlay
			.animate()
			.cancel();
			
			binding.controllerOverlay
			.setVisibility(
			View.GONE
			);
			
			
			binding.doubleTapLeft
			.setVisibility(
			View.GONE
			);
			
			binding.doubleTapRight
			.setVisibility(
			View.GONE
			);
			
			binding.gestureIndicator
			.setVisibility(
			View.GONE
			);
			
			
			/*
* Disable our full-screen touch gesture layer while
* Android owns interaction with the PiP window.
*/			
			binding.gestureSurface
			.setVisibility(
			View.GONE
			);
			
			
			controlsVisible = false;
			
		} else {
			
			binding.gestureSurface
			.setVisibility(
			View.VISIBLE
			);
			
			
			/*
* User returned from PiP.
*/			
			if (!controlsLocked) {
				
				showControls();
				
				
				if (isTvDevice) {
					
					binding.playPauseButton
					.requestFocus();
				}
			}
		}
		
	}
	
	
	// ============================================================
	// STREAMIX INTENT + BACKEND
	// ============================================================
	
	// ============================================================
	// YOUTUBE PLAYBACK (built-in YouTube add-on)
	//
	// PlayerActivity plays YouTube through the SAME player, controller and
	// layout (default or classic) as every other video:
	//  1. Preferred: the add-on's direct stream URL goes to Media3, so every
	//     control (seek, speed, resize, PiP, TV remote...) is the real one.
	//  2. Fallback: the YouTube IFrame player runs inside player_container,
	//     driven by the same controller through StreamixMedia3Player.
	// YouTube mode reuses the externalPlayback gating, so there is no backend
	// lease, heartbeat or progress sync for YouTube videos.
	// ============================================================
	
	private static final String YOUTUBE_USER_AGENT =
	"Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 "
	+ "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36";
	
	private boolean youtubePlayback = false;
	private String youtubeVideoId = "";
	private String youtubeChannel = "";
	private final ArrayList<YouTubeStream> youtubeStreams = new ArrayList<>();
	private int youtubeStreamIndex = -1;
	private boolean youtubeEmbedMode = false;
	private boolean youtubeEmbedTried = false;
	private int youtubeResolveGeneration = 0;
	private long youtubeLastResumeSaveElapsed = 0L;
	private DefaultHttpDataSource.Factory youtubeHttpFactory = null;
	private final java.util.concurrent.ExecutorService youtubeExecutor =
	java.util.concurrent.Executors.newSingleThreadExecutor();
	
	private void readYouTubeIntent(Intent intent, String videoId) {
		youtubePlayback = true;
		youtubeVideoId = YouTubeParser.stripPrefix(videoId);
		
		String channel = intent.getStringExtra(YouTubePlayerLauncher.EXTRA_CHANNEL);
		youtubeChannel = channel == null ? "" : channel.trim();
		
		// Reuse the external-file gating: no lease / heartbeat / backend sync.
		externalPlayback = true;
		externalPlaybackUri = null;
		externalMimeType = "";
		offlinePlayback = false;
		localStreamingPlayback = false;
		
		tmdbId = 0L;
		mediaType = "youtube";
		seriesMode = false;
		seasonNumber = -1;
		episodeNumber = 0;
		episodeTmdbId = 0;
		
		playbackType = "youtube";
		engine = "local";
		streamId = "";
		playlistUrl = "";
		playbackUrl = "";
		mimeType = "";
		
		availableQualityOptions.clear();
		defaultSourceId = "";
		currentSourceId = "";
		autoQualitySelected = true;
		selectedQuality = "Auto";
		sourceQuality = "";
		
		String title = intent.getStringExtra("title");
		videoTitle = title == null || title.trim().isEmpty() ? "YouTube video" : title.trim();
		fileName = videoTitle;
		
		String poster = intent.getStringExtra("poster_url");
		if (poster != null) posterUrl = poster.trim();
		String backdrop = intent.getStringExtra("backdrop_url");
		if (backdrop != null) backdropUrl = backdrop.trim();
	}
	
	private int preferredYouTubeHeight() {
		// 720p H.264 plays on every TV box; 1080p is often VP9/AV1 (sound but no picture).
		return 720;
	}
	
	private boolean youtubeScreenGone() {
		return playerClosing || isFinishing() || isDestroyed() || mediaPlayer == null;
	}
	
	private void startYouTubePlayback() {
		if (!youtubePlayback || youtubeScreenGone()) return;
		if (!youtubeVideoId.matches("[A-Za-z0-9_-]{11}")) {
			showStreamError("YOUTUBE_ID_INVALID", "This YouTube video id is not valid.");
			return;
		}
		// YouTube IDs use the visible IFrame player. Regular media stays on Media3.
		++youtubeResolveGeneration;
		youtubeStreams.clear();
		youtubeStreamIndex = -1;
		youtubeEmbedTried = false;
		youtubeReady = false;
		startYouTubeEmbed(YouTubeResume.get(this, youtubeVideoId));
	}

	private void onYouTubeStreamsResolved(int generation, java.util.List<YouTubeStream> streams) {
		if (generation != youtubeResolveGeneration || youtubeScreenGone()) return;
		
		youtubeStreams.clear();
		if (streams != null) {
			youtubeStreams.addAll(YouTubeParser.rank(streams, preferredYouTubeHeight(), youtubeSafeModeDevice()));
		}
		
		if (youtubeStreams.isEmpty()) {
			// The add-on is down or returned nothing: the embed can still play it.
			startYouTubeEmbed(YouTubeResume.get(this, youtubeVideoId));
			return;
		}
		
		playYouTubeStreamAt(0, YouTubeResume.get(this, youtubeVideoId), true);
	}
	
	private void playYouTubeStreamAt(int index, double startSeconds, boolean playWhenReady) {
		if (youtubeScreenGone() || index < 0 || index >= youtubeStreams.size()) return;
		
		YouTubeStream stream = youtubeStreams.get(index);
		
		if (stream.isEmbed()) {
			youtubeStreamIndex = index;
			startYouTubeEmbed(startSeconds);
			return;
		}
		
		youtubeStreamIndex = index;
		youtubeEmbedMode = false;
		applyYouTubeRequestHeaders(stream);
		
		playbackUrl = stream.url;
		playbackType = stream.hls && !stream.url.toLowerCase(Locale.US).contains(".m3u8")
		? "hls"
		: "youtube";
		
		updatePlayerMetadata();
		youtubeReady = false;
		youtubeFirstFrame = false;
		Log.i(TAG, "YT_DIAG direct stream #" + index + " " + stream.displayLabel()
		+ " risky=" + stream.riskyCodec + " hls=" + stream.hls
		+ " safeMode=" + youtubeSafeModeDevice() + " sdk=" + Build.VERSION.SDK_INT);
		setPlaybackStatus("Opening video…", true);
		
		if (startSeconds > 5.0 && mediaPlayer.getPositionSeconds() > 0.0) {
			mediaPlayer.replaceSourceAtSeconds(playbackUrl, startSeconds, playWhenReady);
		} else {
			mediaPlayer.play(playbackUrl);
			if (startSeconds > 5.0) mediaPlayer.seekToSeconds(startSeconds);
			if (!playWhenReady) mediaPlayer.pause();
		}
	}
	
	private void applyYouTubeRequestHeaders(YouTubeStream stream) {
		if (youtubeHttpFactory == null) return;
		
		java.util.HashMap<String, String> properties = new java.util.HashMap<>();
		String userAgent = YOUTUBE_USER_AGENT;
		
		for (java.util.Map.Entry<String, String> entry : stream.headers.entrySet()) {
			if ("user-agent".equalsIgnoreCase(entry.getKey())) {
				userAgent = entry.getValue();
			} else {
				properties.put(entry.getKey(), entry.getValue());
			}
		}
		
		youtubeHttpFactory.setUserAgent(userAgent);
		youtubeHttpFactory.setDefaultRequestProperties(properties);
	}
	
	private void startYouTubeEmbed(double startSeconds) {
		if (youtubeScreenGone()) return;
		
		youtubeEmbedMode = true;
		youtubeEmbedTried = true;
		playbackType = "youtube";
		Log.i(TAG, "YT_DIAG embed fallback webview=" + webViewVersionLabel()
		+ " safeMode=" + youtubeSafeModeDevice() + " sdk=" + Build.VERSION.SDK_INT);
		
		updatePlayerMetadata();
		youtubeReady = false;
		setPlaybackStatus("Opening YouTube player…", true);
		
		try {
			mediaPlayer.playYouTubeEmbed(youtubeVideoId, startSeconds);
			// Tells you at a glance which engine is playing (direct streams show e.g. 720p \u2022 AVC1).
			binding.videoMetadata.setText("YouTube player \u2022 WebView " + webViewVersionLabel());
		} catch (Throwable t) {
			Log.e(TAG, "YouTube embed unavailable", t);
			showStreamError(
			"YOUTUBE_EMBED_UNAVAILABLE",
			"Streamix could not open the YouTube player on this device."
			);
		}
	}
	
	private void handleYouTubePlaybackError(PlaybackException error) {
		if (youtubeScreenGone()) return;
		
		double position = mediaPlayer.getPositionSeconds();
		
		// 403/410 = the URL is tied to the add-on server's IP or has expired.
		// Every direct URL from that answer will fail the same way: go to the embed.
		boolean urlRejected = false;
		Throwable cause = error != null ? error.getCause() : null;
		if (cause instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
			int code = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) cause).responseCode;
			urlRejected = code == 403 || code == 410 || code == 401;
		}
		
		int next = youtubeStreamIndex + 1;
		
		if (urlRejected) {
			next = -1;
			for (int i = 0; i < youtubeStreams.size(); i++) {
				if (youtubeStreams.get(i).isEmbed()) {
					next = i;
					break;
				}
			}
		}
		
		if (next >= 0 && next < youtubeStreams.size()) {
			Log.w(TAG, "YouTube stream " + youtubeStreamIndex + " failed, trying " + next);
			playYouTubeStreamAt(next, position, true);
			return;
		}
		
		if (!youtubeEmbedTried) {
			startYouTubeEmbed(position);
			return;
		}
		
		showStreamError(
		error != null ? error.getErrorCodeName() : "YOUTUBE_PLAYBACK_ERROR",
		"This YouTube video could not be played."
		);
	}
	
	private void switchYouTubeStream(int index) {
		if (youtubeScreenGone() || index < 0 || index >= youtubeStreams.size()) return;
		
		boolean wasPlaying = !mediaPlayer.isPaused();
		double position = mediaPlayer.getPositionSeconds();
		
		playYouTubeStreamAt(index, position, wasPlaying);
	}
	
	private String getYouTubeQualityLabel() {
		if (youtubeEmbedMode) return "YouTube";
		if (youtubeStreamIndex >= 0 && youtubeStreamIndex < youtubeStreams.size()) {
			return youtubeStreams.get(youtubeStreamIndex).displayLabel();
		}
		return "Auto";
	}
	
	private String buildYouTubeMetaLine() {
		StringBuilder meta = new StringBuilder();
		if (!youtubeChannel.isEmpty()) meta.append(youtubeChannel);
		if (meta.length() > 0) meta.append(" • ");
		meta.append("YouTube");
		return meta.toString();
	}
	
	private void renderYouTubeQualityDetail(final PlayerSettingsPanelUi ui) {
		if (ui == null || ui.options == null) return;
		
		boolean onlyEmbed = true;
		for (YouTubeStream stream : youtubeStreams) {
			if (stream.isDirect()) onlyEmbed = false;
		}
		
		if (youtubeStreams.isEmpty() || onlyEmbed) {
			ui.options.addView(createSettingsRow(
			"YouTube player",
			"Plays inside Streamix • quality is chosen by YouTube",
			null,
			true,
			false,
			null
			));
			return;
		}
		
		for (int i = 0; i < youtubeStreams.size(); i++) {
			final int index = i;
			YouTubeStream stream = youtubeStreams.get(i);
			
			boolean selected = stream.isEmbed()
			? youtubeEmbedMode
			: (!youtubeEmbedMode && index == youtubeStreamIndex);
			
			String title = stream.isEmbed() ? "YouTube player" : stream.displayLabel();
			String subtitle = stream.isEmbed()
			? "Plays inside Streamix • quality is chosen by YouTube"
			: (stream.hls ? "Adaptive stream" : "Direct stream");
			
			ui.options.addView(createSettingsRow(
			title,
			subtitle,
			null,
			selected,
			false,
			v -> dismissPlayerSettingsPanel(ui, new Runnable() {
				@Override
				public void run() {
					switchYouTubeStream(index);
				}
			})
			));
		}
	}
	
	/*
	 * Loading UI: until the first real frame/duration arrives the "Opening…" card
	 * stays up untouched (no toggling). After that, short stalls are ignored and a
	 * "Buffering" card only appears for stalls longer than 800 ms. This is what
	 * removes the flicker caused by googlevideo's frequent tiny re-buffers.
	 */
	private boolean youtubeReady = false;
	private volatile boolean youtubeFirstFrame = false;
	
	/** TVs and Android 9 or older: the devices where YouTube sound-without-picture happens. */
	private boolean youtubeSafeModeDevice() {
		return isTvDevice || Build.VERSION.SDK_INT <= Build.VERSION_CODES.P;
	}
	
	/** Version of the system WebView, or "unknown". Shown in the header and logged. */
	private String webViewVersionLabel() {
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
				android.content.pm.PackageInfo info = android.webkit.WebView.getCurrentWebViewPackage();
				if (info != null && info.versionName != null) return info.versionName;
			}
		} catch (Throwable ignored) {
		}
		return "unknown";
	}
	private final Handler youtubeUiHandler = new Handler(Looper.getMainLooper());
	
	private final Runnable youtubeShowBufferingRunnable = new Runnable() {
		@Override
		public void run() {
			if (binding == null || youtubeScreenGone() || !youtubeReady) return;
			binding.bufferingText.setText("Buffering");
			binding.bufferingContainer.setVisibility(View.VISIBLE);
			binding.playPauseButton.setVisibility(View.INVISIBLE);
		}
	};
	
	private void handleYouTubeBuffering(boolean buffering) {
		if (binding == null) return;
		youtubeUiHandler.removeCallbacks(youtubeShowBufferingRunnable);
		
		if (!youtubeReady) return;
		
		if (buffering) {
			youtubeUiHandler.postDelayed(youtubeShowBufferingRunnable, 800L);
		} else {
			binding.bufferingContainer.setVisibility(View.GONE);
			binding.playPauseButton.setVisibility(View.VISIBLE);
		}
	}
	
	private void markYouTubeReady() {
		if (youtubeReady || binding == null) return;
		youtubeReady = true;
		youtubeUiHandler.removeCallbacks(youtubeShowBufferingRunnable);
		binding.bufferingContainer.setVisibility(View.GONE);
		binding.playPauseButton.setVisibility(View.VISIBLE);
		
		if (!youtubeEmbedMode) {
			youtubeUiHandler.removeCallbacks(youtubeNoPictureCheck);
			youtubeUiHandler.postDelayed(youtubeNoPictureCheck, 2500L);
			youtubeUiHandler.removeCallbacks(youtubeNoFrameCheck);
			youtubeUiHandler.postDelayed(youtubeNoFrameCheck, 6000L);
		}
	}
	
	/*
	 * Some devices (mostly TVs) cannot decode a stream's video codec. ExoPlayer then
	 * plays the audio alone without any error. If there is still no video format
	 * 2.5 s after the stream became ready, treat it as a failure and move on to the
	 * next stream, and finally to the YouTube player.
	 */
	private final Runnable youtubeNoPictureCheck = new Runnable() {
		@Override
		public void run() {
			if (youtubeScreenGone() || youtubeEmbedMode || !youtubeReady) return;
			ExoPlayer exo = mediaPlayer.getPlayer();
			if (exo == null) return;
			
			if (exo.getVideoFormat() == null) {
				Log.w(TAG, "YouTube stream has audio but no decodable video; trying the next one");
				handleYouTubePlaybackError(null);
			}
		}
	};
	
	/*
	 * Second line of defence. The decoder can claim a video format (so getVideoFormat() is not
	 * null) and still never draw a frame: sound plays, the screen stays black. If playback is
	 * running but no frame has been rendered 6 s after the stream became ready, move on.
	 */
	private final Runnable youtubeNoFrameCheck = new Runnable() {
		@Override
		public void run() {
			if (youtubeScreenGone() || youtubeEmbedMode || !youtubeReady || youtubeFirstFrame) return;
			ExoPlayer exo = mediaPlayer.getPlayer();
			if (exo == null || !exo.isPlaying()) return;
			
			Log.w(TAG, "YT_DIAG audio is playing but no video frame was rendered; trying the next stream");
			handleYouTubePlaybackError(null);
		}
	};
	
	private String youtubePosterForHistory() {
		if (posterUrl != null && !posterUrl.isEmpty()) return posterUrl;
		return backdropUrl == null ? "" : backdropUrl;
	}
	
	private void maybeSaveYouTubeResume(double position, double duration) {
		if (!youtubePlayback) return;
		
		long now = SystemClock.elapsedRealtime();
		if (now - youtubeLastResumeSaveElapsed < 5000L) return;
		youtubeLastResumeSaveElapsed = now;
		
		YouTubeResume.save(
		this,
		youtubeVideoId,
		videoTitle,
		youtubeChannel,
		youtubePosterForHistory(),
		(long) position,
		(long) duration
		);
	}
	
	private void saveYouTubeResumeNow() {
		if (!youtubePlayback || mediaPlayer == null || !youtubeReady) return;
		
		YouTubeResume.save(
		this,
		youtubeVideoId,
		videoTitle,
		youtubeChannel,
		youtubePosterForHistory(),
		mediaPlayer.getPositionSeconds().longValue(),
		mediaPlayer.getDurationSeconds().longValue()
		);
	}
	
	// ------------------------------------------------------------
	// YouTube IFrame engine (fallback). Lives inside player_container and is
	// driven by StreamixMedia3Player, so the real controller works unchanged.
	// ------------------------------------------------------------
	
	private final class StreamixYouTubeEmbed {
		private StreamixYouTubePlayerHost host;
		private boolean active, scrubbing, resumeAfterScrub;
		private String videoId = "";
		private double position, duration, loadedFraction, speed = 1.0;
		private boolean paused = true;

		boolean isActive() { return active; }
		boolean isPaused() { return paused; }
		double position() { return position; }
		double duration() { return duration; }
		double speed() { return speed; }
		double bufferedAhead() { return Math.max(0, duration * loadedFraction - position); }

		void start(String id, double seconds, boolean autoplay) {
			if (host == null) {
				host = new StreamixYouTubePlayerHost(PlayerActivity.this, PlayerActivity.this,
					new StreamixYouTubePlayerHost.Listener() {
						@Override public void onReady() {
							if (!active) return;
							host.speed(speed);
						}
						@Override public void onState(PlayerConstants.PlayerState state) {
							if (!active) return;
							PlaybackListener listener = mediaPlayer == null ? null : mediaPlayer.listener;
							switch (state) {
								case PLAYING:
									markYouTubeReady();
									if (speed != 1.0 && host != null) host.speed(speed);
									setPausedState(false);
									if (listener != null) listener.onBufferingChanged(false, 100);
									break;
								case PAUSED:
								case VIDEO_CUED:
									markYouTubeReady();
									setPausedState(true);
									if (listener != null) listener.onBufferingChanged(false, 100);
									break;
								case BUFFERING:
									if (listener != null) listener.onBufferingChanged(true, 0);
									break;
								case ENDED:
									setPausedState(true);
									saveYouTubeResumeNow();
									if (listener != null) listener.onBufferingChanged(false, 100);
									break;
								default: break;
							}
						}
						@Override public void onTime(float s) {
							if (active && !scrubbing && !Float.isNaN(s) && !Float.isInfinite(s)) position = Math.max(0, s);
						}
						@Override public void onDuration(float s) {
							if (active && !Float.isNaN(s) && !Float.isInfinite(s)) duration = Math.max(0, s);
						}
						@Override public void onLoadedFraction(float f) {
							if (active && !Float.isNaN(f) && !Float.isInfinite(f)) loadedFraction = Math.max(0, Math.min(1, f));
						}
						@Override public void onFailure(String reason) {
							if (!active) return;
							active = false;
							showYouTubeLibraryFailure(reason, videoId, position);
						}
					});
			}
			videoId = id;
			position = Math.max(0, seconds);
			duration = loadedFraction = 0;
			paused = true;
			scrubbing = false;
			active = true;
			host.start(binding.playerContainer, binding.playerView, id, (float) position, autoplay);
		}
		void restartAt(double seconds, boolean autoplay) { start(videoId, seconds, autoplay); }
		void play() { if (host != null) host.play(); }
		void pause() { if (host != null) host.pause(); }
		void seekTo(double seconds) {
			position = Math.max(0, duration > 0 ? Math.min(duration, seconds) : seconds);
			if (host != null) host.seek((float) position);
		}
		void setSpeed(double value) {
			speed = Math.max(0.25, Math.min(2, value));
			if (host != null) host.speed(speed);
		}
		void beginScrub() {
			if (scrubbing) return;
			scrubbing = true;
			resumeAfterScrub = !paused;
			if (resumeAfterScrub) pause();
		}
		void endScrub() {
			if (!scrubbing) return;
			scrubbing = false;
			if (resumeAfterScrub) play();
		}
		private void setPausedState(boolean value) {
			paused = value;
			if (mediaPlayer != null && mediaPlayer.lastPaused != value) {
				mediaPlayer.lastPaused = value;
				if (mediaPlayer.listener != null) mediaPlayer.listener.onPauseChanged(value);
			}
		}
		void deactivate() {
			active = false;
			if (host != null) host.release();
		}
		void destroy() { deactivate(); host = null; }
	}

	private void showYouTubeLibraryFailure(String reason, String id, double position) {
		if (youtubeScreenGone()) return;
		Log.w(TAG, "YT_DIAG iframe failure " + reason);
		if (binding != null) binding.bufferingContainer.setVisibility(View.GONE);
		String message = reason.contains("NOT_PLAYABLE_IN_EMBEDDED")
			? "The owner does not allow embedded playback."
			: reason.contains("NOT_FOUND") ? "This video is unavailable."
			: reason.contains("MISSING_HTTP_REFERER") ? "YouTube could not identify this app's embedded player."
			: reason.contains("LAYOUT_ZERO") ? "The TV could not size the YouTube player."
			: "The YouTube player could not start. Check the connection or try again.";
		new android.app.AlertDialog.Builder(this)
			.setTitle("YouTube playback")
			.setMessage(message)
			.setPositiveButton("Retry", (dialog, which) -> startYouTubeEmbed(position))
			.setNeutralButton("Open app", (dialog, which) -> {
				try {
					android.net.Uri uri = android.net.Uri.parse("https://www.youtube.com/watch")
						.buildUpon().appendQueryParameter("v", id).build();
					startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW, uri), "Open video with"));
					finish();
				} catch (android.content.ActivityNotFoundException e) {
					showStreamError("YOUTUBE_APP_MISSING", "No app can open this video.");
				}
			})
			.setNegativeButton("Back", (dialog, which) -> closeStreamixPlayer())
			.setOnCancelListener(dialog -> closeStreamixPlayer())
			.show();
	}

	private void readStreamixIntent() {
		Intent intent = getIntent();
		
		if (isExternalVideoIntent(intent)) {
			readExternalVideoIntent(intent);
			return;
		}
		
		if (intent != null) {
			String youtubeIdExtra = intent.getStringExtra(YouTubePlayerLauncher.EXTRA_VIDEO_ID);
			if (youtubeIdExtra != null && !youtubeIdExtra.trim().isEmpty()) {
				readYouTubeIntent(intent, youtubeIdExtra.trim());
				return;
			}
		}
		
		Bundle extras = intent != null ? intent.getExtras() : null;
		
		if (extras != null) {
			Object rawTmdbId = extras.get("tmdb_id");
			
			if (rawTmdbId instanceof Number) {
				tmdbId = ((Number) rawTmdbId).longValue();
			} else if (rawTmdbId != null) {
				try {
					tmdbId = Long.parseLong(String.valueOf(rawTmdbId).trim());
				} catch (Exception e) {
					tmdbId = 0L;
				}
			}
		}
		
		String value;
		
		if (intent != null) {
			localStreamingPlayback =
			intent.getBooleanExtra(
			"streamix_local_streaming",
			false
			);
			
			value =
			intent.getStringExtra(
			"imdb_id"
			);
			
			if (value == null || value.trim().isEmpty()) {
				value =
				intent.getStringExtra(
				"imdbId"
				);
			}
			
			localImdbId =
			normalizeLocalImdbId(
			value
			);
			
			value =
			intent.getStringExtra(
			"streamix_preload_key"
			);
			
			if (value != null) {
				localPreloadKey =
				value.trim();
			}
		}
		
		if (intent != null) {
			offlinePlayback =
			intent.getBooleanExtra(
			"offline_playback",
			false
			);
			
			value =
			intent.getStringExtra(
			"local_path"
			);
			
			if (value != null) {
				offlineLocalPath =
				value.trim();
			}
			
			value =
			intent.getStringExtra(
			"download_id"
			);
			
			if (value != null) {
				offlineDownloadId =
				value.trim();
			}
			
			value =
			intent.getStringExtra(
			"offline_quality"
			);
			
			if (value != null) {
				offlineQuality =
				value.trim();
			}
		}
		
		if (intent != null) {
			offlineLanPlayback =
			intent.getBooleanExtra(
			"offline_lan_playback",
			false
			);
			
			value = intent.getStringExtra("offline_lan_url");
			if (value != null) offlineLanUrl = value.trim();
			
			value = intent.getStringExtra("offline_lan_progress_url");
			if (value != null) offlineLanProgressUrl = value.trim();
			
			value = intent.getStringExtra("offline_mime_type");
			if (value != null) offlineLanMimeType = value.trim();
			
			value = intent.getStringExtra("offline_file_name");
			if (value != null) offlineLanFileName = value.trim();
			
			if (offlineLanPlayback) offlinePlayback = true;
		}
		
		value = intent != null ? intent.getStringExtra("media_type") : null;
		if (value != null && !value.trim().isEmpty()) {
			mediaType = value.trim().toLowerCase(Locale.US);
		}
		
		if ("film".equals(mediaType)) mediaType = "movie";
		
		if ("series".equals(mediaType)
		|| "show".equals(mediaType)
		|| "tvshow".equals(mediaType)
		|| "tv_show".equals(mediaType)) {
			mediaType = "tv";
		}
		
		value = intent != null ? intent.getStringExtra("title") : null;
		if (value != null) videoTitle = value.trim();
		
		value = intent != null ? intent.getStringExtra("release_date") : null;
		if (value != null) releaseDate = value.trim();
		
		value = intent != null ? intent.getStringExtra("release_year") : null;
		if (value != null) releaseYear = value.trim();
		
		value = intent != null ? intent.getStringExtra("poster_url") : null;
		if (value != null) posterUrl = value.trim();
		
		value = intent != null ? intent.getStringExtra("backdrop_url") : null;
		if (value != null) backdropUrl = value.trim();
		
		if (intent != null) {
			pendingInitialResumeSeconds =
			Math.max(
			0.0,
			intent.getDoubleExtra(
			"resume_seconds",
			intent.getIntExtra("resume_seconds", 0)
			)
			);
		}
		
		value = intent != null ? intent.getStringExtra("selected_quality") : null;
		if (value != null && !value.trim().isEmpty()) {
			requestedQuality = normalizeRequestedQuality(value);
		}
		
		value = intent != null ? intent.getStringExtra("content_rating") : null;
		if (value != null && !value.trim().isEmpty()) {
			contentRating = value.trim();
		}
		
		if (intent != null) {
			seasonNumber =
			intent.getIntExtra(
			"season_number",
			-1
			);
			
			episodeNumber =
			intent.getIntExtra(
			"episode_number",
			0
			);
			
			episodeTmdbId =
			intent.getIntExtra(
			"episode_tmdb_id",
			0
			);
			
			value =
			intent.getStringExtra(
			"season_name"
			);
			
			if (value != null) {
				seasonName =
				value.trim();
			}
			
			value =
			intent.getStringExtra(
			"episode_title"
			);
			
			if (value != null) {
				episodeTitle =
				value.trim();
			}
			
			value =
			intent.getStringExtra(
			"episode_air_date"
			);
			
			if (value != null) {
				episodeAirDate =
				value.trim();
			}
			
			value =
			intent.getStringExtra(
			"episode_still_url"
			);
			
			if (value != null) {
				episodeStillUrl =
				value.trim();
			}
		}
		
		seriesMode =
		"tv".equalsIgnoreCase(mediaType)
		&& seasonNumber >= 0
		&& episodeNumber > 0;
		
		if (offlinePlayback) {
			playbackType = "offline";
			engine = "local";
			
			String normalizedOfflineQuality =
			normalizeRequestedQuality(
			offlineQuality
			);
			
			if (!"auto".equals(normalizedOfflineQuality)) {
				requestedQuality =
				normalizedOfflineQuality;
				
				selectedQuality =
				normalizedOfflineQuality;
				
				sourceQuality =
				normalizedOfflineQuality;
				
				autoQualitySelected =
				false;
			}
		}
		
		if (videoTitle.isEmpty()) {
			videoTitle = "Unknown title";
		}
		
		if (releaseYear.isEmpty() && releaseDate.length() >= 4) {
			String possibleYear = releaseDate.substring(0, 4);
			if (possibleYear.matches("\\d{4}")) {
				releaseYear = possibleYear;
			}
		}
		
		Log.d(TAG, "TMDb ID: " + tmdbId);
		Log.d(TAG, "Media type: " + mediaType);
		Log.d(TAG, "Title: " + videoTitle);
		Log.d(TAG, "Requested quality: " + requestedQuality);
		
		if (localStreamingPlayback) {
			Log.d(
			TAG,
			"Local streaming requested imdb="
			+ (localImdbId.isEmpty() ? "missing" : localImdbId)
			+ " preloadKey="
			+ (localPreloadKey.isEmpty() ? "missing" : localPreloadKey)
			);
		}
		
		if (offlinePlayback) {
			Log.d(
			TAG,
			offlineLanPlayback
			? "Offline LAN playback requested: " + offlineLanUrl
			: "Offline playback requested: " + offlineLocalPath
			);
		}
		
		if (seriesMode) {
			Log.d(
			TAG,
			"Episode: S" +
			seasonNumber +
			"E" +
			episodeNumber +
			" / TMDb " +
			episodeTmdbId
			);
		}
	}
	
	
	private boolean isExternalVideoIntent(
	Intent intent
	) {
		if (intent == null) {
			return false;
		}
		
		if (!Intent.ACTION_VIEW.equals(intent.getAction())) {
			return false;
		}
		
		Uri uri = intent.getData();
		
		if (uri == null) {
			return false;
		}
		
		String scheme = uri.getScheme();
		
		return
		"content".equalsIgnoreCase(scheme)
		||
		"file".equalsIgnoreCase(scheme);
	}
	
	
	private void readExternalVideoIntent(
	Intent intent
	) {
		externalPlayback = true;
		offlinePlayback = false;
		
		externalPlaybackUri =
		intent != null
		? intent.getData()
		: null;
		
		externalMimeType =
		intent != null && intent.getType() != null
		? intent.getType().trim()
		: "";
		
		mediaType = "external";
		seriesMode = false;
		seasonNumber = -1;
		episodeNumber = 0;
		episodeTmdbId = 0;
		
		playbackType = "external";
		engine = "local";
		streamId = "";
		playlistUrl = "";
		playbackUrl = "";
		
		availableQualityOptions.clear();
		defaultSourceId = "";
		currentSourceId = "";
		autoQualitySelected = false;
		selectedQuality = "Original";
		sourceQuality = "";
		
		String displayName =
		getExternalVideoDisplayName(
		externalPlaybackUri
		);
		
		fileName = displayName;
		videoTitle = stripVideoExtension(displayName);
		
		if (
		videoTitle == null
		|| videoTitle.trim().isEmpty()
		) {
			videoTitle = "External video";
		}
		
		Log.d(
		TAG,
		"External video ACTION_VIEW: "
		+ externalPlaybackUri
		+ " / "
		+ externalMimeType
		);
	}
	
	
	private String getExternalVideoDisplayName(
	Uri uri
	) {
		if (uri == null) {
			return "External video";
		}
		
		String result = null;
		
		if (
		"content".equalsIgnoreCase(
		uri.getScheme()
		)
		) {
			android.database.Cursor cursor = null;
			
			try {
				cursor =
				getContentResolver().query(
				uri,
				new String[] {
					android.provider.OpenableColumns.DISPLAY_NAME
				},
				null,
				null,
				null
				);
				
				if (
				cursor != null
				&& cursor.moveToFirst()
				) {
					int index =
					cursor.getColumnIndex(
					android.provider.OpenableColumns.DISPLAY_NAME
					);
					
					if (index >= 0) {
						result = cursor.getString(index);
					}
				}
				
			} catch (Exception e) {
				Log.w(
				TAG,
				"Unable to read external video display name",
				e
				);
				
			} finally {
				if (cursor != null) {
					cursor.close();
				}
			}
		}
		
		if (
		result == null
		|| result.trim().isEmpty()
		) {
			result = uri.getLastPathSegment();
		}
		
		if (
		result == null
		|| result.trim().isEmpty()
		) {
			result = "External video";
		}
		
		return result.trim();
	}
	
	
	private String stripVideoExtension(
	String name
	) {
		if (name == null) {
			return "External video";
		}
		
		String value = name.trim();
		int dot = value.lastIndexOf('.');
		
		if (
		dot > 0
		&& dot < value.length() - 1
		) {
			return value.substring(0, dot);
		}
		
		return value;
	}
	
	
	private void startExternalPlayback() {
		if (!externalPlayback) return;
		if (externalPlaybackUri == null) {
			showStreamError("EXTERNAL_URI_MISSING", "The selected video could not be opened.");
			return;
		}
		try {
			String scheme = externalPlaybackUri.getScheme();
			if ("content".equalsIgnoreCase(scheme)) {
				// DefaultDataSource understands content:// URIs directly.
				playbackUrl = externalPlaybackUri.toString();
			} else if ("file".equalsIgnoreCase(scheme)) {
				String path = externalPlaybackUri.getPath();
				if (path == null || path.trim().isEmpty()) {
					throw new FileNotFoundException("File path is empty");
				}
				File file = new File(path);
				if (!file.isFile() || !file.canRead()) {
					throw new FileNotFoundException("Video file is unavailable");
				}
				playbackUrl = file.getAbsolutePath();
			} else {
				showStreamError("EXTERNAL_SCHEME_UNSUPPORTED", "Streamix cannot open this type of video source.");
				return;
			}
			playbackType = "external";
			engine = "local";
			streamId = "";
			playlistUrl = "";
			updatePlayerMetadata();
			setPlaybackStatus("Opening video…", true);
			if (mediaPlayer != null) mediaPlayer.play(playbackUrl);
		} catch (SecurityException e) {
			Log.e(TAG, "Permission denied for external video", e);
			showStreamError("EXTERNAL_PERMISSION_DENIED", "Streamix does not have permission to read this video.");
		} catch (FileNotFoundException e) {
			Log.e(TAG, "External video is unavailable", e);
			showStreamError("EXTERNAL_FILE_MISSING", "The selected video is no longer available.");
		} catch (Exception e) {
			Log.e(TAG, "Unable to open external video", e);
			showStreamError("EXTERNAL_OPEN_FAILED", "Streamix could not open this video.");
		}
	}
	
	private void closeExternalPlaybackDescriptor() {
		if (externalParcelFileDescriptor == null) {
			return;
		}
		
		try {
			externalParcelFileDescriptor.close();
		} catch (Exception e) {
			Log.w(
			TAG,
			"Unable to close external video descriptor",
			e
			);
		}
		
		externalParcelFileDescriptor = null;
	}
	
	
	private void updatePlayerMetadata() {
		if (binding == null) return;
		
		StringBuilder meta =
		new StringBuilder();
		
		/*
* Make the video surface visibly series-aware.
*/		
		if (seriesMode) {
			
			meta.append(
			"S" +
			seasonNumber +
			" E" +
			episodeNumber
			);
			
			if (
			episodeTitle != null &&
			!episodeTitle.trim().isEmpty()
			) {
				meta.append(
				" • " +
				episodeTitle.trim()
				);
			}
			
		} else if (
		releaseYear != null &&
		!releaseYear.trim().isEmpty()
		) {
			
			meta.append(
			releaseYear.trim()
			);
		}
		
		if (
		sourceQuality != null &&
		!sourceQuality.trim().isEmpty()
		) {
			
			if (meta.length() > 0) {
				meta.append(" • ");
			}
			
			meta.append(
			displayQualityLabel(
			sourceQuality
			)
			);
		}
		
		if (
		playbackType != null &&
		!playbackType.trim().isEmpty()
		) {
			
			if (meta.length() > 0) {
				meta.append(" • ");
			}
			
			meta.append(
			"offline".equalsIgnoreCase(
			playbackType
			)
			? "Offline"
			: (
			"external".equalsIgnoreCase(
			playbackType
			)
			? "External"
			: (
			"hls".equalsIgnoreCase(
			playbackType
			)
			? "HLS"
			: "Stream"
			)
			)
			);
		}
		
		if (meta.length() == 0) {
			meta.append("Streamix");
		}
		
		binding.videoMetadata.setText(
		youtubePlayback ? buildYouTubeMetaLine() : meta.toString()
		);
		
		if (youtubePlayback) {
			binding.qualityValue.setText(
			getYouTubeQualityLabel()
			);
		} else if (externalPlayback) {
			binding.qualityValue.setText(
			"Original"
			);
			
		} else if (offlinePlayback) {
			String offlineDisplayQuality =
			!sourceQuality.trim().isEmpty()
			? sourceQuality
			: selectedQuality;
			
			binding.qualityValue.setText(
			displayQualityLabel(
			offlineDisplayQuality
			)
			);
			
		} else {
			binding.qualityValue.setText(
			autoQualitySelected
			? "Auto"
			: displayQualityLabel(
			selectedQuality
			)
			);
		}
		
		if (seriesMode) {
			
			binding.seriesValue.setText(
			"S" +
			seasonNumber +
			" E" +
			episodeNumber
			);
		}
	}
	
	
	private String normalizeRequestedQuality(String qualityValue) {
		if (qualityValue == null) return "auto";
		
		String value = qualityValue
		.trim()
		.toLowerCase(Locale.US)
		.replace("p", "");
		
		if ("4k".equals(value) || "uhd".equals(value) || "2160".equals(value)) return "2160";
		if ("1080".equals(value)) return "1080";
		if ("720".equals(value)) return "720";
		if ("480".equals(value)) return "480";
		if ("420".equals(value)) return "420";
		if ("360".equals(value)) return "360";
		if ("320".equals(value)) return "320";
		
		return "auto";
	}
	
	
	private String displayQualityLabel(String quality) {
		String normalized = normalizeRequestedQuality(quality);
		
		if ("2160".equals(normalized)) return "4K";
		if ("auto".equals(normalized)) return "Auto";
		
		return normalized + "p";
	}
	
	
	private void startOfflinePlayback() {
		if (!offlinePlayback) return;
		
		if (offlineLanPlayback) {
			if (offlineLanUrl == null || !offlineLanUrl.trim().startsWith("http://")) {
				showStreamError("OFFLINE_LAN_URL_MISSING", "The phone's local playback URL is unavailable.");
				return;
			}
			playbackType = "offline_lan";
			engine = "phone_lan";
			streamId = "";
			playlistUrl = "";
			playbackUrl = offlineLanUrl.trim();
			mimeType =
			offlineLanMimeType == null
			? ""
			: offlineLanMimeType.trim();
			fileName = offlineLanFileName == null ? "" : offlineLanFileName.trim();
			availableQualityOptions.clear();
			updatePlayerMetadata();
			setPlaybackStatus("Opening download from phone…", true);
			if (mediaPlayer != null) mediaPlayer.play(playbackUrl);
			return;
		}
		
		if (offlineLocalPath == null || offlineLocalPath.trim().isEmpty()) {
			showStreamError("OFFLINE_FILE_MISSING", "The downloaded file path is unavailable.");
			return;
		}
		File localFile = new File(offlineLocalPath.trim());
		if (!localFile.isFile() || !localFile.canRead()) {
			showStreamError("OFFLINE_FILE_MISSING", "The downloaded video is no longer available on this device.");
			return;
		}
		if (!isStreamixOfflineFile(localFile)) {
			showStreamError("OFFLINE_FILE_INVALID", "Streamix cannot open this offline file.");
			return;
		}
		playbackType = "offline";
		engine = "local";
		streamId = "";
		playlistUrl = "";
		playbackUrl = localFile.getAbsolutePath();
		fileName = localFile.getName();
		availableQualityOptions.clear();
		updatePlayerMetadata();
		setPlaybackStatus("Opening offline video…", true);
		if (mediaPlayer != null) mediaPlayer.play(playbackUrl);
	}

	private boolean isStreamixOfflineFile(
	File file
	) {
		if (file == null) {
			return false;
		}
		
		try {
			File moviesDirectory =
			getExternalFilesDir(
			Environment.DIRECTORY_MOVIES
			);
			
			if (moviesDirectory == null) {
				return false;
			}
			
			File streamixDirectory =
			new File(
			moviesDirectory,
			"Streamix"
			);
			
			String allowedRoot =
			streamixDirectory
			.getCanonicalPath();
			
			String candidate =
			file
			.getCanonicalPath();
			
			return candidate.equals(
			allowedRoot
			)
			|| candidate.startsWith(
			allowedRoot
			+ File.separator
			);
			
		} catch (Exception e) {
			Log.e(
			TAG,
			"Unable to validate offline path",
			e
			);
			
			return false;
		}
	}
	
	

	private int getConfiguredSeekSeconds() {
		return StreamixSettings.getSeekSeconds(this);
	}

	private boolean openResolvedStreamInExternalPlayer(
	String url
	) {
		if (url == null || url.trim().isEmpty()) {
			return false;
		}

		try {
			Intent intent = new Intent(Intent.ACTION_VIEW);
			intent.setDataAndType(Uri.parse(url.trim()), "video/*");
			intent.addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT);

			if (intent.resolveActivity(getPackageManager()) == null) {
				return false;
			}

			startActivity(Intent.createChooser(intent, "Play with"));
			return true;
		} catch (Exception error) {
			Log.w(TAG, "Unable to open external player", error);
			return false;
		}
	}

	// ============================================================
	// LOCAL STREAMING ENGINE
	// ============================================================

	private boolean isCellularNetworkActive() {
		try {
			ConnectivityManager manager =
			(ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
			if (manager == null) return false;
			Network network = manager.getActiveNetwork();
			if (network == null) return false;
			NetworkCapabilities caps = manager.getNetworkCapabilities(network);
			if (caps == null) return false;
			return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
			&& !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
			&& !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
		} catch (Exception ignored) {
			return false;
		}
	}

	private void startLocalStreamingPlayback() {

		if (
		offlinePlayback
		|| externalPlayback
		|| !localStreamingPlayback
		|| playerClosing
		) {
			return;
		}

		if (
		!StreamixSettings.isMobileDataAllowed(this)
		&& isCellularNetworkActive()
		) {
			showStreamError(
			"MOBILE_DATA_DISABLED",
			"Streaming on mobile data is disabled in Streamix Settings."
			);
			return;
		}

		if (localImdbId.isEmpty()) {
			if (tmdbId > 0L && tmdbId <= Integer.MAX_VALUE) {
				localPlaybackWaitingForImdb = true;
				setPlaybackStatus(
					"Resolving title identity…",
					true
				);
				ensureCurrentImdbIdentity();
				return;
			}

			showStreamError(
				"IMDB_ID_MISSING",
				"This title has no IMDb ID and no usable TMDB ID, so Streamix cannot resolve add-on sources."
			);
			return;
		}

		localPlaybackWaitingForImdb = false;

		localPlaybackReleased = false;
		settingsExternalPlayerOpened = false;
		localAutomaticFallbackRunning = false;
		localAutomaticFallbackAttempts = 0;
		localFailedSourceIds.clear();
		localPrepareStartedElapsed =
		SystemClock.elapsedRealtime();

		if (localPreloadKey.isEmpty()) {
			localPreloadKey =
			buildLocalPreloadKey();
		}

		setPlaybackStatus(
		"Preparing local stream…",
		true
		);

		if (
		tryClaimPreparedLocalPlayback(
		true
		)
		) {
			return;
		}

		PlaybackPreloader.State state =
		PlaybackPreloader.snapshot();

		if (
		state != null
		&& localPreloadKey.equals(
		state.getMediaKey()
		)
		&& (
		PlaybackPreloader.State.STATUS_SEARCHING.equals(
		state.getStatus()
		)
		|| PlaybackPreloader.State.STATUS_PREPARING.equals(
		state.getStatus()
		)
		)
		) {
			Log.d(
			TAG,
			"Local preload already running; PlayerActivity is waiting for it."
			);

			scheduleLocalPreloadPoll();
			return;
		}

		beginLocalPrepareForCurrentMedia();
	}


	private void beginLocalPrepareForCurrentMedia() {

		final int generation =
		++localPrepareGeneration;

		final String type =
		seriesMode
		? "series"
		: "movie";

		final String videoId =
		buildLocalVideoId(
		seasonNumber,
		episodeNumber
		);

		if (videoId.isEmpty()) {
			showStreamError(
			"LOCAL_VIDEO_ID_MISSING",
			"Unable to build the local add-on video ID."
			);
			return;
		}

		localPreloadKey =
		PlaybackPreloader.prepare(
		this,
		type,
		videoId,
		videoTitle,
		seriesMode ? seasonNumber : 0,
		seriesMode ? episodeNumber : 0,
		posterUrl,
		new PlaybackPreloader.Callback() {
			@Override
			public void onState(
			PlaybackPreloader.State state
			) {
				if (
				generation !=
				localPrepareGeneration
				|| playerClosing
				) {
					return;
				}

				handleLocalPreloadState(
				state
				);
			}
		}
		);
	}


	private void handleLocalPreloadState(
	PlaybackPreloader.State state
	) {

		if (state == null) {
			return;
		}

		String status =
		state.getStatus();

		if (
		PlaybackPreloader.State.STATUS_READY.equals(
		status
		)
		) {
			if (
			!tryClaimPreparedLocalPlayback(
			true
			)
			) {
				showStreamError(
				"LOCAL_PRELOAD_CLAIM_FAILED",
				"The local stream became ready but could not be claimed."
				);
			}
			return;
		}

		if (
		PlaybackPreloader.State.STATUS_SEARCHING.equals(
		status
		)
		) {
			setPlaybackStatus(
			"Finding local sources…",
			true
			);
			scheduleLocalPreloadPoll();
			return;
		}

		if (
		PlaybackPreloader.State.STATUS_PREPARING.equals(
		status
		)
		) {
			setPlaybackStatus(
			"Preparing "
			+ localPreloadQualityText(
			state
			)
			+ " stream…",
			true
			);
			scheduleLocalPreloadPoll();
			return;
		}

		if (
		PlaybackPreloader.State.STATUS_NO_ADDONS.equals(
		status
		)
		) {
			localPlaybackHandler.removeCallbacks(
			localPreloadPollRunnable
			);
			showStreamError(
			"NO_STREAMING_ADDONS",
			"No streaming add-ons are installed."
			);
			return;
		}

		if (
		PlaybackPreloader.State.STATUS_NO_SOURCES.equals(
		status
		)
		) {
			localPlaybackHandler.removeCallbacks(
			localPreloadPollRunnable
			);
			showStreamError(
			"NO_LOCAL_SOURCES",
			state.getMessage()
			);
			return;
		}

		if (
		PlaybackPreloader.State.STATUS_ERROR.equals(
		status
		)
		) {
			localPlaybackHandler.removeCallbacks(
			localPreloadPollRunnable
			);
			showStreamError(
			"LOCAL_PRELOAD_ERROR",
			state.getMessage()
			);
		}
	}


	private void scheduleLocalPreloadPoll() {

		localPlaybackHandler.removeCallbacks(
		localPreloadPollRunnable
		);

		localPlaybackHandler.postDelayed(
		localPreloadPollRunnable,
		LOCAL_PREPARE_POLL_MS
		);
	}


	private final Runnable localPreloadPollRunnable =
	new Runnable() {
		@Override
		public void run() {

			if (
			playerClosing
			|| !localStreamingPlayback
			) {
				return;
			}

			if (
			SystemClock.elapsedRealtime()
			- localPrepareStartedElapsed
			> LOCAL_PREPARE_TIMEOUT_MS
			) {
				localPrepareGeneration++;
				PlaybackPreloader.releaseNow(
				PlayerActivity.this,
				localPreloadKey
				);
				showStreamError(
				"LOCAL_PRELOAD_TIMEOUT",
				"Local source preparation is taking too long. Please try another source or try again."
				);
				return;
			}

			if (
			tryClaimPreparedLocalPlayback(
			true
			)
			) {
				return;
			}

			PlaybackPreloader.State state =
			PlaybackPreloader.snapshot();

			if (
			state == null
			|| !localPreloadKey.equals(
			state.getMediaKey()
			)
			) {
				beginLocalPrepareForCurrentMedia();
				return;
			}

			String status =
			state.getStatus();

			if (
			PlaybackPreloader.State.STATUS_SEARCHING.equals(
			status
			)
			|| PlaybackPreloader.State.STATUS_PREPARING.equals(
			status
			)
			) {
				scheduleLocalPreloadPoll();
				return;
			}

			if (
			PlaybackPreloader.State.STATUS_READY.equals(
			status
			)
			) {
				if (
				!tryClaimPreparedLocalPlayback(
				true
				)
				) {
					scheduleLocalPreloadPoll();
				}
				return;
			}

			/*
			 * snapshot() becomes idle after a failed speculative Details
			 * request. Start a Player-owned attempt so final no-source/error
			 * states are delivered directly to this Activity.
			 */
			if (
			PlaybackPreloader.State.STATUS_IDLE.equals(
			status
			)
			) {
				beginLocalPrepareForCurrentMedia();
			}
		}
	};


	private boolean tryClaimPreparedLocalPlayback(
	boolean startPlayer
	) {

		if (
		localPreloadKey == null
		|| localPreloadKey.isEmpty()
		) {
			return false;
		}

		LocalTorrentPlaybackResolver.PlaybackResult result =
		PlaybackPreloader.claim(
		localPreloadKey
		);

		if (
		result == null
		|| result.getPlaybackUrl() == null
		|| result.getPlaybackUrl().trim().isEmpty()
		) {
			return false;
		}

		localPlaybackHandler.removeCallbacks(
		localPreloadPollRunnable
		);

		localPlaybackResult =
		result;

		localPlaybackOwnedByPreloader =
		true;

		localPlaybackReleased =
		false;

		captureLocalDiscoveredSources(
		localPreloadKey
		);

		applyLocalPlaybackResult(
		result,
		startPlayer,
		0.0,
		true
		);

		Log.d(
		TAG,
		"LOCAL_PLAYBACK_CLAIMED source="
		+ (
		result.getSource() != null
		? result.getSource().getDisplayTitle()
		: "unknown"
		)
		+ " torrent="
		+ result.isTorrent()
		);

		return true;
	}


	private void applyLocalPlaybackResult(
	LocalTorrentPlaybackResolver.PlaybackResult result,
	boolean startPlayer,
	double seekSeconds,
	boolean playWhenReady
	) {

		if (result == null) {
			return;
		}

		StreamSource source =
		result.getSource();

		playbackLeaseId = "";
		playbackHeartbeatIntervalMs = 60000L;
		streamRequestRunning = false;
		switchRequestRunning = false;
		remoteRecoveryRunning = false;

		playbackUrl =
		result.getPlaybackUrl() != null
		? result.getPlaybackUrl().trim()
		: "";

		playlistUrl = "";
		mimeType = "";

		if (result.isDebrid()) {
			playbackType =
			"debrid_direct";

			engine =
			"real-debrid";

			streamId =
			result.getDebrid() != null
			? result.getDebrid().getTorrentId()
			: "";

			fileName =
			result.getDebrid() != null
			? result.getDebrid().getFileName()
			: "";
		} else if (result.isTorrent()) {
			playbackType =
			"local_torrent";

			String serverBase =
			result.getTorrent() != null
			? result.getTorrent().getServerBaseUrl()
			: "";

			engine =
			serverBase.contains("127.0.0.1")
			? "torrserver-local"
			: "torrserver-private";

			streamId =
			result.getHash();

			fileName =
			result.getFileName();
		} else {
			playbackType =
			"addon_direct";

			engine =
			"addon-direct";

			streamId =
			source != null
			? source.getStableKey()
			: "";

			fileName =
			source != null
			? source.getFilename()
			: "";
		}

		if (source != null) {
			sourceQuality =
			source.getQualityLabel();

			currentSourceId =
			source.getStableKey();
		}

		refreshLocalQualityOptions();
		updatePlayerMetadata();

		if (
		startPlayer
		&& StreamixSettings.PLAYER_EXTERNAL.equals(
			StreamixSettings.getDefaultPlayer(this)
		)
		&& !settingsExternalPlayerOpened
		) {
			if (openResolvedStreamInExternalPlayer(playbackUrl)) {
				settingsExternalPlayerOpened = true;
				setPlaybackStatus(
				"Playing in external player…",
				false
				);
				return;
			}
		}

		if (
		startPlayer
		&& mediaPlayer != null
		) {
			setPlaybackStatus(
			"Opening local stream…",
			true
			);

			if (seekSeconds > 0.0) {
				mediaPlayer.replaceSourceAtSeconds(
				playbackUrl,
				seekSeconds,
				playWhenReady
				);
			} else {
				mediaPlayer.play(
				playbackUrl
				);

				if (!playWhenReady) {
					mediaPlayer.pause();
				}
			}
		}
	}


	private void captureLocalDiscoveredSources(
	String mediaKey
	) {

		localDiscoveredSources.clear();

		List<StreamSource> sources =
		PlaybackPreloader.getSources(
		mediaKey
		);

		if (sources != null) {
			localDiscoveredSources.addAll(
			sources
			);
		}

		refreshLocalQualityOptions();
	}


	private void refreshLocalQualityOptions() {

		if (!localStreamingPlayback) {
			return;
		}

		availableQualityOptions.clear();

		LinkedHashSet<String> qualities =
		new LinkedHashSet<String>();

		for (
		StreamSource source
		: localDiscoveredSources
		) {
			if (source == null) {
				continue;
			}

			String normalized =
			normalizeRequestedQuality(
			source.getQualityLabel()
			);

			if (
			"auto".equals(
			normalized
			)
			|| qualities.contains(
			normalized
			)
			) {
				continue;
			}

			qualities.add(
			normalized
			);

			HashMap<String, String> option =
			new HashMap<String, String>();

			option.put(
			"quality",
			normalized
			);
			option.put(
			"label",
			displayQualityLabel(
			normalized
			)
			);
			option.put(
			"sourceId",
			source.getStableKey()
			);
			option.put(
			"codec",
			cleanQualityMetadata(
			source.getCodec()
			)
			);
			option.put(
			"releaseType",
			cleanQualityMetadata(
			source.getReleaseType()
			)
			);

			availableQualityOptions.add(
			option
			);
		}

		if (
		!localDiscoveredSources.isEmpty()
		) {
			defaultSourceId =
			localDiscoveredSources.get(0)
			.getStableKey();
		}
	}


	private StreamSource findLocalSourceByStableKey(
	String stableKey
	) {

		if (
		stableKey == null
		|| stableKey.trim().isEmpty()
		) {
			return null;
		}

		for (
		StreamSource source
		: localDiscoveredSources
		) {
			if (
			source != null
			&& stableKey.equals(
			source.getStableKey()
			)
			) {
				return source;
			}
		}

		return null;
	}


	private void switchLocalStreamSource(
	final StreamSource source,
	final String qualityValue,
	final String qualityLabel,
	final boolean autoSelection
	) {

		if (
		source == null
		|| localSourceSwitchRunning
		|| playerClosing
		) {
			return;
		}

		if (
		source.getStableKey().equals(
		currentSourceId
		)
		&& mediaPlayer != null
		) {
			autoQualitySelected =
			autoSelection;

			selectedQuality =
			autoSelection
			? "auto"
			: normalizeRequestedQuality(
			qualityValue
			);

			binding.qualityValue.setText(
			autoSelection
			? "Auto"
			: qualityLabel
			);

			return;
		}

		savePlaybackProgressNow(
		false
		);

		Double currentPosition =
		mediaPlayer != null
		? mediaPlayer.getPositionSeconds()
		: null;

		final double seekSeconds =
		currentPosition != null
		? Math.max(
			0.0,
			currentPosition
			)
		: 0.0;

		final boolean resume =
		mediaPlayer == null
		|| !mediaPlayer.isPaused();

		if (mediaPlayer != null) {
			mediaPlayer.pause();
		}

		localSourceSwitchRunning =
		true;

		setPlaybackStatus(
		"Switching to "
		+ qualityLabel
		+ "…",
		true
		);

		TorrServerFileResolver.MediaContext mediaContext =
		new TorrServerFileResolver.MediaContext(
		videoTitle,
		seriesMode ? "series" : "movie",
		seriesMode ? seasonNumber : 0,
		seriesMode ? episodeNumber : 0,
		posterUrl
		);

		LocalTorrentPlaybackResolver.resolve(
		this,
		source,
		mediaContext,
		new LocalTorrentPlaybackResolver.Callback() {
			@Override
			public void onSuccess(
			LocalTorrentPlaybackResolver.PlaybackResult result
			) {
				localSourceSwitchRunning =
				false;

				LocalTorrentPlaybackResolver.PlaybackResult old =
				localPlaybackResult;

				boolean oldOwnedByPreloader =
				localPlaybackOwnedByPreloader;

				localPlaybackResult =
				result;

				localPlaybackOwnedByPreloader =
				false;

				autoQualitySelected =
				autoSelection;

				selectedQuality =
				autoSelection
				? "auto"
				: normalizeRequestedQuality(
				qualityValue
				);

				applyLocalPlaybackResult(
				result,
				true,
				seekSeconds,
				resume
				);

				binding.qualityValue.setText(
				autoSelection
				? "Auto"
				: qualityLabel
				);

				releasePreviousLocalResult(
				old,
				oldOwnedByPreloader,
				result
				);
			}

			@Override
			public void onError(
			String error
			) {
				localSourceSwitchRunning =
				false;

				setPlaybackStatus(
				"",
				false
				);

				if (
				mediaPlayer != null
				&& resume
				) {
					mediaPlayer.resume();
				}

				showStreamError(
				"LOCAL_QUALITY_SWITCH_FAILED",
				error
				);
			}
		}
		);
	}


	private void switchToEpisodeLocally(
	final Episode target
	) {

		if (
		target == null
		|| episodeSwitchRunning
		|| localSourceSwitchRunning
		|| playerClosing
		) {
			return;
		}

		if (localImdbId.isEmpty()) {
			showStreamError(
			"IMDB_ID_MISSING",
			"This series does not currently include an IMDb ID for local episode playback."
			);
			return;
		}

		if (
		target.seasonNumber < 0
		|| target.episodeNumber <= 0
		) {
			return;
		}

		savePlaybackProgressNow(
		false
		);

		if (mediaPlayer != null) {
			mediaPlayer.pause();
		}

		episodeSwitchRunning =
		true;
		
		localAutomaticFallbackRunning = false;
		localAutomaticFallbackAttempts = 0;
		localFailedSourceIds.clear();

		updateSeriesControls();

		setPlaybackStatus(
		"Preparing S"
		+ target.seasonNumber
		+ " E"
		+ target.episodeNumber
		+ " locally…",
		true
		);

		final int generation =
		++localPrepareGeneration;

		final String videoId =
		localImdbId
		+ ":"
		+ target.seasonNumber
		+ ":"
		+ target.episodeNumber;

		localPrepareStartedElapsed =
		SystemClock.elapsedRealtime();

		localPreloadKey =
		PlaybackPreloader.prepare(
		this,
		"series",
		videoId,
		videoTitle,
		target.seasonNumber,
		target.episodeNumber,
		posterUrl,
		new PlaybackPreloader.Callback() {
			@Override
			public void onState(
			PlaybackPreloader.State state
			) {
				if (
				generation !=
				localPrepareGeneration
				|| playerClosing
				) {
					return;
				}

				if (
				state != null
				&& state.isReady()
				) {
					LocalTorrentPlaybackResolver.PlaybackResult result =
					PlaybackPreloader.claim(
					localPreloadKey
					);

					if (result == null) {
						episodeSwitchRunning =
						false;
						updateSeriesControls();
						showStreamError(
						"LOCAL_EPISODE_CLAIM_FAILED",
						"Unable to claim the prepared episode."
						);
						return;
					}

					localPlaybackResult =
					result;

					localPlaybackOwnedByPreloader =
					true;

					localPlaybackReleased =
					false;

					applyEpisodeForPlayback(
					target,
					false
					);

					captureLocalDiscoveredSources(
					localPreloadKey
					);

					autoQualitySelected =
					true;
					selectedQuality =
					"auto";

					applyLocalPlaybackResult(
					result,
					true,
					0.0,
					true
					);

					episodeSwitchRunning =
					false;
					updateSeriesControls();
					return;
				}

				if (
				state != null
				&& (
				PlaybackPreloader.State.STATUS_NO_ADDONS.equals(
				state.getStatus()
				)
				|| PlaybackPreloader.State.STATUS_NO_SOURCES.equals(
				state.getStatus()
				)
				|| PlaybackPreloader.State.STATUS_ERROR.equals(
				state.getStatus()
				)
				)
				) {
					episodeSwitchRunning =
					false;
					updateSeriesControls();
					showStreamError(
					"LOCAL_EPISODE_FAILED",
					state.getMessage()
					);
				}
			}
		}
		);
	}


	private void handleLocalPlaybackError(
	PlaybackException error
	) {

		if (playerClosing) {
			return;
		}

		String code =
		error != null
		? error.getErrorCodeName()
		: "LOCAL_PLAYBACK_ERROR";

		Log.w(
		TAG,
		"Local Media3 failure "
		+ code
		+ " attempt="
		+ localRecoveryAttempts
		);

		if (
		isRecoverableNetworkError(
		error
		)
		&& !isNetworkCurrentlyAvailable()
		) {
			handleRecoverableNetworkPlayerError(
			error
			);
			return;
		}

		if (
		isTvDevice
		&& mediaPlayer != null
		&& looksLikeAudioOrDecoderError(
		error
		)
		&& mediaPlayer.trySelectTvCompatibleAudioTrack(
		true
		)
		) {
			Double pos =
			mediaPlayer.getPositionSeconds();

			boolean resume =
			!mediaPlayer.isPaused();

			mediaPlayer.retryAtSeconds(
			pos != null ? pos : 0.0,
			resume
			);
			return;
		}

		/*
		 * Internet is still up but localhost timed out. That normally means
		 * TorrServer is starving on this swarm, not that the phone is offline.
		 * Try another ranked source before retrying the same one.
		 */
		if (
		isRecoverableNetworkError(
		error
		)
		&& isNetworkCurrentlyAvailable()
		&& tryAutomaticLocalSourceFallback()
		) {
			return;
		}
		
		beginLocalPlaybackRecovery(
		error,
		mediaPlayer == null
		|| !mediaPlayer.isPaused()
		);
	}


	private boolean tryAutomaticLocalSourceFallback() {

		if (
		!StreamixSettings.isAutoSourceFallback(this)
		|| playerClosing
		|| localAutomaticFallbackRunning
		|| localSourceSwitchRunning
		|| localDiscoveredSources.size() < 2
		|| localAutomaticFallbackAttempts
		>= MAX_LOCAL_AUTOMATIC_FALLBACKS
		) {
			return false;
		}

		if (
		currentSourceId != null
		&& !currentSourceId.trim().isEmpty()
		) {
			localFailedSourceIds.add(
			currentSourceId
			);
		}

		StreamSource next =
		findNextAutomaticLocalFallbackSource();

		if (next == null) {
			return false;
		}

		Double position =
		mediaPlayer != null
		? mediaPlayer.getPositionSeconds()
		: null;

		double seekSeconds =
		position != null
		? Math.max(
			0.0,
			position
			)
		: 0.0;

		boolean resume =
		mediaPlayer == null
		|| !mediaPlayer.isPaused();

		attemptAutomaticLocalFallback(
		next,
		seekSeconds,
		resume
		);

		return true;
	}


	private StreamSource findNextAutomaticLocalFallbackSource() {

		for (
		StreamSource source
		: localDiscoveredSources
		) {

			if (source == null) {
				continue;
			}

			String sourceId =
			source.getStableKey();

			if (
			sourceId == null
			|| sourceId.trim().isEmpty()
			|| sourceId.equals(
				currentSourceId
				)
			|| localFailedSourceIds.contains(
				sourceId
				)
			) {
				continue;
			}

			return source;
		}

		return null;
	}


	private void attemptAutomaticLocalFallback(
	final StreamSource source,
	final double seekSeconds,
	final boolean resume
	) {

		if (
		source == null
		|| playerClosing
		|| localAutomaticFallbackAttempts
		>= MAX_LOCAL_AUTOMATIC_FALLBACKS
		) {
			return;
		}

		localAutomaticFallbackAttempts++;
		localAutomaticFallbackRunning = true;
		localSourceSwitchRunning = true;

		if (mediaPlayer != null) {
			mediaPlayer.pause();
		}

		String quality =
		source.getQualityLabel();

		if (
		quality == null
		|| quality.trim().isEmpty()
		) {
			quality = "alternate";
		}

		setPlaybackStatus(
		"Trying another "
		+ quality
		+ " source…",
		true
		);

		TorrServerFileResolver.MediaContext mediaContext =
		new TorrServerFileResolver.MediaContext(
		videoTitle,
		seriesMode ? "series" : "movie",
		seriesMode ? seasonNumber : 0,
		seriesMode ? episodeNumber : 0,
		posterUrl
		);

		LocalTorrentPlaybackResolver.resolve(
		this,
		source,
		mediaContext,
		new LocalTorrentPlaybackResolver.Callback() {
			@Override
			public void onSuccess(
			LocalTorrentPlaybackResolver.PlaybackResult result
			) {
				if (playerClosing) {
					LocalTorrentPlaybackResolver.release(
					result
					);
					return;
				}

				localAutomaticFallbackRunning = false;
				localSourceSwitchRunning = false;
				localRecoveryAttempts = 0;

				LocalTorrentPlaybackResolver.PlaybackResult old =
				localPlaybackResult;

				boolean oldOwnedByPreloader =
				localPlaybackOwnedByPreloader;

				localPlaybackResult =
				result;

				localPlaybackOwnedByPreloader =
				false;

				autoQualitySelected = true;
				selectedQuality = "auto";

				binding.qualityValue.setText(
				"Auto"
				);

				applyLocalPlaybackResult(
				result,
				true,
				seekSeconds,
				resume
				);

				releasePreviousLocalResult(
				old,
				oldOwnedByPreloader,
				result
				);
			}


			@Override
			public void onError(
			String error
			) {
				localAutomaticFallbackRunning = false;
				localSourceSwitchRunning = false;

				String failedId =
				source.getStableKey();

				if (
				failedId != null
				&& !failedId.trim().isEmpty()
				) {
					localFailedSourceIds.add(
					failedId
					);
				}

				StreamSource next =
				findNextAutomaticLocalFallbackSource();

				if (
				next != null
				&& localAutomaticFallbackAttempts
				< MAX_LOCAL_AUTOMATIC_FALLBACKS
				) {
					attemptAutomaticLocalFallback(
					next,
					seekSeconds,
					resume
					);
					return;
				}

				showStreamError(
				"LOCAL_SOURCE_ERROR",
				error != null
				&& !error.trim().isEmpty()
				? error
				: "The available torrent sources are currently too slow to stream reliably."
				);
			}
		}
		);
	}


	private void beginLocalPlaybackRecovery(
	final PlaybackException error,
	final boolean resumeAfter
	) {

		if (
		playerClosing
		|| mediaPlayer == null
		) {
			return;
		}

		if (
		!isNetworkCurrentlyAvailable()
		) {
			networkAvailable =
			false;
			networkRecoveryPending =
			true;
			resumeWhenNetworkReturns =
			resumeAfter;
			showNetworkWaitingUi(
			"No network • waiting"
			);
			return;
		}

		if (
		localRecoveryAttempts >=
		MAX_LOCAL_RECOVERY_ATTEMPTS
		) {
			String message =
			error != null
			&& error.getMessage() != null
			? error.getMessage()
			: "This local source could not be recovered. Try another quality.";

			showStreamError(
			error != null
			? error.getErrorCodeName()
			: "LOCAL_SOURCE_ERROR",
			message
			);
			return;
		}

		localRecoveryAttempts++;

		Double pos =
		mediaPlayer.getPositionSeconds();

		final double seek =
		Math.max(
		networkRecoveryPositionMs / 1000.0,
		pos != null ? pos : 0.0
		);

		setPlaybackStatus(
		"Recovering local stream…",
		true
		);

		mediaPlayer.pause();

		localPlaybackHandler.postDelayed(
		new Runnable() {
			@Override
			public void run() {
				if (
				playerClosing
				|| mediaPlayer == null
				|| playbackUrl == null
				|| playbackUrl.trim().isEmpty()
				) {
					return;
				}

				networkRecoveryPending =
				false;
				networkRecoveryPositionMs =
				0L;
				resumeWhenNetworkReturns =
				false;

				mediaPlayer.replaceSourceAtSeconds(
				playbackUrl,
				seek,
				resumeAfter
				);
			}
		},
		2500L
		);
	}


	private String buildLocalPreloadKey() {

		String videoId =
		buildLocalVideoId(
		seasonNumber,
		episodeNumber
		);

		if (videoId.isEmpty()) {
			return "";
		}

		return PlaybackPreloader.buildKey(
		seriesMode ? "series" : "movie",
		videoId,
		seriesMode ? seasonNumber : 0,
		seriesMode ? episodeNumber : 0
		);
	}


	private String buildLocalVideoId(
	int season,
	int episode
	) {

		if (localImdbId.isEmpty()) {
			return "";
		}

		if (seriesMode) {
			if (
			season < 0
			|| episode <= 0
			) {
				return "";
			}

			return localImdbId
			+ ":"
			+ season
			+ ":"
			+ episode;
		}

		return localImdbId;
	}


	private String normalizeLocalImdbId(
	String value
	) {

		if (value == null) {
			return "";
		}

		String clean =
		value.trim()
		.toLowerCase(
		Locale.US
		);

		return clean.matches(
		"^tt\\d+$"
		)
		? clean
		: "";
	}


	private String localPreloadQualityText(
	PlaybackPreloader.State state
	) {

		if (
		state != null
		&& state.getRecommendedSource() != null
		) {
			String quality =
			state.getRecommendedSource()
			.getQualityLabel();

			if (
			quality != null
			&& !quality.trim().isEmpty()
			) {
				return quality.trim();
			}
		}

		return "local";
	}


	private void releasePreviousLocalResult(
	LocalTorrentPlaybackResolver.PlaybackResult old,
	boolean oldOwnedByPreloader,
	LocalTorrentPlaybackResolver.PlaybackResult replacement
	) {

		if (
		old == null
		|| old == replacement
		) {
			return;
		}

		if (oldOwnedByPreloader) {
			PlaybackPreloader.releaseClaimedPlayback();
		} else {
			LocalTorrentPlaybackResolver.release(
			old
			);
		}
	}


	private void releaseLocalStreamingOwnership() {

		if (
		localPlaybackReleased
		|| !localStreamingPlayback
		) {
			return;
		}

		localPlaybackReleased =
		true;

		localPrepareGeneration++;

		localPlaybackHandler.removeCallbacksAndMessages(
		null
		);

		if (localPlaybackOwnedByPreloader) {
			PlaybackPreloader.releaseClaimedPlayback();
		} else if (localPlaybackResult != null) {
			LocalTorrentPlaybackResolver.release(
			localPlaybackResult
			);

			/*
			 * A previous claimed preload may still exist after a manual
			 * quality change. Clear it as well.
			 */
			PlaybackPreloader.releaseClaimedPlayback();
		} else if (
			localPreloadKey != null
			&& !localPreloadKey.isEmpty()
		) {
			PlaybackPreloader.releaseNow(
			this,
			localPreloadKey
			);
		}

		localPlaybackResult =
		null;

		localPlaybackOwnedByPreloader =
		false;

		localDiscoveredSources.clear();
		localFailedSourceIds.clear();
		localAutomaticFallbackRunning = false;
		localAutomaticFallbackAttempts = 0;
	}


	private void initializePlaybackLeaseClient() {
		if (offlinePlayback || externalPlayback || localStreamingPlayback) return;
		if (playbackApi == null) playbackApi = new StreamixAccountApiClient(this);
	}
	
	private JSONObject buildPlaybackRequestBody() throws Exception {
		JSONObject body = new JSONObject();
		String deviceId = StreamixSession.getOrCreateInstallationDeviceId(this);
		if (deviceId == null || deviceId.trim().isEmpty()) {
			throw new Exception("Stable device identity is unavailable.");
		}
		body.put("device_id", deviceId.trim());
		body.put("playback_session_id", playbackSessionId);
		body.put("media_type", mediaType);
		body.put("tmdb_id", tmdbId);
		body.put("title", videoTitle);
		body.put("quality", requestedQuality);
		if (seriesMode) {
			body.put("season_number", seasonNumber);
			body.put("episode_number", episodeNumber);
			if (episodeTmdbId > 0) body.put("episode_tmdb_id", episodeTmdbId);
			if (episodeTitle != null && !episodeTitle.trim().isEmpty()) body.put("episode_title", episodeTitle.trim());
		}
		return body;
	}

	private JSONObject buildEpisodePlaybackRequestBody(
	Episode target
	) throws Exception {
		if (target == null) {
			throw new Exception("Episode information is unavailable.");
		}

		/*
		 * IMPORTANT:
		 * Episode transitions use the SAME /playback/start contract as
		 * initial playback. The playbackSessionId therefore stays stable.
		 *
		 * /playback/{leaseId}/switch is reserved for source/quality changes.
		 */
		JSONObject body = buildPlaybackRequestBody();

		body.put("media_type", "tv");
		body.put("tmdb_id", tmdbId);
		body.put("title", videoTitle);
		body.put("quality", requestedQuality);
		body.put("season_number", target.seasonNumber);
		body.put("episode_number", target.episodeNumber);

		if (target.id > 0) {
			body.put("episode_tmdb_id", target.id);
		} else {
			body.remove("episode_tmdb_id");
		}

		if (target.name != null && !target.name.trim().isEmpty()) {
			body.put("episode_title", target.name.trim());
		} else {
			body.remove("episode_title");
		}

		/*
		 * Keep the Android request identical to the web app contract that is
		 * already proven in production. Do not append decorative TMDB fields
		 * (for example episode_air_date) to /playback/start because stricter
		 * backend validation may reject fields that are not part of the playback
		 * request schema.
		 */
		return body;
	}

	
	private void startStreamRequest() {
		if (localStreamingPlayback) {
			startLocalStreamingPlayback();
			return;
		}
		if (offlinePlayback || externalPlayback || streamRequestRunning) return;
		if (tmdbId <= 0L) {
			showStreamError("VALIDATION_ERROR", "Invalid TMDb movie ID.");
			return;
		}
		if (videoTitle == null || videoTitle.trim().length() < 2) {
			showStreamError("VALIDATION_ERROR", "Movie title is unavailable.");
			return;
		}
		if (!StreamixSession.isLoggedIn(this)) {
			showStreamError("AUTH_REQUIRED", "Please sign in before streaming.");
			return;
		}
		initializePlaybackLeaseClient();
		if (playbackApi == null) return;
		
		final JSONObject body;
		try {
			body = buildPlaybackRequestBody();
		} catch (Exception e) {
			showStreamError("REQUEST_BUILD_ERROR", e.getMessage());
			return;
		}
		
		streamRequestRunning = true;
		setPlaybackStatus("Finding the best source…", true);
		playbackApi.startPlayback(body, new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				streamRequestRunning = false;
				remoteRecoveryAttempts = 0;
				if (applyPlaybackLeasePayload(result, false, true)) {
					startPlaybackHeartbeatLoop();
				}
			}
			
			@Override
			public void onError(String error) {
				streamRequestRunning = false;
				showStreamError(extractMachineCode(error, "STREAM_REQUEST_FAILED"),
				stripMachineCode(error, "Unable to prepare this video for playback."));
			}
		});
	}
	
	private JSONObject playbackObject(JSONObject root) {
		if (root == null) return null;
		JSONObject playback = root.optJSONObject("playback");
		if (playback != null) return playback;
		JSONObject data = root.optJSONObject("data");
		if (data != null) {
			playback = data.optJSONObject("playback");
			if (playback != null) return playback;
		}
		return root;
	}
	
	private String jsonString(JSONObject object, String snake, String camel) {
		if (object == null) return "";
		String value = object.optString(snake, "").trim();
		if (value.isEmpty() && camel != null) value = object.optString(camel, "").trim();
		return value;
	}
	
	private boolean applyPlaybackLeasePayload(JSONObject root, boolean fromQualitySwitch, boolean startPlayer) {
		JSONObject payload = playbackObject(root);
		if (payload == null) {
			showStreamError("INVALID_SERVER_RESPONSE", "The Streamix API returned an invalid playback response.");
			return false;
		}
		
		String status = jsonString(payload, "status", "status");
		if (!status.isEmpty()
		&& !"active".equalsIgnoreCase(status)
		&& !"ready".equalsIgnoreCase(status)
		&& !"success".equalsIgnoreCase(status)) {
			showStreamError("INVALID_STREAM_STATUS", "The server did not return an active playback lease.");
			return false;
		}
		
		String newLeaseId = jsonString(payload, "lease_id", "leaseId");
		String newStreamId = jsonString(payload, "stream_id", "streamId");
		String newPlaybackType = jsonString(payload, "playback_type", "playbackType");
		String newPlaylistUrl = jsonString(payload, "playlist_url", "playlistUrl");
		String newPlaybackUrl = jsonString(payload, "manifest_url", "manifestUrl");
		if (newPlaybackUrl.isEmpty()) newPlaybackUrl = jsonString(payload, "playback_url", "playbackUrl");
		if ("hls".equalsIgnoreCase(newPlaybackType) && !newPlaylistUrl.isEmpty()) newPlaybackUrl = newPlaylistUrl;
		
		if (newLeaseId.isEmpty() && playbackLeaseId.isEmpty()) {
			showStreamError("PLAYBACK_LEASE_MISSING", "The server did not return a playback lease.");
			return false;
		}
		if (newStreamId.isEmpty() && streamId.isEmpty()) {
			showStreamError("STREAM_ID_MISSING", "The server did not return a media stream.");
			return false;
		}
		if (newPlaybackUrl.isEmpty()) {
			showStreamError("PLAYBACK_URL_MISSING", "The server did not return a signed playback URL.");
			return false;
		}
		
		if (!newLeaseId.isEmpty()) playbackLeaseId = newLeaseId;
		if (!newStreamId.isEmpty()) streamId = newStreamId;
		playbackType = newPlaybackType;
		playbackUrl = newPlaybackUrl;
		playlistUrl = newPlaylistUrl;
		engine = jsonString(payload, "engine", "engine");
		String newMime = jsonString(payload, "mime_type", "mimeType");
		if (!newMime.isEmpty()) mimeType = newMime;
		String newFile = jsonString(payload, "file_name", "fileName");
		if (!newFile.isEmpty()) fileName = newFile;
		
		int intervalSeconds = payload.optInt("heartbeat_interval_seconds",
		payload.optInt("heartbeatIntervalSeconds", 0));
		if (intervalSeconds > 0) playbackHeartbeatIntervalMs = Math.max(10000L, intervalSeconds * 1000L);
		
		String rq = jsonString(payload, "requested_quality", "requestedQuality");
		String sq = jsonString(payload, "selected_quality", "selectedQuality");
		String sourceQ = jsonString(payload, "source_quality", "sourceQuality");
		if (!rq.isEmpty()) requestedQuality = rq;
		if (!sq.isEmpty()) selectedQuality = sq;
		if (!sourceQ.isEmpty()) sourceQuality = sourceQ;
		
		parseAvailableQualitiesFromResponse(root, payload, !fromQualitySwitch);
		Log.d(TAG, "Playback lease active stream=" + streamId
		+ " lease=" + (playbackLeaseId.isEmpty() ? "missing" : "set")
		+ " engine=" + engine
		+ " heartbeatMs=" + playbackHeartbeatIntervalMs);
		// Deliberately never log the signed playback URL/token.
		updatePlayerMetadata();
		
		if (startPlayer && mediaPlayer != null) {
			setPlaybackStatus(fromQualitySwitch ? "Applying quality…" : "Opening stream…", true);
			if (fromQualitySwitch) {
				qualitySwitchPlaybackPending = true;
				qualitySwitchSawTimelineReset = false;
			}
			mediaPlayer.play(playbackUrl);
		}
		return true;
	}
	
	private void parseAvailableQualitiesFromResponse(JSONObject root, JSONObject payload, boolean captureDefaultSource) {
		JSONObject data = root != null ? root.optJSONObject("data") : null;
		JSONObject stream = root != null ? root.optJSONObject("stream") : null;
		JSONObject[] candidates = new JSONObject[]{root, payload, data, stream};
		for (JSONObject candidate : candidates) {
			if (candidate == null) continue;
			if (candidate.optJSONArray("availableQualities") != null || candidate.optJSONArray("available_qualities") != null) {
				parseAvailableQualities(candidate, captureDefaultSource);
				return;
			}
		}
	}
	
	private void startPlaybackHeartbeatLoop() {
		if (offlinePlayback || externalPlayback || localStreamingPlayback || playerClosing || playbackLeaseId.isEmpty()) return;
		playbackLeaseHandler.removeCallbacks(playbackHeartbeatRunnable);
		playbackLeaseHandler.postDelayed(playbackHeartbeatRunnable,
		Math.max(10000L, playbackHeartbeatIntervalMs));
	}
	
	private void scheduleHeartbeatRetry(long delayMs) {
		if (playerClosing || playbackLeaseId.isEmpty()) return;
		playbackLeaseHandler.removeCallbacks(playbackHeartbeatRunnable);
		playbackLeaseHandler.postDelayed(playbackHeartbeatRunnable, Math.max(3000L, delayMs));
	}
	
	private void sendPlaybackHeartbeat(final boolean forRecovery) {
		if (offlinePlayback || externalPlayback || localStreamingPlayback || playerClosing) return;
		if (playbackApi == null) initializePlaybackLeaseClient();
		if (playbackApi == null) return;
		if (playbackLeaseId == null || playbackLeaseId.trim().isEmpty()) {
			if (forRecovery) reacquirePlaybackForRecovery();
			return;
		}
		if (heartbeatRequestRunning) {
			if (forRecovery) playbackLeaseHandler.postDelayed(() -> sendPlaybackHeartbeat(true), 1000L);
			else scheduleHeartbeatRetry(5000L);
			return;
		}
		
		heartbeatRequestRunning = true;
		playbackApi.heartbeatPlayback(playbackLeaseId, new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				heartbeatRequestRunning = false;
				if (applyPlaybackLeasePayload(result, false, false)) {
					startPlaybackHeartbeatLoop();
					if (forRecovery) restorePlayerFromFreshSignedUrl();
				}
			}
			
			@Override
			public void onError(String error) {
				heartbeatRequestRunning = false;
				if (isLeaseExpiredError(error)) {
					if (forRecovery) reacquirePlaybackForRecovery();
					else {
						playbackLeaseId = "";
						reacquirePlaybackLeaseSilently();
					}
					return;
				}
				Log.w(TAG, "Playback heartbeat failed: " + safeLogError(error));
				scheduleHeartbeatRetry(HEARTBEAT_RETRY_MS);
				if (forRecovery) {
					playbackLeaseHandler.postDelayed(() -> reacquirePlaybackForRecovery(), 1200L);
				}
			}
		});
	}
	
	private void reacquirePlaybackLeaseSilently() {
		if (leaseRecoveryRunning || playerClosing || offlinePlayback || externalPlayback || localStreamingPlayback) return;
		if (playbackApi == null) initializePlaybackLeaseClient();
		if (playbackApi == null) return;
		final JSONObject body;
		try { body = buildPlaybackRequestBody(); }
		catch (Exception e) { scheduleHeartbeatRetry(HEARTBEAT_RETRY_MS); return; }
		leaseRecoveryRunning = true;
		playbackApi.startPlayback(body, new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override public void onSuccess(JSONObject result) {
				leaseRecoveryRunning = false;
				if (applyPlaybackLeasePayload(result, false, false)) startPlaybackHeartbeatLoop();
			}
			@Override public void onError(String error) {
				leaseRecoveryRunning = false;
				Log.w(TAG, "Silent lease reacquire failed: " + safeLogError(error));
				scheduleHeartbeatRetry(HEARTBEAT_RETRY_MS);
			}
		});
	}
	
	private boolean isLeaseExpiredError(String error) {
		String value = error != null ? error.toUpperCase(Locale.US) : "";
		return value.contains("PLAYBACK_LEASE_EXPIRED")
		|| value.contains("PLAYBACK_LEASE_NOT_ACTIVE")
		|| value.contains("NO LONGER ACTIVE");
	}
	
	private String extractMachineCode(String error, String fallback) {
		String value = error != null ? error.trim() : "";
		int colon = value.indexOf(':');
		if (colon > 0) {
			String code = value.substring(0, colon).trim();
			if (code.matches("[A-Z0-9_]+")) return code;
		}
		if (value.matches("[A-Z0-9_]+")) return value;
		return fallback;
	}
	
	private String stripMachineCode(String error, String fallback) {
		String value = error != null ? error.trim() : "";
		int colon = value.indexOf(':');
		if (colon > 0 && value.substring(0, colon).trim().matches("[A-Z0-9_]+")) {
			value = value.substring(colon + 1).trim();
		}
		return value.isEmpty() ? fallback : value;
	}
	
	private String safeLogError(String error) {
		if (error == null) return "unknown";
		// Server errors should not include signed playback URLs, but strip query
		// text defensively if a URL ever appears.
		return error.replaceAll("(https?://[^\\s?]+)\\?[^\\s]+", "$1?<redacted>");
	}
	
	private void setPlaybackStatus(String text, boolean showLoading) {
		if (binding == null) return;
		if (showLoading) {
			binding.bufferingText.setText(publicText(text));
			binding.bufferingContainer.setVisibility(View.VISIBLE);
			binding.playPauseButton.setVisibility(View.INVISIBLE);
		} else {
			binding.bufferingContainer.setVisibility(View.GONE);
			binding.playPauseButton.setVisibility(View.VISIBLE);
		}
	}
	
	private PlaybackException lastPlayerError;
private String inspectedUrl;

private String damagedUrl;
	private int damagedTries;
	private double damagedAt;

	/** A file that was playing and then reads as malformed usually got bad bytes: fetch them again. */
	private boolean recoverDamagedRead(PlaybackException error) {
		final String url = playbackUrl;
		if (error == null || error.errorCode != PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED) return false;
		if (playerClosing || mediaPlayer == null || url == null) return false;
		Double position = mediaPlayer.getPositionSeconds();
		double at = position != null ? position : 0.0;
		if (at < 1) return false; // failed while opening: the source check handles that
		if (!url.equals(damagedUrl) || Math.abs(at - damagedAt) > 60) damagedTries = 0;
		if (damagedTries >= 3) return false;
		damagedUrl = url;
		damagedAt = at;
		// Same spot first, then step over a part that is damaged in the file itself.
		double skip = new double[] {0, 5, 15}[damagedTries++];
		if (!localStreamingPlayback && StreamixSettings.getCacheMb(this) > 0) {
			try {
				getSharedMediaCache(this).removeResource(url);
			} catch (Exception ignored) {
			}
		}
		setPlaybackStatus("Reconnecting\u2026", true);
		mediaPlayer.replaceSourceAtSeconds(url, at + skip, true);
		return true;
	}

	/** Anything that looks like a link, address or host name never reaches the screen. */
	private static String publicText(String text) {
		if (text == null) return "";
		boolean leaks = java.util.regex.Pattern.compile(
				"(https?|magnet|rtsp|rtmp|ftp|file|content):|\\b\\d{1,3}(\\.\\d{1,3}){3}\\b"
				+ "|\\b[a-z0-9_-]+(\\.[a-z0-9_-]+)*\\.[a-z]{2,}\\b|localhost|failed to connect"
				+ "|unable to resolve|([0-9a-f]{0,4}:){3,}|/[\\w.-]+/",
				java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text).find();
		return leaks ? "Please check your connection or try another source." : text;
	}

	/** On "unsupported container", look at what the address really returns. */
private boolean inspectUnreadableSource(final PlaybackException error) {
	final String url = playbackUrl;
	if (error.errorCode != PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
			&& error.errorCode != PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED) return false;
	if (url == null || !url.startsWith("http") || url.equals(inspectedUrl) || mediaPlayer == null) return false;
	inspectedUrl = url;
	setPlaybackStatus("Checking source\u2026", true);
	new Thread() {
		@Override
		public void run() {
			String type = null;
			String found;
			java.net.HttpURLConnection c = null;
			try {
				c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
				c.setConnectTimeout(8000);
				c.setReadTimeout(20000);
				c.setRequestProperty("Range", "bytes=0-511");
				if (localStreamingPlayback) c.setRequestProperty("User-Agent", "Streamix-Local-TorrServer");
				int status = c.getResponseCode();
				String header = String.valueOf(c.getContentType());
				java.io.InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
				byte[] b = new byte[512];
				int n = 0;
				for (int r; in != null && n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r;
				String text = new String(b, 0, n, "UTF-8").replace("\uFEFF", "").trim();
				String lower = text.toLowerCase(Locale.US);
				if (status >= 400) {
					found = "The server answered HTTP " + status + ".";
				} else if (text.startsWith("#EXTM3U") || header.toLowerCase(Locale.US).contains("mpegurl")) {
					type = "hls";
					found = "HLS playlist";
				} else if (text.contains("<MPD")) {
					type = "dash";
					found = "DASH manifest";
				} else if (n == 0) {
					found = "The server sent an empty file.";
				} else if (text.startsWith("<")) {
					found = "The link opens a web page, not a video file.";
				} else if (text.startsWith("{") || lower.startsWith("error")) {
					found = "This source did not return a video. Try another source.";
				} else {
					found = "This video file is damaged or not supported. Try another quality or source.";
				}
			} catch (Exception e) {
				found = "Couldn\u2019t read from the server: " + e.getClass().getSimpleName();
			} finally {
				if (c != null) c.disconnect();
			}
			final String kind = type;
			final String result = found;
			runOnUiThread(new Runnable() {
				@Override
				public void run() {
					if (playerClosing || mediaPlayer == null || !url.equals(playbackUrl)) return;
					if (kind != null) {
						playbackType = kind;
						Double position = mediaPlayer.getPositionSeconds();
						mediaPlayer.replaceSourceAtSeconds(url, position != null ? position : 0.0, true);
					} else if (!localStreamingPlayback || !tryAutomaticLocalSourceFallback()) {
						showStreamError(error.getErrorCodeName(), result);
					}
				}
			});
		}
	}.start();
	return true;
}

private String describeLastPlayerError() {
	PlaybackException error = lastPlayerError;
	lastPlayerError = null;
	if (error == null) return "";
	Throwable root = error;
	int status = 0;
	for (Throwable t = error; t != null; t = t.getCause()) {
		if (t instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
			status = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) t).responseCode;
		}
		root = t;
	}
	// Only the code: raw exception text can carry the address.
		return error.getErrorCodeName() + (status > 0 ? " (HTTP " + status + ")" : "");
}

private void showStreamError(String errorCode, String errorMessage) {
		setPlaybackStatus("", false);
		String message = publicText(errorMessage);
		if (message == null || message.trim().isEmpty()) message = "Unable to start playback.";
String detail = describeLastPlayerError();
if (detail.length() > 0) message = message + "\n" + detail;
		if (detail.length() > 0 && !isFinishing()) {
	new android.app.AlertDialog.Builder(PlayerActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
			.setTitle("Can\u2019t play this video")
			.setMessage(message)
			.setPositiveButton("OK", null)
			.show();
} else {
	Toast.makeText(PlayerActivity.this, message, Toast.LENGTH_LONG).show();
}
		Log.e(TAG, errorCode + ": " + safeLogError(message));
	}
	
	private void handleRemotePlaybackError(PlaybackException error) {
		if (playerClosing) return;
		String code = error != null ? error.getErrorCodeName() : "PLAYBACK_ERROR";
		Log.w(TAG, "Remote Media3 failure " + code + " attempt=" + remoteRecoveryAttempts);
		
		if (isRecoverableNetworkError(error) && !isNetworkCurrentlyAvailable()) {
			handleRecoverableNetworkPlayerError(error);
			return;
		}
		
		// TV-specific codec/audio fallback first. This helps source-specific cases
		// such as Mutiny where mobile audio works but a TV dislikes the selected track.
		if (isTvDevice && mediaPlayer != null && looksLikeAudioOrDecoderError(error)
		&& mediaPlayer.trySelectTvCompatibleAudioTrack(true)) {
			Double pos = mediaPlayer.getPositionSeconds();
			boolean resume = !mediaPlayer.isPaused();
			mediaPlayer.retryAtSeconds(pos != null ? pos : 0.0, resume);
			return;
		}
		
		beginRemotePlaybackRecovery(error, mediaPlayer == null || !mediaPlayer.isPaused());
	}
	
	private boolean looksLikeAudioOrDecoderError(PlaybackException error) {
		if (error == null) return false;
		String name = error.getErrorCodeName();
		String message = error.getMessage();
		String combined = ((name != null ? name : "") + " " + (message != null ? message : "")).toUpperCase(Locale.US);
		return combined.contains("AUDIO") || combined.contains("DECOD") || combined.contains("MEDIACODEC");
	}
	
	private void beginRemotePlaybackRecovery(PlaybackException error, boolean resumeAfter) {
		if (remoteRecoveryRunning || playerClosing) return;
		if (!isNetworkCurrentlyAvailable()) {
			networkAvailable = false;
			networkRecoveryPending = true;
			resumeWhenNetworkReturns = resumeAfter;
			showNetworkWaitingUi("No network • waiting");
			return;
		}
		if (remoteRecoveryAttempts >= MAX_REMOTE_RECOVERY_ATTEMPTS) {
			String code = error != null ? error.getErrorCodeName() : "SOURCE_ERROR";
			String message = error != null && error.getMessage() != null
			? error.getMessage() : "This source could not be recovered. Try another quality/source.";
			showStreamError(code, message);
			return;
		}
		
		remoteRecoveryAttempts++;
		remoteRecoveryRunning = true;
		remoteRecoveryResume = resumeAfter;
		if (mediaPlayer != null) {
			Double pos = mediaPlayer.getPositionSeconds();
			remoteRecoveryPositionMs = Math.max(remoteRecoveryPositionMs,
			Math.round((pos != null ? pos : 0.0) * 1000.0));
			mediaPlayer.pause();
		}
		setPlaybackStatus("Recovering playback…", true);
		
		// Attempt 1/3: refresh lease + signed URL. Attempt 2/3: ask PHP start
		// idempotently as an extra broker/worker recovery signal. Attempt 3 repeats
		// the renewed heartbeat path before giving up.
		if (remoteRecoveryAttempts == 2) reacquirePlaybackForRecovery();
		else sendPlaybackHeartbeat(true);
	}
	
	private void reacquirePlaybackForRecovery() {
		if (leaseRecoveryRunning || playerClosing) { remoteRecoveryRunning = false; return; }
		if (playbackApi == null) initializePlaybackLeaseClient();
		if (playbackApi == null) { remoteRecoveryRunning = false; return; }
		final JSONObject body;
		try { body = buildPlaybackRequestBody(); }
		catch (Exception e) {
			remoteRecoveryRunning = false;
			showStreamError("RECOVERY_REQUEST_ERROR", "Unable to rebuild the playback request.");
			return;
		}
		leaseRecoveryRunning = true;
		playbackApi.startPlayback(body, new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override public void onSuccess(JSONObject result) {
				leaseRecoveryRunning = false;
				if (applyPlaybackLeasePayload(result, false, false)) {
					startPlaybackHeartbeatLoop();
					restorePlayerFromFreshSignedUrl();
				} else remoteRecoveryRunning = false;
			}
			@Override public void onError(String error) {
				leaseRecoveryRunning = false;
				remoteRecoveryRunning = false;
				if (remoteRecoveryAttempts < MAX_REMOTE_RECOVERY_ATTEMPTS) {
					playbackLeaseHandler.postDelayed(() -> beginRemotePlaybackRecovery(null, remoteRecoveryResume), 1500L);
				} else {
					showStreamError(extractMachineCode(error, "SOURCE_ERROR"),
					stripMachineCode(error, "This source could not be recovered."));
				}
			}
		});
	}
	
	private void restorePlayerFromFreshSignedUrl() {
		remoteRecoveryRunning = false;
		networkRecoveryPending = false;
		networkRecoveryPositionMs = 0L;
		resumeWhenNetworkReturns = false;
		if (mediaPlayer == null || playbackUrl == null || playbackUrl.trim().isEmpty()) return;
		double position = Math.max(0.0, remoteRecoveryPositionMs / 1000.0);
		mediaPlayer.replaceSourceAtSeconds(playbackUrl, position, remoteRecoveryResume);
		remoteRecoveryPositionMs = 0L;
	}
	
	private void markRemotePlaybackStable() {
		if (offlinePlayback || externalPlayback) return;
		if (localStreamingPlayback) {
			localPlaybackHandler.removeCallbacks(localStablePlaybackResetRunnable);
			localPlaybackHandler.postDelayed(localStablePlaybackResetRunnable, 15000L);
			return;
		}
		playbackLeaseHandler.removeCallbacks(stablePlaybackResetRunnable);
		playbackLeaseHandler.postDelayed(stablePlaybackResetRunnable, 15000L);
	}
	
	private void parseAvailableQualities(JSONObject json, boolean captureDefaultSource) {
		JSONArray qualities = json != null ? json.optJSONArray("availableQualities") : null;
		if (qualities == null && json != null) qualities = json.optJSONArray("available_qualities");
		if (qualities == null) return;
		
		availableQualityOptions.clear();
		String actualSelected = normalizeRequestedQuality(
		jsonString(json, "selected_quality", "selectedQuality"));
		if ("auto".equals(actualSelected)) actualSelected = normalizeRequestedQuality(sourceQuality);
		
		for (int index = 0; index < qualities.length(); index++) {
			JSONObject item = qualities.optJSONObject(index);
			if (item == null) continue;
			String quality = normalizeRequestedQuality(item.optString("quality", ""));
			String label = item.optString("label", "").trim();
			String sourceId = jsonString(item, "source_id", "sourceId");
			if (sourceId.isEmpty() || "auto".equals(quality)) continue;
			if (label.isEmpty()) label = displayQualityLabel(quality);
			
			HashMap<String, String> option = new HashMap<>();
			option.put("quality", quality);
			option.put("label", label);
			option.put("sourceId", sourceId);
			option.put("releaseType", cleanQualityMetadata(jsonString(item, "release_type", "releaseType")));
			option.put("codec", cleanQualityMetadata(item.optString("codec", "")));
			availableQualityOptions.add(option);
			
			if (captureDefaultSource && defaultSourceId.isEmpty() && quality.equals(actualSelected)) defaultSourceId = sourceId;
			if (quality.equals(actualSelected)) currentSourceId = sourceId;
		}
	}
	
	
	private void switchToAutoQuality() {
		if (localStreamingPlayback) {
			if (localDiscoveredSources.isEmpty()) {
				Toast.makeText(
				this,
				"Automatic quality is unavailable.",
				Toast.LENGTH_SHORT
				).show();
				return;
			}
			
			StreamSource best =
			localDiscoveredSources.get(0);
			
			switchLocalStreamSource(
			best,
			"auto",
			"Auto",
			true
			);
			return;
		}
		
		if (defaultSourceId == null || defaultSourceId.trim().isEmpty()) {
			Toast.makeText(
			this,
			"Automatic quality is unavailable.",
			Toast.LENGTH_SHORT
			).show();
			return;
		}
		
		switchStreamSource(
		defaultSourceId,
		"auto",
		"Auto",
		true
		);
	}
	
	
	private void switchStreamSource(
	String sourceId,
	String qualityValue,
	String qualityLabel,
	boolean autoSelection
	) {
		if (localStreamingPlayback) {
			StreamSource source =
			findLocalSourceByStableKey(
			sourceId
			);
			
			if (source == null) {
				showStreamError(
				"LOCAL_SOURCE_MISSING",
				"The selected local source is no longer available."
				);
				return;
			}
			
			switchLocalStreamSource(
			source,
			qualityValue,
			qualityLabel,
			autoSelection
			);
			return;
		}
		
		if (externalPlayback) {
			Toast.makeText(this, "External playback uses the original file.", Toast.LENGTH_SHORT).show();
			return;
		}
		if (offlinePlayback) {
			Toast.makeText(this, "Offline playback uses the downloaded quality.", Toast.LENGTH_SHORT).show();
			return;
		}
		if (switchRequestRunning || streamRequestRunning) return;
		if (playbackLeaseId == null || playbackLeaseId.trim().isEmpty()) {
			showStreamError("PLAYBACK_LEASE_MISSING", "The current playback lease cannot be switched.");
			return;
		}
		if (sourceId == null || sourceId.trim().isEmpty()) {
			showStreamError("SOURCE_ID_MISSING", "The selected quality is unavailable.");
			return;
		}
		if (sourceId.equals(currentSourceId) && mediaPlayer != null) {
			autoQualitySelected = autoSelection;
			binding.qualityValue.setText(autoSelection ? "Auto" : qualityLabel);
			return;
		}
		
		savePlaybackProgressNow(false);
		Double position = mediaPlayer != null ? mediaPlayer.getPositionSeconds() : null;
		pendingQualitySeekPosition = position != null ? Math.max(0.0, position) : 0.0;
		resumeAfterQualityChange = mediaPlayer == null || !mediaPlayer.isPaused();
		if (mediaPlayer != null && resumeAfterQualityChange) mediaPlayer.pause();
		restorePositionAfterQualityChange = pendingQualitySeekPosition > 0.0;
		switchRequestRunning = true;
		setPlaybackStatus("Switching to " + qualityLabel + "…", true);
		
		JSONObject body = new JSONObject();
		try {
			body.put("source_id", sourceId.trim());
			body.put("quality", autoSelection ? "auto" : normalizeRequestedQuality(qualityValue));
		} catch (Exception e) {
			switchRequestRunning = false;
			resumeAfterSwitchFailure();
			showStreamError("SWITCH_REQUEST_BUILD_ERROR", "Unable to prepare the quality switch.");
			return;
		}
		
		final String finalSourceId = sourceId;
		final String finalQuality = qualityValue;
		final String finalLabel = qualityLabel;
		final boolean finalAutoSelection = autoSelection;
		playbackApi.switchPlayback(playbackLeaseId, body,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				switchRequestRunning = false;
				autoQualitySelected = finalAutoSelection;
				currentSourceId = finalSourceId;
				selectedQuality = finalAutoSelection ? "auto" : finalQuality;
				binding.qualityValue.setText(finalAutoSelection ? "Auto" : finalLabel);
				if (applyPlaybackLeasePayload(result, true, true)) startPlaybackHeartbeatLoop();
			}
			
			@Override
			public void onError(String error) {
				switchRequestRunning = false;
				resumeAfterSwitchFailure();
				showStreamError(extractMachineCode(error, "SWITCH_FAILED"),
				stripMachineCode(error, "Unable to switch video quality."));
			}
		});
	}
	
	
	private void resumeAfterSwitchFailure() {
		setPlaybackStatus("", false);
		
		qualitySwitchPlaybackPending = false;
		qualitySwitchSawTimelineReset = false;
		
		if (mediaPlayer != null) {
			if (resumeAfterQualityChange) {
				mediaPlayer.resume();
			} else {
				mediaPlayer.pause();
			}
		}
		
		restorePositionAfterQualityChange = false;
		pendingQualitySeekPosition = 0.0;
		updatePlayPauseButton();
	}
	
	
	// ============================================================
	// QUALITY-SWITCH POSITION RESTORE
	// ============================================================
	
	private boolean handleQualitySwitchProgress(
	double position,
	double duration
	) {
		if (!qualitySwitchPlaybackPending) {
			return false;
		}
		
		/*
* StreamixMedia3Player emits a zero-duration handoff before replacing the MediaItem.
* Seeing that reset proves subsequent duration belongs to the
* replacement quality rather than a stale callback from the old one.
*/		
		if (duration <= 0.0) {
			qualitySwitchSawTimelineReset = true;
			return true;
		}
		
		if (!qualitySwitchSawTimelineReset) {
			return true;
		}
		
		double target =
		Math.max(0.0, pendingQualitySeekPosition);
		
		if (duration > 1.0) {
			target = Math.min(target, duration - 1.0);
		}
		
		final double restoredTarget = target;
		
		qualitySwitchPlaybackPending = false;
		qualitySwitchSawTimelineReset = false;
		restorePositionAfterQualityChange = false;
		pendingQualitySeekPosition = 0.0;
		
		userSeeking = true;
		
		if (restoredTarget > 0.5 && mediaPlayer != null) {
			mediaPlayer.seekToSeconds(restoredTarget);
		}
		
		if (mediaPlayer != null) {
			if (resumeAfterQualityChange) {
				mediaPlayer.resume();
			} else {
				mediaPlayer.pause();
			}
		}
		
		binding.currentTime.setText(
		formatTime(restoredTarget)
		);
		
		binding.totalTime.setText(
		formatTime(duration)
		);
		
		if (duration > 0.0) {
			setSeekbarPositionSeconds(restoredTarget, duration);
		}
		
		setPlaybackStatus("", false);
		updatePlayPauseButton();
		
		playerHandler.postDelayed(
		new Runnable() {
			@Override
			public void run() {
				userSeeking = false;
			}
		},
		700L
		);
		
		Log.d(
		TAG,
		"QUALITY_POSITION_RESTORED target="
		+ restoredTarget
		+ " duration="
		+ duration
		);
		
		return true;
	}
	
	// ============================================================
	// CROSS-DEVICE PLAYBACK PROGRESS
	// ============================================================
	
	private void initializeProgressSync() {
		if (offlinePlayback) {
			progressSyncEnabled = false;
			progressInitialized = true;
			prepareOfflineProgressStateForCurrentMedia();
			return;
		}
		if (externalPlayback || tmdbId <= 0L || !StreamixSession.isLoggedIn(this)) {
			progressSyncEnabled = false;
			progressInitialized = true;
			return;
		}
		progressApi = new StreamixAccountApiClient(this);
		progressSyncEnabled = true;
		progressInitialized = false;
		progressVersion = 0;
		prepareLocalProgressStateForCurrentMedia();
		loadServerProgress(false);
	}
	
	private void prepareOfflineProgressStateForCurrentMedia() {
		if (tmdbId <= 0L || tmdbId > Integer.MAX_VALUE) return;
		ContinueWatchingStore.Snapshot local = ContinueWatchingStore.getSnapshot(
		this, mediaType, (int) tmdbId, seasonNumber, episodeNumber);
		if (local == null || !local.exists || local.completed || local.savedSeconds < 5) return;
		pendingInitialResumeSeconds = Math.max(pendingInitialResumeSeconds, local.savedSeconds);
	}

	private void resetProgressForCurrentMedia() {
		// "Play from beginning" skips the saved position once.
		initialResumeApplied = getIntent().getBooleanExtra("from_start", false);
		getIntent().removeExtra("from_start");
		pendingInitialResumeSeconds = 0.0;
		progressVersion = 0;
		progressInitialized = !progressSyncEnabled;
		progressLoadRunning = false;
		progressWriteRunning = false;
		progressConflictRefreshRunning = false;
		queuedProgressPosition = -1.0;
		queuedProgressDuration = 0.0;
		queuedProgressCompleted = false;
		queuedProgressLocalRevision = 0L;
		localResumeWasDirty = false;
		lastProgressSaveElapsed = 0L;
		
		if (progressSyncEnabled && progressApi != null) {
			prepareLocalProgressStateForCurrentMedia();
			loadServerProgress(false);
		}
	}
	
	private void prepareLocalProgressStateForCurrentMedia() {
		if (tmdbId <= 0L || tmdbId > Integer.MAX_VALUE) {
			return;
		}
		
		ContinueWatchingStore.Snapshot local =
		ContinueWatchingStore.getSnapshot(
		this,
		mediaType,
		(int) tmdbId,
		seasonNumber,
		episodeNumber
		);
		
		if (!local.exists) {
			return;
		}
		
		progressVersion = Math.max(progressVersion, local.progressVersion);
		localResumeWasDirty = local.dirty;
		
		if (!local.dirty) {
			return;
		}
		
		if (local.completed) {
			pendingInitialResumeSeconds = 0.0;
		} else if (local.savedSeconds >= 5) {
			pendingInitialResumeSeconds = local.savedSeconds;
		}
		
		/*
* Carry the durable local mutation into the normal player write lane.
* After the server GET supplies the latest expected_version, this exact
* local revision is retried instead of the server position winning.
*/		
		queuedProgressPosition = local.savedSeconds;
		queuedProgressDuration = local.durationSeconds;
		queuedProgressCompleted = local.completed;
		queuedProgressLocalRevision = local.revision;
	}
	
	private void loadServerProgress(
	final boolean retryQueuedWrite
	) {
		if (
		!progressSyncEnabled
		|| progressApi == null
		|| progressLoadRunning
		|| progressClientClosing
		) {
			return;
		}
		
		progressLoadRunning = true;
		
		progressApi.getPlaybackProgress(
		mediaType,
		(int) tmdbId,
		seasonNumber,
		episodeNumber,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				progressLoadRunning = false;
				progressConflictRefreshRunning = false;
				
				JSONObject progress =
				extractProgressObject(result);
				
				ContinueWatchingStore.Snapshot local =
				ContinueWatchingStore.getSnapshot(
				PlayerActivity.this,
				mediaType,
				(int) tmdbId,
				seasonNumber,
				episodeNumber
				);
				
				boolean localDirty = local.exists && local.dirty;
				localResumeWasDirty = localDirty;
				
				if (progress != null) {
					progressVersion = Math.max(
					0,
					progress.optInt(
					"progress_version",
					progressVersion
					)
					);
					
					double serverPosition = Math.max(
					0.0,
					progress.optDouble(
					"position_seconds",
					progress.optDouble("progress_seconds", 0.0)
					)
					);
					
					double serverDuration = Math.max(
					0.0,
					progress.optDouble("duration_seconds", 0.0)
					);
					
					boolean completed =
					progress.optBoolean("completed", false);
					
					if (localDirty) {
						/*
* LOCAL WINS. Only adopt the server's optimistic version so
* our pending local mutation can be accepted on the next POST.
*/						
						ContinueWatchingStore.updateProgressVersionKeepingDirty(
						PlayerActivity.this,
						mediaType,
						(int) tmdbId,
						seasonNumber,
						episodeNumber,
						progressVersion
						);
						
						if (local.completed) {
							pendingInitialResumeSeconds = 0.0;
						} else if (local.savedSeconds >= 5) {
							pendingInitialResumeSeconds = local.savedSeconds;
						}
						
						if (
						queuedProgressLocalRevision < local.revision
						|| queuedProgressPosition < 0.0
						) {
							queuedProgressPosition = local.savedSeconds;
							queuedProgressDuration = local.durationSeconds;
							queuedProgressCompleted = local.completed;
							queuedProgressLocalRevision = local.revision;
						}
					} else {
						/*
* No unsynced mutation exists on this device. Cross-device
* server progress is now allowed to become the local snapshot.
*/						
						if (
						!completed
						&& serverPosition >= 5.0
						&& (
						serverDuration <= 0.0
						|| serverPosition / serverDuration < 0.92d
						)
						) {
							pendingInitialResumeSeconds = serverPosition;
						} else if (completed) {
							pendingInitialResumeSeconds = 0.0;
						}
						
						ContinueWatchingStore.saveServerSnapshot(
						PlayerActivity.this,
						tmdbId,
						mediaType,
						videoTitle,
						posterUrl,
						backdropUrl,
						seasonNumber,
						episodeNumber,
						episodeTmdbId,
						videoTitle,
						episodeTitle,
						episodeStillUrl,
						serverPosition,
						serverDuration,
						completed,
						progressVersion
						);
					}
				} else if (localDirty) {
					/* A 404/no-row response means expected_version 0. */
					progressVersion = 0;
					ContinueWatchingStore.updateProgressVersionKeepingDirty(
					PlayerActivity.this,
					mediaType,
					(int) tmdbId,
					seasonNumber,
					episodeNumber,
					0
					);
				}
				
				progressInitialized = true;
				
				if (retryQueuedWrite || queuedProgressPosition >= 0.0) {
					flushQueuedProgressWrite();
				}
			}
			
			@Override
			public void onError(String error) {
				progressLoadRunning = false;
				progressConflictRefreshRunning = false;
				
				ContinueWatchingStore.Snapshot local =
				ContinueWatchingStore.getSnapshot(
				PlayerActivity.this,
				mediaType,
				(int) tmdbId,
				seasonNumber,
				episodeNumber
				);
				
				if (local.exists) {
					progressVersion = Math.max(0, local.progressVersion);
					localResumeWasDirty = local.dirty;
					
					if (local.dirty) {
						if (local.completed) {
							pendingInitialResumeSeconds = 0.0;
						} else if (local.savedSeconds >= 5) {
							pendingInitialResumeSeconds = local.savedSeconds;
						}
					}
				}
				
				progressInitialized = true;
				
				if (retryQueuedWrite) {
					/*
* Do not hammer the same stale expected_version after a failed
* conflict refresh. The durable dirty snapshot remains stored and
* Home/close-sync will retry later.
*/					
					queuedProgressPosition = -1.0;
					queuedProgressDuration = 0.0;
					queuedProgressCompleted = false;
					queuedProgressLocalRevision = 0L;
					return;
				}
				
				if (queuedProgressPosition >= 0.0) {
					flushQueuedProgressWrite();
				}
			}
		}
		);
	}
	
	private JSONObject extractProgressObject(
	JSONObject root
	) {
		if (root == null) {
			return null;
		}
		
		if (
		root.has("progress_version")
		|| root.has("position_seconds")
		|| root.has("progress_seconds")
		) {
			return root;
		}
		
		String[] names = {
			"progress",
			"item",
			"data"
		};
		
		for (String name : names) {
			JSONObject object =
			root.optJSONObject(name);
			
			if (object == null) {
				continue;
			}
			
			if (
			object.has("progress_version")
			|| object.has("position_seconds")
			|| object.has("progress_seconds")
			) {
				return object;
			}
			
			JSONObject nested =
			object.optJSONObject("progress");
			
			if (nested != null) {
				return nested;
			}
		}
		
		return null;
	}
	
	private boolean applyInitialResumeIfReady(
	double currentPosition,
	double duration
	) {
		if (initialResumeApplied) {
			return false;
		}
		
		if (
		progressSyncEnabled
		&& !progressInitialized
		&& !localResumeWasDirty
		) {
			/*
* Clean local state waits for cross-device reconciliation. A dirty
* local mutation resumes immediately and cannot be rewound by a stale
* server response.
*/			
			return false;
		}
		
		initialResumeApplied = true;
		
		double target =
		Math.max(0.0, pendingInitialResumeSeconds);
		
		pendingInitialResumeSeconds = 0.0;
		
		if (target < 5.0 || duration <= 0.0) {
			return false;
		}
		
		if (duration > 1.0) {
			target = Math.min(target, duration - 1.0);
		}
		
		if (target < 5.0) {
			return false;
		}
		
		final double resumeTarget = target;
		
		userSeeking = true;
		
		if (mediaPlayer != null) {
			mediaPlayer.seekToSeconds(resumeTarget);
		}
		
		binding.currentTime.setText(
		formatTime(resumeTarget)
		);
		
		binding.totalTime.setText(
		formatTime(duration)
		);
		
		setSeekbarPositionSeconds(resumeTarget, duration);
		
		playerHandler.postDelayed(
		new Runnable() {
			@Override
			public void run() {
				userSeeking = false;
			}
		},
		700L
		);
		
		Log.d(
		TAG,
		"CONTINUE_WATCHING_RESUME target="
		+ resumeTarget
		);
		
		return true;
	}
	
	private void maybeSavePlaybackProgress(
	double position,
	double duration
	) {
		if (
		position < 5.0
		|| duration <= 0.0
		|| qualitySwitchPlaybackPending
		|| !initialResumeApplied
		) {
			return;
		}
		
		long now =
		SystemClock.elapsedRealtime();
		
		if (
		lastProgressSaveElapsed > 0L
		&& now - lastProgressSaveElapsed
		< PROGRESS_SAVE_INTERVAL_MS
		) {
			return;
		}
		
		lastProgressSaveElapsed = now;
		
		saveProgressSnapshot(
		position,
		duration,
		false
		);
	}
	
	private void savePlaybackProgressNow(
	boolean completed
	) {
		if (
		externalPlayback
		|| tmdbId <= 0L
		|| mediaPlayer == null
		) {
			return;
		}
		
		/*
* Never overwrite a valid cross-device resume point with 00:00
* while the initial server progress read is still in flight.
*/		
		if (
		progressSyncEnabled
		&& !initialResumeApplied
		&& !completed
		) {
			return;
		}
		
		Double positionValue =
		mediaPlayer.getPositionSeconds();
		
		Double durationValue =
		mediaPlayer.getDurationSeconds();
		
		double position =
		positionValue != null
		? Math.max(0.0, positionValue)
		: 0.0;
		
		double duration =
		durationValue != null
		? Math.max(0.0, durationValue)
		: 0.0;
		
		if (duration <= 0.0) {
			return;
		}
		
		saveProgressSnapshot(
		position,
		duration,
		completed
		);
	}
	
	private void saveProgressSnapshot(
	double position,
	double duration,
	boolean forceCompleted
	) {
		if (tmdbId <= 0L || duration <= 0.0) {
			return;
		}
		
		if (position < 5.0 && !forceCompleted) {
			return;
		}
		
		boolean completed =
		forceCompleted
		|| (
		duration > 0.0
		&& position / duration >= 0.92d
		);
		
		/*
* LOCAL FIRST: the durable mutation is committed before any network
* request. The returned revision identifies exactly what the server is
* about to acknowledge.
*/		
		long localRevision =
		ContinueWatchingStore.saveLocalMutation(
		this,
		tmdbId,
		mediaType,
		videoTitle,
		posterUrl,
		backdropUrl,
		seasonNumber,
		episodeNumber,
		episodeTmdbId,
		videoTitle,
		episodeTitle,
		episodeStillUrl,
		position,
		duration,
		completed
		);
		
		if (localRevision > 0L) {
			localResumeWasDirty = true;
			StreamixWatchNext.syncProgressAsync(this);
		}
		
		if (offlineLanPlayback) {
			sendOfflineLanProgress(position, duration, completed);
		}
		
		if (
		!progressSyncEnabled
		|| progressApi == null
		|| progressClientClosing
		) {
			return;
		}
		
		queuedProgressPosition = position;
		queuedProgressDuration = duration;
		queuedProgressCompleted = completed;
		queuedProgressLocalRevision = localRevision;
		
		if (!progressInitialized) {
			return;
		}
		
		flushQueuedProgressWrite();
	}
	
	private void sendOfflineLanProgress(double position, double duration, boolean completed) {
		final String url = offlineLanProgressUrl == null ? "" : offlineLanProgressUrl.trim();
		if (!offlineLanPlayback || !url.startsWith("http://") || duration <= 0.0) return;
		final double p = Math.max(0.0, position);
		final double d = Math.max(0.0, duration);
		final boolean done = completed;
		offlineLanProgressExecutor.execute(new Runnable() {
			@Override public void run() {
				HttpURLConnection connection = null;
				try {
					JSONObject body = new JSONObject();
					body.put("position_seconds", p);
					body.put("duration_seconds", d);
					body.put("completed", done);
					byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
					connection = (HttpURLConnection) new URL(url).openConnection();
					connection.setConnectTimeout(3000);
					connection.setReadTimeout(3000);
					connection.setRequestMethod("POST");
					connection.setDoOutput(true);
					connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
					connection.setFixedLengthStreamingMode(bytes.length);
					java.io.OutputStream output = connection.getOutputStream();
					output.write(bytes); output.flush(); output.close();
					connection.getResponseCode();
				} catch (Throwable error) {
					Log.d(TAG, "Offline LAN progress delivery failed: " + safeLogError(error == null ? null : error.getMessage()));
				} finally { if (connection != null) connection.disconnect(); }
			}
		});
	}
	
	private void flushQueuedProgressWrite() {
		if (
		!progressSyncEnabled
		|| progressApi == null
		|| progressClientClosing
		|| progressWriteRunning
		|| !progressInitialized
		|| queuedProgressPosition < 0.0
		) {
			return;
		}
		
		final double position = queuedProgressPosition;
		final double duration = queuedProgressDuration;
		final boolean completed = queuedProgressCompleted;
		final long localRevision = queuedProgressLocalRevision;
		
		queuedProgressPosition = -1.0;
		queuedProgressDuration = 0.0;
		queuedProgressCompleted = false;
		queuedProgressLocalRevision = 0L;
		
		final JSONObject body =
		buildProgressBody(position, duration, completed);
		
		if (body == null) {
			return;
		}
		
		progressWriteRunning = true;
		
		progressApi.savePlaybackProgress(
		body,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				progressWriteRunning = false;
				progressConflictRefreshRunning = false;
				
				JSONObject progress = extractProgressObject(result);
				
				if (progress != null) {
					progressVersion = Math.max(
					0,
					progress.optInt(
					"progress_version",
					progressVersion + 1
					)
					);
				} else {
					progressVersion = Math.max(0, progressVersion + 1);
				}
				
				if (localRevision > 0L) {
					ContinueWatchingStore.markSyncedIfRevisionMatches(
					PlayerActivity.this,
					mediaType,
					(int) tmdbId,
					seasonNumber,
					episodeNumber,
					localRevision,
					progressVersion
					);
				}
				
				ContinueWatchingStore.Snapshot latest =
				ContinueWatchingStore.getSnapshot(
				PlayerActivity.this,
				mediaType,
				(int) tmdbId,
				seasonNumber,
				episodeNumber
				);
				
				localResumeWasDirty = latest.exists && latest.dirty;
				
				if (queuedProgressPosition >= 0.0) {
					flushQueuedProgressWrite();
				}
			}
			
			@Override
			public void onError(String error) {
				progressWriteRunning = false;
				
				if (
				error != null
				&& error.contains("PROGRESS_VERSION_CONFLICT")
				&& !progressConflictRefreshRunning
				&& !progressClientClosing
				) {
					/* Keep the exact local revision for one version refresh/retry. */
					queuedProgressPosition = position;
					queuedProgressDuration = duration;
					queuedProgressCompleted = completed;
					queuedProgressLocalRevision = localRevision;
					progressConflictRefreshRunning = true;
					progressInitialized = false;
					loadServerProgress(true);
					return;
				}
				
				/*
* No rollback and no dirty-bit clearing on failure. The local store
* remains authoritative and the durable close/Home worker can retry.
*/				
				Log.w(TAG, "Progress sync failed: " + error);
			}
		}
		);
	}
	
	private JSONObject buildProgressBody(
	double position,
	double duration,
	boolean completed
	) {
		try {
			JSONObject body =
			new JSONObject();
			
			String deviceId =
			StreamixSession.getOrCreateDeviceId(this);
			
			if (deviceId == null || deviceId.trim().isEmpty()) {
				return null;
			}
			
			body.put("device_id", deviceId);
			body.put(
			"device_name",
			StreamixSession.getDeviceName()
			);
			body.put(
			"device_type",
			isTvDevice ? "tv" : "mobile"
			);
			body.put(
			"platform",
			isTvDevice ? "android_tv" : "android"
			);
			body.put(
			"playback_session_id",
			playbackSessionId
			);
			body.put(
			"expected_version",
			Math.max(0, progressVersion)
			);
			body.put("media_type", mediaType);
			body.put("tmdb_id", tmdbId);
			body.put(
			"title",
			seriesMode && !episodeTitle.trim().isEmpty()
			? episodeTitle
			: videoTitle
			);
			body.put("poster_url", posterUrl);
			body.put("backdrop_url", backdropUrl);
			body.put(
			"position_seconds",
			Math.max(0, Math.round(position))
			);
			body.put(
			"duration_seconds",
			Math.max(0, Math.round(duration))
			);
			body.put("completed", completed);
			
			if (seriesMode) {
				body.put("season_number", seasonNumber);
				body.put("episode_number", episodeNumber);
				
				if (episodeTmdbId > 0) {
					body.put("episode_tmdb_id", episodeTmdbId);
				}
				
				body.put("show_title", videoTitle);
				body.put("episode_title", episodeTitle);
				body.put("still_url", episodeStillUrl);
			}
			
			return body;
			
		} catch (Exception e) {
			Log.e(TAG, "Unable to build progress request", e);
			return null;
		}
	}
	
	/**
* Captures the final progress state used when the viewer intentionally
* leaves PlayerActivity.
*
* Local Continue Watching is updated synchronously in memory before the
* Activity finishes, while the returned JSON is handed to the detached
* close-sync queue for best-effort server persistence.
*
* We deliberately preserve the existing cross-device protection: while
* the initial server resume state has not been resolved, we do not write
* a potentially stale 00:00/early position over another device's state.
*/	
	private JSONObject captureFinalProgressForClose() {
		if (
		externalPlayback
		|| tmdbId <= 0L
		|| mediaPlayer == null
		) {
			return null;
		}
		
		if (
		progressSyncEnabled
		&& !initialResumeApplied
		) {
			return null;
		}
		
		Double positionValue =
		mediaPlayer.getPositionSeconds();
		
		Double durationValue =
		mediaPlayer.getDurationSeconds();
		
		double position =
		positionValue != null
		? Math.max(0.0, positionValue)
		: 0.0;
		
		double duration =
		durationValue != null
		? Math.max(0.0, durationValue)
		: 0.0;
		
		if (duration <= 0.0) {
			return null;
		}
		
		boolean completed =
		duration > 0.0
		&& position / duration >= 0.92d;
		
		/*
* Preserve the player's existing progress semantics. Very early playback
* is not written as a new resume point and therefore cannot accidentally
* replace a meaningful cross-device position.
*/		
		if (position < 5.0 && !completed) {
			return null;
		}
		
		/*
* SharedPreferences.apply() updates the in-memory preference state
* immediately. Home can therefore render this snapshot as soon as the
* player finishes, without waiting for the network.
*/		
		ContinueWatchingStore.saveLocalMutation(
		this,
		tmdbId,
		mediaType,
		videoTitle,
		posterUrl,
		backdropUrl,
		seasonNumber,
		episodeNumber,
		episodeTmdbId,
		videoTitle,
		episodeTitle,
		episodeStillUrl,
		position,
		duration,
		completed
		);
		
		if (
		!progressSyncEnabled
		|| !StreamixSession.isLoggedIn(this)
		) {
			return null;
		}
		
		return buildProgressBody(
		position,
		duration,
		completed
		);
	}
	
	private void showAudioDialog() {
		showPlayerSettingsPanel(
			PlayerSettingsPage.AUDIO,
			binding != null ? binding.audioButton : null
		);
	}
	
	private String cleanQualityMetadata(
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
	
	
	private void closeStreamixPlayer() {
		if (playerClosing) {
			return;
		}
		
		final long closeStartedMs =
		SystemClock.elapsedRealtime();
		
		playerClosing = true;
		
		/*
* Heartbeats must stop at the moment the user leaves. The detached
* cleanup queue will release the lease; server lease expiry remains
* the correctness fallback if Android/process/network disappears.
*/		
		playbackLeaseHandler.removeCallbacks(
		playbackHeartbeatRunnable
		);
		
		/*
* Capture everything needed by background cleanup BEFORE Activity
* teardown mutates player/session fields.
*/		
		final JSONObject finalProgressBody =
		captureFinalProgressForClose();
		
		final String leaseToRelease =
		playbackLeaseId != null
		? playbackLeaseId.trim()
		: "";
		
		if (mediaPlayer != null) {
			mediaPlayer.pause();
		}
		
		/*
* Detach Android media ownership now so another screen/player can take
* audio focus immediately. No HTTP response is allowed to gate UI exit.
*/		
		releaseMediaSessionAndNotification();
		
		if (!offlinePlayback && !externalPlayback) {
			/*
			 * Local streaming still uses the existing account/progress control
			 * plane, but it has no PHP playback lease to release.
			 */
			StreamixPlaybackCloseSync.enqueue(
			this,
			finalProgressBody,
			localStreamingPlayback ? "" : leaseToRelease
			);
		}
		
		if (localStreamingPlayback) {
			releaseLocalStreamingOwnership();
		}
		
		/*
* Ownership has moved to StreamixPlaybackCloseSync. Clear the Activity
* copies so onDestroy() cannot accidentally schedule a second release.
*/		
		playbackLeaseId = "";
		streamId = "";
		remoteReleaseStarted = false;
		
		Log.d(
		TAG,
		"PLAYER_CLOSE_UI_FINISH elapsedMs="
		+ (SystemClock.elapsedRealtime() - closeStartedMs)
		+ " progressQueued=" + (finalProgressBody != null)
		+ " leaseQueued=" + (!localStreamingPlayback && !leaseToRelease.isEmpty())
		);
		
		/*
* The user leaves NOW. Background server work is explicitly detached
* from the Activity lifecycle and cannot make Back feel slow.
*/		
		if (!isFinishing()) {
			finish();
		}
	}
	
	
	private void releaseRemoteStream(boolean finishAfter) {
		if (offlinePlayback || externalPlayback || localStreamingPlayback) {
			if (finishAfter && !isFinishing()) finish();
			return;
		}
		if (remoteReleaseStarted) {
			if (finishAfter && !isFinishing()) finish();
			return;
		}
		
		final String leaseId = playbackLeaseId == null ? "" : playbackLeaseId.trim();
		playbackLeaseHandler.removeCallbacks(playbackHeartbeatRunnable);
		if (leaseId.isEmpty()) {
			if (finishAfter && !isFinishing()) finish();
			return;
		}
		if (playbackApi == null) initializePlaybackLeaseClient();
		if (playbackApi == null) {
			if (finishAfter && !isFinishing()) finish();
			return;
		}
		
		remoteReleaseStarted = true;
		playbackApi.releasePlayback(leaseId, new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				finishLeaseRelease(finishAfter);
			}
			
			@Override
			public void onError(String error) {
				Log.w(TAG, "Unable to release playback lease: " + safeLogError(error));
				// Lease timeout remains the correctness fallback.
				finishLeaseRelease(finishAfter);
			}
		});
	}
	
	private void finishLeaseRelease(boolean finishAfter) {
		playbackLeaseId = "";
		streamId = "";
		remoteReleaseStarted = false;
		if (finishAfter && !isFinishing()) finish();
	}
	
	// ============================================================
	// STREAMIX MEDIA3 ADAPTER
	// Keeps the proven production player business/UI logic intact while the
	// underlying playback engine is now ExoPlayer/Media3.
	// ============================================================
	private abstract static class PlaybackListener {
		abstract void onBufferingChanged(boolean buffering, int percent);
		abstract void onProgressChanged(double position, double duration, double bufferedDuration);
		abstract void onPauseChanged(boolean paused);
		abstract void onPlayerError(PlaybackException error);
	}
	
	private final class StreamixMedia3Player {
		final class TrackInfo {
			final int id;
			final int groupIndex;
			final int trackIndex;
			final int type;
			final String title;
			final String language;
			final String codec;
			final String mimeType;
			final int channelCount;
			final int sampleRate;
			final boolean supported;
			final boolean selected;
			final boolean external;
			final String externalFilename;
			final String externalConfigId;
			
			TrackInfo(int id, int groupIndex, int trackIndex, int type, String title, String language, String codec, String mimeType, int channelCount, int sampleRate, boolean supported, boolean selected, boolean external, String externalFilename, String externalConfigId) {
				this.id = id;
				this.groupIndex = groupIndex;
				this.trackIndex = trackIndex;
				this.type = type;
				this.title = title;
				this.language = language;
				this.codec = codec;
				this.mimeType = mimeType;
				this.channelCount = channelCount;
				this.sampleRate = sampleRate;
				this.supported = supported;
				this.selected = selected;
				this.external = external;
				this.externalFilename = externalFilename;
				this.externalConfigId = externalConfigId;
			}
			
			String getDisplayName() {
				if (title != null && !title.trim().isEmpty()) return title.trim();
				if (language != null && !language.trim().isEmpty() && !"und".equalsIgnoreCase(language)) return language.toUpperCase(Locale.US);
				if (codec != null && !codec.trim().isEmpty()) return codec.toUpperCase(Locale.US);
				return type == C.TRACK_TYPE_AUDIO ? "Audio" : "Subtitle";
			}
		}
		
		final class ExternalSubtitleEntry {
			final String id;
			final String path;
			final String title;
			final String language;
			ExternalSubtitleEntry(String id, String path, String title, String language) {
				this.id = id;
				this.path = path;
				this.title = title;
				this.language = language;
			}
		}
		
		private final PlayerView playerView;
		private ExoPlayer player;
		private PlaybackListener listener;
		private Uri currentSource;
		private final ArrayList<ExternalSubtitleEntry> externalSubtitles = new ArrayList<>();
		private int nextExternalSubtitleId = 1;
		private double subtitleScale = 1.0;
		private boolean lastPaused = true;
		private StreamixBufferGovernor governor;
		private StreamixYouTubeEmbed embed;
		
		private boolean embedActive() {
			return embed != null && embed.isActive();
		}
		private boolean tvAudioFallbackChecked = false;
		private final Handler progressHandler = new Handler(Looper.getMainLooper());
		
		private final Runnable progressRunnable = new Runnable() {
			@Override
			public void run() {
				if (player == null) return;
				if (listener != null && embedActive()) {
					listener.onProgressChanged(embed.position(), embed.duration(), embed.bufferedAhead());
				} else if (listener != null) {
					long durationMs = player.getDuration();
					double duration = durationMs == C.TIME_UNSET || durationMs < 0 ? 0.0 : durationMs / 1000.0;
					double position = Math.max(0L, player.getCurrentPosition()) / 1000.0;
					double bufferedAhead = Math.max(0L, player.getBufferedPosition() - player.getCurrentPosition()) / 1000.0;
					listener.onProgressChanged(position, duration, bufferedAhead);
				}
				progressHandler.postDelayed(this, isTvDevice ? 750L : 350L);
			}
		};
		
		StreamixMedia3Player(PlayerView playerView, ExoPlayer player) {
			this.playerView = playerView;
			this.player = player;
			this.playerView.setPlayer(player);
			this.playerView.setUseController(false);
			String audio = PlaybackChoiceMemory.language(PlayerActivity.this, "audio");
			String text = PlaybackChoiceMemory.language(PlayerActivity.this, "text");
			if (audio != null) {
				player.setTrackSelectionParameters(player.getTrackSelectionParameters()
						.buildUpon().setPreferredAudioLanguage(audio).build());
			}
			if (text != null) {
				boolean off = "off".equals(text);
				player.setTrackSelectionParameters(player.getTrackSelectionParameters()
						.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, off)
						.setPreferredTextLanguage(off ? null : text).build());
			}
			this.player.addListener(new Player.Listener() {
				@Override
				public void onPlaybackStateChanged(int playbackState) {
					if (playbackState != Player.STATE_ENDED) {
						PlayerActivity.this.hideUpNextCard();
					} else {
						PlayerActivity.this.stopHoldSeek();
					}
					if (listener != null) {
						if (playbackState == Player.STATE_BUFFERING) {
							listener.onBufferingChanged(true, getBufferedPercent());
						} else if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
							if (governor == null || !governor.isHolding()) listener.onBufferingChanged(false, 100);
						}
					}
					if (playbackState == Player.STATE_READY) {
						networkRecoveryPending = false;
						networkRecoveryPositionMs = 0L;
						markRemotePlaybackStable();
						PlayerActivity.this.scheduleAutoSubtitleCheck();
						
						/*
						 * Only after first-frame readiness do we populate local-series
						 * navigation metadata. Playback startup stays on the critical path.
						 */
						if (
							localStreamingPlayback
							&& seriesMode
							&& currentSeasonDetails == null
						) {
							progressHandler.postDelayed(
							new Runnable() {
								@Override
								public void run() {
									if (!playerClosing && currentSeasonDetails == null) {
										loadCurrentSeasonForPlayer();
									}
								}
							},
							900L
							);
						}
					} else if (
						playbackState == Player.STATE_ENDED
						&& PlayerActivity.this.sleepStopAtEnd
					) {
						PlayerActivity.this.applySleepTimerStop();
					} else if (
						playbackState == Player.STATE_ENDED
						&& seriesMode
					) {
						PlayerActivity.this.onSeriesEpisodeFinished();
					}
					updatePictureInPictureParams();
				}
				
				@Override
				public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
					dispatchPauseState();
				}
				
				@Override
				public void onIsPlayingChanged(boolean isPlaying) {
					dispatchPauseState();
					if (isPlaying) {
						networkRecoveryPending = false;
						resumeWhenNetworkReturns = false;
					}
				}
				
				@Override
				public void onPlaybackSuppressionReasonChanged(int playbackSuppressionReason) {
					updatePlayPauseButton(false);
					updatePictureInPictureParams();
				}
				
				@Override
				public void onTracksChanged(Tracks tracks) {
					updateMedia3TrackLabels();
					PlayerActivity.this.scheduleAutoSubtitleCheck();
					if (isTvDevice) {
						logTvAudioTracks();
						trySelectTvCompatibleAudioTrack(false);
					}
				}
				
				@Override
				public void onVideoSizeChanged(VideoSize videoSize) {
					updateMedia3VideoMetadata(videoSize);
				}
				
				@Override
				public void onRenderedFirstFrame() {
					PlayerActivity.this.youtubeFirstFrame = true;
				}
				
				@Override
				public void onPlayerError(PlaybackException error) {
					Log.e(TAG, "MEDIA3 " + (error != null ? error.getErrorCodeName() : "ERROR"), error);
					if (listener != null) listener.onPlayerError(error);
				}
			});
			if (!PlayerActivity.this.youtubePlayback) {
				governor = new StreamixBufferGovernor(
				player,
				PlayerActivity.this.streamixBufferCapMs,
				new StreamixBufferGovernor.Callback() {
					@Override
					public void onHoldChanged(boolean holding, int percent) {
						PlayerActivity.this.onBufferHold(holding, percent);
					}
					
					@Override
					public void onSlowConnection() {
						// The banner is already visible while playback is held.
					}
					
					@Override
					public boolean isHostVisible() {
						return !PlayerActivity.this.playerClosing
						&& StreamixMedia3Player.this.playerView != null
						&& StreamixMedia3Player.this.playerView.getWindowVisibility() == View.VISIBLE;
					}
				}
				);
			}
			progressHandler.post(progressRunnable);
		}
		
		/** Plays a YouTube video in the IFrame engine, behind the same controller. */
		void playYouTubeEmbed(String videoId, double startSeconds) {
			if (embed == null) embed = new StreamixYouTubeEmbed();
			if (player != null) {
				player.setPlayWhenReady(false);
				player.stop();
				player.clearMediaItems();
			}
			currentSource = null;
			lastPaused = true;
			embed.start(videoId, startSeconds, true);
		}
		
		void setPlaybackListener(PlaybackListener listener) {
			this.listener = listener;
			if (this.listener != null && player != null) {
				boolean paused = !player.getPlayWhenReady() && !(governor != null && governor.isHolding());
				lastPaused = paused;
				this.listener.onPauseChanged(paused);
			}
		}
		
		ExoPlayer getPlayer() { return player; }
		
		private int getBufferedPercent() {
			if (player == null) return 0;
			long duration = player.getDuration();
			if (duration <= 0 || duration == C.TIME_UNSET) return 0;
			return (int) Math.max(0, Math.min(100, player.getBufferedPosition() * 100L / duration));
		}
		
		private void dispatchPauseState() {
			if (player == null) return;
			if (embedActive()) return;
			boolean paused = !player.getPlayWhenReady() && !(governor != null && governor.isHolding());
			if (paused == lastPaused) return;
			lastPaused = paused;
			if (listener != null) listener.onPauseChanged(paused);
		}
		
		void play(String source) {
			if (player == null || source == null || source.trim().isEmpty()) return;
			if (embed != null) embed.deactivate();

			/*
			 * A renderer disabled for the previous file must never stay disabled
			 * when the user opens another movie, episode or quality source.
			 */
			resetAudioRendererFallbackForNewSource();

			boolean preserveExternalSubtitles = qualitySwitchPlaybackPending;
			if (!preserveExternalSubtitles && currentSource != null) {
				externalSubtitles.clear();
			}
			tvAudioFallbackChecked = false;
			currentSource = sourceToUri(source.trim());
			if (listener != null) listener.onProgressChanged(0.0, 0.0, 0.0);
			player.setMediaItem(buildMediaItem(currentSource));
			player.prepare();
			player.play();
		}
		
		void retryAtSeconds(double positionSeconds, boolean playAfterRecovery) {
			if (embedActive()) {
				embed.restartAt(positionSeconds, playAfterRecovery);
				return;
			}
			if (player == null || currentSource == null) return;
			long target = Math.max(0L, Math.round(positionSeconds * 1000.0));
			player.setMediaItem(buildMediaItem(currentSource), target);
			player.prepare();
			player.setPlayWhenReady(playAfterRecovery);
		}
		
		void replaceSourceAtSeconds(String source, double positionSeconds, boolean playAfterRecovery) {
			if (player == null || source == null || source.trim().isEmpty()) return;
			if (embed != null) embed.deactivate();
			tvAudioFallbackChecked = false;
			currentSource = sourceToUri(source.trim());
			long target = Math.max(0L, Math.round(positionSeconds * 1000.0));
			player.setMediaItem(buildMediaItem(currentSource), target);
			player.prepare();
			player.setPlayWhenReady(playAfterRecovery);
		}
		
		
		private Uri sourceToUri(String source) {
			if (source.startsWith("content://") || source.startsWith("file://") || source.startsWith("http://") || source.startsWith("https://")) {
				return Uri.parse(source);
			}
			return Uri.fromFile(new File(source));
		}
		
		private MediaItem buildMediaItem(Uri source) {
			String displayTitle = seriesMode && episodeTitle != null && !episodeTitle.trim().isEmpty() ? episodeTitle : videoTitle;
			MediaMetadata metadata = new MediaMetadata.Builder()
			.setTitle(displayTitle)
			.setArtist("Streamix")
			.setDescription(playerOverview)
			.build();
			MediaItem.Builder builder = new MediaItem.Builder()
			.setUri(source)
			.setMediaMetadata(metadata);
			String lower = source != null ? source.toString().toLowerCase(Locale.US) : "";
			if ("hls".equalsIgnoreCase(playbackType) || lower.contains(".m3u8")) {
				builder.setMimeType(MimeTypes.APPLICATION_M3U8);
			} else if ("dash".equalsIgnoreCase(playbackType) || lower.contains(".mpd")) {
				builder.setMimeType(MimeTypes.APPLICATION_MPD);
			} else if (externalPlayback && externalMimeType != null && !externalMimeType.trim().isEmpty()) {
				// ACTION_VIEW content:// URIs often have no useful extension.
				// Preserve Android's resolved MIME type so Media3 chooses the right extractor.
				builder.setMimeType(externalMimeType.trim());
			} else if (mimeType != null && !mimeType.trim().isEmpty()) {
				builder.setMimeType(mimeType.trim());
			}
			if (!externalSubtitles.isEmpty()) {
				ArrayList<MediaItem.SubtitleConfiguration> configs = new ArrayList<>();
				for (ExternalSubtitleEntry entry : externalSubtitles) {
					File file = new File(entry.path);
					if (!file.isFile()) continue;
					MediaItem.SubtitleConfiguration.Builder subtitleBuilder =
					new MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
					.setId(entry.id)
					.setLabel(entry.title)
					.setMimeType(subtitleMimeTypeForPath(entry.path))
					.setSelectionFlags(C.SELECTION_FLAG_DEFAULT);

					if (entry.language != null && !entry.language.trim().isEmpty()) {
						subtitleBuilder.setLanguage(entry.language.trim());
					}

					configs.add(subtitleBuilder.build());
				}
				builder.setSubtitleConfigurations(configs);
			}
			return builder.build();
		}
		
		private String subtitleMimeTypeForPath(String path) {
			String lower = path == null ? "" : path.toLowerCase(Locale.US);
			if (lower.endsWith(".vtt")) return MimeTypes.TEXT_VTT;
			if (lower.endsWith(".ass") || lower.endsWith(".ssa")) return MimeTypes.TEXT_SSA;
			if (lower.endsWith(".ttml") || lower.endsWith(".dfxp") || lower.endsWith(".xml")) return MimeTypes.APPLICATION_TTML;
			return MimeTypes.APPLICATION_SUBRIP;
		}
		
		void pause() {
			if (embedActive()) { embed.pause(); return; }
			if (player != null) player.pause();
		}
		void resume() {
			if (embedActive()) { embed.play(); return; }
			if (player != null) player.play();
		}
		void togglePause() {
			if (embedActive()) {
				if (embed.isPaused()) embed.play(); else embed.pause();
				return;
			}
			if (player != null) { if (player.getPlayWhenReady()) player.pause(); else player.play(); }
		}
		boolean isPaused() {
			if (embedActive()) return embed.isPaused();
			return player == null || !player.getPlayWhenReady();
		}
		void onHostResume() { }
		
		void seekBySeconds(double seconds) {
			if (embedActive()) {
				embed.seekTo(embed.position() + seconds);
				return;
			}
			if (player == null) return;
			long duration = player.getDuration();
			long target = Math.max(0L, player.getCurrentPosition() + Math.round(seconds * 1000.0));
			if (duration > 0 && duration != C.TIME_UNSET) target = Math.min(duration, target);
			player.seekTo(target);
		}
		
		void seekToSeconds(double seconds) {
			if (embedActive()) {
				embed.seekTo(seconds);
				return;
			}
			if (player != null) player.seekTo(Math.max(0L, Math.round(seconds * 1000.0)));
		}
		
		Double getPositionSeconds() {
			if (embedActive()) return embed.position();
			return player == null ? 0.0 : Math.max(0L, player.getCurrentPosition()) / 1000.0;
		}
		
		Double getDurationSeconds() {
			if (embedActive()) return embed.duration();
			if (player == null) return 0.0;
			long duration = player.getDuration();
			return duration == C.TIME_UNSET || duration < 0 ? 0.0 : duration / 1000.0;
		}
		
		double getPlaybackSpeed() {
			if (embedActive()) return embed.speed();
			return player == null ? 1.0 : player.getPlaybackParameters().speed;
		}
		
		void setPlaybackSpeed(double speed) {
			if (embedActive()) {
				embed.setSpeed(speed);
				return;
			}
			if (player != null) player.setPlaybackParameters(new PlaybackParameters((float) Math.max(0.1, Math.min(4.0, speed))));
		}
		
		private boolean scrubbing = false;
		private double scrubSavedSpeed = 1.0;
		private float scrubSavedVolume = 1f;

		/** Hold-to-rewind: freeze playback (near 0x), mute, and let the caller step backwards. */
		void beginRewindScrub() {
			if (embedActive()) {
				embed.beginScrub();
				return;
			}
			if (player == null || scrubbing) return;
			scrubbing = true;
			scrubSavedSpeed = player.getPlaybackParameters().speed;
			scrubSavedVolume = player.getVolume();
			player.setVolume(0f);
			player.setPlaybackParameters(new PlaybackParameters(0.1f));
			player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC);
		}

		void endRewindScrub() {
			if (embedActive()) {
				embed.endScrub();
				return;
			}
			if (player == null || !scrubbing) return;
			scrubbing = false;
			player.setSeekParameters(androidx.media3.exoplayer.SeekParameters.DEFAULT);
			player.setPlaybackParameters(new PlaybackParameters((float) scrubSavedSpeed));
			player.setVolume(scrubSavedVolume);
		}

		/** Real video shape for the PiP window, or null if unknown / outside Android's allowed range. */
		android.util.Rational getVideoAspectRatio() {
			if (embedActive()) return new android.util.Rational(16, 9);
			try {
				if (player == null) return null;
				VideoSize size = player.getVideoSize();
				if (size == null || size.width <= 0 || size.height <= 0) return null;
				float pixelRatio = size.pixelWidthHeightRatio > 0f ? size.pixelWidthHeightRatio : 1f;
				int w = Math.round(size.width * pixelRatio * 100f);
				int h = size.height * 100;
				double ratio = (double) w / (double) h;
				if (ratio < 0.42 || ratio > 2.38) return null;
				return new android.util.Rational(w, h);
			} catch (Throwable ignored) {
				return null;
			}
		}

		String setVideoResizeMode(int mode) {
			int resizeMode;
			String label;
			switch (mode) {
				case 0:
				resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM;
				label = "Full screen";
				break;
				case 1:
				resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT;
				label = "Fit screen";
				break;
				case 2:
				resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL;
				label = "Stretch";
				break;
				case 3:
				resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH;
				label = "Fit width";
				break;
				case 4:
				default:
				resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT;
				label = "Fit height";
				break;
			}
			playerView.setResizeMode(resizeMode);
			return label;
		}
		
		java.util.List<TrackInfo> getAudioTracks() { return getTracksOfType(C.TRACK_TYPE_AUDIO); }
		java.util.List<TrackInfo> getSubtitleTracks() { return getTracksOfType(C.TRACK_TYPE_TEXT); }
		
		TrackInfo getSelectedSubtitleTrack() {
			for (TrackInfo info : getSubtitleTracks()) if (info.selected) return info;
			return null;
		}
		
		private java.util.List<TrackInfo> getTracksOfType(int wantedType) {
			ArrayList<TrackInfo> result = new ArrayList<>();
			if (player == null) return result;
			Tracks tracks = player.getCurrentTracks();
			int groupIndex = 0;
			for (Tracks.Group group : tracks.getGroups()) {
				if (group.getType() == wantedType) {
					for (int i = 0; i < group.length; i++) {
						Format format = group.getTrackFormat(i);
						String idString = format.id != null ? format.id : "";
						ExternalSubtitleEntry ext = findExternalEntry(idString, format.label);
						int id = encodeTrackId(groupIndex, i);
						String codec = format.codecs != null && !format.codecs.trim().isEmpty() ? format.codecs : format.sampleMimeType;
						result.add(new TrackInfo(
						id,
						groupIndex,
						i,
						wantedType,
						format.label,
						format.language,
						codec,
						format.sampleMimeType,
						format.channelCount,
						format.sampleRate,
						group.isTrackSupported(i),
						group.isTrackSelected(i),
						ext != null,
						ext != null ? ext.path : null,
						ext != null ? ext.id : null
						));
					}
				}
				groupIndex++;
			}
			return result;
		}
		
		private void logTvAudioTracks() {
			if (!isTvDevice) return;
			for (TrackInfo info : getAudioTracks()) {
				Log.d(TAG, "TV_AUDIO_TRACK selected=" + info.selected
				+ " supported=" + info.supported
				+ " mime=" + (info.mimeType != null ? info.mimeType : "")
				+ " codec=" + (info.codec != null ? info.codec : "")
				+ " channels=" + info.channelCount
				+ " sampleRate=" + info.sampleRate
				+ " language=" + (info.language != null ? info.language : ""));
			}
		}
		
		boolean trySelectTvCompatibleAudioTrack(boolean forceAlternative) {
			if (!isTvDevice || player == null) return false;
			if (!forceAlternative && tvAudioFallbackChecked) return false;
			tvAudioFallbackChecked = true;
			
			java.util.List<TrackInfo> tracks = getAudioTracks();
			TrackInfo selected = null;
			for (TrackInfo track : tracks) if (track.selected) { selected = track; break; }
			
			if (!forceAlternative && selected != null && selected.supported && !isRiskyTvAudio(selected)) {
				return false;
			}
			
			TrackInfo best = null;
			int bestScore = Integer.MIN_VALUE;
			for (TrackInfo track : tracks) {
				if (!track.supported) continue;
				if (forceAlternative && selected != null && track.id == selected.id) continue;
				int score = tvAudioCompatibilityScore(track);
				if (score > bestScore) { bestScore = score; best = track; }
			}
			if (best == null || (selected != null && best.id == selected.id)) return false;
			
			Log.w(TAG, "TV_AUDIO_FALLBACK from=" + (selected != null ? selected.codec : "none")
			+ " to=" + best.codec + " mime=" + best.mimeType);
			selectAudioTrack(best.id);
			return true;
		}
		
		private boolean isRiskyTvAudio(TrackInfo track) {
			String value = ((track.mimeType != null ? track.mimeType : "") + " "
			+ (track.codec != null ? track.codec : "")).toLowerCase(Locale.US);
			return value.contains("dts") || value.contains("truehd") || value.contains("true-hd");
		}
		
		private int tvAudioCompatibilityScore(TrackInfo track) {
			String value = ((track.mimeType != null ? track.mimeType : "") + " "
			+ (track.codec != null ? track.codec : "")).toLowerCase(Locale.US);
			int score;
			if (value.contains("mp4a") || value.contains("aac")) score = 120;
			else if (value.contains("ac-3") || value.contains("ac3")) score = 110;
			else if (value.contains("e-ac-3") || value.contains("eac3")) score = 100;
			else if (value.contains("mpeg")) score = 90;
			else if (value.contains("opus")) score = 80;
			else if (value.contains("vorbis")) score = 75;
			else if (value.contains("flac")) score = 65;
			else if (value.contains("dts") || value.contains("truehd") || value.contains("true-hd")) score = 10;
			else score = 50;
			if (track.channelCount > 6) score -= 15;
			if (track.channelCount > 0 && track.channelCount <= 2) score += 5;
			return score;
		}
		
		private int encodeTrackId(int groupIndex, int trackIndex) {
			return ((groupIndex & 0x7FFF) << 16) | (trackIndex & 0xFFFF);
		}
		
		private ExternalSubtitleEntry findExternalEntry(String formatId, String label) {
			for (ExternalSubtitleEntry entry : externalSubtitles) {
				if (entry.id.equals(formatId)) return entry;
				if (label != null && entry.title != null && entry.title.equals(label)) return entry;
			}
			return null;
		}
		
		private void selectTrackById(int encodedId, int type) {
			if (player == null) return;
			int wantedGroup = (encodedId >>> 16) & 0x7FFF;
			int wantedTrack = encodedId & 0xFFFF;
			Tracks tracks = player.getCurrentTracks();
			int groupIndex = 0;
			for (Tracks.Group group : tracks.getGroups()) {
				if (groupIndex == wantedGroup && group.getType() == type && wantedTrack < group.length) {
					TrackSelectionOverride override = new TrackSelectionOverride(group.getMediaTrackGroup(), wantedTrack);
					PlaybackChoiceMemory.saveLanguage(PlayerActivity.this,
							type == C.TRACK_TYPE_AUDIO ? "audio" : "text",
							group.getTrackFormat(wantedTrack).language);
					player.setTrackSelectionParameters(
					player.getTrackSelectionParameters().buildUpon()
					.setTrackTypeDisabled(type, false)
					.clearOverridesOfType(type)
					.setOverrideForType(override)
					.build()
					);
					return;
				}
				groupIndex++;
			}
		}
		
		void selectAudioTrack(int id) { selectTrackById(id, C.TRACK_TYPE_AUDIO); }
		void selectSubtitleTrack(int id) { selectTrackById(id, C.TRACK_TYPE_TEXT); }
		
		void disableSubtitles() {
			if (player == null) return;
			PlaybackChoiceMemory.saveLanguage(PlayerActivity.this, "text", "off");
			player.setTrackSelectionParameters(
			player.getTrackSelectionParameters().buildUpon()
			.clearOverridesOfType(C.TRACK_TYPE_TEXT)
			.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
			.build()
			);
		}
		
		void addSubtitle(String path, String title) {
			addSubtitle(path, title, null);
		}

		void addSubtitle(String path, String title, String language) {
			if (path == null || path.trim().isEmpty() || player == null || currentSource == null) return;
			String id = "streamix_ext_" + (nextExternalSubtitleId++);
			externalSubtitles.add(new ExternalSubtitleEntry(
			id,
			path,
			title != null ? title : new File(path).getName(),
			language
			));
			rebuildCurrentMediaItem(true);
		}
		
		void removeSubtitleTrack(int id) {
			TrackInfo target = null;
			for (TrackInfo info : getSubtitleTracks()) {
				if (info.id == id && info.external) { target = info; break; }
			}
			if (target == null || target.externalConfigId == null) return;
			for (int i = externalSubtitles.size() - 1; i >= 0; i--) {
				if (target.externalConfigId.equals(externalSubtitles.get(i).id)) externalSubtitles.remove(i);
			}
			rebuildCurrentMediaItem(true);
		}
		
		private void rebuildCurrentMediaItem(boolean preservePlayState) {
			if (player == null || currentSource == null) return;
			long position = Math.max(0L, player.getCurrentPosition());
			boolean playWhenReady = player.getPlayWhenReady();
			player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build());
			player.setMediaItem(buildMediaItem(currentSource), position);
			player.prepare();
			if (preservePlayState) player.setPlayWhenReady(playWhenReady);
		}
		
		double getSubtitleDelay() {
			return subtitleDelayUs / 1_000_000.0;
		}

		void setSubtitleDelay(double delaySeconds) {
			double safeDelay = Math.max(-10.0, Math.min(10.0, delaySeconds));

			subtitleDelayUs =
				clampSubtitleDelayUs(
					Math.round(safeDelay * 1_000_000.0)
				);
		}

		void commitSubtitleDelay() {
			if (player == null) return;

			long position = Math.max(0L, player.getCurrentPosition());
			boolean playWhenReady = player.getPlayWhenReady();

			player.seekTo(position);
			player.setPlayWhenReady(playWhenReady);
		}

		double getSubtitleScale() { return subtitleScale; }

		void setSubtitleScale(double scale) {
			subtitleScale =
			Math.max(
				0.6,
				Math.min(1.8, scale)
			);

			SubtitleView subtitleView =
			playerView.getSubtitleView();

			if (subtitleView != null) {
				subtitleView.setFractionalTextSize(
					SubtitleView.DEFAULT_TEXT_SIZE_FRACTION
					* (float) subtitleScale
				);
			}
		}

		void applySubtitleAppearance(
		boolean customized,
		int textColor,
		int backgroundColor,
		int backgroundOpacityPercent,
		int edgeColor,
		int edgeType,
		String fontKey,
		int textScalePercent,
		int positionPercent
		) {
			SubtitleView subtitleView =
			playerView.getSubtitleView();

			if (subtitleView == null) {
				return;
			}

			if (!customized) {
				subtitleScale = 1.0;

				subtitleView.setApplyEmbeddedStyles(true);
				subtitleView.setApplyEmbeddedFontSizes(true);
				subtitleView.setUserDefaultStyle();
				subtitleView.setUserDefaultTextSize();

				/*
				 * PlayerView/SubtitleView's normal default is close to 8%.
				 * Explicitly restore it because a previous custom position
				 * may otherwise survive a style reset.
				 */
				subtitleView.setBottomPaddingFraction(0.08f);

				return;
			}

			int safeOpacity =
			Math.max(
				0,
				Math.min(
					100,
					backgroundOpacityPercent
				)
			);

			int alpha =
			Math.round(
				255f
				* safeOpacity
				/ 100f
			);

			int effectiveBackground =
			Color.argb(
				alpha,
				Color.red(backgroundColor),
				Color.green(backgroundColor),
				Color.blue(backgroundColor)
			);

			int safeTextScale =
			Math.max(
				70,
				Math.min(
					180,
					textScalePercent
				)
			);

			int safePosition =
			Math.max(
				0,
				Math.min(
					100,
					positionPercent
				)
			);

			subtitleScale =
			safeTextScale / 100.0;

			/*
			 * 0% = close to the bottom safe area.
			 * 100% = considerably higher for users who want captions
			 * away from controls, letterboxing or a TV bezel.
			 */
			float bottomPaddingFraction =
			0.02f
			+
			(
				0.28f
				* safePosition
				/ 100f
			);

			android.graphics.Typeface typeface =
			resolveSubtitleTypeface(fontKey);

			androidx.media3.ui.CaptionStyleCompat style =
			new androidx.media3.ui.CaptionStyleCompat(
				textColor,
				effectiveBackground,
				Color.TRANSPARENT,
				edgeType,
				edgeColor,
				typeface
			);

			/*
			 * Custom mode intentionally overrides embedded ASS/WebVTT
			 * styling so the user's chosen appearance is consistent.
			 */
			subtitleView.setApplyEmbeddedStyles(false);
			subtitleView.setApplyEmbeddedFontSizes(false);
			subtitleView.setStyle(style);

			subtitleView.setFractionalTextSize(
				SubtitleView.DEFAULT_TEXT_SIZE_FRACTION
				* (float) subtitleScale
			);

			subtitleView.setBottomPaddingFraction(
				bottomPaddingFraction
			);
		}

		private android.graphics.Typeface resolveSubtitleTypeface(
		String key
		) {
			if ("sans_medium".equals(key)) {
				return android.graphics.Typeface.create(
					"sans-serif-medium",
					android.graphics.Typeface.NORMAL
				);
			}

			if ("sans_bold".equals(key)) {
				return android.graphics.Typeface.create(
					"sans-serif",
					android.graphics.Typeface.BOLD
				);
			}

			if ("sans_condensed".equals(key)) {
				return android.graphics.Typeface.create(
					"sans-serif-condensed",
					android.graphics.Typeface.NORMAL
				);
			}

			if ("serif".equals(key)) {
				return android.graphics.Typeface.SERIF;
			}

			if ("mono".equals(key)) {
				return android.graphics.Typeface.MONOSPACE;
			}

			return android.graphics.Typeface.SANS_SERIF;
		}

		void destroyPlayer() {
			progressHandler.removeCallbacksAndMessages(null);
			if (embed != null) {
				embed.destroy();
				embed = null;
			}
			if (governor != null) {
				StreamixNetworkQuality.recordSession(
				PlayerActivity.this,
				governor.getWatchedMs(),
				governor.getStallCount()
				);
				StreamixRewards.reportWatch(PlayerActivity.this, governor.getWatchedMs());
				governor.release();
				governor = null;
			}
			if (playerView != null) playerView.setPlayer(null);
			if (player != null) {
				player.release();
				player = null;
			}
			listener = null;
		}
	}
	
	private void updateMedia3TrackLabels() {
		if (binding == null || mediaPlayer == null) return;
		java.util.List<StreamixMedia3Player.TrackInfo> audioTracks = mediaPlayer.getAudioTracks();
		for (StreamixMedia3Player.TrackInfo track : audioTracks) {
			if (!track.selected) continue;
			String value = track.language != null && !track.language.trim().isEmpty() && !"und".equalsIgnoreCase(track.language)
			? track.language.toUpperCase(Locale.US)
			: (track.codec != null && !track.codec.trim().isEmpty() ? track.codec.toUpperCase(Locale.US) : "Default");
			binding.audioValue.setText(value);
			break;
		}
		StreamixMedia3Player.TrackInfo selectedSubtitle = mediaPlayer.getSelectedSubtitleTrack();
		if (selectedSubtitle == null) {
			binding.subtitleValue.setText("Off");
		} else {
			binding.subtitleValue.setText(selectedSubtitle.getDisplayName());
		}
	}
	
	private void updateMedia3VideoMetadata(VideoSize videoSize) {
		if (binding == null || videoSize == null || videoSize.height <= 0) return;
		String quality = videoSize.height >= 2000 ? "4K" : videoSize.height + "p";
		StringBuilder meta = new StringBuilder(quality);
		if (mediaPlayer != null && mediaPlayer.getPlayer() != null) {
			Format videoFormat = mediaPlayer.getPlayer().getVideoFormat();
			if (videoFormat != null && videoFormat.codecs != null && !videoFormat.codecs.trim().isEmpty()) {
				meta.append(" • ").append(videoFormat.codecs.toUpperCase(Locale.US));
			}
		}
		binding.videoMetadata.setText(meta.toString());
	}
	
	private static class PlayPauseMorphDrawable extends Drawable {
		
		/*
* progress:
*
* 0.0 = PLAY
* 1.0 = PAUSE
*/		
		private float progress = 0f;
		
		private boolean targetPause = false;
		private boolean stateInitialized = false;
		
		private final Paint paint =
		new Paint(
		Paint.ANTI_ALIAS_FLAG |
		Paint.DITHER_FLAG
		);
		
		private final CornerPathEffect cornerPathEffect;
		
		private final Path leftPath = new Path();
		private final Path rightPath = new Path();
		private final Path fullPlayPath = new Path();
		
		private ValueAnimator animator;
		
		
		/*
* PLAY
*
* Two overlapping halves are used during
* the morph so they can transform into
* two pause bars.
*/		
		private static final float[] LEFT_PLAY = {
			
			0.12f, 0.06f,
			
			0.515f, 0.275f,
			
			0.515f, 0.725f,
			
			0.12f, 0.94f
		};
		
		
		private static final float[] RIGHT_PLAY = {
			
			0.485f, 0.275f,
			
			0.90f, 0.50f,
			
			0.90f, 0.50f,
			
			0.485f, 0.725f
		};
		
		
		/*
* PAUSE
*/		
		private static final float[] LEFT_PAUSE = {
			
			0.27f, 0.12f,
			
			0.44f, 0.12f,
			
			0.44f, 0.88f,
			
			0.27f, 0.88f
		};
		
		
		private static final float[] RIGHT_PAUSE = {
			
			0.56f, 0.12f,
			
			0.73f, 0.12f,
			
			0.73f, 0.88f,
			
			0.56f, 0.88f
		};
		
		
		PlayPauseMorphDrawable(
		int color,
		float density
		) {
			
			paint.setStyle(
			Paint.Style.FILL
			);
			
			paint.setColor(
			color
			);
			
			/*
* Rounded external corners.
*
* 3.5dp gives a softer modern icon
* without making the triangle too fat.
*/			
			cornerPathEffect =
			new CornerPathEffect(
			3.5f * density
			);
			
			paint.setPathEffect(
			cornerPathEffect
			);
		}
		
		
		public void setShowingPause(
		boolean showPause,
		boolean animate
		) {
			
			float target =
			showPause
			? 1f
			: 0f;
			
			
			/*
* First state.
*
* Don't animate when the player screen
* is initially created.
*/			
			if (!stateInitialized) {
				
				stateInitialized = true;
				
				targetPause =
				showPause;
				
				progress =
				target;
				
				invalidateSelf();
				
				return;
			}
			
			
			/*
* Don't restart the animation when your
* 500ms player updater reports the same
* state again.
*/			
			if (targetPause == showPause) {
				
				if (
				!animate &&
				progress != target
				) {
					
					if (animator != null) {
						animator.cancel();
					}
					
					progress =
					target;
					
					invalidateSelf();
				}
				
				return;
			}
			
			
			targetPause =
			showPause;
			
			
			if (animator != null) {
				animator.cancel();
			}
			
			
			if (!animate) {
				
				progress =
				target;
				
				invalidateSelf();
				
				return;
			}
			
			
			/*
* Animate from the CURRENT progress.
*
* This also means if the user rapidly
* taps Play/Pause, the animation reverses
* smoothly instead of jumping.
*/			
			animator =
			ValueAnimator.ofFloat(
			progress,
			target
			);
			
			
			animator.setDuration(
			300L
			);
			
			
			animator.setInterpolator(
			new AccelerateDecelerateInterpolator()
			);
			
			
			animator.addUpdateListener(
			animation -> {
				
				progress =
				(Float)
				animation.getAnimatedValue();
				
				invalidateSelf();
			}
			);
			
			
			animator.start();
		}
		
		
		@Override
		public void draw(
		Canvas canvas
		) {
			
			Rect bounds =
			getBounds();
			
			
			if (
			bounds.width() <= 0 ||
			bounds.height() <= 0
			) {
				return;
			}
			
			
			float size =
			Math.min(
			bounds.width(),
			bounds.height()
			);
			
			
			float left =
			bounds.left +
			(
			bounds.width() -
			size
			) / 2f;
			
			
			float top =
			bounds.top +
			(
			bounds.height() -
			size
			) / 2f;
			
			
			/*
* IMPORTANT FIX:
*
* When completely in PLAY state,
* draw ONE triangle.
*
* This removes the internal split
* completely.
*/			
			if (progress <= 0.001f) {
				
				drawFullPlayIcon(
				canvas,
				left,
				top,
				size
				);
				
				return;
			}
			
			
			/*
* During the morph we still need two
* polygons because each half eventually
* becomes one pause bar.
*/			
			drawMorphPath(
			canvas,
			leftPath,
			LEFT_PLAY,
			LEFT_PAUSE,
			left,
			top,
			size
			);
			
			
			drawMorphPath(
			canvas,
			rightPath,
			RIGHT_PLAY,
			RIGHT_PAUSE,
			left,
			top,
			size
			);
			
			
			/*
* Remove the visual center seam while
* we're still close to PLAY.
*
* As PAUSE begins forming, the bridge
* gradually disappears.
*/			
			if (progress < 0.58f) {
				
				float seamStrength =
				1f -
				(
				progress /
				0.58f
				);
				
				
				drawPlaySeam(
				canvas,
				left,
				top,
				size,
				seamStrength
				);
			}
		}
		
		
		/*
* Draw the resting PLAY icon as ONE shape.
*
* No two halves means absolutely no visible
* center seam when playback is paused.
*/		
		private void drawFullPlayIcon(
		Canvas canvas,
		float left,
		float top,
		float size
		) {
			
			fullPlayPath.reset();
			
			
			fullPlayPath.moveTo(
			left + (0.12f * size),
			top + (0.06f * size)
			);
			
			
			fullPlayPath.lineTo(
			left + (0.90f * size),
			top + (0.50f * size)
			);
			
			
			fullPlayPath.lineTo(
			left + (0.12f * size),
			top + (0.94f * size)
			);
			
			
			fullPlayPath.close();
			
			
			paint.setPathEffect(
			cornerPathEffect
			);
			
			
			canvas.drawPath(
			fullPlayPath,
			paint
			);
		}
		
		
		/*
* Covers the internal rounded joint created
* because CornerPathEffect is applied to
* both morph polygons independently.
*/		
		private void drawPlaySeam(
		Canvas canvas,
		float left,
		float top,
		float size,
		float strength
		) {
			
			float centerX =
			left +
			(0.50f * size);
			
			
			/*
* Extend slightly beyond the original
* split coordinates.
*
* This specifically covers the little
* curved notch that can appear at the
* upper/lower joint.
*/			
			float seamTop =
			top +
			(0.255f * size);
			
			
			float seamBottom =
			top +
			(0.745f * size);
			
			
			float halfWidth =
			size *
			0.026f *
			strength;
			
			
			PathEffect oldEffect =
			paint.getPathEffect();
			
			
			/*
* This is an INTERNAL bridge.
*
* We deliberately don't round it.
*/			
			paint.setPathEffect(null);
			
			
			canvas.drawRect(
			centerX - halfWidth,
			seamTop,
			centerX + halfWidth,
			seamBottom,
			paint
			);
			
			
			paint.setPathEffect(
			oldEffect
			);
		}
		
		
		private void drawMorphPath(
		Canvas canvas,
		Path path,
		float[] playPoints,
		float[] pausePoints,
		float left,
		float top,
		float size
		) {
			
			path.reset();
			
			
			for (
			int i = 0;
			i < playPoints.length;
			i += 2
			) {
				
				float normalizedX =
				lerp(
				playPoints[i],
				pausePoints[i],
				progress
				);
				
				
				float normalizedY =
				lerp(
				playPoints[i + 1],
				pausePoints[i + 1],
				progress
				);
				
				
				float x =
				left +
				normalizedX * size;
				
				
				float y =
				top +
				normalizedY * size;
				
				
				if (i == 0) {
					
					path.moveTo(
					x,
					y
					);
					
				} else {
					
					path.lineTo(
					x,
					y
					);
				}
			}
			
			
			path.close();
			
			
			/*
* Make sure the rounded effect is active
* after drawPlaySeam temporarily disables it.
*/			
			paint.setPathEffect(
			cornerPathEffect
			);
			
			
			canvas.drawPath(
			path,
			paint
			);
		}
		
		
		private float lerp(
		float start,
		float end,
		float amount
		) {
			
			return start +
			(
			end -
			start
			) * amount;
		}
		
		
		@Override
		public void setAlpha(
		int alpha
		) {
			
			paint.setAlpha(
			alpha
			);
			
			invalidateSelf();
		}
		
		
		@Override
		public void setColorFilter(
		ColorFilter colorFilter
		) {
			
			paint.setColorFilter(
			colorFilter
			);
			
			invalidateSelf();
		}
		
		
		@Override
		public int getOpacity() {
			
			return PixelFormat.TRANSLUCENT;
		}
	}
	
	private void loadPlayerPresentationMetadata() {
		
		if (
		tmdbApi == null
		|| tmdbId <= 0L
		|| tmdbId > Integer.MAX_VALUE
		|| externalPlayback
		) {
			return;
		}
		
		tmdbApi.getMediaDetails(
		(int) tmdbId,
		mediaType,
		new TmdbApiClient.Callback<MediaDetails>() {
			
			@Override
			public void onSuccess(
			MediaDetails details
			) {
				
				if (
				details == null
				|| isFinishing()
				|| (
				Build.VERSION.SDK_INT >= 17
				&& isDestroyed()
				)
				) {
					return;
				}
				
				if (
				details.overview != null
				&& !details.overview.trim().isEmpty()
				) {
					playerOverview =
					details.overview.trim();
				}
				
				if (
				details.genresText != null
				&& !details.genresText.trim().isEmpty()
				) {
					playerGenres =
					details.genresText.trim();
				}
				
				if (
				details.runtimeText != null
				&& !details.runtimeText.trim().isEmpty()
				) {
					playerRuntime =
					details.runtimeText.trim();
				}
				
				if (
				details.originProviderName != null
				&& !details.originProviderName.trim().isEmpty()
				) {
					playerOriginProvider =
					details.originProviderName.trim();
				}
				
				if (
				(
				contentRating == null
				|| contentRating.trim().isEmpty()
				)
				&& details.certification != null
				&& !details.certification.trim().isEmpty()
				) {
					contentRating =
					details.certification.trim();
				}
				
				if (details.rating > 0) {
					playerMediaRating =
					details.rating;
				}
				
				if (
				(
				releaseYear == null
				|| releaseYear.trim().isEmpty()
				)
				&& details.releaseDate != null
				&& details.releaseDate.length() >= 4
				) {
					
					String year =
					details.releaseDate.substring(
					0,
					4
					);
					
					if (year.matches("\\d{4}")) {
						releaseYear = year;
					}
				}
			}
			
			@Override
			public void onError(
			String error
			) {
				
				Log.w(
				TAG,
				"Player presentation metadata unavailable: "
				+ error
				);
			}
		}
		);
	}
	
	
	private String buildNowPlayingMetadataText() {
		
		StringBuilder meta =
		new StringBuilder();
		
		appendOverlayMeta(
		meta,
		contentRating
		);
		
		if (seriesMode) {
			
			appendOverlayMeta(
			meta,
			"S"
			+ seasonNumber
			+ " E"
			+ episodeNumber
			);
			
		} else {
			
			appendOverlayMeta(
			meta,
			releaseYear
			);
		}
		
		appendOverlayMeta(
		meta,
		playerOriginProvider
		);
		
		appendOverlayMeta(
		meta,
		getOverlayQualityText()
		);
		
		return meta.toString();
	}
	
	
	private String buildPauseEpisodeText() {
		
		if (!seriesMode) {
			return "";
		}
		
		StringBuilder text =
		new StringBuilder();
		
		text.append(
		"Season "
		)
		.append(
		seasonNumber
		)
		.append(
		" • Episode "
		)
		.append(
		episodeNumber
		);
		
		if (
		episodeTitle != null
		&& !episodeTitle.trim().isEmpty()
		) {
			
			text.append(
			"  —  "
			)
			.append(
			episodeTitle.trim()
			);
		}
		
		return text.toString();
	}
	
	
	private String buildPauseMetadataText() {
		
		StringBuilder meta =
		new StringBuilder();
		
		appendOverlayMeta(
		meta,
		contentRating
		);
		
		appendOverlayMeta(
		meta,
		releaseYear
		);
		
		String runtime =
		playerRuntime;
		
		Episode episode =
		getCurrentEpisodeForOverlay();
		
		if (episode != null) {
			
			String episodeRuntime =
			episode.getRuntimeText();
			
			if (
			episodeRuntime != null
			&& !episodeRuntime.trim().isEmpty()
			) {
				runtime =
				episodeRuntime.trim();
			}
		}
		
		appendOverlayMeta(
		meta,
		runtime
		);
		
		double rating =
		playerMediaRating;
		
		if (
		episode != null
		&& episode.voteAverage > 0
		) {
			rating =
			episode.voteAverage;
		}
		
		if (rating > 0) {
			
			appendOverlayMeta(
			meta,
			"★ "
			+ String.format(
			Locale.US,
			"%.1f",
			rating
			)
			);
		}
		
		appendOverlayMeta(
		meta,
		getOverlayQualityText()
		);
		
		appendOverlayMeta(
		meta,
		playerOriginProvider
		);
		
		return meta.toString();
	}
	
	
	private String buildPauseDescription() {
		
		if (seriesMode) {
			
			Episode episode =
			getCurrentEpisodeForOverlay();
			
			if (
			episode != null
			&& episode.overview != null
			&& !episode.overview.trim().isEmpty()
			) {
				return episode.overview.trim();
			}
		}
		
		return playerOverview != null
		? playerOverview.trim()
		: "";
	}
	
	
	private Episode getCurrentEpisodeForOverlay() {
		
		if (
		!seriesMode
		|| currentSeasonDetails == null
		|| currentSeasonDetails.episodes == null
		) {
			return null;
		}
		
		int index =
		findCurrentEpisodeIndex();
		
		if (
		index < 0
		|| index >=
		currentSeasonDetails.episodes.size()
		) {
			return null;
		}
		
		return currentSeasonDetails
		.episodes
		.get(index);
	}
	
	
	private String getOverlayQualityText() {
		
		if (youtubePlayback) {
			return getYouTubeQualityLabel();
		}
		
		if (externalPlayback) {
			return "Original";
		}
		
		String quality = "";
		
		if (
		sourceQuality != null
		&& !sourceQuality.trim().isEmpty()
		) {
			
			quality =
			sourceQuality.trim();
			
		} else if (
		offlinePlayback
		&& offlineQuality != null
		&& !offlineQuality.trim().isEmpty()
		) {
			
			quality =
			offlineQuality.trim();
			
		} else if (
		selectedQuality != null
		&& !selectedQuality.trim().isEmpty()
		) {
			
			quality =
			selectedQuality.trim();
		}
		
		if (quality.isEmpty()) {
			return "";
		}
		
		String label =
		displayQualityLabel(
		quality
		);
		
		if (
		"Auto".equalsIgnoreCase(
		label
		)
		) {
			return "";
		}
		
		return label;
	}
	
	
	private void appendOverlayMeta(
	StringBuilder builder,
	String value
	) {
		
		if (
		builder == null
		|| value == null
		|| value.trim().isEmpty()
		) {
			return;
		}
		
		if (builder.length() > 0) {
			builder.append(" • ");
		}
		
		builder.append(
		value.trim()
		);
	}
	
	private void showPlayerLoginRequiredDialog() {
		
		if (
		isFinishing()
		|| isDestroyed()
		) {
			return;
		}
		
		final Dialog dialog =
		new Dialog(
		this
		);
		
		dialog.requestWindowFeature(
		Window.FEATURE_NO_TITLE
		);
		
		dialog.setCancelable(
		false
		);
		
		dialog.setCanceledOnTouchOutside(
		false
		);
		
		
		// ============================================================
		// FULL-SCREEN DIALOG ROOT
		// ============================================================
		
		FrameLayout screen =
		new FrameLayout(
		this
		);
		
		screen.setPadding(
		dp(16),
		dp(16),
		dp(16),
		dp(16)
		);
		
		
		// ============================================================
		// PREMIUM CARD
		// ============================================================
		
		LinearLayout card =
		new LinearLayout(
		this
		);
		
		card.setOrientation(
		LinearLayout.VERTICAL
		);
		
		card.setGravity(
		Gravity.CENTER_HORIZONTAL
		);
		
		card.setPadding(
		dp(28),
		dp(26),
		dp(28),
		dp(24)
		);
		
		
		GradientDrawable cardBackground =
		new GradientDrawable();
		
		cardBackground.setShape(
		GradientDrawable.RECTANGLE
		);
		
		cardBackground.setColor(
		Color.parseColor(
		"#F2141416"
		)
		);
		
		cardBackground.setCornerRadius(
		dp(24)
		);
		
		cardBackground.setStroke(
		dp(1),
		Color.parseColor(
		"#32FFFFFF"
		)
		);
		
		card.setBackground(
		cardBackground
		);
		
		
		FrameLayout.LayoutParams cardParams =
		new FrameLayout.LayoutParams(
		FrameLayout.LayoutParams.MATCH_PARENT,
		FrameLayout.LayoutParams.WRAP_CONTENT,
		Gravity.CENTER
		);
		
		cardParams.leftMargin =
		dp(4);
		
		cardParams.rightMargin =
		dp(4);
		
		screen.addView(
		card,
		cardParams
		);
		
		
		// ============================================================
		// BRAND / LOCK MARK
		// ============================================================
		
		TextView mark =
		new TextView(
		this
		);
		
		mark.setText(
		"▶"
		);
		
		mark.setTextSize(
		22
		);
		
		mark.setTextColor(
		Color.parseColor(
		"#111111"
		)
		);
		
		mark.setGravity(
		Gravity.CENTER
		);
		
		
		GradientDrawable markBackground =
		new GradientDrawable();
		
		markBackground.setShape(
		GradientDrawable.OVAL
		);
		
		markBackground.setColor(
		Color.parseColor(
		"#D5EA32"
		)
		);
		
		mark.setBackground(
		markBackground
		);
		
		
		LinearLayout.LayoutParams markParams =
		new LinearLayout.LayoutParams(
		dp(58),
		dp(58)
		);
		
		markParams.bottomMargin =
		dp(18);
		
		card.addView(
		mark,
		markParams
		);
		
		
		// ============================================================
		// TITLE
		// ============================================================
		
		TextView titleView =
		new TextView(
		this
		);
		
		titleView.setText(
		"Sign in to watch"
		);
		
		titleView.setTextColor(
		Color.WHITE
		);
		
		titleView.setTextSize(
		23
		);
		
		titleView.setGravity(
		Gravity.CENTER
		);
		
		titleView.setTypeface(
		Typeface.DEFAULT,
		Typeface.BOLD
		);
		
		card.addView(
		titleView,
		new LinearLayout.LayoutParams(
		LinearLayout.LayoutParams.MATCH_PARENT,
		LinearLayout.LayoutParams.WRAP_CONTENT
		)
		);
		
		
		// ============================================================
		// DESCRIPTION
		// ============================================================
		
		TextView messageView =
		new TextView(
		this
		);
		
		messageView.setText(
		"Sign in to your Streamix account to start watching and keep your progress synced across devices."
		);
		
		messageView.setTextColor(
		Color.parseColor(
		"#B8B8BE"
		)
		);
		
		messageView.setTextSize(
		14
		);
		
		messageView.setGravity(
		Gravity.CENTER
		);
		
		messageView.setLineSpacing(
		0f,
		1.12f
		);
		
		
		LinearLayout.LayoutParams messageParams =
		new LinearLayout.LayoutParams(
		LinearLayout.LayoutParams.MATCH_PARENT,
		LinearLayout.LayoutParams.WRAP_CONTENT
		);
		
		messageParams.topMargin =
		dp(9);
		
		messageParams.bottomMargin =
		dp(23);
		
		card.addView(
		messageView,
		messageParams
		);
		
		
		// ============================================================
		// ACTION ROW
		// ============================================================
		
		LinearLayout actionRow =
		new LinearLayout(
		this
		);
		
		actionRow.setOrientation(
		LinearLayout.HORIZONTAL
		);
		
		actionRow.setGravity(
		Gravity.CENTER
		);
		
		
		LinearLayout.LayoutParams actionRowParams =
		new LinearLayout.LayoutParams(
		LinearLayout.LayoutParams.MATCH_PARENT,
		dp(52)
		);
		
		card.addView(
		actionRow,
		actionRowParams
		);
		
		
		// ============================================================
		// EXIT BUTTON
		// ============================================================
		
		TextView exitButton =
		new TextView(
		this
		);
		
		exitButton.setText(
		"Exit player"
		);
		
		exitButton.setTextSize(
		14
		);
		
		exitButton.setTextColor(
		Color.WHITE
		);
		
		exitButton.setGravity(
		Gravity.CENTER
		);
		
		exitButton.setTypeface(
		Typeface.DEFAULT,
		Typeface.BOLD
		);
		
		exitButton.setClickable(
		true
		);
		
		exitButton.setFocusable(
		true
		);
		
		
		GradientDrawable exitBackground =
		new GradientDrawable();
		
		exitBackground.setColor(
		Color.parseColor(
		"#202024"
		)
		);
		
		exitBackground.setCornerRadius(
		dp(15)
		);
		
		exitBackground.setStroke(
		dp(1),
		Color.parseColor(
		"#3A3A40"
		)
		);
		
		exitButton.setBackground(
		exitBackground
		);
		
		
		LinearLayout.LayoutParams exitParams =
		new LinearLayout.LayoutParams(
		0,
		LinearLayout.LayoutParams.MATCH_PARENT,
		1f
		);
		
		exitParams.rightMargin =
		dp(6);
		
		actionRow.addView(
		exitButton,
		exitParams
		);
		
		
		// ============================================================
		// SIGN-IN BUTTON
		// ============================================================
		
		TextView signInButton =
		new TextView(
		this
		);
		
		signInButton.setText(
		"Sign in"
		);
		
		signInButton.setTextSize(
		15
		);
		
		signInButton.setTextColor(
		Color.parseColor(
		"#101104"
		)
		);
		
		signInButton.setGravity(
		Gravity.CENTER
		);
		
		signInButton.setTypeface(
		Typeface.DEFAULT,
		Typeface.BOLD
		);
		
		signInButton.setClickable(
		true
		);
		
		signInButton.setFocusable(
		true
		);
		
		
		GradientDrawable signInBackground =
		new GradientDrawable();
		
		signInBackground.setColor(
		Color.parseColor(
		"#D5EA32"
		)
		);
		
		signInBackground.setCornerRadius(
		dp(15)
		);
		
		signInButton.setBackground(
		signInBackground
		);
		
		
		LinearLayout.LayoutParams signInParams =
		new LinearLayout.LayoutParams(
		0,
		LinearLayout.LayoutParams.MATCH_PARENT,
		1f
		);
		
		signInParams.leftMargin =
		dp(6);
		
		actionRow.addView(
		signInButton,
		signInParams
		);
		
		
		// ============================================================
		// ACTIONS
		// ============================================================
		
		exitButton.setOnClickListener(
		new View.OnClickListener() {
			
			@Override
			public void onClick(
			View view
			) {
				
				dialog.dismiss();
				
				if (!isFinishing()) {
					finish();
				}
			}
		}
		);
		
		
		signInButton.setOnClickListener(
		new View.OnClickListener() {
			
			@Override
			public void onClick(
			View view
			) {
				
				dialog.dismiss();
				
				Intent loginIntent =
				new Intent(
				PlayerActivity.this,
				LoginActivity.class
				);
				
				loginIntent.addFlags(
				Intent.FLAG_ACTIVITY_CLEAR_TOP
				);
				
				startActivity(
				loginIntent
				);
				
				/*
* Close the uninitialized player.
* After login, the user returns to Details/Home
* and can press Play again.
*/				
				finish();
			}
		}
		);
		
		
		// ============================================================
		// TV REMOTE FOCUS
		// ============================================================
		
		
		exitButton.setId(
		View.generateViewId()
		);
		
		signInButton.setId(
		View.generateViewId()
		);
		
		exitButton.setNextFocusRightId(
		signInButton.getId()
		);
		
		signInButton.setNextFocusLeftId(
		exitButton.getId()
		);
		
		
		dialog.setContentView(
		screen
		);
		
		Window window =
		dialog.getWindow();
		
		if (window != null) {
			
			window.setBackgroundDrawable(
			new ColorDrawable(
			Color.TRANSPARENT
			)
			);
			
			window.addFlags(
			WindowManager.LayoutParams.FLAG_DIM_BEHIND
			);
			
			WindowManager.LayoutParams attributes =
			window.getAttributes();
			
			attributes.dimAmount =
			0.82f;
			
			window.setAttributes(
			attributes
			);
		}
		
		
		dialog.setOnShowListener(
		new DialogInterface.OnShowListener() {
			
			@Override
			public void onShow(
			DialogInterface dialogInterface
			) {
				
				Window shownWindow =
				dialog.getWindow();
				
				if (shownWindow != null) {
					
					int screenWidth =
					getResources()
					.getDisplayMetrics()
					.widthPixels;
					
					int maximumWidth =
					isTvDevice
					? dp(560)
					: dp(470);
					
					int dialogWidth =
					Math.min(
					maximumWidth,
					screenWidth - dp(32)
					);
					
					shownWindow.setLayout(
					dialogWidth,
					WindowManager.LayoutParams.WRAP_CONTENT
					);
				}
				
				signInButton.requestFocus();
				
				card.setAlpha(
				0f
				);
				
				card.setScaleX(
				0.94f
				);
				
				card.setScaleY(
				0.94f
				);
				
				card.animate()
				.alpha(1f)
				.scaleX(1f)
				.scaleY(1f)
				.setDuration(220L)
				.start();
			}
		}
		);
		
		
		dialog.show();
	}
	
}
