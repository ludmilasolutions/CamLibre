package com.camlibre.app.nvr;

import com.camlibre.app.nvr.RecordingIndexRepository.BookmarkRecord;
import com.camlibre.app.nvr.RecordingIndexRepository.SegmentRecord;
import com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * Smart Recording Timeline Engine (Fase K & Fase M).
 *
 * Builds daily, hourly, and minute-level timeline views strictly from real indexed segments.
 * Never shows recordings for empty intervals and never fabricates motion events.
 */
public final class RecordingTimelineEngine {

    public enum ZoomLevel {
        DAY("Día (24h)", 24 * 60),
        HOUR("Hora (60m)", 60),
        MINUTE("Minutos (10m)", 10);

        public final String labelEs;
        public final int windowMinutes;
        ZoomLevel(String labelEs, int windowMinutes) {
            this.labelEs = labelEs;
            this.windowMinutes = windowMinutes;
        }
    }

    public enum BlockType {
        RECORDING_MANUAL,
        RECORDING_CONTINUOUS,
        RECORDING_SCHEDULED,
        RECORDING_PROTECTED,
        INTERRUPTION_GAP,
        UNAVAILABLE_FILE
    }

    public static final class TimelineBlock {
        public final BlockType type;
        public final long startMs;
        public final long endMs;
        public final SegmentRecord segment; // null for pure gap blocks
        public final String label;

        public TimelineBlock(BlockType type, long startMs, long endMs, SegmentRecord segment, String label) {
            this.type = type;
            this.startMs = startMs;
            this.endMs = Math.max(startMs, endMs);
            this.segment = segment;
            this.label = label != null ? label : "";
        }
    }

    public static final class SeekTarget {
        public final SegmentRecord segment;
        public final long offsetWithinSegmentMs;
        public final boolean exactMatch;
        public final String notice;

        public SeekTarget(SegmentRecord segment, long offsetWithinSegmentMs, boolean exactMatch, String notice) {
            this.segment = segment;
            this.offsetWithinSegmentMs = Math.max(0L, offsetWithinSegmentMs);
            this.exactMatch = exactMatch;
            this.notice = notice != null ? notice : "";
        }
    }

    public static final class DayTimeline {
        public final String cameraId;
        public final long dayStartMs;
        public final long dayEndMs;
        public final List<TimelineBlock> blocks;
        public final List<BookmarkRecord> bookmarks;
        public final long totalRecordedMs;
        public final int interruptionCount;

        public DayTimeline(String cameraId, long dayStartMs, long dayEndMs,
                           List<TimelineBlock> blocks, List<BookmarkRecord> bookmarks,
                           long totalRecordedMs, int interruptionCount) {
            this.cameraId = cameraId;
            this.dayStartMs = dayStartMs;
            this.dayEndMs = dayEndMs;
            this.blocks = blocks;
            this.bookmarks = bookmarks;
            this.totalRecordedMs = totalRecordedMs;
            this.interruptionCount = interruptionCount;
        }
    }

    /** Gaps >= 3 seconds between consecutive segments are marked honestly as interruptions/gaps. */
    private static final long GAP_THRESHOLD_MS = 3_000L;

