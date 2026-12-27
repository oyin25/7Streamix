package org.mayweb.streamix.live;

import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.mayweb.streamix.R;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Player for Sport streams.
 *
 * Receives an ordered list of sources. If one fails to start, the next one is
 * tried automatically, so a single tap on the Sport page is enough even when
 * the first source is dead. Sources can also be switched by hand.
 *
 * Request headers returned by add-ons in behaviorHints.proxyHeaders.request are
 * applied to Media3 before manifests and segments are requested.
 */
public class LiveStreamPlayerActivity extends AppCompatActivity {

    // Preferred: an ordered list of sources.
    public static final String EXTRA_CANDIDATES_JSON = "sport_candidates_json";
    public static final String EXTRA_SUBTITLE = "sport_subtitle";
    public static final String EXTRA_IS_LIVE = "sport_is_live";
    // Key of the SportEvent being played, so the channel panel can highlight it.
    public static final String EXTRA_EVENT_KEY = "sport_event_key";

    // Single-source form, kept so older callers keep working.
    public static final String EXTRA_URL = "live_url";
    public static final String EXTRA_TITLE = "live_title";
    public static final String EXTRA_HEADERS_JSON = "live_headers_json";
    public static final String EXTRA_MIME_TYPE = "live_mime_type";

    private static final long CHROME_HIDE_MS = 3500L;

    private static final class Source {
        String label = "";
        String url = "";
        String mime = "";
        HashMap<String, String> headers = new HashMap<String, String>();
    }

    private final ArrayList<Source> sources = new ArrayList<Source>();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private ExoPlayer player;
    private PlayerView playerView;
    private View topBar;
    private TextView subtitleView;
    private View errorPanel;
    private TextView errorText;

    private int index = -1;
    private boolean triedHls = false;
    private boolean everStarted = false;
    private boolean isLive = true;
    private String baseSubtitle = "";

    private LiveChannelPanel channelPanel;
    private SportStreams.Handle tuneHandle;
    private SportEvent currentEvent;
    private TextView titleView;
    private TextView livePill;
    private LiveBufferingIndicator buffering;

