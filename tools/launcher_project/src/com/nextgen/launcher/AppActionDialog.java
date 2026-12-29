package com.nextgen.launcher;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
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

/**
 * Clean geek-terminal overlay for per-app management actions.
 */
public class AppActionDialog extends Dialog {

    public interface Listener {
        void onLaunch(AppEntry entry);
        void onTogglePin(AppEntry entry);
        void onMove(AppEntry entry, int delta);
        void onHide(AppEntry entry);
        void onDismissed();
    }

    private static final int COLOR_TEXT_PRIMARY = 0xFFF1F5F9;
    private static final int COLOR_TEXT_MUTED = 0xFFB8C4D4;
    private static final int COLOR_TEXT_DIM = 0xFF8B9CB3;
    private static final int COLOR_DANGER = 0xFFF87171;
    private static final int COLOR_DIVIDER = 0xFF1F2937;

    private final AppEntry mEntry;
    private final LauncherPrefs mPrefs;
    private final Listener mListener;
    private final int mAccent;
    private View mFirstFocusView;

    public AppActionDialog(Context context, AppEntry entry, LauncherPrefs prefs, Listener listener) {
        super(context, R.style.DialogOverlay);
        mEntry = entry;
        mPrefs = prefs;
        mListener = listener;
        mAccent = prefs.getAccentColor();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);

        Context ctx = getContext();
        int padH = dp(24f);
        int padV = dp(20f);

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(padH, padV, padH, padV);
        panel.setBackground(FocusCardAnimator.makePanelBg(mAccent, 14f, ctx));
        panel.setClipChildren(false);
        panel.setClipToPadding(false);

