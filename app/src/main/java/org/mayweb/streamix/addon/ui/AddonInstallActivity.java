package org.mayweb.streamix.addon.ui;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.AddonStore;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Production Streamix Stremio add-on installer.
 *
 * Uses the same visual language as Streamix Settings and uses real drawable
 * ImageViews for navigation and actions rather than glyph TextViews.
 */
public class AddonInstallActivity extends AppCompatActivity {

    private static final int BG = Color.rgb(7, 7, 10);
    private static final int CARD = Color.rgb(17, 17, 22);
    private static final int CARD_ALT = Color.rgb(23, 23, 29);
    private static final int BORDER = Color.rgb(31, 31, 38);
    private static final int TEXT = Color.rgb(244, 244, 246);
    private static final int VALUE = Color.rgb(188, 188, 196);
    private static final int MUTED = Color.rgb(126, 126, 135);
    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int SUCCESS = Color.rgb(76, 205, 126);
    private static final int ERROR = Color.rgb(238, 95, 95);

    private static final int CONNECT_TIMEOUT_MS = 12000;
    private static final int READ_TIMEOUT_MS = 18000;
    private static final int MAX_MANIFEST_BYTES = 2 * 1024 * 1024;

    private String receivedLink = "";
    private String manifestUrl = "";
    private JSONObject loadedManifest;
    private volatile boolean fetchRunning = false;

