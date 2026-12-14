package io.github.isxlan0.miappxspace;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Parcelable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * App-icon cache shared by the whole app process. Icons for clone-only apps cannot be
 * loaded locally (the app process runs as owner and cannot see other users' packages),
 * so prefetchFromServer() asks system_server to resolve them for the target user in small
 * batches, and stores the returned bitmaps here. Local loading is kept as a fallback for
 * owner-visible packages. The UI thread only ever does an O(1) cached() hit.
 */
final class AppIcons {
    private static final int SIZE = 96;
    private static final int MAX = 2048;
    private static final int BATCH = 40;
    private static final LinkedHashMap<String, Bitmap> CACHE =
            new LinkedHashMap<String, Bitmap>(MAX, 0.75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                    return size() > MAX;
                }
            };

    private AppIcons() {}

    static synchronized Bitmap cached(String pkg) {
        Bitmap b = pkg == null ? null : CACHE.get(pkg);
        return (b != null && !b.isRecycled()) ? b : null;
    }

    static synchronized void put(String pkg, Bitmap b) {
        if (pkg != null && b != null && !b.isRecycled()) CACHE.put(pkg, b);
    }

    /** Background-thread call. Ask system_server for a batch of real icons keyed to the
     *  target user, then cache them locally. Returns the number of icons received. */
    static int prefetchFromServer(List<String> pkgs, int userId) {
        return prefetchFromServer(pkgs, userId, null);
    }

    /** Same as above, but invokes afterEachBatch after every completed batch so the UI can
     *  show icons incrementally instead of waiting for all packages. Already-cached icons
     *  are skipped entirely, which makes a refresh of a large space almost free. */
    static int prefetchFromServer(List<String> pkgs, int userId, Runnable afterEachBatch) {
        if (pkgs == null || pkgs.isEmpty()) return 0;
        List<String> pending = new ArrayList<String>();
        for (String pkg : pkgs) if (pkg != null && cached(pkg) == null) pending.add(pkg);
        if (pending.isEmpty()) {
            if (afterEachBatch != null) afterEachBatch.run();
            return 0;
        }
        int loaded = 0;
        for (int start = 0; start < pending.size(); start += BATCH) {
            int end = Math.min(pending.size(), start + BATCH);
            StringBuilder joined = new StringBuilder();
            for (int i = start; i < end; i++) {
                if (i > start) joined.append('|');
                joined.append(pending.get(i));
            }
            try {
                Bundle r = ProfileRpc.call("app-icons", joined.toString(), userId);
                if (r == null || r.containsKey("error")) continue;
                String[] names = r.getStringArray("names");
                Parcelable[] arr = r.getParcelableArray("icons");
                if (names != null && arr != null) {
                    for (int i = 0; i < names.length && i < arr.length; i++) {
                        if (!(arr[i] instanceof Bitmap)) continue;
                        Bitmap b = (Bitmap) arr[i];
                        if (b != null && !b.isRecycled() && names[i] != null) {
                            put(names[i], b);
                            loaded++;
                        }
                    }
                }
            } catch (Throwable ignored) { }
            if (afterEachBatch != null) afterEachBatch.run();
        }
        return loaded;
    }

    /** Background-thread fallback for owner-visible packages when the server batch did
     *  not contain an icon. Returns a cached or freshly rasterised icon, null on failure. */
    static Bitmap loadLocal(Context app, String pkg) {
        if (app == null || pkg == null) return null;
        Bitmap hit = cached(pkg);
        if (hit != null) return hit;
        Drawable d = null;
        // Reuse the owner-instance icon (cebian's范式): a frozen app is still installed in
        // user 0 (enabled=0), but MATCH_ALL alone hides disabled apps. MATCH_ALL plus the
        // disabled/uninstalled flags makes getApplicationInfo resolve it, so loadIcon()
        // returns the real owner icon — exactly what cebian does for clone rows.
        int flags = android.content.pm.PackageManager.MATCH_ALL
                | android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS
                | android.content.pm.PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS
                | android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES;
        try {
            android.content.pm.ApplicationInfo info = app.getPackageManager().getApplicationInfo(pkg, flags);
            if (info != null) d = info.loadIcon(app.getPackageManager());
        } catch (Throwable ignored) { }
        if (d == null) try { d = app.getPackageManager().getApplicationIcon(pkg); }
        catch (Throwable ignored) { }
        if (d == null) {
            android.util.Log.w("MiAppXSpace", "icon LOCAL-MISS pkg=" + pkg);
            return null;
        }
        Bitmap b = raster(d);
        if (b != null) synchronized (AppIcons.class) { CACHE.put(pkg, b); }
        return b;
    }

    private static Bitmap raster(Drawable d) {
        try {
            int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth() : SIZE;
            int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight() : SIZE;
            float s = Math.min((float) SIZE / w, (float) SIZE / h);
            w = Math.max(1, Math.round(w * s));
            h = Math.max(1, Math.round(h * s));
            Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bm);
            d.setBounds(0, 0, w, h);
            d.draw(c);
            return bm;
        } catch (Throwable ignored) { return null; }
    }
}
