package com.longsplit;

import java.util.ArrayList;
import java.util.Random;

/**
 * Layouts for Instagram carousels. Everything is placed on one long strip of N slides, each W wide,
 * in strip pixels; each slide is then cut from the strip, so anything that crosses a cut lines up
 * when the slides are swiped. Plain Java, no Android classes, so it can be tested on its own.
 */
final class Carousel {
    static final int PANO = 0, COLLAGE = 1, DUMP = 2, STORY = 3, POLAROID = 4, BEFORE = 5, ZOOM = 6, DESIGNS = 7;
    static final String[] NAMES = {"Seamless panorama", "Seamless collage", "Photo dump", "Travel story", "Polaroid frames",
            "Before / after", "Zoom-in detail"};
    static final String[] LAYOUTS = {"Flow", "Stagger", "Film strip", "Hero", "Scatter"};
    static final int FLOW = 0, STAGGER = 1, FILM = 2, HERO = 3, SCATTER = 4;
    static final int MAX_SLIDES = 20;
    /** Slide heights for 1080-wide slides: 3:4, 4:5, 1:1. */
    static final int[] HEIGHTS = {1440, 1350, 1080};

    /** One photo, crop-filled into l,t,r,b. rot is in degrees; border is a white photo-print border. */
    static final class Box {
        int photo;
        float l, t, r, b, rot;
        boolean border;
        /** Polaroid frame: white border of fb on three sides and fbb at the bottom (0 for none). */
        float fb, fbb;
        /** The part of the photo to show, as fractions of its width and height (l, t, r, b), or null for all of it. */
        float[] src;
        /** Draw only inside this strip rectangle (l, t, r, b), or null. */
        float[] clip;

        Box(float l, float t, float r, float b) { this.l = l; this.t = t; this.r = r; this.b = b; }

        float w() { return r - l; }

        float h() { return b - t; }
    }

    /** A line of text centred on x. onPhoto: white with a shadow; otherwise in the background's text colour. */
    static final class Text {
        String s;
        float x, y, size;
        boolean bold, onPhoto;
        /** Turned by rot degrees around (px, py), as the frame it is written on. */
        float rot, px, py;
        /** Handwriting (Polaroid captions); pill: white on a dark rounded label. */
        boolean hand, pill;
        /** Widest it may be (shrunk to fit), or 0 for most of a slide. */
        float maxW;

        Text(String s, float x, float y, float size, boolean bold, boolean onPhoto) {
            this.s = s; this.x = x; this.y = y; this.size = size; this.bold = bold; this.onPhoto = onPhoto;
        }
    }

    static final class Plan {
        int slides, W, H;
        final ArrayList<Box> boxes = new ArrayList<>();
        final ArrayList<Text> texts = new ArrayList<>();
        /** Film strip: the dark band behind the photos (top, bottom), or null. */
        float[] film;
        /** Travel story: a timeline line at lineY from lineX0 to lineX1, with a dot at each x in dots. */
        float lineY, lineX0, lineX1;
        float[] dots;
        /** Travel story: the cover gets a soft dark band behind its title. */
        boolean scrim;
        /** Photos left out because they did not fit in 20 slides. */
        int dropped;
        String note = "";
        /** Background: 0 the spacing colour, 1 paper, 2 dark. */
        int bgMode;
        /** Before / after: slider handles at x (on a cut or a slide's middle). */
        final ArrayList<Float> handles = new ArrayList<>();
        /** Zoom-in: marked regions on the first slide: {l, t, r, b, number}. */
        final ArrayList<float[]> marks = new ArrayList<>();
        boolean circles;
        /** Slides that may look soft (a small close-up). */
        boolean[] warn;
        /** Travel story: for each slide, the day it starts (or -1). */
        int[] daySlide;
    }

    // ===================== Seamless panorama =====================
    /** Slides for a photo of pw × ph: how many slide shapes fit across it, 2 to 20. */
    static int autoPanoSlides(int pw, int ph, int W, int H) {
        double n = (pw / (double) ph) / (W / (double) H);
        return clamp((int) Math.round(n), 2, MAX_SLIDES);
    }

