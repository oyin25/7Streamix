package org.mayweb.streamix.youtube;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;

import org.mayweb.streamix.LoginActivity;
import org.mayweb.streamix.Movie;
import org.mayweb.streamix.R;
import org.mayweb.streamix.StreamixDownloadSpec;
import org.mayweb.streamix.StreamixDownloadStore;
import org.mayweb.streamix.StreamixEntitlementManager;
import org.mayweb.streamix.StreamixOfflinePlayback;
import org.mayweb.streamix.StreamixSession;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Details page for one YouTube video, styled like the movie details page:
 * black page, hero that melts into black, bordered info card (like "Sources"),
 * white Play button + square Download / Share buttons, "More from channel".
 *
 * Plain findViewById (no ViewBinding) to stay compatible with Sketchware Pro.
 */
public class YouTubeDetailsActivity extends AppCompatActivity {

    private static final String EXTRA_POSTER = "poster_url";
    private static final String EXTRA_TITLE = "title";

    private static final int OPTIONS_LOADING = 0;
    private static final int OPTIONS_READY = 1;
    private static final int OPTIONS_NONE = 2;
    private static final int OPTIONS_ERROR = 3;

    private String videoId = "";
    private String title = "";
    private String channel = "";
    private String posterUrl = "";

    private boolean tv;
    private boolean destroyed;

    private int optionsState = OPTIONS_LOADING;
    private boolean openPickerWhenReady;
    private List<YouTubeDownloadOption> options = new ArrayList<YouTubeDownloadOption>();

    private StreamixDownloadSpec savedSpec;
    private StreamixDownloadSpec activeSpec;

    private TextView chipChannel;
    private TextView chipQuality;
    private View card;
    private TextView cardTitle;
    private TextView cardSub;
    private View cardAction;
    private TextView cardActionText;
    private ImageView cardActionIcon;
    private View downloadButton;
    private ImageView downloadIcon;
    private TextView moreTitle;
    private RecyclerView moreRow;

    private final ExecutorService io = Executors.newSingleThreadExecutor();

    // ------------------------------------------------------------------
    // Launcher
    // ------------------------------------------------------------------

