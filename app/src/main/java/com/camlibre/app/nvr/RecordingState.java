package com.camlibre.app.nvr;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Atomic 11-state lifecycle for every recording session and segment (Fase H).
 * Transitions are strictly validated and idempotent to prevent race conditions
 * or premature file deletion during finalization.
 */
public enum RecordingState {
    INITIALIZING,
    WAITING_FOR_KEYFRAME,
    RECORDING,
    FINALIZING,
    VALIDATING,
    COMPLETED,
    INTERRUPTED,
    RECOVERABLE,
    FAILED,
    DELETING,
    DELETED;

    public enum TerminationReason {
        NONE("En curso"),
        USER_STOPPED("Detenida por el usuario"),
        SEGMENT_ROTATED("Rotación programada de segmento"),
        SCHEDULE_ENDED("Fin de horario programado"),
        RESOLUTION_CHANGED("Cambio de resolución en el stream"),
        CODEC_CHANGED("Cambio de codec en el stream"),
        NETWORK_LOST("Pérdida de conexión de red"),
        STORAGE_LOW("Almacenamiento insuficiente"),
        THERMAL_LIMIT("Protección térmica activa"),
        BATTERY_LIMIT("Política de batería baja"),
        APP_BACKGROUND_RESTRICTED("Restricción de segundo plano del sistema"),
        UNEXPECTED_SHUTDOWN("Cierre inesperado de la aplicación"),
        WRITE_ERROR("Error de escritura en almacenamiento"),
        NO_KEYFRAME("No se recibió keyframe válido");

        public final String labelEs;

        TerminationReason(String labelEs) {
            this.labelEs = labelEs;
        }
    }

    private static final Map<RecordingState, Set<RecordingState>> ALLOWED = new EnumMap<>(RecordingState.class);

    static {
        ALLOWED.put(INITIALIZING, EnumSet.of(WAITING_FOR_KEYFRAME, FAILED, INTERRUPTED, DELETING));
        ALLOWED.put(WAITING_FOR_KEYFRAME, EnumSet.of(RECORDING, FINALIZING, INTERRUPTED, FAILED, DELETING));
        ALLOWED.put(RECORDING, EnumSet.of(FINALIZING, INTERRUPTED, FAILED));
        ALLOWED.put(FINALIZING, EnumSet.of(VALIDATING, RECOVERABLE, FAILED, INTERRUPTED));
        ALLOWED.put(VALIDATING, EnumSet.of(COMPLETED, RECOVERABLE, FAILED));
        ALLOWED.put(INTERRUPTED, EnumSet.of(FINALIZING, VALIDATING, RECOVERABLE, FAILED, DELETING));
        ALLOWED.put(RECOVERABLE, EnumSet.of(VALIDATING, COMPLETED, FAILED, DELETING));
        ALLOWED.put(COMPLETED, EnumSet.of(DELETING));
        ALLOWED.put(FAILED, EnumSet.of(RECOVERABLE, DELETING));
        ALLOWED.put(DELETING, EnumSet.of(DELETED, COMPLETED, FAILED));
        ALLOWED.put(DELETED, Collections.emptySet());
    }

    public boolean canTransitionTo(RecordingState next) {
        if (next == null) return false;
        if (this == next) return true; // idempotent self-transition
        Set<RecordingState> set = ALLOWED.get(this);
        return set != null && set.contains(next);
    }

    public boolean isActiveRecording() {
        return this == INITIALIZING || this == WAITING_FOR_KEYFRAME || this == RECORDING || this == FINALIZING;
    }

    public boolean isProtectedFromAutoDelete() {
        return isActiveRecording() || this == VALIDATING || this == RECOVERABLE;
    }
}
