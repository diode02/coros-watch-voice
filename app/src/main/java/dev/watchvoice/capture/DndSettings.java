package dev.watchvoice.capture;

import android.content.Context;
import android.content.SharedPreferences;

public final class DndSettings {
    public static final String ENABLED = "enabled";
    public static final String PHONE_TO_WATCH = "phone_to_watch";
    public static final String SCREEN_ON = "screen_on_seconds";
    public static final String SCREEN_OFF = "screen_off_seconds";
    public static final int DEFAULT_ON = 15, DEFAULT_OFF = 60;
    private static final int[] OPTIONS = {5, 10, 15, 30, 60, 120};

    private DndSettings() {}

    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("dnd_sync", Context.MODE_PRIVATE);
    }

    public static int[] options() { return OPTIONS.clone(); }

    public static int interval(SharedPreferences prefs, boolean interactive) {
        int fallback = interactive ? DEFAULT_ON : DEFAULT_OFF;
        int seconds = prefs.getInt(interactive ? SCREEN_ON : SCREEN_OFF, fallback);
        for (int option : OPTIONS) if (option == seconds) return seconds;
        return fallback;
    }
}
