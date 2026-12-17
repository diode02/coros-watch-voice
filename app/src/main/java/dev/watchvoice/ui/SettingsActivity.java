package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.MATCH;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.R;
import dev.watchvoice.capture.DndSettings;
import dev.watchvoice.capture.VoiceService;
import dev.watchvoice.groq.GroqSpeech;
import dev.watchvoice.groq.GroqHealth;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

public final class SettingsActivity extends Activity {
    static final String OPEN_CONNECTION = "open_watch_connection";
    private final UiViews views = new UiViews(this);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Button keyButton, checkButton, getKeyButton, modesAccess, connectButton;
    private boolean checking;
    private final SharedPreferences.OnSharedPreferenceChangeListener healthListener =
            (preferences, key) -> refreshGroq();
    private TextView groqStatus, groqDetails, dndStatus, dndLastAction, connection;
    private LinearLayout dndOptions, advancedDnd;
    private boolean dndAdvancedOpen;
    private final Runnable refreshWatch = new Runnable() {
        @Override public void run() {
            updateWatch();
            ui.postDelayed(this, 1_500);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT < 35) getWindow().setDecorFitsSystemWindows(false);
        prefs = DndSettings.prefs(this);
        LinearLayout root = views.column();
        root.setBackgroundColor(views.background());
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        LinearLayout toolbar = views.row();
        views.pad(toolbar, 12, 8, 20, 8);
        toolbar.addView(views.icon(R.drawable.ic_back, "Back", this::finish),
                new LinearLayout.LayoutParams(views.dp(48), views.dp(48)));
        TextView title = views.title("Settings", 27);
        title.setAccessibilityHeading(true);
        views.pad(title, 8, 0, 0, 0);
        views.grow(toolbar, title);
        root.addView(toolbar);

        ScrollView scroll = new ScrollView(this);
        scroll.setId(R.id.settings_scroll);
        scroll.setFillViewport(true);
        LinearLayout content = views.column();
        views.pad(content, 20, 4, 20, 22);
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        buildVoice(section(content, "Voice & AI"));
        buildWatch(section(content, "Watch & modes"));
        LinearLayout connectionCard = section(content, "Connection");
        buildConnection(connectionCard);
        LinearLayout about = section(content, "About");
        about.addView(views.title(getString(R.string.app_name), 18));
        TextView description = views.label("Unofficial COROS companion", 14, views.muted());
        views.pad(description, 0, 5, 0, 0);
        about.addView(description);
        setContentView(root);
        if (state == null && getIntent().getBooleanExtra(OPEN_CONNECTION, false)) {
            scroll.post(() -> scroll.scrollTo(0, connectionCard.getTop() - views.dp(8)));
        }
    }

    private LinearLayout section(LinearLayout content, String label) {
        TextView heading = views.title(label, 15);
        heading.setTextColor(views.muted());
        heading.setAccessibilityHeading(true);
        views.pad(heading, 2, 12, 0, 8);
        content.addView(heading);
        LinearLayout card = views.column();
        card.setBackground(views.shape(views.surface(), 20));
        views.pad(card, 16, 13, 16, 13);
        content.addView(card);
        views.gap(content, 8);
        return card;
    }

    private void buildVoice(LinearLayout card) {
        card.addView(views.title("Groq API", 18));
        groqStatus = views.label("", 15, views.accent());
        groqStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        views.pad(groqStatus, 0, 6, 0, 0);
        card.addView(groqStatus);
        groqDetails = views.label("", 14, views.muted());
        views.pad(groqDetails, 0, 5, 0, 7);
        card.addView(groqDetails);
        keyButton = addAction(card, "", this::editKey);
        views.gap(card, 6);
        getKeyButton = addAction(card, "Get a Groq API key ↗", this::openKeyPage);
        checkButton = addAction(card, "Check connection", this::checkGroq);
    }

