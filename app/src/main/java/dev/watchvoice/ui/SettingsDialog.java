package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.TEXT;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.Switch;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.capture.VoiceService;
import dev.watchvoice.capture.DndSettings;
import dev.watchvoice.groq.GroqSpeech;
import dev.watchvoice.groq.SpeechEngine;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

final class SettingsDialog {
    private final Activity activity;
    private final UiViews views;

    SettingsDialog(Activity activity, UiViews views) {
        this.activity = activity;
        this.views = views;
    }

    void show() {
        new AlertDialog.Builder(activity)
                .setTitle("Settings")
                .setItems(new String[] {"Groq API key", "Do Not Disturb sync", "Connection details"},
                        (d, item) -> {
                            if (item == 0) editKey();
                            else if (item == 1) dnd();
                            else diagnostics();
                        })
                .setNegativeButton("Done", null)
                .show();
    }

    private void dnd() {
        LinearLayout content = views.column();
        views.pad(content, 22, 8, 22, 16);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(content);
        if (Build.VERSION.SDK_INT < 35) {
            content.addView(views.label("DND sync requires Android 15 or later.", 15, TEXT));
        } else {
            SharedPreferences prefs = DndSettings.prefs(activity);
            NotificationManager modes = activity.getSystemService(NotificationManager.class);
            Switch enabled = new Switch(activity);
            enabled.setText("Sync Do Not Disturb");
            enabled.setChecked(prefs.getBoolean(DndSettings.ENABLED, false));
            content.addView(enabled);
            TextView detail = views.label(
                    "Works with the APEX 4 while Watch Voice is connected. Sleep Mode and Pixel Bedtime are not synced.",
                    14, TEXT);
            content.addView(detail);
            content.addView(views.label(
                    "Pixel quiet mode can start a 10-minute watch DND window at the next minute. Existing watch schedules are left alone.",
                    14, TEXT));
            TextView status = views.label("Status: " + VoiceService.dndStatus, 14, TEXT);
            content.addView(status);
            android.widget.Button access = new android.widget.Button(activity);
            access.setText("Allow Modes access");
            access.setVisibility(modes.isNotificationPolicyAccessGranted() ? View.GONE : View.VISIBLE);
            access.setOnClickListener(v -> activity.startActivity(
                    new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)));
            content.addView(access);
            interval(content, prefs, "Pixel screen on", DndSettings.SCREEN_ON, true);
            interval(content, prefs, "Pixel screen off", DndSettings.SCREEN_OFF, false);
            content.addView(views.label(
                    "Longer intervals use fewer Bluetooth checks. Locked-screen sync can increase battery use.",
                    13, TEXT));
            enabled.setOnCheckedChangeListener((button, checked) -> {
                prefs.edit().putBoolean(DndSettings.ENABLED, checked).apply();
                status.setText(checked ? "Status: Checking connection and Modes access" : "Status: Off");
            });
        }
        new AlertDialog.Builder(activity).setTitle("Do Not Disturb sync").setView(scroll)
                .setPositiveButton("Done", null).show();
    }

    private void interval(LinearLayout content, SharedPreferences prefs, String text,
                          String key, boolean interactive) {
        TextView label = views.label(text, 14, TEXT);
        Spinner choices = new Spinner(activity, Spinner.MODE_DROPDOWN);
        choices.setId(View.generateViewId());
        choices.setSaveEnabled(false);
        label.setLabelFor(choices.getId());
        choices.setContentDescription(text + " polling interval");
        int[] options = DndSettings.options();
        String[] entries = new String[options.length];
        int current = DndSettings.interval(prefs, interactive), selected = 0;
        for (int i = 0; i < options.length; i++) {
            entries[i] = options[i] + " seconds";
            if (options[i] == current) selected = i;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity,
                android.R.layout.simple_spinner_item, entries);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        choices.setAdapter(adapter);
        choices.setSelection(selected, false);
        choices.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                int value = options[position];
                if (DndSettings.interval(prefs, interactive) != value) prefs.edit().putInt(key, value).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        content.addView(label);
        content.addView(choices);
    }

    private void editKey() {
        EditText input = new EditText(activity);
        input.setInputType(
                android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);
        input.setHint("Paste API key");
        LinearLayout holder = views.column();
        views.pad(holder, 22, 6, 22, 0);
        holder.addView(input);
        AlertDialog dialog =
                new AlertDialog.Builder(activity)
                        .setTitle("Groq API key")
                        .setMessage(
                                "Watch audio goes to Groq for transcription. The transcript then"
                                    + " goes to Groq to check for supported actions. Your key stays"
                                    + " in this app’s private storage.")
                        .setView(holder)
                        .setPositiveButton("Save", null)
                        .setNegativeButton("Cancel", null)
                        .create();
        dialog.setOnShowListener(
                x ->
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                                .setOnClickListener(
                                        v -> {
                                            try {
                                                GroqSpeech.saveKey(
                                                        activity, input.getText().toString());
                                                SpeechEngine.prepare(activity);
                                                dialog.dismiss();
                                                Toast.makeText(
                                                                activity,
                                                                "Groq API key saved",
                                                                Toast.LENGTH_SHORT)
                                                        .show();
                                            } catch (Exception e) {
                                                input.setError(e.getMessage());
                                            }
                                        }));
        dialog.show();
    }

    private void diagnostics() {
        String details =
                "Watch packets: "
                        + VoiceService.notifications
                        + "  ·  Voice packets: "
                        + VoiceService.voicePackets
                        + "\n\n";
        try (RandomAccessFile f =
                new RandomAccessFile(new File(activity.getFilesDir(), "diagnostic.txt"), "r")) {
            int n = (int) Math.min(f.length(), 10000);
            byte[] bytes = new byte[n];
            f.seek(f.length() - n);
            f.readFully(bytes);
            details += new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            details += "No connection details yet.";
        }
        TextView data = views.label(details, 13, TEXT);
        data.setTextIsSelectable(true);
        views.pad(data, 22, 9, 22, 12);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(data);
        new AlertDialog.Builder(activity)
                .setTitle("Connection details")
                .setView(scroll)
                .setPositiveButton("Done", null)
                .show();
    }
}
