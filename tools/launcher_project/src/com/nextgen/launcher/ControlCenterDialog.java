package com.nextgen.launcher;

import android.app.ActivityManager;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Interactive Control Center overlay with system shortcuts, RAM cleaner, and live prefs chips.
 */
public class ControlCenterDialog extends Dialog {

    public interface Listener {
        void onColumnsChanged(int cols);
        void onAccentChanged(int accentColor);
        void onPrefsChanged();
        void onOpenHiddenApps();
        void onDismissed();
    }

    private static final String PKG_WEBPUSH = "com.nextgen.webpush";
    private static final String PKG_PHICOMM_SETTINGS = "com.phicomm.tvsettings";
    private static final String[] ACCENT_NAMES = new String[]{"冰青", "翡翠", "琥珀"};
    private static final String[] SS_STYLE_NAMES = new String[]{"翻页钟", "表盘钟", "极简数字"};
    private static final int[] SCREENSAVER_OPTIONS = new int[]{0, 5, 10, 30};

    private static final int COLOR_TEXT_PRIMARY = 0xFFF1F5F9;
    private static final int COLOR_TEXT_MUTED = 0xFFB8C4D4;
    private static final int COLOR_PILL_FILL = 0xFF121721;
    private static final int COLOR_PILL_STROKE = 0xFF283548;

    private final LauncherPrefs mPrefs;
    private final Listener mListener;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private LinearLayout mRoot;
    private TextView mSubtitle;
    private LinearLayout mPrefsSection;
    private TextView mStatusToast;

    private View mTileNet;
    private View mTileBt;
    private View mTileWebpush;
    private View mTileClean;
    private View mTilePrefs;
    private View mTileSettings;

    private TextView mChipCols;
    private TextView mChipAccent;
    private TextView mChipScreensaver;
    private TextView mChipSsStyle;
    private TextView mChipHints;
    private TextView mChipCpuFreq;
    private TextView mChipSeconds;
    private TextView mChipHidden;
    private TextView mChipPower;

    private int mAccentColor;
    private boolean mCleaning;
    private boolean mDismissed;

    public ControlCenterDialog(Context context, LauncherPrefs prefs, Listener listener) {
        super(context, R.style.DialogOverlay);
        mPrefs = prefs;
        mListener = listener;
        mAccentColor = prefs.getAccentColor();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);

        setContentView(R.layout.dialog_control_center);

        Window win = getWindow();
        if (win != null) {
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = getContext().getResources().getDimensionPixelSize(R.dimen.cc_dialog_width);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.CENTER;
            win.setAttributes(lp);
        }

        mRoot = findViewById(R.id.cc_root);
        mSubtitle = findViewById(R.id.cc_subtitle);
        mPrefsSection = findViewById(R.id.cc_prefs_section);
        mStatusToast = findViewById(R.id.cc_status_toast);

        mTileNet = findViewById(R.id.cc_tile_net);
        mTileBt = findViewById(R.id.cc_tile_bt);
        mTileWebpush = findViewById(R.id.cc_tile_webpush);
        mTileClean = findViewById(R.id.cc_tile_clean);
        mTilePrefs = findViewById(R.id.cc_tile_prefs);
        mTileSettings = findViewById(R.id.cc_tile_settings);

        mChipCols = findViewById(R.id.cc_chip_cols);
        mChipAccent = findViewById(R.id.cc_chip_accent);
        mChipScreensaver = findViewById(R.id.cc_chip_screensaver);
        mChipSsStyle = findViewById(R.id.cc_chip_ss_style);
        mChipHints = findViewById(R.id.cc_chip_hints);
        mChipCpuFreq = findViewById(R.id.cc_chip_cpufreq);
        mChipSeconds = findViewById(R.id.cc_chip_seconds);
        mChipHidden = findViewById(R.id.cc_chip_hidden);
        mChipPower = findViewById(R.id.cc_chip_power);

        applyPanelStyling();
        wireTiles();
        wireChips();
        refreshChips();
        loadSubtitleAsync();

