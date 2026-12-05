package dev.watchvoice.capture;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import dev.watchvoice.audio.OggOpus;
import dev.watchvoice.groq.SpeechEngine;
import dev.watchvoice.storage.RecordingFiles;
import dev.watchvoice.ui.MainActivity;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class VoiceService extends Service {
    public static volatile String status = "Ready to connect";
    public static volatile boolean running;
    public static volatile int notifications, voicePackets;
    private static final String TAG = "WatchVoice";
    private HandlerThread thread;
    private Handler worker;
    private BluetoothGatt gatt;
    private RecordingProcessor processor;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private OggOpus recording;
    private File partial;
    private String basename;
    private long session, lastFinished = -1, lastFinishedAt;
    private int sequence = -1, missing, packets;
    private boolean beganAtStart;
    private volatile boolean stopping;
    private final Runnable idle = () -> finishRecording("Watch stopped sending audio");

    public void onCreate() {
        super.onCreate();
        thread = new HandlerThread("WatchVoiceBluetooth");
        thread.start();
        worker = new Handler(thread.getLooper());
        processor =
                new RecordingProcessor(
                        this,
                        this::log,
                        message -> {
                            if (!stopping)
                                getSystemService(NotificationManager.class)
                                        .notify(23, notification(message));
                        });
        decoder.submit(
                () -> {
                    try {
                        SpeechEngine.prepare(this);
                    } catch (Exception e) {
                        SpeechEngine.status = "Speech setup failed";
                        log("ASR setup failed: " + e.getMessage());
                    }
                });
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(
                new NotificationChannel(
                        "watch_voice", "Watch connection", NotificationManager.IMPORTANCE_LOW));
    }

    private Notification notification(String message) {
        PendingIntent open =
                PendingIntent.getActivity(
                        this,
                        0,
                        new Intent(this, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Intent stop = new Intent(this, VoiceService.class).setAction("stop");
        PendingIntent end =
                PendingIntent.getService(
                        this,
                        1,
                        stop,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, "watch_voice")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Watch Voice")
                .setContentText(message)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Stop", end).build())
                .build();
    }

    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(
                23,
                notification("Connecting to your watch"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        if (!running) {
            running = true;
            notifications = 0;
            voicePackets = 0;
            worker.post(this::connect);
        }
        return START_NOT_STICKY;
    }

    private synchronized void log(String message) {
        Log.i(TAG, message);
        File diagnostics = new File(getFilesDir(), "diagnostic.txt");
        try (FileOutputStream stream =
                new FileOutputStream(diagnostics, diagnostics.length() < 128 * 1024)) {
            stream.write(
                    (new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date())
                                    + " "
                                    + message
                                    + "\n")
                            .getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            Log.e(TAG, "Diagnostic file could not be written");
        }
    }

    private void state(String value) {
        status = value;
        log(value);
        if (!stopping) getSystemService(NotificationManager.class).notify(23, notification(value));
    }

    @SuppressLint("MissingPermission") // Checked here and before starting the foreground service.
    private void connect() {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            state("Allow Bluetooth access, then try again");
            stopSelf();
            return;
        }
        try {
            BluetoothManager manager = getSystemService(BluetoothManager.class);
            if (manager.getAdapter() == null || !manager.getAdapter().isEnabled()) {
                state("Turn on Bluetooth, then connect again");
                stopSelf();
                return;
            }
            List<BluetoothDevice> matches = new ArrayList<>();
            for (BluetoothDevice device : manager.getConnectedDevices(BluetoothProfile.GATT)) {
                String name = device.getName();
                if (name != null
                        && (name.toUpperCase(Locale.ROOT).contains("COROS")
                                || name.toUpperCase(Locale.ROOT).contains("APEX")))
                    matches.add(device);
            }
            log("Connected COROS candidates: " + matches.size());
            if (matches.size() != 1) {
                state(
                        matches.isEmpty()
                                ? "Open COROS and connect your watch, then try again"
                                : "More than one COROS watch is connected");
                stopSelf();
                return;
            }
            state("Connecting alongside COROS…");
            gatt = matches.get(0).connectGatt(this, false, callback, BluetoothDevice.TRANSPORT_LE);
            worker.postDelayed(
                    () -> {
                        if (!stopping && status.equals("Connecting alongside COROS…")) {
                            state("Connection timed out. Reconnect in COROS and try again.");
                            stopSelf();
                        }
                    },
                    20000);
        } catch (Exception e) {
            state("Connection failed: " + e.getClass().getSimpleName());
            stopSelf();
        }
    }

    @SuppressLint(
            "MissingPermission") // Callbacks are registered only after the Bluetooth permission
    // check.
    private final BluetoothGattCallback callback =
            new BluetoothGattCallback() {
                public void onConnectionStateChange(BluetoothGatt g, int result, int newState) {
                    worker.post(
                            () -> {
                                if (stopping) return;
                                log("GATT connection status=" + result + " state=" + newState);
                                if (result == BluetoothGatt.GATT_SUCCESS
                                        && newState == BluetoothProfile.STATE_CONNECTED) {
                                    state("Finding watch services…");
                                    if (!g.discoverServices()) {
                                        state("Service discovery could not start");
                                        stopSelf();
                                    }
                                } else if (newState == BluetoothProfile.STATE_DISCONNECTED
                                        || result != BluetoothGatt.GATT_SUCCESS) {
                                    finishRecording("Watch disconnected");
                                    state("Watch disconnected. Tap Connect watch to retry.");
                                    stopSelf();
                                }
                            });
                }

                public void onServicesDiscovered(BluetoothGatt g, int result) {
                    worker.post(
                            () -> {
                                if (stopping) return;
                                if (result != BluetoothGatt.GATT_SUCCESS) {
                                    state("Service discovery failed: " + result);
                                    stopSelf();
                                    return;
                                }
                                int registered = 0;
                                for (BluetoothGattService s : g.getServices()) {
                                    log("SERVICE " + s.getUuid());
                                    for (BluetoothGattCharacteristic c : s.getCharacteristics()) {
                                        int properties = c.getProperties();
                                        log(
                                                "CHAR "
                                                        + c.getUuid()
                                                        + " handle="
                                                        + c.getInstanceId()
                                                        + " properties="
                                                        + properties);
                                        if ((properties
                                                        & (BluetoothGattCharacteristic
                                                                        .PROPERTY_NOTIFY
                                                                | BluetoothGattCharacteristic
                                                                        .PROPERTY_INDICATE))
                                                != 0) {
                                            // Register only this app's callback. COROS already
                                            // enables the remote CCCD.
                                            boolean ok = g.setCharacteristicNotification(c, true);
                                            log("REGISTER " + c.getUuid() + " result=" + ok);
                                            if (ok) registered++;
                                        }
                                    }
                                }
                                if (registered == 0) {
                                    state("No watch notification channels found");
                                    stopSelf();
                                } else state("Connected · press the watch voice button");
                            });
                }

                public void onCharacteristicChanged(
                        BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
                    byte[] copy = value.clone();
                    String uuid = c.getUuid().toString();
                    int handle = c.getInstanceId();
                    worker.post(() -> receive(uuid, handle, copy));
                }

                @SuppressWarnings("deprecation")
                public void onCharacteristicChanged(
                        BluetoothGatt g, BluetoothGattCharacteristic c) {
                    byte[] data = c.getValue();
                    if (data != null) onCharacteristicChanged(g, c, data);
                }
            };

    private void receive(String uuid, int handle, byte[] data) {
        if (stopping) return;
        notifications++;
        if (notifications == 1 || notifications % 100 == 0)
            log(
                    "Notifications="
                            + notifications
                            + " voicePackets="
                            + voicePackets
                            + " latestHandle="
                            + handle);
        try {
            VoicePacket p = VoicePacket.parse(data);
            if (p == null) return;
            if (recording == null
                    && p.session == lastFinished
                    && SystemClock.elapsedRealtime() - lastFinishedAt < 5000) return;
            if (p.audio != null && p.audio.length > 0) {
                if (recording != null && p.session != session) finishRecording("New watch session");
                if (recording == null) {
                    session = p.session;
                    sequence = -1;
                    packets = 0;
                    missing = 0;
                    beganAtStart = p.status == 1 && p.sequence == 0;
                    basename =
                            "Note-"
                                    + new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US)
                                            .format(new Date());
                    partial = new File(RecordingFiles.directory(this), basename + ".ogg.partial");
                    recording = new OggOpus(partial);
                    state("Recording from your watch…");
                    log("VOICE_CHARACTERISTIC " + uuid + " handle=" + handle);
                }
                if (p.sequence <= sequence) return;
                if (p.sequence > sequence + 1) missing += p.sequence - sequence - 1;
                sequence = p.sequence;
                packets++;
                voicePackets++;
                for (int i = 0; i < p.audio.length; i += p.frameBytes)
                    recording.add(Arrays.copyOfRange(p.audio, i, i + p.frameBytes));
                worker.removeCallbacks(idle);
                worker.postDelayed(idle, 4000);
                if (recording.frameCount() >= 18000) finishRecording("90-second recording limit");
            }
            if (recording != null && p.session == session && (p.status == 2 || p.status == 4))
                finishRecording(p.status == 2 ? "Complete" : "Cancelled on watch");
        } catch (Exception e) {
            log("Voice packet rejected: " + e.getMessage());
            if (recording != null) {
                missing++;
                finishRecording("Unsupported or damaged packet");
            }
        }
    }

    private void finishRecording(String reason) {
        worker.removeCallbacks(idle);
        if (recording == null) return;
        OggOpus writer = recording;
        recording = null;
        lastFinished = session;
        lastFinishedAt = SystemClock.elapsedRealtime();
        File output = new File(RecordingFiles.directory(this), basename + ".ogg");
        File metadata = new File(RecordingFiles.directory(this), basename + ".json");
        final int count = packets, gaps = missing, frames = writer.frameCount();
        final boolean complete = beganAtStart && gaps == 0 && "Complete".equals(reason);
        final boolean usableForShopping =
                beganAtStart
                        && gaps == 0
                        && ("Complete".equals(reason) || "Cancelled on watch".equals(reason));
        try {
            writer.close();
            synchronized (RecordingFiles.LOCK) {
                if (!partial.renameTo(output))
                    throw new IOException("Could not finalize recording");
                JSONObject info =
                        new JSONObject()
                                .put("frames", frames)
                                .put("packets", count)
                                .put("missingPackets", gaps)
                                .put("durationSeconds", frames * 0.005)
                                .put("complete", complete)
                                .put("reason", reason);
                try (FileOutputStream file = new FileOutputStream(metadata)) {
                    file.write(info.toString(2).getBytes(StandardCharsets.UTF_8));
                }
            }
            state(
                    (complete ? "Saved recording" : "Saved partial recording")
                            + " · "
                            + String.format(Locale.US, "%.1f s", frames * 0.005));
            log(
                    "SAVED file="
                            + output.getName()
                            + " frames="
                            + frames
                            + " packets="
                            + count
                            + " gaps="
                            + gaps
                            + " complete="
                            + complete);
            decoder.execute(() -> processor.process(output, usableForShopping));
        } catch (Exception e) {
            state("Could not save recording: " + e.getMessage());
        }
    }

    public IBinder onBind(Intent intent) {
        return null;
    }

    @SuppressLint("MissingPermission") // Closing an existing GATT connection during cleanup.
    public void onDestroy() {
        stopping = true;
        running = false;
        worker.post(
                () -> {
                    finishRecording("Stopped early");
                    if (gatt != null) {
                        try {
                            gatt.close();
                        } catch (SecurityException ignored) {
                        }
                        gatt = null;
                    }
                    decoder.shutdown();
                    worker.removeCallbacksAndMessages(null);
                    thread.quitSafely();
                    if (status.startsWith("Connected") || status.startsWith("Recording"))
                        status = "Disconnected";
                    log("Capture service stopped");
                });
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
