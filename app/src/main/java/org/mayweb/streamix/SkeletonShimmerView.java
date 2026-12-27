package org.mayweb.streamix;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

import java.util.HashSet;
import java.util.Set;


/**
* Lightweight shared-clock skeleton shimmer.
*
* Performance design:
*
* 1. No ValueAnimator per view.
* 2. No software rendering.
* 3. One shared animation clock for every shimmer in the app.
* 4. Shimmer updates around 30 FPS while the UI itself can remain
*    at 60/90/120 FPS.
* 5. Invisible/detached skeletons do no work.
* 6. Can globally pause shimmer while the user is scrolling.
* 7. No object creation inside onDraw().
*/
public class SkeletonShimmerView extends View {
	
	
	// ============================================================
	// SHARED ANIMATION ENGINE
	// ============================================================
	
	/*
* One set for every currently visible shimmer view.
*
* All Android view registration/unregistration occurs
* on the main thread.
*/	
	private static final Set<SkeletonShimmerView> ACTIVE_VIEWS =
	new HashSet<>();
	
	
	private static final Handler MAIN_HANDLER =
	new Handler(
	Looper.getMainLooper()
	);
	
	
	/*
* 33 ms ~= 30 FPS.
*
* This is deliberate.
*
* Shimmer is a slow decorative animation and does not need
* 60/120 redraws every second.
*
* The RecyclerView/NestedScrollView itself can still render
* at the device's full refresh rate.
*/	
	private static final long FRAME_INTERVAL_MS =
	33L;
	
	
	/*
* Full sweep duration.
*/	
	private static final long SHIMMER_DURATION_MS =
	1350L;
	
	
	private static boolean sharedClockRunning =
	false;
	
	
	private static boolean globallyPaused =
	false;
	
	
	private static long cycleStartTime =
	0L;
	
	
	private static long pausedAtTime =
	0L;
	
	
	/*
* Shared 0 -> 1 progress.
*
* Every visible skeleton uses the same phase.
*
* Besides being cheaper, this gives the page a more unified
* premium sweep instead of dozens of independent animations.
*/	
	private static float sharedProgress =
	0f;
	
	
	private static final Runnable SHARED_FRAME_RUNNABLE =
	new Runnable() {
		
		@Override
		public void run() {
			
			if (
			!sharedClockRunning ||
			globallyPaused
			) {
				
				return;
			}
			
			
			if (
			ACTIVE_VIEWS.isEmpty()
			) {
				
				stopSharedClock();
				
				return;
			}
			
			
			long now =
			SystemClock.uptimeMillis();
			
			
			if (cycleStartTime == 0L) {
				
				cycleStartTime =
				now;
			}
			
			
			long elapsed =
			now - cycleStartTime;
			
			
			long cyclePosition =
			elapsed % SHIMMER_DURATION_MS;
			
			
			sharedProgress =
			cyclePosition
			/ (float) SHIMMER_DURATION_MS;
			
			
			/*
* All of these views share this single frame.
*/			
			for (
			SkeletonShimmerView view :
			ACTIVE_VIEWS
			) {
				
				if (
				view != null &&
				view.shouldReceiveFrames()
				) {
					
					view.postInvalidateOnAnimation();
				}
			}
			
			
			MAIN_HANDLER.postDelayed(
			this,
			FRAME_INTERVAL_MS
			);
		}
	};
	
	
	// ============================================================
	// VIEW DRAWING
	// ============================================================
	
	/*
* Rectangles don't require antialiasing.
*
* Cards/parents can still clip the skeleton into their
* rounded shapes.
*/	
	private final Paint paint =
	new Paint();
	
	
	private final Matrix gradientMatrix =
	new Matrix();
	
	
	private LinearGradient gradient;
	
	
	/*
* Width of the moving shimmer highlight.
*/	
	private float shimmerBandWidth =
	0f;
	
	
	private int baseColor =
	Color.parseColor(
	"#1B1B1B"
	);
	
	
	private int highlightColor =
	Color.parseColor(
	"#343434"
	);
	
	
	/*
* startShimmer()/stopShimmer() controls this.
*
* Visibility alone does not permanently disable a skeleton.
*/	
	private boolean shimmerRequested =
	true;
	
	
	private boolean registered =
	false;
	
	
	// ============================================================
	// CONSTRUCTORS
	// ============================================================
	
	public SkeletonShimmerView(
	Context context
	) {
		
		super(context);
		
		init();
	}
	
	
	public SkeletonShimmerView(
	Context context,
	AttributeSet attrs
	) {
		
		super(
		context,
		attrs
		);
		
		init();
	}
	
	
	public SkeletonShimmerView(
	Context context,
	AttributeSet attrs,
	int defStyleAttr
	) {
		
		super(
		context,
		attrs,
		defStyleAttr
		);
		
		init();
	}
	
	
	// ============================================================
	// INITIALIZATION
	// ============================================================
	
