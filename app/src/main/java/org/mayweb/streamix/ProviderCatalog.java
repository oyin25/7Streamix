package org.mayweb.streamix;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The TV page for one streaming service: the Home catalog filled with that
 * service's rows. It is a full-screen dialog, so Back returns to the same card.
 */
final class ProviderCatalog {

    private static final String REGION = "US";

    static void show(Context context, final ProviderInfo provider) {
        final Dialog dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        final float unit = TvCatalogView.unit(context);

        final List<GenreRow> rows = new ArrayList<>();
        final TvCatalogView catalog = new TvCatalogView(dialog.getContext(), rows,
                new ArrayList<ContinueWatchingItem>(), "provider_" + provider.id);
        final TextView status = text(dialog.getContext(), 14 * unit, 0xCCFFFFFF);
        status.setGravity(Gravity.CENTER);
        // Rows saved from the last visit show straight away.
        if (!catalog.hasSaved()) status.setText("Loading " + ServiceCard.displayName(provider) + "\u2026");

        final TextView region = text(dialog.getContext(), 10 * unit, 0xB3FFFFFF);
        region.setLetterSpacing(0.14f);
        region.setText(REGION + " CATALOG");

        FrameLayout screen = new FrameLayout(dialog.getContext());
        screen.addView(catalog, new FrameLayout.LayoutParams(-1, -1));
        screen.addView(status, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Math.round(30 * unit));
        corner.leftMargin = Math.round(48 * unit);
        corner.topMargin = Math.round(24 * unit);
        screen.addView(badge(dialog.getContext(), provider, region, unit), corner);

        dialog.setContentView(screen);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(0xFF0B0B10));
        dialog.getWindow().setLayout(-1, -1);
        dialog.show();
        catalog.requestFocus();

        catalog.api().getProviderHome(provider.id, REGION, new TmdbApiClient.Callback<ProviderHomeResult>() {
            @Override
            public void onSuccess(ProviderHomeResult result) {
                if (!dialog.isShowing() || result == null) return;
                Set<String> used = new HashSet<>();
                add(rows, used, result.top10Title, result.top10);
                for (GenreRow row : result.rows) add(rows, used, row.getRowTitle(), row.getMovies());
                if (result.region != null && !result.region.isEmpty()) {
                    region.setText(result.region + " CATALOG");
                }
                status.setText(rows.isEmpty() && !catalog.hasSaved()
                        ? "Nothing from " + ServiceCard.displayName(provider) + " right now." : "");
            }

            @Override
            public void onError(String error) {
                if (dialog.isShowing() && !catalog.hasSaved()) {
                    status.setText("Couldn\u2019t load this service. Press Back and try again.");
                }
            }
        });
    }

    private static void add(List<GenreRow> into, Set<String> used, String title, List<Movie> movies) {
        if (title != null && movies != null && !movies.isEmpty() && used.add(title)) {
            into.add(new GenreRow(title, movies));
        }
    }

    /** The pill at the top left: logo, name and catalog region. */
    private static View badge(Context context, ProviderInfo provider, TextView region, float unit) {
        LinearLayout pill = new LinearLayout(context);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Math.round(7 * unit), 0, Math.round(13 * unit), 0);
        GradientDrawable face = new GradientDrawable();
        face.setColor(0xD9141418);
        face.setCornerRadius(15 * unit);
        pill.setBackground(face);

        ImageView logo = new ImageView(context);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pill.addView(logo, new LinearLayout.LayoutParams(Math.round(38 * unit), Math.round(18 * unit)));
        ServiceCard.loadLogo(Glide.with(context), logo, provider, null, null);

        TextView name = text(context, 12 * unit, Color.WHITE);
        name.setText(ServiceCard.displayName(provider));
        name.setPadding(Math.round(9 * unit), 0, Math.round(10 * unit), 0);
        pill.addView(name);

        View divider = new View(context);
        divider.setBackgroundColor(0x40FFFFFF);
        pill.addView(divider, new LinearLayout.LayoutParams(Math.max(1, Math.round(unit)), Math.round(12 * unit)));

        region.setPadding(Math.round(10 * unit), 0, 0, 0);
        pill.addView(region);
        return pill;
    }

    private static TextView text(Context context, float pixels, int color) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, pixels);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setSingleLine(true);
        return view;
    }
}
