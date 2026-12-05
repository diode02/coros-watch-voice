package dev.watchvoice.storage;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Read-only URI sharing for saved audio; caller needs an explicit URI grant. */
public final class AudioProvider extends ContentProvider {
    public boolean onCreate() {
        return true;
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (uri.getPathSegments().size() != 1
                || name == null
                || !name.matches("Note-[0-9-]+\\.(wav|ogg)")) throw new FileNotFoundException();
        File file = new File(RecordingFiles.directory(getContext()), name);
        if (!file.isFile()) throw new FileNotFoundException();
        return file;
    }

    public String getType(Uri uri) {
        return uri.toString().endsWith(".wav") ? "audio/wav" : "audio/ogg";
    }

    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read only");
        return ParcelFileDescriptor.open(resolve(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    public Cursor query(
            Uri uri, String[] projection, String selection, String[] args, String order) {
        try {
            File f = resolve(uri);
            MatrixCursor c =
                    new MatrixCursor(
                            new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[] {f.getName(), f.length()});
            return c;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    public Uri insert(Uri u, ContentValues v) {
        throw new UnsupportedOperationException();
    }

    public int update(Uri u, ContentValues v, String s, String[] a) {
        throw new UnsupportedOperationException();
    }

    public int delete(Uri u, String s, String[] a) {
        throw new UnsupportedOperationException();
    }
}
