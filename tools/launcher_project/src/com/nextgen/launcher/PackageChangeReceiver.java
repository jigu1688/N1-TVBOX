package com.nextgen.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;

public class PackageChangeReceiver extends BroadcastReceiver {
    private final Runnable onChanged;

    public PackageChangeReceiver() {
        this(null);
    }

    public PackageChangeReceiver(Runnable onChanged) {
        this.onChanged = onChanged;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (action == null) return;

        if (Intent.ACTION_PACKAGE_REMOVED.equals(action)
                && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
            return;
        }

        if (Intent.ACTION_PACKAGE_REMOVED.equals(action)
                || Intent.ACTION_PACKAGE_REPLACED.equals(action)) {
            Uri data = intent.getData();
            if (data != null && context != null) {
                String pkg = data.getSchemeSpecificPart();
                if (pkg != null && pkg.length() > 0) {
                    IconCache.get(context).removePackage(pkg);
                }
            }
        }

        if (onChanged != null) {
            onChanged.run();
        }
    }

    public static IntentFilter createFilter() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        return filter;
    }
}
