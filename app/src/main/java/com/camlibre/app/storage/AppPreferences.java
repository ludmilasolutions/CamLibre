package com.camlibre.app.storage;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;

/**
 * Local-only user preferences for Appearance, Playback, Privacy, and Camera Organization.
 * Uses a pluggable StorageBackend so all persistence is 100% unit-testable on desktop JVM.
 */
public class AppPreferences {

    public static final String PREFS_NAME = "camlibre_settings_v1";

    public enum ThemeMode {
        SYSTEM, DARK, LIGHT;
        public static ThemeMode fromString(String s) {
            if ("LIGHT".equalsIgnoreCase(s)) return LIGHT;
            if ("DARK".equalsIgnoreCase(s)) return DARK;
            return SYSTEM;
        }
    }

    public enum CameraViewMode {
        CARDS, COMPACT;
        public static CameraViewMode fromString(String s) {
            return "COMPACT".equalsIgnoreCase(s) ? COMPACT : CARDS;
        }
    }

    public enum SortOrder {
        FAVORITES_FIRST, NAME_ASC, LOCATION;
        public static SortOrder fromString(String s) {
            if ("NAME_ASC".equalsIgnoreCase(s)) return NAME_ASC;
            if ("LOCATION".equalsIgnoreCase(s)) return LOCATION;
            return FAVORITES_FIRST;
        }
    }

    public interface Backend {
        String getString(String key, String def);
        void putString(String key, String value);
        boolean getBoolean(String key, boolean def);
        void putBoolean(String key, boolean value);
    }

    public static final class InMemoryBackend implements Backend {
        private final Map<String, Object> map = new HashMap<>();
        @Override public String getString(String key, String def) {
            Object v = map.get(key);
            return v instanceof String ? (String) v : def;
        }
        @Override public void putString(String key, String value) { map.put(key, value); }
        @Override public boolean getBoolean(String key, boolean def) {
            Object v = map.get(key);
            return v instanceof Boolean ? (Boolean) v : def;
        }
        @Override public void putBoolean(String key, boolean value) { map.put(key, value); }
    }

    private static final class SharedPrefsBackend implements Backend {
        private final SharedPreferences prefs;
        SharedPrefsBackend(Context ctx) {
            this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
        @Override public String getString(String key, String def) { return prefs.getString(key, def); }
        @Override public void putString(String key, String value) { prefs.edit().putString(key, value).apply(); }
        @Override public boolean getBoolean(String key, boolean def) { return prefs.getBoolean(key, def); }
        @Override public void putBoolean(String key, boolean value) { prefs.edit().putBoolean(key, value).apply(); }
    }

    private static final String KEY_THEME = "theme_mode";
    private static final String KEY_VIEW_MODE = "camera_view_mode";
    private static final String KEY_SORT_ORDER = "camera_sort_order";
    private static final String KEY_REDUCED_MOTION = "reduced_motion";
    private static final String KEY_DEFAULT_HD = "default_hd_quality";
    private static final String KEY_START_MUTED = "start_audio_muted";
    private static final String KEY_AUTO_FS = "auto_fullscreen_landscape";
    private static final String KEY_KEEP_SCREEN_ON = "keep_screen_on";
    private static final String KEY_AUTO_RECONNECT = "safe_auto_reconnect";
    private static final String KEY_PREVIEWS_ENABLED = "previews_enabled";
    private static final String KEY_APP_LOCK = "app_lock_enabled";
    private static final String KEY_OPERATING_PROFILE = "operating_profile";
    private static final String KEY_CUSTOM_MAX_STREAMS = "custom_max_streams";
    private static final String KEY_CUSTOM_PREFER_SUB = "custom_prefer_sub";
    private static final String KEY_CUSTOM_SNAPSHOT_SEC = "custom_snapshot_sec";
    private static final String KEY_MONITORING_LAYOUT = "monitoring_layout";
    private static final String KEY_MONITORING_GROUP_ID = "monitoring_group_id";

    private final Backend backend;

    public AppPreferences(Context context) {
        this(new SharedPrefsBackend(context));
    }

    public AppPreferences(Backend backend) {
        this.backend = backend;
    }

