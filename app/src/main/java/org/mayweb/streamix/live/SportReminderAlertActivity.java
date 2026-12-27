package org.mayweb.streamix.live;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.load.resource.bitmap.GranularRoundedCorners;

import org.mayweb.streamix.LiveTvActivity;
import org.mayweb.streamix.R;

/**
 * Small "match starting" card shown when a reminder fires. Works on TV, where
 * system notifications are usually not displayed.
 */
public class SportReminderAlertActivity extends Activity {

    static final String EXTRA_KEY = "reminder_key";
    static final String EXTRA_TITLE = "reminder_title";
    static final String EXTRA_SUBTITLE = "reminder_subtitle";
    static final String EXTRA_ART = "reminder_art";
    static final String EXTRA_START = "reminder_start";

    private static final long AUTO_CLOSE_MS = 90000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Ringtone ringtone;
    private String key = "";

    private final Runnable closeRun = new Runnable() {
        @Override
        public void run() {
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            if (Build.VERSION.SDK_INT >= 27) {
                setShowWhenLocked(true);
                setTurnScreenOn(true);
            } else {
                getWindow().addFlags(
                        WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
            }
        } catch (Throwable ignored) {
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().setDimAmount(0.72f);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        Intent intent = getIntent();
        key = text(intent, EXTRA_KEY);
        String title = text(intent, EXTRA_TITLE);
        String subtitle = text(intent, EXTRA_SUBTITLE);
        String art = text(intent, EXTRA_ART);
        long start = intent == null ? 0L : intent.getLongExtra(EXTRA_START, 0L);

        setContentView(build(title, subtitle, art, start));

        try {
            ringtone = RingtoneManager.getRingtone(this,
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
            if (ringtone != null) ringtone.play();
        } catch (Throwable ignored) {
        }

        handler.postDelayed(closeRun, AUTO_CLOSE_MS);
    }

    private View build(String title, String subtitle, String art, long start) {
        int accent = ContextCompat.getColor(this, R.color.live_accent);

        FrameLayout root = new FrameLayout(this);
        root.setClickable(true);
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        final LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(shape(0xFF111419, dp(16), dp(1), 0x26FFFFFF));
        card.setClickable(true);

        if (!art.isEmpty()) {
            ImageView banner = new ImageView(this);
            banner.setScaleType(ImageView.ScaleType.CENTER_CROP);
            banner.setBackgroundColor(ContextCompat.getColor(this, R.color.live_surface_3));
            card.addView(banner, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(150)));

            Glide.with(getApplicationContext())
                    .load(art)
                    .override(dp(800), dp(300))
                    .transform(new CenterCrop(),
                            new GranularRoundedCorners(dp(16), dp(16), 0, 0))
                    .into(banner);
        }

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(16), dp(20), dp(18));
        card.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        long diff = start - System.currentTimeMillis();
        String when = SportReminderManager.inLabel(diff);
        TextView kicker = label(diff < 60000L ? "STARTING NOW" : "STARTING SOON",
                11f, accent, true);
        kicker.setLetterSpacing(0.12f);
        body.addView(kicker);

        TextView titleView = label(title, 20f, Color.WHITE, true);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = wrap();
        titleParams.topMargin = dp(6);
        body.addView(titleView, titleParams);

        String line = subtitle;
        if (!when.isEmpty()) line = (line.isEmpty() ? "" : line + "  \u00B7  ") + "Starts " + when;
        TextView sub = label(line, 13f,
                ContextCompat.getColor(this, R.color.live_text_secondary), false);
        LinearLayout.LayoutParams subParams = wrap();
        subParams.topMargin = dp(4);
        body.addView(sub, subParams);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsParams = wrap();
        buttonsParams.topMargin = dp(18);
        body.addView(buttons, buttonsParams);

        final TextView watch = button("Watch now", true, accent);
        watch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                watchNow();
            }
        });
        buttons.addView(watch, buttonParams());

        TextView dismiss = button("Dismiss", false, accent);
        dismiss.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        buttons.addView(dismiss, buttonParams());

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
                dp(400), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(card, cardParams);

        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(240L)
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .withLayer()
                .start();

        watch.post(new Runnable() {
            @Override
            public void run() {
                watch.requestFocus();
            }
        });

        return root;
    }

    private void watchNow() {
        Intent intent = new Intent(this, LiveTvActivity.class);
        intent.putExtra(LiveTvActivity.EXTRA_PLAY_EVENT_KEY, key);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try {
            if (ringtone != null) ringtone.stop();
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    // ---------------------------------------------------------------------

    private String text(Intent intent, String name) {
        if (intent == null) return "";
        String value = intent.getStringExtra(name);
        return value == null ? "" : value;
    }

    private TextView label(String value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setIncludeFontPadding(false);
        return view;
    }

    private TextView button(String value, boolean primary, int accent) {
        TextView view = label(value, 13f, primary ? 0xFF14120A : Color.WHITE, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(18), 0, dp(18), 0);
        view.setFocusable(true);
        view.setClickable(true);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                shape(primary ? accent : 0xFF262B33, dp(10), dp(2), 0xFFFFFFFF));
        states.addState(new int[]{},
                shape(primary ? accent : 0xFF1B1F26, dp(10), 0, 0));
        states.setEnterFadeDuration(120);
        states.setExitFadeDuration(120);
        view.setBackground(states);
        return view;
    }

    private LinearLayout.LayoutParams buttonParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        params.rightMargin = dp(10);
        return params;
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private GradientDrawable shape(int fill, int radius, int strokeWidth, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0) drawable.setStroke(strokeWidth, strokeColor);
        return drawable;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
