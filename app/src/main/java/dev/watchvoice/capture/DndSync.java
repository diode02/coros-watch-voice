package dev.watchvoice.capture;

import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;

import java.time.LocalTime;

final class DndSync {
    interface Transport {
        boolean send(byte[] packet);
        boolean voiceBusy();
    }

    private static final String PHONE_RULE = "owns_phone_rule";
    private static final String PIXEL_OVERRIDE = "pixel_override_for_watch_dnd";
    private static final String WATCH_WARNING = "check_watch_schedule";
    private static final long RESPONSE_MS = 4_000L;
    private static final long LOSS_GRACE_MS = 30_000L;
    private static final int NONE = -1, READ = 2, START = 1, STOP = 0;
    private final Handler worker;
    private final Transport wire;
    private final SharedPreferences prefs;
    private final NotificationManager modes;
    private final PowerManager power;
    private final PowerManager.WakeLock wake;
    private final Runnable poll = this::requestRead;
    private final Runnable timeout = this::responseTimedOut;
    private final Runnable stale = this::releasePhone;
    private final Runnable expire = this::nudge;
    private final Runnable endShutdown = this::completeShutdown;
    private final DndSourcePolicy sources = new DndSourcePolicy();
    private boolean linked, enabled, ownsPhone, windowVerified, losing, closed, shuttingDown;
    private int pending = NONE, confirming = NONE;
    private long watchDeadline;
    private CorosDndWire.Window window;
    private Runnable stopped;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> {
                if (DndSettings.ENABLED.equals(key) || DndSettings.PHONE_TO_WATCH.equals(key)
                        || DndSettings.SCREEN_ON.equals(key)
                        || DndSettings.SCREEN_OFF.equals(key)) workerPostPreferences();
            };

