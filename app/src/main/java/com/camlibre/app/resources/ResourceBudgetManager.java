package com.camlibre.app.resources;

import com.camlibre.app.resources.DeviceCapabilityProfiler.DeviceSnapshot;
import com.camlibre.app.resources.DeviceCapabilityProfiler.PerformanceTier;

/**
 * Smart Resource Budget Manager (Fases E2, E3 & R).
 * Computes safe budgets for concurrent active streams, hardware decoders, memory,
 * sockets, threads, recordings, and snapshot intervals across 5 operating profiles:
 * AUTO (default), MAX_SAVINGS, BALANCED, HIGH_PERFORMANCE, and CUSTOM.
 *
 * Guarantees:
 * - Even CUSTOM settings are strictly clamped to safe device ceilings.
 * - Dynamically downgrades on decoder failures, memory pressure, or thermal throttling,
 *   and recovers gradually when conditions normalize.
 */
public class ResourceBudgetManager {

    public enum OperatingProfile {
        AUTO,
        MAX_SAVINGS,
        BALANCED,
        HIGH_PERFORMANCE,
        CUSTOM;

        public static OperatingProfile fromString(String s) {
            if ("MAX_SAVINGS".equalsIgnoreCase(s)) return MAX_SAVINGS;
            if ("BALANCED".equalsIgnoreCase(s)) return BALANCED;
            if ("HIGH_PERFORMANCE".equalsIgnoreCase(s)) return HIGH_PERFORMANCE;
            if ("CUSTOM".equalsIgnoreCase(s)) return CUSTOM;
            return AUTO;
        }
    }

    /**
     * Smart Resource Manager 2.0 Priority Hierarchy (Fase T):
     * 1. Safe finalization of recordings (highest — data integrity first)
     * 2. Active manual recordings
     * 3. Authorized continuous / scheduled recordings
     * 4. Selected live camera
     * 5. Selected historical playback
     * 6. Other visible grid cameras
     * 7. Non-urgent exports
     * 8. Thumbnails & background maintenance
     */
    public enum TaskPriority {
        SAFE_FINALIZATION(1000),
        ACTIVE_MANUAL_RECORDING(900),
        AUTHORIZED_AUTO_RECORDING(800),
        SELECTED_LIVE_CAMERA(700),
        SELECTED_HISTORICAL_PLAYBACK(600),
        VISIBLE_GRID_CAMERA(400),
        NON_URGENT_EXPORT(250),
        THUMBNAIL_OR_MAINTENANCE(100);

        public final int weight;
        TaskPriority(int weight) { this.weight = weight; }
    }

    public static final class ResourceBudget {
        public final OperatingProfile profile;
        public final PerformanceTier effectiveTier;
        public final int maxActiveStreams;
        public final int maxHardwareDecoders;
        public final int maxConcurrentConnects;
        public final int maxActiveRecordings;
        public final int maxOpenSegments;
        public final int maxConcurrentExports;
        public final int maxHistoricalPlaybacks;
        public final int maxDiskWriteMbps;
        public final int maxMemoryBudgetMb;
        public final boolean preferSecondaryInGrid;
        public final int snapshotRefreshSeconds;
        public final int maxMjpegGridFps;
        public final String limitReason;

        public ResourceBudget(OperatingProfile profile, PerformanceTier effectiveTier,
                              int maxActiveStreams, int maxHardwareDecoders,
                              int maxConcurrentConnects, int maxActiveRecordings,
                              int maxMemoryBudgetMb, boolean preferSecondaryInGrid,
                              int snapshotRefreshSeconds, int maxMjpegGridFps,
                              String limitReason) {
            this(profile, effectiveTier, maxActiveStreams, maxHardwareDecoders,
                    maxConcurrentConnects, maxActiveRecordings,
                    Math.max(1, maxActiveRecordings),
                    1,
                    Math.max(1, Math.min(4, maxHardwareDecoders)),
                    Math.max(4, maxActiveRecordings * 6),
                    maxMemoryBudgetMb, preferSecondaryInGrid, snapshotRefreshSeconds, maxMjpegGridFps, limitReason);
        }

