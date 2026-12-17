package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.Map;

/**
 * Numbered thumbnails in a 3-column grid. Long-press and drag to move one; tap × to remove it.
 * Sits inside a ScrollView and scrolls it while dragging near the top or bottom.
 */
final class OrderView extends View {
    interface Host { void changed(); }

    private static final int COLS = 3;
    final ArrayList<Uri> items;
    private final Map<Uri, Bitmap> thumbs;
    private final Host host;
    /** Optional: a caption on each item, cells this many times taller than wide, whole pictures instead of cropped, a tap callback. */
    Map<Uri, String> labels;
    float tall = 1f;
    boolean fit;
    java.util.function.IntConsumer tap;
    private final float d;
    private final int card, accent;
    private int dragIdx = -1;
    private float dragX, dragY, grabX, grabY, downX, downY;
    private boolean pressed;
    private final Runnable longPress = this::startDrag, scroller = this::autoScroll;
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
            xp = new Paint(Paint.ANTI_ALIAS_FLAG), img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

    OrderView(Context c, ArrayList<Uri> items, Map<Uri, Bitmap> thumbs, int card, int accent, Host h) {
        super(c);
        this.items = items;
        this.thumbs = thumbs;
        this.card = card;
        this.accent = accent;
        host = h;
        d = c.getResources().getDisplayMetrics().density;
        num.setColor(0xFFFFFFFF);
        num.setTextSize(13 * d);
        num.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        num.setTextAlign(Paint.Align.CENTER);
        xp.setColor(0xFFFFFFFF);
        xp.setStrokeWidth(2 * d);
        xp.setStrokeCap(Paint.Cap.ROUND);
    }

    private float gap() { return 8 * d; }

    private float cell() { return (getWidth() - gap() * (COLS - 1)) / COLS; }

    private float cellH() { return cell() * tall; }

    @Override
    protected void onMeasure(int ws, int hs) {
        int w = MeasureSpec.getSize(ws);
        float cell = (w - 8 * d * (COLS - 1)) / COLS;
        int rows = Math.max(1, (items.size() + COLS - 1) / COLS);
        setMeasuredDimension(w, (int) (rows * cell * tall + (rows - 1) * 8 * d));
    }

    private RectF slot(int i) {
        float c = cell(), x = (i % COLS) * (c + gap()), y = (i / COLS) * (cellH() + gap());
        return new RectF(x, y, x + c, y + cellH());
    }

    private RectF closeBox(RectF r) {
        float z = 26 * d, m = 6 * d;
        return new RectF(r.right - m - z, r.top + m, r.right - m, r.top + m + z);
    }

