package com.camlibre.app.ui.design;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.Build;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

import com.camlibre.app.R;
import com.camlibre.app.storage.AppPreferences;

/**
 * Central Theme, Color Token, Edge-to-Edge Insets, Motion, and WCAG 2.2 Contrast helper
 * for CamLibre Design System 1.0.
 */
public final class ThemeManager {

    public static final int ANIM_FAST_MS = 140;
    public static final int ANIM_STANDARD_MS = 220;

    public static final class Palette {
        public final boolean isDark;
        public final int background;
        public final int surface;
        public final int elevated;
        public final int primary;
        public final int onPrimary;
        public final int secondary;
        public final int textPrimary;
        public final int textSecondary;
        public final int success;
        public final int warning;
        public final int error;
        public final int divider;
        public final int overlay;

        public Palette(boolean isDark, int background, int surface, int elevated,
                       int primary, int onPrimary, int secondary,
                       int textPrimary, int textSecondary,
                       int success, int warning, int error, int divider, int overlay) {
            this.isDark = isDark;
            this.background = background;
            this.surface = surface;
            this.elevated = elevated;
            this.primary = primary;
            this.onPrimary = onPrimary;
            this.secondary = secondary;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.success = success;
            this.warning = warning;
            this.error = error;
            this.divider = divider;
            this.overlay = overlay;
        }
    }

    public static final Palette DARK_PALETTE = new Palette(
            true,
            0xFF0B0F14, 0xFF131922, 0xFF1C2430,
            0xFF438CFF, 0xFF06101C, 0xFF22D3EE,
            0xFFF4F7FB, 0xFF94A3B8,
            0xFF22C55E, 0xFFF59E0B, 0xFFF87171, 0xFF293241, 0xCC0B0F14
    );

    public static final Palette LIGHT_PALETTE = new Palette(
            false,
            0xFFF4F7FB, 0xFFFFFFFF, 0xFFE8EEF6,
            0xFF1D64D8, 0xFFFFFFFF, 0xFF0891B2,
            0xFF0F172A, 0xFF475569,
            0xFF15803D, 0xFFB45309, 0xFFDC2626, 0xFFCBD5E1, 0xD90B0F14
    );

    private ThemeManager() {}

    public static boolean resolveIsDark(Context context, AppPreferences prefs) {
        AppPreferences.ThemeMode mode = prefs != null ? prefs.getThemeMode() : AppPreferences.ThemeMode.DARK;
        if (mode == AppPreferences.ThemeMode.DARK) return true;
        if (mode == AppPreferences.ThemeMode.LIGHT) return false;
        int nightFlags = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightFlags != Configuration.UI_MODE_NIGHT_NO;
    }

    public static Palette getPalette(Context context, AppPreferences prefs) {
        return resolveIsDark(context, prefs) ? DARK_PALETTE : LIGHT_PALETTE;
    }

    /**
     * Must be called BEFORE super.onCreate() / setContentView() in Activities.
     */
    public static Palette applyActivityTheme(Activity activity, AppPreferences prefs) {
        boolean isDark = resolveIsDark(activity, prefs);
        activity.setTheme(isDark ? R.style.Theme_CamLibre_Dark : R.style.Theme_CamLibre_Light);
        configureSystemBars(activity, isDark);
        return isDark ? DARK_PALETTE : LIGHT_PALETTE;
    }

    @SuppressWarnings("deprecation")
    public static void configureSystemBars(Activity activity, boolean isDark) {
        Window window = activity.getWindow();
        if (window == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
            View decor = window.getDecorView();
            decor.post(() -> {
                WindowInsetsController ctrl = window.getInsetsController();
                if (ctrl != null) {
                    int flags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    ctrl.setSystemBarsAppearance(isDark ? 0 : flags, flags);
                }
            });
        } else {
            int vis = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!isDark) {
                vis |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vis |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            window.getDecorView().setSystemUiVisibility(vis);
        }
    }

