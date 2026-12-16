package dev.watchvoice.storage;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** A read-only view over finalized recordings. Notes never duplicate audio or transcripts. */
public final class VoiceInbox {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern WORDS = Pattern.compile("\\s+");
    private static final long MAX_SIDECAR_BYTES = 1_100_000L;

    public record Note(String source, long recordedAt, String transcript, String error) {}

    private record Stamp(long modified, long length) {}
    private record CachedSpeech(Stamp stamp, JSONObject speech) {}

    // One instance per inbox reader, reused by its single background thread.
    private final Map<String, CachedSpeech> cache = new HashMap<>();

    public List<Note> read(File directory, Set<String> shoppingSources) {
        List<Note> inbox = new ArrayList<>();
        Set<String> present = new HashSet<>();
        for (File ogg : RecordingFiles.list(directory)) {
            String name = ogg.getName();
            present.add(name);
            if (shoppingSources.contains(name)) continue;
            JSONObject speech = speechFor(ogg);
            if (RecordingLinks.actionStatus(speech, false)
                    == RecordingLinks.ActionStatus.SHOPPING_ADDED) continue;
            if (!ogg.isFile()) continue;
            inbox.add(new Note(name, ogg.lastModified(), value(speech, "text"), value(speech, "error")));
        }
        cache.keySet().retainAll(present);
        return List.copyOf(inbox);
    }

    private JSONObject speechFor(File ogg) {
        File sidecar = RecordingFiles.sidecar(ogg, ".speech.json");
        Stamp stamp = new Stamp(sidecar.lastModified(), sidecar.length());
        CachedSpeech previous = cache.get(ogg.getName());
        if (previous != null && previous.stamp().equals(stamp)) return previous.speech();
        JSONObject speech = new JSONObject();
        if (stamp.length() > 0 && stamp.length() <= MAX_SIDECAR_BYTES) {
            try {
                speech = new JSONObject(new String(Files.readAllBytes(sidecar.toPath()), StandardCharsets.UTF_8));
            } catch (IOException | org.json.JSONException ignored) {
                // Older, deleted, or malformed sidecars do not hide the audio.
            }
        }
        cache.put(ogg.getName(), new CachedSpeech(stamp, speech));
        return speech;
    }

    private static String value(JSONObject speech, String key) {
        return speech.isNull(key) ? "" : speech.optString(key, "").trim();
    }

    public static List<Note> search(List<Note> notes, String query) {
        String normal = fold(query).trim();
        if (normal.isEmpty()) return notes;
        String[] words = WORDS.split(normal);
        List<Note> matches = new ArrayList<>();
        for (Note note : notes) {
            String content = fold(note.transcript());
            boolean all = true;
            for (String word : words) {
                if (!content.contains(word)) { all = false; break; }
            }
            if (all) matches.add(note);
        }
        return List.copyOf(matches);
    }

    private static String fold(String value) {
        return MARKS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD))
                .replaceAll("").toLowerCase(Locale.ROOT);
    }
}
