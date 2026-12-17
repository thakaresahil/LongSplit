package com.longsplit.tester;
import android.app.Activity; import android.graphics.*; import android.os.Bundle; import java.io.*;
/** Runs LongSplit's scan clean-up on files/img/doc*.jpg and writes doc*_out.png and the corners to the log (tag LSSCAN). */
public class ST extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        new Thread(() -> {
            for (int k = 1; k <= 3; k++) {
                try {
                    File f = new File(new File(getFilesDir(), "img"), "doc" + k + ".jpg");
                    BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 2;
                    Bitmap src = BitmapFactory.decodeFile(f.getPath(), o);
                    long t = System.currentTimeMillis();
                    float[] c = Scan.detect(src);
                    Bitmap w = Scan.warp(src, c, 0, 2400);
                    Scan.clean(w, Scan.BW);
                    try (OutputStream os = new FileOutputStream(new File(new File(getFilesDir(), "img"), "doc" + k + "_out.png"))) { w.compress(Bitmap.CompressFormat.PNG, 100, os); }
                    StringBuilder s = new StringBuilder();
                    for (float v : c) s.append(String.format(java.util.Locale.US, "%.3f ", v));
                    android.util.Log.i("LSSCAN", "doc" + k + " src " + src.getWidth() + "x" + src.getHeight() + " corners " + s + " out " + w.getWidth() + "x" + w.getHeight() + " ms " + (System.currentTimeMillis() - t));
                } catch (Throwable e) { android.util.Log.e("LSSCAN", "doc" + k, e); }
            }
            android.util.Log.i("LSSCAN", "done");
            runOnUiThread(this::finish);
        }).start();
    }
}
