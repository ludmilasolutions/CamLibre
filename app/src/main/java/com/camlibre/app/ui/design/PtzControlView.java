package com.camlibre.app.ui.design;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.camlibre.app.R;
import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.ProtocolAdapter;
import com.camlibre.app.ui.design.ThemeManager.Palette;

/**
 * PTZ Control Center (Fase H).
 * Guarantees:
 * - Press-and-hold directional control with automatic STOP on ACTION_UP, ACTION_CANCEL,
 *   detach, or 12-second safety timeout.
 * - Deduplicates repeated commands while held.
 * - Displays optical zoom and presets ONLY when supported by real CameraCapabilities.
 */
public final class PtzControlView extends LinearLayout {

    public static final long SAFETY_STOP_TIMEOUT_MS = 12_000L;

    public interface Listener {
        void onPtzCommand(ProtocolAdapter.PtzCommand command);
        void onPresetsRequested();
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final View opticalZoomRow;
    private final Button btnPresets;

    private ProtocolAdapter.PtzCommand activeCommand = null;
    private final Runnable safetyStopRunnable = () -> forceStop();

    public PtzControlView(Context ctx, Palette p, Listener listener) {
        super(ctx);
        this.listener = listener;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        setBackground(ThemeManager.roundedRect(0xD9131922, 0xFF293241, ThemeManager.dp(ctx, 1), ThemeManager.dp(ctx, 18)));
        int pad = ThemeManager.dp(ctx, 12);
        setPadding(pad, pad, pad, pad);

        TextView header = new TextView(ctx);
        header.setText(ctx.getString(R.string.ptz_title));
        header.setTextColor(Color.WHITE);
        header.setTextSize(12f);
        header.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = ThemeManager.dp(ctx, 8);
        header.setLayoutParams(hlp);
        addView(header);

        // Row 1: UP
        addView(makeHoldButton(ctx, "▲", ctx.getString(R.string.ptz_up), ProtocolAdapter.PtzCommand.UP));

        // Row 2: LEFT | STOP | RIGHT
        LinearLayout mid = new LinearLayout(ctx);
        mid.setOrientation(HORIZONTAL);
        mid.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        mlp.topMargin = ThemeManager.dp(ctx, 4);
        mlp.bottomMargin = ThemeManager.dp(ctx, 4);
        mid.setLayoutParams(mlp);

        mid.addView(makeHoldButton(ctx, "◀", ctx.getString(R.string.ptz_left), ProtocolAdapter.PtzCommand.LEFT));

        Button btnStop = new Button(ctx);
        btnStop.setText("■");
        btnStop.setTextColor(Color.WHITE);
        btnStop.setTextSize(14f);
        btnStop.setContentDescription(ctx.getString(R.string.ptz_stop));
        int sz = ThemeManager.dp(ctx, 48);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(sz, sz);
        slp.leftMargin = ThemeManager.dp(ctx, 6);
        slp.rightMargin = ThemeManager.dp(ctx, 6);
        btnStop.setLayoutParams(slp);
        btnStop.setBackground(ThemeManager.rippleRounded(0xFFDC2626, 0, 0, ThemeManager.dp(ctx, 24), 0x55FFFFFF));
        btnStop.setOnClickListener(v -> forceStop());
        mid.addView(btnStop);

        mid.addView(makeHoldButton(ctx, "▶", ctx.getString(R.string.ptz_right), ProtocolAdapter.PtzCommand.RIGHT));
        addView(mid);

        // Row 3: DOWN
        addView(makeHoldButton(ctx, "▼", ctx.getString(R.string.ptz_down), ProtocolAdapter.PtzCommand.DOWN));

        // Row 4: Optical Zoom (only visible when capabilities.zoom == true)
        LinearLayout zRow = new LinearLayout(ctx);
        zRow.setOrientation(HORIZONTAL);
        zRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        zlp.topMargin = ThemeManager.dp(ctx, 8);
        zRow.setLayoutParams(zlp);

        Button zOut = makeHoldButton(ctx, "Z−", ctx.getString(R.string.ptz_optical_zoom_out), ProtocolAdapter.PtzCommand.ZOOM_OUT);
        Button zIn = makeHoldButton(ctx, "Z+", ctx.getString(R.string.ptz_optical_zoom_in), ProtocolAdapter.PtzCommand.ZOOM_IN);
        LinearLayout.LayoutParams zInLp = (LinearLayout.LayoutParams) zIn.getLayoutParams();
        zInLp.leftMargin = ThemeManager.dp(ctx, 8);
        zRow.addView(zOut);
        zRow.addView(zIn);
        zRow.setVisibility(GONE);
        this.opticalZoomRow = zRow;
        addView(zRow);

        // Row 5: Presets (only visible when capabilities.presets == true)
        btnPresets = new Button(ctx);
        btnPresets.setText(ctx.getString(R.string.ptz_presets));
        btnPresets.setAllCaps(false);
        btnPresets.setTextColor(Color.WHITE);
        btnPresets.setTextSize(12.5f);
        btnPresets.setMinHeight(ThemeManager.dp(ctx, 48));
        btnPresets.setBackground(ThemeManager.rippleRounded(0xFF1C2430, 0xFF438CFF, ThemeManager.dp(ctx, 1), ThemeManager.dp(ctx, 12), 0x44438CFF));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ThemeManager.dp(ctx, 48));
        plp.topMargin = ThemeManager.dp(ctx, 8);
        btnPresets.setLayoutParams(plp);
        btnPresets.setVisibility(GONE);
        btnPresets.setOnClickListener(v -> {
            if (listener != null) listener.onPresetsRequested();
        });
        addView(btnPresets);
    }

    public void applyCapabilities(CameraCapabilities caps) {
        if (caps == null) caps = CameraCapabilities.none();
        opticalZoomRow.setVisibility(caps.zoom ? VISIBLE : GONE);
        btnPresets.setVisibility(caps.presets ? VISIBLE : GONE);
    }

    private Button makeHoldButton(Context ctx, String label, String contentDesc, ProtocolAdapter.PtzCommand cmd) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14f);
        b.setAllCaps(false);
        b.setContentDescription(contentDesc);
        int sz = ThemeManager.dp(ctx, 48);
        b.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        b.setBackground(ThemeManager.rippleRounded(0xFF1C2430, 0xFF334155, ThemeManager.dp(ctx, 1), ThemeManager.dp(ctx, 12), 0x55438CFF));
        b.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                dispatchMove(cmd);
                return true;
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                if (action == MotionEvent.ACTION_UP) v.performClick();
                forceStop();
                return true;
            }
            return false;
        });
        return b;
    }

    private synchronized void dispatchMove(ProtocolAdapter.PtzCommand cmd) {
        if (activeCommand == cmd) return; // Deduplicate identical active command
        activeCommand = cmd;
        handler.removeCallbacks(safetyStopRunnable);
        handler.postDelayed(safetyStopRunnable, SAFETY_STOP_TIMEOUT_MS);
        if (listener != null) {
            listener.onPtzCommand(cmd);
        }
    }

    public synchronized void forceStop() {
        handler.removeCallbacks(safetyStopRunnable);
        activeCommand = null;
        if (listener != null) {
            listener.onPtzCommand(ProtocolAdapter.PtzCommand.STOP);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (activeCommand != null) {
            forceStop();
        }
    }
}
