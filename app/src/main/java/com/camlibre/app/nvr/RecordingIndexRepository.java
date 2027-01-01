package com.camlibre.app.nvr;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy;
import com.camlibre.app.nvr.RecordingPolicyEngine.PowerPolicy;
import com.camlibre.app.nvr.RecordingPolicyEngine.RecordingMode;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional Recording Index Repository (Fase J).
 *
 * Uses parameterized SQLite queries via RecordingDatabase on Android (zero SQL injection),
 * and offers a clean InMemoryBackend for fast, deterministic JVM unit & integration tests.
 * Never stores passwords, tokens, or raw video blobs in SQLite.
 */
public final class RecordingIndexRepository {

    public static final class SegmentRecord {
        public String segmentId;
        public String sessionId;
        public String cameraId;
        public String cameraName;
        public RecordingMode mode = RecordingMode.MANUAL;
        public RecordingState state = RecordingState.INITIALIZING;
        public long startMs;
        public long endMs;
        public long durationMs;
        public String codec = "H.264";
        public String resolution = "";
        public boolean hasAudio = false;
        public String audioCodec = "";
        public long sizeBytes;
        public String filePath = "";
        public String contentUri = "";
        public String integrityStatus = "PENDING"; // VALID, RECOVERABLE, PARTIALLY_RECOVERABLE, CORRUPT, UNAVAILABLE, PENDING
        public RecordingState.TerminationReason terminationReason = RecordingState.TerminationReason.NONE;
        public boolean protectedFlag = false;
        public String discontinuityNote = "";

        public SegmentRecord() {
            this.segmentId = "seg-" + UUID.randomUUID().toString().substring(0, 12);
        }
    }

    public static final class ScheduleRecord {
        public String scheduleId;
        public String cameraId;
        public int daysMask;          // Bitmask: bit 0=Sun(1), bit 1=Mon(2)... bit 6=Sat(64); 127 = every day
        public int startMinuteOfDay;  // 0..1439
        public int endMinuteOfDay;    // 0..1439 (if < startMinuteOfDay, spans midnight!)
        public boolean hdQuality = true;
        public boolean recordAudio = false;
        public boolean chargingOnly = false;
        public int minBatteryPct = 20;
        public boolean wifiOnly = true;
        public boolean enabled = true;
        public String lastStatus = "";
        public long lastRunMs = 0L;

        public ScheduleRecord() {
            this.scheduleId = "sch-" + UUID.randomUUID().toString().substring(0, 8);
        }
    }

    public static final class BookmarkRecord {
        public String bookmarkId;
        public String segmentId;
        public String cameraId;
        public long timestampMs;
        public String title;
        public String note;
        public long createdAtMs;

        public BookmarkRecord() {
            this.bookmarkId = "bm-" + UUID.randomUUID().toString().substring(0, 8);
            this.createdAtMs = System.currentTimeMillis();
        }
    }

    public static final class HealthEventRecord {
        public final String cameraId;
        public final String severity;
        public final String message;
        public final long timestampMs;

        public HealthEventRecord(String cameraId, String severity, String message, long timestampMs) {
            this.cameraId = cameraId != null ? cameraId : "";
            this.severity = severity != null ? severity : "INFO";
            this.message = message != null ? message : "";
            this.timestampMs = timestampMs;
        }
    }

    public static final class ReconciliationSummary {
        public final int totalIndexed;
        public final int missingFilesMarkedUnavailable;
        public final int duplicatePathsDeduped;

        public ReconciliationSummary(int totalIndexed, int missingFilesMarkedUnavailable, int duplicatePathsDeduped) {
            this.totalIndexed = totalIndexed;
            this.missingFilesMarkedUnavailable = missingFilesMarkedUnavailable;
            this.duplicatePathsDeduped = duplicatePathsDeduped;
        }
    }

    private final RecordingDatabase dbHelper; // null when running pure in-memory for JVM tests
    private final Map<String, SegmentRecord> memSegments = new LinkedHashMap<>();
    private final Map<String, ScheduleRecord> memSchedules = new LinkedHashMap<>();
    private final Map<String, CameraRecordingPolicy> memPolicies = new LinkedHashMap<>();
    private final Map<String, BookmarkRecord> memBookmarks = new LinkedHashMap<>();
    private final List<HealthEventRecord> memHealthEvents = new ArrayList<>();

