package org.mayweb.streamix.addon.ui;

import org.mayweb.streamix.live.SportSource;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.AddonQuickInstall;
import org.mayweb.streamix.addon.AddonStore;

import java.util.ArrayList;

import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import org.mayweb.streamix.*;
import org.mayweb.streamix.addon.*;
import android.net.Uri;
import android.text.SpannableString;
import android.text.style.RelativeSizeSpan;
public class AddonOnboardingActivity extends AppCompatActivity {
    private static final String PREFS = "streamix_addon_onboarding", K_SHOWN = "first_run_shown";
    private static final int COUNTRY = 0, MOVIES = 1, LIVE = 2;
    /* {name, description, manifest address} */
    private static final String[][] MOVIE_ADDONS = {
        {"Torrentio", "Torrent streams for movies and series", "https://torrentio.strem.fun/manifest.json"},
        {"Magnetio", "Open source, searches many torrent sites", "https://magnetio.peterdsp.dev/manifest.json"}};

    private final ArrayList<Integer> steps = new ArrayList<Integer>();
    private int index;
    private boolean tv, changed;
    private String status = "";

    public static boolean shouldShowFirstRun(Context c) {
        return c != null && !c.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(K_SHOWN, false)
                && !FirstRunPolicy.hasStreamSource(c);
    }

    public static void open(Context c) {
        Intent i = new Intent(c, AddonOnboardingActivity.class);
        if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
    }

