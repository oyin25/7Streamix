package org.mayweb.streamix;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

public class TopNumberTextView extends View {

    private String text = "1";

    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect textBounds = new Rect();

    private float density;

    public TopNumberTextView(Context context) {
        super(context);
        init(context);
    }

    public TopNumberTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public TopNumberTextView(
            Context context,
            AttributeSet attrs,
            int defStyleAttr
    ) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {

        density =
                context.getResources()
                        .getDisplayMetrics()
                        .density;

        strokePaint.setStyle(Paint.Style.STROKE);

        /*
         * Netflix-like rank outline:
         *
         * - bright enough to read against black
         * - not pure white / harsh
         * - dp-based width so it looks consistent across densities
         */
        strokePaint.setStrokeWidth(dp(1.8f));
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setColor(
                Color.parseColor("#D8D8D8")
        );

        strokePaint.setTextAlign(Paint.Align.CENTER);

        strokePaint.setTypeface(
                Typeface.create(
                        "sans-serif-black",
                        Typeface.BOLD
                )
        );

        setLayerType(
                View.LAYER_TYPE_SOFTWARE,
                null
        );
    }

    public void setText(String value) {

        if (
                value == null ||
                value.trim().isEmpty()
        ) {
            text = "";
        } else {
            text = value.trim();
        }

        invalidate();
    }

    public String getText() {
        return text;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        if (
                text == null ||
                text.trim().isEmpty()
        ) {
            return;
        }

        final int width = getWidth();
        final int height = getHeight();

        if (
                width <= 0 ||
                height <= 0
        ) {
            return;
        }

        /*
         * Do NOT scale from height only.
         *
         * The old version used 96% of the full view height, which made
         * 1/2/3 enormous and could clip "10".
         *
         * Fit inside both dimensions instead, with deliberate breathing
         * room similar to Netflix's outlined Top 10 numerals.
         */
        final float targetWidth =
                width * 0.92f;

        final float targetHeight =
                height * 0.86f;

        float probeTextSize = 200f;

        strokePaint.setTextSize(
                probeTextSize
        );

        strokePaint.getTextBounds(
                text,
                0,
                text.length(),
                textBounds
        );

        float measuredWidth =
                Math.max(
                        1f,
                        textBounds.width()
                );

        float measuredHeight =
                Math.max(
                        1f,
                        textBounds.height()
                );

        float widthScale =
                targetWidth / measuredWidth;

        float heightScale =
                targetHeight / measuredHeight;

        float scale =
                Math.min(
                        widthScale,
                        heightScale
                );

        float finalTextSize =
                probeTextSize * scale;

        /*
         * Keep very narrow single digits from becoming absurdly tall.
         */
        float maxTextSize =
                height * 1.05f;

        if (
                finalTextSize >
                maxTextSize
        ) {
            finalTextSize =
                    maxTextSize;
        }

        strokePaint.setTextSize(
                finalTextSize
        );

        strokePaint.getTextBounds(
                text,
                0,
                text.length(),
                textBounds
        );

        float x =
                width / 2f;

        /*
         * Center the actual glyph bounds vertically.
         */
        float y =
                (height / 2f)
                -
                (
                        (
                                textBounds.top
                                +
                                textBounds.bottom
                        )
                        / 2f
                );

        canvas.drawText(
                text,
                x,
                y,
                strokePaint
        );
    }

    private float dp(float value) {
        return value * density;
    }
}
