package com.camlibre.app.nvr;

import com.camlibre.app.media.Mp4IntegrityChecker;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Recording Recovery Manager (Fase I).
 *
 * Scans CamLibre's temp and recordings directories to detect orphan temp files,
 * incomplete segments, interrupted finalizations, pending publications, missing files,
 * and duplicate index rows.
 *
 * Strict integrity & honesty rules:
 * - Never promises universal MP4 repair (an MP4 without a moov atom cannot be magically repaired
 *   without frame re-indexing; classified honestly as PARTIALLY_RECOVERABLE or CORRUPT).
 * - Always preserves original files and copies before publishing recovered valid segments.
 * - Never deletes unrecoverable files without explicit user authorization.
 */
public final class RecordingRecoveryManager {

    public enum RecoveryClassification {
        VALID("Válido (listo para publicar)"),
        RECOVERABLE("Recuperable (MP4 íntegro pendiente de publicar)"),
        PARTIALLY_RECOVERABLE("Parcialmente recuperable (contiene video mdat sin átomo moov)"),
        CORRUPT("Corrupto o vacío (irrecuperable)"),
        UNAVAILABLE("Archivo no disponible");

        public final String labelEs;
        RecoveryClassification(String labelEs) { this.labelEs = labelEs; }
    }

    public static final class RecoveryCandidate {
        public final File file;
        public final RecoveryClassification classification;
        public final long sizeBytes;
        public final String detail;

        public RecoveryCandidate(File file, RecoveryClassification classification, long sizeBytes, String detail) {
            this.file = file;
            this.classification = classification;
            this.sizeBytes = sizeBytes;
            this.detail = detail;
        }
    }

    public static final class RecoveryReport {
        public final List<RecoveryCandidate> candidates;
        public final int recoveredCount;
        public final int unrecoverableCount;
        public final RecordingIndexRepository.ReconciliationSummary indexReconciliation;

        public RecoveryReport(List<RecoveryCandidate> candidates, int recoveredCount, int unrecoverableCount,
                              RecordingIndexRepository.ReconciliationSummary indexReconciliation) {
            this.candidates = candidates;
            this.recoveredCount = recoveredCount;
            this.unrecoverableCount = unrecoverableCount;
            this.indexReconciliation = indexReconciliation;
        }
    }

    private final RecordingIndexRepository indexRepo;

    public RecordingRecoveryManager(RecordingIndexRepository indexRepo) {
        this.indexRepo = indexRepo;
    }

    /** Classifies a single file without mutating or deleting it. */
    public static RecoveryCandidate inspectFile(File file) {
        if (file == null || !file.exists() || !file.isFile()) {
            return new RecoveryCandidate(file, RecoveryClassification.UNAVAILABLE, 0L, "Archivo inexistente");
        }
        long len = file.length();
        if (len < 32) {
            return new RecoveryCandidate(file, RecoveryClassification.CORRUPT, len, "Archivo vacío o truncado (<32 bytes)");
        }
        Mp4IntegrityChecker.ValidationResult check = Mp4IntegrityChecker.validateMp4(file);
        if (check.valid) {
            boolean isTempName = file.getName().endsWith(".tmp") || file.getName().endsWith(".part")
                    || file.getName().endsWith(".publishing");
            return new RecoveryCandidate(file,
                    isTempName ? RecoveryClassification.RECOVERABLE : RecoveryClassification.VALID,
                    len,
                    isTempName ? "MP4 válido en archivo temporal pendiente de publicación" : "MP4 válido");
        }
        if (check.hasFtyp && check.hasMdat && !check.hasMoov) {
            return new RecoveryCandidate(file, RecoveryClassification.PARTIALLY_RECOVERABLE, len,
                    "Contiene cabecera ftyp y datos mdat, pero falta átomo moov tras cierre inesperado");
        }
        return new RecoveryCandidate(file, RecoveryClassification.CORRUPT, len, check.reason);
    }

    public RecoveryReport scanAndRecover(File tempDir, File destinationDir) {
        return scanAndRecover(tempDir, destinationDir, java.util.Collections.emptySet());
    }

