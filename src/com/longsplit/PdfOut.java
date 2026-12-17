package com.longsplit;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Writes a new PDF, one page at a time: pages copied from other PDFs as they are (their text, fonts and
 * images untouched, each shared object written once), and pages made of a single picture.
 * Plain Java (no Android classes).
 */
final class PdfOut implements AutoCloseable {
    private final OutputStream os;
    private long pos;
    private final ArrayList<Long> offs = new ArrayList<>();
    private final ArrayList<Integer> kids = new ArrayList<>();
    private int font = -1, bold = -1, gs = -1;
    private boolean closed;

    PdfOut(OutputStream o) throws IOException {
        if (o == null) throw new IOException("Could not open the PDF file");
        os = new BufferedOutputStream(o, 1 << 16);
        raw("%PDF-1.7\n%âãÏÓ\n".getBytes(StandardCharsets.ISO_8859_1));
        offs.add(0L); // 1: catalog
        offs.add(0L); // 2: page tree
    }

    int pages() { return kids.size(); }

    private void raw(byte[] b) throws IOException { os.write(b); pos += b.length; }

    private void w(String s) throws IOException { raw(s.getBytes(StandardCharsets.ISO_8859_1)); }

    int next() { offs.add(-1L); return offs.size(); }

    void put(int num, Object o) throws IOException {
        offs.set(num - 1, pos);
        StringBuilder b = new StringBuilder();
        b.append(num).append(" 0 obj\n");
        ser(b, o);
        b.append("\nendobj\n");
        w(b.toString());
    }

    void putStream(int num, Map<String, Object> dict, byte[] data) throws IOException {
        offs.set(num - 1, pos);
        LinkedHashMap<String, Object> d = new LinkedHashMap<>(dict);
        d.put("Length", (long) data.length);
        StringBuilder b = new StringBuilder();
        b.append(num).append(" 0 obj\n");
        ser(b, d);
        b.append("\nstream\n");
        w(b.toString());
        raw(data);
        w("\nendstream\nendobj\n");
    }

