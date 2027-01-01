package com.camlibre.app.ai;

import com.camlibre.app.ai.DetectionZoneManager.ZoneConfig;
import com.camlibre.app.nvr.ai.Mission05Contracts;
import com.camlibre.app.nvr.ai.Mission05Contracts.DetectionEvent;
import com.camlibre.app.nvr.ai.Mission05Contracts.EventKind;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Real On-Device Local Motion Detector (Mission 05 — Sections 6.1 & 6.2).
 *
 * Implements genuine pixel-level luma-compensated adaptive background differencing:
 * - Zero external dependencies, zero cloud, zero random/simulated events.
 * - Global illumination compensation: subtracts frame-wide mean brightness shift so sudden
 *   light switches, exposure adjustments, and IR-cut transitions do NOT trigger false positives.
 * - Adaptive EMA background model + per-pixel noise floor suppresses night grain and subtle foliage jitter.
 * - Enforces ROI & Ignore Zones via DetectionZoneManager.
 * - Enforces minimum sustained motion duration (minMotionDurationMs) to reject 1-frame spikes.
 * - Explicitly forbids facial recognition and biometric identification (supportsBiometricIdentification() == false).
 */
public final class MotionDetector implements Mission05Contracts.FrameAnalysisProvider {

    public static final class MotionAnalysisResult {
        public final boolean motionDetected;
        public final float changedRatio;        // 0.0..1.0 fraction of analyzed pixels with real motion
        public final float globalLumaShift;     // Mean brightness delta compensated
        public final boolean suppressedByLighting;
        public final boolean suppressedByDuration;
        public final DetectionEvent event;      // non-null only when motionDetected == true

        public MotionAnalysisResult(boolean motionDetected, float changedRatio, float globalLumaShift,
                                    boolean suppressedByLighting, boolean suppressedByDuration,
                                    DetectionEvent event) {
            this.motionDetected = motionDetected;
            this.changedRatio = changedRatio;
            this.globalLumaShift = globalLumaShift;
            this.suppressedByLighting = suppressedByLighting;
            this.suppressedByDuration = suppressedByDuration;
            this.event = event;
        }
    }

    private static final class CameraMotionState {
        float[] backgroundLuma;
        int width;
        int height;
        long motionStartedAtMs = -1L;
    }

    private final Map<String, CameraMotionState> states = new ConcurrentHashMap<>();
    private final Map<String, ZoneConfig> zoneConfigs = new ConcurrentHashMap<>();

    public void setZoneConfig(ZoneConfig config) {
        if (config != null && !config.cameraId.isEmpty()) {
            zoneConfigs.put(config.cameraId, config);
        }
    }

    public ZoneConfig getZoneConfig(String cameraId) {
        return cameraId != null ? zoneConfigs.get(cameraId) : null;
    }

    public void resetCamera(String cameraId) {
        if (cameraId != null) states.remove(cameraId);
    }

    public void resetAll() {
        states.clear();
    }

    @Override
    public String getProviderName() {
        return "CamLibre Local Adaptive Luma MotionDetector (100% On-Device)";
    }

    @Override
    public boolean supportsBiometricIdentification() {
        return false; // Permanently prohibited in CamLibre
    }

    @Override
    public List<DetectionEvent> analyzeFrame(String cameraId, byte[] lumaFrame, int width, int height, long timestampMs) {
        MotionAnalysisResult res = analyzeLumaFrame(cameraId, lumaFrame, width, height, timestampMs);
        if (res.motionDetected && res.event != null) {
            return Collections.singletonList(res.event);
        }
        return Collections.emptyList();
    }

