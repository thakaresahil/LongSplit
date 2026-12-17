package com.longsplit;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/** The PDF tools' work: opening PDFs, copying pages, and drawing pages as pictures when a file can't be copied. */
final class PdfTools {
    private PdfTools() { }

    /** A message to show as it is (not an error). */
    static final class Note extends Exception {
        Note(String m) { super(m); }
    }

    /** Where results go. */
    interface Sink {
        void progress(String s);

        boolean stopped();

        /** Saves a finished PDF (written to a temporary file) as a result named name. */
        void pdf(File f, String name) throws Exception;

        /** Saves a picture as a result in Pictures/LongSplit/folder. */
        void image(Bitmap b, String name, boolean png, String folder) throws Exception;
    }

    /** An opened source PDF: read for copying when possible, else drawn with PdfRenderer. */
    static final class Src implements Closeable {
        File file;
        String name;
        PdfDoc doc;
        ParcelFileDescriptor pfd;
        PdfRenderer r;
        int pages;
        boolean fallback;
        long size;

        PdfRenderer renderer() throws IOException {
            if (r == null) {
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                r = new PdfRenderer(pfd);
            }
            return r;
        }

        @Override
        public void close() {
            try { if (doc != null) doc.close(); } catch (Exception ignored) { }
            try { if (r != null) r.close(); } catch (Exception ignored) { }
            try { if (pfd != null) pfd.close(); } catch (Exception ignored) { }
            if (file != null) file.delete();
        }
    }