    private final Runnable hideChrome = new Runnable() {
        @Override
        public void run() {
            if (topBar != null && errorPanel.getVisibility() != View.VISIBLE) {
                topBar.animate().alpha(0f).setDuration(220L).start();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);

        String title = text(EXTRA_TITLE);
        baseSubtitle = text(EXTRA_SUBTITLE);
        isLive = getIntent() == null
                || getIntent().getBooleanExtra(EXTRA_IS_LIVE, true);

        readSources();
        setContentView(buildUi(title.isEmpty() ? "Sport" : title));

        currentEvent = LiveChannelSession.find(text(EXTRA_EVENT_KEY));
        if (channelPanel != null) channelPanel.setCurrent(currentEvent);
        focusVideo();

        if (sources.isEmpty()) {
            Toast.makeText(this, "No playable source.", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        startSource(0, false);
    }

    // ---------------------------------------------------------------------
    // Sources
    // ---------------------------------------------------------------------

    private void readSources() {
        String json = text(EXTRA_CANDIDATES_JSON);

        if (!json.isEmpty()) {
            try {
                JSONArray array = new JSONArray(json);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject object = array.optJSONObject(i);
                    if (object == null) continue;

                    Source source = new Source();
                    source.url = object.optString("url", "").trim();
                    if (source.url.isEmpty()) continue;

                    source.label = object.optString("label", "").trim();
                    source.mime = object.optString("mime", "").trim();
                    source.headers = parseHeaders(object.optJSONObject("headers"));
                    sources.add(source);
                }
            } catch (Exception ignored) {
            }
        }

        if (sources.isEmpty()) {
            Source single = new Source();
            single.url = text(EXTRA_URL);
            single.mime = text(EXTRA_MIME_TYPE);
            single.label = "Source 1";

            try {
                String raw = text(EXTRA_HEADERS_JSON);
                if (!raw.isEmpty()) {
                    single.headers = parseHeaders(new JSONObject(raw));
                }
            } catch (Exception ignored) {
            }

            if (!single.url.isEmpty()) sources.add(single);
        }
    }

    private void startSource(int newIndex, boolean forceHls) {
        if (newIndex < 0 || newIndex >= sources.size()) return;

        releasePlayer();
        errorPanel.setVisibility(View.GONE);

        if (buffering != null) {
            buffering.show(newIndex > 0
                    ? "Trying source " + (newIndex + 1)
                    : "Loading stream");
        }

        index = newIndex;
        triedHls = forceHls;

        Source source = sources.get(newIndex);
        updateSubtitle();

        HashMap<String, String> headers = new HashMap<String, String>(source.headers);
        String userAgent = "Streamix-Android-Live/1.0";

        // Media3 applies its own User-Agent last, so a custom one has to be
        // passed through setUserAgent instead of the request properties.
        for (Map.Entry<String, String> entry
                : new HashMap<String, String>(headers).entrySet()) {
            if ("user-agent".equalsIgnoreCase(entry.getKey())) {
                userAgent = entry.getValue();
                headers.remove(entry.getKey());
            }
        }

        DefaultHttpDataSource.Factory httpFactory =
                new DefaultHttpDataSource.Factory()
                        .setAllowCrossProtocolRedirects(true)
                        .setConnectTimeoutMs(15000)
                        .setReadTimeoutMs(20000)
                        .setUserAgent(userAgent);

        if (!headers.isEmpty()) {
            httpFactory.setDefaultRequestProperties(headers);
        }

        DefaultMediaSourceFactory mediaSourceFactory =
                new DefaultMediaSourceFactory(
                        new DefaultDataSource.Factory(this, httpFactory));

        player = org.mayweb.streamix.StreamixTvPlayers.builder(this)
                .setMediaSourceFactory(mediaSourceFactory)
                .build();

        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                handlePlayerError(error);
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (buffering != null) {
                    if (state == Player.STATE_BUFFERING) {
                        buffering.show(everStarted ? "Buffering" : "Loading stream");
                    } else {
                        buffering.hide();
                    }
                }

                if (state == Player.STATE_READY) {
                    everStarted = true;
                    errorPanel.setVisibility(View.GONE);
                    if (channelPanel != null) {
                        channelPanel.onPlaybackStarted(currentEvent);
                    }
                }
            }
        });

        playerView.setPlayer(player);

        MediaItem.Builder item = new MediaItem.Builder().setUri(source.url);
        if (!source.mime.isEmpty()) {
            item.setMimeType(source.mime);
        } else if (forceHls) {
            item.setMimeType(MimeTypes.APPLICATION_M3U8);
        }

