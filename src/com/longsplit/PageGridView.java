package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.Map;

/**
 * Pages of a PDF as thumbnails, 3 across. Tap a page to select it. With reorder on, long-press and drag
 * to move a page. Each item is {page index in the PDF (0-based), quarter turns}.
 */
final class PageGridView extends View {
    final ArrayList<int[]> items;
    final ArrayList<Boolean> sel = new ArrayList<>();
    private final Map<Integer, Bitmap> thumbs;
    boolean reorder;
    Runnable changed = () -> { };
    private final float d;
    private final int accent;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG),
            txt = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int drag = -1;
    private float downX, downY, dragX, dragY;
    private boolean pressed;
    private final Runnable lp = this::startDrag, scroller = this::autoScroll;

    PageGridView(Context c, ArrayList<int[]> items, Map<Integer, Bitmap> thumbs, int accent) {
        super(c);
        this.items = items;
        this.thumbs = thumbs;
        this.accent = accent;
        for (int i = 0; i < items.size(); i++) sel.add(false);
        d = c.getResources().getDisplayMetrics().density;
        txt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        txt.setTextAlign(Paint.Align.CENTER);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3 * d);
        ring.setColor(accent);
    }

    int selectedCount() { int n = 0; for (boolean b : sel) if (b) n++; return n; }

    void syncSel() {
        while (sel.size() < items.size()) sel.add(false);
        while (sel.size() > items.size()) sel.remove(sel.size() - 1);
    }

    private float gap() { return 10 * d; }

    private float cw() { return (getWidth() - 2 * gap()) / 3f; }

    private float ch() { return cw() * 1.32f + 22 * d; }

    private RectF cell(int i) {
        float x = (i % 3) * (cw() + gap()), y = (i / 3) * (ch() + gap());
        return new RectF(x, y, x + cw(), y + ch());
    }

    private int at(float x, float y) {
        for (int i = 0; i < items.size(); i++) if (cell(i).contains(x, y)) return i;
        return -1;
    }

    @Override
    protected void onMeasure(int wm, int hm) {
        int w = MeasureSpec.getSize(wm);
        float cw = (w - 20 * d) / 3f, ch = cw * 1.32f + 22 * d;
        int rows = Math.max(1, (items.size() + 2) / 3);
        setMeasuredDimension(w, Math.round(rows * ch + (rows - 1) * 10 * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        for (int i = 0; i < items.size(); i++) if (i != drag) drawItem(c, i, cell(i), false);
        if (drag >= 0) {
            RectF r = cell(drag);
            r.offset(dragX - downX, dragY - downY);
            drawItem(c, drag, r, true);
        }
    }

    private void drawItem(Canvas c, int i, RectF r, boolean lifted) {
        int[] it = items.get(i);
        RectF area = new RectF(r.left, r.top, r.right, r.bottom - 22 * d);
        fill.setColor(0xFF242833);
        c.drawRoundRect(area, 8 * d, 8 * d, fill);
        Bitmap b = thumbs.get(it[0]);
        if (b != null && !b.isRecycled()) {
            boolean side = it[1] % 2 == 1;
            float bw = side ? b.getHeight() : b.getWidth(), bh = side ? b.getWidth() : b.getHeight();
            float s = Math.min((area.width() - 8 * d) / bw, (area.height() - 8 * d) / bh);
            Matrix m = new Matrix();
            m.postTranslate(-b.getWidth() / 2f, -b.getHeight() / 2f);
            m.postRotate(90 * it[1]);
            m.postScale(s, s);
            m.postTranslate(area.centerX(), area.centerY());
            c.drawBitmap(b, m, img);
        }
        boolean on = i < sel.size() && sel.get(i);
        if (on || lifted) c.drawRoundRect(area, 8 * d, 8 * d, ring);
        if (on) {
            fill.setColor(accent);
            c.drawCircle(area.right - 14 * d, area.top + 14 * d, 10 * d, fill);
            Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
            tick.setColor(0xFFFFFFFF);
            tick.setStrokeWidth(2.2f * d);
            tick.setStyle(Paint.Style.STROKE);
            float cx = area.right - 14 * d, cy = area.top + 14 * d;
            c.drawLine(cx - 4.5f * d, cy, cx - 1.2f * d, cy + 3.5f * d, tick);
            c.drawLine(cx - 1.2f * d, cy + 3.5f * d, cx + 5 * d, cy - 3.5f * d, tick);
        }
        txt.setColor(0xFF9AA3B2);
        txt.setTextSize(12 * d);
        String label = "Page " + (it[0] + 1) + (it[1] % 4 != 0 ? "  ↻" + (90 * (it[1] % 4)) + "°" : "");
        c.drawText(label, r.centerX(), r.bottom - 6 * d, txt);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                pressed = true;
                if (reorder) postDelayed(lp, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (drag >= 0) {
                    dragX = x;
                    dragY = y;
                    int to = at(x, y);
                    if (to >= 0 && to != drag) {
                        items.add(to, items.remove(drag));
                        sel.add(to, sel.remove(drag));
                        RectF a = cell(drag), b = cell(to);
                        downX += b.left - a.left;
                        downY += b.top - a.top;
                        drag = to;
                        changed.run();
                    }
                    removeCallbacks(scroller);
                    post(scroller);
                    invalidate();
                } else if (Math.hypot(x - downX, y - downY) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    pressed = false;
                    removeCallbacks(lp);
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(lp);
                removeCallbacks(scroller);
                if (drag >= 0) {
                    drag = -1;
                    invalidate();
                } else if (pressed) {
                    int i = at(x, y);
                    if (i >= 0) {
                        syncSel();
                        sel.set(i, !sel.get(i));
                        invalidate();
                        changed.run();
                    }
                }
                pressed = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(lp);
                removeCallbacks(scroller);
                drag = -1;
                pressed = false;
                invalidate();
                return true;
        }
        return true;
    }

    private void startDrag() {
        if (!pressed || items.size() < 2) return;
        drag = at(downX, downY);
        if (drag < 0) return;
        dragX = downX;
        dragY = downY;
        ViewParent p = getParent();
        if (p != null) p.requestDisallowInterceptTouchEvent(true);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    }

    private void autoScroll() {
        if (drag < 0) return;
        ScrollView sv = null;
        for (ViewParent p = getParent(); p != null; p = p.getParent()) if (p instanceof ScrollView) { sv = (ScrollView) p; break; }
        if (sv == null) return;
        int[] me = new int[2], it = new int[2];
        getLocationOnScreen(me);
        sv.getLocationOnScreen(it);
        float yOn = me[1] + dragY, edge = 64 * d;
        int dy = yOn < it[1] + edge ? -(int) (10 * d) : yOn > it[1] + sv.getHeight() - edge ? (int) (10 * d) : 0;
        if (dy == 0) return;
        int before = sv.getScrollY();
        sv.scrollBy(0, dy);
        int moved = sv.getScrollY() - before;
        if (moved != 0) {
            dragY += moved;
            invalidate();
            postDelayed(scroller, 16);
        }
    }
}
