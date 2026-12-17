package com.longsplit;

import android.graphics.Bitmap;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * A small PDF writer: one image per page, JPEG pages kept as JPEG (DCTDecode) and lossless pages
 * deflated. Pages are streamed out one at a time, so memory stays at one page even for 50 images.
 * Each page is 595 pt wide (A4 width) with the image's shape.
 */
final class Pdf implements AutoCloseable {
    private final OutputStream os;
    private long pos;
    private final ArrayList<Long> offs = new ArrayList<>();
    private final ArrayList<Integer> pages = new ArrayList<>();
    private boolean closed;

    Pdf(OutputStream o) throws IOException {
        if (o == null) throw new IOException("Could not open the PDF file");
        os = new BufferedOutputStream(o, 1 << 16);
        w("%PDF-1.4\n");
        raw(new byte[]{'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});
        offs.add(0L); // 1: catalog, written at the end
        offs.add(0L); // 2: page tree, written at the end
    }

    private void w(String s) throws IOException { raw(s.getBytes(StandardCharsets.US_ASCII)); }

    private void raw(byte[] b) throws IOException { os.write(b); pos += b.length; }

    private int obj() throws IOException { offs.add(pos); int n = offs.size(); w(n + " 0 obj\n"); return n; }

    private void objAt(int n) throws IOException { offs.set(n - 1, pos); w(n + " 0 obj\n"); }

    void addPage(Bitmap b, boolean flate, int q) throws IOException {
        int w = b.getWidth(), h = b.getHeight();
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        if (flate) {
            Deflater d = new Deflater(6);
            try (DeflaterOutputStream z = new DeflaterOutputStream(data, d, 1 << 16)) {
                int[] row = new int[w];
                byte[] rgb = new byte[w * 3];
                for (int y = 0; y < h; y++) {
                    b.getPixels(row, 0, w, 0, y, w, 1);
                    for (int x = 0, k = 0; x < w; x++) {
                        int c = row[x];
                        rgb[k++] = (byte) (c >> 16);
                        rgb[k++] = (byte) (c >> 8);
                        rgb[k++] = (byte) c;
                    }
                    z.write(rgb);
                }
            }
            d.end();
        } else {
            b.compress(Bitmap.CompressFormat.JPEG, q, data);
        }
        int img = obj();
        w("<< /Type /XObject /Subtype /Image /Width " + w + " /Height " + h
                + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /" + (flate ? "FlateDecode" : "DCTDecode")
                + " /Length " + data.size() + " >>\nstream\n");
        data.writeTo(os);
        pos += data.size();
        w("\nendstream\nendobj\n");
        String pw = "595", ph = String.format(Locale.US, "%.2f", 595.0 * h / w);
        String cs = "q " + pw + " 0 0 " + ph + " 0 0 cm /Im0 Do Q\n";
        int con = obj();
        w("<< /Length " + cs.length() + " >>\nstream\n" + cs + "endstream\nendobj\n");
        int pg = obj();
        w("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + pw + " " + ph + "] /Resources << /XObject << /Im0 "
                + img + " 0 R >> >> /Contents " + con + " 0 R >>\nendobj\n");
        pages.add(pg);
    }

    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            objAt(1);
            w("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
            objAt(2);
            StringBuilder kids = new StringBuilder();
            for (int p : pages) kids.append(p).append(" 0 R ");
            w("<< /Type /Pages /Kids [" + kids + "] /Count " + pages.size() + " >>\nendobj\n");
            long xref = pos;
            StringBuilder x = new StringBuilder("xref\n0 " + (offs.size() + 1) + "\n0000000000 65535 f \n");
            for (long o : offs) x.append(String.format(Locale.US, "%010d 00000 n \n", o));
            x.append("trailer\n<< /Size ").append(offs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
            w(x.toString());
        } finally {
            os.close();
        }
    }
}