    public boolean isRemoteAccessEnabled() { return backend.getBoolean("remote_access_opt_in", false); }
    public void setRemoteAccessEnabled(boolean enabled) { backend.putBoolean("remote_access_opt_in", enabled); }
    public boolean isLiveMotionEnabled() { return backend.getBoolean("live_motion_opt_in", false); }
    public void setLiveMotionEnabled(boolean enabled) { backend.putBoolean("live_motion_opt_in", enabled); }

    public ThemeMode getThemeMode() { return ThemeMode.fromString(backend.getString(KEY_THEME, "DARK")); }
    public void setThemeMode(ThemeMode mode) { backend.putString(KEY_THEME, (mode != null ? mode : ThemeMode.DARK).name()); }

    public CameraViewMode getCameraViewMode() { return CameraViewMode.fromString(backend.getString(KEY_VIEW_MODE, "CARDS")); }
    public void setCameraViewMode(CameraViewMode mode) { backend.putString(KEY_VIEW_MODE, (mode != null ? mode : CameraViewMode.CARDS).name()); }

    public SortOrder getSortOrder() { return SortOrder.fromString(backend.getString(KEY_SORT_ORDER, "FAVORITES_FIRST")); }
    public void setSortOrder(SortOrder order) { backend.putString(KEY_SORT_ORDER, (order != null ? order : SortOrder.FAVORITES_FIRST).name()); }

    public boolean isReducedMotion() { return backend.getBoolean(KEY_REDUCED_MOTION, false); }
    public void setReducedMotion(boolean v) { backend.putBoolean(KEY_REDUCED_MOTION, v); }

    public boolean isDefaultHdQuality() { return backend.getBoolean(KEY_DEFAULT_HD, true); }
    public void setDefaultHdQuality(boolean v) { backend.putBoolean(KEY_DEFAULT_HD, v); }

    public boolean isStartAudioMuted() { return backend.getBoolean(KEY_START_MUTED, true); }
    public void setStartAudioMuted(boolean v) { backend.putBoolean(KEY_START_MUTED, v); }

    public boolean isAutoFullscreenLandscape() { return backend.getBoolean(KEY_AUTO_FS, true); }
    public void setAutoFullscreenLandscape(boolean v) { backend.putBoolean(KEY_AUTO_FS, v); }

    public boolean isKeepScreenOn() { return backend.getBoolean(KEY_KEEP_SCREEN_ON, true); }
    public void setKeepScreenOn(boolean v) { backend.putBoolean(KEY_KEEP_SCREEN_ON, v); }

    public boolean isSafeAutoReconnect() { return backend.getBoolean(KEY_AUTO_RECONNECT, true); }
    public void setSafeAutoReconnect(boolean v) { backend.putBoolean(KEY_AUTO_RECONNECT, v); }

    public boolean isPreviewsEnabled() { return backend.getBoolean(KEY_PREVIEWS_ENABLED, true); }
    public void setPreviewsEnabled(boolean v) { backend.putBoolean(KEY_PREVIEWS_ENABLED, v); }

    public boolean isAppLockEnabled() { return backend.getBoolean(KEY_APP_LOCK, false); }
    public void setAppLockEnabled(boolean v) { backend.putBoolean(KEY_APP_LOCK, v); }

    public com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile getOperatingProfile() {
        return com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.fromString(
                backend.getString(KEY_OPERATING_PROFILE, "AUTO"));
    }

    public void setOperatingProfile(com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile p) {
        backend.putString(KEY_OPERATING_PROFILE,
                (p != null ? p : com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.AUTO).name());
    }

    public int getCustomMaxStreams() {
        try {
            return Math.max(1, Math.min(16, Integer.parseInt(backend.getString(KEY_CUSTOM_MAX_STREAMS, "4"))));
        } catch (Exception e) { return 4; }
    }

    public void setCustomMaxStreams(int n) {
        backend.putString(KEY_CUSTOM_MAX_STREAMS, String.valueOf(Math.max(1, Math.min(16, n))));
    }

