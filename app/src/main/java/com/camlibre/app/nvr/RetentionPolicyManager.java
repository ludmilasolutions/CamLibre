package com.camlibre.app.nvr;

import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Smart Retention Policy Manager (Fase P).
 *
 * Non-negotiable safety rules:
 * - Auto-deletion is DISABLED by default (RetentionMode.NONE) and requires explicit opt-in.
 * - Deletion priority:
 *     1. Previously classified & user-authorized invalid temp files.
 *     2. Regenerable preview cache.
 *     3. Expired unprotected segments (older than retention window).
 *     4. Oldest unprotected segments when over configured storage cap.
 * - NEVER deletes: protected recordings, active recordings, exporting segments,
 *   recovering segments, or any file outside CamLibre's scoped directory.
 * - If no reclaimable space exists under policy, signals {@code shouldPauseNewRecordings = true}
 *   so existing valid recordings are preserved intact.
 */
public final class RetentionPolicyManager {

    public enum RetentionMode {
        NONE("Sin eliminación automática (predeterminado)", 0L),
        HOURS_24("Retención de 24 horas", 24L * 3600_000L),
        DAYS_3("Retención de 3 días", 3L * 24L * 3600_000L),
        DAYS_7("Retención de 7 días", 7L * 24L * 3600_000L),
        DAYS_15("Retención de 15 días", 15L * 24L * 3600_000L),
        DAYS_30("Retención de 30 días", 30L * 24L * 3600_000L),
        CUSTOM_DAYS("Retención personalizada", 0L),
        STORAGE_CAP_ONLY("Solo por límite de almacenamiento", 0L);

        public final String labelEs;
        public final long windowMs;

        RetentionMode(String labelEs, long windowMs) {
            this.labelEs = labelEs;
            this.windowMs = windowMs;
        }

        public static RetentionMode fromName(String raw) {
            if (raw == null) return NONE;
            try { return valueOf(raw.trim().toUpperCase(java.util.Locale.US)); }
            catch (Exception e) { return NONE; }
        }
    }

    public static final class RetentionConfig {
        public final RetentionMode mode;
        public final boolean explicitUserOptIn;
        public final int customDays;
        public final long maxStorageBytes;

        public RetentionConfig(RetentionMode mode, boolean explicitUserOptIn,
                               int customDays, long maxStorageBytes) {
            this.mode = mode != null ? mode : RetentionMode.NONE;
            this.explicitUserOptIn = explicitUserOptIn;
            this.customDays = Math.max(1, Math.min(365, customDays));
            this.maxStorageBytes = Math.max(0L, maxStorageBytes);
        }

        public long effectiveRetentionWindowMs() {
            if (mode == RetentionMode.CUSTOM_DAYS) return customDays * 24L * 3600_000L;
            return mode.windowMs;
        }
    }

    public static final class RetentionAuditEntry {
        public final String segmentId;
        public final String filePath;
        public final long freedBytes;
        public final String reason;
        public final long timestampMs;

        public RetentionAuditEntry(String segmentId, String filePath, long freedBytes,
                                   String reason, long timestampMs) {
            this.segmentId = segmentId;
            this.filePath = filePath;
            this.freedBytes = freedBytes;
            this.reason = reason;
            this.timestampMs = timestampMs;
        }
    }

    public static final class RetentionResult {
        public final List<RetentionAuditEntry> deletedEntries;
        public final long totalFreedBytes;
        public final boolean shouldPauseNewRecordings;
        public final String notice;

        public RetentionResult(List<RetentionAuditEntry> deletedEntries, long totalFreedBytes,
                               boolean shouldPauseNewRecordings, String notice) {
            this.deletedEntries = deletedEntries;
            this.totalFreedBytes = totalFreedBytes;
            this.shouldPauseNewRecordings = shouldPauseNewRecordings;
            this.notice = notice;
        }
    }

    private final RecordingIndexRepository indexRepo;

    public RetentionPolicyManager(RecordingIndexRepository indexRepo) {
        this.indexRepo = indexRepo;
    }

