package com.example.filetool;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import android.webkit.MimeTypeMap;

/** Hands files to other apps (install, open with, share). Not exported: only URIs we grant are readable. */
public class Files_ extends ContentProvider {
    static final String AUTH = "com.example.filetool.files";

    static Uri uri(File f) {
        return new Uri.Builder().scheme("content").authority(AUTH).path(f.getAbsolutePath()).build();
    }

    public boolean onCreate() { return true; }

    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        File f = new File(u.getPath());
        if (!f.isFile()) throw new FileNotFoundException(u.getPath());
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
        File f = new File(u.getPath());
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        if (f.exists()) c.addRow(new Object[]{f.getName(), f.length()});
        return c;
    }

    public String getType(Uri u) { return mime(new File(u.getPath())); }

    static String mime(File f) {
        String n = f.getName(), e = n.contains(".") ? n.substring(n.lastIndexOf('.') + 1).toLowerCase() : "";
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(e);
        return m == null ? "*/*" : m;
    }

    public Uri insert(Uri u, ContentValues v) { return null; }
    public int delete(Uri u, String s, String[] a) { return 0; }
    public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