    public static void open(Context context, Movie movie) {
        if (context == null || movie == null || !movie.isYouTube()) return;

        Intent intent = new Intent(context, YouTubeDetailsActivity.class);
        intent.putExtra(YouTubePlayerLauncher.EXTRA_VIDEO_ID, movie.getYoutubeVideoId());
        intent.putExtra(YouTubePlayerLauncher.EXTRA_CHANNEL, movie.getYoutubeChannel());
        intent.putExtra(EXTRA_TITLE, movie.getTitle());
        intent.putExtra(EXTRA_POSTER, movie.getPosterUrl());

        if (!(context instanceof android.app.Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(intent);
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent intent = getIntent();
        videoId = YouTubeParser.stripPrefix(
                intent == null ? "" : intent.getStringExtra(YouTubePlayerLauncher.EXTRA_VIDEO_ID));

        if (videoId.isEmpty()) {
            finish();
            return;
        }

        title = safe(intent.getStringExtra(EXTRA_TITLE));
        channel = safe(intent.getStringExtra(YouTubePlayerLauncher.EXTRA_CHANNEL));
        posterUrl = safe(intent.getStringExtra(EXTRA_POSTER));
        if (posterUrl.isEmpty()) posterUrl = YouTubeVideo.fallbackThumbnail(videoId);

        tv = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK)
                == Configuration.UI_MODE_TYPE_TELEVISION;

        setContentView(R.layout.youtube_details);
        bindViews();
        renderCard();
        loadOptions();
        loadMoreFromChannel();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (videoId.isEmpty()) return;
        refreshSavedState();
        renderCard();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        io.shutdownNow();
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // Views
    // ------------------------------------------------------------------

    private void bindViews() {
        DisplayMetrics metrics = getResources().getDisplayMetrics();

        FrameLayout hero = (FrameLayout) findViewById(R.id.ytd_hero);
        ImageView backdrop = (ImageView) findViewById(R.id.ytd_backdrop);
        View heroPlay = findViewById(R.id.ytd_hero_play);
        View back = findViewById(R.id.ytd_back);
        View content = findViewById(R.id.ytd_content);
        TextView titleView = (TextView) findViewById(R.id.ytd_title);
        View playButton = findViewById(R.id.ytd_btn_play);
        View shareButton = findViewById(R.id.ytd_btn_share);

        chipChannel = (TextView) findViewById(R.id.ytd_chip_channel);
        chipQuality = (TextView) findViewById(R.id.ytd_chip_quality);
        card = findViewById(R.id.ytd_card);
        cardTitle = (TextView) findViewById(R.id.ytd_card_title);
        cardSub = (TextView) findViewById(R.id.ytd_card_sub);
        cardAction = findViewById(R.id.ytd_card_action);
        cardActionText = (TextView) findViewById(R.id.ytd_card_action_text);
        cardActionIcon = (ImageView) findViewById(R.id.ytd_card_action_icon);
        downloadButton = findViewById(R.id.ytd_btn_download);
        downloadIcon = (ImageView) findViewById(R.id.ytd_btn_download_icon);
        moreTitle = (TextView) findViewById(R.id.ytd_more_title);
        moreRow = (RecyclerView) findViewById(R.id.ytd_more_row);

        // 16:9 hero, never taller than half the screen (TV / landscape phones).
        int heroHeight = Math.round(metrics.widthPixels * 9f / 16f);
        heroHeight = Math.min(heroHeight, Math.round(metrics.heightPixels * 0.5f));
        ViewGroup.LayoutParams heroParams = hero.getLayoutParams();
        heroParams.height = heroHeight;
        hero.setLayoutParams(heroParams);

        int side = dp(tv ? 56 : 16);
        content.setPadding(side, content.getPaddingTop(), side, content.getPaddingBottom());

        Glide.with(this)
                .load(posterUrl)
                .error(Glide.with(this).load(YouTubeVideo.fallbackThumbnail(videoId)))
                .centerCrop()
                .into(backdrop);

        titleView.setText(title.isEmpty() ? getString(R.string.youtube_badge) : title);

        if (!channel.isEmpty()) {
            chipChannel.setText(channel);
            chipChannel.setVisibility(View.VISIBLE);
        }

        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        View.OnClickListener play = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                YouTubePlayerLauncher.play(
                        YouTubeDetailsActivity.this, videoId, title, channel, posterUrl);
            }
        };
        playButton.setOnClickListener(play);
        heroPlay.setOnClickListener(play);
        backdrop.setOnClickListener(play);

        downloadButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onDownloadClicked();
            }
        });

        shareButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                share();
            }
        });

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onCardClicked();
            }
        });

        playButton.requestFocus();
    }

    // ------------------------------------------------------------------
    // Info card (same role as the "Sources" card on the movie page)
    // ------------------------------------------------------------------

    private void renderCard() {
        if (card == null) return;

        if (savedSpec != null) {
            cardTitle.setText(getString(R.string.youtube_details_card_saved, savedSpec.quality));
            cardSub.setText(R.string.youtube_details_card_saved_sub);
            showAction(getString(R.string.youtube_details_play), R.drawable.detail_ic_play);
            return;
        }

        if (activeSpec != null) {
            cardTitle.setText(getString(R.string.youtube_details_card_downloading, activeSpec.quality));
            cardSub.setText(R.string.youtube_details_card_downloading_sub);
            hideAction();
            return;
        }

        switch (optionsState) {
            case OPTIONS_READY: {
                YouTubeDownloadOption best = options.get(0);

                if (options.size() == 1) {
                    cardTitle.setText(getString(
                            R.string.youtube_details_card_ready_one, best.qualityLabel()));
                } else {
                    cardTitle.setText(getString(
                            R.string.youtube_details_card_ready,
                            options.size(), best.qualityLabel()));
                }

                String size = YouTubeDownloads.formatSize(best.sizeBytes);
                String sub = "YouTube · " + best.container.toUpperCase(Locale.US)
                        + (size.isEmpty() ? "" : " · " + size);
                cardSub.setText(sub);
                showAction(getString(R.string.youtube_details_qualities), R.drawable.ic_ytd_qualities);
                break;
            }
            case OPTIONS_NONE:
                cardTitle.setText(R.string.youtube_details_card_stream_only);
                cardSub.setText(R.string.youtube_details_card_stream_only_sub);
                hideAction();
                break;
            case OPTIONS_ERROR:
                cardTitle.setText(R.string.youtube_details_card_retry);
                cardSub.setText(R.string.youtube_details_card_retry_sub);
                showAction(getString(R.string.youtube_details_retry), 0);
                break;
            default:
                cardTitle.setText(R.string.youtube_details_card_checking);
                cardSub.setText(R.string.youtube_badge);
                hideAction();
                break;
        }

        downloadIcon.setAlpha(optionsState == OPTIONS_LOADING ? 0.5f : 1f);
    }

    private void showAction(String text, int iconRes) {
        cardAction.setVisibility(View.VISIBLE);
        cardActionText.setText(text);

        if (iconRes == 0) {
            cardActionIcon.setVisibility(View.GONE);
        } else {
            cardActionIcon.setImageResource(iconRes);
            cardActionIcon.setVisibility(View.VISIBLE);
        }
    }

    private void hideAction() {
        cardAction.setVisibility(View.GONE);
    }

    private void onCardClicked() {
        if (savedSpec != null) {
            StreamixOfflinePlayback.open(this, savedSpec, 0);
        } else if (optionsState == OPTIONS_READY) {
            openPicker();
        } else if (optionsState == OPTIONS_ERROR) {
            loadOptions();
        }
    }

    // ------------------------------------------------------------------
    // Available resolutions (loaded when the page opens)
    // ------------------------------------------------------------------

    private void loadOptions() {
        optionsState = OPTIONS_LOADING;
        renderCard();

        YouTubeDownloads.loadOptions(this, videoId, new YouTubeDownloads.OptionsCallback() {
            @Override
            public void onOptions(List<YouTubeDownloadOption> loaded) {
                if (destroyed) return;

                options = loaded;
                optionsState = loaded.isEmpty() ? OPTIONS_NONE : OPTIONS_READY;

                if (!loaded.isEmpty() && loaded.get(0).height >= 720) {
                    chipQuality.setText("HD");
                    chipQuality.setVisibility(View.VISIBLE);
                }

                renderCard();

                if (openPickerWhenReady && optionsState == OPTIONS_READY) {
                    openPickerWhenReady = false;
                    openPicker();
                }
            }

            @Override
            public void onError(String message) {
                if (destroyed) return;

                boolean none = YouTubeDownloads.MSG_NO_STREAMS.equals(message);
                optionsState = none ? OPTIONS_NONE : OPTIONS_ERROR;
                renderCard();

                if (openPickerWhenReady) {
                    openPickerWhenReady = false;
                    Toast.makeText(YouTubeDetailsActivity.this, message, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void refreshSavedState() {
        savedSpec = null;
        activeSpec = null;

        for (StreamixDownloadSpec spec : StreamixDownloadStore.getAllForCurrentProfile(this)) {
            if (!YouTubeDownloads.isYouTubeSpec(spec) || !videoId.equals(spec.videoId)) continue;

            String status = safe(spec.status).toLowerCase(Locale.US);

            if ("completed".equals(status)) {
                if (StreamixDownloadStore.hasUsableLocalFile(spec)
                        && (savedSpec == null || spec.updatedAtMs > savedSpec.updatedAtMs)) {
                    savedSpec = spec;
                }
            } else if ("downloading".equals(status) || "prepared".equals(status)
                    || "queued".equals(status) || "paused".equals(status)
                    || "retrying".equals(status)) {
                activeSpec = spec;
            }
        }
    }

    // ------------------------------------------------------------------
    // Download
    // ------------------------------------------------------------------

    private void onDownloadClicked() {
        switch (optionsState) {
            case OPTIONS_READY:
                openPicker();
                break;
            case OPTIONS_LOADING:
                openPickerWhenReady = true;
                Toast.makeText(this, R.string.youtube_details_checking, Toast.LENGTH_SHORT).show();
                break;
            case OPTIONS_ERROR:
                openPickerWhenReady = true;
                loadOptions();
                break;
            default:
                Toast.makeText(this, R.string.youtube_details_card_stream_only_sub,
                        Toast.LENGTH_SHORT).show();
                break;
        }
    }

    /** Sign-in / premium gate, then the resolution picker. */
    private void openPicker() {
        if (options.isEmpty()) return;

        if (!StreamixSession.isLoggedIn(this)) {
            Toast.makeText(this, R.string.youtube_download_sign_in, Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, LoginActivity.class));
            return;
        }

        if (YouTubeDownloads.REQUIRE_PREMIUM && !StreamixEntitlementManager.isPremiumCached(this)) {
            Toast.makeText(this, R.string.youtube_download_premium, Toast.LENGTH_LONG).show();
            return;
        }

        showQualityDialog(options);
    }

    private void startDownload(YouTubeDownloadOption option) {
        int result = YouTubeDownloads.start(this, videoId, title, channel, posterUrl, option);

        switch (result) {
            case YouTubeDownloads.START_OK:
                Toast.makeText(this,
                        getString(R.string.youtube_download_started, option.qualityLabel()),
                        Toast.LENGTH_SHORT).show();
                refreshSavedState();
                renderCard();
                break;
            case YouTubeDownloads.START_ALREADY_DOWNLOADED:
                Toast.makeText(this,
                        getString(R.string.youtube_download_already_done, option.qualityLabel()),
                        Toast.LENGTH_SHORT).show();
                break;
            case YouTubeDownloads.START_ALREADY_ACTIVE:
                Toast.makeText(this, R.string.youtube_download_already_active,
                        Toast.LENGTH_SHORT).show();
                break;
            default:
                Toast.makeText(this, R.string.youtube_download_failed,
                        Toast.LENGTH_LONG).show();
                break;
        }
    }

    private void share() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT,
                (title.isEmpty() ? "" : title + "\n")
                        + "https://www.youtube.com/watch?v=" + videoId);
        startActivity(Intent.createChooser(send, getString(R.string.youtube_details_share)));
    }

    // ------------------------------------------------------------------
    // Resolution picker (built in code, same dark styling as the page)
    // ------------------------------------------------------------------

    private void showQualityDialog(List<YouTubeDownloadOption> list) {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(18), dp(16), dp(10));

        GradientDrawable boxBg = new GradientDrawable();
        boxBg.setColor(0xFF121214);
        boxBg.setCornerRadius(dp(16));
        boxBg.setStroke(dp(1), 0xFF2E2E31);
        box.setBackground(boxBg);

        TextView heading = new TextView(this);
        heading.setText(R.string.youtube_download_pick_title);
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        heading.setTypeface(heading.getTypeface(), Typeface.BOLD);
        heading.setPadding(dp(4), 0, dp(4), dp(12));
        box.addView(heading);

        View first = null;

        for (YouTubeDownloadOption option : list) {
            View row = buildQualityRow(option, dialog);
            box.addView(row);
            if (first == null) first = row;
        }

        dialog.setContentView(box);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

            int width = tv
                    ? dp(480)
                    : Math.min(Math.round(getResources().getDisplayMetrics().widthPixels * 0.92f), dp(520));

            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(tv ? Gravity.CENTER : Gravity.BOTTOM);

            WindowManager.LayoutParams params = window.getAttributes();
            params.y = tv ? 0 : dp(16);
            window.setAttributes(params);
        }

        dialog.show();
        if (first != null) first.requestFocus();
    }

    private View buildQualityRow(final YouTubeDownloadOption option, final Dialog dialog) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(16), dp(8), dp(16), dp(8));
        row.setClickable(true);
        row.setFocusable(true);
        row.setBackground(rowBackground());

        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.bottomMargin = dp(8);
        row.setLayoutParams(rowParams);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView label = new TextView(this);
        label.setText(option.qualityLabel());
        label.setTextColor(Color.WHITE);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        label.setTypeface(label.getTypeface(), Typeface.BOLD);
        left.addView(label);

        if (option.riskyCodec) {
            TextView note = new TextView(this);
            note.setText(R.string.youtube_download_webm_note);
            note.setTextColor(0xFF8E8E93);
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            left.addView(note);
        }

        TextView size = new TextView(this);
        String formatted = YouTubeDownloads.formatSize(option.sizeBytes);
        size.setText(formatted.isEmpty() ? "—" : formatted);
        size.setTextColor(0xFFC2C7CF);
        size.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        row.addView(size);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                startDownload(option);
            }
        });

        return row;
    }

    private StateListDrawable rowBackground() {
        GradientDrawable focused = new GradientDrawable();
        focused.setColor(0xFF2A2A2D);
        focused.setCornerRadius(dp(8));
        focused.setStroke(dp(3), 0xFFE8F56B);

        GradientDrawable pressed = new GradientDrawable();
        pressed.setColor(0xFF2A2A2D);
        pressed.setCornerRadius(dp(8));
        pressed.setStroke(dp(1), 0xFF3A3A3D);

        GradientDrawable normal = new GradientDrawable();
        normal.setColor(0xFF1C1C1E);
        normal.setCornerRadius(dp(8));
        normal.setStroke(dp(1), 0xFF3A3A3D);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_pressed}, pressed);
        states.addState(new int[]{}, normal);
        return states;
    }

    // ------------------------------------------------------------------
    // More from this channel
    // ------------------------------------------------------------------

    private void loadMoreFromChannel() {
        if (channel.isEmpty()) return;

        final Context app = getApplicationContext();

        io.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<YouTubeVideo> found =
                            YouTubeAddonClient.search(app, channel, YouTubeConfig.SORT_LATEST, 0);

                    List<Movie> sameChannel = new ArrayList<Movie>();
                    List<Movie> others = new ArrayList<Movie>();

                    for (YouTubeVideo video : found) {
                        if (video.videoId.equals(videoId) || YouTubeParser.isNoise(video.title)) continue;

                        if (YouTubeParser.sameChannel(video.channelName, channel)) {
                            sameChannel.add(video.toMovie());
                        } else {
                            others.add(video.toMovie());
                        }
                    }

                    final List<Movie> row = new ArrayList<Movie>(sameChannel);
                    for (Movie m : others) {
                        if (row.size() >= 3) break; // only top up when the channel has very few
                        row.add(m);
                    }
                    while (row.size() > 12) row.remove(row.size() - 1);

                    if (row.isEmpty()) return;

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (destroyed) return;

                            moreTitle.setText(getString(R.string.youtube_details_more_from, channel));
                            moreTitle.setVisibility(View.VISIBLE);

                            moreRow.setLayoutManager(new LinearLayoutManager(
                                    YouTubeDetailsActivity.this,
                                    LinearLayoutManager.HORIZONTAL,
                                    false));
                            moreRow.setAdapter(new YouTubeVideoAdapter(row, tv));
                            moreRow.setVisibility(View.VISIBLE);
                        }
                    });
                } catch (Exception ignored) {
                    // The row is a bonus: no row is better than an error on the details page.
                }
            }
        });
    }

    // ------------------------------------------------------------------

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
