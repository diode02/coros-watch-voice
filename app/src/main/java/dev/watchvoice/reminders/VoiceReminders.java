package dev.watchvoice.reminders;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;

import dev.watchvoice.R;
import dev.watchvoice.ui.MainActivity;

import org.json.JSONException;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** Schedules and delivers locally; no Groq request is made when a reminder becomes due. */
public final class VoiceReminders {
    static final String DELIVERY_ACTION = "dev.watchvoice.reminders.DELIVER";
    private static final String CHANNEL = "voice_reminders";
    private static final Object LOCK = new Object();
    public static final String OPEN_REMINDERS = "dev.watchvoice.reminders.OPEN";
    public static final int MIN_DELAY_SECONDS = 1;
    public static final int MAX_DELAY_SECONDS = 7 * 24 * 60 * 60;

    private VoiceReminders() {}

    public record Summary(
            String id,
            String text,
            String source,
            long dueAt,
            boolean pending,
            boolean notDelivered) {}

    public enum Result {
        SET,
        SET_WITHOUT_NOTIFICATIONS,
        ALREADY_EXISTS
    }

    public static List<Summary> list(Context context) throws JSONException {
        return ReminderStore.all(context).stream()
                .sorted(
                        Comparator.comparing(
                                        (ReminderStore.Entry e) ->
                                                e.status() != ReminderStore.Status.PENDING)
                                .thenComparingLong(
                                        e ->
                                                e.status() == ReminderStore.Status.PENDING
                                                        ? e.dueAt()
                                                        : -e.dueAt()))
                .map(
                        e ->
                                new Summary(
                                        e.id(),
                                        e.text(),
                                        e.source(),
                                        e.dueAt(),
                                        e.status() == ReminderStore.Status.PENDING,
                                        e.status() == ReminderStore.Status.NOTIFICATIONS_OFF))
                .collect(Collectors.toList());
    }

    public static Result create(Context context, String text, int delaySeconds, String source)
            throws JSONException {
        if (delaySeconds < MIN_DELAY_SECONDS
                || delaySeconds > MAX_DELAY_SECONDS
                || text.isBlank()
                || text.length() > 200) throw new IllegalArgumentException("Invalid reminder");
        synchronized (LOCK) {
            ReminderStore.Entry entry =
                    ReminderStore.add(
                            context,
                            text,
                            source,
                            System.currentTimeMillis() + delaySeconds * 1000L);
            if (entry == null) return Result.ALREADY_EXISTS;
            try {
                schedule(context, entry);
            } catch (RuntimeException failure) {
                ReminderStore.remove(context, entry.id());
                throw failure;
            }
            return notificationsReady(context) ? Result.SET : Result.SET_WITHOUT_NOTIFICATIONS;
        }
    }

    public static void cancel(Context context, String id) throws JSONException {
        synchronized (LOCK) {
            ReminderStore.remove(context, id);
            PendingIntent existing = alarmIntent(context, id, PendingIntent.FLAG_NO_CREATE);
            if (existing != null) {
                alarmManager(context).cancel(existing);
                existing.cancel();
            }
        }
    }

    public static boolean preciseTiming(Context context) {
        return alarmManager(context).canScheduleExactAlarms();
    }

    public static boolean notificationsReady(Context context) {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return false;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    public static Intent notificationSettings(Context context) {
        return new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName());
    }

    public static Intent exactAlarmSettings(Context context) {
        return new Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:" + context.getPackageName()));
    }

    private static AlarmManager alarmManager(Context context) {
        return context.getSystemService(AlarmManager.class);
    }

    private static PendingIntent alarmIntent(Context context, String id, int flag) {
        Intent intent =
                new Intent(context, ReminderReceiver.class)
                        .setAction(DELIVERY_ACTION)
                        .setData(Uri.fromParts("watchvoice-reminder", id, null));
        return PendingIntent.getBroadcast(context, 0, intent, flag | PendingIntent.FLAG_IMMUTABLE);
    }

    @SuppressLint("ScheduleExactAlarm") // Special access is checked immediately before scheduling.
    private static void schedule(Context context, ReminderStore.Entry entry) {
        AlarmManager alarms = alarmManager(context);
        PendingIntent pending = alarmIntent(context, entry.id(), PendingIntent.FLAG_UPDATE_CURRENT);
        long due = Math.max(System.currentTimeMillis(), entry.dueAt());
        if (alarms.canScheduleExactAlarms()) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending);
                return;
            } catch (SecurityException revoked) {
                /* Fall back if access changed concurrently. */
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, pending);
    }

    public static void restore(Context context) throws JSONException {
        synchronized (LOCK) {
            for (ReminderStore.Entry entry : ReminderStore.all(context))
                if (entry.status() == ReminderStore.Status.PENDING) schedule(context, entry);
        }
    }

    @SuppressLint("MissingPermission") // notificationsReady checks the permission and channel.
    static void deliver(Context context, String id) throws JSONException {
        synchronized (LOCK) {
            ReminderStore.Entry entry = ReminderStore.pending(context, id);
            if (entry == null) return; // Canceled or already delivered.
            if (entry.dueAt() > System.currentTimeMillis()) {
                schedule(context, entry);
                return;
            }
            if (!notificationsReady(context)) {
                ReminderStore.updateStatus(context, entry, ReminderStore.Status.NOTIFICATIONS_OFF);
                return;
            }
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            manager.createNotificationChannel(
                    new NotificationChannel(
                            CHANNEL,
                            context.getString(R.string.reminders_tab),
                            NotificationManager.IMPORTANCE_HIGH));
            Intent open =
                    new Intent(context, MainActivity.class)
                            .setAction(OPEN_REMINDERS)
                            .addFlags(
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent content =
                    PendingIntent.getActivity(
                            context,
                            78,
                            open,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification notification =
                    new Notification.Builder(context, CHANNEL)
                            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                            .setContentTitle(
                                    context.getString(R.string.reminder_notification_title))
                            .setContentText(entry.text())
                            .setStyle(new Notification.BigTextStyle().bigText(entry.text()))
                            .setCategory(Notification.CATEGORY_REMINDER)
                            .setVisibility(Notification.VISIBILITY_PRIVATE)
                            .setContentIntent(content)
                            .setAutoCancel(true)
                            .build();
            try {
                manager.notify(entry.id(), 1, notification);
                ReminderStore.updateStatus(context, entry, ReminderStore.Status.DELIVERED);
            } catch (SecurityException revoked) {
                ReminderStore.updateStatus(context, entry, ReminderStore.Status.NOTIFICATIONS_OFF);
            }
        }
    }
}
