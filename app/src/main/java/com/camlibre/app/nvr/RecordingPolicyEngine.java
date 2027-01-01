package com.camlibre.app.nvr;

import java.util.Locale;

/**
 * Centralized Recording Policy Engine (Fase F & Fase U).
 * Resolves conflicts between manual, continuous, scheduled, and future event-driven
 * recording modes while enforcing battery, thermal, storage, and no-duplicate-stream rules.
 */
public final class RecordingPolicyEngine {

    public enum RecordingMode {
        DISABLED("Desactivada"),
        MANUAL("Manual"),
        CONTINUOUS("Continua"),
        SCHEDULED("Programada");

        public final String labelEs;
        RecordingMode(String labelEs) { this.labelEs = labelEs; }

        public static RecordingMode fromName(String raw) {
            if (raw == null) return MANUAL;
            try { return valueOf(raw.trim().toUpperCase(Locale.US)); }
            catch (Exception e) { return MANUAL; }
        }
    }

    public enum PowerPolicy {
        ALLOW_BATTERY("Permitir con batería"),
        CHARGING_ONLY("Solo mientras carga");

        public final String labelEs;
        PowerPolicy(String labelEs) { this.labelEs = labelEs; }

        public static PowerPolicy fromName(String raw) {
            if (raw == null) return ALLOW_BATTERY;
            try { return valueOf(raw.trim().toUpperCase(Locale.US)); }
            catch (Exception e) { return ALLOW_BATTERY; }
        }
    }

    public static final class CameraRecordingPolicy {
        public String cameraId;
        public RecordingMode mode = RecordingMode.MANUAL; // Continuous NEVER enabled globally by default
        public int segmentDurationMinutes = 5;            // Default 5 min (allowed: 1,5,10,15,30,60)
        public boolean recordAudio = false;               // Disabled by default for privacy
        public boolean preferHdQuality = true;
        public PowerPolicy powerPolicy = PowerPolicy.ALLOW_BATTERY;
        public int minBatteryPercent = 20;
        public boolean pauseOnHighThermal = true;
        public boolean wifiOnly = true;
        public long perCameraMaxBytes = 0L;               // 0 = use global storage budget
        public int retentionDaysOverride = -1;            // -1 = use global retention policy

        public CameraRecordingPolicy(String cameraId) {
            this.cameraId = cameraId != null ? cameraId : "";
        }

        public static int sanitizeSegmentMinutes(int requested) {
            int[] allowed = {1, 5, 10, 15, 30, 60};
            for (int v : allowed) {
                if (v == requested) return v;
            }
            return 5;
        }
    }

    public static final class EnvironmentSignals {
        public final boolean charging;
        public final int batteryPercent;
        public final int thermalSeverity;      // 0=NORMAL .. 4=CRITICAL
        public final boolean lowMemory;
        public final boolean unmeteredWifi;
        public final boolean hasFreeStorage;
        public final boolean explicitUserStopped;

        public EnvironmentSignals(boolean charging, int batteryPercent, int thermalSeverity,
                                  boolean lowMemory, boolean unmeteredWifi, boolean hasFreeStorage,
                                  boolean explicitUserStopped) {
            this.charging = charging;
            this.batteryPercent = batteryPercent;
            this.thermalSeverity = thermalSeverity;
            this.lowMemory = lowMemory;
            this.unmeteredWifi = unmeteredWifi;
            this.hasFreeStorage = hasFreeStorage;
            this.explicitUserStopped = explicitUserStopped;
        }
    }

    public enum ConflictAction {
        START_NEW,
        KEEP_EXISTING_NO_DUPLICATE,
        STOP_FOR_SAFETY,
        DENY_BLOCKED
    }

    public static final class PolicyDecision {
        public final ConflictAction action;
        public final RecordingMode effectiveMode;
        public final RecordingState.TerminationReason stopReason;
        public final String explanation;

        public PolicyDecision(ConflictAction action, RecordingMode effectiveMode,
                              RecordingState.TerminationReason stopReason, String explanation) {
            this.action = action;
            this.effectiveMode = effectiveMode;
            this.stopReason = stopReason;
            this.explanation = explanation;
        }
    }