    /** The photo scaled to cover the whole strip; offY (-1 top … 1 bottom) picks the part of its height. */
    static Plan pano(int pw, int ph, int slides, float offY, int W, int H) {
        Plan p = new Plan();
        p.slides = slides;
        p.W = W;
        p.H = H;
        float T = slides * (float) W, s = Math.max(T / pw, H / (float) ph), dw = pw * s, dh = ph * s;
        float x = (T - dw) / 2, y = (H - dh) * (0.5f + offY / 2);
        Box b = new Box(x, y, x + dw, y + dh);
        p.boxes.add(b);
        return p;
    }

    // ===================== Seamless collage =====================
    /**
     * Every cut is crossed by one "bridge" photo, split between the two slides it joins. The rest of each
     * slide holds 0–3 photos in columns. Widths come from weights, so a bridge is never a thin sliver on
     * either side of its cut, and no other photo comes near a cut.
     */
    static Plan collage(int n, int W, int H, int layout, float gap) {
        Plan p = new Plan();
        p.W = W;
        p.H = H;
        float g = Math.max(gap, W * 0.025f), M = W * (layout == SCATTER ? 0.1f : 0.06f), MV = H * (layout == SCATTER ? 0.13f : 0.09f);
        boolean hero = layout == HERO, flowLike = layout == FLOW || hero;
        int kmax = flowLike ? 3 : 2;
        double dens = flowLike ? 1.6 : 1.0;
        int N = clamp((int) Math.round((n + 1) / (1 + dens)), 2, MAX_SLIDES);
        // Hero: the cover takes slide 1 and part of slide 2, so the rest get slides of their own.
        if (hero) N = clamp(1 + (int) Math.round((n - 1) / 2.2), 2, MAX_SLIDES);
        if (hero && n < 2) N = 1;
        while (N < MAX_SLIDES && n - (N - 1) > capacity(N, kmax, hero)) N++;
        while (N > 1 && n - (N - 1) < 0) N--;
        if (n == 1) N = 1;
        p.slides = N;
        int I = Math.max(0, n - (N - 1));
        // Photos inside each slide (not counting bridges), spread evenly; the Hero cover slide has none.
        int[] k = new int[N];
        int first = hero && N > 1 ? 1 : 0, span = N - first;
        for (int i = 0; i < span; i++) k[first + i] = (int) ((long) (i + 1) * I / span - (long) i * I / span);
        for (int i = 0; i < N; i++) if (k[i] > kmax) { int extra = k[i] - kmax; k[i] = kmax; for (int j = 0; j < N && extra > 0; j++) if (j != i && k[j] < kmax && !(hero && j == 0)) { k[j]++; extra--; } }

        // Bridge boxes, filled from both sides.
        Box[] bridge = new Box[N];
        for (int c = 1; c < N; c++) {
            float[] v = bridgeY(layout, c, H, MV);
            bridge[c] = new Box(0, v[0], 0, v[1]);
        }
        int col = 0;
        for (int i = 0; i < N; i++) {
            float S = i == 0 ? M : i * (float) W, E = i == N - 1 ? N * (float) W - M : (i + 1) * (float) W;
            ArrayList<float[]> pieces = new ArrayList<>(); // {type, weight}: 0 left bridge part, 1 column(1), 2 column(2), 3 right bridge part
            if (i > 0) pieces.add(new float[]{0, bridgeHalf(layout, i, true, hero)});
            int left = k[i];
            while (left > 0) {
                if (flowLike && left >= 2) {
                    pieces.add(new float[]{2, 0.95f});
                    left -= 2;
                } else {
                    pieces.add(new float[]{1, 1f});
                    left--;
                }
            }
            if (i < N - 1) pieces.add(new float[]{3, bridgeHalf(layout, i + 1, false, hero)});
            float sum = 0;
            for (float[] q : pieces) sum += q[1];
            float avail = E - S - g * (pieces.size() - 1), x = S;
            for (int j = 0; j < pieces.size(); j++) {
                float[] q = pieces.get(j);
                float w = avail * q[1] / sum;
                // Bridge parts touch the cut itself; everything else keeps a gap.
                if (q[0] == 0) {
                    bridge[i].r = x + w;
                } else if (q[0] == 3) {
                    bridge[i + 1].l = x;
                } else {
                    float[][] ys = columnY(layout, (int) q[0], col++, H, MV, g);
                    for (float[] y : ys) p.boxes.add(new Box(x, y[0], x + w, y[1]));
                }
                x += w + g;
            }
        }
        for (int c = 1; c < N; c++) p.boxes.add(bridge[c]);
        if (N == 1 && p.boxes.isEmpty()) p.boxes.add(new Box(M, MV, W - M, H - MV));
        // Reading order: left to right, then top to bottom.
        p.boxes.sort((a, b) -> Math.abs(a.l - b.l) > 1 ? Float.compare(a.l, b.l) : Float.compare(a.t, b.t));
        for (int i = 0; i < p.boxes.size(); i++) p.boxes.get(i).photo = i;
        if (layout == FILM) {
            float top = Float.MAX_VALUE, bot = 0;
            for (Box b : p.boxes) { top = Math.min(top, b.t); bot = Math.max(bot, b.b); }
            float m = H * 0.07f;
            p.film = new float[]{top - m, bot + m};
        }
        if (layout == STAGGER || layout == SCATTER) {
            // Alternate high and low along the strip.
            float hh = (H - 2 * MV) * (layout == STAGGER ? 0.6f : 0.56f);
            for (Box b : p.boxes) {
                boolean high = b.photo % 2 == 0;
                float top = high ? MV : H - MV - hh;
                float d = top - b.t;
                b.t += d;
                b.b = b.t + hh;
            }
        }
        if (layout == SCATTER) {
            for (Box b : p.boxes) {
                int i = b.photo;
                float sign = i % 2 == 0 ? -1 : 1;
                b.rot = sign * (2.5f + (i * 37 % 5) * 0.8f) * Math.min(1f, 600f / b.w());
                b.border = true;
                float sh = (((i * 53) % 7) - 3) * H * 0.012f;
                b.t += sh;
                b.b += sh;
            }
        }
        return p;
    }

