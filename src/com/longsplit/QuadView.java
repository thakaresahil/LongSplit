package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** The original photo with the page's 4 corners; drag a corner to move it. Corners are fractions of the photo. */
final class QuadView extends View {
    private final Bitmap img;
    final float[] c;
    private final float d;
    private final int accent;
    private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            dot = new Paint(Paint.ANTI_ALIAS_FLAG), shade = new Paint();
    private float s, ox, oy;
    private int drag = -1;
    private float lx, ly;

    QuadView(Context ctx, Bitmap img, float[] corners, int accent) {
        super(ctx);
        this.img = img;
        c = corners;
        this.accent = accent;
        d = ctx.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.5f * d);
        line.setColor(accent);
        shade.setColor(0x88000000);
    }

    private void fit() {
        float m = 16 * d;
        s = Math.min((getWidth() - 2 * m) / img.getWidth(), (getHeight() - 2 * m) / img.getHeight());
        ox = (getWidth() - img.getWidth() * s) / 2;
        oy = (getHeight() - img.getHeight() * s) / 2;
    }

    private float sx(int i) { return ox + c[2 * i] * img.getWidth() * s; }

    private float sy(int i) { return oy + c[2 * i + 1] * img.getHeight() * s; }

    @Override
    protected void onDraw(Canvas cv) {
        fit();
        RectF r = new RectF(ox, oy, ox + img.getWidth() * s, oy + img.getHeight() * s);
        cv.drawBitmap(img, null, r, pic);
        Path quad = new Path();
        quad.moveTo(sx(0), sy(0));
        for (int i = 1; i < 4; i++) quad.lineTo(sx(i), sy(i));
        quad.close();
        Path outside = new Path();
        outside.setFillType(Path.FillType.EVEN_ODD);
        outside.addRect(r, Path.Direction.CW);
        outside.addPath(quad);
        cv.drawPath(outside, shade);
        cv.drawPath(quad, line);
        for (int i = 0; i < 4; i++) {
            dot.setColor(0xFFFFFFFF);
            cv.drawCircle(sx(i), sy(i), (i == drag ? 15 : 12) * d, dot);
            dot.setColor(accent);
            cv.drawCircle(sx(i), sy(i), (i == drag ? 9 : 7) * d, dot);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                drag = -1;
                float best = 48 * d;
                for (int i = 0; i < 4; i++) {
                    float dist = (float) Math.hypot(x - sx(i), y - sy(i));
                    if (dist < best) { best = dist; drag = i; }
                }
                lx = x;
                ly = y;
                if (drag >= 0) getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drag < 0) return true;
                c[2 * drag] = Math.max(0, Math.min(1, c[2 * drag] + (x - lx) / (img.getWidth() * s)));
                c[2 * drag + 1] = Math.max(0, Math.min(1, c[2 * drag + 1] + (y - ly) / (img.getHeight() * s)));
                lx = x;
                ly = y;
                invalidate();
                return true;
            default:
                drag = -1;
                invalidate();
                return true;
        }
    }
}
