package org.mayweb.streamix;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.UiModeManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Configuration;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Build;
import android.os.Environment;
import android.os.SystemClock;
import android.net.Network;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.view.WindowManager;
import androidx.core.app.ActivityCompat;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import org.json.JSONObject;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Streamix Share v1 send/receive screen.
 *
 * Control plane: Streamix backend.
 * Data plane: StreamixShareLan, direct LAN/hotspot only.
 */
public class StreamixShareActivity extends AppCompatActivity {

    public static final String EXTRA_MODE = "streamix_share_mode";
    public static final String MODE_SEND = "send";
    public static final String MODE_RECEIVE = "receive";
    public static final String EXTRA_DOWNLOAD_ID = "streamix_share_download_id";
    /** Set by StreamixShareLinkActivity when a normal camera / browser opened a Share link. */
    public static final String EXTRA_SHARE_LINK = "streamix_share_link";

    private static final int REQUEST_SCAN_QR = 8804;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private StreamixAccountApiClient api;
    private String deviceId = "";
    private String mode = MODE_RECEIVE;

    private TextView title;
    private TextView subtitle;
    private TextView codeView;
    private TextView statusView;
    private TextView metaView;
    private ImageView qrImage;
    private ProgressBar progressBar;
    private Button primaryButton;
    private Button secondaryButton;
    private EditText codeInput;

    private StreamixShareLan.Sender sender;
    private StreamixShareLan.Endpoint receiverEndpoint;
    private JSONObject resolvedShare;
    private String resolveToken = "";
    private String activeShareId = "";
    private String activePairingCode = "";
    private String receiverDownloadId = "";
    private long expectedBytes = -1L;
    private String expectedSha256 = "";
    private String expiresAt = "";
    private boolean destroyed;

    /*
     * A QR can contain a private IPv4 address that is valid on the sender but
     * not reachable from the receiver (multi-interface phones, hotspot + mobile,
     * VPNs, OEM routing). We automatically fall back to UDP LAN discovery once
     * before asking the user to retry.
     */
    private boolean receiverDiscoveryFallbackAttempted = false;

    // --- hotspot / transfer reliability state
    private static final int REQUEST_WIFI_PERMS = 8805;
    private StreamixShareNetwork.Hotspot hotspot;               // sender: our local-only hotspot
    private StreamixShareNetwork.Join hotspotJoin;               // receiver: join of the sender's hotspot
    private Network receiverNetwork;                             // receiver: Network the file sockets bind to
    private StreamixShareLan.ReceiveHandle receiveHandle;
    private File receiverPartFile;
    private String qrHotspotSsid = "";
    private String qrHotspotPass = "";
    private String qrHotspotSec = "";
    private File senderFile;
    private String senderHash = "";
    private String senderPairingToken = "";
    private String senderHotspotSsid = "";
    private String senderHotspotPass = "";
    private boolean senderHotspotMode;
    private boolean senderReady;
    private int transferRetries;
    private long lastSpecSaveMs;
    private Runnable pendingPermissionGranted;
    private Runnable pendingPermissionDenied;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mode = getIntent() != null ? safe(getIntent().getStringExtra(EXTRA_MODE)) : MODE_RECEIVE;
        if (!MODE_SEND.equals(mode)) mode = MODE_RECEIVE;
        String incomingLink = getIntent() != null ? safe(getIntent().getStringExtra(EXTRA_SHARE_LINK)) : "";
        if (!incomingLink.isEmpty()) mode = MODE_RECEIVE;

