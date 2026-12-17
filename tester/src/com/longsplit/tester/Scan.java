package com.longsplit.tester;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;

/**
 * Document scan clean-up: find the page's corners in a photo, straighten it, and make it look like a scan.
 * Corners are fractions of the photo, in the order top-left, top-right, bottom-right, bottom-left.
 */
final class Scan {
    static final int BW = 0, GREY = 1, COLOUR = 2;
    static final float[] WHOLE = {0.02f, 0.02f, 0.98f, 0.02f, 0.98f, 0.98f, 0.02f, 0.98f};

    private Scan() { }

    static int lum(int c) { return (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8; }

    /**
     * The page: the largest bright area, against a darker background. Its corners are its extreme points
     * along the two diagonals. Falls back to the whole photo (slightly inset) when nothing clear is found.
     */
    static float[] detect(Bitmap photo) {
        int W = photo.getWidth(), H = photo.getHeight();
        float s = Math.min(1f, 800f / Math.max(W, H));
        int w = Math.max(8, Math.round(W * s)), h = Math.max(8, Math.round(H * s));
        Bitmap small = Bitmap.createScaledBitmap(photo, w, h, true);
        int[] px = new int[w * h];
        small.getPixels(px, 0, w, 0, 0, w, h);
        if (small != photo) small.recycle();
        int[] g = new int[w * h];
        for (int i = 0; i < px.length; i++) g[i] = lum(px[i]);
        g = boxBlur(g, w, h, 2);
        // Otsu threshold.
        int[] hist = new int[256];
        for (int v : g) hist[v]++;
        int t = otsu(hist, g.length);
        // Largest bright component (4-connected).
        int[] label = new int[w * h];
        int[] queue = new int[w * h];
        int best = -1, bestSize = 0, next = 1;
        for (int i = 0; i < g.length; i++) {
            if (g[i] <= t || label[i] != 0) continue;
            int head = 0, tail = 0, size = 0;
            queue[tail++] = i;
            label[i] = next;
            while (head < tail) {
                int k = queue[head++], x = k % w, y = k / w;
                size++;
                if (x > 0 && label[k - 1] == 0 && g[k - 1] > t) { label[k - 1] = next; queue[tail++] = k - 1; }
                if (x < w - 1 && label[k + 1] == 0 && g[k + 1] > t) { label[k + 1] = next; queue[tail++] = k + 1; }
                if (y > 0 && label[k - w] == 0 && g[k - w] > t) { label[k - w] = next; queue[tail++] = k - w; }
                if (y < h - 1 && label[k + w] == 0 && g[k + w] > t) { label[k + w] = next; queue[tail++] = k + w; }
            }
            if (size > bestSize) { bestSize = size; best = next; }
            next++;
        }
        if (best < 0 || bestSize < 0.12 * w * h || bestSize > 0.985 * w * h) return WHOLE.clone();
        int tl = -1, tr = -1, br = -1, bl = -1;
        long minS = Long.MAX_VALUE, maxS = Long.MIN_VALUE, minD = Long.MAX_VALUE, maxD = Long.MIN_VALUE;
        for (int i = 0; i < label.length; i++) {
            if (label[i] != best) continue;
            int x = i % w, y = i / w;
            long sum = x + y, dif = x - y;
            if (sum < minS) { minS = sum; tl = i; }
            if (sum > maxS) { maxS = sum; br = i; }
            if (dif > maxD) { maxD = dif; tr = i; }
            if (dif < minD) { minD = dif; bl = i; }
        }
        float[] c = {tl % w, tl / w, tr % w, tr / w, br % w, br / w, bl % w, bl / w};
        // Sanity: a convex quadrilateral covering a fair part of the photo.
        if (!convex(c) || area(c) < 0.1 * w * h) return WHOLE.clone();
        // Pull each corner a little towards the middle, off the background's edge.
        float cx = (c[0] + c[2] + c[4] + c[6]) / 4, cy = (c[1] + c[3] + c[5] + c[7]) / 4;
        for (int i = 0; i < 8; i += 2) {
            c[i] += (cx - c[i]) * 0.008f;
            c[i + 1] += (cy - c[i + 1]) * 0.008f;
            c[i] /= w;
            c[i + 1] /= h;
        }
        return c;
    }

    static int otsu(int[] hist, int total) {
        double sum = 0;
        for (int i = 0; i < 256; i++) sum += i * (double) hist[i];
        double sumB = 0, best = -1;
        int wB = 0, t = 127;
        for (int i = 0; i < 256; i++) {
            wB += hist[i];
            if (wB == 0) continue;
            int wF = total - wB;
            if (wF == 0) break;
            sumB += i * (double) hist[i];
            double mB = sumB / wB, mF = (sum - sumB) / wF, between = (double) wB * wF * (mB - mF) * (mB - mF);
            if (between > best) { best = between; t = i; }
        }
        return t;
    }

    static boolean convex(float[] c) {
        int sign = 0;
        for (int i = 0; i < 4; i++) {
            float ax = c[2 * i], ay = c[2 * i + 1], bx = c[(2 * i + 2) % 8], by = c[(2 * i + 3) % 8], cx = c[(2 * i + 4) % 8], cy = c[(2 * i + 5) % 8];
            float z = (bx - ax) * (cy - by) - (by - ay) * (cx - bx);
            int sg = z > 0 ? 1 : z < 0 ? -1 : 0;
            if (sg == 0) return false;
            if (sign == 0) sign = sg; else if (sg != sign) return false;
        }
        return true;
    }

    static float area(float[] c) {
        float a = 0;
        for (int i = 0; i < 4; i++) a += c[2 * i] * c[(2 * i + 3) % 8] - c[(2 * i + 2) % 8] * c[2 * i + 1];
        return Math.abs(a) / 2;
    }

    private static int[] boxBlur(int[] g, int w, int h, int r) {
        int[] tmp = new int[g.length], out = new int[g.length];
        for (int y = 0; y < h; y++) {
            int acc = 0, n = 0;
            for (int x = -r; x < w + r; x++) {
                if (x + r < w && x + r >= 0) { acc += g[y * w + x + r]; n++; }
                if (x - r - 1 >= 0 && x - r - 1 < w) { acc -= g[y * w + x - r - 1]; n--; }
                if (x >= 0 && x < w) tmp[y * w + x] = acc / Math.max(1, n);
            }
        }
        for (int x = 0; x < w; x++) {
            int acc = 0, n = 0;
            for (int y = -r; y < h + r; y++) {
                if (y + r < h && y + r >= 0) { acc += tmp[(y + r) * w + x]; n++; }
                if (y - r - 1 >= 0 && y - r - 1 < h) { acc -= tmp[(y - r - 1) * w + x]; n--; }
                if (y >= 0 && y < h) out[y * w + x] = acc / Math.max(1, n);
            }
        }
        return out;
    }

    /** The page straightened to a rectangle of its own proportions (long side at most maxLong), then turned quarter × 90°. */
    static Bitmap warp(Bitmap src, float[] c, int quarter, int maxLong) {
        int W = src.getWidth(), H = src.getHeight();
        float[] p = new float[8];
        for (int i = 0; i < 8; i += 2) { p[i] = c[i] * W; p[i + 1] = c[i + 1] * H; }
        double top = Math.hypot(p[2] - p[0], p[3] - p[1]), bot = Math.hypot(p[4] - p[6], p[5] - p[7]),
                left = Math.hypot(p[6] - p[0], p[7] - p[1]), right = Math.hypot(p[4] - p[2], p[5] - p[3]);
        double ow = Math.max(top, bot), oh = Math.max(left, right), k = Math.min(1, maxLong / Math.max(ow, oh));
        int w = Math.max(16, (int) Math.round(ow * k)), h = Math.max(16, (int) Math.round(oh * k));
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(Color.WHITE);
        Matrix m = new Matrix();
        m.setPolyToPoly(p, 0, new float[]{0, 0, w, 0, w, h, 0, h}, 0, 4);
        cv.drawBitmap(src, m, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        if (quarter % 4 == 0) return out;
        Matrix r = new Matrix();
        r.postRotate(90 * (quarter % 4));
        Bitmap rot = Bitmap.createBitmap(out, 0, 0, w, h, r, true);
        if (rot != out) out.recycle();
        return rot;
    }

    /**
     * Makes the page look scanned. The paper's brightness is estimated over the page (a max filter on a coarse
     * grid, smoothed), and each pixel is divided by it, which evens out shadows and tints. Then:
     * B&W thresholds to pure black and white; Grey stretches the contrast; Colour keeps colour, white-balanced.
     */
    static void clean(Bitmap b, int mode) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int cell = Math.max(8, Math.max(w, h) / 48);
        int gw = (w + cell - 1) / cell, gh = (h + cell - 1) / cell;
        // Paper level per cell and channel: a high percentile, so text does not pull it down.
        float[][] bg = new float[3][gw * gh];
        int[] hr = new int[256], hg = new int[256], hb = new int[256];
        for (int gy = 0; gy < gh; gy++)
            for (int gx = 0; gx < gw; gx++) {
                java.util.Arrays.fill(hr, 0);
                java.util.Arrays.fill(hg, 0);
                java.util.Arrays.fill(hb, 0);
                int n = 0;
                for (int y = gy * cell; y < Math.min(h, gy * cell + cell); y += 2)
                    for (int x = gx * cell; x < Math.min(w, gx * cell + cell); x += 2) {
                        int c = px[y * w + x];
                        hr[(c >> 16) & 255]++;
                        hg[(c >> 8) & 255]++;
                        hb[c & 255]++;
                        n++;
                    }
                bg[0][gy * gw + gx] = pct(hr, n, 0.9f);
                bg[1][gy * gw + gx] = pct(hg, n, 0.9f);
                bg[2][gy * gw + gx] = pct(hb, n, 0.9f);
            }
        for (int ch = 0; ch < 3; ch++) bg[ch] = smooth(dilate(bg[ch], gw, gh), gw, gh);
        // Normalise.
        for (int y = 0; y < h; y++) {
            float fy = Math.max(0, Math.min(gh - 1.001f, (y + 0.5f) / cell - 0.5f));
            int y0 = (int) fy;
            float ty = fy - y0;
            for (int x = 0; x < w; x++) {
                float fx = Math.max(0, Math.min(gw - 1.001f, (x + 0.5f) / cell - 0.5f));
                int x0 = (int) fx;
                float tx = fx - x0;
                int i00 = y0 * gw + x0, i01 = i00 + 1 < gw * gh && x0 + 1 < gw ? i00 + 1 : i00,
                        i10 = y0 + 1 < gh ? i00 + gw : i00, i11 = y0 + 1 < gh && x0 + 1 < gw ? i00 + gw + 1 : i10;
                int c = px[y * w + x], out = 0;
                for (int ch = 0; ch < 3; ch++) {
                    float[] g = bg[ch];
                    float level = (g[i00] * (1 - tx) + g[i01] * tx) * (1 - ty) + (g[i10] * (1 - tx) + g[i11] * tx) * ty;
                    int v = (c >> (16 - 8 * ch)) & 255;
                    int nv = (int) Math.min(255, v * 255f / Math.max(24, level));
                    out |= nv << (16 - 8 * ch);
                }
                px[y * w + x] = out;
            }
        }
        if (mode == BW) {
            for (int i = 0; i < px.length; i++) px[i] = lum(px[i]) < 165 ? 0xFF000000 : 0xFFFFFFFF;
        } else if (mode == GREY) {
            int[] hist = new int[256];
            for (int i = 0; i < px.length; i += 3) hist[lum(px[i])]++;
            int lo = (int) pct(hist, (px.length + 2) / 3, 0.01f);
            for (int i = 0; i < px.length; i++) {
                int v = lum(px[i]);
                v = Math.max(0, Math.min(255, (v - lo) * 255 / Math.max(1, 245 - lo)));
                px[i] = 0xFF000000 | v << 16 | v << 8 | v;
            }
        } else {
            int[] hist = new int[256];
            for (int i = 0; i < px.length; i += 3) hist[lum(px[i])]++;
            int lo = (int) (pct(hist, (px.length + 2) / 3, 0.01f) * 0.6f);
            for (int i = 0; i < px.length; i++) {
                int c = px[i], out = 0xFF000000;
                for (int ch = 0; ch < 3; ch++) {
                    int v = (c >> (16 - 8 * ch)) & 255;
                    v = Math.max(0, Math.min(255, (v - lo) * 255 / Math.max(1, 250 - lo)));
                    out |= v << (16 - 8 * ch);
                }
                px[i] = out;
            }
        }
        b.setPixels(px, 0, w, 0, 0, w, h);
    }

    private static float pct(int[] hist, int n, float q) {
        int want = (int) (n * q), acc = 0;
        for (int i = 0; i < 256; i++) { acc += hist[i]; if (acc > want) return i; }
        return 255;
    }

    private static float[] dilate(float[] g, int w, int h) {
        float[] o = new float[g.length];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                float m = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx >= 0 && yy >= 0 && xx < w && yy < h) m = Math.max(m, g[yy * w + xx]);
                    }
                o[y * w + x] = m;
            }
        return o;
    }

    private static float[] smooth(float[] g, int w, int h) {
        float[] o = new float[g.length];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                float s = 0;
                int n = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx >= 0 && yy >= 0 && xx < w && yy < h) { s += g[yy * w + xx]; n++; }
                    }
                o[y * w + x] = s / n;
            }
        return o;
    }

    /** Black-and-white page as 1-bit rows (1 = white), deflated, for a DeviceGray image. */
    static byte[] packBits(Bitmap b) throws java.io.IOException {
        int w = b.getWidth(), h = b.getHeight(), rb = (w + 7) / 8;
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
        java.util.zip.Deflater d = new java.util.zip.Deflater(9);
        try (java.util.zip.DeflaterOutputStream z = new java.util.zip.DeflaterOutputStream(o, d, 1 << 16)) {
            int[] row = new int[w];
            byte[] bits = new byte[rb];
            for (int y = 0; y < h; y++) {
                b.getPixels(row, 0, w, 0, y, w, 1);
                java.util.Arrays.fill(bits, (byte) 0);
                for (int x = 0; x < w; x++) if (lum(row[x]) >= 128) bits[x >> 3] |= (byte) (0x80 >> (x & 7));
                z.write(bits);
            }
        }
        d.end();
        return o.toByteArray();
    }
}