    public static long startOfDayMs(long anyTimestampMs, TimeZone tz) {
        Calendar c = Calendar.getInstance(tz != null ? tz : TimeZone.getDefault());
        c.setTimeInMillis(anyTimestampMs);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static DayTimeline buildDayTimeline(RecordingIndexRepository repo,
                                               String cameraId,
                                               long dayAnyMs,
                                               TimeZone tz) {
        long dayStart = startOfDayMs(dayAnyMs, tz);
        long dayEnd = dayStart + (24L * 3600_000L);
        List<SegmentRecord> raw = repo != null
                ? repo.querySegments(cameraId, dayStart, dayEnd, false, 500, 0)
                : Collections.emptyList();

        List<SegmentRecord> sorted = new ArrayList<>(raw);
        Collections.sort(sorted, Comparator.comparingLong(s -> s.startMs));

        List<TimelineBlock> blocks = new ArrayList<>();
        long totalRecMs = 0L;
        int gaps = 0;
        long prevEnd = -1L;

        for (SegmentRecord seg : sorted) {
            long sStart = Math.max(dayStart, seg.startMs);
            long sEnd = seg.endMs > seg.startMs ? Math.min(dayEnd, seg.endMs) : sStart;

            if (prevEnd > 0 && sStart - prevEnd >= GAP_THRESHOLD_MS) {
                blocks.add(new TimelineBlock(BlockType.INTERRUPTION_GAP, prevEnd, sStart, null,
                        "Sin grabación / interrupción"));
                gaps++;
            }

            BlockType bt;
            if ("UNAVAILABLE".equals(seg.integrityStatus) || "CORRUPT".equals(seg.integrityStatus)) {
                bt = BlockType.UNAVAILABLE_FILE;
            } else if (seg.protectedFlag) {
                bt = BlockType.RECORDING_PROTECTED;
            } else if (seg.mode == RecordingMode.CONTINUOUS) {
                bt = BlockType.RECORDING_CONTINUOUS;
            } else if (seg.mode == RecordingMode.SCHEDULED) {
                bt = BlockType.RECORDING_SCHEDULED;
            } else {
                bt = BlockType.RECORDING_MANUAL;
            }

            blocks.add(new TimelineBlock(bt, sStart, sEnd, seg,
                    seg.mode.labelEs + (seg.protectedFlag ? " • Protegida" : "")));
            if (bt != BlockType.UNAVAILABLE_FILE) {
                totalRecMs += Math.max(0L, sEnd - sStart);
            }
            if (sEnd > prevEnd) prevEnd = sEnd;
        }

        List<BookmarkRecord> dayBookmarks = new ArrayList<>();
        if (repo != null) {
            for (BookmarkRecord bm : repo.searchBookmarks("")) {
                if ((cameraId == null || cameraId.isEmpty() || cameraId.equals(bm.cameraId))
                        && bm.timestampMs >= dayStart && bm.timestampMs <= dayEnd) {
                    dayBookmarks.add(bm);
                }
            }
        }

        return new DayTimeline(cameraId, dayStart, dayEnd, blocks, dayBookmarks, totalRecMs, gaps);
    }

    /**
     * Resolves a user timeline tap at {@code targetTimestampMs} to the exact segment and offset,
     * or reports honestly when the timestamp falls inside a gap without recorded video.
     */
    public static SeekTarget resolveAtTimestamp(List<SegmentRecord> sortedSegments, long targetTimestampMs) {
        if (sortedSegments == null || sortedSegments.isEmpty()) {
            return new SeekTarget(null, 0L, false, "Sin grabaciones en esta fecha");
        }
        List<SegmentRecord> asc = new ArrayList<>(sortedSegments);
        Collections.sort(asc, Comparator.comparingLong(s -> s.startMs));

        SegmentRecord nextAfter = null;
        for (SegmentRecord seg : asc) {
            if ("UNAVAILABLE".equals(seg.integrityStatus) || "CORRUPT".equals(seg.integrityStatus)) continue;
            long end = seg.endMs > seg.startMs ? seg.endMs : (seg.startMs + seg.durationMs);
            if (targetTimestampMs >= seg.startMs && targetTimestampMs <= end) {
                return new SeekTarget(seg, targetTimestampMs - seg.startMs, true, "Segmento disponible");
            }
            if (seg.startMs > targetTimestampMs && nextAfter == null) {
                nextAfter = seg;
            }
        }
        if (nextAfter != null) {
            return new SeekTarget(nextAfter, 0L, false,
                    "Sin grabación en esa hora exacta; saltando al siguiente segmento disponible");
        }
        return new SeekTarget(null, 0L, false, "No hay grabaciones posteriores a esa hora");
    }

    /**
     * Builds an approximate shared timeline alignment for up to 4 cameras (Fase M).
     * Honestly reflects per-camera availability and clock differences without claiming frame-exact sync.
     */
    public static Map<String, SeekTarget> alignMultiCameraReference(RecordingIndexRepository repo,
                                                                    List<String> cameraIds,
                                                                    long referenceTimestampMs,
                                                                    TimeZone tz) {
        Map<String, SeekTarget> map = new LinkedHashMap<>();
        if (cameraIds == null || repo == null) return map;
        int limit = Math.min(4, cameraIds.size());
        long dayStart = startOfDayMs(referenceTimestampMs, tz);
        long dayEnd = dayStart + 24L * 3600_000L;
        for (int i = 0; i < limit; i++) {
            String cid = cameraIds.get(i);
            List<SegmentRecord> segs = repo.querySegments(cid, dayStart, dayEnd, false, 500, 0);
            map.put(cid, resolveAtTimestamp(segs, referenceTimestampMs));
        }
        return map;
    }
}
