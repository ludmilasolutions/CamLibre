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

    public interface GlobalEncodedFrameListener {
        void onCameraEncodedFrame(String cameraId, byte[] annexBData, boolean isHevc, long ptsUs, long wallMs);
    }

    private final CameraProfileRegistry registry;
    private final Map<String, CameraSession> activeSessions = new ConcurrentHashMap<>();
    private volatile GlobalEncodedFrameListener globalFrameListener;

    private volatile android.content.Context accessContext;

    public void configureAccess(android.content.Context context) {
        accessContext = context == null ? null : context.getApplicationContext();
    }

    public boolean isProfileAllowed(CameraProfile profile) {
        if (profile == null) return false;
        android.content.Context ctx = accessContext;
        boolean remote = ctx != null && new com.camlibre.app.storage.AppPreferences(ctx).isRemoteAccessEnabled();
        boolean vpn = ctx != null && com.camlibre.app.remote.RemoteAccessManager.isAndroidVpnActive(ctx);
        String[] urls = {profile.streamUrl, profile.secondaryStreamUrl, profile.onvifEndpoint, profile.snapshotUrl};
        for (String url : urls) {
            if (!com.camlibre.app.remote.RemoteAccessManager.isAuthorizedEndpoint(url, vpn, remote)) return false;
        }
        // V380 and fallback endpoints use bare IP/host with unencrypted LAN protocol.
        if (profile.ip != null && !profile.ip.trim().isEmpty()) {
            String host = profile.ip.trim();
            if (!com.camlibre.app.security.UrlSanitizer.isPrivateLanHost(host)
                    && !(remote && vpn && com.camlibre.app.remote.RemoteAccessManager.isPrivateVpnOverlayHost(host))
                    && (profile.streamUrl == null || profile.streamUrl.isEmpty()
                    || profile.getCameraProtocol() == CameraProtocol.V380)) return false;
        }
        return true;
    }

    public CameraConnectionManager(CameraProfileRegistry registry) {
        this.registry = registry;
    }

    public void setGlobalEncodedFrameListener(GlobalEncodedFrameListener listener) {
        this.globalFrameListener = listener;
        for (Map.Entry<String, CameraSession> e : activeSessions.entrySet()) {
            attachTap(e.getKey(), e.getValue());
        }
    }

    private void attachTap(String cameraId, CameraSession session) {
        if (session == null) return;
        session.setEncodedFrameTap((data, hevc, ptsUs, wallMs) -> {
            GlobalEncodedFrameListener l = this.globalFrameListener;
            if (l != null) {
                l.onCameraEncodedFrame(cameraId, data, hevc, ptsUs, wallMs);
            }
        });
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
        if (!isProfileAllowed(profile)) {
            return ProbeResult.fail(CameraProtocol.RTSP, CameraError.of(CameraError.Code.UNAUTHORIZED_ENDPOINT, "Remote access policy"));
        }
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
        attachTap(profile.id, session);
        activeSessions.put(profile.id, session);
        if (isProfileAllowed(profile)) session.start();
        else session.rejectUnauthorizedEndpoint();
        return session;
    }

    /**
     * Reuses an existing active CameraSession if already open (avoiding duplicate connections),
     * or opens a headless (surface == null) session strictly for NVR direct-stream recording.
     */
    public synchronized CameraSession openOrReuseHeadlessSession(CameraProfile profile,
                                                                 boolean preferMainStream,
                                                                 CameraSession.Callback callback) {
        if (profile == null || profile.id == null) {
            throw new IllegalArgumentException("CameraProfile cannot be null");
        }
        CameraSession existing = activeSessions.get(profile.id);
        if (existing != null && !existing.isClosed()) {
            attachTap(profile.id, existing);
            return existing;
        }
        return openSession(profile, null, preferMainStream, callback);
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
