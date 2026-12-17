package com.longsplit;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.Inflater;

/**
 * A small PDF reader, enough to copy pages without changing them: classic xref tables, xref streams,
 * object streams, FlateDecode (with PNG predictors) and inherited page attributes. The file is memory
 * mapped, and only the objects that are asked for are read, so big files stay cheap.
 * Plain Java (no Android classes).
 */
final class PdfDoc implements AutoCloseable {
    // ---- Objects ----
    static final class Name {
        final String n;

        Name(String n) { this.n = n; }

        @Override public boolean equals(Object o) { return o instanceof Name && ((Name) o).n.equals(n); }

        @Override public int hashCode() { return n.hashCode(); }

        @Override public String toString() { return "/" + n; }
    }

    static final class Ref {
        final int num, gen;

        Ref(int num, int gen) { this.num = num; this.gen = gen; }

        @Override public boolean equals(Object o) { return o instanceof Ref && ((Ref) o).num == num && ((Ref) o).gen == gen; }

        @Override public int hashCode() { return num * 31 + gen; }
    }

    static final class Str {
        final byte[] b;

        Str(byte[] b) { this.b = b; }

        String text() { return new String(b, StandardCharsets.ISO_8859_1); }
    }

    /** A stream: its dictionary, and where its (still encoded) bytes are in the file. */
    static final class Stream {
        final LinkedHashMap<String, Object> dict;
        final int start, length;
        private final PdfDoc doc;

        Stream(PdfDoc doc, LinkedHashMap<String, Object> dict, int start, int length) {
            this.doc = doc;
            this.dict = dict;
            this.start = start;
            this.length = length;
        }

        byte[] raw() {
            byte[] b = new byte[length];
            java.nio.ByteBuffer d = doc.buf.duplicate();
            d.position(start);
            d.get(b);
            return b;
        }
    }

    static final class Page {
        Ref ref;
        LinkedHashMap<String, Object> dict;
        Object resources, mediaBox, cropBox;
        int rotate;
    }

    /** The file has an /Encrypt entry: it must be opened with a password, or is otherwise locked. */
    static final class Locked extends IOException {
        Locked() { super("This PDF is password-protected"); }
    }

    static final class Bad extends IOException {
        Bad(String m) { super(m); }
    }

    static final Object NULL = new Object();

    // ---- State ----
    private final RandomAccessFile raf;
    final java.nio.ByteBuffer buf;
    final int len;
    /** Object number → {type, a, b}: type 1 = at offset a; type 2 = index b in object stream a. */
    private final HashMap<Integer, long[]> xref = new HashMap<>();
    LinkedHashMap<String, Object> trailer = new LinkedHashMap<>();
    private final HashMap<Integer, Object> cache = new HashMap<>();
    private final HashMap<Integer, Object[]> objStreams = new HashMap<>();
    final ArrayList<Page> pages = new ArrayList<>();
    boolean repaired;