        setOnDismissListener(new OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                mDismissed = true;
                mHandler.removeCallbacksAndMessages(null);
                if (mListener != null) {
                    mListener.onDismissed();
                }
            }
        });

        if (mTileNet != null) {
            mTileNet.post(new Runnable() {
                @Override
                public void run() {
                    if (mTileNet != null) {
                        mTileNet.requestFocus();
                    }
                }
            });
        }
    }

    private void applyPanelStyling() {
        if (mRoot != null) {
            mRoot.setBackground(FocusCardAnimator.makePanelBg(mAccentColor, 14f, getContext()));
            mRoot.setClipChildren(false);
            mRoot.setClipToPadding(false);
        }
        styleTileNormal(mTileNet);
        styleTileNormal(mTileBt);
        styleTileNormal(mTileWebpush);
        styleTileNormal(mTileClean);
        styleTileNormal(mTilePrefs);
        styleTileNormal(mTileSettings);

        styleChipNormal(mChipCols);
        styleChipNormal(mChipAccent);
        styleChipNormal(mChipScreensaver);
        styleChipNormal(mChipSsStyle);
        styleChipNormal(mChipHints);
        styleChipNormal(mChipCpuFreq);
        styleChipNormal(mChipSeconds);
        styleChipNormal(mChipHidden);
        styleChipNormal(mChipPower);
    }

    private void styleTileNormal(View v) {
        if (v == null) {
            return;
        }
        boolean focused = v.hasFocus();
        v.setBackground(FocusCardAnimator.makeCardBg(focused, mAccentColor, 10f, getContext()));
    }

    private void styleChipNormal(TextView chip) {
        if (chip == null) {
            return;
        }
        boolean focused = chip.hasFocus();
        if (focused) {
            chip.setBackground(FocusCardAnimator.makePillBg(0xFF182233, mAccentColor, 1.5f, 8f, getContext()));
            chip.setTextColor(COLOR_TEXT_PRIMARY);
        } else {
            chip.setBackground(FocusCardAnimator.makePillBg(COLOR_PILL_FILL, COLOR_PILL_STROKE, 1f, 8f, getContext()));
            chip.setTextColor(COLOR_TEXT_MUTED);
        }
    }

    private void wireTiles() {
        wireTileFocus(mTileNet);
        wireTileFocus(mTileBt);
        wireTileFocus(mTileWebpush);
        wireTileFocus(mTileClean);
        wireTileFocus(mTilePrefs);
        wireTileFocus(mTileSettings);

        if (mTileNet != null) {
            mTileNet.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openNetworkSettings();
                }
            });
        }
        if (mTileBt != null) {
            mTileBt.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchFirstAvailable(new Intent[]{
                            new Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                            new Intent(Settings.ACTION_SETTINGS)
                    }, "无法打开蓝牙设置");
                }
            });
        }
        if (mTileWebpush != null) {
            mTileWebpush.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openWebPush();
                }
            });
        }
        if (mTileClean != null) {
            mTileClean.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    runMemoryClean();
                }
            });
        }
        if (mTilePrefs != null) {
            mTilePrefs.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    togglePrefsSection();
                }
            });
        }
        if (mTileSettings != null) {
            mTileSettings.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchFirstAvailable(new Intent[]{
                            new Intent(Settings.ACTION_SETTINGS)
                    }, "无法打开系统设置");
                }
            });
        }
    }

    private void wireTileFocus(View tile) {
        if (tile == null) {
            return;
        }
        tile.setFocusable(true);
        tile.setClickable(true);
        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                FocusCardAnimator.applyFocus(v, hasFocus, mAccentColor, 1.04f, 10f);
            }
        });
    }

    private void wireChips() {
        wireChipFocus(mChipCols);
        wireChipFocus(mChipAccent);
        wireChipFocus(mChipScreensaver);
        wireChipFocus(mChipSsStyle);
        wireChipFocus(mChipHints);
        wireChipFocus(mChipCpuFreq);
        wireChipFocus(mChipSeconds);
        wireChipFocus(mChipHidden);
        wireChipFocus(mChipPower);

        if (mChipCols != null) {
            mChipCols.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int cols = mPrefs.getColumns();
                    int next = (cols == 5) ? 6 : (cols == 6 ? 7 : 5);
                    mPrefs.setColumns(next);
                    refreshChips();
                    showStatus("网格列数已切换为 " + next + " 列");
                    if (mListener != null) {
                        mListener.onColumnsChanged(next);
                    }
                }
            });
        }

        if (mChipAccent != null) {
            mChipAccent.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int nextIdx = (mPrefs.getAccentIndex() + 1) % ACCENT_NAMES.length;
                    mPrefs.setAccentIndex(nextIdx);
                    mAccentColor = mPrefs.getAccentColor();
                    applyPanelStyling();
                    refreshChips();
                    showStatus("主题强调色: " + ACCENT_NAMES[nextIdx]);
                    if (mListener != null) {
                        mListener.onAccentChanged(mAccentColor);
                    }
                }
            });
        }

        if (mChipScreensaver != null) {
            mChipScreensaver.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int cur = mPrefs.getScreensaverTimeoutMin();
                    int next = SCREENSAVER_OPTIONS[0];
                    for (int i = 0; i < SCREENSAVER_OPTIONS.length; i++) {
                        if (SCREENSAVER_OPTIONS[i] == cur) {
                            next = SCREENSAVER_OPTIONS[(i + 1) % SCREENSAVER_OPTIONS.length];
                            break;
                        }
                    }
                    mPrefs.setScreensaverTimeoutMin(next);
                    refreshChips();
                    showStatus(next == 0 ? "自动屏保已关闭" : ("空闲 " + next + " 分钟后进入屏保"));
                    if (mListener != null) {
                        mListener.onPrefsChanged();
                    }
                }
            });
        }

        if (mChipSsStyle != null) {
            mChipSsStyle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int next = (mPrefs.getScreensaverStyle() + 1) % LauncherPrefs.SS_STYLE_COUNT;
                    mPrefs.setScreensaverStyle(next);
                    refreshChips();
                    showStatus("屏保样式: " + SS_STYLE_NAMES[next] + "（屏保内按 ← → 也可切换）");
                }
            });
        }

        if (mChipHints != null) {
            mChipHints.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean next = !mPrefs.isShowHints();
                    mPrefs.setShowHints(next);
                    refreshChips();
                    showStatus("底部按键提示: " + (next ? "开" : "关"));
                    if (mListener != null) {
                        mListener.onPrefsChanged();
                    }
                }
            });
        }

        if (mChipCpuFreq != null) {
            mChipCpuFreq.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean next = !mPrefs.isShowCpuFreq();
                    mPrefs.setShowCpuFreq(next);
                    refreshChips();
                    showStatus("状态栏 CPU 主频: " + (next ? "开" : "关"));
                    if (mListener != null) {
                        mListener.onPrefsChanged();
                    }
                }
            });
        }

        if (mChipSeconds != null) {
            mChipSeconds.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean next = !mPrefs.isShowSeconds();
                    mPrefs.setShowSeconds(next);
                    refreshChips();
                    showStatus("状态栏时钟秒数: " + (next ? "开" : "关"));
                    if (mListener != null) {
                        mListener.onPrefsChanged();
                    }
                }
            });
        }

        if (mChipHidden != null) {
            mChipHidden.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (mListener != null) {
                        mListener.onOpenHiddenApps();
                    }
                }
            });
        }

        if (mChipPower != null) {
            mChipPower.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openPowerOrDeviceSettings();
                }
            });
        }
    }

    private void wireChipFocus(TextView chip) {
        if (chip == null) {
            return;
        }
        chip.setFocusable(true);
        chip.setClickable(true);
        chip.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                styleChipNormal((TextView) v);
                v.animate().scaleX(hasFocus ? 1.04f : 1f).scaleY(hasFocus ? 1.04f : 1f).setDuration(110L).start();
            }
        });
    }

    public void refreshChips() {
        if (mChipCols != null) {
            mChipCols.setText("网格列数: " + mPrefs.getColumns());
        }
        if (mChipAccent != null) {
            int idx = mPrefs.getAccentIndex();
            String name = (idx >= 0 && idx < ACCENT_NAMES.length) ? ACCENT_NAMES[idx] : ACCENT_NAMES[0];
            mChipAccent.setText("强调色: " + name);
        }
        if (mChipScreensaver != null) {
            int min = mPrefs.getScreensaverTimeoutMin();
            mChipScreensaver.setText(min <= 0 ? "屏保: 关闭" : ("屏保: " + min + "分钟"));
        }
        if (mChipSsStyle != null) {
            int st = mPrefs.getScreensaverStyle();
            String sName = (st >= 0 && st < SS_STYLE_NAMES.length) ? SS_STYLE_NAMES[st] : SS_STYLE_NAMES[0];
            mChipSsStyle.setText("屏保样式: " + sName);
        }
        if (mChipSsStyle != null) {
            mChipSsStyle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int next = (mPrefs.getScreensaverStyle() + 1) % LauncherPrefs.SS_STYLE_COUNT;
                    mPrefs.setScreensaverStyle(next);
                    refreshChips();
                    showStatus("屏保样式: " + SS_STYLE_NAMES[next] + "（屏保内按 ← → 也可切换）");
                }
            });
        }

        if (mChipHints != null) {
            mChipHints.setText("底部提示: " + (mPrefs.isShowHints() ? "开" : "关"));
        }
        if (mChipCpuFreq != null) {
            mChipCpuFreq.setText("CPU主频: " + (mPrefs.isShowCpuFreq() ? "开" : "关"));
        }
        if (mChipSeconds != null) {
            mChipSeconds.setText("时钟秒数: " + (mPrefs.isShowSeconds() ? "开" : "关"));
        }
        if (mChipHidden != null) {
            int hiddenCount = mPrefs.getHiddenPackages().size();
            mChipHidden.setText("已隐藏应用 (" + hiddenCount + ")");
        }
        if (mChipPower != null) {
            mChipPower.setText("电源 / 设备信息");
        }
    }

    private void togglePrefsSection() {
        if (mPrefsSection == null) {
            return;
        }
        boolean showing = mPrefsSection.getVisibility() == View.VISIBLE;
        if (showing) {
            mPrefsSection.setVisibility(View.GONE);
            showStatus("已收起桌面设置");
        } else {
            refreshChips();
            mPrefsSection.setVisibility(View.VISIBLE);
            showStatus("已展开桌面设置 · 点击选项实时生效");
            if (mChipCols != null) {
                mChipCols.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mChipCols != null) {
                            mChipCols.requestFocus();
                        }
                    }
                });
            }
        }
    }

    private void openNetworkSettings() {
        Intent phicommWifi = new Intent();
        phicommWifi.setClassName(PKG_PHICOMM_SETTINGS, PKG_PHICOMM_SETTINGS + ".wifi.WifiActivity");
        launchFirstAvailable(new Intent[]{
                new Intent(Settings.ACTION_WIFI_SETTINGS),
                phicommWifi,
                new Intent(Settings.ACTION_WIRELESS_SETTINGS),
                new Intent(Settings.ACTION_SETTINGS)
        }, "无法打开网络设置");
    }

    private void openWebPush() {
        PackageManager pm = getContext().getPackageManager();
        Intent intent = pm.getLeanbackLaunchIntentForPackage(PKG_WEBPUSH);
        if (intent == null) {
            intent = pm.getLaunchIntentForPackage(PKG_WEBPUSH);
        }
        if (intent == null) {
            showStatus("未安装隔空传装 (" + PKG_WEBPUSH + ")");
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            getContext().startActivity(intent);
            dismiss();
        } catch (Throwable ignored) {
            showStatus("隔空传装启动失败");
        }
    }

    private void openPowerOrDeviceSettings() {
        PackageManager pm = getContext().getPackageManager();
        Intent n1Intent = pm.getLaunchIntentForPackage(PKG_PHICOMM_SETTINGS);
        if (n1Intent == null) {
            n1Intent = pm.getLeanbackLaunchIntentForPackage(PKG_PHICOMM_SETTINGS);
        }
        if (n1Intent != null) {
            n1Intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                getContext().startActivity(n1Intent);
                dismiss();
                return;
            } catch (Throwable ignored) {
            }
        }
        launchFirstAvailable(new Intent[]{
                new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
                new Intent(Settings.ACTION_SETTINGS)
        }, "无法打开电源/设备设置");
    }

    private void launchFirstAvailable(Intent[] candidates, String failMsg) {
        Context ctx = getContext();
        PackageManager pm = ctx.getPackageManager();
        for (int i = 0; i < candidates.length; i++) {
            Intent intent = candidates[i];
            if (intent == null) {
                continue;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ResolveInfo info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (info == null) {
                continue;
            }
            try {
                ctx.startActivity(intent);
                dismiss();
                return;
            } catch (Throwable ignored) {
            }
        }
        showStatus(failMsg);
    }

    private void runMemoryClean() {
        if (mCleaning) {
            return;
        }
        mCleaning = true;
        showStatus("正在扫描并清理后台进程...");

        final Context appCtx = getContext().getApplicationContext();
        final String selfPkg = appCtx.getPackageName();

        new Thread(new Runnable() {
            @Override
            public void run() {
                ActivityManager am = (ActivityManager) appCtx.getSystemService(Context.ACTIVITY_SERVICE);
                long beforeFreeMb = readFreeRamMb(am);
                int killedCount = 0;

                if (am != null) {
                    String homePkg = resolveHomePackage(appCtx);
                    Set<String> targetPkgs = new HashSet<String>();
                    try {
                        List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
                        if (procs != null) {
                            for (int i = 0; i < procs.size(); i++) {
                                ActivityManager.RunningAppProcessInfo p = procs.get(i);
                                if (p == null || p.pkgList == null) {
                                    continue;
                                }
                                // Skip foreground/persistent core processes.
                                if (p.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE) {
                                    continue;
                                }
                                for (int j = 0; j < p.pkgList.length; j++) {
                                    String pkg = p.pkgList[j];
                                    if (TextUtils.isEmpty(pkg)
                                            || selfPkg.equals(pkg)
                                            || "android".equals(pkg)
                                            || "com.android.systemui".equals(pkg)
                                            || pkg.equals(homePkg)) {
                                        continue;
                                    }
                                    targetPkgs.add(pkg);
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }

                    for (String pkg : targetPkgs) {
                        try {
                            am.killBackgroundProcesses(pkg);
                            killedCount++;
                        } catch (Throwable ignored) {
                        }
                    }
                }

                try {
                    IconCache.get(appCtx).evictMemory();
                } catch (Throwable ignored) {
                }
                System.gc();

                try {
                    Thread.sleep(240L);
                } catch (InterruptedException ignored) {
                }

                final long afterFreeMb = readFreeRamMb(am);
                final long deltaMb = afterFreeMb - beforeFreeMb;
                final int finalKilled = killedCount;
                final SysInfoReader.Snapshot snap = SysInfoReader.read(appCtx);

                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        mCleaning = false;
                        if (mDismissed || !isShowing()) {
                            return;
                        }
                        String msg;
                        if (deltaMb > 0) {
                            msg = "已清理 " + finalKilled + " 个后台进程 · 可用内存 +" + deltaMb + " MB / 当前 " + afterFreeMb + " MB";
                        } else {
                            msg = "已清理 " + finalKilled + " 个后台进程 · 缓存已释放 · 当前可用 " + afterFreeMb + " MB";
                        }
                        showStatus(msg);
                        updateSubtitle(snap);
                    }
                });
            }
        }).start();
    }

    private long readFreeRamMb(ActivityManager am) {
        if (am == null) {
            return 0L;
        }
        try {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.availMem / (1024L * 1024L);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private String resolveHomePackage(Context ctx) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = ctx.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (info != null && info.activityInfo != null) {
                return info.activityInfo.packageName;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void loadSubtitleAsync() {
        final Context appCtx = getContext().getApplicationContext();
        if (mSubtitle != null) {
            mSubtitle.setText("正在读取系统状态...");
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final SysInfoReader.Snapshot snap = SysInfoReader.read(appCtx);
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mDismissed || !isShowing()) {
                            return;
                        }
                        updateSubtitle(snap);
                    }
                });
            }
        }).start();
    }

    private void updateSubtitle(SysInfoReader.Snapshot snap) {
        if (mSubtitle == null || snap == null) {
            return;
        }
        String freeGb = String.format(Locale.US, "%.1fG", snap.ramFreeMb / 1024.0f);
        String ipText = TextUtils.isEmpty(snap.ip) ? "离线" : snap.ip;
        String uptimeText = TextUtils.isEmpty(snap.uptime) ? "--" : snap.uptime;
        String line = "CPU " + (snap.cpuTempC > 0 ? (snap.cpuTempC + "°C") : "--")
                + " · RAM " + snap.ramUsedPct + "% (" + freeGb + " 可用)"
                + " · 运行 " + uptimeText
                + " · " + ipText;
        mSubtitle.setText(line);
    }

    private void showStatus(String msg) {
        if (mStatusToast != null) {
            mStatusToast.setText(msg);
            mStatusToast.setVisibility(View.VISIBLE);
        }
    }

    private int dp(float val) {
        return Math.round(FocusCardAnimator.dp(getContext(), val));
    }
}
