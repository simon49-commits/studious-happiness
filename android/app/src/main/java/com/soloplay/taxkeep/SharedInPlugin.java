package com.soloplay.taxkeep;

import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Parcelable;
import android.provider.OpenableColumns;
import android.util.Base64;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Receives photos, PDFs and text sent to TaxKeep from Android's Share menu. */
@CapacitorPlugin(name = "SharedIn")
public class SharedInPlugin extends Plugin {
    private static final int MAX = 12 * 1024 * 1024;
    private static Intent waiting;

    static boolean isShare(Intent i) {
        return i != null && (Intent.ACTION_SEND.equals(i.getAction()) || Intent.ACTION_SEND_MULTIPLE.equals(i.getAction()));
    }

    static void hold(Intent i) { if (isShare(i)) waiting = i; }

    @Override
    protected void handleOnNewIntent(Intent i) {
        super.handleOnNewIntent(i);
        if (isShare(i)) { waiting = i; notifyListeners("shared", new JSObject(), true); }
    }

    @SuppressWarnings("deprecation")
    private static Uri one(Intent i) {
        return Build.VERSION.SDK_INT >= 33 ? i.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class) : (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM);
    }

    @SuppressWarnings("deprecation")
    private static List<Uri> many(Intent i) {
        List<Uri> out = new ArrayList<>();
        ArrayList<? extends Parcelable> l = Build.VERSION.SDK_INT >= 33 ? i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri.class) : i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        if (l != null) for (Parcelable p : l) if (p instanceof Uri) out.add((Uri) p);
        return out;
    }

    @PluginMethod
    public void take(PluginCall call) {
        final Intent i = waiting;
        waiting = null;
        JSArray files = new JSArray();
        JSObject out = new JSObject();
        if (i == null) { out.put("files", files); call.resolve(out); return; }
        List<Uri> uris = Intent.ACTION_SEND_MULTIPLE.equals(i.getAction()) ? many(i) : new ArrayList<>();
        if (uris.isEmpty() && one(i) != null) uris.add(one(i));
        int n = 0;
        for (Uri u : uris) {
            // Only files another app handed over; never a path inside TaxKeep itself.
            if (n >= 10 || !"content".equals(u.getScheme()) || String.valueOf(u.getAuthority()).startsWith(getContext().getPackageName())) continue;
            JSObject f = read(u);
            if (f != null) { files.put(f); n++; }
        }
        out.put("files", files);
        out.put("text", i.getStringExtra(Intent.EXTRA_TEXT));
        out.put("subject", i.getStringExtra(Intent.EXTRA_SUBJECT));
        call.resolve(out);
    }

    private JSObject read(Uri u) {
        ContentResolver cr = getContext().getContentResolver();
        String type = cr.getType(u), name = "Shared file";
        if (type == null || !(type.startsWith("image/") || type.equals("application/pdf"))) return null;
        try (Cursor c = cr.query(u, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
        } catch (Exception ignored) {}
        try (InputStream in = cr.openInputStream(u)) {
            if (in == null) return null;
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int k;
            while ((k = in.read(buf)) > 0) { b.write(buf, 0, k); if (b.size() > MAX) return null; }
            JSObject f = new JSObject();
            f.put("name", name);
            f.put("type", type);
            f.put("dataUrl", "data:" + type + ";base64," + Base64.encodeToString(b.toByteArray(), Base64.NO_WRAP));
            return f;
        } catch (Exception e) { return null; }
    }
}
