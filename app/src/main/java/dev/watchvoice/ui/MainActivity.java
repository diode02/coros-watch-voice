package dev.watchvoice.ui;

import static dev.watchvoice.ui.UiViews.MATCH;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.watchvoice.R;
import dev.watchvoice.groq.GroqHealth;


public final class MainActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView inboxTab, shoppingTab;
    private LinearLayout setupPrompt;
    private ShoppingPanel shoppingPanel;
    private InboxPanel inboxPanel;
    private Button groqNotice;
    private final SharedPreferences.OnSharedPreferenceChangeListener groqStatusListener =
            (preferences, key) -> updateSetupAndGroqNotice();
    private enum Page { INBOX, SHOPPING }
    private Page page = Page.INBOX;
    private boolean backRegistered;
    private final android.window.OnBackInvokedCallback onBack = () -> {
        if (page == Page.SHOPPING) showPage(Page.INBOX);
        else if (inboxPanel.isSelecting()) inboxPanel.endSelection();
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
            String saved = state.getString("page", state.getBoolean("shopping") ? "SHOPPING" : "INBOX");
            try {
                page = Page.valueOf(saved);
            } catch (IllegalArgumentException ignored) {
                page = Page.INBOX;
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
        inboxTab = tab("Inbox", Page.INBOX);
        shoppingTab = tab("Shopping", Page.SHOPPING);
        views.grow(tabs, inboxTab);
        views.grow(tabs, shoppingTab);
        header.addView(tabs);
        groqNotice = views.action("", views.onWarning(), views.warning(), this::openSettings);
        groqNotice.setVisibility(View.GONE);
        LinearLayout.LayoutParams noticeParams =
                new LinearLayout.LayoutParams(MATCH, UiViews.WRAP);
        noticeParams.topMargin = views.dp(8);
        header.addView(groqNotice, noticeParams);


        setupPrompt = views.row();
        setupPrompt.setBackground(views.shape(views.surface(), 14));
        views.grow(setupPrompt, views.action("Set up your watch", views.accent(), 0,
                () -> startActivity(new Intent(this, SettingsActivity.class)
                        .putExtra(SettingsActivity.OPEN_CONNECTION, true))));
        setupPrompt.addView(views.action("Not now", views.muted(), 0, () -> {
            WatchConnection.dismissSetupPrompt(this);
            updateSetupAndGroqNotice();
        }));
        LinearLayout.LayoutParams setupParams =
                new LinearLayout.LayoutParams(MATCH, UiViews.WRAP);
        setupParams.topMargin = views.dp(8);
        header.addView(setupPrompt, setupParams);

        inboxPanel = new InboxPanel(this, views, state, this::syncBackCallback, this::openLinkedShopping);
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

    private void updateSetupAndGroqNotice() {
        boolean setup = WatchConnection.showSetupPrompt(this);
        setupPrompt.setVisibility(setup ? View.VISIBLE : View.GONE);
        GroqHealth status = GroqHealth.current(this);
        groqNotice.setVisibility(!setup && status.showWarning() ? View.VISIBLE : View.GONE);
        if (!setup && status.showWarning()) groqNotice.setText(status.title() + " · Open settings");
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
        inboxPanel.view().setVisibility(next == Page.INBOX ? View.VISIBLE : View.GONE);
        shoppingPanel.view().setVisibility(next == Page.SHOPPING ? View.VISIBLE : View.GONE);
        styleTab(inboxTab, next == Page.INBOX);
        styleTab(shoppingTab, next == Page.SHOPPING);
        if (next == Page.INBOX) {
            shoppingPanel.releasePlayer();
            shoppingPanel.focusRecording(null);
            inboxPanel.refresh();
        } else {
            inboxPanel.dismissPage();
            shoppingPanel.refresh();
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
        inboxPanel.saveState(out);
    }

    private void syncBackCallback() {
        boolean needsBack = page == Page.SHOPPING || inboxPanel.isSelecting();
        if (needsBack && !backRegistered) {
            getOnBackInvokedDispatcher()
                    .registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, onBack);
        } else if (!needsBack && backRegistered) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(onBack);
        }
        backRegistered = needsBack;
    }

    @Override
    public void onResume() {
        super.onResume();
        GroqHealth.preferences(this).registerOnSharedPreferenceChangeListener(groqStatusListener);
        WatchConnection.restore(this);
        updateSetupAndGroqNotice();
        ui.post(refresh);
    }

    @Override
    public void onPause() {
        GroqHealth.preferences(this).unregisterOnSharedPreferenceChangeListener(groqStatusListener);
        ui.removeCallbacks(refresh);
        inboxPanel.releasePlayer();
        shoppingPanel.releasePlayer();
        super.onPause();
    }

    @Override
    public void onDestroy() {
        if (backRegistered) getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(onBack);
        inboxPanel.close();
        super.onDestroy();
    }

    private void update() {
        if (page == Page.INBOX) inboxPanel.refresh();
        else shoppingPanel.refresh();
    }
}