        // Header: app label + tag
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText(mEntry.label);
        title.setTextColor(COLOR_TEXT_PRIMARY);
        title.setTextSize(24f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleRow.addView(title, titleLp);

        TextView badge = new TextView(ctx);
        badge.setText(mEntry.isTvApp ? "TV 应用" : "侧载应用");
        badge.setTextColor(mAccent);
        badge.setTextSize(12f);
        badge.setTypeface(Typeface.MONOSPACE);
        badge.setPadding(dp(10f), dp(4f), dp(10f), dp(4f));
        badge.setBackground(FocusCardAnimator.makePillBg(0xFF0F172A, mAccent, 0.75f, 5f, ctx));
        titleRow.addView(badge);
        panel.addView(titleRow);

        // Package name in monospace
        TextView pkgView = new TextView(ctx);
        pkgView.setText(mEntry.packageName);
        pkgView.setTextColor(COLOR_TEXT_MUTED);
        pkgView.setTextSize(14f);
        pkgView.setTypeface(Typeface.MONOSPACE);
        pkgView.setSingleLine(true);
        pkgView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pkgLp.topMargin = dp(6f);
        panel.addView(pkgView, pkgLp);

        // Meta line: version + launch count
        int launches = Math.max(mEntry.launchCount, mPrefs.getLaunchCount(mEntry.packageName));
        TextView metaView = new TextView(ctx);
        metaView.setText("vCode " + mEntry.versionCode
                + "  ·  启动 " + launches + " 次"
                + (mPrefs.isPinned(mEntry.packageName) ? "  ·  已置顶到常用" : ""));
        metaView.setTextColor(COLOR_TEXT_DIM);
        metaView.setTextSize(13.5f);
        metaView.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = dp(3f);
        metaLp.bottomMargin = dp(14f);
        panel.addView(metaView, metaLp);

        // Hairline divider
        View divider = new View(ctx);
        divider.setBackgroundColor(COLOR_DIVIDER);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1f)));
        divLp.bottomMargin = dp(12f);
        panel.addView(divider, divLp);

        // Action list
        final boolean isPinned = mPrefs.isPinned(mEntry.packageName);

        View launchBtn = addActionButton(panel, "启动应用", "确定", COLOR_TEXT_PRIMARY, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                if (mListener != null) {
                    mListener.onLaunch(mEntry);
                }
            }
        });
        mFirstFocusView = launchBtn;

        addActionButton(panel,
                isPinned ? "取消常用置顶" : "置顶到常用",
                isPinned ? "取消置顶" : "置顶",
                COLOR_TEXT_PRIMARY,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss();
                        if (mListener != null) {
                            mListener.onTogglePin(mEntry);
                        }
                    }
                });

        // Side-by-side reorder row
        LinearLayout moveRow = new LinearLayout(ctx);
        moveRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams moveRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        moveRowLp.bottomMargin = dp(8f);

        View moveLeftBtn = createCompactActionButton(isPinned ? "← 左移" : "← 前移", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mListener != null) {
                    mListener.onMove(mEntry, -1);
                }
                dismiss();
            }
        });
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, dp(50f), 1f);
        leftLp.rightMargin = dp(6f);
        moveRow.addView(moveLeftBtn, leftLp);

        View moveRightBtn = createCompactActionButton(isPinned ? "右移 →" : "后移 →", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mListener != null) {
                    mListener.onMove(mEntry, 1);
                }
                dismiss();
            }
        });
        LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, dp(50f), 1f);
        rightLp.leftMargin = dp(6f);
        moveRow.addView(moveRightBtn, rightLp);
        panel.addView(moveRow, moveRowLp);

        addActionButton(panel,
                "隐藏应用",
                "可在控制中心 → 桌面设置恢复",
                COLOR_TEXT_MUTED,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss();
                        if (mListener != null) {
                            mListener.onHide(mEntry);
                        }
                    }
                });

        addActionButton(panel,
                "应用信息",
                "详情",
                COLOR_TEXT_PRIMARY,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss();
                        openAppInfo();
                    }
                });

        addActionButton(panel,
                "卸载应用",
                "卸载",
                COLOR_DANGER,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dismiss();
                        uninstallApp();
                    }
                });

        setContentView(panel);

        Window win = getWindow();
        if (win != null) {
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = dp(520f);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.CENTER;
            win.setAttributes(lp);
        }

        setOnDismissListener(new OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                if (mListener != null) {
                    mListener.onDismissed();
                }
            }
        });

        if (mFirstFocusView != null) {
            mFirstFocusView.post(new Runnable() {
                @Override
                public void run() {
                    if (mFirstFocusView != null) {
                        mFirstFocusView.requestFocus();
                    }
                }
            });
        }
    }

    private View addActionButton(LinearLayout parent,
                                 String label,
                                 String hint,
                                 int textColor,
                                 View.OnClickListener clickListener) {
        Context ctx = getContext();
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14f), 0, dp(14f), 0);
        row.setFocusable(true);
        row.setClickable(true);
        row.setBackground(FocusCardAnimator.makeCardBg(false, mAccent, 8f, ctx));

        TextView labelView = new TextView(ctx);
        labelView.setText(label);
        labelView.setTextColor(textColor);
        labelView.setTextSize(17f);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(labelView, labelLp);

        if (!TextUtils.isEmpty(hint)) {
            TextView hintView = new TextView(ctx);
            hintView.setText(hint);
            hintView.setTextColor(COLOR_TEXT_DIM);
            hintView.setTextSize(13f);
            hintView.setTypeface(Typeface.MONOSPACE);
            row.addView(hintView);
        }

        row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                FocusCardAnimator.applyFocus(v, hasFocus, mAccent, 1.02f, 8f);
            }
        });
        row.setOnClickListener(clickListener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50f));
        lp.bottomMargin = dp(9f);
        parent.addView(row, lp);
        return row;
    }

    private View createCompactActionButton(String label, View.OnClickListener clickListener) {
        Context ctx = getContext();
        TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextColor(COLOR_TEXT_PRIMARY);
        btn.setTextSize(16f);
        btn.setGravity(Gravity.CENTER);
        btn.setFocusable(true);
        btn.setClickable(true);
        btn.setBackground(FocusCardAnimator.makeCardBg(false, mAccent, 8f, ctx));
        btn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                FocusCardAnimator.applyFocus(v, hasFocus, mAccent, 1.02f, 8f);
            }
        });
        btn.setOnClickListener(clickListener);
        return btn;
    }

    private void openAppInfo() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + mEntry.packageName));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            getContext().startActivity(intent);
        } catch (Throwable ignored) {
            Toast.makeText(getContext(), "无法打开应用信息", Toast.LENGTH_SHORT).show();
        }
    }

    private void uninstallApp() {
        Intent intent = new Intent(Intent.ACTION_DELETE);
        intent.setData(Uri.parse("package:" + mEntry.packageName));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            getContext().startActivity(intent);
        } catch (Throwable ignored) {
            Toast.makeText(getContext(), "无法发起卸载: " + mEntry.label, Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(float val) {
        return Math.round(FocusCardAnimator.dp(getContext(), val));
    }
}
