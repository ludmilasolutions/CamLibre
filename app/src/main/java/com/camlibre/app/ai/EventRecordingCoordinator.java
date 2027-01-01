package com.camlibre.app.ai;

import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.nvr.LocalNvrEngine;
import com.camlibre.app.nvr.RecordingPolicyEngine.EnvironmentSignals;
import com.camlibre.app.nvr.RecordingState;
import com.camlibre.app.nvr.SegmentWriter;
import com.camlibre.app.nvr.ai.Mission05Contracts.DetectionEvent;
import com.camlibre.app.nvr.ai.Mission05Contracts.EventRecordingPolicy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Event-Driven Recording Coordinator with Strictly Memory-Bounded Pre-Event Ring Buffer (Mission 05 — Section 6.3).
 *
 * - Buffers encoded H.264/H.265 Access Units up to {@code maxPreEventBufferBytes} (default 2 MiB/cam),
 *   evicting oldest frames automatically so memory usage is strictly bounded.
 * - When MotionDetector fires a genuine event, flushes the pre-event buffer into LocalNvrEngine
 *   (starting at the earliest buffered keyframe), extends recording through {@code postEventWindowSeconds},
 *   merges nearby motion bursts without restarting the segment, and closes cleanly once quiet.
 */
public final class EventRecordingCoordinator {

    public static final long DEFAULT_MAX_PRE_EVENT_BYTES = 2L * 1024L * 1024L; // 2 MiB strict cap per camera

    public static final class BufferedFrame {
        public final byte[] data;
        public final boolean isHevc;
        public final boolean isKeyFrame;
        public final long ptsUs;
        public final long wallMs;

        public BufferedFrame(byte[] data, boolean isHevc, boolean isKeyFrame, long ptsUs, long wallMs) {
            this.data = data;
            this.isHevc = isHevc;
            this.isKeyFrame = isKeyFrame;
            this.ptsUs = ptsUs;
            this.wallMs = wallMs;
        }
    }

    private static final class RingBuffer {
        final Deque<BufferedFrame> frames = new ArrayDeque<>();
        long currentBytes = 0L;
    }

    private final LocalNvrEngine nvrEngine;
    private final long maxPreEventBytesPerCam;
    private final Map<String, RingBuffer> preEventBuffers = new ConcurrentHashMap<>();
    private final Map<String, Long> postEventDeadlineMs = new ConcurrentHashMap<>();
    private final List<DetectionEvent> recordedEventsLog = new ArrayList<>();

    public EventRecordingCoordinator(LocalNvrEngine nvrEngine, long maxPreEventBytesPerCam) {
        this.nvrEngine = nvrEngine;
        this.maxPreEventBytesPerCam = Math.max(64L * 1024L, maxPreEventBytesPerCam);
    }

    /** Appends an encoded frame to the camera's strictly bounded pre-event ring buffer. */
    public synchronized void bufferPreEventFrame(String cameraId, byte[] annexB, boolean isHevc,
                                                 boolean isKeyFrame, long ptsUs, long wallMs,
                                                 int maxSecondsWindow) {
        if (cameraId == null || annexB == null || annexB.length == 0) return;
        RingBuffer rb = preEventBuffers.computeIfAbsent(cameraId, k -> new RingBuffer());
        rb.frames.addLast(new BufferedFrame(annexB, isHevc, isKeyFrame, ptsUs, wallMs));
        rb.currentBytes += annexB.length;

        long cutoffMs = wallMs - (Math.max(1, maxSecondsWindow) * 1000L);
        while (!rb.frames.isEmpty() && (rb.currentBytes > maxPreEventBytesPerCam || rb.frames.peekFirst().wallMs < cutoffMs)) {
            BufferedFrame dropped = rb.frames.removeFirst();
            rb.currentBytes -= dropped.data.length;
        }
    }

    public synchronized long getBufferedBytes(String cameraId) {
        RingBuffer rb = preEventBuffers.get(cameraId);
        return rb != null ? rb.currentBytes : 0L;
    }

    /**
     * Triggers or extends event-driven recording in LocalNvrEngine upon a real DetectionEvent,
     * flushing the buffered pre-event frames into the MP4 segment.
     */
    public synchronized boolean onRealMotionEvent(CameraProfile camera,
                                                  DetectionEvent event,
                                                  EventRecordingPolicy policy,
                                                  EnvironmentSignals env,
                                                  SegmentWriter.MuxerSink optionalSink) {
        if (camera == null || event == null || policy == null || !policy.enabled || nvrEngine == null) {
            return false;
        }
        long deadline = event.timestampMs + (policy.postEventWindowSeconds * 1000L);
        postEventDeadlineMs.put(camera.id, deadline);
        recordedEventsLog.add(event);

        if (!nvrEngine.isRecording(camera.id)) {
            nvrEngine.startRecordingSession(camera, true, false, env, optionalSink, "", event.timestampMs);
            // Flush pre-event ring buffer starting from earliest keyframe
            RingBuffer rb = preEventBuffers.get(camera.id);
            if (rb != null) {
                boolean seenKey = false;
                for (BufferedFrame bf : rb.frames) {
                    if (bf.isKeyFrame) seenKey = true;
                    if (seenKey) {
                        nvrEngine.feedEncodedVideo(camera.id, bf.data, bf.isHevc, bf.ptsUs, bf.wallMs);
                    }
                }
                rb.frames.clear();
                rb.currentBytes = 0L;
            }
        }
        return nvrEngine.isRecording(camera.id);
    }

    /**
     * Checks whether any event-driven recording has passed its post-event quiet window
     * and stops/finalizes it atomically.
     */
    public synchronized int tickPostEventExpirations(long nowMs) {
        int stopped = 0;
        List<String> expired = new ArrayList<>();
        for (Map.Entry<String, Long> e : postEventDeadlineMs.entrySet()) {
            if (nowMs >= e.getValue()) expired.add(e.getKey());
        }
        for (String camId : expired) {
            postEventDeadlineMs.remove(camId);
            if (nvrEngine.isRecording(camId)) {
                nvrEngine.stopRecordingSession(camId, RecordingState.TerminationReason.SCHEDULE_ENDED, nowMs);
                stopped++;
            }
        }
        return stopped;
    }

    public synchronized List<DetectionEvent> getRecordedEvents() {
        return new ArrayList<>(recordedEventsLog);
    }
}
