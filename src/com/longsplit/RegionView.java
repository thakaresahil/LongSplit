package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;

/**
 * Zoom-in regions on the whole photo. Drag inside a region to move it, drag its corner knob to resize it
 * (always the slide's shape). Regions are kept as fractions of the photo: {l, t, r, b}.
 */
final class RegionView extends View {
    private final Bitmap img;
    final ArrayList<float[]> regions;
    private final float slideAspect; // width / height of a slide
    private final int pw, ph; // the photo's real size, for the shape
    boolean circles;
    int sel;
    private final float d;
    private final int accent;
    private final Paint img2 = new Paint(Paint.FILTER_BITMAP_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG),
            fill = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float s, ox, oy, lx, ly;
    private int drag = -1;
    private boolean resize;
    Runnable changed = () -> { };

    RegionView(Context c, Bitmap img, int pw, int ph, ArrayList<float[]> regions, float slideAspect, boolean circles, int accent) {
        super(c);
        this.img = img;
        this.pw = pw;
        this.ph = ph;
        this.regions = regions;
        this.slideAspect = slideAspect;
        this.circles = circles;
        this.accent = accent;
        d = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        txt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        txt.setTextAlign(Paint.Align.CENTER);
    }

    private void fit() {
        s = Math.min(getWidth() / (float) img.getWidth(), getHeight() / (float) img.getHeight());
        ox = (getWidth() - img.getWidth() * s) / 2;
        oy = (getHeight() - img.getHeight() * s) / 2;
    }

    private RectF onScreen(float[] r) {
        float w = img.getWidth() * s, h = img.getHeight() * s;
        return new RectF(ox + r[0] * w, oy + r[1] * h, ox + r[2] * w, oy + r[3] * h);
    }

    @Override
    protected void onDraw(Canvas c) {
        fit();
        c.drawBitmap(img, null, new RectF(ox, oy, ox + img.getWidth() * s, oy + img.getHeight() * s), img2);
        for (int i = 0; i < regions.size(); i++) {
            RectF r = onScreen(regions.get(i));
            boolean on = i == sel;
            line.setStrokeWidth((on ? 3 : 2) * d);
            line.setColor(0x99000000);
            line.setStrokeWidth((on ? 5 : 4) * d);
            if (circles) c.drawOval(r, line); else c.drawRoundRect(r, 6 * d, 6 * d, line);
            line.setStrokeWidth((on ? 3 : 2) * d);
            line.setColor(on ? accent : 0xFFFFFFFF);
            if (circles) c.drawOval(r, line); else c.drawRoundRect(r, 6 * d, 6 * d, line);
            fill.setColor(on ? accent : 0xCC1C1E24);
            c.drawCircle(r.left, r.top, 11 * d, fill);
            txt.setColor(0xFFFFFFFF);
            txt.setTextSize(13 * d);
            c.drawText(String.valueOf(i + 1), r.left, r.top + 4.5f * d, txt);
            // Resize knob.
            fill.setColor(0xFFFFFFFF);
            c.drawCircle(r.right, r.bottom, 9 * d, fill);
            fill.setColor(on ? accent : 0xFF5A6070);
            c.drawCircle(r.right, r.bottom, 5 * d, fill);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                drag = -1;
                for (int i = regions.size() - 1; i >= 0 && drag < 0; i--) {
                    RectF r = onScreen(regions.get(i));
                    if (Math.hypot(x - r.right, y - r.bottom) < 26 * d) { drag = i; resize = true; }
                }
                for (int i = regions.size() - 1; i >= 0 && drag < 0; i--) {
                    RectF r = onScreen(regions.get(i));
                    r.inset(-8 * d, -8 * d);
                    if (r.contains(x, y)) { drag = i; resize = false; }
                }
                if (drag >= 0) { sel = drag; getParent().requestDisallowInterceptTouchEvent(true); invalidate(); changed.run(); }
                lx = x;
                ly = y;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drag < 0) return true;
                float w = img.getWidth() * s, h = img.getHeight() * s;
                float[] r = regions.get(drag);
                float dx = (x - lx) / w, dy = (y - ly) / h;
                if (resize) {
                    // Width in photo pixels from the finger; height follows the slide's shape.
                    float nwPx = Math.max(pw * 0.04f, (r[2] - r[0] + dx) * pw);
                    float nhPx = nwPx / slideAspect;
                    if (r[0] * pw + nwPx > pw) { nwPx = pw - r[0] * pw; nhPx = nwPx / slideAspect; }
                    if (r[1] * ph + nhPx > ph) { nhPx = ph - r[1] * ph; nwPx = nhPx * slideAspect; }
                    r[2] = r[0] + nwPx / pw;
                    r[3] = r[1] + nhPx / ph;
                } else {
                    float rw = r[2] - r[0], rh = r[3] - r[1];
                    float nl = Math.max(0, Math.min(1 - rw, r[0] + dx)), nt = Math.max(0, Math.min(1 - rh, r[1] + dy));
                    r[0] = nl;
                    r[1] = nt;
                    r[2] = nl + rw;
                    r[3] = nt + rh;
                }
                lx = x;
                ly = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                drag = -1;
                return true;
        }
        return true;
    }
}