    public boolean isCustomPreferSubStreams() { return backend.getBoolean(KEY_CUSTOM_PREFER_SUB, true); }
    public void setCustomPreferSubStreams(boolean v) { backend.putBoolean(KEY_CUSTOM_PREFER_SUB, v); }

    public int getCustomSnapshotSeconds() {
        try {
            return Math.max(5, Math.min(120, Integer.parseInt(backend.getString(KEY_CUSTOM_SNAPSHOT_SEC, "15"))));
        } catch (Exception e) { return 15; }
    }

    public void setCustomSnapshotSeconds(int sec) {
        backend.putString(KEY_CUSTOM_SNAPSHOT_SEC, String.valueOf(Math.max(5, Math.min(120, sec))));
    }

    public String getLastMonitoringLayout() { return backend.getString(KEY_MONITORING_LAYOUT, "GRID_4"); }
    public void setLastMonitoringLayout(String id) { backend.putString(KEY_MONITORING_LAYOUT, id != null ? id : "GRID_4"); }

    private static final String KEY_NVR_STORAGE_BUDGET_GB = "nvr_storage_budget_gb";
    private static final String KEY_NVR_RETENTION_MODE = "nvr_retention_mode";
    private static final String KEY_NVR_RETENTION_OPT_IN = "nvr_retention_opt_in";
    private static final String KEY_NVR_RETENTION_CUSTOM_DAYS = "nvr_retention_custom_days";
    private static final String KEY_NVR_SEGMENT_MINUTES = "nvr_default_segment_minutes";

    public String getLastMonitoringGroupId() { return backend.getString(KEY_MONITORING_GROUP_ID, ""); }
    public void setLastMonitoringGroupId(String id) { backend.putString(KEY_MONITORING_GROUP_ID, id != null ? id : ""); }

    public int getNvrStorageBudgetGb() {
        try { return Math.max(1, Math.min(256, Integer.parseInt(backend.getString(KEY_NVR_STORAGE_BUDGET_GB, "5")))); }
        catch (Exception e) { return 5; }
    }
    public void setNvrStorageBudgetGb(int gb) {
        backend.putString(KEY_NVR_STORAGE_BUDGET_GB, String.valueOf(Math.max(1, Math.min(256, gb))));
    }

    public com.camlibre.app.nvr.RetentionPolicyManager.RetentionMode getNvrRetentionMode() {
        return com.camlibre.app.nvr.RetentionPolicyManager.RetentionMode.fromName(
                backend.getString(KEY_NVR_RETENTION_MODE, "NONE"));
    }
    public void setNvrRetentionMode(com.camlibre.app.nvr.RetentionPolicyManager.RetentionMode m) {
        backend.putString(KEY_NVR_RETENTION_MODE,
                (m != null ? m : com.camlibre.app.nvr.RetentionPolicyManager.RetentionMode.NONE).name());
    }

    public boolean isNvrRetentionAutoDeleteOptIn() { return backend.getBoolean(KEY_NVR_RETENTION_OPT_IN, false); }
    public void setNvrRetentionAutoDeleteOptIn(boolean v) { backend.putBoolean(KEY_NVR_RETENTION_OPT_IN, v); }

    public int getNvrRetentionCustomDays() {
        try { return Math.max(1, Math.min(365, Integer.parseInt(backend.getString(KEY_NVR_RETENTION_CUSTOM_DAYS, "7")))); }
        catch (Exception e) { return 7; }
    }
    public void setNvrRetentionCustomDays(int days) {
        backend.putString(KEY_NVR_RETENTION_CUSTOM_DAYS, String.valueOf(Math.max(1, Math.min(365, days))));
    }

    public int getNvrDefaultSegmentMinutes() {
        try {
            return com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy.sanitizeSegmentMinutes(
                    Integer.parseInt(backend.getString(KEY_NVR_SEGMENT_MINUTES, "5")));
        } catch (Exception e) { return 5; }
    }
    public void setNvrDefaultSegmentMinutes(int mins) {
        backend.putString(KEY_NVR_SEGMENT_MINUTES,
                String.valueOf(com.camlibre.app.nvr.RecordingPolicyEngine.CameraRecordingPolicy.sanitizeSegmentMinutes(mins)));
    }
}
