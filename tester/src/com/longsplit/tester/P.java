package com.longsplit.tester;
import android.content.*; import android.database.*; import android.net.Uri; import android.os.ParcelFileDescriptor; import android.provider.OpenableColumns; import java.io.*;
public class P extends ContentProvider {
    public boolean onCreate() { return true; }
    File f(Uri u) { File x = new File(new File(getContext().getExternalFilesDir(null), "img"), u.getLastPathSegment()); return x.exists() ? x : new File(new File(getContext().getFilesDir(), "img"), u.getLastPathSegment()); }
    public String getType(Uri u) { String n = u.getLastPathSegment(); return n.endsWith(".pdf") ? "application/pdf" : n.endsWith(".jpg") ? "image/jpeg" : "image/png"; }
    public ParcelFileDescriptor openFile(Uri u, String m) throws FileNotFoundException { return ParcelFileDescriptor.open(f(u), ParcelFileDescriptor.MODE_READ_ONLY); }
    public Cursor query(Uri u, String[] p, String s, String[] a, String o) { MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}); c.addRow(new Object[]{u.getLastPathSegment(), f(u).length()}); return c; }
    public Uri insert(Uri u, ContentValues v) { return null; }
    public int delete(Uri u, String s, String[] a) { return 0; }
    public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
