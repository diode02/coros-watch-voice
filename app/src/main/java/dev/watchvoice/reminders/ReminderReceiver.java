package dev.watchvoice.reminders;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Receives app alarms and restores pending ones after a reboot, update, or exact-access grant. */
public final class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        boolean restore =
                Intent.ACTION_BOOT_COMPLETED.equals(action)
                        || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                        || AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(
                                action);
        String id =
                VoiceReminders.DELIVERY_ACTION.equals(action) && intent.getData() != null
                        ? intent.getData().getSchemeSpecificPart()
                        : null;
        if (!restore && id == null) return;
        Context app = context.getApplicationContext();
        PendingResult result = goAsync();
        new Thread(
                        () -> {
                            try {
                                if (restore) VoiceReminders.restore(app);
                                else VoiceReminders.deliver(app, id);
                            } catch (Exception e) {
                                Log.w(
                                        "WatchVoice",
                                        "Reminder processing failed: "
                                                + e.getClass().getSimpleName());
                            } finally {
                                result.finish();
                            }
                        },
                        "WatchVoiceReminder")
                .start();
    }
}
