package com.camlibre.app.discovery;

import android.content.Context;

import com.camlibre.app.engine.CameraConnectionManager;
import com.camlibre.app.engine.CameraProtocol;
import com.camlibre.app.engine.ProbeResult;
import com.camlibre.app.model.CameraProfile;
import com.camlibre.app.model.DiscoveredCamera;
import com.camlibre.app.protocol.onvif.OnvifClient;
import com.camlibre.app.protocol.onvif.OnvifXmlSecurity;
import com.camlibre.app.security.UrlSanitizer;

import org.w3c.dom.Document;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Smart Device Discovery Manager (Fase H).
 * Coordinates authorized local LAN discovery, XXE-safe ONVIF ProbeMatch parsing,
 * multi-interface subnet detection, confidence tracking, and authenticated capability probing.
 */
public class CameraDiscoveryManager {

    private final Context context;
    private final CameraConnectionManager connectionManager;
    private volatile NetworkScanner activeScanner;

    public CameraDiscoveryManager(Context context, CameraConnectionManager connectionManager) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.connectionManager = connectionManager;
    }

    public void startLocalScan(NetworkScanner.Callback callback) {
        cancel();
        NetworkScanner scanner = new NetworkScanner(context);
        activeScanner = scanner;
        scanner.scanAsync(callback);
    }

    public void cancel() {
        NetworkScanner s = activeScanner;
        activeScanner = null;
        if (s != null) {
            s.cancel();
        }
    }

    /**
     * XXE-safe ONVIF WS-Discovery ProbeMatch XML parser extracting validated XAddrs.
     */
    public static DiscoveredCamera parseOnvifProbeMatchSafe(String xml, String senderIp) {
        if (xml == null || senderIp == null || !UrlSanitizer.isPrivateLanHost(senderIp)) {
            return null;
        }
        try {
            Document doc = OnvifXmlSecurity.parseSafeXml(xml.getBytes(StandardCharsets.UTF_8));
            String types = OnvifXmlSecurity.findFirstText(doc, "Types");
            String xaddrsRaw = OnvifXmlSecurity.findFirstText(doc, "XAddrs");
            if (xaddrsRaw.isEmpty() && !types.toLowerCase().contains("networkvideotransmitter")) {
                return null;
            }
            String validXAddr = "";
            for (String candidate : xaddrsRaw.split("\\s+")) {
                String c = candidate.trim();
                if (!c.isEmpty() && OnvifClient.isAuthorizedEndpoint(senderIp, c)) {
                    validXAddr = c;
                    break;
                }
            }
            int port = 80;
            if (!validXAddr.isEmpty()) {
                try {
                    int p = new java.net.URL(validXAddr).getPort();
                    if (p > 0) port = p;
                } catch (Exception ignored) {}
            }
            return new DiscoveredCamera(
                    senderIp, port, "", "", CameraProfile.PROTO_ONVIF,
                    "Cámara ONVIF", "",
                    validXAddr,
                    true,
                    validXAddr.isEmpty()
                            ? "WS-Discovery ONVIF verificado (requiere credenciales para consultar URI)"
                            : "WS-Discovery ONVIF verificado (" + validXAddr + ")",
                    DiscoveryConfidence.IDENTIFIED_CAMERA
            );
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Runs an authenticated capability & stream probe on a discovered device and upgrades
     * its confidence level to AUTHENTICATED_CAMERA or STREAM_VERIFIED.
     */
    public ProbeResult authenticateAndVerify(DiscoveredCamera discovered, String username, String password, int timeoutMs) {
        CameraProfile tmp = new CameraProfile();
        tmp.ip = discovered.ip;
        tmp.port = discovered.port;
        tmp.deviceId = discovered.deviceId;
        tmp.protocol = discovered.protocol;
        tmp.onvifEndpoint = discovered.onvifXAddr;
        tmp.streamUrl = discovered.suggestedUrl;
        tmp.username = username != null ? username : "admin";
        tmp.password = password != null ? password : "";

        ProbeResult res = connectionManager.probeSmart(tmp, timeoutMs);
        if (res.success) {
            discovered.verified = true;
            discovered.confidence = res.streamVerified
                    ? DiscoveryConfidence.STREAM_VERIFIED
                    : DiscoveryConfidence.AUTHENTICATED_CAMERA;
        }
        return res;
    }

    public static CameraProtocol recommendProtocol(ProbeResult probe) {
        if (probe != null && probe.success && probe.protocol != null) {
            return probe.protocol;
        }
        return CameraProtocol.ONVIF;
    }

    public static List<NetworkScanner.LanInterface> listLocalInterfaces() {
        return NetworkScanner.findAllActivePrivateLans();
    }
}
