package org.mayweb.streamix.live;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Fires reminders and rebuilds the alarms after a reboot, update or clock change. */
public final class SportReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;

        String action = intent.getAction();

        if (SportReminderManager.ACTION_FIRE.equals(action)) {
            Uri data = intent.getData();
            String key = data == null ? "" : Uri.decode(data.getLastPathSegment());
            if (key == null || key.isEmpty()) return;

            SportReminderStore.Reminder reminder = SportReminderStore.get(context, key);
            if (reminder == null) return;

            SportReminderStore.remove(context, key);
            fire(context, reminder);
            return;
        }

        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            SportReminderManager.restoreAll(context);
        }
    }

    private void fire(Context context, SportReminderStore.Reminder reminder) {
        SportReminderManager.postNotification(context, reminder);

        // Showing the alert screen straight from the background is allowed
        // before Android 10, or with "Display over other apps".
        if (SportReminderManager.canPopUp(context)) {
            try {
                context.startActivity(SportReminderManager.alertIntent(context, reminder));
            } catch (Throwable ignored) {
            }
        }
    }
}
