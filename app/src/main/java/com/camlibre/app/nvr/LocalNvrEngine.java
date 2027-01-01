package com.camlibre.app.nvr;

import android.content.Context;

import com.camlibre.app.model.CameraProfile;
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
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * CamLibre Local NVR Engine 1.0 (Fase C–U).
 *
 * Central local-first NVR coordinator integrated with Universal Camera Engine & Smart Resource Manager:
 * - Direct-stream encoded H.264/H.265 remux recording WITHOUT requiring video rendering or a MediaCodec decoder.
 * - Strict per-camera session isolation (zero duplicate recording streams for the same camera).
 * - Automatic keyframe-aligned segmented rotation (default 5 min) and atomic 11-step finalization.
 * - Non-blocking disk finalization worker pool (never blocks UI main thread).
 * - Safe recovery, retention enforcement, protected recordings, bookmarks, and sanitized diagnostics.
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
        public volatile RecordingState state = RecordingState.INITIALIZING;
        public volatile SegmentRecord currentSegment;
        public volatile long sessionStartMs;
        public volatile long totalSessionBytes;
        public volatile int completedSegmentsCount;
        public volatile boolean explicitUserStopped = false;

        ActiveRecordingSession(CameraProfile camera, RecordingMode mode,
                               CameraRecordingPolicy policy, SegmentWriter writer, long nowMs) {
            this.sessionId = "nvr-" + UUID.randomUUID().toString().substring(0, 10);
            this.camera = camera;
            this.mode = mode;
            this.policy = policy;
            this.writer = writer;
            this.sessionStartMs = nowMs;
        }
    }

    private static volatile LocalNvrEngine singleton;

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
    private final Set<String> exportingSegmentIds = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final ExecutorService diskIoExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "CamLibre-NvrDiskIO");
        t.setDaemon(true);
        return t;
    });

    private volatile Listener listener;
    private volatile int maxConcurrentRecordings = 2;

    public static synchronized LocalNvrEngine getInstance(Context context) {
        if (singleton == null && context != null) {
            Context appCtx = context.getApplicationContext();
            singleton = new LocalNvrEngine(
                    new RecordingIndexRepository(appCtx),
                    StorageBudgetManager.getRecordingsRootDir(appCtx),
                    StorageBudgetManager.getTempRecordingsDir(appCtx),
                    StorageBudgetManager.getExportsDir(appCtx));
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

    public void setListener(Listener listener) { this.listener = listener; }
    public void setMaxConcurrentRecordings(int max) { this.maxConcurrentRecordings = Math.max(1, Math.min(8, max)); }
    public int getMaxConcurrentRecordings() { return maxConcurrentRecordings; }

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

    public List<ActiveRecordingSession> getAllActiveSessions() {
        return new ArrayList<>(activeSessions.values());
    }

    /**
     * Starts a direct-stream recording session for a camera after policy, codec,
     * and concurrency budget verification. Does NOT consume a MediaCodec video decoder.
     */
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

        CameraRecordingPolicy policy = indexRepo.getPolicy(camera.id);
        ActiveRecordingSession existing = activeSessions.get(camera.id);
        PolicyDecision decision = policyEngine.evaluate(
                policy, existing != null, existing != null ? existing.mode : null,
                manualRequested, scheduleActiveNow, env);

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
        openNextSegmentInternal(session, sourceAudioCodec, nowMs);
        activeSessions.put(camera.id, session);
        notifyState(camera.id, session.state, "Esperando keyframe (" + writer.getAudioCapability().labelEs + ")");
        return decision;
    }

    /**
     * Feeds an encoded Annex-B H.264/H.265 frame directly into the camera's active NVR writer
     * (NO Surface or video decoder needed). Automatically rotates segments on keyframe boundaries,
     * resolution changes, or codec switches.
     */
    public synchronized boolean feedEncodedVideo(String cameraId, byte[] annexB, boolean hevcHint,
                                                 long ptsUs, long nowMs) {
        ActiveRecordingSession session = activeSessions.get(cameraId);
        if (session == null || !session.state.isActiveRecording()) return false;
        try {
            SegmentWriter.WriteOutcome out = session.writer.writeAccessUnit(annexB, hevcHint, ptsUs, nowMs);
            if (out.rotationNeeded) {
                // Finalize current segment atomically and open next segment with this same keyframe!
                rotateSegmentInternal(session, out.rotationReason, nowMs);
                SegmentWriter.WriteOutcome retry = session.writer.writeAccessUnit(annexB, hevcHint, ptsUs, nowMs);
                if (retry.frameWritten) {
                    onFrameWritten(session, annexB.length, nowMs);
                }
                return retry.frameWritten;
            }
            if (out.frameWritten) {
                onFrameWritten(session, annexB.length, nowMs);
            }
            return out.frameWritten;
        } catch (IOException e) {
            indexRepo.recordHealthEvent(cameraId, "ERROR", "Error de escritura en segmento: " + e.getMessage());
            stopRecordingSession(cameraId, RecordingState.TerminationReason.WRITE_ERROR, nowMs);
            return false;
        }
    }

    /**
     * Stops an active recording session and executes atomic 11-step finalization on the current segment.
     */
    public synchronized SegmentFinalizer.FinalizeResult stopRecordingSession(String cameraId,
                                                                             RecordingState.TerminationReason reason,
                                                                             long nowMs) {
        ActiveRecordingSession session = activeSessions.remove(cameraId);
        if (session == null) {
            return new SegmentFinalizer.FinalizeResult(RecordingState.FAILED, false, null, null,
                    "UNAVAILABLE", "No había sesión NVR activa para esta cámara");
        }
        if (reason == RecordingState.TerminationReason.USER_STOPPED) {
            session.explicitUserStopped = true;
        }
        return finalizeCurrentSegmentSync(session, reason, nowMs);
    }

    public synchronized void stopAllSessions(RecordingState.TerminationReason reason, long nowMs) {
        List<String> ids = new ArrayList<>(activeSessions.keySet());
        for (String id : ids) {
            stopRecordingSession(id, reason, nowMs);
        }
    }

    public RecordingRecoveryManager.RecoveryReport runStartupRecovery() {
        return recoveryManager.scanAndRecover(tempDir, recordingsRootDir);
    }

    public RetentionPolicyManager.RetentionResult runRetentionEnforcement(RetentionPolicyManager.RetentionConfig config,
                                                                          long nowMs) {
        Set<String> pinned = new HashSet<>(exportingSegmentIds);
        for (ActiveRecordingSession s : activeSessions.values()) {
            if (s.currentSegment != null) pinned.add(s.currentSegment.segmentId);
        }
        long used = StorageBudgetManager.computeDirectoryBytes(recordingsRootDir);
        return retentionManager.enforcePolicy(config, recordingsRootDir, used, nowMs, pinned);
    }

    public Set<String> getActiveSegmentIds() {
        Set<String> ids = new HashSet<>(exportingSegmentIds);
        for (ActiveRecordingSession s : activeSessions.values()) {
            if (s.currentSegment != null) ids.add(s.currentSegment.segmentId);
        }
        return ids;
    }

    /**
     * Builds a sanitized local NVR diagnostics block for Hardware Validation Kit 3.0
     * (strictly excludes passwords, tokens, and private recording media).
     */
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
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(nowMs));
        String fileName = RecordingsRepository.buildSafeCaptureFilename(session.camera.name, ts, "mp4");
        File tmpFile = new File(tempDir, fileName + ".tmp");

        SegmentRecord rec = new SegmentRecord();
        rec.sessionId = session.sessionId;
        rec.cameraId = session.camera.id;
        rec.cameraName = session.camera.name;
        rec.mode = session.mode;
        rec.state = RecordingState.WAITING_FOR_KEYFRAME;
        rec.startMs = nowMs;
        rec.endMs = nowMs;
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