    static String displayName(Context c, Uri u) {
        try (Cursor q = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) return q.getString(0);
        } catch (Exception ignored) { }
        String s = u.getLastPathSegment();
        return s == null ? "document.pdf" : s;
    }

    /** The name without ".pdf", safe for file names. */
    static String base(String name) {
        String b = name.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf") ? name.substring(0, name.length() - 4) : name;
        b = b.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return b.isEmpty() ? "document" : b.length() > 60 ? b.substring(0, 60) : b;
    }

    static File temp(Context c, String ext) {
        File dir = new File(c.getCacheDir(), "pdfwork");
        dir.mkdirs();
        return new File(dir, System.nanoTime() + ext);
    }

    /** Copies the PDF into the cache and opens it. Stops with a Note if it needs a password. */
    static Src open(Context c, Uri u) throws Exception {
        Src s = new Src();
        s.name = displayName(c, u);
        s.file = temp(c, ".pdf");
        try (InputStream in = c.getContentResolver().openInputStream(u); OutputStream out = new FileOutputStream(s.file)) {
            if (in == null) throw new IOException("Could not open " + s.name);
            byte[] b = new byte[1 << 16];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
        }
        s.size = s.file.length();
        try {
            s.doc = new PdfDoc(s.file);
            s.pages = s.doc.pageCount();
        } catch (PdfDoc.Locked e) {
            // Maybe only an owner password (no password to open): then it can still be drawn.
            try {
                s.pages = s.renderer().getPageCount();
                s.fallback = true;
            } catch (SecurityException se) {
                s.close();
                throw new Note("This PDF is password-protected: " + s.name);
            }
        } catch (Exception e) {
            try {
                s.pages = s.renderer().getPageCount();
                s.fallback = true;
            } catch (SecurityException se) {
                s.close();
                throw new Note("This PDF is password-protected: " + s.name);
            } catch (Exception e2) {
                s.close();
                throw new Note("Could not read this PDF: " + s.name);
            }
        }
        return s;
    }

    /** Page size in points {w, h} as shown (after the page's own rotation). */
    static float[] pageSize(Src s, int i) throws IOException {
        if (!s.fallback) {
            PdfDoc.Page p = s.doc.pages.get(i);
            double[] b = s.doc.box(p);
            float w = (float) (b[2] - b[0]), h = (float) (b[3] - b[1]);
            return p.rotate % 180 != 0 ? new float[]{h, w} : new float[]{w, h};
        }
        synchronized (s) {
            PdfRenderer.Page pg = s.renderer().openPage(i);
            float[] r = {pg.getWidth(), pg.getHeight()};
            pg.close();
            return r;
        }
    }

    /** Draws page i at dpi on white, turned by quarter × 90°. */
    static Bitmap render(Src s, int i, float dpi, int quarter) throws IOException {
        Bitmap b;
        synchronized (s) {
            PdfRenderer.Page pg = s.renderer().openPage(i);
            float k = dpi / 72f;
            int w = Math.max(1, Math.round(pg.getWidth() * k)), h = Math.max(1, Math.round(pg.getHeight() * k));
            // Keep a page within about 40 megapixels.
            double px = (double) w * h;
            if (px > 40e6) { double f = Math.sqrt(40e6 / px); w = (int) (w * f); h = (int) (h * f); }
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            pg.close();
        }
        if (quarter % 4 == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(90 * (quarter % 4));
        Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        if (r != b) b.recycle();
        return r;
    }

    /** A small picture of a page, about width pixels wide. */
    static Bitmap thumb(Src s, int i, int width) throws IOException {
        synchronized (s) {
            PdfRenderer.Page pg = s.renderer().openPage(i);
            int w = width, h = Math.max(1, Math.round(width * (float) pg.getHeight() / pg.getWidth()));
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            pg.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            pg.close();
            return b;
        }
    }

    static byte[] jpeg(Bitmap b, int q) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, q, o);
        return o.toByteArray();
    }

    /** Page numbers and a stamp. */
    static final class Marks {
        boolean numbers = true;
        int format, pos, start = 1;
        float size = 11;
        String stamp = "";
        int stampMode = 1;

        String label(int i, int n) {
            int k = start + i, last = start + n - 1;
            return format == 0 ? String.valueOf(k) : format == 1 ? k + " / " + last : "Page " + k + " of " + last;
        }
    }

    /**
     * Adds page i of s to out: copied as it is (turned by quarter × 90°, with marks drawn on top when given), or,
     * when the file can't be copied, drawn as a picture (about 200 dpi).
     */
    static void addPage(PdfOut out, PdfOut.Copier cp, Src s, int i, int quarter, Marks marks, int n) throws IOException {
        if (!s.fallback) {
            PdfDoc.Page p = s.doc.pages.get(i);
            String ov = null;
            if (marks != null) {
                int rot = ((p.rotate + 90 * quarter) % 360 + 360) % 360;
                ov = PdfOut.overlay(s.doc.box(p), rot, marks.numbers ? marks.label(i, n) : null, marks.pos, marks.size, marks.stamp, marks.stampMode);
            }
            cp.page(p, 90 * quarter, ov);
            return;
        }
        float[] pt = pageSize(s, i);
        if (quarter % 2 == 1) pt = new float[]{pt[1], pt[0]};
        Bitmap b = render(s, i, 200, quarter);
        if (marks != null) drawMarks(b, b.getWidth() / pt[0], marks, i, n);
        out.imagePage(jpeg(b, 85), b.getWidth(), b.getHeight(), true, false, 8, pt[0], pt[1], 0, 0, pt[0], pt[1]);
        b.recycle();
    }

    /** The same marks as PdfOut.overlay, drawn onto a page picture (k pixels per point). */
    static void drawMarks(Bitmap b, float k, Marks m, int i, int n) {
        Canvas c = new Canvas(b);
        float W = b.getWidth(), H = b.getHeight(), mg = Math.max(18, Math.min(W, H) / k * 0.045f) * k;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        if (m.numbers) {
            String t = m.label(i, n);
            p.setTextSize(m.size * k);
            p.setColor(0xFF262626);
            float tw = p.measureText(t);
            float x = m.pos == 0 ? (W - tw) / 2 : W - mg - tw, y = m.pos == 2 ? mg + m.size * k * 0.75f : H - mg;
            c.drawText(t, x, y, p);
        }
        if (m.stamp != null && !m.stamp.isEmpty()) {
            p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            if (m.stampMode == 1) {
                p.setColor(0x29BF1414);
                double diag = Math.hypot(W, H);
                p.setTextSize(100);
                float unit = p.measureText(m.stamp) / 100;
                float s = (float) Math.min(0.75 * diag / Math.max(unit, 0.001), Math.min(W, H) * 0.2);
                p.setTextSize(s);
                c.save();
                c.rotate((float) -Math.toDegrees(Math.atan2(H, W)), W / 2, H / 2);
                c.drawText(m.stamp, W / 2 - unit * s / 2, H / 2 + s * 0.35f, p);
                c.restore();
            } else {
                p.setColor(0xFF4D4D4D);
                p.setTextSize(Math.max(8, Math.min(W, H) / k * 0.02f) * k);
                float tw = p.measureText(m.stamp);
                c.drawText(m.stamp, (W - tw) / 2, mg * 0.8f + p.getTextSize(), p);
            }
        }
    }

    /** Parses "1-3, 5, 8-10" into page indexes (0-based, in the order written); bad parts are skipped. */
    static java.util.ArrayList<Integer> ranges(String text, int pages) {
        java.util.ArrayList<Integer> r = new java.util.ArrayList<>();
        if (text == null) return r;
        for (String part : text.split("[,;\\s]+")) {
            if (part.isEmpty()) continue;
            try {
                int dash = part.indexOf('-');
                int a = dash < 0 ? Integer.parseInt(part) : Integer.parseInt(part.substring(0, dash));
                int b = dash < 0 ? a : part.substring(dash + 1).isEmpty() ? pages : Integer.parseInt(part.substring(dash + 1));
                int step = a <= b ? 1 : -1;
                for (int k = a; ; k += step) {
                    if (k >= 1 && k <= pages) r.add(k - 1);
                    if (k == b) break;
                }
            } catch (NumberFormatException ignored) { }
        }
        return r;
    }

    /** "1-3, 5, 8-10" for a list of page indexes. */
    static String rangeText(List<Integer> pages) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < pages.size(); ) {
            int j = i;
            while (j + 1 < pages.size() && pages.get(j + 1) == pages.get(j) + 1) j++;
            if (b.length() > 0) b.append(", ");
            b.append(pages.get(i) + 1);
            if (j > i) b.append('-').append(pages.get(j) + 1);
            i = j + 1;
        }
        return b.toString();
    }

    static String mb(long bytes) {
        return bytes >= 1 << 20 ? String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
                : Math.max(1, bytes / 1024) + " KB";
    }
}
