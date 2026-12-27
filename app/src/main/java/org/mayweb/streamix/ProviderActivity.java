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
import androidx.core.viewtree.*;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.interpolator.*;
import androidx.lifecycle.ktx.*;
import androidx.lifecycle.lifecycle.runtime.anchor.*;
import androidx.lifecycle.lifecycle.runtime.ktx.anchor.*;
import androidx.lifecycle.runtime.*;
import androidx.media3.ui.*;
import androidx.profileinstaller.*;
import androidx.recyclerview.widget.*;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.Adapter;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;
import androidx.startup.*;
import androidx.tracing.*;
import com.budiyev.android.codescanner.*;
import com.google.android.material.*;
import com.google.firebase.FirebaseApp;
import com.pierfrancescosoffritti.androidyoutubeplayer.*;
import com.shobhitpuri.custombuttons.*;
import java.io.*;
import java.text.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.mayweb.streamix.databinding.*;

public class ProviderActivity extends AppCompatActivity {
	
	
	
	
	// ============================================================
	// PROVIDER IDENTITY
	// ============================================================
	
	private int providerId = 0;
	
	private String providerName = "";
	private String providerLogoUrl = "";
	
	private String themePrimary = "#D5EA32";
	private String themeSecondary = "#000000";
	
	private String providerRegion = "US";
	
	
	// ============================================================
	// API
	// ============================================================
	
	private TmdbApiClient tmdbApi;
	private StreamixAccountApiClient accountApi;
	
	
	// ============================================================
	// HERO
	// ============================================================
	
	private Movie currentHeroMovie;
	
	private boolean heroImageReady = false;
	private boolean providerDataReady = false;
	
	
	// ============================================================
	// PROVIDER CONTENT
	// ============================================================
	
	private final ArrayList<Movie> providerTop10 =
	new ArrayList<>();
	
	private TopRankAdapter providerTop10Adapter;
	
	
	private final ArrayList<GenreRow> providerRows =
	new ArrayList<>();
	
	private GenreRowAdapter providerRowsAdapter;
	
	
	// ============================================================
	// LOADING
	// ============================================================
	
	private boolean providerLoading = true;
	
	
	// ============================================================
	// WATCHLIST
	// ============================================================
	
	private boolean heroWatchlistAdded = false;
	private boolean watchlistRequestRunning = false;
	
	
	// ============================================================
	// ATTRIBUTION
	// ============================================================
	
	private String attributionText = "";
	private String attributionUrl = "";
	private ProviderBinding binding;
	
	@Override
	protected void onCreate(Bundle _savedInstanceState) {
		super.onCreate(_savedInstanceState);
		binding = ProviderBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		initialize(_savedInstanceState);
		FirebaseApp.initializeApp(this);
		initializeLogic();
	}
	
