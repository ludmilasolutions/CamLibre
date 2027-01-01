package com.camlibre.app.multicam;

import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.resources.ResourceBudgetManager.ResourceBudget;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Adaptive Stream Quality Controller (Fase F).
 *
 * Rules:
 * - Uses REAL secondary sub-stream in grids ONLY when the camera actually provides one
 *   (secondaryStreamUrl or V380 HD/SD toggle). NEVER fabricates fake sub-streams.
 * - Uses MAIN stream in single-camera Focus Mode when resources permit.
 * - Enforces hysteresis cooldown (10s) to avoid rapid quality oscillation.
 * - NEVER switches quality mid-recording (preserves MP4 codec/resolution continuity!).
 */
public class AdaptiveQualityController {

    public enum StreamQuality {
        MAIN("HD"),
        SECONDARY("SD");

        public final String badge;
        StreamQuality(String badge) { this.badge = badge; }
    }

    public static final long HYSTERESIS_COOLDOWN_MS = 10_000L;

    private static final class TrackState {
        StreamQuality quality;
        long lastSwitchAtMs;
        TrackState(StreamQuality q, long ts) {
            this.quality = q;
            this.lastSwitchAtMs = ts;
        }
    }

    private final Map<String, TrackState> states = new ConcurrentHashMap<>();

    /**
     * Checks if a camera profile genuinely exposes a selectable secondary / lower-quality stream.
     */
    public static boolean hasRealSecondaryStream(CameraProfile profile) {
        if (profile == null) return false;
        if (profile.secondaryStreamUrl != null && !profile.secondaryStreamUrl.trim().isEmpty()) {
            return true;
        }
        if (CameraProfile.PROTO_V380.equals(profile.protocol)) {
            return true; // V380 protocol supports real HD/SD flag in stream login
        }
        return profile.verifiedCapabilities != null
                && (profile.verifiedCapabilities.secondaryStream || profile.verifiedCapabilities.qualitySelection);
    }

    public StreamQuality decideQuality(CameraProfile profile, boolean inMultiGrid,
                                       boolean isFocused, boolean isRecording,
                                       ResourceBudget budget, int thermalSeverity, long nowMs) {
        if (profile == null) return StreamQuality.MAIN;
        TrackState prev = states.get(profile.id);

        // Preserve active recording stream untouched to avoid muxer interruption
        if (isRecording && prev != null) {
            return prev.quality;
        }

        boolean supportsSub = hasRealSecondaryStream(profile);
        StreamQuality desired;
        if (!supportsSub) {
            desired = StreamQuality.MAIN;
        } else if (isFocused && thermalSeverity < 3) {
            desired = profile.hdQuality ? StreamQuality.MAIN : StreamQuality.SECONDARY;
        } else if (inMultiGrid && (budget == null || budget.preferSecondaryInGrid || thermalSeverity >= 1)) {
            desired = StreamQuality.SECONDARY;
        } else if (thermalSeverity >= 2) {
            desired = StreamQuality.SECONDARY;
        } else {
            desired = profile.hdQuality ? StreamQuality.MAIN : StreamQuality.SECONDARY;
        }

        if (prev == null) {
            states.put(profile.id, new TrackState(desired, nowMs));
            return desired;
        }
        if (prev.quality == desired) {
            return desired;
        }

        // Hysteresis: downgrade immediately under severe thermal stress; otherwise honor cooldown
        boolean urgentDowngrade = (desired == StreamQuality.SECONDARY && thermalSeverity >= 3);
        if (urgentDowngrade || (nowMs - prev.lastSwitchAtMs >= HYSTERESIS_COOLDOWN_MS)) {
            prev.quality = desired;
            prev.lastSwitchAtMs = nowMs;
            return desired;
        }
        return prev.quality;
    }

    public void clear(String cameraId) {
        if (cameraId != null) states.remove(cameraId);
    }

    public void clearAll() {
        states.clear();
    }
}
