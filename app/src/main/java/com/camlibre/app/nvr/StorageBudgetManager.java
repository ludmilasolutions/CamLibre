package com.camlibre.app.nvr;

import android.content.Context;
import android.os.Environment;
import android.os.StatFs;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * Intelligent Storage Budget & Path Security Manager (Fase N & Fase W).
 *
 * - Accounts for device total/free space and CamLibre-only usage (recordings, photos, temps, cache, protected).
 * - Validates user budgets (1/5/10/25/50 GB/custom) against actual device capacity so CamLibre NEVER
 *   reserves 100% of device storage (always preserves a minimum free floor).
 * - Uses scoped app storage / MediaStore (NEVER requests MANAGE_EXTERNAL_STORAGE).
 * - Enforces canonical path containment to block path traversal attacks (../).
 */
public final class StorageBudgetManager {

    public static final long GB = 1024L * 1024L * 1024L;
    public static final long MB = 1024L * 1024L;
    public static final long MIN_RESERVED_FREE_BYTES = 256L * MB; // Always keep >= 256 MB free for Android OS
    public static final long DEFAULT_BUDGET_BYTES = 5L * GB;

    public static final class StorageSnapshot {
        public final long deviceTotalBytes;
        public final long deviceFreeBytes;
        public final long recordingsBytes;
        public final long photosBytes;
        public final long tempBytes;
        public final long cacheBytes;
        public final long protectedBytes;
        public final long configuredBudgetBytes;
        public final long effectiveBudgetBytes;
        public final long reservedMinFreeBytes;
        public final boolean externalStorageAvailable;
        public final String alertMessage;

        public StorageSnapshot(long deviceTotalBytes, long deviceFreeBytes,
                               long recordingsBytes, long photosBytes, long tempBytes,
                               long cacheBytes, long protectedBytes,
                               long configuredBudgetBytes, long effectiveBudgetBytes,
                               long reservedMinFreeBytes, boolean externalStorageAvailable,
                               String alertMessage) {
            this.deviceTotalBytes = Math.max(0L, deviceTotalBytes);
            this.deviceFreeBytes = Math.max(0L, deviceFreeBytes);
            this.recordingsBytes = Math.max(0L, recordingsBytes);
            this.photosBytes = Math.max(0L, photosBytes);
            this.tempBytes = Math.max(0L, tempBytes);
            this.cacheBytes = Math.max(0L, cacheBytes);
            this.protectedBytes = Math.max(0L, protectedBytes);
            this.configuredBudgetBytes = Math.max(0L, configuredBudgetBytes);
            this.effectiveBudgetBytes = Math.max(0L, effectiveBudgetBytes);
            this.reservedMinFreeBytes = Math.max(0L, reservedMinFreeBytes);
            this.externalStorageAvailable = externalStorageAvailable;
            this.alertMessage = alertMessage != null ? alertMessage : "";
        }

        public long getTotalCamLibreBytes() {
            return recordingsBytes + photosBytes + tempBytes + cacheBytes;
        }

        public boolean isNearLimit() {
            return (effectiveBudgetBytes > 0 && recordingsBytes >= (long) (effectiveBudgetBytes * 0.85))
                    || deviceFreeBytes < (reservedMinFreeBytes * 2L);
        }

        public boolean isAtHardLimit() {
            return deviceFreeBytes <= reservedMinFreeBytes
                    || (effectiveBudgetBytes > 0 && recordingsBytes >= effectiveBudgetBytes);
        }
    }

    /**
     * Validates a requested storage budget against real device capacity so it NEVER
     * consumes the OS reserved floor (at most 80% of usable space above reserved floor).
     */
    public static long clampBudgetToRealDevice(long requestedBytes, long deviceTotalBytes,
                                               long deviceFreeBytes, long currentUsedByCamLibreBytes,
                                               long reservedMinFreeBytes) {
        long minFloor = Math.max(MIN_RESERVED_FREE_BYTES, reservedMinFreeBytes);
        long maxSafe = Math.max(0L, (deviceFreeBytes + currentUsedByCamLibreBytes) - minFloor);
        if (deviceTotalBytes > 0) {
            long eightyPct = (long) (deviceTotalBytes * 0.80);
            maxSafe = Math.min(maxSafe, eightyPct);
        }
        long req = requestedBytes > 0 ? requestedBytes : DEFAULT_BUDGET_BYTES;
        return Math.max(64L * MB, Math.min(req, Math.max(64L * MB, maxSafe)));
    }

