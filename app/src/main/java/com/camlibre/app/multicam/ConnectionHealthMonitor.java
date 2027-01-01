package com.camlibre.app.multicam;

import com.camlibre.app.security.UrlSanitizer;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-camera real-time Connection Health Monitor (Fase H).
 * Records ONLY genuinely observed metrics (timestamps, rendered FPS, kbps, reconnects,
 * dropped frames, decoder state, sanitized error) — never fabricates estimates.
 */
public class ConnectionHealthMonitor {

    public static final long STALLED_THRESHOLD_MS = 12_000L;

    public static final class HealthSnapshot {
        public final String cameraId;
        public volatile long connectStartedAtMs;
        public volatile long firstFrameAtMs;
        public volatile long lastFrameAtMs;
        public volatile int renderedFps;
        public volatile int receivedKbps;
        public volatile long estimatedBytesReceived;
        public volatile int reconnectCount;
        public volatile int droppedFrames;
        public volatile String decoderState = "IDLE";
        public volatile String currentQuality = "HD";
        public volatile String resolution = "";
        public volatile String codec = "";
        public volatile String lastError = "";

        HealthSnapshot(String cameraId) {
            this.cameraId = cameraId;
        }

        public long getTimeToFirstFrameMs() {
            if (connectStartedAtMs <= 0 || firstFrameAtMs < connectStartedAtMs) return -1L;
            return firstFrameAtMs - connectStartedAtMs;
        }

        public long getMsSinceLastFrame(long nowMs) {
            if (lastFrameAtMs <= 0) return -1L;
            return Math.max(0L, nowMs - lastFrameAtMs);
        }

        public boolean isStalled(long nowMs) {
            return lastFrameAtMs > 0 && (nowMs - lastFrameAtMs) >= STALLED_THRESHOLD_MS;
        }
    }

    private final Map<String, HealthSnapshot> map = new ConcurrentHashMap<>();

    public HealthSnapshot getOrCreate(String cameraId) {
        return map.computeIfAbsent(cameraId, HealthSnapshot::new);
    }

    public HealthSnapshot get(String cameraId) {
        return cameraId != null ? map.get(cameraId) : null;
    }

    public void markConnectStarted(String cameraId, String quality, long nowMs) {
        HealthSnapshot h = getOrCreate(cameraId);
        h.connectStartedAtMs = nowMs;
        h.firstFrameAtMs = 0L;
        h.decoderState = "CONNECTING";
        h.currentQuality = quality != null ? quality : "HD";
        h.lastError = "";
    }

    public void markFirstFrame(String cameraId, String codec, int width, int height, long nowMs) {
        HealthSnapshot h = getOrCreate(cameraId);
        if (h.firstFrameAtMs == 0L) h.firstFrameAtMs = nowMs;
        h.lastFrameAtMs = nowMs;
        h.decoderState = "ACTIVE";
        if (codec != null) h.codec = codec;
        if (width > 0 && height > 0) h.resolution = width + "x" + height;
    }

    public void markStats(String cameraId, int fps, int kbps, String codec, int width, int height, long nowMs) {
        HealthSnapshot h = getOrCreate(cameraId);
        h.lastFrameAtMs = nowMs;
        h.renderedFps = Math.max(0, fps);
        h.receivedKbps = Math.max(0, kbps);
        h.estimatedBytesReceived += Math.max(0L, (kbps * 1000L) / 8L);
        if (codec != null && !codec.isEmpty()) h.codec = codec;
        if (width > 0 && height > 0) h.resolution = width + "x" + height;
    }

    public void markReconnect(String cameraId) {
        HealthSnapshot h = getOrCreate(cameraId);
        h.reconnectCount++;
        h.decoderState = "RECONNECTING";
    }

    public void markError(String cameraId, String errorMsg) {
        HealthSnapshot h = getOrCreate(cameraId);
        h.lastError = UrlSanitizer.sanitizeText(errorMsg != null ? errorMsg : "");
        h.decoderState = "ERROR";
    }

    public void markStopped(String cameraId, String reason) {
        HealthSnapshot h = getOrCreate(cameraId);
        h.decoderState = reason != null ? reason : "STOPPED";
    }

    public void remove(String cameraId) {
        if (cameraId != null) map.remove(cameraId);
    }

    public void clearAll() {
        map.clear();
    }

    public Map<String, HealthSnapshot> snapshotAll() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }
}
