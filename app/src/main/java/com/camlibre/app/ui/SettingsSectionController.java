package com.camlibre.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Environment;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.camlibre.app.R;
import com.camlibre.app.compatibility.DeviceCompatibilityEntry;
import com.camlibre.app.diagnostics.SessionDiagnostics;
import com.camlibre.app.engine.CameraEngine;
import com.camlibre.app.storage.AppPreferences;
import com.camlibre.app.storage.PreviewCacheManager;
import com.camlibre.app.storage.RecordingsRepository;
import com.camlibre.app.ui.design.AppLockManager;
import com.camlibre.app.ui.design.CamLibreComponents;
import com.camlibre.app.ui.design.ThemeManager.Palette;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Settings Center controller (Fase J):
 * Appearance, Playback, Storage, Privacy & Security, Diagnostics & Tools, and About CamLibre.
 */
public class SettingsSectionController {

    public interface HostCallbacks {
        void onThemeOrLayoutChanged(boolean recreateActivity);
    }

    private final Activity activity;
    private final Palette palette;
    private final AppPreferences prefs;
    private final PreviewCacheManager previewCache;
    private final HostCallbacks host;

    public SettingsSectionController(Activity activity, Palette palette, AppPreferences prefs,
                                     PreviewCacheManager previewCache, HostCallbacks host) {
        this.activity = activity;
        this.palette = palette;
        this.prefs = prefs;
        this.previewCache = previewCache;
        this.host = host;
    }

