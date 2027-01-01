package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.util.Size;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.nvr.ForegroundRecordingService;
import com.camlibre.app.nvr.LocalNvrEngine;
import com.camlibre.app.nvr.RecordingIndexRepository.BookmarkRecord;
import com.camlibre.app.nvr.RecordingIndexRepository.ScheduleRecord;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;
import com.camlibre.app.nvr.RecordingRecoveryManager;
import com.camlibre.app.nvr.RecordingScheduler;
import com.camlibre.app.nvr.RecordingState;
import com.camlibre.app.nvr.RecordingTimelineEngine;
import com.camlibre.app.nvr.RetentionPolicyManager;
import com.camlibre.app.nvr.StorageBudgetManager;
import com.camlibre.app.nvr.StorageForecastEngine;
import com.camlibre.app.storage.AppPreferences;
import com.camlibre.app.storage.CameraStore;
import com.camlibre.app.storage.RecordingsRepository;
import com.camlibre.app.storage.RecordingsRepository.MediaFilter;
import com.camlibre.app.storage.RecordingsRepository.MediaItem;
import com.camlibre.app.storage.RecordingsRepository.MediaSort;
import com.camlibre.app.ui.design.CamLibreComponents;
import com.camlibre.app.ui.design.ThemeManager;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.text.DateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Recording Center UX/UI Controller (Fase V — Mission 04).
 *
 * Organized into 6 local-first tabs conserving CamLibre Design System 1.0:
 * Summary | Timeline | Files | Schedules | Protected | Storage.
 * Shows strictly real indexed segments, MediaStore files, storage measurements, and honest autonomy estimates.
 */
public final class RecordingsSectionController {

    private static final int SUBTAB_SUMMARY = 0;
    private static final int SUBTAB_TIMELINE = 1;
    private static final int SUBTAB_FILES = 2;
    private static final int SUBTAB_SCHEDULES = 3;
    private static final int SUBTAB_PROTECTED = 4;
    private static final int SUBTAB_STORAGE = 5;

