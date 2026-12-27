package org.mayweb.streamix.live;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import org.mayweb.streamix.R;
import org.mayweb.streamix.StreamixTvPlayers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

/** "My reminders": every reminder in one place, with cancel and open. */
public final class SportRemindersDialog {

    public interface Opener {
        void open(String eventKey);
    }

    private static final long KEEP_AFTER_START_MS = 45L * 60L * 1000L;

    private SportRemindersDialog() {
    }

    public static void show(final Activity activity, final Runnable onChanged,
                            final Opener opener) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setDimAmount(0.65f);
        }

        boolean tv = StreamixTvPlayers.isTv(activity);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 18), dp(activity, 16), dp(activity, 18), dp(activity, 14));
        card.setBackground(shape(0xFF111419, dp(activity, 14), dp(activity, 1), 0x26FFFFFF));

        int widthDp = tv ? 480 : 360;
        int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(dp(activity, widthDp), screenWidth - dp(activity, 32));

        render(activity, dialog, card, onChanged, opener);

        dialog.setContentView(card, new ViewGroup.LayoutParams(
                width, ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.show();
    }

    private static void render(final Activity activity, final Dialog dialog,
                               final LinearLayout card, final Runnable onChanged,
                               final Opener opener) {
        card.removeAllViews();

        final int accent = ContextCompat.getColor(activity, R.color.live_accent);
        long now = System.currentTimeMillis();

        ArrayList<SportReminderStore.Reminder> list = new ArrayList<SportReminderStore.Reminder>();
        for (SportReminderStore.Reminder reminder : SportReminderStore.all(activity)) {
            if (reminder.startMs + KEEP_AFTER_START_MS >= now) list.add(reminder);
        }
        Collections.sort(list, new Comparator<SportReminderStore.Reminder>() {
            @Override
            public int compare(SportReminderStore.Reminder a, SportReminderStore.Reminder b) {
                return a.startMs < b.startMs ? -1 : (a.startMs > b.startMs ? 1 : 0);
            }
        });

        // header
        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = label(activity, "Reminders", 18f, Color.WHITE, true);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView count = label(activity,
                list.size() + (list.size() == 1 ? " match" : " matches"), 12f,
                ContextCompat.getColor(activity, R.color.live_text_muted), false);
        header.addView(count);
        card.addView(header, wrap());

        if (list.isEmpty()) {
            TextView empty = label(activity,
                    "No reminders yet.\nOpen a match that hasn\u2019t started and choose Remind me.",
                    13f, ContextCompat.getColor(activity, R.color.live_text_secondary), false);
            empty.setLineSpacing(0f, 1.15f);
            LinearLayout.LayoutParams emptyParams = wrap();
            emptyParams.topMargin = dp(activity, 16);
            emptyParams.bottomMargin = dp(activity, 8);
            card.addView(empty, emptyParams);
        } else {
            LinearLayout rows = new LinearLayout(activity);
            rows.setOrientation(LinearLayout.VERTICAL);

            for (final SportReminderStore.Reminder reminder : list) {
                rows.addView(row(activity, reminder, now, accent, new Runnable() {
                    @Override
                    public void run() {
                        SportReminderManager.cancel(activity, reminder.key);
                        if (onChanged != null) onChanged.run();
                        render(activity, dialog, card, onChanged, opener);
                    }
                }, new Runnable() {
                    @Override
                    public void run() {
                        dialog.dismiss();
                        if (opener != null) opener.open(reminder.key);
                    }
                }));
            }

            ScrollView scroll = new ScrollView(activity);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.addView(rows, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            int maxHeight = (int) (activity.getResources().getDisplayMetrics().heightPixels * 0.55f);
            LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            scrollParams.topMargin = dp(activity, 12);
            card.addView(new CappedFrame(activity, scroll, maxHeight), scrollParams);
        }

        // footer
        LinearLayout footer = new LinearLayout(activity);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.END);
        LinearLayout.LayoutParams footerParams = wrap();
        footerParams.topMargin = dp(activity, 12);
        card.addView(footer, footerParams);

        if (list.size() > 1) {
            TextView clear = button(activity, "Cancel all", false, accent);
            clear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (SportReminderStore.Reminder reminder : SportReminderStore.all(activity)) {
                        SportReminderManager.cancel(activity, reminder.key);
                    }
                    if (onChanged != null) onChanged.run();
                    render(activity, dialog, card, onChanged, opener);
                }
            });
            footer.addView(clear, buttonParams(activity));
        }

        final TextView close = button(activity, "Close", true, accent);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        footer.addView(close, buttonParams(activity));
        close.post(new Runnable() {
            @Override
            public void run() {
                // Land on the first reminder so OK / click works straight away.
                View first = card.findViewWithTag("reminder_row");
                if (first != null) first.requestFocus();
                else close.requestFocus();
            }
        });
    }

    private static View row(final Activity activity, SportReminderStore.Reminder reminder,
                            long now, int accent, final Runnable cancel, final Runnable open) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 8), dp(activity, 10));
        row.setFocusable(true);
        row.setClickable(true);
        row.setTag("reminder_row");
        row.setBackground(rowBackground(activity, accent));
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open.run();
            }
        });

        LinearLayout text = new LinearLayout(activity);
        text.setOrientation(LinearLayout.VERTICAL);

        TextView name = label(activity, reminder.title, 14f, Color.WHITE, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(name);

        long diff = reminder.startMs - now;
        String when = SportTimeText.dateTime(activity, reminder.startMs, now);
        TextView time = label(activity, when, 12f,
                ContextCompat.getColor(activity, R.color.live_text_secondary), false);
        LinearLayout.LayoutParams timeParams = wrap();
        timeParams.topMargin = dp(activity, 3);
        text.addView(time, timeParams);

        String left = diff >= 0L ? SportTimeText.countdown(diff)
                : SportTimeText.sinceStart(reminder.startMs, now);
        String alert = reminder.leadMs > 0L
                ? "  \u00B7  alert " + SportReminderManager.leadLabel(reminder.leadMs) + " before"
                : "  \u00B7  alert at start";
        TextView status = label(activity, left + alert, 11f, accent, true);
        LinearLayout.LayoutParams statusParams = wrap();
        statusParams.topMargin = dp(activity, 3);
        text.addView(status, statusParams);

        row.addView(text, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView remove = label(activity, "Cancel", 12f, Color.WHITE, true);
        remove.setGravity(Gravity.CENTER);
        remove.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        remove.setFocusable(true);
        remove.setClickable(true);
        remove.setBackground(smallButton(activity));
        remove.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancel.run();
            }
        });
        LinearLayout.LayoutParams removeParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 32));
        removeParams.leftMargin = dp(activity, 8);
        row.addView(remove, removeParams);

        LinearLayout.LayoutParams rowParams = wrap();
        rowParams.bottomMargin = dp(activity, 6);
        row.setLayoutParams(rowParams);
        return row;
    }

    /** A frame that never grows taller than {@code maxHeight}. */
    private static final class CappedFrame extends android.widget.FrameLayout {
        private final int maxHeight;

        CappedFrame(Activity activity, View child, int maxHeight) {
            super(activity);
            this.maxHeight = maxHeight;
            addView(child, new LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int capped = View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST);
            super.onMeasure(widthSpec, capped);
        }
    }

    // ---------------------------------------------------------------------

    private static StateListDrawable rowBackground(Activity a, int accent) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                shape(0xFF20252D, dp(a, 10), dp(a, 2), accent));
        states.addState(new int[]{},
                shape(0xFF171B21, dp(a, 10), 0, 0));
        states.setEnterFadeDuration(120);
        states.setExitFadeDuration(120);
        return states;
    }

    private static StateListDrawable smallButton(Activity a) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                shape(0xFF2C323B, dp(a, 8), dp(a, 2), 0xFFFFFFFF));
        states.addState(new int[]{},
                shape(0xFF232830, dp(a, 8), 0, 0));
        states.setEnterFadeDuration(120);
        states.setExitFadeDuration(120);
        return states;
    }

    private static TextView label(Activity a, String value, float sizeSp, int color, boolean bold) {
        TextView view = new TextView(a);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setIncludeFontPadding(false);
        return view;
    }

    private static TextView button(Activity a, String value, boolean primary, int accent) {
        TextView view = label(a, value, 12f, primary ? 0xFF14120A : Color.WHITE, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(a, 14), 0, dp(a, 14), 0);
        view.setFocusable(true);
        view.setClickable(true);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                shape(primary ? accent : 0xFF262B33, dp(a, 8), dp(a, 2), 0xFFFFFFFF));
        states.addState(new int[]{},
                shape(primary ? accent : 0xFF1B1F26, dp(a, 8), 0, 0));
        states.setEnterFadeDuration(120);
        states.setExitFadeDuration(120);
        view.setBackground(states);
        return view;
    }

    private static LinearLayout.LayoutParams buttonParams(Activity a) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(a, 36));
        params.leftMargin = dp(a, 8);
        return params;
    }

    private static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static GradientDrawable shape(int fill, int radius, int strokeWidth, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (strokeWidth > 0) drawable.setStroke(strokeWidth, strokeColor);
        return drawable;
    }

    private static int dp(Activity a, int value) {
        return (int) (value * a.getResources().getDisplayMetrics().density + 0.5f);
    }
}
