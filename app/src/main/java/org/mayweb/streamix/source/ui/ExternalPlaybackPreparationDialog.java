package org.mayweb.streamix.source.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.mayweb.streamix.R;
import org.mayweb.streamix.addon.StreamSource;
import org.mayweb.streamix.preload.PlaybackPreloader;

public final class ExternalPlaybackPreparationDialog {

    private static final int BG = Color.rgb(18, 18, 23);
    private static final int BORDER = Color.rgb(45, 45, 54);
    private static final int TEXT = Color.rgb(246, 246, 248);
    private static final int MUTED = Color.rgb(151, 151, 160);
    private static final int ACCENT = Color.rgb(213, 234, 50);
    private static final int ERROR = Color.rgb(238, 95, 95);

    private final Context context;
    private final Runnable cancelAction;

    private Dialog dialog;
    private TextView status;
    private TextView meta;
    private TextView server;
    private ImageView stateIcon;
    private ProgressBar progress;

    public ExternalPlaybackPreparationDialog(
            Context context,
            Runnable cancelAction) {

        this.context = context;
        this.cancelAction = cancelAction;
    }

    public void show(
            String mediaTitle,
            int season,
            int episode) {

        dismiss();

        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(18), dp(20), dp(20));
        root.setBackground(roundRect(BG, 22, BORDER));

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(context);
        icon.setImageResource(R.drawable.ic_settings_streaming);
        icon.setColorFilter(ACCENT);
        header.addView(icon, new LinearLayout.LayoutParams(dp(25), dp(25)));

