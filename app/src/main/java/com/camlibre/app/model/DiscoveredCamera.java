package com.camlibre.app.model;

import com.camlibre.app.discovery.DiscoveryConfidence;

public class DiscoveredCamera {
    public String ip;
    public int port;
    public String deviceId;
    public String mac;
    public String protocol;
    public String label;
    public String suggestedUrl;
    public String onvifXAddr;
    public boolean verified;
    public String verificationSource;
    public DiscoveryConfidence confidence;

    public DiscoveredCamera(String ip, int port, String deviceId, String mac,
                            String protocol, String label, String suggestedUrl,
                            boolean verified, String verificationSource) {
        this(ip, port, deviceId, mac, protocol, label, suggestedUrl, "",
                verified, verificationSource,
                verified ? DiscoveryConfidence.IDENTIFIED_CAMERA : DiscoveryConfidence.POSSIBLE_CAMERA);
    }

    public DiscoveredCamera(String ip, int port, String deviceId, String mac,
                            String protocol, String label, String suggestedUrl,
                            String onvifXAddr, boolean verified, String verificationSource,
                            DiscoveryConfidence confidence) {
        this.ip = ip != null ? ip : "";
        this.port = port;
        this.deviceId = deviceId != null ? deviceId : "";
        this.mac = mac != null ? mac : "";
        this.protocol = protocol != null ? protocol : CameraProfile.PROTO_V380;
        this.label = label != null ? label : "Dispositivo de red";
        this.suggestedUrl = suggestedUrl != null ? suggestedUrl : "";
        this.onvifXAddr = onvifXAddr != null ? onvifXAddr : "";
        this.verified = verified;
        this.verificationSource = verificationSource != null ? verificationSource : "";
        this.confidence = confidence != null ? confidence : DiscoveryConfidence.DEVICE_DETECTED;
    }

    public String getUniqueKey() {
        return protocol + ":" + ip + ":" + port;
    }

    public String getSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append(label).append(" [").append(confidence.label.toUpperCase()).append("]");
        sb.append("\nIP: ").append(ip).append(":").append(port);
        if (!deviceId.isEmpty()) {
            sb.append("  |  ID: ").append(deviceId);
        }
        if (!mac.isEmpty()) {
            sb.append("  |  MAC: ").append(mac);
        }
        if (!onvifXAddr.isEmpty()) {
            sb.append("\nONVIF: ").append(onvifXAddr);
        }
        if (!verificationSource.isEmpty()) {
            sb.append("\n").append(verificationSource);
        }
        return sb.toString();
    }
}