        if (!StreamixSession.isLoggedIn(this) || !StreamixSession.hasSelectedProfile(this)) {
            Toast.makeText(this, "Sign in and select a profile first.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        api = new StreamixAccountApiClient(this);
        deviceId = StreamixSession.getStableDeviceId(this);
        if (deviceId.isEmpty()) {
            Toast.makeText(this, "This Streamix installation has no device identity.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        setContentView(buildUi());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (MODE_SEND.equals(mode)) {
            beginSender();
        } else {
            setupReceiverIdle();
            if (!incomingLink.isEmpty()) acceptScannedPayload(incomingLink);
        }

        if (tvDevice) {
            View first = primaryButton.getVisibility() == View.VISIBLE ? primaryButton : secondaryButton;
            first.requestFocus();
        }
    }

    private static final String C_BG = "#07070A";
    private static final String C_CARD = "#101016";
    private static final String C_STROKE = "#1E1F27";
    private static final String C_LIME = "#D5EA32";
    private static final String C_MUTED = "#9A9AA3";

    private TextView codeHint;
    private ImageView heroIcon;
    private boolean tvDevice;

    private View buildUi() {
        tvDevice = isTvDevice();
        final boolean tv = tvDevice;
        final boolean send = MODE_SEND.equals(mode);
        Configuration cfg = getResources().getConfiguration();
        final int screenW = cfg.screenWidthDp > 0 ? cfg.screenWidthDp : 360;
        final int screenH = cfg.screenHeightDp > 0 ? cfg.screenHeightDp : 640;
        // TV and landscape phones: info on the left, QR / code on the right.
        final boolean wide = tv || screenW > screenH;

        try {
            getWindow().setStatusBarColor(Color.parseColor(C_BG));
            getWindow().setNavigationBarColor(Color.parseColor(C_BG));
        } catch (Throwable ignored) {}

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#0D0E13"), Color.parseColor(C_BG)});
        scroll.setBackground(bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(wide ? Gravity.CENTER : (Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        root.setPadding(dp(wide ? 32 : 20), dp(12) + statusBarHeight(), dp(wide ? 32 : 20), dp(24));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Content column: capped width so tablets and TVs stay tidy.
        int pageMaxDp = wide ? 900 : 520;
        int pageWidthDp = Math.min(screenW - (wide ? 64 : 40), pageMaxDp);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        root.addView(page, new LinearLayout.LayoutParams(dp(pageWidthDp), ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- Header: close, title, mode badge ----
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_share_close);
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        back.setPadding(dp(11), dp(11), dp(11), dp(11));
        back.setContentDescription("Close");
        back.setBackground(circleBg("#15161C"));
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        if (tv) attachFocusScale(back, 1.08f);
        top.addView(back, new LinearLayout.LayoutParams(dp(tv ? 48 : 44), dp(tv ? 48 : 44)));

        title = new TextView(this);
        title.setText(send ? "Share with Streamix" : "Receive from Streamix");
        title.setTextColor(Color.WHITE);
        title.setTextSize(tv ? 26f : 22f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.leftMargin = dp(14);
        top.addView(title, titleParams);

        TextView badge = new TextView(this);
        badge.setText(send ? "SEND" : "RECEIVE");
        badge.setTextColor(Color.parseColor(C_LIME));
        badge.setTextSize(11f);
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setLetterSpacing(0.08f);
        badge.setPadding(dp(12), dp(6), dp(12), dp(6));
        badge.setBackground(shape("#1A1F0A", 99, "#2E3612", 1));
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeParams.leftMargin = dp(10);
        top.addView(badge, badgeParams);

        // ---- Body containers ----
        final LinearLayout left;
        final LinearLayout right;
        final ViewGroup infoParent;
        final ViewGroup heroParent;
        if (wide) {
            LinearLayout body = new LinearLayout(this);
            body.setOrientation(LinearLayout.HORIZONTAL);
            body.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bodyLp.topMargin = dp(16);
            page.addView(body, bodyLp);

            left = new LinearLayout(this);
            left.setOrientation(LinearLayout.VERTICAL);
            left.setGravity(Gravity.CENTER_VERTICAL);
            body.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            right = new LinearLayout(this);
            right.setOrientation(LinearLayout.VERTICAL);
            right.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            rightLp.leftMargin = dp(32);
            body.addView(right, rightLp);

            infoParent = left;
            heroParent = right;
        } else {
            left = null;
            right = null;
            infoParent = page;
            heroParent = page;
        }

        subtitle = new TextView(this);
        subtitle.setTextColor(Color.parseColor(C_MUTED));
        subtitle.setTextSize(tv ? 15f : 14f);
        subtitle.setLineSpacing(0f, 1.15f);
        subtitle.setMaxLines(3);
        subtitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subParams.topMargin = dp(wide ? 0 : 16);
        infoParent.addView(subtitle, subParams);

        // ---- Hero: icon placeholder, QR, code, code input ----
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams heroLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        heroLp.topMargin = dp(wide ? 0 : 22);
        heroParent.addView(hero, heroLp);

        heroIcon = new ImageView(this);
        heroIcon.setImageResource(send ? R.drawable.ic_share_send : R.drawable.ic_share_receive);
        heroIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        heroIcon.setPadding(dp(26), dp(26), dp(26), dp(26));
        heroIcon.setBackground(ovalShape("#14170A", "#2A3010", 1));
        heroIcon.setContentDescription("Streamix Share");
        LinearLayout.LayoutParams heroIconLp = new LinearLayout.LayoutParams(dp(tv ? 112 : 100), dp(tv ? 112 : 100));
        heroIconLp.gravity = Gravity.CENTER_HORIZONTAL;
        heroIconLp.topMargin = dp(wide ? 0 : 6);
        hero.addView(heroIcon, heroIconLp);

        int qrDp = tv ? 260 : (wide ? 200 : Math.min(248, screenW - 72));
        qrImage = new ImageView(this);
        qrImage.setAdjustViewBounds(true);
        qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrImage.setBackground(shape("#FFFFFF", 24, null, 0));
        qrImage.setPadding(dp(14), dp(14), dp(14), dp(14));
        qrImage.setVisibility(View.GONE);
        qrImage.setContentDescription("Streamix Share QR code");
        LinearLayout.LayoutParams qrParams = new LinearLayout.LayoutParams(dp(qrDp), dp(qrDp));
        qrParams.gravity = Gravity.CENTER_HORIZONTAL;
        hero.addView(qrImage, qrParams);

        codeView = new TextView(this);
        codeView.setTextColor(Color.WHITE);
        codeView.setTextSize(tv ? 30f : 26f);
        codeView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        codeView.setGravity(Gravity.CENTER);
        codeView.setLetterSpacing(0.10f);
        codeView.setPadding(dp(22), dp(12), dp(22), dp(12));
        codeView.setBackground(focusShape(C_CARD, 16, C_STROKE));
        codeView.setClickable(true);
        codeView.setFocusable(true);
        codeView.setContentDescription("Share code. Tap to copy.");
        codeView.setVisibility(View.GONE);
        codeView.setOnClickListener(v -> copyShareCode());
        if (tv) attachFocusScale(codeView, 1.04f);
        LinearLayout.LayoutParams codeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        codeParams.gravity = Gravity.CENTER_HORIZONTAL;
        codeParams.topMargin = dp(18);
        hero.addView(codeView, codeParams);

        codeHint = new TextView(this);
        codeHint.setText("Tap the code to copy it");
        codeHint.setTextColor(Color.parseColor("#6E6E78"));
        codeHint.setTextSize(12f);
        codeHint.setGravity(Gravity.CENTER);
        codeHint.setVisibility(View.GONE);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = dp(8);
        hero.addView(codeHint, hintParams);

        codeInput = new EditText(this);
        codeInput.setHint("0000  0000");
        codeInput.setHintTextColor(Color.parseColor("#4A4A53"));
        codeInput.setTextColor(Color.WHITE);
        codeInput.setTextSize(tv ? 28f : 26f);
        codeInput.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        codeInput.setLetterSpacing(0.12f);
        codeInput.setGravity(Gravity.CENTER);
        codeInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        codeInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        codeInput.setSingleLine(true);
        codeInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        codeInput.setBackground(inputBg());
        codeInput.setPadding(dp(16), dp(10), dp(16), dp(10));
        codeInput.setContentDescription("8-digit share code");
        codeInput.setVisibility(View.GONE);
        codeInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                primaryButton.performClick();
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(tv ? 68 : 64));
        inputParams.topMargin = dp(20);
        hero.addView(codeInput, inputParams);

        // ---- Info card, progress, status, buttons ----
        metaView = new TextView(this);
        metaView.setTextColor(Color.parseColor(C_MUTED));
        metaView.setTextSize(14f);
        metaView.setLineSpacing(0f, 1.25f);
        metaView.setVisibility(View.GONE);
        metaView.setBackground(shape(C_CARD, 18, C_STROKE, 1));
        metaView.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaParams.topMargin = dp(wide ? 16 : 22);
        infoParent.addView(metaView, metaParams);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(1000);
        progressBar.setProgress(0);
        progressBar.setProgressDrawable(progressDrawable());
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        progressParams.topMargin = dp(20);
        infoParent.addView(progressBar, progressParams);

        statusView = new TextView(this);
        statusView.setTextColor(Color.parseColor("#D9D9DE"));
        statusView.setTextSize(13f);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(dp(14), dp(8), dp(16), dp(8));
        statusView.setCompoundDrawablePadding(dp(8));
        statusView.setBackground(shape("#13141A", 99, C_STROKE, 1));
        applyStatusTone(false);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusParams.gravity = Gravity.CENTER_HORIZONTAL;
        statusParams.topMargin = dp(18);
        infoParent.addView(statusView, statusParams);

        primaryButton = new Button(this);
        primaryButton.setAllCaps(false);
        primaryButton.setTextColor(Color.parseColor("#101012"));
        primaryButton.setTextSize(tv ? 16f : 15f);
        primaryButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        primaryButton.setStateListAnimator(null);
        primaryButton.setElevation(0f);
        primaryButton.setBackground(buttonBg(true));
        if (tv) attachFocusScale(primaryButton, 1.03f);
        LinearLayout.LayoutParams primaryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(tv ? 56 : 54));
        primaryParams.topMargin = dp(22);
        infoParent.addView(primaryButton, primaryParams);

        secondaryButton = new Button(this);
        secondaryButton.setAllCaps(false);
        secondaryButton.setTextColor(Color.WHITE);
        secondaryButton.setTextSize(tv ? 15f : 14f);
        secondaryButton.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        secondaryButton.setStateListAnimator(null);
        secondaryButton.setElevation(0f);
        secondaryButton.setBackground(buttonBg(false));
        if (tv) attachFocusScale(secondaryButton, 1.03f);
        LinearLayout.LayoutParams secondaryParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(tv ? 54 : 50));
        secondaryParams.topMargin = dp(10);
        infoParent.addView(secondaryButton, secondaryParams);

        return scroll;
    }

    // ---------- Design helpers ----------

    private GradientDrawable shape(String color, int radiusDp, String stroke, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(color));
        d.setCornerRadius(dp(radiusDp));
        if (stroke != null) d.setStroke(dp(strokeDp), Color.parseColor(stroke));
        return d;
    }

    private GradientDrawable ovalShape(String color, String stroke, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Color.parseColor(color));
        if (stroke != null) d.setStroke(dp(strokeDp), Color.parseColor(stroke));
        return d;
    }

    private StateListDrawable circleBg(String color) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, ovalShape("#22242C", C_LIME, 2));
        s.addState(new int[]{android.R.attr.state_pressed}, ovalShape("#22242C", null, 0));
        s.addState(new int[]{}, ovalShape(color, null, 0));
        return s;
    }