        public ResourceBudget(OperatingProfile profile, PerformanceTier effectiveTier,
                              int maxActiveStreams, int maxHardwareDecoders,
                              int maxConcurrentConnects, int maxActiveRecordings,
                              int maxOpenSegments, int maxConcurrentExports,
                              int maxHistoricalPlaybacks, int maxDiskWriteMbps,
                              int maxMemoryBudgetMb, boolean preferSecondaryInGrid,
                              int snapshotRefreshSeconds, int maxMjpegGridFps,
                              String limitReason) {
            this.profile = profile;
            this.effectiveTier = effectiveTier;
            this.maxActiveStreams = Math.max(1, maxActiveStreams);
            this.maxHardwareDecoders = Math.max(1, maxHardwareDecoders);
            this.maxConcurrentConnects = Math.max(1, maxConcurrentConnects);
            this.maxActiveRecordings = Math.max(1, maxActiveRecordings);
            this.maxOpenSegments = Math.max(1, maxOpenSegments);
            this.maxConcurrentExports = Math.max(1, maxConcurrentExports);
            this.maxHistoricalPlaybacks = Math.max(1, Math.min(4, maxHistoricalPlaybacks));
            this.maxDiskWriteMbps = Math.max(4, maxDiskWriteMbps);
            this.maxMemoryBudgetMb = Math.max(32, maxMemoryBudgetMb);
            this.preferSecondaryInGrid = preferSecondaryInGrid;
            this.snapshotRefreshSeconds = Math.max(5, snapshotRefreshSeconds);
            this.maxMjpegGridFps = Math.max(2, maxMjpegGridFps);
            this.limitReason = limitReason != null ? limitReason : "";
        }
    }

    private volatile DeviceSnapshot snapshot;
    private volatile OperatingProfile operatingProfile = OperatingProfile.AUTO;
    private volatile int customMaxStreams = 4;
    private volatile boolean customPreferSecondary = true;
    private volatile int customSnapshotSeconds = 15;

    private volatile int runtimePenaltySteps = 0; // dynamic downgrade steps on codec/memory/thermal stress
    private volatile int thermalThrottleLevel = 0; // 0..4 from ThermalProtectionManager
    private volatile String lastPenaltyReason = "";

    public ResourceBudgetManager(DeviceSnapshot initialSnapshot) {
        this.snapshot = initialSnapshot;
    }

    public synchronized void updateSnapshot(DeviceSnapshot snapshot) {
        if (snapshot != null) this.snapshot = snapshot;
    }

    public DeviceSnapshot getSnapshot() {
        return snapshot;
    }

    public synchronized void setOperatingProfile(OperatingProfile profile) {
        this.operatingProfile = profile != null ? profile : OperatingProfile.AUTO;
    }

    public OperatingProfile getOperatingProfile() {
        return operatingProfile;
    }

    public synchronized void configureCustom(int maxStreams, boolean preferSecondary, int snapshotSeconds) {
        this.customMaxStreams = Math.max(1, Math.min(16, maxStreams));
        this.customPreferSecondary = preferSecondary;
        this.customSnapshotSeconds = Math.max(5, Math.min(120, snapshotSeconds));
    }

    public synchronized void recordDecoderFailure(String reason) {
        runtimePenaltySteps = Math.min(3, runtimePenaltySteps + 1);
        lastPenaltyReason = (reason != null && !reason.isEmpty()) ? reason : "Límite de decodificador MediaCodec";
    }

    public synchronized void recordMemoryPressure() {
        runtimePenaltySteps = Math.min(3, runtimePenaltySteps + 1);
        lastPenaltyReason = "Memoria disponible baja";
    }

    public synchronized void setThermalThrottleLevel(int level, String reason) {
        this.thermalThrottleLevel = Math.max(0, Math.min(4, level));
        if (level > 0 && reason != null && !reason.isEmpty()) {
            this.lastPenaltyReason = reason;
        } else if (level == 0 && runtimePenaltySteps == 0) {
            this.lastPenaltyReason = "";
        }
    }

    /**
     * Gradual recovery step called only after sustained healthy playback.
     */
    public synchronized void recoverOneStepIfHealthy() {
        if (thermalThrottleLevel == 0 && runtimePenaltySteps > 0) {
            runtimePenaltySteps--;
            if (runtimePenaltySteps == 0) {
                lastPenaltyReason = "";
            }
        }
    }

    public int getRuntimePenaltySteps() {
        return runtimePenaltySteps;
    }

