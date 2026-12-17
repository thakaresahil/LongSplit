package com.longsplit.tester;
import android.app.Activity; import android.net.Uri; import android.os.Bundle; import android.util.Log; import android.content.Intent; import java.io.*; import java.security.MessageDigest;
/** Receives a shared APK and logs its name, size and SHA-256. */
public class R extends Activity {
    @Override protected void onCreate(Bundle b) { super.onCreate(b);
        Uri u = getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
        try (InputStream in = getContentResolver().openInputStream(u)) { MessageDigest md = MessageDigest.getInstance("SHA-256"); byte[] buf = new byte[65536]; long n = 0; int r; while ((r = in.read(buf)) > 0) { md.update(buf, 0, r); n += r; }
            StringBuilder h = new StringBuilder(); for (byte x : md.digest()) h.append(String.format("%02x", x));
            String name = "?"; try (android.database.Cursor c = getContentResolver().query(u, null, null, null, null)) { if (c != null && c.moveToFirst()) name = c.getString(0); }
            Log.i("LSRECV", "type=" + getIntent().getType() + " name=" + name + " size=" + n + " sha256=" + h);
        } catch (Exception e) { Log.e("LSRECV", "fail " + e); }
        finish(); } }
