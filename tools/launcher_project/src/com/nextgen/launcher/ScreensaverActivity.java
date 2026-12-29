package com.nextgen.launcher;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.Calendar;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pure black #000000 OLED-friendly full-screen screensaver with 3 selectable styles:
 *   0 = Bold Condensed Flip-Clock (Fliqlo-inspired)
 *   1 = Precision Analog Watch Dial (Braun / Bauhaus)
 *   2 = Airy Minimal Digital (Roboto Light + Thin Accent Seconds)
 * - Press DPAD_LEFT / DPAD_RIGHT to preview & save styles live
 * - Any other key or click wakes immediately
 * - Shifts content ±16px every 60s for OLED burn-in protection
 */
public class ScreensaverActivity extends Activity {

    private static final long CLOCK_INTERVAL_MS = 1000L;
    private static final long TELEMETRY_INTERVAL_MS = 10000L;
    private static final long SHIFT_INTERVAL_MS = 60000L;
    private static final int SHIFT_MAX_PX = 16;

    private static final String[] WEEKDAYS_ZH = new String[]{
            "", "星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"
    };

    private static final String[] STYLE_NAMES = new String[]{
            "翻页钟", "表盘钟", "极简数字"
    };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private ExecutorService executor;
    private LauncherPrefs prefs;

    private View contentView;
    private View styleFlip;
    private View styleAnalog;
    private View styleMinimal;

    private View hourCard;
    private View minCard;
    private TextView tvTime;
    private TextView tvMinute;
    private TextView tvMeridiem;
    private TextView tvSeconds;

    private AnalogClockView analogClock;

    private TextView tvMinHour;
    private TextView tvMinColon;
    private TextView tvMinMinute;
    private TextView tvMinSeconds;

    private TextView tvDate;
    private TextView tvTelemetry;
    private TextView tvStyleToast;

