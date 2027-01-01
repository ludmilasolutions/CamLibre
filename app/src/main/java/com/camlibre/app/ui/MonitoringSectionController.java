package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.multicam.AdaptiveQualityController.StreamQuality;
import com.camlibre.app.multicam.ConnectionHealthMonitor;
import com.camlibre.app.multicam.MonitoringGroupRepository;
import com.camlibre.app.multicam.MonitoringGroupRepository.MonitoringGroup;
import com.camlibre.app.multicam.MonitoringLayout;
import com.camlibre.app.multicam.MultiCameraManager;
import com.camlibre.app.multicam.MultiCameraTileState;
import com.camlibre.app.resources.DeviceCapabilityProfiler;
import com.camlibre.app.resources.ResourceBudgetManager.ResourceBudget;
import com.camlibre.app.storage.AppPreferences;
import com.camlibre.app.storage.CameraStore;
import com.camlibre.app.storage.PreviewCacheManager;
import com.camlibre.app.ui.design.CamLibreComponents;
import com.camlibre.app.ui.design.ThemeManager;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Multi-Camera Command Center UI Controller (Fases D, J, K, M, S).
 * - Layouts: 1, 2, 4, 6, 9, 16 display slots (governed by Smart Resource Manager).
 * - Persistent Monitoring Groups & Scenes (zero auto-created fake groups; deleting group never deletes cameras).
 * - Selective single-camera audio (all muted by default).
 * - Honest per-tile status indicators (LIVE strictly when a genuine frame is rendered).
 * - Clean Focus Mode handoff to StreamActivity with Prev/Next group switching.
 */
public final class MonitoringSectionController {

    private final Activity activity;
    private final Palette palette;
    private final AppPreferences prefs;
    private final CameraStore cameraStore;
    private final PreviewCacheManager previewCache;
    private final MonitoringGroupRepository groupRepo;
    private final MultiCameraManager multiCam;

    private MonitoringLayout currentLayout;
    private String selectedGroupId;

    private LinearLayout rootContainer;
    private TextView txtResourcePill;
    private TextView txtThermalBanner;
    private LinearLayout gridHost;

    private final Map<String, TextView> tileStatusViews = new HashMap<>();
    private final Map<String, TextView> tileQualityViews = new HashMap<>();
    private final Map<String, ImageView> tileMjpegViews = new HashMap<>();
    private final Map<String, ImageButton> tileAudioButtons = new HashMap<>();
    private final Map<String, Surface> readySurfaces = new HashMap<>();
    private List<CameraProfile> currentVisibleCameras = new ArrayList<>();