    /**
     * Edge-to-edge WindowInsets handler compatible with Android 8–15 (display cutouts + nav bar).
     */
    public static void applyEdgeToEdgePadding(View topView, View bottomView) {
        if (topView != null) {
            final int initTop = topView.getPaddingTop();
            final int initLeft = topView.getPaddingLeft();
            final int initRight = topView.getPaddingRight();
            topView.setOnApplyWindowInsetsListener((v, insets) -> {
                int topInset;
                int leftInset;
                int rightInset;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets sys = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    topInset = sys.top;
                    leftInset = sys.left;
                    rightInset = sys.right;
                } else {
                    topInset = getSystemInsetTopLegacy(insets);
                    leftInset = getSystemInsetLeftLegacy(insets);
                    rightInset = getSystemInsetRightLegacy(insets);
                }
                v.setPadding(initLeft + leftInset, initTop + topInset, initRight + rightInset, v.getPaddingBottom());
                return insets;
            });
        }
        if (bottomView != null) {
            final int initBottom = bottomView.getPaddingBottom();
            final int initLeft = bottomView.getPaddingLeft();
            final int initRight = bottomView.getPaddingRight();
            bottomView.setOnApplyWindowInsetsListener((v, insets) -> {
                int bottomInset;
                int leftInset;
                int rightInset;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets sys = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    bottomInset = sys.bottom;
                    leftInset = sys.left;
                    rightInset = sys.right;
                } else {
                    bottomInset = getSystemInsetBottomLegacy(insets);
                    leftInset = getSystemInsetLeftLegacy(insets);
                    rightInset = getSystemInsetRightLegacy(insets);
                }
                v.setPadding(initLeft + leftInset, v.getPaddingTop(), initRight + rightInset, initBottom + bottomInset);
                return insets;
            });
        }
    }

    @SuppressWarnings("deprecation")
    private static int getSystemInsetTopLegacy(WindowInsets i) { return i.getSystemWindowInsetTop(); }
    @SuppressWarnings("deprecation")
    private static int getSystemInsetBottomLegacy(WindowInsets i) { return i.getSystemWindowInsetBottom(); }
    @SuppressWarnings("deprecation")
    private static int getSystemInsetLeftLegacy(WindowInsets i) { return i.getSystemWindowInsetLeft(); }
    @SuppressWarnings("deprecation")
    private static int getSystemInsetRightLegacy(WindowInsets i) { return i.getSystemWindowInsetRight(); }

    public static boolean shouldReduceMotion(Context ctx, AppPreferences prefs) {
        if (prefs != null && prefs.isReducedMotion()) return true;
        try {
            float scale = Settings.Global.getFloat(
                    ctx.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale == 0f;
        } catch (Exception ignored) {
            return false;
        }
    }

    public static int resolveAttrColor(Context context, int attrRes, int fallback) {
        TypedArray ta = context.obtainStyledAttributes(new int[] { attrRes });
        try {
            return ta.getColor(0, fallback);
        } finally {
            ta.recycle();
        }
    }

    public static int dp(Context ctx, int dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable roundedRect(int fillColor, int strokeColor, int strokePx, float radiusPx) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusPx);
        if (strokePx > 0 && strokeColor != 0) {
            gd.setStroke(strokePx, strokeColor);
        }
        return gd;
    }

    public static RippleDrawable rippleRounded(int fillColor, int strokeColor, int strokePx,
                                               float radiusPx, int rippleColor) {
        GradientDrawable content = roundedRect(fillColor, strokeColor, strokePx, radiusPx);
        GradientDrawable mask = roundedRect(Color.WHITE, 0, 0, radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    /**
     * WCAG 2.2 relative luminance & contrast ratio calculator (unit-tested for AA >= 4.5:1).
     */
    public static double relativeLuminance(int argb) {
        double r = linearize(((argb >> 16) & 0xFF) / 255.0);
        double g = linearize(((argb >> 8) & 0xFF) / 255.0);
        double b = linearize((argb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double c) {
        return c <= 0.04045 ? (c / 12.92) : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    public static double contrastRatio(int fgArgb, int bgArgb) {
        double l1 = relativeLuminance(fgArgb);
        double l2 = relativeLuminance(bgArgb);
        double lighter = Math.max(l1, l2);
        double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }

    public static int withAlpha(int rgb, int alpha0to255) {
        return (rgb & 0x00FFFFFF) | ((Math.max(0, Math.min(255, alpha0to255))) << 24);
    }
}