    private ProgressBar loading;
    private ImageView stateIcon;
    private TextView status;
    private LinearLayout providerCard;
    private TextView providerName;
    private TextView providerMeta;
    private TextView providerDescription;
    private TextView capabilities;
    private TextView manifestUrlView;
    private LinearLayout primaryAction;
    private ImageView primaryActionIcon;
    private TextView primaryActionText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        View page = buildPage();
        setContentView(page);
        if ((getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_TYPE_MASK)
                == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION) {
            styleForTv((LinearLayout) page);
        }
        handleIncomingLink();
    }

    private View buildPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        root.addView(buildHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(64)
        ));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(10), dp(14), dp(40));

        TextView intro = text(
                "Streamix verifies the provider before it can be used for playback discovery.",
                14,
                VALUE,
                false
        );
        intro.setLineSpacing(0f, 1.12f);
        content.addView(intro);

        LinearLayout verifyCard = new LinearLayout(this);
        verifyCard.setOrientation(LinearLayout.HORIZONTAL);
        verifyCard.setGravity(Gravity.CENTER_VERTICAL);
        verifyCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        verifyCard.setBackground(roundRect(CARD, 15, BORDER));

        FrameLayout statusShell = new FrameLayout(this);
        statusShell.setBackground(roundRect(CARD_ALT, 12, BORDER));

        loading = new ProgressBar(this);
        statusShell.addView(
                loading,
                new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER)
        );

        stateIcon = new ImageView(this);
        stateIcon.setImageResource(R.drawable.ic_settings_check);
        stateIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        stateIcon.setVisibility(View.GONE);
        statusShell.addView(
                stateIcon,
                new FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER)
        );

        verifyCard.addView(statusShell, new LinearLayout.LayoutParams(dp(46), dp(46)));

        LinearLayout verifyCopy = new LinearLayout(this);
        verifyCopy.setOrientation(LinearLayout.VERTICAL);
        verifyCopy.addView(text("Provider verification", 14.5f, TEXT, true));

        status = text("Reading add-on link…", 12, MUTED, false);
        verifyCopy.addView(status);

        LinearLayout.LayoutParams copyParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        copyParams.leftMargin = dp(13);
        verifyCard.addView(verifyCopy, copyParams);

        LinearLayout.LayoutParams verifyParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        verifyParams.topMargin = dp(20);
        content.addView(verifyCard, verifyParams);

        providerCard = buildProviderCard();
        providerCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams providerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        providerParams.topMargin = dp(14);
        content.addView(providerCard, providerParams);

        primaryAction = actionRow(
                R.drawable.ic_settings_add,
                "Checking provider…",
                true
        );
        primaryActionIcon = (ImageView) primaryAction.getChildAt(0);
        primaryActionText = (TextView) primaryAction.getChildAt(1);
        primaryAction.setEnabled(false);
        primaryAction.setAlpha(0.55f);
        primaryAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                handlePrimaryAction();
            }
        });

        LinearLayout.LayoutParams primaryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(54)
        );
        primaryParams.topMargin = dp(18);
        content.addView(primaryAction, primaryParams);

        LinearLayout cancel = actionRow(
                R.drawable.ic_settings_back,
                "Cancel",
                false
        );
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(50)
        );
        cancelParams.topMargin = dp(10);
        content.addView(cancel, cancelParams);

        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
        ));

        return root;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), 0, dp(16), 0);

        FrameLayout backTouch = new FrameLayout(this);
        backTouch.setClickable(true);
        backTouch.setFocusable(true);

        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_settings_back);
        back.setColorFilter(Color.WHITE);
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        back.setContentDescription("Back");
        backTouch.addView(
                back,
                new FrameLayout.LayoutParams(dp(25), dp(25), Gravity.CENTER)
        );
        backTouch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        header.addView(backTouch, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = text("Install Add-on", 23, TEXT, true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        titleParams.leftMargin = dp(2);
        header.addView(title, titleParams);

        return header;
    }

    private LinearLayout buildProviderCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(roundRect(CARD, 16, BORDER));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconShell = new FrameLayout(this);
        iconShell.setBackground(roundRect(CARD_ALT, 12, BORDER));

        ImageView addonIcon = new ImageView(this);
        addonIcon.setImageResource(R.drawable.ic_settings_addons);
        addonIcon.setColorFilter(ACCENT);
        addonIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iconShell.addView(
                addonIcon,
                new FrameLayout.LayoutParams(dp(25), dp(25), Gravity.CENTER)
        );
        top.addView(iconShell, new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        providerName = text("Playback provider", 19, TEXT, true);
        providerMeta = text("", 11.5f, MUTED, false);
        titleBox.addView(providerName);
        titleBox.addView(providerMeta);

        LinearLayout.LayoutParams titleBoxParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        titleBoxParams.leftMargin = dp(13);
        top.addView(titleBox, titleBoxParams);

        ImageView verified = new ImageView(this);
        verified.setImageResource(R.drawable.ic_settings_check);
        verified.setColorFilter(SUCCESS);
        top.addView(verified, new LinearLayout.LayoutParams(dp(22), dp(22)));

        card.addView(top);

        providerDescription = text("", 13.5f, VALUE, false);
        providerDescription.setLineSpacing(0f, 1.1f);
        LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        descriptionParams.topMargin = dp(16);
        card.addView(providerDescription, descriptionParams);

        capabilities = text("", 12, VALUE, false);
        capabilities.setPadding(dp(12), dp(10), dp(12), dp(10));
        capabilities.setBackground(roundRect(CARD_ALT, 12, BORDER));
        LinearLayout.LayoutParams capabilityParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        capabilityParams.topMargin = dp(14);
        card.addView(capabilities, capabilityParams);

        manifestUrlView = text("", 10.5f, MUTED, false);
        manifestUrlView.setTextIsSelectable(true);
        manifestUrlView.setMaxLines(4);
        manifestUrlView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams urlParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        urlParams.topMargin = dp(14);
        card.addView(manifestUrlView, urlParams);

        return card;
    }

    private GradientDrawable tvBackground() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF2A1A5E, 0xFF07070A, 0xFF07070A, 0xFF243A0B});
    }

    /** Centered 640dp panel with large text and a visible focus ring. */
    private void styleForTv(LinearLayout root) {
        root.setBackground(tvBackground());
        ScrollView scroll = (ScrollView) root.getChildAt(1);
        LinearLayout content = (LinearLayout) scroll.getChildAt(0);
        content.setLayoutParams(new FrameLayout.LayoutParams(dp(640),
                ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));
        content.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if (child instanceof TextView) ((TextView) child).setGravity(Gravity.CENTER);
            if (child.isClickable()) {
                child.setFocusable(true);
                child.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(View v, boolean focused) {
                        v.animate().scaleX(focused ? 1.05f : 1f).scaleY(focused ? 1.05f : 1f)
                                .alpha(focused ? 1f : 0.75f).setDuration(120).start();
                    }
                });
                child.setAlpha(0.75f);
            }
        }
    }

    private void showOpeningTitle() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(tvBackground());
        box.addView(new ProgressBar(this), new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView label = text("Opening title…", 18, TEXT, true);
        label.setPadding(0, dp(18), 0, 0);
        label.setGravity(Gravity.CENTER);
        box.addView(label);
        setContentView(box);
    }

    private void handleIncomingLink() {
        Intent intent = getIntent();
        receivedLink = intent != null && intent.getDataString() != null
                ? intent.getDataString().trim()
                : "";

        if (receivedLink.isEmpty() && intent != null) {
            String extra = intent.getStringExtra("manifest_url");
            if (extra != null) receivedLink = extra.trim();
        }

        // Launcher "open this title" links are not add-on installs.
        if (org.mayweb.streamix.StremioLinkRouter.route(this, receivedLink)) {
            showOpeningTitle();
            return;
        }

        manifestUrl = normalizeManifestUrl(receivedLink);

        if (manifestUrl.isEmpty()) {
            showError("The add-on link is missing or invalid.");
            return;
        }

        fetchManifest();
    }

    private String normalizeManifestUrl(String value) {
        if (value == null) return "";

        String clean = value.trim();
        if (clean.isEmpty()) return "";

        if (clean.regionMatches(true, 0, "stremio://", 0, "stremio://".length())) {
            clean = "https://" + clean.substring("stremio://".length());
        }

        if (!clean.startsWith("https://") && !clean.startsWith("http://")) {
            return "";
        }

        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }

        if (!clean.toLowerCase().endsWith("/manifest.json")
                && !clean.toLowerCase().endsWith("manifest.json")) {
            clean += "/manifest.json";
        }

        return clean;
    }

    private void fetchManifest() {
        if (fetchRunning) return;

        fetchRunning = true;
        loadedManifest = null;
        setLoadingState("Checking provider manifest…");

        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(manifestUrl).openConnection();
                    connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                    connection.setReadTimeout(READ_TIMEOUT_MS);
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestMethod("GET");
                    connection.setRequestProperty("Accept", "application/json");
                    connection.setRequestProperty("User-Agent", "Streamix-Android-AddonInstaller");

                    int code = connection.getResponseCode();
                    if (code < 200 || code >= 300) {
                        throw new Exception("Provider returned HTTP " + code + ".");
                    }

                    InputStream input = connection.getInputStream();
                    BufferedReader reader = new BufferedReader(new InputStreamReader(input, "UTF-8"));
                    StringBuilder body = new StringBuilder();
                    char[] buffer = new char[4096];
                    int total = 0;
                    int read;

                    while ((read = reader.read(buffer)) >= 0) {
                        total += read;
                        if (total > MAX_MANIFEST_BYTES) {
                            reader.close();
                            throw new Exception("Provider manifest is unexpectedly large.");
                        }
                        body.append(buffer, 0, read);
                    }
                    reader.close();

                    final JSONObject manifest = new JSONObject(body.toString());
                    validateManifest(manifest);

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            fetchRunning = false;
                            loadedManifest = manifest;
                            showVerifiedManifest(manifest);
                        }
                    });

                } catch (final Exception error) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            fetchRunning = false;
                            showError(error.getMessage() == null
                                    ? "Unable to verify this provider."
                                    : error.getMessage());
                        }
                    });
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        });
        worker.setName("StreamixAddonManifestCheck");
        worker.start();
    }

    private void validateManifest(JSONObject manifest) throws Exception {
        String id = manifest.optString("id", "").trim();
        String name = manifest.optString("name", "").trim();

        if (id.isEmpty() || name.isEmpty()) {
            throw new Exception("This is not a valid Stremio provider manifest.");
        }

        JSONArray resources = manifest.optJSONArray("resources");
        boolean hasStream = false;

        if (resources != null) {
            for (int i = 0; i < resources.length(); i++) {
                Object item = resources.opt(i);
                if (item instanceof String) {
                    if ("stream".equalsIgnoreCase(String.valueOf(item))) {
                        hasStream = true;
                    }
                } else if (item instanceof JSONObject) {
                    if ("stream".equalsIgnoreCase(((JSONObject) item).optString("name", ""))) {
                        hasStream = true;
                    }
                }
            }
        }

        if (!hasStream) {
            throw new Exception("This add-on does not expose playback streams.");
        }
    }

    private void showVerifiedManifest(JSONObject manifest) {
        loading.setVisibility(View.GONE);
        stateIcon.setVisibility(View.VISIBLE);
        stateIcon.setImageResource(R.drawable.ic_settings_check);
        stateIcon.setColorFilter(SUCCESS);
        status.setText("Provider verified");
        status.setTextColor(SUCCESS);

        providerCard.setVisibility(View.VISIBLE);

        String name = manifest.optString("name", "Playback provider").trim();
        String version = manifest.optString("version", "").trim();
        String description = manifest.optString("description", "").trim();

        providerName.setText(name);
        providerMeta.setText(
                (version.isEmpty() ? "" : "Version " + version + "  •  ")
                        + hostFromUrl(manifestUrl)
        );
        providerDescription.setText(
                description.isEmpty()
                        ? "This provider supplies playback sources to Streamix."
                        : description
        );
        capabilities.setText(buildCapabilities(manifest));
        manifestUrlView.setText(manifestUrl);

        JSONObject installedById = AddonStore.findByAddonId(
                this,
                manifest.optString("id", "")
        );
        JSONObject installedByUrl = AddonStore.findByManifestUrl(this, manifestUrl);
        boolean updating = installedById != null || installedByUrl != null;

        primaryAction.setEnabled(true);
        primaryAction.setAlpha(1f);
        primaryActionIcon.setImageResource(
                updating ? R.drawable.ic_settings_refresh : R.drawable.ic_settings_add
        );
        primaryActionText.setText(updating ? "Update add-on" : "Install add-on");
    }

    private void setLoadingState(String message) {
        loading.setVisibility(View.VISIBLE);
        stateIcon.setVisibility(View.GONE);
        status.setText(message);
        status.setTextColor(MUTED);
        providerCard.setVisibility(View.GONE);
        primaryAction.setEnabled(false);
        primaryAction.setAlpha(0.55f);
        primaryActionIcon.setImageResource(R.drawable.ic_settings_add);
        primaryActionText.setText("Checking provider…");
    }

    private void showError(String message) {
        loading.setVisibility(View.GONE);
        stateIcon.setVisibility(View.VISIBLE);
        stateIcon.setImageResource(R.drawable.ic_settings_warning);
        stateIcon.setColorFilter(ERROR);
        status.setText(message == null || message.trim().isEmpty()
                ? "Unable to verify provider."
                : message.trim());
        status.setTextColor(ERROR);
        providerCard.setVisibility(View.GONE);
        primaryAction.setEnabled(true);
        primaryAction.setAlpha(1f);
        primaryActionIcon.setImageResource(R.drawable.ic_settings_refresh);
        primaryActionText.setText("Try again");
    }

    private void handlePrimaryAction() {
        if (fetchRunning) return;

        if (loadedManifest == null) {
            fetchManifest();
            return;
        }

        boolean saved = AddonStore.save(this, manifestUrl, loadedManifest);

        if (!saved) {
            Toast.makeText(this, "Unable to save this add-on.", Toast.LENGTH_SHORT).show();
            return;
        }

        Toast.makeText(
                this,
                loadedManifest.optString("name", "Provider") + " is ready.",
                Toast.LENGTH_SHORT
        ).show();

        setResult(RESULT_OK);
        finish();
    }

    private String buildCapabilities(JSONObject manifest) {
        JSONArray types = manifest.optJSONArray("types");
        StringBuilder result = new StringBuilder();

        if (types != null) {
            for (int i = 0; i < types.length(); i++) {
                String type = types.optString(i, "").trim().toLowerCase();
                String label = "";
                if ("movie".equals(type)) label = "Movies";
                if ("series".equals(type)) label = "TV Series";
                if ("anime".equals(type)) label = "Anime";
                if (!label.isEmpty()) {
                    if (result.length() > 0) result.append("  •  ");
                    result.append(label);
                }
            }
        }

        if (result.length() > 0) result.append("  •  ");
        result.append("Playback sources");
        return result.toString();
    }

    private String hostFromUrl(String value) {
        try {
            String host = Uri.parse(value).getHost();
            return host == null ? "Provider" : host;
        } catch (Exception ignored) {
            return "Provider";
        }
    }

    private LinearLayout actionRow(int iconRes, String label, boolean accent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(roundRect(
                accent ? ACCENT : CARD_ALT,
                13,
                accent ? ACCENT : BORDER
        ));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(accent ? Color.rgb(20, 20, 20) : VALUE);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        row.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));

        TextView text = text(
                label,
                14.5f,
                accent ? Color.rgb(20, 20, 20) : TEXT,
                true
        );
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        textParams.leftMargin = dp(9);
        row.addView(text, textParams);

        return row;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable roundRect(int fill, int radiusDp, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
