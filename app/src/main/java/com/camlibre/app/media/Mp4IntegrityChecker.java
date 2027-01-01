package com.camlibre.app.media;

import android.os.StatFs;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Validates ISO-BMFF (MP4) container integrity (ftyp + moov + mdat boxes)
 * and checks available storage before starting or exporting recordings.
 */
public final class Mp4IntegrityChecker {

    public static final long MIN_FREE_BYTES_FOR_RECORDING = 15L * 1024L * 1024L; // 15 MB

    private Mp4IntegrityChecker() {}

    public static final class ValidationResult {
        public final boolean valid;
        public final boolean hasFtyp;
        public final boolean hasMoov;
        public final boolean hasMdat;
        public final long fileSize;
        public final String reason;

        public ValidationResult(boolean valid, boolean hasFtyp, boolean hasMoov, boolean hasMdat,
                                long fileSize, String reason) {
            this.valid = valid;
            this.hasFtyp = hasFtyp;
            this.hasMoov = hasMoov;
            this.hasMdat = hasMdat;
            this.fileSize = fileSize;
            this.reason = reason;
        }
    }

    /**
     * Parses top-level ISO-BMFF MP4 boxes to confirm the recording was properly finalized.
     */
    public static ValidationResult validateMp4(File file) {
        if (file == null || !file.exists() || !file.isFile()) {
            return new ValidationResult(false, false, false, false, 0, "Archivo MP4 inexistente");
        }
        long len = file.length();
        if (len < 32) {
            return new ValidationResult(false, false, false, false, len, "Archivo MP4 vacío o demasiado corto");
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
                    // 64-bit largesize
                    if (pos + 16 > len) {
                        return new ValidationResult(false, hasFtyp, hasMoov, hasMdat, len, "Box MP4 de 64 bits truncado");
                    }
                    boxSize = raf.readLong();
                    headerSize = 16;
                } else if (boxSize == 0) {
                    // extends to EOF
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
                return new ValidationResult(false, false, hasMoov, hasMdat, len, "Falta cabecera MP4 (ftyp)");
            }
            if (!hasMoov) {
                return new ValidationResult(false, hasFtyp, false, hasMdat, len, "Contenedor MP4 sin finalizar (falta átomo moov)");
            }
            if (!hasMdat || mdatPayload <= 0) {
                return new ValidationResult(false, hasFtyp, hasMoov, hasMdat, len, "Contenedor MP4 sin datos de video (mdat vacío)");
            }
            return new ValidationResult(true, true, true, true, len, "MP4 válido");
        } catch (Exception e) {
            return new ValidationResult(false, hasFtyp, hasMoov, hasMdat, len, "Error leyendo MP4: " + e.getMessage());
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
