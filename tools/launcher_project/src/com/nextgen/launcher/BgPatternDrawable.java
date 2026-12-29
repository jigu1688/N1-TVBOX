package com.nextgen.launcher;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Pure Canvas obsidian terminal background:
 * - Solid #0B0E14 base
 * - Subtle 28dp spaced 1px #162030 dot matrix
 * - Ultra-soft top horizontal accent hairline gradient (1dp, ~25% peak opacity)
 * Zero Bitmap allocation, single-pass fast hardware Canvas draw.
 */
public class BgPatternDrawable extends Drawable {

    private static final int BASE_COLOR = 0xFF0B0E14;
    private static final int DOT_COLOR = 0xFF162030;
    private static final float DOT_SPACING_DP = 28f;

    private final Paint basePaint = new Paint();
    private final Paint dotPaint = new Paint();
    private final Paint hairlinePaint = new Paint();
    private final float density;

    private int accentColor;
    private float[] cachedDots;
    private int cachedW = -1;
    private int cachedH = -1;
    private int cachedAccent = 0;

    public BgPatternDrawable(int accentColor) {
        this(accentColor, 1.5f);
    }

    public BgPatternDrawable(int accentColor, float density) {
        this.accentColor = accentColor;
        this.density = density > 0f ? density : 1.5f;

        basePaint.setColor(BASE_COLOR);
        basePaint.setStyle(Paint.Style.FILL);

        dotPaint.setColor(DOT_COLOR);
        dotPaint.setStrokeWidth(Math.max(1f, Math.round(this.density * 0.75f)));
        dotPaint.setStrokeCap(Paint.Cap.SQUARE);
        dotPaint.setAntiAlias(false);

        hairlinePaint.setStyle(Paint.Style.FILL);
        hairlinePaint.setAntiAlias(false);
    }

    public void setAccentColor(int color) {
        if (this.accentColor != color) {
            this.accentColor = color;
            this.cachedAccent = 0;
            invalidateSelf();
        }
    }

    private void rebuildCache(Rect bounds) {
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) {
            cachedDots = null;
            return;
        }

        if (w != cachedW || h != cachedH) {
            float step = Math.max(18f, Math.round(DOT_SPACING_DP * density));
            int cols = (int) (w / step) + 1;
            int rows = (int) (h / step) + 1;
            float offsetX = (w - (cols - 1) * step) * 0.5f;
            float offsetY = (h - (rows - 1) * step) * 0.5f;
            if (offsetX < 0f) offsetX = step * 0.5f;
            if (offsetY < 0f) offsetY = step * 0.5f;

            float[] pts = new float[cols * rows * 2];
            int idx = 0;
            for (int r = 0; r < rows; r++) {
                float y = bounds.top + offsetY + r * step;
                if (y > bounds.bottom) break;
                for (int c = 0; c < cols; c++) {
                    float x = bounds.left + offsetX + c * step;
                    if (x > bounds.right) break;
                    pts[idx++] = x;
                    pts[idx++] = y;
                }
            }
            if (idx == pts.length) {
                cachedDots = pts;
            } else {
                float[] trimmed = new float[idx];
                System.arraycopy(pts, 0, trimmed, 0, idx);
                cachedDots = trimmed;
            }
            cachedW = w;
            cachedH = h;
            cachedAccent = 0;
        }

        if (cachedAccent != accentColor) {
            int r = Color.red(accentColor);
            int g = Color.green(accentColor);
            int b = Color.blue(accentColor);
            int peak = Color.argb(0x40, r, g, b); // ~25% opacity
            int soft = Color.argb(0x18, r, g, b);
            int transparent = Color.argb(0x00, r, g, b);

            LinearGradient shader = new LinearGradient(
                    bounds.left, 0f,
                    bounds.right, 0f,
                    new int[]{transparent, soft, peak, soft, transparent},
                    new float[]{0f, 0.22f, 0.50f, 0.78f, 1f},
                    Shader.TileMode.CLAMP
            );
            hairlinePaint.setShader(shader);
            cachedAccent = accentColor;
        }
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        rebuildCache(bounds);
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (b.isEmpty()) return;

        if (b.width() != cachedW || b.height() != cachedH || cachedAccent != accentColor) {
            rebuildCache(b);
        }

        // 1. Solid obsidian base
        canvas.drawRect(b, basePaint);

        // 2. Crisp 28dp spaced 1px dot matrix
        if (cachedDots != null && cachedDots.length >= 2) {
            canvas.drawPoints(cachedDots, dotPaint);
        }

        // 3. Ultra-soft top horizontal accent hairline (1dp)
        float lineH = Math.max(1f, density);
        canvas.drawRect(b.left, b.top, b.right, b.top + lineH, hairlinePaint);
    }

    @Override
    public void setAlpha(int alpha) {
        // Opaque obsidian canvas; intentionally ignores fade unless needed
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        dotPaint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
