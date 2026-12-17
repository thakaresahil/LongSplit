package com.longsplit.tester;
import android.app.Activity; import android.content.*; import android.net.Uri; import android.os.Bundle; import android.provider.MediaStore; import java.io.*;
/** Test camera: answers ACTION_IMAGE_CAPTURE with files/img/doc1.jpg, doc2.jpg, … in turn, then "Back" (cancel) once they run out. */
public class C extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences p = getSharedPreferences("cam", MODE_PRIVATE);
        int k = p.getInt("k", 0) + 1;
        File f = new File(new File(getFilesDir(), "img"), "doc" + k + ".jpg");
        Uri out = getIntent().getParcelableExtra(MediaStore.EXTRA_OUTPUT);
        if (!f.exists() || out == null) { p.edit().putInt("k", 0).apply(); setResult(RESULT_CANCELED); finish(); return; }
        try (InputStream in = new FileInputStream(f); OutputStream o = getContentResolver().openOutputStream(out)) {
            byte[] buf = new byte[1 << 16]; int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            p.edit().putInt("k", k).apply();
            setResult(RESULT_OK);
        } catch (Exception e) { android.util.Log.e("LSCAM", "write failed", e); setResult(RESULT_CANCELED); }
        finish();
    }
}