    // ===================== Writing values =====================
    static void ser(StringBuilder b, Object o) {
        if (o == null || o == PdfDoc.NULL) b.append("null");
        else if (o instanceof Long || o instanceof Integer) b.append(o);
        else if (o instanceof Double || o instanceof Float) b.append(num(((Number) o).doubleValue()));
        else if (o instanceof Boolean) b.append(o);
        else if (o instanceof PdfDoc.Name) name(b, ((PdfDoc.Name) o).n);
        else if (o instanceof PdfDoc.Ref) b.append(((PdfDoc.Ref) o).num).append(" 0 R");
        else if (o instanceof PdfDoc.Str) {
            b.append('<');
            for (byte x : ((PdfDoc.Str) o).b) b.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
            b.append('>');
        } else if (o instanceof List) {
            b.append('[');
            boolean first = true;
            for (Object v : (List<?>) o) {
                if (!first) b.append(' ');
                ser(b, v);
                first = false;
            }
            b.append(']');
        } else if (o instanceof Map) {
            b.append("<<");
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                name(b, (String) e.getKey());
                b.append(' ');
                ser(b, e.getValue());
                b.append('\n');
            }
            b.append(">>");
        } else b.append("null");
    }

    static String num(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) return String.valueOf((long) Math.rint(v));
        String s = String.format(Locale.US, "%.5f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }

    private static void name(StringBuilder b, String n) {
        b.append('/');
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c < 33 || c > 126 || "()<>[]{}/%#".indexOf(c) >= 0) b.append('#').append(String.format("%02X", (int) c & 0xFF));
            else b.append(c);
        }
    }

    static PdfDoc.Name nm(String s) { return new PdfDoc.Name(s); }

    // ===================== Copying pages =====================
    Copier copier(PdfDoc src) { return new Copier(src); }

    /** Copies objects of one source PDF, writing each of them once however many pages use it. */
    final class Copier {
        final PdfDoc src;
        private final HashMap<Integer, Integer> map = new HashMap<>();
        private final ArrayDeque<int[]> queue = new ArrayDeque<>();
        private PdfDoc.Ref curSrc;
        private int curNew;

        Copier(PdfDoc src) { this.src = src; }

        /** A value of the source, with its references renumbered (and the objects queued for writing). */
        @SuppressWarnings("unchecked")
        Object val(Object o) throws IOException {
            if (o instanceof PdfDoc.Ref) {
                PdfDoc.Ref r = (PdfDoc.Ref) o;
                if (curSrc != null && r.num == curSrc.num) return new PdfDoc.Ref(curNew, 0);
                Integer m = map.get(r.num);
                if (m != null) return new PdfDoc.Ref(m, 0);
                Object t = src.load(r.num);
                // Other pages and the page tree are left out: copying them would copy the whole file.
                if (t instanceof Map) {
                    String type = PdfDoc.nameOf(((Map<String, Object>) t).get("Type"));
                    if ("Page".equals(type) || "Pages".equals(type) || "Catalog".equals(type)) return PdfDoc.NULL;
                }
                if (t == PdfDoc.NULL) return PdfDoc.NULL;
                int n = next();
                map.put(r.num, n);
                queue.add(new int[]{r.num, n});
                return new PdfDoc.Ref(n, 0);
            }
            if (o instanceof Map) {
                LinkedHashMap<String, Object> d = new LinkedHashMap<>();
                for (Map.Entry<String, Object> e : ((Map<String, Object>) o).entrySet()) d.put(e.getKey(), val(e.getValue()));
                return d;
            }
            if (o instanceof List) {
                ArrayList<Object> a = new ArrayList<>();
                for (Object v : (List<?>) o) a.add(val(v));
                return a;
            }
            return o;
        }

        void drain() throws IOException {
            while (!queue.isEmpty()) {
                int[] e = queue.poll();
                Object o = src.load(e[0]);
                if (o instanceof PdfDoc.Stream) {
                    PdfDoc.Stream s = (PdfDoc.Stream) o;
                    @SuppressWarnings("unchecked") LinkedHashMap<String, Object> d = (LinkedHashMap<String, Object>) val(s.dict);
                    d.remove("Length");
                    putStream(e[1], d, s.raw());
                } else put(e[1], val(o));
            }
        }

        /**
         * Copies a page. rotate turns it further (a multiple of 90); overlay, when set, is drawn on top of the page
         * in its visible orientation (see overlay()), with fonts /LSF1 (Helvetica), /LSF2 (Helvetica-Bold) and
         * graphics state /LSG1 (faint).
         */
        @SuppressWarnings("unchecked")
        int page(PdfDoc.Page pg, int rotate, String overlay) throws IOException {
            int pn = next();
            curSrc = pg.ref;
            curNew = pn;
            LinkedHashMap<String, Object> d = new LinkedHashMap<>();
            d.put("Type", nm("Page"));
            d.put("Parent", new PdfDoc.Ref(2, 0));
            for (Map.Entry<String, Object> e : pg.dict.entrySet()) {
                String k = e.getKey();
                if (k.equals("Type") || k.equals("Parent") || k.equals("Resources") || k.equals("MediaBox") || k.equals("CropBox")
                        || k.equals("Rotate") || k.equals("Thumb") || k.equals("B") || k.equals("Contents") || k.equals("StructParents")
                        || k.equals("PieceInfo")) continue;
                d.put(k, val(e.getValue()));
            }
            Object media = src.resolve(pg.mediaBox);
            d.put("MediaBox", media instanceof List ? val(media) : listOf(0L, 0L, 612L, 792L));
            if (pg.cropBox != null) d.put("CropBox", val(src.resolve(pg.cropBox)));
            int r = (((pg.rotate + rotate) % 360) + 360) % 360;
            if (r % 90 != 0) r = 0;
            if (r != 0) d.put("Rotate", (long) r);
            Object c = pg.dict.get("Contents");
            if (overlay == null) {
                if (c != null) d.put("Contents", val(c));
                d.put("Resources", pg.resources == null ? new LinkedHashMap<String, Object>() : val(pg.resources));
            } else {
                ArrayList<Object> arr = new ArrayList<>();
                int q1 = next();
                putStream(q1, new LinkedHashMap<>(), "q\n".getBytes(StandardCharsets.ISO_8859_1));
                arr.add(new PdfDoc.Ref(q1, 0));
                Object cr = c instanceof PdfDoc.Ref ? src.load(((PdfDoc.Ref) c).num) : c;
                if (cr instanceof List) for (Object v : (List<?>) cr) arr.add(val(v));
                else if (c != null) arr.add(val(c));
                int q2 = next();
                putStream(q2, new LinkedHashMap<>(), ("\nQ\n" + overlay).getBytes(StandardCharsets.ISO_8859_1));
                arr.add(new PdfDoc.Ref(q2, 0));
                d.put("Contents", arr);
                // Resources as a dictionary of its own, with our font and graphics state added.
                Object ro = src.resolve(pg.resources);
                LinkedHashMap<String, Object> res = new LinkedHashMap<>();
                if (ro instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) ro).entrySet()) res.put(e.getKey(), val(e.getValue()));
                LinkedHashMap<String, Object> fonts = new LinkedHashMap<>();
                Object fo = ro instanceof Map ? src.resolve(((Map<String, Object>) ro).get("Font")) : null;
                if (fo instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) fo).entrySet()) fonts.put(e.getKey(), val(e.getValue()));
                fonts.put("LSF1", new PdfDoc.Ref(font(false), 0));
                fonts.put("LSF2", new PdfDoc.Ref(font(true), 0));
                res.put("Font", fonts);
                LinkedHashMap<String, Object> gss = new LinkedHashMap<>();
                Object go = ro instanceof Map ? src.resolve(((Map<String, Object>) ro).get("ExtGState")) : null;
                if (go instanceof Map) for (Map.Entry<String, Object> e : ((Map<String, Object>) go).entrySet()) gss.put(e.getKey(), val(e.getValue()));
                gss.put("LSG1", new PdfDoc.Ref(faint(), 0));
                res.put("ExtGState", gss);
                d.put("Resources", res);
            }
            put(pn, d);
            kids.add(pn);
            drain();
            curSrc = null;
            return pn;
        }
    }

    static ArrayList<Object> listOf(Object... v) {
        ArrayList<Object> a = new ArrayList<>();
        for (Object o : v) a.add(o);
        return a;
    }

    private int font(boolean b) throws IOException {
        if (b ? bold > 0 : font > 0) return b ? bold : font;
        int n = next();
        LinkedHashMap<String, Object> d = new LinkedHashMap<>();
        d.put("Type", nm("Font"));
        d.put("Subtype", nm("Type1"));
        d.put("BaseFont", nm(b ? "Helvetica-Bold" : "Helvetica"));
        d.put("Encoding", nm("WinAnsiEncoding"));
        put(n, d);
        if (b) bold = n; else font = n;
        return n;
    }

    private int faint() throws IOException {
        if (gs > 0) return gs;
        gs = next();
        LinkedHashMap<String, Object> d = new LinkedHashMap<>();
        d.put("Type", nm("ExtGState"));
        d.put("ca", 0.16);
        d.put("CA", 0.16);
        put(gs, d);
        return gs;
    }

    // ===================== Picture pages =====================
    /**
     * A page wPt × hPt with one picture covering the area (x, y, iw, ih) in points. data is JPEG (jpeg set) or
     * deflated samples; gray picks DeviceGray, bpc the bits per sample (1 for black and white).
     */
    int imagePage(byte[] data, int w, int h, boolean jpeg, boolean gray, int bpc, double wPt, double hPt,
                  double x, double y, double iw, double ih) throws IOException {
        int img = next();
        LinkedHashMap<String, Object> d = new LinkedHashMap<>();
        d.put("Type", nm("XObject"));
        d.put("Subtype", nm("Image"));
        d.put("Width", (long) w);
        d.put("Height", (long) h);
        d.put("ColorSpace", nm(gray ? "DeviceGray" : "DeviceRGB"));
        d.put("BitsPerComponent", (long) bpc);
        d.put("Filter", nm(jpeg ? "DCTDecode" : "FlateDecode"));
        putStream(img, d, data);
        String cs = "q " + num(iw) + " 0 0 " + num(ih) + " " + num(x) + " " + num(y) + " cm /Im0 Do Q\n";
        int con = next();
        putStream(con, new LinkedHashMap<>(), cs.getBytes(StandardCharsets.ISO_8859_1));
        int pg = next();
        LinkedHashMap<String, Object> p = new LinkedHashMap<>();
        p.put("Type", nm("Page"));
        p.put("Parent", new PdfDoc.Ref(2, 0));
        p.put("MediaBox", listOf(0L, 0L, wPt, hPt));
        LinkedHashMap<String, Object> xo = new LinkedHashMap<>(), res = new LinkedHashMap<>();
        xo.put("Im0", new PdfDoc.Ref(img, 0));
        res.put("XObject", xo);
        p.put("Resources", res);
        p.put("Contents", new PdfDoc.Ref(con, 0));
        put(pg, p);
        kids.add(pg);
        return pg;
    }

    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            LinkedHashMap<String, Object> pages = new LinkedHashMap<>();
            pages.put("Type", nm("Pages"));
            ArrayList<Object> k = new ArrayList<>();
            for (int p : kids) k.add(new PdfDoc.Ref(p, 0));
            pages.put("Kids", k);
            pages.put("Count", (long) kids.size());
            put(2, pages);
            LinkedHashMap<String, Object> cat = new LinkedHashMap<>();
            cat.put("Type", nm("Catalog"));
            cat.put("Pages", new PdfDoc.Ref(2, 0));
            put(1, cat);
            long xref = pos;
            StringBuilder x = new StringBuilder("xref\n0 " + (offs.size() + 1) + "\n0000000000 65535 f \n");
            for (long o : offs) {
                if (o < 0) x.append("0000000000 00000 f \n");
                else x.append(String.format(Locale.US, "%010d 00000 n \n", o));
            }
            x.append("trailer\n<< /Size ").append(offs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
            w(x.toString());
        } finally {
            os.close();
        }
    }

    // ===================== Page numbers and stamps =====================
    /** Helvetica widths (per 1000) for characters 32–126. */
    private static final int[] HELV = {278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278, 556, 556, 556,
            556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556, 1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500,
            667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556, 333, 556, 556,
            500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500,
            334, 260, 334, 584};

    static double textWidth(String s, double size, boolean bold) {
        double w = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            w += c >= 32 && c <= 126 ? HELV[c - 32] : 556;
        }
        return w * size / 1000 * (bold ? 1.06 : 1);
    }

    /** A PDF string in Latin-1; letters outside it become "?". */
    static String lit(String s) {
        StringBuilder b = new StringBuilder("(");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c > 255) c = '?';
            if (c == '(' || c == ')' || c == '\\') b.append('\\');
            b.append(c);
        }
        return b.append(')').toString();
    }

    /**
     * Drawing operators for a page number and/or stamp, in the page's visible orientation.
     * box is the visible box {x0, y0, x1, y1}; rotate the page's /Rotate. pos: 0 bottom centre, 1 bottom right,
     * 2 top right. stampMode: 0 none, 1 faint diagonal, 2 a line along the top.
     */
    static String overlay(double[] box, int rotate, String number, int pos, double size, String stamp, int stampMode) {
        double x0 = box[0], y0 = box[1], x1 = box[2], y1 = box[3];
        int r = ((rotate % 360) + 360) % 360;
        double W = (r == 90 || r == 270) ? y1 - y0 : x1 - x0, H = (r == 90 || r == 270) ? x1 - x0 : y1 - y0;
        String cm = r == 90 ? "0 1 -1 0 " + num(x1) + " " + num(y0) : r == 180 ? "-1 0 0 -1 " + num(x1) + " " + num(y1)
                : r == 270 ? "0 -1 1 0 " + num(x0) + " " + num(y1) : "1 0 0 1 " + num(x0) + " " + num(y0);
        StringBuilder b = new StringBuilder("q " + cm + " cm\n");
        double m = Math.max(18, Math.min(W, H) * 0.045);
        if (number != null && !number.isEmpty()) {
            double tw = textWidth(number, size, false);
            double x = pos == 0 ? (W - tw) / 2 : W - m - tw, y = pos == 2 ? H - m - size * 0.75 : m;
            b.append("BT 0.15 g /LSF1 ").append(num(size)).append(" Tf ").append(num(x)).append(' ').append(num(y))
                    .append(" Td ").append(lit(number)).append(" Tj ET\n");
        }
        if (stamp != null && !stamp.isEmpty() && stampMode == 1) {
            double diag = Math.hypot(W, H), unit = textWidth(stamp, 1, true);
            double s = Math.min(0.75 * diag / Math.max(unit, 0.001), Math.min(W, H) * 0.2);
            double a = Math.atan2(H, W), c = Math.cos(a), sn = Math.sin(a);
            b.append("q /LSG1 gs ").append(num(c)).append(' ').append(num(sn)).append(' ').append(num(-sn)).append(' ').append(num(c))
                    .append(' ').append(num(W / 2)).append(' ').append(num(H / 2)).append(" cm BT 0.75 0.08 0.08 rg /LSF2 ")
                    .append(num(s)).append(" Tf ").append(num(-unit * s / 2)).append(' ').append(num(-s * 0.35))
                    .append(" Td ").append(lit(stamp)).append(" Tj ET Q\n");
        } else if (stamp != null && !stamp.isEmpty() && stampMode == 2) {
            double s = Math.max(8, Math.min(W, H) * 0.02);
            double tw = textWidth(stamp, s, true);
            if (tw > W - 2 * m) { s *= (W - 2 * m) / tw; tw = W - 2 * m; }
            double y = H - m * 0.8 - s * 0.75;
            if (number != null && !number.isEmpty() && pos == 2) y -= size * 1.6;
            b.append("BT 0.3 g /LSF2 ").append(num(s)).append(" Tf ").append(num((W - tw) / 2)).append(' ').append(num(y))
                    .append(" Td ").append(lit(stamp)).append(" Tj ET\n");
        }
        b.append("Q\n");
        return b.toString();
    }

    /** For tests: the bytes written so far. */
    long size() { return pos; }

    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }

    @SuppressWarnings("unused")
    private static ByteArrayOutputStream unused() { return null; }
}
