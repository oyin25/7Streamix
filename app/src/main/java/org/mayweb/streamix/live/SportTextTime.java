package org.mayweb.streamix.live;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds a kickoff time written in plain text (title, release info or
 * description) when an add-on gives no machine-readable start time.
 *
 * Understands things like "Thursday, December 24, 2026 at 8:00 PM ET",
 * "24 Dec 2026 20:00 GMT" or "Dec 24 - 8pm EST". A time with no zone is read
 * as UTC. Returns 0 when nothing convincing is found.
 */
final class SportTextTime {

    private static final String MON =
            "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?"
                    + "|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)";
    private static final String DAY = "(\\d{1,2})(?:st|nd|rd|th)?";
    private static final String YEAR = "(?:[,\\s]+(\\d{4}))?";
    private static final String GLUE =
            "(?:\\s*(?:at|@|from|starts?|kick-?off|[-\\u2013\\u2014\\u00B7|,])\\s*|\\s+)";
    private static final String TIME = "(\\d{1,2})(?::(\\d{2}))?\\s*([ap]\\.?m\\.?)?";
    private static final String ZONE =
            "(?:\\s*\\(?(UTC|GMT|WAT|CAT|EAT|SAST|CEST|CET|WEST|WET|EEST|EET|BST|IST|EDT|EST|ET"
                    + "|CDT|CST|CT|MDT|MST|MT|PDT|PST|PT|AEDT|AEST|JST|GST|[+-]\\d{2}:?\\d{2})\\)?)?";

    // Groups: 1 month, 2 day, 3 year, 4 hour, 5 minute, 6 am/pm, 7 zone
    private static final Pattern MONTH_FIRST = Pattern.compile(
            "\\b" + MON + "\\.?\\s+" + DAY + YEAR + GLUE + TIME + ZONE + "(?![\\w:])",
            Pattern.CASE_INSENSITIVE);

    // Groups: 1 day, 2 month, 3 year, 4 hour, 5 minute, 6 am/pm, 7 zone
    private static final Pattern DAY_FIRST = Pattern.compile(
            "\\b" + DAY + "\\s+(?:of\\s+)?" + MON + "\\.?" + YEAR + GLUE + TIME + ZONE
                    + "(?![\\w:])",
            Pattern.CASE_INSENSITIVE);

    private static final long WINDOW_MS = 400L * 24L * 60L * 60L * 1000L;

    private SportTextTime() {
    }

    static long extract(long now, String... texts) {
        if (texts == null) return 0L;

        for (String text : texts) {
            if (text == null || text.isEmpty()) continue;
            String head = text.length() > 600 ? text.substring(0, 600) : text;

            long found = scan(MONTH_FIRST, head, now, true);
            if (found > 0L) return found;

            found = scan(DAY_FIRST, head, now, false);
            if (found > 0L) return found;
        }
        return 0L;
    }

    private static long scan(Pattern pattern, String text, long now, boolean monthFirst) {
        Matcher m = pattern.matcher(text);

        while (m.find()) {
            String monthText = monthFirst ? m.group(1) : m.group(2);
            String dayText = monthFirst ? m.group(2) : m.group(1);

            int month = monthIndex(monthText);
            if (month < 0) continue;

            int hour;
            int minute = 0;
            try {
                hour = Integer.parseInt(m.group(4));
                if (m.group(5) != null) minute = Integer.parseInt(m.group(5));
            } catch (Exception ignored) {
                continue;
            }

            String ampm = m.group(6);
            // A bare number is not a time: it needs minutes or am/pm.
            if (m.group(5) == null && ampm == null) continue;

            if (ampm != null) {
                if (hour < 1 || hour > 12) continue;
                boolean pm = Character.toLowerCase(ampm.charAt(0)) == 'p';
                if (hour == 12) hour = pm ? 12 : 0;
                else if (pm) hour += 12;
            }
            if (hour > 23 || minute > 59) continue;

            int day;
            try {
                day = Integer.parseInt(dayText);
            } catch (Exception ignored) {
                continue;
            }

            Integer year = null;
            if (m.group(3) != null) {
                try {
                    year = Integer.valueOf(Integer.parseInt(m.group(3)));
                } catch (Exception ignored) {
                    year = null;
                }
            }

            long millis = build(now, year, month, day, hour, minute, zoneFor(m.group(7)));
            if (millis > 0L && Math.abs(millis - now) <= WINDOW_MS) return millis;
        }
        return 0L;
    }

