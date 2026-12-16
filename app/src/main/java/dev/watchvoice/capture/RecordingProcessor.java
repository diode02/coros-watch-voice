package dev.watchvoice.capture;

import android.content.Context;

import dev.watchvoice.audio.WavDecoder;
import dev.watchvoice.groq.GroqActions;
import dev.watchvoice.groq.GroqHealth;
import dev.watchvoice.groq.SpeechEngine;
import dev.watchvoice.groq.VoiceAction;
import dev.watchvoice.storage.RecordingFiles;
import dev.watchvoice.storage.RecordingLinks;
import dev.watchvoice.storage.ShoppingStore;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/** Runs on the processing executor. Never holds the file lock during network calls. */
final class RecordingProcessor {
    private final Context context;
    private final Consumer<String> log;
    private final Consumer<String> onOutcome;

    RecordingProcessor(Context context, Consumer<String> log, Consumer<String> onOutcome) {
        this.context = context.getApplicationContext();
        this.log = log;
        this.onOutcome = onOutcome;
    }

    void process(File output, boolean usableForShopping) {
        File scratch = null;
        try {
            if (!output.isFile()) return;
            scratch = File.createTempFile("watch-decode-", ".wav", context.getCacheDir());
            long duration = WavDecoder.decode(output, scratch);
            File wav = RecordingFiles.sidecar(output, ".wav");
            synchronized (RecordingFiles.LOCK) {
                if (!output.isFile()) return;
                if (!scratch.renameTo(wav)) throw new IOException("Could not publish WAV");
            }
            log.accept("WAV_READY file=" + wav.getName() + " durationMs=" + duration);
            try {
                if (!output.isFile()) return;
                SpeechEngine.Result result = SpeechEngine.transcribe(context, wav);
                synchronized (RecordingFiles.LOCK) {
                    if (!output.isFile()) return;
                    SpeechEngine.lastTranscript = result.text;
                    SpeechEngine.lastAction =
                            result.text.isEmpty()
                                    ? "No speech recognized"
                                    : "Checking for a supported action…";
                    // Save the transcript before the second network call, even if Android stops the
                    // service.
                    saveSpeech(output, result, null, null, SpeechEngine.lastAction, null);
                }
                VoiceAction.Decision decision = null;
                String routeError = null;
                if (!result.text.isEmpty()) {
                    try {
                        decision = GroqActions.classify(context, result.text);
                    } catch (Exception e) {
                        routeError =
                                e instanceof GroqHealth.Failure failure
                                        ? failure.state.title()
                                        : "Could not check the voice action";
                        log.accept("Action classification failed: " + e.getClass().getSimpleName());
                    }
                }
                synchronized (RecordingFiles.LOCK) {
                    if (!output.isFile()) return;
                    String outcome;
                    String performedAction = null;
                    if (result.text.isEmpty()) outcome = "No speech recognized";
                    else if (routeError != null) outcome = routeError + "; transcript saved";
                    else if (!usableForShopping) outcome = "Interrupted recording; no action taken";
                    else if (decision == null || decision.action == VoiceAction.NONE)
                        outcome = "No supported action found";
                    else {
                        switch (decision.action) {
                            case SHOPPING_ADD:
                                try {
                                    List<String> added =
                                            ShoppingStore.addAll(
                                                    context, decision.items, output.getName());
                                    if (!added.isEmpty())
                                        performedAction = RecordingLinks.SHOPPING_ADD;
                                    outcome =
                                            added.isEmpty()
                                                    ? "Already on your shopping list"
                                                    : "Added: " + String.join(", ", added);
                                } catch (Exception e) {
                                    outcome = "Could not add shopping items; transcript saved";
                                    log.accept(
                                            "Shopping save failed: "
                                                    + e.getClass().getSimpleName());
                                }
                                break;
                            default:
                                outcome = "No supported action found";
                        }
                    }
                    SpeechEngine.lastAction = outcome;
                    saveSpeech(output, result, decision, performedAction, outcome, routeError);
                    onOutcome.accept(outcome);
                    log.accept(
                            "TRANSCRIPTION_READY file="
                                    + output.getName()
                                    + " routed="
                                    + (decision != null));
                }
            } catch (Exception e) {
                synchronized (RecordingFiles.LOCK) {
                    if (!output.isFile()) return;
                    String error = e instanceof GroqHealth.Failure failure
                            ? failure.state.title() : "Could not transcribe this recording";
                    SpeechEngine.lastTranscript = "";
                    SpeechEngine.lastAction = error + "; recording saved";
                    try {
                        // Do not replace a transcript already published before action routing.
                        if (!RecordingFiles.sidecar(output, ".speech.json").isFile()) {
                            saveSpeech(output, null, null, null, SpeechEngine.lastAction, error);
                        }
                    } catch (Exception saveError) {
                        log.accept("Could not save processing status");
                    }
                    onOutcome.accept(SpeechEngine.lastAction);
                    log.accept("ASR failed: " + e.getClass().getSimpleName());
                }
            }
        } catch (Exception e) {
            if (output.isFile())
                log.accept("WAV conversion failed; Ogg retained: " + e.getMessage());
        } finally {
            if (scratch != null) {
                scratch.delete();
                new File(scratch.getPath() + ".partial").delete();
            }
        }
    }

    private static void saveSpeech(
            File output,
            SpeechEngine.Result result,
            VoiceAction.Decision decision,
            String performedAction,
            String outcome,
            String error)
            throws Exception {
        JSONObject speech =
                new JSONObject()
                        .put("text", result == null ? "" : result.text)
                        .put(
                                "confidence",
                                result == null || Double.isNaN(result.confidence)
                                        ? JSONObject.NULL
                                        : result.confidence)
                        .put("decision", decision == null ? JSONObject.NULL : decision.action.id)
                        .put(
                                RecordingLinks.PERFORMED_ACTION,
                                performedAction == null ? JSONObject.NULL : performedAction)
                        .put("action", outcome)
                        .put("error", error == null ? JSONObject.NULL : error);
        File transcript = RecordingFiles.sidecar(output, ".speech.json");
        File temporary = RecordingFiles.sidecar(output, ".speech.json.partial");
        try {
            try (FileOutputStream file = new FileOutputStream(temporary)) {
                file.write(speech.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            if (!temporary.renameTo(transcript)) throw new IOException("Could not save transcript");
        } finally {
            temporary.delete();
        }
    }
}
