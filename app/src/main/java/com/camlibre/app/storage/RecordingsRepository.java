package com.camlibre.app.storage;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.MediaStore;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Local MediaStore & CamLibre-scoped recordings/photos repository (Fase I).
 * Strictly scopes discovery and deletion to CamLibre-created files only.
 * Never fabricates recordings or thumbnails and never touches files outside CamLibre scope.
 */
public class RecordingsRepository {

    public enum MediaFilter { ALL, VIDEOS, PHOTOS }
    public enum MediaSort { NEWEST_FIRST, OLDEST_FIRST }

    public static final class MediaItem {
        public final String id;
        public final String displayName;
        public final boolean isVideo;
        public final long dateMillis;
        public final long sizeBytes;
        public final long durationMillis;
        public final String contentUri;
        public final String filePath;
        public final String cameraSource;
        public final String mimeType;

        public MediaItem(String id, String displayName, boolean isVideo, long dateMillis,
                         long sizeBytes, long durationMillis, String contentUri,
                         String filePath, String cameraSource, String mimeType) {
            this.id = id != null ? id : "";
            this.displayName = displayName != null ? displayName : "";
            this.isVideo = isVideo;
            this.dateMillis = dateMillis;
            this.sizeBytes = Math.max(0L, sizeBytes);
            this.durationMillis = Math.max(0L, durationMillis);
            this.contentUri = contentUri != null ? contentUri : "";
            this.filePath = filePath != null ? filePath : "";
            this.cameraSource = cameraSource != null ? cameraSource : "";
            this.mimeType = mimeType != null ? mimeType : (isVideo ? "video/mp4" : "image/jpeg");
        }
    }

    /**
     * Parses camera source from CamLibre's structured filename format:
     * CamLibre_<SafeCamName>_yyyyMMdd_HHmmss.mp4/jpg -> returns readable camera name,
     * or empty string if filename uses legacy CamLibre_yyyyMMdd_HHmmss format.
     */
    public static String parseCameraSourceFromFilename(String displayName) {
        if (displayName == null || !displayName.startsWith("CamLibre_")) return "";
        String base = displayName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        // Strip prefix "CamLibre_"
        String rest = base.substring("CamLibre_".length());
        // Legacy format: yyyyMMdd_HHmmss (15 chars, starts with 8 digits + '_')
        if (rest.matches("^\\d{8}_\\d{6}.*$")) {
            return "";
        }
        // New format: <CamName>_yyyyMMdd_HHmmss
        int idx = rest.lastIndexOf('_');
        if (idx > 0) {
            String beforeTime = rest.substring(0, idx);
            int idxDate = beforeTime.lastIndexOf('_');
            if (idxDate > 0) {
                String maybeDate = beforeTime.substring(idxDate + 1);
                if (maybeDate.matches("\\d{8}")) {
                    return beforeTime.substring(0, idxDate).replace('_', ' ').trim();
                }
            }
        }
        return "";
    }

    public static String buildSafeCaptureFilename(String cameraName, String timestamp, String extension) {
        String safeCam = (cameraName != null ? cameraName : "")
                .replaceAll("[^a-zA-Z0-9\\s-]", "")
                .trim()
                .replaceAll("\\s+", "_");
        if (safeCam.length() > 24) safeCam = safeCam.substring(0, 24);
        if (safeCam.isEmpty()) {
            return "CamLibre_" + timestamp + "." + extension;
        }
        return "CamLibre_" + safeCam + "_" + timestamp + "." + extension;
    }

    /**
     * Safety guard: confirms a file/item belongs strictly to CamLibre before allowing deletion.
     */
    public static boolean isOwnedByCamLibre(MediaItem item) {
        if (item == null || item.displayName.isEmpty()) return false;
        boolean prefixOk = item.displayName.startsWith("CamLibre_");
        boolean extOk = item.displayName.toLowerCase(Locale.US).endsWith(".mp4")
                || item.displayName.toLowerCase(Locale.US).endsWith(".jpg")
                || item.displayName.toLowerCase(Locale.US).endsWith(".jpeg");
        if (!prefixOk || !extOk) return false;
        if (!item.filePath.isEmpty()) {
            if (!item.filePath.contains("/CamLibre/") && !item.filePath.contains("\\CamLibre\\")) {
                return false;
            }
        }
        return true;
    }

