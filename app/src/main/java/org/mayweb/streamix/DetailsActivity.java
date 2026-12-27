package org.mayweb.streamix;

import android.animation.*;
import android.app.*;
import android.content.*;
import android.content.Intent;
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
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.*;
import androidx.recyclerview.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.Adapter;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;
import com.budiyev.android.codescanner.*;
import com.google.android.material.*;
import com.google.firebase.FirebaseApp;
import com.shobhitpuri.custombuttons.*;
import java.io.*;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.text.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.mayweb.streamix.preload.PlaybackPreloader;
import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.source.ui.SourceSelectionDialog;
import org.mayweb.streamix.source.ui.ExternalPlaybackPreparationDialog;
import org.mayweb.streamix.addon.ui.AddonManagerActivity;
import org.mayweb.streamix.addon.ui.AddonOnboardingActivity;
import org.mayweb.streamix.addon.ui.AddonTransferTvDialog;
import org.mayweb.streamix.addon.transfer.AddonTransferSession;
import org.mayweb.streamix.settings.StreamixSettings;
import org.mayweb.streamix.torrent.LocalTorrentPlaybackResolver;
import org.mayweb.streamix.playback.StreamixMediaRouter;
import org.mayweb.streamix.metadata.TmdbImdbResolver;
import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.remote.StreamixRemoteMedia;
import org.mayweb.streamix.remote.StreamixRemoteProtocol;

public class DetailsActivity extends AppCompatActivity {

	/*
	 * Only one collapsed Details mini-player should survive at a time.
	 * When another DetailsActivity opens from the Activity underneath,
	 * the old collapsed preview is released and finished immediately.
	 * WeakReference avoids keeping a destroyed Activity alive.
	 */
	private static WeakReference<DetailsActivity> activeDetailsInstance =
	new WeakReference<DetailsActivity>(null);
	
	private TmdbApiClient tmdbApi;
	
	private int mediaId = 0;
	private String mediaType = "movie";
	private String title = "";
	private String overview = "";
	private String posterUrl = "";
	private String backdropUrl = "";
	private String transitionName = "";
	private String trailerUrl = "";
	private String trailerKey = "";
	private MediaDetails currentDetails;

	// Rich branded metadata row. Built programmatically so mobile/TV XML stay compatible.
	private HorizontalScrollView detailRichMetaScroll;
	private LinearLayout detailRichMetaRow;
	private DetailMetaChip detailImdbMetaChip;
	private DetailMetaChip detailTmdbMetaChip;
	private DetailMetaChip detailVotesMetaChip;
	private DetailMetaChip detailYearMetaChip;
	private DetailMetaChip detailCountryMetaChip;
	private DetailMetaChip detailTypeMetaChip;
	private DetailMetaChip detailGenreMetaChip;
	private DetailMetaChip detailCertificationMetaChip;
	private DetailMetaChip detailRuntimeMetaChip;
	private ImageView detailStudioFallbackIcon;

	private String releaseDate = "";
	private String releaseYear = "";
	
	// ============================================================
	// FAST EXTERNAL PLAYER HANDOFF
	// ============================================================
	
	private final Handler externalPlayerHandler =
	new Handler(Looper.getMainLooper());
	
	private Runnable externalPlayerPollRunnable;
	private String pendingExternalPreloadKey = "";
	private long pendingExternalDeadlineElapsed = 0L;
	private boolean externalPlaybackClaimOwned = false;
	private ExternalPlaybackPreparationDialog externalPreparationDialog;
	
	
	// ============================================================
	// PLAYBACK SOURCE PICKER UI
	// ============================================================

