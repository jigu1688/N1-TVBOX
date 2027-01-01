package com.nextgen.launcher;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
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
import android.widget.Toast;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * 10-foot geek-terminal power control menu for Phicomm N1 and compatible rooted TV boxes.
 * Keeps Safe Sleep as the primary default (universal across Xiaomi/T1/third-party BT remotes)
 * while exposing Reboot, USB Boot, and two-step confirmed Deep Shutdown for T1 remote owners.
 */
public class PowerMenuDialog extends Dialog {

    private static final int SLEEP_PORT = 19999;

    private static final int COLOR_TEXT_PRIMARY = 0xFFF1F5F9;
    private static final int COLOR_TEXT_MUTED = 0xFFB8C4D4;
    private static final int COLOR_TEXT_DIM = 0xFF8B9CB3;
    private static final int COLOR_DANGER = 0xFFF87171;
    private static final int COLOR_DIVIDER = 0xFF1F2937;

    private final int mAccent;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private TextView mStatusView;
    private TextView mShutdownLabel;
    private TextView mShutdownHint;
    private boolean mShutdownArmed;

    private final Runnable mDisarmShutdown = new Runnable() {
        @Override
        public void run() {
            mShutdownArmed = false;
            if (mShutdownLabel != null) {
                mShutdownLabel.setText("深度关机");
            }
            if (mShutdownHint != null) {
                mShutdownHint.setText("仅建议原厂 T1 遥控器");
            }
        }
    };

    public PowerMenuDialog(Context context, LauncherPrefs prefs) {
        super(context, R.style.DialogOverlay);
        mAccent = prefs != null ? prefs.getAccentColor() : 0xFF38BDF8;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);

        final Context ctx = getContext();
        int padH = dp(26f);
        int padV = dp(22f);

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(padH, padV, padH, padV);
        panel.setBackground(FocusCardAnimator.makePanelBg(mAccent, 14f, ctx));
        panel.setClipChildren(false);
        panel.setClipToPadding(false);