    private int accentColor = 0xFF38BDF8;
    private int currentStyle = LauncherPrefs.SS_STYLE_FLIP;
    private int lastHour = -1;
    private int lastMin = -1;
    private boolean active = false;
    private boolean dismissing = false;

    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            if (!active) return;
            updateClock();
            handler.postDelayed(this, CLOCK_INTERVAL_MS);
        }
    };

    private final Runnable telemetryRunnable = new Runnable() {
        @Override
        public void run() {
            if (!active) return;
            refreshTelemetry();
            handler.postDelayed(this, TELEMETRY_INTERVAL_MS);
        }
    };

    private final Runnable shiftRunnable = new Runnable() {
        @Override
        public void run() {
            if (!active) return;
            shiftContent();
            handler.postDelayed(this, SHIFT_INTERVAL_MS);
        }
    };

    private final Runnable hideToastRunnable = new Runnable() {
        @Override
        public void run() {
            if (tvStyleToast != null) {
                tvStyleToast.animate().alpha(0f).setDuration(260L).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (tvStyleToast != null) {
                            tvStyleToast.setVisibility(View.GONE);
                        }
                    }
                }).start();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersiveMode();
        setContentView(R.layout.activity_screensaver);

        prefs = new LauncherPrefs(this);
        try {
            accentColor = prefs.getAccentColor();
            currentStyle = prefs.getScreensaverStyle();
        } catch (Throwable ignored) {
        }

        View root = findViewById(R.id.ss_root);
        contentView = findViewById(R.id.ss_content);
        styleFlip = findViewById(R.id.ss_style_flip);
        styleAnalog = findViewById(R.id.ss_style_analog);
        styleMinimal = findViewById(R.id.ss_style_minimal);

        hourCard = findViewById(R.id.ss_hour_card);
        minCard = findViewById(R.id.ss_min_card);
        tvTime = (TextView) findViewById(R.id.ss_time);
        tvMinute = (TextView) findViewById(R.id.ss_minute);
        tvMeridiem = (TextView) findViewById(R.id.ss_meridiem);
        tvSeconds = (TextView) findViewById(R.id.ss_seconds);

        analogClock = (AnalogClockView) findViewById(R.id.ss_analog_clock);

        tvMinHour = (TextView) findViewById(R.id.ss_min_hour);
        tvMinColon = (TextView) findViewById(R.id.ss_min_colon);
        tvMinMinute = (TextView) findViewById(R.id.ss_min_minute);
        tvMinSeconds = (TextView) findViewById(R.id.ss_min_seconds);

        tvDate = (TextView) findViewById(R.id.ss_date);
        tvTelemetry = (TextView) findViewById(R.id.ss_telemetry);
        tvStyleToast = (TextView) findViewById(R.id.ss_style_toast);

        int secAccent = Color.argb(
                0xCC,
                Color.red(accentColor),
                Color.green(accentColor),
                Color.blue(accentColor)
        );
        if (tvSeconds != null) tvSeconds.setTextColor(secAccent);
        if (tvMinSeconds != null) tvMinSeconds.setTextColor(secAccent);
        if (analogClock != null) analogClock.setAccentColor(accentColor);

        applyStyleVisibility();

        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                wakeUp();
            }
        });

        executor = Executors.newSingleThreadExecutor();
        updateClock();
    }

    private void applyStyleVisibility() {
        if (styleFlip != null) {
            styleFlip.setVisibility(currentStyle == LauncherPrefs.SS_STYLE_FLIP ? View.VISIBLE : View.GONE);
        }
        if (styleAnalog != null) {
            styleAnalog.setVisibility(currentStyle == LauncherPrefs.SS_STYLE_ANALOG ? View.VISIBLE : View.GONE);
        }
        if (styleMinimal != null) {
            styleMinimal.setVisibility(currentStyle == LauncherPrefs.SS_STYLE_MINIMAL ? View.VISIBLE : View.GONE);
        }
    }

    private void cycleStyle(int delta) {
        int count = LauncherPrefs.SS_STYLE_COUNT;
        currentStyle = ((currentStyle + delta) % count + count) % count;
        if (prefs != null) {
            prefs.setScreensaverStyle(currentStyle);
        }
        lastHour = -1;
        lastMin = -1;
        applyStyleVisibility();
        updateClock();
        showStyleToast(STYLE_NAMES[currentStyle] + "  ·  ← → 切换样式");
    }

    private void showStyleToast(String msg) {
        if (tvStyleToast == null) return;
        handler.removeCallbacks(hideToastRunnable);
        tvStyleToast.animate().cancel();
        tvStyleToast.setText(msg);
        tvStyleToast.setVisibility(View.VISIBLE);
        tvStyleToast.setAlpha(0f);
        tvStyleToast.animate().alpha(1f).setDuration(180L).start();
        handler.postDelayed(hideToastRunnable, 1900L);
    }

    private void applyImmersiveMode() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersiveMode();
        if (prefs != null) {
            accentColor = prefs.getAccentColor();
            currentStyle = prefs.getScreensaverStyle();
            applyStyleVisibility();
        }
        active = true;
        updateClock();
        refreshTelemetry();
        handler.removeCallbacks(clockRunnable);
        handler.removeCallbacks(telemetryRunnable);
        handler.removeCallbacks(shiftRunnable);
        handler.postDelayed(clockRunnable, CLOCK_INTERVAL_MS);
        handler.postDelayed(telemetryRunnable, TELEMETRY_INTERVAL_MS);
        handler.postDelayed(shiftRunnable, SHIFT_INTERVAL_MS);
    }

    @Override
    protected void onPause() {
        active = false;
        handler.removeCallbacks(clockRunnable);
        handler.removeCallbacks(telemetryRunnable);
        handler.removeCallbacks(shiftRunnable);
        handler.removeCallbacks(hideToastRunnable);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        active = false;
        handler.removeCallbacksAndMessages(null);
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        super.onDestroy();
    }

    private void updateClock() {
        Calendar cal = Calendar.getInstance();
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int min = cal.get(Calendar.MINUTE);
        int sec = cal.get(Calendar.SECOND);
        int year = cal.get(Calendar.YEAR);
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int dow = cal.get(Calendar.DAY_OF_WEEK);

        if (currentStyle == LauncherPrefs.SS_STYLE_FLIP) {
            tvTime.setText(String.format(Locale.US, "%02d", hour));
            if (tvMinute != null) {
                tvMinute.setText(String.format(Locale.US, "%02d", min));
            }
            if (tvMeridiem != null) {
                tvMeridiem.setText(hour < 12 ? "AM" : "PM");
            }
            if (tvSeconds != null) {
                tvSeconds.setText(String.format(Locale.US, "%02d", sec));
            }
            if (lastHour != -1 && lastHour != hour && hourCard != null) {
                pulseCard(hourCard);
            }
            if (lastMin != -1 && lastMin != min && minCard != null) {
                pulseCard(minCard);
            }
        } else if (currentStyle == LauncherPrefs.SS_STYLE_ANALOG) {
            if (analogClock != null) {
                analogClock.setTime(hour, min, sec);
            }
        } else {
            if (tvMinHour != null) {
                tvMinHour.setText(String.format(Locale.US, "%02d", hour));
            }
            if (tvMinMinute != null) {
                tvMinMinute.setText(String.format(Locale.US, "%02d", min));
            }
            if (tvMinColon != null) {
                tvMinColon.setAlpha(0.88f);
            }
            if (tvMinSeconds != null) {
                tvMinSeconds.setText(String.format(Locale.US, "%02d", sec));
            }
        }

        lastHour = hour;
        lastMin = min;

        String wd = (dow >= 1 && dow <= 7) ? WEEKDAYS_ZH[dow] : "";
        tvDate.setText(String.format(Locale.US, "%04d/%02d/%02d  %s", year, month, day, wd));
    }

    private void pulseCard(final View card) {
        card.animate().cancel();
        card.animate().scaleY(0.92f).alpha(0.75f).setDuration(110L).withEndAction(new Runnable() {
            @Override
            public void run() {
                card.animate().scaleY(1.0f).alpha(1.0f).setDuration(160L).start();
            }
        }).start();
    }

    private void refreshTelemetry() {
        if (executor == null || executor.isShutdown()) return;
        final ScreensaverActivity self = this;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                SysInfoReader.Snapshot snap = null;
                try {
                    snap = SysInfoReader.read(self.getApplicationContext());
                } catch (Throwable ignored) {
                }
                final SysInfoReader.Snapshot s = snap;
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!active || s == null) return;
                        String cpuPart = s.cpuTempC > 0 ? ("CPU " + s.cpuTempC + "°C") : "CPU --°C";
                        String ramPart = s.ramTotalMb > 0 ? ("RAM " + s.ramUsedPct + "%") : "RAM --%";
                        String netPart = (s.isConnected && s.ip != null && s.ip.length() > 0 && !"--".equals(s.ip))
                                ? s.ip
                                : (s.isConnected ? (s.isEthernet ? "ETH" : "WIFI") : "OFFLINE");
                        String upPart = (s.uptime != null && s.uptime.length() > 0) ? ("UP " + s.uptime) : "";

                        StringBuilder sb = new StringBuilder();
                        sb.append(cpuPart).append("  ·  ").append(ramPart).append("  ·  ").append(netPart);
                        if (upPart.length() > 0) {
                            sb.append("  ·  ").append(upPart);
                        }
                        tvTelemetry.setText(sb.toString());

                        if (s.cpuTempC >= 60) {
                            tvTelemetry.setTextColor(SysInfoReader.getTempColor(s.cpuTempC, accentColor));
                        } else {
                            tvTelemetry.setTextColor(0xFF94A3B8);
                        }
                    }
                });
            }
        });
    }

    private void shiftContent() {
        if (contentView == null) return;
        float dx = random.nextInt(SHIFT_MAX_PX * 2 + 1) - SHIFT_MAX_PX;
        float dy = random.nextInt(SHIFT_MAX_PX * 2 + 1) - SHIFT_MAX_PX;
        contentView.animate()
                .translationX(dx)
                .translationY(dy)
                .setDuration(900L)
                .start();
    }

    private void wakeUp() {
        if (dismissing) return;
        dismissing = true;
        finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int code = event.getKeyCode();
            if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
                cycleStyle(-1);
                return true;
            }
            if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
                cycleStyle(1);
                return true;
            }
            if (event.getRepeatCount() == 0) {
                wakeUp();
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        wakeUp();
    }
}
