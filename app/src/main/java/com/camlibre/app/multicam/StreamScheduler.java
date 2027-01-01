package com.camlibre.app.multicam;

import com.camlibre.app.engine.CameraError;

import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Centralized Stream Scheduler & Reconnect Storm Protector (Fase H).
 *
 * Guarantees:
 * - Staggered startup (STAGGER_DELAY_MS per camera) to prevent simultaneous TCP/MediaCodec spikes.
 * - Independent exponential backoff with random jitter (1.5s .. 30s) per camera.
 * - Strictly ZERO auto-retries for permanent errors:
 *   AUTH_FAILED, CERTIFICATE_ERROR, FIRMWARE_UNSUPPORTED, CLOUD_DEPENDENT, UNAUTHORIZED_ENDPOINT.
 * - Immediate deterministic cancellation per camera or globally.
 */
public class StreamScheduler {

    public static final long STAGGER_DELAY_MS = 180L;
    public static final long BASE_BACKOFF_MS = 1_500L;
    public static final long MAX_BACKOFF_MS = 30_000L;
    public static final int MAX_RECONNECT_ATTEMPTS = 6;

    private final ScheduledExecutorService executor;
    private final Map<String, ScheduledFuture<?>> pendingTasks = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> attemptCounters = new ConcurrentHashMap<>();
    private final Random random = new Random();
    private volatile boolean shutdown = false;

    public StreamScheduler() {
        this.executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "CamLibre-StreamScheduler");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Policy check: determines whether an error is eligible for automated reconnection.
     */
    public static boolean isAutoRetryAllowed(CameraError error) {
        if (error == null) return false;
        switch (error.code) {
            case AUTH_FAILED:
            case CERTIFICATE_ERROR:
            case FIRMWARE_UNSUPPORTED:
            case CLOUD_DEPENDENT:
            case UNAUTHORIZED_ENDPOINT:
            case STREAM_INCOMPATIBLE:
            case RTSP_DISABLED:
            case ONVIF_UNAVAILABLE:
                return false;
            default:
                return error.recoverable;
        }
    }

    /**
     * Computes exponential backoff with ±20% jitter to prevent reconnection storms.
     */
    public long computeBackoffMs(int attempt) {
        int clamped = Math.max(1, Math.min(8, attempt));
        long exp = Math.min(MAX_BACKOFF_MS, BASE_BACKOFF_MS * (1L << (clamped - 1)));
        long jitterRange = Math.max(100L, exp / 5L);
        long jitter = (long) ((random.nextDouble() * 2.0 - 1.0) * jitterRange);
        return Math.max(500L, Math.min(MAX_BACKOFF_MS, exp + jitter));
    }

    /**
     * Schedules staggered initial start for slotIndex.
     */
    public void scheduleStaggeredStart(String cameraId, int slotIndex, Runnable action) {
        if (shutdown || cameraId == null || action == null) return;
        cancel(cameraId);
        attemptCounters.remove(cameraId);
        long delayMs = Math.max(0L, slotIndex) * STAGGER_DELAY_MS;
        ScheduledFuture<?> f = executor.schedule(() -> {
            pendingTasks.remove(cameraId);
            if (!shutdown) action.run();
        }, delayMs, TimeUnit.MILLISECONDS);
        pendingTasks.put(cameraId, f);
    }

    /**
     * Schedules an independent jittered reconnect if permitted by error policy & max attempts.
     * Returns scheduled delay in ms, or -1 if auto-retry was blocked or attempts exhausted.
     */
    public long scheduleReconnectIfAllowed(String cameraId, CameraError error, Runnable action) {
        if (shutdown || cameraId == null || action == null || !isAutoRetryAllowed(error)) {
            return -1L;
        }
        AtomicInteger counter = attemptCounters.computeIfAbsent(cameraId, k -> new AtomicInteger(0));
        int attempt = counter.incrementAndGet();
        if (attempt > MAX_RECONNECT_ATTEMPTS) {
            return -1L;
        }
        cancelTaskOnly(cameraId);
        long delayMs = computeBackoffMs(attempt);
        ScheduledFuture<?> f = executor.schedule(() -> {
            pendingTasks.remove(cameraId);
            if (!shutdown) action.run();
        }, delayMs, TimeUnit.MILLISECONDS);
        pendingTasks.put(cameraId, f);
        return delayMs;
    }

    public void resetAttempts(String cameraId) {
        if (cameraId != null) attemptCounters.remove(cameraId);
    }

    public void cancel(String cameraId) {
        if (cameraId == null) return;
        cancelTaskOnly(cameraId);
        attemptCounters.remove(cameraId);
    }

    private void cancelTaskOnly(String cameraId) {
        ScheduledFuture<?> f = pendingTasks.remove(cameraId);
        if (f != null) f.cancel(false);
    }

    public void cancelAll() {
        for (ScheduledFuture<?> f : pendingTasks.values()) {
            f.cancel(false);
        }
        pendingTasks.clear();
        attemptCounters.clear();
    }

    public int getPendingCount() {
        return pendingTasks.size();
    }

    public void shutdown() {
        shutdown = true;
        cancelAll();
        executor.shutdownNow();
    }
}
