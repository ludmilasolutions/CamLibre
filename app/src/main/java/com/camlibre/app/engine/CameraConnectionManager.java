package com.camlibre.app.engine;

import android.view.Surface;

import com.camlibre.app.model.CameraProfile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Centralized Intelligent Connection Manager (Fase J).
 *
 * Responsibilities:
 * - Protocol selection based on verified capabilities, lastSuccessfulProtocol, and
 *   preference for secure/standard protocols (RTSPS > ONVIF > RTSP > V380 > MJPEG).
 * - NEVER switches protocols automatically after an explicit AUTH_FAILED rejection.
 * - Prevents duplicate sessions for the same cameraId.
 * - Multi-session ready map (keyed by cameraId) prepared for Mission 03 grid view.
 */
public class CameraConnectionManager {

    private final CameraProfileRegistry registry;
    private final Map<String, CameraSession> activeSessions = new ConcurrentHashMap<>();

    public CameraConnectionManager(CameraProfileRegistry registry) {
        this.registry = registry;
    }

    /**
     * Computes ordered protocol candidates for probing a camera profile.
     * Prefers lastSuccessfulProtocol first, then configured protocol, then secure/standard protocols.
     */
    public List<CameraProtocol> buildCandidateOrder(CameraProfile profile) {
        Set<CameraProtocol> set = new LinkedHashSet<>();
        if (profile != null && profile.lastSuccessfulProtocol != null && !profile.lastSuccessfulProtocol.isEmpty()) {
            CameraProtocol last = CameraProtocol.fromId(profile.lastSuccessfulProtocol);
            if (registry.supports(last)) set.add(last);
        }
        if (profile != null) {
            CameraProtocol configured = profile.getCameraProtocol();
            if (registry.supports(configured)) set.add(configured);
            if (profile.onvifEndpoint != null && !profile.onvifEndpoint.isEmpty() && registry.supports(CameraProtocol.ONVIF)) {
                set.add(CameraProtocol.ONVIF);
            }
            if (profile.streamUrl != null && profile.streamUrl.toLowerCase().startsWith("rtsps://") && registry.supports(CameraProtocol.RTSPS)) {
                set.add(CameraProtocol.RTSPS);
            }
        }
        // Sort remaining candidates by preferenceRank (secure & standard first)
        List<CameraProtocol> ordered = new ArrayList<>(set);
        if (ordered.size() > 1 && (profile == null || profile.lastSuccessfulProtocol == null || profile.lastSuccessfulProtocol.isEmpty())) {
            Collections.sort(ordered, Comparator.comparingInt(p -> p.preferenceRank));
        }
        return ordered;
    }

    /**
     * Probes candidate protocols in order. Strictly stops without falling back to another
     * protocol if any candidate returns AUTH_FAILED or CERTIFICATE_ERROR.
     */
    public ProbeResult probeSmart(CameraProfile profile, int timeoutMs) {
        List<CameraProtocol> candidates = buildCandidateOrder(profile);
        if (candidates.isEmpty()) {
            return ProbeResult.fail(CameraProtocol.RTSP,
                    CameraError.of(CameraError.Code.UNKNOWN, "No hay adaptador registrado para este protocolo"));
        }

        ProbeResult lastFailure = null;
        for (CameraProtocol proto : candidates) {
            ProtocolAdapter adapter = registry.get(proto);
            if (adapter == null) continue;
            ProbeResult res = adapter.probe(profile, timeoutMs);
            if (res.success) {
                return res;
            }
            lastFailure = res;
            // NEVER switch protocol automatically on authentication or TLS certificate failure
            if (res.error != null && (res.error.isAuthFailure() || res.error.code == CameraError.Code.CERTIFICATE_ERROR)) {
                return res;
            }
        }
        return lastFailure != null ? lastFailure
                : ProbeResult.fail(candidates.get(0), CameraError.of(CameraError.Code.OFFLINE, "Sin respuesta"));
    }

    /**
     * Opens (or replaces) the live CameraSession for a camera profile, preventing duplicate sessions.
     */
    public synchronized CameraSession openSession(CameraProfile profile, Surface surface,
                                                  boolean preferMainStream, CameraSession.Callback callback) {
        if (profile == null) {
            throw new IllegalArgumentException("CameraProfile cannot be null");
        }
        // Prevent duplicate active sessions for the same cameraId
        closeSession(profile.id);

        CameraProtocol chosen = selectProtocolForLive(profile);
        ProtocolAdapter adapter = registry.get(chosen);
        if (adapter == null) {
            throw new IllegalStateException("No adapter registered for protocol: " + chosen);
        }

        CameraSession session = new CameraSession(profile, chosen, adapter, surface, preferMainStream, callback);
        activeSessions.put(profile.id, session);
        session.start();
        return session;
    }

    public CameraProtocol selectProtocolForLive(CameraProfile profile) {
        CameraProtocol configured = profile.getCameraProtocol();
        if (configured == CameraProtocol.RTSP && profile.streamUrl != null
                && profile.streamUrl.toLowerCase().startsWith("rtsps://")
                && registry.supports(CameraProtocol.RTSPS)) {
            return CameraProtocol.RTSPS;
        }
        if (registry.supports(configured)) {
            return configured;
        }
        if (profile.lastSuccessfulProtocol != null && !profile.lastSuccessfulProtocol.isEmpty()) {
            CameraProtocol last = CameraProtocol.fromId(profile.lastSuccessfulProtocol);
            if (registry.supports(last)) return last;
        }
        return CameraProtocol.RTSP;
    }

    public synchronized void closeSession(String cameraId) {
        if (cameraId == null) return;
        CameraSession existing = activeSessions.remove(cameraId);
        if (existing != null) {
            existing.close();
        }
    }

    public synchronized void closeAllSessions() {
        List<CameraSession> all = new ArrayList<>(activeSessions.values());
        activeSessions.clear();
        for (CameraSession s : all) {
            s.close();
        }
    }

    public CameraSession getActiveSession(String cameraId) {
        return cameraId != null ? activeSessions.get(cameraId) : null;
    }

    public int getActiveSessionCount() {
        return activeSessions.size();
    }
}
