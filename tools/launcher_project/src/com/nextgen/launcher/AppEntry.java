package com.nextgen.launcher;

public class AppEntry {
    public final String packageName;
    public final String className;
    public final String label;
    public final int versionCode;
    public final boolean isTvApp;

    public boolean isPinned;
    public boolean isHidden;
    public int sortOrder;
    public int launchCount;
    public long lastLaunchMs;

    public AppEntry(String packageName, String className, String label, int versionCode, boolean isTvApp) {
        this.packageName = packageName != null ? packageName : "";
        this.className = className != null ? className : "";
        this.label = (label != null && label.length() > 0) ? label : this.packageName;
        this.versionCode = versionCode;
        this.isTvApp = isTvApp;
    }

    public AppEntry(String packageName, String className, String label, int versionCode, boolean isTvApp,
                    boolean isPinned, boolean isHidden, int sortOrder, int launchCount, long lastLaunchMs) {
        this(packageName, className, label, versionCode, isTvApp);
        this.isPinned = isPinned;
        this.isHidden = isHidden;
        this.sortOrder = sortOrder;
        this.launchCount = launchCount;
        this.lastLaunchMs = lastLaunchMs;
    }
}
