package com.longsplit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.media.FaceDetector;
import android.os.Build;
import java.io.ByteArrayOutputStream;

/** Image tools of 2.0: Resize to KB, Convert format and Photo presets. No Android UI here. */
final class ImageTools {
    private ImageTools() { }

    // ===================== Resize to KB =====================
    /** A JPEG that fits a byte limit, with its quality and size. */
    static final class Fit {
        byte[] data;
        int quality, w, h;
        boolean over;
    }

    static byte[] jpeg(Bitmap b, int q) {
        ByteArrayOutputStream os = new ByteArrayOutputStream(Math.max(1024, b.getWidth() * b.getHeight() / 4));
        b.compress(Bitmap.CompressFormat.JPEG, q, os);
        return os.toByteArray();
    }

    /** Flattens transparency onto white (JPEG has none), so see-through parts don't turn black. */
    static Bitmap opaque(Bitmap b) {
        if (!b.hasAlpha()) return b;
        Bitmap o = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(o);
        c.drawColor(Color.WHITE);
        c.drawBitmap(b, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
        return o;
    }

    static Bitmap scale(Bitmap b, double f) {
        int w = Math.max(1, (int) Math.round(b.getWidth() * f)), h = Math.max(1, (int) Math.round(b.getHeight() * f));
        // Large steps lose detail with plain bilinear filtering, so halve first.
        Bitmap cur = b;
        while (cur.getWidth() / 2 >= w && cur.getHeight() / 2 >= h) {
            Bitmap n = Bitmap.createScaledBitmap(cur, cur.getWidth() / 2, cur.getHeight() / 2, true);
            if (cur != b) cur.recycle();
            cur = n;
        }
        Bitmap r = Bitmap.createScaledBitmap(cur, w, h, true);
        if (cur != b && cur != r) cur.recycle();
        return r;
    }

    /** Highest quality in [lo, hi] whose JPEG fits max bytes, or null when even lo is too big. */
    private static Fit search(Bitmap b, long max, int lo, int hi) {
        Fit best = null;
        while (lo <= hi) {
            int q = (lo + hi) / 2;
            byte[] d = jpeg(b, q);
            if (d.length <= max) {
                best = new Fit();
                best.data = d;
                best.quality = q;
                lo = q + 1;
            } else hi = q - 1;
        }
        if (best != null) { best.w = b.getWidth(); best.h = b.getHeight(); }
        return best;
    }

    /**
     * Makes the best JPEG under max bytes: full size at the highest quality that fits; when even quality 50
     * is too big, the picture is made smaller (keeping its shape) until quality 50 or more fits.
     * Never larger than the source. The source may be recycled.
     */
    static Fit toBytes(Bitmap src, long max) {
        Bitmap b = opaque(src);
        if (b != src) src.recycle();
        for (int round = 0; round < 12; round++) {
            byte[] at50 = jpeg(b, 50);
            if (at50.length <= max) {
                Fit f = search(b, max, 51, 95);
                if (f == null) { f = new Fit(); f.data = at50; f.quality = 50; f.w = b.getWidth(); f.h = b.getHeight(); }
                b.recycle();
                return f;
            }
            if (Math.max(b.getWidth(), b.getHeight()) <= 64) break;
            // JPEG size grows about with the pixel count; aim for quality ~75 after the step.
            double f = Math.sqrt(max / (double) jpeg(b, 75).length) * 0.97;
            f = Math.max(0.1, Math.min(0.9, f));
            Bitmap s = scale(b, f);
            b.recycle();
            b = s;
        }
        Fit f = search(b, max, 5, 49);
        if (f == null) {
            f = new Fit();
            f.data = jpeg(b, 5);
            f.quality = 5;
            f.w = b.getWidth();
            f.h = b.getHeight();
            f.over = true;
        }
        b.recycle();
        return f;
    }

    /** The best quality under max bytes without changing the pixel size (preset photos must keep theirs). */
    static Fit toBytesFixed(Bitmap b, long max) {
        Bitmap o = opaque(b);
        Fit f = search(o, max, 5, 95);
        if (f == null) {
            f = new Fit();
            f.data = jpeg(o, 5);
            f.quality = 5;
            f.w = o.getWidth();
            f.h = o.getHeight();
            f.over = true;
        }
        if (o != b) o.recycle();
        return f;
    }

    static String kb(long bytes) {
        if (bytes < 1000) return bytes + " bytes";
        if (bytes < 1_000_000) return Math.max(1, Math.round(bytes / 1000.0)) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", bytes / 1_000_000.0);
    }

    // ===================== Convert format =====================
    static final String[] FORMATS = {"JPG", "PNG", "WebP"};
    static final String[] MIMES = {"image/jpeg", "image/png", "image/webp"};
    static final String[] EXTS = {".jpg", ".png", ".webp"};

    @SuppressWarnings("deprecation")
    static byte[] encode(Bitmap b, int fmt, int q) {
        ByteArrayOutputStream os = new ByteArrayOutputStream(Math.max(1024, b.getWidth() * b.getHeight() / 3));
        Bitmap.CompressFormat cf = fmt == 0 ? Bitmap.CompressFormat.JPEG : fmt == 1 ? Bitmap.CompressFormat.PNG
                : Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
        Bitmap use = fmt == 0 ? opaque(b) : b;
        use.compress(cf, fmt == 1 ? 100 : q, os);
        if (use != b) use.recycle();
        return os.toByteArray();
    }

    // ===================== Photo presets =====================
    static final int PASSPORT = 0, USVISA = 1, DP = 2, REEL = 3;
    static final String[] PRESETS = {"Passport", "US visa", "WhatsApp DP", "Reel cover"};
    static final String[] PRESET_INFO = {
            "35 × 45 mm, 413 × 531 px at 300 dpi. Used for passports and visas in India, the UK, Europe and many more.",
            "2 × 2 in (51 × 51 mm), 600 × 600 px. Fits the US visa and US passport rules.",
            "Square 1080 × 1080 px, shown as a circle in WhatsApp. Parts outside the photo get a blurred fill.",
            "1080 × 1920 px Reel cover. The middle 1080 × 1440 is what shows in your profile grid."};
    static final String[] PRESET_KEY = {"passport", "usvisa", "dp", "reel"};
    /** Output size in pixels. */
    static final int[][] SIZE = {{413, 531}, {600, 600}, {1080, 1080}, {1080, 1920}};
    /** Head height (chin to top of head) and eye line from the top, as fractions of the photo height. */
    static final float[] HEAD = {0.75f, 0.62f, 0.46f, 0.2f}, EYES = {0.45f, 0.38f, 0.42f, 0.4f};

    static float aspect(int p) { return SIZE[p][0] / (float) SIZE[p][1]; }

    /**
     * Where the photo should be cut, as fractions of the image (may reach outside 0..1, which is filled):
     * from the biggest face Android's built-in detector finds, else a centred crop near the top.
     * The fifth value is 1 when a face was found.
     */
    static float[] autoCrop(Bitmap img, int preset) {
        int w = img.getWidth(), h = img.getHeight();
        float a = aspect(preset);
        PointF eye = null;
        float eyeDist = 0;
        try {
            // The detector wants RGB_565 and an even width; work on a copy about 640 wide.
            float s = Math.min(1f, 640f / w);
            int dw = Math.max(2, ((int) (w * s)) & ~1), dh = Math.max(2, (int) (h * s));
            Bitmap d = Bitmap.createBitmap(dw, dh, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(d);
            c.drawColor(Color.WHITE);
            c.drawBitmap(img, null, new RectF(0, 0, dw, dh), new Paint(Paint.FILTER_BITMAP_FLAG));
            FaceDetector.Face[] faces = new FaceDetector.Face[4];
            int n = new FaceDetector(dw, dh, faces.length).findFaces(d, faces);
            d.recycle();
            for (int i = 0; i < n; i++) {
                if (faces[i] == null || faces[i].confidence() < 0.3f) continue;
                if (faces[i].eyesDistance() > eyeDist) {
                    eyeDist = faces[i].eyesDistance();
                    PointF p = new PointF();
                    faces[i].getMidPoint(p);
                    eye = p;
                }
            }
            if (eye != null) { eye.x /= dw / (float) w; eye.y /= dh / (float) h; eyeDist /= dw / (float) w; }
        } catch (Throwable ignored) {
            eye = null;
        }
        float cw, ch, left, top;
        if (eye != null && eyeDist > 4) {
            float head = eyeDist * 3.6f;
            ch = head / HEAD[preset];
            cw = ch * a;
            top = eye.y - EYES[preset] * ch;
            left = eye.x - cw / 2;
        } else {
            if (w / (float) h > a) { ch = h; cw = h * a; } else { cw = w; ch = w / a; }
            left = (w - cw) / 2;
            top = h > ch ? Math.min((h - ch) / 2, h * 0.08f) : (h - ch) / 2;
        }
        return new float[]{left / w, top / h, (left + cw) / w, (top + ch) / h, eye != null && eyeDist > 4 ? 1 : 0};
    }

    /**
     * The preset photo: the crop (fractions of src, may reach outside it) scaled to the preset's size.
     * Outside the photo is white, or a blurred copy for the WhatsApp DP.
     */
    static Bitmap render(Bitmap src, float[] crop, int preset) {
        int W = SIZE[preset][0], H = SIZE[preset][1];
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.drawColor(Color.WHITE);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        int sw = src.getWidth(), sh = src.getHeight();
        RectF cr = new RectF(crop[0] * sw, crop[1] * sh, crop[2] * sw, crop[3] * sh);
        boolean inside = cr.left >= -0.5f && cr.top >= -0.5f && cr.right <= sw + 0.5f && cr.bottom <= sh + 0.5f;
        if ((preset == DP || preset == REEL) && !inside) {
            // Blurred fill: the photo covering the square, shrunk to a few pixels and stretched back.
            float k = Math.max(W / (float) sw, H / (float) sh);
            Bitmap tiny = Bitmap.createScaledBitmap(src, Math.max(1, sw / Math.max(1, sw / 24)), Math.max(1, sh / Math.max(1, sw / 24)), true);
            float dw = sw * k, dh = sh * k;
            c.drawBitmap(tiny, null, new RectF((W - dw) / 2, (H - dh) / 2, (W + dw) / 2, (H + dh) / 2), p);
            tiny.recycle();
            c.drawColor(0x33000000);
        }
        Matrix m = new Matrix();
        m.setRectToRect(cr, new RectF(0, 0, W, H), Matrix.ScaleToFit.FILL);
        c.drawBitmap(src, m, p);
        return out;
    }

    /** A 6 × 4 in (1800 × 1200 px at 300 dpi) sheet with as many copies as fit, with light cutting lines. */
    static Bitmap sheet(Bitmap photo, int[] count) {
        int W = 1800, H = 1200, pw = photo.getWidth(), ph = photo.getHeight();
        int best = -1, bc = 0, br = 0, bg = 0;
        for (int g : new int[]{36, 0}) {
            int cols = (W - g) / (pw + g), rows = (H - g) / (ph + g);
            if (g == 0) { cols = W / pw; rows = H / ph; }
            if (cols * rows > best) { best = cols * rows; bc = cols; br = rows; bg = g; }
        }
        Bitmap s = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(s);
        c.drawColor(Color.WHITE);
        Paint line = new Paint();
        line.setColor(0xFFBDBDBD);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2);
        int totW = bc * pw + (bc - 1) * bg, totH = br * ph + (br - 1) * bg;
        int x0 = (W - totW) / 2, y0 = (H - totH) / 2;
        for (int r = 0; r < br; r++)
            for (int k = 0; k < bc; k++) {
                int x = x0 + k * (pw + bg), y = y0 + r * (ph + bg);
                c.drawBitmap(photo, x, y, null);
                c.drawRect(x - 1, y - 1, x + pw + 1, y + ph + 1, line);
            }
        count[0] = bc * br;
        return s;
    }

    /** Marks a JPEG (with a JFIF header) as 300 dpi, so it prints at the right size. */
    static void dpi300(byte[] j) {
        if (j.length > 18 && (j[2] & 255) == 0xFF && (j[3] & 255) == 0xE0 && j[6] == 'J' && j[7] == 'F' && j[8] == 'I' && j[9] == 'F') {
            j[13] = 1;
            j[14] = 1; j[15] = (byte) 44;
            j[16] = 1; j[17] = (byte) 44;
        }
    }
}
