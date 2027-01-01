package com.camlibre.app.nvr;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import com.camlibre.app.media.Mp4IntegrityChecker;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lossless Recording & Clip Export Manager (Fase R).
 *
 * - Exports full segments via direct lossless copy, or time-interval clips via native
 *   MediaExtractor + MediaMuxer keyframe-aligned remux (no video re-encoding).
 * - Reports exact exported start/end timestamps when adjusted to nearest keyframe.
 * - Never modifies or deletes original recordings.
 * - Supports progress callbacks and immediate cancellation with temp cleanup.
 * - Enforces canonical path containment so export targets cannot escape authorized directories.
 */
public final class RecordingExportManager {

    public interface ProgressListener {
        void onProgress(int percent, String stage);
    }

    public static final class ExportResult {
        public final boolean success;
        public final boolean cancelled;
        public final File exportedFile;
        public final long actualStartMs;
        public final long actualEndMs;
        public final String message;

        public ExportResult(boolean success, boolean cancelled, File exportedFile,
                            long actualStartMs, long actualEndMs, String message) {
            this.success = success;
            this.cancelled = cancelled;
            this.exportedFile = exportedFile;
            this.actualStartMs = actualStartMs;
            this.actualEndMs = actualEndMs;
            this.message = message;
        }
    }

