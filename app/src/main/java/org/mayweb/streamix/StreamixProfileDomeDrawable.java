package org.mayweb.streamix;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Background of the profile "sheet": a shallow arch (NOT rounded corners) that rises to an apex in
 * the middle of the screen and sinks slightly toward both edges.
 *
 * <p>Layers, painted in one pass inside the view bounds:
 *
 * <ol>
 *   <li>solid {@code sky} over the whole bounds (so nothing of the hero art can show through the
 *       two small triangles above the arch);
 *   <li>the dome: the arch path filled with a vertical {@code top -> bottom} gradient.
 * </ol>
 *
 * <p>Geometry, measured from the reference screenshots (1080 px wide):
 *
 * <ul>
 *   <li>apex 40 px higher than the arch at the screen edges = 3.7% of the width;
 *   <li>the edge is a parabola, fit residual below 0.65 px (a quadratic Bezier is exactly one);
 *   <li>the first tile row starts 16 dp ABOVE the apex, so the tiles straddle the arch edge. That is
 *       why the apex is offset from the top of the bounds instead of sitting on it.
 * </ul>
 *
 * <p>Colours are pushed in with {@link #setColors(int, int, int)} on every frame of the artwork
 * colour animation; no layout pass is involved.
 */
final class StreamixProfileDomeDrawable extends Drawable {

  /** Distance from the top of the bounds to the apex of the arch. */
  private static final float APEX_OFFSET_DP = 16f;

  /** How much lower than the apex the arch sits at the left and right edge, as a width ratio. */
  private static final float RISE_RATIO = 0.037f;

  private static final float RISE_MIN_DP = 10f;
  private static final float RISE_MAX_DP = 22f;

  private final Paint skyPaint = new Paint();
  private final Paint domePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
  private final Path domePath = new Path();
  private final float density;

  private int sky = StreamixProfilePalette.DEFAULT_SKY;
  private int top = StreamixProfilePalette.domeTop(StreamixProfilePalette.DEFAULT_SKY);
  private int bottom = StreamixProfilePalette.domeBottom(StreamixProfilePalette.DEFAULT_SKY);
  private int alpha = 255;
  private boolean geometryDirty = true;

  StreamixProfileDomeDrawable(Context context) {
    density = context.getResources().getDisplayMetrics().density;
    skyPaint.setColor(sky);
  }

  /** Pushes a new palette. Cheap enough to call on every animation frame. */
  void setColors(int skyColor, int domeTopColor, int domeBottomColor) {
    final int opaqueSky = skyColor | 0xFF000000;
    final int opaqueTop = domeTopColor | 0xFF000000;
    final int opaqueBottom = domeBottomColor | 0xFF000000;
    if (opaqueSky == sky && opaqueTop == top && opaqueBottom == bottom) {
      return;
    }
    sky = opaqueSky;
    top = opaqueTop;
    bottom = opaqueBottom;
    skyPaint.setColor(sky);
    skyPaint.setAlpha(alpha);
    geometryDirty = true; // the gradient shader has to be rebuilt with the new colours
    invalidateSelf();
  }

  @Override
  protected void onBoundsChange(Rect bounds) {
    super.onBoundsChange(bounds);
    geometryDirty = true;
  }

  @Override
  public void draw(Canvas canvas) {
    final Rect bounds = getBounds();
    if (bounds.width() <= 0 || bounds.height() <= 0) {
      return;
    }
    if (geometryDirty) {
      rebuild(bounds);
    }
    canvas.drawRect(bounds, skyPaint);
    canvas.drawPath(domePath, domePaint);
  }

  private void rebuild(Rect bounds) {
    final float width = bounds.width();
    final float apex = bounds.top + APEX_OFFSET_DP * density;
    final float rise =
        Math.max(RISE_MIN_DP * density, Math.min(RISE_MAX_DP * density, width * RISE_RATIO));

    // A quadratic Bezier whose control point sits `rise` above the apex peaks exactly at `apex`
    // in the middle (t = 0.5) and starts/ends `rise` below it: the measured parabola.
    domePath.reset();
    domePath.moveTo(bounds.left, apex + rise);
    domePath.quadTo(bounds.left + width / 2f, apex - rise, bounds.right, apex + rise);
    domePath.lineTo(bounds.right, bounds.bottom);
    domePath.lineTo(bounds.left, bounds.bottom);
    domePath.close();

    // The gradient runs from the apex to the bottom edge; max() keeps it valid for tiny bounds.
    final float gradientEnd = Math.max(bounds.bottom, apex + 1f);
    domePaint.setShader(
        new LinearGradient(0f, apex, 0f, gradientEnd, top, bottom, Shader.TileMode.CLAMP));
    geometryDirty = false;
  }

  @Override
  public void setAlpha(int alpha) {
    this.alpha = alpha;
    skyPaint.setAlpha(alpha);
    domePaint.setAlpha(alpha);
    invalidateSelf();
  }

  @Override
  public void setColorFilter(ColorFilter colorFilter) {
    skyPaint.setColorFilter(colorFilter);
    domePaint.setColorFilter(colorFilter);
    invalidateSelf();
  }

  @Override
  public int getOpacity() {
    return PixelFormat.TRANSLUCENT;
  }
}