    PdfDoc(File f) throws IOException {
        raf = new RandomAccessFile(f, "r");
        long size = raf.length();
        if (size > Integer.MAX_VALUE - 16) throw new Bad("This PDF is too big");
        len = (int) size;
        buf = raf.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, len);
        try {
            readXrefChain();
            if (trailer.get("Root") == null) throw new Bad("no root");
            loadPages();
        } catch (Locked e) {
            throw e;
        } catch (Exception e) {
            // A damaged table of contents: find the objects by scanning the file.
            xref.clear();
            cache.clear();
            objStreams.clear();
            pages.clear();
            trailer = new LinkedHashMap<>();
            repair();
            try {
                loadPages();
            } catch (Locked l) {
                throw l;
            } catch (Exception e2) {
                throw new Bad("Could not read this PDF: " + e2.getMessage());
            }
            repaired = true;
        }
        if (trailer.get("Encrypt") != null) throw new Locked();
        if (pages.isEmpty()) throw new Bad("This PDF has no pages");
    }

    @Override
    public void close() throws IOException { if (raf != null) raf.close(); }

    int pageCount() { return pages.size(); }

    // ===================== Lexer =====================
    private int p; // read position

    private int at(int i) { return i < len ? buf.get(i) & 0xFF : -1; }

    private static boolean ws(int c) { return c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32; }

    private static boolean delim(int c) {
        return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']' || c == '{' || c == '}' || c == '/' || c == '%';
    }

    private void skip() {
        while (p < len) {
            int c = at(p);
            if (ws(c)) p++;
            else if (c == '%') { while (p < len && at(p) != 10 && at(p) != 13) p++; }
            else break;
        }
    }

    private String token() {
        skip();
        int s = p;
        while (p < len && !ws(at(p)) && !delim(at(p))) p++;
        if (p == s && p < len) p++;
        return ascii(s, p);
    }

    private String ascii(int s, int e) {
        StringBuilder b = new StringBuilder(e - s);
        for (int i = s; i < e; i++) b.append((char) at(i));
        return b.toString();
    }

    private boolean startsWith(int i, String s) {
        if (i + s.length() > len) return false;
        for (int k = 0; k < s.length(); k++) if (at(i + k) != s.charAt(k)) return false;
        return true;
    }

    /** Reads one object at p. Returns the Java form: Long, Double, Boolean, NULL, Name, Str, Ref, List, LinkedHashMap. */
    private Object obj() throws IOException {
        skip();
        if (p >= len) throw new Bad("end of file");
        int c = at(p);
        if (c == '/') {
            p++;
            int s = p;
            while (p < len && !ws(at(p)) && !delim(at(p))) p++;
            return new Name(unescapeName(ascii(s, p)));
        }
        if (c == '<' && at(p + 1) == '<') {
            p += 2;
            LinkedHashMap<String, Object> d = new LinkedHashMap<>();
            while (true) {
                skip();
                if (at(p) == '>' && at(p + 1) == '>') { p += 2; return d; }
                if (p >= len) throw new Bad("unfinished dictionary");
                Object k = obj();
                if (!(k instanceof Name)) throw new Bad("dictionary key");
                Object v = obj();
                d.put(((Name) k).n, v);
            }
        }
        if (c == '<') {
            p++;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            int hi = -1;
            while (p < len && at(p) != '>') {
                int h = Character.digit(at(p++), 16);
                if (h < 0) continue;
                if (hi < 0) hi = h; else { o.write(hi * 16 + h); hi = -1; }
            }
            if (hi >= 0) o.write(hi * 16);
            p++;
            return new Str(o.toByteArray());
        }
        if (c == '(') {
            p++;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            int depth = 1;
            while (p < len) {
                int ch = at(p++);
                if (ch == '\\') {
                    int n = at(p++);
                    switch (n) {
                        case 'n': o.write(10); break;
                        case 'r': o.write(13); break;
                        case 't': o.write(9); break;
                        case 'b': o.write(8); break;
                        case 'f': o.write(12); break;
                        case 13: if (at(p) == 10) p++; break;
                        case 10: break;
                        default:
                            if (n >= '0' && n <= '7') {
                                int v = n - '0';
                                for (int k = 0; k < 2 && at(p) >= '0' && at(p) <= '7'; k++) v = v * 8 + (at(p++) - '0');
                                o.write(v & 0xFF);
                            } else o.write(n);
                    }
                } else if (ch == '(') { depth++; o.write(ch); }
                else if (ch == ')') { if (--depth == 0) break; o.write(ch); }
                else o.write(ch);
            }
            return new Str(o.toByteArray());
        }
        if (c == '[') {
            p++;
            ArrayList<Object> a = new ArrayList<>();
            while (true) {
                skip();
                if (at(p) == ']') { p++; return a; }
                if (p >= len) throw new Bad("unfinished array");
                a.add(obj());
            }
        }
        String t = token();
        if (t.equals("true")) return Boolean.TRUE;
        if (t.equals("false")) return Boolean.FALSE;
        if (t.equals("null")) return NULL;
        if (isNum(t)) {
            if (!t.contains(".") && !t.startsWith("+") && !t.startsWith("-")) {
                // Maybe "n g R".
                int save = p;
                String t2 = token();
                if (isInt(t2)) {
                    String t3 = token();
                    if (t3.equals("R")) return new Ref((int) Long.parseLong(t), Integer.parseInt(t2));
                }
                p = save;
            }
            return t.contains(".") ? (Object) parseReal(t) : (Object) parseLong(t);
        }
        throw new Bad("unexpected '" + t + "'");
    }

    private static boolean isInt(String t) {
        if (t.isEmpty()) return false;
        for (int i = 0; i < t.length(); i++) if (!Character.isDigit(t.charAt(i))) return false;
        return true;
    }

    private static boolean isNum(String t) {
        if (t.isEmpty()) return false;
        boolean digit = false;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (Character.isDigit(ch)) digit = true;
            else if (!(ch == '.' || (i == 0 && (ch == '-' || ch == '+')))) return false;
        }
        return digit;
    }

    private static Long parseLong(String t) {
        try { return Long.parseLong(t.startsWith("+") ? t.substring(1) : t); } catch (NumberFormatException e) { return 0L; }
    }

    private static Double parseReal(String t) {
        try { return Double.parseDouble(t); } catch (NumberFormatException e) { return 0.0; }
    }

    private static String unescapeName(String s) {
        if (s.indexOf('#') < 0) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '#' && i + 2 < s.length()) {
                try { b.append((char) Integer.parseInt(s.substring(i + 1, i + 3), 16)); i += 2; continue; } catch (Exception ignored) { }
            }
            b.append(ch);
        }
        return b.toString();
    }

    // ===================== Objects by number =====================
    /** "n g obj <object> [stream …]" at offset; returns the object (a Stream for streams). */
    private Object objectAt(int off, int expectNum) throws IOException {
        p = off;
        String n = token(), g = token(), kw = token();
        if (!isInt(n) || !isInt(g) || !kw.equals("obj")) throw new Bad("no object at " + off);
        if (expectNum >= 0 && Integer.parseInt(n) != expectNum) throw new Bad("wrong object at " + off);
        Object o = obj();
        int save = p;
        skip();
        if (o instanceof LinkedHashMap && startsWith(p, "stream")) {
            p += 6;
            if (at(p) == 13) p++;
            if (at(p) == 10) p++;
            int start = p;
            @SuppressWarnings("unchecked") LinkedHashMap<String, Object> d = (LinkedHashMap<String, Object>) o;
            int length = -1;
            Object lo = d.get("Length");
            if (lo instanceof Ref) {
                int keep = p;
                try { lo = resolve(lo); } catch (Exception ignored) { lo = null; }
                p = keep;
            }
            if (lo instanceof Number) length = ((Number) lo).intValue();
            // Check the length against where "endstream" is; search for it if it is wrong.
            if (length < 0 || start + length > len || !endsHere(start + length)) {
                int e = find("endstream", start);
                if (e < 0) throw new Bad("stream without end");
                int end = e;
                if (end > start && at(end - 1) == 10) end--;
                if (end > start && at(end - 1) == 13) end--;
                length = end - start;
            }
            return new Stream(this, d, start, length);
        }
        p = save;
        return o;
    }

    private boolean endsHere(int i) {
        int k = i;
        while (k < len && k < i + 4 && ws(at(k))) k++;
        return startsWith(k, "endstream");
    }

    private int find(String s, int from) {
        outer:
        for (int i = from; i + s.length() <= len; i++) {
            for (int k = 0; k < s.length(); k++) if (at(i + k) != s.charAt(k)) continue outer;
            return i;
        }
        return -1;
    }

    /** Follows a reference (and caches anything that is not a stream). Other values come back as they are. */
    Object resolve(Object o) throws IOException {
        for (int guard = 0; o instanceof Ref && guard < 32; guard++) o = load(((Ref) o).num);
        return o;
    }

    Object load(int num) throws IOException {
        Object c = cache.get(num);
        if (c != null) return c;
        long[] e = xref.get(num);
        if (e == null) return NULL;
        int save = p;
        Object o;
        try {
            if (e[0] == 1) o = objectAt((int) e[1], num);
            else if (e[0] == 2) o = fromObjStream((int) e[1], (int) e[2], num);
            else o = NULL;
        } finally {
            p = save;
        }
        if (!(o instanceof Stream)) cache.put(num, o);
        return o;
    }

    private Object fromObjStream(int sNum, int index, int num) throws IOException {
        Object[] os = objStreams.get(sNum);
        if (os == null) {
            Object s = load(sNum);
            if (!(s instanceof Stream)) throw new Bad("object stream " + sNum);
            Stream st = (Stream) s;
            byte[] data = decode(st);
            int n = ((Number) resolve(st.dict.get("N"))).intValue(), first = ((Number) resolve(st.dict.get("First"))).intValue();
            PdfDoc sub = new PdfDoc(data, this);
            int[] nums = new int[n], offs = new int[n];
            for (int i = 0; i < n; i++) {
                nums[i] = Integer.parseInt(sub.token());
                offs[i] = Integer.parseInt(sub.token());
            }
            Object[] objs = new Object[n * 2];
            for (int i = 0; i < n; i++) {
                sub.p = first + offs[i];
                objs[2 * i] = nums[i];
                objs[2 * i + 1] = sub.obj();
            }
            os = objs;
            objStreams.put(sNum, os);
        }
        // Prefer the index; check the number in case the index is off.
        if (index * 2 + 1 < os.length && ((Integer) os[index * 2]) == num) return os[index * 2 + 1];
        for (int i = 0; i < os.length; i += 2) if (((Integer) os[i]) == num) return os[i + 1];
        return NULL;
    }

    /** A parser over decoded bytes (object streams), sharing this document for references. */
    private PdfDoc(byte[] data, PdfDoc parent) {
        raf = null;
        buf = java.nio.ByteBuffer.wrap(data);
        len = data.length;
    }

    // ===================== Streams =====================
    /** The stream's data after its filters (FlateDecode only; others are returned as they are). */
    byte[] decode(Stream s) throws IOException {
        byte[] raw = s.raw();
        Object f = resolve(s.dict.get("Filter"));
        Object parms = resolve(s.dict.get("DecodeParms"));
        List<Object> filters = new ArrayList<>(), ps = new ArrayList<>();
        if (f instanceof Name) { filters.add(f); ps.add(parms); }
        else if (f instanceof List) {
            filters.addAll((List<?>) f);
            if (parms instanceof List) ps.addAll((List<?>) parms);
        }
        byte[] d = raw;
        for (int i = 0; i < filters.size(); i++) {
            String name = ((Name) resolve(filters.get(i))).n;
            if (!name.equals("FlateDecode") && !name.equals("Fl")) throw new Bad("filter " + name);
            d = inflate(d);
            Object pp = i < ps.size() ? resolve(ps.get(i)) : null;
            if (pp instanceof Map) d = unpredict(d, (Map<?, ?>) pp);
        }
        return d;
    }

    static byte[] inflate(byte[] in) throws IOException {
        Inflater inf = new Inflater();
        inf.setInput(in);
        ByteArrayOutputStream o = new ByteArrayOutputStream(Math.max(64, in.length * 3));
        byte[] b = new byte[1 << 15];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(b);
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break;
                }
                o.write(b, 0, n);
            }
        } catch (java.util.zip.DataFormatException e) {
            if (o.size() == 0) throw new Bad("bad compressed data");
        } finally {
            inf.end();
        }
        return o.toByteArray();
    }

    private byte[] unpredict(byte[] d, Map<?, ?> parms) throws IOException {
        Object po = resolve(parms.get("Predictor"));
        int pred = po instanceof Number ? ((Number) po).intValue() : 1;
        if (pred < 10) return d;
        Object co = resolve(parms.get("Columns")), clo = resolve(parms.get("Colors")), bo = resolve(parms.get("BitsPerComponent"));
        int cols = co instanceof Number ? ((Number) co).intValue() : 1, colors = clo instanceof Number ? ((Number) clo).intValue() : 1,
                bpc = bo instanceof Number ? ((Number) bo).intValue() : 8;
        int bpp = Math.max(1, colors * bpc / 8), row = (cols * colors * bpc + 7) / 8;
        ByteArrayOutputStream o = new ByteArrayOutputStream(d.length);
        byte[] prev = new byte[row], cur = new byte[row];
        for (int i = 0; i + row < d.length + 1 && i < d.length; i += row + 1) {
            int type = d[i] & 0xFF;
            for (int k = 0; k < row; k++) cur[k] = i + 1 + k < d.length ? d[i + 1 + k] : 0;
            for (int k = 0; k < row; k++) {
                int a = k >= bpp ? cur[k - bpp] & 0xFF : 0, b = prev[k] & 0xFF, c = k >= bpp ? prev[k - bpp] & 0xFF : 0, x = cur[k] & 0xFF;
                switch (type) {
                    case 1: x += a; break;
                    case 2: x += b; break;
                    case 3: x += (a + b) / 2; break;
                    case 4: {
                        int pa = Math.abs(b - c), pb = Math.abs(a - c), pc = Math.abs(a + b - 2 * c);
                        x += pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
                        break;
                    }
                    default: break;
                }
                cur[k] = (byte) x;
            }
            o.write(cur, 0, row);
            byte[] t = prev;
            prev = cur;
            cur = t;
        }
        return o.toByteArray();
    }

    // ===================== Cross-reference =====================
    private void readXrefChain() throws IOException {
        int sx = lastIndexOf("startxref");
        if (sx < 0) throw new Bad("no startxref");
        p = sx + 9;
        String t = token();
        if (!isInt(t)) throw new Bad("startxref");
        long off = Long.parseLong(t);
        HashSet<Long> seen = new HashSet<>();
        boolean first = true;
        while (off > 0 && off < len && seen.add(off)) {
            LinkedHashMap<String, Object> tr = readXrefAt((int) off);
            if (first) { trailer = tr; first = false; }
            else for (Map.Entry<String, Object> e : tr.entrySet()) trailer.putIfAbsent(e.getKey(), e.getValue());
            Object xs = tr.get("XRefStm");
            if (xs instanceof Number && seen.add(((Number) xs).longValue())) {
                try { readXrefAt(((Number) xs).intValue()); } catch (Exception ignored) { }
            }
            Object prev = tr.get("Prev");
            off = prev instanceof Number ? ((Number) prev).longValue() : -1;
        }
        if (first) throw new Bad("no xref");
    }

    private int lastIndexOf(String s) {
        for (int i = len - s.length(); i >= Math.max(0, len - 4096); i--) if (startsWith(i, s)) return i;
        for (int i = Math.max(0, len - 4096); i >= 0; i--) if (startsWith(i, s)) return i;
        return -1;
    }

    @SuppressWarnings("unchecked")
    private LinkedHashMap<String, Object> readXrefAt(int off) throws IOException {
        p = off;
        skip();
        if (startsWith(p, "xref")) {
            p += 4;
            while (true) {
                skip();
                if (startsWith(p, "trailer")) { p += 7; break; }
                String a = token(), b = token();
                if (!isInt(a) || !isInt(b)) throw new Bad("xref section");
                int start = Integer.parseInt(a), count = Integer.parseInt(b);
                for (int i = 0; i < count; i++) {
                    String o = token(), g = token(), k = token();
                    if (!isInt(o) || !isInt(g)) throw new Bad("xref entry");
                    int num = start + i;
                    if (!xref.containsKey(num)) {
                        if (k.equals("n")) xref.put(num, new long[]{1, Long.parseLong(o), Integer.parseInt(g)});
                        else xref.put(num, new long[]{0, 0, 0});
                    }
                }
            }
            Object t = obj();
            if (!(t instanceof LinkedHashMap)) throw new Bad("trailer");
            return (LinkedHashMap<String, Object>) t;
        }
        // An xref stream.
        Object o = objectAt(off, -1);
        if (!(o instanceof Stream)) throw new Bad("xref stream");
        Stream s = (Stream) o;
        byte[] d = decode(s);
        List<?> w = (List<?>) resolve(s.dict.get("W"));
        int w0 = ((Number) w.get(0)).intValue(), w1 = ((Number) w.get(1)).intValue(), w2 = ((Number) w.get(2)).intValue();
        int size = ((Number) resolve(s.dict.get("Size"))).intValue();
        List<?> index = s.dict.get("Index") instanceof List ? (List<?>) resolve(s.dict.get("Index")) : null;
        ArrayList<int[]> secs = new ArrayList<>();
        if (index == null) secs.add(new int[]{0, size});
        else for (int i = 0; i + 1 < index.size(); i += 2)
            secs.add(new int[]{((Number) index.get(i)).intValue(), ((Number) index.get(i + 1)).intValue()});
        int rec = w0 + w1 + w2, pos = 0;
        for (int[] sec : secs) {
            for (int i = 0; i < sec[1] && pos + rec <= d.length; i++, pos += rec) {
                long type = w0 == 0 ? 1 : field(d, pos, w0), f1 = field(d, pos + w0, w1), f2 = field(d, pos + w0 + w1, w2);
                int num = sec[0] + i;
                if (xref.containsKey(num)) continue;
                if (type == 1) xref.put(num, new long[]{1, f1, f2});
                else if (type == 2) xref.put(num, new long[]{2, f1, f2});
                else xref.put(num, new long[]{0, 0, 0});
            }
        }
        LinkedHashMap<String, Object> tr = new LinkedHashMap<>(s.dict);
        return tr;
    }

    private static long field(byte[] d, int pos, int w) {
        long v = 0;
        for (int i = 0; i < w; i++) v = (v << 8) | (d[pos + i] & 0xFF);
        return v;
    }

    /** Rebuilds the table by finding every "n g obj" in the file; the trailer comes from the last one found. */
    @SuppressWarnings("unchecked")
    private void repair() throws IOException {
        for (int i = 0; i + 5 < len; i++) {
            if (at(i) != 'o' || !startsWith(i, "obj")) continue;
            // Walk back over "n g ".
            int k = i - 1;
            while (k > 0 && ws(at(k))) k--;
            int ge = k + 1;
            while (k > 0 && Character.isDigit(at(k))) k--;
            int gs = k + 1;
            if (gs == ge) continue;
            while (k > 0 && ws(at(k))) k--;
            int ne = k + 1;
            while (k >= 0 && Character.isDigit(at(k))) k--;
            int ns = k + 1;
            if (ns == ne || (ns > 0 && !ws(at(ns - 1)))) continue;
            try {
                int num = Integer.parseInt(ascii(ns, ne));
                xref.put(num, new long[]{1, ns, Integer.parseInt(ascii(gs, ge))});
            } catch (NumberFormatException ignored) { }
        }
        // Trailers: classic ones, then xref streams' dictionaries.
        int t = 0;
        while ((t = find("trailer", t)) >= 0) {
            p = t + 7;
            try {
                Object o = obj();
                if (o instanceof LinkedHashMap) for (Map.Entry<String, Object> e : ((LinkedHashMap<String, Object>) o).entrySet()) trailer.put(e.getKey(), e.getValue());
            } catch (Exception ignored) { }
            t += 7;
        }
        if (trailer.get("Root") == null) {
            for (Integer num : new ArrayList<>(xref.keySet())) {
                try {
                    Object o = load(num);
                    Map<String, Object> d = o instanceof Stream ? ((Stream) o).dict : o instanceof LinkedHashMap ? (Map<String, Object>) o : null;
                    if (d == null) continue;
                    Object type = d.get("Type");
                    if (type instanceof Name && ((Name) type).n.equals("Catalog")) trailer.put("Root", new Ref(num, 0));
                    if (type instanceof Name && ((Name) type).n.equals("XRef")) {
                        if (d.get("Root") != null) trailer.put("Root", d.get("Root"));
                        if (d.get("Encrypt") != null) trailer.put("Encrypt", d.get("Encrypt"));
                    }
                } catch (Exception ignored) { }
            }
        }
        // Objects inside object streams are not found by the scan; list them from each object stream.
        for (Integer num : new ArrayList<>(xref.keySet())) {
            try {
                Object o = load(num);
                if (o instanceof Stream && "ObjStm".equals(nameOf(((Stream) o).dict.get("Type")))) {
                    Stream st = (Stream) o;
                    int n = ((Number) resolve(st.dict.get("N"))).intValue();
                    PdfDoc sub = new PdfDoc(decode(st), this);
                    for (int i = 0; i < n; i++) {
                        int on = Integer.parseInt(sub.token());
                        sub.token();
                        xref.putIfAbsent(on, new long[]{2, num, i});
                    }
                }
            } catch (Exception ignored) { }
        }
        if (trailer.get("Root") == null) throw new Bad("no catalog");
    }

    static String nameOf(Object o) { return o instanceof Name ? ((Name) o).n : null; }

    // ===================== Pages =====================
    @SuppressWarnings("unchecked")
    private void loadPages() throws IOException {
        Object root = resolve(trailer.get("Root"));
        if (!(root instanceof Map)) throw new Bad("catalog");
        Object kids = ((Map<String, Object>) root).get("Pages");
        walk(kids, null, null, null, null, new HashSet<>(), 0);
    }

    @SuppressWarnings("unchecked")
    private void walk(Object node, Object res, Object media, Object crop, Object rot, HashSet<Integer> seen, int depth) throws IOException {
        if (depth > 64) return;
        Ref ref = node instanceof Ref ? (Ref) node : null;
        if (ref != null && !seen.add(ref.num)) return;
        Object o = resolve(node);
        if (!(o instanceof LinkedHashMap)) return;
        LinkedHashMap<String, Object> d = (LinkedHashMap<String, Object>) o;
        if (d.containsKey("Resources")) res = d.get("Resources");
        if (d.containsKey("MediaBox")) media = d.get("MediaBox");
        if (d.containsKey("CropBox")) crop = d.get("CropBox");
        if (d.containsKey("Rotate")) rot = d.get("Rotate");
        String type = nameOf(d.get("Type"));
        Object kids = resolve(d.get("Kids"));
        if ("Pages".equals(type) || (type == null && kids instanceof List)) {
            if (kids instanceof List) for (Object k : (List<Object>) kids) walk(k, res, media, crop, rot, seen, depth + 1);
            return;
        }
        Page pg = new Page();
        pg.ref = ref;
        pg.dict = d;
        pg.resources = res;
        pg.mediaBox = media;
        pg.cropBox = crop;
        Object r = resolve(rot);
        pg.rotate = r instanceof Number ? ((Number) r).intValue() : 0;
        pages.add(pg);
    }

    /** A page's visible box {x0, y0, x1, y1}: the crop box inside the media box (US Letter if neither is set). */
    double[] box(Page pg) throws IOException {
        double[] m = rect(pg.mediaBox), c = rect(pg.cropBox);
        if (m == null) m = new double[]{0, 0, 612, 792};
        if (c == null) return m;
        return new double[]{Math.max(m[0], c[0]), Math.max(m[1], c[1]), Math.min(m[2], c[2]), Math.min(m[3], c[3])};
    }

    private double[] rect(Object o) throws IOException {
        o = resolve(o);
        if (!(o instanceof List) || ((List<?>) o).size() < 4) return null;
        double[] r = new double[4];
        for (int i = 0; i < 4; i++) {
            Object v = resolve(((List<?>) o).get(i));
            if (!(v instanceof Number)) return null;
            r[i] = ((Number) v).doubleValue();
        }
        return new double[]{Math.min(r[0], r[2]), Math.min(r[1], r[3]), Math.max(r[0], r[2]), Math.max(r[1], r[3])};
    }
}
