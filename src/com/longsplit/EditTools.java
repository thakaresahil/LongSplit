package com.longsplit;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.media.FaceDetector;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;

/** The 2.0 Edit tools, without UI: crop/rotate/flip, adjust, filters, blur faces, border, clean. */
final class EditTools {
    private EditTools() { }

    // ===================== Crop, rotate, flip =====================
    /** Turns by quarter turns (clockwise) and mirrors left-right. */
    static Bitmap turn(Bitmap b, int quarter, boolean flip) {
        if (quarter % 4 == 0 && !flip) return b;
        Matrix m = new Matrix();
        if (flip) m.postScale(-1, 1);
        m.postRotate(90 * (quarter % 4));
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    /** How much a w × h picture turned by deg must grow so it still covers its own frame (no empty corners). */
    static float fill(int w, int h, float deg) {
        double a = Math.toRadians(Math.abs(deg)), c = Math.cos(a), s = Math.sin(a);
        return (float) Math.max((w * c + h * s) / w, (w * s + h * c) / h);
    }

    /** Maps the turned picture (w × h, straightened by deg) into its frame. */
    static Matrix straighten(int w, int h, float deg) {
        Matrix m = new Matrix();
        float f = fill(w, h, deg);
        m.postTranslate(-w / 2f, -h / 2f);
        m.postRotate(deg);
        m.postScale(f, f);
        m.postTranslate(w / 2f, h / 2f);
        return m;
    }

    /** The straightened picture cut to crop (fractions of the frame). The source may be recycled. */
    static Bitmap crop(Bitmap t, float deg, float[] crop) {
        int w = t.getWidth(), h = t.getHeight();
        int L = Math.round(crop[0] * w), T = Math.round(crop[1] * h);
        int cw = Math.max(1, Math.round((crop[2] - crop[0]) * w)), ch = Math.max(1, Math.round((crop[3] - crop[1]) * h));
        cw = Math.min(cw, w - Math.max(0, L));
        ch = Math.min(ch, h - Math.max(0, T));
        if (Math.abs(deg) < 0.05f) {
            Bitmap r = Bitmap.createBitmap(t, Math.max(0, L), Math.max(0, T), Math.max(1, cw), Math.max(1, ch));
            return r;
        }
        Bitmap out = Bitmap.createBitmap(Math.max(1, cw), Math.max(1, ch), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Matrix m = straighten(w, h, deg);
        m.postTranslate(-L, -T);
        c.drawBitmap(t, m, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        return out;
    }

    // ===================== Adjust and filters =====================
    /** Brightness, contrast, warmth and saturation, each -100..100 (0 = unchanged). */
    static ColorMatrix adjust(int bright, int contrast, int warm, int sat) {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(Math.max(0, 1 + sat / 100f));
        float c = 1 + contrast / 100f * (contrast > 0 ? 0.8f : 0.6f);
        float t = 128 * (1 - c) + bright * 1.2f;
        ColorMatrix k = new ColorMatrix(new float[]{c, 0, 0, 0, t, 0, c, 0, 0, t, 0, 0, c, 0, t, 0, 0, 0, 1, 0});
        m.postConcat(k);
        float w = warm / 100f * 28;
        m.postConcat(new ColorMatrix(new float[]{1, 0, 0, 0, w, 0, 1, 0, 0, w * 0.2f, 0, 0, 1, 0, -w, 0, 0, 0, 1, 0}));
        return m;
    }

    static final String[] LOOKS = {"Original", "Warm film", "Cool fade", "Classic B&W", "Vintage", "Vivid"};
    static final String[] LOOK_CHIPS = {"None", "Warm", "Fade", "B&W", "Vintage", "Vivid"};

    /** A film look at strength 0..1: its colour matrix (mixed with no change) and how dark the edges get. */
    static ColorMatrix look(int i, float k) {
        ColorMatrix m;
        switch (i) {
            case 1: m = fade(adjust(4, 10, 45, -8), 14); break;
            case 2: m = fade(adjust(4, -12, -40, -20), 30); break;
            case 3: { m = new ColorMatrix(); m.setSaturation(0); m.postConcat(adjust(0, 22, 0, 0)); break; }
            case 4: {
                m = new ColorMatrix();
                m.setSaturation(0.35f);
                m.postConcat(new ColorMatrix(new float[]{1.06f, 0.06f, 0, 0, 14, 0.04f, 0.98f, 0, 0, 6, 0, 0.05f, 0.82f, 0, -6, 0, 0, 0, 1, 0}));
                m = fade(m, 26);
                break;
            }
            case 5: m = adjust(2, 14, 6, 38); break;
            default: return new ColorMatrix();
        }
        float[] a = m.getArray(), id = new ColorMatrix().getArray(), r = new float[20];
        for (int j = 0; j < 20; j++) r[j] = id[j] + (a[j] - id[j]) * k;
        return new ColorMatrix(r);
    }

    static float vignette(int i, float k) { return new float[]{0, 0.28f, 0.12f, 0.35f, 0.4f, 0.15f}[i] * k; }

    /** Lifts the blacks (a faded film look). */
    private static ColorMatrix fade(ColorMatrix m, float lift) {
        float s = (255 - lift) / 255f;
        m.postConcat(new ColorMatrix(new float[]{s, 0, 0, 0, lift, 0, s, 0, 0, lift, 0, 0, s, 0, lift, 0, 0, 0, 1, 0}));
        return m;
    }

    /** A new picture with the colour matrix and darker edges (vignette 0..1). */
    static Bitmap color(Bitmap src, ColorMatrix cm, float vig) {
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new ColorMatrixColorFilter(cm));
        c.drawBitmap(src, 0, 0, p);
        vignette(c, out.getWidth(), out.getHeight(), vig);
        return out;
    }

    static void vignette(Canvas c, int w, int h, float vig) {
        if (vig <= 0.001f) return;
        float r = (float) Math.hypot(w, h) / 2;
        Paint v = new Paint(Paint.ANTI_ALIAS_FLAG);
        int a = Math.round(255 * Math.min(1, vig));
        v.setShader(new RadialGradient(w / 2f, h / 2f, r, new int[]{0, 0, a << 24}, new float[]{0, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, v);
    }

    // ===================== Tap to blur =====================
    /** Boxes over the faces Android's built-in detector finds, as blur edits (fractions of the picture). */
    static ArrayList<Edits.Op> faces(Bitmap img) {
        ArrayList<Edits.Op> r = new ArrayList<>();
        try {
            int w = img.getWidth(), h = img.getHeight();
            float s = Math.min(1f, 900f / Math.max(w, h));
            int dw = Math.max(2, ((int) (w * s)) & ~1), dh = Math.max(2, (int) (h * s));
            Bitmap d = Bitmap.createBitmap(dw, dh, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(d);
            c.drawColor(Color.WHITE);
            c.drawBitmap(img, null, new RectF(0, 0, dw, dh), new Paint(Paint.FILTER_BITMAP_FLAG));
            FaceDetector.Face[] f = new FaceDetector.Face[12];
            int n = new FaceDetector(dw, dh, f.length).findFaces(d, f);
            d.recycle();
            for (int i = 0; i < n; i++) {
                if (f[i] == null || f[i].confidence() < 0.3f) continue;
                PointF p = new PointF();
                f[i].getMidPoint(p);
                float e = f[i].eyesDistance();
                Edits.Op o = new Edits.Op();
                o.type = Edits.HIDE;
                o.style = Edits.BLUR;
                o.x1 = Math.max(0, (p.x - e * 1.4f) / dw);
                o.x2 = Math.min(1, (p.x + e * 1.4f) / dw);
                o.y1 = Math.max(0, (p.y - e * 1.5f) / dh);
                o.y2 = Math.min(1, (p.y + e * 2.1f) / dh);
                r.add(o);
            }
        } catch (Throwable ignored) { }
        return r;
    }

    // ===================== Border and corners =====================
    static final float[] PAD = {0, 0.03f, 0.06f, 0.10f}, CORNER = {0, 0.03f, 0.07f, 0.5f};
    static final int[] BORDER_COLORS = {Color.WHITE, Color.BLACK, 0xFFF3EBDD, 0};
    /** Shapes the result can be padded out to (0 = keep the photo's own shape). */
    static final float[] SHAPES = {0, 1f, 4 / 5f, 9 / 16f};

    /** The photo on a coloured (or blurred-photo) background with padding, rounded corners and an optional shape. */
    static Bitmap border(Bitmap src, int pad, int color, int corner, int shape) {
        int w = src.getWidth(), h = src.getHeight();
        float p = PAD[pad] * Math.min(w, h);
        float W = w + 2 * p, H = h + 2 * p;
        float a = SHAPES[shape];
        if (a > 0) {
            if (W / H > a) H = W / a; else W = H * a;
        }
        Bitmap out = Bitmap.createBitmap(Math.round(W), Math.round(H), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint f = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        if (BORDER_COLORS[color] == 0) {
            float k = Math.max(W / w, H / h);
            Bitmap tiny = Bitmap.createScaledBitmap(src, 24, Math.max(1, h * 24 / w), true);
            c.drawBitmap(tiny, null, new RectF((W - w * k) / 2, (H - h * k) / 2, (W + w * k) / 2, (H + h * k) / 2), f);
            tiny.recycle();
            c.drawColor(0x22000000);
        } else c.drawColor(BORDER_COLORS[color]);
        RectF d = new RectF((W - w) / 2, (H - h) / 2, (W + w) / 2, (H + h) / 2);
        float r = CORNER[corner] * Math.min(w, h);
        if (r < 1) c.drawBitmap(src, null, d, f);
        else {
            BitmapShader sh = new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix m = new Matrix();
            m.setTranslate(d.left, d.top);
            sh.setLocalMatrix(m);
            Paint ps = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            ps.setShader(sh);
            c.drawRoundRect(d, r, r, ps);
        }
        return out;
    }

    // ===================== Clean before sharing =====================
    /**
     * A JPEG without its hidden details: keeps only what is needed to show the picture (colour profile,
     * JFIF and Adobe headers) and drops Exif (location, camera, dates), XMP, comments and anything after
     * the picture's end (extra images, motion-photo video). The pixels are copied, not re-encoded.
     * Orientation, when not normal, is written back in a tiny Exif block so the photo stays upright.
     */
    static byte[] cleanJpeg(byte[] in, int orientation) {
        if (in.length < 4 || (in[0] & 255) != 0xFF || (in[1] & 255) != 0xD8) return null;
        ByteArrayOutputStream o = new ByteArrayOutputStream(in.length);
        o.write(0xFF);
        o.write(0xD8);
        int i = 2;
        boolean wroteExif = false;
        while (i + 4 <= in.length) {
            if ((in[i] & 255) != 0xFF) return null;
            int mk = in[i + 1] & 255;
            if (mk == 0xFF) { i++; continue; }
            if (mk == 0xDA) {
                if (!wroteExif) { writeOrientation(o, orientation); wroteExif = true; }
                // Image data: copy through the end marker (FF D9); 0xFF in the data is followed by 00 or a restart marker.
                int j = i + 2;
                while (j + 1 < in.length && !((in[j] & 255) == 0xFF && (in[j + 1] & 255) == 0xD9)) j++;
                if (j + 1 < in.length) o.write(in, i, j + 2 - i);
                else { o.write(in, i, in.length - i); o.write(0xFF); o.write(0xD9); }
                return o.toByteArray();
            }
            int len = ((in[i + 2] & 255) << 8) | (in[i + 3] & 255);
            if (len < 2 || i + 2 + len > in.length) return null;
            boolean keep;
            if (mk == 0xE0 || mk == 0xEE) keep = true;                                   // JFIF, Adobe
            else if (mk == 0xE2) keep = startsWith(in, i + 4, "ICC_PROFILE");             // colour profile only, not MPF
            else keep = !(mk >= 0xE1 && mk <= 0xEF) && mk != 0xFE;                         // other APPn and comments go
            if (!wroteExif && mk != 0xE0) { writeOrientation(o, orientation); wroteExif = true; }
            if (keep) o.write(in, i, 2 + len);
            i += 2 + len;
        }
        return null;
    }

    private static boolean startsWith(byte[] b, int at, String s) {
        if (at + s.length() > b.length) return false;
        for (int k = 0; k < s.length(); k++) if (b[at + k] != s.charAt(k)) return false;
        return true;
    }

    /** An Exif block holding only the orientation (nothing when it is normal). */
    private static void writeOrientation(ByteArrayOutputStream o, int orientation) {
        if (orientation <= 1 || orientation > 8) return;
        byte[] b = {(byte) 0xFF, (byte) 0xE1, 0, 34, 'E', 'x', 'i', 'f', 0, 0,
                'M', 'M', 0, 42, 0, 0, 0, 8,
                0, 1,
                0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0,
                0, 0, 0, 0};
        o.write(b, 0, b.length);
    }
}
