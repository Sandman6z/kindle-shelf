package app.paperwhite.send;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

public final class BookProvider extends ContentProvider {
    static final String AUTHORITY = "app.paperwhite.send.book";

    @Override public boolean onCreate() { return true; }

    static Uri uri(File book) {
        return new Uri.Builder().scheme("content").authority(AUTHORITY)
            .appendPath(book.getParentFile().getName()).appendPath(book.getName()).build();
    }

    static String mime(File book) {
        return book.getName().endsWith(".pdf") ? "application/pdf" : "application/epub+zip";
    }

    private File book(Uri uri) {
        List<String> path = uri.getPathSegments();
        if (path.size() != 2 || !path.get(0).matches("[a-f0-9-]{36}")) {
            throw new IllegalArgumentException("Invalid book URI");
        }
        String name = path.get(1);
        if (name.contains("/") || name.contains("\\") ||
            !(name.endsWith(".epub") || name.endsWith(".pdf"))) {
            throw new IllegalArgumentException("Invalid book name");
        }
        return new File(new File(new File(getContext().getCacheDir(), "books"), path.get(0)), name);
    }

    @Override public String getType(Uri uri) { return mime(book(uri)); }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read only");
        return ParcelFileDescriptor.open(book(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] args, String sort) {
        File book = book(uri);
        String[] columns = projection == null
            ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(book.getName());
            else if (OpenableColumns.SIZE.equals(column)) row.add(book.length());
            else row.add(null);
        }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
        throw new UnsupportedOperationException();
    }
    @Override public int delete(Uri uri, String where, String[] args) {
        throw new UnsupportedOperationException();
    }
}