    private static int capacity(int N, int kmax, boolean hero) { return (hero ? N - 1 : N) * kmax; }

    /** How much of a bridge's width sits on one side of its cut, as a weight among that slide's pieces. */
    private static float bridgeHalf(int layout, int cut, boolean rightSide, boolean hero) {
        if (hero && cut == 1) return rightSide ? 1.1f : 1f;
        if (layout == FLOW || layout == HERO) return cut % 2 == 1 ? 0.75f : 0.5f;
        return 0.55f;
    }

    private static float[] bridgeY(int layout, int cut, int H, float MV) {
        float full = H - 2 * MV;
        if (layout == HERO && cut == 1) return new float[]{MV, H - MV};
        if (layout == FLOW || layout == HERO) {
            if (cut % 2 == 1 && layout == FLOW) return new float[]{MV, H - MV};
            float h = full * 0.62f;
            return cut % 4 == 2 || layout == HERO && cut % 2 == 1 ? new float[]{MV, MV + h} : new float[]{H - MV - h, H - MV};
        }
        if (layout == FILM) { float h = H * 0.4f; return new float[]{(H - h) / 2, (H + h) / 2}; }
        return new float[]{MV, H - MV}; // Stagger and Scatter are moved high/low afterwards
    }

    /** Boxes of an inside column: one box, or two stacked. */
    private static float[][] columnY(int layout, int type, int col, int H, float MV, float g) {
        if (layout == FILM) { float h = H * 0.4f; return new float[][]{{(H - h) / 2, (H + h) / 2}}; }
        if (type == 1) {
            if (layout == FLOW || layout == HERO) {
                float h = (H - 2 * MV) * 0.78f;
                return col % 2 == 0 ? new float[][]{{H - MV - h, H - MV}} : new float[][]{{MV, MV + h}};
            }
            return new float[][]{{MV, H - MV}};
        }
        float mid = MV + (H - 2 * MV) * (col % 2 == 0 ? 0.42f : 0.58f);
        return new float[][]{{MV, mid - g / 2}, {mid + g / 2, H - MV}};
    }

