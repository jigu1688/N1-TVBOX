package com.nextgen.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

public class AppRepository {
    public static class Partition {
        public final List<AppEntry> dock;
        public final List<AppEntry> grid;
        public final List<AppEntry> hidden;

        public Partition(List<AppEntry> dock, List<AppEntry> grid, List<AppEntry> hidden) {
            this.dock = dock;
            this.grid = grid;
            this.hidden = hidden;
        }
    }

    public interface Callback {
        void onScanned(Partition partition, List<AppEntry> allEntries);
    }

    private final Context appContext;
    private final LauncherPrefs prefs;
    private final Handler mainHandler;
    private final Object lock = new Object();
    private List<AppEntry> lastAllEntries = new ArrayList<>();
    private ExecutorService executor;

    public AppRepository(Context ctx, LauncherPrefs prefs) {
        this.appContext = ctx.getApplicationContext();
        this.prefs = prefs;
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.executor = createExecutor();
    }

    private static ExecutorService createExecutor() {
        return Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "app-repo-scan");
                t.setPriority(Thread.NORM_PRIORITY - 1);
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

    public List<AppEntry> loadCachedQuick() {
        List<AppEntry> cached = prefs.loadAppCache();
        if (!cached.isEmpty()) {
            prefs.seedDefaultPinsIfNeeded(cached);
            applyPrefs(cached);
            synchronized (lock) {
                lastAllEntries = new ArrayList<>(cached);
            }
        }
        return cached;
    }

