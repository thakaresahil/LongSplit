package com.longsplit.tester;
import android.app.Activity; import android.content.*; import android.graphics.*; import android.net.Uri; import android.os.Bundle; import java.io.*; import java.util.*;
/** Test helper: makes test images and shares them to LongSplit, like a gallery app would. */
public class T extends Activity {
    static final String[] WORDS = ("the quick brown fox jumps over lazy dog meeting notes lunch tomorrow invoice payment "
        + "photo trip budget weekend message reply call later thanks great sounds good office report draft").split(" ");
    File dir;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dir = new File(getFilesDir(), "img"); dir.mkdirs();
        try { make(); } catch (Exception e) { throw new RuntimeException(e); }
        Intent in = getIntent();
        String files = in.getStringExtra("files");
        if (files == null) { finish(); return; }
        ArrayList<Uri> us = new ArrayList<>();
        for (String n : files.split(",")) us.add(Uri.parse("content://com.longsplit.tester.files/img/" + n));
        Intent s = us.size() == 1 ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, us.get(0))
                : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
        s.setType(files.endsWith(".pdf") ? "application/pdf" : "image/png").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData cd = ClipData.newRawUri("", us.get(0));
        for (int i = 1; i < us.size(); i++) cd.addItem(new ClipData.Item(us.get(i)));
        s.setClipData(cd);
        String target = in.getStringExtra("target");
        if ("chooser".equals(target)) s = Intent.createChooser(s, "Share");
        else if (target != null) s.setComponent(new ComponentName("com.longsplit", "com.longsplit." + target));
        else s.setPackage("com.longsplit");
        startActivity(s);
        finish();
    }
    void save(Bitmap b, String n) throws IOException { try (OutputStream o = new FileOutputStream(new File(dir, n))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); } b.recycle(); }
    /** A tall page of chat-like text blocks. */
    Bitmap page(int w, int h, long seed) {
        Bitmap p = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(p); c.drawColor(0xFFF4F5F7);
        Random r = new Random(seed); Paint t = new Paint(Paint.ANTI_ALIAS_FLAG); t.setTextSize(42); Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
        int y = 30, n = 0;
        while (y < h - 40) {
            boolean me = r.nextBoolean(); int lines = 1 + r.nextInt(3), bh = lines * 56 + 40, bw = 500 + r.nextInt(400);
            int x = me ? w - bw - 40 : 40;
            box.setColor(me ? 0xFFDCF8C6 : 0xFFFFFFFF); c.drawRoundRect(x, y, x + bw, y + bh, 28, 28, box);
            t.setColor(0xFF202124);
            for (int l = 0; l < lines; l++) { StringBuilder sb = new StringBuilder("#" + (++n) + " "); while (t.measureText(sb.toString()) < bw - 140) sb.append(WORDS[r.nextInt(WORDS.length)]).append(' '); c.drawText(sb.toString().trim(), x + 24, y + 62 + l * 56, t); }
            y += bh + 24 + r.nextInt(30);
        }
        return p;
    }
    void make() throws IOException {
        if (new File(dir, "done6").exists()) return;
        int W = 1080, header = 200, view = 2200, step = 1400, n = 20;
        Bitmap pg = page(W, view + (n - 1) * step, 7);
        Paint hp = new Paint(Paint.ANTI_ALIAS_FLAG); hp.setTextSize(56); hp.setColor(Color.WHITE);
        for (int i = 0; i < n; i++) {
            Bitmap s = Bitmap.createBitmap(W, header + view, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(s);
            c.drawColor(0xFF075E54); c.drawText("Chat with Sam", 40, 130, hp);
            c.drawBitmap(pg, new Rect(0, i * step, W, i * step + view), new Rect(0, header, W, header + view), null);
            save(s, String.format(Locale.US, "shot%02d.png", i + 1));
        }
        pg.recycle();
        save(page(W, 7000, 3), "long.png");
        int[][] cols = {{0xFFE53935, 0xFFFFB300}, {0xFF1E88E5, 0xFF00ACC1}, {0xFF43A047, 0xFFC0CA33}, {0xFF8E24AA, 0xFFEC407A}, {0xFF6D4C41, 0xFFFF7043}};
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG); tp.setTextSize(300); tp.setColor(Color.WHITE); tp.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 5; i++) {
            int w = i % 2 == 0 ? 1600 : 1200, h = i % 2 == 0 ? 1200 : 1600;
            Bitmap p = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(p);
            Paint g = new Paint(); g.setShader(new LinearGradient(0, 0, w, h, cols[i][0], cols[i][1], Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, h, g);
            Paint circ = new Paint(Paint.ANTI_ALIAS_FLAG); circ.setColor(0x55FFFFFF); c.drawCircle(w * 0.3f, h * 0.3f, Math.min(w, h) * 0.2f, circ);
            c.drawText(String.valueOf(i + 1), w / 2f, h / 2f + 100, tp);
            save(p, "photo" + (i + 1) + ".png");
        }
        Bitmap s = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(s); c.drawColor(Color.WHITE);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG); q.setColor(Color.BLACK); q.setTextSize(60);
        c.drawText("Bank details", 60, 200, q); q.setTextSize(48);
        c.drawText("Account: 9876 5432 1098", 60, 400, q); c.drawText("IFSC: TEST0001234", 60, 480, q);
        c.drawText("Name: Test Person", 60, 560, q); c.drawText("Nothing secret down here", 60, 1400, q);
        save(s, "secret.png");
        new File(dir, "done6").createNewFile();
    }
}