    // ===================== Photo dump =====================
    /**
     * Slide 1 is the first photo full-bleed. The rest go 1–4 to a slide. seed changes how many go on each
     * slide and which way the 3-photo slides are laid out.
     */
    static Plan dump(float[] aspect, int W, int H, float gap, int seed) {
        Plan p = new Plan();
        p.W = W;
        p.H = H;
        int n = aspect.length, r = n - 1;
        int maxPhotos = 1 + (MAX_SLIDES - 1) * 4;
        if (n > maxPhotos) { p.dropped = n - maxPhotos; r = maxPhotos - 1; }
        p.boxes.add(new Box(0, 0, W, H));
        if (r <= 0) { p.slides = 1; return p; }
        double[] avg = {2.2, 1.6, 2.8, 3.4};
        int k = clamp((int) Math.round(r / avg[Math.floorMod(seed, avg.length)]), (r + 3) / 4, Math.min(r, MAX_SLIDES - 1));
        int[] cnt = new int[k];
        java.util.Arrays.fill(cnt, 1);
        Random rnd = new Random(seed * 7919L + n);
        int extra = r - k;
        while (extra > 0) {
            int i = rnd.nextInt(k);
            if (cnt[i] < 4) { cnt[i]++; extra--; }
        }
        p.slides = 1 + k;
        float m = gap;
        int photo = 1;
        for (int s = 0; s < k; s++) {
            float x0 = (s + 1) * (float) W;
            float[] area = {x0 + m, m, x0 + W - m, H - m};
            float[] as = new float[cnt[s]];
            for (int j = 0; j < cnt[s]; j++) as[j] = aspect[photo + j];
            for (float[] c : cells(area, as, gap, seed + s)) {
                Box b = new Box(c[0], c[1], c[2], c[3]);
                b.photo = photo++;
                p.boxes.add(b);
            }
        }
        return p;
    }

    /** 1 full; 2 side by side (both upright) or stacked; 3 one big and two small; 4 a 2 × 2 grid. */
    static ArrayList<float[]> cells(float[] a, float[] aspect, float g, int variant) {
        ArrayList<float[]> r = new ArrayList<>();
        float l = a[0], t = a[1], R = a[2], B = a[3], w = R - l, h = B - t;
        int n = aspect.length;
        if (n == 1) r.add(new float[]{l, t, R, B});
        else if (n == 2) {
            if (aspect[0] < 1 && aspect[1] < 1) {
                float x = l + (w - g) / 2;
                r.add(new float[]{l, t, x, B});
                r.add(new float[]{x + g, t, R, B});
            } else {
                float y = t + (h - g) / 2;
                r.add(new float[]{l, t, R, y});
                r.add(new float[]{l, y + g, R, B});
            }
        } else if (n == 3) {
            if (Math.floorMod(variant, 2) == 0) {
                float x = l + (w - g) * 0.6f, y = t + (h - g) / 2;
                r.add(new float[]{l, t, x, B});
                r.add(new float[]{x + g, t, R, y});
                r.add(new float[]{x + g, y + g, R, B});
            } else {
                float y = t + (h - g) * 0.6f, x = l + (w - g) / 2;
                r.add(new float[]{l, t, R, y});
                r.add(new float[]{l, y + g, x, B});
                r.add(new float[]{x + g, y + g, R, B});
            }
        } else {
            float x = l + (w - g) / 2, y = t + (h - g) / 2;
            r.add(new float[]{l, t, x, y});
            r.add(new float[]{x + g, t, R, y});
            r.add(new float[]{l, y + g, x, B});
            r.add(new float[]{x + g, y + g, R, B});
        }
        return r;
    }

    // ===================== Travel story =====================
    /**
     * Photo 0 is the cover. day[i] is the day number (0, 1, …) of each photo, in order; labels[d] is the date
     * shown under "Day d+1" (may be empty). Each day starts on its own slide under a "Day 1" heading, and a
     * timeline with a dot per day runs along the bottom of every slide.
     */
    static Plan story(float[] aspect, int[] day, String[] labels, String title, String sub, int W, int H, float gap) {
        return story(aspect, day, labels, null, null, title, sub, W, H, gap);
    }

