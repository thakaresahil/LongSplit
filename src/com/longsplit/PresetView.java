package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Photo presets: a fixed frame of the preset's shape over the photo. Drag to move the photo, pinch to zoom.
 * Guides show where the head and eyes should be (a circle for the WhatsApp DP).
 */
final class PresetView extends View {
    private final Bitmap img;
    private final int preset;
    private final float d;
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG), shade = new Paint(), white = new Paint(),
            line = new Paint(Paint.ANTI_ALIAS_FLAG), guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** The crop as fractions of the photo: left, top, right, bottom. */
    final float[] crop = new float[4];
    private final RectF frame = new RectF();
    private final ScaleGestureDetector zoom;
    private float lx, ly;
    private int lastW, lastH;
    /** WhatsApp DP: the blurred fill shown where the photo doesn't reach, as in the result. */
    private final Bitmap blur;

    PresetView(Context ctx, Bitmap img, int preset, float[] start) {
        super(ctx);
        this.img = img;
        this.preset = preset;
        System.arraycopy(start, 0, crop, 0, 4);
        blur = preset == ImageTools.DP || preset == ImageTools.REEL ? Bitmap.createScaledBitmap(img, 24, Math.max(1, img.getHeight() * 24 / img.getWidth()), true) : null;
        d = ctx.getResources().getDisplayMetrics().density;
        shade.setColor(0xB0000000);
        white.setColor(0xFFFFFFFF);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2 * d);
        line.setColor(0xFFFFFFFF);
        guide.setStyle(Paint.Style.STROKE);
        guide.setStrokeWidth(1.6f * d);
        guide.setColor(0xFF6C7CFF);
        guide.setPathEffect(new android.graphics.DashPathEffect(new float[]{8 * d, 6 * d}, 0));
        zoom = new ScaleGestureDetector(ctx, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector g) {
                // Zooming in makes the crop smaller around the fingers' point.
                float f = 1 / g.getScaleFactor();
                float cw = crop[2] - crop[0], ch = crop[3] - crop[1];
                float nw = cw * f;
                if (nw * img.getWidth() < 40 || nw > 4) return true;
                float fx = crop[0] + cw * (g.getFocusX() - frame.left) / frame.width();
                float fy = crop[1] + ch * (g.getFocusY() - frame.top) / frame.height();
                crop[0] = fx - (fx - crop[0]) * f;
                crop[2] = fx + (crop[2] - fx) * f;
                crop[1] = fy - (fy - crop[1]) * f;
                crop[3] = fy + (crop[3] - fy) * f;
                invalidate();
                return true;
            }
        });
    }

    void set(float[] c) {
        System.arraycopy(c, 0, crop, 0, 4);
        invalidate();
    }

    private void layoutFrame() {
        if (getWidth() == lastW && getHeight() == lastH) return;
        lastW = getWidth();
        lastH = getHeight();
        float a = ImageTools.aspect(preset), m = 28 * d;
        float fw = getWidth() - 2 * m, fh = fw / a;
        if (fh > getHeight() - 2 * m) { fh = getHeight() - 2 * m; fw = fh * a; }
        frame.set((getWidth() - fw) / 2, (getHeight() - fh) / 2, (getWidth() + fw) / 2, (getHeight() + fh) / 2);
    }

    @Override
    protected void onDraw(Canvas c) {
        layoutFrame();
        float cw = crop[2] - crop[0], ch = crop[3] - crop[1];
        // Where the whole photo lands on screen.
        float pw = frame.width() / cw, ph = frame.height() / ch;
        RectF photo = new RectF(frame.left - crop[0] * pw, frame.top - crop[1] * ph, 0, 0);
        photo.right = photo.left + pw;
        photo.bottom = photo.top + ph;
        c.drawRect(frame, white);
        if (blur != null) {
            float k = Math.max(frame.width() / img.getWidth(), frame.height() / img.getHeight());
            float bw = img.getWidth() * k / 2, bh = img.getHeight() * k / 2;
            c.save();
            c.clipRect(frame);
            c.drawBitmap(blur, null, new RectF(frame.centerX() - bw, frame.centerY() - bh, frame.centerX() + bw, frame.centerY() + bh), pic);
            c.drawColor(0x33000000);
            c.restore();
        }
        c.drawBitmap(img, null, photo, pic);
        Path out = new Path();
        out.setFillType(Path.FillType.EVEN_ODD);
        out.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
        if (preset == ImageTools.DP) out.addCircle(frame.centerX(), frame.centerY(), frame.width() / 2, Path.Direction.CW);
        else out.addRect(frame, Path.Direction.CW);
        c.drawPath(out, shade);
        if (preset == ImageTools.DP) {
            c.drawCircle(frame.centerX(), frame.centerY(), frame.width() / 2, line);
            Paint thin = new Paint(line);
            thin.setStrokeWidth(d);
            thin.setColor(0x66FFFFFF);
            c.drawRect(frame, thin);
        } else c.drawRect(frame, line);
        if (preset == ImageTools.REEL) {
            // The middle 3:4 shows in the profile grid; the rest only in the Reel.
            float gh = frame.width() * 4 / 3, gt = frame.centerY() - gh / 2;
            RectF g = new RectF(frame.left, gt, frame.right, gt + gh);
            Paint dim = new Paint();
            dim.setColor(0x55000000);
            c.drawRect(frame.left, frame.top, frame.right, g.top, dim);
            c.drawRect(frame.left, g.bottom, frame.right, frame.bottom, dim);
            c.drawRect(g, guide);
            Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
            t.setColor(0xFFFFFFFF);
            t.setTextSize(12 * d);
            t.setShadowLayer(3 * d, 0, 0, 0xFF000000);
            c.drawText("Shows in your grid", g.left + 8 * d, g.top + 18 * d, t);
            return;
        }
        // Head oval and eye line where the preset wants them.
        float head = ImageTools.HEAD[preset] * frame.height(), eyes = frame.top + ImageTools.EYES[preset] * frame.height();
        float crown = eyes - 0.47f * head;
        float ow = head * 0.74f;
        c.drawOval(new RectF(frame.centerX() - ow / 2, crown, frame.centerX() + ow / 2, crown + head), guide);
        if (preset != ImageTools.DP) c.drawLine(frame.left + frame.width() * 0.12f, eyes, frame.right - frame.width() * 0.12f, eyes, guide);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        zoom.onTouchEvent(e);
        float x = e.getX(), y = e.getY();
        if (e.getPointerCount() > 1) {
            // Track the fingers' middle so panning continues smoothly after a pinch.
            x = (e.getX(0) + e.getX(1)) / 2;
            y = (e.getY(0) + e.getY(1)) / 2;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                lx = x;
                ly = y;
                if (e.getActionMasked() == MotionEvent.ACTION_POINTER_UP && e.getPointerCount() == 2) {
                    int keep = 1 - e.getActionIndex();
                    lx = e.getX(keep);
                    ly = e.getY(keep);
                }
                getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float cw = crop[2] - crop[0], ch = crop[3] - crop[1];
                float dx = -(x - lx) / frame.width() * cw, dy = -(y - ly) / frame.height() * ch;
                crop[0] += dx;
                crop[2] += dx;
                crop[1] += dy;
                crop[3] += dy;
                lx = x;
                ly = y;
                invalidate();
                return true;
            default:
                return true;
        }
    }
}
