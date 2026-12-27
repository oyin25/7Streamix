package org.mayweb.streamix;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A streaming service tile: the brand logo on a dark card. Shared by phone and TV. */
final class ServiceCard extends FrameLayout {

    static final int WIDTH = 108, HEIGHT = 60;

    private final GradientDrawable face;
    private final float unit;

    /** @param unit pixels per design unit: the display density on phones. */
    ServiceCard(Context context, ProviderInfo provider, float unit, RequestManager glide) {
        super(context);
        this.unit = unit;
        face = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF2B2B2F, 0xFF1D1D20});
        face.setCornerRadius(px(10));
        setBackground(face);
        highlight(false);
        setContentDescription(displayName(provider));

        final TextView name = new TextView(context);
        name.setText(displayName(provider));
        name.setTextColor(Color.WHITE);
        name.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px(11));
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        name.setPadding(px(6), 0, px(6), 0);
        addView(name, new LayoutParams(-1, -1));

        ImageView logo = new ImageView(context);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LayoutParams box = new LayoutParams(-1, -1);
        box.setMargins(px(18), px(14), px(18), px(14));
        addView(logo, box);
        loadLogo(glide, logo, provider, null, new Runnable() {
            @Override
            public void run() {
                name.setVisibility(INVISIBLE);
            }
        });
    }

    void highlight(boolean on) {
        face.setStroke(on ? px(2) : Math.max(1, px(1)), on ? 0xF2FFFFFF : 0x17FFFFFF);
        animate().scaleX(on ? 1.06f : 1f).scaleY(on ? 1.06f : 1f).setDuration(160).start();
    }

    private int px(int value) {
        return Math.round(value * unit);
    }

    // ---- names and logos ----

    static String slug(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
        if (n.contains("netflix")) return "netflix";
        if (n.contains("prime") || n.startsWith("amazon")) return "prime_video";
        if (n.startsWith("disney")) return "disney_plus";
        if (n.startsWith("appletv")) return "apple_tv";
        if (n.startsWith("hulu")) return "hulu";
        if (n.startsWith("paramount")) return "paramount_plus";
        return n;
    }

    static String displayName(ProviderInfo provider) {
        String slug = slug(provider.name);
        if ("prime_video".equals(slug)) return "Prime Video";
        if ("disney_plus".equals(slug)) return "Disney+";
        if ("apple_tv".equals(slug)) return "Apple TV+";
        if ("paramount_plus".equals(slug)) return "Paramount+";
        return provider.name == null ? "" : provider.name.trim();
    }

    /** TMDB's wide network wordmarks. A wrong or missing one falls back to the backend logo. */
    private static String wordmark(String slug) {
        String path = "netflix".equals(slug) ? "wwemzKWzjKYJFfCeiB57q3r4Bcm"
                : "hulu".equals(slug) ? "pqUTCleNUiTLAVlelGxUgWn1ELh"
                : "prime_video".equals(slug) ? "ifhbNuuVnlwYy5oXA5VIb2YR8AZ"
                : "apple_tv".equals(slug) ? "4KAy34EHvRM25Ih8wb82AuGU7zJ"
                : "disney_plus".equals(slug) ? "gJ8VX6JSu3ciXHuC2dDGAo2lvwM"
                : "paramount_plus".equals(slug) ? "fi83B1oztoS47xxcemFdPMhIzK" : null;
        return path == null ? null : "https://image.tmdb.org/t/p/w500/" + path + ".png";
    }

    interface Guard {
        /** False once the view has been given to something else. */
        boolean current();
    }

    /** Tries res/drawable/provider_name first, then the wordmark, then the backend's logo. */
    static void loadLogo(RequestManager glide, ImageView view, ProviderInfo provider, Guard guard, Runnable shown) {
        String slug = slug(provider.name);
        List<Object> choices = new ArrayList<>();
        Context context = view.getContext();
        int bundled = context.getResources().getIdentifier("provider_" + slug, "drawable", context.getPackageName());
        if (bundled != 0) choices.add(bundled);
        String mark = wordmark(slug);
        if (mark != null) choices.add(mark);
        if (BecauseYouWatchedPicker.has(provider.logoUrl)) choices.add(provider.logoUrl);
        // These two wordmarks are dark, and would vanish on a dark card.
        String tinted = "apple_tv".equals(slug) || "disney_plus".equals(slug) ? mark : null;
        attempt(glide, view, choices, 0, tinted, guard, shown);
    }

    private static void attempt(final RequestManager glide, final ImageView view, final List<Object> choices,
                                final int index, final String tinted, final Guard guard, final Runnable shown) {
        if (index >= choices.size() || (guard != null && !guard.current())) return;
        Object choice = choices.get(index);
        if (choice.equals(tinted)) view.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        else view.clearColorFilter();
        glide.load(choice).listener(new RequestListener<Drawable>() {
            @Override
            public boolean onLoadFailed(GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                view.post(new Runnable() {
                    @Override
                    public void run() {
                        attempt(glide, view, choices, index + 1, tinted, guard, shown);
                    }
                });
                return false;
            }

            @Override
            public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource source, boolean isFirstResource) {
                if (shown != null) view.post(shown);
                return false;
            }
        }).into(view);
    }

    static void open(Context context, ProviderInfo provider) {
        // TV and large screens get the catalog layout; phones keep the service page.
        if (context.getResources().getBoolean(R.bool.enable_fixed_tv_hero_scroll)) {
            ProviderCatalog.show(context, provider);
            return;
        }
        Intent intent = new Intent(context, ProviderActivity.class);
        intent.putExtra("provider_id", provider.id);
        intent.putExtra("provider_name", provider.name);
        intent.putExtra("provider_logo_url", provider.logoUrl);
        intent.putExtra("theme_primary", provider.themePrimary);
        intent.putExtra("theme_secondary", provider.themeSecondary);
        context.startActivity(intent);
    }

    static CharSequence heading() {
        SpannableString text = new SpannableString("STREAMING SERVICES   on Streamix");
        text.setSpan(new ForegroundColorSpan(0x80FFFFFF), 18, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    /** The phone's row: heading plus a sideways strip of cards. */
    static View section(Context context, RequestManager glide, List<ProviderInfo> providers) {
        float density = context.getResources().getDisplayMetrics().density;
        int edge = Math.round(16 * density);
        LinearLayout section = new LinearLayout(context);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, edge, 0, Math.round(8 * density));

        TextView title = new TextView(context);
        title.setText(heading());
        title.setTextColor(Color.WHITE);
        title.setTextSize(12);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(0.08f);
        title.setPadding(edge, 0, edge, Math.round(8 * density));
        section.addView(title);

        HorizontalScrollView scroller = new HorizontalScrollView(context);
        scroller.setHorizontalScrollBarEnabled(false);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroller.setClipToPadding(false);
        // Room for the focused card to grow.
        scroller.setPadding(edge, Math.round(4 * density), edge, Math.round(4 * density));
        LinearLayout strip = new LinearLayout(context);
        strip.setClipChildren(false);
        for (final ProviderInfo provider : providers) {
            if (provider == null || provider.id <= 0) continue;
            final ServiceCard card = new ServiceCard(context, provider, density, glide);
            card.setFocusable(true);
            card.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(v.getContext(), provider);
                }
            });
            card.setOnFocusChangeListener(new OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean focused) {
                    card.highlight(focused);
                }
            });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(
                    Math.round(WIDTH * density), Math.round(HEIGHT * density));
            size.rightMargin = Math.round(10 * density);
            strip.addView(card, size);
        }
        scroller.addView(strip);
        section.addView(scroller);
        return section;
    }
}
