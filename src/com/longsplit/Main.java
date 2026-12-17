package com.longsplit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.function.IntConsumer;

public class Main extends Activity {
    private static final int SPLIT = 1, ATTACH = 2, GRID = 3, STITCH = 4, PAGES = 5, PDF = 6, EDIT = 7, CAROUSEL = 8, GRIDPLAN = 9,
            SCAN = 10, MERGE = 11, PSPLIT = 12, ARRANGE = 13, COMPRESS = 14, TOIMG = 15, NUMBERS = 16,
            RESIZE = 17, CONVERT = 18, PRESET = 19, CROP = 20, ADJUST = 21, FILTERS = 22, BLUR = 23, BORDER = 24, CLEAN = 25,
            STORYMAKER = 26, REELCOVER = 27, WSTATUS = 28;
    private static final int REQ_CAM = 300;
    private static final int ADD_MORE = 100;
    private static final int BG = 0xFF0E1014, CARD = 0xFF181B22, CARD2 = 0xFF242833, TEXT = 0xFFF1F3F7,
            SUB = 0xFF9AA3B2, ACCENT = 0xFF6C7CFF, TEAL = 0xFF2FB3A3, AMBER = 0xFFE59A3C, PINK = 0xFFD9578C,
            SKY = 0xFF3A9BE0, RED = 0xFFE5554F, VIOLET = 0xFF9B6BEA, ORANGE = 0xFFEF6A3A, MAGENTA = 0xFFC2407F;
    private static final String PDF_MIME = "application/pdf", SHORTCUT = "com.longsplit.SHORTCUT";
    private SharedPreferences prefs;

    /** One output file. Until saved it is a pending MediaStore item that the gallery does not show. */
    private static class Out {
        Uri uri;
        String mime, name;
        Bitmap thumb;
        /** Profile grid: the tile's place in the grid (0 = top left) and its posting number. */
        int gridPos, post;
    }

    private ArrayList<Out> results = new ArrayList<>();
    private boolean saved;
    private int job, lastMode, lastJoins;
    private ArrayList<Uri> lastUris;
    private String lastSize = "";

    // Changes made after a result was made; kept when the result is made again.
    private int[] cutOverride, lastCuts;
    private int lastCols, lastSrcH;
    private float[][] tileOff;
    private final ArrayList<Edits.Op> edits = new ArrayList<>();

    // ===================== UI helpers =====================
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private int pref(String k) {
        return prefs.getInt(k, k.equals("smart") || k.equals("psmart") || k.equals("size") ? 1 : 0);
    }

