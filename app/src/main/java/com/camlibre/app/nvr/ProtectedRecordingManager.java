package com.camlibre.app.nvr;

import com.camlibre.app.nvr.RecordingIndexRepository.BookmarkRecord;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;

import java.io.File;
import java.util.List;

/**
 * Protected Recordings & Local Bookmarks Manager (Fase Q).
 *
 * - Excludes protected segments from automatic retention cleanup.
 * - Requires explicit reinforced confirmation before deleting any protected segment.
 * - Stores bookmarks (timestamp, title, local note) strictly inside local SQLite.
 */
public final class ProtectedRecordingManager {

    private final RecordingIndexRepository indexRepo;

    public ProtectedRecordingManager(RecordingIndexRepository indexRepo) {
        this.indexRepo = indexRepo;
    }

    public boolean protectSegment(String segmentId, String reason) {
        SegmentRecord seg = indexRepo.getSegmentById(segmentId);
        if (seg == null || seg.state == RecordingState.DELETED) return false;
        indexRepo.setSegmentProtected(segmentId, true, reason);
        return true;
    }

    public boolean unprotectSegment(String segmentId) {
        SegmentRecord seg = indexRepo.getSegmentById(segmentId);
        if (seg == null) return false;
        indexRepo.setSegmentProtected(segmentId, false, "");
        return true;
    }

    public List<SegmentRecord> listProtectedSegments() {
        return indexRepo.querySegments(null, 0, 0, true, 500, 0);
    }

    public long computeProtectedTotalBytes() {
        long total = 0L;
        for (SegmentRecord s : listProtectedSegments()) {
            total += Math.max(0L, s.sizeBytes);
        }
        return total;
    }

    /**
     * Deletes a segment ONLY when scoped to CamLibre AND, if protected, only when
     * reinforcedUserConfirmation == true.
     */
    public boolean deleteSegmentWithProtectionGuard(String segmentId, File camLibreRootDir,
                                                    boolean reinforcedUserConfirmation) {
        SegmentRecord seg = indexRepo.getSegmentById(segmentId);
        if (seg == null || seg.state == RecordingState.DELETED) return false;
        if (seg.state.isActiveRecording()) return false;
        if (seg.protectedFlag && !reinforcedUserConfirmation) {
            return false; // Reinforced confirmation mandatory for protected files
        }
        if (seg.filePath != null && !seg.filePath.isEmpty()) {
            File f = new File(seg.filePath);
            if (!f.getName().startsWith("CamLibre_")
                    || !StorageBudgetManager.isPathInsideDirectory(camLibreRootDir, f)) {
                return false;
            }
            if (f.exists() && !f.delete()) return false;
        }
        indexRepo.markSegmentDeleted(segmentId);
        return true;
    }

    public BookmarkRecord addBookmark(String segmentId, String cameraId, long timestampMs,
                                      String title, String localNote) {
        BookmarkRecord b = new BookmarkRecord();
        b.segmentId = segmentId != null ? segmentId : "";
        b.cameraId = cameraId != null ? cameraId : "";
        b.timestampMs = timestampMs;
        b.title = (title != null && !title.trim().isEmpty()) ? title.trim() : "Marcador";
        b.note = localNote != null ? localNote.trim() : "";
        indexRepo.upsertBookmark(b);
        return b;
    }

    public List<BookmarkRecord> searchBookmarks(String query) {
        return indexRepo.searchBookmarks(query);
    }

    public void deleteBookmark(String bookmarkId) {
        indexRepo.deleteBookmark(bookmarkId);
    }
}
