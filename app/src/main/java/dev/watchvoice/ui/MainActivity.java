package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.ACCENT;
import static dev.watchvoice.ui.UiViews.BG;
import static dev.watchvoice.ui.UiViews.CARD;
import static dev.watchvoice.ui.UiViews.INK;
import static dev.watchvoice.ui.UiViews.MATCH;
import static dev.watchvoice.ui.UiViews.MUTED;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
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

import java.util.ArrayList;

public final class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status, recordingsTab, shoppingTab;
    private LinearLayout library;
    private ShoppingPanel shoppingPanel;
    private RecordingsPanel recordingsPanel;
    private Button connection;
    private boolean showShopping, backRegistered;
    private final android.window.OnBackInvokedCallback onBack =
            () -> {
                if (showShopping) showPage(false);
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
        showShopping = state != null && state.getBoolean("shopping");
        configureEdgeToEdge();
        LinearLayout root = views.column();
        root.setBackgroundColor(BG);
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
        Button settings =
                views.action("Settings", ACCENT, 0, () -> new SettingsDialog(this, views).show());
        heading.addView(settings);
        header.addView(heading);
        views.gap(header, 10);
        LinearLayout tabs = views.row();
        tabs.setBackground(views.shape(CARD, 26));
        views.pad(tabs, 4, 4, 4, 4);
        recordingsTab = tab("Recordings", false);
        shoppingTab = tab("Shopping", true);
        views.grow(tabs, recordingsTab);
        views.grow(tabs, shoppingTab);
        header.addView(tabs);

        library = views.column();
        root.addView(library, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout panel = views.column();
        views.pad(panel, 20, 3, 20, 6);
        library.addView(panel);
        LinearLayout card = views.column();
        card.setBackground(views.shape(CARD, 22));
        views.pad(card, 16, 12, 12, 12);
        panel.addView(card);
        LinearLayout connectionRow = views.row();
        LinearLayout connectionCopy = views.column();
        connectionCopy.addView(views.title("Watch connection", 16));
        status = views.label("", 13, MUTED);
        views.pad(status, 0, 4, 8, 2);
        connectionCopy.addView(status);
        views.grow(connectionRow, connectionCopy);
        connection =
                views.action(
                        "Connect",
                        INK,
                        ACCENT,
                        () -> {
                            if (VoiceService.running) {
                                stopService(new Intent(this, VoiceService.class));
                                update();
                            } else startCapture();
                        });
        connectionRow.addView(connection);
        card.addView(connectionRow);
        views.gap(panel, 9);

        recordingsPanel = new RecordingsPanel(this, views, state, this::syncBackCallback);
        library.addView(recordingsPanel.view(), new LinearLayout.LayoutParams(MATCH, 0, 1));

        shoppingPanel = new ShoppingPanel(this, views);
        root.addView(shoppingPanel.view(), new LinearLayout.LayoutParams(MATCH, 0, 1));
        setContentView(root);
        showPage(showShopping);
        update();
    }

    @SuppressWarnings("deprecation") // Android 15+ enforces edge-to-edge for target SDK 35.
    private void configureEdgeToEdge() {
        if (android.os.Build.VERSION.SDK_INT < 35) getWindow().setDecorFitsSystemWindows(false);
    }

    private TextView tab(String name, boolean shop) {
        TextView v = views.title(name, 15);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(views.dp(48));
        v.setOnClickListener(x -> showPage(shop));
        return v;
    }

    private void showPage(boolean shop) {
        showShopping = shop;
        library.setVisibility(shop ? View.GONE : View.VISIBLE);
        shoppingPanel.view().setVisibility(shop ? View.VISIBLE : View.GONE);
        styleTab(recordingsTab, !shop);
        styleTab(shoppingTab, shop);
        if (shop) {
            recordingsPanel.releasePlayer();
            shoppingPanel.refresh();
        } else {
            recordingsPanel.refresh();
        }
        syncBackCallback();
    }

    private void styleTab(TextView tab, boolean active) {
        tab.setSelected(active);
        tab.setTextColor(active ? INK : MUTED);
        tab.setBackground(views.surface(active ? ACCENT : 0, 23));
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("shopping", showShopping);
        recordingsPanel.saveState(out);
    }

    private void syncBackCallback() {
        boolean needsBack = showShopping || recordingsPanel.isSelecting();
        if (needsBack && !backRegistered) {
            getOnBackInvokedDispatcher()
                    .registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, onBack);
        } else if (!needsBack && backRegistered) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(onBack);
        }
        backRegistered = needsBack;
    }

    private void startCapture() {
        ArrayList<String> permissions = new ArrayList<>();
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED)
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!permissions.isEmpty()) {
            requestPermissions(permissions.toArray(new String[0]), 5);
            return;
        }
        try {
            startForegroundService(new Intent(this, VoiceService.class));
        } catch (Exception e) {
            Toast.makeText(this, "Could not start: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 5
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                        == PackageManager.PERMISSION_GRANTED)
            startForegroundService(new Intent(this, VoiceService.class));
    }

    @Override
    public void onResume() {
        super.onResume();
        ui.post(refresh);
    }

    @Override
    public void onPause() {
        ui.removeCallbacks(refresh);
        recordingsPanel.releasePlayer();
        super.onPause();
    }

    @Override
    public void onDestroy() {
        if (backRegistered) getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(onBack);
        recordingsPanel.close();
        super.onDestroy();
    }

    private void update() {
        status.setText(VoiceService.status);
        connection.setText(VoiceService.running ? "Disconnect" : "Connect");
        if (showShopping) shoppingPanel.refresh();
        else recordingsPanel.refresh();
    }
}
