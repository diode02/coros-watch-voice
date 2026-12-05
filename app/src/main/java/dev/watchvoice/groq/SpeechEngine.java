package dev.watchvoice.groq;

import android.content.Context;

import java.io.File;

/** Uses Groq Whisper with recorded watch audio. */
public final class SpeechEngine {
    public static volatile String status = "Checking Groq Whisper…";
    public static volatile String lastTranscript = "";
    public static volatile String lastAction = "Say: Shopping, add oat milk";

    public static final class Result {
        public final String text;
        public final double confidence;

        Result(String text, double confidence) {
            this.text = text;
            this.confidence = confidence;
        }
    }

    public static void prepare(Context c) throws Exception {
        GroqSpeech.key(c);
        status = "Groq Whisper ready · internet required";
    }

    public static synchronized Result transcribe(Context c, File wav) throws Exception {
        prepare(c);
        status = "Recognizing your note…";
        try {
            return GroqSpeech.transcribe(c, wav);
        } finally {
            status = "Groq Whisper ready · internet required";
        }
    }
}
