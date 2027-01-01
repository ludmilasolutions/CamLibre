package com.camlibre.app.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Extensible registry of ProtocolAdapters.
 * Adding a new camera protocol registers a new adapter here without touching UI classes.
 */
public class CameraProfileRegistry {

    private final Map<CameraProtocol, ProtocolAdapter> adapters = new EnumMap<>(CameraProtocol.class);

    public synchronized void register(ProtocolAdapter adapter) {
        if (adapter != null && adapter.getProtocol() != null) {
            adapters.put(adapter.getProtocol(), adapter);
        }
    }

    public synchronized ProtocolAdapter get(CameraProtocol protocol) {
        return protocol != null ? adapters.get(protocol) : null;
    }

    public synchronized List<ProtocolAdapter> listOrderedByPreference() {
        List<ProtocolAdapter> list = new ArrayList<>(adapters.values());
        Collections.sort(list, Comparator.comparingInt(a -> a.getProtocol().preferenceRank));
        return list;
    }

    public synchronized boolean supports(CameraProtocol protocol) {
        return protocol != null && adapters.containsKey(protocol);
    }
}
