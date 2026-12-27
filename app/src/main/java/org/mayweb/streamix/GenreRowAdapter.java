package org.mayweb.streamix;

import android.content.Intent;
import android.content.Context;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.ImageView;

import androidx.core.widget.ImageViewCompat;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import org.mayweb.streamix.youtube.YouTubeVideoAdapter;

public class GenreRowAdapter
extends RecyclerView.Adapter<GenreRowAdapter.RowViewHolder> {
	
	private final List<GenreRow> genreRows;
	
	private PosterAdapter.OnPosterFocusListener focusListener;
	
	/*
* false = normal Streamix placeholder behavior
* true  = skeleton shimmer behavior
*
* ProviderActivity will use true.
* Home can remain false until we redesign Home loading.
*/	
	private final boolean usePosterShimmer;
	
	
	// ============================================================
	// CONSTRUCTORS
	// ============================================================
	
	public GenreRowAdapter(
	List<GenreRow> genreRows
	) {
		
		this(
		genreRows,
		null,
		false
		);
	}
	
	
	public GenreRowAdapter(
	List<GenreRow> genreRows,
	PosterAdapter.OnPosterFocusListener focusListener
	) {
		
		this(
		genreRows,
		focusListener,
		false
		);
	}
	
	
	public GenreRowAdapter(
	List<GenreRow> genreRows,
	boolean usePosterShimmer
	) {
		
		this(
		genreRows,
		null,
		usePosterShimmer
		);
	}
	
	
	public GenreRowAdapter(
	List<GenreRow> genreRows,
	PosterAdapter.OnPosterFocusListener focusListener,
	boolean usePosterShimmer
	) {
		
		this.genreRows =
		genreRows;
		
		this.focusListener =
		focusListener;
		
		this.usePosterShimmer =
		usePosterShimmer;
	}
	
	
	// ============================================================
	// VIEW HOLDER
	// ============================================================
	
	@NonNull
	@Override
	public RowViewHolder onCreateViewHolder(
	@NonNull ViewGroup parent,
	int viewType
	) {
		
		View view =
		LayoutInflater
		.from(
		parent.getContext()
		)
		.inflate(
		R.layout.item_movie_row,
		parent,
		false
		);
		
		
		return new RowViewHolder(
		view
		);
	}
	
	
	// ============================================================
	// BIND
	// ============================================================
	
	@Override
	public void onBindViewHolder(
	@NonNull RowViewHolder holder,
	int position
	) {
		
		if (
		genreRows == null ||
		position < 0 ||
		position >= genreRows.size()
		) {
			return;
		}
		
		
		final GenreRow row =
		genreRows.get(
		position
		);
		
		
		if (row == null) {
			
			holder.rowTitle.getPaint().setShader(null);
			holder.rowTitle
			.setText("");
			
			holder.rowRecyclerView
			.setAdapter(null);
			
			return;
		}
		
		
		String rowTitle =
		row.getRowTitle();
		
		
		if (rowTitle == null) {
			rowTitle = "";
		}
		
		
		holder.rowTitle
		.setText(
		rowTitle
		);

		applyProfileRowTheme(holder, position);
		
		
		setupRowTitleClick(
		holder,
		row
		);
		
		
		setupInnerRecycler(
		holder,
		row
		);
	}
	
	

	// ============================================================
	// PROFILE-AWARE ROW VISUALS
	// ============================================================
	private void applyProfileRowTheme(
	@NonNull final RowViewHolder holder,
	final int position
	) {
		Context context = holder.itemView.getContext();
		boolean kids = context != null && StreamixSession.isSelectedProfileKids(context);

		/* RecyclerView holders are reused between profiles; always clear old state first. */
		holder.rowTitle.getPaint().setShader(null);
		holder.rowTitle.setTextColor(Color.WHITE);
		if (holder.rowArrow != null) {
			ImageViewCompat.setImageTintList(
				holder.rowArrow,
				ColorStateList.valueOf(Color.WHITE)
			);
		}

		if (!kids) return;

		final int[][] palettes = new int[][] {
			{Color.parseColor("#57E4FF"), Color.parseColor("#A98CFF")},
			{Color.parseColor("#A98CFF"), Color.parseColor("#FF78BC")},
			{Color.parseColor("#FF78BC"), Color.parseColor("#FFD36A")},
			{Color.parseColor("#57E4FF"), Color.parseColor("#FFD36A")}
		};
		final int[] palette = palettes[Math.abs(position) % palettes.length];

		holder.rowTitle.post(new Runnable() {
			@Override
			public void run() {
				if (holder.getAdapterPosition() != position) return;
				int width = holder.rowTitle.getWidth();
				if (width <= 0) width = holder.rowTitle.getMeasuredWidth();
				if (width <= 0) width = 280;
				LinearGradient gradient = new LinearGradient(
					0f,
					0f,
					(float) width,
					0f,
					palette[0],
					palette[1],
					Shader.TileMode.CLAMP
				);
				holder.rowTitle.getPaint().setShader(gradient);
				holder.rowTitle.invalidate();
			}
		});

		if (holder.rowArrow != null) {
			ImageViewCompat.setImageTintList(
				holder.rowArrow,
				ColorStateList.valueOf(palette[1])
			);
		}
	}

	// ============================================================
	// ROW TITLE / SEE ALL
	// ============================================================
	
	private void setupRowTitleClick(
	@NonNull RowViewHolder holder,
	@NonNull final GenreRow row
	) {
		
		// YouTube rows have no "See all" page, so no arrow (holders are reused: always set it).
		// Placeholder rows look dimmed until real content replaces them.
		holder.rowTitle.setAlpha(row.isSkeleton() ? 0.45f : 1f);
		if (holder.rowArrow != null) {
			holder.rowArrow.setVisibility(
				(isYouTubeRow(row) || row.isSkeleton()) ? View.GONE : View.VISIBLE);
		}
		if (isProviderSpotlightRow(row) || isYouTubeRow(row) || row.isSkeleton()) {
			holder.rowTitle.setClickable(false);
			holder.rowTitle.setFocusable(false);
			holder.rowTitle.setOnClickListener(null);
			return;
		}


		holder.rowTitle
		.setClickable(true);
		
		
		holder.rowTitle
		.setFocusable(true);
		
		
		holder.rowTitle
		.setOnClickListener(
		new View.OnClickListener() {
			
			@Override
			public void onClick(
			View view
			) {
				
				String title =
				row.getRowTitle();
				
				
				String key =
				resolveCategoryKey(
				title
				);
				
				
				Intent intent =
				new Intent(
				view.getContext(),
				SeeAllActivity.class
				);
				
				
				intent.putExtra(
				"category_title",
				title
				);
				
				
				intent.putExtra(
				"category_key",
				key
				);
				if (row.getCountryCode() != null) {
					intent.putExtra("category_key", "country_filter");
					intent.putExtra("country_code", row.getCountryCode());
					intent.putExtra("country_name", title);
					intent.putExtra(
						"country_media_type",
						row.getCountryMediaType() == null ? "movie" : row.getCountryMediaType());
				}
				
				
				view.getContext()
				.startActivity(
				intent
				);
			}
		}
		);
	}
	
	
	// ============================================================
	// INNER HORIZONTAL RECYCLER
	// ============================================================
	
	private void setupInnerRecycler(
	@NonNull RowViewHolder holder,
	@NonNull GenreRow row
	) {
		
		// ============================================================
		// ENSURE THE INNER MOVIE RAIL IS ALWAYS HORIZONTAL
		// ============================================================
		
		RecyclerView.LayoutManager currentLayoutManager =
		holder.rowRecyclerView
		.getLayoutManager();
		
		
		boolean needsHorizontalManager =
		true;
		
		
		if (
		currentLayoutManager
		instanceof LinearLayoutManager
		) {
			
			LinearLayoutManager linearLayoutManager =
			(LinearLayoutManager)
			currentLayoutManager;
			
			
			needsHorizontalManager =
			linearLayoutManager.getOrientation()
			!= LinearLayoutManager.HORIZONTAL;
		}
		
		
		if (needsHorizontalManager) {
			
			/*
* IMPORTANT:
*
* item_movie_row may already receive a default
* LinearLayoutManager from XML.
*
* A default LinearLayoutManager is VERTICAL.
*
* Therefore checking only:
*
*     getLayoutManager() == null
*
* is not enough.
*
* Every Streamix movie row must be horizontal.
*/			
			
			holder.rowRecyclerView
			.setLayoutManager(
			new LinearLayoutManager(
			holder.itemView.getContext(),
			LinearLayoutManager.HORIZONTAL,
			false
			)
			);
		}
		
		
		// ============================================================
		// RESPONSIVE MOBILE RAIL INSETS
		// ============================================================
		
		applyResponsiveRailInsets(
		holder
		);
		RecyclerView.LayoutManager innerManager =
			holder.rowRecyclerView.getLayoutManager();
		if (innerManager instanceof LinearLayoutManager) {
			// Prepare the first posters before the row scrolls into view.
			((LinearLayoutManager) innerManager).setInitialPrefetchItemCount(4);
		}
		// ============================================================
		// ONE-TIME / SAFE RECYCLERVIEW CONFIGURATION
		// ============================================================
		
		/*
		 * Standard rows and the large "Only on ..." spotlight row do not
		 * share the same item height. Allow this nested RecyclerView to
		 * remeasure when an outer row holder is reused for a different style.
		 */
		holder.rowRecyclerView
		.setHasFixedSize(
		false
		);
		
		
		holder.rowRecyclerView
		.setItemViewCacheSize(
		10
		);
		
		
		holder.rowRecyclerView
		.setNestedScrollingEnabled(
		false
		);
		
		
		holder.rowRecyclerView
		.setOverScrollMode(
		View.OVER_SCROLL_NEVER
		);
		
		
		holder.rowRecyclerView
		.setItemAnimator(
		null
		);
		
		
		holder.rowRecyclerView
		.setFocusable(
		false
		);
		
		
		holder.rowRecyclerView
		.setFocusableInTouchMode(
		false
		);
		
		
		holder.rowRecyclerView
		.setDescendantFocusability(
		ViewGroup.FOCUS_AFTER_DESCENDANTS
		);
		
		
		holder.rowRecyclerView
		.setPreserveFocusAfterLayout(
		true
		);
		
		


		// ============================================================
		// SAME GENRE ROW
		// ============================================================
		
		RecyclerView.Adapter currentAdapter =
		holder.rowRecyclerView
		.getAdapter();
		
		
		/*
* Same GenreRow + adapter already attached:
*
* Keep the existing PosterAdapter.
*
* This is the part that prevents Glide from restarting
* every poster request and prevents Android TV from losing
* the currently focused poster.
*/		
		if (
		holder.boundRow == row
		&& currentAdapter != null
		) {
			
			if (
			currentAdapter
			instanceof PosterAdapter
			) {
				
				((PosterAdapter) currentAdapter)
				.setOnPosterFocusListener(
				focusListener
				);
			}
			
			
			return;
		}
		
		
		// ============================================================
		// DIFFERENT ROW
		// ============================================================
		
		holder.boundRow = row;
		// Return the old cards to their own pool before this row changes type.
		holder.rowRecyclerView.setAdapter(null);
		if (row.isSkeleton()) {
			holder.rowRecyclerView.setRecycledViewPool(skeletonPool);
			holder.rowRecyclerView.setAdapter(
				new SkeletonRailAdapter(isTvRailLayout(holder.itemView.getContext())));
			return;
		}
		if (isPeopleRow(row)) {
			
			holder.rowRecyclerView.setRecycledViewPool(peoplePool);
			holder.rowRecyclerView
			.setAdapter(
			new SearchPersonAdapter(
			row.getMovies()
			)
			);
			
		} else if (isYouTubeRow(row)) {
			
			// YouTube rows use landscape 16:9 cards (not 2:3 posters).
			holder.rowRecyclerView.setRecycledViewPool(youtubePool);
			holder.rowRecyclerView
			.setAdapter(
			new YouTubeVideoAdapter(
			row.getMovies(),
			isTvRailLayout(holder.itemView.getContext())
			)
			);
			
		} else {
			
			int posterStyle =
			isProviderSpotlightRow(row)
			? PosterAdapter.STYLE_PROVIDER_SPOTLIGHT
			: PosterAdapter.STYLE_STANDARD;


			// One pool per poster style: views created for one row are reused by the
			// next row instead of being inflated again while scrolling sideways.
			holder.rowRecyclerView.setRecycledViewPool(
				posterStyle == PosterAdapter.STYLE_PROVIDER_SPOTLIGHT
					? spotlightPool
					: standardPool);
			holder.rowRecyclerView
			.setAdapter(
			new PosterAdapter(
			row.getMovies(),
			focusListener,
			usePosterShimmer,
			posterStyle
			)
			);
		}
	}

	private void applyResponsiveRailInsets(
	@NonNull RowViewHolder holder
	) {

		if (isTvRailLayout(holder.itemView.getContext())) {
			return;
		}

		int viewportWidth =
		holder.rowRecyclerView
		.getWidth();


		if (viewportWidth <= 0) {
			viewportWidth =
			holder.itemView
			.getResources()
			.getDisplayMetrics()
			.widthPixels;
		}


		if (viewportWidth <= 0) {
			return;
		}


		/* Roughly 12dp on a typical ~400dp phone, but scales with width. */
		int sideInset =
		Math.max(
		1,
		Math.round(
		viewportWidth * 0.030f
		)
		);


		holder.rowRecyclerView
		.setPadding(
		sideInset,
		holder.rowRecyclerView.getPaddingTop(),
		sideInset,
		holder.rowRecyclerView.getPaddingBottom()
		);


		ViewGroup.LayoutParams rawTitleParams =
		holder.rowTitle
		.getLayoutParams();


		if (
		rawTitleParams
		instanceof ViewGroup.MarginLayoutParams
		) {
			ViewGroup.MarginLayoutParams titleParams =
			(ViewGroup.MarginLayoutParams) rawTitleParams;


			titleParams.leftMargin =
			sideInset;


			if (android.os.Build.VERSION.SDK_INT >= 17) {
				titleParams.setMarginStart(
				sideInset
				);
			}


			holder.rowTitle
			.setLayoutParams(
			titleParams
			);
		}
	}

		// ============================================================
	// SHARED VIEW POOLS (smoother sideways scrolling)
	// ============================================================
	private final RecyclerView.RecycledViewPool standardPool = newPool(30);
	private final RecyclerView.RecycledViewPool spotlightPool = newPool(12);
	private final RecyclerView.RecycledViewPool youtubePool = newPool(14);
	private final RecyclerView.RecycledViewPool peoplePool = newPool(12);
	private final RecyclerView.RecycledViewPool skeletonPool = newPool(12);

	private static RecyclerView.RecycledViewPool newPool(int size) {
		RecyclerView.RecycledViewPool pool = new RecyclerView.RecycledViewPool();
		// None of these adapters override getItemViewType, so everything is type 0.
		pool.setMaxRecycledViews(0, size);
		return pool;
	}

	// ============================================================
	// SHIMMER PLACEHOLDER RAIL (YouTube rows while loading)
	// ============================================================
	private static final class SkeletonRailAdapter
			extends RecyclerView.Adapter<SkeletonRailAdapter.SkeletonHolder> {

		private final boolean tv;

		SkeletonRailAdapter(boolean tv) {
			this.tv = tv;
		}

		static final class SkeletonHolder extends RecyclerView.ViewHolder {
			SkeletonHolder(View view) {
				super(view);
			}
		}

		@Override
		public int getItemCount() {
			return 6;
		}

		@NonNull
		@Override
		public SkeletonHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			Context context = parent.getContext();
			final float density = context.getResources().getDisplayMetrics().density;
			int screen = context.getResources().getDisplayMetrics().widthPixels;

			// Same size rule as the real YouTube cards.
			int width = tv
				? Math.round(300 * density)
				: Math.max(Math.round(220 * density),
					Math.min(Math.round(340 * density), Math.round(screen * 0.64f)));
			int thumbHeight = Math.round(width * 9f / 16f);

			android.widget.LinearLayout card = new android.widget.LinearLayout(context);
			card.setOrientation(android.widget.LinearLayout.VERTICAL);
			RecyclerView.LayoutParams cardParams = new RecyclerView.LayoutParams(
				width, ViewGroup.LayoutParams.WRAP_CONTENT);
			cardParams.rightMargin = Math.round(12 * density);
			card.setLayoutParams(cardParams);

			card.addView(bar(context, 12 * density),
				new android.widget.LinearLayout.LayoutParams(width, thumbHeight));

			android.widget.LinearLayout.LayoutParams titleParams =
				new android.widget.LinearLayout.LayoutParams(
					Math.round(width * 0.86f), Math.round(12 * density));
			titleParams.topMargin = Math.round(10 * density);
			card.addView(bar(context, 6 * density), titleParams);

			android.widget.LinearLayout.LayoutParams subParams =
				new android.widget.LinearLayout.LayoutParams(
					Math.round(width * 0.52f), Math.round(10 * density));
			subParams.topMargin = Math.round(7 * density);
			subParams.bottomMargin = Math.round(4 * density);
			card.addView(bar(context, 5 * density), subParams);

			return new SkeletonHolder(card);
		}

		@Override
		public void onBindViewHolder(@NonNull SkeletonHolder holder, int position) {
			// Nothing to bind: the shimmer animates by itself.
		}

		private static View bar(Context context, final float radius) {
			SkeletonShimmerView view = new SkeletonShimmerView(context);
			view.setOutlineProvider(new android.view.ViewOutlineProvider() {
				@Override
				public void getOutline(View v, android.graphics.Outline outline) {
					outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
				}
			});
			view.setClipToOutline(true);
			return view;
		}
	}

	private boolean isTvRailLayout(
	android.content.Context context
	) {
		if (context == null) {
			return false;
		}


		try {
			return context
			.getResources()
			.getBoolean(
			R.bool.enable_tv_remote_focus_shortcuts
			);
		} catch (Exception ignored) {
			return false;
		}
	}


	private boolean isProviderSpotlightRow(
	GenreRow row
	) {
		if (row == null || row.getRowTitle() == null) {
			return false;
		}


		return row.getRowTitle()
		.trim()
		.toLowerCase(java.util.Locale.US)
		.startsWith("only on ");
	}
	
	
	// ============================================================
	// PEOPLE DETECTION
	// ============================================================
	
	private boolean isYouTubeRow(
	GenreRow row
	) {
		
		if (
		row == null ||
		row.getMovies() == null ||
		row.getMovies().isEmpty()
		) {
			return false;
		}
		
		Movie first = row.getMovies().get(0);
		return first != null && first.isYouTube();
	}
	
	private boolean isPeopleRow(
	GenreRow row
	) {
		
		if (
		row == null ||
		row.getMovies() == null ||
		row.getMovies().isEmpty()
		) {
			return false;
		}
		
		
		String title =
		row.getRowTitle();
		
		
		if (title != null) {
			
			String lowerTitle =
			title.toLowerCase();
			
			
			if (
			lowerTitle.contains("artist") ||
			lowerTitle.contains("actress") ||
			lowerTitle.contains("actor") ||
			lowerTitle.contains("people") ||
			lowerTitle.contains("person")
			) {
				
				return true;
			}
		}
		
		
		Movie firstItem =
		row.getMovies()
		.get(0);
		
		
		return
		firstItem != null &&
		"person".equalsIgnoreCase(
		firstItem.getMediaType()
		);
	}
	
	
	// ============================================================
	// EXISTING SEE-ALL CATEGORY RESOLUTION
	// ============================================================
	
	private String resolveCategoryKey(
	String title
	) {
		
		if (title == null) {
			return "trending_movies";
		}
		
		
		String lower =
		title.toLowerCase();
		
		
		if (
		lower.contains("artist") ||
		lower.contains("actress") ||
		lower.contains("actor") ||
		lower.contains("people") ||
		lower.contains("person")
		) {
			
			return "popular_people";
		}
		
		
		if (lower.contains("made for kids")) {
			return "trending_all";
		}

		if (lower.contains("new adventures")) {
			return "now_playing_movies";
		}

		if (lower.contains("popular kids movies")) {
			return "popular_movies";
		}

		if (lower.contains("popular kids shows")) {
			return "popular_tv";
		}

		if (lower.contains("animated movies")) {
			return "cartoon_movies";
		}

		if (
		lower.contains("trending now")
		) {
			
			return "trending_all";
		}
		
		
		if (
		lower.contains("trending movie")
		) {
			
			return "trending_movies";
		}
		
		
		if (
		lower.contains("new release")
		) {
			
			return "now_playing_movies";
		}
		
		
		if (
		lower.contains("coming soon")
		) {
			
			return "upcoming_movies";
		}
		
		
		if (
		lower.contains("popular movie")
		) {
			
			return "popular_movies";
		}
		
		
		if (
		lower.contains("popular tv") ||
		lower.contains("popular series")
		) {
			
			return "popular_tv";
		}
		
		
		if (
		lower.contains("tv show") ||
		lower.contains("series")
		) {
			
			return "trending_tv";
		}
		
		
		if (
		lower.contains("nigeria") &&
		lower.contains("show")
		) {
			
			return "nigeria_tv";
		}
		
		
		if (
		lower.contains("nigeria")
		) {
			
			return "nigeria_movies";
		}
		
		
		if (
		lower.contains("cartoon") &&
		lower.contains("tv")
		) {
			
			return "cartoon_tv";
		}
		
		
		if (
		lower.contains("cartoon")
		) {
			
			return "cartoon_movies";
		}
		
		
		if (
		lower.contains("crime") &&
		lower.contains("tv")
		) {
			
			return "crime_tv";
		}
		
		
		if (
		lower.contains("crime")
		) {
			
			return "crime_movies";
		}
		
		
		if (
		lower.contains("romantic") ||
		lower.contains("romance")
		) {
			
			return "romance_movies";
		}
		
		
		return "trending_movies";
	}
	
	
	// ============================================================
	// COUNT
	// ============================================================
	
	@Override
	public int getItemCount() {
		
		return genreRows == null
		? 0
		: genreRows.size();
	}
	
	
	// ============================================================
	// RECYCLE
	// ============================================================
	
	@Override
	public void onViewRecycled(
	@NonNull RowViewHolder holder
	) {
		
		super.onViewRecycled(
		holder
		);
		
		
		holder.rowTitle
		.setOnClickListener(
		null
		);
		holder.rowTitle.getPaint().setShader(null);
		
		
		/*
* This is a real recycle, so releasing the nested adapter
* is correct here.
*/		
		holder.rowRecyclerView
		.setAdapter(
		null
		);
		
		
		holder.boundRow =
		null;
	}
	
	
	// ============================================================
	// HOLDER
	// ============================================================
	
	static class RowViewHolder
	extends RecyclerView.ViewHolder {
		
		final TextView rowTitle;
		final ImageView rowArrow;
		
		final RecyclerView rowRecyclerView;
		
		
		/*
* Remembers which GenreRow this outer ViewHolder currently owns.
*
* If notifyDataSetChanged() binds the same row again we keep its
* existing PosterAdapter instead of rebuilding the whole rail.
*/		
		GenreRow boundRow = null;
		
		
		RowViewHolder(
		@NonNull View itemView
		) {
			
			super(
			itemView
			);
			
			
			rowTitle =
			itemView.findViewById(
			R.id.rowTitle
			);
			
			
			rowArrow =
			itemView.findViewById(
			R.id.imageview1
			);

			rowRecyclerView =
			itemView.findViewById(
			R.id.rowRecyclerView
			);
		}
	}
}
