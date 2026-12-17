package dev.watchvoice.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.widget.Toast;

import dev.watchvoice.R;
import dev.watchvoice.capture.VoiceService;

import java.util.ArrayList;

/** Keeps permission prompts and foreground connection starts in user-facing activities. */
final class WatchConnection {
    static final int REQUEST_PERMISSIONS = 5;
    private static final String SETUP_SEEN = "watch_setup_seen";

    private WatchConnection() {}

    static boolean showSetupPrompt(Activity activity) {
        if (VoiceService.connectionRequested(activity)) dismissSetupPrompt(activity);
        return !settings(activity).getBoolean(SETUP_SEEN, false);
    }

    static void dismissSetupPrompt(Activity activity) {
        if (!settings(activity).getBoolean(SETUP_SEEN, false)) {
            settings(activity).edit().putBoolean(SETUP_SEEN, true).apply();
        }
    }

    static void toggle(Activity activity) {
        if (VoiceService.connectionRequested(activity)) {
            VoiceService.requestDisconnect(activity);
            return;
        }
        ArrayList<String> permissions = new ArrayList<>();
        if (!hasBluetooth(activity)) permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!settings(activity).getBoolean("asked_notifications", false)
                && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS);
            settings(activity).edit().putBoolean("asked_notifications", true).apply();
        }
        if (!permissions.isEmpty()) {
            activity.requestPermissions(permissions.toArray(new String[0]), REQUEST_PERMISSIONS);
        } else {
            start(activity, true);
        }
    }

    static void permissionResult(Activity activity, int code) {
        if (code != REQUEST_PERMISSIONS) return;
        if (hasBluetooth(activity)) start(activity, true);
        else Toast.makeText(activity, R.string.watch_bluetooth_permission, Toast.LENGTH_LONG).show();
    }

    static void restore(Activity activity) {
        if (!VoiceService.connectionRequested(activity) || VoiceService.running) return;
        if (hasBluetooth(activity)) start(activity, false);
        else VoiceService.setConnectionRequested(activity, false);
    }

    private static void start(Activity activity, boolean explicit) {
        if (!hasBluetooth(activity)) return;
        if (explicit) VoiceService.setConnectionRequested(activity, true);
        try {
            activity.startForegroundService(new Intent(activity, VoiceService.class));
            dismissSetupPrompt(activity);
        } catch (IllegalStateException | SecurityException e) {
            if (explicit) VoiceService.setConnectionRequested(activity, false);
            Toast.makeText(activity, R.string.watch_start_failed, Toast.LENGTH_LONG).show();
        }
    }

    private static boolean hasBluetooth(Activity activity) {
        return activity.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static SharedPreferences settings(Activity activity) {
        return activity.getSharedPreferences("watch_setup", Activity.MODE_PRIVATE);
    }
}