    public MonitoringSectionController(Activity activity, Palette palette, AppPreferences prefs,
                                       CameraStore cameraStore, PreviewCacheManager previewCache,
                                       MonitoringGroupRepository groupRepo) {
        this.activity = activity;
        this.palette = palette;
        this.prefs = prefs;
        this.cameraStore = cameraStore;
        this.previewCache = previewCache;
        this.groupRepo = groupRepo;
        this.currentLayout = MonitoringLayout.fromId(prefs.getLastMonitoringLayout());
        this.selectedGroupId = prefs.getLastMonitoringGroupId();

        this.multiCam = new MultiCameraManager(activity, CameraEngine.getInstance().getConnectionManager(), null);
        syncPreferencesToResourceManager();
        this.multiCam.getThermalManager().registerAndroidThermalListener(activity);
        this.multiCam.setListener(new MultiCameraManager.TileListener() {
            @Override
            public void onTileStateChanged(String cameraId, MultiCameraTileState state, String detail) {
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    applyTileStatusVisual(cameraId, state, detail);
                    updateResourcePill();
                });
            }

            @Override
            public void onTileBitmapFrame(String cameraId, Bitmap bitmap, int width, int height) {
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    ImageView iv = tileMjpegViews.get(cameraId);
                    if (iv != null && bitmap != null && !bitmap.isRecycled()) {
                        iv.setImageBitmap(bitmap);
                    }
                });
            }

            @Override
            public void onTileStats(String cameraId, int fps, int kbps, String codec, int width, int height, StreamQuality quality) {
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    TextView qv = tileQualityViews.get(cameraId);
                    if (qv != null) {
                        qv.setText(quality.badge + (fps > 0 ? (" • " + fps + "fps") : ""));
                    }
                });
            }

            @Override
            public void onBudgetOrThermalUpdated(ResourceBudget budget, String notice) {
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    updateResourcePill();
                    if (txtThermalBanner != null) {
                        if (notice != null && !notice.isEmpty() && multiCam.getThermalManager().getCurrentLevel().severity >= 2) {
                            txtThermalBanner.setText(activity.getString(R.string.monitoring_thermal_banner, notice));
                            txtThermalBanner.setVisibility(View.VISIBLE);
                        } else {
                            txtThermalBanner.setVisibility(View.GONE);
                        }
                    }
                });
            }
        });
    }

    public MultiCameraManager getMultiCameraManager() {
        return multiCam;
    }

    public void syncPreferencesToResourceManager() {
        multiCam.getBudgetManager().setOperatingProfile(prefs.getOperatingProfile());
        multiCam.getBudgetManager().configureCustom(
                prefs.getCustomMaxStreams(),
                prefs.isCustomPreferSubStreams(),
                prefs.getCustomSnapshotSeconds());
    }

    public View buildView() {
        syncPreferencesToResourceManager();
        rootContainer = new LinearLayout(activity);
        rootContainer.setOrientation(LinearLayout.VERTICAL);

        List<CameraProfile> allCameras = cameraStore.loadAll();
        if (allCameras.isEmpty()) {
            rootContainer.addView(CamLibreComponents.createEmptyState(
                    activity, palette, R.drawable.ic_cl_monitor,
                    activity.getString(R.string.monitoring_empty_title),
                    activity.getString(R.string.monitoring_empty_body),
                    activity.getString(R.string.action_add_camera),
                    v -> activity.startActivity(new Intent(activity, OnboardingActivity.class))));
            return rootContainer;
        }

        // 1. Groups / Scenes bar
        rootContainer.addView(buildGroupsBar(allCameras));

        // 2. Layout selector (1, 2, 4, 6, 9, 16) + Smart Resource Pill
        rootContainer.addView(buildLayoutAndResourceBar());

        // 3. Optional Thermal / Resource Protection Banner (hidden when normal)
        txtThermalBanner = new TextView(activity);
        txtThermalBanner.setTextColor(palette.warning);
        txtThermalBanner.setTextSize(12f);
        txtThermalBanner.setTypeface(null, Typeface.BOLD);
        txtThermalBanner.setBackground(ThemeManager.roundedRect(
                ThemeManager.withAlpha(palette.warning, 26), palette.warning,
                ThemeManager.dp(activity, 1), ThemeManager.dp(activity, 10)));
        int pad = ThemeManager.dp(activity, 10);
        txtThermalBanner.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = ThemeManager.dp(activity, 10);
        txtThermalBanner.setLayoutParams(blp);
        txtThermalBanner.setVisibility(View.GONE);
        rootContainer.addView(txtThermalBanner);

        // 4. Adaptive Multi-Camera Grid Host
        gridHost = new LinearLayout(activity);
        gridHost.setOrientation(LinearLayout.VERTICAL);
        rootContainer.addView(gridHost);

        rebuildGrid(allCameras);
        return rootContainer;
    }

    public void pauseMonitoring() {
        multiCam.pauseAllForBackgroundOrFocus();
        readySurfaces.clear();
    }

    public void shutdown() {
        multiCam.shutdown();
        readySurfaces.clear();
    }

    private View buildGroupsBar(List<CameraProfile> allCameras) {
        HorizontalScrollView scroll = new HorizontalScrollView(activity);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, ThemeManager.dp(activity, 8));

        List<MonitoringGroup> groups = groupRepo.loadAll();
        row.addView(CamLibreComponents.createFilterChip(
                activity, palette, activity.getString(R.string.monitoring_group_all),
                selectedGroupId == null || selectedGroupId.isEmpty(),
                v -> {
                    selectedGroupId = "";
                    prefs.setLastMonitoringGroupId("");
                    rebuildGrid(allCameras);
                    refreshParent();
                }));

        for (MonitoringGroup g : groups) {
            boolean selected = g.id.equals(selectedGroupId);
            TextView chip = CamLibreComponents.createFilterChip(
                    activity, palette, (g.favorite ? "★ " : "") + g.name, selected, v -> {
                        selectedGroupId = g.id;
                        prefs.setLastMonitoringGroupId(g.id);
                        currentLayout = g.layout;
                        prefs.setLastMonitoringLayout(g.layout.name());
                        rebuildGrid(allCameras);
                        refreshParent();
                    });
            chip.setOnLongClickListener(v -> {
                showGroupOptionsDialog(g, allCameras);
                return true;
            });
            row.addView(chip);
        }

        row.addView(CamLibreComponents.createFilterChip(
                activity, palette, activity.getString(R.string.monitoring_group_new), false,
                v -> showCreateGroupDialog(allCameras)));

        scroll.addView(row);
        return scroll;
    }

    private View buildLayoutAndResourceBar() {
        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeManager.dp(activity, 10);
        bar.setLayoutParams(lp);

        HorizontalScrollView lScroll = new HorizontalScrollView(activity);
        lScroll.setHorizontalScrollBarEnabled(false);
        lScroll.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout lRow = new LinearLayout(activity);
        lRow.setOrientation(LinearLayout.HORIZONTAL);

        for (MonitoringLayout layout : MonitoringLayout.values()) {
            boolean active = (layout == currentLayout);
            TextView chip = CamLibreComponents.createFilterChip(
                    activity, palette, layout.shortLabel + "×", active, v -> {
                        currentLayout = layout;
                        prefs.setLastMonitoringLayout(layout.name());
                        persistLayoutOnSelectedGroup(layout);
                        rebuildGrid(cameraStore.loadAll());
                        refreshParent();
                    });
            lRow.addView(chip);
        }
        lScroll.addView(lRow);
        bar.addView(lScroll);

        txtResourcePill = new TextView(activity);
        txtResourcePill.setTextColor(palette.primary);
        txtResourcePill.setTextSize(11.5f);
        txtResourcePill.setTypeface(null, Typeface.BOLD);
        txtResourcePill.setMinHeight(ThemeManager.dp(activity, 40));
        txtResourcePill.setGravity(Gravity.CENTER);
        txtResourcePill.setPadding(ThemeManager.dp(activity, 10), ThemeManager.dp(activity, 6),
                ThemeManager.dp(activity, 10), ThemeManager.dp(activity, 6));
        txtResourcePill.setBackground(ThemeManager.rippleRounded(
                ThemeManager.withAlpha(palette.primary, palette.isDark ? 32 : 20),
                palette.primary, ThemeManager.dp(activity, 1),
                ThemeManager.dp(activity, 999), ThemeManager.withAlpha(palette.primary, 55)));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        plp.leftMargin = ThemeManager.dp(activity, 8);
        txtResourcePill.setLayoutParams(plp);
        txtResourcePill.setOnClickListener(v -> showResourceManagerDialog());
        bar.addView(txtResourcePill);

        updateResourcePill();
        return bar;
    }

    private void updateResourcePill() {
        if (txtResourcePill == null) return;
        ResourceBudget b = multiCam.getBudgetManager().computeBudget();
        txtResourcePill.setText(activity.getString(R.string.monitoring_resource_pill,
                b.profile.name(), multiCam.getActiveStreamCount(), b.maxActiveStreams));
    }

    private void rebuildGrid(List<CameraProfile> allCameras) {
        if (gridHost == null) return;
        gridHost.removeAllViews();
        tileStatusViews.clear();
        tileQualityViews.clear();
        tileMjpegViews.clear();
        tileAudioButtons.clear();
        readySurfaces.clear();

        List<CameraProfile> ordered = resolveOrderedCamerasForActiveGroup(allCameras);
        int visibleCount = Math.min(currentLayout.slotCount, ordered.size());
        currentVisibleCameras = new ArrayList<>(ordered.subList(0, visibleCount));

        Map<String, MultiCameraManager.TilePlan> plans = multiCam.computeTilePlans(
                currentVisibleCameras, currentVisibleCameras.size() > 1, System.currentTimeMillis());

        boolean landscape = activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int cols = currentLayout.columnsFor(landscape);
        int tileHeightDp = computeTileHeightDp(currentLayout, landscape);

        for (int i = 0; i < currentVisibleCameras.size(); i += cols) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = ThemeManager.dp(activity, 8);
            row.setLayoutParams(rlp);

            for (int c = 0; c < cols; c++) {
                int idx = i + c;
                if (idx < currentVisibleCameras.size()) {
                    CameraProfile cam = currentVisibleCameras.get(idx);
                    MultiCameraManager.TilePlan plan = plans.get(cam.id);
                    View tile = createTileView(cam, plan, tileHeightDp, idx);
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ThemeManager.dp(activity, tileHeightDp), 1f);
                    if (c > 0) tlp.leftMargin = ThemeManager.dp(activity, 8);
                    tile.setLayoutParams(tlp);
                    row.addView(tile);
                } else {
                    View spacer = new View(activity);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, ThemeManager.dp(activity, tileHeightDp), 1f);
                    if (c > 0) slp.leftMargin = ThemeManager.dp(activity, 8);
                    spacer.setLayoutParams(slp);
                    row.addView(spacer);
                }
            }
            gridHost.addView(row);
        }

        multiCam.applyGrid(currentVisibleCameras, readySurfaces);
        updateResourcePill();
    }

    private int computeTileHeightDp(MonitoringLayout layout, boolean landscape) {
        if (layout == MonitoringLayout.GRID_1) return landscape ? 260 : 240;
        if (layout == MonitoringLayout.GRID_2) return landscape ? 210 : 190;
        if (layout == MonitoringLayout.GRID_4) return landscape ? 170 : 160;
        if (layout == MonitoringLayout.GRID_6) return 138;
        if (layout == MonitoringLayout.GRID_9) return 118;
        return 100; // GRID_16
    }

    private View createTileView(CameraProfile cam, MultiCameraManager.TilePlan plan, int heightDp, int slotIndex) {
        FrameLayout tile = new FrameLayout(activity);
        tile.setBackground(ThemeManager.roundedRect(0xFF0A0D12, palette.divider, ThemeManager.dp(activity, 1), ThemeManager.dp(activity, 12)));
        tile.setClipToOutline(true);
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setContentDescription(cam.name + " • " + activity.getString(R.string.monitoring_tile_focus));
        tile.setOnClickListener(v -> openFocusMode(cam));
        tile.setOnLongClickListener(v -> {
            showTileContextMenu(cam, slotIndex);
            return true;
        });

        boolean allowed = (plan != null && plan.permittedActive);
        boolean isMjpeg = (cam.getCameraProtocol() == CameraProtocol.MJPEG);

        if (allowed && !isMjpeg) {
            SurfaceView sv = new SurfaceView(activity);
            sv.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            sv.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override public void surfaceCreated(SurfaceHolder holder) {
                    readySurfaces.put(cam.id, holder.getSurface());
                    multiCam.applyGrid(currentVisibleCameras, readySurfaces);
                }
                @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {}
                @Override public void surfaceDestroyed(SurfaceHolder holder) {
                    readySurfaces.remove(cam.id);
                    multiCam.stopCamera(cam.id, MultiCameraTileState.PAUSED, "");
                }
            });
            tile.addView(sv);
        } else {
            ImageView iv = new ImageView(activity);
            iv.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            if (prefs.isPreviewsEnabled()) {
                Bitmap cached = previewCache.loadPreviewBitmap(cam.id);
                if (cached != null && !cached.isRecycled()) {
                    iv.setImageBitmap(cached);
                }
            }
            tileMjpegViews.put(cam.id, iv);
            tile.addView(iv);
        }

        // Top overlay: Status pill + Quality badge
        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setPadding(ThemeManager.dp(activity, 6), ThemeManager.dp(activity, 6),
                ThemeManager.dp(activity, 6), ThemeManager.dp(activity, 4));
        topRow.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        TextView tvStatus = new TextView(activity);
        tvStatus.setTextSize(10f);
        tvStatus.setTypeface(null, Typeface.BOLD);
        tvStatus.setPadding(ThemeManager.dp(activity, 6), ThemeManager.dp(activity, 2),
                ThemeManager.dp(activity, 6), ThemeManager.dp(activity, 2));
        tileStatusViews.put(cam.id, tvStatus);
        topRow.addView(tvStatus);

        View spacer = new View(activity);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        topRow.addView(spacer);

        TextView tvQuality = new TextView(activity);
        tvQuality.setText(plan != null ? plan.quality.badge : (cam.hdQuality ? "HD" : "SD"));
        tvQuality.setTextColor(Color.WHITE);
        tvQuality.setTextSize(9.5f);
        tvQuality.setTypeface(null, Typeface.BOLD);
        tvQuality.setBackground(ThemeManager.roundedRect(0xAA0B0F14, 0, 0, ThemeManager.dp(activity, 6)));
        tvQuality.setPadding(ThemeManager.dp(activity, 5), ThemeManager.dp(activity, 2),
                ThemeManager.dp(activity, 5), ThemeManager.dp(activity, 2));
        tileQualityViews.put(cam.id, tvQuality);
        topRow.addView(tvQuality);
        tile.addView(topRow);

        // Bottom overlay: Camera name + selective audio toggle (only on >= 130dp tiles so 16-grid stays clean)
        LinearLayout bottomRow = new LinearLayout(activity);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        bottomRow.setGravity(Gravity.CENTER_VERTICAL);
        bottomRow.setBackgroundColor(0xB30B0F14);
        bottomRow.setPadding(ThemeManager.dp(activity, 8), ThemeManager.dp(activity, 4),
                ThemeManager.dp(activity, 4), ThemeManager.dp(activity, 4));
        bottomRow.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        TextView tvName = new TextView(activity);
        tvName.setText(cam.name);
        tvName.setTextColor(Color.WHITE);
        tvName.setTextSize(heightDp >= 135 ? 12f : 10.5f);
        tvName.setTypeface(null, Typeface.BOLD);
        tvName.setMaxLines(1);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        tvName.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bottomRow.addView(tvName);

        if (heightDp >= 130) {
            boolean audioOn = multiCam.getAudioManager().isAudioActiveFor(cam.id);
            ImageButton btnAud = new ImageButton(activity);
            int sz = ThemeManager.dp(activity, 36);
            btnAud.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
            btnAud.setImageResource(audioOn ? R.drawable.ic_cl_audio_on : R.drawable.ic_cl_audio_off);
            btnAud.setColorFilter(audioOn ? palette.secondary : Color.WHITE, PorterDuff.Mode.SRC_IN);
            btnAud.setBackgroundColor(Color.TRANSPARENT);
            btnAud.setContentDescription(activity.getString(R.string.monitoring_tile_audio_select) + " " + cam.name);
            btnAud.setOnClickListener(v -> {
                multiCam.toggleSelectiveAudio(cam.id);
                refreshAudioIcons();
            });
            tileAudioButtons.put(cam.id, btnAud);
            bottomRow.addView(btnAud);
        }
        tile.addView(bottomRow);

        MultiCameraTileState initState = (plan != null) ? plan.initialState : MultiCameraTileState.PREVIEW;
        applyTileStatusVisual(cam.id, initState, plan != null ? plan.reason : "");
        return tile;
    }

    private void applyTileStatusVisual(String cameraId, MultiCameraTileState state, String detail) {
        TextView tv = tileStatusViews.get(cameraId);
        if (tv == null) return;
        int bg;
        String text;
        switch (state) {
            case LIVE:
                bg = 0xE6DC2626;
                text = "● " + activity.getString(R.string.status_live);
                break;
            case CONNECTING:
                bg = 0xCC1C2430;
                text = "○ " + activity.getString(R.string.status_connecting);
                break;
            case BUFFERING:
                bg = 0xCC1C2430;
                text = "○ " + activity.getString(R.string.status_buffering);
                break;
            case RECONNECTING:
                bg = 0xCCF59E0B;
                text = "↻ " + activity.getString(R.string.status_reconnecting);
                break;
            case RESOURCE_LIMITED:
                bg = 0xCCB45309;
                text = "▲ " + activity.getString(R.string.monitoring_resource_limited);
                break;
            case AUTH_ERROR:
                bg = 0xCCDC2626;
                text = "! " + activity.getString(R.string.status_auth_error);
                break;
            case INCOMPATIBLE:
                bg = 0xCCB45309;
                text = "▲ " + activity.getString(R.string.status_incompatible);
                break;
            case OFFLINE:
                bg = 0xCC334155;
                text = "○ " + activity.getString(R.string.status_disconnected);
                break;
            case PAUSED:
                bg = 0xCC334155;
                text = "❚❚ " + activity.getString(R.string.status_paused);
                break;
            case PREVIEW:
            default:
                bg = 0xAA0B0F14;
                text = "◇ " + activity.getString(R.string.monitoring_tile_preview);
                break;
        }
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setBackground(ThemeManager.roundedRect(bg, 0, 0, ThemeManager.dp(activity, 6)));
    }

    private void refreshAudioIcons() {
        for (Map.Entry<String, ImageButton> e : tileAudioButtons.entrySet()) {
            boolean on = multiCam.getAudioManager().isAudioActiveFor(e.getKey());
            e.getValue().setImageResource(on ? R.drawable.ic_cl_audio_on : R.drawable.ic_cl_audio_off);
            e.getValue().setColorFilter(on ? palette.secondary : Color.WHITE, PorterDuff.Mode.SRC_IN);
        }
    }

    /**
     * Clean Focus Mode handoff (Fase K): pauses grid sessions before launching StreamActivity
     * so no duplicate connection is opened, passing group cameraIds for Prev/Next switching.
     */
    private void openFocusMode(CameraProfile cam) {
        pauseMonitoring();
        ArrayList<String> groupIds = new ArrayList<>();
        for (CameraProfile p : currentVisibleCameras) {
            groupIds.add(p.id);
        }
        Intent i = new Intent(activity, StreamActivity.class);
        i.putExtra(StreamActivity.EXTRA_CAMERA_ID, cam.id);
        i.putStringArrayListExtra(StreamActivity.EXTRA_GROUP_CAMERA_IDS, groupIds);
        activity.startActivity(i);
    }

    private void showTileContextMenu(CameraProfile cam, int slotIndex) {
        MonitoringGroup activeGroup = findSelectedGroup();
        List<String> items = new ArrayList<>();
        items.add(activity.getString(R.string.monitoring_tile_focus));
        items.add(activity.getString(R.string.monitoring_tile_audio_select));
        if (activeGroup != null && slotIndex > 0) items.add(activity.getString(R.string.monitoring_move_earlier));
        if (activeGroup != null && slotIndex < currentVisibleCameras.size() - 1) items.add(activity.getString(R.string.monitoring_move_later));
        if (activeGroup != null) items.add(activity.getString(R.string.monitoring_remove_from_group));

        new AlertDialog.Builder(activity)
                .setTitle(cam.name)
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    String chosen = items.get(which);
                    if (chosen.equals(activity.getString(R.string.monitoring_tile_focus))) {
                        openFocusMode(cam);
                    } else if (chosen.equals(activity.getString(R.string.monitoring_tile_audio_select))) {
                        multiCam.toggleSelectiveAudio(cam.id);
                        refreshAudioIcons();
                    } else if (activeGroup != null && chosen.equals(activity.getString(R.string.monitoring_move_earlier))) {
                        MonitoringGroupRepository.reorderCamera(activeGroup, slotIndex, slotIndex - 1);
                        groupRepo.upsert(activeGroup);
                        rebuildGrid(cameraStore.loadAll());
                    } else if (activeGroup != null && chosen.equals(activity.getString(R.string.monitoring_move_later))) {
                        MonitoringGroupRepository.reorderCamera(activeGroup, slotIndex, slotIndex + 1);
                        groupRepo.upsert(activeGroup);
                        rebuildGrid(cameraStore.loadAll());
                    } else if (activeGroup != null && chosen.equals(activity.getString(R.string.monitoring_remove_from_group))) {
                        activeGroup.cameraIds.remove(cam.id);
                        groupRepo.upsert(activeGroup);
                        rebuildGrid(cameraStore.loadAll());
                    }
                })
                .show();
    }

    private void showResourceManagerDialog() {
        ResourceBudget b = multiCam.getBudgetManager().computeBudget();
        DeviceCapabilityProfiler.DeviceSnapshot snap = multiCam.getBudgetManager().getSnapshot();
        StringBuilder sb = new StringBuilder();
        sb.append(snap.toSanitizedSummary(b.effectiveTier)).append("\n\n");
        sb.append("Perfil operativo: ").append(b.profile.name()).append("\n");
        sb.append("Streams activos: ").append(multiCam.getActiveStreamCount()).append(" / ").append(b.maxActiveStreams).append("\n");
        sb.append("Decodificadores HW en uso: ").append(multiCam.getDecoderPool().getActiveCount()).append(" / ").append(b.maxHardwareDecoders).append("\n");
        sb.append("Sub-streams en grilla: ").append(b.preferSecondaryInGrid ? "Sí (cuando existan)" : "No").append("\n");
        if (!b.limitReason.isEmpty()) {
            sb.append("Motivo de limitación: ").append(b.limitReason).append("\n");
        }
        for (ConnectionHealthMonitor.HealthSnapshot h : multiCam.getHealthMonitor().snapshotAll().values()) {
            sb.append("\n• ").append(h.cameraId).append(": ").append(h.decoderState)
                    .append(" | ").append(h.currentQuality)
                    .append(h.renderedFps > 0 ? (" | " + h.renderedFps + " fps") : "");
        }
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.monitoring_resource_panel_title))
                .setMessage(sb.toString())
                .setPositiveButton(activity.getString(R.string.action_close), null)
                .show();
    }

    private void showCreateGroupDialog(List<CameraProfile> allCameras) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = ThemeManager.dp(activity, 16);
        box.setPadding(p, p, p, p);

        EditText etName = new EditText(activity);
        etName.setHint(activity.getString(R.string.monitoring_group_name_hint));
        etName.setSingleLine(true);
        box.addView(etName);

        String[] camNames = new String[allCameras.size()];
        boolean[] checked = new boolean[allCameras.size()];
        for (int i = 0; i < allCameras.size(); i++) {
            camNames[i] = allCameras.get(i).name;
            checked[i] = (i < 4);
        }

        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.monitoring_group_create_title))
                .setView(box)
                .setMultiChoiceItems(camNames, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(activity.getString(R.string.action_save), (d, w) -> {
                    String name = etName.getText().toString().trim();
                    if (name.isEmpty()) return;
                    MonitoringGroup g = new MonitoringGroup();
                    g.name = name;
                    g.layout = currentLayout;
                    for (int i = 0; i < allCameras.size(); i++) {
                        if (checked[i]) g.cameraIds.add(allCameras.get(i).id);
                    }
                    groupRepo.upsert(g);
                    selectedGroupId = g.id;
                    prefs.setLastMonitoringGroupId(g.id);
                    Toast.makeText(activity, activity.getString(R.string.monitoring_group_saved), Toast.LENGTH_SHORT).show();
                    refreshParent();
                })
                .setNegativeButton(activity.getString(R.string.action_cancel), null)
                .show();
    }

    private void showGroupOptionsDialog(MonitoringGroup g, List<CameraProfile> allCameras) {
        String[] opts = {
                activity.getString(R.string.menu_toggle_favorite),
                activity.getString(R.string.action_delete)
        };
        new AlertDialog.Builder(activity)
                .setTitle(g.name)
                .setItems(opts, (d, which) -> {
                    if (which == 0) {
                        g.favorite = !g.favorite;
                        groupRepo.upsert(g);
                        refreshParent();
                    } else {
                        CamLibreComponents.showConfirmationDialog(
                                activity,
                                activity.getString(R.string.monitoring_group_delete_title),
                                activity.getString(R.string.monitoring_group_delete_msg, g.name),
                                activity.getString(R.string.action_delete),
                                () -> {
                                    groupRepo.deleteGroup(g.id);
                                    if (g.id.equals(selectedGroupId)) {
                                        selectedGroupId = "";
                                        prefs.setLastMonitoringGroupId("");
                                    }
                                    refreshParent();
                                });
                    }
                })
                .show();
    }

    private MonitoringGroup findSelectedGroup() {
        if (selectedGroupId == null || selectedGroupId.isEmpty()) return null;
        for (MonitoringGroup g : groupRepo.loadAll()) {
            if (g.id.equals(selectedGroupId)) return g;
        }
        return null;
    }

    private void persistLayoutOnSelectedGroup(MonitoringLayout layout) {
        MonitoringGroup g = findSelectedGroup();
        if (g != null) {
            g.layout = layout;
            groupRepo.upsert(g);
        }
    }

    private List<CameraProfile> resolveOrderedCamerasForActiveGroup(List<CameraProfile> allCameras) {
        MonitoringGroup g = findSelectedGroup();
        if (g == null || g.cameraIds.isEmpty()) return allCameras;
        Map<String, CameraProfile> byId = new HashMap<>();
        for (CameraProfile p : allCameras) byId.put(p.id, p);
        List<CameraProfile> out = new ArrayList<>();
        for (String id : g.cameraIds) {
            CameraProfile p = byId.get(id);
            if (p != null) out.add(p);
        }
        return out.isEmpty() ? allCameras : out;
    }

    private void refreshParent() {
        if (activity instanceof MainActivity) {
            ((MainActivity) activity).refreshCurrentTabFromChild();
        }
    }
}