    private int slotAt(float x, float y) {
        float c = cell() + gap();
        int col = Math.max(0, Math.min(COLS - 1, (int) (x / c))), row = Math.max(0, (int) (y / (cellH() + gap())));
        return Math.max(0, Math.min(items.size() - 1, row * COLS + col));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                pressed = true;
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragIdx >= 0) {
                    dragX = x;
                    dragY = y;
                    int to = slotAt(x, y);
                    if (to != dragIdx) {
                        items.add(to, items.remove(dragIdx));
                        dragIdx = to;
                        host.changed();
                    }
                    removeCallbacks(scroller);
                    post(scroller);
                    invalidate();
                } else if (Math.hypot(x - downX, y - downY) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    pressed = false;
                    removeCallbacks(longPress);
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                removeCallbacks(scroller);
                if (dragIdx >= 0) {
                    dragIdx = -1;
                    invalidate();
                    host.changed();
                } else if (pressed) {
                    boolean closed = false;
                    for (int i = 0; i < items.size(); i++) {
                        RectF cb = closeBox(slot(i));
                        cb.inset(-8 * d, -8 * d);
                        if (cb.contains(x, y)) {
                            items.remove(i);
                            requestLayout();
                            invalidate();
                            host.changed();
                            closed = true;
                            break;
                        }
                    }
                    if (!closed && tap != null)
                        for (int i = 0; i < items.size(); i++) if (slot(i).contains(x, y)) { tap.accept(i); break; }
                }
                pressed = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                removeCallbacks(scroller);
                dragIdx = -1;
                pressed = false;
                invalidate();
                return true;
        }
        return true;
    }

    private void startDrag() {
        if (!pressed || items.size() < 2) return;
        dragIdx = slotAt(downX, downY);
        RectF r = slot(dragIdx);
        grabX = downX - r.left;
        grabY = downY - r.top;
        dragX = downX;
        dragY = downY;
        ViewParent p = getParent();
        if (p != null) p.requestDisallowInterceptTouchEvent(true);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    }

    /** While dragging near the edge of the visible area, scroll the page. */
    private void autoScroll() {
        if (dragIdx < 0) return;
        ScrollView sv = null;
        for (ViewParent p = getParent(); p != null; p = p.getParent()) if (p instanceof ScrollView) { sv = (ScrollView) p; break; }
        if (sv == null) return;
        int[] me = new int[2], it = new int[2];
        getLocationOnScreen(me);
        sv.getLocationOnScreen(it);
        float yOnScreen = me[1] + dragY, top = it[1], bottom = it[1] + sv.getHeight(), edge = 64 * d;
        int dy = yOnScreen < top + edge ? -(int) (10 * d) : yOnScreen > bottom - edge ? (int) (10 * d) : 0;
        if (dy == 0) return;
        int before = sv.getScrollY();
        sv.scrollBy(0, dy);
        int moved = sv.getScrollY() - before;
        if (moved != 0) {
            dragY += moved;
            int to = slotAt(dragX, dragY);
            if (to != dragIdx) { items.add(to, items.remove(dragIdx)); dragIdx = to; host.changed(); }
            invalidate();
            postDelayed(scroller, 16);
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        for (int i = 0; i < items.size(); i++) if (i != dragIdx) drawItem(c, i, slot(i), false);
        if (dragIdx >= 0) {
            float cs = cell();
            RectF r = new RectF(dragX - grabX, dragY - grabY, dragX - grabX + cs, dragY - grabY + cellH());
            RectF hole = slot(dragIdx);
            fill.setColor(0x33FFFFFF);
            c.drawRoundRect(hole, 14 * d, 14 * d, fill);
            r.inset(-4 * d, -4 * d);
            drawItem(c, dragIdx, r, true);
        }
    }

    private void drawItem(Canvas c, int i, RectF r, boolean lifted) {
        float rad = 14 * d;
        fill.setColor(card);
        c.drawRoundRect(r, rad, rad, fill);
        Bitmap b = thumbs.get(items.get(i));
        if (b != null && !b.isRecycled() && fit) {
            float lab = labels != null ? 34 * d : 0;
            RectF area = new RectF(r.left + 6 * d, r.top + 6 * d, r.right - 6 * d, r.bottom - 6 * d - lab);
            float s = Math.min(area.width() / b.getWidth(), area.height() / b.getHeight());
            float w = b.getWidth() * s, h = b.getHeight() * s;
            c.drawBitmap(b, null, new RectF(area.centerX() - w / 2, area.centerY() - h / 2, area.centerX() + w / 2, area.centerY() + h / 2), img);
        } else if (b != null && !b.isRecycled()) {
            int bw = b.getWidth(), bh = b.getHeight();
            float want = 1f / tall;
            int sw = bw, sh = Math.round(bw / want);
            if (sh > bh) { sh = bh; sw = Math.round(bh * want); }
            Rect src = new Rect((bw - sw) / 2, (bh - sh) / 2, (bw - sw) / 2 + sw, (bh - sh) / 2 + sh);
            c.save();
            Path clip = new Path();
            clip.addRoundRect(r, rad, rad, Path.Direction.CW);
            c.clipPath(clip);
            c.drawBitmap(b, src, r, img);
            c.restore();
        }
        String label = labels == null ? null : labels.get(items.get(i));
        if (label != null) {
            Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
            lp.setColor(0xFFF1F3F7);
            lp.setTextSize(11 * d);
            lp.setTextAlign(Paint.Align.CENTER);
            String[] lines = label.split("\n");
            for (int k = 0; k < lines.length && k < 2; k++) {
                String t = lines[k];
                while (t.length() > 3 && lp.measureText(t) > r.width() - 10 * d) t = t.substring(0, t.length() - 2);
                if (!t.equals(lines[k])) t = t + "…";
                lp.setColor(k == 0 ? 0xFFF1F3F7 : 0xFF9AA3B2);
                c.drawText(t, r.centerX(), r.bottom - 22 * d + k * 14 * d, lp);
            }
        }
        if (lifted) {
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(3 * d);
            ring.setColor(accent);
            c.drawRoundRect(r, rad, rad, ring);
        }
        float br = 13 * d, cx = r.left + 8 * d + br, cy = r.top + 8 * d + br;
        fill.setColor(accent);
        c.drawCircle(cx, cy, br, fill);
        c.drawText(String.valueOf(i + 1), cx, cy + 4.5f * d, num);
        RectF cb = closeBox(r);
        fill.setColor(0xAA000000);
        c.drawOval(cb, fill);
        float m = cb.width() * 0.32f;
        c.drawLine(cb.left + m, cb.top + m, cb.right - m, cb.bottom - m, xp);
        c.drawLine(cb.right - m, cb.top + m, cb.left + m, cb.bottom - m, xp);
    }
}
