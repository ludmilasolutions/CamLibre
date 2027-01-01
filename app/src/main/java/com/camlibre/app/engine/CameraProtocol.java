package com.camlibre.app.engine;

import com.camlibre.app.model.CameraProfile;

/**
 * Supported camera protocol types in Universal Camera Engine 2.0.
 */
public enum CameraProtocol {
    ONVIF("ONVIF", "ONVIF (Estándar)", 10),
    RTSPS("RTSPS", "RTSPS (TLS Seguro)", 5),
    RTSP("RTSP", "RTSP (H.264 / H.265)", 20),
    V380("V380", "V380 / V380 Pro (LAN)", 30),
    MJPEG("MJPEG", "HTTP / MJPEG", 40);

    public final String id;
    public final String displayName;
    /** Lower value = higher selection preference (secure & standard protocols preferred). */
    public final int preferenceRank;

    CameraProtocol(String id, String displayName, int preferenceRank) {
        this.id = id;
        this.displayName = displayName;
        this.preferenceRank = preferenceRank;
    }

    public static CameraProtocol fromId(String id) {
        if (id == null) return V380;
        String norm = id.trim().toUpperCase();
        for (CameraProtocol p : values()) {
            if (p.id.equals(norm)) return p;
        }
        if (CameraProfile.PROTO_RTSP.equals(norm)) return RTSP;
        if (CameraProfile.PROTO_MJPEG.equals(norm)) return MJPEG;
        return V380;
    }
}
