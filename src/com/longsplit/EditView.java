package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;

/**
 * The editor canvas. Shows a preview of the image with the edits on it. One finger uses the
 * current tool; two fingers scroll when the image is taller than the screen.
 */
final class EditView extends View {
    interface Host {
        void askText(float nx, float ny);
        void changed();
    }

    private final Host host;
    private final Bitmap base;
    private Bitmap shown;
    final ArrayList<Edits.Op> ops;
    int tool = Edits.HIDE, hideStyle = Edits.PIXELATE, textSize = 1, color = 2;
    /** Tap to blur: a tap adds a box there, or removes the box it lands on. */
    boolean tapAdds;

    private float s = 1, offX, offY;
    private Edits.Op draft, moving;
    private float downX, downY, lastPanY, grabDx, grabDy;
    private boolean panning, moved;
    private final Paint dashA = new Paint(Paint.ANTI_ALIAS_FLAG), dashB = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;

    EditView(Context c, Bitmap preview, ArrayList<Edits.Op> start, Host h) {
        super(c);
        host = h;
        base = preview;
        ops = start;
        density = c.getResources().getDisplayMetrics().density;
        // Drawn in software so a tall preview is never too big for a GPU texture.
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        for (Paint p : new Paint[]{dashA, dashB}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * density);
            p.setPathEffect(new DashPathEffect(new float[]{8 * density, 6 * density}, 0));
        }
        dashA.setColor(0xFFFFFFFF);
        dashB.setColor(0xFF000000);
        dashB.setPathEffect(new DashPathEffect(new float[]{8 * density, 6 * density}, 7 * density));
        rebuild();
    }

    boolean tall() { return base.getHeight() * s > getHeight() + 1; }

    private void rebuild() {
        if (shown != null && shown != base) shown.recycle();
        shown = base.copy(Bitmap.Config.ARGB_8888, true);
        for (Edits.Op o : ops) if (o.type == Edits.HIDE) Edits.hide(shown, o);
    }

    void undo() {
        if (ops.isEmpty()) return;
        Edits.Op o = ops.remove(ops.size() - 1);
        if (o.type == Edits.HIDE) rebuild();
        invalidate();
        host.changed();
    }

    void addText(String t, float nx, float ny) {
        Edits.Op o = new Edits.Op();
        o.type = Edits.TEXT;
        o.text = t;
        o.style = textSize;
        o.color = color;
        o.x1 = nx;
        o.y1 = ny;
        ops.add(o);
        invalidate();
        host.changed();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        int bw = base.getWidth(), bh = base.getHeight();
        s = Math.min(w / (float) bw, h / (float) bh);
        // A very tall image would be a thin strip: fill the width and scroll instead.
        if (bw * s < w * 0.6f) s = w / (float) bw;
        offX = (w - bw * s) / 2;
        offY = bh * s <= h ? (h - bh * s) / 2 : 0;
    }

    private void clampPan() {
        float h = base.getHeight() * s;
        if (h <= getHeight()) offY = (getHeight() - h) / 2;
        else offY = Math.max(getHeight() - h, Math.min(0, offY));
    }

    private float nx(float x) { return Math.max(0, Math.min(1, (x - offX) / s / base.getWidth())); }

    private float ny(float y) { return Math.max(0, Math.min(1, (y - offY) / s / base.getHeight())); }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_POINTER_DOWN) {
            draft = null;
            moving = null;
            panning = true;
            lastPanY = avgY(e);
            invalidate();
            return true;
        }
        if (panning) {
            if (a == MotionEvent.ACTION_MOVE) {
                float y = avgY(e);
                offY += y - lastPanY;
                lastPanY = y;
                clampPan();
                invalidate();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                panning = false;
            } else if (a == MotionEvent.ACTION_POINTER_UP) {
                lastPanY = avgYWithout(e, e.getActionIndex());
            }
            return true;
        }
        float x = e.getX(), y = e.getY();
        switch (a) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                downX = x;
                downY = y;
                moved = false;
                moving = null;
                draft = null;
                if (tool == Edits.TEXT) {
                    for (int i = ops.size() - 1; i >= 0; i--) {
                        Edits.Op o = ops.get(i);
                        if (o.type != Edits.TEXT) continue;
                        RectF r = Edits.textBounds(o, base.getWidth(), base.getHeight());
                        float ix = (x - offX) / s, iy = (y - offY) / s, pad = 12 * density / s;
                        if (ix >= r.left - pad && ix <= r.right + pad && iy >= r.top - pad && iy <= r.bottom + pad) {
                            moving = o;
                            grabDx = o.x1 - nx(x);
                            grabDy = o.y1 - ny(y);
                            break;
                        }
                    }
                } else {
                    draft = new Edits.Op();
                    draft.type = tool;
                    draft.style = tool == Edits.HIDE ? hideStyle : 0;
                    draft.color = color;
                    draft.x1 = draft.x2 = nx(x);
                    draft.y1 = draft.y2 = ny(y);
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(x - downX, y - downY) > 6 * density) moved = true;
                if (moving != null) {
                    moving.x1 = Math.max(0, Math.min(1, nx(x) + grabDx));
                    moving.y1 = Math.max(0, Math.min(1, ny(y) + grabDy));
                } else if (draft != null) {
                    draft.x2 = nx(x);
                    draft.y2 = ny(y);
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (moving != null) {
                    moving = null;
                    host.changed();
                } else if (tool == Edits.TEXT) {
                    if (!moved) host.askText(nx(x), ny(y));
                } else if (draft != null) {
                    float dw = Math.abs(draft.x2 - draft.x1) * base.getWidth() * s, dh = Math.abs(draft.y2 - draft.y1) * base.getHeight() * s;
                    boolean big = draft.type == Edits.ARROW ? Math.hypot(dw, dh) > 16 * density : dw > 8 * density && dh > 8 * density;
                    if (big) {
                        ops.add(draft);
                        if (draft.type == Edits.HIDE) Edits.hide(shown, draft);
                        host.changed();
                    } else if (tapAdds && !moved && draft.type == Edits.HIDE) tap(draft.x1, draft.y1);
                    draft = null;
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_CANCEL:
                draft = null;
                moving = null;
                invalidate();
                return true;
        }
        return true;
    }

    private void tap(float fx, float fy) {
        for (int i = ops.size() - 1; i >= 0; i--) {
            Edits.Op o = ops.get(i);
            if (o.type == Edits.HIDE && fx >= Math.min(o.x1, o.x2) && fx <= Math.max(o.x1, o.x2)
                    && fy >= Math.min(o.y1, o.y2) && fy <= Math.max(o.y1, o.y2)) {
                ops.remove(i);
                rebuild();
                host.changed();
                return;
            }
        }
        // A box about the shape of a number plate, 24% × 9% of the short side.
        float sh = Math.min(base.getWidth(), base.getHeight());
        float hw = 0.12f * sh / base.getWidth(), hh = 0.045f * sh / base.getHeight();
        Edits.Op o = new Edits.Op();
        o.type = Edits.HIDE;
        o.style = hideStyle;
        o.x1 = Math.max(0, fx - hw);
        o.x2 = Math.min(1, fx + hw);
        o.y1 = Math.max(0, fy - hh);
        o.y2 = Math.min(1, fy + hh);
        ops.add(o);
        Edits.hide(shown, o);
        host.changed();
    }

    /** Draws the boxes' outlines too (Tap to blur), so they can be seen and tapped away. */
    boolean outlines;

    private static float avgY(MotionEvent e) {
        float t = 0;
        for (int i = 0; i < e.getPointerCount(); i++) t += e.getY(i);
        return t / e.getPointerCount();
    }

    private static float avgYWithout(MotionEvent e, int skip) {
        float t = 0;
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) if (i != skip) { t += e.getY(i); n++; }
        return n == 0 ? 0 : t / n;
    }

    @Override
    protected void onDraw(Canvas c) {
        int bw = base.getWidth(), bh = base.getHeight();
        c.save();
        c.translate(offX, offY);
        c.scale(s, s);
        Paint f = new Paint(Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(shown, 0, 0, f);
        for (Edits.Op o : ops) if (o.type != Edits.HIDE) Edits.drawVector(c, o, bw, bh);
        if (draft != null && draft.type != Edits.HIDE) Edits.drawVector(c, draft, bw, bh);
        c.restore();
        if (outlines) for (Edits.Op o : ops) if (o.type == Edits.HIDE) {
            RectF r = new RectF(offX + Math.min(o.x1, o.x2) * bw * s, offY + Math.min(o.y1, o.y2) * bh * s,
                    offX + Math.max(o.x1, o.x2) * bw * s, offY + Math.max(o.y1, o.y2) * bh * s);
            c.drawRect(r, dashA);
            c.drawRect(r, dashB);
        }
        if (draft != null && draft.type == Edits.HIDE) {
            RectF r = new RectF(offX + Math.min(draft.x1, draft.x2) * bw * s, offY + Math.min(draft.y1, draft.y2) * bh * s,
                    offX + Math.max(draft.x1, draft.x2) * bw * s, offY + Math.max(draft.y1, draft.y2) * bh * s);
            c.drawRect(r, dashA);
            c.drawRect(r, dashB);
        }
    }

    void release() {
        if (shown != null && shown != base) shown.recycle();
        base.recycle();
    }
}
