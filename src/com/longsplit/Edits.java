package com.longsplit;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import java.util.ArrayList;
import java.util.List;

/**
 * Edits drawn on top of a result: hidden areas, text, arrows and boxes. Positions are stored as
 * fractions of the image size, so the same edits fit the small preview and the full image.
 * Hidden areas are applied first (they change pixels), then text, arrows and boxes, in order.
 */
final class Edits {
    static final int HIDE = 0, TEXT = 1, ARROW = 2, BOX = 3;
    static final int PIXELATE = 0, BLUR = 1, SOLID = 2;
    static final int[] COLORS = {0xFFFFFFFF, 0xFF000000, 0xFFE53935, 0xFFFFD600};
    static final float[] TEXT_SIZE = {4f, 6f, 9f};

    static final class Op {
        int type, style, color;
        float x1, y1, x2, y2;
        String text;

        Op copy() {
            Op o = new Op();
            o.type = type; o.style = style; o.color = color;
            o.x1 = x1; o.y1 = y1; o.x2 = x2; o.y2 = y2;
            o.text = text;
            return o;
        }
    }

    static ArrayList<Op> copy(List<Op> ops) {
        ArrayList<Op> r = new ArrayList<>();
        for (Op o : ops) r.add(o.copy());
        return r;
    }

    /** One unit is 1% of the image's short side; all sizes are in units. */
    static float unit(int w, int h) { return Math.max(1f, Math.min(w, h) / 100f); }

    static void apply(Bitmap b, List<Op> ops) {
        for (Op o : ops) if (o.type == HIDE) hide(b, o);
        Canvas c = new Canvas(b);
        for (Op o : ops) if (o.type != HIDE) drawVector(c, o, b.getWidth(), b.getHeight());
    }

    static Rect rect(Op o, int w, int h) {
        Rect r = new Rect(Math.round(Math.min(o.x1, o.x2) * w), Math.round(Math.min(o.y1, o.y2) * h),
                Math.round(Math.max(o.x1, o.x2) * w), Math.round(Math.max(o.y1, o.y2) * h));
        if (!r.intersect(0, 0, w, h)) r.setEmpty();
        return r;
    }

    /**
     * Hides an area for good. Pixelate replaces each big block with its average colour; Blur spreads
     * those block averages smoothly, so nothing finer than a block survives; Solid fills it.
     */
    static void hide(Bitmap b, Op o) {
        int W = b.getWidth(), H = b.getHeight();
        Rect r = rect(o, W, H);
        if (r.isEmpty()) return;
        Canvas c = new Canvas(b);
        Paint p = new Paint();
        if (o.style == SOLID) {
            p.setColor(0xFF000000);
            c.drawRect(r, p);
            return;
        }
        float u = unit(W, H);
        int rw = r.width(), rh = r.height();
        int block = Math.max(6, Math.round(Math.max(u * 3f, Math.min(rw, rh) / 4f)));
        int bw = (rw + block - 1) / block, bh = (rh + block - 1) / block;
        long[] sr = new long[bw * bh], sg = new long[bw * bh], sb = new long[bw * bh], n = new long[bw * bh];
        int[] row = new int[rw];
        for (int y = 0; y < rh; y++) {
            b.getPixels(row, 0, rw, r.left, r.top + y, rw, 1);
            int by = y / block;
            for (int x = 0; x < rw; x++) {
                int i = by * bw + x / block, px = row[x];
                sr[i] += (px >> 16) & 255; sg[i] += (px >> 8) & 255; sb[i] += px & 255; n[i]++;
            }
        }
        int[] avg = new int[bw * bh];
        for (int i = 0; i < avg.length; i++)
            avg[i] = n[i] == 0 ? 0xFF000000 : 0xFF000000 | (int) (sr[i] / n[i]) << 16 | (int) (sg[i] / n[i]) << 8 | (int) (sb[i] / n[i]);
        if (o.style == BLUR) {
            Bitmap small = Bitmap.createBitmap(avg, bw, bh, Bitmap.Config.ARGB_8888);
            Bitmap big = Bitmap.createScaledBitmap(small, rw, rh, true);
            c.drawBitmap(big, r.left, r.top, null);
            small.recycle();
            if (big != small) big.recycle();
            return;
        }
        for (int by = 0; by < bh; by++)
            for (int bx = 0; bx < bw; bx++) {
                p.setColor(avg[by * bw + bx]);
                c.drawRect(r.left + bx * block, r.top + by * block, Math.min(r.right, r.left + (bx + 1) * block),
                        Math.min(r.bottom, r.top + (by + 1) * block), p);
            }
    }

    static int contrast(int color) {
        int l = (((color >> 16) & 255) * 77 + ((color >> 8) & 255) * 150 + (color & 255) * 29) >> 8;
        return l > 140 ? 0xFF000000 : 0xFFFFFFFF;
    }

    private static Paint textPaint(Op o, int w, int h) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        p.setTextSize(unit(w, h) * TEXT_SIZE[Math.max(0, Math.min(2, o.style))]);
        return p;
    }

    /** Where a text edit sits, in image pixels. Its position is the centre of the text. */
    static RectF textBounds(Op o, int w, int h) {
        Paint p = textPaint(o, w, h);
        float tw = p.measureText(o.text == null ? "" : o.text), ts = p.getTextSize();
        float cx = o.x1 * w, cy = o.y1 * h;
        return new RectF(cx - tw / 2 - ts * 0.2f, cy - ts * 0.65f, cx + tw / 2 + ts * 0.2f, cy + ts * 0.65f);
    }

    static void drawVector(Canvas c, Op o, int w, int h) {
        float u = unit(w, h);
        int color = COLORS[Math.max(0, Math.min(COLORS.length - 1, o.color))];
        if (o.type == TEXT) {
            if (o.text == null || o.text.isEmpty()) return;
            Paint p = textPaint(o, w, h);
            float tw = p.measureText(o.text), ts = p.getTextSize();
            float x = o.x1 * w - tw / 2, y = o.y1 * h + ts * 0.35f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(ts * 0.16f);
            p.setColor(contrast(color));
            c.drawText(o.text, x, y, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            c.drawText(o.text, x, y, p);
        } else if (o.type == BOX) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(u * 0.9f);
            p.setColor(color);
            RectF r = new RectF(Math.min(o.x1, o.x2) * w, Math.min(o.y1, o.y2) * h, Math.max(o.x1, o.x2) * w, Math.max(o.y1, o.y2) * h);
            c.drawRoundRect(r, u, u, p);
        } else if (o.type == ARROW) {
            float x1 = o.x1 * w, y1 = o.y1 * h, x2 = o.x2 * w, y2 = o.y2 * h;
            float len = (float) Math.hypot(x2 - x1, y2 - y1);
            if (len < 1) return;
            float sw = u * 1.1f, head = Math.min(len * 0.6f, u * 5f);
            float dx = (x2 - x1) / len, dy = (y2 - y1) / len;
            float bx = x2 - dx * head, by = y2 - dy * head;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(color);
            p.setStrokeWidth(sw);
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(x1, y1, bx + dx * sw, by + dy * sw, p);
            Path t = new Path();
            t.moveTo(x2, y2);
            t.lineTo(bx - dy * head * 0.55f, by + dx * head * 0.55f);
            t.lineTo(bx + dy * head * 0.55f, by - dx * head * 0.55f);
            t.close();
            p.setStyle(Paint.Style.FILL);
            c.drawPath(t, p);
        }
    }
}
