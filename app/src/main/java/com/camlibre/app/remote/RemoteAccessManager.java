package com.camlibre.app.remote;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import com.camlibre.app.security.UrlSanitizer;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Secure Remote Access & Connection Locality Manager (Mission 06 — Sections 7.1–7.5).
 *
 * Strict architecture & security rules:
 * - Priority order: 1. Direct LAN -> 2. User-authorized Private VPN -> 3. Authorized TLS remote endpoint.
 * - ZERO automatic UPnP, ZERO router port forwarding, ZERO paid cloud relays, ZERO auth bypass.
 * - Remote access is DISABLED by default per camera (explicit opt-in required).
 * - Plaintext RTSP/HTTP over public WAN raises a clear security warning recommending VPN.
 * - Strictly validates TLS certificates on rtsps:// and https:// (never accepts invalid certs).
 */
public final class RemoteAccessManager {

    public enum ConnectionLocality {
        LAN_DIRECT("LAN local directa"),
        VPN_PRIVATE("Red privada (VPN autorizada)"),
        REMOTE_TLS_AUTHORIZED("Remoto seguro (TLS verificado)"),
        REMOTE_UNENCRYPTED_WARNING("Remoto SIN cifrado (se recomienda VPN)"),
        BLOCKED_DISABLED("Acceso remoto desactivado para esta cámara");

        public final String labelEs;
        ConnectionLocality(String labelEs) { this.labelEs = labelEs; }
    }

    public enum RemoteQualityProfile {
        SD_DATA_SAVER("SD — Ahorro de datos móviles", false),
        BALANCED("Equilibrado (SD en datos, HD en Wi-Fi)", false),
        HD_WIFI_ONLY("HD (solo Wi-Fi / VPN sin medición)", true);

        public final String labelEs;
        public final boolean preferMainStreamOnRemote;
        RemoteQualityProfile(String labelEs, boolean preferMainStreamOnRemote) {
            this.labelEs = labelEs;
            this.preferMainStreamOnRemote = preferMainStreamOnRemote;
        }
    }

    public static final class RemoteEndpointConfig {
        public final String cameraId;
        public boolean remoteAccessEnabled = false; // Disabled by default for security
        public String authorizedRemoteUrl = "";
        public RemoteQualityProfile qualityProfile = RemoteQualityProfile.SD_DATA_SAVER;
        public boolean allowMeteredCellular = false;

        public RemoteEndpointConfig(String cameraId) {
            this.cameraId = cameraId != null ? cameraId : "";
        }
    }

    public static final class ConnectivityProbeResult {
        public final boolean reachable;
        public final long latencyMs;
        public final ConnectionLocality locality;
        public final boolean tlsVerified;
        public final boolean certificateRejected;
        public final String securityWarning;
        public final String message;

        public ConnectivityProbeResult(boolean reachable, long latencyMs, ConnectionLocality locality,
                                       boolean tlsVerified, boolean certificateRejected,
                                       String securityWarning, String message) {
            this.reachable = reachable;
            this.latencyMs = Math.max(0L, latencyMs);
            this.locality = locality;
            this.tlsVerified = tlsVerified;
            this.certificateRejected = certificateRejected;
            this.securityWarning = securityWarning != null ? securityWarning : "";
            this.message = message != null ? message : "";
        }
    }

    private final Map<String, RemoteEndpointConfig> configs = new ConcurrentHashMap<>();

    public void saveConfig(RemoteEndpointConfig cfg) {
        if (cfg != null && !cfg.cameraId.isEmpty()) configs.put(cfg.cameraId, cfg);
    }

    public RemoteEndpointConfig getConfig(String cameraId) {
        return cameraId != null ? configs.getOrDefault(cameraId, new RemoteEndpointConfig(cameraId))
                : new RemoteEndpointConfig("");
    }