    /**
     * Computes the real-time safe resource budget respecting hardware limits,
     * operating profile, thermal severity, battery, and runtime stability penalties.
     */
    public synchronized ResourceBudget computeBudget() {
        DeviceSnapshot s = this.snapshot;
        PerformanceTier baseTier = DeviceCapabilityProfiler.classify(s);
        PerformanceTier effectiveTier = baseTier;
        for (int i = 0; i < runtimePenaltySteps; i++) {
            effectiveTier = effectiveTier.downgradeOneStep();
        }
        if (thermalThrottleLevel >= 3) {
            effectiveTier = PerformanceTier.LIMITED;
        } else if (thermalThrottleLevel == 2) {
            effectiveTier = effectiveTier.downgradeOneStep();
        }

        // Critical device safety ceiling (cannot be bypassed even by CUSTOM or HIGH_PERFORMANCE)
        int hwDecCap = s != null ? s.computeConservativeHardwareDecoderCap() : 2;
        int memStreamCap = s != null ? (int) Math.max(1, Math.min(16, s.availableRamMb / 240L)) : 2;
        int hardCeiling = Math.max(1, Math.min(16, Math.min(Math.max(hwDecCap, 2), memStreamCap)));
        if (s != null && s.lowMemory) {
            hardCeiling = 1;
        }

        // Tier conservative evaluation default
        int tierStreams;
        switch (effectiveTier) {
            case HIGH_PERFORMANCE: tierStreams = Math.min(hardCeiling, 12); break;
            case ADVANCED: tierStreams = Math.min(hardCeiling, 6); break;
            case STANDARD: tierStreams = Math.min(hardCeiling, 4); break;
            default: tierStreams = 1; break;
        }

        int targetStreams = tierStreams;
        boolean preferSub = true;
        int snapSec = 15;
        int mjpegFps = 10;
        String reason = lastPenaltyReason;

        switch (operatingProfile) {
            case MAX_SAVINGS:
                targetStreams = 1;
                preferSub = true;
                snapSec = 30;
                mjpegFps = 5;
                if (reason.isEmpty()) reason = "Perfil Ahorro Máximo";
                break;
            case BALANCED:
                targetStreams = Math.min(hardCeiling, Math.max(1, Math.min(tierStreams, 4)));
                preferSub = true;
                snapSec = 15;
                mjpegFps = 10;
                break;
            case HIGH_PERFORMANCE:
                targetStreams = Math.min(hardCeiling, Math.min(16, Math.max(tierStreams, hwDecCap)));
                preferSub = (targetStreams > 2);
                snapSec = 10;
                mjpegFps = 15;
                break;
            case CUSTOM:
                targetStreams = Math.min(hardCeiling, customMaxStreams);
                preferSub = customPreferSecondary;
                snapSec = customSnapshotSeconds;
                mjpegFps = (targetStreams <= 2) ? 15 : 8;
                if (customMaxStreams > hardCeiling && reason.isEmpty()) {
                    reason = "Limitado al tope seguro del dispositivo (" + hardCeiling + ")";
                }
                break;
            case AUTO:
            default:
                targetStreams = tierStreams;
                preferSub = (targetStreams > 1);
                snapSec = (effectiveTier == PerformanceTier.LIMITED) ? 25 : 15;
                mjpegFps = (effectiveTier == PerformanceTier.LIMITED) ? 6 : 12;
                break;
        }

        // Apply thermal & low-battery progressive clamping (safety protections are never disabled!)
        if (thermalThrottleLevel >= 4) {
            targetStreams = 1;
            preferSub = true;
            snapSec = 60;
            mjpegFps = 4;
            reason = "Protección térmica crítica";
        } else if (thermalThrottleLevel == 3) {
            targetStreams = 1;
            preferSub = true;
            snapSec = 45;
            mjpegFps = 5;
            reason = "Protección térmica severa";
        } else if (thermalThrottleLevel == 2) {
            targetStreams = Math.max(1, targetStreams / 2);
            preferSub = true;
            snapSec = Math.max(snapSec, 30);
            mjpegFps = Math.min(mjpegFps, 6);
            if (reason.isEmpty()) reason = "Reducción térmica moderada";
        } else if (thermalThrottleLevel == 1) {
            preferSub = true;
            snapSec = Math.max(snapSec, 25);
            mjpegFps = Math.min(mjpegFps, 8);
        }

        if (s != null && s.batteryPercent >= 0 && s.batteryPercent <= 15 && !s.charging) {
            targetStreams = Math.min(targetStreams, 2);
            preferSub = true;
            if (reason.isEmpty()) reason = "Batería baja (" + s.batteryPercent + "%)";
        }

        int maxHwDec = Math.max(1, Math.min(targetStreams, hwDecCap));
        int maxConnects = Math.max(1, Math.min(4, targetStreams));
        int maxRecs = (effectiveTier == PerformanceTier.LIMITED || thermalThrottleLevel >= 2) ? 1 : Math.min(2, targetStreams);
        int memMb = s != null ? Math.max(48, Math.min(512, s.memoryClassMb)) : 64;

        return new ResourceBudget(
                operatingProfile, effectiveTier, targetStreams, maxHwDec,
                maxConnects, maxRecs, memMb, preferSub, snapSec, mjpegFps, reason
        );
    }
}
