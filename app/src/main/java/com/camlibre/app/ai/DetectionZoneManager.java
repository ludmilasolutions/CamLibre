package com.camlibre.app.ai;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Detection Zone & Policy Manager (Mission 05 — Section 6.2).
 *
 * Manages per-camera Regions of Interest (ROI), Ignore Zones (normalized [0..1] coordinates),
 * sensitivity (1..100), minimum sustained motion duration, analysis cadence, active hours,
 * and alert cooldown intervals.
 */
public final class DetectionZoneManager {

    public static final class NormalizedRect {
        public final float left;
        public final float top;
        public final float right;
        public final float bottom;

        public NormalizedRect(float left, float top, float right, float bottom) {
            float l = clamp01(left);
            float t = clamp01(top);
            float r = clamp01(right);
            float b = clamp01(bottom);
            this.left = Math.min(l, r);
            this.right = Math.max(l, r);
            this.top = Math.min(t, b);
            this.bottom = Math.max(t, b);
        }

        public boolean contains(float nx, float ny) {
            return nx >= left && nx <= right && ny >= top && ny <= bottom;
        }

        private static float clamp01(float v) {
            return Math.max(0f, Math.min(1f, v));
        }
    }

    public static final class ZoneConfig {
        public final String cameraId;
        public boolean enabled = false; // Disabled by default until user enables per camera
        public int sensitivity = 55;    // 1 (least sensitive) .. 100 (most sensitive)
        public long minMotionDurationMs = 400L;
        public int targetAnalysisFps = 4;
        public long alertCooldownMs = 30_000L;
        public long eventMergeWindowMs = 15_000L;
        public int activeStartMinute = 0;   // 0..1439
        public int activeEndMinute = 1439;  // 0..1439 (same = 24h)
        public final List<NormalizedRect> roiZones = new ArrayList<>();
        public final List<NormalizedRect> ignoreZones = new ArrayList<>();

        public ZoneConfig(String cameraId) {
            this.cameraId = cameraId != null ? cameraId : "";
        }

        public int clampedSensitivity() {
            return Math.max(1, Math.min(100, sensitivity));
        }
    }

    /**
     * Returns true if normalized pixel coordinate (nx, ny) should be analyzed:
     * - Must NOT fall inside any ignoreZone.
     * - If roiZones is non-empty, must fall inside at least one roiZone.
     */
    public static boolean isPixelAnalyzed(ZoneConfig cfg, float nx, float ny) {
        if (cfg == null) return true;
        for (NormalizedRect ig : cfg.ignoreZones) {
            if (ig.contains(nx, ny)) return false;
        }
        if (cfg.roiZones.isEmpty()) return true;
        for (NormalizedRect roi : cfg.roiZones) {
            if (roi.contains(nx, ny)) return true;
        }
        return false;
    }

    public static boolean isWithinActiveHours(ZoneConfig cfg, int minuteOfDay) {
        if (cfg == null) return true;
        int m = Math.max(0, Math.min(1439, minuteOfDay));
        if (cfg.activeStartMinute == cfg.activeEndMinute) return true;
        if (cfg.activeStartMinute < cfg.activeEndMinute) {
            return m >= cfg.activeStartMinute && m <= cfg.activeEndMinute;
        }
        // Overnight schedule
        return m >= cfg.activeStartMinute || m <= cfg.activeEndMinute;
    }

    public static List<NormalizedRect> fullFrameDefault() {
        return Collections.singletonList(new NormalizedRect(0f, 0f, 1f, 1f));
    }
}