    /**
     * Canonical path containment guard (blocks "../" path traversal and symlink escapes).
     */
    public static boolean isPathInsideDirectory(File rootDir, File target) {
        if (rootDir == null || target == null) return false;
        try {
            String rootCanon = rootDir.getCanonicalPath();
            String targetCanon = target.getCanonicalPath();
            return targetCanon.equals(rootCanon) || targetCanon.startsWith(rootCanon + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Validates that a URI string is safe for local CamLibre playback/sharing (no path traversal,
     * no javascript/http remote injection).
     */
    public static boolean isSafeLocalUri(String uri) {
        if (uri == null || uri.trim().isEmpty()) return false;
        String lower = uri.trim().toLowerCase(Locale.US);
        if (lower.contains("..")) return false;
        return lower.startsWith("content://media/")
                || lower.startsWith("content://com.camlibre.app.fileprovider/")
                || lower.startsWith("file:///");
    }

    /** Returns CamLibre's scoped private recordings root directory. */
    public static File getRecordingsRootDir(Context context) {
        File base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (base == null) base = context.getFilesDir();
        File dir = new File(base, "CamLibre/nvr_segments");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File getTempRecordingsDir(Context context) {
        File dir = new File(context.getCacheDir(), "nvr_temp");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File getExportsDir(Context context) {
        File base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (base == null) base = context.getFilesDir();
        File dir = new File(base, "CamLibre/exports");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static long computeDirectoryBytes(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return 0L;
        long total = 0L;
        File[] list = dir.listFiles();
        if (list == null) return 0L;
        for (File f : list) {
            if (f.isFile()) total += f.length();
            else if (f.isDirectory()) total += computeDirectoryBytes(f);
        }
        return total;
    }

    public static StorageSnapshot captureSnapshot(Context context,
                                                  RecordingIndexRepository indexRepo,
                                                  long configuredBudgetBytes,
                                                  long reservedMinFreeBytes) {
        File recDir = getRecordingsRootDir(context);
        File tmpDir = getTempRecordingsDir(context);
        File cacheDir = new File(context.getCacheDir(), "cam_previews");

        long totalBytes = 0L;
        long freeBytes = 0L;
        try {
            StatFs stat = new StatFs(recDir.getAbsolutePath());
            totalBytes = stat.getTotalBytes();
            freeBytes = stat.getAvailableBytes();
        } catch (Exception ignored) {}

        long recBytes = computeDirectoryBytes(recDir);
        long tmpBytes = computeDirectoryBytes(tmpDir);
        long cacheBytes = computeDirectoryBytes(cacheDir);
        long protectedBytes = 0L;
        if (indexRepo != null) {
            for (RecordingIndexRepository.SegmentRecord s : indexRepo.querySegments(null, 0, 0, true, 500, 0)) {
                protectedBytes += Math.max(0L, s.sizeBytes);
            }
        }
        return buildSnapshot(totalBytes, freeBytes, recBytes, 0L, tmpBytes, cacheBytes, protectedBytes,
                configuredBudgetBytes, reservedMinFreeBytes,
                Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState()));
    }

    /** Pure deterministic snapshot builder (used directly by Android and JVM unit tests). */
    public static StorageSnapshot buildSnapshot(long deviceTotalBytes, long deviceFreeBytes,
                                                long recordingsBytes, long photosBytes,
                                                long tempBytes, long cacheBytes, long protectedBytes,
                                                long configuredBudgetBytes, long reservedMinFreeBytes,
                                                boolean externalStorageAvailable) {
        long minFree = Math.max(MIN_RESERVED_FREE_BYTES, reservedMinFreeBytes);
        long effective = clampBudgetToRealDevice(configuredBudgetBytes, deviceTotalBytes,
                deviceFreeBytes, recordingsBytes, minFree);
        String alert = "";
        if (deviceFreeBytes <= minFree) {
            alert = "Espacio libre crítico en el teléfono: nuevas grabaciones pausadas.";
        } else if (recordingsBytes >= effective) {
            alert = "Se alcanzó el presupuesto de almacenamiento de CamLibre.";
        } else if (recordingsBytes >= (long) (effective * 0.85)) {
            alert = "Almacenamiento de CamLibre por encima del 85% del límite.";
        }
        return new StorageSnapshot(deviceTotalBytes, deviceFreeBytes, recordingsBytes, photosBytes,
                tempBytes, cacheBytes, protectedBytes, configuredBudgetBytes, effective, minFree,
                externalStorageAvailable, alert);
    }
}
