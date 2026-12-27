package org.mayweb.streamix;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.app.ActivityOptionsCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;

import androidx.annotation.Nullable;

import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

public class PosterAdapter
extends RecyclerView.Adapter<PosterAdapter.PosterViewHolder> {
	
	public static final int STYLE_STANDARD = 0;
	public static final int STYLE_PROVIDER_SPOTLIGHT = 1;

	private final List<Movie> movieList;
	
	private final Set<String> animatedItems = new HashSet<>();
	
	private OnPosterFocusListener focusListener;
	private final boolean useShimmer;
	private final int cardStyle;
	
	public interface OnPosterFocusListener {
		void onPosterFocused(Movie movie);
	}
	
	public PosterAdapter(List<Movie> movieList) {
		this(
		movieList,
		null,
		false
		);
	}
	
	
	public PosterAdapter(
	List<Movie> movieList,
	OnPosterFocusListener focusListener
	) {
		this(
		movieList,
		focusListener,
		false
		);
	}
	
	
	public PosterAdapter(
	List<Movie> movieList,
	boolean useShimmer
	) {
		this(
		movieList,
		null,
		useShimmer
		);
	}
	
	
	public PosterAdapter(
	List<Movie> movieList,
	OnPosterFocusListener focusListener,
	boolean useShimmer
	) {
		this(
		movieList,
		focusListener,
		useShimmer,
		STYLE_STANDARD
		);
	}


	public PosterAdapter(
	List<Movie> movieList,
	OnPosterFocusListener focusListener,
	boolean useShimmer,
	int cardStyle
	) {
		this.movieList =
		movieList;
		
		this.focusListener =
		focusListener;
		
		this.useShimmer =
		useShimmer;

		this.cardStyle =
		cardStyle;
	}
	
	
	
	public void setOnPosterFocusListener(
	OnPosterFocusListener focusListener
	) {
		this.focusListener = focusListener;
	}
	
	@NonNull
	@Override
	public PosterViewHolder onCreateViewHolder(
	@NonNull ViewGroup parent,
	int viewType
	) {
		int layoutRes =
		cardStyle == STYLE_PROVIDER_SPOTLIGHT
		? R.layout.item_provider_spotlight
		: R.layout.item_poster;


		View view = LayoutInflater
		.from(parent.getContext())
		.inflate(layoutRes, parent, false);


		/*
		 * Mobile card geometry is derived from the actual viewport.
		 *
		 * Standard shelf: 25.5% of screen width, 2:3 poster ratio.
		 * Spotlight shelf: 43.5% of screen width, 1:2 tall ratio.
		 * Both styles use the same 1.8% inter-card gap.
		 *
		 * TV keeps its resource-defined sizes/focus geometry.
		 */
		applyResponsiveMobileCardLayout(
		parent,
		view
		);


		return new PosterViewHolder(view);
	}


	private void applyResponsiveMobileCardLayout(
	@NonNull ViewGroup parent,
	@NonNull View view
	) {
		Context context =
		parent.getContext();


		if (isTvPosterLayout(context)) {
			return;
		}


		int viewportWidth =
		parent.getWidth();


		if (viewportWidth <= 0) {
			viewportWidth =
			context
			.getResources()
			.getDisplayMetrics()
			.widthPixels;
		}


		if (viewportWidth <= 0) {
			return;
		}


		boolean spotlight =
		cardStyle == STYLE_PROVIDER_SPOTLIGHT;


		float widthFraction =
		spotlight
		? 0.435f
		: 0.255f;


		float heightMultiplier =
		spotlight
		? 2.0f
		: 1.5f;


		int cardWidth =
		Math.max(
		1,
		Math.round(
		viewportWidth * widthFraction
		)
		);


		int cardHeight =
		Math.max(
		1,
		Math.round(
		cardWidth * heightMultiplier
		)
		);


		/*
		 * Use one proportional gap for BOTH large and normal shelves.
		 * This removes the visibly wider gap the spotlight cards had.
		 */
		int cardGap =
		Math.max(
		1,
		Math.round(
		viewportWidth * 0.018f
		)
		);


		ViewGroup.LayoutParams rawParams =
		view.getLayoutParams();


		RecyclerView.LayoutParams params;


		if (
		rawParams
		instanceof RecyclerView.LayoutParams
		) {
			params =
			(RecyclerView.LayoutParams) rawParams;
		} else {
			params =
			new RecyclerView.LayoutParams(
			cardWidth,
			cardHeight
			);
		}


		params.width =
		cardWidth;


		params.height =
		cardHeight;


		/* Preserve any vertical margins while normalising horizontal gap. */
		params.leftMargin = 0;
		params.rightMargin = cardGap;


		if (Build.VERSION.SDK_INT >= 17) {
			params.setMarginStart(0);
			params.setMarginEnd(cardGap);
		}


		view.setLayoutParams(
		params
		);
	}

	@Override
	public void onBindViewHolder(
	@NonNull final PosterViewHolder holder,
	int position
	) {
		if (movieList == null || position < 0 || position >= movieList.size()) {
			return;
		}
		
		final Movie movie = movieList.get(position);
		
		if (movie == null) {
			resetEmptyHolder(holder);
			return;
		}
		
		final String mediaType = normalizeMediaType(movie.getMediaType());
		
		final String transitionName =
		"poster_"
		+ mediaType
		+ "_"
		+ movie.getTmdbId();
		
		configureItemView(holder);
		bindPosterImage(holder, movie);
		bindTransitionName(holder, transitionName);
		bindBadges(holder, movie);
		bindFocusListener(holder, movie);
		bindClickListener(holder, movie, mediaType, transitionName);
		
		/*
* Enable this block when you want the first-load poster animation.
*
* String animationKey =
*         mediaType + "_" + movie.getTmdbId();
*
* if (!animatedItems.contains(animationKey)) {
*     animatedItems.add(animationKey);
*     animatePosterItem(holder.itemView);
* } else {
*     resetItemAnimationState(holder.itemView);
* }
*/		
	}
	
	private void configureItemView(
	@NonNull PosterViewHolder holder
	) {
		holder.itemView.setFocusable(true);
		holder.itemView.setFocusableInTouchMode(false);
		holder.itemView.setClickable(true);


		Context context =
		holder.itemView.getContext();


		int inset;


		if (
		cardStyle == STYLE_PROVIDER_SPOTLIGHT
		&& !isTvPosterLayout(context)
		) {

			/*
			 * Let the Netflix-style poster artwork occupy the complete
			 * responsive card bounds on mobile.
			 */
			inset = 0;

		} else {

			inset =
			dpToPx(
			context,
			isTvPosterLayout(context)
			? 4
			: 1
			);
		}


		holder.itemView.setPadding(
		inset,
		inset,
		inset,
		inset
		);


		applyPosterCornerClipping(
		holder,
		context
		);


		holder.itemView.setAlpha(1.0f);
		holder.itemView.setScaleX(1.0f);
		holder.itemView.setScaleY(1.0f);
		holder.itemView.setTranslationY(0.0f);
	}

	private void applyPosterCornerClipping(
	@NonNull PosterViewHolder holder,
	@NonNull Context context
	) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
			return;
		}


		/*
		 * The spotlight skeleton was already rounded in the layout,
		 * but the loaded ImageView was not clipped. Give the actual
		 * poster and its skeleton the same outline so the corner shape
		 * does not change when loading finishes.
		 */
		final int radius =
		dpToPx(
		context,
		cardStyle == STYLE_PROVIDER_SPOTLIGHT
		? 8
		: 7
		);


		applyRoundedOutline(
		holder.posterImage,
		radius
		);


		if (holder.posterSkeleton != null) {
			applyRoundedOutline(
			holder.posterSkeleton,
			radius
			);
		}


		/*
		 * The standard item root is already a CardView. The spotlight
		 * root can be a plain container, so clip that root as well.
		 */
		if (cardStyle == STYLE_PROVIDER_SPOTLIGHT) {
			applyRoundedOutline(
			holder.itemView,
			radius
			);
		}
	}


	private void applyRoundedOutline(
	@NonNull final View target,
	final int radius
	) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
			return;
		}


		target.setOutlineProvider(
		new ViewOutlineProvider() {
			@Override
			public void getOutline(
			View view,
			Outline outline
			) {
				outline.setRoundRect(
				0,
				0,
				Math.max(1, view.getWidth()),
				Math.max(1, view.getHeight()),
				radius
				);
			}
		}
		);


		target.setClipToOutline(
		true
		);
	}


	private boolean isTvPosterLayout(Context context) {
		if (context == null) return false;
		try {
			return context.getResources().getBoolean(
			R.bool.enable_tv_remote_focus_shortcuts
			);
		} catch (Exception ignored) {
			return false;
		}
	}

	private int dpToPx(Context context, int dp) {
		if (context == null) return dp;
		return (int) (dp * context.getResources().getDisplayMetrics().density + 0.5f);
	}
	
	private void bindPosterImage(
	@NonNull final PosterViewHolder holder,
	@NonNull Movie movie
	) {
		
		final Context context =
		holder.posterImage
		.getContext();
		
		
		final String posterUrl =
		safeValue(
		movie.getPosterUrl()
		);
		
		
		final String bindingKey =
		normalizeMediaType(
		movie.getMediaType()
		)
		+ "_"
		+ movie.getTmdbId()
		+ "_"
		+ posterUrl;
		
		
		holder.boundImageKey =
		bindingKey;
		
		
		// ============================================================
		// RESET OLD RECYCLED CONTENT
		// ============================================================
		
		Glide.with(context)
		.clear(
		holder.posterImage
		);
		
		
		holder.posterImage
		.animate()
		.cancel();
		
		
		if (holder.posterSkeleton != null) {
			
			holder.posterSkeleton
			.animate()
			.cancel();
		}
		
		
		holder.posterImage
		.setBackgroundColor(
		Color.TRANSPARENT
		);
		
		
		// ============================================================
		// SHIMMER MODE
		// ============================================================
		
		if (useShimmer) {
			
			/*
* Real poster stays hidden until Glide has an actual
* drawable ready.
*/			
			holder.posterImage
			.setImageDrawable(
			null
			);
			
			
			holder.posterImage
			.setAlpha(
			1f
			);
			
			
			holder.posterImage
			.setVisibility(
			View.INVISIBLE
			);
			
			
			if (holder.posterSkeleton != null) {
				
				holder.posterSkeleton
				.animate()
				.cancel();
				
				
				holder.posterSkeleton
				.setAlpha(
				1f
				);
				
				
				holder.posterSkeleton
				.setVisibility(
				View.VISIBLE
				);
				
				
				holder.posterSkeleton
				.startShimmer();
			}
			
			
			// ========================================================
			// NETWORK IMAGE
			// ========================================================
			
			if (!posterUrl.isEmpty()) {
				
				Glide.with(context)
				.load(
				posterUrl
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
						
						/*
* This holder may already have been
* recycled for another movie.
*/						
						if (
						!bindingKey.equals(
						holder.boundImageKey
						)
						) {
							
							/*
* Consume this old request.
* Never allow stale Glide output
* into a recycled poster.
*/							
							return true;
						}
						
						
						showPosterLoadFailure(
						holder,
						bindingKey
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
						!bindingKey.equals(
						holder.boundImageKey
						)
						) {
							
							return true;
						}
						
						
						/*
* IMPORTANT:
*
* Put the actual Glide resource into
* the ImageView FIRST.
*
* Only AFTER the drawable exists do
* we remove the shimmer.
*/						
						showLoadedPoster(
						holder,
						bindingKey,
						resource
						);
						
						
						/*
* We manually placed the drawable.
* Tell Glide that this request has
* been handled.
*/						
						return true;
					}
				}
				)
				.into(
				holder.posterImage
				);
				
				
				return;
			}
			
			
			// ========================================================
			// LOCAL POSTER
			// ========================================================
			
			if (
			movie.getPosterResId()
			!= 0
			) {
				
				holder.posterImage
				.setImageResource(
				movie.getPosterResId()
				);
				
				
				finishLocalPosterLoad(
				holder,
				bindingKey
				);
				
				
				return;
			}
			
			
			// ========================================================
			// NOTHING AVAILABLE
			// ========================================================
			
			showPosterLoadFailure(
			holder,
			bindingKey
			);
			
			
			return;
		}
		
		
		// ============================================================
		// NON-SHIMMER MODE
		// ============================================================
		
		if (holder.posterSkeleton != null) {
			
			holder.posterSkeleton
			.animate()
			.cancel();
			
			
			holder.posterSkeleton
			.stopShimmer();
			
			
			holder.posterSkeleton
			.setVisibility(
			View.GONE
			);
			
			
			holder.posterSkeleton
			.setAlpha(
			1f
			);
		}
		
		
		holder.posterImage
		.setVisibility(
		View.VISIBLE
		);
		
		
		holder.posterImage
		.setAlpha(
		1f
		);
		
		
		if (!posterUrl.isEmpty()) {
			
			Glide.with(context)
			.load(
			posterUrl
			)
			.placeholder(
			R.drawable.poster_placeholder_1
			)
			.error(
			R.drawable.poster_placeholder_1
			)
			.centerCrop()
			.dontAnimate()
			.into(
			holder.posterImage
			);
			
			
			return;
		}
		
		
		if (
		movie.getPosterResId()
		!= 0
		) {
			
			holder.posterImage
			.setImageResource(
			movie.getPosterResId()
			);
			
			
			return;
		}
		
		
		holder.posterImage
		.setImageResource(
		R.drawable.poster_placeholder_1
		);
	}
	
	private void bindTransitionName(
	@NonNull PosterViewHolder holder,
	@NonNull String transitionName
	) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			holder.posterImage.setTransitionName(transitionName);
		}
	}
	
	private void bindBadges(
	@NonNull PosterViewHolder holder,
	@NonNull Movie movie
	) {
		if (cardStyle == STYLE_PROVIDER_SPOTLIGHT) {
			holder.posterBadge.setText("");
			holder.posterBadge.setVisibility(View.GONE);
			holder.qualityBadge.setText("");
			holder.qualityBadge.setVisibility(View.GONE);
			return;
		}


		bindReleaseBadge(holder, movie);
		bindQualityBadge(holder, movie);
	}
	
	private void bindReleaseBadge(
	@NonNull PosterViewHolder holder,
	@NonNull Movie movie
	) {
		String badgeText = safeValue(movie.getBadgeText());
		
		String releaseDate = safeValue(movie.getReleaseDate());
		
		if (badgeText.isEmpty() && isFutureReleaseDate(releaseDate)) {
			badgeText = "Soon";
		}
		
		if (!badgeText.isEmpty()) {
			holder.posterBadge.setText(badgeText);
			holder.posterBadge.setVisibility(View.VISIBLE);
		} else {
			holder.posterBadge.setText("");
			holder.posterBadge.setVisibility(View.GONE);
		}
	}
	
	private void bindQualityBadge(
	@NonNull PosterViewHolder holder,
	@NonNull Movie movie
	) {
		String qualityText = safeValue(movie.getQualityText());
		
		if (qualityText.isEmpty()) {
			qualityText = getSavedQuality(
			holder.itemView.getContext(),
			movie
			);
		}
		
		if (!qualityText.isEmpty()) {
			holder.qualityBadge.setText(qualityText);
			holder.qualityBadge.setVisibility(View.VISIBLE);
		} else {
			holder.qualityBadge.setText("");
			holder.qualityBadge.setVisibility(View.GONE);
		}
	}
	
	private void bindFocusListener(
	@NonNull PosterViewHolder holder,
	@NonNull final Movie movie
	) {
		holder.itemView.setOnFocusChangeListener(
		new View.OnFocusChangeListener() {
			@Override
			public void onFocusChange(
			View view,
			boolean hasFocus
			) {
				if (
				cardStyle == STYLE_PROVIDER_SPOTLIGHT
				&& isTvPosterLayout(view.getContext())
				) {
					view.animate()
					.scaleX(hasFocus ? 1.055f : 1.0f)
					.scaleY(hasFocus ? 1.055f : 1.0f)
					.setDuration(140L)
					.start();
				}


				if (hasFocus && focusListener != null) {
					focusListener.onPosterFocused(movie);
				}
			}
		}
		);
	}
	
	private void bindClickListener(
	@NonNull PosterViewHolder holder,
	@NonNull final Movie movie,
	@NonNull final String mediaType,
	@NonNull final String transitionName
	) {
		holder.itemView.setOnClickListener(
		new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				handlePosterClick(
				view,
				holder,
				movie,
				mediaType,
				transitionName
				);
			}
		}
		);
		
		/*
* Uncomment this when you want long-press debug copying.
*
* holder.itemView.setOnLongClickListener(
*         new View.OnLongClickListener() {
*             @Override
*             public boolean onLongClick(View view) {
*                 copyMovieToClipboard(
*                         view.getContext(),
*                         movie
*                 );
*
*                 return true;
*             }
*         }
* );
*/		
	}
	
	private void handlePosterClick(
	@NonNull View view,
	@NonNull PosterViewHolder holder,
	@NonNull Movie movie,
	@NonNull String mediaType,
	@NonNull String transitionName
	) {
		Context context = view.getContext();
		
		if (movie.getTmdbId() == 0) {
			String message = safeValue(movie.getTitle());
			
			if (message.isEmpty()) {
				message = "Media information is unavailable";
			}
			
			Toast.makeText(
			context,
			message,
			Toast.LENGTH_SHORT
			).show();
			
			return;
		}
		
		if ("person".equalsIgnoreCase(mediaType)) {
			showPersonInformation(context, movie);
			return;
		}
		
		if (!"movie".equalsIgnoreCase(mediaType)
		&& !"tv".equalsIgnoreCase(mediaType)) {
			
			Toast.makeText(
			context,
			"Unsupported media type",
			Toast.LENGTH_SHORT
			).show();
			
			return;
		}
		
		openDetailsActivity(
		context,
		holder,
		movie,
		mediaType,
		transitionName
		);
	}
	
	private void showPersonInformation(
	@NonNull Context context,
	@NonNull Movie movie
	) {
		String title = safeValue(movie.getTitle());
		String overview = safeValue(movie.getOverview());
		
		StringBuilder message = new StringBuilder();
		
		if (!title.isEmpty()) {
			message.append(title);
		}
		
		if (!overview.isEmpty()) {
			if (message.length() > 0) {
				message.append("\n");
			}
			
			message.append(overview);
		}
		
		if (message.length() == 0) {
			message.append("Person information unavailable");
		}
		
		Toast.makeText(
		context,
		message.toString(),
		Toast.LENGTH_LONG
		).show();
	}
	
	private void openDetailsActivity(
	@NonNull Context context,
	@NonNull PosterViewHolder holder,
	@NonNull Movie movie,
	@NonNull String mediaType,
	@NonNull String transitionName
	) {
		String releaseDate = safeValue(movie.getReleaseDate());
		String releaseYear = getReleaseYear(releaseDate);
		
		Intent intent = new Intent(
		context,
		DetailsActivity.class
		);
		
		intent.putExtra(
		"media_id",
		movie.getTmdbId()
		);
		
		intent.putExtra(
		"media_type",
		mediaType
		);
		
		intent.putExtra(
		"title",
		safeValue(movie.getTitle())
		);
		
		intent.putExtra(
		"overview",
		safeValue(movie.getOverview())
		);
		
		intent.putExtra(
		"poster_url",
		safeValue(movie.getPosterUrl())
		);
		
		intent.putExtra(
		"backdrop_url",
		safeValue(movie.getBackdropUrl())
		);
		
		/*
* For movies this represents TMDb's release_date.
* For TV shows this represents TMDb's first_air_date.
*
* Your Movie parser should normalize both TMDb fields into
* Movie.getReleaseDate().
*/		
		intent.putExtra(
		"release_date",
		releaseDate
		);
		
		intent.putExtra(
		"release_year",
		releaseYear
		);
		
		intent.putExtra(
		"transition_name",
		transitionName
		);
		
		startDetailsActivity(
		context,
		holder,
		intent,
		transitionName
		);
	}
	
	private void startDetailsActivity(
	@NonNull Context context,
	@NonNull PosterViewHolder holder,
	@NonNull Intent intent,
	@NonNull String transitionName
	) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
		&& context instanceof Activity) {
			
			Activity activity = (Activity) context;
			
			Bundle options = ActivityOptionsCompat
			.makeSceneTransitionAnimation(
			activity,
			holder.posterImage,
			transitionName
			)
			.toBundle();
			
			activity.startActivity(intent, options);
		} else {
			context.startActivity(intent);
		}
	}
	
	private String normalizeMediaType(String mediaType) {
		String normalized = safeValue(mediaType).toLowerCase(Locale.US);
		
		if ("tv_show".equals(normalized)
		|| "tvshow".equals(normalized)
		|| "series".equals(normalized)
		|| "show".equals(normalized)) {
			
			return "tv";
		}
		
		if ("film".equals(normalized)) {
			return "movie";
		}
		
		if ("person".equals(normalized)) {
			return "person";
		}
		
		if ("tv".equals(normalized)) {
			return "tv";
		}
		
		return "movie";
	}
	
	private String getReleaseYear(String releaseDate) {
		String date = safeValue(releaseDate);
		
		if (date.length() >= 4) {
			String year = date.substring(0, 4);
			
			if (year.matches("\\d{4}")) {
				return year;
			}
		}
		
		return "";
	}
	
	private void copyMovieToClipboard(
	Context context,
	Movie movie
	) {
		if (context == null || movie == null) {
			return;
		}
		
		String mediaType = normalizeMediaType(
		movie.getMediaType()
		);
		
		String releaseDate = safeValue(
		movie.getReleaseDate()
		);
		
		String releaseYear = getReleaseYear(
		releaseDate
		);
		
		StringBuilder builder = new StringBuilder();
		
		builder.append("{\n");
		
		builder.append("  \"tmdbId\": ")
		.append(movie.getTmdbId())
		.append(",\n");
		
		builder.append("  \"mediaType\": \"")
		.append(safe(mediaType))
		.append("\",\n");
		
		builder.append("  \"title\": \"")
		.append(safe(movie.getTitle()))
		.append("\",\n");
		
		builder.append("  \"overview\": \"")
		.append(safe(movie.getOverview()))
		.append("\",\n");
		
		builder.append("  \"posterUrl\": \"")
		.append(safe(movie.getPosterUrl()))
		.append("\",\n");
		
		builder.append("  \"backdropUrl\": \"")
		.append(safe(movie.getBackdropUrl()))
		.append("\",\n");
		
		builder.append("  \"releaseDate\": \"")
		.append(safe(releaseDate))
		.append("\",\n");
		
		builder.append("  \"releaseYear\": \"")
		.append(safe(releaseYear))
		.append("\",\n");
		
		builder.append("  \"rating\": ")
		.append(movie.getRating())
		.append("\n");
		
		builder.append("}");
		
		ClipboardManager clipboard =
		(ClipboardManager) context.getSystemService(
		Context.CLIPBOARD_SERVICE
		);
		
		if (clipboard == null) {
			Toast.makeText(
			context,
			"Clipboard unavailable",
			Toast.LENGTH_SHORT
			).show();
			
			return;
		}
		
		ClipData clip = ClipData.newPlainText(
		"Streamix Media Debug Data",
		builder.toString()
		);
		
		clipboard.setPrimaryClip(clip);
		
		Toast.makeText(
		context,
		"Media data copied",
		Toast.LENGTH_SHORT
		).show();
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
	
	private String safeValue(String value) {
		if (value == null) {
			return "";
		}
		
		return value.trim();
	}
	
	@Override
	public int getItemCount() {
		return movieList == null ? 0 : movieList.size();
	}
	
	@Override
	public void onViewRecycled(
	@NonNull PosterViewHolder holder
	) {
		super.onViewRecycled(holder);
		
		Glide.with(holder.posterImage.getContext())
		.clear(holder.posterImage);
		
		holder.boundImageKey = "";
		
		holder.posterImage
		.animate()
		.cancel();
		
		holder.posterImage
		.setAlpha(1f);
		
		holder.posterImage
		.setVisibility(View.VISIBLE);
		
		holder.posterImage
		.setBackgroundColor(
		Color.TRANSPARENT
		);
		
		
		holder.posterSkeleton
		.animate()
		.cancel();
		
		holder.posterSkeleton
		.stopShimmer();
		
		holder.posterSkeleton
		.setAlpha(1f);
		
		holder.posterSkeleton
		.setVisibility(View.GONE);
		
		holder.itemView.setOnClickListener(null);
		holder.itemView.setOnLongClickListener(null);
		holder.itemView.setOnFocusChangeListener(null);
		
		holder.posterBadge.setText("");
		holder.posterBadge.setVisibility(View.GONE);
		
		holder.qualityBadge.setText("");
		holder.qualityBadge.setVisibility(View.GONE);
		
		resetItemAnimationState(holder.itemView);
	}
	
	private void resetEmptyHolder(
	@NonNull PosterViewHolder holder
	) {
		Glide.with(holder.posterImage.getContext())
		.clear(holder.posterImage);
		
		holder.posterImage.setImageResource(
		R.drawable.poster_placeholder_1
		);
		
		holder.posterBadge.setText("");
		holder.posterBadge.setVisibility(View.GONE);
		
		holder.qualityBadge.setText("");
		holder.qualityBadge.setVisibility(View.GONE);
		
		holder.itemView.setOnClickListener(null);
		holder.itemView.setOnLongClickListener(null);
		holder.itemView.setOnFocusChangeListener(null);
		
		resetItemAnimationState(holder.itemView);
	}
	
	private void animatePosterItem(View itemView) {
		itemView.setScaleX(0.82f);
		itemView.setScaleY(0.82f);
		itemView.setAlpha(0.0f);
		itemView.setTranslationY(25.0f);
		
		ObjectAnimator scaleX = ObjectAnimator.ofFloat(
		itemView,
		"scaleX",
		0.82f,
		1.0f
		);
		
		ObjectAnimator scaleY = ObjectAnimator.ofFloat(
		itemView,
		"scaleY",
		0.82f,
		1.0f
		);
		
		ObjectAnimator alpha = ObjectAnimator.ofFloat(
		itemView,
		"alpha",
		0.0f,
		1.0f
		);
		
		ObjectAnimator translateY = ObjectAnimator.ofFloat(
		itemView,
		"translationY",
		25.0f,
		0.0f
		);
		
		AnimatorSet animatorSet = new AnimatorSet();
		
		animatorSet.playTogether(
		scaleX,
		scaleY,
		alpha,
		translateY
		);
		
		animatorSet.setDuration(260);
		animatorSet.setInterpolator(
		new DecelerateInterpolator()
		);
		
		animatorSet.start();
	}
	
	private void resetItemAnimationState(View itemView) {
		itemView.animate().cancel();
		
		itemView.setScaleX(1.0f);
		itemView.setScaleY(1.0f);
		itemView.setAlpha(1.0f);
		itemView.setTranslationY(0.0f);
	}
	
	private String getSavedQuality(
	Context context,
	Movie movie
	) {
		if (context == null
		|| movie == null
		|| movie.getTmdbId() == 0) {
			
			return "";
		}
		
		SharedPreferences preferences =
		context.getSharedPreferences(
		"StreamQuality",
		Context.MODE_PRIVATE
		);
		
		String mediaType = normalizeMediaType(
		movie.getMediaType()
		);
		
		String key = mediaType + "_" + movie.getTmdbId();
		
		return safeValue(
		preferences.getString(key, "")
		);
	}
	
	private boolean isFutureReleaseDate(String releaseDate) {
		String dateText = safeValue(releaseDate);
		
		if (dateText.isEmpty()) {
			return false;
		}
		
		try {
			SimpleDateFormat format = new SimpleDateFormat(
			"yyyy-MM-dd",
			Locale.US
			);
			
			format.setLenient(false);
			
			Date releaseDateValue = format.parse(dateText);
			
			Calendar todayCalendar = Calendar.getInstance();
			
			todayCalendar.set(
			Calendar.HOUR_OF_DAY,
			0
			);
			
			todayCalendar.set(
			Calendar.MINUTE,
			0
			);
			
			todayCalendar.set(
			Calendar.SECOND,
			0
			);
			
			todayCalendar.set(
			Calendar.MILLISECOND,
			0
			);
			
			Date today = todayCalendar.getTime();
			
			return releaseDateValue != null
			&& releaseDateValue.after(today);
			
		} catch (Exception exception) {
			return false;
		}
	}
	
	static class PosterViewHolder
	extends RecyclerView.ViewHolder {
		
		final ImageView posterImage;
		
		final SkeletonShimmerView posterSkeleton;
		
		final TextView posterBadge;
		final TextView qualityBadge;
		
		String boundImageKey = "";
		
		PosterViewHolder(
		@NonNull View itemView
		) {
			super(itemView);
			
			posterImage = itemView.findViewById(
			R.id.posterImage
			);
			
			posterSkeleton =
			itemView.findViewById(
			R.id.posterSkeleton
			);
			
			posterBadge = itemView.findViewById(
			R.id.posterBadge
			);
			
			qualityBadge = itemView.findViewById(
			R.id.qualityBadge
			);
		}
	}
	
	private void showLoadedPoster(
	@NonNull PosterViewHolder holder,
	@NonNull String bindingKey,
	@NonNull Drawable resource
	) {
		
		if (
		!bindingKey.equals(
		holder.boundImageKey
		)
		) {
			
			return;
		}
		
		
		// ============================================================
		// REAL IMAGE FIRST
		// ============================================================
		
		holder.posterImage
		.animate()
		.cancel();
		
		
		holder.posterImage
		.setImageDrawable(
		resource
		);
		
		
		holder.posterImage
		.setBackgroundColor(
		Color.TRANSPARENT
		);
		
		
		holder.posterImage
		.setAlpha(
		1f
		);
		
		
		holder.posterImage
		.setVisibility(
		View.VISIBLE
		);
		
		
		// ============================================================
		// THEN REMOVE SHIMMER
		// ============================================================
		
		if (holder.posterSkeleton != null) {
			
			holder.posterSkeleton
			.animate()
			.cancel();
			
			
			holder.posterSkeleton
			.stopShimmer();
			
			
			/*
* Do not depend on withEndAction() here.
*
* Image is already loaded, so skeleton can disappear
* immediately and safely.
*/			
			holder.posterSkeleton
			.setVisibility(
			View.GONE
			);
			
			
			holder.posterSkeleton
			.setAlpha(
			1f
			);
		}
	}
	
	private void showPosterLoadFailure(
	@NonNull PosterViewHolder holder,
	@NonNull String bindingKey
	) {
		
		if (
		!bindingKey.equals(
		holder.boundImageKey
		)
		) {
			
			return;
		}
		
		
		if (holder.posterSkeleton != null) {
			
			holder.posterSkeleton
			.animate()
			.cancel();
			
			
			holder.posterSkeleton
			.stopShimmer();
			
			
			holder.posterSkeleton
			.setVisibility(
			View.GONE
			);
			
			
			holder.posterSkeleton
			.setAlpha(
			1f
			);
		}
		
		
		holder.posterImage
		.animate()
		.cancel();
		
		
		holder.posterImage
		.setVisibility(
		View.VISIBLE
		);
		
		
		holder.posterImage
		.setAlpha(
		1f
		);
		
		
		holder.posterImage
		.setImageDrawable(
		null
		);
		
		
		holder.posterImage
		.setBackgroundColor(
		Color.parseColor(
		"#151515"
		)
		);
	}
	
	private void finishLocalPosterLoad(
	@NonNull PosterViewHolder holder,
	@NonNull String bindingKey
	) {
		
		if (
		!bindingKey.equals(
		holder.boundImageKey
		)
		) {
			
			return;
		}
		
		
		holder.posterImage
		.animate()
		.cancel();
		
		
		holder.posterImage
		.setAlpha(
		1f
		);
		
		
		holder.posterImage
		.setVisibility(
		View.VISIBLE
		);
		
		
		if (holder.posterSkeleton != null) {
			
			holder.posterSkeleton
			.animate()
			.cancel();
			
			
			holder.posterSkeleton
			.stopShimmer();
			
			
			holder.posterSkeleton
			.setVisibility(
			View.GONE
			);
			
			
			holder.posterSkeleton
			.setAlpha(
			1f
			);
		}
	}
}