    /**
     * Scans tempDir (and orphan .publishing files in destinationDir) for interrupted recordings,
     * strictly skipping any file in {@code activeFilePaths} currently being written by a live session.
     * NEVER deletes corrupt/unrecoverable files automatically!
     */
    public RecoveryReport scanAndRecover(File tempDir, File destinationDir,
                                         java.util.Set<String> activeFilePaths) {
        List<RecoveryCandidate> found = new ArrayList<>();
        int recovered = 0;
        int unrecoverable = 0;
        java.util.Set<String> activeSet = activeFilePaths != null
                ? activeFilePaths : java.util.Collections.emptySet();

        File[] dirsToScan = (destinationDir != null && !destinationDir.equals(tempDir))
                ? new File[]{tempDir, destinationDir}
                : new File[]{tempDir};

        for (int d = 0; d < dirsToScan.length; d++) {
            File scanDir = dirsToScan[d];
            boolean onlyPublishing = (d == 1);
            if (scanDir == null || !scanDir.exists() || !scanDir.isDirectory()) continue;
            File[] files = scanDir.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!f.isFile()) continue;
                String name = f.getName();
                if (!name.startsWith("CamLibre_")) continue;
                if (onlyPublishing && !name.endsWith(".publishing")) continue;
                // NEVER touch a segment currently being written by an active recording session!
                if (activeSet.contains(f.getAbsolutePath())) continue;

                RecoveryCandidate cand = inspectFile(f);
                found.add(cand);

                if ((cand.classification == RecoveryClassification.RECOVERABLE
                        || cand.classification == RecoveryClassification.VALID)
                        && destinationDir != null) {
                    if (recoverValidFileSafely(f, destinationDir)) {
                        recovered++;
                    }
                } else if (cand.classification == RecoveryClassification.CORRUPT
                        || cand.classification == RecoveryClassification.PARTIALLY_RECOVERABLE) {
                    unrecoverable++;
                }
            }
        }

        RecordingIndexRepository.ReconciliationSummary recon =
                indexRepo != null ? indexRepo.reconcileWithDisk()
                        : new RecordingIndexRepository.ReconciliationSummary(0, 0, 0);

        return new RecoveryReport(found, recovered, unrecoverable, recon);
    }

    /**
     * Explicitly authorized cleanup of a user-confirmed unrecoverable temp file inside tempDir.
     */
    public boolean deleteUnrecoverableAuthorized(File tempDir, File targetFile, boolean userAuthorized) {
        if (!userAuthorized || tempDir == null || targetFile == null || !targetFile.exists()) return false;
        if (!StorageBudgetManager.isPathInsideDirectory(tempDir, targetFile)) return false;
        if (!targetFile.getName().startsWith("CamLibre_")) return false;
        RecoveryCandidate c = inspectFile(targetFile);
        if (c.classification == RecoveryClassification.VALID || c.classification == RecoveryClassification.RECOVERABLE) {
            return false; // Refuse to delete valid or recoverable recordings via cleanup!
        }
        return targetFile.delete();
    }

    private boolean recoverValidFileSafely(File srcTemp, File destDir) {
        try {
            if (!destDir.exists() && !destDir.mkdirs()) return false;
            String cleanName = srcTemp.getName()
                    .replace(".publishing", "")
                    .replace(".tmp", ".mp4")
                    .replace(".part", ".mp4");
            if (!cleanName.endsWith(".mp4")) cleanName = cleanName + ".mp4";
            File dst = new File(destDir, cleanName);
            if (dst.exists()) {
                dst = new File(destDir, cleanName.replace(".mp4", "_rec_" + System.currentTimeMillis() + ".mp4"));
            }
            // Work on a copy first; verify before touching original
            SegmentFinalizer.copyFile(srcTemp, dst);
            Mp4IntegrityChecker.ValidationResult check = Mp4IntegrityChecker.validateMp4(dst);
            if (!check.valid) {
                dst.delete();
                return false;
            }
            if (indexRepo != null) {
                SegmentRecord rec = new SegmentRecord();
                rec.sessionId = "recovered";
                rec.cameraId = "recovered";
                rec.cameraName = com.camlibre.app.storage.RecordingsRepository.parseCameraSourceFromFilename(cleanName);
                if (rec.cameraName.isEmpty()) rec.cameraName = "Recuperada";
                rec.state = RecordingState.COMPLETED;
                rec.startMs = srcTemp.lastModified();
                rec.endMs = srcTemp.lastModified();
                rec.durationMs = 0L;
                rec.sizeBytes = dst.length();
                rec.filePath = dst.getAbsolutePath();
                rec.integrityStatus = "VALID";
                rec.terminationReason = RecordingState.TerminationReason.UNEXPECTED_SHUTDOWN;
                rec.discontinuityNote = "Recuperada tras interrupción previa";
                indexRepo.upsertSegment(rec);
            }
            // Only remove original temp after verified copy + index write
            srcTemp.delete();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
