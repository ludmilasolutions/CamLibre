package com.camlibre.app.model;

public class DiscoveredCamera {
    public String ip;
    public int port;
    public String deviceId;
    public String mac;
    public String protocol;
    public String label;
    public String suggestedUrl;
    public boolean verified;
    public String verificationSource;

    public DiscoveredCamera(String ip, int port, String deviceId, String mac,
                            String protocol, String label, String suggestedUrl,
                            boolean verified, String verificationSource) {
        this.ip = ip != null ? ip : "";
        this.port = port;
        this.deviceId = deviceId != null ? deviceId : "";
        this.mac = mac != null ? mac : "";
        this.protocol = protocol != null ? protocol : CameraProfile.PROTO_V380;
        this.label = label != null ? label : "Dispositivo de red";
        this.suggestedUrl = suggestedUrl != null ? suggestedUrl : "";
        this.verified = verified;
        this.verificationSource = verificationSource != null ? verificationSource : "";
    }

    public String getUniqueKey() {
        return protocol + ":" + ip + ":" + port;
    }

    public String getSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append(label);
        sb.append(verified ? " [VERIFICADA]" : " [PUERTO DETECTADO]");
        sb.append("\nIP: ").append(ip).append(":").append(port);
        if (!deviceId.isEmpty()) {
            sb.append("  |  ID: ").append(deviceId);
        }
        if (!mac.isEmpty()) {
            sb.append("  |  MAC: ").append(mac);
        }
        if (!verificationSource.isEmpty()) {
            sb.append("\n").append(verificationSource);
        }
        return sb.toString();
    }
}
