package com.camlibre.app.onboarding;

import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraError;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.engine.StreamDescriptor;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.protocol.onvif.OnvifAdapter;

import java.util.Locale;

/**
 * Smart Camera Onboarding Controller (Fase I).
 * Supports assisted onboarding by Wi-Fi Discovery, IP auto-probe, ONVIF, RTSP/RTSPS,
 * V380, or HTTP/MJPEG — testing connection & fetching real capabilities before saving.
 */
public class SmartOnboardingController {

    public enum OnboardingMode {
        AUTO_BY_IP("Detectar por IP (ONVIF / V380)"),
        ONVIF("ONVIF (Estándar)"),
        RTSP("RTSP / RTSPS Universal"),
        V380("V380 / V380 Pro (LAN)"),
        MJPEG("HTTP / HTTPS MJPEG");

        public final String label;
        OnboardingMode(String label) { this.label = label; }
    }

    public interface TestCallback {
        void onResult(ProbeResult result, CameraProfile enrichedProfile);
    }

    private final CameraConnectionManager connectionManager;

    public SmartOnboardingController(CameraConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    /**
     * Tests connection synchronously (call off main thread), enriches the draft profile
     * with real device info, capabilities, and verified stream URIs if successful.
     */
    public ProbeResult testAndEnrich(CameraProfile draft, OnboardingMode mode, int timeoutMs) {
        if (draft == null) {
            return ProbeResult.fail(CameraProtocol.ONVIF, CameraError.of(CameraError.Code.UNKNOWN, "Perfil nulo"));
        }
        draft.normalizeCredentialsFromUrl();

        ProbeResult result;
        if (mode == OnboardingMode.AUTO_BY_IP) {
            // Try ONVIF first (standard), then V380 if deviceId present — never switch on AUTH_FAILED
            CameraProfile onvifTry = copyBase(draft);
            onvifTry.protocol = CameraProfile.PROTO_ONVIF;
            if (onvifTry.onvifEndpoint == null || onvifTry.onvifEndpoint.isEmpty()) {
                onvifTry.onvifEndpoint = OnvifAdapter.resolveDeviceEndpoint(onvifTry);
            }
            result = connectionManager.probeSmart(onvifTry, timeoutMs);
            if (!result.success && (result.error == null || !result.error.isAuthFailure())
                    && draft.deviceId != null && !draft.deviceId.trim().isEmpty()) {
                CameraProfile v380Try = copyBase(draft);
                v380Try.protocol = CameraProfile.PROTO_V380;
                result = connectionManager.probeSmart(v380Try, timeoutMs);
            }
        } else {
            if (mode == OnboardingMode.ONVIF) {
                draft.protocol = CameraProfile.PROTO_ONVIF;
                if (draft.onvifEndpoint == null || draft.onvifEndpoint.isEmpty()) {
                    draft.onvifEndpoint = OnvifAdapter.resolveDeviceEndpoint(draft);
                }
            } else if (mode == OnboardingMode.RTSP) {
                boolean tls = draft.streamUrl != null && draft.streamUrl.toLowerCase(Locale.US).startsWith("rtsps://");
                draft.protocol = tls ? CameraProfile.PROTO_RTSPS : CameraProfile.PROTO_RTSP;
            } else if (mode == OnboardingMode.V380) {
                draft.protocol = CameraProfile.PROTO_V380;
            } else if (mode == OnboardingMode.MJPEG) {
                draft.protocol = CameraProfile.PROTO_MJPEG;
            }
            result = connectionManager.probeSmart(draft, timeoutMs);
        }

        if (result.success) {
            applyProbeResult(draft, result);
        }
        return result;
    }

    public void testAndEnrichAsync(CameraProfile draft, OnboardingMode mode, int timeoutMs, TestCallback cb) {
        new Thread(() -> {
            ProbeResult res = testAndEnrich(draft, mode, timeoutMs);
            if (cb != null) cb.onResult(res, draft);
        }, "CamLibre-OnboardingProbe").start();
    }

    public static void applyProbeResult(CameraProfile profile, ProbeResult res) {
        if (profile == null || res == null || !res.success) return;
        profile.protocol = res.protocol.id;
        profile.lastSuccessfulProtocol = res.protocol.id;
        profile.verifiedCapabilities = res.capabilities;
        profile.ptzEnabled = res.capabilities.ptz;

        if (!res.manufacturer.isEmpty()) profile.manufacturer = res.manufacturer;
        if (!res.model.isEmpty()) profile.model = res.model;
        if (!res.firmwareVersion.isEmpty()) profile.firmwareVersion = res.firmwareVersion;

        if (res.protocol == CameraProtocol.ONVIF && !res.resolvedEndpoint.isEmpty()) {
            profile.onvifEndpoint = res.resolvedEndpoint;
        }
        StreamDescriptor main = res.getMainStream();
        if (main != null) {
            if (!main.streamUri.isEmpty() && res.protocol != CameraProtocol.V380) {
                profile.streamUrl = main.streamUri;
            }
            if (!main.profileToken.isEmpty()) {
                profile.profileToken = main.profileToken;
            }
            if (!main.snapshotUri.isEmpty()) {
                profile.snapshotUrl = main.snapshotUri;
            }
        }
        StreamDescriptor sub = res.getSecondaryStream();
        if (sub != null && !sub.streamUri.isEmpty() && res.protocol != CameraProtocol.V380) {
            profile.secondaryStreamUrl = sub.streamUri;
        }
        if ((profile.name == null || profile.name.isEmpty() || "Mi Cámara".equals(profile.name))
                && !profile.manufacturer.isEmpty()) {
            profile.name = (profile.manufacturer + " " + profile.model).trim();
        }
    }

    private static CameraProfile copyBase(CameraProfile src) {
        CameraProfile p = new CameraProfile();
        p.id = src.id;
        p.name = src.name;
        p.ip = src.ip;
        p.port = src.port;
        p.deviceId = src.deviceId;
        p.username = src.username;
        p.password = src.password;
        p.streamUrl = src.streamUrl;
        p.onvifEndpoint = src.onvifEndpoint;
        p.mac = src.mac;
        p.hdQuality = src.hdQuality;
        return p;
    }
}
