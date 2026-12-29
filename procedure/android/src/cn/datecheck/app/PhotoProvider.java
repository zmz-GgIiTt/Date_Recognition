package cn.datecheck.app;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Only expose the single temporary camera file through an explicit URI grant. */
public final class PhotoProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://cn.datecheck.app.capture/bottle.jpg");
    static File file(Context c) { return new File(c.getCacheDir(), "bottle.jpg"); }
    public boolean onCreate() { return true; }
    public String getType(Uri uri) { return URI.equals(uri) ? "image/jpeg" : null; }

    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!URI.equals(uri)) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.parseMode(mode));
    }
    public Cursor query(Uri uri, String[] columns, String s, String[] args, String sort) {
        if (!URI.equals(uri)) return null;
        File f = file(getContext());
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String key : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(key)) row.add(f.getName());
            else if (OpenableColumns.SIZE.equals(key)) row.add(f.length());
            else row.add(null);
        }
        return cursor;
    }
    public int delete(Uri uri, String s, String[] a) { return 0; }
    public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
    public Uri insert(Uri uri, ContentValues v) { throw new UnsupportedOperationException(); }
}
