package com.nextgen.launcher;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimalist Geek Terminal launcher activity for Phicomm N1 / Android TV (API 25-34).
 * Pure Android SDK, zero AndroidX/Kotlin, instant obsidian first frame.
 */
public class MainActivity extends Activity {

    private static final int MAX_DOCK_ITEMS = 6;
    private static final long LONG_PRESS_THRESHOLD_MS = 450L;
    private static final float DOCK_FOCUS_SCALE = 1.055f;
    private static final float GRID_FOCUS_SCALE = 1.06f;
    private static final float DOCK_RADIUS_DP = 12f;
    private static final float GRID_RADIUS_DP = 10f;

    private static final int COLOR_TEXT_PRIMARY = 0xFFF1F5F9;
    private static final int COLOR_TEXT_MUTED = 0xFFB8C4D4;
    private static final int COLOR_TEXT_DIM = 0xFF8B9CB3;
    private static final int COLOR_PILL_FILL = 0xCC0B0E14;
    private static final int COLOR_PILL_STROKE = 0xFF334155;

    private LauncherPrefs mPrefs;
    private AppRepository mRepo;
    private IconCache mIconCache;
    private PackageChangeReceiver mPackageReceiver;
    private boolean mReceiverRegistered;

    private BgPatternDrawable mBgDrawable;
    private FrameLayout mRootContainer;
    private TelemetryBarView mTelemetryBar;
    private ScrollView mMainScroll;
    private LinearLayout mDockHeader;
    private TextView mDockCount;
    private LinearLayout mDockRow;
    private LinearLayout mGridHeader;
    private TextView mGridCount;
    private LinearLayout mAppsGridContainer;
    private LinearLayout mHintBar;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mIdleRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mResumed) {
                return;
            }
            if (isAnyDialogShowing()) {
                resetIdleTimer();
                return;
            }
            openScreensaver();
        }
    };

    private List<AppEntry> mAllEntries = new ArrayList<AppEntry>();
    private List<AppEntry> mDockEntries = new ArrayList<AppEntry>();
    private List<AppEntry> mGridEntries = new ArrayList<AppEntry>();
    private List<AppEntry> mHiddenEntries = new ArrayList<AppEntry>();
    private final Map<String, View> mCardViewsByPkg = new HashMap<String, View>();
    private final List<View> mDockCardViews = new ArrayList<View>();
    private final List<View> mGridCardViews = new ArrayList<View>();

    private int mAccentColor;
    private int mColumns;
    private String mFocusedPkg;
    private String mLastRenderSignature = "";
    private boolean mResumed;
    private boolean mHasRendered;

    private Dialog mActionDialog;
    private Dialog mControlDialog;
    private Dialog mHiddenDialog;

    private String mPendingLongPressPkg;
    private boolean mLongPressTriggered;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mPrefs = new LauncherPrefs(this);
        mIconCache = IconCache.get(this);
        mRepo = new AppRepository(this, mPrefs);

        mAccentColor = mPrefs.getAccentColor();
        mColumns = mPrefs.getColumns();
        mFocusedPkg = mPrefs.getLastFocusedPkg();

        setContentView(R.layout.activity_main);
        bindViews();

        mBgDrawable = new BgPatternDrawable(mAccentColor, getResources().getDisplayMetrics().density);
        mRootContainer.setBackground(mBgDrawable);

        mTelemetryBar.bind(mPrefs);
        mTelemetryBar.setOnControlCenterClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openControlCenter();
            }
        });
        wireTelemetryNavigation();

        applyHintVisibility();
        registerPackageReceiver();

        // Cold start: render cached app list immediately for zero blank screen.
        List<AppEntry> cached = mRepo.loadCachedQuick();
        if (cached != null && !cached.isEmpty()) {
            mAllEntries = new ArrayList<AppEntry>(cached);
            AppRepository.Partition p = mRepo.buildPartition(mAllEntries);
            renderPartition(p, mFocusedPkg);
        }

        // Parallel full scan; rebuild only if content changed.
        triggerAppScan(mFocusedPkg);
    }

    private void bindViews() {
        mRootContainer = findViewById(R.id.root_container);
        mTelemetryBar = findViewById(R.id.telemetry_bar);
        mMainScroll = findViewById(R.id.main_scroll);
        mDockHeader = findViewById(R.id.dock_header);
        mDockCount = findViewById(R.id.dock_count);
        mDockRow = findViewById(R.id.dock_row);
        mGridHeader = findViewById(R.id.grid_header);
        mGridCount = findViewById(R.id.grid_count);
        mAppsGridContainer = findViewById(R.id.apps_grid_container);
        mHintBar = findViewById(R.id.hint_bar);

        if (mDockRow != null) {
            mDockRow.setClipChildren(false);
            mDockRow.setClipToPadding(false);
        }
        if (mAppsGridContainer != null) {
            mAppsGridContainer.setClipChildren(false);
            mAppsGridContainer.setClipToPadding(false);
        }
        if (mMainScroll != null) {
            mMainScroll.setClipChildren(false);
            mMainScroll.setClipToPadding(false);
        }
    }

    private void wireTelemetryNavigation() {
        View ctrlBtn = mTelemetryBar.getControlButton();
        if (ctrlBtn == null) {
            return;
        }
        ctrlBtn.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event.getAction() != KeyEvent.ACTION_DOWN) {
                    return false;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    focusTopEntryCard();
                    return true;
                }
                return false;
            }
        });
    }

    private void registerPackageReceiver() {
        if (mReceiverRegistered) {
            return;
        }
        mPackageReceiver = new PackageChangeReceiver(new Runnable() {
            @Override
            public void run() {
                onPackagesChanged();
            }
        });
        IntentFilter filter = PackageChangeReceiver.createFilter();
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(mPackageReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(mPackageReceiver, filter);
            }
            mReceiverRegistered = true;
        } catch (Throwable ignored) {
            mReceiverRegistered = false;
        }
    }

    private void onPackagesChanged() {
        // Re-scan installed apps and evict any removed packages from IconCache.
        final List<AppEntry> previous = new ArrayList<AppEntry>(mAllEntries);
        mRepo.scanAsync(new AppRepository.Callback() {
            @Override
            public void onScanned(AppRepository.Partition partition, List<AppEntry> allEntries) {
                if (isDestroyedCompat()) {
                    return;
                }
                Map<String, Boolean> currentPkgs = new HashMap<String, Boolean>();
                if (allEntries != null) {
                    for (int i = 0; i < allEntries.size(); i++) {
                        currentPkgs.put(allEntries.get(i).packageName, Boolean.TRUE);
                    }
                }
                for (int i = 0; i < previous.size(); i++) {
                    String pkg = previous.get(i).packageName;
                    if (!currentPkgs.containsKey(pkg)) {
                        mIconCache.removePackage(pkg);
                    }
                }
                applyScannedResult(partition, allEntries, mFocusedPkg, false);
            }
        });
    }

    private void triggerAppScan(final String preferredFocusPkg) {
        mRepo.scanAsync(new AppRepository.Callback() {
            @Override
            public void onScanned(AppRepository.Partition partition, List<AppEntry> allEntries) {
                if (isDestroyedCompat()) {
                    return;
                }
                applyScannedResult(partition, allEntries, preferredFocusPkg, false);
            }
        });
    }

    private void applyScannedResult(AppRepository.Partition partition,
                                    List<AppEntry> allEntries,
                                    String preferredFocusPkg,
                                    boolean forceRender) {
        mAllEntries = allEntries != null ? new ArrayList<AppEntry>(allEntries) : new ArrayList<AppEntry>();
        String sig = computeSignature(mAllEntries, mColumns, mAccentColor);
        if (!forceRender && mHasRendered && sig.equals(mLastRenderSignature)) {
            return;
        }
        renderPartition(partition, preferredFocusPkg);
    }

    private void rebuildFromCurrentEntries(String preferredFocusPkg, boolean forceRender) {
        mColumns = mPrefs.getColumns();
        mAccentColor = mPrefs.getAccentColor();
        AppRepository.Partition partition = mRepo.buildPartition(mAllEntries);
        String sig = computeSignature(mAllEntries, mColumns, mAccentColor);
        if (!forceRender && mHasRendered && sig.equals(mLastRenderSignature)) {
            return;
        }
        renderPartition(partition, preferredFocusPkg);
    }

    private String computeSignature(List<AppEntry> entries, int cols, int accent) {
        StringBuilder sb = new StringBuilder(entries.size() * 40 + 32);
        sb.append(cols).append(':').append(accent).append(';');
        for (int i = 0; i < entries.size(); i++) {
            AppEntry e = entries.get(i);
            sb.append(e.packageName).append('|')
              .append(e.className).append('|')
              .append(e.label).append('|')
              .append(e.versionCode).append('|')
              .append(e.isTvApp ? '1' : '0')
              .append(e.isPinned ? 'P' : '-')
              .append(e.isHidden ? 'H' : '-')
              .append(e.sortOrder).append('|')
              .append(e.launchCount).append(';');
        }
        return sb.toString();
    }

    private void renderPartition(AppRepository.Partition partition, String preferredFocusPkg) {
        mDockEntries = partition != null && partition.dock != null
                ? new ArrayList<AppEntry>(partition.dock) : new ArrayList<AppEntry>();
        mGridEntries = partition != null && partition.grid != null
                ? new ArrayList<AppEntry>(partition.grid) : new ArrayList<AppEntry>();
        mHiddenEntries = partition != null && partition.hidden != null
                ? new ArrayList<AppEntry>(partition.hidden) : new ArrayList<AppEntry>();

        mCardViewsByPkg.clear();
        mDockCardViews.clear();
        mGridCardViews.clear();

        mLastRenderSignature = computeSignature(mAllEntries, mColumns, mAccentColor);
        mHasRendered = true;

        LayoutInflater inflater = LayoutInflater.from(this);

        // --- DOCK ---
        mDockRow.removeAllViews();
        if (mDockEntries.isEmpty()) {
            mDockHeader.setVisibility(View.GONE);
            mDockRow.setVisibility(View.GONE);
        } else {
            mDockHeader.setVisibility(View.VISIBLE);
            mDockRow.setVisibility(View.VISIBLE);
            if (mDockCount != null) {
                mDockCount.setText(mDockEntries.size() + " / " + MAX_DOCK_ITEMS);
            }
            int dockSlots = Math.max(mDockEntries.size(), Math.min(4, mColumns));
            int gapPx = getResources().getDimensionPixelSize(R.dimen.card_gap);
            int dockHeightPx = getResources().getDimensionPixelSize(R.dimen.dock_card_height);

            for (int i = 0; i < mDockEntries.size(); i++) {
                AppEntry entry = mDockEntries.get(i);
                View card = buildDockCard(inflater, entry, i);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dockHeightPx, 1f);
                lp.leftMargin = (i == 0) ? 0 : gapPx / 2;
                lp.rightMargin = (i == dockSlots - 1) ? 0 : gapPx / 2;
                mDockRow.addView(card, lp);
                mDockCardViews.add(card);
                mCardViewsByPkg.put(entry.packageName, card);
            }
            for (int i = mDockEntries.size(); i < dockSlots; i++) {
                View spacer = makeSpacerView();
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dockHeightPx, 1f);
                lp.leftMargin = (i == 0) ? 0 : gapPx / 2;
                lp.rightMargin = (i == dockSlots - 1) ? 0 : gapPx / 2;
                mDockRow.addView(spacer, lp);
            }
        }

        // --- GRID ---
        mAppsGridContainer.removeAllViews();
        if (mGridCount != null) {
            mGridCount.setText(String.valueOf(mGridEntries.size()));
        }
        if (mGridEntries.isEmpty()) {
            mGridHeader.setVisibility(mDockEntries.isEmpty() ? View.VISIBLE : View.GONE);
            TextView empty = new TextView(this);
            empty.setText(mDockEntries.isEmpty()
                    ? "未发现可启动应用，按 MENU 或点击右上角控制中心检查"
                    : "全部应用已置顶或隐藏");
            empty.setTextColor(COLOR_TEXT_DIM);
            empty.setTextSize(16f);
            int pad = dpPx(24f);
            empty.setPadding(pad, pad, pad, pad);
            mAppsGridContainer.addView(empty);
        } else {
            mGridHeader.setVisibility(View.VISIBLE);
            int cols = Math.max(5, Math.min(7, mColumns));
            int gapPx = getResources().getDimensionPixelSize(R.dimen.card_gap);
            int rowGapPx = getResources().getDimensionPixelSize(R.dimen.card_gap);
            int cardHeightPx = getResources().getDimensionPixelSize(R.dimen.grid_card_height);
            int total = mGridEntries.size();
            int rowCount = (total + cols - 1) / cols;

            for (int r = 0; r < rowCount; r++) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setClipChildren(false);
                row.setClipToPadding(false);

                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = (r == rowCount - 1) ? 0 : rowGapPx;

                for (int c = 0; c < cols; c++) {
                    int idx = r * cols + c;
                    LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, cardHeightPx, 1f);
                    cellLp.leftMargin = (c == 0) ? 0 : gapPx / 2;
                    cellLp.rightMargin = (c == cols - 1) ? 0 : gapPx / 2;

                    if (idx < total) {
                        AppEntry entry = mGridEntries.get(idx);
                        boolean isTopRowWhenNoDock = mDockEntries.isEmpty() && r == 0;
                        View card = buildGridCard(inflater, entry, isTopRowWhenNoDock);
                        row.addView(card, cellLp);
                        mGridCardViews.add(card);
                        mCardViewsByPkg.put(entry.packageName, card);
                    } else {
                        row.addView(makeSpacerView(), cellLp);
                    }
                }
                mAppsGridContainer.addView(row, rowLp);
            }
        }

        // Restore focus cleanly without hijacking focus from an open dialog.
        if (!isAnyDialogShowing()) {
            restoreFocus(preferredFocusPkg);
        }
    }

    private View buildDockCard(LayoutInflater inflater, final AppEntry entry, int index) {
        final View root = inflater.inflate(R.layout.item_app_dock, mDockRow, false);
        final View cardRoot = root.findViewById(R.id.card_root);
        final View cardInner = root.findViewById(R.id.card_inner);
        final ImageView bannerView = root.findViewById(R.id.card_banner);
        final View scrimView = root.findViewById(R.id.card_scrim);
        final View focusRing = root.findViewById(R.id.card_focus_ring);
        final View contentView = root.findViewById(R.id.card_content);
        final ImageView iconView = root.findViewById(R.id.card_icon);
        final TextView titleView = root.findViewById(R.id.card_title);
        final TextView badgeView = root.findViewById(R.id.card_badge);

        cardRoot.setTag(entry.packageName);
        cardRoot.setBackground(null);
        cardRoot.setFocusable(true);
        cardRoot.setClickable(true);
        cardRoot.setLongClickable(true);

        if (cardInner != null) {
            cardInner.setBackground(FocusCardAnimator.makePillBg(
                    FocusCardAnimator.COLOR_CARD_NORMAL, 0, 0f, DOCK_RADIUS_DP - 1f, this));
            FocusCardAnimator.clipRounded(cardInner, DOCK_RADIUS_DP - 1f);
        }
        if (focusRing != null) {
            focusRing.setBackground(FocusCardAnimator.makeStrokeOverlay(false, mAccentColor, DOCK_RADIUS_DP, this));
        }

        titleView.setText(entry.label);
        titleView.setTextColor(COLOR_TEXT_PRIMARY);

        if (badgeView != null) {
            badgeView.setVisibility(View.VISIBLE);
            badgeView.setText(entry.isTvApp ? "TV" : "置顶");
            badgeView.setTextColor(entry.isTvApp ? mAccentColor : COLOR_TEXT_PRIMARY);
            badgeView.setBackground(FocusCardAnimator.makePillBg(
                    0xD90B0E14, 0x66334155, 0.75f, 4f, this));
        }

        // Synchronous memory cache hit eliminates flicker on re-render.
        final boolean preferBanner = entry.isTvApp;
        Bitmap cached = mIconCache.getCached(entry.packageName, entry.versionCode, preferBanner);
        if (cached != null) {
            boolean isBanner = preferBanner && isBannerRatio(cached);
            applyDockArtwork(bannerView, scrimView, contentView, iconView, cached, isBanner, cardRoot.hasFocus());
        } else {
            bannerView.setVisibility(View.GONE);
            if (scrimView != null) scrimView.setVisibility(View.GONE);
            contentView.setVisibility(View.VISIBLE);
            iconView.setImageDrawable(null);
        }

        mIconCache.loadAsync(entry, preferBanner, new IconCache.Callback() {
            @Override
            public void onLoaded(String packageName, Bitmap bitmap, boolean isBanner) {
                if (bitmap == null || isDestroyedCompat()) {
                    return;
                }
                Object tag = cardRoot.getTag();
                if (!packageName.equals(tag)) {
                    return;
                }
                applyDockArtwork(bannerView, scrimView, contentView, iconView, bitmap, isBanner, cardRoot.hasFocus());
            }
        });

        wireCardInteractions(cardRoot, focusRing, scrimView, entry, true, true);
        return root;
    }

    private void applyDockArtwork(ImageView bannerView,
                                  View scrimView,
                                  View contentView,
                                  ImageView iconView,
                                  Bitmap bitmap,
                                  boolean isBanner,
                                  boolean hasFocus) {
        if (isBanner) {
            bannerView.setImageBitmap(bitmap);
            bannerView.setVisibility(View.VISIBLE);
            if (scrimView != null) {
                scrimView.setVisibility(View.VISIBLE);
                scrimView.setAlpha(hasFocus ? 0f : 1f);
            }
            contentView.setVisibility(View.GONE);
        } else {
            bannerView.setImageDrawable(null);
            bannerView.setVisibility(View.GONE);
            if (scrimView != null) {
                scrimView.setVisibility(View.GONE);
            }
            contentView.setVisibility(View.VISIBLE);
            iconView.setImageBitmap(bitmap);
        }
    }

    private boolean isBannerRatio(Bitmap bmp) {
        if (bmp == null || bmp.getHeight() <= 0) {
            return false;
        }
        return ((float) bmp.getWidth() / (float) bmp.getHeight()) >= 1.35f;
    }

    private View buildGridCard(LayoutInflater inflater, final AppEntry entry, boolean upToTelemetry) {
        final View root = inflater.inflate(R.layout.item_app_grid, mAppsGridContainer, false);
        final View cardRoot = root.findViewById(R.id.card_root);
        final ImageView iconView = root.findViewById(R.id.card_icon);
        final TextView titleView = root.findViewById(R.id.card_title);
        final TextView tagView = root.findViewById(R.id.card_tag);

        cardRoot.setTag(entry.packageName);
        cardRoot.setBackground(FocusCardAnimator.makeCardBg(false, mAccentColor, GRID_RADIUS_DP, this));
        cardRoot.setFocusable(true);
        cardRoot.setClickable(true);
        cardRoot.setLongClickable(true);

        titleView.setText(entry.label);
        titleView.setTextColor(COLOR_TEXT_PRIMARY);

        if (tagView != null) {
            if (entry.isTvApp) {
                tagView.setVisibility(View.VISIBLE);
                tagView.setText("TV");
                tagView.setTextColor(mAccentColor);
            } else {
                tagView.setVisibility(View.GONE);
            }
        }

        Bitmap cached = mIconCache.getCached(entry.packageName, entry.versionCode, false);
        if (cached != null) {
            iconView.setImageBitmap(cached);
        } else {
            iconView.setImageDrawable(null);
        }

        mIconCache.loadAsync(entry, false, new IconCache.Callback() {
            @Override
            public void onLoaded(String packageName, Bitmap bitmap, boolean isBanner) {
                if (bitmap == null || isDestroyedCompat()) {
                    return;
                }
                Object tag = cardRoot.getTag();
                if (!packageName.equals(tag)) {
                    return;
                }
                iconView.setImageBitmap(bitmap);
            }
        });

        wireCardInteractions(cardRoot, null, null, entry, false, upToTelemetry);
        return root;
    }

    private void wireCardInteractions(final View cardRoot,
                                      final View focusRing,
                                      final View bannerScrim,
                                      final AppEntry entry,
                                      final boolean isDock,
                                      final boolean upToTelemetry) {
        final float scale = isDock ? DOCK_FOCUS_SCALE : GRID_FOCUS_SCALE;
        final float radiusDp = isDock ? DOCK_RADIUS_DP : GRID_RADIUS_DP;

        cardRoot.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (isDock) {
                    FocusCardAnimator.applyDockFocus(v, focusRing, bannerScrim, hasFocus, mAccentColor, scale, radiusDp);
                } else {
                    FocusCardAnimator.applyFocus(v, hasFocus, mAccentColor, scale, radiusDp);
                }
                if (hasFocus) {
                    mFocusedPkg = entry.packageName;
                    mPrefs.setLastFocusedPkg(entry.packageName);
                    if (isDock && mMainScroll != null) {
                        mMainScroll.scrollTo(0, 0);
                    }
                }
            }
        });

        cardRoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchApp(entry);
            }
        });

        cardRoot.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                openAppActionDialog(entry);
                return true;
            }
        });

        cardRoot.setOnKeyListener(new View.OnKeyListener() {
            @Override
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                int action = event.getAction();
                if (keyCode == KeyEvent.KEYCODE_MENU) {
                    if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                        openAppActionDialog(entry);
                    }
                    return true;
                }

                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && action == KeyEvent.ACTION_DOWN && upToTelemetry) {
                    View ctrlBtn = mTelemetryBar != null ? mTelemetryBar.getControlButton() : null;
                    if (ctrlBtn != null) {
                        if (mMainScroll != null) {
                            mMainScroll.smoothScrollTo(0, 0);
                        }
                        ctrlBtn.requestFocus();
                        return true;
                    }
                }

                if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                    if (action == KeyEvent.ACTION_DOWN) {
                        if (event.getRepeatCount() == 0) {
                            mPendingLongPressPkg = entry.packageName;
                            mLongPressTriggered = false;
                        } else if (!mLongPressTriggered
                                && entry.packageName.equals(mPendingLongPressPkg)
                                && (event.getEventTime() - event.getDownTime()) >= LONG_PRESS_THRESHOLD_MS) {
                            mLongPressTriggered = true;
                            openAppActionDialog(entry);
                            return true;
                        }
                    } else if (action == KeyEvent.ACTION_UP) {
                        if (mLongPressTriggered && entry.packageName.equals(mPendingLongPressPkg)) {
                            mLongPressTriggered = false;
                            mPendingLongPressPkg = null;
                            return true;
                        }
                        mPendingLongPressPkg = null;
                    }
                }

                return false;
            }
        });
    }

    private View makeSpacerView() {
        View spacer = new View(this);
        spacer.setVisibility(View.INVISIBLE);
        spacer.setFocusable(false);
        spacer.setClickable(false);
        return spacer;
    }

    private void restoreFocus(final String preferredPkg) {
        mRootContainer.post(new Runnable() {
            @Override
            public void run() {
                if (isDestroyedCompat() || isAnyDialogShowing()) {
                    return;
                }
                View target = null;
                if (!TextUtils.isEmpty(preferredPkg)) {
                    target = mCardViewsByPkg.get(preferredPkg);
                }
                if (target == null && !TextUtils.isEmpty(mFocusedPkg)) {
                    target = mCardViewsByPkg.get(mFocusedPkg);
                }
                if (target == null) {
                    focusTopEntryCard();
                    return;
                }
                View focusable = findFocusableCard(target);
                if (focusable != null) {
                    focusable.requestFocus();
                } else {
                    focusTopEntryCard();
                }
            }
        });
    }

    private void focusTopEntryCard() {
        View target = null;
        if (!mDockCardViews.isEmpty()) {
            target = mDockCardViews.get(0);
        } else if (!mGridCardViews.isEmpty()) {
            target = mGridCardViews.get(0);
        }
        if (target != null) {
            View focusable = findFocusableCard(target);
            if (focusable != null) {
                focusable.requestFocus();
                return;
            }
        }
        View ctrlBtn = mTelemetryBar != null ? mTelemetryBar.getControlButton() : null;
        if (ctrlBtn != null) {
            ctrlBtn.requestFocus();
        }
    }

    private View findFocusableCard(View container) {
        if (container == null) {
            return null;
        }
        View inner = container.findViewById(R.id.card_root);
        if (inner != null && inner.isFocusable()) {
            return inner;
        }
        return container.isFocusable() ? container : null;
    }

    private void launchApp(AppEntry entry) {
        if (entry == null) {
            return;
        }
        mFocusedPkg = entry.packageName;
        mPrefs.setLastFocusedPkg(entry.packageName);

        Intent intent = null;
        if (!TextUtils.isEmpty(entry.className)) {
            intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(entry.isTvApp ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
            intent.setComponent(new ComponentName(entry.packageName, entry.className));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        }

        if (tryStartActivity(intent)) {
            onLaunchSucceeded(entry);
            return;
        }

        PackageManager pm = getPackageManager();
        intent = pm.getLeanbackLaunchIntentForPackage(entry.packageName);
        if (intent == null) {
            intent = pm.getLaunchIntentForPackage(entry.packageName);
        }
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            if (tryStartActivity(intent)) {
                onLaunchSucceeded(entry);
                return;
            }
        }

        Toast.makeText(this, "无法启动: " + entry.label, Toast.LENGTH_SHORT).show();
    }

    private boolean tryStartActivity(Intent intent) {
        if (intent == null) {
            return false;
        }
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException ignored) {
            return false;
        } catch (SecurityException ignored) {
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void onLaunchSucceeded(AppEntry entry) {
        mPrefs.recordLaunch(entry.packageName);
        entry.launchCount = entry.launchCount + 1;
        entry.lastLaunchMs = System.currentTimeMillis();
    }

    private void openAppActionDialog(final AppEntry entry) {
        if (entry == null) {
            return;
        }
        dismissDialog(mActionDialog);
        mFocusedPkg = entry.packageName;
        mPrefs.setLastFocusedPkg(entry.packageName);

        AppActionDialog dialog = new AppActionDialog(
                this,
                entry,
                mPrefs,
                new AppActionDialog.Listener() {
                    @Override
                    public void onLaunch(AppEntry target) {
                        launchApp(target);
                    }

                    @Override
                    public void onTogglePin(AppEntry target) {
                        handleTogglePin(target);
                    }

                    @Override
                    public void onMove(AppEntry target, int delta) {
                        handleMoveEntry(target, delta);
                    }

                    @Override
                    public void onHide(AppEntry target) {
                        handleHideEntry(target);
                    }

                    @Override
                    public void onDismissed() {
                        mActionDialog = null;
                        resetIdleTimer();
                    }
                });
        mActionDialog = dialog;
        dialog.show();
    }

    private void handleTogglePin(AppEntry entry) {
        boolean currentlyPinned = mPrefs.isPinned(entry.packageName);
        if (!currentlyPinned && mPrefs.getPinnedPackages().size() >= MAX_DOCK_ITEMS) {
            Toast.makeText(this, "Dock 已满（最多 6 个），请先取消置顶其他应用", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean nowPinned = mPrefs.togglePin(entry.packageName);
        entry.isPinned = nowPinned;
        Toast.makeText(this,
                nowPinned ? ("已置顶到 Dock: " + entry.label) : ("已取消置顶: " + entry.label),
                Toast.LENGTH_SHORT).show();
        rebuildFromCurrentEntries(entry.packageName, true);
    }

    private void handleMoveEntry(AppEntry entry, int delta) {
        if (mPrefs.isPinned(entry.packageName)) {
            mPrefs.movePinned(entry.packageName, delta);
        } else {
            List<String> currentOrder = new ArrayList<String>(mGridEntries.size());
            for (int i = 0; i < mGridEntries.size(); i++) {
                currentOrder.add(mGridEntries.get(i).packageName);
            }
            mPrefs.moveInOrder(entry.packageName, delta, currentOrder);
        }
        rebuildFromCurrentEntries(entry.packageName, true);
    }

    private void handleHideEntry(AppEntry entry) {
        String nextFocus = findNeighborPackage(entry.packageName);
        mPrefs.setHidden(entry.packageName, true);
        if (mPrefs.isPinned(entry.packageName)) {
            mPrefs.togglePin(entry.packageName);
            entry.isPinned = false;
        }
        entry.isHidden = true;
        Toast.makeText(this, "已隐藏 " + entry.label + "（可在控制中心 → 桌面设置恢复）", Toast.LENGTH_LONG).show();
        rebuildFromCurrentEntries(nextFocus, true);
    }

    private String findNeighborPackage(String pkg) {
        List<AppEntry> list = mPrefs.isPinned(pkg) ? mDockEntries : mGridEntries;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).packageName.equals(pkg)) {
                if (i + 1 < list.size()) {
                    return list.get(i + 1).packageName;
                }
                if (i - 1 >= 0) {
                    return list.get(i - 1).packageName;
                }
            }
        }
        return !mDockEntries.isEmpty() ? mDockEntries.get(0).packageName : null;
    }

    private void openControlCenter() {
        dismissDialog(mControlDialog);
        ControlCenterDialog dialog = new ControlCenterDialog(
                this,
                mPrefs,
                new ControlCenterDialog.Listener() {
                    @Override
                    public void onColumnsChanged(int cols) {
                        mColumns = cols;
                        rebuildFromCurrentEntries(mFocusedPkg, true);
                    }

                    @Override
                    public void onAccentChanged(int accentColor) {
                        mAccentColor = accentColor;
                        mBgDrawable.setAccentColor(accentColor);
                        mTelemetryBar.refreshNow();
                        rebuildFromCurrentEntries(mFocusedPkg, true);
                    }

                    @Override
                    public void onPrefsChanged() {
                        applyHintVisibility();
                        mTelemetryBar.refreshNow();
                        resetIdleTimer();
                    }

                    @Override
                    public void onOpenHiddenApps() {
                        openHiddenAppsDialog();
                    }

                    @Override
                    public void onDismissed() {
                        mControlDialog = null;
                        resetIdleTimer();
                    }
                });
        mControlDialog = dialog;
        dialog.show();
    }

    private void openHiddenAppsDialog() {
        dismissDialog(mHiddenDialog);
        HiddenAppsDialog dialog = new HiddenAppsDialog(
                this,
                mHiddenEntries,
                mPrefs,
                new HiddenAppsDialog.Listener() {
                    @Override
                    public void onRestored(String packageName) {
                        for (int i = 0; i < mAllEntries.size(); i++) {
                            AppEntry e = mAllEntries.get(i);
                            if (e.packageName.equals(packageName)) {
                                e.isHidden = false;
                            }
                        }
                        rebuildFromCurrentEntries(packageName, true);
                        refreshControlCenterHiddenCount();
                    }

                    @Override
                    public void onRestoredAll() {
                        for (int i = 0; i < mAllEntries.size(); i++) {
                            mAllEntries.get(i).isHidden = false;
                        }
                        rebuildFromCurrentEntries(mFocusedPkg, true);
                        refreshControlCenterHiddenCount();
                    }

                    @Override
                    public void onDismissed() {
                        mHiddenDialog = null;
                        refreshControlCenterHiddenCount();
                        resetIdleTimer();
                    }
                });
        mHiddenDialog = dialog;
        dialog.show();
    }

    private void refreshControlCenterHiddenCount() {
        if (mControlDialog instanceof ControlCenterDialog && mControlDialog.isShowing()) {
            ((ControlCenterDialog) mControlDialog).refreshChips();
        }
    }

    private void applyHintVisibility() {
        if (mHintBar != null) {
            mHintBar.setVisibility(mPrefs.isShowHints() ? View.VISIBLE : View.GONE);
        }
    }

    private void openScreensaver() {
        Intent intent = new Intent(this, ScreensaverActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(intent);
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        } catch (Throwable ignored) {
            // Keep launcher stable if screensaver fails to launch.
        }
    }

    private void resetIdleTimer() {
        mHandler.removeCallbacks(mIdleRunnable);
        if (!mResumed) {
            return;
        }
        int timeoutMin = mPrefs.getScreensaverTimeoutMin();
        if (timeoutMin > 0) {
            mHandler.postDelayed(mIdleRunnable, timeoutMin * 60_000L);
        }
    }

    private void cancelIdleTimer() {
        mHandler.removeCallbacks(mIdleRunnable);
    }

    private boolean isAnyDialogShowing() {
        return (mActionDialog != null && mActionDialog.isShowing())
                || (mControlDialog != null && mControlDialog.isShowing())
                || (mHiddenDialog != null && mHiddenDialog.isShowing());
    }

    private void dismissDialog(Dialog d) {
        if (d != null && d.isShowing()) {
            try {
                d.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    private void dismissAllDialogs() {
        dismissDialog(mHiddenDialog);
        dismissDialog(mControlDialog);
        dismissDialog(mActionDialog);
        mHiddenDialog = null;
        mControlDialog = null;
        mActionDialog = null;
    }

    private int dpPx(float dp) {
        return Math.round(FocusCardAnimator.dp(this, dp));
    }

    private boolean isDestroyedCompat() {
        return isFinishing() || isDestroyed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        mResumed = true;
        int latestAccent = mPrefs.getAccentColor();
        int latestCols = mPrefs.getColumns();
        if (latestAccent != mAccentColor || latestCols != mColumns) {
            mAccentColor = latestAccent;
            mColumns = latestCols;
            mBgDrawable.setAccentColor(mAccentColor);
            rebuildFromCurrentEntries(mFocusedPkg, true);
        }
        applyHintVisibility();
        mTelemetryBar.start();
        mTelemetryBar.refreshNow();
        resetIdleTimer();
    }

    @Override
    protected void onPause() {
        mResumed = false;
        cancelIdleTimer();
        mTelemetryBar.stop();
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        dismissAllDialogs();
        if (mMainScroll != null) {
            mMainScroll.scrollTo(0, 0);
        }
        focusTopEntryCard();
        resetIdleTimer();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (mResumed) {
            resetIdleTimer();
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (mResumed) {
            resetIdleTimer();
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public void onBackPressed() {
        if (isAnyDialogShowing()) {
            dismissAllDialogs();
            return;
        }
        openScreensaver();
    }

    @Override
    protected void onDestroy() {
        mResumed = false;
        cancelIdleTimer();
        dismissAllDialogs();
        if (mTelemetryBar != null) {
            mTelemetryBar.stop();
        }
        if (mReceiverRegistered && mPackageReceiver != null) {
            try {
                unregisterReceiver(mPackageReceiver);
            } catch (Throwable ignored) {
            }
            mReceiverRegistered = false;
        }
        if (mRepo != null) {
            mRepo.shutdown();
        }
        super.onDestroy();
    }
}
