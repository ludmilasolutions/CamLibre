package com.camlibre.app.multicam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Centralized Decoder Lease Pool (Fase G).
 * Tracks active hardware/software decoder allocations per cameraId, enforces
 * ResourceBudgetManager decoder caps, prevents sharing a decoder across streams,
 * supports evicting lower-priority non-recording tiles, and stops infinite
 * create/destroy loops after consecutive codec creation failures.
 */
public class DecoderPool {

    public static final int MAX_CONSECUTIVE_FAILURES = 3;

    public static final class Lease {
        public final String cameraId;
        public final String codecMime;
        public final int priority;
        public final boolean recordingProtected;
        public final long acquiredAtMs;

        Lease(String cameraId, String codecMime, int priority, boolean recordingProtected, long acquiredAtMs) {
            this.cameraId = cameraId;
            this.codecMime = codecMime != null ? codecMime : "video/avc";
            this.priority = priority;
            this.recordingProtected = recordingProtected;
            this.acquiredAtMs = acquiredAtMs;
        }
    }

    public static final class AcquireResult {
        public final boolean granted;
        public final String evictedCameraId;
        public final String reason;

        private AcquireResult(boolean granted, String evictedCameraId, String reason) {
            this.granted = granted;
            this.evictedCameraId = evictedCameraId != null ? evictedCameraId : "";
            this.reason = reason != null ? reason : "";
        }

        public static AcquireResult ok(String evicted) { return new AcquireResult(true, evicted, ""); }
        public static AcquireResult denied(String reason) { return new AcquireResult(false, "", reason); }
    }

    private final Map<String, Lease> activeLeases = new LinkedHashMap<>();
    private final Map<String, Integer> failureCounts = new LinkedHashMap<>();
    private int maxDecoders;

    public DecoderPool(int initialMaxDecoders) {
        this.maxDecoders = Math.max(1, initialMaxDecoders);
    }

    public synchronized void setMaxDecoders(int maxDecoders) {
        this.maxDecoders = Math.max(1, maxDecoders);
    }

    public synchronized int getMaxDecoders() {
        return maxDecoders;
    }

    public synchronized int getActiveCount() {
        return activeLeases.size();
    }

    public synchronized boolean hasLease(String cameraId) {
        return cameraId != null && activeLeases.containsKey(cameraId);
    }

    public synchronized AcquireResult acquire(String cameraId, String codecMime, int priority, boolean recordingProtected) {
        if (cameraId == null || cameraId.isEmpty()) {
            return AcquireResult.denied("ID de cámara inválido");
        }
        int fails = failureCounts.getOrDefault(cameraId, 0);
        if (fails >= MAX_CONSECUTIVE_FAILURES) {
            return AcquireResult.denied("Decodificador pausado tras " + fails + " fallos consecutivos");
        }
        if (activeLeases.containsKey(cameraId)) {
            activeLeases.put(cameraId, new Lease(cameraId, codecMime, priority, recordingProtected, System.currentTimeMillis()));
            return AcquireResult.ok("");
        }
        if (activeLeases.size() < maxDecoders) {
            activeLeases.put(cameraId, new Lease(cameraId, codecMime, priority, recordingProtected, System.currentTimeMillis()));
            return AcquireResult.ok("");
        }
        // Pool full: check if a strictly lower-priority non-recording lease can be evicted
        Lease victim = null;
        for (Lease candidate : activeLeases.values()) {
            if (candidate.recordingProtected) continue;
            if (candidate.priority < priority) {
                if (victim == null || candidate.priority < victim.priority) {
                    victim = candidate;
                }
            }
        }
        if (victim != null) {
            activeLeases.remove(victim.cameraId);
            activeLeases.put(cameraId, new Lease(cameraId, codecMime, priority, recordingProtected, System.currentTimeMillis()));
            return AcquireResult.ok(victim.cameraId);
        }
        return AcquireResult.denied("Límite de decodificadores activos alcanzado (" + maxDecoders + ")");
    }

    public synchronized void release(String cameraId) {
        if (cameraId != null) {
            activeLeases.remove(cameraId);
        }
    }

    public synchronized void releaseAll() {
        activeLeases.clear();
    }

    public synchronized void recordCreationSuccess(String cameraId) {
        if (cameraId != null) failureCounts.remove(cameraId);
    }

    /**
     * Records a codec creation/decode failure and shrinks pool cap conservatively by 1
     * (never below 1) to protect the device from codec exhaustion loops.
     */
    public synchronized int recordCreationFailure(String cameraId) {
        if (cameraId != null) activeLeases.remove(cameraId);
        int next = failureCounts.getOrDefault(cameraId, 0) + 1;
        if (cameraId != null) failureCounts.put(cameraId, next);
        if (maxDecoders > 1) {
            maxDecoders = Math.max(1, maxDecoders - 1);
        }
        return next;
    }

    public synchronized void resetFailures(String cameraId) {
        if (cameraId != null) failureCounts.remove(cameraId);
    }

    /**
     * Returns cameraIds to evict when maxDecoders shrinks (e.g. due to thermal throttling),
     * always sparing recording-protected and highest-priority cameras.
     */
    public synchronized List<String> trimToCapacity() {
        List<String> evicted = new ArrayList<>();
        while (activeLeases.size() > maxDecoders) {
            Lease victim = null;
            for (Lease l : activeLeases.values()) {
                if (l.recordingProtected) continue;
                if (victim == null || l.priority < victim.priority) victim = l;
            }
            if (victim == null) break; // Only recording-protected leases remain
            activeLeases.remove(victim.cameraId);
            evicted.add(victim.cameraId);
        }
        return evicted;
    }
}
