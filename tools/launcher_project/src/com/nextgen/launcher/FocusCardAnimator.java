package com.nextgen.launcher;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;

/**
 * Crisp minimalist card/panel/pill drawable factory and D-pad focus animator.
 * Instant stroke/fill switch + 120ms hardware-accelerated scaleX/scaleY.
 */
public final class FocusCardAnimator {

    public static final int COLOR_CARD_NORMAL = 0xFF121721;
    public static final int COLOR_CARD_BORDER_NORMAL = 0xFF1F2937;
    public static final int COLOR_CARD_FOCUSED = 0xFF182233;
    public static final int COLOR_PANEL_BG = 0xF010151F;
    public static final int COLOR_PILL_BG = 0xFF111620;
    public static final int COLOR_PILL_BORDER = 0xFF1E293B;

    private static final long FOCUS_DURATION_MS = 120L;
    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator(1.6f);

    private FocusCardAnimator() {
    }

    public static GradientDrawable makeCardBg(boolean focused, int accentColor, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(ctx, radiusDp));
        if (focused) {
            d.setColor(COLOR_CARD_FOCUSED);
            int strokePx = Math.max(2, Math.round(dp(ctx, 1.5f)));
            d.setStroke(strokePx, accentColor);
        } else {
            d.setColor(COLOR_CARD_NORMAL);
            int strokePx = Math.max(1, Math.round(dp(ctx, 1f)));
            d.setStroke(strokePx, COLOR_CARD_BORDER_NORMAL);
        }
        return d;
    }

    public static GradientDrawable makePanelBg(int accentColor, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(ctx, radiusDp));
        d.setColor(COLOR_PANEL_BG);
        int border = Color.argb(
                0x66,
                Color.red(accentColor),
                Color.green(accentColor),
                Color.blue(accentColor)
        );
        int strokePx = Math.max(1, Math.round(dp(ctx, 1f)));
        d.setStroke(strokePx, border);
        return d;
    }

    public static GradientDrawable makePillBg(int fillColor, int strokeColor, float strokeDp, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(ctx, radiusDp));
        d.setColor(fillColor);
        if (strokeDp > 0f) {
            int strokePx = Math.max(1, Math.round(dp(ctx, strokeDp)));
            d.setStroke(strokePx, strokeColor);
        }
        return d;
    }

    public static GradientDrawable makeStrokeOverlay(boolean focused, int accentColor, float radiusDp, Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(ctx, radiusDp));
        d.setColor(Color.TRANSPARENT);
        if (focused) {
            int strokePx = Math.max(3, Math.round(dp(ctx, 2.0f)));
            d.setStroke(strokePx, accentColor);
        } else {
            int strokePx = Math.max(1, Math.round(dp(ctx, 1.0f)));
            d.setStroke(strokePx, 0xCC243044);
        }
        return d;
    }

    public static void clipRounded(View view, final float radiusDp) {
        if (view == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            final float rPx = dp(view.getContext(), radiusDp);
            view.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline outline) {
                    outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), rPx);
                }
            });
            view.setClipToOutline(true);
        }
    }

    public static void applyDockFocus(View cardRoot,
                                      View focusRing,
                                      View bannerScrim,
                                      boolean focused,
                                      int accentColor,
                                      float scale,
                                      float radiusDp) {
        if (cardRoot == null) return;
        Context ctx = cardRoot.getContext();
        if (focusRing != null) {
            focusRing.setBackground(makeStrokeOverlay(focused, accentColor, radiusDp, ctx));
        }
        if (bannerScrim != null && bannerScrim.getVisibility() == View.VISIBLE) {
            bannerScrim.animate().cancel();
            bannerScrim.animate()
                    .alpha(focused ? 0f : 1f)
                    .setDuration(FOCUS_DURATION_MS)
                    .setInterpolator(DECEL)
                    .start();
        }
        cardRoot.animate().cancel();
        float targetScale = focused ? scale : 1.0f;
        cardRoot.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .setDuration(FOCUS_DURATION_MS)
                .setInterpolator(DECEL)
                .start();
        setElevationCompat(cardRoot, focused ? dp(ctx, 5f) : 0f);
    }

    public static void applyFocus(View card, boolean focused, int accentColor, float scale, float radiusDp) {
        if (card == null) return;
        Context ctx = card.getContext();
        card.setBackground(makeCardBg(focused, accentColor, radiusDp, ctx));
        card.animate().cancel();
        float targetScale = focused ? scale : 1.0f;
        card.animate()
                .scaleX(targetScale)
                .scaleY(targetScale)
                .setDuration(FOCUS_DURATION_MS)
                .setInterpolator(DECEL)
                .start();
        setElevationCompat(card, focused ? dp(ctx, 4f) : 0f);
    }

    public static void setElevationCompat(View v, float px) {
        if (v == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            v.setElevation(px);
            v.setTranslationZ(px > 0f ? px * 0.5f : 0f);
        }
    }

    public static float dp(Context ctx, float dp) {
        if (ctx == null || ctx.getResources() == null) return dp;
        return dp * ctx.getResources().getDisplayMetrics().density;
    }
}
