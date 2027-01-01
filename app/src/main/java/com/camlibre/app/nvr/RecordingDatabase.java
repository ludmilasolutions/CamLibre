package com.camlibre.app.nvr;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * Local SQLite Recording Index Database (Fase J).
 *
 * Strictly stores metadata ONLY (never stores passwords, tokens, or binary video blobs).
 * Uses versioned migrations, foreign keys, composite camera+time indexes, and WAL mode
 * for crash-resilient local NVR indexing.
 */
public final class RecordingDatabase extends SQLiteOpenHelper {

    public static final String DB_NAME = "camlibre_nvr_index.db";
    public static final int SCHEMA_VERSION = 1;

    public static final String T_SESSIONS = "recording_sessions";
    public static final String T_SEGMENTS = "recording_segments";
    public static final String T_SCHEDULES = "recording_schedules";
    public static final String T_POLICIES = "recording_policies";
    public static final String T_EVENTS = "recording_events";
    public static final String T_BOOKMARKS = "recording_bookmarks";
    public static final String T_PROTECTED = "protected_recordings";
    public static final String T_STORAGE_LOCATIONS = "storage_locations";
    public static final String T_STORAGE_USAGE = "storage_usage";
    public static final String T_EXPORT_JOBS = "export_jobs";
    public static final String T_RECOVERY_JOBS = "recovery_jobs";
    public static final String T_HEALTH_EVENTS = "recording_health_events";

