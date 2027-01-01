package com.camlibre.app.nvr;

import android.content.Context;

import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.engine.CameraSession;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.nvr.RecordingIndexRepository.ScheduleRecord;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;
import com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy;
import com.camlibre.app.nvr.RecordingPolicyEngine.ConflictAction;
import com.camlibre.app.nvr.RecordingPolicyEngine.EnvironmentSignals;
import com.camlibre.app.nvr.RecordingPolicyEngine.PolicyDecision;
import com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode;
import com.camlibre.app.storage.RecordingsRepository;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;

/**
 * CamLibre Local NVR Engine 1.1 (Mission 04.1 — Real End-to-End Integration & Reliability).
 *
 * Upgraded guarantees:
 * - Wired directly into CameraConnectionManager (Camera -> Adapter -> CameraSession -> MediaPipeline
 *   -> EncodedFrameTap -> LocalNvrEngine -> SegmentWriter -> MP4 -> SQLite -> Timeline -> Playback).
 * - Supports headless direct-stream recording (surface == null, zero MediaCodec video decoders).
 * - Collision-proof unique filenames embedding cameraId + sessionId + segmentId + millisecond timestamp.
 * - Per-session synchronization lock (`session.writeLock`) + async off-UI finalization so finalizing
 *   Camera A NEVER blocks Camera B.
 * - Active temp file exclusion in startup/manual recovery so active recordings are NEVER touched.
 * - Integrated Intelligent Storage 2.0 auto-enforcement on start and rotation (applies opt-in
 *   retention or stops cleanly with STORAGE_LOW preserving existing recordings).
 * - Live schedule evaluator (`evaluateSchedulesTick`) coordinating continuous/scheduled sessions
 *   and ForegroundRecordingService.
 */
public final class LocalNvrEngine {

    public interface Listener {
        void onSessionStateChanged(String cameraId, RecordingState state, String detail);
        void onSegmentFinalized(String cameraId, SegmentFinalizer.FinalizeResult result);
    }

    public static final class ActiveRecordingSession {
        public final String sessionId;
        public final CameraProfile camera;
        public final RecordingMode mode;
        public final CameraRecordingPolicy policy;
        public final SegmentWriter writer;
        /** Isolated per-session lock so finalizing one camera never blocks another camera. */
        final Object writeLock = new Object();
        public volatile RecordingState state = RecordingState.INITIALIZING;
        public volatile SegmentRecord currentSegment;
        public volatile long sessionStartMs;
        public volatile long totalSessionBytes;
        public volatile int completedSegmentsCount;
        volatile long nextStorageCheckMs;
        public volatile boolean explicitUserStopped = false;
        public volatile boolean ownsHeadlessStream = false;

        ActiveRecordingSession(CameraProfile camera, RecordingMode mode,
                               CameraRecordingPolicy policy, SegmentWriter writer, long nowMs) {
            this.sessionId = "nvr-" + UUID.randomUUID().toString().substring(0, 8);
            this.camera = camera;
            this.mode = mode;
            this.policy = policy;
            this.writer = writer;
            this.sessionStartMs = nowMs;
        }
    }

    private static volatile LocalNvrEngine singleton;
    private static final AtomicLong FILENAME_SEQ = new AtomicLong(0L);

    private final RecordingIndexRepository indexRepo;
    private final RecordingPolicyEngine policyEngine = new RecordingPolicyEngine();
    private final SegmentFinalizer finalizer;
    private final RecordingRecoveryManager recoveryManager;
    private final RetentionPolicyManager retentionManager;
    private final ProtectedRecordingManager protectedManager;
    private final RecordingExportManager exportManager = new RecordingExportManager();
    private final File recordingsRootDir;
    private final File tempDir;
    private final File exportsDir;

