package dev.watchvoice.capture;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import dev.watchvoice.R;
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
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class VoiceService extends Service {
    public static volatile String status = "";
    public static volatile boolean running;
    public static volatile String dndStatus = "Waiting for the watch";
    public static volatile String dndLastAction = "";
    private static final UUID DND_SERVICE = UUID.fromString("6e400001-b5a3-f393-e0a9-77656c6f6f70");
    private static final UUID DND_SEND = UUID.fromString("6e400002-b5a3-f393-e0a9-77656c6f6f70");
    private static final UUID DND_RECEIVE = UUID.fromString("6e400003-b5a3-f393-e0a9-77656c6f6f70");
    public static volatile int notifications, voicePackets;
    private static final String TAG = "WatchVoice";
    private static final String ACTION_STOP = "dev.watchvoice.action.STOP_CAPTURE";
    private static final int NOTIFICATION_ID = 23;
    private static final long CONNECTION_TIMEOUT_MS = 20_000;

    public static boolean connectionRequested(Context context) {
        return context.getSharedPreferences("watch_connection", MODE_PRIVATE)
                .getBoolean("enabled", false);
    }

    public static void setConnectionRequested(Context context, boolean requested) {
        context.getSharedPreferences("watch_connection", MODE_PRIVATE)
                .edit()
                .putBoolean("enabled", requested)
                .apply();
    }

    private HandlerThread thread;
    private Handler worker;
    // All link/recording fields and timers are owned by the Bluetooth worker.
    private BluetoothGatt gatt;
    private boolean linkReady;
    private DndSync dnd;
    private BluetoothGattCharacteristic dndTx, dndRx;
    private boolean apexFour;
    private boolean dndListenerRegistered;
    private final BroadcastReceiver dndListener = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            worker.post(() -> { if (!stopping) dnd.systemChanged(); });
        }
    };
    private final ReconnectBackoff retryDelay = new ReconnectBackoff();
    private final Runnable reconnect = this::connect;
    private final Runnable connectionTimeout = this::onConnectionTimeout;
    private boolean adapterListenerRegistered;
    private final BroadcastReceiver adapterListener =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                        // The Bluetooth framework sends this broadcast from its own process. Query
                        // the
                        // actual adapter on our worker instead of trusting broadcast extras.
                        worker.post(VoiceService.this::onAdapterStateChanged);
                    }
                }
            };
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
        dnd = new DndSync(this, worker, new DndSync.Transport() {
            @Override public boolean send(byte[] data) { return writeDnd(data); }
            @Override public boolean voiceBusy() { return recording != null; }
        });
        worker.post(dnd::begin);
        IntentFilter dndSignals = new IntentFilter(Intent.ACTION_SCREEN_ON);
        dndSignals.addAction(Intent.ACTION_SCREEN_OFF);
        dndSignals.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        dndSignals.addAction(NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED);
        registerReceiver(dndListener, dndSignals, Context.RECEIVER_NOT_EXPORTED);
        dndListenerRegistered = true;
        processor =
                new RecordingProcessor(
                        this,
                        this::log,
                        message -> {
                            worker.post(
                                    () -> {
                                        if (!stopping && linkReady && recording == null) {
                                            updateNotification(message);
                                        }
                                    });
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
        Intent stop = new Intent(this, VoiceService.class).setAction(ACTION_STOP);
        PendingIntent end =
                PendingIntent.getService(
                        this,
                        1,
                        stop,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, "watch_voice")
                .setSmallIcon(R.drawable.ic_wristspan_notification)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(message)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(
                        new Notification.Action.Builder(
                                        null, getString(R.string.watch_disconnect), end)
                                .build())
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            setConnectionRequested(this, false);
            worker.removeCallbacks(reconnect);
            worker.post(() -> dnd.shutdownWhenClean(this::stopSelf));
            return START_NOT_STICKY;
        }
        if (!connectionRequested(this) || !canConnect()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            status = getString(R.string.watch_connecting);
            try {
                startForeground(
                        NOTIFICATION_ID,
                        notification(status),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } catch (SecurityException | IllegalStateException unavailable) {
                log(
                        "Could not start foreground capture: "
                                + unavailable.getClass().getSimpleName());
                stopSelf();
                return START_NOT_STICKY;
            }
            registerReceiver(
                    adapterListener,
                    new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                    Context.RECEIVER_EXPORTED);
            adapterListenerRegistered = true;
            running = true;
            notifications = 0;
            voicePackets = 0;
            worker.post(reconnect);
        }
        return START_NOT_STICKY;
    }

    public static void requestDisconnect(Context context) {
        setConnectionRequested(context, false);
        Intent intent = new Intent(context, VoiceService.class).setAction(ACTION_STOP);
        if (!running) return;
        try { context.startService(intent); }
        catch (IllegalStateException | SecurityException e) { context.stopService(intent); }
    }

    @SuppressLint("MissingPermission") // The existing link already passed the permission gate.
    private boolean writeDnd(byte[] packet) {
        if (stopping || gatt == null || dndTx == null || !linkReady || !canConnect()) return false;
        try {
            return gatt.writeCharacteristic(dndTx, packet,
                    BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS;
        } catch (RuntimeException e) {
            log("DND control unavailable: " + e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean canConnect() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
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

    private void updateNotification(String value) {
        getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification(value));
    }

    private void state(String value) {
        if (stopping) return;
        status = value;
        log(value);
        updateNotification(value);
    }

    private BluetoothAdapter adapter() {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        return manager == null ? null : manager.getAdapter();
    }

    @SuppressLint("MissingPermission") // canConnect() is checked before each connection attempt.
    private void connect() {
        worker.removeCallbacks(reconnect);
        if (stopping || gatt != null) return;
        if (!canConnect()) {
            stopSelf();
            return;
        }

        BluetoothAdapter bluetooth = adapter();
        if (bluetooth == null || !bluetooth.isEnabled()) {
            state(getString(R.string.watch_bluetooth_off));
            return; // A Bluetooth state change will wake the worker again.
        }

        try {
            BluetoothManager manager = getSystemService(BluetoothManager.class);
            List<BluetoothDevice> matches = new ArrayList<>();
            for (BluetoothDevice device : manager.getConnectedDevices(BluetoothProfile.GATT)) {
                String name = device.getName();
                if (name != null) {
                    String normalized = name.toUpperCase(Locale.ROOT);
                    if (normalized.contains("COROS") || normalized.contains("APEX")) {
                        matches.add(device);
                    }
                }
            }
            log("Connected COROS candidates: " + matches.size());
            if (matches.size() != 1) {
                scheduleRetry(
                        matches.isEmpty()
                                ? R.string.watch_waiting_coros
                                : R.string.watch_multiple_devices);
                return;
            }
            state(getString(R.string.watch_connecting));
            BluetoothDevice watch = matches.get(0);
            String name = watch.getName();
            apexFour = name != null && name.toUpperCase(Locale.ROOT).contains("APEX 4");
            gatt = watch.connectGatt(this, false, callback, BluetoothDevice.TRANSPORT_LE);
            if (gatt == null) {
                scheduleRetry(R.string.watch_retrying);
                return;
            }
            // Covers both the GATT connection and service discovery, even if callbacks never
            // arrive.
            worker.postDelayed(connectionTimeout, CONNECTION_TIMEOUT_MS);
        } catch (RuntimeException e) {
            log("GATT connection failed: " + e.getClass().getSimpleName());
            if (!canConnect()) stopSelf();
            else restartLink("Connection failed");
        }
    }

    private void onConnectionTimeout() {
        if (!stopping && gatt != null && !linkReady) restartLink("Connection timed out");
    }

    private void onAdapterStateChanged() {
        if (stopping) return;
        BluetoothAdapter bluetooth = adapter();
        if (bluetooth == null || !bluetooth.isEnabled()) {
            worker.removeCallbacks(reconnect);
            closeGatt();
            finishRecording("Bluetooth turned off");
            retryDelay.reset();
            state(getString(R.string.watch_bluetooth_off));
        } else if (gatt == null) {
            retryDelay.reset();
            connect();
        }
    }

    private void scheduleRetry(int summary) {
        worker.removeCallbacks(reconnect);
        if (stopping) return;
        BluetoothAdapter bluetooth = adapter();
        if (bluetooth == null || !bluetooth.isEnabled()) {
            state(getString(R.string.watch_bluetooth_off));
            return;
        }
        int delay = retryDelay.nextDelaySeconds();
        state(getString(R.string.watch_retry_with_delay, getString(summary), delay));
        worker.postDelayed(reconnect, delay * 1000L);
    }

    private void restartLink(String reason) {
        log(reason);
        closeGatt();
        finishRecording(reason);
        scheduleRetry(R.string.watch_retrying);
    }

    @SuppressLint("MissingPermission") // close must tolerate permission removal after connect.
    private void closeGatt() {
        worker.removeCallbacks(connectionTimeout);
        BluetoothGatt old = gatt;
        gatt = null; // Reject callbacks for this client before asking the platform to close it.
        linkReady = false;
        dndTx = dndRx = null;
        apexFour = false;
        dnd.unlinked();
        if (old != null) {
            try {
                old.close();
            } catch (RuntimeException e) {
                log("Closing GATT client failed: " + e.getClass().getSimpleName());
            }
        }
    }

    @SuppressLint("MissingPermission") // These callbacks apply only to an active, checked client.
    private final BluetoothGattCallback callback =
            new BluetoothGattCallback() {
                @Override
                public void onConnectionStateChange(
                        BluetoothGatt client, int result, int newState) {
                    worker.post(
                            () -> {
                                if (stopping || client != gatt) return;
                                log("GATT connection status=" + result + " state=" + newState);
                                if (result != BluetoothGatt.GATT_SUCCESS
                                        || newState == BluetoothProfile.STATE_DISCONNECTED) {
                                    restartLink("Watch disconnected");
                                    return;
                                }
                                if (newState != BluetoothProfile.STATE_CONNECTED || linkReady)
                                    return;
                                state(getString(R.string.watch_discovering));
                                try {
                                    if (!client.discoverServices())
                                        restartLink("Service discovery could not start");
                                } catch (RuntimeException e) {
                                    restartLink("Service discovery could not start");
                                }
                            });
                }

                @Override
                public void onServicesDiscovered(BluetoothGatt client, int result) {
                    worker.post(
                            () -> {
                                if (stopping || client != gatt || linkReady) return;
                                if (result != BluetoothGatt.GATT_SUCCESS) {
                                    restartLink("Service discovery failed: " + result);
                                    return;
                                }
                                int registered = 0;
                                try {
                                    for (BluetoothGattService service : client.getServices()) {
                                        log("SERVICE " + service.getUuid());
                                        for (BluetoothGattCharacteristic characteristic :
                                                service.getCharacteristics()) {
                                            int properties = characteristic.getProperties();
                                            log(
                                                    "CHAR "
                                                            + characteristic.getUuid()
                                                            + " handle="
                                                            + characteristic.getInstanceId()
                                                            + " properties="
                                                            + properties);
                                            if ((properties
                                                            & (BluetoothGattCharacteristic
                                                                            .PROPERTY_NOTIFY
                                                                    | BluetoothGattCharacteristic
                                                                            .PROPERTY_INDICATE))
                                                    != 0) {
                                                // Only this app's local callback. COROS enables the
                                                // remote CCCD.
                                                boolean ok =
                                                        client.setCharacteristicNotification(
                                                                characteristic, true);
                                                log(
                                                        "REGISTER "
                                                                + characteristic.getUuid()
                                                                + " result="
                                                                + ok);
                                                if (ok) registered++;
                                            }
                                        }
                                    }
                                } catch (RuntimeException e) {
                                    restartLink("Could not subscribe to watch notifications");
                                    return;
                                }
                                if (registered == 0) {
                                    restartLink("No watch notification channels found");
                                    return;
                                }
                                worker.removeCallbacks(connectionTimeout);
                                retryDelay.reset();
                                linkReady = true;
                                configureDnd(client);
                                state(getString(R.string.watch_connected));
                            });
                }

                @Override
                public void onCharacteristicChanged(
                        BluetoothGatt client,
                        BluetoothGattCharacteristic characteristic,
                        byte[] value) {
                    byte[] copy = value.clone();
                    String uuid = characteristic.getUuid().toString();
                    int handle = characteristic.getInstanceId();
                    worker.post(
                            () -> {
                                if (!stopping && linkReady && client == gatt) {
                                    if (dndRx != null && DND_RECEIVE.equals(characteristic.getUuid())
                                            && handle == dndRx.getInstanceId() && dnd.received(copy)) return;
                                    receive(uuid, handle, copy);
                                }
                            });
                }

                @Override
                @SuppressWarnings("deprecation")
                public void onCharacteristicChanged(
                        BluetoothGatt client, BluetoothGattCharacteristic characteristic) {
                    byte[] data = characteristic.getValue();
                    if (data != null) onCharacteristicChanged(client, characteristic, data);
                }
            };

    @SuppressLint("MissingPermission") // Local callback subscription only, on the checked link.
    private void configureDnd(BluetoothGatt client) {
        if (!apexFour) {
            dndStatus = "Requires a COROS APEX 4";
            return;
        }
        try {
            BluetoothGattService service = client.getService(DND_SERVICE);
            if (service != null) {
                BluetoothGattCharacteristic send = service.getCharacteristic(DND_SEND);
                BluetoothGattCharacteristic receive = service.getCharacteristic(DND_RECEIVE);
                if (send != null && receive != null
                        && (send.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                        && (receive.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0
                        && client.setCharacteristicNotification(receive, true)) {
                    dndTx = send;
                    dndRx = receive;
                    dnd.linked();
                    return;
                }
            }
        } catch (RuntimeException e) {
            log("DND control channel unavailable: " + e.getClass().getSimpleName());
        }
        dndStatus = "Watch DND control unavailable";
    }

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
            if (linkReady && !stopping) {
                state(getString(R.string.watch_connected));
            }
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
            log("Could not save recording: " + e.getMessage());
            if (linkReady && !stopping) state(getString(R.string.watch_capture_save_failed));
        }
    }

    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        stopping = true;
        running = false;
        status = "";
        if (adapterListenerRegistered) unregisterReceiver(adapterListener);
        if (dndListenerRegistered) unregisterReceiver(dndListener);
        worker.post(
                () -> {
                    worker.removeCallbacks(reconnect);
                    dnd.close();
                    closeGatt();
                    finishRecording("Stopped early");
                    decoder.shutdown();
                    worker.removeCallbacksAndMessages(null);
                    thread.quitSafely();
                    log("Capture service stopped");
                });
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
