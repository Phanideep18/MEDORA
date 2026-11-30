package com.medora.app.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;

import com.medora.app.R;

/** Centralized runtime access to MEDORA's XML color and shape tokens. */
public final class MedoraThemeTokens {
    public final int forestGreen;
    public final int deepForest;
    public final int sageAccent;
    public final int softSage;
    public final int mint;
    public final int freshMint;
    public final int cream;
    public final int surface;
    public final int surfaceSubtle;
    public final int textPrimary;
    public final int textSecondary;
    public final int textMuted;
    public final int success;
    public final int warning;
    public final int error;
    public final int neutral;
    public final int takenSurface;
    public final int missedSurface;
    public final int warningSurface;
    public final int neutralSurface;
    public final int divider;

    private final float density;

    public MedoraThemeTokens(Context context) {
        density = context.getResources().getDisplayMetrics().density;
        forestGreen = context.getColor(R.color.medora_forest_green);
        deepForest = context.getColor(R.color.medora_deep_forest);
        sageAccent = context.getColor(R.color.medora_sage_accent);
        softSage = context.getColor(R.color.medora_soft_sage);
        mint = context.getColor(R.color.medora_mint);
        freshMint = context.getColor(R.color.medora_fresh_mint);
        cream = context.getColor(R.color.medora_cream);
        surface = context.getColor(R.color.medora_surface);
        surfaceSubtle = context.getColor(R.color.medora_surface_subtle);
        textPrimary = context.getColor(R.color.medora_text_primary);
        textSecondary = context.getColor(R.color.medora_text_secondary);
        textMuted = context.getColor(R.color.medora_text_muted);
        success = context.getColor(R.color.medora_success);
        warning = context.getColor(R.color.medora_warning);
        error = context.getColor(R.color.medora_error);
        neutral = context.getColor(R.color.medora_neutral);
        takenSurface = context.getColor(R.color.medora_taken_surface);
        missedSurface = context.getColor(R.color.medora_missed_surface);
        warningSurface = context.getColor(R.color.medora_warning_surface);
        neutralSurface = context.getColor(R.color.medora_neutral_surface);
        divider = context.getColor(R.color.medora_divider);
    }

    public int dp(int value) {
        return Math.round(value * density);
    }

    public GradientDrawable rounded(int fillColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    public GradientDrawable roundedBorder(int fillColor, int borderColor, int strokeDp, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(dp(strokeDp), borderColor);
        return d;
    }

    public GradientDrawable circle(int fillColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setShape(GradientDrawable.OVAL);
        return d;
    }
}
