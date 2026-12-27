package org.mayweb.streamix.playback;

import android.app.Dialog;
import android.app.Activity;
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


/**
 * Clean source-preparation dialog used by Home/Continue Watching.
 *
 * Uses the real icons the project already contains. No XML or new drawable is
 * required.
 */
public final class PlaybackLaunchDialog {

    public static final int STEP_IDENTITY = 1;
    public static final int STEP_SEARCHING = 2;
    public static final int STEP_PREPARING = 3;
    public static final int STEP_READY = 4;
    public static final int STEP_ERROR = 5;

    private static final int BG =
            Color.rgb(17, 17, 21);

    private static final int PANEL =
            Color.rgb(24, 24, 29);

    private static final int BORDER =
            Color.rgb(44, 44, 52);

    private static final int TEXT =
            Color.rgb(247, 247, 249);

    private static final int MUTED =
            Color.rgb(151, 151, 160);

    private static final int ACCENT =
            Color.rgb(213, 234, 50);

    private static final int ERROR =
            Color.rgb(238, 94, 102);

    private final Activity activity;
    private final Runnable cancelAction;

    private Dialog dialog;

    private TextView statusText;
    private TextView messageText;
    private TextView engineText;

    private ImageView statusIcon;
    private ProgressBar progress;


    public PlaybackLaunchDialog(
            Activity activity,
            Runnable cancelAction) {

        this.activity = activity;
        this.cancelAction = cancelAction;
    }


    public void show(
            String mediaTitle) {

        dismiss();

        if (
                activity == null
                        ||
                activity.isFinishing()
                        ||
                activity.isDestroyed()
        ) {
            return;
        }

        dialog =
                new Dialog(
                        activity
                );

        dialog.requestWindowFeature(
                Window.FEATURE_NO_TITLE
        );

        dialog.setCancelable(
                true
        );

        dialog.setCanceledOnTouchOutside(
                false
        );


        LinearLayout root =
                new LinearLayout(
                        activity
                );

        root.setOrientation(
                LinearLayout.VERTICAL
        );

        root.setPadding(
                dp(20),
                dp(18),
                dp(20),
                dp(20)
        );

        root.setBackground(
                rounded(
                        BG,
                        22,
                        BORDER
                )
        );


        LinearLayout header =
                new LinearLayout(
                        activity
                );

        header.setOrientation(
                LinearLayout.HORIZONTAL
        );

        header.setGravity(
                Gravity.CENTER_VERTICAL
        );


        ImageView streamingIcon =
                new ImageView(
                        activity
                );

        streamingIcon.setImageResource(
                R.drawable.ic_settings_streaming
        );

        streamingIcon.setColorFilter(
                ACCENT
        );

        header.addView(
                streamingIcon,
                new LinearLayout.LayoutParams(
                        dp(25),
                        dp(25)
                )
        );


        TextView title =
                new TextView(
                        activity
                );

        title.setText(
                "Preparing playback"
        );

        title.setTextColor(
                TEXT
        );

        title.setTextSize(
                19
        );

        title.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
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


        ImageView close =
                new ImageView(
                        activity
                );

        close.setImageResource(
                R.drawable.ic_settings_back
        );

        close.setColorFilter(
                TEXT
        );

        close.setPadding(
                dp(7),
                dp(7),
                dp(7),
                dp(7)
        );

        close.setContentDescription(
                "Cancel"
        );

        close.setOnClickListener(
                new View.OnClickListener() {
                    @Override
                    public void onClick(
                            View v) {

                        if (cancelAction != null) {
                            cancelAction.run();
                        }

                        dismiss();
                    }
                }
        );

        header.addView(
                close,
                new LinearLayout.LayoutParams(
                        dp(40),
                        dp(40)
                )
        );

        root.addView(
                header
        );


        TextView media =
                new TextView(
                        activity
                );

        media.setText(
                mediaTitle == null
                        ?
                ""
                        :
                mediaTitle.trim()
        );

        media.setTextColor(
                MUTED
        );

        media.setTextSize(
                13
        );

        media.setMaxLines(
                2
        );

        LinearLayout.LayoutParams mediaParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        mediaParams.topMargin =
                dp(4);

        root.addView(
                media,
                mediaParams
        );


        LinearLayout panel =
                new LinearLayout(
                        activity
                );

        panel.setOrientation(
                LinearLayout.HORIZONTAL
        );

        panel.setGravity(
                Gravity.CENTER_VERTICAL
        );

        panel.setPadding(
                dp(14),
                dp(14),
                dp(14),
                dp(14)
        );

        panel.setBackground(
                rounded(
                        PANEL,
                        14,
                        BORDER
                )
        );

        LinearLayout.LayoutParams panelParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        panelParams.topMargin =
                dp(18);

        root.addView(
                panel,
                panelParams
        );


        statusIcon =
                new ImageView(
                        activity
                );

        statusIcon.setImageResource(
                R.drawable.ic_settings_sources
        );

        statusIcon.setColorFilter(
                ACCENT
        );

        panel.addView(
                statusIcon,
                new LinearLayout.LayoutParams(
                        dp(25),
                        dp(25)
                )
        );


        LinearLayout copy =
                new LinearLayout(
                        activity
                );

        copy.setOrientation(
                LinearLayout.VERTICAL
        );

        LinearLayout.LayoutParams copyParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );

        copyParams.leftMargin =
                dp(13);

        panel.addView(
                copy,
                copyParams
        );


        statusText =
                new TextView(
                        activity
                );

        statusText.setText(
                "Preparing playback"
        );

        statusText.setTextColor(
                TEXT
        );