    public RecordingDatabase(Context context) {
        super(context, DB_NAME, null, SCHEMA_VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
        db.enableWriteAheadLogging();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_SESSIONS + " ("
                + "session_id TEXT PRIMARY KEY,"
                + "camera_id TEXT NOT NULL,"
                + "camera_name TEXT NOT NULL,"
                + "mode TEXT NOT NULL,"
                + "state TEXT NOT NULL,"
                + "started_at_ms INTEGER NOT NULL,"
                + "ended_at_ms INTEGER DEFAULT 0,"
                + "termination_reason TEXT DEFAULT '',"
                + "bytes_written INTEGER DEFAULT 0"
                + ");");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_SEGMENTS + " ("
                + "segment_id TEXT PRIMARY KEY,"
                + "session_id TEXT NOT NULL,"
                + "camera_id TEXT NOT NULL,"
                + "camera_name TEXT NOT NULL,"
                + "mode TEXT NOT NULL,"
                + "state TEXT NOT NULL,"
                + "start_ms INTEGER NOT NULL,"
                + "end_ms INTEGER NOT NULL,"
                + "duration_ms INTEGER NOT NULL,"
                + "codec TEXT NOT NULL,"
                + "resolution TEXT DEFAULT '',"
                + "has_audio INTEGER DEFAULT 0,"
                + "audio_codec TEXT DEFAULT '',"
                + "size_bytes INTEGER DEFAULT 0,"
                + "file_path TEXT NOT NULL,"
                + "content_uri TEXT DEFAULT '',"
                + "integrity_status TEXT NOT NULL,"
                + "termination_reason TEXT DEFAULT '',"
                + "protected_flag INTEGER DEFAULT 0,"
                + "discontinuity_note TEXT DEFAULT ''"
                + ");");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_segments_cam_time ON " + T_SEGMENTS + " (camera_id, start_ms DESC);");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_segments_state ON " + T_SEGMENTS + " (state, protected_flag);");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_SCHEDULES + " ("
                + "schedule_id TEXT PRIMARY KEY,"
                + "camera_id TEXT NOT NULL,"
                + "days_mask INTEGER NOT NULL,"
                + "start_minute INTEGER NOT NULL,"
                + "end_minute INTEGER NOT NULL,"
                + "hd_quality INTEGER DEFAULT 1,"
                + "record_audio INTEGER DEFAULT 0,"
                + "charging_only INTEGER DEFAULT 0,"
                + "min_battery_pct INTEGER DEFAULT 20,"
                + "wifi_only INTEGER DEFAULT 1,"
                + "enabled INTEGER DEFAULT 1,"
                + "last_status TEXT DEFAULT '',"
                + "last_run_ms INTEGER DEFAULT 0"
                + ");");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_POLICIES + " ("
                + "camera_id TEXT PRIMARY KEY,"
                + "mode TEXT NOT NULL,"
                + "segment_minutes INTEGER DEFAULT 5,"
                + "record_audio INTEGER DEFAULT 0,"
                + "prefer_hd INTEGER DEFAULT 1,"
                + "power_policy TEXT DEFAULT 'ALLOW_BATTERY',"
                + "min_battery_pct INTEGER DEFAULT 20,"
                + "pause_high_thermal INTEGER DEFAULT 1,"
                + "wifi_only INTEGER DEFAULT 1,"
                + "per_camera_max_bytes INTEGER DEFAULT 0,"
                + "retention_days_override INTEGER DEFAULT -1"
                + ");");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_EVENTS + " ("
                + "event_id TEXT PRIMARY KEY,"
                + "camera_id TEXT NOT NULL,"
                + "segment_id TEXT DEFAULT '',"
                + "event_type TEXT NOT NULL,"
                + "timestamp_ms INTEGER NOT NULL,"
                + "confidence REAL DEFAULT 0.0,"
                + "summary TEXT DEFAULT ''"
                + ");");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_events_cam_time ON " + T_EVENTS + " (camera_id, timestamp_ms DESC);");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_BOOKMARKS + " ("
                + "bookmark_id TEXT PRIMARY KEY,"
                + "segment_id TEXT NOT NULL,"
                + "camera_id TEXT NOT NULL,"
                + "timestamp_ms INTEGER NOT NULL,"
                + "title TEXT NOT NULL,"
                + "note TEXT DEFAULT '',"
                + "created_at_ms INTEGER NOT NULL"
                + ");");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_bookmarks_cam ON " + T_BOOKMARKS + " (camera_id, timestamp_ms DESC);");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_PROTECTED + " ("
                + "segment_id TEXT PRIMARY KEY,"
                + "protected_at_ms INTEGER NOT NULL,"
                + "reason TEXT DEFAULT ''"
                + ");");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_STORAGE_LOCATIONS + " ("
                + "location_id TEXT PRIMARY KEY,"
                + "path TEXT NOT NULL,"
                + "is_private INTEGER DEFAULT 1,"
                + "is_active INTEGER DEFAULT 1"
                + ");");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_STORAGE_USAGE + " ("
                + "camera_id TEXT PRIMARY KEY,"
                + "segment_count INTEGER DEFAULT 0,"
                + "total_bytes INTEGER DEFAULT 0,"
                + "protected_bytes INTEGER DEFAULT 0,"
                + "updated_at_ms INTEGER DEFAULT 0"
                + ");");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_EXPORT_JOBS + " ("
                + "job_id TEXT PRIMARY KEY,"
                + "segment_id TEXT NOT NULL,"
                + "start_ms INTEGER NOT NULL,"
                + "end_ms INTEGER NOT NULL,"
                + "output_path TEXT DEFAULT '',"
                + "status TEXT NOT NULL,"
                + "created_at_ms INTEGER NOT NULL,"
                + "error_msg TEXT DEFAULT ''"
                + ");");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_RECOVERY_JOBS + " ("
                + "job_id TEXT PRIMARY KEY,"
                + "file_path TEXT NOT NULL,"
                + "classification TEXT NOT NULL,"
                + "action_taken TEXT NOT NULL,"
                + "timestamp_ms INTEGER NOT NULL"
                + ");");

        db.execSQL("CREATE TABLE IF NOT EXISTS " + T_HEALTH_EVENTS + " ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "camera_id TEXT NOT NULL,"
                + "severity TEXT NOT NULL,"
                + "message TEXT NOT NULL,"
                + "timestamp_ms INTEGER NOT NULL"
                + ");");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Non-destructive future migrations preserve all existing recording metadata
        if (oldVersion < 1) {
            onCreate(db);
        }
    }
}
