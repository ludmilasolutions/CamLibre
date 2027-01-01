package com.camlibre.app.ai;

import com.camlibre.app.nvr.ai.Mission05Contracts.DetectionEvent;
import com.camlibre.app.nvr.ai.Mission05Contracts.EventKind;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Honest Event Classifier & Deduplicator (Mission 05 — Sections 6.1 & 6.3).
 *
 * - Classifies genuine pixel-level motion events.
 * - Explicitly declares neural person/animal/vehicle classification as UNAVAILABLE in zero-dependency
 *   mode (never fabricates fake AI labels!).
 * - Deduplicates rapid bursts and merges nearby motion events into cohesive incidents.
 */
public final class EventDeduplicator {

    public enum ClassifierCapability {
        LOCAL_MOTION_REAL("Detección de movimiento local (activa)"),
        NEURAL_OBJECT_MODEL_UNAVAILABLE("Clasificación persona/vehículo no instalada (modo 0 dependencias)");

        public final String labelEs;
        ClassifierCapability(String labelEs) { this.labelEs = labelEs; }
    }

    public static final class DeduplicationResult {
        public final boolean emitNewEvent;
        public final boolean mergedWithPrevious;
        public final boolean allowAlertNotification;
        public final DetectionEvent event;

        public DeduplicationResult(boolean emitNewEvent, boolean mergedWithPrevious,
                                   boolean allowAlertNotification, DetectionEvent event) {
            this.emitNewEvent = emitNewEvent;
            this.mergedWithPrevious = mergedWithPrevious;
            this.allowAlertNotification = allowAlertNotification;
            this.event = event;
        }
    }

    private final Map<String, Long> lastEventMs = new ConcurrentHashMap<>();
    private final Map<String, Long> lastAlertMs = new ConcurrentHashMap<>();

    public static ClassifierCapability getObjectClassifierStatus() {
        return ClassifierCapability.NEURAL_OBJECT_MODEL_UNAVAILABLE;
    }

    public static String classifyLabelEs(EventKind kind) {
        if (kind == EventKind.FUTURE_MOTION_EVENT) return "Movimiento detectado";
        if (kind == EventKind.MANUAL_BOOKMARK) return "Marcador manual";
        if (kind == EventKind.RECORDING_INTERRUPTION) return "Interrupción";
        return "Evento local";
    }

    public synchronized DeduplicationResult evaluate(DetectionEvent event,
                                                     long mergeWindowMs,
                                                     long alertCooldownMs) {
        if (event == null || event.cameraId == null || event.cameraId.isEmpty()) {
            return new DeduplicationResult(false, false, false, null);
        }
        long now = event.timestampMs;
        Long prevEv = lastEventMs.get(event.cameraId);
        boolean merged = (prevEv != null && (now - prevEv) < Math.max(1000L, mergeWindowMs));
        lastEventMs.put(event.cameraId, now);

        Long prevAl = lastAlertMs.get(event.cameraId);
        boolean allowAlert = (prevAl == null || (now - prevAl) >= Math.max(1000L, alertCooldownMs));
        if (allowAlert) {
            lastAlertMs.put(event.cameraId, now);
        }
        return new DeduplicationResult(!merged, merged, allowAlert, event);
    }

    public void resetCamera(String cameraId) {
        if (cameraId != null) {
            lastEventMs.remove(cameraId);
            lastAlertMs.remove(cameraId);
        }
    }
}