    private static long build(long now, Integer year, int month, int day,
                              int hour, int minute, TimeZone zone) {
        try {
            Calendar nowCal = Calendar.getInstance(zone, Locale.US);
            nowCal.setTimeInMillis(now);
            int currentYear = nowCal.get(Calendar.YEAR);

            int useYear = year == null ? currentYear : year.intValue();
            long millis = at(useYear, month, day, hour, minute, zone);

            // No year written: pick the closest sensible one.
            if (year == null && millis > 0L) {
                long halfYear = 183L * 24L * 60L * 60L * 1000L;
                if (millis < now - halfYear) millis = at(useYear + 1, month, day, hour, minute, zone);
                else if (millis > now + halfYear) millis = at(useYear - 1, month, day, hour, minute, zone);
            }
            return millis;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static long at(int year, int month, int day, int hour, int minute, TimeZone zone) {
        try {
            Calendar calendar = Calendar.getInstance(zone, Locale.US);
            calendar.clear();
            calendar.setLenient(false);
            calendar.set(year, month, day, hour, minute, 0);
            return calendar.getTimeInMillis();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static int monthIndex(String text) {
        if (text == null || text.length() < 3) return -1;
        String key = text.substring(0, 3).toLowerCase(Locale.US);
        String[] months = {"jan", "feb", "mar", "apr", "may", "jun",
                "jul", "aug", "sep", "oct", "nov", "dec"};
        for (int i = 0; i < months.length; i++) {
            if (months[i].equals(key)) return i;
        }
        return -1;
    }

    private static TimeZone zoneFor(String zone) {
        if (zone == null || zone.isEmpty()) return TimeZone.getTimeZone("UTC");

        String key = zone.toUpperCase(Locale.US);
        if (key.startsWith("+") || key.startsWith("-")) {
            String digits = key.substring(1).replace(":", "");
            return TimeZone.getTimeZone("GMT" + key.charAt(0)
                    + digits.substring(0, 2) + ":" + digits.substring(2, 4));
        }

        if (key.equals("ET")) return TimeZone.getTimeZone("America/New_York");
        if (key.equals("CT")) return TimeZone.getTimeZone("America/Chicago");
        if (key.equals("MT")) return TimeZone.getTimeZone("America/Denver");
        if (key.equals("PT")) return TimeZone.getTimeZone("America/Los_Angeles");
        if (key.equals("BST")) return TimeZone.getTimeZone("Europe/London");

        int hours;
        int minutes = 0;
        if (key.equals("UTC") || key.equals("GMT") || key.equals("WET")) hours = 0;
        else if (key.equals("WAT") || key.equals("CET") || key.equals("WEST")) hours = 1;
        else if (key.equals("CAT") || key.equals("SAST") || key.equals("CEST")
                || key.equals("EET")) hours = 2;
        else if (key.equals("EAT") || key.equals("EEST")) hours = 3;
        else if (key.equals("IST")) { hours = 5; minutes = 30; }
        else if (key.equals("GST")) hours = 4;
        else if (key.equals("JST")) hours = 9;
        else if (key.equals("AEST")) hours = 10;
        else if (key.equals("AEDT")) hours = 11;
        else if (key.equals("EST")) hours = -5;
        else if (key.equals("EDT")) hours = -4;
        else if (key.equals("CST")) hours = -6;
        else if (key.equals("CDT")) hours = -5;
        else if (key.equals("MST")) hours = -7;
        else if (key.equals("MDT")) hours = -6;
        else if (key.equals("PST")) hours = -8;
        else if (key.equals("PDT")) hours = -7;
        else return TimeZone.getTimeZone("UTC");

        String sign = hours < 0 ? "-" : "+";
        int abs = Math.abs(hours);
        return TimeZone.getTimeZone("GMT" + sign
                + (abs < 10 ? "0" : "") + abs + ":" + (minutes < 10 ? "0" : "") + minutes);
    }
}
