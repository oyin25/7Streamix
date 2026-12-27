package org.mayweb.streamix.live;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/** Reminders the viewer set, kept on the device so they survive restarts. */
final class SportReminderStore {

    private static final String PREFS = "streamix_sport_reminders";
    private static final String KEY_LIST = "list";

    static final class Reminder {
        String key = "";
        String title = "";
        String subtitle = "";
        String art = "";
        long startMs = 0L;
        long triggerMs = 0L;
        long leadMs = 0L;
    }

    private SportReminderStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized ArrayList<Reminder> all(Context context) {
        ArrayList<Reminder> out = new ArrayList<Reminder>();
        try {
            JSONArray array = new JSONArray(prefs(context).getString(KEY_LIST, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;

                Reminder reminder = new Reminder();
                reminder.key = object.optString("key", "");
                reminder.title = object.optString("title", "");
                reminder.subtitle = object.optString("subtitle", "");
                reminder.art = object.optString("art", "");
                reminder.startMs = object.optLong("start", 0L);
                reminder.triggerMs = object.optLong("trigger", 0L);
                reminder.leadMs = object.optLong("lead", Math.max(0L, reminder.startMs - reminder.triggerMs));
                if (!reminder.key.isEmpty()) out.add(reminder);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    static synchronized Reminder get(Context context, String key) {
        for (Reminder reminder : all(context)) {
            if (reminder.key.equals(key)) return reminder;
        }
        return null;
    }

    static synchronized void put(Context context, Reminder reminder) {
        ArrayList<Reminder> list = all(context);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).key.equals(reminder.key)) list.remove(i);
        }
        list.add(reminder);
        save(context, list);
    }

    static synchronized void remove(Context context, String key) {
        ArrayList<Reminder> list = all(context);
        boolean changed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).key.equals(key)) {
                list.remove(i);
                changed = true;
            }
        }
        if (changed) save(context, list);
    }

    /** The lead time the viewer picked last, used as the next default. */
    static long lastLead(Context context) {
        return prefs(context).getLong("last_lead", 5L * 60L * 1000L);
    }

    static void setLastLead(Context context, long leadMs) {
        prefs(context).edit().putLong("last_lead", leadMs).apply();
    }

    private static void save(Context context, ArrayList<Reminder> list) {
        JSONArray array = new JSONArray();
        try {
            for (Reminder reminder : list) {
                JSONObject object = new JSONObject();
                object.put("key", reminder.key);
                object.put("title", reminder.title);
                object.put("subtitle", reminder.subtitle);
                object.put("art", reminder.art);
                object.put("start", reminder.startMs);
                object.put("trigger", reminder.triggerMs);
                object.put("lead", reminder.leadMs);
                array.put(object);
            }
        } catch (Exception ignored) {
        }
        prefs(context).edit().putString(KEY_LIST, array.toString()).apply();
    }
}