	private void setupSourcePickerUi() {
		View buttons = findViewById(R.id.detailButtons);

		if (!(buttons instanceof ViewGroup)) {
			return;
		}


		android.view.ViewParent rawParent = buttons.getParent();

		if (!(rawParent instanceof ViewGroup)) {
			return;
		}


		ViewGroup normalParent =
		(ViewGroup) rawParent;


		ViewGroup targetParent =
		tvDeviceLayout
		? (ViewGroup) buttons
		: normalParent;


		View sourceRoot =
		LayoutInflater.from(this)
		.inflate(
		R.layout.detail_source_picker,
		targetParent,
		false
		);


		playbackSourceRow =
		sourceRoot.findViewById(
		R.id.playbackSourceRow
		);

		playbackSourceContent =
		sourceRoot.findViewById(
		R.id.playbackSourceContent
		);

		playbackSourceSkeleton =
		sourceRoot.findViewById(
		R.id.playbackSourceSkeleton
		);

		playbackSourceStatusText =
		sourceRoot.findViewById(
		R.id.playbackSourceStatusText
		);

		playbackSourceMetaText =
		sourceRoot.findViewById(
		R.id.playbackSourceMetaText
		);

		playbackSourceActionText =
		sourceRoot.findViewById(
		R.id.playbackSourceActionText
		);

		playbackSourceChevronIcon =
		sourceRoot.findViewById(
		R.id.playbackSourceChevronIcon
		);


		if (
		playbackSourceRow == null
		|| playbackSourceContent == null
		|| playbackSourceSkeleton == null
		|| playbackSourceStatusText == null
		|| playbackSourceMetaText == null
		|| playbackSourceActionText == null
		|| playbackSourceChevronIcon == null
		) {
			return;
		}


		if (tvDeviceLayout) {
			/*
			 * TV: source selection becomes a compact hero action next to
			 * My List instead of a giant full-width card.
			 */
			int saveIndex =
			targetParent.indexOfChild(
			binding.detailSaveButton
			);

			int insertIndex =
			saveIndex >= 0
			? saveIndex + 1
			: targetParent.getChildCount();

			targetParent.addView(
			sourceRoot,
			Math.min(
			insertIndex,
			targetParent.getChildCount()
			)
			);


			binding.detailSaveButton
			.setNextFocusRightId(
			R.id.playbackSourceRow
			);

			playbackSourceRow
			.setNextFocusLeftId(
			R.id.detailSaveButton
			);

		} else {
			int buttonIndex =
			normalParent.indexOfChild(
			buttons
			);

			normalParent.addView(
			sourceRoot,
			Math.max(
			0,
			buttonIndex
			)
			);
		}


		playbackSourceRow.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				openPlaybackSourcePicker();
			}
		}
		);


		playbackSourceRow.setOnFocusChangeListener(
		new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(
			View view,
			boolean hasFocus
			) {
				if (!tvDeviceLayout) {
					return;
				}

				/* XML selector owns the actual focus visual. */
				playbackSourceRow.animate().cancel();
				playbackSourceRow.animate()
				.scaleX(hasFocus ? 1.035f : 1f)
				.scaleY(hasFocus ? 1.035f : 1f)
				.setDuration(110L)
				.start();
			}
		}
		);
	}


	private LinearLayout buildSourceDiscoverySkeleton() {
		LinearLayout root = new LinearLayout(this);
		root.setOrientation(LinearLayout.HORIZONTAL);
		root.setGravity(Gravity.CENTER_VERTICAL);

		LinearLayout copy = new LinearLayout(this);
		copy.setOrientation(LinearLayout.VERTICAL);

		SkeletonShimmerView titleBar = new SkeletonShimmerView(this);
		titleBar.setBackgroundResource(R.drawable.bg_skeleton_round);
		titleBar.setClipToOutline(true);
		copy.addView(
		titleBar,
		new LinearLayout.LayoutParams(
		tvDeviceLayout ? sourceUiDp(280) : sourceUiDp(205),
		sourceUiDp(18)
		)
		);

		SkeletonShimmerView metaBar = new SkeletonShimmerView(this);
		metaBar.setBackgroundResource(R.drawable.bg_skeleton_round);
		metaBar.setClipToOutline(true);
		LinearLayout.LayoutParams metaParams =
		new LinearLayout.LayoutParams(
		tvDeviceLayout ? sourceUiDp(220) : sourceUiDp(155),
		sourceUiDp(12)
		);
		metaParams.topMargin = sourceUiDp(7);
		copy.addView(metaBar, metaParams);

		root.addView(
		copy,
		new LinearLayout.LayoutParams(
		0,
		LinearLayout.LayoutParams.WRAP_CONTENT,
		1f
		)
		);

		SkeletonShimmerView actionBar = new SkeletonShimmerView(this);
		actionBar.setBackgroundResource(R.drawable.bg_skeleton_round);
		actionBar.setClipToOutline(true);
		LinearLayout.LayoutParams actionParams =
		new LinearLayout.LayoutParams(
		sourceUiDp(72),
		sourceUiDp(22)
		);
		actionParams.leftMargin = sourceUiDp(10);
		root.addView(actionBar, actionParams);

		return root;
	}


	private void setSourceDiscoveryLoading(boolean loading) {
		if (playbackSourceRow == null) {
			return;
		}


		if (playbackSourceSkeleton != null) {
			playbackSourceSkeleton.setVisibility(
			loading ? View.VISIBLE : View.GONE
			);
		}


		if (playbackSourceContent != null) {
			playbackSourceContent.setVisibility(
			loading ? View.GONE : View.VISIBLE
			);
		}


		playbackSourceRow.setClickable(!loading);
		playbackSourceRow.setFocusable(!loading);


		setPlaybackButtonSkeleton(
		binding != null ? binding.detailPlayButton : null,
		true,
		loading
		);


		setPlaybackButtonSkeleton(
		binding != null ? binding.detailDownloadButton : null,
		false,
		loading
		);
	}


	private void setPlaybackButtonSkeleton(
	LinearLayout button,
	boolean playButton,
	boolean loading
	) {
		if (button == null) {
			return;
		}

		View skeleton =
		playButton ? playButtonSkeleton : downloadButtonSkeleton;

		if (loading) {
			for (int i = 0; i < button.getChildCount(); i++) {
				View child = button.getChildAt(i);
				if (child != skeleton) {
					child.setVisibility(View.GONE);
				}
			}

			if (skeleton == null) {
				SkeletonShimmerView shimmer =
				new SkeletonShimmerView(this);
				shimmer.setBackgroundResource(R.drawable.bg_skeleton_round);
				shimmer.setClipToOutline(true);

				LinearLayout.LayoutParams params =
				new LinearLayout.LayoutParams(
				playButton ? sourceUiDp(110) : sourceUiDp(24),
				sourceUiDp(24)
				);

				button.addView(shimmer, params);
				skeleton = shimmer;

				if (playButton) {
					playButtonSkeleton = shimmer;
				} else {
					downloadButtonSkeleton = shimmer;
				}
			}

			skeleton.setVisibility(View.VISIBLE);
			button.setEnabled(false);
			button.setClickable(false);

		} else {
			if (skeleton != null) {
				skeleton.setVisibility(View.GONE);
			}

			for (int i = 0; i < button.getChildCount(); i++) {
				View child = button.getChildAt(i);
				if (child != skeleton) {
					child.setVisibility(View.VISIBLE);
				}
			}

			button.setEnabled(true);
			button.setClickable(true);
		}
	}


	private void updateSourceActionVisual(
	String text,
	boolean enabled
	) {
		if (playbackSourceActionText != null) {
			playbackSourceActionText.setText(text);
			playbackSourceActionText.setTextColor(
			enabled
			? Color.parseColor("#D5EA32")
			: Color.parseColor("#777B80")
			);

			playbackSourceActionText.setVisibility(
			tvDeviceLayout ? View.GONE : View.VISIBLE
			);
		}


		if (playbackSourceChevronIcon != null) {
			playbackSourceChevronIcon.setVisibility(
			enabled ? View.VISIBLE : View.GONE
			);

			playbackSourceChevronIcon.setColorFilter(
			enabled
			? Color.parseColor("#D5EA32")
			: Color.parseColor("#777B80")
			);
		}
	}


	private void updateSourcePickerUi(
	PlaybackPreloader.State state
	) {
		if (
		playbackSourceRow == null
		|| playbackSourceStatusText == null
		|| playbackSourceMetaText == null
		|| playbackSourceActionText == null
		|| state == null
		) {
			return;
		}

		String status = state.getStatus();
		StreamSource source = state.getRecommendedSource();
		int count = state.getSourceCount();

		if (tvDeviceLayout) {
			updateTvCompactSourcePickerUi(
			state,
			status,
			source,
			count
			);
			return;
		}

		if (PlaybackPreloader.State.STATUS_SEARCHING.equals(status)) {
			setSourceDiscoveryLoading(true);
			return;
		}
		
		setSourceDiscoveryLoading(false);

		if (PlaybackPreloader.State.STATUS_PREPARING.equals(status)) {
			playbackSourceStatusText.setText(
			buildSourceStatusTitle(count, source, "Preparing")
			);
			playbackSourceMetaText.setText(buildSourceMetaLineWithEpisode(source));
			updateSourceActionVisual(count > 0 ? "Sources" : "Please wait", count > 0);
			playbackSourceActionText.setTextColor(
			count > 0
			? Color.parseColor("#D5EA32")
			: Color.parseColor("#777B80")
			);
			return;
		}

		if (PlaybackPreloader.State.STATUS_READY.equals(status)) {
			playbackSourceStatusText.setText(
			buildSourceStatusTitle(count, source, "Best")
			);
			playbackSourceMetaText.setText(buildSourceMetaLineWithEpisode(source));
			updateSourceActionVisual("Sources", true);
			playbackSourceActionText.setTextColor(Color.parseColor("#D5EA32"));
			return;
		}

		if (PlaybackPreloader.State.STATUS_NO_ADDONS.equals(status)) {
			playbackSourceStatusText.setText("No playback add-ons installed");
			playbackSourceMetaText.setText("Install a compatible playback provider");
			updateSourceActionVisual("Add-ons", true);
			playbackSourceActionText.setTextColor(Color.parseColor("#D5EA32"));
			return;
		}

		if (PlaybackPreloader.State.STATUS_NO_SOURCES.equals(status)) {
			playbackSourceStatusText.setText("No sources found");
			playbackSourceMetaText.setText(
			state.getMessage() != null
			? state.getMessage()
			: "Try again"
			);
			updateSourceActionVisual("Retry", true);
			playbackSourceActionText.setTextColor(Color.parseColor("#D5EA32"));
			return;
		}

		if (PlaybackPreloader.State.STATUS_CONNECTION_ERROR.equals(status)) {
			playbackSourceStatusText.setText("Connection problem");
			playbackSourceMetaText.setText(
			state.getMessage() != null && !state.getMessage().trim().isEmpty()
			? state.getMessage()
			: "Check your internet connection and retry"
			);
			updateSourceActionVisual("Retry", true);
			playbackSourceActionText.setTextColor(Color.parseColor("#D5EA32"));
			return;
		}

		if (PlaybackPreloader.State.STATUS_ERROR.equals(status)) {
			playbackSourceStatusText.setText("Source preparation failed");
			playbackSourceMetaText.setText(
			state.getMessage() != null
			? state.getMessage()
			: "Try another source or retry"
			);
			updateSourceActionVisual(count > 0 ? "Sources" : "Retry", true);
			playbackSourceActionText.setTextColor(Color.parseColor("#D5EA32"));
		}
	}


	private void updateTvCompactSourcePickerUi(
	PlaybackPreloader.State state,
	String status,
	StreamSource source,
	int count
	) {
		if (PlaybackPreloader.State.STATUS_SEARCHING.equals(status)) {
			setSourceDiscoveryLoading(true);
			return;
		}


		setSourceDiscoveryLoading(false);
		playbackSourceStatusText.setText("Sources");


		if (PlaybackPreloader.State.STATUS_PREPARING.equals(status)) {
			playbackSourceMetaText.setText(
			buildTvCompactSourceMeta(
			count,
			source,
			"Preparing"
			)
			);
			updateSourceActionVisual("Sources", count > 0);
			return;
		}


		if (PlaybackPreloader.State.STATUS_READY.equals(status)) {
			playbackSourceMetaText.setText(
			buildTvCompactSourceMeta(
			count,
			source,
			"Ready"
			)
			);
			updateSourceActionVisual("Sources", true);
			return;
		}


		if (PlaybackPreloader.State.STATUS_NO_ADDONS.equals(status)) {
			playbackSourceMetaText.setText("No add-ons installed");
			updateSourceActionVisual("Add-ons", true);
			return;
		}


		if (PlaybackPreloader.State.STATUS_NO_SOURCES.equals(status)) {
			playbackSourceMetaText.setText("No sources • Retry");
			updateSourceActionVisual("Retry", true);
			return;
		}


		if (PlaybackPreloader.State.STATUS_CONNECTION_ERROR.equals(status)) {
			playbackSourceMetaText.setText("Connection problem \u2022 Retry");
			updateSourceActionVisual("Retry", true);
			return;
		}


		if (PlaybackPreloader.State.STATUS_ERROR.equals(status)) {
			playbackSourceMetaText.setText(
			count > 0
			? count + " available • Choose source"
			: "Source failed • Retry"
			);
			updateSourceActionVisual(
			count > 0 ? "Sources" : "Retry",
			true
			);
		}
	}


	private String buildTvCompactSourceMeta(
	int count,
	StreamSource source,
	String fallback
	) {
		ArrayList<String> parts =
		new ArrayList<>();


		if (count > 0) {
			parts.add(
			count
			+ (
			count == 1
			? " source"
			: " sources"
			)
			);
		}


		if (source != null) {
			String quality = source.getQualityLabel();
			String release = source.getReleaseType();

			StringBuilder best =
			new StringBuilder();

			if (quality != null && !quality.trim().isEmpty()) {
				best.append(quality.trim());
			}

			if (release != null && !release.trim().isEmpty()) {
				if (best.length() > 0) {
					best.append(" ");
				}
				best.append(release.trim());
			}

			if (best.length() > 0) {
				parts.add(best.toString());
			}
		}


		if (parts.isEmpty()) {
			return fallback;
		}


		StringBuilder out =
		new StringBuilder();

		for (int i = 0; i < parts.size(); i++) {
			if (i > 0) {
				out.append(" • ");
			}
			out.append(parts.get(i));
		}

		return out.toString();
	}


	private String buildSourceStatusTitle(
	int count,
	StreamSource source,
	String prefix
	) {
		String countText =
		count
		+ (
		count == 1
		? " source"
		: " sources"
		);

		if (source == null) {
			return countText;
		}

		String best = source.getQualityLabel();
		String release = source.getReleaseType();

		if (
		release != null
		&& !release.trim().isEmpty()
		) {
			best += " " + release.trim();
		}

		return countText
		+ " • "
		+ prefix
		+ ": "
		+ best;
	}


	private String buildSourceMetaLineWithEpisode(
	StreamSource source
	) {
		String base = buildSourceMetaLine(source);

		if (
		isCurrentMediaSeries()
		&& sourcePickerSeason >= 0
		&& sourcePickerEpisode > 0
		) {
			return "S"
			+ sourcePickerSeason
			+ " E"
			+ sourcePickerEpisode
			+ " • "
			+ base;
		}

		return base;
	}


	private String buildSourceMetaLine(
	StreamSource source
	) {
		if (source == null) {
			return "Playback source";
		}

		ArrayList<String> parts = new ArrayList<>();

		if (
		source.getAddonName() != null
		&& !source.getAddonName().trim().isEmpty()
		) {
			parts.add(source.getAddonName().trim());
		}

		if (
		source.getCodec() != null
		&& !source.getCodec().trim().isEmpty()
		) {
			parts.add(source.getCodec().trim());
		}

		if (
		source.getAudio() != null
		&& !source.getAudio().trim().isEmpty()
		) {
			parts.add(source.getAudio().trim());
		}

		if (
		source.getReadableSize() != null
		&& !source.getReadableSize().trim().isEmpty()
		) {
			parts.add(source.getReadableSize().trim());
		}

		if (source.getPeers() > 0) {
			parts.add(
			source.getPeers()
			+ (
			source.getPeers() == 1
			? " peer"
			: " peers"
			)
			);
		}

		if (parts.isEmpty()) {
			return source.getSourceTypeLabel();
		}

		StringBuilder out = new StringBuilder();

		for (int i = 0; i < parts.size(); i++) {
			if (i > 0) {
				out.append(" • ");
			}
			out.append(parts.get(i));
		}

		return out.toString();
	}


	private void openPlaybackSourcePicker() {
		if (normalizeStreamingImdbId(streamingImdbId).isEmpty()) {
			if (!streamingImdbResolveInFlight) {
				resolveStreamingImdbIdentityForDetails();
			}

			Toast.makeText(
			this,
			streamingImdbResolveInFlight
			? "Resolving playback identity..."
			: "Retrying playback identity...",
			Toast.LENGTH_SHORT
			).show();
			return;
		}

		if (
		latestPlaybackPreloadState != null
		&& PlaybackPreloader.State.STATUS_NO_ADDONS.equals(
		latestPlaybackPreloadState.getStatus()
		)
		) {
			if (isAddonTransferTvDevice()) {
				showTvAddonTransfer(false);
			} else {
				AddonOnboardingActivity.open(this);
			}
			return;
		}

		List<StreamSource> sources =
		PlaybackPreloader.getSources(playbackPreloadKey);

		if (sources == null || sources.isEmpty()) {
			if (
			latestPlaybackPreloadState != null
			&& (
			PlaybackPreloader.State.STATUS_NO_SOURCES.equals(
			latestPlaybackPreloadState.getStatus()
			)
			|| PlaybackPreloader.State.STATUS_ERROR.equals(
			latestPlaybackPreloadState.getStatus()
			)
			|| PlaybackPreloader.State.STATUS_CONNECTION_ERROR.equals(
			latestPlaybackPreloadState.getStatus()
			)
			)
			) {
				retryCurrentPlaybackSourceDiscovery();
				return;
			}

			Toast.makeText(
			this,
			"Sources are still being discovered.",
			Toast.LENGTH_SHORT
			).show();
			return;
		}

		StreamSource selected =
		PlaybackPreloader.getSelectedSource(playbackPreloadKey);

		if (
		selected == null
		&& latestPlaybackPreloadState != null
		) {
			selected =
			latestPlaybackPreloadState.getRecommendedSource();
		}

		SourceSelectionDialog.show(
		this,
		sources,
		selected,
		new SourceSelectionDialog.OnSourceSelectedListener() {
			@Override
			public void onSourceSelected(
			StreamSource source
			) {
				prepareManuallySelectedSource(source);
			}
		}
		);
	}


	private void prepareManuallySelectedSource(
	StreamSource source
	) {
		if (
		source == null
		|| playbackPreloadKey == null
		|| playbackPreloadKey.isEmpty()
		) {
			return;
		}

		PlaybackPreloader.selectSource(
		this,
		playbackPreloadKey,
		source,
		sourcePickerTitle,
		sourcePickerMediaType,
		sourcePickerSeason,
		sourcePickerEpisode,
		new PlaybackPreloader.Callback() {
			@Override
			public void onState(
			PlaybackPreloader.State state
			) {
				handlePlaybackPreloadState(state);
			}
		}
		);
	}


	private void retryCurrentPlaybackSourceDiscovery() {
		if (normalizeStreamingImdbId(streamingImdbId).isEmpty()) {
			resolveStreamingImdbIdentityForDetails();
			return;
		}

		if (
		sourcePickerVideoId == null
		|| sourcePickerVideoId.trim().isEmpty()
		) {
			if (isCurrentMediaSeries()) {
				Toast.makeText(
				this,
				"Choose an episode first.",
				Toast.LENGTH_SHORT
				).show();
			} else {
				startMoviePlaybackPreloadIfPossible();
			}
			return;
		}

		playbackPreloadKey =
		PlaybackPreloader.prepare(
		this,
		sourcePickerMediaType,
		sourcePickerVideoId,
		sourcePickerTitle,
		sourcePickerSeason,
		sourcePickerEpisode,
		new PlaybackPreloader.Callback() {
			@Override
			public void onState(
			PlaybackPreloader.State state
			) {
				handlePlaybackPreloadState(state);
			}
		}
		);
	}


	private boolean isAddonTransferTvDevice() {
		return tvDeviceLayout
		|| AddonTransferTvDialog.isTvDevice(this);
	}


	private boolean showTvAddonTransferIfNeeded(
	boolean resumePlayback
	) {
		if (
		!isAddonTransferTvDevice()
		|| AddonTransferSession.hasEnabledAddons(this)
		) {
			return false;
		}

		showTvAddonTransfer(resumePlayback);
		return true;
	}


	private void showTvAddonTransfer(
	final boolean resumePlayback
	) {
		if (isFinishing() || isDestroyed()) {
			return;
		}

		AddonTransferTvDialog.show(
		this,
		true,
		new AddonTransferTvDialog.Listener() {
			@Override
			public void onTransferComplete(
			int added,
			int updated,
			int failed
			) {
				if (isFinishing() || isDestroyed()) {
					return;
				}

				if (resumePlayback) {
					/*
					 * Retry Play itself. openPlayerActivity() rebuilds/uses
					 * the correct movie or episode preload, so we avoid
					 * starting a duplicate discovery job here.
					 */
					binding.getRoot().postDelayed(
					new Runnable() {
						@Override
						public void run() {
							if (!isFinishing() && !isDestroyed()) {
								openPlayerActivity();
							}
						}
					},
					250L
					);
				} else {
					retryCurrentPlaybackSourceDiscovery();
				}
			}

			@Override
			public void onCancelled() {
			}
		}
		);
	}


	private GradientDrawable createSourceRowBackground(
	boolean focused
	) {
		GradientDrawable drawable = new GradientDrawable();
		drawable.setShape(GradientDrawable.RECTANGLE);
		drawable.setCornerRadius(sourceUiDp(12));
		drawable.setColor(
		Color.parseColor(
		focused
		? "#20251A"
		: "#16181B"
		)
		);
		drawable.setStroke(
		sourceUiDp(focused ? 2 : 1),
		Color.parseColor(
		focused
		? "#D5EA32"
		: "#303338"
		)
		);
		return drawable;
	}


	private int sourceUiDp(
	float value
	) {
		return Math.round(
		value
		* getResources()
		.getDisplayMetrics()
		.density
		);
	}


	// ============================================================
	// LOCAL STREAMING PRELOAD
	// ============================================================
	
	private static final String STREAMING_PRELOAD_TAG =
	"StreamixPreload";
	
	private String streamingImdbId = "";
	private boolean streamingImdbResolveInFlight = false;
	private String playbackPreloadKey = "";
	private boolean playbackLaunchRequested = false;
	
	private ViewGroup playbackSourceRow;
	private View playbackSourceContent;
	private View playbackSourceSkeleton;
	private ImageView playbackSourceChevronIcon;
	private View playButtonSkeleton;
	private View downloadButtonSkeleton;
	private TextView playbackSourceStatusText;
	private TextView playbackSourceMetaText;
	private TextView playbackSourceActionText;
	private PlaybackPreloader.State latestPlaybackPreloadState;
	
	private String sourcePickerMediaType = "movie";
	private String sourcePickerVideoId = "";
	private String sourcePickerTitle = "";
	private int sourcePickerSeason = 0;
	private int sourcePickerEpisode = 0;
	
	private EpisodeAdapter episodeAdapter;
	
	private final ArrayList<Season> availableSeasons =
	new ArrayList<>();
	
	private final HashMap<Integer, SeasonDetails> loadedSeasons =
	new HashMap<>();
	
	private Season selectedSeason = null;
	private boolean seasonRequestRunning = false;
	
	private PopupWindow seasonPopupWindow;
	private View seasonPopupContentView;
	private boolean seasonPopupClosing = false;
	
	private int seasonLoadGeneration = 0;
	private boolean tvDeviceLayout = false;
	
	private boolean pendingEpisodeDownloadScroll = false;
	
	
	@Nullable
	private DetailTvBinder.DetailViews detailTvViews;
	
	private StreamixAccountApiClient accountApi;
	
	private boolean isInWatchlist = false;
	private boolean watchlistRequestRunning = false;
	
	private int detailProgressLoadGeneration = 0;
	private int detailResumeSeconds = 0;
	private boolean seriesProgressLookupFinished = false;
	private boolean seriesUserSelectedSeason = false;
	private int seriesPlaybackTargetSeason = -1;
	private int seriesPlaybackTargetEpisode = -1;
	private int seriesPlaybackTargetResumeSeconds = 0;
	
	private MediaCommentsPanel mediaCommentsPanel;
	private boolean detailsCommentsSelected = false;
	private int detailsCommentCount = -1;


	// ============================================================
	// MOBILE FEATURED TRAILER SHEET
	//
	// Mobile only. TV keeps the existing Details layout untouched.
	// The trailer is created programmatically so details.xml does not
	// need to be changed and Sketchware cannot overwrite the player UI.
	// ============================================================

	private static final int FEATURED_TRAILER_STATE_EXPANDED = 0;
	private static final int FEATURED_TRAILER_STATE_MINI = 1;

	private static final int FEATURED_TRAILER_MINI_HEIGHT_DP = 96;
	private static final int FEATURED_TRAILER_MINI_VIDEO_WIDTH_DP = 170;
	private static final int FEATURED_TRAILER_COMPACT_HEADER_HEIGHT_DP = 208;

	private static final long FEATURED_TRAILER_BUFFER_DELAY_MS = 180L;

	private FrameLayout featuredTrailerRoot;
	private View featuredTrailerBackgroundDim;
	private FrameLayout featuredTrailerDetailsSheet;
	private LinearLayout featuredTrailerDetailsContent;
	private FrameLayout featuredTrailerContainer;
	private PlayerView featuredTrailerPlayerView;
	private View featuredTrailerTopScrim;
	private LinearLayout featuredTrailerBufferOverlay;
	private FrameLayout featuredTrailerLoaderHost;
	private TextView featuredTrailerBufferText;
	private LinearLayout featuredTrailerMiniInfo;
	private TextView featuredTrailerMiniTitle;
	private TextView featuredTrailerMiniMeta;
	private TextView featuredTrailerMiniClose;
	private androidx.cardview.widget.CardView featuredTrailerBackButton;
	private androidx.cardview.widget.CardView featuredTrailerMuteButton;
	private TrailerAudioIconView featuredTrailerAudioIcon;
	private FrameLayout featuredTrailerReplayOverlay;
	private FrameLayout featuredTrailerReplayButton;
	private TextView featuredTrailerReplayLabel;
	private StreamixLoaderView featuredTrailerLoader;

	private ExoPlayer featuredTrailerPlayer;

	private boolean featuredTrailerSheetReady = false;
	private boolean featuredTrailerAvailable = false;
	private boolean featuredTrailerRequestRunning = false;
	private boolean featuredTrailerActivityDestroyed = false;
	private boolean featuredTrailerLoaderVisible = false;
	private boolean featuredTrailerHasPlayed = false;
	private boolean featuredTrailerEnded = false;
	private boolean featuredTrailerUserPaused = false;
	private boolean featuredTrailerLifecyclePaused = false;
	private boolean featuredTrailerDismissInProgress = false;
	private boolean featuredTrailerMiniWindowMode = false;
	private boolean featuredTrailerInteractiveExpandFromMini = false;
	private ValueAnimator featuredTrailerSnapAnimator;

	private int featuredTrailerState = FEATURED_TRAILER_STATE_EXPANDED;
	private int featuredTrailerExpandedHeightPx = 0;
	private int featuredTrailerCollapsedY = 0;
	private int featuredTrailerFullWindowHeightPx = 0;
	private int featuredTrailerStatusBarInsetPx = 0;
	private int featuredTrailerNavigationBarInsetPx = 0;
	private int featuredTrailerOriginalHeaderHeight = 0;
	private int featuredTrailerPlaybackRetryCount = 0;
	private int featuredTrailerOriginalWindowWidth = WindowManager.LayoutParams.MATCH_PARENT;
	private int featuredTrailerOriginalWindowHeight = WindowManager.LayoutParams.MATCH_PARENT;
	private int featuredTrailerOriginalWindowGravity = Gravity.TOP | Gravity.START;

	private String featuredTrailerStreamUrl = "";
	private String featuredTrailerStreamType = "";
	private String featuredTrailerMimeType = "";
	private long featuredTrailerExpiresAt = 0L;

	private float featuredTrailerDownX = 0f;
	private float featuredTrailerDownY = 0f;
	private float featuredTrailerStartTranslationY = 0f;
	private float featuredTrailerDragDeltaY = 0f;
	private boolean featuredTrailerDragging = false;
	private boolean featuredTrailerGestureCandidate = false;
	private int featuredTrailerTouchSlop = 0;
	private VelocityTracker featuredTrailerVelocityTracker;

	private final Handler featuredTrailerHandler =
	new Handler(Looper.getMainLooper());

	private final Runnable featuredTrailerDelayedBufferOverlay =
	new Runnable() {
		@Override
		public void run() {
			if (
			featuredTrailerActivityDestroyed
			|| featuredTrailerPlayer == null
			|| featuredTrailerPlayer.getPlaybackState()
			!= Player.STATE_BUFFERING
			) {
				return;
			}

			showFeaturedTrailerLoader("Buffering");
		}
	};
	
	
	// ============================================================
	// DETAILS LOADING
	// ============================================================
	
	private boolean detailDataLoading = true;
	
	private String lastPosterRequestUrl = "";
	private String lastBackdropRequestUrl = "";
	
	
	private final Runnable detailResumeShimmerRunnable =
	new Runnable() {
		
		@Override
		public void run() {
			
			SkeletonShimmerView
			.setGlobalPaused(
			false
			);
		}
	};
	private DetailsBinding binding;
	private String receivedMediaType = "";
	private String mediaIdTm = "";
	
	private Intent intent = new Intent();

	private final StreamixRemoteManager.TvEventListener remoteTvListener =
	new StreamixRemoteManager.TvEventListener() {
		@Override
		public void onRemotePairingCode(String code, String controllerName) {
			StreamixRemoteManager.showPairingCodeDialog(
			DetailsActivity.this,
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
			if (media == null) return;
			if (media.isLocalDownload()) {
				StreamixRemoteManager.openLocalDownloadPlayback(DetailsActivity.this, media);
				return;
			}
			StreamixMediaRouter.playLocal(
			DetailsActivity.this,
			buildRemoteRouterRequest(media)
			);
		}

		@Override
		public void onRemoteHostStateChanged(boolean running, String message) {
		}
	};
	
	@Override
	protected void onCreate(Bundle _savedInstanceState) {
		super.onCreate(_savedInstanceState);

		/*
		 * If the previous Details screen is currently a YouTube-style
		 * collapsed mini-player, the user has moved on to another title.
		 * Stop/release that old preview before this new Details UI appears.
		 */
		replacePreviousCollapsedDetailsInstance();

		getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
		getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
		setupSharedElementTransition();
		binding = DetailsBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		StreamixRemoteManager.ensureTvHost(this);
		initialize(_savedInstanceState);
		FirebaseApp.initializeApp(this);
		initializeLogic();
	}
	
	private void replacePreviousCollapsedDetailsInstance() {
		DetailsActivity previous = activeDetailsInstance.get();

		if (
			previous != null
			&& previous != this
			&& previous.shouldCloseForNewDetailsInstance()
		) {
			previous.finishCollapsedDetailsForReplacement();
		}

		activeDetailsInstance =
		new WeakReference<DetailsActivity>(this);
	}

	private boolean shouldCloseForNewDetailsInstance() {
		if (isFinishing()) {
			return false;
		}

		if (
			Build.VERSION.SDK_INT >= 17
			&& isDestroyed()
		) {
			return false;
		}

		return featuredTrailerMiniWindowMode
			|| (
				featuredTrailerAvailable
				&& featuredTrailerState
				== FEATURED_TRAILER_STATE_MINI
			);
	}

	private void finishCollapsedDetailsForReplacement() {
		if (
		playbackPreloadKey != null
		&& !playbackPreloadKey.isEmpty()
		) {
			PlaybackPreloader.releaseNow(
			this,
			playbackPreloadKey
			);
		}

		/*
		 * This is intentionally immediate. The new DetailsActivity means the
		 * user selected another title from the screen underneath, so the old
		 * mini preview must not keep playing or remain in the back stack.
		 */
		featuredTrailerDismissInProgress = true;
		featuredTrailerRequestRunning = false;
		featuredTrailerHandler.removeCallbacksAndMessages(null);

		if (featuredTrailerPlayer != null) {
			try {
				featuredTrailerPlayer.stop();
			} catch (Exception ignored) {
			}
		}

		releaseFeaturedTrailerPlayer();
		releaseFeaturedTrailerVelocityTracker();

		if (!isFinishing()) {
			finish();
			overridePendingTransition(0, 0);
		}
	}

	private void initialize(Bundle _savedInstanceState) {
		
		binding.detailBackdropImage.setOnLongClickListener(new View.OnLongClickListener() {
			@Override
			public boolean onLongClick(View _view) {
				copyTrailerInfoToClipboard();
				return true;
			}
		});
		
		binding.detailBackdropImage.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				
			}
		});
		
		binding.btnBack.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				handleDetailsBackAction();
			}
		});
		
		binding.detailPlayButton.setOnLongClickListener(new View.OnLongClickListener() {
			@Override
			public boolean onLongClick(View _view) {
				
				return true;
			}
		});
		
		binding.detailPlayButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				openPlayerActivity();
			}
		});
		
		binding.detailSaveButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				toggleCurrentWatchlist();
			}
		});
		
		binding.detailDownloadButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				handleHeroDownloadClick();
			}
		});
	}
	
	private void initializeLogic() {
		_makeStatusBarTransparent();
		_nativeColor("n", "n");
		
		
		// ========================================================
		// INTENT
		// ========================================================
		
		readIntentData();
		setupRichDetailMetadataUi();
		
		
		// ========================================================
		// INITIAL SKELETON STATE
		// ========================================================
		
		prepareDetailLoadingState();
		
		
		/*
	 * Title, overview and artwork URLs were already passed
	 * by the previous screen, so use them immediately.
	 */
		bindInitialData();
		
		
		// ========================================================
		// API
		// ========================================================
		
		accountApi =
		new StreamixAccountApiClient(
		this
		);
		
		
		tmdbApi =
		new TmdbApiClient(
		this
		);
		
		
		setupDetailsSocialUi();
		
		// ========================================================
		// DEVICE-SPECIFIC UI
		// ========================================================
		
		setupTvDetailsIfAvailable();
		setupSourcePickerUi();
		if (tvDeviceLayout) {
			TvDetailsStyle.apply(this, detailTvViews, new TvDetailsStyle.Imdb() {
				@Override
				public String get() {
					return streamingImdbId;
				}
			});
		}
		setSourceDiscoveryLoading(true);

		/*
		 * Resolve TMDB -> IMDb independently of the mobile trailer UI.
		 * This is required on Android TV because loadFeaturedTrailer() is
		 * intentionally mobile-only, so TV must not depend on the trailer
		 * response to obtain the IMDb identity used by Stremio add-ons.
		 */
		resolveStreamingImdbIdentityForDetails();
		
		
		initializeSeasonUi();
		
		
		/*
		 * Mobile-only YouTube-style featured trailer sheet.
		 * TV layouts are intentionally left unchanged.
		 */
		setupFeaturedTrailerSheet();
		
		
		setupDetailScrollShimmerPerformance();
		
		
		// ========================================================
		// WATCHLIST
		// ========================================================
		
		updateWatchlistIcon(
		false
		);
		
		
		checkCurrentWatchlistState();
		
		
		// ========================================================
		// FULL DETAILS
		// ========================================================
		
		loadFullDetails();
		
		/*
		 * Trailer lookup is independent of TMDB details and can run
		 * in parallel. The backend resolves TMDB -> IMDb -> HLS/MP4.
		 */
		loadFeaturedTrailer();
		
	}
	
	@Override
	public void onDestroy() {
		StreamixRemoteManager.unregisterTvListener(remoteTvListener);
		externalPlayerHandler.removeCallbacksAndMessages(null);
		if (externalPreparationDialog != null) {
			externalPreparationDialog.dismiss();
			externalPreparationDialog = null;
		}
		
		/*
		 * External playback is now launched directly from DetailsActivity.
		 * If this screen is really finishing after the external player is done,
		 * release the claimed torrent. If Android destroys us only for memory
		 * while another player is still active, leave it alone so playback is
		 * not cut off underneath the external app.
		 */
		if (externalPlaybackClaimOwned && isFinishing()) {
			PlaybackPreloader.releaseClaimedPlayback();
			externalPlaybackClaimOwned = false;
		} else if (
		!playbackLaunchRequested
		&& playbackPreloadKey != null
		&& !playbackPreloadKey.isEmpty()
		) {
			PlaybackPreloader.release(
			this,
			playbackPreloadKey
			);
		}

		featuredTrailerActivityDestroyed = true;

		featuredTrailerHandler.removeCallbacksAndMessages(null);
		cancelFeaturedTrailerSnapAnimator();
		releaseFeaturedTrailerVelocityTracker();
		releaseFeaturedTrailerPlayer();

		if (
		binding != null &&
		binding.detailScroll != null
		) {
			binding.detailScroll.removeCallbacks(
				detailResumeShimmerRunnable
			);
		}

		SkeletonShimmerView.setGlobalPaused(false);

		if (tmdbApi != null) {
			tmdbApi.shutdown();
		}

		if (accountApi != null) {
			accountApi.shutdown();
		}

		DetailsActivity active = activeDetailsInstance.get();
		if (active == this) {
			activeDetailsInstance.clear();
		}

		super.onDestroy();
	}

	@Override
	public void onBackPressed() {
		handleDetailsBackAction();
	}

	@Override
	public void onResume() {
		super.onResume();
		StreamixRemoteManager.registerTvListener(this, remoteTvListener);
		
		playbackLaunchRequested = false;

		/*
		 * If this DetailsActivity was uncovered after another Details screen
		 * closed, make it the active candidate again. This keeps replacement
		 * cleanup correct even across Details -> Details -> Back navigation.
		 */
		activeDetailsInstance =
		new WeakReference<DetailsActivity>(this);

		featuredTrailerLifecyclePaused = false;
		resumeFeaturedTrailerForLifecycle();

		checkCurrentWatchlistState();
		refreshDetailPlayButtonState();

		if (
		detailsCommentsSelected &&
		mediaCommentsPanel != null
		) {
			mediaCommentsPanel.refresh();
		}
	}

	@Override
	public void onPause() {
		/*
		 * In mini-window mode the Details window deliberately gives
		 * focus/touch priority back to the Activity underneath. Do not
		 * pause the trailer merely because that underlying window becomes
		 * active. onStop() still pauses playback when Streamix actually
		 * leaves the foreground.
		 */
		if (!featuredTrailerMiniWindowMode) {
			featuredTrailerLifecyclePaused = true;
			pauseFeaturedTrailerForLifecycle();
		}

		SkeletonShimmerView.setGlobalPaused(false);
		StreamixRemoteManager.unregisterTvListener(remoteTvListener);

		super.onPause();
	}

	@Override
	protected void onStart() {
		super.onStart();

		if (featuredTrailerMiniWindowMode) {
			featuredTrailerLifecyclePaused = false;
			resumeFeaturedTrailerForLifecycle();
		}
	}

	@Override
	protected void onStop() {
		featuredTrailerLifecyclePaused = true;
		pauseFeaturedTrailerForLifecycle();
		super.onStop();
	}


	// ============================================================
	// MOBILE FEATURED TRAILER — SETUP
	// ============================================================

	private void setupFeaturedTrailerSheet() {
		if (
		tvDeviceLayout
		|| featuredTrailerSheetReady
		|| binding == null
		|| binding.detailScroll == null
		) {
			return;
		}

		View rootView = binding.getRoot();

		if (!(rootView instanceof FrameLayout)) {
			/*
			 * Current mobile details.xml uses FrameLayout as its root.
			 * If that ever changes, fail safely and keep the old page.
			 */
			return;
		}

		if (binding.detailScroll.getParent() != rootView) {
			return;
		}

		featuredTrailerRoot = (FrameLayout) rootView;
		featuredTrailerRoot.setBackgroundColor(Color.TRANSPARENT);

		/*
		 * DetailsActivity already uses the transparent-details theme in
		 * the manifest. Keeping the root transparent lets the activity
		 * underneath show while the sheet is minimized/dismissed.
		 */
		getWindow().setBackgroundDrawable(
			new ColorDrawable(Color.TRANSPARENT)
		);
		getWindow().clearFlags(
			WindowManager.LayoutParams.FLAG_DIM_BEHIND
		);

		featuredTrailerTouchSlop =
		ViewConfiguration.get(this).getScaledTouchSlop();

		WindowManager.LayoutParams originalWindowParams =
		getWindow().getAttributes();

		featuredTrailerOriginalWindowWidth =
		originalWindowParams.width;

		featuredTrailerOriginalWindowHeight =
		originalWindowParams.height;

		featuredTrailerOriginalWindowGravity =
		originalWindowParams.gravity;

		featuredTrailerBackgroundDim = new View(this);
		featuredTrailerBackgroundDim.setBackgroundColor(Color.BLACK);
		featuredTrailerBackgroundDim.setAlpha(1f);

		featuredTrailerRoot.removeView(binding.detailScroll);

		featuredTrailerRoot.addView(
			featuredTrailerBackgroundDim,
			new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT
			)
		);

		featuredTrailerDetailsSheet = new FrameLayout(this);
		featuredTrailerDetailsSheet.setBackgroundColor(Color.BLACK);
		featuredTrailerDetailsSheet.setClipChildren(true);
		featuredTrailerDetailsSheet.setClipToPadding(true);

		featuredTrailerDetailsContent = new LinearLayout(this);
		featuredTrailerDetailsContent.setOrientation(LinearLayout.VERTICAL);
		featuredTrailerDetailsContent.setBackgroundColor(Color.BLACK);
		featuredTrailerDetailsContent.setClipToPadding(false);

		featuredTrailerContainer = createFeaturedTrailerContainer();
		featuredTrailerContainer.setVisibility(View.GONE);

		featuredTrailerExpandedHeightPx = detailDp(230);

		featuredTrailerDetailsContent.addView(
			featuredTrailerContainer,
			new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				featuredTrailerExpandedHeightPx
			)
		);

		featuredTrailerDetailsContent.addView(
			binding.detailScroll,
			new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				0,
				1f
			)
		);

		featuredTrailerDetailsSheet.addView(
			featuredTrailerDetailsContent,
			new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT
			)
		);

		featuredTrailerRoot.addView(
			featuredTrailerDetailsSheet,
			new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT
			)
		);

		featuredTrailerRoot.addOnLayoutChangeListener(
			new View.OnLayoutChangeListener() {
				@Override
				public void onLayoutChange(
				View v,
				int left,
				int top,
				int right,
				int bottom,
				int oldLeft,
				int oldTop,
				int oldRight,
				int oldBottom
				) {
					if (
					right - left != oldRight - oldLeft
					|| bottom - top != oldBottom - oldTop
					) {
						updateFeaturedTrailerMetrics();
					}
				}
			}
		);

		featuredTrailerSheetReady = true;

		featuredTrailerRoot.post(
			new Runnable() {
				@Override
				public void run() {
					configureFeaturedTrailerEdgeToEdge();
					updateFeaturedTrailerSystemInsets();
					updateFeaturedTrailerOverlayInsets();
					updateFeaturedTrailerMetrics();
				}
			}
		);
	}

	private FrameLayout createFeaturedTrailerContainer() {
		FrameLayout container = new FrameLayout(this);
		container.setBackgroundColor(Color.BLACK);
		container.setClipChildren(true);
		container.setClipToPadding(true);

		featuredTrailerPlayerView = new PlayerView(this);
		featuredTrailerPlayerView.setBackgroundColor(Color.BLACK);
		featuredTrailerPlayerView.setUseController(false);
		/*
		 * Fill the whole trailer viewport without distorting the picture.
		 * ZOOM preserves aspect ratio and center-crops only the overflow,
		 * avoiding the black letter/pillar bars produced by FIT for trailers
		 * whose aspect ratio is not exactly the same as our player box.
		 */
		featuredTrailerPlayerView.setResizeMode(
			AspectRatioFrameLayout.RESIZE_MODE_ZOOM
		);
		featuredTrailerPlayerView.setKeepScreenOn(true);

		container.addView(
			featuredTrailerPlayerView,
			new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT
			)
		);

		/*
		 * The video itself extends edge-to-edge under the status bar.
		 * A light transparent scrim keeps white status icons readable
		 * without creating a separate black status-bar strip.
		 */
		featuredTrailerTopScrim = new View(this);
		featuredTrailerTopScrim.setBackground(
			new GradientDrawable(
				GradientDrawable.Orientation.TOP_BOTTOM,
				new int[] {
					Color.parseColor("#A8000000"),
					Color.parseColor("#42000000"),
					Color.TRANSPARENT
				}
			)
		);
		featuredTrailerTopScrim.setClickable(false);
		featuredTrailerTopScrim.setFocusable(false);

		FrameLayout.LayoutParams topScrimParams =
		new FrameLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT,
			detailDp(78)
		);
		topScrimParams.gravity = Gravity.TOP;

		container.addView(
			featuredTrailerTopScrim,
			topScrimParams
		);

		featuredTrailerBufferOverlay = new LinearLayout(this);
		featuredTrailerBufferOverlay.setOrientation(LinearLayout.VERTICAL);
		featuredTrailerBufferOverlay.setGravity(Gravity.CENTER);
		featuredTrailerBufferOverlay.setBackgroundColor(Color.BLACK);
		featuredTrailerBufferOverlay.setClickable(false);
		featuredTrailerBufferOverlay.setFocusable(false);

		featuredTrailerLoaderHost = new FrameLayout(this);
		featuredTrailerLoader = new StreamixLoaderView(this);

		FrameLayout.LayoutParams loaderViewParams =
		new FrameLayout.LayoutParams(
			detailDp(74),
			detailDp(74)
		);
		loaderViewParams.gravity = Gravity.CENTER;

		featuredTrailerLoaderHost.addView(
			featuredTrailerLoader,
			loaderViewParams
		);

		LinearLayout.LayoutParams loaderHostParams =
		new LinearLayout.LayoutParams(
			detailDp(74),
			detailDp(74)
		);

		featuredTrailerBufferOverlay.addView(
			featuredTrailerLoaderHost,
			loaderHostParams
		);

		featuredTrailerBufferText = new TextView(this);
		featuredTrailerBufferText.setText("Loading preview");
		featuredTrailerBufferText.setTextColor(
			Color.parseColor("#B5B5BC")
		);
		featuredTrailerBufferText.setTextSize(12f);
		featuredTrailerBufferText.setTypeface(
			Typeface.DEFAULT,
			Typeface.BOLD
		);
		featuredTrailerBufferText.setGravity(Gravity.CENTER);
		featuredTrailerBufferText.setLetterSpacing(0.03f);

		LinearLayout.LayoutParams bufferTextParams =
		new LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.WRAP_CONTENT,
			ViewGroup.LayoutParams.WRAP_CONTENT
		);
		bufferTextParams.topMargin = detailDp(10);

		featuredTrailerBufferOverlay.addView(
			featuredTrailerBufferText,
			bufferTextParams
		);

		container.addView(
			featuredTrailerBufferOverlay,
			new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT
			)
		);

		createFeaturedTrailerMiniInfo(container);
		createFeaturedTrailerBackButton(container);
		createFeaturedTrailerMuteButton(container);
		createFeaturedTrailerReplayOverlay(container);

		featuredTrailerPlayerView.setOnClickListener(
			new View.OnClickListener() {
				@Override
				public void onClick(View view) {
					toggleFeaturedTrailerPlayback();
				}
			}
		);

		return container;
	}

	private void createFeaturedTrailerMiniInfo(
	FrameLayout container
	) {
		featuredTrailerMiniInfo = new LinearLayout(this);
		featuredTrailerMiniInfo.setOrientation(LinearLayout.HORIZONTAL);
		featuredTrailerMiniInfo.setGravity(Gravity.CENTER_VERTICAL);
		featuredTrailerMiniInfo.setPadding(
			detailDp(14),
			0,
			detailDp(6),
			0
		);
		featuredTrailerMiniInfo.setBackgroundColor(
			Color.parseColor("#101012")
		);
		featuredTrailerMiniInfo.setVisibility(View.GONE);

		LinearLayout textBox = new LinearLayout(this);
		textBox.setOrientation(LinearLayout.VERTICAL);
		textBox.setGravity(Gravity.CENTER_VERTICAL);

		featuredTrailerMiniTitle = new TextView(this);
		featuredTrailerMiniTitle.setTextColor(Color.WHITE);
		featuredTrailerMiniTitle.setTextSize(14f);
		featuredTrailerMiniTitle.setTypeface(
			Typeface.DEFAULT,
			Typeface.BOLD
		);
		featuredTrailerMiniTitle.setMaxLines(1);
		featuredTrailerMiniTitle.setEllipsize(
			TextUtils.TruncateAt.END
		);

		featuredTrailerMiniMeta = new TextView(this);
		featuredTrailerMiniMeta.setTextColor(
			Color.parseColor("#92929A")
		);
		featuredTrailerMiniMeta.setTextSize(11f);
		featuredTrailerMiniMeta.setMaxLines(1);
		featuredTrailerMiniMeta.setEllipsize(
			TextUtils.TruncateAt.END
		);

		LinearLayout.LayoutParams miniMetaParams =
		new LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT,
			ViewGroup.LayoutParams.WRAP_CONTENT
		);
		miniMetaParams.topMargin = detailDp(3);

		textBox.addView(
			featuredTrailerMiniTitle,
			new LinearLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
		);
		textBox.addView(
			featuredTrailerMiniMeta,
			miniMetaParams
		);

		featuredTrailerMiniClose = new TextView(this);
		featuredTrailerMiniClose.setText("×");
		featuredTrailerMiniClose.setTextColor(Color.WHITE);
		featuredTrailerMiniClose.setTextSize(30f);
		featuredTrailerMiniClose.setGravity(Gravity.CENTER);
		featuredTrailerMiniClose.setFocusable(true);
		featuredTrailerMiniClose.setClickable(true);
		featuredTrailerMiniClose.setContentDescription(
			"Close trailer"
		);

		featuredTrailerMiniClose.setOnClickListener(
			new View.OnClickListener() {
				@Override
				public void onClick(View view) {
					dismissFeaturedTrailerSheet();
				}
			}
		);

		featuredTrailerMiniInfo.addView(
			textBox,
			new LinearLayout.LayoutParams(
				0,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				1f
			)
		);

		featuredTrailerMiniInfo.addView(
			featuredTrailerMiniClose,
			new LinearLayout.LayoutParams(
				detailDp(48),
				detailDp(48)
			)
		);

		FrameLayout.LayoutParams miniParams =
		new FrameLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT,
			ViewGroup.LayoutParams.MATCH_PARENT
		);
		miniParams.leftMargin = detailDp(
			FEATURED_TRAILER_MINI_VIDEO_WIDTH_DP
		);

		container.addView(
			featuredTrailerMiniInfo,
			miniParams
		);
	}

	private void createFeaturedTrailerBackButton(
	FrameLayout container
	) {
		featuredTrailerBackButton =
		new androidx.cardview.widget.CardView(this);
		featuredTrailerBackButton.setRadius(detailDp(22));
		featuredTrailerBackButton.setCardElevation(detailDp(2));
		featuredTrailerBackButton.setCardBackgroundColor(
			Color.parseColor("#66000000")
		);
		featuredTrailerBackButton.setUseCompatPadding(false);
		featuredTrailerBackButton.setContentPadding(
			detailDp(8),
			detailDp(8),
			detailDp(8),
			detailDp(8)
		);
		featuredTrailerBackButton.setClickable(true);
		featuredTrailerBackButton.setFocusable(true);
		featuredTrailerBackButton.setContentDescription("Back");

		ImageView backIcon = new ImageView(this);
		backIcon.setImageResource(
			R.drawable.icon_arrow_back_ios_round
		);
		backIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);

		featuredTrailerBackButton.addView(
			backIcon,
			new FrameLayout.LayoutParams(
				detailDp(24),
				detailDp(24),
				Gravity.CENTER
			)
		);

		featuredTrailerBackButton.setOnClickListener(
			new View.OnClickListener() {
				@Override
				public void onClick(View view) {
					handleDetailsBackAction();
				}
			}
		);

		FrameLayout.LayoutParams backParams =
		new FrameLayout.LayoutParams(
			detailDp(44),
			detailDp(44)
		);
		backParams.gravity = Gravity.TOP | Gravity.START;
		backParams.leftMargin = detailDp(18);
		backParams.topMargin = detailDp(12);

		container.addView(
			featuredTrailerBackButton,
			backParams
		);
	}

	private void createFeaturedTrailerMuteButton(
	FrameLayout container
	) {
		featuredTrailerMuteButton =
		new androidx.cardview.widget.CardView(this);
		featuredTrailerMuteButton.setRadius(detailDp(21));
		featuredTrailerMuteButton.setCardElevation(0f);
		featuredTrailerMuteButton.setCardBackgroundColor(
			Color.parseColor("#73000000")
		);
		featuredTrailerMuteButton.setUseCompatPadding(false);
		featuredTrailerMuteButton.setClickable(true);
		featuredTrailerMuteButton.setFocusable(true);
		featuredTrailerMuteButton.setContentDescription(
			"Turn trailer sound on"
		);

		featuredTrailerAudioIcon = new TrailerAudioIconView(this);
		featuredTrailerAudioIcon.setMuted(true);

		featuredTrailerMuteButton.addView(
			featuredTrailerAudioIcon,
			new FrameLayout.LayoutParams(
				detailDp(22),
				detailDp(22),
				Gravity.CENTER
			)
		);

		featuredTrailerMuteButton.setOnClickListener(
			new View.OnClickListener() {
				@Override
				public void onClick(View view) {
					toggleFeaturedTrailerMute();
				}
			}
		);

		FrameLayout.LayoutParams muteParams =
		new FrameLayout.LayoutParams(
			detailDp(42),
			detailDp(42)
		);
		muteParams.gravity = Gravity.BOTTOM | Gravity.END;
		muteParams.rightMargin = detailDp(14);
		muteParams.bottomMargin = detailDp(14);

		container.addView(
			featuredTrailerMuteButton,
			muteParams
		);
	}


	private void createFeaturedTrailerReplayOverlay(
	FrameLayout container
	) {
		featuredTrailerReplayOverlay = new FrameLayout(this);
		featuredTrailerReplayOverlay.setBackgroundColor(
			Color.parseColor("#42000000")
		);
		featuredTrailerReplayOverlay.setClickable(true);
		featuredTrailerReplayOverlay.setFocusable(true);
		featuredTrailerReplayOverlay.setVisibility(View.GONE);
		featuredTrailerReplayOverlay.setContentDescription(
			"Replay trailer"
		);

		featuredTrailerReplayButton = new FrameLayout(this);

		GradientDrawable replayButtonBackground =
		new GradientDrawable();
		replayButtonBackground.setShape(GradientDrawable.OVAL);
		replayButtonBackground.setColor(
			Color.parseColor("#CC151515")
		);
		replayButtonBackground.setStroke(
			detailDp(1),
			Color.parseColor("#33FFFFFF")
		);
		featuredTrailerReplayButton.setBackground(
			replayButtonBackground
		);
		featuredTrailerReplayButton.setClickable(false);
		featuredTrailerReplayButton.setFocusable(false);

		ImageView replayIcon = new ImageView(this);
		replayIcon.setImageResource(android.R.drawable.ic_media_play);
		replayIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			replayIcon.setImageTintList(
				android.content.res.ColorStateList.valueOf(Color.WHITE)
			);
		}

		featuredTrailerReplayButton.addView(
			replayIcon,
			new FrameLayout.LayoutParams(
				detailDp(27),
				detailDp(27),
				Gravity.CENTER
			)
		);

		FrameLayout.LayoutParams replayButtonParams =
		new FrameLayout.LayoutParams(
			detailDp(58),
			detailDp(58)
		);
		replayButtonParams.gravity = Gravity.CENTER;
		replayButtonParams.bottomMargin = detailDp(16);

		featuredTrailerReplayOverlay.addView(
			featuredTrailerReplayButton,
			replayButtonParams
		);

		featuredTrailerReplayLabel = new TextView(this);
		featuredTrailerReplayLabel.setText("Replay");
		featuredTrailerReplayLabel.setTextColor(Color.WHITE);
		featuredTrailerReplayLabel.setTextSize(12f);
		featuredTrailerReplayLabel.setTypeface(
			Typeface.DEFAULT,
			Typeface.BOLD
		);
		featuredTrailerReplayLabel.setGravity(Gravity.CENTER);

		FrameLayout.LayoutParams replayLabelParams =
		new FrameLayout.LayoutParams(
			ViewGroup.LayoutParams.WRAP_CONTENT,
			ViewGroup.LayoutParams.WRAP_CONTENT
		);
		replayLabelParams.gravity = Gravity.CENTER;
		replayLabelParams.topMargin = detailDp(62);

		featuredTrailerReplayOverlay.addView(
			featuredTrailerReplayLabel,
			replayLabelParams
		);

		featuredTrailerReplayOverlay.setOnClickListener(
			new View.OnClickListener() {
				@Override
				public void onClick(View view) {
					replayFeaturedTrailer();
				}
			}
		);

		container.addView(
			featuredTrailerReplayOverlay,
			new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT
			)
		);
	}

	// ============================================================
	// MOBILE FEATURED TRAILER — BACKEND
	// ============================================================

	private void loadFeaturedTrailer() {
		if (
		tvDeviceLayout
		|| !featuredTrailerSheetReady
		|| accountApi == null
		|| mediaId <= 0
		|| featuredTrailerRequestRunning
		|| featuredTrailerDismissInProgress
		) {
			return;
		}

		featuredTrailerRequestRunning = true;

		accountApi.getTrailer(
			mediaType,
			mediaId,
			new StreamixAccountApiClient.Callback<JSONObject>() {
				@Override
				public void onSuccess(JSONObject result) {
					featuredTrailerRequestRunning = false;

					if (
					featuredTrailerActivityDestroyed
					|| !isActivitySafe()
					|| featuredTrailerDismissInProgress
					) {
						return;
					}

					if (!applyFeaturedTrailerResponse(result, false)) {
						/*
						 * Trailer is optional. Keep the current Details UI
						 * untouched and do not show a failure Toast.
						 */
						disableFeaturedTrailerMode();
					}
				}

				@Override
				public void onError(String error) {
					featuredTrailerRequestRunning = false;

					if (
					featuredTrailerActivityDestroyed
					|| !isActivitySafe()
					) {
						return;
					}

					/* Silent fallback to the normal Details page. */
					disableFeaturedTrailerMode();
				}
			}
		);
	}

	private void refreshFeaturedTrailerSource() {
		if (featuredTrailerRequestRunning) {
			return;
		}

		if (
		tvDeviceLayout
		|| accountApi == null
		|| mediaId <= 0
		|| featuredTrailerDismissInProgress
		) {
			handleFeaturedTrailerFatalPlaybackFailure();
			return;
		}

		featuredTrailerRequestRunning = true;

		accountApi.getTrailer(
			mediaType,
			mediaId,
			new StreamixAccountApiClient.Callback<JSONObject>() {
				@Override
				public void onSuccess(JSONObject result) {
					featuredTrailerRequestRunning = false;

					if (
					featuredTrailerActivityDestroyed
					|| !isActivitySafe()
					|| featuredTrailerDismissInProgress
					) {
						return;
					}

					if (!applyFeaturedTrailerResponse(result, true)) {
						handleFeaturedTrailerFatalPlaybackFailure();
					}
				}

				@Override
				public void onError(String error) {
					featuredTrailerRequestRunning = false;

					if (
					featuredTrailerActivityDestroyed
					|| !isActivitySafe()
					) {
						return;
					}

					handleFeaturedTrailerFatalPlaybackFailure();
				}
			}
		);
	}

	private boolean applyFeaturedTrailerResponse(
	JSONObject root,
	boolean refreshing
	) {
		if (root == null || !root.optBoolean("success", false)) {
			return false;
		}

		String trailerImdbId =
		extractStreamingImdbId(
		root
		);
		
		if (!trailerImdbId.isEmpty()) {
			streamingImdbId =
			trailerImdbId;

			if (mediaId > 0) {
				TmdbImdbResolver.remember(
				this,
				mediaId,
				isCurrentMediaSeries() ? "tv" : "movie",
				trailerImdbId
				);
			}
			
			if (!isCurrentMediaSeries()) {
				startMoviePlaybackPreloadIfPossible();
			}
		}
		
		JSONObject stream = root.optJSONObject("stream");
		if (stream == null) {
			return false;
		}

		String url = stream.optString("url", "").trim();
		String type = stream.optString("type", "").trim().toLowerCase(Locale.US);
		String mime = stream.optString("mime_type", "").trim().toLowerCase(Locale.US);

		if (url.isEmpty()) {
			return false;
		}

		if (!"hls".equals(type) && !"mp4".equals(type)) {
			if (mime.contains("mpegurl") || mime.contains("m3u8")) {
				type = "hls";
			} else if (mime.contains("mp4")) {
				type = "mp4";
			} else {
				return false;
			}
		}

		featuredTrailerStreamUrl = url;
		featuredTrailerStreamType = type;
		featuredTrailerMimeType = mime;
		featuredTrailerExpiresAt = root.optLong("expires_at", 0L);

		if (!featuredTrailerAvailable) {
			activateFeaturedTrailerMode();
		}

		long restorePosition = 0L;
		if (refreshing && featuredTrailerPlayer != null) {
			restorePosition = Math.max(
				0L,
				featuredTrailerPlayer.getCurrentPosition()
			);
		}

		prepareFeaturedTrailerSource(
			restorePosition,
			refreshing
		);

		return true;
	}

	// ============================================================
	// MOBILE FEATURED TRAILER — PLAYER
	// ============================================================

	private void activateFeaturedTrailerMode() {
		if (
		tvDeviceLayout
		|| !featuredTrailerSheetReady
		|| featuredTrailerContainer == null
		) {
			return;
		}

		featuredTrailerAvailable = true;
		featuredTrailerDismissInProgress = false;
		featuredTrailerState = FEATURED_TRAILER_STATE_EXPANDED;
		featuredTrailerPlaybackRetryCount = 0;
		featuredTrailerHasPlayed = false;
		featuredTrailerEnded = false;
		featuredTrailerUserPaused = false;

		applyFeaturedTrailerCompactHeader(true);
		updateFeaturedTrailerMiniInfo();
		configureFeaturedTrailerEdgeToEdge();
		updateFeaturedTrailerSystemInsets();
		updateFeaturedTrailerOverlayInsets();
		updateFeaturedTrailerMetrics();
		restoreFeaturedTrailerExpandedLayout();

		featuredTrailerContainer.setVisibility(View.VISIBLE);
		featuredTrailerDetailsSheet.setTranslationY(0f);
		featuredTrailerBackgroundDim.setVisibility(View.VISIBLE);
		featuredTrailerBackgroundDim.setAlpha(1f);

		prepareFeaturedTrailerPlayerIfNeeded();
		showFeaturedTrailerLoader("Loading preview");
	}

	private void prepareFeaturedTrailerPlayerIfNeeded() {
		if (
		featuredTrailerPlayer != null
		|| featuredTrailerPlayerView == null
		) {
			return;
		}

		featuredTrailerPlayer =
		StreamixTvPlayers.builder(this).build();

		featuredTrailerPlayerView.setPlayer(
			featuredTrailerPlayer
		);

		featuredTrailerPlayer.setRepeatMode(
			Player.REPEAT_MODE_OFF
		);
		featuredTrailerPlayer.setVolume(0f);

		featuredTrailerPlayer.addListener(
			new Player.Listener() {
				@Override
				public void onPlaybackStateChanged(int playbackState) {
					if (featuredTrailerActivityDestroyed) {
						return;
					}

					if (playbackState == Player.STATE_BUFFERING) {
						featuredTrailerHandler.removeCallbacks(
							featuredTrailerDelayedBufferOverlay
						);

						if (!featuredTrailerHasPlayed) {
							showFeaturedTrailerLoader("Loading preview");
						} else {
							featuredTrailerHandler.postDelayed(
								featuredTrailerDelayedBufferOverlay,
								FEATURED_TRAILER_BUFFER_DELAY_MS
							);
						}
						return;
					}

					if (playbackState == Player.STATE_READY) {
						featuredTrailerHandler.removeCallbacks(
							featuredTrailerDelayedBufferOverlay
						);
						hideFeaturedTrailerLoader();
						return;
					}

					if (playbackState == Player.STATE_ENDED) {
						featuredTrailerHandler.removeCallbacks(
							featuredTrailerDelayedBufferOverlay
						);
						featuredTrailerEnded = true;
						featuredTrailerUserPaused = false;
						hideFeaturedTrailerLoader();
						showFeaturedTrailerReplayOverlay();
					}
				}

				@Override
				public void onIsPlayingChanged(boolean isPlaying) {
					if (isPlaying) {
						featuredTrailerHasPlayed = true;
						featuredTrailerEnded = false;
						hideFeaturedTrailerReplayOverlay();
						featuredTrailerHandler.removeCallbacks(
							featuredTrailerDelayedBufferOverlay
						);
						hideFeaturedTrailerLoader();
					}
				}

				@Override
				public void onPlayerError(PlaybackException error) {
					if (
					featuredTrailerActivityDestroyed
					|| featuredTrailerDismissInProgress
					) {
						return;
					}

					featuredTrailerHandler.removeCallbacks(
						featuredTrailerDelayedBufferOverlay
					);

					if (featuredTrailerPlaybackRetryCount < 1) {
						featuredTrailerPlaybackRetryCount++;
						showFeaturedTrailerLoader("Refreshing preview");
						refreshFeaturedTrailerSource();
						return;
					}

					handleFeaturedTrailerFatalPlaybackFailure();
				}
			}
		);
	}

	private void prepareFeaturedTrailerSource(
	long restorePosition,
	boolean refreshing
	) {
		prepareFeaturedTrailerPlayerIfNeeded();

		if (
		featuredTrailerPlayer == null
		|| featuredTrailerStreamUrl == null
		|| featuredTrailerStreamUrl.trim().isEmpty()
		) {
			handleFeaturedTrailerFatalPlaybackFailure();
			return;
		}

		MediaItem.Builder mediaBuilder =
		new MediaItem.Builder()
			.setUri(featuredTrailerStreamUrl.trim());

		if ("hls".equalsIgnoreCase(featuredTrailerStreamType)) {
			mediaBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
		} else if ("mp4".equalsIgnoreCase(featuredTrailerStreamType)) {
			mediaBuilder.setMimeType(MimeTypes.VIDEO_MP4);
		} else if (
		featuredTrailerMimeType != null
		&& !featuredTrailerMimeType.trim().isEmpty()
		) {
			mediaBuilder.setMimeType(featuredTrailerMimeType.trim());
		}

		featuredTrailerEnded = false;
		hideFeaturedTrailerReplayOverlay();

		showFeaturedTrailerLoader(
			refreshing
			? "Refreshing preview"
			: "Loading preview"
		);

		featuredTrailerPlayer.setMediaItem(
			mediaBuilder.build(),
			Math.max(0L, restorePosition)
		);
		featuredTrailerPlayer.prepare();

		if (
		!featuredTrailerLifecyclePaused
		&& !featuredTrailerUserPaused
		&& !featuredTrailerDismissInProgress
		) {
			featuredTrailerPlayer.play();
		}
	}

	private void toggleFeaturedTrailerPlayback() {
		if (
		featuredTrailerPlayer == null
		|| !featuredTrailerAvailable
		) {
			return;
		}

		if (featuredTrailerEnded) {
			replayFeaturedTrailer();
			return;
		}

		if (featuredTrailerPlayer.isPlaying()) {
			featuredTrailerUserPaused = true;
			featuredTrailerPlayer.pause();
		} else {
			featuredTrailerUserPaused = false;
			featuredTrailerPlayer.play();
		}
	}

	private void toggleFeaturedTrailerMute() {
		if (featuredTrailerPlayer == null) {
			return;
		}

		boolean currentlyMuted =
		featuredTrailerPlayer.getVolume() <= 0.001f;

		featuredTrailerPlayer.setVolume(
			currentlyMuted ? 1f : 0f
		);

		if (featuredTrailerAudioIcon != null) {
			featuredTrailerAudioIcon.setMuted(
				!currentlyMuted
			);
		}

		if (featuredTrailerMuteButton != null) {
			featuredTrailerMuteButton.setContentDescription(
				currentlyMuted
				? "Mute trailer"
				: "Turn trailer sound on"
			);
		}
	}


	private void showFeaturedTrailerReplayOverlay() {
		if (featuredTrailerReplayOverlay == null) {
			return;
		}

		if (featuredTrailerBufferOverlay != null) {
			featuredTrailerBufferOverlay.animate().cancel();
			featuredTrailerBufferOverlay.setVisibility(View.GONE);
		}

		featuredTrailerReplayOverlay.animate().cancel();
		featuredTrailerReplayOverlay.setAlpha(0f);
		featuredTrailerReplayOverlay.setVisibility(View.VISIBLE);

		if (featuredTrailerReplayLabel != null) {
			featuredTrailerReplayLabel.setVisibility(
				featuredTrailerState == FEATURED_TRAILER_STATE_MINI
				? View.GONE
				: View.VISIBLE
			);
		}

		featuredTrailerReplayOverlay
		.animate()
		.alpha(1f)
		.setDuration(160L)
		.start();
	}

	private void hideFeaturedTrailerReplayOverlay() {
		if (featuredTrailerReplayOverlay == null) {
			return;
		}

		featuredTrailerReplayOverlay.animate().cancel();
		featuredTrailerReplayOverlay.setVisibility(View.GONE);
		featuredTrailerReplayOverlay.setAlpha(1f);
	}

	private void replayFeaturedTrailer() {
		if (
		featuredTrailerPlayer == null
		|| !featuredTrailerAvailable
		|| featuredTrailerDismissInProgress
		) {
			return;
		}

		featuredTrailerEnded = false;
		featuredTrailerUserPaused = false;
		hideFeaturedTrailerReplayOverlay();
		featuredTrailerPlayer.seekTo(0L);
		featuredTrailerPlayer.play();
	}

	private void pauseFeaturedTrailerForLifecycle() {
		if (featuredTrailerPlayer != null) {
			featuredTrailerPlayer.pause();
		}
	}

	private void resumeFeaturedTrailerForLifecycle() {
		if (
		!featuredTrailerAvailable
		|| featuredTrailerPlayer == null
		|| featuredTrailerUserPaused
		|| featuredTrailerEnded
		|| featuredTrailerDismissInProgress
		) {
			return;
		}

		/*
		 * IMDb playback URLs are signed. If the Activity has been in
		 * the background long enough that the URL is expired/near expiry,
		 * ask Streamix for a fresh URL before resuming.
		 */
		long nowSeconds = System.currentTimeMillis() / 1000L;
		if (
		featuredTrailerExpiresAt > 0L
		&& nowSeconds >= featuredTrailerExpiresAt - 90L
		) {
			if (!featuredTrailerRequestRunning) {
				showFeaturedTrailerLoader("Refreshing preview");
				refreshFeaturedTrailerSource();
			}
			return;
		}

		featuredTrailerPlayerView.postDelayed(
			new Runnable() {
				@Override
				public void run() {
					if (
					!featuredTrailerActivityDestroyed
					&& !featuredTrailerLifecyclePaused
					&& featuredTrailerAvailable
					&& featuredTrailerPlayer != null
					&& !featuredTrailerUserPaused
					&& !featuredTrailerDismissInProgress
					) {
						featuredTrailerPlayer.play();
					}
				}
			},
			250L
		);
	}

	private void releaseFeaturedTrailerPlayer() {
		featuredTrailerHandler.removeCallbacks(
			featuredTrailerDelayedBufferOverlay
		);

		if (featuredTrailerLoader != null) {
			featuredTrailerLoader.stop();
		}

		if (featuredTrailerPlayerView != null) {
			featuredTrailerPlayerView.setPlayer(null);
		}

		if (featuredTrailerPlayer != null) {
			try {
				featuredTrailerPlayer.release();
			} catch (Exception ignored) {
			}
			featuredTrailerPlayer = null;
		}
	}

	private void handleFeaturedTrailerFatalPlaybackFailure() {
		if (featuredTrailerDismissInProgress) {
			return;
		}

		/*
		 * Do not leave a dead black player in the page. If a signed URL
		 * cannot be refreshed, restore the exact old Details experience.
		 */
		disableFeaturedTrailerMode();
	}

	private void disableFeaturedTrailerMode() {
		if (tvDeviceLayout || !featuredTrailerSheetReady) {
			return;
		}

		if (featuredTrailerMiniWindowMode) {
			restoreFeaturedTrailerWindowWithoutAnimation();
		}

		featuredTrailerAvailable = false;
		featuredTrailerRequestRunning = false;
		featuredTrailerHasPlayed = false;
		featuredTrailerEnded = false;
		featuredTrailerPlaybackRetryCount = 0;
		featuredTrailerState = FEATURED_TRAILER_STATE_EXPANDED;

		releaseFeaturedTrailerPlayer();
		releaseFeaturedTrailerVelocityTracker();

		if (featuredTrailerDetailsSheet != null) {
			featuredTrailerDetailsSheet.animate().cancel();
			featuredTrailerDetailsSheet.setTranslationY(0f);
		}

		if (featuredTrailerBackgroundDim != null) {
			featuredTrailerBackgroundDim.animate().cancel();
			featuredTrailerBackgroundDim.setAlpha(1f);
		}

		if (featuredTrailerMiniInfo != null) {
			featuredTrailerMiniInfo.setVisibility(View.GONE);
		}

		if (featuredTrailerContainer != null) {
			featuredTrailerContainer.setVisibility(View.GONE);
		}

		if (binding != null && binding.detailScroll != null) {
			binding.detailScroll.setVisibility(View.VISIBLE);
		}

		applyFeaturedTrailerCompactHeader(false);
	}

	// ============================================================
	// MOBILE FEATURED TRAILER — LOADER
	// ============================================================

	private void showFeaturedTrailerLoader(String text) {
		if (featuredTrailerBufferOverlay == null) {
			return;
		}

		featuredTrailerLoaderVisible = true;

		if (featuredTrailerBufferText != null) {
			featuredTrailerBufferText.setText(
				text != null ? text : "Buffering"
			);
		}

		featuredTrailerBufferOverlay.animate().cancel();
		featuredTrailerBufferOverlay.setAlpha(1f);
		featuredTrailerBufferOverlay.setVisibility(View.VISIBLE);

		if (featuredTrailerLoader != null) {
			featuredTrailerLoader.setVisibility(View.VISIBLE);
			featuredTrailerLoader.start();
		}
	}

	private void hideFeaturedTrailerLoader() {
		if (
		featuredTrailerBufferOverlay == null
		|| !featuredTrailerLoaderVisible
		) {
			return;
		}

		featuredTrailerLoaderVisible = false;
		featuredTrailerBufferOverlay.animate().cancel();

		featuredTrailerBufferOverlay
		.animate()
		.alpha(0f)
		.setDuration(180L)
		.withEndAction(
			new Runnable() {
				@Override
				public void run() {
					if (
					!featuredTrailerLoaderVisible
					&& featuredTrailerBufferOverlay != null
					) {
						featuredTrailerBufferOverlay.setVisibility(View.GONE);
						featuredTrailerBufferOverlay.setAlpha(1f);

						if (featuredTrailerLoader != null) {
							featuredTrailerLoader.stop();
						}
					}
				}
			}
		)
		.start();
	}

	// ============================================================
	// MOBILE FEATURED TRAILER — DETAILS HEADER
	// ============================================================

	private void applyFeaturedTrailerCompactHeader(boolean enabled) {
		if (
		binding == null
		|| binding.detailHeader == null
		|| tvDeviceLayout
		) {
			return;
		}

		ViewGroup.LayoutParams params =
		binding.detailHeader.getLayoutParams();

		if (enabled) {
			if (featuredTrailerOriginalHeaderHeight <= 0) {
				featuredTrailerOriginalHeaderHeight = params.height;
			}

			params.height = detailDp(
				FEATURED_TRAILER_COMPACT_HEADER_HEIGHT_DP
			);
			binding.detailHeader.setLayoutParams(params);
			binding.detailHeader.setBackgroundColor(Color.BLACK);

			binding.detailBackdropImage.setVisibility(View.GONE);
			binding.detailBackdropSkeleton.setVisibility(View.GONE);
			binding.detailGradient.setVisibility(View.GONE);
			binding.btnBack.setVisibility(View.GONE);

			if (featuredTrailerBackButton != null) {
				featuredTrailerBackButton.setVisibility(View.VISIBLE);
			}

			if (featuredTrailerMuteButton != null) {
				featuredTrailerMuteButton.setVisibility(View.VISIBLE);
			}
		} else {
			if (featuredTrailerOriginalHeaderHeight > 0) {
				params.height = featuredTrailerOriginalHeaderHeight;
				binding.detailHeader.setLayoutParams(params);
			}

			binding.detailHeader.setBackgroundColor(Color.TRANSPARENT);
			binding.detailGradient.setVisibility(View.VISIBLE);
			binding.detailBackdropImage.setVisibility(View.VISIBLE);
			binding.btnBack.setVisibility(View.VISIBLE);

			if (
			detailDataLoading
			&& binding.detailBackdropImage.getAlpha() < 0.99f
			) {
				binding.detailBackdropSkeleton.setVisibility(View.VISIBLE);
			} else {
				binding.detailBackdropSkeleton.setVisibility(View.GONE);
			}

			if (featuredTrailerBackButton != null) {
				featuredTrailerBackButton.setVisibility(View.GONE);
			}

			if (featuredTrailerMuteButton != null) {
				featuredTrailerMuteButton.setVisibility(View.GONE);
			}
		}
	}

	private void updateFeaturedTrailerMiniInfo() {
		if (
		featuredTrailerMiniTitle == null
		|| featuredTrailerMiniMeta == null
		) {
			return;
		}

		String finalTitle = title;
		String finalMeta = "Streamix Preview";

		if (currentDetails != null) {
			if (
			currentDetails.title != null
			&& !currentDetails.title.trim().isEmpty()
			) {
				finalTitle = currentDetails.title.trim();
			}

			String year = getYearFromDate(
				currentDetails.releaseDate
			);

			if (!year.isEmpty()) {
				finalMeta = year + " • Trailer Preview";
			}
		} else {
			String year = getYearFromDate(releaseDate);
			if (year.isEmpty()) {
				year = releaseYear != null ? releaseYear.trim() : "";
			}

			if (!year.isEmpty()) {
				finalMeta = year + " • Trailer Preview";
			}
		}

		if (finalTitle == null || finalTitle.trim().isEmpty()) {
			finalTitle = "Trailer Preview";
		}

		featuredTrailerMiniTitle.setText(finalTitle);
		featuredTrailerMiniMeta.setText(finalMeta);
	}


	private void configureFeaturedTrailerEdgeToEdge() {
		if (tvDeviceLayout) {
			return;
		}

		Window window = getWindow();

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			window.setStatusBarColor(Color.TRANSPARENT);
		}

		/*
		 * Let the trailer draw behind the status bar. We intentionally
		 * do NOT add a top inset to the video container.
		 */
		try {
			androidx.core.view.WindowCompat.setDecorFitsSystemWindows(
				window,
				false
			);
		} catch (Throwable ignored) {
		}

		View decor = window.getDecorView();
		int flags = decor.getSystemUiVisibility();
		flags |=
			View.SYSTEM_UI_FLAG_LAYOUT_STABLE
			| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;

		/* Keep status-bar icons white over the moving trailer image. */
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
		}

		decor.setSystemUiVisibility(flags);
	}


	private void updateFeaturedTrailerSystemInsets() {
		if (featuredTrailerRoot == null) {
			return;
		}

		try {
			androidx.core.view.WindowInsetsCompat insets =
			androidx.core.view.ViewCompat.getRootWindowInsets(
				featuredTrailerRoot
			);

			if (insets != null) {
				androidx.core.graphics.Insets statusBars =
				insets.getInsets(
					androidx.core.view.WindowInsetsCompat.Type.statusBars()
				);

				androidx.core.graphics.Insets navigationBars =
				insets.getInsets(
					androidx.core.view.WindowInsetsCompat.Type.navigationBars()
				);

				featuredTrailerStatusBarInsetPx =
				Math.max(0, statusBars.top);

				featuredTrailerNavigationBarInsetPx =
				Math.max(0, navigationBars.bottom);
			}
		} catch (Exception ignored) {
		}
	}


	private void updateFeaturedTrailerOverlayInsets() {
		updateFeaturedTrailerSystemInsets();

		/*
		 * The video itself starts at y=0. Only the back control is
		 * moved below the status icons so the artwork/video still fills
		 * the entire status-bar area.
		 */
		if (featuredTrailerBackButton != null) {
			ViewGroup.LayoutParams raw =
			featuredTrailerBackButton.getLayoutParams();

			if (raw instanceof FrameLayout.LayoutParams) {
				FrameLayout.LayoutParams params =
				(FrameLayout.LayoutParams) raw;

				params.leftMargin = detailDp(18);
				params.topMargin =
					featuredTrailerStatusBarInsetPx
					+ detailDp(8);

				featuredTrailerBackButton.setLayoutParams(params);
			}
		}

		if (featuredTrailerTopScrim != null) {
			ViewGroup.LayoutParams raw =
			featuredTrailerTopScrim.getLayoutParams();

			if (raw instanceof FrameLayout.LayoutParams) {
				FrameLayout.LayoutParams params =
				(FrameLayout.LayoutParams) raw;

				params.height = Math.max(
					detailDp(72),
					featuredTrailerStatusBarInsetPx + detailDp(54)
				);

				featuredTrailerTopScrim.setLayoutParams(params);
			}
		}
	}


	private void applyFeaturedTrailerExpandedTopInset() {
		if (featuredTrailerDetailsContent == null) {
			return;
		}

		/*
		 * Deliberately no status-bar padding. The video draws below the
		 * transparent system bar, exactly like the hero artwork did.
		 */
		featuredTrailerDetailsContent.setPadding(0, 0, 0, 0);

		if (!featuredTrailerMiniWindowMode) {
			configureFeaturedTrailerEdgeToEdge();
			updateFeaturedTrailerOverlayInsets();
		}
	}


	private void clearFeaturedTrailerExpandedTopInset() {
		if (featuredTrailerDetailsContent == null) {
			return;
		}

		featuredTrailerDetailsContent.setPadding(0, 0, 0, 0);
	}


	private void restoreFeaturedTrailerWindowWithoutAnimation() {
		if (!featuredTrailerMiniWindowMode) {
			return;
		}

		featuredTrailerMiniWindowMode = false;

		Window window = getWindow();
		window.clearFlags(
			WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
			| WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
		);

		WindowManager.LayoutParams params =
		window.getAttributes();
		params.width = featuredTrailerOriginalWindowWidth;
		params.height = featuredTrailerOriginalWindowHeight;
		params.gravity = featuredTrailerOriginalWindowGravity;
		params.dimAmount = 0f;
		window.setAttributes(params);

		configureFeaturedTrailerEdgeToEdge();

		if (featuredTrailerDetailsSheet != null) {
			featuredTrailerDetailsSheet.animate().cancel();
			featuredTrailerDetailsSheet.setTranslationY(0f);
			featuredTrailerDetailsSheet.setAlpha(1f);
			featuredTrailerDetailsSheet.setVisibility(View.VISIBLE);
		}
	}

	private int getFeaturedTrailerBottomSafeInsetPx() {
		/*
		 * navigationBars() works for classic 3-button navigation and for
		 * gesture navigation. Reserving it keeps the mini-player controls
		 * out of Android's system-action area on both styles.
		 */
		return Math.max(
			0,
			Math.min(
				featuredTrailerNavigationBarInsetPx,
				detailDp(80)
			)
		);
	}


	private void enterFeaturedTrailerMiniWindowMode() {
		if (
		featuredTrailerMiniWindowMode
		|| !featuredTrailerAvailable
		|| featuredTrailerState != FEATURED_TRAILER_STATE_MINI
		) {
			return;
		}

		/*
		 * Read the full-window inset BEFORE shortening the Activity window.
		 * Some devices report a different inset after the window becomes a
		 * bottom strip.
		 */
		updateFeaturedTrailerSystemInsets();

		final int miniVisibleHeight =
			detailDp(FEATURED_TRAILER_MINI_HEIGHT_DP);

		final int bottomSafeInset =
			getFeaturedTrailerBottomSafeInsetPx();

		final int miniWindowHeight =
			miniVisibleHeight + bottomSafeInset;

		featuredTrailerMiniWindowMode = true;
		clearFeaturedTrailerExpandedTopInset();

		if (featuredTrailerBackgroundDim != null) {
			featuredTrailerBackgroundDim.animate().cancel();
			featuredTrailerBackgroundDim.setAlpha(0f);
			featuredTrailerBackgroundDim.setVisibility(View.GONE);
		}

		if (featuredTrailerDetailsSheet != null) {
			featuredTrailerDetailsSheet.animate().cancel();

			/*
			 * IMPORTANT: keep the fullscreen collapsed translation for now.
			 * Resetting it to 0 before WindowManager finishes resizing is what
			 * creates the visible "disappear, then appear at the bottom" jump.
			 * We reset it in OnPreDraw only after the short window is actually
			 * laid out, so the absolute screen position never changes.
			 */
			featuredTrailerDetailsSheet.setAlpha(1f);
		}

		final Window window = getWindow();
		window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
		window.addFlags(
			WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
			| WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
		);

		if (featuredTrailerRoot != null) {
			final View root = featuredTrailerRoot;

			final ViewTreeObserver.OnPreDrawListener[] holder =
				new ViewTreeObserver.OnPreDrawListener[1];

			holder[0] = new ViewTreeObserver.OnPreDrawListener() {
				@Override
				public boolean onPreDraw() {
					if (
					featuredTrailerActivityDestroyed
					|| !featuredTrailerMiniWindowMode
					) {
						removeFeaturedTrailerMiniPreDrawListener(
							root,
							holder[0]
						);
						return true;
					}

					/*
					 * Wait until WindowManager has really applied the short
					 * bottom-window height. While waiting, the old fullscreen
					 * frame remains correctly drawn at collapsedY.
					 */
					if (
					root.getHeight()
					<= miniWindowHeight + detailDp(2)
					) {
						if (featuredTrailerDetailsSheet != null) {
							featuredTrailerDetailsSheet.setTranslationY(0f);
							featuredTrailerDetailsSheet.setAlpha(1f);
						}

						removeFeaturedTrailerMiniPreDrawListener(
							root,
							holder[0]
						);
					}

					return true;
				}
			};

			root.getViewTreeObserver().addOnPreDrawListener(holder[0]);
		}

		WindowManager.LayoutParams params =
			window.getAttributes();
		params.width = WindowManager.LayoutParams.MATCH_PARENT;
		params.height = miniWindowHeight;
		params.gravity = Gravity.BOTTOM;
		params.dimAmount = 0f;
		window.setAttributes(params);

		/*
		 * The Activity window is now the visible 96dp mini-player plus the
		 * Android bottom safe area. Touches above that real window are still
		 * delivered to the Activity underneath, while system navigation stays
		 * completely unobstructed.
		 */
		if (featuredTrailerRoot != null) {
			featuredTrailerRoot.setBackgroundColor(Color.TRANSPARENT);
		}
	}


	private void removeFeaturedTrailerMiniPreDrawListener(
	View root,
	ViewTreeObserver.OnPreDrawListener listener
	) {
		if (root == null || listener == null) {
			return;
		}

		try {
			ViewTreeObserver observer = root.getViewTreeObserver();
			if (observer != null && observer.isAlive()) {
				observer.removeOnPreDrawListener(listener);
			}
		} catch (Exception ignored) {
		}
	}

	private void restoreFeaturedTrailerFullWindowForExpand() {
		if (!featuredTrailerMiniWindowMode) {
			return;
		}

		featuredTrailerMiniWindowMode = false;
		featuredTrailerInteractiveExpandFromMini = false;

		Window window = getWindow();
		window.clearFlags(
			WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
			| WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
		);

		WindowManager.LayoutParams params =
			window.getAttributes();
		params.width = featuredTrailerOriginalWindowWidth;
		params.height = featuredTrailerOriginalWindowHeight;
		params.gravity = featuredTrailerOriginalWindowGravity;
		params.dimAmount = 0f;
		window.setAttributes(params);

		if (featuredTrailerDetailsSheet != null) {
			featuredTrailerDetailsSheet.animate().cancel();
			featuredTrailerDetailsSheet.setVisibility(View.INVISIBLE);
			featuredTrailerDetailsSheet.setAlpha(1f);
		}

		if (featuredTrailerRoot == null) {
			return;
		}

		featuredTrailerRoot.post(
			new Runnable() {
				@Override
				public void run() {
					if (
						featuredTrailerActivityDestroyed
						|| featuredTrailerDetailsSheet == null
						|| !featuredTrailerAvailable
					) {
						return;
					}

					configureFeaturedTrailerEdgeToEdge();
					updateFeaturedTrailerSystemInsets();
					updateFeaturedTrailerOverlayInsets();
					applyFeaturedTrailerExpandedTopInset();
					updateFeaturedTrailerMetrics();

					prepareFeaturedTrailerInteractiveLayout();

					featuredTrailerDetailsSheet.setTranslationY(
						featuredTrailerCollapsedY
					);
					applyFeaturedTrailerDragVisuals(
						featuredTrailerCollapsedY
					);
					featuredTrailerDetailsSheet.setVisibility(View.VISIBLE);

					animateFeaturedTrailerTo(
						0f,
						false
					);
				}
			}
		);
	}

	// ============================================================
	// MOBILE FEATURED TRAILER — SIZE / MINI / EXPAND
	// ============================================================

	private void updateFeaturedTrailerMetrics() {
		if (
		featuredTrailerRoot == null
		|| featuredTrailerContainer == null
		) {
			return;
		}

		int width = featuredTrailerRoot.getWidth();
		int height = featuredTrailerRoot.getHeight();

		if (width > 0) {
			int sixteenNine = Math.round(width * 9f / 16f);
			featuredTrailerExpandedHeightPx = Math.max(
				detailDp(210),
				Math.min(detailDp(270), sixteenNine)
			);
		}

		if (height > 0 && !featuredTrailerMiniWindowMode) {
			featuredTrailerFullWindowHeightPx = height;

			/*
			 * Keep the mini-player completely above Android's navigation
			 * area. On gesture devices this reserves the gesture inset; on
			 * classic 3-button devices it prevents Streamix from sitting on
			 * top of Back / Home / Recents.
			 *
			 * Using the same safe inset here and for the final mini Activity
			 * window is also important for visual continuity: the sheet's
			 * fullscreen collapsed position and the short-window position end
			 * at exactly the same absolute screen coordinate.
			 */
			int miniVisibleHeight =
				detailDp(FEATURED_TRAILER_MINI_HEIGHT_DP);

			int bottomSafeInset =
				getFeaturedTrailerBottomSafeInsetPx();

			featuredTrailerCollapsedY = Math.max(
				0,
				height
					- miniVisibleHeight
					- bottomSafeInset
			);
		}

		if (
		featuredTrailerAvailable
		&& featuredTrailerState == FEATURED_TRAILER_STATE_EXPANDED
		) {
			setFeaturedTrailerContainerHeight(
				featuredTrailerExpandedHeightPx
			);
		} else if (
		featuredTrailerAvailable
		&& featuredTrailerState == FEATURED_TRAILER_STATE_MINI
		) {
			setFeaturedTrailerContainerHeight(
				detailDp(FEATURED_TRAILER_MINI_HEIGHT_DP)
			);

			if (
			featuredTrailerDetailsSheet != null
			&& !featuredTrailerMiniWindowMode
			) {
				featuredTrailerDetailsSheet.setTranslationY(
					featuredTrailerCollapsedY
				);
			}
		}
	}

	private void setFeaturedTrailerContainerHeight(int height) {
		if (featuredTrailerContainer == null || height <= 0) {
			return;
		}

		ViewGroup.LayoutParams params =
		featuredTrailerContainer.getLayoutParams();

		if (params != null && params.height != height) {
			params.height = height;
			featuredTrailerContainer.setLayoutParams(params);
		}
	}

	private void collapseFeaturedTrailerToMini() {
		if (
			!featuredTrailerAvailable
			|| featuredTrailerDetailsSheet == null
			|| featuredTrailerDismissInProgress
		) {
			return;
		}

		updateFeaturedTrailerMetrics();
		featuredTrailerState = FEATURED_TRAILER_STATE_MINI;
		featuredTrailerInteractiveExpandFromMini = false;

		prepareFeaturedTrailerInteractiveLayout();

		animateFeaturedTrailerTo(
			featuredTrailerCollapsedY,
			true
		);
	}

	private void enterFeaturedTrailerMiniLayout() {
		if (!featuredTrailerAvailable) {
			return;
		}

		binding.detailScroll.setVisibility(View.GONE);

		setFeaturedTrailerContainerHeight(
			detailDp(FEATURED_TRAILER_MINI_HEIGHT_DP)
		);

		setFeaturedTrailerVideoWidth(
			detailDp(FEATURED_TRAILER_MINI_VIDEO_WIDTH_DP)
		);

		if (featuredTrailerMiniInfo != null) {
			featuredTrailerMiniInfo.setVisibility(View.VISIBLE);
			featuredTrailerMiniInfo.setAlpha(1f);
		}

		if (featuredTrailerBackButton != null) {
			featuredTrailerBackButton.setVisibility(View.GONE);
		}

		if (featuredTrailerMuteButton != null) {
			featuredTrailerMuteButton.setVisibility(View.GONE);
		}

		if (featuredTrailerTopScrim != null) {
			featuredTrailerTopScrim.setVisibility(View.GONE);
		}

		if (featuredTrailerReplayLabel != null) {
			featuredTrailerReplayLabel.setVisibility(View.GONE);
		}

		enterFeaturedTrailerMiniWindowMode();
	}

	private void expandFeaturedTrailerSheet() {
		if (
			!featuredTrailerAvailable
			|| featuredTrailerDetailsSheet == null
			|| featuredTrailerDismissInProgress
		) {
			return;
		}

		featuredTrailerState = FEATURED_TRAILER_STATE_EXPANDED;
		featuredTrailerInteractiveExpandFromMini = false;

		if (featuredTrailerMiniWindowMode) {
			restoreFeaturedTrailerFullWindowForExpand();
			return;
		}

		applyFeaturedTrailerExpandedTopInset();
		prepareFeaturedTrailerInteractiveLayout();

		if (featuredTrailerBackgroundDim != null) {
			featuredTrailerBackgroundDim.setVisibility(View.VISIBLE);
		}

		animateFeaturedTrailerTo(
			0f,
			false
		);
	}

	private void restoreFeaturedTrailerExpandedLayout() {
		if (!featuredTrailerSheetReady) {
			return;
		}

		applyFeaturedTrailerExpandedTopInset();

		if (featuredTrailerMiniInfo != null) {
			featuredTrailerMiniInfo.setVisibility(View.GONE);
		}

		setFeaturedTrailerVideoWidth(
			ViewGroup.LayoutParams.MATCH_PARENT
		);

		setFeaturedTrailerContainerHeight(
			featuredTrailerExpandedHeightPx > 0
			? featuredTrailerExpandedHeightPx
			: detailDp(230)
		);

		binding.detailScroll.setVisibility(View.VISIBLE);
		binding.detailScroll.setAlpha(1f);

		if (featuredTrailerMiniInfo != null) {
			featuredTrailerMiniInfo.setAlpha(1f);
		}

		if (featuredTrailerBackButton != null) {
			featuredTrailerBackButton.setAlpha(1f);
			featuredTrailerBackButton.setVisibility(View.VISIBLE);
		}

		if (featuredTrailerMuteButton != null) {
			featuredTrailerMuteButton.setVisibility(View.VISIBLE);
			featuredTrailerMuteButton.setAlpha(1f);
		}

		if (featuredTrailerTopScrim != null) {
			featuredTrailerTopScrim.setVisibility(View.VISIBLE);
			featuredTrailerTopScrim.setAlpha(1f);
		}

		updateFeaturedTrailerOverlayInsets();

		if (featuredTrailerReplayLabel != null) {
			featuredTrailerReplayLabel.setVisibility(
				featuredTrailerEnded ? View.VISIBLE : View.GONE
			);
		}
	}

	private void setFeaturedTrailerVideoWidth(int width) {
		if (
		featuredTrailerPlayerView == null
		|| featuredTrailerBufferOverlay == null
		) {
			return;
		}

		FrameLayout.LayoutParams playerParams =
		new FrameLayout.LayoutParams(
			width,
			ViewGroup.LayoutParams.MATCH_PARENT
		);
		playerParams.gravity = Gravity.START;
		featuredTrailerPlayerView.setLayoutParams(playerParams);

		FrameLayout.LayoutParams overlayParams =
		new FrameLayout.LayoutParams(
			width,
			ViewGroup.LayoutParams.MATCH_PARENT
		);
		overlayParams.gravity = Gravity.START;
		featuredTrailerBufferOverlay.setLayoutParams(overlayParams);

		if (featuredTrailerReplayOverlay != null) {
			FrameLayout.LayoutParams replayParams =
			new FrameLayout.LayoutParams(
				width,
				ViewGroup.LayoutParams.MATCH_PARENT
			);
			replayParams.gravity = Gravity.START;
			featuredTrailerReplayOverlay.setLayoutParams(replayParams);
		}

		if (featuredTrailerReplayLabel != null) {
			featuredTrailerReplayLabel.setVisibility(
				featuredTrailerState == FEATURED_TRAILER_STATE_MINI
				? View.GONE
				: View.VISIBLE
			);
		}
	}

	private void beginFeaturedTrailerInteractiveExpandFromMini() {
		if (
			!featuredTrailerMiniWindowMode
			|| featuredTrailerDetailsSheet == null
			|| featuredTrailerRoot == null
			|| !featuredTrailerAvailable
		) {
			return;
		}

		featuredTrailerInteractiveExpandFromMini = true;
		featuredTrailerMiniWindowMode = false;

		cancelFeaturedTrailerSnapAnimator();
		featuredTrailerDetailsSheet.animate().cancel();
		featuredTrailerDetailsSheet.setVisibility(View.INVISIBLE);
		featuredTrailerDetailsSheet.setAlpha(1f);
		featuredTrailerDetailsSheet.setTranslationY(
			featuredTrailerCollapsedY
		);

		Window window = getWindow();
		window.clearFlags(
			WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
			| WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
		);

		WindowManager.LayoutParams params =
			window.getAttributes();
		params.width = featuredTrailerOriginalWindowWidth;
		params.height = featuredTrailerOriginalWindowHeight;
		params.gravity = featuredTrailerOriginalWindowGravity;
		params.dimAmount = 0f;
		window.setAttributes(params);

		featuredTrailerRoot.post(
			new Runnable() {
				@Override
				public void run() {
					if (
						featuredTrailerActivityDestroyed
						|| featuredTrailerDetailsSheet == null
						|| featuredTrailerRoot == null
						|| !featuredTrailerAvailable
					) {
						return;
					}

					configureFeaturedTrailerEdgeToEdge();
					updateFeaturedTrailerSystemInsets();
					updateFeaturedTrailerOverlayInsets();
					applyFeaturedTrailerExpandedTopInset();
					updateFeaturedTrailerMetrics();

					prepareFeaturedTrailerInteractiveLayout();

					float target =
						featuredTrailerCollapsedY
						+ Math.min(
							0f,
							featuredTrailerDragDeltaY
						);

					target = Math.max(
						0f,
						Math.min(
							featuredTrailerCollapsedY,
							target
						)
					);

					featuredTrailerDetailsSheet.setTranslationY(
						target
					);

					applyFeaturedTrailerDragVisuals(
						target
					);

					featuredTrailerDetailsSheet.setVisibility(
						View.VISIBLE
					);
				}
			}
		);
	}


	private void prepareFeaturedTrailerInteractiveLayout() {
		if (!featuredTrailerSheetReady) {
			return;
		}

		applyFeaturedTrailerExpandedTopInset();

		if (binding != null && binding.detailScroll != null) {
			binding.detailScroll.setVisibility(View.VISIBLE);
		}

		if (featuredTrailerMiniInfo != null) {
			featuredTrailerMiniInfo.setVisibility(View.VISIBLE);
		}

		if (featuredTrailerBackButton != null) {
			featuredTrailerBackButton.setVisibility(View.VISIBLE);
		}

		if (featuredTrailerMuteButton != null) {
			featuredTrailerMuteButton.setVisibility(View.VISIBLE);
		}

		if (featuredTrailerTopScrim != null) {
			featuredTrailerTopScrim.setVisibility(View.VISIBLE);
		}

		if (featuredTrailerBackgroundDim != null) {
			featuredTrailerBackgroundDim.setVisibility(View.VISIBLE);
		}

		updateFeaturedTrailerOverlayInsets();
	}


	private void applyFeaturedTrailerDragVisuals(
		float translation
	) {
		if (
			featuredTrailerRoot == null
			|| featuredTrailerContainer == null
			|| featuredTrailerCollapsedY <= 0
		) {
			return;
		}

		float collapsedProgress =
			Math.max(
				0f,
				Math.min(
					1f,
					translation
					/ (float) featuredTrailerCollapsedY
				)
			);

		float expandedProgress =
			1f - collapsedProgress;

		int miniHeight =
			detailDp(
				FEATURED_TRAILER_MINI_HEIGHT_DP
			);

		int expandedHeight =
			featuredTrailerExpandedHeightPx > 0
			? featuredTrailerExpandedHeightPx
			: detailDp(230);

		int currentHeight =
			Math.round(
				miniHeight
				+ (
					expandedHeight
					- miniHeight
				)
				* expandedProgress
			);

		int fullWidth =
			Math.max(
				detailDp(
					FEATURED_TRAILER_MINI_VIDEO_WIDTH_DP
				),
				featuredTrailerRoot.getWidth()
			);

		int miniWidth =
			detailDp(
				FEATURED_TRAILER_MINI_VIDEO_WIDTH_DP
			);

		int currentWidth =
			Math.round(
				miniWidth
				+ (
					fullWidth
					- miniWidth
				)
				* expandedProgress
			);

		setFeaturedTrailerContainerHeight(
			currentHeight
		);

		setFeaturedTrailerVideoWidth(
			currentWidth
		);

		if (
			binding != null
			&& binding.detailScroll != null
		) {
			binding.detailScroll.setVisibility(
				View.VISIBLE
			);
			binding.detailScroll.setAlpha(
				expandedProgress
			);
		}

		if (featuredTrailerMiniInfo != null) {
			float miniAlpha =
				Math.max(
					0f,
					Math.min(
						1f,
						1f
						- (
							expandedProgress
							* 2.5f
						)
					)
				);

			featuredTrailerMiniInfo.setVisibility(
				miniAlpha > 0.01f
				? View.VISIBLE
				: View.INVISIBLE
			);

			featuredTrailerMiniInfo.setAlpha(
				miniAlpha
			);
		}

		float expandedControlAlpha =
			Math.max(
				0f,
				Math.min(
					1f,
					expandedProgress
					* 1.45f
				)
			);

		if (featuredTrailerBackButton != null) {
			featuredTrailerBackButton.setAlpha(
				expandedControlAlpha
			);
		}

		if (featuredTrailerMuteButton != null) {
			featuredTrailerMuteButton.setAlpha(
				expandedControlAlpha
			);
		}

		if (featuredTrailerTopScrim != null) {
			featuredTrailerTopScrim.setAlpha(
				expandedControlAlpha
			);
		}

		if (featuredTrailerBackgroundDim != null) {
			featuredTrailerBackgroundDim.setAlpha(
				expandedProgress
			);
		}
	}


	private void animateFeaturedTrailerTo(
		float targetTranslation,
		final boolean endInMini
	) {
		if (
			featuredTrailerDetailsSheet == null
			|| featuredTrailerRoot == null
		) {
			return;
		}

		cancelFeaturedTrailerSnapAnimator();

		final float start =
			featuredTrailerDetailsSheet
			.getTranslationY();

		final float end =
			Math.max(
				0f,
				targetTranslation
			);

		applyFeaturedTrailerDragVisuals(
			start
		);

		featuredTrailerSnapAnimator =
			ValueAnimator.ofFloat(
				start,
				end
			);

		featuredTrailerSnapAnimator.setDuration(
			220L
		);

		featuredTrailerSnapAnimator.setInterpolator(
			new DecelerateInterpolator()
		);

		featuredTrailerSnapAnimator.addUpdateListener(
			new ValueAnimator.AnimatorUpdateListener() {
				@Override
				public void onAnimationUpdate(
					ValueAnimator animation
				) {
					if (
						featuredTrailerDetailsSheet == null
						|| featuredTrailerActivityDestroyed
					) {
						return;
					}

					float value =
						(Float) animation
							.getAnimatedValue();

					featuredTrailerDetailsSheet
						.setTranslationY(
							value
						);

					applyFeaturedTrailerDragVisuals(
						value
					);
				}
			}
		);

		featuredTrailerSnapAnimator.addListener(
			new AnimatorListenerAdapter() {
				private boolean cancelled = false;

				@Override
				public void onAnimationCancel(
					Animator animation
				) {
					cancelled = true;
				}

				@Override
				public void onAnimationEnd(
					Animator animation
				) {
					featuredTrailerSnapAnimator = null;

					if (
						cancelled
						|| featuredTrailerActivityDestroyed
						|| !featuredTrailerAvailable
					) {
						return;
					}

					if (endInMini) {
						featuredTrailerState =
							FEATURED_TRAILER_STATE_MINI;

						enterFeaturedTrailerMiniLayout();
					} else {
						featuredTrailerState =
							FEATURED_TRAILER_STATE_EXPANDED;

						restoreFeaturedTrailerExpandedLayout();

						if (
							featuredTrailerDetailsSheet
							!= null
						) {
							featuredTrailerDetailsSheet
								.setTranslationY(
									0f
								);
						}

						if (
							featuredTrailerBackgroundDim
							!= null
						) {
							featuredTrailerBackgroundDim
								.setVisibility(
									View.VISIBLE
								);
							featuredTrailerBackgroundDim
								.setAlpha(
									1f
								);
						}
					}
				}
			}
		);

		featuredTrailerSnapAnimator.start();
	}


	private void cancelFeaturedTrailerSnapAnimator() {
		if (featuredTrailerSnapAnimator != null) {
			featuredTrailerSnapAnimator.cancel();
			featuredTrailerSnapAnimator = null;
		}
	}


	private void snapFeaturedTrailerMini() {
		if (
			!featuredTrailerAvailable
			|| featuredTrailerDetailsSheet == null
		) {
			return;
		}

		featuredTrailerState = FEATURED_TRAILER_STATE_MINI;
		featuredTrailerInteractiveExpandFromMini = false;

		if (featuredTrailerMiniWindowMode) {
			featuredTrailerDetailsSheet.animate().cancel();
			featuredTrailerDetailsSheet
			.animate()
			.translationY(0f)
			.alpha(1f)
			.setDuration(140L)
			.setInterpolator(new DecelerateInterpolator())
			.start();
			return;
		}

		updateFeaturedTrailerMetrics();
		prepareFeaturedTrailerInteractiveLayout();

		animateFeaturedTrailerTo(
			featuredTrailerCollapsedY,
			true
		);
	}

	private void dismissFeaturedTrailerSheet() {
		if (
		featuredTrailerDismissInProgress
		|| featuredTrailerDetailsSheet == null
		|| featuredTrailerRoot == null
		) {
			return;
		}

		featuredTrailerDismissInProgress = true;
		featuredTrailerHandler.removeCallbacks(
			featuredTrailerDelayedBufferOverlay
		);

		if (featuredTrailerPlayer != null) {
			featuredTrailerPlayer.pause();
		}

		featuredTrailerDetailsSheet.animate().cancel();
		featuredTrailerDetailsSheet
		.animate()
		.translationY(featuredTrailerRoot.getHeight())
		.setDuration(220L)
		.setInterpolator(new AccelerateInterpolator())
		.setListener(
			new AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(Animator animation) {
					if (!isFinishing()) {
						finish();
						overridePendingTransition(0, 0);
					}
				}
			}
		)
		.start();

		featuredTrailerBackgroundDim.animate().cancel();
		featuredTrailerBackgroundDim
		.animate()
		.alpha(0f)
		.setDuration(180L)
		.start();
	}

	private void handleDetailsBackAction() {
		if (
		featuredTrailerAvailable
		&& !tvDeviceLayout
		&& !featuredTrailerDismissInProgress
		) {
			if (featuredTrailerState == FEATURED_TRAILER_STATE_MINI) {
				dismissFeaturedTrailerSheet();
			} else {
				collapseFeaturedTrailerToMini();
			}
			return;
		}

		closeDetailsPage();
	}

	// ============================================================
	// MOBILE FEATURED TRAILER — DRAG GESTURES
	// ============================================================

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		if (
			!featuredTrailerAvailable
			|| tvDeviceLayout
			|| featuredTrailerDetailsSheet == null
			|| featuredTrailerRoot == null
			|| featuredTrailerDismissInProgress
		) {
			return super.dispatchTouchEvent(event);
		}

		float x = event.getRawX();
		float y = event.getRawY();

		if (featuredTrailerVelocityTracker == null) {
			featuredTrailerVelocityTracker =
				VelocityTracker.obtain();
		}
		featuredTrailerVelocityTracker.addMovement(event);

		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN:
				cancelFeaturedTrailerSnapAnimator();

				featuredTrailerDownX = x;
				featuredTrailerDownY = y;
				featuredTrailerStartTranslationY =
					featuredTrailerDetailsSheet
						.getTranslationY();
				featuredTrailerDragDeltaY = 0f;
				featuredTrailerDragging = false;
				featuredTrailerInteractiveExpandFromMini = false;
				featuredTrailerGestureCandidate =
					canStartFeaturedTrailerDrag(event);
				break;

			case MotionEvent.ACTION_MOVE:
				if (!featuredTrailerGestureCandidate) {
					break;
				}

				float dx =
					x - featuredTrailerDownX;
				float dy =
					y - featuredTrailerDownY;

				if (!featuredTrailerDragging) {
					if (
						Math.abs(dy)
							> featuredTrailerTouchSlop
						&& Math.abs(dy)
							> Math.abs(dx)
					) {
						/*
						 * Expanded Details should still scroll normally upward.
						 * A sheet drag from expanded mode starts only while the
						 * user is pulling down.
						 *
						 * Mini mode accepts both directions so dragging UP can
						 * now physically follow the finger.
						 */
						if (
							featuredTrailerState
								== FEATURED_TRAILER_STATE_EXPANDED
							&& dy < 0f
						) {
							featuredTrailerGestureCandidate = false;
							break;
						}

						featuredTrailerDragging = true;

						MotionEvent cancel =
							MotionEvent.obtain(event);
						cancel.setAction(
							MotionEvent.ACTION_CANCEL
						);
						super.dispatchTouchEvent(cancel);
						cancel.recycle();
					}
				}

				if (featuredTrailerDragging) {
					featuredTrailerDragDeltaY = dy;

					if (featuredTrailerMiniWindowMode) {
						if (dy < 0f) {
							/*
							 * Restore the full transparent Details window as soon
							 * as the user's mini-player drag moves upward. The
							 * sheet will then continue from collapsedY + dy.
							 */
							beginFeaturedTrailerInteractiveExpandFromMini();
							return true;
						}

						/*
						 * Pulling DOWN from the mini-player still follows the
						 * finger and progressively dismisses the strip.
						 */
						float miniTarget =
							Math.min(
								Math.max(
									0f,
									dy
								),
								featuredTrailerRoot.getHeight()
							);

						featuredTrailerDetailsSheet
							.setTranslationY(
								miniTarget
							);

						float progress =
							featuredTrailerRoot.getHeight() > 0
							? Math.min(
								1f,
								miniTarget
								/ (float) featuredTrailerRoot.getHeight()
							)
							: 0f;

						featuredTrailerDetailsSheet
							.setAlpha(
								1f
								- (
									0.45f
									* progress
								)
							);

						return true;
					}

					float target;

					if (
						featuredTrailerInteractiveExpandFromMini
						|| featuredTrailerState
							== FEATURED_TRAILER_STATE_MINI
					) {
						target =
							featuredTrailerCollapsedY
							+ dy;
					} else {
						target =
							featuredTrailerStartTranslationY
							+ dy;
					}

					target =
						Math.max(
							0f,
							Math.min(
								featuredTrailerCollapsedY,
								target
							)
						);

					featuredTrailerDetailsSheet
						.setTranslationY(
							target
						);

					applyFeaturedTrailerDragVisuals(
						target
					);

					return true;
				}
				break;

			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_CANCEL:
				if (featuredTrailerDragging) {
					featuredTrailerVelocityTracker
						.computeCurrentVelocity(
							1000
						);

					float velocityY =
						featuredTrailerVelocityTracker
							.getYVelocity();

					finishFeaturedTrailerDrag(
						velocityY
					);

					releaseFeaturedTrailerVelocityTracker();

					featuredTrailerDragging = false;
					featuredTrailerGestureCandidate = false;

					return true;
				}

				releaseFeaturedTrailerVelocityTracker();
				featuredTrailerGestureCandidate = false;
				break;
		}

		return super.dispatchTouchEvent(event);
	}

	private boolean canStartFeaturedTrailerDrag(MotionEvent event) {
		if (featuredTrailerState == FEATURED_TRAILER_STATE_MINI) {
			return true;
		}

		if (
		isPointInsideFeaturedTrailerView(
			event.getRawX(),
			event.getRawY(),
			featuredTrailerContainer
		)
		) {
			return true;
		}

		return binding.detailScroll.getScrollY() <= 0;
	}

	private void finishFeaturedTrailerDrag(float velocityY) {
		float current =
			featuredTrailerDetailsSheet.getTranslationY();

		/*
		 * A true mini Activity window only remains here when the gesture
		 * stayed downward (dismiss) or the upward move was too tiny to cross
		 * touch-slop. Real upward drags have already restored the full window.
		 */
		if (featuredTrailerMiniWindowMode) {
			boolean expand =
				featuredTrailerDragDeltaY
					< -detailDp(18)
				|| velocityY < -850f;

			boolean dismiss =
				featuredTrailerDragDeltaY
					> detailDp(42)
				|| velocityY > 950f;

			if (expand) {
				expandFeaturedTrailerSheet();
			} else if (dismiss) {
				dismissFeaturedTrailerSheet();
			} else {
				snapFeaturedTrailerMini();
			}
			return;
		}

		float expandedProgress =
			featuredTrailerCollapsedY > 0
			? 1f
				- Math.max(
					0f,
					Math.min(
						1f,
						current
						/ (float) featuredTrailerCollapsedY
					)
				)
			: 1f;

		boolean strongUp =
			velocityY < -900f;

		boolean strongDown =
			velocityY > 950f;

		/*
		 * Natural sheet rule:
		 * - at least halfway open -> finish expanding
		 * - below halfway -> return to mini
		 * - a deliberate fling may override the midpoint
		 */
		boolean expand =
			strongUp
			|| (
				!strongDown
				&& expandedProgress >= 0.50f
			);

		featuredTrailerInteractiveExpandFromMini = false;

		if (expand) {
			expandFeaturedTrailerSheet();
		} else {
			snapFeaturedTrailerMini();
		}
	}

	private void updateFeaturedTrailerBackgroundDim(float translation) {
		if (
		featuredTrailerBackgroundDim == null
		|| featuredTrailerCollapsedY <= 0
		) {
			return;
		}

		float progress = Math.min(
			1f,
			translation / (float) featuredTrailerCollapsedY
		);

		featuredTrailerBackgroundDim.setAlpha(1f - progress);
	}

	private boolean isPointInsideFeaturedTrailerView(
	float rawX,
	float rawY,
	View view
	) {
		if (view == null) {
			return false;
		}

		int[] location = new int[2];
		view.getLocationOnScreen(location);

		float left = location[0];
		float top = location[1];
		float right = left + view.getWidth();
		float bottom = top + view.getHeight();

		return rawX >= left
		&& rawX <= right
		&& rawY >= top
		&& rawY <= bottom;
	}

	private void releaseFeaturedTrailerVelocityTracker() {
		if (featuredTrailerVelocityTracker != null) {
			featuredTrailerVelocityTracker.recycle();
			featuredTrailerVelocityTracker = null;
		}
	}

	// ============================================================
	// MOBILE FEATURED TRAILER — CUSTOM ICON / LOADER
	// ============================================================

	private static final class TrailerAudioIconView extends View {
		private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Path speakerPath = new Path();
		private boolean muted = true;

		TrailerAudioIconView(Context context) {
			super(context);
			paint.setColor(Color.WHITE);
			paint.setStrokeCap(Paint.Cap.ROUND);
			paint.setStrokeJoin(Paint.Join.ROUND);
			setWillNotDraw(false);
		}

		void setMuted(boolean value) {
			muted = value;
			invalidate();
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);

			float w = getWidth();
			float h = getHeight();
			float cx = w * 0.47f;
			float cy = h * 0.5f;

			paint.setStyle(Paint.Style.FILL);
			speakerPath.reset();
			speakerPath.moveTo(w * 0.12f, h * 0.40f);
			speakerPath.lineTo(w * 0.30f, h * 0.40f);
			speakerPath.lineTo(cx, h * 0.23f);
			speakerPath.lineTo(cx, h * 0.77f);
			speakerPath.lineTo(w * 0.30f, h * 0.60f);
			speakerPath.lineTo(w * 0.12f, h * 0.60f);
			speakerPath.close();
			canvas.drawPath(speakerPath, paint);

			paint.setStyle(Paint.Style.STROKE);
			paint.setStrokeWidth(Math.max(2f, w * 0.075f));

			if (muted) {
				canvas.drawLine(
					w * 0.62f,
					h * 0.35f,
					w * 0.88f,
					h * 0.65f,
					paint
				);
				canvas.drawLine(
					w * 0.88f,
					h * 0.35f,
					w * 0.62f,
					h * 0.65f,
					paint
				);
			} else {
				RectF arc = new RectF(
					w * 0.48f,
					h * 0.27f,
					w * 0.88f,
					h * 0.73f
				);
				canvas.drawArc(arc, -45f, 90f, false, paint);
			}
		}
	}

	private static final class StreamixLoaderView extends View {
		private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint secondArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final Paint playPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
		private final RectF arcRect = new RectF();
		private final Path playPath = new Path();

		private ValueAnimator animator;
		private float rotation = 0f;

		StreamixLoaderView(Context context) {
			super(context);
			setWillNotDraw(false);

			float density =
			context.getResources().getDisplayMetrics().density;

			arcPaint.setStyle(Paint.Style.STROKE);
			arcPaint.setStrokeWidth(3.2f * density);
			arcPaint.setStrokeCap(Paint.Cap.ROUND);
			arcPaint.setColor(Color.parseColor("#D5EA32"));

			secondArcPaint.setStyle(Paint.Style.STROKE);
			secondArcPaint.setStrokeWidth(2.2f * density);
			secondArcPaint.setStrokeCap(Paint.Cap.ROUND);
			secondArcPaint.setColor(Color.parseColor("#80D5EA32"));

			playPaint.setStyle(Paint.Style.FILL);
			playPaint.setColor(Color.parseColor("#D5EA32"));
		}

		void start() {
			if (animator != null && animator.isRunning()) {
				return;
			}

			animator = ValueAnimator.ofFloat(0f, 360f);
			animator.setDuration(950L);
			animator.setRepeatCount(ValueAnimator.INFINITE);
			animator.setInterpolator(new LinearInterpolator());
			animator.addUpdateListener(
				new ValueAnimator.AnimatorUpdateListener() {
					@Override
					public void onAnimationUpdate(ValueAnimator animation) {
						rotation = (Float) animation.getAnimatedValue();
						invalidate();
					}
				}
			);
			animator.start();
		}

		void stop() {
			if (animator != null) {
				animator.cancel();
				animator.removeAllUpdateListeners();
				animator = null;
			}
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);

			float width = getWidth();
			float height = getHeight();
			float centerX = width / 2f;
			float centerY = height / 2f;
			float radius = Math.min(width, height) * 0.36f;

			arcRect.set(
				centerX - radius,
				centerY - radius,
				centerX + radius,
				centerY + radius
			);

			canvas.save();
			canvas.rotate(rotation, centerX, centerY);
			canvas.drawArc(arcRect, -78f, 245f, false, arcPaint);
			canvas.restore();

			float innerRadius = radius * 0.74f;
			arcRect.set(
				centerX - innerRadius,
				centerY - innerRadius,
				centerX + innerRadius,
				centerY + innerRadius
			);

			canvas.save();
			canvas.rotate(-rotation * 0.78f, centerX, centerY);
			canvas.drawArc(arcRect, 18f, 185f, false, secondArcPaint);
			canvas.restore();

			float triangle = Math.min(width, height) * 0.15f;
			playPath.reset();
			playPath.moveTo(
				centerX - triangle * 0.45f,
				centerY - triangle
			);
			playPath.lineTo(
				centerX + triangle,
				centerY
			);
			playPath.lineTo(
				centerX - triangle * 0.45f,
				centerY + triangle
			);
			playPath.close();
			canvas.drawPath(playPath, playPaint);
		}
	}

	public void _moreblock() {
	}
	
	private void setupSharedElementTransition() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			
			// Poster movement animation
			android.transition.TransitionSet sharedPosterTransition = new android.transition.TransitionSet();
			sharedPosterTransition.addTransition(new android.transition.ChangeBounds());
			sharedPosterTransition.addTransition(new android.transition.ChangeImageTransform());
			sharedPosterTransition.addTransition(new android.transition.ChangeTransform());
			sharedPosterTransition.setDuration(420);
			sharedPosterTransition.setInterpolator(new android.view.animation.DecelerateInterpolator());
			
			getWindow().setSharedElementEnterTransition(sharedPosterTransition);
			getWindow().setSharedElementReturnTransition(sharedPosterTransition);
			
			
			// Whole details page slides in from the right
			android.transition.Slide pageSlideIn = new android.transition.Slide(android.view.Gravity.RIGHT);
			pageSlideIn.setDuration(360);
			pageSlideIn.setInterpolator(new android.view.animation.DecelerateInterpolator());
			
			// Do not slide the poster because the poster already has shared element animation
			pageSlideIn.excludeTarget(R.id.detailPosterImage, true);
			pageSlideIn.excludeTarget(android.R.id.statusBarBackground, true);
			pageSlideIn.excludeTarget(android.R.id.navigationBarBackground, true);
			
			getWindow().setEnterTransition(pageSlideIn);
			
			
			// Whole details page slides back to the right when closing
			android.transition.Slide pageSlideOut = new android.transition.Slide(android.view.Gravity.RIGHT);
			pageSlideOut.setDuration(300);
			pageSlideOut.setInterpolator(new android.view.animation.DecelerateInterpolator());
			
			pageSlideOut.excludeTarget(R.id.detailPosterImage, true);
			pageSlideOut.excludeTarget(android.R.id.statusBarBackground, true);
			pageSlideOut.excludeTarget(android.R.id.navigationBarBackground, true);
			
			getWindow().setReturnTransition(pageSlideOut);
		}
	}
	
	private void readIntentData() {
		Intent sourceIntent = getIntent();

		/*
		 * Normal app navigation uses media_id.
		 * FCM payloads/deep links may use tmdb_id.
		 */
		mediaId =
			sourceIntent.getIntExtra(
				"media_id",
				0
			);

		if (mediaId <= 0) {
			mediaId =
				sourceIntent.getIntExtra(
					"tmdb_id",
					0
				);
		}

		String receivedMediaType =
			sourceIntent.getStringExtra(
				"media_type"
			);

		Uri notificationUri =
			sourceIntent.getData();

		if (
			notificationUri != null
			&& "streamix".equalsIgnoreCase(
				notificationUri.getScheme()
			)
		) {
			String host =
				notificationUri.getHost();

			if (
				"movie".equalsIgnoreCase(host)
				|| "tv".equalsIgnoreCase(host)
			) {
				receivedMediaType =
					"tv".equalsIgnoreCase(host)
					? "tv"
					: "movie";

				if (mediaId <= 0) {
					java.util.List<String> segments =
						notificationUri.getPathSegments();

					if (
						segments != null
						&& !segments.isEmpty()
					) {
						try {
							mediaId =
								Integer.parseInt(
									segments.get(0)
								);
						} catch (Exception ignored) {
						}
					}
				}
			}
		}

		String receivedTitle = getIntent().getStringExtra("title");
		String receivedOverview = getIntent().getStringExtra("overview");
		String receivedPoster = getIntent().getStringExtra("poster_url");
		String receivedBackdrop = getIntent().getStringExtra("backdrop_url");
		String receivedTransition = getIntent().getStringExtra("transition_name");
		String receivedImdbId = getIntent().getStringExtra("imdb_id");
		
		if (receivedImdbId == null || receivedImdbId.trim().isEmpty()) {
			receivedImdbId = getIntent().getStringExtra("imdbId");
		}
		
		if (receivedMediaType != null && !receivedMediaType.trim().isEmpty()) {
			mediaType = receivedMediaType;
		}
		
		if (receivedTitle != null) {
			title = receivedTitle;
		}
		
		if (receivedOverview != null) {
			overview = receivedOverview;
		}
		
		if (receivedPoster != null) {
			posterUrl = receivedPoster;
		}
		
		if (receivedBackdrop != null) {
			backdropUrl = receivedBackdrop;
		}
		
		if (receivedTransition != null) {
			transitionName = receivedTransition;
		}
		
		String normalizedIncomingImdb =
		normalizeStreamingImdbId(
		receivedImdbId
		);
		
		if (!normalizedIncomingImdb.isEmpty()) {
			streamingImdbId =
			normalizedIncomingImdb;
		}
		
		String receivedReleaseDate =
		getIntent().getStringExtra("release_date");
		
		String receivedReleaseYear =
		getIntent().getStringExtra("release_year");
		
		if (receivedReleaseDate != null) {
			releaseDate = receivedReleaseDate;
		}
		
		if (receivedReleaseYear != null) {
			releaseYear = receivedReleaseYear;
		}
	}
	
	private void bindInitialData() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			if (transitionName != null && !transitionName.trim().isEmpty()) {
				binding.detailPosterImage.setTransitionName(transitionName);
			}
		}
		
		binding.detailTitle.setText(title);
		
		if (overview == null || overview.trim().isEmpty()) {
			binding.detailOverview.setText("No description available.");
		} else {
			binding.detailOverview.setText(overview);
		}
		
		loadPosterImage(posterUrl);
		
		String heroImage = backdropUrl;
		
		if (heroImage == null || heroImage.trim().isEmpty()) {
			heroImage = posterUrl;
		}
		
		loadBackdropImage(backdropUrl, posterUrl);
	}
	
	private void loadFullDetails() {
		
		if (
		mediaId == 0
		) {
			
			finishDetailDataLoading();
			
			return;
		}
		
		
		tmdbApi.getMediaDetails(
		mediaId,
		mediaType,
		new TmdbApiClient.Callback<MediaDetails>() {
			
			@Override
			public void onSuccess(
			MediaDetails details
			) {
				
				if (
				!isActivitySafe()
				) {
					
					return;
				}
				
				
				if (
				details != null
				) {
					
					bindFullDetails(
					details
					);
				}
				
				
				/*
* Successful request always ends the
* initial details skeleton.
*/			
				finishDetailDataLoading();
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				if (
				!isActivitySafe()
				) {
					
					return;
				}
				
				
				/*
* Keep the Intent data already visible,
* but don't leave a permanent skeleton.
*/			
				finishDetailDataLoading();
				
				
				Toast.makeText(
				DetailsActivity.this,
				error,
				Toast.LENGTH_SHORT
				).show();
			}
		}
		);
	}
	
	private void setupRichDetailMetadataUi() {
		if (binding == null || detailRichMetaScroll != null) {
			return;
		}

		LinearLayout titleBox = binding.detailTitleBox;
		if (titleBox == null) {
			return;
		}

		detailRichMetaScroll = new HorizontalScrollView(this);
		detailRichMetaScroll.setHorizontalScrollBarEnabled(false);
		detailRichMetaScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
		detailRichMetaScroll.setFillViewport(false);
		detailRichMetaScroll.setClipToPadding(false);
		detailRichMetaScroll.setVisibility(View.GONE);

		detailRichMetaRow = new LinearLayout(this);
		detailRichMetaRow.setOrientation(LinearLayout.HORIZONTAL);
		detailRichMetaRow.setGravity(Gravity.CENTER_VERTICAL);

		detailRichMetaScroll.addView(
			detailRichMetaRow,
			new HorizontalScrollView.LayoutParams(
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT
			)
		);

		detailImdbMetaChip = createDetailMetaChip(R.drawable.ic_imdb_logo, true, "IMDb rating");
		detailTmdbMetaChip = createDetailMetaChip(R.drawable.ic_tmdb_logo, true, "TMDB rating");
		detailVotesMetaChip = createDetailMetaChip(R.drawable.ic_votes, false, "IMDb votes");
		detailYearMetaChip = createDetailMetaChip(R.drawable.ic_calendar_year, false, "Release year");
		detailCountryMetaChip = createDetailMetaChip(R.drawable.ic_country, false, "Country");
		detailTypeMetaChip = createDetailMetaChip(R.drawable.ic_media_type, false, "Media type");
		detailGenreMetaChip = createDetailMetaChip(R.drawable.ic_genre, false, "Genres");
		detailCertificationMetaChip = createDetailMetaChip(R.drawable.ic_certification, false, "Certification");
		detailRuntimeMetaChip = createDetailMetaChip(R.drawable.ic_runtime, false, "Runtime");

		int metaIndex = titleBox.indexOfChild(binding.detailMeta);
		int insertIndex = metaIndex >= 0 ? metaIndex : titleBox.getChildCount();

		LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT,
			ViewGroup.LayoutParams.WRAP_CONTENT
		);
		scrollParams.topMargin = detailDp(8);

		titleBox.addView(
			detailRichMetaScroll,
			Math.min(insertIndex, titleBox.getChildCount()),
			scrollParams
		);

		/* Real ImageView fallback icon when a studio/network has no logo. */
		detailStudioFallbackIcon = new ImageView(this);
		detailStudioFallbackIcon.setImageResource(R.drawable.ic_studio);
		detailStudioFallbackIcon.setColorFilter(Color.parseColor("#E5E5E8"));
		detailStudioFallbackIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
		detailStudioFallbackIcon.setContentDescription("Studio or network");
		detailStudioFallbackIcon.setVisibility(View.GONE);

		LinearLayout.LayoutParams studioParams = new LinearLayout.LayoutParams(
			detailDp(13),
			detailDp(13)
		);
		studioParams.rightMargin = detailDp(5);

		binding.detailProviderChip.addView(
			detailStudioFallbackIcon,
			Math.min(1, binding.detailProviderChip.getChildCount()),
			studioParams
		);
	}

	private DetailMetaChip createDetailMetaChip(
	int iconRes,
	boolean brandLogo,
	String description
	) {
		DetailMetaChip chip = new DetailMetaChip();

		chip.root = new LinearLayout(this);
		chip.root.setOrientation(LinearLayout.HORIZONTAL);
		chip.root.setGravity(Gravity.CENTER_VERTICAL);
		chip.root.setPadding(detailDp(7), detailDp(5), detailDp(7), detailDp(5));
		chip.root.setVisibility(View.GONE);

		GradientDrawable bg = new GradientDrawable();
		bg.setShape(GradientDrawable.RECTANGLE);
		bg.setCornerRadius(detailDp(11));
		bg.setColor(Color.parseColor("#5A111114"));
		bg.setStroke(detailDp(1), Color.parseColor("#32FFFFFF"));
		chip.root.setBackground(bg);

		chip.icon = new ImageView(this);
		chip.icon.setImageResource(iconRes);
		chip.icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
		chip.icon.setContentDescription(description);

		if (!brandLogo) {
			chip.icon.setColorFilter(Color.parseColor("#DADADF"));
		}

		int iconWidth = brandLogo ? detailDp(22) : detailDp(13);
		int iconHeight = brandLogo ? detailDp(14) : detailDp(13);
		chip.root.addView(
			chip.icon,
			new LinearLayout.LayoutParams(iconWidth, iconHeight)
		);

		chip.text = new TextView(this);
		chip.text.setTextColor(Color.WHITE);
		chip.text.setTextSize(10.5f);
		chip.text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
		chip.text.setSingleLine(true);

		LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.WRAP_CONTENT,
			ViewGroup.LayoutParams.WRAP_CONTENT
		);
		textParams.leftMargin = detailDp(5);
		chip.root.addView(chip.text, textParams);

		LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.WRAP_CONTENT,
			ViewGroup.LayoutParams.WRAP_CONTENT
		);
		chipParams.rightMargin = detailDp(6);
		detailRichMetaRow.addView(chip.root, chipParams);

		return chip;
	}

	private void bindRichDetailMetadata(MediaDetails details) {
		if (details == null || detailRichMetaScroll == null) {
			return;
		}

		setDetailMetaChip(
			detailImdbMetaChip,
			details.imdbRating > 0
			? String.format(Locale.US, "%.1f", details.imdbRating)
			: ""
		);

		setDetailMetaChip(
			detailTmdbMetaChip,
			details.rating > 0
			? Math.round(details.rating * 10.0) + "%"
			: ""
		);

		setDetailMetaChip(
			detailVotesMetaChip,
			details.imdbVotes > 0
			? formatCompactVotes(details.imdbVotes)
			: ""
		);

		setDetailMetaChip(detailYearMetaChip, getYearFromDate(details.releaseDate));
		setDetailMetaChip(detailCountryMetaChip, detailCountryLabel(details));
		setDetailMetaChip(
			detailTypeMetaChip,
			"tv".equalsIgnoreCase(details.mediaType) ? "TV" : "Movie"
		);
		setDetailMetaChip(detailGenreMetaChip, details.genresText);
		setDetailMetaChip(detailCertificationMetaChip, details.certification);

		boolean isTv = "tv".equalsIgnoreCase(details.mediaType);
		setDetailMetaChip(
			detailRuntimeMetaChip,
			!isTv ? details.runtimeText : ""
		);

		boolean any = false;
		for (int i = 0; i < detailRichMetaRow.getChildCount(); i++) {
			View child = detailRichMetaRow.getChildAt(i);
			if (child != null && child.getVisibility() == View.VISIBLE) {
				any = true;
				break;
			}
		}

		detailRichMetaScroll.setVisibility(any ? View.VISIBLE : View.GONE);
	}

	private void setDetailMetaChip(DetailMetaChip chip, String value) {
		if (chip == null || chip.root == null || chip.text == null) {
			return;
		}

		String clean = value == null ? "" : value.trim();
		boolean visible = isUsableMetaValue(clean);
		chip.root.setVisibility(visible ? View.VISIBLE : View.GONE);
		if (visible) {
			chip.text.setText(clean);
		}
	}

	private String detailCountryLabel(MediaDetails details) {
		if (details == null) {
			return "";
		}

		ArrayList<String> values = new ArrayList<>();

		/* Put origin countries first, using the full production-country name when available. */
		if (details.originCountries != null) {
			for (String originCode : details.originCountries) {
				if (originCode == null || originCode.trim().isEmpty()) {
					continue;
				}

				String display = originCode.trim().toUpperCase(Locale.US);

				if (details.productionCountries != null) {
					for (ProductionCountry item : details.productionCountries) {
						if (item != null && display.equalsIgnoreCase(item.isoCode)) {
							if (item.name != null && !item.name.trim().isEmpty()) {
								display = item.name.trim();
							}
							break;
						}
					}
				}

				if (!values.contains(display)) {
					values.add(display);
				}
			}
		}

		if (details.productionCountries != null) {
			for (ProductionCountry item : details.productionCountries) {
				if (item == null) {
					continue;
				}

				String display =
					item.name != null && !item.name.trim().isEmpty()
					? item.name.trim()
					: item.isoCode;

				if (display != null && !display.trim().isEmpty() && !values.contains(display.trim())) {
					values.add(display.trim());
				}
			}
		}

		StringBuilder out = new StringBuilder();
		for (int i = 0; i < values.size() && i < 2; i++) {
			if (out.length() > 0) {
				out.append(" • ");
			}
			out.append(values.get(i));
		}

		return out.toString();
	}

	private String formatCompactVotes(long votes) {
		if (votes >= 1000000L) {
			return String.format(Locale.US, "%.2fM votes", votes / 1000000.0);
		}
		if (votes >= 1000L) {
			return String.format(Locale.US, "%.1fK votes", votes / 1000.0);
		}
		return votes + (votes == 1L ? " vote" : " votes");
	}

	private static final class DetailMetaChip {
		LinearLayout root;
		ImageView icon;
		TextView text;
	}

	private void bindFullDetails(MediaDetails details) {
		if (details == null) {
			return;
		}
		
		currentDetails = details;
		
		// Playback saves these with the progress, so Continue Watching has artwork.
		if (!BecauseYouWatchedPicker.has(posterUrl) && BecauseYouWatchedPicker.has(details.posterUrl)) {
			posterUrl = details.posterUrl;
		}
		if (!BecauseYouWatchedPicker.has(backdropUrl) && BecauseYouWatchedPicker.has(details.backdropUrl)) {
			backdropUrl = details.backdropUrl;
		}
		
		String detailsImdbId =
		normalizeStreamingImdbId(
		details.imdbId
		);
		
		if (!detailsImdbId.isEmpty()) {
			streamingImdbId =
			detailsImdbId;

			if (mediaId > 0) {
				TmdbImdbResolver.remember(
				this,
				mediaId,
				isCurrentMediaSeries() ? "tv" : "movie",
				detailsImdbId
				);
			}
		}
		
		/* Movie preload starts when the existing details response gives us IMDb. */
		if (!isCurrentMediaSeries()) {
			startMoviePlaybackPreloadIfPossible();
		}
		
		binding.detailTitle.setText(details.title);
		
		if (
		details.overview == null ||
		details.overview.trim().isEmpty()
		) {
			binding.detailOverview.setText(
			"No description available."
			);
		} else {
			binding.detailOverview.setText(
			details.overview
			);
		}
		
		
		/*
		 * Branded metadata replaces the old plain bullet line.
		 * IMDb and TMDB remain separate values.
		 */
		bindRichDetailMetadata(details);
		binding.detailMeta.setVisibility(View.GONE);
		
		
		/*
* Handles:
*
* provider/network/studio
* certification
* HD / 4K
* rating
*/	
		bindOriginCertificationAndRating(
		details
		);
		
		
		loadPosterImage(
		details.posterUrl
		);
		
		loadBackdropImage(
		details.backdropUrl,
		details.posterUrl
		);
		
		
		bindTvSeriesData(
		details
		);
		
		if (isCurrentMediaSeries()) {
			applySeriesPlaybackTargetIfReady();
		}
		
		bindTrailers(
		details.trailers
		);
		
		bindCast(
		details.cast
		);
		
		bindRecommendations(
		details.recommendations
		);

		updateFeaturedTrailerMiniInfo();

		if (featuredTrailerAvailable && !tvDeviceLayout) {
			applyFeaturedTrailerCompactHeader(true);
		}
	}
	
	private void bindOriginCertificationAndRating(
	MediaDetails details
	) {
		
		if (
		binding == null ||
		details == null
		) {
			return;
		}
		
		
		boolean providerVisible = false;
		boolean certificationVisible = false;
		boolean qualityVisible = false;
		boolean ratingVisible = false;
		
		
		// ========================================================
		// RESET
		// ========================================================
		
		binding.detailProviderChip
		.setVisibility(
		View.GONE
		);
		
		binding.detailProviderLogo
		.setVisibility(
		View.GONE
		);
		
		binding.detailProviderText
		.setVisibility(
		View.GONE
		);
		
		binding.detailCertificationChip
		.setVisibility(
		View.GONE
		);
		
		binding.detailQualityChip
		.setVisibility(
		View.GONE
		);
		
		binding.detailRating
		.setVisibility(
		View.GONE
		);
		
		binding.detailProviderLogoFrame
		.setVisibility(
		View.GONE
		);

		if (detailStudioFallbackIcon != null) {
			detailStudioFallbackIcon.setVisibility(View.GONE);
		}
		
		
		binding.detailProviderLogoSkeleton
		.stopShimmer();
		
		
		binding.detailProviderLogoSkeleton
		.setVisibility(
		View.GONE
		);
		
		
		// ========================================================
		// PROVIDER / NETWORK / STUDIO
		// ========================================================
		
		String providerName =
		details.originProviderName != null
		? details.originProviderName.trim()
		: "";
		
		
		String providerLogo =
		details.originProviderLogoUrl != null
		? details.originProviderLogoUrl.trim()
		: "";
		
		
		/*
* Prefer the real logo.
*/	
		if (
		isUsableMetaValue(
		providerLogo
		)
		) {
			
			providerVisible = true;
			
			
			binding.detailProviderChip
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.detailProviderLogo
			.setVisibility(
			View.VISIBLE
			);
			
			binding.detailProviderLogoFrame
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.detailProviderText
			.setVisibility(
			View.GONE
			);

			if (detailStudioFallbackIcon != null) {
				detailStudioFallbackIcon.setVisibility(View.GONE);
			}
			
			
			loadDetailProviderLogo(
			providerLogo
			);
			
		} else if (
		isUsableMetaValue(
		providerName
		)
		) {
			
			/*
* No logo available.
* Show the real provider/studio name.
*/		
			providerVisible = true;
			
			
			binding.detailProviderChip
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.detailProviderLogo
			.setVisibility(
			View.GONE
			);
			
			
			binding.detailProviderText
			.setVisibility(
			View.VISIBLE
			);

			if (detailStudioFallbackIcon != null) {
				detailStudioFallbackIcon.setVisibility(View.VISIBLE);
			}
			
			
			binding.detailProviderText
			.setText(
			providerName
			);
		}
		
		
		// ========================================================
		// CERTIFICATION
		// ========================================================
		
		String certification =
		details.certification != null
		? details.certification.trim()
		: "";
		
		
		if (
		isUsableMetaValue(
		certification
		)
		) {
			
			certificationVisible = true;
			
			
			binding.detailCertificationChip
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.detailCertificationChip
			.setText(
			certification
			);
		}
		
		
		// ========================================================
		// VERIFIED QUALITY
		// ========================================================
		
		String quality =
		details.qualityText != null
		? details.qualityText.trim()
		: "";
		
		
		if (
		isUsableMetaValue(
		quality
		)
		) {
			
			qualityVisible = true;
			
			
			binding.detailQualityChip
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.detailQualityChip
			.setText(
			quality
			);
		}
		
		
		// ========================================================
		// RATING
		// ========================================================
		
		if (
		details.rating > 0
		) {
			
			ratingVisible = true;
			
			
			binding.detailRating
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.detailRating
			.setText(
			"★ " +
			String.format(
			Locale.US,
			"%.1f",
			details.rating
			)
			);
		}
		
		
		// Certification and ratings now live in the branded metadata row.
		binding.detailCertificationChip.setVisibility(View.GONE);
		binding.detailRating.setVisibility(View.GONE);

		// ========================================================
		// WHOLE ROW
		// ========================================================
		
		binding.detailBadgeRow
		.setVisibility(
		providerVisible || qualityVisible
		? View.VISIBLE
		: View.GONE
		);
	}
	
	private void loadDetailProviderLogo(
	String url
	) {
		
		if (
		binding == null ||
		url == null ||
		url.trim().isEmpty()
		) {
			
			return;
		}
		
		
		binding.detailProviderLogoSkeleton
		.animate()
		.cancel();
		
		
		binding.detailProviderLogoSkeleton
		.setAlpha(
		1f
		);
		
		
		binding.detailProviderLogoSkeleton
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.detailProviderLogoSkeleton
		.startShimmer();
		
		
		binding.detailProviderLogo
		.setAlpha(
		0f
		);
		
		
		com.bumptech.glide.Glide
		.with(
		DetailsActivity.this
		)
		.load(
		url.trim()
		)
		.fitCenter()
		.dontAnimate()
		.listener(
		new com.bumptech.glide.request.RequestListener<Drawable>() {
			
			@Override
			public boolean onLoadFailed(
			@Nullable com.bumptech.glide.load.engine.GlideException e,
			Object model,
			com.bumptech.glide.request.target.Target<Drawable> target,
			boolean isFirstResource
			) {
				
				finishDetailProviderLogo(
				false
				);
				
				return false;
			}
			
			
			@Override
			public boolean onResourceReady(
			Drawable resource,
			Object model,
			com.bumptech.glide.request.target.Target<Drawable> target,
			com.bumptech.glide.load.DataSource dataSource,
			boolean isFirstResource
			) {
				
				finishDetailProviderLogo(
				true
				);
				
				return false;
			}
		}
		)
		.into(
		binding.detailProviderLogo
		);
	}
	
	private void finishDetailProviderLogo(
	boolean success
	) {
		
		if (
		binding == null
		) {
			
			return;
		}
		
		
		binding.detailProviderLogoSkeleton
		.stopShimmer();
		
		
		binding.detailProviderLogoSkeleton
		.setVisibility(
		View.GONE
		);
		
		
		if (success) {
			
			binding.detailProviderLogo
			.setAlpha(
			1f
			);
			
		} else {
			
			binding.detailProviderLogoFrame
			.setVisibility(
			View.GONE
			);
		}
	}
	
	private void bindCast(ArrayList<CastMember> cast) {
		if (cast == null || cast.isEmpty()) {
			binding.castTitle.setVisibility(View.GONE);
			binding.castRecyclerView.setVisibility(View.GONE);
			return;
		}

		binding.castTitle.setVisibility(View.VISIBLE);
		binding.castRecyclerView.setVisibility(View.VISIBLE);
		binding.castRecyclerView.setLayoutManager(
		new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
		);
		binding.castRecyclerView.setItemAnimator(null);
		binding.castRecyclerView.setHasFixedSize(false);

		binding.castRecyclerView.setAdapter(
		new CastAdapter(
		cast,
		new CastAdapter.OnCastClickListener() {
			@Override
			public void onCastClick(
			CastMember castMember,
			ImageView sharedImage
			) {
				if (castMember == null || castMember.personId <= 0) {
					return;
				}

				Intent personIntent = new Intent(
				DetailsActivity.this,
				PersonDetailsActivity.class
				);
				personIntent.putExtra("person_id", castMember.personId);
				personIntent.putExtra("person_name", castMember.name);
				personIntent.putExtra("profile_url", castMember.profileUrl);

				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
				&& sharedImage != null) {
					try {
						ActivityOptions options = ActivityOptions.makeSceneTransitionAnimation(
						DetailsActivity.this,
						sharedImage,
						"personPortrait"
						);
						startActivity(personIntent, options.toBundle());
						return;
					} catch (Exception ignored) {
					}
				}

				startActivity(personIntent);
			}
		}
		)
		);
	}
	
	private void bindRecommendations(
	ArrayList<Movie> recommendations
	) {
		
		/*
     * Old title remains in XML only for binding compatibility.
     * The new tab row owns the visible heading.
     */
		binding.recommendationTitle
		.setVisibility(
		View.GONE
		);
		
		
		if (
		recommendations == null
		|| recommendations.isEmpty()
		) {
			
			binding.recommendationRecyclerView
			.setVisibility(
			View.GONE
			);
			
			return;
		}
		
		
		binding.recommendationRecyclerView
		.setLayoutManager(
		new LinearLayoutManager(
		this,
		LinearLayoutManager.HORIZONTAL,
		false
		)
		);
		
		
		binding.recommendationRecyclerView
		.setAdapter(
		new PosterAdapter(
		recommendations,
		true
		)
		);
		
		
		/*
     * Do not steal the screen while the user is
     * currently reading Comments.
     */
		binding.recommendationRecyclerView
		.setVisibility(
		detailsCommentsSelected
		? View.GONE
		: View.VISIBLE
		);
	}
	
	private void setupDetailScrollShimmerPerformance() {
		
		if (
		binding == null ||
		binding.detailScroll == null
		) {
			
			return;
		}
		
		
		binding.detailScroll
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
				
				
				/*
			 * Freeze decorative animation while the
			 * user is actively scrolling.
			 */
				SkeletonShimmerView
				.setGlobalPaused(
				true
				);
				
				
				view.removeCallbacks(
				detailResumeShimmerRunnable
				);
				
				
				view.postDelayed(
				detailResumeShimmerRunnable,
				120L
				);
			}
		}
		);
	}
	
	private void makeStatusBarTransparent() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			Window window = getWindow();
			
			window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
			window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
			window.setStatusBarColor(Color.TRANSPARENT);
			
			window.getDecorView().setSystemUiVisibility(
			View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
			View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
			);
		}
	}
	
	private void closeDetailsPage() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			finishAfterTransition();
		} else {
			finish();
		}
	}
	
	private void openTrailer() {
		if (trailerUrl == null || trailerUrl.trim().isEmpty()) {
			Toast.makeText(this, "Trailer not available yet", Toast.LENGTH_SHORT).show();
			return;
		}
		
		Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(trailerUrl));
		startActivity(intent);
	}
	
	private void copyTrailerInfoToClipboard() {
		StringBuilder builder = new StringBuilder();
		
		builder.append("{\n");
		
		if (currentDetails != null) {
			builder.append("  \"id\": ").append(currentDetails.id).append(",\n");
			builder.append("  \"mediaType\": \"").append(safe(currentDetails.mediaType)).append("\",\n");
			builder.append("  \"title\": \"").append(safe(currentDetails.title)).append("\",\n");
			builder.append("  \"overview\": \"").append(safe(currentDetails.overview)).append("\",\n");
			builder.append("  \"posterUrl\": \"").append(safe(currentDetails.posterUrl)).append("\",\n");
			builder.append("  \"backdropUrl\": \"").append(safe(currentDetails.backdropUrl)).append("\",\n");
			builder.append("  \"releaseDate\": \"").append(safe(currentDetails.releaseDate)).append("\",\n");
			builder.append("  \"genres\": \"").append(safe(currentDetails.genresText)).append("\",\n");
			builder.append("  \"runtime\": \"").append(safe(currentDetails.runtimeText)).append("\",\n");
			builder.append("  \"rating\": ").append(currentDetails.rating).append(",\n");
			builder.append(
			"  \"originProviderName\": \""
			)
			.append(
			safe(
			currentDetails.originProviderName
			)
			)
			.append(
			"\",\n"
			);
			
			
			builder.append(
			"  \"originProviderLogoUrl\": \""
			)
			.append(
			safe(
			currentDetails.originProviderLogoUrl
			)
			)
			.append(
			"\",\n"
			);
			
			
			builder.append(
			"  \"certification\": \""
			)
			.append(
			safe(
			currentDetails.certification
			)
			)
			.append(
			"\",\n"
			);
			
			builder.append("  \"trailer\": {\n");
			builder.append("    \"name\": \"").append(safe(currentDetails.trailerName)).append("\",\n");
			builder.append("    \"site\": \"").append(safe(currentDetails.trailerSite)).append("\",\n");
			builder.append("    \"key\": \"").append(safe(currentDetails.trailerKey)).append("\",\n");
			builder.append("    \"url\": \"").append(safe(currentDetails.trailerUrl)).append("\"\n");
			builder.append("  },\n");
			
			builder.append("  \"cast\": [\n");
			
			if (currentDetails.cast != null) {
				for (int i = 0; i < currentDetails.cast.size(); i++) {
					CastMember cast = currentDetails.cast.get(i);
					
					builder.append("    {\n");
					builder.append("      \"name\": \"").append(safe(cast.name)).append("\",\n");
					builder.append("      \"character\": \"").append(safe(cast.character)).append("\",\n");
					builder.append("      \"profileUrl\": \"").append(safe(cast.profileUrl)).append("\"\n");
					builder.append("    }");
					
					if (i < currentDetails.cast.size() - 1) {
						builder.append(",");
					}
					
					builder.append("\n");
				}
			}
			
			builder.append("  ],\n");
			
			builder.append("  \"recommendations\": [\n");
			
			if (currentDetails.recommendations != null) {
				for (int i = 0; i < currentDetails.recommendations.size(); i++) {
					Movie movie = currentDetails.recommendations.get(i);
					
					builder.append("    {\n");
					builder.append("      \"tmdbId\": ").append(movie.getTmdbId()).append(",\n");
					builder.append("      \"mediaType\": \"").append(safe(movie.getMediaType())).append("\",\n");
					builder.append("      \"title\": \"").append(safe(movie.getTitle())).append("\",\n");
					builder.append("      \"posterUrl\": \"").append(safe(movie.getPosterUrl())).append("\",\n");
					builder.append("      \"backdropUrl\": \"").append(safe(movie.getBackdropUrl())).append("\",\n");
					builder.append("      \"releaseDate\": \"").append(safe(movie.getReleaseDate())).append("\",\n");
					builder.append("      \"rating\": ").append(movie.getRating()).append("\n");
					builder.append("    }");
					
					if (i < currentDetails.recommendations.size() - 1) {
						builder.append(",");
					}
					
					builder.append("\n");
				}
			}
			
			builder.append("  ]\n");
			
		} else {
			builder.append("  \"id\": ").append(mediaId).append(",\n");
			builder.append("  \"mediaType\": \"").append(safe(mediaType)).append("\",\n");
			builder.append("  \"title\": \"").append(safe(title)).append("\",\n");
			builder.append("  \"overview\": \"").append(safe(overview)).append("\",\n");
			builder.append("  \"posterUrl\": \"").append(safe(posterUrl)).append("\",\n");
			builder.append("  \"backdropUrl\": \"").append(safe(backdropUrl)).append("\",\n");
			builder.append("  \"trailerUrl\": \"").append(safe(trailerUrl)).append("\",\n");
			builder.append("  \"trailerKey\": \"").append(safe(trailerKey)).append("\"\n");
		}
		
		builder.append("}");
		
		android.content.ClipboardManager clipboard =
		(android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
		
		android.content.ClipData clip =
		android.content.ClipData.newPlainText("Full Details Debug Data", builder.toString());
		
		if (clipboard != null) {
			clipboard.setPrimaryClip(clip);
			Toast.makeText(this, "Full details debug copied", Toast.LENGTH_SHORT).show();
		}
	}
	
	private String safe(String value) {
		if (value == null) {
			return "";
		}
		
		return value
		.replace("\\", "\\\\")
		.replace("\"", "\\\"")
		.replace("\n", "\\n")
		.replace("\r", "");
	}
	
	private void loadPosterImage(
	String imageUrl
	) {
		
		if (
		!isActivitySafe()
		) {
			
			return;
		}
		
		
		final String cleanUrl =
		imageUrl != null
		? imageUrl.trim()
		: "";
		
		
		/*
* bindInitialData() and bindFullDetails() can contain
* the exact same poster URL.
*
* Don't restart Glide/shimmer unnecessarily.
*/	
		if (
		!cleanUrl.isEmpty() &&
		cleanUrl.equals(
		lastPosterRequestUrl
		)
		) {
			
			return;
		}
		
		
		lastPosterRequestUrl =
		cleanUrl;
		
		
		binding.detailPosterSkeleton
		.animate()
		.cancel();
		
		
		binding.detailPosterSkeleton
		.setAlpha(
		1f
		);
		
		
		binding.detailPosterSkeleton
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.detailPosterSkeleton
		.startShimmer();
		
		
		if (
		cleanUrl.isEmpty()
		) {
			
			finishDetailPosterLoad(
			false
			);
			
			return;
		}
		
		
		com.bumptech.glide.Glide
		.with(
		DetailsActivity.this
		)
		.load(
		cleanUrl
		)
		.centerCrop()
		.dontAnimate()
		.listener(
		new com.bumptech.glide.request.RequestListener<Drawable>() {
			
			@Override
			public boolean onLoadFailed(
			@Nullable com.bumptech.glide.load.engine.GlideException e,
			Object model,
			com.bumptech.glide.request.target.Target<Drawable> target,
			boolean isFirstResource
			) {
				
				finishDetailPosterLoad(
				false
				);
				
				return false;
			}
			
			
			@Override
			public boolean onResourceReady(
			Drawable resource,
			Object model,
			com.bumptech.glide.request.target.Target<Drawable> target,
			com.bumptech.glide.load.DataSource dataSource,
			boolean isFirstResource
			) {
				
				finishDetailPosterLoad(
				true
				);
				
				return false;
			}
		}
		)
		.into(
		binding.detailPosterImage
		);
	}
	
	private void finishDetailPosterLoad(
	boolean success
	) {
		
		if (
		!isActivitySafe()
		) {
			
			return;
		}
		
		
		binding.detailPosterSkeleton
		.animate()
		.cancel();
		
		
		binding.detailPosterSkeleton
		.stopShimmer();
		
		
		if (!success) {
			
			binding.detailPosterImage
			.setImageDrawable(
			null
			);
			
			
			binding.detailPosterImage
			.setBackgroundColor(
			Color.parseColor(
			"#151515"
			)
			);
		}
		
		
		binding.detailPosterSkeleton
		.animate()
		.alpha(
		0f
		)
		.setDuration(
		130L
		)
		.withEndAction(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				binding != null
				) {
					
					binding.detailPosterSkeleton
					.stopShimmer();
					
					
					binding.detailPosterSkeleton
					.setVisibility(
					View.GONE
					);
					
					
					binding.detailPosterSkeleton
					.setAlpha(
					1f
					);
				}
			}
		}
		)
		.start();
	}
	
	private void loadBackdropImage(
	String backdropUrl,
	String posterUrl
	) {
		
		if (
		!isActivitySafe()
		) {
			
			return;
		}
		
		
		String imageUrl =
		backdropUrl;
		
		
		if (
		!tvDeviceLayout && (
		imageUrl == null ||
		imageUrl.trim().isEmpty())
		) {
			
			imageUrl =
			posterUrl;
		}
		
		
		final String cleanUrl =
		imageUrl != null
		? imageUrl.trim()
		: "";
		
		
		if (
		!cleanUrl.isEmpty() &&
		cleanUrl.equals(
		lastBackdropRequestUrl
		)
		) {
			
			return;
		}
		
		
		lastBackdropRequestUrl =
		cleanUrl;
		
		
		binding.detailBackdropImage
		.animate()
		.cancel();
		
		
		binding.detailBackdropSkeleton
		.animate()
		.cancel();
		
		
		binding.detailBackdropImage
		.setAlpha(
		0f
		);
		
		
		binding.detailBackdropImage
		.setVisibility(
		View.INVISIBLE
		);
		
		
		binding.detailBackdropSkeleton
		.setAlpha(
		1f
		);
		
		
		binding.detailBackdropSkeleton
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.detailBackdropSkeleton
		.startShimmer();
		
		
		if (
		cleanUrl.isEmpty()
		) {
			
			finishDetailBackdropLoad(
			false
			);
			
			return;
		}
		
		
		com.bumptech.glide.Glide
		.with(
		DetailsActivity.this
		)
		.load(
		cleanUrl
		)
		.centerCrop()
		.dontAnimate()
		.listener(
		new com.bumptech.glide.request.RequestListener<Drawable>() {
			
			@Override
			public boolean onLoadFailed(
			@Nullable com.bumptech.glide.load.engine.GlideException e,
			Object model,
			com.bumptech.glide.request.target.Target<Drawable> target,
			boolean isFirstResource
			) {
				
				finishDetailBackdropLoad(
				false
				);
				
				return false;
			}
			
			
			@Override
			public boolean onResourceReady(
			Drawable resource,
			Object model,
			com.bumptech.glide.request.target.Target<Drawable> target,
			com.bumptech.glide.load.DataSource dataSource,
			boolean isFirstResource
			) {
				
				finishDetailBackdropLoad(
				true
				);
				
				return false;
			}
		}
		)
		.into(
		binding.detailBackdropImage
		);
	}
	
	private void finishDetailBackdropLoad(
	boolean success
	) {
		if (!success && tvDeviceLayout && isActivitySafe()) {
			final ImageView art = binding.detailBackdropImage;
			art.post(new Runnable() {
				@Override
				public void run() {
					art.setImageDrawable(TvDetailsStyle.fallbackBackdrop());
					art.setVisibility(View.VISIBLE);
					art.setAlpha(1f);
					binding.detailBackdropSkeleton.setVisibility(View.GONE);
				}
			});
			return;
		}
		
		if (
		!isActivitySafe()
		) {
			
			return;
		}
		
		
		binding.detailBackdropSkeleton
		.animate()
		.cancel();
		
		
		binding.detailBackdropSkeleton
		.stopShimmer();
		
		
		binding.detailBackdropImage
		.setVisibility(
		View.VISIBLE
		);
		
		
		if (success) {
			
			binding.detailBackdropImage
			.setBackgroundColor(
			Color.TRANSPARENT
			);
			
			
			binding.detailBackdropImage
			.setAlpha(
			0f
			);
			
			
			binding.detailBackdropImage
			.animate()
			.alpha(
			1f
			)
			.setDuration(
			180L
			)
			.start();
			
		} else {
			
			binding.detailBackdropImage
			.setImageDrawable(
			null
			);
			
			
			binding.detailBackdropImage
			.setBackgroundColor(
			Color.BLACK
			);
			
			
			binding.detailBackdropImage
			.setAlpha(
			1f
			);
		}
		
		
		binding.detailBackdropSkeleton
		.setVisibility(
		View.GONE
		);
		
		
		binding.detailBackdropSkeleton
		.setAlpha(
		1f
		);

		/*
		 * A late Glide callback must not bring the old hero artwork
		 * back on top of the compact mobile header once trailer mode
		 * has become active.
		 */
		if (featuredTrailerAvailable && !tvDeviceLayout) {
			binding.detailBackdropImage.setVisibility(View.GONE);
			binding.detailBackdropSkeleton.setVisibility(View.GONE);
			binding.detailGradient.setVisibility(View.GONE);
		}
	}
	
	private void bindTrailers(ArrayList<TrailerVideo> trailers) {
		if (trailers == null || trailers.isEmpty()) {
			binding.trailerSection.setVisibility(View.GONE);
			return;
		}
		
		binding.trailerSection.setVisibility(View.VISIBLE);
		
		binding.trailerRecyclerView.setLayoutManager(
		new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
		);
		
		binding.trailerRecyclerView.setAdapter(new TrailerAdapter(trailers));
	}
	
	private boolean isActivitySafe() {
		if (isFinishing()) return false;
		
		if (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed()) {
			return false;
		}
		
		return binding != null;
	}
	
	private void appendDetailMeta(
	StringBuilder builder,
	String value
	) {
		
		if (!isUsableMetaValue(value)) {
			return;
		}
		
		if (builder.length() > 0) {
			builder.append(" • ");
		}
		
		builder.append(
		value.trim()
		);
	}
	
	
	private boolean isUsableMetaValue(
	String value
	) {
		
		if (value == null) {
			return false;
		}
		
		
		String cleaned =
		value.trim();
		
		
		if (cleaned.isEmpty()) {
			return false;
		}
		
		
		/*
* Protect against API/model values that
* contain the literal text "null".
*/	
		if (
		"null".equalsIgnoreCase(cleaned) ||
		"undefined".equalsIgnoreCase(cleaned) ||
		"-".equals(cleaned) ||
		"0m".equalsIgnoreCase(cleaned)
		) {
			return false;
		}
		
		
		return true;
		
	}
	
	
	public void _makeStatusBarTransparent() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			Window window = getWindow();
			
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
	
	
	private void setupTvDetailsIfAvailable() {
		View root = binding.getRoot();


		tvDeviceLayout =
		root.findViewById(
		R.id.detailBottomFade
		) != null;
		
		// Use a TV-only view, not a shared mobile ID.
		if (!tvDeviceLayout) {
			return;
		}
		
		detailTvViews = DetailTvBinder.bind(root);
		DetailTvBinder.configureFocus(detailTvViews);
		
		// Do not call applyArtwork here, because your existing
		// loadPosterImage/loadBackdropImage already handle both layouts.
		
	}
	
	
	public void _playList() {
	}
	
	private Movie getCurrentDetailsMovie() {
		int finalMediaId = mediaId;
		String finalMediaType = mediaType;
		String finalTitle = title;
		String finalOverview = overview;
		String finalPosterUrl = posterUrl;
		String finalBackdropUrl = backdropUrl;
		String finalReleaseDate = "";
		double finalRating = 0;
		
		if (currentDetails != null) {
			finalMediaId = currentDetails.id;
			finalMediaType = currentDetails.mediaType;
			finalTitle = currentDetails.title;
			finalOverview = currentDetails.overview;
			finalPosterUrl = currentDetails.posterUrl;
			finalBackdropUrl = currentDetails.backdropUrl;
			finalReleaseDate = currentDetails.releaseDate;
			finalRating = currentDetails.rating;
		}
		
		if (finalMediaType == null || finalMediaType.trim().isEmpty()) {
			finalMediaType = "movie";
		}
		
		if (finalTitle == null) finalTitle = "";
		if (finalOverview == null) finalOverview = "";
		if (finalPosterUrl == null) finalPosterUrl = "";
		if (finalBackdropUrl == null) finalBackdropUrl = "";
		if (finalReleaseDate == null) finalReleaseDate = "";
		
		return new Movie(
		finalMediaId,
		finalMediaType,
		finalTitle,
		finalOverview,
		finalPosterUrl,
		finalBackdropUrl,
		finalReleaseDate,
		finalRating
		);
	}
	
	private void toggleCurrentWatchlist() {
		if (watchlistRequestRunning) {
			Toast.makeText(this, "Please wait...", Toast.LENGTH_SHORT).show();
			return;
		}
		
		if (!StreamixSession.isLoggedIn(this)) {
			Toast.makeText(this, "Please login first", Toast.LENGTH_SHORT).show();
			
			Intent intent = new Intent(this, LoginActivity.class);
			startActivity(intent);
			return;
		}
		
		Movie movie = getCurrentDetailsMovie();
		
		watchlistRequestRunning = true;
		binding.detailSaveButton.setEnabled(false);
		binding.detailSaveButton.setAlpha(0.65f);
		
		accountApi.toggleWatchlist(movie, new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				watchlistRequestRunning = false;
				binding.detailSaveButton.setEnabled(true);
				binding.detailSaveButton.setAlpha(1f);
				
				boolean isAdded = result.optBoolean(
				"is_added",
				result.optBoolean("added", !isInWatchlist)
				);
				
				updateWatchlistIcon(isAdded);
				
				String message = result.optString("message", "");
				
				if (message.trim().isEmpty()) {
					message = isAdded ? "Added to watchlist" : "Removed from watchlist";
				}
				
				Toast.makeText(DetailsActivity.this, message, Toast.LENGTH_SHORT).show();
			}
			
			@Override
			public void onError(String error) {
				watchlistRequestRunning = false;
				binding.detailSaveButton.setEnabled(true);
				binding.detailSaveButton.setAlpha(1f);
				
				Toast.makeText(DetailsActivity.this, error, Toast.LENGTH_SHORT).show();
			}
		});
	}
	
	private void updateWatchlistIcon(boolean added) {
		isInWatchlist = added;
		
		if (binding == null || binding.imageview6 == null) {
			return;
		}
		
		if (added) {
			binding.imageview6.setImageResource(R.drawable.ic_bookmark);
			binding.detailSaveButton.setContentDescription("Remove from watchlist");
		} else {
			binding.imageview6.setImageResource(R.drawable.ic_bookmark_outline);
			binding.detailSaveButton.setContentDescription("Add to watchlist");
		}
	}
	
	private void checkCurrentWatchlistState() {
		if (accountApi == null) {
			return;
		}
		
		if (!StreamixSession.isLoggedIn(this)) {
			updateWatchlistIcon(false);
			return;
		}
		
		if (mediaId == 0) {
			updateWatchlistIcon(false);
			return;
		}
		
		accountApi.getWatchlist(new StreamixAccountApiClient.Callback<ArrayList<Movie>>() {
			@Override
			public void onSuccess(ArrayList<Movie> result) {
				boolean found = false;
				
				if (result != null) {
					for (Movie movie : result) {
						if (movie == null) {
							continue;
						}
						
						String itemMediaType = movie.getMediaType();
						
						if (itemMediaType == null || itemMediaType.trim().isEmpty()) {
							itemMediaType = "movie";
						}
						
						if (movie.getTmdbId() == mediaId && itemMediaType.equalsIgnoreCase(mediaType)) {
							found = true;
							break;
						}
					}
				}
				
				updateWatchlistIcon(found);
			}
			
			@Override
			public void onError(String error) {
				updateWatchlistIcon(false);
			}
		});
		
	}
	
	
	// ============================================================
	// LOCAL STREAMING PRELOAD
	// ============================================================
	
	private void resolveStreamingImdbIdentityForDetails() {
		String current = normalizeStreamingImdbId(streamingImdbId);

		if (!current.isEmpty()) {
			streamingImdbId = current;

			if (mediaId > 0) {
				TmdbImdbResolver.remember(
				this,
				mediaId,
				isCurrentMediaSeries() ? "tv" : "movie",
				current
				);
			}

			onStreamingImdbIdentityReady();
			return;
		}

		if (mediaId <= 0 || streamingImdbResolveInFlight) {
			return;
		}

		streamingImdbResolveInFlight = true;
		setSourceDiscoveryLoading(true);

		final int requestedTmdbId = mediaId;
		final String requestedMediaType =
		isCurrentMediaSeries() ? "tv" : "movie";

		TmdbImdbResolver.resolve(
		this,
		requestedTmdbId,
		requestedMediaType,
		new TmdbImdbResolver.Callback() {
			@Override
			public void onResolved(String imdbId) {
				streamingImdbResolveInFlight = false;

				if (!isActivitySafe()) {
					return;
				}

				/* Ignore a stale callback if this Activity is somehow rebound. */
				if (mediaId != requestedTmdbId) {
					return;
				}

				String clean = normalizeStreamingImdbId(imdbId);

				if (clean.isEmpty()) {
					onStreamingImdbIdentityError(
					"Streamix could not resolve the IMDb ID for this title."
					);
					return;
				}

				streamingImdbId = clean;
						onStreamingImdbIdentityReady();
			}

			@Override
			public void onError(String message) {
				streamingImdbResolveInFlight = false;

				if (!isActivitySafe()) {
					return;
				}

				if (mediaId != requestedTmdbId) {
					return;
				}

				onStreamingImdbIdentityError(message);
			}
		}
		);
	}

	private void onStreamingImdbIdentityReady() {
		if (normalizeStreamingImdbId(streamingImdbId).isEmpty()) {
			return;
		}

		if (isCurrentMediaSeries()) {
			/*
			 * The season/episode response may have arrived before IMDb
			 * resolution. Re-run target selection so TV can start discovery
			 * immediately once the identity becomes available.
			 */
			applySeriesPlaybackTargetIfReady();
		} else {
			startMoviePlaybackPreloadIfPossible();
		}
	}

	private void onStreamingImdbIdentityError(String message) {
		String cleanMessage = message != null ? message.trim() : "";

		if (cleanMessage.isEmpty()) {
			cleanMessage = "Unable to resolve this title for playback sources.";
		}


		/*
		 * Never leave the source card or Play button in a permanent shimmer.
		 * Play remains usable because the normal playback router can retry the
		 * same identity lookup when the user explicitly starts playback.
		 */
		setSourceDiscoveryLoading(false);

		if (playbackSourceStatusText != null) {
			playbackSourceStatusText.setText(
			tvDeviceLayout ? "Sources" : "Sources unavailable"
			);
		}

		if (playbackSourceMetaText != null) {
			playbackSourceMetaText.setText(
			tvDeviceLayout
			? "IMDb lookup failed • Retry"
			: cleanMessage
			);
		}

		updateSourceActionVisual("Retry", true);

		Log.w(
		STREAMING_PRELOAD_TAG,
		"IMDb identity resolution failed. tmdbId="
		+ mediaId
		+ " mediaType="
		+ mediaType
		+ " error="
		+ cleanMessage
		);
	}

	private String startMoviePlaybackPreloadIfPossible() {
		String imdbId = normalizeStreamingImdbId(streamingImdbId);
		
		if (imdbId.isEmpty()) {
			Log.d(STREAMING_PRELOAD_TAG, "Movie preload waiting for IMDb ID. tmdbId=" + mediaId);
			return "";
		}
		
		streamingImdbId = imdbId;
		
		sourcePickerMediaType = "movie";
		sourcePickerVideoId = imdbId;
		sourcePickerTitle = resolveStreamingTitle();
		sourcePickerSeason = 0;
		sourcePickerEpisode = 0;
		
		playbackPreloadKey = PlaybackPreloader.prepare(
		this,
		"movie",
		imdbId,
		resolveStreamingTitle(),
		0,
		0,
		new PlaybackPreloader.Callback() {
			@Override
			public void onState(PlaybackPreloader.State state) {
				handlePlaybackPreloadState(state);
			}
		}
		);
		
		return playbackPreloadKey;
	}
	
	private String startEpisodePlaybackPreloadIfPossible(Episode episode) {
		if (episode == null) {
			return "";
		}
		
		String imdbId = normalizeStreamingImdbId(streamingImdbId);
		
		if (imdbId.isEmpty()) {
			Log.d(
			STREAMING_PRELOAD_TAG,
			"Episode preload waiting for IMDb ID. tmdbId=" + mediaId
			+ " S" + episode.seasonNumber + "E" + episode.episodeNumber
			);
			return "";
		}
		
		if (episode.seasonNumber < 0 || episode.episodeNumber <= 0) {
			return "";
		}
		
		streamingImdbId = imdbId;
		String stremioVideoId = imdbId + ":" + episode.seasonNumber + ":" + episode.episodeNumber;
		
		sourcePickerMediaType = "series";
		sourcePickerVideoId = stremioVideoId;
		sourcePickerTitle = resolveStreamingTitle();
		sourcePickerSeason = episode.seasonNumber;
		sourcePickerEpisode = episode.episodeNumber;
		
		playbackPreloadKey = PlaybackPreloader.prepare(
		this,
		"series",
		stremioVideoId,
		resolveStreamingTitle(),
		episode.seasonNumber,
		episode.episodeNumber,
		new PlaybackPreloader.Callback() {
			@Override
			public void onState(PlaybackPreloader.State state) {
				handlePlaybackPreloadState(state);
			}
		}
		);
		
		return playbackPreloadKey;
	}
	
	private void handlePlaybackPreloadState(PlaybackPreloader.State state) {
		if (state == null) {
			return;
		}
		
		latestPlaybackPreloadState = state;
		updateSourcePickerUi(state);
		
		if (state.getMediaKey() != null && !state.getMediaKey().isEmpty()) {
			playbackPreloadKey = state.getMediaKey();
		}
		
		StringBuilder log = new StringBuilder();
		log.append("state=").append(state.getStatus());
		log.append(" sources=").append(state.getSourceCount());
		
		if (state.getRecommendedSource() != null) {
			log.append(" best=")
			.append(state.getRecommendedSource().getQualityLabel())
			.append(" ")
			.append(state.getRecommendedSource().getDisplayTitle());
		}
		
		if (state.getMessage() != null && !state.getMessage().isEmpty()) {
			log.append(" message=").append(state.getMessage());
		}
		
		Log.d(STREAMING_PRELOAD_TAG, log.toString());
	}
	
	private String resolveStreamingTitle() {
		if (
		currentDetails != null
		&& currentDetails.title != null
		&& !currentDetails.title.trim().isEmpty()
		) {
			return currentDetails.title.trim();
		}
		
		return title != null ? title.trim() : "";
	}
	
	private String extractStreamingImdbId(JSONObject object) {
		if (object == null) {
			return "";
		}
		
		String value = normalizeStreamingImdbId(
		object.optString("imdb_id", object.optString("imdbId", ""))
		);
		
		if (!value.isEmpty()) {
			return value;
		}
		
		JSONObject data = object.optJSONObject("data");
		if (data != null) {
			value = normalizeStreamingImdbId(
			data.optString("imdb_id", data.optString("imdbId", ""))
			);
			if (!value.isEmpty()) {
				return value;
			}
		}
		
		JSONObject externalIds = object.optJSONObject("external_ids");
		if (externalIds == null) {
			externalIds = object.optJSONObject("externalIds");
		}
		if (externalIds != null) {
			value = normalizeStreamingImdbId(
			externalIds.optString("imdb_id", externalIds.optString("imdbId", ""))
			);
		}
		
		return value;
	}
	
	private String normalizeStreamingImdbId(String value) {
		if (value == null) {
			return "";
		}
		
		String clean = value.trim().toLowerCase(Locale.US);
		if (!clean.matches("^tt\\d+$")) {
			return "";
		}
		
		return clean;
	}
	

	private void launchExternalPlayerWhenPrepared(
	String preloadKey,
	String displayTitle
	) {
		showExternalPreparationDialog(displayTitle);

		if (
		preloadKey == null
		|| preloadKey.trim().isEmpty()
		) {
			if (externalPreparationDialog != null) {
				externalPreparationDialog.showError(
				"Playback source is not ready yet."
				);
			}
			return;
		}

		pendingExternalPreloadKey = preloadKey.trim();
		pendingExternalDeadlineElapsed =
		SystemClock.elapsedRealtime() + 30000L;

		cancelPendingExternalPlayerPoll();

		if (
		tryOpenPreparedExternalPlayer(
			pendingExternalPreloadKey,
			displayTitle
			)
		) {
			return;
		}

		final String requestedTitle =
		displayTitle != null
		? displayTitle
		: resolveStreamingTitle();

		externalPlayerPollRunnable = new Runnable() {
			@Override
			public void run() {
				if (isFinishing() || isDestroyed()) {
					dismissExternalPreparationDialog();
					return;
				}

				PlaybackPreloader.State state =
				PlaybackPreloader.snapshot();

				if (externalPreparationDialog != null) {
					externalPreparationDialog.update(
					state,
					StreamixSettings.labelEngine(DetailsActivity.this),
					StreamixSettings.getTorrServerBaseUrl(DetailsActivity.this)
					);
				}

				if (
				tryOpenPreparedExternalPlayer(
					pendingExternalPreloadKey,
					requestedTitle
					)
				) {
					return;
				}

				if (
				state != null
				&& pendingExternalPreloadKey.equals(state.getMediaKey())
				&& PlaybackPreloader.State.STATUS_NO_ADDONS.equals(state.getStatus())
				) {
					cancelPendingExternalPlayerPoll();
					dismissExternalPreparationDialog();

					if (isAddonTransferTvDevice()) {
						showTvAddonTransfer(true);
					} else {
						AddonOnboardingActivity.open(DetailsActivity.this);
					}
					return;
				}

				if (
				state != null
				&& pendingExternalPreloadKey.equals(state.getMediaKey())
				&& (
					PlaybackPreloader.State.STATUS_ERROR.equals(state.getStatus())
					|| PlaybackPreloader.State.STATUS_NO_SOURCES.equals(state.getStatus())
					|| PlaybackPreloader.State.STATUS_CONNECTION_ERROR.equals(state.getStatus())
				)
				) {
					String message = state.getMessage();
					if (message == null || message.trim().isEmpty()) {
						message = "Unable to prepare this source.";
					}

					if (externalPreparationDialog != null) {
						externalPreparationDialog.showError(message);
					}
					cancelPendingExternalPlayerPoll();
					return;
				}

				if (
				SystemClock.elapsedRealtime()
				>= pendingExternalDeadlineElapsed
				) {
					if (externalPreparationDialog != null) {
						externalPreparationDialog.showError(
						"This source is taking too long. Choose another source."
						);
					}
					cancelPendingExternalPlayerPoll();
					return;
				}

				externalPlayerHandler.postDelayed(this, 120L);
			}
		};

		externalPlayerHandler.postDelayed(
		externalPlayerPollRunnable,
		80L
		);
	}


	private void showExternalPreparationDialog(
	String displayTitle
	) {
		dismissExternalPreparationDialog();

		externalPreparationDialog =
		new ExternalPlaybackPreparationDialog(
		this,
		new Runnable() {
			@Override
			public void run() {
				cancelPendingExternalPlayerPoll();
			}
		}
		);

		externalPreparationDialog.show(
		displayTitle != null ? displayTitle : resolveStreamingTitle(),
		isCurrentMediaSeries() ? sourcePickerSeason : 0,
		isCurrentMediaSeries() ? sourcePickerEpisode : 0
		);
	}


	private void dismissExternalPreparationDialog() {
		if (externalPreparationDialog != null) {
			externalPreparationDialog.dismiss();
			externalPreparationDialog = null;
		}
	}


	private boolean tryOpenPreparedExternalPlayer(
	String preloadKey,
	String displayTitle
	) {

		LocalTorrentPlaybackResolver.PlaybackResult result =
		PlaybackPreloader.claim(
		preloadKey
		);

		if (
		result == null
		|| result.getPlaybackUrl() == null
		|| result.getPlaybackUrl().trim().isEmpty()
		) {
			return false;
		}

		String url =
		result.getPlaybackUrl().trim();

		Intent viewIntent =
		new Intent(
		Intent.ACTION_VIEW
		);

		viewIntent.setDataAndType(
		Uri.parse(url),
		"video/*"
		);

		viewIntent.addFlags(
		Intent.FLAG_ACTIVITY_NEW_DOCUMENT
		);

		if (
		displayTitle != null
		&& !displayTitle.trim().isEmpty()
		) {
			viewIntent.putExtra(
			"title",
			displayTitle.trim()
			);

			viewIntent.putExtra(
			Intent.EXTRA_TITLE,
			displayTitle.trim()
			);
		}

		try {
			cancelPendingExternalPlayerPoll();
			
			if (externalPreparationDialog != null) {
				externalPreparationDialog.showReady(
				"Stream ready • opening player"
				);
			}

			externalPlaybackClaimOwned =
			true;

			Intent chooser =
			Intent.createChooser(
			viewIntent,
			"Play with"
			);

			startActivity(
			chooser
			);
			
			dismissExternalPreparationDialog();

			return true;

		} catch (Exception error) {
			externalPlaybackClaimOwned =
			false;

			PlaybackPreloader.releaseClaimedPlayback();

			Toast.makeText(
			this,
			"No external video player is available.",
			Toast.LENGTH_SHORT
			).show();

			return true;
		}
	}


	private void cancelPendingExternalPlayerPoll() {
		if (externalPlayerPollRunnable != null) {
			externalPlayerHandler.removeCallbacks(
			externalPlayerPollRunnable
			);
		}

		externalPlayerPollRunnable =
		null;
	}


	public void _openPlayer() {
	}
	
	private boolean isCurrentMediaSeries() {
		
		String type =
		mediaType;
		
		if (
		currentDetails != null &&
		currentDetails.mediaType != null &&
		!currentDetails.mediaType.trim().isEmpty()
		) {
			type =
			currentDetails.mediaType.trim();
		}
		
		return "tv".equalsIgnoreCase(
		type
		);
	}
	
	private void openPlayerActivity() {

		if (showTvAddonTransferIfNeeded(true)) {
			return;
		}
		
		/*
* TV SERIES:
*
* The main Play button starts the first episode
* of the currently selected season.
*
* Movies continue through the existing code below.
*/	
		if ("tv".equalsIgnoreCase(mediaType)) {
			
			if (selectedSeason == null) {
				
				Toast.makeText(
				this,
				"Choose a season first.",
				Toast.LENGTH_SHORT
				).show();
				
				return;
			}
			
			
			SeasonDetails seasonDetails =
			loadedSeasons.get(
			selectedSeason.seasonNumber
			);
			
			
			if (
			seasonDetails == null ||
			seasonDetails.episodes == null ||
			seasonDetails.episodes.isEmpty()
			) {
				
				Toast.makeText(
				this,
				seasonRequestRunning
				? "Episodes are still loading."
				: "No playable episodes are available for this season.",
				Toast.LENGTH_SHORT
				).show();
				
				return;
			}
			
			
			/*
			 * Main Play follows the same episode selected by the top source
			 * finder: most recent unfinished session, otherwise episode 1.
			 */
			Episode playbackTarget =
			chooseSeriesEpisodeForPlayback(
			seasonDetails.episodes,
			selectedSeason.seasonNumber
			);
			
			if (playbackTarget == null) {
				playbackTarget =
				seasonDetails.episodes.get(0);
			}
			
			openEpisodeInSmpv(
			playbackTarget
			);
			
			return;
		}
		
		String finalTitle = title;
		String finalReleaseDate = releaseDate;
		String finalReleaseYear = releaseYear;
		
		/*
* Prefer the full TMDb details after they have loaded.
*/	
		if (currentDetails != null) {
			if (currentDetails.title != null
			&& !currentDetails.title.trim().isEmpty()) {
				
				finalTitle = currentDetails.title.trim();
			}
			
			if (currentDetails.releaseDate != null
			&& !currentDetails.releaseDate.trim().isEmpty()) {
				
				finalReleaseDate =
				currentDetails.releaseDate.trim();
			}
		}
		
		if (finalTitle == null) {
			finalTitle = "";
		}
		
		if (finalReleaseDate == null) {
			finalReleaseDate = "";
		}
		
		if (finalReleaseYear == null
		|| finalReleaseYear.trim().isEmpty()) {
			
			finalReleaseYear =
			getYearFromDate(finalReleaseDate);
		}
		
		if (tryRouteMovieToRemoteTv(
		finalTitle,
		finalReleaseDate,
		finalReleaseYear
		)) {
			return;
		}

		String moviePreloadKey =
		startMoviePlaybackPreloadIfPossible();
		
		/*
		 * Do not open Streamix PlayerActivity just to show Android's external
		 * player chooser. The old route constructed Media3, loaded player UI,
		 * and waited in an internal buffering screen before the chooser appeared.
		 *
		 * With External Player selected, DetailsActivity waits only for the
		 * already-running preload to expose the resolved URL, then hands that URL
		 * straight to Android.
		 */
		if (
		StreamixSettings.PLAYER_EXTERNAL.equals(
			StreamixSettings.getDefaultPlayer(this)
		)
		) {
			launchExternalPlayerWhenPrepared(
			moviePreloadKey,
			finalTitle
			);
			return;
		}
		
		Intent playerIntent = new Intent(
		DetailsActivity.this,
		PlayerActivity.class
		);
		
		playerIntent.putExtra(
		"tmdb_id",
		mediaId
		);
		
		playerIntent.putExtra(
		"media_type",
		mediaType
		);
		
		playerIntent.putExtra(
		"title",
		finalTitle
		);
		
		playerIntent.putExtra(
		"release_date",
		finalReleaseDate
		);
		
		playerIntent.putExtra(
		"release_year",
		finalReleaseYear
		);
		
		playerIntent.putExtra(
		"poster_url",
		posterUrl
		);
		
		playerIntent.putExtra(
		"backdrop_url",
		backdropUrl
		);
		
		if (playFromStart) {
			playFromStart = false;
			playerIntent.putExtra("from_start", true);
		} else if (detailResumeSeconds > 0) {
			
			playerIntent.putExtra(
			"resume_seconds",
			detailResumeSeconds
			);
		}
		
		playerIntent.putExtra(
		"streamix_local_streaming",
		true
		);
		
		if (!streamingImdbId.isEmpty()) {
			playerIntent.putExtra(
			"imdb_id",
			streamingImdbId
			);
		}
		
		if (moviePreloadKey != null && !moviePreloadKey.isEmpty()) {
			playerIntent.putExtra(
			"streamix_preload_key",
			moviePreloadKey
			);
		}
		
		playbackLaunchRequested = true;
		
		startActivity(playerIntent);
	}
	
	private boolean tryRouteMovieToRemoteTv(
	String finalTitle,
	String finalReleaseDate,
	String finalReleaseYear
	) {
		if (!StreamixRemoteManager.isPlayOnTvEnabled(this)) {
			return false;
		}

		StreamixMediaRouter.Request request =
		new StreamixMediaRouter.Request();
		request.tmdbId = mediaId;
		request.mediaType = mediaType;
		request.title = finalTitle;
		request.posterUrl = posterUrl;
		request.backdropUrl = backdropUrl;
		request.releaseDate = finalReleaseDate;
		request.releaseYear = finalReleaseYear;
		request.resumeSeconds = Math.max(0, detailResumeSeconds);
		request.imdbId = streamingImdbId;
		return StreamixMediaRouter.routeToRemoteTvIfEnabled(this, request);
	}

	private boolean tryRouteEpisodeToRemoteTv(
	Episode episode,
	String showTitle,
	String showReleaseDate,
	String showReleaseYear,
	String finalPosterUrl,
	String finalBackdropUrl
	) {
		if (
		episode == null
		|| !StreamixRemoteManager.isPlayOnTvEnabled(this)
		) {
			return false;
		}

		StreamixMediaRouter.Request request =
		new StreamixMediaRouter.Request();
		request.tmdbId = mediaId;
		request.mediaType = "tv";
		request.title = showTitle;
		request.showTitle = showTitle;
		request.posterUrl = finalPosterUrl;
		request.backdropUrl = finalBackdropUrl;
		request.releaseDate = showReleaseDate;
		request.releaseYear = showReleaseYear;
		request.seasonNumber = episode.seasonNumber;
		request.episodeNumber = episode.episodeNumber;
		request.episodeTmdbId = episode.id;
		request.episodeTitle = episode.name != null ? episode.name : "";
		request.stillUrl = episode.stillUrl != null ? episode.stillUrl : "";
		request.resumeSeconds = episodeResumeSeconds(episode);
		request.imdbId = streamingImdbId;
		return StreamixMediaRouter.routeToRemoteTvIfEnabled(this, request);
	}

	private int episodeResumeSeconds(Episode episode) {
		if (
		episode != null
		&& episode.seasonNumber == seriesPlaybackTargetSeason
		&& episode.episodeNumber == seriesPlaybackTargetEpisode
		) {
			return Math.max(0, seriesPlaybackTargetResumeSeconds);
		}
		return 0;
	}

	private void handleRemoteTvCommand(String command) {
		if (command == null) {
			return;
		}
		if (StreamixRemoteProtocol.COMMAND_BACK.equals(command)) {
			handleDetailsBackAction();
			return;
		}
		if (StreamixRemoteProtocol.COMMAND_HOME.equals(command)) {
			Intent homeIntent = new Intent(this, MainActivity.class);
			homeIntent.addFlags(
			Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP
			);
			startActivity(homeIntent);
			return;
		}
		StreamixRemoteManager.dispatchNavigationKey(this, command);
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

	private String getYearFromDate(String date) {
		if (date == null) {
			return "";
		}
		
		String value = date.trim();
		
		if (value.length() >= 4) {
			String year = value.substring(0, 4);
			
			if (year.matches("\\d{4}")) {
				return year;
			}
		}
		
		return "";
		
	}
	
	
	public void _tvSeriesEngine() {
	}
	private void initializeSeasonUi() {
		
		tvDeviceLayout =
		binding.getRoot()
		.findViewById(
		R.id.detailBottomFade
		) != null;
		
		binding.seasonSection
		.setVisibility(
		View.GONE
		);
		
		LinearLayoutManager layoutManager =
		new LinearLayoutManager(
		this,
		tvDeviceLayout
		? LinearLayoutManager.HORIZONTAL
		: LinearLayoutManager.VERTICAL,
		false
		);
		
		binding.episodeRecyclerView
		.setLayoutManager(
		layoutManager
		);
		
		binding.episodeRecyclerView
		.setNestedScrollingEnabled(
		false
		);
		
		binding.episodeRecyclerView
		.setItemAnimator(
		null
		);
		
		episodeAdapter =
		new EpisodeAdapter(
		tvDeviceLayout,
		new EpisodeAdapter.OnEpisodeActionListener() {
			
			@Override
			public void onEpisodeClick(
			Episode episode
			) {
				onEpisodeSelected(
				episode
				);
			}
			
			@Override
			public void onEpisodeDownloadClick(
			Episode episode
			) {
				DetailsActivity.this
				.openEpisodeDownloadPage(
				episode
				);
			}
		}
		);
		
		binding.episodeRecyclerView
		.setAdapter(
		episodeAdapter
		);
		
		binding.seasonSelector
		.setOnClickListener(
		new View.OnClickListener() {
			
			@Override
			public void onClick(
			View view
			) {
				showSeasonDropdown();
			}
		}
		);
	}
	
	private void openEpisodeDownloadPage(Episode episode) {
		
		if (episode == null) {
			return;
		}
		
		if (!StreamixSession.isLoggedIn(this)) {
			
			Toast.makeText(
			this,
			"Please sign in to download.",
			Toast.LENGTH_SHORT
			).show();
			
			startActivity(
			new Intent(
			DetailsActivity.this,
			LoginActivity.class
			)
			);
			
			return;
		}
		
		Intent intent =
		new Intent(
		DetailsActivity.this,
		DownloadActivity.class
		);
		
		// This tells DownloadActivity this is
		// an individual TV episode download.
		intent.putExtra(
		"download_kind",
		"episode"
		);
		
		intent.putExtra(
		"media_type",
		"tv"
		);
		
		// Parent TV show's TMDB ID.
		intent.putExtra(
		"tmdb_id",
		mediaId
		);
		
		intent.putExtra(
		"title",
		title != null
		? title
		: ""
		);
		
		intent.putExtra(
		"show_title",
		title != null
		? title
		: ""
		);
		
		intent.putExtra(
		"poster_url",
		posterUrl != null
		? posterUrl
		: ""
		);
		
		intent.putExtra(
		"backdrop_url",
		backdropUrl != null
		? backdropUrl
		: ""
		);
		
		// Exact episode identity.
		intent.putExtra(
		"season_number",
		episode.seasonNumber
		);
		
		intent.putExtra(
		"episode_number",
		episode.episodeNumber
		);
		
		intent.putExtra(
		"episode_tmdb_id",
		episode.id
		);
		
		intent.putExtra(
		"episode_title",
		episode.name != null
		? episode.name
		: ""
		);
		
		intent.putExtra(
		"episode_air_date",
		episode.airDate != null
		? episode.airDate
		: ""
		);
		
		intent.putExtra(
		"still_url",
		episode.stillUrl != null
		? episode.stillUrl
		: ""
		);
		
		intent.putExtra(
		"episode_still_url",
		episode.stillUrl != null
		? episode.stillUrl
		: ""
		);
		
		String downloadImdbId =
		normalizeStreamingImdbId(
		streamingImdbId
		);
		
		if (!downloadImdbId.isEmpty()) {
			intent.putExtra(
			"imdb_id",
			downloadImdbId
			);
		}
		
		startActivity(intent);
	}
	
	
	private void bindTvSeriesData(
	MediaDetails details
	) {
		
		boolean isTv =
		details != null &&
		details.mediaType != null &&
		"tv".equalsIgnoreCase(
		details.mediaType
		);
		
		if (!isTv) {
			
			availableSeasons.clear();
			loadedSeasons.clear();
			selectedSeason = null;
			
			seasonLoadGeneration++;
			
			binding.seasonSection
			.setVisibility(
			View.GONE
			);
			
			
			if (episodeAdapter != null) {
				episodeAdapter.submitEpisodes(
				new ArrayList<Episode>()
				);
			}
			
			return;
		}
		
		availableSeasons.clear();
		
		if (details.seasons != null) {
			
			for (
			Season season
			: details.seasons
			) {
				
				if (season != null) {
					availableSeasons.add(
					season
					);
				}
			}
		}
		
		if (availableSeasons.isEmpty()) {
			
			binding.seasonSection
			.setVisibility(
			View.GONE
			);
			
			return;
		}
		
		binding.seasonSection
		.setVisibility(
		View.VISIBLE
		);
		
		if (pendingEpisodeDownloadScroll) {
			
			binding.seasonSection.post(
			new Runnable() {
				
				@Override
				public void run() {
					
					if (
					isActivitySafe()
					) {
						
						performEpisodeDownloadScroll();
					}
				}
			}
			);
		}
		
		Season defaultSeason = null;
		
		if (
		seriesProgressLookupFinished
		&& !seriesUserSelectedSeason
		&& seriesPlaybackTargetSeason >= 0
		) {
			defaultSeason =
			findSeasonByNumber(
			seriesPlaybackTargetSeason
			);
		}
		
		if (defaultSeason == null) {
			defaultSeason =
			findDefaultSeason(
			availableSeasons
			);
		}
		
		if (defaultSeason != null) {
			selectSeason(
			defaultSeason
			);
		}
	}
	
	
	private Season findDefaultSeason(
	ArrayList<Season> seasons
	) {
		
		if (
		seasons == null ||
		seasons.isEmpty()
		) {
			return null;
		}
		
		// Prefer a real numbered season over Season 0 / Specials.
		for (
		Season season
		: seasons
		) {
			
			if (
			season != null &&
			season.seasonNumber > 0 &&
			season.episodeCount > 0
			) {
				return season;
			}
		}
		
		for (
		Season season
		: seasons
		) {
			
			if (
			season != null &&
			season.seasonNumber > 0
			) {
				return season;
			}
		}
		
		for (
		Season season
		: seasons
		) {
			
			if (
			season != null &&
			season.episodeCount > 0
			) {
				return season;
			}
		}
		
		return seasons.get(0);
	}
	
	
	
	
	
	private void selectSeason(
	Season season
	) {
		
		if (
		season == null ||
		tmdbApi == null
		) {
			return;
		}
		
		selectedSeason =
		season;
		
		updateSeasonSelectorLabel(
		season
		);
		
		SeasonDetails memoryCached =
		loadedSeasons.get(
		season.seasonNumber
		);
		
		if (memoryCached != null) {
			
			bindSeasonDetails(
			memoryCached
			);
			
			return;
		}
		
		loadSeason(
		season
		);
	}
	
	
	private void loadSeason(
	final Season season
	) {
		
		final int generation =
		++seasonLoadGeneration;
		
		seasonRequestRunning =
		true;
		
		setSeasonLoading(
		true,
		season
		);
		
		tmdbApi.getTvSeason(
		mediaId,
		season.seasonNumber,
		new TmdbApiClient.Callback<SeasonDetails>() {
			
			@Override
			public void onSuccess(
			SeasonDetails result
			) {
				
				if (!isActivitySafe()) {
					return;
				}
				
				if (
				generation !=
				seasonLoadGeneration
				) {
					return;
				}
				
				seasonRequestRunning =
				false;
				
				setSeasonLoading(
				false,
				season
				);
				
				if (result == null) {
					
					showSeasonError(
					"Unable to load this season."
					);
					
					return;
				}
				
				loadedSeasons.put(
				season.seasonNumber,
				result
				);
				
				bindSeasonDetails(
				result
				);
			}
			
			@Override
			public void onError(
			String error
			) {
				
				if (!isActivitySafe()) {
					return;
				}
				
				if (
				generation !=
				seasonLoadGeneration
				) {
					return;
				}
				
				seasonRequestRunning =
				false;
				
				setSeasonLoading(
				false,
				season
				);
				
				showSeasonError(
				error
				);
			}
		}
		);
	}
	
	
	private void bindSeasonDetails(
	SeasonDetails details
	) {
		
		if (
		details == null ||
		episodeAdapter == null
		) {
			return;
		}
		
		ArrayList<Episode> episodes =
		details.episodes != null
		? details.episodes
		: new ArrayList<Episode>();
		
		episodeAdapter.submitEpisodes(
		episodes
		);
		
		binding.episodeRecyclerView
		.setVisibility(
		episodes.isEmpty()
		? View.GONE
		: View.VISIBLE
		);
		
		if (!episodes.isEmpty()) {
			binding.episodeRecyclerView
			.scrollToPosition(
			0
			);
		}
		
		if (
		selectedSeason != null &&
		details.seasonNumber ==
		selectedSeason.seasonNumber
		) {
			
			if (
			details.episodeCount > 0
			) {
				selectedSeason.episodeCount =
				details.episodeCount;
			}
			
			if (
			details.name != null &&
			!details.name.trim().isEmpty()
			) {
				selectedSeason.name =
				details.name;
			}
			
			updateSeasonSelectorLabel(
			selectedSeason
			);
			
			if (
			!episodes.isEmpty()
			&& (
			seriesProgressLookupFinished
			|| seriesUserSelectedSeason
			)
			) {
				Episode targetEpisode =
				chooseSeriesEpisodeForPlayback(
				episodes,
				details.seasonNumber
				);
				
				if (targetEpisode != null) {
					startEpisodePlaybackPreloadIfPossible(
					targetEpisode
					);
				}
			}
		}
	}
	
	
	private void setSeasonLoading(
	boolean loading,
	Season season
	) {
		
		binding.seasonSelector
		.setEnabled(
		!loading
		);
		
		binding.seasonSelector
		.setAlpha(
		loading
		? 0.72f
		: 1f
		);
		
		binding.episodeRecyclerView
		.setAlpha(
		loading
		? 0.35f
		: 1f
		);
		
		if (
		loading &&
		season != null
		) {
			
			binding.seasonSelectorText
			.setText(
			season.getDisplayTitle() +
			"  •  Loading…"
			);
			
		} else if (
		season != null
		) {
			
			updateSeasonSelectorLabel(
			season
			);
		}
	}
	
	
	private void updateSeasonSelectorLabel(
	Season season
	) {
		
		if (season == null) {
			return;
		}
		
		binding.seasonSelectorText
		.setText(
		buildSeasonLabel(
		season
		)
		);
	}
	
	
	private String buildSeasonLabel(
	Season season
	) {
		
		if (season == null) {
			return "Season";
		}
		
		String title =
		season.getDisplayTitle();
		
		if (
		season.episodeCount > 0
		) {
			
			return title +
			" (" +
			season.episodeCount +
			" EP)";
		}
		
		return title;
	}
	
	
	private void showSeasonError(
	String error
	) {
		
		String message =
		error;
		
		if (
		message == null ||
		message.trim().isEmpty()
		) {
			message =
			"Unable to load episodes.";
		}
		
		Toast.makeText(
		DetailsActivity.this,
		message,
		Toast.LENGTH_SHORT
		).show();
	}
	
	
	private void onEpisodeSelected(
	Episode episode
	) {
		
		if (episode == null) {
			return;
		}
		
		/*
     * An episode card was clicked.
     * Pass that exact episode to SmpvActivity.
     */
		openEpisodeInSmpv(
		episode
		);
	}
	
	
	/*
 * Opens one exact TV episode in the MPV player.
 *
 * IMPORTANT:
 * tmdb_id remains the TV SHOW TMDb ID.
 *
 * episode_tmdb_id is the TMDb ID of the
 * individual episode.
 */
	private void openEpisodeInSmpv(
	Episode episode
	) {
		
		if (episode == null) {
			return;
		}
		
		
		String showTitle =
		title;
		
		String showReleaseDate =
		releaseDate;
		
		String showReleaseYear =
		releaseYear;
		
		String finalPosterUrl =
		posterUrl;
		
		String finalBackdropUrl =
		backdropUrl;
		
		
		/*
     * Prefer the full details response if it
     * has already finished loading.
     */
		if (currentDetails != null) {
			
			if (
			currentDetails.title != null &&
			!currentDetails.title.trim().isEmpty()
			) {
				
				showTitle =
				currentDetails.title.trim();
			}
			
			
			if (
			currentDetails.releaseDate != null &&
			!currentDetails.releaseDate.trim().isEmpty()
			) {
				
				showReleaseDate =
				currentDetails.releaseDate.trim();
			}
			
			
			if (
			currentDetails.posterUrl != null &&
			!currentDetails.posterUrl.trim().isEmpty()
			) {
				
				finalPosterUrl =
				currentDetails.posterUrl.trim();
			}
			
			
			if (
			currentDetails.backdropUrl != null &&
			!currentDetails.backdropUrl.trim().isEmpty()
			) {
				
				finalBackdropUrl =
				currentDetails.backdropUrl.trim();
			}
		}
		
		
		if (showTitle == null) {
			showTitle = "";
		}
		
		
		if (showReleaseDate == null) {
			showReleaseDate = "";
		}
		
		
		if (
		showReleaseYear == null ||
		showReleaseYear.trim().isEmpty()
		) {
			
			showReleaseYear =
			getYearFromDate(
			showReleaseDate
			);
		}
		
		
		if (finalPosterUrl == null) {
			finalPosterUrl = "";
		}
		
		
		if (finalBackdropUrl == null) {
			finalBackdropUrl = "";
		}
		
		
		/*
     * Current season name, for example:
     *
     * Season 1
     * Specials
     */
		String seasonName = "";
		
		
		if (
		selectedSeason != null &&
		selectedSeason.seasonNumber ==
		episode.seasonNumber
		) {
			
			seasonName =
			selectedSeason.name != null
			? selectedSeason.name
			: "";
		}
		
		
		if (tryRouteEpisodeToRemoteTv(
		episode,
		showTitle,
		showReleaseDate,
		showReleaseYear,
		finalPosterUrl,
		finalBackdropUrl
		)) {
			return;
		}

		String episodePreloadKey =
		startEpisodePlaybackPreloadIfPossible(
		episode
		);
		
		if (
		StreamixSettings.PLAYER_EXTERNAL.equals(
			StreamixSettings.getDefaultPlayer(this)
		)
		) {
			String externalTitle =
			showTitle;
			
			if (
			episode.name != null
			&& !episode.name.trim().isEmpty()
			) {
				externalTitle =
				showTitle
				+ " • S"
				+ episode.seasonNumber
				+ " E"
				+ episode.episodeNumber
				+ " • "
				+ episode.name.trim();
			}
			
			launchExternalPlayerWhenPrepared(
			episodePreloadKey,
			externalTitle
			);
			return;
		}
		
		Intent playerIntent =
		new Intent(
		DetailsActivity.this,
		PlayerActivity.class
		);
		
		
		// ========================================================
		// TV SHOW
		// ========================================================
		
		playerIntent.putExtra(
		"tmdb_id",
		mediaId
		);
		
		playerIntent.putExtra(
		"media_type",
		"tv"
		);
		
		playerIntent.putExtra(
		"title",
		showTitle
		);
		
		
		// ========================================================
		// SHOW METADATA
		// ========================================================
		
		playerIntent.putExtra(
		"release_date",
		showReleaseDate
		);
		
		playerIntent.putExtra(
		"release_year",
		showReleaseYear
		);
		
		playerIntent.putExtra(
		"poster_url",
		finalPosterUrl
		);
		
		playerIntent.putExtra(
		"backdrop_url",
		finalBackdropUrl
		);
		
		
		// ========================================================
		// EXACT SEASON
		// ========================================================
		
		playerIntent.putExtra(
		"season_number",
		episode.seasonNumber
		);
		
		playerIntent.putExtra(
		"season_name",
		seasonName
		);
		
		
		// ========================================================
		// EXACT EPISODE
		// ========================================================
		
		playerIntent.putExtra(
		"episode_number",
		episode.episodeNumber
		);
		
		playerIntent.putExtra(
		"episode_tmdb_id",
		episode.id
		);
		
		playerIntent.putExtra(
		"episode_title",
		episode.name != null
		? episode.name
		: ""
		);
		
		playerIntent.putExtra(
		"episode_air_date",
		episode.airDate != null
		? episode.airDate
		: ""
		);
		
		playerIntent.putExtra(
		"episode_still_url",
		episode.stillUrl != null
		? episode.stillUrl
		: ""
		);
		
		
		playerIntent.putExtra(
		"streamix_local_streaming",
		true
		);
		
		if (!streamingImdbId.isEmpty()) {
			playerIntent.putExtra(
			"imdb_id",
			streamingImdbId
			);
		}
		
		if (episodePreloadKey != null && !episodePreloadKey.isEmpty()) {
			playerIntent.putExtra(
			"streamix_preload_key",
			episodePreloadKey
			);
		}
		
		playbackLaunchRequested = true;
		
		startActivity(
		playerIntent
		);
	}
	
	
	private void empty1() {
	}
	private void emTitle() {
	}
	
	
	public void _nativeColor(final String _s, final String _n) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) { // API 21+
			Window window = getWindow();
			
			// Required flag to allow drawing custom backgrounds for system bars
			window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
			
			// Set a specific hex color (e.g., White)
			window.setNavigationBarColor(Color.BLACK); 
			
			// OR use a color resource from res/values/colors.xml
			// window.setNavigationBarColor(ContextCompat.getColor(this, R.color.your_custom_color));
		}
	}
	
	
	public void _prepareDetailLoadingSta() {
	}
	private void prepareDetailLoadingState() {
		
		detailDataLoading =
		true;
		
		
		binding.detailMeta
		.setVisibility(
		View.GONE
		);

		if (detailRichMetaScroll != null) {
			detailRichMetaScroll.setVisibility(View.GONE);
		}
		
		
		binding.detailBadgeRow
		.setVisibility(
		View.GONE
		);
		
		
		binding.detailMetaSkeletonRow
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.detailSectionsSkeleton
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.detailSectionsSkeleton
		.setAlpha(
		1f
		);
		
		
		/*
	 * API-driven sections stay hidden until the
	 * details response decides which ones exist.
	 */
		binding.trailerSection
		.setVisibility(
		View.GONE
		);
		
		
		binding.castTitle
		.setVisibility(
		View.GONE
		);
		
		
		binding.castRecyclerView
		.setVisibility(
		View.GONE
		);
		
		
		binding.recommendationTitle
		.setVisibility(
		View.GONE
		);
		
		
		binding.recommendationRecyclerView
		.setVisibility(
		View.GONE
		);
	}
	
	private void finishDetailDataLoading() {
		
		if (
		binding == null
		) {
			
			return;
		}
		
		
		detailDataLoading =
		false;
		
		
		// ========================================================
		// META SKELETON
		// ========================================================
		
		binding.detailMetaSkeletonRow
		.animate()
		.cancel();
		
		
		binding.detailMetaSkeletonRow
		.setVisibility(
		View.GONE
		);
		
		
		// ========================================================
		// LOWER CONTENT SKELETON
		// ========================================================
		
		binding.detailSectionsSkeleton
		.animate()
		.cancel();
		
		
		binding.detailSectionsSkeleton
		.animate()
		.alpha(
		0f
		)
		.setDuration(
		170L
		)
		.withEndAction(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				binding != null &&
				!detailDataLoading
				) {
					
					binding.detailSectionsSkeleton
					.setVisibility(
					View.GONE
					);
					
					
					binding.detailSectionsSkeleton
					.setAlpha(
					1f
					);
				}
			}
		}
		)
		.start();
		
	}
	
	
	public void _SeasonPopupWind() {
	}
	// ============================================================================
	// CLEAN SEASON DROPDOWN — drop-in replacement
	//
	// Replace these 5 existing methods in your Activity with the versions below:
	//   - showSeasonDropdown()
	//   - closeSeasonDropdownAnimated()
	//   - createSeasonPopupBackground()
	//   - createSeasonDropdownRowBackground()   <- signature changed (no "selected" param)
	//   - createSeasonIndicatorBackground()     <- signature changed (no "focused" param)
	//   - createSeasonEpisodeChipBackground()   <- signature changed (no "selected" param)
	//
	// Also ADD the new inner class at the bottom (SeasonCheckView) as a private
	// inner class of the Activity, near your other helper methods.
	//
	// NEW IMPORTS NEEDED (add to the top of the file if not already present):
	//   import android.graphics.Paint;
	//   import android.graphics.Path;
	//   import android.graphics.Canvas;
	//   import android.content.res.ColorStateList;
	//   import android.graphics.drawable.RippleDrawable;
	//   import android.content.Context;
	//
	// detailDp(), tvDeviceLayout, availableSeasons, selectedSeason, Season,
	// seasonPopupWindow, seasonPopupContentView, seasonPopupClosing,
	// seasonRequestRunning, binding, selectSeason() are all unchanged — this
	// only touches how the popup is built and styled.
	// ============================================================================
	
	
	// ============================================================================
	// SCROLL-FIX PATCH
	//
	// This replaces ONLY showSeasonDropdown() from the previous file.
	// Everything else (closeSeasonDropdownAnimated, the createSeason*Background
	// methods, detailDp, SeasonCheckView) stays exactly as-is — do not touch them.
	//
	// WHAT CHANGED AND WHY:
	//   The rounded-corner background was set on `popupPanel`, which is the
	//   view that actually scrolls (it's taller than the visible popup and
	//   moves inside the ScrollView). So the rounded corners were physically
	//   part of the scrolling content, and only appeared when you scrolled all
	//   the way to the true start/end of the list.
	//
	//   Fix: a new `outerFrame` (FrameLayout) now holds the rounded background
	//   and is set to clip its children to that rounded shape. The ScrollView
	//   lives INSIDE outerFrame, so rows scroll underneath a rounded mask that
	//   never moves. `outerFrame` is now also what gets animated open/closed
	//   (previously that was popupPanel), so the whole-card unfold animation
	//   still looks the same.
	//
	// NEW IMPORT NEEDED (add if not already present):
	//   import android.widget.FrameLayout;
	// ============================================================================
	
	
	private void showSeasonDropdown() {
		
		// ========================================================
		// BASIC VALIDATION
		// ========================================================
		
		if (availableSeasons == null || availableSeasons.isEmpty() || seasonRequestRunning) {
			return;
		}
		
		// ========================================================
		// IF ALREADY OPEN -> CLOSE IT
		// ========================================================
		
		if (seasonPopupWindow != null && seasonPopupWindow.isShowing()) {
			closeSeasonDropdownAnimated(null);
			return;
		}
		
		// ========================================================
		// SCROLLING CONTENT (rows live in here — no background of its own)
		// ========================================================
		
		final LinearLayout popupPanel = new LinearLayout(this);
		popupPanel.setOrientation(LinearLayout.VERTICAL);
		popupPanel.setPadding(detailDp(10), detailDp(10), detailDp(10), detailDp(10));
		// NOTE: intentionally no background here — see outerFrame below.
		
		ScrollView scrollView = new ScrollView(this);
		scrollView.setFillViewport(false);
		scrollView.setVerticalScrollBarEnabled(false);
		scrollView.setOverScrollMode(View.OVER_SCROLL_NEVER);
		scrollView.addView(
		popupPanel,
		new ScrollView.LayoutParams(
		ViewGroup.LayoutParams.MATCH_PARENT,
		ViewGroup.LayoutParams.WRAP_CONTENT
		)
		);
		
		// ========================================================
		// OUTER FRAME — fixed size, rounded, clips its content.
		// This is the piece that stays visually still while rows scroll
		// underneath it, and it's what we animate open/closed.
		// ========================================================
		
		final FrameLayout outerFrame = new FrameLayout(this);
		outerFrame.setBackground(createSeasonPopupBackground());
		
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			outerFrame.setClipToOutline(true);
		}
		
		outerFrame.addView(
		scrollView,
		new FrameLayout.LayoutParams(
		ViewGroup.LayoutParams.MATCH_PARENT,
		ViewGroup.LayoutParams.MATCH_PARENT
		)
		);
		
		seasonPopupContentView = outerFrame;
		
		// ========================================================
		// POPUP SIZE
		// ========================================================
		
		int anchorWidth = binding.seasonSelector.getWidth();
		int minimumWidth = detailDp(tvDeviceLayout ? 340 : 250);
		int screenWidth = getResources().getDisplayMetrics().widthPixels;
		int sideSpace = detailDp(tvDeviceLayout ? 100 : 32);
		int maximumWidth = screenWidth - sideSpace;
		int popupWidth = Math.min(Math.max(anchorWidth, minimumWidth), maximumWidth);
		
		int rowHeight = detailDp(tvDeviceLayout ? 58 : 50);
		int visibleRows = Math.min(availableSeasons.size(), tvDeviceLayout ? 7 : 6);
		int popupHeight = (rowHeight * visibleRows) + detailDp(20);
		
		// ========================================================
		// POPUP WINDOW — now hosts outerFrame, not scrollView directly
		// ========================================================
		
		seasonPopupWindow = new PopupWindow(outerFrame, popupWidth, popupHeight, true);
		
		seasonPopupWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
		seasonPopupWindow.setFocusable(true);
		seasonPopupWindow.setOutsideTouchable(true);
		seasonPopupWindow.setClippingEnabled(true);
		
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			seasonPopupWindow.setElevation(detailDp(18));
		}
		
		// ========================================================
		// INTERCEPT OUTSIDE TOUCH FOR CLEAN CLOSE
		// ========================================================
		
		seasonPopupWindow.setTouchInterceptor(new View.OnTouchListener() {
			@Override
			public boolean onTouch(View view, MotionEvent event) {
				if (event.getAction() == MotionEvent.ACTION_OUTSIDE) {
					closeSeasonDropdownAnimated(null);
					return true;
				}
				return false;
			}
		});
		
		// ========================================================
		// CREATE SEASON ROWS  (unchanged from before)
		// ========================================================
		
		View firstFocusView = null;
		View selectedFocusView = null;
		
		final int indicatorSize = detailDp(tvDeviceLayout ? 23 : 21);
		
		for (int i = 0; i < availableSeasons.size(); i++) {
			
			final Season season = availableSeasons.get(i);
			if (season == null) continue;
			
			final boolean selected =
			selectedSeason != null && selectedSeason.seasonNumber == season.seasonNumber;
			
			final LinearLayout row = new LinearLayout(this);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(Gravity.CENTER_VERTICAL);
			row.setPadding(detailDp(12), detailDp(4), detailDp(10), detailDp(4));
			row.setClickable(true);
			row.setFocusable(true);
			row.setFocusableInTouchMode(false);
			row.setBackground(createSeasonDropdownRowBackground(false));
			
			LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT, rowHeight);
			
			if (i > 0) {
				rowParams.topMargin = detailDp(2);
			}
			
			popupPanel.addView(row, rowParams);
			
			final SeasonCheckView indicator = new SeasonCheckView(this);
			indicator.setChecked(selected);
			indicator.setBackground(createSeasonIndicatorBackground(selected));
			
			LinearLayout.LayoutParams indicatorParams =
			new LinearLayout.LayoutParams(indicatorSize, indicatorSize);
			indicatorParams.rightMargin = detailDp(12);
			
			row.addView(indicator, indicatorParams);
			
			TextView seasonTitle = new TextView(this);
			seasonTitle.setText(season.getDisplayTitle());
			seasonTitle.setTextColor(
			selected ? Color.parseColor("#D5EA32") : Color.parseColor("#F2F2F2")
			);
			seasonTitle.setTextSize(tvDeviceLayout ? 16f : 14.5f);
			seasonTitle.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
			seasonTitle.setSingleLine(true);
			seasonTitle.setEllipsize(TextUtils.TruncateAt.END);
			
			LinearLayout.LayoutParams titleParams =
			new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
			titleParams.rightMargin = detailDp(10);
			
			row.addView(seasonTitle, titleParams);
			
			TextView episodeChip = new TextView(this);
			
			episodeChip.setText(
			season.episodeCount > 0 ? (season.episodeCount + " EP") : "SEASON"
			);
			
			episodeChip.setGravity(Gravity.CENTER);
			episodeChip.setTextSize(tvDeviceLayout ? 11.5f : 10f);
			episodeChip.setTextColor(
			selected ? Color.parseColor("#D5EA32") : Color.parseColor("#B0B0B0")
			);
			episodeChip.setTypeface(Typeface.DEFAULT_BOLD);
			episodeChip.setPadding(detailDp(9), 0, detailDp(9), 0);
			episodeChip.setBackground(createSeasonEpisodeChipBackground());
			
			LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.WRAP_CONTENT, detailDp(24));
			
			row.addView(episodeChip, chipParams);
			
			row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
				@Override
				public void onFocusChange(View view, boolean hasFocus) {
					
					row.setBackground(createSeasonDropdownRowBackground(hasFocus));
					
					if (hasFocus) {
						row.animate()
						.scaleX(1.015f)
						.scaleY(1.015f)
						.setDuration(120L)
						.setInterpolator(new DecelerateInterpolator())
						.start();
					} else {
						row.animate()
						.scaleX(1f)
						.scaleY(1f)
						.setDuration(100L)
						.start();
					}
				}
			});
			
			row.setOnClickListener(new View.OnClickListener() {
				@Override
				public void onClick(View view) {
					
					if (selected) {
						closeSeasonDropdownAnimated(null);
						return;
					}
					
					closeSeasonDropdownAnimated(new Runnable() {
						@Override
						public void run() {
							seriesUserSelectedSeason = true;
							selectSeason(season);
						}
					});
				}
			});
			
			if (firstFocusView == null) firstFocusView = row;
			if (selected) selectedFocusView = row;
		}
		
		// ========================================================
		// DISMISS LISTENER
		// ========================================================
		
		seasonPopupWindow.setOnDismissListener(new PopupWindow.OnDismissListener() {
			@Override
			public void onDismiss() {
				binding.seasonSelectorChevron.animate().rotation(0f).setDuration(140L).start();
				seasonPopupWindow = null;
				seasonPopupContentView = null;
				seasonPopupClosing = false;
			}
		});
		
		// ========================================================
		// INITIAL OPEN STATE — now animates outerFrame, the whole card
		// ========================================================
		
		outerFrame.setPivotX(popupWidth / 2f);
		outerFrame.setPivotY(0f);
		outerFrame.setAlpha(0f);
		outerFrame.setScaleY(0.9f);
		outerFrame.setScaleX(0.98f);
		outerFrame.setTranslationY(-detailDp(6));
		
		// ========================================================
		// OPEN BELOW SELECTOR
		// ========================================================
		
		seasonPopupWindow.showAsDropDown(binding.seasonSelector, 0, detailDp(8));
		
		// ========================================================
		// CHEVRON OPEN
		// ========================================================
		
		binding.seasonSelectorChevron
		.animate()
		.rotation(180f)
		.setDuration(180L)
		.setInterpolator(new DecelerateInterpolator())
		.start();
		
		// ========================================================
		// PREMIUM UNFOLD ANIMATION — same, just targeting outerFrame now
		// ========================================================
		
		outerFrame
		.animate()
		.alpha(1f)
		.scaleX(1f)
		.scaleY(1f)
		.translationY(0f)
		.setDuration(170L)
		.setInterpolator(new DecelerateInterpolator())
		.start();
		
		// ========================================================
		// TV: FOCUS CURRENT SEASON
		// ========================================================
		
		final View focusTarget = selectedFocusView != null ? selectedFocusView : firstFocusView;
		
		if (focusTarget != null && tvDeviceLayout) {
			focusTarget.postDelayed(new Runnable() {
				@Override
				public void run() {
					if (seasonPopupWindow != null && seasonPopupWindow.isShowing()) {
						focusTarget.requestFocus();
					}
				}
			}, 90L);
		}
	}
	
	
	
	private void closeSeasonDropdownAnimated(final Runnable afterClose) {
		
		if (seasonPopupWindow == null || !seasonPopupWindow.isShowing()) {
			if (afterClose != null) afterClose.run();
			return;
		}
		
		if (seasonPopupClosing) return;
		
		seasonPopupClosing = true;
		
		final PopupWindow popup = seasonPopupWindow;
		final View content = seasonPopupContentView;
		
		if (content == null) {
			popup.dismiss();
			if (afterClose != null) afterClose.run();
			return;
		}
		
		content.animate().cancel();
		
		content.animate()
		.alpha(0f)
		.scaleX(0.99f)
		.scaleY(0.93f)
		.translationY(-detailDp(5))
		.setDuration(120L)
		.setInterpolator(new AccelerateInterpolator())
		.withEndAction(new Runnable() {
			@Override
			public void run() {
				if (popup.isShowing()) popup.dismiss();
				if (afterClose != null) afterClose.run();
			}
		})
		.start();
	}
	
	
	private Drawable createSeasonPopupBackground() {
		
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(Color.parseColor("#F2141414"));
		drawable.setCornerRadius(detailDp(16));
		drawable.setStroke(detailDp(1), Color.parseColor("#22FFFFFF"));
		
		return drawable;
	}
	
	
	// NOTE: signature changed — no "selected" param, only "focused".
	// Selection is now shown through the checkmark + accent text color,
	// not through a boxed row background — that's what was making rows
	// feel heavy.
	private Drawable createSeasonDropdownRowBackground(boolean focused) {
		
		GradientDrawable shape = new GradientDrawable();
		shape.setCornerRadius(detailDp(11));
		
		if (focused) {
			shape.setColor(Color.parseColor("#242424"));
			shape.setStroke(detailDp(1), Color.parseColor("#D5EA32"));
		} else {
			shape.setColor(Color.TRANSPARENT);
		}
		
		// Subtle touch ripple on phones/tablets; TV relies on the focus border above.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && !tvDeviceLayout) {
			ColorStateList rippleColor = ColorStateList.valueOf(Color.parseColor("#1AFFFFFF"));
			return new RippleDrawable(rippleColor, shape, shape);
		}
		
		return shape;
	}
	
	
	// NOTE: signature changed — no "focused" param. The focus ring lives on
	// the row border now, so the indicator only needs to know selected/not.
	private Drawable createSeasonIndicatorBackground(boolean selected) {
		
		GradientDrawable drawable = new GradientDrawable();
		drawable.setShape(GradientDrawable.OVAL);
		
		if (selected) {
			drawable.setColor(Color.parseColor("#D5EA32"));
		} else {
			drawable.setColor(Color.TRANSPARENT);
			drawable.setStroke(detailDp(1), Color.parseColor("#6E6E6E"));
		}
		
		return drawable;
	}
	
	
	// NOTE: signature changed — no "selected" param. The pill background stays
	// the same quiet dark tone always; only the text color shifts to accent
	// when selected (set where the TextView is created). Keeps the row calm.
	private Drawable createSeasonEpisodeChipBackground() {
		
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(Color.parseColor("#2A2A2A"));
		drawable.setCornerRadius(detailDp(12)); // = half of 24dp chip height -> true pill
		
		return drawable;
	}
	
	
	private int detailDp(int value) {
		return Math.round(value * getResources().getDisplayMetrics().density);
	}
	
	
	// ============================================================================
	// ADD THIS as a private inner class of your Activity (anywhere alongside
	// your other helper methods). It replaces the old TextView "✓" glyph with
	// a properly drawn vector checkmark, which reads much crisper at small sizes.
	// ============================================================================
	
	private class SeasonCheckView extends View {
		
		private final Paint checkPaint;
		private boolean checked;
		
		SeasonCheckView(Context context) {
			super(context);
			
			checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
			checkPaint.setStyle(Paint.Style.STROKE);
			checkPaint.setStrokeWidth(1.6f * getResources().getDisplayMetrics().density);
			checkPaint.setStrokeCap(Paint.Cap.ROUND);
			checkPaint.setStrokeJoin(Paint.Join.ROUND);
			checkPaint.setColor(Color.parseColor("#14171A"));
		}
		
		void setChecked(boolean value) {
			if (checked != value) {
				checked = value;
				invalidate();
			}
		}
		
		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			
			if (!checked) return;
			
			float w = getWidth();
			float h = getHeight();
			
			Path path = new Path();
			path.moveTo(w * 0.24f, h * 0.53f);
			path.lineTo(w * 0.42f, h * 0.71f);
			path.lineTo(w * 0.78f, h * 0.30f);
			
			canvas.drawPath(path, checkPaint);
		}
		
	}
	
	
	public void _handleHeroDownloadClick() {
	}
	private void handleHeroDownloadClick() {
		
		// ========================================================
		// TV SERIES
		// ========================================================
		
		if (isCurrentMediaSeries()) {
			
			scrollToEpisodeDownloads();
			
			return;
		}
		
		
		// ========================================================
		// MOVIE
		// ========================================================
		
		openMovieDownloadPage();
	}
	private void openMovieDownloadPage() {
		
		if (!StreamixSession.isLoggedIn(this)) {
			
			Toast.makeText(
			this,
			"Please sign in to download.",
			Toast.LENGTH_SHORT
			).show();
			
			startActivity(
			new Intent(
			DetailsActivity.this,
			LoginActivity.class
			)
			);
			
			return;
		}
		
		
		// ========================================================
		// CURRENT MOVIE DATA
		// ========================================================
		
		int finalMediaId =
		mediaId;
		
		String finalTitle =
		title;
		
		String finalReleaseDate =
		releaseDate;
		
		String finalReleaseYear =
		releaseYear;
		
		String finalPosterUrl =
		posterUrl;
		
		String finalBackdropUrl =
		backdropUrl;
		
		
		// ========================================================
		// PREFER COMPLETE DETAILS
		// ========================================================
		
		if (currentDetails != null) {
			
			if (currentDetails.id > 0) {
				
				finalMediaId =
				currentDetails.id;
			}
			
			
			if (
			currentDetails.title != null &&
			!currentDetails.title.trim().isEmpty()
			) {
				
				finalTitle =
				currentDetails.title.trim();
			}
			
			
			if (
			currentDetails.releaseDate != null &&
			!currentDetails.releaseDate.trim().isEmpty()
			) {
				
				finalReleaseDate =
				currentDetails.releaseDate.trim();
			}
			
			
			if (
			currentDetails.posterUrl != null &&
			!currentDetails.posterUrl.trim().isEmpty()
			) {
				
				finalPosterUrl =
				currentDetails.posterUrl.trim();
			}
			
			
			if (
			currentDetails.backdropUrl != null &&
			!currentDetails.backdropUrl.trim().isEmpty()
			) {
				
				finalBackdropUrl =
				currentDetails.backdropUrl.trim();
			}
		}
		
		
		if (finalTitle == null) {
			finalTitle = "";
		}
		
		
		if (finalReleaseDate == null) {
			finalReleaseDate = "";
		}
		
		
		if (
		finalReleaseYear == null ||
		finalReleaseYear.trim().isEmpty()
		) {
			
			finalReleaseYear =
			getYearFromDate(
			finalReleaseDate
			);
		}
		
		
		if (finalPosterUrl == null) {
			finalPosterUrl = "";
		}
		
		
		if (finalBackdropUrl == null) {
			finalBackdropUrl = "";
		}
		
		
		// ========================================================
		// OPEN TEMPORARY DOWNLOAD SCREEN
		// ========================================================
		
		Intent downloadIntent =
		new Intent(
		DetailsActivity.this,
		DownloadActivity.class
		);
		
		
		downloadIntent.putExtra(
		"download_kind",
		"movie"
		);
		
		
		downloadIntent.putExtra(
		"media_type",
		"movie"
		);
		
		
		downloadIntent.putExtra(
		"tmdb_id",
		finalMediaId
		);
		
		
		downloadIntent.putExtra(
		"title",
		finalTitle
		);
		
		
		downloadIntent.putExtra(
		"release_date",
		finalReleaseDate
		);
		
		
		downloadIntent.putExtra(
		"release_year",
		finalReleaseYear
		);
		
		
		/*
	 * Backend scan uses "year".
	 * DownloadActivity can use either value
	 * without having to parse it again.
	 */
		int yearNumber =
		0;
		
		try {
			
			if (
			finalReleaseYear != null &&
			!finalReleaseYear.trim().isEmpty()
			) {
				
				yearNumber =
				Integer.parseInt(
				finalReleaseYear.trim()
				);
			}
			
		} catch (Exception ignored) {
		}
		
		
		downloadIntent.putExtra(
		"year",
		yearNumber
		);
		
		
		downloadIntent.putExtra(
		"poster_url",
		finalPosterUrl
		);
		
		
		downloadIntent.putExtra(
		"backdrop_url",
		finalBackdropUrl
		);
		
		/*
		 * Reuse the IMDb identity already resolved by DetailsActivity whenever
		 * available. DownloadActivity still has its shared TMDB -> IMDb fallback,
		 * but this avoids an unnecessary metadata request in the normal path.
		 */
		String downloadImdbId =
		normalizeStreamingImdbId(
		streamingImdbId
		);
		
		if (!downloadImdbId.isEmpty()) {
			downloadIntent.putExtra(
			"imdb_id",
			downloadImdbId
			);
		}
		
		
		startActivity(
		downloadIntent
		);
	}
	private void scrollToEpisodeDownloads() {
		
		if (
		binding == null ||
		binding.detailScroll == null
		) {
			return;
		}
		
		
		// ========================================================
		// SECTION ALREADY AVAILABLE
		// ========================================================
		
		if (
		binding.seasonSection.getVisibility() ==
		View.VISIBLE
		) {
			
			performEpisodeDownloadScroll();
			
			return;
		}
		
		
		// ========================================================
		// DETAILS / SEASONS STILL LOADING
		// ========================================================
		
		pendingEpisodeDownloadScroll =
		true;
		
		
		if (detailDataLoading) {
			
			Toast.makeText(
			this,
			"Loading episodes…",
			Toast.LENGTH_SHORT
			).show();
			
			return;
		}
		
		
		/*
	 * Details already finished but no season section
	 * exists. This normally means TMDB returned no
	 * downloadable episode structure for this title.
	 */
		Toast.makeText(
		this,
		"Episodes are not available yet.",
		Toast.LENGTH_SHORT
		).show();
	}
	private void performEpisodeDownloadScroll() {
		
		if (
		binding == null ||
		binding.detailScroll == null ||
		binding.seasonSection == null
		) {
			return;
		}
		
		
		pendingEpisodeDownloadScroll =
		false;
		
		
		binding.seasonSection.post(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				binding == null ||
				binding.detailScroll == null
				) {
					return;
				}
				
				
				int[] sectionPosition =
				new int[2];
				
				int[] scrollPosition =
				new int[2];
				
				
				binding.seasonSection
				.getLocationOnScreen(
				sectionPosition
				);
				
				
				binding.detailScroll
				.getLocationOnScreen(
				scrollPosition
				);
				
				
				int targetY =
				binding.detailScroll.getScrollY()
				+
				sectionPosition[1]
				-
				scrollPosition[1]
				-
				detailDp(24);
				
				
				if (targetY < 0) {
					targetY = 0;
				}
				
				
				binding.detailScroll
				.smoothScrollTo(
				0,
				targetY
				);
				
				
				binding.detailScroll.postDelayed(
				new Runnable() {
					
					@Override
					public void run() {
						
						if (
						!isActivitySafe()
						) {
							return;
						}
						
						
						Toast.makeText(
						DetailsActivity.this,
						"Choose an episode and tap its download icon.",
						Toast.LENGTH_SHORT
						).show();
						
						
						/*
							 * TV:
							 * Give focus to the episode area
							 * after the page finishes scrolling.
							 */
						if (tvDeviceLayout) {
							
							View firstEpisode =
							binding.episodeRecyclerView
							.getChildAt(
							0
							);
							
							
							if (
							firstEpisode != null
							) {
								
								firstEpisode
								.requestFocus();
								
							} else {
								
								binding.seasonSelector
								.requestFocus();
							}
						}
					}
				},
				320L
				);
			}
		}
		);
		
	}
	
	
	public void _Media_Community_Comment_MoreLikeThis() {
	}
	private void setupDetailsSocialUi() {
		
		final TextView moreTab =
		findViewById(
		R.id.detailMoreLikeTab
		);
		
		final TextView commentsTab =
		findViewById(
		R.id.detailCommentsTab
		);
		
		final View recommendations =
		findViewById(
		R.id.recommendationRecyclerView
		);
		
		final View commentsPanel =
		findViewById(
		R.id.detailCommentsPanel
		);
		
		final RecyclerView commentsRecycler =
		findViewById(
		R.id.detailCommentsRecyclerView
		);
		
		final TextView commentsState =
		findViewById(
		R.id.detailCommentsState
		);
		
		final EditText commentInput =
		findViewById(
		R.id.detailCommentInput
		);
		
		final View commentSend =
		findViewById(
		R.id.detailCommentSend
		);
		
		final View discussButton =
		findViewById(
		R.id.detailDiscussButton
		);
		
		
		/*
     * TV layout can omit these mobile-only views safely.
     */
		if (
		moreTab == null
		|| commentsTab == null
		|| recommendations == null
		|| commentsPanel == null
		|| commentsRecycler == null
		|| commentsState == null
		|| commentInput == null
		|| commentSend == null
		) {
			
			if (discussButton != null) {
				discussButton.setVisibility(
				View.GONE
				);
			}
			
			return;
		}
		
		
		mediaCommentsPanel =
		new MediaCommentsPanel(
		this,
		accountApi,
		mediaType,
		mediaId,
		commentsRecycler,
		commentsState,
		commentInput,
		commentSend
		);

		mediaCommentsPanel.setCountListener(
		new MediaCommentsPanel.CountListener() {
			@Override
			public void onCountChanged(
			int count
			) {
				updateDetailsCommentTabCount(
				count
				);
			}
		}
		);

		if (
		StreamixSession.isLoggedIn(
		this
		)
		) {
			/*
			 * Fetch only one comment row initially. The response pagination
			 * contains the real total, so the More Like This / Comments tabs can
			 * show a count without loading the full discussion yet.
			 */
			mediaCommentsPanel.loadCount();
		}
		
		setupCommentKeyboardHandling(
		commentInput
		);
		
		
		moreTab.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				selectDetailsSocialTab(
				false
				);
			}
		}
		);
		
		
		commentsTab.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(
			View view
			) {
				
				if (
				!StreamixSession
				.isLoggedIn(
				DetailsActivity.this
				)
				) {
					
					Toast.makeText(
					DetailsActivity.this,
					"Please sign in to view comments.",
					Toast.LENGTH_SHORT
					).show();
					
					startActivity(
					new Intent(
					DetailsActivity.this,
					LoginActivity.class
					)
					);
					
					return;
				}
				
				
				selectDetailsSocialTab(
				true
				);
				
				
				if (
				mediaCommentsPanel != null
				&& !mediaCommentsPanel
				.isLoaded()
				) {
					
					mediaCommentsPanel.load();
				}
			}
		}
		);
		
		
		if (discussButton != null) {
			
			discussButton.setOnClickListener(
			new View.OnClickListener() {
				@Override
				public void onClick(
				View view
				) {
					openCommunityFromDetails();
				}
			}
			);
		}
		
		
		/*
     * More Like This remains the default.
     */
		selectDetailsSocialTab(
		false
		);
	}
	
	
	private void updateDetailsCommentTabCount(
		final int count
	) {
		detailsCommentCount =
			Math.max(
				0,
				count
			);

		runOnUiThread(
			new Runnable() {
				@Override
				public void run() {
					TextView commentsTab =
						findViewById(
							R.id.detailCommentsTab
						);

					if (commentsTab == null) {
						return;
					}

					commentsTab.setText(
						"Comments ("
						+ detailsCommentCount
						+ ")"
					);
				}
			}
		);
	}


	private void selectDetailsSocialTab(
	boolean comments
	) {
		
		TextView moreTab =
		findViewById(
		R.id.detailMoreLikeTab
		);
		
		TextView commentsTab =
		findViewById(
		R.id.detailCommentsTab
		);
		
		View recommendations =
		findViewById(
		R.id.recommendationRecyclerView
		);
		
		View commentsPanel =
		findViewById(
		R.id.detailCommentsPanel
		);
		
		
		if (
		moreTab == null
		|| commentsTab == null
		|| recommendations == null
		|| commentsPanel == null
		) {
			return;
		}
		
		
		detailsCommentsSelected =
		comments;
		
		
		recommendations.setVisibility(
		comments
		? View.GONE
		: View.VISIBLE
		);
		
		
		commentsPanel.setVisibility(
		comments
		? View.VISIBLE
		: View.GONE
		);
		
		
		moreTab.setTextColor(
		comments
		? Color.parseColor(
		"#8E8E93"
		)
		: Color.WHITE
		);
		
		
		commentsTab.setTextColor(
		comments
		? Color.WHITE
		: Color.parseColor(
		"#8E8E93"
		)
		);
		
		
		moreTab.setTypeface(
		Typeface.DEFAULT,
		comments
		? Typeface.NORMAL
		: Typeface.BOLD
		);
		
		
		commentsTab.setTypeface(
		Typeface.DEFAULT,
		comments
		? Typeface.BOLD
		: Typeface.NORMAL
		);
	}
	
	
	private void openCommunityFromDetails() {
		
		if (
		!StreamixSession.isLoggedIn(
		this
		)
		) {
			
			Toast.makeText(
			this,
			"Please sign in to join Community.",
			Toast.LENGTH_SHORT
			).show();
			
			startActivity(
			new Intent(
			this,
			LoginActivity.class
			)
			);
			
			return;
		}
		
		
		if (
		StreamixSession
		.isSelectedProfileKids(
		this
		)
		) {
			
			Toast.makeText(
			this,
			"Community posting is unavailable on Kids profiles.",
			Toast.LENGTH_SHORT
			).show();
			
			return;
		}
		
		
		/*
     * Class-name launch keeps this primary Sketchware Activity
     * decoupled from the custom CommunityActivity source file.
     */
		Intent communityIntent =
		new Intent();
		
		communityIntent.setClassName(
		getPackageName(),
		getPackageName()
		+ ".CommunityActivity"
		);
		
		
		communityIntent.putExtra(
		"composer_media_type",
		mediaType
		);
		
		communityIntent.putExtra(
		"composer_tmdb_id",
		mediaId
		);
		
		
		/*
     * These two are LOCAL-ONLY preview values.
     * CommunityActivity must NOT submit them to the backend.
     * The backend resolves real title/artwork itself.
     */
		communityIntent.putExtra(
		"composer_preview_title",
		currentDetails != null
		&& currentDetails.title != null
		? currentDetails.title
		: title
		);
		
		communityIntent.putExtra(
		"composer_preview_backdrop",
		currentDetails != null
		&& currentDetails.backdropUrl != null
		? currentDetails.backdropUrl
		: backdropUrl
		);
		
		
		try {
			
			startActivity(
			communityIntent
			);
			
		} catch (
		android.content.ActivityNotFoundException e
		) {
			
			Toast.makeText(
			this,
			"Community screen is not installed yet.",
			Toast.LENGTH_SHORT
			).show();
		}
	}
	
	private void setupCommentKeyboardHandling(
	final EditText commentInput
	) {
		
		if (
		commentInput == null
		|| binding == null
		|| binding.detailScroll == null
		) {
			return;
		}
		
		
		/*
     * Ask Android to resize the usable window when
     * the software keyboard is visible.
     *
     * We still do our own scroll below because the
     * Details screen is fullscreen/edge-to-edge.
     */
		getWindow().setSoftInputMode(
		WindowManager.LayoutParams
		.SOFT_INPUT_ADJUST_RESIZE
		);
		
		
		final View composer =
		findViewById(
		R.id.detailCommentComposer
		);
		
		
		final View detailRoot =
		findViewById(
		R.id.detailRoot
		);
		
		
		if (
		composer == null
		|| detailRoot == null
		) {
			return;
		}
		
		
		/*
     * Preserve the normal XML bottom padding.
     */
		final int originalBottomPadding =
		detailRoot.getPaddingBottom();
		
		
		/*
     * Give the NestedScrollView actual scrollable room
     * above the keyboard.
     */
		androidx.core.view.ViewCompat
		.setOnApplyWindowInsetsListener(
		binding.getRoot(),
		
		new androidx.core.view
		.OnApplyWindowInsetsListener() {
			
			@Override
			public androidx.core.view
			.WindowInsetsCompat
			onApplyWindowInsets(
			View view,
			androidx.core.view
			.WindowInsetsCompat insets
			) {
				
				int imeBottom =
				insets.getInsets(
				androidx.core.view
				.WindowInsetsCompat
				.Type
				.ime()
				).bottom;
				
				
				int navigationBottom =
				insets.getInsets(
				androidx.core.view
				.WindowInsetsCompat
				.Type
				.navigationBars()
				).bottom;
				
				
				/*
                             * IME is normally much taller than
                             * navigation bar while keyboard is open.
                             */
				int extraBottom =
				Math.max(
				imeBottom,
				navigationBottom
				);
				
				
				detailRoot.setPadding(
				detailRoot.getPaddingLeft(),
				detailRoot.getPaddingTop(),
				detailRoot.getPaddingRight(),
				originalBottomPadding
				+ extraBottom
				);
				
				
				if (
				imeBottom > 0
				&& commentInput
				.hasFocus()
				) {
					
					binding.detailScroll
					.post(
					new Runnable() {
						@Override
						public void run() {
							
							bringCommentComposerAboveKeyboard(
							composer
							);
						}
					}
					);
				}
				
				
				return insets;
			}
		}
		);
		
		
		/*
     * When the textbox receives focus, the IME animation
     * takes a little time. Run the positioning again once
     * Android has actually placed the keyboard.
     */
		commentInput.setOnFocusChangeListener(
		new View.OnFocusChangeListener() {
			
			@Override
			public void onFocusChange(
			View view,
			boolean hasFocus
			) {
				
				if (!hasFocus) {
					return;
				}
				
				
				androidx.core.view.ViewCompat
				.requestApplyInsets(
				binding.getRoot()
				);
				
				
				binding.detailScroll.postDelayed(
				new Runnable() {
					@Override
					public void run() {
						
						bringCommentComposerAboveKeyboard(
						composer
						);
					}
				},
				180L
				);
				
				
				/*
                     * Samsung keyboard animation can finish
                     * slightly later than the first callback.
                     */
				binding.detailScroll.postDelayed(
				new Runnable() {
					@Override
					public void run() {
						
						if (
						commentInput
						.hasFocus()
						) {
							
							bringCommentComposerAboveKeyboard(
							composer
							);
						}
					}
				},
				380L
				);
			}
		}
		);
		
		
		androidx.core.view.ViewCompat
		.requestApplyInsets(
		binding.getRoot()
		);
	}
	
	
	private void bringCommentComposerAboveKeyboard(
	View composer
	) {
		
		if (
		composer == null
		|| binding == null
		|| binding.detailScroll == null
		) {
			return;
		}
		
		
		/*
     * Visible window area stops exactly at the top
     * of the software keyboard.
     */
		Rect visibleWindow =
		new Rect();
		
		
		binding.getRoot()
		.getWindowVisibleDisplayFrame(
		visibleWindow
		);
		
		
		int[] composerLocation =
		new int[2];
		
		
		composer.getLocationOnScreen(
		composerLocation
		);
		
		
		int composerBottom =
		composerLocation[1]
		+ composer.getHeight();
		
		
		/*
     * Leave a little breathing room between the
     * Post box and keyboard.
     */
		int wantedBottom =
		visibleWindow.bottom
		- detailDp(
		14
		);
		
		
		int overlap =
		composerBottom
		- wantedBottom;
		
		
		if (overlap > 0) {
			
			binding.detailScroll
			.smoothScrollBy(
			0,
			overlap
			);
		}
		
	}
	
	
	public void _refreshDetailsPlayButtonPla() {
	}
	private void refreshDetailPlayButtonState() {
		final int generation =
		++detailProgressLoadGeneration;

		detailResumeSeconds = 0;
		setDetailPlayButtonText(false);

		boolean movie =
		"movie".equalsIgnoreCase(mediaType);

		boolean series =
		"tv".equalsIgnoreCase(mediaType);

		if (
		binding == null
		|| accountApi == null
		|| mediaId <= 0
		) {
			if (series) {
				seriesProgressLookupFinished = true;
				applySeriesPlaybackTargetIfReady();
			}
			return;
		}

		if (!StreamixSession.isLoggedIn(this)) {
			if (series) {
				seriesPlaybackTargetSeason = -1;
				seriesPlaybackTargetEpisode = -1;
				seriesPlaybackTargetResumeSeconds = 0;
				seriesProgressLookupFinished = true;
				applySeriesPlaybackTargetIfReady();
			}
			return;
		}

		if (!movie && !series) {
			return;
		}

		accountApi.getContinueWatching(
		1,
		100,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				if (
				generation != detailProgressLoadGeneration
				|| !isActivitySafe()
				) {
					return;
				}

				if ("movie".equalsIgnoreCase(mediaType)) {
					int seconds =
					findMovieResumeSeconds(result);
					detailResumeSeconds = seconds;
					setDetailPlayButtonText(seconds > 0);
					return;
				}

				SeriesPlaybackTarget target =
				findSeriesPlaybackTarget(result);

				if (target != null) {
					seriesPlaybackTargetSeason = target.season;
					seriesPlaybackTargetEpisode = target.episode;
					seriesPlaybackTargetResumeSeconds = target.resumeSeconds;
					detailResumeSeconds = target.resumeSeconds;
					setDetailPlayButtonText(target.resumeSeconds > 0);
				} else {
					seriesPlaybackTargetSeason = -1;
					seriesPlaybackTargetEpisode = -1;
					seriesPlaybackTargetResumeSeconds = 0;
					detailResumeSeconds = 0;
					setDetailPlayButtonText(false);
				}

				seriesProgressLookupFinished = true;
				applySeriesPlaybackTargetIfReady();
			}

			@Override
			public void onError(String error) {
				if (
				generation != detailProgressLoadGeneration
				|| !isActivitySafe()
				) {
					return;
				}

				if ("movie".equalsIgnoreCase(mediaType)) {
					detailResumeSeconds = 0;
					setDetailPlayButtonText(false);
					return;
				}

				seriesPlaybackTargetSeason = -1;
				seriesPlaybackTargetEpisode = -1;
				seriesPlaybackTargetResumeSeconds = 0;
				seriesProgressLookupFinished = true;
				detailResumeSeconds = 0;
				setDetailPlayButtonText(false);
				applySeriesPlaybackTargetIfReady();
			}
		}
		);
	}


	private boolean playFromStart = false;

	void playFromBeginning() {
		playFromStart = true;
		binding.detailPlayButton.performClick();
		// Forget the request if playback never started.
		binding.detailPlayButton.postDelayed(new Runnable() {
			@Override public void run() { playFromStart = false; }
		}, 20000);
	}

	private SeriesPlaybackTarget findSeriesPlaybackTarget(
	JSONObject root
	) {
		// An episode named by the TV launcher wins over saved progress.
		int linkSeason = getIntent().getIntExtra("season", -1);
		int linkEpisode = getIntent().getIntExtra("episode", 0);
		if (linkSeason >= 0 && linkEpisode > 0) {
			return new SeriesPlaybackTarget(linkSeason, linkEpisode, 0);
		}

		JSONArray items =
		extractDetailContinueWatchingArray(root);

		if (items == null) {
			return null;
		}

		for (int i = 0; i < items.length(); i++) {
			JSONObject item = items.optJSONObject(i);
			if (item == null) {
				continue;
			}

			int itemId =
			item.optInt(
			"tmdb_id",
			item.optInt("id", 0)
			);

			String itemType =
			item.optString(
			"media_type",
			item.optString("type", "")
			).trim();

			if (
			itemId != mediaId
			|| (
				!"tv".equalsIgnoreCase(itemType)
				&& !"series".equalsIgnoreCase(itemType)
			)
			) {
				continue;
			}

			JSONObject episodeObject =
			item.optJSONObject("episode");

			int season =
			item.optInt(
			"season_number",
			item.optInt(
				"season",
				episodeObject != null
				? episodeObject.optInt("season_number", -1)
				: -1
				)
			);

			int episode =
			item.optInt(
			"episode_number",
			item.optInt(
				"episode_no",
				episodeObject != null
				? episodeObject.optInt("episode_number", -1)
				: -1
				)
			);

			if (season < 0 || episode <= 0) {
				continue;
			}

			int position =
			Math.max(
			0,
			item.optInt(
			"position_seconds",
			item.optInt("progress_seconds", 0)
			)
			);

			int duration =
			Math.max(
			0,
			item.optInt("duration_seconds", 0)
			);

			boolean completed =
			item.optBoolean("completed", false)
			|| "COMPLETED".equalsIgnoreCase(
				item.optString("status", "")
				);

			if (
			completed
			|| position <= 0
			|| (
				duration > 0
				&& position >= Math.max(1, duration - 30)
			)
			) {
				continue;
			}

			return new SeriesPlaybackTarget(
			season,
			episode,
			position
			);
		}

		return null;
	}


	private void applySeriesPlaybackTargetIfReady() {
		if (
		!isCurrentMediaSeries()
		|| !seriesProgressLookupFinished
		|| availableSeasons.isEmpty()
		) {
			return;
		}

		Season wanted = null;

		if (
		!seriesUserSelectedSeason
		&& seriesPlaybackTargetSeason >= 0
		) {
			wanted =
			findSeasonByNumber(
			seriesPlaybackTargetSeason
			);
		}

		if (wanted == null) {
			wanted =
			selectedSeason != null
			? selectedSeason
			: findDefaultSeason(availableSeasons);
		}

		if (wanted == null) {
			return;
		}

		if (
		selectedSeason == null
		|| selectedSeason.seasonNumber != wanted.seasonNumber
		) {
			selectSeason(wanted);
			return;
		}

		SeasonDetails loaded =
		loadedSeasons.get(wanted.seasonNumber);

		if (
		loaded == null
		|| loaded.episodes == null
		|| loaded.episodes.isEmpty()
		) {
			return;
		}

		Episode target =
		chooseSeriesEpisodeForPlayback(
		loaded.episodes,
		wanted.seasonNumber
		);

		if (target != null) {
			startEpisodePlaybackPreloadIfPossible(target);
		}
	}


	private Season findSeasonByNumber(int number) {
		for (Season season : availableSeasons) {
			if (
			season != null
			&& season.seasonNumber == number
			) {
				return season;
			}
		}
		return null;
	}


	private Episode chooseSeriesEpisodeForPlayback(
	ArrayList<Episode> episodes,
	int seasonNumber
	) {
		if (
		episodes == null
		|| episodes.isEmpty()
		) {
			return null;
		}

		if (
		!seriesUserSelectedSeason
		&& seriesPlaybackTargetSeason == seasonNumber
		&& seriesPlaybackTargetEpisode > 0
		) {
			for (Episode episode : episodes) {
				if (
				episode != null
				&& episode.episodeNumber == seriesPlaybackTargetEpisode
				) {
					return episode;
				}
			}
		}

		return episodes.get(0);
	}


	private static final class SeriesPlaybackTarget {
		final int season;
		final int episode;
		final int resumeSeconds;

		SeriesPlaybackTarget(
		int season,
		int episode,
		int resumeSeconds
		) {
			this.season = season;
			this.episode = episode;
			this.resumeSeconds = resumeSeconds;
		}
	}

	private void setDetailPlayButtonText(
	boolean resume
	) {
		
		if (
		binding == null
		|| binding.textview7 == null
		) {
			return;
		}
		
		if (StreamixRemoteManager.isPlayOnTvEnabled(this)) {
			binding.textview7.setText(
			resume ? "Resume on TV" : "Play on TV"
			);
			binding.detailPlayButton.setContentDescription(
			resume ? "Resume on connected TV" : "Play on connected TV"
			);
			return;
		}

		binding.textview7.setText(
		resume
		? "Resume"
		: "Play"
		);
		
		if (isCurrentMediaSeries()) {
			binding.detailPlayButton.setContentDescription(
			resume ? "Resume series" : "Play series"
			);
		} else {
			binding.detailPlayButton.setContentDescription(
			resume ? "Resume movie" : "Play movie"
			);
		}
	}
	private int findMovieResumeSeconds(
	JSONObject root
	) {
		
		JSONArray items =
		extractDetailContinueWatchingArray(
		root
		);
		
		if (items == null) {
			return 0;
		}
		
		for (
		int i = 0;
		i < items.length();
		i++
		) {
			
			JSONObject item =
			items.optJSONObject(i);
			
			if (item == null) {
				continue;
			}
			
			int itemId =
			item.optInt(
			"tmdb_id",
			item.optInt(
			"id",
			0
			)
			);
			
			String itemType =
			item.optString(
			"media_type",
			"movie"
			).trim();
			
			if (
			itemId != mediaId
			|| !"movie".equalsIgnoreCase(itemType)
			) {
				continue;
			}
			
			int position =
			Math.max(
			0,
			item.optInt(
			"position_seconds",
			item.optInt(
			"progress_seconds",
			0
			)
			)
			);
			
			int duration =
			Math.max(
			0,
			item.optInt(
			"duration_seconds",
			0
			)
			);
			
			boolean completed =
			item.optBoolean(
			"completed",
			false
			)
			|| "COMPLETED".equalsIgnoreCase(
			item.optString(
			"status",
			""
			)
			);
			
			if (
			completed
			|| position <= 0
			) {
				return 0;
			}
			
			/*
         * Treat a movie within its final 30 seconds
         * as completed instead of showing Resume.
         */
			if (
			duration > 0
			&& position >= Math.max(
			1,
			duration - 30
			)
			) {
				return 0;
			}
			
			return position;
		}
		
		return 0;
	}
	private JSONArray extractDetailContinueWatchingArray(
	JSONObject root
	) {
		
		if (root == null) {
			return null;
		}
		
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
		
		/*
     * Response:
     * {
     *   "data": [...]
     * }
     */
		if (
		array == null
		&& data instanceof JSONArray
		) {
			array =
			(JSONArray) data;
		}
		
		/*
     * Response:
     * {
     *   "data": {
     *      "results": [...]
     *   }
     * }
     */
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
	
}