    public static List<MediaItem> filterAndSort(List<MediaItem> source, MediaFilter filter, MediaSort sort) {
        if (source == null || source.isEmpty()) return Collections.emptyList();
        List<MediaItem> out = new ArrayList<>();
        for (MediaItem item : source) {
            if (item == null) continue;
            if (filter == MediaFilter.VIDEOS && !item.isVideo) continue;
            if (filter == MediaFilter.PHOTOS && item.isVideo) continue;
            out.add(item);
        }
        Comparator<MediaItem> cmp = Comparator.comparingLong(m -> m.dateMillis);
        if (sort != MediaSort.OLDEST_FIRST) {
            cmp = cmp.reversed();
        }
        Collections.sort(out, cmp);
        return out;
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024L * 1024L) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    public static String formatDuration(long durationMs) {
        if (durationMs <= 0L) return "00:00";
        long totalSec = durationMs / 1000L;
        long hrs = totalSec / 3600L;
        long min = (totalSec % 3600L) / 60L;
        long sec = totalSec % 60L;
        if (hrs > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hrs, min, sec);
        }
        return String.format(Locale.US, "%02d:%02d", min, sec);
    }

    public static List<MediaItem> loadAllLocalMedia(Context context) {
        List<MediaItem> items = new ArrayList<>();
        if (context == null) return items;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStore(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, items);
            queryMediaStore(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, items);
        } else {
            scanLegacyDir(new File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "CamLibre"), true, items);
            scanLegacyDir(new File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "CamLibre"), false, items);
        }
        return filterAndSort(items, MediaFilter.ALL, MediaSort.NEWEST_FIRST);
    }

    private static void queryMediaStore(Context ctx, Uri collection, boolean isVideo, List<MediaItem> out) {
        ContentResolver cr = ctx.getContentResolver();
        String[] projection = isVideo
                ? new String[] {
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.DATE_ADDED,
                        MediaStore.MediaColumns.SIZE,
                        MediaStore.Video.Media.DURATION,
                        MediaStore.MediaColumns.MIME_TYPE,
                        MediaStore.MediaColumns.RELATIVE_PATH
                }
                : new String[] {
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.DATE_ADDED,
                        MediaStore.MediaColumns.SIZE,
                        MediaStore.MediaColumns.MIME_TYPE,
                        MediaStore.MediaColumns.RELATIVE_PATH
                };
        String selection = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ? AND "
                + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?";
        String[] args = new String[] { "%CamLibre%", "CamLibre_%" };
        try (Cursor c = cr.query(collection, projection, selection, args, MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (c == null) return;
            int idCol = c.getColumnIndex(MediaStore.MediaColumns._ID);
            int nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int dateCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED);
            int sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int durCol = isVideo ? c.getColumnIndex(MediaStore.Video.Media.DURATION) : -1;
            int mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE);

            while (c.moveToNext()) {
                long id = idCol >= 0 ? c.getLong(idCol) : 0L;
                String name = nameCol >= 0 ? c.getString(nameCol) : "";
                long dateSec = dateCol >= 0 ? c.getLong(dateCol) : 0L;
                long size = sizeCol >= 0 ? c.getLong(sizeCol) : 0L;
                long dur = durCol >= 0 ? c.getLong(durCol) : 0L;
                String mime = mimeCol >= 0 ? c.getString(mimeCol) : (isVideo ? "video/mp4" : "image/jpeg");
                Uri itemUri = ContentUris.withAppendedId(collection, id);
                out.add(new MediaItem(
                        String.valueOf(id), name, isVideo, dateSec * 1000L, size, dur,
                        itemUri.toString(), "", parseCameraSourceFromFilename(name), mime
                ));
            }
        } catch (Exception ignored) {}
    }

    private static void scanLegacyDir(File dir, boolean isVideo, List<MediaItem> out) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!f.isFile() || !f.getName().startsWith("CamLibre_")) continue;
            out.add(new MediaItem(
                    f.getName(), f.getName(), isVideo, f.lastModified(), f.length(), 0L,
                    Uri.fromFile(f).toString(), f.getAbsolutePath(),
                    parseCameraSourceFromFilename(f.getName()),
                    isVideo ? "video/mp4" : "image/jpeg"
            ));
        }
    }

    public static boolean deleteSafely(Context context, MediaItem item) {
        if (context == null || !isOwnedByCamLibre(item)) {
            return false;
        }
        try {
            if (!item.filePath.isEmpty()) {
                File f = new File(item.filePath);
                return f.exists() && f.delete();
            }
            if (!item.contentUri.isEmpty()) {
                int rows = context.getContentResolver().delete(Uri.parse(item.contentUri), null, null);
                return rows > 0;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static long computeTotalMediaBytes(List<MediaItem> items) {
        long total = 0L;
        if (items != null) {
            for (MediaItem i : items) {
                if (i != null) total += i.sizeBytes;
            }
        }
        return total;
    }

    public static long getAvailableDeviceBytes(Context context) {
        try {
            File dir = context.getCacheDir();
            StatFs sf = new StatFs(dir.getAbsolutePath());
            return sf.getAvailableBytes();
        } catch (Exception e) {
            return -1L;
        }
    }

    public static long clearAppTempRecordings(Context context) {
        long freed = 0L;
        if (context == null) return 0L;
        File cache = context.getCacheDir();
        File[] files = cache != null ? cache.listFiles() : null;
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && f.getName().startsWith("camlibre_rec_") && f.getName().endsWith(".mp4")) {
                    long len = f.length();
                    if (f.delete()) freed += len;
                }
            }
        }
        return freed;
    }
}
