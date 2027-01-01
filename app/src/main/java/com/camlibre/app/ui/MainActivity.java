package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.discovery.CameraDiscoveryManager;
import com.camlibre.app.discovery.NetworkScanner;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.protocol.MjpegClient;
import com.camlibre.app.security.SecureCredentialCipher;
import com.camlibre.app.storage.AppPreferences;
import com.camlibre.app.storage.CameraOrganizer;
import com.camlibre.app.storage.CameraStore;
import com.camlibre.app.storage.PreviewCacheManager;
import com.camlibre.app.ui.design.AppLockManager;
import com.camlibre.app.ui.design.CamLibreComponents;
import com.camlibre.app.ui.design.ThemeManager;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * CamLibre v1.2.0 Main Shell (Fases D & E):
 * - 3-tab bottom navigation: My Cameras | Recordings | Settings
 * - Theme-aware (System / Dark / Light) & Edge-to-Edge Android 15 compatible
 * - Search, Favorites, Location grouping, Card/Compact toggle, Tablet 2-column grid
 * - Privacy-respecting bounded PreviewCacheManager & optional native App Lock
 * - Zero background streams left open; zero fake demo cameras
 */
public class MainActivity extends Activity {

    private static final String STATE_TAB = "active_tab";
    private static final String STATE_SEARCH = "search_query";
    private static final String STATE_LOCATION = "location_filter";
    private static final String STATE_SEARCH_OPEN = "search_open";
    private static final String STATE_UNLOCKED = "app_unlocked";

    private AppPreferences prefs;
    private Palette palette;
    private CameraStore store;
    private ConfigBackupController backupController;
    private PreviewCacheManager previewCache;
    private com.camlibre.app.multicam.MonitoringGroupRepository groupRepo;
    private MonitoringSectionController monitoringController;
    private RecordingsSectionController recordingsController;
    private SettingsSectionController settingsController;

    private FrameLayout rootFrame;
    private LinearLayout mainColumn;
    private LinearLayout toolbarSlot;
    private LinearLayout contentHost;
    private ScrollView contentScroll;
    private CamLibreComponents.BottomNavBar bottomNav;
    private View lockOverlay;

    private int activeTab = 0;
    private String searchQuery = "";
    private String locationFilter = CameraOrganizer.FILTER_ALL;
    private boolean searchVisible = false;
    private boolean appUnlocked = false;
    private volatile boolean scheduleVisible;
    private final java.util.concurrent.ScheduledExecutorService scheduleExecutor =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor();
    private java.util.concurrent.ScheduledFuture<?> scheduleTask;

    private void tickSchedules() {
        if (!scheduleVisible) return;
        try {
            com.camlibre.app.nvr.LocalNvrEngine nvr =
                    com.camlibre.app.nvr.LocalNvrEngine.getInstance(getApplicationContext());
            nvr.refreshStoragePreferences(getApplicationContext());
            nvr.evaluateSchedulesTick(store.loadAll(),
                    com.camlibre.app.nvr.LocalNvrEngine.readEnvironment(getApplicationContext()),
                    System.currentTimeMillis(), java.util.TimeZone.getDefault(), false,
                    null, getApplicationContext());
        } catch (RuntimeException e) {
            android.util.Log.w("CamLibre", "Schedule evaluation failed");
        }
    }

