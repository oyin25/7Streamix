package org.mayweb.streamix;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Card background with a soft crown watermark.
 *
 * The crown sits behind the content, tilted to the right and cropped by the
 * card edge, drawn in the accent colour as a fading gradient with a crisp
 * lighter edge and a soft halo, so the card reads as "premium" while the text
 * on top stays fully legible. Everything is plain Canvas drawing (no blur
 * filters), so it is hardware-accelerated and cheap.
 *
 * Use the factory methods; they carry the tuned placement for each card kind.
 */
public final class PremiumCardBackground extends Drawable {

    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final float ANGLE_DEGREES = 14f;

    private final float density;
    private final float cornerRadiusPx;
    private final int baseColor;
    private final int borderColor;
    private final float borderPx;

    // Crown placement (fractions of the card) and strength.
    private final float crownSizeDp;
    private final float centerX;
    private final float centerY;
    private final float intensity;
    private final float scrim;

    private final Path clip = new Path();
    private final Path crown = new Path();
    private final Path crownPlaced = new Path();
    private final Matrix matrix = new Matrix();
    private final RectF rect = new RectF();
    private final RectF crownBounds = new RectF();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int alpha = 255;

    private PremiumCardBackground(
            float density,
            float cornerDp,
            int baseColor,
            int borderColor,
            float borderDp,
            float crownSizeDp,
            float centerX,
            float centerY,
            float intensity,
            float scrim) {

        this.density = density;
        this.cornerRadiusPx = cornerDp * density;
        this.baseColor = baseColor;
        this.borderColor = borderColor;
        this.borderPx = Math.max(1f, borderDp * density);
        this.crownSizeDp = crownSizeDp;
        this.centerX = centerX;
        this.centerY = centerY;
        this.intensity = intensity;
        this.scrim = scrim;

        buildCrown();

        fill.setStyle(Paint.Style.FILL);
        fill.setColor(baseColor);

        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeJoin(Paint.Join.ROUND);
        halo.setStrokeCap(Paint.Cap.ROUND);

        body.setStyle(Paint.Style.FILL);

        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeJoin(Paint.Join.ROUND);
        edge.setStrokeWidth(1.2f * density);

        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(borderPx);
        border.setColor(borderColor);
    }

    // ------------------------------------------------------------------
    // Presets
    // ------------------------------------------------------------------

    /** Small plan card in the grid. A selected card is brighter. */
    public static PremiumCardBackground planCard(float density, boolean selected) {
        return new PremiumCardBackground(
                density,
                12f,
                selected ? Color.rgb(20, 23, 11) : Color.rgb(16, 16, 20),
                selected ? ACCENT : Color.rgb(34, 34, 41),
                selected ? 1.5f : 1f,
                122f, 0.80f, 0.80f,
                selected ? 0.55f : 0.28f,
                0f);
    }

    /** Details panel under the grid: large crown in the empty space on the right. */
    public static PremiumCardBackground detailsPanel(float density) {
        return new PremiumCardBackground(
                density,
                12f,
                Color.rgb(16, 16, 20),
                Color.rgb(34, 34, 41),
                1f,
                190f, 0.83f, 0.58f,
                0.46f,
                0.50f);
    }

    /** Free access card: quieter, in the top-right corner. */
    public static PremiumCardBackground freeAccess(float density) {
        return new PremiumCardBackground(
                density,
                14f,
                Color.rgb(16, 16, 20),
                Color.rgb(34, 34, 41),
                1f,
                130f, 0.88f, 0.30f,
                0.22f,
                0.50f);
    }

    // ------------------------------------------------------------------
    // Geometry
    // ------------------------------------------------------------------

    /** Crown outline in a 24 x 24 box: five points, a base bar and three tips. */
    private void buildCrown() {
        Path body24 = new Path();
        body24.moveTo(5f, 16f);
        body24.lineTo(3f, 5f);
        body24.lineTo(8.5f, 10f);
        body24.lineTo(12f, 4f);
        body24.lineTo(15.5f, 10f);
        body24.lineTo(21f, 5f);
        body24.lineTo(19f, 16f);
        body24.close();

        Path bar = new Path();
        bar.addRect(5f, 18f, 19f, 20f, Path.Direction.CW);

        Path tips = new Path();
        tips.addCircle(3f, 5f, 1.35f, Path.Direction.CW);
        tips.addCircle(12f, 4f, 1.35f, Path.Direction.CW);
        tips.addCircle(21f, 5f, 1.35f, Path.Direction.CW);

        // Union so the edge stroke follows only the outer outline.
        crown.reset();
        crown.set(body24);
        crown.op(bar, Path.Op.UNION);
        crown.op(tips, Path.Op.UNION);
    }