    public Partition buildPartition(List<AppEntry> all) {
        List<AppEntry> dock = new ArrayList<>();
        List<AppEntry> grid = new ArrayList<>();
        List<AppEntry> hidden = new ArrayList<>();
        if (all == null || all.isEmpty()) {
            return new Partition(dock, grid, hidden);
        }

        final List<String> pinnedList = prefs.getPinnedPackages();
        final Set<String> hiddenSet = prefs.getHiddenPackages();
        final List<String> sortOrder = prefs.getSortOrder();
        final Map<String, Integer> pinIndex = buildIndexMap(pinnedList);
        final Map<String, Integer> sortIndex = buildIndexMap(sortOrder);

        for (AppEntry e : all) {
            if (e == null) continue;
            e.isHidden = hiddenSet.contains(e.packageName);
            e.isPinned = !e.isHidden && pinIndex.containsKey(e.packageName);
            e.launchCount = prefs.getLaunchCount(e.packageName);
            e.lastLaunchMs = prefs.getLastLaunchMs(e.packageName);

            if (e.isHidden) {
                hidden.add(e);
            } else if (e.isPinned) {
                dock.add(e);
            } else {
                grid.add(e);
            }
        }

        Collections.sort(dock, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                int ia = pinIndex.containsKey(a.packageName) ? pinIndex.get(a.packageName) : Integer.MAX_VALUE;
                int ib = pinIndex.containsKey(b.packageName) ? pinIndex.get(b.packageName) : Integer.MAX_VALUE;
                if (ia != ib) return Integer.compare(ia, ib);
                return compareLabel(a, b);
            }
        });
        while (dock.size() > LauncherPrefs.MAX_PINNED) {
            AppEntry overflow = dock.remove(dock.size() - 1);
            overflow.isPinned = false;
            grid.add(0, overflow);
        }

        Collections.sort(grid, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                Integer ia = sortIndex.get(a.packageName);
                Integer ib = sortIndex.get(b.packageName);
                if (ia != null && ib != null) {
                    return Integer.compare(ia, ib);
                }
                if (ia != null) return -1;
                if (ib != null) return 1;
                if (a.isTvApp != b.isTvApp) {
                    return a.isTvApp ? -1 : 1;
                }
                return compareLabel(a, b);
            }
        });

        Collections.sort(hidden, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return compareLabel(a, b);
            }
        });

        for (int i = 0; i < dock.size(); i++) dock.get(i).sortOrder = i;
        for (int i = 0; i < grid.size(); i++) grid.get(i).sortOrder = i;
        for (int i = 0; i < hidden.size(); i++) hidden.get(i).sortOrder = i;

        return new Partition(dock, grid, hidden);
    }

    public void scanAsync(final Callback cb) {
        getExecutor().execute(new Runnable() {
            @Override
            public void run() {
                final List<AppEntry> scanned = scanPackagesBlocking();
                prefs.seedDefaultPinsIfNeeded(scanned);
                applyPrefs(scanned);
                prefs.saveAppCache(scanned);
                final Partition partition = buildPartition(scanned);
                synchronized (lock) {
                    lastAllEntries = new ArrayList<>(scanned);
                }
                if (cb != null) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onScanned(partition, scanned);
                        }
                    });
                }
            }
        });
    }

    public List<AppEntry> getLastAllEntries() {
        synchronized (lock) {
            return new ArrayList<>(lastAllEntries);
        }
    }

    public synchronized void shutdown() {
        if (executor != null && !executor.isShutdown()) {
            executor.shutdownNow();
        }
    }

    private List<AppEntry> scanPackagesBlocking() {
        PackageManager pm = appContext.getPackageManager();
        String selfPkg = appContext.getPackageName();
        Map<String, AppEntry> dedup = new LinkedHashMap<>();

        queryCategory(pm, selfPkg, Intent.CATEGORY_LEANBACK_LAUNCHER, true, dedup);
        queryCategory(pm, selfPkg, Intent.CATEGORY_LAUNCHER, false, dedup);

        return new ArrayList<>(dedup.values());
    }

    private void queryCategory(PackageManager pm, String selfPkg, String category,
                               boolean isTvApp, Map<String, AppEntry> dedup) {
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(category);
        List<ResolveInfo> infos;
        try {
            infos = pm.queryIntentActivities(query, 0);
        } catch (Throwable ignored) {
            return;
        }
        if (infos == null) return;

        for (ResolveInfo ri : infos) {
            if (ri == null || ri.activityInfo == null) continue;
            ActivityInfo ai = ri.activityInfo;
            String pkg = ai.packageName;
            if (pkg == null || pkg.length() == 0 || pkg.equals(selfPkg)) continue;
            if (dedup.containsKey(pkg)) continue;

            String cls = ai.name != null ? ai.name : "";
            String label;
            try {
                CharSequence cs = ri.loadLabel(pm);
                label = (cs != null && cs.length() > 0) ? cs.toString().trim() : pkg;
            } catch (Throwable ignored) {
                label = pkg;
            }
            if ("设置".equals(label)) {
                if ("com.android.tv.settings".equals(pkg)) {
                    label = "TV 设置";
                } else if ("com.android.settings".equals(pkg)) {
                    label = "原生设置";
                }
            }

            int versionCode = 0;
            try {
                PackageInfo pi = pm.getPackageInfo(pkg, 0);
                if (pi != null) {
                    versionCode = pi.versionCode;
                }
            } catch (Throwable ignored) {
            }

            dedup.put(pkg, new AppEntry(pkg, cls, label, versionCode, isTvApp));
        }
    }

    private void applyPrefs(List<AppEntry> entries) {
        List<String> pinnedList = prefs.getPinnedPackages();
        Set<String> hiddenSet = prefs.getHiddenPackages();
        for (AppEntry e : entries) {
            if (e == null) continue;
            e.isHidden = hiddenSet.contains(e.packageName);
            e.isPinned = !e.isHidden && pinnedList.contains(e.packageName);
            e.launchCount = prefs.getLaunchCount(e.packageName);
            e.lastLaunchMs = prefs.getLastLaunchMs(e.packageName);
        }
    }

    private static Map<String, Integer> buildIndexMap(List<String> list) {
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < list.size(); i++) {
            map.put(list.get(i), i);
        }
        return map;
    }

    private static int compareLabel(AppEntry a, AppEntry b) {
        String la = a.label != null ? a.label.toLowerCase(Locale.getDefault()) : "";
        String lb = b.label != null ? b.label.toLowerCase(Locale.getDefault()) : "";
        int cmp = la.compareTo(lb);
        if (cmp != 0) return cmp;
        return a.packageName.compareTo(b.packageName);
    }
}