    private void resumeSchedules() {
        if (prefs.isAppLockEnabled() && !appUnlocked) return;
        scheduleVisible = true;
        if (scheduleTask == null || scheduleTask.isCancelled()) {
            scheduleTask = scheduleExecutor.scheduleWithFixedDelay(this::tickSchedules,
                    0L, 15L, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    private void pauseSchedules() {
        scheduleVisible = false;
        if (scheduleTask != null) scheduleTask.cancel(false);
        if (scheduleExecutor.isShutdown()) return;
        scheduleExecutor.execute(() -> {
            com.camlibre.app.nvr.LocalNvrEngine nvr =
                    com.camlibre.app.nvr.LocalNvrEngine.getInstance(getApplicationContext());
            for (com.camlibre.app.nvr.LocalNvrEngine.ActiveRecordingSession session : nvr.getAllActiveSessions()) {
                if (session.mode != com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode.MANUAL) {
                    nvr.stopRecordingSession(session.camera.id,
                            com.camlibre.app.nvr.RecordingState.TerminationReason.APP_BACKGROUND_RESTRICTED,
                            System.currentTimeMillis(), getApplicationContext());
                }
            }
        });
    }


    private final ExecutorService snapshotExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CamLibre-SnapRefresh");
        t.setDaemon(true);
        return t;
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = new AppPreferences(this);
        palette = ThemeManager.applyActivityTheme(this, prefs);
        super.onCreate(savedInstanceState);
        AppLockManager.applyRecentsPrivacyFlag(this, prefs.isAppLockEnabled());

        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getInt(STATE_TAB, 0);
            searchQuery = savedInstanceState.getString(STATE_SEARCH, "");
            locationFilter = savedInstanceState.getString(STATE_LOCATION, CameraOrganizer.FILTER_ALL);
            searchVisible = savedInstanceState.getBoolean(STATE_SEARCH_OPEN, false);
            appUnlocked = savedInstanceState.getBoolean(STATE_UNLOCKED, false);
        }

        CameraEngine.getInstance().getConnectionManager().configureAccess(this);
        store = new CameraStore(this);
        backupController = new ConfigBackupController(this, store);
        previewCache = new PreviewCacheManager(this);
        groupRepo = new com.camlibre.app.multicam.MonitoringGroupRepository(this);
        monitoringController = new MonitoringSectionController(this, palette, prefs, store, previewCache, groupRepo);
        recordingsController = new RecordingsSectionController(this, palette);
        settingsController = new SettingsSectionController(this, palette, prefs, previewCache, recreate -> {
            if (monitoringController != null) monitoringController.syncPreferencesToResourceManager();
            if (recreate) {
                recreate();
            } else {
                renderActiveTab();
            }
        });

        buildShell();
        renderActiveTab();

        if (prefs.isAppLockEnabled() && !appUnlocked) {
            showAppLockOverlay();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppLockManager.applyRecentsPrivacyFlag(this, prefs.isAppLockEnabled());
        if (!prefs.isAppLockEnabled() || appUnlocked) {
            renderActiveTab();
            resumeSchedules();
        }
    }

    @Override
    protected void onPause() {
        pauseSchedules();
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (monitoringController != null) monitoringController.pauseMonitoring();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_TAB, activeTab);
        outState.putString(STATE_SEARCH, searchQuery);
        outState.putString(STATE_LOCATION, locationFilter);
        outState.putBoolean(STATE_SEARCH_OPEN, searchVisible);
        outState.putBoolean(STATE_UNLOCKED, appUnlocked);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        pauseSchedules();
        scheduleExecutor.shutdown();
        snapshotExecutor.shutdownNow();
        if (backupController != null) backupController.shutdown();
        if (monitoringController != null) monitoringController.shutdown();
        if (recordingsController != null) recordingsController.shutdown();
    }

    void chooseConfigBackup(boolean export) {
        if (backupController != null && (!prefs.isAppLockEnabled() || appUnlocked)) backupController.choose(export);
    }

    public void refreshCurrentTabFromChild() {
        renderActiveTab();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (backupController != null && backupController.handleResult(requestCode, resultCode, data)) return;
        if (requestCode == AppLockManager.REQ_DEVICE_CREDENTIAL) {
            if (resultCode == RESULT_OK) {
                unlockAppUi();
            }
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (searchVisible) {
            searchVisible = false;
            searchQuery = "";
            renderActiveTab();
            return;
        }
        if (activeTab != 0) {
            if (activeTab == 1 && monitoringController != null) monitoringController.pauseMonitoring();
            activeTab = 0;
            bottomNav.setSelectedTab(0);
            renderActiveTab();
            return;
        }
        super.onBackPressed();
    }

    private void buildShell() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(palette.background);

        mainColumn = new LinearLayout(this);
        mainColumn.setOrientation(LinearLayout.VERTICAL);
        mainColumn.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        toolbarSlot = new LinearLayout(this);
        toolbarSlot.setOrientation(LinearLayout.VERTICAL);
        mainColumn.addView(toolbarSlot);

        contentScroll = new ScrollView(this);
        contentScroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        contentScroll.setFillViewport(true);

        contentHost = new LinearLayout(this);
        contentHost.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeManager.dp(this, 16);
        contentHost.setPadding(pad, ThemeManager.dp(this, 8), pad, ThemeManager.dp(this, 24));
        contentScroll.addView(contentHost);
        mainColumn.addView(contentScroll);

        bottomNav = new CamLibreComponents.BottomNavBar(this, palette, tabIdx -> {
            if (activeTab == tabIdx) return;
            if (activeTab == 1 && monitoringController != null) {
                monitoringController.pauseMonitoring();
            }
            activeTab = tabIdx;
            renderActiveTab();
        });
        bottomNav.setSelectedTab(activeTab);
        mainColumn.addView(bottomNav.root);

        rootFrame.addView(mainColumn);
        setContentView(rootFrame);

        ThemeManager.applyEdgeToEdgePadding(toolbarSlot, bottomNav.root);
    }

    private void renderActiveTab() {
        toolbarSlot.removeAllViews();
        contentHost.removeAllViews();

        if (!ThemeManager.shouldReduceMotion(this, prefs)) {
            contentHost.setAlpha(0f);
            contentHost.animate().alpha(1f).setDuration(ThemeManager.ANIM_FAST_MS).start();
        }

        if (activeTab == 0) {
            if (monitoringController != null) monitoringController.pauseMonitoring();
            renderCamerasTab();
        } else if (activeTab == 1) {
            toolbarSlot.addView(CamLibreComponents.createToolbar(
                    this, palette, getString(R.string.monitoring_title), null, false));
            contentHost.addView(monitoringController.buildView());
        } else if (activeTab == 2) {
            if (monitoringController != null) monitoringController.pauseMonitoring();
            toolbarSlot.addView(CamLibreComponents.createToolbar(
                    this, palette, getString(R.string.recordings_title), null, false));
            contentHost.addView(recordingsController.buildView());
        } else {
            if (monitoringController != null) monitoringController.pauseMonitoring();
            toolbarSlot.addView(CamLibreComponents.createToolbar(
                    this, palette, getString(R.string.settings_title), null, false));
            contentHost.addView(settingsController.buildView());
        }
    }

    // =========================================================================
    // Tab 0 — My Cameras (Fase E)
    // =========================================================================
    private void renderCamerasTab() {
        List<CameraProfile> allCameras = store.loadAll();
        boolean compact = prefs.getCameraViewMode() == AppPreferences.CameraViewMode.COMPACT;

        String countSubtitle = allCameras.isEmpty()
                ? getString(R.string.brand_tagline)
                : getResources().getQuantityString(R.plurals.cameras_count_summary, allCameras.size(), allCameras.size());

        View btnSearch = CamLibreComponents.createIconButton(
                this, palette, R.drawable.ic_cl_search,
                getString(R.string.action_search_cameras),
                searchVisible ? palette.primary : palette.textPrimary,
                v -> {
                    searchVisible = !searchVisible;
                    if (!searchVisible) searchQuery = "";
                    renderActiveTab();
                });

        View btnViewToggle = CamLibreComponents.createIconButton(
                this, palette, compact ? R.drawable.ic_cl_grid : R.drawable.ic_cl_list,
                getString(R.string.action_toggle_view),
                palette.textPrimary,
                v -> {
                    prefs.setCameraViewMode(compact
                            ? AppPreferences.CameraViewMode.CARDS
                            : AppPreferences.CameraViewMode.COMPACT);
                    renderActiveTab();
                });

        View btnAdd = CamLibreComponents.createIconButton(
                this, palette, R.drawable.ic_cl_add,
                getString(R.string.action_add_camera),
                palette.primary,
                v -> startActivity(new Intent(this, OnboardingActivity.class)));

        toolbarSlot.addView(CamLibreComponents.createToolbar(
                this, palette, getString(R.string.app_name), countSubtitle, true,
                btnSearch, btnViewToggle, btnAdd));

        // Security warning if Keystore had a transient error
        if (store.getLastError() != null) {
            TextView warn = new TextView(this);
            warn.setText(getString(R.string.security_notice_title) + ": " + store.getLastError());
            warn.setTextColor(palette.warning);
            warn.setTextSize(12.5f);
            warn.setBackground(ThemeManager.roundedRect(
                    ThemeManager.withAlpha(palette.warning, 26), palette.warning,
                    ThemeManager.dp(this, 1), ThemeManager.dp(this, 12)));
            int p = ThemeManager.dp(this, 12);
            warn.setPadding(p, p, p, p);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wlp.bottomMargin = ThemeManager.dp(this, 10);
            warn.setLayoutParams(wlp);
            contentHost.addView(warn);
        }

        // Honest local Wi-Fi status notice if no private LAN interface detected
        List<NetworkScanner.LanInterface> lans = CameraDiscoveryManager.listLocalInterfaces();
        if (lans.isEmpty() && !allCameras.isEmpty()) {
            TextView noWifi = new TextView(this);
            noWifi.setText("○ " + getString(R.string.empty_no_wifi_title) + " — " + getString(R.string.empty_no_wifi_body));
            noWifi.setTextColor(palette.textSecondary);
            noWifi.setTextSize(12f);
            noWifi.setBackground(ThemeManager.roundedRect(
                    palette.surface, palette.divider, ThemeManager.dp(this, 1), ThemeManager.dp(this, 10)));
            int p = ThemeManager.dp(this, 10);
            noWifi.setPadding(p, p, p, p);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.bottomMargin = ThemeManager.dp(this, 10);
            noWifi.setLayoutParams(nlp);
            contentHost.addView(noWifi);
        }

        if (allCameras.isEmpty()) {
            contentHost.addView(CamLibreComponents.createEmptyState(
                    this, palette, R.drawable.ic_cl_camera,
                    getString(R.string.empty_cameras_title),
                    getString(R.string.empty_cameras_body),
                    getString(R.string.empty_cameras_cta),
                    v -> startActivity(new Intent(this, OnboardingActivity.class))));
            return;
        }

        // Collapsible search input
        if (searchVisible) {
            EditText etSearch = new EditText(this);
            etSearch.setHint(getString(R.string.search_hint));
            etSearch.setText(searchQuery);
            etSearch.setTextColor(palette.textPrimary);
            etSearch.setHintTextColor(palette.textSecondary);
            etSearch.setSingleLine(true);
            etSearch.setMinHeight(ThemeManager.dp(this, 48));
            etSearch.setBackground(ThemeManager.roundedRect(
                    palette.surface, palette.primary, ThemeManager.dp(this, 1), ThemeManager.dp(this, 12)));
            etSearch.setPadding(ThemeManager.dp(this, 14), ThemeManager.dp(this, 10),
                    ThemeManager.dp(this, 14), ThemeManager.dp(this, 10));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.bottomMargin = ThemeManager.dp(this, 10);
            etSearch.setLayoutParams(slp);
            etSearch.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    searchQuery = s != null ? s.toString() : "";
                    rebuildCameraListOnly(allCameras);
                }
                @Override public void afterTextChanged(Editable s) {}
            });
            contentHost.addView(etSearch);
        }

        // Horizontal filter chips: All, Favorites, Dynamic Locations, Sort button
        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(0, 0, 0, ThemeManager.dp(this, 12));

        chipRow.addView(CamLibreComponents.createFilterChip(
                this, palette, getString(R.string.filter_all_locations),
                CameraOrganizer.FILTER_ALL.equals(locationFilter),
                v -> { locationFilter = CameraOrganizer.FILTER_ALL; renderActiveTab(); }));
        chipRow.addView(CamLibreComponents.createFilterChip(
                this, palette, "★ " + getString(R.string.filter_favorites),
                CameraOrganizer.FILTER_FAVORITES.equals(locationFilter),
                v -> { locationFilter = CameraOrganizer.FILTER_FAVORITES; renderActiveTab(); }));

        for (String loc : CameraOrganizer.extractDistinctLocations(allCameras)) {
            chipRow.addView(CamLibreComponents.createFilterChip(
                    this, palette, loc, loc.equalsIgnoreCase(locationFilter),
                    v -> { locationFilter = loc; renderActiveTab(); }));
        }

        chipRow.addView(CamLibreComponents.createFilterChip(
                this, palette, getString(R.string.action_sort) + ": " + sortLabel(prefs.getSortOrder()),
                false, v -> showSortPicker()));

        chipScroll.addView(chipRow);
        contentHost.addView(chipScroll);

        LinearLayout listWrap = new LinearLayout(this);
        listWrap.setId(View.generateViewId());
        listWrap.setTag("camera_list_wrap");
        listWrap.setOrientation(LinearLayout.VERTICAL);
        contentHost.addView(listWrap);

        populateCameraList(listWrap, allCameras);
    }

    private void rebuildCameraListOnly(List<CameraProfile> allCameras) {
        View v = contentHost.findViewWithTag("camera_list_wrap");
        if (v instanceof LinearLayout) {
            populateCameraList((LinearLayout) v, allCameras);
        }
    }

    private void populateCameraList(LinearLayout container, List<CameraProfile> allCameras) {
        container.removeAllViews();
        List<CameraProfile> visible = CameraOrganizer.filterAndSort(
                allCameras, searchQuery, locationFilter, prefs.getSortOrder());

        if (visible.isEmpty()) {
            container.addView(CamLibreComponents.createEmptyState(
                    this, palette, R.drawable.ic_cl_search,
                    getString(R.string.empty_search_title),
                    getString(R.string.empty_search_body),
                    getString(R.string.filter_all_locations),
                    v -> {
                        searchQuery = "";
                        locationFilter = CameraOrganizer.FILTER_ALL;
                        renderActiveTab();
                    }));
            return;
        }

        boolean compact = prefs.getCameraViewMode() == AppPreferences.CameraViewMode.COMPACT;
        boolean previewsEnabled = prefs.isPreviewsEnabled();
        boolean twoColumns = !compact && getResources().getConfiguration().screenWidthDp >= 600;

        CamLibreComponents.CameraCardCallbacks callbacks = new CamLibreComponents.CameraCardCallbacks() {
            @Override public void onOpen(CameraProfile camera) {
                Intent i = new Intent(MainActivity.this, StreamActivity.class);
                i.putExtra(StreamActivity.EXTRA_CAMERA_ID, camera.id);
                startActivity(i);
            }

            @Override public void onToggleFavorite(CameraProfile camera) {
                camera.favorite = !camera.favorite;
                try {
                    store.upsert(camera);
                    renderActiveTab();
                } catch (SecureCredentialCipher.CredentialCryptoException e) {
                    Toast.makeText(MainActivity.this, e.getMessage(), Toast.LENGTH_LONG).show();
                }
            }

            @Override public void onMenu(CameraProfile camera, View anchor) {
                showCameraContextSheet(camera);
            }
        };

        if (twoColumns) {
            for (int i = 0; i < visible.size(); i += 2) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                for (int j = 0; j < 2; j++) {
                    int idx = i + j;
                    if (idx < visible.size()) {
                        CameraProfile cam = visible.get(idx);
                        View card = buildCardFor(cam, false, previewsEnabled, callbacks);
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                        if (j == 0) lp.rightMargin = ThemeManager.dp(this, 6);
                        else lp.leftMargin = ThemeManager.dp(this, 6);
                        lp.bottomMargin = ThemeManager.dp(this, 12);
                        card.setLayoutParams(lp);
                        row.addView(card);
                    } else {
                        View spacer = new View(this);
                        spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
                        row.addView(spacer);
                    }
                }
                container.addView(row);
            }
        } else {
            for (CameraProfile cam : visible) {
                container.addView(buildCardFor(cam, compact, previewsEnabled, callbacks));
            }
        }
    }

    private View buildCardFor(CameraProfile cam, boolean compact, boolean previewsEnabled,
                              CamLibreComponents.CameraCardCallbacks cb) {
        Bitmap preview = (!compact && previewsEnabled) ? previewCache.loadPreviewBitmap(cam.id) : null;
        long ts = preview != null ? previewCache.getPreviewTimestampMs(cam.id) : 0L;
        boolean recActive = CameraEngine.getInstance().getConnectionManager().getActiveSession(cam.id) != null
                && CameraEngine.getInstance().getConnectionManager().getActiveSession(cam.id).isRecording();
        return CamLibreComponents.createCameraCard(
                this, palette, cam, compact, previewsEnabled, preview, ts, recActive, cb);
    }

    private void showCameraContextSheet(CameraProfile cam) {
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);

        final Dialog[] dlgHolder = new Dialog[1];
        actions.addView(CamLibreComponents.createSettingsRow(
                this, palette, getString(R.string.card_action_open), cam.getSubtitle(), null, v -> {
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    Intent i = new Intent(this, StreamActivity.class);
                    i.putExtra(StreamActivity.EXTRA_CAMERA_ID, cam.id);
                    startActivity(i);
                }));
        actions.addView(CamLibreComponents.createSettingsRow(
                this, palette, getString(R.string.menu_rename), null, null, v -> {
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    showRenameDialog(cam);
                }));
        actions.addView(CamLibreComponents.createSettingsRow(
                this, palette, getString(R.string.menu_edit), null, null, v -> {
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    Intent i = new Intent(this, OnboardingActivity.class);
                    i.putExtra(OnboardingActivity.EXTRA_EDIT_CAMERA_ID, cam.id);
                    startActivity(i);
                }));
        if (prefs.isPreviewsEnabled() && cam.snapshotUrl != null && !cam.snapshotUrl.isEmpty()) {
            actions.addView(CamLibreComponents.createSettingsRow(
                    this, palette, getString(R.string.menu_refresh_preview), null, null, v -> {
                        if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                        refreshSnapshotPreviewAsync(cam);
                    }));
        }
        actions.addView(CamLibreComponents.createSettingsRow(
                this, palette, getString(R.string.menu_delete), null, null, v -> {
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    CamLibreComponents.showConfirmationDialog(
                            this,
                            getString(R.string.confirm_delete_camera_title),
                            getString(R.string.confirm_delete_camera_msg, cam.name),
                            getString(R.string.action_delete),
                            () -> {
                                try {
                                    store.delete(cam.id);
                                    previewCache.deletePreview(cam.id);
                                    if (groupRepo != null) groupRepo.pruneCameraId(cam.id);
                                    renderActiveTab();
                                } catch (SecureCredentialCipher.CredentialCryptoException e) {
                                    Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                                }
                            });
                }));
        dlgHolder[0] = CamLibreComponents.showBottomSheet(this, palette, cam.name, actions);
    }

    private void showRenameDialog(CameraProfile cam) {
        EditText et = new EditText(this);
        et.setText(cam.name);
        et.setSingleLine(true);
        int pad = ThemeManager.dp(this, 16);
        et.setPadding(pad, pad, pad, pad);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.menu_rename))
                .setView(et)
                .setPositiveButton(getString(R.string.action_save), (d, w) -> {
                    String n = et.getText().toString().trim();
                    if (!n.isEmpty()) {
                        cam.name = n;
                        try {
                            store.upsert(cam);
                            renderActiveTab();
                        } catch (SecureCredentialCipher.CredentialCryptoException e) {
                            Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton(getString(R.string.action_cancel), null)
                .show();
    }

    private void refreshSnapshotPreviewAsync(CameraProfile cam) {
        snapshotExecutor.execute(() -> {
            Bitmap bmp = MjpegClient.fetchSingleSnapshot(cam.snapshotUrl, cam.username, cam.password, 4000);
            if (bmp != null) {
                previewCache.savePreviewBitmap(cam.id, bmp);
                bmp.recycle();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) renderActiveTab();
                });
            }
        });
    }

    private String sortLabel(AppPreferences.SortOrder o) {
        if (o == AppPreferences.SortOrder.NAME_ASC) return getString(R.string.sort_name_asc);
        if (o == AppPreferences.SortOrder.LOCATION) return getString(R.string.sort_location);
        return getString(R.string.sort_favorites_first);
    }

    private void showSortPicker() {
        String[] labels = {
                getString(R.string.sort_favorites_first),
                getString(R.string.sort_name_asc),
                getString(R.string.sort_location)
        };
        AppPreferences.SortOrder[] orders = {
                AppPreferences.SortOrder.FAVORITES_FIRST,
                AppPreferences.SortOrder.NAME_ASC,
                AppPreferences.SortOrder.LOCATION
        };
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.action_sort))
                .setItems(labels, (d, which) -> {
                    prefs.setSortOrder(orders[which]);
                    renderActiveTab();
                })
                .show();
    }

    // =========================================================================
    // Native App Lock Overlay (Fase J & P)
    // =========================================================================
    private void showAppLockOverlay() {
        if (lockOverlay != null) return;
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(palette.background);
        int pad = ThemeManager.dp(this, 24);
        overlay.setPadding(pad, pad, pad, pad);
        overlay.setClickable(true);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        overlay.addView(CamLibreComponents.createEmptyState(
                this, palette, R.drawable.ic_cl_lock,
                getString(R.string.lock_title),
                getString(R.string.lock_subtitle),
                getString(R.string.lock_button),
                v -> triggerAppUnlock()));

        lockOverlay = overlay;
        rootFrame.addView(overlay);
        triggerAppUnlock();
    }

    private void triggerAppUnlock() {
        AppLockManager.promptUnlock(this, new AppLockManager.AuthCallback() {
            @Override public void onUnlocked() {
                runOnUiThread(MainActivity.this::unlockAppUi);
            }
            @Override public void onFailedOrCancelled(String reason) {
                // Keep lock overlay visible; user can retry with Unlock button
            }
        });
    }

    private void unlockAppUi() {
        appUnlocked = true;
        resumeSchedules();
        if (lockOverlay != null) {
            rootFrame.removeView(lockOverlay);
            lockOverlay = null;
        }
        renderActiveTab();
    }
}
