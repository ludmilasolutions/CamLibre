package com.camlibre.app.media;

import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.StatFs;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Validates ISO-BMFF (MP4) container integrity (ftyp + moov + mdat boxes)
 * and, on Android runtime, performs deep MediaExtractor track & sample verification.
 *
 * Strictly separates:
 * - STRUCTURALLY_VALID (ISO-BMFF box tree valid)
 * - TRACK_AND_SAMPLE_VERIFIED (real MediaExtractor verified video track, codec, dims, duration, readable sample)
 * - PARTIALLY_RECOVERABLE (ftyp + mdat present, missing moov)
 * - CORRUPT / UNAVAILABLE
 */
public final class Mp4IntegrityChecker {

    public static final long MIN_FREE_BYTES_FOR_RECORDING = 15L * 1024L * 1024L; // 15 MB

    public enum IntegrityLevel {
        TRACK_AND_SAMPLE_VERIFIED,
        STRUCTURALLY_VALID,
        PARTIALLY_RECOVERABLE,
        CORRUPT,
        UNAVAILABLE
    }

    private Mp4IntegrityChecker() {}

    public static final class ValidationResult {
        public final boolean valid;
        public final IntegrityLevel level;
        public final boolean hasFtyp;
        public final boolean hasMoov;
        public final boolean hasMdat;
        public final long fileSize;
        public final String videoMime;
        public final int width;
        public final int height;
        public final long durationUs;
        public final boolean hasAudioTrack;
        public final String reason;

        public ValidationResult(boolean valid, boolean hasFtyp, boolean hasMoov, boolean hasMdat,
                                long fileSize, String reason) {
            this(valid,
                    valid ? IntegrityLevel.STRUCTURALLY_VALID
                            : (hasFtyp && hasMdat && !hasMoov ? IntegrityLevel.PARTIALLY_RECOVERABLE : IntegrityLevel.CORRUPT),
                    hasFtyp, hasMoov, hasMdat, fileSize, "", 0, 0, 0L, false, reason);
        }

        public ValidationResult(boolean valid, IntegrityLevel level, boolean hasFtyp, boolean hasMoov,
                                boolean hasMdat, long fileSize, String videoMime, int width, int height,
                                long durationUs, boolean hasAudioTrack, String reason) {
            this.valid = valid;
            this.level = level != null ? level : IntegrityLevel.CORRUPT;
            this.hasFtyp = hasFtyp;
            this.hasMoov = hasMoov;
            this.hasMdat = hasMdat;
            this.fileSize = fileSize;
            this.videoMime = videoMime != null ? videoMime : "";
            this.width = width;
            this.height = height;
            this.durationUs = Math.max(0L, durationUs);
            this.hasAudioTrack = hasAudioTrack;
            this.reason = reason != null ? reason : "";
        }
    }

