package org.mayweb.streamix.live;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import androidx.core.app.NotificationCompat;

import org.mayweb.streamix.LiveTvActivity;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Local reminders for matches that have not started.
 *
 * Everything runs on the device that set the reminder, so a TV-only viewer is
 * covered without a phone or an account. Alarms are rebuilt after a reboot or
 * an app update by {@link SportReminderReceiver}.
 */
public final class SportReminderManager {

    /** How long before kickoff the reminder fires. */
    public static final long LEAD_MS = 5L * 60L * 1000L;

    static final String ACTION_FIRE = "org.mayweb.streamix.SPORT_REMINDER_FIRE";
    static final String CHANNEL_ID = "streamix_sport_reminders";

    private static final long LATE_GRACE_MS = 45L * 60L * 1000L;

    private SportReminderManager() {
    }

    // ---------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------

    /** Lead times offered to the viewer, in milliseconds (0 = at kickoff). */
    public static final long[] LEADS = {
            0L, 5L * 60000L, 15L * 60000L, 30L * 60000L};

    public static boolean isSet(Context context, String key) {
        return SportReminderStore.get(context, key) != null;
    }

    /** Keys of every match that has a reminder, for quick lookups while drawing lists. */
    public static java.util.HashSet<String> keys(Context context) {
        java.util.HashSet<String> out = new java.util.HashSet<String>();
        long now = System.currentTimeMillis();
        for (SportReminderStore.Reminder reminder : SportReminderStore.all(context)) {
            if (reminder.startMs + LATE_GRACE_MS >= now) out.add(reminder.key);
        }
        return out;
    }

    /** The lead time of an existing reminder, or -1 when there is none. */
    public static long leadOf(Context context, String key) {
        SportReminderStore.Reminder reminder = SportReminderStore.get(context, key);
        return reminder == null ? -1L : reminder.leadMs;
    }

    public static long lastLead(Context context) {
        return SportReminderStore.lastLead(context);
    }

    public static String leadLabel(long leadMs) {
        if (leadMs <= 0L) return "At start";
        return (leadMs / 60000L) + " min";
    }

    /** True when a reminder with this lead can still fire before kickoff. */
    public static boolean leadFits(long startMs, long leadMs, long now) {
        return triggerFor(startMs, now, leadMs) > 0L;
    }

    /** @return false when the match has already started (or starts in seconds). */
    public static boolean set(Context context, SportEvent event) {
        return set(context, event, lastLead(context));
    }

    public static boolean set(Context context, SportEvent event, long leadMs) {
        long now = System.currentTimeMillis();

        // If the chosen lead no longer fits, use the longest one that does.
        long lead = leadMs;
        if (!leadFits(event.startMs, lead, now)) {
            lead = -1L;
            for (long option : LEADS) {
                if (option <= leadMs && leadFits(event.startMs, option, now)) lead = option;
            }
        }
        if (lead < 0L) return false;

        long trigger = triggerFor(event.startMs, now, lead);
        if (trigger <= 0L) return false;

        SportReminderStore.Reminder reminder = new SportReminderStore.Reminder();
        reminder.key = event.key;
        reminder.title = event.title;
        reminder.subtitle = event.league == null || event.league.isEmpty()
                ? event.sport : event.league;
        reminder.art = event.artwork() == null ? "" : event.artwork();
        reminder.startMs = event.startMs;
        reminder.triggerMs = trigger;
        reminder.leadMs = lead;

        SportReminderStore.put(context, reminder);
        SportReminderStore.setLastLead(context, lead);
        schedule(context, event.key, trigger);
        return true;
    }

    public static void cancel(Context context, String key) {
        SportReminderStore.remove(context, key);

        AlarmManager alarms = alarms(context);
        PendingIntent pending = receiverIntent(context, key, PendingIntent.FLAG_NO_CREATE);
        if (alarms != null && pending != null) {
            alarms.cancel(pending);
            pending.cancel();
        }
    }

    /** Rebuilds every alarm. Call after a reboot, app update or time change. */
    public static void restoreAll(Context context) {
        long now = System.currentTimeMillis();

        for (SportReminderStore.Reminder reminder : SportReminderStore.all(context)) {
            if (reminder.startMs + LATE_GRACE_MS < now) {
                SportReminderStore.remove(context, reminder.key);
                continue;
            }

            long trigger = reminder.triggerMs > now + 3000L ? reminder.triggerMs : now + 3000L;
            schedule(context, reminder.key, trigger);
        }
    }

    // ---------------------------------------------------------------------
    // Scheduling
    // ---------------------------------------------------------------------

    static long triggerFor(long startMs, long now) {
        return triggerFor(startMs, now, LEAD_MS);
    }

    /** When the alarm should fire, or 0 when that moment has already passed. */
    public static long triggerFor(long startMs, long now, long leadMs) {
        if (startMs <= 0L) return 0L;

        long trigger = startMs - Math.max(0L, leadMs);
        return trigger > now + 5000L ? trigger : 0L;
    }

    private static AlarmManager alarms(Context context) {
        return (AlarmManager) context.getApplicationContext()
                .getSystemService(Context.ALARM_SERVICE);
    }

