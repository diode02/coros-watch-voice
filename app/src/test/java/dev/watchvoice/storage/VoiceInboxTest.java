package dev.watchvoice.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class VoiceInboxTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void notesAreLocalAndOnlySuccessfulShoppingIsExcluded() throws Exception {
        File older = capture("Note-20261216-210000-001.ogg");
        File newer = capture("Note-20261216-220000-001.ogg");
        File offline = capture("Note-20261216-230000-001.ogg");
        File legacy = capture("Note-20261216-230010-001.ogg");
        File unrelated = temp.newFile("unrelated.ogg");
        speech(older, new JSONObject().put("text", "Idea: try the lake loop on Sábado."));
        speech(newer, new JSONObject().put("text", "Shopping: milk")
                .put(RecordingLinks.PERFORMED_ACTION, RecordingLinks.SHOPPING_ADD));
        var notes = new VoiceInbox().read(temp.getRoot(), Set.of(legacy.getName()));
        assertEquals(List.of(offline.getName(), older.getName()),
                notes.stream().map(VoiceInbox.Note::source).toList());
        assertTrue(notes.get(0).transcript().isEmpty());
        assertEquals(older, RecordingLinks.audioFor(temp.getRoot(), notes.get(1).source()));
        assertEquals(List.of(notes.get(1)), VoiceInbox.search(notes, "SABADO lake"));
        assertTrue(VoiceInbox.search(notes, "parking").isEmpty());
        assertTrue(unrelated.isFile());
    }

    @Test public void transcriptionUpdatesAndDeletingAudioRemovesTheNote() throws Exception {
        File audio = capture("Note-20261216-220000-001.ogg");
        VoiceInbox inbox = new VoiceInbox();
        assertEquals("", inbox.read(temp.getRoot(), Set.of()).get(0).transcript());
        speech(audio, new JSONObject().put("text", "Note: try the ridge trail")
                .put("error", "Could not check the voice action"));
        var note = inbox.read(temp.getRoot(), Set.of()).get(0);
        assertEquals("Note: try the ridge trail", note.transcript());
        assertEquals("Could not check the voice action", note.error());
        assertTrue(audio.delete());
        assertTrue(inbox.read(temp.getRoot(), Set.of()).isEmpty());
    }

    private File capture(String name) throws Exception { return temp.newFile(name); }

    private void speech(File audio, JSONObject content) throws Exception {
        Files.write(RecordingFiles.sidecar(audio, ".speech.json").toPath(),
                content.toString().getBytes(StandardCharsets.UTF_8));
    }
}