    /**
     * Parses top-level ISO-BMFF MP4 boxes to confirm structural container validity.
     */
    public static ValidationResult validateMp4(File file) {
        if (file == null || !file.exists() || !file.isFile()) {
            return new ValidationResult(false, IntegrityLevel.UNAVAILABLE, false, false, false, 0,
                    "", 0, 0, 0L, false, "Archivo MP4 inexistente");
        }
        long len = file.length();
        if (len < 32) {
            return new ValidationResult(false, IntegrityLevel.CORRUPT, false, false, false, len,
                    "", 0, 0, 0L, false, "Archivo MP4 vacío o demasiado corto");
        }

        boolean hasFtyp = false;
        boolean hasMoov = false;
        boolean hasMdat = false;
        long mdatPayload = 0;

        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long pos = 0;
            byte[] hdr = new byte[8];
            int boxesSeen = 0;

            while (pos + 8 <= len && boxesSeen < 128) {
                raf.seek(pos);
                int read = raf.read(hdr);
                if (read < 8) break;

                long boxSize = ((hdr[0] & 0xFFL) << 24)
                        | ((hdr[1] & 0xFFL) << 16)
                        | ((hdr[2] & 0xFFL) << 8)
                        | (hdr[3] & 0xFFL);
                String type = new String(hdr, 4, 4, StandardCharsets.US_ASCII);
                int headerSize = 8;

                if (boxSize == 1) {
                    if (pos + 16 > len) {
                        return new ValidationResult(false, hasFtyp, hasMoov, hasMdat, len, "Box MP4 de 64 bits truncado");
                    }
                    boxSize = raf.readLong();
                    headerSize = 16;
                } else if (boxSize == 0) {
                    boxSize = len - pos;
                }

                if (boxSize < headerSize || pos + boxSize > len) {
                    return new ValidationResult(false, hasFtyp, hasMoov, hasMdat, len,
                            "Tamaño de box MP4 inválido (" + type + "): " + boxSize);
                }

                if ("ftyp".equals(type)) hasFtyp = true;
                else if ("moov".equals(type)) hasMoov = true;
                else if ("mdat".equals(type)) {
                    hasMdat = true;
                    mdatPayload += (boxSize - headerSize);
                }

                pos += boxSize;
                boxesSeen++;
            }

            if (!hasFtyp) {
                return new ValidationResult(false, hasFtyp, hasMoov, hasMdat, len, "Falta cabecera MP4 (ftyp)");
            }
            if (!hasMoov) {
                return new ValidationResult(false, IntegrityLevel.PARTIALLY_RECOVERABLE,
                        hasFtyp, false, hasMdat, len, "", 0, 0, 0L, false,
                        "Contenedor MP4 sin finalizar (falta átomo moov)");
            }
            if (!hasMdat || mdatPayload <= 0) {
                return new ValidationResult(false, hasFtyp, hasMoov, hasMdat, len, "Contenedor MP4 sin datos de video (mdat vacío)");
            }
            return new ValidationResult(true, IntegrityLevel.STRUCTURALLY_VALID,
                    true, true, true, len, "", 0, 0, 0L, false, "MP4 estructuralmente válido (ftyp+moov+mdat)");
        } catch (Exception e) {
            return new ValidationResult(false, hasFtyp, hasMoov, hasMdat, len, "Error leyendo MP4: " + e.getMessage());
        }
    }

    /**
     * Deep multimedia verification using Android MediaExtractor (tracks, codec, dims, duration, readable sample).
     * Falls back cleanly to structural validation when invoked in a desktop JVM where Android MediaExtractor is stubbed.
     */
    public static ValidationResult validateDeepAndroidMedia(File file) {
        ValidationResult structural = validateMp4(file);
        if (!structural.valid) return structural;

        MediaExtractor extractor = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(file.getAbsolutePath());
            int count = extractor.getTrackCount();
            String vMime = "";
            int w = 0;
            int h = 0;
            long durUs = 0L;
            boolean hasAudio = false;
            int videoTrack = -1;

            for (int i = 0; i < count; i++) {
                MediaFormat fmt = extractor.getTrackFormat(i);
                String mime = fmt.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/") && videoTrack < 0) {
                    videoTrack = i;
                    vMime = mime;
                    if (fmt.containsKey(MediaFormat.KEY_WIDTH)) w = fmt.getInteger(MediaFormat.KEY_WIDTH);
                    if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) h = fmt.getInteger(MediaFormat.KEY_HEIGHT);
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) durUs = fmt.getLong(MediaFormat.KEY_DURATION);
                } else if (mime.startsWith("audio/")) {
                    hasAudio = true;
                }
            }
            if (videoTrack < 0) {
                return new ValidationResult(false, IntegrityLevel.CORRUPT, true, true, true,
                        structural.fileSize, "", 0, 0, 0L, hasAudio, "MP4 sin pista de video decodificable");
            }
            extractor.selectTrack(videoTrack);
            ByteBuffer probeBuf = ByteBuffer.allocate(256 * 1024);
            int sampleBytes = extractor.readSampleData(probeBuf, 0);
            if (sampleBytes <= 0) {
                return new ValidationResult(false, IntegrityLevel.CORRUPT, true, true, true,
                        structural.fileSize, vMime, w, h, durUs, hasAudio, "Pista de video sin muestras legibles");
            }
            return new ValidationResult(true, IntegrityLevel.TRACK_AND_SAMPLE_VERIFIED,
                    true, true, true, structural.fileSize, vMime, w, h, durUs, hasAudio,
                    "MP4 verificado con MediaExtractor (" + vMime + " " + w + "x" + h + ")");
        } catch (RuntimeException stubEx) {
            // Desktop JVM android.jar throws "Stub!" — return honest STRUCTURALLY_VALID (never claim TRACK_AND_SAMPLE_VERIFIED!)
            return structural;
        } catch (Exception e) {
            return new ValidationResult(false, IntegrityLevel.CORRUPT, true, true, true,
                    structural.fileSize, "", 0, 0, 0L, false, "Error MediaExtractor: " + e.getMessage());
        } finally {
            if (extractor != null) {
                try { extractor.release(); } catch (Exception ignored) {}
            }
        }
    }

    public static boolean hasEnoughStorage(File dir, long requiredBytes) {
        if (dir == null) return false;
        try {
            File target = dir.exists() ? dir : dir.getParentFile();
            if (target == null || !target.exists()) return false;
            StatFs stat = new StatFs(target.getAbsolutePath());
            return stat.getAvailableBytes() >= requiredBytes;
        } catch (Exception e) {
            return false;
        }
    }
}