    public View buildView() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);

        // 1. Appearance
        root.addView(CamLibreComponents.createSettingsSectionHeader(
                activity, palette, activity.getString(R.string.settings_section_appearance)));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_theme), null,
                themeLabel(prefs.getThemeMode()),
                v -> showThemePicker()));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_camera_view), null,
                prefs.getCameraViewMode() == AppPreferences.CameraViewMode.COMPACT
                        ? activity.getString(R.string.view_compact)
                        : activity.getString(R.string.view_cards),
                v -> showViewModePicker()));
        root.addView(CamLibreComponents.createSettingsToggleRow(
                activity, palette,
                activity.getString(R.string.settings_reduced_motion),
                activity.getString(R.string.settings_reduced_motion_sub),
                prefs.isReducedMotion(),
                checked -> prefs.setReducedMotion(checked)));

        // 2. Playback
        root.addView(CamLibreComponents.createSettingsSectionHeader(
                activity, palette, activity.getString(R.string.settings_section_playback)));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_default_quality), null,
                prefs.isDefaultHdQuality() ? "HD" : "SD",
                v -> showQualityPicker()));
        root.addView(CamLibreComponents.createSettingsToggleRow(
                activity, palette,
                activity.getString(R.string.settings_initial_audio),
                activity.getString(R.string.settings_initial_audio_sub),
                prefs.isStartAudioMuted(),
                prefs::setStartAudioMuted));
        root.addView(CamLibreComponents.createSettingsToggleRow(
                activity, palette,
                activity.getString(R.string.settings_fullscreen_auto), null,
                prefs.isAutoFullscreenLandscape(),
                prefs::setAutoFullscreenLandscape));
        root.addView(CamLibreComponents.createSettingsToggleRow(
                activity, palette,
                activity.getString(R.string.settings_keep_screen_on), null,
                prefs.isKeepScreenOn(),
                prefs::setKeepScreenOn));
        root.addView(CamLibreComponents.createSettingsToggleRow(
                activity, palette,
                activity.getString(R.string.settings_auto_reconnect),
                activity.getString(R.string.settings_auto_reconnect_sub),
                prefs.isSafeAutoReconnect(),
                prefs::setSafeAutoReconnect));

        // 3. Storage
        root.addView(CamLibreComponents.createSettingsSectionHeader(
                activity, palette, activity.getString(R.string.settings_section_storage)));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_storage_location),
                activity.getString(R.string.settings_storage_location_sub),
                null, null));

        long cacheBytes = previewCache.getTotalCacheBytes();
        long freeBytes = RecordingsRepository.getAvailableDeviceBytes(activity);
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_storage_usage),
                activity.getString(R.string.settings_clear_cache_sub),
                RecordingsRepository.formatBytes(cacheBytes), null));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_storage_free), null,
                freeBytes >= 0 ? RecordingsRepository.formatBytes(freeBytes) : "-", null));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_clear_cache),
                activity.getString(R.string.settings_clear_cache_sub),
                null, v -> {
                    long freed = previewCache.clearAllCache() + RecordingsRepository.clearAppTempRecordings(activity);
                    Toast.makeText(activity,
                            activity.getString(R.string.cache_cleared, RecordingsRepository.formatBytes(freed)),
                            Toast.LENGTH_SHORT).show();
                    if (host != null) host.onThemeOrLayoutChanged(false);
                }));

        // 4. Privacy & Security
        root.addView(CamLibreComponents.createSettingsSectionHeader(
                activity, palette, activity.getString(R.string.settings_section_privacy)));
        root.addView(CamLibreComponents.createSettingsToggleRow(
                activity, palette,
                activity.getString(R.string.settings_previews_enabled),
                activity.getString(R.string.settings_previews_enabled_sub),
                prefs.isPreviewsEnabled(),
                checked -> {
                    prefs.setPreviewsEnabled(checked);
                    if (!checked) previewCache.clearAllCache();
                    if (host != null) host.onThemeOrLayoutChanged(false);
                }));
        root.addView(CamLibreComponents.createSettingsToggleRow(
                activity, palette,
                activity.getString(R.string.settings_app_lock),
                activity.getString(R.string.settings_app_lock_sub),
                prefs.isAppLockEnabled(),
                checked -> {
                    if (checked && !AppLockManager.isDeviceLockAvailable(activity)) {
                        Toast.makeText(activity, activity.getString(R.string.settings_app_lock_unavailable), Toast.LENGTH_LONG).show();
                        if (host != null) host.onThemeOrLayoutChanged(false);
                        return;
                    }
                    prefs.setAppLockEnabled(checked);
                    AppLockManager.applyRecentsPrivacyFlag(activity, checked);
                }));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_credentials_status),
                activity.getString(R.string.settings_credentials_status_sub),
                "AES-256", null));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_legacy_warning),
                activity.getString(R.string.settings_legacy_warning_sub),
                null, v -> new AlertDialog.Builder(activity)
                        .setTitle(activity.getString(R.string.settings_legacy_warning))
                        .setMessage(activity.getString(R.string.legacy_warning_body))
                        .setPositiveButton(activity.getString(R.string.action_close), null)
                        .show()));

        // 4.5. Performance & Smart Resource Manager (Fase E3 & R)
        root.addView(CamLibreComponents.createSettingsSectionHeader(
                activity, palette, activity.getString(R.string.settings_section_performance)));
        com.camlibre.app.resources.DeviceCapabilityProfiler.DeviceSnapshot devSnap =
                com.camlibre.app.resources.DeviceCapabilityProfiler.profileDevice(activity);
        com.camlibre.app.resources.DeviceCapabilityProfiler.PerformanceTier devTier =
                com.camlibre.app.resources.DeviceCapabilityProfiler.classify(devSnap);
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_operating_profile), null,
                profileLabel(prefs.getOperatingProfile()),
                v -> showOperatingProfilePicker()));
        if (prefs.getOperatingProfile() == com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.CUSTOM) {
            root.addView(CamLibreComponents.createSettingsRow(
                    activity, palette,
                    activity.getString(R.string.settings_custom_max_streams), null,
                    String.valueOf(prefs.getCustomMaxStreams()),
                    v -> showCustomStreamsPicker()));
        }
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_device_capabilities),
                devTier.label + " • RAM " + devSnap.totalRamMb + " MB • " + devSnap.cpuCores + " cores",
                devTier.name(),
                v -> new AlertDialog.Builder(activity)
                        .setTitle(activity.getString(R.string.settings_device_capabilities))
                        .setMessage(devSnap.toSanitizedSummary(devTier))
                        .setPositiveButton(activity.getString(R.string.action_close), null)
                        .show()));

        if (activity instanceof MainActivity) {
            root.addView(CamLibreComponents.createSettingsRow(activity, palette,
                    activity.getString(R.string.backup_export), null, null,
                    v -> ((MainActivity) activity).chooseConfigBackup(true)));
            root.addView(CamLibreComponents.createSettingsRow(activity, palette,
                    activity.getString(R.string.backup_import), null, null,
                    v -> ((MainActivity) activity).chooseConfigBackup(false)));
        }

        root.addView(CamLibreComponents.createSettingsToggleRow(activity, palette,
                activity.getString(R.string.remote_access_opt_in), activity.getString(R.string.remote_access_opt_in_note),
                prefs.isRemoteAccessEnabled(), prefs::setRemoteAccessEnabled));
        root.addView(CamLibreComponents.createSettingsToggleRow(activity, palette,
                activity.getString(R.string.live_motion_opt_in), activity.getString(R.string.live_motion_opt_in_note),
                prefs.isLiveMotionEnabled(), enabled -> {
                    prefs.setLiveMotionEnabled(enabled);
                    if (enabled && android.os.Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(
                            android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        activity.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 992);
                    }
                }));

        // 5. Diagnostics & Tools
        root.addView(CamLibreComponents.createSettingsSectionHeader(
                activity, palette, activity.getString(R.string.settings_section_diagnostics)));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_hw_validation_export),
                activity.getString(R.string.settings_hw_validation_export_sub),
                null, v -> {
                    com.camlibre.app.nvr.LocalNvrEngine nvr = com.camlibre.app.nvr.LocalNvrEngine.getInstance(activity);
                    String nvrBlock = nvr != null ? ("\n" + nvr.buildSanitizedNvrDiagnosticSummary()) : "";
                    String report = "=== CAMLIBRE HARDWARE VALIDATION REPORT 3.0 (SANITIZADO) ===\n"
                            + "Versión CamLibre: " + SessionDiagnostics.APP_VERSION + " (build 11)\n"
                            + devSnap.toSanitizedSummary(devTier) + "\n"
                            + "Perfil operativo: " + prefs.getOperatingProfile().name() + "\n"
                            + "Sesiones activas: " + CameraEngine.getInstance().getConnectionManager().getActiveSessionCount() + "\n"
                            + "App Lock: " + prefs.isAppLockEnabled() + " | Vistas previas: " + prefs.isPreviewsEnabled() + "\n"
                            + "Tema: " + prefs.getThemeMode() + " | Animaciones reducidas: " + prefs.isReducedMotion() + "\n"
                            + nvrBlock + "\n"
                            + "Nota: Informe 100% local, sin contraseñas, tokens, imágenes privadas ni grabaciones.";
                    CamLibreComponents.showDiagnosticPanel(activity, report);
                }));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_compatibility),
                activity.getString(R.string.settings_compatibility_sub),
                "21", v -> showCompatibilityRegistryDialog()));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_protocols_status),
                activity.getString(R.string.settings_protocols_status_sub),
                "OK", null));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_export_diag),
                activity.getString(R.string.settings_export_diag_sub),
                null, v -> {
                    SessionDiagnostics d = new SessionDiagnostics();
                    d.reset("APP_OVERVIEW");
                    d.setConnectionState("App settings summary");
                    d.logEvent("Theme=" + prefs.getThemeMode() + ", Profile=" + prefs.getOperatingProfile()
                            + ", AppLock=" + prefs.isAppLockEnabled() + ", Previews=" + prefs.isPreviewsEnabled());
                    CamLibreComponents.showDiagnosticPanel(activity, d.buildSanitizedReport(Build.VERSION.SDK_INT));
                }));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_ceshi_tool),
                activity.getString(R.string.settings_ceshi_tool_sub),
                null, v -> exportCeshiIni()));

        // 6. About CamLibre
        root.addView(CamLibreComponents.createSettingsSectionHeader(
                activity, palette, activity.getString(R.string.settings_section_about)));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_version),
                "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
                "v" + SessionDiagnostics.APP_VERSION, null));
        root.addView(CamLibreComponents.createSettingsRow(
                activity, palette,
                activity.getString(R.string.settings_about_details), null, null,
                v -> new AlertDialog.Builder(activity)
                        .setTitle(activity.getString(R.string.app_name))
                        .setMessage(activity.getString(R.string.about_body, SessionDiagnostics.APP_VERSION, 6))
                        .setPositiveButton(activity.getString(R.string.action_close), null)
                        .show()));

        return root;
    }

    private String themeLabel(AppPreferences.ThemeMode mode) {
        if (mode == AppPreferences.ThemeMode.LIGHT) return activity.getString(R.string.theme_light);
        if (mode == AppPreferences.ThemeMode.DARK) return activity.getString(R.string.theme_dark);
        return activity.getString(R.string.theme_system);
    }

    private void showThemePicker() {
        String[] labels = {
                activity.getString(R.string.theme_system),
                activity.getString(R.string.theme_dark),
                activity.getString(R.string.theme_light)
        };
        AppPreferences.ThemeMode[] modes = {
                AppPreferences.ThemeMode.SYSTEM,
                AppPreferences.ThemeMode.DARK,
                AppPreferences.ThemeMode.LIGHT
        };
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.settings_theme))
                .setItems(labels, (d, which) -> {
                    prefs.setThemeMode(modes[which]);
                    if (host != null) host.onThemeOrLayoutChanged(true);
                })
                .show();
    }

    private void showViewModePicker() {
        String[] labels = {
                activity.getString(R.string.view_cards),
                activity.getString(R.string.view_compact)
        };
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.settings_camera_view))
                .setItems(labels, (d, which) -> {
                    prefs.setCameraViewMode(which == 1
                            ? AppPreferences.CameraViewMode.COMPACT
                            : AppPreferences.CameraViewMode.CARDS);
                    if (host != null) host.onThemeOrLayoutChanged(false);
                })
                .show();
    }

    private void showQualityPicker() {
        String[] labels = {
                activity.getString(R.string.quality_hd),
                activity.getString(R.string.quality_sd)
        };
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.settings_default_quality))
                .setItems(labels, (d, which) -> {
                    prefs.setDefaultHdQuality(which == 0);
                    if (host != null) host.onThemeOrLayoutChanged(false);
                })
                .show();
    }

    private void showCompatibilityRegistryDialog() {
        List<DeviceCompatibilityEntry> list = CameraEngine.getInstance().getCompatibilityRegistry().getAll();
        StringBuilder sb = new StringBuilder();
        for (DeviceCompatibilityEntry e : list) {
            sb.append("• ").append(e.vendorOrPlatform)
                    .append(" [").append(e.status.name()).append("]\n  ")
                    .append(e.setupRequirements).append("\n\n");
        }
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.settings_compatibility))
                .setMessage(sb.toString())
                .setPositiveButton(activity.getString(R.string.action_close), null)
                .show();
    }

    private void exportCeshiIni() {
        try {
            File dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
            if (dir == null) dir = activity.getFilesDir();
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "ceshi.ini");
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write("[CONST_PARAM]\nrtsp=1\n".getBytes(StandardCharsets.US_ASCII));
            }
            new AlertDialog.Builder(activity)
                    .setTitle("ceshi.ini")
                    .setMessage(f.getAbsolutePath())
                    .setPositiveButton(activity.getString(R.string.action_close), null)
                    .show();
        } catch (Exception e) {
            Toast.makeText(activity, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String profileLabel(com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile profile) {
        if (profile == com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.MAX_SAVINGS) {
            return activity.getString(R.string.profile_max_savings);
        }
        if (profile == com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.BALANCED) {
            return activity.getString(R.string.profile_balanced);
        }
        if (profile == com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.HIGH_PERFORMANCE) {
            return activity.getString(R.string.profile_high_perf);
        }
        if (profile == com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.CUSTOM) {
            return activity.getString(R.string.profile_custom);
        }
        return activity.getString(R.string.profile_auto);
    }

    private void showOperatingProfilePicker() {
        com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile[] profiles = {
                com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.AUTO,
                com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.MAX_SAVINGS,
                com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.BALANCED,
                com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.HIGH_PERFORMANCE,
                com.camlibre.app.resources.ResourceBudgetManager.OperatingProfile.CUSTOM
        };
        String[] labels = new String[profiles.length];
        for (int i = 0; i < profiles.length; i++) {
            labels[i] = profileLabel(profiles[i]);
        }
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.settings_operating_profile))
                .setItems(labels, (d, which) -> {
                    prefs.setOperatingProfile(profiles[which]);
                    if (host != null) host.onThemeOrLayoutChanged(false);
                })
                .show();
    }

    private void showCustomStreamsPicker() {
        int[] options = {1, 2, 4, 6, 9, 16};
        String[] labels = new String[options.length];
        for (int i = 0; i < options.length; i++) {
            labels[i] = String.valueOf(options[i]);
        }
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.settings_custom_max_streams))
                .setItems(labels, (d, which) -> {
                    prefs.setCustomMaxStreams(options[which]);
                    if (host != null) host.onThemeOrLayoutChanged(false);
                })
                .show();
    }
}