    /** names[d] replaces "Day d+1" and places[d] adds a line under the date; either may be null or empty. */
    static Plan story(float[] aspect, int[] day, String[] labels, String[] names, String[] places, String title, String sub,
                      int W, int H, float gap) {
        Plan p = new Plan();
        p.W = W;
        p.H = H;
        int n = aspect.length;
        float g = Math.max(gap, W * 0.022f), M = W * 0.06f;
        int days = 0;
        for (int d : day) days = Math.max(days, d + 1);
        // Photos of each day (the cover is not repeated).
        ArrayList<ArrayList<Integer>> per = new ArrayList<>();
        for (int d = 0; d < days; d++) per.add(new ArrayList<>());
        for (int i = 1; i < n; i++) per.get(day[i]).add(i);
        // Too many days for 20 slides: the last ones are joined.
        while (per.size() > MAX_SLIDES - 1) {
            ArrayList<Integer> last = per.remove(per.size() - 1);
            per.get(per.size() - 1).addAll(last);
        }
        days = per.size();
        // Photos on a day's first slide (under its heading), then on each further slide.
        int[][] plans = {{2, 3}, {2, 4}, {3, 4}, {4, 4}};
        int f = 4, q = 4;
        boolean fits = false;
        for (int[] pl : plans) {
            if (storySlides(per, pl[0], pl[1]) <= MAX_SLIDES) { f = pl[0]; q = pl[1]; fits = true; break; }
        }
        if (!fits) {
            // Still too many: drop photos from the end of the biggest days.
            while (storySlides(per, f, q) > MAX_SLIDES) {
                ArrayList<Integer> big = per.get(0);
                for (ArrayList<Integer> l : per) if (l.size() > big.size()) big = l;
                if (big.isEmpty()) break;
                big.remove(big.size() - 1);
                p.dropped++;
            }
        }
        // Cover
        p.boxes.add(new Box(0, 0, W, H));
        p.boxes.get(0).photo = 0;
        float cx = W / 2f;
        if (title != null && !title.isEmpty()) {
            p.texts.add(new Text(title, cx, H * 0.47f, W * 0.15f, true, true));
            p.scrim = true;
        }
        if (sub != null && !sub.isEmpty()) {
            p.texts.add(new Text(sub, cx, H * 0.47f + W * (title == null || title.isEmpty() ? 0 : 0.095f), W * 0.055f, false, true));
            p.scrim = true;
        }
        int s = 1;
        ArrayList<Float> dots = new ArrayList<>();
        ArrayList<Integer> dslides = new ArrayList<>();
        float bandTop = H * 0.84f;
        for (int d = 0; d < days; d++) {
            ArrayList<Integer> ph = per.get(d);
            float x0 = s * (float) W;
            dots.add(x0 + W / 2f);
            dslides.add(s);
            String name = names != null && d < names.length && names[d] != null && !names[d].isEmpty() ? names[d] : "Day " + (d + 1);
            String date = labels != null && d < labels.length && labels[d] != null ? labels[d] : "";
            String place = places != null && d < places.length && places[d] != null ? places[d] : "";
            String sub2 = date.isEmpty() ? place : place.isEmpty() ? date : date + "  ·  " + place;
            p.texts.add(new Text(name, x0 + W / 2f, H * 0.135f, W * 0.085f, true, false));
            if (!sub2.isEmpty()) p.texts.add(new Text(sub2, x0 + W / 2f, H * 0.135f + W * 0.068f, W * 0.04f, false, false));
            int take = Math.min(f, ph.size());
            place(p, ph.subList(0, take), aspect, new float[]{x0 + M, H * 0.245f, x0 + W - M, bandTop}, g, d);
            s++;
            for (int j = take; j < ph.size(); j += q) {
                x0 = s * (float) W;
                place(p, ph.subList(j, Math.min(ph.size(), j + q)), aspect, new float[]{x0 + M, H * 0.07f, x0 + W - M, bandTop}, g, d + j);
                s++;
            }
        }
        p.slides = s;
        p.lineY = H * 0.92f;
        p.lineX0 = M;
        p.lineX1 = s * (float) W - M;
        p.dots = new float[dots.size()];
        for (int i = 0; i < p.dots.length; i++) p.dots[i] = dots.get(i);
        p.daySlide = new int[s];
        java.util.Arrays.fill(p.daySlide, -1);
        for (int d = 0; d < dslides.size(); d++) p.daySlide[dslides.get(d)] = d;
        return p;
    }

    private static int storySlides(ArrayList<ArrayList<Integer>> per, int f, int q) {
        int s = 1;
        for (ArrayList<Integer> l : per) s += 1 + (Math.max(0, l.size() - f) + q - 1) / q;
        return s;
    }

