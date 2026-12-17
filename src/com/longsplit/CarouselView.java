package com.longsplit;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import java.util.List;

/**
 * Carousel preview. Swipe mode pages through the slides like Instagram (dots and a "1/7" counter);
 * Grid mode shows the cover as a 3:4 tile in a profile grid; Cuts mode shows all slides side by side
 * with the cuts marked. For a panorama, dragging up or down picks which part of the photo is kept.
 */
final class CarouselView extends View {
    interface Host {
        void panoMoved(float offY);
        void pageChanged(int page);

        /** A tap at (fx, fy), fractions of the slide. Returns true when it was used. */
        default boolean tap(int page, float fx, float fy) { return false; }

        default void longPress(int page, float fx, float fy) { }
    }

    /** Slides to mark as possibly soft (small close-ups), or null. */
    boolean[] warn;

    static final int SWIPE = 0, GRID = 1, CUTS = 2;

    private List<Bitmap> slides;
    private float aspect = 4 / 3f; // slide height / width
    int mode = SWIPE;
    private int page;
    private float scroll; // swipe: pages from the start (fractional while dragging); cuts: pixels
    private final Host host;
    private final float d;
    private final int accent;
    private final Paint img = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG),
            cut = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator anim;

    // Panorama: a small copy of the photo, so the picked part can follow the finger before it is made again.
    private Bitmap pano;
    private float panoOff;
    private boolean panoDragging;

    CarouselView(Context c, Host h, int accent) {
        super(c);
        host = h;
        this.accent = accent;
        d = c.getResources().getDisplayMetrics().density;
        txt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cut.setStyle(Paint.Style.STROKE);
        cut.setStrokeWidth(2 * d);
        cut.setColor(0xFFFF4D6D);
        cut.setPathEffect(new DashPathEffect(new float[]{6 * d, 5 * d}, 0));
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    void set(List<Bitmap> s, float aspect, int startPage) {
        slides = s;
        this.aspect = aspect;
        page = Math.max(0, Math.min(startPage, s.size() - 1));
        scroll = page;
        requestLayout();
        invalidate();
    }

    void setPano(Bitmap small, float off) { pano = small; panoOff = off; }

    void setMode(int m) {
        mode = m;
        scroll = m == SWIPE ? page : 0;
        invalidate();
    }

    int page() { return page; }

    private int n() { return slides == null ? 0 : slides.size(); }

    /** Tallest the slide preview may be, so the controls below it stay on screen. */
    float maxImgH = Float.MAX_VALUE;

    @Override
    protected void onMeasure(int wm, int hm) {
        int w = MeasureSpec.getSize(wm);
        setMeasuredDimension(w, Math.round(Math.min(w * aspect, maxImgH) + 30 * d));
    }

    /** The swipe preview's width (narrower than the view when the height is capped), and its left edge. */
    private float imgW() { return Math.min(getWidth(), maxImgH / aspect); }

    private float ox() { return (getWidth() - imgW()) / 2; }

    private float imgH() { return imgW() * aspect; }

    // ===================== Drawing =====================
    @Override
    protected void onDraw(Canvas c) {
        if (n() == 0) return;
        if (mode == GRID) drawGrid(c);
        else if (mode == CUTS) drawCuts(c);
        else drawSwipe(c);
    }

    private void drawSwipe(Canvas c) {
        float W = imgW(), H = imgH(), ox = ox();
        c.save();
        c.clipRect(ox, 0, ox + W, H);
        int first = (int) Math.floor(scroll);
        for (int i = first; i <= first + 1; i++) {
            if (i < 0 || i >= n()) continue;
            float x = ox + (i - scroll) * W;
            RectF dst = new RectF(x, 0, x + W, H);
            if (panoDragging && pano != null) drawPanoSlide(c, i, dst);
            else c.drawBitmap(slides.get(i), null, dst, img);
        }
        c.restore();
        // Counter, top right, as on Instagram.
        String cnt = (page + 1) + "/" + n();
        txt.setTextSize(12 * d);
        float tw = txt.measureText(cnt);
        RectF pill = new RectF(ox + W - tw - 26 * d, 12 * d, ox + W - 10 * d, 36 * d);
        fill.setColor(0xB3121212);
        c.drawRoundRect(pill, 12 * d, 12 * d, fill);
        txt.setColor(0xFFFFFFFF);
        c.drawText(cnt, pill.left + 8 * d, pill.bottom - 8 * d, txt);
        if (warn != null && page < warn.length && warn[page]) {
            String wtxt = "May look soft: small part of the photo";
            txt.setTextSize(11 * d);
            float ww = txt.measureText(wtxt);
            RectF wp = new RectF(ox + 10 * d, H - 34 * d, ox + 26 * d + ww, H - 10 * d);
            fill.setColor(0xE6E5A13C);
            c.drawRoundRect(wp, 12 * d, 12 * d, fill);
            txt.setColor(0xFF1C1E24);
            c.drawText(wtxt, wp.left + 8 * d, wp.bottom - 8 * d, txt);
        }
        // Dots below.
        int dots = Math.min(n(), 20);
        float r = 3 * d, gap = 9 * d, total = (dots - 1) * gap, x0 = getWidth() / 2f - total / 2, y = H + 16 * d;
        for (int i = 0; i < dots; i++) {
            fill.setColor(i == page ? accent : 0xFF5A6070);
            c.drawCircle(x0 + i * gap, y, i == page ? r * 1.2f : r, fill);
        }
    }

    /** The panorama slide i drawn from the small copy, with the part picked by panoOff (same maths as the output). */
    private void drawPanoSlide(Canvas c, int i, RectF dst) {
        float W = dst.width(), H = dst.height(), T = n() * W;
        float s = Math.max(T / pano.getWidth(), H / pano.getHeight()), dw = pano.getWidth() * s, dh = pano.getHeight() * s;
        float x = (T - dw) / 2 - i * W + dst.left, y = dst.top + (H - dh) * (0.5f + panoOff / 2);
        c.save();
        c.clipRect(dst);
        c.drawBitmap(pano, null, new RectF(x, y, x + dw, y + dh), img);
        c.restore();
    }

    private void drawGrid(Canvas c) {
        int W = getWidth();
        float total = imgH() + 30 * d, g = 2 * d;
        // Three columns of 3:4 tiles, as the profile grid shows posts now.
        float tw = (W - 2 * g) / 3f, th = tw * 4 / 3f;
        int rows = Math.max(1, (int) ((total - 34 * d) / (th + g)));
        txt.setTextSize(13 * d);
        txt.setColor(0xFF9AA3B2);
        c.drawText("How the cover looks in your profile grid", 0, 18 * d, txt);
        float top = 30 * d;
        for (int r = 0; r < rows; r++)
            for (int k = 0; k < 3; k++) {
                RectF t = new RectF(k * (tw + g), top + r * (th + g), k * (tw + g) + tw, top + r * (th + g) + th);
                if (r == 0 && k == 0) {
                    Bitmap b = slides.get(0);
                    // Centre crop to 3:4.
                    float bw = b.getWidth(), bh = b.getHeight(), want = bw * 4 / 3f;
                    Rect src;
                    if (want <= bh) { int y0 = Math.round((bh - want) / 2); src = new Rect(0, y0, (int) bw, Math.round(y0 + want)); }
                    else { float ww = bh * 3 / 4f; int x0 = Math.round((bw - ww) / 2); src = new Rect(x0, 0, Math.round(x0 + ww), (int) bh); }
                    c.drawBitmap(b, src, t, img);
                    // The "several photos" mark.
                    fill.setColor(0xFFFFFFFF);
                    float m = 7 * d, s = 9 * d;
                    fill.setStyle(Paint.Style.STROKE);
                    fill.setStrokeWidth(1.6f * d);
                    c.drawRoundRect(new RectF(t.right - m - s, t.top + m + 3 * d, t.right - m - 3 * d, t.top + m + s), 2 * d, 2 * d, fill);
                    c.drawRoundRect(new RectF(t.right - m - s + 3 * d, t.top + m, t.right - m, t.top + m + s - 3 * d), 2 * d, 2 * d, fill);
                    fill.setStyle(Paint.Style.FILL);
                } else {
                    fill.setColor(0xFF242833);
                    c.drawRect(t, fill);
                }
            }
    }

    private float stripH() { return Math.min(imgH() * 0.6f, getWidth() * 0.75f); }

    private float stripW() { float sh = stripH(); return sh / aspect * n(); }

    private void drawCuts(Canvas c) {
        float sh = stripH(), sw = sh / aspect, top = (imgH() + 30 * d - sh) / 2 + 8 * d;
        txt.setTextSize(13 * d);
        txt.setColor(0xFF9AA3B2);
        c.drawText("All slides side by side. Drag to move along.", 0, top - 14 * d, txt);
        c.save();
        c.translate(-scroll, 0);
        for (int i = 0; i < n(); i++) {
            float x = i * sw;
            if (x + sw < scroll || x > scroll + getWidth()) continue;
            c.drawBitmap(slides.get(i), null, new RectF(x, top, x + sw, top + sh), img);
        }
        for (int i = 1; i < n(); i++) c.drawLine(i * sw, top - 4 * d, i * sw, top + sh + 4 * d, cut);
        if (warn != null)
            for (int i = 0; i < n() && i < warn.length; i++)
                if (warn[i]) {
                    fill.setColor(0xE6E5A13C);
                    c.drawCircle(i * sw + 14 * d, top + 14 * d, 9 * d, fill);
                    txt.setColor(0xFF1C1E24);
                    txt.setTextSize(13 * d);
                    c.drawText("!", i * sw + 12 * d, top + 19 * d, txt);
                }
        txt.setTextSize(11 * d);
        for (int i = 0; i < n(); i++) {
            String s = String.valueOf(i + 1);
            float x = i * sw + sw / 2 - txt.measureText(s) / 2;
            txt.setColor(0xFF9AA3B2);
            c.drawText(s, x, top + sh + 18 * d, txt);
        }
        c.restore();
    }

    // ===================== Touch =====================
    private final int touchSlop;
    private float downX, downY, lastX, lastY, startScroll;
    private int lock; // 0 none yet, 1 sideways, 2 up/down
    private VelocityTracker vt;
    private boolean longDone;

    private Host hostOf() { return host; }
    private final Runnable longPress = () -> {
        if (lock == 0 && mode == SWIPE && n() > 0) {
            longDone = true;
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            hostOf().longPress(page, (downX - ox()) / imgW(), downY / imgH());
        }
    };

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (n() == 0 || mode == GRID) return false;
        float x = e.getX(), y = e.getY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (anim != null) anim.cancel();
                downX = lastX = x;
                downY = lastY = y;
                startScroll = scroll;
                lock = 0;
                longDone = false;
                if (mode == SWIPE && y < imgH()) postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                vt = VelocityTracker.obtain();
                vt.addMovement(e);
                // Only a drag that starts on the panorama picks its part; elsewhere the page scrolls as usual.
                if (pano != null && mode == SWIPE && y < imgH() && x > ox() && x < ox() + imgW())
                    getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (vt != null) vt.addMovement(e);
                if (lock == 0) {
                    float dx = Math.abs(x - downX), dy = Math.abs(y - downY);
                    if (dx > touchSlop || dy > touchSlop) removeCallbacks(longPress);
                    if (dx > touchSlop && dx > dy) lock = 1;
                    else if (dy > touchSlop) {
                        lock = 2;
                        if (pano == null || mode != SWIPE) { getParent().requestDisallowInterceptTouchEvent(false); return false; }
                    }
                    if (lock == 1) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (lock == 1) {
                    if (mode == SWIPE) {
                        float s = startScroll - (x - downX) / imgW();
                        scroll = Math.max(-0.15f, Math.min(n() - 0.85f, s));
                    } else {
                        scroll = Math.max(0, Math.min(Math.max(0, stripW() - getWidth()), scroll - (x - lastX)));
                    }
                    invalidate();
                } else if (lock == 2 && pano != null && mode == SWIPE) {
                    float W = imgW(), H = imgH(), T = n() * W;
                    float s = Math.max(T / pano.getWidth(), H / pano.getHeight()), dh = pano.getHeight() * s;
                    if (dh - H > 1) {
                        panoOff = Math.max(-1, Math.min(1, panoOff + 2 * (y - lastY) / (H - dh)));
                        panoDragging = true;
                        invalidate();
                    }
                }
                lastX = x;
                lastY = y;
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                if (longDone) return true;
                float vx = 0;
                if (vt != null) {
                    vt.computeCurrentVelocity(1000);
                    vx = vt.getXVelocity();
                    vt.recycle();
                    vt = null;
                }
                if (mode == SWIPE && lock == 1) {
                    int target = Math.round(scroll);
                    if (Math.abs(vx) > 600 * d) target = vx < 0 ? (int) Math.floor(startScroll) + 1 : (int) Math.ceil(startScroll) - 1;
                    snap(Math.max(0, Math.min(n() - 1, target)));
                } else if (lock == 2 && panoDragging) {
                    host.panoMoved(panoOff);
                } else if (lock == 0 && mode == SWIPE && e.getActionMasked() == MotionEvent.ACTION_UP
                        && host.tap(page, (x - ox()) / imgW(), y / imgH())) {
                    return true;
                } else if (lock == 0 && mode == SWIPE && e.getActionMasked() == MotionEvent.ACTION_UP) {
                    // A tap on the left or right third moves one slide, like on Instagram's web view.
                    if (x < ox() + imgW() / 3f && page > 0) snap(page - 1);
                    else if (x > ox() + imgW() * 2 / 3f && page < n() - 1) snap(page + 1);
                }
                return true;
        }
        return true;
    }

    private void snap(int target) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(scroll, target);
        anim.setDuration(220);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(a -> { scroll = (float) a.getAnimatedValue(); invalidate(); });
        anim.start();
        if (target != page) { page = target; host.pageChanged(page); }
        invalidate();
    }

    /** Ends the live panorama drag once the new slides are in. */
    void panoDone() { panoDragging = false; invalidate(); }

    /** A small drawing of each design, for the design picker. */
    static final class Icon extends View {
        private final int design, accent;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(Context c, int design, int accent) { super(c); this.design = design; this.accent = accent; }

        @Override
        protected void onDraw(Canvas c) {
            float W = getWidth(), H = getHeight(), sw = W / 3f, sh = Math.min(H, sw * 4 / 3f), top = (H - sh) / 2;
            int[] cols = {0xFF4F8FE8, 0xFF3FB59F, 0xFFE7A341, 0xFFD9578C, 0xFF9B6BEA, 0xFFE5554F};
            // Three slides.
            p.setColor(0xFFF1F3F7);
            c.drawRect(0, top, W, top + sh, p);
            if (design == Carousel.PANO) {
                android.graphics.Path m = new android.graphics.Path();
                m.moveTo(0, top + sh);
                m.lineTo(W * 0.22f, top + sh * 0.35f);
                m.lineTo(W * 0.45f, top + sh * 0.7f);
                m.lineTo(W * 0.7f, top + sh * 0.2f);
                m.lineTo(W, top + sh * 0.6f);
                m.lineTo(W, top + sh);
                m.close();
                p.setColor(0xFF7FB2F0);
                c.drawRect(0, top, W, top + sh, p);
                p.setColor(0xFF3A6EA8);
                c.drawPath(m, p);
                p.setColor(0xFFFFD36B);
                c.drawCircle(W * 0.82f, top + sh * 0.25f, sh * 0.09f, p);
            } else if (design == Carousel.COLLAGE) {
                float g = sh * 0.08f;
                float[][] r = {{0.05f, 0.1f, 0.55f, 0.9f}, {0.6f, 0.1f, 0.85f, 0.55f}, {0.6f, 0.6f, 0.85f, 0.9f},
                        {0.88f, 0.2f, 1.45f, 0.8f}, {1.5f, 0.1f, 1.9f, 0.9f}, {1.95f, 0.15f, 2.4f, 0.5f}, {1.95f, 0.55f, 2.4f, 0.9f}, {2.45f, 0.1f, 2.95f, 0.9f}};
                for (int i = 0; i < r.length; i++) {
                    p.setColor(cols[i % cols.length]);
                    c.drawRect(r[i][0] * sw, top + r[i][1] * sh, r[i][2] * sw, top + r[i][3] * sh, p);
                }
            } else if (design == Carousel.DUMP) {
                p.setColor(cols[0]);
                c.drawRect(0, top, sw, top + sh, p);
                float g = sh * 0.05f;
                p.setColor(cols[1]);
                c.drawRect(sw + g, top + g, 2 * sw - g, top + sh / 2 - g / 2, p);
                p.setColor(cols[2]);
                c.drawRect(sw + g, top + sh / 2 + g / 2, 2 * sw - g, top + sh - g, p);
                float hx = 2 * sw + (sw) / 2;
                p.setColor(cols[3]);
                c.drawRect(2 * sw + g, top + g, hx - g / 2, top + sh / 2 - g / 2, p);
                p.setColor(cols[4]);
                c.drawRect(hx + g / 2, top + g, 3 * sw - g, top + sh / 2 - g / 2, p);
                p.setColor(cols[5]);
                c.drawRect(2 * sw + g, top + sh / 2 + g / 2, hx - g / 2, top + sh - g, p);
                p.setColor(cols[0]);
                c.drawRect(hx + g / 2, top + sh / 2 + g / 2, 3 * sw - g, top + sh - g, p);
            } else if (design == Carousel.POLAROID) {
                p.setColor(0xFFEDE6D8);
                c.drawRect(0, top, W, top + sh, p);
                for (int i = 0; i < 3; i++) {
                    c.save();
                    float cx = sw * i + sw / 2;
                    c.rotate(i % 2 == 0 ? -5 : 5, cx, top + sh / 2);
                    p.setColor(0x33000000);
                    c.drawRect(cx - sw * 0.33f + 2, top + sh * 0.16f + 3, cx + sw * 0.33f + 2, top + sh * 0.86f + 3, p);
                    p.setColor(0xFFFFFFFF);
                    c.drawRect(cx - sw * 0.33f, top + sh * 0.16f, cx + sw * 0.33f, top + sh * 0.86f, p);
                    p.setColor(cols[i + 1]);
                    c.drawRect(cx - sw * 0.27f, top + sh * 0.2f, cx + sw * 0.27f, top + sh * 0.64f, p);
                    p.setColor(0xFF8A8478);
                    c.drawRect(cx - sw * 0.16f, top + sh * 0.74f, cx + sw * 0.16f, top + sh * 0.76f, p);
                    c.restore();
                }
            } else if (design == Carousel.BEFORE) {
                p.setColor(0xFF7C8796);
                c.drawRect(0, top, sw * 1.5f, top + sh, p);
                p.setColor(0xFF3FB59F);
                c.drawRect(sw * 1.5f, top, W, top + sh, p);
                p.setColor(0xFF59626F);
                c.drawRect(0, top + sh * 0.6f, sw * 1.5f, top + sh, p);
                p.setColor(0xFF2C8C79);
                c.drawRect(sw * 1.5f, top + sh * 0.6f, W, top + sh, p);
                p.setColor(0xFFFFFFFF);
                c.drawRect(sw * 1.5f - 1.5f, top, sw * 1.5f + 1.5f, top + sh, p);
                c.drawCircle(sw * 1.5f, top + sh / 2, sh * 0.12f, p);
                p.setColor(0xFF30343F);
                c.drawCircle(sw * 1.5f, top + sh / 2, sh * 0.04f, p);
            } else if (design == Carousel.ZOOM) {
                p.setColor(0xFF3A6EA8);
                c.drawRect(0, top, W, top + sh, p);
                p.setColor(0xFF7FB2F0);
                c.drawRect(sw * 0.08f, top + sh * 0.15f, sw * 0.92f, top + sh * 0.85f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2);
                p.setColor(0xFFFFFFFF);
                c.drawRect(sw * 0.2f, top + sh * 0.3f, sw * 0.45f, top + sh * 0.55f, p);
                c.drawRect(sw * 0.55f, top + sh * 0.5f, sw * 0.8f, top + sh * 0.75f, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF7FB2F0);
                c.drawRect(sw, top, 2 * sw, top + sh, p);
                p.setColor(0xFFFFD36B);
                c.drawCircle(sw * 1.5f, top + sh / 2, sh * 0.22f, p);
                p.setColor(0xFF5E93D6);
                c.drawRect(2 * sw, top, W, top + sh, p);
                p.setColor(0xFFE7A341);
                c.drawRect(sw * 2.25f, top + sh * 0.25f, sw * 2.75f, top + sh * 0.75f, p);
            } else {
                p.setColor(cols[0]);
                c.drawRect(0, top, sw, top + sh, p);
                p.setColor(0xFFFFFFFF);
                c.drawRect(sw * 0.2f, top + sh * 0.42f, sw * 0.8f, top + sh * 0.5f, p);
                c.drawRect(sw * 0.32f, top + sh * 0.55f, sw * 0.68f, top + sh * 0.59f, p);
                p.setColor(0xFF30343F);
                c.drawRect(sw * 1.3f, top + sh * 0.1f, sw * 1.7f, top + sh * 0.18f, p);
                p.setColor(cols[1]);
                c.drawRect(sw * 1.1f, top + sh * 0.27f, sw * 1.9f, top + sh * 0.8f, p);
                p.setColor(cols[2]);
                c.drawRect(sw * 2.1f, top + sh * 0.08f, sw * 2.9f, top + sh * 0.42f, p);
                p.setColor(cols[3]);
                c.drawRect(sw * 2.1f, top + sh * 0.46f, sw * 2.9f, top + sh * 0.8f, p);
                p.setColor(0xFFF2A33A);
                c.drawRect(sw * 0.1f, top + sh * 0.9f, W - sw * 0.1f, top + sh * 0.92f, p);
                c.drawCircle(sw * 1.5f, top + sh * 0.91f, sh * 0.035f, p);
            }
            // Cuts.
            p.setColor(0xFF181B22);
            c.drawRect(sw - 1, top, sw + 1, top + sh, p);
            c.drawRect(2 * sw - 1, top, 2 * sw + 1, top + sh, p);
        }
    }
}
