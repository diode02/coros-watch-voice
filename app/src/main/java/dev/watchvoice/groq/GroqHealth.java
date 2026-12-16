package dev.watchvoice.groq;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;

/** User-facing health for the saved key; no credentials or HTTP response bodies are stored here. */
public enum GroqHealth {
    MISSING("API key missing", "Create a Groq API key and add it here. You can still record without one."),
    INVALID("Key needs attention", "The saved key could not be read or is not in the expected format."),
    NOT_CHECKED("Key saved, not checked", "Check whether Groq can be reached and accepts the saved key."),
    CONNECTED("Connected to Groq", "Groq accepted the key on the last request."),
    REJECTED("Groq rejected the API key", "Replace the key with an active one from the Groq Console."),
    FORBIDDEN("Groq access denied", "Check your Groq account and API key permissions."),
    UNREACHABLE("Can’t reach Groq", "Check your internet connection, then try again."),
    RATE_LIMITED("Groq rate limit reached", "Wait a bit, then try again."),
    UNAVAILABLE("Groq is temporarily unavailable", "Try again later. You can still save recordings."),
    REQUEST_FAILED("Groq request failed", "Try again or check your Groq account settings.");

    public static final String KEYS_URL = "https://console.groq.com/keys";
    private static final String RESULT = "last_result";
    private final String title;
    private final String detail;

    GroqHealth(String title, String detail) {
        this.title = title;
        this.detail = detail;
    }

    public String title() { return title; }
    public String detail() { return detail; }

    public boolean showWarning() { return this != CONNECTED && this != NOT_CHECKED; }

    public static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("groq_health", Context.MODE_PRIVATE);
    }

    public static GroqHealth current(Context context) {
        return switch (GroqSpeech.keyState(context)) {
            case MISSING -> MISSING;
            case INVALID -> INVALID;
            case CONFIGURED -> {
                String saved = preferences(context).getString(RESULT, NOT_CHECKED.name());
                GroqHealth state;
                try {
                    state = valueOf(saved);
                } catch (IllegalArgumentException e) {
                    state = NOT_CHECKED;
                }
                yield state;
            }
        };
    }

    static void store(Context context, GroqHealth state) {
        preferences(context).edit().putString(RESULT, state.name()).apply();
    }

    static GroqHealth forHttpStatus(int status) {
        if (status >= 200 && status < 300) return CONNECTED;
        if (status == 401) return REJECTED;
        if (status == 403) return FORBIDDEN;
        if (status == 408) return UNREACHABLE;
        if (status == 429) return RATE_LIMITED;
        if (status >= 500 && status < 600) return UNAVAILABLE;
        return REQUEST_FAILED;
    }

    public static final class Failure extends IOException {
        public final GroqHealth state;

        Failure(GroqHealth state) {
            super(state.title());
            this.state = state;
        }
    }

    static void requireOk(int status) throws Failure {
        GroqHealth state = forHttpStatus(status);
        if (state != CONNECTED) throw new Failure(state);
    }

    static Failure failed(Context context, String requestKey, IOException error) {
        Failure failure = error instanceof Failure existing ? existing : new Failure(UNREACHABLE);
        GroqSpeech.recordHealth(context, requestKey, failure.state);
        return failure;
    }

    /** Opens the official authenticated models endpoint; sends no audio or transcript. */
    public static void checkConnection(Context context) {
        String key;
        try {
            key = GroqSpeech.key(context);
        } catch (IOException ignored) {
            return; // Local key state already explains why a check is unavailable.
        }
        HttpURLConnection conn = null;
        GroqHealth state;
        try {
            conn = (HttpURLConnection) new URL("https://api.groq.com/openai/v1/models")
                    .openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(8_000);
            conn.setReadTimeout(10_000);
            conn.setRequestProperty("Authorization", "Bearer " + key);
            state = forHttpStatus(conn.getResponseCode());
        } catch (IOException ignored) {
            state = UNREACHABLE;
        } finally {
            if (conn != null) conn.disconnect();
        }
        GroqSpeech.recordHealth(context, key, state);
    }
}