    /**
     * Evaluates whether a camera may start or continue recording given its policy,
     * an active session flag, an active schedule window, manual request, and device signals.
     */
    public PolicyDecision evaluate(CameraRecordingPolicy policy,
                                   boolean alreadyRecording,
                                   RecordingMode currentActiveMode,
                                   boolean manualRequested,
                                   boolean scheduleActiveNow,
                                   EnvironmentSignals env) {
        if (policy == null) {
            return new PolicyDecision(ConflictAction.DENY_BLOCKED, RecordingMode.DISABLED,
                    RecordingState.TerminationReason.NONE, "Política de cámara no definida");
        }
        // 1. Explicit user stop ALWAYS wins immediately (never silently restart)
        if (env.explicitUserStopped && !manualRequested) {
            return new PolicyDecision(ConflictAction.STOP_FOR_SAFETY, RecordingMode.DISABLED,
                    RecordingState.TerminationReason.USER_STOPPED, "Detenida explícitamente por el usuario");
        }
        // 2. Critical storage, thermal, memory & battery safety guards
        if (!env.hasFreeStorage) {
            return new PolicyDecision(ConflictAction.STOP_FOR_SAFETY, policy.mode,
                    RecordingState.TerminationReason.STORAGE_LOW,
                    "Almacenamiento insuficiente: grabaciones pausadas para proteger archivos existentes");
        }
        if (env.thermalSeverity >= 4 || (policy.pauseOnHighThermal && env.thermalSeverity >= 3 && !manualRequested)) {
            return new PolicyDecision(ConflictAction.STOP_FOR_SAFETY, policy.mode,
                    RecordingState.TerminationReason.THERMAL_LIMIT,
                    "Temperatura elevada del dispositivo: grabación detenida por seguridad térmica");
        }
        if (env.lowMemory && !manualRequested) {
            return new PolicyDecision(ConflictAction.STOP_FOR_SAFETY, policy.mode,
                    RecordingState.TerminationReason.WRITE_ERROR,
                    "Memoria del sistema críticamente baja");
        }
        if (!manualRequested) {
            if (policy.powerPolicy == PowerPolicy.CHARGING_ONLY && !env.charging) {
                return new PolicyDecision(ConflictAction.DENY_BLOCKED, policy.mode,
                        RecordingState.TerminationReason.BATTERY_LIMIT,
                        "Omitida: configurada solo mientras carga");
            }
            if (!env.charging && env.batteryPercent >= 0 && env.batteryPercent < policy.minBatteryPercent) {
                return new PolicyDecision(ConflictAction.STOP_FOR_SAFETY, policy.mode,
                        RecordingState.TerminationReason.BATTERY_LIMIT,
                        "Pausada por batería baja (" + env.batteryPercent + "% < " + policy.minBatteryPercent + "%)");
            }
            if (policy.wifiOnly && !env.unmeteredWifi) {
                return new PolicyDecision(ConflictAction.DENY_BLOCKED, policy.mode,
                        RecordingState.TerminationReason.NETWORK_LOST,
                        "Omitida: requiere red Wi-Fi local");
            }
        }

        // 3. Determine target mode with strict conflict precedence:
        //    Manual > Active Schedule > Continuous > Disabled
        RecordingMode desired = RecordingMode.DISABLED;
        if (manualRequested) {
            desired = RecordingMode.MANUAL;
        } else if (policy.mode == RecordingMode.CONTINUOUS) {
            desired = RecordingMode.CONTINUOUS;
        } else if (policy.mode == RecordingMode.SCHEDULED && scheduleActiveNow) {
            desired = RecordingMode.SCHEDULED;
        }

        if (desired == RecordingMode.DISABLED) {
            return new PolicyDecision(ConflictAction.DENY_BLOCKED, RecordingMode.DISABLED,
                    RecordingState.TerminationReason.SCHEDULE_ENDED, "Sin grabación solicitada ni programada");
        }

        // 4. Prevent duplicate recording sessions on the exact same camera stream
        if (alreadyRecording) {
            return new PolicyDecision(ConflictAction.KEEP_EXISTING_NO_DUPLICATE,
                    manualRequested ? RecordingMode.MANUAL : (currentActiveMode != null ? currentActiveMode : desired),
                    RecordingState.TerminationReason.NONE,
                    "Reutilizando sesión de grabación activa sin duplicar stream");
        }

        return new PolicyDecision(ConflictAction.START_NEW, desired,
                RecordingState.TerminationReason.NONE, "Autorizada (" + desired.labelEs + ")");
    }
}
