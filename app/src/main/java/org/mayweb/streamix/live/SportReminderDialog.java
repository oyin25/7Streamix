package org.mayweb.streamix.live;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import org.mayweb.streamix.R;
import org.mayweb.streamix.StreamixTvPlayers;

import java.util.ArrayList;

/**
 * Compact card shown when someone opens a match that has not started:
 * pick how early to be reminded, set / update / cancel the reminder, or try
 * the stream anyway.
 */
public final class SportReminderDialog {

    private static final long OFFER_WINDOW_MS = 2L * 60L * 1000L;

    private SportReminderDialog() {
    }

    /** True for matches that are still a while away. */
    public static boolean shouldOffer(SportEvent event) {
        return event != null
                && event.state == SportEvent.State.UPCOMING
                && event.startMs > System.currentTimeMillis() + OFFER_WINDOW_MS;
    }

    public static void show(Activity activity, SportEvent event, Runnable tryStream) {
        show(activity, event, tryStream, null);
    }

    public static void show(final Activity activity, final SportEvent event,
                            final Runnable tryStream, final Runnable onChanged) {
        final Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setDimAmount(0.65f);
        }

        final boolean tv = StreamixTvPlayers.isTv(activity);
        final boolean already = SportReminderManager.isSet(activity, event.key);
        final long now = System.currentTimeMillis();
        final int accent = ContextCompat.getColor(activity, R.color.live_accent);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(activity, 20), dp(activity, 18), dp(activity, 20), dp(activity, 18));
        card.setBackground(shape(0xFF111419, dp(activity, 14), dp(activity, 1), 0x26FFFFFF));

        TextView kicker = label(activity,
                already ? "REMINDER SET" : "NOT STARTED YET", 10f, accent, true);
        kicker.setLetterSpacing(0.12f);
        card.addView(kicker);

        TextView title = label(activity, event.title, 18f, Color.WHITE, true);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = wrap();
        titleParams.topMargin = dp(activity, 6);
        card.addView(title, titleParams);

        String league = event.league == null || event.league.isEmpty()
                ? event.sport : event.league;
        String line = SportTimeText.dateTime(activity, event.startMs, now)
                + "  \u00B7  " + SportTimeText.countdown(event.startMs - now);
        if (league != null && !league.isEmpty()) line = league + "  \u00B7  " + line;

        TextView sub = label(activity, line, 12f,
                ContextCompat.getColor(activity, R.color.live_text_secondary), false);
        LinearLayout.LayoutParams subParams = wrap();
        subParams.topMargin = dp(activity, 4);
        card.addView(sub, subParams);

        // ---- lead time chips ----
        TextView chipsLabel = label(activity, "Remind me", 11f,
                ContextCompat.getColor(activity, R.color.live_text_muted), false);
        LinearLayout.LayoutParams chipsLabelParams = wrap();
        chipsLabelParams.topMargin = dp(activity, 16);
        card.addView(chipsLabel, chipsLabelParams);

        long initial = already
                ? SportReminderManager.leadOf(activity, event.key)
                : SportReminderManager.lastLead(activity);
        final long[] selected = {pickLead(event, initial, now)};

        final ArrayList<TextView> chips = new ArrayList<TextView>();
        LinearLayout chipRow = new LinearLayout(activity);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);

        for (final long lead : SportReminderManager.LEADS) {
            final boolean fits = SportReminderManager.leadFits(event.startMs, lead, now);
            final TextView chip = label(activity, SportReminderManager.leadLabel(lead),
                    12f, Color.WHITE, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(activity, 11), 0, dp(activity, 11), 0);
            chip.setTag(Long.valueOf(lead));
            chip.setBackground(chipBackground(activity, accent));
            chip.setAlpha(fits ? 1f : 0.35f);
            chip.setFocusable(fits);
            chip.setClickable(fits);

            if (fits) {
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        selected[0] = lead;
                        refreshChips(chips, selected[0], accent);
                    }
                });
            }

            chips.add(chip);
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 32));
            chipParams.rightMargin = dp(activity, 6);
            chipRow.addView(chip, chipParams);
        }
        refreshChips(chips, selected[0], accent);

        LinearLayout.LayoutParams chipRowParams = wrap();
        chipRowParams.topMargin = dp(activity, 6);
        card.addView(chipRow, chipRowParams);

        final boolean needsOverlay = tv && Build.VERSION.SDK_INT >= 29
                && !SportReminderManager.canPopUp(activity);
        if (needsOverlay) {
            TextView hint = label(activity,
                    "To pop up while you watch other apps, allow \u201CDisplay over other apps\u201D for Streamix.",
                    11f, ContextCompat.getColor(activity, R.color.live_text_muted), false);
            LinearLayout.LayoutParams hintParams = wrap();
            hintParams.topMargin = dp(activity, 12);
            card.addView(hint, hintParams);
        }

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsParams = wrap();
        buttonsParams.topMargin = dp(activity, 16);
        card.addView(buttons, buttonsParams);

        final TextView primary = button(activity,
                already ? "Update" : "Remind me", true, accent);
        primary.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selected[0] < 0L) {
                    Toast.makeText(activity, "This match is about to start",
                            Toast.LENGTH_SHORT).show();
                } else if (SportReminderManager.set(activity, event, selected[0])) {
                    long trigger = SportReminderManager.triggerFor(
                            event.startMs, System.currentTimeMillis(), selected[0]);
                    Toast.makeText(activity,
                            "Reminder set for "
                                    + SportTimeText.clock(activity, trigger)
                                    + (selected[0] > 0L ? " (" + SportReminderManager
                                    .leadLabel(selected[0]) + " before)" : ""),
                            Toast.LENGTH_SHORT).show();
                    askNotificationPermission(activity, tv);
                    if (onChanged != null) onChanged.run();
                } else {
                    Toast.makeText(activity, "This match is about to start",
                            Toast.LENGTH_SHORT).show();
                }
                dialog.dismiss();
            }
        });
        buttons.addView(primary, buttonParams(activity));

        if (already) {
            TextView cancel = button(activity, "Cancel", false, accent);
            cancel.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    SportReminderManager.cancel(activity, event.key);
                    Toast.makeText(activity, "Reminder cancelled", Toast.LENGTH_SHORT).show();
                    if (onChanged != null) onChanged.run();
                    dialog.dismiss();
                }
            });
            buttons.addView(cancel, buttonParams(activity));
        }

        TextView stream = button(activity, "Try stream", false, accent);
        stream.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                if (tryStream != null) tryStream.run();
            }
        });
        buttons.addView(stream, buttonParams(activity));

        if (needsOverlay) {
            TextView allow = button(activity, "Allow pop-up", false, accent);
            allow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        activity.startActivity(new Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + activity.getPackageName())));
                    } catch (Throwable error) {
                        Toast.makeText(activity,
                                "This TV has no setting for pop-ups",
                                Toast.LENGTH_SHORT).show();
                    }
                    dialog.dismiss();
                }
            });
            buttons.addView(allow, buttonParams(activity));
        }

        dialog.setContentView(card, new ViewGroup.LayoutParams(
                dp(activity, tv ? 440 : 340), ViewGroup.LayoutParams.WRAP_CONTENT));
        dialog.show();
        primary.requestFocus();
    }

    /** The wanted lead if it fits, otherwise the longest one that does (or -1). */
    private static long pickLead(SportEvent event, long wanted, long now) {
        if (wanted >= 0L && SportReminderManager.leadFits(event.startMs, wanted, now)) {
            return wanted;
        }
        long best = -1L;
        for (long option : SportReminderManager.LEADS) {
            if (option <= wanted && SportReminderManager.leadFits(event.startMs, option, now)) {
                best = option;
            }
        }
        if (best >= 0L) return best;

        for (long option : SportReminderManager.LEADS) {
            if (SportReminderManager.leadFits(event.startMs, option, now)) return option;
        }
        return -1L;
    }

    private static void refreshChips(ArrayList<TextView> chips, long selected, int accent) {
        for (TextView chip : chips) {
            long lead = ((Long) chip.getTag()).longValue();
            boolean on = lead == selected;
            chip.setSelected(on);
            chip.setTextColor(on ? accent : Color.WHITE);
        }
    }

    private static void askNotificationPermission(Activity activity, boolean tv) {
        if (tv || Build.VERSION.SDK_INT < 33) return;
        try {
            String permission = "android.permission.POST_NOTIFICATIONS";
            if (activity.checkSelfPermission(permission)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(new String[]{permission}, 4711);
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------------

    private static StateListDrawable chipBackground(Activity a, int accent) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},
                shape(0xFF262B33, dp(a, 8), dp(a, 2), 0xFFFFFFFF));
        states.addState(new int[]{android.R.attr.state_selected},
                shape(0x26FFC107, dp(a, 8), dp(a, 1), accent));
        states.addState(new int[]{},
                shape(0xFF1B1F26, dp(a, 8), 0, 0));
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
        params.rightMargin = dp(a, 8);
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
