package com.camlibre.app.nvr;

import com.camlibre.app.media.Mp4IntegrityChecker;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Atomic 11-Step Segment Finalizer (Fase H).
 *
 * Guarantees that:
 * 1. Temp files are NEVER deleted if finalization, integrity validation, publication,
 *    or index persistence fails at ANY step.
 * 2. Success is NEVER reported before ISO-BMFF validation (ftyp + moov + mdat) and
 *    atomic publication succeed.
 * 3. Supports deterministic fault-injection hooks for QA testing failure at every stage.
 */
public final class SegmentFinalizer {

    public enum Stage {
        STOP_INPUT,
        CLOSE_CONTAINER,
        CHECK_EXISTS_AND_SIZE,
        VALIDATE_MP4,
        PUBLISH_FILE,
        UPDATE_INDEX,
        CLEANUP_TEMP
    }

    public interface StageFaultHook {
        void beforeStage(Stage stage) throws IOException;
    }

    public static final class FinalizeResult {
        public final RecordingState finalState;
        public final boolean success;
        public final File publishedFile;
        public final File preservedTempFile;
        public final String integrityStatus;
        public final String message;

        public FinalizeResult(RecordingState finalState, boolean success, File publishedFile,
                              File preservedTempFile, String integrityStatus, String message) {
            this.finalState = finalState;
            this.success = success;
            this.publishedFile = publishedFile;
            this.preservedTempFile = preservedTempFile;
            this.integrityStatus = integrityStatus;
            this.message = message;
        }
    }

    private final RecordingIndexRepository indexRepo;
    private volatile StageFaultHook faultHook;

    public SegmentFinalizer(RecordingIndexRepository indexRepo) {
        this.indexRepo = indexRepo;
    }

    public void setFaultHook(StageFaultHook hook) {
        this.faultHook = hook;
    }

    /**
     * Executes atomic finalization of a recorded temp file into {@code destinationFile},
     * updating {@code record} and persisting to {@code indexRepo}.
     */
    public FinalizeResult finalizeSegment(SegmentRecord record,
                                          File tempFile,
                                          File destinationFile,
                                          Runnable closeMuxerAction) {
        if (record == null || tempFile == null || destinationFile == null) {
            return new FinalizeResult(RecordingState.FAILED, false, null, tempFile,
                    "UNAVAILABLE", "Parámetros de finalización inválidos");
        }
        try {
            // Step 1: Stop new samples
            fireHook(Stage.STOP_INPUT);
            record.state = RecordingState.FINALIZING;
            if (indexRepo != null) indexRepo.upsertSegment(record);

            // Step 2 & 3: Finalize container & release resources
            fireHook(Stage.CLOSE_CONTAINER);
            if (closeMuxerAction != null) {
                closeMuxerAction.run();
            }

            // Step 4: Verify existence and non-empty size
            fireHook(Stage.CHECK_EXISTS_AND_SIZE);
            record.state = RecordingState.VALIDATING;
            if (!tempFile.exists() || tempFile.length() < 32) {
                record.state = RecordingState.FAILED;
                record.integrityStatus = "CORRUPT";
                if (indexRepo != null) indexRepo.upsertSegment(record);
                return new FinalizeResult(RecordingState.FAILED, false, null, tempFile,
                        "CORRUPT", "Archivo temporal vacío o inexistente");
            }

            // Step 5-7: Validate ISO-BMFF MP4 structure (ftyp + moov + mdat)
            fireHook(Stage.VALIDATE_MP4);
            Mp4IntegrityChecker.ValidationResult check = Mp4IntegrityChecker.validateMp4(tempFile);
            if (!check.valid) {
                // Preserve temp file as RECOVERABLE if it contains ftyp/mdat payload
                boolean recoverable = check.hasFtyp && check.hasMdat && check.fileSize > 64;
                record.state = recoverable ? RecordingState.RECOVERABLE : RecordingState.FAILED;
                record.integrityStatus = recoverable ? "RECOVERABLE" : "CORRUPT";
                record.filePath = tempFile.getAbsolutePath();
                record.sizeBytes = check.fileSize;
                if (indexRepo != null) indexRepo.upsertSegment(record);
                return new FinalizeResult(record.state, false, null, tempFile,
                        record.integrityStatus, check.reason + " (archivo temporal preservado)");
            }

            // Step 8: Atomic publication (rename when same filesystem, else copy+verify)
            fireHook(Stage.PUBLISH_FILE);
            File parent = destinationFile.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                throw new IOException("No se pudo crear carpeta destino: " + parent.getAbsolutePath());
            }

            boolean publishedViaRename = false;
            if (tempFile.equals(destinationFile)) {
                publishedViaRename = true;
            } else {
                // Copy into staging .publishing file first so partial files never appear valid
                File staging = new File(parent, destinationFile.getName() + ".publishing");
                copyFile(tempFile, staging);
                Mp4IntegrityChecker.ValidationResult destCheck = Mp4IntegrityChecker.validateMp4(staging);
                if (!destCheck.valid || staging.length() != tempFile.length()) {
                    staging.delete();
                    throw new IOException("Verificación post-copia fallida; temporal preservado");
                }
                if (!staging.renameTo(destinationFile)) {
                    staging.delete();
                    throw new IOException("No se pudo publicar atómicamente el segmento");
                }
            }

            // Step 9 & 10: Update index & confirm availability
            fireHook(Stage.UPDATE_INDEX);
            record.state = RecordingState.COMPLETED;
            record.integrityStatus = "VALID";
            record.filePath = destinationFile.getAbsolutePath();
            record.sizeBytes = destinationFile.length();
            if (record.endMs <= record.startMs) {
                record.endMs = System.currentTimeMillis();
            }
            record.durationMs = Math.max(0L, record.endMs - record.startMs);
            if (indexRepo != null) {
                indexRepo.upsertSegment(record);
            }

            // Step 11: Delete temp ONLY AFTER publication & index commit succeeded
            fireHook(Stage.CLEANUP_TEMP);
            if (!publishedViaRename && !tempFile.equals(destinationFile) && tempFile.exists()) {
                tempFile.delete();
            }

            return new FinalizeResult(RecordingState.COMPLETED, true, destinationFile, null,
                    "VALID", "Segmento finalizado y verificado correctamente");
        } catch (Throwable t) {
            // Preserve temp file unconditionally on ANY failure!
            boolean hasPayload = tempFile.exists() && tempFile.length() > 64;
            record.state = hasPayload ? RecordingState.RECOVERABLE : RecordingState.FAILED;
            record.integrityStatus = hasPayload ? "RECOVERABLE" : "CORRUPT";
            if (tempFile.exists()) {
                record.filePath = tempFile.getAbsolutePath();
                record.sizeBytes = tempFile.length();
            }
            if (indexRepo != null) {
                try { indexRepo.upsertSegment(record); } catch (Exception ignored) {}
            }
            return new FinalizeResult(record.state, false, null,
                    tempFile.exists() ? tempFile : null,
                    record.integrityStatus,
                    "Error en finalización (archivo preservado): " + t.getMessage());
        }
    }

    private void fireHook(Stage stage) throws IOException {
        StageFaultHook hook = this.faultHook;
        if (hook != null) hook.beforeStage(stage);
    }

    static void copyFile(File src, File dst) throws IOException {
        byte[] buf = new byte[64 * 1024];
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.getFD().sync();
        }
    }
}