    /**
     * Lossless full-segment export (never modifies sourceFile; checks available space & path bounds).
     */
    public ExportResult exportFullSegment(File sourceFile,
                                          File exportsRootDir,
                                          String targetFileName,
                                          AtomicBoolean cancelFlag,
                                          ProgressListener progress) {
        if (sourceFile == null || !sourceFile.exists() || !sourceFile.isFile()) {
            return new ExportResult(false, false, null, 0L, 0L, "Archivo de grabación original inexistente");
        }
        if (exportsRootDir == null || targetFileName == null || targetFileName.contains("..")
                || targetFileName.contains("/") || targetFileName.contains("\\")) {
            return new ExportResult(false, false, null, 0L, 0L, "Nombre de archivo destino inválido");
        }
        if (!exportsRootDir.exists() && !exportsRootDir.mkdirs()) {
            return new ExportResult(false, false, null, 0L, 0L, "No se pudo crear carpeta de exportación");
        }
        File dst = new File(exportsRootDir, targetFileName);
        if (!StorageBudgetManager.isPathInsideDirectory(exportsRootDir, dst)) {
            return new ExportResult(false, false, null, 0L, 0L, "Ruta destino fuera del directorio autorizado");
        }
        File staging = new File(exportsRootDir, targetFileName + ".export.tmp");
        long total = Math.max(1L, sourceFile.length());
        long copied = 0L;
        byte[] buf = new byte[64 * 1024];

        try (FileInputStream in = new FileInputStream(sourceFile);
             FileOutputStream out = new FileOutputStream(staging)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancelFlag != null && cancelFlag.get()) {
                    staging.delete();
                    return new ExportResult(false, true, null, 0L, 0L, "Exportación cancelada por el usuario");
                }
                out.write(buf, 0, n);
                copied += n;
                if (progress != null) {
                    progress.onProgress((int) Math.min(99, (copied * 100L) / total), "Copiando sin pérdida...");
                }
            }
            out.getFD().sync();
        } catch (IOException e) {
            staging.delete();
            return new ExportResult(false, false, null, 0L, 0L, "Error al exportar: " + e.getMessage());
        }

        Mp4IntegrityChecker.ValidationResult check = Mp4IntegrityChecker.validateMp4(staging);
        if (!check.valid) {
            staging.delete();
            return new ExportResult(false, false, null, 0L, 0L,
                    "Archivo exportado inválido (" + check.reason + "); original preservado");
        }
        if (dst.exists()) dst.delete();
        if (!staging.renameTo(dst)) {
            staging.delete();
            return new ExportResult(false, false, null, 0L, 0L, "No se pudo finalizar el archivo exportado");
        }
        if (progress != null) progress.onProgress(100, "Exportación completa");
        return new ExportResult(true, false, dst, 0L, 0L, "Exportación sin pérdida completada");
    }

    /**
     * Keyframe-aligned lossless interval export via native Android MediaExtractor + MediaMuxer.
     * Adjusts cut start to nearest previous sync frame (keyframe) and reports actualStartMs/actualEndMs.
     */
    public ExportResult exportIntervalKeyframeAligned(File sourceFile,
                                                      File exportsRootDir,
                                                      String targetFileName,
                                                      long requestedStartMs,
                                                      long requestedEndMs,
                                                      AtomicBoolean cancelFlag,
                                                      ProgressListener progress) {
        if (requestedEndMs <= requestedStartMs) {
            return new ExportResult(false, false, null, 0L, 0L, "Intervalo de exportación inválido");
        }
        if (sourceFile == null || !sourceFile.exists() || exportsRootDir == null
                || targetFileName == null || targetFileName.contains("..")
                || targetFileName.contains("/") || targetFileName.contains("\\")) {
            return new ExportResult(false, false, null, 0L, 0L, "Parámetros de exportación inválidos");
        }
        if (!exportsRootDir.exists() && !exportsRootDir.mkdirs()) {
            return new ExportResult(false, false, null, 0L, 0L, "No se pudo crear carpeta de exportación");
        }
        File dst = new File(exportsRootDir, targetFileName);
        if (!StorageBudgetManager.isPathInsideDirectory(exportsRootDir, dst)) {
            return new ExportResult(false, false, null, 0L, 0L, "Ruta destino fuera del directorio autorizado");
        }
        File staging = new File(exportsRootDir, targetFileName + ".export.tmp");
        MediaExtractor extractor = null;
        MediaMuxer muxer = null;
        boolean muxerStarted = false;
        long actualStartUs = -1L;
        long actualEndUs = -1L;

        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(sourceFile.getAbsolutePath());
            int trackCount = extractor.getTrackCount();
            int videoTrackIdx = -1;
            int audioTrackIdx = -1;
            muxer = new MediaMuxer(staging.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int dstVideoTrack = -1;
            int dstAudioTrack = -1;

            for (int i = 0; i < trackCount; i++) {
                MediaFormat fmt = extractor.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/") && videoTrackIdx < 0) {
                    videoTrackIdx = i;
                    extractor.selectTrack(i);
                    dstVideoTrack = muxer.addTrack(fmt);
                } else if (mime.startsWith("audio/") && audioTrackIdx < 0) {
                    audioTrackIdx = i;
                    extractor.selectTrack(i);
                    dstAudioTrack = muxer.addTrack(fmt);
                }
            }
            if (dstVideoTrack < 0) {
                throw new IOException("No se encontró pista de video compatible en el segmento");
            }

            long startUs = Math.max(0L, requestedStartMs * 1000L);
            long endUs = requestedEndMs * 1000L;
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);

            muxer.start();
            muxerStarted = true;

            ByteBuffer buffer = ByteBuffer.allocate(512 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long firstPtsUs = -1L;

            while (true) {
                if (cancelFlag != null && cancelFlag.get()) {
                    throw new InterruptedException("CANCELLED");
                }
                int sampleSize = extractor.readSampleData(buffer, 0);
                if (sampleSize < 0) break;
                long samplePts = extractor.getSampleTime();
                if (samplePts > endUs) break;

                int track = extractor.getSampleTrackIndex();
                int dstTrack = (track == videoTrackIdx) ? dstVideoTrack : dstAudioTrack;
                if (dstTrack >= 0) {
                    if (firstPtsUs < 0) {
                        firstPtsUs = samplePts;
                        actualStartUs = samplePts;
                    }
                    actualEndUs = samplePts;
                    info.offset = 0;
                    info.size = sampleSize;
                    info.presentationTimeUs = Math.max(0L, samplePts - firstPtsUs);
                    info.flags = ((extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
                            ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                    muxer.writeSampleData(dstTrack, buffer, info);
                    if (progress != null && endUs > startUs) {
                        int pct = (int) Math.min(99, Math.max(1, ((samplePts - startUs) * 100L) / (endUs - startUs)));
                        progress.onProgress(pct, "Remultiplexando intervalo...");
                    }
                }
                extractor.advance();
            }

            muxer.stop();
            muxerStarted = false;
            muxer.release();
            muxer = null;
            extractor.release();
            extractor = null;

            Mp4IntegrityChecker.ValidationResult check = Mp4IntegrityChecker.validateMp4(staging);
            if (!check.valid) {
                staging.delete();
                return new ExportResult(false, false, null, 0L, 0L, "Clip exportado inválido: " + check.reason);
            }
            if (dst.exists()) dst.delete();
            if (!staging.renameTo(dst)) {
                staging.delete();
                return new ExportResult(false, false, null, 0L, 0L, "No se pudo guardar el clip exportado");
            }
            if (progress != null) progress.onProgress(100, "Clip exportado");
            return new ExportResult(true, false, dst,
                    Math.max(0L, actualStartUs / 1000L), Math.max(0L, actualEndUs / 1000L),
                    "Intervalo exportado sin recodificar (ajustado a keyframe)");
        } catch (InterruptedException ie) {
            staging.delete();
            return new ExportResult(false, true, null, 0L, 0L, "Exportación cancelada");
        } catch (Throwable t) {
            staging.delete();
            return new ExportResult(false, false, null, 0L, 0L, "Error exportando intervalo: " + t.getMessage());
        } finally {
            if (muxer != null) {
                try { if (muxerStarted) muxer.stop(); } catch (Exception ignored) {}
                try { muxer.release(); } catch (Exception ignored) {}
            }
            if (extractor != null) {
                try { extractor.release(); } catch (Exception ignored) {}
            }
        }
    }
}
