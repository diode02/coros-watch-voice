package dev.watchvoice.groq;

import android.content.Context;
import android.util.AtomicFile;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Recorded watch audio only; credentials are kept in app-private storage. */
public final class GroqSpeech {
    public enum KeyState { MISSING, CONFIGURED, INVALID }

    private static File keyFile(Context context) {
        return new File(context.getFilesDir(), "groq-api-key");
    }

    static KeyState storedKeyState(String contents) {
        if (contents == null || contents.isBlank()) return KeyState.MISSING;
        return contents.trim().matches("gsk_[A-Za-z0-9_-]+")
                ? KeyState.CONFIGURED : KeyState.INVALID;
    }

    // Local configuration only: never return the credential or make a network request.
    public static synchronized KeyState keyState(Context context) {
        File file = keyFile(context);
        if (!file.isFile()) return KeyState.MISSING;
        try {
            return storedKeyState(readKeyText(file));
        } catch (IOException e) {
            return KeyState.INVALID;
        }
    }

    private static String readKeyText(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    static synchronized String key(Context c) throws IOException {
        File file = keyFile(c);
        if (!file.isFile()) throw new GroqHealth.Failure(GroqHealth.MISSING);
        final String value;
        try {
            value = readKeyText(file).trim();
        } catch (IOException e) {
            throw new GroqHealth.Failure(GroqHealth.INVALID);
        }
        KeyState state = storedKeyState(value);
        if (state == KeyState.MISSING) throw new GroqHealth.Failure(GroqHealth.MISSING);
        if (state == KeyState.INVALID) throw new GroqHealth.Failure(GroqHealth.INVALID);
        return value;
    }

    public static synchronized void saveKey(Context c, String key) throws IOException {
        if (storedKeyState(key) != KeyState.CONFIGURED) {
            throw new IOException("Enter a valid Groq API key");
        }
        AtomicFile file = new AtomicFile(keyFile(c));
        FileOutputStream out = file.startWrite();
        try {
            out.write(key.trim().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (IOException e) {
            file.failWrite(out);
            throw e;
        }
        GroqHealth.store(c, GroqHealth.NOT_CHECKED);
    }

    static synchronized void recordHealth(Context context, String requestKey, GroqHealth state) {
        try {
            // A response for a replaced key must not overwrite the new key's status.
            if (requestKey.equals(key(context))) GroqHealth.store(context, state);
        } catch (IOException ignored) {
            // The local key state is already visible in Settings.
        }
    }

    static byte[] monoWav(byte[] data) throws IOException {
        if (data.length < 44 || data.length > 20000000)
            throw new IOException("Unsupported recording size");
        ByteBuffer h = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int channels = h.getShort(22), rate = h.getInt(24), step = rate / 16000;
        if (h.getInt(0) != 0x46464952
                || h.getInt(8) != 0x45564157
                || h.getInt(36) != 0x61746164
                || h.getShort(20) != 1
                || h.getShort(34) != 16
                || channels < 1
                || channels > 2
                || rate % 16000 != 0
                || step < 1
                || step > 12) throw new IOException("Unsupported recording format");
        int bytes = h.getInt(40);
        if (bytes < 0 || bytes > data.length - 44) throw new IOException("Incomplete recording");
        int stride = step * channels * 2, frames = bytes / stride;
        byte[] result = new byte[44 + frames * 2];
        ByteBuffer o = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN);
        o.putInt(0x46464952)
                .putInt(result.length - 8)
                .putInt(0x45564157)
                .putInt(0x20746d66)
                .putInt(16)
                .putShort((short) 1)
                .putShort((short) 1)
                .putInt(16000)
                .putInt(32000)
                .putShort((short) 2)
                .putShort((short) 16)
                .putInt(0x61746164)
                .putInt(frames * 2);
        int channel = channels == 2 ? 1 : 0;
        for (int frame = 0; frame < frames; frame++) {
            int sum = 0;
            for (int s = 0; s < step; s++)
                sum += h.getShort(44 + frame * stride + (s * channels + channel) * 2);
            o.putShort((short) (sum / step));
        }
        return result;
    }

    private static void write(OutputStream out, String s) throws IOException {
        out.write(s.getBytes(StandardCharsets.UTF_8));
    }

    public static SpeechEngine.Result transcribe(Context c, File wav) throws Exception {
        String credential = key(c);
        byte[] audio = monoWav(Files.readAllBytes(wav.toPath()));
        String boundary = "WatchVoice" + java.util.UUID.randomUUID().toString();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        String[][] fields = {
            {"model", "whisper-large-v3"}, {"language", "en"}, {"temperature", "0"}
        };
        for (String[] field : fields)
            write(
                    body,
                    "--"
                            + boundary
                            + "\r\nContent-Disposition: form-data; name=\""
                            + field[0]
                            + "\"\r\n\r\n"
                            + field[1]
                            + "\r\n");
        write(
                body,
                "--"
                        + boundary
                        + "\r\n"
                        + "Content-Disposition: form-data; name=\"file\";"
                        + " filename=\"watch.wav\"\r\n"
                        + "Content-Type: audio/wav\r\n\r\n");
        body.write(audio);
        write(body, "\r\n--" + boundary + "--\r\n");
        HttpURLConnection conn =
                (HttpURLConnection)
                        new URL("https://api.groq.com/openai/v1/audio/transcriptions")
                                .openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Authorization", "Bearer " + credential);
        conn.setRequestProperty("User-Agent", "WatchVoice/0.6");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
        conn.setFixedLengthStreamingMode(body.size());
        try {
            try (OutputStream out = conn.getOutputStream()) {
                body.writeTo(out);
            }
            GroqHealth.requireOk(conn.getResponseCode());
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            try (InputStream input = conn.getInputStream()) {
                byte[] chunk = new byte[4096];
                int n;
                while ((n = input.read(chunk)) != -1) {
                    if (response.size() + n > 1000000)
                        throw new GroqHealth.Failure(GroqHealth.REQUEST_FAILED);
                    response.write(chunk, 0, n);
                }
            }
            JSONObject json =
                    new JSONObject(new String(response.toByteArray(), StandardCharsets.UTF_8));
            if (!json.has("text")) throw new GroqHealth.Failure(GroqHealth.REQUEST_FAILED);
            SpeechEngine.Result result = new SpeechEngine.Result(json.getString("text").trim(), Double.NaN);
            recordHealth(c, credential, GroqHealth.CONNECTED);
            return result;
        } catch (JSONException e) {
            throw GroqHealth.failed(c, credential, new GroqHealth.Failure(GroqHealth.REQUEST_FAILED));
        } catch (IOException e) {
            throw GroqHealth.failed(c, credential, e);
        } finally {
            conn.disconnect();
        }
    }
}