    DndSync(Context context, Handler worker, Transport wire) {
        this.worker = worker;
        this.wire = wire;
        prefs = DndSettings.prefs(context);
        modes = context.getSystemService(NotificationManager.class);
        power = context.getSystemService(PowerManager.class);
        wake = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WatchVoice:DndSync");
        wake.setReferenceCounted(false);
        ownsPhone = prefs.getBoolean(PHONE_RULE, false);
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener);
    }

    static boolean supportedAndroid() { return Build.VERSION.SDK_INT >= 35; }

    private boolean access() { return supportedAndroid() && modes.isNotificationPolicyAccessGranted(); }

    private void workerPostPreferences() { worker.post(this::preferencesChanged); }

    void begin() {
        releasePhone(); // Recover the app's rule after process death or replacement.
        preferencesChanged();
    }

    void linked() {
        linked = true;
        sources.reset();
        preferencesChanged();
    }

    void unlinked() {
        linked = false;
        sources.reset();
        resetReads();
        window = null; // No blind writes after a disconnect: only the enabled bit is known.
        windowVerified = false;
        releasePhone();
        powerHold();
        setStatus("Waiting for the watch");
        if (stopped != null) completeShutdown();
    }

    private void preferencesChanged() {
        if (closed) return;
        boolean next = prefs.getBoolean(DndSettings.ENABLED, false) && !shuttingDown;
        if (next != enabled) {
            enabled = next;
            sources.reset();
        }
        if (!enabled || !access()) releasePhone();
        powerHold();
        if (!enabled && window == null && pending == NONE) {
            worker.removeCallbacks(poll);
            setStatus("Off");
            return;
        }
        if (linked) nudge();
        else if (enabled) setStatus("Waiting for the watch");
    }

    void systemChanged() {
        if (closed) return;
        powerHold();
        if (enabled || window != null) nudge();
    }

    private void powerHold() {
        boolean needed = linked && (enabled || window != null) && access() && !power.isInteractive();
        if (needed && !wake.isHeld()) wake.acquire(); // Released on screen wake, disable or link loss.
        else if (!needed && wake.isHeld()) wake.release();
    }

    private void releasePhone() { if (ownsPhone) phoneRule(false); }

    private void phoneRule(boolean quiet) {
        if (!access()) return;
        boolean previouslyOwned = ownsPhone;
        try {
            if (quiet && !ownsPhone) {
                ownsPhone = true; // Persist first so an interrupted call can be cleaned up on restart.
                prefs.edit().putBoolean(PHONE_RULE, true).commit();
            }
            modes.setInterruptionFilter(quiet
                    ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                    : NotificationManager.INTERRUPTION_FILTER_ALL);
            if (!quiet) {
                ownsPhone = false;
                prefs.edit().remove(PHONE_RULE).apply();
            }
        } catch (SecurityException ignored) {
            if (quiet && !previouslyOwned) {
                ownsPhone = false;
                prefs.edit().remove(PHONE_RULE).apply();
            }
            setStatus("Allow Modes access to manage DND");
        }
    }

    private void nudge() {
        if (closed || !linked || pending != NONE) return;
        worker.removeCallbacks(poll);
        worker.post(poll);
    }

    private void requestRead() {
        if (closed || !linked || pending != NONE || (!enabled && window == null)) return;
        if (!access()) {
            setStatus("Allow Modes access");
            if (window == null) return;
        }
        if (wire.voiceBusy()) {
            worker.postDelayed(poll, 1_000L);
            return;
        }
        request(READ, CorosDndWire.query());
    }

    private void request(int action, byte[] packet) {
        pending = action;
        if (!wire.send(packet)) {
            responseTimedOut();
            return;
        }
        worker.removeCallbacks(timeout);
        worker.postDelayed(timeout, RESPONSE_MS);
    }

    private void responseTimedOut() {
        if (pending == START || pending == STOP || confirming != NONE) {
            window = null;
            windowVerified = false;
            confirming = NONE;
            worker.removeCallbacks(expire);
            powerHold();
        }
        pending = NONE;
        if (!losing) {
            losing = true;
            worker.postDelayed(stale, LOSS_GRACE_MS);
        }
        setStatus("Watch did not reply; retrying");
        nextRead(5_000L);
        if (stopped != null && window == null) completeShutdown();
    }

    private void nextRead(long delay) {
        worker.removeCallbacks(poll);
        if (linked && (enabled || window != null)) worker.postDelayed(poll, delay);
    }

    boolean received(byte[] data) {
        // Consume only protocol-shaped notifications on the control receive characteristic.
        if (CorosDndWire.ack(data)) {
            if (pending == START || pending == STOP) {
                confirming = pending;
                pending = NONE;
                worker.removeCallbacks(timeout);
                nextRead(650L);
            }
            return true;
        }
        CorosDndWire.State state = CorosDndWire.state(data);
        if (state == null) return false;
        if (pending != READ) return true;
        pending = NONE;
        worker.removeCallbacks(timeout);
        worker.removeCallbacks(stale);
        losing = false;
        if (confirming != NONE) {
            if (confirming == START && state.schedule()) {
                windowVerified = true;
                remember("Pixel quiet mode scheduled DND on the watch for today.");
            } else if (confirming == STOP && !state.schedule()) {
                clearWindow();
                remember("Cleared WristSpan’s watch DND window.");
            }
            else { window = null; windowVerified = false; }
            confirming = NONE;
        }
        if (!state.schedule() && prefs.getBoolean(WATCH_WARNING, false)) clearWindow();
        apply(state);
        if (pending == NONE) nextRead(1_000L * DndSettings.interval(prefs, power.isInteractive()));
        if (stopped != null && window == null && pending == NONE) completeShutdown();
        return true;
    }

    private void clearWindow() {
        window = null;
        windowVerified = false;
        worker.removeCallbacks(expire);
        prefs.edit().remove(WATCH_WARNING).apply();
        powerHold();
    }

    private void cancelWindow() {
        if (windowVerified && window != null) request(STOP, CorosDndWire.schedule(window, false));
    }

    private void apply(CorosDndWire.State state) {
        if (!access() || !enabled) {
            if (windowVerified && state.schedule()) cancelWindow();
            return;
        }
        int filter = modes.getCurrentInterruptionFilter();
        if (filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return;
        boolean quiet = filter > NotificationManager.INTERRUPTION_FILTER_ALL;
        // Observe through ownership transitions as well: our own quiet rule is not a new
        // phone-originated request once the watch returns to Daily.
        boolean override = prefs.getBoolean(PIXEL_OVERRIDE, false);
        if (!state.manual() && override) {
            prefs.edit().remove(PIXEL_OVERRIDE).apply();
            override = false;
        }
        boolean phoneToWatch = prefs.getBoolean(DndSettings.PHONE_TO_WATCH, false);
        DndSourcePolicy.Decision decision = sources.read(
                state.manual(), quiet, state.schedule(), phoneToWatch, override);
        if (ownsPhone) {
            if (!state.manual() || !quiet) {
                if (state.manual() && !quiet) rememberPixelOverride();
                releasePhone();
                if (!ownsPhone) {
                    setStatus(state.manual() ? "Pixel override until the next watch toggle" : "Ready");
                    remember(state.manual() ? "Left the Pixel mode as you set it."
                            : "Watch returned to Daily. WristSpan’s Pixel rule was cleared.");
                }
            } else setStatus("Following watch DND");
            return;
        }
        if (windowVerified && state.schedule()) {
            if (!phoneToWatch || !quiet || android.os.SystemClock.elapsedRealtime() >= watchDeadline) {
                cancelWindow();
            } else setStatus("Watch quiet scheduled by the Pixel");
            return;
        }
        switch (decision) {
            case FOLLOW_WATCH -> {
                phoneRule(true);
                if (ownsPhone) {
                    setStatus("Following watch DND");
                    remember("Watch DND turned on WristSpan’s Pixel rule.");
                }
            }
            case KEEP_PHONE_QUIET -> {
                setStatus("Watch and Pixel are already quiet");
                remember("Watch DND was on. The existing Pixel quiet mode was left alone.");
            }
            case WATCH_DAILY -> {
                setStatus(quiet ? "Watch Daily; Pixel quiet mode left unchanged" : "Ready");
                remember(quiet ? "Watch was in Daily. The existing Pixel quiet mode was left alone."
                        : "Watch was in Daily. No Pixel mode was changed.");
            }
            case EXISTING_SCHEDULE -> {
                setStatus(prefs.getBoolean(WATCH_WARNING, false)
                        ? "Check the DND schedule on your watch" : "Existing watch schedule left unchanged");
                remember("Left the configured watch schedule unchanged.");
            }
            case PIXEL_OVERRIDE -> {
                if (!override) {
                    rememberPixelOverride();
                    remember("Left the Pixel mode as you set it.");
                }
                setStatus("Pixel override until the next watch toggle");
            }
            case PHONE_REQUEST -> startWatchWindow();
            case NONE -> {
                if (!quiet && !state.manual() && !state.schedule()) setStatus("Ready");
            }
        }
    }

    private void rememberPixelOverride() {
        prefs.edit().putBoolean(PIXEL_OVERRIDE, true).apply();
    }

    private void startWatchWindow() {
        LocalTime now = LocalTime.now();
        CorosDndWire.Window next = CorosDndWire.Window.next(now);
        if (next == null) {
            setStatus("Phone-to-watch quiet unavailable at the end of the day");
            return;
        }
        window = next;
        prefs.edit().putBoolean(WATCH_WARNING, true).commit();
        long delay = (next.end() * 60L - now.toSecondOfDay()) * 1_000L;
        watchDeadline = android.os.SystemClock.elapsedRealtime() + delay;
        worker.postDelayed(expire, delay);
        request(START, CorosDndWire.schedule(next, true));
    }

    private void resetReads() {
        pending = NONE;
        confirming = NONE;
        losing = false;
        worker.removeCallbacks(poll);
        worker.removeCallbacks(timeout);
        worker.removeCallbacks(stale);
        worker.removeCallbacks(expire);
    }

    void shutdownWhenClean(Runnable completion) {
        if (shuttingDown) return;
        shuttingDown = true;
        stopped = completion;
        enabled = false;
        releasePhone();
        if (linked && (window != null || pending == START || confirming == START)) {
            worker.postDelayed(endShutdown, 8_000L);
            nudge();
        } else completeShutdown();
    }

    private void completeShutdown() {
        Runnable result = stopped;
        stopped = null;
        worker.removeCallbacks(endShutdown);
        if (result != null) result.run();
    }

    void close() {
        closed = true;
        stopped = null;
        linked = false;
        resetReads();
        worker.removeCallbacks(endShutdown);
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        releasePhone();
        powerHold();
        setStatus("Waiting for the watch");
    }

    private static void remember(String value) { VoiceService.dndLastAction = value; }
    private static void setStatus(String value) { VoiceService.dndStatus = value; }
}