        // Header
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("电源选项");
        title.setTextColor(COLOR_TEXT_PRIMARY);
        title.setTextSize(22f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView closeHint = new TextView(ctx);
        closeHint.setText("按返回键关闭");
        closeHint.setTextColor(COLOR_TEXT_MUTED);
        closeHint.setTextSize(13f);
        closeHint.setTypeface(Typeface.MONOSPACE);
        header.addView(closeHint);
        panel.addView(header);

        TextView sub = new TextView(ctx);
        sub.setText("日常推荐「安全休眠」，小米与原厂 T1 遥控器均可唤醒");
        sub.setTextColor(COLOR_TEXT_DIM);
        sub.setTextSize(13.5f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6f);
        subLp.bottomMargin = dp(14f);
        panel.addView(sub, subLp);

        View divider = new View(ctx);
        divider.setBackgroundColor(COLOR_DIVIDER);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1f)));
        divLp.bottomMargin = dp(14f);
        panel.addView(divider, divLp);

        // 1. Safe Sleep (primary default focus)
        View sleepBtn = addOption(panel, "安全休眠", "推荐 · 全遥控器通用", COLOR_TEXT_PRIMARY, mAccent,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        triggerSafeSleep();
                    }
                });

        // 2. Reboot
        addOption(panel, "重启系统", "重新启动盒子", COLOR_TEXT_PRIMARY, COLOR_TEXT_DIM,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        runRootPowerCmd("svc power reboot || reboot", "正在重启...");
                    }
                });

        // 3. Boot to USB (reboot update)
        addOption(panel, "U盘启动", "切换外置系统", COLOR_TEXT_PRIMARY, COLOR_TEXT_DIM,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        runRootPowerCmd("reboot update", "正在尝试从 U 盘启动...");
                    }
                });

        // 4. Deep Shutdown (two-step confirmation to avoid accidental Xiaomi reboot/lockout)
        LinearLayout shutdownRow = addOption(panel, "深度关机", "仅建议原厂 T1 遥控器", COLOR_DANGER, COLOR_DANGER,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        handleDeepShutdownClick();
                    }
                });
        mShutdownLabel = (TextView) shutdownRow.getChildAt(0);
        if (shutdownRow.getChildCount() > 1) {
            mShutdownHint = (TextView) shutdownRow.getChildAt(1);
        }

        // 5. Device Info shortcut
        addOption(panel, "设备信息", "系统版本与状态", COLOR_TEXT_MUTED, COLOR_TEXT_DIM,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openDeviceInfo();
                    }
                });

        // Status line
        mStatusView = new TextView(ctx);
        mStatusView.setTextColor(mAccent);
        mStatusView.setTextSize(13.5f);
        mStatusView.setGravity(Gravity.CENTER);
        mStatusView.setMinHeight(dp(20f));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(8f);
        panel.addView(mStatusView, statusLp);

        setContentView(panel);

        Window win = getWindow();
        if (win != null) {
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = dp(560f);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.CENTER;
            win.setAttributes(lp);
        }

        if (sleepBtn != null) {
            sleepBtn.post(new Runnable() {
                @Override
                public void run() {
                    sleepBtn.requestFocus();
                }
            });
        }
    }

    private LinearLayout addOption(LinearLayout parent,
                                   String label,
                                   String hint,
                                   int textColor,
                                   int hintColor,
                                   View.OnClickListener clickListener) {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16f), 0, dp(16f), 0);
        row.setFocusable(true);
        row.setClickable(true);
        row.setBackground(FocusCardAnimator.makeCardBg(false, mAccent, 9f, ctx));

        TextView labelView = new TextView(ctx);
        labelView.setText(label);
        labelView.setTextColor(textColor);
        labelView.setTextSize(17.5f);
        labelView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.addView(labelView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (!TextUtils.isEmpty(hint)) {
            TextView hintView = new TextView(ctx);
            hintView.setText(hint);
            hintView.setTextColor(hintColor);
            hintView.setTextSize(13f);
            row.addView(hintView);
        }

        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                FocusCardAnimator.applyFocus(v, hasFocus, mAccent, 1.02f, 9f);
            }
        });
        row.setOnClickListener(clickListener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54f));
        lp.bottomMargin = dp(10f);
        parent.addView(row, lp);
        return row;
    }

    private void handleDeepShutdownClick() {
        if (!mShutdownArmed) {
            mShutdownArmed = true;
            if (mShutdownLabel != null) {
                mShutdownLabel.setText("再次确认深度关机");
            }
            if (mShutdownHint != null) {
                mShutdownHint.setText("4 秒内再按确定");
            }
            setStatus("第三方蓝牙遥控器可能无法唤醒，请确认");
            mHandler.removeCallbacks(mDisarmShutdown);
            mHandler.postDelayed(mDisarmShutdown, 4000L);
            return;
        }
        mHandler.removeCallbacks(mDisarmShutdown);
        mShutdownArmed = false;
        runRootPowerCmd("svc power shutdown || reboot -p", "正在执行深度关机...");
    }

    private void triggerSafeSleep() {
        final Context appCtx = getContext().getApplicationContext();
        setStatus("正在进入安全休眠...");
        dismiss();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean sent = false;
                Socket sock = null;
                try {
                    sock = new Socket();
                    sock.connect(new InetSocketAddress("127.0.0.1", SLEEP_PORT), 600);
                    OutputStream os = sock.getOutputStream();
                    os.write("sleep\n".getBytes());
                    os.flush();
                    os.close();
                    sent = true;
                } catch (Throwable ignored) {
                } finally {
                    if (sock != null) {
                        try {
                            sock.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (!sent) {
                    boolean ok = execSu("sh /system/bin/do_sleep.sh || input keyevent 223");
                    if (!ok) {
                        postToast(appCtx, "未检测到休眠服务或 Root 权限");
                    }
                }
            }
        }).start();
    }

    private void runRootPowerCmd(final String cmd, final String msg) {
        final Context appCtx = getContext().getApplicationContext();
        setStatus(msg);
        mHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isShowing()) {
                    dismiss();
                }
            }
        }, 120L);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(250L);
                } catch (InterruptedException ignored) {
                }
                if (!execSu(cmd)) {
                    postToast(appCtx, "执行失败，请确认设备已获取 Root 权限");
                }
            }
        }).start();
    }

    private static boolean execSu(String cmd) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            int code = p.waitFor();
            return code == 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void openDeviceInfo() {
        Intent intent = new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            getContext().startActivity(intent);
            dismiss();
        } catch (Throwable ignored) {
            setStatus("无法打开设备信息");
        }
    }

    private void setStatus(String text) {
        if (mStatusView != null) {
            mStatusView.setText(text);
        }
    }

    private void postToast(final Context ctx, final String msg) {
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override
    protected void onStop() {
        mHandler.removeCallbacksAndMessages(null);
        super.onStop();
    }

    private int dp(float val) {
        return Math.round(FocusCardAnimator.dp(getContext(), val));
    }
}