    // Rounded surface that shows a lime ring on focus (TV / keyboard).
    private StateListDrawable focusShape(String color, int radiusDp, String stroke) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, shape(color, radiusDp, C_LIME, 2));
        s.addState(new int[]{android.R.attr.state_pressed}, shape("#17181F", radiusDp, stroke, 1));
        s.addState(new int[]{}, shape(color, radiusDp, stroke, 1));
        return s;
    }

    private StateListDrawable inputBg() {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, shape("#13141A", 18, C_LIME, 2));
        s.addState(new int[]{}, shape("#13141A", 18, "#262832", 1));
        return s;
    }

    private StateListDrawable buttonBg(boolean primary) {
        GradientDrawable disabled = primary
                ? shape(C_LIME, 16, null, 0) : shape("#15161C", 16, "#262832", 1);
        disabled.setAlpha(100);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        if (primary) {
            s.addState(new int[]{android.R.attr.state_focused}, shape(C_LIME, 16, "#FFFFFF", 2));
            s.addState(new int[]{android.R.attr.state_pressed}, shape("#C2D62A", 16, null, 0));
            s.addState(new int[]{}, shape(C_LIME, 16, null, 0));
        } else {
            s.addState(new int[]{android.R.attr.state_focused}, shape("#1B1C23", 16, C_LIME, 2));
            s.addState(new int[]{android.R.attr.state_pressed}, shape("#1E2028", 16, "#262832", 1));
            s.addState(new int[]{}, shape("#15161C", 16, "#262832", 1));
        }
        return s;
    }

    private LayerDrawable progressDrawable() {
        GradientDrawable track = shape("#1E1F27", 99, null, 0);
        GradientDrawable fill = shape(C_LIME, 99, null, 0);
        ClipDrawable clip = new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(new android.graphics.drawable.Drawable[]{track, clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        return layers;
    }

    // Small colored dot in the status pill: lime normally, red on errors.
    private void applyStatusTone(boolean error) {
        if (statusView == null) return;
        GradientDrawable dot = ovalShape(error ? "#FF8D8D" : C_LIME, null, 0);
        dot.setSize(dp(8), dp(8));
        statusView.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
        statusView.setTextColor(Color.parseColor(error ? "#FFB4B4" : "#D9D9DE"));
    }

    // First line of the info card is the headline; the rest is muted detail.
    private void setMeta(String text) {
        String[] lines = safe(text).split("\n");
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int i = 0; i < lines.length; i++) {
            int start = sb.length();
            sb.append(lines[i]);
            int end = sb.length();
            if (i == 0) {
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(Color.WHITE), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new AbsoluteSizeSpan(17, true), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                sb.setSpan(new ForegroundColorSpan(Color.parseColor(C_MUTED)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (i < lines.length - 1) sb.append("\n");
        }
        metaView.setText(sb);
    }

    private void copyShareCode() {
        if (activePairingCode.isEmpty()) return;
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Streamix Share code", activePairingCode));
                Toast.makeText(this, "Code copied", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {}
    }

    private void attachFocusScale(final View view, final float scale) {
        view.setOnFocusChangeListener((v, hasFocus) ->
                v.animate().scaleX(hasFocus ? scale : 1f).scaleY(hasFocus ? scale : 1f).setDuration(120).start());
    }

    private boolean isTvDevice() {
        try {
            UiModeManager um = (UiModeManager) getSystemService(Context.UI_MODE_SERVICE);
            return um != null && um.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    private void beginSender() {
        String downloadId = getIntent() != null ? safe(getIntent().getStringExtra(EXTRA_DOWNLOAD_ID)) : "";
        final StreamixDownloadSpec spec = StreamixDownloadStore.get(this, downloadId);
        if (spec == null || !StreamixDownloadStore.hasUsableLocalFile(spec)
                || !"completed".equalsIgnoreCase(safe(spec.status))) {
            showFatal("This download is not ready to share.");
            return;
        }

        final File file = new File(spec.localPath);
        subtitle.setText(spec.showTitle != null && !spec.showTitle.trim().isEmpty()
                ? spec.showTitle : spec.title);
        statusView.setText("Checking file integrity…");
        primaryButton.setVisibility(View.GONE);
        secondaryButton.setText("Cancel");
        secondaryButton.setOnClickListener(v -> cancelSenderAndFinish());

        worker.execute(new Runnable() {
            @Override public void run() {
                try {
                    final String hash = StreamixShareLan.sha256(file);
                    runOnUiThread(() -> createBackendShare(spec, file, hash));
                } catch (final Exception error) {
                    runOnUiThread(() -> showFatal(error.getMessage()));
                }
            }
        });
    }

    private void createBackendShare(final StreamixDownloadSpec spec, final File file, final String hash) {
        createBackendShare(spec, file, hash, false);
    }

    private void createBackendShare(
            final StreamixDownloadSpec spec,
            final File file,
            final String hash,
            final boolean alreadyClaimed
    ) {
        if (destroyed) return;
        statusView.setText(alreadyClaimed ? "Creating secure share…" : "Creating secure share…");

        api.createDownloadShare(spec.downloadId, deviceId, file.length(), hash,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject result) {
                        JSONObject share = result != null ? result.optJSONObject("share") : null;
                        if (share == null) { showFatal("Invalid share response."); return; }
                        activeShareId = share.optString("id", "");
                        activePairingCode = share.optString("pairing_code", "");
                        String pairingToken = share.optString("pairing_token", "");
                        expiresAt = share.optString("expires_at", "");
                        if (activeShareId.isEmpty() || activePairingCode.length() != 8 || pairingToken.length() != 64) {
                            showFatal("Share session is incomplete.");
                            return;
                        }
                        senderFile = file;
                        senderHash = hash;
                        senderPairingToken = pairingToken;
                        launchSender();
                    }

                    @Override public void onError(String error) {
                        if (!alreadyClaimed && safe(error).startsWith("SHARE_DEVICE_MISMATCH")) {
                            claimLegacyLocalCopyAndRetry(spec, file, hash);
                            return;
                        }
                        showFatal(friendlyShareError(error));
                    }
                });
    }

    // ===================================================================
    //  Sender transport: same Wi-Fi if there is one, otherwise our own hotspot
    // ===================================================================

    private void launchSender() {
        if (destroyed) return;
        if (!senderHotspotMode && StreamixShareLan.hasLan()) {
            startLanSender("", "", "", "");
        } else {
            startHotspotSender();
        }
    }

    private void startHotspotSender() {
        senderHotspotMode = true;
        if (sender != null) { sender.close(); sender = null; }
        senderReady = false;
        ensureWifiPermissions(new Runnable() {
            @Override public void run() { beginHotspot(); }
        }, new Runnable() {
            @Override public void run() {
                onSenderTransportUnavailable("Allow \"Nearby devices\" (or Location) so Streamix can create a hotspot.");
            }
        });
    }

    private void beginHotspot() {
        if (destroyed) return;
        if (!StreamixShareNetwork.locationToggleOk(this)) {
            try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); } catch (Throwable ignored) {}
            onSenderTransportUnavailable("Turn Location on (Android needs it to create a hotspot), then tap Try again.");
            return;
        }
        statusView.setText("Starting Streamix hotspot…");
        progressBar.setVisibility(View.GONE);
        if (hotspot != null) hotspot.close();
        hotspot = StreamixShareNetwork.startHotspot(this, new StreamixShareNetwork.HotspotListener() {
            @Override public void onStarted(String ssid, String passphrase, String security, String hostIp) {
                if (destroyed) return;
                senderHotspotSsid = ssid;
                senderHotspotPass = passphrase;
                startLanSender(ssid, passphrase, security, hostIp);
            }
            @Override public void onFailed(String message) {
                if (destroyed) return;
                hotspot = null;
                onSenderTransportUnavailable(message);
            }
        });
    }

    private void onSenderTransportUnavailable(String message) {
        senderHotspotMode = false;
        if (StreamixShareLan.hasLan()) {
            statusView.setText(message + "\nUsing your current Wi-Fi instead.");
            startLanSender("", "", "", "");
            return;
        }
        showSenderRetry(message);
    }

    private void showSenderRetry(String message) {
        statusView.setText(message);
        applyStatusTone(true);
        progressBar.setVisibility(View.GONE);
        primaryButton.setVisibility(View.VISIBLE);
        primaryButton.setEnabled(true);
        primaryButton.setText("Try again");
        primaryButton.setOnClickListener(v -> {
            applyStatusTone(false);
            primaryButton.setVisibility(View.GONE);
            senderHotspotMode = false;
            launchSender();
        });
    }

    private void startLanSender(String ssid, String pass, String sec, String hostIp) {
        if (destroyed) return;
        if (sender != null) sender.close();
        senderReady = false;
        sender = StreamixShareLan.startSender(senderFile, activeShareId, activePairingCode,
                senderPairingToken, senderHash, ssid, pass, sec, hostIp,
                new StreamixShareLan.SenderListener() {
                    @Override public void onReady(StreamixShareLan.Sender s, String qrPayload) {
                        senderReady = true;
                        showSenderReady(qrPayload, senderFile.length());
                    }
                    @Override public void onReceiverConnected() {
                        resetSpeed();
                        statusView.setText("Receiver connected • sending…");
                        applyStatusTone(false);
                        progressBar.setVisibility(View.VISIBLE);
                    }
                    @Override public void onProgress(long sent, long total) {
                        updateProgress(sent, total, "Sending");
                    }
                    @Override public void onCompleted() {
                        // Only fires after the receiver verified size + SHA-256.
                        statusView.setText("Sent and verified ✓");
                        applyStatusTone(false);
                        progressBar.setVisibility(View.VISIBLE);
                        progressBar.setProgress(1000);
                        releaseSenderNetwork();
                        StreamixShareService.stop(StreamixShareActivity.this);
                        primaryButton.setVisibility(View.VISIBLE);
                        primaryButton.setEnabled(true);
                        primaryButton.setText("Done");
                        primaryButton.setOnClickListener(v -> finish());
                        secondaryButton.setVisibility(View.GONE);
                    }
                    @Override public void onError(String message) {
                        String clean = message != null && !message.trim().isEmpty()
                                ? message.trim() : "LAN transfer failed.";
                        if (!senderReady) {
                            showSenderRetry(clean);          // could not even start listening
                        } else {
                            statusView.setText(clean + "\nWaiting for the receiver to retry…");
                        }
                    }
                });
    }

    private void releaseSenderNetwork() {
        if (hotspot != null) { hotspot.close(); hotspot = null; }
    }

    // ===================================================================
    //  Runtime permissions (Nearby devices on Android 13+, Location before)
    // ===================================================================

    private void ensureWifiPermissions(Runnable granted, Runnable denied) {
        String[] missing = StreamixShareNetwork.missingPermissions(this);
        if (missing.length == 0) { granted.run(); return; }
        pendingPermissionGranted = granted;
        pendingPermissionDenied = denied;
        ActivityCompat.requestPermissions(this, missing, REQUEST_WIFI_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_WIFI_PERMS) return;
        Runnable granted = pendingPermissionGranted;
        Runnable denied = pendingPermissionDenied;
        pendingPermissionGranted = null;
        pendingPermissionDenied = null;
        boolean ok = grantResults != null && grantResults.length > 0;
        if (grantResults != null) {
            for (int r : grantResults) if (r != PackageManager.PERMISSION_GRANTED) ok = false;
        }
        if (ok && granted != null) granted.run();
        else if (denied != null) denied.run();
    }

    // ===================================================================
    //  Receiver: join the sender's hotspot (only when the QR carried one)
    // ===================================================================

    private void joinSenderHotspot(final JSONObject download) {
        ensureWifiPermissions(new Runnable() {
            @Override public void run() { doJoinHotspot(download); }
        }, new Runnable() {
            @Override public void run() {
                showReceiverRetry(download, "Allow \"Nearby devices\" (or Location) so Streamix can join the sender's hotspot.");
            }
        });
    }

    private void doJoinHotspot(final JSONObject download) {
        if (destroyed) return;
        if (!StreamixShareNetwork.locationToggleOk(this)) {
            try { startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); } catch (Throwable ignored) {}
            showReceiverRetry(download, "Turn Location on (Android needs it to find the hotspot), then tap Retry.");
            return;
        }
        if (!StreamixShareNetwork.isWifiEnabled(this)) {
            try {
                startActivity(new Intent(Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_WIFI : Settings.ACTION_WIFI_SETTINGS));
            } catch (Throwable ignored) {}
            showReceiverRetry(download, "Turn Wi-Fi on, then tap Retry connection.");
            return;
        }
        setReceiverBusy("Joining the sender's hotspot… tap Connect if Android asks.");
        if (hotspotJoin != null) hotspotJoin.close();
        hotspotJoin = StreamixShareNetwork.joinHotspot(this, qrHotspotSsid, qrHotspotPass, qrHotspotSec,
                new StreamixShareNetwork.JoinListener() {
                    @Override public void onJoined(Network network, String gatewayIp) {
                        if (destroyed) return;
                        receiverNetwork = network;
                        if (receiverEndpoint == null) {
                            showReceiverRetry(download, "The sender's details were lost. Scan the QR code again.");
                            return;
                        }
                        if (gatewayIp != null && !gatewayIp.isEmpty()) receiverEndpoint.host = gatewayIp;
                        receiverEndpoint.shareId = activeShareId;
                        startFileReceive(download, receiverEndpoint);
                    }
                    @Override public void onFailed(String message) {
                        if (destroyed) return;
                        hotspotJoin = null;
                        showReceiverRetry(download, message
                                + "\n\nStill failing? Open Wi-Fi settings, join \"" + qrHotspotSsid + "\""
                                + (qrHotspotPass.isEmpty() ? "" : " (password: " + qrHotspotPass + ")")
                                + ", then tap Retry connection.");
                    }
                }, 60000L);
    }

    /** Leave the sender's hotspot; Android reconnects the previous Wi-Fi by itself. */
    private void leaveHotspot() {
        if (hotspotJoin != null) { hotspotJoin.close(); hotspotJoin = null; }
        receiverNetwork = null;
    }

    private boolean isApplicationError(String raw) {
        String v = safe(raw);
        return v.startsWith("SHARE_") || v.startsWith("KIDS_") || v.startsWith("PROFILE_");
    }

    private void claimLegacyLocalCopyAndRetry(
            final StreamixDownloadSpec spec,
            final File file,
            final String hash
    ) {
        if (destroyed) return;

        final String oldDownloadId = safe(spec.downloadId);
        if (oldDownloadId.isEmpty()) {
            showFatal("This download could not be prepared for sharing.");
            return;
        }

        statusView.setText("Preparing this download for sharing…");

        api.claimLocalDownloadCopy(
                oldDownloadId,
                deviceId,
                StreamixSession.getDeviceName(),
                file.length(),
                hash,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject result) {
                        JSONObject download = result != null ? result.optJSONObject("download") : null;
                        if (download == null) {
                            showFatal("Streamix could not prepare this download for sharing.");
                            return;
                        }

                        String newDownloadId = safe(download.optString("id", ""));
                        if (newDownloadId.isEmpty()) {
                            showFatal("Streamix returned an invalid download record.");
                            return;
                        }

                        // Preserve the existing physical file and local playback metadata,
                        // but adopt the backend's current-installation identity and canonical
                        // safe metadata before retrying Share Create.
                        spec.downloadId = newDownloadId;
                        spec.profileId = download.optInt("profile_id", spec.profileId);
                        spec.deviceId = safe(download.optString("device_id", deviceId));
                        spec.deviceName = safe(download.optString("device_name", spec.deviceName));
                        spec.mediaType = safeOr(download.optString("media_type", ""), spec.mediaType);
                        spec.tmdbId = download.optInt("tmdb_id", spec.tmdbId);
                        spec.title = safeOr(download.optString("title", ""), spec.title);
                        spec.showTitle = safeOr(download.optString("show_title", ""), spec.showTitle);
                        spec.episodeTitle = safeOr(download.optString("episode_title", ""), spec.episodeTitle);
                        spec.seasonNumber = download.optInt("season_number", spec.seasonNumber);
                        spec.episodeNumber = download.optInt("episode_number", spec.episodeNumber);
                        spec.episodeTmdbId = download.optInt("episode_tmdb_id", spec.episodeTmdbId);
                        spec.posterUrl = safeOr(download.optString("poster_url", ""), spec.posterUrl);
                        spec.backdropUrl = safeOr(download.optString("backdrop_url", ""), spec.backdropUrl);
                        spec.stillUrl = safeOr(download.optString("still_url", ""), spec.stillUrl);
                        spec.quality = safeOr(download.optString("quality", ""), spec.quality);
                        spec.fileSize = download.optLong("file_size", file.length());
                        spec.mimeType = safeOr(download.optString("mime_type", ""), spec.mimeType);
                        spec.container = safeOr(download.optString("container", ""), spec.container);
                        spec.sha256 = safeOr(download.optString("sha256", ""), hash);
                        spec.sourceStrategy = safeOr(
                                download.optString("source_strategy", ""),
                                StreamixDownloadSpec.SOURCE_STRATEGY_LOCAL_COPY
                        );
                        spec.status = safeOr(download.optString("status", ""), "completed");
                        spec.downloadedBytes = Math.max(file.length(), spec.downloadedBytes);
                        spec.lastError = "";

                        boolean persisted = StreamixDownloadStore.replaceDownloadId(
                                StreamixShareActivity.this,
                                oldDownloadId,
                                spec
                        );

                        if (!persisted) {
                            showFatal("Streamix could not save the updated download identity.");
                            return;
                        }

                        // Required backend contract: persist the returned download.id FIRST,
                        // then retry Share Create once with the new authoritative UUID.
                        createBackendShare(spec, file, hash, true);
                    }

                    @Override public void onError(String error) {
                        showFatal(friendlyClaimError(error));
                    }
                }
        );
    }

    private void showSenderReady(String qrPayload, long fileBytes) {
        try {
            qrImage.setImageBitmap(createQr(qrPayload, 720));
            qrImage.setVisibility(View.VISIBLE);
        } catch (Exception error) {
            qrImage.setVisibility(View.GONE);
        }
        heroIcon.setVisibility(qrImage.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        codeView.setText(formatCode(activePairingCode));
        codeView.setVisibility(View.VISIBLE);
        codeHint.setVisibility(View.VISIBLE);
        String where = senderHotspotMode
                ? "Streamix hotspot • " + senderHotspotSsid + "\nPassword: " + senderHotspotPass
                    + "\nOn the other device choose Receive, then scan this QR"
                : "Same Wi-Fi / hotspot";
        setMeta(where + "\n" + formatBytes(fileBytes)
                + (expiresAt.isEmpty() ? "" : "\nExpires: " + expiresAt));
        metaView.setVisibility(View.VISIBLE);
        statusView.setText("Waiting for another Streamix device…");
        applyStatusTone(false);

        if (!senderHotspotMode && !tvDevice && StreamixShareNetwork.isHotspotSupported(this)) {
            primaryButton.setVisibility(View.VISIBLE);
            primaryButton.setEnabled(true);
            primaryButton.setText("No shared Wi-Fi? Create hotspot");
            primaryButton.setOnClickListener(v -> {
                primaryButton.setVisibility(View.GONE);
                startHotspotSender();
            });
        } else if (senderHotspotMode && !senderHotspotPass.isEmpty()) {
            // Android picks the hotspot name and password itself; make the manual fallback painless.
            primaryButton.setVisibility(View.VISIBLE);
            primaryButton.setEnabled(true);
            primaryButton.setText("Copy Wi-Fi password");
            primaryButton.setOnClickListener(v -> {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Streamix hotspot password", senderHotspotPass));
                    Toast.makeText(this, "Password copied", Toast.LENGTH_SHORT).show();
                }
            });
        } else {
            primaryButton.setVisibility(View.GONE);
        }
        StreamixShareService.start(this, "Sharing over the local network");
    }

    private void setupReceiverIdle() {
        subtitle.setText("Scan the sender's Streamix Share QR code or enter the 8-digit code.");
        heroIcon.setVisibility(View.VISIBLE);
        codeInput.setVisibility(View.VISIBLE);
        primaryButton.setText("Continue with code");
        primaryButton.setOnClickListener(v -> {
            String code = safe(codeInput.getText() != null ? codeInput.getText().toString() : "").replace(" ", "");
            if (!code.matches("\\d{8}")) {
                Toast.makeText(this, "Enter the full 8-digit code.", Toast.LENGTH_SHORT).show();
                return;
            }
            receiverEndpoint = null;
            qrHotspotSsid = "";
            qrHotspotPass = "";
            qrHotspotSec = "";
            leaveHotspot();
            resolveShare(code, "");
        });
        secondaryButton.setText("Scan QR code");
        secondaryButton.setOnClickListener(v -> {
            Intent intent = new Intent(this, PairTvActivity.class);
            intent.putExtra(PairTvActivity.EXTRA_MODE, PairTvActivity.MODE_STREAMIX_SHARE);
            startActivityForResult(intent, REQUEST_SCAN_QR);
        });
        statusView.setText("Ready to receive");
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_SCAN_QR || resultCode != Activity.RESULT_OK || data == null) return;
        acceptScannedPayload(safe(data.getStringExtra(PairTvActivity.EXTRA_SHARE_QR_PAYLOAD)));
    }

    /** Shared by the in-app QR scanner and links opened from the phone's camera / browser. */
    private void acceptScannedPayload(String raw) {
        StreamixShareLan.Endpoint endpoint = StreamixShareLan.parseQrPayload(raw);
        if (endpoint == null) {
            Toast.makeText(this, "Invalid Streamix Share QR code.", Toast.LENGTH_LONG).show();
            return;
        }
        receiverEndpoint = endpoint;
        qrHotspotSsid = endpoint.hotspotSsid;
        qrHotspotPass = endpoint.hotspotPass;
        qrHotspotSec = endpoint.hotspotSec;
        leaveHotspot();
        resolveShare(endpoint.pairingCode, endpoint.pairingToken);
    }

    private void resolveShare(final String code, final String pairingToken) {
        setReceiverBusy("Checking share…");
        activePairingCode = code;
        receiverDiscoveryFallbackAttempted = false;
        api.resolveDownloadShare(code, pairingToken, deviceId, StreamixSession.getDeviceName(),
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject result) {
                        resolvedShare = result != null ? result.optJSONObject("share") : null;
                        resolveToken = result != null ? result.optString("resolve_token", "") : "";
                        if (resolvedShare == null || resolveToken.length() != 64) {
                            resetReceiver("Invalid share preview.");
                            return;
                        }
                        activeShareId = resolvedShare.optString("id", "");
                        expectedBytes = resolvedShare.optLong("file_size", -1L);
                        expectedSha256 = resolvedShare.optString("sha256", "");
                        expiresAt = resolvedShare.optString("expires_at", "");
                        showPreview();
                    }
                    @Override public void onError(String error) { resetReceiver(friendlyShareError(error)); }
                });
    }

    private void showPreview() {
        String mediaType = resolvedShare.optString("media_type", "movie");
        String display = resolvedShare.optString("title", "Shared title");
        if ("tv".equalsIgnoreCase(mediaType)) {
            display += "\nS" + resolvedShare.optInt("season_number", 0)
                    + " E" + resolvedShare.optInt("episode_number", 0)
                    + " • " + resolvedShare.optString("episode_title", "Episode");
        }
        display += "\n" + resolvedShare.optString("quality", "Video")
                + " • " + formatBytes(expectedBytes);
        setMeta(display);
        metaView.setVisibility(View.VISIBLE);
        heroIcon.setVisibility(View.GONE);
        statusView.setText("Ready to receive from sender");
        codeInput.setVisibility(View.GONE);
        primaryButton.setVisibility(View.VISIBLE);
        primaryButton.setEnabled(true);
        primaryButton.setText("Accept and receive");
        primaryButton.setOnClickListener(v -> acceptShare());
        secondaryButton.setText("Cancel");
        secondaryButton.setOnClickListener(v -> finish());
    }

    private void acceptShare() {
        if (activeShareId.isEmpty() || resolveToken.isEmpty()) return;
        setReceiverBusy("Accepting share…");
        api.acceptDownloadShare(activeShareId, deviceId, StreamixSession.getDeviceName(), resolveToken,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject result) {
                        JSONObject download = result != null ? result.optJSONObject("download") : null;
                        if (download == null) { resetReceiver("Receiver download was not created."); return; }
                        receiverDownloadId = download.optString("id", "");
                        expectedBytes = download.optLong("file_size", expectedBytes);
                        expectedSha256 = download.optString("sha256", expectedSha256);
                        saveReceiverSpec(download, "prepared", "");
                        api.markDownloadShareTransferring(activeShareId, deviceId,
                                new StreamixAccountApiClient.Callback<JSONObject>() {
                                    @Override public void onSuccess(JSONObject ignored) { acquireLanEndpointAndReceive(download); }
                                    @Override public void onError(String error) { resetReceiver(friendlyShareError(error)); }
                                });
                    }
                    @Override public void onError(String error) { resetReceiver(friendlyShareError(error)); }
                });
    }

    private void acquireLanEndpointAndReceive(final JSONObject download) {
        if (!qrHotspotSsid.isEmpty() && receiverNetwork == null) {
            joinSenderHotspot(download);
            return;
        }

        if (
                receiverEndpoint != null
                        && !receiverEndpoint.host.isEmpty()
                        && receiverEndpoint.port > 0
        ) {
            receiverEndpoint.shareId = activeShareId;
            startFileReceive(
                    download,
                    receiverEndpoint
            );
            return;
        }

        statusView.setText(
                receiverDiscoveryFallbackAttempted
                        ? "Finding another route to the sender…"
                        : "Finding sender on local network…"
        );

        StreamixShareLan.discover(
                this,
                activeShareId,
                activePairingCode,
                new StreamixShareLan.DiscoveryListener() {
                    @Override
                    public void onFound(
                            StreamixShareLan.Endpoint endpoint
                    ) {
                        receiverEndpoint = endpoint;

                        startFileReceive(
                                download,
                                endpoint
                        );
                    }

                    @Override
                    public void onError(
                            String message
                    ) {
                        showReceiverRetry(
                                download,
                                message != null
                                        && !message.trim().isEmpty()
                                        ? message.trim()
                                        : "Sender not found on this local network."
                        );
                    }
                }
        );
    }


    private void startFileReceive(JSONObject download, StreamixShareLan.Endpoint endpoint) {
        final StreamixDownloadSpec spec = saveReceiverSpec(download, "downloading", "");
        if (spec == null) { failShare("unknown", "Unable to prepare local download record."); return; }

        File directory = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (directory == null) directory = new File(getFilesDir(), "Movies");
        directory = new File(directory, "Streamix");
        if (!directory.exists()) directory.mkdirs();

        String extension = safe(download.optString("container", "mp4")).replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.US);
        if (extension.isEmpty()) extension = "mp4";
        String base = sanitizeFileName(download.optString("title", "streamix"));
        String fileName = base + "_" + receiverDownloadId.substring(0, Math.min(8, receiverDownloadId.length())) + "." + extension;
        final File finalFile = new File(directory, fileName);
        final File partFile = new File(directory, fileName + ".part");

        if (directory.getUsableSpace() > 0 && expectedBytes > directory.getUsableSpace()) {
            failShare("storage_full", "Not enough storage for this file.");
            return;
        }

        spec.fileName = fileName;
        spec.localPath = finalFile.getAbsolutePath();
        spec.fileSize = expectedBytes;
        spec.sha256 = expectedSha256;
        StreamixDownloadStore.save(this, spec);

        progressBar.setVisibility(View.VISIBLE);
        statusView.setText("Receiving over local network…");

        StreamixShareService.start(this, "Receiving over the local network");
        resetSpeed();
        receiverPartFile = partFile;
        receiveHandle = StreamixShareLan.receive(endpoint, partFile, expectedBytes, expectedSha256,
                receiverNetwork != null ? receiverNetwork : StreamixShareNetwork.findWifiNetwork(this),
                new StreamixShareLan.ReceiveListener() {
                    @Override public void onProgress(long received, long total) {
                        transferRetries = 0;
                        spec.downloadedBytes = received;
                        spec.status = "downloading";
                        long now = SystemClock.uptimeMillis();
                        if (now - lastSpecSaveMs > 1500L) {      // not once per 1 MiB on the UI thread
                            lastSpecSaveMs = now;
                            StreamixDownloadStore.save(StreamixShareActivity.this, spec);
                        }
                        updateProgress(received, total, "Receiving");
                    }

                    @Override public void onCompleted(File file, long bytes, String sha256) {
                        leaveHotspot();                          // the file is local; get the internet back
                        StreamixShareService.stop(StreamixShareActivity.this);
                        if (finalFile.exists()) finalFile.delete();
                        if (!file.renameTo(finalFile)) {
                            failShare("unknown", "Unable to finalize received file.");
                            return;
                        }
                        spec.localPath = finalFile.getAbsolutePath();
                        spec.downloadedBytes = bytes;
                        spec.sha256 = sha256;
                        spec.status = "downloading";
                        StreamixDownloadStore.save(StreamixShareActivity.this, spec);
                        completeBackend(spec, bytes, sha256);
                    }

                    @Override
                    public void onError(
                            String message
                    ) {
                        String clean =
                                message != null
                                        && !message.trim().isEmpty()
                                        ? message.trim()
                                        : "Local transfer failed.";

                        /*
                         * A transport failure is not a failed entitlement/share.
                         * Keep the accepted backend session alive and retry LAN
                         * discovery instead of forcing a brand-new Share session.
                         */
                        spec.status = "prepared";
                        spec.lastError = "";
                        spec.downloadedBytes = 0L;

                        StreamixDownloadStore.save(
                                StreamixShareActivity.this,
                                spec
                        );

                        if (!qrHotspotSsid.isEmpty()
                                && receiverNetwork != null
                                && shouldRetryViaDiscovery(clean)
                                && transferRetries < 3) {
                            transferRetries++;
                            progressBar.setVisibility(View.GONE);
                            statusView.setText("Connection interrupted. Resuming…");
                            mainHandler.postDelayed(new Runnable() {
                                @Override public void run() {
                                    if (!destroyed) acquireLanEndpointAndReceive(download);
                                }
                            }, 1500L);
                            return;
                        }

                        if (
                                qrHotspotSsid.isEmpty()
                                        && !receiverDiscoveryFallbackAttempted
                                        && shouldRetryViaDiscovery(
                                        clean
                                )
                        ) {
                            receiverDiscoveryFallbackAttempted = true;
                            receiverEndpoint = null;

                            progressBar.setVisibility(
                                    View.GONE
                            );

                            statusView.setText(
                                    "Direct connection failed. Finding the sender on the local network…"
                            );

                            acquireLanEndpointAndReceive(
                                    download
                            );
                            return;
                        }

                        showReceiverRetry(
                                download,
                                clean
                        );
                    }
                });
    }

    private boolean shouldRetryViaDiscovery(
            String message
    ) {
        String value =
                safe(
                        message
                )
                        .toLowerCase(
                                Locale.US
                        );

        if (value.isEmpty()) {
            return true;
        }

        if (
                value.contains(
                        "older streamix share transport"
                )
                        || value.contains(
                        "metadata does not match"
                )
                        || value.contains(
                        "invalid share"
                )
                        || value.contains(
                        "not enough storage"
                )
        ) {
            return false;
        }

        return value.contains(
                "could not reach"
        )
                || value.contains(
                "local network"
        )
                || value.contains(
                "interrupted"
        )
                || value.contains(
                "corrupted"
        )
                || value.contains(
                "sender not found"
        )
                || value.contains(
                "connection"
        )
                || value.contains(
                "timeout"
        )
                || value.contains(
                "timed out"
        );
    }


    private void showReceiverRetry(
            final JSONObject download,
            String message
    ) {
        if (destroyed) {
            return;
        }

        String clean =
                safe(
                        message
                );

        if (clean.isEmpty()) {
            clean =
                    "Unable to reach the sender. Keep both devices on the same Wi-Fi or hotspot.";
        }

        final String finalMessage =
                clean;

        progressBar.setVisibility(
                View.GONE
        );

        StreamixShareService.stop(this);

        statusView.setText(
                finalMessage
        );

        applyStatusTone(
                true
        );

        primaryButton.setVisibility(
                View.VISIBLE
        );

        primaryButton.setEnabled(
                true
        );

        primaryButton.setText(
                "Retry connection"
        );

        primaryButton.setOnClickListener(
                v -> {
                    if (qrHotspotSsid.isEmpty()) {
                        receiverEndpoint = null;
                    } else {
                        leaveHotspot();                          // re-join cleanly, keep the QR details
                    }
                    receiverDiscoveryFallbackAttempted = false;
                    transferRetries = 0;

                    applyStatusTone(
                            false
                    );

                    setReceiverBusy(
                            "Finding sender on local network…"
                    );

                    acquireLanEndpointAndReceive(
                            download
                    );
                }
        );

        secondaryButton.setVisibility(
                View.VISIBLE
        );

        secondaryButton.setEnabled(
                true
        );

        secondaryButton.setText(
                "Cancel"
        );

        secondaryButton.setOnClickListener(
                v -> cancelReceiverAndFinish(
                        finalMessage
                )
        );
    }


    private void cancelReceiverAndFinish(
            String message
    ) {
        if (receiveHandle != null) receiveHandle.cancel();
        if (receiverPartFile != null) receiverPartFile.delete();
        leaveHotspot();
        if (!receiverDownloadId.isEmpty()) {
            StreamixDownloadSpec spec =
                    StreamixDownloadStore.get(
                            this,
                            receiverDownloadId
                    );

            if (spec != null) {
                spec.status = "failed";
                spec.lastError =
                        safe(
                                message
                        );

                StreamixDownloadStore.save(
                        this,
                        spec
                );
            }
        }

        if (
                api != null
                        && !activeShareId.isEmpty()
        ) {
            api.failDownloadShare(
                    activeShareId,
                    deviceId,
                    "receiver_cancelled",
                    new StreamixAccountApiClient.Callback<JSONObject>() {
                        @Override
                        public void onSuccess(
                                JSONObject ignored
                        ) {
                        }

                        @Override
                        public void onError(
                                String ignored
                        ) {
                        }
                    }
            );
        }

        finish();
    }


    private void completeBackend(final StreamixDownloadSpec spec, final long bytes, final String hash) {
        completeBackend(spec, bytes, hash, 0);
    }

    private void completeBackend(final StreamixDownloadSpec spec, final long bytes, final String hash, final int attempt) {
        if (api == null || destroyed) return;
        statusView.setText("Verifying with Streamix…");
        api.completeDownloadShare(activeShareId, deviceId, bytes, hash,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject result) {
                        spec.status = "completed";
                        spec.downloadedBytes = bytes;
                        spec.sha256 = hash;
                        spec.lastError = "";
                        StreamixDownloadStore.save(StreamixShareActivity.this, spec);
                        progressBar.setProgress(1000);
                        statusView.setText("Received successfully");
                        primaryButton.setVisibility(View.VISIBLE);
                        primaryButton.setText("Done");
                        primaryButton.setEnabled(true);
                        primaryButton.setOnClickListener(v -> finish());
                        secondaryButton.setVisibility(View.GONE);
                    }
                    @Override public void onError(String error) {
                        // Right after leaving the hotspot the internet can take a few seconds to return.
                        if (attempt < 6 && !isApplicationError(error)) {
                            statusView.setText("Reconnecting to Streamix…");
                            mainHandler.postDelayed(new Runnable() {
                                @Override public void run() { completeBackend(spec, bytes, hash, attempt + 1); }
                            }, 3000L);
                            return;
                        }
                        spec.status = "failed";
                        spec.lastError = friendlyShareError(error);
                        StreamixDownloadStore.save(StreamixShareActivity.this, spec);
                        statusView.setText(spec.lastError);
                    }
                });
    }

    private StreamixDownloadSpec saveReceiverSpec(JSONObject download, String status, String error) {
        if (download == null) return null;
        StreamixDownloadSpec spec = StreamixDownloadStore.get(this, download.optString("id", receiverDownloadId));
        if (spec == null) spec = new StreamixDownloadSpec();
        spec.downloadId = download.optString("id", receiverDownloadId);
        spec.userId = StreamixSession.getUserId(this);
        spec.profileId = download.optInt("profile_id", StreamixSession.getSelectedProfileId(this));
        spec.deviceId = download.optString("device_id", deviceId);
        spec.deviceName = download.optString("device_name", StreamixSession.getDeviceName());
        spec.mediaType = download.optString("media_type", resolvedShare != null ? resolvedShare.optString("media_type", "movie") : "movie");
        spec.tmdbId = download.optInt("tmdb_id", resolvedShare != null ? resolvedShare.optInt("tmdb_id", 0) : 0);
        spec.seasonNumber = download.optInt("season_number", resolvedShare != null ? resolvedShare.optInt("season_number", 0) : 0);
        spec.episodeNumber = download.optInt("episode_number", resolvedShare != null ? resolvedShare.optInt("episode_number", 0) : 0);
        spec.episodeTmdbId = download.optInt("episode_tmdb_id", resolvedShare != null ? resolvedShare.optInt("episode_tmdb_id", 0) : 0);
        spec.title = download.optString("title", resolvedShare != null ? resolvedShare.optString("title", "") : "");
        spec.showTitle = download.optString("show_title", resolvedShare != null ? resolvedShare.optString("show_title", spec.title) : spec.title);
        spec.episodeTitle = download.optString("episode_title", resolvedShare != null ? resolvedShare.optString("episode_title", "") : "");
        spec.posterUrl = download.optString("poster_url", resolvedShare != null ? resolvedShare.optString("poster_url", "") : "");
        spec.backdropUrl = download.optString("backdrop_url", resolvedShare != null ? resolvedShare.optString("backdrop_url", "") : "");
        spec.stillUrl = download.optString("still_url", resolvedShare != null ? resolvedShare.optString("still_url", "") : "");
        spec.quality = download.optString("quality", resolvedShare != null ? resolvedShare.optString("quality", "") : "");
        spec.fileSize = download.optLong("file_size", expectedBytes);
        spec.mimeType = download.optString("mime_type", resolvedShare != null ? resolvedShare.optString("mime_type", "") : "");
        spec.container = download.optString("container", resolvedShare != null ? resolvedShare.optString("container", "") : "");
        spec.sha256 = download.optString("sha256", expectedSha256);
        spec.sourceStrategy = StreamixDownloadSpec.SOURCE_STRATEGY_PEER_TRANSFER;
        spec.sourceTransportJson = "";
        spec.sourceStableKey = "";
        spec.resolvedSourceMode = "";
        spec.resolvedEngine = "";
        spec.downloadUrl = "";
        spec.status = status;
        spec.lastError = error != null ? error : "";
        StreamixDownloadStore.save(this, spec);
        return spec;
    }

    private void failShare(final String reason, final String message) {
        statusView.setText(message != null ? message : "Transfer failed.");
        if (activeShareId.isEmpty()) return;
        api.failDownloadShare(activeShareId, deviceId, reason,
                new StreamixAccountApiClient.Callback<JSONObject>() {
                    @Override public void onSuccess(JSONObject ignored) {}
                    @Override public void onError(String ignored) {}
                });
        if (!receiverDownloadId.isEmpty()) {
            StreamixDownloadSpec spec = StreamixDownloadStore.get(this, receiverDownloadId);
            if (spec != null) {
                spec.status = "failed";
                spec.lastError = message != null ? message : "Transfer failed.";
                StreamixDownloadStore.save(this, spec);
            }
        }
    }

    private void cancelSenderAndFinish() {
        if (sender != null) sender.close();
        releaseSenderNetwork();
        StreamixShareService.stop(this);
        if (api != null && !activeShareId.isEmpty()) {
            api.cancelDownloadShare(activeShareId, deviceId,
                    new StreamixAccountApiClient.Callback<JSONObject>() {
                        @Override public void onSuccess(JSONObject result) { finish(); }
                        @Override public void onError(String error) { finish(); }
                    });
        } else finish();
    }

    private void setReceiverBusy(String message) {
        statusView.setText(message);
        primaryButton.setEnabled(false);
        secondaryButton.setEnabled(false);
    }

    private void resetReceiver(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        applyStatusTone(false);
        primaryButton.setEnabled(true);
        secondaryButton.setEnabled(true);
        metaView.setVisibility(View.GONE);
        progressBar.setVisibility(View.GONE);
        setupReceiverIdle();
    }

    private void showFatal(String message) {
        statusView.setText(message != null ? message : "Unable to continue.");
        applyStatusTone(true);
        primaryButton.setVisibility(View.GONE);
        secondaryButton.setVisibility(View.VISIBLE);
        secondaryButton.setText("Close");
        secondaryButton.setOnClickListener(v -> finish());
    }

    private long speedWindowStartMs;
    private long speedWindowBytes;
    private double speedMbps;

    private void resetSpeed() {
        speedWindowStartMs = 0L;
        speedWindowBytes = 0L;
        speedMbps = 0.0;
    }

    private void updateProgress(long current, long total, String verb) {
        int value = total > 0 ? (int) Math.min(1000L, current * 1000L / total) : 0;
        progressBar.setProgress(value);

        long now = SystemClock.elapsedRealtime();
        if (speedWindowStartMs == 0L || current < speedWindowBytes) {
            speedWindowStartMs = now;          // first sample, or the transfer restarted / resumed
            speedWindowBytes = current;
        }
        long elapsed = now - speedWindowStartMs;
        if (elapsed >= 1000L) {
            double instant = (current - speedWindowBytes) * 8.0 / (elapsed / 1000.0) / 1000000.0;
            speedMbps = speedMbps <= 0.0 ? instant : speedMbps * 0.7 + instant * 0.3;   // smooth the jitter
            speedWindowStartMs = now;
            speedWindowBytes = current;
        }

        StringBuilder line = new StringBuilder(verb);
        if (speedMbps >= 0.05) {
            line.append(" • ").append(String.format(Locale.US, "%.1f Mbps", speedMbps));
            if (total > current) {
                long etaSeconds = (long) ((total - current) * 8.0 / (speedMbps * 1000000.0));
                line.append(" • ").append(formatEta(etaSeconds)).append(" left");
            }
        }
        line.append("\n").append(formatBytes(current)).append(" / ").append(formatBytes(total));
        statusView.setText(line.toString());
    }

    private String formatEta(long seconds) {
        if (seconds < 0L) seconds = 0L;
        if (seconds >= 3600L) return (seconds / 3600L) + "h " + ((seconds % 3600L) / 60L) + "m";
        if (seconds >= 60L) return (seconds / 60L) + "m " + (seconds % 60L) + "s";
        return seconds + "s";
    }

    private String friendlyShareError(String raw) {
        String value = safe(raw);
        if (value.startsWith("SHARE_FREE_LIMIT_REACHED")) return "Free accounts can complete one outgoing share every 24 hours.";
        if (value.startsWith("SHARE_EXPIRED")) return "This share expired. Ask the sender to create a new one.";
        if (value.startsWith("SHARE_ALREADY_DOWNLOADED")) return "This title is already downloaded on this device.";
        if (value.startsWith("SHARE_SAME_DEVICE")) return "Choose another Streamix device.";
        if (value.startsWith("SHARE_INVALID_CODE")) return "That share code is invalid.";
        if (value.startsWith("SHARE_INVALID_TOKEN") || value.startsWith("SHARE_PAIRING_REQUIRED")) return "Share verification failed. Scan the QR again or re-enter the code.";
        if (value.startsWith("SHARE_RATE_LIMITED")) return "Too many Share requests were made in a short time. Wait a moment, then retry the same QR/code instead of creating a new share.";
        if (value.startsWith("KIDS_CONTENT_RESTRICTED")) return "This title is not allowed for the selected Kids profile.";
        return value.isEmpty() ? "Unable to complete Streamix Share." : value;
    }

    private String friendlyClaimError(String raw) {
        String value = safe(raw);
        if (value.startsWith("SHARE_DOWNLOAD_IN_PROGRESS")) return "This title already has a download being prepared on this device.";
        if (value.startsWith("SHARE_DOWNLOAD_NOT_COMPLETED")) return "This download is not complete enough to share.";
        if (value.startsWith("SHARE_DOWNLOAD_NOT_ENTITLED")) return "This download is no longer eligible for sharing.";
        if (value.startsWith("SHARE_SIZE_MISMATCH") || value.startsWith("SHARE_HASH_MISMATCH")) return "The local file no longer matches the original download record.";
        if (value.startsWith("SHARE_RATE_LIMITED")) return "Too many preparation attempts. Please wait a moment and try again.";
        if (value.startsWith("PROFILE_LOCKED")) return "Unlock this profile and try again.";
        if (value.startsWith("KIDS_CONTENT_RESTRICTED")) return "This title is not allowed for the selected Kids profile.";
        if (value.startsWith("SHARE_DEVICE_MISMATCH")) return "This Streamix installation could not be verified for the download.";
        return value.isEmpty() ? "Streamix could not prepare this download for sharing." : value;
    }

    private String safeOr(String value, String fallback) {
        String clean = safe(value);
        return clean.isEmpty() ? safe(fallback) : clean;
    }

    private Bitmap createQr(String text, int size) throws Exception {
        BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) pixels[y * size + x] = matrix.get(x, y) ? Color.BLACK : Color.WHITE;
        }
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size);
        return bitmap;
    }

    private GradientDrawable roundRect(String color, int radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(Color.parseColor(color));
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String formatCode(String code) {
        String c = safe(code);
        return c.length() == 8 ? c.substring(0, 4) + "  " + c.substring(4) : c;
    }

    private String formatBytes(long bytes) {
        if (bytes < 0) return "Unknown size";
        double value = bytes;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int unit = 0;
        while (value >= 1024d && unit < units.length - 1) { value /= 1024d; unit++; }
        if (unit == 0) return ((long) value) + " " + units[unit];
        return String.format(Locale.US, "%.1f %s", value, units[unit]);
    }

    private String sanitizeFileName(String value) {
        String clean = safe(value).replaceAll("[\\\\/:*?\"<>|]", "_").replaceAll("\\s+", " ").trim();
        if (clean.isEmpty()) clean = "streamix_share";
        return clean.length() > 70 ? clean.substring(0, 70) : clean;
    }

    private static String safe(String value) { return value == null ? "" : value.trim(); }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (sender != null) sender.close();
        sender = null;
        releaseSenderNetwork();
        if (receiveHandle != null) receiveHandle.cancel();
        leaveHotspot();
        StreamixShareService.stop(this);
        mainHandler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        if (api != null) api.shutdown();
        api = null;
        super.onDestroy();
    }
}