        statusText.setTextSize(
                15
        );

        statusText.setTypeface(
                Typeface.DEFAULT,
                Typeface.BOLD
        );

        statusText.setMaxLines(
                2
        );

        copy.addView(
                statusText
        );


        messageText =
                new TextView(
                        activity
                );

        messageText.setText(
                "Checking media identity"
        );

        messageText.setTextColor(
                MUTED
        );

        messageText.setTextSize(
                12
        );

        messageText.setPadding(
                0,
                dp(3),
                0,
                0
        );

        messageText.setMaxLines(
                3
        );

        copy.addView(
                messageText
        );


        progress =
                new ProgressBar(
                        activity
                );

        progress.setIndeterminate(
                true
        );

        progress.setIndeterminateTintList(
                ColorStateList.valueOf(
                        ACCENT
                )
        );

        panel.addView(
                progress,
                new LinearLayout.LayoutParams(
                        dp(27),
                        dp(27)
                )
        );


        LinearLayout engineRow =
                new LinearLayout(
                        activity
                );

        engineRow.setOrientation(
                LinearLayout.HORIZONTAL
        );

        engineRow.setGravity(
                Gravity.CENTER_VERTICAL
        );

        LinearLayout.LayoutParams engineParams =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );

        engineParams.topMargin =
                dp(14);

        root.addView(
                engineRow,
                engineParams
        );


        ImageView engineIcon =
                new ImageView(
                        activity
                );

        engineIcon.setImageResource(
                R.drawable.ic_settings_server
        );

        engineIcon.setColorFilter(
                MUTED
        );

        engineRow.addView(
                engineIcon,
                new LinearLayout.LayoutParams(
                        dp(18),
                        dp(18)
                )
        );


        engineText =
                new TextView(
                        activity
                );

        engineText.setText(
                "Streamix source engine"
        );

        engineText.setTextColor(
                MUTED
        );

        engineText.setTextSize(
                12
        );

        LinearLayout.LayoutParams engineTextParams =
                new LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f
                );

        engineTextParams.leftMargin =
                dp(9);

        engineRow.addView(
                engineText,
                engineTextParams
        );


        dialog.setContentView(
                root
        );

        dialog.setOnCancelListener(
                d -> {
                    if (cancelAction != null) {
                        cancelAction.run();
                    }
                }
        );

        dialog.show();


        Window window =
                dialog.getWindow();

        if (window != null) {

            window.setBackgroundDrawable(
                    new ColorDrawable(
                            Color.TRANSPARENT
                    )
            );

            window.setGravity(
                    Gravity.CENTER
            );

            WindowManager.LayoutParams attrs =
                    window.getAttributes();

            attrs.width =
                    Math.min(
                            dp(420),
                            activity
                                    .getResources()
                                    .getDisplayMetrics()
                                    .widthPixels
                                    -
                            dp(34)
                    );

            attrs.height =
                    WindowManager.LayoutParams.WRAP_CONTENT;

            attrs.dimAmount =
                    0.64f;

            window.addFlags(
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND
            );

            window.setAttributes(
                    attrs
            );
        }
    }


    public void update(
            int step,
            String title,
            String message,
            String engine) {

        if (
                dialog == null
                        ||
                !dialog.isShowing()
        ) {
            return;
        }

        if (statusText != null) {
            statusText.setText(
                    title == null
                            ?
                    ""
                            :
                    title
            );
        }

        if (messageText != null) {
            messageText.setText(
                    message == null
                            ?
                    ""
                            :
                    message
            );
        }

        if (
                engineText != null
                        &&
                engine != null
                        &&
                !engine.trim().isEmpty()
        ) {
            engineText.setText(
                    engine.trim()
            );
        }

        if (step == STEP_IDENTITY) {

            statusIcon.setImageResource(
                    R.drawable.ic_settings_player
            );

            statusIcon.setColorFilter(
                    ACCENT
            );

            progress.setVisibility(
                    View.VISIBLE
            );

        } else if (
                step == STEP_SEARCHING
        ) {

            statusIcon.setImageResource(
                    R.drawable.ic_settings_sources
            );

            statusIcon.setColorFilter(
                    ACCENT
            );

            progress.setVisibility(
                    View.VISIBLE
            );

        } else if (
                step == STEP_PREPARING
        ) {

            statusIcon.setImageResource(
                    R.drawable.ic_settings_server
            );

            statusIcon.setColorFilter(
                    ACCENT
            );

            progress.setVisibility(
                    View.VISIBLE
            );

        } else if (
                step == STEP_READY
        ) {

            statusIcon.setImageResource(
                    R.drawable.ic_settings_check
            );

            statusIcon.setColorFilter(
                    ACCENT
            );

            progress.setVisibility(
                    View.GONE
            );

        } else if (
                step == STEP_ERROR
        ) {

            statusIcon.setImageResource(
                    R.drawable.ic_settings_warning
            );

            statusIcon.setColorFilter(
                    ERROR
            );

            progress.setVisibility(
                    View.GONE
            );
        }
    }


    public void dismiss() {

        if (
                dialog != null
                        &&
                dialog.isShowing()
        ) {

            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }

        dialog =
                null;
    }


    private GradientDrawable rounded(
            int fill,
            int radiusDp,
            int stroke) {

        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(
                fill
        );

        drawable.setCornerRadius(
                dp(radiusDp)
        );

        drawable.setStroke(
                dp(1),
                stroke
        );

        return drawable;
    }


    private int dp(
            int value) {

        return Math.round(
                value
                        *
                activity
                        .getResources()
                        .getDisplayMetrics()
                        .density
        );
    }
}