    @Override
    protected void onBoundsChange(android.graphics.Rect bounds) {
        super.onBoundsChange(bounds);

        float w = bounds.width();
        float h = bounds.height();
        if (w <= 0f || h <= 0f) return;

        rect.set(0f, 0f, w, h);
        clip.reset();
        clip.addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);

        float size = crownSizeDp * density;
        float cx = centerX * w;
        float cy = centerY * h;
        float k = size / 24f;

        matrix.reset();
        matrix.postTranslate(-12f, -12f);
        matrix.postScale(k, k);
        matrix.postRotate(ANGLE_DEGREES);
        matrix.postTranslate(cx, cy);

        crownPlaced.reset();
        crown.transform(matrix, crownPlaced);
        crownPlaced.computeBounds(crownBounds, true);

        // Soft sheen from the top-left corner.
        float diagonal = (float) Math.sqrt(w * w + h * h);
        sheen.setShader(new RadialGradient(
                0f, 0f, diagonal * 0.87f,
                new int[] { Color.argb(12, 255, 255, 255), Color.TRANSPARENT },
                null,
                Shader.TileMode.CLAMP));

        // Glow behind the crown.
        float glowRadius = size * 0.95f;
        int glowCore = Color.argb(Math.round(255f * 0.26f * intensity), 213, 234, 50);
        int glowMid = Color.argb(Math.round(255f * 0.08f * intensity), 213, 234, 50);
        glow.setShader(new RadialGradient(
                cx, cy, glowRadius,
                new int[] { glowCore, glowMid, Color.TRANSPARENT },
                new float[] { 0f, 0.45f, 1f },
                Shader.TileMode.CLAMP));

        // Body fades from bright (top right) to faint (bottom left).
        int bodyStrong = Color.argb(Math.round(255f * 0.80f * intensity), 213, 234, 50);
        int bodyWeak = Color.argb(Math.round(255f * 0.14f * intensity), 213, 234, 50);
        body.setShader(new LinearGradient(
                crownBounds.left, crownBounds.bottom,
                crownBounds.right, crownBounds.top,
                bodyWeak, bodyStrong,
                Shader.TileMode.CLAMP));

        // Crisp lighter edge, same direction.
        int edgeStrong = Color.argb(Math.round(255f * 0.55f * intensity), 235, 250, 120);
        int edgeWeak = Color.argb(Math.round(255f * 0.10f * intensity), 235, 250, 120);
        edge.setShader(new LinearGradient(
                crownBounds.left, crownBounds.bottom,
                crownBounds.right, crownBounds.top,
                edgeWeak, edgeStrong,
                Shader.TileMode.CLAMP));

        // Keeps text on the left clear of the crown.
        if (scrim > 0f) {
            int scrimStrong = Color.argb(
                    Math.round(255f * scrim),
                    Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor));
            scrimPaint.setShader(new LinearGradient(
                    0f, 0f, w * 0.80f, 0f,
                    scrimStrong,
                    Color.argb(0, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor)),
                    Shader.TileMode.CLAMP));
        }
    }

    // ------------------------------------------------------------------
    // Drawing
    // ------------------------------------------------------------------

    @Override
    public void draw(Canvas canvas) {
        android.graphics.Rect b = getBounds();
        if (b.width() <= 0 || b.height() <= 0) return;

        int save = canvas.save();
        canvas.translate(b.left, b.top);
        canvas.clipPath(clip);

        fill.setAlpha(alpha);
        canvas.drawPath(clip, fill);

        canvas.drawRect(rect, sheen);
        canvas.drawRect(rect, glow);

        // Halo: widening, fainter strokes instead of a blur.
        drawHalo(canvas, 10f, 0.05f);
        drawHalo(canvas, 6f, 0.08f);
        drawHalo(canvas, 3f, 0.12f);

        canvas.drawPath(crownPlaced, body);
        canvas.drawPath(crownPlaced, edge);

        if (scrim > 0f) {
            canvas.drawRect(rect, scrimPaint);
        }

        canvas.restoreToCount(save);

        // Border on top; it also hides the clip's edge.
        float inset = borderPx / 2f;
        RectF borderRect = new RectF(
                b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
        border.setAlpha(alpha);
        canvas.drawRoundRect(
                borderRect,
                Math.max(0f, cornerRadiusPx - inset),
                Math.max(0f, cornerRadiusPx - inset),
                border);
    }

    private void drawHalo(Canvas canvas, float widthDp, float baseAlpha) {
        halo.setStrokeWidth(widthDp * density);
        halo.setColor(Color.argb(
                Math.round(255f * baseAlpha * intensity), 213, 234, 50));
        canvas.drawPath(crownPlaced, halo);
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        // Not used.
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