    private GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private Drawable pressable(Drawable bg) { return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null); }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private View iconBox(int res, int color) { return iconBox(res, color, 52); }

    private View iconBox(int res, int color, int size) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        i.setScaleType(ImageView.ScaleType.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{color, (color & 0x00FFFFFF) | 0x88000000});
        g.setCornerRadius(dp(size * 0.3f));
        i.setBackground(g);
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return i;
    }

    private LinearLayout header(int icon, int color, String title, String desc) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(iconBox(icon, color));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), 0, 0, 0);
        col.addView(text(title, 18, TEXT, true));
        TextView d = text(desc, 14, SUB, false);
        d.setPadding(0, dp(3), 0, 0);
        col.addView(d);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(18), dp(18), dp(18));
        c.setBackground(round(CARD, 22));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView pill(String label, int bg, View.OnClickListener l) {
        TextView t = text(label, 15, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12), dp(14), dp(12), dp(14));
        t.setBackground(pressable(round(bg, 14)));
        t.setOnClickListener(l);
        return t;
    }

    private TextView smallPill(String label, View.OnClickListener l) {
        TextView t = text(label, 14, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(dp(8), dp(11), dp(8), dp(11));
        t.setBackground(pressable(round(CARD2, 12)));
        t.setOnClickListener(l);
        return t;
    }

    private View seg(String label, String key, String... opts) { return seg(label, key, i -> { }, opts); }

    /** A labelled set of choice chips (rows of up to 4), remembered between launches. */
    private View seg(String label, String key, IntConsumer onChange, String... opts) {
        int[] sel = {pref(key)};
        return chips(label, opts, sel, i -> {
            prefs.edit().putInt(key, i).apply();
            onChange.accept(i);
        });
    }

    /** A labelled set of choice chips. onPick runs only when the choice changes. */
    private LinearLayout chips(String label, String[] opts, int[] sel, IntConsumer onPick) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(label == null ? 8 : 14), 0, 0);
        if (label != null) box.addView(text(label, 13, SUB, false));
        TextView[] cs = new TextView[opts.length];
        int perRow = opts.length > 4 ? 4 : opts.length;
        LinearLayout row = null;
        for (int i = 0; i < opts.length; i++) {
            if (i % perRow == 0) {
                row = new LinearLayout(this);
                row.setPadding(0, dp(6), 0, 0);
                box.addView(row);
            }
            TextView t = text(opts[i], 14, TEXT, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(4), dp(10), dp(4), dp(10));
            t.setSingleLine(true);
            final int idx = i;
            t.setOnClickListener(v -> {
                boolean changed = sel[0] != idx;
                sel[0] = idx;
                paint(cs, idx);
                if (changed) onPick.accept(idx);
            });
            cs[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i % perRow > 0) lp.leftMargin = dp(6);
            row.addView(t, lp);
        }
        for (int i = opts.length % perRow; i > 0 && i < perRow; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
            lp.leftMargin = dp(6);
            row.addView(new View(this), lp);
        }
        paint(cs, sel[0]);
        return box;
    }

    private void paint(TextView[] cs, int sel) {
        for (int i = 0; i < cs.length; i++) {
            cs[i].setBackground(pressable(round(i == sel ? ACCENT : CARD2, 12)));
            cs[i].setTextColor(i == sel ? Color.WHITE : SUB);
        }
    }

    private ImageView iconBtn(int res, View.OnClickListener l) {
        ImageView i = new ImageView(this);
        i.setImageResource(res);
        i.setScaleType(ImageView.ScaleType.CENTER);
        i.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, null));
        i.setOnClickListener(l);
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        return i;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private LinearLayout.LayoutParams fullWidth(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(top);
        return lp;
    }

    private void addAction(LinearLayout row, View v, boolean gap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (gap) lp.leftMargin = dp(10);
        row.addView(v, lp);
    }

    private TextView section(String s) {
        TextView t = text(s, 12, SUB, true);
        t.setLetterSpacing(0.12f);
        t.setPadding(dp(4), dp(14), 0, 0);
        return t;
    }

    // ===================== Navigation =====================
    private static final String[] TITLES = {"", "Long split", "Attach photos", "Grid collage", "Stitch screenshots",
            "Split into pages", "Images to PDF", "Edit image", "Instagram carousel", "Profile grid", "Scan to PDF", "Merge PDFs",
            "Split or extract", "Arrange pages", "Compress PDF", "PDF to images", "Page numbers and stamp", "Resize to KB",
            "Convert format", "Photo presets", "Crop, rotate, flip", "Adjust", "Filters", "Tap to blur", "Border and corners",
            "Clean before sharing", "Story maker", "Reel cover", "WhatsApp status"};
    private static final String[] SHORT = {"", "Tall image into columns", "Join 2 or more photos", "Photos in tiles",
            "Screenshots into one long image", "Long image into pages", "Images into one PDF",
            "Hide parts, add text, arrows and boxes", "Swipeable posts for Instagram", "Plan your grid, or split a photo across it",
            "Photos of paper into a clean PDF", "Join PDFs into one", "Take pages out of a PDF", "Reorder, turn or remove pages",
            "Make a PDF smaller", "Every page as a picture", "Number pages, add a stamp", "Fit a file size, such as under 50 KB",
            "HEIC, WebP, PNG and JPG", "Passport, visa and DP photos", "Crop, turn, mirror and straighten",
            "Brightness, contrast, warmth, colour", "5 film looks for one or many photos", "Hide faces and number plates",
            "Frame, padding and round corners", "Remove location and camera details",
            "9:16 slides for Instagram Stories", "A Reel cover that also looks right in your grid", "Long images and photos as status pages"};
    /** Shorter descriptions for the compact Home tiles. */
    private static final String[] TILE = {"", "Into columns", "Join photos", "Photos in tiles", "Join screenshots",
            "Into pages", "Images to one PDF", "Hide, text, arrows", "Swipeable posts", "Plan posts, split a photo",
            "Camera to clean PDF", "Join PDFs", "Take pages out", "Reorder, turn, delete", "Make it smaller", "Pages as pictures",
            "Numbers, stamp", "Fit a file size", "To JPG, PNG, WebP", "Passport, visa, DP",
            "Crop, turn, mirror", "Light and colour", "5 film looks", "Faces, plates", "Frame, round corners", "Remove location",
            "9:16 Story slides", "Grid part marked", "Status pages in order"};
    private static final String[] HOW = {"",
            "Pick one or more tall images. Each is cut into columns and the parts are placed side by side.",
            "Pick photos, then put them in order. Each is added to the right of, or below, the one before.",
            "Pick up to 9 photos, then put them in order. Each becomes a tile, filled left to right.",
            "Take overlapping screenshots while scrolling, then pick them and check the order. Repeated parts are removed.",
            "Pick a long image. It is cut into pages of the shape you choose, at full width, between lines of text. The last page is padded so all pages match.",
            "Pick up to 50 images and put them in order. Each becomes one page of a PDF. Very tall images are split over several pages, between lines of text.",
            "Pick an image. Hide private parts (pixelate, blur or a solid box), or add text, arrows and boxes.",
            "Pick a design and photos. You get up to 20 slides of the same shape, ready to post in order as one carousel.",
            "See how your next posts will look on your profile, or split one big photo into 3, 6 or 9 posts that join up in the grid.",
            "Take photos of paper one after another with your camera; each page is straightened and cleaned up. Press Back in the camera when done, check the pages, then make the PDF.",
            "Pick 2 or more PDFs, put them in order, and they are joined into one. Pages are copied as they are, so text stays selectable.",
            "Pick a PDF, then choose pages by tapping them or typing ranges like 1-3, 5, 8-10. Take them out as one PDF, one PDF per page, or in parts of N pages.",
            "Pick a PDF to see all its pages. Long-press and drag to reorder; select pages to turn or delete them.",
            "Pick a PDF to make it smaller. Its pages are made into pictures, so text can no longer be selected or searched.",
            "Pick a PDF; each page (or the ones you choose) is saved as a picture in Pictures/LongSplit, in a folder named after the PDF.",
            "Pick a PDF to number its pages and, if you like, add a stamp such as CONFIDENTIAL or your name. The pages are kept as they are.",
            "Pick one or more images and a size limit. Each is saved as a JPG just under it, at the best quality that fits; if needed it is made smaller in pixels too. Good for exam and job forms.",
            "Pick up to 50 images, such as HEIC photos from an iPhone, and the format to save them in. Names are kept; location and camera details are not copied.",
            "Pick a photo taken against a plain light wall. Move and zoom it so the face fits the oval, then save the photo, and for passport and visa a 4 × 6 in sheet of copies to print.",
            "Pick a photo. Drag the corners of the box to crop, pick a shape such as 1:1 or 4:5, turn it, mirror it, or straighten a tilted horizon.",
            "Pick a photo and slide brightness, contrast, warmth and saturation until it looks right.",
            "Pick up to 20 photos, such as a carousel, and one of 5 film looks. The same look and strength go on every photo, so they match.",
            "Pick a photo. Faces are found and blurred for you. Tap anything else, such as a number plate, to blur it too, or tap a box to remove it.",
            "Pick a photo to give it padding in a colour (or a blur of itself), rounded corners, and if you like a fixed shape such as 1:1 for Instagram.",
            "Pick up to 50 photos. Their location, camera, date and other hidden details are removed, so they are safe to share. The picture itself is not changed.",
            "Pick a design and photos. You get 9:16 slides (1080 × 1920) in the same seamless styles as the carousel, ready to post in order as Stories.",
            "Pick a photo and place it on a 9:16 cover. The middle 3:4 part, marked on screen, is what shows in your profile grid. Add a title if you like.",
            "Pick a long screenshot or several photos. Long images are cut into full-screen 9:16 pages between lines of text; other photos fill a page with a background. Share them to your status in order."};
    private static final String[] BUTTONS = {"", "Choose image(s)", "Choose photos", "Choose photos", "Choose screenshots",
            "Choose image", "Choose images", "Choose image", "Choose photos", "Choose photos", "Start scanning", "Choose PDFs",
            "Choose PDF", "Choose PDF", "Choose PDF", "Choose PDF", "Choose PDF", "Choose image(s)", "Choose images", "Choose photo", "Choose photo", "Choose photo",
            "Choose photos", "Choose photo", "Choose photo", "Choose photos", "Choose photos", "Choose photo", "Choose images"};
    private static final int[] MAX = {0, 50, 20, 9, 40, 10, 50, 1, 60, 9, 0, 50, 1, 1, 1, 1, 1, 50, 50, 1, 1, 1, 20, 1, 1, 50, 60, 1, 30};
    private static final int[] ICONS = {0, R.drawable.ic_split, R.drawable.ic_attach, R.drawable.ic_grid, R.drawable.ic_stitch,
            R.drawable.ic_pages, R.drawable.ic_pdf, R.drawable.ic_edit, R.drawable.ic_carousel, R.drawable.ic_gridplan, R.drawable.ic_scan,
            R.drawable.ic_merge, R.drawable.ic_cut, R.drawable.ic_arrange, R.drawable.ic_compress, R.drawable.ic_toimg, R.drawable.ic_numbers,
            R.drawable.ic_resize, R.drawable.ic_convert, R.drawable.ic_preset, R.drawable.ic_crop, R.drawable.ic_adjust,
            R.drawable.ic_filter, R.drawable.ic_blur, R.drawable.ic_border, R.drawable.ic_clean, R.drawable.ic_story,
            R.drawable.ic_reel, R.drawable.ic_status};
    private static final int[] COLORS = {0, ACCENT, TEAL, AMBER, PINK, SKY, RED, VIOLET, ORANGE, MAGENTA, TEAL, RED, SKY, AMBER, VIOLET,
            PINK, ACCENT, TEAL, VIOLET, ORANGE, AMBER, SKY, PINK, RED, TEAL, ACCENT, MAGENTA, VIOLET, TEAL};
    /** Home tabs and their tools (rows of 2; an odd last one goes across the full width). */
    private static final String[] TAB_NAMES = {"Image", "PDF", "Edit", "Social"};
    private static final String[] TAB_LINES = {"Split, join, resize and convert images.", "Make, scan, join, split and tidy PDFs.",
            "Crop, adjust, filter, blur and tidy photos.", "Carousels, Stories, Reel covers and WhatsApp status."};
    private static final int[] TAB_ICONS = {R.drawable.ic_split, R.drawable.ic_pdf, R.drawable.ic_edit, R.drawable.ic_carousel};
    private static final int[][] TABS = {{SPLIT, PAGES, ATTACH, GRID, STITCH, RESIZE, CONVERT, PRESET}, {PDF, SCAN, MERGE, PSPLIT, ARRANGE, COMPRESS, TOIMG, NUMBERS},
            {EDIT, CROP, ADJUST, FILTERS, BLUR, BORDER, CLEAN}, {CAROUSEL, GRIDPLAN, STORYMAKER, REELCOVER, WSTATUS}};

    private static boolean isPdfTool(int m) { return isPdfMode(m) || m == PDF; }

    /** Scan and the PDF tools after it. */
    private static boolean isPdfMode(int m) { return m >= SCAN && m <= NUMBERS; }

    /** The 2.0 image tools: plain outputs, no style settings, edits or mark. */
    private static boolean isPlainImage(int m) { return m == RESIZE || m == CONVERT || m == PRESET || m == REELCOVER || m == WSTATUS; }

    /** The 2.0 Edit tools, each with its own editing page (Clean has none). */
    private static boolean isEditTool(int m) { return m >= CROP && m <= CLEAN; }

    /** Most images a tool takes; for the carousel it depends on the design. */
    private int max(int m) {
        if (m == GRIDPLAN) return pref("gpm") == 1 ? 1 : 9;
        if (m != CAROUSEL) return MAX[m];
        return new int[]{1, 20, 60, 40, pref("cptwo") == 1 ? 40 : 20, 20, 1}[design()];
    }

    private int design() { return Math.max(0, Math.min(Carousel.DESIGNS - 1, pref("cdes"))); }

    /** Fewest images a tool needs. */
    private int min(int m) {
        if (m == ATTACH || m == STITCH) return 2;
        if (m == CAROUSEL) return new int[]{1, 2, 2, 2, 1, 2, 1}[design()];
        if (m == GRIDPLAN) return pref("gpm") == 1 ? 1 : 3;
        return 1;
    }

    private final ArrayList<Runnable> stack = new ArrayList<>();
    private final Runnable resultScreen = this::result, orderScreen = this::order, editScreen = this::editor;
    private FrameLayout host;
    private LinearLayout content, bottom;
    private Object backCb;
    private boolean resBusy;
    private String resMsg = "", resInfo = "";
    private int pageToken;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        host = new FrameLayout(this);
        host.setBackgroundColor(BG);
        host.setFitsSystemWindows(true);
        setContentView(host);
        go(this::home);
        if (b == null) {
            cleanStale();
            handleIntent(getIntent());
        }
    }

    @Override
    protected void onDestroy() {
        // Nothing is restored after this, so unsaved results would only be left behind.
        job++;
        if (!saved) for (Out o : results) remove(o.uri);
        results = new ArrayList<>();
        super.onDestroy();
    }

    private Runnable top() { return stack.get(stack.size() - 1); }

    private void go(Runnable screen) { stack.add(screen); screen.run(); updateBack(); }

    private void back() {
        if (stack.size() <= 1) { finish(); return; }
        if (top() == resultScreen) leaveResult(true);
        stack.remove(stack.size() - 1);
        top().run();
        updateBack();
    }

    /** Closes the current screen without the checks of back(), returning to the one below. */
    private void pop() {
        stack.remove(stack.size() - 1);
        top().run();
        updateBack();
    }

    private void updateBack() {
        if (Build.VERSION.SDK_INT < 33) return;
        OnBackInvokedDispatcher d = getOnBackInvokedDispatcher();
        if (stack.size() > 1 && backCb == null) {
            OnBackInvokedCallback cb = this::back;
            backCb = cb;
            d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
        } else if (stack.size() <= 1 && backCb != null) {
            d.unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCb);
            backCb = null;
        }
    }

    @Override
    public void onBackPressed() { if (stack.size() > 1) back(); else super.onBackPressed(); }

    private void page(String title, boolean showBack, View topRight) { page(title, showBack, topRight, true); }

    /**
     * Builds an empty page: top bar, content, and a bottom area for main buttons. With scroll off,
     * content fills the space between and does not scroll (for the editors).
     */
    private void page(String title, boolean showBack, View topRight, boolean scroll) {
        pageToken++;
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(dp(64));
        bar.setPadding(dp(showBack ? 6 : 20), dp(showBack ? 4 : 20), dp(10), dp(4));
        if (showBack) bar.addView(iconBtn(R.drawable.ic_back, v -> back()));
        TextView t = text(title, showBack ? 21 : 30, TEXT, true);
        t.setPadding(showBack ? dp(6) : 0, 0, 0, 0);
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        if (topRight != null) bar.addView(topRight);
        outer.addView(bar);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        if (scroll) {
            ScrollView sv = new ScrollView(this);
            content.setPadding(dp(20), dp(4), dp(20), dp(20));
            sv.addView(content);
            outer.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        } else {
            content.setPadding(dp(16), 0, dp(16), 0);
            outer.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        }
        bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(dp(20), dp(8), dp(20), dp(16));
        outer.addView(bottom);
        host.removeAllViews();
        host.addView(outer);
        outer.setAlpha(0f);
        outer.animate().alpha(1f).setDuration(160).start();
    }

    /** Runs work off the main thread, then the UI part only if the same page is still showing. */
    private interface Work<T> { T run() throws Throwable; }

    private interface Done<T> { void run(T t); }

    private <T> void async(Work<T> w, Done<T> ok, Done<Throwable> fail) {
        int tok = pageToken;
        new Thread(() -> {
            try {
                T r = w.run();
                runOnUiThread(() -> { if (tok == pageToken) ok.run(r); });
            } catch (Throwable t) {
                runOnUiThread(() -> { if (tok == pageToken) fail.run(t); });
            }
        }).start();
    }

    private TextView loading(FrameLayout f) {
        TextView t = text("Loading…", 15, SUB, false);
        t.setGravity(Gravity.CENTER);
        f.addView(t, new FrameLayout.LayoutParams(-1, -1));
        return t;
    }

    // ===================== Home =====================
    private void home() {
        pendingShared = null;
        int tab = Math.max(0, Math.min(TABS.length - 1, pref("tab")));
        page("LongSplit", false, iconBtn(R.drawable.ic_tune, v -> go(this::settings)));
        content.addView(text(TAB_LINES[tab], 14, SUB, false));
        int[] tools = TABS[tab];
        for (int r = 0; r < (tools.length + 1) / 2; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int c = 0; c < 2 && r * 2 + c < tools.length; c++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c == 1) lp.leftMargin = dp(10);
                row.addView(tile(tools[r * 2 + c]), lp);
            }
            content.addView(row, fullWidth(r == 0 ? 14 : 10));
        }
        LinearLayout recent = new LinearLayout(this);
        recent.setOrientation(LinearLayout.VERTICAL);
        content.addView(recent, fullWidth(0));
        if (tab == 0 || tab == 2) content.addView(outputRow(), fullWidth(14));
        // Tabs along the bottom.
        bottom.setPadding(dp(8), dp(6), dp(8), dp(8));
        LinearLayout nav = new LinearLayout(this);
        nav.setBackground(round(CARD, 22));
        nav.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < TABS.length; i++) {
            int idx = i;
            LinearLayout b = new LinearLayout(this);
            b.setOrientation(LinearLayout.VERTICAL);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, dp(7), 0, dp(6));
            ImageView ic = new ImageView(this);
            ic.setImageResource(TAB_ICONS[i]);
            ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ic.setImageTintList(ColorStateList.valueOf(i == tab ? Color.WHITE : SUB));
            b.addView(ic, new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView l = text(TAB_NAMES[i], 12, i == tab ? Color.WHITE : SUB, i == tab);
            l.setPadding(0, dp(3), 0, 0);
            l.setGravity(Gravity.CENTER);
            b.addView(l);
            b.setBackground(pressable(round(i == tab ? CARD2 : CARD, 18)));
            b.setContentDescription(TAB_NAMES[i] + " tab");
            b.setOnClickListener(v -> { if (idx != pref("tab")) { prefs.edit().putInt("tab", idx).apply(); home(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) lp.leftMargin = dp(4);
            nav.addView(b, lp);
        }
        bottom.addView(nav);
        async(() -> queryRecent(tab), list -> showRecent(recent, list), t -> { });
    }

    /** A compact Home tile: icon on the left, name and a short description on the right. */
    private View tile(int m) {
        LinearLayout t = new LinearLayout(this);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(12), dp(12), dp(10), dp(12));
        t.setMinimumHeight(dp(76));
        t.setBackground(pressable(round(CARD, 20)));
        t.addView(iconBox(ICONS[m], COLORS[m], 40));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(10), 0, 0, 0);
        TextView ti = text(TITLES[m], 15, TEXT, true);
        ti.setMaxLines(2);
        col.addView(ti);
        TextView d = text(TILE[m], 12, SUB, false);
        d.setSingleLine(true);
        d.setEllipsize(android.text.TextUtils.TruncateAt.END);
        d.setPadding(0, dp(2), 0, 0);
        col.addView(d);
        t.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        t.setContentDescription(TITLES[m]);
        t.setOnClickListener(v -> go(() -> tool(m)));
        return t;
    }

    private String summary() {
        String[] size = {"Small", "Medium", "Original"}, fmt = {"Auto format", "JPG", "PNG"},
                gap = {"No spacing", "Thin spacing", "Thick spacing"},
                trim = {"", "  ·  Trim status bar", "  ·  Trim both bars"},
                corner = {"", "  ·  Small corners", "  ·  Large corners"},
                frame = {"", "  ·  Thin frame", "  ·  Thick frame"};
        return fmt[pref("fmt2")] + "  ·  " + size[pref("size")] + "  ·  " + gap[pref("gap")] + trim[pref("trim")]
                + corner[pref("corner")] + frame[pref("frame")];
    }

    private View outputRow() {
        LinearLayout s = new LinearLayout(this);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.setPadding(dp(18), dp(12), dp(14), dp(12));
        s.setBackground(pressable(round(CARD, 22)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text("Output settings", 15, TEXT, true));
        TextView d = text(summary(), 13, SUB, false);
        d.setPadding(0, dp(3), 0, 0);
        col.addView(d);
        s.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        ImageView chev = new ImageView(this);
        chev.setImageResource(R.drawable.ic_chev);
        s.addView(chev);
        s.setOnClickListener(v -> go(this::settings));
        return s;
    }

    // ---- Recent results ----
    private static class Recent {
        Uri uri;
        String mime, name;
        long date;
        Bitmap thumb;
    }

    /** The newest results this app saved: images in Pictures/LongSplit and PDFs in Download/LongSplit. */
    /** Recent results for a Home tab: Image (plain images), PDF (PDFs and PDF pages as images), Edit (edits), Social (sets). */
    private ArrayList<Recent> queryRecent(int tab) {
        ArrayList<Recent> all = new ArrayList<>();
        Uri[] bases = {MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Downloads.EXTERNAL_CONTENT_URI};
        String[] dirs = {Environment.DIRECTORY_PICTURES + "/LongSplit%", Environment.DIRECTORY_DOWNLOADS + "/LongSplit%"};
        String[] proj = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.RELATIVE_PATH};
        String sel = MediaStore.MediaColumns.OWNER_PACKAGE_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
        for (int i = 0; i < 2; i++) {
            try (Cursor c = getContentResolver().query(bases[i], proj, sel, new String[]{getPackageName(), dirs[i]},
                    MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
                while (c != null && c.moveToNext() && all.size() < 30) {
                    String name = c.getString(2), rel = c.getString(4) == null ? "" : c.getString(4);
                    // A carousel shows once, as its cover.
                    if (isCarouselSlide(name) && !isCarouselCover(name)) continue;
                    boolean set = isCarouselSlide(name) || name != null && name.startsWith(REEL_PREFIX), edit = name != null && name.startsWith(EDIT_PREFIX), pdf = i == 1,
                            sub = !pdf && !rel.replaceAll("/+$", "").equals(Environment.DIRECTORY_PICTURES + "/LongSplit");
                    boolean keep = tab == 1 ? pdf || sub : tab == 2 ? edit && !sub : tab == 3 ? set : !pdf && !sub && !set && !edit;
                    if (!keep) continue;
                    Recent r = new Recent();
                    r.uri = ContentUris.withAppendedId(bases[i], c.getLong(0));
                    r.mime = c.getString(1);
                    r.name = name;
                    r.date = c.getLong(3);
                    all.add(r);
                }
            } catch (Exception ignored) { }
        }
        all.sort((a, b) -> Long.compare(b.date, a.date));
        ArrayList<Recent> top = new ArrayList<>(all.subList(0, Math.min(10, all.size())));
        for (Recent r : top) {
            try { r.thumb = getContentResolver().loadThumbnail(r.uri, new Size(dp(96), dp(96)), null); } catch (Exception ignored) { }
        }
        return top;
    }

    private void showRecent(LinearLayout box, ArrayList<Recent> list) {
        box.removeAllViews();
        if (list.isEmpty()) return;
        box.addView(section("RECENT"));
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < list.size(); i++) {
            Recent r = list.get(i);
            FrameLayout f = new FrameLayout(this);
            f.setBackground(pressable(round(CARD, 14)));
            f.setClipToOutline(true);
            f.setContentDescription(r.name);
            if (r.thumb != null) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(r.thumb);
                f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            } else {
                ImageView iv = new ImageView(this);
                iv.setImageResource(PDF_MIME.equals(r.mime) ? R.drawable.ic_pdf : R.drawable.ic_grid);
                iv.setScaleType(ImageView.ScaleType.CENTER);
                f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            }
            boolean car = isCarouselCover(r.name);
            if (PDF_MIME.equals(r.mime) || car) {
                TextView tag = text(car ? setTag(r.name) : "PDF", car ? 9 : 10, Color.WHITE, true);
                tag.setPadding(dp(car ? 4 : 6), dp(1), dp(car ? 4 : 6), dp(1));
                tag.setBackground(round(car ? ORANGE : RED, 6));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
                lp.setMargins(dp(6), 0, 0, dp(6));
                f.addView(tag, lp);
            }
            f.setOnClickListener(v -> openUri(r.uri, r.mime));
            f.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setTitle(r.name).setItems(new String[]{"Share", "Delete"}, (d, w) -> {
                    if (w == 0 && car && r.name.startsWith(STATUS_PREFIX)) shareStatus(slidesOf(r.name));
                    else if (w == 0 && car) shareSlides(slidesOf(r.name));
                    else if (w == 0) shareUris(new ArrayList<>(java.util.Collections.singletonList(r.uri)), r.mime);
                    else new AlertDialog.Builder(this).setMessage("Delete this " + (car ? "carousel (all its slides)" : PDF_MIME.equals(r.mime) ? "PDF" : "image") + "? It cannot be undone.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Delete", (d2, w2) -> {
                                try {
                                    if (car) for (Uri u : slidesOf(r.name)) getContentResolver().delete(u, null, null);
                                    else getContentResolver().delete(r.uri, null, null);
                                    toast("Deleted");
                                } catch (Exception e) { toast("Could not delete"); }
                                if (top() != null) top().run();
                            }).show();
                }).show();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(72), dp(72));
            if (i > 0) lp.leftMargin = dp(10);
            row.addView(f, lp);
        }
        hs.addView(row);
        box.addView(hs, fullWidth(8));
    }

    // ===================== Tool page =====================
    private void tool(int m) {
        if (m == CAROUSEL || m == STORYMAKER) { storyMode = m == STORYMAKER; carouselTool(); return; }
        if (m == GRIDPLAN) { gridTool(); return; }
        if (isPdfMode(m)) { pdfTool(m); return; }
        if (isPlainImage(m)) { imageTool(m); return; }
        if (isEditTool(m)) { imageTool(m); return; }
        page(TITLES[m], true, null);
        LinearLayout hero = card();
        hero.addView(header(ICONS[m], COLORS[m], "How it works", HOW[m]));
        content.addView(hero, fullWidth(4));
        if (m != STITCH && m != PDF && m != EDIT) {
            LinearLayout o = card();
            o.setPadding(dp(18), dp(4), dp(18), dp(18));
            if (m == SPLIT) {
                View fit = seg("Fit to", "fit", "Square", "4:5 post", "16:9 wide");
                o.addView(seg("Columns", "cols2", i -> fit.setVisibility(i == 0 ? View.VISIBLE : View.GONE),
                        "Auto", "2", "3", "4"));
                fit.setVisibility(pref("cols2") == 0 ? View.VISIBLE : View.GONE);
                o.addView(fit);
                o.addView(seg("Cut line", "smart", "Exact middle", "Smart (avoid text)"));
            } else if (m == PAGES) {
                o.addView(seg("Page shape", "pshape", "Story 9:16", "Post 4:5", "Square 1:1"));
                o.addView(seg("Cut line", "psmart", "Exact", "Smart (avoid text)"));
                o.addView(seg("Save as", "pout", "Images", "One PDF"));
            } else if (m == ATTACH) {
                o.addView(seg("Place each next photo", "dir", "Right", "Below"));
            } else {
                o.addView(seg("Layout (columns × rows)", "glay", "Auto", "1×2", "2×1", "2×2", "2×3", "3×2", "3×3"));
                TextView h = text("Auto fits the number of photos, with no empty tiles.", 13, SUB, false);
                h.setPadding(0, dp(8), 0, 0);
                o.addView(h);
                o.addView(seg("Tile shape", "gshape", "Square", "4:5", "3:4"));
                o.addView(seg("Fill", "gfill", "Crop", "Fit"));
            }
            content.addView(o, fullWidth(12));
        }
        content.addView(outputRow(), fullWidth(12));
        bottom.addView(pill(m == CAROUSEL && pref("cdes") == Carousel.PANO ? "Choose photo" : BUTTONS[m], COLORS[m], v -> pick(m, max(m))));
    }

    // ===================== Image tools (2.0): Resize to KB, Convert format, Photo presets =====================
    /** Images shared to LongSplit for one of these tools; its page opens first so a setting can be picked. */
    private ArrayList<Uri> pendingShared;
    private static final int[] KB_STEPS = {20, 50, 100, 200, 500, 1000, 2000};
    private static final String[] KB_LABELS = {"20 KB", "50 KB", "100 KB", "200 KB", "500 KB", "1 MB", "2 MB", "Other"};
    private static final int[] PRESET_KB = {0, 50, 100, 240};

    private int kbLimit() {
        int i = pref("kbt");
        if (i == 0 && !prefs.contains("kbt")) i = 1; // 50 KB by default
        return i < KB_STEPS.length ? KB_STEPS[i] : Math.max(5, prefs.getInt("kbc", 75));
    }

    private void imageTool(int m) {
        page(TITLES[m], true, null);
        LinearLayout hero = card();
        hero.addView(header(ICONS[m], COLORS[m], "How it works", HOW[m]));
        content.addView(hero, fullWidth(4));
        LinearLayout o = card();
        o.setPadding(dp(18), dp(4), dp(18), dp(18));
        if (m == RESIZE) {
            TextView now = text("", 13, SUB, false);
            now.setPadding(0, dp(10), 0, 0);
            Runnable say = () -> now.setText("Each image is saved as a JPG of at most " + ImageTools.kb(kbLimit() * 1000L)
                    + ". Its pixel size is kept unless the limit needs it smaller.");
            int sel = pref("kbt");
            if (sel == 0 && !prefs.contains("kbt")) sel = 1;
            int[] cur = {sel};
            LinearLayout ch = chips("Size limit", KB_LABELS, cur, i -> {
                if (i < KB_STEPS.length) { prefs.edit().putInt("kbt", i).apply(); say.run(); }
                else askKb(say);
            });
            o.addView(ch);
            o.addView(now);
            now.setOnClickListener(v -> { if (pref("kbt") >= KB_STEPS.length) askKb(say); });
            say.run();
        } else if (m == CONVERT) {
            View q = seg("Quality", "cvq", "High", "Medium", "Small");
            o.addView(seg("Save as", "cvf", i -> q.setVisibility(i == 1 ? View.GONE : View.VISIBLE), ImageTools.FORMATS));
            o.addView(q);
            q.setVisibility(pref("cvf") == 1 ? View.GONE : View.VISIBLE);
            TextView h = text("JPG suits photos and works everywhere. PNG keeps every pixel (bigger files). WebP is smaller than JPG "
                    + "at the same quality. HEIC photos can be read but not made.", 13, SUB, false);
            h.setPadding(0, dp(10), 0, 0);
            o.addView(h);
        } else if (m == REELCOVER) {
            EditText et = new EditText(this);
            et.setHint("Title on the cover (optional)");
            et.setText(prefs.getString("rtitle", ""));
            et.setTextColor(TEXT);
            et.setHintTextColor(SUB);
            et.setSingleLine(false);
            et.setMaxLines(3);
            et.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                public void onTextChanged(CharSequence s, int a, int b, int c) { }
                public void afterTextChanged(android.text.Editable s) { prefs.edit().putString("rtitle", s.toString()).apply(); }
            });
            LinearLayout.LayoutParams lp = fullWidth(10);
            o.addView(et, lp);
            o.addView(seg("Title place", "rpos", "Top", "Middle", "Bottom"));
            TextView h = text("The title stays inside the part your grid shows. The cover is 1080 × 1920.", 13, SUB, false);
            h.setPadding(0, dp(10), 0, 0);
            o.addView(h);
        } else if (m == WSTATUS) {
            o.addView(seg("Background behind photos", "wbg", "Blurred", "Black", "White"));
            TextView h = text("Photos that aren't 9:16 are fitted whole on a full-screen page. Long screenshots are cut into full-width pages.", 13, SUB, false);
            h.setPadding(0, dp(10), 0, 0);
            o.addView(h);
        } else if (m == PRESET) {
            int p = Math.min(2, pref("pst"));
            TextView info = text(ImageTools.PRESET_INFO[p], 13, SUB, false);
            info.setPadding(0, dp(8), 0, 0);
            View sheet = seg("Also make a 4 × 6 in print sheet", "psheet", "Yes", "No");
            View size = seg("File size of the photo", "pkb", "Best", "≤ 50 KB", "≤ 100 KB", "≤ 240 KB");
            o.addView(seg("Photo", "pst", i -> {
                info.setText(ImageTools.PRESET_INFO[i]);
                sheet.setVisibility(i == ImageTools.DP ? View.GONE : View.VISIBLE);
                size.setVisibility(i == ImageTools.DP ? View.GONE : View.VISIBLE);
            }, Arrays.copyOf(ImageTools.PRESETS, 3)));
            o.addView(info);
            o.addView(sheet);
            o.addView(size);
            sheet.setVisibility(p == ImageTools.DP ? View.GONE : View.VISIBLE);
            size.setVisibility(p == ImageTools.DP ? View.GONE : View.VISIBLE);
        }
        if (o.getChildCount() > 0) content.addView(o, fullWidth(12));
        ArrayList<Uri> shared = pendingShared;
        if (shared != null && !shared.isEmpty()) {
            String n = shared.size() == 1 ? "shared image" : shared.size() + " shared images";
            bottom.addView(pill("Continue with " + n, COLORS[m], v -> { pendingShared = null; start(m, shared); }));
        } else bottom.addView(pill(BUTTONS[m], COLORS[m], v -> pick(m, max(m))));
    }

    private void askKb(Runnable done) {
        EditText e = new EditText(this);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setHint("Size in KB, such as 30");
        e.setText(String.valueOf(Math.max(5, prefs.getInt("kbc", 75))));
        e.selectAll();
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e);
        new AlertDialog.Builder(this).setTitle("Size limit in KB").setView(f)
                .setNegativeButton("Cancel", (d, w) -> { if (top() != null) top().run(); })
                .setPositiveButton("OK", (d, w) -> {
                    int v;
                    try { v = Integer.parseInt(e.getText().toString().trim()); } catch (Exception x) { v = 0; }
                    if (v < 5) { toast("Use 5 KB or more"); if (top() != null) top().run(); return; }
                    prefs.edit().putInt("kbc", Math.min(50_000, v)).putInt("kbt", KB_STEPS.length).apply();
                    done.run();
                }).show();
    }

    // ---- Photo presets: position the face ----
    private Uri presetUri;
    private float[] presetCrop;
    private final Runnable presetScreen = this::presetPage;

    /** Which preset the positioning page is for (Photo presets, or the Reel cover). */
    private int presetP;

    private void openPreset(Uri u, int p) {
        presetP = p;
        presetUri = u;
        presetCrop = null;
        go(presetScreen);
    }

    private void presetPage() {
        int p = presetP;
        page(ImageTools.PRESETS[p] + " photo", true, null, false);
        TextView hint = text("Finding the face…", 13, SUB, false);
        hint.setPadding(dp(4), 0, dp(4), dp(10));
        content.addView(hint);
        FrameLayout area = new FrameLayout(this);
        content.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView wait = loading(area);
        PresetView[] pv = new PresetView[1];
        float[][] auto = new float[1][];
        LinearLayout a = new LinearLayout(this);
        addAction(a, pill("Auto", CARD2, v -> { if (pv[0] != null) pv[0].set(auto[0]); }), false);
        addAction(a, pill("Make photo", COLORS[PRESET], v -> {
            if (pv[0] == null) return;
            presetCrop = pv[0].crop.clone();
            process(p == ImageTools.REEL ? REELCOVER : PRESET, java.util.Collections.singletonList(presetUri), true);
        }), true);
        bottom.addView(a);
        Uri u = presetUri;
        float[] keep = presetCrop;
        async(() -> {
            Bitmap b = preview(u);
            return new Object[]{b, ImageTools.autoCrop(b, p)};
        }, r -> {
            area.removeView(wait);
            auto[0] = (float[]) r[1];
            boolean face = auto[0][4] > 0;
            pv[0] = new PresetView(this, (Bitmap) r[0], p, keep != null ? keep : auto[0]);
            area.addView(pv[0], new FrameLayout.LayoutParams(-1, -1));
            String how = p == ImageTools.REEL ? "Drag and pinch the photo. Keep what matters inside the dashed box, the part your grid shows." :
                    p == ImageTools.DP ? "Drag and pinch so the face sits in the dashed oval." :
                    "Drag and pinch so the face fills the dashed oval, with the eyes on the line.";
            hint.setText(p == ImageTools.REEL ? how : (face ? "Face found and placed. " : "No face found, so place it yourself. ") + how);
        }, t -> wait.setText("Could not open the image"));
    }

    // ---- Making the outputs ----
    /** Decodes upright, shrunk by powers of 2 until it is at most maxPx pixels. */
    private Bitmap loadCapped(Uri u, double maxPx) throws Exception {
        int[] d = bounds(u);
        int ss = 1;
        while ((double) d[0] / ss * d[1] / ss > maxPx) ss *= 2;
        if (ss > 1) addNote("Very large image, so it was read at " + (100 / ss) + "% size.");
        return decode(u, ss);
    }

    /** The picked file's name without its extension, made safe for a file name. */
    private String baseName(Uri u) {
        String n = null;
        try (Cursor c = getContentResolver().query(u, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) n = c.getString(0);
        } catch (Exception ignored) { }
        if (n == null || n.trim().isEmpty()) return stamp();
        int dot = n.lastIndexOf('.');
        if (dot > 0) n = n.substring(0, dot);
        // The photo picker hides real names and gives a number instead; a dated name is more useful then.
        if (n.matches("\\d+")) return stamp();
        n = n.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return n.isEmpty() ? stamp() : n;
    }

    private long fileSize(Uri u) {
        try (android.content.res.AssetFileDescriptor fd = getContentResolver().openAssetFileDescriptor(u, "r")) {
            if (fd != null && fd.getLength() > 0) return fd.getLength();
        } catch (Exception ignored) { }
        try (Cursor c = getContentResolver().query(u, new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (Exception ignored) { }
        return -1;
    }

    /** Writes finished bytes as a pending image in Pictures/LongSplit; the thumbnail is read back from them. */
    private Out writeImage(byte[] data, String name, String mime, boolean big) throws Exception {
        Out o = new Out();
        o.mime = mime;
        o.name = name;
        o.uri = pending(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, name, mime, Environment.DIRECTORY_PICTURES);
        try (OutputStream os = getContentResolver().openOutputStream(o.uri)) { os.write(data); }
        BitmapFactory.Options op = new BitmapFactory.Options();
        op.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, op);
        int lim = big ? 1600 : 480, ss = 1;
        while (Math.max(op.outWidth, op.outHeight) / (ss * 2) >= lim) ss *= 2;
        op = new BitmapFactory.Options();
        op.inSampleSize = ss;
        o.thumb = BitmapFactory.decodeByteArray(data, 0, data.length, op);
        return o;
    }

    private String plainImage(int mode, List<Uri> in, int my, ArrayList<Out> out) throws Exception {
        int n = in.size();
        StringBuilder info = new StringBuilder();
        if (mode == RESIZE) {
            int lim = kbLimit();
            long max = lim * 1000L, before = 0, after = 0;
            int over = 0;
            for (int i = 0; i < n; i++) {
                if (my != job) throw new InterruptedException();
                progress(my, n > 1 ? "Resizing " + (i + 1) + " of " + n + "…" : "Finding the best quality…");
                Uri u = in.get(i);
                long was = fileSize(u);
                Bitmap b = loadCapped(u, 50_000_000);
                int w0 = b.getWidth(), h0 = b.getHeight();
                ImageTools.Fit f = ImageTools.toBytes(b, max);
                String label = lim >= 1000 && lim % 1000 == 0 ? (lim / 1000) + "MB" : lim + "KB";
                out.add(writeImage(f.data, baseName(u) + "_" + label + ".jpg", "image/jpeg", n == 1));
                if (f.over) over++;
                before += Math.max(0, was);
                after += f.data.length;
                if (n == 1) {
                    lastSize = ImageTools.kb(f.data.length) + "  ·  " + f.w + " × " + f.h + "  ·  JPG";
                    info.append("Before ").append(was > 0 ? ImageTools.kb(was) + ", " : "").append(w0).append(" × ").append(h0)
                            .append("\nAfter ").append(ImageTools.kb(f.data.length)).append(" (").append(f.data.length).append(" bytes), ")
                            .append(f.w).append(" × ").append(f.h).append(", quality ").append(f.quality);
                    if (f.w < w0) info.append("\nMade smaller in pixels to get under ").append(ImageTools.kb(max)).append('.');
                }
            }
            if (n > 1) {
                lastSize = n + " images";
                info.append("Each is at most ").append(ImageTools.kb(max)).append("  ·  ").append(before > 0 ? ImageTools.kb(before) + " → " : "")
                        .append(ImageTools.kb(after)).append(" in total");
            }
            if (over > 0) info.append("\n").append(over == 1 && n == 1 ? "It" : over + " of them").append(" could not get under the limit; this is the smallest possible.");
        } else if (mode == CONVERT) {
            int fmt = Math.min(2, pref("cvf")), q = new int[]{95, 85, 70}[Math.min(2, pref("cvq"))];
            long before = 0, after = 0;
            for (int i = 0; i < n; i++) {
                if (my != job) throw new InterruptedException();
                progress(my, n > 1 ? "Converting " + (i + 1) + " of " + n + "…" : "Converting…");
                Uri u = in.get(i);
                long was = fileSize(u);
                Bitmap b = loadCapped(u, 50_000_000);
                int w = b.getWidth(), h = b.getHeight();
                byte[] data = ImageTools.encode(b, fmt, q);
                b.recycle();
                String name = baseName(u) + ImageTools.EXTS[fmt];
                out.add(writeImage(data, name, ImageTools.MIMES[fmt], n == 1));
                before += Math.max(0, was);
                after += data.length;
                if (n == 1) {
                    lastSize = w + " × " + h + "  ·  " + ImageTools.FORMATS[fmt] + "  ·  " + ImageTools.kb(data.length);
                    String from = getContentResolver().getType(u);
                    info.append(from != null ? from.replace("image/", "").toUpperCase(java.util.Locale.US) : "Image")
                            .append(was > 0 ? " " + ImageTools.kb(was) : "").append("  →  ").append(name).append(" ")
                            .append(ImageTools.kb(data.length));
                }
            }
            if (n > 1) {
                lastSize = n + " images";
                info.append(n).append(" images to ").append(ImageTools.FORMATS[fmt]).append("  ·  ")
                        .append(before > 0 ? ImageTools.kb(before) + " → " : "").append(ImageTools.kb(after)).append(" in total");
            }
        } else if (mode == WSTATUS) {
            return statusOut(in, my, out);
        } else {
            int p = presetP;
            float[] crop = presetCrop;
            Uri u = in.get(0);
            progress(my, "Making the photo…");
            int[] d = bounds(u);
            int rot = rotation(u);
            int W = rot % 180 == 0 ? d[0] : d[1], H = rot % 180 == 0 ? d[1] : d[0];
            float cropPx = (crop[2] - crop[0]) * W;
            int need = ImageTools.SIZE[p][0], ss = 1;
            while (cropPx / (ss * 2) >= need * 2 || (double) W / ss * H / ss > 50_000_000) ss *= 2;
            Bitmap src = decode(u, ss);
            Bitmap photo = ImageTools.render(src, crop, p);
            src.recycle();
            String key = ImageTools.PRESET_KEY[p], t = stamp().replace("LongSplit_", "");
            int kb = p >= ImageTools.DP ? 0 : PRESET_KB[Math.min(3, pref("pkb"))];
            if (p == ImageTools.REEL) {
                if (!photo.isMutable()) { Bitmap c = photo.copy(Bitmap.Config.ARGB_8888, true); photo.recycle(); photo = c; }
                reelTitle(photo);
                watermark(photo);
            }
            byte[] data;
            if (kb > 0) {
                ImageTools.Fit f = ImageTools.toBytesFixed(photo, kb * 1000L);
                data = f.data;
                if (f.over) info.append("Could not get under ").append(kb).append(" KB at this size.\n");
            } else data = ImageTools.jpeg(photo, 95);
            if (p < ImageTools.DP) ImageTools.dpi300(data);
            out.add(writeImage(data, "LongSplit_" + key + "_" + t + ".jpg", "image/jpeg", true));
            lastSize = photo.getWidth() + " × " + photo.getHeight() + "  ·  JPG  ·  " + ImageTools.kb(data.length);
            info.append(ImageTools.PRESET_INFO[p].split("\\. ")[0]).append("  ·  ").append(ImageTools.kb(data.length));
            if (p == ImageTools.REEL) info.append("\nThe middle 1080 × 1440 is what shows in your profile grid.");
            if (cropPx < need * 0.9f) info.append("\nThe photo is low resolution for this size, so it may look soft.");
            if (p < ImageTools.DP && pref("psheet") == 0) {
                if (my != job) throw new InterruptedException();
                progress(my, "Making the print sheet…");
                int[] count = new int[1];
                Bitmap sh = ImageTools.sheet(photo, count);
                byte[] sd = ImageTools.jpeg(sh, 95);
                sh.recycle();
                ImageTools.dpi300(sd);
                out.add(writeImage(sd, "LongSplit_" + key + "_sheet_" + t + ".jpg", "image/jpeg", false));
                info.append("\nPrint sheet: ").append(count[0]).append(" copies on 4 × 6 in (10 × 15 cm). Print it at that size, borderless off.");
            }
            photo.recycle();
        }
        return info.toString();
    }

    // ===================== Edit tools (2.0) =====================
    private int edMode;
    private ArrayList<Uri> edUris = new ArrayList<>();
    private Uri edBaseUri;
    private Bitmap edBase;
    private int cropQ, cropRatio;
    private boolean cropFlip;
    private float cropAngle;
    private float[] cropBox;
    private final int[] adj = new int[4];
    private int look = 1, lookK = 100, blurStyle = Edits.BLUR;
    private ArrayList<Edits.Op> blurOps;
    private final Runnable editToolScreen = this::editToolPage;
    private static final String[] RATIOS = {"Free", "Original", "1:1", "4:5", "16:9", "9:16"};

    private void openEditTool(int m, List<Uri> uris) {
        edMode = m;
        edUris = new ArrayList<>(uris.subList(0, Math.min(uris.size(), max(m))));
        cropQ = 0;
        cropFlip = false;
        cropAngle = 0;
        cropBox = null;
        cropRatio = 0;
        Arrays.fill(adj, 0);
        blurOps = null;
        if (m == CLEAN) { process(CLEAN, edUris, true); return; }
        go(editToolScreen);
    }

    /** A labelled slider. */
    private LinearLayout slider(String label, int min, int max, int value, java.util.function.IntFunction<String> fmt, IntConsumer on) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, 0);
        LinearLayout top = new LinearLayout(this);
        TextView l = text(label, 13, SUB, false);
        top.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView v = text(fmt.apply(value), 13, TEXT, true);
        top.addView(v);
        box.addView(top);
        android.widget.SeekBar sb = new android.widget.SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(value - min);
        sb.setContentDescription(label);
        sb.setProgressTintList(ColorStateList.valueOf(ACCENT));
        sb.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar s, int p, boolean user) {
                v.setText(fmt.apply(p + min));
                on.accept(p + min);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar s) { }
            @Override public void onStopTrackingTouch(android.widget.SeekBar s) { }
        });
        box.addView(sb);
        return box;
    }

    private static String signed(int v) { return v > 0 ? "+" + v : String.valueOf(v); }

    private void editToolPage() {
        int m = edMode;
        page(TITLES[m], true, null, false);
        FrameLayout area = new FrameLayout(this);
        content.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(4), 0, dp(4), 0);
        content.addView(controls);
        TextView wait = loading(area);
        LinearLayout a = new LinearLayout(this);
        Runnable[] reset = {null};
        addAction(a, pill(m == BLUR ? "Undo" : "Reset", CARD2, v -> { if (reset[0] != null) reset[0].run(); }), false);
        addAction(a, pill(m == FILTERS && edUris.size() > 1 ? "Apply to " + edUris.size() : "Save", COLORS[m], v -> {
            if (edBase == null) return;
            process(m, edUris, true);
        }), true);
        bottom.addView(a);
        Uri u = edUris.get(0);
        Done<Bitmap> ready = base -> {
            area.removeView(wait);
            switch (m) {
                case CROP: cropControls(area, controls, base, reset); break;
                case ADJUST: case FILTERS: colorControls(m, area, controls, base, reset); break;
                case BLUR: blurControls(area, controls, base, reset); break;
                case BORDER: borderControls(area, controls, base, reset); break;
            }
        };
        if (edBase != null && u.equals(edBaseUri)) { ready.run(edBase); return; }
        async(() -> preview(u), b -> {
            if (edBase != null && edBase != b) edBase.recycle();
            edBase = b;
            edBaseUri = u;
            ready.run(b);
        }, t -> wait.setText("Could not open the image"));
    }

    private void cropControls(FrameLayout area, LinearLayout controls, Bitmap base, Runnable[] reset) {
        Bitmap[] turned = {EditTools.turn(base, cropQ, cropFlip)};
        CropView cv = new CropView(this, turned[0], ACCENT);
        cv.angle = cropAngle;
        area.addView(cv, new FrameLayout.LayoutParams(-1, -1));
        IntConsumer ratio = i -> {
            float w = turned[0].getWidth(), h = turned[0].getHeight();
            float r = new float[]{0, w / h, 1, 0.8f, 16 / 9f, 9 / 16f}[i];
            cv.setRatio(r, true);
            cropBox = cv.crop;
        };
        if (cropBox != null) {
            float w = turned[0].getWidth(), h = turned[0].getHeight();
            cv.setRatio(new float[]{0, w / h, 1, 0.8f, 16 / 9f, 9 / 16f}[cropRatio], false);
            System.arraycopy(cropBox, 0, cv.crop, 0, 4);
        } else ratio.accept(cropRatio);
        cropBox = cv.crop;
        Runnable reTurn = () -> {
            if (turned[0] != base) turned[0].recycle();
            turned[0] = EditTools.turn(base, cropQ, cropFlip);
            cv.setImage(turned[0]);
            ratio.accept(cropRatio);
        };
        LinearLayout row = new LinearLayout(this);
        addAction(row, smallPill("Turn left", v -> { cropQ = (cropQ + 3) % 4; reTurn.run(); }), false);
        addAction(row, smallPill("Turn right", v -> { cropQ = (cropQ + 1) % 4; reTurn.run(); }), true);
        addAction(row, smallPill("Mirror", v -> { cropFlip = !cropFlip; reTurn.run(); }), true);
        controls.addView(row, fullWidth(8));
        int[] sel = {cropRatio};
        LinearLayout ch = chips(null, RATIOS, sel, i -> { cropRatio = i; ratio.accept(i); });
        controls.addView(ch);
        LinearLayout st = slider("Straighten", -150, 150, Math.round(cropAngle * 10),
                v -> String.format(java.util.Locale.US, "%.1f°", v / 10f), v -> { cropAngle = v / 10f; cv.angle = cropAngle; cv.invalidate(); });
        controls.addView(st);
        reset[0] = () -> {
            cropQ = 0; cropFlip = false; cropAngle = 0; cropRatio = 0; cropBox = null;
            top().run();
        };
    }

    private void colorControls(int m, FrameLayout area, LinearLayout controls, Bitmap base, Runnable[] reset) {
        // A smaller copy keeps the preview quick while sliding.
        float k = Math.min(1f, 720f / Math.max(base.getWidth(), base.getHeight()));
        Bitmap small = k < 1 ? Bitmap.createScaledBitmap(base, Math.round(base.getWidth() * k), Math.round(base.getHeight() * k), true) : base;
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setPadding(dp(4), dp(4), dp(4), dp(8));
        area.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        // Hold to see the photo as it was.
        iv.setOnTouchListener((v, e) -> {
            int act = e.getActionMasked();
            if (act == android.view.MotionEvent.ACTION_DOWN) { iv.setColorFilter(null); iv.setImageBitmap(small); }
            else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL)
                ((Runnable) v.getTag(R.drawable.ic_adjust)).run();
            return true;
        });
        Bitmap[] shown = {null};
        Runnable update;
        if (m == ADJUST) {
            iv.setImageBitmap(small);
            update = () -> { iv.setImageBitmap(small); iv.setColorFilter(new android.graphics.ColorMatrixColorFilter(EditTools.adjust(adj[0], adj[1], adj[2], adj[3]))); };
            String[] names = {"Brightness", "Contrast", "Warmth", "Saturation"};
            for (int i = 0; i < 4; i++) {
                int idx = i;
                controls.addView(slider(names[i], -100, 100, adj[i], Main::signed, v -> { adj[idx] = v; update.run(); }));
            }
            reset[0] = () -> { Arrays.fill(adj, 0); top().run(); };
        } else {
            update = () -> {
                Bitmap n = EditTools.color(small, EditTools.look(look, lookK / 100f), EditTools.vignette(look, lookK / 100f));
                iv.setColorFilter(null);
                iv.setImageBitmap(n);
                if (shown[0] != null) shown[0].recycle();
                shown[0] = n;
            };
            if (edUris.size() > 1) {
                TextView t = text("The same look goes on all " + edUris.size() + " photos. This is the first.", 13, SUB, false);
                t.setPadding(0, dp(6), 0, 0);
                controls.addView(t);
            }
            int[] sel = {look};
            controls.addView(chips(null, EditTools.LOOK_CHIPS, sel, i -> { look = i; update.run(); }));
            controls.addView(slider("Strength", 0, 100, lookK, v -> v + "%", v -> { lookK = v; update.run(); }));
            reset[0] = () -> { look = 1; lookK = 100; top().run(); };
        }
        iv.setTag(R.drawable.ic_adjust, update);
        update.run();
        TextView hold = text("Hold the photo to see it as it was.", 12, SUB, false);
        hold.setGravity(Gravity.CENTER);
        hold.setPadding(0, dp(4), 0, 0);
        controls.addView(hold);
    }

    private void blurControls(FrameLayout area, LinearLayout controls, Bitmap base, Runnable[] reset) {
        TextView hint = text("", 13, SUB, false);
        hint.setPadding(0, dp(8), 0, 0);
        int[] sel = {blurStyle == Edits.PIXELATE ? 1 : blurStyle == Edits.SOLID ? 2 : 0};
        EditView[] ev = {null};
        controls.addView(chips(null, new String[]{"Blur", "Pixelate", "Black box"}, sel, i -> {
            blurStyle = new int[]{Edits.BLUR, Edits.PIXELATE, Edits.SOLID}[i];
            if (ev[0] != null) ev[0].hideStyle = blurStyle;
        }));
        controls.addView(hint);
        boolean first = blurOps == null;
        Runnable make = () -> {
            ev[0] = new EditView(this, base, blurOps, new EditView.Host() {
                @Override public void askText(float nx, float ny) { }
                @Override public void changed() { }
            });
            ev[0].tool = Edits.HIDE;
            ev[0].hideStyle = blurStyle;
            ev[0].tapAdds = true;
            ev[0].outlines = true;
            area.addView(ev[0], new FrameLayout.LayoutParams(-1, -1));
            int faces = 0;
            for (Edits.Op o : blurOps) if (o.type == Edits.HIDE) faces++;
            String how = "Tap to blur a spot such as a number plate, drag to cover an area, tap a box to remove it.";
            hint.setText(first ? (faces == 0 ? "No faces found. " : faces == 1 ? "1 face found and blurred. " : faces + " faces found and blurred. ") + how : how);
        };
        reset[0] = () -> { if (ev[0] != null) ev[0].undo(); };
        if (!first) { make.run(); return; }
        TextView wait = loading(area);
        wait.setText("Finding faces…");
        async(() -> EditTools.faces(base), ops -> {
            area.removeView(wait);
            for (Edits.Op o : ops) o.style = blurStyle;
            blurOps = ops;
            make.run();
        }, t -> { area.removeView(wait); blurOps = new ArrayList<>(); make.run(); });
    }

    private void borderControls(FrameLayout area, LinearLayout controls, Bitmap base, Runnable[] reset) {
        float k = Math.min(1f, 720f / Math.max(base.getWidth(), base.getHeight()));
        Bitmap small = k < 1 ? Bitmap.createScaledBitmap(base, Math.round(base.getWidth() * k), Math.round(base.getHeight() * k), true) : base;
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setPadding(dp(4), dp(4), dp(4), dp(8));
        area.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        Bitmap[] shown = {null};
        Runnable update = () -> {
            Bitmap n = EditTools.border(small, bpref("bpad", 2), pref("bcol"), bpref("bcor", 1), pref("bshape"));
            iv.setImageBitmap(n);
            if (shown[0] != null) shown[0].recycle();
            shown[0] = n;
        };
        controls.addView(bseg("Padding", "bpad", 2, update, "None", "Thin", "Medium", "Thick"));
        controls.addView(seg("Colour", "bcol", i -> update.run(), "White", "Black", "Cream", "Blurred"));
        controls.addView(bseg("Corners", "bcor", 1, update, "Square", "Small", "Large", "Round"));
        controls.addView(seg("Shape", "bshape", i -> update.run(), "Keep", "1:1", "4:5", "9:16"));
        update.run();
        reset[0] = () -> {
            prefs.edit().remove("bpad").remove("bcol").remove("bcor").remove("bshape").apply();
            top().run();
        };
    }

    /** A preference with its own default. */
    private int bpref(String k, int def) { return prefs.getInt(k, def); }

    private View bseg(String label, String key, int def, Runnable on, String... opts) {
        int[] sel = {bpref(key, def)};
        return chips(label, opts, sel, i -> { prefs.edit().putInt(key, i).apply(); on.run(); });
    }

    /** Makes the Edit tools' results at full size (up to 24 megapixels). */
    private String editOut(int mode, List<Uri> in, int my, ArrayList<Out> out) throws Exception {
        if (mode == CLEAN) return cleanOut(in, my, out);
        int n = in.size();
        String t = stamp().replace("LongSplit_", EDIT_PREFIX);
        String info = "";
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, n > 1 ? "Working " + (i + 1) + " of " + n + "…" : "Working…");
            Uri u = in.get(i);
            Bitmap b = loadCapped(u, 24_000_000), r;
            if (mode == CROP) {
                Bitmap tb = EditTools.turn(b, cropQ, cropFlip);
                if (tb != b) b.recycle();
                r = EditTools.crop(tb, cropAngle, cropBox);
                if (r != tb) tb.recycle();
                info = "Cropped to " + r.getWidth() + " × " + r.getHeight()
                        + (cropQ != 0 ? "  ·  turned" : "") + (cropFlip ? "  ·  mirrored" : "")
                        + (Math.abs(cropAngle) >= 0.05f ? String.format(java.util.Locale.US, "  ·  straightened %.1f°", cropAngle) : "");
            } else if (mode == ADJUST) {
                r = EditTools.color(b, EditTools.adjust(adj[0], adj[1], adj[2], adj[3]), 0);
                b.recycle();
                info = "Brightness " + signed(adj[0]) + "  ·  contrast " + signed(adj[1]) + "  ·  warmth " + signed(adj[2])
                        + "  ·  saturation " + signed(adj[3]);
            } else if (mode == FILTERS) {
                r = EditTools.color(b, EditTools.look(look, lookK / 100f), EditTools.vignette(look, lookK / 100f));
                b.recycle();
                info = EditTools.LOOKS[look] + " at " + lookK + "%" + (n > 1 ? " on all " + n + " photos" : "");
            } else if (mode == BLUR) {
                r = b.isMutable() ? b : b.copy(Bitmap.Config.ARGB_8888, true);
                if (r != b) b.recycle();
                Edits.apply(r, blurOps);
                info = blurOps.size() == 1 ? "1 area hidden" : blurOps.size() + " areas hidden";
            } else {
                r = EditTools.border(b, bpref("bpad", 2), pref("bcol"), bpref("bcor", 1), pref("bshape"));
                b.recycle();
                info = r.getWidth() + " × " + r.getHeight();
            }
            if (!r.isMutable()) { Bitmap c = r.copy(Bitmap.Config.ARGB_8888, true); r.recycle(); r = c; }
            watermark(r);
            boolean png = "image/png".equals(getContentResolver().getType(u));
            byte[] data = ImageTools.encode(r, png ? 1 : 0, 95);
            String name = t + (n > 1 ? String.format(java.util.Locale.US, "_%02d", i + 1) : "") + (png ? ".png" : ".jpg");
            out.add(writeImage(data, name, png ? "image/png" : "image/jpeg", n == 1));
            lastSize = r.getWidth() + " × " + r.getHeight() + "  ·  " + (png ? "PNG" : "JPG") + "  ·  " + ImageTools.kb(data.length);
            r.recycle();
        }
        if (n > 1) lastSize = n + " images";
        return info;
    }

    /** Clean before sharing: drops location, camera and other hidden details. JPEGs keep their exact pixels. */
    private String cleanOut(List<Uri> in, int my, ArrayList<Out> out) throws Exception {
        int n = in.size(), loc = 0, cam = 0, recoded = 0;
        String single = "";
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, n > 1 ? "Cleaning " + (i + 1) + " of " + n + "…" : "Cleaning…");
            Uri u = in.get(i);
            byte[] src;
            try (InputStream is = getContentResolver().openInputStream(u)) { src = readAll(is, 200_000_000); }
            String mime = getContentResolver().getType(u);
            ExifInterface ex = null;
            try { ex = new ExifInterface(new java.io.ByteArrayInputStream(src)); } catch (Throwable ignored) { }
            boolean hadLoc = ex != null && ex.getLatLong(new float[2]);
            String make = ex == null ? null : ex.getAttribute(ExifInterface.TAG_MAKE), model = ex == null ? null : ex.getAttribute(ExifInterface.TAG_MODEL);
            String camera = model == null ? make : make == null || model.toLowerCase().startsWith(make.toLowerCase()) ? model : make + " " + model;
            boolean hadDate = ex != null && (ex.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) != null || ex.getAttribute(ExifInterface.TAG_DATETIME) != null);
            if (hadLoc) loc++;
            if (camera != null) cam++;
            byte[] data = null;
            String outMime = mime, ext;
            boolean jpeg = src.length > 2 && (src[0] & 255) == 0xFF && (src[1] & 255) == 0xD8;
            if (jpeg) {
                int o = ex == null ? 1 : ex.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
                data = EditTools.cleanJpeg(src, o);
                outMime = "image/jpeg";
            }
            if (data == null) {
                // Not a JPEG (or an unusual one): the picture is made again, which carries no details.
                recoded++;
                Bitmap b = loadCapped(u, 50_000_000);
                int fmt = "image/png".equals(mime) ? 1 : "image/webp".equals(mime) ? 2 : 0;
                data = ImageTools.encode(b, fmt, 95);
                b.recycle();
                outMime = ImageTools.MIMES[fmt];
            }
            // Check: nothing that could give the place away is left.
            try {
                ExifInterface chk = new ExifInterface(new java.io.ByteArrayInputStream(data));
                if (chk.getLatLong(new float[2]) || chk.getAttribute(ExifInterface.TAG_GPS_LATITUDE) != null || chk.getAttribute(ExifInterface.TAG_MAKE) != null)
                    throw new IllegalStateException("Details could not be removed from " + baseName(u));
            } catch (IllegalStateException e) { throw e; } catch (Throwable ignored) { }
            ext = "image/png".equals(outMime) ? ".png" : "image/webp".equals(outMime) ? ".webp" : ".jpg";
            out.add(writeImage(data, baseName(u) + ext, outMime, n == 1));
            if (n == 1) {
                ArrayList<String> gone = new ArrayList<>();
                if (hadLoc) gone.add("location");
                if (camera != null) gone.add("camera (" + camera.trim() + ")");
                if (hadDate) gone.add("date taken");
                single = gone.isEmpty() ? "No location or camera details were found; other hidden data was removed anyway."
                        : "Removed " + String.join(", ", gone) + " and other hidden details.";
                lastSize = ImageTools.kb(src.length) + " → " + ImageTools.kb(data.length);
            }
        }
        if (n > 1) {
            lastSize = n + " images";
            single = "Location removed from " + loc + " of " + n + ", camera details from " + cam + " of " + n + ".";
        }
        if (recoded == 0) single += "\nThe pictures themselves are unchanged.";
        else single += "\n" + (recoded == n ? "These were" : recoded + " were") + " saved again at high quality, as only JPEGs can be cleaned without that.";
        return single;
    }

    private static byte[] readAll(InputStream is, int max) throws java.io.IOException {
        java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(1 << 20);
        byte[] buf = new byte[1 << 16];
        int r;
        while ((r = is.read(buf)) > 0) {
            o.write(buf, 0, r);
            if (o.size() > max) throw new java.io.IOException("File too big");
        }
        return o.toByteArray();
    }

    // ===================== Social tools (2.1): Reel cover title, WhatsApp status =====================
    private static final String[] WA = {"com.whatsapp", "com.whatsapp.w4b"};

    /** The Reel cover's title, inside the part of the cover the grid shows. */
    private void reelTitle(Bitmap b) {
        String t = prefs.getString("rtitle", "").trim();
        if (t.isEmpty()) return;
        int W = b.getWidth(), H = b.getHeight();
        float gh = W * 4f / 3, gt = (H - gh) / 2;
        android.text.TextPaint p = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
        p.setTextSize(W * 0.085f);
        p.setShadowLayer(W * 0.012f, 0, W * 0.003f, 0xAA000000);
        int tw = Math.round(W * 0.84f);
        android.text.StaticLayout l = android.text.StaticLayout.Builder.obtain(t, 0, t.length(), p, tw)
                .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setMaxLines(4).build();
        int pos = pref("rpos");
        float y = pos == 0 ? gt + gh * 0.08f : pos == 1 ? gt + (gh - l.getHeight()) / 2 : gt + gh * 0.92f - l.getHeight();
        Canvas c = new Canvas(b);
        c.save();
        c.translate((W - tw) / 2f, y);
        l.draw(c);
        c.restore();
    }

    /** WhatsApp status: tall images cut into 9:16 pages, other photos each on a 9:16 page with a background. */
    private String statusOut(List<Uri> in, int my, ArrayList<Out> out) throws Exception {
        final int W = 1080, H = 1920;
        int bgMode = pref("wbg"), n = in.size(), cutCount = 0, fitted = 0;
        String t = STATUS_PREFIX + stamp().replace("LongSplit_", "");
        int page = 0;
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, n > 1 ? "Working " + (i + 1) + " of " + n + "…" : "Working…");
            Bitmap s = loadCapped(in.get(i), 40_000_000);
            int sw = s.getWidth(), sh = s.getHeight();
            ArrayList<Bitmap> pages = new ArrayList<>();
            if (sh > sw * (16 / 9f) * 1.15f) {
                // A long image: full-width pages, cut between lines of text where possible.
                int ph = Math.round(sw * 16 / 9f);
                int[] c = pageCuts(s, ph);
                for (int j = 0; j + 1 < c.length; j++) {
                    Bitmap pg = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                    Canvas cv = new Canvas(pg);
                    cv.drawColor(bgMode == 2 ? Color.WHITE : bgMode == 1 ? Color.BLACK : edgeColor(s, c[j + 1] - 1));
                    float k = W / (float) sw;
                    cv.drawBitmap(s, new Rect(0, c[j], sw, c[j + 1]), new RectF(0, 0, W, (c[j + 1] - c[j]) * k),
                            new Paint(Paint.FILTER_BITMAP_FLAG));
                    pages.add(pg);
                }
                cutCount++;
            } else {
                Bitmap pg = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                Canvas cv = new Canvas(pg);
                Paint f = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
                if (bgMode == 0) {
                    float k = Math.max(W / (float) sw, H / (float) sh);
                    Bitmap tiny = Bitmap.createScaledBitmap(s, 24, Math.max(1, sh * 24 / sw), true);
                    cv.drawBitmap(tiny, null, new RectF((W - sw * k) / 2, (H - sh * k) / 2, (W + sw * k) / 2, (H + sh * k) / 2), f);
                    tiny.recycle();
                    cv.drawColor(0x33000000);
                } else cv.drawColor(bgMode == 1 ? Color.BLACK : Color.WHITE);
                float k = Math.min(W / (float) sw, H / (float) sh);
                cv.drawBitmap(s, null, new RectF((W - sw * k) / 2, (H - sh * k) / 2, (W + sw * k) / 2, (H + sh * k) / 2), f);
                pages.add(pg);
                fitted++;
            }
            s.recycle();
            for (Bitmap pg : pages) {
                page++;
                watermark(pg);
                byte[] data = ImageTools.jpeg(pg, 92);
                out.add(writeImage(data, t + String.format(java.util.Locale.US, "_%02d.jpg", page), "image/jpeg", false));
                pg.recycle();
            }
        }
        lastSize = page + (page == 1 ? " page" : " pages");
        String info = page + (page == 1 ? " status page" : " status pages") + ", 1080 × 1920";
        if (cutCount > 0) info += "\n" + (cutCount == 1 ? "1 long image was" : cutCount + " long images were") + " cut between lines of text.";
        if (page > 30) info += "\nWhatsApp sends at most 30 at a time, so share them in two goes.";
        else info += "\nShare sends them to WhatsApp in this order; pick My status.";
        return info;
    }

    /** The most common colour near the end of a long image (its background), to pad the last page so it blends in. */
    private static int edgeColor(Bitmap b, int y) {
        int w = b.getWidth();
        int[] row = new int[w];
        HashMap<Integer, Integer> count = new HashMap<>();
        int best = 0xFFFFFFFF, bn = 0;
        for (int k = 0; k < 40; k++) {
            int yy = Math.max(0, Math.min(b.getHeight() - 1, y - k * 3));
            b.getPixels(row, 0, w, 0, yy, w, 1);
            for (int x = 0; x < w; x += 4) {
                int c = row[x] | 0xFF000000, q = c & 0xFFF8F8F8;
                int n = count.merge(q, 1, Integer::sum);
                if (n > bn) { bn = n; best = c; }
            }
        }
        return best;
    }

    /** Shares status pages in order, straight to WhatsApp when it is installed. */
    private void shareStatus(ArrayList<Uri> us) {
        if (us.isEmpty()) return;
        Intent s = us.size() == 1 ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, us.get(0))
                : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
        s.setType("image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData cd = ClipData.newRawUri("page 1", us.get(0));
        for (int i = 1; i < us.size(); i++) cd.addItem(new ClipData.Item(us.get(i)));
        s.setClipData(cd);
        Intent chooser = Intent.createChooser(s, "Share " + us.size() + (us.size() == 1 ? " page" : " pages"))
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ownTargets());
        ArrayList<String> names = new ArrayList<>();
        ArrayList<Intent> targets = new ArrayList<>();
        for (String pkg : WA) {
            Intent w = new Intent(s).setPackage(pkg);
            if (w.resolveActivity(getPackageManager()) != null) {
                names.add(pkg.endsWith("w4b") ? "WhatsApp Business" : "WhatsApp");
                targets.add(w);
            }
        }
        if (targets.isEmpty()) { startActivity(chooser); return; }
        names.add("Other apps");
        targets.add(chooser);
        new AlertDialog.Builder(this).setTitle("Share " + us.size() + (us.size() == 1 ? " page" : " pages in order"))
                .setItems(names.toArray(new String[0]), (d, w) -> {
                    try { startActivity(targets.get(w)); } catch (Exception e) { startActivity(chooser); }
                }).show();
    }

    // ===================== Settings page =====================
    private void settings() {
        page("Settings", true, null);
        content.addView(section("SCREENSHOTS"));
        LinearLayout e = card();
        e.setPadding(dp(18), dp(4), dp(18), dp(18));
        e.addView(seg("Trim from each screenshot", "trim", "None", "Status bar", "Both bars"));
        content.addView(e, fullWidth(8));
        content.addView(section("STYLE"));
        LinearLayout s = card();
        s.setPadding(dp(18), dp(4), dp(18), dp(18));
        s.addView(seg("Spacing between parts", "gap", "None", "Thin", "Thick"));
        s.addView(seg("Spacing color", "gapc", "White", "Black", "Gray", "Accent"));
        s.addView(seg("Corners", "corner", "None", "Small", "Large"));
        s.addView(seg("Outer frame", "frame", "None", "Thin", "Thick"));
        TextView sh = text("Corners round each part or tile. The frame goes around the whole result in the spacing color. "
                + "These apply to every tool.", 13, SUB, false);
        sh.setPadding(0, dp(12), 0, 0);
        s.addView(sh);
        content.addView(s, fullWidth(8));
        content.addView(section("OUTPUT"));
        LinearLayout o = card();
        o.setPadding(dp(18), dp(4), dp(18), dp(18));
        o.addView(seg("Size", "size", "Small", "Medium", "Original"));
        o.addView(seg("Format", "fmt2", "Auto", "JPG", "PNG"));
        TextView hint = text("Small is about 4 megapixels and Medium about 8 megapixels in total; Original keeps every pixel "
                + "unless the result is too big for memory. Auto saves screenshots and text as PNG (sharpest) and photos as JPG "
                + "(smaller). PDF pages follow the same settings.", 13, SUB, false);
        hint.setPadding(0, dp(12), 0, 0);
        o.addView(hint);
        content.addView(o, fullWidth(8));
        content.addView(section("WATERMARK"));
        LinearLayout w = card();
        w.addView(text("“Rawas” is added in small letters at the bottom left of every image, slide and post. "
                + "PDFs made with the PDF tools (including Images to PDF and Scan to PDF), Resize to KB, Convert format, "
                + "Photo presets and Clean before sharing are left without it, as forms and official photos must be unmarked.", 14, SUB, false));
        content.addView(w, fullWidth(8));
        content.addView(section("ABOUT"));
        LinearLayout a = card();
        a.addView(text("LongSplit " + version(), 16, TEXT, true));
        TextView ad = text("Works fully offline and needs no permissions.", 14, SUB, false);
        ad.setPadding(0, dp(4), 0, dp(14));
        a.addView(ad);
        a.addView(pill("Share LongSplit app", ACCENT, v -> shareApp()));
        TextView ah = text("Sends the app itself (" + apkName() + ") with WhatsApp, Nearby Share or Bluetooth.", 13, SUB, false);
        ah.setPadding(0, dp(10), 0, 0);
        a.addView(ah);
        content.addView(a, fullWidth(8));
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    private String apkName() { return "LongSplit-" + version() + ".apk"; }

    private void shareApp() {
        Uri u = Files.apk(apkName());
        Intent s = new Intent(Intent.ACTION_SEND).setType("application/vnd.android.package-archive")
                .putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        s.setClipData(ClipData.newRawUri(apkName(), u));
        startActivity(Intent.createChooser(s, "Share LongSplit app"));
    }

    // ===================== Order page =====================
    private int orderMode;
    private ArrayList<Uri> orderUris = new ArrayList<>();
    private final HashMap<Uri, Bitmap> thumbs = new HashMap<>();

    private void openOrder(int mode, List<Uri> uris) {
        orderMode = mode;
        orderUris = new ArrayList<>(new java.util.LinkedHashSet<>(uris));
        for (Bitmap b : thumbs.values()) if (b != null) b.recycle();
        thumbs.clear();
        go(orderScreen);
    }

    private void order() {
        int m = orderMode;
        page("Order", true, null);
        String tn = m == CAROUSEL && storyMode ? TITLES[STORYMAKER] : TITLES[m];
        TextView title = text(orderUris.size() + " of up to " + max(m) + "  ·  " + tn, 16, TEXT, true);
        content.addView(title, fullWidth(4));
        TextView hint = text("Long-press and drag to change the order. Tap × to remove one.", 14, SUB, false);
        content.addView(hint, fullWidth(4));
        OrderView[] ov = new OrderView[1];
        ov[0] = new OrderView(this, orderUris, thumbs, CARD, ACCENT,
                () -> title.setText(orderUris.size() + " of up to " + max(m) + "  ·  " + tn));
        content.addView(ov[0], fullWidth(14));
        LinearLayout a = new LinearLayout(this);
        addAction(a, pill("Add more", CARD2, v -> {
            int left = max(m) - orderUris.size();
            if (left <= 0) toast("That's the most for " + TITLES[m]);
            else pick(ADD_MORE + m, left);
        }), false);
        addAction(a, pill("Continue", COLORS[m], v -> {
            int min = min(m);
            if (orderUris.size() < min) { toast("Add at least " + min + " images"); return; }
            process(m, orderUris, true);
        }), true);
        bottom.addView(a);
        ArrayList<Uri> need = new ArrayList<>();
        for (Uri u : orderUris) if (!thumbs.containsKey(u)) need.add(u);
        if (!need.isEmpty()) {
            int tok = pageToken;
            new Thread(() -> {
                for (Uri u : need) {
                    Bitmap b;
                    try { b = small(u, dp(110)); } catch (Throwable t) { b = null; }
                    Bitmap fb = b;
                    runOnUiThread(() -> {
                        thumbs.put(u, fb);
                        if (tok == pageToken) ov[0].invalidate();
                    });
                }
            }).start();
        }
    }

    // ===================== Result page =====================
    private void result() {
        page("Result", true, null);
        render();
    }

    private boolean isPdf() { return !results.isEmpty() && PDF_MIME.equals(results.get(0).mime); }

    private boolean canAdjustCuts() {
        return (lastMode == SPLIT || lastMode == PAGES) && lastUris != null && lastUris.size() == 1 && lastCuts != null;
    }

    private void render() {
        if (stack.isEmpty() || top() != resultScreen) return;
        if (lastMode == CAROUSEL) { renderCarousel(); return; }
        if (lastMode == GRIDPLAN) { renderGrid(); return; }
        content.removeAllViews();
        bottom.removeAllViews();
        boolean done = !resBusy && !results.isEmpty();
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        if (resBusy) {
            ProgressBar spinner = new ProgressBar(this);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
            statusRow.addView(spinner, new LinearLayout.LayoutParams(dp(26), dp(26)));
        }
        TextView st = text(resMsg, 16, TEXT, true);
        st.setPadding(resBusy ? dp(12) : 0, 0, 0, 0);
        statusRow.addView(st, new LinearLayout.LayoutParams(0, -2, 1f));
        content.addView(statusRow, fullWidth(8));
        if (done) {
            String info = resInfo + (saved ? "" : (resInfo.isEmpty() ? "" : "\n") + "Not saved yet. Save keeps it, Discard removes it.");
            if (!info.isEmpty()) {
                TextView i = text(info, 14, SUB, false);
                i.setLineSpacing(dp(3), 1f);
                content.addView(i, fullWidth(6));
            }
        }
        if (lastMode == SPLIT && lastUris != null && done) {
            LinearLayout c = card();
            c.setPadding(dp(18), dp(2), dp(18), dp(16));
            c.addView(seg("Columns", "cols2", i -> { cutOverride = null; edits.clear(); rerun(); }, "Auto", "2", "3", "4"));
            content.addView(c, fullWidth(14));
        }
        if (done) {
            LinearLayout tools = new LinearLayout(this);
            if (results.size() == 1 && !isPdf() && !isPlainImage(lastMode) && !isEditTool(lastMode))
                addAction(tools, smallPill("Edit", v -> openEditor(results.get(0).uri, true)), false);
            if (canAdjustCuts())
                addAction(tools, smallPill("Adjust cuts", v -> go(this::adjustCuts)), tools.getChildCount() > 0);
            if (lastMode == GRID && pref("gfill") == 0)
                addAction(tools, smallPill("Adjust tiles", v -> go(this::adjustTiles)), tools.getChildCount() > 0);
            if (tools.getChildCount() > 0) content.addView(tools, fullWidth(14));

            if (results.size() == 1 || isPdf()) {
                ImageView p = new ImageView(this);
                p.setAdjustViewBounds(true);
                p.setScaleType(ImageView.ScaleType.FIT_CENTER);
                p.setBackground(pressable(round(CARD, 16)));
                p.setClipToOutline(true);
                p.setImageBitmap(results.get(0).thumb);
                p.setOnClickListener(v -> open(0));
                content.addView(p, fullWidth(16));
            } else {
                LinearLayout row = null;
                for (int i = 0; i < results.size(); i++) {
                    if (i % 3 == 0) {
                        row = new LinearLayout(this);
                        content.addView(row, fullWidth(i == 0 ? 16 : 8));
                    }
                    ImageView t = new ImageView(this);
                    t.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    t.setBackground(pressable(round(CARD, 12)));
                    t.setClipToOutline(true);
                    t.setPadding(dp(4), dp(4), dp(4), dp(4));
                    t.setImageBitmap(results.get(i).thumb);
                    final int idx = i;
                    t.setOnClickListener(v -> open(idx));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(150), 1f);
                    if (i % 3 > 0) lp.leftMargin = dp(8);
                    row.addView(t, lp);
                }
                for (int i = results.size() % 3; i > 0 && i < 3; i++) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
                    lp.leftMargin = dp(8);
                    row.addView(new View(this), lp);
                }
            }
            TextView hint = text(isPdf() ? "Tap to open the PDF" : results.size() > 1 ? "Tap an image to open it" : "Tap to open", 13, SUB, false);
            hint.setGravity(Gravity.CENTER);
            content.addView(hint, fullWidth(10));
            LinearLayout a = new LinearLayout(this);
            if (!saved) {
                addAction(a, pill("Discard", CARD2, v -> discard()), false);
                addAction(a, pill("Share", CARD2, v -> share()), true);
                addAction(a, pill("Save", ACCENT, v -> save()), true);
            } else {
                addAction(a, pill("Done", CARD2, v -> back()), false);
                addAction(a, pill("Share", ACCENT, v -> share()), true);
            }
            bottom.addView(a);
        }
    }

    private void show(String msg, boolean busy) { resMsg = msg; resBusy = busy; render(); }

    private String where() {
        return isPdf() ? "Download/LongSplit" : lastFolder != null ? "Pictures/LongSplit/" + lastFolder : "Pictures/LongSplit";
    }

    /** PDF to images: the folder (named after the PDF) inside Pictures/LongSplit. */
    private volatile String lastFolder;

    private void save() {
        if (saved || results.isEmpty()) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.IS_PENDING, 0);
            for (Out o : results) getContentResolver().update(o.uri, cv, null, null);
            saved = true;
            resMsg = lastMode == CAROUSEL ? "Saved " + results.size() + " slides to " + where()
                    : lastMode == GRIDPLAN ? "Saved " + results.size() + " posts to " + where()
                    : isPdf() && results.size() > 1 ? "Saved " + results.size() + " PDFs to " + where()
                    : results.size() > 1 ? "Saved " + results.size() + " images to " + where() : "Saved to " + where();
            if (lastMode == SCAN) clearScan();
            render();
        } catch (Exception e) {
            toast("Could not save: " + e.getMessage());
        }
    }

    private void discard() {
        leaveResult(false);
        toast("Discarded");
        if (lastMode == SCAN) {
            // The scanned pages go too: back to the start.
            clearScan();
            while (stack.size() > 1) stack.remove(stack.size() - 1);
            top().run();
            updateBack();
            return;
        }
        back();
    }

    /** Makes the result again with the current settings and adjustments. */
    private void rerun() {
        if (resBusy || lastUris == null) return;
        if (!saved) for (Out o : results) remove(o.uri);
        results = new ArrayList<>();
        process(lastMode, lastUris, false);
    }

    /** Called when the Result screen is left: unsaved results are deleted, a running job is dropped. */
    private void leaveResult(boolean say) {
        boolean lost = resBusy || (!saved && !results.isEmpty());
        job++;
        clearCarousel();
        if (!saved) for (Out o : results) remove(o.uri);
        if (!saved && lastFolder != null && !results.isEmpty()) dropEmptyFolder(lastFolder);
        results = new ArrayList<>();
        resBusy = false;
        if (lost && say) toast("Not saved");
    }

    /** PDF to images: removes the Pictures/LongSplit/<name> folder again when nothing was kept in it. */
    private void dropEmptyFolder(String name) {
        try {
            File d = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "LongSplit/" + name);
            String[] left = d.list();
            if (left != null && left.length == 0) d.delete();
        } catch (Exception ignored) {
        }
    }

    private void open(int i) {
        Out o = results.get(i);
        openUri(Files.wrap(o.uri, o.name), o.mime);
    }

    private void openUri(Uri u, String mime) {
        try {
            Intent v = new Intent(Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // LongSplit itself accepts images, so leave it out of the list.
            Intent c = Intent.createChooser(v, "Open with").putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ownTargets());
            startActivity(c);
        } catch (Exception e) {
            toast(PDF_MIME.equals(mime) ? "No app found to open PDFs" : "No app found to open images");
        }
    }

    private ComponentName[] ownTargets() {
        String[] names = {"Main", "ShareSplit", "SharePages", "ShareStitch", "SharePdf", "ShareEdit", "ShareCarousel", "SharePdfTools"};
        ComponentName[] r = new ComponentName[names.length];
        for (int i = 0; i < names.length; i++) r[i] = new ComponentName(this, "com.longsplit." + names[i]);
        return r;
    }

    private void share() {
        save();
        if (!saved) return;
        ArrayList<Uri> us = new ArrayList<>();
        for (Out o : results) us.add(o.uri);
        if (lastMode == CAROUSEL) shareSlides(us);
        else if (lastMode == WSTATUS) shareStatus(us);
        else if (lastMode == GRIDPLAN) shareGrid(us);
        else shareUris(us, isPdf() ? PDF_MIME : "image/*");
    }

    private void shareUris(ArrayList<Uri> us, String mime) {
        Intent s = us.size() == 1
                ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, us.get(0))
                : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
        s.setType(mime != null && mime.startsWith("image/") ? "image/*" : mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(s, "Share").putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ownTargets()));
    }

    // ===================== Edit page =====================
    private Uri editSrc;
    private boolean editFromResult;
    private ArrayList<Edits.Op> editOps = new ArrayList<>();
    private EditView editView;
    private int edTool = Edits.HIDE, edHide = Edits.PIXELATE, edSize = 1, edColor = 2;

    private void openEditor(Uri src, boolean fromResult) {
        editSrc = src;
        editFromResult = fromResult;
        editOps = new ArrayList<>();
        if (!fromResult) edits.clear();
        go(editScreen);
    }

    private void editor() {
        page(editFromResult ? "Edit result" : "Edit image", true, null, false);
        editView = null;
        LinearLayout opts = new LinearLayout(this);
        opts.setOrientation(LinearLayout.VERTICAL);
        int[] toolSel = {edTool};
        content.addView(chips(null, new String[]{"Hide", "Text", "Arrow", "Box"}, toolSel, i -> {
            edTool = i;
            if (editView != null) editView.tool = i;
            editorOptions(opts);
        }));
        content.addView(opts);
        editorOptions(opts);
        TextView hint = text("", 13, SUB, false);
        hint.setPadding(dp(2), dp(8), 0, dp(6));
        content.addView(hint);
        FrameLayout area = new FrameLayout(this);
        content.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView wait = loading(area);
        LinearLayout a = new LinearLayout(this);
        addAction(a, pill("Undo", CARD2, v -> { if (editView != null) editView.undo(); }), false);
        addAction(a, pill("Done", VIOLET, v -> editDone()), true);
        bottom.addView(a);
        Uri src = editSrc;
        async(() -> preview(src), bmp -> {
            area.removeView(wait);
            editView = new EditView(this, bmp, editOps, new EditView.Host() {
                @Override public void askText(float nx, float ny) { Main.this.askText(nx, ny); }
                @Override public void changed() { }
            });
            editView.tool = edTool;
            editView.hideStyle = edHide;
            editView.textSize = edSize;
            editView.color = edColor;
            area.addView(editView, new FrameLayout.LayoutParams(-1, -1));
            editView.post(() -> hint.setText(editView.tall()
                    ? "Drag with one finger to use the tool. Scroll with two fingers."
                    : "Drag on the image to use the tool."));
        }, t -> wait.setText("Could not open the image"));
    }

    private void editorOptions(LinearLayout opts) {
        opts.removeAllViews();
        if (edTool == Edits.HIDE) {
            int[] s = {edHide};
            opts.addView(chips(null, new String[]{"Pixelate", "Blur", "Solid"}, s, i -> {
                edHide = i;
                if (editView != null) editView.hideStyle = i;
            }));
            return;
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, 0);
        if (edTool == Edits.TEXT) {
            int[] s = {edSize};
            LinearLayout sz = chips(null, new String[]{"S", "M", "L"}, s, i -> {
                edSize = i;
                if (editView != null) editView.textSize = i;
            });
            sz.setPadding(0, 0, 0, 0);
            row.addView(sz, new LinearLayout.LayoutParams(0, -2, 1f));
        } else {
            row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        View[] dots = new View[Edits.COLORS.length];
        for (int i = 0; i < dots.length; i++) {
            View dot = new View(this);
            final int idx = i;
            dot.setOnClickListener(v -> {
                edColor = idx;
                if (editView != null) editView.color = idx;
                paintDots(dots);
            });
            dots[i] = dot;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(36), dp(36));
            lp.leftMargin = dp(8);
            row.addView(dot, lp);
        }
        paintDots(dots);
        opts.addView(row);
    }

    private void paintDots(View[] dots) {
        for (int i = 0; i < dots.length; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Edits.COLORS[i]);
            g.setStroke(dp(i == edColor ? 3 : 1), i == edColor ? ACCENT : 0xFF5A6070);
            dots[i].setBackground(g);
        }
    }

    private void askText(float nx, float ny) {
        EditText in = new EditText(this);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        in.setSingleLine(true);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(in);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Add text").setView(f)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Add", (x, w) -> {
                    String s = in.getText().toString().trim();
                    if (!s.isEmpty() && editView != null) editView.addText(s, nx, ny);
                }).create();
        d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
        in.requestFocus();
    }

    private void editDone() {
        if (editView == null) return;
        if (editFromResult) {
            if (editOps.isEmpty()) { pop(); return; }
            edits.addAll(Edits.copy(editOps));
            pop();
            rerun();
        } else {
            edits.clear();
            edits.addAll(Edits.copy(editOps));
            ArrayList<Uri> one = new ArrayList<>();
            one.add(editSrc);
            process(EDIT, one, false);
        }
    }

    // ===================== Adjust cuts page =====================
    private void adjustCuts() {
        page("Adjust cuts", true, null, false);
        TextView hint = text("Drag a line up or down. When let go, it moves to a blank row if one is close. "
                + "Drag elsewhere to scroll.", 13, SUB, false);
        hint.setPadding(dp(4), 0, 0, dp(10));
        content.addView(hint);
        FrameLayout area = new FrameLayout(this);
        content.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView wait = loading(area);
        CutView[] cv = new CutView[1];
        int[][] auto = new int[1][];
        LinearLayout a = new LinearLayout(this);
        addAction(a, pill("Reset", CARD2, v -> { if (cv[0] != null) cv[0].set(auto[0]); }), false);
        addAction(a, pill("Apply", COLORS[lastMode], v -> {
            if (cv[0] == null) return;
            int[] c = cv[0].cuts.clone();
            cutOverride = Arrays.equals(c, auto[0]) ? null : c;
            edits.clear();
            pop();
            rerun();
        }), true);
        bottom.addView(a);
        Uri u = lastUris.get(0);
        int mode = lastMode, cols = lastCols;
        int[] current = (cutOverride != null ? cutOverride : lastCuts).clone();
        async(() -> {
            Bitmap s = load(u, 0, true);
            int w = s.getWidth(), h = s.getHeight();
            int[] au = mode == SPLIT ? cuts(s, cols, pref("smart") == 1) : pageCuts(s, pageH(w));
            int[] buf = new int[w];
            int[] sc = new int[h];
            int min = Integer.MAX_VALUE;
            for (int y = 0; y < h; y++) { sc[y] = rowScore(s, y, buf); min = Math.min(min, sc[y]); }
            boolean[] blank = new boolean[h];
            for (int y = 0; y < h; y++) blank[y] = sc[y] <= min + w / 4;
            Bitmap p = scaledPreview(s);
            s.recycle();
            return new Object[]{p, h, au, blank, mode == PAGES ? pageH(w) : 0};
        }, r -> {
            area.removeView(wait);
            auto[0] = (int[]) r[2];
            int h = (int) r[1];
            int[] start = current.length == auto[0].length && current[current.length - 1] == h ? current : auto[0].clone();
            cv[0] = new CutView(this, (Bitmap) r[0], h, start, (boolean[]) r[3], (int) r[4], ACCENT);
            area.addView(cv[0], new FrameLayout.LayoutParams(-1, -1));
        }, t -> wait.setText("Could not open the image"));
    }

    // ===================== Adjust tiles page =====================
    private void adjustTiles() {
        page("Adjust tiles", true, null, false);
        TextView hint = text("Tap a tile, then drag to choose which part of the photo it shows.", 13, SUB, false);
        hint.setPadding(dp(4), 0, 0, dp(10));
        content.addView(hint);
        FrameLayout area = new FrameLayout(this);
        content.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView wait = loading(area);
        ArrayList<Bitmap> photos = new ArrayList<>();
        int n = Math.min(lastUris.size(), 9);
        float[][] off = new float[9][2];
        if (tileOff != null) for (int i = 0; i < 9; i++) off[i] = tileOff[i].clone();
        GridPlan[] plan = new GridPlan[1];
        Comp[] last = new Comp[1];
        Runnable redraw = () -> {
            Comp k = gridPreview(plan[0], photos, off);
            RectF[] rects = new RectF[plan[0].count];
            for (int i = 0; i < plan[0].count; i++) rects[i] = k.map(plan[0].tiles[i]);
            last[0] = k;
            tvSet(area, k.out, rects);
        };
        this.tileHost = (i, dx, dy) -> {
            if (plan[0] == null || last[0] == null || i >= photos.size()) return;
            RectF dst = last[0].map(plan[0].tiles[i]);
            Bitmap b = photos.get(i);
            float cover = Math.max(dst.width() / b.getWidth(), dst.height() / b.getHeight());
            float slackX = b.getWidth() - dst.width() / cover, slackY = b.getHeight() - dst.height() / cover;
            if (slackX > 0.5f) off[i][0] = Math.max(-1, Math.min(1, off[i][0] - 2 * (dx / cover) / slackX));
            if (slackY > 0.5f) off[i][1] = Math.max(-1, Math.min(1, off[i][1] - 2 * (dy / cover) / slackY));
            redraw.run();
        };
        LinearLayout a = new LinearLayout(this);
        addAction(a, pill("Reset", CARD2, v -> {
            for (float[] o : off) { o[0] = 0; o[1] = 0; }
            if (plan[0] != null) redraw.run();
        }), false);
        addAction(a, pill("Apply", AMBER, v -> {
            tileOff = off;
            edits.clear();
            pop();
            rerun();
        }), true);
        bottom.addView(a);
        ArrayList<Uri> us = new ArrayList<>(lastUris.subList(0, n));
        async(() -> {
            ArrayList<Bitmap> bs = new ArrayList<>();
            for (Uri u : us) bs.add(load(u, 360, true));
            return bs;
        }, bs -> {
            photos.addAll(bs);
            int[] ws = new int[bs.size()], hs = new int[bs.size()];
            for (int i = 0; i < bs.size(); i++) { ws[i] = bs.get(i).getWidth(); hs[i] = bs.get(i).getHeight(); }
            plan[0] = gridPlan(ws, hs);
            area.removeView(wait);
            redraw.run();
        }, t -> wait.setText("Could not open the photos"));
    }

    private interface TileHost { void drag(int i, float dx, float dy); }

    private TileHost tileHost;
    private TileView tileView;

    private void tvSet(FrameLayout area, Bitmap b, RectF[] rects) {
        if (tileView == null || tileView.getParent() != area) {
            tileView = new TileView(this, (i, dx, dy) -> { if (tileHost != null) tileHost.drag(i, dx, dy); }, ACCENT);
            area.addView(tileView, new FrameLayout.LayoutParams(-1, -1));
        }
        tileView.set(b, rects);
    }

    // ===================== Picking and processing =====================
    private static int aliasMode(Intent i) {
        ComponentName c = i.getComponent();
        String n = c == null ? "" : c.getClassName();
        if (n.endsWith(".ShareSplit")) return SPLIT;
        if (n.endsWith(".SharePages")) return PAGES;
        if (n.endsWith(".ShareStitch")) return STITCH;
        if (n.endsWith(".SharePdf")) return PDF;
        if (n.endsWith(".ShareEdit")) return EDIT;
        if (n.endsWith(".ShareCarousel")) return CAROUSEL;
        if (n.endsWith(".SharePdfTools")) return -1;
        return 0;
    }

    private void handleIntent(Intent i) {
        if (SHORTCUT.equals(i.getAction()) && i.getData() != null) {
            String t = i.getData().getSchemeSpecificPart();
            int m = "split".equals(t) ? SPLIT : "stitch".equals(t) ? STITCH : "pdf".equals(t) ? PDF : "edit".equals(t) ? EDIT
                    : "carousel".equals(t) ? CAROUSEL : "scan".equals(t) ? SCAN : 0;
            if (m == CAROUSEL || m == SCAN) go(() -> tool(m)); // a design or clean-up is picked first
            else if (m != 0) {
                go(() -> tool(m));
                pick(m, max(m));
            }
            return;
        }
        ArrayList<Uri> uris = new ArrayList<>();
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            Uri u = (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())) {
            ArrayList<Uri> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) uris.addAll(l);
        } else if (i.getData() != null) uris.add(i.getData());
        if (uris.isEmpty()) return;
        int alias = aliasMode(i);
        String type = i.getType();
        if (alias == -1 || PDF_MIME.equals(type)) { pdfChooser(uris); return; }
        if (alias == CAROUSEL) { carouselWith(uris); return; }
        if (alias != 0) { start(alias, uris); return; }
        if (Intent.ACTION_EDIT.equals(i.getAction())) { start(EDIT, uris); return; }
        int n = uris.size();
        int[] modes = n == 1 ? new int[]{SPLIT, PAGES, PDF, EDIT, CROP, ADJUST, FILTERS, BLUR, BORDER, CLEAN, RESIZE, CONVERT, PRESET,
                CAROUSEL, STORYMAKER, REELCOVER, WSTATUS, GRIDPLAN}
                : new int[]{SPLIT, PAGES, ATTACH, GRID, STITCH, PDF, FILTERS, CLEAN, RESIZE, CONVERT, CAROUSEL, STORYMAKER, WSTATUS, GRIDPLAN};
        String[] labels = n == 1 ? new String[]{"Long split", "Split into pages", "Make PDF", "Edit image", "Crop, rotate, flip", "Adjust",
                "Filters", "Tap to blur", "Border and corners", "Clean before sharing", "Resize to KB", "Convert format",
                "Passport, visa or DP photo", "Instagram carousel", "Instagram Story slides", "Reel cover", "WhatsApp status",
                "Split across profile grid"}
                : new String[]{"Long split each", "Split each into pages", "Attach together", "Grid collage", "Stitch screenshots", "Make PDF",
                "Same filter on all", "Clean before sharing", "Resize each to KB", "Convert format", "Instagram carousel", "Instagram Story slides", "WhatsApp status",
                "Plan profile grid"};
        new AlertDialog.Builder(this).setTitle(n == 1 ? "1 image" : n + " images")
                .setItems(labels, (d, w) -> {
                    if (modes[w] == CAROUSEL || modes[w] == STORYMAKER) carouselWith(uris, modes[w]);
                    else if (modes[w] == GRIDPLAN) {
                        prefs.edit().putInt("gpm", n == 1 ? 1 : 0).apply();
                        if (n == 1) go(() -> tool(GRIDPLAN));
                        start(GRIDPLAN, uris);
                    } else if (isPlainImage(modes[w])) {
                        // Settings such as the size limit are on the tool's page, so it opens first.
                        pendingShared = new ArrayList<>(uris);
                        go(() -> tool(modes[w]));
                    } else start(modes[w], uris);
                })
                .show();
    }

    /** Starts a tool on picked or shared images: the Order screen when there are several, else straight on. */
    private void start(int m, List<Uri> uris) {
        if (m >= MERGE && m <= NUMBERS) { startPdf(m, uris); return; }
        if (uris.size() < min(m)) { toast("Pick at least " + min(m) + (m == CAROUSEL ? " photos for this design" : " images")); return; }
        if (uris.size() > max(m)) uris = new ArrayList<>(uris.subList(0, max(m)));
        if (m == GRIDPLAN) {
            if (pref("gpm") == 0) openGridPlan(uris);
            else process(m, uris, true);
            return;
        }
        if (isEditTool(m)) openEditTool(m, uris);
        else if (m == PRESET) openPreset(uris.get(0), Math.min(2, pref("pst")));
        else if (m == REELCOVER) openPreset(uris.get(0), ImageTools.REEL);
        else if (m == EDIT) openEditor(uris.get(0), false);
        else if ((m == ATTACH || m == GRID || m == STITCH || m == PDF || m == CAROUSEL || m == WSTATUS) && uris.size() > 1) openOrder(m, uris);
        else process(m, uris, true);
    }

    private void pick(int code, int max) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 33) {
            i = new Intent(MediaStore.ACTION_PICK_IMAGES);
            if (max > 1) i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, Math.min(max, MediaStore.getPickImagesMaxLimit()));
        } else {
            i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, max > 1);
        }
        startActivityForResult(i, code);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == REQ_CAM) { cameraDone(res); return; }
        if (res != RESULT_OK || data == null) return;
        ArrayList<Uri> uris = new ArrayList<>();
        ClipData cd = data.getClipData();
        if (cd != null) for (int i = 0; i < cd.getItemCount(); i++) uris.add(cd.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (uris.isEmpty()) return;
        if (req > ADD_MORE) {
            // In the grid planner, new photos are newer posts, so they go in at the top left.
            for (Uri u : uris)
                if (!orderUris.contains(u) && orderUris.size() < max(orderMode)) {
                    if (orderMode == GRIDPLAN) orderUris.add(0, u); else orderUris.add(u);
                }
            if (top() == orderScreen || top() == gridPlanScreen || top() == pdfListScreen) top().run();
            return;
        }
        start(req, uris);
    }

    private void process(int mode, List<Uri> uris, boolean fresh) {
        if ((mode == ATTACH || mode == STITCH) && uris.size() < 2) {
            toast("Pick at least 2 images");
            return;
        }
        if (fresh) {
            cutOverride = null;
            tileOff = null;
            edits.clear();
            clearCarousel();
            carSeed = 0;
            panoOff = 0;
        }
        lastMode = mode;
        lastUris = new ArrayList<>(uris);
        lastCuts = null;
        results = new ArrayList<>();
        saved = false;
        resInfo = "";
        resMsg = "Working…";
        resBusy = true;
        final int my = ++job;
        if (top() == resultScreen) render(); else go(resultScreen);
        final ArrayList<Uri> in = lastUris;
        final ArrayList<Edits.Op> ed = Edits.copy(edits);
        final int[] override = cutOverride;
        final float[][] offs = tileOff;
        new Thread(() -> {
            ArrayList<Out> out = new ArrayList<>();
            notes.clear();
            try {
                String info = "";
                int n = in.size();
                if (mode == SPLIT) {
                    int lo = 99, hi = 0;
                    for (int i = 0; i < n; i++) {
                        if (my != job) break;
                        progress(my, n > 1 ? "Working " + (i + 1) + " of " + n + "…" : null);
                        Bitmap s = load(in.get(i), 0, true);
                        int[] c;
                        if (n == 1 && override != null && override[override.length - 1] == s.getHeight()) c = override;
                        else {
                            int cols = pref("cols2") == 0 ? autoCols(s.getWidth(), s.getHeight()) : 1 + pref("cols2");
                            c = cuts(s, cols, pref("smart") == 1);
                        }
                        int cols = c.length - 1;
                        if (n == 1) { lastCuts = c; lastCols = cols; lastSrcH = s.getHeight(); }
                        lo = Math.min(lo, cols);
                        hi = Math.max(hi, cols);
                        Comp k = split(s, c);
                        s.recycle();
                        out.add(emit(k, i == 0, ed));
                    }
                    if (override != null && n == 1) info = "Cuts adjusted by hand";
                    else if (pref("cols2") == 0) info = "Auto picked " + (lo == hi ? lo + " columns" : lo + " to " + hi + " columns");
                } else if (mode == PAGES) {
                    boolean asPdf = pref("pout") == 1;
                    Pdf pdf = null;
                    Out doc = null;
                    int pages = 0;
                    if (asPdf) { doc = newPdf(); out.add(doc); pdf = new Pdf(getContentResolver().openOutputStream(doc.uri)); }
                    for (int i = 0; i < n; i++) {
                        if (my != job) break;
                        progress(my, n > 1 ? "Working " + (i + 1) + " of " + n + "…" : null);
                        Bitmap s = load(in.get(i), 0, true);
                        int w = s.getWidth(), ph = pageH(w);
                        int[] c = n == 1 && override != null && override[override.length - 1] == s.getHeight() ? override : pageCuts(s, ph);
                        if (n == 1) { lastCuts = c; lastSrcH = s.getHeight(); }
                        for (int j = 0; j + 1 < c.length; j++) {
                            Comp k = comp(w, ph, 0);
                            k.part(s, new Rect(0, c[j], w, c[j + 1]), new RectF(0, 0, w, c[j + 1] - c[j]));
                            k.round(new RectF(0, 0, w, ph));
                            if (asPdf) addPdfPage(pdf, doc, k, pages == 0, true);
                            else out.add(emit(k, out.isEmpty(), ed));
                            pages++;
                        }
                        s.recycle();
                    }
                    if (pdf != null) pdf.close();
                    String[] shape = {"Story 9:16", "Post 4:5", "Square 1:1"};
                    info = "Cut into " + pages + (pages == 1 ? " page" : " pages") + "  ·  " + shape[pref("pshape")];
                    if (override != null && n == 1) info += "  ·  cuts adjusted by hand";
                    if (asPdf) lastSize = pages + (pages == 1 ? " page" : " pages");
                } else if (mode == PDF) {
                    Out doc = newPdf();
                    out.add(doc);
                    int pages = 0;
                    try (Pdf pdf = new Pdf(getContentResolver().openOutputStream(doc.uri))) {
                        for (int i = 0; i < n; i++) {
                            if (my != job) break;
                            progress(my, n > 1 ? "Adding image " + (i + 1) + " of " + n + "…" : null);
                            Bitmap s = load(in.get(i), 0, true);
                            int w = s.getWidth(), h = s.getHeight();
                            float r = h / (float) w;
                            int[] c = r > A4 * 1.6f ? cuts(s, Math.max(2, Math.round(r / A4)), true) : new int[]{0, h};
                            for (int j = 0; j + 1 < c.length; j++) {
                                int sh = Math.max(1, c[j + 1] - c[j]);
                                Comp k = comp(w, sh, 0);
                                k.part(s, new Rect(0, c[j], w, c[j] + sh), new RectF(0, 0, w, sh));
                                k.round(new RectF(0, 0, w, sh));
                                addPdfPage(pdf, doc, k, pages == 0, false);
                                pages++;
                            }
                            s.recycle();
                        }
                    }
                    info = n + (n == 1 ? " image" : " images") + " on " + pages + (pages == 1 ? " page" : " pages");
                    lastSize = pages + (pages == 1 ? " page" : " pages");
                } else if (mode == ATTACH) {
                    out.add(emit(attach(in, my), true, ed));
                } else if (mode == GRID) {
                    Comp k = grid(in, offs, my);
                    out.add(emit(k, true, ed));
                    if (lastGridDropped > 0) info = "Only the first " + (n - lastGridDropped) + " photos fit this layout";
                } else if (mode == STITCH) {
                    out.add(emit(stitch(in, my), true, ed));
                    info = "Stitched " + n + " screenshots  ·  " + lastJoins + " of " + (n - 1) + " joins matched";
                    if (lastJoins < n - 1) info += "\nSome screenshots didn't overlap, so they were placed one below the other.";
                } else if (mode == CAROUSEL) {
                    info = carousel(in, my, out);
                } else if (mode == GRIDPLAN) {
                    info = gridOut(in, my, out);
                } else if (isEditTool(mode)) {
                    info = editOut(mode, in, my, out);
                } else if (isPlainImage(mode)) {
                    info = plainImage(mode, in, my, out);
                } else if (isPdfMode(mode)) {
                    info = pdfJob(mode, in, my, out);
                } else if (mode == EDIT) {
                    Bitmap s = load(in.get(0), 0, false);
                    Comp k = comp(s.getWidth(), s.getHeight(), 0);
                    k.part(s, null, new RectF(0, 0, s.getWidth(), s.getHeight()));
                    k.round(new RectF(0, 0, s.getWidth(), s.getHeight()));
                    s.recycle();
                    out.add(emit(k, true, ed));
                    info = ed.isEmpty() ? "No edits" : ed.size() + (ed.size() == 1 ? " edit" : " edits");
                }
                if (my != job) throw new InterruptedException();
                if (!ed.isEmpty() && mode != EDIT && out.size() == 1) info += (info.isEmpty() ? "" : "\n") + "With your edits";
                for (String note : notes) info += (info.isEmpty() ? "" : "\n") + note;
                String fi = info;
                boolean pdfOut = !out.isEmpty() && PDF_MIME.equals(out.get(0).mime);
                String msg = mode == CAROUSEL || mode == GRIDPLAN || isPdfMode(mode) ? "Ready  ·  " + lastSize
                        : pdfOut ? "Ready  ·  PDF, " + lastSize : out.size() > 1 ? "Ready  ·  " + out.size() + " images" : "Ready  ·  " + lastSize;
                runOnUiThread(() -> {
                    if (my != job) { for (Out o : out) remove(o.uri); return; }
                    results = out;
                    resInfo = fi;
                    show(msg, false);
                });
            } catch (Throwable t) {
                for (Out o : out) remove(o.uri);
                String m = t instanceof OutOfMemoryError ? "Too big for memory. Try fewer or smaller images."
                        : t instanceof PdfTools.Note ? t.getMessage()
                        : "Something went wrong: " + t.getMessage();
                runOnUiThread(() -> { if (my == job) show(m, false); });
            }
        }).start();
    }

    private void progress(int my, String m) {
        if (m != null) runOnUiThread(() -> { if (my == job) show(m, true); });
    }

    // ===================== Pending items =====================
    private void remove(Uri u) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Bundle q = new Bundle();
                q.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);
                getContentResolver().delete(u, q);
            } else {
                getContentResolver().delete(u, null, null);
            }
        } catch (Exception ignored) { }
    }

    /** Removes unsaved results left over from a run that was killed (older than an hour). */
    private void cleanStale() {
        new Thread(() -> {
            long cutoff = System.currentTimeMillis() / 1000 - 3600;
            Uri[] bases = {MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Downloads.EXTERNAL_CONTENT_URI};
            for (Uri base : bases) {
                String sel = MediaStore.MediaColumns.IS_PENDING + "=1 AND " + MediaStore.MediaColumns.DATE_ADDED + "<? AND ("
                        + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE 'LongSplit_%' OR " + MediaStore.MediaColumns.RELATIVE_PATH
                        + " LIKE '%/LongSplit/%')";
                String[] args = {String.valueOf(cutoff)};
                ArrayList<Uri> old = new ArrayList<>();
                Cursor c = null;
                try {
                    if (Build.VERSION.SDK_INT >= 30) {
                        Bundle q = new Bundle();
                        q.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY);
                        q.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, sel);
                        q.putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args);
                        c = getContentResolver().query(base, new String[]{MediaStore.MediaColumns._ID}, q, null);
                    } else {
                        @SuppressWarnings("deprecation") Uri b = MediaStore.setIncludePending(base);
                        c = getContentResolver().query(b, new String[]{MediaStore.MediaColumns._ID}, sel, args, null);
                    }
                    while (c != null && c.moveToNext()) old.add(ContentUris.withAppendedId(base, c.getLong(0)));
                } catch (Exception ignored) {
                } finally {
                    if (c != null) c.close();
                }
                for (Uri u : old) remove(u);
            }
        }).start();
    }

    // ===================== Loading images =====================
    private static final float A4 = 297f / 210f;

    static int lum(int c) { return (((c >> 16) & 255) * 77 + ((c >> 8) & 255) * 150 + (c & 255) * 29) >> 8; }

    /** Degrees to turn the image by, from its EXIF orientation (camera photos). */
    private int rotation(Uri u) {
        try (InputStream is = getContentResolver().openInputStream(u)) {
            int o = new ExifInterface(is).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            return o == ExifInterface.ORIENTATION_ROTATE_90 ? 90 : o == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : o == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    private int[] bounds(Uri u) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream is = getContentResolver().openInputStream(u)) { BitmapFactory.decodeStream(is, null, o); }
        if (o.outWidth <= 0) throw new Exception("Could not read an image");
        return new int[]{o.outWidth, o.outHeight};
    }

    /** Decodes at 1/sample size, turned upright. */
    private Bitmap decode(Uri u, int sample) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = Math.max(1, sample);
        Bitmap b;
        try (InputStream is = getContentResolver().openInputStream(u)) { b = BitmapFactory.decodeStream(is, null, o); }
        if (b == null) throw new Exception("Could not read an image");
        int rot = rotation(u);
        if (rot != 0) {
            Matrix m = new Matrix();
            m.postRotate(rot);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            b = r;
        }
        return b;
    }

    /** A small copy for thumbnails: short side about the given size. */
    private Bitmap small(Uri u, int shortSide) throws Exception {
        int[] d = bounds(u);
        int sh = Math.min(d[0], d[1]), ss = 1;
        while (sh / (ss * 2) >= shortSide) ss *= 2;
        return decode(u, ss);
    }

    /** A copy for the editors: at most 1080 wide and 12 megapixels. */
    private Bitmap preview(Uri u) throws Exception {
        int[] d = bounds(u);
        int ss = 1;
        while (Math.min(d[0], d[1]) / (ss * 2) >= 1080 || (long) (d[0] / ss) * (d[1] / ss) > 48_000_000L) ss *= 2;
        Bitmap b = decode(u, ss);
        Bitmap p = scaledPreview(b);
        if (p != b) b.recycle();
        return p;
    }

    private static Bitmap scaledPreview(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        double s = Math.min(1, 1080.0 / w);
        if ((double) w * s * h * s > 12_000_000) s = Math.sqrt(12_000_000.0 / ((double) w * h));
        if (s >= 0.999) return b.copy(Bitmap.Config.ARGB_8888, false);
        return Bitmap.createScaledBitmap(b, Math.max(1, (int) (w * s)), Math.max(1, (int) (h * s)), true);
    }

    /** Decodes an image (shrinking it when its short side is well above minShort) and trims system bars. */
    private Bitmap load(Uri u, int minShort, boolean trimBars) throws Exception {
        int ss = 1;
        if (minShort > 0) {
            int[] d = bounds(u);
            int sh = Math.min(d[0], d[1]);
            while (sh / (ss * 2) >= minShort) ss *= 2;
        }
        Bitmap b = decode(u, ss);
        int trim = trimBars ? pref("trim") : 0;
        // Only phone screenshots have system bars to trim.
        if (trim > 0 && b.getHeight() >= 1.6f * b.getWidth()) {
            int screenW = Math.min(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels);
            float k = b.getWidth() / (float) screenW;
            // Taller than a phone screen (a long screenshot): trim only where a bar edge is clearly found.
            boolean sure = b.getHeight() > 2.6f * b.getWidth();
            int top = barEdge(b, Math.round(sysDimen("status_bar_height") * k), true, sure);
            int bot = trim == 2 ? barEdge(b, Math.round(sysDimen("navigation_bar_height") * k), false, sure) : 0;
            if (top + bot > 0 && top + bot < b.getHeight() - 10) {
                Bitmap c = Bitmap.createBitmap(b, 0, top, b.getWidth(), b.getHeight() - top - bot);
                if (c != b) b.recycle();
                b = c;
            }
        }
        return b;
    }

    /**
     * Finds where a system bar ends: a row near the estimate (and within the outer 8% of the image)
     * where the colour changes sharply across most of the width. Returns the number of rows to trim
     * from that edge, or the estimate when no clear edge is found (0 when sure is set).
     */
    private static int barEdge(Bitmap b, int est, boolean top, boolean sure) {
        int w = b.getWidth(), h = b.getHeight();
        if (est <= 0) return 0;
        int lim = h * 8 / 100;
        int lo = Math.max(2, Math.round(est * 0.6f)), hi = Math.min(lim, Math.round(est * 1.4f) + 2);
        if (lo > hi) return sure ? 0 : Math.min(est, lim);
        int[] a = new int[w], c = new int[w];
        float[] sc = new float[hi - lo + 1];
        float best = 0;
        int x0 = w / 50;
        for (int t = lo; t <= hi; t++) {
            // The two rows on either side of the boundary that trimming t rows would leave.
            b.getPixels(a, 0, w, 0, top ? t - 1 : h - t - 1, w, 1);
            b.getPixels(c, 0, w, 0, top ? t : h - t, w, 1);
            int changed = 0;
            for (int k = 0; k < 96; k++) {
                int x = x0 + k * (w - 2 * x0 - 1) / 95;
                int p = a[x], q = c[x];
                int d = Math.abs(((p >> 16) & 255) - ((q >> 16) & 255)) + Math.abs(((p >> 8) & 255) - ((q >> 8) & 255))
                        + Math.abs((p & 255) - (q & 255));
                if (d > 60) changed++;
            }
            sc[t - lo] = changed / 96f;
            best = Math.max(best, sc[t - lo]);
        }
        if (best < 0.7f) return sure ? 0 : Math.min(est, lim);
        int pick = lo;
        for (int t = lo; t <= hi; t++)
            if (sc[t - lo] >= best - 0.02f && Math.abs(t - est) < Math.abs(pick - est) || sc[pick - lo] < best - 0.02f) pick = t;
        return pick;
    }

    private int sysDimen(String name) {
        int id = getResources().getIdentifier(name, "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
    }

    // ===================== Composing =====================
    /** Messages for the Result screen, such as "scaled down to fit in memory". Written by the worker thread. */
    private final ArrayList<String> notes = new ArrayList<>();

    private int gap(int ref) {
        int g = pref("gap");
        return g == 0 ? 0 : Math.max(2, Math.round((g == 1 ? 8 : 24) * ref / 1080f));
    }

    private int bg() { return new int[]{Color.WHITE, Color.BLACK, 0xFF808080, ACCENT}[Math.min(3, pref("gapc"))]; }

    /** Largest output: about 50 megapixels (200 MB in memory). JPEG also can't go past 65535 pixels a side. */
    private static final double MEM_PX = 50_000_000, MAX_SIDE = 65000;

    /**
     * The output picture. Layout is worked out in "layout pixels" (the size of the sources); the
     * picture itself is made at scale s, which already includes the size setting, and has the outer
     * frame around it. Parts are drawn straight into it one at a time.
     */
    final class Comp {
        Bitmap out;
        Canvas c;
        float s, f;
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);

        RectF map(RectF r) { return new RectF((r.left + f) * s, (r.top + f) * s, (r.right + f) * s, (r.bottom + f) * s); }

        /** Draws part of a source into a layout rectangle, rounding its corners when set. */
        void part(Bitmap b, Rect src, RectF dst) {
            RectF d = map(dst);
            c.drawBitmap(b, src, d, paint);
        }

        /** Rounds the corners of a layout rectangle by covering them with the spacing colour. */
        void round(RectF dst) {
            int cr = pref("corner");
            if (cr == 0) return;
            RectF d = map(dst);
            float r = (cr == 1 ? 0.03f : 0.08f) * Math.min(d.width(), d.height());
            if (r < 1) return;
            Path p = new Path();
            p.setFillType(Path.FillType.EVEN_ODD);
            p.addRect(d, Path.Direction.CW);
            p.addRoundRect(d, r, r, Path.Direction.CW);
            Paint bgp = new Paint(Paint.ANTI_ALIAS_FLAG);
            bgp.setColor(bg());
            c.drawPath(p, bgp);
        }
    }

    /** Makes the output picture for a layout of W × H, scaled to the size setting and to fit in memory. */
    private Comp comp(float W, float H, float forceScale) {
        Comp k = new Comp();
        int fr = pref("frame");
        k.f = fr == 0 ? 0 : Math.max(2, (fr == 1 ? 12 : 36) * Math.min(W, H) / 1080f);
        double TW = W + 2 * k.f, TH = H + 2 * k.f, px = TW * TH;
        double s;
        if (forceScale > 0) s = forceScale;
        else {
            int size = pref("size");
            double cap = size == 0 ? 4_000_000 : size == 1 ? 8_000_000 : Double.MAX_VALUE;
            s = Math.min(1, Math.sqrt(cap / px));
            double mem = Math.min(Math.sqrt(MEM_PX / px), MAX_SIDE / Math.max(TW, TH));
            if (mem < s) {
                s = mem;
                addNote("Too big for memory, so it was scaled down to " + Math.max(1, Math.round(s * 100)) + "%.");
            }
        }
        while (true) {
            try {
                k.out = Bitmap.createBitmap(Math.max(1, (int) Math.round(TW * s)), Math.max(1, (int) Math.round(TH * s)), Bitmap.Config.ARGB_8888);
                break;
            } catch (OutOfMemoryError e) {
                if (forceScale > 0 || s < 0.05) throw e;
                s *= 0.7;
                addNote("Too big for memory, so it was scaled down to " + Math.max(1, Math.round(s * 100)) + "%.");
            }
        }
        k.s = (float) s;
        k.c = new Canvas(k.out);
        k.c.drawColor(bg());
        return k;
    }

    private void addNote(String n) {
        synchronized (notes) {
            for (int i = notes.size() - 1; i >= 0; i--) if (notes.get(i).startsWith("Too big for memory")) notes.remove(i);
            notes.add(n);
        }
    }

    // ---- Long split ----
    private int rowScore(Bitmap b, int y, int[] buf) {
        int w = b.getWidth();
        b.getPixels(buf, 0, w, 0, y, w, 1);
        int s = 0, prev = lum(buf[0]);
        for (int x = 2; x < w; x += 2) { int l = lum(buf[x]); s += Math.abs(l - prev); prev = l; }
        return s;
    }

    /** Rows to cut at: 0, the cuts, height. Smart mode moves each cut to the nearest near-blank row. */
    private int[] cuts(Bitmap b, int n, boolean smart) {
        int h = b.getHeight(), w = b.getWidth();
        int[] cuts = new int[n + 1];
        cuts[n] = h;
        int[] buf = new int[w];
        for (int k = 1; k < n; k++) {
            int ideal = (int) ((long) h * k / n);
            cuts[k] = ideal;
            if (!smart) continue;
            int win = Math.max(1, h / n / 6);
            int lo = Math.max(cuts[k - 1] + 1, ideal - win), hi = Math.min(h - 1, ideal + win);
            if (lo > hi) continue;
            cuts[k] = quietRow(b, lo, hi, ideal, buf);
        }
        return cuts;
    }

    /** The near-blank row in [lo, hi] closest to ideal. */
    private int quietRow(Bitmap b, int lo, int hi, int ideal, int[] buf) {
        int[] sc = new int[hi - lo + 1];
        int min = Integer.MAX_VALUE, best = ideal, bd = Integer.MAX_VALUE;
        for (int y = lo; y <= hi; y++) { sc[y - lo] = rowScore(b, y, buf); min = Math.min(min, sc[y - lo]); }
        int tol = min + b.getWidth() / 4;
        for (int y = lo; y <= hi; y++)
            if (sc[y - lo] <= tol && Math.abs(y - ideal) < bd) { bd = Math.abs(y - ideal); best = y; }
        return best;
    }

    /** Column count whose result is closest to the chosen shape (compared in log scale). */
    private int autoCols(int w, int h) {
        double target = new double[]{1.0, 1.25, 9 / 16.0}[pref("fit")];
        int g = gap(w), best = 2;
        double bd = Double.MAX_VALUE;
        for (int n = 2; n <= 6; n++) {
            double ratio = (h / (double) n + 2 * g) / (n * (double) w + (n + 1) * g);
            double d = Math.abs(Math.log(ratio / target));
            if (d < bd) { bd = d; best = n; }
        }
        return best;
    }

    private Comp split(Bitmap src, int[] c) {
        int n = c.length - 1, w = src.getWidth(), g = gap(w), colH = 0;
        for (int k = 0; k < n; k++) colH = Math.max(colH, c[k + 1] - c[k]);
        Comp out = comp(n * w + (n + 1) * g, colH + 2 * g, 0);
        for (int k = 0; k < n; k++) {
            int x = g + k * (w + g);
            RectF dst = new RectF(x, g, x + w, g + c[k + 1] - c[k]);
            out.part(src, new Rect(0, c[k], w, c[k + 1]), dst);
            out.round(dst);
        }
        return out;
    }

    // ---- Split into pages ----
    private int pageH(int w) { return Math.max(1, Math.round(w * new float[]{16 / 9f, 5 / 4f, 1f}[pref("pshape")])); }

    /** Cuts for pages of height ph at full width: 0, the cuts, height. */
    private int[] pageCuts(Bitmap src, int ph) {
        int w = src.getWidth(), h = src.getHeight();
        boolean smart = pref("psmart") == 1;
        ArrayList<Integer> cut = new ArrayList<>();
        cut.add(0);
        int[] buf = new int[w];
        int pos = 0;
        while (h - pos > ph) {
            int ideal = pos + ph, c = ideal;
            if (smart) c = quietRow(src, Math.max(pos + ph * 2 / 3, ideal - ph / 6), ideal, ideal, buf);
            cut.add(c);
            pos = c;
        }
        cut.add(h);
        int[] r = new int[cut.size()];
        for (int i = 0; i < r.length; i++) r[i] = cut.get(i);
        return r;
    }

    // ---- Attach ----
    /** Two passes, one image in memory at a time: first the sizes, then each drawn into place. */
    private Comp attach(List<Uri> in, int my) throws Exception {
        boolean below = pref("dir") == 1;
        int n = in.size();
        int[] ws = new int[n], hs = new int[n];
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, "Reading " + (i + 1) + " of " + n + "…");
            Bitmap b = load(in.get(i), 2000, true);
            ws[i] = b.getWidth();
            hs[i] = b.getHeight();
            b.recycle();
        }
        int ref = below ? ws[0] : hs[0], g = gap(ws[0]);
        int[] len = new int[n];
        int total = (n + 1) * g;
        for (int i = 0; i < n; i++) {
            len[i] = Math.max(1, (int) (below ? (long) hs[i] * ref / ws[i] : (long) ws[i] * ref / hs[i]));
            total += len[i];
        }
        Comp k = below ? comp(ref + 2 * g, total, 0) : comp(total, ref + 2 * g, 0);
        int pos = g;
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, "Joining " + (i + 1) + " of " + n + "…");
            Bitmap b = load(in.get(i), 2000, true);
            RectF r = below ? new RectF(g, pos, g + ref, pos + len[i]) : new RectF(pos, g, pos + len[i], g + ref);
            k.part(b, null, r);
            k.round(r);
            b.recycle();
            pos += len[i] + g;
        }
        return k;
    }

    // ---- Grid ----
    static final class GridPlan {
        int cols, rows, count;
        float W, H;
        RectF[] tiles;
    }

    private static final int[][] LAYOUTS = {{0, 0}, {1, 2}, {2, 1}, {2, 2}, {2, 3}, {3, 2}, {3, 3}};
    private int lastGridDropped;

    /**
     * Tile positions for photos of the given sizes. Layouts are columns × rows. Auto picks the
     * smallest layout that holds them all and widens the tiles of a short last row, so no tile is empty.
     */
    private GridPlan gridPlan(int[] ws, int[] hs) {
        int n = ws.length, lay = Math.min(LAYOUTS.length - 1, pref("glay"));
        GridPlan p = new GridPlan();
        boolean auto = lay == 0;
        if (auto) {
            p.cols = n <= 1 ? 1 : n <= 4 ? 2 : 3;
            p.rows = (n + p.cols - 1) / p.cols;
        } else {
            p.cols = LAYOUTS[lay][0];
            p.rows = LAYOUTS[lay][1];
        }
        p.count = Math.min(n, p.cols * p.rows);
        int cell = Integer.MAX_VALUE;
        for (int i = 0; i < p.count; i++) cell = Math.min(cell, Math.min(ws[i], hs[i]));
        cell = Math.max(320, Math.min(cell, 1440));
        float th = cell * new float[]{1f, 1.25f, 4 / 3f}[pref("gshape")];
        int g = gap(cell * p.cols);
        p.W = p.cols * cell + (p.cols + 1) * g;
        p.H = p.rows * th + (p.rows + 1) * g;
        p.tiles = new RectF[p.count];
        for (int i = 0; i < p.count; i++) {
            int r = i / p.cols, c = i % p.cols;
            float tw = cell;
            int inRow = Math.min(p.cols, p.count - r * p.cols);
            if (auto && inRow < p.cols) tw = (p.W - (inRow + 1) * g) / inRow;
            float x = g + c * (tw + g), y = g + r * (th + g);
            p.tiles[i] = new RectF(x, y, x + tw, y + th);
        }
        return p;
    }

    /** Draws photo b into tile i: Crop fills the tile (moved by off, -1 to 1), Fit shows the whole photo. */
    private void drawTile(Comp k, RectF tile, Bitmap b, float[] off) {
        RectF d = k.map(tile);
        int bw = b.getWidth(), bh = b.getHeight();
        if (pref("gfill") == 1) {
            float sc = Math.min(d.width() / bw, d.height() / bh), w = bw * sc, h = bh * sc;
            RectF r = new RectF(d.centerX() - w / 2, d.centerY() - h / 2, d.centerX() + w / 2, d.centerY() + h / 2);
            k.c.drawBitmap(b, null, r, k.paint);
            k.round(new RectF(r.left / k.s - k.f, r.top / k.s - k.f, r.right / k.s - k.f, r.bottom / k.s - k.f));
            return;
        }
        float sc = Math.max(d.width() / bw, d.height() / bh), cw = d.width() / sc, ch = d.height() / sc;
        float ox = off == null ? 0 : off[0], oy = off == null ? 0 : off[1];
        float sx = (bw - cw) * (0.5f + ox / 2), sy = (bh - ch) * (0.5f + oy / 2);
        Rect src = new Rect(Math.round(sx), Math.round(sy), Math.round(sx + cw), Math.round(sy + ch));
        k.c.drawBitmap(b, src, d, k.paint);
        k.round(tile);
    }

    private Comp grid(List<Uri> in, float[][] offs, int my) throws Exception {
        int n = Math.min(in.size(), 9);
        int[] ws = new int[n], hs = new int[n];
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, "Reading " + (i + 1) + " of " + n + "…");
            int[] d = bounds(in.get(i));
            int r = rotation(in.get(i));
            ws[i] = r == 90 || r == 270 ? d[1] : d[0];
            hs[i] = r == 90 || r == 270 ? d[0] : d[1];
        }
        GridPlan p = gridPlan(ws, hs);
        lastGridDropped = in.size() - p.count;
        Comp k = comp(p.W, p.H, 0);
        for (int i = 0; i < p.count; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, "Placing " + (i + 1) + " of " + p.count + "…");
            Bitmap b = load(in.get(i), 1440, true);
            drawTile(k, p.tiles[i], b, offs == null ? null : offs[i]);
            b.recycle();
        }
        return k;
    }

    /** A small grid for Adjust tiles, about 1000 pixels across. */
    private Comp gridPreview(GridPlan p, List<Bitmap> photos, float[][] off) {
        Comp k = comp(p.W, p.H, 1000f / Math.max(p.W, p.H));
        for (int i = 0; i < p.count && i < photos.size(); i++) drawTile(k, p.tiles[i], photos.get(i), off[i]);
        return k;
    }

    // ---- Stitch ----
    private static final int S = 64;

    /** Per-row fingerprint: luminance at S evenly spaced columns. */
    private int[][] sig(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight(), x0 = w / 20, span = w - 2 * x0;
        int[] buf = new int[w];
        int[][] s = new int[h][S];
        for (int y = 0; y < h; y++) {
            b.getPixels(buf, 0, w, 0, y, w, 1);
            for (int k = 0; k < S; k++) s[y][k] = lum(buf[x0 + k * span / S]);
        }
        return s;
    }

    private static int diff(int[] a, int[] b) {
        int d = 0;
        for (int k = 0; k < S; k++) d += Math.abs(a[k] - b[k]);
        return d;
    }

    /** Finds where B continues A: {row in A to stop at, row in B to start from}, or null. */
    private int[] overlap(int[][] A, int[][] B, int minY) {
        int hA = A.length, hB = B.length, band = Math.min(120, hB / 4);
        if (band < 8) return null;
        // Try detailed bands of B from the top down (skipping where fixed headers sit)
        // and take the first one that is found in A.
        int lo = Math.max(minY + 1, hA / 5), hi = hA - band;
        for (int t = hB / 8; t <= hB * 3 / 5 && t + band < hB; t += band / 2) {
            long d = 0;
            for (int k = 0; k < band; k += 2) {
                int[] r = B[t + k];
                for (int s = 1; s < S; s++) d += Math.abs(r[s] - r[s - 1]);
                d += diff(r, B[t + k + 1]);
            }
            if (d < (long) band * S) continue; // too plain to match reliably
            long best = Long.MAX_VALUE;
            int bestY = -1;
            for (int y = lo; y <= hi; y++) {
                long c = 0;
                for (int k = 0; k < band && c < best; k += 2) c += diff(A[y + k], B[t + k]);
                if (c < best) { best = c; bestY = y; }
            }
            if (bestY >= 0 && best / (double) ((band / 2) * S) <= 3.0) return new int[]{bestY, t};
        }
        return null;
    }

    /** A screenshot at the stitch width. */
    private Bitmap atWidth(Uri u, int W) throws Exception {
        Bitmap b = load(u, 0, true);
        if (W <= 0 || b.getWidth() == W) return b;
        Bitmap r = Bitmap.createScaledBitmap(b, W, Math.max(1, (int) ((long) b.getHeight() * W / b.getWidth())), true);
        if (r != b) b.recycle();
        return r;
    }

    /**
     * Two passes with one screenshot in memory at a time: first each one's row fingerprints are
     * compared with the one before to find the overlaps, then each is loaded again and drawn in.
     */
    private Comp stitch(List<Uri> in, int my) throws Exception {
        int n = in.size(), W = 0;
        int[] start = new int[n], end = new int[n];
        int[][] prev = null;
        int joins = 0;
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, "Matching " + (i + 1) + " of " + n + "…");
            Bitmap b = atWidth(in.get(i), W);
            if (i == 0) W = b.getWidth();
            end[i] = b.getHeight();
            int[][] cur = sig(b);
            b.recycle();
            if (prev != null) {
                int[] m = overlap(prev, cur, start[i - 1]);
                if (m != null) { end[i - 1] = m[0]; start[i] = m[1]; joins++; }
            }
            prev = cur;
        }
        lastJoins = joins;
        int H = 0;
        for (int i = 0; i < n; i++) H += end[i] - start[i];
        Comp k = comp(W, H, 0);
        int y = 0;
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, "Joining " + (i + 1) + " of " + n + "…");
            Bitmap b = atWidth(in.get(i), W);
            int h = end[i] - start[i];
            k.part(b, new Rect(0, start[i], W, end[i]), new RectF(0, y, W, y + h));
            b.recycle();
            y += h;
        }
        k.round(new RectF(0, 0, W, H));
        return k;
    }

    // ===================== Instagram carousel =====================
    private static final String[] DESIGN_DESC = {"One wide photo across the slides", "Photos flow across the cuts",
            "A cover, then 1–4 photos a slide", "Title cover, days and a timeline", "Instant-photo frames with captions",
            "Pairs with a slider on the cut", "Close-ups of up to 3 parts"};
    private static final String IG = "com.instagram.android", CAR_PREFIX = "LongSplit_carousel_", GRID_PREFIX = "LongSplit_grid_",
            EDIT_PREFIX = "LongSplit_edit_", STATUS_PREFIX = "LongSplit_status_", REEL_PREFIX = "LongSplit_reel_";
    /** Story maker: the carousel tool making 9:16 (1080 × 1920) slides for Stories. */
    private boolean storyMode;

    private int slideH() { return storyMode ? 1920 : Carousel.HEIGHTS[Math.min(2, pref("cshape"))]; }
    private ArrayList<Bitmap> carThumbs = new ArrayList<>();
    private CarouselView carView;
    private volatile Bitmap carPano;
    private float panoOff;
    private int carSeed, carPage, carViewMode;
    private volatile int carDesign;
    /** Photos shared to the Carousel target, waiting for a design to be picked. */
    private ArrayList<Uri> carShared;
    /** The layout behind the slides on screen, for taps on the preview. */
    private volatile Carousel.Plan carPlanLast;
    private volatile int[] carOrderLast;
    private volatile List<Uri> carUrisLast;
    // Changes made on the result screen; kept when the slides are made again.
    private final HashMap<Uri, String> carCaptions = new HashMap<>();
    private final HashMap<Uri, Integer> carMove = new HashMap<>();
    private final HashMap<Integer, String> carDayNames = new HashMap<>(), carPlaces = new HashMap<>();
    private ArrayList<float[]> carRegions;
    private volatile int carZoomW, carZoomH;

    private void clearCarousel() {
        carThumbs = new ArrayList<>();
        carView = null;
        carPano = null;
        carPage = 0;
        carViewMode = 0;
        carPlanLast = null;
        carCaptions.clear();
        carMove.clear();
        carDayNames.clear();
        carPlaces.clear();
        carRegions = null;
    }

    private void carouselWith(List<Uri> uris) { carouselWith(uris, CAROUSEL); }

    private void carouselWith(List<Uri> uris, int m) {
        carShared = new ArrayList<>(uris);
        go(() -> tool(m));
    }

    private void carouselTool() {
        int cm = storyMode ? STORYMAKER : CAROUSEL;
        page(TITLES[cm], true, null);
        LinearLayout hero = card();
        hero.addView(header(ICONS[cm], COLORS[cm], "How it works", HOW[cm]));
        content.addView(hero, fullWidth(4));
        content.addView(section("DESIGN"));
        LinearLayout[] cards = new LinearLayout[Carousel.DESIGNS];
        LinearLayout opts = card();
        opts.setPadding(dp(18), dp(4), dp(18), dp(18));
        TextView[] btn = new TextView[1];
        Runnable refresh = () -> {
            int sel = design();
            for (int i = 0; i < Carousel.DESIGNS; i++) {
                GradientDrawable g = round(CARD, 18);
                if (i == sel) g.setStroke(dp(2), ORANGE);
                cards[i].setBackground(pressable(g));
            }
            carouselOptions(opts, sel);
            if (btn[0] != null) btn[0].setText(carouselButton());
        };
        for (int r = 0; r < (Carousel.DESIGNS + 1) / 2; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int k = 0; k < 2; k++) {
                int i = r * 2 + k;
                if (i >= Carousel.DESIGNS) {
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 0, 1f);
                    sp.leftMargin = dp(10);
                    row.addView(new View(this), sp);
                    continue;
                }
                LinearLayout c = new LinearLayout(this);
                c.setOrientation(LinearLayout.VERTICAL);
                c.setPadding(dp(12), dp(12), dp(12), dp(12));
                c.addView(new CarouselView.Icon(this, i, ORANGE), new LinearLayout.LayoutParams(-1, dp(58)));
                TextView t = text(Carousel.NAMES[i], 14, TEXT, true);
                t.setPadding(0, dp(10), 0, 0);
                c.addView(t);
                TextView d = text(DESIGN_DESC[i], 12, SUB, false);
                d.setPadding(0, dp(2), 0, 0);
                c.addView(d);
                c.setContentDescription(Carousel.NAMES[i]);
                c.setOnClickListener(v -> { prefs.edit().putInt("cdes", i).apply(); refresh.run(); });
                cards[i] = c;
                // A card alone in the last row wraps its content; a full row stretches both cards to the taller one.
                boolean alone = i + 1 >= Carousel.DESIGNS && k == 0;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, alone ? -2 : -1, 1f);
                if (k == 1) lp.leftMargin = dp(10);
                row.addView(c, lp);
            }
            content.addView(row, fullWidth(r == 0 ? 8 : 10));
        }
        content.addView(opts, fullWidth(12));
        content.addView(outputRow(), fullWidth(12));
        LinearLayout a = new LinearLayout(this);
        a.setOrientation(LinearLayout.VERTICAL);
        btn[0] = pill(carouselButton(), ORANGE, v -> {
            if (carShared != null) start(CAROUSEL, carShared);
            else pick(CAROUSEL, max(CAROUSEL));
        });
        a.addView(btn[0]);
        if (carShared != null) {
            TextView other = text("Choose other photos", 14, SUB, true);
            other.setGravity(Gravity.CENTER);
            other.setPadding(0, dp(12), 0, dp(2));
            other.setOnClickListener(v -> { carShared = null; btn[0].setText(carouselButton()); v.setVisibility(View.GONE); });
            a.addView(other);
        }
        bottom.addView(a);
        refresh.run();
    }

    private String carouselButton() {
        if (carShared != null) return "Continue with " + carShared.size() + (carShared.size() == 1 ? " photo" : " photos");
        return design() == Carousel.PANO || design() == Carousel.ZOOM ? "Choose photo" : "Choose photos";
    }

    private void carouselOptions(LinearLayout o, int design) {
        o.removeAllViews();
        if (!storyMode) o.addView(seg("Slide shape", "cshape", "3:4", "4:5", "1:1"));
        String hint = storyMode ? "Every slide is 1080 × 1920, the full Story screen, saved as a high quality JPG."
                : "3:4 fills the profile grid. Every slide is 1080 pixels wide and saved as a high quality JPG.";
        if (design == Carousel.PANO) hint = "Pick one wide photo. " + hint;
        else if (design == Carousel.COLLAGE) {
            o.addView(seg("Layout", "clay", Carousel.LAYOUTS));
            hint = "Pick 2 to 20 photos. " + hint;
        } else if (design == Carousel.DUMP) hint = "Pick 2 to 60 photos. The first one is the cover. " + hint;
        else if (design == Carousel.POLAROID) {
            o.addView(seg("Background", "cpbg", "Paper", "Dark", "Spacing colour"));
            o.addView(seg("Photos per slide", "cptwo", "One", "Two"));
            o.addView(seg("Caption", "cpcap", "Date taken", "Blank"));
            hint = "Pick up to 20 photos (40 with two per slide). Tap a frame on the result to write its caption.";
        } else if (design == Carousel.BEFORE) {
            o.addView(seg("Layout", "cbaone", "Two slides", "One slide"));
            hint = "Pick photos in pairs: before, after, before, after… up to 10 pairs, then check the order. "
                    + "Two slides puts a slider handle on the cut, so swiping reveals the after photo.";
        } else if (design == Carousel.ZOOM) {
            o.addView(seg("Marks", "czshape", "Boxes", "Circles"));
            hint = "Pick one photo. Slide 1 shows all of it with up to 3 numbered marks; each mark gets a close-up slide. "
                    + "Place the marks on the result screen.";
        } else {
            o.addView(field("Title", "ctitle", "e.g. Goa"));
            o.addView(field("Subtitle", "csub", "e.g. Dec 2026"));
            hint = "The first photo is the cover. The rest are put into days by the date they were taken.";
        }
        TextView h = text(hint, 13, SUB, false);
        h.setPadding(0, dp(12), 0, 0);
        o.addView(h);
    }

    /** A labelled one-line text box, saved as it is typed. */
    private View field(String label, String key, String hint) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(14), 0, 0);
        box.addView(text(label, 13, SUB, false));
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setText(prefs.getString(key, ""));
        e.setHint(hint);
        e.setHintTextColor(0xFF5A6070);
        e.setTextColor(TEXT);
        e.setTextSize(15);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setBackground(round(CARD2, 12));
        e.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) { prefs.edit().putString(key, s.toString().trim()).apply(); }
        });
        box.addView(e, fullWidth(6));
        return box;
    }

    // ---- Result screen ----
    /** Makes the carousel again with the new choice, dropping one still being made. */
    private void carRerun() {
        if (resBusy) { job++; resBusy = false; }
        rerun();
    }

    private void renderCarousel() {
        content.removeAllViews();
        bottom.removeAllViews();
        boolean done = !resBusy && !results.isEmpty();
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        if (resBusy) {
            ProgressBar spinner = new ProgressBar(this);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
            statusRow.addView(spinner, new LinearLayout.LayoutParams(dp(26), dp(26)));
        }
        TextView st = text(resMsg, 16, TEXT, true);
        st.setPadding(resBusy ? dp(12) : 0, 0, 0, 0);
        statusRow.addView(st, new LinearLayout.LayoutParams(0, -2, 1f));
        content.addView(statusRow, fullWidth(8));
        // While a new version is made, the old one stays on screen so nothing moves.
        String info = resInfo + (!saved && (done || !carThumbs.isEmpty()) ? (resInfo.isEmpty() ? "" : "\n") + "Not saved yet. Save keeps it, Discard removes it." : "");
        if (!info.isEmpty()) {
            TextView i = text(info, 14, SUB, false);
            i.setLineSpacing(dp(3), 1f);
            content.addView(i, fullWidth(6));
        }
        if (done) {
            ArrayList<Bitmap> th = new ArrayList<>();
            for (Out o : results) th.add(o.thumb);
            if (!th.equals(carThumbs)) {
                carThumbs = th;
                if (carView != null) carView.panoDone();
            }
        }
        if (carThumbs.isEmpty()) return;
        int H = slideH();
        float aspect = carThumbs.get(0).getHeight() / (float) carThumbs.get(0).getWidth();
        if (carView == null) {
            carView = new CarouselView(this, new CarouselView.Host() {
                @Override public void panoMoved(float off) {
                    panoOff = off;
                    // Not inside the touch event that is still being handled by this view.
                    host.post(() -> carRerun());
                }

                @Override public void pageChanged(int p) { carPage = p; }

                @Override public boolean tap(int page, float fx, float fy) { return carTap(page, fx, fy, false); }

                @Override public void longPress(int page, float fx, float fy) { carTap(page, fx, fy, true); }
            }, ORANGE);
        } else if (carView.getParent() != null) {
            ((android.view.ViewGroup) carView.getParent()).removeView(carView);
        }
        carView.maxImgH = getResources().getDisplayMetrics().heightPixels * 0.46f;
        carView.set(carThumbs, aspect, carPage);
        carView.setPano(carDesign == Carousel.PANO ? carPano : null, panoOff);
        Carousel.Plan shown = carPlanLast;
        carView.warn = shown != null && done ? shown.warn : null;
        carView.setMode(carViewMode);
        content.addView(carView, fullWidth(14));
        TextView hint = text("", 13, SUB, false);
        hint.setGravity(Gravity.CENTER);
        Runnable setHint = () -> hint.setText(carViewMode == CarouselView.GRID ? "Instagram shows posts in the grid as 3:4 tiles"
                : carViewMode == CarouselView.CUTS ? "Red lines are where the slides are cut"
                : carDesign == Carousel.PANO ? "Swipe to see each slide. Drag up or down to choose the part of the photo."
                : carDesign == Carousel.STORY ? "Tap a day's heading to rename it. Long-press a photo to move it to another day."
                : carDesign == Carousel.POLAROID ? "Tap a frame to write its caption"
                : storyMode ? "Swipe to see each Story slide" : "Swipe to see each slide, as on Instagram");
        setHint.run();
        // Stories have no profile grid view.
        if (storyMode && carViewMode == 1) { carViewMode = 0; carView.setMode(0); setHint.run(); }
        int[] vm = {storyMode ? (carViewMode == 2 ? 1 : 0) : carViewMode};
        content.addView(chips(null, storyMode ? new String[]{"Swipe", "Show cuts"} : new String[]{"Swipe", "Profile grid", "Show cuts"}, vm, i -> {
            int mode = storyMode && i == 1 ? 2 : i;
            carViewMode = mode;
            carView.setMode(mode);
            setHint.run();
        }));
        content.addView(hint, fullWidth(8));
        LinearLayout c = card();
        c.setPadding(dp(18), dp(4), dp(18), dp(16));
        if (!storyMode) c.addView(seg("Slide shape", "cshape", i -> carRerun(), "3:4", "4:5", "1:1"));
        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        if (carDesign == Carousel.PANO) {
            int cur = carThumbs.size(), want = pref("cslides");
            addAction(tools, smallPill("−", v -> { if (cur > 2) { prefs.edit().putInt("cslides", cur - 1).apply(); carRerun(); } }), false);
            TextView n = text(cur + " slides" + (want == 0 ? " · Auto" : ""), 14, TEXT, true);
            n.setGravity(Gravity.CENTER);
            addAction(tools, n, true);
            addAction(tools, smallPill("+", v -> { if (cur < Carousel.MAX_SLIDES) { prefs.edit().putInt("cslides", cur + 1).apply(); carRerun(); } }), true);
            addAction(tools, smallPill("Auto", v -> { if (want != 0) { prefs.edit().putInt("cslides", 0).apply(); carRerun(); } }), true);
        } else if (carDesign == Carousel.COLLAGE || carDesign == Carousel.DUMP) {
            addAction(tools, smallPill("Shuffle layout", v -> {
                if (carDesign == Carousel.COLLAGE) prefs.edit().putInt("clay", (pref("clay") + 1) % Carousel.LAYOUTS.length).apply();
                else carSeed++;
                carPage = 0;
                carRerun();
            }), false);
        } else if (carDesign == Carousel.STORY) {
            addAction(tools, smallPill("Edit title", v -> askTitle()), false);
            addAction(tools, smallPill("Rename days", v -> pickDay()), true);
        } else if (carDesign == Carousel.POLAROID) {
            c.addView(seg("Background", "cpbg", i -> carRerun(), "Paper", "Dark", "Spacing colour"));
            addAction(tools, smallPill("Edit caption", v -> captionsOnPage(carPage)), false);
        } else if (carDesign == Carousel.BEFORE) {
            c.addView(seg("Layout", "cbaone", i -> { carPage = 0; carRerun(); }, "Two slides", "One slide"));
        } else if (carDesign == Carousel.ZOOM) {
            c.addView(seg("Marks", "czshape", i -> carRerun(), "Boxes", "Circles"));
            addAction(tools, smallPill("Place the marks", v -> { if (carZoomW > 0) go(this::zoomRegions); }), false);
        }
        if (tools.getChildCount() > 0) c.addView(tools, fullWidth(14));
        content.addView(c, fullWidth(12));
        if (!done) return;
        LinearLayout a = new LinearLayout(this);
        if (!saved) {
            addAction(a, pill("Discard", CARD2, v -> discard()), false);
            addAction(a, pill("Share", CARD2, v -> share()), true);
            addAction(a, pill("Save", ACCENT, v -> save()), true);
        } else {
            addAction(a, pill("Done", CARD2, v -> back()), false);
            addAction(a, pill("Share", ACCENT, v -> share()), true);
        }
        bottom.addView(a);
    }

    private void askTitle() {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        EditText t = new EditText(this), s = new EditText(this);
        t.setHint("Title");
        s.setHint("Subtitle");
        t.setSingleLine(true);
        s.setSingleLine(true);
        t.setText(prefs.getString("ctitle", ""));
        s.setText(prefs.getString("csub", ""));
        f.addView(t);
        f.addView(s);
        new AlertDialog.Builder(this).setTitle("Cover title").setView(f).setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (d, w) -> {
                    prefs.edit().putString("ctitle", t.getText().toString().trim()).putString("csub", s.getText().toString().trim()).apply();
                    carRerun();
                }).show();
    }

    /** Sends the slides in order, straight to Instagram if the user picks it. */
    private void shareSlides(ArrayList<Uri> us) {
        if (us.isEmpty()) return;
        Intent s = us.size() == 1 ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, us.get(0))
                : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
        s.setType("image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData cd = ClipData.newRawUri("slide 1", us.get(0));
        for (int i = 1; i < us.size(); i++) cd.addItem(new ClipData.Item(us.get(i)));
        s.setClipData(cd);
        Intent chooser = Intent.createChooser(s, "Share " + us.size() + (us.size() == 1 ? " slide" : " slides"))
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, ownTargets());
        Intent ig = new Intent(s).setPackage(IG);
        if (ig.resolveActivity(getPackageManager()) == null) { startActivity(chooser); return; }
        new AlertDialog.Builder(this).setTitle(us.size() == 1 ? "Share this post" : "Share " + us.size() + " slides in order")
                .setItems(new String[]{"Instagram", "Other apps"}, (d, w) -> {
                    try { startActivity(w == 0 ? ig : chooser); } catch (Exception e) { startActivity(chooser); }
                }).show();
    }

    // ---- Making the slides ----
    /** Reads the photos, lays them out with the chosen design and writes each slide. Returns the info line. */
    private String carousel(List<Uri> in, int my, ArrayList<Out> out) throws Exception {
        int design = design(), W = 1080, H = slideH();
        carDesign = design;
        float gap = new float[]{0, 20, 44}[Math.min(2, pref("gap"))];
        int n = in.size();
        if (n < min(CAROUSEL)) throw new Exception("pick at least " + min(CAROUSEL) + " photos for this design");
        int[] ws = new int[n], hs = new int[n];
        float[] asp = new float[n];
        for (int i = 0; i < n; i++) {
            if (my != job) throw new InterruptedException();
            progress(my, "Reading " + (i + 1) + " of " + n + "…");
            int[] d = bounds(in.get(i));
            int r = rotation(in.get(i));
            ws[i] = r == 90 || r == 270 ? d[1] : d[0];
            hs[i] = r == 90 || r == 270 ? d[0] : d[1];
            asp[i] = ws[i] / (float) hs[i];
        }
        int[] order = new int[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Carousel.Plan p;
        String info;
        if (design == Carousel.PANO) {
            int want = pref("cslides"), slides = want == 0 ? Carousel.autoPanoSlides(ws[0], hs[0], W, H) : want;
            p = Carousel.pano(ws[0], hs[0], slides, panoOff, W, H);
            if (carPano == null) carPano = small(in.get(0), 480);
            info = (want == 0 ? "Auto picked " + slides + " slides" : slides + " slides") + " for this photo";
        } else if (design == Carousel.COLLAGE) {
            int lay = Math.min(Carousel.LAYOUTS.length - 1, pref("clay"));
            p = Carousel.collage(n, W, H, lay, gap);
            info = "Layout: " + Carousel.LAYOUTS[lay] + "  ·  " + n + " photos";
        } else if (design == Carousel.DUMP) {
            p = Carousel.dump(asp, W, H, gap, carSeed);
            info = "Cover and " + (p.slides - 1) + " more slides  ·  " + n + " photos";
        } else if (design == Carousel.STORY) {
            int[] day = new int[n];
            ArrayList<String> labels = new ArrayList<>();
            String[] note = {""};
            order = storyOrder(in, day, labels, note);
            if (!carMove.isEmpty()) applyMoves(in, order, day, labels);
            float[] a2 = new float[n];
            for (int i = 0; i < n; i++) a2[i] = asp[order[i]];
            String[] names = new String[labels.size()], places = new String[labels.size()];
            for (int d = 0; d < names.length; d++) { names[d] = carDayNames.get(d); places[d] = carPlaces.get(d); }
            p = Carousel.story(a2, day, labels.toArray(new String[0]), names, places, prefs.getString("ctitle", ""),
                    prefs.getString("csub", ""), W, H, gap);
            info = note[0];
        } else if (design == Carousel.POLAROID) {
            String[] caps = new String[n];
            boolean dates = pref("cpcap") == 0;
            java.text.SimpleDateFormat inF = new java.text.SimpleDateFormat("yyyy:MM:dd", java.util.Locale.US),
                    outF = new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault());
            for (int i = 0; i < n; i++) {
                String c = carCaptions.get(in.get(i));
                if (c == null && dates) {
                    String k = exifDay(in.get(i));
                    try { c = k == null ? "" : outF.format(inF.parse(k)); } catch (Exception e) { c = ""; }
                }
                caps[i] = c == null ? "" : c;
            }
            int bgm = new int[]{1, 2, 0}[Math.min(2, pref("cpbg"))];
            p = Carousel.polaroid(asp, caps, pref("cptwo") == 1, bgm, W, H);
            info = n + (n == 1 ? " photo" : " photos") + " in frames";
        } else if (design == Carousel.BEFORE) {
            int pairs = Math.min(10, n / 2);
            boolean one = pref("cbaone") == 1;
            p = Carousel.beforeAfter(pairs, one, W, H);
            info = pairs + (pairs == 1 ? " pair" : " pairs") + (one ? " · before and after on one slide" : " · the slider sits on the cut");
            if (n % 2 == 1 || n > 20) info += "\nOnly whole pairs are used (" + (2 * pairs) + " of " + n + " photos).";
        } else {
            carZoomW = ws[0];
            carZoomH = hs[0];
            if (carRegions == null) carRegions = defaultRegions(ws[0], hs[0], W / (float) H);
            float[][] rs = new float[carRegions.size()][];
            for (int i = 0; i < rs.length; i++) rs[i] = carRegions.get(i).clone();
            p = Carousel.zoom(ws[0], hs[0], rs, pref("czshape") == 1, W, H);
            info = "The whole photo, then " + rs.length + (rs.length == 1 ? " close-up" : " close-ups");
            for (int i = 1; i < p.slides; i++)
                if (p.warn[i]) info += "\nClose-up " + i + " is a small part of the photo, so it may look soft.";
        }
        if (p.dropped > 0) info += "\n" + p.dropped + (p.dropped == 1 ? " photo was" : " photos were") + " left out to keep to 20 slides.";
        drawSlides(p, in, order, my, out);
        lastSize = p.slides + " slides  ·  1080 × " + H + "  ·  JPG";
        carPlanLast = p;
        carOrderLast = order;
        carUrisLast = new ArrayList<>(in);
        return info;
    }

    private void drawSlides(Carousel.Plan p, List<Uri> in, int[] order, int my, ArrayList<Out> out) throws Exception {
        int W = p.W, H = p.H, bgc = p.bgMode == 1 ? 0xFFF3EEE4 : p.bgMode == 2 ? 0xFF17181B : bg();
        boolean darkText = lum(bgc) > 140;
        String base = CAR_PREFIX + (storyMode ? "story_" : "") + System.currentTimeMillis();
        HashMap<Integer, Bitmap> cache = new HashMap<>();
        try {
            for (int i = 0; i < p.slides; i++) {
                if (my != job) throw new InterruptedException();
                progress(my, "Making slide " + (i + 1) + " of " + p.slides + "…");
                float x0 = i * (float) W, x1 = x0 + W;
                HashMap<Integer, Bitmap> next = new HashMap<>();
                for (Carousel.Box b : p.boxes) {
                    if (!onSlide(b, x0, x1)) continue;
                    int src = order[b.photo];
                    Bitmap bm = cache.get(src);
                    if (bm == null) bm = decodeFor(in.get(src), b);
                    next.put(src, bm);
                }
                for (Bitmap old : cache.values()) if (!next.containsValue(old)) old.recycle();
                cache = next;
                Bitmap slide = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(slide);
                c.drawColor(bgc);
                if (p.bgMode == 1) paper(c, W, H, i);
                c.translate(-x0, 0);
                drawPlan(c, p, cache, order, x0, x1, darkText);
                watermark(slide);
                Out o = new Out();
                o.mime = "image/jpeg";
                o.name = base + String.format(java.util.Locale.US, "_%02d.jpg", i + 1);
                o.uri = pending(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, o.name, o.mime, Environment.DIRECTORY_PICTURES);
                out.add(o);
                try (OutputStream os = getContentResolver().openOutputStream(o.uri)) {
                    slide.compress(Bitmap.CompressFormat.JPEG, 93, os);
                }
                o.thumb = Bitmap.createScaledBitmap(slide, 540, Math.round(540f * H / W), true);
                slide.recycle();
            }
        } finally {
            for (Bitmap b : cache.values()) b.recycle();
        }
    }

    private static boolean onSlide(Carousel.Box b, float x0, float x1) {
        float pad = b.rot != 0 || b.border ? Math.max(b.w(), b.h() + b.fbb) * 0.15f + b.fb : 0;
        return b.r + pad > x0 && b.l - pad < x1;
    }

    /** Decodes a photo just big enough to fill its box (and at most about 40 megapixels). */
    private Bitmap decodeFor(Uri u, Carousel.Box b) throws Exception {
        int[] d = bounds(u);
        int r = rotation(u);
        int pw = r == 90 || r == 270 ? d[1] : d[0], ph = r == 90 || r == 270 ? d[0] : d[1];
        float fw = b.src == null ? 1 : b.src[2] - b.src[0], fh = b.src == null ? 1 : b.src[3] - b.src[1];
        double need = Math.max(b.w() / (pw * fw), b.h() / (ph * fh));
        int ss = 1;
        while (ss * 2 * need <= 1.0) ss *= 2;
        while ((double) (pw / ss) * (ph / ss) > 40_000_000) ss *= 2;
        return decode(u, ss);
    }

    private void drawPlan(Canvas c, Carousel.Plan p, HashMap<Integer, Bitmap> photos, int[] order, float x0, float x1, boolean darkText) {
        int W = p.W, H = p.H;
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        if (p.film != null) {
            Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
            f.setColor(0xFF16171B);
            c.drawRect(x0 - 2, p.film[0], x1 + 2, p.film[1], f);
            f.setColor(0xFFE8E6E1);
            float step = W * 0.075f, hw = W * 0.036f, hh = H * 0.024f, m = H * 0.035f;
            for (float x = (float) Math.floor(x0 / step) * step; x < x1 + step; x += step) {
                float cx = x + step / 2;
                c.drawRoundRect(new RectF(cx - hw / 2, p.film[0] + m - hh / 2, cx + hw / 2, p.film[0] + m + hh / 2), hh * 0.3f, hh * 0.3f, f);
                c.drawRoundRect(new RectF(cx - hw / 2, p.film[1] - m - hh / 2, cx + hw / 2, p.film[1] - m + hh / 2), hh * 0.3f, hh * 0.3f, f);
            }
        }
        int corner = pref("corner");
        for (Carousel.Box b : p.boxes) {
            if (!onSlide(b, x0, x1)) continue;
            Bitmap bm = photos.get(order[b.photo]);
            if (bm == null) continue;
            RectF d = new RectF(b.l, b.t, b.r, b.b);
            boolean fullBleed = carDesign == Carousel.PANO || (b.w() >= W - 1 && b.h() >= H - 1);
            c.save();
            if (b.clip != null) c.clipRect(b.clip[0], b.clip[1], b.clip[2], b.clip[3]);
            if (b.rot != 0) c.rotate(b.rot, d.centerX(), d.centerY());
            if (b.fb > 0) {
                // Instant-photo frame with a soft shadow.
                Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
                fp.setColor(0xFFFCFBF7);
                fp.setShadowLayer(W * 0.022f, 0, W * 0.009f, 0x66000000);
                c.drawRect(d.left - b.fb, d.top - b.fb, d.right + b.fb, d.bottom + b.fbb, fp);
                fp.clearShadowLayer();
                fp.setStyle(Paint.Style.STROKE);
                fp.setStrokeWidth(2);
                fp.setColor(0x14000000);
                c.drawRect(d, fp);
            } else if (b.border) {
                float bd = 0.035f * Math.min(d.width(), d.height());
                Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
                sp.setColor(Color.WHITE);
                sp.setShadowLayer(bd * 0.9f, 0, bd * 0.3f, 0x59000000);
                c.drawRect(d.left - bd, d.top - bd, d.right + bd, d.bottom + bd, sp);
            } else if (corner > 0 && !fullBleed) {
                float r = (corner == 1 ? 0.03f : 0.08f) * Math.min(d.width(), d.height());
                Path clip = new Path();
                clip.addRoundRect(d, r, r, Path.Direction.CW);
                c.clipPath(clip);
            }
            // The chosen part of the photo (all of it by default), scaled to cover the box, centred.
            float bw = bm.getWidth(), bh = bm.getHeight();
            float sx = 0, sy = 0, sw = bw, sh = bh;
            if (b.src != null) { sx = b.src[0] * bw; sy = b.src[1] * bh; sw = (b.src[2] - b.src[0]) * bw; sh = (b.src[3] - b.src[1]) * bh; }
            float sc = Math.max(d.width() / sw, d.height() / sh), cw = d.width() / sc, ch = d.height() / sc;
            Matrix mx = new Matrix();
            mx.setTranslate(-(sx + (sw - cw) / 2), -(sy + (sh - ch) / 2));
            mx.postScale(sc, sc);
            mx.postTranslate(d.left, d.top);
            c.clipRect(d);
            c.drawBitmap(bm, mx, paint);
            c.restore();
        }
        if (p.scrim && x0 < W) {
            Paint s = new Paint();
            s.setShader(new android.graphics.LinearGradient(0, H * 0.22f, 0, H * 0.72f, new int[]{0, 0x80000000, 0}, null,
                    android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0, 0, W, H, s);
        }
        drawMarks(c, p, x0, x1);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTextAlign(Paint.Align.CENTER);
        for (Carousel.Text tx : p.texts) {
            if (tx.x < x0 - W || tx.x > x1 + W) continue;
            t.setTypeface(tx.hand ? Typeface.create("cursive", Typeface.NORMAL)
                    : Typeface.create(tx.bold ? "sans-serif-black" : "sans-serif-medium", Typeface.NORMAL));
            t.setTextSize(tx.size);
            float w = t.measureText(tx.s), maxW = tx.maxW > 0 ? tx.maxW : W * 0.86f;
            if (w > maxW) t.setTextSize(tx.size * maxW / w);
            if (tx.pill) {
                t.clearShadowLayer();
                float tw = t.measureText(tx.s), ts = t.getTextSize();
                Paint bgp = new Paint(Paint.ANTI_ALIAS_FLAG);
                bgp.setColor(0x99000000);
                RectF r = new RectF(tx.x - tw / 2 - ts * 0.6f, tx.y - ts * 1.05f, tx.x + tw / 2 + ts * 0.6f, tx.y + ts * 0.45f);
                c.drawRoundRect(r, r.height() / 2, r.height() / 2, bgp);
                t.setColor(Color.WHITE);
                t.setLetterSpacing(0.08f);
                c.drawText(tx.s, tx.x, tx.y, t);
                t.setLetterSpacing(0);
                continue;
            }
            if (tx.hand) {
                t.clearShadowLayer();
                t.setColor(0xFF34302A);
                c.save();
                c.rotate(tx.rot, tx.px, tx.py);
                c.drawText(tx.s, tx.x, tx.y, t);
                c.restore();
                continue;
            }
            if (tx.onPhoto) {
                t.setColor(Color.WHITE);
                t.setShadowLayer(W * 0.02f, 0, W * 0.004f, 0x99000000);
            } else {
                t.setColor(darkText ? (tx.bold ? 0xFF1C1E24 : 0xFF5A6070) : (tx.bold ? Color.WHITE : 0xFFC8CDD6));
                t.clearShadowLayer();
            }
            c.drawText(tx.s, tx.x, tx.y, t);
        }
        if (p.dots != null) {
            Paint l = new Paint(Paint.ANTI_ALIAS_FLAG);
            l.setColor(0xFFF2A33A);
            l.setStrokeWidth(W * 0.006f);
            l.setStrokeCap(Paint.Cap.ROUND);
            l.setShadowLayer(W * 0.004f, 0, 0, 0x55000000);
            c.drawLine(p.lineX0, p.lineY, p.lineX1, p.lineY, l);
            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setColor(Color.WHITE);
            ring.setShadowLayer(W * 0.004f, 0, 0, 0x55000000);
            l.setStyle(Paint.Style.FILL);
            l.clearShadowLayer();
            for (float x : p.dots) {
                c.drawCircle(x, p.lineY, W * 0.022f, ring);
                c.drawCircle(x, p.lineY, W * 0.015f, l);
            }
        }
        for (float hx : p.handles) if (hx > x0 - W && hx < x1 + W) drawHandle(c, hx, W, H);
    }

    // ---- Drawing helpers for the 1.8 designs ----
    /** A warm off-white paper with faint grain and fibres (the same for the same slide). */
    private static void paper(Canvas c, int W, int H, int seed) {
        java.util.Random r = new java.util.Random(7919L * (seed + 1));
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < 9000; i++) {
            q.setColor(r.nextBoolean() ? 0x10000000 : 0x1CFFFFFF);
            c.drawCircle(r.nextFloat() * W, r.nextFloat() * H, 0.7f + r.nextFloat() * 1.3f, q);
        }
        q.setStrokeWidth(1.2f);
        for (int i = 0; i < 140; i++) {
            q.setColor(0x0C5A4A30);
            float x = r.nextFloat() * W, y = r.nextFloat() * H, a = r.nextFloat() * 6.28f, len = 8 + r.nextFloat() * 22;
            c.drawLine(x, y, x + (float) Math.cos(a) * len, y + (float) Math.sin(a) * len, q);
        }
    }

    /** A before / after slider handle: a line down the whole slide with a round knob in the middle. */
    private static void drawHandle(Canvas c, float x, int W, int H) {
        Paint l = new Paint(Paint.ANTI_ALIAS_FLAG);
        l.setColor(Color.WHITE);
        l.setStrokeWidth(W * 0.006f);
        l.setShadowLayer(W * 0.006f, 0, 0, 0x66000000);
        c.drawLine(x, 0, x, H, l);
        Paint k = new Paint(Paint.ANTI_ALIAS_FLAG);
        k.setColor(Color.WHITE);
        k.setShadowLayer(W * 0.012f, 0, W * 0.003f, 0x73000000);
        float r = W * 0.05f, cy = H / 2f;
        c.drawCircle(x, cy, r, k);
        Paint a = new Paint(Paint.ANTI_ALIAS_FLAG);
        a.setColor(0xFF30343F);
        float s = r * 0.34f, g = r * 0.16f;
        Path left = new Path(), right = new Path();
        left.moveTo(x - g, cy - s);
        left.lineTo(x - g - s, cy);
        left.lineTo(x - g, cy + s);
        left.close();
        right.moveTo(x + g, cy - s);
        right.lineTo(x + g + s, cy);
        right.lineTo(x + g, cy + s);
        right.close();
        c.drawPath(left, a);
        c.drawPath(right, a);
    }

    /** Zoom-in: numbered boxes or circles on the whole photo. */
    private static void drawMarks(Canvas c, Carousel.Plan p, float x0, float x1) {
        int W = p.W;
        for (float[] m : p.marks) {
            if (m[2] < x0 || m[0] > x1) continue;
            RectF r = new RectF(m[0], m[1], m[2], m[3]);
            Paint l = new Paint(Paint.ANTI_ALIAS_FLAG);
            l.setStyle(Paint.Style.STROKE);
            l.setStrokeWidth(W * 0.007f);
            l.setColor(Color.WHITE);
            l.setShadowLayer(W * 0.008f, 0, 0, 0x8C000000);
            if (p.circles) c.drawOval(r, l); else c.drawRoundRect(r, W * 0.015f, W * 0.015f, l);
            Paint b = new Paint(Paint.ANTI_ALIAS_FLAG);
            b.setColor(ORANGE);
            b.setShadowLayer(W * 0.006f, 0, 0, 0x66000000);
            float bx = p.circles ? r.left + r.width() * 0.15f : r.left, by = p.circles ? r.top + r.height() * 0.15f : r.top;
            c.drawCircle(bx, by, W * 0.035f, b);
            Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
            t.setColor(Color.WHITE);
            t.setTextAlign(Paint.Align.CENTER);
            t.setTypeface(Typeface.create("sans-serif-black", Typeface.NORMAL));
            t.setTextSize(W * 0.042f);
            c.drawText(String.valueOf((int) m[4]), bx, by + W * 0.015f, t);
        }
    }

    /** Two marks to start with, the slide's shape, about a third of the photo wide. */
    private static ArrayList<float[]> defaultRegions(int pw, int ph, float slideAspect) {
        ArrayList<float[]> r = new ArrayList<>();
        float[][] centres = {{0.3f, 0.36f}, {0.68f, 0.62f}};
        for (float[] cxy : centres) {
            float w = 0.3f, h = 0.3f * pw / slideAspect / ph;
            r.add(Carousel.fitRegion(new float[]{cxy[0] - w / 2, cxy[1] - h / 2, cxy[0] + w / 2, cxy[1] + h / 2}, pw, ph, slideAspect));
        }
        return r;
    }

    // ---- Taps on the preview ----
    private Carousel.Box boxAt(Carousel.Plan p, float x, float y) {
        Carousel.Box hit = null;
        for (Carousel.Box b : p.boxes)
            if (x >= b.l - b.fb && x <= b.r + b.fb && y >= b.t - b.fb && y <= b.b + Math.max(b.fb, b.fbb)) hit = b;
        return hit;
    }

    private Uri uriOf(Carousel.Box b) {
        int[] o = carOrderLast;
        List<Uri> u = carUrisLast;
        return o == null || u == null || b.photo >= o.length ? null : u.get(o[b.photo]);
    }

    private boolean carTap(int page, float fx, float fy, boolean longPress) {
        Carousel.Plan p = carPlanLast;
        if (p == null || resBusy || results.isEmpty()) return false;
        float x = (page + fx) * p.W, y = fy * p.H;
        if (carDesign == Carousel.STORY) {
            if (!longPress && p.daySlide != null && page < p.daySlide.length && p.daySlide[page] >= 0 && fy < 0.25f) {
                askDay(p.daySlide[page]);
                return true;
            }
            if (longPress && page > 0) {
                Carousel.Box b = boxAt(p, x, y);
                Uri u = b == null || b.photo == 0 ? null : uriOf(b);
                if (u != null) askMove(u);
            }
            return false;
        }
        if (carDesign == Carousel.POLAROID && !longPress) {
            Carousel.Box b = boxAt(p, x, y);
            Uri u = b == null ? null : uriOf(b);
            if (u != null) { askCaption(u); return true; }
        }
        return false;
    }

    private EditText input(String value, String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setText(value == null ? "" : value);
        e.setHint(hint);
        return e;
    }

    private void pickDay() {
        Carousel.Plan p = carPlanLast;
        if (p == null || p.dots == null || p.dots.length == 0) return;
        String[] items = new String[p.dots.length];
        for (int d = 0; d < items.length; d++) items[d] = carDayNames.containsKey(d) ? carDayNames.get(d) : "Day " + (d + 1);
        new AlertDialog.Builder(this).setTitle("Rename a day").setItems(items, (x, w) -> askDay(w)).show();
    }

    private void askDay(int d) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        EditText name = input(carDayNames.get(d), "Day " + (d + 1) + "  (e.g. Day " + (d + 1) + " · Manali)"),
                place = input(carPlaces.get(d), "Place (optional), shown under the date");
        f.addView(name);
        f.addView(place);
        new AlertDialog.Builder(this).setTitle("Day " + (d + 1)).setView(f).setNegativeButton("Cancel", null)
                .setPositiveButton("Apply", (x, w) -> {
                    String n = name.getText().toString().trim(), pl = place.getText().toString().trim();
                    if (n.isEmpty()) carDayNames.remove(d); else carDayNames.put(d, n);
                    if (pl.isEmpty()) carPlaces.remove(d); else carPlaces.put(d, pl);
                    carRerun();
                }).show();
    }

    private void askMove(Uri u) {
        new AlertDialog.Builder(this).setTitle("Move this photo")
                .setItems(new String[]{"To the day before", "To the day after"}, (x, w) -> {
                    carMove.merge(u, w == 0 ? -1 : 1, Integer::sum);
                    carRerun();
                }).setNegativeButton("Cancel", null).show();
    }

    private void captionsOnPage(int page) {
        Carousel.Plan p = carPlanLast;
        if (p == null) return;
        ArrayList<Uri> on = new ArrayList<>();
        for (Carousel.Box b : p.boxes) {
            float cx = (b.l + b.r) / 2;
            if (cx >= page * p.W && cx < (page + 1) * p.W) { Uri u = uriOf(b); if (u != null) on.add(u); }
        }
        if (on.size() == 1) askCaption(on.get(0));
        else if (on.size() > 1)
            new AlertDialog.Builder(this).setTitle("Which photo?").setItems(new String[]{"First photo", "Second photo"},
                    (x, w) -> askCaption(on.get(Math.min(w, on.size() - 1)))).show();
    }

    private void askCaption(Uri u) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        EditText e = input(carCaptions.get(u), "Caption (leave empty for none)");
        f.addView(e);
        AlertDialog dl = new AlertDialog.Builder(this).setTitle("Caption").setView(f).setNegativeButton("Cancel", null)
                .setNeutralButton("Date taken", (x, w) -> { carCaptions.remove(u); carRerun(); })
                .setPositiveButton("Apply", (x, w) -> { carCaptions.put(u, e.getText().toString().trim()); carRerun(); }).create();
        dl.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dl.show();
        e.requestFocus();
    }

    /** Travel story: photos the user moved to the day before or after; then empty days are taken out. */
    private void applyMoves(List<Uri> in, int[] order, int[] day, ArrayList<String> labels) {
        int n = in.size(), days = 0;
        for (int j = 1; j < n; j++) days = Math.max(days, day[j] + 1);
        for (int j = 1; j < n; j++) {
            Integer sh = carMove.get(in.get(order[j]));
            if (sh != null) day[j] = Math.max(0, Math.min(days - 1, day[j] + sh));
        }
        Integer[] idx = new Integer[n - 1];
        for (int j = 1; j < n; j++) idx[j - 1] = j;
        Arrays.sort(idx, (a, b) -> Integer.compare(day[a], day[b]));
        int[] o2 = order.clone(), d2 = day.clone();
        for (int j = 1; j < n; j++) { order[j] = o2[idx[j - 1]]; day[j] = d2[idx[j - 1]]; }
        boolean[] used = new boolean[days];
        for (int j = 1; j < n; j++) used[day[j]] = true;
        int[] map = new int[days];
        ArrayList<String> kept = new ArrayList<>();
        for (int d = 0, k = 0; d < days; d++) if (used[d]) { map[d] = k++; kept.add(d < labels.size() ? labels.get(d) : ""); }
        for (int j = 1; j < n; j++) day[j] = map[day[j]];
        labels.clear();
        labels.addAll(kept);
    }

    // ---- Zoom-in: placing the marks ----
    private void zoomRegions() {
        page("Place the marks", true, null, false);
        TextView hint = text("Drag a mark to move it, or its corner knob to resize it. Each mark becomes a close-up slide, "
                + "in its number's order.", 13, SUB, false);
        hint.setPadding(dp(4), 0, 0, dp(10));
        content.addView(hint);
        FrameLayout area = new FrameLayout(this);
        content.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView wait = loading(area);
        ArrayList<float[]> regs = new ArrayList<>();
        for (float[] r : carRegions) regs.add(r.clone());
        float sa = 1080f / slideH();
        int pw = carZoomW, ph = carZoomH;
        RegionView[] rv = new RegionView[1];
        LinearLayout row = new LinearLayout(this);
        addAction(row, smallPill("Add mark", v -> {
            if (rv[0] == null) return;
            if (regs.size() >= 3) { toast("Up to 3 marks"); return; }
            float w = 0.26f, h = 0.26f * pw / sa / ph;
            regs.add(Carousel.fitRegion(new float[]{0.5f - w / 2, 0.5f - h / 2, 0.5f + w / 2, 0.5f + h / 2}, pw, ph, sa));
            rv[0].sel = regs.size() - 1;
            rv[0].invalidate();
        }), false);
        addAction(row, smallPill("Remove mark", v -> {
            if (rv[0] == null) return;
            if (regs.size() <= 1) { toast("Keep at least one mark"); return; }
            regs.remove(Math.min(rv[0].sel, regs.size() - 1));
            rv[0].sel = 0;
            rv[0].invalidate();
        }), true);
        bottom.addView(row);
        TextView apply = pill("Apply", ORANGE, v -> {
            if (rv[0] == null) return;
            carRegions = new ArrayList<>(regs);
            carPage = 0;
            pop();
            carRerun();
        });
        bottom.addView(apply, fullWidth(10));
        Uri u = carUrisLast.get(0);
        async(() -> preview(u), bmp -> {
            area.removeView(wait);
            rv[0] = new RegionView(this, bmp, pw, ph, regs, sa, pref("czshape") == 1, ORANGE);
            area.addView(rv[0], new FrameLayout.LayoutParams(-1, -1));
        }, t -> wait.setText("Could not open the photo"));
    }

    // ===================== Profile grid =====================
    private final Runnable gridPlanScreen = this::gridPlanPage;
    private int gridCrop;

    /** A small drawing of each grid option. */
    private View gridIcon(boolean split) {
        return new View(this) {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                float g = 3, h = getHeight(), tw = Math.min((getWidth() - 2 * g) / 3f, (h - g) / 2f * 3 / 4f), th = tw * 4 / 3f;
                float x0 = (getWidth() - 3 * tw - 2 * g) / 2, y0 = (h - 2 * th - g) / 2;
                int[] cols = {0xFF4F8FE8, 0xFF3FB59F, 0xFFE7A341, 0xFFD9578C, 0xFF9B6BEA, 0xFFE5554F};
                for (int r = 0; r < 2; r++)
                    for (int k = 0; k < 3; k++) {
                        float x = x0 + k * (tw + g), y = y0 + r * (th + g);
                        if (split) {
                            p.setColor(0xFF7FB2F0);
                            c.drawRect(x, y, x + tw, y + th, p);
                        } else {
                            p.setColor(cols[(r * 3 + k) % cols.length]);
                            c.drawRect(x, y, x + tw, y + th, p);
                        }
                    }
                if (split) {
                    // One picture across all tiles: a hill and a sun, cut by the gaps.
                    c.save();
                    Path clip = new Path();
                    for (int r = 0; r < 2; r++)
                        for (int k = 0; k < 3; k++) {
                            float x = x0 + k * (tw + g), y = y0 + r * (th + g);
                            clip.addRect(x, y, x + tw, y + th, Path.Direction.CW);
                        }
                    c.clipPath(clip);
                    p.setColor(0xFF3A6EA8);
                    c.drawOval(x0 - tw, y0 + th * 1.1f, x0 + 4 * tw, y0 + th * 3.2f, p);
                    p.setColor(0xFFFFD36B);
                    c.drawCircle(x0 + tw * 2.3f, y0 + th * 0.6f, th * 0.35f, p);
                    c.restore();
                }
            }
        };
    }

    private void gridTool() {
        page(TITLES[GRIDPLAN], true, null);
        LinearLayout hero = card();
        hero.addView(header(ICONS[GRIDPLAN], COLORS[GRIDPLAN], "How it works", HOW[GRIDPLAN]));
        content.addView(hero, fullWidth(4));
        content.addView(section("WHAT TO MAKE"));
        String[] names = {"Plan my grid", "Split into grid"},
                descs = {"See your next 3–9 posts on your profile, reorder them, then export", "One big photo across 3, 6 or 9 posts"};
        LinearLayout[] cards = new LinearLayout[2];
        LinearLayout opts = card();
        opts.setPadding(dp(18), dp(4), dp(18), dp(18));
        TextView[] btn = new TextView[1];
        Runnable refresh = () -> {
            int sel = Math.min(1, pref("gpm"));
            for (int i = 0; i < 2; i++) {
                GradientDrawable g = round(CARD, 18);
                if (i == sel) g.setStroke(dp(2), MAGENTA);
                cards[i].setBackground(pressable(g));
            }
            opts.removeAllViews();
            String hint;
            if (sel == 1) {
                opts.addView(seg("Posts", "gsn", "3 · 1 row", "6 · 2 rows", "9 · 3 rows"));
                hint = "Each post is 1080 × 1440 (3:4), the shape the profile grid shows, with room for the thin gaps "
                        + "between tiles. Post them in order, starting with Post 1 (bottom right).";
            } else {
                hint = "Pick your next posts in the order you will post them. The newest shows at the top left, as on your "
                        + "profile. Export saves each as a 1080 × 1440 post, numbered in posting order.";
            }
            TextView h = text(hint, 13, SUB, false);
            h.setPadding(0, dp(12), 0, 0);
            opts.addView(h);
            if (btn[0] != null) btn[0].setText(sel == 1 ? "Choose photo" : "Choose photos");
        };
        LinearLayout row = new LinearLayout(this);
        for (int i = 0; i < 2; i++) {
            int idx = i;
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setPadding(dp(12), dp(12), dp(12), dp(12));
            c.addView(gridIcon(i == 1), new LinearLayout.LayoutParams(-1, dp(64)));
            TextView t = text(names[i], 14, TEXT, true);
            t.setPadding(0, dp(10), 0, 0);
            c.addView(t);
            TextView d = text(descs[i], 12, SUB, false);
            d.setPadding(0, dp(2), 0, 0);
            c.addView(d);
            c.setContentDescription(names[i]);
            c.setOnClickListener(v -> { prefs.edit().putInt("gpm", idx).apply(); refresh.run(); });
            cards[i] = c;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i == 1) lp.leftMargin = dp(10);
            row.addView(c, lp);
        }
        content.addView(row, fullWidth(8));
        content.addView(opts, fullWidth(12));
        btn[0] = pill("Choose photos", MAGENTA, v -> pick(GRIDPLAN, max(GRIDPLAN)));
        bottom.addView(btn[0]);
        refresh.run();
    }

    /** Picked in posting order; the grid shows the newest (posted last) at the top left. */
    private void openGridPlan(List<Uri> uris) {
        orderMode = GRIDPLAN;
        ArrayList<Uri> l = new ArrayList<>(new java.util.LinkedHashSet<>(uris));
        java.util.Collections.reverse(l);
        orderUris = l;
        for (Bitmap b : thumbs.values()) if (b != null) b.recycle();
        thumbs.clear();
        go(gridPlanScreen);
    }

    private void gridPlanPage() {
        page("Plan my grid", true, null);
        TextView title = text("", 16, TEXT, true);
        Runnable count = () -> title.setText(orderUris.size() + " of up to 9 posts");
        count.run();
        content.addView(title, fullWidth(4));
        content.addView(text("Newest at the top left, as on your profile. Long-press and drag to reorder; tap × to take one out.",
                14, SUB, false), fullWidth(4));
        GridPlanView gv = new GridPlanView(this, orderUris, thumbs, MAGENTA);
        gv.crop = gridCrop;
        TextView ch = text("", 13, SUB, false);
        Runnable cropHint = () -> ch.setText(gridCrop == 0 ? "3:4 posts show whole in the grid"
                : "The grid shows only the middle 3:4 of a " + (gridCrop == 1 ? "4:5" : "1:1") + " post; its sides are cut off");
        cropHint.run();
        int[] cm = {gridCrop};
        content.addView(chips(null, new String[]{"3:4 post", "4:5 post", "1:1 post"}, cm, i -> {
            gridCrop = i;
            gv.crop = i;
            gv.invalidate();
            cropHint.run();
        }));
        content.addView(ch, fullWidth(6));
        gv.changed = count;
        content.addView(gv, fullWidth(12));
        LinearLayout a = new LinearLayout(this);
        addAction(a, pill("Add more", CARD2, v -> {
            int left = 9 - orderUris.size();
            if (left <= 0) toast("A grid plan holds up to 9 posts");
            else pick(ADD_MORE + GRIDPLAN, left);
        }), false);
        addAction(a, pill("Export", MAGENTA, v -> {
            if (orderUris.size() < 3) { toast("Add at least 3 photos"); return; }
            process(GRIDPLAN, new ArrayList<>(orderUris), true);
        }), true);
        bottom.addView(a);
        ArrayList<Uri> need = new ArrayList<>();
        for (Uri u : orderUris) if (!thumbs.containsKey(u)) need.add(u);
        if (!need.isEmpty()) {
            int tok = pageToken;
            new Thread(() -> {
                for (Uri u : need) {
                    Bitmap b;
                    try { b = small(u, dp(150)); } catch (Throwable t) { b = null; }
                    Bitmap fb = b;
                    runOnUiThread(() -> {
                        thumbs.put(u, fb);
                        if (tok == pageToken) gv.invalidate();
                    });
                }
            }).start();
        }
    }

    /** Draws all of bm scaled to cover d, centred (canvas already placed). */
    private static void cover(Canvas c, Bitmap bm, RectF d) {
        float bw = bm.getWidth(), bh = bm.getHeight(), sc = Math.max(d.width() / bw, d.height() / bh);
        Matrix m = new Matrix();
        m.setScale(sc, sc);
        m.postTranslate(d.left + (d.width() - bw * sc) / 2, d.top + (d.height() - bh * sc) / 2);
        c.save();
        c.clipRect(d);
        c.drawBitmap(bm, m, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        c.restore();
    }

    /** Plan: each photo as a 1080 × 1440 post. Split: one photo cut into 3, 6 or 9 posts. Named in posting order. */
    private String gridOut(List<Uri> in, int my, ArrayList<Out> out) throws Exception {
        boolean split = pref("gpm") == 1;
        String base = GRID_PREFIX + System.currentTimeMillis();
        int W = 1080, H = 1440, n;
        String info;
        if (!split) {
            n = in.size();
            for (int p = 1; p <= n; p++) {
                if (my != job) throw new InterruptedException();
                progress(my, "Making post " + p + " of " + n + "…");
                int g = n - p; // grid order: 0 = top left = posted last
                Bitmap bm = decodeFor(in.get(g), new Carousel.Box(0, 0, W, H));
                Bitmap post = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                cover(new Canvas(post), bm, new RectF(0, 0, W, H));
                bm.recycle();
                emitPost(post, base, p, g, out);
            }
            info = n + " posts, numbered in posting order: Post 1 goes up first. The last one you post shows at the top left.";
        } else {
            int rows = Math.min(2, pref("gsn")) + 1;
            n = rows * 3;
            ArrayList<int[]> tiles = new ArrayList<>();
            int[] cv = Carousel.gridSplit(rows, tiles);
            progress(my, "Reading the photo…");
            Bitmap bm = decodeFor(in.get(0), new Carousel.Box(0, 0, cv[0], cv[1]));
            float sc = Math.max(cv[0] / (float) bm.getWidth(), cv[1] / (float) bm.getHeight());
            float ox = (cv[0] - bm.getWidth() * sc) / 2, oy = (cv[1] - bm.getHeight() * sc) / 2;
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            try {
                for (int p = 1; p <= n; p++) {
                    if (my != job) throw new InterruptedException();
                    progress(my, "Making post " + p + " of " + n + "…");
                    int g = n - p;
                    int[] t = tiles.get(g);
                    Bitmap post = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(post);
                    Matrix m = new Matrix();
                    m.setScale(sc, sc);
                    m.postTranslate(ox - t[0], oy - t[1]);
                    c.drawBitmap(bm, m, paint);
                    emitPost(post, base, p, g, out);
                }
            } finally {
                bm.recycle();
            }
            info = "Split into " + n + " posts (" + rows + (rows == 1 ? " row" : " rows") + " of 3). Post them in order, "
                    + "starting with Post 1 at the bottom right, so the picture comes together in your grid.";
        }
        lastSize = n + " posts  ·  1080 × 1440  ·  JPG";
        return info;
    }

    private void emitPost(Bitmap post, String base, int p, int g, ArrayList<Out> out) throws Exception {
        watermark(post);
        Out o = new Out();
        o.mime = "image/jpeg";
        o.name = base + String.format(java.util.Locale.US, "_post%02d.jpg", p);
        o.uri = pending(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, o.name, o.mime, Environment.DIRECTORY_PICTURES);
        out.add(o);
        try (OutputStream os = getContentResolver().openOutputStream(o.uri)) {
            post.compress(Bitmap.CompressFormat.JPEG, 93, os);
        }
        o.thumb = Bitmap.createScaledBitmap(post, 360, 480, true);
        o.gridPos = g;
        o.post = p;
        post.recycle();
    }

    private void renderGrid() {
        content.removeAllViews();
        bottom.removeAllViews();
        boolean done = !resBusy && !results.isEmpty();
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        if (resBusy) {
            ProgressBar spinner = new ProgressBar(this);
            spinner.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
            statusRow.addView(spinner, new LinearLayout.LayoutParams(dp(26), dp(26)));
        }
        TextView st = text(resMsg, 16, TEXT, true);
        st.setPadding(resBusy ? dp(12) : 0, 0, 0, 0);
        statusRow.addView(st, new LinearLayout.LayoutParams(0, -2, 1f));
        content.addView(statusRow, fullWidth(8));
        if (!done) return;
        String info = resInfo + (saved ? "" : "\nNot saved yet. Save keeps them, Discard removes them.");
        TextView i = text(info, 14, SUB, false);
        i.setLineSpacing(dp(3), 1f);
        content.addView(i, fullWidth(6));
        int n = results.size();
        Out[] at = new Out[n];
        for (Out o : results) if (o.gridPos >= 0 && o.gridPos < n) at[o.gridPos] = o;
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int r = 0; r * 3 < n; r++) {
            LinearLayout row = new LinearLayout(this);
            for (int k = 0; k < 3; k++) {
                int g = r * 3 + k;
                FrameLayout cell = new FrameLayout(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (k > 0) lp.leftMargin = dp(2);
                if (g < n && at[g] != null) {
                    Out o = at[g];
                    ImageView iv = new ImageView(this);
                    iv.setAdjustViewBounds(true);
                    iv.setScaleType(ImageView.ScaleType.FIT_XY);
                    iv.setImageBitmap(o.thumb);
                    cell.addView(iv, new FrameLayout.LayoutParams(-1, -2));
                    TextView badge = text("Post " + o.post, 11, Color.WHITE, true);
                    badge.setPadding(dp(7), dp(2), dp(7), dp(2));
                    badge.setBackground(round(0xB3121212, 10));
                    FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
                    bl.setMargins(dp(5), 0, 0, dp(5));
                    cell.addView(badge, bl);
                    int idx = results.indexOf(o);
                    cell.setOnClickListener(v -> open(idx));
                }
                row.addView(cell, lp);
            }
            grid.addView(row, fullWidth(r == 0 ? 0 : 2));
        }
        content.addView(grid, fullWidth(14));
        TextView hint = text("As it will look on your profile once all are posted. Tap a post to open it.", 13, SUB, false);
        hint.setGravity(Gravity.CENTER);
        content.addView(hint, fullWidth(10));
        LinearLayout a = new LinearLayout(this);
        if (!saved) {
            addAction(a, pill("Discard", CARD2, v -> discard()), false);
            addAction(a, pill("Share", CARD2, v -> share()), true);
            addAction(a, pill("Save", ACCENT, v -> save()), true);
        } else {
            addAction(a, pill("Done", CARD2, v -> back()), false);
            addAction(a, pill("Share", ACCENT, v -> share()), true);
        }
        bottom.addView(a);
    }

    /** Grid posts go up one at a time (a multi-photo share would make them one carousel). */
    private void shareGrid(ArrayList<Uri> us) {
        int n = us.size();
        String[] items = new String[n + 1];
        for (int p = 1; p <= n; p++) items[p - 1] = "Post " + p + (p == 1 ? "  (post this first)" : p == n ? "  (last, shows top left)" : "");
        items[n] = "All " + n + " at once, in posting order (to other apps)";
        new AlertDialog.Builder(this).setTitle("Share one post at a time").setItems(items, (d, w) -> {
            if (w < n) shareSlides(new ArrayList<>(java.util.Collections.singletonList(us.get(w))));
            else shareUris(us, "image/*");
        }).show();
    }

    // ---- Travel story days ----
    /**
     * Puts the photos (after the cover) into days by the date they were taken, keeping the picked order
     * within a day. Photos without a date join the day of the photo before them. Without any dates, the
     * photos are split evenly. Returns the new order (position → picked index) and fills day and labels.
     */
    private int[] storyOrder(List<Uri> in, int[] day, ArrayList<String> labels, String[] note) {
        int n = in.size();
        String[] key = new String[n];
        int dated = 0;
        for (int i = 1; i < n; i++) { key[i] = exifDay(in.get(i)); if (key[i] != null) dated++; }
        int[] order = new int[n];
        for (int i = 0; i < n; i++) order[i] = i;
        if (dated == 0) {
            int r = n - 1, days = Math.max(1, Math.min(r, Math.round(r / 4f)));
            for (int j = 1; j < n; j++) day[j] = (int) ((long) (j - 1) * days / r);
            for (int d = 0; d < days; d++) labels.add("");
            note[0] = "No dates in the photos, so they were split evenly into " + days + (days == 1 ? " day" : " days");
            return order;
        }
        String last = null;
        for (int j = 1; j < n; j++) { if (key[j] == null) key[j] = last; else last = key[j]; }
        String firstKey = null;
        for (int j = 1; j < n && firstKey == null; j++) firstKey = key[j];
        for (int j = 1; j < n; j++) if (key[j] == null) key[j] = firstKey;
        java.util.TreeSet<String> keys = new java.util.TreeSet<>();
        for (int j = 1; j < n; j++) keys.add(key[j]);
        ArrayList<String> sorted = new ArrayList<>(keys);
        Integer[] idx = new Integer[n - 1];
        for (int j = 1; j < n; j++) idx[j - 1] = j;
        Arrays.sort(idx, (a, b) -> key[a].compareTo(key[b])); // stable: picked order within a day
        for (int j = 1; j < n; j++) { order[j] = idx[j - 1]; day[j] = sorted.indexOf(key[idx[j - 1]]); }
        boolean oneYear = sorted.get(0).substring(0, 4).equals(sorted.get(sorted.size() - 1).substring(0, 4));
        java.text.SimpleDateFormat inF = new java.text.SimpleDateFormat("yyyy:MM:dd", java.util.Locale.US),
                outF = new java.text.SimpleDateFormat(oneYear ? "EEE, d MMM" : "EEE, d MMM yyyy", java.util.Locale.getDefault());
        for (String k : sorted) {
            try { labels.add(outF.format(inF.parse(k))); } catch (Exception e) { labels.add(""); }
        }
        note[0] = sorted.size() + (sorted.size() == 1 ? " day" : " days") + " from the photo dates";
        return order;
    }

    /** The day a photo was taken, as yyyy:MM:dd from its EXIF data, or null. */
    private String exifDay(Uri u) {
        try (InputStream is = getContentResolver().openInputStream(u)) {
            ExifInterface e = new ExifInterface(is);
            String s = e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL);
            if (s == null) s = e.getAttribute(ExifInterface.TAG_DATETIME);
            if (s == null || s.length() < 10 || s.startsWith("0000") || !s.substring(0, 10).matches("\\d{4}:\\d{2}:\\d{2}")) return null;
            return s.substring(0, 10);
        } catch (Throwable t) {
            return null;
        }
    }

    /** All slides of a saved carousel, in order, from the name of its first slide. */
    private ArrayList<Uri> slidesOf(String firstName) {
        ArrayList<Uri> r = new ArrayList<>();
        String prefix = firstName.substring(0, firstName.length() - "01.jpg".length());
        try (Cursor c = getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.OWNER_PACKAGE_NAME + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?",
                new String[]{getPackageName(), prefix + "%"}, MediaStore.MediaColumns.DISPLAY_NAME + " ASC")) {
            while (c != null && c.moveToNext()) r.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)));
        } catch (Exception ignored) { }
        return r;
    }

    /** The first file of a saved set (a carousel's first slide, or a grid's Post 1), shown once in Recent. */
    private static boolean isCarouselCover(String name) {
        return name != null && ((name.startsWith(CAR_PREFIX) || name.startsWith(STATUS_PREFIX)) && name.endsWith("_01.jpg")
                || name.startsWith(GRID_PREFIX) && name.endsWith("_post01.jpg"));
    }

    private static boolean isCarouselSlide(String name) {
        return name != null && (name.startsWith(CAR_PREFIX) || name.startsWith(GRID_PREFIX) || name.startsWith(STATUS_PREFIX));
    }

    private static String setTag(String name) {
        return name.startsWith(GRID_PREFIX) ? "Grid" : name.startsWith(STATUS_PREFIX) ? "Status"
                : name.startsWith(CAR_PREFIX + "story") ? "Story" : "Carousel";
    }

    // ===================== PDF tools =====================
    private static final String FB_NOTE = "Some pages couldn't be copied as they are, so they were made into pictures (their text can't be selected).";
    /** PDFs shared to LongSplit, waiting on a tool's page. */
    private ArrayList<Uri> pdfShared;
    private final Runnable pdfListScreen = this::pdfList, pagesScreen = this::pagesPage, scanReviewScreen = this::scanReview,
            scanFixScreen = this::scanFix;
    private final HashMap<Uri, String> pdfLabels = new HashMap<>();
    private int pagesMode;
    private Uri pagesUri;
    private final ArrayList<int[]> pageItems = new ArrayList<>();
    private final HashMap<Integer, Bitmap> pageThumbs = new HashMap<>();
    private volatile int pagesTotal;
    private volatile String pagesName = "";
    /** What the page screens hand to the job: {page index, quarter turns} in order, and the split choices. */
    private volatile ArrayList<int[]> jobPages;
    private volatile int jobSplitMode, jobSplitN = 2;

    private void pdfChooser(List<Uri> uris) {
        int n = uris.size();
        ArrayList<Integer> modes = new ArrayList<>();
        if (n >= 2) modes.add(MERGE);
        for (int m : new int[]{PSPLIT, ARRANGE, COMPRESS, TOIMG, NUMBERS}) modes.add(m);
        String[] labels = new String[modes.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = TITLES[modes.get(i)] + (n >= 2 && modes.get(i) != MERGE ? " (first PDF)" : "");
        new AlertDialog.Builder(this).setTitle(n == 1 ? "1 PDF" : n + " PDFs").setItems(labels, (d, w) -> {
            int m = modes.get(w);
            pdfShared = m == MERGE ? new ArrayList<>(uris) : new ArrayList<>(java.util.Collections.singletonList(uris.get(0)));
            go(() -> tool(m));
        }).show();
    }

    private void pickPdf(int code, boolean multiple) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(PDF_MIME)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
        try { startActivityForResult(i, code); } catch (Exception e) { toast("No app found to pick PDFs"); }
    }

    private EditText fieldEdit(View box) { return (EditText) ((LinearLayout) box).getChildAt(1); }

    private void pdfTool(int m) {
        page(TITLES[m], true, null);
        LinearLayout hero = card();
        hero.addView(header(ICONS[m], COLORS[m], "How it works", HOW[m]));
        content.addView(hero, fullWidth(4));
        LinearLayout o = card();
        o.setPadding(dp(18), dp(4), dp(18), dp(18));
        String hint = null;
        if (m == SCAN) {
            o.addView(seg("Filter", "scl", SCAN_FILTERS));
            hint = "B&W suits printed text and makes the smallest files. Grey keeps pencil and stamps; Colour keeps "
                    + "colour, with the paper made white. Original keeps the photo as it is, only cropped and straightened. "
                    + "You can change the filter later for all pages or for one page. "
                    + "Uses your phone's own camera app; LongSplit itself never asks for the camera.";
        } else if (m == COMPRESS) {
            o.addView(seg("Make it", "cmp", "Small", "Medium", "Under a size"));
            View mb = field("Largest size in MB (for Under a size)", "cmpmb", "e.g. 2");
            fieldEdit(mb).setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            if (prefs.getString("cmpmb", "").isEmpty()) fieldEdit(mb).setText("2");
            o.addView(mb);
            hint = "The pages are made into pictures to shrink the file, so text can no longer be selected or searched.";
        } else if (m == TOIMG) {
            o.addView(seg("Pages", "tipg", "All pages", "Choose pages"));
            o.addView(seg("Format", "tifmt", "JPG", "PNG"));
            o.addView(seg("Sharpness", "tidpi", "150 dpi", "300 dpi"));
            hint = "Saved to Pictures/LongSplit, in a folder named after the PDF.";
        } else if (m == NUMBERS) {
            o.addView(seg("Page numbers", "pnon", "On", "Off"));
            o.addView(seg("Format", "pnfmt", "1", "1 / 10", "Page 1 of 10"));
            o.addView(seg("Position", "pnpos", "Bottom centre", "Bottom right", "Top right"));
            o.addView(seg("Size", "pnsz", "Small", "Medium", "Large"));
            View st = field("Start at", "pnstart", "1");
            fieldEdit(st).setInputType(InputType.TYPE_CLASS_NUMBER);
            o.addView(st);
            o.addView(field("Stamp (optional)", "pnstamp", "e.g. CONFIDENTIAL or your name"));
            o.addView(seg("Stamp style", "pnsty", "Faint diagonal", "Line at the top"));
            hint = "The pages are kept as they are, so text stays selectable. The stamp uses Latin letters, numbers and common signs.";
        } else {
            hint = m == MERGE ? "Pick 2 or more PDFs (you can add more on the next screen)."
                    : "Pages are copied as they are, so text stays selectable and nothing loses quality.";
        }
        if (hint != null) {
            TextView h = text(hint, 13, SUB, false);
            h.setPadding(0, dp(12), 0, 0);
            o.addView(h);
        }
        content.addView(o, fullWidth(12));
        String btn = BUTTONS[m];
        if (pdfShared != null && m != SCAN)
            btn = "Continue with " + (pdfShared.size() == 1 ? PdfTools.displayName(this, pdfShared.get(0)) : pdfShared.size() + " PDFs");
        TextView b = pill(btn, COLORS[m], v -> {
            if (m == SCAN) startScan();
            else if (pdfShared != null) startPdf(m, pdfShared);
            else pickPdf(m, m == MERGE);
        });
        b.setSingleLine(true);
        b.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        bottom.addView(b);
    }

    private void startPdf(int m, List<Uri> uris) {
        pdfShared = null;
        if (uris.isEmpty()) return;
        if (m == MERGE) { openPdfList(uris); return; }
        Uri u = uris.get(0);
        if (m == PSPLIT || m == ARRANGE || (m == TOIMG && pref("tipg") == 1)) { openPages(m, u); return; }
        ArrayList<Uri> one = new ArrayList<>(java.util.Collections.singletonList(u));
        if (m == COMPRESS) {
            new AlertDialog.Builder(this).setTitle("Compress this PDF?")
                    .setMessage("Its pages are made into pictures to make it smaller, so text in the new file can't be selected or searched. "
                            + "The original file is not changed.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Compress", (d, w) -> process(m, one, true)).show();
            return;
        }
        process(m, one, true);
    }

    // ---- Merge: the list of PDFs ----
    private void openPdfList(List<Uri> uris) {
        orderMode = MERGE;
        orderUris = new ArrayList<>(new java.util.LinkedHashSet<>(uris));
        for (Bitmap b : thumbs.values()) if (b != null) b.recycle();
        thumbs.clear();
        pdfLabels.clear();
        go(pdfListScreen);
    }

    private void pdfList() {
        page("Merge PDFs", true, null);
        TextView title = text("", 16, TEXT, true);
        Runnable count = () -> title.setText(orderUris.size() + (orderUris.size() == 1 ? " PDF" : " PDFs") + ", joined in this order");
        count.run();
        content.addView(title, fullWidth(4));
        content.addView(text("Long-press and drag to change the order. Tap × to remove one.", 14, SUB, false), fullWidth(4));
        OrderView ov = new OrderView(this, orderUris, thumbs, CARD, RED, count::run);
        ov.labels = pdfLabels;
        ov.tall = 1.5f;
        ov.fit = true;
        content.addView(ov, fullWidth(14));
        LinearLayout a = new LinearLayout(this);
        addAction(a, pill("Add more", CARD2, v -> pickPdf(ADD_MORE + MERGE, true)), false);
        addAction(a, pill("Merge", RED, v -> {
            if (orderUris.size() < 2) { toast("Add at least 2 PDFs"); return; }
            process(MERGE, new ArrayList<>(orderUris), true);
        }), true);
        bottom.addView(a);
        ArrayList<Uri> need = new ArrayList<>();
        for (Uri u : orderUris) if (!pdfLabels.containsKey(u)) need.add(u);
        if (need.isEmpty()) return;
        int tok = pageToken;
        new Thread(() -> {
            for (Uri u : need) {
                String name = PdfTools.displayName(this, u), label;
                Bitmap b = null;
                try (ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(u, "r");
                     android.graphics.pdf.PdfRenderer r = new android.graphics.pdf.PdfRenderer(fd)) {
                    android.graphics.pdf.PdfRenderer.Page pg = r.openPage(0);
                    b = Bitmap.createBitmap(dp(110), Math.max(1, Math.round(dp(110) * (float) pg.getHeight() / pg.getWidth())), Bitmap.Config.ARGB_8888);
                    b.eraseColor(Color.WHITE);
                    pg.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    pg.close();
                    label = name + "\n" + r.getPageCount() + (r.getPageCount() == 1 ? " page" : " pages");
                } catch (SecurityException e) {
                    label = name + "\nPassword-protected";
                } catch (Throwable t) {
                    label = name + "\n" + "Can't preview";
                }
                Bitmap fb = b;
                String fl = label;
                runOnUiThread(() -> {
                    thumbs.put(u, fb);
                    pdfLabels.put(u, fl);
                    if (tok == pageToken) ov.invalidate();
                });
            }
        }).start();
    }

    // ---- Pages of one PDF: split, arrange, choose pages for pictures ----
    private void openPages(int m, Uri u) {
        pagesMode = m;
        pagesUri = u;
        pageItems.clear();
        for (Bitmap b : pageThumbs.values()) if (b != null) b.recycle();
        pageThumbs.clear();
        pagesTotal = 0;
        pagesName = PdfTools.displayName(this, u);
        go(pagesScreen);
    }

    private void pagesPage() {
        int m = pagesMode;
        page(TITLES[m], true, null);
        TextView title = text(pagesName, 16, TEXT, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        content.addView(title, fullWidth(4));
        TextView sub = text("Opening…", 14, SUB, false);
        content.addView(sub, fullWidth(2));
        PageGridView grid = new PageGridView(this, pageItems, pageThumbs, COLORS[m]);
        grid.reorder = m == ARRANGE;
        EditText range = new EditText(this);
        boolean[] syncing = {false};
        Runnable status = () -> {
            int n = grid.selectedCount();
            sub.setText(pagesTotal == 0 ? "Opening…" : pageItems.size() + " pages  ·  " + n + " selected"
                    + (m == ARRANGE ? "  ·  long-press and drag to move" : ""));
        };
        if (m == PSPLIT) {
            int[] sm = {Math.min(2, pref("psm"))};
            LinearLayout nRow = new LinearLayout(this);
            nRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView nTxt = text("", 14, TEXT, true);
            nTxt.setGravity(Gravity.CENTER);
            Runnable nSet = () -> nTxt.setText("Every " + jobSplitN + " pages");
            nSet.run();
            addAction(nRow, smallPill("−", v -> { if (jobSplitN > 1) { jobSplitN--; nSet.run(); } }), false);
            addAction(nRow, nTxt, true);
            addAction(nRow, smallPill("+", v -> { jobSplitN++; nSet.run(); }), true);
            nRow.setVisibility(sm[0] == 2 ? View.VISIBLE : View.GONE);
            content.addView(chips(null, new String[]{"One PDF", "Each page", "Every N pages"}, sm, i -> {
                prefs.edit().putInt("psm", i).apply();
                nRow.setVisibility(i == 2 ? View.VISIBLE : View.GONE);
            }));
            content.addView(nRow, fullWidth(8));
            range.setSingleLine(true);
            range.setHint("Pages, e.g. 1-3, 5, 8-10 (or tap them)");
            range.setHintTextColor(0xFF5A6070);
            range.setTextColor(TEXT);
            range.setTextSize(15);
            range.setInputType(InputType.TYPE_CLASS_TEXT);
            range.setPadding(dp(12), dp(10), dp(12), dp(10));
            range.setBackground(round(CARD2, 12));
            content.addView(range, fullWidth(10));
            range.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                public void onTextChanged(CharSequence s, int a, int b, int c) { }
                public void afterTextChanged(android.text.Editable s) {
                    if (syncing[0] || pagesTotal == 0) return;
                    HashSet<Integer> want = new HashSet<>(PdfTools.ranges(s.toString(), pagesTotal));
                    grid.syncSel();
                    for (int i = 0; i < pageItems.size(); i++) grid.sel.set(i, want.contains(pageItems.get(i)[0]));
                    grid.invalidate();
                    status.run();
                }
            });
        } else if (m == ARRANGE) {
            LinearLayout tools = new LinearLayout(this);
            addAction(tools, smallPill("Turn ↻", v -> {
                boolean any = grid.selectedCount() > 0;
                for (int i = 0; i < pageItems.size(); i++) if (!any || grid.sel.get(i)) pageItems.get(i)[1] = (pageItems.get(i)[1] + 1) % 4;
                grid.invalidate();
            }), false);
            addAction(tools, smallPill("Delete", v -> {
                if (grid.selectedCount() == 0) { toast("Select the pages to delete"); return; }
                if (grid.selectedCount() == pageItems.size()) { toast("Keep at least one page"); return; }
                for (int i = pageItems.size() - 1; i >= 0; i--) if (grid.sel.get(i)) { pageItems.remove(i); grid.sel.remove(i); }
                grid.requestLayout();
                grid.invalidate();
                status.run();
            }), true);
            addAction(tools, smallPill("Select all", v -> {
                boolean all = grid.selectedCount() < pageItems.size();
                for (int i = 0; i < grid.sel.size(); i++) grid.sel.set(i, all);
                grid.invalidate();
                status.run();
            }), true);
            content.addView(tools, fullWidth(10));
            content.addView(text("Turn and Delete work on the selected pages (Turn on all pages when none are selected).", 13, SUB, false), fullWidth(6));
        } else {
            content.addView(text("Tap the pages to save as pictures.", 14, SUB, false), fullWidth(6));
        }
        grid.changed = () -> {
            status.run();
            if (m == PSPLIT) {
                ArrayList<Integer> sel = new ArrayList<>();
                for (int i = 0; i < pageItems.size(); i++) if (grid.sel.get(i)) sel.add(pageItems.get(i)[0]);
                syncing[0] = true;
                range.setText(PdfTools.rangeText(sel));
                syncing[0] = false;
            }
        };
        content.addView(grid, fullWidth(12));
        String act = m == PSPLIT ? "Make" : m == ARRANGE ? "Save PDF" : "Make pictures";
        bottom.addView(pill(act, COLORS[m], v -> {
            if (pagesTotal == 0) return;
            ArrayList<int[]> chosen = new ArrayList<>();
            if (m == ARRANGE) for (int[] it : pageItems) chosen.add(it.clone());
            else {
                ArrayList<Integer> typed = m == PSPLIT ? PdfTools.ranges(range.getText().toString(), pagesTotal) : new ArrayList<>();
                if (!typed.isEmpty()) for (int p : typed) chosen.add(new int[]{p, 0});
                else for (int i = 0; i < pageItems.size(); i++) if (grid.sel.get(i)) chosen.add(new int[]{pageItems.get(i)[0], 0});
            }
            int mode = m == PSPLIT ? Math.min(2, pref("psm")) : 0;
            if (chosen.isEmpty() && m == PSPLIT && mode == 2) for (int[] it : pageItems) chosen.add(new int[]{it[0], 0});
            if (chosen.isEmpty()) { toast("Tap the pages you want first"); return; }
            jobPages = chosen;
            jobSplitMode = mode;
            process(m, new ArrayList<>(java.util.Collections.singletonList(pagesUri)), true);
        }));
        status.run();
        if (pagesTotal > 0 && pageThumbs.size() >= pagesTotal) return;
        int tok = pageToken;
        Uri u = pagesUri;
        new Thread(() -> {
            try (PdfTools.Src s = PdfTools.open(this, u)) {
                int n = s.pages;
                runOnUiThread(() -> {
                    if (pageItems.isEmpty()) for (int i = 0; i < n; i++) pageItems.add(new int[]{i, 0});
                    pagesTotal = n;
                    if (tok == pageToken) { grid.syncSel(); grid.requestLayout(); status.run(); }
                });
                for (int i = 0; i < n; i++) {
                    if (tok != pageToken) return;
                    if (pageThumbs.containsKey(i)) continue;
                    Bitmap t = PdfTools.thumb(s, i, 220);
                    Bitmap small = t.copy(Bitmap.Config.RGB_565, false);
                    t.recycle();
                    int idx = i;
                    runOnUiThread(() -> { pageThumbs.put(idx, small); if (tok == pageToken) grid.invalidate(); });
                }
            } catch (Throwable t) {
                String msg = t instanceof PdfTools.Note ? t.getMessage() : "Could not open this PDF";
                runOnUiThread(() -> { if (tok == pageToken) sub.setText(msg); toast(msg); });
            }
        }).start();
    }

    // ---- The jobs (on the worker thread) ----
    private String pdfJob(int mode, List<Uri> in, int my, ArrayList<Out> out) throws Exception {
        lastFolder = null;
        PdfTools.Sink sink = new PdfTools.Sink() {
            @Override public void progress(String s) { Main.this.progress(my, s); }

            @Override public boolean stopped() { return my != job; }

            @Override public void pdf(File f, String name) throws Exception { outPdf(f, name, out); }

            @Override public void image(Bitmap b, String name, boolean png, String folder) throws Exception { outImage(b, name, png, folder, out); }
        };
        if (mode == SCAN) return scanJob(sink);
        if (mode == MERGE) {
            File tmp = PdfTools.temp(this, ".pdf");
            boolean fb = false;
            String first = null;
            int files = 0;
            try (PdfOut o = new PdfOut(new java.io.FileOutputStream(tmp))) {
                for (int k = 0; k < in.size(); k++) {
                    sink.progress("Adding PDF " + (k + 1) + " of " + in.size() + "…");
                    try (PdfTools.Src s = PdfTools.open(this, in.get(k))) {
                        if (first == null) first = s.name;
                        fb |= s.fallback;
                        PdfOut.Copier cp = s.fallback ? null : o.copier(s.doc);
                        for (int i = 0; i < s.pages; i++) {
                            if (sink.stopped()) throw new InterruptedException();
                            PdfTools.addPage(o, cp, s, i, 0, null, s.pages);
                        }
                        files++;
                    }
                }
                lastSize = o.pages() + " pages";
            }
            sink.pdf(tmp, PdfTools.base(first) + " (merged).pdf");
            return files + " PDFs joined into one, " + lastSize + "." + (fb ? "\n" + FB_NOTE : "");
        }
        try (PdfTools.Src s = PdfTools.open(this, in.get(0))) {
            String base = PdfTools.base(s.name), note = s.fallback ? "\n" + FB_NOTE : "";
            if (mode == PSPLIT) {
                ArrayList<int[]> pages = jobPages == null ? new ArrayList<>() : jobPages;
                int sm = jobSplitMode;
                if (sm == 0) {
                    ArrayList<Integer> idx = new ArrayList<>();
                    for (int[] p : pages) idx.add(p[0]);
                    writePdf(s, pages, null, base + " (pages " + PdfTools.rangeText(idx) + ").pdf", sink);
                    lastSize = pages.size() + (pages.size() == 1 ? " page" : " pages");
                    return pages.size() + " of " + s.pages + " pages taken out into one PDF." + note;
                }
                int per = sm == 1 ? 1 : Math.max(1, jobSplitN), parts = 0;
                for (int k = 0; k < pages.size(); k += per) {
                    if (sink.stopped()) throw new InterruptedException();
                    sink.progress("Making PDF " + (k / per + 1) + " of " + ((pages.size() + per - 1) / per) + "…");
                    List<int[]> part = pages.subList(k, Math.min(pages.size(), k + per));
                    String name = sm == 1 ? base + " p" + (part.get(0)[0] + 1) + ".pdf" : base + " part " + (k / per + 1) + ".pdf";
                    writePdf(s, part, null, name, sink);
                    parts++;
                }
                lastSize = parts + (parts == 1 ? " PDF" : " PDFs");
                return (sm == 1 ? "Each page as its own PDF: " : "In parts of " + per + " pages: ") + parts + " PDFs." + note;
            }
            if (mode == ARRANGE) {
                ArrayList<int[]> pages = jobPages == null ? new ArrayList<>() : jobPages;
                writePdf(s, pages, null, base + " (arranged).pdf", sink);
                int turned = 0;
                for (int[] p : pages) if (p[1] % 4 != 0) turned++;
                lastSize = pages.size() + " pages";
                return pages.size() + " of " + s.pages + " pages, in your order" + (turned > 0 ? ", " + turned + " turned" : "") + "." + note;
            }
            if (mode == NUMBERS) {
                PdfTools.Marks mk = new PdfTools.Marks();
                mk.numbers = pref("pnon") == 0;
                mk.format = pref("pnfmt");
                mk.pos = pref("pnpos");
                mk.size = new float[]{9, 11, 14}[Math.min(2, pref("pnsz"))];
                try { mk.start = Integer.parseInt(prefs.getString("pnstart", "1").trim()); } catch (Exception e) { mk.start = 1; }
                mk.stamp = prefs.getString("pnstamp", "").trim();
                mk.stampMode = pref("pnsty") == 0 ? 1 : 2;
                if (!mk.numbers && mk.stamp.isEmpty()) throw new PdfTools.Note("Turn on page numbers or type a stamp first.");
                ArrayList<int[]> all = new ArrayList<>();
                for (int i = 0; i < s.pages; i++) all.add(new int[]{i, 0});
                writePdf(s, all, mk, base + " (numbered).pdf", sink);
                lastSize = s.pages + " pages";
                return (mk.numbers ? "Pages numbered " + mk.label(0, s.pages) + " to " + mk.label(s.pages - 1, s.pages) : "")
                        + (mk.stamp.isEmpty() ? "" : (mk.numbers ? ", with" : "With") + " the stamp “" + mk.stamp + "”") + "." + note;
            }
            if (mode == TOIMG) {
                ArrayList<int[]> pages = new ArrayList<>();
                if (pref("tipg") == 1 && jobPages != null) pages.addAll(jobPages);
                else for (int i = 0; i < s.pages; i++) pages.add(new int[]{i, 0});
                boolean png = pref("tifmt") == 1;
                float dpi = pref("tidpi") == 1 ? 300 : 150;
                for (int k = 0; k < pages.size(); k++) {
                    if (sink.stopped()) throw new InterruptedException();
                    sink.progress("Page " + (k + 1) + " of " + pages.size() + "…");
                    int i = pages.get(k)[0];
                    Bitmap b = PdfTools.render(s, i, dpi, 0);
                    sink.image(b, base + String.format(java.util.Locale.US, "_p%03d", i + 1) + (png ? ".png" : ".jpg"), png, base);
                    b.recycle();
                }
                lastSize = pages.size() + (pages.size() == 1 ? " picture" : " pictures") + "  ·  " + (int) dpi + " dpi  ·  " + (png ? "PNG" : "JPG");
                return "Saved to Pictures/LongSplit/" + base + " when you tap Save.";
            }
            if (mode == COMPRESS) return compress(s, base, sink);
        }
        return "";
    }

    /** Writes the given pages ({index, quarter turns}) of s to a new PDF and hands it to the sink. */
    private void writePdf(PdfTools.Src s, List<int[]> pages, PdfTools.Marks marks, String name, PdfTools.Sink sink) throws Exception {
        File tmp = PdfTools.temp(this, ".pdf");
        try (PdfOut o = new PdfOut(new java.io.FileOutputStream(tmp))) {
            PdfOut.Copier cp = s.fallback ? null : o.copier(s.doc);
            for (int k = 0; k < pages.size(); k++) {
                if (sink.stopped()) throw new InterruptedException();
                if (pages.size() > 20 && k % 10 == 0) sink.progress("Page " + (k + 1) + " of " + pages.size() + "…");
                int[] p = pages.get(k);
                PdfTools.addPage(o, cp, s, p[0], p[1], marks, s.pages);
            }
        }
        sink.pdf(tmp, name);
    }

    /** Renders the pages as JPEG, lowering quality then sharpness until the file is small enough. */
    private String compress(PdfTools.Src s, String base, PdfTools.Sink sink) throws Exception {
        int preset = Math.min(2, pref("cmp"));
        long before = s.size, target = -1;
        String targetText = "";
        if (preset == 2) {
            double mbv;
            try { mbv = Double.parseDouble(prefs.getString("cmpmb", "2").trim().replace(',', '.')); } catch (Exception e) { mbv = 0; }
            if (mbv <= 0) throw new PdfTools.Note("Type the largest size in MB on the Compress PDF page first.");
            target = (long) (mbv * 1048576);
            targetText = PdfTools.mb(target);
            if (before <= target)
                throw new PdfTools.Note("This PDF is already " + PdfTools.mb(before) + ", under your " + targetText + " target, so no new file was made.");
        }
        int[][] steps = preset == 0 ? new int[][]{{110, 55}, {90, 45}, {72, 40}} : preset == 1 ? new int[][]{{150, 70}, {120, 60}}
                : new int[][]{{150, 80}, {150, 65}, {150, 50}, {120, 50}, {100, 45}, {85, 40}, {72, 35}, {60, 30}, {50, 25}};
        int start = 0;
        if (target > 0) {
            // Estimate from a few pages which step should fit, to save rendering everything again and again.
            int[] sample = s.pages <= 4 ? null : new int[]{0, s.pages / 3, 2 * s.pages / 3, s.pages - 1};
            for (; start < steps.length - 1; start++) {
                long bytes = 0;
                int n = sample == null ? s.pages : sample.length;
                for (int k = 0; k < n; k++) {
                    Bitmap b = PdfTools.render(s, sample == null ? k : sample[k], steps[start][0], 0);
                    bytes += PdfTools.jpeg(b, steps[start][1]).length;
                    b.recycle();
                }
                if ((double) bytes / n * s.pages * 1.02 + 2000 <= target * 0.95) break;
            }
        }
        File best = null;
        for (int k = start; k < steps.length; k++) {
            if (sink.stopped()) throw new InterruptedException();
            File tmp = PdfTools.temp(this, ".pdf");
            try (PdfOut o = new PdfOut(new java.io.FileOutputStream(tmp))) {
                for (int i = 0; i < s.pages; i++) {
                    if (sink.stopped()) throw new InterruptedException();
                    sink.progress("Making smaller: page " + (i + 1) + " of " + s.pages + "…");
                    float[] pt = PdfTools.pageSize(s, i);
                    Bitmap b = PdfTools.render(s, i, steps[k][0], 0);
                    o.imagePage(PdfTools.jpeg(b, steps[k][1]), b.getWidth(), b.getHeight(), true, false, 8, pt[0], pt[1], 0, 0, pt[0], pt[1]);
                    b.recycle();
                }
            }
            if (best != null) best.delete();
            best = tmp;
            if (target <= 0 || tmp.length() <= target || k == steps.length - 1) break;
        }
        long after = best.length();
        if (after >= before) {
            best.delete();
            throw new PdfTools.Note("This PDF is already compact: a compressed copy wasn't smaller (" + PdfTools.mb(before) + "), so no new file was made.");
        }
        sink.pdf(best, base + " (compressed).pdf");
        lastSize = PdfTools.mb(after);
        String r = "Before " + PdfTools.mb(before) + "  →  after " + PdfTools.mb(after) + ". Text in the new file can't be selected.";
        if (target > 0 && after > target) r += "\nThis is as small as it gets while staying readable; it is still over " + targetText + ".";
        return r;
    }

    /** A finished PDF in the cache becomes a pending result in Download/LongSplit. */
    private void outPdf(File f, String name, ArrayList<Out> out) throws Exception {
        Out o = new Out();
        o.mime = PDF_MIME;
        o.name = name;
        o.uri = pending(MediaStore.Downloads.EXTERNAL_CONTENT_URI, name, PDF_MIME, Environment.DIRECTORY_DOWNLOADS);
        out.add(o);
        try (InputStream is = new java.io.FileInputStream(f); OutputStream os = getContentResolver().openOutputStream(o.uri)) {
            byte[] b = new byte[1 << 16];
            int n;
            while ((n = is.read(b)) > 0) os.write(b, 0, n);
        }
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
             android.graphics.pdf.PdfRenderer r = new android.graphics.pdf.PdfRenderer(fd)) {
            android.graphics.pdf.PdfRenderer.Page pg = r.openPage(0);
            int w = 600, h = Math.max(1, Math.round(w * (float) pg.getHeight() / pg.getWidth()));
            Bitmap t = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            t.eraseColor(Color.WHITE);
            pg.render(t, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            pg.close();
            o.thumb = t;
        } catch (Throwable ignored) { }
        f.delete();
    }

    private void outImage(Bitmap b, String name, boolean png, String folder, ArrayList<Out> out) throws Exception {
        Out o = new Out();
        o.mime = png ? "image/png" : "image/jpeg";
        o.name = name;
        o.uri = pending(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, name, o.mime, Environment.DIRECTORY_PICTURES, folder);
        out.add(o);
        try (OutputStream os = getContentResolver().openOutputStream(o.uri)) {
            b.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 92, os);
        }
        o.thumb = thumb(b, false);
        lastFolder = folder;
    }

    // ===================== Scan to PDF =====================
    private static final class ScanPage {
        File orig, out;
        float[] corners;
        int quarter, mode = -1, id;
        volatile boolean ready;
        Bitmap thumb;
        Uri key;
    }

    private final ArrayList<ScanPage> scanPages = new ArrayList<>();
    private final HashMap<Uri, Bitmap> scanThumbs = new HashMap<>();
    private final HashMap<Uri, String> scanLabels = new HashMap<>();
    private java.util.concurrent.ExecutorService scanExec;
    private File scanShot;
    private int scanSeq;
    private ScanPage fixing, retaking;
    private OrderView scanView;

    private File scanDir() {
        File d = new File(getCacheDir(), "scan");
        d.mkdirs();
        return d;
    }

    private void clearScan() {
        scanPages.clear();
        scanThumbs.clear();
        scanLabels.clear();
        File[] fs = new File(getCacheDir(), "scan").listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }

    private void startScan() {
        clearScan();
        retaking = null;
        launchCamera();
    }

    private void launchCamera() {
        scanShot = new File(scanDir(), "shot_" + (++scanSeq) + ".jpg");
        scanShot.delete();
        Uri u = Files.scan(scanShot.getName());
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, u)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("", u));
        try {
            startActivityForResult(i, REQ_CAM);
        } catch (Exception e) {
            toast("No camera app found");
        }
    }

    private void cameraDone(int res) {
        if (res == RESULT_OK) {
            if (scanShot == null || !scanShot.exists() || scanShot.length() == 0) {
                new AlertDialog.Builder(this).setMessage("Your camera app didn't return the photo.")
                        .setPositiveButton("Try again", (d, w) -> launchCamera())
                        .setNegativeButton(scanPages.isEmpty() ? "Cancel" : "See pages", (d, w) -> { if (!scanPages.isEmpty()) showReview(); })
                        .show();
                return;
            }
            if (retaking != null) {
                ScanPage p = retaking;
                retaking = null;
                p.orig.delete();
                p.orig = scanShot;
                p.corners = null;
                p.quarter = 0;
                processPage(p);
                if (top() == scanFixScreen) pop();
                showReview();
                return;
            }
            ScanPage p = new ScanPage();
            p.orig = scanShot;
            p.id = scanSeq;
            p.key = Uri.fromFile(scanShot);
            scanPages.add(p);
            processPage(p);
            toast("Page " + scanPages.size() + " added");
            launchCamera();
        } else {
            if (scanShot != null) scanShot.delete();
            if (retaking != null) { retaking = null; return; }
            if (!scanPages.isEmpty()) showReview();
        }
    }

    private void showReview() {
        if (top() == scanReviewScreen) top().run();
        else go(scanReviewScreen);
    }

    /** Straightens and cleans a page in the background; the review screen updates when it is done. */
    private void processPage(ScanPage p) {
        p.ready = false;
        scanLabels.put(p.key, "Working…");
        if (scanExec == null) scanExec = java.util.concurrent.Executors.newSingleThreadExecutor();
        int mode = p.mode >= 0 ? p.mode : pref("scl");
        float[] corners = p.corners == null ? null : p.corners.clone();
        int quarter = p.quarter;
        File orig = p.orig;
        scanExec.submit(() -> {
            try {
                Bitmap src = decodeScan(orig, 2600);
                float[] c = corners != null ? corners : Scan.detect(src);
                Bitmap w = Scan.warp(src, c, quarter, 2400);
                src.recycle();
                Scan.clean(w, mode);
                File f = new File(scanDir(), "page_" + p.id + "_" + System.nanoTime() + (mode == Scan.BW ? ".png" : ".jpg"));
                try (OutputStream os = new java.io.FileOutputStream(f)) {
                    w.compress(mode == Scan.BW ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, os);
                }
                Bitmap th = Bitmap.createScaledBitmap(w, 300, Math.max(1, 300 * w.getHeight() / w.getWidth()), true);
                w.recycle();
                runOnUiThread(() -> {
                    if (p.out != null && !p.out.equals(f)) p.out.delete();
                    p.out = f;
                    if (p.corners == null) p.corners = c;
                    p.thumb = th;
                    p.ready = true;
                    scanThumbs.put(p.key, th);
                    scanLabels.remove(p.key);
                    if (scanView != null && top() == scanReviewScreen) scanView.invalidate();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    scanLabels.put(p.key, "Could not read");
                    if (scanView != null && top() == scanReviewScreen) scanView.invalidate();
                });
            }
        });
    }

    /** A photo file decoded upright, its long side at most about maxLong. */
    private Bitmap decodeScan(File f, int maxLong) throws Exception {
        Uri u = Uri.fromFile(f);
        int[] d = bounds(u);
        int ss = 1;
        while (Math.max(d[0], d[1]) / (ss * 2) >= maxLong) ss *= 2;
        return decode(u, ss);
    }

    private static final String[] SCAN_FILTERS = {"B&W", "Grey", "Colour", "Original"};

    private void scanReview() {
        page("Your pages", true, null);
        ArrayList<Uri> items = new ArrayList<>();
        for (ScanPage p : scanPages) items.add(p.key);
        TextView title = text("", 16, TEXT, true);
        Runnable count = () -> title.setText(items.size() + (items.size() == 1 ? " page" : " pages"));
        count.run();
        content.addView(title, fullWidth(4));
        content.addView(text("Long-press and drag to reorder. Tap × to delete a page, or tap a page to fix its corners, turn it or retake it.",
                14, SUB, false), fullWidth(4));
        // Filter for every page; choosing one redoes all pages with it (a page's own choice from Fix page is replaced).
        int[] all = {pref("scl")};
        content.addView(chips("Filter for all pages", SCAN_FILTERS, all, i -> {
            prefs.edit().putInt("scl", i).apply();
            for (ScanPage p : scanPages) { p.mode = -1; processPage(p); }
            if (scanView != null) scanView.invalidate();
        }), fullWidth(4));
        scanView = new OrderView(this, items, scanThumbs, CARD, TEAL, () -> {
            // Keep the pages in the order (and only those) shown.
            ArrayList<ScanPage> kept = new ArrayList<>();
            for (Uri u : items) for (ScanPage p : scanPages) if (p.key.equals(u)) kept.add(p);
            for (ScanPage p : scanPages) if (!kept.contains(p)) { p.orig.delete(); if (p.out != null) p.out.delete(); }
            scanPages.clear();
            scanPages.addAll(kept);
            count.run();
        });
        scanView.tall = 1.4f;
        scanView.fit = true;
        scanView.labels = scanLabels;
        scanView.tap = i -> { if (i < scanPages.size()) { fixing = scanPages.get(i); go(scanFixScreen); } };
        content.addView(scanView, fullWidth(14));
        LinearLayout a = new LinearLayout(this);
        addAction(a, pill("Add more", CARD2, v -> { retaking = null; launchCamera(); }), false);
        addAction(a, pill("Make PDF", TEAL, v -> {
            if (scanPages.isEmpty()) { toast("No pages yet"); return; }
            int busy = 0;
            for (ScanPage p : scanPages) if (!p.ready) busy++;
            if (busy > 0) { toast("Still working on " + busy + (busy == 1 ? " page" : " pages")); return; }
            ArrayList<Uri> outs = new ArrayList<>();
            for (ScanPage p : scanPages) outs.add(Uri.fromFile(p.out));
            process(SCAN, outs, true);
        }), true);
        bottom.addView(a);
    }

    private void scanFix() {
        ScanPage p = fixing;
        if (p == null) { pop(); return; }
        page("Fix page " + (scanPages.indexOf(p) + 1), true, null, false);
        int[] md = {p.mode >= 0 ? p.mode : pref("scl")}, q = {p.quarter};
        content.addView(chips(null, SCAN_FILTERS, md, i -> md[0] = i));
        TextView hint = text("Drag the corners onto the page's corners.", 13, SUB, false);
        hint.setPadding(dp(4), dp(8), 0, dp(6));
        content.addView(hint);
        FrameLayout area = new FrameLayout(this);
        content.addView(area, new LinearLayout.LayoutParams(-1, 0, 1f));
        TextView wait = loading(area);
        QuadView[] qv = new QuadView[1];
        LinearLayout row = new LinearLayout(this);
        addAction(row, smallPill("Turn ↻", v -> {
            q[0] = (q[0] + 1) % 4;
            hint.setText(q[0] == 0 ? "Drag the corners onto the page's corners." : "The page will be turned " + 90 * q[0] + "° clockwise.");
        }), false);
        addAction(row, smallPill("Find corners", v -> {
            if (qv[0] == null) return;
            async(() -> Scan.detect(decodeScan(p.orig, 1400)), c -> { System.arraycopy(c, 0, qv[0].c, 0, 8); qv[0].invalidate(); }, t -> { });
        }), true);
        addAction(row, smallPill("Retake", v -> { retaking = p; launchCamera(); }), true);
        bottom.addView(row);
        bottom.addView(pill("Apply", TEAL, v -> {
            if (qv[0] != null) p.corners = qv[0].c.clone();
            p.quarter = q[0];
            p.mode = md[0];
            processPage(p);
            pop();
        }), fullWidth(10));
        float[] start = (p.corners != null ? p.corners : Scan.WHOLE).clone();
        async(() -> decodeScan(p.orig, 1400), bmp -> {
            area.removeView(wait);
            qv[0] = new QuadView(this, bmp, start, TEAL);
            area.addView(qv[0], new FrameLayout.LayoutParams(-1, -1));
        }, t -> wait.setText("Could not open the photo"));
    }

    /** The scanned pages as an A4 PDF: black-and-white pages as 1-bit images, others as JPEG. */
    private String scanJob(PdfTools.Sink sink) throws Exception {
        List<Uri> pages = lastUris;
        File tmp = PdfTools.temp(this, ".pdf");
        try (PdfOut o = new PdfOut(new java.io.FileOutputStream(tmp))) {
            for (int i = 0; i < pages.size(); i++) {
                if (sink.stopped()) throw new InterruptedException();
                sink.progress("Page " + (i + 1) + " of " + pages.size() + "…");
                File f = new File(pages.get(i).getPath());
                Bitmap b = BitmapFactory.decodeFile(f.getPath());
                if (b == null) throw new Exception("a page is missing");
                int w = b.getWidth(), h = b.getHeight();
                double pw = w > h ? 842 : 595, ph = w > h ? 595 : 842, s = Math.min(pw / w, ph / h), iw = w * s, ih = h * s;
                if (f.getName().endsWith(".png"))
                    o.imagePage(Scan.packBits(b), w, h, false, true, 1, pw, ph, (pw - iw) / 2, (ph - ih) / 2, iw, ih);
                else o.imagePage(PdfTools.jpeg(b, 80), w, h, true, false, 8, pw, ph, (pw - iw) / 2, (ph - ih) / 2, iw, ih);
                b.recycle();
            }
        }
        java.util.Date now = new java.util.Date();
        String name = "Scan " + new java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(now) + ".pdf";
        if (pdfExists(name)) name = "Scan " + new java.text.SimpleDateFormat("d MMM yyyy HH.mm", java.util.Locale.getDefault()).format(now) + ".pdf";
        long size = tmp.length();
        sink.pdf(tmp, name);
        lastSize = pages.size() + (pages.size() == 1 ? " page" : " pages") + "  ·  A4  ·  " + PdfTools.mb(size);
        return name;
    }

    private boolean pdfExists(String name) {
        try (Cursor c = getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                new String[]{name, Environment.DIRECTORY_DOWNLOADS + "/LongSplit%"}, null)) {
            return c != null && c.getCount() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    // ===================== Output =====================
    private void watermark(Bitmap b) {
        int W = b.getWidth(), H = b.getHeight();
        float ts = Math.max(7f, Math.min(W, H) * 0.012f);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(ts);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        // Dark text on light corners, light text on dark corners.
        int cw = Math.min(W, (int) (ts * 4)), ch = Math.min(H, (int) (ts * 1.6f));
        int[] px = new int[cw * ch];
        b.getPixels(px, 0, cw, 0, H - ch, cw, ch);
        long sum = 0;
        for (int c : px) sum += lum(c);
        p.setColor(sum / px.length > 140 ? 0x4D000000 : 0x66FFFFFF);
        new Canvas(b).drawText("Rawas", ts * 0.6f, H - ts * 0.6f, p);
    }

    /** The last steps for every output picture: the user's edits, then the watermark on top of everything. */
    private Bitmap finish(Comp k, List<Edits.Op> ed) {
        Bitmap out = k.out;
        k.out = null;
        if (ed != null && !ed.isEmpty()) Edits.apply(out, ed);
        watermark(out);
        return out;
    }

    private int quality() { int size = pref("size"); return size == 0 ? 70 : size == 1 ? 85 : 95; }

    /** Whether to keep an image lossless: on Auto, screenshots and text (flat areas, few colours) are. */
    private boolean lossless(Bitmap b) {
        int f = pref("fmt2");
        return f == 2 || (f == 0 && looksLikeText(b));
    }

    private static boolean looksLikeText(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        if (w < 3) return true;
        int sy = Math.max(1, h / 240), sx = Math.max(1, (w - 1) / 240);
        int[] row = new int[w];
        int eq = 0, tot = 0;
        HashSet<Integer> colors = new HashSet<>();
        for (int y = 0; y < h; y += sy) {
            b.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x + 1 < w; x += sx) {
                tot++;
                if (row[x] == row[x + 1]) eq++;
                if (colors.size() < 5000) colors.add(row[x]);
            }
        }
        return eq >= tot * 0.45 || colors.size() < Math.min(1500, tot / 20);
    }

    private Bitmap thumb(Bitmap b, boolean big) {
        int w = b.getWidth(), h = b.getHeight();
        float s = Math.min(1f, (big ? 1600f : 480f) / Math.max(w, h));
        return Bitmap.createScaledBitmap(b, Math.max(1, (int) (w * s)), Math.max(1, (int) (h * s)), true);
    }

    private Uri pending(Uri base, String name, String mime, String dir) { return pending(base, name, mime, dir, null); }

    private Uri pending(Uri base, String name, String mime, String dir, String sub) {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, dir + "/LongSplit" + (sub == null ? "" : "/" + sub));
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri u = getContentResolver().insert(base, cv);
        if (u == null) throw new IllegalStateException("Could not create the output file");
        return u;
    }

    private long lastStamp;

    private synchronized String stamp() {
        long t = Math.max(System.currentTimeMillis(), lastStamp + 1);
        lastStamp = t;
        return "LongSplit_" + t;
    }

    /** Finishes a picture and writes it as a pending (not yet visible) item in Pictures/LongSplit. */
    private Out emit(Comp k, boolean big, List<Edits.Op> ed) throws Exception {
        Bitmap out = finish(k, ed);
        boolean png = lossless(out);
        Out o = new Out();
        o.mime = png ? "image/png" : "image/jpeg";
        o.name = (lastMode == EDIT ? stamp().replace("LongSplit_", EDIT_PREFIX) : stamp()) + (png ? ".png" : ".jpg");
        o.uri = pending(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, o.name, o.mime, Environment.DIRECTORY_PICTURES);
        try (OutputStream os = getContentResolver().openOutputStream(o.uri)) {
            out.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, quality(), os);
        }
        lastSize = out.getWidth() + " × " + out.getHeight() + "  ·  " + (png ? "PNG" : "JPG");
        o.thumb = thumb(out, big);
        if (o.thumb != out) out.recycle();
        return o;
    }

    private Out newPdf() {
        Out o = new Out();
        o.mime = PDF_MIME;
        o.name = stamp() + ".pdf";
        o.uri = pending(MediaStore.Downloads.EXTERNAL_CONTENT_URI, o.name, PDF_MIME, Environment.DIRECTORY_DOWNLOADS);
        return o;
    }

    /** mark: the "Rawas" mark goes on Split into pages' PDF pages, not on the PDF tools' (Images to PDF). */
    private void addPdfPage(Pdf pdf, Out doc, Comp k, boolean first, boolean mark) throws java.io.IOException {
        Bitmap page = mark ? finish(k, null) : k.out;
        k.out = null;
        pdf.addPage(page, lossless(page), quality());
        if (first) doc.thumb = thumb(page, true);
        if (doc.thumb != page) page.recycle();
    }
}