    public static void openFirstRun(Context c, boolean country, boolean movies, boolean live) {
        c.startActivity(new Intent(c, AddonOnboardingActivity.class)
                .putExtra("country", country).putExtra("movies", movies).putExtra("live", live));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent i = getIntent();
        if (i.getBooleanExtra("country", false)) steps.add(COUNTRY);
        if (i.getBooleanExtra("movies", !i.hasExtra("movies"))) steps.add(MOVIES);
        if (i.getBooleanExtra("live", false)) steps.add(LIVE);
        if (steps.isEmpty()) { finish(); return; }
        if (state != null) { index = state.getInt("index"); changed = state.getBoolean("changed"); }
        tv = getResources().getConfiguration().screenWidthDp >= 720;
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        render();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("index", index);
        out.putBoolean("changed", changed);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!steps.isEmpty() && steps.get(index) != COUNTRY) render();
    }

    @Override
    public void onBackPressed() {
        if (index > 0) { index--; status = ""; render(); return; }
        if (steps.get(0) == COUNTRY && !StreamixRegion.hasChosen(this)) {
            StreamixRegion.set(this, StreamixRegion.detect(this));
        }
        done();
    }

    private void next() {
        status = "";
        if (index + 1 < steps.size()) { index++; render(); } else done();
    }

    private void done() {
        if (changed) {
            startActivity(new Intent(this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        }
        finish();
    }

    private void render() {
        final int step = steps.get(index);
        View focused = getCurrentFocus();
        Object keep = focused == null ? null : focused.getTag();

        LinearLayout intro = column();
        intro.addView(text((index + 1) + " of " + steps.size(), 13, 0x99FFFFFF));
        intro.addView(text(step == COUNTRY ? "Where are you watching?"
                : step == MOVIES ? "Movies and series" : "Live TV", tv ? 34 : 28, Color.WHITE));
        intro.addView(text(step == COUNTRY ? "We use this to choose what shows up on your home screen."
                : step == MOVIES ? "Pick where Streamix should look for things to watch. You can change this later."
                : "Follow live matches. Choose your sports on the setup page, copy the link, then install it.",
                15, 0xB3FFFFFF));
        if (step != COUNTRY) intro.addView(text("Add-ons are independent services. Streamix does not host content, and you are responsible for following local laws.", 12, 0x73FFFFFF));
        if (status.length() > 0) intro.addView(text(status, 14, 0xFFFFD166));

        LinearLayout list = column();
        if (step == COUNTRY) {
            final String detected = StreamixRegion.detect(this);
            row(list, StreamixRegion.flagFor(detected) + "  " + StreamixRegion.nameFor(detected), "Detected", pick(detected));
            for (StreamixRegion.Country c : StreamixRegion.all()) {
                if (!c.code.equals(detected)) row(list, StreamixRegion.flagFor(c.code) + "  " + c.name, "", pick(c.code));
            }
        } else if (step == MOVIES) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(K_SHOWN, true).apply();
            boolean any = false;
            for (final String[] a : MOVIE_ADDONS) {
                final boolean has = AddonQuickInstall.isInstalled(this, a[2]);
                any |= has;
                row(list, a[0] + "\n" + a[1], has ? "Installed" : "Install", new Runnable() {
                    public void run() { if (!has) install(a[2]); }
                });
            }
            row(list, "Use my own add-on link", "", new Runnable() {
                public void run() { startActivity(new Intent(AddonOnboardingActivity.this, AddonManagerActivity.class)); }
            });
            row(list, any ? "Continue" : "Skip for now", "", new Runnable() { public void run() { next(); } });
        } else {
            StreamixRegion.markSportPrompted(this);
            boolean has = !SportSource.discover(this).isEmpty();
            list.addView(text("Sports", 13, 0x99FFFFFF));
            row(list, "Sports add-on\nOpens the setup page in your browser", has ? "Installed" : "Set up", new Runnable() {
                public void run() {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(StreamixFirstRun.SPORT_CONFIGURE_URL)));
                    } catch (Throwable t) { status = "No browser here. Use your own link instead."; render(); }
                }
            });
            row(list, "Install copied link", "", new Runnable() {
                public void run() {
                    String url = StreamixFirstRun.readManifestFromClipboard(AddonOnboardingActivity.this);
                    if (url.length() == 0) { status = "Copy the add-on link first."; render(); } else install(url);
                }
            });
            row(list, "Use my own add-on link", "", new Runnable() {
                public void run() { startActivity(new Intent(AddonOnboardingActivity.this, AddonManagerActivity.class)); }
            });
            row(list, has ? "Finish" : "Skip for now", "", new Runnable() { public void run() { next(); } });
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(tv ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        root.setBackground(new Aurora());
        FrameLayout page = new FrameLayout(this);
        page.addView(root);
        root.setPadding(dp(tv ? 56 : 22), dp(tv ? 48 : 24), dp(tv ? 56 : 22), dp(16));
        root.addView(intro, new LinearLayout.LayoutParams(tv ? 0 : -1, -2, tv ? 1f : 0f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(tv ? dp(380) : -1, tv ? -1 : 0, tv ? 0f : 1f);
        p.setMargins(tv ? dp(48) : 0, tv ? 0 : dp(20), 0, 0);
        root.addView(scroll, p);
        setContentView(page);
        final int side = dp(tv ? 56 : 22), top = dp(tv ? 48 : 24), bottom = dp(16);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,
                new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(
                    View v, androidx.core.view.WindowInsetsCompat insets) {
                androidx.core.graphics.Insets i = insets.getInsets(
                        androidx.core.view.WindowInsetsCompat.Type.systemBars()
                        | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                v.setPadding(side + i.left, top + i.top, side + i.right, bottom + i.bottom);
                return insets;
            }
        });
        androidx.core.view.ViewCompat.requestApplyInsets(root);

        View target = keep == null ? null : list.findViewWithTag(keep);
        if (target == null) target = list.getChildAt(step == LIVE ? 1 : 0);
        target.requestFocus();
    }

    private Runnable pick(final String code) {
        return new Runnable() {
            public void run() {
                changed |= !code.equals(StreamixRegion.getCode(AddonOnboardingActivity.this));
                StreamixRegion.set(AddonOnboardingActivity.this, code);
                next();
            }
        };
    }

    private void install(String url) {
        status = "Installing\u2026";
        render();
        AddonQuickInstall.install(this, url, new AddonQuickInstall.Callback() {
            public void onInstalled(String name) { status = name + " is installed."; if (!isFinishing()) render(); }
            public void onFailed(String message) { status = message; if (!isFinishing()) render(); }
        });
    }

    private void row(LinearLayout list, String title, String state, final Runnable action) {
        final LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setFocusable(true);
        r.setTag(title);
        SpannableString s = new SpannableString(title);
        int cut = title.indexOf('\n');
        if (cut > 0) s.setSpan(new RelativeSizeSpan(0.8f), cut, title.length(), 0);
        final TextView a = text("", 16, Color.WHITE), b = text(state, 13, 0x99FFFFFF);
        a.setText(s);
        a.setPadding(0, 0, dp(12), 0);
        r.addView(a, new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(b);
        r.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean f) {
                GradientDrawable d = new GradientDrawable();
                d.setCornerRadius(dp(10));
                d.setColor(f ? Color.WHITE : 0x14FFFFFF);
                r.setBackground(d);
                a.setTextColor(f ? 0xFF121018 : Color.WHITE);
                b.setTextColor(f ? 0xFF4A4658 : 0x99FFFFFF);
            }
        });
        r.getOnFocusChangeListener().onFocusChange(r, false);
        r.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { action.run(); }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(6);
        list.addView(r, p);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(String value, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (sp >= 28) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** Static soft rainbow mist: a few radial gradients, no blur pass, no animation. */
    private static final class Aurora extends Drawable {
        private final Paint paint = new Paint(Paint.DITHER_FLAG);
        private final float[][] spot = {{0f, 1f, .6f}, {.3f, 1.1f, .5f}, {.62f, 1.05f, .5f}, {1f, .9f, .55f}, {.85f, 0f, .5f}};
        private final int[] color = {0xB0FF4F81, 0x80FFA64D, 0x6036D6B0, 0x903D8BFF, 0x808B5CF6};
        @Override public void draw(Canvas c) {
            int w = getBounds().width(), h = getBounds().height();
            c.drawColor(0xFF0B0A14);
            for (int i = 0; i < spot.length; i++) {
                float x = spot[i][0] * w, y = spot[i][1] * h, r = spot[i][2] * Math.max(w, h);
                paint.setShader(new RadialGradient(x, y, r, color[i], color[i] & 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, w, h, paint);
            }
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