    private final Map<String, ActiveRecordingSession> activeSessions = new ConcurrentHashMap<>();
    private final Map<String, Integer> pinnedSegmentRefs = new ConcurrentHashMap<>();
    private final Object retentionGate = new Object();
    public void pinSegment(String segmentId) {
        if (segmentId == null || segmentId.isEmpty()) return;
        synchronized (retentionGate) { pinnedSegmentRefs.merge(segmentId, 1, Integer::sum); }
    }
    public void unpinSegment(String segmentId) {
        if (segmentId == null) return;
        synchronized (retentionGate) {
            pinnedSegmentRefs.computeIfPresent(segmentId, (id, count) -> count <= 1 ? null : count - 1);
        }
    }
    private final ExecutorService diskIoExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "CamLibre-NvrDiskIO");
        t.setDaemon(true);
        return t;
    });

    private volatile Listener listener;
    private volatile int maxConcurrentRecordings = 2;
    private volatile RetentionPolicyManager.RetentionConfig activeRetentionConfig =
            new RetentionPolicyManager.RetentionConfig(RetentionPolicyManager.RetentionMode.NONE, false, 7,
                    StorageBudgetManager.DEFAULT_BUDGET_BYTES);
    private volatile CameraConnectionManager boundConnectionManager;
    private volatile Context applicationContext;

    public void refreshStoragePreferences(Context context) {
        com.camlibre.app.storage.AppPreferences prefs = new com.camlibre.app.storage.AppPreferences(context);
        setRetentionConfig(new RetentionPolicyManager.RetentionConfig(
                prefs.getNvrRetentionMode(), prefs.isNvrRetentionAutoDeleteOptIn(),
                prefs.getNvrRetentionCustomDays(), prefs.getNvrStorageBudgetGb() * StorageBudgetManager.GB));
    }

    public static EnvironmentSignals readEnvironment(Context context) {
        com.camlibre.app.resources.DeviceCapabilityProfiler.DeviceSnapshot d =
                com.camlibre.app.resources.DeviceCapabilityProfiler.profileDevice(context);
        return new EnvironmentSignals(d.charging, d.batteryPercent, d.thermalStatus, d.lowMemory,
                d.unmeteredLocalNetwork, StorageBudgetManager.getRecordingsRootDir(context).getUsableSpace()
                        > StorageBudgetManager.MIN_RESERVED_FREE_BYTES, false);
    }

    public static synchronized LocalNvrEngine getInstance(Context context) {
        if (singleton == null && context != null) {
            Context appCtx = context.getApplicationContext();
            LocalNvrEngine eng = new LocalNvrEngine(
                    new RecordingIndexRepository(appCtx),
                    StorageBudgetManager.getRecordingsRootDir(appCtx),
                    StorageBudgetManager.getTempRecordingsDir(appCtx),
                    StorageBudgetManager.getExportsDir(appCtx));
            eng.applicationContext = appCtx;
            eng.refreshStoragePreferences(appCtx);
            eng.attachToConnectionManager(CameraEngine.getInstance().getConnectionManager());
            singleton = eng;
        }
        return singleton;
    }

    public LocalNvrEngine(RecordingIndexRepository indexRepo,
                          File recordingsRootDir, File tempDir, File exportsDir) {
        this.indexRepo = indexRepo;
        this.recordingsRootDir = recordingsRootDir;
        this.tempDir = tempDir;
        this.exportsDir = exportsDir;
        this.finalizer = new SegmentFinalizer(indexRepo);
        this.recoveryManager = new RecordingRecoveryManager(indexRepo);
        this.retentionManager = new RetentionPolicyManager(indexRepo);
        this.protectedManager = new ProtectedRecordingManager(indexRepo);
    }

    /**
     * Connects this NVR engine directly to CameraConnectionManager so every live or headless
     * CameraSession automatically streams encoded H.264/H.265 frames into active recording sessions.
     */
    public void attachToConnectionManager(CameraConnectionManager connMgr) {
        this.boundConnectionManager = connMgr;
        if (connMgr != null) {
            connMgr.setGlobalEncodedFrameListener((cameraId, annexB, isHevc, ptsUs, wallMs) -> {
                if (isRecording(cameraId)) {
                    feedEncodedVideo(cameraId, annexB, isHevc, ptsUs, wallMs);
                }
            });
        }
    }

    public void setListener(Listener listener) { this.listener = listener; }
    public void setMaxConcurrentRecordings(int max) { this.maxConcurrentRecordings = Math.max(1, Math.min(8, max)); }
    public int getMaxConcurrentRecordings() { return maxConcurrentRecordings; }
    public void setRetentionConfig(RetentionPolicyManager.RetentionConfig cfg) {
        if (cfg != null) this.activeRetentionConfig = cfg;
    }

    public RecordingIndexRepository getIndexRepository() { return indexRepo; }
    public RecordingPolicyEngine getPolicyEngine() { return policyEngine; }
    public SegmentFinalizer getFinalizer() { return finalizer; }
    public RecordingRecoveryManager getRecoveryManager() { return recoveryManager; }
    public RetentionPolicyManager getRetentionManager() { return retentionManager; }
    public ProtectedRecordingManager getProtectedManager() { return protectedManager; }
    public RecordingExportManager getExportManager() { return exportManager; }
    public File getRecordingsRootDir() { return recordingsRootDir; }
    public File getTempDir() { return tempDir; }
    public File getExportsDir() { return exportsDir; }

    public int getActiveRecordingCount() { return activeSessions.size(); }
    public boolean isRecording(String cameraId) { return cameraId != null && activeSessions.containsKey(cameraId); }
    public ActiveRecordingSession getActiveSession(String cameraId) { return cameraId != null ? activeSessions.get(cameraId) : null; }
    public List<ActiveRecordingSession> getAllActiveSessions() { return new ArrayList<>(activeSessions.values()); }

    /**
     * Collision-proof filename generator embedding sanitized camera name, cameraId prefix,
     * sessionId, segmentId, millisecond timestamp, and monotonic counter.
     * Guarantees two cameras with the exact same display name NEVER overwrite each other.
     */
    public static String buildCollisionProofSegmentFilename(String cameraName, String cameraId,
                                                            String sessionId, String segmentId, long nowMs) {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date(nowMs));
        String safeName = (cameraName != null ? cameraName : "Cam")
                .replaceAll("[^a-zA-Z0-9\\s-]", "").trim().replaceAll("\\s+", "_");
        if (safeName.isEmpty()) safeName = "Cam";
        if (safeName.length() > 18) safeName = safeName.substring(0, 18);

        String safeCamId = (cameraId != null ? cameraId : "id").replaceAll("[^a-zA-Z0-9]", "");
        if (safeCamId.length() > 8) safeCamId = safeCamId.substring(0, 8);
        String safeSess = (sessionId != null ? sessionId : "s").replaceAll("[^a-zA-Z0-9]", "");
        if (safeSess.length() > 8) safeSess = safeSess.substring(0, 8);
        String safeSeg = (segmentId != null ? segmentId : "g").replaceAll("[^a-zA-Z0-9]", "");
        if (safeSeg.length() > 8) safeSeg = safeSeg.substring(0, 8);
        long seq = FILENAME_SEQ.incrementAndGet();

        return "CamLibre_" + safeName + "_" + safeCamId + "_" + safeSess + "_" + safeSeg + "_" + ts + "_" + seq + ".mp4";
    }

    /** Returns absolute paths of all temp files currently written by active sessions (excluded from recovery). */
    public Set<String> getActiveTempFilePaths() {
        Set<String> paths = new HashSet<>();
        for (ActiveRecordingSession s : activeSessions.values()) {
            File f = s.writer.getActiveTempFile();
            if (f != null) paths.add(f.getAbsolutePath());
        }
        return paths;
    }

    /**
     * Checks Intelligent Storage 2.0 budget before starting or rotating a segment.
     * Applies opt-in retention if configured; returns false if storage remains full.
     */
    public boolean ensureStorageBudgetAvailable(long nowMs) {
        RetentionPolicyManager.RetentionConfig cfg = this.activeRetentionConfig;
        if (applicationContext != null && recordingsRootDir.getUsableSpace() <= StorageBudgetManager.MIN_RESERVED_FREE_BYTES) return false;
        if (cfg == null || cfg.maxStorageBytes <= 0L) return true;
        long used = StorageBudgetManager.computeDirectoryBytes(recordingsRootDir) + StorageBudgetManager.computeDirectoryBytes(tempDir);
        if (used < cfg.maxStorageBytes) return true;
        RetentionPolicyManager.RetentionResult res = runRetentionEnforcement(cfg, nowMs);
        return !res.shouldPauseNewRecordings;
    }

    /**
     * Starts a direct-stream recording session and optionally opens/reuses a real CameraSession
     * on the bound CameraConnectionManager (headless if no live view is active).
     */
    public PolicyDecision startLiveOrHeadlessRecording(CameraProfile camera,
                                                       boolean manualRequested,
                                                       boolean scheduleActiveNow,
                                                       EnvironmentSignals env,
                                                       SegmentWriter.MuxerSink customSink,
                                                       String sourceAudioCodec,
                                                       long nowMs,
                                                       Context optionalContext) {
        if (boundConnectionManager != null && !boundConnectionManager.isProfileAllowed(camera)) {
            return new PolicyDecision(ConflictAction.DENY_BLOCKED, RecordingMode.DISABLED,
                    RecordingState.TerminationReason.NETWORK_LOST, "Endpoint remoto no autorizado");
        }
        PolicyDecision decision = startRecordingSession(
                camera, manualRequested, scheduleActiveNow, env, customSink, sourceAudioCodec, nowMs);
        if (decision.action == ConflictAction.START_NEW) {
            ActiveRecordingSession s = activeSessions.get(camera.id);
            CameraConnectionManager cm = this.boundConnectionManager;
            if (cm != null && s != null) {
                boolean hadExisting = cm.getActiveSession(camera.id) != null
                        && !cm.getActiveSession(camera.id).isClosed();
                try {
                    CameraSession cs = cm.openOrReuseHeadlessSession(camera, s.policy.preferHdQuality, null);
                    s.ownsHeadlessStream = !hadExisting && cs != null;
                } catch (RuntimeException failure) {
                    stopRecordingSession(camera.id, RecordingState.TerminationReason.NETWORK_LOST, nowMs);
                    return new PolicyDecision(ConflictAction.DENY_BLOCKED, decision.effectiveMode,
                            RecordingState.TerminationReason.NETWORK_LOST, "No se pudo abrir el stream de grabación");
                }
            }
            if (optionalContext != null && !ForegroundRecordingService.startIfAuthorized(optionalContext, activeSessions.size())) {
                stopRecordingSession(camera.id, RecordingState.TerminationReason.APP_BACKGROUND_RESTRICTED, nowMs);
                return new PolicyDecision(ConflictAction.DENY_BLOCKED, decision.effectiveMode,
                        RecordingState.TerminationReason.APP_BACKGROUND_RESTRICTED,
                        "Android no permitió iniciar el servicio de grabación.");
            }
        }
        return decision;
    }

    public synchronized PolicyDecision startRecordingSession(CameraProfile camera,
                                                boolean manualRequested,
                                                boolean scheduleActiveNow,
                                                EnvironmentSignals env,
                                                SegmentWriter.MuxerSink customSink,
                                                String sourceAudioCodec,
                                                long nowMs) {
        if (camera == null || camera.id == null || camera.id.isEmpty()) {
            return new PolicyDecision(ConflictAction.DENY_BLOCKED, RecordingMode.DISABLED,
                    RecordingState.TerminationReason.NONE, "Cámara inválida");
        }
        if (!SegmentWriter.supportsDirectMp4Remux(camera.protocol)) {
            return new PolicyDecision(ConflictAction.DENY_BLOCKED, RecordingMode.DISABLED,
                    RecordingState.TerminationReason.WRITE_ERROR,
                    "MJPEG no admite remux directo a MP4 sin recodificación costosa; usá capturas o RTSP/ONVIF.");
        }
        boolean storageOk = env.hasFreeStorage && ensureStorageBudgetAvailable(nowMs);
        EnvironmentSignals effectiveEnv = new EnvironmentSignals(
                env.charging, env.batteryPercent, env.thermalSeverity, env.lowMemory,
                env.unmeteredWifi, storageOk, env.explicitUserStopped);

        CameraRecordingPolicy policy = indexRepo.getPolicy(camera.id);
        ActiveRecordingSession existing = activeSessions.get(camera.id);
        PolicyDecision decision = policyEngine.evaluate(
                policy, existing != null, existing != null ? existing.mode : null,
                manualRequested, scheduleActiveNow, effectiveEnv);

        if (decision.action == ConflictAction.KEEP_EXISTING_NO_DUPLICATE) {
            return decision;
        }
        if (decision.action != ConflictAction.START_NEW) {
            indexRepo.recordHealthEvent(camera.id, "WARN", decision.explanation);
            return decision;
        }
        if (activeSessions.size() >= maxConcurrentRecordings) {
            String msg = "Límite de grabaciones simultáneas alcanzado (" + maxConcurrentRecordings + ")";
            indexRepo.recordHealthEvent(camera.id, "WARN", msg);
            return new PolicyDecision(ConflictAction.DENY_BLOCKED, policy.mode,
                    RecordingState.TerminationReason.WRITE_ERROR, msg);
        }

        SegmentWriter writer = new SegmentWriter(customSink, policy.segmentDurationMinutes, policy.recordAudio);
        ActiveRecordingSession session = new ActiveRecordingSession(camera, decision.effectiveMode, policy, writer, nowMs);
        synchronized (session.writeLock) {
            openNextSegmentInternal(session, sourceAudioCodec, nowMs);
        }
        activeSessions.put(camera.id, session);
        notifyState(camera.id, session.state, "Esperando keyframe (" + writer.getAudioCapability().labelEs + ")");
        return decision;
    }

    /**
     * Evaluates all saved schedules and continuous policies for {@code cameras} at {@code nowMs}:
     * starts authorized cameras (headless or reusing live stream) and stops ended schedules cleanly.
     */
    public int evaluateSchedulesTick(List<CameraProfile> cameras, EnvironmentSignals env,
                                     long nowMs, TimeZone tz, boolean backgroundRestricted,
                                     SegmentWriter.MuxerSink optionalTestSink, Context optionalContext) {
        if (cameras == null) return 0;
        List<ScheduleRecord> allSchedules = indexRepo.loadAllSchedules();
        int startedCount = 0;

        for (CameraProfile cam : cameras) {
            if (cam == null || cam.id == null) continue;
            boolean anyScheduleActive = false;
            for (ScheduleRecord s : allSchedules) {
                if (!cam.id.equals(s.cameraId)) continue;
                RecordingScheduler.ScheduleEvaluation ev = RecordingScheduler.evaluate(
                        s, nowMs, tz, env.charging, env.batteryPercent, env.unmeteredWifi, backgroundRestricted);
                s.lastStatus = ev.status.labelEs;
                if (ev.shouldRecordNow) {
                    anyScheduleActive = true;
                    s.lastRunMs = nowMs;
                }
                indexRepo.upsertSchedule(s);
            }

            CameraRecordingPolicy pol = indexRepo.getPolicy(cam.id);
            ActiveRecordingSession active = activeSessions.get(cam.id);
            boolean shouldBeAutoRecording = (pol.mode == RecordingMode.CONTINUOUS)
                    || (pol.mode == RecordingMode.SCHEDULED && anyScheduleActive);

            if (shouldBeAutoRecording && active == null) {
                PolicyDecision dec = startLiveOrHeadlessRecording(
                        cam, false, anyScheduleActive, env, optionalTestSink, "", nowMs, optionalContext);
                if (dec.action == ConflictAction.START_NEW) startedCount++;
            } else if (active != null && active.mode != RecordingMode.MANUAL) {
                PolicyDecision continuation = policyEngine.evaluate(pol, true, active.mode, false, anyScheduleActive, env);
                if (!shouldBeAutoRecording || continuation.action == ConflictAction.STOP_FOR_SAFETY
                        || continuation.action == ConflictAction.DENY_BLOCKED) {
                    stopRecordingSession(cam.id, continuation.stopReason == RecordingState.TerminationReason.NONE
                            ? RecordingState.TerminationReason.SCHEDULE_ENDED : continuation.stopReason, nowMs, optionalContext);
                }
            }
        }
        return startedCount;
    }

    /**
     * Feeds an encoded Annex-B H.264/H.265 frame directly into the camera's active NVR writer
     * using isolated per-session locking so finalizing one camera NEVER blocks another camera.
     */
    public boolean feedEncodedVideo(String cameraId, byte[] annexB, boolean hevcHint,
                                    long ptsUs, long nowMs) {
        ActiveRecordingSession session = activeSessions.get(cameraId);
        if (session == null || !session.state.isActiveRecording()) return false;
        synchronized (session.writeLock) {
            if (activeSessions.get(cameraId) != session || !session.state.isActiveRecording()) return false;
            try {
                if (applicationContext != null && (recordingsRootDir.getUsableSpace() <= StorageBudgetManager.MIN_RESERVED_FREE_BYTES
                        || (nowMs >= session.nextStorageCheckMs && !ensureStorageBudgetAvailable(nowMs)))) {
                    stopRecordingSession(cameraId, RecordingState.TerminationReason.STORAGE_LOW, nowMs, applicationContext);
                    return false;
                }
                if (nowMs >= session.nextStorageCheckMs) session.nextStorageCheckMs = nowMs + 5000;
                SegmentWriter.WriteOutcome out = session.writer.writeAccessUnit(annexB, hevcHint, ptsUs, nowMs);
                if (out.rotationNeeded) {
                    rotateSegmentInternal(session, out.rotationReason, nowMs);
                    if (!ensureStorageBudgetAvailable(nowMs)) {
                        stopRecordingSession(cameraId, RecordingState.TerminationReason.STORAGE_LOW, nowMs, applicationContext);
                        return false;
                    }
                    SegmentWriter.WriteOutcome retry = session.writer.writeAccessUnit(annexB, hevcHint, ptsUs, nowMs);
                    if (retry.frameWritten) onFrameWritten(session, annexB.length, nowMs);
                    return retry.frameWritten;
                }
                if (out.frameWritten) {
                    onFrameWritten(session, annexB.length, nowMs);
                }
                return out.frameWritten;
            } catch (IOException e) {
                indexRepo.recordHealthEvent(cameraId, "ERROR", "Error de escritura en segmento: " + e.getMessage());
                stopRecordingSession(cameraId, RecordingState.TerminationReason.WRITE_ERROR, nowMs, applicationContext);
                return false;
            }
        }
    }

    public SegmentFinalizer.FinalizeResult stopRecordingSession(String cameraId,
                                                                RecordingState.TerminationReason reason,
                                                                long nowMs) {
        return stopRecordingSession(cameraId, reason, nowMs, null);
    }

    public SegmentFinalizer.FinalizeResult stopRecordingSession(String cameraId,
                                                                RecordingState.TerminationReason reason,
                                                                long nowMs,
                                                                Context optionalContext) {
        ActiveRecordingSession session = activeSessions.remove(cameraId);
        if (session == null) {
            return new SegmentFinalizer.FinalizeResult(RecordingState.FAILED, false, null, null,
                    "UNAVAILABLE", "No había sesión NVR activa para esta cámara");
        }
        if (reason == RecordingState.TerminationReason.USER_STOPPED) {
            session.explicitUserStopped = true;
            if (session.mode != RecordingMode.MANUAL) {
                CameraRecordingPolicy persisted = indexRepo.getPolicy(cameraId);
                persisted.mode = RecordingMode.MANUAL;
                indexRepo.savePolicy(persisted);
                for (ScheduleRecord schedule : indexRepo.loadAllSchedules()) {
                    if (cameraId.equals(schedule.cameraId) && schedule.enabled) {
                        schedule.enabled = false;
                        indexRepo.upsertSchedule(schedule);
                    }
                }
            }
        }
        SegmentFinalizer.FinalizeResult res;
        synchronized (session.writeLock) {
            res = finalizeCurrentSegmentSync(session, reason, nowMs);
        }
        if (session.ownsHeadlessStream && boundConnectionManager != null) {
            boundConnectionManager.closeSession(cameraId);
        }
        if (optionalContext != null && activeSessions.isEmpty()) {
            ForegroundRecordingService.stopServiceCleanly(optionalContext);
        }
        return res;
    }

    /** Off-UI-thread asynchronous stop & finalization (never blocks main thread). */
    public Future<SegmentFinalizer.FinalizeResult> stopRecordingSessionAsync(String cameraId,
                                                                             RecordingState.TerminationReason reason,
                                                                             long nowMs,
                                                                             Context optionalContext) {
        return diskIoExecutor.submit(() -> stopRecordingSession(cameraId, reason, nowMs, optionalContext));
    }

    public void stopAllSessions(RecordingState.TerminationReason reason, long nowMs) {
        List<String> ids = new ArrayList<>(activeSessions.keySet());
        for (String id : ids) {
            stopRecordingSession(id, reason, nowMs);
        }
    }

    /** Startup / manual recovery excluding all active session temp files. */
    public RecordingRecoveryManager.RecoveryReport runStartupRecovery() {
        return recoveryManager.scanAndRecover(tempDir, recordingsRootDir, getActiveTempFilePaths());
    }

    public RetentionPolicyManager.RetentionResult runRetentionEnforcement(RetentionPolicyManager.RetentionConfig config,
                                                                          long nowMs) {
        synchronized (retentionGate) {
            Set<String> pinned = new HashSet<>(pinnedSegmentRefs.keySet());
            for (ActiveRecordingSession s : activeSessions.values()) {
                if (s.currentSegment != null) pinned.add(s.currentSegment.segmentId);
            }
            long used = StorageBudgetManager.computeDirectoryBytes(recordingsRootDir) + StorageBudgetManager.computeDirectoryBytes(tempDir);
            return retentionManager.enforcePolicy(config, recordingsRootDir, used, nowMs, pinned);
        }
    }

    public Set<String> getActiveSegmentIds() {
        Set<String> ids = new HashSet<>(pinnedSegmentRefs.keySet());
        for (ActiveRecordingSession s : activeSessions.values()) {
            if (s.currentSegment != null) ids.add(s.currentSegment.segmentId);
        }
        return ids;
    }

    public String buildSanitizedNvrDiagnosticSummary() {
        List<SegmentRecord> segs = indexRepo.querySegments(null, 0, 0, false, 500, 0);
        int protectedCount = 0;
        long totalBytes = 0L;
        for (SegmentRecord s : segs) {
            if (s.protectedFlag) protectedCount++;
            totalBytes += Math.max(0L, s.sizeBytes);
        }
        int schedCount = indexRepo.loadAllSchedules().size();
        StorageForecastEngine.Forecast fc = StorageForecastEngine.computeForecast(
                segs, Math.max(1, activeSessions.size()), StorageBudgetManager.DEFAULT_BUDGET_BYTES - totalBytes);
        return "=== CAMLIBRE LOCAL NVR DIAGNOSTICS (SANITIZADO) ===\n"
                + "Sesiones NVR activas: " + activeSessions.size() + " / máx " + maxConcurrentRecordings + "\n"
                + "Segmentos indexados: " + segs.size() + " (protegidos: " + protectedCount + ")\n"
                + "Espacio segmentos NVR: " + RecordingsRepository.formatBytes(totalBytes) + "\n"
                + "Programaciones guardadas: " + schedCount + "\n"
                + "Pronóstico autonomía: " + fc.summaryEs + "\n"
                + "Nota: Cero contraseñas, tokens ni contenido multimedia incluidos.";
    }

    public void shutdown() {
        stopAllSessions(RecordingState.TerminationReason.USER_STOPPED, System.currentTimeMillis());
        diskIoExecutor.shutdownNow();
    }

    private void onFrameWritten(ActiveRecordingSession session, int bytes, long nowMs) {
        session.totalSessionBytes += bytes;
        if (session.state != RecordingState.RECORDING) {
            session.state = RecordingState.RECORDING;
            if (session.currentSegment != null) {
                session.currentSegment.state = RecordingState.RECORDING;
                session.currentSegment.startMs = nowMs;
                session.currentSegment.codec = session.writer.getCodecLabel();
                indexRepo.upsertSegment(session.currentSegment);
            }
            notifyState(session.camera.id, RecordingState.RECORDING, "Grabando (" + session.writer.getCodecLabel() + ")");
        }
        if (session.currentSegment != null) {
            session.currentSegment.endMs = nowMs;
            session.currentSegment.sizeBytes = session.writer.getBytesWritten();
            session.currentSegment.hasAudio = session.writer.isAacTrackActive();
        }
    }

    private void openNextSegmentInternal(ActiveRecordingSession session, String audioCodec, long nowMs) {
        if (!tempDir.exists()) tempDir.mkdirs();
        SegmentRecord rec = new SegmentRecord();
        rec.sessionId = session.sessionId;
        rec.cameraId = session.camera.id;
        rec.cameraName = session.camera.name;
        rec.mode = session.mode;
        rec.state = RecordingState.WAITING_FOR_KEYFRAME;
        rec.startMs = nowMs;
        rec.endMs = nowMs;

        String fileName = buildCollisionProofSegmentFilename(
                session.camera.name, session.camera.id, session.sessionId, rec.segmentId, nowMs);
        File tmpFile = new File(tempDir, fileName + ".tmp");
        rec.filePath = tmpFile.getAbsolutePath();
        rec.integrityStatus = "PENDING";

        session.currentSegment = rec;
        session.state = RecordingState.WAITING_FOR_KEYFRAME;
        session.writer.prepareNewSegment(tmpFile, 1280, 720, audioCodec);
        indexRepo.upsertSegment(rec);
    }

    private void rotateSegmentInternal(ActiveRecordingSession session,
                                       RecordingState.TerminationReason reason,
                                       long nowMs) {
        finalizeCurrentSegmentSync(session, reason, nowMs);
        openNextSegmentInternal(session, "", nowMs);
    }

    private SegmentFinalizer.FinalizeResult finalizeCurrentSegmentSync(ActiveRecordingSession session,
                                                                       RecordingState.TerminationReason reason,
                                                                       long nowMs) {
        SegmentRecord rec = session.currentSegment;
        File tmp = session.writer.getActiveTempFile();
        if (rec == null || tmp == null) {
            session.writer.abortSegment();
            return new SegmentFinalizer.FinalizeResult(RecordingState.FAILED, false, null, tmp,
                    "UNAVAILABLE", "Sin segmento activo");
        }
        rec.endMs = Math.max(rec.startMs, nowMs);
        rec.durationMs = Math.max(0L, rec.endMs - rec.startMs);
        rec.codec = session.writer.getCodecLabel();
        rec.hasAudio = session.writer.isAacTrackActive();
        rec.terminationReason = reason != null ? reason : RecordingState.TerminationReason.USER_STOPPED;
        if (reason == RecordingState.TerminationReason.NETWORK_LOST
                || reason == RecordingState.TerminationReason.RESOLUTION_CHANGED
                || reason == RecordingState.TerminationReason.CODEC_CHANGED) {
            rec.discontinuityNote = reason.labelEs;
        }

        if (!session.writer.isOpened() || session.writer.getVideoFramesWritten() == 0) {
            session.writer.abortSegment();
            rec.state = RecordingState.FAILED;
            rec.integrityStatus = "CORRUPT";
            rec.terminationReason = RecordingState.TerminationReason.NO_KEYFRAME;
            indexRepo.upsertSegment(rec);
            if (tmp.exists() && tmp.length() == 0) tmp.delete();
            notifyState(session.camera.id, RecordingState.FAILED, "Sin keyframe válido recibido");
            return new SegmentFinalizer.FinalizeResult(RecordingState.FAILED, false, null, null,
                    "CORRUPT", "No se recibió un keyframe válido antes de detener la grabación");
        }

        String finalName = tmp.getName().endsWith(".tmp")
                ? tmp.getName().substring(0, tmp.getName().length() - 4)
                : tmp.getName();
        File dstFile = new File(recordingsRootDir, finalName);

        SegmentFinalizer.FinalizeResult result = finalizer.finalizeSegment(rec, tmp, dstFile, () -> {
            try { session.writer.closeSegment(); }
            catch (IOException e) { throw new RuntimeException(e); }
        });
        if (result.success) {
            session.completedSegmentsCount++;
        }
        notifyState(session.camera.id, result.finalState, result.message);
        Listener l = this.listener;
        if (l != null) l.onSegmentFinalized(session.camera.id, result);
        return result;
    }

    private void notifyState(String cameraId, RecordingState state, String detail) {
        Listener l = this.listener;
        if (l != null) l.onSessionStateChanged(cameraId, state, detail);
    }
}