    private static PendingIntent receiverIntent(Context context, String key, int flag) {
        Intent intent = new Intent(context, SportReminderReceiver.class);
        intent.setAction(ACTION_FIRE);
        intent.setData(Uri.parse("streamix-reminder://event/" + Uri.encode(key)));
        return PendingIntent.getBroadcast(
                context.getApplicationContext(), 0, intent,
                flag | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void schedule(Context context, String key, long trigger) {
        AlarmManager alarms = alarms(context);
        if (alarms == null) return;

        PendingIntent pending = receiverIntent(
                context, key, PendingIntent.FLAG_UPDATE_CURRENT);

        // Exact alarms need a permission on newer phones. If it is missing, or
        // the check itself is unavailable, fall back to an alarm-clock alarm,
        // which is exact and needs no permission.
        boolean exact = true;
        try {
            if (Build.VERSION.SDK_INT >= 31) exact = alarms.canScheduleExactAlarms();
        } catch (Throwable ignored) {
            exact = false;
        }

        try {
            if (exact) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pending);
            } else {
                Intent launch = context.getPackageManager()
                        .getLaunchIntentForPackage(context.getPackageName());
                PendingIntent show = PendingIntent.getActivity(
                        context.getApplicationContext(), 0,
                        launch == null ? new Intent() : launch,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(trigger, show), pending);
            }
        } catch (Throwable error) {
            try {
                alarms.set(AlarmManager.RTC_WAKEUP, trigger, pending);
            } catch (Throwable ignored) {
            }
        }
    }

    // ---------------------------------------------------------------------
    // Alert delivery (used by the receiver)
    // ---------------------------------------------------------------------

    static Intent alertIntent(Context context, SportReminderStore.Reminder reminder) {
        Intent intent = new Intent(context, SportReminderAlertActivity.class);
        intent.setData(Uri.parse("streamix-reminder-alert://event/" + Uri.encode(reminder.key)));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        intent.putExtra(SportReminderAlertActivity.EXTRA_KEY, reminder.key);
        intent.putExtra(SportReminderAlertActivity.EXTRA_TITLE, reminder.title);
        intent.putExtra(SportReminderAlertActivity.EXTRA_SUBTITLE, reminder.subtitle);
        intent.putExtra(SportReminderAlertActivity.EXTRA_ART, reminder.art);
        intent.putExtra(SportReminderAlertActivity.EXTRA_START, reminder.startMs);
        return intent;
    }

    /** Phones show this; many TV builds do not, so the alert screen is the main path there. */
    static void postNotification(Context context, SportReminderStore.Reminder reminder) {
        try {
            NotificationManager manager = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;

            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(new NotificationChannel(
                        CHANNEL_ID, "Sport reminders", NotificationManager.IMPORTANCE_HIGH));
            }

            Intent watch = new Intent(context, LiveTvActivity.class);
            watch.putExtra(LiveTvActivity.EXTRA_PLAY_EVENT_KEY, reminder.key);
            watch.setData(Uri.parse("streamix-reminder-watch://event/" + Uri.encode(reminder.key)));
            watch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

            int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
            PendingIntent content = PendingIntent.getActivity(context, 0, watch, flags);
            PendingIntent full = PendingIntent.getActivity(
                    context, 0, alertIntent(context, reminder), flags);

            NotificationCompat.Builder builder =
                    new NotificationCompat.Builder(context, CHANNEL_ID)
                            .setSmallIcon(context.getApplicationInfo().icon)
                            .setContentTitle(reminder.title)
                            .setContentText(inLabel(reminder.startMs - System.currentTimeMillis())
                                    .isEmpty() ? "Starting now" : "Starts "
                                    + inLabel(reminder.startMs - System.currentTimeMillis()))
                            .setCategory(NotificationCompat.CATEGORY_EVENT)
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .setDefaults(NotificationCompat.DEFAULT_ALL)
                            .setAutoCancel(true)
                            .setContentIntent(content)
                            .setFullScreenIntent(full, true);

            manager.notify(reminder.key.hashCode(), builder.build());
        } catch (Throwable ignored) {
        }
    }

    static boolean canPopUp(Context context) {
        if (Build.VERSION.SDK_INT < 29) return true;
        try {
            return Settings.canDrawOverlays(context);
        } catch (Throwable ignored) {
            return false;
        }
    }

    // ---------------------------------------------------------------------
    // Labels
    // ---------------------------------------------------------------------

    public static String whenLabel(Context context, long startMs) {
        Calendar now = Calendar.getInstance();
        Calendar then = Calendar.getInstance();
        then.setTimeInMillis(startMs);

        String time = android.text.format.DateFormat.getTimeFormat(context)
                .format(new Date(startMs));

        if (sameDay(now, then)) return "Today " + time;

        now.add(Calendar.DAY_OF_YEAR, 1);
        if (sameDay(now, then)) return "Tomorrow " + time;

        return new SimpleDateFormat("EEE d MMM", Locale.getDefault())
                .format(new Date(startMs)) + " " + time;
    }

    /** "in 5 min", "in 2h 10m", "in 3 days", or "" when it is under a minute away. */
    public static String inLabel(long diffMs) {
        long minutes = diffMs / 60000L;
        if (minutes < 1L) return "";
        if (minutes < 60L) return "in " + minutes + " min";

        long hours = minutes / 60L;
        if (hours < 48L) {
            long rest = minutes % 60L;
            return rest == 0L ? "in " + hours + "h" : "in " + hours + "h " + rest + "m";
        }
        return "in " + (hours / 24L) + " days";
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }
}
