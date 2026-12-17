package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/**
 * Crop, rotate, flip: the turned photo, straightened by a small angle, with a crop box on top.
 * Drag a corner to resize the box, or inside it to move it. The box is kept as fractions of the photo.
 */
final class CropView extends View {
    private Bitmap img;
    float angle;
    /** Width / height in pixels the box must keep, or 0 for free. */
    private float ratio;
    final float[] crop = {0, 0, 1, 1};
    private final float d;
    private final int accent;
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), shade = new Paint(),
            line = new Paint(Paint.ANTI_ALIAS_FLAG), grid = new Paint(), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame = new RectF();
    private int drag = -1; // 0-3 corners, 4 = move
    private float lx, ly;

    CropView(Context ctx, Bitmap img, int accent) {
        super(ctx);
        this.img = img;
        this.accent = accent;
        d = ctx.getResources().getDisplayMetrics().density;
        shade.setColor(0x99000000);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2 * d);
        line.setColor(0xFFFFFFFF);
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(Math.max(1, d * 0.7f));
        grid.setColor(0x66FFFFFF);
        dot.setColor(accent);
    }

    void setImage(Bitmap b) { img = b; invalidate(); }

    /** Sets the box's shape (0 = free) and makes it the biggest centred box of that shape. */
    void setRatio(float r, boolean resetBox) {
        ratio = r;
        if (r > 0 && resetBox) {
            float iw = img.getWidth(), ih = img.getHeight();
            float bw = iw, bh = iw / r;
            if (bh > ih) { bh = ih; bw = ih * r; }
            crop[0] = (1 - bw / iw) / 2;
            crop[2] = 1 - crop[0];
            crop[1] = (1 - bh / ih) / 2;
            crop[3] = 1 - crop[1];
        } else if (resetBox) { crop[0] = crop[1] = 0; crop[2] = crop[3] = 1; }
        invalidate();
    }

    private void fit() {
        float m = 22 * d;
        float s = Math.min((getWidth() - 2 * m) / img.getWidth(), (getHeight() - 2 * m) / img.getHeight());
        float w = img.getWidth() * s, h = img.getHeight() * s;
        frame.set((getWidth() - w) / 2, (getHeight() - h) / 2, (getWidth() + w) / 2, (getHeight() + h) / 2);
    }

    private RectF box() {
        return new RectF(frame.left + crop[0] * frame.width(), frame.top + crop[1] * frame.height(),
                frame.left + crop[2] * frame.width(), frame.top + crop[3] * frame.height());
    }

    @Override
    protected void onDraw(Canvas c) {
        fit();
        c.save();
        c.clipRect(frame);
        Matrix m = EditTools.straighten(img.getWidth(), img.getHeight(), angle);
        m.postScale(frame.width() / img.getWidth(), frame.height() / img.getHeight());
        m.postTranslate(frame.left, frame.top);
        c.drawBitmap(img, m, pic);
        c.restore();
        RectF b = box();
        Path out = new Path();
        out.setFillType(Path.FillType.EVEN_ODD);
        out.addRect(frame, Path.Direction.CW);
        out.addRect(b, Path.Direction.CW);
        c.drawPath(out, shade);
        for (int i = 1; i < 3; i++) {
            float x = b.left + b.width() * i / 3, y = b.top + b.height() * i / 3;
            c.drawLine(x, b.top, x, b.bottom, grid);
            c.drawLine(b.left, y, b.right, y, grid);
        }
        c.drawRect(b, line);
        float r = 7 * d;
        for (float[] p : new float[][]{{b.left, b.top}, {b.right, b.top}, {b.left, b.bottom}, {b.right, b.bottom}}) {
            dot.setColor(0xFFFFFFFF);
            c.drawCircle(p[0], p[1], r + 2.5f * d, dot);
            dot.setColor(accent);
            c.drawCircle(p[0], p[1], r, dot);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                RectF b = box();
                float[][] cs = {{b.left, b.top}, {b.right, b.top}, {b.left, b.bottom}, {b.right, b.bottom}};
                drag = -1;
                float best = 40 * d;
                for (int i = 0; i < 4; i++) {
                    float dist = (float) Math.hypot(x - cs[i][0], y - cs[i][1]);
                    if (dist < best) { best = dist; drag = i; }
                }
                if (drag < 0 && b.contains(x, y)) drag = 4;
                lx = x;
                ly = y;
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (drag < 0) return true;
                float dx = (x - lx) / frame.width(), dy = (y - ly) / frame.height();
                lx = x;
                ly = y;
                if (drag == 4) {
                    dx = Math.max(-crop[0], Math.min(1 - crop[2], dx));
                    dy = Math.max(-crop[1], Math.min(1 - crop[3], dy));
                    crop[0] += dx; crop[2] += dx; crop[1] += dy; crop[3] += dy;
                } else resize(drag, dx, dy);
                invalidate();
                return true;
            }
            default:
                drag = -1;
                return true;
        }
    }

    /** Moves one corner; with a fixed shape the opposite corner stays and the box keeps its shape. */
    private void resize(int corner, float dx, float dy) {
        boolean left = corner == 0 || corner == 2, top = corner < 2;
        float min = 0.06f;
        float[] c = crop.clone();
        if (left) c[0] = Math.max(0, Math.min(c[2] - min, c[0] + dx)); else c[2] = Math.min(1, Math.max(c[0] + min, c[2] + dx));
        if (top) c[1] = Math.max(0, Math.min(c[3] - min, c[1] + dy)); else c[3] = Math.min(1, Math.max(c[1] + min, c[3] + dy));
        if (ratio > 0) {
            float iw = img.getWidth(), ih = img.getHeight();
            float bw = (c[2] - c[0]) * iw, bh = (c[3] - c[1]) * ih;
            // Follow the larger change, then shrink to fit inside the photo.
            if (bw / bh > ratio) bh = bw / ratio; else bw = bh * ratio;
            float ax = left ? c[2] : c[0], ay = top ? c[3] : c[1];
            float maxW = (left ? ax : 1 - ax) * iw, maxH = (top ? ay : 1 - ay) * ih;
            float k = Math.min(1, Math.min(maxW / bw, maxH / bh));
            bw *= k;
            bh *= k;
            if (left) c[0] = ax - bw / iw; else c[2] = ax + bw / iw;
            if (top) c[1] = ay - bh / ih; else c[3] = ay + bh / ih;
        }
        System.arraycopy(c, 0, crop, 0, 4);
    }
}
