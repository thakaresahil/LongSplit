package com.longsplit;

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

/**
 * Lets a viewer app open a result that is not saved yet. Unsaved results are pending MediaStore
 * items, which only this app can read, so this provider hands out read-only access to them.
 * Not exported: a viewer can only open the one link it was granted.
 * Link shape: content://com.longsplit.files/view/<encoded MediaStore uri>/<file name>
 * It also shares the app itself: content://com.longsplit.files/apk/LongSplit-<version>.apk
 */
public class Files extends ContentProvider {
    static final String AUTH = "com.longsplit.files";

    static Uri wrap(Uri media, String name) {
        return new Uri.Builder().scheme("content").authority(AUTH).appendPath("view")
                .appendPath(media.toString()).appendPath(name).build();
    }

    /** Where the camera app writes a scan photo: content://com.longsplit.files/scan/<name>, in the app's cache. */
    static Uri scan(String name) {
        return new Uri.Builder().scheme("content").authority(AUTH).appendPath("scan").appendPath(name).build();
    }

    private File scanFile(Uri u) throws FileNotFoundException {
        List<String> p = u.getPathSegments();
        if (p.size() != 2 || !"scan".equals(p.get(0))) return null;
        String n = p.get(1);
        if (n.contains("/") || n.contains("..") || !n.matches("shot_\\d+\\.jpg")) throw new FileNotFoundException();
        File dir = new File(getContext().getCacheDir(), "scan");
        dir.mkdirs();
        return new File(dir, n);
    }

    static Uri apk(String name) {
        return new Uri.Builder().scheme("content").authority(AUTH).appendPath("apk").appendPath(name).build();
    }

    private static boolean isApk(Uri u) {
        List<String> p = u.getPathSegments();
        return p.size() == 2 && "apk".equals(p.get(0));
    }

    private static Uri media(Uri u) throws FileNotFoundException {
        List<String> p = u.getPathSegments();
        if (p.size() != 3 || !p.get(1).startsWith("content://media/")) throw new FileNotFoundException();
        return Uri.parse(p.get(1));
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public String getType(Uri u) {
        String n = u.getLastPathSegment();
        if (n == null) return null;
        if (isApk(u)) return "application/vnd.android.package-archive";
        if (u.getPathSegments().size() == 2 && "scan".equals(u.getPathSegments().get(0))) return "image/jpeg";
        return n.endsWith(".pdf") ? "application/pdf" : n.endsWith(".png") ? "image/png" : "image/jpeg";
    }

    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        // Scan photos: the camera app writes them (only with the write grant LongSplit gives it for that one photo).
        File scan = scanFile(u);
        if (scan != null) return ParcelFileDescriptor.open(scan, ParcelFileDescriptor.parseMode(mode)
                | ("r".equals(mode) ? 0 : ParcelFileDescriptor.MODE_CREATE));
        if (!"r".equals(mode)) throw new FileNotFoundException("Read only");
        if (isApk(u)) return ParcelFileDescriptor.open(new File(getContext().getApplicationInfo().sourceDir), ParcelFileDescriptor.MODE_READ_ONLY);
        return getContext().getContentResolver().openFileDescriptor(media(u), "r");
    }

    @Override
    public Cursor query(Uri u, String[] proj, String sel, String[] args, String sort) {
        String[] cols = {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols);
        long size = -1;
        try (ParcelFileDescriptor fd = openFile(u, "r")) { size = fd.getStatSize(); } catch (Exception ignored) { }
        c.addRow(new Object[]{u.getLastPathSegment(), size});
        return c;
    }

    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
