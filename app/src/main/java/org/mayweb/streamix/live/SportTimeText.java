package org.mayweb.streamix.live;

import android.content.Context;
import android.text.format.DateFormat;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Match time, date and countdown wording shared by every Sport screen. */
public final class SportTimeText {

    private static final String DOT = "  \u00B7  ";

    private SportTimeText() {
    }

    /** "7:45 PM" or "19:45", following the device's 12/24-hour setting. */
    public static String clock(Context context, long millis) {
        return DateFormat.getTimeFormat(context).format(new Date(millis));
    }

    /** "Today", "Tomorrow", "Yesterday", or "Sat 18 Dec". */
    public static String day(long millis, long now) {
        long days = Math.round((startOfDay(millis) - startOfDay(now)) / 86400000.0);

        if (days == 0L) return "Today";
        if (days == 1L) return "Tomorrow";
        if (days == -1L) return "Yesterday";

        Calendar a = Calendar.getInstance();
        Calendar b = Calendar.getInstance();
        a.setTimeInMillis(now);
        b.setTimeInMillis(millis);
        String pattern = a.get(Calendar.YEAR) == b.get(Calendar.YEAR)
                ? "EEE d MMM" : "EEE d MMM yyyy";
        return new SimpleDateFormat(pattern, Locale.getDefault()).format(new Date(millis));
    }

    /** "Sat 18 Dec  ·  7:45 PM". */
    public static String dateTime(Context context, long millis, long now) {
        return day(millis, now) + DOT + clock(context, millis);
    }

    /** "22 min left", "5h 20m left", "1 day 4h left", "3 days left". */
    public static String countdown(long diffMs) {
        if (diffMs < 60000L) return "Starting now";

        long minutes = diffMs / 60000L;
        if (minutes < 60L) return minutes + " min left";

        long hours = minutes / 60L;
        long restMinutes = minutes % 60L;
        if (hours < 24L) {
            return restMinutes == 0L
                    ? hours + "h left"
                    : hours + "h " + restMinutes + "m left";
        }

        long days = hours / 24L;
        long restHours = hours % 24L;
        String unit = days == 1L ? " day" : " days";
        if (days < 3L && restHours > 0L) {
            return days + unit + " " + restHours + "h left";
        }
        return days + unit + " left";
    }

    /** "Just started", "Started 22 min ago", "Started 2h 10m ago". */
    public static String sinceStart(long startMs, long now) {
        long minutes = (now - startMs) / 60000L;
        if (minutes < 1L) return "Just started";
        if (minutes < 60L) return "Started " + minutes + " min ago";

        long hours = minutes / 60L;
        long rest = minutes % 60L;
        if (hours < 24L) {
            return rest == 0L
                    ? "Started " + hours + "h ago"
                    : "Started " + hours + "h " + rest + "m ago";
        }
        return "Live now";
    }

    private static long startOfDay(long millis) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(millis);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTimeInMillis();
    }
}
