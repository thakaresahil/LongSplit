package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * Shows the source image with its cut lines. Drag a line up or down; when let go it snaps to the
 * nearest blank row close by. Drag anywhere else to scroll.
 */
final class CutView extends View {
    private final Bitmap img;
    private final int srcH;
    final int[] cuts;
    private final boolean[] blank;
    private final int maxSeg;
    private final int accent;
    private float s = 1, offX, offY, lastY;
    private int drag = -1;
    private boolean panning;
    private final float d;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), shadow = new Paint(Paint.ANTI_ALIAS_FLAG),
            knob = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG);

    /**
     * @param img    preview of the source, any scale
     * @param srcH   height of the full source, which cuts are measured in
     * @param cuts   0, the cut rows, srcH
     * @param blank  per source row: true when the row is near blank (a good place to cut)
     * @param maxSeg longest a part may be, in source rows (0 for no limit)
     */
    CutView(Context c, Bitmap img, int srcH, int[] cuts, boolean[] blank, int maxSeg, int accent) {
        super(c);
        this.img = img;
        this.srcH = srcH;
        this.cuts = cuts;
        this.blank = blank;
        this.maxSeg = maxSeg;
        this.accent = accent;
        d = c.getResources().getDisplayMetrics().density;
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        line.setColor(accent);
        line.setStrokeWidth(3 * d);
        shadow.setColor(0x99000000);
        shadow.setStrokeWidth(7 * d);
        knob.setColor(accent);
        label.setColor(0xFFFFFFFF);
        label.setTextSize(13 * d);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setTextAlign(Paint.Align.CENTER);
    }

    void set(int[] c) {
        System.arraycopy(c, 0, cuts, 0, cuts.length);
        invalidate();
    }

    /** View pixels per source row. */
    private float k() { return s * img.getHeight() / (float) srcH; }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        int bw = img.getWidth(), bh = img.getHeight();
        float margin = 40 * d; // room for the handles on the right
        s = Math.min((w - margin) / bw, h / (float) bh);
        if (bw * s < (w - margin) * 0.6f) s = (w - margin) / bw;
        offX = (w - margin - bw * s) / 2;
        offY = bh * s <= h ? (h - bh * s) / 2 : 0;
    }

    private int lo(int i) {
        int lo = cuts[i - 1] + 8;
        if (maxSeg > 0) lo = Math.max(lo, cuts[i + 1] - maxSeg);
        return lo;
    }

    private int hi(int i) {
        int hi = cuts[i + 1] - 8;
        if (maxSeg > 0) hi = Math.min(hi, cuts[i - 1] + maxSeg);
        return hi;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                getParent().requestDisallowInterceptTouchEvent(true);
                drag = -1;
                float best = 28 * d;
                for (int i = 1; i < cuts.length - 1; i++) {
                    float dy = Math.abs(offY + cuts[i] * k() - y);
                    if (dy < best) { best = dy; drag = i; }
                }
                panning = drag < 0;
                lastY = y;
                return true;
            }
            case MotionEvent.ACTION_MOVE:
                if (drag > 0) {
                    int row = Math.round((y - offY) / k());
                    cuts[drag] = Math.max(lo(drag), Math.min(hi(drag), row));
                    autoScroll(y);
                } else if (panning) {
                    offY += y - lastY;
                    clamp();
                }
                lastY = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (drag > 0) cuts[drag] = snap(drag, cuts[drag]);
                drag = -1;
                panning = false;
                invalidate();
                return true;
        }
        return true;
    }

    private void autoScroll(float y) {
        float edge = 48 * d;
        if (y < edge) offY += 12 * d;
        else if (y > getHeight() - edge) offY -= 12 * d;
        clamp();
    }

    private void clamp() {
        float h = img.getHeight() * s;
        if (h <= getHeight()) offY = (getHeight() - h) / 2;
        else offY = Math.max(getHeight() - h, Math.min(0, offY));
    }

    /** The nearest blank row within about 32dp of the given row, if any. */
    private int snap(int i, int row) {
        int reach = Math.max(1, Math.round(32 * d / k()));
        int lo = lo(i), hi = hi(i);
        for (int r = 0; r <= reach; r++) {
            int a = row - r, b = row + r;
            if (a >= lo && a <= hi && a < blank.length && blank[a]) return a;
            if (b >= lo && b <= hi && b < blank.length && blank[b]) return b;
        }
        return row;
    }

    @Override
    protected void onDraw(Canvas c) {
        int bw = img.getWidth(), bh = img.getHeight();
        RectF dst = new RectF(offX, offY, offX + bw * s, offY + bh * s);
        c.drawBitmap(img, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
        float right = dst.right;
        for (int i = 1; i < cuts.length - 1; i++) {
            float y = offY + cuts[i] * k();
            c.drawLine(dst.left, y, right, y, shadow);
            c.drawLine(dst.left, y, right + 10 * d, y, line);
            knob.setColor(i == drag ? 0xFFFFFFFF : accent);
            c.drawCircle(right + 20 * d, y, 14 * d, knob);
            label.setColor(i == drag ? accent : 0xFFFFFFFF);
            c.drawText(String.valueOf(i), right + 20 * d, y + 5 * d, label);
        }
    }

    void release() { img.recycle(); }
}
