package com.camlibre.app.resources;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;

/**
 * Thermal & Battery Protection Manager (Fase L).
 * Evaluates Android thermal status (API 29+), battery level, power save mode,
 * low memory, and background visibility to drive progressive load shedding:
 *   0=NORMAL -> 1=LIGHT -> 2=MODERATE -> 3=SEVERE -> 4=CRITICAL.
 *
 * Never overrides system thermal protections, never acquires indefinite WakeLocks,
 * and applies cooldown hysteresis before recovering.
 */
public class ThermalProtectionManager {

    public enum ProtectionLevel {
        NORMAL(0, "Normal"),
        LIGHT(1, "Carga ligera: snapshots reducidos"),
        MODERATE(2, "Protección térmica/energética moderada: sub-streams y menos cámaras activas"),
        SEVERE(3, "Protección severa: prioridad solo a la cámara principal"),
        CRITICAL(4, "Protección crítica: cámaras secundarias pausadas");

        public final int severity;
        public final String explanation;

        ProtectionLevel(int severity, String explanation) {
            this.severity = severity;
            this.explanation = explanation;
        }
    }

    public interface Listener {
        void onProtectionChanged(ProtectionLevel level, String reason);
    }

    public static final long RECOVERY_COOLDOWN_MS = 15_000L;

    private final ResourceBudgetManager budgetManager;
    private volatile ProtectionLevel currentLevel = ProtectionLevel.NORMAL;
    private volatile String currentReason = "";
    private volatile long lastEscalationAtMs = 0L;
    private volatile Listener listener;

    private PowerManager powerManager;
    private Object thermalListener; // PowerManager.OnThermalStatusChangedListener on API 29+

    public ThermalProtectionManager(ResourceBudgetManager budgetManager) {
        this.budgetManager = budgetManager;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public ProtectionLevel getCurrentLevel() {
        return currentLevel;
    }

    public String getCurrentReason() {
        return currentReason;
    }

    public void registerAndroidThermalListener(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        try {
            powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (powerManager == null) return;
            PowerManager.OnThermalStatusChangedListener l = status ->
                    evaluateSignals(status, false, -1, false, powerManager.isPowerSaveMode(), false, System.currentTimeMillis());
            powerManager.addThermalStatusListener(l);
            thermalListener = l;
        } catch (Throwable ignored) {}
    }

    public void unregisterAndroidThermalListener() {
        if (powerManager != null && thermalListener != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                powerManager.removeThermalStatusListener((PowerManager.OnThermalStatusChangedListener) thermalListener);
            } catch (Throwable ignored) {}
        }
        thermalListener = null;
    }

    /**
     * Evaluates thermal, memory, battery, power-save, and background signals with
     * immediate escalation and cooldown-gated gradual recovery.
     */
    public synchronized ProtectionLevel evaluateSignals(int androidThermalStatus,
                                                        boolean lowMemory,
                                                        int batteryPercent,
                                                        boolean charging,
                                                        boolean powerSaveMode,
                                                        boolean appBackgrounded,
                                                        long nowMs) {
        ProtectionLevel target = ProtectionLevel.NORMAL;
        String reason = "";

        if (androidThermalStatus >= 4) {
            target = ProtectionLevel.CRITICAL;
            reason = "Temperatura crítica del dispositivo";
        } else if (androidThermalStatus == 3 || lowMemory) {
            target = ProtectionLevel.SEVERE;
            reason = lowMemory ? "Memoria del sistema críticamente baja" : "Temperatura elevada del dispositivo";
        } else if (androidThermalStatus == 2 || (batteryPercent >= 0 && batteryPercent <= 12 && !charging)) {
            target = ProtectionLevel.MODERATE;
            reason = androidThermalStatus == 2 ? "Temperatura moderada detectada" : "Batería muy baja (" + batteryPercent + "%)";
        } else if (androidThermalStatus == 1 || powerSaveMode || (batteryPercent >= 0 && batteryPercent <= 20 && !charging)) {
            target = ProtectionLevel.LIGHT;
            reason = powerSaveMode ? "Modo ahorro de energía activo" : "Ahorro preventivo de temperatura/batería";
        }

        if (appBackgrounded && target.severity < ProtectionLevel.CRITICAL.severity) {
            target = ProtectionLevel.CRITICAL;
            reason = "Aplicación en segundo plano";
        }

        // Escalate immediately; recover gradually after cooldown hysteresis
        if (target.severity > currentLevel.severity) {
            currentLevel = target;
            currentReason = reason;
            lastEscalationAtMs = nowMs;
            applyToBudget(currentLevel, currentReason);
            notifyListener();
        } else if (target.severity < currentLevel.severity) {
            if (appBackgrounded || (nowMs - lastEscalationAtMs >= RECOVERY_COOLDOWN_MS)) {
                int stepped = Math.max(target.severity, currentLevel.severity - 1);
                currentLevel = fromSeverity(stepped);
                currentReason = (currentLevel == ProtectionLevel.NORMAL) ? "" : currentLevel.explanation;
                lastEscalationAtMs = nowMs;
                applyToBudget(currentLevel, currentReason);
                notifyListener();
            }
        }
        return currentLevel;
    }

    private void applyToBudget(ProtectionLevel level, String reason) {
        if (budgetManager != null) {
            budgetManager.setThermalThrottleLevel(level.severity, reason);
        }
    }

    private void notifyListener() {
        Listener l = listener;
        if (l != null) l.onProtectionChanged(currentLevel, currentReason);
    }

    private static ProtectionLevel fromSeverity(int s) {
        if (s >= 4) return ProtectionLevel.CRITICAL;
        if (s == 3) return ProtectionLevel.SEVERE;
        if (s == 2) return ProtectionLevel.MODERATE;
        if (s == 1) return ProtectionLevel.LIGHT;
        return ProtectionLevel.NORMAL;
    }
}
