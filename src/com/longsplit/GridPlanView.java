package com.longsplit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import java.util.ArrayList;
import java.util.HashMap;

/**
 * Upcoming posts shown as an Instagram profile grid: 3 columns of 3:4 tiles, the newest (posted last) at the
 * top left. Long-press and drag a tile to move it; tap its × to take it out. crop shows a post's shape:
 * 0 a 3:4 post (all of it shows), 1 a 4:5 post, 2 a 1:1 post (the grid shows only the middle 3:4 of those).
 */
final class GridPlanView extends View {
    final ArrayList<Uri> uris; // grid order: 0 = top left = posted last
    private final HashMap<Uri, Bitmap> thumbs;
    int crop;
    Runnable changed = () -> { };
    private final float d;
    private final int accent;
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
            txt = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int dragging = -1;
    private float dx, dy, downX, downY;
    private final Runnable startDrag;

    GridPlanView(Context c, ArrayList<Uri> uris, HashMap<Uri, Bitmap> thumbs, int accent) {
        super(c);
        this.uris = uris;
        this.thumbs = thumbs;
        this.accent = accent;
        d = c.getResources().getDisplayMetrics().density;
        txt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2 * d);
        startDrag = () -> {
            int i = at(downX, downY);
            if (i >= 0) {
                dragging = i;
                dx = downX;
                dy = downY;
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                getParent().requestDisallowInterceptTouchEvent(true);
                invalidate();
            }
        };
    }

    private float gap() { return 2 * d; }

    private float tw() { return (getWidth() - 2 * gap()) / 3f; }

    private float th() { return tw() * 4 / 3f; }

    private RectF tile(int i) {
        float x = (i % 3) * (tw() + gap()), y = (i / 3) * (th() + gap());
        return new RectF(x, y, x + tw(), y + th());
    }

    private int at(float x, float y) {
        for (int i = 0; i < uris.size(); i++) if (tile(i).contains(x, y)) return i;
        return -1;
    }

    @Override
    protected void onMeasure(int wm, int hm) {
        int w = MeasureSpec.getSize(wm);
        float tw = (w - 4 * d) / 3f, th = tw * 4 / 3f;
        int rows = 3;
        setMeasuredDimension(w, Math.round(rows * th + (rows - 1) * 2 * d));
    }

    /** The part of a photo the grid shows, for the chosen post shape. */
    private Rect shown(Bitmap b) {
        float pa = new float[]{3 / 4f, 4 / 5f, 1f}[crop];
        float bw = b.getWidth(), bh = b.getHeight();
        // The post: the photo cropped to the post shape.
        float cw = bw, ch = bw / pa;
        if (ch > bh) { ch = bh; cw = bh * pa; }
        // The grid shows the middle 3:4 of the post.
        float gw = ch * 3 / 4f;
        float x = (bw - gw) / 2, y = (bh - ch) / 2;
        return new Rect(Math.round(x), Math.round(y), Math.round(x + gw), Math.round(y + ch));
    }

    @Override
    protected void onDraw(Canvas c) {
        int n = uris.size();
        for (int i = 0; i < 9; i++) {
            RectF t = tile(i);
            if (i >= n) {
                fill.setColor(0xFF1E222A);
                c.drawRect(t, fill);
                continue;
            }
            if (i == dragging) {
                fill.setColor(0xFF242833);
                c.drawRect(t, fill);
                continue;
            }
            drawTile(c, i, t);
        }
        if (dragging >= 0) {
            RectF t = tile(dragging);
            t.offset(dx - downX, dy - downY);
            t.inset(-4 * d, -4 * d);
            drawTile(c, dragging, t);
            line.setColor(accent);
            c.drawRect(t, line);
        }
    }

    private void drawTile(Canvas c, int i, RectF t) {
        Bitmap b = thumbs.get(uris.get(i));
        if (b != null) c.drawBitmap(b, shown(b), t, img);
        else { fill.setColor(0xFF242833); c.drawRect(t, fill); }
        // Posting number: the bottom-right goes first.
        String post = "Post " + Carousel.postNumber(i, uris.size());
        txt.setTextSize(11 * d);
        float w = txt.measureText(post);
        fill.setColor(0xB3121212);
        RectF pill = new RectF(t.left + 6 * d, t.bottom - 26 * d, t.left + 18 * d + w, t.bottom - 6 * d);
        c.drawRoundRect(pill, 10 * d, 10 * d, fill);
        txt.setColor(0xFFFFFFFF);
        c.drawText(post, pill.left + 6 * d, pill.bottom - 6 * d, txt);
        // Remove button.
        fill.setColor(0xB3121212);
        c.drawCircle(t.right - 16 * d, t.top + 16 * d, 12 * d, fill);
        line.setColor(0xFFFFFFFF);
        float k = 4.5f * d, cx = t.right - 16 * d, cy = t.top + 16 * d;
        c.drawLine(cx - k, cy - k, cx + k, cy + k, line);
        c.drawLine(cx - k, cy + k, cx + k, cy - k, line);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                dragging = -1;
                postDelayed(startDrag, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging < 0) {
                    if (Math.hypot(x - downX, y - downY) > 12 * d) removeCallbacks(startDrag);
                    return true;
                }
                dx = x;
                dy = y;
                int to = at(x, y);
                if (to >= 0 && to != dragging) {
                    Uri u = uris.remove(dragging);
                    uris.add(to, u);
                    // Keep the tile under the finger.
                    RectF a = tile(dragging), b = tile(to);
                    downX += b.left - a.left;
                    downY += b.top - a.top;
                    dragging = to;
                    changed.run();
                }
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(startDrag);
                if (dragging < 0 && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    int i = at(x, y);
                    if (i >= 0) {
                        RectF t = tile(i);
                        if (Math.hypot(x - (t.right - 16 * d), y - (t.top + 16 * d)) < 22 * d) {
                            uris.remove(i);
                            changed.run();
                        }
                    }
                }
                dragging = -1;
                invalidate();
                return true;
        }
        return true;
    }
}
