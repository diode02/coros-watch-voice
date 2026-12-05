package dev.watchvoice.storage;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

public final class RecordingFilesTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void make(Path directory, String prefix, String... suffixes) throws Exception {
        for (String suffix : suffixes)
            Files.write(directory.resolve(prefix + suffix), new byte[] {1, 2});
    }

    @Test
    public void verifiesExpectedBehavior() throws Exception {
        Path root = Files.createTempDirectory("watch-voice-recordings-");
        try {
            Path notes = Files.createDirectory(root.resolve("recordings"));
            String first = "Note-20261204-120000-000", last = "Note-20261205-120000-000";
            make(
                    notes,
                    first,
                    ".ogg",
                    ".wav",
                    ".wav.partial",
                    ".json",
                    ".speech.json",
                    ".speech.json.partial");
            make(notes, last, ".ogg", ".wav", ".json");
            make(notes, "Note-20261205-120001-000", ".ogg.partial");
            make(notes, "unrelated", ".ogg");
            make(root, "Note-20261204-000000-000", ".ogg");
            make(root, "shopping", ".json");
            File dir = notes.toFile();
            check(RecordingFiles.list(dir)[0].getName().equals(last + ".ogg"), "Newest first");
            check(RecordingFiles.list(dir).length == 2, "Only finalized Watch Voice entries");
            RecordingFiles.Deletion one =
                    RecordingFiles.delete(dir, Collections.singletonList(first + ".ogg"));
            check(one.deleted == 1 && one.failed.isEmpty(), "Single recording deleted");
            check(
                    Files.list(notes).noneMatch(p -> p.getFileName().toString().startsWith(first)),
                    "All companion files removed");
            check(Files.exists(notes.resolve(last + ".wav")), "Unselected recording kept");
            RecordingFiles.Deletion invalid =
                    RecordingFiles.delete(
                            dir, Arrays.asList("../Note-20261204-000000-000.ogg", "unrelated.ogg"));
            check(
                    invalid.deleted == 0 && invalid.failed.size() == 2,
                    "Out-of-scope targets rejected");
            Path obstruction = Files.createDirectory(notes.resolve(last + ".speech.json"));
            RecordingFiles.Deletion failed =
                    RecordingFiles.delete(dir, Collections.singletonList(last + ".ogg"));
            check(failed.deleted == 0 && failed.failed.size() == 1, "Partial failure reported");
            check(Files.exists(notes.resolve(last + ".ogg")), "Failed entry can be retried");
            Files.delete(obstruction);
            make(notes, first, ".ogg", ".json");
            RecordingFiles.Deletion all =
                    RecordingFiles.delete(
                            dir,
                            Arrays.stream(RecordingFiles.list(dir))
                                    .map(File::getName)
                                    .collect(Collectors.toList()));
            check(
                    all.deleted == 2
                            && all.failed.isEmpty()
                            && RecordingFiles.list(dir).length == 0,
                    "Select all removes all saved entries");
            check(
                    Files.exists(notes.resolve("Note-20261205-120001-000.ogg.partial")),
                    "Active capture kept");
            check(Files.exists(notes.resolve("unrelated.ogg")), "Unrelated file kept");
            check(Files.exists(root.resolve("Note-20261204-000000-000.ogg")), "Outside file kept");
            check(Files.exists(root.resolve("shopping.json")), "Shopping data untouched");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
                for (Path p :
                        paths.sorted(java.util.Comparator.reverseOrder())
                                .collect(Collectors.toList())) Files.deleteIfExists(p);
            }
        }
    }
}