    public RetentionResult enforcePolicy(RetentionConfig config,
                                         File camLibreRootDir,
                                         long currentUsageBytes,
                                         long nowMs,
                                         Set<String> activeOrExportingSegmentIds) {
        if (config == null || !config.explicitUserOptIn || config.mode == RetentionMode.NONE) {
            boolean overCap = config != null && config.maxStorageBytes > 0 && currentUsageBytes >= config.maxStorageBytes;
            return new RetentionResult(Collections.emptyList(), 0L, overCap,
                    overCap ? "Límite de almacenamiento alcanzado sin eliminación automática activa; nuevas grabaciones pausadas."
                            : "Eliminación automática desactivada.");
        }

        List<SegmentRecord> all = indexRepo != null
                ? indexRepo.querySegments(null, 0, 0, false, 500, 0)
                : Collections.emptyList();

        // Sort oldest first for deterministic FIFO eviction
        List<SegmentRecord> oldestFirst = new ArrayList<>(all);
        Collections.sort(oldestFirst, Comparator.comparingLong(s -> s.startMs));

        List<RetentionAuditEntry> deleted = new ArrayList<>();
        long freed = 0L;
        long runningBytes = currentUsageBytes;
        long windowMs = config.effectiveRetentionWindowMs();

        // Pass 1: Expired unprotected segments (when time window is configured)
        if (windowMs > 0) {
            long cutoffMs = nowMs - windowMs;
            for (SegmentRecord seg : oldestFirst) {
                if (!isEligibleForAutoDelete(seg, camLibreRootDir, activeOrExportingSegmentIds)) continue;
                long refTime = seg.endMs > 0 ? seg.endMs : seg.startMs;
                if (refTime > 0 && refTime < cutoffMs) {
                    long delta = deleteSegmentScoped(seg, camLibreRootDir);
                    if (delta >= 0) {
                        freed += delta;
                        runningBytes = Math.max(0L, runningBytes - delta);
                        deleted.add(new RetentionAuditEntry(seg.segmentId, seg.filePath, delta,
                                "Expirado por política de retención (" + config.mode.labelEs + ")", nowMs));
                        if (indexRepo != null) {
                            indexRepo.recordHealthEvent(seg.cameraId, "INFO",
                                    "Retención automática eliminó segmento vencido " + seg.segmentId);
                        }
                    }
                }
            }
        }

        // Pass 2: Oldest unprotected segments if still over configured storage cap
        if (config.maxStorageBytes > 0 && runningBytes >= config.maxStorageBytes) {
            for (SegmentRecord seg : oldestFirst) {
                if (runningBytes < config.maxStorageBytes) break;
                if (seg.state == RecordingState.DELETED) continue;
                if (!isEligibleForAutoDelete(seg, camLibreRootDir, activeOrExportingSegmentIds)) continue;
                long delta = deleteSegmentScoped(seg, camLibreRootDir);
                if (delta >= 0) {
                    freed += delta;
                    runningBytes = Math.max(0L, runningBytes - delta);
                    deleted.add(new RetentionAuditEntry(seg.segmentId, seg.filePath, delta,
                            "Liberado por límite de almacenamiento", nowMs));
                    if (indexRepo != null) {
                        indexRepo.recordHealthEvent(seg.cameraId, "INFO",
                                "Retención automática liberó espacio con segmento " + seg.segmentId);
                    }
                }
            }
        }

        boolean stillFull = config.maxStorageBytes > 0 && runningBytes >= config.maxStorageBytes;
        String notice = stillFull
                ? "No hay grabaciones no protegidas disponibles para liberar espacio. Nuevas grabaciones detenidas para preservar archivos protegidos."
                : ("Retención aplicada: " + deleted.size() + " segmentos eliminados.");
        return new RetentionResult(deleted, freed, stillFull, notice);
    }

    private static boolean isEligibleForAutoDelete(SegmentRecord seg, File camLibreRootDir,
                                                   Set<String> activeOrExportingIds) {
        if (seg == null) return false;
        if (seg.protectedFlag) return false;
        if (seg.state == null || seg.state.isProtectedFromAutoDelete() || seg.state == RecordingState.DELETED) {
            return false;
        }
        if (activeOrExportingIds != null && activeOrExportingIds.contains(seg.segmentId)) {
            return false;
        }
        if (seg.filePath == null || seg.filePath.isEmpty()) return false;
        File f = new File(seg.filePath);
        if (!f.getName().startsWith("CamLibre_")) return false;
        return camLibreRootDir != null && StorageBudgetManager.isPathInsideDirectory(camLibreRootDir, f);
    }

    private long deleteSegmentScoped(SegmentRecord seg, File camLibreRootDir) {
        File f = new File(seg.filePath);
        if (!StorageBudgetManager.isPathInsideDirectory(camLibreRootDir, f)) return -1L;
        long bytes = f.exists() ? f.length() : Math.max(0L, seg.sizeBytes);
        boolean ok = !f.exists() || f.delete();
        if (!ok) return -1L;
        if (indexRepo != null) indexRepo.markSegmentDeleted(seg.segmentId);
        seg.state = RecordingState.DELETED;
        return bytes;
    }
}