    /**
     * Analyzes an 8-bit grayscale/luma frame (length >= width * height) with global illumination
     * compensation, adaptive background EMA, ROI/ignore masking, and duration gating.
     */
    public MotionAnalysisResult analyzeLumaFrame(String cameraId, byte[] lumaFrame,
                                                 int width, int height, long timestampMs) {
        if (cameraId == null || lumaFrame == null || width <= 0 || height <= 0
                || lumaFrame.length < width * height) {
            return new MotionAnalysisResult(false, 0f, 0f, false, false, null);
        }

        ZoneConfig cfg = zoneConfigs.get(cameraId);
        int sensitivity = cfg != null ? cfg.clampedSensitivity() : 55;
        long minDurationMs = cfg != null ? cfg.minMotionDurationMs : 400L;

        int pixels = width * height;
        CameraMotionState st = states.computeIfAbsent(cameraId, k -> new CameraMotionState());

        // First frame or resolution change: seed background model cleanly (never false-trigger on frame 0)
        if (st.backgroundLuma == null || st.width != width || st.height != height) {
            st.backgroundLuma = new float[pixels];
            for (int i = 0; i < pixels; i++) {
                st.backgroundLuma[i] = lumaFrame[i] & 0xFF;
            }
            st.width = width;
            st.height = height;
            st.motionStartedAtMs = -1L;
            return new MotionAnalysisResult(false, 0f, 0f, false, false, null);
        }

        // Step 1: Measure global brightness shift (exposure / light switch / IR-cut flip)
        double sumCur = 0.0;
        double sumBg = 0.0;
        for (int i = 0; i < pixels; i++) {
            sumCur += (lumaFrame[i] & 0xFF);
            sumBg += st.backgroundLuma[i];
        }
        float meanCur = (float) (sumCur / pixels);
        float meanBg = (float) (sumBg / pixels);
        float globalShift = meanCur - meanBg;

        // Large sudden global brightness jump (>28 luma units) -> light switch / auto-exposure:
        // adapt background rapidly and suppress false positive
        if (Math.abs(globalShift) > 28f) {
            for (int i = 0; i < pixels; i++) {
                st.backgroundLuma[i] = lumaFrame[i] & 0xFF;
            }
            st.motionStartedAtMs = -1L;
            return new MotionAnalysisResult(false, 0f, globalShift, true, false, null);
        }

        // Step 2: Per-pixel illumination-compensated difference inside active ROI (excluding Ignore Zones)
        // Higher sensitivity -> lower pixel threshold and lower changed-area ratio threshold
        float pixelDiffThreshold = 14f + ((100 - sensitivity) * 0.36f); // 14..50 luma units (filters night noise)
        float areaRatioThreshold = 0.008f + ((100 - sensitivity) * 0.0007f); // 0.8%..7.8% of analyzed area

        int analyzedCount = 0;
        int changedCount = 0;
        float alpha = 0.12f; // Adaptive EMA background learning rate

        for (int y = 0; y < height; y++) {
            float ny = (y + 0.5f) / height;
            int rowOff = y * width;
            for (int x = 0; x < width; x++) {
                int idx = rowOff + x;
                float cur = lumaFrame[idx] & 0xFF;
                float bg = st.backgroundLuma[idx];

                float nx = (x + 0.5f) / width;
                if (DetectionZoneManager.isPixelAnalyzed(cfg, nx, ny)) {
                    analyzedCount++;
                    // Subtract globalShift to ignore shadows/gentle ambient light drift
                    float compensatedDiff = Math.abs((cur - globalShift) - bg);
                    if (compensatedDiff >= pixelDiffThreshold) {
                        changedCount++;
                    }
                }
                // Slowly adapt background toward current frame
                st.backgroundLuma[idx] = bg + alpha * (cur - bg);
            }
        }

        if (analyzedCount == 0) {
            st.motionStartedAtMs = -1L;
            return new MotionAnalysisResult(false, 0f, globalShift, false, false, null);
        }

        float changedRatio = (float) changedCount / (float) analyzedCount;
        // If >80% of entire scene changed simultaneously, treat as camera shake / auto-exposure glitch
        if (changedRatio > 0.80f) {
            st.motionStartedAtMs = -1L;
            return new MotionAnalysisResult(false, changedRatio, globalShift, true, false, null);
        }

        if (changedRatio >= areaRatioThreshold) {
            if (st.motionStartedAtMs < 0L) {
                st.motionStartedAtMs = timestampMs;
            }
            long sustainedMs = Math.max(0L, timestampMs - st.motionStartedAtMs);
            if (sustainedMs < minDurationMs) {
                return new MotionAnalysisResult(false, changedRatio, globalShift, false, true, null);
            }
            float confidence = Math.min(0.99f, Math.max(0.35f, changedRatio / (areaRatioThreshold * 2.5f)));
            DetectionEvent ev = new DetectionEvent(
                    "ev-" + UUID.randomUUID().toString().substring(0, 10),
                    cameraId, "", EventKind.FUTURE_MOTION_EVENT, timestampMs, confidence,
                    String.format(java.util.Locale.US, "Movimiento local detectado (%.1f%% zona activa)", changedRatio * 100f));
            return new MotionAnalysisResult(true, changedRatio, globalShift, false, false, ev);
        } else {
            st.motionStartedAtMs = -1L;
            return new MotionAnalysisResult(false, changedRatio, globalShift, false, false, null);
        }
    }
}
