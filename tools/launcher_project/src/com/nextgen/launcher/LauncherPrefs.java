package com.nextgen.launcher;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class LauncherPrefs {
    public static final int MAX_PINNED = 6;
    public static final int MIN_COLUMNS = 5;
    public static final int MAX_COLUMNS = 7;
    public static final int DEFAULT_COLUMNS = 6;
    public static final int DEFAULT_SCREENSAVER_MIN = 10;

    public static final int SS_STYLE_FLIP = 0;
    public static final int SS_STYLE_ANALOG = 1;
    public static final int SS_STYLE_MINIMAL = 2;
    public static final int SS_STYLE_COUNT = 3;

    public static final int ACCENT_ICE_CYAN = 0xFF38BDF8;
    public static final int ACCENT_EMERALD = 0xFF34D399;
    public static final int ACCENT_AMBER = 0xFFFBBF24;

    private static final int[] ACCENT_COLORS = {
            ACCENT_ICE_CYAN,
            ACCENT_EMERALD,
            ACCENT_AMBER
    };

    private static final String PREFS_NAME = "nextgen_launcher_prefs";

    private static final String KEY_PINNED = "pinned_packages";
    private static final String KEY_PINS_INITIALIZED = "pins_initialized";
    private static final String KEY_HIDDEN = "hidden_packages";
    private static final String KEY_SORT_ORDER = "sort_order";
    private static final String KEY_COLUMNS = "columns";
    private static final String KEY_ACCENT_INDEX = "accent_index";
    private static final String KEY_SCREENSAVER_MIN = "screensaver_timeout_min";
    private static final String KEY_SCREENSAVER_STYLE = "screensaver_style";
    private static final String KEY_SHOW_HINTS = "show_hints";
    private static final String KEY_SHOW_CPU_FREQ = "show_cpu_freq";
    private static final String KEY_SHOW_SECONDS = "show_seconds";
    private static final String KEY_LAST_FOCUSED = "last_focused_pkg";
    private static final String KEY_APP_CACHE = "app_cache_json";
    private static final String KEY_LAUNCH_COUNT_PREFIX = "lc_";
    private static final String KEY_LAST_LAUNCH_PREFIX = "ll_";

    private static final String[] DEFAULT_PIN_KEYWORDS = {
            "orion",
            "kodi",
            "selene",
            "mxtech",
            "mxplayer",
            "webpush",
            "xiaobai",
            "file",
            "terminal",
            "reboot"
    };

    private final SharedPreferences prefs;

    public LauncherPrefs(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public List<String> getPinnedPackages() {
        return readStringList(KEY_PINNED);
    }

    public void setPinnedPackages(List<String> pkgs) {
        List<String> clean = new ArrayList<>();
        if (pkgs != null) {
            for (String p : pkgs) {
                if (p == null || p.length() == 0) continue;
                if (!clean.contains(p)) {
                    clean.add(p);
                    if (clean.size() >= MAX_PINNED) break;
                }
            }
        }
        prefs.edit()
                .putString(KEY_PINNED, toJsonArrayString(clean))
                .putBoolean(KEY_PINS_INITIALIZED, true)
                .apply();
    }

    public boolean isPinned(String pkg) {
        if (pkg == null) return false;
        return getPinnedPackages().contains(pkg);
    }

    public boolean togglePin(String pkg) {
        if (pkg == null || pkg.length() == 0) return false;
        List<String> pinned = getPinnedPackages();
        if (pinned.contains(pkg)) {
            pinned.remove(pkg);
            setPinnedPackages(pinned);
            return false;
        }
        if (pinned.size() >= MAX_PINNED) {
            return false;
        }
        pinned.add(pkg);
        setPinnedPackages(pinned);
        return true;
    }

    public void seedDefaultPinsIfNeeded(List<AppEntry> all) {
        if (prefs.getBoolean(KEY_PINS_INITIALIZED, false)) {
            return;
        }
        if (all == null || all.isEmpty()) {
            return;
        }
        List<String> seeded = new ArrayList<>();
        Set<String> hidden = getHiddenPackages();
        for (String keyword : DEFAULT_PIN_KEYWORDS) {
            if (seeded.size() >= 5) break;
            for (AppEntry entry : all) {
                if (seeded.size() >= 5) break;
                if (entry == null || hidden.contains(entry.packageName)) continue;
                if (seeded.contains(entry.packageName)) continue;
                String lowerPkg = entry.packageName.toLowerCase(Locale.US);
                if (lowerPkg.contains(keyword)) {
                    seeded.add(entry.packageName);
                }
            }
        }
        if (seeded.isEmpty()) {
            for (AppEntry entry : all) {
                if (seeded.size() >= 4) break;
                if (entry == null || hidden.contains(entry.packageName)) continue;
                if (entry.isTvApp && !seeded.contains(entry.packageName)) {
                    seeded.add(entry.packageName);
                }
            }
        }
        if (seeded.isEmpty()) {
            for (AppEntry entry : all) {
                if (seeded.size() >= 4) break;
                if (entry == null || hidden.contains(entry.packageName)) continue;
                if (!seeded.contains(entry.packageName)) {
                    seeded.add(entry.packageName);
                }
            }
        }
        setPinnedPackages(seeded);
    }

    public Set<String> getHiddenPackages() {
        List<String> list = readStringList(KEY_HIDDEN);
        return new LinkedHashSet<>(list);
    }

    public void setHiddenPackages(Set<String> pkgs) {
        List<String> clean = new ArrayList<>();
        if (pkgs != null) {
            for (String p : pkgs) {
                if (p != null && p.length() > 0 && !clean.contains(p)) {
                    clean.add(p);
                }
            }
        }
        prefs.edit().putString(KEY_HIDDEN, toJsonArrayString(clean)).apply();
    }

    public void setHidden(String pkg, boolean hidden) {
        if (pkg == null || pkg.length() == 0) return;
        Set<String> set = getHiddenPackages();
        if (hidden) {
            set.add(pkg);
            List<String> pinned = getPinnedPackages();
            if (pinned.remove(pkg)) {
                setPinnedPackages(pinned);
            }
        } else {
            set.remove(pkg);
        }
        setHiddenPackages(set);
    }

    public List<String> getSortOrder() {
        return readStringList(KEY_SORT_ORDER);
    }

    public void setSortOrder(List<String> pkgs) {
        List<String> clean = new ArrayList<>();
        if (pkgs != null) {
            for (String p : pkgs) {
                if (p != null && p.length() > 0 && !clean.contains(p)) {
                    clean.add(p);
                }
            }
        }
        prefs.edit().putString(KEY_SORT_ORDER, toJsonArrayString(clean)).apply();
    }

    public void movePinned(String pkg, int delta) {
        if (pkg == null || delta == 0) return;
        List<String> pinned = getPinnedPackages();
        int idx = pinned.indexOf(pkg);
        if (idx < 0) return;
        int target = Math.max(0, Math.min(pinned.size() - 1, idx + delta));
        if (target == idx) return;
        pinned.remove(idx);
        pinned.add(target, pkg);
        setPinnedPackages(pinned);
    }

    public void moveInOrder(String pkg, int delta, List<String> currentOrder) {
        if (pkg == null || delta == 0) return;
        List<String> order = new ArrayList<>();
        if (currentOrder != null && !currentOrder.isEmpty()) {
            for (String p : currentOrder) {
                if (p != null && p.length() > 0 && !order.contains(p)) {
                    order.add(p);
                }
            }
        } else {
            order.addAll(getSortOrder());
        }
        int idx = order.indexOf(pkg);
        if (idx < 0) return;
        int target = Math.max(0, Math.min(order.size() - 1, idx + delta));
        if (target == idx) return;
        order.remove(idx);
        order.add(target, pkg);
        setSortOrder(order);
    }

    public int getColumns() {
        int cols = prefs.getInt(KEY_COLUMNS, DEFAULT_COLUMNS);
        return Math.max(MIN_COLUMNS, Math.min(MAX_COLUMNS, cols));
    }

    public void setColumns(int cols) {
        int clamped = Math.max(MIN_COLUMNS, Math.min(MAX_COLUMNS, cols));
        prefs.edit().putInt(KEY_COLUMNS, clamped).apply();
    }

    public int getAccentIndex() {
        int idx = prefs.getInt(KEY_ACCENT_INDEX, 0);
        if (idx < 0 || idx >= ACCENT_COLORS.length) return 0;
        return idx;
    }

    public void setAccentIndex(int idx) {
        int clamped = (idx < 0 || idx >= ACCENT_COLORS.length) ? 0 : idx;
        prefs.edit().putInt(KEY_ACCENT_INDEX, clamped).apply();
    }

    public int getAccentColor() {
        return ACCENT_COLORS[getAccentIndex()];
    }

    public int getScreensaverTimeoutMin() {
        int val = prefs.getInt(KEY_SCREENSAVER_MIN, DEFAULT_SCREENSAVER_MIN);
        if (val == 0 || val == 5 || val == 10 || val == 30) {
            return val;
        }
        return DEFAULT_SCREENSAVER_MIN;
    }

    public void setScreensaverTimeoutMin(int min) {
        int valid = (min == 0 || min == 5 || min == 10 || min == 30) ? min : DEFAULT_SCREENSAVER_MIN;
        prefs.edit().putInt(KEY_SCREENSAVER_MIN, valid).apply();
    }

    public int getScreensaverStyle() {
        int val = prefs.getInt(KEY_SCREENSAVER_STYLE, SS_STYLE_FLIP);
        if (val < 0 || val >= SS_STYLE_COUNT) return SS_STYLE_FLIP;
        return val;
    }

    public void setScreensaverStyle(int style) {
        int valid = (style < 0 || style >= SS_STYLE_COUNT) ? SS_STYLE_FLIP : style;
        prefs.edit().putInt(KEY_SCREENSAVER_STYLE, valid).apply();
    }

    public boolean isShowHints() {
        return prefs.getBoolean(KEY_SHOW_HINTS, true);
    }

    public void setShowHints(boolean show) {
        prefs.edit().putBoolean(KEY_SHOW_HINTS, show).apply();
    }

    public boolean isShowCpuFreq() {
        return prefs.getBoolean(KEY_SHOW_CPU_FREQ, false);
    }

    public void setShowCpuFreq(boolean show) {
        prefs.edit().putBoolean(KEY_SHOW_CPU_FREQ, show).apply();
    }

    public boolean isShowSeconds() {
        return prefs.getBoolean(KEY_SHOW_SECONDS, true);
    }

    public void setShowSeconds(boolean show) {
        prefs.edit().putBoolean(KEY_SHOW_SECONDS, show).apply();
    }

    public void recordLaunch(String pkg) {
        if (pkg == null || pkg.length() == 0) return;
        int count = getLaunchCount(pkg) + 1;
        prefs.edit()
                .putInt(KEY_LAUNCH_COUNT_PREFIX + pkg, count)
                .putLong(KEY_LAST_LAUNCH_PREFIX + pkg, System.currentTimeMillis())
                .putString(KEY_LAST_FOCUSED, pkg)
                .apply();
    }

    public int getLaunchCount(String pkg) {
        if (pkg == null || pkg.length() == 0) return 0;
        return prefs.getInt(KEY_LAUNCH_COUNT_PREFIX + pkg, 0);
    }

    public long getLastLaunchMs(String pkg) {
        if (pkg == null || pkg.length() == 0) return 0L;
        return prefs.getLong(KEY_LAST_LAUNCH_PREFIX + pkg, 0L);
    }

    public String getLastFocusedPkg() {
        return prefs.getString(KEY_LAST_FOCUSED, "");
    }

    public void setLastFocusedPkg(String pkg) {
        prefs.edit().putString(KEY_LAST_FOCUSED, pkg != null ? pkg : "").apply();
    }

    public void saveAppCache(List<AppEntry> entries) {
        JSONArray arr = new JSONArray();
        if (entries != null) {
            for (AppEntry e : entries) {
                if (e == null) continue;
                try {
                    JSONObject o = new JSONObject();
                    o.put("p", e.packageName);
                    o.put("c", e.className);
                    o.put("l", e.label);
                    o.put("v", e.versionCode);
                    o.put("t", e.isTvApp);
                    arr.put(o);
                } catch (JSONException ignored) {
                }
            }
        }
        prefs.edit().putString(KEY_APP_CACHE, arr.toString()).apply();
    }

    public List<AppEntry> loadAppCache() {
        List<AppEntry> result = new ArrayList<>();
        String raw = prefs.getString(KEY_APP_CACHE, null);
        if (raw == null || raw.length() == 0) {
            return result;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String pkg = o.optString("p", "");
                String cls = o.optString("c", "");
                String label = o.optString("l", pkg);
                int ver = o.optInt("v", 0);
                boolean isTv = o.optBoolean("t", false);
                if (pkg.length() > 0) {
                    result.add(new AppEntry(pkg, cls, label, ver, isTv));
                }
            }
        } catch (JSONException ignored) {
        }
        return result;
    }

    private List<String> readStringList(String key) {
        List<String> list = new ArrayList<>();
        String raw = prefs.getString(key, null);
        if (raw == null || raw.length() == 0) {
            return list;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String val = arr.optString(i, "");
                if (val.length() > 0 && !list.contains(val)) {
                    list.add(val);
                }
            }
        } catch (JSONException ignored) {
        }
        return list;
    }

    private static String toJsonArrayString(List<String> list) {
        JSONArray arr = new JSONArray();
        for (String s : list) {
            arr.put(s);
        }
        return arr.toString();
    }
}
