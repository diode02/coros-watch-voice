package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.TEXT;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.capture.VoiceService;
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
        String summary =
                SpeechEngine.status
                        + "\n\n"
                        + "Groq transcribes the audio and checks the transcript for supported"
                        + " actions. COROS can stay connected.";
        new AlertDialog.Builder(activity)
                .setTitle("Settings")
                .setMessage(summary)
                .setPositiveButton("Groq API key", (d, w) -> editKey())
                .setNeutralButton("Connection details", (d, w) -> diagnostics())
                .setNegativeButton("Done", null)
                .show();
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
