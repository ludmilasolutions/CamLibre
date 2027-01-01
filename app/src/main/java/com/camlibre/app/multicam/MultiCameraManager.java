package com.camlibre.app.multicam;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.Surface;

import com.camlibre.app.engine.CameraCapabilities;
import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.CameraSession;
import com.camlibre.app.engine.ConnectionState;
import com.camlibre.app.media.HardwareVideoDecoder;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.multicam.AdaptiveQualityController.StreamQuality;
import com.camlibre.app.multicam.StreamPriorityManager.StreamCandidate;
import com.camlibre.app.resources.DeviceCapabilityProfiler;
import com.camlibre.app.resources.DeviceCapabilityProfiler.DeviceSnapshot;
import com.camlibre.app.resources.ResourceBudgetManager;
import com.camlibre.app.resources.ResourceBudgetManager.ResourceBudget;
import com.camlibre.app.resources.ThermalProtectionManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Multi-Camera Command Center Orchestrator (Fase C, F, G, H, I, L, M).
 *
 * Coordinates:
 * - One logical CameraSession per cameraId (reusing Universal Camera Engine's CameraConnectionManager).
 * - Strict error isolation: one camera error/disconnect never affects other tiles.
 * - Smart Resource Manager budgeting (active stream cap, DecoderPool, ThermalProtectionManager).
 * - Adaptive quality with hysteresis and active-recording protection.
 * - Staggered startup & jittered reconnect via StreamScheduler (zero retry on auth/cert/firmware errors).
 * - Selective single-source audio via MultiCameraAudioManager (all muted by default).
 * - Deterministic resource teardown on backgrounding, Focus Mode handoff, or close.
 */
public final class MultiCameraManager {

    public interface TileListener {
        void onTileStateChanged(String cameraId, MultiCameraTileState state, String detail);
        void onTileBitmapFrame(String cameraId, Bitmap bitmap, int width, int height);
        void onTileStats(String cameraId, int fps, int kbps, String codec, int width, int height, StreamQuality quality);
        void onBudgetOrThermalUpdated(ResourceBudget budget, String notice);
    }

    public static final class TilePlan {
        public final String cameraId;
        public final boolean permittedActive;
        public final StreamQuality quality;
        public final MultiCameraTileState initialState;
        public final String reason;

        public TilePlan(String cameraId, boolean permittedActive, StreamQuality quality,
                        MultiCameraTileState initialState, String reason) {
            this.cameraId = cameraId;
            this.permittedActive = permittedActive;
            this.quality = quality;
            this.initialState = initialState;
            this.reason = reason != null ? reason : "";
        }
    }

    private final CameraConnectionManager connectionManager;
    private final ResourceBudgetManager budgetManager;
    private final ThermalProtectionManager thermalManager;
    private final DecoderPool decoderPool;
    private final SurfaceRegistry surfaceRegistry = new SurfaceRegistry();
    private final AdaptiveQualityController qualityController = new AdaptiveQualityController();
    private final StreamScheduler scheduler = new StreamScheduler();
    private final ConnectionHealthMonitor healthMonitor = new ConnectionHealthMonitor();
    private final MultiCameraAudioManager audioManager;

    private final Map<String, CameraProfile> gridProfiles = new ConcurrentHashMap<>();
    private final Map<String, CameraSession> managedSessions = new ConcurrentHashMap<>();
    private final Map<String, MultiCameraTileState> tileStates = new ConcurrentHashMap<>();
    private final Map<String, StreamQuality> activeQualities = new ConcurrentHashMap<>();
    private final Map<String, Boolean> renderedFlags = new ConcurrentHashMap<>();

    private volatile TileListener listener;
    private volatile String focusedCameraId = null;

    public MultiCameraManager(Context context, CameraConnectionManager connectionManager, DeviceSnapshot snapshot) {
        this.connectionManager = connectionManager;
        DeviceSnapshot snap = snapshot != null ? snapshot : DeviceCapabilityProfiler.profileDevice(context);
        this.budgetManager = new ResourceBudgetManager(snap);
        this.thermalManager = new ThermalProtectionManager(budgetManager);
        ResourceBudget initBudget = budgetManager.computeBudget();
        this.decoderPool = new DecoderPool(initBudget.maxHardwareDecoders);
        this.audioManager = new MultiCameraAudioManager(context);

        this.thermalManager.setListener((level, reason) -> rebalanceActiveStreams(reason));
    }

    public void setListener(TileListener listener) {
        this.listener = listener;
    }

    public ResourceBudgetManager getBudgetManager() { return budgetManager; }
    public ThermalProtectionManager getThermalManager() { return thermalManager; }
    public DecoderPool getDecoderPool() { return decoderPool; }
    public SurfaceRegistry getSurfaceRegistry() { return surfaceRegistry; }
    public AdaptiveQualityController getQualityController() { return qualityController; }
    public StreamScheduler getScheduler() { return scheduler; }
    public ConnectionHealthMonitor getHealthMonitor() { return healthMonitor; }
    public MultiCameraAudioManager getAudioManager() { return audioManager; }

    public MultiCameraTileState getTileState(String cameraId) {
        return tileStates.getOrDefault(cameraId, MultiCameraTileState.PREVIEW);
    }

    public int getActiveStreamCount() {
        int count = 0;
        for (CameraSession s : managedSessions.values()) {
            if (s != null && !s.isClosed()) count++;
        }
        return count;
    }

    /**
     * Pure deterministic planner: ranks visible cameras by 6-tier priority, applies
     * ResourceBudgetManager.maxActiveStreams cap, and assigns real quality (MAIN/SECONDARY).
     * Cameras beyond budget receive RESOURCE_LIMITED (never fake LIVE).
     */
    public synchronized Map<String, TilePlan> computeTilePlans(List<CameraProfile> orderedCameras,
                                                               boolean inMultiGrid, long nowMs) {
        ResourceBudget budget = budgetManager.computeBudget();
        decoderPool.setMaxDecoders(budget.maxHardwareDecoders);

        List<StreamCandidate> candidates = new ArrayList<>();
        for (int i = 0; i < orderedCameras.size(); i++) {
            CameraProfile p = orderedCameras.get(i);
            if (p == null) continue;
            CameraSession existing = managedSessions.get(p.id);
            boolean rec = existing != null && !existing.isClosed() && existing.isRecording();
            boolean focused = p.id.equals(focusedCameraId);
            candidates.add(new StreamCandidate(p, focused, false, rec, true, i));
        }

        List<StreamCandidate> ranked = StreamPriorityManager.rankCandidates(candidates);
        Map<String, TilePlan> plans = new LinkedHashMap<>();
        int activeBudgetRemaining = budget.maxActiveStreams;
        int thermalSev = thermalManager.getCurrentLevel().severity;

        for (StreamCandidate c : ranked) {
            if (activeBudgetRemaining > 0 || c.recording) {
                if (activeBudgetRemaining > 0) activeBudgetRemaining--;
                StreamQuality q = qualityController.decideQuality(
                        c.profile, inMultiGrid, c.focused, c.recording, budget, thermalSev, nowMs);
                plans.put(c.profile.id, new TilePlan(c.profile.id, true, q, MultiCameraTileState.CONNECTING, ""));
            } else {
                String why = !budget.limitReason.isEmpty()
                        ? budget.limitReason
                        : ("Límite activo: " + budget.maxActiveStreams + " cámaras simultáneas");
                plans.put(c.profile.id, new TilePlan(
                        c.profile.id, false, StreamQuality.SECONDARY,
                        MultiCameraTileState.RESOURCE_LIMITED, why));
            }
        }
        return plans;
    }

    /**
     * Starts or updates the monitoring grid for the given visible cameras with staggered scheduling.
     */
    public synchronized Map<String, TilePlan> applyGrid(List<CameraProfile> visibleCameras,
                                                        Map<String, Surface> surfaces) {
        Map<String, CameraProfile> nextById = new LinkedHashMap<>();
        for (CameraProfile p : visibleCameras) {
            if (p != null) nextById.put(p.id, p);
        }

        // Stop sessions for cameras no longer in grid
        List<String> toRemove = new ArrayList<>();
        for (String existingId : gridProfiles.keySet()) {
            if (!nextById.containsKey(existingId)) toRemove.add(existingId);
        }
        for (String id : toRemove) {
            stopCamera(id, MultiCameraTileState.PAUSED, "Retirada de cuadrícula");
            gridProfiles.remove(id);
        }
        gridProfiles.putAll(nextById);

        boolean inMultiGrid = visibleCameras.size() > 1;
        Map<String, TilePlan> plans = computeTilePlans(visibleCameras, inMultiGrid, System.currentTimeMillis());

        int staggerSlot = 0;
        for (CameraProfile profile : visibleCameras) {
            if (profile == null) continue;
            TilePlan plan = plans.get(profile.id);
            if (plan == null) continue;

            if (!plan.permittedActive) {
                stopCamera(profile.id, MultiCameraTileState.RESOURCE_LIMITED, plan.reason);
                continue;
            }

            Surface surface = surfaces != null ? surfaces.get(profile.id) : null;
            boolean isMjpeg = profile.getCameraProtocol() == CameraProtocol.MJPEG;
            if (!isMjpeg && surface == null && !isHeadlessJvmTestSurfaceAllowed(profile)) {
                updateTileState(profile.id, MultiCameraTileState.PREVIEW, "Esperando superficie de video");
                continue;
            }

            CameraSession existing = managedSessions.get(profile.id);
            if (existing != null && !existing.isClosed()) {
                // Already running — adjust quality only if changed and not recording
                StreamQuality prevQ = activeQualities.get(profile.id);
                if (prevQ != plan.quality && !existing.isRecording()) {
                    activeQualities.put(profile.id, plan.quality);
                    existing.selectStream(plan.quality == StreamQuality.MAIN);
                }
                continue;
            }

            final int slot = staggerSlot++;
            updateTileState(profile.id, MultiCameraTileState.CONNECTING, "Iniciando…");
            scheduler.scheduleStaggeredStart(profile.id, slot, () -> startSingleCamera(profile, surface, plan));
        }

        notifyBudgetNotice(budgetManager.computeBudget().limitReason);
        return plans;
    }

    private boolean isHeadlessJvmTestSurfaceAllowed(CameraProfile profile) {
        // Allows headless JVM loopback testing on 127.0.0.1 / ::1 when no Android Surface exists
        String host = profile.getTargetHost();
        return "127.0.0.1".equals(host) || "::1".equals(host) || "localhost".equalsIgnoreCase(host);
    }

    private synchronized void startSingleCamera(CameraProfile profile, Surface surface, TilePlan plan) {
        if (!gridProfiles.containsKey(profile.id)) return;
        CameraSession existing = managedSessions.get(profile.id);
        if (existing != null && !existing.isClosed()) return; // Prevent duplicate connections

        boolean isMjpeg = profile.getCameraProtocol() == CameraProtocol.MJPEG;
        int priority = StreamPriorityManager.computeScore(profile, profile.id.equals(focusedCameraId), false, false, true);

        if (!isMjpeg) {
            DecoderPool.AcquireResult lease = decoderPool.acquire(profile.id, "video/avc", priority, false);
            if (!lease.granted) {
                budgetManager.recordDecoderFailure(lease.reason);
                updateTileState(profile.id, MultiCameraTileState.RESOURCE_LIMITED, lease.reason);
                return;
            }
            if (!lease.evictedCameraId.isEmpty()) {
                stopCamera(lease.evictedCameraId, MultiCameraTileState.RESOURCE_LIMITED, "Prioridad reasignada");
            }
        }

        SurfaceRegistry.Binding binding = surfaceRegistry.bind(profile.id, surface);
        final int gen = binding != null ? binding.generation : 0;
        renderedFlags.put(profile.id, false);
        activeQualities.put(profile.id, plan.quality);
        healthMonitor.markConnectStarted(profile.id, plan.quality.badge, System.currentTimeMillis());

        boolean preferMain = (plan.quality == StreamQuality.MAIN);
        CameraSession session = connectionManager.openSession(profile, surface, preferMain, new CameraSession.Callback() {
            @Override
            public void onStateChanged(ConnectionState state, String detail) {
                if (!surfaceRegistry.isCurrentGeneration(profile.id, gen)) return;
                if (state == ConnectionState.STREAMING && Boolean.TRUE.equals(renderedFlags.get(profile.id))) {
                    updateTileState(profile.id, MultiCameraTileState.LIVE, detail);
                } else if (state == ConnectionState.BUFFERING) {
                    updateTileState(profile.id, MultiCameraTileState.BUFFERING, detail);
                } else if (state == ConnectionState.RECONNECTING) {
                    healthMonitor.markReconnect(profile.id);
                    updateTileState(profile.id, MultiCameraTileState.RECONNECTING, detail);
                } else if (state == ConnectionState.CONNECTING || state == ConnectionState.AUTHENTICATING
                        || state == ConnectionState.NEGOTIATING) {
                    updateTileState(profile.id, MultiCameraTileState.CONNECTING, detail);
                }
            }

            @Override
            public void onCapabilitiesChanged(CameraCapabilities capabilities) {
                // Handled per-camera independently
            }

            @Override
            public void onFirstFrameRendered(String codec, int width, int height) {
                if (!surfaceRegistry.isCurrentGeneration(profile.id, gen)) return;
                renderedFlags.put(profile.id, true);
                decoderPool.recordCreationSuccess(profile.id);
                scheduler.resetAttempts(profile.id);
                healthMonitor.markFirstFrame(profile.id, codec, width, height, System.currentTimeMillis());
                updateTileState(profile.id, MultiCameraTileState.LIVE, width + "x" + height);
            }

            @Override
            public void onStats(int fps, int kbps, String codec, int width, int height) {
                if (!surfaceRegistry.isCurrentGeneration(profile.id, gen)) return;
                StreamQuality q = activeQualities.getOrDefault(profile.id, StreamQuality.MAIN);
                healthMonitor.markStats(profile.id, fps, kbps, codec, width, height, System.currentTimeMillis());
                TileListener l = listener;
                if (l != null) l.onTileStats(profile.id, fps, kbps, codec, width, height, q);
            }

            @Override
            public void onBitmapFrame(Bitmap bitmap, int width, int height) {
                if (!surfaceRegistry.isCurrentGeneration(profile.id, gen)) return;
                if (!Boolean.TRUE.equals(renderedFlags.get(profile.id))) {
                    renderedFlags.put(profile.id, true);
                    scheduler.resetAttempts(profile.id);
                    healthMonitor.markFirstFrame(profile.id, "MJPEG", width, height, System.currentTimeMillis());
                    updateTileState(profile.id, MultiCameraTileState.LIVE, width + "x" + height);
                }
                TileListener l = listener;
                if (l != null) l.onTileBitmapFrame(profile.id, bitmap, width, height);
            }

            @Override
            public void onError(CameraError error) {
                if (!surfaceRegistry.isCurrentGeneration(profile.id, gen)) return;
                renderedFlags.put(profile.id, false);
                healthMonitor.markError(profile.id, error != null ? error.userMessage : "Error");

                // Strictly isolate error to this cameraId only!
                MultiCameraTileState errState;
                if (error != null && error.isAuthFailure()) {
                    errState = MultiCameraTileState.AUTH_ERROR;
                } else if (error != null && (error.code == CameraError.Code.FIRMWARE_UNSUPPORTED
                        || error.code == CameraError.Code.CLOUD_DEPENDENT
                        || error.code == CameraError.Code.STREAM_INCOMPATIBLE)) {
                    errState = MultiCameraTileState.INCOMPATIBLE;
                } else {
                    errState = MultiCameraTileState.OFFLINE;
                }
                updateTileState(profile.id, errState, error != null ? error.userMessage : "");

                // Controlled reconnect ONLY when error policy permits (NEVER on auth/cert/firmware)
                if (StreamScheduler.isAutoRetryAllowed(error)) {
                    long delay = scheduler.scheduleReconnectIfAllowed(profile.id, error, () -> {
                        SurfaceRegistry.Binding b = surfaceRegistry.get(profile.id);
                        stopCamera(profile.id, MultiCameraTileState.RECONNECTING, "Reconectando…");
                        startSingleCamera(profile, b != null ? b.surface : null, plan);
                    });
                    if (delay > 0) {
                        updateTileState(profile.id, MultiCameraTileState.RECONNECTING, "Reintento programado");
                    }
                } else {
                    // Permanent error -> release decoder lease cleanly
                    decoderPool.release(profile.id);
                }
            }

            @Override
            public void onRecordingStateChanged(String state) {
                // Recording status stays isolated per camera
            }
        });

        // Enforce selective audio rule: muted by default unless explicitly selected
        session.setAudioMuted(!audioManager.isAudioActiveFor(profile.id));
        managedSessions.put(profile.id, session);
    }

    public synchronized void stopCamera(String cameraId, MultiCameraTileState targetState, String detail) {
        if (cameraId == null) return;
        scheduler.cancel(cameraId);
        renderedFlags.put(cameraId, false);
        surfaceRegistry.unbind(cameraId, -1);
        decoderPool.release(cameraId);
        CameraSession s = managedSessions.remove(cameraId);
        if (s != null) {
            connectionManager.closeSession(cameraId);
        }
        audioManager.onCameraRemoved(cameraId, managedSessions);
        healthMonitor.markStopped(cameraId, targetState.name());
        updateTileState(cameraId, targetState, detail);
    }

    public synchronized void pauseAllForBackgroundOrFocus() {
        audioManager.muteAll(managedSessions);
        scheduler.cancelAll();
        List<String> ids = new ArrayList<>(managedSessions.keySet());
        for (String id : ids) {
            stopCamera(id, MultiCameraTileState.PAUSED, "Pausada");
        }
        decoderPool.releaseAll();
        surfaceRegistry.clearAll();
    }

    public synchronized void rebalanceActiveStreams(String reason) {
        ResourceBudget budget = budgetManager.computeBudget();
        decoderPool.setMaxDecoders(budget.maxHardwareDecoders);
        List<String> evicted = decoderPool.trimToCapacity();
        for (String id : evicted) {
            stopCamera(id, MultiCameraTileState.RESOURCE_LIMITED,
                    reason != null && !reason.isEmpty() ? reason : "Limitada por recursos");
        }
        notifyBudgetNotice(reason);
    }

    public synchronized String toggleSelectiveAudio(String cameraId) {
        return audioManager.toggleAudioFor(cameraId, managedSessions);
    }

    public synchronized boolean startGridRecording(String cameraId, File outputFile) {
        ResourceBudget budget = budgetManager.computeBudget();
        int activeRecs = 0;
        for (CameraSession s : managedSessions.values()) {
            if (s != null && !s.isClosed() && s.isRecording()) activeRecs++;
        }
        if (activeRecs >= budget.maxActiveRecordings) {
            return false;
        }
        CameraSession s = managedSessions.get(cameraId);
        return s != null && !s.isClosed() && s.startRecording(outputFile);
    }

    public synchronized HardwareVideoDecoder.RecordingResult stopGridRecording(String cameraId) {
        CameraSession s = managedSessions.get(cameraId);
        return (s != null && s.isRecording()) ? s.stopRecording() : null;
    }

    public boolean isRecording(String cameraId) {
        CameraSession s = managedSessions.get(cameraId);
        return s != null && !s.isClosed() && s.isRecording();
    }

    public void setFocusedCameraId(String cameraId) {
        this.focusedCameraId = cameraId;
    }

    public synchronized void shutdown() {
        pauseAllForBackgroundOrFocus();
        thermalManager.unregisterAndroidThermalListener();
        scheduler.shutdown();
        qualityController.clearAll();
        healthMonitor.clearAll();
        gridProfiles.clear();
        tileStates.clear();
        activeQualities.clear();
        renderedFlags.clear();
    }

    private void updateTileState(String cameraId, MultiCameraTileState state, String detail) {
        tileStates.put(cameraId, state);
        TileListener l = listener;
        if (l != null) l.onTileStateChanged(cameraId, state, detail != null ? detail : "");
    }

    private void notifyBudgetNotice(String notice) {
        TileListener l = listener;
        if (l != null) l.onBudgetOrThermalUpdated(budgetManager.computeBudget(), notice != null ? notice : "");
    }
}