	private void initialize(Bundle _savedInstanceState) {
		
		binding.providerBackButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				finish();
			}
		});
		
		binding.providerPlayButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				
			}
		});
		
		binding.providerMyListButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View _view) {
				
			}
		});
	}
	
	private void initializeLogic() {
		
		
		makeSystemBarsTransparent();
		
		
		showProviderLoading(
		true
		);
		
		
		readProviderIntent();
		
		
		applyProviderTheme();
		
		
		tmdbApi =
		new TmdbApiClient(
		this
		);
		
		
		accountApi =
		new StreamixAccountApiClient(
		this
		);
		
		
		setupProviderRecyclerViews();
		
		
		/*
     * Intent logo/theme can render immediately
     * if Home already supplied them.
     */
		loadProviderLogo();
		
		
		loadProviderHome();
		
	}
	
	@Override
	public void onDestroy() {
		super.onDestroy();
		
		
		
		if (tmdbApi != null) {
			tmdbApi.shutdown();
		}
		
		
		if (accountApi != null) {
			accountApi.shutdown();
		}
		
	}
	public void _ShowProviderLoa() {
	}
	private void showProviderLoading(
	boolean loading
	) {
		
		providerLoading =
		loading;
		
		
		if (loading) {
			
			binding.providerScroll
			.animate()
			.cancel();
			
			
			binding.providerSkeletonScroll
			.animate()
			.cancel();
			
			
			binding.providerScroll
			.setVisibility(
			View.INVISIBLE
			);
			
			
			binding.providerScroll
			.setAlpha(
			0f
			);
			
			
			binding.providerSkeletonScroll
			.setVisibility(
			View.VISIBLE
			);
			
			
			binding.providerSkeletonScroll
			.setAlpha(
			1f
			);
			
			
			return;
		}
		
		
		/*
     * Content is ready.
     *
     * Crossfade skeleton -> real page.
     */
		
		binding.providerScroll
		.setVisibility(
		View.VISIBLE
		);
		
		
		binding.providerScroll
		.setAlpha(
		0f
		);
		
		
		binding.providerScroll
		.animate()
		.alpha(
		1f
		)
		.setDuration(
		260L
		)
		.start();
		
		
		binding.providerSkeletonScroll
		.animate()
		.alpha(
		0f
		)
		.setDuration(
		180L
		)
		.withEndAction(
		new Runnable() {
			
			@Override
			public void run() {
				
				if (
				!providerLoading
				) {
					
					binding
					.providerSkeletonScroll
					.setVisibility(
					View.GONE
					);
				}
			}
		}
		)
		.start();
		
	}
	
	
	public void _readProviderInt() {
	}
	private void readProviderIntent() {
		
		Intent intent =
		getIntent();
		
		
		if (intent == null) {
			return;
		}
		
		
		providerId =
		intent.getIntExtra(
		"provider_id",
		0
		);
		
		
		String name =
		intent.getStringExtra(
		"provider_name"
		);
		
		
		String logo =
		intent.getStringExtra(
		"provider_logo_url"
		);
		
		
		String primary =
		intent.getStringExtra(
		"theme_primary"
		);
		
		
		String secondary =
		intent.getStringExtra(
		"theme_secondary"
		);
		
		
		if (
		name != null &&
		!name.trim().isEmpty()
		) {
			providerName =
			name.trim();
		}
		
		
		if (
		logo != null &&
		!logo.trim().isEmpty()
		) {
			providerLogoUrl =
			logo.trim();
		}
		
		
		if (
		primary != null &&
		!primary.trim().isEmpty()
		) {
			themePrimary =
			primary.trim();
		}
		
		
		if (
		secondary != null &&
		!secondary.trim().isEmpty()
		) {
			themeSecondary =
			secondary.trim();
		}
		
	}
	
	
	public void _loadProviderLo() {
	}
	private void loadProviderLogo() {
		
		if (
		providerLogoUrl == null ||
		providerLogoUrl.trim().isEmpty()
		) {
			
			binding.providerLogo
			.setVisibility(
			View.INVISIBLE
			);
			
			return;
		}
		
		
		binding.providerLogo
		.setVisibility(
		View.VISIBLE
		);
		
		
		com.bumptech.glide.Glide
		.with(
		getApplicationContext()
		)
		.load(
		providerLogoUrl
		)
		.fitCenter()
		.dontAnimate()
		.into(
		binding.providerLogo
		);
		
	}
	
	
	public void _applyProviderThem() {
	}
	private void applyProviderTheme() {
		
		int primary =
		safeParseColor(
		themePrimary,
		Color.parseColor(
		"#D5EA32"
		)
		);
		
		
		int secondary =
		safeParseColor(
		themeSecondary,
		Color.BLACK
		);
		
		
		/*
     * Strong provider color at the top,
     * fading progressively into black.
     */
		int primaryStrong =
		Color.argb(
		220,
		Color.red(primary),
		Color.green(primary),
		Color.blue(primary)
		);
		
		
		int primaryMedium =
		Color.argb(
		125,
		Color.red(primary),
		Color.green(primary),
		Color.blue(primary)
		);
		
		
		int primarySoft =
		Color.argb(
		35,
		Color.red(primary),
		Color.green(primary),
		Color.blue(primary)
		);
		
		
		GradientDrawable gradient =
		new GradientDrawable(
		GradientDrawable.Orientation.TOP_BOTTOM,
		new int[] {
			
			primaryStrong,
			
			primaryMedium,
			
			primarySoft,
			
			Color.TRANSPARENT,
			
			secondary,
			
			Color.BLACK
		}
		);
		
		
		binding.providerThemeGlow
		.setBackground(
		gradient
		);
		
		
		/*
     * "#1 ON NETFLIX TODAY"
     * uses the provider identity color.
     */
		binding.providerHeroRankLabel
		.setTextColor(
		primary
		);
		
	}
	
	
	public void _safeParseCol() {
	}
	private int safeParseColor(
	String value,
	int fallback
	) {
		
		try {
			
			if (
			value == null ||
			value.trim().isEmpty()
			) {
				return fallback;
			}
			
			
			return Color.parseColor(
			value.trim()
			);
			
		} catch (Exception ignored) {
			
			return fallback;
		}
		
	}
	
	
	public void _makeSystemBarsTranspa() {
	}
	private void makeSystemBarsTransparent() {
		
		if (
		Build.VERSION.SDK_INT >=
		Build.VERSION_CODES.LOLLIPOP
		) {
			
			Window window =
			getWindow();
			
			
			window.addFlags(
			WindowManager.LayoutParams
			.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
			);
			
			
			window.setStatusBarColor(
			Color.TRANSPARENT
			);
			
			
			window.setNavigationBarColor(
			Color.BLACK
			);
			
			
			window.getDecorView()
			.setSystemUiVisibility(
			
			View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
			
			View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
			);
		}
		
	}
	
	
	public void _setupProviderRecyclerVie() {
	}
	private void setupProviderRecyclerViews() {
		
		// ========================================================
		// TOP 10 / POPULAR TODAY
		// ========================================================
		
		providerTop10Adapter =
		new TopRankAdapter(
		providerTop10,
		true
		);
		
		
		binding.providerTop10RecyclerView
		.setLayoutManager(
		new LinearLayoutManager(
		this,
		LinearLayoutManager.HORIZONTAL,
		false
		)
		);
		
		
		binding.providerTop10RecyclerView
		.setAdapter(
		providerTop10Adapter
		);
		
		
		binding.providerTop10RecyclerView
		.setNestedScrollingEnabled(
		false
		);
		
		
		binding.providerTop10RecyclerView
		.setClipToPadding(
		false
		);
		
		
		binding.providerTop10RecyclerView
		.setItemAnimator(
		null
		);
		
		
		// ========================================================
		// PROVIDER ROWS
		// ========================================================
		
		providerRowsAdapter =
		new GenreRowAdapter(
		providerRows,
		true
		);
		
		
		binding.providerRowsRecyclerView
		.setLayoutManager(
		new LinearLayoutManager(
		this
		)
		);
		
		
		binding.providerRowsRecyclerView
		.setAdapter(
		providerRowsAdapter
		);
		
		
		binding.providerRowsRecyclerView
		.setNestedScrollingEnabled(
		false
		);
		
		
		binding.providerRowsRecyclerView
		.setItemAnimator(
		null
		);
		
	}
	
	
	public void _loadProviderHom() {
	}
	private void loadProviderHome() {
		
		if (providerId <= 0) {
			
			Toast.makeText(
			this,
			"Provider not found",
			Toast.LENGTH_SHORT
			).show();
			
			finish();
			
			return;
		}
		
		
		providerDataReady =
		false;
		
		heroImageReady =
		false;
		
		
		tmdbApi.getProviderHome(
		providerId,
		providerRegion,
		new TmdbApiClient.Callback<ProviderHomeResult>() {
			
			@Override
			public void onSuccess(
			ProviderHomeResult result
			) {
				
				if (
				isFinishing() ||
				result == null
				) {
					return;
				}
				
				
				bindProviderHome(
				result
				);
			}
			
			
			@Override
			public void onError(
			String error
			) {
				
				if (isFinishing()) {
					return;
				}
				
				
				showProviderLoading(
				false
				);
				
				
				Toast.makeText(
				ProviderActivity.this,
				error,
				Toast.LENGTH_SHORT
				).show();
			}
		}
		);
		
	}
	
	
	public void _bindProviderHom() {
	}
	private void bindProviderHome(
	ProviderHomeResult result
	) {
		
		if (result == null) {
			return;
		}
		
		
		// ========================================================
		// PROVIDER
		// ========================================================
		
		if (
		result.provider != null
		) {
			
			ProviderInfo provider =
			result.provider;
			
			
			if (provider.id > 0) {
				providerId =
				provider.id;
			}
			
			
			if (
			provider.name != null &&
			!provider.name.trim().isEmpty()
			) {
				
				providerName =
				provider.name.trim();
			}
			
			
			if (
			provider.logoUrl != null &&
			!provider.logoUrl.trim().isEmpty()
			) {
				
				providerLogoUrl =
				provider.logoUrl.trim();
			}
			
			
			if (
			provider.themePrimary != null &&
			!provider.themePrimary
			.trim()
			.isEmpty()
			) {
				
				themePrimary =
				provider.themePrimary.trim();
			}
			
			
			if (
			provider.themeSecondary != null &&
			!provider.themeSecondary
			.trim()
			.isEmpty()
			) {
				
				themeSecondary =
				provider.themeSecondary.trim();
			}
			
			
			applyProviderTheme();
			
			loadProviderLogo();
		}
		
		
		// ========================================================
		// HERO
		// ========================================================
		
		currentHeroMovie =
		result.hero;
		
		
		if (currentHeroMovie != null) {
			
			bindProviderHero(
			currentHeroMovie
			);
			
		} else {
			
			/*
         * No hero artwork to wait for.
         */
			heroImageReady =
			true;
		}
		
		
		// ========================================================
		// TOP 10 / POPULAR TODAY
		// ========================================================
		
		providerTop10.clear();
		
		
		if (
		result.top10 != null
		) {
			
			int limit =
			Math.min(
			10,
			result.top10.size()
			);
			
			
			for (
			int i = 0;
			i < limit;
			i++
			) {
				
				providerTop10.add(
				result.top10.get(i)
				);
			}
		}
		
		
		providerTop10Adapter
		.notifyDataSetChanged();
		
		
		if (
		providerTop10.isEmpty()
		) {
			
			binding.providerTop10Section
			.setVisibility(
			View.GONE
			);
			
		} else {
			
			binding.providerTop10Section
			.setVisibility(
			View.VISIBLE
			);
			
			
			String title =
			result.top10Title;
			
			
			if (
			title == null ||
			title.trim().isEmpty()
			) {
				
				title =
				"Popular Today";
			}
			
			
			binding.providerTop10Title
			.setText(
			title
			);
		}
		
		
		// ========================================================
		// ROWS
		// ========================================================
		
		providerRows.clear();
		
		
		if (
		result.rows != null
		) {
			
			providerRows.addAll(
			result.rows
			);
		}
		
		
		providerRowsAdapter
		.notifyDataSetChanged();
		
		
		// ========================================================
		// ATTRIBUTION
		// ========================================================
		
		bindProviderAttribution(
		result.attribution
		);
		
		
		providerDataReady =
		true;
		
		
		maybeFinishProviderLoading();
		
	}
	
	
	public void _bindProviderHer() {
	}
	private void bindProviderHero(
	Movie movie
	) {
		
		if (movie == null) {
			return;
		}
		
		
		binding.providerHeroTitle
		.setText(
		movie.getTitle()
		);
		
		
		String description =
		movie.getOverview();
		
		
		if (
		description == null ||
		description.trim().isEmpty()
		) {
			
			description =
			"No description available.";
		}
		
		
		binding.providerHeroDescription
		.setText(
		description
		);
		
		
		// ========================================================
		// YEAR
		// ========================================================
		
		String year =
		"";
		
		
		String releaseDate =
		movie.getReleaseDate();
		
		
		if (
		releaseDate != null &&
		releaseDate.length() >= 4
		) {
			
			year =
			releaseDate.substring(
			0,
			4
			);
		}
		
		
		binding.providerHeroYear
		.setText(
		year
		);
		
		
		/*
     * The list payload doesn't currently include
     * certification or full genres.
     *
     * Don't fabricate them.
     */
		binding.providerHeroCertification
		.setVisibility(
		View.GONE
		);
		
		binding.providerHeroMetaSeparator2
		.setVisibility(
		View.GONE
		);
		
		binding.providerHeroGenre
		.setVisibility(
		View.GONE
		);
		
		
		if (
		providerName != null &&
		!providerName.trim().isEmpty()
		) {
			
			binding.providerHeroRankLabel
			.setText(
			"#1 ON " +
			providerName
			.toUpperCase(
			Locale.US
			)
			);
			
			binding.providerHeroRankLabel
			.setVisibility(
			View.VISIBLE
			);
		}
		
		
		loadProviderHeroImage(
		movie
		);
		
	}
	
	
	public void _loadProviderHeroImag() {
	}
	private void loadProviderHeroImage(
	Movie movie
	) {
		
		heroImageReady =
		false;
		
		
		String imageUrl =
		movie != null
		? movie.getBackdropUrl()
		: "";
		
		
		if (
		imageUrl == null ||
		imageUrl.trim().isEmpty()
		) {
			
			imageUrl =
			movie != null
			? movie.getPosterUrl()
			: "";
		}
		
		
		if (
		imageUrl == null ||
		imageUrl.trim().isEmpty()
		) {
			
			heroImageReady =
			true;
			
			maybeFinishProviderLoading();
			
			return;
		}
		
		
		final String finalImageUrl =
		imageUrl;
		
		
		com.bumptech.glide.Glide
		.with(
		getApplicationContext()
		)
		.load(
		finalImageUrl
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
				
				heroImageReady =
				true;
				
				maybeFinishProviderLoading();
				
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
				
				heroImageReady =
				true;
				
				maybeFinishProviderLoading();
				
				return false;
			}
		}
		)
		.into(
		binding.providerHeroBackdrop
		);
		
	}
	
	
	public void _maybeFinishProviderLoadin() {
	}
	private void maybeFinishProviderLoading() {
		
		if (
		!providerDataReady ||
		!heroImageReady
		) {
			return;
		}
		
		
		showProviderLoading(
		false
		);
		
	}
	
	
	public void _bindProviderAttributi() {
	}
	private void bindProviderAttribution(
	ProviderAttribution attribution
	) {
		
		String text =
		"";
		
		String url =
		"";
		
		
		if (
		attribution != null &&
		attribution.required
		) {
			
			text =
			attribution.displayText != null
			? attribution.displayText.trim()
			: "";
			
			
			url =
			attribution.url != null
			? attribution.url.trim()
			: "";
		}
		
		
		/*
     * Backend implementation confirmed that
     * watch-provider availability requires this
     * attribution. Use the known text if this
     * specific response omitted the attribution
     * object.
     */
		if (text.isEmpty()) {
			
			text =
			"Streaming availability data provided by JustWatch.";
		}
		
		
		attributionText =
		text;
		
		attributionUrl =
		url;
		
		
		binding.providerAttribution
		.setText(
		attributionText
		);
		
		
		binding.providerAttribution
		.setVisibility(
		View.VISIBLE
		);
		
		
		if (!attributionUrl.isEmpty()) {
			
			binding.providerAttribution
			.setOnClickListener(
			new View.OnClickListener() {
				
				@Override
				public void onClick(
				View view
				) {
					
					try {
						
						Intent intent =
						new Intent(
						Intent.ACTION_VIEW,
						Uri.parse(
						attributionUrl
						)
						);
						
						startActivity(
						intent
						);
						
					} catch (
					Exception ignored
					) {
					}
				}
			}
			);
		}
		
	}
	
	public class ProviderTop10RecyclerViewAdapter extends RecyclerView.Adapter<ProviderTop10RecyclerViewAdapter.ViewHolder> {
		
		ArrayList<HashMap<String, Object>> _data;
		
		public ProviderTop10RecyclerViewAdapter(ArrayList<HashMap<String, Object>> _arr) {
			_data = _arr;
		}
		
		@Override
		public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
			LayoutInflater _inflater = getLayoutInflater();
			View _v = _inflater.inflate(R.layout.item_top_rank_movie, null);
			RecyclerView.LayoutParams _lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			_v.setLayoutParams(_lp);
			return new ViewHolder(_v);
		}
		
		@Override
		public void onBindViewHolder(ViewHolder _holder, final int _position) {
			View _view = _holder.itemView;
			ItemTopRankMovieBinding binding = ItemTopRankMovieBinding.bind(_view);
		}
		
		@Override
		public int getItemCount() {
			return _data.size();
		}
		
		public class ViewHolder extends RecyclerView.ViewHolder {
			public ViewHolder(View v) {
				super(v);
			}
		}
	}
}