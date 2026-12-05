package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.ACCENT;
import static dev.watchvoice.ui.UiViews.CARD;
import static dev.watchvoice.ui.UiViews.MUTED;
import static dev.watchvoice.ui.UiViews.SELECTED;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Rect;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.R;
import dev.watchvoice.reminders.VoiceReminders;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Objects;

/** Local reminder history and the controls that affect notification delivery. */
final class RemindersPanel {
    private final Activity activity;
    private final UiViews views;
    private final ScrollView scroll;
    private final Button notifications;
    private final Button precise;
    private final TextView timingHint;
    private final TextView focusNote;
    private final LinearLayout list;
    private List<VoiceReminders.Summary> last;
    private String focusedSource;
    private String lastFocus;

    RemindersPanel(Activity activity, UiViews views) {
        this.activity = activity;
        this.views = views;
        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout content = views.column();
        views.pad(content, 20, 10, 20, 24);
        scroll.addView(content);
        content.addView(views.title(activity.getString(R.string.reminders_tab), 24));
        views.gap(content, 8);
        content.addView(views.label(activity.getString(R.string.reminder_voice_tip), 14, MUTED));
        views.gap(content, 8);
        notifications =
                views.action(
                        activity.getString(R.string.reminder_enable_notifications),
                        ACCENT,
                        CARD,
                        () -> open(VoiceReminders.notificationSettings(activity)));
        content.addView(notifications);
        precise =
                views.action(
                        activity.getString(R.string.reminder_enable_exact),
                        ACCENT,
                        CARD,
                        () -> open(VoiceReminders.exactAlarmSettings(activity)));
        content.addView(precise);
        timingHint = views.label(activity.getString(R.string.reminder_inexact_hint), 13, MUTED);
        content.addView(timingHint);
        views.gap(content, 10);
        focusNote = views.label("", 14, MUTED);
        content.addView(focusNote);
        list = views.column();
        content.addView(list);
    }

    View view() {
        return scroll;
    }

    void focus(String source) {
        focusedSource = source;
    }

    void refresh() {
        notifications.setVisibility(
                VoiceReminders.notificationsReady(activity) ? View.GONE : View.VISIBLE);
        boolean exact = VoiceReminders.preciseTiming(activity);
        precise.setVisibility(exact ? View.GONE : View.VISIBLE);
        timingHint.setVisibility(exact ? View.GONE : View.VISIBLE);
        try {
            List<VoiceReminders.Summary> reminders = VoiceReminders.list(activity);
            if (reminders.equals(last) && Objects.equals(lastFocus, focusedSource)) return;
            last = reminders;
            lastFocus = focusedSource;
            list.removeAllViews();
            View selected = null;
            for (VoiceReminders.Summary reminder : reminders) {
                boolean highlighted =
                        focusedSource != null && focusedSource.equals(reminder.source());
                LinearLayout row = views.row();
                row.setBackground(views.shape(highlighted ? SELECTED : CARD, 18));
                views.pad(row, 14, 9, 7, 9);
                LinearLayout details = views.column();
                details.addView(views.title(reminder.text(), 17));
                int status =
                        reminder.pending()
                                ? R.string.reminder_due
                                : reminder.notDelivered()
                                        ? R.string.reminder_notifications_off
                                        : R.string.reminder_delivered;
                String due =
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(new Date(reminder.dueAt()));
                TextView timing = views.label(activity.getString(status, due), 13, MUTED);
                views.pad(timing, 0, 4, 0, 0);
                details.addView(timing);
                views.grow(row, details);
                if (reminder.pending()) {
                    Button cancel =
                            views.action(
                                    activity.getString(R.string.reminder_cancel),
                                    ACCENT,
                                    0,
                                    () -> confirmCancel(reminder));
                    cancel.setContentDescription(
                            activity.getString(R.string.reminder_cancel_for, reminder.text()));
                    row.addView(cancel);
                }
                list.addView(row);
                views.gap(list, 8);
                if (highlighted && selected == null) selected = row;
            }
            if (reminders.isEmpty())
                list.addView(views.label(activity.getString(R.string.reminder_empty), 15, MUTED));
            if (focusedSource == null) focusNote.setVisibility(View.GONE);
            else {
                focusNote.setVisibility(View.VISIBLE);
                focusNote.setText(
                        selected == null
                                ? R.string.reminder_link_missing
                                : R.string.reminder_link_found);
            }
            if (selected != null) {
                View target = selected;
                scroll.post(
                        () -> {
                            Rect bounds = new Rect();
                            target.getDrawingRect(bounds);
                            scroll.offsetDescendantRectToMyCoords(target, bounds);
                            scroll.smoothScrollTo(0, Math.max(0, bounds.top - views.dp(8)));
                        });
            }
        } catch (Exception e) {
            last = null;
            list.removeAllViews();
            list.addView(views.label(activity.getString(R.string.reminder_load_error), 15, MUTED));
        }
    }

    private void confirmCancel(VoiceReminders.Summary reminder) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.reminder_cancel_title)
                .setMessage(reminder.text())
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(
                        R.string.reminder_cancel,
                        (d, w) -> {
                            try {
                                VoiceReminders.cancel(activity, reminder.id());
                                refresh();
                            } catch (Exception e) {
                                Toast.makeText(
                                                activity,
                                                R.string.reminder_cancel_error,
                                                Toast.LENGTH_SHORT)
                                        .show();
                            }
                        })
                .show();
    }

    private void open(Intent intent) {
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.reminder_settings_error, Toast.LENGTH_LONG).show();
        }
    }
}