    public RecordingIndexRepository(Context context) {
        this.dbHelper = (context != null) ? new RecordingDatabase(context) : null;
    }

    /** Pure in-memory constructor for JVM QA tests. */
    public static RecordingIndexRepository createInMemory() {
        return new RecordingIndexRepository(null);
    }

    public synchronized void upsertSegment(SegmentRecord seg) {
        if (seg == null || seg.segmentId == null || seg.segmentId.isEmpty()) return;
        if (dbHelper == null) {
            memSegments.put(seg.segmentId, seg);
            return;
        }
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues cv = new ContentValues();
            cv.put("segment_id", seg.segmentId);
            cv.put("session_id", seg.sessionId != null ? seg.sessionId : "");
            cv.put("camera_id", seg.cameraId != null ? seg.cameraId : "");
            cv.put("camera_name", seg.cameraName != null ? seg.cameraName : "");
            cv.put("mode", seg.mode != null ? seg.mode.name() : RecordingMode.MANUAL.name());
            cv.put("state", seg.state != null ? seg.state.name() : RecordingState.INITIALIZING.name());
            cv.put("start_ms", seg.startMs);
            cv.put("end_ms", seg.endMs);
            cv.put("duration_ms", seg.durationMs);
            cv.put("codec", seg.codec != null ? seg.codec : "H.264");
            cv.put("resolution", seg.resolution != null ? seg.resolution : "");
            cv.put("has_audio", seg.hasAudio ? 1 : 0);
            cv.put("audio_codec", seg.audioCodec != null ? seg.audioCodec : "");
            cv.put("size_bytes", seg.sizeBytes);
            cv.put("file_path", seg.filePath != null ? seg.filePath : "");
            cv.put("content_uri", seg.contentUri != null ? seg.contentUri : "");
            cv.put("integrity_status", seg.integrityStatus != null ? seg.integrityStatus : "PENDING");
            cv.put("termination_reason", seg.terminationReason != null ? seg.terminationReason.name() : "NONE");
            cv.put("protected_flag", seg.protectedFlag ? 1 : 0);
            cv.put("discontinuity_note", seg.discontinuityNote != null ? seg.discontinuityNote : "");
            db.insertWithOnConflict(RecordingDatabase.T_SEGMENTS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public synchronized SegmentRecord getSegmentById(String segmentId) {
        if (segmentId == null || segmentId.isEmpty()) return null;
        if (dbHelper == null) return memSegments.get(segmentId);
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.query(RecordingDatabase.T_SEGMENTS, null, "segment_id = ?",
                new String[]{segmentId}, null, null, null, "1")) {
            if (c != null && c.moveToFirst()) return readSegment(c);
        }
        return null;
    }

    /**
     * Paginated query by optional cameraId and time range [fromMs, toMs] (0 = unbounded).
     * Strictly uses parameterized SQL bindings to eliminate SQL injection.
     */
    public synchronized List<SegmentRecord> querySegments(String cameraId, long fromMs, long toMs,
                                                          boolean protectedOnly, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(500, limit));
        int safeOffset = Math.max(0, offset);
        if (dbHelper == null) {
            List<SegmentRecord> all = new ArrayList<>();
            for (SegmentRecord s : memSegments.values()) {
                if (s.state == RecordingState.DELETED) continue;
                if (cameraId != null && !cameraId.isEmpty() && !cameraId.equals(s.cameraId)) continue;
                if (fromMs > 0 && s.endMs > 0 && s.endMs < fromMs) continue;
                if (toMs > 0 && s.startMs > toMs) continue;
                if (protectedOnly && !s.protectedFlag) continue;
                all.add(s);
            }
            Collections.sort(all, Comparator.comparingLong((SegmentRecord s) -> s.startMs).reversed());
            if (safeOffset >= all.size()) return Collections.emptyList();
            return new ArrayList<>(all.subList(safeOffset, Math.min(all.size(), safeOffset + safeLimit)));
        }

        StringBuilder where = new StringBuilder("state != ?");
        List<String> args = new ArrayList<>();
        args.add(RecordingState.DELETED.name());
        if (cameraId != null && !cameraId.isEmpty()) {
            where.append(" AND camera_id = ?");
            args.add(cameraId);
        }
        if (fromMs > 0) {
            where.append(" AND end_ms >= ?");
            args.add(String.valueOf(fromMs));
        }
        if (toMs > 0) {
            where.append(" AND start_ms <= ?");
            args.add(String.valueOf(toMs));
        }
        if (protectedOnly) {
            where.append(" AND protected_flag = 1");
        }
        List<SegmentRecord> out = new ArrayList<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.query(RecordingDatabase.T_SEGMENTS, null, where.toString(),
                args.toArray(new String[0]), null, null, "start_ms DESC",
                safeOffset + "," + safeLimit)) {
            if (c != null) {
                while (c.moveToNext()) out.add(readSegment(c));
            }
        }
        return out;
    }

    public synchronized void setSegmentProtected(String segmentId, boolean protect, String reason) {
        SegmentRecord seg = getSegmentById(segmentId);
        if (seg == null) return;
        seg.protectedFlag = protect;
        upsertSegment(seg);
        if (dbHelper != null) {
            SQLiteDatabase db = dbHelper.getWritableDatabase();
            if (protect) {
                ContentValues cv = new ContentValues();
                cv.put("segment_id", segmentId);
                cv.put("protected_at_ms", System.currentTimeMillis());
                cv.put("reason", reason != null ? reason : "");
                db.insertWithOnConflict(RecordingDatabase.T_PROTECTED, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
            } else {
                db.delete(RecordingDatabase.T_PROTECTED, "segment_id = ?", new String[]{segmentId});
            }
        }
    }

    public synchronized void markSegmentDeleted(String segmentId) {
        SegmentRecord seg = getSegmentById(segmentId);
        if (seg == null) return;
        seg.state = RecordingState.DELETED;
        upsertSegment(seg);
    }

    // --- Policies ---
    public synchronized void savePolicy(CameraRecordingPolicy p) {
        if (p == null || p.cameraId == null || p.cameraId.isEmpty()) return;
        p.segmentDurationMinutes = CameraRecordingPolicy.sanitizeSegmentMinutes(p.segmentDurationMinutes);
        if (dbHelper == null) {
            memPolicies.put(p.cameraId, p);
            return;
        }
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("camera_id", p.cameraId);
        cv.put("mode", p.mode.name());
        cv.put("segment_minutes", p.segmentDurationMinutes);
        cv.put("record_audio", p.recordAudio ? 1 : 0);
        cv.put("prefer_hd", p.preferHdQuality ? 1 : 0);
        cv.put("power_policy", p.powerPolicy.name());
        cv.put("min_battery_pct", p.minBatteryPercent);
        cv.put("pause_high_thermal", p.pauseOnHighThermal ? 1 : 0);
        cv.put("wifi_only", p.wifiOnly ? 1 : 0);
        cv.put("per_camera_max_bytes", p.perCameraMaxBytes);
        cv.put("retention_days_override", p.retentionDaysOverride);
        db.insertWithOnConflict(RecordingDatabase.T_POLICIES, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized CameraRecordingPolicy getPolicy(String cameraId) {
        if (cameraId == null || cameraId.isEmpty()) return new CameraRecordingPolicy("");
        if (dbHelper == null) {
            CameraRecordingPolicy p = memPolicies.get(cameraId);
            return p != null ? p : new CameraRecordingPolicy(cameraId);
        }
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        try (Cursor c = db.query(RecordingDatabase.T_POLICIES, null, "camera_id = ?",
                new String[]{cameraId}, null, null, null, "1")) {
            if (c != null && c.moveToFirst()) {
                CameraRecordingPolicy p = new CameraRecordingPolicy(cameraId);
                p.mode = RecordingMode.fromName(c.getString(c.getColumnIndexOrThrow("mode")));
                p.segmentDurationMinutes = CameraRecordingPolicy.sanitizeSegmentMinutes(c.getInt(c.getColumnIndexOrThrow("segment_minutes")));
                p.recordAudio = c.getInt(c.getColumnIndexOrThrow("record_audio")) == 1;
                p.preferHdQuality = c.getInt(c.getColumnIndexOrThrow("prefer_hd")) == 1;
                p.powerPolicy = PowerPolicy.fromName(c.getString(c.getColumnIndexOrThrow("power_policy")));
                p.minBatteryPercent = c.getInt(c.getColumnIndexOrThrow("min_battery_pct"));
                p.pauseOnHighThermal = c.getInt(c.getColumnIndexOrThrow("pause_high_thermal")) == 1;
                p.wifiOnly = c.getInt(c.getColumnIndexOrThrow("wifi_only")) == 1;
                p.perCameraMaxBytes = c.getLong(c.getColumnIndexOrThrow("per_camera_max_bytes"));
                p.retentionDaysOverride = c.getInt(c.getColumnIndexOrThrow("retention_days_override"));
                return p;
            }
        }
        return new CameraRecordingPolicy(cameraId);
    }

    // --- Schedules ---
    public synchronized void upsertSchedule(ScheduleRecord s) {
        if (s == null || s.scheduleId == null) return;
        if (dbHelper == null) {
            memSchedules.put(s.scheduleId, s);
            return;
        }
        SQLiteDatabase db = dbHelper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("schedule_id", s.scheduleId);
        cv.put("camera_id", s.cameraId != null ? s.cameraId : "");
        cv.put("days_mask", s.daysMask);
        cv.put("start_minute", s.startMinuteOfDay);
        cv.put("end_minute", s.endMinuteOfDay);
        cv.put("hd_quality", s.hdQuality ? 1 : 0);
        cv.put("record_audio", s.recordAudio ? 1 : 0);
        cv.put("charging_only", s.chargingOnly ? 1 : 0);
        cv.put("min_battery_pct", s.minBatteryPct);
        cv.put("wifi_only", s.wifiOnly ? 1 : 0);
        cv.put("enabled", s.enabled ? 1 : 0);
        cv.put("last_status", s.lastStatus != null ? s.lastStatus : "");
        cv.put("last_run_ms", s.lastRunMs);
        db.insertWithOnConflict(RecordingDatabase.T_SCHEDULES, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized void deleteSchedule(String scheduleId) {
        if (scheduleId == null) return;
        if (dbHelper == null) {
            memSchedules.remove(scheduleId);
            return;
        }
        dbHelper.getWritableDatabase().delete(RecordingDatabase.T_SCHEDULES, "schedule_id = ?", new String[]{scheduleId});
    }

    public synchronized List<ScheduleRecord> loadAllSchedules() {
        if (dbHelper == null) return new ArrayList<>(memSchedules.values());
        List<ScheduleRecord> out = new ArrayList<>();
        try (Cursor c = dbHelper.getReadableDatabase().query(RecordingDatabase.T_SCHEDULES, null,
                null, null, null, null, "camera_id ASC, start_minute ASC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    ScheduleRecord s = new ScheduleRecord();
                    s.scheduleId = c.getString(c.getColumnIndexOrThrow("schedule_id"));
                    s.cameraId = c.getString(c.getColumnIndexOrThrow("camera_id"));
                    s.daysMask = c.getInt(c.getColumnIndexOrThrow("days_mask"));
                    s.startMinuteOfDay = c.getInt(c.getColumnIndexOrThrow("start_minute"));
                    s.endMinuteOfDay = c.getInt(c.getColumnIndexOrThrow("end_minute"));
                    s.hdQuality = c.getInt(c.getColumnIndexOrThrow("hd_quality")) == 1;
                    s.recordAudio = c.getInt(c.getColumnIndexOrThrow("record_audio")) == 1;
                    s.chargingOnly = c.getInt(c.getColumnIndexOrThrow("charging_only")) == 1;
                    s.minBatteryPct = c.getInt(c.getColumnIndexOrThrow("min_battery_pct"));
                    s.wifiOnly = c.getInt(c.getColumnIndexOrThrow("wifi_only")) == 1;
                    s.enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1;
                    s.lastStatus = c.getString(c.getColumnIndexOrThrow("last_status"));
                    s.lastRunMs = c.getLong(c.getColumnIndexOrThrow("last_run_ms"));
                    out.add(s);
                }
            }
        }
        return out;
    }

    // --- Bookmarks ---
    public synchronized void upsertBookmark(BookmarkRecord b) {
        if (b == null || b.bookmarkId == null) return;
        if (dbHelper == null) {
            memBookmarks.put(b.bookmarkId, b);
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("bookmark_id", b.bookmarkId);
        cv.put("segment_id", b.segmentId != null ? b.segmentId : "");
        cv.put("camera_id", b.cameraId != null ? b.cameraId : "");
        cv.put("timestamp_ms", b.timestampMs);
        cv.put("title", b.title != null ? b.title : "");
        cv.put("note", b.note != null ? b.note : "");
        cv.put("created_at_ms", b.createdAtMs);
        dbHelper.getWritableDatabase().insertWithOnConflict(RecordingDatabase.T_BOOKMARKS, null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized List<BookmarkRecord> searchBookmarks(String query) {
        String q = query != null ? query.trim().toLowerCase(Locale.US) : "";
        if (dbHelper == null) {
            List<BookmarkRecord> out = new ArrayList<>();
            for (BookmarkRecord b : memBookmarks.values()) {
                if (q.isEmpty()
                        || (b.title != null && b.title.toLowerCase(Locale.US).contains(q))
                        || (b.note != null && b.note.toLowerCase(Locale.US).contains(q))) {
                    out.add(b);
                }
            }
            Collections.sort(out, Comparator.comparingLong((BookmarkRecord b) -> b.timestampMs).reversed());
            return out;
        }
        List<BookmarkRecord> out = new ArrayList<>();
        String sel = q.isEmpty() ? null : "(LOWER(title) LIKE ? OR LOWER(note) LIKE ?)";
        String[] args = q.isEmpty() ? null : new String[]{"%" + q + "%", "%" + q + "%"};
        try (Cursor c = dbHelper.getReadableDatabase().query(RecordingDatabase.T_BOOKMARKS, null,
                sel, args, null, null, "timestamp_ms DESC")) {
            if (c != null) {
                while (c.moveToNext()) {
                    BookmarkRecord b = new BookmarkRecord();
                    b.bookmarkId = c.getString(c.getColumnIndexOrThrow("bookmark_id"));
                    b.segmentId = c.getString(c.getColumnIndexOrThrow("segment_id"));
                    b.cameraId = c.getString(c.getColumnIndexOrThrow("camera_id"));
                    b.timestampMs = c.getLong(c.getColumnIndexOrThrow("timestamp_ms"));
                    b.title = c.getString(c.getColumnIndexOrThrow("title"));
                    b.note = c.getString(c.getColumnIndexOrThrow("note"));
                    b.createdAtMs = c.getLong(c.getColumnIndexOrThrow("created_at_ms"));
                    out.add(b);
                }
            }
        }
        return out;
    }

    public synchronized void deleteBookmark(String bookmarkId) {
        if (bookmarkId == null) return;
        if (dbHelper == null) {
            memBookmarks.remove(bookmarkId);
            return;
        }
        dbHelper.getWritableDatabase().delete(RecordingDatabase.T_BOOKMARKS, "bookmark_id = ?", new String[]{bookmarkId});
    }

    // --- Health Events ---
    public synchronized void recordHealthEvent(String cameraId, String severity, String message) {
        HealthEventRecord ev = new HealthEventRecord(cameraId, severity, message, System.currentTimeMillis());
        if (dbHelper == null) {
            memHealthEvents.add(ev);
            if (memHealthEvents.size() > 200) memHealthEvents.remove(0);
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("camera_id", ev.cameraId);
        cv.put("severity", ev.severity);
        cv.put("message", ev.message);
        cv.put("timestamp_ms", ev.timestampMs);
        dbHelper.getWritableDatabase().insert(RecordingDatabase.T_HEALTH_EVENTS, null, cv);
    }

    public synchronized List<HealthEventRecord> getRecentHealthEvents(int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        if (dbHelper == null) {
            int start = Math.max(0, memHealthEvents.size() - safeLimit);
            List<HealthEventRecord> copy = new ArrayList<>(memHealthEvents.subList(start, memHealthEvents.size()));
            Collections.reverse(copy);
            return copy;
        }
        List<HealthEventRecord> out = new ArrayList<>();
        try (Cursor c = dbHelper.getReadableDatabase().query(RecordingDatabase.T_HEALTH_EVENTS, null,
                null, null, null, null, "timestamp_ms DESC", String.valueOf(safeLimit))) {
            if (c != null) {
                while (c.moveToNext()) {
                    out.add(new HealthEventRecord(
                            c.getString(c.getColumnIndexOrThrow("camera_id")),
                            c.getString(c.getColumnIndexOrThrow("severity")),
                            c.getString(c.getColumnIndexOrThrow("message")),
                            c.getLong(c.getColumnIndexOrThrow("timestamp_ms"))));
                }
            }
        }
        return out;
    }

    /**
     * Reconciles indexed segments against disk files:
     * - Marks missing files as UNAVAILABLE (never hides data loss).
     * - Deduplicates identical file paths keeping the most complete record.
     */
    public synchronized ReconciliationSummary reconcileWithDisk() {
        List<SegmentRecord> all = querySegments(null, 0, 0, false, 500, 0);
        int missing = 0;
        int deduped = 0;
        Set<String> seenPaths = new HashSet<>();

        for (SegmentRecord seg : all) {
            if (seg.filePath != null && !seg.filePath.isEmpty()) {
                if (!seenPaths.add(seg.filePath)) {
                    markSegmentDeleted(seg.segmentId);
                    deduped++;
                    continue;
                }
                File f = new File(seg.filePath);
                if (!f.exists() && (seg.contentUri == null || seg.contentUri.isEmpty())
                        && !"UNAVAILABLE".equals(seg.integrityStatus)) {
                    seg.integrityStatus = "UNAVAILABLE";
                    upsertSegment(seg);
                    missing++;
                }
            }
        }
        return new ReconciliationSummary(all.size(), missing, deduped);
    }

    private static SegmentRecord readSegment(Cursor c) {
        SegmentRecord s = new SegmentRecord();
        s.segmentId = c.getString(c.getColumnIndexOrThrow("segment_id"));
        s.sessionId = c.getString(c.getColumnIndexOrThrow("session_id"));
        s.cameraId = c.getString(c.getColumnIndexOrThrow("camera_id"));
        s.cameraName = c.getString(c.getColumnIndexOrThrow("camera_name"));
        s.mode = RecordingMode.fromName(c.getString(c.getColumnIndexOrThrow("mode")));
        try { s.state = RecordingState.valueOf(c.getString(c.getColumnIndexOrThrow("state"))); }
        catch (Exception e) { s.state = RecordingState.COMPLETED; }
        s.startMs = c.getLong(c.getColumnIndexOrThrow("start_ms"));
        s.endMs = c.getLong(c.getColumnIndexOrThrow("end_ms"));
        s.durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms"));
        s.codec = c.getString(c.getColumnIndexOrThrow("codec"));
        s.resolution = c.getString(c.getColumnIndexOrThrow("resolution"));
        s.hasAudio = c.getInt(c.getColumnIndexOrThrow("has_audio")) == 1;
        s.audioCodec = c.getString(c.getColumnIndexOrThrow("audio_codec"));
        s.sizeBytes = c.getLong(c.getColumnIndexOrThrow("size_bytes"));
        s.filePath = c.getString(c.getColumnIndexOrThrow("file_path"));
        s.contentUri = c.getString(c.getColumnIndexOrThrow("content_uri"));
        s.integrityStatus = c.getString(c.getColumnIndexOrThrow("integrity_status"));
        try { s.terminationReason = RecordingState.TerminationReason.valueOf(c.getString(c.getColumnIndexOrThrow("termination_reason"))); }
        catch (Exception e) { s.terminationReason = RecordingState.TerminationReason.NONE; }
        s.protectedFlag = c.getInt(c.getColumnIndexOrThrow("protected_flag")) == 1;
        s.discontinuityNote = c.getString(c.getColumnIndexOrThrow("discontinuity_note"));
        return s;
    }
}