    private static void place(Plan p, java.util.List<Integer> photos, float[] aspect, float[] area, float g, int variant) {
        if (photos.isEmpty()) return;
        float[] as = new float[photos.size()];
        for (int i = 0; i < as.length; i++) as[i] = aspect[photos.get(i)];
        ArrayList<float[]> cs = cells(area, as, g, variant);
        for (int i = 0; i < cs.size(); i++) {
            float[] c = cs.get(i);
            Box b = new Box(c[0], c[1], c[2], c[3]);
            b.photo = photos.get(i);
            p.boxes.add(b);
        }
    }


    // ===================== Polaroid frames =====================
    /**
     * One photo (or two) per slide in a white instant-photo frame with a thicker bottom border and a handwritten
     * caption, tilted a little, alternating left and right. bgMode: 0 the spacing colour, 1 paper, 2 dark.
     */
    static Plan polaroid(float[] aspect, String[] captions, boolean two, int bgMode, int W, int H) {
        Plan p = new Plan();
        p.W = W;
        p.H = H;
        p.bgMode = bgMode;
        int n = aspect.length, per = two ? 2 : 1;
        int max = MAX_SLIDES * per;
        if (n > max) { p.dropped = n - max; n = max; }
        p.slides = Math.max(1, (n + per - 1) / per);
        for (int i = 0; i < n; i++) {
            int slide = i / per, k = i % per;
            boolean pair = two && (slide * 2 + 1 < n);
            float a = Math.max(0.8f, Math.min(1.25f, aspect[i])); // window shape, width / height
            float fw = pair ? W * 0.47f : W * 0.74f;
            float maxH = pair ? H * 0.48f : H * 0.84f;
            // Frame height for a frame fw wide: border + window + bottom border.
            float fh = fw * 0.055f + (fw * 0.89f) / a + fw * 0.2f;
            if (fh > maxH) { fw *= maxH / fh; fh = maxH; }
            float b = fw * 0.055f, bb = fw * 0.2f, ww = fw - 2 * b, wh = ww / a;
            float cx, cy;
            if (pair) { cx = slide * W + (k == 0 ? W * 0.3f : W * 0.7f); cy = k == 0 ? H * 0.29f : H * 0.71f; }
            else { cx = slide * W + W / 2f; cy = H * 0.48f; }
            float top = cy - fh / 2, left = cx - fw / 2;
            Box box = new Box(left + b, top + b, left + b + ww, top + b + wh);
            box.photo = i;
            box.fb = b;
            box.fbb = bb;
            float sign = (i % 2 == 0) ? -1 : 1;
            box.rot = sign * (2f + (i * 7 % 3) * 0.9f);
            p.boxes.add(box);
            String cap = captions != null && i < captions.length ? captions[i] : null;
            if (cap != null && !cap.isEmpty()) {
                Text t = new Text(cap, cx, box.b + bb * 0.62f, fw * 0.085f, false, false);
                t.hand = true;
                t.rot = box.rot;
                t.px = (box.l + box.r) / 2;
                t.py = (box.t + box.b + bb) / 2;
                t.maxW = ww * 0.95f;
                p.texts.add(t);
            }
        }
        return p;
    }

    // ===================== Before / after =====================
    /**
     * Photos come in pairs (before, after). Each pair fills two slides, with a slider handle on the cut between
     * them; with one set, both halves share a slide and the handle sits in its middle.
     */
    static Plan beforeAfter(int pairs, boolean one, int W, int H) {
        Plan p = new Plan();
        p.W = W;
        p.H = H;
        pairs = Math.min(pairs, one ? MAX_SLIDES : MAX_SLIDES / 2);
        p.slides = one ? pairs : pairs * 2;
        for (int k = 0; k < pairs; k++) {
            float x0 = (one ? k : 2 * k) * (float) W, mid = one ? x0 + W / 2f : x0 + W;
            Box before = new Box(x0, 0, x0 + W, H), after = new Box(one ? x0 : x0 + W, 0, one ? x0 + W : x0 + 2 * W, H);
            before.photo = 2 * k;
            after.photo = 2 * k + 1;
            if (one) { before.clip = new float[]{x0, 0, mid, H}; after.clip = new float[]{mid, 0, x0 + W, H}; }
            p.boxes.add(before);
            p.boxes.add(after);
            p.handles.add(mid);
            Text b = new Text("BEFORE", x0 + W * 0.15f, H * 0.085f, W * 0.036f, true, true);
            b.pill = true;
            Text a = new Text("AFTER", (one ? x0 + W : x0 + 2 * W) - W * 0.14f, H * 0.085f, W * 0.036f, true, true);
            a.pill = true;
            p.texts.add(b);
            p.texts.add(a);
        }
        return p;
    }