	private void init() {
		
		/*
* VERY IMPORTANT:
*
* Your previous implementation forced SOFTWARE rendering.
*
* We explicitly return to normal Android rendering.
*
* Do not use LAYER_TYPE_HARDWARE either because dozens
* of forced hardware layers would consume unnecessary
* texture memory.
*/		
		setLayerType(
		View.LAYER_TYPE_NONE,
		null
		);
		
		
		paint.setDither(
		true
		);
	}
	
	
	// ============================================================
	// GRADIENT
	// ============================================================
	
	@Override
	protected void onSizeChanged(
	int width,
	int height,
	int oldWidth,
	int oldHeight
	) {
		
		super.onSizeChanged(
		width,
		height,
		oldWidth,
		oldHeight
		);
		
		
		if (
		width <= 0 ||
		height <= 0
		) {
			
			gradient =
			null;
			
			return;
		}
		
		
		float density =
		getResources()
		.getDisplayMetrics()
		.density;
		
		
		/*
* Don't let tiny text skeletons have an extremely
* narrow highlight.
*/		
		float minimumBand =
		120f * density;
		
		
		shimmerBandWidth =
		Math.max(
		minimumBand,
		width * 0.65f
		);
		
		
		/*
* The highlight itself does not move by allocating
* a new gradient every frame.
*
* We create it once when dimensions change and only
* move its Matrix afterward.
*/		
		gradient =
		new LinearGradient(
		-shimmerBandWidth,
		0f,
		
		0f,
		0f,
		
		new int[] {
			baseColor,
			baseColor,
			highlightColor,
			baseColor,
			baseColor
		},
		
		new float[] {
			0f,
			0.28f,
			0.5f,
			0.72f,
			1f
		},
		
		Shader.TileMode.CLAMP
		);
		
		
		paint.setShader(
		gradient
		);
		
		
		invalidate();
	}
	
	
	// ============================================================
	// DRAW
	// ============================================================
	
	@Override
	protected void onDraw(
	Canvas canvas
	) {
		
		if (
		gradient == null
		|| getWidth() <= 0
		|| getHeight() <= 0
		) {
			return;
		}
		
		
		float startPosition =
		-shimmerBandWidth;
		
		
		float travelDistance =
		getWidth()
		+ (shimmerBandWidth * 2f);
		
		
		float translateX =
		startPosition
		+ (travelDistance * sharedProgress);
		
		
		gradientMatrix.reset();
		
		
		gradientMatrix.setTranslate(
		translateX,
		0f
		);
		
		
		gradient.setLocalMatrix(
		gradientMatrix
		);
		
		
		/*
* The full-screen hero shimmer has no background,
* so it stays rectangular like a real backdrop.
*
* Skeleton blocks that have a background are
* explicitly rounded here instead of relying only
* on clipToOutline.
*/		
		if (getBackground() != null) {
			
			float density =
			getResources()
			.getDisplayMetrics()
			.density;
			
			
			float width =
			getWidth();
			
			
			float height =
			getHeight();
			
			
			float maxRadius =
			Math.min(
			width,
			height
			) / 2f;
			
			
			float radius;
			
			
			/*
* Square skeletons are treated as circles.
*
* This makes the new TV hero action skeletons
* match Play / Watchlist / Details.
*/			
			if (
			Math.abs(
			width - height
			) <= (6f * density)
			) {
				
				radius =
				maxRadius;
				
			} else {
				
				/*
* Normal cards, posters, chips and text lines.
*/				
				radius =
				Math.min(
				12f * density,
				maxRadius
				);
			}
			
			
			canvas.drawRoundRect(
			0f,
			0f,
			width,
			height,
			radius,
			radius,
			paint
			);
			
		} else {
			
			/*
* Hero backdrop skeleton.
*/			
			canvas.drawRect(
			0f,
			0f,
			getWidth(),
			getHeight(),
			paint
			);
		}
	}
	
	
	// ============================================================
	// PUBLIC SHIMMER CONTROL
	// ============================================================
	
	public void startShimmer() {
		
		shimmerRequested =
		true;
		
		
		updateRegistration();
	}
	
	
	public void stopShimmer() {
		
		shimmerRequested =
		false;
		
		
		unregisterFromSharedClock();
		
		
		/*
* Important:
*
* Don't leave an old partially-drawn shimmer frame
* waiting for the next View reuse.
*/		
		invalidate();
	}
	
	
	/**
* Optional helper if a screen wants different skeleton colors.
*/	
	public void setShimmerColors(
	int base,
	int highlight
	) {
		
		baseColor =
		base;
		
		
		highlightColor =
		highlight;
		
		
		/*
* Rebuild using current dimensions.
*/		
		if (
		getWidth() > 0 &&
		getHeight() > 0
		) {
			
			onSizeChanged(
			getWidth(),
			getHeight(),
			getWidth(),
			getHeight()
			);
		}
	}
	
	
	// ============================================================
	// GLOBAL SCROLL PERFORMANCE CONTROL
	// ============================================================
	
