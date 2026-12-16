package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.MATCH;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import dev.watchvoice.R;
import dev.watchvoice.capture.VoiceService;
import dev.watchvoice.groq.GroqHealth;

import java.util.ArrayList;

public final class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status, connectionHint, recordingsTab, inboxTab, shoppingTab;
    private LinearLayout library;
    private ShoppingPanel shoppingPanel;
    private InboxPanel inboxPanel;
    private RecordingsPanel recordingsPanel;
    private Button connection, groqNotice;
    private final SharedPreferences.OnSharedPreferenceChangeListener groqStatusListener =
            (preferences, key) -> updateGroqNotice();
    private enum Page { RECORDINGS, INBOX, SHOPPING }
    private Page page = Page.RECORDINGS;
    private boolean backRegistered;
    private final android.window.OnBackInvokedCallback onBack =
            () -> {
                if (page != Page.RECORDINGS) showPage(Page.RECORDINGS);
                else if (recordingsPanel.isSelecting()) recordingsPanel.endSelection();
            };
    private final Runnable refresh =
            new Runnable() {
                public void run() {
                    update();
                    ui.postDelayed(this, 1200);
                }
            };
    private final UiViews views = new UiViews(this);

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        // Remove the retired channel and its notifications when upgrading from 0.9.
        getSystemService(NotificationManager.class).deleteNotificationChannel("voice_reminders");
        if (state != null) {
            String saved = state.getString("page", state.getBoolean("shopping") ? "SHOPPING" : "RECORDINGS");
            try {
                page = Page.valueOf(saved);
            } catch (IllegalArgumentException ignored) {
                page = Page.RECORDINGS;
            }
        }
        configureEdgeToEdge();
        LinearLayout root = views.column();
        root.setBackgroundColor(views.background());
        root.setOnApplyWindowInsetsListener(
                (v, insets) -> {
                    android.graphics.Insets bars =
                            insets.getInsets(
                                    WindowInsets.Type.systemBars()
                                            | WindowInsets.Type.displayCutout());
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                    return insets;
                });
        LinearLayout header = views.column();
        views.pad(header, 20, 12, 20, 10);
        root.addView(header);
        LinearLayout heading = views.row();
        views.grow(heading, views.title(getString(R.string.app_name), 28));
        heading.addView(
                views.icon(R.drawable.ic_settings, "Settings",
                        this::openSettings),
                new LinearLayout.LayoutParams(views.dp(48), views.dp(48)));
        header.addView(heading);
        views.gap(header, 10);
        LinearLayout tabs = views.row();
        tabs.setBackground(views.shape(views.surface(), 16));
        views.pad(tabs, 4, 4, 4, 4);
        recordingsTab = tab("Recordings", Page.RECORDINGS);
        inboxTab = tab("Inbox", Page.INBOX);
        shoppingTab = tab("Shopping", Page.SHOPPING);
        views.grow(tabs, recordingsTab);
        views.grow(tabs, inboxTab);
        views.grow(tabs, shoppingTab);
        header.addView(tabs);
        groqNotice = views.action("", views.onWarning(), views.warning(), this::openSettings);
        groqNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams noticeParams =
                new LinearLayout.LayoutParams(MATCH, UiViews.WRAP);
        noticeParams.topMargin = views.dp(8);
        header.addView(groqNotice, noticeParams);


        library = views.column();
        root.addView(library, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout panel = views.column();
        views.pad(panel, 20, 3, 20, 6);
        library.addView(panel);
        LinearLayout card = views.column();
        card.setBackground(views.shape(views.surface(), 22));
        views.pad(card, 16, 12, 12, 12);
        panel.addView(card);
        LinearLayout connectionRow = views.row();
        LinearLayout connectionCopy = views.column();
        connectionCopy.addView(views.title(getString(R.string.watch_connection_title), 16));
        status = views.label("", 13, views.muted());
        views.pad(status, 0, 4, 8, 2);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        connectionCopy.addView(status);
        connectionHint = views.label("", 12, views.muted());
        views.pad(connectionHint, 0, 0, 8, 2);
        connectionCopy.addView(connectionHint);
        views.grow(connectionRow, connectionCopy);
        connection =
                views.action(getString(R.string.watch_connect), views.onAccent(), views.accent(), this::toggleCapture);
        connectionRow.addView(connection);
        card.addView(connectionRow);
        views.gap(panel, 9);

        recordingsPanel =
                new RecordingsPanel(
                        this, views, state, this::syncBackCallback, this::openLinkedShopping);
        library.addView(recordingsPanel.view(), new LinearLayout.LayoutParams(MATCH, 0, 1));

        inboxPanel = new InboxPanel(this, views, state == null ? "" : state.getString("inboxQuery", ""));
        root.addView(inboxPanel.view(), new LinearLayout.LayoutParams(MATCH, 0, 1));
        shoppingPanel = new ShoppingPanel(this, views);
        root.addView(shoppingPanel.view(), new LinearLayout.LayoutParams(MATCH, 0, 1));
        setContentView(root);
        showPage(page);
        update();
    }

    @SuppressWarnings("deprecation") // Android 15+ enforces edge-to-edge for target SDK 35.
    private void configureEdgeToEdge() {
        if (android.os.Build.VERSION.SDK_INT < 35) getWindow().setDecorFitsSystemWindows(false);
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private void updateGroqNotice() {
        GroqHealth status = GroqHealth.current(this);
        groqNotice.setVisibility(status.showWarning() ? View.VISIBLE : View.GONE);
        if (status.showWarning()) groqNotice.setText(status.title() + " · Open settings");
    }

    private TextView tab(String name, Page tabPage) {
        TextView v = views.title(name, 15);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(views.dp(48));
        v.setOnClickListener(x -> showPage(tabPage));
        return v;
    }

    private void openLinkedShopping(String source) {
        shoppingPanel.focusRecording(source);
        showPage(Page.SHOPPING);
    }

    private void showPage(Page next) {
        page = next;
        library.setVisibility(next == Page.RECORDINGS ? View.VISIBLE : View.GONE);
        inboxPanel.view().setVisibility(next == Page.INBOX ? View.VISIBLE : View.GONE);
        shoppingPanel.view().setVisibility(next == Page.SHOPPING ? View.VISIBLE : View.GONE);
        styleTab(recordingsTab, next == Page.RECORDINGS);
        styleTab(inboxTab, next == Page.INBOX);
        styleTab(shoppingTab, next == Page.SHOPPING);
        if (next != Page.RECORDINGS) recordingsPanel.releasePlayer();
        if (next != Page.INBOX) inboxPanel.dismissPage();
        if (next != Page.SHOPPING) {
            shoppingPanel.releasePlayer();
            shoppingPanel.focusRecording(null);
        }
        switch (next) {
            case RECORDINGS -> recordingsPanel.refresh();
            case INBOX -> inboxPanel.open();
            case SHOPPING -> shoppingPanel.refresh();
        }
        syncBackCallback();
    }

    private void styleTab(TextView tab, boolean active) {
        tab.setSelected(active);
        tab.setTextColor(active ? views.accent() : views.muted());
        tab.setBackground(views.surface(active ? views.selected() : 0, 12));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("page", page.name());
        out.putString("inboxQuery", inboxPanel.searchQuery());
        recordingsPanel.saveState(out);
    }

    private void syncBackCallback() {
        boolean needsBack = page != Page.RECORDINGS || recordingsPanel.isSelecting();
        if (needsBack && !backRegistered) {
            getOnBackInvokedDispatcher()
                    .registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, onBack);
        } else if (!needsBack && backRegistered) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(onBack);
        }
        backRegistered = needsBack;
    }

    private static final int CAPTURE_PERMISSION_REQUEST = 5;

    private boolean hasBluetoothPermission() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void toggleCapture() {
        if (VoiceService.connectionRequested(this)) {
            VoiceService.requestDisconnect(this);
            update();
            return;
        }
        requestCapture();
    }

    private void requestCapture() {
        ArrayList<String> permissions = new ArrayList<>();
        if (!hasBluetoothPermission()) permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!getPreferences(MODE_PRIVATE).getBoolean("asked_notifications", false)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notifications", true).apply();
        }
        if (!permissions.isEmpty()) {
            requestPermissions(permissions.toArray(new String[0]), CAPTURE_PERMISSION_REQUEST);
        } else {
            startCapture(true);
        }
    }

    private void startCapture(boolean explicitChoice) {
        if (!hasBluetoothPermission()) return;
        if (explicitChoice) VoiceService.setConnectionRequested(this, true);
        try {
            startForegroundService(new Intent(this, VoiceService.class));
        } catch (IllegalStateException | SecurityException e) {
            if (explicitChoice) VoiceService.setConnectionRequested(this, false);
            Toast.makeText(this, R.string.watch_start_failed, Toast.LENGTH_LONG).show();
        }
        update();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != CAPTURE_PERMISSION_REQUEST) return;
        if (hasBluetoothPermission()) startCapture(true);
        else Toast.makeText(this, R.string.watch_bluetooth_permission, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onResume() {
        super.onResume();
        GroqHealth.preferences(this).registerOnSharedPreferenceChangeListener(groqStatusListener);
        updateGroqNotice();
        if (VoiceService.connectionRequested(this) && !VoiceService.running) {
            // Foreground-only restore respects Android background service start restrictions.
            if (hasBluetoothPermission()) startCapture(false);
            else VoiceService.setConnectionRequested(this, false);
        }
        ui.post(refresh);
    }

    @Override
    public void onPause() {
        GroqHealth.preferences(this).unregisterOnSharedPreferenceChangeListener(groqStatusListener);
        ui.removeCallbacks(refresh);
        recordingsPanel.releasePlayer();
        inboxPanel.releasePlayer();
        shoppingPanel.releasePlayer();
        super.onPause();
    }

    @Override
    public void onDestroy() {
        if (backRegistered) getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(onBack);
        recordingsPanel.close();
        inboxPanel.close();
        super.onDestroy();
    }

    private void update() {
        boolean requested = VoiceService.connectionRequested(this);
        String detail =
                !requested
                        ? getString(R.string.watch_disconnected)
                        : VoiceService.running
                                ? VoiceService.status
                                : getString(R.string.watch_connecting);
        if (!detail.contentEquals(status.getText())) status.setText(detail);
        int action = requested ? R.string.watch_disconnect : R.string.watch_connect;
        if (!getString(action).contentEquals(connection.getText())) connection.setText(action);
        int hint = requested ? R.string.watch_reconnect_on : R.string.watch_reconnect_off;
        if (!getString(hint).contentEquals(connectionHint.getText())) connectionHint.setText(hint);
        switch (page) {
            case RECORDINGS -> recordingsPanel.refresh();
            case INBOX -> inboxPanel.refresh();
            case SHOPPING -> shoppingPanel.refresh();
        }
    }
}
