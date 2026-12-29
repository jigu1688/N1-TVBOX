package com.nextgen.launcher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Top telemetry & clock bar built cleanly in Java.
 * Left: large monospace clock + compact Chinese date/weekday.
 * Right: crisp telemetry pills (CPU °C, optional MHz, RAM, ROM, ETH/WIFI+IP) + Control Center button.
 */
public class TelemetryBarView extends LinearLayout {

    private static final long CLOCK_INTERVAL_MS = 1000L;
    private static final long SAMPLE_INTERVAL_MS = 2000L;

    private static final String[] WEEKDAYS_ZH = new String[]{
            "", "周日", "周一", "周二", "周三", "周四", "周五", "周六"
    };

    private static final int COLOR_TEXT_PRIMARY = 0xFFF1F5F9;
    private static final int COLOR_TEXT_MUTED = 0xFFB8C4D4;
    private static final int COLOR_TEXT_DIM = 0xFF8B9CB3;
    private static final int COLOR_NET_ONLINE = 0xFF34D399;
    private static final int COLOR_NET_OFFLINE = 0xFF64748B;
    private static final int DEFAULT_ACCENT = 0xFF38BDF8;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService executor;

    private LauncherPrefs prefs;
    private boolean active = false;
    private boolean sampleInFlight = false;
    private int accentColor = DEFAULT_ACCENT;
    private SysInfoReader.Snapshot lastSnapshot;

    private TextView tvClock;
    private TextView tvSeconds;
    private TextView tvDate;
    private TextView tvWeekday;

