package dev.watchvoice.groq;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public final class GroqActions {
    static final String MODEL = "openai/gpt-oss-20b";
    static final String ENDPOINT = "https://api.groq.com/openai/v1/chat/completions";

    static JSONObject request(String transcript) throws JSONException {
        return new JSONObject()
                .put("model", MODEL)
                .put("reasoning_effort", "low")
                .put("max_completion_tokens", 1024)
                .put(
                        "messages",
                        new JSONArray()
                                .put(
                                        new JSONObject()
                                                .put("role", "system")
                                                .put("content", VoiceAction.instructions()))
                                .put(
                                        new JSONObject()
                                                .put("role", "user")
                                                .put(
                                                        "content",
                                                        new JSONObject()
                                                                .put("transcript", transcript)
                                                                .toString())))
                .put(
                        "response_format",
                        new JSONObject()
                                .put("type", "json_schema")
                                .put(
                                        "json_schema",
                                        new JSONObject()
                                                .put("name", "watch_voice_action")
                                                .put("strict", true)
                                                .put("schema", VoiceAction.responseSchema())));
    }

    static VoiceAction.Decision response(String body) throws JSONException {
        JSONArray choices = new JSONObject(body).getJSONArray("choices");
        if (choices.length() != 1) throw new JSONException("Expected one decision");
        JSONObject choice = choices.getJSONObject(0);
        if (!"stop".equals(choice.optString("finish_reason")))
            throw new JSONException("Incomplete decision");
        JSONObject message = choice.getJSONObject("message");
        if (!message.isNull("refusal")) throw new JSONException("Model returned no decision");
        Object content = message.get("content");
        if (!(content instanceof String)) throw new JSONException("Decision is not text");
        return VoiceAction.parse((String) content);
    }

    public static VoiceAction.Decision classify(Context context, String transcript)
            throws Exception {
        byte[] body = request(transcript).toString().getBytes(StandardCharsets.UTF_8);
        String key = GroqSpeech.key(context);
        HttpURLConnection conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(12000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(body.length);
        conn.setRequestProperty("Authorization", "Bearer " + key);
        conn.setRequestProperty("Content-Type", "application/json");
        try {
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body);
            }
            int code = conn.getResponseCode();
            if (code != 200)
                throw new IOException(
                        code == 429
                                ? "Groq action limit reached"
                                : code == 401 || code == 403
                                        ? "Groq action access denied"
                                        : "Groq action request failed (HTTP " + code + ")");
            try (InputStream in = conn.getInputStream();
                    ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > 1000000)
                        throw new IOException("Unexpected action response size");
                    out.write(buffer, 0, n);
                }
                return response(new String(out.toByteArray(), StandardCharsets.UTF_8));
            }
        } finally {
            conn.disconnect();
        }
    }
}