    /** Detects whether the Android device currently has an active user-configured VPN transport. */
    public static boolean isAndroidVpnActive(Context context) {
        if (context == null) return false;
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network active = cm.getActiveNetwork();
            if (active == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(active);
            return nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Identifies private VPN overlay addresses (e.g., WireGuard/Tailscale 100.64.0.0/10, IPv6 ULA fc00::/7). */
    public static boolean isPrivateVpnOverlayHost(String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.trim().toLowerCase(Locale.US);
        if (h.startsWith("[") && h.endsWith("]")) h = h.substring(1, h.length() - 1);
        if (h.contains(":") && (h.startsWith("fc") || h.startsWith("fd"))) return true; // IPv6 ULA
        String[] parts = h.split("\\.");
        if (parts.length == 4) {
            try {
                int a = Integer.parseInt(parts[0]);
                int b = Integer.parseInt(parts[1]);
                int c = Integer.parseInt(parts[2]), d = Integer.parseInt(parts[3]);
                if (a == 100 && b >= 64 && b <= 127 && c >= 0 && c <= 255 && d >= 0 && d <= 255) return true; // RFC 6598 Tailscale/VPN CGNAT overlay
            } catch (NumberFormatException ignored) {}
        }
        return false;
    }

    /**
     * Classifies a camera URL into LAN_DIRECT, VPN_PRIVATE, REMOTE_TLS_AUTHORIZED,
     * REMOTE_UNENCRYPTED_WARNING, or BLOCKED_DISABLED.
     */
    public static ConnectionLocality classifyEndpoint(String url, boolean vpnActive, boolean remoteOptInEnabled) {
        if (url == null || url.trim().isEmpty()) return ConnectionLocality.BLOCKED_DISABLED;
        try {
            URI u = URI.create(url.trim());
            String scheme = u.getScheme() != null ? u.getScheme().toLowerCase(Locale.US) : "";
            String host = u.getHost();
            if (host == null || host.isEmpty()) return ConnectionLocality.BLOCKED_DISABLED;

            if (UrlSanitizer.isPrivateLanHost(host)) {
                return vpnActive ? ConnectionLocality.VPN_PRIVATE : ConnectionLocality.LAN_DIRECT;
            }
            if (isPrivateVpnOverlayHost(host)) {
                return ConnectionLocality.VPN_PRIVATE;
            }
            if (!remoteOptInEnabled) {
                return ConnectionLocality.BLOCKED_DISABLED;
            }
            if ("rtsps".equals(scheme) || "https".equals(scheme)) {
                return ConnectionLocality.REMOTE_TLS_AUTHORIZED;
            }
            return ConnectionLocality.REMOTE_UNENCRYPTED_WARNING;
        } catch (Exception e) {
            return ConnectionLocality.BLOCKED_DISABLED;
        }
    }

    /** Production gate: overlay-looking addresses alone never establish authorization or encryption. */
    public static boolean isAuthorizedEndpoint(String url, boolean vpnActive, boolean remoteOptIn) {
        if (url == null || url.trim().isEmpty()) return true;
        try {
            URI uri = URI.create(url.trim());
            String host = uri.getHost();
            if (host == null) return false;
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
            if (isPrivateVpnOverlayHost(host)) return remoteOptIn && vpnActive;
            if (UrlSanitizer.isPrivateLanHost(host)) return true;
            return remoteOptIn && ("rtsps".equals(scheme) || "https".equals(scheme));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * Selects whether main HD or sub SD stream should be requested based on locality,
     * user RemoteQualityProfile, and metered cellular status.
     */
    public static boolean shouldRequestMainStream(ConnectionLocality locality,
                                                  RemoteQualityProfile profile,
                                                  boolean meteredCellular) {
        if (locality == ConnectionLocality.LAN_DIRECT) return true;
        if (profile == RemoteQualityProfile.SD_DATA_SAVER) return false;
        if (meteredCellular) return false;
        return profile == RemoteQualityProfile.HD_WIFI_ONLY;
    }

    /**
     * Real connectivity & latency probe to an authorized endpoint.
     * Enforces strict TLS certificate validation when useTls == true (NEVER disables TrustManager!).
     */
    public static ConnectivityProbeResult probeEndpoint(String url, boolean vpnActive,
                                                        boolean remoteOptInEnabled, int timeoutMs) {
        ConnectionLocality loc = classifyEndpoint(url, vpnActive, remoteOptInEnabled);
        if (loc == ConnectionLocality.BLOCKED_DISABLED) {
            return new ConnectivityProbeResult(false, 0L, loc, false, false,
                    "Habilitá el acceso remoto explícitamente para esta cámara o usá una VPN privada.",
                    "Acceso remoto desactivado");
        }
        String warning = (loc == ConnectionLocality.REMOTE_UNENCRYPTED_WARNING)
                ? "Advertencia: protocolo sin cifrado fuera de LAN. Recomendamos conectar mediante VPN privada."
                : "";
        try {
            URI u = URI.create(url.trim());
            String scheme = u.getScheme() != null ? u.getScheme().toLowerCase(Locale.US) : "";
            String host = u.getHost();
            boolean useTls = "https".equals(scheme) || "rtsps".equals(scheme);
            int port = u.getPort() > 0 ? u.getPort() : (useTls ? ("rtsps".equals(scheme) ? 322 : 443) : ("rtsp".equals(scheme) ? 554 : 80));

            long t0 = System.nanoTime();
            int safeTimeout = Math.max(500, Math.min(10_000, timeoutMs));
            if (useTls) {
                SSLSocketFactory sf = (SSLSocketFactory) SSLSocketFactory.getDefault();
                try (SSLSocket sock = (SSLSocket) sf.createSocket()) {
                    sock.connect(new InetSocketAddress(InetAddress.getByName(host), port), safeTimeout);
                    sock.setSoTimeout(safeTimeout);
                    sock.startHandshake();
                    long ms = (System.nanoTime() - t0) / 1_000_000L;
                    return new ConnectivityProbeResult(true, ms, loc, true, false, warning,
                            "Conexión TLS verificada (" + ms + " ms)");
                }
            } else {
                try (Socket sock = new Socket()) {
                    sock.connect(new InetSocketAddress(InetAddress.getByName(host), port), safeTimeout);
                    long ms = (System.nanoTime() - t0) / 1_000_000L;
                    return new ConnectivityProbeResult(true, ms, loc, false, false, warning,
                            "Endpoint alcanzable (" + ms + " ms)");
                }
            }
        } catch (SSLHandshakeException sslEx) {
            return new ConnectivityProbeResult(false, 0L, loc, false, true,
                    "Certificado TLS no confiable rechazado por seguridad.",
                    "Error de certificado TLS: " + sslEx.getMessage());
        } catch (Exception e) {
            return new ConnectivityProbeResult(false, 0L, loc, false, false, warning,
                    "Endpoint inaccesible: " + UrlSanitizer.sanitizeText(e.getMessage()));
        }
    }
}
