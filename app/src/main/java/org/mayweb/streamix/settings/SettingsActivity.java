package org.mayweb.streamix.settings;

import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.mayweb.streamix.R;
import org.mayweb.streamix.StreamixSession;
import org.mayweb.streamix.StreamixEntitlementManager;
import org.mayweb.streamix.StreamixUpdateManager;
import org.mayweb.streamix.remote.StreamixRemoteClient;
import org.mayweb.streamix.remote.StreamixRemoteDevice;
import org.mayweb.streamix.remote.StreamixRemoteEngineConfig;
import org.mayweb.streamix.remote.StreamixRemoteManager;
import org.mayweb.streamix.remote.StreamixRemoteUi;
import org.mayweb.streamix.addon.AddonStore;
import org.mayweb.streamix.addon.ui.AddonManagerActivity;
import org.mayweb.streamix.torrent.TorrServerManager;
import org.mayweb.streamix.torrent.TorrServerFileResolver;
import org.mayweb.streamix.torrent.TorrServerProfileManager;
import org.mayweb.streamix.torrent.RecentTorrentStore;
import org.mayweb.streamix.debrid.RealDebridClient;
import org.mayweb.streamix.subtitle.OpenSubtitlesClient;
import android.util.Base64;
import java.nio.charset.StandardCharsets;

import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

public class SettingsActivity extends AppCompatActivity {

    private static final int BG = Color.rgb(7, 7, 10);
    private static final int CARD = Color.rgb(17, 17, 22);
    private static final int BORDER = Color.rgb(31, 31, 38);
    private static final int TEXT = Color.rgb(244, 244, 246);
    private static final int MUTED = Color.rgb(135, 135, 143);
    private static final int VALUE = Color.rgb(190, 190, 198);
    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int ONLINE = Color.rgb(52, 201, 120);
    private static final int ERROR = Color.rgb(238, 95, 95);

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private TextView defaultPlayerValue;
    private Switch autoNextSwitch;
    private Switch skipIntroSwitch;
    private Switch watchNextSwitch;
    private TextView seekValue;
    private TextView playerThemeValue;
    private TextView playerBufferAheadValue;

    private TextView engineValue;
    private TextView serverStatusValue;
    private SettingRow privateServerRow;
    private SettingRow privateServerUserRow;
    private SettingRow privateServerPasswordRow;

    /*
     * Phone-only Premium control. The TV stores the accepted override locally.
     */
    private Switch usePrivateServerForTvSwitch;
    private View usePrivateServerForTvRow;
    private boolean tvEngineControlBusy = false;

    private Switch runBackgroundSwitch;

    private TextView profileValue;
    private TextView profileTuningProfileValue;
    private TextView profileMemoryValue;
    private TextView profileReadAheadValue;
    private TextView profilePreloadValue;
    private TextView profileConnectionsValue;
    private Switch applyPrivateProfileSwitch;
    private View applyPrivateProfileRow;
    private TextView applyProfileNowValue;
    private TextView cacheValue;
    private TextView preloadValue;
    private Switch autoFallbackSwitch;
    private TextView keepWarmValue;
    private TextView recentTorrentLimitValue;
    private TextView recentStreamsValue;

    private TextView addonsValue;
    private LinearLayout inlineAddonContainer;

    private TextView debridProviderValue;
    private TextView debridTokenValue;
    private TextView debridStatusValue;
    private Switch preferCachedSwitch;
    private Switch debridFallbackSwitch;

    private TextView maxResolutionValue;
    private TextView minPeersValue;
    private TextView maxFileValue;
    private TextView releasePreferenceValue;
    private TextView smartSourcesValue;

    private Switch onlineSubtitlesSwitch;
    private TextView autoSubtitleModeValue;
    private TextView subtitleLanguageValue;
    private TextView subtitleSecondaryValue;
    private TextView openSubtitlesStatusValue;
    private Switch ssaSwitch;

    private TextView audioLanguageValue;
    private TextView audioSecondaryValue;
    private Switch passthroughSwitch;

    private Switch mobileDataSwitch;
    private TextView parallelAddonsValue;

    private Switch automaticUpdatesSwitch;
    private TextView updateNetworkValue;
    private TextView updateStatusValue;
    private TextView updateCheckValue;

    private Switch verboseLogsSwitch;
    private Switch technicalSourceSwitch;
    private Switch keepTorrentsSwitch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        setContentView(buildPage());
        bindInitialValues();
        refreshServerStatus();

        StreamixUpdateManager.initialize(
                this
        );
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (
                StreamixRemoteManager.isTvDevice(
                        this
                )
        ) {
            StreamixRemoteManager.registerTvUiHost(
                    this
            );
        }

        RecentTorrentStore.maintenance(this);
        refreshValues();
        refreshAddonCount();
        renderInlineAddons();
        refreshServerStatus();

