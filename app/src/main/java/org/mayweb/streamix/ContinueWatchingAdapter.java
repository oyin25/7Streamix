package org.mayweb.streamix;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.view.KeyEvent;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import android.graphics.drawable.Drawable;

import org.json.JSONObject;
import org.mayweb.streamix.playback.StreamixMediaRouter;
import org.mayweb.streamix.youtube.YouTubePlayerLauncher;
import org.mayweb.streamix.youtube.YouTubeResume;

import java.util.ArrayList;
import java.util.UUID;

public class ContinueWatchingAdapter
extends RecyclerView.Adapter<ContinueWatchingAdapter.CwViewHolder> {

	private final ArrayList<ContinueWatchingItem> items;

	public ContinueWatchingAdapter(ArrayList<ContinueWatchingItem> items) {
		this.items = items;
	}

	@NonNull
	@Override
	public CwViewHolder onCreateViewHolder(
	@NonNull ViewGroup parent,
	int viewType
	) {
		View view = LayoutInflater.from(parent.getContext())
		.inflate(R.layout.item_continue_watching, parent, false);

		return new CwViewHolder(view);
	}

	@Override
	public void onBindViewHolder(
	@NonNull final CwViewHolder holder,
	int position
	) {
		final ContinueWatchingItem item = items.get(position);

		String displayTitle = item.getDisplayTitle();

		if (item.isEpisode()) {
			String episodeLabel = item.getEpisodeLabel();
			holder.title.setText(
			episodeLabel.isEmpty()
			? displayTitle
			: displayTitle + " • " + episodeLabel
			);
		} else {
			holder.title.setText(displayTitle);
		}

		int progressPercent = 0;

		if (item.durationSeconds > 0 && item.savedSeconds > 0) {
			progressPercent = (int) (
			((double) item.savedSeconds / (double) item.durationSeconds)
			* 100.0d
			);
		}

		progressPercent = Math.max(0, Math.min(100, progressPercent));
		holder.progressBar.setProgress(progressPercent);
		holder.progressText.setText(
		"Continue at " + formatTime(item.savedSeconds)
		);

		holder.boundItem = item;
		loadArtwork(holder, item, true);

		// Saved without a backdrop (or an episode still): look one up.
		if (!BecauseYouWatchedPicker.has(item.backdropUrl)
		&& !(item.isEpisode() && BecauseYouWatchedPicker.has(item.stillUrl))) {
			findArtwork(holder, item);
		}

		configureTvFocus(
		holder
		);

		holder.itemView.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				openPlayer(view.getContext(), item);
			}
		}
		);

		holder.removeButton.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				removeFromContinueWatching(
				view.getContext(),
				holder,
				item
				);
			}
		}
		);
	}

	@Override
	public int getItemCount() {
		return items == null ? 0 : items.size();
	}

	private void openPlayer(
	Context context,
	ContinueWatchingItem item
	) {
		if (context != null && item != null && item.isYouTube()) {
			YouTubePlayerLauncher.play(
			context,
			item.youtubeVideoId,
			item.title,
			item.youtubeChannel,
			item.posterUrl
			);
			return;
		}

		if (context == null || item == null || item.mediaId <= 0) {
			return;
		}

		StreamixMediaRouter.Request request =
		new StreamixMediaRouter.Request();

		request.tmdbId =
		item.mediaId;

		request.mediaType =
		safe(item.mediaType);

		request.title =
		item.getDisplayTitle();

		request.posterUrl =
		safe(item.posterUrl);

		request.backdropUrl =
		safe(item.backdropUrl);

		request.resumeSeconds =
		Math.max(
		0,
		item.savedSeconds
		);

		if (item.isEpisode()) {
			String showTitle =
			!safe(item.showTitle).isEmpty()
			? safe(item.showTitle)
			: item.getDisplayTitle();

			request.title =
			showTitle;

			request.showTitle =
			showTitle;

			request.seasonNumber =
			item.seasonNumber;

			request.episodeNumber =
			item.episodeNumber;

			request.episodeTmdbId =
			item.episodeTmdbId;

			request.episodeTitle =
			safe(item.episodeTitle);

			request.stillUrl =
			safe(item.stillUrl);
		}

		/*
		 * A completed local download wins over network source resolution.
		 * The match is exact for movie, or TMDb + season + episode for TV.
		 */
		StreamixDownloadSpec localDownload =
		StreamixDownloadStore.findCompletedForMedia(
		context,
		item.mediaType,
		item.mediaId,
		item.seasonNumber,
		item.episodeNumber
		);

		if (localDownload != null) {
			StreamixOfflinePlayback.open(
			context,
			localDownload,
			item.savedSeconds
			);
			return;
		}

		/*
		 * Continue Watching now uses the exact same shared route as Home Hero:
		 * Remote TV decision -> local IMDb identity -> progressive add-on
		 * discovery -> ranked preparation -> PlayerActivity.
		 *
		 * This also carries poster metadata into TorrServer and preserves the
		 * saved resume position.
		 */
		StreamixMediaRouter.play(
		context,
		request
		);
	}

	private void removeFromContinueWatching(
	final Context context,
	final CwViewHolder holder,
	final ContinueWatchingItem item
	) {
		// YouTube cards live only on this device: no server tombstone needed.
		if (item != null && item.isYouTube()) {
			YouTubeResume.remove(context, item.youtubeVideoId);
			removeItemFromAdapter(holder, item);

			Toast.makeText(
			context,
			"Removed from Continue Watching",
			Toast.LENGTH_SHORT
			).show();
			return;
		}

		if (!StreamixSession.isLoggedIn(context)) {
			ContinueWatchingStore.remove(context, item);
			removeItemFromAdapter(holder, item);

			Toast.makeText(
			context,
			"Removed from Continue Watching",
			Toast.LENGTH_SHORT
			).show();
			return;
		}

		/*
		 * A local-only card can represent progress created while the device
		 * was offline. Do not simply delete it or the older server row can
		 * reappear later. Persist a completion tombstone first, then let the
		 * durable close-sync worker deliver it when connectivity is available.
		 */
		if (!item.serverBacked) {
			ContinueWatchingStore.markCompleted(context, item);
			StreamixPlaybackCloseSync.drainPending(context);
			removeItemFromAdapter(holder, item);

			Toast.makeText(
			context,
			"Removed from Continue Watching",
			Toast.LENGTH_SHORT
			).show();
			return;
		}

		holder.removeButton.setEnabled(false);
		holder.removeButton.setAlpha(0.45f);

		final StreamixAccountApiClient api =
		new StreamixAccountApiClient(context);

		api.getPlaybackProgress(
		item.mediaType,
		item.mediaId,
		item.seasonNumber,
		item.episodeNumber,
		new StreamixAccountApiClient.Callback<JSONObject>() {
			@Override
			public void onSuccess(JSONObject result) {
				int version = extractProgressVersion(
				result,
				item.progressVersion
				);

				markServerItemCompleted(
				context,
				holder,
				item,
				api,
				version
				);
			}

			@Override
			public void onError(String error) {
				/*
				 * If the refresh itself fails, the version already
				 * carried by Continue Watching may still be current.
				 */
				markServerItemCompleted(
				context,
				holder,
				item,
				api,
				item.progressVersion
				);
			}
		}
		);
	}

	private void markServerItemCompleted(
	final Context context,
	final CwViewHolder holder,
	final ContinueWatchingItem item,
	final StreamixAccountApiClient api,
	int version
	) {
		try {
			JSONObject body = new JSONObject();

			body.put(
			"device_id",
			StreamixSession.getOrCreateDeviceId(context)
			);
			body.put(
			"device_name",
			StreamixSession.getDeviceName()
			);

			boolean tv = isTvDevice(context);

			body.put("device_type", tv ? "tv" : "mobile");
			body.put("platform", tv ? "android_tv" : "android");
			body.put("playback_session_id", UUID.randomUUID().toString());
			body.put("expected_version", Math.max(0, version));
			body.put("media_type", safe(item.mediaType));
			body.put("tmdb_id", item.mediaId);
			body.put("title", item.isEpisode()
			? safe(item.episodeTitle)
			: item.getDisplayTitle());
			body.put("poster_url", safe(item.posterUrl));
			body.put("backdrop_url", safe(item.backdropUrl));

			int duration = Math.max(0, item.durationSeconds);
			int position = duration > 0
			? duration
			: Math.max(0, item.savedSeconds);

			body.put("position_seconds", position);
			body.put("duration_seconds", duration);
			body.put("completed", true);

			if (item.isEpisode()) {
				body.put("season_number", item.seasonNumber);
				body.put("episode_number", item.episodeNumber);

				if (item.episodeTmdbId > 0) {
					body.put("episode_tmdb_id", item.episodeTmdbId);
				}

				body.put(
				"show_title",
				!safe(item.showTitle).isEmpty()
				? safe(item.showTitle)
				: item.getDisplayTitle()
				);
				body.put("episode_title", safe(item.episodeTitle));
				body.put("still_url", safe(item.stillUrl));
			}

			api.savePlaybackProgress(
			body,
			new StreamixAccountApiClient.Callback<JSONObject>() {
				@Override
				public void onSuccess(JSONObject result) {
					ContinueWatchingStore.remove(context, item);
					removeItemFromAdapter(holder, item);
					api.shutdownGracefully();

					Toast.makeText(
					context,
					"Removed from Continue Watching",
					Toast.LENGTH_SHORT
					).show();
				}

				@Override
				public void onError(String error) {
					holder.removeButton.setEnabled(true);
					holder.removeButton.setAlpha(1.0f);
					api.shutdownGracefully();

					Toast.makeText(
					context,
					error != null && !error.trim().isEmpty()
					? error
					: "Unable to remove this title.",
					Toast.LENGTH_SHORT
					).show();
				}
			}
			);

		} catch (Exception exception) {
			holder.removeButton.setEnabled(true);
			holder.removeButton.setAlpha(1.0f);
			api.shutdownGracefully();

			Toast.makeText(
			context,
			"Unable to remove this title.",
			Toast.LENGTH_SHORT
			).show();
		}
	}

	private int extractProgressVersion(
	JSONObject root,
	int fallback
	) {
		if (root == null) return Math.max(0, fallback);

		if (root.has("progress_version")) {
			return Math.max(
			0,
			root.optInt("progress_version", fallback)
			);
		}

		String[] names = {
			"progress",
			"item",
			"data"
		};

		for (String name : names) {
			JSONObject object = root.optJSONObject(name);

			if (object != null && object.has("progress_version")) {
				return Math.max(
				0,
				object.optInt("progress_version", fallback)
				);
			}
		}

		return Math.max(0, fallback);
	}

	private void removeItemFromAdapter(
	final CwViewHolder holder,
	ContinueWatchingItem item
	) {

		final RecyclerView recyclerView =
		holder.itemView.getParent()
		instanceof RecyclerView
		? (RecyclerView)
		holder.itemView.getParent()
		: null;


		final boolean removeLaneFocused =
		holder.removeButton.hasFocus();


		int adapterPosition =
		holder.getAdapterPosition();


		int removePosition =
		RecyclerView.NO_POSITION;


		if (
		adapterPosition
		!= RecyclerView.NO_POSITION
		&& adapterPosition
		< items.size()
		&& items.get(
		adapterPosition
		) == item
		) {

			removePosition =
			adapterPosition;

		} else {

			int index =
			items.indexOf(
			item
			);

			if (index >= 0) {
				removePosition =
				index;
			}
		}


		if (
		removePosition
		== RecyclerView.NO_POSITION
		) {
			return;
		}


		final int deletedPosition =
		removePosition;


		items.remove(
		deletedPosition
		);


		notifyItemRemoved(
		deletedPosition
		);


		if (
		recyclerView == null
		|| items.isEmpty()
		|| !isTvDevice(
		recyclerView.getContext()
		)
		) {
			return;
		}


		/*
		 * Prefer the next item.
		 *
		 * If the deleted item was the last one,
		 * use the new last item instead.
		 */
		final int targetPosition =
		Math.min(
		deletedPosition,
		items.size() - 1
		);


		recyclerView.scrollToPosition(
		targetPosition
		);


		recyclerView.postDelayed(
		new Runnable() {
			@Override
			public void run() {

				RecyclerView.ViewHolder
				genericHolder =
				recyclerView
				.findViewHolderForAdapterPosition(
				targetPosition
				);


				if (
				!(genericHolder
				instanceof CwViewHolder)
				) {
					return;
				}


				CwViewHolder targetHolder =
				(CwViewHolder)
				genericHolder;


				View focusTarget =
				removeLaneFocused
				? targetHolder.removeButton
				: targetHolder.itemView;


				if (
				focusTarget != null
				&& focusTarget.isEnabled()
				&& focusTarget
				.getVisibility()
				== View.VISIBLE
				) {

					focusTarget
					.requestFocus();
				}
			}
		},
		60L
		);
	}

	private boolean isTvDevice(Context context) {
		UiModeManager manager =
		(UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);

		return manager != null
		&& manager.getCurrentModeType()
		== Configuration.UI_MODE_TYPE_TELEVISION;
	}

	private String formatTime(int totalSeconds) {
		if (totalSeconds <= 0) {
			return "0s";
		}

		int hours = totalSeconds / 3600;
		int minutes = (totalSeconds % 3600) / 60;
		int seconds = totalSeconds % 60;

		if (hours > 0) {
			return hours + "h " + minutes + "m";
		}

		if (minutes > 0) {
			return minutes + "m " + seconds + "s";
		}

		return seconds + "s";
	}

	private static String safe(String value) {
		return value == null ? "" : value.trim();
	}

	private void loadArtwork(
	final CwViewHolder holder,
	final ContinueWatchingItem item,
	final boolean repairDeadLink
	) {
		Glide.with(holder.posterImage.getContext())
		.load(item.getBestArtworkUrl())
		.placeholder(R.drawable.streamix_overlay_1)
		.error(R.drawable.streamix_overlay_1)
		.centerCrop()
		.listener(new RequestListener<Drawable>() {
			@Override
			public boolean onLoadFailed(GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
				if (repairDeadLink && BecauseYouWatchedPicker.has(item.backdropUrl)) {
					// Glide forbids starting a load from inside this callback.
					holder.posterImage.post(new Runnable() {
						@Override
						public void run() {
							if (holder.boundItem == item) findArtwork(holder, item);
						}
					});
				}
				return false;
			}

			@Override
			public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
				return false;
			}
		})
		.into(holder.posterImage);
	}

	private void findArtwork(final CwViewHolder holder, final ContinueWatchingItem item) {
		ContinueWatchingArtwork.find(holder.itemView.getContext(), item, new ContinueWatchingArtwork.Listener() {
			@Override
			public void onFound() {
				// The card may have been recycled for another title meanwhile.
				if (holder.boundItem == item && holder.itemView.isAttachedToWindow()) {
					loadArtwork(holder, item, false);
				}
			}
		});
	}

	public static class CwViewHolder extends RecyclerView.ViewHolder {
		ContinueWatchingItem boundItem;
		ImageView posterImage;
		TextView title;
		TextView progressText;
		TextView removeButton;
		ProgressBar progressBar;

		public CwViewHolder(@NonNull View itemView) {
			super(itemView);

			posterImage = itemView.findViewById(R.id.cwPosterImage);
			title = itemView.findViewById(R.id.cwTitle);
			progressText = itemView.findViewById(R.id.cwProgressText);
			progressBar = itemView.findViewById(R.id.cwProgressBar);
			removeButton = itemView.findViewById(R.id.cwRemoveButton);
		}
	}

	private void configureTvFocus(
	@NonNull final CwViewHolder holder
	) {

		final boolean tv =
		isTvDevice(
		holder.itemView.getContext()
		);


		/*
		 * The card itself behaves like a normal Streamix poster.
		 */
		holder.itemView.setClickable(
		true
		);

		holder.itemView.setFocusable(
		tv
		);

		holder.itemView.setFocusableInTouchMode(
		false
		);


		/*
		 * Remove is a second focus target beneath the movie card.
		 */
		holder.removeButton.setClickable(
		true
		);

		holder.removeButton.setFocusable(
		tv
		);

		holder.removeButton.setFocusableInTouchMode(
		false
		);


		/*
		 * When Android enters this RecyclerView item,
		 * prefer the movie card itself before its Remove child.
		 */
		if (
		holder.itemView
		instanceof ViewGroup
		) {

			((ViewGroup) holder.itemView)
			.setDescendantFocusability(
			ViewGroup.FOCUS_BEFORE_DESCENDANTS
			);
		}


		if (!tv) {

			holder.itemView.setOnKeyListener(
			null
			);

			holder.removeButton.setOnKeyListener(
			null
			);

			return;
		}


		// ============================================================
		// MOVIE CARD DPAD
		// ============================================================

		holder.itemView.setOnKeyListener(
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


				if (
				keyCode
				== KeyEvent.KEYCODE_DPAD_LEFT
				) {

					return focusAdjacentContinueWatching(
					holder,
					-1,
					false
					);
				}


				if (
				keyCode
				== KeyEvent.KEYCODE_DPAD_RIGHT
				) {

					return focusAdjacentContinueWatching(
					holder,
					1,
					false
					);
				}


				/*
				 * DOWN enters this item's Remove control.
				 */
				if (
				keyCode
				== KeyEvent.KEYCODE_DPAD_DOWN
				) {

					if (
					holder.removeButton
					.getVisibility()
					== View.VISIBLE
					&& holder.removeButton
					.isEnabled()
					) {

						holder.removeButton
						.requestFocus();

						return true;
					}
				}


				/*
				 * UP is intentionally not consumed.
				 *
				 * Android can return toward the previous
				 * Home section / hero.
				 */
				return false;
			}
		}
		);


		// ============================================================
		// REMOVE BUTTON DPAD
		// ============================================================

		holder.removeButton.setOnKeyListener(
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


				/*
				 * UP returns to the movie directly above it.
				 */
				if (
				keyCode
				== KeyEvent.KEYCODE_DPAD_UP
				) {

					holder.itemView
					.requestFocus();

					return true;
				}


				/*
				 * LEFT/RIGHT remain in the Remove lane.
				 */
				if (
				keyCode
				== KeyEvent.KEYCODE_DPAD_LEFT
				) {

					return focusAdjacentContinueWatching(
					holder,
					-1,
					true
					);
				}


				if (
				keyCode
				== KeyEvent.KEYCODE_DPAD_RIGHT
				) {

					return focusAdjacentContinueWatching(
					holder,
					1,
					true
					);
				}


				/*
				 * DOWN is left to Android so the user may
				 * continue into the section below.
				 */
				return false;
			}
		}
		);
	}


	private boolean focusAdjacentContinueWatching(
	@NonNull CwViewHolder holder,
	int direction,
	final boolean removeLane
	) {

		int currentPosition =
		holder.getAdapterPosition();


		if (
		currentPosition
		== RecyclerView.NO_POSITION
		) {
			return false;
		}


		final int targetPosition =
		currentPosition
		+ direction;


		if (
		targetPosition < 0
		|| targetPosition
		>= getItemCount()
		) {

			/*
			 * At the edge, don't artificially trap focus.
			 *
			 * Android can then perform normal TV navigation,
			 * just like the poster rows.
			 */
			return false;
		}


		if (
		!(holder.itemView.getParent()
		instanceof RecyclerView)
		) {
			return false;
		}


		final RecyclerView recyclerView =
		(RecyclerView)
		holder.itemView
		.getParent();


		recyclerView.scrollToPosition(
		targetPosition
		);


		recyclerView.postDelayed(
		new Runnable() {
			@Override
			public void run() {

				RecyclerView.ViewHolder
				targetHolder =
				recyclerView
				.findViewHolderForAdapterPosition(
				targetPosition
				);


				if (
				!(targetHolder
				instanceof CwViewHolder)
				) {
					return;
				}


				CwViewHolder cwHolder =
				(CwViewHolder)
				targetHolder;


				View targetView =
				removeLane
				? cwHolder.removeButton
				: cwHolder.itemView;


				if (
				targetView != null
				&& targetView
				.getVisibility()
				== View.VISIBLE
				&& targetView
				.isEnabled()
				) {

					targetView
					.requestFocus();
				}
			}
		},
		35L
		);


		/*
		 * We already took responsibility for this DPAD event.
		 */
		return true;
	}
}
