package com.nextgen.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

/**
 * Minimalist Braun / Bauhaus precision analog watch dial drawn in pure Canvas.
 * Zero Bitmap allocations, zero allocations in onDraw(), OLED-friendly dark dial.
 */
public class AnalogClockView extends View {

    private static final int COLOR_DIAL_FILL = 0xFF0C0F14;
    private static final int COLOR_DIAL_RIM = 0xFF283244;
    private static final int COLOR_TICK_MINOR = 0xFF3A4659;
    private static final int COLOR_TICK_HOUR = 0xFF94A3B8;
    private static final int COLOR_TICK_QUARTER = 0xFFE6E9EE;
    private static final int COLOR_NUMERAL = 0xFFCBD5E1;
    private static final int COLOR_HAND_HOUR = 0xFFF1F5F9;
    private static final int COLOR_HAND_MINUTE = 0xFFE2E8F0;
    private static final int COLOR_PIN_CENTER = 0xFF0C0F14;

    private final Paint dialPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hourHandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint minHandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint secHandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int accentColor = 0xFF38BDF8;
    private int hour = 0;
    private int minute = 0;
    private int second = 0;
    private float density = 1.5f;

    public AnalogClockView(Context context) {
        super(context);
        init(context);
    }

    public AnalogClockView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public AnalogClockView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context ctx) {
        density = ctx.getResources().getDisplayMetrics().density;

        dialPaint.setStyle(Paint.Style.FILL);
        dialPaint.setColor(COLOR_DIAL_FILL);

        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(dp(1.8f));
        rimPaint.setColor(COLOR_DIAL_RIM);

        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);

        textPaint.setColor(COLOR_NUMERAL);
        textPaint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);

        hourHandPaint.setStyle(Paint.Style.STROKE);
        hourHandPaint.setStrokeCap(Paint.Cap.ROUND);
        hourHandPaint.setColor(COLOR_HAND_HOUR);

        minHandPaint.setStyle(Paint.Style.STROKE);
        minHandPaint.setStrokeCap(Paint.Cap.ROUND);
        minHandPaint.setColor(COLOR_HAND_MINUTE);

        secHandPaint.setStyle(Paint.Style.STROKE);
        secHandPaint.setStrokeCap(Paint.Cap.ROUND);
        secHandPaint.setColor(accentColor);

        hubPaint.setStyle(Paint.Style.FILL);
    }

    public void setAccentColor(int color) {
        this.accentColor = color;
        secHandPaint.setColor(Color.argb(
                0xEE,
                Color.red(color),
                Color.green(color),
                Color.blue(color)
        ));
        invalidate();
    }

    public void setTime(int hour, int minute, int second) {
        this.hour = hour;
        this.minute = minute;
        this.second = second;
        invalidate();
    }

    private float dp(float v) {
        return v * density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float radius = Math.min(w, h) * 0.5f - dp(6f);
        if (radius <= 0f) return;

        // 1. Matte dark watch face + precision outer rim
        canvas.drawCircle(cx, cy, radius, dialPaint);
        canvas.drawCircle(cx, cy, radius, rimPaint);

        // 2. 60 precision tick marks
        float outerTick = radius - dp(12f);
        for (int i = 0; i < 60; i++) {
            double angle = Math.toRadians(i * 6.0 - 90.0);
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);

            float innerTick;
            if (i % 15 == 0) {
                innerTick = outerTick - dp(18f);
                tickPaint.setStrokeWidth(dp(4.0f));
                tickPaint.setColor(i == 0 ? accentColor : COLOR_TICK_QUARTER);
            } else if (i % 5 == 0) {
                innerTick = outerTick - dp(13f);
                tickPaint.setStrokeWidth(dp(2.6f));
                tickPaint.setColor(COLOR_TICK_HOUR);
            } else {
                innerTick = outerTick - dp(6.5f);
                tickPaint.setStrokeWidth(dp(1.3f));
                tickPaint.setColor(COLOR_TICK_MINOR);
            }

            canvas.drawLine(
                    cx + cos * innerTick,
                    cy + sin * innerTick,
                    cx + cos * outerTick,
                    cy + sin * outerTick,
                    tickPaint
            );
        }

        // 3. Minimalist bold quarter numerals (12, 3, 6, 9)
        float numSize = Math.max(dp(20f), radius * 0.165f);
        textPaint.setTextSize(numSize);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textBaselineOffset = -(fm.ascent + fm.descent) * 0.5f;
        float numRadius = radius - dp(50f);

        canvas.drawText("12", cx, cy - numRadius + textBaselineOffset, textPaint);
        canvas.drawText("3", cx + numRadius, cy + textBaselineOffset, textPaint);
        canvas.drawText("6", cx, cy + numRadius + textBaselineOffset, textPaint);
        canvas.drawText("9", cx - numRadius, cy + textBaselineOffset, textPaint);

        // 4. Sculpted continuous hands
        float hour12 = (hour % 12) + (minute / 60f) + (second / 3600f);
        float minSmooth = minute + (second / 60f);

        double hourAngle = Math.toRadians(hour12 * 30.0 - 90.0);
        double minAngle = Math.toRadians(minSmooth * 6.0 - 90.0);
        double secAngle = Math.toRadians(second * 6.0 - 90.0);

        // Hour hand
        hourHandPaint.setStrokeWidth(Math.max(dp(7.5f), radius * 0.052f));
        drawHand(canvas, cx, cy, hourAngle, radius * 0.52f, radius * 0.12f, hourHandPaint);

        // Minute hand
        minHandPaint.setStrokeWidth(Math.max(dp(5.0f), radius * 0.034f));
        drawHand(canvas, cx, cy, minAngle, radius * 0.74f, radius * 0.14f, minHandPaint);

        // Center base collar
        hubPaint.setColor(COLOR_HAND_MINUTE);
        canvas.drawCircle(cx, cy, dp(8.5f), hubPaint);

        // Second hand (crisp accent sweep)
        secHandPaint.setStrokeWidth(dp(2.4f));
        drawHand(canvas, cx, cy, secAngle, radius * 0.84f, radius * 0.19f, secHandPaint);

        // Precision center pin
        hubPaint.setColor(accentColor);
        canvas.drawCircle(cx, cy, dp(5.5f), hubPaint);
        hubPaint.setColor(COLOR_PIN_CENTER);
        canvas.drawCircle(cx, cy, dp(2.4f), hubPaint);
    }

    private void drawHand(Canvas canvas, float cx, float cy, double angle,
                          float forwardLen, float tailLen, Paint paint) {
        float cos = (float) Math.cos(angle);
        float sin = (float) Math.sin(angle);
        canvas.drawLine(
                cx - cos * tailLen,
                cy - sin * tailLen,
                cx + cos * forwardLen,
                cy + sin * forwardLen,
                paint
        );
    }
}