        TextView title = new TextView(context);
        title.setText("Preparing playback");
        title.setTextColor(TEXT);
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);

        LinearLayout.LayoutParams titleParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );
        titleParams.leftMargin = dp(12);
        header.addView(title, titleParams);

        ImageView close = new ImageView(context);
        close.setImageResource(R.drawable.ic_settings_back);
        close.setColorFilter(TEXT);
        close.setContentDescription("Cancel");
        close.setPadding(dp(7), dp(7), dp(7), dp(7));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cancelAction != null) {
                    cancelAction.run();
                }
                dismiss();
            }
        });
        header.addView(close, new LinearLayout.LayoutParams(dp(40), dp(40)));

        root.addView(header);

        TextView media = new TextView(context);
        String mediaText = mediaTitle == null ? "" : mediaTitle.trim();
        if (season >= 0 && episode > 0) {
            mediaText += "  •  S" + season + " E" + episode;
        }
        media.setText(mediaText);
        media.setTextColor(MUTED);
        media.setTextSize(13);
        media.setMaxLines(2);

        LinearLayout.LayoutParams mediaParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        mediaParams.topMargin = dp(4);
        root.addView(media, mediaParams);

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setPadding(dp(14), dp(13), dp(14), dp(13));
        panel.setBackground(
                roundRect(
                        Color.rgb(25, 25, 31),
                        14,
                        Color.rgb(39, 39, 47)
                )
        );

        LinearLayout.LayoutParams panelParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        panelParams.topMargin = dp(18);
        root.addView(panel, panelParams);

        stateIcon = new ImageView(context);
        stateIcon.setImageResource(R.drawable.ic_settings_sources);
        stateIcon.setColorFilter(ACCENT);
        panel.addView(stateIcon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams copyParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );
        copyParams.leftMargin = dp(13);
        panel.addView(copy, copyParams);

        status = new TextView(context);
        status.setText("Finding the best source");
        status.setTextColor(TEXT);
        status.setTextSize(15);
        status.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        copy.addView(status);

        meta = new TextView(context);
        meta.setText("Checking installed playback add-ons");
        meta.setTextColor(MUTED);
        meta.setTextSize(12);
        meta.setPadding(0, dp(3), 0, 0);
        copy.addView(meta);

        progress = new ProgressBar(context);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        panel.addView(progress, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout serverRow = new LinearLayout(context);
        serverRow.setOrientation(LinearLayout.HORIZONTAL);
        serverRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout.LayoutParams serverParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        serverParams.topMargin = dp(15);
        root.addView(serverRow, serverParams);

        ImageView serverIcon = new ImageView(context);
        serverIcon.setImageResource(R.drawable.ic_settings_server);
        serverIcon.setColorFilter(MUTED);
        serverRow.addView(serverIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));

        server = new TextView(context);
        server.setText("Streaming engine");
        server.setTextColor(MUTED);
        server.setTextSize(12);

        LinearLayout.LayoutParams serverTextParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );
        serverTextParams.leftMargin = dp(9);
        serverRow.addView(server, serverTextParams);

        TextView foot = new TextView(context);
        foot.setText(
                "Streamix will open your selected player automatically when the stream is ready."
        );
        foot.setTextColor(Color.rgb(116, 116, 124));
        foot.setTextSize(11);

        LinearLayout.LayoutParams footParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
        footParams.topMargin = dp(13);
        root.addView(foot, footParams);

        dialog.setContentView(root);
        dialog.setOnCancelListener(d -> {
            if (cancelAction != null) {
                cancelAction.run();
            }
        });

        dialog.show();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.CENTER);

            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.width = Math.min(
                    dp(420),
                    context.getResources().getDisplayMetrics().widthPixels - dp(34)
            );
            attrs.height = WindowManager.LayoutParams.WRAP_CONTENT;
            attrs.dimAmount = 0.68f;
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setAttributes(attrs);
        }
    }

    public void update(
            PlaybackPreloader.State state,
            String engineLabel,
            String serverUrl) {

        if (dialog == null || !dialog.isShowing() || state == null) {
            return;
        }

        StreamSource source = state.getRecommendedSource();
        String stateName = state.getStatus();

        if (PlaybackPreloader.State.STATUS_SEARCHING.equals(stateName)) {
            stateIcon.setImageResource(R.drawable.ic_settings_sources);
            stateIcon.setColorFilter(ACCENT);
            status.setText("Finding the best source");
            meta.setText("Checking installed playback add-ons");
            progress.setVisibility(View.VISIBLE);

        } else if (PlaybackPreloader.State.STATUS_PREPARING.equals(stateName)) {
            stateIcon.setImageResource(R.drawable.ic_settings_server);
            stateIcon.setColorFilter(ACCENT);

            String quality =
                    source != null
                            &&
                    source.getQualityLabel() != null
                            &&
                    !source.getQualityLabel().trim().isEmpty()
                            ?
                    source.getQualityLabel().trim()
                            :
                    "selected";

            status.setText("Preparing " + quality + " stream");

            String provider =
                    source != null
                            &&
                    source.getAddonName() != null
                            ?
                    source.getAddonName().trim()
                            :
                    "";

            meta.setText(
                    provider.isEmpty()
                            ?
                    "Connecting to the streaming engine"
                            :
                    state.getSourceCount() + " sources  •  " + provider
            );
            progress.setVisibility(View.VISIBLE);

        } else if (PlaybackPreloader.State.STATUS_READY.equals(stateName)) {
            showReady("Stream ready • opening player");
        }

        String engine =
                engineLabel == null
                        ?
                "Streaming engine"
                        :
                engineLabel.trim();

        String url =
                serverUrl == null
                        ?
                ""
                        :
                serverUrl.trim();

        server.setText(
                url.isEmpty()
                        ?
                engine
                        :
                engine + "  •  " + url
        );
    }

    public void showReady(String message) {
        if (dialog == null || !dialog.isShowing()) {
            return;
        }

        stateIcon.setImageResource(R.drawable.ic_settings_check);
        stateIcon.setColorFilter(ACCENT);
        status.setText(message == null ? "Stream ready" : message);
        meta.setText("Handing playback to your selected player");
        progress.setVisibility(View.GONE);
    }

    public void showError(String message) {
        if (dialog == null || !dialog.isShowing()) {
            return;
        }

        stateIcon.setImageResource(R.drawable.ic_settings_warning);
        stateIcon.setColorFilter(ERROR);
        status.setText("Unable to prepare playback");
        meta.setText(
                message == null
                        ?
                "Choose another source and try again."
                        :
                message
        );
        progress.setVisibility(View.GONE);
    }

    public void dismiss() {
        if (dialog != null && dialog.isShowing()) {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
        dialog = null;
    }

    private GradientDrawable roundRect(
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
                value
                        *
                context.getResources().getDisplayMetrics().density
        );
    }
}
