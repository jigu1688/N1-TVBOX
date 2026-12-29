package com.nextgen.launcher;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Dark geek overlay listing hidden applications with one-click or batch restore.
 */
public class HiddenAppsDialog extends Dialog {

    public interface Listener {
        void onRestored(String packageName);
        void onRestoredAll();
        void onDismissed();
    }

    private static final int COLOR_TEXT_PRIMARY = 0xFFF1F5F9;
    private static final int COLOR_TEXT_MUTED = 0xFFB8C4D4;
    private static final int COLOR_TEXT_DIM = 0xFF8B9CB3;
    private static final int COLOR_DIVIDER = 0xFF1F2937;

    private final List<AppEntry> mHiddenEntries;
    private final LauncherPrefs mPrefs;
    private final Listener mListener;
    private final int mAccent;

    private LinearLayout mListContainer;
    private TextView mSubtitleView;
    private TextView mRestoreAllBtn;

    public HiddenAppsDialog(Context context,
                            List<AppEntry> hiddenEntries,
                            LauncherPrefs prefs,
                            Listener listener) {
        super(context, R.style.DialogOverlay);
        mHiddenEntries = hiddenEntries != null
                ? new ArrayList<AppEntry>(hiddenEntries) : new ArrayList<AppEntry>();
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

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(24f), dp(20f), dp(24f), dp(20f));
        panel.setBackground(FocusCardAnimator.makePanelBg(mAccent, 14f, ctx));
        panel.setClipChildren(false);
        panel.setClipToPadding(false);

        // Header row
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("已隐藏应用");
        title.setTextColor(COLOR_TEXT_PRIMARY);
        title.setTextSize(23f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(title, titleLp);

        mRestoreAllBtn = new TextView(ctx);
        mRestoreAllBtn.setText("全部恢复");
        mRestoreAllBtn.setTextColor(mAccent);
        mRestoreAllBtn.setTextSize(14f);
        mRestoreAllBtn.setPadding(dp(14f), dp(7f), dp(14f), dp(7f));
        mRestoreAllBtn.setFocusable(true);
        mRestoreAllBtn.setClickable(true);
        mRestoreAllBtn.setBackground(FocusCardAnimator.makePillBg(0xFF121721, mAccent, 1f, 7f, ctx));
        mRestoreAllBtn.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    v.setBackground(FocusCardAnimator.makePillBg(0xFF182233, mAccent, 1.5f, 7f, getContext()));
                } else {
                    v.setBackground(FocusCardAnimator.makePillBg(0xFF121721, mAccent, 1f, 7f, getContext()));
                }
                v.animate().scaleX(hasFocus ? 1.05f : 1f).scaleY(hasFocus ? 1.05f : 1f).setDuration(110L).start();
            }
        });
        mRestoreAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                restoreAll();
            }
        });
        header.addView(mRestoreAllBtn);
        panel.addView(header);

        mSubtitleView = new TextView(ctx);
        mSubtitleView.setTextColor(COLOR_TEXT_DIM);
        mSubtitleView.setTextSize(13.5f);
        mSubtitleView.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4f);
        subLp.bottomMargin = dp(12f);
        panel.addView(mSubtitleView, subLp);

        View divider = new View(ctx);
        divider.setBackgroundColor(COLOR_DIVIDER);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1f)));
        divLp.bottomMargin = dp(12f);
        panel.addView(divider, divLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320f));

        mListContainer = new LinearLayout(ctx);
        mListContainer.setOrientation(LinearLayout.VERTICAL);
        mListContainer.setClipChildren(false);
        mListContainer.setClipToPadding(false);
        scroll.addView(mListContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, scrollLp);

        setContentView(panel);

        Window win = getWindow();
        if (win != null) {
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = dp(600f);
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

        renderList();
    }

    private void renderList() {
        Context ctx = getContext();
        mListContainer.removeAllViews();
        int count = mHiddenEntries.size();
        mSubtitleView.setText(count == 0
                ? "已隐藏: 0"
                : ("已隐藏: " + count + "  ·  点击条目立即恢复显示"));
        mRestoreAllBtn.setVisibility(count > 0 ? View.VISIBLE : View.GONE);

        if (count == 0) {
            TextView empty = new TextView(ctx);
            empty.setText("当前没有隐藏的应用");
            empty.setTextColor(COLOR_TEXT_DIM);
            empty.setTextSize(16f);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16f), dp(80f), dp(16f), dp(80f));
            mListContainer.addView(empty);
            return;
        }

        View firstRow = null;
        for (int i = 0; i < count; i++) {
            final AppEntry entry = mHiddenEntries.get(i);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14f), dp(10f), dp(14f), dp(10f));
            row.setFocusable(true);
            row.setClickable(true);
            row.setBackground(FocusCardAnimator.makeCardBg(false, mAccent, 8f, ctx));

            LinearLayout textCol = new LinearLayout(ctx);
            textCol.setOrientation(LinearLayout.VERTICAL);

            TextView labelView = new TextView(ctx);
            labelView.setText(entry.label);
            labelView.setTextColor(COLOR_TEXT_PRIMARY);
            labelView.setTextSize(17f);
            labelView.setSingleLine(true);
            labelView.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(labelView);

            TextView pkgView = new TextView(ctx);
            pkgView.setText(entry.packageName);
            pkgView.setTextColor(COLOR_TEXT_MUTED);
            pkgView.setTextSize(13.5f);
            pkgView.setTypeface(Typeface.MONOSPACE);
            pkgView.setSingleLine(true);
            pkgView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            textCol.addView(pkgView);

            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            colLp.rightMargin = dp(12f);
            row.addView(textCol, colLp);

            TextView actionTag = new TextView(ctx);
            actionTag.setText("恢复");
            actionTag.setTextColor(mAccent);
            actionTag.setTextSize(14f);
            actionTag.setTypeface(Typeface.MONOSPACE);
            row.addView(actionTag);

            row.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    FocusCardAnimator.applyFocus(v, hasFocus, mAccent, 1.02f, 8f);
                }
            });
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    restoreSingle(entry);
                }
            });

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(8f);
            mListContainer.addView(row, rowLp);

            if (firstRow == null) {
                firstRow = row;
            }
        }

        final View targetFocus = firstRow;
        if (targetFocus != null) {
            targetFocus.post(new Runnable() {
                @Override
                public void run() {
                    targetFocus.requestFocus();
                }
            });
        }
    }

    private void restoreSingle(AppEntry entry) {
        mPrefs.setHidden(entry.packageName, false);
        mHiddenEntries.remove(entry);
        Toast.makeText(getContext(), "已恢复: " + entry.label, Toast.LENGTH_SHORT).show();
        if (mListener != null) {
            mListener.onRestored(entry.packageName);
        }
        renderList();
    }

    private void restoreAll() {
        for (int i = 0; i < mHiddenEntries.size(); i++) {
            mPrefs.setHidden(mHiddenEntries.get(i).packageName, false);
        }
        int restoredCount = mHiddenEntries.size();
        mHiddenEntries.clear();
        Toast.makeText(getContext(), "已恢复全部 " + restoredCount + " 个应用", Toast.LENGTH_SHORT).show();
        if (mListener != null) {
            mListener.onRestoredAll();
        }
        renderList();
    }

    private int dp(float val) {
        return Math.round(FocusCardAnimator.dp(getContext(), val));
    }
}