    private final Activity activity;
    private final Palette palette;
    private final AppPreferences prefs;
    private final LocalNvrEngine nvrEngine;
    private final CameraStore cameraStore;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CamLibre-MediaIO");
        t.setDaemon(true);
        return t;
    });

    private int activeSubTab = SUBTAB_SUMMARY;
    private MediaFilter currentFilter = MediaFilter.ALL;
    private MediaSort currentSort = MediaSort.NEWEST_FIRST;
    private List<MediaItem> cachedItems = Collections.emptyList();
    private long timelineDayMs = System.currentTimeMillis();
    private RecordingTimelineEngine.ZoomLevel timelineZoom = RecordingTimelineEngine.ZoomLevel.DAY;
    private String timelineCameraId = "";

    private LinearLayout subTabBar;
    private LinearLayout bodyHost;

    public RecordingsSectionController(Activity activity, Palette palette) {
        this.activity = activity;
        this.palette = palette;
        this.prefs = new AppPreferences(activity);
        this.nvrEngine = LocalNvrEngine.getInstance(activity);
        this.cameraStore = new CameraStore(activity);
    }

    public View buildView() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        HorizontalScrollView subScroll = new HorizontalScrollView(activity);
        subScroll.setHorizontalScrollBarEnabled(false);
        subTabBar = new LinearLayout(activity);
        subTabBar.setOrientation(LinearLayout.HORIZONTAL);
        subScroll.addView(subTabBar);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = ThemeManager.dp(activity, 12);
        subScroll.setLayoutParams(slp);
        root.addView(subScroll);

        bodyHost = new LinearLayout(activity);
        bodyHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(bodyHost);

        rebuildSubTabBar();
        renderActiveSubTab();
        return root;
    }

    private void rebuildSubTabBar() {
        subTabBar.removeAllViews();
        int[] labels = {
                R.string.nvr_tab_summary, R.string.nvr_tab_timeline, R.string.nvr_tab_files,
                R.string.nvr_tab_schedules, R.string.nvr_tab_protected, R.string.nvr_tab_storage
        };
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            subTabBar.addView(CamLibreComponents.createFilterChip(
                    activity, palette, activity.getString(labels[i]), activeSubTab == idx, v -> {
                        activeSubTab = idx;
                        rebuildSubTabBar();
                        renderActiveSubTab();
                    }));
        }
    }

    private void renderActiveSubTab() {
        bodyHost.removeAllViews();
        switch (activeSubTab) {
            case SUBTAB_TIMELINE: renderTimelineTab(); break;
            case SUBTAB_FILES: renderFilesTab(); break;
            case SUBTAB_SCHEDULES: renderSchedulesTab(); break;
            case SUBTAB_PROTECTED: renderProtectedTab(); break;
            case SUBTAB_STORAGE: renderStorageTab(); break;
            case SUBTAB_SUMMARY:
            default: renderSummaryTab(); break;
        }
    }

    // 1. SUMMARY TAB
    private void renderSummaryTab() {
        List<SegmentRecord> segs = nvrEngine.getIndexRepository().querySegments(null, 0, 0, false, 500, 0);
        int protectedCount = 0;
        for (SegmentRecord s : segs) if (s.protectedFlag) protectedCount++;
        int schedCount = nvrEngine.getIndexRepository().loadAllSchedules().size();
        long budgetBytes = prefs.getNvrStorageBudgetGb() * StorageBudgetManager.GB;
        StorageBudgetManager.StorageSnapshot snap = StorageBudgetManager.captureSnapshot(
                activity, nvrEngine.getIndexRepository(), budgetBytes, StorageBudgetManager.MIN_RESERVED_FREE_BYTES);

        bodyHost.addView(makeInfoCard(
                activity.getString(R.string.nvr_tab_summary),
                activity.getString(R.string.nvr_summary_active, nvrEngine.getActiveRecordingCount()) + "\n"
                        + activity.getString(R.string.nvr_summary_indexed, segs.size(), protectedCount) + "\n"
                        + activity.getString(R.string.nvr_summary_schedules, schedCount) + "\n"
                        + "CamLibre: " + RecordingsRepository.formatBytes(snap.getTotalCamLibreBytes())
                        + " • Libre: " + RecordingsRepository.formatBytes(snap.deviceFreeBytes)
                        + (snap.alertMessage.isEmpty() ? "" : ("\n⚠ " + snap.alertMessage))));

        if (nvrEngine.getActiveRecordingCount() > 0) {
            Button btnStopAll = CamLibreComponents.createSecondaryButton(
                    activity, palette, activity.getString(R.string.nvr_summary_stop_all), v -> {
                        nvrEngine.stopAllSessions(RecordingState.TerminationReason.USER_STOPPED, System.currentTimeMillis());
                        ForegroundRecordingService.stopServiceCleanly(activity);
                        renderActiveSubTab();
                    });
            bodyHost.addView(btnStopAll);
        }

        Button btnRecover = CamLibreComponents.createPrimaryButton(
                activity, palette, activity.getString(R.string.nvr_summary_recovery_btn), v ->
                        ioExecutor.execute(() -> {
                            RecordingRecoveryManager.RecoveryReport rep = nvrEngine.runStartupRecovery();
                            activity.runOnUiThread(() -> {
                                Toast.makeText(activity, activity.getString(R.string.nvr_summary_recovery_result,
                                        rep.recoveredCount, rep.unrecoverableCount,
                                        rep.indexReconciliation.missingFilesMarkedUnavailable), Toast.LENGTH_LONG).show();
                                renderActiveSubTab();
                            });
                        }));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = ThemeManager.dp(activity, 10);
        btnRecover.setLayoutParams(blp);
        bodyHost.addView(btnRecover);
    }

    // 2. TIMELINE TAB (Real camera selector, real zoom window filtering & pagination)
    private void renderTimelineTab() {
        List<CameraProfile> allCams = cameraStore.loadAll();
        HorizontalScrollView camScroll = new HorizontalScrollView(activity);
        camScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout camRow = new LinearLayout(activity);
        camRow.setOrientation(LinearLayout.HORIZONTAL);
        camRow.addView(CamLibreComponents.createFilterChip(activity, palette,
                activity.getString(R.string.monitoring_group_all), timelineCameraId.isEmpty(), v -> {
                    timelineCameraId = "";
                    renderActiveSubTab();
                }));
        for (CameraProfile c : allCams) {
            camRow.addView(CamLibreComponents.createFilterChip(activity, palette, c.name,
                    c.id.equals(timelineCameraId), v -> {
                        timelineCameraId = c.id;
                        renderActiveSubTab();
                    }));
        }
        camScroll.addView(camRow);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = ThemeManager.dp(activity, 8);
        camScroll.setLayoutParams(clp);
        bodyHost.addView(camScroll);

        LinearLayout navRow = new LinearLayout(activity);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER_VERTICAL);
        navRow.addView(CamLibreComponents.createFilterChip(activity, palette, "◀ " + activity.getString(R.string.nvr_timeline_prev_day), false, v -> {
            timelineDayMs -= 24L * 3600_000L;
            renderActiveSubTab();
        }));
        navRow.addView(CamLibreComponents.createFilterChip(activity, palette,
                DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(timelineDayMs)), true, null));
        navRow.addView(CamLibreComponents.createFilterChip(activity, palette, activity.getString(R.string.nvr_timeline_next_day) + " ▶", false, v -> {
            timelineDayMs += 24L * 3600_000L;
            renderActiveSubTab();
        }));
        bodyHost.addView(navRow);

        LinearLayout zoomRow = new LinearLayout(activity);
        zoomRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams zlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        zlp.topMargin = ThemeManager.dp(activity, 8);
        zlp.bottomMargin = ThemeManager.dp(activity, 10);
        zoomRow.setLayoutParams(zlp);
        for (RecordingTimelineEngine.ZoomLevel z : RecordingTimelineEngine.ZoomLevel.values()) {
            zoomRow.addView(CamLibreComponents.createFilterChip(activity, palette, z.labelEs, timelineZoom == z, v -> {
                timelineZoom = z;
                renderActiveSubTab();
            }));
        }
        bodyHost.addView(zoomRow);

        RecordingTimelineEngine.DayTimeline tl = RecordingTimelineEngine.buildDayTimeline(
                nvrEngine.getIndexRepository(), timelineCameraId, timelineDayMs, TimeZone.getDefault());
        // Apply genuine zoom window filtering relative to latest recorded block (or day start)
        long windowMs = timelineZoom.windowMinutes * 60_000L;
        long anchorEnd = tl.blocks.isEmpty() ? tl.dayEndMs : tl.blocks.get(tl.blocks.size() - 1).endMs;
        long windowStart = (timelineZoom == RecordingTimelineEngine.ZoomLevel.DAY)
                ? tl.dayStartMs : Math.max(tl.dayStartMs, anchorEnd - windowMs);

        java.util.List<RecordingTimelineEngine.TimelineBlock> visibleBlocks = new java.util.ArrayList<>();
        for (RecordingTimelineEngine.TimelineBlock b : tl.blocks) {
            if (b.endMs >= windowStart && b.startMs <= anchorEnd) {
                visibleBlocks.add(b);
            }
        }

        if (visibleBlocks.isEmpty()) {
            bodyHost.addView(CamLibreComponents.createEmptyState(
                    activity, palette, R.drawable.ic_cl_recordings,
                    activity.getString(R.string.nvr_tab_timeline),
                    activity.getString(R.string.nvr_timeline_empty),
                    null, null));
            return;
        }
        DateFormat tf = DateFormat.getTimeInstance(DateFormat.SHORT);
        int maxShown = Math.min(visibleBlocks.size(), 50);
        for (int i = 0; i < maxShown; i++) {
            RecordingTimelineEngine.TimelineBlock b = visibleBlocks.get(i);
            String range = tf.format(new Date(b.startMs)) + " – " + tf.format(new Date(b.endMs));
            String title = b.type == RecordingTimelineEngine.BlockType.INTERRUPTION_GAP
                    ? activity.getString(R.string.nvr_timeline_gap)
                    : (b.segment != null ? b.segment.cameraName + " • " + b.label : b.label);
            View row = CamLibreComponents.createSettingsRow(activity, palette, title, range,
                    b.segment != null ? RecordingsRepository.formatDuration(b.segment.durationMs) : "—",
                    b.segment != null ? v -> openSegmentInPlayback(b.segment) : null);
            bodyHost.addView(row);
        }
    }

    // 3. FILES TAB (Preserves Mission 02 MediaStore + NVR Segments)
    private void renderFilesTab() {
        LinearLayout filterRow = new LinearLayout(activity);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.addView(CamLibreComponents.createFilterChip(activity, palette,
                activity.getString(R.string.filter_all_media), currentFilter == MediaFilter.ALL,
                v -> { currentFilter = MediaFilter.ALL; renderActiveSubTab(); }));
        filterRow.addView(CamLibreComponents.createFilterChip(activity, palette,
                activity.getString(R.string.filter_videos), currentFilter == MediaFilter.VIDEOS,
                v -> { currentFilter = MediaFilter.VIDEOS; renderActiveSubTab(); }));
        filterRow.addView(CamLibreComponents.createFilterChip(activity, palette,
                activity.getString(R.string.filter_photos), currentFilter == MediaFilter.PHOTOS,
                v -> { currentFilter = MediaFilter.PHOTOS; renderActiveSubTab(); }));
        filterRow.addView(CamLibreComponents.createFilterChip(activity, palette,
                currentSort == MediaSort.NEWEST_FIRST
                        ? activity.getString(R.string.sort_newest)
                        : activity.getString(R.string.sort_oldest),
                false,
                v -> {
                    currentSort = (currentSort == MediaSort.NEWEST_FIRST) ? MediaSort.OLDEST_FIRST : MediaSort.NEWEST_FIRST;
                    renderActiveSubTab();
                }));
        bodyHost.addView(filterRow);

        LinearLayout listHolder = new LinearLayout(activity);
        listHolder.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.topMargin = ThemeManager.dp(activity, 10);
        listHolder.setLayoutParams(llp);
        bodyHost.addView(listHolder);

        ioExecutor.execute(() -> {
            List<MediaItem> loaded = RecordingsRepository.loadAllLocalMedia(activity);
            List<SegmentRecord> nvrSegs = nvrEngine.getIndexRepository().querySegments(null, 0, 0, false, 200, 0);
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                cachedItems = loaded;
                listHolder.removeAllViews();
                if (currentFilter != MediaFilter.PHOTOS) {
                    for (SegmentRecord seg : nvrSegs) {
                        listHolder.addView(CamLibreComponents.createSettingsRow(
                                activity, palette,
                                (seg.protectedFlag ? "🔒 " : "") + seg.cameraName + " (" + seg.mode.labelEs + ")",
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(seg.startMs))
                                        + " • " + RecordingsRepository.formatBytes(seg.sizeBytes)
                                        + " • " + seg.integrityStatus,
                                RecordingsRepository.formatDuration(seg.durationMs),
                                v -> openSegmentInPlayback(seg)));
                    }
                }
                List<MediaItem> filtered = RecordingsRepository.filterAndSort(cachedItems, currentFilter, currentSort);
                if (filtered.isEmpty() && nvrSegs.isEmpty()) {
                    listHolder.addView(CamLibreComponents.createEmptyState(
                            activity, palette, R.drawable.ic_cl_recordings,
                            activity.getString(R.string.empty_recordings_title),
                            activity.getString(R.string.empty_recordings_body),
                            null, null));
                    return;
                }
                for (MediaItem item : filtered) {
                    listHolder.addView(buildMediaCard(item));
                }
            });
        });
    }

    // 4. SCHEDULES TAB
    private void renderSchedulesTab() {
        TextView note = new TextView(activity);
        note.setText(activity.getString(R.string.nvr_schedule_android_note));
        note.setTextColor(palette.textSecondary);
        note.setTextSize(12f);
        bodyHost.addView(note);

        Button btnAdd = CamLibreComponents.createPrimaryButton(
                activity, palette, activity.getString(R.string.nvr_schedule_add), v -> showAddScheduleDialog());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = ThemeManager.dp(activity, 8);
        blp.bottomMargin = ThemeManager.dp(activity, 10);
        btnAdd.setLayoutParams(blp);
        bodyHost.addView(btnAdd);

        bodyHost.addView(CamLibreComponents.createSecondaryButton(activity, palette,
                activity.getString(R.string.nvr_mode_config), v -> chooseRecordingMode()));
        List<ScheduleRecord> schedules = nvrEngine.getIndexRepository().loadAllSchedules();
        if (schedules.isEmpty()) {
            bodyHost.addView(CamLibreComponents.createEmptyState(
                    activity, palette, R.drawable.ic_cl_recordings,
                    activity.getString(R.string.nvr_tab_schedules),
                    activity.getString(R.string.nvr_schedule_empty),
                    null, null));
            return;
        }
        for (ScheduleRecord s : schedules) {
            String window = RecordingScheduler.formatDaysMask(s.daysMask) + " • "
                    + RecordingScheduler.formatMinuteOfDay(s.startMinuteOfDay) + "–"
                    + RecordingScheduler.formatMinuteOfDay(s.endMinuteOfDay);
            bodyHost.addView(CamLibreComponents.createSettingsRow(
                    activity, palette,
                    "Cámara: " + s.cameraId + (s.enabled ? "" : " (Pausada)"),
                    window + (s.chargingOnly ? " • Solo cargando" : "")
                            + (s.lastStatus != null && !s.lastStatus.isEmpty() ? " • " + s.lastStatus : ""),
                    s.enabled ? "ON" : "OFF",
                    v -> {
                        String[] actions = {
                                s.enabled ? "Pausar programación" : "Activar programación",
                                activity.getString(R.string.action_delete),
                                activity.getString(R.string.nvr_schedule_edit)
                        };
                        new AlertDialog.Builder(activity)
                                .setTitle(window)
                                .setItems(actions, (dlg, which) -> {
                                    if (which == 0) {
                                        s.enabled = !s.enabled;
                                        nvrEngine.getIndexRepository().upsertSchedule(s);
                                        if (s.enabled) {
                                            com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy policy =
                                                    nvrEngine.getIndexRepository().getPolicy(s.cameraId);
                                            policy.mode = com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode.SCHEDULED;
                                            nvrEngine.getIndexRepository().savePolicy(policy);
                                        }
                                    } else if (which == 1) {
                                        nvrEngine.getIndexRepository().deleteSchedule(s.scheduleId);
                                    } else {
                                        editSchedule(s, false);
                                    }
                                    renderActiveSubTab();
                                })
                                .show();
                    }));
        }
    }

    // 5. PROTECTED & BOOKMARKS TAB
    private void renderProtectedTab() {
        List<SegmentRecord> prot = nvrEngine.getProtectedManager().listProtectedSegments();
        List<BookmarkRecord> bms = nvrEngine.getProtectedManager().searchBookmarks("");
        long protBytes = nvrEngine.getProtectedManager().computeProtectedTotalBytes();

        bodyHost.addView(makeInfoCard(
                activity.getString(R.string.nvr_tab_protected),
                "Segmentos protegidos: " + prot.size() + " (" + RecordingsRepository.formatBytes(protBytes) + ")\n"
                        + "Marcadores locales: " + bms.size()));

        if (prot.isEmpty() && bms.isEmpty()) {
            bodyHost.addView(CamLibreComponents.createEmptyState(
                    activity, palette, R.drawable.ic_cl_lock,
                    activity.getString(R.string.nvr_tab_protected),
                    activity.getString(R.string.nvr_protected_empty),
                    null, null));
            return;
        }
        for (SegmentRecord seg : prot) {
            bodyHost.addView(CamLibreComponents.createSettingsRow(
                    activity, palette, "🔒 " + seg.cameraName,
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(seg.startMs))
                            + " • " + RecordingsRepository.formatBytes(seg.sizeBytes),
                    RecordingsRepository.formatDuration(seg.durationMs),
                    v -> openSegmentInPlayback(seg)));
        }
        for (BookmarkRecord bm : bms) {
            bodyHost.addView(CamLibreComponents.createSettingsRow(
                    activity, palette, "★ " + bm.title,
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(bm.timestampMs))
                            + (bm.note.isEmpty() ? "" : (" — " + bm.note)),
                    null, null));
        }
    }

    // 6. STORAGE & RETENTION TAB
    private void renderStorageTab() {
        long budgetBytes = prefs.getNvrStorageBudgetGb() * StorageBudgetManager.GB;
        StorageBudgetManager.StorageSnapshot snap = StorageBudgetManager.captureSnapshot(
                activity, nvrEngine.getIndexRepository(), budgetBytes, StorageBudgetManager.MIN_RESERVED_FREE_BYTES);
        List<SegmentRecord> allSegs = nvrEngine.getIndexRepository().querySegments(null, 0, 0, false, 500, 0);
        long remaining = Math.max(0L, snap.effectiveBudgetBytes - snap.recordingsBytes);
        StorageForecastEngine.Forecast fc = StorageForecastEngine.computeForecast(allSegs, 1, remaining);

        bodyHost.addView(makeInfoCard(
                activity.getString(R.string.nvr_tab_storage),
                "Grabaciones NVR: " + RecordingsRepository.formatBytes(snap.recordingsBytes) + "\n"
                        + "Protegidas: " + RecordingsRepository.formatBytes(snap.protectedBytes)
                        + " • Temporales: " + RecordingsRepository.formatBytes(snap.tempBytes) + "\n"
                        + "Presupuesto efectivo: " + RecordingsRepository.formatBytes(snap.effectiveBudgetBytes)
                        + " (Libre disp.: " + RecordingsRepository.formatBytes(snap.deviceFreeBytes) + ")\n"
                        + activity.getString(R.string.nvr_storage_forecast_label) + ": " + fc.summaryEs));

        bodyHost.addView(CamLibreComponents.createSettingsRow(
                activity, palette, activity.getString(R.string.nvr_storage_budget_label),
                "1 GB / 5 GB / 10 GB / 25 GB / 50 GB",
                prefs.getNvrStorageBudgetGb() + " GB",
                v -> showBudgetPicker()));

        bodyHost.addView(CamLibreComponents.createSettingsRow(
                activity, palette, activity.getString(R.string.nvr_storage_retention_label),
                prefs.getNvrRetentionMode().labelEs,
                prefs.isNvrRetentionAutoDeleteOptIn() ? "ACTIVA" : "OFF",
                v -> showRetentionPicker()));

        Button btnRunRet = CamLibreComponents.createSecondaryButton(
                activity, palette, activity.getString(R.string.nvr_storage_run_retention), v -> {
                    RetentionPolicyManager.RetentionConfig cfg = new RetentionPolicyManager.RetentionConfig(
                            prefs.getNvrRetentionMode(), prefs.isNvrRetentionAutoDeleteOptIn(),
                            prefs.getNvrRetentionCustomDays(), snap.effectiveBudgetBytes);
                    RetentionPolicyManager.RetentionResult res = nvrEngine.runRetentionEnforcement(cfg, System.currentTimeMillis());
                    Toast.makeText(activity, res.notice, Toast.LENGTH_LONG).show();
                    renderActiveSubTab();
                });
        bodyHost.addView(btnRunRet);
    }

    private void showBudgetPicker() {
        int[] gbs = {1, 5, 10, 25, 50};
        String[] labels = {"1 GB", "5 GB", "10 GB", "25 GB", "50 GB"};
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.nvr_storage_budget_label))
                .setItems(labels, (d, which) -> {
                    prefs.setNvrStorageBudgetGb(gbs[which]);
                    nvrEngine.refreshStoragePreferences(activity);
                    renderActiveSubTab();
                })
                .show();
    }

    private void showRetentionPicker() {
        RetentionPolicyManager.RetentionMode[] modes = RetentionPolicyManager.RetentionMode.values();
        String[] labels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) labels[i] = modes[i].labelEs;
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.nvr_storage_retention_label))
                .setItems(labels, (d, which) -> {
                    RetentionPolicyManager.RetentionMode chosen = modes[which];
                    if (chosen == RetentionPolicyManager.RetentionMode.NONE) {
                        prefs.setNvrRetentionMode(chosen);
                        prefs.setNvrRetentionAutoDeleteOptIn(false);
                        nvrEngine.refreshStoragePreferences(activity);
                        renderActiveSubTab();
                    } else {
                        CamLibreComponents.showConfirmationDialog(
                                activity,
                                activity.getString(R.string.nvr_storage_retention_optin_title),
                                activity.getString(R.string.nvr_storage_retention_optin_msg),
                                activity.getString(R.string.action_continue),
                                () -> {
                                    prefs.setNvrRetentionMode(chosen);
                                    prefs.setNvrRetentionAutoDeleteOptIn(true);
                                    nvrEngine.refreshStoragePreferences(activity);
                                    renderActiveSubTab();
                                });
                    }
                })
                .show();
    }

    private void showAddScheduleDialog() {
        List<CameraProfile> cams = cameraStore.loadAll();
        if (cams.isEmpty()) {
            Toast.makeText(activity, activity.getString(R.string.empty_cameras_title), Toast.LENGTH_SHORT).show();
            return;
        }
        String[] camNames = new String[cams.size()];
        for (int i = 0; i < cams.size(); i++) camNames[i] = cams.get(i).name;
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.nvr_schedule_add))
                .setItems(camNames, (d, which) -> {
                    CameraProfile cam = cams.get(which);
                    ScheduleRecord s = new ScheduleRecord();
                    s.cameraId = cam.id;
                    s.daysMask = RecordingScheduler.DAYS_ALL;
                    s.startMinuteOfDay = 22 * 60;
                    s.endMinuteOfDay = 6 * 60;
                    s.enabled = false;
                    editSchedule(s, true);
                })
                .show();
    }

    private void chooseRecordingMode() {
        List<CameraProfile> cameras = cameraStore.loadAll();
        String[] names = new String[cameras.size()];
        for (int i = 0; i < names.length; i++) names[i] = cameras.get(i).name;
        new AlertDialog.Builder(activity).setTitle(R.string.nvr_mode_config)
                .setItems(names, (d, index) -> {
                    CameraProfile camera = cameras.get(index);
                    String[] modes = {activity.getString(R.string.nvr_mode_manual),
                            activity.getString(R.string.nvr_mode_continuous),
                            activity.getString(R.string.nvr_tab_schedules)};
                    new AlertDialog.Builder(activity).setTitle(R.string.nvr_mode_config)
                            .setItems(modes, (dd, mode) -> {
                                com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy policy =
                                        nvrEngine.getIndexRepository().getPolicy(camera.id);
                                policy.mode = mode == 1 ? com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode.CONTINUOUS
                                        : mode == 2 ? com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode.SCHEDULED
                                        : com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode.MANUAL;
                                nvrEngine.getIndexRepository().savePolicy(policy);
                                if (mode != 0 && android.os.Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(
                                        android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                                    activity.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 993);
                                renderActiveSubTab();
                            }).show();
                }).show();
    }

    private void editSchedule(ScheduleRecord original, boolean newSchedule) {
        // Keep persisted record untouched until the user confirms all settings.
        boolean[] days = new boolean[7];
        for (int i = 0; i < 7; i++) days[i] = (original.daysMask & (1 << i)) != 0;
        String[] labels = new java.text.DateFormatSymbols().getShortWeekdays();
        String[] weekdays = java.util.Arrays.copyOfRange(labels, 1, 8);
        new AlertDialog.Builder(activity).setTitle(R.string.nvr_schedule_days)
                .setMultiChoiceItems(weekdays, days, (d, i, checked) -> days[i] = checked)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.nvr_schedule_start, (d, w) -> {
                    int mask = 0;
                    for (int i = 0; i < 7; i++) if (days[i]) mask |= 1 << i;
                    if (mask == 0) return;
                    final int selectedDays = mask;
                    android.app.TimePickerDialog start = new android.app.TimePickerDialog(activity,
                            (v, hour, minute) -> {
                                int from = hour * 60 + minute;
                                android.app.TimePickerDialog end = new android.app.TimePickerDialog(activity,
                                        (vv, h, m) -> {
                                            int to = h * 60 + m;
                                            if (from == to) return;
                                            original.daysMask = selectedDays;
                                            original.startMinuteOfDay = from;
                                            original.endMinuteOfDay = to;
                                            if (newSchedule) original.enabled = true;
                                            nvrEngine.getIndexRepository().upsertSchedule(original);
                                            if (original.enabled) {
                                                if (android.os.Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(
                                                        android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                                                    activity.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 993);
                                                com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy policy =
                                                        nvrEngine.getIndexRepository().getPolicy(original.cameraId);
                                                policy.mode = com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode.SCHEDULED;
                                                nvrEngine.getIndexRepository().savePolicy(policy);
                                            }
                                            renderActiveSubTab();
                                        }, original.endMinuteOfDay / 60, original.endMinuteOfDay % 60, true);
                                end.setTitle(R.string.nvr_schedule_end);
                                end.show();
                            }, original.startMinuteOfDay / 60, original.startMinuteOfDay % 60, true);
                    start.setTitle(R.string.nvr_schedule_start);
                    start.show();
                }).show();
    }

    private void openSegmentInPlayback(SegmentRecord seg) {
        Intent i = new Intent(activity, PlaybackActivity.class);
        i.putExtra(PlaybackActivity.EXTRA_SEGMENT_ID, seg.segmentId);
        i.putExtra(PlaybackActivity.EXTRA_CAMERA_ID, seg.cameraId);
        i.putExtra(PlaybackActivity.EXTRA_FILE_PATH, seg.filePath);
        i.putExtra(PlaybackActivity.EXTRA_CONTENT_URI, seg.contentUri);
        i.putExtra(PlaybackActivity.EXTRA_DISPLAY_NAME, seg.cameraName);
        activity.startActivity(i);
    }

    private View makeInfoCard(String title, String body) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = ThemeManager.dp(activity, 14);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(ThemeManager.roundedRect(palette.surface, palette.divider,
                ThemeManager.dp(activity, 1), ThemeManager.dp(activity, 14)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ThemeManager.dp(activity, 10);
        card.setLayoutParams(lp);

        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextColor(palette.textPrimary);
        t.setTextSize(15f);
        t.setTypeface(null, Typeface.BOLD);
        card.addView(t);

        TextView b = new TextView(activity);
        b.setText(body);
        b.setTextColor(palette.textSecondary);
        b.setTextSize(13f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = ThemeManager.dp(activity, 6);
        b.setLayoutParams(blp);
        card.addView(b);
        return card;
    }

    private View buildMediaCard(MediaItem item) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        int pad = ThemeManager.dp(activity, 12);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(ThemeManager.rippleRounded(
                palette.surface, palette.divider, ThemeManager.dp(activity, 1), ThemeManager.dp(activity, 14), 0x22438CFF));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = ThemeManager.dp(activity, 10);
        card.setLayoutParams(clp);

        ImageView thumb = new ImageView(activity);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ThemeManager.dp(activity, 76), ThemeManager.dp(activity, 56));
        tlp.rightMargin = ThemeManager.dp(activity, 12);
        thumb.setLayoutParams(tlp);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(ThemeManager.roundedRect(palette.elevated, palette.divider, 1, ThemeManager.dp(activity, 8)));
        thumb.setImageResource(item.isVideo ? R.drawable.ic_cl_recordings : R.drawable.ic_cl_photo);
        thumb.setColorFilter(palette.textSecondary, PorterDuff.Mode.SRC_IN);
        loadRealThumbnailAsync(item, thumb);
        card.addView(thumb);

        LinearLayout info = new LinearLayout(activity);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(activity);
        title.setText(item.cameraSource.isEmpty() ? item.displayName : item.cameraSource);
        title.setTextColor(palette.textPrimary);
        title.setTextSize(14.5f);
        title.setTypeface(null, Typeface.BOLD);
        title.setMaxLines(1);
        info.addView(title);

        String dateStr = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(new Date(item.dateMillis));
        String meta = dateStr + " • " + RecordingsRepository.formatBytes(item.sizeBytes);
        if (item.isVideo && item.durationMillis > 0) {
            meta += " • " + RecordingsRepository.formatDuration(item.durationMillis);
        }
        TextView sub = new TextView(activity);
        sub.setText(meta);
        sub.setTextColor(palette.textSecondary);
        sub.setTextSize(12f);
        info.addView(sub);
        card.addView(info);

        card.setOnClickListener(v -> {
            if (item.isVideo) {
                Intent i = new Intent(activity, PlaybackActivity.class);
                i.putExtra(PlaybackActivity.EXTRA_FILE_PATH, item.filePath);
                i.putExtra(PlaybackActivity.EXTRA_CONTENT_URI, item.contentUri);
                i.putExtra(PlaybackActivity.EXTRA_DISPLAY_NAME, item.displayName);
                activity.startActivity(i);
            } else {
                openExternalPhoto(item);
            }
        });
        card.addView(CamLibreComponents.createIconButton(
                activity, palette, R.drawable.ic_cl_more,
                activity.getString(R.string.card_action_menu), palette.textSecondary,
                v -> showItemActions(item)));
        return card;
    }

    private void loadRealThumbnailAsync(MediaItem item, ImageView target) {
        ioExecutor.execute(() -> {
            Bitmap bmp = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !item.contentUri.isEmpty()) {
                    bmp = activity.getContentResolver().loadThumbnail(Uri.parse(item.contentUri), new Size(240, 180), null);
                } else if (!item.filePath.isEmpty()) {
                    if (item.isVideo) {
                        @SuppressWarnings("deprecation")
                        Bitmap vBmp = ThumbnailUtils.createVideoThumbnail(item.filePath, android.provider.MediaStore.Video.Thumbnails.MINI_KIND);
                        bmp = vBmp;
                    } else {
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inSampleSize = 4;
                        bmp = BitmapFactory.decodeFile(item.filePath, o);
                    }
                }
            } catch (Exception ignored) {}
            if (bmp != null) {
                final Bitmap finalBmp = bmp;
                activity.runOnUiThread(() -> {
                    target.clearColorFilter();
                    target.setImageBitmap(finalBmp);
                });
            }
        });
    }

    private void openExternalPhoto(MediaItem item) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.parse(item.contentUri), item.mimeType);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(activity, e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showItemActions(MediaItem item) {
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        final android.app.Dialog[] dlgHolder = new android.app.Dialog[1];
        content.addView(CamLibreComponents.createSettingsRow(
                activity, palette, activity.getString(R.string.media_action_share), null, null, v -> {
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType(item.mimeType);
                    share.putExtra(Intent.EXTRA_STREAM, Uri.parse(item.contentUri));
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(Intent.createChooser(share, activity.getString(R.string.media_action_share)));
                }));
        content.addView(CamLibreComponents.createSettingsRow(
                activity, palette, activity.getString(R.string.action_delete), null, null, v -> {
                    if (dlgHolder[0] != null) dlgHolder[0].dismiss();
                    CamLibreComponents.showConfirmationDialog(
                            activity,
                            activity.getString(R.string.confirm_delete_media_title),
                            activity.getString(R.string.confirm_delete_media_msg, item.displayName),
                            activity.getString(R.string.action_delete),
                            () -> ioExecutor.execute(() -> {
                                boolean deleted = RecordingsRepository.deleteSafely(activity, item);
                                activity.runOnUiThread(() -> {
                                    Toast.makeText(activity,
                                            deleted ? activity.getString(R.string.media_deleted) : activity.getString(R.string.media_delete_failed),
                                            Toast.LENGTH_SHORT).show();
                                    renderActiveSubTab();
                                });
                            }));
                }));
        dlgHolder[0] = CamLibreComponents.showBottomSheet(activity, palette, item.displayName, content);
    }

    public void shutdown() {
        ioExecutor.shutdownNow();
    }
}
