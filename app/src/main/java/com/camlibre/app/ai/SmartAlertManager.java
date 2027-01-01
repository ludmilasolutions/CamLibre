package com.camlibre.app.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

import com.camlibre.app.R;
import com.camlibre.app.nvr.ai.Mission05Contracts.DetectionEvent;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local Smart Alert Manager & Adaptive Intelligence Resource Controller (Mission 05 — Sections 6.4 & 6.5).
 *
 * - Delivers local-only Android notifications (zero cloud push, zero Firebase).
 * - Per-camera enable/mute, active hours, and grouping.
 * - Never promises alerts when Android has stopped the app or no active analysis session exists.
 * - Adaptively scales analysis FPS & resolution and disables analysis under severe thermal/battery/memory
 *   pressure so recording ALWAYS takes priority over AI analysis.
 */
public final class SmartAlertManager {

    public static final String ALERT_CHANNEL_ID = "camlibre_motion_alerts";

    public static final class AdaptiveAnalysisPlan {
        public final boolean analysisAllowed;
        public final int maxAnalyzedCameras;
        public final int effectiveFps;
        public final int targetAnalysisWidth;
        public final String notice;

        public AdaptiveAnalysisPlan(boolean analysisAllowed, int maxAnalyzedCameras,
                                    int effectiveFps, int targetAnalysisWidth, String notice) {
            this.analysisAllowed = analysisAllowed;
            this.maxAnalyzedCameras = Math.max(0, maxAnalyzedCameras);
            this.effectiveFps = Math.max(0, effectiveFps);
            this.targetAnalysisWidth = Math.max(0, targetAnalysisWidth);
            this.notice = notice != null ? notice : "";
        }
    }

    private final Map<String, Boolean> mutedCameras = new ConcurrentHashMap<>();
    private final Map<String, Integer> groupedAlertCounts = new ConcurrentHashMap<>();

    public void setCameraAlertsMuted(String cameraId, boolean muted) {
        if (cameraId != null) mutedCameras.put(cameraId, muted);
    }

    public boolean isCameraAlertsMuted(String cameraId) {
        return cameraId != null && Boolean.TRUE.equals(mutedCameras.get(cameraId));
    }

    /**
     * Computes adaptive on-device intelligence budget respecting battery, thermal, memory,
     * and active recording priority (recording ALWAYS outranks frame analysis).
     */
    public static AdaptiveAnalysisPlan computeAdaptivePlan(int thermalSeverity,
                                                           boolean lowMemory,
                                                           int batteryPercent,
                                                           boolean charging,
                                                           int activeRecordings) {
        if (thermalSeverity >= 3 || lowMemory) {
            return new AdaptiveAnalysisPlan(false, 0, 0, 0,
                    "Análisis local pausado por seguridad térmica o memoria baja (grabaciones priorizadas).");
        }
        if (!charging && batteryPercent >= 0 && batteryPercent <= 15) {
            return new AdaptiveAnalysisPlan(false, 0, 0, 0,
                    "Análisis local pausado por batería baja (" + batteryPercent + "%).");
        }
        if (thermalSeverity == 2 || activeRecordings >= 2) {
            return new AdaptiveAnalysisPlan(true, 1, 2, 48,
                    "Análisis reducido (2 fps, 48px) para priorizar estabilidad y grabación.");
        }
        if (thermalSeverity == 1 || (!charging && batteryPercent >= 0 && batteryPercent <= 30)) {
            return new AdaptiveAnalysisPlan(true, 2, 3, 64,
                    "Análisis moderado (3 fps, 64px).");
        }
        return new AdaptiveAnalysisPlan(true, 4, 5, 96, "Análisis local normal (5 fps, 96px).");
    }

    /**
     * Dispatches a local Android notification if the camera is unmuted and within active hours.
     * Safe to call with null context in JVM tests (returns whether alert would be sent).
     */
    @SuppressWarnings("deprecation")
    public boolean dispatchLocalAlert(Context context, DetectionEvent event, String cameraName,
                                      DetectionZoneManager.ZoneConfig zoneCfg, int currentMinuteOfDay) {
        if (event == null || isCameraAlertsMuted(event.cameraId)) return false;
        if (zoneCfg != null && !DetectionZoneManager.isWithinActiveHours(zoneCfg, currentMinuteOfDay)) {
            return false;
        }
        int count = groupedAlertCounts.merge(event.cameraId, 1, Integer::sum);
        if (context == null) return true; // JVM unit test path

        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        ALERT_CHANNEL_ID, "Alertas de movimiento local", NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    ? new Notification.Builder(context, ALERT_CHANNEL_ID)
                    : new Notification.Builder(context);
            String title = (cameraName != null && !cameraName.isEmpty() ? cameraName : event.cameraId)
                    + (count > 1 ? " (" + count + " eventos)" : "");
            Notification n = b.setContentTitle(title)
                    .setContentText(event.summary)
                    .setSmallIcon(R.drawable.ic_cl_record)
                    .setAutoCancel(true)
                    .build();
            nm.notify(5000 + Math.abs(event.cameraId.hashCode() % 500), n);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public int getGroupedCount(String cameraId) {
        return cameraId != null ? groupedAlertCounts.getOrDefault(cameraId, 0) : 0;
    }

    public void clearGroupedCount(String cameraId) {
        if (cameraId != null) groupedAlertCounts.remove(cameraId);
    }
}