	/**
* Call:
*
* SkeletonShimmerView.setGlobalPaused(true);
*
* when heavy user scrolling starts.
*
* Then:
*
* SkeletonShimmerView.setGlobalPaused(false);
*
* when scrolling becomes idle.
*
* The skeleton remains visible while paused; only the
* moving highlight freezes.
*/	
	public static void setGlobalPaused(
	boolean paused
	) {
		
		if (
		globallyPaused == paused
		) {
			
			return;
		}
		
		
		globallyPaused =
		paused;
		
		
		long now =
		SystemClock.uptimeMillis();
		
		
		if (paused) {
			
			pausedAtTime =
			now;
			
			
			MAIN_HANDLER.removeCallbacks(
			SHARED_FRAME_RUNNABLE
			);
			
			
			sharedClockRunning =
			false;
			
		} else {
			
			/*
* Shift the cycle start time forward by however
* long we were paused so the shimmer resumes from
* approximately the same position instead of jumping.
*/			
			if (
			pausedAtTime > 0L &&
			cycleStartTime > 0L
			) {
				
				cycleStartTime +=
				now - pausedAtTime;
			}
			
			
			pausedAtTime =
			0L;
			
			
			/*
* Redraw once immediately.
*/			
			invalidateAllActiveViews();
			
			
			ensureSharedClockRunning();
		}
	}
	
	
	// ============================================================
	// SHARED CLOCK REGISTRATION
	// ============================================================
	
	private void updateRegistration() {
		
		if (
		shimmerRequested &&
		isEligibleForAnimation()
		) {
			
			registerWithSharedClock();
			
		} else {
			
			unregisterFromSharedClock();
		}
	}
	
	
	private boolean isEligibleForAnimation() {
		
		return
		getWindowToken() != null
		&&
		getVisibility() == View.VISIBLE
		&&
		isShown();
	}
	
	
	private boolean shouldReceiveFrames() {
		
		return
		registered
		&&
		shimmerRequested
		&&
		getVisibility() == View.VISIBLE
		&&
		isShown();
	}
	
	
	private void registerWithSharedClock() {
		
		if (registered) {
			
			return;
		}
		
		
		registered =
		true;
		
		
		ACTIVE_VIEWS.add(
		this
		);
		
		
		ensureSharedClockRunning();
		
		
		postInvalidateOnAnimation();
	}
	
	
	private void unregisterFromSharedClock() {
		
		if (!registered) {
			
			return;
		}
		
		
		registered =
		false;
		
		
		ACTIVE_VIEWS.remove(
		this
		);
		
		
		if (
		ACTIVE_VIEWS.isEmpty()
		) {
			
			stopSharedClock();
		}
	}
	
	
	private static void ensureSharedClockRunning() {
		
		if (
		globallyPaused ||
		sharedClockRunning ||
		ACTIVE_VIEWS.isEmpty()
		) {
			
			return;
		}
		
		
		if (
		cycleStartTime == 0L
		) {
			
			cycleStartTime =
			SystemClock.uptimeMillis();
		}
		
		
		sharedClockRunning =
		true;
		
		
		MAIN_HANDLER.removeCallbacks(
		SHARED_FRAME_RUNNABLE
		);
		
		
		MAIN_HANDLER.post(
		SHARED_FRAME_RUNNABLE
		);
	}
	
	
	private static void stopSharedClock() {
		
		MAIN_HANDLER.removeCallbacks(
		SHARED_FRAME_RUNNABLE
		);
		
		
		sharedClockRunning =
		false;
		
		
		/*
* Only fully reset the cycle when there are no
* skeleton views left.
*/		
		if (
		ACTIVE_VIEWS.isEmpty()
		) {
			
			cycleStartTime =
			0L;
			
			
			sharedProgress =
			0f;
		}
	}
	
	
	private static void invalidateAllActiveViews() {
		
		for (
		SkeletonShimmerView view :
		ACTIVE_VIEWS
		) {
			
			if (
			view != null &&
			view.shouldReceiveFrames()
			) {
				
				view.postInvalidateOnAnimation();
			}
		}
	}
	
	
	// ============================================================
	// VIEW LIFECYCLE
	// ============================================================
	
	@Override
	protected void onAttachedToWindow() {
		
		super.onAttachedToWindow();
		
		
		/*
* Waiting until the view is attached means a skeleton
* sitting in an unused inflated RecyclerView holder
* does not unnecessarily join the animation engine.
*/		
		post(
		new Runnable() {
			
			@Override
			public void run() {
				
				updateRegistration();
			}
		}
		);
	}
	
	
	@Override
	protected void onDetachedFromWindow() {
		
		unregisterFromSharedClock();
		
		
		super.onDetachedFromWindow();
	}
	
	
	@Override
	protected void onVisibilityChanged(
	View changedView,
	int visibility
	) {
		
		super.onVisibilityChanged(
		changedView,
		visibility
		);
		
		
		/*
* During construction the view may not be attached yet,
* which updateRegistration() handles safely.
*/		
		updateRegistration();
	}
	
	
	@Override
	protected void onWindowVisibilityChanged(
	int visibility
	) {
		
		super.onWindowVisibilityChanged(
		visibility
		);
		
		
		updateRegistration();
	}
}