    private void refreshGroq() {
        GroqHealth health = GroqHealth.current(this);
        boolean hasKey = health != GroqHealth.MISSING && health != GroqHealth.INVALID;
        groqStatus.setTextColor(!checking && health.showWarning() ? views.error() : views.accent());
        groqStatus.setText(checking ? "Checking Groq…" : health.title());
        groqDetails.setText(checking ? "Checking the key without sending recordings or transcripts."
                : health.detail());
        keyButton.setText(health == GroqHealth.MISSING ? "Add API key" : "Replace API key");
        getKeyButton.setVisibility(!hasKey || health == GroqHealth.REJECTED
                ? View.VISIBLE : View.GONE);
        checkButton.setVisibility(hasKey ? View.VISIBLE : View.GONE);
        checkButton.setEnabled(!checking);
        keyButton.setEnabled(!checking);
    }

    private void openKeyPage() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(GroqHealth.KEYS_URL)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Open console.groq.com/keys in a browser.", Toast.LENGTH_LONG).show();
        }
    }

    private void checkGroq() {
        if (checking) return;
        checking = true;
        refreshGroq();
        android.content.Context context = getApplicationContext();
        new Thread(() -> {
            try {
                GroqHealth.checkConnection(context);
            } finally {
                ui.post(() -> {
                    if (isDestroyed()) return;
                    checking = false;
                    refreshGroq();
                });
            }
        }, "WristSpanGroqCheck").start();
    }

    private void editKey() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setSingleLine(true);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setHint("Paste API key");
        LinearLayout holder = views.column();
        views.pad(holder, 22, 6, 22, 0);
        holder.addView(input);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(keyButton.getText())
                .setMessage("Your key stays in WristSpan’s private app storage.")
                .setView(holder)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    try {
                        GroqSpeech.saveKey(this, input.getText().toString());
                        input.setText("");
                        dialog.dismiss();
                        checkGroq();
                    } catch (IOException e) {
                        input.setError(e.getMessage());
                    }
                }));
        dialog.show();
    }

    private void buildWatch(LinearLayout card) {
        if (Build.VERSION.SDK_INT < 35) {
            card.addView(views.label("Do Not Disturb sync requires Android 15 or later.", 15, views.text()));
            return;
        }
        Switch enabled = new Switch(this);
        enabled.setText("Follow watch DND");
        enabled.setTextSize(17);
        enabled.setMinHeight(views.dp(48));
        enabled.setChecked(prefs.getBoolean(DndSettings.ENABLED, false));
        card.addView(enabled);
        dndStatus = views.label("", 14, views.muted());
        views.pad(dndStatus, 0, 3, 0, 7);
        card.addView(dndStatus);
        dndLastAction = views.label("", 13, views.muted());
        views.pad(dndLastAction, 0, 0, 0, 7);
        card.addView(dndLastAction);


        dndOptions = views.column();
        card.addView(dndOptions);
        modesAccess = addAction(dndOptions, "Allow Modes access", this::openModesSettings);
        TextView basics = views.label(
                "WristSpan uses its own Android quiet rule. It leaves built-in Do Not Disturb and Bedtime alone.",
                13, views.muted());
        dndOptions.addView(basics);
        addAction(dndOptions, "Advanced", () -> {
            dndAdvancedOpen = !dndAdvancedOpen;
            updateWatch();
        });
        advancedDnd = views.column();
        dndOptions.addView(advancedDnd);
        advancedDnd.setVisibility(View.GONE);
        Switch phoneToWatch = new Switch(this);
        phoneToWatch.setText("Also send phone quiet mode to the watch");
        phoneToWatch.setMinHeight(views.dp(48));
        phoneToWatch.setChecked(prefs.getBoolean(DndSettings.PHONE_TO_WATCH, false));
        advancedDnd.addView(phoneToWatch);
        advancedDnd.addView(views.label(
                "A new Pixel quiet mode can schedule watch DND from the next minute until you turn it off, within the same day. If disconnected, check the watch schedule.",
                13, views.muted()));
        phoneToWatch.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean(DndSettings.PHONE_TO_WATCH, checked).apply());
        interval(advancedDnd, "Check with screen on", DndSettings.SCREEN_ON, true);
        interval(advancedDnd, "Check with screen off", DndSettings.SCREEN_OFF, false);
        enabled.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(DndSettings.ENABLED, checked).apply();
            updateWatch();
        });
        updateWatch();
    }

    private void openModesSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Open Android Settings to grant Modes access.",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void interval(LinearLayout card, String text, String key, boolean interactive) {
        TextView label = views.label(text, 14, views.text());
        views.pad(label, 0, 5, 0, 0);
        Spinner choices = new Spinner(this, Spinner.MODE_DROPDOWN);
        choices.setId(View.generateViewId());
        choices.setSaveEnabled(false);
        choices.setMinimumHeight(views.dp(48));
        label.setLabelFor(choices.getId());
        choices.setContentDescription(text);
        int[] options = DndSettings.options();
        String[] entries = new String[options.length];
        int current = DndSettings.interval(prefs, interactive);
        int selected = 0;
        for (int i = 0; i < options.length; i++) {
            entries[i] = options[i] + " seconds";
            if (options[i] == current) selected = i;
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, entries);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        choices.setAdapter(adapter);
        choices.setSelection(selected, false);
        choices.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                int value = options[position];
                if (DndSettings.interval(prefs, interactive) != value) {
                    prefs.edit().putInt(key, value).apply();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        card.addView(label);
        card.addView(choices);
    }

    private void buildConnection(LinearLayout card) {
        card.addView(views.title("COROS watch", 18));
        connection = views.label("", 14, views.muted());
        views.pad(connection, 0, 5, 0, 7);
        card.addView(connection);
        connectButton = addAction(card, "", () -> {
            WatchConnection.toggle(this);
            updateWatch();
        });
        views.gap(card, 6);
        addAction(card, "Connection details", this::diagnostics);
    }

    private Button addAction(LinearLayout list, String title, Runnable action) {
        Button button = views.action(title, views.accent(), views.selected(), action);
        list.addView(button, new LinearLayout.LayoutParams(MATCH, UiViews.WRAP));
        return button;
    }

    private void updateWatch() {
        if (connection != null) {
            boolean requested = VoiceService.connectionRequested(this);
            connection.setText(!requested ? getString(R.string.watch_disconnected)
                    : VoiceService.running && !VoiceService.status.isEmpty()
                            ? VoiceService.status : getString(R.string.watch_connecting));
            connectButton.setText(requested ? R.string.watch_disconnect : R.string.watch_connect);
        }
        if (dndStatus == null) return;
        boolean enabled = prefs.getBoolean(DndSettings.ENABLED, false);
        boolean granted = getSystemService(NotificationManager.class).isNotificationPolicyAccessGranted();
        modesAccess.setVisibility(granted ? View.GONE : View.VISIBLE);
        dndOptions.setVisibility(enabled ? View.VISIBLE : View.GONE);
        advancedDnd.setVisibility(enabled && dndAdvancedOpen ? View.VISIBLE : View.GONE);
        dndStatus.setText(!enabled ? "Off" : !granted ? "Modes access required"
                : !VoiceService.running ? "Waiting for the watch" : VoiceService.dndStatus);
        String last = VoiceService.dndLastAction;
        dndLastAction.setVisibility(enabled && !last.isEmpty() ? View.VISIBLE : View.GONE);
        if (!last.isEmpty()) dndLastAction.setText("Last sync: " + last);

    }

    private void diagnostics() {
        String details = "Watch packets: " + VoiceService.notifications + "  ·  Voice packets: "
                + VoiceService.voicePackets + "\n\n";
        try (RandomAccessFile file = new RandomAccessFile(
                new File(getFilesDir(), "diagnostic.txt"), "r")) {
            int length = (int) Math.min(file.length(), 10000);
            byte[] bytes = new byte[length];
            file.seek(file.length() - length);
            file.readFully(bytes);
            details += new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            details += "No connection details yet.";
        }
        TextView data = views.label(details, 13, views.text());
        data.setTextIsSelectable(true);
        views.pad(data, 22, 9, 22, 12);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(data);
        new AlertDialog.Builder(this).setTitle("Connection details").setView(scroll)
                .setPositiveButton("Done", null).show();
    }

    @Override protected void onResume() {
        super.onResume();
        WatchConnection.restore(this);
        GroqHealth.preferences(this).registerOnSharedPreferenceChangeListener(healthListener);
        refreshGroq();
        ui.removeCallbacks(refreshWatch);
        ui.post(refreshWatch);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        WatchConnection.permissionResult(this, code);
        updateWatch();
    }

    @Override protected void onPause() {
        GroqHealth.preferences(this).unregisterOnSharedPreferenceChangeListener(healthListener);
        ui.removeCallbacks(refreshWatch);
        super.onPause();
    }
}
