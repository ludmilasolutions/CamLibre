package com.camlibre.app.storage;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import com.camlibre.app.nvr.StorageBudgetManager;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Zero-dependency Scoped FileProvider for CamLibre (Fase W).
 *
 * Strictly exposes read-only content:// URIs ONLY for verified CamLibre files inside
 * CamLibre's own nvr_segments/ and exports/ directories. Blocks all path traversal (../),
 * arbitrary paths, and write attempts. Prevents FileUriExposedException on Android 8–15.
 */
public final class CamLibreFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.camlibre.app.fileprovider";

    public static Uri buildUriForFile(Context context, File file) {
        if (context == null || file == null) return null;
        File segRoot = StorageBudgetManager.getRecordingsRootDir(context);
        File expRoot = StorageBudgetManager.getExportsDir(context);
        String bucket = null;
        if (StorageBudgetManager.isPathInsideDirectory(segRoot, file)) {
            bucket = "segments";
        } else if (StorageBudgetManager.isPathInsideDirectory(expRoot, file)) {
            bucket = "exports";
        }
        if (bucket == null || !file.getName().startsWith("CamLibre_")) return null;
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(bucket)
                .appendPath(file.getName())
                .build();
    }

    private File resolveScopedFile(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null || uri == null || !AUTHORITY.equals(uri.getAuthority())) {
            throw new FileNotFoundException("Invalid authority");
        }
        List<String> segs = uri.getPathSegments();
        if (segs == null || segs.size() != 2) {
            throw new FileNotFoundException("Invalid path segments");
        }
        String bucket = segs.get(0);
        String fileName = segs.get(1);
        if (fileName == null || fileName.contains("..") || fileName.contains("/")
                || fileName.contains("\\") || !fileName.startsWith("CamLibre_")) {
            throw new FileNotFoundException("Unsafe filename rejected");
        }
        File root;
        if ("segments".equals(bucket)) {
            root = StorageBudgetManager.getRecordingsRootDir(ctx);
        } else if ("exports".equals(bucket)) {
            root = StorageBudgetManager.getExportsDir(ctx);
        } else {
            throw new FileNotFoundException("Unknown bucket");
        }
        File target = new File(root, fileName);
        if (!StorageBudgetManager.isPathInsideDirectory(root, target) || !target.isFile()) {
            throw new FileNotFoundException("Scoped file not found");
        }
        return target;
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (mode != null && mode.contains("w")) {
            throw new SecurityException("CamLibreFileProvider is strictly read-only");
        }
        File target = resolveScopedFile(uri);
        return ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        String s = uri != null ? uri.toString().toLowerCase(java.util.Locale.US) : "";
        if (s.endsWith(".jpg") || s.endsWith(".jpeg")) return "image/jpeg";
        return "video/mp4";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        try {
            File target = resolveScopedFile(uri);
            String[] cols = (projection != null && projection.length > 0)
                    ? projection
                    : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
            MatrixCursor cursor = new MatrixCursor(cols, 1);
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = target.getName();
                else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = target.length();
            }
            cursor.addRow(row);
            return cursor;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException("Read-only"); }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { throw new UnsupportedOperationException("Read-only"); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { throw new UnsupportedOperationException("Read-only"); }
}
