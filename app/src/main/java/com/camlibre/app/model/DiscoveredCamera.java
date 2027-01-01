package com.camlibre.app.model;

public class DiscoveredCamera {
    public String ip;
    public int port;
    public String deviceId;
    public String mac;
    public String protocol;
    public String label;
    public String suggestedUrl;

    public DiscoveredCamera(String ip, int port, String deviceId, String mac,
                            String protocol, String label, String suggestedUrl) {
        this.ip = ip != null ? ip : "";
        this.port = port;
        this.deviceId = deviceId != null ? deviceId : "";
        this.mac = mac != null ? mac : "";
        this.protocol = protocol != null ? protocol : CameraProfile.PROTO_V380;
        this.label = label != null ? label : "Cámara Wi-Fi";
        this.suggestedUrl = suggestedUrl != null ? suggestedUrl : "";
    }

    public String getUniqueKey() {
        return protocol + ":" + ip + ":" + port + ":" + deviceId;
    }

    public String getSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append(label).append(" (").append(protocol).append(")\n");
        sb.append("IP: ").append(ip).append(":").append(port);
        if (!deviceId.isEmpty()) {
            sb.append("  |  ID: ").append(deviceId);
        }
        if (!mac.isEmpty()) {
            sb.append("  |  MAC: ").append(mac);
        }
        return sb.toString();
    }
}