    private TextView tvCpu;
    private TextView tvRam;
    private TextView tvRom;
    private View netDot;
    private TextView tvNet;
    private LinearLayout controlButton;
    private ImageView controlIcon;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            if (!active) return;
            updateClock();
            mainHandler.postDelayed(this, CLOCK_INTERVAL_MS);
        }
    };

    private final Runnable sampleTick = new Runnable() {
        @Override
        public void run() {
            if (!active) return;
            triggerSample();
            mainHandler.postDelayed(this, SAMPLE_INTERVAL_MS);
        }
    };

    public TelemetryBarView(Context context) {
        super(context);
        init(context);
    }

    public TelemetryBarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public TelemetryBarView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);

        // ---- Left Cluster: Clock + Date/Weekday ----
        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(HORIZONTAL);
        left.setGravity(Gravity.BOTTOM);

        tvClock = new TextView(ctx);
        tvClock.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        tvClock.setFontFeatureSettings("tnum");
        tvClock.setTextColor(COLOR_TEXT_PRIMARY);
        tvClock.setTextSize(TypedValue.COMPLEX_UNIT_SP, 35f);
        tvClock.setIncludeFontPadding(false);
        tvClock.setLetterSpacing(0.01f);
        tvClock.setText("00:00");
        left.addView(tvClock);

        tvSeconds = new TextView(ctx);
        tvSeconds.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        tvSeconds.setFontFeatureSettings("tnum");
        tvSeconds.setTextColor(COLOR_TEXT_DIM);
        tvSeconds.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f);
        tvSeconds.setIncludeFontPadding(false);
        tvSeconds.setText(":00");
        LayoutParams secLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        secLp.leftMargin = dpx(4);
        secLp.bottomMargin = dpx(4);
        left.addView(tvSeconds, secLp);

        LinearLayout dateCol = new LinearLayout(ctx);
        dateCol.setOrientation(VERTICAL);
        dateCol.setGravity(Gravity.START);
        LayoutParams dateColLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dateColLp.leftMargin = dpx(12);
        dateColLp.bottomMargin = dpx(3);

        tvWeekday = new TextView(ctx);
        tvWeekday.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tvWeekday.setTextColor(COLOR_TEXT_MUTED);
        tvWeekday.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvWeekday.setIncludeFontPadding(false);
        tvWeekday.setText("---");
        dateCol.addView(tvWeekday);

        tvDate = new TextView(ctx);
        tvDate.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        tvDate.setTextColor(COLOR_TEXT_DIM);
        tvDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tvDate.setIncludeFontPadding(false);
        tvDate.setText("--/--");
        LayoutParams dateLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        dateLp.topMargin = dpx(1);
        dateCol.addView(tvDate, dateLp);

        left.addView(dateCol, dateColLp);
        addView(left, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        // ---- Flexible Spacer ----
        View spacer = new View(ctx);
        addView(spacer, new LayoutParams(0, 1, 1f));

        // ---- Right Cluster: Telemetry Pills + Control Center Button ----
        LinearLayout right = new LinearLayout(ctx);
        right.setOrientation(HORIZONTAL);
        right.setGravity(Gravity.CENTER_VERTICAL);
        right.setClipChildren(false);
        right.setClipToPadding(false);

        tvCpu = makePillTextView(ctx, "CPU --°C");
        right.addView(tvCpu, pillLp(0));

        tvRam = makePillTextView(ctx, "RAM --%");
        right.addView(tvRam, pillLp(8));

        tvRom = makePillTextView(ctx, "ROM --");
        right.addView(tvRom, pillLp(8));

        // Net pill with live status dot
        LinearLayout netPill = new LinearLayout(ctx);
        netPill.setOrientation(HORIZONTAL);
        netPill.setGravity(Gravity.CENTER_VERTICAL);
        netPill.setPadding(dpx(11), dpx(6), dpx(11), dpx(6));
        netPill.setBackground(FocusCardAnimator.makePillBg(
                FocusCardAnimator.COLOR_PILL_BG,
                FocusCardAnimator.COLOR_PILL_BORDER,
                1f, 7f, ctx
        ));

        netDot = new View(ctx);
        GradientDrawable dotShape = new GradientDrawable();
        dotShape.setShape(GradientDrawable.OVAL);
        dotShape.setColor(COLOR_NET_OFFLINE);
        netDot.setBackground(dotShape);
        LayoutParams dotLp = new LayoutParams(dpx(7), dpx(7));
        dotLp.rightMargin = dpx(6);
        netPill.addView(netDot, dotLp);

        tvNet = new TextView(ctx);
        tvNet.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        tvNet.setTextColor(COLOR_TEXT_MUTED);
        tvNet.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tvNet.setIncludeFontPadding(false);
        tvNet.setSingleLine(true);
        tvNet.setText("OFFLINE");
        netPill.addView(tvNet);

        right.addView(netPill, pillLp(8));

        // Focusable Control Center Button
        controlButton = new LinearLayout(ctx);
        controlButton.setOrientation(HORIZONTAL);
        controlButton.setGravity(Gravity.CENTER);
        controlButton.setFocusable(true);
        controlButton.setClickable(true);
        controlButton.setPadding(dpx(10), dpx(7), dpx(10), dpx(7));
        controlButton.setBackground(FocusCardAnimator.makePillBg(
                FocusCardAnimator.COLOR_CARD_NORMAL,
                FocusCardAnimator.COLOR_CARD_BORDER_NORMAL,
                1f, 8f, ctx
        ));

        controlIcon = new ImageView(ctx);
        controlIcon.setImageResource(R.drawable.ic_control_center);
        controlIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        controlIcon.setColorFilter(COLOR_TEXT_MUTED);
        LayoutParams iconLp = new LayoutParams(dpx(20), dpx(20));
        controlButton.addView(controlIcon, iconLp);

        controlButton.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                styleControlButton(hasFocus);
            }
        });

        LayoutParams btnLp = new LayoutParams(dpx(42), dpx(38));
        btnLp.leftMargin = dpx(10);
        right.addView(controlButton, btnLp);

        addView(right, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        updateClock();
    }

    private TextView makePillTextView(Context ctx, String initialText) {
        TextView tv = new TextView(ctx);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        tv.setTextColor(COLOR_TEXT_MUTED);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setIncludeFontPadding(false);
        tv.setSingleLine(true);
        tv.setPadding(dpx(11), dpx(6), dpx(11), dpx(6));
        tv.setBackground(FocusCardAnimator.makePillBg(
                FocusCardAnimator.COLOR_PILL_BG,
                FocusCardAnimator.COLOR_PILL_BORDER,
                1f, 7f, ctx
        ));
        tv.setText(initialText);
        return tv;
    }

    private LayoutParams pillLp(int leftMarginDp) {
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dpx(leftMarginDp);
        return lp;
    }

    private void styleControlButton(boolean focused) {
        Context ctx = getContext();
        if (focused) {
            controlButton.setBackground(FocusCardAnimator.makePillBg(
                    FocusCardAnimator.COLOR_CARD_FOCUSED,
                    accentColor,
                    1.5f, 7f, ctx
            ));
            controlIcon.setColorFilter(accentColor);
            controlButton.animate().cancel();
            controlButton.animate().scaleX(1.05f).scaleY(1.05f).setDuration(110L).start();
            FocusCardAnimator.setElevationCompat(controlButton, FocusCardAnimator.dp(ctx, 3f));
        } else {
            controlButton.setBackground(FocusCardAnimator.makePillBg(
                    FocusCardAnimator.COLOR_CARD_NORMAL,
                    FocusCardAnimator.COLOR_CARD_BORDER_NORMAL,
                    1f, 7f, ctx
            ));
            controlIcon.setColorFilter(COLOR_TEXT_MUTED);
            controlButton.animate().cancel();
            controlButton.animate().scaleX(1.0f).scaleY(1.0f).setDuration(110L).start();
            FocusCardAnimator.setElevationCompat(controlButton, 0f);
        }
    }

    private int dpx(int dp) {
        return Math.round(FocusCardAnimator.dp(getContext(), dp));
    }

    private ExecutorService getExecutor() {
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadExecutor(new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "TelemetrySampler");
                    t.setDaemon(true);
                    t.setPriority(Thread.MIN_PRIORITY);
                    return t;
                }
            });
        }
        return executor;
    }

    public void bind(LauncherPrefs prefs) {
        this.prefs = prefs;
        applyPrefs();
    }

    public void start() {
        if (active) return;
        active = true;
        applyPrefs();
        updateClock();
        mainHandler.removeCallbacks(clockTick);
        mainHandler.removeCallbacks(sampleTick);
        mainHandler.postDelayed(clockTick, CLOCK_INTERVAL_MS);
        triggerSample();
        mainHandler.postDelayed(sampleTick, SAMPLE_INTERVAL_MS);
    }

    public void stop() {
        active = false;
        mainHandler.removeCallbacks(clockTick);
        mainHandler.removeCallbacks(sampleTick);
    }

    public void refreshNow() {
        applyPrefs();
        updateClock();
        if (lastSnapshot != null) {
            renderSnapshot(lastSnapshot);
        }
        triggerSample();
    }

    public void setOnControlCenterClickListener(View.OnClickListener l) {
        if (controlButton != null) {
            controlButton.setOnClickListener(l);
        }
    }

    public View getControlButton() {
        return controlButton;
    }

    private void applyPrefs() {
        boolean showSeconds = true;
        if (prefs != null) {
            accentColor = prefs.getAccentColor();
            showSeconds = prefs.isShowSeconds();
        } else {
            accentColor = DEFAULT_ACCENT;
        }
        if (tvSeconds != null) {
            tvSeconds.setVisibility(showSeconds ? View.VISIBLE : View.GONE);
        }
        if (controlButton != null) {
            styleControlButton(controlButton.hasFocus());
        }
    }

    private void updateClock() {
        Calendar cal = Calendar.getInstance();
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int min = cal.get(Calendar.MINUTE);
        int sec = cal.get(Calendar.SECOND);
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int dow = cal.get(Calendar.DAY_OF_WEEK);

        tvClock.setText(String.format(Locale.US, "%02d:%02d", hour, min));
        if (tvSeconds.getVisibility() == View.VISIBLE) {
            tvSeconds.setText(String.format(Locale.US, ":%02d", sec));
        }
        tvDate.setText(String.format(Locale.US, "%02d/%02d", month, day));
        if (dow >= 1 && dow <= 7) {
            tvWeekday.setText(WEEKDAYS_ZH[dow]);
        }
    }

    private void triggerSample() {
        if (sampleInFlight) return;
        sampleInFlight = true;
        final Context appCtx = getContext().getApplicationContext();
        try {
            getExecutor().execute(new Runnable() {
                @Override
                public void run() {
                    SysInfoReader.Snapshot snap = null;
                    try {
                        snap = SysInfoReader.read(appCtx);
                    } catch (Throwable ignored) {
                    }
                    final SysInfoReader.Snapshot result = snap;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            sampleInFlight = false;
                            if (result != null) {
                                lastSnapshot = result;
                                renderSnapshot(result);
                            }
                        }
                    });
                }
            });
        } catch (Throwable t) {
            sampleInFlight = false;
        }
    }

    private void renderSnapshot(SysInfoReader.Snapshot s) {
        // CPU temp + optional frequency
        int tempColor = SysInfoReader.getTempColor(s.cpuTempC, accentColor);
        boolean showFreq = prefs != null && prefs.isShowCpuFreq() && s.cpuFreqMhz > 0;
        if (s.cpuTempC > 0) {
            if (showFreq) {
                tvCpu.setText(String.format(Locale.US, "CPU %d°C · %dMHz", s.cpuTempC, s.cpuFreqMhz));
            } else {
                tvCpu.setText(String.format(Locale.US, "CPU %d°C", s.cpuTempC));
            }
            tvCpu.setTextColor(tempColor);
        } else {
            tvCpu.setText(showFreq ? String.format(Locale.US, "CPU %dMHz", s.cpuFreqMhz) : "CPU --°C");
            tvCpu.setTextColor(COLOR_TEXT_MUTED);
        }

        // RAM usage & free
        if (s.ramTotalMb > 0) {
            String freeStr = s.ramFreeMb >= 1024
                    ? String.format(Locale.US, "%.1fG", s.ramFreeMb / 1024.0)
                    : (s.ramFreeMb + "M");
            tvRam.setText(String.format(Locale.US, "RAM %d%% · %s", s.ramUsedPct, freeStr));
        } else {
            tvRam.setText("RAM --%");
        }

        // eMMC free
        if (s.storageFree != null && s.storageFree.length() > 0) {
            tvRom.setText("ROM " + s.storageFree);
        } else {
            tvRom.setText("ROM --");
        }

        // Network dot & label
        GradientDrawable dot = (GradientDrawable) netDot.getBackground();
        if (s.isConnected && s.ip != null && s.ip.length() > 0 && !"--".equals(s.ip)) {
            if (dot != null) dot.setColor(COLOR_NET_ONLINE);
            String prefix = s.isEthernet ? "ETH" : (s.netType != null && s.netType.length() > 0 ? s.netType : "WIFI");
            tvNet.setText(prefix + " " + s.ip);
            tvNet.setTextColor(COLOR_TEXT_MUTED);
        } else if (s.isConnected) {
            if (dot != null) dot.setColor(COLOR_NET_ONLINE);
            tvNet.setText(s.isEthernet ? "ETH" : "WIFI");
            tvNet.setTextColor(COLOR_TEXT_MUTED);
        } else {
            if (dot != null) dot.setColor(COLOR_NET_OFFLINE);
            tvNet.setText("OFFLINE");
            tvNet.setTextColor(Color.argb(0xCC, 0x64, 0x74, 0x8B));
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        if (executor != null && !executor.isShutdown()) {
            executor.shutdownNow();
            executor = null;
        }
        super.onDetachedFromWindow();
    }
}
