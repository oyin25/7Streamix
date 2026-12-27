package org.mayweb.streamix;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.bumptech.glide.RequestManager;

import java.util.ArrayList;
import java.util.List;

/** The tilted wall of a service's posters behind the TV hero. */
final class PosterWall extends FrameLayout {

    private static final int COLUMNS = 7, ROWS = 4, W = 104, H = 154, GAP = 9;
    private final List<ImageView> tiles = new ArrayList<>();

    PosterWall(Context context, float unit) {
        super(context);
        FrameLayout sheet = new FrameLayout(context);
        sheet.setClipChildren(false);
        int[] drop = {0, -70, -25, -95, -40, -110, -55};
        for (int c = 0; c < COLUMNS; c++) {
            for (int r = 0; r < ROWS; r++) {
                ImageView tile = new ImageView(context);
                tile.setScaleType(ImageView.ScaleType.CENTER_CROP);
                GradientDrawable corners = new GradientDrawable();
                corners.setColor(0xFF1B1B22);
                corners.setCornerRadius(7 * unit);
                tile.setBackground(corners);
                tile.setClipToOutline(true);
                LayoutParams at = new LayoutParams(Math.round(W * unit), Math.round(H * unit));
                at.leftMargin = Math.round(c * (W + GAP) * unit);
                at.topMargin = Math.round((r * (H + GAP) + drop[c]) * unit);
                sheet.addView(tile, at);
                tiles.add(tile);
            }
        }
        LayoutParams place = new LayoutParams(Math.round(COLUMNS * (W + GAP) * unit),
                Math.round(ROWS * (H + GAP) * unit));
        place.leftMargin = Math.round(300 * unit);
        place.topMargin = Math.round(-30 * unit);
        sheet.setRotation(-9f);
        setClipChildren(false);
        addView(sheet, place);

        // Darkens the left side so the logo and text stay readable.
        View shade = new View(context);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0B0B10, 0xA60B0B10, 0x330B0B10}));
        addView(shade, new LayoutParams(-1, -1));
    }

    /** Fills every tile, repeating the posters if there are only a few. */
    void show(RequestManager glide, List<String> posters) {
        if (posters == null || posters.isEmpty()) {
            setVisibility(INVISIBLE);
            return;
        }
        for (int i = 0; i < tiles.size(); i++) {
            // Down each column, so repeats do not sit side by side.
            glide.load(posters.get(i % posters.size())).override(312, 462).centerCrop().into(tiles.get(i));
        }
        setVisibility(VISIBLE);
        setAlpha(0f);
        animate().alpha(1f).setDuration(350).start();
    }
}
