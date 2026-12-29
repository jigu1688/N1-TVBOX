package com.nextgen.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

public class IconCache {
    public interface Callback {
        void onLoaded(String packageName, Bitmap bitmap, boolean isBanner);
    }

    private static final int MEMORY_CACHE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_BANNER_W = 320;
    private static final int MAX_BANNER_H = 180;
    private static final int MAX_ICON_SIZE = 96;

    private static IconCache instance;

    private final Context appContext;
    private final PackageManager pm;
    private final File diskDir;
    private final Handler mainHandler;
    private final LruCache<String, Bitmap> memoryCache;
    private final Set<String> noBannerKeys;
    private ExecutorService executor;

    private IconCache(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.pm = appContext.getPackageManager();
        this.diskDir = new File(appContext.getCacheDir(), "icons");
        if (!diskDir.exists()) {
            diskDir.mkdirs();
        }
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.noBannerKeys = Collections.synchronizedSet(new HashSet<String>());
        this.memoryCache = new LruCache<String, Bitmap>(MEMORY_CACHE_BYTES) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
        this.executor = createExecutor();
    }

    public static synchronized IconCache get(Context ctx) {
        if (instance == null) {
            instance = new IconCache(ctx);
        }
        return instance;
    }

    private static ExecutorService createExecutor() {
        return Executors.newFixedThreadPool(2, new ThreadFactory() {
            private int seq = 1;

            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "icon-cache-" + seq++);
                t.setPriority(Thread.MIN_PRIORITY);
                t.setDaemon(true);
                return t;
            }
        });
    }

    private synchronized ExecutorService getExecutor() {
        if (executor == null || executor.isShutdown() || executor.isTerminated()) {
            executor = createExecutor();
        }
        return executor;
    }

    public Bitmap getCached(String pkg, int versionCode, boolean preferBanner) {
        if (pkg == null || pkg.length() == 0) return null;
        return memoryCache.get(makeKey(pkg, versionCode, preferBanner));
    }

    public void loadAsync(final AppEntry entry, final boolean preferBanner, final Callback cb) {
        if (entry == null || cb == null || entry.packageName.length() == 0) return;

        final String pkg = entry.packageName;
        final int ver = entry.versionCode;
        final String bannerKey = makeKey(pkg, ver, true);
        final String iconKey = makeKey(pkg, ver, false);

        if (preferBanner) {
            Bitmap bannerHit = memoryCache.get(bannerKey);
            if (bannerHit != null && !bannerHit.isRecycled()) {
                deliver(cb, pkg, bannerHit, true);
                return;
            }
            if (noBannerKeys.contains(bannerKey)) {
                Bitmap iconHit = memoryCache.get(iconKey);
                if (iconHit != null && !iconHit.isRecycled()) {
                    deliver(cb, pkg, iconHit, false);
                    return;
                }
            }
        } else {
            Bitmap iconHit = memoryCache.get(iconKey);
            if (iconHit != null && !iconHit.isRecycled()) {
                deliver(cb, pkg, iconHit, false);
                return;
            }
        }

        getExecutor().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    if (preferBanner && !noBannerKeys.contains(bannerKey)) {
                        Bitmap banner = loadOrDecode(entry, true, bannerKey);
                        if (banner != null) {
                            deliver(cb, pkg, banner, true);
                            return;
                        }
                        noBannerKeys.add(bannerKey);
                    }
                    Bitmap icon = loadOrDecode(entry, false, iconKey);
                    deliver(cb, pkg, icon, false);
                } catch (Throwable ignored) {
                    deliver(cb, pkg, null, false);
                }
            }
        });
    }

    private Bitmap loadOrDecode(AppEntry entry, boolean isBanner, String key) {
        Bitmap mem = memoryCache.get(key);
        if (mem != null && !mem.isRecycled()) {
            return mem;
        }

        File diskFile = new File(diskDir, sanitizeFileName(key) + ".png");
        if (diskFile.isFile() && diskFile.length() > 0) {
            Bitmap disk = decodeDiskBitmap(diskFile);
            if (disk != null) {
                memoryCache.put(key, disk);
                return disk;
            }
        }

        Drawable drawable = loadDrawable(entry, isBanner);
        if (drawable == null) {
            return null;
        }

        int maxW = isBanner ? MAX_BANNER_W : MAX_ICON_SIZE;
        int maxH = isBanner ? MAX_BANNER_H : MAX_ICON_SIZE;
        Bitmap bmp = renderDrawableSafely(drawable, maxW, maxH, isBanner);
        if (bmp != null) {
            memoryCache.put(key, bmp);
            saveDiskBitmap(entry.packageName, isBanner, diskFile, bmp);
        }
        return bmp;
    }

    private Drawable loadDrawable(AppEntry entry, boolean isBanner) {
        try {
            if (entry.className != null && entry.className.length() > 0) {
                ComponentName cn = new ComponentName(entry.packageName, entry.className);
                Drawable d = isBanner ? pm.getActivityBanner(cn) : pm.getActivityIcon(cn);
                if (d != null) return d;
            }
        } catch (Throwable ignored) {
        }
        try {
            return isBanner ? pm.getApplicationBanner(entry.packageName)
                    : pm.getApplicationIcon(entry.packageName);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap renderDrawableSafely(Drawable drawable, int maxW, int maxH, boolean isBanner) {
        try {
            if (drawable instanceof BitmapDrawable) {
                Bitmap src = ((BitmapDrawable) drawable).getBitmap();
                if (src != null && !src.isRecycled()) {
                    return scaleDownIfNeeded(src, maxW, maxH);
                }
            }

            int intrinsicW = drawable.getIntrinsicWidth();
            int intrinsicH = drawable.getIntrinsicHeight();
            int targetW;
            int targetH;
            if (intrinsicW > 0 && intrinsicH > 0) {
                float scale = Math.min(1f, Math.min((float) maxW / intrinsicW, (float) maxH / intrinsicH));
                targetW = Math.max(1, Math.round(intrinsicW * scale));
                targetH = Math.max(1, Math.round(intrinsicH * scale));
                if (!isBanner && (targetW < 48 && targetH < 48)) {
                    float up = Math.min((float) maxW / intrinsicW, (float) maxH / intrinsicH);
                    targetW = Math.max(1, Math.min(maxW, Math.round(intrinsicW * up)));
                    targetH = Math.max(1, Math.min(maxH, Math.round(intrinsicH * up)));
                }
            } else {
                targetW = maxW;
                targetH = maxH;
            }

            Bitmap bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            drawable.setBounds(0, 0, targetW, targetH);
            drawable.draw(canvas);
            return bmp;
        } catch (OutOfMemoryError | Exception ignored) {
            return null;
        }
    }

    private static Bitmap scaleDownIfNeeded(Bitmap src, int maxW, int maxH) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= 0 || h <= 0) return null;
        if (w <= maxW && h <= maxH && src.getConfig() == Bitmap.Config.ARGB_8888) {
            return src;
        }
        float scale = Math.min(1f, Math.min((float) maxW / w, (float) maxH / h));
        int tw = Math.max(1, Math.round(w * scale));
        int th = Math.max(1, Math.round(h * scale));
        Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(src, null, new Rect(0, 0, tw, th), paint);
        return out;
    }

    private static Bitmap decodeDiskBitmap(File file) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (OutOfMemoryError | Exception ignored) {
            return null;
        }
    }

    private void saveDiskBitmap(String pkg, boolean isBanner, File target, Bitmap bmp) {
        FileOutputStream fos = null;
        try {
            if (!diskDir.exists()) {
                diskDir.mkdirs();
            }
            String prefix = sanitizeFileName(pkg) + "_";
            String suffix = isBanner ? "_b.png" : "_i.png";
            File[] existing = diskDir.listFiles();
            if (existing != null) {
                for (File f : existing) {
                    String name = f.getName();
                    if (name.startsWith(prefix) && name.endsWith(suffix) && !name.equals(target.getName())) {
                        f.delete();
                    }
                }
            }
            fos = new FileOutputStream(target);
            bmp.compress(Bitmap.CompressFormat.PNG, 92, fos);
            fos.flush();
        } catch (Throwable ignored) {
        } finally {
            if (fos != null) {
                try {
                    fos.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void deliver(final Callback cb, final String pkg, final Bitmap bmp, final boolean isBanner) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cb.onLoaded(pkg, bmp, isBanner);
        } else {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    cb.onLoaded(pkg, bmp, isBanner);
                }
            });
        }
    }

    public void evictMemory() {
        memoryCache.evictAll();
        noBannerKeys.clear();
    }

    public void removePackage(String pkg) {
        if (pkg == null || pkg.length() == 0) return;
        String keyPrefix = pkg + "_";
        Map<String, Bitmap> snap = memoryCache.snapshot();
        for (String k : snap.keySet()) {
            if (k.startsWith(keyPrefix)) {
                memoryCache.remove(k);
            }
        }
        synchronized (noBannerKeys) {
            Set<String> toRemove = new HashSet<>();
            for (String k : noBannerKeys) {
                if (k.startsWith(keyPrefix)) {
                    toRemove.add(k);
                }
            }
            noBannerKeys.removeAll(toRemove);
        }
        String filePrefix = sanitizeFileName(pkg) + "_";
        File[] files = diskDir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.getName().startsWith(filePrefix)) {
                    f.delete();
                }
            }
        }
    }

    public synchronized void shutdown() {
        if (executor != null && !executor.isShutdown()) {
            executor.shutdownNow();
        }
    }

    private static String makeKey(String pkg, int versionCode, boolean isBanner) {
        return pkg + "_" + versionCode + "_" + (isBanner ? "b" : "i");
    }

    private static String sanitizeFileName(String raw) {
        return raw.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