    // ===================== Zoom-in detail =====================
    /**
     * Slide 1 is the whole photo (pw × ph) with numbered marks; each region (fractions l, t, r, b of the photo)
     * then gets a slide of its own, filled by that close-up. Regions are widened or heightened to the slide shape.
     */
    static Plan zoom(int pw, int ph, float[][] regions, boolean circles, int W, int H) {
        Plan p = new Plan();
        p.W = W;
        p.H = H;
        p.circles = circles;
        int n = Math.min(3, regions.length);
        p.slides = 1 + n;
        p.warn = new boolean[p.slides];
        // The whole photo, fitted inside the first slide.
        float m = W * 0.05f, aw = W - 2 * m, ah = H - 2 * m, s = Math.min(aw / pw, ah / ph);
        float fw = pw * s, fh = ph * s, fx = (W - fw) / 2, fy = (H - fh) / 2;
        Box whole = new Box(fx, fy, fx + fw, fy + fh);
        p.boxes.add(whole);
        for (int i = 0; i < n; i++) {
            float[] r = fitRegion(regions[i], pw, ph, W / (float) H);
            p.marks.add(new float[]{fx + r[0] * fw, fy + r[1] * fh, fx + r[2] * fw, fy + r[3] * fh, i + 1});
            float x0 = (i + 1) * (float) W;
            Box close = new Box(x0, 0, x0 + W, H);
            close.src = r;
            p.boxes.add(close);
            p.warn[i + 1] = Math.min((r[2] - r[0]) * pw, (r[3] - r[1]) * ph) < 540;
            Text t = new Text(String.valueOf(i + 1), x0 + W * 0.1f, H * 0.075f + W * 0.017f, W * 0.05f, true, true);
            t.pill = true;
            p.texts.add(t);
        }
        return p;
    }

    /** A region (fractions of the photo) made the slide's shape around its centre, kept inside the photo. */
    static float[] fitRegion(float[] r, int pw, int ph, float slideAspect) {
        float cx = (r[0] + r[2]) / 2 * pw, cy = (r[1] + r[3]) / 2 * ph;
        float w = Math.max(8, (r[2] - r[0]) * pw), h = Math.max(8, (r[3] - r[1]) * ph);
        if (w / h > slideAspect) h = w / slideAspect; else w = h * slideAspect;
        if (w > pw) { w = pw; h = w / slideAspect; }
        if (h > ph) { h = ph; w = h * slideAspect; }
        float l = Math.max(0, Math.min(pw - w, cx - w / 2)), t = Math.max(0, Math.min(ph - h, cy - h / 2));
        return new float[]{l / pw, t / ph, (l + w) / pw, (t + h) / ph};
    }

    // ===================== Profile grid =====================
    /** Instagram's gap between grid tiles, in post pixels (about 1 dp on a phone, for a 1080-wide post). */
    static final int GRID_GAP = 9;

    /**
     * Where each tile of a big photo split over the profile grid comes from: tiles (rows × 3, top-left first)
     * of 1080 × 1440, on a canvas of 3 tiles across with GRID_GAP between, so the photo lines up across the
     * gaps. Returns {canvas width, canvas height} and fills tiles with {l, t} on that canvas.
     */
    static int[] gridSplit(int rows, ArrayList<int[]> tiles) {
        int tw = 1080, th = 1440;
        for (int r = 0; r < rows; r++)
            for (int c = 0; c < 3; c++) tiles.add(new int[]{c * (tw + GRID_GAP), r * (th + GRID_GAP)});
        return new int[]{3 * tw + 2 * GRID_GAP, rows * th + (rows - 1) * GRID_GAP};
    }

    /** Posting number (1 = posted first) of grid tile k (0 = top-left) of n: the bottom-right goes first. */
    static int postNumber(int k, int n) { return n - k; }

    static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }
}
