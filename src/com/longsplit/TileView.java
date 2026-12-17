package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Grid preview for "Adjust tiles": tap a tile, then drag to move the part of the photo it shows. */
final class TileView extends View {
    interface Host { void drag(int tile, float dx, float dy); }

    private Bitmap img;
    private RectF[] tiles;
    private final Host host;
    private int sel = -1;
    private float s = 1, offX, offY, lx, ly;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG), ringDark = new Paint(Paint.ANTI_ALIAS_FLAG);

    TileView(Context c, Host h, int accent) {
        super(c);
        host = h;
        float d = c.getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3 * d);
        ring.setColor(accent);
        ringDark.setStyle(Paint.Style.STROKE);
        ringDark.setStrokeWidth(6 * d);
        ringDark.setColor(0x88000000);
    }

    /** The preview and where each tile is in it (preview pixels). */
    void set(Bitmap b, RectF[] t) {
        Bitmap old = img;
        img = b;
        tiles = t;
        fit();
        invalidate();
        if (old != null && old != b) old.recycle();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) { fit(); }

    private void fit() {
        if (img == null || getWidth() == 0) return;
        s = Math.min(getWidth() / (float) img.getWidth(), getHeight() / (float) img.getHeight());
        offX = (getWidth() - img.getWidth() * s) / 2;
        offY = (getHeight() - img.getHeight() * s) / 2;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (img == null) return true;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                float ix = (x - offX) / s, iy = (y - offY) / s;
                sel = -1;
                for (int i = 0; i < tiles.length; i++) if (tiles[i] != null && tiles[i].contains(ix, iy)) sel = i;
                lx = x;
                ly = y;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (sel >= 0) {
                    host.drag(sel, (x - lx) / s, (y - ly) / s);
                    lx = x;
                    ly = y;
                }
                return true;
        }
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (img == null) return;
        c.save();
        c.translate(offX, offY);
        c.scale(s, s);
        c.drawBitmap(img, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
        c.restore();
        if (sel >= 0 && tiles[sel] != null) {
            RectF r = tiles[sel];
            RectF v = new RectF(offX + r.left * s, offY + r.top * s, offX + r.right * s, offY + r.bottom * s);
            c.drawRect(v, ringDark);
            c.drawRect(v, ring);
        }
    }

    void release() { if (img != null) img.recycle(); img = null; }
}
