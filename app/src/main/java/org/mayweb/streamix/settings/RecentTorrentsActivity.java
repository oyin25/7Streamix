package org.mayweb.streamix.settings;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import org.mayweb.streamix.R;
import org.mayweb.streamix.torrent.RecentTorrentStore;

import java.util.List;
import java.util.Locale;

public class RecentTorrentsActivity extends AppCompatActivity {

    private static final int BG = Color.rgb(7, 7, 10);
    private static final int CARD = Color.rgb(17, 17, 22);
    private static final int PANEL = Color.rgb(23, 23, 29);
    private static final int BORDER = Color.rgb(34, 34, 42);
    private static final int TEXT = Color.rgb(244, 244, 246);
    private static final int MUTED = Color.rgb(139, 139, 148);
    private static final int VALUE = Color.rgb(197, 197, 204);
    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int ERROR = Color.rgb(238, 95, 95);

    private LinearLayout listContainer;
    private TextView subtitle;
    private LinearLayout clearAction;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        setContentView(buildPage());

        RecentTorrentStore.maintenance(this);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        RecentTorrentStore.maintenance(this);
        render();
    }

    private View buildPage() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);

        root.addView(
                buildHeader(),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(68)
                )
        );

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(6), dp(18), dp(34));

        subtitle = new TextView(this);
        subtitle.setTextColor(MUTED);
        subtitle.setTextSize(13);
        subtitle.setLineSpacing(0f, 1.08f);
        content.addView(
                subtitle,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.HORIZONTAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.setPadding(dp(14), dp(12), dp(14), dp(12));
        info.setBackground(rounded(PANEL, 14, BORDER));

        LinearLayout.LayoutParams infoParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        infoParams.topMargin = dp(15);
        content.addView(info, infoParams);

        ImageView infoIcon = imageIcon(
                R.drawable.ic_settings_torrent,
                ACCENT
        );
        info.addView(
                infoIcon,
                new LinearLayout.LayoutParams(dp(23), dp(23))
        );

        TextView infoText = new TextView(this);
        infoText.setText(
                "Only torrents actually played by Streamix appear here. "
                        + "Browsing a Details page does not add history."
        );
        infoText.setTextColor(VALUE);
        infoText.setTextSize(12);
        infoText.setLineSpacing(0f, 1.08f);

        LinearLayout.LayoutParams infoTextParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );
        infoTextParams.leftMargin = dp(11);
        info.addView(infoText, infoTextParams);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout.LayoutParams barParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(54)
                );
        barParams.topMargin = dp(11);
        content.addView(bar, barParams);

        TextView label = new TextView(this);
        label.setText("RECENT STREAMS");
        label.setTextColor(MUTED);
        label.setTextSize(12);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        bar.addView(
                label,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                )
        );

        clearAction = new LinearLayout(this);
        clearAction.setOrientation(LinearLayout.HORIZONTAL);
        clearAction.setGravity(Gravity.CENTER_VERTICAL);
        clearAction.setPadding(dp(9), dp(7), dp(9), dp(7));
        clearAction.setClickable(true);
        clearAction.setFocusable(true);

        ImageView clearIcon = imageIcon(
                R.drawable.ic_settings_delete,
                ERROR
        );
        clearAction.addView(
                clearIcon,
                new LinearLayout.LayoutParams(dp(18), dp(18))
        );

        TextView clearLabel = new TextView(this);
        clearLabel.setText("Clear");
        clearLabel.setTextColor(ERROR);
        clearLabel.setTextSize(13);

        LinearLayout.LayoutParams clearTextParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        clearTextParams.leftMargin = dp(6);
        clearAction.addView(clearLabel, clearTextParams);

        clearAction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmClearAll();
            }
        });

        bar.addView(
                clearAction,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        content.addView(
                listContainer,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        scroll.addView(
                content,
                new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                )
        );

        root.addView(
                scroll,
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        0,
                        1f
                )
        );

        return root;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(7), 0, dp(14), 0);

        FrameLayout backButton = new FrameLayout(this);
        backButton.setClickable(true);
        backButton.setFocusable(true);
        backButton.setContentDescription("Back");

        ImageView back = imageIcon(
                R.drawable.ic_settings_back,
                Color.WHITE
        );
        backButton.addView(
                back,
                new FrameLayout.LayoutParams(
                        dp(25),
                        dp(25),
                        Gravity.CENTER
                )
        );
        backButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        header.addView(
                backButton,
                new LinearLayout.LayoutParams(dp(48), dp(48))
        );

        TextView title = new TextView(this);
        title.setText("Recent streams");
        title.setTextColor(TEXT);
        title.setTextSize(23);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        header.addView(
                title,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        1f
                )
        );

        ImageView refresh = imageIcon(
                R.drawable.ic_settings_refresh,
                VALUE
        );
        refresh.setPadding(dp(8), dp(8), dp(8), dp(8));
        refresh.setContentDescription("Refresh");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                RecentTorrentStore.maintenance(
                        RecentTorrentsActivity.this
                );
                render();
            }
        });

        header.addView(
                refresh,
                new LinearLayout.LayoutParams(dp(43), dp(43))
        );

        return header;
    }

    private void render() {
        if (listContainer == null) {
            return;
        }

        listContainer.removeAllViews();

        List<RecentTorrentStore.Record> records =
                RecentTorrentStore.getRecords(this);

        int count = records == null ? 0 : records.size();

        subtitle.setText(
                count <= 0
                        ? "No recent torrents yet. A stream is saved only after playback starts."
                        : count
                        + (count == 1 ? " recent stream" : " recent streams")
                        + " • warm "
                        + StreamixSettings.labelKeepWarm(this)
        );

        clearAction.setEnabled(count > 0);
        clearAction.setAlpha(count > 0 ? 1f : 0.35f);

        if (count <= 0) {
            listContainer.addView(
                    buildEmptyState(),
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            dp(190)
                    )
            );
            return;
        }

        for (int i = 0; i < records.size(); i++) {
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                    );
            if (i > 0) {
                params.topMargin = dp(10);
            }

            listContainer.addView(
                    buildRecordCard(records.get(i)),
                    params
            );
        }
    }

    private View buildRecordCard(
            final RecentTorrentStore.Record record) {

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.TOP);
        card.setPadding(dp(15), dp(15), dp(9), dp(15));
        card.setBackground(rounded(CARD, 17, BORDER));

        ImageView sourceIcon = imageIcon(
                R.drawable.ic_settings_torrent,
                record.isWarm() ? ACCENT : VALUE
        );
        LinearLayout.LayoutParams sourceIconParams =
                new LinearLayout.LayoutParams(dp(26), dp(26));
        sourceIconParams.topMargin = dp(2);
        card.addView(sourceIcon, sourceIconParams);

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams copyParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );
        copyParams.leftMargin = dp(12);
        card.addView(copy, copyParams);

        TextView title = new TextView(this);
        title.setText(displayTitle(record));
        title.setTextColor(TEXT);
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        copy.addView(title);

        TextView meta = new TextView(this);
        meta.setText(buildMeta(record));
        meta.setTextColor(VALUE);
        meta.setTextSize(12.5f);
        meta.setPadding(0, dp(5), 0, 0);
        meta.setMaxLines(3);
        copy.addView(meta);

        TextView server = new TextView(this);
        server.setText(buildServerLine(record));
        server.setTextColor(MUTED);
        server.setTextSize(11.5f);
        server.setPadding(0, dp(7), 0, 0);
        server.setMaxLines(2);
        copy.addView(server);

        TextView state = new TextView(this);
        state.setText(
                record.isActive()
                        ? "Playing"
                        : record.isWarm()
                        ? "Warm"
                        : "Saved"
        );
        state.setTextColor(record.isWarm() ? ACCENT : MUTED);
        state.setTextSize(11.5f);
        state.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        state.setPadding(0, dp(6), 0, 0);
        copy.addView(state);

        ImageView delete = imageIcon(
                R.drawable.ic_settings_delete,
                ERROR
        );
        delete.setPadding(dp(9), dp(9), dp(9), dp(9));
        delete.setContentDescription("Remove recent stream");
        delete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmRemove(record);
            }
        });

        card.addView(
                delete,
                new LinearLayout.LayoutParams(dp(43), dp(43))
        );

        return card;
    }

    private View buildEmptyState() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackground(rounded(CARD, 17, BORDER));

        ImageView icon = imageIcon(
                R.drawable.ic_settings_torrent,
                MUTED
        );
        root.addView(
                icon,
                new LinearLayout.LayoutParams(dp(42), dp(42))
        );

        TextView title = new TextView(this);
        title.setText("No recent torrents");
        title.setTextColor(TEXT);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        titleParams.topMargin = dp(12);
        root.addView(title, titleParams);

        TextView body = new TextView(this);
        body.setText(
                "Play a movie or episode and Streamix can retain its successful "
                        + "torrent for faster repeat playback."
        );
        body.setTextColor(MUTED);
        body.setTextSize(12);
        body.setGravity(Gravity.CENTER);
        body.setPadding(dp(22), dp(6), dp(22), 0);
        root.addView(body);

        return root;
    }

    private void confirmRemove(
            final RecentTorrentStore.Record record) {

        if (record == null) {
            return;
        }

        showConfirmDialog(
                "Remove recent stream?",
                "The Streamix history entry will be removed. The TorrServer torrent "
                        + "is removed too only when no other retained episode uses the same hash.",
                "Remove",
                new Runnable() {
                    @Override
                    public void run() {
                        RecentTorrentStore.remove(
                                RecentTorrentsActivity.this,
                                record.getId(),
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        Toast.makeText(
                                                RecentTorrentsActivity.this,
                                                "Recent stream removed",
                                                Toast.LENGTH_SHORT
                                        ).show();
                                        render();
                                    }
                                }
                        );
                    }
                }
        );
    }

    private void confirmClearAll() {
        if (RecentTorrentStore.count(this) <= 0) {
            return;
        }

        showConfirmDialog(
                "Clear recent streams?",
                "Only torrents recorded by Streamix are removed. Other torrents "
                        + "already on a private TorrServer are left untouched.",
                "Clear",
                new Runnable() {
                    @Override
                    public void run() {
                        RecentTorrentStore.clearAll(
                                RecentTorrentsActivity.this,
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        Toast.makeText(
                                                RecentTorrentsActivity.this,
                                                "Recent streams cleared",
                                                Toast.LENGTH_SHORT
                                        ).show();
                                        render();
                                    }
                                }
                        );
                    }
                }
        );
    }

    private void showConfirmDialog(
            String titleText,
            String bodyText,
            String confirmText,
            final Runnable confirmAction) {

        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(18));
        root.setBackground(rounded(CARD, 22, BORDER));

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);

        ImageView warning = imageIcon(
                R.drawable.ic_settings_warning,
                ERROR
        );
        heading.addView(
                warning,
                new LinearLayout.LayoutParams(dp(24), dp(24))
        );

        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextColor(TEXT);
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );
        titleParams.leftMargin = dp(11);
        heading.addView(title, titleParams);
        root.addView(heading);

        TextView body = new TextView(this);
        body.setText(bodyText);
        body.setTextColor(VALUE);
        body.setTextSize(13);
        body.setLineSpacing(0f, 1.08f);

        LinearLayout.LayoutParams bodyParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        bodyParams.topMargin = dp(13);
        root.addView(body, bodyParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout.LayoutParams actionRowParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(48)
                );
        actionRowParams.topMargin = dp(18);
        root.addView(actions, actionRowParams);

        TextView cancel = dialogAction("Cancel", false);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });

        actions.addView(
                cancel,
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        1f
                )
        );

        TextView confirm = dialogAction(confirmText, true);
        confirm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                if (confirmAction != null) {
                    confirmAction.run();
                }
            }
        });

        LinearLayout.LayoutParams confirmParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        1f
                );
        confirmParams.leftMargin = dp(10);
        actions.addView(confirm, confirmParams);

        dialog.setContentView(root);
        dialog.setCancelable(true);
        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(
                    new ColorDrawable(Color.TRANSPARENT)
            );

            WindowManager.LayoutParams params =
                    window.getAttributes();

            params.width = Math.min(
                    dp(420),
                    getResources().getDisplayMetrics().widthPixels - dp(34)
            );
            params.height = WindowManager.LayoutParams.WRAP_CONTENT;
            params.dimAmount = 0.65f;

            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setAttributes(params);
        }
    }

    private TextView dialogAction(
            String text,
            boolean destructive) {

        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(destructive ? ERROR : TEXT);
        view.setTextSize(14);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        view.setBackground(
                rounded(
                        PANEL,
                        13,
                        destructive
                                ? Color.rgb(91, 45, 49)
                                : BORDER
                )
        );
        view.setClickable(true);
        return view;
    }

    private String displayTitle(
            RecentTorrentStore.Record record) {

        String title = record.getTitle();

        if (title == null || title.trim().isEmpty()) {
            title = "Recent stream";
        }

        boolean series =
                "series".equalsIgnoreCase(record.getMediaType())
                        || "tv".equalsIgnoreCase(record.getMediaType());

        if (series && record.getEpisode() > 0) {
            return title
                    + "  •  S"
                    + record.getSeason()
                    + " E"
                    + record.getEpisode();
        }

        return title;
    }

    private String buildMeta(
            RecentTorrentStore.Record record) {

        StringBuilder text = new StringBuilder();

        append(text, record.getQuality());
        append(text, record.getReleaseType());
        append(text, record.getCodec());
        append(text, readableSize(record.getFileSize()));

        if (record.getPeers() > 0) {
            append(text, record.getPeers() + " peers");
        }

        append(text, record.getAddonName());

        if (text.length() <= 0) {
            return record.getFileName();
        }

        return text.toString();
    }

    private String buildServerLine(
            RecentTorrentStore.Record record) {

        String server = record.getServerBaseUrl();

        String label =
                server != null
                        && (
                        server.contains("127.0.0.1")
                                || server.contains("localhost")
                )
                        ? "Local TorrServer"
                        : "Private TorrServer";

        CharSequence lastUsed =
                DateUtils.getRelativeTimeSpanString(
                        record.getLastUsedAt(),
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS
                );

        return label + " • " + lastUsed;
    }

    private void append(
            StringBuilder builder,
            String value) {

        if (value == null || value.trim().isEmpty()) {
            return;
        }

        if (builder.length() > 0) {
            builder.append(" • ");
        }

        builder.append(value.trim());
    }

    private String readableSize(long bytes) {
        if (bytes <= 0L) return "";

        double gb = bytes / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1.0) {
            return String.format(Locale.US, "%.2f GB", gb);
        }

        double mb = bytes / (1024.0 * 1024.0);
        return String.format(Locale.US, "%.0f MB", mb);
    }

    private ImageView imageIcon(
            int drawable,
            int color) {

        ImageView view = new ImageView(this);
        view.setImageResource(drawable);
        view.setColorFilter(color);
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return view;
    }

    private GradientDrawable rounded(
            int fill,
            int radiusDp,
            int stroke) {

        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radiusDp));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(
                value * getResources().getDisplayMetrics().density
        );
    }
}
