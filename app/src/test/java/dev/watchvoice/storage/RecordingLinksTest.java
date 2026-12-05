package dev.watchvoice.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Set;

public final class RecordingLinksTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test
    public void forecastsAndDuplicateDecisionsDoNotClaimExecution() throws Exception {
        JSONObject duplicate =
                new JSONObject()
                        .put("decision", "shopping.add")
                        .put("action", "Already on your shopping list")
                        .put("performedAction", JSONObject.NULL);
        assertEquals(
                RecordingLinks.ActionStatus.NONE, RecordingLinks.actionStatus(duplicate, false));
        assertEquals(
                RecordingLinks.ActionStatus.NONE,
                RecordingLinks.actionStatus(
                        new JSONObject().put("decision", "shopping.add"), false));
        assertEquals(
                RecordingLinks.ActionStatus.NOT_CONFIRMED,
                RecordingLinks.actionStatus(
                        new JSONObject().put("action", "Checking for a supported action…"), false));
    }

    @Test
    public void recognizesNewAndLegacySuccessEvenAfterItemsAreCleared() throws Exception {
        assertEquals(
                RecordingLinks.ActionStatus.SHOPPING_ADDED,
                RecordingLinks.actionStatus(
                        new JSONObject().put("performedAction", "shopping.add"), false));
        assertEquals(
                RecordingLinks.ActionStatus.SHOPPING_ADDED,
                RecordingLinks.actionStatus(
                        new JSONObject().put("action", "Added: oat milk"), false));
        assertEquals(
                RecordingLinks.ActionStatus.SHOPPING_ADDED,
                RecordingLinks.actionStatus(new JSONObject(), true));
    }

    @Test
    public void legacyRemindersDoNotProduceAnActionLink() throws Exception {
        JSONObject oldReminder =
                new JSONObject()
                        .put("performedAction", "reminder.create")
                        .put("action", "Reminder set: stretch");
        assertEquals(RecordingLinks.ActionStatus.NONE, RecordingLinks.actionStatus(oldReminder, false));
        assertEquals(
                RecordingLinks.ActionStatus.SHOPPING_ADDED,
                RecordingLinks.actionStatus(oldReminder, true));
    }

    @Test
    public void onlyValidSourcesCanResolveAudio() throws Exception {
        String source = "Note-20261205-123456-000.ogg";
        File folder = temp.newFolder();
        File wav = new File(folder, "Note-20261205-123456-000.wav");
        java.nio.file.Files.createFile(wav.toPath());
        assertNull(RecordingLinks.audioFor(folder, source));
        File ogg = new File(folder, source);
        java.nio.file.Files.createFile(ogg.toPath());
        assertEquals(wav, RecordingLinks.audioFor(folder, source));
        java.nio.file.Files.delete(wav.toPath());
        assertEquals(ogg, RecordingLinks.audioFor(folder, source));
        assertNull(RecordingLinks.audioFor(folder, "../" + source));
        assertEquals(
                Set.of(source),
                RecordingLinks.shoppingSources(
                        new JSONArray()
                                .put(new JSONObject().put("source", source))
                                .put(new JSONObject().put("source", "../" + source))
                                .put(new JSONObject().put("source", ""))));
    }
}
