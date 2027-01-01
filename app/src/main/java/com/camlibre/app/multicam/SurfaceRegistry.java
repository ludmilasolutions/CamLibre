package com.camlibre.app.multicam;

import android.view.Surface;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Generation-tagged Surface Registry (Fase G).
 * Associates each cameraId with its active Surface and monotonically increasing generation ID
 * so late callbacks from rotated, recycled, or destroyed tiles are cleanly ignored.
 */
public class SurfaceRegistry {

    public static final class Binding {
        public final String cameraId;
        public final Surface surface;
        public final int generation;

        Binding(String cameraId, Surface surface, int generation) {
            this.cameraId = cameraId;
            this.surface = surface;
            this.generation = generation;
        }
    }

    private final Map<String, Binding> bindings = new ConcurrentHashMap<>();
    private final AtomicInteger generationSeq = new AtomicInteger(0);

    public Binding bind(String cameraId, Surface surface) {
        if (cameraId == null || cameraId.isEmpty()) return null;
        int gen = generationSeq.incrementAndGet();
        Binding b = new Binding(cameraId, surface, gen);
        bindings.put(cameraId, b);
        return b;
    }

    public Binding get(String cameraId) {
        return cameraId != null ? bindings.get(cameraId) : null;
    }

    public boolean isCurrentGeneration(String cameraId, int generation) {
        Binding b = get(cameraId);
        return b != null && b.generation == generation;
    }

    public void unbind(String cameraId, int generation) {
        if (cameraId == null) return;
        Binding current = bindings.get(cameraId);
        if (current != null && (generation < 0 || current.generation == generation)) {
            bindings.remove(cameraId, current);
        }
    }

    public void clearAll() {
        bindings.clear();
    }

    public int size() {
        return bindings.size();
    }
}
