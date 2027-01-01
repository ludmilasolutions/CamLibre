package com.camlibre.app.nvr.ai;

import java.util.Collections;
import java.util.List;

/**
 * MISSION 05 Preparation Contracts (Fase AA).
 *
 * Extensible local event interfaces designed for future on-device AI (Mission 05).
 * Strict Mission 04 boundaries:
 * - ZERO AI models bundled or downloaded.
 * - ZERO fake motion/person/vehicle detectors.
 * - ZERO facial recognition or biometric person identification (explicitly prohibited).
 */
public final class Mission05Contracts {

    private Mission05Contracts() {}

    public enum EventKind {
        MANUAL_BOOKMARK,
        RECORDING_INTERRUPTION,
        FUTURE_MOTION_EVENT,
        FUTURE_PERSON_EVENT,
        FUTURE_VEHICLE_EVENT
    }

    public static final class DetectionEvent {
        public final String eventId;
        public final String cameraId;
        public final String segmentId;
        public final EventKind kind;
        public final long timestampMs;
        public final float confidence;
        public final String summary;

        public DetectionEvent(String eventId, String cameraId, String segmentId,
                              EventKind kind, long timestampMs, float confidence, String summary) {
            this.eventId = eventId != null ? eventId : "";
            this.cameraId = cameraId != null ? cameraId : "";
            this.segmentId = segmentId != null ? segmentId : "";
            this.kind = kind != null ? kind : EventKind.MANUAL_BOOKMARK;
            this.timestampMs = timestampMs;
            this.confidence = Math.max(0f, Math.min(1f, confidence));
            this.summary = summary != null ? summary : "";
        }
    }

    public interface RecordingEventSource {
        String getSourceId();
        boolean isDetectorImplemented();
        void startListening(String cameraId, EventListener listener);
        void stopListening(String cameraId);

        interface EventListener {
            void onEvent(DetectionEvent event);
        }
    }

    public interface EventTimelineRepository {
        void recordEvent(DetectionEvent event);
        List<DetectionEvent> queryEvents(String cameraId, long fromMs, long toMs);
    }

    public static final class EventRecordingPolicy {
        public final boolean enabled;
        public final int preEventBufferSeconds;  // Design contract for Mission 05 ring-buffer
        public final int postEventWindowSeconds;

        public EventRecordingPolicy(boolean enabled, int preEventBufferSeconds, int postEventWindowSeconds) {
            this.enabled = enabled;
            this.preEventBufferSeconds = Math.max(0, Math.min(30, preEventBufferSeconds));
            this.postEventWindowSeconds = Math.max(5, Math.min(120, postEventWindowSeconds));
        }
    }

    public interface FrameAnalysisProvider {
        String getProviderName();
        boolean supportsBiometricIdentification(); // MUST ALWAYS return false in CamLibre
        List<DetectionEvent> analyzeFrame(String cameraId, byte[] yuvOrRgbFrame, int width, int height, long timestampMs);
    }

    /** Honest no-op provider shipped in Mission 04 (never generates fake events). */
    public static final class NoOpFrameAnalysisProvider implements FrameAnalysisProvider {
        @Override public String getProviderName() { return "None (Mission 05 pending)"; }
        @Override public boolean supportsBiometricIdentification() { return false; }
        @Override public List<DetectionEvent> analyzeFrame(String cameraId, byte[] frame, int w, int h, long ts) {
            return Collections.emptyList();
        }
    }
}
