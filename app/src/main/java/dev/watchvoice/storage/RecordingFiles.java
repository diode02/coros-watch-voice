package dev.watchvoice.storage;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/** Owns the file set for each finalized recording. Never touches active capture files. */
public final class RecordingFiles {
    public static final Object LOCK = new Object();
    private static final String[] COMPANIONS = {
        ".wav", ".wav.partial", ".json", ".speech.json", ".speech.json.partial"
    };

    public static File[] list(File directory) {
        File[] files = directory.listFiles(file -> file.isFile() && isRecording(file.getName()));
        if (files == null) return new File[0];
        Arrays.sort(files, (a, b) -> b.getName().compareTo(a.getName()));
        return files;
    }

    public static File directory(Context context) {
        File directory = new File(context.getFilesDir(), "recordings");
        if (!directory.exists()) directory.mkdirs();
        return directory;
    }

    static boolean isRecording(String name) {
        return name != null && name.matches("Note-[0-9-]+\\.ogg");
    }

    public static File sidecar(File ogg, String suffix) {
        String name = ogg.getName();
        return new File(ogg.getParentFile(), name.substring(0, name.length() - 4) + suffix);
    }

    public static final class Deletion {
        public int deleted;
        public final List<String> failed = new ArrayList<>();
    }

    public static Deletion delete(File directory, Collection<String> names) {
        Deletion result = new Deletion();
        synchronized (LOCK) {
            for (String name : names) {
                if (!isRecording(name)) {
                    result.failed.add(name);
                    continue;
                }
                File ogg = new File(directory, name);
                // Keep the list entry if any companion cannot be removed, so a retry is possible.
                boolean ok = true;
                for (String suffix : COMPANIONS) ok &= remove(sidecar(ogg, suffix));
                if (ok && remove(ogg)) result.deleted++;
                else result.failed.add(name);
            }
        }
        return result;
    }

    private static boolean remove(File file) {
        return !file.exists() || (file.isFile() && file.delete());
    }
}