        /*
         * On phone, reconcile the switch with what the paired TV actually has.
         * This is read-only and never opens a TV confirmation dialog.
         */
        refreshRemoteTvEngineStatus();
    }

    @Override
    protected void onPause() {
        if (
                StreamixRemoteManager.isTvDevice(
                        this
                )
        ) {
            StreamixRemoteManager.unregisterTvUiHost(
                    this
            );
        }

        super.onPause();
    }

    // ================================================================
    // PAGE
    // ================================================================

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
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, 4, 0, dp(42));

        addPlaybackSection(content);
        addStreamingSection(content);
        addTorrentSection(content);
        addAddonsSection(content);
        addDebridSection(content);
        addSourcesSection(content);
        addSubtitlesSection(content);
        addAudioSection(content);
        addNetworkSection(content);
        addUpdatesSection(content);
        addDeveloperSection(content);
        addAboutSection(content);

        if (StreamixRemoteManager.isTvDevice(this)) {
            return buildTvPage(content);
        }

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

    // ================================================================
    // TV: categories on the left, one section at a time on the right
    // ================================================================
    private View sectionHeader(int icon, String title) {
        View header = sectionHeaderView(icon, title);
        header.setTag("section:" + title.charAt(0) + title.substring(1).toLowerCase(java.util.Locale.ROOT));
        return header;
    }

    private View buildTvPage(LinearLayout content) {
        final java.util.List<View> items = new java.util.ArrayList<View>();
        final java.util.List<LinearLayout> pages = new java.util.ArrayList<LinearLayout>();

        final LinearLayout nav = new LinearLayout(this) {
            @Override
            public void addFocusables(java.util.ArrayList<View> views, int direction, int mode) {
                if (!hasFocus()) {
                    for (View item : items) {
                        if (item.isSelected()) { views.add(item); return; }
                    }
                }
                super.addFocusables(views, direction, mode);
            }
        };
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(10), dp(10), dp(10), dp(10));

        final LinearLayout detail = new LinearLayout(this);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setPadding(0, 0, 0, dp(16));
        final TextView heading = tvText("", 20);
        heading.setPadding(dp(14), dp(16), dp(14), dp(10));
        final ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout page = null;
        while (content.getChildCount() > 0) {
            View child = content.getChildAt(0);
            content.removeViewAt(0);
            Object tag = child.getTag();
            if (tag instanceof String && ((String) tag).startsWith("section:")) {
                final String title = ((String) tag).substring(8);
                page = new LinearLayout(this);
                page.setOrientation(LinearLayout.VERTICAL);
                page.setVisibility(View.GONE);
                pages.add(page);
                detail.addView(page);

                final TextView item = tvText(title, 13);
                final int index = items.size();
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setPadding(dp(12), 0, dp(8), 0);
                item.setFocusable(true);
                item.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                    @Override
                    public void onFocusChange(View v, boolean focused) {
                        if (focused && !v.isSelected()) {
                            for (int i = 0; i < items.size(); i++) {
                                items.get(i).setSelected(i == index);
                                pages.get(i).setVisibility(i == index ? View.VISIBLE : View.GONE);
                                paintTvItem((TextView) items.get(i));
                            }
                            heading.setText(title);
                            scroll.scrollTo(0, 0);
                        }
                        paintTvItem(item);
                    }
                });
                items.add(item);
                paintTvItem(item);
                nav.addView(item, new LinearLayout.LayoutParams(-1, dp(34)));
            } else if (page != null) {
                page.addView(child);
            }
        }

        ScrollView navScroll = new ScrollView(this);
        navScroll.setVerticalScrollBarEnabled(false);
        navScroll.addView(nav);
        scroll.addView(detail);

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.addView(heading);
        right.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout panel = new LinearLayout(this);
        panel.setBackground(roundRect(0xFF141418, 12, BORDER));
        panel.addView(navScroll, new LinearLayout.LayoutParams(dp(200), -1));
        View line = new View(this);
        line.setBackgroundColor(BORDER);
        panel.addView(line, new LinearLayout.LayoutParams(dp(1), -1));
        panel.addView(right, new LinearLayout.LayoutParams(0, -1, 1f));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(48), dp(24), dp(48), dp(24));
        TextView title = tvText("Settings", 24);
        title.setPadding(dp(2), 0, 0, dp(12));
        root.addView(title);
        root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1f));

        if (android.os.Build.VERSION.SDK_INT >= 23) {
            /* Outline whichever control has focus, including rows added later. */
            root.getViewTreeObserver().addOnGlobalFocusChangeListener(
                    new android.view.ViewTreeObserver.OnGlobalFocusChangeListener() {
                @Override
                public void onGlobalFocusChanged(View old, View now) {
                    if (old != null) old.setForeground(null);
                    if (now == null || items.contains(now)) return;
                    android.graphics.drawable.GradientDrawable ring =
                            new android.graphics.drawable.GradientDrawable();
                    ring.setCornerRadius(dp(8));
                    ring.setColor(0x14FFFFFF);
                    ring.setStroke(dp(2), 0xFFFFFFFF);
                    now.setForeground(ring);
                }
            });
        }

        root.post(new Runnable() {
            @Override
            public void run() {
                if (!items.isEmpty()) items.get(0).requestFocus();
            }
        });
        return root;
    }

    private TextView tvText(String value, int sp) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(sp);
        text.setTextColor(0xFFF2F2F4);
        if (sp >= 20) text.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
        return text;
    }

    private void paintTvItem(TextView item) {
        boolean focused = item.isFocused();
        android.graphics.drawable.GradientDrawable fill = new android.graphics.drawable.GradientDrawable();
        fill.setCornerRadius(dp(6));
        fill.setColor(focused ? 0xFFFFFFFF : item.isSelected() ? 0x1AFFFFFF : 0);
        item.setBackground(fill);
        item.setTextColor(focused ? 0xFF111114 : item.isSelected() ? 0xFFFFFFFF : 0xFFB0B0B8);
        item.setPadding(dp(12), 0, dp(8), 0);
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

        FrameLayout.LayoutParams backIconParams = new FrameLayout.LayoutParams(
                dp(25),
                dp(25),
                Gravity.CENTER
        );
        backTouch.addView(back, backIconParams);

        backTouch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        header.addView(backTouch, new LinearLayout.LayoutParams(dp(48), dp(48)));

        TextView title = new TextView(this);
        title.setText("Settings");
        title.setTextColor(TEXT);
        title.setTextSize(23);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER_VERTICAL);

        header.addView(title, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f
        ));

        return header;
    }

    // ================================================================
    // SECTIONS
    // ================================================================

    private void addPlaybackSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_playback, "PLAYBACK"));

        LinearLayout card = card();

        SettingRow player = valueRow(
                R.drawable.ic_settings_player,
                "Default player",
                "Play inside Streamix or hand playback to another installed player.",
                StreamixSettings.labelPlayer(this)
        );
        defaultPlayerValue = player.value;
        player.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Default player",
                        new String[]{"Internal ExoPlayer", "External player"},
                        new String[]{StreamixSettings.PLAYER_INTERNAL, StreamixSettings.PLAYER_EXTERNAL},
                        StreamixSettings.getDefaultPlayer(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setDefaultPlayer(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, player.root, false);

        autoNextSwitch = settingsSwitch();
        View autoNext = switchRow(
                R.drawable.ic_settings_autoplay_next,
                "Auto-play next episode",
                "Automatically continue when an episode ends.",
                autoNextSwitch
        );
        addRow(card, autoNext, true);

        skipIntroSwitch = settingsSwitch();
        View skipIntro = switchRow(
                R.drawable.ic_settings_autoplay_next,
                "Skip intro button",
                "Learns a show's intro when you skip it in two episodes, then offers a Skip intro button.",
                skipIntroSwitch
        );
        addRow(card, skipIntro, true);

        if (StreamixRemoteManager.isTvDevice(this)) {
            watchNextSwitch = settingsSwitch();
            View watchNext = switchRow(
                    R.drawable.ic_settings_preload,
                    "Show on Android TV home",
                    "Adds Continue Watching to the Play Next row of the TV home screen. Not shown for Kids or PIN-protected profiles.",
                    watchNextSwitch
            );
            addRow(card, watchNext, true);
        }

        SettingRow seek = valueRow(
                R.drawable.ic_settings_seek,
                "Seek duration",
                "Amount skipped by rewind and forward controls.",
                "10 s"
        );
        seekValue = seek.value;
        seek.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Seek duration",
                        new String[]{"5 seconds", "10 seconds", "15 seconds", "30 seconds"},
                        new String[]{"5", "10", "15", "30"},
                        String.valueOf(StreamixSettings.getSeekSeconds(SettingsActivity.this)),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setSeekSeconds(
                                        SettingsActivity.this,
                                        Integer.parseInt(value)
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, seek.root, true);

        SettingRow playerTheme = valueRow(
                R.drawable.ic_settings_player,
                "Player style",
                "Choose how the video player looks. Applies the next time a video opens. Android TV always uses the standard style.",
                StreamixSettings.labelPlayerTheme(this)
        );
        playerThemeValue = playerTheme.value;
        playerTheme.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Player style",
                        StreamixSettings.playerThemeLabels(),
                        StreamixSettings.playerThemeIds(),
                        StreamixSettings.getPlayerTheme(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setPlayerTheme(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, playerTheme.root, true);

        final boolean tvBuffer = StreamixRemoteManager.isTvDevice(this);

        SettingRow bufferAhead = valueRow(
                R.drawable.ic_settings_preload,
                "Buffer ahead",
                tvBuffer
                        ? "How much video the player may prepare ahead. Android TV is limited to 30 seconds so the app does not run out of memory."
                        : "How much network video the internal player may prepare ahead. Paused playback can keep filling this reserve.",
                StreamixSettings.labelPlayerBufferAhead(this)
        );
        playerBufferAheadValue = bufferAhead.value;
        bufferAhead.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Buffer ahead",
                        tvBuffer
                                ? new String[]{"15 seconds", "30 seconds"}
                                : new String[]{
                                "15 seconds",
                                "30 seconds",
                                "1 minute",
                                "3 minutes",
                                "5 minutes"
                        },
                        tvBuffer
                                ? new String[]{"15", "30"}
                                : new String[]{
                                "15",
                                "30",
                                "60",
                                "180",
                                "300"
                        },
                        String.valueOf(
                                StreamixSettings.getEffectivePlayerBufferAheadSeconds(
                                        SettingsActivity.this
                                )
                        ),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setPlayerBufferAheadSeconds(
                                        SettingsActivity.this,
                                        Integer.parseInt(value)
                                );

                                refreshValues();

                                Toast.makeText(
                                        SettingsActivity.this,
                                        "Buffer-ahead limit saved. It applies to the next internal playback.",
                                        Toast.LENGTH_SHORT
                                ).show();
                            }
                        }
                );
            }
        });
        addRow(card, bufferAhead.root, true);

        addCard(content, card);
    }

    private void addStreamingSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_streaming, "STREAMING"));

        LinearLayout card = card();

        SettingRow engine = valueRow(
                R.drawable.ic_settings_engine,
                "Streaming engine",
                "Automatic, bundled TorrServer, private TorrServer or Debrid.",
                "Automatic"
        );
        engineValue = engine.value;
        engine.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Streaming engine",
                        new String[]{"Automatic", "Local TorrServer", "Private TorrServer", "Debrid"},
                        new String[]{
                                StreamixSettings.ENGINE_AUTOMATIC,
                                StreamixSettings.ENGINE_LOCAL,
                                StreamixSettings.ENGINE_PRIVATE,
                                StreamixSettings.ENGINE_DEBRID
                        },
                        StreamixSettings.getStreamingEngine(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                if (
                                        StreamixRemoteManager.isTvDevice(
                                                SettingsActivity.this
                                        )
                                ) {
                                    /*
                                     * A manual TV-side engine selection takes
                                     * control back from the phone override.
                                     */
                                    StreamixSettings.clearTvRemoteEngineOverride(
                                            SettingsActivity.this
                                    );
                                }

                                StreamixSettings.setStreamingEngine(SettingsActivity.this, value);
                                refreshValues();
                                refreshServerStatus();
                            }
                        }
                );
            }
        });
        addRow(card, engine.root, false);

        SettingRow status = valueRow(
                R.drawable.ic_settings_server_status,
                "Server status",
                "Tap to test the currently configured TorrServer.",
                "Checking…"
        );
        serverStatusValue = status.value;
        status.chevron.setVisibility(View.GONE);
        status.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshServerStatus();
            }
        });
        addRow(card, status.root, true);

        privateServerRow = valueRow(
                R.drawable.ic_settings_server_url,
                "Private TorrServer URL",
                "Use your own PC, NAS, VPS or another TorrServer instance.",
                "Not configured"
        );
        privateServerRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTextEditor(
                        "Private TorrServer",
                        "Example: http://192.168.1.20:8090",
                        StreamixSettings.getPrivateTorrServerUrl(SettingsActivity.this),
                        false,
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setPrivateTorrServerUrl(
                                        SettingsActivity.this,
                                        value
                                );
                                refreshValues();
                                refreshServerStatus();

                                resyncPrivateServerToTvIfEnabled();
                            }
                        }
                );
            }
        });
        addRow(card, privateServerRow.root, true);

        privateServerUserRow = valueRow(
                R.drawable.ic_settings_username,
                "Private server username",
                "Optional HTTP Basic Auth username.",
                "Not set"
        );
        privateServerUserRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTextEditor(
                        "Private server username",
                        "Leave empty when authentication is disabled",
                        StreamixSettings.getPrivateTorrServerUsername(SettingsActivity.this),
                        false,
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setPrivateTorrServerUsername(SettingsActivity.this, value);
                                refreshValues();
                                refreshServerStatus();

                                resyncPrivateServerToTvIfEnabled();
                            }
                        }
                );
            }
        });
        addRow(card, privateServerUserRow.root, true);

        privateServerPasswordRow = valueRow(
                R.drawable.ic_settings_password,
                "Private server password",
                "Optional HTTP Basic Auth password.",
                "Not set"
        );
        privateServerPasswordRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTextEditor(
                        "Private server password",
                        "Leave empty when authentication is disabled",
                        SecureTokenStore.getPrivateServerPassword(SettingsActivity.this),
                        true,
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                SecureTokenStore.setPrivateServerPassword(SettingsActivity.this, value);
                                refreshValues();
                                refreshServerStatus();

                                resyncPrivateServerToTvIfEnabled();
                            }
                        }
                );
            }
        });
        addRow(card, privateServerPasswordRow.root, true);

        usePrivateServerForTvSwitch =
                settingsSwitch();

        usePrivateServerForTvRow =
                switchRow(
                        R.drawable.ic_settings_tv_server,
                        "Use private server on TV",
                        "Premium • Apply this saved private TorrServer to your paired Streamix TV on the same local network.",
                        usePrivateServerForTvSwitch
                );

        addRow(
                card,
                usePrivateServerForTvRow,
                true
        );

        runBackgroundSwitch = settingsSwitch();
        View runBg = switchRow(
                R.drawable.ic_settings_background_server,
                "Run local server in background",
                "Keep the bundled TorrServer available while Streamix is in the background.",
                runBackgroundSwitch
        );
        addRow(card, runBg, true);

        addCard(content, card);
    }

    private void addTorrentSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_torrent, "TORRENT"));

        LinearLayout card = card();

        SettingRow profile = valueRow(
                R.drawable.ic_settings_torrent_profile,
                "Torrent profile",
                "Tunes Streamix startup plus TorrServer memory, read-ahead and peer connections.",
                "Default"
        );
        profileValue = profile.value;
        profile.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Torrent profile",
                        new String[]{"Soft", "Default", "Fast", "Ultra Fast"},
                        new String[]{
                                StreamixSettings.PROFILE_SOFT,
                                StreamixSettings.PROFILE_DEFAULT,
                                StreamixSettings.PROFILE_FAST,
                                StreamixSettings.PROFILE_ULTRA_FAST
                        },
                        StreamixSettings.getTorrentProfile(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setTorrentProfile(
                                        SettingsActivity.this,
                                        value
                                );

                                TorrServerProfileManager.markPending(
                                        SettingsActivity.this
                                );

                                refreshValues();
                                applyTorrentProfile(false);
                            }
                        }
                );
            }
        });
        addRow(card, profile.root, false);

        View tuningPanel =
                buildTorrentTuningPanel();
        addRow(card, tuningPanel, true);

        applyPrivateProfileSwitch = settingsSwitch();
        applyPrivateProfileRow = switchRow(
                R.drawable.ic_settings_tune_private,
                "Apply profile to private TorrServer",
                "Off by default. Streamix may tune a private server only while it is idle.",
                applyPrivateProfileSwitch
        );
        addRow(card, applyPrivateProfileRow, true);

        SettingRow applyNow = valueRow(
                R.drawable.ic_settings_apply,
                "Apply torrent profile now",
                "Checks the server first. Active torrents are never interrupted.",
                "Apply"
        );
        applyProfileNowValue = applyNow.value;
        applyNow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                applyTorrentProfile(true);
            }
        });
        addRow(card, applyNow.root, true);

        SettingRow cache = valueRow(
                R.drawable.ic_settings_storage_cache,
                "Player persistent cache",
                "Internal player only. Keeps reusable Media3 stream bytes on this device.",
                "No persistent cache"
        );
        cacheValue = cache.value;
        cache.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Player persistent cache",
                        new String[]{
                                "No persistent cache",
                                "512 MB",
                                "1 GB",
                                "2 GB",
                                "5 GB",
                                "10 GB"
                        },
                        new String[]{
                                "0",
                                "512",
                                "1024",
                                "2048",
                                "5120",
                                "10240"
                        },
                        String.valueOf(
                                StreamixSettings.getCacheMb(
                                        SettingsActivity.this
                                )
                        ),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                int mb =
                                        Integer.parseInt(value);

                                StreamixSettings.setCacheMb(
                                        SettingsActivity.this,
                                        mb
                                );

                                refreshValues();

                                Toast.makeText(
                                        SettingsActivity.this,
                                        mb <= 0
                                                ?
                                        "Player persistent cache disabled."
                                                :
                                        "Player cache size saved. It applies to the next internal playback.",
                                        Toast.LENGTH_SHORT
                                ).show();
                            }
                        }
                );
            }
        });
        addRow(card, cache.root, true);

        SettingRow preload = valueRow(
                R.drawable.ic_settings_preload,
                "Preload while browsing",
                "Prepare a likely source while the Details page is open.",
                "Wi-Fi only"
        );
        preloadValue = preload.value;
        preload.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Preload while browsing",
                        new String[]{"Never", "Wi-Fi only", "Always"},
                        new String[]{
                                StreamixSettings.PRELOAD_NEVER,
                                StreamixSettings.PRELOAD_WIFI,
                                StreamixSettings.PRELOAD_ALWAYS
                        },
                        StreamixSettings.getPreloadMode(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setPreloadMode(
                                        SettingsActivity.this,
                                        value
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, preload.root, true);

        autoFallbackSwitch = settingsSwitch();
        View fallback = switchRow(
                R.drawable.ic_settings_fallback,
                "Automatic source fallback",
                "Try another ranked source when the current swarm stalls.",
                autoFallbackSwitch
        );
        addRow(card, fallback, true);

        keepTorrentsSwitch = settingsSwitch();
        View keepRecent = switchRow(
                R.drawable.ic_settings_history,
                "Keep recent torrents",
                "Save streams you actually play so repeat playback can reopen faster.",
                keepTorrentsSwitch
        );
        addRow(card, keepRecent, true);

        SettingRow keepWarm = valueRow(
                R.drawable.ic_settings_keep_warm,
                "Keep warm after playback",
                "Leave the last swarm connected briefly, then unload it while keeping TorrServer history.",
                "30 minutes"
        );
        keepWarmValue = keepWarm.value;
        keepWarm.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Keep warm after playback",
                        new String[]{"Off", "5 minutes", "15 minutes", "30 minutes", "1 hour", "2 hours"},
                        new String[]{"0", "5", "15", "30", "60", "120"},
                        String.valueOf(StreamixSettings.getKeepWarmMinutes(SettingsActivity.this)),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setKeepWarmMinutes(
                                        SettingsActivity.this,
                                        Integer.parseInt(value)
                                );
                                RecentTorrentStore.maintenance(SettingsActivity.this);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, keepWarm.root, true);

        SettingRow recentLimit = valueRow(
                R.drawable.ic_settings_history_limit,
                "Recent torrent limit",
                "Maximum Streamix-owned history entries kept for fast reopening.",
                "15 streams"
        );
        recentTorrentLimitValue = recentLimit.value;
        recentLimit.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Recent torrent limit",
                        new String[]{"5 streams", "10 streams", "15 streams", "25 streams", "50 streams"},
                        new String[]{"5", "10", "15", "25", "50"},
                        String.valueOf(StreamixSettings.getRecentTorrentLimit(SettingsActivity.this)),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setRecentTorrentLimit(
                                        SettingsActivity.this,
                                        Integer.parseInt(value)
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, recentLimit.root, true);

        SettingRow recent = valueRow(
                R.drawable.ic_settings_recent_streams,
                "Recent streams",
                "View or remove torrents Streamix kept after successful playback.",
                "Empty"
        );
        recentStreamsValue = recent.value;
        recent.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(
                        new Intent(
                                SettingsActivity.this,
                                RecentTorrentsActivity.class
                        )
                );
            }
        });
        addRow(card, recent.root, true);

        addCard(content, card);
    }

    private void addAddonsSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_addons, "ADD-ONS"));

        LinearLayout card = card();

        inlineAddonContainer = new LinearLayout(this);
        inlineAddonContainer.setOrientation(LinearLayout.VERTICAL);
        card.addView(inlineAddonContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        SettingRow addons = valueRow(
                R.drawable.ic_settings_addon_manage,
                "Manage streaming add-ons",
                "Install, update, configure or remove providers.",
                "0 installed"
        );
        addonsValue = addons.value;
        addons.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(
                        SettingsActivity.this,
                        AddonManagerActivity.class
                ));
            }
        });
        addRow(card, addons.root, true);

        addCard(content, card);
        renderInlineAddons();
    }

    private void renderInlineAddons() {
        if (inlineAddonContainer == null) return;

        inlineAddonContainer.removeAllViews();
        JSONArray addons = AddonStore.getAll(this);

        int rendered = 0;
        for (int i = 0; i < addons.length(); i++) {
            final JSONObject entry = addons.optJSONObject(i);
            if (entry == null) continue;

            JSONObject manifest = entry.optJSONObject("manifest");
            if (manifest == null) continue;

            final String manifestUrl = entry.optString("manifestUrl", "").trim();
            if (manifestUrl.isEmpty()) continue;

            String name = manifest.optString("name", "Playback provider").trim();
            if (name.isEmpty()) name = "Playback provider";

            final Switch toggle = settingsSwitch();
            toggle.setChecked(entry.optBoolean("enabled", true));

            View row = switchRow(
                    R.drawable.ic_settings_addon_provider,
                    name,
                    "Playback provider",
                    toggle
            );

            toggle.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    AddonStore.setEnabled(SettingsActivity.this, manifestUrl, isChecked);
                    refreshAddonCount();
                }
            });

            addRow(inlineAddonContainer, row, rendered > 0);
            rendered++;
        }

        if (rendered == 0) {
            LinearLayout empty = baseRow(
                    R.drawable.ic_settings_add,
                    "No streaming add-ons",
                    "Open Manage add-ons below to install your first provider."
            );
            inlineAddonContainer.addView(empty);
        }
    }

    private void addDebridSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_debrid, "DEBRID"));

        LinearLayout card = card();

        SettingRow provider = valueRow(
                R.drawable.ic_settings_debrid_provider,
                "Debrid provider",
                "Use a supported Debrid service for cached/direct playback.",
                "Off"
        );
        debridProviderValue = provider.value;
        provider.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Debrid provider",
                        new String[]{"Off", "Real-Debrid"},
                        new String[]{
                                StreamixSettings.DEBRID_OFF,
                                StreamixSettings.DEBRID_REAL
                        },
                        StreamixSettings.getDebridProvider(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setDebridProvider(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, provider.root, false);

        SettingRow token = valueRow(
                R.drawable.ic_settings_api_key,
                "API token",
                "Stored encrypted with Android Keystore on modern Android.",
                "Not configured"
        );
        debridTokenValue = token.value;
        token.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTextEditor(
                        "Debrid API token",
                        "Paste your private API token",
                        SecureTokenStore.getDebridToken(SettingsActivity.this),
                        true,
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                SecureTokenStore.setDebridToken(
                                        SettingsActivity.this,
                                        value
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, token.root, true);

        SettingRow debridStatus = valueRow(
                R.drawable.ic_settings_test_connection,
                "Test Debrid account",
                "Checks your token and premium account status with the provider.",
                "Test"
        );
        debridStatusValue = debridStatus.value;
        debridStatus.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testDebridAccount();
            }
        });
        addRow(card, debridStatus.root, true);

        preferCachedSwitch = settingsSwitch();
        View cached = switchRow(
                R.drawable.ic_settings_cached,
                "Prefer cached torrents",
                "Prefer instantly available Debrid-cached results.",
                preferCachedSwitch
        );
        addRow(card, cached, true);

        debridFallbackSwitch = settingsSwitch();
        View p2p = switchRow(
                R.drawable.ic_settings_p2p,
                "Fallback to P2P",
                "Use TorrServer when Debrid does not have a usable result.",
                debridFallbackSwitch
        );
        addRow(card, p2p, true);

        addCard(content, card);
    }

    private void addSourcesSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_sources, "SOURCE PREFERENCES"));

        LinearLayout card = card();

        SettingRow maxRes = valueRow(
                R.drawable.ic_settings_resolution,
                "Maximum resolution",
                "Limit automatic source selection to a preferred ceiling.",
                "Automatic"
        );
        maxResolutionValue = maxRes.value;
        maxRes.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Maximum resolution",
                        new String[]{"Automatic", "4K", "1080p", "720p", "480p"},
                        new String[]{"auto", "2160", "1080", "720", "480"},
                        StreamixSettings.getMaxResolution(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setMaxResolution(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, maxRes.root, false);

        SettingRow peers = valueRow(
                R.drawable.ic_settings_peers,
                "Minimum peers",
                "Avoid weak torrents when peer information is available.",
                "3"
        );
        minPeersValue = peers.value;
        peers.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Minimum peers",
                        new String[]{"No minimum", "1 peer", "3 peers", "5 peers", "10 peers", "20 peers"},
                        new String[]{"0", "1", "3", "5", "10", "20"},
                        String.valueOf(StreamixSettings.getMinimumPeers(SettingsActivity.this)),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setMinimumPeers(
                                        SettingsActivity.this,
                                        Integer.parseInt(value)
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, peers.root, true);

        SettingRow size = valueRow(
                R.drawable.ic_settings_file_size,
                "Maximum file size",
                "Useful on mobile data or devices with slower storage.",
                "Unlimited"
        );
        maxFileValue = size.value;
        size.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Maximum file size",
                        new String[]{"Unlimited", "2 GB", "5 GB", "10 GB", "20 GB", "40 GB"},
                        new String[]{"0", "2", "5", "10", "20", "40"},
                        String.valueOf(StreamixSettings.getMaxFileGb(SettingsActivity.this)),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setMaxFileGb(
                                        SettingsActivity.this,
                                        Integer.parseInt(value)
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, size.root, true);

        SettingRow pref = valueRow(
                R.drawable.ic_settings_rank,
                "Source preference",
                "Bias ranking toward quality, size or stronger swarms.",
                "Balanced"
        );
        releasePreferenceValue = pref.value;
        pref.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Source preference",
                        new String[]{"Balanced", "Prefer WEB-DL", "Prefer BluRay", "Prefer smaller files", "Prefer more peers"},
                        new String[]{"balanced", "webdl", "bluray", "small", "seeded"},
                        StreamixSettings.getReleasePreference(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setReleasePreference(
                                        SettingsActivity.this,
                                        value
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, pref.root, true);

        SettingRow smart = valueRow(
                R.drawable.ic_settings_network,
                "Smart sources on slow internet",
                "Prefer smaller, steadier sources when your connection is weak.",
                "Automatic"
        );
        smartSourcesValue = smart.value;
        smart.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Smart sources on slow internet",
                        new String[]{"Automatic", "Always prefer smaller", "Off"},
                        new String[]{
                                StreamixSettings.SMART_SOURCES_AUTO,
                                StreamixSettings.SMART_SOURCES_ALWAYS,
                                StreamixSettings.SMART_SOURCES_OFF
                        },
                        StreamixSettings.getSmartSourcesMode(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setSmartSourcesMode(
                                        SettingsActivity.this,
                                        value
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, smart.root, true);

        addCard(content, card);
    }

    private void addSubtitlesSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_subtitles, "SUBTITLES"));

        LinearLayout card = card();

        onlineSubtitlesSwitch = settingsSwitch();
        View onlineSubtitles = switchRow(
                R.drawable.ic_settings_subtitles_online,
                "Online subtitles",
                "Use Streamix's built-in OpenSubtitles provider through Stremio. No account or API key required.",
                onlineSubtitlesSwitch
        );
        addRow(card, onlineSubtitles, false);

        SettingRow automatic = valueRow(
                R.drawable.ic_settings_subtitles_auto,
                "Automatic subtitle download",
                "Download subtitles automatically when a suitable subtitle is not already available.",
                "Off"
        );
        autoSubtitleModeValue = automatic.value;
        automatic.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Automatic subtitle download",
                        new String[]{
                                "Off",
                                "When no subtitles exist",
                                "When preferred language is missing",
                                "Always download preferred"
                        },
                        new String[]{
                                StreamixSettings.AUTO_SUBTITLE_OFF,
                                StreamixSettings.AUTO_SUBTITLE_IF_NONE,
                                StreamixSettings.AUTO_SUBTITLE_IF_PREFERRED_MISSING,
                                StreamixSettings.AUTO_SUBTITLE_ALWAYS
                        },
                        StreamixSettings.getAutoSubtitleMode(SettingsActivity.this),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setAutoSubtitleMode(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, automatic.root, true);

        SettingRow primary = valueRow(
                R.drawable.ic_settings_subtitles_primary,
                "Preferred language",
                "Primary language used by the player and automatic subtitle downloads.",
                "English"
        );
        subtitleLanguageValue = primary.value;
        primary.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLanguageChoice(
                        "Preferred subtitle language",
                        StreamixSettings.getSubtitleLanguage(SettingsActivity.this),
                        false,
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setSubtitleLanguage(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, primary.root, true);

        SettingRow secondary = valueRow(
                R.drawable.ic_settings_subtitles_secondary,
                "Secondary language",
                "Fallback language used when the preferred language has no result.",
                "None"
        );
        subtitleSecondaryValue = secondary.value;
        secondary.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLanguageChoice(
                        "Secondary subtitle language",
                        StreamixSettings.getSubtitleSecondary(SettingsActivity.this),
                        true,
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setSubtitleSecondary(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, secondary.root, true);

        SettingRow provider = valueRow(
                R.drawable.ic_settings_subtitles_provider,
                "Subtitle provider",
                "Built-in OpenSubtitles provider through Stremio. Tap to test availability.",
                "OpenSubtitles"
        );
        openSubtitlesStatusValue = provider.value;
        provider.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testOpenSubtitlesConfiguration();
            }
        });
        addRow(card, provider.root, true);

        ssaSwitch = settingsSwitch();
        View ssa = switchRow(
                R.drawable.ic_settings_subtitles_style,
                "SSA / ASS subtitles",
                "Enable advanced styled subtitle formats.",
                ssaSwitch
        );
        addRow(card, ssa, true);

        addCard(content, card);
    }

    private void addAudioSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_audio, "AUDIO"));

        LinearLayout card = card();

        SettingRow primary = valueRow(
                R.drawable.ic_settings_audio_language,
                "Preferred language",
                "Primary audio language.",
                "English"
        );
        audioLanguageValue = primary.value;
        primary.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLanguageChoice(
                        "Preferred audio language",
                        StreamixSettings.getAudioLanguage(SettingsActivity.this),
                        false,
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setAudioLanguage(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, primary.root, false);

        SettingRow secondary = valueRow(
                R.drawable.ic_settings_audio_fallback,
                "Secondary language",
                "Fallback audio language.",
                "None"
        );
        audioSecondaryValue = secondary.value;
        secondary.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLanguageChoice(
                        "Secondary audio language",
                        StreamixSettings.getAudioSecondary(SettingsActivity.this),
                        true,
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setAudioSecondary(SettingsActivity.this, value);
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, secondary.root, true);

        passthroughSwitch = settingsSwitch();
        View passthrough = switchRow(
                R.drawable.ic_settings_passthrough,
                "Audio passthrough",
                "Prefer passing supported surround formats to the TV or receiver.",
                passthroughSwitch
        );
        addRow(card, passthrough, true);

        addCard(content, card);
    }

    private void addNetworkSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_network, "NETWORK"));

        LinearLayout card = card();

        mobileDataSwitch = settingsSwitch();
        View mobile = switchRow(
                R.drawable.ic_settings_mobile_data,
                "Allow mobile-data streaming",
                "Disable to stop Streamix starting torrent playback on cellular data.",
                mobileDataSwitch
        );
        addRow(card, mobile, false);

        SettingRow parallel = valueRow(
                R.drawable.ic_settings_parallel,
                "Parallel add-on requests",
                "How many playback providers Streamix may query at once.",
                "4"
        );
        parallelAddonsValue = parallel.value;
        parallel.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showChoice(
                        "Parallel add-on requests",
                        new String[]{"1 provider", "2 providers", "4 providers", "6 providers", "8 providers"},
                        new String[]{"1", "2", "4", "6", "8"},
                        String.valueOf(StreamixSettings.getParallelAddonRequests(SettingsActivity.this)),
                        new ValueCallback() {
                            @Override
                            public void onValue(String value) {
                                StreamixSettings.setParallelAddonRequests(
                                        SettingsActivity.this,
                                        Integer.parseInt(value)
                                );
                                refreshValues();
                            }
                        }
                );
            }
        });
        addRow(card, parallel.root, true);

        addCard(content, card);
    }

    private void addUpdatesSection(
            LinearLayout content) {

        content.addView(
                sectionHeader(
                        R.drawable.ic_settings_refresh,
                        "APP UPDATES"
                )
        );

        LinearLayout card =
                card();

        automaticUpdatesSwitch =
                settingsSwitch();

        View automatic =
                switchRow(
                        R.drawable.ic_settings_auto_update,
                        "Automatic updates",
                        "Check for and download verified Streamix updates in the background. Enabled by default.",
                        automaticUpdatesSwitch
                );

        addRow(
                card,
                automatic,
                false
        );

        SettingRow network =
                valueRow(
                        R.drawable.ic_settings_update_network,
                        "Download updates",
                        "Choose whether background APK downloads require an unmetered connection.",
                        StreamixSettings.labelUpdateNetwork(this)
                );

        updateNetworkValue =
                network.value;

        network.root.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View v) {

                        showChoice(
                                "Download updates",
                                new String[]{
                                        "Wi-Fi / unmetered",
                                        "Wi-Fi + mobile data"
                                },
                                new String[]{
                                        StreamixSettings.UPDATE_NETWORK_WIFI,
                                        StreamixSettings.UPDATE_NETWORK_ANY
                                },
                                StreamixSettings.getUpdateNetwork(
                                        SettingsActivity.this
                                ),
                                new ValueCallback() {
                                    @Override
                                    public void onValue(
                                            String value) {

                                        StreamixSettings.setUpdateNetwork(
                                                SettingsActivity.this,
                                                value
                                        );

                                        StreamixUpdateManager.schedulePeriodicCheck(
                                                SettingsActivity.this
                                        );

                                        refreshValues();
                                    }
                                }
                        );
                    }
                }
        );

        addRow(
                card,
                network.root,
                true
        );

        SettingRow status =
                valueRow(
                        R.drawable.ic_settings_update_status,
                        "Update status",
                        StreamixUpdateManager.getLastCheckLabel(this),
                        StreamixUpdateManager.getStatusLabel(this)
                );

        updateStatusValue =
                status.value;

        status.root.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View v) {

                        if (
                                StreamixUpdateManager.isUpdateReady(
                                        SettingsActivity.this
                                )
                        ) {
                            StreamixUpdateManager.openInstaller(
                                    SettingsActivity.this
                            );
                        } else {
                            manualCheckForUpdates();
                        }
                    }
                }
        );

        addRow(
                card,
                status.root,
                true
        );

        SettingRow tvUpdate = valueRow(R.drawable.ic_settings_check_update, "Update TV",
                "Send this phone's version to your paired TV.", "Send");
        tvUpdate.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                org.mayweb.streamix.remote.TvAppUpdate.check(SettingsActivity.this, true);
            }
        });
        addRow(card, tvUpdate.root, false);
        if (StreamixRemoteManager.isTvDevice(this)) {
            tvUpdate.root.setVisibility(View.GONE);
        }

        SettingRow check =
                valueRow(
                        R.drawable.ic_settings_check_update,
                        "Check for updates",
                        "Check now. If a newer verified build exists, Streamix starts the download in the background.",
                        "Check"
                );

        updateCheckValue =
                check.value;

        check.root.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View v) {

                        manualCheckForUpdates();
                    }
                }
        );

        addRow(
                card,
                check.root,
                true
        );

        addCard(
                content,
                card
        );
    }


    private void manualCheckForUpdates() {

        /*
         * If Streamix already has a verified newer APK, never contact the
         * updater again just because the user tapped Check. Open the installer
         * immediately instead of downloading the same version twice.
         */
        if (StreamixUpdateManager.isUpdateReady(this)) {
            if (updateCheckValue != null) {
                updateCheckValue.setText("Install");
                updateCheckValue.setTextColor(ACCENT);
            }

            StreamixUpdateManager.openInstaller(this);
            return;
        }

        if (updateCheckValue != null) {
            updateCheckValue.setText(
                    "Checking…"
            );

            updateCheckValue.setTextColor(
                    MUTED
            );
        }

        if (updateStatusValue != null) {
            updateStatusValue.setText(
                    "Checking…"
            );
        }

        StreamixUpdateManager.checkForUpdates(
                this,
                true,
                new StreamixUpdateManager.Callback() {
                    @Override
                    public void onComplete(
                            StreamixUpdateManager.Result result) {

                        if (
                                isFinishing()
                                        ||
                                isDestroyed()
                        ) {
                            return;
                        }

                        refreshValues();

                        if (updateCheckValue != null) {
                            updateCheckValue.setText(
                                    StreamixUpdateManager.isUpdateReady(
                                            SettingsActivity.this
                                    )
                                            ?
                                    "Install"
                                            :
                                    "Check"
                            );

                            updateCheckValue.setTextColor(
                                    StreamixUpdateManager.isUpdateReady(
                                            SettingsActivity.this
                                    )
                                            ?
                                    ACCENT
                                            :
                                    VALUE
                            );
                        }

                        if (
                                result != null
                                        &&
                                result.success
                        ) {
                            Toast.makeText(
                                    SettingsActivity.this,
                                    result.message,
                                    Toast.LENGTH_LONG
                            ).show();

                            if (
                                    result.updateReady
                            ) {
                                StreamixUpdateManager.openInstaller(
                                        SettingsActivity.this
                                );
                            }

                            return;
                        }

                        String message =
                                result == null
                                        ?
                                "Unable to check for updates."
                                        :
                                result.message;

                        Toast.makeText(
                                SettingsActivity.this,
                                message,
                                Toast.LENGTH_LONG
                        ).show();
                    }
                }
        );
    }


    private void addDeveloperSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_developer, "DEVELOPER"));

        LinearLayout card = card();

        SettingRow open = valueRow(
                R.drawable.ic_settings_external_link,
                "Open TorrServer frontend",
                "View active torrents, peer speed and server state in your browser.",
                "Open"
        );
        open.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openTorrServer();
            }
        });
        addRow(card, open.root, false);

        SettingRow restart = valueRow(
                R.drawable.ic_settings_restart_server,
                "Restart local TorrServer",
                "Use when the bundled local server becomes unresponsive.",
                "Restart"
        );
        restart.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restartTorrServer();
            }
        });
        addRow(card, restart.root, true);

        SettingRow notificationDiagnostics = valueRow(
                R.drawable.ic_settings_logs,
                "Notification diagnostics",
                "Find out why admin notifications may not arrive, re-register this device, or send a test notification.",
                "Open"
        );
        notificationDiagnostics.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                org.mayweb.streamix.StreamixFcmManager.showDiagnosticsDialog(SettingsActivity.this);
            }
        });
        addRow(card, notificationDiagnostics.root, true);

        verboseLogsSwitch = settingsSwitch();
        View verbose = switchRow(
                R.drawable.ic_settings_logs,
                "Verbose streaming logs",
                "Include extra resolver, source and TorrServer diagnostics.",
                verboseLogsSwitch
        );
        addRow(card, verbose, true);

        technicalSourceSwitch = settingsSwitch();
        View technical = switchRow(
                R.drawable.ic_settings_technical,
                "Show technical source info",
                "Expose hash, provider and file-index details in developer views.",
                technicalSourceSwitch
        );
        addRow(card, technical, true);

        SettingRow reset = valueRow(
                R.drawable.ic_settings_warning,
                "Reset Streamix settings",
                "Restore defaults without removing installed add-ons.",
                "Reset"
        );
        reset.value.setTextColor(ERROR);
        reset.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmReset();
            }
        });
        addRow(card, reset.root, true);

        addCard(content, card);
    }

    private void addAboutSection(LinearLayout content) {
        content.addView(sectionHeader(R.drawable.ic_settings_about, "ABOUT"));

        LinearLayout card = card();

        SettingRow app = valueRow(
                R.drawable.ic_settings_app_info,
                "Streamix version",
                "",
                getAppVersion()
        );
        app.chevron.setVisibility(View.GONE);
        addRow(card, app.root, false);

        SettingRow server = valueRow(
                R.drawable.ic_settings_server_info,
                "TorrServer version",
                "Bundled local streaming engine.",
                "MatriX.150"
        );
        server.chevron.setVisibility(View.GONE);
        addRow(card, server.root, true);

        addCard(content, card);
    }

    // ================================================================
    // INITIAL / REFRESH
    // ================================================================

    private void bindInitialValues() {
        autoNextSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setAutoNext(SettingsActivity.this, value);
            }
        });

        skipIntroSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setSkipIntroEnabled(SettingsActivity.this, value);
            }
        });

        if (watchNextSwitch != null) {
            watchNextSwitch.setOnCheckedChangeListener(new CheckedListener() {
                @Override
                public void changed(boolean value) {
                    StreamixSettings.setWatchNextEnabled(SettingsActivity.this, value);
                    org.mayweb.streamix.StreamixWatchNext.syncAsync(SettingsActivity.this);
                }
            });
        }

        usePrivateServerForTvSwitch.setOnCheckedChangeListener(
                new CheckedListener() {
                    @Override
                    public void changed(
                            boolean value) {

                        requestTvEngineChange(
                                value,
                                false
                        );
                    }
                }
        );

        runBackgroundSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setRunServerInBackground(SettingsActivity.this, value);
                if (value) {
                    TorrServerManager.ensureRunning(SettingsActivity.this);
                } else {
                    TorrServerManager.stop(SettingsActivity.this);
                }
            }
        });

        applyPrivateProfileSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setApplyProfileToPrivateTorrServer(
                        SettingsActivity.this,
                        value
                );

                TorrServerProfileManager.markPending(
                        SettingsActivity.this
                );

                refreshValues();

                if (value) {
                    applyTorrentProfile(false);
                }
            }
        });

        autoFallbackSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setAutoSourceFallback(SettingsActivity.this, value);
            }
        });

        preferCachedSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setPreferDebridCached(SettingsActivity.this, value);
            }
        });

        debridFallbackSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setDebridFallbackP2p(SettingsActivity.this, value);
            }
        });

        onlineSubtitlesSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setOnlineSubtitlesEnabled(SettingsActivity.this, value);
                refreshValues();
            }
        });

        ssaSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setSsaAssEnabled(SettingsActivity.this, value);
            }
        });

        passthroughSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setAudioPassthrough(SettingsActivity.this, value);
            }
        });

        mobileDataSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setMobileDataAllowed(SettingsActivity.this, value);
            }
        });

        automaticUpdatesSwitch.setOnCheckedChangeListener(
                new CheckedListener() {
                    @Override
                    public void changed(
                            boolean value) {

                        StreamixSettings.setAutomaticUpdatesEnabled(
                                SettingsActivity.this,
                                value
                        );

                        if (value) {
                            StreamixUpdateManager.schedulePeriodicCheck(
                                    SettingsActivity.this
                            );

                            StreamixUpdateManager.checkIfDueInBackground(
                                    SettingsActivity.this
                            );

                        } else {
                            StreamixUpdateManager.cancelPeriodicCheck(
                                    SettingsActivity.this
                            );
                        }

                        refreshValues();
                    }
                }
        );

        verboseLogsSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setVerboseLogs(SettingsActivity.this, value);
            }
        });

        technicalSourceSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setShowTechnicalSource(SettingsActivity.this, value);
            }
        });

        keepTorrentsSwitch.setOnCheckedChangeListener(new CheckedListener() {
            @Override
            public void changed(boolean value) {
                StreamixSettings.setKeepRecentTorrents(
                        SettingsActivity.this,
                        value
                );
                RecentTorrentStore.maintenance(SettingsActivity.this);
                refreshValues();
            }
        });

        refreshValues();
    }

    private void refreshValues() {
        defaultPlayerValue.setText(StreamixSettings.labelPlayer(this));
        setCheckedSilently(autoNextSwitch, StreamixSettings.isAutoNext(this));
        setCheckedSilently(skipIntroSwitch, StreamixSettings.isSkipIntroEnabled(this));
        if (watchNextSwitch != null) {
            setCheckedSilently(watchNextSwitch, StreamixSettings.isWatchNextEnabled(this));
        }
        seekValue.setText(StreamixSettings.getSeekSeconds(this) + " s");
        if (playerThemeValue != null) {
            playerThemeValue.setText(StreamixSettings.labelPlayerTheme(this));
        }
        if (playerBufferAheadValue != null) {
            playerBufferAheadValue.setText(
                    StreamixSettings.labelPlayerBufferAhead(this)
            );
        }

        engineValue.setText(StreamixSettings.labelEngine(this));
        privateServerRow.value.setText(
                StreamixSettings.getPrivateTorrServerUrl(this).isEmpty()
                        ? "Not configured"
                        : StreamixSettings.getPrivateTorrServerUrl(this)
        );
        boolean showPrivateServer =
                StreamixSettings.ENGINE_PRIVATE.equals(
                        StreamixSettings.getStreamingEngine(this)
                )
                || StreamixSettings.ENGINE_AUTOMATIC.equals(
                        StreamixSettings.getStreamingEngine(this)
                );

        privateServerRow.root.setVisibility(showPrivateServer ? View.VISIBLE : View.GONE);
        privateServerUserRow.root.setVisibility(showPrivateServer ? View.VISIBLE : View.GONE);
        privateServerPasswordRow.root.setVisibility(showPrivateServer ? View.VISIBLE : View.GONE);

        String serverUser = StreamixSettings.getPrivateTorrServerUsername(this);
        privateServerUserRow.value.setText(serverUser.isEmpty() ? "Not set" : serverUser);
        privateServerPasswordRow.value.setText(
                SecureTokenStore.getPrivateServerPassword(this).isEmpty()
                        ? "Not set"
                        : "••••••••"
        );

        if (usePrivateServerForTvRow != null) {
            usePrivateServerForTvRow.setVisibility(
                    StreamixRemoteManager.isTvDevice(this)
                            ? View.GONE
                            : View.VISIBLE
            );
        }

        if (usePrivateServerForTvSwitch != null) {
            setCheckedSilently(
                    usePrivateServerForTvSwitch,
                    StreamixSettings.isUsePrivateServerForTv(
                            this
                    )
            );

            usePrivateServerForTvSwitch.setEnabled(
                    !tvEngineControlBusy
            );

            usePrivateServerForTvSwitch.setAlpha(
                    tvEngineControlBusy
                            ? 0.55f
                            : 1f
            );
        }

        setCheckedSilently(runBackgroundSwitch, StreamixSettings.isRunServerInBackground(this));

        profileValue.setText(StreamixSettings.labelProfile(this));

        refreshTorrentTuningPanel();

        boolean showPrivateProfileControl =
                StreamixSettings.shouldUsePrivateTorrServer(this);

        if (applyPrivateProfileRow != null) {
            applyPrivateProfileRow.setVisibility(
                    showPrivateProfileControl
                            ?
                    View.VISIBLE
                            :
                    View.GONE
            );
        }

        if (applyPrivateProfileSwitch != null) {
            setCheckedSilently(
                    applyPrivateProfileSwitch,
                    StreamixSettings.isApplyProfileToPrivateTorrServer(this)
            );
        }

        cacheValue.setText(StreamixSettings.labelCache(this));
        preloadValue.setText(StreamixSettings.labelPreload(this));
        setCheckedSilently(autoFallbackSwitch, StreamixSettings.isAutoSourceFallback(this));

        setCheckedSilently(
                keepTorrentsSwitch,
                StreamixSettings.isKeepRecentTorrents(this)
        );

        if (keepWarmValue != null) {
            keepWarmValue.setText(
                    StreamixSettings.labelKeepWarm(this)
            );
        }

        if (recentTorrentLimitValue != null) {
            recentTorrentLimitValue.setText(
                    StreamixSettings.labelRecentTorrentLimit(this)
            );
        }

        if (recentStreamsValue != null) {
            int count = RecentTorrentStore.count(this);
            recentStreamsValue.setText(
                    count <= 0
                            ? "Empty"
                            : count + (count == 1 ? " stream" : " streams")
            );
        }

        refreshAddonCount();

        debridProviderValue.setText(StreamixSettings.labelDebrid(this));
        debridTokenValue.setText(
                SecureTokenStore.hasDebridToken(this)
                        ? "••••••••••••"
                        : "Not configured"
        );

        if (debridStatusValue != null && !SecureTokenStore.hasDebridToken(this)) {
            debridStatusValue.setText("Add token");
            debridStatusValue.setTextColor(MUTED);
        }
        setCheckedSilently(preferCachedSwitch, StreamixSettings.isPreferDebridCached(this));
        setCheckedSilently(debridFallbackSwitch, StreamixSettings.isDebridFallbackP2p(this));

        maxResolutionValue.setText(StreamixSettings.labelResolution(this));
        int peers = StreamixSettings.getMinimumPeers(this);
        minPeersValue.setText(peers <= 0 ? "No minimum" : String.valueOf(peers));
        maxFileValue.setText(StreamixSettings.labelMaxFile(this));
        releasePreferenceValue.setText(StreamixSettings.labelReleasePreference(this));
        if (smartSourcesValue != null) {
            smartSourcesValue.setText(StreamixSettings.labelSmartSources(this));
        }

        setCheckedSilently(
                onlineSubtitlesSwitch,
                StreamixSettings.isOnlineSubtitlesEnabled(this)
        );
        autoSubtitleModeValue.setText(StreamixSettings.labelAutoSubtitleMode(this));
        subtitleLanguageValue.setText(StreamixSettings.getSubtitleLanguage(this));
        subtitleSecondaryValue.setText(StreamixSettings.getSubtitleSecondary(this));

        if (StreamixSettings.isOnlineSubtitlesEnabled(this)) {
            openSubtitlesStatusValue.setText("OpenSubtitles");
            openSubtitlesStatusValue.setTextColor(ONLINE);
        } else {
            openSubtitlesStatusValue.setText("Disabled");
            openSubtitlesStatusValue.setTextColor(MUTED);
        }

        setCheckedSilently(ssaSwitch, StreamixSettings.isSsaAssEnabled(this));

        audioLanguageValue.setText(StreamixSettings.getAudioLanguage(this));
        audioSecondaryValue.setText(StreamixSettings.getAudioSecondary(this));
        setCheckedSilently(passthroughSwitch, StreamixSettings.isAudioPassthrough(this));

        setCheckedSilently(mobileDataSwitch, StreamixSettings.isMobileDataAllowed(this));
        parallelAddonsValue.setText(String.valueOf(StreamixSettings.getParallelAddonRequests(this)));

        if (automaticUpdatesSwitch != null) {
            setCheckedSilently(
                    automaticUpdatesSwitch,
                    StreamixSettings.isAutomaticUpdatesEnabled(this)
            );
        }

        if (updateNetworkValue != null) {
            updateNetworkValue.setText(
                    StreamixSettings.labelUpdateNetwork(this)
            );
        }

        if (updateStatusValue != null) {
            updateStatusValue.setText(
                    StreamixUpdateManager.getStatusLabel(this)
            );
        }

        if (updateCheckValue != null) {
            boolean ready =
                    StreamixUpdateManager.isUpdateReady(this);

            updateCheckValue.setText(
                    ready
                            ?
                    "Install"
                            :
                    "Check"
            );

            updateCheckValue.setTextColor(
                    ready
                            ?
                    ACCENT
                            :
                    VALUE
            );
        }

        setCheckedSilently(verboseLogsSwitch, StreamixSettings.isVerboseLogs(this));
        setCheckedSilently(technicalSourceSwitch, StreamixSettings.isShowTechnicalSource(this));
    }

    private void refreshAddonCount() {
        if (addonsValue == null) return;
        int count = AddonStore.count(this);
        addonsValue.setText(count + " installed");
    }

    private void applyTorrentProfile(
            boolean forceVerify) {

        boolean privateServer =
                StreamixSettings.shouldUsePrivateTorrServer(
                        this
                );

        if (
                privateServer
                        &&
                !StreamixSettings.isApplyProfileToPrivateTorrServer(
                        this
                )
        ) {

            Toast.makeText(
                    this,
                    "Profile saved. Enable “Apply profile to private TorrServer” if you want Streamix to tune that server.",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        if (applyProfileNowValue != null) {
            applyProfileNowValue.setText("Checking…");
            applyProfileNowValue.setTextColor(MUTED);
        }

        TorrServerProfileManager.applyConfiguredProfileAsync(
                this,
                forceVerify,
                new TorrServerProfileManager.Callback() {
                    @Override
                    public void onComplete(
                            TorrServerProfileManager.Result result) {

                        if (isFinishing() || isDestroyed()) {
                            return;
                        }

                        if (applyProfileNowValue != null) {
                            applyProfileNowValue.setText("Apply");
                            applyProfileNowValue.setTextColor(VALUE);
                        }

                        int status =
                                result.getStatus();

                        if (
                                status
                                        ==
                                TorrServerProfileManager.STATUS_APPLIED
                        ) {

                            Toast.makeText(
                                    SettingsActivity.this,
                                    result.getMessage(),
                                    Toast.LENGTH_LONG
                            ).show();

                            refreshServerStatus();
                            return;
                        }

                        if (
                                status
                                        ==
                                TorrServerProfileManager.STATUS_ALREADY_APPLIED
                        ) {

                            Toast.makeText(
                                    SettingsActivity.this,
                                    "This torrent profile is already active on TorrServer.",
                                    Toast.LENGTH_SHORT
                            ).show();

                            return;
                        }

                        Toast.makeText(
                                SettingsActivity.this,
                                result.getMessage(),
                                Toast.LENGTH_LONG
                        ).show();
                    }
                }
        );
    }


    // ================================================================
    // PREMIUM TV PRIVATE ENGINE CONTROL
    // ================================================================

    private void refreshRemoteTvEngineStatus() {
        if (
                StreamixRemoteManager.isTvDevice(
                        this
                )
                        ||
                tvEngineControlBusy
        ) {
            return;
        }

        if (
                !StreamixEntitlementManager.isPremiumVerified(
                        this
                )
        ) {
            return;
        }

        final StreamixRemoteDevice tv =
                StreamixRemoteManager.getSelectedTv(
                        this
                );

        if (
                tv == null
                        ||
                !tv.hasPairing()
                        ||
                !tv.hasEndpoint()
        ) {
            return;
        }

        StreamixRemoteClient.getTvEngineStatus(
                this,
                tv,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(
                            JSONObject response) {

                        if (
                                isFinishing()
                                        ||
                                isDestroyed()
                        ) {
                            return;
                        }

                        String mode =
                                response.optString(
                                        "engine_mode",
                                        StreamixSettings.TV_REMOTE_ENGINE_NONE
                                );

                        boolean privateEnabled =
                                StreamixSettings.TV_REMOTE_ENGINE_PRIVATE.equals(
                                        mode
                                )
                                        &&
                                response.optBoolean(
                                        "private_enabled",
                                        true
                                );

                        StreamixSettings.setUsePrivateServerForTv(
                                SettingsActivity.this,
                                privateEnabled
                        );

                        if (usePrivateServerForTvSwitch != null) {
                            setCheckedSilently(
                                    usePrivateServerForTvSwitch,
                                    privateEnabled
                            );
                        }
                    }

                    @Override
                    public void onError(
                            String message) {
                        /*
                         * Offline TV: keep the last confirmed phone-side state.
                         * The switch is never changed merely because the TV is
                         * temporarily unreachable.
                         */
                    }
                }
        );
    }


    private void requestTvEngineChange(
            final boolean usePrivate,
            final boolean resyncExistingPrivate) {

        if (tvEngineControlBusy) {
            refreshValues();
            return;
        }

        final boolean previousState =
                StreamixSettings.isUsePrivateServerForTv(
                        this
                );

        /*
         * Do not show the requested state until the TV itself accepts it.
         */
        if (usePrivateServerForTvSwitch != null) {
            setCheckedSilently(
                    usePrivateServerForTvSwitch,
                    previousState
            );
        }

        if (
                StreamixRemoteManager.isTvDevice(
                        this
                )
        ) {
            return;
        }

        if (
                !StreamixSession.isLoggedIn(
                        this
                )
        ) {
            showTvEnginePremiumRequired(
                    "Sign in to use this Premium Remote TV feature."
            );
            return;
        }

        tvEngineControlBusy =
                true;

        refreshValues();

        StreamixEntitlementManager.refresh(
                this,
                true,
                new StreamixEntitlementManager.Callback() {
                    @Override
                    public void onResult(
                            boolean premium,
                            boolean verified,
                            String message) {

                        if (
                                isFinishing()
                                        ||
                                isDestroyed()
                        ) {
                            tvEngineControlBusy =
                                    false;
                            return;
                        }

                        if (!verified) {
                            tvEngineControlBusy =
                                    false;

                            refreshValues();

                            Toast.makeText(
                                    SettingsActivity.this,
                                    message == null
                                            || message.trim().isEmpty()
                                            ? "Unable to verify your Premium subscription."
                                            : message.trim(),
                                    Toast.LENGTH_LONG
                            ).show();

                            return;
                        }

                        if (!premium) {
                            tvEngineControlBusy =
                                    false;

                            StreamixSettings.setUsePrivateServerForTv(
                                    SettingsActivity.this,
                                    false
                            );

                            refreshValues();

                            showTvEnginePremiumRequired(
                                    "Use private server on TV is available with Streamix Premium."
                            );

                            return;
                        }

                        sendTvEngineChangeAfterPremiumCheck(
                                usePrivate,
                                previousState,
                                resyncExistingPrivate
                        );
                    }
                }
        );
    }


    private void sendTvEngineChangeAfterPremiumCheck(
            final boolean usePrivate,
            final boolean previousState,
            final boolean resyncExistingPrivate) {

        final String privateUrl =
                StreamixSettings.getPrivateTorrServerUrl(
                        this
                );

        if (
                usePrivate
                        &&
                privateUrl.isEmpty()
        ) {
            tvEngineControlBusy =
                    false;

            refreshValues();

            Toast.makeText(
                    this,
                    "Set your Private TorrServer URL first.",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        final StreamixRemoteDevice tv =
                StreamixRemoteManager.getSelectedTv(
                        this
                );

        if (
                tv == null
                        ||
                !tv.hasPairing()
                        ||
                !tv.hasEndpoint()
        ) {
            tvEngineControlBusy =
                    false;

            refreshValues();

            Toast.makeText(
                    this,
                    "Connect to your Streamix TV first. Both devices must be on the same local network.",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        final StreamixRemoteEngineConfig config;

        if (usePrivate) {
            config =
                    StreamixRemoteEngineConfig.privateServer(
                            privateUrl,
                            StreamixSettings.getPrivateTorrServerUsername(
                                    this
                            ),
                            SecureTokenStore.getPrivateServerPassword(
                                    this
                            )
                    );
        } else {
            config =
                    StreamixRemoteEngineConfig.bundledServer();
        }

        Toast.makeText(
                this,
                usePrivate
                        ? "Confirm the private TorrServer change on your TV."
                        : "Confirm the bundled TorrServer change on your TV.",
                Toast.LENGTH_LONG
        ).show();

        StreamixRemoteClient.sendTvEngineConfig(
                this,
                tv,
                config,
                new StreamixRemoteClient.Callback() {
                    @Override
                    public void onSuccess(
                            JSONObject response) {

                        tvEngineControlBusy =
                                false;

                        if (
                                isFinishing()
                                        ||
                                isDestroyed()
                        ) {
                            return;
                        }

                        boolean applied =
                                response.optBoolean(
                                        "applied",
                                        false
                                );

                        boolean declined =
                                response.optBoolean(
                                        "declined",
                                        false
                                );

                        if (applied) {
                            StreamixSettings.setUsePrivateServerForTv(
                                    SettingsActivity.this,
                                    usePrivate
                            );

                            refreshValues();

                            Toast.makeText(
                                    SettingsActivity.this,
                                    usePrivate
                                            ? "Private TorrServer applied to your TV."
                                            : "Your TV is now using the bundled TorrServer.",
                                    Toast.LENGTH_LONG
                            ).show();

                            return;
                        }

                        /*
                         * A resync may be declined while the TV still has the
                         * previous private configuration. Preserve the switch
                         * in that case because private mode itself is still on.
                         */
                        if (!resyncExistingPrivate) {
                            StreamixSettings.setUsePrivateServerForTv(
                                    SettingsActivity.this,
                                    previousState
                            );
                        }

                        refreshValues();

                        Toast.makeText(
                                SettingsActivity.this,
                                declined
                                        ? "The TV kept its current streaming engine."
                                        : response.optString(
                                                "message",
                                                "The engine change was not applied."
                                        ),
                                Toast.LENGTH_LONG
                        ).show();
                    }

                    @Override
                    public void onError(
                            String message) {

                        tvEngineControlBusy =
                                false;

                        if (
                                isFinishing()
                                        ||
                                isDestroyed()
                        ) {
                            return;
                        }

                        StreamixSettings.setUsePrivateServerForTv(
                                SettingsActivity.this,
                                previousState
                        );

                        refreshValues();

                        Toast.makeText(
                                SettingsActivity.this,
                                message == null
                                        || message.trim().isEmpty()
                                        ? "Unable to reach your TV. Make sure both devices are on the same network."
                                        : message.trim(),
                                Toast.LENGTH_LONG
                        ).show();
                    }
                }
        );
    }


    private void resyncPrivateServerToTvIfEnabled() {
        if (
                StreamixRemoteManager.isTvDevice(
                        this
                )
        ) {
            return;
        }

        if (
                StreamixSettings.isUsePrivateServerForTv(
                        this
                )
        ) {
            requestTvEngineChange(
                    true,
                    true
            );
        }
    }


    private void showTvEnginePremiumRequired(
            String messageText) {

        final Dialog dialog =
                createBottomDialog();

        LinearLayout root =
                dialogRoot();

        LinearLayout header =
                new LinearLayout(
                        this
                );

        header.setOrientation(
                LinearLayout.HORIZONTAL
        );

        header.setGravity(
                Gravity.CENTER_VERTICAL
        );

        ImageView icon =
                new ImageView(
                        this
                );

        icon.setImageResource(
                R.drawable.ic_settings_tune
        );

        icon.setColorFilter(
                ACCENT
        );

        icon.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        header.addView(
                icon,
                new LinearLayout.LayoutParams(
                        dp(30),
                        dp(30)
                )
        );

        TextView title =
                dialogTitle(
                        "Streamix Premium"
                );

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );

        titleParams.leftMargin =
                dp(12);

        header.addView(
                title,
                titleParams
        );

        root.addView(
                header
        );

        TextView message =
                new TextView(
                        this
                );

        message.setText(
                messageText == null
                        ?
                "This Remote TV feature requires Streamix Premium."
                        :
                messageText
        );

        message.setTextColor(
                VALUE
        );

        message.setTextSize(
                14f
        );

        LinearLayout.LayoutParams messageParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        messageParams.topMargin =
                dp(16);

        root.addView(
                message,
                messageParams
        );

        TextView close =
                dialogAction(
                        "Close",
                        true
                );

        close.setGravity(
                Gravity.CENTER
        );

        LinearLayout.LayoutParams closeParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        closeParams.topMargin =
                dp(20);

        root.addView(
                close,
                closeParams
        );

        close.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dialog.dismiss();
                    }
                }
        );

        dialog.setContentView(
                root
        );

        showBottomDialog(
                dialog
        );
    }


    // ================================================================
    // SERVER
    // ================================================================

    private void refreshServerStatus() {
        if (serverStatusValue == null) return;

        serverStatusValue.setText("Checking…");
        serverStatusValue.setTextColor(MUTED);

        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {

                final TorrServerFileResolver.ServerProbe probe =
                        new TorrServerFileResolver(
                                SettingsActivity.this
                        ).probeCapabilities();

                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;

                        if (
                                probe.isOnline()
                                        &&
                                probe.isApiReady()
                        ) {

                            serverStatusValue.setText(
                                    "Online • "
                                            +
                                    probe.getLatencyMs()
                                            +
                                    " ms • API ready"
                            );

                            serverStatusValue.setTextColor(
                                    ONLINE
                            );

                            return;
                        }

                        if (probe.isOnline()) {

                            String apiState =
                                    probe.getApiHttpCode() > 0
                                            ?
                                    "API HTTP "
                                            +
                                    probe.getApiHttpCode()
                                            :
                                    "API unavailable";

                            serverStatusValue.setText(
                                    "Online • "
                                            +
                                    apiState
                            );

                            serverStatusValue.setTextColor(
                                    ERROR
                            );

                            return;
                        }

                        serverStatusValue.setText(
                                "Offline"
                        );

                        serverStatusValue.setTextColor(
                                ERROR
                        );
                    }
                });
            }
        });

        thread.setName(
                "StreamixSettingsTorrServerProbe"
        );

        thread.start();
    }


    private void restartTorrServer() {
        Toast.makeText(this, "Restarting local TorrServer…", Toast.LENGTH_SHORT).show();
        TorrServerManager.stop(this);

        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                TorrServerManager.ensureRunning(SettingsActivity.this);

                mainHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        refreshServerStatus();
                    }
                }, 1400L);
            }
        }, 900L);
    }

    private void openTorrServer() {
        try {
            startActivity(new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(StreamixSettings.getTorrServerBaseUrl(this))
            ));
        } catch (Exception ignored) {
            Toast.makeText(this, "Unable to open TorrServer frontend.", Toast.LENGTH_SHORT).show();
        }
    }

    private void testDebridAccount() {
        if (debridStatusValue == null) return;

        if (!StreamixSettings.DEBRID_REAL.equals(StreamixSettings.getDebridProvider(this))) {
            debridStatusValue.setText("Real-Debrid only");
            debridStatusValue.setTextColor(MUTED);
            Toast.makeText(
                    this,
                    "Real-Debrid is the provider wired for testing in this build.",
                    Toast.LENGTH_LONG
            ).show();
            return;
        }

        final String token = SecureTokenStore.getDebridToken(this);
        if (token.trim().isEmpty()) {
            debridStatusValue.setText("Add token");
            debridStatusValue.setTextColor(ERROR);
            return;
        }

        debridStatusValue.setText("Checking…");
        debridStatusValue.setTextColor(MUTED);

        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final RealDebridClient.Account account =
                            new RealDebridClient(token).getAccount();

                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;

                            String label = account.username;
                            if (label == null || label.trim().isEmpty()) label = "Connected";

                            debridStatusValue.setText(
                                    account.premium
                                            ? label + " • Premium"
                                            : label + " • " + account.type
                            );
                            debridStatusValue.setTextColor(account.premium ? ONLINE : ACCENT);
                        }
                    });
                } catch (final Exception error) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            debridStatusValue.setText("Connection failed");
                            debridStatusValue.setTextColor(ERROR);
                            Toast.makeText(
                                    SettingsActivity.this,
                                    error.getMessage() == null ? "Real-Debrid connection failed." : error.getMessage(),
                                    Toast.LENGTH_LONG
                            ).show();
                        }
                    });
                }
            }
        });
        thread.setName("StreamixRealDebridTest");
        thread.start();
    }

    private void testOpenSubtitlesConfiguration() {
        if (openSubtitlesStatusValue != null) {
            openSubtitlesStatusValue.setText("Checking…");
            openSubtitlesStatusValue.setTextColor(MUTED);
        }

        OpenSubtitlesClient.testConfiguration(
                this,
                new OpenSubtitlesClient.TestCallback() {
                    @Override
                    public void onResult(boolean success, String message) {
                        if (isFinishing() || isDestroyed()) return;

                        if (openSubtitlesStatusValue != null) {
                            openSubtitlesStatusValue.setText(success ? "Ready" : "Unavailable");
                            openSubtitlesStatusValue.setTextColor(success ? ONLINE : ERROR);
                        }

                        Toast.makeText(
                                SettingsActivity.this,
                                message,
                                success ? Toast.LENGTH_SHORT : Toast.LENGTH_LONG
                        ).show();
                    }
                }
        );
    }

    // ================================================================
    // CHOICE DIALOG
    // ================================================================

    private void showChoice(
            String title,
            String[] labels,
            String[] values,
            String selected,
            final ValueCallback callback) {

        if (labels == null || values == null || labels.length != values.length) return;

        final Dialog dialog = createBottomDialog();
        LinearLayout root = dialogRoot();
        root.addView(dialogTitle(title));

        for (int i = 0; i < labels.length; i++) {
            final String value = values[i];

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), 0, dp(6), 0);
            row.setMinimumHeight(dp(56));
            row.setClickable(true);

            TextView label = new TextView(this);
            label.setText(labels[i]);
            label.setTextSize(16);
            label.setTextColor(value.equals(selected) ? ACCENT : TEXT);
            row.addView(label, new LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
            ));

            if (value.equals(selected)) {
                ImageView check = new ImageView(this);
                check.setImageResource(R.drawable.ic_settings_check);
                check.setColorFilter(ACCENT);
                row.addView(check, new LinearLayout.LayoutParams(dp(22), dp(22)));
            }

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    callback.onValue(value);
                    dialog.dismiss();
                }
            });

            root.addView(row);

            if (i < labels.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(BORDER);
                root.addView(divider, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(1)
                ));
            }
        }

        dialog.setContentView(root);
        showBottomDialog(dialog);
    }

    private void showLanguageChoice(
            String title,
            String selected,
            boolean includeNone,
            ValueCallback callback) {

        String[] standard = new String[]{
                "English", "Spanish", "French", "German", "Portuguese",
                "Italian", "Dutch", "Russian", "Polish", "Turkish",
                "Arabic", "Hindi", "Indonesian", "Japanese", "Korean",
                "Chinese", "Vietnamese"
        };

        if (!includeNone) {
            showChoice(title, standard, standard, selected, callback);
            return;
        }

        String[] withNone = new String[standard.length + 1];
        withNone[0] = "None";
        System.arraycopy(standard, 0, withNone, 1, standard.length);
        showChoice(title, withNone, withNone, selected, callback);
    }

    // ================================================================
    // TEXT EDITOR
    // ================================================================

    private void showTextEditor(
            String title,
            String hint,
            String current,
            boolean secret,
            final ValueCallback callback) {

        final Dialog dialog = createBottomDialog();
        LinearLayout root = dialogRoot();
        root.addView(dialogTitle(title));

        final LinearLayout inputShell = new LinearLayout(this);
        inputShell.setOrientation(LinearLayout.HORIZONTAL);
        inputShell.setGravity(Gravity.CENTER_VERTICAL);
        inputShell.setPadding(dp(14), dp(3), dp(8), dp(3));
        inputShell.setBackground(roundRect(Color.rgb(22, 22, 28), 13, Color.rgb(48, 48, 58)));

        final EditText input = new EditText(this);
        input.setText(current == null ? "" : current);
        input.setHint(hint);
        input.setTextColor(TEXT);
        input.setHintTextColor(MUTED);
        input.setTextSize(14);
        input.setSingleLine(true);
        input.setBackgroundColor(Color.TRANSPARENT);

        if (secret) {
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        } else {
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        }

        inputShell.addView(input, new LinearLayout.LayoutParams(
                0,
                dp(52),
                1f
        ));

        if (secret) {
            final ImageView eye = new ImageView(this);
            eye.setImageResource(R.drawable.ic_settings_eye);
            eye.setColorFilter(VALUE);
            eye.setPadding(dp(8), dp(8), dp(8), dp(8));

            eye.setOnClickListener(new View.OnClickListener() {
                private boolean visible = false;

                @Override
                public void onClick(View v) {
                    visible = !visible;

                    input.setInputType(
                            InputType.TYPE_CLASS_TEXT
                                    | (visible
                                    ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                                    : InputType.TYPE_TEXT_VARIATION_PASSWORD)
                    );

                    eye.setImageResource(
                            visible
                                    ? R.drawable.ic_settings_eye_off
                                    : R.drawable.ic_settings_eye
                    );

                    input.setSelection(input.length());
                }
            });

            inputShell.addView(eye, new LinearLayout.LayoutParams(dp(44), dp(44)));
        }

        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        inputParams.topMargin = dp(18);
        root.addView(inputShell, inputParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);

        TextView cancel = dialogAction("Cancel", false);
        TextView save = dialogAction("Save", true);

        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });

        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                callback.onValue(input.getText().toString());
                dialog.dismiss();
            }
        });

        actions.addView(cancel);

        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        saveParams.leftMargin = dp(10);
        actions.addView(save, saveParams);

        LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        actionsParams.topMargin = dp(18);
        root.addView(actions, actionsParams);

        dialog.setContentView(root);
        showBottomDialog(dialog);
        input.requestFocus();
    }

    // ================================================================
    // RESET
    // ================================================================

    private void confirmReset() {
        final Dialog dialog = createBottomDialog();
        LinearLayout root = dialogRoot();

        root.addView(dialogTitle("Reset Streamix settings?"));

        TextView message = new TextView(this);
        message.setText(
                "Playback, streaming, source, subtitle, audio and developer settings will return to defaults. Installed add-ons are not removed."
        );
        message.setTextColor(VALUE);
        message.setTextSize(14);

        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        messageParams.topMargin = dp(12);
        root.addView(message, messageParams);

        TextView reset = dialogAction("Reset settings", true);
        reset.setGravity(Gravity.CENTER);

        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        resetParams.topMargin = dp(20);
        root.addView(reset, resetParams);

        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                StreamixSettings.resetAll(SettingsActivity.this);
                refreshValues();
                refreshServerStatus();
                dialog.dismiss();
            }
        });

        dialog.setContentView(root);
        showBottomDialog(dialog);
    }

    // ================================================================
    // VIEW BUILDERS
    // ================================================================

    private View sectionHeaderView(int iconRes, String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), 0, dp(18), 0);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
        );
        params.topMargin = dp(10);
        row.setLayoutParams(params);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(MUTED);
        row.addView(icon, new LinearLayout.LayoutParams(dp(19), dp(19)));

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(MUTED);
        label.setTextSize(13);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        labelParams.leftMargin = dp(11);
        row.addView(label, labelParams);

        return row;
    }

    private View buildTorrentTuningPanel() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.TOP);
        root.setPadding(
                dp(16),
                dp(14),
                dp(14),
                dp(14)
        );

        ImageView icon = new ImageView(this);
        icon.setImageResource(
                R.drawable.ic_settings_server
        );
        icon.setColorFilter(
                Color.rgb(218, 218, 224)
        );
        icon.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE
        );

        LinearLayout.LayoutParams iconParams =
                new LinearLayout.LayoutParams(
                        dp(22),
                        dp(22)
                );
        iconParams.topMargin = dp(2);
        root.addView(icon, iconParams);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(
                LinearLayout.VERTICAL
        );

        LinearLayout.LayoutParams contentParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );
        contentParams.leftMargin = dp(14);
        root.addView(content, contentParams);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(
                LinearLayout.HORIZONTAL
        );
        titleRow.setGravity(
                Gravity.CENTER_VERTICAL
        );

        TextView title = new TextView(this);
        title.setText("Server tuning");
        title.setTextColor(TEXT);
        title.setTextSize(15);
        title.setTypeface(
                Typeface.DEFAULT,
                Typeface.NORMAL
        );

        titleRow.addView(
                title,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                )
        );

        profileTuningProfileValue =
                new TextView(this);
        profileTuningProfileValue.setText("Default");
        profileTuningProfileValue.setTextColor(ACCENT);
        profileTuningProfileValue.setTextSize(12);
        profileTuningProfileValue.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );
        profileTuningProfileValue.setGravity(
                Gravity.END
        );

        titleRow.addView(
                profileTuningProfileValue,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        content.addView(
                titleRow,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        TextView subtitle = new TextView(this);
        subtitle.setText(
                "Performance values Streamix applies to TorrServer."
        );
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(12);
        subtitle.setPadding(
                0,
                dp(3),
                0,
                0
        );

        content.addView(
                subtitle,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        LinearLayout metrics =
                new LinearLayout(this);
        metrics.setOrientation(
                LinearLayout.VERTICAL
        );
        metrics.setPadding(
                dp(12),
                dp(4),
                dp(12),
                dp(4)
        );
        metrics.setBackground(
                roundRect(
                        Color.rgb(22, 22, 28),
                        12,
                        Color.rgb(37, 37, 45)
                )
        );

        LinearLayout.LayoutParams metricsParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        metricsParams.topMargin = dp(12);

        profileMemoryValue =
                addTuningMetric(
                        metrics,
                        "Memory cache",
                        "64 MB",
                        false
                );

        profileReadAheadValue =
                addTuningMetric(
                        metrics,
                        "Read-ahead",
                        "95%",
                        true
                );

        profilePreloadValue =
                addTuningMetric(
                        metrics,
                        "Preload cache",
                        "50%",
                        true
                );

        profileConnectionsValue =
                addTuningMetric(
                        metrics,
                        "Peer connections",
                        "25",
                        true
                );

        content.addView(
                metrics,
                metricsParams
        );

        return root;
    }


    private TextView addTuningMetric(
            LinearLayout container,
            String label,
            String value,
            boolean dividerBefore) {

        if (dividerBefore) {
            View divider = new View(this);
            divider.setBackgroundColor(
                    Color.rgb(36, 36, 43)
            );

            LinearLayout.LayoutParams dividerParams =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            dp(1)
                    );

            container.addView(
                    divider,
                    dividerParams
            );
        }

        LinearLayout row =
                new LinearLayout(this);
        row.setOrientation(
                LinearLayout.HORIZONTAL
        );
        row.setGravity(
                Gravity.CENTER_VERTICAL
        );
        row.setPadding(
                0,
                dp(9),
                0,
                dp(9)
        );

        TextView labelView =
                new TextView(this);
        labelView.setText(label);
        labelView.setTextColor(
                Color.rgb(170, 170, 178)
        );
        labelView.setTextSize(12.5f);
        labelView.setMaxLines(1);

        row.addView(
                labelView,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                )
        );

        TextView valueView =
                new TextView(this);
        valueView.setText(value);
        valueView.setTextColor(TEXT);
        valueView.setTextSize(12.5f);
        valueView.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );
        valueView.setGravity(
                Gravity.END
        );
        valueView.setMaxLines(1);

        row.addView(
                valueView,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        container.addView(
                row,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        return valueView;
    }


    private void refreshTorrentTuningPanel() {
        String profile =
                StreamixSettings.getTorrentProfile(this);

        String profileLabel;
        String memory;
        String readAhead;
        String preload;
        String connections;

        if (
                StreamixSettings.PROFILE_SOFT.equals(
                        profile
                )
        ) {
            profileLabel = "Soft";
            memory = "32 MB";
            readAhead = "70%";
            preload = "25%";
            connections = "20";

        } else if (
                StreamixSettings.PROFILE_FAST.equals(
                        profile
                )
        ) {
            profileLabel = "Fast";
            memory = "96 MB";
            readAhead = "100%";
            preload = "65%";
            connections = "40";

        } else if (
                StreamixSettings.PROFILE_ULTRA_FAST.equals(
                        profile
                )
        ) {
            profileLabel = "Ultra Fast";
            memory = "128 MB";
            readAhead = "100%";
            preload = "80%";
            connections = "60";

        } else {
            profileLabel = "Default";
            memory = "64 MB";
            readAhead = "95%";
            preload = "50%";
            connections = "25";
        }

        if (profileTuningProfileValue != null) {
            profileTuningProfileValue.setText(
                    profileLabel
            );
        }

        if (profileMemoryValue != null) {
            profileMemoryValue.setText(
                    memory
            );
        }

        if (profileReadAheadValue != null) {
            profileReadAheadValue.setText(
                    readAhead
            );
        }

        if (profilePreloadValue != null) {
            profilePreloadValue.setText(
                    preload
            );
        }

        if (profileConnectionsValue != null) {
            profileConnectionsValue.setText(
                    connections
            );
        }
    }


    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(CARD, 15, BORDER));
        return card;
    }

    private void addCard(LinearLayout content, LinearLayout card) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        params.leftMargin = dp(14);
        params.rightMargin = dp(14);
        content.addView(card, params);
    }

    private void addRow(LinearLayout card, View row, boolean dividerBefore) {
        if (dividerBefore) {
            View divider = new View(this);
            divider.setBackgroundColor(BORDER);

            LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(1)
            );
            dividerParams.leftMargin = dp(52);
            card.addView(divider, dividerParams);
        }

        card.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
    }

    private SettingRow valueRow(
            int iconRes,
            String title,
            String subtitle,
            String valueText) {

        SettingShell shell = settingShell(iconRes, title, subtitle);
        LinearLayout root = shell.root;
        root.setClickable(true);
        root.setFocusable(true);

        TextView value = new TextView(this);
        value.setText(valueText);
        value.setTextColor(VALUE);
        value.setTextSize(13);
        value.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        value.setMaxLines(1);
        value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        value.setMaxWidth(dp(isWideSettingsLayout() ? 220 : 132));

        LinearLayout.LayoutParams valueParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        valueParams.leftMargin = dp(10);
        shell.topRow.addView(value, valueParams);

        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_settings_chevron_right);
        chevron.setColorFilter(Color.rgb(100, 100, 108));
        chevron.setScaleType(ImageView.ScaleType.CENTER_INSIDE);

        LinearLayout.LayoutParams chevronParams = new LinearLayout.LayoutParams(dp(18), dp(18));
        chevronParams.leftMargin = dp(7);
        shell.topRow.addView(chevron, chevronParams);

        return new SettingRow(root, value, chevron);
    }

    private View switchRow(
            int iconRes,
            String title,
            String subtitle,
            Switch switchView) {

        SettingShell shell = settingShell(iconRes, title, subtitle);

        LinearLayout.LayoutParams switchParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        switchParams.leftMargin = dp(10);
        shell.topRow.addView(switchView, switchParams);

        return shell.root;
    }

    private LinearLayout baseRow(
            int iconRes,
            String title,
            String subtitle) {

        return settingShell(iconRes, title, subtitle).root;
    }

    private SettingShell settingShell(
            int iconRes,
            String title,
            String subtitle) {

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.TOP);
        root.setPadding(dp(16), dp(14), dp(12), dp(14));
        root.setMinimumHeight(dp(72));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(Color.rgb(218, 218, 224));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);

        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(22), dp(22));
        iconParams.topMargin = dp(2);
        root.addView(icon, iconParams);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        );
        contentParams.leftMargin = dp(14);
        root.addView(content, contentParams);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(TEXT);
        titleView.setTextSize(15);
        titleView.setMaxLines(2);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);

        topRow.addView(titleView, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
        ));

        content.addView(topRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        if (subtitle != null && !subtitle.trim().isEmpty()) {
            TextView subtitleView = new TextView(this);
            subtitleView.setText(subtitle);
            subtitleView.setTextColor(MUTED);
            subtitleView.setTextSize(12);
            subtitleView.setMaxLines(3);
            subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            subtitleView.setPadding(0, dp(4), 0, 0);

            content.addView(subtitleView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));
        }

        return new SettingShell(root, topRow);
    }

    private boolean isWideSettingsLayout() {
        int smallest = getResources().getConfiguration().smallestScreenWidthDp;
        return StreamixRemoteManager.isTvDevice(this) || smallest >= 600;
    }

    private Switch settingsSwitch() {
        Switch view = new Switch(this);
        view.setShowText(false);

        int[][] states = new int[][]{
                new int[]{android.R.attr.state_checked},
                new int[]{}
        };

        int[] thumbColors = new int[]{
                Color.WHITE,
                Color.rgb(180, 180, 188)
        };

        int[] trackColors = new int[]{
                ACCENT,
                Color.rgb(55, 55, 64)
        };

        view.setThumbTintList(new ColorStateList(states, thumbColors));
        view.setTrackTintList(new ColorStateList(states, trackColors));
        return view;
    }

    private void setCheckedSilently(Switch view, boolean checked) {
        Object tag = view.getTag();
        view.setTag("refresh");
        view.setChecked(checked);
        view.setTag(tag);
    }

    private abstract class CheckedListener implements CompoundButton.OnCheckedChangeListener {
        @Override
        public final void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
            if ("refresh".equals(buttonView.getTag())) return;
            changed(isChecked);
        }

        public abstract void changed(boolean value);
    }

    // ================================================================
    // DIALOG BUILDERS
    // ================================================================

    private Dialog createBottomDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dialog;
    }

    private LinearLayout dialogRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(20), dp(22), dp(28));
        root.setBackground(roundRectTop(Color.rgb(20, 20, 25), 25, BORDER));
        return root;
    }

    private TextView dialogTitle(String title) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextColor(TEXT);
        view.setTextSize(20);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private TextView dialogAction(String text, boolean accent) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(14);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(18), dp(12), dp(18), dp(12));
        view.setTextColor(accent ? Color.rgb(20, 20, 20) : TEXT);
        view.setBackground(roundRect(
                accent ? ACCENT : Color.rgb(32, 32, 39),
                12,
                accent ? ACCENT : Color.rgb(48, 48, 57)
        ));
        return view;
    }

    private void showBottomDialog(Dialog dialog) {
        dialog.show();

        Window window = dialog.getWindow();
        if (window == null) return;

        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );

        WindowManager.LayoutParams params = window.getAttributes();
        params.width = WindowManager.LayoutParams.MATCH_PARENT;
        params.height = WindowManager.LayoutParams.WRAP_CONTENT;
        params.dimAmount = 0.58f;
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setAttributes(params);
    }

    // ================================================================
    // SHAPES / UTILS
    // ================================================================

    private GradientDrawable roundRect(int fill, int radiusDp, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private GradientDrawable roundRectTop(int fill, int radiusDp, int stroke) {
        float r = dp(radiusDp);
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(
                value * getResources().getDisplayMetrics().density
        );
    }

    private String getAppVersion() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.versionName == null ? "Unknown" : info.versionName;
        } catch (Exception ignored) {
            return "Unknown";
        }
    }

    private interface ValueCallback {
        void onValue(String value);
    }

    private static final class SettingShell {
        final LinearLayout root;
        final LinearLayout topRow;

        SettingShell(LinearLayout root, LinearLayout topRow) {
            this.root = root;
            this.topRow = topRow;
        }
    }

    private static final class SettingRow {
        final LinearLayout root;
        final TextView value;
        final ImageView chevron;

        SettingRow(LinearLayout root, TextView value, ImageView chevron) {
            this.root = root;
            this.value = value;
            this.chevron = chevron;
        }
    }
}
