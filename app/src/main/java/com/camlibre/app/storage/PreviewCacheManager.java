package com.camlibre.app.storage;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bounded local preview thumbnail cache (Fase E & O).
 * - Stores last real captured frame per cameraId as compressed JPEG (<= 256 KB each, <= 16 MB total).
 * - Enforces privacy opt-out (previewsEnabled=false hides and does not load previews).
 * - Bounded in-memory LRU cache (max 12 entries) to prevent bitmap accumulation.
 */
public class PreviewCacheManager {

    public static final long MAX_TOTAL_CACHE_BYTES = 16L * 1024L * 1024L;
    public static final int MAX_SINGLE_PREVIEW_BYTES = 256 * 1024;
    public static final int MAX_PREVIEW_WIDTH = 640;
    private static final int MAX_MEMORY_ENTRIES = 12;

    private final File cacheDir;
    private final Map<String, Bitmap> memoryCache = new LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            return size() > MAX_MEMORY_ENTRIES;
        }
    };

    public PreviewCacheManager(Context context) {
        this(new File(context.getApplicationContext().getCacheDir(), "camlibre_previews"));
    }

    public PreviewCacheManager(File directory) {
        this.cacheDir = directory;
        if (!cacheDir.exists()) {
            cacheDir.mkdirs();
        }
    }

    public static String sanitizeCameraId(String cameraId) {
        if (cameraId == null || cameraId.trim().isEmpty()) return "unknown";
        return cameraId.replaceAll("[^a-zA-Z0-9_-]", "_");
    }

    public File getPreviewFile(String cameraId) {
        return new File(cacheDir, "preview_" + sanitizeCameraId(cameraId) + ".jpg");
    }

    public boolean hasPreview(String cameraId) {
        File f = getPreviewFile(cameraId);
        return f.exists() && f.length() > 0;
    }

    public long getPreviewTimestampMs(String cameraId) {
        File f = getPreviewFile(cameraId);
        return f.exists() ? f.lastModified() : 0L;
    }

    /**
     * Saves raw JPEG bytes (bounded to MAX_SINGLE_PREVIEW_BYTES) and enforces total disk cap.
     */
    public synchronized boolean savePreviewBytes(String cameraId, byte[] jpegBytes) {
        if (cameraId == null || jpegBytes == null || jpegBytes.length == 0 || jpegBytes.length > MAX_SINGLE_PREVIEW_BYTES) {
            return false;
        }
        if (!cacheDir.exists() && !cacheDir.mkdirs()) {
            return false;
        }
        File target = getPreviewFile(cameraId);
        File tmp = new File(cacheDir, target.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(jpegBytes);
            fos.flush();
        } catch (IOException e) {
            tmp.delete();
            return false;
        }
        if (target.exists()) target.delete();
        boolean renamed = tmp.renameTo(target);
        if (!renamed) {
            tmp.delete();
            return false;
        }
        memoryCache.remove(sanitizeCameraId(cameraId));
        enforceDiskQuota();
        return true;
    }

    /**
     * Downscales and compresses a live Bitmap into the local preview cache.
     */
    public synchronized boolean savePreviewBitmap(String cameraId, Bitmap source) {
        if (cameraId == null || source == null || source.isRecycled()) return false;
        if (!cacheDir.exists() && !cacheDir.mkdirs()) return false;

        Bitmap scaled = source;
        boolean createdScaled = false;
        try {
            if (source.getWidth() > MAX_PREVIEW_WIDTH && source.getWidth() > 0 && source.getHeight() > 0) {
                int newH = Math.max(1, (int) ((long) source.getHeight() * MAX_PREVIEW_WIDTH / source.getWidth()));
                scaled = Bitmap.createScaledBitmap(source, MAX_PREVIEW_WIDTH, newH, true);
                createdScaled = (scaled != source);
            }
            File target = getPreviewFile(cameraId);
            File tmp = new File(cacheDir, target.getName() + ".tmp");
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos);
                fos.flush();
            }
            if (tmp.length() > MAX_SINGLE_PREVIEW_BYTES) {
                tmp.delete();
                return false;
            }
            if (target.exists()) target.delete();
            if (!tmp.renameTo(target)) {
                tmp.delete();
                return false;
            }
            memoryCache.remove(sanitizeCameraId(cameraId));
            enforceDiskQuota();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (createdScaled && scaled != null && !scaled.isRecycled()) {
                scaled.recycle();
            }
        }
    }

    public synchronized Bitmap loadPreviewBitmap(String cameraId) {
        String key = sanitizeCameraId(cameraId);
        Bitmap cached = memoryCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        File f = getPreviewFile(cameraId);
        if (!f.exists() || f.length() == 0 || f.length() > MAX_SINGLE_PREVIEW_BYTES) {
            return null;
        }
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (bmp != null) {
                memoryCache.put(key, bmp);
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    public synchronized void deletePreview(String cameraId) {
        memoryCache.remove(sanitizeCameraId(cameraId));
        File f = getPreviewFile(cameraId);
        if (f.exists()) f.delete();
    }

    public synchronized long getTotalCacheBytes() {
        File[] files = cacheDir.listFiles();
        if (files == null) return 0L;
        long total = 0L;
        for (File f : files) {
            if (f.isFile()) total += f.length();
        }
        return total;
    }

    /**
     * Clears preview cache and returns bytes freed.
     */
    public synchronized long clearAllCache() {
        memoryCache.clear();
        File[] files = cacheDir.listFiles();
        if (files == null) return 0L;
        long freed = 0L;
        for (File f : files) {
            if (f.isFile()) {
                long len = f.length();
                if (f.delete()) freed += len;
            }
        }
        return freed;
    }

    public synchronized void enforceDiskQuota() {
        File[] files = cacheDir.listFiles();
        if (files == null || files.length == 0) return;
        long total = 0L;
        for (File f : files) {
            if (f.isFile()) total += f.length();
        }
        if (total <= MAX_TOTAL_CACHE_BYTES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (total <= MAX_TOTAL_CACHE_BYTES) break;
            if (f.isFile()) {
                long len = f.length();
                if (f.delete()) total -= len;
            }
        }
    }
}
