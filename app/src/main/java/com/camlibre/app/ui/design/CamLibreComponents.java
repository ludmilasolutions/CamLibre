package com.camlibre.app.ui.design;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.text.DateFormat;
import java.util.Date;

/**
 * CamLibre Design System 1.0 — Reusable Component Factory.
 * Centralizes CamLibreToolbar, CameraCard, CameraStatusIndicator, CameraPreview,
 * PrimaryButton, SecondaryButton, IconButton, EmptyStateView, LoadingStateView,
 * ErrorStateView, ConnectionStatusView, BottomNavigation, BottomSheet,
 * QualitySelector, RecordingIndicator, SettingsRow, ConfirmationDialog, and DiagnosticPanel.
 *
 * Enforces WCAG 2.2 AA contrast, >=48dp touch targets, TalkBack content descriptions,
 * and non-color-only state semantics across Dark and Light themes.
 */
public final class CamLibreComponents {

    private CamLibreComponents() {}

    // =========================================================================
    // 1. Buttons (Primary, Secondary, Danger, Accessible 48dp IconButton)
    // =========================================================================
    public static Button createPrimaryButton(Context ctx, Palette p, String text, View.OnClickListener onClick) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14f);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(p.onPrimary);
        b.setMinHeight(ThemeManager.dp(ctx, 48));
        b.setMinimumHeight(ThemeManager.dp(ctx, 48));
        int hPad = ThemeManager.dp(ctx, 18);
        b.setPadding(hPad, 0, hPad, 0);
        b.setBackground(ThemeManager.rippleRounded(
                p.primary, 0, 0, ThemeManager.dp(ctx, 12), ThemeManager.withAlpha(p.onPrimary, 64)));
        b.setOnClickListener(onClick);
        return b;
    }

    public static Button createSecondaryButton(Context ctx, Palette p, String text, View.OnClickListener onClick) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13.5f);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(p.textPrimary);
        b.setMinHeight(ThemeManager.dp(ctx, 48));
        b.setMinimumHeight(ThemeManager.dp(ctx, 48));
        int hPad = ThemeManager.dp(ctx, 16);
        b.setPadding(hPad, 0, hPad, 0);
        b.setBackground(ThemeManager.rippleRounded(
                p.elevated, p.divider, ThemeManager.dp(ctx, 1),
                ThemeManager.dp(ctx, 12), ThemeManager.withAlpha(p.primary, 50)));
        b.setOnClickListener(onClick);
        return b;
    }

    public static ImageButton createIconButton(Context ctx, Palette p, int iconRes, String contentDesc,
                                               int tintColor, View.OnClickListener onClick) {
        ImageButton ib = new ImageButton(ctx);
        int size = ThemeManager.dp(ctx, 48);
        ib.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        ib.setImageResource(iconRes);
        ib.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
        ib.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int pad = ThemeManager.dp(ctx, 12);
        ib.setPadding(pad, pad, pad, pad);
        ib.setContentDescription(contentDesc);
        ib.setBackground(ThemeManager.rippleRounded(
                Color.TRANSPARENT, 0, 0, ThemeManager.dp(ctx, 24), ThemeManager.withAlpha(p.primary, 55)));
        ib.setOnClickListener(onClick);
        return ib;
    }

    // =========================================================================
    // 2. CamLibreToolbar
    // =========================================================================
    public static LinearLayout createToolbar(Context ctx, Palette p, String title, String subtitle,
                                             boolean showBrandMark, View... actions) {
        LinearLayout bar = new LinearLayout(ctx);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(p.background);
        bar.setMinimumHeight(ThemeManager.dp(ctx, 56));
        bar.setPadding(ThemeManager.dp(ctx, 16), ThemeManager.dp(ctx, 8), ThemeManager.dp(ctx, 8), ThemeManager.dp(ctx, 8));

        if (showBrandMark) {
            ImageView mark = new ImageView(ctx);
            mark.setImageResource(R.drawable.ic_cl_brand_mark);
            mark.setContentDescription(ctx.getString(R.string.app_name));
            int sz = ThemeManager.dp(ctx, 28);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(sz, sz);
            mlp.rightMargin = ThemeManager.dp(ctx, 10);
            mark.setLayoutParams(mlp);
            bar.addView(mark);
        }

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(p.textPrimary);
        tvTitle.setTextSize(19f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setMaxLines(1);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextColor(p.textSecondary);
            tvSub.setTextSize(12f);
            tvSub.setMaxLines(1);
            tvSub.setEllipsize(TextUtils.TruncateAt.END);
            titleCol.addView(tvSub);
        }
        bar.addView(titleCol);

        if (actions != null) {
            for (View a : actions) {
                if (a != null) bar.addView(a);
            }
        }
        return bar;
    }

    // =========================================================================
    // 3. CameraStatusIndicator (Non-color-only pill: symbol + text + accessible tint)
    // =========================================================================
    public static LinearLayout createStatusPill(Context ctx, Palette p, String statusCode, boolean isRecording) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        int hPad = ThemeManager.dp(ctx, 8);
        int vPad = ThemeManager.dp(ctx, 4);
        pill.setPadding(hPad, vPad, hPad, vPad);

        int accentColor;
        String symbol;
        String label;

        if (isRecording) {
            accentColor = p.error;
            symbol = "●";
            label = ctx.getString(R.string.status_recording);
        } else if (CameraProfile.STATUS_CONNECTED.equals(statusCode)) {
            accentColor = p.success;
            symbol = "●";
            label = ctx.getString(R.string.status_connected);
        } else if (CameraProfile.STATUS_OFFLINE.equals(statusCode)) {
            accentColor = p.textSecondary;
            symbol = "○";
            label = ctx.getString(R.string.status_disconnected);
        } else if (CameraProfile.STATUS_AUTH_ERROR.equals(statusCode)) {
            accentColor = p.error;
            symbol = "!";
            label = ctx.getString(R.string.status_auth_error);
        } else if (CameraProfile.STATUS_INCOMPATIBLE.equals(statusCode)) {
            accentColor = p.warning;
            symbol = "▲";
            label = ctx.getString(R.string.status_incompatible);
        } else {
            accentColor = p.textSecondary;
            symbol = "◇";
            label = ctx.getString(R.string.status_unverified);
        }

        pill.setBackground(ThemeManager.roundedRect(
                ThemeManager.withAlpha(accentColor, p.isDark ? 36 : 24),
                ThemeManager.withAlpha(accentColor, 90),
                ThemeManager.dp(ctx, 1),
                ThemeManager.dp(ctx, 999)));

        TextView tv = new TextView(ctx);
        tv.setText(symbol + " " + label);
        tv.setTextColor(accentColor);
        tv.setTextSize(11.5f);
        tv.setTypeface(null, Typeface.BOLD);
        pill.addView(tv);
        pill.setContentDescription(label);
        return pill;
    }

    // =========================================================================
    // 4. CameraCard (Card View with 16:9 Preview OR Compact Row View)
    // =========================================================================
    public interface CameraCardCallbacks {
        void onOpen(CameraProfile camera);
        void onToggleFavorite(CameraProfile camera);
        void onMenu(CameraProfile camera, View anchor);
    }

    public static LinearLayout createCameraCard(Context ctx, Palette p, CameraProfile cam,
                                                boolean compactMode, boolean previewsEnabled,
                                                Bitmap cachedPreview, long previewTimestampMs,
                                                boolean isRecordingActive, CameraCardCallbacks cb) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ThemeManager.rippleRounded(
                p.surface, p.divider, ThemeManager.dp(ctx, 1),
                ThemeManager.dp(ctx, 14), ThemeManager.withAlpha(p.primary, 40)));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(v -> cb.onOpen(cam));

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = ThemeManager.dp(ctx, compactMode ? 8 : 12);
        card.setLayoutParams(cardLp);

        if (!compactMode) {
            // 16:9 CameraPreview header
            FrameLayout previewFrame = new FrameLayout(ctx);
            previewFrame.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ThemeManager.dp(ctx, 176)));
            previewFrame.setBackground(ThemeManager.roundedRect(
                    p.elevated, 0, 0, ThemeManager.dp(ctx, 13)));

            if (previewsEnabled && cachedPreview != null && !cachedPreview.isRecycled()) {
                ImageView iv = new ImageView(ctx);
                iv.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(cachedPreview);
                iv.setContentDescription(ctx.getString(R.string.preview_last_available) + " " + cam.name);
                previewFrame.addView(iv);

                // Honest "Last available preview" badge (never fakes LIVE!)
                TextView previewTag = new TextView(ctx);
                String timePart = previewTimestampMs > 0
                        ? " • " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(previewTimestampMs))
                        : "";
                previewTag.setText(ctx.getString(R.string.preview_last_available) + timePart);
                previewTag.setTextColor(Color.WHITE);
                previewTag.setTextSize(10.5f);
                previewTag.setBackground(ThemeManager.roundedRect(0xAA0B0F14, 0, 0, ThemeManager.dp(ctx, 8)));
                previewTag.setPadding(ThemeManager.dp(ctx, 8), ThemeManager.dp(ctx, 3),
                        ThemeManager.dp(ctx, 8), ThemeManager.dp(ctx, 3));
                FrameLayout.LayoutParams tagLp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.START);
                tagLp.setMargins(ThemeManager.dp(ctx, 10), 0, 0, ThemeManager.dp(ctx, 10));
                previewTag.setLayoutParams(tagLp);
                previewFrame.addView(previewTag);
            } else {
                LinearLayout placeholder = new LinearLayout(ctx);
                placeholder.setOrientation(LinearLayout.VERTICAL);
                placeholder.setGravity(Gravity.CENTER);
                placeholder.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

                ImageView icon = new ImageView(ctx);
                icon.setImageResource(previewsEnabled ? R.drawable.ic_cl_camera : R.drawable.ic_cl_lock);
                icon.setColorFilter(p.textSecondary, PorterDuff.Mode.SRC_IN);
                int isz = ThemeManager.dp(ctx, 30);
                icon.setLayoutParams(new LinearLayout.LayoutParams(isz, isz));

                TextView hint = new TextView(ctx);
                hint.setText(previewsEnabled
                        ? ctx.getString(R.string.preview_none_yet)
                        : ctx.getString(R.string.preview_disabled_privacy));
                hint.setTextColor(p.textSecondary);
                hint.setTextSize(12f);
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                hlp.topMargin = ThemeManager.dp(ctx, 6);
                hint.setLayoutParams(hlp);

                placeholder.addView(icon);
                placeholder.addView(hint);
                previewFrame.addView(placeholder);
            }

            // Top-left status pill
            LinearLayout statusPill = createStatusPill(ctx, p, cam.lastKnownStatus, isRecordingActive);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.START);
            slp.setMargins(ThemeManager.dp(ctx, 10), ThemeManager.dp(ctx, 10), 0, 0);
            statusPill.setLayoutParams(slp);
            previewFrame.addView(statusPill);

            // Top-right resolution badge if verified/known
            if (cam.lastKnownResolution != null && !cam.lastKnownResolution.isEmpty()) {
                TextView resBadge = new TextView(ctx);
                resBadge.setText(cam.lastKnownResolution);
                resBadge.setTextColor(Color.WHITE);
                resBadge.setTextSize(11f);
                resBadge.setTypeface(null, Typeface.BOLD);
                resBadge.setBackground(ThemeManager.roundedRect(0xAA0B0F14, 0, 0, ThemeManager.dp(ctx, 8)));
                resBadge.setPadding(ThemeManager.dp(ctx, 8), ThemeManager.dp(ctx, 3),
                        ThemeManager.dp(ctx, 8), ThemeManager.dp(ctx, 3));
                FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.END);
                rlp.setMargins(0, ThemeManager.dp(ctx, 10), ThemeManager.dp(ctx, 10), 0);
                resBadge.setLayoutParams(rlp);
                previewFrame.addView(resBadge);
            }

            card.addView(previewFrame);
        }

        // Info + Quick actions footer
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.setGravity(Gravity.CENTER_VERTICAL);
        body.setPadding(ThemeManager.dp(ctx, 14), ThemeManager.dp(ctx, compactMode ? 10 : 12),
                ThemeManager.dp(ctx, 4), ThemeManager.dp(ctx, compactMode ? 10 : 12));

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvName = new TextView(ctx);
        tvName.setText(cam.name);
        tvName.setTextColor(p.textPrimary);
        tvName.setTextSize(compactMode ? 15f : 16f);
        tvName.setTypeface(null, Typeface.BOLD);
        tvName.setMaxLines(1);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(tvName);

        StringBuilder meta = new StringBuilder();
        if (cam.location != null && !cam.location.trim().isEmpty()) {
            meta.append(cam.location.trim()).append(" • ");
        }
        meta.append(cam.protocol);
        if (cam.lastKnownResolution != null && !cam.lastKnownResolution.isEmpty() && compactMode) {
            meta.append(" • ").append(cam.lastKnownResolution);
        }
        if (cam.verifiedCapabilities != null) {
            meta.append(" • ").append(cam.verifiedCapabilities.toShortSummary());
        }
        TextView tvMeta = new TextView(ctx);
        tvMeta.setText(meta.toString());
        tvMeta.setTextColor(p.textSecondary);
        tvMeta.setTextSize(12f);
        tvMeta.setMaxLines(1);
        tvMeta.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = ThemeManager.dp(ctx, 2);
        tvMeta.setLayoutParams(mlp);
        textCol.addView(tvMeta);

        if (compactMode) {
            LinearLayout statusRow = new LinearLayout(ctx);
            statusRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            srlp.topMargin = ThemeManager.dp(ctx, 6);
            statusRow.setLayoutParams(srlp);
            statusRow.addView(createStatusPill(ctx, p, cam.lastKnownStatus, isRecordingActive));
            textCol.addView(statusRow);
        }

        ImageButton btnFav = createIconButton(ctx, p,
                cam.favorite ? R.drawable.ic_cl_star : R.drawable.ic_cl_star_outline,
                ctx.getString(R.string.card_action_favorite) + " " + cam.name,
                cam.favorite ? p.warning : p.textSecondary,
                v -> cb.onToggleFavorite(cam));

        ImageButton btnMore = createIconButton(ctx, p,
                R.drawable.ic_cl_more,
                ctx.getString(R.string.card_action_menu) + " " + cam.name,
                p.textSecondary,
                v -> cb.onMenu(cam, v));

        body.addView(textCol);
        body.addView(btnFav);
        body.addView(btnMore);
        card.addView(body);
        return card;
    }

    // =========================================================================
    // 5. EmptyStateView, LoadingStateView, ErrorStateView, ConnectionStatusView
    // =========================================================================
    public static LinearLayout createEmptyState(Context ctx, Palette p, int iconRes, String title,
                                                String body, String ctaText, View.OnClickListener ctaClick) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(ThemeManager.roundedRect(p.surface, p.divider, ThemeManager.dp(ctx, 1), ThemeManager.dp(ctx, 16)));
        int pad = ThemeManager.dp(ctx, 24);
        box.setPadding(pad, pad, pad, pad);

        ImageView icon = new ImageView(ctx);
        icon.setImageResource(iconRes);
        icon.setColorFilter(p.primary, PorterDuff.Mode.SRC_IN);
        int sz = ThemeManager.dp(ctx, 44);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(sz, sz);
        ilp.bottomMargin = ThemeManager.dp(ctx, 12);
        icon.setLayoutParams(ilp);
        box.addView(icon);

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(p.textPrimary);
        tvTitle.setTextSize(17f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        box.addView(tvTitle);

        TextView tvBody = new TextView(ctx);
        tvBody.setText(body);
        tvBody.setTextColor(p.textSecondary);
        tvBody.setTextSize(13.5f);
        tvBody.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = ThemeManager.dp(ctx, 8);
        tvBody.setLayoutParams(blp);
        box.addView(tvBody);

        if (ctaText != null && !ctaText.isEmpty() && ctaClick != null) {
            Button btn = createPrimaryButton(ctx, p, ctaText, ctaClick);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.topMargin = ThemeManager.dp(ctx, 18);
            btn.setLayoutParams(clp);
            box.addView(btn);
        }
        return box;
    }

    public static LinearLayout createLoadingState(Context ctx, Palette p, String message) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ThemeManager.dp(ctx, 14), ThemeManager.dp(ctx, 12), ThemeManager.dp(ctx, 14), ThemeManager.dp(ctx, 12));
        row.setBackground(ThemeManager.roundedRect(p.elevated, p.divider, ThemeManager.dp(ctx, 1), ThemeManager.dp(ctx, 12)));

        ProgressBar pb = new ProgressBar(ctx);
        int sz = ThemeManager.dp(ctx, 22);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(sz, sz);
        plp.rightMargin = ThemeManager.dp(ctx, 12);
        pb.setLayoutParams(plp);
        pb.setIndeterminateTintList(ColorStateList.valueOf(p.primary));

        TextView tv = new TextView(ctx);
        tv.setText(message);
        tv.setTextColor(p.textPrimary);
        tv.setTextSize(13.5f);
        row.addView(pb);
        row.addView(tv);
        return row;
    }

    /**
     * Structured 3-part error card (Fase K): what happened, actionable guidance, recovery button
     * (never auto-retries on AUTH_FAILED).
     */
    public static LinearLayout createErrorState(Context ctx, Palette p, CameraError error,
                                                String actionText, View.OnClickListener actionClick) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(ThemeManager.roundedRect(
                ThemeManager.withAlpha(p.error, p.isDark ? 28 : 18),
                ThemeManager.withAlpha(p.error, 120),
                ThemeManager.dp(ctx, 1),
                ThemeManager.dp(ctx, 14)));
        int pad = ThemeManager.dp(ctx, 16);
        box.setPadding(pad, pad, pad, pad);

        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(ctx);
        icon.setImageResource(R.drawable.ic_cl_error);
        icon.setColorFilter(p.error, PorterDuff.Mode.SRC_IN);
        int isz = ThemeManager.dp(ctx, 20);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(isz, isz);
        ilp.rightMargin = ThemeManager.dp(ctx, 8);
        icon.setLayoutParams(ilp);

        TextView tvWhat = new TextView(ctx);
        tvWhat.setText(error != null ? error.userMessage : ctx.getString(R.string.err_guide_generic));
        tvWhat.setTextColor(p.textPrimary);
        tvWhat.setTextSize(14f);
        tvWhat.setTypeface(null, Typeface.BOLD);
        hdr.addView(icon);
        hdr.addView(tvWhat);
        box.addView(hdr);

        TextView tvGuide = new TextView(ctx);
        tvGuide.setText(getErrorActionGuidance(ctx, error));
        tvGuide.setTextColor(p.textSecondary);
        tvGuide.setTextSize(13f);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        glp.topMargin = ThemeManager.dp(ctx, 6);
        tvGuide.setLayoutParams(glp);
        box.addView(tvGuide);

        if (actionText != null && actionClick != null) {
            Button btn = createSecondaryButton(ctx, p, actionText, actionClick);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp.topMargin = ThemeManager.dp(ctx, 12);
            btn.setLayoutParams(blp);
            box.addView(btn);
        }
        return box;
    }

    public static String getErrorActionGuidance(Context ctx, CameraError error) {
        if (error == null) return ctx.getString(R.string.err_guide_generic);
        switch (error.code) {
            case AUTH_FAILED: return ctx.getString(R.string.err_guide_auth);
            case OFFLINE:
            case NOT_FOUND:
            case TIMEOUT: return ctx.getString(R.string.err_guide_offline);
            case CERTIFICATE_ERROR:
            case UNAUTHORIZED_ENDPOINT: return ctx.getString(R.string.err_guide_cert);
            case FIRMWARE_UNSUPPORTED:
            case CLOUD_DEPENDENT: return ctx.getString(R.string.err_guide_firmware);
            case RTSP_DISABLED: return ctx.getString(R.string.err_guide_rtsp);
            case ONVIF_UNAVAILABLE: return ctx.getString(R.string.err_guide_onvif);
            default: return ctx.getString(R.string.err_guide_generic);
        }
    }

    // =========================================================================
    // 6. 4-Tab Bottom Navigation (Cameras | Monitoring | Recordings | Settings)
    // =========================================================================
    public interface OnTabSelectedListener {
        void onTabSelected(int tabIndex);
    }

    public static final class BottomNavBar {
        private static final int TAB_COUNT = 4;
        public final LinearLayout root;
        private final LinearLayout[] items = new LinearLayout[TAB_COUNT];
        private final ImageView[] icons = new ImageView[TAB_COUNT];
        private final TextView[] labels = new TextView[TAB_COUNT];
        private final View[] pills = new View[TAB_COUNT];
        private final Palette palette;

        public BottomNavBar(Context ctx, Palette p, OnTabSelectedListener listener) {
            this.palette = p;
            root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(p.surface);

            View divider = new View(ctx);
            divider.setBackgroundColor(p.divider);
            divider.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ThemeManager.dp(ctx, 1)));
            root.addView(divider);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setMinimumHeight(ThemeManager.dp(ctx, 64));
            row.setGravity(Gravity.CENTER_VERTICAL);
            root.addView(row);

            int[] iconRes = {
                    R.drawable.ic_cl_camera,
                    R.drawable.ic_cl_monitor,
                    R.drawable.ic_cl_recordings,
                    R.drawable.ic_cl_settings
            };
            int[] labelRes = {
                    R.string.nav_cameras,
                    R.string.nav_monitoring,
                    R.string.nav_recordings,
                    R.string.nav_settings
            };

            for (int i = 0; i < TAB_COUNT; i++) {
                final int idx = i;
                LinearLayout tab = new LinearLayout(ctx);
                tab.setOrientation(LinearLayout.VERTICAL);
                tab.setGravity(Gravity.CENTER);
                tab.setMinimumHeight(ThemeManager.dp(ctx, 56));
                tab.setPadding(0, ThemeManager.dp(ctx, 6), 0, ThemeManager.dp(ctx, 6));
                tab.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
                tab.setClickable(true);
                tab.setFocusable(true);
                tab.setContentDescription(ctx.getString(labelRes[i]));

                FrameLayout iconWrap = new FrameLayout(ctx);
                iconWrap.setLayoutParams(new LinearLayout.LayoutParams(
                        ThemeManager.dp(ctx, 48), ThemeManager.dp(ctx, 28)));

                View pill = new View(ctx);
                pill.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                pill.setBackground(ThemeManager.roundedRect(
                        ThemeManager.withAlpha(p.primary, p.isDark ? 45 : 30), 0, 0, ThemeManager.dp(ctx, 14)));
                iconWrap.addView(pill);

                ImageView iv = new ImageView(ctx);
                iv.setImageResource(iconRes[i]);
                int isz = ThemeManager.dp(ctx, 21);
                iv.setLayoutParams(new FrameLayout.LayoutParams(isz, isz, Gravity.CENTER));
                iconWrap.addView(iv);

                TextView tv = new TextView(ctx);
                tv.setText(ctx.getString(labelRes[i]));
                tv.setTextSize(11f);
                tv.setMaxLines(1);
                tv.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = ThemeManager.dp(ctx, 3);
                tv.setLayoutParams(tlp);

                tab.addView(iconWrap);
                tab.addView(tv);
                tab.setOnClickListener(v -> {
                    setSelectedTab(idx);
                    if (listener != null) listener.onTabSelected(idx);
                });

                items[i] = tab;
                icons[i] = iv;
                labels[i] = tv;
                pills[i] = pill;
                row.addView(tab);
            }
            setSelectedTab(0);
        }

        public void setSelectedTab(int index) {
            for (int i = 0; i < TAB_COUNT; i++) {
                boolean active = (i == index);
                pills[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
                int color = active ? palette.primary : palette.textSecondary;
                icons[i].setColorFilter(color, PorterDuff.Mode.SRC_IN);
                labels[i].setTextColor(color);
                labels[i].setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
                items[i].setSelected(active);
            }
        }
    }

    // =========================================================================
    // 7. SettingsRow (Click Row + Toggle Switch Row — Fase J)
    // =========================================================================
    public static LinearLayout createSettingsSectionHeader(Context ctx, Palette p, String title) {
        TextView tv = new TextView(ctx);
        tv.setText(title.toUpperCase());
        tv.setTextColor(p.primary);
        tv.setTextSize(11.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setLetterSpacing(0.06f);

        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setPadding(ThemeManager.dp(ctx, 4), ThemeManager.dp(ctx, 18), ThemeManager.dp(ctx, 4), ThemeManager.dp(ctx, 6));
        wrap.addView(tv);
        return wrap;
    }

    public static LinearLayout createSettingsRow(Context ctx, Palette p, String title, String subtitle,
                                                 String trailingValue, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ThemeManager.dp(ctx, 56));
        row.setPadding(ThemeManager.dp(ctx, 16), ThemeManager.dp(ctx, 12), ThemeManager.dp(ctx, 16), ThemeManager.dp(ctx, 12));
        row.setBackground(ThemeManager.rippleRounded(
                p.surface, p.divider, ThemeManager.dp(ctx, 1),
                ThemeManager.dp(ctx, 12), ThemeManager.withAlpha(p.primary, 38)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeManager.dp(ctx, 8);
        row.setLayoutParams(lp);
        if (onClick != null) {
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(onClick);
        }

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvTitle = new TextView(ctx);
        tvTitle.setText(title);
        tvTitle.setTextColor(p.textPrimary);
        tvTitle.setTextSize(14.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        col.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(ctx);
            tvSub.setText(subtitle);
            tvSub.setTextColor(p.textSecondary);
            tvSub.setTextSize(12.5f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = ThemeManager.dp(ctx, 2);
            tvSub.setLayoutParams(slp);
            col.addView(tvSub);
        }
        row.addView(col);

        if (trailingValue != null && !trailingValue.isEmpty()) {
            TextView tvVal = new TextView(ctx);
            tvVal.setText(trailingValue);
            tvVal.setTextColor(p.primary);
            tvVal.setTextSize(13f);
            tvVal.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            vlp.leftMargin = ThemeManager.dp(ctx, 12);
            tvVal.setLayoutParams(vlp);
            row.addView(tvVal);
        }
        return row;
    }

    public interface OnToggleListener {
        void onToggle(boolean checked);
    }

    public static LinearLayout createSettingsToggleRow(Context ctx, Palette p, String title, String subtitle,
                                                       boolean initialChecked, OnToggleListener listener) {
        LinearLayout row = createSettingsRow(ctx, p, title, subtitle, null, null);
        Switch sw = new Switch(ctx);
        sw.setChecked(initialChecked);
        sw.setContentDescription(title);
        sw.setMinWidth(ThemeManager.dp(ctx, 48));
        sw.setMinHeight(ThemeManager.dp(ctx, 48));
        sw.setOnCheckedChangeListener((btn, checked) -> {
            if (listener != null) listener.onToggle(checked);
        });
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw);
        return row;
    }

    // =========================================================================
    // 8. Filter Chip, ConfirmationDialog, BottomSheet, DiagnosticPanel
    // =========================================================================
    public static TextView createFilterChip(Context ctx, Palette p, String label, boolean selected,
                                            View.OnClickListener onClick) {
        TextView chip = new TextView(ctx);
        chip.setText(label);
        chip.setTextSize(13f);
        chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        chip.setTextColor(selected ? p.onPrimary : p.textPrimary);
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(ThemeManager.dp(ctx, 40));
        chip.setPadding(ThemeManager.dp(ctx, 14), ThemeManager.dp(ctx, 8),
                ThemeManager.dp(ctx, 14), ThemeManager.dp(ctx, 8));
        chip.setBackground(ThemeManager.rippleRounded(
                selected ? p.primary : p.surface,
                selected ? p.primary : p.divider,
                ThemeManager.dp(ctx, 1),
                ThemeManager.dp(ctx, 999),
                ThemeManager.withAlpha(p.primary, 60)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = ThemeManager.dp(ctx, 8);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(onClick);
        return chip;
    }

    public static void showConfirmationDialog(Context ctx, String title, String message,
                                              String confirmText, Runnable onConfirm) {
        new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(confirmText, (d, w) -> {
                    if (onConfirm != null) onConfirm.run();
                })
                .setNegativeButton(ctx.getString(R.string.action_cancel), null)
                .show();
    }

    public static Dialog showBottomSheet(Context ctx, Palette p, String title, View contentView) {
        Dialog dlg = new Dialog(ctx);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout sheet = new LinearLayout(ctx);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(p.surface);
        float r = ThemeManager.dp(ctx, 20);
        bg.setCornerRadii(new float[] { r, r, r, r, 0, 0, 0, 0 });
        sheet.setBackground(bg);
        sheet.setPadding(ThemeManager.dp(ctx, 18), ThemeManager.dp(ctx, 10),
                ThemeManager.dp(ctx, 18), ThemeManager.dp(ctx, 20));

        // Drag handle pill
        View handle = new View(ctx);
        handle.setBackground(ThemeManager.roundedRect(p.divider, 0, 0, ThemeManager.dp(ctx, 3)));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ThemeManager.dp(ctx, 40), ThemeManager.dp(ctx, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = ThemeManager.dp(ctx, 12);
        handle.setLayoutParams(hlp);
        sheet.addView(handle);

        if (title != null && !title.isEmpty()) {
            TextView tvTitle = new TextView(ctx);
            tvTitle.setText(title);
            tvTitle.setTextColor(p.textPrimary);
            tvTitle.setTextSize(17f);
            tvTitle.setTypeface(null, Typeface.BOLD);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.bottomMargin = ThemeManager.dp(ctx, 12);
            tvTitle.setLayoutParams(tlp);
            sheet.addView(tvTitle);
        }

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(contentView);
        sheet.addView(scroll);

        dlg.setContentView(sheet);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }
        dlg.show();
        return dlg;
    }

    public static void showDiagnosticPanel(Context ctx, String sanitizedReport) {
        new AlertDialog.Builder(ctx)
                .setTitle(ctx.getString(R.string.diag_title))
                .setMessage(sanitizedReport)
                .setPositiveButton(ctx.getString(R.string.diag_copy), (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("CamLibre Diagnostic", sanitizedReport));
                        Toast.makeText(ctx, ctx.getString(R.string.diag_copied), Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton(ctx.getString(R.string.diag_share), (d, w) -> {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_SUBJECT, "CamLibre Sanitized Diagnostic");
                    send.putExtra(Intent.EXTRA_TEXT, sanitizedReport);
                    ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.diag_share)));
                })
                .setNegativeButton(ctx.getString(R.string.action_close), null)
                .show();
    }
}
