package com.camlibre.app.engine;

import com.camlibre.app.security.UrlSanitizer;

/**
 * Describes a concrete media stream profile reported by a camera (e.g. ONVIF Media profile,
 * RTSP main/sub stream, V380 HD/SD channel, or HTTP/MJPEG endpoint).
 */
public final class StreamDescriptor {
    public final String profileToken;
    public final String name;
    public final String streamUri;
    public final String snapshotUri;
    public final String videoCodec;
    public final String audioCodec;
    public final int width;
    public final int height;
    public final int fps;
    public final int bitrateKbps;
    public final boolean isMainStream;
    public final String transport;

    public StreamDescriptor(String profileToken, String name, String streamUri, String snapshotUri,
                            String videoCodec, String audioCodec, int width, int height,
                            int fps, int bitrateKbps, boolean isMainStream, String transport) {
        this.profileToken = profileToken != null ? profileToken : "";
        this.name = name != null ? name : (isMainStream ? "Principal (HD)" : "Secundario (SD)");
        this.streamUri = UrlSanitizer.extractAndStripCredentials(streamUri).cleanUrl;
        this.snapshotUri = UrlSanitizer.extractAndStripCredentials(snapshotUri).cleanUrl;
        this.videoCodec = videoCodec != null ? videoCodec : "Desconocido";
        this.audioCodec = audioCodec != null ? audioCodec : "";
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
        this.fps = Math.max(0, fps);
        this.bitrateKbps = Math.max(0, bitrateKbps);
        this.isMainStream = isMainStream;
        this.transport = transport != null ? transport : "TCP";
    }

    public String getSummary() {
        StringBuilder sb = new StringBuilder(name);
        if (!videoCodec.isEmpty()) sb.append(" • ").append(videoCodec);
        if (width > 0 && height > 0) sb.append(" • ").append(width).append("x").append(height);
        if (fps > 0) sb.append(" @ ").append(fps).append("fps");
        return sb.toString();
    }
}