        player.setMediaItem(item.build());
        player.prepare();
        player.play();
    }

    private void handlePlayerError(PlaybackException error) {
        if (player == null || index < 0) return;

        // Live window slipped past: jump to the live edge and carry on.
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            player.seekToDefaultPosition();
            player.prepare();
            return;
        }

        Source current = sources.get(index);

        // Extension-less HLS URLs look like unknown files to Media3. Retry the
        // same source once, telling the player it is HLS.
        boolean container =
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                        || error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED;

        if (container && !triedHls && current.mime.isEmpty()) {
            startSource(index, true);
            return;
        }

        if (index + 1 < sources.size()) {
            Toast.makeText(
                    this,
                    "Source " + (index + 1) + " failed. Trying source "
                            + (index + 2) + " of " + sources.size() + "\u2026",
                    Toast.LENGTH_SHORT
            ).show();
            startSource(index + 1, false);
            return;
        }

        showExhausted();
    }

    private void showExhausted() {
        releasePlayer();

        errorText.setText(everStarted
                ? "The stream stopped. Try again or pick another source."
                : "None of the sources could be played right now.");
        errorPanel.setVisibility(View.VISIBLE);
        topBar.animate().cancel();
        topBar.setAlpha(1f);
        if (buffering != null) buffering.hide();
        if (channelPanel != null) channelPanel.markFailed(currentEvent);
    }

    private void showSourcePicker() {
        if (sources.isEmpty()) return;

        CharSequence[] labels = new CharSequence[sources.size()];
        for (int i = 0; i < sources.size(); i++) {
            labels[i] = labelFor(i);
        }

        new AlertDialog.Builder(this)
                .setTitle("Sources")
                .setSingleChoiceItems(
                        labels,
                        Math.max(0, index),
                        new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(
                                    android.content.DialogInterface dialog,
                                    int which) {
                                dialog.dismiss();
                                startSource(which, false);
                            }
                        })
                .setNegativeButton("Close", null)
                .show();
    }

    private String labelFor(int i) {
        Source source = sources.get(i);
        String label = source.label.isEmpty() ? "Source" : source.label;
        return (i + 1) + "  \u00B7  " + label;
    }

    private void updateSubtitle() {
        if (subtitleView == null) return;

        String line = sources.size() > 1
                ? "Source " + (index + 1) + " of " + sources.size()
                : "";

        if (!baseSubtitle.isEmpty()) {
            line = line.isEmpty() ? baseSubtitle : baseSubtitle + "  \u00B7  " + line;
        }

        subtitleView.setText(line);
        subtitleView.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------------
    // UI
    // ---------------------------------------------------------------------

    private View buildUi(String title) {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        // XML inflate so the controller can use a layout without DefaultTimeBar.
        playerView = (PlayerView) getLayoutInflater()
                .inflate(R.layout.live_player_view, root, false);
        playerView.setUseController(!isLive);
        playerView.setKeepScreenOn(true);
        playerView.setKeepContentOnPlayerReset(true);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);

        root.addView(
                playerView,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));

        // ---- top bar ----
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(8), dp(16), dp(20));

        GradientDrawable fade = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#CC000000"), Color.TRANSPARENT});
        top.setBackground(fade);
        topBar = top;

        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_live_back);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setContentDescription("Back");
        back.setFocusable(true);
        back.setClickable(true);
        back.setBackground(focusRing(dp(24)));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        // On TV the remote has a Back key; an on-screen arrow only gets pressed by accident.
        final boolean tvMode = org.mayweb.streamix.StreamixTvPlayers.isTv(this);
        if (!tvMode) {
            top.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        }

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);

        titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(17f);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setTypeface(
                android.graphics.Typeface.DEFAULT,
                android.graphics.Typeface.BOLD);
        titleBlock.addView(titleView);

        subtitleView = new TextView(this);
        subtitleView.setTextColor(Color.parseColor("#B3FFFFFF"));
        subtitleView.setTextSize(12f);
        subtitleView.setSingleLine(true);
        subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleBlock.addView(subtitleView);

        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleParams.leftMargin = tvMode ? dp(4) : dp(8);
        top.addView(titleBlock, titleParams);

        {
            TextView pill = new TextView(this);
            livePill = pill;
            pill.setText("LIVE");
            pill.setTextColor(Color.WHITE);
            pill.setTextSize(11f);
            pill.setTypeface(
                    android.graphics.Typeface.DEFAULT,
                    android.graphics.Typeface.BOLD);
            pill.setLetterSpacing(0.08f);
            pill.setPadding(dp(9), dp(4), dp(9), dp(4));
            pill.setBackground(pill(ContextCompat.getColor(this, R.color.live_danger)));

            LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            pillParams.rightMargin = dp(10);
            pill.setVisibility(isLive ? View.VISIBLE : View.GONE);
            top.addView(pill, pillParams);
        }

        if (LiveChannelSession.size() > 1) {
            TextView channelsButton = new TextView(this);
            channelsButton.setText("Channels");
            channelsButton.setTextColor(Color.WHITE);
            channelsButton.setTextSize(13f);
            channelsButton.setTypeface(
                    android.graphics.Typeface.DEFAULT,
                    android.graphics.Typeface.BOLD);
            channelsButton.setGravity(Gravity.CENTER);
            channelsButton.setPadding(dp(14), dp(8), dp(14), dp(8));
            channelsButton.setFocusable(true);
            channelsButton.setClickable(true);
            channelsButton.setBackground(focusRing(dp(18)));
            channelsButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (channelPanel != null) channelPanel.open();
                }
            });

            LinearLayout.LayoutParams channelsParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            channelsParams.rightMargin = dp(8);
            top.addView(channelsButton, channelsParams);
        }

        TextView sourcesButton = new TextView(this);
        sourcesButton.setText("Sources");
        sourcesButton.setTextColor(Color.WHITE);
        sourcesButton.setTextSize(13f);
        sourcesButton.setTypeface(
                android.graphics.Typeface.DEFAULT,
                android.graphics.Typeface.BOLD);
        sourcesButton.setGravity(Gravity.CENTER);
        sourcesButton.setPadding(dp(14), dp(8), dp(14), dp(8));
        sourcesButton.setFocusable(true);
        sourcesButton.setClickable(true);
        sourcesButton.setBackground(focusRing(dp(18)));
        sourcesButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSourcePicker();
            }
        });
        top.addView(sourcesButton);

        root.addView(
                top,
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP));

        // ---- error panel ----
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(28), dp(22), dp(28), dp(22));
        panel.setBackground(card(Color.parseColor("#E6111419"), dp(20)));
        panel.setVisibility(View.GONE);
        errorPanel = panel;

        errorText = new TextView(this);
        errorText.setTextColor(Color.WHITE);
        errorText.setTextSize(15f);
        errorText.setGravity(Gravity.CENTER);
        panel.addView(errorText);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);

        TextView retry = actionButton("Try again", true);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSource(0, false);
            }
        });
        actions.addView(retry);

        TextView pick = actionButton("Sources", false);
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSourcePicker();
            }
        });
        LinearLayout.LayoutParams pickParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        pickParams.leftMargin = dp(10);
        actions.addView(pick, pickParams);

        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsParams.topMargin = dp(16);
        panel.addView(actions, actionsParams);

        FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        panelParams.leftMargin = dp(32);
        panelParams.rightMargin = dp(32);
        root.addView(panel, panelParams);

        buffering = new LiveBufferingIndicator(this, root);
        channelPanel = new LiveChannelPanel(this, root, panelHost);

        return root;
    }

    private TextView actionButton(String label, boolean primary) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextSize(14f);
        button.setTypeface(
                android.graphics.Typeface.DEFAULT,
                android.graphics.Typeface.BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(20), dp(10), dp(20), dp(10));
        button.setFocusable(true);
        button.setClickable(true);

        int accent = ContextCompat.getColor(this, R.color.live_accent);
        if (primary) {
            button.setTextColor(Color.parseColor("#14110A"));
            GradientDrawable bg = card(accent, dp(22));
            button.setBackground(bg);
        } else {
            button.setTextColor(Color.WHITE);
            button.setBackground(focusRing(dp(22)));
        }
        return button;
    }

    private GradientDrawable card(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private GradientDrawable pill(int color) {
        return card(color, dp(6));
    }

    /** Subtle surface that gains an accent outline when focused (TV remote). */
    private android.graphics.drawable.StateListDrawable focusRing(int radius) {
        android.graphics.drawable.StateListDrawable states =
                new android.graphics.drawable.StateListDrawable();

        GradientDrawable focused = card(Color.parseColor("#33FFFFFF"), radius);
        focused.setStroke(dp(2), ContextCompat.getColor(this, R.color.live_accent));

        GradientDrawable normal = card(Color.parseColor("#26FFFFFF"), radius);

        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, normal);
        return states;
    }

    // ---------------------------------------------------------------------
    // Chrome visibility, lifecycle
    // ---------------------------------------------------------------------

    private void showChrome() {
        if (topBar == null) return;
        if (channelPanel != null && channelPanel.isOpen()) return;

        topBar.animate().cancel();
        topBar.setAlpha(1f);
        handler.removeCallbacks(hideChrome);
        handler.postDelayed(hideChrome, CHROME_HIDE_MS);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (channelPanel != null && channelPanel.isOpen()) channelPanel.onUserActivity();
        if (event.getAction() == MotionEvent.ACTION_DOWN) showChrome();
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;

        if (channelPanel != null) {
            if (channelPanel.isOpen()) {
                channelPanel.onUserActivity();
                if (channelPanel.handleKey(event)) return true;
                return super.dispatchKeyEvent(event);
            }

            if (channelPanel.canOpen()) {
                int zap = zapDirection(code);
                if (zap != 0) {
                    if (down && event.getRepeatCount() == 0) zapChannel(zap);
                    return true;
                }

                if (shouldOpenPanel(code)) {
                    if (down && event.getRepeatCount() == 0) channelPanel.open();
                    return true;
                }
            }
        }

        // Live has no on-screen transport controls; the remote's own
        // play/pause keys still work.
        if (isLive && player != null && isPlayPauseKey(code)) {
            if (down && event.getRepeatCount() == 0) {
                boolean play;
                if (code == KeyEvent.KEYCODE_MEDIA_PLAY) play = true;
                else if (code == KeyEvent.KEYCODE_MEDIA_PAUSE) play = false;
                else play = !player.getPlayWhenReady();
                player.setPlayWhenReady(play);
            }
            return true;
        }

        if (down) showChrome();
        return super.dispatchKeyEvent(event);
    }

    private boolean isPlayPauseKey(int code) {
        return code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || code == KeyEvent.KEYCODE_MEDIA_PLAY
                || code == KeyEvent.KEYCODE_MEDIA_PAUSE;
    }

    @Override
    public void onBackPressed() {
        if (channelPanel != null && channelPanel.isOpen()) {
            channelPanel.close();
            return;
        }
        super.onBackPressed();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        if (hasFocus) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            showChrome();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();

        // Coming back to a live stream: jump to the live edge, not the past.
        if (player != null && everStarted) {
            if (isLive) player.seekToDefaultPosition();
            player.play();
        }
    }

    @Override
    protected void onStop() {
        if (channelPanel != null && channelPanel.isOpen()) channelPanel.close();
        if (player != null) player.pause();
        super.onStop();
    }

    private void releasePlayer() {
        if (playerView != null) playerView.setPlayer(null);

        if (player != null) {
            player.release();
            player = null;
        }
    }

    @Override
    protected void onDestroy() {
        if (tuneHandle != null) tuneHandle.cancel();
        if (channelPanel != null) channelPanel.destroy();
        if (buffering != null) buffering.destroy();
        handler.removeCallbacksAndMessages(null);
        releasePlayer();
        super.onDestroy();
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    // ---------------------------------------------------------------------
    // Channel panel
    // ---------------------------------------------------------------------

    private final LiveChannelPanel.Host panelHost = new LiveChannelPanel.Host() {
        @Override
        public void onChannelPicked(SportEvent event) {
            tuneTo(event);
        }

        @Override
        public void onPanelOpened() {
            if (buffering != null) buffering.setPanelOpen(true);
            handler.removeCallbacks(hideChrome);
            if (topBar != null) {
                topBar.animate().cancel();
                topBar.animate().alpha(0f).setDuration(160L).start();
                if (topBar instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) topBar).setDescendantFocusability(
                            android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                }
            }
            if (playerView != null) playerView.hideController();
        }

        @Override
        public void onPanelClosed() {
            if (buffering != null) buffering.setPanelOpen(false);
            focusVideo();
            if (topBar instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) topBar).setDescendantFocusability(
                        android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
            }
            showChrome();
        }
    };

    /**
     * Keeps remote focus on the video instead of a top-bar button, so Left / OK
     * always bring the channel panel back. Up still reaches the top bar.
     */
    private void focusVideo() {
        if (playerView == null) return;
        playerView.setFocusable(true);
        playerView.setFocusableInTouchMode(false);
        playerView.requestFocus();
        playerView.post(new Runnable() {
            @Override
            public void run() {
                if (channelPanel != null && channelPanel.isOpen()) return;
                View focus = getCurrentFocus();
                if (focus == null || isInside(focus, topBar)) {
                    playerView.requestFocus();
                }
            }
        });
    }

    private int zapDirection(int code) {
        if (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_PAGE_UP) return 1;
        if (code == KeyEvent.KEYCODE_CHANNEL_DOWN || code == KeyEvent.KEYCODE_PAGE_DOWN) return -1;
        return 0;
    }

    private boolean shouldOpenPanel(int code) {
        if (code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_GUIDE) return true;
        if (!isLive) return false;
        if (errorPanel != null && errorPanel.getVisibility() == View.VISIBLE) return false;

        if (code != KeyEvent.KEYCODE_DPAD_CENTER
                && code != KeyEvent.KEYCODE_ENTER
                && code != KeyEvent.KEYCODE_NUMPAD_ENTER
                && code != KeyEvent.KEYCODE_DPAD_LEFT) {
            return false;
        }

        // Let the top-bar buttons keep their own OK / arrow behaviour.
        View focus = getCurrentFocus();
        return !(focus != null && isInside(focus, topBar));
    }

    private boolean isInside(View view, View ancestor) {
        android.view.ViewParent parent = view.getParent();
        if (view == ancestor) return true;
        while (parent != null) {
            if (parent == ancestor) return true;
            parent = parent.getParent();
        }
        return false;
    }

    private void zapChannel(int delta) {
        if (channelPanel == null) return;
        SportEvent next = channelPanel.adjacent(delta);
        if (next != null) tuneTo(next);
    }

    /**
     * Switches to another channel. The current stream keeps playing until the
     * new one has streams, so a dead channel never leaves a black screen.
     */
    private void tuneTo(final SportEvent event) {
        if (event == null || channelPanel == null) return;

        boolean showingError = errorPanel != null
                && errorPanel.getVisibility() == View.VISIBLE;
        if (currentEvent != null && event.key.equals(currentEvent.key)
                && player != null && !showingError) {
            channelPanel.close();
            return;
        }

        if (tuneHandle != null) tuneHandle.cancel();
        channelPanel.setTuning(event);

        tuneHandle = SportStreams.resolve(
                this,
                event,
                new SportStreams.Callback() {
                    @Override
                    public void onResult(SportStreams.Result result) {
                        tuneHandle = null;
                        if (isFinishing() || isDestroyed()) return;

                        if (!result.hasStreams()) {
                            channelPanel.setFailed(
                                    event, SportPlayback.messageFor(event, result));
                            return;
                        }

                        sources.clear();
                        for (SportStreams.Candidate candidate : result.candidates) {
                            Source source = new Source();
                            source.label = candidate.label == null ? "" : candidate.label;
                            source.url = candidate.url;
                            source.mime = candidate.mime == null ? "" : candidate.mime;
                            source.headers = new HashMap<String, String>(candidate.headers);
                            sources.add(source);
                        }

                        currentEvent = event;
                        isLive = event.state == SportEvent.State.LIVE
                                || event.state == SportEvent.State.CHANNEL;
                        baseSubtitle = event.league == null || event.league.isEmpty()
                                ? event.sport : event.league;
                        everStarted = false;

                        if (playerView != null) playerView.setUseController(!isLive);
                        if (titleView != null) titleView.setText(event.title);
                        if (livePill != null) {
                            livePill.setVisibility(isLive ? View.VISIBLE : View.GONE);
                        }

                        startSource(0, false);
                    }
                });
    }

    private HashMap<String, String> parseHeaders(JSONObject object) {
        HashMap<String, String> result = new HashMap<String, String>();
        if (object == null) return result;

        JSONArray names = object.names();
        if (names == null) return result;

        for (int i = 0; i < names.length(); i++) {
            String key = names.optString(i, "");
            String value = object.optString(key, "");
            if (!key.isEmpty() && !value.isEmpty()) result.put(key, value);
        }
        return result;
    }

    private String text(String key) {
        if (getIntent() == null) return "";
        String value = getIntent().getStringExtra(key);
        return value == null ? "" : value.trim();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
